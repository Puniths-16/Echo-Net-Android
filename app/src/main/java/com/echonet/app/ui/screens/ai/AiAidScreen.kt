package com.echonet.app.ui.screens.ai

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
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
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.echonet.app.data.local.ai.EmergencyProtocol
import com.echonet.app.data.local.ai.LlmState
import com.echonet.app.data.local.ai.TriageAssessmentInput
import com.echonet.app.data.local.ai.TriageCategory
import com.echonet.app.data.local.ai.TriageResult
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
    val installedModel by viewModel.installedModel.collectAsState()
    val isGenerating by viewModel.isGenerating.collectAsState()
    val runtimeStatus by viewModel.runtimeStatus.collectAsState()
    val lastRoute by viewModel.lastRoute.collectAsState()
    var inputText by remember { mutableStateOf("") }
    var showDebug by remember { mutableStateOf(false) }
    var showTriageDialog by remember { mutableStateOf(false) }
    var showProtocolsDialog by remember { mutableStateOf(false) }
    var selectedProtocolDetail by remember { mutableStateOf<EmergencyProtocol?>(null) }

    // Refresh model state when returning from AI Models screen
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        viewModel.refreshModel()
    }

    val quickPrompts = listOf(
        "START Triage", "Victim not breathing", "Arterial bleed", "CPR adult",
        "Choking adult", "Treat burn", "Fracture splint", "Shock signs",
        "Heatstroke", "Hypothermia", "Seizure help", "Snakebite",
        "Spinal trauma", "Evacuation", "Purify water"
    )

    Column(modifier = Modifier.fillMaxSize().background(Background).imePadding()) {
        // Header
        Row(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text("AI & Emergency Aid", style = MaterialTheme.typography.headlineMedium, color = Foreground)
                Text("Offline Deterministic Triage Active", style = MaterialTheme.typography.labelSmall, color = Accent)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                // Status badge — reflects actual LLM runtime state
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = AccentDark,
                    onClick = { showDebug = !showDebug } // tap to toggle debug panel
                ) {
                    Row(modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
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
                            is LlmState.Loading -> "Loading..."
                            is LlmState.Initializing -> "Initializing..."
                            is LlmState.LoadingTokenizer -> "Loading Tokenizer..."
                            is LlmState.AllocatingMemory -> "Allocating RAM..."
                            is LlmState.WarmingUp -> "Warming Up..."
                            is LlmState.NotLoaded -> "Triage Only"
                            is LlmState.Error -> "Error"
                        }
                        Box(modifier = Modifier.size(6.dp).background(statusColor, RoundedCornerShape(3.dp)))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(statusText, style = MaterialTheme.typography.labelSmall, color = statusColor)
                    }
                }
                Spacer(modifier = Modifier.width(4.dp))
                IconButton(onClick = { onNavigateToModels() }) {
                    Icon(Icons.Outlined.Settings, contentDescription = "AI Models", tint = MutedForeground)
                }
                IconButton(onClick = { viewModel.clearChat() }) {
                    Icon(Icons.Outlined.DeleteOutline, contentDescription = "Clear chat", tint = MutedForeground)
                }
            }
        }

        // ── Action Bar: START Triage & 12 Protocols ──────────────────
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Button(
                onClick = { showTriageDialog = true },
                colors = ButtonDefaults.buttonColors(containerColor = Crisis),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.weight(1f)
            ) {
                Icon(Icons.Outlined.Emergency, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("START Triage", style = MaterialTheme.typography.labelMedium)
            }
            Button(
                onClick = { showProtocolsDialog = true },
                colors = ButtonDefaults.buttonColors(containerColor = CardElevated),
                border = BorderStroke(1.dp, Signal),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.weight(1f)
            ) {
                Icon(Icons.Outlined.MedicalServices, contentDescription = null, tint = Signal, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("12 Protocols", style = MaterialTheme.typography.labelMedium, color = Foreground)
            }
        }

        // ── Runtime Debug Panel (tap status badge to toggle) ──────────
        if (showDebug) {
            val lastInitLog by viewModel.lastInitLog.collectAsState()
            val loadedModelPath by viewModel.loadedModelPath.collectAsState()
            val healthCheckPassed by viewModel.healthCheckPassed.collectAsState()

            Surface(
                shape = RoundedCornerShape(12.dp),
                color = CardElevated,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Text("Runtime & Router Diagnostics", style = MaterialTheme.typography.labelMedium, color = MutedForeground)
                    Spacer(modifier = Modifier.height(8.dp))

                    val runtimeColor = when (runtimeStatus) {
                        RuntimeStatus.MODEL_LOADED -> Accent
                        RuntimeStatus.TOKEN_STREAM_ACTIVE -> Accent
                        RuntimeStatus.MODEL_INITIALIZING -> Warning
                        RuntimeStatus.FALLBACK_ACTIVE -> Accent
                        RuntimeStatus.INFERENCE_FAILED -> Crisis
                        RuntimeStatus.NO_MODEL -> Warning
                        RuntimeStatus.IDLE -> MutedForeground
                    }

                    @Composable
                    fun DebugRow(label: String, value: String, color: Color = Foreground) {
                        Row {
                            Text("$label ", style = MaterialTheme.typography.bodySmall, color = MutedForeground)
                            Text(value, style = MaterialTheme.typography.bodySmall, color = color)
                        }
                    }

                    DebugRow("Status:", runtimeStatus.name, runtimeColor)
                    DebugRow("Router:", lastRoute, Signal)
                    DebugRow("Emergency Triage:", "100% OPERATIONAL (Deterministic)", Accent)
                    DebugRow("LLM State:", when (llmState) {
                        is LlmState.Ready -> "READY (Qwen3-0.6B Q4_K_M)"
                        is LlmState.Initializing -> "INITIALIZING ENGINE..."
                        is LlmState.LoadingTokenizer -> "LOADING TOKENIZER..."
                        is LlmState.AllocatingMemory -> "ALLOCATING RAM..."
                        is LlmState.WarmingUp -> "WARMING UP INFERENCE..."
                        is LlmState.Loading -> "LOADING (${((llmState as LlmState.Loading).progress * 100).toInt()}%)"
                        is LlmState.Error -> "ERROR: ${(llmState as LlmState.Error).message.take(60)}..."
                        is LlmState.NotLoaded -> "NOT INSTALLED (Sideload available)"
                    }, runtimeColor)
                    DebugRow("Model Target:", "Qwen3 0.6B Q4_K_M GGUF (~484 MB)")
                    DebugRow("Active Path:", loadedModelPath?.substringAfterLast("/") ?: "None")
                    DebugRow("Health:", if (healthCheckPassed) "PASS ✓" else "—", if (healthCheckPassed) Accent else MutedForeground)
                    DebugRow("Log:", lastInitLog, MutedForeground)
                }
            }
            Spacer(modifier = Modifier.height(4.dp))
        }

        // Chat Area
        Box(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            contentAlignment = Alignment.TopCenter
        ) {
            AiCore(
                llmState = llmState,
                isGenerating = isGenerating,
                modifier = Modifier.padding(top = 48.dp)
            )

            val listState = rememberLazyListState()
            val isAtBottom by remember {
                derivedStateOf {
                    listState.firstVisibleItemIndex <= 4
                }
            }

            LaunchedEffect(messages.size) {
                if (messages.isNotEmpty() && isAtBottom) {
                    listState.animateScrollToItem(0)
                }
            }

            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                reverseLayout = true,
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                itemsIndexed(messages, key = { _, msg -> msg.id }) { index, msg ->
                    val isOwn = msg.role == "user"

                    var hasAnimated by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
                    val alphaAnim = remember { Animatable(if (hasAnimated) 1f else 0f) }
                    val offsetAnim = remember { Animatable(if (hasAnimated) 0f else 20f) }

                    LaunchedEffect(msg.id) {
                        if (!hasAnimated) {
                            launch {
                                alphaAnim.animateTo(1f, tween(300))
                            }
                            offsetAnim.animateTo(0f, tween(300, easing = FastOutSlowInEasing))
                            hasAnimated = true
                        }
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 4.dp)
                            .graphicsLayer {
                                alpha = alphaAnim.value
                                translationY = offsetAnim.value
                            },
                        horizontalArrangement = if (isOwn) Arrangement.End else Arrangement.Start,
                        verticalAlignment = Alignment.Bottom
                    ) {
                        if (isOwn) {
                            // User Message Bubble
                            Surface(
                                shape = RoundedCornerShape(20.dp, 20.dp, 4.dp, 20.dp),
                                color = Color.Transparent,
                                modifier = Modifier.widthIn(max = 280.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .background(Brush.linearGradient(listOf(AccentDark, Accent)))
                                        .padding(horizontal = 14.dp, vertical = 10.dp)
                                ) {
                                    MarkdownText(
                                        text = msg.content,
                                        color = Color.White
                                    )
                                }
                            }
                        } else {
                            // Distinct Card Rendering based on Message Role
                            when {
                                msg.role == "triage_red" -> {
                                    TriageBadgeCard(
                                        badgeText = "🚨 START TRIAGE: IMMEDIATE (RED)",
                                        badgeColor = Crisis,
                                        subBadge = "Priority 1 • Immediate Intervention",
                                        content = msg.content
                                    )
                                }
                                msg.role == "triage_yellow" -> {
                                    TriageBadgeCard(
                                        badgeText = "⚠️ START TRIAGE: DELAYED (YELLOW)",
                                        badgeColor = Warning,
                                        subBadge = "Priority 2 • Urgent Medical Care",
                                        content = msg.content
                                    )
                                }
                                msg.role == "triage_green" -> {
                                    TriageBadgeCard(
                                        badgeText = "✅ START TRIAGE: MINOR (GREEN)",
                                        badgeColor = Accent,
                                        subBadge = "Priority 3 • Walking Wounded",
                                        content = msg.content
                                    )
                                }
                                msg.role == "triage_black" -> {
                                    TriageBadgeCard(
                                        badgeText = "⬛ START TRIAGE: EXPECTANT / DECEASED (BLACK)",
                                        badgeColor = Color(0xFF6B7280),
                                        subBadge = "Priority 4 • Palliative / Deceased",
                                        content = msg.content
                                    )
                                }
                                msg.role == "protocol" -> {
                                    Surface(
                                        shape = RoundedCornerShape(16.dp),
                                        color = CardElevated,
                                        border = BorderStroke(1.5.dp, Signal),
                                        modifier = Modifier.widthIn(max = 340.dp).fillMaxWidth()
                                    ) {
                                        Column(modifier = Modifier.padding(14.dp)) {
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Surface(
                                                    shape = RoundedCornerShape(6.dp),
                                                    color = Signal.copy(alpha = 0.2f)
                                                ) {
                                                    Text(
                                                        "🔒 OFFLINE VERIFIED PROTOCOL",
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = Signal,
                                                        fontWeight = FontWeight.Bold,
                                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                                    )
                                                }
                                                Text(
                                                    "100% Deterministic",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MutedForeground
                                                )
                                            }
                                            Spacer(modifier = Modifier.height(8.dp))
                                            MarkdownText(
                                                text = msg.content,
                                                color = Foreground
                                            )
                                        }
                                    }
                                }
                                else -> {
                                    Surface(
                                        shape = RoundedCornerShape(20.dp, 20.dp, 20.dp, 4.dp),
                                        color = CardElevated,
                                        border = BorderStroke(1.dp, CardElevated.copy(alpha = 0.5f)),
                                        modifier = Modifier.widthIn(max = 300.dp)
                                    ) {
                                        Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                Text("⚡", style = MaterialTheme.typography.labelSmall)
                                                Spacer(modifier = Modifier.width(4.dp))
                                                Text(
                                                    "ECHO-NET AI (Advisory)",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MutedForeground,
                                                    fontWeight = FontWeight.Medium
                                                )
                                            }
                                            Spacer(modifier = Modifier.height(4.dp))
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

        // Quick prompts
        LazyRow(
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(quickPrompts) { prompt ->
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = if (isGenerating) Card else CardElevated,
                    onClick = {
                        if (!isGenerating) {
                            if (prompt == "START Triage") {
                                showTriageDialog = true
                            } else {
                                viewModel.sendMessage(prompt)
                            }
                        }
                    }
                ) {
                    Text(
                        text = prompt,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (isGenerating) MutedForeground else Accent,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                    )
                }
            }
        }

        // Input bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(Card)
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            TextField(
                value = inputText,
                onValueChange = { inputText = it },
                modifier = Modifier.weight(1f),
                placeholder = { Text("Ask emergency guidance...", color = MutedForeground) },
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = Background,
                    unfocusedContainerColor = Background,
                    focusedTextColor = Foreground,
                    unfocusedTextColor = Foreground,
                    focusedIndicatorColor = Color.Transparent,
                    unfocusedIndicatorColor = Color.Transparent
                ),
                shape = RoundedCornerShape(24.dp),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = {
                    if (inputText.isNotBlank() && !isGenerating) {
                        viewModel.sendMessage(inputText)
                        inputText = ""
                    }
                })
            )
            Spacer(modifier = Modifier.width(8.dp))
            IconButton(
                onClick = {
                    if (inputText.isNotBlank() && !isGenerating) {
                        viewModel.sendMessage(inputText)
                        inputText = ""
                    }
                },
                enabled = !isGenerating,
                modifier = Modifier.background(
                    if (isGenerating) MutedForeground else Accent,
                    RoundedCornerShape(24.dp)
                )
            ) {
                if (isGenerating) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        color = Background,
                        strokeWidth = 2.dp
                    )
                } else {
                    Icon(Icons.Outlined.Send, contentDescription = "Send", tint = Background)
                }
            }
        }
    }

    if (showTriageDialog) {
        TriageAssessmentDialog(
            onDismiss = { showTriageDialog = false },
            onAssess = { input ->
                viewModel.performTriage(input)
            }
        )
    }

    if (showProtocolsDialog) {
        ProtocolsListDialog(
            protocols = viewModel.protocols,
            onDismiss = { showProtocolsDialog = false },
            onSelectProtocol = { protocol ->
                selectedProtocolDetail = protocol
            }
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

/**
 * Dedicated visual card component for START Triage classifications.
 */
@Composable
private fun TriageBadgeCard(
    badgeText: String,
    badgeColor: Color,
    subBadge: String,
    content: String
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = CardElevated,
        border = BorderStroke(2.dp, badgeColor),
        modifier = Modifier.widthIn(max = 340.dp).fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = badgeColor.copy(alpha = 0.2f)
                ) {
                    Text(
                        badgeText,
                        style = MaterialTheme.typography.labelSmall,
                        color = badgeColor,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp)
                    )
                }
            }
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                subBadge,
                style = MaterialTheme.typography.labelSmall,
                color = MutedForeground
            )
            Spacer(modifier = Modifier.height(8.dp))
            MarkdownText(
                text = content,
                color = Foreground
            )
            Spacer(modifier = Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                Text(
                    "🛡️ START Triage Algorithm • Zero LLM",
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

    // Custom vitals state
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
                Text("🚨", fontSize = 20.sp)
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
                    modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilterChip(
                        selected = selectedTab == 0,
                        onClick = { selectedTab = 0 },
                        label = { Text("Pre-Configured Scenarios") },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = AccentDark,
                            selectedLabelColor = Color.White
                        )
                    )
                    FilterChip(
                        selected = selectedTab == 1,
                        onClick = { selectedTab = 1 },
                        label = { Text("Step-by-Step Vitals") },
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
                            "🔴 Casualty 1: Catastrophic Bleeding (RED)",
                            "Ambulatory casualty with spurting arterial bleed (MARCH override)",
                            TriageAssessmentInput(canWalk = true, hasSevereBleeding = true)
                        ),
                        Triple(
                            "🔴 Casualty 2: Airway Obstruction (RED)",
                            "Apneic casualty; breathing resumed after head-tilt airway opening",
                            TriageAssessmentInput(canWalk = false, isBreathing = false, breathingAfterReposition = true)
                        ),
                        Triple(
                            "🔴 Casualty 3: Tachypnea > 30 bpm (RED)",
                            "Rapid breathing (35 bpm), gasping for air, palpable radial pulse",
                            TriageAssessmentInput(canWalk = false, isBreathing = true, respiratoryRateBpm = 35)
                        ),
                        Triple(
                            "🟡 Casualty 4: Compound Fracture (YELLOW)",
                            "Non-ambulatory leg fracture, normal breathing (18 bpm) and intact mental status",
                            TriageAssessmentInput(canWalk = false, isBreathing = true, respiratoryRateBpm = 18, radialPulsePresent = true, canObeyCommands = true)
                        ),
                        Triple(
                            "🟢 Casualty 5: Walking Wounded (GREEN)",
                            "Ambulatory casualty able to follow instructions, minor scrapes",
                            TriageAssessmentInput(canWalk = true, hasSevereBleeding = false)
                        ),
                        Triple(
                            "⚫ Casualty 6: Expectant / Deceased (BLACK)",
                            "No spontaneous respiration after manual airway repositioning",
                            TriageAssessmentInput(canWalk = false, isBreathing = false, breathingAfterReposition = false)
                        )
                    )

                    scenarios.forEach { (title, subtitle, input) ->
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = CardElevated,
                            border = BorderStroke(1.dp, CardElevated),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 4.dp)
                                .clickable {
                                    onAssess(input)
                                    onDismiss()
                                }
                        ) {
                            Column(modifier = Modifier.padding(10.dp)) {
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
                            modifier = Modifier.fillMaxWidth().padding(top = 8.dp)
                        ) {
                            Text("Run START Triage Algorithm")
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Close", color = MutedForeground)
            }
        },
        containerColor = Card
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
                Text("📋", fontSize = 20.sp)
                Spacer(modifier = Modifier.width(8.dp))
                Column {
                    Text("12 Verified Offline Protocols", style = MaterialTheme.typography.titleMedium, color = Foreground, fontWeight = FontWeight.Bold)
                    Text("100% Deterministic • Zero LLM Dependency", style = MaterialTheme.typography.labelSmall, color = Signal)
                }
            }
        },
        text = {
            LazyColumn(
                modifier = Modifier.fillMaxWidth().heightIn(max = 400.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                items(protocols) { protocol ->
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = CardElevated,
                        border = BorderStroke(1.dp, CardElevated),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                onSelectProtocol(protocol)
                            }
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp).fillMaxWidth(),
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
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = badgeColor.copy(alpha = 0.2f)
                            ) {
                                Text(
                                    "P${protocol.offlinePriorityLevel}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = badgeColor,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Close", color = MutedForeground)
            }
        },
        containerColor = Card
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
                colors = ButtonDefaults.buttonColors(containerColor = Accent)
            ) {
                Text("Add to Chat Log")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Back", color = MutedForeground)
            }
        },
        containerColor = Card
    )
}
