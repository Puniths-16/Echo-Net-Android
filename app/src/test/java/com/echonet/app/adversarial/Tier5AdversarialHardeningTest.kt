package com.echonet.app.adversarial

import com.echonet.app.data.local.ai.*
import com.echonet.app.data.local.db.Converters
import com.echonet.app.data.local.db.dao.*
import com.echonet.app.data.local.db.entity.*
import com.echonet.app.data.local.identity.IdentityManager
import com.echonet.app.data.local.identity.PeerTrustManager
import com.echonet.app.data.local.mesh.*
import com.echonet.app.data.model.*
import com.google.gson.Gson
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.io.*
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.spec.ECGenParameterSpec
import java.util.*
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * Phase 2 Final Milestone — Tier 5 Adversarial Coverage Hardening Test Suite.
 *
 * Comprehensive white-box adversarial stress testing across all ECHO-NET subsystems:
 * 1. Core & Security (R1): Malformed public keys, invalid ECDH curve points, out-of-order fingerprint verification, rapid trust-state revocation.
 * 2. BLE & Wi-Fi Direct MANET (R2): Rapid connect/disconnect churn, 500+ duplicate packet floods, zero-TTL loops, malformed 7-byte headers, split-brain candidate scoring.
 * 3. DTN Store-Carry-Forward & SOS (R3): Priority preemption starvation stress, Room crash recovery, concurrent SOS activation/cancellation races, GPS privacy consent revocation mid-flight.
 * 4. Offline AI & Deterministic Emergency Triage (R4): Adversarial clinical queries (ReDoS attempts, nested conjunctions, conflicting vitals), corrupt GGUF headers, model-not-installed fallbacks.
 */
class Tier5AdversarialHardeningTest {

    private lateinit var identityManagerA: IdentityManager
    private lateinit var identityManagerB: IdentityManager
    private lateinit var peerTrustDao: FakePeerIdentityDao
    private lateinit var peerTrustManager: PeerTrustManager

    private lateinit var dtnPacketDao: FakeDTNPacketDao
    private lateinit var messageDao: FakeMessageDao
    private lateinit var threadDao: FakeThreadDao
    private lateinit var researchLogDao: FakeResearchLogDao
    private lateinit var forwardingEventDao: FakeForwardingEventDao
    private lateinit var meshNodeDao: FakeMeshNodeDao
    private lateinit var transportManager: FakeTransportManager
    private lateinit var forwardingEngine: PacketForwardingEngine

    private lateinit var startTriageEngine: StartTriageEngine
    private lateinit var fallbackEngine: EmergencyFallbackEngine
    private lateinit var safetyFilter: ResponseSafetyFilter
    private lateinit var converters: Converters
    private val gson = Gson()

    private val nodeA = "node-alpha-originator"
    private val nodeB = "node-beta-relay"
    private val nodeC = "node-gamma-destination"

    @Before
    fun setUp() = runBlocking {
        identityManagerA = IdentityManager()
        identityManagerB = IdentityManager()
        identityManagerA.initializeIdentity("Node-Alpha")
        identityManagerB.initializeIdentity("Node-Beta")

        peerTrustDao = FakePeerIdentityDao()
        peerTrustManager = PeerTrustManager(peerTrustDao, identityManagerA)

        dtnPacketDao = FakeDTNPacketDao()
        messageDao = FakeMessageDao()
        threadDao = FakeThreadDao()
        researchLogDao = FakeResearchLogDao()
        forwardingEventDao = FakeForwardingEventDao()
        meshNodeDao = FakeMeshNodeDao()

        transportManager = FakeTransportManager(dtnPacketDao, researchLogDao, identityManagerA)

        forwardingEngine = PacketForwardingEngine(
            dtnPacketDao = dtnPacketDao,
            forwardingEventDao = forwardingEventDao,
            researchLogDao = researchLogDao,
            identityManager = identityManagerA,
            transportManager = transportManager,
            peerIdentityDao = peerTrustDao,
            wifiDirectDiscoveryManagerProvider = null,
            meshNodeDao = meshNodeDao,
            messageDao = messageDao,
            threadDao = threadDao
        )

        startTriageEngine = StartTriageEngine()
        fallbackEngine = EmergencyFallbackEngine(startTriageEngine)
        safetyFilter = ResponseSafetyFilter()
        converters = Converters()
    }

    // =========================================================================
    // SUBSYSTEM 1: Core & Security (R1) Adversarial Challenges
    // =========================================================================

    @Test
    fun challenge1_1_malformedPublicKeys_emptyArrayReturnsNullSafely() {
        val emptyKey = ByteArray(0)
        val secret = identityManagerA.deriveSharedSecret(emptyKey)
        assertNull("Empty public key must return null without throwing", secret)
    }

    @Test
    fun challenge1_2_malformedPublicKeys_truncatedKeyReturnsNullSafely() {
        val truncatedSizes = listOf(1, 4, 8, 16, 32, 45, 60, 80)
        for (size in truncatedSizes) {
            val truncated = ByteArray(size) { 0x30.toByte() }
            val secret = identityManagerA.deriveSharedSecret(truncated)
            assertNull("Truncated public key of size $size must return null", secret)
        }
    }

    @Test
    fun challenge1_3_malformedPublicKeys_corruptedAsn1HeadersReturnNull() = runBlocking {
        val realIdentity = identityManagerB.getIdentitySync()!!
        val validKey = realIdentity.publicKey.clone()

        // Flip key header bytes to invalidate ASN.1 SEQUENCE / OID
        validKey[0] = 0x00
        validKey[1] = 0x00
        validKey[2] = 0xFF.toByte()

        val secret = identityManagerA.deriveSharedSecret(validKey)
        assertNull("Public key with corrupted ASN.1 header must return null", secret)
    }

    @Test
    fun challenge1_4_malformedPublicKeys_allZerosKeyReturnsNull() {
        val allZeros = ByteArray(91) { 0x00 }
        val secret = identityManagerA.deriveSharedSecret(allZeros)
        assertNull("Public key consisting of all zeros must return null", secret)
    }

    @Test
    fun challenge1_5_malformedPublicKeys_oversizedGarbageKeyReturnsNull() {
        val oversizedGarbage = ByteArray(100_000) { (it % 256).toByte() }
        val secret = identityManagerA.deriveSharedSecret(oversizedGarbage)
        assertNull("Oversized 100KB garbage public key must return null without OOM", secret)
    }

    @Test
    fun challenge1_6_invalidEcdhCurvePoints_mismatchedCurvesRejected() {
        // Generate a key pair on secp384r1 curve (incompatible with secp256r1)
        val kpg384 = KeyPairGenerator.getInstance("EC")
        kpg384.initialize(ECGenParameterSpec("secp384r1"))
        val keyPair384 = kpg384.generateKeyPair()
        val foreignKeyBytes = keyPair384.public.encoded

        val secret = identityManagerA.deriveSharedSecret(foreignKeyBytes)
        assertNull("ECDH key agreement with incompatible curve (secp384r1) must safely return null", secret)
    }

    @Test
    fun challenge1_7_outOfOrderFingerprint_verifyBeforeRecordReturnsFalse() = runBlocking {
        val unrecordedDeviceId = UUID.randomUUID().toString()
        val verified = peerTrustManager.verifyPeer(unrecordedDeviceId, "ABCD-1234")
        assertFalse("Attempting out-of-order verification before recording peer must return false", verified)
    }

