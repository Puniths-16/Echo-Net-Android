package com.echonet.app.ui.screens.ai

import android.app.Application
import android.net.Uri
import android.os.StatFs
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.echonet.app.data.local.ai.AiMode
import com.echonet.app.data.local.ai.AiRuntimeManager
import com.echonet.app.data.local.ai.DownloadState
import com.echonet.app.data.local.ai.InstalledModel
import com.echonet.app.data.local.ai.LlmState
import com.echonet.app.data.local.ai.ModelManifest
import com.echonet.app.data.local.ai.ModelRepository
import com.echonet.app.data.local.ai.QWEN3_0_6B_MANIFEST
import com.echonet.app.data.local.ai.SystemPromptRouter
import com.echonet.app.data.local.sensors.ConnectivityMonitor
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class AiModelsViewModel @Inject constructor(
    private val modelRepository: ModelRepository,
    private val runtimeManager: AiRuntimeManager,
    private val systemPromptRouter: SystemPromptRouter,
    private val application: Application,
    private val connectivityMonitor: ConnectivityMonitor
) : ViewModel() {

    /** Currently installed model. */
    val installedModel: StateFlow<InstalledModel?> = modelRepository.installedModel

    /** Download/install pipeline state. */
    val downloadState: StateFlow<DownloadState> = modelRepository.downloadState

    /** Runtime state from the centralized manager (same source as AiAidScreen). */
    val runtimeState: StateFlow<LlmState> = runtimeManager.runtimeState

    /** Current AI mode (NORMAL/DISASTER). */
    val aiMode: StateFlow<AiMode> = systemPromptRouter.currentMode
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), AiMode.NORMAL)

    /** Available models catalog. */
    private val _availableModels = MutableStateFlow<List<ModelManifest>>(emptyList())
    val availableModels: StateFlow<List<ModelManifest>> = _availableModels.asStateFlow()

    /** Device-recommended model. */
    private val _recommendedModel = MutableStateFlow<ModelManifest?>(null)
    val recommendedModel: StateFlow<ModelManifest?> = _recommendedModel.asStateFlow()

    /** Available storage in MB. */
    private val _availableStorageMb = MutableStateFlow(0L)
    val availableStorageMb: StateFlow<Long> = _availableStorageMb.asStateFlow()

    /** Confirmation dialog state. */
    private val _showReplaceDialog = MutableStateFlow<ModelManifest?>(null)
    val showReplaceDialog: StateFlow<ModelManifest?> = _showReplaceDialog.asStateFlow()

    init {
        modelRepository.scanInstalledModels()
        _availableModels.value = modelRepository.getAvailableModels()
        _recommendedModel.value = modelRepository.getDeviceRecommendation()
        updateStorageInfo()
        maybeAutoDownloadFromHuggingFace()
    }

    private fun maybeAutoDownloadFromHuggingFace() {
        val noModel = installedModel.value == null
        val idle = downloadState.value is DownloadState.Idle
        if (noModel && idle && _availableStorageMb.value >= 550L && connectivityMonitor.isNetworkAvailable()) {
            performInstall(QWEN3_0_6B_MANIFEST)
        }
    }

    fun downloadFromHuggingFace() {
        installModel(QWEN3_0_6B_MANIFEST)
    }

    fun cancelDownload() {
        modelRepository.cancelDownload()
    }

    fun installModel(manifest: ModelManifest) {
        if (installedModel.value != null) {
            _showReplaceDialog.value = manifest
            return
        }
        performInstall(manifest)
    }

    fun confirmReplace(manifest: ModelManifest) {
        _showReplaceDialog.value = null
        performInstall(manifest)
    }

    fun dismissReplaceDialog() {
        _showReplaceDialog.value = null
    }

    private fun performInstall(manifest: ModelManifest) {
        val current = downloadState.value
        if (current is DownloadState.Downloading ||
            current is DownloadState.Queued ||
            current is DownloadState.Verifying ||
            current is DownloadState.Activating
        ) {
            return
        }
        viewModelScope.launch {
            modelRepository.installModel(manifest)
            updateStorageInfo()
            if (modelRepository.downloadState.value is DownloadState.Completed) {
                runtimeManager.activateAfterInstall()
            }
        }
    }

    /**
     * Imports a user-selected GGUF model binary via Storage Access Framework (SAF)
     * and activates it immediately in llama.cpp without app restart.
     */
    fun importModelFromUri(uri: Uri) {
        viewModelScope.launch {
            if (installedModel.value != null) {
                runtimeManager.deactivateAfterDelete()
            }
            val result = modelRepository.importModelFromUri(uri)
            updateStorageInfo()
            if (result.isSuccess) {
                runtimeManager.activateAfterInstall()
            }
        }
    }

    fun scanSideloadedModels() {
        viewModelScope.launch {
            val found = modelRepository.scanSideloadedModel()
            updateStorageInfo()
            if (found != null) {
                runtimeManager.activateAfterInstall()
            } else {
                modelRepository.downloadState.value = DownloadState.Failed(
                    "No valid Qwen3-0.6B GGUF file found in /sdcard/Download/ or app models directory. Use 'Import .gguf Model File' instead."
                )
            }
        }
    }

    fun retryRuntimeActivation() {
        runtimeManager.activateAfterInstall()
    }

    fun deleteModel(modelId: String) {
        viewModelScope.launch {
            runtimeManager.deactivateAfterDelete()
            modelRepository.deleteModel(modelId)
            updateStorageInfo()
        }
    }

    fun setAiMode(mode: AiMode) {
        viewModelScope.launch {
            systemPromptRouter.setMode(mode)
        }
    }

    fun resetDownloadState() {
        modelRepository.downloadState.value = DownloadState.Idle
    }

    private fun updateStorageInfo() {
        try {
            val stat = StatFs(application.filesDir.absolutePath)
            _availableStorageMb.value = stat.availableBytes / (1024 * 1024)
        } catch (_: Exception) {
            _availableStorageMb.value = 0
        }
    }
}
