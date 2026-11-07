package com.echonet.app

import com.echonet.app.data.local.db.dao.PeerIdentityDao
import com.echonet.app.data.local.db.entity.PeerIdentityEntity
import com.echonet.app.data.local.identity.IdentityManager
import com.echonet.app.data.local.identity.PeerTrustManager
import com.echonet.app.data.model.TrustState
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

class PeerTrustModelTest {

    private lateinit var fakeDao: FakePeerIdentityDao
    private lateinit var localIdentityManager: IdentityManager
    private lateinit var peerIdentityManager: IdentityManager
    private lateinit var trustManager: PeerTrustManager

    @Before
    fun setUp() = runTest {
        fakeDao = FakePeerIdentityDao()
        localIdentityManager = IdentityManager()
        peerIdentityManager = IdentityManager()

        localIdentityManager.initializeIdentity("Local-Node")
        peerIdentityManager.initializeIdentity("Remote-Peer")

        trustManager = PeerTrustManager(fakeDao, localIdentityManager)
    }

    @Test
    fun testNewDiscoveredPeerDefaultsToUnverified() = runTest {
        val remoteIdentity = peerIdentityManager.getIdentitySync()!!

        val recorded = trustManager.recordDiscoveredPeer(
            deviceId = remoteIdentity.deviceId,
            nodeName = remoteIdentity.nodeName,
            publicKey = remoteIdentity.publicKey
        )

        assertEquals(remoteIdentity.deviceId, recorded.deviceId)
        assertEquals(TrustState.UNVERIFIED, recorded.trustState)
        assertFalse("New peer must not be trusted merely because it was discovered", recorded.trusted)
        assertFalse(recorded.keyExchangeComplete)
        assertNull(recorded.sessionKey)
    }

    @Test
    fun testFingerprintVerificationPromotesToVerified() = runTest {
        val remoteIdentity = peerIdentityManager.getIdentitySync()!!

        val recorded = trustManager.recordDiscoveredPeer(
            deviceId = remoteIdentity.deviceId,
            nodeName = remoteIdentity.nodeName,
            publicKey = remoteIdentity.publicKey
        )

        // Out-of-band verification using exact formatted fingerprint
        val verified = trustManager.verifyPeer(recorded.deviceId, recorded.formattedFingerprint)
        assertTrue("Verification should succeed with correct fingerprint", verified)

        val updated = trustManager.getPeer(recorded.deviceId)
        assertNotNull(updated)
        assertEquals(TrustState.VERIFIED, updated!!.trustState)
        assertTrue(updated.trusted)
    }

    @Test
    fun testMismatchedFingerprintRejectsVerification() = runTest {
        val remoteIdentity = peerIdentityManager.getIdentitySync()!!

        val recorded = trustManager.recordDiscoveredPeer(
            deviceId = remoteIdentity.deviceId,
            nodeName = remoteIdentity.nodeName,
            publicKey = remoteIdentity.publicKey
        )

        // Attempt verification with an incorrect fingerprint
        val verified = trustManager.verifyPeer(recorded.deviceId, "DEAD-BEEF")
        assertFalse("Verification must fail when fingerprint mismatches", verified)

        val peer = trustManager.getPeer(recorded.deviceId)
        assertNotNull(peer)
        assertEquals(TrustState.UNVERIFIED, peer!!.trustState)
        assertFalse(peer.trusted)
    }

    @Test
    fun testKeySubstitutionTriggersVerificationNeeded() = runTest {
        val remoteIdentity = peerIdentityManager.getIdentitySync()!!

        // Initially verified peer
        val initial = trustManager.recordDiscoveredPeer(
            deviceId = remoteIdentity.deviceId,
            nodeName = remoteIdentity.nodeName,
            publicKey = remoteIdentity.publicKey
        )
        trustManager.verifyPeer(initial.deviceId, initial.fingerprint)

        val verifiedPeer = trustManager.getPeer(initial.deviceId)!!
        assertEquals(TrustState.VERIFIED, verifiedPeer.trustState)

        // An attacker/re-key announces same deviceId but with a NEW public key
        val attackerIdentityManager = IdentityManager()
        val attackerIdentity = attackerIdentityManager.initializeIdentity("Attacker-Node")

        val reRecorded = trustManager.recordDiscoveredPeer(
            deviceId = remoteIdentity.deviceId, // Same deviceId
            nodeName = "Impersonator",
            publicKey = attackerIdentity.publicKey // Different key!
        )

        assertEquals(TrustState.VERIFICATION_NEEDED, reRecorded.trustState)
        assertFalse("Trust must be revoked upon public key change", reRecorded.trusted)
        assertFalse(reRecorded.keyExchangeComplete)
        assertNull(reRecorded.sessionKey)
    }

