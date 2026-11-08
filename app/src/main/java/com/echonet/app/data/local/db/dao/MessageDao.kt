package com.echonet.app.data.local.db.dao

import androidx.room.*
import com.echonet.app.data.local.db.entity.MessageEntity
import com.echonet.app.data.model.MessageStatus
import kotlinx.coroutines.flow.Flow

@Dao
interface MessageDao {

    @Query("SELECT * FROM messages WHERE threadId = :threadId ORDER BY timestamp DESC")
    fun getMessagesByThread(threadId: String): Flow<List<MessageEntity>>

    @Query("SELECT * FROM messages ORDER BY timestamp DESC LIMIT :limit")
    fun getRecentMessages(limit: Int = 100): Flow<List<MessageEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(message: MessageEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(messages: List<MessageEntity>)

    @Query("UPDATE messages SET status = :status WHERE id = :messageId")
    suspend fun updateStatus(messageId: String, status: MessageStatus)

    @Query("SELECT COUNT(*) FROM messages WHERE threadId = :threadId AND status != 'DELIVERED' AND fromId != :localNodeId")
    fun getUnreadCount(threadId: String, localNodeId: String): Flow<Int>

    @Query("SELECT COUNT(*) FROM messages WHERE threadId = :threadId AND status != 'DELIVERED' AND fromName != 'You'")
    fun getUnreadCount(threadId: String): Flow<Int>

    @Query("UPDATE messages SET status = 'EXPIRED' WHERE id = :messageId AND status != 'DELIVERED'")
    suspend fun markExpired(messageId: String)

    @Query("SELECT * FROM messages WHERE status = :status")
    suspend fun getByStatus(status: MessageStatus): List<MessageEntity>

    @Query("DELETE FROM messages WHERE threadId = :threadId")
    suspend fun deleteByThread(threadId: String)

    @Query("DELETE FROM messages")
    suspend fun deleteAll()

    @Query("SELECT * FROM messages WHERE id = :messageId")
    suspend fun getById(messageId: String): MessageEntity?
}
