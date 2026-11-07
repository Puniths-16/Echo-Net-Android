package com.echonet.app.data.local.db.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "ai_messages")
data class AiMessageEntity(
    @PrimaryKey
    val id: String,
    val role: String, // "user" or "assistant"
    val content: String,
    val timestamp: Long
)
