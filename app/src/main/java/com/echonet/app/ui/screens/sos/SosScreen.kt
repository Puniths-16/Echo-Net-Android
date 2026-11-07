package com.echonet.app.ui.screens.sos

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.echonet.app.data.model.Priority
import com.echonet.app.ui.components.EchoNetCard
import com.echonet.app.ui.components.PulseRing
import com.echonet.app.ui.components.SectionHeader
import com.echonet.app.ui.theme.*
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.Spring
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.sp
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.shadow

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
    var selectedCategory by remember { mutableStateOf<SosCategory?>(null) }
    
    // We removed showConfirmDialog completely because we are transitioning to the Hold-to-Activate system.

    val bgColor by animateColorAsState(
        targetValue = if (isBroadcasting) CrisisDark else Background,
        animationSpec = tween(1000),
        label = "bg_color"
    )

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(bgColor, Background))),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(24.dp)
    ) {
        // Header
        item {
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
        }

        // Telemetry Dashboard
        item {
            TelemetryDashboard(isBroadcasting, networkState.nodes.size)
        }

        // Category Selection
        item {
            Text("Emergency Type", style = MaterialTheme.typography.titleMedium, color = Foreground)
            Spacer(modifier = Modifier.height(12.dp))
            // LazyVerticalGrid inside LazyColumn isn't allowed directly with infinite height, 
            // so we use standard Rows/Columns for the 3x2 grid.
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

        // Big SOS Button (Hold to Activate)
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
                    isEnabled = selectedCategory != null,
                    onActivate = {
                        selectedCategory?.let { viewModel.broadcastSos(it.label) }
                    },
                    onCancel = {
                        viewModel.cancelSos()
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

    androidx.compose.foundation.layout.Box(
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
fun TelemetryDashboard(isBroadcasting: Boolean, activeNodes: Int) {
    // Latency mock replaced with a stable placeholder until Phase 5 networking
    val pingTime = if (activeNodes > 0) 42 else 0

    Box(
        modifier = Modifier.fillMaxWidth().glassmorphism(shape = RoundedCornerShape(24.dp))
    ) {
        Column(modifier = Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                TelemetryData("NETWORK STATE", if (isBroadcasting) "TX_ACTIVE" else "STANDBY", if (isBroadcasting) SosRed else Accent, showPulse = true)
                TelemetryData("MESH NODES", "$activeNodes ACTIVE", Foreground)
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                TelemetryData("AVG LATENCY", "${pingTime}ms", Foreground)
                TelemetryData("GPS STATUS", "ACQUIRING...", Warning)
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
    val infiniteTransition = androidx.compose.animation.core.rememberInfiniteTransition(label = "pulse")
    val alpha by infiniteTransition.animateFloat(
        initialValue = 0.2f,
        targetValue = 1f,
        animationSpec = androidx.compose.animation.core.infiniteRepeatable(
            animation = tween(800, easing = androidx.compose.animation.core.LinearEasing),
            repeatMode = androidx.compose.animation.core.RepeatMode.Reverse
        ),
        label = "pulse_alpha"
    )
    androidx.compose.foundation.layout.Box(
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
    onCancel: () -> Unit,
    modifier: Modifier = Modifier
) {
    var isPressed by remember { mutableStateOf(false) }
    var progress by remember { mutableStateOf(0f) }
    val haptics = LocalHapticFeedback.current

    // Animate progress smoothly back to 0 if released early
    val animatedProgress by animateFloatAsState(
        targetValue = progress,
        animationSpec = if (isPressed) tween(0) else spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessLow
        ),
        label = "hold_progress"
    )

    // Handle the holding logic
    LaunchedEffect(isPressed) {
        if (isPressed && !isBroadcasting && isEnabled) {
            val startTime = System.currentTimeMillis()
            val holdDuration = 1500L // 1.5 seconds activation
            var nextHapticThreshold = 0.2f
            
            while (progress < 1f) {
                val elapsed = System.currentTimeMillis() - startTime
                progress = (elapsed.toFloat() / holdDuration).coerceIn(0f, 1f)
                
                // Subtle haptic escalation
                if (progress >= nextHapticThreshold && progress < 1f) {
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    // Haptic ticks get faster as you approach 100%
                    nextHapticThreshold += if (progress < 0.6f) 0.2f else 0.15f
                }
                
                if (progress >= 1f) {
                    // Strong confirmation haptic
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    onActivate()
                    isPressed = false
                    progress = 0f
                    break
                }
                kotlinx.coroutines.delay(16) // ~60fps update
            }
        } else if (!isPressed) {
            progress = 0f
        }
    }

    Box(
        modifier = modifier
            .size(240.dp) // Much larger touch target to accommodate the aura
            .pointerInput(isBroadcasting, isEnabled) {
                detectTapGestures(
                    onPress = {
                        if (isBroadcasting) {
                            onCancel()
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
        // Glowing Aura (breathes behind the button)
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

        // Outer Hardware Bezel (Housing)
        Box(
            modifier = Modifier
                .size(186.dp)
                .shadow(elevation = 12.dp, shape = CircleShape)
                .background(Brush.linearGradient(listOf(CardElevated, Card)), CircleShape)
                .border(1.dp, Border.copy(alpha = 0.5f), CircleShape)
        )

        // Progress Ring Track (The deep dark hole)
        Box(
            modifier = Modifier
                .size(160.dp)
                .background(Background, CircleShape)
                .border(3.dp, Color(0xFF0F0F0F), CircleShape) // Inner lip
        )
        
        // Active Progress Ring (Fills the groove)
        if (!isBroadcasting && isEnabled) {
            CircularProgressIndicator(
                progress = animatedProgress,
                modifier = Modifier.size(160.dp),
                color = SosRed,
                strokeWidth = 6.dp,
                strokeCap = StrokeCap.Round,
                trackColor = Color.Transparent
            )
        }

        // Inner Circle / The Actual Button
        val scale by animateFloatAsState(
            targetValue = if (isPressed && !isBroadcasting) 0.94f else 1f,
            animationSpec = spring(
                dampingRatio = Spring.DampingRatioMediumBouncy,
                stiffness = Spring.StiffnessLow
            ),
            label = "button_scale"
        )
        
        // Define premium 3D radial gradients (convex lighting)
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
                // Strong drop shadow so the button floats over the deep dark hole
                .shadow(elevation = if (isPressed) 4.dp else 16.dp, shape = CircleShape)
                .background(
                    if (isBroadcasting) broadcastGradient 
                    else if (isEnabled) activeGradient 
                    else disabledGradient,
                    shape = CircleShape
                )
                .border(
                    width = 1.5.dp,
                    // Bright shiny rim when enabled, muted grey rim when disabled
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