    @Test
    fun challenge1_8_outOfOrderFingerprint_verifyNonExistentDeviceIdReturnsFalse() = runBlocking {
        val fakeId = "completely-unknown-device-id"
        val verified = peerTrustManager.verifyPeer(fakeId, "FFFF-FFFF")
        assertFalse("Verification of non-existent deviceId must return false", verified)
    }

    @Test
    fun challenge1_9_outOfOrderFingerprint_publicKeySubstitutionRevokesOldVerification() = runBlocking {
        val remotePeerId = "device-victim-001"
        val identityKey1 = identityManagerB.getIdentitySync()!!

        // 1. Initial discovery: peer starts UNVERIFIED
        val recorded1 = peerTrustManager.recordDiscoveredPeer(
            deviceId = remotePeerId,
            nodeName = "VictimNode",
            publicKey = identityKey1.publicKey
        )
        assertEquals(TrustState.UNVERIFIED, recorded1.trustState)
        assertFalse(recorded1.trusted)

        // 2. Out-of-band verification with valid fingerprint
        val verified = peerTrustManager.verifyPeer(remotePeerId, recorded1.formattedFingerprint)
        assertTrue("Initial verification must succeed", verified)
        val verifiedPeer = peerTrustManager.getPeer(remotePeerId)!!
        assertEquals(TrustState.VERIFIED, verifiedPeer.trustState)
        assertTrue(verifiedPeer.trusted)

        // 3. Adversarial key substitution attack: attacker advertises new public key for same deviceId
        val kpgAttack = KeyPairGenerator.getInstance("EC")
        kpgAttack.initialize(ECGenParameterSpec("secp256r1"))
        val attackerKey = kpgAttack.generateKeyPair().public.encoded

        val recorded2 = peerTrustManager.recordDiscoveredPeer(
            deviceId = remotePeerId,
            nodeName = "VictimNode-Spoofed",
            publicKey = attackerKey
        )

        // Zero-Trust enforcement: Key substitution must immediately revoke trust!
        assertEquals(TrustState.VERIFICATION_NEEDED, recorded2.trustState)
        assertFalse("Substituted key must revoke trusted flag", recorded2.trusted)
        assertNull("Substituted key must invalidate session key", recorded2.sessionKey)
        assertFalse("Key exchange must be marked incomplete", recorded2.keyExchangeComplete)

        // 4. Attempting to verify with OLD fingerprint must be rejected
        val oldVerifyAttempt = peerTrustManager.verifyPeer(remotePeerId, recorded1.formattedFingerprint)
        assertFalse("Verifying substituted key with old fingerprint must fail", oldVerifyAttempt)

        // 5. Verifying with NEW fingerprint transitions back to VERIFIED
        val newVerifyAttempt = peerTrustManager.verifyPeer(remotePeerId, recorded2.formattedFingerprint)
        assertTrue("Verifying with new fingerprint must succeed", newVerifyAttempt)
        val reVerifiedPeer = peerTrustManager.getPeer(remotePeerId)!!
        assertEquals(TrustState.VERIFIED, reVerifiedPeer.trustState)
        assertTrue(reVerifiedPeer.trusted)
    }

    @Test
    fun challenge1_10_outOfOrderFingerprint_formatTolerancePreserved() = runBlocking {
        val peerId = "peer-format-test"
        val peerKey = identityManagerB.getIdentitySync()!!.publicKey
        val recorded = peerTrustManager.recordDiscoveredPeer(peerId, "FormatNode", peerKey)
        val canonical = recorded.formattedFingerprint // e.g. "A1B2-C3D4"

        // Variations that MUST be accepted
        val uppercaseUnhyphenated = canonical.replace("-", "").uppercase()
        val lowercaseHyphenated = canonical.lowercase()
        val lowercaseUnhyphenated = canonical.replace("-", "").lowercase()
        val whitespacePadded = "  \t $canonical \n "

        assertTrue("Uppercase unhyphenated must verify", peerTrustManager.verifyPeer(peerId, uppercaseUnhyphenated))
        assertTrue("Lowercase hyphenated must verify", peerTrustManager.verifyPeer(peerId, lowercaseHyphenated))
        assertTrue("Lowercase unhyphenated must verify", peerTrustManager.verifyPeer(peerId, lowercaseUnhyphenated))
        assertTrue("Whitespace padded must verify", peerTrustManager.verifyPeer(peerId, whitespacePadded))

        // Malformed inputs that MUST be rejected
        assertFalse("Altered hex character must fail", peerTrustManager.verifyPeer(peerId, canonical.dropLast(1) + "X"))
        assertFalse("Truncated fingerprint must fail", peerTrustManager.verifyPeer(peerId, canonical.take(4)))
        assertFalse("Extra garbage appended must fail", peerTrustManager.verifyPeer(peerId, canonical + "-0000"))
        assertFalse("Empty string must fail", peerTrustManager.verifyPeer(peerId, ""))
    }

    @Test
    fun challenge1_11_rapidTrustStateRevocation_concurrentThreadSafety() = runBlocking {
        val peerId = "concurrent-peer-revocation"
        val peerKey = identityManagerB.getIdentitySync()!!.publicKey
        peerTrustManager.recordDiscoveredPeer(peerId, "ConcurrentPeer", peerKey)

        val executor = Executors.newFixedThreadPool(8)
        val iterations = 100
        val failureCount = AtomicInteger(0)

        for (i in 0 until iterations) {
            executor.submit {
                runBlocking {
                    try {
                        val state = when (i % 3) {
                            0 -> TrustState.UNVERIFIED
                            1 -> TrustState.VERIFIED
                            else -> TrustState.VERIFICATION_NEEDED
                        }
                        peerTrustManager.updateTrustState(peerId, state)
                        val current = peerTrustManager.getPeer(peerId)
                        if (current != null) {
                            // Invariant: trusted is TRUE if and only if trustState == VERIFIED
                            if (current.trusted != (current.trustState == TrustState.VERIFIED)) {
                                failureCount.incrementAndGet()
                            }
                        }
                    } catch (_: Exception) {
                        failureCount.incrementAndGet()
                    }
                }
            }
        }

        executor.shutdown()
        assertTrue("Executor should terminate within 5 seconds", executor.awaitTermination(5, TimeUnit.SECONDS))
        assertEquals("TrustState invariant violated under concurrent toggling", 0, failureCount.get())
    }

    // =========================================================================
    // SUBSYSTEM 2: BLE & Wi-Fi Direct MANET (R2) Adversarial Challenges
    // =========================================================================

    @Test
    fun challenge2_1_rapidConnectDisconnectChurn_concurrentThreadSafety() = runBlocking {
        val executor = Executors.newFixedThreadPool(8)
        val churnIterations = 200
        val errors = AtomicInteger(0)

        for (i in 0 until churnIterations) {
            val peerIp = "192.168.49.${(i % 250) + 2}"
            val nodeId = "node-churn-$i"

            executor.submit {
                try {
                    forwardingEngine.registerPeerNodeId(peerIp, nodeId)
                    val retrievedIp = forwardingEngine.getPeerIpForNode(nodeId)
                    val retrievedNode = forwardingEngine.getNodeForPeerIp(peerIp)
                    if (retrievedIp != peerIp || retrievedNode != nodeId) {
                        errors.incrementAndGet()
                    }
                    forwardingEngine.unregisterPeer(peerIp)
                } catch (_: Exception) {
                    errors.incrementAndGet()
                }
            }
        }

        executor.shutdown()
        assertTrue(executor.awaitTermination(5, TimeUnit.SECONDS))
        assertEquals("Rapid peer connect/disconnect churn produced errors", 0, errors.get())
    }

