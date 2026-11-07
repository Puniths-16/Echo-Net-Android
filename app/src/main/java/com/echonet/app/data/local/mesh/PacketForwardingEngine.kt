package com.echonet.app.data.local.mesh

import com.echonet.app.data.local.db.dao.DTNPacketDao
import com.echonet.app.data.local.db.dao.ForwardingEventDao
import com.echonet.app.data.local.db.dao.ResearchLogDao
import com.echonet.app.data.local.db.entity.DTNPacketEntity
import com.echonet.app.data.local.db.entity.ForwardingEventEntity
import com.echonet.app.data.local.db.entity.ResearchLogEntity
import com.echonet.app.data.local.identity.IdentityManager
import com.echonet.app.data.model.DTNPacket
import com.echonet.app.data.model.PacketStatus
import com.echonet.app.data.model.Priority
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Deterministic application-level packet forwarding engine for Phase 4 multi-hop routing.
 *
 * Responsibilities:
 * - Startup recovery of stuck FORWARDING packets.
 * - Peer identity registration via HELLO control messages.
 * - Deterministic direct-destination forwarding (peerNodeId == destinationNodeId).
 * - Hop count increment and max-hop enforcement.
 * - TTL validation prior to transmission.
 * - State management and research event logging.
 */
@Singleton
class PacketForwardingEngine @Inject constructor(
    private val dtnPacketDao: DTNPacketDao,
    private val forwardingEventDao: ForwardingEventDao,
    private val researchLogDao: ResearchLogDao,
    private val identityManager: IdentityManager,
    private val transportManager: WifiDirectTransportManager
) {
    private val peerIpToNodeId = ConcurrentHashMap<String, String>()
    private val nodeIdToPeerIp = ConcurrentHashMap<String, String>()

    companion object {
        const val MESSAGE_TYPE_HELLO = "HELLO"
    }

    /**
     * Recovers packets stuck in FORWARDING on startup by resetting them to STORED.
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
        dtnPacketDao.deleteExpired(System.currentTimeMillis())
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

    /**
     * Constructs and sends a Phase 4 HELLO control message to a connected peer.
     * HELLO messages are control packets and must never enter persistent DTN storage.
     */
    suspend fun sendHello(peerIp: String): Boolean {
        val localNodeId = identityManager.getDeviceId()
        val helloPacket = DTNPacket(
            packetId = UUID.randomUUID().toString(),
            sourceNodeId = localNodeId,
            destinationNodeId = "BROADCAST",
            messageType = MESSAGE_TYPE_HELLO,
            payload = localNodeId,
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
                details = "Sent HELLO to peer $peerIp containing localNodeId=$localNodeId"
            )
        )

        return transportManager.sendPacketToPeer(peerIp, helloPacket)
    }

    /**
     * Handles receipt of a HELLO control message from a peer.
     */
    suspend fun onHelloReceived(peerIp: String, peerNodeId: String) {
        registerPeerNodeId(peerIp, peerNodeId)
        researchLogDao.insert(
            ResearchLogEntity(
                eventType = "HELLO_RECEIVED",
                nodeId = peerNodeId,
                details = "Learned identity $peerNodeId for peer IP $peerIp via HELLO"
            )
        )
        onContactEstablished(peerNodeId, peerIp)
    }

    /**
     * Triggered when contact is established and the peer's echoNetNodeId is verified.
     * Drains stored and queued packets destined directly for [peerNodeId].
     */
    suspend fun onContactEstablished(peerNodeId: String, peerIp: String) {
        val now = System.currentTimeMillis()
        val forwardable = dtnPacketDao.getForwardableTo(peerNodeId, now)
        for (entity in forwardable) {
            forwardSinglePacket(entity, peerIp, peerNodeId)
        }
    }

    /**
     * Evaluates and forwards a single packet directly to [peerNodeId].
     */
    suspend fun forwardSinglePacket(
        packet: DTNPacketEntity,
        peerIp: String,
        peerNodeId: String
    ): Boolean {
        // Concurrency guard: reject if already in FORWARDING status
        val current = dtnPacketDao.getById(packet.packetId) ?: return false
        if (current.status == PacketStatus.FORWARDING) {
            return false
        }

        // Phase 4 deterministic rule: forward ONLY if peer is exact destination
        if (current.destinationNodeId != peerNodeId) {
            return false
        }

        val now = System.currentTimeMillis()
        val ttlMs = if (current.ttl < 10_000_000L) current.ttl * 1000L else current.ttl

        // 1. TTL Check
        if (now > current.createdAt + ttlMs || now > current.expiresAt) {
            dtnPacketDao.updateStatus(current.packetId, PacketStatus.EXPIRED)
            researchLogDao.insert(
                ResearchLogEntity(
                    eventType = "PACKET_EXPIRED",
                    packetId = current.packetId,
                    nodeId = peerNodeId,
                    details = "Packet expired before forwarding: now=$now createdAt=${current.createdAt} expiresAt=${current.expiresAt}"
                )
            )
            return false
        }

        // 2. Hop Count Check
        val newHopCount = current.hopCount + 1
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

        // 3. Construct RelayCandidate (Phase 4 direct destination)
        val candidate = RelayCandidate(
            echoNetNodeId = peerNodeId,
            peerIp = peerIp,
            isDirectDestination = (peerNodeId == current.destinationNodeId),
            lastSeenMs = now
        )
        if (!candidate.isDirectDestination) {
            return false
        }

        // 4. Concurrency & status update before transmission
        val originalStatus = current.status
        dtnPacketDao.updateStatus(current.packetId, PacketStatus.FORWARDING)
        dtnPacketDao.updateHopCount(current.packetId, newHopCount)

        val localNodeId = identityManager.getDeviceId()
        researchLogDao.insert(
            ResearchLogEntity(
                eventType = "PACKET_FORWARDING_ATTEMPT",
                packetId = current.packetId,
                nodeId = peerNodeId,
                details = "Forwarding attempt to $peerIp ($peerNodeId), newHopCount=$newHopCount"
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
                decisionScore = 0.0,
                success = true
            )
        )

        // 5. Construct relay packet with preserved ID and incremented hopCount
        val relayPacket = DTNPacket(
            packetId = current.packetId,
            sourceNodeId = current.sourceNodeId,
            destinationNodeId = current.destinationNodeId,
            messageType = current.messageType,
            priority = current.priority,
            createdAt = current.createdAt,
            ttl = current.ttl,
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
                    decisionScore = 0.0,
                    success = true
                )
            )
            // Kept as FORWARDING on relay B until destination ACK in Phase 5
            return true
        } else {
            // Revert status on send failure
            dtnPacketDao.updateStatus(current.packetId, originalStatus)
            researchLogDao.insert(
                ResearchLogEntity(
                    eventType = "PACKET_FORWARDING_FAILED",
                    packetId = current.packetId,
                    nodeId = peerNodeId,
                    details = "Packet forwarding to $peerIp failed, reverted to $originalStatus"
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
                    decisionScore = 0.0,
                    success = false,
                    failureReason = "TCP send to $peerIp returned false"
                )
            )
            return false
        }
    }
}
