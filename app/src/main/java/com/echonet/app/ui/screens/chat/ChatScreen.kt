package com.echonet.app.ui.screens.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.echonet.app.data.local.mesh.PacketForwardingEngine
import com.echonet.app.data.model.MessageStatus
import com.echonet.app.data.model.MessageType
import com.echonet.app.ui.components.Badge
import com.echonet.app.ui.components.EmptyState
import com.echonet.app.ui.components.GlassyBackdrop
import com.echonet.app.ui.theme.*
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun ChatScreen(
    onNavigateBack: () -> Unit,
    viewModel: ChatViewModel = hiltViewModel()
) {
    val messages by viewModel.messages.collectAsState(initial = emptyList())
    val thread by viewModel.thread.collectAsState()
    val isCrisisMode by viewModel.isCrisisMode.collectAsState()
    val isRescueTeam by viewModel.isRescueTeam.collectAsState()
    val isFetchingLocation by viewModel.isFetchingLocation.collectAsState()
    var inputText by remember { mutableStateOf("") }

    val isRescueThread = viewModel.threadId == PacketForwardingEngine.THREAD_RESCUE_DISPATCH ||
        viewModel.threadId.startsWith(PacketForwardingEngine.RESCUE_CITIZEN_THREAD_PREFIX)

    LaunchedEffect(Unit) {
        viewModel.markAsRead()
    }

    GlassyBackdrop(
        isCrisis = isCrisisMode,
        isRescueVerified = isRescueTeam || isRescueThread
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .imePadding()
        ) {
            // Frosted Top Bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp)
                    .glassmorphism(shape = RoundedCornerShape(20.dp))
                    .padding(horizontal = 6.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = onNavigateBack,
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back", tint = Foreground)
                }
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = thread?.name ?: when {
                                viewModel.threadId == "broadcast" -> "Broadcast Mesh"
                                viewModel.threadId == PacketForwardingEngine.THREAD_RESCUE_DISPATCH -> "Rescue Team Dispatch"
                                else -> "Peer ${viewModel.threadId.take(8).uppercase()}"
                            },
                            style = MaterialTheme.typography.titleMedium,
                            color = Foreground
                        )
                        if (isRescueThread) {
                            Badge(text = "RESCUE", color = RescueCyan)
                        }
                    }
                    Text(
                        text = when {
                            isRescueThread -> "Priority multi-hop Rescue channel"
                            thread?.isGroup == true -> "${thread?.participants?.size ?: 0} mesh members"
                            else -> "ECHO-NET Direct DTN Peer"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MutedForeground
                    )
                }
            }

            // Message List
            if (messages.isEmpty()) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    EmptyState(
                        icon = if (isRescueThread) Icons.Outlined.LocalPolice else Icons.Outlined.ChatBubbleOutline,
                        message = if (isRescueThread) {
                            "Send your status or location to the Rescue Team. Packets store and relay automatically across available mesh nodes."
                        } else {
                            "No messages in this thread yet. Messages queue locally and forward immediately when linked."
                        }
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentPadding = PaddingValues(16.dp),
                    reverseLayout = true,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    itemsIndexed(messages, key = { _, m -> m.id }) { index, msg ->
                        val isOwn = msg.fromId == viewModel.currentDeviceId || msg.fromName == "You"
                        val previousMsg = messages.getOrNull(index + 1)
                        val nextMsg = messages.getOrNull(index - 1)

                        val isFirstInGroup = previousMsg == null ||
                            previousMsg.fromId != msg.fromId ||
                            (msg.timestamp - previousMsg.timestamp) > 5 * 60 * 1000
                        val isLastInGroup = nextMsg == null ||
                            nextMsg.fromId != msg.fromId ||
                            (nextMsg.timestamp - msg.timestamp) > 5 * 60 * 1000
                        val showTimestamp = isLastInGroup

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = if (isLastInGroup) 6.dp else 1.dp),
                            horizontalArrangement = if (isOwn) Arrangement.End else Arrangement.Start,
                            verticalAlignment = Alignment.Bottom
                        ) {
                            if (!isOwn) {
                                if (isLastInGroup) {
                                    Box(
                                        modifier = Modifier
                                            .size(32.dp)
                                            .background(CardGlassStrong, CircleShape)
                                            .border(1.dp, GlassRimTop, CircleShape),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = msg.fromName.take(1).uppercase(),
                                            style = MaterialTheme.typography.labelMedium,
                                            color = if (isRescueThread) RescueCyan else Accent
                                        )
                                    }
                                } else {
                                    Spacer(modifier = Modifier.width(32.dp))
                                }
                                Spacer(modifier = Modifier.width(8.dp))
                            }

                            Column(horizontalAlignment = if (isOwn) Alignment.End else Alignment.Start) {
                                if (!isOwn && isFirstInGroup) {
                                    Text(
                                        text = "${msg.fromName} · ${msg.hops} hops",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MutedForeground,
                                        modifier = Modifier.padding(bottom = 4.dp, start = 4.dp)
                                    )
                                }

                                val shape = RoundedCornerShape(
                                    topStart = if (!isOwn && !isFirstInGroup) 6.dp else 20.dp,
                                    topEnd = if (isOwn && !isFirstInGroup) 6.dp else 20.dp,
                                    bottomStart = if (!isOwn && !isLastInGroup) 6.dp else 20.dp,
                                    bottomEnd = if (isOwn && !isLastInGroup) 6.dp else 20.dp
                                )

                                val bubbleModifier = if (isOwn) {
                                    val ownGradient = if (isRescueThread) {
                                        listOf(RescueCyanDark.copy(alpha = 0.90f), Signal.copy(alpha = 0.85f))
                                    } else {
                                        listOf(AccentDark.copy(alpha = 0.92f), Accent.copy(alpha = 0.82f))
                                    }
                                    Modifier
                                        .background(Brush.linearGradient(colors = ownGradient), shape = shape)
                                        .border(1.dp, Color.White.copy(alpha = 0.22f), shape)
                                } else {
                                    Modifier.glassmorphism(shape = shape, backgroundColor = CardGlassStrong)
                                }

                                Box(
                                    modifier = Modifier
                                        .widthIn(max = 280.dp)
                                        .then(bubbleModifier)
                                ) {
                                    Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                                        if (msg.type == MessageType.LOCATION) {
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                Icon(
                                                    Icons.Outlined.Place,
                                                    contentDescription = null,
                                                    tint = if (isOwn) Color.White else Accent,
                                                    modifier = Modifier.size(16.dp)
                                                )
                                                Spacer(modifier = Modifier.width(4.dp))
                                                Text(
                                                    "GPS Coordinates",
                                                    color = if (isOwn) Color.White else Accent,
                                                    style = MaterialTheme.typography.labelMedium
                                                )
                                            }
                                            Spacer(modifier = Modifier.height(4.dp))
                                        }

                                        Text(
                                            text = msg.content,
                                            color = if (isOwn) Color.White else Foreground,
                                            style = MaterialTheme.typography.bodyMedium
                                        )

                                        if (showTimestamp) {
                                            Spacer(modifier = Modifier.height(4.dp))
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.End
                                            ) {
                                                Text(
                                                    text = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(msg.timestamp)),
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = if (isOwn) Color.White.copy(alpha = 0.78f) else MutedForeground
                                                )
                                                if (msg.encrypted) {
                                                    Spacer(modifier = Modifier.width(4.dp))
                                                    Icon(
                                                        Icons.Outlined.Lock,
                                                        contentDescription = null,
                                                        tint = if (isOwn) Color.White.copy(alpha = 0.78f) else MutedForeground,
                                                        modifier = Modifier.size(10.dp)
                                                    )
                                                }
                                                if (isOwn) {
                                                    Spacer(modifier = Modifier.width(4.dp))
                                                    val statusIcon = when (msg.status) {
                                                        MessageStatus.SENT -> Icons.Outlined.Send
                                                        MessageStatus.QUEUED -> Icons.Outlined.Schedule
                                                        MessageStatus.RELAYED -> Icons.Outlined.Sensors
                                                        MessageStatus.DELIVERED -> Icons.Outlined.CheckCircle
                                                        MessageStatus.EXPIRED -> Icons.Outlined.TimerOff
                                                        MessageStatus.CANCELLED -> Icons.Outlined.Cancel
                                                        MessageStatus.FAILED -> Icons.Outlined.ErrorOutline
                                                    }
                                                    Icon(
                                                        imageVector = statusIcon,
                                                        contentDescription = msg.status.name,
                                                        tint = if (msg.status == MessageStatus.DELIVERED) Color.White else Color.White.copy(alpha = 0.75f),
                                                        modifier = Modifier.size(12.dp)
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

            // Frosted Glass Input Bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp)
                    .glassmorphism(shape = RoundedCornerShape(28.dp), backgroundColor = CardGlassStrong)
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = { viewModel.sendLocation() },
                    enabled = !isFetchingLocation,
                    modifier = Modifier.size(48.dp)
                ) {
                    if (isFetchingLocation) {
                        CircularProgressIndicator(modifier = Modifier.size(22.dp), color = Accent, strokeWidth = 2.dp)
                    } else {
                        Icon(Icons.Outlined.Place, contentDescription = "Share GPS Location", tint = Accent)
                    }
                }
                TextField(
                    value = inputText,
                    onValueChange = { inputText = it },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("chat_message_input"),
                    placeholder = { Text("Message via ECHO-NET...", color = MutedForeground) },
                    colors = TextFieldDefaults.colors(
                        focusedContainerColor = Color.Transparent,
                        unfocusedContainerColor = Color.Transparent,
                        focusedTextColor = Foreground,
                        unfocusedTextColor = Foreground,
                        focusedIndicatorColor = Color.Transparent,
                        unfocusedIndicatorColor = Color.Transparent
                    ),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(onSend = {
                        if (inputText.isNotBlank()) {
                            viewModel.sendMessage(inputText)
                            inputText = ""
                        }
                    })
                )
                Spacer(modifier = Modifier.width(6.dp))
                FilledIconButton(
                    onClick = {
                        if (inputText.isNotBlank()) {
                            viewModel.sendMessage(inputText)
                            inputText = ""
                        }
                    },
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("chat_send_button"),
                    colors = IconButtonDefaults.filledIconButtonColors(
                        containerColor = if (isRescueThread) RescueCyan else Accent,
                        contentColor = Background
                    )
                ) {
                    Icon(Icons.Outlined.Send, contentDescription = "Send")
                }
            }
        }
    }
}
