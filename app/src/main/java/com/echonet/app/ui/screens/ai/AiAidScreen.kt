package com.echonet.app.ui.screens.ai

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.echonet.app.data.local.ai.AiMode
import com.echonet.app.data.local.ai.DownloadState
import com.echonet.app.data.local.ai.LlmState
import com.echonet.app.data.local.ai.StepCardState
import com.echonet.app.ui.components.Badge
import com.echonet.app.ui.components.EchoNetCard
import com.echonet.app.ui.components.GlassyBackdrop
import com.echonet.app.ui.components.GlassyPill
import com.echonet.app.ui.components.MarkdownText
import com.echonet.app.ui.theme.*
import kotlinx.coroutines.launch

private data class QuickEmergencyChip(
    val tagKey: String,
    val label: String,
    val query: String,
    val accent: Color
)

@Composable
fun AiAidScreen(
    isRescueTeam: Boolean = false,
    onNavigateToModels: () -> Unit = {},
    onEscalateToSos: () -> Unit = {},
    viewModel: AiAidViewModel = hiltViewModel()
) {
    val messages by viewModel.messages.collectAsState()
    val llmState by viewModel.llmState.collectAsState()
    val downloadState by viewModel.downloadState.collectAsState()
    val aiMode by viewModel.aiMode.collectAsState()
    val isGenerating by viewModel.isGenerating.collectAsState()
    val runtimeStatus by viewModel.runtimeStatus.collectAsState()
    val lastRoute by viewModel.lastRoute.collectAsState()

    var inputText by remember { mutableStateOf("") }
    var showDebug by remember { mutableStateOf(false) }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        viewModel.refreshModel()
    }

    val quickChips = remember {
        listOf(
            QuickEmergencyChip(
                tagKey = "bleeding",
                label = "Cut & blood flowing",
                query = "Cut and blood is flowing",
                accent = Crisis
            ),
            QuickEmergencyChip(
                tagKey = "breathing",
                label = "Not breathing / CPR",
                query = "Person not breathing — start CPR",
                accent = Crisis
            ),
            QuickEmergencyChip(
                tagKey = "burns",
                label = "Severe burn",
                query = "Severe burn",
                accent = Warning
            ),
            QuickEmergencyChip(
                tagKey = "choking",
                label = "Choking",
                query = "Someone is choking",
                accent = Warning
            ),
            QuickEmergencyChip(
                tagKey = "fracture",
                label = "Broken bone",
                query = "Possible broken bone",
                accent = Signal
            ),
            QuickEmergencyChip(
                tagKey = "water",
                label = "Purify water",
                query = "How to purify water",
                accent = Accent
            )
        )
    }

    val density = LocalDensity.current
    val imeVisible = WindowInsets.ime.getBottom(density) > 0
    val bottomDockClearance by animateDpAsState(
        targetValue = if (imeVisible) 8.dp else 94.dp,
        animationSpec = tween(220),
        label = "ai_bottom_clearance"
    )

    GlassyBackdrop(
        isCrisis = aiMode == AiMode.DISASTER,
        isRescueVerified = isRescueTeam
    ) {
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
                            "Offline Guidance • Crisis Disaster Mode"
                        } else {
                            "Offline Emergency Guidance"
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
                        is LlmState.NotLoaded -> "Offline Guide"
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
                        DebugRow("Offline Step Cards:", "100% OPERATIONAL (Deterministic)", Accent)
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
                                is LlmState.NotLoaded -> "NOT DOWNLOADED (Tap Download or Settings)"
                            },
                            runtimeColor
                        )
                        DebugRow("Active File:", loadedModelPath?.substringAfterLast("/") ?: "None", Foreground)
                        DebugRow("Warmup Check:", if (healthCheckPassed) "PASS" else "—", if (healthCheckPassed) Accent else MutedForeground)
                        DebugRow("Log:", lastInitLog, MutedForeground)

                        if (llmState !is LlmState.Ready) {
                            Spacer(modifier = Modifier.height(6.dp))
                            OutlinedButton(
                                onClick = { viewModel.startHuggingFaceDownload() },
                                border = BorderStroke(1.dp, Accent),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                            ) {
                                Icon(Icons.Outlined.CloudDownload, contentDescription = null, tint = Accent, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Download Qwen3-0.6B (Hugging Face)", color = Accent)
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
                                    text = if (llmState is LlmState.Ready) "QWEN3-0.6B + STEP GUIDE READY" else "OFFLINE STEP GUIDE READY",
                                    color = if (llmState is LlmState.Ready) Accent else Signal
                                )
                                Text(
                                    text = "Tap a common emergency below for step-by-step guidance, or describe what happened.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MutedForeground,
                                    textAlign = TextAlign.Center
                                )
                                if (llmState !is LlmState.Ready) {
                                    when (val dl = downloadState) {
                                        is DownloadState.Queued,
                                        is DownloadState.Downloading,
                                        is DownloadState.Verifying,
                                        is DownloadState.Activating -> {
                                            val label = when (dl) {
                                                is DownloadState.Queued -> "Connecting to Hugging Face..."
                                                is DownloadState.Downloading -> "Downloading Qwen3-0.6B (${(dl.progress * 100).toInt()}%)..."
                                                is DownloadState.Verifying -> "Verifying GGUF checksum..."
                                                is DownloadState.Activating -> "Activating local model..."
                                                else -> "Preparing model..."
                                            }
                                            Text(
                                                text = label,
                                                style = MaterialTheme.typography.labelMedium,
                                                color = Signal,
                                                textAlign = TextAlign.Center
                                            )
                                            if (dl is DownloadState.Downloading) {
                                                LinearProgressIndicator(
                                                    progress = { dl.progress },
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .height(6.dp)
                                                        .clip(RoundedCornerShape(3.dp)),
                                                    color = Accent,
                                                    trackColor = CardElevated
                                                )
                                            } else {
                                                LinearProgressIndicator(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .height(6.dp)
                                                        .clip(RoundedCornerShape(3.dp)),
                                                    color = Signal,
                                                    trackColor = CardElevated
                                                )
                                            }
                                            if (dl is DownloadState.Queued || dl is DownloadState.Downloading) {
                                                TextButton(
                                                    onClick = { viewModel.cancelHuggingFaceDownload() },
                                                    modifier = Modifier.heightIn(min = 48.dp)
                                                ) {
                                                    Text("Cancel Download", color = Crisis)
                                                }
                                            }
                                        }
                                        else -> {
                                            Button(
                                                onClick = { viewModel.startHuggingFaceDownload() },
                                                colors = ButtonDefaults.buttonColors(
                                                    containerColor = Accent,
                                                    contentColor = Background
                                                ),
                                                shape = RoundedCornerShape(12.dp),
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .heightIn(min = 48.dp)
                                                    .testTag("ai_aid_download_hf_button")
                                            ) {
                                                Icon(Icons.Outlined.CloudDownload, contentDescription = null, modifier = Modifier.size(16.dp))
                                                Spacer(modifier = Modifier.width(6.dp))
                                                Text("Download Qwen3-0.6B (~484 MB)", fontWeight = FontWeight.Bold)
                                            }
                                            OutlinedButton(
                                                onClick = onNavigateToModels,
                                                border = BorderStroke(1.dp, Border.copy(alpha = 0.65f)),
                                                shape = RoundedCornerShape(12.dp),
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .heightIn(min = 48.dp)
                                                    .testTag("ai_aid_open_models_button")
                                            ) {
                                                Icon(Icons.Outlined.Settings, contentDescription = null, tint = Foreground, modifier = Modifier.size(16.dp))
                                                Spacer(modifier = Modifier.width(6.dp))
                                                Text("Model Settings / Local .gguf", color = Foreground)
                                            }
                                        }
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
                                    val card = msg.stepCard
                                    when {
                                        card != null -> {
                                            StepGuidanceCard(
                                                messageId = msg.id,
                                                card = card,
                                                isRescueTeam = isRescueTeam,
                                                onPreviousStep = { viewModel.previousCardStep(msg.id) },
                                                onNextStep = { viewModel.nextCardStep(msg.id) },
                                                onRestart = { viewModel.restartCardSteps(msg.id) },
                                                onEscalateToSos = onEscalateToSos
                                            )
                                        }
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

            // Everyday Pre-Loaded Emergency Prompts Strip
            LazyRow(
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(quickChips, key = { it.tagKey }) { chip ->
                    Box(
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .glassmorphism(
                                shape = RoundedCornerShape(18.dp),
                                backgroundColor = if (isGenerating) CardGlass else CardElevated.copy(alpha = 0.78f),
                                borderColor = if (isGenerating) GlassRimBottom else chip.accent.copy(alpha = 0.52f)
                            )
                            .clickable(enabled = !isGenerating) {
                                viewModel.sendMessage(chip.query)
                            }
                            .testTag("quick_emergency_chip_${chip.tagKey}")
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = chip.label,
                            style = MaterialTheme.typography.labelMedium,
                            color = if (isGenerating) MutedForeground else chip.accent,
                            fontWeight = FontWeight.SemiBold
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
                    placeholder = { Text("Describe the emergency...", color = MutedForeground) },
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
}

@Composable
private fun StepGuidanceCard(
    messageId: String,
    card: StepCardState,
    isRescueTeam: Boolean,
    onPreviousStep: () -> Unit,
    onNextStep: () -> Unit,
    onRestart: () -> Unit,
    onEscalateToSos: () -> Unit
) {
    val accentColor = when (card.urgencyLevel) {
        1 -> Crisis
        2 -> Warning
        else -> Signal
    }
    val stepCount = card.steps.size.coerceAtLeast(1)
    val safeIndex = card.currentStepIndex.coerceIn(0, stepCount - 1)
    val progressFraction = if (card.isCompleted) {
        1f
    } else {
        (safeIndex + 1).toFloat() / stepCount.toFloat()
    }
    val stepPillText = if (card.isCompleted) {
        "COMPLETED"
    } else {
        "Step ${safeIndex + 1} of $stepCount"
    }

    EchoNetCard(
        accentTint = if (card.isCompleted) Accent else accentColor,
        contentPadding = PaddingValues(16.dp),
        modifier = Modifier
            .fillMaxWidth()
            .widthIn(max = 380.dp)
            .testTag("step_guidance_card_${card.protocolId}")
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Badge(text = card.severityLabel, color = if (card.isCompleted) Accent else accentColor)
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(CardElevated.copy(alpha = 0.85f))
                        .border(1.dp, Border.copy(alpha = 0.65f), RoundedCornerShape(10.dp))
                        .padding(horizontal = 10.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = stepPillText,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (card.isCompleted) Accent else Foreground,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            Text(
                text = card.title,
                style = MaterialTheme.typography.titleMedium,
                color = Foreground,
                fontWeight = FontWeight.Bold
            )

            LinearProgressIndicator(
                progress = { progressFraction },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(RoundedCornerShape(3.dp)),
                color = if (card.isCompleted) Accent else accentColor,
                trackColor = CardElevated.copy(alpha = 0.65f)
            )

            AnimatedContent(
                targetState = card.isCompleted to safeIndex,
                transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(140)) },
                label = "step_card_body"
            ) { (completed, index) ->
                if (completed) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(Accent.copy(alpha = 0.10f))
                            .border(1.dp, Accent.copy(alpha = 0.35f), RoundedCornerShape(14.dp))
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Outlined.CheckCircle,
                                contentDescription = "Completed",
                                tint = Accent,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "All $stepCount Steps Completed",
                                style = MaterialTheme.typography.titleSmall,
                                color = Accent,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        Text(
                            text = card.exitCondition,
                            style = MaterialTheme.typography.bodyMedium,
                            color = Foreground
                        )
                    }
                } else {
                    val activeStep = card.steps[index]
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(CardElevated.copy(alpha = 0.55f))
                            .border(1.dp, Border.copy(alpha = 0.45f), RoundedCornerShape(14.dp))
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = activeStep.headline,
                            style = MaterialTheme.typography.titleSmall,
                            color = Foreground,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = activeStep.instruction,
                            style = MaterialTheme.typography.bodyMedium,
                            color = Foreground.copy(alpha = 0.94f)
                        )
                        activeStep.warning?.takeIf { it.isNotBlank() }?.let { warnText ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(Crisis.copy(alpha = 0.14f))
                                    .border(1.dp, Crisis.copy(alpha = 0.45f), RoundedCornerShape(10.dp))
                                    .padding(10.dp),
                                verticalAlignment = Alignment.Top
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.WarningAmber,
                                    contentDescription = "Safety warning",
                                    tint = Crisis,
                                    modifier = Modifier
                                        .size(18.dp)
                                        .padding(top = 1.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = warnText,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Foreground
                                )
                            }
                        }
                    }
                }
            }

            // Primary Step Progression Controls (Previous + Next Step / Finish / Restart)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val canGoBack = card.isCompleted || safeIndex > 0
                OutlinedButton(
                    onClick = onPreviousStep,
                    enabled = canGoBack,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(
                        1.dp,
                        if (canGoBack) Border.copy(alpha = 0.8f) else Border.copy(alpha = 0.3f)
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("step_previous_button_$messageId")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Previous", maxLines = 1)
                }

                if (card.isCompleted) {
                    Button(
                        onClick = onRestart,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Accent,
                            contentColor = Background
                        ),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .weight(1.35f)
                            .heightIn(min = 48.dp)
                            .testTag("step_restart_button_$messageId")
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Replay,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Restart Steps", fontWeight = FontWeight.Bold, maxLines = 1)
                    }
                } else {
                    val isFinalStep = safeIndex == stepCount - 1
                    Button(
                        onClick = onNextStep,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Accent,
                            contentColor = Background
                        ),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .weight(1.35f)
                            .heightIn(min = 48.dp)
                            .testTag("step_next_button_$messageId")
                    ) {
                        Text(
                            text = if (isFinalStep) "Finish" else "Next Step",
                            fontWeight = FontWeight.Bold,
                            maxLines = 1
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Icon(
                            imageVector = if (isFinalStep) Icons.Outlined.Check else Icons.AutoMirrored.Outlined.ArrowForward,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }

            // Escalate to SOS / Rescue Dispatch Action
            OutlinedButton(
                onClick = onEscalateToSos,
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(
                    1.dp,
                    (if (isRescueTeam) RescueCyan else Crisis).copy(alpha = 0.72f)
                ),
                colors = ButtonDefaults.outlinedButtonColors(
                    containerColor = (if (isRescueTeam) RescueCyan else Crisis).copy(alpha = 0.14f),
                    contentColor = if (isRescueTeam) RescueCyan else Crisis
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("step_escalate_sos_button_$messageId")
            ) {
                Icon(
                    imageVector = if (isRescueTeam) Icons.Outlined.LocalPolice else Icons.Outlined.Warning,
                    contentDescription = null,
                    tint = if (isRescueTeam) RescueCyan else Crisis,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = if (isRescueTeam) "Open Rescue Dispatch" else "Escalate to SOS",
                    color = if (isRescueTeam) RescueCyan else Crisis,
                    fontWeight = FontWeight.Bold
                )
            }

            Text(
                text = "${card.escalationCondition} • ${card.reviewedVersion}",
                style = MaterialTheme.typography.labelSmall,
                color = MutedForeground
            )
        }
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
