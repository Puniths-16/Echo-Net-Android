package com.echonet.app.data.model

data class MessageThread(
    val id: String,
    val name: String,
    val participants: List<String>,
    val lastMessage: Message? = null,
    val unread: Int = 0,
    val isGroup: Boolean = false
)
