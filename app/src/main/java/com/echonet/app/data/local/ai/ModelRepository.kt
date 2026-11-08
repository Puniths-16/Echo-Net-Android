package com.echonet.app.data.local.ai

import android.content.Context
import android.net.Uri
import android.util.Log
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Represents every stage of the model download, sideload, and install pipeline.
 */
sealed class DownloadState {
    data object Idle : DownloadState()
    data class Queued(val manifest: ModelManifest) : DownloadState()
    data class Downloading(val progress: Float, val bytesDownloaded: Long, val totalBytes: Long) : DownloadState()
    data class Paused(val bytesDownloaded: Long, val totalBytes: Long) : DownloadState()
    data object Verifying : DownloadState()
    data object Extracting : DownloadState()
    data object Activating : DownloadState()
    data class Completed(val model: InstalledModel) : DownloadState()
    data class Failed(val reason: String) : DownloadState()
    data class Corrupted(val reason: String) : DownloadState()
    data object Cancelled : DownloadState()
}

/**
 * Central repository for managing the on-device prototype AI model lifecycle.
 *
 * Exclusively locked to the approved prototype model:
 * **Qwen3-0.6B Q4_K_M GGUF** (~484 MB, Apache 2.0).
 *
 * Fully adheres to the zero-download policy: large model binaries are never downloaded
 * during test runs or normal execution. Sideloading hooks allow importing via USB/MTP
 * or Storage Access Framework (SAF) file picker.
 */
