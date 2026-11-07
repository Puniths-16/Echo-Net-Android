package com.echonet.app.data.local.db.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.echonet.app.data.local.db.entity.ForwardingEventEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface ForwardingEventDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(event: ForwardingEventEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(events: List<ForwardingEventEntity>)

    @Query("SELECT * FROM forwarding_events WHERE packetId = :packetId ORDER BY timestamp ASC")
    fun getEventsForPacket(packetId: String): Flow<List<ForwardingEventEntity>>

    @Query("SELECT * FROM forwarding_events ORDER BY timestamp DESC")
    fun getAllEvents(): Flow<List<ForwardingEventEntity>>

    @Query("DELETE FROM forwarding_events")
    suspend fun deleteAll()
}
