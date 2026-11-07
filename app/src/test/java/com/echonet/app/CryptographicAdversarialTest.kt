package com.echonet.app

import com.echonet.app.data.local.db.dao.PeerIdentityDao
import com.echonet.app.data.local.db.entity.PeerIdentityEntity
import com.echonet.app.data.local.identity.IdentityManager
import com.echonet.app.data.local.identity.PeerTrustManager
import com.echonet.app.data.model.TrustState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.spec.ECGenParameterSpec
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * Adversarial stress testing and empirical challenge harness for ECHO-NET Milestone M1.
 * Tests edge cases, attack scenarios, malformed inputs, key substitutions,
 * and high-concurrency ECDH derivation.
 */
class CryptographicAdversarialTest {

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

    // =========================================================================
    // Challenge Dimension 1: Fingerprint Verification Bypass & Manipulation
    // =========================================================================

    @Test
    fun testFingerprintVerificationCaseInsensitivity() = runTest {
        val remoteIdentity = peerIdentityManager.getIdentitySync()!!
        val recorded = trustManager.recordDiscoveredPeer(
            deviceId = remoteIdentity.deviceId,
            nodeName = remoteIdentity.nodeName,
            publicKey = remoteIdentity.publicKey
        )

        // Lowercase formatted fingerprint (e.g. "a1b2-c3d4")
        val lowerFormatted = recorded.formattedFingerprint.lowercase()
        val verifiedLower = trustManager.verifyPeer(recorded.deviceId, lowerFormatted)
        assertTrue("Lowercase formatted fingerprint must verify correctly", verifiedLower)

        val peer = trustManager.getPeer(recorded.deviceId)!!
        assertEquals(TrustState.VERIFIED, peer.trustState)
        assertTrue(peer.trusted)
    }

    @Test
    fun testFingerprintVerificationWhitespaceTolerance() = runTest {
        val remoteIdentity = peerIdentityManager.getIdentitySync()!!
        val recorded = trustManager.recordDiscoveredPeer(
            deviceId = remoteIdentity.deviceId,
            nodeName = remoteIdentity.nodeName,
            publicKey = remoteIdentity.publicKey
        )

        // Input with leading, trailing, and padded whitespace
        val paddedInput = "   ${recorded.formattedFingerprint}   "
        val verified = trustManager.verifyPeer(recorded.deviceId, paddedInput)
        assertTrue("Padded whitespace must be trimmed and verify successfully", verified)
    }

    @Test
    fun testFingerprintVerificationRejectsTruncatedStrings() = runTest {
        val remoteIdentity = peerIdentityManager.getIdentitySync()!!
        val recorded = trustManager.recordDiscoveredPeer(
            deviceId = remoteIdentity.deviceId,
            nodeName = remoteIdentity.nodeName,
            publicKey = remoteIdentity.publicKey
        )

        val rawFingerprint = recorded.fingerprint // 8 hex chars
        assertEquals(8, rawFingerprint.length)

        // Adversarial test: Truncated prefix (1 to 7 chars)
        for (len in 0 until 8) {
            val truncated = rawFingerprint.substring(0, len)
            val result = trustManager.verifyPeer(recorded.deviceId, truncated)
            assertFalse(
                "Truncated fingerprint of length $len ('$truncated') must NEVER verify!",
                result
            )
        }

        // Empty string and only dashes
        assertFalse("Empty string must not verify", trustManager.verifyPeer(recorded.deviceId, ""))
        assertFalse("Dashes only must not verify", trustManager.verifyPeer(recorded.deviceId, "----"))
        assertFalse("Spaces only must not verify", trustManager.verifyPeer(recorded.deviceId, "   "))

        // Ensure trust state was not mutated by failed attempts
        val peerAfter = trustManager.getPeer(recorded.deviceId)!!
        assertEquals(TrustState.UNVERIFIED, peerAfter.trustState)
        assertFalse(peerAfter.trusted)
    }

