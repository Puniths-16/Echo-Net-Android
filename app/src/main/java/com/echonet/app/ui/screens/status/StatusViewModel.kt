package com.echonet.app.ui.screens.status

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.echonet.app.data.local.identity.IdentityManager
import com.echonet.app.data.local.identity.ResponderActivationResult
import com.echonet.app.data.local.identity.ResponderAuthManager
import com.echonet.app.data.local.identity.ResponderSession
import com.echonet.app.data.model.DeviceIdentity
import com.echonet.app.data.model.NetworkMode
import com.echonet.app.data.repository.MessagesRepository
import com.echonet.app.data.repository.NetworkRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class StatusViewModel @Inject constructor(
    private val networkRepository: NetworkRepository,
    private val responderAuthManager: ResponderAuthManager,
    private val messagesRepository: MessagesRepository,
    private val identityManager: IdentityManager
) : ViewModel() {
    val state = networkRepository.state
    val responderSession: StateFlow<ResponderSession> = responderAuthManager.session
    val identity: StateFlow<DeviceIdentity?> = identityManager.identity
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    private val _authError = MutableStateFlow<String?>(null)
    val authError: StateFlow<String?> = _authError.asStateFlow()

    private val _authStatusMessage = MutableStateFlow<String?>(null)
    val authStatusMessage: StateFlow<String?> = _authStatusMessage.asStateFlow()

    fun switchMode(mode: NetworkMode) {
        networkRepository.switchMode(mode)
    }

    fun toggleGateway() {
        networkRepository.toggleGateway()
    }

    fun scanForNodes(): Boolean {
        return networkRepository.scanForNodes()
    }

    fun stopScanning() {
        networkRepository.stopScanning()
    }

    fun connectToPeer(peerId: String) {
        networkRepository.connectToPeer(peerId)
    }

    fun disconnectPeer() {
        networkRepository.disconnectPeer()
    }

    fun openPeerChat(peerId: String, peerName: String, onReady: (String) -> Unit) {
        viewModelScope.launch {
            val threadId = messagesRepository.openOrCreateDirectThread(peerId, peerName)
            onReady(threadId)
        }
    }

    fun activateResponderRole(passcodeOrToken: String, unitLabel: String) {
        viewModelScope.launch {
            _authError.value = null
            when (val result = responderAuthManager.activateWithPasscode(passcodeOrToken, unitLabel)) {
                is ResponderActivationResult.Success -> {
                    _authStatusMessage.value =
                        "ECDSA verified: unlocked ${result.session.responderLabel} (${result.session.roleBadgeText})"
                }
                is ResponderActivationResult.Failure -> {
                    _authError.value = result.reason
                }
            }
        }
    }

    fun deactivateResponderRole() {
        viewModelScope.launch {
            responderAuthManager.deactivateResponder()
            _authError.value = null
            _authStatusMessage.value = "Returned to Citizen / Relay role."
        }
    }

    fun clearAuthFeedback() {
        _authError.value = null
        _authStatusMessage.value = null
    }
}
