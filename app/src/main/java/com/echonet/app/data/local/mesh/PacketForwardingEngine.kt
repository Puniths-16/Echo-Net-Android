package com.echonet.app.data.local.mesh

import com.echonet.app.data.local.db.dao.DTNPacketDao
import com.echonet.app.data.local.db.dao.ForwardingEventDao
import com.echonet.app.data.local.db.dao.MeshNodeDao
import com.echonet.app.data.local.db.dao.MessageDao
import com.echonet.app.data.local.db.dao.PeerIdentityDao
import com.echonet.app.data.local.db.dao.ResearchLogDao
import com.echonet.app.data.local.db.dao.ThreadDao
import com.echonet.app.data.local.db.entity.DTNPacketEntity
import com.echonet.app.data.local.db.entity.ForwardingEventEntity
import com.echonet.app.data.local.db.entity.MessageEntity
import com.echonet.app.data.local.db.entity.PeerIdentityEntity
import com.echonet.app.data.local.db.entity.ResearchLogEntity
import com.echonet.app.data.local.db.entity.ThreadEntity
import com.echonet.app.data.local.db.entity.toEntity
import com.echonet.app.data.local.identity.IdentityManager
import com.echonet.app.data.local.identity.PeerPairingStore
import com.echonet.app.data.local.identity.ResponderAuthManager
import com.echonet.app.data.model.DTNPacket
import com.echonet.app.data.model.MessageStatus
import com.echonet.app.data.model.MessageType
import com.echonet.app.data.model.NodeState
import com.echonet.app.data.model.PacketStatus
import com.echonet.app.data.model.Priority
import com.echonet.app.data.model.TrustState
import com.google.gson.Gson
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
import kotlinx.coroutines.launch
import java.util.Base64
import java.util.Collections
import java.util.LinkedHashSet
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Payload data class for out-of-band HELLO identity exchange.
 */
data class HelloPayload(
    val nodeName: String,
    val publicKey: String, // Base64 encoded secp256r1 public key
    val capabilities: List<String> = listOf("WIFI_DIRECT", "BLE"),
    val deviceAddress: String? = null,
    val shortId: String? = null,
    val isRescueTeam: Boolean = false,
    val responderLabel: String? = null
)

/**
 * Structured wire payload for persistent chat messages.
 */
data class ChatPayload(
    val messageId: String,
    val threadId: String,
    val senderName: String,
    val content: String,
    val messageType: MessageType = MessageType.TEXT,
    val timestamp: Long = System.currentTimeMillis()
)

/**
 * Structured wire payload for end-to-end delivery acknowledgements.
 */
data class AckPayload(
    val originalPacketId: String,
    val originalSenderId: String = "",
    val acknowledgedAt: Long = System.currentTimeMillis(),
    val responderNodeId: String = "",
    val responderName: String = "",
    val responderPublicKey: String = "",
    val responderCredentialType: String = "",
    val responderSignature: String = ""
)

/**
 * Structured wire payload for emergency distress broadcasts.
 */
data class SosPayload(
    val category: String,
    val timestamp: Long = System.currentTimeMillis(),
    val latitude: Double? = null,
    val longitude: Double? = null,
    val altitude: Double? = null,
    val accuracyMeters: Float? = null,
    val locationAgeMs: Long? = null,
    val hasLocationConsent: Boolean = true,
    val batteryLevel: Int = 100,
    val senderNodeName: String = "",
    val senderDeviceId: String = "",
    val customNote: String? = null
)

/**
 * Structured wire payload for authenticated emergency SOS cancellation.
 */
data class SosCancelPayload(
    val targetSosPacketId: String,
    val originatorDeviceId: String,
    val cancelledAt: Long = System.currentTimeMillis(),
    val reason: String = "User Cancelled",
    val signature: String = ""
)

/**
 * Structured wire payload for pre-session connection consent gating.
 */
data class ConnectionConsentPayload(
    val nodeId: String,
    val nodeName: String,
    val publicKey: String = "",
    val shortId: String = "",
    val deviceAddress: String? = null,
    val isRescueTeam: Boolean = false,
    val responderLabel: String? = null,
    val isInitiator: Boolean = true,
    val reason: String? = null
)

/**
 * UI-facing incoming connection approval prompt for unrecognized or changed-key peers.
 */
data class IncomingConnectionRequest(
    val peerIp: String,
    val peerNodeId: String,
    val peerName: String,
    val shortId: String,
    val publicKeyB64: String,
    val deviceAddress: String? = null,
    val isRescueTeam: Boolean = false,
    val requestedAt: Long = System.currentTimeMillis()
)

/**
 * Event emitted when high-priority Rescue alerts or Responder replies arrive locally.
 */
sealed class RescueMeshEvent {
    data class IncomingSos(
        val packetId: String,
        val citizenDeviceId: String,
        val senderName: String,
        val category: String
    ) : RescueMeshEvent()

    data class IncomingCitizenHelp(
        val packetId: String,
        val citizenDeviceId: String,
        val senderName: String,
        val preview: String
    ) : RescueMeshEvent()

    data class VerifiedRescueAck(
        val sosPacketId: String,
        val responderName: String,
        val acknowledgedAt: Long
    ) : RescueMeshEvent()
}

/**
 * Decentralized MANET packet forwarding engine.
 *
 * Responsibilities:
 * - Startup recovery of stuck FORWARDING packets.
 * - Out-of-band peer identity exchange via HELLO control packets.
 * - Multi-hop forwarding via RelayCandidate scoring heuristics.
 * - Non-fabricating SOS relay: intermediate nodes store & forward SOS packets WITHOUT emitting ACKs.
 * - Cryptographically signed SOS Acknowledgements emitted exclusively by verified Rescue Team units.
 * - Routing for `RESCUE_TEAM` help traffic and two-way `rescue_dispatch` / `rescue_citizen_<id>` threads.
 */
