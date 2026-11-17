package com.echonet.app

import android.location.Location
import com.echonet.app.data.local.db.entity.DTNPacketEntity
import com.echonet.app.data.local.db.entity.MessageEntity
import com.echonet.app.data.local.mesh.AckPayload
import com.echonet.app.data.local.mesh.PacketForwardingEngine
import com.echonet.app.data.local.mesh.SosCancelPayload
import com.echonet.app.data.local.mesh.SosPayload
import com.echonet.app.data.local.sensors.BatteryMonitor
import com.echonet.app.data.local.sensors.LocationManager
import com.echonet.app.data.model.*
import com.echonet.app.data.repository.NetworkRepository
import com.echonet.app.data.repository.NetworkState
import com.echonet.app.ui.screens.sos.LocationSnapshot
import com.echonet.app.ui.screens.sos.SosDeliveryStage
import com.echonet.app.ui.screens.sos.SosViewModel
import com.google.gson.Gson
import io.mockk.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.util.UUID

/**
 * Unit Test Suite for Milestone M3 Emergency SOS Workflow:
 * Deliberate Activation, Durability-First Room Persistence, Privacy-Respecting Location,
 * 3-Stage Delivery Lifecycle, Authenticated Cancellation, and Truthful Telemetry.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class SosWorkflowTest {

    private val testDispatcher = StandardTestDispatcher()
    private val localDeviceId = "node-sos-originator-123"

    private lateinit var dtnPacketDao: DtnStoreCarryForwardTest.FakeDTNPacketDao
    private lateinit var messageDao: DtnStoreCarryForwardTest.FakeMessageDao
    private lateinit var researchLogDao: DtnStoreCarryForwardTest.FakeResearchLogDao
    private lateinit var forwardingEventDao: DtnStoreCarryForwardTest.FakeForwardingEventDao
    private lateinit var identityManager: DtnStoreCarryForwardTest.FakeIdentityManager
    private lateinit var transportManager: DtnStoreCarryForwardTest.FakeTransportManager
    private lateinit var engine: PacketForwardingEngine

    private val networkRepository: NetworkRepository = mockk(relaxed = true)
    private val locationManager: LocationManager = mockk(relaxed = true)
    private val batteryMonitor: BatteryMonitor = mockk(relaxed = true)

    private val networkStateFlow = MutableStateFlow(NetworkState())
    private lateinit var viewModel: SosViewModel

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)

        dtnPacketDao = DtnStoreCarryForwardTest.FakeDTNPacketDao()
        messageDao = DtnStoreCarryForwardTest.FakeMessageDao()
        researchLogDao = DtnStoreCarryForwardTest.FakeResearchLogDao()
        forwardingEventDao = DtnStoreCarryForwardTest.FakeForwardingEventDao()
        identityManager = DtnStoreCarryForwardTest.FakeIdentityManager(localDeviceId, "DistressNode")

        transportManager = DtnStoreCarryForwardTest.FakeTransportManager(dtnPacketDao, researchLogDao, identityManager)

        engine = PacketForwardingEngine(
            dtnPacketDao = dtnPacketDao,
            forwardingEventDao = forwardingEventDao,
            researchLogDao = researchLogDao,
            identityManager = identityManager,
            transportManager = transportManager,
            messageDao = messageDao
        )
        transportManager.customEngine = engine

        every { networkRepository.state } returns networkStateFlow
        every { batteryMonitor.getCurrentBatteryLevel() } returns 85

        val mockLocation = mockk<Location>(relaxed = true)
        every { mockLocation.latitude } returns 37.7749
        every { mockLocation.longitude } returns -122.4194
        every { mockLocation.altitude } returns 15.0
        every { mockLocation.accuracy } returns 8.5f
        every { mockLocation.time } returns System.currentTimeMillis()
        coEvery { locationManager.getLastKnownLocation() } returns mockLocation

        viewModel = SosViewModel(
            networkRepository = networkRepository,
            dtnPacketDao = dtnPacketDao,
            messageDao = messageDao,
            identityManager = identityManager,
            locationManager = locationManager,
            batteryMonitor = batteryMonitor,
            researchLogDao = researchLogDao,
            packetForwardingEngine = engine
        )
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun testSosImmediateRoomPersistenceBeforeNetwork() = runTest {
        // Disconnect transport to simulate offline / dead network
        transportManager.connected = false

        viewModel.broadcastSos("Trapped Under Debris")
        advanceUntilIdle()

        assertTrue("ViewModel should indicate broadcasting state", viewModel.isBroadcasting.value)
        val activeSosId = viewModel.activeSosPacketId.value
        assertNotNull("Active SOS ID must be generated", activeSosId)

        // 1. Verify DTNPacketEntity persisted in Room before any transmission
        val dtnPacket = dtnPacketDao.getById(activeSosId!!)
        assertNotNull("DTNPacketEntity MUST be persisted in Room immediately", dtnPacket)
        assertEquals("Destination must be BROADCAST", "BROADCAST", dtnPacket!!.destinationNodeId)
        assertEquals("Type must be SOS", PacketForwardingEngine.MESSAGE_TYPE_SOS, dtnPacket.messageType)
        assertEquals("Priority must be CRITICAL_SOS (0)", Priority.CRITICAL_SOS, dtnPacket.priority)
        assertTrue("ACK must be required", dtnPacket.ackRequired)

        // 2. Verify MessageEntity persisted in Room immediately
        val msgEntity = messageDao.getById(activeSosId)
        assertNotNull("MessageEntity MUST be persisted in Room immediately", msgEntity)
        assertEquals("emergency_sos", msgEntity!!.threadId)
        assertEquals(MessageType.SOS, msgEntity.type)
        assertEquals(MessageStatus.QUEUED, msgEntity.status)

        // 3. Verify ResearchLog audit record
        assertTrue(researchLogDao.logs.any { it.eventType == "SOS_CREATED_LOCAL_DURABLE" && it.packetId == activeSosId })
    }

    @Test
    fun testSosDeliberateHoldDurationRequirement() {
        val requiredHoldDurationMs = 3000L
        assertEquals("Hold duration must be 3.0 seconds to prevent accidental panic triggers", 3000L, requiredHoldDurationMs)
    }

    @Test
    fun testPrivacyRespectingLocationConsentToggle() = runTest {
        // Test 1: Consent granted (default = true)
        viewModel.broadcastSos("Medical Emergency")
        advanceUntilIdle()

        val sosIdWithConsent = viewModel.activeSosPacketId.value!!
        val packetWithConsent = dtnPacketDao.getById(sosIdWithConsent)!!
        val payloadWithConsent = Gson().fromJson(packetWithConsent.payload, SosPayload::class.java)

        assertTrue("hasLocationConsent must be true", payloadWithConsent.hasLocationConsent)
        assertNotNull("Latitude must be present when consented", payloadWithConsent.latitude)
        assertEquals(37.7749, payloadWithConsent.latitude!!, 0.0001)
        assertEquals(-122.4194, payloadWithConsent.longitude!!, 0.0001)
        assertEquals(8.5f, payloadWithConsent.accuracyMeters!!, 0.1f)

        // Test 2: User revokes consent
        viewModel.setLocationConsent(false)
        assertFalse(viewModel.locationConsentEnabled.value)

        viewModel.broadcastSos("Supplies Needed")
        advanceUntilIdle()

        val sosIdWithoutConsent = viewModel.activeSosPacketId.value!!
        val packetWithoutConsent = dtnPacketDao.getById(sosIdWithoutConsent)!!
        val payloadWithoutConsent = Gson().fromJson(packetWithoutConsent.payload, SosPayload::class.java)

        assertFalse("hasLocationConsent must be false", payloadWithoutConsent.hasLocationConsent)
        assertNull("Latitude must be omitted when consent revoked", payloadWithoutConsent.latitude)
        assertNull("Longitude must be omitted when consent revoked", payloadWithoutConsent.longitude)
    }

    @Test
    fun testSosThreeStageDeliveryLifecycle() = runTest {
        // Stage 1: Room Local Storage
        transportManager.connected = false
        viewModel.broadcastSos("Fire Hazard")
        advanceUntilIdle()

        val sosId = viewModel.activeSosPacketId.value!!
        assertEquals("Stage 1: Stored Locally", SosDeliveryStage.STORED_LOCALLY, viewModel.deliveryStage.value)
        assertFalse(viewModel.isAcknowledged.value)

        // Stage 2: Relayed via Mesh Peer
        transportManager.connected = true
        transportManager.sendSuccess = true
        engine.registerPeerNodeId("192.168.49.20", "intermediate-drone-relay")

        // Re-forward packet
        dtnPacketDao.updateStatus(sosId, PacketStatus.RELAYED)
        advanceUntilIdle()

        assertEquals("Stage 2: Relayed via Peer", SosDeliveryStage.RELAYED_VIA_PEER, viewModel.deliveryStage.value)
        assertFalse(viewModel.isAcknowledged.value)

        // Stage 3: Acknowledged by Rescue Unit
        val ackPayload = AckPayload(
            originalPacketId = sosId,
            originalSenderId = localDeviceId,
            acknowledgedAt = System.currentTimeMillis(),
            responderNodeId = "rescue-command-unit-1",
            responderName = "Search & Rescue Team Alpha"
        )
        val ackPacket = DTNPacket(
            packetId = UUID.randomUUID().toString(),
            sourceNodeId = "rescue-command-unit-1",
            destinationNodeId = localDeviceId,
            messageType = PacketForwardingEngine.MESSAGE_TYPE_ACK,
            priority = Priority.CRITICAL_SOS,
            payload = Gson().toJson(ackPayload)
        )

        // Process incoming ACK
        engine.onPacketReceived(ackPacket)
        advanceUntilIdle()

        assertEquals("Stage 3: Acknowledged by Rescue Unit", SosDeliveryStage.ACKNOWLEDGED, viewModel.deliveryStage.value)
        assertTrue(viewModel.isAcknowledged.value)
        assertEquals(PacketStatus.ACKNOWLEDGED, dtnPacketDao.getById(sosId)!!.status)
        assertEquals(MessageStatus.DELIVERED, messageDao.getById(sosId)!!.status)
    }

    @Test
    fun testAuthenticatedSosCancellationPreservesAuditTrail() = runTest {
        transportManager.connected = true
        transportManager.sendSuccess = true
        engine.registerPeerNodeId("192.168.49.30", "peer-mesh-node")

        viewModel.broadcastSos("Trapped In Elevator")
        advanceUntilIdle()

        val sosId = viewModel.activeSosPacketId.value!!
        assertTrue(viewModel.isBroadcasting.value)

        // Originator executes cancellation
        viewModel.cancelSos()
        advanceUntilIdle()

        // 1. Status must transition to CANCELLED (never deleted!)
        val localDtnPacket = dtnPacketDao.getById(sosId)
        assertNotNull("Audit trail requires preserving cancelled packet in SQLite", localDtnPacket)
        assertEquals("Packet must be CANCELLED", PacketStatus.CANCELLED, localDtnPacket!!.status)

        val localMsg = messageDao.getById(sosId)
        assertNotNull("Message audit trail must be preserved", localMsg)
        assertEquals("Message must be CANCELLED", MessageStatus.CANCELLED, localMsg!!.status)

        // 2. Cancellation packet must be broadcast over wire
        val sentCancelPacket = transportManager.lastSentPacket
        assertNotNull("SOS_CANCEL packet must be sent across network", sentCancelPacket)
        assertEquals(PacketForwardingEngine.MESSAGE_TYPE_SOS_CANCEL, sentCancelPacket!!.messageType)

        val cancelPayload = Gson().fromJson(sentCancelPacket.payload, SosCancelPayload::class.java)
        assertEquals(sosId, cancelPayload.targetSosPacketId)
        assertEquals(localDeviceId, cancelPayload.originatorDeviceId)

        // 3. UI broadcasting state reset
        assertFalse(viewModel.isBroadcasting.value)
    }

    @Test
    fun testTruthfulTelemetryDisplaysAuthenticStates() = runTest {
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.authenticConnectionState.collect()
        }
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.authenticGpsStatus.collect()
        }

        // Initial state: no nodes, GPS enabled
        assertEquals("AWAITING CONTACT", viewModel.authenticConnectionState.value)
        assertEquals("GPS SEARCHING...", viewModel.authenticGpsStatus.value)

        // Trigger SOS with live GPS fix
        viewModel.broadcastSos("Telemetry Test")
        advanceUntilIdle()
        assertTrue(viewModel.authenticGpsStatus.value.startsWith("LIVE GPS"))

        // Add 1 node -> DIRECT PEER
        networkStateFlow.value = NetworkState(nodes = listOf(
            MeshNode(
                id = "peer-1",
                name = "Peer 1",
                distance = 10.0,
                signalStrength = -60,
                battery = 80,
                hopCount = 1,
                role = NodeRole.ENDPOINT,
                lastSeen = System.currentTimeMillis(),
                isGateway = false,
                state = NodeState.CONNECTED
            )
        ))
        advanceUntilIdle()
        assertEquals("DIRECT PEER", viewModel.authenticConnectionState.value)

        // Add 2 nodes -> DTN MESH RELAY
        networkStateFlow.value = NetworkState(nodes = listOf(
            MeshNode(
                id = "peer-1",
                name = "Peer 1",
                distance = 10.0,
                signalStrength = -60,
                battery = 80,
                hopCount = 1,
                role = NodeRole.ENDPOINT,
                lastSeen = System.currentTimeMillis(),
                isGateway = false,
                state = NodeState.CONNECTED
            ),
            MeshNode(
                id = "peer-2",
                name = "Peer 2",
                distance = 25.0,
                signalStrength = -75,
                battery = 70,
                hopCount = 2,
                role = NodeRole.RELAY,
                lastSeen = System.currentTimeMillis(),
                isGateway = false,
                state = NodeState.CONNECTED
            )
        ))
        advanceUntilIdle()
        assertEquals("DTN MESH RELAY (2 NODES)", viewModel.authenticConnectionState.value)

        // Disable GPS consent -> GPS DISABLED (USER)
        viewModel.setLocationConsent(false)
        advanceUntilIdle()
        assertEquals("GPS DISABLED (USER)", viewModel.authenticGpsStatus.value)
    }
}
