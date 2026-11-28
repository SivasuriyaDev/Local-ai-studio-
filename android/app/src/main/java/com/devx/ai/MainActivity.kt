package com.devx.ai

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountTree
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.ChatBubbleOutline
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.devx.ai.data.AuditLogEntity
import com.devx.ai.data.DevxDatabase
import com.devx.ai.data.SettingsStore
import com.devx.ai.engine.ActiveRuntimeState
import com.devx.ai.engine.LlamaBridge
import com.devx.ai.engine.LocalInferenceClient
import com.devx.ai.git.JGitManager
import com.devx.ai.github.GitHubApiClient
import com.devx.ai.github.GitHubAuthManager
import com.devx.ai.preview.LocalPreviewServer
import com.devx.ai.research.ResearchClient
import com.devx.ai.terminal.LocalShellRunner
import com.devx.ai.ui.ChatScreen
import com.devx.ai.ui.DevxColors
import com.devx.ai.ui.DevxTheme
import com.devx.ai.ui.GitHubScreen
import com.devx.ai.ui.ModelsScreen
import com.devx.ai.ui.MoreToolsScreen
import com.devx.ai.ui.StudioScreen
import com.devx.ai.workspace.WorkspaceManager
import com.devx.ai.workspace.WorkspaceProject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private data class NavDestination(
    val id: String,
    val label: String,
    val icon: ImageVector
)

class MainActivity : ComponentActivity() {
    private var localPreviewServer: LocalPreviewServer? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val db = DevxDatabase.getInstance(applicationContext)
        val settingsStore = SettingsStore(applicationContext)
        val llamaBridge = LlamaBridge(applicationContext)
        val inferenceClient = LocalInferenceClient(applicationContext)
        val gitManager = JGitManager()
        val authManager = GitHubAuthManager(applicationContext)
        val githubApi = GitHubApiClient()
        val researchClient = ResearchClient()
        val workspaceManager = WorkspaceManager(applicationContext, gitManager)
        val shellRunner = LocalShellRunner(gitManager)

        val previewServer = LocalPreviewServer(workspaceManager.workspaceRoot).also {
            localPreviewServer = it
            it.startAsync(4173)
        }

