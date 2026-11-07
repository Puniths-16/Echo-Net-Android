package com.echonet.app.data.local.identity

import com.echonet.app.data.local.db.dao.PeerIdentityDao
import com.echonet.app.data.local.db.entity.PeerIdentityEntity
import com.echonet.app.data.model.TrustState
import kotlinx.coroutines.flow.Flow
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Manages peer trust states, key verification, and secure key establishment.
 * Implements the Zero-Trust peer model:
 * - Discovery does not imply trust (new peers start UNVERIFIED).
 * - Out-of-band fingerprint verification promotes peer to VERIFIED.
 * - Public key substitution on an existing deviceId triggers VERIFICATION_NEEDED.
 */
@Singleton
class PeerTrustManager @Inject constructor(
    private val peerIdentityDao: PeerIdentityDao,
    private val identityManager: IdentityManager
) {
    val allPeers: Flow<List<PeerIdentityEntity>> = peerIdentityDao.getAllPeers()
    val trustedPeers: Flow<List<PeerIdentityEntity>> = peerIdentityDao.getTrustedPeers()

    fun getPeersByTrustState(state: TrustState): Flow<List<PeerIdentityEntity>> =
        peerIdentityDao.getPeersByTrustState(state)

    suspend fun getPeer(deviceId: String): PeerIdentityEntity? =
        peerIdentityDao.getById(deviceId)

    /**
     * Records a peer discovered via BLE, Wi-Fi Direct, or HELLO packet.
     * Detects key changes and flags VERIFICATION_NEEDED on key collision.
     */
    suspend fun recordDiscoveredPeer(
        deviceId: String,
        nodeName: String,
        publicKey: ByteArray
    ): PeerIdentityEntity {
        val existing = peerIdentityDao.getById(deviceId)
        val now = System.currentTimeMillis()

        if (existing != null) {
            val keyMatches = existing.publicKey.contentEquals(publicKey)
            val updated = if (keyMatches) {
                existing.copy(
                    nodeName = nodeName,
                    lastSeen = now
                )
            } else {
                // Key changed for same deviceId! Potential spoofing or re-keying attack.
                existing.copy(
                    nodeName = nodeName,
                    publicKey = publicKey,
                    sessionKey = null,
                    keyExchangeComplete = false,
                    trusted = false,
                    trustState = TrustState.VERIFICATION_NEEDED,
                    lastSeen = now
                )
            }
            peerIdentityDao.upsert(updated)
            return updated
        } else {
            val newPeer = PeerIdentityEntity(
                deviceId = deviceId,
                nodeName = nodeName,
                publicKey = publicKey,
                sessionKey = null,
                firstSeen = now,
                lastSeen = now,
                trusted = false,
                trustState = TrustState.UNVERIFIED,
                keyExchangeComplete = false
            )
            peerIdentityDao.upsert(newPeer)
            return newPeer
        }
    }

    /**
     * Derives ECDH shared secret using local private key and peer's public key.
     * Persists the resulting symmetric session key in the database.
     */
    suspend fun establishSessionKey(deviceId: String): ByteArray? {
        val peer = peerIdentityDao.getById(deviceId) ?: return null
        val secret = identityManager.deriveSharedSecret(peer.publicKey) ?: return null
        peerIdentityDao.updateSessionKey(deviceId, secret)
        return secret
    }

    /**
     * Verifies out-of-band fingerprint (e.g., visual 8-hex string comparison or QR scan).
     * If fingerprint matches, transitions peer to VERIFIED.
     */
    suspend fun verifyPeer(deviceId: String, expectedFingerprint: String): Boolean {
        val peer = peerIdentityDao.getById(deviceId) ?: return false
        val cleanExpected = expectedFingerprint.replace("-", "").trim().uppercase()
        val cleanActual = peer.fingerprint.replace("-", "").trim().uppercase()

        return if (cleanExpected == cleanActual) {
            peerIdentityDao.updateTrustState(
                deviceId = deviceId,
                trustState = TrustState.VERIFIED,
                trusted = true
            )
            true
        } else {
            false
        }
    }

    /**
     * Explicitly update the trust state of a peer.
     */
    suspend fun updateTrustState(deviceId: String, state: TrustState) {
        peerIdentityDao.updateTrustState(
            deviceId = deviceId,
            trustState = state,
            trusted = (state == TrustState.VERIFIED)
        )
    }

    suspend fun deletePeer(deviceId: String) {
        peerIdentityDao.delete(deviceId)
    }

    suspend fun deleteAllPeers() {
        peerIdentityDao.deleteAll()
    }
}