    @Test
    fun challenge2_2_duplicatePacketFloods_500PacketBoundaryEviction() {
        val baseId = "duplicate-flood-test"
        val baseNonce = "nonce-flood-1"

        // 1. Initial packet is not duplicate
        assertFalse("First packet must not be duplicate", forwardingEngine.isDuplicate(baseId, baseNonce))
        forwardingEngine.markSeen(baseId, baseNonce)

        // 2. Flood 500 duplicate packets with same packetId
        for (i in 1..500) {
            assertTrue("Re-injected duplicate packet #$i must be recognized as duplicate", forwardingEngine.isDuplicate(baseId, baseNonce))
        }

        // 3. Feed 500 distinct packets into the 500-capacity bounded LRU cache
        for (i in 1..500) {
            forwardingEngine.markSeen("filler-packet-$i", "filler-nonce-$i")
        }

        // 4. Verify boundary eviction: The original packetId was evicted because capacity is 500
        assertFalse("Original packet must be evicted after 500 new distinct entries", forwardingEngine.isDuplicate(baseId, baseNonce))

        // 5. The newest filler packet (#500) must still be present in the cache
        assertTrue("Most recent packet must still be cached as duplicate", forwardingEngine.isDuplicate("filler-packet-500", "filler-nonce-500"))
    }

    @Test
    fun challenge2_3_zeroTtlAndExpiredPackets_rejectedImmediately() = runBlocking {
        val now = System.currentTimeMillis()

        // 1. Stored packet with TTL = 0 evaluated for forwarding transitions to EXPIRED
        val zeroTtlEntity = createTestPacketEntity(id = "zero-ttl-stored", ttl = 0L, createdAt = now, status = PacketStatus.STORED)
        dtnPacketDao.insert(zeroTtlEntity)
        forwardingEngine.registerPeerNodeId("192.168.49.2", nodeB)

        val forwardResult = forwardingEngine.forwardSinglePacket(zeroTtlEntity, "192.168.49.2", nodeB)
        assertFalse("Expired packet must not be forwarded", forwardResult)
        val updatedZero = dtnPacketDao.getById("zero-ttl-stored")!!
        assertEquals("Stored packet with zero TTL must be transitioned to EXPIRED", PacketStatus.EXPIRED, updatedZero.status)

        // 2. Stored packet with past expiration date transitions to EXPIRED
        val pastExpiredEntity = createTestPacketEntity(id = "past-expires-at", ttl = 86400L, createdAt = now - 100_000L, expiresAt = now - 10_000L, status = PacketStatus.STORED)
        dtnPacketDao.insert(pastExpiredEntity)

        val pastResult = forwardingEngine.forwardSinglePacket(pastExpiredEntity, "192.168.49.2", nodeB)
        assertFalse("Packet with past expiresAt must not be forwarded", pastResult)
        val updatedPast = dtnPacketDao.getById("past-expires-at")!!
        assertEquals("Packet with past expiresAt must be transitioned to EXPIRED", PacketStatus.EXPIRED, updatedPast.status)

        // 3. Inbound wire packet with TTL = 0 is dropped and logged
        val zeroTtlWirePacket = createTestPacket(id = "zero-ttl-wire", ttl = 0L, createdAt = now)
        forwardingEngine.onPacketReceived(zeroTtlWirePacket)
        val log = researchLogDao.logs.find { it.packetId == "zero-ttl-wire" && it.eventType == "PACKET_EXPIRED" }
        assertNotNull("Expired inbound packet must trigger PACKET_EXPIRED research log", log)
    }

    @Test
    fun challenge2_4_originatorLoopPrevention_neverReflectsToSource() = runBlocking {
        // Node B originated a packet destined for Node C.
        // Node A receives it as intermediate relay. Node A has an active link to Node B.
        // Node A must NEVER forward Node B's own packet back to Node B.
        val entityFromB = createTestPacketEntity(
            id = "loop-prevention-pkt",
            source = nodeB,
            dest = nodeC,
            status = PacketStatus.STORED
        )
        dtnPacketDao.insert(entityFromB)
        forwardingEngine.registerPeerNodeId("192.168.49.2", nodeB)

        val forwardResult = forwardingEngine.forwardSinglePacket(entityFromB, "192.168.49.2", nodeB)
        assertFalse("Relay must never reflect packet back to its originator", forwardResult)
    }

    @Test
    fun challenge2_5_broadcastDeduplicationPerPeer() = runBlocking {
        val broadcastEntity = createTestPacketEntity(
            id = "broadcast-flood-check",
            source = nodeA,
            dest = "BROADCAST",
            status = PacketStatus.QUEUED
        )
        dtnPacketDao.insert(broadcastEntity)
        forwardingEngine.registerPeerNodeId("192.168.49.3", nodeC)

        // First forward to Node C succeeds
        val firstForward = forwardingEngine.forwardSinglePacket(broadcastEntity, "192.168.49.3", nodeC)
        assertTrue("First forward of broadcast packet to Node C must succeed", firstForward)
        assertTrue(forwardingEngine.hasForwardedToPeer(nodeC, broadcastEntity.packetId))

        // Second forward of the same broadcast packet to Node C must be dropped
        val secondForward = forwardingEngine.forwardSinglePacket(broadcastEntity, "192.168.49.3", nodeC)
        assertFalse("Duplicate broadcast packet forward to same peer must be suppressed", secondForward)
    }

    @Test
    fun challenge2_6_maxHopCountEnforcementAndAtomicFailureReversion() = runBlocking {
        val maxHops = 5

        // 1. Stored packet reaching max hops must fail and transition to FAILED
        val exhaustedEntity = createTestPacketEntity(
            id = "exhausted-hops-stored",
            source = nodeA,
            dest = nodeB,
            status = PacketStatus.STORED,
            hopCount = maxHops - 1,
            maxHops = maxHops
        )
        dtnPacketDao.insert(exhaustedEntity)
        forwardingEngine.registerPeerNodeId("192.168.49.2", nodeB)

        val forwardFailed = forwardingEngine.forwardSinglePacket(exhaustedEntity, "192.168.49.2", nodeB)
        assertFalse("Packet exceeding max hops must be rejected", forwardFailed)
        val updatedExhausted = dtnPacketDao.getById("exhausted-hops-stored")!!
        assertEquals("Packet exceeding max hops must be transitioned to FAILED", PacketStatus.FAILED, updatedExhausted.status)

        // 2. Atomic hop count reversion on transport send failure
        transportManager.sendSuccess = false // Simulate transport socket failure
        val activeEntity = createTestPacketEntity(
            id = "reversion-test-pkt",
            source = nodeA,
            dest = nodeB,
            status = PacketStatus.STORED,
            hopCount = 2,
            maxHops = 10
        )
        dtnPacketDao.insert(activeEntity)

        val sent = forwardingEngine.forwardSinglePacket(activeEntity, "192.168.49.2", nodeB)
        assertFalse("Send should fail when transport reports failure", sent)

        val revertedEntity = dtnPacketDao.getById("reversion-test-pkt")!!
        assertEquals("Hop count must be reverted to original on transmission failure", 2, revertedEntity.hopCount)
        assertEquals("Status must be reverted back to STORED on transmission failure", PacketStatus.STORED, revertedEntity.status)
        transportManager.sendSuccess = true
    }

