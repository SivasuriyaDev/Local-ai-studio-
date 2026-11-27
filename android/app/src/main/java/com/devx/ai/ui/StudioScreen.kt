package com.devx.ai.ui

import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import android.webkit.ConsoleMessage
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.InsertDriveFile
import androidx.compose.material.icons.filled.OpenInBrowser
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.devx.ai.data.DevxSettings
import com.devx.ai.engine.ActiveRuntimeState
import com.devx.ai.engine.ChatTurn
import com.devx.ai.engine.LlamaBridge
import com.devx.ai.engine.LocalInferenceClient
import com.devx.ai.preview.LocalPreviewServer
import com.devx.ai.workflow.AndroidWorkflowGenerator
import com.devx.ai.workspace.AgentActivityEvent
import com.devx.ai.workspace.LiveBuildResult
import com.devx.ai.workspace.WorkspaceManager
import com.devx.ai.workspace.WorkspaceProject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun StudioScreen(
    workspaceManager: WorkspaceManager,
    localPreviewServer: LocalPreviewServer,
    llamaBridge: LlamaBridge,
    inferenceClient: LocalInferenceClient,
    runtimeState: ActiveRuntimeState,
    settings: DevxSettings,
    activeTab: String,
    onChangeTab: (String) -> Unit,
    selectedProjectId: String,
    projects: List<WorkspaceProject>,
    onSelectProject: (String) -> Unit,
    onProjectsChanged: () -> Unit,
    onAudit: (action: String, category: String, detail: String, outcome: String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current

    var projectDropdownOpen by remember { mutableStateOf(false) }
    var showNewProjectDialog by remember { mutableStateOf(false) }
    var newProjectName by remember { mutableStateOf("") }
    var newProjectPrompt by remember { mutableStateOf("") }
    var showApkDialog by remember { mutableStateOf(false) }

    // Live AI Studio Build Stream state (Thought + Live Actions + Edited Files)
    var agentPrompt by remember { mutableStateOf("") }
    var isBuilding by remember { mutableStateOf(false) }
    var currentPromptTitle by remember { mutableStateOf("") }
    var liveEvents by remember { mutableStateOf<List<AgentActivityEvent>>(emptyList()) }
    var lastBuildResult by remember { mutableStateOf<LiveBuildResult?>(null) }
    var thoughtExpanded by remember { mutableStateOf(true) }
    var statusBanner by remember { mutableStateOf<String?>(null) }

    // Local Server Preview state (strictly scoped by /p/<projectId>/<entry>)
    var previewVersion by remember { mutableIntStateOf(1) }
    var previewEntryPath by remember { mutableStateOf<String?>(null) }
    var previewHtml by remember { mutableStateOf("") }
    var previewServerUrl by remember { mutableStateOf("") }
    var showConsole by remember { mutableStateOf(false) }
    var consoleLogs by remember { mutableStateOf<List<String>>(emptyList()) }

    // Code editor state
    var projectFiles by remember { mutableStateOf<List<String>>(emptyList()) }
    var selectedFilePath by remember { mutableStateOf<String?>(null) }
    var editorContent by remember { mutableStateOf("") }
    var editorDirty by remember { mutableStateOf(false) }
    var showNewFileDialog by remember { mutableStateOf(false) }
    var newFilePath by remember { mutableStateOf("") }
    var pendingDeleteFile by remember { mutableStateOf<String?>(null) }
    var workflowYaml by remember { mutableStateOf("") }

    fun openFileInCodeTab(projId: String, relPath: String) {
        scope.launch {
            val content = withContext(Dispatchers.IO) { workspaceManager.readFile(projId, relPath) }
            selectedFilePath = relPath
            editorContent = content
            editorDirty = false
            onChangeTab("code")
        }
    }

    fun refreshProjectWorkspace(projId: String) {
        if (projId.isBlank()) return
        scope.launch {
            val loaded = withContext(Dispatchers.IO) {
                val dir = workspaceManager.projectDir(projId)
                val files = runCatching { workspaceManager.listRelativeFiles(dir) }.getOrDefault(emptyList())
                val (entry, html) = runCatching { workspaceManager.findPreviewHtml(projId) }.getOrDefault(null to "")
                if (!localPreviewServer.isRunning()) {
                    runCatching { localPreviewServer.startBlocking(4173) }
                }
                val wf = runCatching { workspaceManager.readFile(projId, ".github/workflows/build-android-apk.yml") }.getOrDefault("")
                val currentPath = selectedFilePath
                val nextFile = if (currentPath != null && currentPath in files) {
                    currentPath
                } else {
                    files.firstOrNull { it == "preview/index.html" }
                        ?: files.firstOrNull { it.endsWith(".kt") }
                        ?: files.firstOrNull()
                }
                val fileText = if (nextFile != null) {
                    runCatching { workspaceManager.readFile(projId, nextFile) }.getOrDefault("")
                } else ""
                Triple(Triple(files, entry, html), Triple(wf, nextFile, fileText), localPreviewServer.isRunning())
            }

            val (filesTriple, wfTriple, serverUp) = loaded
            projectFiles = filesTriple.first
            previewEntryPath = filesTriple.second
            previewHtml = filesTriple.third
            val nextVersion = previewVersion + 1
            previewVersion = nextVersion
            previewServerUrl = if (serverUp && filesTriple.second != null) {
                localPreviewServer.getProjectPreviewUrl(projId, filesTriple.second, nextVersion)
            } else ""
            workflowYaml = wfTriple.first
            if (selectedFilePath != wfTriple.second || !editorDirty) {
                selectedFilePath = wfTriple.second
                editorContent = wfTriple.third
                editorDirty = false
            }
        }
    }

    fun runLiveBuild(promptInput: String) {
        val cleanPrompt = promptInput.trim()
        if (cleanPrompt.isEmpty() || isBuilding) return
        agentPrompt = ""
        isBuilding = true
        currentPromptTitle = cleanPrompt
        liveEvents = listOf(
            AgentActivityEvent(
                kind = "thought",
                title = "Thinking about \"$cleanPrompt\"...",
                detail = "Analyzing app features, UI layout, local preview HTML, and Android APK files.",
                status = "running"
            )
        )
        lastBuildResult = null
        thoughtExpanded = true

        scope.launch {
            var llmGeneratedHtml: String? = null
            var llmModelUsed: String? = null

            // If user connected a local LLM (built-in GGUF or Ollama/Termux), actually synthesize custom UI HTML!
            if (runtimeState.connected && (runtimeState.mode == "native_gguf" || runtimeState.mode == "local_http")) {
                liveEvents = liveEvents + AgentActivityEvent(
                    kind = "exec",
                    title = "Synthesizing custom UI via ${runtimeState.modelName}",
                    detail = "Generating interactive single-file HTML/CSS/JS tailored to your prompt...",
                    status = "running"
                )
                val genPrompt = listOf(
                    ChatTurn(
                        "system",
                        "You are an expert mobile UI developer. Output ONLY a single complete, working, dark-theme mobile HTML5 app starting with <!doctype html> and ending with </html> with inline CSS and JavaScript. No markdown explanations."
                    ),
                    ChatTurn("user", "Build a complete interactive mobile app for: $cleanPrompt")
                )
                val llmRes = if (runtimeState.mode == "native_gguf") {
                    llamaBridge.generate(genPrompt, temperature = 0.25f, maxTokens = 900)
                } else {
                    inferenceClient.chatCompletion(runtimeState.endpointUrl, runtimeState.modelName, genPrompt, temperature = 0.25f, maxTokens = 900)
                }
                val raw = llmRes.getOrNull().orEmpty()
                val extracted = extractHtmlBlock(raw)
                if (!extracted.isNullOrBlank()) {
                    llmGeneratedHtml = extracted
                    llmModelUsed = runtimeState.modelName
                }
            }

            liveEvents = emptyList()
            val result = workspaceManager.executeLiveBuild(
                prompt = cleanPrompt,
                customPreviewHtml = llmGeneratedHtml,
                usedLocalLlmModel = llmModelUsed,
                onEvent = { ev ->
                    withContext(Dispatchers.Main) {
                        liveEvents = liveEvents + ev
                    }
                    delay(90)
                }
            )

            // Guarantee preview server is bound and load the exact newly created project URL before switching
            withContext(Dispatchers.IO) {
                if (!localPreviewServer.isRunning()) {
                    runCatching { localPreviewServer.startBlocking(4173) }
                }
            }

            lastBuildResult = result
            isBuilding = false
            onProjectsChanged()
            onSelectProject(result.projectId)

            val nextVer = previewVersion + 1
            previewVersion = nextVer
            previewEntryPath = result.previewEntry
            previewHtml = withContext(Dispatchers.IO) { workspaceManager.readFile(result.projectId, result.previewEntry) }
            previewServerUrl = if (localPreviewServer.isRunning()) {
                localPreviewServer.getProjectPreviewUrl(result.projectId, result.previewEntry, nextVer)
            } else ""

            statusBanner = "Built ${result.projectId} (${result.changedFiles.size} files) — live on local server"
            onAudit("live_build", "agent", "Built ${result.projectId}: ${result.changedFiles.size} files", "ok")
        }
    }

    LaunchedEffect(selectedProjectId, projects.size) {
        if (!isBuilding) {
            refreshProjectWorkspace(selectedProjectId)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(DevxColors.BgCanvas)
    ) {
        // Minimal Google AI Studio Bar: Project Selector + [Build | Preview | Code]
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(DevxColors.BgRail)
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Box {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(9.dp))
                            .background(DevxColors.BgSurface)
                            .border(1.dp, DevxColors.Border, RoundedCornerShape(9.dp))
                            .clickable { projectDropdownOpen = true }
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = selectedProjectId.ifBlank { "Select Project" },
                            color = DevxColors.TextPrimary,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(Modifier.width(4.dp))
                        Icon(Icons.Filled.ArrowDropDown, contentDescription = null, tint = DevxColors.TextSecondary, modifier = Modifier.size(18.dp))
                    }
                    DropdownMenu(
                        expanded = projectDropdownOpen,
                        onDismissRequest = { projectDropdownOpen = false },
                        containerColor = DevxColors.BgSurface
                    ) {
                        projects.forEach { p ->
                            DropdownMenuItem(
                                text = { Text(p.id, color = DevxColors.TextPrimary, fontSize = 13.sp) },
                                onClick = {
                                    projectDropdownOpen = false
                                    onSelectProject(p.id)
                                    refreshProjectWorkspace(p.id)
                                }
                            )
                        }
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(9.dp))
                            .background(DevxColors.BgSurface)
                            .border(1.dp, DevxColors.Border, RoundedCornerShape(9.dp))
                            .clickable { showApkDialog = true }
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Filled.Build, contentDescription = null, tint = DevxColors.Success, modifier = Modifier.size(14.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("APK CI", color = DevxColors.TextPrimary, fontSize = 12.sp)
                        }
                    }
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(9.dp))
                            .background(DevxColors.AccentBlue)
                            .clickable { showNewProjectDialog = true }
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Filled.Add, contentDescription = null, tint = Color.White, modifier = Modifier.size(14.dp))
                            Spacer(Modifier.width(3.dp))
                            Text("New", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                        }
                    }
                }
            }

            // Clean 3-Mode Toggle: Build | Preview | Code
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(DevxColors.BgCanvas)
                    .border(1.dp, DevxColors.Border, RoundedCornerShape(10.dp))
                    .padding(3.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                listOf(
                    Triple("builder", "Build", Icons.Filled.AutoAwesome),
                    Triple("preview", "Preview", Icons.Filled.Visibility),
                    Triple("code", "Code", Icons.Filled.Code)
                ).forEach { (id, label, icon) ->
                    val selected = activeTab == id || (id == "builder" && activeTab == "apk")
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (selected) DevxColors.BgElevated else Color.Transparent)
                            .clickable {
                                onChangeTab(id)
                                if (id == "preview") refreshProjectWorkspace(selectedProjectId)
                            }
                            .padding(vertical = 8.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            icon,
                            contentDescription = label,
                            tint = if (selected) DevxColors.AccentBlueLight else DevxColors.TextSecondary,
                            modifier = Modifier.size(15.dp)
                        )
                        Spacer(Modifier.width(5.dp))
                        Text(
                            label,
                            color = if (selected) DevxColors.TextPrimary else DevxColors.TextSecondary,
                            fontSize = 12.sp,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
                        )
                    }
                }
            }
        }

        HorizontalDivider(color = DevxColors.Border)

        if (statusBanner != null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(DevxColors.AccentBlueBg)
                    .padding(horizontal = 12.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(statusBanner.orEmpty(), color = DevxColors.AccentBlueLight, fontSize = 12.sp, modifier = Modifier.weight(1f))
                Text("OK", color = DevxColors.TextPrimary, fontSize = 11.sp, modifier = Modifier.clickable { statusBanner = null })
            }
        }

        when (activeTab) {
            "preview" -> {
                Column(modifier = Modifier.fillMaxSize()) {
                    // Clean 1-line Local Preview Server Bar
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(DevxColors.BgSurface)
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(8.dp))
                                .background(DevxColors.BgCanvas)
                                .border(1.dp, DevxColors.Border, RoundedCornerShape(8.dp))
                                .padding(horizontal = 10.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(if (localPreviewServer.isRunning()) DevxColors.Success else DevxColors.Warning)
                            )
                            Spacer(Modifier.width(7.dp))
                            Text(
                                text = previewServerUrl.substringBefore("?v=").ifBlank { "http://127.0.0.1:4173/p/$selectedProjectId/" },
                                color = DevxColors.TextPrimary,
                                fontSize = 11.sp,
                                fontFamily = FontFamily.Monospace,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        IconButton(
                            onClick = {
                                consoleLogs = emptyList()
                                refreshProjectWorkspace(selectedProjectId)
                            },
                            modifier = Modifier.size(34.dp)
                        ) {
                            Icon(Icons.Filled.Refresh, contentDescription = "Reload", tint = DevxColors.AccentBlueLight, modifier = Modifier.size(18.dp))
                        }

                        IconButton(
                            onClick = {
                                val openUrl = previewServerUrl.substringBefore("?v=")
                                if (openUrl.startsWith("http://127.0.0.1")) {
                                    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(openUrl))) }
                                }
                            },
                            modifier = Modifier.size(34.dp)
                        ) {
                            Icon(Icons.Filled.OpenInBrowser, contentDescription = "Open in Browser", tint = DevxColors.TextSecondary, modifier = Modifier.size(18.dp))
                        }

                        IconButton(
                            onClick = { showConsole = !showConsole },
                            modifier = Modifier.size(34.dp)
                        ) {
                            Icon(
                                Icons.Filled.Terminal,
                                contentDescription = "Console",
                                tint = if (showConsole) DevxColors.AccentBlueLight else DevxColors.TextSecondary,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }

                    HorizontalDivider(color = DevxColors.Border)

                    if (previewEntryPath != null && (previewServerUrl.isNotBlank() || previewHtml.isNotBlank())) {
                        LiveLocalServerWebView(
                            serverUrl = previewServerUrl,
                            fallbackHtml = previewHtml,
                            onConsoleLog = { line -> consoleLogs = (consoleLogs + line).takeLast(40) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f)
                        )
                    } else {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f)
                                .padding(24.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                Text("No preview ready for $selectedProjectId", color = DevxColors.TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                                Button(
                                    onClick = {
                                        scope.launch {
                                            withContext(Dispatchers.IO) { workspaceManager.ensurePreviewHtml(selectedProjectId) }
                                            onProjectsChanged()
                                            refreshProjectWorkspace(selectedProjectId)
                                        }
                                    },
                                    colors = ButtonDefaults.buttonColors(containerColor = DevxColors.AccentBlue),
                                    shape = DevxButtonShape
                                ) {
                                    Text("Generate Live Preview")
                                }
                            }
                        }
                    }

                    if (showConsole) {
                        HorizontalDivider(color = DevxColors.Border)
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(120.dp)
                                .background(DevxColors.BgRail)
                                .padding(8.dp)
                        ) {
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("Console (${consoleLogs.size})", color = DevxColors.AccentBlueLight, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                                Text("Clear", color = DevxColors.TextSecondary, fontSize = 10.sp, modifier = Modifier.clickable { consoleLogs = emptyList() })
                            }
                            Spacer(Modifier.height(4.dp))
                            LazyColumn(modifier = Modifier.fillMaxSize()) {
                                if (consoleLogs.isEmpty()) {
                                    item { Text("No console output yet.", color = DevxColors.TextMuted, fontSize = 11.sp, fontFamily = FontFamily.Monospace) }
                                } else {
                                    items(consoleLogs) { line ->
                                        Text(line, color = DevxColors.TextPrimary, fontSize = 10.sp, fontFamily = FontFamily.Monospace)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            "code" -> {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            projectFiles.forEach { file ->
                                val isSelected = file == selectedFilePath
                                Row(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(if (isSelected) DevxColors.AccentBlueBg else DevxColors.BgSurface)
                                        .border(1.dp, if (isSelected) DevxColors.AccentBlueLight else DevxColors.Border, RoundedCornerShape(8.dp))
                                        .clickable {
                                            selectedFilePath = file
                                            scope.launch {
                                                editorContent = withContext(Dispatchers.IO) { workspaceManager.readFile(selectedProjectId, file) }
                                                editorDirty = false
                                            }
                                        }
                                        .padding(horizontal = 10.dp, vertical = 7.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(Icons.Filled.InsertDriveFile, contentDescription = null, tint = if (isSelected) DevxColors.AccentBlueLight else DevxColors.TextSecondary, modifier = Modifier.size(13.dp))
                                    Spacer(Modifier.width(5.dp))
                                    Text(file.substringAfterLast('/'), color = if (isSelected) DevxColors.TextPrimary else DevxColors.TextSecondary, fontSize = 12.sp, fontFamily = FontFamily.Monospace)
                                }
                            }
                        }
                        IconButton(onClick = { showNewFileDialog = true }, modifier = Modifier.size(34.dp)) {
                            Icon(Icons.Filled.Add, contentDescription = "New File", tint = DevxColors.AccentBlueLight)
                        }
                    }

                    val activeFile = selectedFilePath
                    if (activeFile != null) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = activeFile + (if (editorDirty) " *" else ""),
                                color = DevxColors.TextSecondary,
                                fontSize = 11.sp,
                                fontFamily = FontFamily.Monospace,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                                IconButton(
                                    onClick = {
                                        if (settings.askBeforeDeleteFiles) {
                                            pendingDeleteFile = activeFile
                                        } else {
                                            scope.launch {
                                                withContext(Dispatchers.IO) { workspaceManager.deleteFile(selectedProjectId, activeFile) }
                                                selectedFilePath = null
                                                refreshProjectWorkspace(selectedProjectId)
                                                onProjectsChanged()
                                            }
                                        }
                                    },
                                    modifier = Modifier.size(32.dp)
                                ) {
                                    Icon(Icons.Filled.Delete, contentDescription = "Delete", tint = DevxColors.Danger, modifier = Modifier.size(17.dp))
                                }
                                Button(
                                    onClick = {
                                        scope.launch {
                                            withContext(Dispatchers.IO) { workspaceManager.writeFile(selectedProjectId, activeFile, editorContent) }
                                            editorDirty = false
                                            refreshProjectWorkspace(selectedProjectId)
                                            statusBanner = "Saved $activeFile"
                                            onAudit("save_file", "workspace", "Saved $selectedProjectId/$activeFile", "ok")
                                        }
                                    },
                                    enabled = editorDirty,
                                    colors = ButtonDefaults.buttonColors(containerColor = DevxColors.AccentBlue),
                                    shape = DevxButtonShape,
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                                ) {
                                    Icon(Icons.Filled.Save, contentDescription = null, modifier = Modifier.size(14.dp))
                                    Spacer(Modifier.width(5.dp))
                                    Text("Save", fontSize = 12.sp)
                                }
                            }
                        }

                        OutlinedTextField(
                            value = editorContent,
                            onValueChange = {
                                editorContent = it
                                editorDirty = true
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f),
                            textStyle = TextStyle(
                                fontFamily = FontFamily.Monospace,
                                fontSize = 12.sp,
                                lineHeight = 18.sp,
                                color = DevxColors.TextPrimary
                            ),
                            colors = devxTextFieldColors(),
                            shape = DevxCardShape
                        )
                    }
                }
            }

            else -> {
                // Clean Google AI Studio Build Canvas with Live Thought + Execution + Edited Files Activity Feed!
                Column(modifier = Modifier.fillMaxSize()) {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        contentPadding = PaddingValues(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        if (currentPromptTitle.isBlank() && liveEvents.isEmpty()) {
                            item {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(top = 20.dp),
                                    verticalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    Text(
                                        "What do you want to build?",
                                        color = DevxColors.TextPrimary,
                                        fontSize = 22.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Text(
                                        "Ask for any app — watch DEVX think, edit every file live, execute checks, and serve the live app on your local preview server.",
                                        color = DevxColors.TextSecondary,
                                        fontSize = 13.sp,
                                        lineHeight = 19.sp
                                    )
                                    listOf(
                                        "Build a scientific calculator app",
                                        "Create an expense & budget tracker app",
                                        "Build a video editor timeline app",
                                        "Create a Pomodoro focus timer app",
                                        "Build a Tic-Tac-Toe game with AI"
                                    ).forEach { sample ->
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(DevxCardShape)
                                                .background(DevxColors.BgSurface)
                                                .border(1.dp, DevxColors.Border, DevxCardShape)
                                                .clickable { runLiveBuild(sample) }
                                                .padding(horizontal = 14.dp, vertical = 11.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.SpaceBetween
                                        ) {
                                            Text(sample, color = DevxColors.TextPrimary, fontSize = 13.sp, modifier = Modifier.weight(1f))
                                            Icon(Icons.Filled.AutoAwesome, contentDescription = null, tint = DevxColors.AccentBlueLight, modifier = Modifier.size(16.dp))
                                        }
                                    }
                                }
                            }
                        } else {
                            // 1. User Prompt Bubble
                            item {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(DevxCardShape)
                                        .background(DevxColors.BgElevated)
                                        .border(1.dp, DevxColors.BorderStrong, DevxCardShape)
                                        .padding(12.dp)
                                ) {
                                    Text(currentPromptTitle, color = DevxColors.TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                                }
                            }

                            // 2. Expandable "Thought" Accordion (just like Google AI Studio!)
                            val thoughtEvent = liveEvents.firstOrNull { it.kind == "thought" }
                            if (thoughtEvent != null) {
                                item {
                                    Card(colors = devxCardColors(), border = devxCardBorder(), shape = DevxCardShape) {
                                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .clickable { thoughtExpanded = !thoughtExpanded },
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.SpaceBetween
                                            ) {
                                                Row(verticalAlignment = Alignment.CenterVertically) {
                                                    Icon(Icons.Filled.Psychology, contentDescription = null, tint = DevxColors.AccentBlueLight, modifier = Modifier.size(16.dp))
                                                    Spacer(Modifier.width(7.dp))
                                                    val res = lastBuildResult
                                                    Text(
                                                        text = if (isBuilding) "Thinking..." else "Thought for ${res?.thoughtSeconds ?: 1}s",
                                                        color = DevxColors.TextPrimary,
                                                        fontSize = 12.sp,
                                                        fontWeight = FontWeight.SemiBold
                                                    )
                                                }
                                                Icon(
                                                    if (thoughtExpanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                                                    contentDescription = null,
                                                    tint = DevxColors.TextSecondary,
                                                    modifier = Modifier.size(18.dp)
                                                )
                                            }
                                            if (thoughtExpanded && thoughtEvent.detail.isNotBlank()) {
                                                Text(
                                                    thoughtEvent.detail,
                                                    color = DevxColors.TextSecondary,
                                                    fontSize = 11.sp,
                                                    lineHeight = 16.sp
                                                )
                                            }
                                        }
                                    }
                                }
                            }

                            // 3. Live File Edits & Tool Executions Feed
                            val actionEvents = liveEvents.filter { it.kind != "thought" }
                            items(actionEvents, key = { it.id }) { ev ->
                                val isFile = ev.kind == "file"
                                val activeProj = lastBuildResult?.projectId ?: selectedProjectId
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(DevxColors.BgSurface)
                                        .border(1.dp, DevxColors.Border, RoundedCornerShape(10.dp))
                                        .clickable(enabled = isFile && ev.filePath != null) {
                                            val fp = ev.filePath
                                            if (fp != null) openFileInCodeTab(activeProj, fp)
                                        }
                                        .padding(horizontal = 11.dp, vertical = 9.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    if (ev.status == "running") {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(14.dp),
                                            strokeWidth = 2.dp,
                                            color = DevxColors.AccentBlueLight
                                        )
                                    } else {
                                        Icon(
                                            if (isFile) Icons.Filled.Description else Icons.Filled.Terminal,
                                            contentDescription = null,
                                            tint = if (isFile) DevxColors.AccentBlueLight else DevxColors.Success,
                                            modifier = Modifier.size(15.dp)
                                        )
                                    }
                                    Spacer(Modifier.width(9.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            ev.title,
                                            color = DevxColors.TextPrimary,
                                            fontSize = 12.sp,
                                            fontFamily = if (isFile) FontFamily.Monospace else FontFamily.Default,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        if (ev.detail.isNotBlank()) {
                                            Text(ev.detail, color = DevxColors.TextSecondary, fontSize = 10.sp)
                                        }
                                    }
                                    if (isFile && ev.linesAdded > 0) {
                                        Text(
                                            "+${ev.linesAdded}",
                                            color = DevxColors.Success,
                                            fontSize = 11.sp,
                                            fontFamily = FontFamily.Monospace,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                    } else if (ev.status == "done") {
                                        Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = DevxColors.Success, modifier = Modifier.size(15.dp))
                                    }
                                }
                            }

                            // 4. Final Result + Open Live Preview Card
                            val done = lastBuildResult
                            if (done != null && !isBuilding) {
                                item {
                                    Card(
                                        colors = devxCardColors(elevated = true),
                                        border = devxCardBorder(highlight = true),
                                        shape = DevxCardShape
                                    ) {
                                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = DevxColors.Success, modifier = Modifier.size(18.dp))
                                                Spacer(Modifier.width(8.dp))
                                                Text(done.summary, color = DevxColors.TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                                            }
                                            Text(
                                                "Edited ${done.changedFiles.size} files in ${done.projectId}/ · Tap any file above to inspect code.",
                                                color = DevxColors.TextSecondary,
                                                fontSize = 11.sp
                                            )
                                            Button(
                                                onClick = { onChangeTab("preview") },
                                                modifier = Modifier.fillMaxWidth(),
                                                colors = ButtonDefaults.buttonColors(containerColor = DevxColors.AccentBlue),
                                                shape = DevxButtonShape
                                            ) {
                                                Icon(Icons.Filled.Visibility, contentDescription = null, modifier = Modifier.size(16.dp))
                                                Spacer(Modifier.width(6.dp))
                                                Text("Open Live Preview (${done.projectId})", fontSize = 13.sp)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // Bottom Google AI Studio Prompt Composer
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(DevxColors.BgRail)
                            .border(1.dp, DevxColors.Border)
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = agentPrompt,
                            onValueChange = { agentPrompt = it },
                            modifier = Modifier.weight(1f),
                            maxLines = 4,
                            placeholder = { Text("Describe the app you want to build...", fontSize = 13.sp) },
                            colors = devxTextFieldColors(),
                            shape = RoundedCornerShape(14.dp)
                        )
                        Button(
                            onClick = { runLiveBuild(agentPrompt) },
                            enabled = agentPrompt.isNotBlank() && !isBuilding,
                            colors = ButtonDefaults.buttonColors(containerColor = DevxColors.AccentBlue),
                            shape = RoundedCornerShape(12.dp),
                            contentPadding = PaddingValues(14.dp)
                        ) {
                            Icon(Icons.Filled.ArrowUpward, contentDescription = "Build", modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }
        }
    }

    // APK Workflow Modal
    if (showApkDialog) {
        val report = remember(workflowYaml) {
            if (workflowYaml.isBlank()) null else AndroidWorkflowGenerator.validate(workflowYaml)
        }
        AlertDialog(
            onDismissRequest = { showApkDialog = false },
            containerColor = DevxColors.BgSurface,
            title = { Text("Android APK GitHub Workflow", color = DevxColors.TextPrimary, fontSize = 16.sp) },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        if (report?.valid == true) "Verified Node-24 workflow ready (0 errors)."
                        else "Generates .github/workflows/build-android-apk.yml for automatic APK builds.",
                        color = if (report?.valid == true) DevxColors.Success else DevxColors.TextSecondary,
                        fontSize = 12.sp
                    )
                    if (workflowYaml.isNotBlank()) {
                        Text(
                            workflowYaml.take(900),
                            color = DevxColors.TextPrimary,
                            fontSize = 10.sp,
                            fontFamily = FontFamily.Monospace,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(DevxColors.BgCanvas)
                                .padding(8.dp)
                        )
                    }
                }
            },
            confirmButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (workflowYaml.isNotBlank()) {
                        TextButton(onClick = {
                            clipboard.setText(AnnotatedString(workflowYaml))
                            statusBanner = "Copied build-android-apk.yml"
                        }) {
                            Icon(Icons.Filled.ContentCopy, contentDescription = null, tint = DevxColors.AccentBlueLight, modifier = Modifier.size(14.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Copy", color = DevxColors.AccentBlueLight)
                        }
                    }
                    Button(
                        onClick = {
                            scope.launch {
                                val yaml = withContext(Dispatchers.IO) { workspaceManager.injectAndroidWorkflow(selectedProjectId) }
                                workflowYaml = yaml
                                onProjectsChanged()
                                statusBanner = "APK workflow saved to $selectedProjectId"
                                showApkDialog = false
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = DevxColors.AccentBlue)
                    ) { Text(if (workflowYaml.isBlank()) "Add Workflow" else "Regenerate") }
                }
            },
            dismissButton = {
                TextButton(onClick = { showApkDialog = false }) { Text("Close", color = DevxColors.TextSecondary) }
            }
        )
    }

    // New Project Dialog
    if (showNewProjectDialog) {
        AlertDialog(
            onDismissRequest = { showNewProjectDialog = false },
            containerColor = DevxColors.BgSurface,
            title = { Text("New Project", color = DevxColors.TextPrimary) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = newProjectName,
                        onValueChange = { newProjectName = it },
                        label = { Text("Project Name") },
                        placeholder = { Text("my-app") },
                        singleLine = true,
                        colors = devxTextFieldColors()
                    )
                    OutlinedTextField(
                        value = newProjectPrompt,
                        onValueChange = { newProjectPrompt = it },
                        label = { Text("What should it build?") },
                        placeholder = { Text("Calculator, Expense tracker, Video editor...") },
                        minLines = 2,
                        colors = devxTextFieldColors()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val name = newProjectName.ifBlank { "devx-app-${System.currentTimeMillis() % 1000}" }
                        val desc = newProjectPrompt.ifBlank { name }
                        showNewProjectDialog = false
                        newProjectName = ""
                        newProjectPrompt = ""
                        scope.launch {
                            withContext(Dispatchers.IO) { workspaceManager.createProjectFromPrompt(name, desc) }
                            onProjectsChanged()
                            val clean = name.lowercase().replace(Regex("[^a-z0-9_-]+"), "-").trim('-')
                            onSelectProject(clean)
                            refreshProjectWorkspace(clean)
                            onChangeTab("preview")
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = DevxColors.AccentBlue)
                ) { Text("Create") }
            },
            dismissButton = {
                TextButton(onClick = { showNewProjectDialog = false }) { Text("Cancel", color = DevxColors.TextSecondary) }
            }
        )
    }

    // New File Dialog
    if (showNewFileDialog) {
        AlertDialog(
            onDismissRequest = { showNewFileDialog = false },
            containerColor = DevxColors.BgSurface,
            title = { Text("New File", color = DevxColors.TextPrimary) },
            text = {
                OutlinedTextField(
                    value = newFilePath,
                    onValueChange = { newFilePath = it },
                    label = { Text("File Path") },
                    placeholder = { Text("preview/app.js") },
                    singleLine = true,
                    colors = devxTextFieldColors()
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        val cleanPath = newFilePath.trim().trimStart('/')
                        if (cleanPath.isNotEmpty()) {
                            scope.launch {
                                withContext(Dispatchers.IO) { workspaceManager.writeFile(selectedProjectId, cleanPath, "// Created by DEVX AI\n") }
                                selectedFilePath = cleanPath
                                editorContent = "// Created by DEVX AI\n"
                                editorDirty = false
                                refreshProjectWorkspace(selectedProjectId)
                                onProjectsChanged()
                            }
                        }
                        newFilePath = ""
                        showNewFileDialog = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = DevxColors.AccentBlue)
                ) { Text("Create") }
            },
            dismissButton = {
                TextButton(onClick = { showNewFileDialog = false }) { Text("Cancel", color = DevxColors.TextSecondary) }
            }
        )
    }

    // Delete File Confirmation Dialog
    val deleteTarget = pendingDeleteFile
    if (deleteTarget != null) {
        val target = deleteTarget
        AlertDialog(
            onDismissRequest = { pendingDeleteFile = null },
            containerColor = DevxColors.BgSurface,
            title = { Text("Delete $target?", color = DevxColors.TextPrimary) },
            text = { Text("This permanently removes the file from $selectedProjectId.", color = DevxColors.TextSecondary) },
            confirmButton = {
                Button(
                    onClick = {
                        pendingDeleteFile = null
                        scope.launch {
                            withContext(Dispatchers.IO) { workspaceManager.deleteFile(selectedProjectId, target) }
                            selectedFilePath = null
                            refreshProjectWorkspace(selectedProjectId)
                            onProjectsChanged()
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = DevxColors.Danger)
                ) { Text("Delete", color = DevxColors.BgCanvas) }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteFile = null }) { Text("Cancel", color = DevxColors.TextSecondary) }
            }
        )
    }
}

