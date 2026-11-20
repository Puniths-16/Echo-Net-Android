package com.echonet.app.data.repository

import com.echonet.app.data.local.datastore.PreferencesManager
import com.echonet.app.data.local.db.dao.DTNPacketDao
import com.echonet.app.data.local.db.dao.MeshNodeDao
import com.echonet.app.data.local.db.entity.DTNPacketEntity
import com.echonet.app.data.local.db.entity.MeshNodeEntity
import com.echonet.app.data.local.identity.PeerPairingStore
import com.echonet.app.data.local.identity.ResponderAuthManager
import com.echonet.app.data.local.identity.ResponderSession
import com.echonet.app.data.local.mesh.IncomingConnectionRequest
import com.echonet.app.data.local.mesh.RescueMeshEvent
import com.echonet.app.data.local.mesh.ble.BleAdvertiserManager
import com.echonet.app.data.local.mesh.ble.BleCapabilities
import com.echonet.app.data.local.mesh.ble.BleDiscoveryManager
import com.echonet.app.data.local.mesh.ble.BlePeerAgingEngine
import com.echonet.app.data.model.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import javax.inject.Inject
import javax.inject.Singleton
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
    val transportState: TransportState = TransportState.DISCONNECTED,
    val isBleScanning: Boolean = false,
    val isBleAdvertising: Boolean = false,
    val isRescueTeam: Boolean = false,
    val responderLabel: String = "Citizen",
    val pairedPeerIds: Set<String> = emptySet()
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
    private val researchLogDao: com.echonet.app.data.local.db.dao.ResearchLogDao,
    private val bleDiscoveryManager: BleDiscoveryManager? = null,
    private val bleAdvertiserManager: BleAdvertiserManager? = null,
    private val blePeerAgingEngine: BlePeerAgingEngine? = null,
    private val responderAuthManager: ResponderAuthManager? = null,
    private val peerPairingStore: PeerPairingStore? = null
) {
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val _state = MutableStateFlow(NetworkState(myBattery = batteryMonitor.getCurrentBatteryLevel()))
    val state: StateFlow<NetworkState> = _state.asStateFlow()

    val nodesFlow: Flow<List<MeshNodeEntity>> = meshNodeDao.getAllNodes()
    val dtnQueueFlow: Flow<List<DTNPacketEntity>> = dtnPacketDao.getAllPackets()
    val responderSession: StateFlow<ResponderSession> =
        responderAuthManager?.session ?: MutableStateFlow(ResponderSession()).asStateFlow()
    val rescueEvents: SharedFlow<RescueMeshEvent> = packetForwardingEngine.rescueEvents
    val incomingConnectionRequest: StateFlow<IncomingConnectionRequest?> =
        packetForwardingEngine.incomingConnectionRequest
    val connectionNotices: Flow<String> = merge(
        packetForwardingEngine.connectionNotice,
        wifiDirectDiscoveryManager.connectionNotice
    )

    private var isP2pScanning = false
    private var isBleScanningFlag = false

    init {
        scope.launch {
            packetForwardingEngine.startup()
        }
        blePeerAgingEngine?.start()

        scope.launch {
            preferencesManager.networkMode.collect { mode ->
                _state.update { it.copy(mode = mode) }
                refreshBleAdvertisingIfActive()
            }
        }
        scope.launch {
            preferencesManager.isGateway.collect { isGateway ->
                _state.update { it.copy(isGateway = isGateway) }
                refreshBleAdvertisingIfActive()
            }
        }

        responderAuthManager?.let { auth ->
            scope.launch {
                auth.session.collect { session ->
                    _state.update {
                        it.copy(
                            isRescueTeam = session.isVerifiedRescueTeam,
                            responderLabel = session.responderLabel
                        )
                    }
                    if (_state.value.isScanning) {
                        wifiDirectDiscoveryManager.refreshLocalServiceRegistration()
                        refreshBleAdvertisingIfActive()
                    }
                }
            }
        }

        // Combined Wi-Fi Direct + BLE Discovery Status Tracking
        scope.launch {
            wifiDirectDiscoveryManager.isDiscovering.collect { scanning ->
                isP2pScanning = scanning
                _state.update { it.copy(isScanning = isP2pScanning || isBleScanningFlag) }
            }
        }
        bleDiscoveryManager?.let { ble ->
            scope.launch {
                ble.isScanning.collect { scanning ->
                    isBleScanningFlag = scanning
                    _state.update {
                        it.copy(
                            isBleScanning = scanning,
                            isScanning = isP2pScanning || isBleScanningFlag
                        )
                    }
                }
            }
        }
        bleAdvertiserManager?.let { adv ->
            scope.launch {
                adv.isAdvertising.collect { advertising ->
                    _state.update { it.copy(isBleAdvertising = advertising) }
                }
            }
        }

        scope.launch {
            wifiDirectTransportManager.transportState.collect { transportState ->
                _state.update { it.copy(transportState = transportState) }
            }
        }

        scope.launch {
            batteryMonitor.getBatteryLevelUpdates().collect { level ->
                _state.update { it.copy(myBattery = level) }
            }
        }

        scope.launch {
            connectivityMonitor.getConnectivityUpdates().collect { isConnected ->
                _state.update { it.copy(internetAvailable = isConnected) }
            }
        }

        scope.launch {
            meshNodeDao.getAllNodes().collect { entities ->
                val nodes = entities.map { it.toMeshNode() }
                val paired = nodes.map { it.id }
                    .filter { peerPairingStore?.isPreviouslyPaired(it) == true }
                    .toSet()
                _state.update {
                    it.copy(
                        nodes = nodes,
                        activeHops = nodes.maxOfOrNull { n -> n.hopCount } ?: 0,
                        pairedPeerIds = paired
                    )
                }
            }
        }
        scope.launch {
            dtnPacketDao.getAllPackets().collect { entities ->
                val now = System.currentTimeMillis()
                val packets = entities
                    .filter { it.expiresAt > now }
                    .map { it.toDTNPacket() }
                _state.update { it.copy(dtnQueue = packets) }
            }
        }

        // Periodic cleanup of expired DTN packets (SOS auto-clears at 30 min, normal at 24h)
        scope.launch {
            dtnPacketDao.deleteExpired(System.currentTimeMillis())
            while (isActive) {
                delay(15_000)
                dtnPacketDao.deleteExpired(System.currentTimeMillis())
            }
        }
    }

    private fun refreshBleAdvertisingIfActive() {
        val adv = bleAdvertiserManager ?: return
        if (!adv.isSupported || !adv.hasAdvertisePermission()) return
        if (!_state.value.isScanning && _state.value.mode != NetworkMode.CRISIS) return
        startBleBeaconInternal()
    }

    private fun startBleBeaconInternal() {
        val adv = bleAdvertiserManager ?: return
        if (!adv.isSupported || !adv.hasAdvertisePermission()) return
        scope.launch {
            val shortId = identityManager.getShortId()
            val nodeName = identityManager.getNodeName()
            val current = _state.value
            val isCrisis = current.mode == NetworkMode.CRISIS
            val caps = BleCapabilities(
                wifiDirect = wifiDirectDiscoveryManager.isSupported,
                relay = true,
                batterySaver = current.myBattery < 15,
                crisisMode = isCrisis,
                gateway = current.isGateway,
                rescueTeam = responderAuthManager?.isVerifiedRescueTeam() == true
            )
            adv.startAdvertising(
                shortId = shortId,
                nodeName = nodeName,
                capabilities = caps,
                isCrisisMode = isCrisis,
                batteryPercent = current.myBattery
            )
        }
    }

    fun switchMode(mode: NetworkMode) {
        scope.launch {
            preferencesManager.setNetworkMode(mode)
            val syncedAiMode = if (mode == NetworkMode.CRISIS) {
                com.echonet.app.data.local.ai.AiMode.DISASTER
            } else {
                com.echonet.app.data.local.ai.AiMode.NORMAL
            }
            preferencesManager.setAiMode(syncedAiMode)
        }
    }

    fun toggleGateway() {
        scope.launch {
            val current = _state.value.isGateway
            preferencesManager.setGateway(!current)
        }
    }

    val transportState: StateFlow<TransportState> = wifiDirectTransportManager.transportState

    fun sendPacket(
        destination: String,
        payload: String,
        priority: Priority,
        type: String = "TEXT",
        ackRequired: Boolean = !destination.equals("BROADCAST", ignoreCase = true)
    ) {
        scope.launch {
            val localId = identityManager.getDeviceId()
            val now = System.currentTimeMillis()
            val ttl = if (type == com.echonet.app.data.local.mesh.PacketForwardingEngine.MESSAGE_TYPE_SOS) {
                com.echonet.app.data.local.mesh.PacketForwardingEngine.SOS_TTL_SECONDS
            } else {
                com.echonet.app.data.local.mesh.PacketForwardingEngine.NORMAL_TTL_SECONDS
            }
            val packet = DTNPacket(
                packetId = UUID.randomUUID().toString(),
                sourceNodeId = localId,
                destinationNodeId = destination,
                messageType = type,
                payload = payload,
                priority = priority,
                createdAt = now,
                ttl = ttl,
                ackRequired = ackRequired,
                nonce = UUID.randomUUID().toString(),
                status = PacketStatus.QUEUED
            )

            researchLogDao.insert(
                com.echonet.app.data.local.db.entity.ResearchLogEntity(
                    eventType = "PACKET_CREATED",
                    packetId = packet.packetId,
                    nodeId = localId,
                    details = "Packet created with priority ${priority.name} destined for $destination type=$type"
                )
            )

            val entity = DTNPacketEntity(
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
            dtnPacketDao.insert(entity)
            packetForwardingEngine.forwardPacketToBestRelay(entity)
        }
    }

    suspend fun sendPacketDirect(packet: DTNPacket): Boolean {
        return wifiDirectTransportManager.sendPacket(packet)
    }

    fun scanForNodes(): Boolean {
        peerPairingStore?.clearAllManualDisconnects()
        val isCrisis = _state.value.mode == NetworkMode.CRISIS
        val p2pStarted = wifiDirectDiscoveryManager.startDiscovery()
        val bleStarted = bleDiscoveryManager?.startScanning(isCrisisMode = isCrisis) == true
        startBleBeaconInternal()
        blePeerAgingEngine?.start()
        return p2pStarted || bleStarted
    }

    fun stopScanning() {
        wifiDirectDiscoveryManager.stopDiscovery()
        bleDiscoveryManager?.stopScanning()
        bleAdvertiserManager?.stopAdvertising()
    }

    fun connectToPeer(peerAddressOrNodeId: String): Boolean {
        peerPairingStore?.clearManualDisconnect(peerAddressOrNodeId)
        val targetNode = _state.value.nodes.firstOrNull { it.id == peerAddressOrNodeId }
        return wifiDirectDiscoveryManager.connect(
            peerAddressOrNodeId,
            role = targetNode?.role ?: NodeRole.ENDPOINT,
            isAutoReconnect = false
        )
    }

    fun disconnectPeer() {
        _state.value.nodes
            .filter { it.state == NodeState.CONNECTED || it.state == NodeState.CONNECTING }
            .forEach { peerPairingStore?.markManuallyDisconnected(it.id) }
        wifiDirectDiscoveryManager.disconnect()
    }

    fun acceptIncomingConnection() {
        scope.launch {
            packetForwardingEngine.acceptIncomingConnection()
        }
    }

    fun declineIncomingConnection() {
        scope.launch {
            packetForwardingEngine.declineIncomingConnection()
        }
    }
}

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
    state = state,
    capabilities = capabilities,
    isRescueTeam = capabilities.contains("RESCUE_TEAM")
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
