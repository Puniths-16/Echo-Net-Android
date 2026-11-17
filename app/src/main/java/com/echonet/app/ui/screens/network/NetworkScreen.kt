package com.echonet.app.ui.screens.network

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AccountTree
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Sensors
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.echonet.app.data.model.NetworkMode
import com.echonet.app.data.model.NodeState
import com.echonet.app.data.model.PacketStatus
import com.echonet.app.data.model.Priority
import com.echonet.app.data.model.TransportState
import com.echonet.app.ui.components.EchoNetCard
import com.echonet.app.ui.components.MeshVisualization
import com.echonet.app.ui.components.NodeCard
import com.echonet.app.ui.components.SectionHeader
import com.echonet.app.ui.components.StatCard
import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import com.echonet.app.ui.theme.*

@Composable
fun NetworkScreen(viewModel: NetworkViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsState()

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { permissions ->
        val granted = permissions.values.any { it }
        if (granted) {
            viewModel.scanForNodes()
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Header
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Network", style = MaterialTheme.typography.headlineLarge, color = Foreground)
                TextButton(onClick = {
                    if (state.isScanning) {
                        viewModel.stopScanning()
                    } else {
                        val permissionsToRequest = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            arrayOf(Manifest.permission.NEARBY_WIFI_DEVICES, Manifest.permission.ACCESS_FINE_LOCATION)
                        } else {
                            arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
                        }
                        permissionLauncher.launch(permissionsToRequest)
                    }
                }) {
                    Text(if (state.isScanning) "Scanning..." else "Scan", color = Accent)
                }
            }
        }

        // Truthful Connection and Transport Status
        item {
            val connectedNode = state.nodes.firstOrNull { it.state == NodeState.CONNECTED }
            val wifiStatus = if (connectedNode != null) "CONNECTED" else "IDLE"
            val transportStatus = state.transportState.name

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(CardElevated)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Wi-Fi Direct: $wifiStatus",
                    style = MaterialTheme.typography.bodySmall,
                    color = if (connectedNode != null) Signal else MutedForeground
                )
                Text(
                    text = "Transport: $transportStatus",
                    style = MaterialTheme.typography.bodySmall,
                    color = if (state.transportState == TransportState.READY) Signal else MutedForeground
                )
            }
        }

        // Mesh Topology
        item {
            EchoNetCard(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    if (state.mode == NetworkMode.CRISIS) {
                        MeshVisualization(
                            nodes = state.nodes,
                            modifier = Modifier.fillMaxWidth().aspectRatio(1f)
                        )
                    } else {
                        Box(
                            modifier = Modifier.fillMaxWidth().height(200.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text("Activate Crisis Mode to enable mesh networking", color = MutedForeground)
                        }
                    }
                }
            }
        }

        // Metrics Row
        item {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StatCard(
                    icon = Icons.Outlined.Sensors,
                    value = state.nodes.size.toString(),
                    label = "Nodes",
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
                    icon = Icons.Outlined.CheckCircle,
                    value = state.packetDeliveryRatio?.let { "${it.toInt()}%" } ?: "--",
                    label = "PDR",
                    color = Accent,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        // All Nodes
        item {
            SectionHeader(title = "All Nodes")
        }
        
        if (state.isScanning && state.nodes.isEmpty()) {
            items(3) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(84.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .shimmer()
                )
            }
        } else if (state.nodes.isEmpty()) {
            item {
                Box(modifier = Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
                    Text("No nodes found", color = MutedForeground)
                }
            }
        } else {
            items(state.nodes.size) { index ->
                val node = state.nodes[index]
                NodeCard(
                    node = node,
                    onConnectClick = { viewModel.connectToPeer(node.id) },
                    onDisconnectClick = { viewModel.disconnectPeer() }
                )
            }
        }

        // DTN Queue
        item {
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("DTN Packet Queue", style = MaterialTheme.typography.titleMedium, color = Foreground)
                TextButton(onClick = { viewModel.clearQueue() }) {
                    Text("Clear", color = MutedForeground)
                }
            }
        }
        
        if (state.dtnQueue.isEmpty()) {
            item {
                Box(modifier = Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
                    Text("Queue empty", color = MutedForeground)
                }
            }
        } else {
            items(state.dtnQueue.size) { index ->
                val packet = state.dtnQueue[index]
                EchoNetCard(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.padding(16.dp).fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            // Priority Tag
                            val priorityColor = when(packet.priority) {
                                Priority.CRITICAL_SOS, Priority.SOS -> Crisis
                                Priority.MEDICAL, Priority.HELP -> Warning
                                Priority.INFORMATION -> Signal
                                Priority.NORMAL -> MutedForeground
                            }
                            Surface(
                                shape = RoundedCornerShape(4.dp),
                                color = priorityColor.copy(alpha = 0.2f),
                            ) {
                                Text(
                                    text = "P${packet.priority.value}",
                                    color = priorityColor,
                                    style = MaterialTheme.typography.labelSmall,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                            Spacer(modifier = Modifier.width(12.dp))
                            Column {
                                Text("To: ${packet.destination}", style = MaterialTheme.typography.bodyMedium, color = Foreground)
                                Text("${packet.priority.label} • retries: ${packet.retries}", style = MaterialTheme.typography.bodySmall, color = MutedForeground)
                            }
                        }
                        
                        // Status Chip
                        val statusColor = when (packet.status) {
                            PacketStatus.DELIVERED, PacketStatus.ACKNOWLEDGED -> Accent
                            PacketStatus.FORWARDING, PacketStatus.RETRYING, PacketStatus.RELAYED -> Signal
                            PacketStatus.FAILED, PacketStatus.EXPIRED, PacketStatus.CANCELLED -> Crisis
                            PacketStatus.QUEUED, PacketStatus.STORED, PacketStatus.CREATION -> Warning
                            PacketStatus.UNKNOWN -> MutedForeground
                            else -> MutedForeground
                        }
                        Surface(
                            shape = RoundedCornerShape(4.dp),
                            color = statusColor.copy(alpha = 0.2f),
                        ) {
                            Text(
                                text = packet.status.name,
                                color = statusColor,
                                style = MaterialTheme.typography.labelSmall,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}
