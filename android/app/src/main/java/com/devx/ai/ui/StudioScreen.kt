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
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.InsertDriveFile
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.OpenInBrowser
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Stop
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
import androidx.compose.runtime.mutableFloatStateOf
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
import com.devx.ai.data.BuildTurnEntity
import com.devx.ai.data.DevxDatabase
import com.devx.ai.data.DevxSettings
import com.devx.ai.engine.ActiveRuntimeState
import com.devx.ai.engine.AiCodeParser
import com.devx.ai.engine.ChatTurn
import com.devx.ai.engine.LlamaBridge
import com.devx.ai.engine.LocalInferenceClient
import com.devx.ai.preview.LocalPreviewServer
import com.devx.ai.workflow.AndroidWorkflowGenerator
import com.devx.ai.workspace.AgentActivityEvent
import com.devx.ai.workspace.FileChangeRecord
import com.devx.ai.workspace.WorkspaceManager
import com.devx.ai.workspace.WorkspaceProject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

@Composable
fun StudioScreen(
    db: DevxDatabase,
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
    onOpenModels: () -> Unit,
    onAudit: (action: String, category: String, detail: String, outcome: String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current

    var projectDropdownOpen by remember { mutableStateOf(false) }
    var showNewProjectDialog by remember { mutableStateOf(false) }
    var newProjectName by remember { mutableStateOf("") }
    var showApkDialog by remember { mutableStateOf(false) }

    // Real Streaming AI Coding Agent state (zero fake templates)
    var agentPrompt by remember { mutableStateOf("") }
    var isBuilding by remember { mutableStateOf(false) }
    var continueCurrentProject by remember { mutableStateOf(true) }
    var savedTurns by remember { mutableStateOf<List<BuildTurnEntity>>(emptyList()) }
    var expandedThoughtIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var currentPromptTitle by remember { mutableStateOf("") }
    var liveEvents by remember { mutableStateOf<List<AgentActivityEvent>>(emptyList()) }
    var streamingText by remember { mutableStateOf("") }
    var streamTokens by remember { mutableIntStateOf(0) }
    var streamTps by remember { mutableFloatStateOf(0f) }
    var activeBuildError by remember { mutableStateOf<String?>(null) }
    var lastTextOnlyReply by remember { mutableStateOf<String?>(null) }
    var statusBanner by remember { mutableStateOf<String?>(null) }

    // Local Preview Server state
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
        if (projId.isBlank()) {
            projectFiles = emptyList()
            previewEntryPath = null
            previewHtml = ""
            previewServerUrl = ""
            workflowYaml = ""
            selectedFilePath = null
            editorContent = ""
            editorDirty = false
            return
        }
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
                    files.firstOrNull { it == "index.html" || it == "preview/index.html" }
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

    fun loadSavedTurns(projId: String) {
        if (projId.isBlank()) {
            savedTurns = emptyList()
            return
        }
        scope.launch {
            val loaded = withContext(Dispatchers.IO) {
                runCatching { db.buildTurnDao().getForProject(projId) }.getOrDefault(emptyList())
            }
            savedTurns = loaded
            if (loaded.isNotEmpty()) {
                expandedThoughtIds = setOf(loaded.last().id)
            }
        }
    }

    fun stopActiveBuild() {
        if (!isBuilding) return
        if (runtimeState.mode == "native_gguf") {
            llamaBridge.stopGeneration()
        } else if (runtimeState.mode == "local_http") {
            inferenceClient.stopStream()
        }
    }

    fun runLiveBuild(promptInput: String, forceNewApp: Boolean = false) {
        val cleanPrompt = promptInput.trim()
        if (cleanPrompt.isEmpty() || isBuilding) return

        val aiReady = runtimeState.connected &&
            (runtimeState.mode == "native_gguf" || runtimeState.mode == "local_http")
        if (!aiReady) {
            activeBuildError = "No AI model loaded yet. Open Models to load a built-in GGUF model or connect your local Ollama/llama-server."
            statusBanner = "Load an AI model in Models first."
            return
        }

        val wantsNewProject = forceNewApp || !continueCurrentProject || selectedProjectId.isBlank()

        agentPrompt = ""
        isBuilding = true
        activeBuildError = null
        lastTextOnlyReply = null
        currentPromptTitle = cleanPrompt
        streamingText = ""
        streamTokens = 0
        streamTps = 0f

        val startTimeMs = System.currentTimeMillis()
        liveEvents = listOf(
            AgentActivityEvent(
                kind = "exec",
                title = "Prompting ${runtimeState.modelName}",
                detail = if (wantsNewProject) "Creating new workspace and streaming AI code..." else "Reading $selectedProjectId/ context and streaming edits...",
                status = "running"
            )
        )

        scope.launch {
            val targetProjectId = if (wantsNewProject) {
                val slug = workspaceManager.slugFromPrompt(cleanPrompt)
                withContext(Dispatchers.IO) { workspaceManager.createEmptyProject(slug) }.id
            } else {
                selectedProjectId
            }

            val existingContext = if (!wantsNewProject) {
                withContext(Dispatchers.IO) { workspaceManager.buildProjectContextForAi(targetProjectId, maxChars = 1800) }
            } else ""

            val systemPrompt = buildString {
                append("You are DEVX AI, an autonomous local software coding agent. ")
                append("Generate real, complete, working code for the user's request. ")
                append("Wrap EVERY file you create or edit in exact markers:\n")
                append("<<<FILE:index.html>>>\n...code...\n<<<END_FILE>>>\n")
                append("For apps or UI requests, output a complete, interactive, light-theme single-file index.html (with inline CSS and JavaScript inside <style> and <script>). ")
                append("Do not output placeholders or dummy stubs.")
            }

            val userMessage = if (existingContext.isNotBlank()) {
                "Project context:\n$existingContext\n\nUser request: $cleanPrompt\n\nOutput updated files using <<<FILE:path>>> ... <<<END_FILE>>>."
            } else {
                "User request: $cleanPrompt\n\nOutput complete runnable files using <<<FILE:path>>> ... <<<END_FILE>>>."
            }

            val messages = listOf(
                ChatTurn("system", systemPrompt),
                ChatTurn("user", userMessage)
            )

            val genMaxTokens = settings.maxTokens.coerceIn(512, 2048)
            val genTemp = settings.temperature.coerceIn(0.15f, 0.7f)

            val result = if (runtimeState.mode == "native_gguf") {
                llamaBridge.generateStream(
                    messages = messages,
                    temperature = genTemp,
                    maxTokens = genMaxTokens,
                    onProgress = { partial, tok, tps ->
                        scope.launch(Dispatchers.Main) {
                            streamingText = partial
                            streamTokens = tok
                            streamTps = tps
                        }
                    }
                )
            } else {
                inferenceClient.chatCompletionStream(
                    endpointUrl = runtimeState.endpointUrl,
                    modelName = runtimeState.modelName,
                    messages = messages,
                    temperature = genTemp,
                    maxTokens = genMaxTokens,
                    onProgress = { partial, tok, tps ->
                        scope.launch(Dispatchers.Main) {
                            streamingText = partial
                            streamTokens = tok
                            streamTps = tps
                        }
                    }
                )
            }

            val elapsedSec = ((System.currentTimeMillis() - startTimeMs) / 1000L).toInt().coerceAtLeast(1)

            result.onFailure { err ->
                val message = err.message ?: "Local AI inference failed."
                isBuilding = false
                liveEvents = emptyList()
                currentPromptTitle = ""
                streamingText = ""
                activeBuildError = message
                statusBanner = "AI Error: $message"
                onAudit("live_build", "agent", "AI failed on $targetProjectId: $message", "error")
                return@launch
            }

            val rawAiOutput = result.getOrDefault("").trim()
            val extractedFiles = AiCodeParser.extractFiles(rawAiOutput)

            if (extractedFiles.isEmpty()) {
                val turnEntity = BuildTurnEntity(
                    id = UUID.randomUUID().toString(),
                    projectId = targetProjectId,
                    prompt = cleanPrompt,
                    thoughtText = rawAiOutput.take(2500),
                    thoughtSeconds = elapsedSec,
                    changedFilesSerialized = "",
                    executionsSerialized = "done|Generated response via ${runtimeState.modelName}|$streamTokens tokens (${"%.1f".format(streamTps)} tok/s) - no code files detected",
                    summary = "${runtimeState.modelName} responded in text without creating files."
                )
                withContext(Dispatchers.IO) {
                    runCatching { db.buildTurnDao().insert(turnEntity) }
                }
                isBuilding = false
                liveEvents = emptyList()
                currentPromptTitle = ""
                streamingText = ""
                lastTextOnlyReply = rawAiOutput
                onProjectsChanged()
                onSelectProject(targetProjectId)
                loadSavedTurns(targetProjectId)
                statusBanner = "AI replied with text only (no HTML/code file written)."
                onAudit("live_build", "agent", "AI text-only response for $targetProjectId", "ok")
                return@launch
            }

            liveEvents = listOf(
                AgentActivityEvent(
                    kind = "exec",
                    title = "Generated ${extractedFiles.size} file(s) via ${runtimeState.modelName}",
                    detail = "$streamTokens tokens · ${"%.1f".format(streamTps)} tok/s · ${elapsedSec}s",
                    status = "done"
                )
            )

            val writeReport = workspaceManager.applyAiGeneratedFiles(
                projectId = targetProjectId,
                files = extractedFiles,
                commitMessage = "AI: $cleanPrompt",
                onFileWritten = { rec ->
                    withContext(Dispatchers.Main) {
                        liveEvents = liveEvents + AgentActivityEvent(
                            kind = "file",
                            title = "${if (rec.action == "created") "Created" else "Edited"} ${rec.path}",
                            detail = "${rec.linesAdded} lines written to disk",
                            filePath = rec.path,
                            linesAdded = rec.linesAdded,
                            status = "done"
                        )
                    }
                }
            )

            val execLines = buildList {
                add("done|Streamed ${runtimeState.modelName}|$streamTokens tokens (${"%.1f".format(streamTps)} tok/s)")
                add("done|Parsed & wrote ${writeReport.changedFiles.size} file(s)|${writeReport.changedFiles.joinToString(", ") { it.path }}")
                if (writeReport.gitCommitted) {
                    add("done|Committed changes locally|JGit snapshot saved in ${writeReport.projectId}")
                }
                if (writeReport.previewEntry != null) {
                    add("done|Live Preview updated|Serving ${writeReport.previewEntry} on http://127.0.0.1:4173")
                }
            }

            val nonCodeNotes = rawAiOutput
                .replace(Regex("<<<FILE:[^>]+>>>[\\s\\S]*?<<<END_FILE>>>", RegexOption.IGNORE_CASE), "")
                .replace(Regex("```[\\s\\S]*?```"), "")
                .trim()
                .take(800)

            val thoughtSummary = buildString {
                append("Model: ${runtimeState.modelName} (${if (runtimeState.mode == "native_gguf") "On-Device GGUF" else runtimeState.endpointUrl})\n")
                append("Output: $streamTokens tokens in ${elapsedSec}s (${"%.1f".format(streamTps)} tok/s)\n")
                append("Files written: ${writeReport.changedFiles.joinToString(", ") { "${it.path} (+${it.linesAdded})" }}")
                if (nonCodeNotes.isNotBlank()) {
                    append("\n\nAI Notes:\n").append(nonCodeNotes)
                }
            }

            val entity = BuildTurnEntity(
                id = UUID.randomUUID().toString(),
                projectId = writeReport.projectId,
                prompt = cleanPrompt,
                thoughtText = thoughtSummary,
                thoughtSeconds = elapsedSec,
                changedFilesSerialized = writeReport.changedFiles.joinToString("\n") { "${it.action}|${it.linesAdded}|${it.path}" },
                executionsSerialized = execLines.joinToString("\n"),
                summary = if (writeReport.previewEntry != null) {
                    "${runtimeState.modelName} wrote ${writeReport.changedFiles.size} file(s). Live Preview ready."
                } else {
                    "${runtimeState.modelName} wrote ${writeReport.changedFiles.size} file(s) in ${writeReport.projectId}."
                }
            )

            withContext(Dispatchers.IO) {
                runCatching { db.buildTurnDao().insert(entity) }
                if (!localPreviewServer.isRunning()) {
                    runCatching { localPreviewServer.startBlocking(4173) }
                }
            }

            isBuilding = false
            liveEvents = emptyList()
            currentPromptTitle = ""
            streamingText = ""
            onProjectsChanged()
            onSelectProject(writeReport.projectId)
            loadSavedTurns(writeReport.projectId)
            refreshProjectWorkspace(writeReport.projectId)

            statusBanner = entity.summary
            onAudit("live_build", "agent", "${runtimeState.modelName} wrote ${writeReport.changedFiles.size} files to ${writeReport.projectId}", "ok")
        }
    }

    LaunchedEffect(selectedProjectId, projects.size) {
        if (!isBuilding) {
            refreshProjectWorkspace(selectedProjectId)
            loadSavedTurns(selectedProjectId)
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
                            text = selectedProjectId.ifBlank { "No Project" },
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
                        if (projects.isEmpty()) {
                            DropdownMenuItem(
                                text = { Text("No projects yet", color = DevxColors.TextMuted, fontSize = 12.sp) },
                                onClick = { projectDropdownOpen = false }
                            )
                        } else {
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
                }

                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(9.dp))
                            .background(DevxColors.BgSurface)
                            .border(1.dp, DevxColors.Border, RoundedCornerShape(9.dp))
                            .clickable {
                                if (selectedProjectId.isNotBlank()) showApkDialog = true
                                else statusBanner = "Create or select a project first."
                            }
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
                                    .background(if (localPreviewServer.isRunning() && previewEntryPath != null) DevxColors.Success else DevxColors.TextMuted)
                            )
                            Spacer(Modifier.width(7.dp))
                            Text(
                                text = previewServerUrl.substringBefore("?v=").ifBlank { "http://127.0.0.1:4173/p/${selectedProjectId.ifBlank { "-" }}/" },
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
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Text(
                                    text = "No HTML file generated yet",
                                    color = DevxColors.TextPrimary,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = "Ask your loaded AI model in Build to generate an app, or write index.html in Code. Preview only renders real generated files.",
                                    color = DevxColors.TextSecondary,
                                    fontSize = 12.sp,
                                    lineHeight = 18.sp
                                )
                                Button(
                                    onClick = { onChangeTab("builder") },
                                    colors = ButtonDefaults.buttonColors(containerColor = DevxColors.AccentBlue),
                                    shape = DevxButtonShape
                                ) {
                                    Text("Go to Build")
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
                        IconButton(
                            onClick = {
                                if (selectedProjectId.isNotBlank()) showNewFileDialog = true
                                else statusBanner = "Create a project first using New."
                            },
                            modifier = Modifier.size(34.dp)
                        ) {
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
                    } else {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = if (selectedProjectId.isBlank()) "Create a project or ask AI in Build to generate files." else "No files in $selectedProjectId yet. Tap + or build with AI.",
                                color = DevxColors.TextSecondary,
                                fontSize = 13.sp
                            )
                        }
                    }
                }
            }

            else -> {
                // Real Autonomous Local AI Coding Agent Canvas
                Column(modifier = Modifier.fillMaxSize()) {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        contentPadding = PaddingValues(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        // Honest AI model connection gate (never fakes responses)
                        if (!runtimeState.connected) {
                            item {
                                Card(colors = devxCardColors(elevated = true), border = devxCardBorder(highlight = true), shape = DevxCardShape) {
                                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Icon(Icons.Filled.Memory, contentDescription = null, tint = DevxColors.AccentBlueLight, modifier = Modifier.size(18.dp))
                                            Spacer(Modifier.width(8.dp))
                                            Text("No Local AI Model Loaded", color = DevxColors.TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                                        }
                                        Text(
                                            "DEVX AI runs exclusively on your real loaded local model (no fake hardcoded example apps). Load a GGUF model or connect Ollama/llama-server in Models, then run Test AI.",
                                            color = DevxColors.TextSecondary,
                                            fontSize = 12.sp,
                                            lineHeight = 18.sp
                                        )
                                        Button(
                                            onClick = onOpenModels,
                                            colors = ButtonDefaults.buttonColors(containerColor = DevxColors.AccentBlue),
                                            shape = DevxButtonShape
                                        ) {
                                            Text("Open Models")
                                        }
                                    }
                                }
                            }
                        } else if (savedTurns.isEmpty() && currentPromptTitle.isBlank() && liveEvents.isEmpty()) {
                            item {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(top = 12.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        "Ready with ${runtimeState.modelName}",
                                        color = DevxColors.TextPrimary,
                                        fontSize = 18.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Text(
                                        "Describe any app, component, or code change below. Your loaded AI will stream real code live, write files to disk, save history, and render real HTML in Preview.",
                                        color = DevxColors.TextSecondary,
                                        fontSize = 13.sp,
                                        lineHeight = 19.sp
                                    )
                                }
                            }
                        }

                        // Real Error Card (if inference failed)
                        if (activeBuildError != null) {
                            item {
                                Card(colors = devxCardColors(), border = androidx.compose.foundation.BorderStroke(1.dp, DevxColors.Danger), shape = DevxCardShape) {
                                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Icon(Icons.Filled.ErrorOutline, contentDescription = null, tint = DevxColors.Danger, modifier = Modifier.size(16.dp))
                                            Spacer(Modifier.width(6.dp))
                                            Text("AI Build Error", color = DevxColors.Danger, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                        }
                                        Text(activeBuildError.orEmpty(), color = DevxColors.TextPrimary, fontSize = 12.sp, lineHeight = 17.sp)
                                    }
                                }
                            }
                        }

                        // Saved Multi-Turn Build History for the active project
                        items(savedTurns, key = { it.id }) { turn ->
                            val isThoughtOpen = turn.id in expandedThoughtIds
                            val filesList = remember(turn.changedFilesSerialized) {
                                turn.changedFilesSerialized.lines().filter { it.isNotBlank() }.mapNotNull { line ->
                                    val parts = line.split("|")
                                    if (parts.size >= 3) FileChangeRecord(parts[2], parts[0], parts[1].toIntOrNull() ?: 0) else null
                                }
                            }
                            val execList = remember(turn.executionsSerialized) {
                                turn.executionsSerialized.lines().filter { it.isNotBlank() }.mapNotNull { line ->
                                    val parts = line.split("|")
                                    if (parts.size >= 3) Triple(parts[0], parts[1], parts[2]) else null
                                }
                            }
                            val turnHasHtml = filesList.any { it.path.endsWith(".html", ignoreCase = true) }

                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(DevxCardShape)
                                        .background(DevxColors.BgElevated)
                                        .border(1.dp, DevxColors.BorderStrong, DevxCardShape)
                                        .padding(12.dp)
                                ) {
                                    Text(turn.prompt, color = DevxColors.TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                                }

                                if (turn.thoughtText.isNotBlank()) {
                                    Card(colors = devxCardColors(), border = devxCardBorder(), shape = DevxCardShape) {
                                        Column(modifier = Modifier.padding(11.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .clickable {
                                                        expandedThoughtIds = if (isThoughtOpen) expandedThoughtIds - turn.id else expandedThoughtIds + turn.id
                                                    },
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.SpaceBetween
                                            ) {
                                                Row(verticalAlignment = Alignment.CenterVertically) {
                                                    Icon(Icons.Filled.Psychology, contentDescription = null, tint = DevxColors.AccentBlueLight, modifier = Modifier.size(16.dp))
                                                    Spacer(Modifier.width(6.dp))
                                                    Text("AI Execution Log (${turn.thoughtSeconds}s)", color = DevxColors.TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                                }
                                                Icon(
                                                    if (isThoughtOpen) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                                                    contentDescription = null,
                                                    tint = DevxColors.TextSecondary,
                                                    modifier = Modifier.size(18.dp)
                                                )
                                            }
                                            if (isThoughtOpen) {
                                                Text(turn.thoughtText, color = DevxColors.TextSecondary, fontSize = 11.sp, lineHeight = 16.sp)
                                            }
                                        }
                                    }
                                }

                                if (filesList.isNotEmpty()) {
                                    Card(colors = devxCardColors(), border = devxCardBorder(), shape = DevxCardShape) {
                                        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                            Text(
                                                "Files Written by AI (${filesList.size})",
                                                color = DevxColors.TextPrimary,
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                            filesList.forEach { rec ->
                                                val isCreated = rec.action == "created"
                                                Row(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .clip(RoundedCornerShape(8.dp))
                                                        .background(DevxColors.BgCanvas)
                                                        .border(1.dp, DevxColors.Border, RoundedCornerShape(8.dp))
                                                        .clickable { openFileInCodeTab(turn.projectId, rec.path) }
                                                        .padding(horizontal = 9.dp, vertical = 7.dp),
                                                    verticalAlignment = Alignment.CenterVertically
                                                ) {
                                                    Text(
                                                        text = if (isCreated) "Created" else "Edited",
                                                        color = if (isCreated) DevxColors.Success else DevxColors.AccentBlueLight,
                                                        fontSize = 10.sp,
                                                        fontWeight = FontWeight.SemiBold,
                                                        modifier = Modifier
                                                            .clip(RoundedCornerShape(5.dp))
                                                            .background(if (isCreated) DevxColors.SuccessBg else DevxColors.AccentBlueBg)
                                                            .padding(horizontal = 6.dp, vertical = 2.dp)
                                                    )
                                                    Spacer(Modifier.width(7.dp))
                                                    Text(
                                                        rec.path,
                                                        color = DevxColors.TextPrimary,
                                                        fontSize = 11.sp,
                                                        fontFamily = FontFamily.Monospace,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis,
                                                        modifier = Modifier.weight(1f)
                                                    )
                                                    Text(
                                                        "+${rec.linesAdded}",
                                                        color = DevxColors.Success,
                                                        fontSize = 11.sp,
                                                        fontFamily = FontFamily.Monospace,
                                                        fontWeight = FontWeight.SemiBold
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }

                                if (execList.isNotEmpty()) {
                                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        execList.forEach { (_, title, detail) ->
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .clip(RoundedCornerShape(9.dp))
                                                    .background(DevxColors.BgSurface)
                                                    .border(1.dp, DevxColors.Border, RoundedCornerShape(9.dp))
                                                    .padding(horizontal = 10.dp, vertical = 7.dp),
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = DevxColors.Success, modifier = Modifier.size(14.dp))
                                                Spacer(Modifier.width(8.dp))
                                                Column(modifier = Modifier.weight(1f)) {
                                                    Text(title, color = DevxColors.TextPrimary, fontSize = 11.sp, fontWeight = FontWeight.Medium)
                                                    if (detail.isNotBlank()) {
                                                        Text(detail, color = DevxColors.TextSecondary, fontSize = 10.sp, fontFamily = FontFamily.Monospace, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }

                                if (turn.summary.isNotBlank()) {
                                    Card(colors = devxCardColors(elevated = true), border = devxCardBorder(highlight = turnHasHtml), shape = DevxCardShape) {
                                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                            Text(turn.summary, color = DevxColors.TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                            if (turnHasHtml) {
                                                Button(
                                                    onClick = {
                                                        onSelectProject(turn.projectId)
                                                        refreshProjectWorkspace(turn.projectId)
                                                        onChangeTab("preview")
                                                    },
                                                    modifier = Modifier.fillMaxWidth(),
                                                    colors = ButtonDefaults.buttonColors(containerColor = DevxColors.AccentBlue),
                                                    shape = DevxButtonShape
                                                ) {
                                                    Icon(Icons.Filled.Visibility, contentDescription = null, modifier = Modifier.size(15.dp))
                                                    Spacer(Modifier.width(6.dp))
                                                    Text("Open Live Preview (${turn.projectId})", fontSize = 12.sp)
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        // Text-only AI reply helper (never fabricates fake HTML)
                        if (lastTextOnlyReply != null && !isBuilding) {
                            item {
                                Card(colors = devxCardColors(), border = devxCardBorder(), shape = DevxCardShape) {
                                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Text("AI replied with text only (no HTML file created)", color = DevxColors.Warning, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                        Text(lastTextOnlyReply.orEmpty().take(1200), color = DevxColors.TextPrimary, fontSize = 12.sp, lineHeight = 18.sp)
                                        Button(
                                            onClick = {
                                                runLiveBuild("Output ONLY a complete single-file index.html wrapped in <<<FILE:index.html>>> and <<<END_FILE>>> for the previous request.")
                                            },
                                            colors = ButtonDefaults.buttonColors(containerColor = DevxColors.AccentBlue),
                                            shape = DevxButtonShape
                                        ) {
                                            Text("Ask AI to write index.html", fontSize = 12.sp)
                                        }
                                    }
                                }
                            }
                        }

                        // Active LIVE Token Streaming Turn
                        if (isBuilding || liveEvents.isNotEmpty()) {
                            item {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(DevxCardShape)
                                        .background(DevxColors.BgElevated)
                                        .border(1.dp, DevxColors.AccentBlueLight, DevxCardShape)
                                        .padding(12.dp)
                                ) {
                                    Text(currentPromptTitle, color = DevxColors.TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                                }
                            }

                            item {
                                Card(colors = devxCardColors(), border = devxCardBorder(highlight = true), shape = DevxCardShape) {
                                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.SpaceBetween
                                        ) {
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp, color = DevxColors.AccentBlueLight)
                                                Spacer(Modifier.width(8.dp))
                                                Text(
                                                    text = if (streamTokens == 0) {
                                                        "Reading prompt on ${runtimeState.modelName}..."
                                                    } else {
                                                        "Streaming · $streamTokens tok · ${"%.1f".format(streamTps)} tok/s"
                                                    },
                                                    color = DevxColors.TextPrimary,
                                                    fontSize = 12.sp,
                                                    fontWeight = FontWeight.SemiBold
                                                )
                                            }
                                        }
                                        if (streamingText.isNotBlank()) {
                                            Text(
                                                text = streamingText.takeLast(1400),
                                                color = DevxColors.TextSecondary,
                                                fontSize = 11.sp,
                                                fontFamily = FontFamily.Monospace,
                                                lineHeight = 16.sp,
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .clip(RoundedCornerShape(8.dp))
                                                    .background(DevxColors.BgCanvas)
                                                    .border(1.dp, DevxColors.Border, RoundedCornerShape(8.dp))
                                                    .padding(8.dp)
                                            )
                                        }
                                    }
                                }
                            }

                            items(liveEvents, key = { it.id }) { ev ->
                                val isFile = ev.kind == "file"
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(DevxColors.BgSurface)
                                        .border(1.dp, DevxColors.Border, RoundedCornerShape(10.dp))
                                        .padding(horizontal = 11.dp, vertical = 9.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    if (ev.status == "running") {
                                        CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp, color = DevxColors.AccentBlueLight)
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
                                        Text("+${ev.linesAdded}", color = DevxColors.Success, fontSize = 11.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.SemiBold)
                                    } else if (ev.status == "done") {
                                        Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = DevxColors.Success, modifier = Modifier.size(15.dp))
                                    }
                                }
                            }
                        }
                    }

                    // Bottom Prompt Composer with Stop button
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(DevxColors.BgRail)
                            .border(1.dp, DevxColors.Border)
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        if (selectedProjectId.isNotBlank()) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = if (continueCurrentProject) "Continuing: $selectedProjectId" else "Creating new project",
                                    color = DevxColors.AccentBlueLight,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                Text(
                                    text = if (continueCurrentProject) "Switch to New Project" else "Continue $selectedProjectId",
                                    color = DevxColors.TextSecondary,
                                    fontSize = 11.sp,
                                    modifier = Modifier.clickable { continueCurrentProject = !continueCurrentProject }
                                )
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedTextField(
                                value = agentPrompt,
                                onValueChange = { agentPrompt = it },
                                modifier = Modifier.weight(1f),
                                maxLines = 4,
                                enabled = !isBuilding,
                                placeholder = {
                                    Text(
                                        if (!runtimeState.connected) {
                                            "Load a model in Models first..."
                                        } else if (continueCurrentProject && selectedProjectId.isNotBlank()) {
                                            "Ask ${runtimeState.modelName.take(18)} to edit $selectedProjectId..."
                                        } else {
                                            "Describe the app you want AI to code..."
                                        },
                                        fontSize = 13.sp
                                    )
                                },
                                colors = devxTextFieldColors(),
                                shape = RoundedCornerShape(14.dp)
                            )
                            if (isBuilding) {
                                Button(
                                    onClick = { stopActiveBuild() },
                                    colors = ButtonDefaults.buttonColors(containerColor = DevxColors.Danger),
                                    shape = RoundedCornerShape(12.dp),
                                    contentPadding = PaddingValues(14.dp)
                                ) {
                                    Icon(Icons.Filled.Stop, contentDescription = "Stop", tint = Color.White, modifier = Modifier.size(18.dp))
                                }
                            } else {
                                Button(
                                    onClick = { runLiveBuild(agentPrompt) },
                                    enabled = agentPrompt.isNotBlank() && runtimeState.connected,
                                    colors = ButtonDefaults.buttonColors(containerColor = DevxColors.AccentBlue),
                                    shape = RoundedCornerShape(12.dp),
                                    contentPadding = PaddingValues(14.dp)
                                ) {
                                    Icon(Icons.Filled.ArrowUpward, contentDescription = "Build", tint = Color.White, modifier = Modifier.size(18.dp))
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // APK Workflow Modal
    if (showApkDialog && selectedProjectId.isNotBlank()) {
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

    // New Empty Project Dialog (no fake starter app)
    if (showNewProjectDialog) {
        AlertDialog(
            onDismissRequest = { showNewProjectDialog = false },
            containerColor = DevxColors.BgSurface,
            title = { Text("New Empty Project", color = DevxColors.TextPrimary) },
            text = {
                OutlinedTextField(
                    value = newProjectName,
                    onValueChange = { newProjectName = it },
                    label = { Text("Project Name") },
                    placeholder = { Text("my-app") },
                    singleLine = true,
                    colors = devxTextFieldColors()
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        val name = newProjectName.ifBlank { "project-${System.currentTimeMillis() % 1000}" }
                        showNewProjectDialog = false
                        newProjectName = ""
                        scope.launch {
                            val created = withContext(Dispatchers.IO) { workspaceManager.createEmptyProject(name) }
                            onProjectsChanged()
                            onSelectProject(created.id)
                            continueCurrentProject = true
                            refreshProjectWorkspace(created.id)
                            onChangeTab("builder")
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
    if (showNewFileDialog && selectedProjectId.isNotBlank()) {
        AlertDialog(
            onDismissRequest = { showNewFileDialog = false },
            containerColor = DevxColors.BgSurface,
            title = { Text("New File", color = DevxColors.TextPrimary) },
            text = {
                OutlinedTextField(
                    value = newFilePath,
                    onValueChange = { newFilePath = it },
                    label = { Text("File Path") },
                    placeholder = { Text("index.html") },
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
                                withContext(Dispatchers.IO) { workspaceManager.writeFile(selectedProjectId, cleanPath, "") }
                                selectedFilePath = cleanPath
                                editorContent = ""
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
                ) { Text("Delete", color = Color.White) }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteFile = null }) { Text("Cancel", color = DevxColors.TextSecondary) }
            }
        )
    }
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
                setBackgroundColor(android.graphics.Color.WHITE)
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
