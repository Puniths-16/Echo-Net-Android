package com.echonet.app.ui.screens.ai

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.echonet.app.data.local.ai.AiMode
import com.echonet.app.data.local.ai.EmergencyProtocol
import com.echonet.app.data.local.ai.LlmState
import com.echonet.app.data.local.ai.TriageAssessmentInput
import com.echonet.app.ui.components.Badge
import com.echonet.app.ui.components.EchoNetCard
import com.echonet.app.ui.components.GlassyBackdrop
import com.echonet.app.ui.components.GlassyPill
import com.echonet.app.ui.components.MarkdownText
import com.echonet.app.ui.theme.*
import kotlinx.coroutines.launch

@Composable
fun AiAidScreen(
    onNavigateToModels: () -> Unit = {},
    viewModel: AiAidViewModel = hiltViewModel()
) {
    val messages by viewModel.messages.collectAsState()
    val llmState by viewModel.llmState.collectAsState()
    val aiMode by viewModel.aiMode.collectAsState()
    val isGenerating by viewModel.isGenerating.collectAsState()
    val runtimeStatus by viewModel.runtimeStatus.collectAsState()
    val lastRoute by viewModel.lastRoute.collectAsState()

    var inputText by remember { mutableStateOf("") }
    var showDebug by remember { mutableStateOf(false) }
    var showTriageDialog by remember { mutableStateOf(false) }
    var showProtocolsDialog by remember { mutableStateOf(false) }
    var selectedProtocolDetail by remember { mutableStateOf<EmergencyProtocol?>(null) }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        viewModel.refreshModel()
    }

    val quickPrompts = listOf(
        "START Triage", "Victim not breathing", "Arterial bleed", "CPR adult",
        "Choking adult", "Treat burn", "Fracture splint", "Shock signs",
        "Heatstroke", "Hypothermia", "Seizure help", "Snakebite",
        "Spinal trauma", "Evacuation", "Purify water"
    )

    val density = LocalDensity.current
    val imeVisible = WindowInsets.ime.getBottom(density) > 0
    val bottomDockClearance by animateDpAsState(
        targetValue = if (imeVisible) 8.dp else 94.dp,
        animationSpec = tween(220),
        label = "ai_bottom_clearance"
    )

    GlassyBackdrop(isCrisis = aiMode == AiMode.DISASTER) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .imePadding()
        ) {
            // Header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        "AI & Emergency Aid",
                        style = MaterialTheme.typography.headlineMedium,
                        color = Foreground
                    )
                    Text(
                        text = if (aiMode == AiMode.DISASTER) {
                            "Offline Triage Active • Crisis Disaster Mode"
                        } else {
                            "Offline Deterministic Triage Active"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = if (aiMode == AiMode.DISASTER) Crisis else Accent
                    )
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    val statusColor = when (llmState) {
                        is LlmState.Ready -> Accent
                        is LlmState.Loading,
                        is LlmState.Initializing,
                        is LlmState.LoadingTokenizer,
                        is LlmState.AllocatingMemory,
                        is LlmState.WarmingUp -> Warning
                        is LlmState.NotLoaded -> MutedForeground
                        is LlmState.Error -> Crisis
                    }
                    val statusText = when (llmState) {
                        is LlmState.Ready -> "AI Ready"
                        is LlmState.Loading,
                        is LlmState.Initializing,
                        is LlmState.LoadingTokenizer,
                        is LlmState.AllocatingMemory,
                        is LlmState.WarmingUp -> "Loading"
                        is LlmState.NotLoaded -> "Triage Only"
                        is LlmState.Error -> "AI Error"
                    }

                    Box(
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .clickable { showDebug = !showDebug }
                            .testTag("ai_status_badge"),
                        contentAlignment = Alignment.Center
                    ) {
                        GlassyPill(
                            text = statusText,
                            accentColor = statusColor,
                            icon = if (llmState is LlmState.Ready) Icons.Outlined.CheckCircle else Icons.Outlined.Info
                        )
                    }

                    IconButton(
                        onClick = onNavigateToModels,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("ai_models_settings_button")
                    ) {
                        Icon(
                            Icons.Outlined.Settings,
                            contentDescription = "AI Model Settings",
                            tint = Foreground
                        )
                    }
                    IconButton(
                        onClick = { viewModel.clearChat() },
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("ai_clear_chat_button")
                    ) {
                        Icon(
                            Icons.Outlined.DeleteOutline,
                            contentDescription = "Clear AI Aid Chat",
                            tint = MutedForeground
                        )
                    }
                }
            }

            // Deterministic Action Bar: START Triage & 12 Verified Protocols
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(
                    onClick = { showTriageDialog = true },
                    colors = ButtonDefaults.buttonColors(containerColor = Crisis),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("ai_triage_button")
                ) {
                    Icon(Icons.Outlined.Emergency, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("START Triage", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                }

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .tintedGlass(accentColor = Signal, shape = RoundedCornerShape(14.dp))
                        .clickable { showProtocolsDialog = true }
                        .testTag("ai_protocols_button")
                        .padding(horizontal = 12.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Outlined.MedicalServices, contentDescription = null, tint = Signal, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            "12 Protocols",
                            style = MaterialTheme.typography.labelMedium,
                            color = Foreground,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }

            // Runtime Diagnostics Panel (tap status pill to toggle)
            if (showDebug) {
                val lastInitLog by viewModel.lastInitLog.collectAsState()
                val loadedModelPath by viewModel.loadedModelPath.collectAsState()
                val healthCheckPassed by viewModel.healthCheckPassed.collectAsState()

                EchoNetCard(
                    accentTint = Signal,
                    contentPadding = PaddingValues(14.dp),
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Runtime & Router Diagnostics", style = MaterialTheme.typography.labelMedium, color = Foreground, fontWeight = FontWeight.Bold)
                            Badge(text = "GGUF JNI", color = Signal)
                        }
                        Spacer(modifier = Modifier.height(2.dp))

                        val runtimeColor = when (runtimeStatus) {
                            RuntimeStatus.MODEL_LOADED,
                            RuntimeStatus.TOKEN_STREAM_ACTIVE,
                            RuntimeStatus.FALLBACK_ACTIVE -> Accent
                            RuntimeStatus.MODEL_INITIALIZING -> Warning
                            RuntimeStatus.INFERENCE_FAILED -> Crisis
                            RuntimeStatus.NO_MODEL -> Warning
                            RuntimeStatus.IDLE -> MutedForeground
                        }

                        DebugRow("Status:", runtimeStatus.name, runtimeColor)
                        DebugRow("Router:", lastRoute, Signal)
                        DebugRow("Emergency Triage:", "100% OPERATIONAL (Deterministic)", Accent)
                        DebugRow(
                            "LLM State:",
                            when (llmState) {
                                is LlmState.Ready -> "READY (Qwen3-0.6B Q4_K_M GGUF)"
                                is LlmState.Initializing -> "INITIALIZING LLAMA.CPP..."
                                is LlmState.LoadingTokenizer -> "LOADING TOKENIZER..."
                                is LlmState.AllocatingMemory -> "ALLOCATING RAM..."
                                is LlmState.WarmingUp -> "WARMING UP..."
                                is LlmState.Loading -> "LOADING (${((llmState as LlmState.Loading).progress * 100).toInt()}%)"
                                is LlmState.Error -> "ERROR: ${(llmState as LlmState.Error).message.take(70)}"
                                is LlmState.NotLoaded -> "NOT IMPORTED (Use AI Model Settings)"
                            },
                            runtimeColor
                        )
                        DebugRow("Active File:", loadedModelPath?.substringAfterLast("/") ?: "None", Foreground)
                        DebugRow("Warmup Check:", if (healthCheckPassed) "PASS" else "—", if (healthCheckPassed) Accent else MutedForeground)
                        DebugRow("Log:", lastInitLog, MutedForeground)

                        if (llmState !is LlmState.Ready) {
                            Spacer(modifier = Modifier.height(6.dp))
                            OutlinedButton(
                                onClick = onNavigateToModels,
                                border = BorderStroke(1.dp, Accent),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                            ) {
                                Icon(Icons.Outlined.UploadFile, contentDescription = null, tint = Accent, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Import Qwen3-0.6B .gguf Model", color = Accent)
                            }
                        }
                    }
                }
            }

            // Chat & Ambient Core Area
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentAlignment = Alignment.TopCenter
            ) {
                AiCore(
                    llmState = llmState,
                    isGenerating = isGenerating,
                    modifier = Modifier.padding(top = 36.dp)
                )

                val listState = rememberLazyListState()
                val animatedMessageIds = remember { mutableStateMapOf<String, Boolean>() }
                val isAtBottom by remember {
                    derivedStateOf { listState.firstVisibleItemIndex <= 4 }
                }

                LaunchedEffect(messages.isEmpty()) {
                    if (messages.isEmpty()) {
                        animatedMessageIds.clear()
                    }
                }

                if (messages.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.Center)
                            .padding(horizontal = 24.dp)
                    ) {
                        EchoNetCard(contentPadding = PaddingValues(18.dp)) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Badge(
                                    text = if (llmState is LlmState.Ready) "QWEN3-0.6B + TRIAGE READY" else "OFFLINE TRIAGE READY",
                                    color = if (llmState is LlmState.Ready) Accent else Signal
                                )
                                Text(
                                    text = "Deterministic first-aid protocols and START Mass-Casualty Triage always run immediately with zero LLM delay.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MutedForeground
                                )
                                if (llmState !is LlmState.Ready) {
                                    OutlinedButton(
                                        onClick = onNavigateToModels,
                                        border = BorderStroke(1.dp, Accent.copy(alpha = 0.6f)),
                                        shape = RoundedCornerShape(12.dp),
                                        modifier = Modifier.heightIn(min = 48.dp)
                                    ) {
                                        Icon(Icons.Outlined.FolderOpen, contentDescription = null, tint = Accent, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Import .gguf for Chat", color = Accent)
                                    }
                                }
                            }
                        }
                    }
                } else {
                    LaunchedEffect(messages.size, messages.firstOrNull()?.id) {
                        if (messages.isNotEmpty() && isAtBottom) {
                            runCatching { listState.animateScrollToItem(0) }
                        }
                    }

                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(16.dp),
                        reverseLayout = true,
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        itemsIndexed(messages, key = { _, msg -> msg.id }) { _, msg ->
                            val isOwn = msg.role == "user"

                            val alreadyAnimated = remember(msg.id) { animatedMessageIds[msg.id] == true }
                            val alphaAnim = remember(msg.id) { Animatable(if (alreadyAnimated) 1f else 0f) }
                            val offsetAnim = remember(msg.id) { Animatable(if (alreadyAnimated) 0f else 18f) }

                            LaunchedEffect(msg.id) {
                                if (!alreadyAnimated) {
                                    launch { alphaAnim.animateTo(1f, tween(260)) }
                                    offsetAnim.animateTo(0f, tween(260, easing = FastOutSlowInEasing))
                                    animatedMessageIds[msg.id] = true
                                }
                            }

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(bottom = 2.dp)
                                    .graphicsLayer {
                                        alpha = alphaAnim.value
                                        translationY = offsetAnim.value
                                    },
                                horizontalArrangement = if (isOwn) Arrangement.End else Arrangement.Start,
                                verticalAlignment = Alignment.Bottom
                            ) {
                                if (isOwn) {
                                    val userShape = RoundedCornerShape(20.dp, 20.dp, 6.dp, 20.dp)
                                    Box(
                                        modifier = Modifier
                                            .widthIn(max = 285.dp)
                                            .background(
                                                brush = Brush.linearGradient(
                                                    listOf(AccentDark.copy(alpha = 0.94f), Accent.copy(alpha = 0.84f))
                                                ),
                                                shape = userShape
                                            )
                                            .border(1.dp, Color.White.copy(alpha = 0.22f), userShape)
                                            .padding(horizontal = 14.dp, vertical = 10.dp)
                                    ) {
                                        MarkdownText(text = msg.content, color = Color.White)
                                    }
                                } else {
                                    when {
                                        msg.role == "triage_red" -> {
                                            TriageBadgeCard(
                                                badgeText = "START TRIAGE: IMMEDIATE (RED)",
                                                badgeColor = Crisis,
                                                subBadge = "Priority 1 • Immediate Intervention",
                                                content = msg.content
                                            )
                                        }
                                        msg.role == "triage_yellow" -> {
                                            TriageBadgeCard(
                                                badgeText = "START TRIAGE: DELAYED (YELLOW)",
                                                badgeColor = Warning,
                                                subBadge = "Priority 2 • Urgent Medical Care",
                                                content = msg.content
                                            )
                                        }
                                        msg.role == "triage_green" -> {
                                            TriageBadgeCard(
                                                badgeText = "START TRIAGE: MINOR (GREEN)",
                                                badgeColor = Accent,
                                                subBadge = "Priority 3 • Walking Wounded",
                                                content = msg.content
                                            )
                                        }
                                        msg.role == "triage_black" -> {
                                            TriageBadgeCard(
                                                badgeText = "START TRIAGE: EXPECTANT (BLACK)",
                                                badgeColor = MutedForeground,
                                                subBadge = "Priority 4 • Palliative / Deceased",
                                                content = msg.content
                                            )
                                        }
                                        msg.role == "protocol" -> {
                                            EchoNetCard(
                                                accentTint = Signal,
                                                contentPadding = PaddingValues(14.dp),
                                                modifier = Modifier.widthIn(max = 340.dp)
                                            ) {
                                                Column {
                                                    Row(
                                                        modifier = Modifier.fillMaxWidth(),
                                                        horizontalArrangement = Arrangement.SpaceBetween,
                                                        verticalAlignment = Alignment.CenterVertically
                                                    ) {
                                                        Badge(text = "VERIFIED PROTOCOL", color = Signal)
                                                        Text(
                                                            "Deterministic",
                                                            style = MaterialTheme.typography.labelSmall,
                                                            color = MutedForeground
                                                        )
                                                    }
                                                    Spacer(modifier = Modifier.height(8.dp))
                                                    MarkdownText(text = msg.content, color = Foreground)
                                                }
                                            }
                                        }
                                        else -> {
                                            EchoNetCard(
                                                shape = RoundedCornerShape(20.dp, 20.dp, 20.dp, 6.dp),
                                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
                                                modifier = Modifier.widthIn(max = 310.dp)
                                            ) {
                                                Column {
                                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                                        Icon(
                                                            Icons.Outlined.AutoAwesome,
                                                            contentDescription = null,
                                                            tint = Signal,
                                                            modifier = Modifier.size(14.dp)
                                                        )
                                                        Spacer(modifier = Modifier.width(6.dp))
                                                        Text(
                                                            "ECHO-NET AI (Advisory)",
                                                            style = MaterialTheme.typography.labelSmall,
                                                            color = MutedForeground,
                                                            fontWeight = FontWeight.SemiBold
                                                        )
                                                    }
                                                    Spacer(modifier = Modifier.height(6.dp))
                                                    MarkdownText(
                                                        text = msg.content + if (msg.isStreaming) " ▌" else "",
                                                        color = Foreground
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Quick prompts strip
            LazyRow(
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(quickPrompts) { prompt ->
                    Box(
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .glassmorphism(
                                shape = RoundedCornerShape(18.dp),
                                backgroundColor = if (isGenerating) CardGlass else CardElevated.copy(alpha = 0.72f),
                                borderColor = if (isGenerating) GlassRimBottom else Accent.copy(alpha = 0.42f)
                            )
                            .clickable(enabled = !isGenerating) {
                                if (prompt == "START Triage") {
                                    showTriageDialog = true
                                } else {
                                    viewModel.sendMessage(prompt)
                                }
                            }
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = prompt,
                            style = MaterialTheme.typography.labelMedium,
                            color = if (isGenerating) MutedForeground else Accent,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
            }

            // Frosted Input Dock (above bottom navigation bar when keyboard closed)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 6.dp)
                    .navigationBarsPadding()
                    .padding(bottom = bottomDockClearance)
                    .glassmorphism(shape = RoundedCornerShape(28.dp), backgroundColor = CardGlassStrong)
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextField(
                    value = inputText,
                    onValueChange = { inputText = it },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("ai_prompt_input"),
                    placeholder = { Text("Ask emergency guidance...", color = MutedForeground) },
                    colors = TextFieldDefaults.colors(
                        focusedContainerColor = Color.Transparent,
                        unfocusedContainerColor = Color.Transparent,
                        focusedTextColor = Foreground,
                        unfocusedTextColor = Foreground,
                        focusedIndicatorColor = Color.Transparent,
                        unfocusedIndicatorColor = Color.Transparent
                    ),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(
                        onSend = {
                            if (inputText.isNotBlank() && !isGenerating) {
                                viewModel.sendMessage(inputText)
                                inputText = ""
                            }
                        }
                    )
                )
                Spacer(modifier = Modifier.width(6.dp))
                IconButton(
                    onClick = {
                        if (isGenerating) {
                            viewModel.stopGeneration()
                        } else if (inputText.isNotBlank()) {
                            viewModel.sendMessage(inputText)
                            inputText = ""
                        }
                    },
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(if (isGenerating) Crisis else Accent)
                        .testTag("ai_send_button")
                ) {
                    if (isGenerating) {
                        Icon(Icons.Outlined.Stop, contentDescription = "Stop generating", tint = Color.White)
                    } else {
                        Icon(Icons.AutoMirrored.Outlined.Send, contentDescription = "Send prompt", tint = Background)
                    }
                }
            }
        }
    }

    if (showTriageDialog) {
        TriageAssessmentDialog(
            onDismiss = { showTriageDialog = false },
            onAssess = { input -> viewModel.performTriage(input) }
        )
    }

    if (showProtocolsDialog) {
        ProtocolsListDialog(
            protocols = viewModel.protocols,
            onDismiss = { showProtocolsDialog = false },
            onSelectProtocol = { protocol -> selectedProtocolDetail = protocol }
        )
    }

    selectedProtocolDetail?.let { protocol ->
        ProtocolDetailDialog(
            protocol = protocol,
            onDismiss = { selectedProtocolDetail = null },
            onPostToChat = {
                viewModel.selectProtocol(protocol)
                selectedProtocolDetail = null
            }
        )
    }
}

@Composable
private fun DebugRow(label: String, value: String, color: Color = Foreground) {
    Row {
        Text("$label ", style = MaterialTheme.typography.bodySmall, color = MutedForeground)
        Text(value, style = MaterialTheme.typography.bodySmall, color = color)
    }
}

@Composable
private fun TriageBadgeCard(
    badgeText: String,
    badgeColor: Color,
    subBadge: String,
    content: String
) {
    EchoNetCard(
        accentTint = badgeColor,
        contentPadding = PaddingValues(14.dp),
        modifier = Modifier.widthIn(max = 340.dp)
    ) {
        Column {
            Badge(text = badgeText, color = badgeColor)
            Spacer(modifier = Modifier.height(6.dp))
            Text(subBadge, style = MaterialTheme.typography.labelSmall, color = MutedForeground)
            Spacer(modifier = Modifier.height(8.dp))
            MarkdownText(text = content, color = Foreground)
            Spacer(modifier = Modifier.height(8.dp))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                Text(
                    "START Triage Algorithm • Zero LLM",
                    style = MaterialTheme.typography.labelSmall,
                    color = MutedForeground
                )
            }
        }
    }
}

@Composable
private fun TriageAssessmentDialog(
    onDismiss: () -> Unit,
    onAssess: (TriageAssessmentInput) -> Unit
) {
    var selectedTab by remember { mutableStateOf(0) }
    var canWalk by remember { mutableStateOf(false) }
    var isBreathing by remember { mutableStateOf(true) }
    var breathingAfterReposition by remember { mutableStateOf<Boolean?>(null) }
    var respiratoryRate by remember { mutableStateOf(20) }
    var radialPulsePresent by remember { mutableStateOf(true) }
    var canObeyCommands by remember { mutableStateOf(true) }
    var hasSevereBleeding by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.Emergency, contentDescription = null, tint = Crisis)
                Spacer(modifier = Modifier.width(8.dp))
                Column {
                    Text("START Triage Assessment", style = MaterialTheme.typography.titleMedium, color = Foreground, fontWeight = FontWeight.Bold)
                    Text("Deterministic Clinical RPM Algorithm", style = MaterialTheme.typography.labelSmall, color = Accent)
                }
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 440.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilterChip(
                        selected = selectedTab == 0,
                        onClick = { selectedTab = 0 },
                        label = { Text("Scenarios") },
                        modifier = Modifier.heightIn(min = 48.dp),
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = AccentDark,
                            selectedLabelColor = Color.White
                        )
                    )
                    FilterChip(
                        selected = selectedTab == 1,
                        onClick = { selectedTab = 1 },
                        label = { Text("Step-by-Step Vitals") },
                        modifier = Modifier.heightIn(min = 48.dp),
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = AccentDark,
                            selectedLabelColor = Color.White
                        )
                    )
                }

                if (selectedTab == 0) {
                    Text("Tap any casualty scenario to evaluate instantly:", style = MaterialTheme.typography.bodySmall, color = MutedForeground)
                    Spacer(modifier = Modifier.height(8.dp))

                    val scenarios = listOf(
                        Triple(
                            "Casualty 1: Catastrophic Bleeding (RED)",
                            "Ambulatory casualty with spurting arterial bleed (MARCH override)",
                            TriageAssessmentInput(canWalk = true, hasSevereBleeding = true)
                        ),
                        Triple(
                            "Casualty 2: Airway Obstruction (RED)",
                            "Apneic casualty; breathing resumed after head-tilt airway opening",
                            TriageAssessmentInput(canWalk = false, isBreathing = false, breathingAfterReposition = true)
                        ),
                        Triple(
                            "Casualty 3: Tachypnea > 30 bpm (RED)",
                            "Rapid breathing (35 bpm), gasping for air, palpable radial pulse",
                            TriageAssessmentInput(canWalk = false, isBreathing = true, respiratoryRateBpm = 35)
                        ),
                        Triple(
                            "Casualty 4: Compound Fracture (YELLOW)",
                            "Non-ambulatory leg fracture, normal breathing (18 bpm), obeys commands",
                            TriageAssessmentInput(canWalk = false, isBreathing = true, respiratoryRateBpm = 18, radialPulsePresent = true, canObeyCommands = true)
                        ),
                        Triple(
                            "Casualty 5: Walking Wounded (GREEN)",
                            "Ambulatory casualty able to follow instructions, minor scrapes",
                            TriageAssessmentInput(canWalk = true, hasSevereBleeding = false)
                        ),
                        Triple(
                            "Casualty 6: Expectant / Deceased (BLACK)",
                            "No spontaneous respiration after manual airway repositioning",
                            TriageAssessmentInput(canWalk = false, isBreathing = false, breathingAfterReposition = false)
                        )
                    )

                    scenarios.forEach { (title, subtitle, input) ->
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 4.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(CardElevated.copy(alpha = 0.72f))
                                .border(1.dp, Border.copy(alpha = 0.55f), RoundedCornerShape(12.dp))
                                .clickable {
                                    onAssess(input)
                                    onDismiss()
                                }
                                .padding(12.dp)
                        ) {
                            Column {
                                Text(title, style = MaterialTheme.typography.labelLarge, color = Foreground, fontWeight = FontWeight.SemiBold)
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MutedForeground)
                            }
                        }
                    }
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text("1. Can casualty walk?", style = MaterialTheme.typography.bodySmall, color = Foreground)
                            Switch(checked = canWalk, onCheckedChange = { canWalk = it })
                        }
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text("2. Catastrophic external bleed?", style = MaterialTheme.typography.bodySmall, color = Foreground)
                            Switch(checked = hasSevereBleeding, onCheckedChange = { hasSevereBleeding = it })
                        }
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text("3. Spontaneous breathing present?", style = MaterialTheme.typography.bodySmall, color = Foreground)
                            Switch(checked = isBreathing, onCheckedChange = { isBreathing = it })
                        }
                        if (!isBreathing) {
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Text("   Breathing after airway reposition?", style = MaterialTheme.typography.bodySmall, color = Foreground)
                                Switch(
                                    checked = breathingAfterReposition == true,
                                    onCheckedChange = { breathingAfterReposition = it }
                                )
                            }
                        } else {
                            Text("4. Respiratory rate: $respiratoryRate bpm", style = MaterialTheme.typography.bodySmall, color = Foreground)
                            Slider(
                                value = respiratoryRate.toFloat(),
                                onValueChange = { respiratoryRate = it.toInt() },
                                valueRange = 5f..45f,
                                steps = 7
                            )
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Text("5. Radial pulse palpable?", style = MaterialTheme.typography.bodySmall, color = Foreground)
                                Switch(checked = radialPulsePresent, onCheckedChange = { radialPulsePresent = it })
                            }
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Text("6. Can obey simple commands?", style = MaterialTheme.typography.bodySmall, color = Foreground)
                                Switch(checked = canObeyCommands, onCheckedChange = { canObeyCommands = it })
                            }
                        }

                        Button(
                            onClick = {
                                onAssess(
                                    TriageAssessmentInput(
                                        canWalk = canWalk,
                                        isBreathing = isBreathing,
                                        breathingAfterReposition = if (!isBreathing) breathingAfterReposition else null,
                                        respiratoryRateBpm = if (isBreathing) respiratoryRate else null,
                                        radialPulsePresent = if (isBreathing) radialPulsePresent else null,
                                        canObeyCommands = if (isBreathing) canObeyCommands else null,
                                        hasSevereBleeding = hasSevereBleeding
                                    )
                                )
                                onDismiss()
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = Crisis),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .padding(top = 6.dp)
                        ) {
                            Text("Run START Triage Algorithm", color = Color.White, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text("Close", color = MutedForeground)
            }
        },
        containerColor = CardGlassStrong,
        shape = RoundedCornerShape(24.dp)
    )
}