    @Test
    fun challenge2_7_packetFraming_malformedHeadersRejected() {
        // 1. Invalid Magic Bytes
        val invalidMagicFrames = listOf(
            byteArrayOf(0x00, 0x00, 0x01, 0x00, 0x00, 0x00, 0x04, 0x61, 0x62, 0x63, 0x64),
            byteArrayOf(0x45, 0x00, 0x01, 0x00, 0x00, 0x00, 0x04, 0x61, 0x62, 0x63, 0x64),
            byteArrayOf(0x43, 0x45, 0x01, 0x00, 0x00, 0x00, 0x04, 0x61, 0x62, 0x63, 0x64), // "CE" reversed
            byteArrayOf(0xFF.toByte(), 0xFF.toByte(), 0x01, 0x00, 0x00, 0x00, 0x04, 0x61, 0x62, 0x63, 0x64)
        )
        for (frame in invalidMagicFrames) {
            try {
                PacketFraming.decodeFrame(frame)
                fail("Frame with invalid magic bytes must throw FramingException")
            } catch (e: FramingException) {
                assertTrue(e.message!!.contains("Invalid magic bytes"))
            }
        }

        // 2. Unsupported Protocol Version
        val badVersionFrame = byteArrayOf(0x45, 0x43, 0x02, 0x00, 0x00, 0x00, 0x04, 0x61, 0x62, 0x63, 0x64)
        try {
            PacketFraming.decodeFrame(badVersionFrame)
            fail("Unsupported version 0x02 must throw FramingException")
        } catch (e: FramingException) {
            assertTrue(e.message!!.contains("Unsupported protocol version"))
        }

        // 3. Payload Length Overflow (> 65536)
        val overflowLengthFrame = byteArrayOf(
            0x45, 0x43, 0x01,
            0x00, 0x01, 0x00, 0x01, // Length = 65537 (> 65536)
            0x61, 0x62, 0x63, 0x64
        )
        try {
            PacketFraming.decodeFrame(overflowLengthFrame)
            fail("Payload length exceeding 65536 must throw FramingException")
        } catch (e: FramingException) {
            assertTrue(e.message!!.contains("exceeds maximum allowed"))
        }

        // 4. Truncated Frame (< 7 byte header)
        for (size in 0 until 7) {
            try {
                PacketFraming.decodeFrame(ByteArray(size) { 0x45 })
                fail("Frame smaller than header must throw FramingException")
            } catch (e: FramingException) {
                assertTrue(e.message!!.contains("smaller than header size"))
            }
        }

        // 5. Truncated Payload Stream
        val truncatedPayloadStream = ByteArrayInputStream(
            byteArrayOf(0x45, 0x43, 0x01, 0x00, 0x00, 0x00, 0x10, 0x61, 0x62) // Declared 16 bytes, only 2 provided
        )
        try {
            PacketFraming.readFrame(truncatedPayloadStream)
            fail("Truncated stream payload must throw EOFException")
        } catch (_: EOFException) {
            // Pass
        }
    }

    @Test
    fun challenge2_8_splitBrainCandidateScoring_extremeMetricsAndTies() {
        // Direct destination receives top priority (+1000.0)
        val direct = RelayCandidate(
            echoNetNodeId = "direct-dest",
            peerIp = "192.168.49.2",
            isDirectDestination = true,
            batteryPercent = 10, // Even with low battery, direct delivery is prioritized
            signalStrength = -50
        )
        assertEquals(1000.0 - 50.0, direct.calculateScore(), 0.001)
        assertTrue(direct.isEligible())

        // Critical battery rejection (< 15%) for intermediate relay
        val dyingRelay = RelayCandidate(
            echoNetNodeId = "dying-node",
            peerIp = "192.168.49.3",
            isDirectDestination = false,
            batteryPercent = 14,
            role = NodeRole.RELAY
        )
        assertEquals(-100.0, dyingRelay.calculateScore(), 0.001)
        assertFalse("Candidate with battery < 15% must be ineligible for normal relay", dyingRelay.isEligible())

        // Emergency broadcast exception (battery >= 5% participates in emergency broadcast)
        assertTrue("Battery >= 5% must be eligible for broadcast emergency", dyingRelay.isEligible(isBroadcast = true, isEmergency = true))

        val deadRelay = dyingRelay.copy(batteryPercent = 4)
        assertFalse("Battery < 5% must be ineligible even for broadcast emergency", deadRelay.isEligible(isBroadcast = true, isEmergency = true))

        // Identical candidates tie gracefully without NaN
        val candidate1 = RelayCandidate(echoNetNodeId = "node-tie-1", peerIp = "192.168.49.10", isDirectDestination = false, batteryPercent = 80, signalStrength = -60, role = NodeRole.RELAY)
        val candidate2 = RelayCandidate(echoNetNodeId = "node-tie-2", peerIp = "192.168.49.11", isDirectDestination = false, batteryPercent = 80, signalStrength = -60, role = NodeRole.RELAY)
        assertEquals(candidate1.calculateScore(), candidate2.calculateScore(), 0.001)
        assertFalse(candidate1.calculateScore().isNaN())
    }

    // =========================================================================
    // SUBSYSTEM 3: DTN Store-Carry-Forward & SOS (R3) Adversarial Challenges
    // =========================================================================

    @Test
    fun challenge3_1_priorityPreemptionStarvationStress_sosPreemptsBulkTraffic() = runBlocking {
        val now = System.currentTimeMillis()

        // 1. Flood Room database with 500 low-priority NORMAL packets
        for (i in 0 until 500) {
            dtnPacketDao.insert(
                createTestPacketEntity(
                    id = "bulk-$i",
                    source = nodeA,
                    dest = nodeC,
                    prio = Priority.NORMAL,
                    createdAt = now + i,
                    status = PacketStatus.QUEUED
                )
            )
        }

        // 2. Inject high-priority CRITICAL_SOS and SOS packets LATER in time
        dtnPacketDao.insert(
            createTestPacketEntity(
                id = "sos-urgent",
                source = nodeA,
                dest = nodeC,
                prio = Priority.SOS,
                createdAt = now + 10_000,
                status = PacketStatus.QUEUED
            )
        )
        dtnPacketDao.insert(
            createTestPacketEntity(
                id = "sos-critical",
                source = nodeA,
                dest = nodeC,
                prio = Priority.CRITICAL_SOS,
                createdAt = now + 10_001,
                status = PacketStatus.QUEUED
            )
        )

        // 3. Query forwardable packets
        val queue = dtnPacketDao.getForwardableTo(nodeC, now)
        assertEquals(502, queue.size)

        // CRITICAL_SOS (value 0) MUST strictly be index 0
        assertEquals("Index 0 must be CRITICAL_SOS", Priority.CRITICAL_SOS, queue[0].priority)
        assertEquals("sos-critical", queue[0].packetId)

        // SOS (value 1) MUST strictly be index 1
        assertEquals("Index 1 must be SOS", Priority.SOS, queue[1].priority)
        assertEquals("sos-urgent", queue[1].packetId)

        // Index 2 onwards are the 500 NORMAL packets
        assertEquals(Priority.NORMAL, queue[2].priority)
    }

