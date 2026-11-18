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
import android.net.wifi.p2p.nsd.WifiP2pDnsSdServiceInfo
import android.net.wifi.p2p.nsd.WifiP2pDnsSdServiceRequest
import android.os.Build
import androidx.core.content.ContextCompat
import com.echonet.app.data.local.db.dao.MeshNodeDao
import com.echonet.app.data.local.db.dao.ResearchLogDao
import com.echonet.app.data.local.db.entity.MeshNodeEntity
import com.echonet.app.data.local.db.entity.ResearchLogEntity
import com.echonet.app.data.local.identity.IdentityManager
import com.echonet.app.data.local.identity.ResponderAuthManager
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
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Metadata extracted from a peer's ECHO-NET Wi-Fi Direct DNS-SD service record.
 */
data class VerifiedEchoNetPeerMeta(
    val nodeId: String? = null,
    val shortId: String? = null,
    val displayName: String? = null,
    val isRescueTeam: Boolean = false
)

/**
 * Manages real Wi-Fi Direct (P2P) peer discovery, DNS-SD `_echonet._tcp` filtering,
 * and connection establishment.
 * Only verified ECHO-NET peers (matching `_echonet._tcp` DNS-SD, registered cryptographic identity,
 * or active session) are persisted into `mesh_nodes`.
 */
