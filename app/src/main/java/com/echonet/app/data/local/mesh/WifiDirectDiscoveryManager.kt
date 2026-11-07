package com.echonet.app.data.local.mesh

import android.Manifest
import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.NetworkInfo
import android.net.wifi.WpsInfo
import android.net.wifi.p2p.*
import android.os.Build
import androidx.core.content.ContextCompat
import com.echonet.app.data.local.db.dao.MeshNodeDao
import com.echonet.app.data.local.db.dao.ResearchLogDao
import com.echonet.app.data.local.db.entity.MeshNodeEntity
import com.echonet.app.data.local.db.entity.ResearchLogEntity
import com.echonet.app.data.model.NodeRole
import com.echonet.app.data.model.NodeState
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Manages real Wi-Fi Direct (P2P) peer discovery and connection establishment.
 * Connects to discovered peers, tracks group formation and owner information,
 * updates peer NodeState to CONNECTING/CONNECTED truthfully, and logs telemetry.
 */
@Singleton
class WifiDirectDiscoveryManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val meshNodeDao: MeshNodeDao,
    private val researchLogDao: ResearchLogDao,
    private val wifiDirectTransportManager: WifiDirectTransportManager
) {
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())

    private val p2pManager: WifiP2pManager? =
        context.getSystemService(Context.WIFI_P2P_SERVICE) as? WifiP2pManager

    private val channel: WifiP2pManager.Channel? =
        p2pManager?.initialize(context, context.mainLooper, null)

    private val _isDiscovering = MutableStateFlow(false)
    val isDiscovering: StateFlow<Boolean> = _isDiscovering.asStateFlow()

    private val _connectedInfo = MutableStateFlow<WifiP2pInfo?>(null)
    val connectedInfo: StateFlow<WifiP2pInfo?> = _connectedInfo.asStateFlow()

    private var connectingPeerAddress: String? = null
    val connectedPeerAddresses = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    val addressToNodeIdMap = java.util.concurrent.ConcurrentHashMap<String, String>()

    /**
     * Records a mapping between hardware deviceAddress (MAC) and cryptographic echoNetNodeId (UUID).
     * Reconciles existing mesh_nodes rows: if a row keyed by deviceAddress exists, its state
     * and attributes are migrated to the nodeId row, and the orphaned deviceAddress row is removed.
     */
    suspend fun recordPeerNodeId(deviceAddress: String, nodeId: String) {
        if (deviceAddress.isBlank() || nodeId.isBlank()) return
        addressToNodeIdMap[deviceAddress] = nodeId
        if (deviceAddress != nodeId) {
            val oldNode = meshNodeDao.getById(deviceAddress)
            if (oldNode != null) {
                meshNodeDao.deleteById(deviceAddress)
                val existingTarget = meshNodeDao.getById(nodeId)
                val reconciled = existingTarget?.copy(
                    name = if (existingTarget.name.startsWith("Peer-") && !oldNode.name.startsWith("Peer-")) {
                        oldNode.name
                    } else if (existingTarget.name.startsWith("Peer-")) {
                        oldNode.name
                    } else {
                        existingTarget.name
                    },
                    lastSeen = maxOf(existingTarget.lastSeen, oldNode.lastSeen),
                    state = if (oldNode.state == NodeState.CONNECTED || oldNode.state == NodeState.CONNECTING) {
                        oldNode.state
                    } else {
                        existingTarget.state
                    },
                    role = if (oldNode.role != NodeRole.ENDPOINT) oldNode.role else existingTarget.role,
                    isGateway = existingTarget.isGateway || oldNode.isGateway,
                    capabilities = (existingTarget.capabilities + oldNode.capabilities).distinct()
                ) ?: oldNode.copy(id = nodeId)
                meshNodeDao.upsert(reconciled)

                researchLogDao.insert(
                    ResearchLogEntity(
                        eventType = "NODE_RECONCILED",
                        nodeId = nodeId,
                        details = "Reconciled peer hardware MAC $deviceAddress to node ID $nodeId; cleaned up orphan row"
                    )
                )
            }
        }
    }

    fun registerNodeIdMapping(deviceAddress: String, nodeId: String) {
        addressToNodeIdMap[deviceAddress] = nodeId
        scope.launch {
            recordPeerNodeId(deviceAddress, nodeId)
        }
    }

    fun getNodeIdForAddress(deviceAddress: String): String? = addressToNodeIdMap[deviceAddress]

    private var isReceiverRegistered = false

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context?, intent: Intent?) {
            when (intent?.action) {
                WifiP2pManager.WIFI_P2P_STATE_CHANGED_ACTION -> {
                    val state = intent.getIntExtra(WifiP2pManager.EXTRA_WIFI_STATE, -1)
                    if (state != WifiP2pManager.WIFI_P2P_STATE_ENABLED) {
                        _isDiscovering.value = false
                    }
                }
                WifiP2pManager.WIFI_P2P_PEERS_CHANGED_ACTION -> {
                    requestPeers()
                }
                WifiP2pManager.WIFI_P2P_CONNECTION_CHANGED_ACTION -> {
                    @Suppress("DEPRECATION")
                    val networkInfo: NetworkInfo? =
                        intent.getParcelableExtra(WifiP2pManager.EXTRA_NETWORK_INFO)
                    if (networkInfo?.isConnected == true) {
                        requestConnectionInfo()
                    } else {
                        scope.launch {
                            handleDisconnection()
                        }
                    }
                }
            }
        }
    }

    val isSupported: Boolean
        get() = p2pManager != null && channel != null

    fun hasDiscoveryPermission(): Boolean {
        val hasNearby = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.NEARBY_WIFI_DEVICES
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            false
        }
        val hasFineLocation = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED

        return hasNearby || hasFineLocation
    }

    @SuppressLint("MissingPermission")
    fun startDiscovery(): Boolean {
        if (!isSupported || !hasDiscoveryPermission()) {
            _isDiscovering.value = false
            return false
        }

        registerReceiver()

        p2pManager?.discoverPeers(channel, object : WifiP2pManager.ActionListener {
            override fun onSuccess() {
                _isDiscovering.value = true
                scope.launch {
                    researchLogDao.insert(
                        ResearchLogEntity(
                            eventType = "DISCOVERY_STARTED",
                            details = "Wi-Fi Direct peer discovery initiated successfully"
                        )
                    )
                }
            }

            override fun onFailure(reasonCode: Int) {
                _isDiscovering.value = false
                scope.launch {
                    researchLogDao.insert(
                        ResearchLogEntity(
                            eventType = "DISCOVERY_FAILED",
                            details = "discoverPeers failed with reasonCode=$reasonCode"
                        )
                    )
                }
            }
        }) ?: run {
            _isDiscovering.value = false
            return false
        }

        return true
    }

    @SuppressLint("MissingPermission")
    fun stopDiscovery() {
        if (isSupported && hasDiscoveryPermission()) {
            p2pManager?.stopPeerDiscovery(channel, null)
        }
        if (connectedPeerAddresses.isEmpty() && connectingPeerAddress == null) {
            unregisterReceiver()
        }
        _isDiscovering.value = false
        scope.launch {
            researchLogDao.insert(
                ResearchLogEntity(
                    eventType = "DISCOVERY_STOPPED",
                    details = "Wi-Fi Direct peer discovery stopped"
                )
            )
        }
    }

    @SuppressLint("MissingPermission")
    private fun requestPeers() {
        if (!isSupported || !hasDiscoveryPermission()) return

        p2pManager?.requestPeers(channel) { peerList: WifiP2pDeviceList? ->
            val devices = peerList?.deviceList ?: return@requestPeers
            scope.launch {
                handleDiscoveredDevices(devices)
            }
        }
    }

    suspend fun handleDiscoveredDevices(devices: Collection<WifiP2pDevice>) {
        val now = System.currentTimeMillis()
        for (device in devices) {
            val peerAddress = device.deviceAddress
            if (peerAddress.isNullOrBlank()) continue

            val mappedNodeId = addressToNodeIdMap[peerAddress]
            val existing = mappedNodeId?.let { meshNodeDao.getById(it) } ?: meshNodeDao.getById(peerAddress)
            // Preserve CONNECTING or CONNECTED state if currently interacting with this peer
            val effectiveStatus = if (connectedPeerAddresses.contains(peerAddress)) {
                WifiP2pDevice.CONNECTED
            } else if (peerAddress == connectingPeerAddress) {
                WifiP2pDevice.INVITED
            } else {
                device.status
            }

            val updated = buildOrUpdateMeshNode(
                existing = existing,
                deviceAddress = peerAddress,
                deviceName = device.deviceName,
                deviceStatus = effectiveStatus,
                timestamp = now,
                echoNetNodeId = mappedNodeId
            )

            meshNodeDao.upsert(updated)

            // Clean up obsolete MAC-keyed row if mapped node ID is active
            if (mappedNodeId != null && mappedNodeId != peerAddress) {
                meshNodeDao.deleteById(peerAddress)
            }

            researchLogDao.insert(
                ResearchLogEntity(
                    eventType = "DISCOVERY",
                    timestamp = now,
                    nodeId = updated.id,
                    details = "Discovered peer address=$peerAddress nodeId=${updated.id} name=${updated.name} status=${device.status} state=${updated.state.name}"
                )
            )
        }
    }

    @SuppressLint("MissingPermission")
    fun connect(peerAddress: String, role: NodeRole = NodeRole.ENDPOINT): Boolean {
        if (!isSupported || !hasDiscoveryPermission() || p2pManager == null || channel == null) {
            return false
        }

        registerReceiver()
        connectingPeerAddress = peerAddress

        scope.launch {
            val mappedNodeId = addressToNodeIdMap[peerAddress]
            val existing = mappedNodeId?.let { meshNodeDao.getById(it) } ?: meshNodeDao.getById(peerAddress)
            existing?.let {
                meshNodeDao.upsert(it.copy(state = NodeState.CONNECTING))
            }
            researchLogDao.insert(
                ResearchLogEntity(
                    eventType = "CONNECTION_REQUESTED",
                    nodeId = mappedNodeId ?: peerAddress,
                    details = "Requested Wi-Fi Direct connection to peer $peerAddress role=$role"
                )
            )
        }

        val config = WifiP2pConfig().apply {
            deviceAddress = peerAddress
            wps.setup = WpsInfo.PBC
            groupOwnerIntent = if (role == NodeRole.RELAY || role == NodeRole.GATEWAY) 15 else 1
        }

        p2pManager.connect(channel, config, object : WifiP2pManager.ActionListener {
            override fun onSuccess() {
                // Connection request accepted by Android OS.
                // State remains CONNECTING until Android fires WIFI_P2P_CONNECTION_CHANGED_ACTION.
            }

            override fun onFailure(reasonCode: Int) {
                connectingPeerAddress = null
                scope.launch {
                    val mappedNodeId = addressToNodeIdMap[peerAddress]
                    val existing = mappedNodeId?.let { meshNodeDao.getById(it) } ?: meshNodeDao.getById(peerAddress)
                    existing?.let {
                        meshNodeDao.upsert(it.copy(state = NodeState.DISCOVERED))
                    }
                    researchLogDao.insert(
                        ResearchLogEntity(
                            eventType = "CONNECTION_FAILED",
                            nodeId = mappedNodeId ?: peerAddress,
                            details = "connect() failed with reasonCode=$reasonCode"
                        )
                    )
                }
            }
        })

        return true
    }

    @SuppressLint("MissingPermission")
    fun disconnect() {
        if (!isSupported || p2pManager == null || channel == null || !hasDiscoveryPermission()) {
            return
        }

        p2pManager.removeGroup(channel, object : WifiP2pManager.ActionListener {
            override fun onSuccess() {
                scope.launch {
                    handleDisconnection()
                }
            }

            override fun onFailure(reasonCode: Int) {
                p2pManager.cancelConnect(channel, null)
                scope.launch {
                    handleDisconnection()
                }
            }
        })
    }

    @SuppressLint("MissingPermission")
    private fun requestConnectionInfo() {
        if (!isSupported || channel == null || !hasDiscoveryPermission()) return

        p2pManager?.requestConnectionInfo(channel) { info: WifiP2pInfo? ->
            if (info == null || !info.groupFormed) {
                return@requestConnectionInfo
            }

            _connectedInfo.value = info

            p2pManager.requestGroupInfo(channel) { group: WifiP2pGroup? ->
                scope.launch {
                    handleConnectionEstablished(info, group)
                }
            }
        }
    }

    suspend fun handleConnectionEstablished(info: WifiP2pInfo, group: WifiP2pGroup? = null) {
        val targetAddress = connectingPeerAddress
            ?: group?.let { g ->
                if (info.isGroupOwner) g.clientList.firstOrNull()?.deviceAddress
                else g.owner?.deviceAddress
            }
            ?: connectedPeerAddresses.firstOrNull()

        if (targetAddress.isNullOrBlank()) return

        group?.clientList?.forEach { client ->
            client.deviceAddress?.let { connectedPeerAddresses.add(it) }
        }
        group?.owner?.deviceAddress?.let { connectedPeerAddresses.add(it) }
        connectedPeerAddresses.add(targetAddress)
        connectingPeerAddress = null

        val mappedNodeId = addressToNodeIdMap[targetAddress]
        val existing = mappedNodeId?.let { meshNodeDao.getById(it) } ?: meshNodeDao.getById(targetAddress)
        val now = System.currentTimeMillis()

        val updated = updateNodeOnConnectionEstablished(
            existing = existing,
            targetAddress = targetAddress,
            isGroupOwner = info.isGroupOwner,
            timestamp = now,
            echoNetNodeId = mappedNodeId
        )

        meshNodeDao.upsert(updated)

        if (mappedNodeId != null && mappedNodeId != targetAddress) {
            meshNodeDao.deleteById(targetAddress)
        }

        val groupOwnerIp = info.groupOwnerAddress?.hostAddress ?: "unavailable"
        researchLogDao.insert(
            ResearchLogEntity(
                eventType = "CONNECTION_ESTABLISHED",
                nodeId = mappedNodeId ?: targetAddress,
                details = "Wi-Fi Direct P2P connection established: groupOwner=$groupOwnerIp isGroupOwner=${info.isGroupOwner}"
            )
        )

        // Initiate TCP application transport over Wi-Fi Direct
        if (info.isGroupOwner) {
            wifiDirectTransportManager.startServer()
        } else {
            info.groupOwnerAddress?.let { goAddress ->
                wifiDirectTransportManager.connectToServer(goAddress)
            }
        }
    }

    suspend fun handleDisconnection() {
        wifiDirectTransportManager.closeTransport()
        val target = connectedPeerAddresses.firstOrNull() ?: connectingPeerAddress
        connectingPeerAddress = null
        connectedPeerAddresses.clear()
        _connectedInfo.value = null

        if (!target.isNullOrBlank()) {
            val mappedNodeId = addressToNodeIdMap[target]
            val existing = mappedNodeId?.let { meshNodeDao.getById(it) } ?: meshNodeDao.getById(target)
            val updated = updateNodeOnDisconnection(existing, target)
            if (updated != null) {
                meshNodeDao.upsert(updated)
            }

            researchLogDao.insert(
                ResearchLogEntity(
                    eventType = "DISCONNECTED",
                    nodeId = mappedNodeId ?: target,
                    details = "Wi-Fi Direct connection disconnected/terminated"
                )
            )
        }
    }

    private fun registerReceiver() {
        if (isReceiverRegistered) return
        val filter = IntentFilter().apply {
            addAction(WifiP2pManager.WIFI_P2P_STATE_CHANGED_ACTION)
            addAction(WifiP2pManager.WIFI_P2P_PEERS_CHANGED_ACTION)
            addAction(WifiP2pManager.WIFI_P2P_CONNECTION_CHANGED_ACTION)
        }
        try {
            ContextCompat.registerReceiver(
                context,
                receiver,
                filter,
                ContextCompat.RECEIVER_NOT_EXPORTED
            )
            isReceiverRegistered = true
        } catch (_: Exception) {
        }
    }

    private fun unregisterReceiver() {
        if (!isReceiverRegistered) return
        try {
            context.unregisterReceiver(receiver)
        } catch (_: Exception) {
        }
        isReceiverRegistered = false
    }

    companion object {
        fun mapDeviceStatusToNodeState(status: Int): NodeState {
            return when (status) {
                WifiP2pDevice.AVAILABLE -> NodeState.DISCOVERED
                WifiP2pDevice.INVITED -> NodeState.CONNECTING
                WifiP2pDevice.CONNECTED -> NodeState.CONNECTED
                WifiP2pDevice.FAILED, WifiP2pDevice.UNAVAILABLE -> NodeState.OFFLINE
                else -> NodeState.DISCOVERED
            }
        }

        fun buildOrUpdateMeshNode(
            existing: MeshNodeEntity?,
            deviceAddress: String,
            deviceName: String?,
            deviceStatus: Int,
            timestamp: Long = System.currentTimeMillis(),
            echoNetNodeId: String? = null
        ): MeshNodeEntity {
            val resolvedId = echoNetNodeId ?: existing?.id ?: deviceAddress
            val resolvedName = if (!deviceName.isNullOrBlank()) {
                deviceName
            } else {
                "Peer-${deviceAddress.replace(":", "").takeLast(4).uppercase()}"
            }

            val nodeState = mapDeviceStatusToNodeState(deviceStatus)

            return if (existing != null) {
                existing.copy(
                    id = resolvedId,
                    name = resolvedName,
                    state = nodeState,
                    lastSeen = timestamp
                )
            } else {
                MeshNodeEntity(
                    id = resolvedId,
                    name = resolvedName,
                    distance = 0.0, // Real Wi-Fi Direct does not measure distance
                    signalStrength = 0, // Unmeasured
                    battery = 0, // Unmeasured
                    hopCount = 1, // 1-hop direct radio neighbor
                    role = NodeRole.ENDPOINT,
                    lastSeen = timestamp,
                    isGateway = false,
                    state = nodeState
                )
            }
        }

        fun updateNodeOnConnectionEstablished(
            existing: MeshNodeEntity?,
            targetAddress: String,
            isGroupOwner: Boolean,
            timestamp: Long = System.currentTimeMillis(),
            echoNetNodeId: String? = null
        ): MeshNodeEntity {
            val resolvedId = echoNetNodeId ?: existing?.id ?: targetAddress
            return if (existing != null) {
                existing.copy(
                    id = resolvedId,
                    state = NodeState.CONNECTED,
                    lastSeen = timestamp,
                    isGateway = if (!isGroupOwner) true else existing.isGateway,
                    role = if (!isGroupOwner) NodeRole.GATEWAY else existing.role
                )
            } else {
                MeshNodeEntity(
                    id = resolvedId,
                    name = "Peer-${targetAddress.replace(":", "").takeLast(4).uppercase()}",
                    distance = 0.0,
                    signalStrength = 0,
                    battery = 0,
                    hopCount = 1,
                    role = if (!isGroupOwner) NodeRole.GATEWAY else NodeRole.ENDPOINT,
                    lastSeen = timestamp,
                    isGateway = !isGroupOwner,
                    state = NodeState.CONNECTED
                )
            }
        }

        fun updateNodeOnDisconnection(
            existing: MeshNodeEntity?,
            targetAddress: String,
            fallbackState: NodeState = NodeState.DISCOVERED,
            timestamp: Long = System.currentTimeMillis()
        ): MeshNodeEntity? {
            return existing?.copy(
                state = fallbackState,
                lastSeen = timestamp
            )
        }
    }
}
