package com.echonet.app.ui.screens.rescue

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.echonet.app.data.model.PacketStatus
import com.echonet.app.ui.components.Badge
import com.echonet.app.ui.components.EchoNetCard
import com.echonet.app.ui.components.EmptyState
import com.echonet.app.ui.components.GlassyBackdrop
import com.echonet.app.ui.components.GlassyPill
import com.echonet.app.ui.components.SectionHeader
import com.echonet.app.ui.theme.*
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun RescueInboxScreen(
    onNavigateToChat: (String) -> Unit,
    viewModel: RescueInboxViewModel = hiltViewModel()
) {
    val responderSession by viewModel.responderSession.collectAsState()
    val incidents by viewModel.sosIncidents.collectAsState()
    val helpThreads by viewModel.helpThreads.collectAsState()
    val selectedFilter by viewModel.selectedFilter.collectAsState()
    val feedback by viewModel.actionFeedback.collectAsState()

    val filteredIncidents = remember(incidents, selectedFilter) {
        when (selectedFilter) {
            RescueFilter.ALL -> incidents
            RescueFilter.ACTIVE_SOS -> incidents.filter {
                it.status != PacketStatus.ACKNOWLEDGED && it.status != PacketStatus.CANCELLED
            }
            RescueFilter.HELP_MESSAGES -> emptyList()
            RescueFilter.ACKNOWLEDGED -> incidents.filter { it.status == PacketStatus.ACKNOWLEDGED }
        }
    }

    val visibleThreads = remember(helpThreads, selectedFilter) {
        if (selectedFilter == RescueFilter.ALL || selectedFilter == RescueFilter.HELP_MESSAGES) {
            helpThreads
        } else {
            emptyList()
        }
    }

    GlassyBackdrop(
        isCrisis = false,
        isRescueVerified = true
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 112.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Header
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Rescue Dispatch", style = MaterialTheme.typography.headlineLarge, color = Foreground)
                        Text(
                            text = responderSession.responderLabel,
                            style = MaterialTheme.typography.bodySmall,
                            color = RescueCyan
                        )
                    }
                    GlassyPill(
                        text = responderSession.roleBadgeText,
                        accentColor = RescueCyan,
                        icon = Icons.Outlined.LocalPolice
                    )
                }
            }

            // Action feedback banner
            feedback?.let { message ->
                item {
                    EchoNetCard(accentTint = Accent, modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Outlined.Verified, contentDescription = null, tint = Accent)
                                Text(message, style = MaterialTheme.typography.bodySmall, color = Foreground)
                            }
                            IconButton(onClick = { viewModel.clearFeedback() }) {
                                Icon(Icons.Outlined.Close, contentDescription = "Dismiss", tint = MutedForeground)
                            }
                        }
                    }
                }
            }

            // Filter Chips
            item {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val chips = listOf(
                        RescueFilter.ALL to "All (${incidents.size + helpThreads.size})",
                        RescueFilter.ACTIVE_SOS to "Active SOS",
                        RescueFilter.HELP_MESSAGES to "Help Chats (${helpThreads.size})",
                        RescueFilter.ACKNOWLEDGED to "Acknowledged"
                    )
                    items(chips) { (filter, label) ->
                        val active = filter == selectedFilter
                        FilterChip(
                            selected = active,
                            onClick = { viewModel.selectFilter(filter) },
                            label = { Text(label) },
                            modifier = Modifier.heightIn(min = 48.dp),
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = RescueCyan.copy(alpha = 0.24f),
                                selectedLabelColor = RescueCyan,
                                containerColor = CardGlass,
                                labelColor = MutedForeground
                            ),
                            border = BorderStroke(
                                1.dp,
                                if (active) RescueCyan.copy(alpha = 0.7f) else GlassRimTop
                            )
                        )
                    }
                }
            }

            // SOS Alerts section
            if (selectedFilter != RescueFilter.HELP_MESSAGES) {
                item {
                    SectionHeader(title = "Emergency SOS Beacons (${filteredIncidents.size})")
                }
                if (filteredIncidents.isEmpty()) {
                    item {
                        EmptyState(
                            icon = Icons.Outlined.NotificationsNone,
                            message = "No SOS distress packets received yet. Multi-hop SOS traffic will queue here automatically."
                        )
                    }
                } else {
                    items(filteredIncidents, key = { it.packetId }) { incident ->
                        SosIncidentCard(
                            incident = incident,
                            onAcknowledge = { viewModel.acknowledgeSos(incident) },
                            onReply = {
                                viewModel.replyToCitizen(
                                    citizenId = incident.citizenDeviceId,
                                    citizenName = incident.citizenName,
                                    onOpenThread = onNavigateToChat
                                )
                            }
                        )
                    }
                }
            }

            // Citizen Help Conversations section
            if (selectedFilter == RescueFilter.ALL || selectedFilter == RescueFilter.HELP_MESSAGES) {
                item {
                    SectionHeader(title = "Citizen Help Conversations (${visibleThreads.size})")
                }
                if (visibleThreads.isEmpty()) {
                    item {
                        EmptyState(
                            icon = Icons.Outlined.Forum,
                            message = "Direct Citizen Help messages will open here without requiring contact acceptance."
                        )
                    }
                } else {
                    items(visibleThreads, key = { it.threadId }) { thread ->
                        EchoNetCard(
                            accentTint = RescueCyan,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("rescue_thread_${thread.threadId}")
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Text(
                                            text = thread.title,
                                            style = MaterialTheme.typography.titleMedium,
                                            color = Foreground
                                        )
                                        if (thread.unreadCount > 0) {
                                            Badge(text = "${thread.unreadCount} NEW", color = SosRed)
                                        }
                                    }
                                    Text(
                                        text = "Citizen ID: ${thread.citizenDeviceId.take(10).uppercase()}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MutedForeground
                                    )
                                }
                                Button(
                                    onClick = { onNavigateToChat(thread.threadId) },
                                    modifier = Modifier.heightIn(min = 48.dp),
                                    shape = RoundedCornerShape(14.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = RescueCyan.copy(alpha = 0.24f),
                                        contentColor = RescueCyan
                                    )
                                ) {
                                    Icon(Icons.Outlined.Reply, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Reply")
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SosIncidentCard(
    incident: RescueSosIncident,
    onAcknowledge: () -> Unit,
    onReply: () -> Unit
) {
    val isAcked = incident.status == PacketStatus.ACKNOWLEDGED
    val isCancelled = incident.status == PacketStatus.CANCELLED
    val accent = when {
        isAcked -> Accent
        isCancelled -> MutedForeground
        else -> SosRed
    }

    EchoNetCard(
        accentTint = accent,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("rescue_sos_card_${incident.packetId}")
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .background(accent.copy(alpha = 0.16f), CircleShape)
                            .border(1.dp, accent.copy(alpha = 0.45f), CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = if (isAcked) Icons.Outlined.Verified else Icons.Outlined.Warning,
                            contentDescription = null,
                            tint = accent
                        )
                    }
                    Column {
                        Text(
                            text = "${incident.category} • ${incident.citizenName}",
                            style = MaterialTheme.typography.titleMedium,
                            color = Foreground
                        )
                        val timeText = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date(incident.timestamp))
                        Text(
                            text = "ID ${incident.citizenDeviceId.take(8).uppercase()} • Hop ${incident.hopCount} • $timeText",
                            style = MaterialTheme.typography.bodySmall,
                            color = MutedForeground
                        )
                    }
                }
                Badge(text = incident.status.name, color = accent)
            }

            // GPS / Battery row
            val gpsText = if (incident.hasLocationConsent && incident.latitude != null && incident.longitude != null) {
                String.format(
                    Locale.US,
                    "GPS: %.5f, %.5f (±%.0fm)",
                    incident.latitude,
                    incident.longitude,
                    incident.accuracyMeters ?: 0f
                )
            } else {
                "GPS: Not shared by sender"
            }
            Text(
                text = "$gpsText • Battery ${incident.batteryLevel}%",
                style = MaterialTheme.typography.bodySmall,
                fontFamily = MonoFontFamily,
                color = if (incident.latitude != null) RescueCyan else MutedForeground
            )

            if (!isCancelled) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (!isAcked) {
                        Button(
                            onClick = onAcknowledge,
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("rescue_ack_button_${incident.packetId}"),
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = Accent,
                                contentColor = Background
                            )
                        ) {
                            Icon(Icons.Outlined.Verified, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Acknowledge", fontWeight = FontWeight.Bold)
                        }
                    }
                    OutlinedButton(
                        onClick = onReply,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("rescue_reply_button_${incident.packetId}"),
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, RescueCyan.copy(alpha = 0.65f))
                    ) {
                        Icon(Icons.Outlined.Reply, contentDescription = null, tint = RescueCyan, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Reply", color = RescueCyan, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}
