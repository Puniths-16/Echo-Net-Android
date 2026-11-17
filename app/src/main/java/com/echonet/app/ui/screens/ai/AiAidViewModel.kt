package com.echonet.app.ui.screens.ai

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.echonet.app.data.local.ai.AiMode
import com.echonet.app.data.local.ai.AiRuntimeGuard
import com.echonet.app.data.local.ai.AiRuntimeLogger
import com.echonet.app.data.local.ai.AiRuntimeManager
import com.echonet.app.data.local.ai.EmergencyFallbackEngine
import com.echonet.app.data.local.ai.EmergencyProtocol
import com.echonet.app.data.local.ai.LlmInferenceService
import com.echonet.app.data.local.ai.LlmState
import com.echonet.app.data.local.ai.ModelRepository
import com.echonet.app.data.local.ai.ResponseSafetyFilter
import com.echonet.app.data.local.ai.SystemPromptRouter
import com.echonet.app.data.local.ai.TriageAssessmentInput
import com.echonet.app.data.local.ai.TriageCategory
import com.echonet.app.data.local.ai.TriageResult
import com.echonet.app.data.local.db.dao.AiMessageDao
import com.echonet.app.data.local.db.entity.AiMessageEntity
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.UUID
import javax.inject.Inject

data class AiMessage(
    val id: String,
    val role: String,
    val content: String,
    val isStreaming: Boolean = false
)

/**
 * Runtime status for the debug panel — derived from actual LLM state.
 */
enum class RuntimeStatus {
    MODEL_LOADED,
    MODEL_INITIALIZING,
    FALLBACK_ACTIVE,
    INFERENCE_FAILED,
    TOKEN_STREAM_ACTIVE,
    NO_MODEL,
    IDLE
}