        setContent {
            DevxAppRoot(
                db = db,
                settingsStore = settingsStore,
                llamaBridge = llamaBridge,
                inferenceClient = inferenceClient,
                localPreviewServer = previewServer,
                gitManager = gitManager,
                authManager = authManager,
                githubApi = githubApi,
                researchClient = researchClient,
                workspaceManager = workspaceManager,
                shellRunner = shellRunner
            )
        }
    }

    override fun onDestroy() {
        localPreviewServer?.stop()
        localPreviewServer = null
        super.onDestroy()
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DevxAppRoot(
    db: DevxDatabase,
    settingsStore: SettingsStore,
    llamaBridge: LlamaBridge,
    inferenceClient: LocalInferenceClient,
    localPreviewServer: LocalPreviewServer,
    gitManager: JGitManager,
    authManager: GitHubAuthManager,
    githubApi: GitHubApiClient,
    researchClient: ResearchClient,
    workspaceManager: WorkspaceManager,
    shellRunner: LocalShellRunner
) {
    val scope = rememberCoroutineScope()

    var activeNav by remember { mutableStateOf("studio") }
    var studioTab by remember { mutableStateOf("builder") }
    var settings by remember { mutableStateOf(settingsStore.load()) }
    var runtimeState by remember { mutableStateOf(ActiveRuntimeState()) }
    var projects by remember { mutableStateOf<List<WorkspaceProject>>(emptyList()) }
    var selectedProjectId by remember { mutableStateOf(settings.lastProjectId) }

    fun persistSelectedProject(id: String) {
        selectedProjectId = id
        if (id.isNotBlank() && settings.lastProjectId != id) {
            val updated = settings.copy(lastProjectId = id)
            settings = updated
            settingsStore.save(updated)
        }
    }

    fun refreshProjects() {
        scope.launch {
            val list = withContext(Dispatchers.IO) {
                runCatching { workspaceManager.listProjects() }.getOrDefault(emptyList())
            }
            projects = list
            if (selectedProjectId.isBlank() || list.none { it.id == selectedProjectId }) {
                val remembered = settings.lastProjectId.takeIf { id -> id.isNotBlank() && list.any { it.id == id } }
                persistSelectedProject(remembered ?: list.firstOrNull()?.id.orEmpty())
            }
        }
    }

    fun recordAudit(action: String, category: String, detail: String, outcome: String) {
        scope.launch(Dispatchers.IO) {
            runCatching {
                db.auditDao().insert(
                    AuditLogEntity(
                        action = action,
                        category = category,
                        detail = detail,
                        outcome = outcome
                    )
                )
            }
        }
    }

    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) {
            runCatching { DevxDatabase.seedDefaultsIfEmpty(db) }
        }
        refreshProjects()
        if (settings.localEndpointUrl.isNotBlank()) {
            runCatching {
                inferenceClient.probeLocalServer(settings.localEndpointUrl).onSuccess { modelId ->
                    runtimeState = ActiveRuntimeState(
                        connected = true,
                        mode = "local_http",
                        modelName = modelId,
                        endpointUrl = settings.localEndpointUrl,
                        statusMessage = "Connected to $modelId"
                    )
                }
            }
        }
    }

    val destinations = remember {
        listOf(
            NavDestination("studio", "Build", Icons.Filled.AutoAwesome),
            NavDestination("chat", "Chat", Icons.Filled.ChatBubbleOutline),
            NavDestination("github", "GitHub", Icons.Filled.AccountTree),
            NavDestination("models", "Models", Icons.Filled.Memory)
        )
    }

    DevxTheme(darkTheme = settings.darkTheme) {
    Scaffold(
        containerColor = DevxColors.BgCanvas,
        topBar = {
            Column {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = DevxColors.BgRail,
                        titleContentColor = DevxColors.TextPrimary
                    ),
                    title = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier
                                    .size(28.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(DevxColors.AccentBlue),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    "DX",
                                    color = Color.White,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            Spacer(Modifier.width(9.dp))
                            Text(
                                "DEVX AI",
                                fontSize = 16.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = DevxColors.TextPrimary
                            )
                        }
                    },
                    actions = {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .clip(RoundedCornerShape(9.dp))
                                .background(DevxColors.BgSurface)
                                .border(
                                    1.dp,
                                    if (runtimeState.connected) DevxColors.Success else DevxColors.Border,
                                    RoundedCornerShape(9.dp)
                                )
                                .clickable { activeNav = "models" }
                                .padding(horizontal = 10.dp, vertical = 6.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(
                                        when {
                                            settings.offlineMode -> DevxColors.Warning
                                            runtimeState.connected -> DevxColors.Success
                                            else -> DevxColors.TextMuted
                                        }
                                    )
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = when {
                                    settings.offlineMode -> "Offline"
                                    runtimeState.connected -> runtimeState.modelName.take(12)
                                    else -> "Add AI"
                                },
                                color = DevxColors.TextPrimary,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium
                            )
                        }

                        IconButton(
                            onClick = {
                                val updated = settings.copy(darkTheme = !settings.darkTheme)
                                settings = updated
                                settingsStore.save(updated)
                            }
                        ) {
                            Icon(
                                if (settings.darkTheme) Icons.Filled.LightMode else Icons.Filled.DarkMode,
                                contentDescription = "Toggle Light / Dark Theme",
                                tint = DevxColors.TextSecondary,
                                modifier = Modifier.size(19.dp)
                            )
                        }

                        IconButton(
                            onClick = { activeNav = if (activeNav == "more") "studio" else "more" }
                        ) {
                            Icon(
                                Icons.Filled.Tune,
                                contentDescription = "Tools & Settings",
                                tint = if (activeNav == "more") DevxColors.AccentBlueLight else DevxColors.TextSecondary,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                )
                HorizontalDivider(color = DevxColors.Border)
            }
        },
        bottomBar = {
            Column {
                HorizontalDivider(color = DevxColors.Border)
                NavigationBar(
                    containerColor = DevxColors.BgRail,
                    tonalElevation = 0.dp
                ) {
                    destinations.forEach { dest ->
                        val selected = activeNav == dest.id
                        NavigationBarItem(
                            selected = selected,
                            onClick = { activeNav = dest.id },
                            icon = {
                                Icon(
                                    dest.icon,
                                    contentDescription = dest.label,
                                    modifier = Modifier.size(21.dp)
                                )
                            },
                            label = {
                                Text(
                                    dest.label,
                                    fontSize = 11.sp,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
                                )
                            },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = DevxColors.AccentBlueLight,
                                selectedTextColor = DevxColors.AccentBlueLight,
                                indicatorColor = DevxColors.AccentBlueBg,
                                unselectedIconColor = DevxColors.TextSecondary,
                                unselectedTextColor = DevxColors.TextSecondary
                            )
                        )
                    }
                }
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            when (activeNav) {
                "studio" -> StudioScreen(
                    db = db,
                    workspaceManager = workspaceManager,
                    localPreviewServer = localPreviewServer,
                    llamaBridge = llamaBridge,
                    inferenceClient = inferenceClient,
                    runtimeState = runtimeState,
                    settings = settings,
                    activeTab = studioTab,
                    onChangeTab = { studioTab = it },
                    selectedProjectId = selectedProjectId,
                    projects = projects,
                    onSelectProject = { persistSelectedProject(it) },
                    onProjectsChanged = { refreshProjects() },
                    onOpenModels = { activeNav = "models" },
                    onAudit = { a, c, d, o -> recordAudit(a, c, d, o) }
                )

                "chat" -> ChatScreen(
                    db = db,
                    llamaBridge = llamaBridge,
                    inferenceClient = inferenceClient,
                    runtimeState = runtimeState,
                    settings = settings,
                    initialSessionId = settings.lastChatSessionId,
                    onSessionSelected = { sid ->
                        if (sid.isNotBlank() && settings.lastChatSessionId != sid) {
                            val updated = settings.copy(lastChatSessionId = sid)
                            settings = updated
                            settingsStore.save(updated)
                        }
                    },
                    onOpenModels = { activeNav = "models" },
                    onPreviewHtml = { html ->
                        scope.launch {
                            val targetProject = if (selectedProjectId.isNotBlank()) {
                                selectedProjectId
                            } else {
                                withContext(Dispatchers.IO) { workspaceManager.createEmptyProject("chat-preview") }.id
                            }
                            withContext(Dispatchers.IO) {
                                workspaceManager.writeFile(targetProject, "index.html", html)
                            }
                            refreshProjects()
                            persistSelectedProject(targetProject)
                            studioTab = "preview"
                            activeNav = "studio"
                            recordAudit("chat_live_preview", "preview", "Loaded AI HTML output into $targetProject local preview server", "ok")
                        }
                    },
                    onAudit = { a, c, d, o -> recordAudit(a, c, d, o) }
                )

                "github" -> GitHubScreen(
                    gitManager = gitManager,
                    authManager = authManager,
                    apiClient = githubApi,
                    workspaceManager = workspaceManager,
                    settings = settings,
                    selectedProjectId = selectedProjectId,
                    onSelectProject = { persistSelectedProject(it) },
                    onProjectsChanged = { refreshProjects() },
                    onAudit = { a, c, d, o -> recordAudit(a, c, d, o) }
                )

                "models" -> ModelsScreen(
                    llamaBridge = llamaBridge,
                    inferenceClient = inferenceClient,
                    settings = settings,
                    runtimeState = runtimeState,
                    onUpdateSettings = { updated ->
                        settings = updated
                        settingsStore.save(updated)
                    },
                    onUpdateRuntime = { runtimeState = it },
                    onAudit = { a, c, d, o -> recordAudit(a, c, d, o) }
                )

                "more" -> MoreToolsScreen(
                    db = db,
                    researchClient = researchClient,
                    shellRunner = shellRunner,
                    workspaceManager = workspaceManager,
                    settings = settings,
                    selectedProjectId = selectedProjectId,
                    onUpdateSettings = { updated ->
                        settings = updated
                        settingsStore.save(updated)
                    },
                    onAudit = { a, c, d, o -> recordAudit(a, c, d, o) }
                )
            }
        }
    }
    }
}
