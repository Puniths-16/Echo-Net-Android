package com.echonet.app.ui.screens.status

import androidx.lifecycle.ViewModel
import com.echonet.app.data.model.NetworkMode
import com.echonet.app.data.repository.NetworkRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject

@HiltViewModel
class StatusViewModel @Inject constructor(
    private val networkRepository: NetworkRepository
) : ViewModel() {
    val state = networkRepository.state

    fun switchMode(mode: NetworkMode) {
        networkRepository.switchMode(mode)
    }

    fun toggleGateway() {
        networkRepository.toggleGateway()
    }

    fun scanForNodes() {
        networkRepository.scanForNodes()
    }
}
