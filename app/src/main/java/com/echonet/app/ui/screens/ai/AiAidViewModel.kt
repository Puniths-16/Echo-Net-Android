package com.echonet.app.ui.screens.ai

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.echonet.app.data.local.ai.AiMode
import com.echonet.app.data.local.ai.AiRuntimeGuard
import com.echonet.app.data.local.ai.AiRuntimeLogger
import com.echonet.app.data.local.ai.AiRuntimeManager
import com.echonet.app.data.local.ai.DownloadState
import com.echonet.app.data.local.ai.EmergencyEvaluationResult
import com.echonet.app.data.local.ai.EmergencyFallbackEngine
import com.echonet.app.data.local.ai.EmergencyProtocol
import com.echonet.app.data.local.ai.LlmInferenceService
import com.echonet.app.data.local.ai.LlmState
import com.echonet.app.data.local.ai.ModelRepository
import com.echonet.app.data.local.ai.QWEN3_0_6B_MANIFEST
import com.echonet.app.data.local.ai.ResponseSafetyFilter
import com.echonet.app.data.local.ai.StepCardCodec
import com.echonet.app.data.local.ai.StepCardFactory
import com.echonet.app.data.local.ai.StepCardState
import com.echonet.app.data.local.ai.SystemPromptRouter
import com.echonet.app.data.local.ai.TriageAssessmentInput
import com.echonet.app.data.local.ai.TriageResult
import com.echonet.app.data.local.db.dao.AiMessageDao
import com.echonet.app.data.local.db.entity.AiMessageEntity
import com.echonet.app.data.local.sensors.ConnectivityMonitor
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import javax.inject.Inject

