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
 * Singleton service that manages local LLM inference via MediaPipe GenAI.
 *
 * Implements [InferenceBackend] to support future backend migration.
 * Integrates with [AiRuntimeGuard] for thermal/battery protection
 * and [AiRuntimeLogger] for local analytics.
 *
 * Uses [Mutex] for isolated coroutine scopes to prevent duplicate
 * inference streams and orphaned generation jobs.
 */
@Singleton
class LlmInferenceService @Inject constructor(
    @ApplicationContext private val context: Context,
    private val runtimeGuard: AiRuntimeGuard,
    private val runtimeLogger: AiRuntimeLogger
) : InferenceBackend {

    companion object {
        private const val TAG = "LlmInferenceService"
        private const val MAX_TOKENS = 1024
        private const val TOP_K = 40
        private const val TEMPERATURE = 0.8f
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

                // Enforce backend/format compatibility BEFORE loading
                if (manifest.inferenceBackend != backendType) {
                    val errorMsg = "Backend mismatch:\n${manifest.modelFormat} format requires ${manifest.inferenceBackend.name} runtime."
                    Log.e(TAG, errorMsg)
                    _state.value = LlmState.Error(message = errorMsg)
                    return@withContext false
                }

                // Unload any existing model first
                unloadModel()

                _state.value = LlmState.LoadingTokenizer
                Log.d(TAG, "State: LoadingTokenizer")

                // Configure conservative options
                val conservativeMaxTokens = 512
                val optionsBuilder = LlmInference.LlmInferenceOptions.builder()
                    .setModelPath(modelFile.absolutePath)
                    .setMaxTokens(conservativeMaxTokens)
                
                // Note: LlmInferenceOptions doesn't currently expose thread counts via builder, 
                // but we restrict max tokens severely.
                val options = optionsBuilder.build()

                _state.value = LlmState.AllocatingMemory
                Log.d(TAG, "State: AllocatingMemory")
                Log.d(TAG, "Requesting max tokens: $conservativeMaxTokens")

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
                
                // Do not swallow exceptions: propagate the full stacktrace
                _state.value = LlmState.Error(e.stackTraceToString())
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

    /**
     * Locates a model on known legacy paths and loads it.
     * Preserved for backward compatibility. New code should use [loadModel].
     */
    suspend fun initialize(context: Context) {
        val current = _state.value
        if (current is LlmState.Ready || current is LlmState.Loading || current is LlmState.Initializing) return

        withContext(Dispatchers.IO) {
            try {
                _state.value = LlmState.Initializing
                Log.d(TAG, "=== RUNTIME DIAGNOSTIC: BEGIN LEGACY INITIALIZATION ===")

                val modelFile = resolveModelFile(context)
                if (modelFile == null) {
                    Log.w(TAG, "Model file not found on any known path")
                    _state.value = LlmState.NotLoaded
                    return@withContext
                }

                Log.d(TAG, "Path: ${modelFile.absolutePath}")
                Log.d(TAG, "Exists: ${modelFile.exists()}")
                Log.d(TAG, "Size: ${modelFile.length()} bytes")

                _state.value = LlmState.LoadingTokenizer
                Log.d(TAG, "State: LoadingTokenizer")

                val conservativeMaxTokens = 512
                val options = LlmInference.LlmInferenceOptions.builder()
                    .setModelPath(modelFile.absolutePath)
                    .setMaxTokens(conservativeMaxTokens)
                    .build()

                _state.value = LlmState.AllocatingMemory
                Log.d(TAG, "State: AllocatingMemory")
                Log.d(TAG, "Requesting max tokens: $conservativeMaxTokens")

                llmInference = LlmInference.createFromOptions(context, options)

                _state.value = LlmState.Ready
                Log.i(TAG, "Legacy model loaded successfully")
                Log.d(TAG, "=== RUNTIME DIAGNOSTIC: END LEGACY INITIALIZATION SUCCESS ===")
            } catch (e: Exception) {
                Log.e(TAG, "=== RUNTIME DIAGNOSTIC: LEGACY INITIALIZATION CRASHED ===")
                Log.e(TAG, "Exception: ${e.message}", e)
                _state.value = LlmState.Error(e.stackTraceToString())
            }
        }
    }

    // ── InferenceBackend: TokenStreamer ───────────────────────────────

    override fun streamTokens(prompt: String): Flow<String> = flow {
        inferenceMutex.withLock {
            val inference = llmInference ?: return@flow

            // Check runtime guard before starting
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

    /**
     * Legacy streaming method for backward compatibility with AiAidViewModel.
     */
    fun generateResponseStream(prompt: String): Flow<String> = streamTokens(prompt)

    // ── InferenceBackend: Full Response ──────────────────────────────

    override suspend fun generateResponse(prompt: String): String {
        return inferenceMutex.withLock {
            val inference = llmInference
                ?: return@withLock "⚠️ The AI model is not loaded."

            if (runtimeGuard.shouldForceFallback()) {
                runtimeLogger.logFallbackActivation("Runtime guard forced fallback")
                return@withLock "⚠️ Device is under thermal/battery stress. Using emergency fallback."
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

    // ── InferenceBackend: Cancellation ───────────────────────────────

    override fun cancel() {
        activeJob?.cancel()
        activeJob = null
    }

    // ── Helpers ──────────────────────────────────────────────────────

    private fun resolveModelFile(context: Context): File? {
        // Minimum file size for a valid model (1 MB) — filters out placeholder/mock files
        val MIN_MODEL_SIZE_BYTES = 1_000_000L

        // Priority 1: Known sideloaded model paths (real model binaries)
        val sdcardPaths = listOf(
            "/sdcard/Download/gemma-2b-it-gpu-int4.bin",
            "/sdcard/Download/gemma-2b-it-cpu-int4.bin",
            "/sdcard/Download/gemma-2b-it-gpu-int8.bin",
            "/sdcard/Download/gemma-2b-it-cpu-int8.bin",
            File(context.filesDir, "models/gemma.bin").absolutePath
        )

        for (path in sdcardPaths) {
            val file = File(path)
            if (file.exists() && file.isFile && file.length() >= MIN_MODEL_SIZE_BYTES) {
                Log.i(TAG, "Found real model at: $path (${file.length() / (1024 * 1024)} MB)")
                return file
            }
        }

        // Priority 2: Scan the internal models directory for valid large files
        val modelsDir = File(context.filesDir, "models")
        if (modelsDir.exists()) {
            val validModelFiles = modelsDir.listFiles()?.filter { file ->
                file.isFile &&
                !file.name.endsWith(".quarantined") &&
                !file.name.endsWith(".json") &&
                file.length() >= MIN_MODEL_SIZE_BYTES // Skip placeholders
            }

            if (!validModelFiles.isNullOrEmpty()) {
                val best = validModelFiles.maxByOrNull { it.length() }
                if (best != null) {
                    Log.i(TAG, "Found model in models dir: ${best.absolutePath} (${best.length() / (1024 * 1024)} MB)")
                    return best
                }
            }
        }

        Log.w(TAG, "No valid model file found on any path")
        return null
    }
}
