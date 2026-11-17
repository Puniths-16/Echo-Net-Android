package com.echonet.app

import android.content.Context
import android.net.wifi.p2p.WifiP2pDevice
import com.echonet.app.data.local.datastore.PreferencesManager
import com.echonet.app.data.local.db.dao.DTNPacketDao
import com.echonet.app.data.local.db.dao.MeshNodeDao
import com.echonet.app.data.local.db.dao.PeerIdentityDao
import com.echonet.app.data.local.db.dao.ResearchLogDao
import com.echonet.app.data.local.db.entity.MeshNodeEntity
import com.echonet.app.data.local.db.entity.PeerIdentityEntity
import com.echonet.app.data.local.identity.IdentityManager
import com.echonet.app.data.local.identity.PeerTrustManager
import com.echonet.app.data.local.mesh.PacketForwardingEngine
import com.echonet.app.data.local.mesh.WifiDirectDiscoveryManager
import com.echonet.app.data.local.mesh.WifiDirectTransportManager
import com.echonet.app.data.local.sensors.BatteryMonitor
import com.echonet.app.data.local.sensors.ConnectivityMonitor
import com.echonet.app.data.model.NetworkMode
import com.echonet.app.data.model.NodeRole
import com.echonet.app.data.model.NodeState
import com.echonet.app.data.model.TransportState
import com.echonet.app.data.model.TrustState
import com.echonet.app.data.repository.NetworkRepository
import io.mockk.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.ExperimentalCoroutinesApi
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.random.Random

