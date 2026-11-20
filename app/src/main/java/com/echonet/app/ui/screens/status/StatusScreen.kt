package com.echonet.app.ui.screens.status

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.echonet.app.data.local.identity.ResponderAuthManager
import com.echonet.app.data.model.NetworkMode
import com.echonet.app.ui.components.Badge
import com.echonet.app.ui.components.EchoNetCard
import com.echonet.app.ui.components.EmptyState
import com.echonet.app.ui.components.GlassyBackdrop
import com.echonet.app.ui.components.GlassyPill
import com.echonet.app.ui.components.NodeCard
import com.echonet.app.ui.components.SectionHeader
import com.echonet.app.ui.components.StatCard
import com.echonet.app.ui.theme.*

@Composable
fun StatusScreen(
    onNavigateToChat: (String) -> Unit = {},
    onNavigateToRescueInbox: () -> Unit = {},
    viewModel: StatusViewModel = hiltViewModel()
) {
    val state by viewModel.state.collectAsState()
    val responderSession by viewModel.responderSession.collectAsState()
    val identity by viewModel.identity.collectAsState()
    val authError by viewModel.authError.collectAsState()
    val authStatusMessage by viewModel.authStatusMessage.collectAsState()

    var showCrisisDialog by remember { mutableStateOf(false) }
    var showResponderModal by remember { mutableStateOf(false) }
    var passcodeInput by remember { mutableStateOf("") }
    var unitLabelInput by remember { mutableStateOf(ResponderAuthManager.DEFAULT_RESPONDER_LABEL) }

    val scanPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { perms ->
        if (perms.values.any { it }) {
            viewModel.scanForNodes()
        }
    }

    if (showCrisisDialog) {
        AlertDialog(
            onDismissRequest = { showCrisisDialog = false },
            title = { Text("Activate Crisis Mode?", color = Foreground, fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    "This intensifies BLE/Wi-Fi Direct mesh scanning, prioritizes SOS and Rescue Team DTN traffic, and switches AI Aid to Disaster Mode.",
                    color = MutedForeground
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.switchMode(NetworkMode.CRISIS)
                        showCrisisDialog = false
                    },
                    modifier = Modifier.heightIn(min = 48.dp).testTag("confirm_crisis_button"),
                    colors = ButtonDefaults.buttonColors(containerColor = Crisis)
                ) {
                    Text("ACTIVATE", color = Color.White)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showCrisisDialog = false },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text("CANCEL", color = MutedForeground)
                }
            },
            containerColor = CardGlassStrong,
            shape = RoundedCornerShape(24.dp)
        )
    }

    if (showResponderModal) {
        AlertDialog(
            onDismissRequest = {
                viewModel.clearAuthFeedback()
                showResponderModal = false
            },
            title = {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(Icons.Outlined.LocalPolice, contentDescription = null, tint = RescueCyan)
                    Text("Responder Role Verification", color = Foreground, fontWeight = FontWeight.Bold)
                }
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        if (responderSession.isVerifiedRescueTeam) {
                            "Signed TEST RESCUE TEAM credential active (${responderSession.credentialId}). Deactivate to return to Citizen mode."
                        } else {
                            "Enter the signed test responder passcode offline. Verified using embedded ECDSA P-256 issuer public key."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MutedForeground
                    )

                    if (!responderSession.isVerifiedRescueTeam) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = RescueCyan.copy(alpha = 0.10f),
                            border = BorderStroke(1.dp, RescueCyan.copy(alpha = 0.35f))
                        ) {
                            Text(
                                text = "Prototype Test Passcode: ${ResponderAuthManager.TEST_PASSCODE}",
                                style = MaterialTheme.typography.labelSmall,
                                color = RescueCyan,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
                            )
                        }

                        OutlinedTextField(
                            value = unitLabelInput,
                            onValueChange = { unitLabelInput = it },
                            label = { Text("Responder Callsign") },
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("responder_callsign_input"),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = RescueCyan,
                                unfocusedBorderColor = GlassRimTop,
                                focusedTextColor = Foreground,
                                unfocusedTextColor = Foreground
                            ),
                            shape = RoundedCornerShape(14.dp)
                        )

                        OutlinedTextField(
                            value = passcodeInput,
                            onValueChange = { passcodeInput = it },
                            label = { Text("Test Passcode or Signed Token") },
                            singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("responder_passcode_input"),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = RescueCyan,
                                unfocusedBorderColor = GlassRimTop,
                                focusedTextColor = Foreground,
                                unfocusedTextColor = Foreground
                            ),
                            shape = RoundedCornerShape(14.dp)
                        )
                    }

                    authError?.let { err ->
                        Text(
                            text = err,
                            style = MaterialTheme.typography.bodySmall,
                            color = Crisis
                        )
                    }
                    authStatusMessage?.let { msg ->
                        Text(
                            text = msg,
                            style = MaterialTheme.typography.bodySmall,
                            color = Accent
                        )
                    }
                }
            },
            confirmButton = {
                if (responderSession.isVerifiedRescueTeam) {
                    Button(
                        onClick = {
                            viewModel.deactivateResponderRole()
                            passcodeInput = ""
                            showResponderModal = false
                        },
                        modifier = Modifier.heightIn(min = 48.dp).testTag("deactivate_responder_button"),
                        colors = ButtonDefaults.buttonColors(containerColor = Crisis)
                    ) {
                        Text("Return to Citizen", color = Color.White)
                    }
                } else {
                    Button(
                        onClick = {
                            viewModel.activateResponderRole(passcodeInput, unitLabelInput)
                        },
                        modifier = Modifier.heightIn(min = 48.dp).testTag("verify_responder_button"),
                        colors = ButtonDefaults.buttonColors(containerColor = RescueCyan, contentColor = Background)
                    ) {
                        Text("Verify & Unlock", fontWeight = FontWeight.Bold)
                    }
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        viewModel.clearAuthFeedback()
                        showResponderModal = false
                    },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text("Close", color = MutedForeground)
                }
            },
            containerColor = CardGlassStrong,
            shape = RoundedCornerShape(24.dp)
        )
    }

    GlassyBackdrop(
        isCrisis = state.mode == NetworkMode.CRISIS,
        isRescueVerified = responderSession.isVerifiedRescueTeam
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
                        Text("ECHO-NET", style = MaterialTheme.typography.headlineLarge, color = Foreground)
                        val nodeLabel = identity?.let {
                            "${it.nodeName} • ${it.deviceId.take(8).uppercase()}"
                        } ?: "Decentralized Emergency Mesh"
                        Text(nodeLabel, style = MaterialTheme.typography.bodySmall, color = MutedForeground)
                    }
                    GlassyPill(
                        text = state.mode.name,
                        accentColor = if (state.mode == NetworkMode.CRISIS) Crisis else Accent,
                        icon = if (state.mode == NetworkMode.CRISIS) Icons.Outlined.Warning else Icons.Outlined.Shield
                    )
                }
            }

            // Settings & Signed Responder Role Card
            item {
                EchoNetCard(
                    modifier = Modifier.fillMaxWidth(),
                    accentTint = if (responderSession.isVerifiedRescueTeam) RescueCyan else null
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(44.dp)
                                        .background(
                                            (if (responderSession.isVerifiedRescueTeam) RescueCyan else Accent).copy(alpha = 0.16f),
                                            CircleShape
                                        )
                                        .border(
                                            1.dp,
                                            (if (responderSession.isVerifiedRescueTeam) RescueCyan else Accent).copy(alpha = 0.45f),
                                            CircleShape
                                        ),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = if (responderSession.isVerifiedRescueTeam) Icons.Outlined.LocalPolice else Icons.Outlined.VerifiedUser,
                                        contentDescription = null,
                                        tint = if (responderSession.isVerifiedRescueTeam) RescueCyan else Accent
                                    )
                                }
                                Column {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Text(
                                            text = responderSession.responderLabel,
                                            style = MaterialTheme.typography.titleMedium,
                                            color = Foreground
                                        )
                                        Badge(
                                            text = responderSession.roleBadgeText,
                                            color = if (responderSession.isVerifiedRescueTeam) RescueCyan else MutedForeground
                                        )
                                    }
                                    Text(
                                        text = if (responderSession.isVerifiedRescueTeam) {
                                            "ECDSA Responder active — receives SOS alerts & signs Rescue ACKs"
                                        } else {
                                            "Citizen / Relay node — unlock Test Rescue Team in Settings"
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MutedForeground
                                    )
                                }
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                onClick = { showResponderModal = true },
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("responder_settings_button"),
                                shape = RoundedCornerShape(14.dp),
                                border = BorderStroke(
                                    1.dp,
                                    (if (responderSession.isVerifiedRescueTeam) RescueCyan else Accent).copy(alpha = 0.55f)
                                )
                            ) {
                                Icon(
                                    Icons.Outlined.Settings,
                                    contentDescription = "Responder Settings",
                                    tint = if (responderSession.isVerifiedRescueTeam) RescueCyan else Accent,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = if (responderSession.isVerifiedRescueTeam) "Role Settings" else "Rescue Login",
                                    color = if (responderSession.isVerifiedRescueTeam) RescueCyan else Accent
                                )
                            }

                            if (responderSession.isVerifiedRescueTeam) {
                                Button(
                                    onClick = onNavigateToRescueInbox,
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 48.dp)
                                        .testTag("open_rescue_inbox_button"),
                                    shape = RoundedCornerShape(14.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = RescueCyan.copy(alpha = 0.24f),
                                        contentColor = RescueCyan
                                    )
                                ) {
                                    Icon(Icons.Outlined.Inbox, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Rescue Inbox")
                                }
                            }
                        }
                    }
                }
            }

            // Mode Banner
            item {
                EchoNetCard(
                    modifier = Modifier.fillMaxWidth(),
                    accentTint = if (state.mode == NetworkMode.CRISIS) Crisis else null
                ) {
                    Row(
                        modifier = Modifier.padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = if (state.mode == NetworkMode.CRISIS) Icons.Outlined.Warning else Icons.Outlined.Shield,
                            contentDescription = null,
                            tint = if (state.mode == NetworkMode.CRISIS) Crisis else Accent,
                            modifier = Modifier.size(30.dp)
                        )
                        Spacer(modifier = Modifier.width(14.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (state.mode == NetworkMode.CRISIS) "Crisis Mode Active" else "Peacetime Mode",
                                style = MaterialTheme.typography.titleMedium,
                                color = Foreground
                            )
                            Text(
                                text = when {
                                    state.mode == NetworkMode.CRISIS -> "High-duty BLE/Wi-Fi Direct mesh active"
                                    state.internetAvailable -> "Readiness monitoring • Internet up"
                                    else -> "Offline • Switch to Crisis Mode to boost mesh"
                                },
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
                            modifier = Modifier.testTag("crisis_mode_switch"),
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = Foreground,
                                checkedTrackColor = Crisis,
                                uncheckedThumbColor = MutedForeground,
                                uncheckedTrackColor = Color.White.copy(alpha = 0.14f)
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
                }
                Spacer(modifier = Modifier.height(8.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StatCard(
                        icon = Icons.Outlined.Wifi,
                        value = state.transportState.name,
                        label = "TCP Transport",
                        color = if (state.transportState.name == "READY") Accent else MutedForeground,
                        modifier = Modifier.weight(1f)
                    )
                    StatCard(
                        icon = Icons.Outlined.Schedule,
                        value = state.dtnQueue.size.toString(),
                        label = "DTN Queue",
                        color = if (state.dtnQueue.isNotEmpty()) Warning else MutedForeground,
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            // Battery Card
            item {
                EchoNetCard(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Outlined.BatteryFull, contentDescription = null, tint = Foreground)
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Device Battery", style = MaterialTheme.typography.titleMedium, color = Foreground)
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
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(8.dp)
                                .clip(RoundedCornerShape(4.dp)),
                            color = batteryColor,
                            trackColor = Color.White.copy(alpha = 0.08f)
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        val modeLabel = when {
                            state.myBattery < 15 -> "LOW BATTERY — RELAY THROTTLED (SOS ONLY)"
                            state.myBattery < 50 -> "LITE DUTY CYCLE MODE"
                            else -> "FULL MESH RELAY READY"
                        }
                        Text(modeLabel, style = MaterialTheme.typography.labelSmall, color = batteryColor)
                    }
                }
            }

            // Nearby ECHO-NET Nodes
            item {
                SectionHeader(
                    title = "Nearby ECHO-NET Phones",
                    action = {
                        TextButton(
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
                                    scanPermissionLauncher.launch(perms.toTypedArray())
                                }
                            },
                            modifier = Modifier.heightIn(min = 48.dp)
                        ) {
                            Text(if (state.isScanning) "Stop" else "Scan", color = Accent)
                        }
                    }
                )
            }

            if (state.nodes.isEmpty()) {
                item {
                    EmptyState(
                        icon = Icons.Outlined.SensorsOff,
                        message = "No ECHO-NET devices discovered yet"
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

            // Priority Relay / Gateway Preference Toggle
            item {
                EchoNetCard(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.padding(16.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Priority Relay / Gateway Mode", style = MaterialTheme.typography.titleMedium, color = Foreground)
                            Text(
                                text = if (state.isGateway) {
                                    "Advertising CAP_GATEWAY (+30 mesh relay priority to nearby peers)"
                                } else {
                                    "Standard relay mode (+5/+20 peer priority; bridge OFF)"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = if (state.isGateway) Signal else MutedForeground
                            )
                        }
                        Switch(
                            checked = state.isGateway,
                            onCheckedChange = { viewModel.toggleGateway() },
                            modifier = Modifier.testTag("relay_gateway_switch"),
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = Foreground,
                                checkedTrackColor = Signal,
                                uncheckedThumbColor = MutedForeground,
                                uncheckedTrackColor = Color.White.copy(alpha = 0.14f)
                            )
                        )
                    }
                }
            }
        }
    }
}
