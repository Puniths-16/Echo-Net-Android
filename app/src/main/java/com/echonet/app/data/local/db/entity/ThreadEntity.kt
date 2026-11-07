package com.echonet.app.data.local.db.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "threads")
data class ThreadEntity(
    @PrimaryKey
    val id: String,
    val name: String,
    val participants: List<String>,
    val unread: Int = 0,
    val isGroup: Boolean = false,
    val createdAt: Long = System.currentTimeMillis()
)
