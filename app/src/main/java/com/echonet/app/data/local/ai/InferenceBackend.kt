package com.echonet.app.data.local.ai

import kotlinx.coroutines.flow.Flow
import java.io.File

/**
 * Streams tokens one-by-one as they are produced by the inference engine.
 *
 * Each emitted [String] is a partial token/chunk. Collectors should
 * concatenate emissions to build the full response.
 */
interface TokenStreamer {
    fun streamTokens(prompt: String): Flow<String>
}

/**
 * Manages the lifecycle of loading/unloading a model file into memory.
 */
interface ModelLoader {
    /**
     * Loads the model from [modelFile] using the configuration in [manifest].
     * @return true if loading succeeded, false otherwise.
     */
    suspend fun loadModel(modelFile: File, manifest: ModelManifest): Boolean

    /**
     * Unloads the currently loaded model from memory, freeing all resources.
     * Safe to call even if no model is loaded.
     */
    suspend fun unloadModel()

    /**
     * @return true if a model is currently loaded and ready for inference.
     */
    fun isLoaded(): Boolean
}

/**
 * Unified inference backend interface.
 *
 * Combines [TokenStreamer] (for streaming generation) and [ModelLoader]
 * (for lifecycle management) into a single contract that any backend
 * (MediaPipe, llama.cpp, MLC, ONNX, ExecuTorch) must implement.
 *
 * This abstraction allows future backend migration without rewriting
 * the app architecture.
 */
interface InferenceBackend : TokenStreamer, ModelLoader {

    /** The type of backend this implementation provides. */
    val backendType: InferenceBackendType

    /**
     * Generates a complete response for the given [prompt].
     * This is a suspending call that blocks until the full response is produced.
     */
    suspend fun generateResponse(prompt: String): String

    /**
     * Cancels any in-progress inference job.
     * Safe to call even if no inference is running.
     */
    fun cancel()
}
