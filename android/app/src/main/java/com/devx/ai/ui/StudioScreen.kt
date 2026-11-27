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
import androidx.compose.material.icons.filled.InsertDriveFile
import androidx.compose.material.icons.filled.OpenInBrowser
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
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
import com.devx.ai.preview.LocalPreviewServer
import com.devx.ai.workflow.AndroidWorkflowGenerator
import com.devx.ai.workspace.AgentExecutionPlan
import com.devx.ai.workspace.WorkspaceManager
import com.devx.ai.workspace.WorkspaceProject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun StudioScreen(
    workspaceManager: WorkspaceManager,
    localPreviewServer: LocalPreviewServer,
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

    // Builder state
    var agentPrompt by remember { mutableStateOf("") }
    var activePlan by remember { mutableStateOf<AgentExecutionPlan?>(null) }
    var isBuilding by remember { mutableStateOf(false) }
    var statusBanner by remember { mutableStateOf<String?>(null) }

    // Local Server Preview state
    var previewVersion by remember { mutableIntStateOf(0) }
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

    // APK CI state
    var workflowYaml by remember { mutableStateOf("") }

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
                localPreviewServer.activeProjectDir = dir
                localPreviewServer.activeEntryPath = entry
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
            previewServerUrl = if (serverUp) localPreviewServer.getPreviewUrl(filesTriple.second, nextVersion) else ""
            workflowYaml = wfTriple.first
            if (selectedFilePath != wfTriple.second || !editorDirty) {
                selectedFilePath = wfTriple.second
                editorContent = wfTriple.third
                editorDirty = false
            }
        }
    }

    LaunchedEffect(selectedProjectId, projects.size, activeTab) {
        refreshProjectWorkspace(selectedProjectId)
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
                                text = {
                                    Text(p.id, color = DevxColors.TextPrimary, fontSize = 13.sp)
                                },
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
                                text = previewServerUrl.substringBefore("?v=").ifBlank { "http://127.0.0.1:4173/" },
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
                            reloadKey = previewVersion,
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
                                Text("No preview ready yet", color = DevxColors.TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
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
                    // File Strip + New File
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
                // Clean Google AI Studio Build Canvas (Prompt-First at bottom!)
                Column(modifier = Modifier.fillMaxSize()) {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        val plan = activePlan
                        if (plan == null) {
                            item {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(top = 24.dp),
                                    verticalArrangement = Arrangement.spacedBy(14.dp)
                                ) {
                                    Text(
                                        "What do you want to build?",
                                        color = DevxColors.TextPrimary,
                                        fontSize = 22.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Text(
                                        "Describe your app below. DEVX creates the files, starts the local preview server, and adds an error-free Android APK workflow.",
                                        color = DevxColors.TextSecondary,
                                        fontSize = 13.sp,
                                        lineHeight = 19.sp
                                    )
                                    Spacer(Modifier.height(4.dp))
                                    listOf(
                                        "Create an Android video editor app",
                                        "Build a Tamil & English task tracker app",
                                        "Build an offline expense tracker app"
                                    ).forEach { sample ->
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(DevxCardShape)
                                                .background(DevxColors.BgSurface)
                                                .border(1.dp, DevxColors.Border, DevxCardShape)
                                                .clickable { agentPrompt = sample }
                                                .padding(horizontal = 14.dp, vertical = 12.dp),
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
                            item {
                                Card(
                                    colors = devxCardColors(),
                                    border = devxCardBorder(highlight = true),
                                    shape = DevxCardShape
                                ) {
                                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(plan.projectId, color = DevxColors.TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                                                Text(plan.prompt, color = DevxColors.TextSecondary, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                            }
                                            if (!plan.awaitingApproval) {
                                                Button(
                                                    onClick = { onChangeTab("preview") },
                                                    colors = ButtonDefaults.buttonColors(containerColor = DevxColors.AccentBlue),
                                                    shape = DevxButtonShape
                                                ) {
                                                    Icon(Icons.Filled.Visibility, contentDescription = null, modifier = Modifier.size(15.dp))
                                                    Spacer(Modifier.width(5.dp))
                                                    Text("Preview", fontSize = 12.sp)
                                                }
                                            }
                                        }

                                        if (plan.awaitingApproval) {
                                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                Button(
                                                    onClick = {
                                                        isBuilding = true
                                                        scope.launch {
                                                            val done = workspaceManager.approveAndExecutePlan(plan)
                                                            activePlan = done
                                                            isBuilding = false
                                                            onProjectsChanged()
                                                            onSelectProject(done.projectId)
                                                            refreshProjectWorkspace(done.projectId)
                                                            onAudit("agent_build", "agent", "Built ${done.projectId}", "ok")
                                                            onChangeTab("preview")
                                                        }
                                                    },
                                                    enabled = !isBuilding,
                                                    colors = ButtonDefaults.buttonColors(containerColor = DevxColors.AccentBlue),
                                                    shape = DevxButtonShape
                                                ) {
                                                    Text(if (isBuilding) "Building..." else "Approve & Build App", fontSize = 13.sp)
                                                }
                                                OutlinedButton(
                                                    onClick = { activePlan = null },
                                                    shape = DevxButtonShape,
                                                    border = devxCardBorder()
                                                ) {
                                                    Text("Cancel", color = DevxColors.TextSecondary, fontSize = 13.sp)
                                                }
                                            }
                                        } else if (plan.summary.isNotBlank()) {
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = DevxColors.Success, modifier = Modifier.size(16.dp))
                                                Spacer(Modifier.width(6.dp))
                                                Text(plan.summary, color = DevxColors.Success, fontSize = 12.sp)
                                            }
                                        }

                                        plan.steps.forEach { step ->
                                            val dotColor = when (step.status) {
                                                "completed" -> DevxColors.Success
                                                "awaiting_approval" -> DevxColors.Warning
                                                else -> DevxColors.TextMuted
                                            }
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Box(
                                                    modifier = Modifier
                                                        .size(7.dp)
                                                        .clip(CircleShape)
                                                        .background(dotColor)
                                                )
                                                Spacer(Modifier.width(8.dp))
                                                Text(
                                                    "${step.index}. ${step.title}",
                                                    color = DevxColors.TextPrimary,
                                                    fontSize = 12.sp,
                                                    modifier = Modifier.weight(1f)
                                                )
                                                Text(step.role.removeSuffix(" Agent"), color = DevxColors.TextMuted, fontSize = 10.sp)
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
                            onClick = {
                                if (agentPrompt.isNotBlank() && !isBuilding) {
                                    activePlan = workspaceManager.planAutonomousBuild(agentPrompt)
                                    onAudit("agent_plan", "agent", "Planned: ${agentPrompt.take(60)}", "ok")
                                }
                            },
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

    // APK Workflow Modal (Clean 1-tap access without cluttering main tabs)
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
                        label = { Text("Description") },
                        placeholder = { Text("What should it build?") },
                        minLines = 2,
                        colors = devxTextFieldColors()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val name = newProjectName.ifBlank { "devx-app-${System.currentTimeMillis() % 1000}" }
                        val desc = newProjectPrompt.ifBlank { "DEVX AI App" }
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

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun LiveLocalServerWebView(
    serverUrl: String,
    fallbackHtml: String,
    reloadKey: Int,
    onConsoleLog: (String) -> Unit,
    modifier: Modifier = Modifier
) {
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
                tag = reloadKey
            }
        },
        update = { webView ->
            if (webView.tag != reloadKey) {
                webView.tag = reloadKey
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
