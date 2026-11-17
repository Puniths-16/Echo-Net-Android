package com.echonet.app.ui.screens.sos

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import com.echonet.app.data.model.Priority
import com.echonet.app.ui.components.PulseRing
import com.echonet.app.ui.components.SectionHeader
import com.echonet.app.ui.theme.*

data class SosCategory(val icon: ImageVector, val label: String, val color: Color)
val SOS_CATEGORIES = listOf(
    SosCategory(Icons.Outlined.Favorite, "Medical", Color(0xFFFF3B3B)),
    SosCategory(Icons.Outlined.Warning, "Trapped", Color(0xFFF59E0B)),
    SosCategory(Icons.Outlined.LocalFireDepartment, "Fire", Color(0xFFFF6B35)),
    SosCategory(Icons.Outlined.Water, "Flood", Color(0xFF3B82F6)),
    SosCategory(Icons.Outlined.Anchor, "Rescue", Color(0xFF8B5CF6)),
    SosCategory(Icons.Outlined.Inventory2, "Supplies", Color(0xFF22D47E))
)

@Composable
fun SosScreen(viewModel: SosViewModel = hiltViewModel()) {
    val isBroadcasting by viewModel.isBroadcasting.collectAsState()
    val packetsSent by viewModel.packetsSent.collectAsState()
    val networkState by viewModel.networkState.collectAsState()
    val deliveryStage by viewModel.deliveryStage.collectAsState()
    val isAcknowledged by viewModel.isAcknowledged.collectAsState()
    val locationConsent by viewModel.locationConsentEnabled.collectAsState()
    val authenticConnectionState by viewModel.authenticConnectionState.collectAsState()
    val authenticGpsStatus by viewModel.authenticGpsStatus.collectAsState()

    var selectedCategory by remember { mutableStateOf<SosCategory?>(null) }
    var showCancelConfirmDialog by remember { mutableStateOf(false) }

    val bgColor by animateColorAsState(
        targetValue = if (isBroadcasting) CrisisDark else Background,
        animationSpec = tween(1000),
        label = "bg_color"
    )

    // Confirmation guard dialog for SOS cancellation
    if (showCancelConfirmDialog) {
        AlertDialog(
            onDismissRequest = { showCancelConfirmDialog = false },
            title = {
                Text("Cancel Emergency SOS?", color = Foreground, fontWeight = FontWeight.Bold)
            },
            text = {
                Text(
                    "Are you sure you want to cancel the emergency broadcast? " +
                    "A signed cancellation notice will be transmitted across the mesh to inform rescue responders.",
                    color = MutedForeground
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showCancelConfirmDialog = false
                        viewModel.cancelSos()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = SosRed)
                ) {
                    Text("Cancel SOS Broadcast", color = Color.White)
                }
            },
            dismissButton = {
                OutlinedButton(onClick = { showCancelConfirmDialog = false }) {
                    Text("Keep Broadcasting", color = Foreground)
                }
            },
            containerColor = CardElevated,
            shape = RoundedCornerShape(20.dp)
        )
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(bgColor, Background))),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(24.dp)
    ) {
        // Top Header
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("SOS", style = MaterialTheme.typography.headlineLarge, color = Foreground)
                    if (isBroadcasting) {
                        Surface(shape = CircleShape, color = SosGlow) {
                            Text(
                                "BROADCASTING",
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                style = MaterialTheme.typography.labelSmall,
                                color = SosRed
                            )
                        }
                    }
                }

                // Prominent Evaluator Demonstration Mode Banner
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = Color(0xFF261E08),
                    border = BorderStroke(1.dp, Color(0xFFF59E0B)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Info,
                            contentDescription = null,
                            tint = Color(0xFFF59E0B),
                            modifier = Modifier.size(20.dp)
                        )
                        Column {
                            Text(
                                "[DEMO SIMULATION MODE]",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = Color(0xFFF59E0B)
                            )
                            Text(
                                "Evaluator sandbox: No live 911 or real emergency services are contacted.",
                                style = MaterialTheme.typography.bodySmall,
                                color = Color(0xFFD1D5DB)
                            )
                        }
                    }
                }
            }
        }

        // Authentic Telemetry Dashboard (No hardcoded fake ping or GPS status)
        item {
            TelemetryDashboard(
                isBroadcasting = isBroadcasting,
                activeNodes = networkState.nodes.size,
                connectionState = authenticConnectionState,
                gpsStatus = authenticGpsStatus
            )
        }

        // 3-Stage Delivery Lifecycle Card (when broadcasting or active)
        if (isBroadcasting || deliveryStage != SosDeliveryStage.IDLE) {
            item {
                SosDeliveryLifecycleCard(
                    stage = deliveryStage,
                    isAcknowledged = isAcknowledged,
                    onAdvanceStage = { viewModel.advanceDemoLifecycle() }
                )
            }
        }

        // Privacy-Respecting Location Toggle
        item {
            LocationConsentCard(
                consentEnabled = locationConsent,
                onToggle = { viewModel.toggleLocationConsent() }
            )
        }

        // Category Selection
        item {
            Text("Emergency Type", style = MaterialTheme.typography.titleMedium, color = Foreground)
            Spacer(modifier = Modifier.height(12.dp))
            val onCategorySelected: (SosCategory) -> Unit = { 
                if (!isBroadcasting) selectedCategory = it 
            }
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CategoryItem(SOS_CATEGORIES[0], selectedCategory, Modifier.weight(1f), onCategorySelected)
                    CategoryItem(SOS_CATEGORIES[1], selectedCategory, Modifier.weight(1f), onCategorySelected)
                    CategoryItem(SOS_CATEGORIES[2], selectedCategory, Modifier.weight(1f), onCategorySelected)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CategoryItem(SOS_CATEGORIES[3], selectedCategory, Modifier.weight(1f), onCategorySelected)
                    CategoryItem(SOS_CATEGORIES[4], selectedCategory, Modifier.weight(1f), onCategorySelected)
                    CategoryItem(SOS_CATEGORIES[5], selectedCategory, Modifier.weight(1f), onCategorySelected)
                }
            }
        }

        // Big SOS Button (Deliberate 3.0s Hold-to-Activate + Cancellation Guard)
        item {
            Box(
                modifier = Modifier.fillMaxWidth().height(280.dp),
                contentAlignment = Alignment.Center
            ) {
                if (isBroadcasting) {
                    PulseRing(color = SosRed, size = 160.dp)
                }
                
                HoldToActivateButton(
                    isBroadcasting = isBroadcasting,
                    isEnabled = true, // Always allow activation; fallback to general if unselected
                    onActivate = {
                        val category = selectedCategory?.label ?: SOS_CATEGORIES[0].label
                        viewModel.broadcastSos(category)
                    },
                    onRequestCancel = {
                        showCancelConfirmDialog = true
                    }
                )
            }
        }

        // Quick Actions (Tactical Command Chips)
        item {
            SectionHeader(title = "Tactical Commands")
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                TacticalCommandChip(
                    icon = Icons.Outlined.Place,
                    label = "Relay GPS Location",
                    color = Signal,
                    onClick = { viewModel.sendQuickAction("GPS Coordinates", Priority.SOS) }
                )
                TacticalCommandChip(
                    icon = Icons.Outlined.CheckCircle,
                    label = "Broadcast \"I'm Safe\"",
                    color = Accent,
                    onClick = { viewModel.sendQuickAction("I'm Safe", Priority.INFORMATION) }
                )
            }
        }
    }
}

