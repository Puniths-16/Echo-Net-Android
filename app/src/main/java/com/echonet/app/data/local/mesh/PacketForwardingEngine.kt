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
import com.echonet.app.data.model.DTNPacket
import com.echonet.app.data.model.MessageStatus
import com.echonet.app.data.model.MessageType
import com.echonet.app.data.model.PacketStatus
import com.echonet.app.data.model.Priority
import com.echonet.app.data.model.TrustState
import com.google.gson.Gson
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
    val deviceAddress: String? = null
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
    val responderName: String = ""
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
 * Decentralized MANET packet forwarding engine.
 *
 * Responsibilities:
 * - Startup recovery of stuck FORWARDING packets.
 * - Out-of-band peer identity exchange via HELLO control packets (JSON payload with ECDH key derivation).
 * - Multi-hop forwarding via RelayCandidate scoring heuristics.
 * - Originator loop prevention (do not forward packet back to sourceNodeId).
 * - "BROADCAST" packet distribution to connected peers.
 * - Thread-safe in-memory LRU cache duplicate suppression (500 entries).
 * - Bounded TTL decrement and hop count enforcement (maxHopCount default 10).
 * - Atomic hop count reversion on transmission failure to prevent false packet expiration.
 * - State management and research event logging.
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
    private val threadDao: ThreadDao? = null
) {
    private val peerIpToNodeId = ConcurrentHashMap<String, String>()
    private val nodeIdToPeerIp = ConcurrentHashMap<String, String>()
    private val gson = Gson()

    @Volatile
    var customDiscoveryManager: WifiDirectDiscoveryManager? = null

    private fun getDiscoveryManager(): WifiDirectDiscoveryManager? {
        return customDiscoveryManager ?: try {
            wifiDirectDiscoveryManagerProvider?.get()
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Thread-safe bounded LRU Set for duplicate suppression.
     */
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
    }

    /**
     * Recovers packets stuck in FORWARDING on startup by resetting them to STORED,
     * and marks unacknowledged active expired packets as EXPIRED.
     */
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

    /**
     * Registers a mapping between peer IP and echoNetNodeId.
     */
    fun registerPeerNodeId(peerIp: String, nodeId: String) {
        peerIpToNodeId[peerIp] = nodeId
        nodeIdToPeerIp[nodeId] = peerIp
    }

    /**
     * Removes a peer mapping when disconnected.
     */
    fun unregisterPeer(peerIp: String) {
        val nodeId = peerIpToNodeId.remove(peerIp)
        if (nodeId != null) {
            nodeIdToPeerIp.remove(nodeId)
        }
    }

    fun getPeerIpForNode(nodeId: String): String? = nodeIdToPeerIp[nodeId]

    fun getNodeForPeerIp(peerIp: String): String? = peerIpToNodeId[peerIp]

    fun getConnectedPeers(): Map<String, String> = HashMap(nodeIdToPeerIp)

    /**
     * Constructs and sends an out-of-band HELLO control message to a connected peer.
     * Contains cryptographic public key, friendly node name, capabilities, and device address.
     * HELLO messages are control packets and must never enter persistent DTN storage.
     */
    suspend fun sendHello(peerIp: String, deviceAddress: String? = null): Boolean {
        val identity = identityManager.getIdentitySync()
        val localNodeId = identity?.deviceId ?: identityManager.getDeviceId()
        val nodeName = identity?.nodeName ?: identityManager.getNodeName()
        val publicKeyB64 = if (identity?.publicKey != null && identity.publicKey.isNotEmpty()) {
            Base64.getEncoder().encodeToString(identity.publicKey)
        } else {
            ""
        }

        val helloPayload = HelloPayload(
            nodeName = nodeName,
            publicKey = publicKeyB64,
            capabilities = listOf("WIFI_DIRECT", "BLE"),
            deviceAddress = deviceAddress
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
                details = "Sent HELLO to peer $peerIp containing localNodeId=$localNodeId nodeName=$nodeName"
            )
        )

        return transportManager.sendPacketToPeer(peerIp, helloPacket)
    }

    /**
     * Handles receipt of a HELLO control message from a peer.
     * Performs ECDH key agreement to derive shared secret, records peer in peer_identities,
     * reconciles hardware MAC to UUID in mesh_nodes, and drains forwardable packets.
     */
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

                    if (publicKeyBytes != null && peerIdentityDao != null) {
                        val peerIdentity = PeerIdentityEntity(
                            deviceId = peerNodeId,
                            nodeName = helloPayload.nodeName,
                            publicKey = publicKeyBytes,
                            sessionKey = sessionKey,
                            keyExchangeComplete = (sessionKey != null),
                            trustState = TrustState.UNVERIFIED,
                            trusted = false,
                            lastSeen = System.currentTimeMillis()
                        )
                        peerIdentityDao.upsert(peerIdentity)
                    }

                    val targetMac = helloPayload.deviceAddress
                    if (!targetMac.isNullOrBlank()) {
                        getDiscoveryManager()?.recordPeerNodeId(targetMac, peerNodeId)
                    }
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

    /**
     * Triggered when contact is established and the peer's echoNetNodeId is verified.
     * Drains stored and queued packets destined directly for [peerNodeId] or "BROADCAST".
     */
    suspend fun onContactEstablished(peerNodeId: String, peerIp: String) {
        val now = System.currentTimeMillis()
        val forwardable = dtnPacketDao.getForwardableToOrBroadcast(peerNodeId, now)
        for (entity in forwardable) {
            // Originator loop protection: do not forward packet to its source
            if (entity.sourceNodeId != peerNodeId) {
                forwardSinglePacket(entity, peerIp, peerNodeId)
            }
        }
    }

    /**
     * Evaluates and forwards a single packet to [peerNodeId].
     * Supports direct destination delivery, intermediate multi-hop relaying, and broadcast forwarding.
     */
    suspend fun forwardSinglePacket(
        packet: DTNPacketEntity,
        peerIp: String,
        peerNodeId: String
    ): Boolean {
        val current = dtnPacketDao.getById(packet.packetId) ?: return false
        val isBroadcast = current.destinationNodeId.equals("BROADCAST", ignoreCase = true)

        // Concurrency guard: reject if already in FORWARDING status (unless broadcast packet targeting a new peer)
        if (!isBroadcast && current.status == PacketStatus.FORWARDING) {
            return false
        }

        // Originator loop protection: do not forward back to originator
        if (current.sourceNodeId == peerNodeId) {
            return false
        }

        // Per-peer tracking for broadcast vs global duplicate suppression for unicast
        if (isBroadcast) {
            if (hasForwardedToPeer(peerNodeId, current.packetId)) {
                researchLogDao.insert(
                    ResearchLogEntity(
                        eventType = "PACKET_DUPLICATE_DROPPED",
                        packetId = current.packetId,
                        nodeId = peerNodeId,
                        details = "Broadcast packet ${current.packetId} already forwarded to peer $peerNodeId"
                    )
                )
                return false
            }
        } else {
            // Global seenPacketIds must be used for inbound deduplication, NOT for blocking outbound broadcast dissemination to distinct peers.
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

        // 1. TTL Check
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

        // 2. Hop Count Check
        val newHopCount = if (isBroadcast && (current.status == PacketStatus.FORWARDING || current.status == PacketStatus.RELAYED)) {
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

        // 3. Construct RelayCandidate & evaluate scoring heuristic
        val isDirect = (peerNodeId == current.destinationNodeId)
        val isEmergency = (current.priority == Priority.SOS || current.priority == Priority.CRITICAL_SOS)
        val nodeInfo = meshNodeDao?.getById(peerNodeId)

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
        if (!candidate.isEligible(isBroadcast, isEmergency)) {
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

        // 4. Concurrency & status update before transmission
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

        // 5. Construct relay packet with preserved ID, decremented TTL, and incremented hopCount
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

        // 6. Transmit over TCP to specific peer
        val success = transportManager.sendPacketToPeer(peerIp, relayPacket)

        if (success) {
            markSeen(current.packetId, current.nonce)
            if (isBroadcast) {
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
            // Revert status AND hop count on send failure to prevent false packet expiration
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

    /**
     * Forwards a packet to the best available connected relay or broadcasts to all peers.
     */
    suspend fun forwardPacketToBestRelay(packet: DTNPacketEntity): Boolean {
        val peers = getConnectedPeers()
        if (peers.isEmpty()) return false

        // 1. Direct destination check
        val directIp = peers[packet.destinationNodeId]
        if (directIp != null) {
            return forwardSinglePacket(packet, directIp, packet.destinationNodeId)
        }

        // 2. Broadcast handling: forward to all connected peers except originator
        if (packet.destinationNodeId.equals("BROADCAST", ignoreCase = true)) {
            var anySuccess = false
            for ((nodeId, peerIp) in peers) {
                if (nodeId != packet.sourceNodeId && !hasForwardedToPeer(nodeId, packet.packetId)) {
                    val sent = forwardSinglePacket(packet, peerIp, nodeId)
                    if (sent) anySuccess = true
                }
            }
            return anySuccess
        }

        // 3. Multi-hop: score all connected candidate peers except originator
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
            .filter { it.isEligible(isBroadcast = false, isEmergency = (packet.priority == Priority.SOS || packet.priority == Priority.CRITICAL_SOS)) }
            .sortedByDescending { it.calculateScore() }

        val best = candidates.firstOrNull() ?: return false
        return forwardSinglePacket(packet, best.peerIp, best.echoNetNodeId)
    }

    /**
     * Durability-first packet submission.
     * Inserts the packet into Room dtn_packets as QUEUED before evaluating connected peers or network transmission.
     */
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
     * Inbound packet dispatch pipeline for packets received from wire transport.
     * Dispatches packets destined for local node or broadcast (CHAT, ACK, SOS, SOS_CANCEL),
     * and relays/stores packets destined for intermediate/remote hops.
     */
    suspend fun onPacketReceived(packet: DTNPacket, peerIp: String? = null) {
        val now = System.currentTimeMillis()
        val localNodeId = identityManager.getDeviceId()

        // 1. Duplicate suppression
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

        // 2. TTL & Expiration Check
        val ttlMs = if (packet.ttl < 10_000_000L) packet.ttl * 1000L else packet.ttl
        if (packet.ttl <= 0L || now > packet.createdAt + ttlMs) {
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

        // 3. Hop count check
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
        val isForLocalNode = packet.destinationNodeId.equals(localNodeId, ignoreCase = true) || isBroadcast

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
                    val threadId = if (isBroadcast) "broadcast" else packet.sourceNodeId

                    // Ensure ThreadEntity exists or increment unread
                    if (threadDao != null) {
                        val existingThread = threadDao.getById(threadId)
                        if (existingThread == null) {
                            threadDao.insert(
                                ThreadEntity(
                                    id = threadId,
                                    name = if (isBroadcast) "Broadcast Mesh" else msgSenderName,
                                    participants = listOf(localNodeId, packet.sourceNodeId),
                                    unread = 1,
                                    isGroup = isBroadcast,
                                    createdAt = packet.createdAt
                                )
                            )
                        } else {
                            threadDao.incrementUnread(threadId)
                        }
                    }

                    // Insert MessageEntity into messageDao with status DELIVERED
                    messageDao?.insert(
                        MessageEntity(
                            id = chatPayload?.messageId ?: packet.packetId,
                            threadId = threadId,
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

                    // Insert into dtn_packets with status DELIVERED
                    dtnPacketDao.insert(packet.toEntity(status = PacketStatus.DELIVERED))

                    researchLogDao.insert(
                        ResearchLogEntity(
                            eventType = "PACKET_DELIVERED",
                            packetId = packet.packetId,
                            nodeId = localNodeId,
                            details = "Delivered CHAT packet to local node from ${packet.sourceNodeId}"
                        )
                    )

                    // Return delivery ACK if unicast and ackRequired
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
                            dtnPacketDao.updateStatus(ackPayload.originalPacketId, PacketStatus.ACKNOWLEDGED)
                            messageDao?.updateStatus(ackPayload.originalPacketId, MessageStatus.DELIVERED)
                            researchLogDao.insert(
                                ResearchLogEntity(
                                    eventType = "ACK_RECEIVED",
                                    packetId = ackPayload.originalPacketId,
                                    nodeId = packet.sourceNodeId,
                                    details = "Received ACK from ${packet.sourceNodeId} for packet ${ackPayload.originalPacketId}"
                                )
                            )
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
                    val alertContent = "EMERGENCY SOS: ${packet.payload}"
                    messageDao?.insert(
                        MessageEntity(
                            id = packet.packetId,
                            threadId = "emergency_sos",
                            fromId = packet.sourceNodeId,
                            fromName = "SOS Alert",
                            content = alertContent,
                            type = MessageType.SOS,
                            timestamp = packet.createdAt,
                            status = MessageStatus.DELIVERED,
                            hops = packet.hopCount,
                            encrypted = false
                        )
                    )
                    dtnPacketDao.insert(packet.toEntity(status = PacketStatus.DELIVERED))

                    researchLogDao.insert(
                        ResearchLogEntity(
                            eventType = "SOS_RECEIVED",
                            packetId = packet.packetId,
                            nodeId = packet.sourceNodeId,
                            details = "Inbound SOS received from ${packet.sourceNodeId}"
                        )
                    )

                    if (packet.ackRequired && !packet.sourceNodeId.equals(localNodeId, ignoreCase = true)) {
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
                            priority = Priority.CRITICAL_SOS,
                            payload = gson.toJson(ackPayload),
                            ackRequired = false,
                            status = PacketStatus.QUEUED
                        )
                        submitPacket(ackPacket)
                    }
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
                    // Standard delivery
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

        // 4. If packet is not for local node (or is broadcast destined for the whole mesh), store and forward
        if (!packet.destinationNodeId.equals(localNodeId, ignoreCase = true)) {
            val storedEntity = packet.toEntity(status = PacketStatus.STORED)
            dtnPacketDao.insert(storedEntity)
            researchLogDao.insert(
                ResearchLogEntity(
                    eventType = "PACKET_STORED",
                    packetId = packet.packetId,
                    nodeId = packet.sourceNodeId,
                    details = "Packet stored for forwarding to ${packet.destinationNodeId}"
                )
            )
            forwardPacketToBestRelay(storedEntity)
        }
    }
}
