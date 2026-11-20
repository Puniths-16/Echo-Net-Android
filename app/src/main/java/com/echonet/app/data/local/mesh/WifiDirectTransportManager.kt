package com.echonet.app.data.local.mesh

import com.echonet.app.data.local.db.dao.DTNPacketDao
import com.echonet.app.data.local.db.dao.ResearchLogDao
import com.echonet.app.data.local.db.entity.DTNPacketEntity
import com.echonet.app.data.local.db.entity.ResearchLogEntity
import com.echonet.app.data.local.identity.IdentityManager
import com.echonet.app.data.model.DTNPacket
import com.echonet.app.data.model.PacketStatus
import com.echonet.app.data.model.TransportState
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.EOFException
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Provider
import javax.inject.Singleton

/**
 * Manages the real application-level TCP transport over Wi-Fi Direct.
 *
 * Phase 4 Multi-Peer Capabilities:
 * - Group Owner (GO) maintains simultaneous connections to multiple Group Clients (GCs).
 * - Each connected peer has an independent socket, receive coroutine, and mutex.
 * - Disconnecting one peer does not terminate others.
 * - Targeted frame transmission via sendPacketToPeer(peerIp, packet).
 * - Intercepts HELLO control messages before DTN queue persistence.
 * - Accurately logs transport and packet telemetry.
 */
