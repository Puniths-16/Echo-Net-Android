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
import com.echonet.app.data.local.mesh.RescueMeshEvent
import com.echonet.app.data.local.mesh.SosCancelPayload
import com.echonet.app.data.local.mesh.SosPayload
import com.echonet.app.data.local.sensors.BatteryMonitor
import com.echonet.app.data.local.sensors.LocationManager
import com.echonet.app.data.model.*
import com.echonet.app.data.repository.MessagesRepository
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
    private val packetForwardingEngine: PacketForwardingEngine,
    private val messagesRepository: MessagesRepository? = null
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

    private val _verifiedResponderName = MutableStateFlow<String?>(null)
    val verifiedResponderName = _verifiedResponderName.asStateFlow()

    private val _locationConsentEnabled = MutableStateFlow(true)
    val locationConsentEnabled = _locationConsentEnabled.asStateFlow()

    private val _locationSnapshot = MutableStateFlow<LocationSnapshot?>(null)
    val locationSnapshot = _locationSnapshot.asStateFlow()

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

    val authenticConnectionState: StateFlow<String> = networkState.map { state ->
        when {
            state.nodes.isEmpty() -> "AWAITING CONTACT"
            state.nodes.size == 1 -> "DIRECT PEER"
            else -> "DTN MESH RELAY (${state.nodes.size} NODES)"
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), "AWAITING CONTACT")

    init {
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

        viewModelScope.launch {
            packetForwardingEngine.rescueEvents.collect { event ->
                if (event is RescueMeshEvent.VerifiedRescueAck &&
                    event.sosPacketId == _activeSosPacketId.value
                ) {
                    _verifiedResponderName.value = event.responderName
                    _deliveryStage.value = SosDeliveryStage.ACKNOWLEDGED
                    _isAcknowledged.value = true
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

    fun openRescueDispatchThread(onReady: (String) -> Unit) {
        val repo = messagesRepository
        if (repo == null) {
            onReady(PacketForwardingEngine.THREAD_RESCUE_DISPATCH)
            return
        }
        viewModelScope.launch {
            val threadId = repo.openRescueDispatchThread()
            onReady(threadId)
        }
    }

    fun broadcastSos(categoryName: String) {
        viewModelScope.launch {
            _isBroadcasting.value = true
            _packetsSent.update { it + 1 }
            _isAcknowledged.value = false
            _verifiedResponderName.value = null
            _deliveryStage.value = SosDeliveryStage.STORED_LOCALLY

            val sosPacketId = UUID.randomUUID().toString()
            _activeSosPacketId.value = sosPacketId

            val localId = identityManager.getDeviceId()
            val nodeName = identityManager.getNodeName()
            val now = System.currentTimeMillis()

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

            val dtnEntity = DTNPacketEntity(
                packetId = sosPacketId,
                sourceNodeId = localId,
                destinationNodeId = "BROADCAST",
                messageType = PacketForwardingEngine.MESSAGE_TYPE_SOS,
                priority = Priority.CRITICAL_SOS,
                createdAt = now,
                ttl = PacketForwardingEngine.SOS_TTL_SECONDS,
                expiresAt = now + PacketForwardingEngine.SOS_TTL_MS,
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

            val forwarded = packetForwardingEngine.forwardPacketToBestRelay(dtnEntity)
            if (forwarded) {
                _deliveryStage.value = SosDeliveryStage.RELAYED_VIA_PEER
            }
        }
    }

    fun cancelSos() {
        viewModelScope.launch {
            val sosPacketId = _activeSosPacketId.value
            val localId = identityManager.getDeviceId()
            val now = System.currentTimeMillis()

            if (sosPacketId != null) {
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
            _verifiedResponderName.value = null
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
