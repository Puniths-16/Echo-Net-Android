package com.echonet.app.data.local.ai

import android.content.Context
import android.util.Log
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Centralized AI runtime coordinator.
 *
 * This is the SINGLE SOURCE OF TRUTH for whether the on-device LLM
 * is loaded, generating, or unavailable. Both AiAidScreen and
 * AiModelsScreen observe the same [runtimeState] from this manager.
 *
 * Responsibilities:
 * - Bridge between [ModelRepository] (storage) and [LlmInferenceService] (runtime)
 * - Auto-load model at startup
 * - Immediate runtime activation after model install (no restart required)
 * - Inference health-check via hidden test prompt
 * - Shared observable state for all screens
 */
@Singleton
class AiRuntimeManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val modelRepository: ModelRepository,
    private val llmService: LlmInferenceService,
    private val runtimeLogger: AiRuntimeLogger
) {

    companion object {
        private const val TAG = "AiRuntimeManager"
        private const val MIN_MODEL_SIZE_BYTES = 1_000_000L // 1 MB — real models are 100s of MB
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    /** Observable runtime state — shared by ALL screens. */
    val runtimeState: StateFlow<LlmState> get() = llmService.state

    /** Tracks the file path of the successfully loaded model (for debug). */
    private val _loadedModelPath = MutableStateFlow<String?>(null)
    val loadedModelPath: StateFlow<String?> = _loadedModelPath.asStateFlow()

    /** Whether the last health-check passed. */
    private val _healthCheckPassed = MutableStateFlow(false)
    val healthCheckPassed: StateFlow<Boolean> = _healthCheckPassed.asStateFlow()

    /** Human-readable description of last init attempt for debug panel. */
    private val _lastInitLog = MutableStateFlow("Not initialized")
    val lastInitLog: StateFlow<String> = _lastInitLog.asStateFlow()

    // ═══════════════════════════════════════════════════════════════════
    //  STARTUP — called once from Application or ViewModel init
    // ═══════════════════════════════════════════════════════════════════

    /**
     * Master initialization: scans for models and loads the best available.
     *
     * Resolution order:
     * 1. Repository model → load via [LlmInferenceService.loadModel]
     * 2. Legacy sideloaded models at /sdcard/Download/ → load via [LlmInferenceService.initialize]
     *
     * After loading, runs a health-check inference to confirm token generation.
     */
    fun initializeRuntime() {
        scope.launch {
            if (llmService.state.value is LlmState.Ready) {
                _lastInitLog.value = "Already loaded"
                Log.i(TAG, "Runtime already initialized")
                return@launch
            }

            _lastInitLog.value = "Scanning for models..."
            Log.i(TAG, "=== AiRuntimeManager: BEGIN INIT ===")

            // Step 1: Scan repository for installed model off the Main thread
            withContext(Dispatchers.IO) {
                modelRepository.scanInstalledModels()
            }
            val installed = modelRepository.installedModel.value

            // Step 2: Try repository model first
            if (installed != null) {
                val modelFile = File(installed.localFilePath)
                val (exists, fileSize, canRead) = withContext(Dispatchers.IO) {
                    Triple(modelFile.exists(), modelFile.length(), modelFile.canRead())
                }
                Log.i(TAG, "Repository model: ${installed.manifest.displayName}")
                Log.i(TAG, "  Path: ${installed.localFilePath}")
                Log.i(TAG, "  Exists: $exists")
                Log.i(TAG, "  Size: $fileSize bytes")
                Log.i(TAG, "  Readable: $canRead")

                if (exists && fileSize >= MIN_MODEL_SIZE_BYTES && canRead) {
                    _lastInitLog.value = "Loading ${installed.manifest.displayName}..."
                    val loaded = llmService.loadModel(modelFile, installed.manifest)
                    if (loaded) {
                        _loadedModelPath.value = modelFile.absolutePath
                        _lastInitLog.value = "Loaded: ${installed.manifest.displayName}"
                        Log.i(TAG, "✅ Repository model loaded successfully")
                        runHealthCheck()
                        return@launch
                    }
                    Log.w(TAG, "❌ Repository model failed to load")
                    _lastInitLog.value = "Repository model failed — scanning legacy paths..."
                } else {
                    val reason = when {
                        !modelFile.exists() -> "file missing"
                        modelFile.length() < MIN_MODEL_SIZE_BYTES -> "file too small (${modelFile.length()} bytes, placeholder?)"
                        !modelFile.canRead() -> "file not readable"
                        else -> "unknown"
                    }
                    Log.w(TAG, "Repository model unusable: $reason")
                    _lastInitLog.value = "Repository model: $reason — trying legacy..."
                }
            } else {
                Log.i(TAG, "No repository model found")
                _lastInitLog.value = "No repository model — scanning legacy paths..."
            }

            // Step 3: Legacy path scan — finds real model binaries
            Log.i(TAG, "Scanning legacy paths for real model binaries...")
            llmService.initialize(context)

            // Check result
            when (val finalState = llmService.state.value) {
                is LlmState.Ready -> {
                    _lastInitLog.value = "Loaded from legacy path"
                    Log.i(TAG, "✅ Legacy model loaded successfully")
                    runHealthCheck()
                }
                is LlmState.Error -> {
                    _lastInitLog.value = "Failed: ${finalState.message}"
                    Log.e(TAG, "❌ All model loading failed: ${finalState.message}")
                }
                is LlmState.NotLoaded -> {
                    _lastInitLog.value = "No model file found anywhere"
                    Log.w(TAG, "No model file found on any path")
                }
                else -> {
                    _lastInitLog.value = "Unexpected state: $finalState"
                }
            }

            Log.i(TAG, "=== AiRuntimeManager: END INIT (state=${llmService.state.value}) ===")
        }
    }

    // ═══════════════════════════════════════════════════════════════════
    //  POST-INSTALL ACTIVATION — no restart required
    // ═══════════════════════════════════════════════════════════════════

    /**
     * Called immediately after [ModelRepository.installModel] completes.
     * Tries to load the newly-installed model into the runtime.
     */
    fun activateAfterInstall() {
        scope.launch {
            val installed = modelRepository.installedModel.value ?: return@launch
            val modelFile = File(installed.localFilePath)

            val fileReady = withContext(Dispatchers.IO) {
                modelFile.exists() && modelFile.length() >= MIN_MODEL_SIZE_BYTES
            }
            Log.i(TAG, "Post-install activation: ${installed.manifest.displayName}")
            Log.i(TAG, "  Path: ${installed.localFilePath}")

            if (fileReady) {
                _lastInitLog.value = "Activating ${installed.manifest.displayName}..."
                val loaded = llmService.loadModel(modelFile, installed.manifest)
                if (loaded) {
                    _loadedModelPath.value = modelFile.absolutePath
                    _lastInitLog.value = "Active: ${installed.manifest.displayName}"
                    Log.i(TAG, "✅ Post-install activation successful")
                    runHealthCheck()
                    return@launch
                }
            }

            // Model file is a placeholder — try legacy paths
            Log.w(TAG, "Installed file is a placeholder, trying legacy paths...")
            _lastInitLog.value = "Placeholder detected — scanning legacy..."
            llmService.initialize(context)

            if (llmService.state.value is LlmState.Ready) {
                _lastInitLog.value = "Active via legacy path"
                runHealthCheck()
            } else {
                _lastInitLog.value = "No loadable model found"
            }
        }
    }

    // ═══════════════════════════════════════════════════════════════════
    //  POST-DELETE — unload runtime
    // ═══════════════════════════════════════════════════════════════════

    fun deactivateAfterDelete() {
        scope.launch {
            llmService.unloadModel()
            _loadedModelPath.value = null
            _healthCheckPassed.value = false
            _lastInitLog.value = "Model unloaded"
            Log.i(TAG, "Runtime deactivated after model delete")
        }
    }

    // ═══════════════════════════════════════════════════════════════════
    //  HEALTH CHECK — tiny hidden inference to confirm token generation
    // ═══════════════════════════════════════════════════════════════════

    private suspend fun runHealthCheck() {
        if (llmService.state.value !is LlmState.Ready) {
            _healthCheckPassed.value = false
            return
        }

        try {
            Log.i(TAG, "=== RUNTIME DIAGNOSTIC: WARMUP STARTED ===")
            _lastInitLog.value = "Warming up inference engine..."
            // We can't directly set LlmInferenceService's state since it's an internal flow,
            // but we track our health check success independently.
            
            val testPrompt = "Respond with OK"
            var received = false

            llmService.generateResponseStream(testPrompt).collect { token ->
                if (token.isNotBlank()) {
                    received = true
                }
            }

            _healthCheckPassed.value = received
            if (received) {
                Log.i(TAG, "✅ Health-check passed — token generation confirmed")
                _lastInitLog.value = "Active: Tokens generating OK"
                Log.d(TAG, "=== RUNTIME DIAGNOSTIC: WARMUP SUCCESS ===")
            } else {
                Log.w(TAG, "⚠️ Health-check: no tokens received")
                _lastInitLog.value = "Active, but tokens failing"
            }
        } catch (e: Exception) {
            Log.e(TAG, "=== RUNTIME DIAGNOSTIC: WARMUP CRASHED ===")
            Log.e(TAG, "Exception: ${e.message}", e)
            _healthCheckPassed.value = false
            _lastInitLog.value = "Warmup crashed: ${e.message}"
        }
    }

    /**
     * Convenience: is the LLM actually ready for inference?
     */
    fun isReady(): Boolean = llmService.state.value is LlmState.Ready
}
