package com.echonet.app.data.local.ai

/**
 * Supported on-device model file formats.
 *
 * Each format carries a canonical file extension used when storing
 * or scanning model files on the local filesystem.
 *
 * @property extension The file extension (without leading dot) associated with this format.
 */
enum class ModelFormat(val extension: String) {
    /** GGML / llama.cpp quantised format. */
    GGUF("gguf"),

    /** MediaPipe Task bundle format. */
    TASK("task"),

    /** MLC-LLM compiled model format. */
    MLC("mlc"),

    /** ONNX Runtime model format. */
    ONNX("onnx"),

    /** HuggingFace SafeTensors format. */
    SAFETENSORS("safetensors")
}

/**
 * Tokenizer algorithms supported by the on-device inference pipeline.
 */
enum class TokenizerType {
    /** Google SentencePiece (used by LLaMA, Gemma, etc.). */
    SENTENCEPIECE,

    /** Byte-Pair Encoding (used by GPT-family models). */
    BPE,

    /** OpenAI tiktoken encoding. */
    TIKTOKEN,

    /** Project-specific or third-party custom tokenizer. */
    CUSTOM
}

/**
 * Inference runtime backends available on-device.
 */
enum class InferenceBackendType {
    /** Google MediaPipe LLM Inference API. */
    MEDIAPIPE,

    /** llama.cpp via JNI / NDK bridge. */
    LLAMA_CPP,

    /** Machine Learning Compilation (MLC-LLM) runtime. */
    MLC,

    /** Microsoft ONNX Runtime Mobile. */
    ONNX_RUNTIME,

    /** PyTorch ExecuTorch runtime. */
    EXECUTORCH
}

/**
 * Health status of a locally-installed model file.
 */
enum class ModelHealthStatus {
    /** Checksum verified; model is ready for inference. */
    HEALTHY,

    /** Checksum mismatch or structural corruption detected. */
    CORRUPTED,

    /** Model has been quarantined and must not be loaded. */
    QUARANTINED,

    /** Health has not yet been determined (e.g. first scan pending). */
    UNKNOWN
}

/**
 * Immutable descriptor for an AI model that can be installed on-device.
 *
 * A [ModelManifest] contains every piece of metadata the runtime needs
 * to decide whether a model is compatible with the current device,
 * verify its integrity, and load it into memory.
 */
data class ModelManifest(
    val modelId: String,
    val displayName: String,
    val version: String,
    val modelFormat: ModelFormat,
    val tokenizerType: TokenizerType,
    val inferenceBackend: InferenceBackendType,
    val parameterCount: String,
    val ramRequirementMb: Int,
    val contextWindow: Int,
    val fileSizeBytes: Long,
    val sha256Checksum: String,
    val signatureHash: String? = null,
    val minimumRuntimeVersion: Int = 1,
    val minimumBackendVersion: Int = 1,
    val disasterModeOptimized: Boolean = false,
    val description: String = "",
    val downloadUrl: String = ""
)

/**
 * Represents a model that has been installed or sideloaded on the device.
 */
data class InstalledModel(
    val manifest: ModelManifest,
    val localFilePath: String,
    val installTimestamp: Long,
    val lastUsedTimestamp: Long,
    val checksumVerified: Boolean,
    val healthStatus: ModelHealthStatus
)

/**
 * Canonical Prototype Model: Qwen3-0.6B Q4_K_M GGUF.
 *
 * Sole approved generative language model for ECHO-NET prototype.
 * File size: ~484 MB (507,510,784 bytes), well within the 2 GB hard limit.
 * RAM allocation budget: < 1.5 GB (1024 MB nominal).
 * Bounded context window: 4096 tokens.
 * License: Apache 2.0.
 */
val QWEN3_0_6B_MANIFEST = ModelManifest(
    modelId = "qwen3-0.6b-q4_k_m",
    displayName = "Qwen3 0.6B (Q4_K_M GGUF)",
    version = "1.0.0",
    modelFormat = ModelFormat.GGUF,
    tokenizerType = TokenizerType.BPE,
    inferenceBackend = InferenceBackendType.LLAMA_CPP,
    parameterCount = "0.6B",
    ramRequirementMb = 1024,
    contextWindow = 4096,
    fileSizeBytes = 507_510_784L, // ~484 MB
    sha256Checksum = "c5b2a09c2a7a40df1fa33f389da6e16cf5a1db4b15091763efbe7b41b12b5b37",
    signatureHash = null,
    minimumRuntimeVersion = 1,
    minimumBackendVersion = 1,
    disasterModeOptimized = true,
    description = "Locked prototype offline model for natural-language assistance and non-critical conversational support.",
    downloadUrl = "https://huggingface.co/unsloth/Qwen3-0.6B-GGUF/resolve/main/Qwen3-0.6B-Q4_K_M.gguf"
)
