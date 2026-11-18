package com.echonet.app.ui.screens.rescue

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.echonet.app.data.local.db.dao.DTNPacketDao
import com.echonet.app.data.local.db.dao.ThreadDao
import com.echonet.app.data.local.identity.ResponderAuthManager
import com.echonet.app.data.local.identity.ResponderSession
import com.echonet.app.data.local.mesh.PacketForwardingEngine
import com.echonet.app.data.local.mesh.SosPayload
import com.echonet.app.data.model.PacketStatus
import com.echonet.app.data.repository.MessagesRepository
import com.google.gson.Gson
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import javax.inject.Inject

enum class RescueFilter { ALL, ACTIVE_SOS, HELP_MESSAGES, ACKNOWLEDGED }

data class RescueSosIncident(
    val packetId: String,
    val citizenDeviceId: String,
    val citizenName: String,
    val category: String,
    val latitude: Double?,
    val longitude: Double?,
    val accuracyMeters: Float?,
    val hasLocationConsent: Boolean,
    val batteryLevel: Int,
    val hopCount: Int,
    val status: PacketStatus,
    val timestamp: Long
)

data class RescueHelpThreadItem(
    val threadId: String,
    val citizenDeviceId: String,
    val title: String,
    val unreadCount: Int,
    val createdAt: Long
)

@HiltViewModel
class RescueInboxViewModel @Inject constructor(
    dtnPacketDao: DTNPacketDao,
    threadDao: ThreadDao,
    private val messagesRepository: MessagesRepository,
    private val packetForwardingEngine: PacketForwardingEngine,
    private val responderAuthManager: ResponderAuthManager
) : ViewModel() {

    private val gson = Gson()

    val responderSession: StateFlow<ResponderSession> = responderAuthManager.session

    private val _selectedFilter = MutableStateFlow(RescueFilter.ALL)
    val selectedFilter: StateFlow<RescueFilter> = _selectedFilter.asStateFlow()

    private val _actionFeedback = MutableStateFlow<String?>(null)
    val actionFeedback: StateFlow<String?> = _actionFeedback.asStateFlow()

    val sosIncidents: StateFlow<List<RescueSosIncident>> = dtnPacketDao.getAllPackets()
        .map { packets ->
            packets.filter { it.messageType == PacketForwardingEngine.MESSAGE_TYPE_SOS }
                .map { pkt ->
                    val parsed = try {
                        gson.fromJson(pkt.payload, SosPayload::class.java)
                    } catch (_: Exception) {
                        null
                    }
                    RescueSosIncident(
                        packetId = pkt.packetId,
                        citizenDeviceId = pkt.sourceNodeId,
                        citizenName = parsed?.senderNodeName?.takeIf { it.isNotBlank() }
                            ?: "Citizen ${pkt.sourceNodeId.take(6).uppercase()}",
                        category = parsed?.category?.takeIf { it.isNotBlank() } ?: "SOS Alert",
                        latitude = if (parsed?.hasLocationConsent == true) parsed.latitude else null,
                        longitude = if (parsed?.hasLocationConsent == true) parsed.longitude else null,
                        accuracyMeters = if (parsed?.hasLocationConsent == true) parsed.accuracyMeters else null,
                        hasLocationConsent = parsed?.hasLocationConsent ?: false,
                        batteryLevel = parsed?.batteryLevel ?: 0,
                        hopCount = pkt.hopCount,
                        status = pkt.status,
                        timestamp = pkt.createdAt
                    )
                }
                .sortedByDescending { it.timestamp }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val helpThreads: StateFlow<List<RescueHelpThreadItem>> = threadDao.getAllThreads()
        .map { threads ->
            threads.filter { it.id.startsWith(PacketForwardingEngine.RESCUE_CITIZEN_THREAD_PREFIX) }
                .map { t ->
                    RescueHelpThreadItem(
                        threadId = t.id,
                        citizenDeviceId = t.id.removePrefix(PacketForwardingEngine.RESCUE_CITIZEN_THREAD_PREFIX),
                        title = t.name,
                        unreadCount = t.unread,
                        createdAt = t.createdAt
                    )
                }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    fun selectFilter(filter: RescueFilter) {
        _selectedFilter.value = filter
    }

    fun acknowledgeSos(incident: RescueSosIncident) {
        viewModelScope.launch {
            val sent = packetForwardingEngine.sendRescueAcknowledgement(
                sosPacketId = incident.packetId,
                citizenDeviceId = incident.citizenDeviceId
            )
            _actionFeedback.value = if (sent) {
                "Signed Rescue ACK transmitted to ${incident.citizenName}."
            } else {
                "Signed ACK recorded locally & queued for next mesh contact with ${incident.citizenName}."
            }
        }
    }

    fun replyToCitizen(citizenId: String, citizenName: String, onOpenThread: (String) -> Unit) {
        viewModelScope.launch {
            val threadId = messagesRepository.openOrCreateRescueCitizenThread(citizenId, citizenName)
            onOpenThread(threadId)
        }
    }

    fun clearFeedback() {
        _actionFeedback.value = null
    }
}
