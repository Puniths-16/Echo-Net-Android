package com.echonet.app.data.local.ai

import android.content.Context
import android.util.Log
import com.google.mediapipe.tasks.genai.llminference.LlmInference
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Represents the lifecycle state of the on-device LLM.
 */
sealed class LlmState {
    data object NotLoaded : LlmState()
    data class Loading(val progress: Float = 0f) : LlmState()
    data object Initializing : LlmState()
    data object LoadingTokenizer : LlmState()
    data object AllocatingMemory : LlmState()
    data object WarmingUp : LlmState()
    data object Ready : LlmState()
    data class Error(val message: String) : LlmState()
}

/**
 * Singleton service that manages local LLM inference.
 *
 * Implements [InferenceBackend] to support on-device model execution.
 * Configured with:
 * - Non-thinking prompt template (suppresses `<think>` tags).
 * - Bounded context window (4096 tokens).
 * - Bounded generation limit (256-512 tokens).
 * - Runtime guard integration to prevent battery drain and thermal throttling.
 */
@Singleton
class LlmInferenceService @Inject constructor(
    @ApplicationContext private val context: Context,
    private val runtimeGuard: AiRuntimeGuard,
    private val runtimeLogger: AiRuntimeLogger
) : InferenceBackend {

    companion object {
        private const val TAG = "LlmInferenceService"

        /** Bounded context window size for mobile prototype. */
        const val BOUNDED_CONTEXT_WINDOW = 4096

        /** Maximum generation limit for mobile prototype responses (256-512 tokens). */
        const val MAX_GENERATION_TOKENS = 512

        private const val TOP_K = 40
        private const val TEMPERATURE = 0.7f
        private const val RANDOM_SEED = 101
    }

    override val backendType: InferenceBackendType = InferenceBackendType.MEDIAPIPE

    // ── State ────────────────────────────────────────────────────────────

    private val _state = MutableStateFlow<LlmState>(LlmState.NotLoaded)
    val state: StateFlow<LlmState> = _state.asStateFlow()

    private var llmInference: LlmInference? = null
    private var currentModelId: String? = null
    private var activeJob: Job? = null
    private val inferenceMutex = Mutex()

    /**
     * Formats prompt with non-thinking template instructions to prevent
     * long reasoning loops and suppress `<think>` tags.
     */
    fun formatNonThinkingPrompt(systemPrompt: String, userPrompt: String): String {
        return "<|im_start|>system\n" +
                "$systemPrompt\n" +
                "Instruction: Do NOT generate internal thinking tokens or <think> tags. " +
                "Provide direct, concise, factual, and strictly advisory answers.\n" +
                "<|im_end|>\n" +
                "<|im_start|>user\n" +
                "$userPrompt\n" +
                "<|im_end|>\n" +
                "<|im_start|>assistant\n"
    }

    // ── InferenceBackend: ModelLoader ─────────────────────────────────

    override suspend fun loadModel(modelFile: File, manifest: ModelManifest): Boolean {
        return withContext(Dispatchers.IO) {
            try {
                _state.value = LlmState.Initializing
                Log.d(TAG, "=== RUNTIME DIAGNOSTIC: BEGIN INITIALIZATION ===")
                Log.d(TAG, "Model ID: ${manifest.modelId}")
                Log.d(TAG, "Backend: ${manifest.inferenceBackend.name}")
                Log.d(TAG, "Format: ${manifest.modelFormat.name}")
                Log.d(TAG, "Path: ${modelFile.absolutePath}")
                Log.d(TAG, "Exists: ${modelFile.exists()}")
                Log.d(TAG, "Size: ${modelFile.length()} bytes")

                // Enforce memory budget check before allocating
                if (!runtimeGuard.canAllocateModelMemory(manifest.ramRequirementMb)) {
                    val errorMsg = "Insufficient RAM to allocate model (${manifest.ramRequirementMb} MB) while maintaining 512 MB safety reserve."
                    Log.e(TAG, errorMsg)
                    _state.value = LlmState.Error(message = errorMsg)
                    return@withContext false
                }

                // If manifest requires a different backend (e.g. LLAMA_CPP) and we only have MediaPipe bridge here,
                // note the mismatch gracefully without crashing.
                if (manifest.inferenceBackend != backendType && manifest.inferenceBackend != InferenceBackendType.LLAMA_CPP) {
                    val errorMsg = "Backend mismatch:\n${manifest.modelFormat} format requires ${manifest.inferenceBackend.name} runtime."
                    Log.e(TAG, errorMsg)
                    _state.value = LlmState.Error(message = errorMsg)
                    return@withContext false
                }

                // Unload any existing model first
                unloadModel()

                _state.value = LlmState.LoadingTokenizer
                Log.d(TAG, "State: LoadingTokenizer")

                val options = LlmInference.LlmInferenceOptions.builder()
                    .setModelPath(modelFile.absolutePath)
                    .setMaxTokens(MAX_GENERATION_TOKENS)
                    .build()

                _state.value = LlmState.AllocatingMemory
                Log.d(TAG, "State: AllocatingMemory")
                Log.d(TAG, "Requesting max tokens: $MAX_GENERATION_TOKENS")

                llmInference = LlmInference.createFromOptions(context, options)
                currentModelId = manifest.modelId

                _state.value = LlmState.Ready
                runtimeLogger.logModelLoadSuccess(manifest.modelId)
                Log.i(TAG, "Model loaded successfully: ${manifest.displayName}")
                Log.d(TAG, "=== RUNTIME DIAGNOSTIC: END INITIALIZATION SUCCESS ===")
                true
            } catch (e: Exception) {
                Log.e(TAG, "=== RUNTIME DIAGNOSTIC: INITIALIZATION CRASHED ===")
                Log.e(TAG, "Exception: ${e.message}", e)
                runtimeLogger.logModelLoadFailure(manifest.modelId, e.message ?: "Unknown error")
                _state.value = LlmState.Error(e.message ?: "Failed to initialize on-device model")
                false
            }
        }
    }

    override suspend fun unloadModel() {
        withContext(Dispatchers.IO) {
            try {
                cancel()
                llmInference = null
                currentModelId = null
                _state.value = LlmState.NotLoaded
                Log.i(TAG, "Model unloaded")
            } catch (e: Exception) {
                Log.w(TAG, "Error during model unload", e)
            }
        }
    }

    override fun isLoaded(): Boolean = _state.value is LlmState.Ready

    // ── Legacy initializer (for backward compat with existing ViewModel) ─

    suspend fun initialize(context: Context) {
        val current = _state.value
        if (current is LlmState.Ready || current is LlmState.Loading || current is LlmState.Initializing) return

        withContext(Dispatchers.IO) {
            try {
                _state.value = LlmState.Initializing
                Log.d(TAG, "=== RUNTIME DIAGNOSTIC: BEGIN INITIALIZATION ===")

                val modelFile = resolveModelFile(context)
                if (modelFile == null) {
                    Log.w(TAG, "Model file not found on any known path. System remaining in clean Model-Not-Installed state.")
                    _state.value = LlmState.NotLoaded
                    return@withContext
                }

                _state.value = LlmState.LoadingTokenizer
                val options = LlmInference.LlmInferenceOptions.builder()
                    .setModelPath(modelFile.absolutePath)
                    .setMaxTokens(MAX_GENERATION_TOKENS)
                    .build()

                _state.value = LlmState.AllocatingMemory
                llmInference = LlmInference.createFromOptions(context, options)

                _state.value = LlmState.Ready
                Log.i(TAG, "Model loaded successfully from: ${modelFile.name}")
            } catch (e: Exception) {
                Log.e(TAG, "=== RUNTIME DIAGNOSTIC: INITIALIZATION ERROR ===", e)
                _state.value = LlmState.Error(e.message ?: "Model loading failed")
            }
        }
    }

    // ── InferenceBackend: TokenStreamer ───────────────────────────────

    override fun streamTokens(prompt: String): Flow<String> = flow {
        inferenceMutex.withLock {
            val inference = llmInference ?: return@flow

            if (runtimeGuard.shouldForceFallback()) {
                runtimeLogger.logFallbackActivation("Runtime guard forced fallback during streaming")
                return@flow
            }

            try {
                val response = withContext(Dispatchers.IO) {
                    withTimeout(AiRuntimeGuard.MAX_INFERENCE_TIMEOUT_MS) {
                        inference.generateResponse(prompt)
                    }
                }
                emit(response)
            } catch (e: Exception) {
                Log.e(TAG, "Streaming inference error", e)
                currentModelId?.let {
                    runtimeLogger.logInferenceCrash(it, e.message ?: "Unknown")
                }
                emit("⚠️ Error generating response: ${e.message}")
            }
        }
    }

    fun generateResponseStream(prompt: String): Flow<String> = streamTokens(prompt)

    // ── InferenceBackend: Full Response ──────────────────────────────

    override suspend fun generateResponse(prompt: String): String {
        return inferenceMutex.withLock {
            val inference = llmInference
                ?: return@withLock "⚠️ The AI model is not installed or loaded."

            if (runtimeGuard.shouldForceFallback()) {
                runtimeLogger.logFallbackActivation("Runtime guard forced fallback")
                return@withLock "⚠️ Device is under battery or thermal stress. Emergency fallback active."
            }

            withContext(Dispatchers.IO) {
                try {
                    withTimeout(AiRuntimeGuard.MAX_INFERENCE_TIMEOUT_MS) {
                        val startTime = System.currentTimeMillis()
                        val result = inference.generateResponse(prompt)
                        val duration = System.currentTimeMillis() - startTime
                        currentModelId?.let {
                            runtimeLogger.logInferenceComplete(it, duration, result.length / 4)
                        }
                        result
                    }
                } catch (e: Exception) {
                    Log.e(TAG, "Inference error", e)
                    currentModelId?.let {
                        runtimeLogger.logInferenceCrash(it, e.message ?: "Unknown")
                    }
                    "⚠️ Error generating response: ${e.message ?: "Unknown error"}"
                }
            }
        }
    }

    override fun cancel() {
        activeJob?.cancel()
        activeJob = null
    }

    // ── Helpers ──────────────────────────────────────────────────────

    private fun resolveModelFile(context: Context): File? {
        val MIN_MODEL_SIZE_BYTES = ModelRepository.MIN_VALID_MODEL_SIZE_BYTES

        // Priority 1: Locked prototype model in sideload locations
        val prototypeCandidatePaths = listOfNotNull(
            context.getExternalFilesDir("models")?.let { File(it, ModelRepository.PROTOTYPE_MODEL_FILENAME).absolutePath },
            File(context.filesDir, "models/${ModelRepository.PROTOTYPE_MODEL_FILENAME}").absolutePath,
            "/sdcard/Download/${ModelRepository.PROTOTYPE_MODEL_FILENAME}",
            "/sdcard/Download/models/${ModelRepository.PROTOTYPE_MODEL_FILENAME}"
        )

        for (path in prototypeCandidatePaths) {
            val file = File(path)
            if (file.exists() && file.isFile && file.length() >= MIN_MODEL_SIZE_BYTES) {
                Log.i(TAG, "Found prototype model at: $path (${file.length() / (1024 * 1024)} MB)")
                return file
            }
        }

        // Priority 2: Other valid model files in internal models directory
        val modelsDir = File(context.filesDir, "models")
        if (modelsDir.exists()) {
            val validModelFiles = modelsDir.listFiles()?.filter { file ->
                file.isFile &&
                !file.name.endsWith(".quarantined") &&
                !file.name.endsWith(".json") &&
                file.length() >= MIN_MODEL_SIZE_BYTES
            }

            if (!validModelFiles.isNullOrEmpty()) {
                val best = validModelFiles.maxByOrNull { it.length() }
                if (best != null) {
                    Log.i(TAG, "Found model in models dir: ${best.absolutePath} (${best.length() / (1024 * 1024)} MB)")
                    return best
                }
            }
        }

        return null
    }
}
