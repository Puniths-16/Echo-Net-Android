package com.echonet.app.ui.screens.ai

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.echonet.app.data.local.ai.AiMode
import com.echonet.app.data.local.ai.AiRuntimeGuard
import com.echonet.app.data.local.ai.AiRuntimeLogger
import com.echonet.app.data.local.ai.AiRuntimeManager
import com.echonet.app.data.local.ai.EmergencyFallbackEngine
import com.echonet.app.data.local.ai.LlmInferenceService
import com.echonet.app.data.local.ai.LlmState
import com.echonet.app.data.local.ai.ModelRepository
import com.echonet.app.data.local.ai.ResponseSafetyFilter
import com.echonet.app.data.local.ai.SystemPromptRouter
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
    //  MESSAGE ROUTING — LLM FIRST, FALLBACK ONLY WHEN LLM UNAVAILABLE
    // ═══════════════════════════════════════════════════════════════════

    fun sendMessage(text: String) {
        if (text.isBlank() || _isGenerating.value) return

        val userMsgId = UUID.randomUUID().toString()

        viewModelScope.launch {
            // Save user message
            aiMessageDao.insertMessage(
                AiMessageEntity(userMsgId, "user", text, System.currentTimeMillis())
            )

            val currentMode = aiMode.value
            val currentLlmState = runtimeManager.runtimeState.value

            // ─── ROUTE 1: LLM IS READY → USE LLM FOR ALL PROMPTS ────
            if (currentLlmState is LlmState.Ready) {

                // Only override: runtime guard (thermal/battery emergency)
                if (runtimeGuard.shouldForceFallback()) {
                    _lastRoute.value = "GUARD → FALLBACK"
                    runtimeLogger.logFallbackActivation("Runtime guard forced fallback")
                    respondWithFallback(text, currentMode)
                    return@launch
                }

                _lastRoute.value = "LLM INFERENCE"
                _runtimeStatus.value = RuntimeStatus.TOKEN_STREAM_ACTIVE
                generateWithLlm(text, currentMode)
                return@launch
            }

            // ─── ROUTE 2: LLM NOT READY → FALLBACK SAFETY NET ───────
            _lastRoute.value = when (currentLlmState) {
                is LlmState.Loading -> "LLM LOADING → WAIT"
                is LlmState.Error -> "LLM ERROR → FALLBACK"
                is LlmState.NotLoaded -> "NO LLM → FALLBACK"
                else -> "FALLBACK"
            }
            Log.w(TAG, "LLM not ready (state=$currentLlmState), using fallback")

            if (currentLlmState is LlmState.Loading) {
                val aiMsgId = UUID.randomUUID().toString()
                aiMessageDao.insertMessage(
                    AiMessageEntity(
                        aiMsgId, "assistant",
                        "⏳ Model is loading into memory. Please wait a moment and try again.",
                        System.currentTimeMillis()
                    )
                )
                return@launch
            }

            _runtimeStatus.value = RuntimeStatus.FALLBACK_ACTIVE
            respondWithFallback(text, currentMode)
        }
    }

    // ═══════════════════════════════════════════════════════════════════
    //  LLM INFERENCE — REAL TOKEN STREAMING
    // ═══════════════════════════════════════════════════════════════════

    private suspend fun generateWithLlm(prompt: String, mode: AiMode) {
        _isGenerating.value = true
        val aiMsgId = UUID.randomUUID().toString()
        val responseBuilder = StringBuilder()

        try {
            val systemPrompt = systemPromptRouter.buildSystemPrompt(mode)
            val fullPrompt = "$systemPrompt\n\nUser: $prompt\nECHO-NET AI:"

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

            // Crash recovery: use fallback for this message
            val isDisasterMode = aiMode.value == AiMode.DISASTER
            val fallbackResponse = fallbackEngine.generateResponse(prompt, isDisasterMode)
            aiMessageDao.insertMessage(
                AiMessageEntity(aiMsgId, "assistant", fallbackResponse, System.currentTimeMillis())
            )
        } finally {
            _isGenerating.value = false
        }
    }

    // ═══════════════════════════════════════════════════════════════════
    //  FALLBACK — INVISIBLE SAFETY NET, NEVER PRIMARY
    // ═══════════════════════════════════════════════════════════════════

    private suspend fun respondWithFallback(query: String, mode: AiMode) {
        val aiMsgId = UUID.randomUUID().toString()
        val isDisasterMode = mode == AiMode.DISASTER

        val matchedProtocol = fallbackEngine.findProtocol(query)

        val response = if (matchedProtocol != null) {
            runtimeLogger.logFallbackActivation("Protocol: ${matchedProtocol.title}")
            fallbackEngine.generateResponse(query, isDisasterMode)
        } else {
            val llmState = runtimeManager.runtimeState.value
            if (llmState is LlmState.Error && llmState.message.contains("Backend mismatch")) {
                "⚠️ ${llmState.message}\n\nPlease install the recommended Gemma 2B (.task) model from ⚙️ AI Models."
            } else {
                "The AI model is not currently loaded. " +
                        "Please check ⚙️ AI Models to install or troubleshoot.\n\n" +
                        "Emergency protocols (CPR, bleeding, burns, etc.) are still available offline."
            }
        }

        aiMessageDao.insertMessage(
            AiMessageEntity(aiMsgId, "assistant", response, System.currentTimeMillis())
        )
    }

    fun clearChat() {
        viewModelScope.launch {
            aiMessageDao.deleteAll()
        }
    }
}
