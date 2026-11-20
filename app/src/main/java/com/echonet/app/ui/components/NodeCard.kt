package com.echonet.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.LocalPolice
import androidx.compose.material.icons.outlined.Sensors
import androidx.compose.material.icons.outlined.Smartphone
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.echonet.app.data.model.MeshNode
import com.echonet.app.data.model.NodeRole
import com.echonet.app.data.model.NodeState
import com.echonet.app.ui.theme.Accent
import com.echonet.app.ui.theme.Crisis
import com.echonet.app.ui.theme.Foreground
import com.echonet.app.ui.theme.MutedForeground
import com.echonet.app.ui.theme.NodeRelay
import com.echonet.app.ui.theme.RescueCyan
import com.echonet.app.ui.theme.Signal
import com.echonet.app.ui.theme.Warning

@Composable
fun NodeCard(
    node: MeshNode,
    compact: Boolean = false,
    isRescueTeam: Boolean = false,
    isPaired: Boolean = false,
    modifier: Modifier = Modifier,
    onConnectClick: (() -> Unit)? = null,
    onDisconnectClick: (() -> Unit)? = null,
    onMessageClick: (() -> Unit)? = null
) {
    val roleIcon = when {
        isRescueTeam -> Icons.Outlined.LocalPolice
        node.role == NodeRole.GATEWAY -> Icons.Outlined.Wifi
        node.role == NodeRole.RELAY -> Icons.Outlined.Sensors
        else -> Icons.Outlined.Smartphone
    }
    val roleColor = when {
        isRescueTeam -> RescueCyan
        node.role == NodeRole.GATEWAY -> Signal
        node.role == NodeRole.RELAY -> NodeRelay
        else -> Accent
    }

    val stateColor = when (node.state) {
        NodeState.CONNECTED, NodeState.ONLINE -> Accent
        NodeState.CONNECTING -> Warning
        NodeState.DEGRADED -> Warning
        NodeState.OFFLINE -> Crisis
        else -> MutedForeground
    }

    EchoNetCard(
        modifier = modifier.fillMaxWidth(),
        accentTint = if (isRescueTeam) RescueCyan else if (node.state == NodeState.CONNECTED) Accent else null
    ) {
        Column(
            modifier = Modifier
                .padding(16.dp)
                .fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(42.dp)
                        .background(roleColor.copy(alpha = 0.16f), CircleShape)
                        .border(1.dp, roleColor.copy(alpha = 0.4f), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = roleIcon,
                        contentDescription = null,
                        tint = roleColor,
                        modifier = Modifier.size(22.dp)
                    )
                }
                Spacer(modifier = Modifier.width(14.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = node.name,
                            style = MaterialTheme.typography.titleMedium,
                            color = Foreground,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        if (isRescueTeam) {
                            Badge(text = "TEST RESCUE", color = RescueCyan)
                        } else if (node.isGateway) {
                            Badge(text = "GATEWAY", color = Signal)
                        }
                        if (isPaired) {
                            Badge(text = "PAIRED", color = Accent)
                        }
                    }
                    if (!compact) {
                        Spacer(modifier = Modifier.height(3.dp))
                        val shortRef = node.id.take(8).uppercase()
                        val rssiText = if (node.signalStrength != 0) " • ${node.signalStrength} dBm" else ""
                        Text(
                            text = "ID $shortRef • Hop ${node.hopCount} • ${node.state.name}$rssiText",
                            style = MaterialTheme.typography.bodySmall,
                            color = stateColor
                        )
                    }
                }
                Spacer(modifier = Modifier.width(8.dp))
                val barLevel = when {
                    node.signalStrength >= 0 -> node.signalStrength
                    node.signalStrength >= -60 -> 90
                    node.signalStrength >= -75 -> 65
                    node.signalStrength >= -90 -> 40
                    else -> 20
                }
                SignalStrength(strength = barLevel)
            }

            if (!compact && (onConnectClick != null || onDisconnectClick != null || onMessageClick != null)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    when (node.state) {
                        NodeState.DISCOVERED, NodeState.DEGRADED, NodeState.OFFLINE, NodeState.UNKNOWN -> {
                            if (onConnectClick != null) {
                                OutlinedButton(
                                    onClick = onConnectClick,
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag("peer_connect_${node.id}"),
                                    shape = RoundedCornerShape(14.dp),
                                    border = androidx.compose.foundation.BorderStroke(1.dp, Accent.copy(alpha = 0.6f))
                                ) {
                                    Text(
                                        "Connect",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = Accent,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }
                        }
                        NodeState.CONNECTING -> {
                            Badge(text = "CONNECTING...", color = Warning)
                        }
                        NodeState.CONNECTED, NodeState.ONLINE -> {
                            if (onMessageClick != null) {
                                Button(
                                    onClick = onMessageClick,
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag("peer_message_${node.id}"),
                                    shape = RoundedCornerShape(14.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = Accent.copy(alpha = 0.22f),
                                        contentColor = Accent
                                    )
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.ChatBubbleOutline,
                                        contentDescription = "Message ${node.name}",
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Message", style = MaterialTheme.typography.labelLarge)
                                }
                            }
                            if (onDisconnectClick != null) {
                                OutlinedButton(
                                    onClick = onDisconnectClick,
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag("peer_disconnect_${node.id}"),
                                    shape = RoundedCornerShape(14.dp),
                                    border = androidx.compose.foundation.BorderStroke(1.dp, Crisis.copy(alpha = 0.55f))
                                ) {
                                    Text(
                                        "Disconnect",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = Crisis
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