@Singleton
class ModelRepository @Inject constructor(
    @ApplicationContext private val context: Context
) {
    companion object {
        private const val TAG = "ModelRepository"
        const val PROTOTYPE_MODEL_FILENAME = "qwen3-0.6b-q4_k_m.gguf"
        const val MIN_VALID_MODEL_SIZE_BYTES = 50_000_000L // 50 MB threshold for real binaries

        /**
         * Verifies that the candidate file starts with GGUF magic bytes:
         * 0x47, 0x47, 0x55, 0x46 (ASCII "GGUF").
         */
        fun verifyGgufHeader(file: File): Boolean {
            if (!file.exists() || !file.isFile || file.length() < 4) return false
            return try {
                file.inputStream().use { stream ->
                    val magic = ByteArray(4)
                    val read = stream.read(magic)
                    read == 4 &&
                        magic[0] == 0x47.toByte() &&
                        magic[1] == 0x47.toByte() &&
                        magic[2] == 0x55.toByte() &&
                        magic[3] == 0x46.toByte()
                }
            } catch (e: Exception) {
                Log.e(TAG, "GGUF magic bytes check failed", e)
                false
            }
        }

        /**
         * Verifies the SHA-256 checksum of a local file by computing its actual cryptographic hash.
         */
        fun verifyChecksum(file: File, expectedSha256: String): Boolean {
            if (!file.exists() || !file.isFile) return false
            return try {
                val digest = MessageDigest.getInstance("SHA-256")
                file.inputStream().buffered().use { stream ->
                    val buffer = ByteArray(65536)
                    var bytesRead: Int
                    while (stream.read(buffer).also { bytesRead = it } != -1) {
                        digest.update(buffer, 0, bytesRead)
                    }
                }
                val computedHash = digest.digest().joinToString("") { "%02x".format(it) }
                computedHash.equals(expectedSha256, ignoreCase = true)
            } catch (e: Exception) {
                Log.e(TAG, "Checksum verification error", e)
                false
            }
        }
    }

    /** Internal models directory. */
    val modelsDir: File = File(context.filesDir, "models").also { it.mkdirs() }

    /** JSON file persisting installed model metadata between app launches. */
    private val manifestFile: File = File(modelsDir, "installed_manifest.json")

    /** The currently-installed and active model descriptor, or `null` if not installed. */
    val installedModel: MutableStateFlow<InstalledModel?> = MutableStateFlow(null)

    /** Observable state of model installation / sideloading operations. */
    val downloadState: MutableStateFlow<DownloadState> = MutableStateFlow(DownloadState.Idle)

    val CURRENT_RUNTIME_VERSION: Int = 1

    init {
        scanInstalledModels()
    }

    // ------------------------------------------------------------------
    // Prototype Model Definition (Locked to Qwen3-0.6B Q4_K_M GGUF)
    // ------------------------------------------------------------------

    /**
     * Returns the locked prototype catalogue containing exclusively Qwen3-0.6B Q4_K_M GGUF.
     */
    fun getAvailableModels(): List<ModelManifest> = listOf(QWEN3_0_6B_MANIFEST)

    /**
     * Returns the default prototype model recommendation.
     */
    fun getDeviceRecommendation(): ModelManifest = QWEN3_0_6B_MANIFEST

    /**
     * Returns true if a valid model is installed and ready for inference.
     */
    fun isModelInstalled(): Boolean {
        val current = installedModel.value ?: return false
        val file = File(current.localFilePath)
        return file.exists() && file.length() >= MIN_VALID_MODEL_SIZE_BYTES && verifyGgufHeader(file) && current.healthStatus == ModelHealthStatus.HEALTHY
    }

    // ------------------------------------------------------------------
    // Sideloading Hooks
    // ------------------------------------------------------------------

    /**
     * Scans standard sideload locations for pre-placed model files:
     * 1. `/Android/data/com.echonet.app/files/models/qwen3-0.6b-q4_k_m.gguf`
     * 2. `context.filesDir/models/qwen3-0.6b-q4_k_m.gguf`
     * 3. `/sdcard/Download/qwen3-0.6b-q4_k_m.gguf`
     *
     * If a valid file is discovered, registers it as an [InstalledModel].
     */
    fun scanSideloadedModel(): InstalledModel? {
        val candidateLocations = listOfNotNull(
            context.getExternalFilesDir("models")?.let { File(it, PROTOTYPE_MODEL_FILENAME) },
            File(modelsDir, PROTOTYPE_MODEL_FILENAME),
            File("/sdcard/Download", PROTOTYPE_MODEL_FILENAME),
            File("/sdcard/Download/models", PROTOTYPE_MODEL_FILENAME)
        )

        for (candidate in candidateLocations) {
            if (candidate.exists() && candidate.isFile && candidate.length() >= MIN_VALID_MODEL_SIZE_BYTES) {
                if (!verifyGgufHeader(candidate)) {
                    Log.w(TAG, "Sideload candidate ${candidate.absolutePath} rejected: invalid GGUF header magic")
                    continue
                }
                val checksumValid = verifyChecksum(candidate, QWEN3_0_6B_MANIFEST.sha256Checksum)
                if (!checksumValid) {
                    Log.w(TAG, "Sideload candidate ${candidate.absolutePath} rejected: SHA-256 mismatch")
                    continue
                }

                Log.i(TAG, "Discovered sideloaded model at: ${candidate.absolutePath} (${candidate.length() / (1024 * 1024)} MB)")
                val now = System.currentTimeMillis()
                val installed = InstalledModel(
                    manifest = QWEN3_0_6B_MANIFEST,
                    localFilePath = candidate.absolutePath,
                    installTimestamp = now,
                    lastUsedTimestamp = now,
                    checksumVerified = true,
                    healthStatus = ModelHealthStatus.HEALTHY
                )
                saveManifest(installed)
                installedModel.value = installed
                downloadState.value = DownloadState.Completed(installed)
                return installed
            }
        }
        return null
    }

    /**
     * Sideloads a model from an existing local file.
     * Copies or links the file into the internal models directory and registers it.
     */
    suspend fun sideloadModelFromFile(sourceFile: File): Result<InstalledModel> = withContext(Dispatchers.IO) {
        try {
            if (!sourceFile.exists() || !sourceFile.isFile) {
                return@withContext Result.failure(IllegalArgumentException("Source file does not exist: ${sourceFile.absolutePath}"))
            }

            if (sourceFile.length() < MIN_VALID_MODEL_SIZE_BYTES) {
                return@withContext Result.failure(IllegalArgumentException("File too small (${sourceFile.length()} bytes) to be a valid model binary"))
            }

            if (!verifyGgufHeader(sourceFile)) {
                return@withContext Result.failure(IllegalArgumentException("Invalid GGUF header: magic bytes missing or corrupted"))
            }

            downloadState.value = DownloadState.Verifying
            val checksumValid = verifyChecksum(sourceFile, QWEN3_0_6B_MANIFEST.sha256Checksum)
            if (!checksumValid) {
                val error = "Checksum mismatch: file SHA-256 does not match manifest ${QWEN3_0_6B_MANIFEST.sha256Checksum}"
                downloadState.value = DownloadState.Corrupted(error)
                return@withContext Result.failure(IllegalStateException(error))
            }

            val destFile = File(modelsDir, PROTOTYPE_MODEL_FILENAME)
            if (sourceFile.absolutePath != destFile.absolutePath) {
                sourceFile.copyTo(destFile, overwrite = true)
            }

            downloadState.value = DownloadState.Activating
            val now = System.currentTimeMillis()
            val installed = InstalledModel(
                manifest = QWEN3_0_6B_MANIFEST,
                localFilePath = destFile.absolutePath,
                installTimestamp = now,
                lastUsedTimestamp = now,
                checksumVerified = true,
                healthStatus = ModelHealthStatus.HEALTHY
            )

            saveManifest(installed)
            installedModel.value = installed
            downloadState.value = DownloadState.Completed(installed)
            Result.success(installed)
        } catch (e: Exception) {
            Log.e(TAG, "Sideload from file failed", e)
            downloadState.value = DownloadState.Failed(e.message ?: "Sideload failed")
            Result.failure(e)
        }
    }

    /**
     * Sideloads a model binary from a Storage Access Framework (SAF) URI selected by the user.
     * Streams bytes in 64 KB chunks to internal storage while computing SHA-256.
     */
    suspend fun importModelFromUri(uri: Uri): Result<InstalledModel> = withContext(Dispatchers.IO) {
        try {
            downloadState.value = DownloadState.Downloading(progress = 0f, bytesDownloaded = 0L, totalBytes = QWEN3_0_6B_MANIFEST.fileSizeBytes)

            val destFile = File(modelsDir, PROTOTYPE_MODEL_FILENAME)
            val inputStream = context.contentResolver.openInputStream(uri)
                ?: return@withContext Result.failure(IllegalStateException("Could not open input stream for URI: $uri"))

            val digest = MessageDigest.getInstance("SHA-256")
            var bytesCopied = 0L

            inputStream.buffered().use { input ->
                FileOutputStream(destFile).buffered().use { output ->
                    val buffer = ByteArray(65536) // 64 KB buffer
                    var bytesRead: Int
                    while (input.read(buffer).also { bytesRead = it } != -1) {
                        output.write(buffer, 0, bytesRead)
                        digest.update(buffer, 0, bytesRead)
                        bytesCopied += bytesRead
                        val progress = (bytesCopied.toFloat() / QWEN3_0_6B_MANIFEST.fileSizeBytes.toFloat()).coerceIn(0f, 1f)
                        downloadState.value = DownloadState.Downloading(
                            progress = progress,
                            bytesDownloaded = bytesCopied,
                            totalBytes = QWEN3_0_6B_MANIFEST.fileSizeBytes
                        )
                    }
                }
            }

            if (destFile.length() < MIN_VALID_MODEL_SIZE_BYTES) {
                destFile.delete()
                val error = "Imported file is too small (${destFile.length()} bytes) to be a valid GGUF model binary."
                downloadState.value = DownloadState.Corrupted(error)
                return@withContext Result.failure(IllegalStateException(error))
            }

            if (!verifyGgufHeader(destFile)) {
                destFile.delete()
                val error = "Imported file has invalid GGUF magic bytes."
                downloadState.value = DownloadState.Corrupted(error)
                return@withContext Result.failure(IllegalStateException(error))
            }

            downloadState.value = DownloadState.Verifying
            val hash = digest.digest().joinToString("") { "%02x".format(it) }
            Log.i(TAG, "Model imported successfully. Size: $bytesCopied bytes. Computed SHA-256: $hash")

            if (!hash.equals(QWEN3_0_6B_MANIFEST.sha256Checksum, ignoreCase = true)) {
                destFile.delete()
                val error = "Checksum mismatch: computed $hash vs expected ${QWEN3_0_6B_MANIFEST.sha256Checksum}"
                downloadState.value = DownloadState.Corrupted(error)
                return@withContext Result.failure(IllegalStateException(error))
            }

            downloadState.value = DownloadState.Activating
            val now = System.currentTimeMillis()
            val installed = InstalledModel(
                manifest = QWEN3_0_6B_MANIFEST,
                localFilePath = destFile.absolutePath,
                installTimestamp = now,
                lastUsedTimestamp = now,
                checksumVerified = true,
                healthStatus = ModelHealthStatus.HEALTHY
            )

            saveManifest(installed)
            installedModel.value = installed
            downloadState.value = DownloadState.Completed(installed)
            Result.success(installed)
        } catch (e: Exception) {
            Log.e(TAG, "Import from URI failed", e)
            downloadState.value = DownloadState.Failed(e.message ?: "Import failed")
            Result.failure(e)
        }
    }

    /**
     * Backward-compatible installation method.
     *
     * Instead of a simulated download loop with fake placeholders, this verifies whether
     * the model file exists on disk (or in sideload locations). If present, activates it.
     * If absent, informs the caller that direct network download is disabled and sideloading is required.
     */
    suspend fun installModel(manifest: ModelManifest) {
        // First check if already present on disk
        val existing = scanSideloadedModel()
        if (existing != null) {
            installedModel.value = existing
            downloadState.value = DownloadState.Completed(existing)
            return
        }

        val targetFile = File(modelsDir, PROTOTYPE_MODEL_FILENAME)
        if (targetFile.exists() && targetFile.length() >= MIN_VALID_MODEL_SIZE_BYTES && verifyGgufHeader(targetFile) && verifyChecksum(targetFile, manifest.sha256Checksum)) {
            val now = System.currentTimeMillis()
            val installed = InstalledModel(
                manifest = manifest,
                localFilePath = targetFile.absolutePath,
                installTimestamp = now,
                lastUsedTimestamp = now,
                checksumVerified = true,
                healthStatus = ModelHealthStatus.HEALTHY
            )
            saveManifest(installed)
            installedModel.value = installed
            downloadState.value = DownloadState.Completed(installed)
            return
        }

        // Direct network download is prohibited in ECHO-NET prototype
        downloadState.value = DownloadState.Failed(
            "Network model downloading is disabled in ECHO-NET. " +
            "Please sideload ${manifest.displayName} (~484 MB) via USB to /Android/data/com.echonet.app/files/models/ " +
            "or import the .gguf file using the file picker."
        )
    }

    /**
     * Deletes the currently installed model.
     */
    suspend fun deleteModel(modelId: String) = withContext(Dispatchers.IO) {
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

    fun verifyGgufHeader(file: File): Boolean = Companion.verifyGgufHeader(file)
    fun verifyChecksum(file: File, expectedSha256: String): Boolean = Companion.verifyChecksum(file, expectedSha256)

    /**
     * Quarantines an untrusted or corrupted model file.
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

    /**
     * Scans the local models directory and restores [installedModel] state from persisted manifest.
     */
    fun scanInstalledModels() {
        val loaded = loadManifest()
        if (loaded != null) {
            val modelFile = File(loaded.localFilePath)
            if (modelFile.exists() && modelFile.length() >= MIN_VALID_MODEL_SIZE_BYTES) {
                installedModel.value = loaded
                return
            } else {
                if (manifestFile.exists()) {
                    manifestFile.delete()
                }
                installedModel.value = null
            }
        }
        // If manifest was missing, check sideload locations
        scanSideloadedModel()
    }

    private fun saveManifest(model: InstalledModel) {
        try {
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
        } catch (e: Exception) {
            Log.e(TAG, "Failed to save model manifest", e)
        }
    }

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
            Log.w(TAG, "Failed to load manifest", e)
            null
        }
    }
}