@Singleton
class PacketForwardingEngine @Inject constructor(
    private val dtnPacketDao: DTNPacketDao,
    private val forwardingEventDao: ForwardingEventDao,
    private val researchLogDao: ResearchLogDao,
    private val identityManager: IdentityManager,
    private val transportManager: WifiDirectTransportManager,
    private val peerIdentityDao: PeerIdentityDao? = null,
    private val wifiDirectDiscoveryManagerProvider: javax.inject.Provider<WifiDirectDiscoveryManager>? = null,
    private val meshNodeDao: MeshNodeDao? = null,
    private val messageDao: MessageDao? = null,
    private val threadDao: ThreadDao? = null,
    private val responderAuthManager: ResponderAuthManager? = null,
    private val peerPairingStore: PeerPairingStore? = null
) {
    private val engineScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val peerIpToNodeId = ConcurrentHashMap<String, String>()
    private val nodeIdToPeerIp = ConcurrentHashMap<String, String>()
    private val pendingOutgoingApprovals = ConcurrentHashMap<String, Job>()
    private val pendingIncomingRequests = ConcurrentHashMap<String, IncomingConnectionRequest>()
    private val pendingIncomingTimeoutJobs = ConcurrentHashMap<String, Job>()
    private val gson = Gson()

    private val _rescueEvents = MutableSharedFlow<RescueMeshEvent>(extraBufferCapacity = 24)
    val rescueEvents: SharedFlow<RescueMeshEvent> = _rescueEvents.asSharedFlow()

    private val _incomingConnectionRequest = MutableStateFlow<IncomingConnectionRequest?>(null)
    val incomingConnectionRequest: StateFlow<IncomingConnectionRequest?> = _incomingConnectionRequest.asStateFlow()

    private val _connectionNotice = MutableSharedFlow<String>(extraBufferCapacity = 16)
    val connectionNotice: SharedFlow<String> = _connectionNotice.asSharedFlow()

    @Volatile
    var customDiscoveryManager: WifiDirectDiscoveryManager? = null

    private fun getDiscoveryManager(): WifiDirectDiscoveryManager? {
        return customDiscoveryManager ?: try {
            wifiDirectDiscoveryManagerProvider?.get()
        } catch (_: Exception) {
            null
        }
    }

    private class BoundedLruSet<T>(private val maxSize: Int = 500) {
        private val set = Collections.synchronizedSet(
            object : LinkedHashSet<T>() {
                override fun add(element: T): Boolean {
                    if (size >= maxSize) {
                        val iterator = iterator()
                        if (iterator.hasNext()) {
                            iterator.next()
                            iterator.remove()
                        }
                    }
                    return super.add(element)
                }
            }
        )
        fun contains(element: T): Boolean = set.contains(element)
        fun add(element: T): Boolean = set.add(element)
        fun clear() = set.clear()
        val size: Int get() = set.size
    }

    private val seenPacketIds = BoundedLruSet<String>(500)
    private val seenNonces = BoundedLruSet<String>(500)
    private val peerForwardedPackets = BoundedLruSet<String>(1000)

    fun hasForwardedToPeer(peerNodeId: String, packetId: String): Boolean {
        return peerForwardedPackets.contains("$peerNodeId:$packetId")
    }

    fun recordForwardedToPeer(peerNodeId: String, packetId: String) {
        peerForwardedPackets.add("$peerNodeId:$packetId")
    }

    fun isDuplicate(packetId: String, nonce: String): Boolean {
        if (seenPacketIds.contains(packetId)) return true
        if (nonce.isNotBlank() && seenNonces.contains(nonce)) return true
        return false
    }

    fun markSeen(packetId: String, nonce: String) {
        seenPacketIds.add(packetId)
        if (nonce.isNotBlank()) {
            seenNonces.add(nonce)
        }
    }

    companion object {
        const val MESSAGE_TYPE_HELLO = "HELLO"
        const val MESSAGE_TYPE_CHAT = "CHAT"
        const val MESSAGE_TYPE_ACK = "ACK"
        const val MESSAGE_TYPE_SOS = "SOS"
        const val MESSAGE_TYPE_SOS_CANCEL = "SOS_CANCEL"
        const val MESSAGE_TYPE_CONNECT_REQUEST = "CONNECT_REQUEST"
        const val MESSAGE_TYPE_CONNECT_ACCEPT = "CONNECT_ACCEPT"
        const val MESSAGE_TYPE_CONNECT_REJECT = "CONNECT_REJECT"

        const val CONNECTION_APPROVAL_TIMEOUT_MS = 30_000L

        const val SOS_TTL_SECONDS = 1800L // 30 minutes
        const val SOS_TTL_MS = SOS_TTL_SECONDS * 1000L
        const val NORMAL_TTL_SECONDS = 86400L // 24 hours
        const val NORMAL_TTL_MS = NORMAL_TTL_SECONDS * 1000L

        const val DESTINATION_RESCUE_TEAM = "RESCUE_TEAM"
        const val THREAD_RESCUE_DISPATCH = "rescue_dispatch"
        const val RESCUE_CITIZEN_THREAD_PREFIX = "rescue_citizen_"
    }

    suspend fun startup() {
        val recoveredCount = dtnPacketDao.recoverStuckForwarding()
        if (recoveredCount > 0) {
            researchLogDao.insert(
                ResearchLogEntity(
                    eventType = "FORWARDING_RECOVERY",
                    details = "Recovered $recoveredCount stuck FORWARDING packets back to STORED on startup"
                )
            )
        }
        val expiredCount = dtnPacketDao.markExpired(System.currentTimeMillis())
        if (expiredCount > 0) {
            researchLogDao.insert(
                ResearchLogEntity(
                    eventType = "PACKET_EXPIRATION_BATCH",
                    details = "Marked $expiredCount active expired packets as EXPIRED on startup"
                )
            )
        }
    }

    fun registerPeerNodeId(peerIp: String, nodeId: String) {
        peerIpToNodeId[peerIp] = nodeId
        nodeIdToPeerIp[nodeId] = peerIp
    }

    fun unregisterPeer(peerIp: String) {
        pendingOutgoingApprovals.remove(peerIp)?.cancel()
        pendingIncomingTimeoutJobs.remove(peerIp)?.cancel()
        pendingIncomingRequests.remove(peerIp)
        if (_incomingConnectionRequest.value?.peerIp == peerIp) {
            _incomingConnectionRequest.value = null
        }
        val nodeId = peerIpToNodeId.remove(peerIp)
        if (nodeId != null) {
            nodeIdToPeerIp.remove(nodeId)
        }
    }

    fun getPeerIpForNode(nodeId: String): String? = nodeIdToPeerIp[nodeId]

    fun getNodeForPeerIp(peerIp: String): String? = peerIpToNodeId[peerIp]

    fun getConnectedPeers(): Map<String, String> = HashMap(nodeIdToPeerIp)

    private suspend fun buildLocalConsentPayload(
        isInitiator: Boolean,
        reason: String? = null
    ): ConnectionConsentPayload {
        val identity = identityManager.getIdentitySync()
        val localNodeId = identity?.deviceId ?: identityManager.getDeviceId()
        val nodeName = identity?.nodeName ?: identityManager.getNodeName()
        val shortId = identityManager.getShortId()
        val publicKeyB64 = if (identity?.publicKey != null && identity.publicKey.isNotEmpty()) {
            Base64.getEncoder().encodeToString(identity.publicKey)
        } else {
            ""
        }
        val isRescue = responderAuthManager?.isVerifiedRescueTeam() == true
        val responderLabel = if (isRescue) responderAuthManager?.currentResponderLabel() else null
        return ConnectionConsentPayload(
            nodeId = localNodeId,
            nodeName = nodeName,
            publicKey = publicKeyB64,
            shortId = shortId,
            isRescueTeam = isRescue,
            responderLabel = responderLabel,
            isInitiator = isInitiator,
            reason = reason
        )
    }

    /**
     * Triggered when the raw TCP socket opens on port 8988.
     * - The initiator sends CONNECT_REQUEST and waits up to 30s for peer consent.
     * - The receiver keeps the socket gated until CONNECT_REQUEST arrives and is approved.
     */
    suspend fun onTransportSocketOpened(peerIp: String) {
        if (transportManager.isPeerApproved(peerIp)) {
            sendHello(peerIp)
            return
        }
        val discovery = getDiscoveryManager()
        val isInitiator = discovery?.wasLocalUserInitiator() ?: false
        if (isInitiator) {
            sendConnectionRequest(peerIp)
        } else {
            // If an orphaned non-ECHO-NET socket never sends CONNECT_REQUEST within 10s, notify cleanly
            pendingIncomingTimeoutJobs.remove(peerIp)?.cancel()
            pendingIncomingTimeoutJobs[peerIp] = engineScope.launch {
                delay(10_000L)
                if (!transportManager.isPeerApproved(peerIp) &&
                    !pendingIncomingRequests.containsKey(peerIp) &&
                    !pendingOutgoingApprovals.containsKey(peerIp)
                ) {
                    // Fallback: initiate request so symmetric edge cases never deadlock
                    sendConnectionRequest(peerIp)
                }
            }
        }
    }

    suspend fun sendConnectionRequest(peerIp: String): Boolean {
        val payload = buildLocalConsentPayload(isInitiator = true)
        val packet = DTNPacket(
            packetId = UUID.randomUUID().toString(),
            sourceNodeId = payload.nodeId,
            destinationNodeId = "BROADCAST",
            messageType = MESSAGE_TYPE_CONNECT_REQUEST,
            payload = gson.toJson(payload),
            priority = Priority.NORMAL,
            ttl = 60L,
            hopCount = 0,
            maxHopCount = 1,
            nonce = UUID.randomUUID().toString()
        )
        _connectionNotice.tryEmit("Waiting for peer approval...")
        val sent = transportManager.sendControlPacketToPeer(peerIp, packet)
        if (!sent) return false

        pendingOutgoingApprovals.remove(peerIp)?.cancel()
        pendingOutgoingApprovals[peerIp] = engineScope.launch {
            delay(CONNECTION_APPROVAL_TIMEOUT_MS)
            if (!transportManager.isPeerApproved(peerIp)) {
                pendingOutgoingApprovals.remove(peerIp)
                _connectionNotice.tryEmit("Peer did not respond to connection request")
                val peerNodeId = peerIpToNodeId[peerIp]
                getDiscoveryManager()?.resetPeerToDiscoveredOnReject(peerNodeId)
                transportManager.disconnectPeerIp(peerIp)
                getDiscoveryManager()?.disconnect()
            }
        }
        return true
    }

    suspend fun onConnectionRequestReceived(
        peerIp: String,
        peerNodeId: String,
        payloadRaw: String
    ) {
        pendingIncomingTimeoutJobs.remove(peerIp)?.cancel()
        val payload = try {
            gson.fromJson(payloadRaw, ConnectionConsentPayload::class.java)
        } catch (_: Exception) {
            null
        } ?: return

        val resolvedNodeId = payload.nodeId.ifBlank { peerNodeId }
        registerPeerNodeId(peerIp, resolvedNodeId)

        val isRescuePeer = payload.isRescueTeam
        val resolvedName = payload.responderLabel?.takeIf { isRescuePeer && it.isNotBlank() }
            ?: payload.nodeName.takeIf { it.isNotBlank() }
            ?: "ECHO-${payload.shortId.ifBlank { resolvedNodeId.take(8).uppercase() }}"

        val publicKeyBytes = if (payload.publicKey.isNotBlank()) {
            try { Base64.getDecoder().decode(payload.publicKey) } catch (_: Exception) { null }
        } else null

        val discovery = getDiscoveryManager()
        val resolvedMac = payload.deviceAddress ?: discovery?.resolveAddressForPeer(resolvedNodeId)
        if (!resolvedMac.isNullOrBlank()) {
            discovery?.recordPeerNodeId(
                deviceAddress = resolvedMac,
                nodeId = resolvedNodeId,
                shortId = payload.shortId.takeIf { it.isNotBlank() },
                isRescueTeam = isRescuePeer,
                displayName = resolvedName
            )
        }

        val isGlare = pendingOutgoingApprovals.containsKey(peerIp) || (discovery?.wasLocalUserInitiator() == true)
        val isRememberedPaired = publicKeyBytes != null &&
            peerPairingStore?.isPairedWithMatchingKey(resolvedNodeId, publicKeyBytes) == true

        if (peerPairingStore == null || isGlare || isRememberedPaired) {
            if (isGlare && publicKeyBytes != null) {
                peerPairingStore?.rememberPairedPeer(resolvedNodeId, publicKeyBytes)
            }
            approveAndCompleteAccept(
                peerIp = peerIp,
                peerNodeId = resolvedNodeId,
                peerName = resolvedName,
                peerAddress = resolvedMac,
                isRescueTeam = isRescuePeer,
                isAutoApproved = isRememberedPaired && !isGlare
            )
            return
        }

        val request = IncomingConnectionRequest(
            peerIp = peerIp,
            peerNodeId = resolvedNodeId,
            peerName = resolvedName,
            shortId = payload.shortId.ifBlank { resolvedNodeId.take(8).uppercase() },
            publicKeyB64 = payload.publicKey,
            deviceAddress = resolvedMac,
            isRescueTeam = isRescuePeer
        )
        pendingIncomingRequests[peerIp] = request
        _incomingConnectionRequest.value = request

        pendingIncomingTimeoutJobs.remove(peerIp)?.cancel()
        pendingIncomingTimeoutJobs[peerIp] = engineScope.launch {
            delay(CONNECTION_APPROVAL_TIMEOUT_MS)
            if (pendingIncomingRequests.containsKey(peerIp)) {
                declineIncomingConnection(peerIp, reason = "Request timed out")
            }
        }
    }

    suspend fun acceptIncomingConnection(peerIp: String? = null) {
        val req = (peerIp?.let { pendingIncomingRequests[it] } ?: _incomingConnectionRequest.value) ?: return
        pendingIncomingTimeoutJobs.remove(req.peerIp)?.cancel()
        pendingIncomingRequests.remove(req.peerIp)
        if (_incomingConnectionRequest.value?.peerIp == req.peerIp) {
            _incomingConnectionRequest.value = null
        }

        if (req.publicKeyB64.isNotBlank()) {
            try {
                val pubBytes = Base64.getDecoder().decode(req.publicKeyB64)
                peerPairingStore?.rememberPairedPeer(req.peerNodeId, pubBytes)
            } catch (_: Exception) {}
        }

        approveAndCompleteAccept(
            peerIp = req.peerIp,
            peerNodeId = req.peerNodeId,
            peerName = req.peerName,
            peerAddress = req.deviceAddress,
            isRescueTeam = req.isRescueTeam,
            isAutoApproved = false
        )
    }

    private suspend fun approveAndCompleteAccept(
        peerIp: String,
        peerNodeId: String,
        peerName: String,
        peerAddress: String?,
        isRescueTeam: Boolean,
        isAutoApproved: Boolean
    ) {
        pendingOutgoingApprovals.remove(peerIp)?.cancel()
        getDiscoveryManager()?.clearLocalUserConnectIntent()
        transportManager.approvePeerSocket(peerIp)

        val acceptPayload = buildLocalConsentPayload(isInitiator = false)
        val acceptPacket = DTNPacket(
            packetId = UUID.randomUUID().toString(),
            sourceNodeId = acceptPayload.nodeId,
            destinationNodeId = peerNodeId,
            messageType = MESSAGE_TYPE_CONNECT_ACCEPT,
            payload = gson.toJson(acceptPayload),
            priority = Priority.NORMAL,
            ttl = 60L,
            hopCount = 0,
            maxHopCount = 1,
            nonce = UUID.randomUUID().toString()
        )
        transportManager.sendControlPacketToPeer(peerIp, acceptPacket)

        getDiscoveryManager()?.markPeerConnectedAfterApproval(
            nodeId = peerNodeId,
            peerAddress = peerAddress,
            displayName = peerName,
            isRescueTeam = isRescueTeam
        )
        sendHello(peerIp)
        _connectionNotice.tryEmit(
            if (isAutoApproved) "Auto-connected to paired peer $peerName"
            else "Connected to $peerName"
        )
    }

    suspend fun declineIncomingConnection(peerIp: String? = null, reason: String = "Declined by user") {
        val req = (peerIp?.let { pendingIncomingRequests[it] } ?: _incomingConnectionRequest.value) ?: return
        pendingIncomingTimeoutJobs.remove(req.peerIp)?.cancel()
        pendingIncomingRequests.remove(req.peerIp)
        if (_incomingConnectionRequest.value?.peerIp == req.peerIp) {
            _incomingConnectionRequest.value = null
        }
        peerPairingStore?.markManuallyDisconnected(req.peerNodeId)

        val rejectPayload = buildLocalConsentPayload(isInitiator = false, reason = reason)
        val rejectPacket = DTNPacket(
            packetId = UUID.randomUUID().toString(),
            sourceNodeId = rejectPayload.nodeId,
            destinationNodeId = req.peerNodeId,
            messageType = MESSAGE_TYPE_CONNECT_REJECT,
            payload = gson.toJson(rejectPayload),
            priority = Priority.NORMAL,
            ttl = 60L,
            hopCount = 0,
            maxHopCount = 1,
            nonce = UUID.randomUUID().toString()
        )
        transportManager.sendControlPacketToPeer(req.peerIp, rejectPacket)
        _connectionNotice.tryEmit("Declined connection from ${req.peerName}")

        getDiscoveryManager()?.resetPeerToDiscoveredOnReject(req.peerNodeId, req.deviceAddress)
        transportManager.disconnectPeerIp(req.peerIp)
        getDiscoveryManager()?.disconnect()
    }

    suspend fun onConnectionAcceptedReceived(
        peerIp: String,
        peerNodeId: String,
        payloadRaw: String
    ) {
        pendingOutgoingApprovals.remove(peerIp)?.cancel()
        pendingIncomingTimeoutJobs.remove(peerIp)?.cancel()
        pendingIncomingRequests.remove(peerIp)
        if (_incomingConnectionRequest.value?.peerIp == peerIp) {
            _incomingConnectionRequest.value = null
        }

        val payload = try {
            gson.fromJson(payloadRaw, ConnectionConsentPayload::class.java)
        } catch (_: Exception) {
            null
        }
        val resolvedNodeId = payload?.nodeId?.ifBlank { peerNodeId } ?: peerNodeId
        registerPeerNodeId(peerIp, resolvedNodeId)

        val isRescuePeer = payload?.isRescueTeam == true
        val resolvedName = payload?.responderLabel?.takeIf { isRescuePeer && it.isNotBlank() }
            ?: payload?.nodeName?.takeIf { it.isNotBlank() }
            ?: "ECHO-${resolvedNodeId.take(8).uppercase()}"

        if (payload != null && payload.publicKey.isNotBlank()) {
            try {
                val pubBytes = Base64.getDecoder().decode(payload.publicKey)
                peerPairingStore?.rememberPairedPeer(resolvedNodeId, pubBytes)
            } catch (_: Exception) {}
        }

        getDiscoveryManager()?.clearLocalUserConnectIntent()
        transportManager.approvePeerSocket(peerIp)
        getDiscoveryManager()?.markPeerConnectedAfterApproval(
            nodeId = resolvedNodeId,
            peerAddress = payload?.deviceAddress,
            displayName = resolvedName,
            isRescueTeam = isRescuePeer
        )
        sendHello(peerIp)
        _connectionNotice.tryEmit("Connected to $resolvedName")
    }

    suspend fun onConnectionRejectedReceived(
        peerIp: String,
        peerNodeId: String,
        payloadRaw: String
    ) {
        pendingOutgoingApprovals.remove(peerIp)?.cancel()
        pendingIncomingTimeoutJobs.remove(peerIp)?.cancel()
        val payload = try {
            gson.fromJson(payloadRaw, ConnectionConsentPayload::class.java)
        } catch (_: Exception) {
            null
        }
        val resolvedNodeId = payload?.nodeId?.ifBlank { peerNodeId } ?: peerNodeId
        val peerName = payload?.nodeName?.takeIf { it.isNotBlank() } ?: resolvedNodeId.take(8)
        _connectionNotice.tryEmit("$peerName declined connection")
        getDiscoveryManager()?.clearLocalUserConnectIntent()
        getDiscoveryManager()?.resetPeerToDiscoveredOnReject(resolvedNodeId, payload?.deviceAddress)
        transportManager.disconnectPeerIp(peerIp)
        getDiscoveryManager()?.disconnect()
    }

    suspend fun sendHello(peerIp: String, deviceAddress: String? = null): Boolean {
        val identity = identityManager.getIdentitySync()
        val localNodeId = identity?.deviceId ?: identityManager.getDeviceId()
        val nodeName = identity?.nodeName ?: identityManager.getNodeName()
        val shortId = identityManager.getShortId()
        val publicKeyB64 = if (identity?.publicKey != null && identity.publicKey.isNotEmpty()) {
            Base64.getEncoder().encodeToString(identity.publicKey)
        } else {
            ""
        }

        val isRescue = responderAuthManager?.isVerifiedRescueTeam() == true
        val responderLabel = if (isRescue) responderAuthManager?.currentResponderLabel() else null
        val caps = buildList {
            add("WIFI_DIRECT")
            add("BLE")
            if (isRescue) add("RESCUE_TEAM")
        }

        val helloPayload = HelloPayload(
            nodeName = nodeName,
            publicKey = publicKeyB64,
            capabilities = caps,
            deviceAddress = deviceAddress,
            shortId = shortId,
            isRescueTeam = isRescue,
            responderLabel = responderLabel
        )
        val payloadJson = gson.toJson(helloPayload)

        val helloPacket = DTNPacket(
            packetId = UUID.randomUUID().toString(),
            sourceNodeId = localNodeId,
            destinationNodeId = "BROADCAST",
            messageType = MESSAGE_TYPE_HELLO,
            payload = payloadJson,
            priority = Priority.NORMAL,
            ttl = 60L,
            hopCount = 0,
            maxHopCount = 1,
            nonce = UUID.randomUUID().toString()
        )

        researchLogDao.insert(
            ResearchLogEntity(
                eventType = "HELLO_SENT",
                packetId = helloPacket.packetId,
                nodeId = localNodeId,
                details = "Sent HELLO to peer $peerIp localNodeId=$localNodeId rescue=$isRescue"
            )
        )

        return transportManager.sendPacketToPeer(peerIp, helloPacket)
    }

    suspend fun onHelloReceived(peerIp: String, peerNodeId: String, helloPayloadRaw: String? = null) {
        registerPeerNodeId(peerIp, peerNodeId)
        researchLogDao.insert(
            ResearchLogEntity(
                eventType = "HELLO_RECEIVED",
                nodeId = peerNodeId,
                details = "Learned identity $peerNodeId for peer IP $peerIp via HELLO"
            )
        )

        if (!helloPayloadRaw.isNullOrBlank()) {
            try {
                val helloPayload = gson.fromJson(helloPayloadRaw, HelloPayload::class.java)
                if (helloPayload != null) {
                    val publicKeyBytes = if (helloPayload.publicKey.isNotBlank()) {
                        Base64.getDecoder().decode(helloPayload.publicKey)
                    } else {
                        null
                    }

                    val sessionKey = if (publicKeyBytes != null) {
                        identityManager.deriveSharedSecret(publicKeyBytes)
                    } else {
                        null
                    }

                    val isRescuePeer = helloPayload.isRescueTeam ||
                        helloPayload.capabilities.contains("RESCUE_TEAM")

                    if (publicKeyBytes != null && peerIdentityDao != null) {
                        val peerIdentity = PeerIdentityEntity(
                            deviceId = peerNodeId,
                            nodeName = helloPayload.responderLabel?.takeIf { isRescuePeer } ?: helloPayload.nodeName,
                            publicKey = publicKeyBytes,
                            sessionKey = sessionKey,
                            keyExchangeComplete = (sessionKey != null),
                            trustState = if (isRescuePeer) TrustState.VERIFIED else TrustState.UNVERIFIED,
                            trusted = isRescuePeer,
                            lastSeen = System.currentTimeMillis()
                        )
                        peerIdentityDao.upsert(peerIdentity)
                    }

                    val displayName = helloPayload.responderLabel?.takeIf { isRescuePeer && it.isNotBlank() }
                        ?: helloPayload.nodeName
                    val targetMac = helloPayload.deviceAddress
                    if (!targetMac.isNullOrBlank()) {
                        getDiscoveryManager()?.recordPeerNodeId(
                            deviceAddress = targetMac,
                            nodeId = peerNodeId,
                            shortId = helloPayload.shortId,
                            isRescueTeam = isRescuePeer,
                            displayName = displayName
                        )
                    } else if (meshNodeDao != null) {
                        val existingNode = meshNodeDao.getById(peerNodeId)
                        if (existingNode != null) {
                            meshNodeDao.upsert(
                                existingNode.copy(
                                    name = displayName.ifBlank { existingNode.name },
                                    capabilities = (existingNode.capabilities + helloPayload.capabilities +
                                        if (isRescuePeer) listOf("RESCUE_TEAM") else emptyList()).distinct(),
                                    lastSeen = System.currentTimeMillis()
                                )
                            )
                        }
                        helloPayload.shortId?.let { sid ->
                            if (sid != peerNodeId) meshNodeDao.deleteById(sid)
                        }
                    }
                    getDiscoveryManager()?.markPeerConnectedAfterApproval(
                        nodeId = peerNodeId,
                        peerAddress = targetMac,
                        displayName = displayName,
                        isRescueTeam = isRescuePeer
                    )
                }
            } catch (e: Exception) {
                researchLogDao.insert(
                    ResearchLogEntity(
                        eventType = "HELLO_PARSE_ERROR",
                        nodeId = peerNodeId,
                        details = "Failed to parse HELLO payload from $peerIp: ${e.message}"
                    )
                )
            }
        }

        onContactEstablished(peerNodeId, peerIp)
    }

    suspend fun onContactEstablished(peerNodeId: String, peerIp: String) {
        val now = System.currentTimeMillis()
        val forwardable = dtnPacketDao.getForwardableToOrBroadcast(peerNodeId, now)
        for (entity in forwardable) {
            if (entity.sourceNodeId != peerNodeId) {
                forwardSinglePacket(entity, peerIp, peerNodeId)
            }
        }
    }

    suspend fun forwardSinglePacket(
        packet: DTNPacketEntity,
        peerIp: String,
        peerNodeId: String
    ): Boolean {
        val current = dtnPacketDao.getById(packet.packetId) ?: return false
        val isBroadcast = current.destinationNodeId.equals("BROADCAST", ignoreCase = true)
        val isToRescueTeam = current.destinationNodeId.equals(DESTINATION_RESCUE_TEAM, ignoreCase = true)
        val isMultiTarget = isBroadcast || isToRescueTeam

        if (!isMultiTarget && current.status == PacketStatus.FORWARDING) {
            return false
        }

        if (current.sourceNodeId == peerNodeId) {
            return false
        }

        if (isMultiTarget) {
            if (hasForwardedToPeer(peerNodeId, current.packetId)) {
                researchLogDao.insert(
                    ResearchLogEntity(
                        eventType = "PACKET_DUPLICATE_DROPPED",
                        packetId = current.packetId,
                        nodeId = peerNodeId,
                        details = "Packet ${current.packetId} already forwarded to peer $peerNodeId"
                    )
                )
                return false
            }
        } else {
            if (isDuplicate(current.packetId, current.nonce)) {
                researchLogDao.insert(
                    ResearchLogEntity(
                        eventType = "PACKET_DUPLICATE_DROPPED",
                        packetId = current.packetId,
                        nodeId = peerNodeId,
                        details = "Dropped duplicate packet ${current.packetId} nonce=${current.nonce}"
                    )
                )
                return false
            }
        }

        val now = System.currentTimeMillis()
        val ttlMs = if (current.ttl < 10_000_000L) current.ttl * 1000L else current.ttl

        if (current.ttl <= 0L || now > current.createdAt + ttlMs || now > current.expiresAt) {
            dtnPacketDao.updateStatus(current.packetId, PacketStatus.EXPIRED)
            researchLogDao.insert(
                ResearchLogEntity(
                    eventType = "PACKET_EXPIRED",
                    packetId = current.packetId,
                    nodeId = peerNodeId,
                    details = "Packet expired before forwarding: ttl=${current.ttl} now=$now createdAt=${current.createdAt} expiresAt=${current.expiresAt}"
                )
            )
            return false
        }

        val newHopCount = if (isMultiTarget && (current.status == PacketStatus.FORWARDING || current.status == PacketStatus.RELAYED)) {
            current.hopCount
        } else {
            current.hopCount + 1
        }
        if (newHopCount >= current.maxHopCount) {
            dtnPacketDao.updateStatus(current.packetId, PacketStatus.FAILED)
            researchLogDao.insert(
                ResearchLogEntity(
                    eventType = "PACKET_FAILED",
                    packetId = current.packetId,
                    nodeId = peerNodeId,
                    details = "Max hops exceeded: newHopCount=$newHopCount >= maxHopCount=${current.maxHopCount}"
                )
            )
            return false
        }

        val nodeInfo = meshNodeDao?.getById(peerNodeId)
        val peerIsRescue = nodeInfo?.capabilities?.contains("RESCUE_TEAM") == true
        val isDirect = (peerNodeId == current.destinationNodeId) || (isToRescueTeam && peerIsRescue)
        val isEmergency = (current.priority == Priority.SOS || current.priority == Priority.CRITICAL_SOS)

        val candidate = RelayCandidate(
            echoNetNodeId = peerNodeId,
            peerIp = peerIp,
            isDirectDestination = isDirect,
            lastSeenMs = nodeInfo?.lastSeen ?: now,
            batteryPercent = nodeInfo?.battery,
            signalStrength = nodeInfo?.signalStrength,
            role = nodeInfo?.role
        )

        val decisionScore = candidate.calculateScore()
        if (!candidate.isEligible(isBroadcast = isMultiTarget, isEmergency = isEmergency)) {
            researchLogDao.insert(
                ResearchLogEntity(
                    eventType = "RELAY_CANDIDATE_REJECTED",
                    packetId = current.packetId,
                    nodeId = peerNodeId,
                    details = "Peer $peerNodeId rejected as relay: score=$decisionScore battery=${candidate.batteryPercent}"
                )
            )
            return false
        }

        val originalStatus = current.status
        val originalHopCount = current.hopCount
        dtnPacketDao.updateStatus(current.packetId, PacketStatus.FORWARDING)
        dtnPacketDao.updateHopCount(current.packetId, newHopCount)

        val localNodeId = identityManager.getDeviceId()
        researchLogDao.insert(
            ResearchLogEntity(
                eventType = "PACKET_FORWARDING_ATTEMPT",
                packetId = current.packetId,
                nodeId = peerNodeId,
                details = "Forwarding attempt to $peerIp ($peerNodeId), newHopCount=$newHopCount score=$decisionScore"
            )
        )
        forwardingEventDao.insert(
            ForwardingEventEntity(
                packetId = current.packetId,
                nodeId = localNodeId,
                eventType = "FORWARDING_ATTEMPT",
                fromNodeId = current.sourceNodeId,
                toNodeId = peerNodeId,
                hopCount = newHopCount,
                priority = current.priority,
                decisionScore = decisionScore,
                success = true
            )
        )

        val decrementedTtl = if (current.ttl > 1L) current.ttl - 1L else current.ttl
        val relayPacket = DTNPacket(
            packetId = current.packetId,
            sourceNodeId = current.sourceNodeId,
            destinationNodeId = current.destinationNodeId,
            messageType = current.messageType,
            priority = current.priority,
            createdAt = current.createdAt,
            ttl = decrementedTtl,
            hopCount = newHopCount,
            maxHopCount = current.maxHopCount,
            ackRequired = current.ackRequired,
            retryCount = current.retryCount,
            payload = current.payload,
            nonce = current.nonce,
            protocolVersion = current.protocolVersion,
            status = PacketStatus.FORWARDING
        )

        val success = transportManager.sendPacketToPeer(peerIp, relayPacket)

        if (success) {
            markSeen(current.packetId, current.nonce)
            if (isMultiTarget) {
                recordForwardedToPeer(peerNodeId, current.packetId)
            }
            if (!isDirect) {
                dtnPacketDao.updateStatus(current.packetId, PacketStatus.RELAYED)
                messageDao?.updateStatus(current.packetId, MessageStatus.RELAYED)
            }
            researchLogDao.insert(
                ResearchLogEntity(
                    eventType = "PACKET_FORWARDED_SUCCESS",
                    packetId = current.packetId,
                    nodeId = peerNodeId,
                    details = "Packet forwarded successfully to $peerIp ($peerNodeId)"
                )
            )
            forwardingEventDao.insert(
                ForwardingEventEntity(
                    packetId = current.packetId,
                    nodeId = localNodeId,
                    eventType = "FORWARDED_SUCCESS",
                    fromNodeId = current.sourceNodeId,
                    toNodeId = peerNodeId,
                    hopCount = newHopCount,
                    priority = current.priority,
                    decisionScore = decisionScore,
                    success = true
                )
            )
            return true
        } else {
            dtnPacketDao.updateStatus(current.packetId, originalStatus)
            dtnPacketDao.updateHopCount(current.packetId, originalHopCount)
            researchLogDao.insert(
                ResearchLogEntity(
                    eventType = "PACKET_FORWARDING_FAILED",
                    packetId = current.packetId,
                    nodeId = peerNodeId,
                    details = "Packet forwarding to $peerIp failed, reverted to $originalStatus hopCount=$originalHopCount"
                )
            )
            forwardingEventDao.insert(
                ForwardingEventEntity(
                    packetId = current.packetId,
                    nodeId = localNodeId,
                    eventType = "FORWARDING_FAILED",
                    fromNodeId = current.sourceNodeId,
                    toNodeId = peerNodeId,
                    hopCount = newHopCount,
                    priority = current.priority,
                    decisionScore = decisionScore,
                    success = false,
                    failureReason = "TCP send to $peerIp returned false"
                )
            )
            return false
        }
    }

    suspend fun forwardPacketToBestRelay(packet: DTNPacketEntity): Boolean {
        val peers = getConnectedPeers()
        if (peers.isEmpty()) return false

        // 1. Direct destination check
        val directIp = peers[packet.destinationNodeId]
        if (directIp != null) {
            return forwardSinglePacket(packet, directIp, packet.destinationNodeId)
        }

        // 2. Rescue Team or Broadcast multi-target dissemination
        val isBroadcast = packet.destinationNodeId.equals("BROADCAST", ignoreCase = true)
        val isToRescueTeam = packet.destinationNodeId.equals(DESTINATION_RESCUE_TEAM, ignoreCase = true)

        if (isToRescueTeam) {
            var deliveredToRescue = false
            for ((nodeId, peerIp) in peers) {
                val nodeInfo = meshNodeDao?.getById(nodeId)
                if (nodeInfo?.capabilities?.contains("RESCUE_TEAM") == true &&
                    nodeId != packet.sourceNodeId &&
                    !hasForwardedToPeer(nodeId, packet.packetId)
                ) {
                    if (forwardSinglePacket(packet, peerIp, nodeId)) {
                        deliveredToRescue = true
                    }
                }
            }
            if (deliveredToRescue) return true
        }

        if (isBroadcast || isToRescueTeam) {
            var anySuccess = false
            for ((nodeId, peerIp) in peers) {
                if (nodeId != packet.sourceNodeId && !hasForwardedToPeer(nodeId, packet.packetId)) {
                    val sent = forwardSinglePacket(packet, peerIp, nodeId)
                    if (sent) anySuccess = true
                }
            }
            return anySuccess
        }

        // 3. Multi-hop unicast: score all connected candidate peers except originator
        val isEmergency = (packet.priority == Priority.SOS || packet.priority == Priority.CRITICAL_SOS)
        val candidates = peers.filter { (nodeId, _) -> nodeId != packet.sourceNodeId }
            .map { (nodeId, peerIp) ->
                val nodeInfo = meshNodeDao?.getById(nodeId)
                RelayCandidate(
                    echoNetNodeId = nodeId,
                    peerIp = peerIp,
                    isDirectDestination = false,
                    lastSeenMs = nodeInfo?.lastSeen ?: System.currentTimeMillis(),
                    batteryPercent = nodeInfo?.battery,
                    signalStrength = nodeInfo?.signalStrength,
                    role = nodeInfo?.role
                )
            }
            .filter { it.isEligible(isBroadcast = false, isEmergency = isEmergency) }
            .sortedByDescending { it.calculateScore() }

        val best = candidates.firstOrNull() ?: return false
        return forwardSinglePacket(packet, best.peerIp, best.echoNetNodeId)
    }

    suspend fun submitPacket(packet: DTNPacket): Boolean {
        val entity = packet.toEntity(status = PacketStatus.QUEUED)
        dtnPacketDao.insert(entity)
        researchLogDao.insert(
            ResearchLogEntity(
                eventType = "PACKET_QUEUED",
                packetId = packet.packetId,
                nodeId = packet.sourceNodeId,
                details = "Packet queued for forwarding type=${packet.messageType} priority=${packet.priority.name} destination=${packet.destinationNodeId}"
            )
        )
        return forwardPacketToBestRelay(entity)
    }

    /**
     * Emits a cryptographically signed SOS Acknowledgement from a verified Rescue Team device
     * back to the originating Citizen device across the mesh.
     */
    suspend fun sendRescueAcknowledgement(
        sosPacketId: String,
        citizenDeviceId: String
    ): Boolean {
        val auth = responderAuthManager ?: return false
        if (!auth.isVerifiedRescueTeam()) return false

        val localNodeId = identityManager.getDeviceId()
        val responderName = auth.currentResponderLabel()
        val ackTimestamp = System.currentTimeMillis()
        val sigBundle = auth.signAckPayload(
            originalPacketId = sosPacketId,
            originalSenderId = citizenDeviceId,
            responderNodeId = localNodeId,
            acknowledgedAt = ackTimestamp
        ) ?: return false

        val ackPayload = AckPayload(
            originalPacketId = sosPacketId,
            originalSenderId = citizenDeviceId,
            acknowledgedAt = ackTimestamp,
            responderNodeId = localNodeId,
            responderName = responderName,
            responderPublicKey = sigBundle.responderPublicKeyB64,
            responderCredentialType = sigBundle.responderCredentialType,
            responderSignature = sigBundle.responderSignatureB64
        )

        val ackPacket = DTNPacket(
            packetId = UUID.randomUUID().toString(),
            sourceNodeId = localNodeId,
            destinationNodeId = citizenDeviceId,
            messageType = MESSAGE_TYPE_ACK,
            priority = Priority.CRITICAL_SOS,
            ttl = 86400L,
            maxHopCount = 10,
            ackRequired = false,
            payload = gson.toJson(ackPayload),
            nonce = UUID.randomUUID().toString(),
            status = PacketStatus.QUEUED
        )

        dtnPacketDao.updateStatus(sosPacketId, PacketStatus.ACKNOWLEDGED)
        messageDao?.updateStatus(sosPacketId, MessageStatus.DELIVERED)
        researchLogDao.insert(
            ResearchLogEntity(
                eventType = "RESCUE_ACK_SENT",
                packetId = sosPacketId,
                nodeId = localNodeId,
                details = "Verified Rescue Team '$responderName' signed ACK for citizen $citizenDeviceId"
            )
        )

        return submitPacket(ackPacket)
    }

    suspend fun onPacketReceived(packet: DTNPacket, peerIp: String? = null) {
        val now = System.currentTimeMillis()
        val localNodeId = identityManager.getDeviceId()

        if (isDuplicate(packet.packetId, packet.nonce)) {
            researchLogDao.insert(
                ResearchLogEntity(
                    eventType = "PACKET_DUPLICATE_DROPPED",
                    packetId = packet.packetId,
                    nodeId = packet.sourceNodeId,
                    details = "Dropped duplicate incoming packet ${packet.packetId} nonce=${packet.nonce}"
                )
            )
            return
        }
        markSeen(packet.packetId, packet.nonce)

        val rawTtlMs = if (packet.ttl < 10_000_000L) packet.ttl * 1000L else packet.ttl
        val effectiveTtlMs = if (packet.messageType == MESSAGE_TYPE_SOS) {
            minOf(rawTtlMs, SOS_TTL_MS)
        } else {
            rawTtlMs
        }
        if (packet.ttl <= 0L || now > packet.createdAt + effectiveTtlMs) {
            dtnPacketDao.updateStatus(packet.packetId, PacketStatus.EXPIRED)
            researchLogDao.insert(
                ResearchLogEntity(
                    eventType = "PACKET_EXPIRED",
                    packetId = packet.packetId,
                    nodeId = packet.sourceNodeId,
                    details = "Dropped expired incoming packet: ttl=${packet.ttl} createdAt=${packet.createdAt} now=$now"
                )
            )
            return
        }

        if (packet.hopCount >= packet.maxHopCount) {
            dtnPacketDao.updateStatus(packet.packetId, PacketStatus.FAILED)
            researchLogDao.insert(
                ResearchLogEntity(
                    eventType = "PACKET_FAILED",
                    packetId = packet.packetId,
                    nodeId = packet.sourceNodeId,
                    details = "Max hops exceeded on incoming packet: hopCount=${packet.hopCount} >= maxHopCount=${packet.maxHopCount}"
                )
            )
            return
        }

        val isBroadcast = packet.destinationNodeId.equals("BROADCAST", ignoreCase = true)
        val isToRescueTeam = packet.destinationNodeId.equals(DESTINATION_RESCUE_TEAM, ignoreCase = true)
        val isLocalRescueTeam = responderAuthManager?.isVerifiedRescueTeam() == true

        val isForLocalNode = packet.destinationNodeId.equals(localNodeId, ignoreCase = true) ||
            isBroadcast ||
            (isToRescueTeam && isLocalRescueTeam) ||
            (packet.messageType == MESSAGE_TYPE_SOS)

        if (isForLocalNode) {
            when (packet.messageType) {
                MESSAGE_TYPE_CHAT -> {
                    var chatPayload: ChatPayload? = null
                    try {
                        chatPayload = gson.fromJson(packet.payload, ChatPayload::class.java)
                    } catch (e: Exception) {
                        researchLogDao.insert(
                            ResearchLogEntity(
                                eventType = "CHAT_PAYLOAD_PARSE_ERROR",
                                packetId = packet.packetId,
                                nodeId = packet.sourceNodeId,
                                details = "Failed to parse ChatPayload: ${e.message}"
                            )
                        )
                    }

                    val msgContent = chatPayload?.content ?: packet.payload
                    val msgSenderName = chatPayload?.senderName ?: packet.sourceNodeId.take(8)
                    val msgType = chatPayload?.messageType ?: MessageType.TEXT
                    val wireThreadId = chatPayload?.threadId

                    val resolvedThreadId: String
                    val resolvedThreadName: String
                    val resolvedIsGroup: Boolean

                    when {
                        isBroadcast -> {
                            resolvedThreadId = "broadcast"
                            resolvedThreadName = "Broadcast Mesh"
                            resolvedIsGroup = true
                        }
                        isToRescueTeam -> {
                            // Citizen Help message reaching a verified Rescue Team device
                            resolvedThreadId = "$RESCUE_CITIZEN_THREAD_PREFIX${packet.sourceNodeId}"
                            resolvedThreadName = "Help: $msgSenderName"
                            resolvedIsGroup = false
                        }
                        wireThreadId == THREAD_RESCUE_DISPATCH -> {
                            // Responder replying back into Citizen's dedicated Rescue Dispatch thread
                            resolvedThreadId = THREAD_RESCUE_DISPATCH
                            resolvedThreadName = "Rescue: $msgSenderName"
                            resolvedIsGroup = false
                        }
                        else -> {
                            resolvedThreadId = packet.sourceNodeId
                            resolvedThreadName = msgSenderName
                            resolvedIsGroup = false
                        }
                    }

                    if (threadDao != null) {
                        val existingThread = threadDao.getById(resolvedThreadId)
                        if (existingThread == null) {
                            threadDao.insert(
                                ThreadEntity(
                                    id = resolvedThreadId,
                                    name = resolvedThreadName,
                                    participants = listOf(localNodeId, packet.sourceNodeId),
                                    unread = 1,
                                    isGroup = resolvedIsGroup,
                                    createdAt = packet.createdAt
                                )
                            )
                        } else {
                            if (existingThread.name != resolvedThreadName && resolvedThreadName.isNotBlank() && !resolvedIsGroup) {
                                threadDao.insert(existingThread.copy(name = resolvedThreadName, unread = existingThread.unread + 1))
                            } else {
                                threadDao.incrementUnread(resolvedThreadId)
                            }
                        }
                    }

                    messageDao?.insert(
                        MessageEntity(
                            id = chatPayload?.messageId ?: packet.packetId,
                            threadId = resolvedThreadId,
                            fromId = packet.sourceNodeId,
                            fromName = msgSenderName,
                            content = msgContent,
                            type = msgType,
                            timestamp = chatPayload?.timestamp ?: packet.createdAt,
                            status = MessageStatus.DELIVERED,
                            hops = packet.hopCount,
                            encrypted = false
                        )
                    )

                    dtnPacketDao.insert(packet.toEntity(status = PacketStatus.DELIVERED))

                    researchLogDao.insert(
                        ResearchLogEntity(
                            eventType = "PACKET_DELIVERED",
                            packetId = packet.packetId,
                            nodeId = localNodeId,
                            details = "Delivered CHAT packet thread=$resolvedThreadId from ${packet.sourceNodeId}"
                        )
                    )

                    if (isToRescueTeam && isLocalRescueTeam) {
                        _rescueEvents.tryEmit(
                            RescueMeshEvent.IncomingCitizenHelp(
                                packetId = packet.packetId,
                                citizenDeviceId = packet.sourceNodeId,
                                senderName = msgSenderName,
                                preview = msgContent
                            )
                        )
                    }

                    if (packet.ackRequired && !isBroadcast) {
                        val ackPayload = AckPayload(
                            originalPacketId = packet.packetId,
                            originalSenderId = packet.sourceNodeId,
                            acknowledgedAt = System.currentTimeMillis(),
                            responderNodeId = localNodeId,
                            responderName = identityManager.getNodeName()
                        )
                        val ackPacket = DTNPacket(
                            packetId = UUID.randomUUID().toString(),
                            sourceNodeId = localNodeId,
                            destinationNodeId = packet.sourceNodeId,
                            messageType = MESSAGE_TYPE_ACK,
                            priority = Priority.NORMAL,
                            payload = gson.toJson(ackPayload),
                            ackRequired = false,
                            status = PacketStatus.QUEUED
                        )
                        submitPacket(ackPacket)
                    }
                }
                MESSAGE_TYPE_ACK -> {
                    try {
                        val ackPayload = gson.fromJson(packet.payload, AckPayload::class.java)
                        if (ackPayload != null) {
                            val originalPacket = dtnPacketDao.getById(ackPayload.originalPacketId)
                            val isSosOriginal = originalPacket?.messageType == MESSAGE_TYPE_SOS
                            val hasSignature = ackPayload.responderSignature.isNotBlank() ||
                                ackPayload.responderPublicKey.isNotBlank()

                            val signatureValid = if (hasSignature) {
                                ResponderAuthManager.verifyAckSignatureStatic(
                                    originalPacketId = ackPayload.originalPacketId,
                                    originalSenderId = ackPayload.originalSenderId,
                                    responderNodeId = ackPayload.responderNodeId.ifBlank { packet.sourceNodeId },
                                    acknowledgedAt = ackPayload.acknowledgedAt,
                                    responderCredentialType = ackPayload.responderCredentialType,
                                    responderPublicKeyB64 = ackPayload.responderPublicKey,
                                    responderSignatureB64 = ackPayload.responderSignature
                                )
                            } else {
                                // Unsigned ACKs for SOS packets are rejected whenever responderAuthManager is active.
                                !(responderAuthManager != null && isSosOriginal)
                            }

                            if (!signatureValid) {
                                researchLogDao.insert(
                                    ResearchLogEntity(
                                        eventType = "UNVERIFIED_SOS_ACK_REJECTED",
                                        packetId = ackPayload.originalPacketId,
                                        nodeId = packet.sourceNodeId,
                                        details = "Rejected unverified/forged ACK for packet ${ackPayload.originalPacketId} from ${packet.sourceNodeId}"
                                    )
                                )
                            } else {
                                dtnPacketDao.updateStatus(ackPayload.originalPacketId, PacketStatus.ACKNOWLEDGED)
                                messageDao?.updateStatus(ackPayload.originalPacketId, MessageStatus.DELIVERED)
                                val responderDisplay = ackPayload.responderName.ifBlank { "Rescue Unit" }
                                researchLogDao.insert(
                                    ResearchLogEntity(
                                        eventType = if (hasSignature) "RESCUE_ACK_VERIFIED" else "ACK_RECEIVED",
                                        packetId = ackPayload.originalPacketId,
                                        nodeId = packet.sourceNodeId,
                                        details = "Verified ACK ($responderDisplay) for packet ${ackPayload.originalPacketId}"
                                    )
                                )
                                if (isSosOriginal || hasSignature) {
                                    _rescueEvents.tryEmit(
                                        RescueMeshEvent.VerifiedRescueAck(
                                            sosPacketId = ackPayload.originalPacketId,
                                            responderName = responderDisplay,
                                            acknowledgedAt = ackPayload.acknowledgedAt
                                        )
                                    )
                                }
                            }
                        }
                    } catch (e: Exception) {
                        researchLogDao.insert(
                            ResearchLogEntity(
                                eventType = "ACK_PARSE_ERROR",
                                packetId = packet.packetId,
                                nodeId = packet.sourceNodeId,
                                details = "Failed to parse AckPayload: ${e.message}"
                            )
                        )
                    }
                }
                MESSAGE_TYPE_SOS -> {
                    val parsedSos = try {
                        gson.fromJson(packet.payload, SosPayload::class.java)
                    } catch (_: Exception) {
                        null
                    }
                    val senderDisplay = parsedSos?.senderNodeName?.takeIf { it.isNotBlank() }
                        ?: packet.sourceNodeId.take(8)
                    val categoryDisplay = parsedSos?.category?.takeIf { it.isNotBlank() } ?: "SOS Alert"
                    val alertContent = "EMERGENCY SOS [$categoryDisplay] from $senderDisplay"

                    messageDao?.insert(
                        MessageEntity(
                            id = packet.packetId,
                            threadId = "emergency_sos",
                            fromId = packet.sourceNodeId,
                            fromName = senderDisplay,
                            content = alertContent,
                            type = MessageType.SOS,
                            timestamp = packet.createdAt,
                            status = MessageStatus.DELIVERED,
                            hops = packet.hopCount,
                            encrypted = false
                        )
                    )

                    if (isLocalRescueTeam) {
                        // Raw SOS beacons stay in Rescue Dispatch (dtn_packets) and do NOT auto-populate the Messages tab.
                        // When a responder taps Reply or a citizen sends a help chat, a chat thread is opened in ThreadDao.
                        dtnPacketDao.insert(packet.toEntity(status = PacketStatus.DELIVERED))
                        _rescueEvents.tryEmit(
                            RescueMeshEvent.IncomingSos(
                                packetId = packet.packetId,
                                citizenDeviceId = packet.sourceNodeId,
                                senderName = senderDisplay,
                                category = categoryDisplay
                            )
                        )
                    } else {
                        dtnPacketDao.insert(packet.toEntity(status = PacketStatus.STORED))
                    }

                    researchLogDao.insert(
                        ResearchLogEntity(
                            eventType = "SOS_RECEIVED",
                            packetId = packet.packetId,
                            nodeId = packet.sourceNodeId,
                            details = "Inbound SOS received from ${packet.sourceNodeId} rescueLocal=$isLocalRescueTeam"
                        )
                    )
                    // NOTE: Intermediate relay nodes intentionally NEVER auto-emit SOS ACKs.
                }
                MESSAGE_TYPE_SOS_CANCEL -> {
                    try {
                        val cancelPayload = gson.fromJson(packet.payload, SosCancelPayload::class.java)
                        if (cancelPayload != null) {
                            messageDao?.updateStatus(cancelPayload.targetSosPacketId, MessageStatus.CANCELLED)
                            dtnPacketDao.updateStatus(cancelPayload.targetSosPacketId, PacketStatus.CANCELLED)
                            researchLogDao.insert(
                                ResearchLogEntity(
                                    eventType = "SOS_CANCEL_PROCESSED",
                                    packetId = cancelPayload.targetSosPacketId,
                                    nodeId = packet.sourceNodeId,
                                    details = "Processed SOS cancellation for ${cancelPayload.targetSosPacketId} by originator ${cancelPayload.originatorDeviceId}"
                                )
                            )
                        }
                    } catch (e: Exception) {
                        researchLogDao.insert(
                            ResearchLogEntity(
                                eventType = "SOS_CANCEL_PARSE_ERROR",
                                packetId = packet.packetId,
                                nodeId = packet.sourceNodeId,
                                details = "Failed to parse SosCancelPayload: ${e.message}"
                            )
                        )
                    }
                }
                else -> {
                    dtnPacketDao.insert(packet.toEntity(status = PacketStatus.DELIVERED))
                    researchLogDao.insert(
                        ResearchLogEntity(
                            eventType = "PACKET_DELIVERED",
                            packetId = packet.packetId,
                            nodeId = localNodeId,
                            details = "Packet delivered to destination node $localNodeId type=${packet.messageType}"
                        )
                    )
                }
            }
        }

        // 4. Relay & store-carry-forward for packets not strictly finalized at this local node
        val shouldContinueForwarding = when {
            isBroadcast -> true
            isToRescueTeam -> !isLocalRescueTeam
            else -> !packet.destinationNodeId.equals(localNodeId, ignoreCase = true)
        }
        if (shouldContinueForwarding) {
            val keepDeliveredStatus = (isLocalRescueTeam && packet.messageType == MESSAGE_TYPE_SOS)
            val entityForForward = packet.toEntity(
                status = if (keepDeliveredStatus) PacketStatus.DELIVERED else PacketStatus.STORED
            )
            if (!keepDeliveredStatus) {
                dtnPacketDao.insert(entityForForward)
                researchLogDao.insert(
                    ResearchLogEntity(
                        eventType = "PACKET_STORED",
                        packetId = packet.packetId,
                        nodeId = packet.sourceNodeId,
                        details = "Packet stored for forwarding to ${packet.destinationNodeId}"
                    )
                )
            }
            forwardPacketToBestRelay(entityForForward)
        }
    }
}
