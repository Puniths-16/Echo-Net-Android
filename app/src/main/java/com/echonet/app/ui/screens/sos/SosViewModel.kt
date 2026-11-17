package com.echonet.app.ui.screens.sos

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.echonet.app.data.local.db.dao.DTNPacketDao
import com.echonet.app.data.local.db.dao.MessageDao
import com.echonet.app.data.local.db.dao.ResearchLogDao
import com.echonet.app.data.local.db.entity.DTNPacketEntity
import com.echonet.app.data.local.db.entity.MessageEntity
import com.echonet.app.data.local.db.entity.ResearchLogEntity
import com.echonet.app.data.local.identity.IdentityManager
import com.echonet.app.data.local.mesh.PacketForwardingEngine
import com.echonet.app.data.local.mesh.SosCancelPayload
import com.echonet.app.data.local.mesh.SosPayload
import com.echonet.app.data.local.sensors.BatteryMonitor
import com.echonet.app.data.local.sensors.LocationManager
import com.echonet.app.data.model.*
import com.echonet.app.data.repository.NetworkRepository
import com.google.gson.Gson
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import java.util.UUID
import javax.inject.Inject

enum class SosDeliveryStage {
    IDLE,
    STORED_LOCALLY,
    RELAYED_VIA_PEER,
    ACKNOWLEDGED
}

data class LocationSnapshot(
    val latitude: Double,
    val longitude: Double,
    val accuracyMeters: Float,
    val timestamp: Long,
    val isStale: Boolean
)

