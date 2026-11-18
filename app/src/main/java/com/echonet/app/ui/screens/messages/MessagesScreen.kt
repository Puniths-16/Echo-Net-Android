package com.echonet.app.ui.screens.messages

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.navigation.NavController
import com.echonet.app.data.local.mesh.PacketForwardingEngine
import com.echonet.app.data.model.MessageThread
import com.echonet.app.data.model.NodeState
import com.echonet.app.ui.components.Badge
import com.echonet.app.ui.components.EchoNetCard
import com.echonet.app.ui.components.EmptyState
import com.echonet.app.ui.components.GlassyBackdrop
import com.echonet.app.ui.theme.*

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MessagesScreen(
    navController: NavController,
    viewModel: MessagesViewModel = hiltViewModel()
) {
    val threads by viewModel.threads.collectAsState(initial = emptyList())
    val peers by viewModel.peers.collectAsState()
    val isRescueTeam by viewModel.isRescueTeam.collectAsState()
    val isCrisisMode by viewModel.isCrisisMode.collectAsState()

    var showNewMessageSheet by remember { mutableStateOf(false) }

    if (showNewMessageSheet) {
        ModalBottomSheet(
            onDismissRequest = { showNewMessageSheet = false },
            containerColor = CardGlassStrong,
            contentColor = Foreground,
            shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "Start Mesh Conversation",
                    style = MaterialTheme.typography.titleLarge,
                    color = Foreground
                )
                Text(
                    text = "Choose a verified ECHO-NET peer, broadcast channel, or direct Rescue Team dispatch.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MutedForeground
                )

                // Direct Rescue Team Dispatch (works across multi-hop without contact acceptance)
                EchoNetCard(
                    accentTint = RescueCyan,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("new_msg_rescue_dispatch")
                        .clickable {
                            showNewMessageSheet = false
                            viewModel.openRescueDispatchThread { id ->
                                navController.navigate("chat/$id")
                            }
                        }
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(42.dp)
                                .background(RescueCyan.copy(alpha = 0.16f), CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Outlined.LocalPolice, contentDescription = null, tint = RescueCyan)
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Message Rescue Team", style = MaterialTheme.typography.titleMedium, color = Foreground)
                            Text(
                                "Multi-hop priority help channel (no contact acceptance needed)",
                                style = MaterialTheme.typography.bodySmall,
                                color = MutedForeground
                            )
                        }
                        Icon(Icons.Outlined.ChevronRight, contentDescription = null, tint = RescueCyan)
                    }
                }

                // Broadcast Mesh
                EchoNetCard(
                    accentTint = Signal,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("new_msg_broadcast")
                        .clickable {
                            showNewMessageSheet = false
                            viewModel.openBroadcastThread { id ->
                                navController.navigate("chat/$id")
                            }
                        }
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(42.dp)
                                .background(Signal.copy(alpha = 0.16f), CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Outlined.Campaign, contentDescription = null, tint = Signal)
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Broadcast Mesh", style = MaterialTheme.typography.titleMedium, color = Foreground)
                            Text("Send to all connected ECHO-NET nodes", style = MaterialTheme.typography.bodySmall, color = MutedForeground)
                        }
                        Icon(Icons.Outlined.ChevronRight, contentDescription = null, tint = Signal)
                    }
                }

                HorizontalDivider(color = Border.copy(alpha = 0.4f))

                Text(
                    text = "Nearby ECHO-NET Peers (${peers.size})",
                    style = MaterialTheme.typography.labelMedium,
                    color = MutedForeground
                )

                if (peers.isEmpty()) {
                    Text(
                        text = "No peers discovered yet. Scan on the Network tab to find nearby ECHO-NET phones.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MutedForeground,
                        modifier = Modifier.padding(vertical = 12.dp)
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier.heightIn(max = 260.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(peers, key = { it.id }) { peer ->
                            EchoNetCard(
                                accentTint = if (peer.isRescueTeam) RescueCyan else if (peer.state == NodeState.CONNECTED) Accent else null,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        showNewMessageSheet = false
                                        viewModel.openPeerThread(peer.id, peer.name) { id ->
                                            navController.navigate("chat/$id")
                                        }
                                    }
                            ) {
                                Row(
                                    modifier = Modifier.padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(38.dp)
                                            .background(Accent.copy(alpha = 0.14f), CircleShape),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = if (peer.isRescueTeam) Icons.Outlined.LocalPolice else Icons.Outlined.Smartphone,
                                            contentDescription = null,
                                            tint = if (peer.isRescueTeam) RescueCyan else Accent
                                        )
                                    }
                                    Column(modifier = Modifier.weight(1f)) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            Text(peer.name, style = MaterialTheme.typography.titleSmall, color = Foreground)
                                            if (peer.isRescueTeam) {
                                                Badge(text = "TEST RESCUE", color = RescueCyan)
                                            }
                                        }
                                        Text(
                                            text = "${peer.state.name} • ID ${peer.id.take(8).uppercase()}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MutedForeground
                                        )
                                    }
                                    Icon(Icons.Outlined.ChatBubbleOutline, contentDescription = "Open Chat", tint = Accent)
                                }
                            }
                        }
                    }
                }
                Spacer(modifier = Modifier.height(12.dp))
            }
        }
    }

    GlassyBackdrop(
        isCrisis = isCrisisMode,
        isRescueVerified = isRescueTeam
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
        ) {
            // Header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text("Messages", style = MaterialTheme.typography.headlineLarge, color = Foreground)
                    Text("DTN Mesh & Rescue Channels", style = MaterialTheme.typography.labelSmall, color = Accent)
                }
                FilledIconButton(
                    onClick = { showNewMessageSheet = true },
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("messages_new_button"),
                    colors = IconButtonDefaults.filledIconButtonColors(
                        containerColor = Accent.copy(alpha = 0.22f),
                        contentColor = Accent
                    )
                ) {
                    Icon(Icons.Outlined.Edit, contentDescription = "New Message")
                }
            }

            if (threads.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 16.dp),
                    contentAlignment = Alignment.Center
                ) {
                    EmptyState(
                        icon = Icons.Outlined.Forum,
                        message = "No mesh conversations yet. Tap the compose button above to message a connected peer, Broadcast, or Rescue Team."
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 112.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(threads, key = { it.id }) { thread ->
                        ThreadRow(
                            thread = thread,
                            onClick = { navController.navigate("chat/${thread.id}") }
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun ThreadRow(thread: MessageThread, onClick: () -> Unit) {
    val isRescueThread = thread.id == PacketForwardingEngine.THREAD_RESCUE_DISPATCH ||
        thread.id.startsWith(PacketForwardingEngine.RESCUE_CITIZEN_THREAD_PREFIX)
    val avatarColor = when {
        isRescueThread -> RescueCyan
        thread.isGroup -> Signal
        else -> Accent
    }

    EchoNetCard(
        accentTint = if (isRescueThread) RescueCyan else null,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .testTag("thread_row_${thread.id}")
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(46.dp)
                    .background(avatarColor.copy(alpha = 0.16f), CircleShape)
                    .border(1.dp, avatarColor.copy(alpha = 0.4f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = when {
                        isRescueThread -> Icons.Outlined.LocalPolice
                        thread.isGroup -> Icons.Outlined.People
                        else -> Icons.Outlined.Person
                    },
                    contentDescription = null,
                    tint = avatarColor
                )
            }
            Spacer(modifier = Modifier.width(14.dp))

            Column(modifier = Modifier.weight(1f)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(
                            text = thread.name,
                            style = MaterialTheme.typography.titleMedium,
                            color = Foreground,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (isRescueThread) {
                            Badge(text = "RESCUE", color = RescueCyan)
                        }
                    }
                    Text(
                        text = formatTime(thread.lastMessage?.timestamp),
                        style = MaterialTheme.typography.bodySmall,
                        color = if (thread.unread > 0) Accent else MutedForeground
                    )
                }
                Spacer(modifier = Modifier.height(4.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (thread.lastMessage?.encrypted == true) {
                        Icon(Icons.Outlined.Lock, null, tint = MutedForeground, modifier = Modifier.size(12.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                    }
                    Text(
                        text = thread.lastMessage?.content ?: "Tap to start messaging",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MutedForeground,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            if (thread.unread > 0) {
                Spacer(modifier = Modifier.width(8.dp))
                Surface(
                    shape = CircleShape,
                    color = if (isRescueThread) RescueCyan else Accent,
                    modifier = Modifier.size(24.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(
                            text = thread.unread.toString(),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = Background
                        )
                    }
                }
            }
        }
    }
}

fun formatTime(timestamp: Long?): String {
    if (timestamp == null) return ""
    val now = System.currentTimeMillis()
    val diff = now - timestamp
    return when {
        diff < 60_000 -> "now"
        diff < 3600_000 -> "${diff / 60_000}m"
        diff < 86400_000 -> "${diff / 3600_000}h"
        else -> "${diff / 86400_000}d"
    }
}