private fun extractHtmlBlock(text: String): String? {
    val fenced = Regex("```(?:html|htm)\\s*([\\s\\S]*?)```", RegexOption.IGNORE_CASE)
        .find(text)?.groupValues?.getOrNull(1)?.trim()
    if (!fenced.isNullOrBlank() && (fenced.contains("<html", ignoreCase = true) || fenced.contains("<body", ignoreCase = true))) {
        return fenced
    }
    val lower = text.lowercase()
    val startIdx = lower.indexOf("<!doctype html").takeIf { it >= 0 } ?: lower.indexOf("<html")
    val endIdx = lower.lastIndexOf("</html>")
    if (startIdx >= 0 && endIdx > startIdx) {
        return text.substring(startIdx, endIdx + 7).trim()
    }
    return null
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun LiveLocalServerWebView(
    serverUrl: String,
    fallbackHtml: String,
    onConsoleLog: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val targetKey = serverUrl.ifBlank { "fallback:${fallbackHtml.hashCode()}" }
    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            WebView(ctx).apply {
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                settings.databaseEnabled = true
                settings.allowFileAccess = true
                settings.allowContentAccess = true
                settings.builtInZoomControls = false
                settings.cacheMode = WebSettings.LOAD_NO_CACHE
                setBackgroundColor(android.graphics.Color.parseColor("#131314"))
                webViewClient = WebViewClient()
                webChromeClient = object : WebChromeClient() {
                    override fun onConsoleMessage(consoleMessage: ConsoleMessage?): Boolean {
                        if (consoleMessage != null) {
                            val lvl = consoleMessage.messageLevel()?.name ?: "LOG"
                            onConsoleLog("[$lvl] ${consoleMessage.message()} (L${consoleMessage.lineNumber()})")
                        }
                        return true
                    }
                }
                if (serverUrl.isNotBlank()) {
                    loadUrl(serverUrl)
                } else {
                    loadDataWithBaseURL("http://127.0.0.1/", fallbackHtml, "text/html", "UTF-8", null)
                }
                tag = targetKey
            }
        },
        update = { webView ->
            if (webView.tag != targetKey) {
                webView.tag = targetKey
                webView.clearCache(true)
                if (serverUrl.isNotBlank()) {
                    webView.loadUrl(serverUrl)
                } else {
                    webView.loadDataWithBaseURL("http://127.0.0.1/", fallbackHtml, "text/html", "UTF-8", null)
                }
            }
        }
    )
}
