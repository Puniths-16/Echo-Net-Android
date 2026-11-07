package com.echonet.app.ui.screens.onboarding

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import com.echonet.app.ui.theme.*

import androidx.activity.compose.BackHandler
import androidx.compose.ui.platform.LocalContext
import android.app.Activity

@Composable
fun OnboardingScreen(
    onComplete: () -> Unit,
    viewModel: OnboardingViewModel = hiltViewModel()
) {
    val state by viewModel.state.collectAsState()
    val context = LocalContext.current

    // Enforce mandatory onboarding: back button exits app
    BackHandler {
        (context as? Activity)?.finish()
    }

    LaunchedEffect(state.isComplete) {
        if (state.isComplete) onComplete()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        Color(0xFF0A0D13),
                        Color(0xFF0D1520),
                        Color(0xFF0A1A15)
                    )
                )
            )
    ) {
        // Step indicator
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 48.dp)
                .padding(horizontal = 60.dp),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            repeat(4) { index ->
                val isActive = index <= state.currentStep
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 4.dp)
                        .height(3.dp)
                        .background(
                            if (isActive) Accent else CardElevated,
                            RoundedCornerShape(2.dp)
                        )
                )
            }
        }

        // Content
        AnimatedContent(
            targetState = state.currentStep,
            modifier = Modifier.fillMaxSize(),
            transitionSpec = {
                slideIntoContainer(
                    towards = AnimatedContentTransitionScope.SlideDirection.Left,
                    animationSpec = tween(400)
                ) togetherWith slideOutOfContainer(
                    towards = AnimatedContentTransitionScope.SlideDirection.Left,
                    animationSpec = tween(400)
                )
            },
            label = "onboarding_step"
        ) { step ->
            when (step) {
                0 -> WelcomeStep(onNext = { viewModel.nextStep() })
                1 -> NodeNameStep(
                    nodeName = state.nodeName,
                    onNameChange = { viewModel.updateNodeName(it) },
                    onNext = { viewModel.initializeIdentity() },
                    isLoading = state.isInitializing,
                    isValid = state.isNodeNameValid,
                    errorText = state.nodeNameError
                )
                2 -> PermissionsStep(onNext = { viewModel.nextStep() })
                3 -> ReadyStep(
                    identity = state.identity,
                    onComplete = { viewModel.completeOnboarding() }
                )
            }
        }
    }
}

@Composable
private fun WelcomeStep(onNext: () -> Unit) {
    val pulseAnim = rememberInfiniteTransition(label = "pulse")
    val scale by pulseAnim.animateFloat(
        initialValue = 0.9f,
        targetValue = 1.1f,
        animationSpec = infiniteRepeatable(tween(2000), RepeatMode.Reverse),
        label = "scale"
    )
    val alpha by pulseAnim.animateFloat(
        initialValue = 0.3f,
        targetValue = 0.8f,
        animationSpec = infiniteRepeatable(tween(2000), RepeatMode.Reverse),
        label = "alpha"
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        // Animated signal icon
        Box(contentAlignment = Alignment.Center) {
            // Outer ring
            Box(
                modifier = Modifier
                    .size(140.dp)
                    .scale(scale)
                    .alpha(alpha)
                    .border(2.dp, Accent.copy(alpha = 0.3f), CircleShape)
            )
            // Middle ring
            Box(
                modifier = Modifier
                    .size(100.dp)
                    .scale(scale * 0.95f)
                    .alpha(alpha * 1.2f)
                    .border(2.dp, Accent.copy(alpha = 0.5f), CircleShape)
            )
            // Center icon
            Surface(
                shape = CircleShape,
                color = AccentDark,
                modifier = Modifier.size(72.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        Icons.Outlined.CellTower,
                        contentDescription = null,
                        tint = Accent,
                        modifier = Modifier.size(36.dp)
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(48.dp))

        Text(
            "ECHO-NET",
            style = MaterialTheme.typography.headlineLarge.copy(
                fontWeight = FontWeight.Bold,
                fontSize = 36.sp,
                letterSpacing = 4.sp
            ),
            color = Foreground
        )

        Spacer(modifier = Modifier.height(8.dp))

        Text(
            "Decentralized Emergency Network",
            style = MaterialTheme.typography.titleMedium,
            color = Accent
        )

        Spacer(modifier = Modifier.height(32.dp))

        Text(
            "Transform your smartphone into an emergency communication node. " +
                "When infrastructure fails, your device becomes part of a self-healing mesh network.",
            style = MaterialTheme.typography.bodyLarge,
            color = MutedForeground,
            textAlign = TextAlign.Center,
            lineHeight = 24.sp
        )

        Spacer(modifier = Modifier.height(48.dp))

        // Feature chips
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly
        ) {
            FeatureChip(Icons.Outlined.WifiOff, "Offline")
            FeatureChip(Icons.Outlined.Lock, "Encrypted")
            FeatureChip(Icons.Outlined.Sensors, "Mesh")
        }

        Spacer(modifier = Modifier.height(48.dp))

        Button(
            onClick = onNext,
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp),
            colors = ButtonDefaults.buttonColors(containerColor = Accent),
            shape = RoundedCornerShape(16.dp)
        ) {
            Text(
                "Begin Setup",
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                color = Background
            )
            Spacer(modifier = Modifier.width(8.dp))
            Icon(Icons.Filled.ArrowForward, null, tint = Background)
        }
    }
}