    @Test
    fun testFingerprintVerificationRejectsMutatedAndExtendedStrings() = runTest {
        val remoteIdentity = peerIdentityManager.getIdentitySync()!!
        val recorded = trustManager.recordDiscoveredPeer(
            deviceId = remoteIdentity.deviceId,
            nodeName = remoteIdentity.nodeName,
            publicKey = remoteIdentity.publicKey
        )

        val raw = recorded.fingerprint

        // Single-character mutation at every index
        for (i in raw.indices) {
            val mutatedChar = if (raw[i] == 'A') 'B' else 'A'
            val mutated = raw.substring(0, i) + mutatedChar + raw.substring(i + 1)
            val result = trustManager.verifyPeer(recorded.deviceId, mutated)
            assertFalse("Mutated character at index $i ('$mutated') must be rejected", result)
        }

        // Appended extra hex characters
        assertFalse(
            "Extended fingerprint (10 chars) must be rejected",
            trustManager.verifyPeer(recorded.deviceId, raw + "00")
        )

        // Non-hex characters
        assertFalse(
            "Non-hex characters must be rejected",
            trustManager.verifyPeer(recorded.deviceId, "ZZZZ-YYYY")
        )
        assertFalse(
            "Special characters must be rejected",
            trustManager.verifyPeer(recorded.deviceId, "!@#$-%^&*")
        )

        // Non-existent device ID
        assertFalse(
            "Non-existent deviceId must return false",
            trustManager.verifyPeer(UUID.randomUUID().toString(), recorded.formattedFingerprint)
        )
    }

    // =========================================================================
    // Challenge Dimension 2: Malformed / Corrupted Public Key Presentation
    // =========================================================================

    @Test
    fun testDeriveSharedSecretWithCorruptedBytesGracefullyReturnsNull() {
        // Test suite verifying that invalid public key bytes never throw unhandled exceptions

        // 1. Empty byte array
        assertNull("Empty bytes must return null", localIdentityManager.deriveSharedSecret(ByteArray(0)))

        // 2. Truncated DER header (1 to 20 random bytes)
        for (size in 1..20) {
            val junk = ByteArray(size) { (it * 7).toByte() }
            assertNull("Junk byte array of size $size must return null without crashing", localIdentityManager.deriveSharedSecret(junk))
        }

        // 3. Non-DER bytes (all zeros, all 0xFF, random bytes)
        assertNull("All zeros must return null", localIdentityManager.deriveSharedSecret(ByteArray(65) { 0x00 }))
        assertNull("All 0xFF must return null", localIdentityManager.deriveSharedSecret(ByteArray(65) { 0xFF.toByte() }))

        // 4. Invalid curve point (0x04 uncompressed prefix followed by zeros)
        val invalidPoint = ByteArray(65) { 0x00 }.apply { this[0] = 0x04 }
        assertNull("Invalid curve point must return null", localIdentityManager.deriveSharedSecret(invalidPoint))

        // 5. Huge junk payload (256 KB)
        val hugeJunk = ByteArray(256 * 1024) { 0x42 }
        assertNull("Huge junk payload must return null without OOM/hang", localIdentityManager.deriveSharedSecret(hugeJunk))
    }

    @Test
    fun testDeriveSharedSecretWithIncompatibleKeyTypesReturnsNull() {
        // Test with a valid RSA public key DER encoding instead of EC
        val rsaKpg = KeyPairGenerator.getInstance("RSA")
        rsaKpg.initialize(2048)
        val rsaKeyPair = rsaKpg.generateKeyPair()
        val rsaPublicKeyBytes = rsaKeyPair.public.encoded

        // Passing valid RSA public key bytes to ECDH derivation
        val result = localIdentityManager.deriveSharedSecret(rsaPublicKeyBytes)
        assertNull("RSA public key passed to ECDH must return null gracefully", result)
    }

    @Test
    fun testDeriveSharedSecretWithDifferentCurveKeyReturnsNull() {
        // Test with an EC key generated on a different curve: secp384r1 (P-384) instead of secp256r1 (P-256)
        try {
            val ecKpg = KeyPairGenerator.getInstance("EC")
            ecKpg.initialize(ECGenParameterSpec("secp384r1"))
            val p384KeyPair = ecKpg.generateKeyPair()
            val p384Bytes = p384KeyPair.public.encoded

            val result = localIdentityManager.deriveSharedSecret(p384Bytes)
            assertNull("P-384 key passed to P-256 ECDH must return null gracefully", result)
        } catch (_: Exception) {
            // Some test environments may not support secp384r1; skip if curve unavailable
        }
    }

