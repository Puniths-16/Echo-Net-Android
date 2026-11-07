package com.echonet.app.ui.screens.ai

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.echonet.app.data.local.ai.*
import com.echonet.app.ui.theme.*

@Composable
fun AiModelsScreen(
    onNavigateBack: () -> Unit,
    viewModel: AiModelsViewModel = hiltViewModel()
) {
    val installedModel by viewModel.installedModel.collectAsState()
    val availableModels by viewModel.availableModels.collectAsState()
    val downloadState by viewModel.downloadState.collectAsState()
    val runtimeState by viewModel.runtimeState.collectAsState()
    val aiMode by viewModel.aiMode.collectAsState()
    val recommendedModel by viewModel.recommendedModel.collectAsState()
    val availableStorageMb by viewModel.availableStorageMb.collectAsState()
    val showReplaceDialog by viewModel.showReplaceDialog.collectAsState()

    // Replace confirmation dialog
    showReplaceDialog?.let { manifest ->
        AlertDialog(
            onDismissRequest = { viewModel.dismissReplaceDialog() },
            title = { Text("Replace Current Model?", color = Foreground) },
            text = {
                Text(
                    "Installing ${manifest.displayName} will remove the currently installed model to free storage. Continue?",
                    color = MutedForeground
                )
            },
            confirmButton = {
                TextButton(onClick = { viewModel.confirmReplace(manifest) }) {
                    Text("Replace", color = Crisis)
                }
            },
            dismissButton = {
                TextButton(onClick = { viewModel.dismissReplaceDialog() }) {
                    Text("Cancel", color = MutedForeground)
                }
            },
            containerColor = Card
        )
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize().background(Background),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Header
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onNavigateBack) {
                    Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Back", tint = Foreground)
                }
                Text("AI Models", style = MaterialTheme.typography.headlineLarge, color = Foreground)
            }
        }

        // AI Mode Toggle
        item {
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = CardGlass,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(20.dp)) {
                    Text("Operating Mode", style = MaterialTheme.typography.titleMedium, color = Foreground)
                    Spacer(modifier = Modifier.height(12.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        AiMode.values().forEach { mode ->
                            val isSelected = aiMode == mode
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = if (isSelected) {
                                    if (mode == AiMode.DISASTER) Crisis.copy(alpha = 0.2f) else Accent.copy(alpha = 0.2f)
                                } else CardElevated,
                                modifier = Modifier.weight(1f),
                                onClick = { viewModel.setAiMode(mode) }
                            ) {
                                Column(
                                    modifier = Modifier.padding(16.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally
                                ) {
                                    Text(
                                        if (mode == AiMode.NORMAL) "🌐" else "🚨",
                                        style = MaterialTheme.typography.headlineMedium
                                    )
                                    Spacer(modifier = Modifier.height(4.dp))
                                    Text(
                                        mode.name,
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                                        color = if (isSelected) {
                                            if (mode == AiMode.DISASTER) Crisis else Accent
                                        } else MutedForeground
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Current Model Status
        item {
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = CardGlass,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(20.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Active Model", style = MaterialTheme.typography.titleMedium, color = Foreground)
                        if (installedModel != null) {
                            Spacer(modifier = Modifier.width(8.dp))
                            Surface(shape = RoundedCornerShape(6.dp), color = Accent.copy(alpha = 0.2f)) {
                                Text(
                                    "ACTIVE", style = MaterialTheme.typography.labelSmall,
                                    color = Accent, fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                )
                            }
                            // Runtime status chip — shows actual LLM engine state
                            Spacer(modifier = Modifier.width(4.dp))
                            val rtLabel = when (runtimeState) {
                                is LlmState.Ready -> "RUNTIME READY"
                                is LlmState.Initializing -> "INITIALIZING..."
                                is LlmState.LoadingTokenizer -> "TOKENIZER..."
                                is LlmState.AllocatingMemory -> "ALLOCATING RAM..."
                                is LlmState.WarmingUp -> "WARMING UP..."
                                is LlmState.Loading -> "LOADING..."
                                is LlmState.Error -> "RUNTIME ERROR"
                                is LlmState.NotLoaded -> "NOT LOADED"
                            }
                            val rtColor = when (runtimeState) {
                                is LlmState.Ready -> Accent
                                is LlmState.Loading,
                                is LlmState.Initializing,
                                is LlmState.LoadingTokenizer,
                                is LlmState.AllocatingMemory,
                                is LlmState.WarmingUp -> Warning
                                is LlmState.Error -> Crisis
                                is LlmState.NotLoaded -> MutedForeground
                            }
                            Surface(shape = RoundedCornerShape(6.dp), color = rtColor.copy(alpha = 0.2f)) {
                                Text(
                                    rtLabel, style = MaterialTheme.typography.labelSmall,
                                    color = rtColor, fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                )
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(12.dp))

                    if (installedModel != null) {
                        val model = installedModel!!
                        Text(model.manifest.displayName, style = MaterialTheme.typography.titleLarge, color = Foreground)
                        Spacer(modifier = Modifier.height(8.dp))

                        // Metrics grid
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            MetricChip("Health", model.healthStatus.name, if (model.healthStatus == ModelHealthStatus.HEALTHY) Accent else Crisis, Modifier.weight(1f))
                            MetricChip("Checksum", if (model.checksumVerified) "Verified ✓" else "Unverified", if (model.checksumVerified) Accent else Warning, Modifier.weight(1f))
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            MetricChip("Backend", model.manifest.inferenceBackend.name, Signal, Modifier.weight(1f))
                            MetricChip("Format", model.manifest.modelFormat.name, MutedForeground, Modifier.weight(1f))
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            MetricChip("RAM", "${model.manifest.ramRequirementMb} MB", Warning, Modifier.weight(1f))
                            MetricChip("Context", "${model.manifest.contextWindow} tokens", Signal, Modifier.weight(1f))
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        MetricChip(
                            "Size",
                            "${model.manifest.fileSizeBytes / (1024 * 1024)} MB",
                            MutedForeground,
                            Modifier.fillMaxWidth()
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        Button(
                            onClick = { viewModel.deleteModel(model.manifest.modelId) },
                            colors = ButtonDefaults.buttonColors(containerColor = Crisis.copy(alpha = 0.2f)),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Outlined.Delete, null, tint = Crisis, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Delete Model", color = Crisis)
                        }
                    } else {
                        // No model installed
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(16.dp))
                                .background(CardElevated)
                                .padding(24.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text("⚡", style = MaterialTheme.typography.headlineLarge)
                                Spacer(modifier = Modifier.height(8.dp))
                                Text("No model installed", style = MaterialTheme.typography.titleMedium, color = Foreground)
                                Spacer(modifier = Modifier.height(4.dp))
                                Text("Emergency Fallback Engine active", style = MaterialTheme.typography.bodySmall, color = Accent)
                            }
                        }
                    }
                }
            }
        }

        // Download Progress (if active)
        if (downloadState !is DownloadState.Idle && downloadState !is DownloadState.Completed) {
            item {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = CardGlass,
                    modifier = Modifier.fillMaxWidth().animateContentSize()
                ) {
                    Column(modifier = Modifier.padding(20.dp)) {
                        val stateLabel = when (downloadState) {
                            is DownloadState.Queued -> "Queued..."
                            is DownloadState.Downloading -> "Downloading..."
                            is DownloadState.Paused -> "Paused"
                            is DownloadState.Verifying -> "Verifying checksum..."
                            is DownloadState.Extracting -> "Extracting..."
                            is DownloadState.Activating -> "Activating..."
                            is DownloadState.Failed -> "❌ Failed"
                            is DownloadState.Corrupted -> "⚠️ Corrupted"
                            is DownloadState.Cancelled -> "Cancelled"
                            else -> ""
                        }
                        Text(stateLabel, style = MaterialTheme.typography.titleMedium, color = Foreground)

                        if (downloadState is DownloadState.Downloading) {
                            val dl = downloadState as DownloadState.Downloading
                            Spacer(modifier = Modifier.height(12.dp))
                            LinearProgressIndicator(
                                progress = { dl.progress },
                                modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)),
                                color = Accent,
                                trackColor = CardElevated
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                "${(dl.progress * 100).toInt()}% · ${dl.bytesDownloaded / (1024 * 1024)} MB / ${dl.totalBytes / (1024 * 1024)} MB",
                                style = MaterialTheme.typography.bodySmall, color = MutedForeground
                            )
                        }

                        if (downloadState is DownloadState.Failed) {
                            Spacer(modifier = Modifier.height(8.dp))
                            Text((downloadState as DownloadState.Failed).reason, style = MaterialTheme.typography.bodySmall, color = Crisis)
                            Spacer(modifier = Modifier.height(8.dp))
                            TextButton(onClick = { viewModel.resetDownloadState() }) {
                                Text("Dismiss", color = MutedForeground)
                            }
                        }

                        if (downloadState is DownloadState.Corrupted) {
                            Spacer(modifier = Modifier.height(8.dp))
                            Text((downloadState as DownloadState.Corrupted).reason, style = MaterialTheme.typography.bodySmall, color = Crisis)
                            Text("Previous model preserved.", style = MaterialTheme.typography.bodySmall, color = Accent)
                            Spacer(modifier = Modifier.height(8.dp))
                            TextButton(onClick = { viewModel.resetDownloadState() }) {
                                Text("Dismiss", color = MutedForeground)
                            }
                        }
                    }
                }
            }
        }

        // Storage Info
        item {
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = CardGlass,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(modifier = Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Outlined.Storage, null, tint = Signal, modifier = Modifier.size(20.dp))
                    Spacer(modifier = Modifier.width(12.dp))
                    Text("Available Storage: ", style = MaterialTheme.typography.bodyMedium, color = MutedForeground)
                    Text("${availableStorageMb} MB", style = MaterialTheme.typography.bodyMedium, color = Foreground, fontWeight = FontWeight.Bold)
                }
            }
        }

        // Available Models Catalog
        item {
            Text("Available Models", style = MaterialTheme.typography.titleMedium, color = Foreground)
        }

        items(availableModels) { manifest ->
            val isInstalled = installedModel?.manifest?.modelId == manifest.modelId
            val isRecommended = recommendedModel?.modelId == manifest.modelId
            val isDownloading = downloadState !is DownloadState.Idle && downloadState !is DownloadState.Completed && downloadState !is DownloadState.Failed

            Surface(
                shape = RoundedCornerShape(20.dp),
                color = CardGlass,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(20.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(manifest.displayName, style = MaterialTheme.typography.titleMedium, color = Foreground, modifier = Modifier.weight(1f))
                        if (isInstalled) {
                            Surface(shape = RoundedCornerShape(6.dp), color = Accent.copy(alpha = 0.2f)) {
                                Text("INSTALLED", style = MaterialTheme.typography.labelSmall, color = Accent, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp))
                            }
                        }
                        if (isRecommended && !isInstalled) {
                            Surface(shape = RoundedCornerShape(6.dp), color = Signal.copy(alpha = 0.2f)) {
                                Text("RECOMMENDED", style = MaterialTheme.typography.labelSmall, color = Signal, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp))
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(manifest.description, style = MaterialTheme.typography.bodySmall, color = MutedForeground)
                    Spacer(modifier = Modifier.height(12.dp))

                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        MetricChip("Params", manifest.parameterCount, Accent, Modifier.weight(1f))
                        MetricChip("RAM", "${manifest.ramRequirementMb} MB", Warning, Modifier.weight(1f))
                        MetricChip("Size", "${manifest.fileSizeBytes / (1024 * 1024)} MB", MutedForeground, Modifier.weight(1f))
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        MetricChip("Backend", manifest.inferenceBackend.name, Signal, Modifier.weight(1f))
                        MetricChip("Context", "${manifest.contextWindow}", Signal, Modifier.weight(1f))
                        if (manifest.disasterModeOptimized) {
                            MetricChip("Disaster", "Optimized", Crisis, Modifier.weight(1f))
                        } else {
                            MetricChip("Mode", "General", MutedForeground, Modifier.weight(1f))
                        }
                    }

                    // Compatibility warning
                    if (manifest.fileSizeBytes / (1024 * 1024) > availableStorageMb) {
                        Spacer(modifier = Modifier.height(8.dp))
                        Text("⚠️ Insufficient storage", style = MaterialTheme.typography.bodySmall, color = Crisis)
                    }

                    if (!isInstalled) {
                        Spacer(modifier = Modifier.height(12.dp))
                        Button(
                            onClick = { viewModel.installModel(manifest) },
                            enabled = !isDownloading && manifest.fileSizeBytes / (1024 * 1024) <= availableStorageMb,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = Accent,
                                disabledContainerColor = CardElevated
                            ),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Outlined.Download, null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Install Model")
                        }
                    }
                }
            }
        }

        // Bottom spacer for nav bar
        item {
            Spacer(modifier = Modifier.height(80.dp))
        }
    }
}

@Composable
private fun MetricChip(label: String, value: String, color: Color, modifier: Modifier = Modifier) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = color.copy(alpha = 0.1f),
        modifier = modifier
    ) {
        Column(modifier = Modifier.padding(10.dp)) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = MutedForeground)
            Text(value, style = MaterialTheme.typography.labelMedium, color = color, fontWeight = FontWeight.Bold)
        }
    }
}
