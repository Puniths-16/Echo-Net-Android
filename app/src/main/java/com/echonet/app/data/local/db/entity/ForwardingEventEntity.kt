package com.echonet.app.data.local.db.entity

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.echonet.app.data.model.Priority
import java.util.UUID

@Entity(tableName = "forwarding_events")
data class ForwardingEventEntity(
    @PrimaryKey
    val eventId: String = UUID.randomUUID().toString(),
    val packetId: String,
    val nodeId: String,
    val timestamp: Long = System.currentTimeMillis(),
    val eventType: String,
    val fromNodeId: String,
    val toNodeId: String,
    val hopCount: Int,
    val priority: Priority,
    val linkQuality: Double = 0.0,
    val queueLoad: Int = 0,
    val decisionScore: Double = 0.0,
    val success: Boolean = true,
    val failureReason: String? = null
)
