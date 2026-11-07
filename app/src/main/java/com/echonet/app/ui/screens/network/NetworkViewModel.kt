package com.echonet.app.ui.screens.network

import androidx.lifecycle.ViewModel
import com.echonet.app.data.repository.NetworkRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject

@HiltViewModel
class NetworkViewModel @Inject constructor(
    private val networkRepository: NetworkRepository
) : ViewModel() {
    val state = networkRepository.state

    fun scanForNodes() {
        networkRepository.scanForNodes()
    }

    fun stopScanning() {
        networkRepository.stopScanning()
    }

    fun connectToPeer(peerAddress: String) {
        networkRepository.connectToPeer(peerAddress)
    }

    fun disconnectPeer() {
        networkRepository.disconnectPeer()
    }

    fun clearQueue() {
        networkRepository.clearQueue()
    }
}