@HiltViewModel
class AiAidViewModel @Inject constructor(
    private val aiMessageDao: AiMessageDao,
    private val llmService: LlmInferenceService,
    private val runtimeManager: AiRuntimeManager,
    private val modelRepository: ModelRepository,
    private val fallbackEngine: EmergencyFallbackEngine,
    private val systemPromptRouter: SystemPromptRouter,
    private val safetyFilter: ResponseSafetyFilter,
    private val runtimeGuard: AiRuntimeGuard,
    private val runtimeLogger: AiRuntimeLogger
) : ViewModel() {

    companion object {
        private const val TAG = "AiAidViewModel"
    }

    private val _messages = MutableStateFlow<List<AiMessage>>(emptyList())
    val messages = _messages.asStateFlow()

    /** Runtime state — from AiRuntimeManager (single source of truth). */
    val llmState: StateFlow<LlmState> = runtimeManager.runtimeState

    /** Installed model from repository (for display). */
    val installedModel = modelRepository.installedModel

    val aiMode: StateFlow<AiMode> = systemPromptRouter.currentMode
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), AiMode.NORMAL)

    private val _isGenerating = MutableStateFlow(false)
    val isGenerating = _isGenerating.asStateFlow()

    /** Debug: runtime status for the diagnostics panel. */
    private val _runtimeStatus = MutableStateFlow(RuntimeStatus.IDLE)
    val runtimeStatus = _runtimeStatus.asStateFlow()

    /** Debug: last routing decision. */
    private val _lastRoute = MutableStateFlow("—")
    val lastRoute = _lastRoute.asStateFlow()

    /** Debug: init log from runtime manager. */
    val lastInitLog = runtimeManager.lastInitLog

    /** Debug: loaded model path. */
    val loadedModelPath = runtimeManager.loadedModelPath

    /** Debug: health check result. */
    val healthCheckPassed = runtimeManager.healthCheckPassed

    init {
        // Load persisted messages from Room
        viewModelScope.launch {
            aiMessageDao.getAllMessages().collectLatest { entities ->
                if (entities.isEmpty()) {
                    _messages.value = emptyList()
                } else {
                    _messages.value = entities.map {
                        AiMessage(it.id, it.role, it.content, false)
                    }
                }
            }
        }

        // Initialize runtime via the centralized manager
        _runtimeStatus.value = RuntimeStatus.MODEL_INITIALIZING
        runtimeManager.initializeRuntime()

        // Track LLM state changes to update runtime status
        viewModelScope.launch {
            runtimeManager.runtimeState.collectLatest { state ->
                _runtimeStatus.value = when (state) {
                    is LlmState.Ready -> RuntimeStatus.MODEL_LOADED
                    is LlmState.Loading,
                    is LlmState.Initializing,
                    is LlmState.LoadingTokenizer,
                    is LlmState.AllocatingMemory,
                    is LlmState.WarmingUp -> RuntimeStatus.MODEL_INITIALIZING
                    is LlmState.Error -> RuntimeStatus.INFERENCE_FAILED
                    is LlmState.NotLoaded -> {
                        if (modelRepository.installedModel.value != null) {
                            RuntimeStatus.FALLBACK_ACTIVE
                        } else {
                            RuntimeStatus.NO_MODEL
                        }
                    }
                }
            }
        }
    }

    /**
     * Called when returning from the AI Models screen.
     * Re-initializes the runtime in case a model was installed/deleted.
     */
    fun refreshModel() {
        runtimeManager.initializeRuntime()
    }

    // ═══════════════════════════════════════════════════════════════════
    //  INVERTED MESSAGE ROUTING — DETERMINISTIC PROTOCOLS TAKE PRIORITY
    // ═══════════════════════════════════════════════════════════════════

    /**
     * Processes user message through the inverted priority router:
     * 1. Deterministic Interceptor: Evaluates against START Triage and 12 emergency protocols.
     *    If matched, returns verified instructions immediately. The LLM is NEVER invoked for emergencies.
     * 2. Non-Emergency Secondary: Only non-emergency queries proceed to the on-device LLM.
     * 3. Model Not Installed: If LLM is not installed, displays clean informational status while
     *    ensuring emergency triage remains 100% active.
     */
    fun sendMessage(text: String) {
        if (text.isBlank() || _isGenerating.value) return

        val userMsgId = UUID.randomUUID().toString()

        viewModelScope.launch {
            // Persist user message
            aiMessageDao.insertMessage(
                AiMessageEntity(userMsgId, "user", text, System.currentTimeMillis())
            )

            val currentMode = aiMode.value
            val isDisasterMode = (currentMode == AiMode.DISASTER)

            // ─── STAGE 1: DETERMINISTIC EMERGENCY & TRIAGE INTERCEPTOR ───
            val evaluation = fallbackEngine.evaluate(text, isDisasterMode)
            if (evaluation != null) {
                // Emergency or START Triage match detected!
                val role = if (evaluation.triageResult != null) {
                    "triage_${evaluation.category.code.lowercase()}"
                } else {
                    "protocol"
                }

                _lastRoute.value = if (evaluation.triageResult != null) {
                    "START_TRIAGE: ${evaluation.category.code}"
                } else {
                    "DETERMINISTIC: ${evaluation.protocolId}"
                }
                _runtimeStatus.value = RuntimeStatus.FALLBACK_ACTIVE
                runtimeLogger.logFallbackActivation("Deterministic Route: ${evaluation.protocolId}")

                val aiMsgId = UUID.randomUUID().toString()
                aiMessageDao.insertMessage(
                    AiMessageEntity(aiMsgId, role, evaluation.instructions, System.currentTimeMillis())
                )
                return@launch
            }

            // ─── STAGE 2: GENERAL CONVERSATIONAL INQUIRY (SECONDARY) ─────
            val currentLlmState = runtimeManager.runtimeState.value

            if (currentLlmState is LlmState.Ready) {
                // Guard check for battery/thermal safety
                if (runtimeGuard.shouldForceFallback(isDisasterMode)) {
                    _lastRoute.value = "GUARD → FALLBACK"
                    runtimeLogger.logFallbackActivation("Runtime guard forced fallback for non-emergency query")
                    respondWithFallback(text, currentMode)
                    return@launch
                }

                _lastRoute.value = "LLM INFERENCE (NON-EMERGENCY)"
                _runtimeStatus.value = RuntimeStatus.TOKEN_STREAM_ACTIVE
                generateWithLlm(text, currentMode)
                return@launch
            }

            // ─── STAGE 3: MODEL NOT INSTALLED / NOT READY FALLBACK ───────
            _lastRoute.value = when (currentLlmState) {
                is LlmState.Loading -> "LLM LOADING → WAIT"
                is LlmState.Error -> "LLM ERROR → FALLBACK"
                is LlmState.NotLoaded -> "NO MODEL → TRIAGE READY"
                else -> "FALLBACK"
            }

            _runtimeStatus.value = if (currentLlmState is LlmState.Loading) {
                RuntimeStatus.MODEL_INITIALIZING
            } else {
                RuntimeStatus.NO_MODEL
            }

            respondWithFallback(text, currentMode)
        }
    }

    // ═══════════════════════════════════════════════════════════════════
    //  LLM INFERENCE — NON-THINKING GENERATION & SAFETY FILTERING
    // ═══════════════════════════════════════════════════════════════════

    private suspend fun generateWithLlm(prompt: String, mode: AiMode) {
        _isGenerating.value = true
        val aiMsgId = UUID.randomUUID().toString()
        val responseBuilder = StringBuilder()

        try {
            val systemPrompt = systemPromptRouter.buildSystemPrompt(mode)
            val fullPrompt = llmService.formatNonThinkingPrompt(systemPrompt, prompt)

            llmService.generateResponseStream(fullPrompt).collect { token ->
                responseBuilder.append(token)
                val currentMessages = _messages.value.toMutableList()
                val existingIndex = currentMessages.indexOfFirst { it.id == aiMsgId }
                val streamingMsg = AiMessage(aiMsgId, "assistant", responseBuilder.toString(), true)
                if (existingIndex >= 0) {
                    currentMessages[existingIndex] = streamingMsg
                } else {
                    currentMessages.add(0, streamingMsg)
                }
                _messages.value = currentMessages
            }

            var finalContent = responseBuilder.toString().ifBlank {
                "I couldn't generate a response. Please try again."
            }
            finalContent = safetyFilter.filterResponse(finalContent, mode)

            aiMessageDao.insertMessage(
                AiMessageEntity(aiMsgId, "assistant", finalContent, System.currentTimeMillis())
            )
            _runtimeStatus.value = RuntimeStatus.MODEL_LOADED
        } catch (e: Exception) {
            Log.e(TAG, "LLM inference crashed", e)
            _runtimeStatus.value = RuntimeStatus.INFERENCE_FAILED
            _lastRoute.value = "LLM CRASHED → FALLBACK"
            runtimeLogger.logInferenceCrash("runtime", e.message ?: "Unknown")

            val isDisasterMode = mode == AiMode.DISASTER
            val fallbackResponse = fallbackEngine.generateResponse(prompt, isDisasterMode)
            aiMessageDao.insertMessage(
                AiMessageEntity(aiMsgId, "assistant", fallbackResponse, System.currentTimeMillis())
            )
        } finally {
            _isGenerating.value = false
        }
    }

    // ═══════════════════════════════════════════════════════════════════
    //  MODEL-NOT-INSTALLED STATE & GENERAL ADVISORY FALLBACK
    // ═══════════════════════════════════════════════════════════════════

    private suspend fun respondWithFallback(query: String, mode: AiMode) {
        val aiMsgId = UUID.randomUUID().toString()
        val isDisasterMode = mode == AiMode.DISASTER

        val response = buildString {
            appendLine("The on-device AI model is not installed.")
            appendLine()
            appendLine("🛡️ **Verified Offline Emergency Triage is 100% Active:**")
            appendLine("All 12 certified first-aid protocols (CPR, Severe Bleeding, Burns, Fractures, Choking, Shock, Hypothermia, Heatstroke, Seizures, Snakebite, Head/Spine Trauma, Evacuation) and START Mass-Casualty Triage remain fully operational without an AI model.")
            appendLine()
            appendLine("💡 To enable conversational natural-language assistance, sideload `qwen3-0.6b-q4_k_m.gguf` (~484 MB) via **AI Models Settings**.")
        }.trim()

        aiMessageDao.insertMessage(
            AiMessageEntity(aiMsgId, "assistant", response, System.currentTimeMillis())
        )
    }

    val protocols: List<EmergencyProtocol> = fallbackEngine.getAllProtocols()

    fun performTriage(input: TriageAssessmentInput): TriageResult {
        val result = fallbackEngine.evaluateTriage(input)
        val role = "triage_${result.category.code.lowercase()}"
        val instructions = buildString {
            appendLine("## 🚨 START TRIAGE: ${result.category.displayName.uppercase()} (${result.category.code})")
            appendLine("**Clinical Finding:** ${result.primaryReason}")
            appendLine()
            appendLine("### Immediate Interventions:")
            for ((idx, action) in result.immediateInterventions.withIndex()) {
                appendLine("${idx + 1}. $action")
            }
            appendLine()
            appendLine("### Follow-Up / Monitoring:")
            for ((idx, followUp) in result.followUpInstructions.withIndex()) {
                appendLine("• $followUp")
            }
        }.trim()

        _lastRoute.value = "START_TRIAGE: ${result.category.code}"
        _runtimeStatus.value = RuntimeStatus.FALLBACK_ACTIVE

        viewModelScope.launch {
            aiMessageDao.insertMessage(
                AiMessageEntity(UUID.randomUUID().toString(), role, instructions, System.currentTimeMillis())
            )
        }
        return result
    }

    fun selectProtocol(protocol: EmergencyProtocol) {
        val icon = fallbackEngine.getCategoryIcon(protocol.category)
        val body = protocol.shortInstructions
        val formatted = buildString {
            appendLine("## $icon ${protocol.title}")
            appendLine()
            appendLine(body)
            appendLine()
            appendLine("### Detailed Protocol Steps:")
            appendLine(protocol.detailedInstructions)
        }.trim()

        _lastRoute.value = "PROTOCOL: ${protocol.id}"
        _runtimeStatus.value = RuntimeStatus.FALLBACK_ACTIVE

        viewModelScope.launch {
            aiMessageDao.insertMessage(
                AiMessageEntity(UUID.randomUUID().toString(), "protocol", formatted, System.currentTimeMillis())
            )
        }
    }

    fun clearChat() {
        viewModelScope.launch {
            aiMessageDao.deleteAll()
        }
    }
}