@Composable
private fun FeatureChip(icon: ImageVector, label: String) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = Card,
        modifier = Modifier.border(1.dp, Border, RoundedCornerShape(12.dp))
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Icon(icon, null, tint = Accent, modifier = Modifier.size(20.dp))
            Spacer(modifier = Modifier.height(4.dp))
            Text(label, style = MaterialTheme.typography.labelSmall, color = MutedForeground)
        }
    }
}

@Composable
private fun NodeNameStep(
    nodeName: String,
    onNameChange: (String) -> Unit,
    onNext: () -> Unit,
    isLoading: Boolean,
    isValid: Boolean,
    errorText: String?
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Surface(
            shape = CircleShape,
            color = SignalDark,
            modifier = Modifier.size(72.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(Icons.Outlined.Person, null, tint = Signal, modifier = Modifier.size(36.dp))
            }
        }

        Spacer(modifier = Modifier.height(32.dp))

        Text(
            "Name Your Node",
            style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold),
            color = Foreground
        )

        Spacer(modifier = Modifier.height(8.dp))

        Text(
            "This name identifies your device in the mesh network.\nOther nodes will see this name.",
            style = MaterialTheme.typography.bodyMedium,
            color = MutedForeground,
            textAlign = TextAlign.Center
        )

        Spacer(modifier = Modifier.height(40.dp))

        OutlinedTextField(
            value = nodeName,
            onValueChange = onNameChange,
            modifier = Modifier.fillMaxWidth(),
            label = { Text("Node Name", color = MutedForeground) },
            placeholder = { Text("e.g. ALPHA, RESCUE-1", color = MutedForeground.copy(alpha = 0.5f)) },
            singleLine = true,
            isError = errorText != null,
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = if (errorText != null) Crisis else Accent,
                unfocusedBorderColor = Border,
                focusedLabelColor = if (errorText != null) Crisis else Accent,
                errorBorderColor = Crisis,
                errorLabelColor = Crisis,
                cursorColor = Accent,
                focusedTextColor = Foreground,
                unfocusedTextColor = Foreground
            ),
            shape = RoundedCornerShape(16.dp),
            keyboardOptions = KeyboardOptions(
                capitalization = KeyboardCapitalization.Characters,
                imeAction = ImeAction.Done
            ),
            keyboardActions = KeyboardActions(onDone = { if (isValid) onNext() }),
            trailingIcon = {
                Text(
                    "${nodeName.length}/12",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (errorText != null) Crisis else MutedForeground
                )
            }
        )

        Spacer(modifier = Modifier.height(8.dp))

        if (errorText != null) {
            Text(
                errorText,
                style = MaterialTheme.typography.labelSmall,
                color = Crisis
            )
        } else {
            Text(
                "Use A-Z, 0-9, hyphen. Min 3 chars. e.g. ALPHA-1, RESCUE-7",
                style = MaterialTheme.typography.labelSmall,
                color = MutedForeground.copy(alpha = 0.6f)
            )
        }

        Spacer(modifier = Modifier.height(48.dp))

        Button(
            onClick = onNext,
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp),
            enabled = isValid && !isLoading,
            colors = ButtonDefaults.buttonColors(containerColor = Accent),
            shape = RoundedCornerShape(16.dp)
        ) {
            if (isLoading) {
                CircularProgressIndicator(
                    modifier = Modifier.size(24.dp),
                    color = Background,
                    strokeWidth = 2.dp
                )
                Spacer(modifier = Modifier.width(12.dp))
                Text("Generating Identity...", color = Background)
            } else {
                Text(
                    "Generate Identity",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = Background
                )
                Spacer(modifier = Modifier.width(8.dp))
                Icon(Icons.Outlined.Key, null, tint = Background)
            }
        }
    }
}