@Singleton
class WifiDirectDiscoveryManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val meshNodeDao: MeshNodeDao,
    private val researchLogDao: ResearchLogDao,
    private val wifiDirectTransportManager: WifiDirectTransportManager,
    private val identityManager: IdentityManager? = null,
    private val responderAuthManager: ResponderAuthManager? = null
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
    val connectedPeerAddresses = ConcurrentHashMap.newKeySet<String>()
    val addressToNodeIdMap = ConcurrentHashMap<String, String>()
    private val nodeIdToP2pAddress = ConcurrentHashMap<String, String>()
    private val verifiedP2pPeers = ConcurrentHashMap<String, VerifiedEchoNetPeerMeta>()

    private var localServiceInfo: WifiP2pDnsSdServiceInfo? = null
    private var serviceRequest: WifiP2pDnsSdServiceRequest? = null

    /**
     * Records a mapping between hardware deviceAddress (MAC) and cryptographic echoNetNodeId (UUID).
     * Also reconciles any temporary BLE shortId row and removes orphaned hardware-MAC rows.
     */
    suspend fun recordPeerNodeId(
        deviceAddress: String,
        nodeId: String,
        shortId: String? = null,
        isRescueTeam: Boolean = false,
        displayName: String? = null
    ) {
        if (deviceAddress.isBlank() || nodeId.isBlank()) return
        addressToNodeIdMap[deviceAddress] = nodeId
        nodeIdToP2pAddress[nodeId] = deviceAddress

        val prevMeta = verifiedP2pPeers[deviceAddress]
        verifiedP2pPeers[deviceAddress] = VerifiedEchoNetPeerMeta(
            nodeId = nodeId,
            shortId = shortId ?: prevMeta?.shortId,
            displayName = displayName ?: prevMeta?.displayName,
            isRescueTeam = isRescueTeam || (prevMeta?.isRescueTeam == true)
        )

        val candidatesToMerge = listOfNotNull(
            deviceAddress.takeIf { it != nodeId },
            shortId?.takeIf { it.isNotBlank() && it != nodeId && it != deviceAddress }
        )

        var mergedFromRow: MeshNodeEntity? = null
        for (orphanId in candidatesToMerge) {
            val oldRow = meshNodeDao.getById(orphanId)
            if (oldRow != null) {
                if (mergedFromRow == null) {
                    mergedFromRow = oldRow
                } else {
                    mergedFromRow = mergedFromRow.copy(
                        lastSeen = maxOf(mergedFromRow.lastSeen, oldRow.lastSeen),
                        signalStrength = if (oldRow.signalStrength != 0) oldRow.signalStrength else mergedFromRow.signalStrength,
                        capabilities = (mergedFromRow.capabilities + oldRow.capabilities).distinct()
                    )
                }
                meshNodeDao.deleteById(orphanId)
            }
        }

        val existingTarget = meshNodeDao.getById(nodeId)
        val extraCaps = buildList {
            add("WIFI_DIRECT")
            if (isRescueTeam) add("RESCUE_TEAM")
        }

        if (mergedFromRow != null || existingTarget != null) {
            val base = existingTarget ?: mergedFromRow!!.copy(id = nodeId)
            val resolvedName = displayName?.takeIf { it.isNotBlank() }
                ?: existingTarget?.name?.takeIf { !it.startsWith("Peer-") && !it.startsWith("ECHO-") }
                ?: mergedFromRow?.name?.takeIf { !it.startsWith("Peer-") && !it.startsWith("ECHO-") }
                ?: base.name

            val reconciled = base.copy(
                id = nodeId,
                name = resolvedName,
                lastSeen = maxOf(base.lastSeen, mergedFromRow?.lastSeen ?: 0L),
                signalStrength = if (base.signalStrength != 0) base.signalStrength else (mergedFromRow?.signalStrength ?: 0),
                state = when {
                    mergedFromRow?.state == NodeState.CONNECTED || base.state == NodeState.CONNECTED -> NodeState.CONNECTED
                    mergedFromRow?.state == NodeState.CONNECTING || base.state == NodeState.CONNECTING -> NodeState.CONNECTING
                    else -> base.state
                },
                role = if (mergedFromRow != null && mergedFromRow.role != NodeRole.ENDPOINT) mergedFromRow.role else base.role,
                isGateway = base.isGateway || (mergedFromRow?.isGateway == true),
                capabilities = (base.capabilities + (mergedFromRow?.capabilities ?: emptyList()) + extraCaps).distinct()
            )
            meshNodeDao.upsert(reconciled)

            if (mergedFromRow != null) {
                researchLogDao.insert(
                    ResearchLogEntity(
                        eventType = "NODE_RECONCILED",
                        nodeId = nodeId,
                        details = "Reconciled peer address $deviceAddress / shortId=$shortId to node ID $nodeId"
                    )
                )
            }
        }
    }

    fun registerNodeIdMapping(deviceAddress: String, nodeId: String) {
        addressToNodeIdMap[deviceAddress] = nodeId
        nodeIdToP2pAddress[nodeId] = deviceAddress
        scope.launch {
            recordPeerNodeId(deviceAddress, nodeId)
        }
    }

    fun getNodeIdForAddress(deviceAddress: String): String? = addressToNodeIdMap[deviceAddress]

    fun getAddressForNodeId(nodeId: String): String? =
        nodeIdToP2pAddress[nodeId] ?: addressToNodeIdMap.entries.firstOrNull { it.value == nodeId }?.key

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
        registerEchoNetDnsSdService()
        setupDnsSdServiceDiscovery()

        p2pManager?.discoverServices(channel, object : WifiP2pManager.ActionListener {
            override fun onSuccess() {
                // DNS-SD service discovery active alongside peer discovery
            }

            override fun onFailure(reason: Int) {
                scope.launch {
                    researchLogDao.insert(
                        ResearchLogEntity(
                            eventType = "DNSSD_DISCOVERY_WARNING",
                            details = "discoverServices returned reason=$reason; peer discovery remains active"
                        )
                    )
                }
            }
        })

        p2pManager?.discoverPeers(channel, object : WifiP2pManager.ActionListener {
            override fun onSuccess() {
                _isDiscovering.value = true
                scope.launch {
                    researchLogDao.insert(
                        ResearchLogEntity(
                            eventType = "DISCOVERY_STARTED",
                            details = "Wi-Fi Direct ECHO-NET filtered discovery initiated"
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
    fun refreshLocalServiceRegistration() {
        if (!isSupported || !hasDiscoveryPermission()) return
        registerEchoNetDnsSdService()
    }

    @SuppressLint("MissingPermission")
    private fun registerEchoNetDnsSdService() {
        val manager = p2pManager ?: return
        val ch = channel ?: return

        scope.launch {
            val localId = identityManager?.getDeviceId() ?: ""
            val shortId = identityManager?.getShortId() ?: ""
            val nodeName = identityManager?.getNodeName()?.take(24) ?: "ECHO-NODE"
            val isRescue = responderAuthManager?.isVerifiedRescueTeam() == true

            val txtRecord = mutableMapOf(
                "app" to "echonet",
                "v" to "1",
                "nid" to localId,
                "sid" to shortId,
                "name" to nodeName,
                "rescue" to if (isRescue) "1" else "0"
            )

            val newServiceInfo = WifiP2pDnsSdServiceInfo.newInstance(
                SERVICE_INSTANCE,
                SERVICE_TYPE,
                txtRecord
            )

            localServiceInfo?.let { existing ->
                try {
                    manager.removeLocalService(ch, existing, null)
                } catch (_: Exception) {}
            }
            localServiceInfo = newServiceInfo

            manager.addLocalService(ch, newServiceInfo, object : WifiP2pManager.ActionListener {
                override fun onSuccess() {
                    scope.launch {
                        researchLogDao.insert(
                            ResearchLogEntity(
                                eventType = "DNSSD_SERVICE_REGISTERED",
                                nodeId = localId,
                                details = "Registered _echonet._tcp DNS-SD record rescue=$isRescue"
                            )
                        )
                    }
                }

                override fun onFailure(reason: Int) {
                    scope.launch {
                        researchLogDao.insert(
                            ResearchLogEntity(
                                eventType = "DNSSD_SERVICE_FAILED",
                                details = "addLocalService failed reason=$reason"
                            )
                        )
                    }
                }
            })
        }
    }

    @SuppressLint("MissingPermission")
    private fun setupDnsSdServiceDiscovery() {
        val manager = p2pManager ?: return
        val ch = channel ?: return

        val txtListener = WifiP2pManager.DnsSdTxtRecordListener { fullDomain, txtRecord, srcDevice ->
            val addr = srcDevice?.deviceAddress ?: return@DnsSdTxtRecordListener
            val isEchoDomain = fullDomain.contains(SERVICE_TYPE, ignoreCase = true) ||
                fullDomain.contains(SERVICE_INSTANCE, ignoreCase = true)
            val isEchoApp = txtRecord["app"].equals("echonet", ignoreCase = true)
            if (!isEchoDomain && !isEchoApp) return@DnsSdTxtRecordListener

            val nid = txtRecord["nid"]?.takeIf { it.isNotBlank() && it != "unknown" }
            val sid = txtRecord["sid"]?.takeIf { it.isNotBlank() }
            val advertisedName = txtRecord["name"]?.takeIf { it.isNotBlank() }
                ?: srcDevice.deviceName?.takeIf { it.isNotBlank() }
            val isRescue = txtRecord["rescue"] == "1"

            verifiedP2pPeers[addr] = VerifiedEchoNetPeerMeta(
                nodeId = nid,
                shortId = sid,
                displayName = advertisedName,
                isRescueTeam = isRescue
            )

            scope.launch {
                if (nid != null) {
                    recordPeerNodeId(
                        deviceAddress = addr,
                        nodeId = nid,
                        shortId = sid,
                        isRescueTeam = isRescue,
                        displayName = advertisedName
                    )
                } else {
                    val existing = meshNodeDao.getById(addr)
                    val updated = buildOrUpdateMeshNode(
                        existing = existing,
                        deviceAddress = addr,
                        deviceName = advertisedName,
                        deviceStatus = srcDevice.status,
                        timestamp = System.currentTimeMillis(),
                        echoNetNodeId = null,
                        isRescueTeam = isRescue
                    )
                    meshNodeDao.upsert(updated)
                }
            }
        }

        val servListener = WifiP2pManager.DnsSdServiceResponseListener { instanceName, registrationType, srcDevice ->
            val addr = srcDevice?.deviceAddress ?: return@DnsSdServiceResponseListener
            if (registrationType.contains(SERVICE_TYPE, ignoreCase = true) ||
                instanceName.equals(SERVICE_INSTANCE, ignoreCase = true)
            ) {
                verifiedP2pPeers.putIfAbsent(
                    addr,
                    VerifiedEchoNetPeerMeta(displayName = srcDevice.deviceName)
                )
            }
        }

        manager.setDnsSdResponseListeners(ch, servListener, txtListener)

        serviceRequest?.let { existingReq ->
            try {
                manager.removeServiceRequest(ch, existingReq, null)
            } catch (_: Exception) {}
        }
        val req = WifiP2pDnsSdServiceRequest.newInstance()
        serviceRequest = req
        manager.addServiceRequest(ch, req, null)
    }

    @SuppressLint("MissingPermission")
    fun stopDiscovery() {
        if (isSupported && hasDiscoveryPermission()) {
            p2pManager?.stopPeerDiscovery(channel, null)
            serviceRequest?.let { req ->
                try { p2pManager?.removeServiceRequest(channel, req, null) } catch (_: Exception) {}
                serviceRequest = null
            }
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

    /**
     * Filters discovered Wi-Fi P2P devices so only ECHO-NET peers verified via
     * DNS-SD (`_echonet._tcp`), existing cryptographic ID mapping, or active connection are recorded.
     */
    suspend fun handleDiscoveredDevices(devices: Collection<WifiP2pDevice>) {
        val now = System.currentTimeMillis()
        for (device in devices) {
            val peerAddress = device.deviceAddress
            if (peerAddress.isNullOrBlank()) continue

            val dnsMeta = verifiedP2pPeers[peerAddress]
            val mappedNodeId = addressToNodeIdMap[peerAddress] ?: dnsMeta?.nodeId
            val isActiveOrMapped = mappedNodeId != null ||
                dnsMeta != null ||
                connectedPeerAddresses.contains(peerAddress) ||
                peerAddress == connectingPeerAddress

            if (!isActiveOrMapped) {
                researchLogDao.insert(
                    ResearchLogEntity(
                        eventType = "NON_ECHONET_PEER_FILTERED",
                        nodeId = peerAddress,
                        details = "Ignored unverified non-ECHO-NET Wi-Fi Direct peer $peerAddress (${device.deviceName})"
                    )
                )
                continue
            }

            if (mappedNodeId != null) {
                nodeIdToP2pAddress[mappedNodeId] = peerAddress
            }

            val existing = mappedNodeId?.let { meshNodeDao.getById(it) } ?: meshNodeDao.getById(peerAddress)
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
                deviceName = dnsMeta?.displayName ?: device.deviceName,
                deviceStatus = effectiveStatus,
                timestamp = now,
                echoNetNodeId = mappedNodeId,
                isRescueTeam = dnsMeta?.isRescueTeam == true
            )

            meshNodeDao.upsert(updated)

            if (mappedNodeId != null && mappedNodeId != peerAddress) {
                meshNodeDao.deleteById(peerAddress)
            }
            dnsMeta?.shortId?.let { sid ->
                if (sid != updated.id) {
                    meshNodeDao.deleteById(sid)
                }
            }

            researchLogDao.insert(
                ResearchLogEntity(
                    eventType = "DISCOVERY",
                    timestamp = now,
                    nodeId = updated.id,
                    details = "Verified ECHO-NET peer address=$peerAddress nodeId=${updated.id} name=${updated.name} rescue=${dnsMeta?.isRescueTeam == true} state=${updated.state.name}"
                )
            )
        }
    }

    /**
     * Initiates Wi-Fi Direct connection using either a hardware P2P MAC address or an ECHO-NET UUID
     * (automatically resolved via `nodeIdToP2pAddress` / `addressToNodeIdMap`).
     */
    @SuppressLint("MissingPermission")
    fun connect(peerIdOrAddress: String, role: NodeRole = NodeRole.ENDPOINT): Boolean {
        if (!isSupported || !hasDiscoveryPermission() || p2pManager == null || channel == null) {
            return false
        }

        val resolvedMac = getAddressForNodeId(peerIdOrAddress) ?: peerIdOrAddress
        registerReceiver()
        connectingPeerAddress = resolvedMac

        scope.launch {
            val mappedNodeId = addressToNodeIdMap[resolvedMac]
                ?: peerIdOrAddress.takeIf { it != resolvedMac }
            val existing = mappedNodeId?.let { meshNodeDao.getById(it) }
                ?: meshNodeDao.getById(resolvedMac)
            existing?.let {
                meshNodeDao.upsert(it.copy(state = NodeState.CONNECTING))
            }
            researchLogDao.insert(
                ResearchLogEntity(
                    eventType = "CONNECTION_REQUESTED",
                    nodeId = mappedNodeId ?: resolvedMac,
                    details = "Requested Wi-Fi Direct connection to mac=$resolvedMac (input=$peerIdOrAddress) role=$role"
                )
            )
        }

        val config = WifiP2pConfig().apply {
            deviceAddress = resolvedMac
            wps.setup = WpsInfo.PBC
            groupOwnerIntent = if (role == NodeRole.RELAY || role == NodeRole.GATEWAY) 15 else 1
        }

        p2pManager.connect(channel, config, object : WifiP2pManager.ActionListener {
            override fun onSuccess() {
                // State remains CONNECTING until WIFI_P2P_CONNECTION_CHANGED_ACTION
            }

            override fun onFailure(reasonCode: Int) {
                connectingPeerAddress = null
                scope.launch {
                    val mappedNodeId = addressToNodeIdMap[resolvedMac]
                    val existing = mappedNodeId?.let { meshNodeDao.getById(it) }
                        ?: meshNodeDao.getById(resolvedMac)
                    existing?.let {
                        meshNodeDao.upsert(it.copy(state = NodeState.DISCOVERED))
                    }
                    researchLogDao.insert(
                        ResearchLogEntity(
                            eventType = "CONNECTION_FAILED",
                            nodeId = mappedNodeId ?: resolvedMac,
                            details = "connect() to $resolvedMac failed with reasonCode=$reasonCode"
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

        val dnsMeta = verifiedP2pPeers[targetAddress]
        val mappedNodeId = addressToNodeIdMap[targetAddress] ?: dnsMeta?.nodeId
        if (mappedNodeId != null) {
            nodeIdToP2pAddress[mappedNodeId] = targetAddress
        }
        val existing = mappedNodeId?.let { meshNodeDao.getById(it) } ?: meshNodeDao.getById(targetAddress)
        val now = System.currentTimeMillis()

        val updated = updateNodeOnConnectionEstablished(
            existing = existing,
            targetAddress = targetAddress,
            isGroupOwner = info.isGroupOwner,
            timestamp = now,
            echoNetNodeId = mappedNodeId,
            isRescueTeam = dnsMeta?.isRescueTeam == true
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
        val targets = connectedPeerAddresses.toList() + listOfNotNull(connectingPeerAddress)
        connectingPeerAddress = null
        connectedPeerAddresses.clear()
        _connectedInfo.value = null

        for (target in targets.distinct()) {
            if (target.isBlank()) continue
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
        const val SERVICE_INSTANCE = "_echonet"
        const val SERVICE_TYPE = "_echonet._tcp"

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
            echoNetNodeId: String? = null,
            isRescueTeam: Boolean = false
        ): MeshNodeEntity {
            val resolvedId = echoNetNodeId ?: existing?.id ?: deviceAddress
            val resolvedName = if (!deviceName.isNullOrBlank()) {
                deviceName
            } else {
                existing?.name ?: "Peer-${deviceAddress.replace(":", "").takeLast(4).uppercase()}"
            }

            val nodeState = mapDeviceStatusToNodeState(deviceStatus)
            val newCaps = buildList {
                add("WIFI_DIRECT")
                if (isRescueTeam) add("RESCUE_TEAM")
            }

            return if (existing != null) {
                existing.copy(
                    id = resolvedId,
                    name = resolvedName,
                    state = nodeState,
                    lastSeen = timestamp,
                    capabilities = (existing.capabilities + newCaps).distinct()
                )
            } else {
                MeshNodeEntity(
                    id = resolvedId,
                    name = resolvedName,
                    distance = 0.0,
                    signalStrength = 0,
                    battery = 0,
                    hopCount = 1,
                    role = NodeRole.ENDPOINT,
                    lastSeen = timestamp,
                    isGateway = false,
                    capabilities = newCaps,
                    state = nodeState
                )
            }
        }

        fun updateNodeOnConnectionEstablished(
            existing: MeshNodeEntity?,
            targetAddress: String,
            isGroupOwner: Boolean,
            timestamp: Long = System.currentTimeMillis(),
            echoNetNodeId: String? = null,
            isRescueTeam: Boolean = false
        ): MeshNodeEntity {
            val resolvedId = echoNetNodeId ?: existing?.id ?: targetAddress
            val newCaps = buildList {
                add("WIFI_DIRECT")
                if (isRescueTeam) add("RESCUE_TEAM")
            }
            return if (existing != null) {
                existing.copy(
                    id = resolvedId,
                    state = NodeState.CONNECTED,
                    lastSeen = timestamp,
                    isGateway = if (!isGroupOwner) true else existing.isGateway,
                    role = if (!isGroupOwner) NodeRole.GATEWAY else existing.role,
                    capabilities = (existing.capabilities + newCaps).distinct()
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
                    capabilities = newCaps,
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
