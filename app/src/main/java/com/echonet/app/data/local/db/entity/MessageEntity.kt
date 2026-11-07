package com.echonet.app.data.local.db.entity

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.echonet.app.data.model.MessageStatus
import com.echonet.app.data.model.MessageType

@Entity(tableName = "messages")
data class MessageEntity(
    @PrimaryKey
    val id: String,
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