    @Test
    fun testDeriveSharedSecretWhenUninitializedReturnsNull() = runTest {
        val uninitializedManager = IdentityManager()
        val remoteIdentity = peerIdentityManager.getIdentitySync()!!

        // Calling deriveSharedSecret on an identity manager that hasn't initialized its identity
        val secret = uninitializedManager.deriveSharedSecret(remoteIdentity.publicKey)
        assertNull("Uninitialized manager must return null when deriving secret", secret)
    }

    // =========================================================================
    // Challenge Dimension 3: Sequential Key Substitution & Re-keying Attacks
    // =========================================================================

    @Test
    fun testSequentialKeySubstitutionStateTransitions() = runTest {
        val targetDeviceId = UUID.randomUUID().toString()

        val aliceManager = IdentityManager()
        val aliceIdentity = aliceManager.initializeIdentity("Alice")

        // 1. Initial discovery -> UNVERIFIED
        val peerV1 = trustManager.recordDiscoveredPeer(
            deviceId = targetDeviceId,
            nodeName = "Alice",
            publicKey = aliceIdentity.publicKey
        )
        assertEquals(TrustState.UNVERIFIED, peerV1.trustState)
        assertFalse(peerV1.trusted)

        // 2. Out-of-band verification -> VERIFIED
        val verified = trustManager.verifyPeer(targetDeviceId, aliceIdentity.formattedFingerprint)
        assertTrue(verified)
        var storedPeer = trustManager.getPeer(targetDeviceId)!!
        assertEquals(TrustState.VERIFIED, storedPeer.trustState)
        assertTrue(storedPeer.trusted)

        // Establish session key with genuine Alice
        val sessionKey1 = trustManager.establishSessionKey(targetDeviceId)
        assertNotNull(sessionKey1)
        storedPeer = trustManager.getPeer(targetDeviceId)!!
        assertTrue(storedPeer.keyExchangeComplete)
        assertNotNull(storedPeer.sessionKey)

        // 3. Attacker Eve substitutes key for Alice's deviceId
        val eveManager = IdentityManager()
        val eveIdentity = eveManager.initializeIdentity("Eve-Impersonator")

        val peerV2 = trustManager.recordDiscoveredPeer(
            deviceId = targetDeviceId,
            nodeName = "Alice",
            publicKey = eveIdentity.publicKey // Eve's key!
        )

        // Key substitution MUST force VERIFICATION_NEEDED and revoke trust & session key
        assertEquals(TrustState.VERIFICATION_NEEDED, peerV2.trustState)
        assertFalse("Trust must be revoked on key change", peerV2.trusted)
        assertFalse("keyExchangeComplete must be reset", peerV2.keyExchangeComplete)
        assertNull("Session key must be cleared", peerV2.sessionKey)

        storedPeer = trustManager.getPeer(targetDeviceId)!!
        assertEquals(TrustState.VERIFICATION_NEEDED, storedPeer.trustState)
        assertFalse(storedPeer.trusted)
        assertNull(storedPeer.sessionKey)

        // 4. Repeated presentation of Eve's key must REMAIN VERIFICATION_NEEDED
        val peerV2Repeat = trustManager.recordDiscoveredPeer(
            deviceId = targetDeviceId,
            nodeName = "Alice",
            publicKey = eveIdentity.publicKey
        )
        assertEquals(
            "Repeated presentation of substituted key must remain VERIFICATION_NEEDED",
            TrustState.VERIFICATION_NEEDED,
            peerV2Repeat.trustState
        )
        assertFalse(peerV2Repeat.trusted)

        // 5. Alice's old fingerprint must NOT verify Eve's key
        val verifyWithOldFingerprint = trustManager.verifyPeer(targetDeviceId, aliceIdentity.formattedFingerprint)
        assertFalse("Old fingerprint must not verify new public key", verifyWithOldFingerprint)
        assertEquals(TrustState.VERIFICATION_NEEDED, trustManager.getPeer(targetDeviceId)!!.trustState)

        // 6. Alice returns and presents her original key -> triggers key change again
        val peerV3 = trustManager.recordDiscoveredPeer(
            deviceId = targetDeviceId,
            nodeName = "Alice",
            publicKey = aliceIdentity.publicKey
        )
        assertEquals(TrustState.VERIFICATION_NEEDED, peerV3.trustState)
        assertFalse(peerV3.trusted)

        // 7. Re-verifying Alice's key out-of-band restores VERIFIED state
        val reVerified = trustManager.verifyPeer(targetDeviceId, aliceIdentity.formattedFingerprint)
        assertTrue(reVerified)
        val finalPeer = trustManager.getPeer(targetDeviceId)!!
        assertEquals(TrustState.VERIFIED, finalPeer.trustState)
        assertTrue(finalPeer.trusted)
    }

