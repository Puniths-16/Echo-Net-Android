package com.echonet.app.ui.components

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Sensors
import androidx.compose.material.icons.outlined.Smartphone
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.echonet.app.data.model.MeshNode
import com.echonet.app.data.model.NodeRole
import com.echonet.app.data.model.NodeState
import com.echonet.app.ui.theme.Accent
import com.echonet.app.ui.theme.Crisis
import com.echonet.app.ui.theme.NodeRelay
import com.echonet.app.ui.theme.Signal
import com.echonet.app.ui.theme.Warning

@Composable
fun NodeCard(
    node: MeshNode,
    compact: Boolean = false,
    modifier: Modifier = Modifier,
    onConnectClick: (() -> Unit)? = null,
    onDisconnectClick: (() -> Unit)? = null
) {
    val roleIcon = when (node.role) {
        NodeRole.GATEWAY -> Icons.Outlined.Wifi
        NodeRole.RELAY -> Icons.Outlined.Sensors
        NodeRole.ENDPOINT -> Icons.Outlined.Smartphone
    }
    val roleColor = when (node.role) {
        NodeRole.GATEWAY -> Signal
        NodeRole.RELAY -> NodeRelay
        NodeRole.ENDPOINT -> Accent
    }
    
    val cardModifier = if (node.isGateway) {
        modifier.border(1.dp, Signal, RoundedCornerShape(10.dp))
    } else {
        modifier
    }

    EchoNetCard(modifier = cardModifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .padding(16.dp)
                .fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = roleIcon,
                contentDescription = null,
                tint = roleColor,
                modifier = Modifier.size(24.dp)
            )
            Spacer(modifier = Modifier.width(16.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = node.name,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onBackground
                )
                if (!compact) {
                    Spacer(modifier = Modifier.height(4.dp))
                    val distText = if (node.distance > 0.0) "Dist: ${node.distance}km • " else ""
                    Text(
                        text = "${distText}Hop: ${node.hopCount} • ${node.state.name}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            if (!compact) {
                when (node.state) {
                    NodeState.DISCOVERED -> {
                        if (onConnectClick != null) {
                            TextButton(
                                onClick = onConnectClick,
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                            ) {
                                Text("Connect", style = MaterialTheme.typography.labelSmall, color = Accent)
                            }
                        }
                    }
                    NodeState.CONNECTING -> {
                        Text(
                            text = "Connecting...",
                            style = MaterialTheme.typography.labelSmall,
                            color = Warning,
                            modifier = Modifier.padding(horizontal = 8.dp)
                        )
                    }
                    NodeState.CONNECTED -> {
                        if (onDisconnectClick != null) {
                            TextButton(
                                onClick = onDisconnectClick,
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                            ) {
                                Text("Disconnect", style = MaterialTheme.typography.labelSmall, color = Crisis)
                            }
                        }
                    }
                    else -> {}
                }
            }
            SignalStrength(strength = node.signalStrength)
        }
    }
}