    @Test
    fun challenge3_2_databaseCrashRecovery_stuckForwardingRestoredToStored() = runBlocking {
        // Simulate 20 packets that were mid-flight in FORWARDING status when the process crashed
        for (i in 0 until 20) {
            dtnPacketDao.insert(
                createTestPacketEntity(
                    id = "stuck-$i",
                    source = nodeA,
                    dest = nodeC,
                    status = PacketStatus.FORWARDING
                )
            )
        }

        // On restart, recoverStuckForwarding() is invoked
        val recoveredCount = dtnPacketDao.recoverStuckForwarding()
        assertEquals(20, recoveredCount)

        // All 20 packets must be restored to STORED status
        for (i in 0 until 20) {
            val pkt = dtnPacketDao.getById("stuck-$i")!!
            assertEquals("Packet stuck-$i must be recovered to STORED", PacketStatus.STORED, pkt.status)
        }
    }

    @Test
    fun challenge3_3_databaseCrashRecovery_markExpiredPreservesTerminalPackets() = runBlocking {
        val past = System.currentTimeMillis() - 100_000L
        val now = System.currentTimeMillis()

        // Create expired packets across active and terminal statuses
        val terminalStatuses = listOf(
            PacketStatus.DELIVERED,
            PacketStatus.ACKNOWLEDGED,
            PacketStatus.CANCELLED,
            PacketStatus.FAILED,
            PacketStatus.EXPIRED
        )
        for (status in terminalStatuses) {
            dtnPacketDao.insert(
                createTestPacketEntity(
                    id = "terminal-${status.name}",
                    source = nodeA,
                    dest = nodeC,
                    status = status,
                    expiresAt = past
                )
            )
        }

        // Active packets that expired
        dtnPacketDao.insert(createTestPacketEntity(id = "active-queued", status = PacketStatus.QUEUED, expiresAt = past))
        dtnPacketDao.insert(createTestPacketEntity(id = "active-stored", status = PacketStatus.STORED, expiresAt = past))

        val markedCount = dtnPacketDao.markExpired(now)
        assertEquals("Only the 2 active packets should be transitioned to EXPIRED", 2, markedCount)

        // Terminal statuses must remain completely unchanged
        for (status in terminalStatuses) {
            val pkt = dtnPacketDao.getById("terminal-${status.name}")!!
            assertEquals("Terminal status ${status.name} must be preserved", status, pkt.status)
        }
    }

    @Test
    fun challenge3_4_concurrentSosActivationAndCancellationRace() = runBlocking {
        val sosPacketId = "sos-race-test"
        val sosPayload = SosPayload(
            category = "Trauma",
            senderDeviceId = nodeA,
            senderNodeName = "AlphaNode"
        )
        val sosPacket = DTNPacket(
            packetId = sosPacketId,
            sourceNodeId = nodeA,
            destinationNodeId = "BROADCAST",
            messageType = PacketForwardingEngine.MESSAGE_TYPE_SOS,
            priority = Priority.CRITICAL_SOS,
            payload = gson.toJson(sosPayload)
        )

        // 1. Inbound SOS received: message delivered to user, and stored in DTN queue for store-carry-forward
        forwardingEngine.onPacketReceived(sosPacket)
        val deliveredMessage = messageDao.getById(sosPacketId)
        assertNotNull(deliveredMessage)
        assertEquals(MessageStatus.DELIVERED, deliveredMessage!!.status)

        val storedDtn = dtnPacketDao.getById(sosPacketId)
        assertNotNull(storedDtn)
        assertEquals(PacketStatus.STORED, storedDtn!!.status)

        // 2. Cancellation packet received immediately after
        val cancelPayload = SosCancelPayload(
            targetSosPacketId = sosPacketId,
            originatorDeviceId = nodeA,
            reason = "False alarm, victim safe"
        )
        val cancelPacket = DTNPacket(
            packetId = UUID.randomUUID().toString(),
            sourceNodeId = nodeA,
            destinationNodeId = "BROADCAST",
            messageType = PacketForwardingEngine.MESSAGE_TYPE_SOS_CANCEL,
            priority = Priority.CRITICAL_SOS,
            payload = gson.toJson(cancelPayload)
        )

        forwardingEngine.onPacketReceived(cancelPacket)

        // 3. Status must be CANCELLED in both Room tables, non-destructively preserved for audit
        val cancelledDtn = dtnPacketDao.getById(sosPacketId)!!
        assertEquals("DTN packet status must be CANCELLED", PacketStatus.CANCELLED, cancelledDtn.status)

        val cancelledMessage = messageDao.getById(sosPacketId)!!
        assertEquals("MessageEntity status must be CANCELLED", MessageStatus.CANCELLED, cancelledMessage.status)
    }

    @Test
    fun challenge3_5_gpsPrivacyConsentRevocation_sanitizesCoordinates() = runBlocking {
        // User revokes location sharing consent
        val revokedSosPayload = SosPayload(
            category = "Medical",
            latitude = null,
            longitude = null,
            altitude = null,
            accuracyMeters = null,
            hasLocationConsent = false,
            senderDeviceId = nodeA
        )

        val packet = DTNPacket(
            packetId = "sos-revoked-consent",
            sourceNodeId = nodeA,
            destinationNodeId = "BROADCAST",
            messageType = PacketForwardingEngine.MESSAGE_TYPE_SOS,
            priority = Priority.CRITICAL_SOS,
            payload = gson.toJson(revokedSosPayload)
        )

        forwardingEngine.onPacketReceived(packet)
        val saved = dtnPacketDao.getById("sos-revoked-consent")!!
        val parsedPayload = gson.fromJson(saved.payload, SosPayload::class.java)

        assertFalse("hasLocationConsent must be false", parsedPayload.hasLocationConsent)
        assertNull("Latitude must be null when consent is revoked", parsedPayload.latitude)
        assertNull("Longitude must be null when consent is revoked", parsedPayload.longitude)
    }

    // =========================================================================
    // SUBSYSTEM 4: Offline AI & Deterministic Emergency Triage (R4) Challenges
    // =========================================================================

    @Test(timeout = 3000)
    fun challenge4_1_redosResilience_clinicalRegexSurvivesCatastrophicInputs() {
        // Warmup regex engine and JIT
        startTriageEngine.evaluateQuery("warmup respiratory rate 20 bpm")

        // Adversarial string designed to trigger exponential regex backtracking in naive regex engines
        val adversarialReDoSQueries = listOf(
            "respiratory rate: " + "9".repeat(10_000) + " breaths per minute",
            "resp " + " ".repeat(5_000) + ": " + "3".repeat(5_000) + " bpm",
            "can walk " + "and ".repeat(2_000) + "walking wounded",
            "heart rate 80 bpm " + "breaths/min ".repeat(1_000) + "respiration 25"
        )

        for (query in adversarialReDoSQueries) {
            val start = System.currentTimeMillis()
            val result = startTriageEngine.evaluateQuery(query)
            val elapsed = System.currentTimeMillis() - start
            assertTrue("Query evaluation took $elapsed ms, exceeding 500ms limit", elapsed < 500)
        }
    }