    // =========================================================================
    // Challenge Dimension 4: High-Concurrency Stress Testing
    // =========================================================================

    @Test
    fun testHighConcurrencyECDHDerivation() = runTest {
        val aliceManager = IdentityManager()
        val bobManager = IdentityManager()

        aliceManager.initializeIdentity("Alice-Concurrent")
        val bobIdentity = bobManager.initializeIdentity("Bob-Concurrent")

        val concurrencyCount = 50
        val successCount = AtomicInteger(0)

        // Run 50 concurrent derivations on Dispatchers.Default
        withContext(Dispatchers.Default) {
            val deferreds = (1..concurrencyCount).map {
                async {
                    val secret = aliceManager.deriveSharedSecret(bobIdentity.publicKey)
                    if (secret != null && secret.size == 32) {
                        successCount.incrementAndGet()
                    }
                    secret
                }
            }
            val results = deferreds.awaitAll()

            // All 50 must succeed
            assertEquals(concurrencyCount, successCount.get())

            // All 50 derived secrets must be non-null and identical
            val firstSecret = results[0]
            assertNotNull(firstSecret)
            for (i in 1 until concurrencyCount) {
                assertArrayEquals(
                    "All concurrent derivations must produce identical shared secrets",
                    firstSecret,
                    results[i]
                )
            }
        }
    }

    @Test
    fun testHighConcurrencyMultiPeerRegistrationAndDerivation() = runTest {
        val peerCount = 50
        val peerIdentities = withContext(Dispatchers.Default) {
            (1..peerCount).map { idx ->
                async {
                    val mgr = IdentityManager()
                    mgr.initializeIdentity("Peer-$idx")
                }
            }.awaitAll()
        }

        // Concurrently register all 50 peers in PeerTrustManager
        withContext(Dispatchers.Default) {
            val registrationJobs = peerIdentities.map { peerId ->
                async {
                    trustManager.recordDiscoveredPeer(
                        deviceId = peerId.deviceId,
                        nodeName = peerId.nodeName,
                        publicKey = peerId.publicKey
                    )
                }
            }
            registrationJobs.awaitAll()
        }

        // Verify all 50 peers are stored as UNVERIFIED
        val allPeers = trustManager.allPeers.first()
        assertEquals(peerCount, allPeers.size)
        assertTrue(allPeers.all { it.trustState == TrustState.UNVERIFIED })

        // Concurrently establish session keys for all 50 peers
        val establishedCount = AtomicInteger(0)
        withContext(Dispatchers.Default) {
            val sessionJobs = peerIdentities.map { peerId ->
                async {
                    val secret = trustManager.establishSessionKey(peerId.deviceId)
                    if (secret != null && secret.size == 32) {
                        establishedCount.incrementAndGet()
                    }
                }
            }
            sessionJobs.awaitAll()
        }

        assertEquals(peerCount, establishedCount.get())
        val allUpdatedPeers = trustManager.allPeers.first()
        assertTrue(allUpdatedPeers.all { it.keyExchangeComplete && it.sessionKey != null })
    }

    // =========================================================================
    // Fake DAO Implementation for Isolated In-Memory Testing
    // =========================================================================

    private class FakePeerIdentityDao : PeerIdentityDao {
        private val peers = ConcurrentHashMap<String, PeerIdentityEntity>()
        private val peersFlow = MutableStateFlow<List<PeerIdentityEntity>>(emptyList())

        private fun updateFlow() {
            synchronized(peers) {
                peersFlow.value = peers.values.sortedByDescending { it.lastSeen }
            }
        }

        override fun getAllPeers(): Flow<List<PeerIdentityEntity>> = peersFlow

        override fun getTrustedPeers(): Flow<List<PeerIdentityEntity>> =
            peersFlow.map { list -> list.filter { it.trusted } }

        override fun getPeersByTrustState(state: TrustState): Flow<List<PeerIdentityEntity>> =
            peersFlow.map { list -> list.filter { it.trustState == state } }

        override suspend fun upsert(peer: PeerIdentityEntity) {
            synchronized(peers) {
                peers[peer.deviceId] = peer
                peersFlow.value = peers.values.sortedByDescending { it.lastSeen }
            }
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
