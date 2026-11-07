package com.echonet.app.data.model

import java.util.UUID

data class Message(
    val id: String = UUID.randomUUID().toString(),
    val threadId: String,
    val fromId: String,
    val fromName: String,
    val content: String,
    val type: MessageType = MessageType.TEXT,
    val timestamp: Long = System.currentTimeMillis(),
    val status: MessageStatus = MessageStatus.SENT,
    val hops: Int = 0,
    val encrypted: Boolean = false
)