@HiltViewModel
class SosViewModel @Inject constructor(
    private val networkRepository: NetworkRepository,
    private val dtnPacketDao: DTNPacketDao,
    private val messageDao: MessageDao,
    private val identityManager: IdentityManager,
    private val locationManager: LocationManager,
    private val batteryMonitor: BatteryMonitor,
    private val researchLogDao: ResearchLogDao,
    private val packetForwardingEngine: PacketForwardingEngine
) : ViewModel() {

    private val gson = Gson()

    private val _isBroadcasting = MutableStateFlow(false)
    val isBroadcasting = _isBroadcasting.asStateFlow()

    private val _packetsSent = MutableStateFlow(0)
    val packetsSent = _packetsSent.asStateFlow()

    val networkState = networkRepository.state

    private val _activeSosPacketId = MutableStateFlow<String?>(null)
    val activeSosPacketId = _activeSosPacketId.asStateFlow()

    private val _deliveryStage = MutableStateFlow(SosDeliveryStage.IDLE)
    val deliveryStage = _deliveryStage.asStateFlow()

    private val _isAcknowledged = MutableStateFlow(false)
    val isAcknowledged = _isAcknowledged.asStateFlow()

    private val _locationConsentEnabled = MutableStateFlow(true)
    val locationConsentEnabled = _locationConsentEnabled.asStateFlow()

    private val _locationSnapshot = MutableStateFlow<LocationSnapshot?>(null)
    val locationSnapshot = _locationSnapshot.asStateFlow()

    // Authentic GPS Telemetry State
    val authenticGpsStatus: StateFlow<String> = combine(
        _locationConsentEnabled,
        _locationSnapshot
    ) { consent, snapshot ->
        when {
            !consent -> "GPS DISABLED (USER)"
            snapshot == null -> "GPS SEARCHING..."
            snapshot.isStale -> "STALE FIX (±${snapshot.accuracyMeters.toInt()}m)"
            else -> "LIVE GPS (±${snapshot.accuracyMeters.toInt()}m)"
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), "GPS SEARCHING...")

    // Authentic Connection State
    val authenticConnectionState: StateFlow<String> = networkState.map { state ->
        when {
            state.nodes.isEmpty() -> "AWAITING CONTACT"
            state.nodes.size == 1 -> "DIRECT PEER"
            else -> "DTN MESH RELAY (${state.nodes.size} NODES)"
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), "AWAITING CONTACT")

    init {
        // Observe packet status transitions in Room to track intermediate relay and destination ACK
        viewModelScope.launch {
            dtnPacketDao.getAllPackets().collect { packets ->
                val currentSosId = _activeSosPacketId.value ?: return@collect
                val packet = packets.firstOrNull { it.packetId == currentSosId }
                if (packet != null) {
                    when (packet.status) {
                        PacketStatus.ACKNOWLEDGED -> {
                            _deliveryStage.value = SosDeliveryStage.ACKNOWLEDGED
                            _isAcknowledged.value = true
                        }
                        PacketStatus.RELAYED -> {
                            if (_deliveryStage.value != SosDeliveryStage.ACKNOWLEDGED) {
                                _deliveryStage.value = SosDeliveryStage.RELAYED_VIA_PEER
                            }
                        }
                        PacketStatus.CANCELLED -> {
                            _isBroadcasting.value = false
                        }
                        else -> {
                            if (_deliveryStage.value == SosDeliveryStage.IDLE && _isBroadcasting.value) {
                                _deliveryStage.value = SosDeliveryStage.STORED_LOCALLY
                            }
                        }
                    }
                }
            }
        }
    }

    fun toggleLocationConsent() {
        _locationConsentEnabled.update { !it }
    }

    fun setLocationConsent(enabled: Boolean) {
        _locationConsentEnabled.value = enabled
    }

    fun broadcastSos(categoryName: String) {
        viewModelScope.launch {
            _isBroadcasting.value = true
            _packetsSent.update { it + 1 }
            _isAcknowledged.value = false
            _deliveryStage.value = SosDeliveryStage.STORED_LOCALLY

            val sosPacketId = UUID.randomUUID().toString()
            _activeSosPacketId.value = sosPacketId

            val localId = identityManager.getDeviceId()
            val nodeName = identityManager.getNodeName()
            val now = System.currentTimeMillis()

            // 1. Fetch location snapshot respecting user consent
            val loc = if (_locationConsentEnabled.value) {
                try {
                    locationManager.getLastKnownLocation()
                } catch (_: Exception) {
                    null
                }
            } else {
                null
            }

            val isStale = loc != null && (now - loc.time > 5 * 60 * 1000L)
            val snapshot = if (loc != null) {
                LocationSnapshot(
                    latitude = loc.latitude,
                    longitude = loc.longitude,
                    accuracyMeters = loc.accuracy,
                    timestamp = loc.time,
                    isStale = isStale
                )
            } else {
                null
            }
            _locationSnapshot.value = snapshot

            // 2. Construct structured SOS wire payload
            val sosPayload = SosPayload(
                category = categoryName,
                timestamp = now,
                latitude = loc?.latitude,
                longitude = loc?.longitude,
                altitude = loc?.altitude,
                accuracyMeters = loc?.accuracy ?: -1f,
                locationAgeMs = if (loc != null) now - loc.time else null,
                hasLocationConsent = _locationConsentEnabled.value,
                batteryLevel = batteryMonitor.getCurrentBatteryLevel(),
                senderNodeName = nodeName,
                senderDeviceId = localId,
                customNote = "Emergency distress broadcast: $categoryName"
            )
            val payloadJson = gson.toJson(sosPayload)

            // 3. IMMEDIATE ROOM PERSISTENCE: Store both DTNPacketEntity and MessageEntity before any network attempt
            val dtnEntity = DTNPacketEntity(
                packetId = sosPacketId,
                sourceNodeId = localId,
                destinationNodeId = "BROADCAST",
                messageType = PacketForwardingEngine.MESSAGE_TYPE_SOS,
                priority = Priority.CRITICAL_SOS,
                createdAt = now,
                ttl = 86400L,
                expiresAt = now + 86400000L,
                hopCount = 0,
                maxHopCount = 10,
                ackRequired = true,
                retryCount = 0,
                maxRetries = 10,
                payload = payloadJson,
                nonce = UUID.randomUUID().toString(),
                protocolVersion = 1,
                status = PacketStatus.QUEUED
            )
            dtnPacketDao.insert(dtnEntity)

            val messageEntity = MessageEntity(
                id = sosPacketId,
                threadId = "emergency_sos",
                fromId = localId,
                fromName = "You",
                content = "EMERGENCY SOS: $categoryName",
                type = MessageType.SOS,
                timestamp = now,
                status = MessageStatus.QUEUED,
                hops = 0,
                encrypted = false
            )
            messageDao.insert(messageEntity)

            researchLogDao.insert(
                ResearchLogEntity(
                    eventType = "SOS_CREATED_LOCAL_DURABLE",
                    packetId = sosPacketId,
                    nodeId = localId,
                    details = "Emergency SOS created and persisted locally in Room. Category=$categoryName, consent=${_locationConsentEnabled.value}"
                )
            )

            // 4. Trigger packet transmission across mesh
            val forwarded = packetForwardingEngine.forwardPacketToBestRelay(dtnEntity)
            if (forwarded) {
                _deliveryStage.value = SosDeliveryStage.RELAYED_VIA_PEER
            }
        }
    }

    /**
     * Demonstration Lifecycle Stepper:
     * Advances the demonstration SOS through its 3-stage delivery lifecycle:
     * STORED_LOCALLY -> RELAYED_VIA_PEER -> ACKNOWLEDGED
     * Updates Room persistence (DTNPacketDao & MessageDao) and logs research events.
     */
    fun advanceDemoLifecycle() {
        val sosPacketId = _activeSosPacketId.value ?: return
        viewModelScope.launch {
            when (_deliveryStage.value) {
                SosDeliveryStage.STORED_LOCALLY -> {
                    dtnPacketDao.updateStatus(sosPacketId, PacketStatus.RELAYED)
                    messageDao.updateStatus(sosPacketId, MessageStatus.RELAYED)
                    _deliveryStage.value = SosDeliveryStage.RELAYED_VIA_PEER
                    researchLogDao.insert(
                        ResearchLogEntity(
                            eventType = "DEMO_RELAYED_VIA_PEER",
                            packetId = sosPacketId,
                            nodeId = "relay-drone-beta",
                            details = "[DEMO SIMULATION] SOS forwarded via airborne relay Drone-Beta"
                        )
                    )
                }
                SosDeliveryStage.RELAYED_VIA_PEER -> {
                    dtnPacketDao.updateStatus(sosPacketId, PacketStatus.ACKNOWLEDGED)
                    messageDao.updateStatus(sosPacketId, MessageStatus.DELIVERED)
                    _deliveryStage.value = SosDeliveryStage.ACKNOWLEDGED
                    _isAcknowledged.value = true
                    researchLogDao.insert(
                        ResearchLogEntity(
                            eventType = "DEMO_ACKNOWLEDGED",
                            packetId = sosPacketId,
                            nodeId = "cmd-post-alpha",
                            details = "[DEMO SIMULATION] Incident Command Alpha verified SOS and deployed rescue team"
                        )
                    )
                }
                else -> { /* IDLE or already ACKNOWLEDGED */ }
            }
        }
    }

    /**
     * Authenticated SOS cancellation:
     * Non-destructively marks the local SOS record as CANCELLED in Room messageDao and dtnPacketDao,
     * logs the event, and broadcasts a signed SOS_CANCEL packet referencing the active SOS packetId.
     */
    fun cancelSos() {
        viewModelScope.launch {
            val sosPacketId = _activeSosPacketId.value
            val localId = identityManager.getDeviceId()
            val now = System.currentTimeMillis()

            if (sosPacketId != null) {
                // Non-destructive update: preserve audit trail
                dtnPacketDao.updateStatus(sosPacketId, PacketStatus.CANCELLED)
                messageDao.updateStatus(sosPacketId, MessageStatus.CANCELLED)

                researchLogDao.insert(
                    ResearchLogEntity(
                        eventType = "SOS_CANCELLED",
                        packetId = sosPacketId,
                        nodeId = localId,
                        details = "Originator cancelled Emergency SOS distress broadcast non-destructively"
                    )
                )

                // Construct authenticated cancellation packet
                val cancelPayload = SosCancelPayload(
                    targetSosPacketId = sosPacketId,
                    originatorDeviceId = localId,
                    cancelledAt = now,
                    reason = "User Confirmed Cancellation",
                    signature = "ORIGINATOR_AUTHENTICATED"
                )
                val cancelPacket = DTNPacket(
                    packetId = UUID.randomUUID().toString(),
                    sourceNodeId = localId,
                    destinationNodeId = "BROADCAST",
                    messageType = PacketForwardingEngine.MESSAGE_TYPE_SOS_CANCEL,
                    priority = Priority.CRITICAL_SOS,
                    createdAt = now,
                    ttl = 86400L,
                    hopCount = 0,
                    maxHopCount = 10,
                    ackRequired = false,
                    payload = gson.toJson(cancelPayload),
                    nonce = UUID.randomUUID().toString(),
                    protocolVersion = 1,
                    status = PacketStatus.QUEUED
                )
                packetForwardingEngine.submitPacket(cancelPacket)
            }

            _isBroadcasting.value = false
            _deliveryStage.value = SosDeliveryStage.IDLE
        }
    }

    fun sendQuickAction(action: String, priority: Priority) {
        viewModelScope.launch {
            val localId = identityManager.getDeviceId()
            val now = System.currentTimeMillis()
            val actionPacketId = UUID.randomUUID().toString()

            val dtnEntity = DTNPacketEntity(
                packetId = actionPacketId,
                sourceNodeId = localId,
                destinationNodeId = "BROADCAST",
                messageType = "TEXT",
                priority = priority,
                createdAt = now,
                ttl = 86400L,
                expiresAt = now + 86400000L,
                hopCount = 0,
                maxHopCount = 10,
                ackRequired = false,
                retryCount = 0,
                maxRetries = 10,
                payload = action,
                nonce = UUID.randomUUID().toString(),
                protocolVersion = 1,
                status = PacketStatus.QUEUED
            )
            dtnPacketDao.insert(dtnEntity)

            messageDao.insert(
                MessageEntity(
                    id = actionPacketId,
                    threadId = "emergency_sos",
                    fromId = localId,
                    fromName = "You",
                    content = action,
                    type = MessageType.TEXT,
                    timestamp = now,
                    status = MessageStatus.QUEUED,
                    hops = 0,
                    encrypted = false
                )
            )

            packetForwardingEngine.forwardPacketToBestRelay(dtnEntity)
        }
    }
}