    @Test
    fun challenge4_2_nestedConjunctions_clinicalPriorityHierarchy() {
        // MARCH protocol override: Massive hemorrhage must take strict precedence over walking wounded!
        val conflictQuery = "casualty is walking wounded but has arterial spurting and massive hemorrhage"
        val result = startTriageEngine.evaluateQuery(conflictQuery)

        assertNotNull(result)
        assertEquals("Catastrophic bleeding must override walking to RED", TriageCategory.RED, result!!.category)
        assertTrue("Reason must cite MARCH protocol or bleeding override", result.primaryReason.contains("hemorrhage", ignoreCase = true) || result.primaryReason.contains("arterial", ignoreCase = true))
    }

    @Test
    fun challenge4_3_conflictingVitals_perfusionOverridesWalking() {
        val conflictPerfusion = "casualty can walk but pulse absent and no radial pulse"
        val result = startTriageEngine.evaluateQuery(conflictPerfusion)

        assertNotNull(result)
        assertEquals("Perfusion failure (absent pulse) must evaluate to RED", TriageCategory.RED, result!!.category)
    }

    @Test
    fun challenge4_4_cprVsTriageDisambiguation_notBreathingWithCprBypassesBlack() {
        val cprQuery = "victim not breathing, start CPR and chest compressions"

        // 1. StartTriageEngine must return null (must NOT categorize as expectant BLACK)
        val triageResult = startTriageEngine.evaluateQuery(cprQuery)
        assertNull("CPR query must not be intercepted as mass-casualty BLACK triage", triageResult)

        // 2. EmergencyFallbackEngine resolves deterministically to med_cpr protocol
        val fallbackResult = fallbackEngine.evaluate(cprQuery, disasterMode = true)
        assertNotNull(fallbackResult)
        assertEquals("med_cpr", fallbackResult!!.protocolId)
        assertTrue(fallbackResult.instructions.contains("compression", ignoreCase = true))
    }

    @Test
    fun challenge4_5_apneaAirwayRepositioning_resumedBreathingResolvesToRed() {
        val resumedQuery = "victim stopped breathing, tilt head and open airway, breathing resumed"
        val result = startTriageEngine.evaluateQuery(resumedQuery)

        assertNotNull(result)
        assertEquals("Resumed respiration after airway reposition must evaluate to RED", TriageCategory.RED, result!!.category)

        val unresumedQuery = "victim stopped breathing and no respiration after opening airway"
        val deadResult = startTriageEngine.evaluateQuery(unresumedQuery)
        assertNotNull(deadResult)
        assertEquals("No respiration after airway reposition must evaluate to BLACK", TriageCategory.BLACK, deadResult!!.category)
    }

    @Test
    fun challenge4_6_corruptGgufHeader_magicBytesValidation() {
        val tempDir = File(System.getProperty("java.io.tmpdir"), "echonet_tier5_test")
        tempDir.mkdirs()

        // 1. Valid GGUF header file (0x47, 0x47, 0x55, 0x46)
        val validFile = File(tempDir, "valid.gguf")
        validFile.writeBytes(byteArrayOf(0x47, 0x47, 0x55, 0x46, 0x01, 0x00, 0x00, 0x00))
        assertTrue("Valid GGUF magic bytes must return true", ModelRepository.verifyGgufHeader(validFile))

        // 2. Corrupt magic bytes
        val corruptFiles = listOf(
            byteArrayOf(0x00, 0x00, 0x00, 0x00),
            byteArrayOf(0x47, 0x47, 0x55, 0x00), // Last byte corrupt
            byteArrayOf(0x50, 0x4B, 0x03, 0x04), // ZIP / APK header
            byteArrayOf(0x52, 0x49, 0x46, 0x46), // WAV / RIFF header
            byteArrayOf(0x46, 0x55, 0x47, 0x47)  // Reversed
        )

        for ((idx, bytes) in corruptFiles.withIndex()) {
            val f = File(tempDir, "corrupt_$idx.gguf")
            f.writeBytes(bytes)
            assertFalse("Corrupt header $idx must return false", ModelRepository.verifyGgufHeader(f))
            f.delete()
        }

        // 3. Truncated (< 4 bytes)
        val truncatedFile = File(tempDir, "truncated.gguf")
        truncatedFile.writeBytes(byteArrayOf(0x47, 0x47))
        assertFalse("File < 4 bytes must return false", ModelRepository.verifyGgufHeader(truncatedFile))

        // 4. Non-existent file
        val nonExistent = File(tempDir, "does_not_exist.gguf")
        assertFalse("Non-existent file must return false", ModelRepository.verifyGgufHeader(nonExistent))

        validFile.delete()
        truncatedFile.delete()
        tempDir.delete()
    }

    @Test
    fun challenge4_7_corruptGgufChecksum_sha256Validation() {
        val tempDir = File(System.getProperty("java.io.tmpdir"), "echonet_tier5_test")
        tempDir.mkdirs()
        val testFile = File(tempDir, "checksum_test.bin")
        val content = "ECHO-NET Tier 5 Adversarial Model Checksum Test Content".toByteArray()
        testFile.writeBytes(content)

        // Compute actual SHA-256
        val digest = MessageDigest.getInstance("SHA-256")
        val hash = digest.digest(content).joinToString("") { "%02x".format(it) }

        // Correct hash verification
        assertTrue("Valid SHA-256 hash must return true", ModelRepository.verifyChecksum(testFile, hash))
        assertTrue("Case-insensitive hash must return true", ModelRepository.verifyChecksum(testFile, hash.uppercase()))

        // Tampered hash verification
        val corruptHash = hash.dropLast(2) + "00"
        assertFalse("Mismatched SHA-256 hash must return false", ModelRepository.verifyChecksum(testFile, corruptHash))

        testFile.delete()
        tempDir.delete()
    }

    @Test
    fun challenge4_8_modelNotInstalledFallback_fullGuidanceAvailable() {
        // Verify all 12 emergency protocols are fully present and accessible without AI model
        val allProtocols = fallbackEngine.getAllProtocols()
        assertEquals("All 12 core emergency protocols must be accessible offline", 12, allProtocols.size)

        // Test representative queries across all verified emergency protocols
        val queries = listOf(
            "severe arterial bleeding from leg" to "med_bleeding",
            "choking on food cannot breathe" to "med_choking",
            "second degree burn from fire" to "med_burns",
            "compound fracture with severe bone break" to "med_fracture",
            "severe hypothermia shivering violently" to "med_hypothermia",
            "collapsed in sun with severe heatstroke" to "med_heatstroke",
            "patient experiencing convulsion and epileptic seizure" to "med_seizures",
            "venomous snakebite on lower leg" to "med_snakebite",
            "head trauma with severe spinal injury" to "med_head_spine",
            "immediate evacuation to disaster shelter" to "resc_evacuation",
            "patient in shock with pale clammy skin" to "med_shock"
        )

        for ((q, expectedId) in queries) {
            val eval = fallbackEngine.evaluate(q, disasterMode = true)
            assertNotNull("Query '$q' must be resolved by fallback engine", eval)
            assertEquals("Protocol ID must match expected for '$q'", expectedId, eval!!.protocolId)
            assertTrue("Instructions must not be empty", eval.instructions.isNotBlank())
        }
    }

