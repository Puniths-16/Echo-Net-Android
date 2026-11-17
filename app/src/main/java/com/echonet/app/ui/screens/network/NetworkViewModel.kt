package com.echonet.app.ui.screens.network

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.echonet.app.data.local.db.dao.DTNPacketDao
import com.echonet.app.data.local.db.dao.ForwardingEventDao
import com.echonet.app.data.local.db.dao.MeshNodeDao
import com.echonet.app.data.local.db.dao.ResearchLogDao
import com.echonet.app.data.local.db.entity.DTNPacketEntity
import com.echonet.app.data.local.db.entity.ForwardingEventEntity
import com.echonet.app.data.local.db.entity.MeshNodeEntity
import com.echonet.app.data.local.db.entity.ResearchLogEntity
import com.echonet.app.data.local.identity.IdentityManager
import com.echonet.app.data.model.*
import com.echonet.app.data.repository.NetworkRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import java.util.UUID
import javax.inject.Inject

data class SimulationProgress(
    val isRunning: Boolean = false,
    val currentStep: Int = 0, // 0 = Idle, 1 = Node A, 2 = Node B, 3 = Node C
    val stepDescription: String = "",
    val activePacketId: String = ""
)

@HiltViewModel
class NetworkViewModel @Inject constructor(
    private val networkRepository: NetworkRepository,
    private val meshNodeDao: MeshNodeDao,
    private val dtnPacketDao: DTNPacketDao,
    private val forwardingEventDao: ForwardingEventDao,
    private val researchLogDao: ResearchLogDao,
    private val identityManager: IdentityManager
) : ViewModel() {

    val state = networkRepository.state

    private val _simulationProgress = MutableStateFlow(SimulationProgress())
    val simulationProgress: StateFlow<SimulationProgress> = _simulationProgress.asStateFlow()

    val forwardingEvents: Flow<List<ForwardingEventEntity>> = forwardingEventDao.getAllEvents()

    private val demoNodes = listOf(
        MeshNodeEntity(
            id = "local-handset",
            name = "Local Handset (You)",
            distance = 0.0,
            signalStrength = 95,
            battery = 92,
            hopCount = 0,
            role = NodeRole.ENDPOINT,
            lastSeen = System.currentTimeMillis(),
            isGateway = false,
            state = NodeState.CONNECTED
        ),
        MeshNodeEntity(
            id = "relay-drone-beta",
            name = "Drone Relay Beta",
            distance = 180.0,
            signalStrength = 75,
            battery = 84,
            hopCount = 1,
            role = NodeRole.RELAY,
            lastSeen = System.currentTimeMillis(),
            isGateway = false,
            state = NodeState.CONNECTED
        ),
        MeshNodeEntity(
            id = "cmd-post-alpha",
            name = "Command Post Alpha",
            distance = 640.0,
            signalStrength = 60,
            battery = 100,
            hopCount = 2,
            role = NodeRole.GATEWAY,
            lastSeen = System.currentTimeMillis(),
            isGateway = true,
            state = NodeState.CONNECTED
        )
    )

    init {
        // Pre-seed demonstration nodes in Room if table is empty
        viewModelScope.launch {
            val existing = meshNodeDao.getAllNodes().firstOrNull() ?: emptyList()
            if (existing.isEmpty()) {
                meshNodeDao.upsertAll(demoNodes)
            }
        }
    }

    fun resetDemoNodes() {
        viewModelScope.launch {
            meshNodeDao.deleteAll()
            meshNodeDao.upsertAll(demoNodes)
        }
    }

    fun switchMode(mode: NetworkMode) {
        networkRepository.switchMode(mode)
    }

    fun scanForNodes() {
        networkRepository.scanForNodes()
    }

    fun stopScanning() {
        networkRepository.stopScanning()
    }

    fun connectToPeer(peerAddress: String) {
        networkRepository.connectToPeer(peerAddress)
    }

    fun disconnectPeer() {
        networkRepository.disconnectPeer()
    }

    fun clearQueue() {
        networkRepository.clearQueue()
    }

    /**
     * Executes the A -> B -> C Multi-Hop Routing Demonstration:
     * Hop 0: Local Handset (Originator) creates packet, persisted in Room DTN store
     * Hop 1: Drone Relay Beta forwards packet across wireless mesh
     * Hop 2: Command Post Alpha receives packet and returns verified delivery ACK
     */
    fun simulateForwardingDemo() {
        if (_simulationProgress.value.isRunning) return
        viewModelScope.launch {
            val packetId = UUID.randomUUID().toString()
            val now = System.currentTimeMillis()
            val localId = identityManager.getDeviceId()

            _simulationProgress.value = SimulationProgress(
                isRunning = true,
                currentStep = 1,
                stepDescription = "Step 1/3: [Node A - Local Handset] Persisted in Room DTN Store (Hop 0)",
                activePacketId = packetId
            )

            // 1. Persist local packet in Room
            val dtnEntity = DTNPacketEntity(
                packetId = packetId,
                sourceNodeId = localId,
                destinationNodeId = "cmd-post-alpha",
                messageType = "DEMO_TELEMETRY",
                priority = Priority.CRITICAL_SOS,
                createdAt = now,
                ttl = 86400L,
                expiresAt = now + 86400000L,
                hopCount = 0,
                maxHopCount = 10,
                ackRequired = true,
                retryCount = 0,
                maxRetries = 10,
                payload = "{\"telemetry\":\"A->B->C Multi-Hop Verification\",\"origin\":\"Local Handset\"}",
                nonce = UUID.randomUUID().toString(),
                protocolVersion = 1,
                status = PacketStatus.QUEUED
            )
            dtnPacketDao.insert(dtnEntity)

            forwardingEventDao.insert(
                ForwardingEventEntity(
                    packetId = packetId,
                    nodeId = localId,
                    timestamp = now,
                    eventType = "LOCAL_PACKET_CREATED",
                    fromNodeId = localId,
                    toNodeId = "relay-drone-beta",
                    hopCount = 0,
                    priority = Priority.CRITICAL_SOS,
                    linkQuality = 0.95,
                    decisionScore = 1.0,
                    success = true
                )
            )
            researchLogDao.insert(
                ResearchLogEntity(
                    eventType = "DEMO_FORWARD_STEP_1",
                    packetId = packetId,
                    nodeId = localId,
                    details = "[DEMO SIMULATION] Packet generated on Local Handset (Hop 0)"
                )
            )

            delay(1600)

            // 2. Relayed to Node B (Drone Relay Beta)
            _simulationProgress.value = SimulationProgress(
                isRunning = true,
                currentStep = 2,
                stepDescription = "Step 2/3: [Node B - Drone Relay Beta] Airborne DTN Relay (Hop 1)",
                activePacketId = packetId
            )
            dtnPacketDao.updateStatus(packetId, PacketStatus.RELAYED)
            forwardingEventDao.insert(
                ForwardingEventEntity(
                    packetId = packetId,
                    nodeId = "relay-drone-beta",
                    timestamp = System.currentTimeMillis(),
                    eventType = "AIRBORNE_RELAY_FORWARDED",
                    fromNodeId = "relay-drone-beta",
                    toNodeId = "cmd-post-alpha",
                    hopCount = 1,
                    priority = Priority.CRITICAL_SOS,
                    linkQuality = 0.82,
                    decisionScore = 0.88,
                    success = true
                )
            )
            researchLogDao.insert(
                ResearchLogEntity(
                    eventType = "DEMO_FORWARD_STEP_2",
                    packetId = packetId,
                    nodeId = "relay-drone-beta",
                    details = "[DEMO SIMULATION] Forwarded across mesh to airborne relay Drone Beta (Hop 1)"
                )
            )

            delay(1600)

            // 3. Delivered to Node C (Command Post Alpha) + End-to-End ACK
            _simulationProgress.value = SimulationProgress(
                isRunning = true,
                currentStep = 3,
                stepDescription = "Step 3/3: [Node C - Command Post Alpha] Delivered! Verified End-to-End ACK Received.",
                activePacketId = packetId
            )
            dtnPacketDao.updateStatus(packetId, PacketStatus.ACKNOWLEDGED)
            forwardingEventDao.insert(
                ForwardingEventEntity(
                    packetId = packetId,
                    nodeId = "cmd-post-alpha",
                    timestamp = System.currentTimeMillis(),
                    eventType = "DELIVERED_AND_ACKNOWLEDGED",
                    fromNodeId = "cmd-post-alpha",
                    toNodeId = localId,
                    hopCount = 2,
                    priority = Priority.CRITICAL_SOS,
                    linkQuality = 0.90,
                    decisionScore = 1.0,
                    success = true
                )
            )
            researchLogDao.insert(
                ResearchLogEntity(
                    eventType = "DEMO_FORWARD_STEP_3",
                    packetId = packetId,
                    nodeId = "cmd-post-alpha",
                    details = "[DEMO SIMULATION] Delivered to Command Post Alpha. Verified ACK emitted."
                )
            )

            delay(2500)
            _simulationProgress.value = SimulationProgress(
                isRunning = false,
                currentStep = 3,
                stepDescription = "Multi-Hop Simulation Complete: Packet delivered with 0 packet loss.",
                activePacketId = packetId
            )
        }
    }
}
