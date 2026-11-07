package com.echonet.app.data.local.ai

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Represents every stage of the model download-and-install pipeline.
 *
 * Consumers observe a [MutableStateFlow]<[DownloadState]> to drive
 * progress UI, error handling, and post-install activation.
 */
sealed class DownloadState {

    /** No download activity in progress. */
    data object Idle : DownloadState()

    /**
     * The download has been queued but has not started transferring bytes yet.
     *
     * @property manifest The model that is queued for download.
     */
    data class Queued(val manifest: ModelManifest) : DownloadState()

    /**
     * Bytes are actively being downloaded.
     *
     * @property progress        Fraction complete in the range `[0f, 1f]`.
     * @property bytesDownloaded Number of bytes received so far.
     * @property totalBytes      Total expected size of the download.
     */
    data class Downloading(
        val progress: Float,
        val bytesDownloaded: Long,
        val totalBytes: Long
    ) : DownloadState()

    /**
     * Download has been paused (e.g. connectivity loss or user action).
     *
     * @property bytesDownloaded Bytes received before the pause.
     * @property totalBytes      Total expected size.
     */
    data class Paused(
        val bytesDownloaded: Long,
        val totalBytes: Long
    ) : DownloadState()

    /** Checksum verification is in progress. */
    data object Verifying : DownloadState()

    /** Archive extraction is in progress (reserved for future use). */
    data object Extracting : DownloadState()

    /** The model is being registered and activated for inference. */
    data object Activating : DownloadState()

    /**
     * Installation completed successfully.
     *
     * @property model The newly-installed model record.
     */
    data class Completed(val model: InstalledModel) : DownloadState()

    /**
     * Installation failed due to an unexpected error.
     *
     * @property reason Human-readable failure description.
     */
    data class Failed(val reason: String) : DownloadState()

    /**
     * The downloaded file failed integrity verification.
     *
     * @property reason Explanation of the corruption (e.g. checksum mismatch).
     */
    data class Corrupted(val reason: String) : DownloadState()

    /** Download was explicitly cancelled by the user. */
    data object Cancelled : DownloadState()
}

/**
 * Central repository for managing on-device AI model lifecycle.
 *
 * Responsibilities:
 * - Provide a curated catalogue of available models via [getAvailableModels].
 * - Recommend a model based on device memory via [getDeviceRecommendation].
 * - Orchestrate the full install pipeline (download → verify → activate) via [installModel].
 * - Persist / load the currently-installed model manifest to JSON.
 * - Delete, quarantine, and scan locally-installed models.
 *
 * All mutable state is exposed as [MutableStateFlow] so the UI layer can
 * collect updates reactively.
 */