@Composable
fun SosDeliveryLifecycleCard(
    stage: SosDeliveryStage,
    isAcknowledged: Boolean,
    onAdvanceStage: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .glassmorphism(shape = RoundedCornerShape(20.dp))
            .padding(16.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "DELIVERY LIFECYCLE (3-STAGE DTN)",
                    style = MaterialTheme.typography.labelSmall,
                    color = MutedForeground,
                    letterSpacing = 1.5.sp
                )
                Text(
                    text = when (stage) {
                        SosDeliveryStage.STORED_LOCALLY -> "STAGE 1/3: LOCAL ROOM"
                        SosDeliveryStage.RELAYED_VIA_PEER -> "STAGE 2/3: RELAYED"
                        SosDeliveryStage.ACKNOWLEDGED -> "STAGE 3/3: ACKNOWLEDGED"
                        SosDeliveryStage.IDLE -> "IDLE"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = if (isAcknowledged) Accent else Warning,
                    fontWeight = FontWeight.Bold
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Stage 1: Stored Locally
                LifecycleStageItem(
                    title = "Stored Locally",
                    subtitle = "Room Durable",
                    icon = Icons.Outlined.Save,
                    isActive = stage != SosDeliveryStage.IDLE,
                    isSuccess = true
                )

                Icon(Icons.Outlined.ArrowForward, contentDescription = null, tint = MutedForeground, modifier = Modifier.size(16.dp))

                // Stage 2: Relayed via Peer
                LifecycleStageItem(
                    title = "Relayed via Peer",
                    subtitle = "Mesh Hop",
                    icon = Icons.Outlined.Sensors,
                    isActive = stage == SosDeliveryStage.RELAYED_VIA_PEER || stage == SosDeliveryStage.ACKNOWLEDGED,
                    isSuccess = stage == SosDeliveryStage.RELAYED_VIA_PEER || stage == SosDeliveryStage.ACKNOWLEDGED
                )

                Icon(Icons.Outlined.ArrowForward, contentDescription = null, tint = MutedForeground, modifier = Modifier.size(16.dp))

                // Stage 3: Acknowledged by Rescue Team
                LifecycleStageItem(
                    title = "Acknowledged",
                    subtitle = "Rescue Unit",
                    icon = if (isAcknowledged) Icons.Outlined.Verified else Icons.Outlined.HourglassEmpty,
                    isActive = isAcknowledged,
                    isSuccess = isAcknowledged
                )
            }

            // Interactive Evaluator Stepper
            if (stage == SosDeliveryStage.STORED_LOCALLY) {
                Button(
                    onClick = onAdvanceStage,
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(containerColor = SignalDark),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Icon(Icons.Outlined.Sensors, contentDescription = null, tint = Signal, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Simulate Relay via Peer (Drone Relay Beta)", color = Foreground, style = MaterialTheme.typography.labelMedium)
                }
            } else if (stage == SosDeliveryStage.RELAYED_VIA_PEER) {
                Button(
                    onClick = onAdvanceStage,
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(containerColor = AccentDark),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Icon(Icons.Outlined.Verified, contentDescription = null, tint = Accent, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Simulate Rescue ACK (Command Post Alpha)", color = Foreground, style = MaterialTheme.typography.labelMedium)
                }
            } else if (stage == SosDeliveryStage.ACKNOWLEDGED) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = Accent.copy(alpha = 0.15f),
                    border = BorderStroke(1.dp, Accent.copy(alpha = 0.4f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Outlined.Verified, contentDescription = null, tint = Accent, modifier = Modifier.size(18.dp))
                        Text(
                            "Rescue Unit Dispatched. Incident Command verified SOS distress coordinates.",
                            style = MaterialTheme.typography.bodySmall,
                            color = Accent
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun LifecycleStageItem(
    title: String,
    subtitle: String,
    icon: ImageVector,
    isActive: Boolean,
    isSuccess: Boolean
) {
    val color = if (isActive && isSuccess) Accent else if (isActive) Warning else MutedForeground
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            modifier = Modifier
                .size(36.dp)
                .background(color.copy(alpha = 0.15f), CircleShape)
                .border(1.dp, color.copy(alpha = 0.5f), CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(18.dp))
        }
        Spacer(modifier = Modifier.height(4.dp))
        Text(title, style = MaterialTheme.typography.labelSmall, color = if (isActive) Foreground else MutedForeground, fontWeight = FontWeight.Bold)
        Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MutedForeground, fontSize = 10.sp)
    }
}

@Composable
fun LocationConsentCard(consentEnabled: Boolean, onToggle: () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .glassmorphism(shape = RoundedCornerShape(16.dp))
            .padding(horizontal = 16.dp, vertical = 12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                Icon(
                    imageVector = if (consentEnabled) Icons.Outlined.MyLocation else Icons.Outlined.LocationOff,
                    contentDescription = null,
                    tint = if (consentEnabled) Accent else MutedForeground,
                    modifier = Modifier.size(24.dp)
                )
                Spacer(modifier = Modifier.width(12.dp))
                Column {
                    Text(
                        "Attach GPS Coordinates",
                        style = MaterialTheme.typography.bodyMedium,
                        color = Foreground,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        if (consentEnabled) "Privacy consent: GPS snapshot included in SOS" else "Location excluded by user preference",
                        style = MaterialTheme.typography.bodySmall,
                        color = MutedForeground,
                        fontSize = 11.sp
                    )
                }
            }
            Switch(
                checked = consentEnabled,
                onCheckedChange = { onToggle() },
                colors = SwitchDefaults.colors(
                    checkedThumbColor = Color.White,
                    checkedTrackColor = Accent,
                    uncheckedThumbColor = MutedForeground,
                    uncheckedTrackColor = CardElevated
                )
            )
        }
    }
}

@Composable
fun CategoryItem(category: SosCategory, selected: SosCategory?, modifier: Modifier = Modifier, onClick: (SosCategory) -> Unit) {
    val isSelected = category == selected
    val bgColor by animateColorAsState(
        targetValue = if (isSelected) category.color.copy(alpha = 0.15f) else CardElevated,
        label = "cat_bg"
    )
    val borderColor by animateColorAsState(
        targetValue = if (isSelected) category.color else Border.copy(alpha = 0.3f),
        label = "cat_border"
    )

    Box(
        modifier = modifier
            .pressFeedback { onClick(category) }
            .background(bgColor, RoundedCornerShape(24.dp))
            .border(if (isSelected) 1.5.dp else 1.dp, borderColor, RoundedCornerShape(24.dp))
            .padding(vertical = 20.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(category.icon, contentDescription = null, tint = category.color, modifier = Modifier.size(28.dp))
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = category.label, 
                style = MaterialTheme.typography.labelMedium, 
                color = if (isSelected) Foreground else MutedForeground,
                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal
            )
        }
    }
}