/**
 * Empirical Adversarial Challenger Test Suite for Milestone M1.
 * 
 * Stresses and challenges:
 * 1. Zero-Trust Peer Lifecycle: Newly discovered peers NEVER have trusted = true under any sequence.
 * 2. MAC Decoupling: Wi-Fi P2P MAC rotation preserves stable echoNetNodeId without fragmentation.
 * 3. Mode Control Sovereignty: Rapid network connectivity oscillation NEVER silently changes mode.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class M1EmpiricalChallengerTest {

    // -------------------------------------------------------------------------
    // Fakes for Zero-Trust and MAC Decoupling
    // -------------------------------------------------------------------------

    private class ThreadSafePeerIdentityDao : PeerIdentityDao {
        val peers = ConcurrentHashMap<String, PeerIdentityEntity>()
        private val peersFlow = MutableStateFlow<List<PeerIdentityEntity>>(emptyList())

        @Synchronized
        private fun notifyChange() {
            peersFlow.value = peers.values.toList()
        }

        override fun getAllPeers(): Flow<List<PeerIdentityEntity>> = peersFlow
        override fun getTrustedPeers(): Flow<List<PeerIdentityEntity>> =
            peersFlow.map { list -> list.filter { it.trusted } }
        override fun getPeersByTrustState(state: TrustState): Flow<List<PeerIdentityEntity>> =
            peersFlow.map { list -> list.filter { it.trustState == state } }
        override suspend fun upsert(peer: PeerIdentityEntity) {
            synchronized(this) {
                peers[peer.deviceId] = peer
                peersFlow.value = peers.values.toList()
            }
        }
        override suspend fun updateSessionKey(deviceId: String, sessionKey: ByteArray) {
            synchronized(this) {
                peers[deviceId]?.let {
                    peers[deviceId] = it.copy(sessionKey = sessionKey, keyExchangeComplete = true)
                    peersFlow.value = peers.values.toList()
                }
            }
        }
        override suspend fun updateLastSeen(deviceId: String, timestamp: Long) {
            synchronized(this) {
                peers[deviceId]?.let {
                    peers[deviceId] = it.copy(lastSeen = timestamp)
                    peersFlow.value = peers.values.toList()
                }
            }
        }
        override suspend fun updateTrust(deviceId: String, trusted: Boolean) {
            synchronized(this) {
                peers[deviceId]?.let {
                    peers[deviceId] = it.copy(trusted = trusted)
                    peersFlow.value = peers.values.toList()
                }
            }
        }
        override suspend fun updateTrustState(deviceId: String, trustState: TrustState, trusted: Boolean) {
            synchronized(this) {
                peers[deviceId]?.let {
                    peers[deviceId] = it.copy(trustState = trustState, trusted = trusted)
                    peersFlow.value = peers.values.toList()
                }
            }
        }
        override suspend fun getById(deviceId: String): PeerIdentityEntity? = peers[deviceId]
        override suspend fun delete(deviceId: String) {
            synchronized(this) {
                peers.remove(deviceId)
                peersFlow.value = peers.values.toList()
            }
        }
        override suspend fun deleteAll() {
            synchronized(this) {
                peers.clear()
                peersFlow.value = peers.values.toList()
            }
        }
    }

    private class ThreadSafeMeshNodeDao : MeshNodeDao {
        val nodes = ConcurrentHashMap<String, MeshNodeEntity>()
        private val nodesFlow = MutableStateFlow<List<MeshNodeEntity>>(emptyList())

        private fun notifyChange() {
            nodesFlow.value = nodes.values.toList()
        }

        override fun getAllNodes(): Flow<List<MeshNodeEntity>> = nodesFlow
        override fun getActiveNodes(cutoff: Long): Flow<List<MeshNodeEntity>> =
            nodesFlow.map { list -> list.filter { it.lastSeen > cutoff } }
        override suspend fun upsert(node: MeshNodeEntity) {
            nodes[node.id] = node
            notifyChange()
        }
        override suspend fun upsertAll(nodesToUpsert: List<MeshNodeEntity>) {
            nodesToUpsert.forEach { nodes[it.id] = it }
            notifyChange()
        }
        override suspend fun deleteStale(cutoff: Long) {
            nodes.entries.removeIf { it.value.lastSeen < cutoff }
            notifyChange()
        }
        override suspend fun deleteAll() {
            nodes.clear()
            notifyChange()
        }
        override suspend fun getById(nodeId: String): MeshNodeEntity? = nodes[nodeId]
        override suspend fun deleteById(nodeId: String) {
            nodes.remove(nodeId)
            notifyChange()
        }
        override fun getGatewayNodes(cutoff: Long): Flow<List<MeshNodeEntity>> =
            nodesFlow.map { list -> list.filter { it.isGateway && it.lastSeen > cutoff } }
        override fun getActiveNodeCount(cutoff: Long): Flow<Int> =
            nodesFlow.map { list -> list.count { it.lastSeen > cutoff } }
    }

    private fun createMockP2pDevice(address: String, name: String, status: Int = WifiP2pDevice.AVAILABLE): WifiP2pDevice {
        val device = mockk<WifiP2pDevice>(relaxed = true)
        device.deviceAddress = address
        device.deviceName = name
        device.status = status
        return device
    }

    // -------------------------------------------------------------------------
    // SetUp / TearDown
    // -------------------------------------------------------------------------

    private val testDispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    // =========================================================================
    // 1. EMPIRICAL CHALLENGE: ZERO-TRUST PEER LIFECYCLE
    // =========================================================================

    @Test
    fun challengeZeroTrust_freshDiscoveredPeerIsNeverTrusted() = runTest {
        val fakeDao = ThreadSafePeerIdentityDao()
        val localIdentity = IdentityManager().apply { initializeIdentity("Local-Challenger") }
        val peerTrustManager = PeerTrustManager(fakeDao, localIdentity)

        val freshPeerIdentity = IdentityManager().apply { initializeIdentity("Fresh-Peer") }.getIdentitySync()!!

        val recorded = peerTrustManager.recordDiscoveredPeer(
            deviceId = freshPeerIdentity.deviceId,
            nodeName = freshPeerIdentity.nodeName,
            publicKey = freshPeerIdentity.publicKey
        )

        // Invariant: Zero-Trust. Discovery NEVER implies trust.
        assertFalse("Newly discovered peer MUST have trusted = false", recorded.trusted)
        assertEquals(TrustState.UNVERIFIED, recorded.trustState)
        assertNull("Session key MUST be null until pairwise establishment", recorded.sessionKey)
        assertFalse(recorded.keyExchangeComplete)

        // Verify database persistence
        val inDb = fakeDao.getById(freshPeerIdentity.deviceId)
        assertNotNull(inDb)
        assertFalse("Persisted peer must have trusted = false", inDb!!.trusted)
        assertEquals(TrustState.UNVERIFIED, inDb.trustState)

        // Verify trusted peers flow does NOT contain this peer
        val trustedList = fakeDao.getTrustedPeers().first()
        assertTrue("Trusted peers flow must be empty", trustedList.isEmpty())
    }

    @Test
    fun challengeZeroTrust_discoveryFloodingNeverAutoPromotesTrust() = runTest {
        val fakeDao = ThreadSafePeerIdentityDao()
        val localIdentity = IdentityManager().apply { initializeIdentity("Local-Challenger") }
        val peerTrustManager = PeerTrustManager(fakeDao, localIdentity)

        val peerIdentity = IdentityManager().apply { initializeIdentity("Flooding-Peer") }.getIdentitySync()!!

        // Flood 100 discovery calls in rapid succession
        repeat(100) { iteration ->
            val recorded = peerTrustManager.recordDiscoveredPeer(
                deviceId = peerIdentity.deviceId,
                nodeName = "Flooding-Peer-Seq-$iteration",
                publicKey = peerIdentity.publicKey
            )

            assertFalse("Iteration $iteration: trusted MUST remain false under discovery flooding", recorded.trusted)
            assertEquals("Iteration $iteration: trustState MUST remain UNVERIFIED", TrustState.UNVERIFIED, recorded.trustState)
        }

        // Final DAO state verification
        val finalPeer = fakeDao.getById(peerIdentity.deviceId)!!
        assertFalse("Final state after 100 discovery packets must have trusted = false", finalPeer.trusted)
        assertEquals(TrustState.UNVERIFIED, finalPeer.trustState)
    }

    @Test
    fun challengeZeroTrust_keySubstitutionImmediatelyRevokesTrustAndForcesVerificationNeeded() = runTest {
        val fakeDao = ThreadSafePeerIdentityDao()
        val localIdentity = IdentityManager().apply { initializeIdentity("Local-Challenger") }
        val peerTrustManager = PeerTrustManager(fakeDao, localIdentity)

        val legitimatePeer = IdentityManager().apply { initializeIdentity("Legit-Peer") }.getIdentitySync()!!

        // 1. Initial discovery
        val initial = peerTrustManager.recordDiscoveredPeer(
            deviceId = legitimatePeer.deviceId,
            nodeName = legitimatePeer.nodeName,
            publicKey = legitimatePeer.publicKey
        )
        assertFalse(initial.trusted)

        // 2. Legitimate out-of-band verification
        val verified = peerTrustManager.verifyPeer(legitimatePeer.deviceId, legitimatePeer.formattedFingerprint)
        assertTrue("Legitimate verification must succeed", verified)

        // 3. Session key establishment
        val sessionKey = peerTrustManager.establishSessionKey(legitimatePeer.deviceId)
        assertNotNull(sessionKey)

        val verifiedPeerInDb = fakeDao.getById(legitimatePeer.deviceId)!!
        assertTrue(verifiedPeerInDb.trusted)
        assertEquals(TrustState.VERIFIED, verifiedPeerInDb.trustState)
        assertTrue(verifiedPeerInDb.keyExchangeComplete)
        assertNotNull(verifiedPeerInDb.sessionKey)

        // 4. ATTACK: Impersonator transmits packet with SAME deviceId but DIFFERENT public key
        val attackerIdentity = IdentityManager().apply { initializeIdentity("Rogue-Attacker") }.getIdentitySync()!!
        assertFalse(legitimatePeer.publicKey.contentEquals(attackerIdentity.publicKey))

        val attackedPeer = peerTrustManager.recordDiscoveredPeer(
            deviceId = legitimatePeer.deviceId, // Impersonating legitimate deviceId
            nodeName = "Legit-Peer-Spoofed",
            publicKey = attackerIdentity.publicKey // Mutated/attacker key!
        )

        // INVARIANT CHECK: Zero-Trust Key Substitution Protection
        assertFalse("TRUST MUST BE IMMEDIATELY REVOKED upon key substitution", attackedPeer.trusted)
        assertEquals(
            "State MUST drop to VERIFICATION_NEEDED on key substitution",
            TrustState.VERIFICATION_NEEDED,
            attackedPeer.trustState
        )
        assertNull("Session key MUST be wiped out immediately", attackedPeer.sessionKey)
        assertFalse("Key exchange MUST be marked incomplete", attackedPeer.keyExchangeComplete)

        // Verify DB integrity
        val attackedInDb = fakeDao.getById(legitimatePeer.deviceId)!!
        assertFalse(attackedInDb.trusted)
        assertEquals(TrustState.VERIFICATION_NEEDED, attackedInDb.trustState)
        assertNull(attackedInDb.sessionKey)

        // 5. Subsequent discovery calls with attacker key must NEVER regain trust
        repeat(10) {
            val repeatRecorded = peerTrustManager.recordDiscoveredPeer(
                deviceId = legitimatePeer.deviceId,
                nodeName = "Legit-Peer-Still-Spoofed",
                publicKey = attackerIdentity.publicKey
            )
            assertFalse("Subsequent calls must remain untrusted", repeatRecorded.trusted)
            assertEquals(TrustState.VERIFICATION_NEEDED, repeatRecorded.trustState)
        }
    }

    @Test
    fun challengeZeroTrust_fuzzingAndAnomalousInputsAlwaysDefaultToUntrusted() = runTest {
        val fakeDao = ThreadSafePeerIdentityDao()
        val localIdentity = IdentityManager().apply { initializeIdentity("Local-Challenger") }
        val peerTrustManager = PeerTrustManager(fakeDao, localIdentity)

        val random = Random(42)

        // Generate 50 anomalous/fuzzed peer discovery payloads
        for (i in 0 until 50) {
            val deviceId = UUID.randomUUID().toString()
            val randomKey = ByteArray(if (i % 2 == 0) 65 else 32).also { random.nextBytes(it) }
            val anomalousNodeName = when (i % 5) {
                0 -> "" // Empty
                1 -> "   " // Whitespace
                2 -> "A".repeat(256) // Oversized
                3 -> "🚨🔥🆘<script>alert(1)</script>" // Unicode / Injection
                else -> "ValidName-$i"
            }

            val recorded = peerTrustManager.recordDiscoveredPeer(
                deviceId = deviceId,
                nodeName = anomalousNodeName,
                publicKey = randomKey
            )

            assertFalse("Peer $i ($anomalousNodeName) must NOT be trusted", recorded.trusted)
            assertEquals("Peer $i must be UNVERIFIED", TrustState.UNVERIFIED, recorded.trustState)
        }

        // Assert that zero peers in the DAO have trusted = true
        val allPeers = fakeDao.getAllPeers().first()
        assertEquals(50, allPeers.size)
        val trustedPeers = fakeDao.getTrustedPeers().first()
        assertEquals("Zero fuzzed peers may be trusted", 0, trustedPeers.size)
    }

    @Test
    fun challengeZeroTrust_bruteForceFingerprintGuessingRejects1000Attempts() = runTest {
        val fakeDao = ThreadSafePeerIdentityDao()
        val localIdentity = IdentityManager().apply { initializeIdentity("Local-Challenger") }
        val peerTrustManager = PeerTrustManager(fakeDao, localIdentity)

        val peerIdentity = IdentityManager().apply { initializeIdentity("Victim-Peer") }.getIdentitySync()!!

        peerTrustManager.recordDiscoveredPeer(
            deviceId = peerIdentity.deviceId,
            nodeName = peerIdentity.nodeName,
            publicKey = peerIdentity.publicKey
        )

        val legitimateFingerprint = peerIdentity.formattedFingerprint

        // Attempt 1,000 random 8-hex brute-force guesses
        val random = Random(1337)
        val hexChars = "0123456789ABCDEF"
        var acceptedGuesses = 0

        repeat(1000) {
            val randomGuess = buildString {
                repeat(4) { append(hexChars[random.nextInt(16)]) }
                append('-')
                repeat(4) { append(hexChars[random.nextInt(16)]) }
            }

            if (randomGuess == legitimateFingerprint) {
                // Extremely rare collision, skip to avoid false positive in challenge
                return@repeat
            }

            val result = peerTrustManager.verifyPeer(peerIdentity.deviceId, randomGuess)
            if (result) {
                acceptedGuesses++
            }
        }

        assertEquals("Zero brute-force fingerprint guesses should be accepted", 0, acceptedGuesses)

        val victim = fakeDao.getById(peerIdentity.deviceId)!!
        assertFalse("Victim must remain untrusted after failed brute-force attacks", victim.trusted)
        assertEquals(TrustState.UNVERIFIED, victim.trustState)
    }

    @Test
    fun challengeZeroTrust_concurrentMultiThreadedDiscoverySafety() = runTest {
        val fakeDao = ThreadSafePeerIdentityDao()
        val localIdentity = IdentityManager().apply { initializeIdentity("Local-Challenger") }
        val peerTrustManager = PeerTrustManager(fakeDao, localIdentity)

        val coroutineCount = 20
        val operationsPerCoroutine = 10

        // Launch 20 concurrent workers discovering peers simultaneously
        withContext(Dispatchers.IO) {
            val jobs = (0 until coroutineCount).map { workerId ->
                async {
                    val peerKey = ByteArray(65) { workerId.toByte() }
                    for (op in 0 until operationsPerCoroutine) {
                        peerTrustManager.recordDiscoveredPeer(
                            deviceId = "device-worker-$workerId",
                            nodeName = "Worker-$workerId-Op-$op",
                            publicKey = peerKey
                        )
                    }
                }
            }
            jobs.awaitAll()
        }

        val allPeers = fakeDao.peers.values.toList()
        assertEquals(coroutineCount, allPeers.size)

        // Verify across all concurrent operations, NOT A SINGLE PEER gained trusted = true
        allPeers.forEach { peer ->
            assertFalse("Peer ${peer.deviceId} must be untrusted", peer.trusted)
            assertEquals(TrustState.UNVERIFIED, peer.trustState)
        }
    }

    // =========================================================================
    // 2. EMPIRICAL CHALLENGE: MAC DECOUPLING
    // =========================================================================

    @Test
    fun challengeMacDecoupling_knownNodeIdPreservedAcrossHardwareMacRotation() = runTest {
        val meshNodeDao = ThreadSafeMeshNodeDao()
        val researchLogDao = mockk<ResearchLogDao>(relaxed = true)
        val transportManager = mockk<WifiDirectTransportManager>(relaxed = true)
        val mockContext = mockk<Context>(relaxed = true)
        every { mockContext.getSystemService(Context.WIFI_P2P_SERVICE) } returns null

        val discoveryManager = WifiDirectDiscoveryManager(
            context = mockContext,
            meshNodeDao = meshNodeDao,
            researchLogDao = researchLogDao,
            wifiDirectTransportManager = transportManager
        )

        val stableNodeId = "cryptographic-node-uuid-7777"
        val initialMac = "02:00:00:AA:00:01"
        val rotatedMac = "02:00:00:BB:00:02"

        // Step 1: Register initial mapping and simulate discovery at initial MAC
        discoveryManager.registerNodeIdMapping(initialMac, stableNodeId)
        val device1 = createMockP2pDevice(initialMac, "Rescue-Alpha")
        discoveryManager.handleDiscoveredDevices(listOf(device1))

        // Assert node in DAO is keyed by stable cryptographic nodeId, NOT the hardware MAC
        val node1 = meshNodeDao.getById(stableNodeId)
        assertNotNull("Node must be present by stableNodeId", node1)
        assertEquals(stableNodeId, node1!!.id)
        assertNull("Node must NOT be registered under raw hardware MAC", meshNodeDao.getById(initialMac))
        assertEquals(1, meshNodeDao.nodes.size)

        // Step 2: Device privacy rotates MAC to rotatedMac
        discoveryManager.registerNodeIdMapping(rotatedMac, stableNodeId)
        val device2 = createMockP2pDevice(rotatedMac, "Rescue-Alpha")
        discoveryManager.handleDiscoveredDevices(listOf(device2))

        // INVARIANT CHECK: MAC Decoupling
        // 1. Total mesh node count must STILL be 1 (no duplicate/split node created!)
        assertEquals(
            "DAO must maintain exactly 1 node record across MAC address rotation",
            1,
            meshNodeDao.nodes.size
        )

        // 2. The node ID must remain the stable cryptographic nodeId
        val node2 = meshNodeDao.getById(stableNodeId)
        assertNotNull("Node must still exist under stableNodeId", node2)
        assertEquals(stableNodeId, node2!!.id)

        // 3. Neither transient MAC address should exist as an entity key
        assertNull(meshNodeDao.getById(initialMac))
        assertNull(meshNodeDao.getById(rotatedMac))
    }

    @Test
    fun challengeMacDecoupling_continuousSequentialMacRotationAcross50Cycles() = runTest {
        val meshNodeDao = ThreadSafeMeshNodeDao()
        val researchLogDao = mockk<ResearchLogDao>(relaxed = true)
        val transportManager = mockk<WifiDirectTransportManager>(relaxed = true)
        val mockContext = mockk<Context>(relaxed = true)
        every { mockContext.getSystemService(Context.WIFI_P2P_SERVICE) } returns null

        val discoveryManager = WifiDirectDiscoveryManager(
            context = mockContext,
            meshNodeDao = meshNodeDao,
            researchLogDao = researchLogDao,
            wifiDirectTransportManager = transportManager
        )

        val stableNodeId = "persistent-rescue-node-omega"
        var previousTimestamp = 0L

        // Stress 50 consecutive MAC rotations for the single node
        for (cycle in 0 until 50) {
            val rotatedMac = "02:%02X:%02X:%02X:%02X:%02X".format(
                cycle / 10, cycle % 10, (cycle * 3) % 256, (cycle * 7) % 256, (cycle * 13) % 256
            )

            discoveryManager.registerNodeIdMapping(rotatedMac, stableNodeId)
            val device = createMockP2pDevice(rotatedMac, "Omega-Cycle-$cycle")
            discoveryManager.handleDiscoveredDevices(listOf(device))

            // At every single cycle:
            // - Exactly 1 node in DAO
            assertEquals("Cycle $cycle: Node count in DAO must strictly remain 1", 1, meshNodeDao.nodes.size)
            val currentNode = meshNodeDao.getById(stableNodeId)
            assertNotNull("Cycle $cycle: Node must exist by stable ID", currentNode)
            assertEquals(stableNodeId, currentNode!!.id)
            assertTrue("Cycle $cycle: Timestamp must advance monotonically", currentNode.lastSeen >= previousTimestamp)
            previousTimestamp = currentNode.lastSeen
        }

        // Final verification: 0 transient MAC keys in DAO
        assertEquals(1, meshNodeDao.nodes.size)
        assertTrue(meshNodeDao.nodes.containsKey(stableNodeId))
    }

    @Test
    fun challengeMacDecoupling_multiPeerConcurrentMacRotationPreservesDistinctIdentities() = runTest {
        val meshNodeDao = ThreadSafeMeshNodeDao()
        val researchLogDao = mockk<ResearchLogDao>(relaxed = true)
        val transportManager = mockk<WifiDirectTransportManager>(relaxed = true)
        val mockContext = mockk<Context>(relaxed = true)
        every { mockContext.getSystemService(Context.WIFI_P2P_SERVICE) } returns null

        val discoveryManager = WifiDirectDiscoveryManager(
            context = mockContext,
            meshNodeDao = meshNodeDao,
            researchLogDao = researchLogDao,
            wifiDirectTransportManager = transportManager
        )

        val peerCount = 5
        val rotationsPerPeer = 10
        val stableNodeIds = (0 until peerCount).map { "stable-peer-uuid-$it" }

        // Interleaved discovery of 5 peers each rotating 10 MACs
        for (rotation in 0 until rotationsPerPeer) {
            val devices = mutableListOf<WifiP2pDevice>()
            for (p in 0 until peerCount) {
                val mac = "02:%02X:00:00:%02X:%02X".format(p, rotation, rotation)
                val nodeId = stableNodeIds[p]
                discoveryManager.registerNodeIdMapping(mac, nodeId)
                devices.add(createMockP2pDevice(mac, "Peer-$p-Rot-$rotation"))
            }
            discoveryManager.handleDiscoveredDevices(devices)
        }

        // INVARIANT: DAO must contain EXACTLY peerCount nodes (5)
        assertEquals("DAO must have exactly $peerCount nodes", peerCount, meshNodeDao.nodes.size)

        stableNodeIds.forEach { nodeId ->
            val node = meshNodeDao.getById(nodeId)
            assertNotNull("Peer $nodeId must exist", node)
            assertEquals(nodeId, node!!.id)
        }
    }

    @Test
    fun challengeMacDecoupling_pureFunctionDecouplingPrecedence() {
        val stableCryptoId = "cryptographic-uuid-9999"
        val initialMac = "02:00:00:11:22:33"
        val rotatedMac = "02:00:00:44:55:66"

        // 1. Explicit echoNetNodeId overrides hardware deviceAddress
        val node1 = WifiDirectDiscoveryManager.buildOrUpdateMeshNode(
            existing = null,
            deviceAddress = initialMac,
            deviceName = "Node1",
            deviceStatus = WifiP2pDevice.AVAILABLE,
            echoNetNodeId = stableCryptoId
        )
        assertEquals(stableCryptoId, node1.id)
        assertNotEquals(initialMac, node1.id)

        // 2. Existing entity with cryptographic ID retains ID even when updated with new MAC and null echoNetNodeId
        val node2 = WifiDirectDiscoveryManager.buildOrUpdateMeshNode(
            existing = node1,
            deviceAddress = rotatedMac,
            deviceName = "Node1-Updated",
            deviceStatus = WifiP2pDevice.CONNECTED,
            echoNetNodeId = null
        )
        assertEquals("Existing cryptographic id must take precedence over rotated hardware MAC", stableCryptoId, node2.id)
        assertNotEquals(rotatedMac, node2.id)
        assertEquals(NodeState.CONNECTED, node2.state)
    }

    // =========================================================================
    // 3. EMPIRICAL CHALLENGE: MODE CONTROL (MANUAL SOVEREIGNTY)
    // =========================================================================

    @Test
    fun challengeModeControl_rapidConnectivityChurnNeverAltersPeacetimeMode() = runTest {
        val preferencesManager = mockk<PreferencesManager>(relaxed = true)
        val meshNodeDao = mockk<MeshNodeDao>(relaxed = true)
        val dtnPacketDao = mockk<DTNPacketDao>(relaxed = true)
        val batteryMonitor = mockk<BatteryMonitor>(relaxed = true)
        val connectivityMonitor = mockk<ConnectivityMonitor>(relaxed = true)
        val wifiDirectDiscoveryManager = mockk<WifiDirectDiscoveryManager>(relaxed = true)
        val wifiDirectTransportManager = mockk<WifiDirectTransportManager>(relaxed = true)
        val identityManager = mockk<IdentityManager>(relaxed = true)
        val packetForwardingEngine = mockk<PacketForwardingEngine>(relaxed = true)
        val researchLogDao = mockk<ResearchLogDao>(relaxed = true)

        val networkModeFlow = MutableStateFlow(NetworkMode.PEACETIME)
        val connectivityFlow = MutableSharedFlow<Boolean>(replay = 1)

        every { preferencesManager.networkMode } returns networkModeFlow
        every { preferencesManager.isGateway } returns MutableStateFlow(false)
        every { meshNodeDao.getAllNodes() } returns flowOf(emptyList())
        every { dtnPacketDao.getAllPackets() } returns flowOf(emptyList())
        coEvery { dtnPacketDao.deleteExpired(any()) } returns Unit
        every { batteryMonitor.getBatteryLevelUpdates() } returns flowOf(100)
        every { connectivityMonitor.getConnectivityUpdates() } returns connectivityFlow
        every { wifiDirectDiscoveryManager.isDiscovering } returns MutableStateFlow(false)
        every { wifiDirectTransportManager.transportState } returns MutableStateFlow(TransportState.DISCONNECTED)
        coEvery { identityManager.getDeviceId() } returns "challenger-node-uuid"
        coEvery { packetForwardingEngine.startup() } returns Unit

        val repository = NetworkRepository(
            preferencesManager = preferencesManager,
            meshNodeDao = meshNodeDao,
            dtnPacketDao = dtnPacketDao,
            batteryMonitor = batteryMonitor,
            connectivityMonitor = connectivityMonitor,
            wifiDirectDiscoveryManager = wifiDirectDiscoveryManager,
            wifiDirectTransportManager = wifiDirectTransportManager,
            identityManager = identityManager,
            packetForwardingEngine = packetForwardingEngine,
            researchLogDao = researchLogDao
        )

        // Initial mode is PEACETIME
        assertEquals(NetworkMode.PEACETIME, repository.state.value.mode)

        // Oscillate connectivity 200 times in rapid succession (true -> false -> true -> false...)
        for (i in 0 until 200) {
            val isConnected = (i % 2 == 0)
            connectivityFlow.emit(isConnected)

            // At every oscillation step:
            // INVARIANT: Mode MUST NOT change automatically! (DEC-008, AGENTS.md §4)
            assertEquals(
                "Oscillation $i: Mode MUST remain PEACETIME regardless of connectivity state ($isConnected)",
                NetworkMode.PEACETIME,
                repository.state.value.mode
            )
        }

        // Final verification
        assertEquals(NetworkMode.PEACETIME, repository.state.value.mode)
    }

    @Test
    fun challengeModeControl_rapidConnectivityChurnNeverAltersCrisisMode() = runTest {
        val preferencesManager = mockk<PreferencesManager>(relaxed = true)
        val meshNodeDao = mockk<MeshNodeDao>(relaxed = true)
        val dtnPacketDao = mockk<DTNPacketDao>(relaxed = true)
        val batteryMonitor = mockk<BatteryMonitor>(relaxed = true)
        val connectivityMonitor = mockk<ConnectivityMonitor>(relaxed = true)
        val wifiDirectDiscoveryManager = mockk<WifiDirectDiscoveryManager>(relaxed = true)
        val wifiDirectTransportManager = mockk<WifiDirectTransportManager>(relaxed = true)
        val identityManager = mockk<IdentityManager>(relaxed = true)
        val packetForwardingEngine = mockk<PacketForwardingEngine>(relaxed = true)
        val researchLogDao = mockk<ResearchLogDao>(relaxed = true)

        val networkModeFlow = MutableStateFlow(NetworkMode.PEACETIME)
        val connectivityFlow = MutableSharedFlow<Boolean>(replay = 1)

        every { preferencesManager.networkMode } returns networkModeFlow
        every { preferencesManager.isGateway } returns MutableStateFlow(false)
        coEvery { preferencesManager.setNetworkMode(any()) } answers {
            networkModeFlow.value = firstArg()
        }
        every { meshNodeDao.getAllNodes() } returns flowOf(emptyList())
        every { dtnPacketDao.getAllPackets() } returns flowOf(emptyList())
        coEvery { dtnPacketDao.deleteExpired(any()) } returns Unit
        every { batteryMonitor.getBatteryLevelUpdates() } returns flowOf(100)
        every { connectivityMonitor.getConnectivityUpdates() } returns connectivityFlow
        every { wifiDirectDiscoveryManager.isDiscovering } returns MutableStateFlow(false)
        every { wifiDirectTransportManager.transportState } returns MutableStateFlow(TransportState.DISCONNECTED)
        coEvery { identityManager.getDeviceId() } returns "challenger-node-uuid"
        coEvery { packetForwardingEngine.startup() } returns Unit

        val repository = NetworkRepository(
            preferencesManager = preferencesManager,
            meshNodeDao = meshNodeDao,
            dtnPacketDao = dtnPacketDao,
            batteryMonitor = batteryMonitor,
            connectivityMonitor = connectivityMonitor,
            wifiDirectDiscoveryManager = wifiDirectDiscoveryManager,
            wifiDirectTransportManager = wifiDirectTransportManager,
            identityManager = identityManager,
            packetForwardingEngine = packetForwardingEngine,
            researchLogDao = researchLogDao
        )

        // User explicitly switches to CRISIS mode
        repository.switchMode(NetworkMode.CRISIS)

        // Wait for mode to reflect CRISIS
        val start = System.currentTimeMillis()
        while (repository.state.value.mode != NetworkMode.CRISIS && System.currentTimeMillis() - start < 2000L) {
            delay(20)
        }
        assertEquals(NetworkMode.CRISIS, repository.state.value.mode)

        // Now oscillate connectivity 200 times
        for (i in 0 until 200) {
            val isConnected = (i % 2 == 0)
            connectivityFlow.emit(isConnected)

            // INVARIANT: Mode MUST NOT silently revert to PEACETIME!
            assertEquals(
                "Oscillation $i: Mode MUST remain CRISIS regardless of connectivity state ($isConnected)",
                NetworkMode.CRISIS,
                repository.state.value.mode
            )
        }

        assertEquals(NetworkMode.CRISIS, repository.state.value.mode)
    }

    @Test
    fun challengeModeControl_concurrentSystemEventsAndConnectivityChurnMaintainsModeInvariance() = runTest {
        val preferencesManager = mockk<PreferencesManager>(relaxed = true)
        val meshNodeDao = mockk<MeshNodeDao>(relaxed = true)
        val dtnPacketDao = mockk<DTNPacketDao>(relaxed = true)
        val batteryMonitor = mockk<BatteryMonitor>(relaxed = true)
        val connectivityMonitor = mockk<ConnectivityMonitor>(relaxed = true)
        val wifiDirectDiscoveryManager = mockk<WifiDirectDiscoveryManager>(relaxed = true)
        val wifiDirectTransportManager = mockk<WifiDirectTransportManager>(relaxed = true)
        val identityManager = mockk<IdentityManager>(relaxed = true)
        val packetForwardingEngine = mockk<PacketForwardingEngine>(relaxed = true)
        val researchLogDao = mockk<ResearchLogDao>(relaxed = true)

        val networkModeFlow = MutableStateFlow(NetworkMode.PEACETIME)
        val isGatewayFlow = MutableStateFlow(false)
        val connectivityFlow = MutableSharedFlow<Boolean>(replay = 1)
        val batteryFlow = MutableSharedFlow<Int>(replay = 1)
        val isDiscoveringFlow = MutableStateFlow(false)

        every { preferencesManager.networkMode } returns networkModeFlow
        every { preferencesManager.isGateway } returns isGatewayFlow
        coEvery { preferencesManager.setGateway(any()) } answers {
            isGatewayFlow.value = firstArg()
        }
        every { meshNodeDao.getAllNodes() } returns flowOf(emptyList())
        every { dtnPacketDao.getAllPackets() } returns flowOf(emptyList())
        coEvery { dtnPacketDao.deleteExpired(any()) } returns Unit
        every { batteryMonitor.getBatteryLevelUpdates() } returns batteryFlow
        every { connectivityMonitor.getConnectivityUpdates() } returns connectivityFlow
        every { wifiDirectDiscoveryManager.isDiscovering } returns isDiscoveringFlow
        every { wifiDirectTransportManager.transportState } returns MutableStateFlow(TransportState.DISCONNECTED)
        coEvery { identityManager.getDeviceId() } returns "challenger-node-uuid"
        coEvery { packetForwardingEngine.startup() } returns Unit

        val repository = NetworkRepository(
            preferencesManager = preferencesManager,
            meshNodeDao = meshNodeDao,
            dtnPacketDao = dtnPacketDao,
            batteryMonitor = batteryMonitor,
            connectivityMonitor = connectivityMonitor,
            wifiDirectDiscoveryManager = wifiDirectDiscoveryManager,
            wifiDirectTransportManager = wifiDirectTransportManager,
            identityManager = identityManager,
            packetForwardingEngine = packetForwardingEngine,
            researchLogDao = researchLogDao
        )

        // Concurrently churn connectivity, battery updates, discovery status, and gateway toggles
        withContext(Dispatchers.IO) {
            val job1 = launch {
                repeat(50) { i ->
                    connectivityFlow.emit(i % 2 == 0)
                    delay(5)
                }
            }
            val job2 = launch {
                repeat(50) { i ->
                    batteryFlow.emit(100 - i)
                    delay(5)
                }
            }
            val job3 = launch {
                repeat(50) { i ->
                    isDiscoveringFlow.value = (i % 2 == 1)
                    delay(5)
                }
            }
            val job4 = launch {
                repeat(20) {
                    repository.toggleGateway()
                    delay(12)
                }
            }
            joinAll(job1, job2, job3, job4)
        }

        // Mode MUST STILL BE PEACETIME
        assertEquals(
            "Mode must remain PEACETIME across concurrent background disturbance",
            NetworkMode.PEACETIME,
            repository.state.value.mode
        )
    }

    @Test
    fun challengeModeControl_modeOnlyTransitionsViaExplicitUserCommand() = runTest {
        val preferencesManager = mockk<PreferencesManager>(relaxed = true)
        val meshNodeDao = mockk<MeshNodeDao>(relaxed = true)
        val dtnPacketDao = mockk<DTNPacketDao>(relaxed = true)
        val batteryMonitor = mockk<BatteryMonitor>(relaxed = true)
        val connectivityMonitor = mockk<ConnectivityMonitor>(relaxed = true)
        val wifiDirectDiscoveryManager = mockk<WifiDirectDiscoveryManager>(relaxed = true)
        val wifiDirectTransportManager = mockk<WifiDirectTransportManager>(relaxed = true)
        val identityManager = mockk<IdentityManager>(relaxed = true)
        val packetForwardingEngine = mockk<PacketForwardingEngine>(relaxed = true)
        val researchLogDao = mockk<ResearchLogDao>(relaxed = true)

        val networkModeFlow = MutableStateFlow(NetworkMode.PEACETIME)
        every { preferencesManager.networkMode } returns networkModeFlow
        every { preferencesManager.isGateway } returns MutableStateFlow(false)
        coEvery { preferencesManager.setNetworkMode(any()) } answers {
            networkModeFlow.value = firstArg()
        }
        every { meshNodeDao.getAllNodes() } returns flowOf(emptyList())
        every { dtnPacketDao.getAllPackets() } returns flowOf(emptyList())
        coEvery { dtnPacketDao.deleteExpired(any()) } returns Unit
        every { batteryMonitor.getBatteryLevelUpdates() } returns flowOf(100)
        every { connectivityMonitor.getConnectivityUpdates() } returns flowOf(true)
        every { wifiDirectDiscoveryManager.isDiscovering } returns MutableStateFlow(false)
        every { wifiDirectTransportManager.transportState } returns MutableStateFlow(TransportState.DISCONNECTED)
        coEvery { identityManager.getDeviceId() } returns "challenger-node-uuid"
        coEvery { packetForwardingEngine.startup() } returns Unit

        val repository = NetworkRepository(
            preferencesManager = preferencesManager,
            meshNodeDao = meshNodeDao,
            dtnPacketDao = dtnPacketDao,
            batteryMonitor = batteryMonitor,
            connectivityMonitor = connectivityMonitor,
            wifiDirectDiscoveryManager = wifiDirectDiscoveryManager,
            wifiDirectTransportManager = wifiDirectTransportManager,
            identityManager = identityManager,
            packetForwardingEngine = packetForwardingEngine,
            researchLogDao = researchLogDao
        )

        assertEquals(NetworkMode.PEACETIME, repository.state.value.mode)

        // Explicit user command 1: switch to CRISIS
        repository.switchMode(NetworkMode.CRISIS)
        var start = System.currentTimeMillis()
        while (repository.state.value.mode != NetworkMode.CRISIS && System.currentTimeMillis() - start < 2000L) {
            delay(20)
        }
        assertEquals(NetworkMode.CRISIS, repository.state.value.mode)

        // Explicit user command 2: switch to PEACETIME
        repository.switchMode(NetworkMode.PEACETIME)
        start = System.currentTimeMillis()
        while (repository.state.value.mode != NetworkMode.PEACETIME && System.currentTimeMillis() - start < 2000L) {
            delay(20)
        }
        assertEquals(NetworkMode.PEACETIME, repository.state.value.mode)
    }
}
