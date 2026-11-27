package com.devx.ai.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.devx.ai.data.DevxSettings
import com.devx.ai.engine.ActiveRuntimeState
import com.devx.ai.engine.GgufCatalogItem
import com.devx.ai.engine.GgufHeaderResult
import com.devx.ai.engine.GgufParser
import com.devx.ai.engine.LlamaBridge
import com.devx.ai.engine.LocalInferenceClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

@Composable
fun ModelsScreen(
    llamaBridge: LlamaBridge,
    inferenceClient: LocalInferenceClient,
    settings: DevxSettings,
    runtimeState: ActiveRuntimeState,
    onUpdateSettings: (DevxSettings) -> Unit,
    onUpdateRuntime: (ActiveRuntimeState) -> Unit,
    onAudit: (action: String, category: String, detail: String, outcome: String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var ramSnapshot by remember { mutableStateOf(llamaBridge.getMemorySnapshotMb()) }
    var endpointInput by remember { mutableStateOf(settings.localEndpointUrl) }
    var downloadedFiles by remember { mutableStateOf(inferenceClient.listDownloadedGgufFiles()) }
    var ggufReport by remember { mutableStateOf<Pair<String, GgufHeaderResult>?>(null) }
    var statusMsg by remember { mutableStateOf<String?>(null) }

    var pendingDownload by remember { mutableStateOf<GgufCatalogItem?>(null) }
    var activeDownloadId by remember { mutableStateOf<String?>(null) }
    var downloadProgress by remember { mutableIntStateOf(0) }

    val ggufPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            scope.launch(Dispatchers.IO) {
                val res = runCatching {
                    val header = ByteArray(24)
                    val readCount = context.contentResolver.openInputStream(uri)?.use { it.read(header) } ?: 0
                    val sizeBytes = context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length } ?: 0L
                    val name = uri.lastPathSegment?.substringAfterLast('/') ?: "selected.gguf"
                    val parsed = if (readCount == 24) {
                        GgufParser.parseHeader(header, if (sizeBytes > 0) sizeBytes else 500L * 1024 * 1024, settings.contextLength)
                    } else {
                        GgufHeaderResult(valid = false, error = "Could not read 24-byte GGUF header")
                    }
                    name to parsed
                }
                withContext(Dispatchers.Main) {
                    res.onSuccess { pair ->
                        ggufReport = pair
                        statusMsg = if (pair.second.valid) {
                            "Verified GGUF v${pair.second.version}: ${pair.second.tensorCount} tensors"
                        } else {
                            pair.second.error ?: "Invalid GGUF file"
                        }
                        onAudit("gguf_inspect", "models", "Inspected ${pair.first}: valid=${pair.second.valid}", if (pair.second.valid) "ok" else "error")
                    }.onFailure { ex ->
                        statusMsg = "Inspect failed: ${ex.message}"
                    }
                }
            }
        }
    }

    LaunchedEffect(Unit) {
        ramSnapshot = llamaBridge.getMemorySnapshotMb()
        downloadedFiles = inferenceClient.listDownloadedGgufFiles()
    }

    fun startDownload(item: GgufCatalogItem) {
        if (settings.offlineMode) {
            statusMsg = "Offline Airgap Mode is enabled — disable it in Settings to download GGUF models."
            return
        }
        activeDownloadId = item.id
        downloadProgress = 0
        scope.launch {
            val res = inferenceClient.downloadModel(item) { pct ->
                downloadProgress = pct
            }
            activeDownloadId = null
            downloadedFiles = inferenceClient.listDownloadedGgufFiles()
            res.onSuccess { file ->
                statusMsg = "Downloaded ${file.name} (${file.length() / (1024 * 1024)} MB)"
                onAudit("model_download", "models", "Downloaded ${item.name}", "ok")
            }.onFailure { ex ->
                statusMsg = "Download stopped: ${ex.message}"
            }
        }
    }

    val (availMb, totalMb) = ramSnapshot
    val usedMb = (totalMb - availMb).coerceAtLeast(0L)
    val usedFraction = if (totalMb > 0L) (usedMb.toFloat() / totalMb.toFloat()).coerceIn(0f, 1f) else 0f

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(DevxColors.BgCanvas),
        contentPadding = PaddingValues(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // 6GB RAM Live Telemetry Card
        item {
            Card(colors = devxCardColors(), border = devxCardBorder(), shape = DevxCardShape) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Filled.Memory, contentDescription = null, tint = DevxColors.AccentBlueLight, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("On-Device RAM Budget", color = DevxColors.TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                        }
                        TextButton(onClick = { ramSnapshot = llamaBridge.getMemorySnapshotMb() }) {
                            Text("Refresh", color = DevxColors.AccentBlueLight, fontSize = 11.sp)
                        }
                    }

                    LinearProgressIndicator(
                        progress = { usedFraction },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(8.dp)
                            .clip(RoundedCornerShape(4.dp)),
                        color = if (availMb < 1100L) DevxColors.Danger else DevxColors.AccentBlueLight,
                        trackColor = DevxColors.BgElevated
                    )

                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Used: $usedMb MB", color = DevxColors.TextSecondary, fontSize = 11.sp, fontFamily = FontFamily.Monospace)
                        Text("Free: $availMb MB / $totalMb MB", color = if (availMb < 1100L) DevxColors.Danger else DevxColors.Success, fontSize = 11.sp, fontFamily = FontFamily.Monospace)
                    }
                }
            }
        }

        // Local llama-server / Ollama Connector Card
        item {
            Card(colors = devxCardColors(), border = devxCardBorder(highlight = runtimeState.connected), shape = DevxCardShape) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.Link, contentDescription = null, tint = DevxColors.AccentBlueLight, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Local Inference Runtime (Offline)", color = DevxColors.TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    }
                    Text(
                        "Connect a local OpenAI-compatible runtime running on this phone (Termux llama-server at http://127.0.0.1:8080 or Ollama at http://127.0.0.1:11434) for 100% offline chat.",
                        color = DevxColors.TextSecondary,
                        fontSize = 11.sp,
                        lineHeight = 16.sp
                    )
                    OutlinedTextField(
                        value = endpointInput,
                        onValueChange = { endpointInput = it },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        label = { Text("Local Server URL") },
                        colors = devxTextFieldColors(),
                        shape = DevxButtonShape
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = {
                                val cleanUrl = endpointInput.trim()
                                onUpdateSettings(settings.copy(localEndpointUrl = cleanUrl))
                                scope.launch {
                                    statusMsg = "Probing $cleanUrl/v1/models..."
                                    inferenceClient.probeLocalServer(cleanUrl).onSuccess { modelId ->
                                        onUpdateRuntime(
                                            ActiveRuntimeState(
                                                connected = true,
                                                mode = "local_http",
                                                modelName = modelId,
                                                endpointUrl = cleanUrl,
                                                statusMessage = "Connected to $modelId"
                                            )
                                        )
                                        statusMsg = "Connected to local model: $modelId"
                                        onAudit("runtime_connect", "models", "Connected $cleanUrl ($modelId)", "ok")
                                    }.onFailure { ex ->
                                        onUpdateRuntime(ActiveRuntimeState(connected = false, statusMessage = ex.message ?: "Connection failed"))
                                        statusMsg = "Could not connect: ${ex.message}"
                                    }
                                }
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = DevxColors.AccentBlue),
                            shape = DevxButtonShape
                        ) { Text("Connect Local Server", fontSize = 12.sp) }

                        if (runtimeState.connected) {
                            OutlinedButton(
                                onClick = {
                                    onUpdateRuntime(ActiveRuntimeState())
                                    statusMsg = "Disconnected local runtime"
                                },
                                shape = DevxButtonShape,
                                border = devxCardBorder()
                            ) { Text("Unload", color = DevxColors.Danger, fontSize = 12.sp) }
                        }
                    }

                    if (runtimeState.connected) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = DevxColors.Success, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Active: ${runtimeState.modelName} @ ${runtimeState.endpointUrl}", color = DevxColors.Success, fontSize = 11.sp)
                        }
                    }
                }
            }
        }

        // Status Banner
        if (statusMsg != null) {
            item {
                Card(colors = devxCardColors(elevated = true), border = devxCardBorder(highlight = true), shape = DevxCardShape) {
                    Text(statusMsg.orEmpty(), color = DevxColors.AccentBlueLight, fontSize = 12.sp, modifier = Modifier.padding(12.dp))
                }
            }
        }

        // Import & Verify Local GGUF Binary Header
        item {
            Card(colors = devxCardColors(), border = devxCardBorder(), shape = DevxCardShape) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Import & Verify Local .gguf File", color = DevxColors.TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    Text(
                        "Inspects the real binary GGUF magic header, format version, tensor count, and 6GB RAM compatibility budget.",
                        color = DevxColors.TextSecondary,
                        fontSize = 11.sp
                    )
                    OutlinedButton(
                        onClick = { ggufPicker.launch(arrayOf("*/*")) },
                        shape = DevxButtonShape,
                        border = devxCardBorder(highlight = true)
                    ) {
                        Icon(Icons.Filled.Folder, contentDescription = null, tint = DevxColors.AccentBlueLight, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Pick .gguf File from Phone Storage", color = DevxColors.AccentBlueLight, fontSize = 12.sp)
                    }

                    val rep = ggufReport
                    if (rep != null) {
                        val (name, r) = rep
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (r.valid) DevxColors.SuccessBg else DevxColors.DangerBg)
                                .padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(name, color = DevxColors.TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                            if (r.valid) {
                                Text("GGUF v${r.version} · ${r.tensorCount} tensors · ${r.fileSizeMb} MB", color = DevxColors.Success, fontSize = 11.sp, fontFamily = FontFamily.Monospace)
                                Text(r.compatibilityNote, color = DevxColors.TextPrimary, fontSize = 11.sp)
                            } else {
                                Text(r.error ?: "Invalid GGUF binary", color = DevxColors.Danger, fontSize = 11.sp)
                            }
                        }
                    }

                    if (downloadedFiles.isNotEmpty()) {
                        Text("Downloaded GGUF Files (${downloadedFiles.size})", color = DevxColors.TextSecondary, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                        downloadedFiles.forEach { f: File ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    "${f.name} (${f.length() / (1024 * 1024)} MB)",
                                    color = DevxColors.TextPrimary,
                                    fontSize = 11.sp,
                                    fontFamily = FontFamily.Monospace,
                                    modifier = Modifier.weight(1f)
                                )
                                TextButton(onClick = {
                                    scope.launch {
                                        val res = llamaBridge.loadModel(f, settings.contextLength, settings.threads)
                                        statusMsg = res.fold(
                                            onSuccess = { "Verified native GGUF header for ${f.name}" },
                                            onFailure = { it.message ?: "Native llama.cpp loader needs linked llama.cpp weights or Termux llama-server" }
                                        )
                                    }
                                }) { Text("Load", color = DevxColors.AccentBlueLight, fontSize = 11.sp) }
                            }
                        }
                    }
                }
            }
        }

        // Generation Controls (Context, Temperature, Max Tokens, Threads)
        item {
            Card(colors = devxCardColors(), border = devxCardBorder(), shape = DevxCardShape) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Inference Parameters (6GB RAM Safe)", color = DevxColors.TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)

                    Text("Context Length (n_ctx): ${settings.contextLength}", color = DevxColors.TextSecondary, fontSize = 12.sp)
                    Slider(
                        value = settings.contextLength.toFloat(),
                        onValueChange = { onUpdateSettings(settings.copy(contextLength = (it.toInt() / 512) * 512)) },
                        valueRange = 512f..4096f,
                        steps = 6,
                        colors = SliderDefaults.colors(thumbColor = DevxColors.AccentBlueLight, activeTrackColor = DevxColors.AccentBlue)
                    )

                    Text("Temperature: ${String.format(Locale.US, "%.2f", settings.temperature)}", color = DevxColors.TextSecondary, fontSize = 12.sp)
                    Slider(
                        value = settings.temperature,
                        onValueChange = { onUpdateSettings(settings.copy(temperature = it)) },
                        valueRange = 0.0f..1.2f,
                        colors = SliderDefaults.colors(thumbColor = DevxColors.AccentBlueLight, activeTrackColor = DevxColors.AccentBlue)
                    )

                    Text("Max Output Tokens: ${settings.maxTokens} · CPU Threads: ${settings.threads}", color = DevxColors.TextSecondary, fontSize = 12.sp)
                    Slider(
                        value = settings.maxTokens.toFloat(),
                        onValueChange = { onUpdateSettings(settings.copy(maxTokens = (it.toInt() / 128) * 128)) },
                        valueRange = 128f..2048f,
                        steps = 14,
                        colors = SliderDefaults.colors(thumbColor = DevxColors.AccentBlueLight, activeTrackColor = DevxColors.AccentBlue)
                    )
                }
            }
        }

        // Curated 6GB RAM GGUF Catalog
        item {
            Text(
                "Curated 6GB RAM GGUF Model Catalog",
                color = DevxColors.TextPrimary,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(top = 4.dp)
            )
        }

        items(GgufParser.CATALOG, key = { it.id }) { item ->
            val isDownloading = activeDownloadId == item.id
            val alreadyLocal = downloadedFiles.any { it.name == item.fileName }
            Card(colors = devxCardColors(), border = devxCardBorder(), shape = DevxCardShape) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(item.name, color = DevxColors.TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        Text(item.ramTier6Gb, color = DevxColors.Success, fontSize = 11.sp, fontWeight = FontWeight.Medium)
                    }
                    Text(item.description, color = DevxColors.TextSecondary, fontSize = 11.sp)
                    Text(
                        "${item.quantization} · ${item.sizeMb} MB disk · ~${item.estimatedRamMb} MB RAM · ${item.license}",
                        color = DevxColors.TextMuted,
                        fontSize = 10.sp,
                        fontFamily = FontFamily.Monospace
                    )

                    if (isDownloading) {
                        LinearProgressIndicator(
                            progress = { downloadProgress / 100f },
                            modifier = Modifier.fillMaxWidth().height(6.dp),
                            color = DevxColors.AccentBlueLight,
                            trackColor = DevxColors.BgElevated
                        )
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text("Downloading... $downloadProgress%", color = DevxColors.AccentBlueLight, fontSize = 11.sp)
                            TextButton(onClick = { inferenceClient.cancelDownload() }) {
                                Icon(Icons.Filled.Close, contentDescription = null, tint = DevxColors.Danger, modifier = Modifier.size(14.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Cancel", color = DevxColors.Danger, fontSize = 11.sp)
                            }
                        }
                    } else {
                        OutlinedButton(
                            onClick = {
                                if (settings.askBeforeExternalDownload) {
                                    pendingDownload = item
                                } else {
                                    startDownload(item)
                                }
                            },
                            enabled = activeDownloadId == null,
                            shape = DevxButtonShape,
                            border = devxCardBorder(highlight = !alreadyLocal)
                        ) {
                            Icon(Icons.Filled.Download, contentDescription = null, tint = DevxColors.AccentBlueLight, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(if (alreadyLocal) "Re-download GGUF" else "Download GGUF (${item.sizeMb} MB)", color = DevxColors.TextPrimary, fontSize = 12.sp)
                        }
                    }
                }
            }
        }
    }

    // Download Permission Dialog
    val downloadTarget = pendingDownload
    if (downloadTarget != null) {
        val target = downloadTarget
        AlertDialog(
            onDismissRequest = { pendingDownload = null },
            containerColor = DevxColors.BgSurface,
            title = { Text("Approve External Download?", color = DevxColors.TextPrimary) },
            text = {
                Text(
                    "Download ${target.name} (${target.sizeMb} MB) from Hugging Face to app external storage?",
                    color = DevxColors.TextSecondary
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        pendingDownload = null
                        startDownload(target)
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = DevxColors.AccentBlue)
                ) { Text("Download") }
            },
            dismissButton = {
                TextButton(onClick = { pendingDownload = null }) { Text("Cancel", color = DevxColors.TextSecondary) }
            }
        )
    }
}
