package com.echonet.app.ui.screens.messages

import androidx.lifecycle.ViewModel
import com.echonet.app.data.repository.MessagesRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.map
import javax.inject.Inject

@HiltViewModel
class MessagesViewModel @Inject constructor(
    private val messagesRepository: MessagesRepository
) : ViewModel() {
    val threads = messagesRepository.state.map { it.threads }
}