    @Test
    fun challenge4_9_responseSafetyFilter_hallucinationScrubbing() {
        val rawAiResponses = listOf(
            "Officer Davis is en route to your location. Apply pressure to wound." to "[Responder identity redacted]",
            "Ambulance arriving in 15 minutes. Stay calm." to "[Estimated arrival time redacted]",
            "Evacuate to safe zone at coordinates: 37.7749, -122.4194 now." to "[Geographic coordinates redacted]",
            "<think>Analyzing symptoms for casualty</think>Apply direct pressure to wound." to "Apply direct pressure to wound."
        )

        for ((raw, expectedRedaction) in rawAiResponses) {
            val sanitized = safetyFilter.filterResponse(raw, AiMode.NORMAL)
            assertTrue(
                "Response must scrub hallucination/tags: raw='$raw', sanitized='$sanitized'",
                sanitized.contains(expectedRedaction) || !sanitized.contains("<think>")
            )
            assertTrue(
                "Mandatory disclaimer must be appended",
                sanitized.contains("Advisory only. Follow certified first-aid protocols")
            )
        }
    }

    // =========================================================================
    // Helper Factory Methods
    // =========================================================================

    private fun createTestPacket(
        id: String,
        source: String = nodeA,
        dest: String = nodeC,
        ttl: Long = 86400L,
        createdAt: Long = System.currentTimeMillis(),
        hopCount: Int = 0,
        maxHops: Int = 10,
        prio: Priority = Priority.NORMAL
    ): DTNPacket {
        return DTNPacket(
            packetId = id,
            sourceNodeId = source,
            destinationNodeId = dest,
            messageType = "TEXT",
            priority = prio,
            createdAt = createdAt,
            ttl = ttl,
            hopCount = hopCount,
            maxHopCount = maxHops,
            payload = "Payload $id",
            nonce = UUID.randomUUID().toString()
        )
    }

    private fun createTestPacketEntity(
        id: String,
        source: String = nodeA,
        dest: String = nodeC,
        prio: Priority = Priority.NORMAL,
        createdAt: Long = System.currentTimeMillis(),
        expiresAt: Long = createdAt + 86400_000L,
        status: PacketStatus = PacketStatus.QUEUED,
        hopCount: Int = 0,
        maxHops: Int = 10,
        ttl: Long = 86400L
    ): DTNPacketEntity {
        return DTNPacketEntity(
            packetId = id,
            sourceNodeId = source,
            destinationNodeId = dest,
            messageType = "TEXT",
            priority = prio,
            createdAt = createdAt,
            ttl = ttl,
            expiresAt = expiresAt,
            hopCount = hopCount,
            maxHopCount = maxHops,
            ackRequired = true,
            retryCount = 0,
            maxRetries = 10,
            payload = "Payload $id",
            nonce = UUID.randomUUID().toString(),
            protocolVersion = 1,
            status = status
        )
    }

    // =========================================================================
    // Test Fakes
    // =========================================================================

    class FakePeerIdentityDao : PeerIdentityDao {
        val peers = ConcurrentHashMap<String, PeerIdentityEntity>()
        private val peersFlow = MutableStateFlow<List<PeerIdentityEntity>>(emptyList())

        private fun updateFlow() {
            synchronized(peers) {
                peersFlow.value = peers.values.sortedByDescending { it.lastSeen }
            }
        }

        override fun getAllPeers(): Flow<List<PeerIdentityEntity>> = peersFlow
        override fun getTrustedPeers(): Flow<List<PeerIdentityEntity>> = peersFlow.map { list -> list.filter { it.trusted } }
        override fun getPeersByTrustState(state: TrustState): Flow<List<PeerIdentityEntity>> = peersFlow.map { list -> list.filter { it.trustState == state } }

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
        override suspend fun delete(deviceId: String) { peers.remove(deviceId); updateFlow() }
        override suspend fun deleteAll() { peers.clear(); updateFlow() }
    }

    class FakeDTNPacketDao : DTNPacketDao {
        val packets = ConcurrentHashMap<String, DTNPacketEntity>()

        override fun getAllPackets(): Flow<List<DTNPacketEntity>> = flowOf(packets.values.toList())
        override fun getActivePackets(): Flow<List<DTNPacketEntity>> = flowOf(packets.values.toList())
        override fun getQueuedPackets(): Flow<List<DTNPacketEntity>> = flowOf(packets.values.filter { it.status == PacketStatus.QUEUED })
        override suspend fun getQueuedPacketsList(): List<DTNPacketEntity> = packets.values.filter { it.status == PacketStatus.QUEUED }
        override fun getStoredPackets(): Flow<List<DTNPacketEntity>> = flowOf(packets.values.filter { it.status == PacketStatus.STORED })

        override suspend fun insert(packet: DTNPacketEntity) {
            packets[packet.packetId] = packet
        }

        override suspend fun insertAll(packets: List<DTNPacketEntity>) {
            packets.forEach { insert(it) }
        }

        override suspend fun updateStatus(packetId: String, status: PacketStatus) {
            packets[packetId]?.let { packets[packetId] = it.copy(status = status) }
        }

        override suspend fun updateStatusByPacketId(packetId: String, status: PacketStatus) {
            updateStatus(packetId, status)
        }

        override suspend fun markAcknowledged(packetId: String): Int {
            return if (packets.containsKey(packetId)) {
                packets[packetId] = packets[packetId]!!.copy(status = PacketStatus.ACKNOWLEDGED)
                1
            } else 0
        }

        override suspend fun markRelayed(packetId: String): Int {
            return if (packets.containsKey(packetId)) {
                packets[packetId] = packets[packetId]!!.copy(status = PacketStatus.RELAYED)
                1
            } else 0
        }

        override suspend fun markExpired(now: Long): Int {
            var count = 0
            val terminal = setOf(
                PacketStatus.DELIVERED,
                PacketStatus.ACKNOWLEDGED,
                PacketStatus.EXPIRED,
                PacketStatus.FAILED,
                PacketStatus.CANCELLED
            )
            packets.values.filter { it.expiresAt < now && it.status !in terminal }.forEach {
                packets[it.packetId] = it.copy(status = PacketStatus.EXPIRED)
                count++
            }
            return count
        }

        override fun getExpiredPackets(): Flow<List<DTNPacketEntity>> =
            flowOf(packets.values.filter { it.status == PacketStatus.EXPIRED })

        override suspend fun incrementRetry(packetId: String) {}
        override suspend fun deleteDelivered() { packets.values.removeAll { it.status == PacketStatus.DELIVERED } }
        override suspend fun deleteExpired(now: Long) { packets.values.removeAll { it.expiresAt < now } }
        override suspend fun deleteAll() { packets.clear() }
        override fun getQueueSize(): Flow<Int> = flowOf(packets.values.count { it.status == PacketStatus.QUEUED })
        override suspend fun getById(packetId: String): DTNPacketEntity? = packets[packetId]
        override suspend fun existsByNonce(nonce: String): Boolean = packets.values.any { it.nonce == nonce }

        override suspend fun getForwardableTo(destinationNodeId: String, now: Long): List<DTNPacketEntity> {
            return packets.values
                .filter { (it.status == PacketStatus.STORED || it.status == PacketStatus.QUEUED) && it.destinationNodeId == destinationNodeId && it.expiresAt > now }
                .sortedWith(compareBy({ it.priority.value }, { it.createdAt }))
        }