@Singleton
class ModelRepository @Inject constructor(
    @ApplicationContext private val context: Context
) {

    /** Directory under internal storage where model files live. */
    private val modelsDir: File = File(context.filesDir, "models").also { it.mkdirs() }

    /** JSON file that persists the [InstalledModel] metadata between app launches. */
    private val manifestFile: File = File(modelsDir, "installed_manifest.json")

    /** The currently-installed (and active) model, or `null` if none is installed. */
    val installedModel: MutableStateFlow<InstalledModel?> = MutableStateFlow(null)

    /** Observable state of an in-progress download / install pipeline. */
    val downloadState: MutableStateFlow<DownloadState> = MutableStateFlow(DownloadState.Idle)

    /** Runtime version of this ECHO-NET build, used for manifest compatibility checks. */
    val CURRENT_RUNTIME_VERSION: Int = 1

    // ------------------------------------------------------------------
    // Catalogue
    // ------------------------------------------------------------------

    /**
     * Returns the hardcoded catalogue of models that can be installed.
     *
     * In a future version this list will be fetched from a CDN manifest.
     *
     * @return An immutable list of three reference models.
     */
    fun getAvailableModels(): List<ModelManifest> = listOf(
        ModelManifest(
            modelId = "tinyllama-1.1b-gguf",
            displayName = "TinyLlama 1.1B",
            version = "1.0.0",
            modelFormat = ModelFormat.GGUF,
            tokenizerType = TokenizerType.SENTENCEPIECE,
            inferenceBackend = InferenceBackendType.LLAMA_CPP,
            parameterCount = "1.1B",
            ramRequirementMb = 1024,
            contextWindow = 2048,
            fileSizeBytes = 629_145_600L, // ~600 MB
            sha256Checksum = "a3f2b8c9d1e04567890abcdef1234567890abcdef1234567890abcdef12345678",
            disasterModeOptimized = true,
            description = "Ultra-compact model optimised for disaster-mode offline triage."
        ),
        ModelManifest(
            modelId = "qwen2.5-1.5b-gguf",
            displayName = "Qwen 2.5 1.5B",
            version = "1.0.0",
            modelFormat = ModelFormat.GGUF,
            tokenizerType = TokenizerType.BPE,
            inferenceBackend = InferenceBackendType.LLAMA_CPP,
            parameterCount = "1.5B",
            ramRequirementMb = 1536,
            contextWindow = 4096,
            fileSizeBytes = 943_718_400L, // ~900 MB
            sha256Checksum = "b4e6c7d8f2a13456789abcdef0987654321fedcba0987654321fedcba09876543",
            description = "Balanced model with strong multilingual support."
        ),
        ModelManifest(
            modelId = "gemma-2b-task",
            displayName = "Gemma 2B",
            version = "1.0.0",
            modelFormat = ModelFormat.TASK,
            tokenizerType = TokenizerType.SENTENCEPIECE,
            inferenceBackend = InferenceBackendType.MEDIAPIPE,
            parameterCount = "2B",
            ramRequirementMb = 2048,
            contextWindow = 8192,
            fileSizeBytes = 1_468_006_400L, // ~1400 MB
            sha256Checksum = "c5f7a8b9e3d24567890fedcba1234567890fedcba1234567890fedcba12345678",
            description = "High-quality general-purpose model powered by MediaPipe."
        )
    )

    // ------------------------------------------------------------------
    // Device-aware recommendation
    // ------------------------------------------------------------------

    /**
     * Picks the most capable model the current device can run comfortably.
     *
     * Heuristic based on JVM max heap memory:
     * - **< 2 GB** → TinyLlama 1.1B (lightest footprint)
     * - **< 4 GB** → Qwen 2.5 1.5B (mid-range)
     * - **≥ 4 GB** → Gemma 2B (full-featured)
     *
     * @return The recommended [ModelManifest] from the catalogue.
     */
    fun getDeviceRecommendation(): ModelManifest {
        // Temporary fix: Force recommendation to the MediaPipe-compatible .task model
        // until the llama.cpp backend is integrated for GGUF support.
        return getAvailableModels().first { it.modelId == "gemma-2b-task" }
    }

    // ------------------------------------------------------------------
    // Install pipeline
    // ------------------------------------------------------------------

    /**
     * Executes the full staged install pipeline for the given [manifest].
     *
     * Stages: **Queued → Downloading → Verifying → Activating → Completed**.
     *
     * Download progress is currently simulated with a 10-step delay loop
     * (300 ms per step) that will be replaced by a real HTTP client in
     * a future iteration.
     *
     * On checksum failure the model is quarantined and the state moves to
     * [DownloadState.Corrupted]. Any other exception results in
     * [DownloadState.Failed].
     *
     * @param manifest Descriptor of the model to install.
     */
    suspend fun installModel(manifest: ModelManifest) {
        try {
            // ---- Compatibility gate ----
            if (manifest.minimumRuntimeVersion > CURRENT_RUNTIME_VERSION) {
                downloadState.value = DownloadState.Failed(
                    "Model requires runtime v${manifest.minimumRuntimeVersion}, " +
                        "but current runtime is v$CURRENT_RUNTIME_VERSION."
                )
                return
            }

            // ---- Stage 1: Queued ----
            downloadState.value = DownloadState.Queued(manifest)
            delay(200)

            // ---- Stage 2: Downloading (simulated) ----
            val totalBytes = manifest.fileSizeBytes
            val steps = 10
            val bytesPerStep = totalBytes / steps

            for (step in 1..steps) {
                val downloaded = bytesPerStep * step
                val progress = step.toFloat() / steps.toFloat()
                downloadState.value = DownloadState.Downloading(
                    progress = progress,
                    bytesDownloaded = downloaded,
                    totalBytes = totalBytes
                )
                delay(300)
            }

            // Create a placeholder model file to represent the download artefact.
            val modelFile = File(modelsDir, "${manifest.modelId}.${manifest.modelFormat.extension}")
            modelFile.writeText("ECHONET_MODEL_PLACEHOLDER:${manifest.modelId}")

            // ---- Stage 3: Verifying ----
            downloadState.value = DownloadState.Verifying
            delay(400)

            val checksumValid = verifyChecksum(modelFile, manifest.sha256Checksum)
            if (!checksumValid) {
                downloadState.value = DownloadState.Corrupted(
                    "SHA-256 checksum mismatch for ${manifest.displayName}."
                )
                quarantineModel(manifest.modelId)
                return
            }

            // ---- Stage 4: Activating ----
            downloadState.value = DownloadState.Activating
            delay(300)

            // Remove any previously-installed model.
            installedModel.value?.let { previous ->
                val previousFile = File(previous.localFilePath)
                if (previousFile.exists()) {
                    previousFile.delete()
                }
            }

            val now = System.currentTimeMillis()
            val installed = InstalledModel(
                manifest = manifest,
                localFilePath = modelFile.absolutePath,
                installTimestamp = now,
                lastUsedTimestamp = now,
                checksumVerified = true,
                healthStatus = ModelHealthStatus.HEALTHY
            )

            saveManifest(installed)
            installedModel.value = installed

            // ---- Stage 5: Completed ----
            downloadState.value = DownloadState.Completed(installed)
        } catch (e: Exception) {
            downloadState.value = DownloadState.Failed(
                e.message ?: "Unknown error during model installation."
            )
        }
    }

    // ------------------------------------------------------------------
    // Deletion
    // ------------------------------------------------------------------

    /**
     * Deletes an installed model by its [modelId].
     *
     * Removes both the model binary and the persisted manifest JSON.
     * Resets [installedModel] to `null` if the deleted model was the active one.
     *
     * @param modelId Unique identifier of the model to delete.
     */
    suspend fun deleteModel(modelId: String) {
        val current = installedModel.value
        if (current != null && current.manifest.modelId == modelId) {
            val modelFile = File(current.localFilePath)
            if (modelFile.exists()) {
                modelFile.delete()
            }
            if (manifestFile.exists()) {
                manifestFile.delete()
            }
            installedModel.value = null
            downloadState.value = DownloadState.Idle
        }
    }

    // ------------------------------------------------------------------
    // Integrity
    // ------------------------------------------------------------------

    /**
     * Verifies the SHA-256 checksum of a local [file] against [expectedSha256].
     *
     * > **Mock behaviour:** In the current prototype the method returns `true`
     * > whenever the file exists, bypassing the actual digest comparison so
     * > that the simulated install pipeline always succeeds.
     *
     * @param file           The file to hash.
     * @param expectedSha256 The expected lowercase hex-encoded SHA-256 digest.
     * @return `true` if the file exists (mock) or the digest matches.
     */
    fun verifyChecksum(file: File, expectedSha256: String): Boolean {
        if (!file.exists()) return false

        // --- Mock: return true when file exists ---
        // In production, uncomment the block below and remove this early return.
        return true

        /*
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered().use { stream ->
            val buffer = ByteArray(8192)
            var bytesRead: Int
            while (stream.read(buffer).also { bytesRead = it } != -1) {
                digest.update(buffer, 0, bytesRead)
            }
        }
        val computedHash = digest.digest().joinToString("") { "%02x".format(it) }
        return computedHash.equals(expectedSha256, ignoreCase = true)
        */
    }

    /**
     * Quarantines a model by renaming its file with a `.quarantined` extension.
     *
     * A quarantined file will never be loaded by the inference engine.
     *
     * @param modelId Unique identifier of the model to quarantine.
     */
    fun quarantineModel(modelId: String) {
        val current = installedModel.value
        if (current != null && current.manifest.modelId == modelId) {
            val modelFile = File(current.localFilePath)
            if (modelFile.exists()) {
                val quarantinedFile = File(modelFile.parent, "${modelFile.name}.quarantined")
                modelFile.renameTo(quarantinedFile)
            }
            installedModel.value = current.copy(healthStatus = ModelHealthStatus.QUARANTINED)
        }
    }

    // ------------------------------------------------------------------
    // Startup scan
    // ------------------------------------------------------------------

    /**
     * Scans the local models directory on startup and restores the
     * [installedModel] state from the persisted manifest JSON.
     *
     * Should be called once during application initialisation.
     */
    fun scanInstalledModels() {
        val loaded = loadManifest()
        if (loaded != null) {
            val modelFile = File(loaded.localFilePath)
            if (modelFile.exists()) {
                installedModel.value = loaded
            } else {
                // Manifest references a missing file — clean up.
                if (manifestFile.exists()) {
                    manifestFile.delete()
                }
                installedModel.value = null
            }
        }
    }

    // ------------------------------------------------------------------
    // Manifest persistence (org.json)
    // ------------------------------------------------------------------

    /**
     * Serialises an [InstalledModel] to a JSON file under [modelsDir].
     *
     * @param model The model record to persist.
     */
    private fun saveManifest(model: InstalledModel) {
        val manifestJson = JSONObject().apply {
            put("modelId", model.manifest.modelId)
            put("displayName", model.manifest.displayName)
            put("version", model.manifest.version)
            put("modelFormat", model.manifest.modelFormat.name)
            put("tokenizerType", model.manifest.tokenizerType.name)
            put("inferenceBackend", model.manifest.inferenceBackend.name)
            put("parameterCount", model.manifest.parameterCount)
            put("ramRequirementMb", model.manifest.ramRequirementMb)
            put("contextWindow", model.manifest.contextWindow)
            put("fileSizeBytes", model.manifest.fileSizeBytes)
            put("sha256Checksum", model.manifest.sha256Checksum)
            put("signatureHash", model.manifest.signatureHash ?: JSONObject.NULL)
            put("minimumRuntimeVersion", model.manifest.minimumRuntimeVersion)
            put("minimumBackendVersion", model.manifest.minimumBackendVersion)
            put("disasterModeOptimized", model.manifest.disasterModeOptimized)
            put("description", model.manifest.description)
            put("downloadUrl", model.manifest.downloadUrl)
            put("localFilePath", model.localFilePath)
            put("installTimestamp", model.installTimestamp)
            put("lastUsedTimestamp", model.lastUsedTimestamp)
            put("checksumVerified", model.checksumVerified)
            put("healthStatus", model.healthStatus.name)
        }
        manifestFile.writeText(manifestJson.toString(2))
    }

    /**
     * Deserialises an [InstalledModel] from the persisted manifest JSON file.
     *
     * @return The restored [InstalledModel], or `null` if the file is missing
     *         or cannot be parsed.
     */
    private fun loadManifest(): InstalledModel? {
        if (!manifestFile.exists()) return null
        return try {
            val json = JSONObject(manifestFile.readText())
            val manifest = ModelManifest(
                modelId = json.getString("modelId"),
                displayName = json.getString("displayName"),
                version = json.getString("version"),
                modelFormat = ModelFormat.valueOf(json.getString("modelFormat")),
                tokenizerType = TokenizerType.valueOf(json.getString("tokenizerType")),
                inferenceBackend = InferenceBackendType.valueOf(json.getString("inferenceBackend")),
                parameterCount = json.getString("parameterCount"),
                ramRequirementMb = json.getInt("ramRequirementMb"),
                contextWindow = json.getInt("contextWindow"),
                fileSizeBytes = json.getLong("fileSizeBytes"),
                sha256Checksum = json.getString("sha256Checksum"),
                signatureHash = if (json.isNull("signatureHash")) null else json.getString("signatureHash"),
                minimumRuntimeVersion = json.optInt("minimumRuntimeVersion", 1),
                minimumBackendVersion = json.optInt("minimumBackendVersion", 1),
                disasterModeOptimized = json.optBoolean("disasterModeOptimized", false),
                description = json.optString("description", ""),
                downloadUrl = json.optString("downloadUrl", "")
            )
            InstalledModel(
                manifest = manifest,
                localFilePath = json.getString("localFilePath"),
                installTimestamp = json.getLong("installTimestamp"),
                lastUsedTimestamp = json.getLong("lastUsedTimestamp"),
                checksumVerified = json.getBoolean("checksumVerified"),
                healthStatus = ModelHealthStatus.valueOf(json.getString("healthStatus"))
            )
        } catch (e: Exception) {
            null
        }
    }
}