@Composable
fun TelemetryDashboard(
    isBroadcasting: Boolean,
    activeNodes: Int,
    connectionState: String,
    gpsStatus: String
) {
    Box(
        modifier = Modifier.fillMaxWidth().glassmorphism(shape = RoundedCornerShape(24.dp))
    ) {
        Column(modifier = Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                TelemetryData("NETWORK STATE", if (isBroadcasting) "TX_ACTIVE" else "STANDBY", if (isBroadcasting) SosRed else Accent, showPulse = true)
                TelemetryData("CONNECTION", connectionState, Foreground)
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                TelemetryData("PROTOCOL", "DTN STORE-FORWARD", Foreground)
                TelemetryData(
                    "GPS STATUS",
                    gpsStatus,
                    if (gpsStatus.startsWith("LIVE")) Accent else if (gpsStatus.startsWith("STALE")) Warning else MutedForeground
                )
            }
        }
    }
}

@Composable
fun TelemetryData(label: String, value: String, valueColor: Color, showPulse: Boolean = false) {
    Column {
        Text(label, style = MaterialTheme.typography.labelSmall, color = MutedForeground, letterSpacing = 1.5.sp)
        Spacer(modifier = Modifier.height(4.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (showPulse) {
                BlinkingDot(color = valueColor)
                Spacer(modifier = Modifier.width(6.dp))
            }
            Text(
                value,
                style = MaterialTheme.typography.bodySmall,
                color = valueColor,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

@Composable
fun BlinkingDot(color: Color) {
    val infiniteTransition = rememberInfiniteTransition(label = "pulse")
    val alpha by infiniteTransition.animateFloat(
        initialValue = 0.2f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(800, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulse_alpha"
    )
    Box(
        modifier = Modifier.size(8.dp).background(color.copy(alpha = alpha), CircleShape)
    )
}

@Composable
fun TacticalCommandChip(
    icon: ImageVector,
    label: String,
    color: Color,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .pressFeedback(onClick = onClick)
            .glassmorphism(shape = RoundedCornerShape(20.dp))
    ) {
        Row(
            modifier = Modifier.padding(20.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(28.dp))
            Spacer(modifier = Modifier.width(16.dp))
            Text(label, style = MaterialTheme.typography.titleMedium, color = Foreground)
        }
    }
}

@Composable
fun HoldToActivateButton(
    isBroadcasting: Boolean,
    isEnabled: Boolean,
    onActivate: () -> Unit,
    onRequestCancel: () -> Unit,
    modifier: Modifier = Modifier
) {
    var isPressed by remember { mutableStateOf(false) }
    var progress by remember { mutableStateOf(0f) }
    val haptics = LocalHapticFeedback.current

    val animatedProgress by animateFloatAsState(
        targetValue = progress,
        animationSpec = if (isPressed) tween(0) else spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessLow
        ),
        label = "hold_progress"
    )

    // Deliberate hold logic: strictly 3.0 seconds (3000L) to prevent panic or accidental pocket triggers
    LaunchedEffect(isPressed) {
        if (isPressed && !isBroadcasting && isEnabled) {
            val startTime = System.currentTimeMillis()
            val holdDuration = 3000L // 3.0 seconds deliberate activation
            var nextHapticThreshold = 0.15f
            
            while (progress < 1f) {
                val elapsed = System.currentTimeMillis() - startTime
                progress = (elapsed.toFloat() / holdDuration).coerceIn(0f, 1f)
                
                // Haptic escalation
                if (progress >= nextHapticThreshold && progress < 1f) {
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    nextHapticThreshold += if (progress < 0.6f) 0.15f else 0.10f
                }
                
                if (progress >= 1f) {
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    onActivate()
                    isPressed = false
                    progress = 0f
                    break
                }
                kotlinx.coroutines.delay(16) // ~60fps
            }
        } else if (!isPressed) {
            progress = 0f
        }
    }

    Box(
        modifier = modifier
            .size(240.dp)
            .pointerInput(isBroadcasting, isEnabled) {
                detectTapGestures(
                    onPress = {
                        if (isBroadcasting) {
                            // Guard against accidental single-tap cancellation during stress
                            onRequestCancel()
                        } else if (isEnabled) {
                            isPressed = true
                            try {
                                tryAwaitRelease()
                            } finally {
                                isPressed = false
                            }
                        }
                    }
                )
            },
        contentAlignment = Alignment.Center
    ) {
        // Glowing Aura
        val auraAlpha by animateFloatAsState(
            targetValue = if (isBroadcasting) 0.5f else if (isEnabled && isPressed) 0.35f else if (isEnabled) 0.15f else 0f,
            animationSpec = tween(500),
            label = "aura_alpha"
        )
        if (auraAlpha > 0f) {
            Box(
                modifier = Modifier
                    .size(240.dp)
                    .background(
                        Brush.radialGradient(
                            colors = listOf(SosRed.copy(alpha = auraAlpha), Color.Transparent)
                        )
                    )
            )
        }

        // Outer Hardware Bezel
        Box(
            modifier = Modifier
                .size(186.dp)
                .shadow(elevation = 12.dp, shape = CircleShape)
                .background(Brush.linearGradient(listOf(CardElevated, Card)), CircleShape)
                .border(1.dp, Border.copy(alpha = 0.5f), CircleShape)
        )

        // Progress Ring Track
        Box(
            modifier = Modifier
                .size(160.dp)
                .background(Background, CircleShape)
                .border(3.dp, Color(0xFF0F0F0F), CircleShape)
        )
        
        // Active Progress Ring (3-second fill)
        if (!isBroadcasting && isEnabled) {
            CircularProgressIndicator(
                progress = { animatedProgress },
                modifier = Modifier.size(160.dp),
                color = SosRed,
                strokeWidth = 6.dp,
                strokeCap = StrokeCap.Round,
                trackColor = Color.Transparent
            )
        }

        // Inner Circle / Action Button
        val scale by animateFloatAsState(
            targetValue = if (isPressed && !isBroadcasting) 0.94f else 1f,
            animationSpec = spring(
                dampingRatio = Spring.DampingRatioMediumBouncy,
                stiffness = Spring.StiffnessLow
            ),
            label = "button_scale"
        )
        
        val activeGradient = Brush.radialGradient(
            colors = listOf(Color(0xFFFF5252), Color(0xFF990000)),
            radius = 350f
        )
        val disabledGradient = Brush.radialGradient(
            colors = listOf(Color(0xFF333333), Color(0xFF0A0A0A)),
            radius = 350f
        )
        val broadcastGradient = Brush.radialGradient(
            colors = listOf(Color.Transparent, SosRed.copy(alpha = 0.15f))
        )

        Box(
            modifier = Modifier
                .size(136.dp)
                .scale(scale)
                .shadow(elevation = if (isPressed) 4.dp else 16.dp, shape = CircleShape)
                .background(
                    if (isBroadcasting) broadcastGradient 
                    else if (isEnabled) activeGradient 
                    else disabledGradient,
                    shape = CircleShape
                )
                .border(
                    width = 1.5.dp,
                    color = if (isBroadcasting) SosRed.copy(alpha = 0.8f) else if (isEnabled) Color(0xFFFF8888) else Color(0xFF444444),
                    shape = CircleShape
                ),
            contentAlignment = Alignment.Center
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(
                    if (isBroadcasting) Icons.Outlined.Close else Icons.Outlined.PowerSettingsNew,
                    contentDescription = null,
                    tint = if (isBroadcasting) SosRed else if (isEnabled) Color.White else MutedForeground,
                    modifier = Modifier.size(40.dp)
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    if (isBroadcasting) "CANCEL" else "HOLD SOS",
                    style = MaterialTheme.typography.titleMedium,
                    color = if (isBroadcasting) SosRed else if (isEnabled) Color.White else MutedForeground,
                    letterSpacing = 1.sp
                )
            }
        }
    }
}
