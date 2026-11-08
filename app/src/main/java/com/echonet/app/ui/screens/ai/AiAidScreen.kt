package com.echonet.app.ui.screens.ai

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Send
import androidx.compose.material.icons.outlined.Settings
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
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.echonet.app.data.local.ai.LlmState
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
                                // START Triage: RED (Immediate)
                                msg.role == "triage_red" -> {
                                    TriageBadgeCard(
                                        badgeText = "🚨 START TRIAGE: IMMEDIATE (RED)",
                                        badgeColor = Crisis,
                                        subBadge = "Priority 1 • Immediate Intervention",
                                        content = msg.content
                                    )
                                }
                                // START Triage: YELLOW (Delayed)
                                msg.role == "triage_yellow" -> {
                                    TriageBadgeCard(
                                        badgeText = "⚠️ START TRIAGE: DELAYED (YELLOW)",
                                        badgeColor = Warning,
                                        subBadge = "Priority 2 • Urgent Medical Care",
                                        content = msg.content
                                    )
                                }
                                // START Triage: GREEN (Minor)
                                msg.role == "triage_green" -> {
                                    TriageBadgeCard(
                                        badgeText = "✅ START TRIAGE: MINOR (GREEN)",
                                        badgeColor = Accent,
                                        subBadge = "Priority 3 • Walking Wounded",
                                        content = msg.content
                                    )
                                }
                                // START Triage: BLACK (Expectant)
                                msg.role == "triage_black" -> {
                                    TriageBadgeCard(
                                        badgeText = "⬛ START TRIAGE: EXPECTANT / DECEASED (BLACK)",
                                        badgeColor = Color(0xFF6B7280),
                                        subBadge = "Priority 4 • Palliative / Deceased",
                                        content = msg.content
                                    )
                                }
                                // Verified Offline Protocol Card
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
                                // Conversational Advisory AI Bubble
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
                            viewModel.sendMessage(prompt)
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