@Composable
private fun ProtocolsListDialog(
    protocols: List<EmergencyProtocol>,
    onDismiss: () -> Unit,
    onSelectProtocol: (EmergencyProtocol) -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.MedicalServices, contentDescription = null, tint = Signal)
                Spacer(modifier = Modifier.width(8.dp))
                Column {
                    Text("12 Verified Offline Protocols", style = MaterialTheme.typography.titleMedium, color = Foreground, fontWeight = FontWeight.Bold)
                    Text("100% Deterministic • Zero LLM Dependency", style = MaterialTheme.typography.labelSmall, color = Signal)
                }
            }
        },
        text = {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 400.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(protocols) { protocol ->
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(CardElevated.copy(alpha = 0.72f))
                            .border(1.dp, Border.copy(alpha = 0.55f), RoundedCornerShape(12.dp))
                            .clickable { onSelectProtocol(protocol) }
                            .padding(12.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(protocol.title, style = MaterialTheme.typography.labelLarge, color = Foreground, fontWeight = FontWeight.SemiBold)
                                Text(protocol.category.name, style = MaterialTheme.typography.labelSmall, color = MutedForeground)
                            }
                            val badgeColor = when (protocol.offlinePriorityLevel) {
                                1 -> Crisis
                                2 -> Warning
                                else -> Accent
                            }
                            Badge(text = "P${protocol.offlinePriorityLevel}", color = badgeColor)
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text("Close", color = MutedForeground)
            }
        },
        containerColor = CardGlassStrong,
        shape = RoundedCornerShape(24.dp)
    )
}

