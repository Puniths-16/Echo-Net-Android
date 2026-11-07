package com.echonet.app.ui.screens.ai

import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.echonet.app.data.local.ai.LlmState
import com.echonet.app.ui.theme.*

/**
 * Cinematic, performance-safe AI Core visualizer.
 * Avoids heavy GPU blur effects in favor of translucent scaling layers
 * to maintain thermal stability during intensive local LLM inference.
 */
@Composable
fun AiCore(
    llmState: LlmState,
    isGenerating: Boolean,
    modifier: Modifier = Modifier
) {
    // Determine visual properties based on LLM state
    val (coreColor, outerColor, pulseDuration) = when {
        llmState is LlmState.Error || llmState is LlmState.NotLoaded -> 
            Triple(MutedForeground, CardElevated, 3000)
        llmState is LlmState.Loading ||
        llmState is LlmState.Initializing ||
        llmState is LlmState.LoadingTokenizer ||
        llmState is LlmState.AllocatingMemory ||
        llmState is LlmState.WarmingUp -> 
            Triple(Accent.copy(alpha = 0.6f), AccentDark.copy(alpha = 0.3f), 800)
        isGenerating -> 
            Triple(Accent, SignalDark, 500)
        else -> // Ready / Idle
            Triple(AccentDark, CardElevated, 2000)
    }

    val infiniteTransition = rememberInfiniteTransition(label = "core_pulse")
    
    // Outer aura scale
    val scale by infiniteTransition.animateFloat(
        initialValue = 0.85f,
        targetValue = 1.05f,
        animationSpec = infiniteRepeatable(
            animation = tween(pulseDuration, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "core_scale"
    )

    // Inner core heartbeat scale
    val innerScale by infiniteTransition.animateFloat(
        initialValue = 0.9f,
        targetValue = 1.1f,
        animationSpec = infiniteRepeatable(
            animation = tween(pulseDuration / 2, easing = LinearOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "inner_scale"
    )

    Box(
        modifier = modifier.size(120.dp),
        contentAlignment = Alignment.Center
    ) {
        // Outer aura layer
        Box(
            modifier = Modifier
                .size(100.dp)
                .scale(scale)
                .background(outerColor.copy(alpha = 0.15f), CircleShape)
                .border(1.dp, outerColor.copy(alpha = 0.3f), CircleShape)
        )

        // Mid neural layer
        Box(
            modifier = Modifier
                .size(60.dp)
                .scale(scale * 0.95f)
                .background(coreColor.copy(alpha = 0.3f), CircleShape)
                .border(2.dp, coreColor.copy(alpha = 0.5f), CircleShape)
        )

        // Solid Intelligence Core
        Box(
            modifier = Modifier
                .size(32.dp)
                .scale(innerScale)
                .background(coreColor, CircleShape)
        )
    }
}
