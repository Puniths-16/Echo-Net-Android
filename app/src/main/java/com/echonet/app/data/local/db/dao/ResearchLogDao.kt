package com.echonet.app.data.local.db.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.echonet.app.data.local.db.entity.ResearchLogEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface ResearchLogDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(log: ResearchLogEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(logs: List<ResearchLogEntity>)

    @Query("SELECT * FROM research_logs ORDER BY timestamp DESC")
    fun getAllLogs(): Flow<List<ResearchLogEntity>>

    @Query("SELECT * FROM research_logs WHERE eventType = :eventType ORDER BY timestamp DESC")
    fun getLogsByType(eventType: String): Flow<List<ResearchLogEntity>>

    @Query("DELETE FROM research_logs")
    suspend fun deleteAll()
}
