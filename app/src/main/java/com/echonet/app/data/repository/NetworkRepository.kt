package com.echonet.app.data.repository

import com.echonet.app.data.local.datastore.PreferencesManager
import com.echonet.app.data.local.db.dao.DTNPacketDao
import com.echonet.app.data.local.db.dao.MeshNodeDao
import com.echonet.app.data.local.db.entity.DTNPacketEntity
import com.echonet.app.data.local.db.entity.MeshNodeEntity
import com.echonet.app.data.model.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.random.Random
import java.util.UUID

data class NetworkState(
    val mode: NetworkMode = NetworkMode.PEACETIME,
    val nodes: List<MeshNode> = emptyList(),
    val dtnQueue: List<DTNPacket> = emptyList(),
    val myBattery: Int = 100,
    val isScanning: Boolean = false,
    val isGateway: Boolean = false,
    val internetAvailable: Boolean = false,
    val packetDeliveryRatio: Float? = null,
    val activeHops: Int = 0,
    val transportState: TransportState = TransportState.DISCONNECTED
)

@Singleton
class NetworkRepository @Inject constructor(
    private val preferencesManager: PreferencesManager,
    private val meshNodeDao: MeshNodeDao,
    private val dtnPacketDao: DTNPacketDao,
    private val batteryMonitor: com.echonet.app.data.local.sensors.BatteryMonitor,
    private val connectivityMonitor: com.echonet.app.data.local.sensors.ConnectivityMonitor,
    private val wifiDirectDiscoveryManager: com.echonet.app.data.local.mesh.WifiDirectDiscoveryManager,
    private val wifiDirectTransportManager: com.echonet.app.data.local.mesh.WifiDirectTransportManager,
    private val identityManager: com.echonet.app.data.local.identity.IdentityManager,
    private val packetForwardingEngine: com.echonet.app.data.local.mesh.PacketForwardingEngine,
    private val researchLogDao: com.echonet.app.data.local.db.dao.ResearchLogDao
) {
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val _state = MutableStateFlow(NetworkState(myBattery = batteryMonitor.getCurrentBatteryLevel()))
    val state: StateFlow<NetworkState> = _state.asStateFlow()

    // Expose Room flows directly for screens that need them
    val nodesFlow: Flow<List<MeshNodeEntity>> = meshNodeDao.getAllNodes()
    val dtnQueueFlow: Flow<List<DTNPacketEntity>> = dtnPacketDao.getAllPackets()

    private var isInitialized = false

    init {
        scope.launch {
            packetForwardingEngine.startup()
        }
        // Collect preferences
        scope.launch {
            preferencesManager.networkMode.collect { mode ->
                _state.update { it.copy(mode = mode) }
                if (!isInitialized) {
                    isInitialized = true
                }
            }
        }
        scope.launch {
            preferencesManager.isGateway.collect { isGateway ->
                _state.update { it.copy(isGateway = isGateway) }
            }
        }

        // Real Wi-Fi Direct Peer Discovery Status Tracking
        scope.launch {
            wifiDirectDiscoveryManager.isDiscovering.collect { isScanning ->
                _state.update { it.copy(isScanning = isScanning) }
            }
        }

        // Real Application TCP Transport State Tracking
        scope.launch {
            wifiDirectTransportManager.transportState.collect { transportState ->
                _state.update { it.copy(transportState = transportState) }
            }
        }

        // Real Battery Tracking
        scope.launch {
            batteryMonitor.getBatteryLevelUpdates().collect { level ->
                _state.update { it.copy(myBattery = level) }
            }
        }

        // Real Connectivity Tracking & Auto Peacetime ↔ Crisis switching
        scope.launch {
            connectivityMonitor.getConnectivityUpdates().collect { isConnected ->
                val currentMode = _state.value.mode
                _state.update { it.copy(internetAvailable = isConnected) }

                if (isConnected && currentMode == NetworkMode.CRISIS) {
                    // Auto switch to peacetime when internet restores
                    switchMode(NetworkMode.PEACETIME)
                } else if (!isConnected && currentMode == NetworkMode.PEACETIME) {
                    // Auto switch to crisis when internet is lost
                    switchMode(NetworkMode.CRISIS)
                }
            }
        }

        // Sync Room data into NetworkState for backward compatibility with UI
        scope.launch {
            meshNodeDao.getAllNodes().collect { entities ->
                val nodes = entities.map { it.toMeshNode() }
                _state.update {
                    it.copy(
                        nodes = nodes,
                        activeHops = nodes.maxOfOrNull { n -> n.hopCount } ?: 0
                    )
                }
            }
        }
        scope.launch {
            dtnPacketDao.getAllPackets().collect { entities ->
                val packets = entities.map { it.toDTNPacket() }
                _state.update { it.copy(dtnQueue = packets) }
            }
        }



        // Periodic cleanup of expired DTN packets
        scope.launch {
            while (isActive) {
                delay(60_000) // Every minute
                dtnPacketDao.deleteExpired()
            }
        }
    }



    fun switchMode(mode: NetworkMode) {
        scope.launch {
            preferencesManager.setNetworkMode(mode)
        }
    }

    fun toggleGateway() {
        scope.launch {
            val current = _state.value.isGateway
            preferencesManager.setGateway(!current)
        }
    }

    val transportState: StateFlow<TransportState> = wifiDirectTransportManager.transportState

    fun sendPacket(destination: String, payload: String, priority: Priority) {
        scope.launch {
            val localId = identityManager.getDeviceId()
            val packet = DTNPacket(
                packetId = UUID.randomUUID().toString(),
                sourceNodeId = localId,
                destinationNodeId = destination,
                messageType = "TEXT",
                payload = payload,
                priority = priority,
                nonce = UUID.randomUUID().toString(),
                status = PacketStatus.QUEUED
            )

            researchLogDao.insert(
                com.echonet.app.data.local.db.entity.ResearchLogEntity(
                    eventType = "PACKET_CREATED",
                    packetId = packet.packetId,
                    nodeId = localId,
                    details = "Packet created with priority ${priority.name} destined for $destination"
                )
            )

            val isReady = wifiDirectTransportManager.transportState.value == TransportState.READY
            if (isReady) {
                val sent = wifiDirectTransportManager.sendPacket(packet)
                val finalStatus = if (sent) {
                    if (destination.equals(localId, ignoreCase = true)) PacketStatus.DELIVERED else PacketStatus.FORWARDING
                } else {
                    PacketStatus.QUEUED
                }
                dtnPacketDao.insert(
                    DTNPacketEntity(
                        packetId = packet.packetId,
                        sourceNodeId = packet.sourceNodeId,
                        destinationNodeId = packet.destinationNodeId,
                        messageType = packet.messageType,
                        priority = packet.priority,
                        createdAt = packet.createdAt,
                        ttl = packet.ttl,
                        expiresAt = packet.createdAt + if (packet.ttl < 10_000_000L) packet.ttl * 1000L else packet.ttl,
                        hopCount = packet.hopCount,
                        maxHopCount = packet.maxHopCount,
                        ackRequired = packet.ackRequired,
                        retryCount = packet.retryCount,
                        payload = packet.payload,
                        nonce = packet.nonce,
                        protocolVersion = packet.protocolVersion,
                        status = finalStatus
                    )
                )
            } else {
                dtnPacketDao.insert(
                    DTNPacketEntity(
                        packetId = packet.packetId,
                        sourceNodeId = packet.sourceNodeId,
                        destinationNodeId = packet.destinationNodeId,
                        messageType = packet.messageType,
                        priority = packet.priority,
                        createdAt = packet.createdAt,
                        ttl = packet.ttl,
                        expiresAt = packet.createdAt + if (packet.ttl < 10_000_000L) packet.ttl * 1000L else packet.ttl,
                        hopCount = packet.hopCount,
                        maxHopCount = packet.maxHopCount,
                        ackRequired = packet.ackRequired,
                        retryCount = packet.retryCount,
                        payload = packet.payload,
                        nonce = packet.nonce,
                        protocolVersion = packet.protocolVersion,
                        status = PacketStatus.QUEUED
                    )
                )
            }
        }
    }

    suspend fun sendPacketDirect(packet: DTNPacket): Boolean {
        return wifiDirectTransportManager.sendPacket(packet)
    }

    fun scanForNodes(): Boolean {
        return wifiDirectDiscoveryManager.startDiscovery()
    }

    fun stopScanning() {
        wifiDirectDiscoveryManager.stopDiscovery()
    }

    fun connectToPeer(peerAddress: String): Boolean {
        return wifiDirectDiscoveryManager.connect(peerAddress)
    }

    fun disconnectPeer() {
        wifiDirectDiscoveryManager.disconnect()
    }

    fun clearQueue() {
        scope.launch {
            dtnPacketDao.deleteAll()
        }
    }
}

// Extension functions to convert between Room entities and domain models
private fun MeshNodeEntity.toMeshNode() = MeshNode(
    id = id,
    name = name,
    distance = distance,
    signalStrength = signalStrength,
    battery = battery,
    hopCount = hopCount,
    role = role,
    lastSeen = lastSeen,
    isGateway = isGateway,
    lat = lat,
    lng = lng,
    state = state
)

private fun DTNPacketEntity.toDTNPacket() = DTNPacket(
    packetId = packetId,
    sourceNodeId = sourceNodeId,
    destinationNodeId = destinationNodeId,
    messageType = messageType,
    priority = priority,
    createdAt = createdAt,
    ttl = ttl,
    hopCount = hopCount,
    maxHopCount = maxHopCount,
    ackRequired = ackRequired,
    retryCount = retryCount,
    payload = payload,
    nonce = nonce,
    protocolVersion = protocolVersion,
    status = status
)
