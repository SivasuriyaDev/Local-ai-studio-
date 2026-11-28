package com.devx.ai.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Folder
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

    var nativeEngineReady by remember { mutableStateOf(false) }
    var ramSnapshot by remember { mutableStateOf(0L to 0L) }
    var endpointInput by remember { mutableStateOf(settings.localEndpointUrl) }
    var downloadedFiles by remember { mutableStateOf<List<File>>(emptyList()) }
    var ggufReport by remember { mutableStateOf<Triple<String, Uri, GgufHeaderResult>?>(null) }
    var statusMsg by remember { mutableStateOf<String?>(null) }
    var isLoadingModel by remember { mutableStateOf(false) }
    var isTestingModel by remember { mutableStateOf(false) }
    var testOutput by remember { mutableStateOf<String?>(null) }
    var showServerSection by remember { mutableStateOf(false) }
    var showAdvanced by remember { mutableStateOf(false) }

    var pendingDownload by remember { mutableStateOf<GgufCatalogItem?>(null) }
    var activeDownloadId by remember { mutableStateOf<String?>(null) }
    var downloadProgress by remember { mutableIntStateOf(0) }

    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) {
            val engineOk = runCatching { llamaBridge.isNativeEngineAvailable() }.getOrDefault(false)
            val ram = runCatching { llamaBridge.getMemorySnapshotMb() }.getOrDefault(0L to 0L)
            val files = runCatching { inferenceClient.listDownloadedGgufFiles() }.getOrDefault(emptyList())
            withContext(Dispatchers.Main) {
                nativeEngineReady = engineOk
                ramSnapshot = ram
                downloadedFiles = files
            }
        }
    }

    fun loadNativeFile(file: File) {
        scope.launch {
            isLoadingModel = true
            testOutput = null
            statusMsg = "Loading ${file.name}..."
            val res = llamaBridge.loadModel(file, settings.contextLength, settings.threads)
            isLoadingModel = false
            ramSnapshot = llamaBridge.getMemorySnapshotMb()
            res.onSuccess { modelName ->
                onUpdateSettings(settings.copy(lastGgufPath = file.absolutePath))
                onUpdateRuntime(
                    ActiveRuntimeState(
                        connected = true,
                        mode = "native_gguf",
                        modelName = modelName,
                        endpointUrl = file.absolutePath,
                        estimatedRamMb = ((file.length() / (1024 * 1024)) * 1.35).toInt() + 250,
                        statusMessage = "Running offline on-device"
                    )
                )
                statusMsg = "Loaded $modelName — tap 'Test AI' to verify live response."
                onAudit("native_gguf_load", "models", "Loaded $modelName", "ok")
            }.onFailure { ex ->
                statusMsg = ex.message ?: "Failed to load model"
                onAudit("native_gguf_load", "models", "Load failed: ${ex.message}", "error")
            }
        }
    }

    fun runQuickAiTest() {
        if (!runtimeState.connected || isTestingModel) return
        scope.launch {
            isTestingModel = true
            testOutput = "Testing model response..."
            var lastSpeed = 0f
            val res = if (runtimeState.mode == "native_gguf") {
                llamaBridge.quickSelfTest { partial, tok, tps ->
                    lastSpeed = tps
                    scope.launch(Dispatchers.Main) {
                        testOutput = "$partial\n($tok tokens · ${String.format(Locale.US, "%.1f", tps)} tok/s)"
                    }
                }
            } else {
                inferenceClient.chatCompletionStream(
                    endpointUrl = runtimeState.endpointUrl,
                    modelName = runtimeState.modelName,
                    messages = listOf(
                        com.devx.ai.engine.ChatTurn("system", "Reply concisely."),
                        com.devx.ai.engine.ChatTurn("user", "Reply with: DEVX AI local server is working!")
                    ),
                    temperature = 0.2f,
                    maxTokens = 48,
                    onProgress = { partial, tok, tps ->
                        lastSpeed = tps
                        scope.launch(Dispatchers.Main) {
                            testOutput = "$partial\n($tok tokens · ${String.format(Locale.US, "%.1f", tps)} tok/s)"
                        }
                    }
                )
            }
            isTestingModel = false
            res.onSuccess { reply ->
                testOutput = "OK (${String.format(Locale.US, "%.1f", lastSpeed)} tok/s): $reply"
            }.onFailure { ex ->
                testOutput = "FAILED: ${ex.message ?: "Unknown inference error"}"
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
                        GgufHeaderResult(valid = false, error = "Invalid GGUF file")
                    }
                    Triple(name, uri, parsed)
                }
                withContext(Dispatchers.Main) {
                    res.onSuccess { triple ->
                        ggufReport = triple
                        statusMsg = if (triple.third.valid) "Valid GGUF — tap Load Now below." else (triple.third.error ?: "Invalid GGUF")
                    }.onFailure { ex ->
                        statusMsg = "Inspect failed: ${ex.message}"
                    }
                }
            }
        }
    }

    fun startDownload(item: GgufCatalogItem) {
        if (settings.offlineMode) {
            statusMsg = "Disable Offline Mode in Tools to download models."
            return
        }
        activeDownloadId = item.id
        downloadProgress = 0
        scope.launch {
            val res = inferenceClient.downloadModel(item) { pct -> downloadProgress = pct }
            activeDownloadId = null
            downloadedFiles = withContext(Dispatchers.IO) { inferenceClient.listDownloadedGgufFiles() }
            res.onSuccess { file ->
                onAudit("model_download", "models", "Downloaded ${item.name}", "ok")
                if (nativeEngineReady) {
                    loadNativeFile(file)
                } else {
                    statusMsg = "Downloaded ${file.name}"
                }
            }.onFailure { ex ->
                statusMsg = "Download stopped: ${ex.message}"
            }
        }
    }

    val (availMb, totalMb) = ramSnapshot

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(DevxColors.BgCanvas),
        contentPadding = PaddingValues(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Active AI Status + Live Test AI Card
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
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                if (runtimeState.connected) runtimeState.modelName else "Offline AI Models",
                                color = DevxColors.TextPrimary,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                if (runtimeState.connected) {
                                    "Connected · Free RAM ${availMb}MB / ${totalMb}MB"
                                } else {
                                    "Download a model below & tap Load · Free RAM ${availMb}MB"
                                },
                                color = if (runtimeState.connected) DevxColors.Success else DevxColors.TextSecondary,
                                fontSize = 12.sp
                            )
                        }
                        if (runtimeState.connected) {
                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                TextButton(
                                    onClick = { runQuickAiTest() },
                                    enabled = !isTestingModel
                                ) {
                                    Text(if (isTestingModel) "Testing..." else "Test AI", color = DevxColors.AccentBlueLight, fontSize = 12.sp)
                                }
                                TextButton(onClick = {
                                    scope.launch {
                                        llamaBridge.unloadModel()
                                        onUpdateRuntime(ActiveRuntimeState())
                                        ramSnapshot = llamaBridge.getMemorySnapshotMb()
                                        testOutput = null
                                        statusMsg = "Model unloaded"
                                    }
                                }) { Text("Unload", color = DevxColors.Danger, fontSize = 12.sp) }
                            }
                        }
                    }

                    if (statusMsg != null) {
                        Text(statusMsg.orEmpty(), color = DevxColors.AccentBlueLight, fontSize = 12.sp)
                    }
                    if (testOutput != null) {
                        Text(
                            testOutput.orEmpty(),
                            color = if (testOutput.orEmpty().startsWith("FAILED")) DevxColors.Danger else DevxColors.Success,
                            fontSize = 12.sp,
                            fontFamily = FontFamily.Monospace
                        )
                    }
                }
            }
        }

        // Import Local GGUF + Ready Files
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = { ggufPicker.launch(arrayOf("*/*")) },
                    modifier = Modifier.fillMaxWidth(),
                    shape = DevxButtonShape,
                    border = devxCardBorder()
                ) {
                    Icon(Icons.Filled.Folder, contentDescription = null, tint = DevxColors.AccentBlueLight, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Import .gguf from Phone Storage", color = DevxColors.TextPrimary, fontSize = 13.sp)
                }

                val rep = ggufReport
                if (rep != null) {
                    val (name, uri, r) = rep
                    Card(colors = devxCardColors(elevated = true), border = devxCardBorder(highlight = r.valid), shape = DevxCardShape) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(name, color = DevxColors.TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                            if (r.valid) {
                                Button(
                                    onClick = {
                                        scope.launch {
                                            isLoadingModel = true
                                            statusMsg = "Importing $name..."
                                            val imported = inferenceClient.importUriToModelsDir(uri, name)
                                            imported.onSuccess { f ->
                                                downloadedFiles = withContext(Dispatchers.IO) { inferenceClient.listDownloadedGgufFiles() }
                                                ggufReport = null
                                                loadNativeFile(f)
                                            }.onFailure { ex ->
                                                isLoadingModel = false
                                                statusMsg = "Import failed: ${ex.message}"
                                            }
                                        }
                                    },
                                    enabled = !isLoadingModel,
                                    colors = ButtonDefaults.buttonColors(containerColor = DevxColors.AccentBlue),
                                    shape = DevxButtonShape
                                ) { Text(if (isLoadingModel) "Loading..." else "Import & Load Now", fontSize = 12.sp) }
                            } else {
                                Text(r.error ?: "Invalid GGUF", color = DevxColors.Danger, fontSize = 12.sp)
                            }
                        }
                    }
                }

                downloadedFiles.forEach { f ->
                    val isActive = runtimeState.connected && runtimeState.mode == "native_gguf" && runtimeState.modelName == f.name
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(DevxCardShape)
                            .background(DevxColors.BgSurface)
                            .border(1.dp, if (isActive) DevxColors.Success else DevxColors.Border, DevxCardShape)
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                            if (isActive) {
                                Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = DevxColors.Success, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(8.dp))
                            }
                            Column {
                                Text(f.name, color = DevxColors.TextPrimary, fontSize = 12.sp, fontFamily = FontFamily.Monospace)
                                Text("${f.length() / (1024 * 1024)} MB", color = DevxColors.TextSecondary, fontSize = 11.sp)
                            }
                        }
                        Button(
                            onClick = { loadNativeFile(f) },
                            enabled = !isLoadingModel,
                            colors = ButtonDefaults.buttonColors(containerColor = if (isActive) DevxColors.BgElevated else DevxColors.AccentBlue),
                            shape = DevxButtonShape,
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)
                        ) {
                            Text(if (isActive) "Active" else if (isLoadingModel) "..." else "Load", fontSize = 12.sp)
                        }
                    }
                }
            }
        }

        // Recommended 6GB RAM Models
        items(GgufParser.CATALOG, key = { it.id }) { item ->
            val isDownloading = activeDownloadId == item.id
            val localFile = downloadedFiles.firstOrNull { it.name == item.fileName }
            Card(colors = devxCardColors(), border = devxCardBorder(), shape = DevxCardShape) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(item.name, color = DevxColors.TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                        Text("${item.sizeMb} MB", color = DevxColors.AccentBlueLight, fontSize = 12.sp, fontFamily = FontFamily.Monospace)
                    }
                    Text(item.description, color = DevxColors.TextSecondary, fontSize = 12.sp)

                    if (isDownloading) {
                        LinearProgressIndicator(
                            progress = { downloadProgress / 100f },
                            modifier = Modifier.fillMaxWidth().height(6.dp),
                            color = DevxColors.AccentBlueLight,
                            trackColor = DevxColors.BgElevated
                        )
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text("Downloading $downloadProgress%", color = DevxColors.AccentBlueLight, fontSize = 12.sp)
                            TextButton(onClick = { inferenceClient.cancelDownload() }) {
                                Icon(Icons.Filled.Close, contentDescription = null, tint = DevxColors.Danger, modifier = Modifier.size(14.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Cancel", color = DevxColors.Danger, fontSize = 12.sp)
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
                                    Text("Load", fontSize = 12.sp)
                                }
                            } else {
                                Button(
                                    onClick = {
                                        if (settings.askBeforeExternalDownload) pendingDownload = item else startDownload(item)
                                    },
                                    enabled = activeDownloadId == null,
                                    colors = ButtonDefaults.buttonColors(containerColor = DevxColors.AccentBlue),
                                    shape = DevxButtonShape
                                ) {
                                    Icon(Icons.Filled.Download, contentDescription = null, modifier = Modifier.size(15.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Download & Load", fontSize = 12.sp)
                                }
                            }
                        }
                    }
                }
            }
        }

        // Collapsible Local Server (Termux / Ollama / PC)
        item {
            Card(colors = devxCardColors(), border = devxCardBorder(), shape = DevxCardShape) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { showServerSection = !showServerSection },
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Connect Local Server (Ollama / Termux)", color = DevxColors.TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                        Icon(
                            if (showServerSection) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                            contentDescription = null,
                            tint = DevxColors.TextSecondary
                        )
                    }

                    if (showServerSection) {
                        OutlinedTextField(
                            value = endpointInput,
                            onValueChange = { endpointInput = it },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true,
                            placeholder = { Text("http://127.0.0.1:11434") },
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
                                        statusMsg = "Connecting..."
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
                                            statusMsg = "Connected: $modelId"
                                        }.onFailure { ex ->
                                            statusMsg = ex.message ?: "Connection failed"
                                        }
                                    }
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = DevxColors.AccentBlue),
                                shape = DevxButtonShape
                            ) { Text("Connect", fontSize = 12.sp) }

                            OutlinedButton(
                                onClick = {
                                    scope.launch {
                                        statusMsg = "Auto-detecting..."
                                        inferenceClient.autoDetectLocalServer().onSuccess { (url, modelId) ->
                                            endpointInput = url
                                            onUpdateSettings(settings.copy(localEndpointUrl = url))
                                            onUpdateRuntime(
                                                ActiveRuntimeState(
                                                    connected = true,
                                                    mode = "local_http",
                                                    modelName = modelId,
                                                    endpointUrl = url,
                                                    statusMessage = "Connected to $modelId"
                                                )
                                            )
                                            statusMsg = "Connected: $modelId ($url)"
                                        }.onFailure { ex ->
                                            statusMsg = ex.message ?: "No local server found"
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
        }

        // Collapsible Advanced Sliders
        item {
            Card(colors = devxCardColors(), border = devxCardBorder(), shape = DevxCardShape) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { showAdvanced = !showAdvanced },
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Model Settings", color = DevxColors.TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                        Icon(
                            if (showAdvanced) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                            contentDescription = null,
                            tint = DevxColors.TextSecondary
                        )
                    }

                    if (showAdvanced) {
                        Text("Context: ${settings.contextLength}", color = DevxColors.TextSecondary, fontSize = 12.sp)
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

                        Text("Max Tokens: ${settings.maxTokens}", color = DevxColors.TextSecondary, fontSize = 12.sp)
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
    }

    val downloadTarget = pendingDownload
    if (downloadTarget != null) {
        val target = downloadTarget
        AlertDialog(
            onDismissRequest = { pendingDownload = null },
            containerColor = DevxColors.BgSurface,
            title = { Text("Download ${target.name}?", color = DevxColors.TextPrimary) },
            text = { Text("${target.sizeMb} MB from Hugging Face. Auto-loads for offline chat.", color = DevxColors.TextSecondary) },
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
