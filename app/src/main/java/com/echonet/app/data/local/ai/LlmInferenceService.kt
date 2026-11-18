package com.echonet.app.data.local.ai

import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.ParcelFileDescriptor
import android.util.Log
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.nehuatl.llamacpp.LlamaAndroid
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
 * Singleton service that manages local GGUF LLM inference via `llama.cpp` JNI (`llamacpp-kotlin`).
 *
 * Configured for the ECHO-NET prototype model (Qwen3-0.6B Q4_K_M GGUF):
 * - Non-thinking prompt template (`/no_think` + ChatML system guardrails).
 * - Bounded context window (up to 4096 tokens, throttled under thermal/memory guard).
 * - Bounded generation limit (up to 512 tokens, throttled under battery guard).
 * - Independent of deterministic START Triage and 12 verified first-aid protocols.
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
        private const val TOP_P = 0.90
        private const val MIN_P = 0.05
        private const val TEMPERATURE = 0.70
        private const val REPEAT_PENALTY = 1.10
        private const val RANDOM_SEED = 101
        private const val DEFAULT_BATCH_SIZE = 512

        private val QWEN_STOP_SEQUENCES = listOf(
            "<|im_end|>",
            "<|endoftext|>",
            "<|im_start|>"
        )
    }

    override val backendType: InferenceBackendType = InferenceBackendType.LLAMA_CPP

    // ── State ────────────────────────────────────────────────────────────

    private val _state = MutableStateFlow<LlmState>(LlmState.NotLoaded)
    val state: StateFlow<LlmState> = _state.asStateFlow()

    private val cancelScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var llamaAndroid: LlamaAndroid? = null
    private var activeContextId: Int? = null
    private var currentModelId: String? = null
    private var activeJob: Job? = null

    @Volatile
    private var activeTokenChannel: Channel<String>? = null

    private val inferenceMutex = Mutex()

    /**
     * Formats prompt with Qwen3 non-thinking ChatML instructions to suppress `<think>` blocks
     * and reduce token waste on battery-constrained emergency devices.
     */
    fun formatNonThinkingPrompt(systemPrompt: String, userPrompt: String): String {
        return "<|im_start|>system\n" +
            "$systemPrompt\n" +
            "Instruction: Do NOT generate internal thinking tokens or <think> tags. " +
            "Provide direct, concise, factual, and strictly advisory answers.\n" +
            "<|im_end|>\n" +
            "<|im_start|>user\n" +
            "$userPrompt /no_think\n" +
            "<|im_end|>\n" +
            "<|im_start|>assistant\n"
    }

    // ── InferenceBackend: ModelLoader ─────────────────────────────────

    override suspend fun loadModel(modelFile: File, manifest: ModelManifest): Boolean {
        return inferenceMutex.withLock {
            withContext(Dispatchers.IO) {
                var pfd: ParcelFileDescriptor? = null
                try {
                    _state.value = LlmState.Initializing
                    Log.d(TAG, "=== LLAMA.CPP DIAGNOSTIC: BEGIN INITIALIZATION ===")
                    Log.d(TAG, "Model ID: ${manifest.modelId}, Format: ${manifest.modelFormat}, Backend: ${manifest.inferenceBackend}")
                    Log.d(TAG, "Path: ${modelFile.absolutePath}, Size: ${modelFile.length()} bytes")

                    if (!modelFile.exists() || !modelFile.isFile) {
                        val errorMsg = "Model file not found at ${modelFile.absolutePath}"
                        Log.e(TAG, errorMsg)
                        _state.value = LlmState.Error(errorMsg)
                        return@withContext false
                    }

                    if (modelFile.length() < ModelRepository.MIN_VALID_MODEL_SIZE_BYTES) {
                        val errorMsg = "Model binary too small (${modelFile.length() / (1024 * 1024)} MB). Expected valid GGUF binary."
                        Log.e(TAG, errorMsg)
                        _state.value = LlmState.Error(errorMsg)
                        return@withContext false
                    }

                    if (!ModelRepository.verifyGgufHeader(modelFile)) {
                        val errorMsg = "Invalid GGUF binary: missing GGUF magic header."
                        Log.e(TAG, errorMsg)
                        _state.value = LlmState.Error(errorMsg)
                        return@withContext false
                    }

                    if (manifest.inferenceBackend != InferenceBackendType.LLAMA_CPP) {
                        val errorMsg = "Backend mismatch: ${manifest.modelFormat} requires ${manifest.inferenceBackend.name}."
                        Log.e(TAG, errorMsg)
                        _state.value = LlmState.Error(errorMsg)
                        return@withContext false
                    }

                    if (!runtimeGuard.canAllocateModelMemory(manifest.ramRequirementMb)) {
                        val errorMsg = "Insufficient RAM to allocate model (${manifest.ramRequirementMb} MB) while maintaining 512 MB safety reserve."
                        Log.e(TAG, errorMsg)
                        _state.value = LlmState.Error(errorMsg)
                        return@withContext false
                    }

                    if (!isAbiSupported()) {
                        val abis = (Build.SUPPORTED_ABIS ?: emptyArray()).joinToString()
                        val errorMsg = "On-device llama.cpp requires 64-bit ARM (arm64-v8a; detected: ${abis.ifBlank { "unknown" }}). Deterministic triage & 12 protocols remain 100% active."
                        Log.w(TAG, errorMsg)
                        runtimeLogger.logModelLoadFailure(manifest.modelId, errorMsg)
                        _state.value = LlmState.Error(errorMsg)
                        return@withContext false
                    }

                    releaseContextLocked()

                    _state.value = LlmState.LoadingTokenizer
                    val engine = llamaAndroid ?: LlamaAndroid(context.contentResolver).also {
                        llamaAndroid = it
                    }

                    _state.value = LlmState.AllocatingMemory
                    pfd = ParcelFileDescriptor.open(modelFile, ParcelFileDescriptor.MODE_READ_ONLY)
                    val modelFd = pfd.detachFd()
                    pfd = null // Ownership transferred to detached FD / native layer

                    val targetCtx = runtimeGuard.getRecommendedContextSize(BOUNDED_CONTEXT_WINDOW)
                    val threadCount = Runtime.getRuntime().availableProcessors().coerceIn(2, 4)

                    val startParams = mapOf<String, Any>(
                        "model" to Uri.fromFile(modelFile).toString(),
                        "model_fd" to modelFd,
                        "n_ctx" to targetCtx,
                        "n_batch" to DEFAULT_BATCH_SIZE,
                        "n_threads" to threadCount,
                        "n_gpu_layers" to 0,
                        "use_mmap" to true,
                        "use_mlock" to false,
                        "embedding" to false
                    )

                    val startResult = engine.startEngine(startParams) { token ->
                        if (token.isNotEmpty()) {
                            activeTokenChannel?.trySend(token)
                        }
                    }

                    val errorText = startResult?.get("error") as? String
                    val contextIdNum = startResult?.get("contextId") as? Number
                    if (!errorText.isNullOrBlank() || contextIdNum == null) {
                        val msg = errorText ?: "llama.cpp failed to initialize GGUF context"
                        Log.e(TAG, "llama.cpp startEngine error: $msg")
                        runtimeLogger.logModelLoadFailure(manifest.modelId, msg)
                        _state.value = LlmState.Error(msg)
                        return@withContext false
                    }

                    activeContextId = contextIdNum.toInt()
                    currentModelId = manifest.modelId
                    _state.value = LlmState.Ready
                    runtimeLogger.logModelLoadSuccess(manifest.modelId)
                    Log.i(TAG, "llama.cpp contextId=${activeContextId} ready for ${manifest.displayName} (n_ctx=$targetCtx, threads=$threadCount)")
                    true
                } catch (e: CancellationException) {
                    throw e
                } catch (t: Throwable) {
                    runCatching { pfd?.close() }
                    val msg = t.message ?: "Failed to initialize llama.cpp GGUF runtime"
                    Log.e(TAG, "=== LLAMA.CPP DIAGNOSTIC: INITIALIZATION FAILED ===", t)
                    runtimeLogger.logModelLoadFailure(manifest.modelId, msg)
                    _state.value = LlmState.Error(msg)
                    false
                }
            }
        }
    }

    override suspend fun unloadModel() {
        inferenceMutex.withLock {
            withContext(Dispatchers.IO) {
                try {
                    cancel()
                    releaseContextLocked()
                    _state.value = LlmState.NotLoaded
                    Log.i(TAG, "llama.cpp model context unloaded")
                } catch (e: Exception) {
                    Log.w(TAG, "Error during model unload", e)
                }
            }
        }
    }

    private fun releaseContextLocked() {
        val ctxId = activeContextId
        if (ctxId != null) {
            runCatching { llamaAndroid?.releaseContext(ctxId) }
        }
        activeContextId = null
        currentModelId = null
    }

    override fun isLoaded(): Boolean = _state.value is LlmState.Ready && activeContextId != null

    // ── Legacy / Sideload initializer ──────────────────────────────────

    suspend fun initialize(context: Context) {
        val current = _state.value
        if (current is LlmState.Ready || current is LlmState.Loading || current is LlmState.Initializing) return

        val modelFile = withContext(Dispatchers.IO) { resolveModelFile(context) }
        if (modelFile == null) {
            Log.w(TAG, "No valid GGUF model found in sideload paths. Deterministic emergency triage remains active.")
            _state.value = LlmState.NotLoaded
            return
        }

        val dynamicManifest = QWEN3_0_6B_MANIFEST.copy(fileSizeBytes = modelFile.length())
        loadModel(modelFile, dynamicManifest)
    }

    // ── InferenceBackend: TokenStreamer ───────────────────────────────

    override fun streamTokens(prompt: String): Flow<String> = flow {
        inferenceMutex.withLock {
            val engine = llamaAndroid ?: return@flow
            val ctxId = activeContextId ?: return@flow

            if (runtimeGuard.shouldForceFallback()) {
                runtimeLogger.logFallbackActivation("Runtime guard forced fallback during streaming")
                return@flow
            }

            val tokenChannel = Channel<String>(Channel.UNLIMITED)
            activeTokenChannel = tokenChannel
            var streamedAny = false

            try {
                val startTime = System.currentTimeMillis()
                val completionParams = buildCompletionParams(prompt, emitPartial = true)

                coroutineScope {
                    val worker = launch(Dispatchers.IO) {
                        try {
                            withTimeout(AiRuntimeGuard.MAX_INFERENCE_TIMEOUT_MS) {
                                // Redirect callback counts while still pushing via activeTokenChannel
                                val result = engine.launchCompletion(ctxId, completionParams)
                                val error = result?.get("error") as? String
                                val fullText = result?.get("text") as? String
                                if (!error.isNullOrBlank()) {
                                    tokenChannel.trySend("⚠️ Engine warning: $error")
                                } else if (!streamedAny && !fullText.isNullOrBlank()) {
                                    tokenChannel.trySend(fullText)
                                }
                            }
                        } finally {
                            tokenChannel.close()
                        }
                    }
                    activeJob = worker

                    for (token in tokenChannel) {
                        if (token.isNotEmpty()) {
                            streamedAny = true
                            emit(token)
                        }
                    }
                    worker.join()

                    val duration = System.currentTimeMillis() - startTime
                    currentModelId?.let {
                        runtimeLogger.logInferenceComplete(it, duration, completionParams["n_predict"] as? Int ?: MAX_GENERATION_TOKENS)
                    }
                }
            } catch (e: CancellationException) {
                runCatching { engine.stopCompletion(ctxId) }
                throw e
            } catch (t: Throwable) {
                runCatching { engine.stopCompletion(ctxId) }
                Log.e(TAG, "Streaming inference error", t)
                currentModelId?.let {
                    runtimeLogger.logInferenceCrash(it, t.message ?: "Unknown")
                }
                emit("⚠️ Error generating response: ${t.message ?: "Inference failed"}")
            } finally {
                activeTokenChannel = null
                activeJob = null
            }
        }
    }

    fun generateResponseStream(prompt: String): Flow<String> = streamTokens(prompt)

    // ── InferenceBackend: Full Response ──────────────────────────────

    override suspend fun generateResponse(prompt: String): String {
        return inferenceMutex.withLock {
            val engine = llamaAndroid
            val ctxId = activeContextId
            if (engine == null || ctxId == null) {
                return@withLock "⚠️ The local GGUF AI model is not installed or loaded."
            }

            if (runtimeGuard.shouldForceFallback()) {
                runtimeLogger.logFallbackActivation("Runtime guard forced fallback")
                return@withLock "⚠️ Device is under battery or thermal stress. Emergency fallback active."
            }

            withContext(Dispatchers.IO) {
                try {
                    withTimeout(AiRuntimeGuard.MAX_INFERENCE_TIMEOUT_MS) {
                        val startTime = System.currentTimeMillis()
                        val result = engine.launchCompletion(ctxId, buildCompletionParams(prompt, emitPartial = false))
                        val error = result?.get("error") as? String
                        if (!error.isNullOrBlank()) {
                            return@withTimeout "⚠️ Inference error: $error"
                        }
                        val text = (result?.get("text") as? String).orEmpty()
                        val duration = System.currentTimeMillis() - startTime
                        currentModelId?.let {
                            runtimeLogger.logInferenceComplete(it, duration, text.length / 4)
                        }
                        text
                    }
                } catch (e: CancellationException) {
                    runCatching { engine.stopCompletion(ctxId) }
                    throw e
                } catch (t: Throwable) {
                    runCatching { engine.stopCompletion(ctxId) }
                    Log.e(TAG, "Inference error", t)
                    currentModelId?.let {
                        runtimeLogger.logInferenceCrash(it, t.message ?: "Unknown")
                    }
                    "⚠️ Error generating response: ${t.message ?: "Unknown error"}"
                }
            }
        }
    }

    override fun cancel() {
        val ctxId = activeContextId
        if (ctxId != null) {
            cancelScope.launch {
                runCatching { llamaAndroid?.stopCompletion(ctxId) }
            }
        }
        activeJob?.cancel()
        activeJob = null
        activeTokenChannel?.close()
        activeTokenChannel = null
    }

    // ── Helpers ──────────────────────────────────────────────────────

    private fun buildCompletionParams(prompt: String, emitPartial: Boolean): Map<String, Any> {
        val maxTokens = runtimeGuard.getRecommendedMaxTokens(MAX_GENERATION_TOKENS)
        val threadCount = Runtime.getRuntime().availableProcessors().coerceIn(2, 4)
        return mapOf(
            "prompt" to prompt,
            "n_predict" to maxTokens,
            "n_threads" to threadCount,
            "temperature" to TEMPERATURE,
            "top_k" to TOP_K,
            "top_p" to TOP_P,
            "min_p" to MIN_P,
            "penalty_repeat" to REPEAT_PENALTY,
            "seed" to RANDOM_SEED,
            "stop" to QWEN_STOP_SEQUENCES,
            "emit_partial_completion" to emitPartial
        )
    }

    fun isAbiSupported(): Boolean {
        val abis = Build.SUPPORTED_ABIS ?: return false
        return abis.any { it.equals("arm64-v8a", ignoreCase = true) }
    }

    private fun resolveModelFile(context: Context): File? {
        val minSize = ModelRepository.MIN_VALID_MODEL_SIZE_BYTES

        // Priority 1: Prototype Qwen3-0.6B GGUF in app & sideload locations
        val prototypeCandidatePaths = listOfNotNull(
            context.getExternalFilesDir("models")?.let { File(it, ModelRepository.PROTOTYPE_MODEL_FILENAME).absolutePath },
            File(context.filesDir, "models/${ModelRepository.PROTOTYPE_MODEL_FILENAME}").absolutePath,
            "/sdcard/Download/${ModelRepository.PROTOTYPE_MODEL_FILENAME}",
            "/sdcard/Download/models/${ModelRepository.PROTOTYPE_MODEL_FILENAME}"
        )

        for (path in prototypeCandidatePaths) {
            val file = File(path)
            if (file.exists() && file.isFile &&
                file.length() in minSize..ModelRepository.MAX_VALID_MODEL_SIZE_BYTES &&
                ModelRepository.verifyGgufHeader(file)
            ) {
                Log.i(TAG, "Found verified prototype GGUF model at: $path (${file.length() / (1024 * 1024)} MB)")
                return file
            }
        }

        // Priority 2: Any valid imported GGUF file in internal models directory
        val modelsDir = File(context.filesDir, "models")
        if (modelsDir.exists()) {
            val validModelFiles = modelsDir.listFiles()?.filter { file ->
                file.isFile &&
                    file.name.endsWith(".gguf", ignoreCase = true) &&
                    !file.name.endsWith(".quarantined") &&
                    file.length() in minSize..ModelRepository.MAX_VALID_MODEL_SIZE_BYTES &&
                    ModelRepository.verifyGgufHeader(file)
            }

            val best = validModelFiles?.maxByOrNull { it.length() }
            if (best != null) {
                Log.i(TAG, "Found verified GGUF model in models dir: ${best.absolutePath} (${best.length() / (1024 * 1024)} MB)")
                return best
            }
        }

        return null
    }
}
