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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import com.echonet.app.data.model.Priority
import com.echonet.app.ui.components.EchoNetCard
import com.echonet.app.ui.components.GlassyBackdrop
import com.echonet.app.ui.components.GlassyPill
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
fun SosScreen(
    onNavigateToChat: (String) -> Unit = {},
    viewModel: SosViewModel = hiltViewModel()
) {
    val isBroadcasting by viewModel.isBroadcasting.collectAsState()
    val networkState by viewModel.networkState.collectAsState()
    val deliveryStage by viewModel.deliveryStage.collectAsState()
    val isAcknowledged by viewModel.isAcknowledged.collectAsState()
    val verifiedResponderName by viewModel.verifiedResponderName.collectAsState()
    val locationConsent by viewModel.locationConsentEnabled.collectAsState()
    val authenticConnectionState by viewModel.authenticConnectionState.collectAsState()
    val authenticGpsStatus by viewModel.authenticGpsStatus.collectAsState()

    var selectedCategory by remember { mutableStateOf<SosCategory?>(null) }
    var showCancelConfirmDialog by remember { mutableStateOf(false) }

    if (showCancelConfirmDialog) {
        AlertDialog(
            onDismissRequest = { showCancelConfirmDialog = false },
            title = {
                Text("Cancel Emergency SOS?", color = Foreground, fontWeight = FontWeight.Bold)
            },
            text = {
                Text(
                    "A signed cancellation notice will be broadcast across the mesh to inform relay nodes and responders.",
                    color = MutedForeground
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showCancelConfirmDialog = false
                        viewModel.cancelSos()
                    },
                    modifier = Modifier.heightIn(min = 48.dp).testTag("confirm_cancel_sos_button"),
                    colors = ButtonDefaults.buttonColors(containerColor = SosRed)
                ) {
                    Text("Cancel SOS Broadcast", color = Color.White)
                }
            },
            dismissButton = {
                OutlinedButton(
                    onClick = { showCancelConfirmDialog = false },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text("Keep Active", color = Foreground)
                }
            },
            containerColor = CardGlassStrong,
            shape = RoundedCornerShape(24.dp)
        )
    }

    GlassyBackdrop(
        isCrisis = true,
        isRescueVerified = networkState.isRescueTeam
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 112.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp)
        ) {
            // Top Header
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text("Emergency SOS", style = MaterialTheme.typography.headlineLarge, color = Foreground)
                        Text(
                            text = "Priority-0 DTN Distress Channel",
                            style = MaterialTheme.typography.bodySmall,
                            color = MutedForeground
                        )
                    }
                    if (isBroadcasting) {
                        GlassyPill(
                            text = if (isAcknowledged) "ACK VERIFIED" else "BROADCASTING",
                            accentColor = if (isAcknowledged) Accent else SosRed,
                            icon = if (isAcknowledged) Icons.Outlined.Verified else Icons.Outlined.Sensors
                        )
                    }
                }
            }

            // Authentic Telemetry Dashboard
            item {
                TelemetryDashboard(
                    isBroadcasting = isBroadcasting,
                    connectionState = authenticConnectionState,
                    gpsStatus = authenticGpsStatus
                )
            }

            // Truthful 3-Stage Delivery Lifecycle Card
            if (isBroadcasting || deliveryStage != SosDeliveryStage.IDLE) {
                item {
                    SosDeliveryLifecycleCard(
                        stage = deliveryStage,
                        isAcknowledged = isAcknowledged,
                        verifiedResponderName = verifiedResponderName
                    )
                }
            }

            // Direct Message Rescue Team Tactical CTA (no contact acceptance required)
            item {
                EchoNetCard(
                    modifier = Modifier.fillMaxWidth(),
                    accentTint = RescueCyan
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Direct Rescue Team Message",
                                style = MaterialTheme.typography.titleMedium,
                                color = Foreground
                            )
                            Text(
                                text = "Multi-hop citizen help channel — delivers without contact acceptance",
                                style = MaterialTheme.typography.bodySmall,
                                color = MutedForeground
                            )
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Button(
                            onClick = {
                                viewModel.openRescueDispatchThread(onNavigateToChat)
                            },
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("sos_message_rescue_button"),
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = RescueCyan.copy(alpha = 0.24f),
                                contentColor = RescueCyan
                            )
                        ) {
                            Icon(Icons.Outlined.LocalPolice, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Message", fontWeight = FontWeight.SemiBold)
                        }
                    }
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

            // Hold SOS Button
            item {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(260.dp),
                    contentAlignment = Alignment.Center
                ) {
                    if (isBroadcasting) {
                        PulseRing(color = if (isAcknowledged) Accent else SosRed, size = 160.dp)
                    }

                    HoldToActivateButton(
                        isBroadcasting = isBroadcasting,
                        isEnabled = true,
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

            // Tactical Commands
            item {
                SectionHeader(title = "Tactical Commands")
                Spacer(modifier = Modifier.height(8.dp))
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    TacticalCommandChip(
                        icon = Icons.Outlined.Place,
                        label = "Relay GPS Coordinates",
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
}

@Composable
fun SosDeliveryLifecycleCard(
    stage: SosDeliveryStage,
    isAcknowledged: Boolean,
    verifiedResponderName: String? = null
) {
    EchoNetCard(
        modifier = Modifier.fillMaxWidth(),
        accentTint = if (isAcknowledged) Accent else SosRed
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "LIVE SOS DELIVERY LIFECYCLE",
                    style = MaterialTheme.typography.labelSmall,
                    color = MutedForeground,
                    letterSpacing = 1.4.sp
                )
                Text(
                    text = when (stage) {
                        SosDeliveryStage.STORED_LOCALLY -> "STAGE 1/3: QUEUED"
                        SosDeliveryStage.RELAYED_VIA_PEER -> "STAGE 2/3: MESH RELAYED"
                        SosDeliveryStage.ACKNOWLEDGED -> "STAGE 3/3: RESCUE ACK"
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
                LifecycleStageItem(
                    title = "Stored Locally",
                    subtitle = "Room Durable",
                    icon = Icons.Outlined.Save,
                    isActive = stage != SosDeliveryStage.IDLE,
                    isSuccess = true
                )

                Icon(Icons.Outlined.ArrowForward, contentDescription = null, tint = MutedForeground, modifier = Modifier.size(16.dp))

                LifecycleStageItem(
                    title = "Relayed",
                    subtitle = "Peer Hop",
                    icon = Icons.Outlined.Sensors,
                    isActive = stage == SosDeliveryStage.RELAYED_VIA_PEER || stage == SosDeliveryStage.ACKNOWLEDGED,
                    isSuccess = stage == SosDeliveryStage.RELAYED_VIA_PEER || stage == SosDeliveryStage.ACKNOWLEDGED
                )

                Icon(Icons.Outlined.ArrowForward, contentDescription = null, tint = MutedForeground, modifier = Modifier.size(16.dp))

                LifecycleStageItem(
                    title = "Verified ACK",
                    subtitle = "Rescue Signed",
                    icon = if (isAcknowledged) Icons.Outlined.Verified else Icons.Outlined.HourglassEmpty,
                    isActive = isAcknowledged,
                    isSuccess = isAcknowledged
                )
            }

            if (stage == SosDeliveryStage.RELAYED_VIA_PEER && !isAcknowledged) {
                Text(
                    text = "Forwarded to nearby relay peer(s). Relay acceptance is not confirmation of final Rescue Team receipt.",
                    style = MaterialTheme.typography.bodySmall,
                    color = Warning
                )
            } else if (stage == SosDeliveryStage.ACKNOWLEDGED) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = Accent.copy(alpha = 0.14f),
                    border = BorderStroke(1.dp, Accent.copy(alpha = 0.45f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Outlined.Verified, contentDescription = null, tint = Accent, modifier = Modifier.size(18.dp))
                        Text(
                            text = "ECDSA-signed acknowledgement verified from ${verifiedResponderName ?: "Test Rescue Team"}.",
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
                .size(38.dp)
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
    EchoNetCard(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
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
                    uncheckedTrackColor = Color.White.copy(alpha = 0.14f)
                )
            )
        }
    }
}

@Composable
fun CategoryItem(category: SosCategory, selected: SosCategory?, modifier: Modifier = Modifier, onClick: (SosCategory) -> Unit) {
    val isSelected = category == selected
    val bgColor by animateColorAsState(
        targetValue = if (isSelected) category.color.copy(alpha = 0.20f) else CardGlass,
        label = "cat_bg"
    )
    val borderColor by animateColorAsState(
        targetValue = if (isSelected) category.color else GlassRimTop,
        label = "cat_border"
    )

    Box(
        modifier = modifier
            .heightIn(min = 84.dp)
            .pressFeedback { onClick(category) }
            .background(bgColor, RoundedCornerShape(20.dp))
            .border(if (isSelected) 1.5.dp else 1.dp, borderColor, RoundedCornerShape(20.dp))
            .padding(vertical = 18.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(category.icon, contentDescription = category.label, tint = category.color, modifier = Modifier.size(26.dp))
            Spacer(modifier = Modifier.height(6.dp))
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
    connectionState: String,
    gpsStatus: String
) {
    EchoNetCard(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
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
        Text(label, style = MaterialTheme.typography.labelSmall, color = MutedForeground, letterSpacing = 1.4.sp)
        Spacer(modifier = Modifier.height(4.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (showPulse) {
                BlinkingDot(color = valueColor)
                Spacer(modifier = Modifier.width(6.dp))
            }
            Text(
                text = value,
                style = MaterialTheme.typography.bodySmall,
                color = valueColor,
                fontFamily = MonoFontFamily,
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
    Box(modifier = Modifier.size(8.dp).background(color.copy(alpha = alpha), CircleShape))
}

@Composable
fun TacticalCommandChip(
    icon: ImageVector,
    label: String,
    color: Color,
    onClick: () -> Unit
) {
    EchoNetCard(
        modifier = Modifier
            .fillMaxWidth()
            .pressFeedback(onClick = onClick)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .padding(horizontal = 18.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(icon, contentDescription = label, tint = color, modifier = Modifier.size(26.dp))
            Spacer(modifier = Modifier.width(14.dp))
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

    LaunchedEffect(isPressed) {
        if (isPressed && !isBroadcasting && isEnabled) {
            val startTime = System.currentTimeMillis()
            val holdDuration = 3000L
            var nextHapticThreshold = 0.15f

            while (progress < 1f) {
                val elapsed = System.currentTimeMillis() - startTime
                progress = (elapsed.toFloat() / holdDuration).coerceIn(0f, 1f)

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
                kotlinx.coroutines.delay(16)
            }
        } else if (!isPressed) {
            progress = 0f
        }
    }

    Box(
        modifier = modifier
            .size(240.dp)
            .testTag("sos_hold_button")
            .pointerInput(isBroadcasting, isEnabled) {
                detectTapGestures(
                    onPress = {
                        if (isBroadcasting) {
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

        Box(
            modifier = Modifier
                .size(186.dp)
                .shadow(elevation = 12.dp, shape = CircleShape)
                .background(Brush.linearGradient(listOf(CardGlassStrong, CardGlass)), CircleShape)
                .border(1.dp, GlassRimTop, CircleShape)
        )

        Box(
            modifier = Modifier
                .size(160.dp)
                .background(Background, CircleShape)
                .border(3.dp, Color(0xFF101624), CircleShape)
        )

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
            colors = listOf(Color.Transparent, SosRed.copy(alpha = 0.18f))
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
                    contentDescription = if (isBroadcasting) "Cancel SOS" else "Hold 3 seconds to send SOS",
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
