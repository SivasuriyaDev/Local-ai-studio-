package com.devx.ai.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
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

    val nativeEngineReady = remember { llamaBridge.isNativeEngineAvailable() }
    var ramSnapshot by remember { mutableStateOf(llamaBridge.getMemorySnapshotMb()) }
    var endpointInput by remember { mutableStateOf(settings.localEndpointUrl) }
    var downloadedFiles by remember { mutableStateOf(inferenceClient.listDownloadedGgufFiles()) }
    var ggufReport by remember { mutableStateOf<Triple<String, Uri, GgufHeaderResult>?>(null) }
    var statusMsg by remember { mutableStateOf<String?>(null) }
    var isLoadingModel by remember { mutableStateOf(false) }

    var pendingDownload by remember { mutableStateOf<GgufCatalogItem?>(null) }
    var activeDownloadId by remember { mutableStateOf<String?>(null) }
    var downloadProgress by remember { mutableIntStateOf(0) }

    fun loadNativeFile(file: File) {
        scope.launch {
            isLoadingModel = true
            statusMsg = "Loading ${file.name} into built-in llama.cpp ARM64 engine..."
            val res = llamaBridge.loadModel(file, settings.contextLength, settings.threads)
            isLoadingModel = false
            ramSnapshot = llamaBridge.getMemorySnapshotMb()
            res.onSuccess { modelName ->
                onUpdateRuntime(
                    ActiveRuntimeState(
                        connected = true,
                        mode = "native_gguf",
                        modelName = modelName,
                        endpointUrl = file.absolutePath,
                        estimatedRamMb = ((file.length() / (1024 * 1024)) * 1.35).toInt() + 250,
                        statusMessage = "Loaded natively in llama.cpp (100% offline)"
                    )
                )
                statusMsg = "Model connected & ready for offline chat: $modelName"
                onAudit("native_gguf_load", "models", "Loaded $modelName in built-in llama.cpp", "ok")
            }.onFailure { ex ->
                statusMsg = ex.message ?: "Failed to load GGUF model"
                onAudit("native_gguf_load", "models", "Load failed: ${ex.message}", "error")
            }
        }
    }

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
                    Triple(name, uri, parsed)
                }
                withContext(Dispatchers.Main) {
                    res.onSuccess { triple ->
                        ggufReport = triple
                        statusMsg = if (triple.third.valid) {
                            "Verified GGUF v${triple.third.version} (${triple.third.tensorCount} tensors). Tap 'Import & Load Now' below."
                        } else {
                            triple.third.error ?: "Invalid GGUF file"
                        }
                        onAudit("gguf_inspect", "models", "Inspected ${triple.first}: valid=${triple.third.valid}", if (triple.third.valid) "ok" else "error")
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
                statusMsg = "Downloaded ${file.name} (${file.length() / (1024 * 1024)} MB). Loading into llama.cpp..."
                onAudit("model_download", "models", "Downloaded ${item.name}", "ok")
                if (nativeEngineReady) {
                    loadNativeFile(file)
                }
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
        // Active Connection Banner + RAM Budget
        item {
            Card(
                colors = devxCardColors(),
                border = devxCardBorder(highlight = runtimeState.connected),
                shape = DevxCardShape
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Filled.Memory, contentDescription = null, tint = DevxColors.AccentBlueLight, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Column {
                                Text("Built-In llama.cpp Engine & RAM", color = DevxColors.TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                                Text(
                                    if (nativeEngineReady) "Native ARM64 llama.cpp ready (no external server needed)"
                                    else "Rebuild APK with CI workflow to bundle native llama.cpp",
                                    color = if (nativeEngineReady) DevxColors.Success else DevxColors.Warning,
                                    fontSize = 11.sp
                                )
                            }
                        }
                        TextButton(onClick = { ramSnapshot = llamaBridge.getMemorySnapshotMb() }) {
                            Text("Refresh", color = DevxColors.AccentBlueLight, fontSize = 11.sp)
                        }
                    }

                    if (runtimeState.connected) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(DevxColors.SuccessBg)
                                .padding(10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                                Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = DevxColors.Success, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Column {
                                    Text("Connected: ${runtimeState.modelName}", color = DevxColors.Success, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                    Text(
                                        if (runtimeState.mode == "native_gguf") "Mode: Built-In Offline GGUF" else "Mode: Local HTTP (${runtimeState.endpointUrl})",
                                        color = DevxColors.TextSecondary,
                                        fontSize = 10.sp
                                    )
                                }
                            }
                            TextButton(onClick = {
                                scope.launch {
                                    llamaBridge.unloadModel()
                                    onUpdateRuntime(ActiveRuntimeState())
                                    ramSnapshot = llamaBridge.getMemorySnapshotMb()
                                    statusMsg = "Unloaded model & freed RAM"
                                }
                            }) { Text("Unload", color = DevxColors.Danger, fontSize = 11.sp) }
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

        // Status Banner
        if (statusMsg != null) {
            item {
                Card(colors = devxCardColors(elevated = true), border = devxCardBorder(highlight = true), shape = DevxCardShape) {
                    Text(statusMsg.orEmpty(), color = DevxColors.AccentBlueLight, fontSize = 12.sp, modifier = Modifier.padding(12.dp))
                }
            }
        }

        // Downloaded & On-Device GGUF Models (Direct Load!)
        item {
            Card(colors = devxCardColors(), border = devxCardBorder(), shape = DevxCardShape) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("On-Device Offline GGUF Models", color = DevxColors.TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    Text(
                        "Download any Q4_K_M model below or import a .gguf file from phone storage. Tap Load to run 100% offline directly inside DEVX AI — zero Termux or server needed.",
                        color = DevxColors.TextSecondary,
                        fontSize = 11.sp,
                        lineHeight = 16.sp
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
                        val (name, uri, r) = rep
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (r.valid) DevxColors.SuccessBg else DevxColors.DangerBg)
                                .padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(name, color = DevxColors.TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                            if (r.valid) {
                                Text("GGUF v${r.version} · ${r.tensorCount} tensors · ${r.fileSizeMb} MB", color = DevxColors.Success, fontSize = 11.sp, fontFamily = FontFamily.Monospace)
                                Text(r.compatibilityNote, color = DevxColors.TextPrimary, fontSize = 11.sp)
                                Button(
                                    onClick = {
                                        scope.launch {
                                            isLoadingModel = true
                                            statusMsg = "Importing $name into app storage..."
                                            val imported = inferenceClient.importUriToModelsDir(uri, name)
                                            imported.onSuccess { localFile ->
                                                downloadedFiles = inferenceClient.listDownloadedGgufFiles()
                                                ggufReport = null
                                                loadNativeFile(localFile)
                                            }.onFailure { ex ->
                                                isLoadingModel = false
                                                statusMsg = "Import failed: ${ex.message}"
                                            }
                                        }
                                    },
                                    enabled = !isLoadingModel,
                                    colors = ButtonDefaults.buttonColors(containerColor = DevxColors.AccentBlue),
                                    shape = DevxButtonShape
                                ) {
                                    Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text(if (isLoadingModel) "Importing & Loading..." else "Import & Load Now", fontSize = 12.sp)
                                }
                            } else {
                                Text(r.error ?: "Invalid GGUF binary", color = DevxColors.Danger, fontSize = 11.sp)
                            }
                        }
                    }

                    if (downloadedFiles.isNotEmpty()) {
                        Text("Ready on Phone (${downloadedFiles.size})", color = DevxColors.Success, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                        downloadedFiles.forEach { f: File ->
                            val isActive = runtimeState.connected && runtimeState.mode == "native_gguf" && runtimeState.modelName == f.name
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(DevxColors.BgCanvas)
                                    .border(1.dp, if (isActive) DevxColors.Success else DevxColors.Border, RoundedCornerShape(8.dp))
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(f.name, color = DevxColors.TextPrimary, fontSize = 11.sp, fontFamily = FontFamily.Monospace)
                                    Text("${f.length() / (1024 * 1024)} MB on disk", color = DevxColors.TextMuted, fontSize = 10.sp)
                                }
                                Button(
                                    onClick = { loadNativeFile(f) },
                                    enabled = !isLoadingModel,
                                    colors = ButtonDefaults.buttonColors(containerColor = if (isActive) DevxColors.BgElevated else DevxColors.AccentBlue),
                                    shape = DevxButtonShape,
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                                ) {
                                    Text(if (isActive) "Loaded" else if (isLoadingModel) "..." else "Load", fontSize = 11.sp)
                                }
                            }
                        }
                    }
                }
            }
        }

        // Curated 6GB RAM GGUF Catalog (Direct Download + Auto-Load)
        item {
            Text(
                "Download Quantized GGUF Models (6GB RAM Safe)",
                color = DevxColors.TextPrimary,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(top = 4.dp)
            )
        }

        items(GgufParser.CATALOG, key = { it.id }) { item ->
            val isDownloading = activeDownloadId == item.id
            val localFile = downloadedFiles.firstOrNull { it.name == item.fileName }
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
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (localFile != null) {
                                Button(
                                    onClick = { loadNativeFile(localFile) },
                                    enabled = !isLoadingModel,
                                    colors = ButtonDefaults.buttonColors(containerColor = DevxColors.AccentBlue),
                                    shape = DevxButtonShape
                                ) {
                                    Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(15.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Load Model", fontSize = 12.sp)
                                }
                            }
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
                                border = devxCardBorder(highlight = localFile == null)
                            ) {
                                Icon(Icons.Filled.Download, contentDescription = null, tint = DevxColors.AccentBlueLight, modifier = Modifier.size(15.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(if (localFile != null) "Re-download" else "Download (${item.sizeMb} MB)", color = DevxColors.TextPrimary, fontSize = 12.sp)
                            }
                        }
                    }
                }
            }
        }

        // Optional Local HTTP Server Connector (Termux llama-server / Ollama / PC LAN)
        item {
            Card(colors = devxCardColors(), border = devxCardBorder(), shape = DevxCardShape) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.Link, contentDescription = null, tint = DevxColors.AccentBlueLight, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Optional: External Local Server (Termux / Ollama / PC)", color = DevxColors.TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    }
                    Text(
                        "Only needed if you run llama-server in Termux or Ollama/LM Studio on your Wi-Fi PC. Supports OpenAI /v1/models and Ollama /api/tags.",
                        color = DevxColors.TextSecondary,
                        fontSize = 11.sp,
                        lineHeight = 16.sp
                    )
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        listOf(
                            "Termux :8080" to "http://127.0.0.1:8080",
                            "Ollama :11434" to "http://127.0.0.1:11434",
                            "LM Studio :1234" to "http://127.0.0.1:1234"
                        ).forEach { (label, url) ->
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(DevxColors.BgElevated)
                                    .clickable { endpointInput = url }
                                    .padding(horizontal = 10.dp, vertical = 6.dp)
                            ) {
                                Text(label, color = DevxColors.AccentBlueLight, fontSize = 11.sp)
                            }
                        }
                    }

                    OutlinedTextField(
                        value = endpointInput,
                        onValueChange = { endpointInput = it },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        label = { Text("Server URL (e.g. http://192.168.1.5:11434)") },
                        colors = devxTextFieldColors(),
                        shape = DevxButtonShape
                    )

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = {
                                val cleanUrl = inferenceClient.normalizeUrl(endpointInput)
                                endpointInput = cleanUrl
                                onUpdateSettings(settings.copy(localEndpointUrl = cleanUrl))
                                scope.launch {
                                    statusMsg = "Probing $cleanUrl..."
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
                                        statusMsg = "Connected to server model: $modelId"
                                        onAudit("runtime_connect", "models", "Connected $cleanUrl ($modelId)", "ok")
                                    }.onFailure { ex ->
                                        statusMsg = ex.message ?: "Connection failed"
                                    }
                                }
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = DevxColors.AccentBlue),
                            shape = DevxButtonShape
                        ) { Text("Connect URL", fontSize = 12.sp) }

                        OutlinedButton(
                            onClick = {
                                scope.launch {
                                    statusMsg = "Scanning localhost ports 8080, 11434, 1234..."
                                    inferenceClient.autoDetectLocalServer().onSuccess { (foundUrl, modelId) ->
                                        endpointInput = foundUrl
                                        onUpdateSettings(settings.copy(localEndpointUrl = foundUrl))
                                        onUpdateRuntime(
                                            ActiveRuntimeState(
                                                connected = true,
                                                mode = "local_http",
                                                modelName = modelId,
                                                endpointUrl = foundUrl,
                                                statusMessage = "Auto-connected to $modelId"
                                            )
                                        )
                                        statusMsg = "Auto-detected $modelId at $foundUrl"
                                    }.onFailure { ex ->
                                        statusMsg = ex.message ?: "No local server detected"
                                    }
                                }
                            },
                            shape = DevxButtonShape,
                            border = devxCardBorder()
                        ) {
                            Icon(Icons.Filled.Search, contentDescription = null, tint = DevxColors.AccentBlueLight, modifier = Modifier.size(14.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Auto-Detect", color = DevxColors.TextPrimary, fontSize = 12.sp)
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
                        valueRange = 128f..1024f,
                        steps = 6,
                        colors = SliderDefaults.colors(thumbColor = DevxColors.AccentBlueLight, activeTrackColor = DevxColors.AccentBlue)
                    )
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
                    "Download ${target.name} (${target.sizeMb} MB) from Hugging Face to phone storage? It will auto-load for 100% offline chat.",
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
                ) { Text("Download & Load") }
            },
            dismissButton = {
                TextButton(onClick = { pendingDownload = null }) { Text("Cancel", color = DevxColors.TextSecondary) }
            }
        )
    }
}
