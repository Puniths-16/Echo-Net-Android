package com.echonet.app.data.local.db.entity

import androidx.room.Entity
import androidx.room.PrimaryKey
import java.util.UUID

@Entity(tableName = "research_logs")
data class ResearchLogEntity(
    @PrimaryKey
    val logId: String = UUID.randomUUID().toString(),
    val eventType: String,
    val timestamp: Long = System.currentTimeMillis(),
    val nodeId: String = "",
    val packetId: String? = null,
    val details: String = ""
)
