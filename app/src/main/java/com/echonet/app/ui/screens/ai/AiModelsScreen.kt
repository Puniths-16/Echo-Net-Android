package com.echonet.app.ui.screens.ai

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.echonet.app.data.local.ai.*
import com.echonet.app.ui.components.Badge
import com.echonet.app.ui.components.EchoNetCard
import com.echonet.app.ui.components.GlassyBackdrop
import com.echonet.app.ui.components.GlassyPill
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

    val isImporting = downloadState is DownloadState.Queued ||
        downloadState is DownloadState.Downloading ||
        downloadState is DownloadState.Verifying ||
        downloadState is DownloadState.Activating

    val ggufPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            viewModel.importModelFromUri(uri)
        }
    }

    showReplaceDialog?.let { manifest ->
        AlertDialog(
            onDismissRequest = { viewModel.dismissReplaceDialog() },
            title = { Text("Replace Current Model?", color = Foreground, fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    "Importing or switching to ${manifest.displayName} will replace the currently active model binary. Continue?",
                    color = MutedForeground
                )
            },
            confirmButton = {
                Button(
                    onClick = { viewModel.confirmReplace(manifest) },
                    modifier = Modifier.heightIn(min = 48.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Crisis)
                ) {
                    Text("Replace", color = Color.White)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { viewModel.dismissReplaceDialog() },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text("Cancel", color = MutedForeground)
                }
            },
            containerColor = CardGlassStrong,
            shape = RoundedCornerShape(24.dp)
        )
    }

    GlassyBackdrop(isCrisis = aiMode == AiMode.DISASTER) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Header
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(
                            onClick = onNavigateBack,
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("ai_models_back_button")
                        ) {
                            Icon(
                                Icons.AutoMirrored.Outlined.ArrowBack,
                                contentDescription = "Back to AI Aid",
                                tint = Foreground
                            )
                        }
                        Spacer(modifier = Modifier.width(6.dp))
                        Column {
                            Text("AI Model & Runtime", style = MaterialTheme.typography.headlineMedium, color = Foreground)
                            Text("On-device GGUF Engine", style = MaterialTheme.typography.labelSmall, color = MutedForeground)
                        }
                    }
                    GlassyPill(
                        text = "llama.cpp",
                        accentColor = Signal,
                        icon = Icons.Outlined.Memory
                    )
                }
            }

            // Operating Mode Toggle
            item {
                EchoNetCard(contentPadding = PaddingValues(18.dp)) {
                    Column {
                        Text("Assistant Operating Mode", style = MaterialTheme.typography.titleMedium, color = Foreground)
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            "Synced automatically when toggling Peacetime / Crisis Mode on Status; Disaster mode uses concise steps and reserves <=15% battery for SOS/mesh.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MutedForeground
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            AiMode.entries.forEach { mode ->
                                val isSelected = aiMode == mode
                                val modeColor = if (mode == AiMode.DISASTER) Crisis else Accent
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 52.dp)
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(
                                            if (isSelected) modeColor.copy(alpha = 0.20f)
                                            else CardElevated.copy(alpha = 0.55f)
                                        )
                                        .border(
                                            width = 1.dp,
                                            color = if (isSelected) modeColor.copy(alpha = 0.65f) else Border.copy(alpha = 0.45f),
                                            shape = RoundedCornerShape(14.dp)
                                        )
                                        .clickable { viewModel.setAiMode(mode) }
                                        .testTag("ai_mode_${mode.name.lowercase()}")
                                        .padding(horizontal = 12.dp, vertical = 12.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Icon(
                                            imageVector = if (mode == AiMode.DISASTER) Icons.Outlined.WarningAmber else Icons.Outlined.Shield,
                                            contentDescription = null,
                                            tint = if (isSelected) modeColor else MutedForeground,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Text(
                                            text = if (mode == AiMode.DISASTER) "DISASTER" else "NORMAL",
                                            style = MaterialTheme.typography.labelLarge,
                                            fontWeight = FontWeight.Bold,
                                            color = if (isSelected) modeColor else MutedForeground
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Active Model Status & SAF Importer
            item {
                val isRuntimeReady = runtimeState is LlmState.Ready
                EchoNetCard(
                    accentTint = when {
                        isRuntimeReady -> Accent
                        runtimeState is LlmState.Error -> Crisis
                        installedModel != null -> Signal
                        else -> null
                    },
                    contentPadding = PaddingValues(18.dp)
                ) {
                    Column {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("Active Model", style = MaterialTheme.typography.titleMedium, color = Foreground)
                            if (installedModel != null) {
                                val (rtLabel, rtColor) = when (runtimeState) {
                                    is LlmState.Ready -> "RUNTIME READY" to Accent
                                    is LlmState.Initializing -> "INITIALIZING" to Warning
                                    is LlmState.LoadingTokenizer -> "TOKENIZER" to Warning
                                    is LlmState.AllocatingMemory -> "ALLOCATING RAM" to Warning
                                    is LlmState.WarmingUp -> "WARMING UP" to Warning
                                    is LlmState.Loading -> "LOADING" to Warning
                                    is LlmState.Error -> "RUNTIME ERROR" to Crisis
                                    is LlmState.NotLoaded -> "STANDBY" to MutedForeground
                                }
                                Badge(text = rtLabel, color = rtColor)
                            } else {
                                Badge(text = "TRIAGE ACTIVE", color = Accent)
                            }
                        }
                        Spacer(modifier = Modifier.height(12.dp))

                        if (installedModel != null) {
                            val model = installedModel!!
                            Text(model.manifest.displayName, style = MaterialTheme.typography.titleLarge, color = Foreground)
                            Spacer(modifier = Modifier.height(10.dp))

                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                MetricChip("Health", model.healthStatus.name, if (model.healthStatus == ModelHealthStatus.HEALTHY) Accent else Crisis, Modifier.weight(1f))
                                MetricChip("Digest", if (model.checksumVerified) "Verified" else "Unverified", if (model.checksumVerified) Accent else Warning, Modifier.weight(1f))
                            }
                            Spacer(modifier = Modifier.height(8.dp))
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                MetricChip("Backend", model.manifest.inferenceBackend.name, Signal, Modifier.weight(1f))
                                MetricChip("Format", model.manifest.modelFormat.name, Foreground, Modifier.weight(1f))
                            }
                            Spacer(modifier = Modifier.height(8.dp))
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                MetricChip("RAM Cap", "${model.manifest.ramRequirementMb} MB", Warning, Modifier.weight(1f))
                                MetricChip("Context", "${model.manifest.contextWindow} tok", Signal, Modifier.weight(1f))
                            }
                            Spacer(modifier = Modifier.height(8.dp))
                            MetricChip(
                                "File Size · SHA-256",
                                "${model.manifest.fileSizeBytes / (1024 * 1024)} MB · ${model.manifest.sha256Checksum.take(12)}…",
                                MutedForeground,
                                Modifier.fillMaxWidth()
                            )

                            if (runtimeState is LlmState.Error) {
                                Spacer(modifier = Modifier.height(10.dp))
                                val errorMsg = (runtimeState as LlmState.Error).message
                                Text(
                                    text = "Runtime note: $errorMsg",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Crisis
                                )
                                Spacer(modifier = Modifier.height(8.dp))
                                OutlinedButton(
                                    onClick = { viewModel.retryRuntimeActivation() },
                                    border = BorderStroke(1.dp, Signal),
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                ) {
                                    Icon(Icons.Outlined.Refresh, contentDescription = null, tint = Signal, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text("Retry Engine Load", color = Foreground)
                                }
                            }

                            Spacer(modifier = Modifier.height(12.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedButton(
                                    onClick = { ggufPickerLauncher.launch(arrayOf("*/*")) },
                                    enabled = !isImporting,
                                    border = BorderStroke(1.dp, Accent.copy(alpha = 0.65f)),
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 48.dp)
                                        .testTag("replace_gguf_button")
                                ) {
                                    Icon(Icons.Outlined.FolderOpen, contentDescription = null, tint = Accent, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Replace .gguf", color = Accent, maxLines = 1)
                                }
                                Button(
                                    onClick = { viewModel.deleteModel(model.manifest.modelId) },
                                    colors = ButtonDefaults.buttonColors(containerColor = Crisis.copy(alpha = 0.22f)),
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 48.dp)
                                        .testTag("delete_model_button")
                                ) {
                                    Icon(Icons.Outlined.Delete, contentDescription = null, tint = Crisis, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Remove", color = Crisis, maxLines = 1)
                                }
                            }
                        } else {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(CardElevated.copy(alpha = 0.60f))
                                    .border(1.dp, Border.copy(alpha = 0.5f), RoundedCornerShape(16.dp))
                                    .padding(20.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Icon(
                                        imageVector = Icons.Outlined.Psychology,
                                        contentDescription = null,
                                        tint = Signal,
                                        modifier = Modifier.size(32.dp)
                                    )
                                    Spacer(modifier = Modifier.height(8.dp))
                                    Text("No GGUF Model Downloaded", style = MaterialTheme.typography.titleMedium, color = Foreground)
                                    Spacer(modifier = Modifier.height(4.dp))
                                    Text(
                                        "Offline emergency step cards & START Triage remain 100% active. Download Qwen3-0.6B from Hugging Face for natural-language AI chat.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = Accent
                                    )
                                }
                            }

                            Spacer(modifier = Modifier.height(14.dp))
                            Button(
                                onClick = { viewModel.downloadFromHuggingFace() },
                                enabled = !isImporting,
                                colors = ButtonDefaults.buttonColors(containerColor = Accent),
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .testTag("download_hf_model_button")
                            ) {
                                Icon(Icons.Outlined.CloudDownload, contentDescription = null, tint = Background, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Download Qwen3-0.6B (~484 MB)", color = Background, fontWeight = FontWeight.Bold)
                            }
                            Spacer(modifier = Modifier.height(8.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedButton(
                                    onClick = { ggufPickerLauncher.launch(arrayOf("*/*")) },
                                    enabled = !isImporting,
                                    border = BorderStroke(1.dp, Border.copy(alpha = 0.7f)),
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 48.dp)
                                        .testTag("import_gguf_button")
                                ) {
                                    Icon(Icons.Outlined.UploadFile, contentDescription = null, tint = Foreground, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Local .gguf", color = Foreground, maxLines = 1)
                                }
                                OutlinedButton(
                                    onClick = { viewModel.scanSideloadedModels() },
                                    enabled = !isImporting,
                                    border = BorderStroke(1.dp, Signal.copy(alpha = 0.65f)),
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 48.dp)
                                        .testTag("scan_sideload_button")
                                ) {
                                    Icon(Icons.Outlined.Search, contentDescription = null, tint = Signal, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Scan Device", color = Foreground, maxLines = 1)
                                }
                            }
                        }
                    }
                }
            }

            // Import Progress / Failure Feedback Card
            if (downloadState !is DownloadState.Idle && downloadState !is DownloadState.Completed) {
                item {
                    EchoNetCard(
                        accentTint = when (downloadState) {
                            is DownloadState.Failed, is DownloadState.Corrupted -> Crisis
                            else -> Signal
                        },
                        contentPadding = PaddingValues(18.dp),
                        modifier = Modifier.animateContentSize()
                    ) {
                        Column {
                            val stateLabel = when (downloadState) {
                                is DownloadState.Queued -> "Connecting to Hugging Face..."
                                is DownloadState.Downloading -> "Downloading Qwen3-0.6B from Hugging Face..."
                                is DownloadState.Paused -> "Paused"
                                is DownloadState.Verifying -> "Computing SHA-256 Digest..."
                                is DownloadState.Extracting -> "Preparing Storage..."
                                is DownloadState.Activating -> "Activating llama.cpp Context..."
                                is DownloadState.Failed -> "Download / Import Unavailable"
                                is DownloadState.Corrupted -> "Invalid GGUF File"
                                is DownloadState.Cancelled -> "Download Cancelled"
                                else -> ""
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    stateLabel,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = Foreground,
                                    modifier = Modifier.weight(1f)
                                )
                                if (downloadState is DownloadState.Downloading || downloadState is DownloadState.Queued) {
                                    TextButton(
                                        onClick = { viewModel.cancelDownload() },
                                        modifier = Modifier
                                            .heightIn(min = 48.dp)
                                            .testTag("cancel_hf_download_button")
                                    ) {
                                        Text("Cancel", color = Crisis)
                                    }
                                }
                            }

                            if (downloadState is DownloadState.Downloading) {
                                val dl = downloadState as DownloadState.Downloading
                                Spacer(modifier = Modifier.height(12.dp))
                                LinearProgressIndicator(
                                    progress = { dl.progress },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(6.dp)
                                        .clip(RoundedCornerShape(3.dp)),
                                    color = Accent,
                                    trackColor = CardElevated
                                )
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    "${(dl.progress * 100).toInt()}% · ${dl.bytesDownloaded / (1024 * 1024)} MB / ${dl.totalBytes / (1024 * 1024)} MB",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MutedForeground
                                )
                            }

                            if (downloadState is DownloadState.Cancelled) {
                                Spacer(modifier = Modifier.height(6.dp))
                                TextButton(
                                    onClick = { viewModel.resetDownloadState() },
                                    modifier = Modifier.heightIn(min = 48.dp)
                                ) {
                                    Text("Dismiss", color = MutedForeground)
                                }
                            }

                            if (downloadState is DownloadState.Failed) {
                                Spacer(modifier = Modifier.height(8.dp))
                                Text((downloadState as DownloadState.Failed).reason, style = MaterialTheme.typography.bodySmall, color = Crisis)
                                Spacer(modifier = Modifier.height(6.dp))
                                TextButton(
                                    onClick = { viewModel.resetDownloadState() },
                                    modifier = Modifier.heightIn(min = 48.dp)
                                ) {
                                    Text("Dismiss", color = MutedForeground)
                                }
                            }

                            if (downloadState is DownloadState.Corrupted) {
                                Spacer(modifier = Modifier.height(8.dp))
                                Text((downloadState as DownloadState.Corrupted).reason, style = MaterialTheme.typography.bodySmall, color = Crisis)
                                Text("Any previous valid model was preserved.", style = MaterialTheme.typography.bodySmall, color = Accent)
                                Spacer(modifier = Modifier.height(6.dp))
                                TextButton(
                                    onClick = { viewModel.resetDownloadState() },
                                    modifier = Modifier.heightIn(min = 48.dp)
                                ) {
                                    Text("Dismiss", color = MutedForeground)
                                }
                            }
                        }
                    }
                }
            }

            // Storage & Hugging Face / Sideload Guide
            item {
                EchoNetCard(contentPadding = PaddingValues(16.dp)) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Outlined.Storage, contentDescription = null, tint = Signal, modifier = Modifier.size(20.dp))
                            Spacer(modifier = Modifier.width(10.dp))
                            Text("Available App Storage: ", style = MaterialTheme.typography.bodyMedium, color = MutedForeground)
                            Text("${availableStorageMb} MB", style = MaterialTheme.typography.bodyMedium, color = Foreground, fontWeight = FontWeight.Bold)
                        }
                        Text(
                            "Primary source: Hugging Face (Qwen3-0.6B Q4_K_M GGUF, ~484 MB, Apache 2.0). Auto-downloads when online, or import an offline .gguf file locally.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MutedForeground
                        )
                    }
                }
            }

            // Approved Prototype Model Catalog
            item {
                Text("Approved Prototype Model", style = MaterialTheme.typography.titleMedium, color = Foreground)
            }

            items(availableModels) { manifest ->
                val isInstalled = installedModel?.manifest?.modelId == manifest.modelId
                val isRecommended = recommendedModel?.modelId == manifest.modelId

                EchoNetCard(
                    accentTint = if (isInstalled) Accent else null,
                    contentPadding = PaddingValues(18.dp)
                ) {
                    Column {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                manifest.displayName,
                                style = MaterialTheme.typography.titleMedium,
                                color = Foreground,
                                modifier = Modifier.weight(1f)
                            )
                            if (isInstalled) {
                                Badge(text = "INSTALLED", color = Accent)
                            } else if (isRecommended) {
                                Badge(text = "PROTOTYPE DEFAULT", color = Signal)
                            }
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(manifest.description, style = MaterialTheme.typography.bodySmall, color = MutedForeground)
                        Spacer(modifier = Modifier.height(12.dp))

                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            MetricChip("Params", manifest.parameterCount, Accent, Modifier.weight(1f))
                            MetricChip("RAM Budget", "${manifest.ramRequirementMb} MB", Warning, Modifier.weight(1f))
                            MetricChip("Est. Size", "${manifest.fileSizeBytes / (1024 * 1024)} MB", MutedForeground, Modifier.weight(1f))
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            MetricChip("Runtime", manifest.inferenceBackend.name, Signal, Modifier.weight(1f))
                            MetricChip("Context", "${manifest.contextWindow}", Signal, Modifier.weight(1f))
                            MetricChip(
                                "Mode",
                                if (manifest.disasterModeOptimized) "Non-Thinking" else "Standard",
                                if (manifest.disasterModeOptimized) Accent else MutedForeground,
                                Modifier.weight(1f)
                            )
                        }

                        if (manifest.fileSizeBytes / (1024 * 1024) > availableStorageMb) {
                            Spacer(modifier = Modifier.height(10.dp))
                            Text("Insufficient internal storage (~484 MB needed).", style = MaterialTheme.typography.bodySmall, color = Crisis)
                        }
                    }
                }
            }

            item {
                Spacer(modifier = Modifier.height(24.dp))
            }
        }
    }
}

@Composable
private fun MetricChip(label: String, value: String, color: Color, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(color.copy(alpha = 0.12f))
            .border(1.dp, color.copy(alpha = 0.25f), RoundedCornerShape(12.dp))
            .padding(horizontal = 10.dp, vertical = 8.dp)
    ) {
        Column {
            Text(label, style = MaterialTheme.typography.labelSmall, color = MutedForeground)
            Text(value, style = MaterialTheme.typography.labelMedium, color = color, fontWeight = FontWeight.Bold)
        }
    }
}