    @Test
    fun testEstablishSessionKeyDerivesGenuineSharedSecret() = runTest {
        val remoteIdentity = peerIdentityManager.getIdentitySync()!!

        trustManager.recordDiscoveredPeer(
            deviceId = remoteIdentity.deviceId,
            nodeName = remoteIdentity.nodeName,
            publicKey = remoteIdentity.publicKey
        )

        val sessionKey = trustManager.establishSessionKey(remoteIdentity.deviceId)
        assertNotNull(sessionKey)
        assertEquals(32, sessionKey!!.size)

        // Check peer in DAO is updated
        val peerInDb = trustManager.getPeer(remoteIdentity.deviceId)!!
        assertTrue(peerInDb.keyExchangeComplete)
        assertArrayEquals(sessionKey, peerInDb.sessionKey)

        // Check symmetry against remote side computing the same secret
        val localIdentity = localIdentityManager.getIdentitySync()!!
        val remoteSecret = peerIdentityManager.deriveSharedSecret(localIdentity.publicKey)
        assertArrayEquals(remoteSecret, sessionKey)
    }

    @Test
    fun testQueryPeersByTrustStateFlow() = runTest {
        val id1 = UUID.randomUUID().toString()
        val id2 = UUID.randomUUID().toString()
        val id3 = UUID.randomUUID().toString()

        val dummyKey = ByteArray(65) { 0x04 }

        val peer1 = trustManager.recordDiscoveredPeer(id1, "Peer1", dummyKey)
        val peer2 = trustManager.recordDiscoveredPeer(id2, "Peer2", dummyKey)
        val peer3 = trustManager.recordDiscoveredPeer(id3, "Peer3", dummyKey)

        trustManager.updateTrustState(id1, TrustState.VERIFIED)
        trustManager.updateTrustState(id2, TrustState.VERIFICATION_NEEDED)
        // peer3 remains UNVERIFIED

        val verifiedList = trustManager.getPeersByTrustState(TrustState.VERIFIED).first()
        assertEquals(1, verifiedList.size)
        assertEquals(id1, verifiedList[0].deviceId)

        val neededList = trustManager.getPeersByTrustState(TrustState.VERIFICATION_NEEDED).first()
        assertEquals(1, neededList.size)
        assertEquals(id2, neededList[0].deviceId)

        val unverifiedList = trustManager.getPeersByTrustState(TrustState.UNVERIFIED).first()
        assertEquals(1, unverifiedList.size)
        assertEquals(id3, unverifiedList[0].deviceId)
    }

    private class FakePeerIdentityDao : PeerIdentityDao {
        private val peers = ConcurrentHashMap<String, PeerIdentityEntity>()
        private val peersFlow = MutableStateFlow<List<PeerIdentityEntity>>(emptyList())

        private fun updateFlow() {
            peersFlow.value = peers.values.sortedByDescending { it.lastSeen }
        }

        override fun getAllPeers(): Flow<List<PeerIdentityEntity>> = peersFlow

        override fun getTrustedPeers(): Flow<List<PeerIdentityEntity>> =
            peersFlow.map { list -> list.filter { it.trusted } }

        override fun getPeersByTrustState(state: TrustState): Flow<List<PeerIdentityEntity>> =
            peersFlow.map { list -> list.filter { it.trustState == state } }

        override suspend fun upsert(peer: PeerIdentityEntity) {
            peers[peer.deviceId] = peer
            updateFlow()
        }

        override suspend fun updateSessionKey(deviceId: String, sessionKey: ByteArray) {
            peers[deviceId]?.let {
                peers[deviceId] = it.copy(sessionKey = sessionKey, keyExchangeComplete = true)
                updateFlow()
            }
        }

        override suspend fun updateLastSeen(deviceId: String, timestamp: Long) {
            peers[deviceId]?.let {
                peers[deviceId] = it.copy(lastSeen = timestamp)
                updateFlow()
            }
        }

        override suspend fun updateTrust(deviceId: String, trusted: Boolean) {
            peers[deviceId]?.let {
                peers[deviceId] = it.copy(trusted = trusted)
                updateFlow()
            }
        }

        override suspend fun updateTrustState(deviceId: String, trustState: TrustState, trusted: Boolean) {
            peers[deviceId]?.let {
                peers[deviceId] = it.copy(trustState = trustState, trusted = trusted)
                updateFlow()
            }
        }

        override suspend fun getById(deviceId: String): PeerIdentityEntity? = peers[deviceId]

        override suspend fun delete(deviceId: String) {
            peers.remove(deviceId)
            updateFlow()
        }

        override suspend fun deleteAll() {
            peers.clear()
            updateFlow()
        }
    }
}
