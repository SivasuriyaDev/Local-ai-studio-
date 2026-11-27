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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.InsertDriveFile
import androidx.compose.material.icons.filled.OpenInBrowser
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.Warning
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
import androidx.compose.foundation.shape.CircleShape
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
import kotlinx.coroutines.launch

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
    var fileSearchQuery by remember { mutableStateOf("") }
    var searchHits by remember { mutableStateOf<List<Triple<String, Int, String>>>(emptyList()) }
    var showNewFileDialog by remember { mutableStateOf(false) }
    var newFilePath by remember { mutableStateOf("") }
    var pendingDeleteFile by remember { mutableStateOf<String?>(null) }

    // APK CI state
    var workflowYaml by remember { mutableStateOf("") }

    fun refreshProjectWorkspace(projId: String) {
        if (projId.isBlank()) return
        val dir = workspaceManager.projectDir(projId)
        val files = workspaceManager.listRelativeFiles(dir)
        projectFiles = files
        val (entry, html) = workspaceManager.findPreviewHtml(projId)
        previewEntryPath = entry
        previewHtml = html

        // Bind embedded loopback HTTP dev server directly to this project folder
        if (!localPreviewServer.isRunning()) {
            localPreviewServer.start(4173)
        }
        localPreviewServer.activeProjectDir = dir
        localPreviewServer.activeEntryPath = entry
        val nextVersion = previewVersion + 1
        previewVersion = nextVersion
        previewServerUrl = if (localPreviewServer.isRunning()) {
            localPreviewServer.getPreviewUrl(entry, nextVersion)
        } else {
            ""
        }

        val wf = workspaceManager.readFile(projId, ".github/workflows/build-android-apk.yml")
        workflowYaml = wf
        val currentPath = selectedFilePath
        if (currentPath == null || currentPath !in files) {
            val defaultFile = files.firstOrNull { it == "preview/index.html" }
                ?: files.firstOrNull { it.endsWith(".kt") }
                ?: files.firstOrNull()
            selectedFilePath = defaultFile
            editorContent = if (defaultFile != null) workspaceManager.readFile(projId, defaultFile) else ""
            editorDirty = false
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
        // Studio Project & Mode Toolbar (Google AI Studio Build Style)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(DevxColors.BgRail)
                .padding(horizontal = 12.dp, vertical = 10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Box {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(DevxColors.BgSurface)
                            .border(1.dp, DevxColors.BorderStrong, RoundedCornerShape(10.dp))
                            .clickable { projectDropdownOpen = true }
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            Icons.Filled.AutoAwesome,
                            contentDescription = null,
                            tint = DevxColors.AccentBlueLight,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = selectedProjectId.ifBlank { "Select Project" },
                            color = DevxColors.TextPrimary,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    DropdownMenu(
                        expanded = projectDropdownOpen,
                        onDismissRequest = { projectDropdownOpen = false },
                        containerColor = DevxColors.BgSurface
                    ) {
                        projects.forEach { p ->
                            DropdownMenuItem(
                                text = {
                                    Column {
                                        Text(p.id, color = DevxColors.TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                                        Text(
                                            "${p.fileCount} files" + (if (p.hasPreview) " · Preview" else "") + (if (p.hasApkWorkflow) " · APK CI" else ""),
                                            color = DevxColors.TextSecondary,
                                            fontSize = 11.sp
                                        )
                                    }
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

                OutlinedButton(
                    onClick = { showNewProjectDialog = true },
                    shape = DevxButtonShape,
                    border = devxCardBorder(),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    Icon(Icons.Filled.Add, contentDescription = null, tint = DevxColors.AccentBlueLight, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("New App", color = DevxColors.TextPrimary, fontSize = 12.sp)
                }
            }

            Spacer(Modifier.height(10.dp))

            // Segmented Tabs: Builder | Preview | Code | APK CI
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(DevxColors.BgCanvas)
                    .border(1.dp, DevxColors.Border, RoundedCornerShape(10.dp))
                    .padding(3.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                val tabs = listOf(
                    Triple("builder", "Builder", Icons.Filled.AutoAwesome),
                    Triple("preview", "Preview", Icons.Filled.Visibility),
                    Triple("code", "Code", Icons.Filled.Code),
                    Triple("apk", "APK CI", Icons.Filled.Build)
                )
                tabs.forEach { (id, label, icon) ->
                    val selected = activeTab == id
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (selected) DevxColors.BgElevated else Color.Transparent)
                            .clickable {
                                onChangeTab(id)
                                if (id == "preview" || id == "apk") refreshProjectWorkspace(selectedProjectId)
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
                        Spacer(Modifier.width(4.dp))
                        Text(
                            label,
                            color = if (selected) DevxColors.TextPrimary else DevxColors.TextSecondary,
                            fontSize = 11.sp,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                            maxLines = 1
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
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    statusBanner.orEmpty(),
                    color = DevxColors.AccentBlueLight,
                    fontSize = 12.sp,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    "Dismiss",
                    color = DevxColors.TextPrimary,
                    fontSize = 11.sp,
                    modifier = Modifier.clickable { statusBanner = null }
                )
            }
        }

        when (activeTab) {
            "builder" -> {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    item {
                        Card(colors = devxCardColors(), border = devxCardBorder(), shape = DevxCardShape) {
                            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text(
                                    "Autonomous Android App Builder",
                                    color = DevxColors.TextPrimary,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    "Describe the app you want to create. DEVX generates a 10-step agent plan, writes real Kotlin/Compose files + interactive Preview + error-free Node-24 APK GitHub Actions workflow.",
                                    color = DevxColors.TextSecondary,
                                    fontSize = 12.sp,
                                    lineHeight = 18.sp
                                )

                                Row(
                                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    listOf(
                                        "Create an Android video editor app",
                                        "Build an offline Tamil & English task tracker Android app",
                                        "Build a local expense manager app"
                                    ).forEach { sample ->
                                        Box(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(8.dp))
                                                .background(DevxColors.BgElevated)
                                                .border(1.dp, DevxColors.BorderStrong, RoundedCornerShape(8.dp))
                                                .clickable { agentPrompt = sample }
                                                .padding(horizontal = 10.dp, vertical = 6.dp)
                                        ) {
                                            Text(sample, color = DevxColors.TextPrimary, fontSize = 11.sp)
                                        }
                                    }
                                }

                                OutlinedTextField(
                                    value = agentPrompt,
                                    onValueChange = { agentPrompt = it },
                                    modifier = Modifier.fillMaxWidth(),
                                    minLines = 3,
                                    maxLines = 5,
                                    placeholder = { Text("Example: Create an Android video editor app with multi-track timeline...") },
                                    colors = devxTextFieldColors(),
                                    shape = DevxButtonShape
                                )

                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Button(
                                        onClick = {
                                            if (agentPrompt.isNotBlank()) {
                                                activePlan = workspaceManager.planAutonomousBuild(agentPrompt)
                                                onAudit("agent_plan", "agent", "Planned project for: ${agentPrompt.take(60)}", "ok")
                                            }
                                        },
                                        colors = ButtonDefaults.buttonColors(containerColor = DevxColors.AccentBlue),
                                        shape = DevxButtonShape,
                                        enabled = agentPrompt.isNotBlank() && !isBuilding
                                    ) {
                                        Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("Generate 10-Step Plan", fontSize = 13.sp)
                                    }

                                    OutlinedButton(
                                        onClick = {
                                            val yaml = workspaceManager.injectAndroidWorkflow(selectedProjectId)
                                            workflowYaml = yaml
                                            onProjectsChanged()
                                            statusBanner = "Verified Node-24 APK workflow injected into $selectedProjectId"
                                            onAudit("apk_workflow_inject", "workflow", "Injected build-android-apk.yml into $selectedProjectId", "ok")
                                        },
                                        shape = DevxButtonShape,
                                        border = devxCardBorder()
                                    ) {
                                        Text("+ APK Workflow", color = DevxColors.AccentBlueLight, fontSize = 12.sp)
                                    }
                                }
                            }
                        }
                    }

                    val plan = activePlan
                    if (plan != null) {
                        item {
                            Card(
                                colors = devxCardColors(),
                                border = devxCardBorder(highlight = plan.awaitingApproval),
                                shape = DevxCardShape
                            ) {
                                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column {
                                            Text(
                                                "Execution Plan · ${plan.projectId}",
                                                color = DevxColors.TextPrimary,
                                                fontSize = 14.sp,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                            Text(
                                                "Target: ${plan.target} · 8 Specialized Agent Roles",
                                                color = DevxColors.TextSecondary,
                                                fontSize = 11.sp
                                            )
                                        }
                                        if (!plan.awaitingApproval) {
                                            Button(
                                                onClick = { onChangeTab("preview") },
                                                colors = ButtonDefaults.buttonColors(containerColor = DevxColors.AccentBlue),
                                                shape = DevxButtonShape,
                                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                                            ) {
                                                Text("Open Preview", fontSize = 12.sp)
                                            }
                                        }
                                    }

                                    if (plan.awaitingApproval) {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(10.dp))
                                                .background(DevxColors.WarningBg)
                                                .border(1.dp, DevxColors.Warning, RoundedCornerShape(10.dp))
                                                .padding(12.dp)
                                        ) {
                                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                                Text(
                                                    "Permission Gate: Approve file creation in ${plan.projectId}/?",
                                                    color = DevxColors.Warning,
                                                    fontSize = 12.sp,
                                                    fontWeight = FontWeight.SemiBold
                                                )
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
                                                                statusBanner = done.summary
                                                                onAudit("agent_build", "agent", "Built ${done.projectId} via autonomous agent", "ok")
                                                                onChangeTab("preview")
                                                            }
                                                        },
                                                        enabled = !isBuilding,
                                                        colors = ButtonDefaults.buttonColors(containerColor = DevxColors.AccentBlue),
                                                        shape = DevxButtonShape
                                                    ) {
                                                        Text(if (isBuilding) "Building..." else "Approve & Build App", fontSize = 12.sp)
                                                    }
                                                    OutlinedButton(
                                                        onClick = {
                                                            activePlan = null
                                                            onAudit("agent_denied", "agent", "User denied build plan for ${plan.projectId}", "denied")
                                                        },
                                                        shape = DevxButtonShape,
                                                        border = devxCardBorder()
                                                    ) {
                                                        Text("Deny", color = DevxColors.Danger, fontSize = 12.sp)
                                                    }
                                                }
                                            }
                                        }
                                    }

                                    if (plan.summary.isNotBlank()) {
                                        Text(plan.summary, color = DevxColors.Success, fontSize = 12.sp)
                                    }

                                    plan.steps.forEach { step ->
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(8.dp))
                                                .background(DevxColors.BgCanvas)
                                                .padding(10.dp),
                                            verticalAlignment = Alignment.Top
                                        ) {
                                            val tint = when (step.status) {
                                                "completed" -> DevxColors.Success
                                                "awaiting_approval" -> DevxColors.Warning
                                                else -> DevxColors.TextMuted
                                            }
                                            Text(
                                                "${step.index}.",
                                                color = tint,
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.Bold,
                                                modifier = Modifier.width(22.dp)
                                            )
                                            Column(modifier = Modifier.weight(1f)) {
                                                Row(
                                                    modifier = Modifier.fillMaxWidth(),
                                                    horizontalArrangement = Arrangement.SpaceBetween
                                                ) {
                                                    Text(step.title, color = DevxColors.TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                                                    Text(step.role, color = DevxColors.AccentBlueLight, fontSize = 10.sp)
                                                }
                                                if (step.output.isNotBlank()) {
                                                    Text(step.output, color = DevxColors.TextSecondary, fontSize = 11.sp)
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            "preview" -> {
                Column(modifier = Modifier.fillMaxSize()) {
                    // Local Dev Server Browser Bar (http://127.0.0.1:4173/...)
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(DevxColors.BgSurface)
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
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
                                    text = if (previewServerUrl.isNotBlank()) {
                                        previewServerUrl.substringBefore("?v=")
                                    } else {
                                        "Local preview server starting..."
                                    },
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
                                        runCatching {
                                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(openUrl)))
                                        }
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
                                    contentDescription = "Console Logs",
                                    tint = if (showConsole) DevxColors.AccentBlueLight else DevxColors.TextSecondary,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = if (previewEntryPath != null) {
                                    "Live HTTP Server · ${selectedProjectId}/${previewEntryPath}"
                                } else {
                                    "Live HTTP Server · ${localPreviewServer.getBaseUrl()}"
                                },
                                color = DevxColors.TextSecondary,
                                fontSize = 10.sp,
                                fontFamily = FontFamily.Monospace,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            val entryPath = previewEntryPath
                            if (entryPath != null) {
                                Text(
                                    "Edit HTML",
                                    color = DevxColors.AccentBlueLight,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Medium,
                                    modifier = Modifier
                                        .clickable {
                                            selectedFilePath = entryPath
                                            editorContent = workspaceManager.readFile(selectedProjectId, entryPath)
                                            editorDirty = false
                                            onChangeTab("code")
                                        }
                                        .padding(start = 8.dp)
                                )
                            }
                        }
                    }

                    HorizontalDivider(color = DevxColors.Border)

                    if (previewEntryPath != null && (previewServerUrl.isNotBlank() || previewHtml.isNotBlank())) {
                        LiveLocalServerWebView(
                            serverUrl = previewServerUrl,
                            fallbackHtml = previewHtml,
                            reloadKey = previewVersion,
                            onConsoleLog = { line ->
                                consoleLogs = (consoleLogs + line).takeLast(40)
                            },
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
                            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text("No HTML preview in $selectedProjectId yet", color = DevxColors.TextPrimary, fontWeight = FontWeight.SemiBold)
                                Text(
                                    "Generate a live preview/index.html now and serve it instantly on ${localPreviewServer.getBaseUrl().ifBlank { "http://127.0.0.1:4173" }}.",
                                    color = DevxColors.TextSecondary,
                                    fontSize = 12.sp
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Button(
                                        onClick = {
                                            workspaceManager.ensurePreviewHtml(selectedProjectId)
                                            onProjectsChanged()
                                            refreshProjectWorkspace(selectedProjectId)
                                            statusBanner = "Generated preview/index.html — serving live on ${localPreviewServer.getBaseUrl()}"
                                        },
                                        colors = ButtonDefaults.buttonColors(containerColor = DevxColors.AccentBlue),
                                        shape = DevxButtonShape
                                    ) {
                                        Text("Generate Live Preview")
                                    }
                                    OutlinedButton(
                                        onClick = { onChangeTab("builder") },
                                        shape = DevxButtonShape,
                                        border = devxCardBorder()
                                    ) {
                                        Text("Builder", color = DevxColors.TextPrimary)
                                    }
                                }
                            }
                        }
                    }

                    if (showConsole) {
                        HorizontalDivider(color = DevxColors.Border)
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(130.dp)
                                .background(DevxColors.BgRail)
                                .padding(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("WebView Console (${consoleLogs.size})", color = DevxColors.AccentBlueLight, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                                Text(
                                    "Clear",
                                    color = DevxColors.TextSecondary,
                                    fontSize = 10.sp,
                                    modifier = Modifier.clickable { consoleLogs = emptyList() }
                                )
                            }
                            Spacer(Modifier.height(4.dp))
                            LazyColumn(modifier = Modifier.fillMaxSize()) {
                                if (consoleLogs.isEmpty()) {
                                    item {
                                        Text("No console logs or errors yet.", color = DevxColors.TextMuted, fontSize = 11.sp, fontFamily = FontFamily.Monospace)
                                    }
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
                    // Search + New File Bar
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedTextField(
                            value = fileSearchQuery,
                            onValueChange = { q ->
                                fileSearchQuery = q
                                searchHits = workspaceManager.searchAcrossFiles(selectedProjectId, q)
                            },
                            modifier = Modifier.weight(1f),
                            singleLine = true,
                            leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null, tint = DevxColors.TextSecondary, modifier = Modifier.size(18.dp)) },
                            placeholder = { Text("Search across project files...", fontSize = 12.sp) },
                            colors = devxTextFieldColors(),
                            shape = DevxButtonShape
                        )
                        OutlinedButton(
                            onClick = { showNewFileDialog = true },
                            shape = DevxButtonShape,
                            border = devxCardBorder(),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 12.dp)
                        ) {
                            Icon(Icons.Filled.Add, contentDescription = "New File", tint = DevxColors.AccentBlueLight, modifier = Modifier.size(18.dp))
                        }
                    }

                    if (searchHits.isNotEmpty()) {
                        Card(colors = devxCardColors(elevated = true), border = devxCardBorder(), shape = DevxCardShape) {
                            Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text("Search Matches (${searchHits.size})", color = DevxColors.AccentBlueLight, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                                searchHits.take(6).forEach { (path, lineNum, snippet) ->
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(6.dp))
                                            .clickable {
                                                selectedFilePath = path
                                                editorContent = workspaceManager.readFile(selectedProjectId, path)
                                                editorDirty = false
                                                fileSearchQuery = ""
                                                searchHits = emptyList()
                                            }
                                            .padding(6.dp)
                                    ) {
                                        Text("$path:$lineNum", color = DevxColors.TextPrimary, fontSize = 11.sp, fontFamily = FontFamily.Monospace)
                                        Text(snippet, color = DevxColors.TextSecondary, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                }
                            }
                        }
                    }

                    // Horizontal File Selector Strip
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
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
                                        editorContent = workspaceManager.readFile(selectedProjectId, file)
                                        editorDirty = false
                                    }
                                    .padding(horizontal = 10.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    Icons.Filled.InsertDriveFile,
                                    contentDescription = null,
                                    tint = if (isSelected) DevxColors.AccentBlueLight else DevxColors.TextSecondary,
                                    modifier = Modifier.size(14.dp)
                                )
                                Spacer(Modifier.width(5.dp))
                                Text(
                                    file.substringAfterLast('/'),
                                    color = if (isSelected) DevxColors.TextPrimary else DevxColors.TextSecondary,
                                    fontSize = 12.sp,
                                    fontFamily = FontFamily.Monospace
                                )
                            }
                        }
                    }

                    // Active File Toolbar + Editor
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
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                IconButton(
                                    onClick = {
                                        val target = selectedFilePath ?: return@IconButton
                                        if (settings.askBeforeDeleteFiles) {
                                            pendingDeleteFile = target
                                        } else {
                                            workspaceManager.deleteFile(selectedProjectId, target)
                                            selectedFilePath = null
                                            refreshProjectWorkspace(selectedProjectId)
                                            onProjectsChanged()
                                            onAudit("delete_file", "workspace", "Deleted $target", "ok")
                                        }
                                    }
                                ) {
                                    Icon(Icons.Filled.Delete, contentDescription = "Delete File", tint = DevxColors.Danger, modifier = Modifier.size(18.dp))
                                }
                                Button(
                                    onClick = {
                                        val target = selectedFilePath ?: return@Button
                                        workspaceManager.writeFile(selectedProjectId, target, editorContent)
                                        editorDirty = false
                                        refreshProjectWorkspace(selectedProjectId)
                                        statusBanner = "Saved $target"
                                        onAudit("save_file", "workspace", "Saved $selectedProjectId/$target", "ok")
                                    },
                                    enabled = editorDirty,
                                    colors = ButtonDefaults.buttonColors(containerColor = DevxColors.AccentBlue),
                                    shape = DevxButtonShape,
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                                ) {
                                    Icon(Icons.Filled.Save, contentDescription = null, modifier = Modifier.size(15.dp))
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

            "apk" -> {
                val report = remember(workflowYaml) {
                    if (workflowYaml.isBlank()) null else AndroidWorkflowGenerator.validate(workflowYaml)
                }
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Card(colors = devxCardColors(), border = devxCardBorder(), shape = DevxCardShape) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text(
                                "GitHub Actions Android APK Workflow",
                                color = DevxColors.TextPrimary,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                "Auto-generates Node 24 compatible .github/workflows/build-android-apk.yml with native runner sdkmanager, Gradle 8.11.1 wrapper bootstrap, and safe GITHUB_OUTPUT signing checks (zero secrets.* in if: errors).",
                                color = DevxColors.TextSecondary,
                                fontSize = 12.sp,
                                lineHeight = 18.sp
                            )

                            if (report != null) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(if (report.valid) DevxColors.SuccessBg else DevxColors.DangerBg)
                                        .padding(10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        if (report.valid) Icons.Filled.CheckCircle else Icons.Filled.Error,
                                        contentDescription = null,
                                        tint = if (report.valid) DevxColors.Success else DevxColors.Danger,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        if (report.valid) {
                                            "Verified: 0 errors, 0 warnings (Node 24 ready)"
                                        } else {
                                            "${report.errorCount} error(s), ${report.warningCount} warning(s) detected"
                                        },
                                        color = if (report.valid) DevxColors.Success else DevxColors.Danger,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                                report.issues.forEach { issue ->
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon(
                                            if (issue.severity == "error") Icons.Filled.Error else Icons.Filled.Warning,
                                            contentDescription = null,
                                            tint = if (issue.severity == "error") DevxColors.Danger else DevxColors.Warning,
                                            modifier = Modifier.size(14.dp)
                                        )
                                        Spacer(Modifier.width(6.dp))
                                        Text(issue.message, color = DevxColors.TextPrimary, fontSize = 11.sp)
                                    }
                                }
                            }

                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(
                                    onClick = {
                                        val yaml = workspaceManager.injectAndroidWorkflow(selectedProjectId)
                                        workflowYaml = yaml
                                        onProjectsChanged()
                                        statusBanner = "Wrote verified .github/workflows/build-android-apk.yml"
                                        onAudit("workflow_autofix", "workflow", "Generated verified APK workflow for $selectedProjectId", "ok")
                                    },
                                    colors = ButtonDefaults.buttonColors(containerColor = DevxColors.AccentBlue),
                                    shape = DevxButtonShape
                                ) {
                                    Text(if (workflowYaml.isBlank()) "Add APK Workflow" else "Auto-Fix & Regenerate", fontSize = 12.sp)
                                }
                                if (workflowYaml.isNotBlank()) {
                                    OutlinedButton(
                                        onClick = {
                                            clipboard.setText(AnnotatedString(workflowYaml))
                                            statusBanner = "Copied build-android-apk.yml to clipboard"
                                        },
                                        shape = DevxButtonShape,
                                        border = devxCardBorder()
                                    ) {
                                        Icon(Icons.Filled.ContentCopy, contentDescription = null, tint = DevxColors.AccentBlueLight, modifier = Modifier.size(15.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("Copy YAML", color = DevxColors.TextPrimary, fontSize = 12.sp)
                                    }
                                }
                            }
                        }
                    }

                    if (workflowYaml.isNotBlank()) {
                        Card(colors = devxCardColors(), border = devxCardBorder(), shape = DevxCardShape) {
                            Column(modifier = Modifier.padding(12.dp)) {
                                Text(".github/workflows/build-android-apk.yml", color = DevxColors.AccentBlueLight, fontSize = 11.sp, fontFamily = FontFamily.Monospace)
                                Spacer(Modifier.height(8.dp))
                                Text(
                                    workflowYaml,
                                    color = DevxColors.TextPrimary,
                                    fontSize = 11.sp,
                                    lineHeight = 16.sp,
                                    fontFamily = FontFamily.Monospace
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    // New Project Dialog
    if (showNewProjectDialog) {
        AlertDialog(
            onDismissRequest = { showNewProjectDialog = false },
            containerColor = DevxColors.BgSurface,
            title = { Text("Create New Android Project", color = DevxColors.TextPrimary) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = newProjectName,
                        onValueChange = { newProjectName = it },
                        label = { Text("Project Folder Name") },
                        placeholder = { Text("my-android-app") },
                        singleLine = true,
                        colors = devxTextFieldColors()
                    )
                    OutlinedTextField(
                        value = newProjectPrompt,
                        onValueChange = { newProjectPrompt = it },
                        label = { Text("What should it build?") },
                        placeholder = { Text("Video editor, notes app, calculator...") },
                        minLines = 2,
                        colors = devxTextFieldColors()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val name = newProjectName.ifBlank { "devx-app-${System.currentTimeMillis() % 1000}" }
                        val desc = newProjectPrompt.ifBlank { "Custom DEVX AI Android App" }
                        showNewProjectDialog = false
                        newProjectName = ""
                        newProjectPrompt = ""
                        scope.launch {
                            workspaceManager.createProjectFromPrompt(name, desc)
                            onProjectsChanged()
                            val clean = name.lowercase().replace(Regex("[^a-z0-9_-]+"), "-").trim('-')
                            onSelectProject(clean)
                            refreshProjectWorkspace(clean)
                            statusBanner = "Created project $clean with live Preview & APK workflow"
                            onAudit("create_project", "workspace", "Created $clean", "ok")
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
            title = { Text("New File in $selectedProjectId", color = DevxColors.TextPrimary) },
            text = {
                OutlinedTextField(
                    value = newFilePath,
                    onValueChange = { newFilePath = it },
                    label = { Text("Relative File Path") },
                    placeholder = { Text("app/src/main/java/Utils.kt") },
                    singleLine = true,
                    colors = devxTextFieldColors()
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        val cleanPath = newFilePath.trim().trimStart('/')
                        if (cleanPath.isNotEmpty()) {
                            workspaceManager.writeFile(selectedProjectId, cleanPath, "// Created by DEVX AI\n")
                            selectedFilePath = cleanPath
                            editorContent = "// Created by DEVX AI\n"
                            editorDirty = false
                            refreshProjectWorkspace(selectedProjectId)
                            onProjectsChanged()
                            onAudit("create_file", "workspace", "Created $selectedProjectId/$cleanPath", "ok")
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
            title = { Text("Delete File?", color = DevxColors.TextPrimary) },
            text = { Text("Permanently delete $target from $selectedProjectId?", color = DevxColors.TextSecondary) },
            confirmButton = {
                Button(
                    onClick = {
                        workspaceManager.deleteFile(selectedProjectId, target)
                        selectedFilePath = null
                        pendingDeleteFile = null
                        refreshProjectWorkspace(selectedProjectId)
                        onProjectsChanged()
                        onAudit("delete_file", "workspace", "Deleted $selectedProjectId/$target", "ok")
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