@Composable
private fun ProtocolDetailDialog(
    protocol: EmergencyProtocol,
    onDismiss: () -> Unit,
    onPostToChat: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Column {
                Text(protocol.title, style = MaterialTheme.typography.titleMedium, color = Foreground, fontWeight = FontWeight.Bold)
                Text("Priority Level ${protocol.offlinePriorityLevel} • Verified Guidance", style = MaterialTheme.typography.labelSmall, color = Accent)
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 380.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                Text("IMMEDIATE DISASTER ACTIONS", style = MaterialTheme.typography.labelSmall, color = Signal, fontWeight = FontWeight.Bold)
                Spacer(modifier = Modifier.height(4.dp))
                MarkdownText(text = protocol.shortInstructions, color = Foreground)

                Spacer(modifier = Modifier.height(12.dp))
                HorizontalDivider(color = Border)
                Spacer(modifier = Modifier.height(12.dp))

                Text("DETAILED CLINICAL STEPS", style = MaterialTheme.typography.labelSmall, color = MutedForeground, fontWeight = FontWeight.Bold)
                Spacer(modifier = Modifier.height(4.dp))
                MarkdownText(text = protocol.detailedInstructions, color = Foreground)
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onPostToChat()
                    onDismiss()
                },
                colors = ButtonDefaults.buttonColors(containerColor = Accent),
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text("Add to Chat Log", color = Background, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text("Back", color = MutedForeground)
            }
        },
        containerColor = CardGlassStrong,
        shape = RoundedCornerShape(24.dp)
    )
}