data class AiMessage(
    val id: String,
    val role: String,
    val content: String,
    val isStreaming: Boolean = false,
    val stepCard: StepCardState? = null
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
    private val runtimeLogger: AiRuntimeLogger,
    private val connectivityMonitor: ConnectivityMonitor
) : ViewModel() {

    companion object {
        private const val TAG = "AiAidViewModel"
    }

    private data class TransientAiMessage(
        val message: AiMessage,
        val timestamp: Long
    )

    private val _transientMessages = MutableStateFlow<List<TransientAiMessage>>(emptyList())
    private val _streamingDraft = MutableStateFlow<AiMessage?>(null)
    private val messageTimestamps = ConcurrentHashMap<String, Long>()

    private val persistedMessages = aiMessageDao.getAllMessages()
        .catch { e ->
            Log.e(TAG, "Failed to observe AI message history from Room", e)
            emit(emptyList())
        }

    val messages: StateFlow<List<AiMessage>> = combine(
        persistedMessages,
        _transientMessages,
        _streamingDraft
    ) { entities, transient, draft ->
        val merged = buildList {
            transient.forEach { add(it) }
            entities.forEach { entity ->
                val (decodedCard, summaryText) = StepCardCodec.decode(entity.content)
                messageTimestamps[entity.id] = entity.timestamp
                add(
                    TransientAiMessage(
                        message = AiMessage(
                            id = entity.id,
                            role = entity.role,
                            content = summaryText,
                            isStreaming = false,
                            stepCard = decodedCard
                        ),
                        timestamp = entity.timestamp
                    )
                )
            }
        }
            .sortedByDescending { it.timestamp }
            .distinctBy { it.message.id }
            .map { it.message }

        if (draft != null) {
            listOf(draft) + merged.filterNot { it.id == draft.id }
        } else {
            merged
        }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    /** Runtime state — from AiRuntimeManager (single source of truth). */
    val llmState: StateFlow<LlmState> = runtimeManager.runtimeState

    /** Installed model from repository (for display). */
    val installedModel = modelRepository.installedModel

    /** Hugging Face / local GGUF download state. */
    val downloadState: StateFlow<DownloadState> = modelRepository.downloadState

    val aiMode: StateFlow<AiMode> = systemPromptRouter.currentMode
        .stateIn(viewModelScope, SharingStarted.Eagerly, AiMode.NORMAL)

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

    /** Strictly monotonic timestamp generator so reply bubbles always sort cleanly after prompts. */
    private val monotonicClock = AtomicLong(0L)

    private fun nextTimestamp(): Long {
        val now = System.currentTimeMillis()
        return monotonicClock.updateAndGet { prev -> if (now > prev) now else prev + 1L }
    }

    init {
        _runtimeStatus.value = RuntimeStatus.MODEL_INITIALIZING
        try {
            runtimeManager.initializeRuntime()
        } catch (t: Throwable) {
            Log.e(TAG, "Runtime initialization trigger failed", t)
            _runtimeStatus.value = RuntimeStatus.NO_MODEL
        }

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
        if (modelRepository.installedModel.value == null &&
            connectivityMonitor?.isNetworkAvailable() == true &&
            modelRepository.downloadState.value is DownloadState.Idle
        ) {
            startHuggingFaceDownload()
        }
    }

    fun startHuggingFaceDownload() {
        val current = modelRepository.downloadState.value
        if (current is DownloadState.Queued ||
            current is DownloadState.Downloading ||
            current is DownloadState.Verifying ||
            current is DownloadState.Activating
        ) {
            return
        }
        viewModelScope.launch {
            modelRepository.installModel(QWEN3_0_6B_MANIFEST)
            if (modelRepository.downloadState.value is DownloadState.Completed) {
                runtimeManager.activateAfterInstall()
            }
        }
    }

    fun cancelHuggingFaceDownload() {
        modelRepository.cancelDownload()
    }

    /**
     * Called when returning from the AI Models screen.
     * Re-initializes the runtime in case a model was imported/deleted.
     */
    fun refreshModel() {
        try {
            runtimeManager.initializeRuntime()
        } catch (t: Throwable) {
            Log.e(TAG, "Failed to refresh AI model runtime", t)
        }
    }

    fun stopGeneration() {
        try {
            llmService.cancel()
        } catch (t: Throwable) {
            Log.e(TAG, "Error cancelling LLM generation", t)
        } finally {
            _streamingDraft.value = null
            _isGenerating.value = false
        }
    }

    private suspend fun persistMessageSafely(entity: AiMessageEntity) {
        messageTimestamps[entity.id] = entity.timestamp
        try {
            aiMessageDao.insertMessage(entity)
            _transientMessages.update { existing -> existing.filterNot { it.message.id == entity.id } }
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            Log.e(TAG, "Failed to persist AI message to Room; displaying transient copy", t)
            val (decodedCard, summaryText) = StepCardCodec.decode(entity.content)
            val transientItem = TransientAiMessage(
                message = AiMessage(
                    id = entity.id,
                    role = entity.role,
                    content = summaryText,
                    isStreaming = false,
                    stepCard = decodedCard
                ),
                timestamp = entity.timestamp
            )
            _transientMessages.update { existing ->
                listOf(transientItem) + existing.filterNot { it.message.id == entity.id }
            }
        }
    }

    private fun logFallbackSafely(reason: String) {
        try {
            runtimeLogger.logFallbackActivation(reason)
        } catch (t: Throwable) {
            Log.w(TAG, "Unable to log fallback activation", t)
        }
    }

    // ═══════════════════════════════════════════════════════════════════
    //  INVERTED MESSAGE ROUTING — DETERMINISTIC PROTOCOLS TAKE PRIORITY
    // ═══════════════════════════════════════════════════════════════════

    fun sendMessage(text: String) {
        val trimmed = text.trim()
        if (trimmed.isBlank() || _isGenerating.value) return

        val userMsgId = UUID.randomUUID().toString()

        viewModelScope.launch {
            try {
                val userTs = nextTimestamp()
                persistMessageSafely(
                    AiMessageEntity(userMsgId, "user", trimmed, userTs)
                )

                val currentMode = aiMode.value
                val isDisasterMode = (currentMode == AiMode.DISASTER)

                // ─── STAGE 1: DETERMINISTIC EMERGENCY & TRIAGE INTERCEPTOR ───
                val evaluation = fallbackEngine.evaluate(trimmed, isDisasterMode)
                if (evaluation != null) {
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
                    logFallbackSafely("Deterministic Route: ${evaluation.protocolId}")

                    val aiMsgId = UUID.randomUUID().toString()
                    val stepCard = StepCardFactory.fromEvaluation(evaluation)
                    val encodedContent = StepCardCodec.encode(stepCard, evaluation.instructions)
                    persistMessageSafely(
                        AiMessageEntity(aiMsgId, role, encodedContent, nextTimestamp())
                    )
                    return@launch
                }

                // ─── STAGE 2: GENERAL CONVERSATIONAL INQUIRY (SECONDARY) ─────
                val currentLlmState = runtimeManager.runtimeState.value

                if (currentLlmState is LlmState.Ready) {
                    if (runtimeGuard.shouldForceFallback(isDisasterMode)) {
                        _lastRoute.value = "GUARD → FALLBACK"
                        logFallbackSafely("Runtime guard forced fallback for non-emergency query")
                        respondWithFallback(trimmed, currentMode)
                        return@launch
                    }

                    _lastRoute.value = "LLM INFERENCE (GGUF NON-THINKING)"
                    _runtimeStatus.value = RuntimeStatus.TOKEN_STREAM_ACTIVE
                    generateWithLlm(trimmed, currentMode)
                    return@launch
                }

                // ─── STAGE 3: MODEL NOT INSTALLED / NOT READY FALLBACK ───────
                _lastRoute.value = when (currentLlmState) {
                    is LlmState.Loading,
                    is LlmState.Initializing,
                    is LlmState.LoadingTokenizer,
                    is LlmState.AllocatingMemory,
                    is LlmState.WarmingUp -> "LLM INITIALIZING → TRIAGE READY"
                    is LlmState.Error -> "LLM ERROR → TRIAGE READY"
                    is LlmState.NotLoaded -> "NO GGUF → TRIAGE READY"
                    is LlmState.Ready -> "FALLBACK"
                }

                _runtimeStatus.value = if (
                    currentLlmState is LlmState.Loading ||
                    currentLlmState is LlmState.Initializing ||
                    currentLlmState is LlmState.LoadingTokenizer ||
                    currentLlmState is LlmState.AllocatingMemory ||
                    currentLlmState is LlmState.WarmingUp
                ) {
                    RuntimeStatus.MODEL_INITIALIZING
                } else {
                    RuntimeStatus.NO_MODEL
                }

                respondWithFallback(trimmed, currentMode)
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                Log.e(TAG, "Unexpected error while handling AI Aid message", t)
                _runtimeStatus.value = RuntimeStatus.INFERENCE_FAILED
                _lastRoute.value = "ERROR → SAFE FALLBACK"
                _streamingDraft.value = null
                _isGenerating.value = false
                persistMessageSafely(
                    AiMessageEntity(
                        id = UUID.randomUUID().toString(),
                        role = "assistant",
                        content = "Local AI Aid encountered an unexpected error. Tap any everyday emergency card below for verified offline step-by-step guidance.",
                        timestamp = nextTimestamp()
                    )
                )
            }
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
                val cleanPreview = safetyFilter.stripThinkingTags(responseBuilder.toString())
                _streamingDraft.value = AiMessage(
                    id = aiMsgId,
                    role = "assistant",
                    content = cleanPreview.ifBlank { "..." },
                    isStreaming = true
                )
            }

            var finalContent = responseBuilder.toString().ifBlank {
                "I couldn't generate a response. Please try again or tap an emergency chip below for offline step-by-step guidance."
            }
            finalContent = safetyFilter.filterResponse(finalContent, mode)

            _streamingDraft.value = null
            persistMessageSafely(
                AiMessageEntity(aiMsgId, "assistant", finalContent, nextTimestamp())
            )
            _runtimeStatus.value = RuntimeStatus.MODEL_LOADED
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            Log.e(TAG, "LLM inference crashed", t)
            _runtimeStatus.value = RuntimeStatus.INFERENCE_FAILED
            _lastRoute.value = "LLM CRASHED → FALLBACK"
            try {
                runtimeLogger.logInferenceCrash("runtime", t.message ?: "Unknown")
            } catch (_: Throwable) {
                // Ignore logging errors during recovery
            }

            val partial = responseBuilder.toString().trim()
            val recovery = if (partial.isNotEmpty()) {
                safetyFilter.filterResponse(partial, mode)
            } else {
                fallbackEngine.generateResponse(prompt, mode == AiMode.DISASTER)
            }
            _streamingDraft.value = null
            persistMessageSafely(
                AiMessageEntity(aiMsgId, "assistant", recovery, nextTimestamp())
            )
        } finally {
            _streamingDraft.value = null
            _isGenerating.value = false
        }
    }

    // ═══════════════════════════════════════════════════════════════════
    //  MODEL-NOT-INSTALLED STATE & GENERAL ADVISORY FALLBACK
    // ═══════════════════════════════════════════════════════════════════

    private suspend fun respondWithFallback(query: String, mode: AiMode) {
        val aiMsgId = UUID.randomUUID().toString()
        val isDisasterMode = mode == AiMode.DISASTER
        val currentState = runtimeManager.runtimeState.value

        val response = buildString {
            when (currentState) {
                is LlmState.Error -> {
                    appendLine("⚠️ **Local GGUF Runtime Unavailable:** ${currentState.message}")
                    appendLine()
                }
                is LlmState.Loading,
                is LlmState.Initializing,
                is LlmState.LoadingTokenizer,
                is LlmState.AllocatingMemory,
                is LlmState.WarmingUp -> {
                    appendLine("⏳ **Local Qwen3-0.6B model is still initializing.**")
                    appendLine()
                }
                else -> {
                    appendLine("The on-device Qwen3-0.6B GGUF model is not downloaded yet.")
                    appendLine()
                }
            }
            appendLine("🛡️ **Verified Offline Emergency Guidance is 100% Active${if (isDisasterMode) " (Disaster Priority)" else ""}:**")
            appendLine("Tap any common emergency chip below (bleeding, CPR, burns, choking, fractures, water purification) or describe the situation for instant step-by-step cards with zero AI model required.")
            appendLine()
            appendLine("💡 When online, open **AI Model Settings (⚙)** or tap **Download Qwen3-0.6B (~484 MB)** to fetch the GGUF model from Hugging Face (or import a local `.gguf`).")
        }.trim()

        persistMessageSafely(
            AiMessageEntity(aiMsgId, "assistant", response, nextTimestamp())
        )
    }

    fun nextCardStep(messageId: String) = updateCardStep(messageId) { it.nextStep() }

    fun previousCardStep(messageId: String) = updateCardStep(messageId) { it.previousStep() }

    fun restartCardSteps(messageId: String) = updateCardStep(messageId) { it.restart() }

    private fun updateCardStep(messageId: String, transform: (StepCardState) -> StepCardState) {
        val target = messages.value.firstOrNull { it.id == messageId } ?: return
        val currentCard = target.stepCard ?: return
        val updatedCard = transform(currentCard)
        if (updatedCard == currentCard) return

        val encoded = StepCardCodec.encode(updatedCard, target.content)
        val preservedTimestamp = messageTimestamps[messageId] ?: nextTimestamp()

        viewModelScope.launch {
            persistMessageSafely(
                AiMessageEntity(
                    id = target.id,
                    role = target.role,
                    content = encoded,
                    timestamp = preservedTimestamp
                )
            )
        }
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
            for (followUp in result.followUpInstructions) {
                appendLine("• $followUp")
            }
        }.trim()

        val evaluation = EmergencyEvaluationResult(
            protocolId = "start_triage_${result.category.code.lowercase()}",
            category = result.category,
            urgency = result.priority,
            instructions = instructions,
            isImmediateMedicalEmergency = result.priority == 1,
            triageResult = result
        )
        val stepCard = StepCardFactory.fromEvaluation(evaluation)
        val encodedContent = StepCardCodec.encode(stepCard, instructions)

        _lastRoute.value = "START_TRIAGE: ${result.category.code}"
        _runtimeStatus.value = RuntimeStatus.FALLBACK_ACTIVE

        viewModelScope.launch {
            persistMessageSafely(
                AiMessageEntity(UUID.randomUUID().toString(), role, encodedContent, nextTimestamp())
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

        val stepCard = StepCardFactory.fromProtocol(protocol)
        val encodedContent = StepCardCodec.encode(stepCard, formatted)

        _lastRoute.value = "PROTOCOL: ${protocol.id}"
        _runtimeStatus.value = RuntimeStatus.FALLBACK_ACTIVE

        viewModelScope.launch {
            persistMessageSafely(
                AiMessageEntity(UUID.randomUUID().toString(), "protocol", encodedContent, nextTimestamp())
            )
        }
    }

    fun clearChat() {
        viewModelScope.launch {
            _streamingDraft.value = null
            _transientMessages.value = emptyList()
            messageTimestamps.clear()
            try {
                aiMessageDao.deleteAll()
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                Log.e(TAG, "Failed to clear AI message history in Room", t)
            }
        }
    }
}
