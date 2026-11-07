package com.echonet.app.ui.screens.ai

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.*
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.echonet.app.data.local.ai.LlmState
import com.echonet.app.ui.theme.*
import kotlinx.coroutines.launch
import androidx.compose.animation.core.*
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.clickable
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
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
        "CPR on adult?", "Stop bleeding?", "Treat a burn?", "Signs of shock?",
        "Choking adult?", "Broken bone?", "Heat stroke?", "Hypothermia?",
        "Earthquake safety", "Flood survival", "Purify water?", "Build shelter?",
        "Managing panic", "How does ECHO-NET work?", "Help"
    )

    Column(modifier = Modifier.fillMaxSize().background(Background).imePadding()) {
        // Header
        Row(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("AI Aid", style = MaterialTheme.typography.headlineLarge, color = Foreground)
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
                            is LlmState.NotLoaded -> "No Model"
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
                    Text("Runtime Diagnostics", style = MaterialTheme.typography.labelMedium, color = MutedForeground)
                    Spacer(modifier = Modifier.height(8.dp))

                    val runtimeColor = when (runtimeStatus) {
                        RuntimeStatus.MODEL_LOADED -> Accent
                        RuntimeStatus.TOKEN_STREAM_ACTIVE -> Accent
                        RuntimeStatus.MODEL_INITIALIZING -> Warning
                        RuntimeStatus.FALLBACK_ACTIVE -> Warning
                        RuntimeStatus.INFERENCE_FAILED -> Crisis
                        RuntimeStatus.NO_MODEL -> MutedForeground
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
                    DebugRow("LLM:", when (llmState) {
                        is LlmState.Ready -> "READY ✓"
                        is LlmState.Initializing -> "INITIALIZING ENGINE..."
                        is LlmState.LoadingTokenizer -> "LOADING TOKENIZER..."
                        is LlmState.AllocatingMemory -> "ALLOCATING RAM..."
                        is LlmState.WarmingUp -> "WARMING UP INFERENCE..."
                        is LlmState.Loading -> "LOADING (${((llmState as LlmState.Loading).progress * 100).toInt()}%)"
                        is LlmState.Error -> "ERROR: ${(llmState as LlmState.Error).message.take(80)}..."
                        is LlmState.NotLoaded -> "NOT LOADED"
                    }, runtimeColor)
                    DebugRow("Repo Model:", installedModel?.manifest?.displayName ?: "None")
                    DebugRow("Loaded Path:", loadedModelPath?.substringAfterLast("/") ?: "—")
                    DebugRow("Health:", if (healthCheckPassed) "PASS ✓" else "—", if (healthCheckPassed) Accent else MutedForeground)
                    DebugRow("Route:", lastRoute, Signal)
                    DebugRow("Init:", lastInitLog, MutedForeground)
                }
            }
            Spacer(modifier = Modifier.height(4.dp))
        }

        // Chat Area with Cinematic AI Core Watermark
        androidx.compose.foundation.layout.Box(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            contentAlignment = Alignment.TopCenter
        ) {
            // AI Core visualizer sits gracefully behind the chat
            AiCore(
                llmState = llmState,
                isGenerating = isGenerating,
                modifier = Modifier.padding(top = 48.dp)
            )

            val listState = rememberLazyListState()
            val isAtBottom by remember {
                derivedStateOf {
                    // Increased threshold to 4 to allow auto-scrolling when shortcuts insert multiple items
                    listState.firstVisibleItemIndex <= 4
                }
            }

            // Intelligent auto-scroll: only scrolls to new messages if user is already near the bottom
            LaunchedEffect(messages.size) {
                if (messages.isNotEmpty() && isAtBottom) {
                    listState.animateScrollToItem(0)
                }
            }

            // Chat messages scroll over the core
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                reverseLayout = true,
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                itemsIndexed(messages, key = { _, msg -> msg.id }) { index, msg ->
                    val isOwn = msg.role == "user"
                    val previousMsg = messages.getOrNull(index + 1)
                    val nextMsg = messages.getOrNull(index - 1)

                    val isFirstInGroup = previousMsg?.role != msg.role
                    val isLastInGroup = nextMsg?.role != msg.role

                    // Lightweight entrance animation (alpha + translation) that only runs once per message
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
                            .padding(bottom = if (isLastInGroup) 8.dp else 2.dp)
                            .graphicsLayer {
                                alpha = alphaAnim.value
                                translationY = offsetAnim.value
                            },
                        horizontalArrangement = if (isOwn) Arrangement.End else Arrangement.Start,
                        verticalAlignment = Alignment.Bottom
                    ) {
                        if (!isOwn) {
                            if (isLastInGroup) {
                                Text("⚡", modifier = Modifier.padding(bottom = 8.dp))
                            } else {
                                Spacer(modifier = Modifier.width(20.dp))
                            }
                            Spacer(modifier = Modifier.width(8.dp))
                        }

                        val shape = RoundedCornerShape(
                            topStart = if (!isOwn && !isFirstInGroup) 4.dp else 20.dp,
                            topEnd = if (isOwn && !isFirstInGroup) 4.dp else 20.dp,
                            bottomStart = if (!isOwn && !isLastInGroup) 4.dp else 20.dp,
                            bottomEnd = if (isOwn && !isLastInGroup) 4.dp else 20.dp
                        )

                        val bubbleModifier = if (isOwn) {
                            Modifier.background(
                                brush = androidx.compose.ui.graphics.Brush.linearGradient(
                                    colors = listOf(AccentDark, Accent)
                                ),
                                shape = shape
                            )
                        } else {
                            Modifier.background(CardElevated.copy(alpha = 0.9f), shape)
                        }

                        androidx.compose.foundation.layout.Box(
                            modifier = Modifier
                                .widthIn(max = 280.dp)
                                .then(bubbleModifier)
                        ) {
                            com.echonet.app.ui.components.MarkdownText(
                                text = msg.content + if (!isOwn && msg.isStreaming) " ▌" else "",
                                color = if (isOwn) Color.White else Foreground,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                            )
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
                androidx.compose.foundation.layout.Box(
                    modifier = Modifier
                        .background(if (isGenerating) Card else CardElevated, RoundedCornerShape(16.dp))
                        .pressFeedback {
                            if (!isGenerating) {
                                viewModel.sendMessage(prompt)
                            }
                        }
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                ) {
                    Text(
                        text = prompt,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (isGenerating) MutedForeground else Accent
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
                placeholder = { Text("Ask me anything...", color = MutedForeground) },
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
