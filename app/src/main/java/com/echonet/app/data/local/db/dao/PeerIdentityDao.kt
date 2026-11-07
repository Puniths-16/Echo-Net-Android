package com.echonet.app.data.local.db.dao

import androidx.room.*
import com.echonet.app.data.local.db.entity.PeerIdentityEntity
import com.echonet.app.data.model.TrustState
import kotlinx.coroutines.flow.Flow

@Dao
interface PeerIdentityDao {

    @Query("SELECT * FROM peer_identities ORDER BY lastSeen DESC")
    fun getAllPeers(): Flow<List<PeerIdentityEntity>>

    @Query("SELECT * FROM peer_identities WHERE trusted = 1 ORDER BY lastSeen DESC")
    fun getTrustedPeers(): Flow<List<PeerIdentityEntity>>

    @Query("SELECT * FROM peer_identities WHERE trustState = :state ORDER BY lastSeen DESC")
    fun getPeersByTrustState(state: TrustState): Flow<List<PeerIdentityEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(peer: PeerIdentityEntity)

    @Query("UPDATE peer_identities SET sessionKey = :sessionKey, keyExchangeComplete = 1 WHERE deviceId = :deviceId")
    suspend fun updateSessionKey(deviceId: String, sessionKey: ByteArray)

    @Query("UPDATE peer_identities SET lastSeen = :timestamp WHERE deviceId = :deviceId")
    suspend fun updateLastSeen(deviceId: String, timestamp: Long = System.currentTimeMillis())

    @Query("UPDATE peer_identities SET trusted = :trusted WHERE deviceId = :deviceId")
    suspend fun updateTrust(deviceId: String, trusted: Boolean)

    @Query("UPDATE peer_identities SET trustState = :trustState, trusted = :trusted WHERE deviceId = :deviceId")
    suspend fun updateTrustState(
        deviceId: String,
        trustState: TrustState,
        trusted: Boolean = (trustState == TrustState.VERIFIED)
    )

    @Query("SELECT * FROM peer_identities WHERE deviceId = :deviceId")
    suspend fun getById(deviceId: String): PeerIdentityEntity?

    @Query("DELETE FROM peer_identities WHERE deviceId = :deviceId")
    suspend fun delete(deviceId: String)

    @Query("DELETE FROM peer_identities")
    suspend fun deleteAll()
}
