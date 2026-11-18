package com.echonet.app.data.local.ai

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Log
import com.echonet.app.data.local.datastore.PreferencesManager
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
 * Adheres to the zero-network-download policy: users import the `.gguf` file via
 * the SAF Document Picker (`importModelFromUri`) or USB/MTP sideloading (`scanSideloadedModel`).
 */
@Singleton
class ModelRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val preferencesManager: PreferencesManager?
) {
    constructor(context: Context) : this(context, null)

    companion object {
        private const val TAG = "ModelRepository"
        const val PROTOTYPE_MODEL_FILENAME = "qwen3-0.6b-q4_k_m.gguf"
        const val MIN_VALID_MODEL_SIZE_BYTES = 50_000_000L // 50 MB threshold for real binaries
        const val MAX_VALID_MODEL_SIZE_BYTES = 2_000_000_000L // 2 GB hard safety cap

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
                    isGgufMagic(magic, read)
                }
            } catch (e: Exception) {
                Log.e(TAG, "GGUF magic bytes check failed", e)
                false
            }
        }

        fun isGgufMagic(bytes: ByteArray, validLength: Int = bytes.size): Boolean {
            return validLength >= 4 &&
                bytes[0] == 0x47.toByte() &&
                bytes[1] == 0x47.toByte() &&
                bytes[2] == 0x55.toByte() &&
                bytes[3] == 0x46.toByte()
        }

        /**
         * Computes the SHA-256 hex digest of a local file.
         */
        fun computeSha256(file: File): String? {
            if (!file.exists() || !file.isFile) return null
            return try {
                val digest = MessageDigest.getInstance("SHA-256")
                file.inputStream().buffered().use { stream ->
                    val buffer = ByteArray(65536)
                    var bytesRead: Int
                    while (stream.read(buffer).also { bytesRead = it } != -1) {
                        digest.update(buffer, 0, bytesRead)
                    }
                }
                digest.digest().joinToString("") { "%02x".format(it) }
            } catch (e: Exception) {
                Log.e(TAG, "SHA-256 computation error", e)
                null
            }
        }

        /**
         * Verifies the SHA-256 checksum of a local file by computing its actual cryptographic hash.
         */
        fun verifyChecksum(file: File, expectedSha256: String): Boolean {
            if (expectedSha256.isBlank()) return false
            val computedHash = computeSha256(file) ?: return false
            return computedHash.equals(expectedSha256, ignoreCase = true)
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

    fun getAvailableModels(): List<ModelManifest> = listOf(QWEN3_0_6B_MANIFEST)

    fun getDeviceRecommendation(): ModelManifest = QWEN3_0_6B_MANIFEST

    fun isModelInstalled(): Boolean {
        val current = installedModel.value ?: return false
        val file = File(current.localFilePath)
        return file.exists() &&
            file.length() in MIN_VALID_MODEL_SIZE_BYTES..MAX_VALID_MODEL_SIZE_BYTES &&
            verifyGgufHeader(file) &&
            current.healthStatus == ModelHealthStatus.HEALTHY
    }

    // ------------------------------------------------------------------
    // Sideloading & SAF File Picker Import
    // ------------------------------------------------------------------

    /**
     * Scans standard sideload locations and internal model storage for a verified GGUF binary.
     */
    fun scanSideloadedModel(): InstalledModel? {
        val directCandidates = listOfNotNull(
            File(modelsDir, PROTOTYPE_MODEL_FILENAME),
            context.getExternalFilesDir("models")?.let { File(it, PROTOTYPE_MODEL_FILENAME) },
            File("/sdcard/Download", PROTOTYPE_MODEL_FILENAME),
            File("/sdcard/Download/models", PROTOTYPE_MODEL_FILENAME)
        )

        val extraInternalGguf = modelsDir.listFiles()
            ?.filter { it.isFile && it.name.endsWith(".gguf", ignoreCase = true) && !it.name.endsWith(".quarantined") }
            ?: emptyList()

        val allCandidates = (directCandidates + extraInternalGguf).distinctBy { it.absolutePath }

        for (candidate in allCandidates) {
            if (candidate.exists() && candidate.isFile &&
                candidate.length() in MIN_VALID_MODEL_SIZE_BYTES..MAX_VALID_MODEL_SIZE_BYTES
            ) {
                if (!verifyGgufHeader(candidate)) {
                    Log.w(TAG, "Sideload candidate ${candidate.absolutePath} rejected: invalid GGUF header magic")
                    continue
                }
                val actualSha256 = computeSha256(candidate) ?: continue

                Log.i(TAG, "Discovered verified GGUF model at: ${candidate.absolutePath} (${candidate.length() / (1024 * 1024)} MB)")
                val now = System.currentTimeMillis()
                val manifestWithActualMeta = QWEN3_0_6B_MANIFEST.copy(
                    fileSizeBytes = candidate.length(),
                    sha256Checksum = actualSha256
                )
                val installed = InstalledModel(
                    manifest = manifestWithActualMeta,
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
     * Sideloads a model from an existing local file, verifying GGUF magic bytes and size bounds.
     */
    suspend fun sideloadModelFromFile(
        sourceFile: File,
        expectedSha256: String? = null
    ): Result<InstalledModel> = withContext(Dispatchers.IO) {
        try {
            if (!sourceFile.exists() || !sourceFile.isFile) {
                return@withContext Result.failure(IllegalArgumentException("Source file does not exist: ${sourceFile.absolutePath}"))
            }

            if (sourceFile.length() < MIN_VALID_MODEL_SIZE_BYTES) {
                return@withContext Result.failure(IllegalArgumentException("File too small (${sourceFile.length()} bytes) to be a valid GGUF binary"))
            }

            if (sourceFile.length() > MAX_VALID_MODEL_SIZE_BYTES) {
                return@withContext Result.failure(IllegalArgumentException("File exceeds 2 GB prototype limit (${sourceFile.length() / (1024 * 1024)} MB)"))
            }

            if (!verifyGgufHeader(sourceFile)) {
                return@withContext Result.failure(IllegalArgumentException("Invalid GGUF header: magic bytes missing or corrupted"))
            }

            downloadState.value = DownloadState.Verifying
            val actualHash = computeSha256(sourceFile)
                ?: return@withContext Result.failure(IllegalStateException("Failed to compute SHA-256"))

            if (expectedSha256 != null && !actualHash.equals(expectedSha256, ignoreCase = true)) {
                val error = "Checksum mismatch: file SHA-256 does not match expected $expectedSha256"
                downloadState.value = DownloadState.Corrupted(error)
                return@withContext Result.failure(IllegalStateException(error))
            }

            val destFile = File(modelsDir, PROTOTYPE_MODEL_FILENAME)
            if (sourceFile.absolutePath != destFile.absolutePath) {
                sourceFile.copyTo(destFile, overwrite = true)
            }

            downloadState.value = DownloadState.Activating
            val now = System.currentTimeMillis()
            val updatedManifest = QWEN3_0_6B_MANIFEST.copy(
                fileSizeBytes = destFile.length(),
                sha256Checksum = actualHash
            )
            val installed = InstalledModel(
                manifest = updatedManifest,
                localFilePath = destFile.absolutePath,
                installTimestamp = now,
                lastUsedTimestamp = now,
                checksumVerified = true,
                healthStatus = ModelHealthStatus.HEALTHY
            )

            saveManifest(installed)
            preferencesManager?.setImportedModelPath(destFile.absolutePath)
            preferencesManager?.setActiveModelId(updatedManifest.modelId)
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
     * Imports a `.gguf` binary from a Storage Access Framework (SAF) URI selected by the user.
     * Validates GGUF magic bytes immediately on the first chunk before streaming the remaining bytes
     * into internal app storage, enforcing size bounds and computing SHA-256.
     */
    suspend fun importModelFromUri(
        uri: Uri,
        expectedSha256: String? = null
    ): Result<InstalledModel> = withContext(Dispatchers.IO) {
        val destFile = File(modelsDir, PROTOTYPE_MODEL_FILENAME)
        val tempFile = File(modelsDir, "$PROTOTYPE_MODEL_FILENAME.tmp")
        try {
            val expectedSize = queryContentSize(uri) ?: QWEN3_0_6B_MANIFEST.fileSizeBytes
            downloadState.value = DownloadState.Downloading(
                progress = 0f,
                bytesDownloaded = 0L,
                totalBytes = expectedSize
            )

            val inputStream = context.contentResolver.openInputStream(uri)
                ?: return@withContext Result.failure<InstalledModel>(
                    IllegalStateException("Could not open selected file URI.")
                ).also { downloadState.value = DownloadState.Failed("Could not open selected file.") }

            val digest = MessageDigest.getInstance("SHA-256")
            var bytesCopied = 0L
            var magicChecked = false

            inputStream.buffered().use { input ->
                FileOutputStream(tempFile).buffered().use { output ->
                    val buffer = ByteArray(65536)
                    var bytesRead: Int
                    while (input.read(buffer).also { bytesRead = it } != -1) {
                        if (!magicChecked) {
                            magicChecked = true
                            if (!isGgufMagic(buffer, bytesRead)) {
                                tempFile.delete()
                                val error = "Selected file is not a valid GGUF model (missing GGUF magic bytes)."
                                downloadState.value = DownloadState.Corrupted(error)
                                return@withContext Result.failure(IllegalArgumentException(error))
                            }
                        }

                        if (bytesCopied + bytesRead > MAX_VALID_MODEL_SIZE_BYTES) {
                            tempFile.delete()
                            val error = "Selected GGUF file exceeds the 2 GB prototype safety cap."
                            downloadState.value = DownloadState.Corrupted(error)
                            return@withContext Result.failure(IllegalArgumentException(error))
                        }

                        output.write(buffer, 0, bytesRead)
                        digest.update(buffer, 0, bytesRead)
                        bytesCopied += bytesRead

                        val progress = if (expectedSize > 0L) {
                            (bytesCopied.toFloat() / expectedSize.toFloat()).coerceIn(0f, 1f)
                        } else {
                            0f
                        }
                        downloadState.value = DownloadState.Downloading(
                            progress = progress,
                            bytesDownloaded = bytesCopied,
                            totalBytes = expectedSize
                        )
                    }
                }
            }

            if (tempFile.length() < MIN_VALID_MODEL_SIZE_BYTES || !verifyGgufHeader(tempFile)) {
                tempFile.delete()
                val error = "Imported file is too small (${tempFile.length() / (1024 * 1024)} MB) or invalid GGUF binary."
                downloadState.value = DownloadState.Corrupted(error)
                return@withContext Result.failure(IllegalStateException(error))
            }

            downloadState.value = DownloadState.Verifying
            val computedHash = digest.digest().joinToString("") { "%02x".format(it) }
            if (expectedSha256 != null && !computedHash.equals(expectedSha256, ignoreCase = true)) {
                tempFile.delete()
                val error = "Checksum mismatch: computed $computedHash vs expected $expectedSha256"
                downloadState.value = DownloadState.Corrupted(error)
                return@withContext Result.failure(IllegalStateException(error))
            }

            if (destFile.exists()) destFile.delete()
            if (!tempFile.renameTo(destFile)) {
                tempFile.copyTo(destFile, overwrite = true)
                tempFile.delete()
            }

            Log.i(TAG, "GGUF model imported: ${destFile.absolutePath} ($bytesCopied bytes, SHA-256=$computedHash)")

            downloadState.value = DownloadState.Activating
            val now = System.currentTimeMillis()
            val updatedManifest = QWEN3_0_6B_MANIFEST.copy(
                fileSizeBytes = destFile.length(),
                sha256Checksum = computedHash
            )
            val installed = InstalledModel(
                manifest = updatedManifest,
                localFilePath = destFile.absolutePath,
                installTimestamp = now,
                lastUsedTimestamp = now,
                checksumVerified = true,
                healthStatus = ModelHealthStatus.HEALTHY
            )

            saveManifest(installed)
            preferencesManager?.setImportedModelPath(destFile.absolutePath)
            preferencesManager?.setActiveModelId(updatedManifest.modelId)
            installedModel.value = installed
            downloadState.value = DownloadState.Completed(installed)
            Result.success(installed)
        } catch (e: Exception) {
            tempFile.delete()
            Log.e(TAG, "Import from URI failed", e)
            downloadState.value = DownloadState.Failed(e.message ?: "Import failed")
            Result.failure(e)
        }
    }

    /**
     * Checks local & sideload paths for the prototype model binary without making network calls.
     */
    suspend fun installModel(manifest: ModelManifest) {
        val existing = scanSideloadedModel()
        if (existing != null) {
            installedModel.value = existing
            downloadState.value = DownloadState.Completed(existing)
            return
        }

        downloadState.value = DownloadState.Failed(
            "Direct internet download is disabled. Tap 'Import .gguf Model File' to select your " +
                "${manifest.displayName} binary (~484 MB), or place ${PROTOTYPE_MODEL_FILENAME} in /sdcard/Download/."
        )
    }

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
            preferencesManager?.setImportedModelPath(null)
            preferencesManager?.setActiveModelId(null)
            installedModel.value = null
            downloadState.value = DownloadState.Idle
        }
    }

    fun verifyGgufHeader(file: File): Boolean = Companion.verifyGgufHeader(file)
    fun verifyChecksum(file: File, expectedSha256: String): Boolean = Companion.verifyChecksum(file, expectedSha256)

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

    fun scanInstalledModels() {
        val loaded = loadManifest()
        if (loaded != null) {
            val modelFile = File(loaded.localFilePath)
            if (modelFile.exists() &&
                modelFile.length() in MIN_VALID_MODEL_SIZE_BYTES..MAX_VALID_MODEL_SIZE_BYTES &&
                verifyGgufHeader(modelFile)
            ) {
                installedModel.value = loaded
                return
            } else {
                if (manifestFile.exists()) {
                    manifestFile.delete()
                }
                installedModel.value = null
            }
        }
        scanSideloadedModel()
    }

    private fun queryContentSize(uri: Uri): Long? {
        return try {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { cursor ->
                val idx = cursor.getColumnIndex(OpenableColumns.SIZE)
                if (idx >= 0 && cursor.moveToFirst() && !cursor.isNull(idx)) {
                    cursor.getLong(idx).takeIf { it > 0L }
                } else null
            }
        } catch (_: Exception) {
            null
        }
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
