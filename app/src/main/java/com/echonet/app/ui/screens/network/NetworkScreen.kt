package com.echonet.app.ui.screens.network

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.echonet.app.data.local.mesh.PacketForwardingEngine
import kotlinx.coroutines.delay
import com.echonet.app.data.model.NetworkMode
import com.echonet.app.data.model.NodeState
import com.echonet.app.data.model.PacketStatus
import com.echonet.app.data.model.Priority
import com.echonet.app.data.model.TransportState
import com.echonet.app.ui.components.Badge
import com.echonet.app.ui.components.EchoNetCard
import com.echonet.app.ui.components.EmptyState
import com.echonet.app.ui.components.GlassyBackdrop
import com.echonet.app.ui.components.GlassyPill
import com.echonet.app.ui.components.MeshVisualization
import com.echonet.app.ui.components.NodeCard
import com.echonet.app.ui.components.SectionHeader
import com.echonet.app.ui.components.StatCard
import com.echonet.app.ui.theme.*

@Composable
fun NetworkScreen(
    onNavigateToChat: (String) -> Unit = {},
    viewModel: NetworkViewModel = hiltViewModel()
) {
    val state by viewModel.state.collectAsState()
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }

    LaunchedEffect(state.dtnQueue.size) {
        while (true) {
            nowMs = System.currentTimeMillis()
            delay(15_000L)
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { permissions ->
        if (permissions.values.any { it }) {
            viewModel.scanForNodes()
        }
    }

    GlassyBackdrop(
        isCrisis = state.mode == NetworkMode.CRISIS,
        isRescueVerified = state.isRescueTeam
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 112.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Header
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(
                            text = "Mesh Network",
                            style = MaterialTheme.typography.headlineLarge,
                            color = Foreground
                        )
                        Text(
                            text = "ECHO-NET BLE + Wi-Fi Direct Filter",
                            style = MaterialTheme.typography.bodySmall,
                            color = MutedForeground
                        )
                    }
                    Button(
                        onClick = {
                            if (state.isScanning) {
                                viewModel.stopScanning()
                            } else {
                                val perms = buildList {
                                    add(Manifest.permission.ACCESS_FINE_LOCATION)
                                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                        add(Manifest.permission.NEARBY_WIFI_DEVICES)
                                    }
                                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                                        add(Manifest.permission.BLUETOOTH_SCAN)
                                        add(Manifest.permission.BLUETOOTH_CONNECT)
                                        add(Manifest.permission.BLUETOOTH_ADVERTISE)
                                    }
                                }
                                permissionLauncher.launch(perms.toTypedArray())
                            }
                        },
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("network_scan_button"),
                        shape = RoundedCornerShape(16.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (state.isScanning) Signal.copy(alpha = 0.25f) else Accent.copy(alpha = 0.22f),
                            contentColor = if (state.isScanning) Signal else Accent
                        )
                    ) {
                        Icon(
                            imageVector = if (state.isScanning) Icons.Outlined.Radar else Icons.Outlined.Sensors,
                            contentDescription = if (state.isScanning) "Stop scanning" else "Scan for peers",
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(if (state.isScanning) "Scanning" else "Scan")
                    }
                }
            }

            // Radio & Transport Telemetry Pill Bar
            item {
                val connectedNode = state.nodes.firstOrNull { it.state == NodeState.CONNECTED }
                EchoNetCard(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        GlassyPill(
                            text = if (state.isBleScanning) "BLE 0xEC00 ON" else "BLE IDLE",
                            accentColor = if (state.isBleScanning) Accent else MutedForeground,
                            icon = Icons.Outlined.BluetoothSearching,
                            modifier = Modifier.weight(1f)
                        )
                        GlassyPill(
                            text = if (connectedNode != null) "P2P LINKED" else "P2P ${state.transportState.name}",
                            accentColor = if (connectedNode != null || state.transportState == TransportState.READY) Signal else MutedForeground,
                            icon = Icons.Outlined.Wifi,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

            // Mesh Topology Card
            item {
                EchoNetCard(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        if (state.mode == NetworkMode.CRISIS || state.nodes.isNotEmpty()) {
                            MeshVisualization(
                                nodes = state.nodes,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .aspectRatio(1.1f)
                            )
                        } else {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(170.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Hub,
                                        contentDescription = null,
                                        tint = Accent.copy(alpha = 0.7f),
                                        modifier = Modifier.size(34.dp)
                                    )
                                    Text(
                                        text = "Tap Scan to discover nearby ECHO-NET phones",
                                        color = MutedForeground,
                                        style = MaterialTheme.typography.bodyMedium
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Metrics Row
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    StatCard(
                        icon = Icons.Outlined.Sensors,
                        value = state.nodes.size.toString(),
                        label = "ECHO Peers",
                        color = Accent,
                        modifier = Modifier.weight(1f)
                    )
                    StatCard(
                        icon = Icons.Outlined.AccountTree,
                        value = state.activeHops.toString(),
                        label = "Hops",
                        color = Signal,
                        modifier = Modifier.weight(1f)
                    )
                    StatCard(
                        icon = Icons.Outlined.Queue,
                        value = state.dtnQueue.size.toString(),
                        label = "DTN Queue",
                        color = if (state.dtnQueue.isNotEmpty()) Warning else MutedForeground,
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            // Discovered / Connected ECHO-NET Peers
            item {
                SectionHeader(title = "Verified ECHO-NET Peers")
            }

            if (state.isScanning && state.nodes.isEmpty()) {
                items(2) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(84.dp)
                            .clip(RoundedCornerShape(20.dp))
                            .shimmer()
                    )
                }
            } else if (state.nodes.isEmpty()) {
                item {
                    EmptyState(
                        icon = Icons.Outlined.Devices,
                        message = "No ECHO-NET devices nearby yet. Start Scan on two devices to filter out non-ECHO-NET hardware."
                    )
                }
            } else {
                items(state.nodes, key = { it.id }) { node ->
                    NodeCard(
                        node = node,
                        isRescueTeam = node.isRescueTeam,
                        isPaired = node.id in state.pairedPeerIds,
                        onConnectClick = { viewModel.connectToPeer(node.id) },
                        onDisconnectClick = { viewModel.disconnectPeer() },
                        onMessageClick = {
                            viewModel.openPeerChat(node.id, node.name, onNavigateToChat)
                        }
                    )
                }
            }

            // DTN Queue (non-clearable compact bounded container; SOS auto-expires after 30 min)
            item {
                Spacer(modifier = Modifier.height(4.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "DTN Store-Carry-Forward Queue",
                        style = MaterialTheme.typography.titleMedium,
                        color = Foreground
                    )
                    Badge(
                        text = "${state.dtnQueue.size} • SOS 30m",
                        color = if (state.dtnQueue.isNotEmpty()) Warning else MutedForeground
                    )
                }
            }

            if (state.dtnQueue.isEmpty()) {
                item {
                    EmptyState(
                        icon = Icons.Outlined.Outbox,
                        message = "DTN packet queue is empty"
                    )
                }
            } else {
                item {
                    EchoNetCard(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 176.dp)
                            .testTag("dtn_compact_queue_box"),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            state.dtnQueue.forEachIndexed { idx, packet ->
                                val priorityColor = when (packet.priority) {
                                    Priority.CRITICAL_SOS, Priority.SOS -> Crisis
                                    Priority.MEDICAL, Priority.HELP -> Warning
                                    Priority.INFORMATION -> Signal
                                    Priority.NORMAL -> MutedForeground
                                }
                                val statusColor = when (packet.status) {
                                    PacketStatus.DELIVERED, PacketStatus.ACKNOWLEDGED -> Accent
                                    PacketStatus.FORWARDING, PacketStatus.RETRYING, PacketStatus.RELAYED -> Signal
                                    PacketStatus.FAILED, PacketStatus.EXPIRED, PacketStatus.CANCELLED -> Crisis
                                    PacketStatus.QUEUED, PacketStatus.STORED, PacketStatus.CREATION -> Warning
                                    else -> MutedForeground
                                }
                                val isSos = packet.messageType == PacketForwardingEngine.MESSAGE_TYPE_SOS
                                val effectiveTtlSec = if (isSos) {
                                    minOf(packet.ttl, PacketForwardingEngine.SOS_TTL_SECONDS)
                                } else {
                                    packet.ttl
                                }
                                val expiresAtMs = packet.createdAt + (effectiveTtlSec * 1000L)
                                val ttlText = if (isSos) {
                                    val remainingMs = (expiresAtMs - nowMs).coerceAtLeast(0L)
                                    val remainingMins = ((remainingMs + 59_999L) / 60_000L).toInt().coerceIn(0, 30)
                                    if (remainingMs == 0L) "Expiring…" else "SOS ${remainingMins}m left"
                                } else {
                                    val remainingHours = ((expiresAtMs - nowMs).coerceAtLeast(0L) / 3_600_000L).toInt()
                                    if (remainingHours >= 1) "${remainingHours}h TTL" else "<1h TTL"
                                }

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Badge(text = "P${packet.priority.value}", color = priorityColor)
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Column {
                                            Text(
                                                text = "${packet.messageType} -> ${packet.destinationNodeId.take(12)}",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = Foreground,
                                                fontWeight = FontWeight.Medium,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Text(
                                                text = "Hop ${packet.hopCount}/${packet.maxHopCount} • $ttlText",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = if (isSos) Warning else MutedForeground,
                                                maxLines = 1
                                            )
                                        }
                                    }
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Badge(text = packet.status.name, color = statusColor)
                                }
                                if (idx < state.dtnQueue.lastIndex) {
                                    HorizontalDivider(color = Border.copy(alpha = 0.35f))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