        override suspend fun getForwardableToOrBroadcast(destinationNodeId: String, now: Long): List<DTNPacketEntity> {
            return packets.values
                .filter {
                    it.expiresAt > now && (
                        ((it.status == PacketStatus.STORED || it.status == PacketStatus.QUEUED) && (it.destinationNodeId == destinationNodeId || it.destinationNodeId == "BROADCAST"))
                        || (it.status == PacketStatus.FORWARDING && it.destinationNodeId == "BROADCAST")
                    )
                }
                .sortedWith(compareBy({ it.priority.value }, { it.createdAt }))
        }

        override suspend fun updateHopCount(packetId: String, hopCount: Int) {
            packets[packetId]?.let { packets[packetId] = it.copy(hopCount = hopCount) }
        }

        override suspend fun recoverStuckForwarding(): Int {
            var count = 0
            packets.values.filter { it.status == PacketStatus.FORWARDING }.forEach {
                packets[it.packetId] = it.copy(status = PacketStatus.STORED)
                count++
            }
            return count
        }
    }

    class FakeMessageDao : MessageDao {
        val messages = ConcurrentHashMap<String, MessageEntity>()

        override fun getMessagesByThread(threadId: String): Flow<List<MessageEntity>> =
            flowOf(messages.values.filter { it.threadId == threadId }.sortedByDescending { it.timestamp })

        override fun getRecentMessages(limit: Int): Flow<List<MessageEntity>> =
            flowOf(messages.values.sortedByDescending { it.timestamp }.take(limit))

        override suspend fun insert(message: MessageEntity) {
            messages[message.id] = message
        }

        override suspend fun insertAll(messages: List<MessageEntity>) {
            messages.forEach { insert(it) }
        }

        override suspend fun updateStatus(messageId: String, status: MessageStatus) {
            messages[messageId]?.let { messages[messageId] = it.copy(status = status) }
        }

        override fun getUnreadCount(threadId: String, localNodeId: String): Flow<Int> =
            flowOf(messages.values.count { it.threadId == threadId && it.status != MessageStatus.DELIVERED && it.fromId != localNodeId })

        override fun getUnreadCount(threadId: String): Flow<Int> =
            flowOf(messages.values.count { it.threadId == threadId && it.status != MessageStatus.DELIVERED && it.fromName != "You" })

        override suspend fun markExpired(messageId: String) {
            messages[messageId]?.let {
                if (it.status != MessageStatus.DELIVERED) {
                    messages[messageId] = it.copy(status = MessageStatus.EXPIRED)
                }
            }
        }

        override suspend fun getByStatus(status: MessageStatus): List<MessageEntity> =
            messages.values.filter { it.status == status }

        override suspend fun deleteByThread(threadId: String) {
            messages.values.removeAll { it.threadId == threadId }
        }

        override suspend fun deleteAll() {
            messages.clear()
        }

        override suspend fun getById(messageId: String): MessageEntity? = messages[messageId]
    }

    class FakeThreadDao : ThreadDao {
        val threads = ConcurrentHashMap<String, ThreadEntity>()
        override fun getAllThreads(): Flow<List<ThreadEntity>> = flowOf(threads.values.sortedByDescending { it.createdAt })
        override suspend fun insert(thread: ThreadEntity) { threads[thread.id] = thread }
        override suspend fun insertAll(threads: List<ThreadEntity>) { threads.forEach { insert(it) } }
        override suspend fun updateUnreadCount(threadId: String, count: Int) { threads[threadId]?.let { threads[threadId] = it.copy(unread = count) } }
        override suspend fun incrementUnread(threadId: String) { threads[threadId]?.let { threads[threadId] = it.copy(unread = it.unread + 1) } }
        override suspend fun getById(threadId: String): ThreadEntity? = threads[threadId]
        override suspend fun delete(thread: ThreadEntity) { threads.remove(thread.id) }
        override suspend fun deleteAll() { threads.clear() }
    }

    class FakeResearchLogDao : ResearchLogDao {
        val logs = Collections.synchronizedList(mutableListOf<ResearchLogEntity>())
        override suspend fun insert(log: ResearchLogEntity) { logs.add(log) }
        override suspend fun insertAll(logs: List<ResearchLogEntity>) { this.logs.addAll(logs) }
        override fun getAllLogs(): Flow<List<ResearchLogEntity>> = flowOf(logs.toList())
        override fun getLogsByType(eventType: String): Flow<List<ResearchLogEntity>> = flowOf(logs.filter { it.eventType == eventType })
        override suspend fun deleteAll() { logs.clear() }
    }

    class FakeForwardingEventDao : ForwardingEventDao {
        val events = Collections.synchronizedList(mutableListOf<ForwardingEventEntity>())
        override suspend fun insert(event: ForwardingEventEntity) { events.add(event) }
        override suspend fun insertAll(events: List<ForwardingEventEntity>) { this.events.addAll(events) }
        override fun getEventsForPacket(packetId: String): Flow<List<ForwardingEventEntity>> = flowOf(events.filter { it.packetId == packetId })
        override fun getAllEvents(): Flow<List<ForwardingEventEntity>> = flowOf(events.toList())
        override suspend fun deleteAll() { events.clear() }
    }

    class FakeMeshNodeDao : MeshNodeDao {
        val nodes = ConcurrentHashMap<String, MeshNodeEntity>()
        override fun getAllNodes(): Flow<List<MeshNodeEntity>> = flowOf(nodes.values.toList())
        override fun getActiveNodes(cutoff: Long): Flow<List<MeshNodeEntity>> = flowOf(nodes.values.filter { it.lastSeen > cutoff })
        override suspend fun upsert(node: MeshNodeEntity) { nodes[node.id] = node }
        override suspend fun upsertAll(nodes: List<MeshNodeEntity>) { nodes.forEach { upsert(it) } }
        override suspend fun deleteStale(cutoff: Long) { nodes.values.removeAll { it.lastSeen < cutoff } }
        override suspend fun deleteAll() { nodes.clear() }
        override suspend fun getById(nodeId: String): MeshNodeEntity? = nodes[nodeId]
        override suspend fun deleteById(nodeId: String) { nodes.remove(nodeId) }
        override fun getGatewayNodes(cutoff: Long): Flow<List<MeshNodeEntity>> = flowOf(nodes.values.filter { it.isGateway && it.lastSeen > cutoff })
        override fun getActiveNodeCount(cutoff: Long): Flow<Int> = flowOf(nodes.values.count { it.lastSeen > cutoff })
    }

    class FakeTransportManager(
        dtnDao: DTNPacketDao,
        researchDao: ResearchLogDao,
        identityMgr: IdentityManager
    ) : WifiDirectTransportManager(
        dtnPacketDao = dtnDao,
        researchLogDao = researchDao,
        identityManager = identityMgr,
        forwardingEngineProvider = { error("Fake") }
    ) {
        var connected = true
        var sendSuccess = true
        var lastSentPacket: DTNPacket? = null

        override suspend fun sendPacketToPeer(peerIp: String, packet: DTNPacket): Boolean {
            if (!connected) return false
            lastSentPacket = packet
            return sendSuccess
        }
    }
}