@Composable
private fun PermissionsStep(onNext: () -> Unit) {
    val permissions = buildList {
        add(Manifest.permission.ACCESS_FINE_LOCATION)
        add(Manifest.permission.ACCESS_COARSE_LOCATION)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            add(Manifest.permission.BLUETOOTH_SCAN)
            add(Manifest.permission.BLUETOOTH_CONNECT)
            add(Manifest.permission.BLUETOOTH_ADVERTISE)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            add(Manifest.permission.POST_NOTIFICATIONS)
            add(Manifest.permission.NEARBY_WIFI_DEVICES)
        }
    }

    var permissionsGranted by remember { mutableStateOf(false) }

    val launcher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        permissionsGranted = results.values.all { it }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Surface(
            shape = CircleShape,
            color = WarningDark,
            modifier = Modifier.size(72.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(Icons.Outlined.Security, null, tint = Warning, modifier = Modifier.size(36.dp))
            }
        }

        Spacer(modifier = Modifier.height(32.dp))

        Text(
            "Permissions Required",
            style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold),
            color = Foreground
        )

        Spacer(modifier = Modifier.height(8.dp))

        Text(
            "ECHO-NET needs these permissions to create the mesh network:",
            style = MaterialTheme.typography.bodyMedium,
            color = MutedForeground,
            textAlign = TextAlign.Center
        )

        Spacer(modifier = Modifier.height(32.dp))

        // Permission cards
        PermissionCard(
            icon = Icons.Outlined.MyLocation,
            title = "Location",
            description = "Discover nearby devices and share GPS in emergencies",
            color = Signal
        )
        Spacer(modifier = Modifier.height(12.dp))
        PermissionCard(
            icon = Icons.Outlined.Bluetooth,
            title = "Bluetooth",
            description = "Scan and connect to nearby mesh nodes via BLE",
            color = Accent
        )
        Spacer(modifier = Modifier.height(12.dp))
        PermissionCard(
            icon = Icons.Outlined.Wifi,
            title = "Wi-Fi Direct",
            description = "High-bandwidth data transfer between devices",
            color = Warning
        )
        Spacer(modifier = Modifier.height(12.dp))
        PermissionCard(
            icon = Icons.Outlined.Notifications,
            title = "Notifications",
            description = "Alert you of incoming SOS and messages",
            color = Crisis
        )

        Spacer(modifier = Modifier.height(40.dp))

        if (!permissionsGranted) {
            Button(
                onClick = { launcher.launch(permissions.toTypedArray()) },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(56.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Accent),
                shape = RoundedCornerShape(16.dp)
            ) {
                Icon(Icons.Outlined.Security, null, tint = Background)
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    "Grant Permissions",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = Background
                )
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        TextButton(
            onClick = onNext,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                if (permissionsGranted) "Continue →" else "Skip for Now",
                color = if (permissionsGranted) Accent else MutedForeground
            )
        }
    }
}

@Composable
private fun PermissionCard(
    icon: ImageVector,
    title: String,
    description: String,
    color: Color
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = Card,
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, Border, RoundedCornerShape(12.dp))
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(icon, null, tint = color, modifier = Modifier.size(24.dp))
            Spacer(modifier = Modifier.width(16.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall, color = Foreground)
                Text(description, style = MaterialTheme.typography.bodySmall, color = MutedForeground)
            }
        }
    }
}

@Composable
private fun ReadyStep(
    identity: com.echonet.app.data.model.DeviceIdentity?,
    onComplete: () -> Unit
) {
    val checkAnim = rememberInfiniteTransition(label = "check")
    val checkScale by checkAnim.animateFloat(
        initialValue = 0.95f,
        targetValue = 1.05f,
        animationSpec = infiniteRepeatable(tween(1500), RepeatMode.Reverse),
        label = "checkScale"
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Surface(
            shape = CircleShape,
            color = AccentDark,
            modifier = Modifier
                .size(88.dp)
                .scale(checkScale)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(Icons.Filled.CheckCircle, null, tint = Accent, modifier = Modifier.size(48.dp))
            }
        }

        Spacer(modifier = Modifier.height(32.dp))

        Text(
            "Node Ready",
            style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold),
            color = Accent
        )

        Spacer(modifier = Modifier.height(8.dp))

        Text(
            "Your device is now an ECHO-NET node",
            style = MaterialTheme.typography.bodyLarge,
            color = MutedForeground
        )

        Spacer(modifier = Modifier.height(40.dp))

        // Identity card
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = Card,
            modifier = Modifier
                .fillMaxWidth()
                .border(1.dp, Accent.copy(alpha = 0.3f), RoundedCornerShape(16.dp))
        ) {
            Column(modifier = Modifier.padding(24.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Outlined.CellTower, null, tint = Accent, modifier = Modifier.size(20.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("NODE IDENTITY", style = MaterialTheme.typography.labelMedium, color = Accent)
                }

                Spacer(modifier = Modifier.height(20.dp))

                IdentityRow("Node Name", identity?.nodeName ?: "—")
                Spacer(modifier = Modifier.height(12.dp))
                IdentityRow("Device ID", identity?.deviceId?.take(8)?.uppercase() ?: "—")
                Spacer(modifier = Modifier.height(12.dp))
                IdentityRow("Key Fingerprint", identity?.fingerprint ?: "—")
                Spacer(modifier = Modifier.height(12.dp))
                IdentityRow("Encryption", "ECDH + AES-256-GCM")
            }
        }

        Spacer(modifier = Modifier.height(48.dp))

        Button(
            onClick = onComplete,
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp),
            colors = ButtonDefaults.buttonColors(containerColor = Accent),
            shape = RoundedCornerShape(16.dp)
        ) {
            Text(
                "Enter ECHO-NET",
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                color = Background
            )
            Spacer(modifier = Modifier.width(8.dp))
            Icon(Icons.Filled.ArrowForward, null, tint = Background)
        }
    }
}

@Composable
private fun IdentityRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = MutedForeground)
        Text(
            value,
            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Bold),
            color = Foreground
        )
    }
}
