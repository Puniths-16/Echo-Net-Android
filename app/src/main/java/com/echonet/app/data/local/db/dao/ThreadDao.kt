package com.echonet.app.data.local.db.dao

import androidx.room.*
import com.echonet.app.data.local.db.entity.ThreadEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface ThreadDao {

    @Query("SELECT * FROM threads ORDER BY createdAt DESC")
    fun getAllThreads(): Flow<List<ThreadEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(thread: ThreadEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(threads: List<ThreadEntity>)

    @Query("UPDATE threads SET unread = :count WHERE id = :threadId")
    suspend fun updateUnreadCount(threadId: String, count: Int)

    @Query("UPDATE threads SET unread = unread + 1 WHERE id = :threadId")
    suspend fun incrementUnread(threadId: String)

    @Query("SELECT * FROM threads WHERE id = :threadId")
    suspend fun getById(threadId: String): ThreadEntity?

    @Delete
    suspend fun delete(thread: ThreadEntity)

    @Query("DELETE FROM threads")
    suspend fun deleteAll()
}
