package com.echonet.app.data.local.db.dao

import androidx.room.*
import com.echonet.app.data.local.db.entity.DTNPacketEntity
import com.echonet.app.data.model.PacketStatus
import kotlinx.coroutines.flow.Flow

@Dao
interface DTNPacketDao {

    @Query("SELECT * FROM dtn_packets ORDER BY priority ASC, createdAt ASC")
    fun getAllPackets(): Flow<List<DTNPacketEntity>>

    @Query("SELECT * FROM dtn_packets WHERE status = 'QUEUED' OR status = 'FORWARDING' OR status = 'STORED' OR status = 'RETRYING' ORDER BY priority ASC, createdAt ASC")
    fun getActivePackets(): Flow<List<DTNPacketEntity>>

    @Query("SELECT * FROM dtn_packets WHERE status = 'QUEUED' ORDER BY priority ASC, createdAt ASC")
    fun getQueuedPackets(): Flow<List<DTNPacketEntity>>

    @Query("SELECT * FROM dtn_packets WHERE status = 'QUEUED' ORDER BY priority ASC, createdAt ASC")
    suspend fun getQueuedPacketsList(): List<DTNPacketEntity>

    @Query("SELECT * FROM dtn_packets WHERE status = 'STORED' ORDER BY priority ASC, createdAt ASC")
    fun getStoredPackets(): Flow<List<DTNPacketEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(packet: DTNPacketEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(packets: List<DTNPacketEntity>)

    @Query("UPDATE dtn_packets SET status = :status WHERE packetId = :packetId")
    suspend fun updateStatus(packetId: String, status: PacketStatus)

    @Query("UPDATE dtn_packets SET status = :status WHERE packetId = :packetId")
    suspend fun updateStatusByPacketId(packetId: String, status: PacketStatus)

    @Query("UPDATE dtn_packets SET status = 'ACKNOWLEDGED' WHERE packetId = :packetId")
    suspend fun markAcknowledged(packetId: String): Int

    @Query("UPDATE dtn_packets SET status = 'RELAYED' WHERE packetId = :packetId")
    suspend fun markRelayed(packetId: String): Int

    @Query("""
        UPDATE dtn_packets 
        SET status = 'EXPIRED' 
        WHERE expiresAt < :now 
          AND status NOT IN ('DELIVERED', 'ACKNOWLEDGED', 'EXPIRED', 'FAILED', 'CANCELLED')
    """)
    suspend fun markExpired(now: Long = System.currentTimeMillis()): Int

    @Query("SELECT * FROM dtn_packets WHERE status = 'EXPIRED' ORDER BY createdAt DESC")
    fun getExpiredPackets(): Flow<List<DTNPacketEntity>>

    @Query("UPDATE dtn_packets SET retryCount = retryCount + 1, status = CASE WHEN retryCount + 1 >= maxRetries THEN 'FAILED' ELSE status END WHERE packetId = :packetId")
    suspend fun incrementRetry(packetId: String)

    @Query("DELETE FROM dtn_packets WHERE status = 'DELIVERED'")
    suspend fun deleteDelivered()

    @Query("DELETE FROM dtn_packets WHERE expiresAt < :now")
    suspend fun deleteExpired(now: Long = System.currentTimeMillis())

    @Query("DELETE FROM dtn_packets")
    suspend fun deleteAll()

    @Query("SELECT COUNT(*) FROM dtn_packets WHERE status = 'QUEUED'")
    fun getQueueSize(): Flow<Int>

    @Query("SELECT * FROM dtn_packets WHERE packetId = :packetId")
    suspend fun getById(packetId: String): DTNPacketEntity?

    @Query("SELECT * FROM dtn_packets WHERE (status = 'STORED' OR status = 'QUEUED') AND destinationNodeId = :destinationNodeId AND expiresAt > :now ORDER BY priority ASC, createdAt ASC")
    suspend fun getForwardableTo(destinationNodeId: String, now: Long): List<DTNPacketEntity>

    @Query("""
        SELECT * FROM dtn_packets 
        WHERE expiresAt > :now 
          AND (
            ((status = 'STORED' OR status = 'QUEUED') AND (destinationNodeId = :destinationNodeId OR destinationNodeId = 'BROADCAST' OR destinationNodeId = 'RESCUE_TEAM'))
            OR (status = 'FORWARDING' AND (destinationNodeId = 'BROADCAST' OR destinationNodeId = 'RESCUE_TEAM'))
          )
        ORDER BY priority ASC, createdAt ASC
    """)
    suspend fun getForwardableToOrBroadcast(destinationNodeId: String, now: Long): List<DTNPacketEntity>

    @Query("UPDATE dtn_packets SET hopCount = :hopCount WHERE packetId = :packetId")
    suspend fun updateHopCount(packetId: String, hopCount: Int)

    @Query("UPDATE dtn_packets SET status = 'STORED' WHERE status = 'FORWARDING'")
    suspend fun recoverStuckForwarding(): Int

    @Query("SELECT EXISTS(SELECT 1 FROM dtn_packets WHERE nonce = :nonce)")
    suspend fun existsByNonce(nonce: String): Boolean
}
