package com.echonet.app.ui.screens.chat

import androidx.compose.foundation.background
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.echonet.app.data.model.MessageStatus
import com.echonet.app.data.model.MessageType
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
    var inputText by remember { mutableStateOf("") }

    LaunchedEffect(Unit) {
        viewModel.markAsRead()
    }

    Column(modifier = Modifier.fillMaxSize().background(Background).imePadding()) {
        // Top Bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(Card)
                .padding(horizontal = 4.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onNavigateBack) {
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back", tint = Foreground)
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = thread?.name ?: "",
                    style = MaterialTheme.typography.titleMedium,
                    color = Foreground
                )
                Text(
                    text = if (thread?.isGroup == true) "${thread?.participants?.size ?: 0} members" else "Direct Peer",
                    style = MaterialTheme.typography.bodySmall,
                    color = MutedForeground
                )
            }
        }

        // Message List
        if (thread == null) {
            Column(
                modifier = Modifier.weight(1f).fillMaxWidth().padding(16.dp),
                verticalArrangement = Arrangement.Bottom
            ) {
                // Skeleton bubbles mimicking an active chat
                Box(modifier = Modifier.width(220.dp).height(72.dp).align(Alignment.End).clip(RoundedCornerShape(20.dp, 20.dp, 4.dp, 20.dp)).shimmer())
                Spacer(modifier = Modifier.height(16.dp))
                Row(verticalAlignment = Alignment.Bottom) {
                    Box(modifier = Modifier.size(32.dp).clip(CircleShape).shimmer())
                    Spacer(modifier = Modifier.width(8.dp))
                    Box(modifier = Modifier.width(180.dp).height(56.dp).clip(RoundedCornerShape(20.dp, 20.dp, 20.dp, 4.dp)).shimmer())
                }
                Spacer(modifier = Modifier.height(16.dp))
                Row(verticalAlignment = Alignment.Bottom) {
                    Box(modifier = Modifier.size(32.dp).clip(CircleShape).shimmer())
                    Spacer(modifier = Modifier.width(8.dp))
                    Box(modifier = Modifier.width(260.dp).height(100.dp).clip(RoundedCornerShape(20.dp, 20.dp, 20.dp, 4.dp)).shimmer())
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(16.dp),
                reverseLayout = true,
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                itemsIndexed(messages) { index, msg ->
                    val isOwn = msg.fromId == viewModel.currentDeviceId || msg.fromName == "You"
                val previousMsg = messages.getOrNull(index + 1) // Chronologically older
                val nextMsg = messages.getOrNull(index - 1)     // Chronologically newer

                val isFirstInGroup = previousMsg == null || previousMsg.fromId != msg.fromId || (msg.timestamp - previousMsg.timestamp) > 5 * 60 * 1000
                val isLastInGroup = nextMsg == null || nextMsg.fromId != msg.fromId || (nextMsg.timestamp - msg.timestamp) > 5 * 60 * 1000

                val showTimestamp = isLastInGroup

                Row(
                    modifier = Modifier.fillMaxWidth().padding(bottom = if (isLastInGroup) 8.dp else 2.dp),
                    horizontalArrangement = if (isOwn) Arrangement.End else Arrangement.Start,
                    verticalAlignment = Alignment.Bottom
                ) {
                    if (!isOwn) {
                        if (isLastInGroup) {
                            androidx.compose.foundation.layout.Box(
                                modifier = Modifier
                                    .size(32.dp)
                                    .background(CardElevated, CircleShape),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    msg.fromName.take(1).uppercase(),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = Foreground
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
                                "${msg.fromName} · ${msg.hops} hops",
                                style = MaterialTheme.typography.labelSmall,
                                color = MutedForeground,
                                modifier = Modifier.padding(bottom = 4.dp, start = 4.dp)
                            )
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
                            Modifier.background(CardElevated, shape)
                        }

                        androidx.compose.foundation.layout.Box(
                            modifier = Modifier
                                .widthIn(max = 280.dp)
                                .then(bubbleModifier)
                        ) {
                            Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                                if (msg.type == MessageType.LOCATION) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon(Icons.Outlined.Place, null, tint = if (isOwn) Background else Accent, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text("Location shared", color = if (isOwn) Background else Accent, style = MaterialTheme.typography.labelMedium)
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
                                        horizontalArrangement = Arrangement.End, 
                                        modifier = Modifier.wrapContentWidth()
                                    ) {
                                        Text(
                                            text = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(msg.timestamp)),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (isOwn) Color.White.copy(alpha = 0.7f) else MutedForeground
                                        )
                                        if (msg.encrypted) {
                                            Spacer(modifier = Modifier.width(4.dp))
                                            Icon(Icons.Outlined.Lock, null, tint = if (isOwn) Color.White.copy(alpha = 0.7f) else MutedForeground, modifier = Modifier.size(10.dp))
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
                                                statusIcon, 
                                                null, 
                                                tint = if (msg.status == MessageStatus.DELIVERED) Color.White else Color.White.copy(alpha = 0.7f), 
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
        } // closes LazyColumn
        } // closes else block

        // Input Bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(Card)
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            val isFetchingLocation by viewModel.isFetchingLocation.collectAsState()
            IconButton(
                onClick = { viewModel.sendLocation() },
                enabled = !isFetchingLocation
            ) {
                if (isFetchingLocation) {
                    CircularProgressIndicator(modifier = Modifier.size(24.dp), color = Accent, strokeWidth = 2.dp)
                } else {
                    Icon(Icons.Outlined.Place, contentDescription = "Location", tint = Accent)
                }
            }
            TextField(
                value = inputText,
                onValueChange = { inputText = it },
                modifier = Modifier.weight(1f),
                placeholder = { Text("Message...", color = MutedForeground) },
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
                    if (inputText.isNotBlank()) {
                        viewModel.sendMessage(inputText)
                        inputText = ""
                    }
                })
            )
            Spacer(modifier = Modifier.width(8.dp))
            IconButton(
                onClick = {
                    if (inputText.isNotBlank()) {
                        viewModel.sendMessage(inputText)
                        inputText = ""
                    }
                },
                modifier = Modifier.background(Signal, RoundedCornerShape(24.dp))
            ) {
                Icon(Icons.Outlined.Send, contentDescription = "Send", tint = Background)
            }
        }
    }
}
