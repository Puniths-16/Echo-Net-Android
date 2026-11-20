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
import com.echonet.app.data.local.identity.PeerPairingStore
import com.echonet.app.data.local.identity.ResponderAuthManager
import com.echonet.app.data.model.NodeRole
import com.echonet.app.data.model.NodeState
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume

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
    private val responderAuthManager: ResponderAuthManager? = null,
    private val peerPairingStore: PeerPairingStore? = null
) {
    private data class PendingConnectRequest(
        val peerKey: String,
        val role: NodeRole,
        val requestedAt: Long = System.currentTimeMillis()
    )

    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())

    private val p2pManager: WifiP2pManager? =
        runCatching { context.getSystemService(Context.WIFI_P2P_SERVICE) as? WifiP2pManager }.getOrNull()

    private val channel: WifiP2pManager.Channel? =
        runCatching { p2pManager?.initialize(context, context.mainLooper, null) }.getOrNull()

    private val _isDiscovering = MutableStateFlow(false)
    val isDiscovering: StateFlow<Boolean> = _isDiscovering.asStateFlow()

    private val _connectedInfo = MutableStateFlow<WifiP2pInfo?>(null)
    val connectedInfo: StateFlow<WifiP2pInfo?> = _connectedInfo.asStateFlow()

    private val _connectionNotice = MutableSharedFlow<String>(extraBufferCapacity = 16)
    val connectionNotice: SharedFlow<String> = _connectionNotice.asSharedFlow()

    @Volatile
    private var connectingPeerAddress: String? = null
    @Volatile
    private var lastUserConnectIntentAtMs: Long = 0L
    @Volatile
    private var pendingConnectRequest: PendingConnectRequest? = null

    private var pendingConnectTimeoutJob: Job? = null
    private var discoveryPipelineJob: Job? = null
    private var autoReconnectJob: Job? = null

    val connectedPeerAddresses = ConcurrentHashMap.newKeySet<String>()
    val addressToNodeIdMap = ConcurrentHashMap<String, String>()
    private val nodeIdToP2pAddress = ConcurrentHashMap<String, String>()
    private val shortIdToP2pAddress = ConcurrentHashMap<String, String>()
    private val shortIdToNodeId = ConcurrentHashMap<String, String>()
    private val nameToP2pAddress = ConcurrentHashMap<String, String>()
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
        shortId?.takeIf { it.isNotBlank() }?.let { sid ->
            val upperSid = sid.uppercase()
            shortIdToP2pAddress[upperSid] = deviceAddress
            shortIdToNodeId[upperSid] = nodeId
        }
        displayName?.takeIf { !isPlaceholderName(it) }?.let { cleanName ->
            nameToP2pAddress[cleanName.trim().lowercase()] = deviceAddress
        }

        val prevMeta = verifiedP2pPeers[deviceAddress]
        verifiedP2pPeers[deviceAddress] = VerifiedEchoNetPeerMeta(
            nodeId = nodeId,
            shortId = shortId ?: prevMeta?.shortId,
            displayName = displayName?.takeIf { !isPlaceholderName(it) } ?: prevMeta?.displayName,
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
            val resolvedName = displayName?.takeIf { !isPlaceholderName(it) }
                ?: existingTarget?.name?.takeIf { !isPlaceholderName(it) }
                ?: mergedFromRow?.name?.takeIf { !isPlaceholderName(it) }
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

    fun getAddressForNodeId(nodeId: String): String? = resolveAddressForPeer(nodeId)

    fun resolveAddressForPeer(peerIdOrAddress: String): String? {
        if (MAC_ADDRESS_REGEX.matches(peerIdOrAddress.trim())) {
            return peerIdOrAddress.trim()
        }
        nodeIdToP2pAddress[peerIdOrAddress]?.let { return it }
        val upper = peerIdOrAddress.trim().uppercase()
        shortIdToP2pAddress[upper]?.let { return it }
        shortIdToNodeId[upper]?.let { mappedUuid ->
            nodeIdToP2pAddress[mappedUuid]?.let { return it }
        }
        addressToNodeIdMap.entries.firstOrNull { it.value == peerIdOrAddress }?.key?.let { return it }
        verifiedP2pPeers.entries.firstOrNull { (_, meta) ->
            meta.nodeId == peerIdOrAddress ||
                meta.shortId.equals(peerIdOrAddress, ignoreCase = true) ||
                (!meta.displayName.isNullOrBlank() && meta.displayName.equals(peerIdOrAddress, ignoreCase = true))
        }?.key?.let { return it }
        return nameToP2pAddress[peerIdOrAddress.trim().lowercase()]
    }

    fun getKnownNodeIds(): List<String> =
        (nodeIdToP2pAddress.keys + addressToNodeIdMap.values).distinct()

    fun wasLocalUserInitiator(): Boolean =
        (System.currentTimeMillis() - lastUserConnectIntentAtMs) <= USER_INITIATOR_WINDOW_MS

    fun clearLocalUserConnectIntent() {
        lastUserConnectIntentAtMs = 0L
    }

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
                    val p2pInfo: WifiP2pInfo? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        intent.getParcelableExtra(WifiP2pManager.EXTRA_WIFI_P2P_INFO, WifiP2pInfo::class.java)
                    } else {
                        @Suppress("DEPRECATION")
                        intent.getParcelableExtra(WifiP2pManager.EXTRA_WIFI_P2P_INFO)
                    }
                    @Suppress("DEPRECATION")
                    val networkInfo: NetworkInfo? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        intent.getParcelableExtra(WifiP2pManager.EXTRA_NETWORK_INFO, NetworkInfo::class.java)
                    } else {
                        @Suppress("DEPRECATION")
                        intent.getParcelableExtra(WifiP2pManager.EXTRA_NETWORK_INFO)
                    }

                    val isConnected = (p2pInfo?.groupFormed == true) || (networkInfo?.isConnected == true)
                    if (isConnected) {
                        requestConnectionInfo()
                    } else if (connectedPeerAddresses.isNotEmpty() || connectingPeerAddress != null) {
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

    private suspend fun awaitP2pAction(
        retriesOnBusy: Int = 2,
        block: (WifiP2pManager.ActionListener) -> Unit
    ): Int {
        var attempt = 0
        while (true) {
            val resultCode = withTimeoutOrNull(3000L) {
                suspendCancellableCoroutine<Int> { cont ->
                    block(object : WifiP2pManager.ActionListener {
                        override fun onSuccess() {
                            if (cont.isActive) cont.resume(-1)
                        }

                        override fun onFailure(reason: Int) {
                            if (cont.isActive) cont.resume(reason)
                        }
                    })
                }
            } ?: WifiP2pManager.ERROR

            if (resultCode == -1) return -1
            if (resultCode == WifiP2pManager.BUSY && attempt < retriesOnBusy) {
                attempt++
                delay(350L * attempt)
                continue
            }
            return resultCode
        }
    }

    @SuppressLint("MissingPermission")
    fun startDiscovery(): Boolean {
        if (!isSupported || !hasDiscoveryPermission()) {
            _isDiscovering.value = false
            return false
        }

        registerReceiver()
        discoveryPipelineJob?.cancel()
        discoveryPipelineJob = scope.launch {
            val localServiceOk = registerEchoNetDnsSdServiceSequential()
            val reqOk = setupDnsSdServiceDiscoverySequential()

            val peerReason = awaitP2pAction(retriesOnBusy = 2) { listener ->
                p2pManager?.discoverPeers(channel, listener)
            }
            if (peerReason == -1) {
                _isDiscovering.value = true
                researchLogDao.insert(
                    ResearchLogEntity(
                        eventType = "DISCOVERY_STARTED",
                        details = "Wi-Fi Direct sequential discovery active (localSvc=$localServiceOk req=$reqOk)"
                    )
                )
            } else {
                _isDiscovering.value = false
                researchLogDao.insert(
                    ResearchLogEntity(
                        eventType = "DISCOVERY_FAILED",
                        details = "discoverPeers failed reasonCode=$peerReason"
                    )
                )
            }

            val svcReason = awaitP2pAction(retriesOnBusy = 2) { listener ->
                p2pManager?.discoverServices(channel, listener)
            }
            if (svcReason != -1) {
                researchLogDao.insert(
                    ResearchLogEntity(
                        eventType = "DNSSD_DISCOVERY_WARNING",
                        details = "discoverServices returned reason=$svcReason; peer discovery active"
                    )
                )
            }

            // Periodic gentle DNS-SD refresh while scanning to catch peers whose TXT frames arrived late
            while (isActive && _isDiscovering.value) {
                delay(12_000L)
                if (!isActive || !_isDiscovering.value) break
                awaitP2pAction(retriesOnBusy = 1) { listener ->
                    p2pManager?.discoverServices(channel, listener)
                }
            }
        }

        return true
    }

    @SuppressLint("MissingPermission")
    fun refreshLocalServiceRegistration() {
        if (!isSupported || !hasDiscoveryPermission()) return
        scope.launch {
            registerEchoNetDnsSdServiceSequential()
        }
    }

    @SuppressLint("MissingPermission")
    private suspend fun registerEchoNetDnsSdServiceSequential(): Boolean {
        val manager = p2pManager ?: return false
        val ch = channel ?: return false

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
            awaitP2pAction(retriesOnBusy = 1) { listener ->
                manager.removeLocalService(ch, existing, listener)
            }
        }
        localServiceInfo = newServiceInfo

        val addResult = awaitP2pAction(retriesOnBusy = 2) { listener ->
            manager.addLocalService(ch, newServiceInfo, listener)
        }

        return if (addResult == -1) {
            researchLogDao.insert(
                ResearchLogEntity(
                    eventType = "DNSSD_SERVICE_REGISTERED",
                    nodeId = localId,
                    details = "Registered _echonet._tcp DNS-SD record name=$nodeName rescue=$isRescue"
                )
            )
            true
        } else {
            researchLogDao.insert(
                ResearchLogEntity(
                    eventType = "DNSSD_SERVICE_FAILED",
                    details = "addLocalService failed reason=$addResult"
                )
            )
            false
        }
    }

    @SuppressLint("MissingPermission")
    private suspend fun setupDnsSdServiceDiscoverySequential(): Boolean {
        val manager = p2pManager ?: return false
        val ch = channel ?: return false

        val txtListener = WifiP2pManager.DnsSdTxtRecordListener { fullDomain, txtRecord, srcDevice ->
            val addr = srcDevice?.deviceAddress ?: return@DnsSdTxtRecordListener
            val isEchoDomain = fullDomain.contains(SERVICE_TYPE, ignoreCase = true) ||
                fullDomain.contains(SERVICE_INSTANCE, ignoreCase = true)
            val isEchoApp = txtRecord["app"].equals("echonet", ignoreCase = true)
            if (!isEchoDomain && !isEchoApp) return@DnsSdTxtRecordListener

            val nid = txtRecord["nid"]?.takeIf { it.isNotBlank() && it != "unknown" }
            val sid = txtRecord["sid"]?.takeIf { it.isNotBlank() }
            // Strictly prefer TXT onboarding name; never treat OS hardware deviceName as ECHO-NET startup name
            val advertisedName = txtRecord["name"]?.trim()?.takeIf { it.isNotBlank() }
            val isRescue = txtRecord["rescue"] == "1"

            verifiedP2pPeers[addr] = VerifiedEchoNetPeerMeta(
                nodeId = nid,
                shortId = sid,
                displayName = advertisedName ?: verifiedP2pPeers[addr]?.displayName,
                isRescueTeam = isRescue
            )
            if (!sid.isNullOrBlank()) {
                shortIdToP2pAddress[sid.uppercase()] = addr
                if (nid != null) shortIdToNodeId[sid.uppercase()] = nid
            }
            if (!advertisedName.isNullOrBlank()) {
                nameToP2pAddress[advertisedName.lowercase()] = addr
            }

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

                maybeCompletePendingConnect(addr, nid, sid, advertisedName)
                maybeTriggerAutoReconnect(addr, nid, isRescue)
            }
        }

        val servListener = WifiP2pManager.DnsSdServiceResponseListener { instanceName, registrationType, srcDevice ->
            val addr = srcDevice?.deviceAddress ?: return@DnsSdServiceResponseListener
            if (registrationType.contains(SERVICE_TYPE, ignoreCase = true) ||
                instanceName.equals(SERVICE_INSTANCE, ignoreCase = true)
            ) {
                // Record verified ECHO-NET MAC without polluting displayName with OS hardware model name
                verifiedP2pPeers.putIfAbsent(
                    addr,
                    VerifiedEchoNetPeerMeta(displayName = null)
                )
            }
        }

        manager.setDnsSdResponseListeners(ch, servListener, txtListener)

        serviceRequest?.let { existingReq ->
            awaitP2pAction(retriesOnBusy = 1) { listener ->
                manager.removeServiceRequest(ch, existingReq, listener)
            }
        }
        val req = WifiP2pDnsSdServiceRequest.newInstance()
        serviceRequest = req
        val reqResult = awaitP2pAction(retriesOnBusy = 2) { listener ->
            manager.addServiceRequest(ch, req, listener)
        }
        return reqResult == -1
    }

    @SuppressLint("MissingPermission")
    fun stopDiscovery() {
        discoveryPipelineJob?.cancel()
        discoveryPipelineJob = null
        autoReconnectJob?.cancel()
        autoReconnectJob = null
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

            // Never use OS device.deviceName if we already know verified startup name or when DNS-SD service only responded
            val safeName = dnsMeta?.displayName
                ?: existing?.name?.takeIf { !isPlaceholderName(it) }
                ?: device.deviceName?.takeIf { dnsMeta == null && !isPlaceholderName(it) }

            val updated = buildOrUpdateMeshNode(
                existing = existing,
                deviceAddress = peerAddress,
                deviceName = safeName,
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

    private suspend fun maybeCompletePendingConnect(
        deviceAddress: String,
        nodeId: String?,
        shortId: String?,
        displayName: String?
    ) {
        val pending = pendingConnectRequest ?: return
        val existingNamedMatch = if (!displayName.isNullOrBlank()) {
            meshNodeDao.getById(pending.peerKey)?.name?.equals(displayName, ignoreCase = true) == true
        } else false

        val matches = pending.peerKey == deviceAddress ||
            (nodeId != null && pending.peerKey == nodeId) ||
            (shortId != null && pending.peerKey.equals(shortId, ignoreCase = true)) ||
            (!displayName.isNullOrBlank() && pending.peerKey.equals(displayName, ignoreCase = true)) ||
            existingNamedMatch

        if (matches) {
            pendingConnectRequest = null
            pendingConnectTimeoutJob?.cancel()
            pendingConnectTimeoutJob = null
            connect(deviceAddress, role = pending.role, isAutoReconnect = false)
        }
    }

    private suspend fun maybeTriggerAutoReconnect(
        deviceAddress: String,
        nodeId: String?,
        isRescueTeam: Boolean
    ) {
        val store = peerPairingStore ?: return
        val peerNodeId = nodeId ?: return
        if (!store.isPreviouslyPaired(peerNodeId) || store.isAutoReconnectSuppressed(peerNodeId)) {
            return
        }
        if (!_isDiscovering.value ||
            connectedPeerAddresses.isNotEmpty() ||
            connectingPeerAddress != null ||
            pendingConnectRequest != null
        ) {
            return
        }
        val existingNode = meshNodeDao.getById(peerNodeId)
        if (existingNode != null &&
            (existingNode.state == NodeState.CONNECTED || existingNode.state == NodeState.CONNECTING)
        ) {
            return
        }

        val localId = identityManager?.getDeviceId() ?: ""
        val delayMs = if (localId.isNotBlank() && localId < peerNodeId) 0L else 2500L
        autoReconnectJob?.cancel()
        autoReconnectJob = scope.launch {
            if (delayMs > 0L) delay(delayMs)
            if (!isActive || !_isDiscovering.value) return@launch
            if (connectedPeerAddresses.isNotEmpty() ||
                connectingPeerAddress != null ||
                pendingConnectRequest != null ||
                store.isAutoReconnectSuppressed(peerNodeId)
            ) {
                return@launch
            }
            val currentRow = meshNodeDao.getById(peerNodeId)
            if (currentRow?.state == NodeState.CONNECTED || currentRow?.state == NodeState.CONNECTING) {
                return@launch
            }
            val targetRole = currentRow?.role ?: if (isRescueTeam) NodeRole.RELAY else NodeRole.ENDPOINT
            _connectionNotice.tryEmit("Auto-reconnecting to paired device ${currentRow?.name ?: peerNodeId.take(8)}...")
            connect(deviceAddress, role = targetRole, isAutoReconnect = true)
        }
    }

    /**
     * Initiates Wi-Fi Direct connection using hardware MAC, ECHO-NET UUID, BLE shortId, or peer name.
     * Automatically queues a 20s pending DNS-SD match if the peer was only discovered via BLE so far.
     */
    @SuppressLint("MissingPermission")
    fun connect(
        peerIdOrAddress: String,
        role: NodeRole = NodeRole.ENDPOINT,
        isAutoReconnect: Boolean = false
    ): Boolean {
        if (!isSupported || !hasDiscoveryPermission() || p2pManager == null || channel == null) {
            return false
        }

        registerReceiver()
        lastUserConnectIntentAtMs = System.currentTimeMillis()
        if (!isAutoReconnect) {
            peerPairingStore?.clearManualDisconnect(peerIdOrAddress)
            addressToNodeIdMap[peerIdOrAddress]?.let { peerPairingStore?.clearManualDisconnect(it) }
            shortIdToNodeId[peerIdOrAddress.uppercase()]?.let { peerPairingStore?.clearManualDisconnect(it) }
        }

        var resolvedMac = resolveAddressForPeer(peerIdOrAddress)

        if (resolvedMac == null) {
            if (isAutoReconnect) return false
            // Peer discovered via BLE ahead of Wi-Fi Direct DNS-SD: queue pending connect and refresh P2P
            scope.launch {
                val nodeByKey = meshNodeDao.getById(peerIdOrAddress)
                val byNameMac = nodeByKey?.name?.let { nameToP2pAddress[it.trim().lowercase()] }
                if (byNameMac != null) {
                    connect(byNameMac, role, isAutoReconnect)
                    return@launch
                }

                pendingConnectRequest = PendingConnectRequest(peerIdOrAddress, role)
                nodeByKey?.let {
                    meshNodeDao.upsert(it.copy(state = NodeState.CONNECTING))
                }
                _connectionNotice.tryEmit("Resolving Wi-Fi Direct peer...")

                if (!_isDiscovering.value) {
                    startDiscovery()
                } else {
                    awaitP2pAction(retriesOnBusy = 1) { listener ->
                        p2pManager.discoverPeers(channel, listener)
                    }
                    awaitP2pAction(retriesOnBusy = 1) { listener ->
                        p2pManager.discoverServices(channel, listener)
                    }
                }

                pendingConnectTimeoutJob?.cancel()
                pendingConnectTimeoutJob = scope.launch {
                    delay(PENDING_CONNECT_TIMEOUT_MS)
                    val timedOut = pendingConnectRequest
                    if (timedOut != null && timedOut.peerKey == peerIdOrAddress) {
                        pendingConnectRequest = null
                        connectingPeerAddress = null
                        meshNodeDao.getById(peerIdOrAddress)?.let { row ->
                            meshNodeDao.upsert(row.copy(state = NodeState.DISCOVERED))
                        }
                        _connectionNotice.tryEmit("Peer Wi-Fi Direct radio not found. Ensure Wi-Fi & Location are ON.")
                    }
                }
            }
            return true
        }

        val targetMac = resolvedMac!!
        pendingConnectRequest = null
        pendingConnectTimeoutJob?.cancel()
        pendingConnectTimeoutJob = null
        connectingPeerAddress = targetMac

        scope.launch {
            val mappedNodeId = addressToNodeIdMap[targetMac]
                ?: peerIdOrAddress.takeIf { it != targetMac }
            val existing = mappedNodeId?.let { meshNodeDao.getById(it) }
                ?: meshNodeDao.getById(targetMac)
            existing?.let {
                meshNodeDao.upsert(it.copy(state = NodeState.CONNECTING))
            }
            researchLogDao.insert(
                ResearchLogEntity(
                    eventType = "CONNECTION_REQUESTED",
                    nodeId = mappedNodeId ?: targetMac,
                    details = "Requested Wi-Fi Direct connection to mac=$targetMac (input=$peerIdOrAddress) role=$role auto=$isAutoReconnect"
                )
            )

            val localId = identityManager?.getDeviceId() ?: ""
            val remoteId = mappedNodeId ?: ""
            val goIntent = when {
                role == NodeRole.RELAY || role == NodeRole.GATEWAY -> 14
                localId.isNotBlank() && remoteId.isNotBlank() && localId < remoteId -> 8
                else -> 3
            }

            val config = WifiP2pConfig().apply {
                deviceAddress = targetMac
                wps.setup = WpsInfo.PBC
                groupOwnerIntent = goIntent
            }

            val connectResult = awaitP2pAction(retriesOnBusy = 1) { listener ->
                p2pManager.connect(channel, config, listener)
            }
            if (connectResult != -1) {
                connectingPeerAddress = null
                existing?.let {
                    meshNodeDao.upsert(it.copy(state = NodeState.DISCOVERED))
                }
                _connectionNotice.tryEmit("Wi-Fi Direct connect failed (code=$connectResult)")
                researchLogDao.insert(
                    ResearchLogEntity(
                        eventType = "CONNECTION_FAILED",
                        nodeId = mappedNodeId ?: targetMac,
                        details = "connect() to $targetMac failed with reasonCode=$connectResult"
                    )
                )
            }
        }

        return true
    }

    @SuppressLint("MissingPermission")
    fun disconnect() {
        pendingConnectRequest = null
        pendingConnectTimeoutJob?.cancel()
        pendingConnectTimeoutJob = null
        autoReconnectJob?.cancel()
        autoReconnectJob = null
        lastUserConnectIntentAtMs = 0L

        if (!isSupported || p2pManager == null || channel == null || !hasDiscoveryPermission()) {
            scope.launch { handleDisconnection() }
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

        // When consent gate is active (peerPairingStore != null), hold NodeState.CONNECTING until CONNECT_ACCEPT + HELLO completes
        val baseUpdated = updateNodeOnConnectionEstablished(
            existing = existing,
            targetAddress = targetAddress,
            isGroupOwner = info.isGroupOwner,
            timestamp = now,
            echoNetNodeId = mappedNodeId,
            isRescueTeam = dnsMeta?.isRescueTeam == true
        )
        val updated = if (peerPairingStore != null) {
            baseUpdated.copy(state = NodeState.CONNECTING)
        } else {
            baseUpdated
        }

        meshNodeDao.upsert(updated)

        if (mappedNodeId != null && mappedNodeId != targetAddress) {
            meshNodeDao.deleteById(targetAddress)
        }

        val groupOwnerIp = info.groupOwnerAddress?.hostAddress ?: "unavailable"
        researchLogDao.insert(
            ResearchLogEntity(
                eventType = "CONNECTION_ESTABLISHED",
                nodeId = mappedNodeId ?: targetAddress,
                details = "Wi-Fi Direct P2P link formed: groupOwner=$groupOwnerIp isGroupOwner=${info.isGroupOwner}"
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

    suspend fun markPeerConnectedAfterApproval(
        nodeId: String?,
        peerAddress: String? = null,
        displayName: String? = null,
        isRescueTeam: Boolean = false
    ) {
        val targetId = nodeId ?: peerAddress?.let { addressToNodeIdMap[it] } ?: peerAddress ?: return
        val mac = peerAddress ?: resolveAddressForPeer(targetId)
        if (!mac.isNullOrBlank()) {
            connectedPeerAddresses.add(mac)
            addressToNodeIdMap[mac] = targetId
            nodeIdToP2pAddress[targetId] = mac
        }
        val existing = meshNodeDao.getById(targetId)
            ?: mac?.let { meshNodeDao.getById(it) }
        val resolvedName = displayName?.takeIf { !isPlaceholderName(it) }
            ?: existing?.name?.takeIf { !isPlaceholderName(it) }
            ?: "ECHO-${targetId.take(8).uppercase()}"
        val caps = buildList {
            add("WIFI_DIRECT")
            if (isRescueTeam) add("RESCUE_TEAM")
        }
        val entity = (existing ?: MeshNodeEntity(id = targetId, name = resolvedName)).copy(
            id = targetId,
            name = resolvedName,
            state = NodeState.CONNECTED,
            lastSeen = System.currentTimeMillis(),
            capabilities = (existing?.capabilities.orEmpty() + caps).distinct()
        )
        meshNodeDao.upsert(entity)
        if (!mac.isNullOrBlank() && mac != targetId) {
            meshNodeDao.deleteById(mac)
        }
    }

    suspend fun resetPeerToDiscoveredOnReject(
        nodeId: String?,
        peerAddress: String? = null
    ) {
        val targetId = nodeId ?: peerAddress?.let { addressToNodeIdMap[it] } ?: peerAddress
        if (!targetId.isNullOrBlank()) {
            meshNodeDao.getById(targetId)?.let { row ->
                meshNodeDao.upsert(row.copy(state = NodeState.DISCOVERED, lastSeen = System.currentTimeMillis()))
            }
        }
        if (!peerAddress.isNullOrBlank()) {
            meshNodeDao.getById(peerAddress)?.let { row ->
                meshNodeDao.upsert(row.copy(state = NodeState.DISCOVERED, lastSeen = System.currentTimeMillis()))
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
        const val PENDING_CONNECT_TIMEOUT_MS = 20_000L
        const val USER_INITIATOR_WINDOW_MS = 45_000L
        private val MAC_ADDRESS_REGEX = Regex("^([0-9A-Fa-f]{2}:){5}[0-9A-Fa-f]{2}$")

        fun isPlaceholderName(name: String?): Boolean {
            if (name.isNullOrBlank()) return true
            return name.startsWith("Peer-") || name.startsWith("ECHO-") || name.startsWith("Node-")
        }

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
