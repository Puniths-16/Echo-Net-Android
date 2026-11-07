package com.echonet.app.ui.screens.status

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.echonet.app.data.model.NetworkMode
import com.echonet.app.ui.components.EchoNetCard
import com.echonet.app.ui.components.NodeCard
import com.echonet.app.ui.components.SectionHeader
import com.echonet.app.ui.components.StatCard
import com.echonet.app.ui.theme.*

@Composable
fun StatusScreen(viewModel: StatusViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsState()
    var showCrisisDialog by remember { mutableStateOf(false) }

    if (showCrisisDialog) {
        AlertDialog(
            onDismissRequest = { showCrisisDialog = false },
            title = { Text("Activate Crisis Mode?") },
            text = { Text("This will enable mesh networking and prioritize emergency traffic. Use only during actual emergencies.") },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.switchMode(NetworkMode.CRISIS)
                        showCrisisDialog = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Crisis)
                ) {
                    Text("ACTIVATE")
                }
            },
            dismissButton = {
                TextButton(onClick = { showCrisisDialog = false }) {
                    Text("CANCEL")
                }
            },
            containerColor = Card,
            titleContentColor = Foreground,
            textContentColor = MutedForeground
        )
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
                Column {
                    Text("ECHO-NET", style = MaterialTheme.typography.headlineLarge)
                    Text("Emergency Mesh Network", style = MaterialTheme.typography.bodySmall)
                }
                Surface(
                    shape = CircleShape,
                    color = CardElevated,
                    modifier = Modifier.padding(4.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .background(if (state.mode == NetworkMode.CRISIS) Crisis else Accent, CircleShape)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = state.mode.name,
                            style = MaterialTheme.typography.labelSmall,
                            color = Foreground
                        )
                    }
                }
            }
        }

        // Mode Banner
        item {
            EchoNetCard(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = if (state.mode == NetworkMode.CRISIS) Icons.Outlined.Warning else Icons.Outlined.Shield,
                        contentDescription = null,
                        tint = if (state.mode == NetworkMode.CRISIS) Crisis else Accent,
                        modifier = Modifier.size(32.dp)
                    )
                    Spacer(modifier = Modifier.width(16.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (state.mode == NetworkMode.CRISIS) "Crisis Mode Active" else "Peacetime Mode",
                            style = MaterialTheme.typography.titleMedium,
                            color = Foreground
                        )
                        Text(
                            text = if (state.mode == NetworkMode.CRISIS) "Mesh network enabled" else if (state.internetAvailable) "Internet available" else "No internet connection",
                            style = MaterialTheme.typography.bodySmall,
                            color = if (!state.internetAvailable && state.mode != NetworkMode.CRISIS) Warning else MutedForeground
                        )
                    }
                    Switch(
                        checked = state.mode == NetworkMode.CRISIS,
                        onCheckedChange = { checked ->
                            if (checked) showCrisisDialog = true
                            else viewModel.switchMode(NetworkMode.PEACETIME)
                        },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Foreground,
                            checkedTrackColor = Crisis,
                            uncheckedThumbColor = MutedForeground,
                            uncheckedTrackColor = CardElevated
                        )
                    )
                }
            }
        }

        // Stats Grid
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
            }
            Spacer(modifier = Modifier.height(8.dp))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StatCard(
                    icon = Icons.Outlined.CheckCircle,
                    value = state.packetDeliveryRatio?.let { "${it.toInt()}%" } ?: "--",
                    label = "PDR",
                    color = Accent,
                    modifier = Modifier.weight(1f)
                )
                StatCard(
                    icon = Icons.Outlined.Schedule,
                    value = state.dtnQueue.size.toString(),
                    label = "Queue",
                    color = if (state.dtnQueue.isNotEmpty()) Warning else MutedForeground,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        // Battery
        item {
            EchoNetCard(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Outlined.BatteryFull, null, tint = Foreground)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Battery", style = MaterialTheme.typography.titleMedium, color = Foreground)
                        }
                        Text("${state.myBattery}%", style = MaterialTheme.typography.titleMedium, color = Foreground)
                    }
                    Spacer(modifier = Modifier.height(12.dp))
                    val batteryColor = when {
                        state.myBattery < 20 -> Crisis
                        state.myBattery < 50 -> Warning
                        else -> Accent
                    }
                    LinearProgressIndicator(
                        progress = { state.myBattery / 100f },
                        modifier = Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)),
                        color = batteryColor,
                        trackColor = CardElevated
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    val modeLabel = when {
                        state.myBattery < 20 -> "BEACON MODE"
                        state.myBattery < 50 -> "LITE MODE"
                        else -> "FULL MODE"
                    }
                    Text(modeLabel, style = MaterialTheme.typography.labelSmall, color = batteryColor)
                }
            }
        }

        // Nearby Nodes
        item {
            SectionHeader(
                title = "Nearby Nodes",
                action = {
                    TextButton(onClick = { viewModel.scanForNodes() }) {
                        Text(if (state.isScanning) "Scanning..." else "Scan", color = Accent)
                    }
                }
            )
        }
        
        val nearbyNodes = state.nodes.filter { it.signalStrength > 40 }
        if (nearbyNodes.isEmpty()) {
            item {
                Box(
                    modifier = Modifier.fillMaxWidth().padding(32.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text("No nearby nodes found", color = MutedForeground)
                }
            }
        } else {
            items(nearbyNodes.size) { index ->
                NodeCard(node = nearbyNodes[index])
            }
        }

        // Gateway Toggle
        item {
            Spacer(modifier = Modifier.height(8.dp))
            EchoNetCard(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.padding(16.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Set as Gateway", style = MaterialTheme.typography.titleMedium, color = Foreground)
                        if (state.isGateway) {
                            Text("Broadcasting internet to mesh", style = MaterialTheme.typography.bodySmall, color = Signal)
                        }
                    }
                    Switch(
                        checked = state.isGateway,
                        onCheckedChange = { viewModel.toggleGateway() },
                        colors = SwitchDefaults.colors(checkedThumbColor = Foreground, checkedTrackColor = Signal)
                    )
                }
            }
        }
    }
}
