package com.echonet.app.data.local.db.dao

import androidx.room.*
import com.echonet.app.data.local.db.entity.MeshNodeEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface MeshNodeDao {

    @Query("SELECT * FROM mesh_nodes ORDER BY lastSeen DESC")
    fun getAllNodes(): Flow<List<MeshNodeEntity>>

    @Query("SELECT * FROM mesh_nodes WHERE lastSeen > :cutoff ORDER BY signalStrength DESC")
    fun getActiveNodes(cutoff: Long = System.currentTimeMillis() - 60_000): Flow<List<MeshNodeEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(node: MeshNodeEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(nodes: List<MeshNodeEntity>)

    @Query("DELETE FROM mesh_nodes WHERE lastSeen < :cutoff")
    suspend fun deleteStale(cutoff: Long)

    @Query("DELETE FROM mesh_nodes")
    suspend fun deleteAll()

    @Query("SELECT * FROM mesh_nodes WHERE id = :nodeId")
    suspend fun getById(nodeId: String): MeshNodeEntity?

    @Query("DELETE FROM mesh_nodes WHERE id = :nodeId")
    suspend fun deleteById(nodeId: String)

    @Query("SELECT * FROM mesh_nodes WHERE isGateway = 1 AND lastSeen > :cutoff ORDER BY signalStrength DESC")
    fun getGatewayNodes(cutoff: Long = System.currentTimeMillis() - 60_000): Flow<List<MeshNodeEntity>>

    @Query("SELECT COUNT(*) FROM mesh_nodes WHERE lastSeen > :cutoff")
    fun getActiveNodeCount(cutoff: Long = System.currentTimeMillis() - 60_000): Flow<Int>
}