@Singleton
open class WifiDirectTransportManager @Inject constructor(
    private val dtnPacketDao: DTNPacketDao,
    private val researchLogDao: ResearchLogDao,
    private val identityManager: IdentityManager,
    private val forwardingEngineProvider: Provider<PacketForwardingEngine>
) {
    data class PeerConnection(
        val socket: Socket,
        var receiveJob: Job = Job(),
        val peerIp: String,
        val sendMutex: Mutex = Mutex()
    )

    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())

    private val _transportState = MutableStateFlow(TransportState.DISCONNECTED)
    val transportState: StateFlow<TransportState> = _transportState.asStateFlow()

    private val connectedPeers = ConcurrentHashMap<String, PeerConnection>()
    private val peerApprovalStates = ConcurrentHashMap<String, Boolean>()

    private var serverSocket: ServerSocket? = null
    private var serverJob: Job? = null
    private var clientJob: Job? = null

    // For testing / manual wiring
    @Volatile
    var customEngine: PacketForwardingEngine? = null

    private fun getEngine(): PacketForwardingEngine? {
        return customEngine ?: try {
            forwardingEngineProvider.get()
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Start TCP Server on port 8988 when this device is Group Owner.
     * Idempotent if server is already listening.
     */
    fun startServer() {
        if (serverSocket?.isClosed == false && serverJob?.isActive == true) {
            return
        }
        closeTransport()

        _transportState.value = TransportState.CONNECTING
        serverJob = scope.launch(Dispatchers.IO) {
            try {
                val server = ServerSocket()
                server.reuseAddress = true
                server.bind(InetSocketAddress(PORT))
                serverSocket = server

                researchLogDao.insert(
                    ResearchLogEntity(
                        eventType = "TRANSPORT_SERVER_LISTENING",
                        details = "TCP ServerSocket listening on port $PORT"
                    )
                )

                while (isActive && !server.isClosed) {
                    val client = server.accept()
                    val remoteIp = client.inetAddress?.hostAddress
                        ?: client.remoteSocketAddress.toString()

                    val peerMutex = Mutex()
                    val peerConn = PeerConnection(socket = client, peerIp = remoteIp, sendMutex = peerMutex)
                    val receiveJob = scope.launch(Dispatchers.IO) {
                        startReceiveLoop(client, remoteIp, peerConn)
                    }
                    peerConn.receiveJob = receiveJob

                    connectedPeers[remoteIp] = peerConn
                    val engine = getEngine()
                    if (engine == null) {
                        peerApprovalStates[remoteIp] = true
                        _transportState.value = TransportState.READY
                    } else {
                        peerApprovalStates[remoteIp] = false
                    }

                    researchLogDao.insert(
                        ResearchLogEntity(
                            eventType = "PEER_CONNECTED",
                            nodeId = remoteIp,
                            details = "Group Owner accepted client socket from $remoteIp:$PORT (awaiting consent)"
                        )
                    )

                    // Trigger app-level consent / HELLO negotiation
                    if (engine != null) {
                        scope.launch(Dispatchers.IO) {
                            try {
                                engine.onTransportSocketOpened(remoteIp)
                            } catch (_: Exception) {}
                        }
                    }
                }
            } catch (e: Exception) {
                if (isActive && _transportState.value != TransportState.DISCONNECTED && connectedPeers.isEmpty()) {
                    _transportState.value = TransportState.FAILED
                    researchLogDao.insert(
                        ResearchLogEntity(
                            eventType = "TRANSPORT_FAILURE",
                            details = "ServerSocket failure: ${e.message}"
                        )
                    )
                }
            }
        }
    }

    /**
     * Connect to the Group Owner's TCP Server on port 8988 when this device is Group Client.
     */
    fun connectToServer(groupOwnerAddress: InetAddress) {
        closeTransport()

        _transportState.value = TransportState.CONNECTING
        clientJob = scope.launch(Dispatchers.IO) {
            val remoteIp = groupOwnerAddress.hostAddress ?: "go"
            var connected = false
            var attempts = 0
            var lastException: Exception? = null

            while (isActive && attempts < 5 && !connected) {
                attempts++
                try {
                    researchLogDao.insert(
                        ResearchLogEntity(
                            eventType = "TRANSPORT_CONNECT_ATTEMPT",
                            details = "Group Client attempting connection to $remoteIp:$PORT attempt=$attempts"
                        )
                    )

                    val socket = Socket()
                    socket.connect(InetSocketAddress(groupOwnerAddress, PORT), CONNECT_TIMEOUT_MS)

                    val peerMutex = Mutex()
                    val peerConn = PeerConnection(socket = socket, peerIp = remoteIp, sendMutex = peerMutex)
                    val receiveJob = scope.launch(Dispatchers.IO) {
                        startReceiveLoop(socket, remoteIp, peerConn)
                    }
                    peerConn.receiveJob = receiveJob

                    connectedPeers[remoteIp] = peerConn
                    val engine = getEngine()
                    if (engine == null) {
                        peerApprovalStates[remoteIp] = true
                        _transportState.value = TransportState.READY
                    } else {
                        peerApprovalStates[remoteIp] = false
                    }
                    connected = true

                    researchLogDao.insert(
                        ResearchLogEntity(
                            eventType = "PEER_CONNECTED",
                            nodeId = remoteIp,
                            details = "Group Client connected to Group Owner at $remoteIp:$PORT on attempt $attempts (awaiting consent)"
                        )
                    )

                    // Trigger app-level consent / HELLO negotiation
                    if (engine != null) {
                        scope.launch(Dispatchers.IO) {
                            try {
                                engine.onTransportSocketOpened(remoteIp)
                            } catch (_: Exception) {}
                        }
                    }
                } catch (e: Exception) {
                    lastException = e
                    if (attempts < 5 && isActive && _transportState.value != TransportState.DISCONNECTED) {
                        delay(500)
                    }
                }
            }

            if (!connected && isActive && _transportState.value != TransportState.DISCONNECTED) {
                _transportState.value = TransportState.FAILED
                researchLogDao.insert(
                    ResearchLogEntity(
                        eventType = "TRANSPORT_FAILURE",
                        details = "Client connection to GO failed after 5 attempts: ${lastException?.message}"
                    )
                )
            }
        }
    }

    /**
     * Sends a DTNPacket specifically to the specified peer IP over its dedicated socket.
     * Returns true if successfully written and flushed, false otherwise.
     */
    open suspend fun sendPacketToPeer(peerIp: String, packet: DTNPacket): Boolean {
        val peer = connectedPeers[peerIp] ?: return false
        val socket = peer.socket
        if (socket.isClosed || !socket.isConnected) {
            return false
        }

        return withContext(Dispatchers.IO) {
            peer.sendMutex.withLock {
                if (socket.isClosed || !socket.isConnected) {
                    return@withContext false
                }
                try {
                    researchLogDao.insert(
                        ResearchLogEntity(
                            eventType = "PACKET_SEND_ATTEMPT",
                            packetId = packet.packetId,
                            nodeId = packet.destinationNodeId,
                            details = "Attempting to send packet to $peerIp type=${packet.messageType} priority=${packet.priority.name}"
                        )
                    )

                    val payloadBytes = PacketSerializer.serialize(packet)
                    PacketFraming.writeFrame(socket.getOutputStream(), payloadBytes)

                    researchLogDao.insert(
                        ResearchLogEntity(
                            eventType = "PACKET_SENT",
                            packetId = packet.packetId,
                            nodeId = packet.destinationNodeId,
                            details = "Packet sent successfully to $peerIp: ${payloadBytes.size} bytes framed"
                        )
                    )
                    true
                } catch (e: Exception) {
                    researchLogDao.insert(
                        ResearchLogEntity(
                            eventType = "TRANSPORT_FAILURE",
                            packetId = packet.packetId,
                            details = "Failed to write frame to peer $peerIp: ${e.message}"
                        )
                    )
                    // Disconnect only this failed peer
                    try { socket.close() } catch (_: Exception) {}
                    val wasRemoved = connectedPeers.remove(peerIp, peer)
                    if (wasRemoved) {
                        getEngine()?.unregisterPeer(peerIp)
                    }

                    if (connectedPeers.isEmpty() && _transportState.value == TransportState.READY) {
                        _transportState.value = TransportState.DISCONNECTED
                    }
                    false
                }
            }
        }
    }

    fun approvePeerSocket(peerIp: String) {
        if (connectedPeers.containsKey(peerIp)) {
            peerApprovalStates[peerIp] = true
            _transportState.value = TransportState.READY
        } else {
            peerApprovalStates[peerIp] = true
        }
    }

    fun isPeerApproved(peerIp: String): Boolean = peerApprovalStates[peerIp] == true

    fun disconnectPeerIp(peerIp: String) {
        peerApprovalStates.remove(peerIp)
        val removed = connectedPeers.remove(peerIp)
        removed?.receiveJob?.cancel()
        try { removed?.socket?.close() } catch (_: Exception) {}
        if (removed != null) {
            getEngine()?.unregisterPeer(peerIp)
        }
        if (connectedPeers.isEmpty() && _transportState.value != TransportState.DISCONNECTED) {
            _transportState.value = TransportState.DISCONNECTED
        }
    }

    /**
     * Transmits pre-session consent control packets (CONNECT_REQUEST / CONNECT_ACCEPT / CONNECT_REJECT)
     * before a socket is promoted to READY/approved.
     */
    open suspend fun sendControlPacketToPeer(peerIp: String, packet: DTNPacket): Boolean {
        return sendPacketToPeer(peerIp, packet)
    }

    /**
     * Sends a DTNPacket. If the peer IP for the destination node is known, targets that peer.
     * Otherwise targets the first approved connected peer.
     */
    suspend fun sendPacket(packet: DTNPacket): Boolean {
        if (_transportState.value != TransportState.READY || connectedPeers.isEmpty()) {
            return false
        }
        val targetIp = getEngine()?.getPeerIpForNode(packet.destinationNodeId)
        if (targetIp != null && connectedPeers.containsKey(targetIp) && isPeerApproved(targetIp)) {
            return sendPacketToPeer(targetIp, packet)
        }
        val firstApprovedIp = connectedPeers.keys.firstOrNull { isPeerApproved(it) } ?: return false
        return sendPacketToPeer(firstApprovedIp, packet)
    }

    private suspend fun startReceiveLoop(socket: Socket, peerIp: String, peerConnection: PeerConnection) {
        val inStream = socket.getInputStream()
        val localNodeId = identityManager.getDeviceId()

        try {
            while (currentCoroutineContext().isActive && !socket.isClosed && socket.isConnected) {
                val payloadBytes = PacketFraming.readFrame(inStream)

                researchLogDao.insert(
                    ResearchLogEntity(
                        eventType = "PACKET_RECEIVED",
                        details = "Read frame of ${payloadBytes.size} bytes from $peerIp"
                    )
                )

                val packet = try {
                    PacketSerializer.deserialize(payloadBytes)
                } catch (e: SerializationException) {
                    researchLogDao.insert(
                        ResearchLogEntity(
                            eventType = "PACKET_DROPPED",
                            details = "Serialization rejection from $peerIp: ${e.message}"
                        )
                    )
                    continue
                }

                // Pre-session consent handshake packets (must NEVER enter DTN queue)
                when (packet.messageType) {
                    PacketForwardingEngine.MESSAGE_TYPE_CONNECT_REQUEST -> {
                        getEngine()?.onConnectionRequestReceived(peerIp, packet.sourceNodeId, packet.payload)
                        continue
                    }
                    PacketForwardingEngine.MESSAGE_TYPE_CONNECT_ACCEPT -> {
                        getEngine()?.onConnectionAcceptedReceived(peerIp, packet.sourceNodeId, packet.payload)
                        continue
                    }
                    PacketForwardingEngine.MESSAGE_TYPE_CONNECT_REJECT -> {
                        getEngine()?.onConnectionRejectedReceived(peerIp, packet.sourceNodeId, packet.payload)
                        continue
                    }
                }

                // Gate HELLO & DTN traffic until mutual consent completes
                if (!isPeerApproved(peerIp)) {
                    researchLogDao.insert(
                        ResearchLogEntity(
                            eventType = "UNAPPROVED_PEER_PACKET_DROPPED",
                            packetId = packet.packetId,
                            nodeId = packet.sourceNodeId,
                            details = "Dropped ${packet.messageType} from unapproved peer $peerIp"
                        )
                    )
                    continue
                }

                // Phase 4 HELLO intercept: must NOT enter DTNPacketDao or normal packet forwarding!
                if (packet.messageType == PacketForwardingEngine.MESSAGE_TYPE_HELLO) {
                    val peerNodeId = packet.sourceNodeId
                    getEngine()?.onHelloReceived(peerIp, peerNodeId, packet.payload)
                    continue
                }

                researchLogDao.insert(
                    ResearchLogEntity(
                        eventType = "PACKET_VALIDATED",
                        packetId = packet.packetId,
                        nodeId = packet.sourceNodeId,
                        details = "Validated packet source=${packet.sourceNodeId} dest=${packet.destinationNodeId} priority=${packet.priority.name}"
                    )
                )

                val now = System.currentTimeMillis()
                val validation = validatePacket(
                    packet = packet,
                    currentTime = now,
                    localNodeId = localNodeId,
                    packetExists = { id -> dtnPacketDao.getById(id) != null }
                )

                when (validation) {
                    is PacketValidationResult.Dropped -> {
                        val dropEventType = if (validation.reason.startsWith("DUPLICATE")) {
                            "PACKET_DROPPED_DUPLICATE"
                        } else if (validation.reason.startsWith("EXPIRED")) {
                            "PACKET_EXPIRED"
                        } else if (validation.reason.startsWith("MAX_HOPS")) {
                            "PACKET_FAILED"
                        } else {
                            "PACKET_DROPPED"
                        }

                        researchLogDao.insert(
                            ResearchLogEntity(
                                eventType = dropEventType,
                                packetId = packet.packetId,
                                nodeId = packet.sourceNodeId,
                                details = validation.reason
                            )
                        )
                    }
                    is PacketValidationResult.Valid -> {
                        val engine = getEngine()
                        if (engine != null) {
                            engine.onPacketReceived(packet, peerIp)
                        } else {
                            val entity = packet.toEntity(status = validation.targetStatus)
                            dtnPacketDao.insert(entity)

                            if (validation.targetStatus == PacketStatus.DELIVERED) {
                                researchLogDao.insert(
                                    ResearchLogEntity(
                                        eventType = "PACKET_DELIVERED",
                                        packetId = packet.packetId,
                                        nodeId = localNodeId,
                                        details = "Packet delivered to destination node $localNodeId from ${packet.sourceNodeId}"
                                    )
                                )
                            } else {
                                researchLogDao.insert(
                                    ResearchLogEntity(
                                        eventType = "PACKET_STORED",
                                        packetId = packet.packetId,
                                        nodeId = packet.sourceNodeId,
                                        details = "Packet stored for forwarding to ${packet.destinationNodeId}"
                                    )
                                )
                            }
                        }
                    }
                }
            }
        } catch (_: EOFException) {
            // Stream ended cleanly by peer
        } catch (e: FramingException) {
            researchLogDao.insert(
                ResearchLogEntity(
                    eventType = "PACKET_DROPPED",
                    details = "Framing error from $peerIp: ${e.message}"
                )
            )
        } catch (_: IOException) {
            // Socket disconnected
        } finally {
            try {
                socket.close()
            } catch (_: Exception) {}

            peerApprovalStates.remove(peerIp)
            val wasRemoved = connectedPeers.remove(peerIp, peerConnection)
            if (wasRemoved) {
                getEngine()?.unregisterPeer(peerIp)
            }

            scope.launch(Dispatchers.IO) {
                researchLogDao.insert(
                    ResearchLogEntity(
                        eventType = "PEER_DISCONNECTED",
                        nodeId = peerIp,
                        details = "Peer $peerIp disconnected"
                    )
                )

                if (connectedPeers.isEmpty() && _transportState.value != TransportState.DISCONNECTED) {
                    _transportState.value = TransportState.DISCONNECTED
                    researchLogDao.insert(
                        ResearchLogEntity(
                            eventType = "TRANSPORT_DISCONNECTED",
                            details = "All transport sockets closed"
                        )
                    )
                }
            }
        }
    }

    /**
     * Gracefully closes all active sockets, server sockets, and IO loops.
     */
    fun closeTransport() {
        serverJob?.cancel()
        serverJob = null
        clientJob?.cancel()
        clientJob = null

        for ((peerIp, peer) in connectedPeers) {
            peerApprovalStates.remove(peerIp)
            peer.receiveJob?.cancel()
            try {
                peer.socket.close()
            } catch (_: Exception) {}
            getEngine()?.unregisterPeer(peerIp)
        }
        connectedPeers.clear()
        peerApprovalStates.clear()

        try {
            serverSocket?.close()
        } catch (_: Exception) {}
        serverSocket = null

        if (_transportState.value != TransportState.DISCONNECTED) {
            _transportState.value = TransportState.DISCONNECTED
            scope.launch(Dispatchers.IO) {
                researchLogDao.insert(
                    ResearchLogEntity(
                        eventType = "TRANSPORT_DISCONNECTED",
                        details = "Transport explicitly closed"
                    )
                )
            }
        }
    }

    // Helper functions for testing and status queries
    fun getConnectedPeersCount(): Int = connectedPeers.size
    fun isPeerConnected(peerIp: String): Boolean = connectedPeers.containsKey(peerIp)
    fun getConnectedPeerIps(): Set<String> = connectedPeers.keys.toSet()

    internal fun registerPeerForTesting(peerIp: String, socket: Socket, receiveJob: Job): PeerConnection {
        val conn = PeerConnection(socket, receiveJob, peerIp)
        connectedPeers[peerIp] = conn
        peerApprovalStates[peerIp] = true
        _transportState.value = TransportState.READY
        return conn
    }

    internal fun removePeerForTesting(peerIp: String) {
        peerApprovalStates.remove(peerIp)
        val peer = connectedPeers.remove(peerIp)
        peer?.receiveJob?.cancel()
        try { peer?.socket?.close() } catch (_: Exception) {}
        if (connectedPeers.isEmpty()) {
            _transportState.value = TransportState.DISCONNECTED
        }
    }

    companion object {
        const val PORT = 8988
        const val CONNECT_TIMEOUT_MS = 5000

        sealed class PacketValidationResult {
            data class Valid(val targetStatus: PacketStatus) : PacketValidationResult()
            data class Dropped(val reason: String) : PacketValidationResult()
        }

        suspend fun validatePacket(
            packet: DTNPacket,
            currentTime: Long,
            localNodeId: String,
            packetExists: suspend (String) -> Boolean
        ): PacketValidationResult {
            // 1. TTL Check: Reject if expired
            val ttlMs = if (packet.ttl < 10_000_000L) packet.ttl * 1000L else packet.ttl
            if (currentTime > packet.createdAt + ttlMs) {
                return PacketValidationResult.Dropped("EXPIRED: currentTime=$currentTime > createdAt=${packet.createdAt} + ttlMs=$ttlMs")
            }

            // 2. Hop Count Check: Reject if hopCount >= maxHopCount
            if (packet.hopCount >= packet.maxHopCount) {
                return PacketValidationResult.Dropped("MAX_HOPS_EXCEEDED: hopCount=${packet.hopCount} >= maxHopCount=${packet.maxHopCount}")
            }

            // 3. Duplicate Check: Reject if packetId already exists in database
            if (packetExists(packet.packetId)) {
                return PacketValidationResult.Dropped("DUPLICATE_PACKET_ID: packetId=${packet.packetId} already stored")
            }

            // 4. Local vs Non-Local Destination:
            val targetStatus = if (packet.destinationNodeId.equals(localNodeId, ignoreCase = true)) {
                PacketStatus.DELIVERED
            } else {
                PacketStatus.STORED
            }

            return PacketValidationResult.Valid(targetStatus)
        }

        fun DTNPacket.toEntity(status: PacketStatus): DTNPacketEntity {
            val ttlMs = if (ttl < 10_000_000L) ttl * 1000L else ttl
            return DTNPacketEntity(
                packetId = packetId,
                sourceNodeId = sourceNodeId,
                destinationNodeId = destinationNodeId,
                messageType = messageType,
                priority = priority,
                createdAt = createdAt,
                ttl = ttl,
                expiresAt = createdAt + ttlMs,
                hopCount = hopCount,
                maxHopCount = maxHopCount,
                ackRequired = ackRequired,
                retryCount = retryCount,
                payload = payload,
                nonce = nonce,
                protocolVersion = protocolVersion,
                status = status
            )
        }
    }
}
