package com.devx.ai.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountTree
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Logout
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.devx.ai.data.DevxSettings
import com.devx.ai.git.GitRepoOverview
import com.devx.ai.git.JGitManager
import com.devx.ai.github.GitHubApiClient
import com.devx.ai.github.GitHubAuthManager
import com.devx.ai.github.GitHubRepoItem
import com.devx.ai.github.GitHubUserProfile
import com.devx.ai.workspace.WorkspaceManager
import kotlinx.coroutines.launch

@Composable
fun GitHubScreen(
    gitManager: JGitManager,
    authManager: GitHubAuthManager,
    apiClient: GitHubApiClient,
    workspaceManager: WorkspaceManager,
    settings: DevxSettings,
    selectedProjectId: String,
    onSelectProject: (String) -> Unit,
    onProjectsChanged: () -> Unit,
    onAudit: (action: String, category: String, detail: String, outcome: String) -> Unit
) {
    val scope = rememberCoroutineScope()

    var subTab by remember { mutableStateOf("git") } // "git" | "repos"
    var userProfile by remember { mutableStateOf<GitHubUserProfile?>(null) }
    var patInput by remember { mutableStateOf("") }
    var statusMsg by remember { mutableStateOf<String?>(null) }
    var isBusy by remember { mutableStateOf(false) }

    // Visual Git state
    var overview by remember { mutableStateOf<GitRepoOverview?>(null) }
    var commitMsg by remember { mutableStateOf("") }
    var newBranchName by remember { mutableStateOf("") }
    var showPushConfirm by remember { mutableStateOf(false) }

    // Repos & Clone state
    var cloneUrl by remember { mutableStateOf("") }
    var searchQuery by remember { mutableStateOf("") }
    var repos by remember { mutableStateOf<List<GitHubRepoItem>>(emptyList()) }

    fun reloadGit() {
        if (selectedProjectId.isBlank()) return
        scope.launch {
            overview = gitManager.getOverview(workspaceManager.projectDir(selectedProjectId))
        }
    }

    LaunchedEffect(selectedProjectId) {
        reloadGit()
    }

    LaunchedEffect(Unit) {
        val saved = runCatching { authManager.getAccessToken() }.getOrNull()
        if (!saved.isNullOrBlank() && !settings.offlineMode) {
            apiClient.verifyUser(saved).onSuccess { profile ->
                userProfile = profile
                apiClient.listPersonalRepos(saved).onSuccess { repos = it }
            }
        }
    }

    fun executePush() {
        scope.launch {
            isBusy = true
            val token = runCatching { authManager.getAccessToken() }.getOrNull()
            val res = gitManager.push(workspaceManager.projectDir(selectedProjectId), token)
            statusMsg = res.getOrElse { "Push failed: ${it.message}" }
            onAudit("git_push", "github", "Push $selectedProjectId: ${if (res.isSuccess) "ok" else "failed"}", if (res.isSuccess) "ok" else "error")
            isBusy = false
            reloadGit()
        }
    }

    fun cloneRepoUrl(url: String) {
        if (settings.offlineMode) {
            statusMsg = "Offline Airgap Mode is enabled — disable it in Settings to clone from GitHub."
            return
        }
        val clean = url.trim().removeSuffix(".git")
        val repoName = clean.substringAfterLast('/').replace(Regex("[^a-zA-Z0-9._-]"), "-").ifBlank { "cloned-repo" }
        scope.launch {
            isBusy = true
            statusMsg = "Cloning $repoName via Eclipse JGit..."
            val token = runCatching { authManager.getAccessToken() }.getOrNull()
            val res = gitManager.cloneRepository(
                httpsUrl = clean,
                targetDir = workspaceManager.projectDir(repoName),
                accessToken = token
            )
            res.onSuccess { msg ->
                statusMsg = msg
                onProjectsChanged()
                onSelectProject(repoName)
                onAudit("git_clone", "github", "Cloned $repoName", "ok")
                subTab = "git"
            }.onFailure { ex ->
                statusMsg = "Clone failed: ${ex.message}"
                onAudit("git_clone", "github", "Clone failed: ${ex.message}", "error")
            }
            isBusy = false
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(DevxColors.BgCanvas)
    ) {
        // Sub-tab switcher
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(DevxColors.BgRail)
                .padding(horizontal = 12.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            listOf("git" to "Visual Git ($selectedProjectId)", "repos" to "GitHub Repos & Clone").forEach { (id, label) ->
                val active = subTab == id
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (active) DevxColors.BgElevated else DevxColors.BgSurface)
                        .border(1.dp, if (active) DevxColors.AccentBlueLight else DevxColors.Border, RoundedCornerShape(10.dp))
                        .clickable { subTab = id }
                        .padding(vertical = 9.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        label,
                        color = if (active) DevxColors.TextPrimary else DevxColors.TextSecondary,
                        fontSize = 12.sp,
                        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                        maxLines = 1
                    )
                }
            }
        }

        HorizontalDivider(color = DevxColors.Border)

        if (statusMsg != null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(DevxColors.AccentBlueBg)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(statusMsg.orEmpty(), color = DevxColors.AccentBlueLight, fontSize = 12.sp, modifier = Modifier.weight(1f))
                Text("OK", color = DevxColors.TextPrimary, fontSize = 11.sp, modifier = Modifier.clickable { statusMsg = null })
            }
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Android Keystore GitHub Account Card
            item {
                Card(colors = devxCardColors(), border = devxCardBorder(), shape = DevxCardShape) {
                    val profile = userProfile
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Filled.Key, contentDescription = null, tint = DevxColors.AccentBlueLight, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    if (profile != null) "GitHub: @${profile.login}" else "GitHub Keystore Authentication",
                                    color = DevxColors.TextPrimary,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                            if (profile != null) {
                                IconButton(onClick = {
                                    runCatching { authManager.logout() }
                                    userProfile = null
                                    repos = emptyList()
                                    statusMsg = "Signed out & cleared encrypted Keystore token"
                                    onAudit("github_logout", "github", "Cleared GitHub token", "ok")
                                }) {
                                    Icon(Icons.Filled.Logout, contentDescription = "Sign out", tint = DevxColors.Danger, modifier = Modifier.size(18.dp))
                                }
                            }
                        }

                        if (profile == null) {
                            Text(
                                "Store a GitHub Personal Access Token (PAT) securely in Android Keystore (AES-256-GCM) for private repo clone & push. Tokens are never logged or sent to AI.",
                                color = DevxColors.TextSecondary,
                                fontSize = 11.sp
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                OutlinedTextField(
                                    value = patInput,
                                    onValueChange = { patInput = it },
                                    modifier = Modifier.weight(1f),
                                    singleLine = true,
                                    visualTransformation = PasswordVisualTransformation(),
                                    placeholder = { Text("ghp_xxxxxxxxxxxx", fontSize = 12.sp) },
                                    colors = devxTextFieldColors(),
                                    shape = DevxButtonShape
                                )
                                Button(
                                    onClick = {
                                        val token = patInput.trim()
                                        if (token.isNotEmpty() && !settings.offlineMode) {
                                            scope.launch {
                                                isBusy = true
                                                apiClient.verifyUser(token).onSuccess { verified ->
                                                    runCatching { authManager.saveAccessToken(token) }
                                                    userProfile = verified
                                                    patInput = ""
                                                    statusMsg = "Connected @${verified.login} securely via Android Keystore"
                                                    onAudit("github_auth", "github", "Authenticated @${verified.login}", "ok")
                                                    apiClient.listPersonalRepos(token).onSuccess { repos = it }
                                                }.onFailure { ex ->
                                                    statusMsg = ex.message ?: "Token verification failed"
                                                }
                                                isBusy = false
                                            }
                                        }
                                    },
                                    enabled = patInput.isNotBlank() && !isBusy && !settings.offlineMode,
                                    colors = ButtonDefaults.buttonColors(containerColor = DevxColors.AccentBlue),
                                    shape = DevxButtonShape
                                ) {
                                    Text("Connect", fontSize = 12.sp)
                                }
                            }
                        } else {
                            Text(
                                "${profile.name} · ${profile.publicRepos} public repos · Token encrypted in Android Keystore",
                                color = DevxColors.Success,
                                fontSize = 11.sp
                            )
                        }
                    }
                }
            }

            if (subTab == "git") {
                val ov = overview
                item {
                    Card(colors = devxCardColors(), border = devxCardBorder(), shape = DevxCardShape) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Filled.AccountTree, contentDescription = null, tint = DevxColors.AccentBlueLight, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(8.dp))
                                    Column {
                                        Text("Branch: ${ov?.branch ?: "main"}", color = DevxColors.TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                                        Text(
                                            "${ov?.modifiedFiles?.size ?: 0} modified · ${ov?.untrackedFiles?.size ?: 0} untracked",
                                            color = DevxColors.TextSecondary,
                                            fontSize = 11.sp
                                        )
                                    }
                                }
                                IconButton(onClick = { reloadGit() }) {
                                    Icon(Icons.Filled.Refresh, contentDescription = "Refresh Git", tint = DevxColors.AccentBlueLight)
                                }
                            }

                            // Quick Git Action Buttons (Pull, Push, + APK Workflow)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                OutlinedButton(
                                    onClick = {
                                        if (settings.offlineMode) {
                                            statusMsg = "Offline Mode active"
                                            return@OutlinedButton
                                        }
                                        scope.launch {
                                            isBusy = true
                                            val token = runCatching { authManager.getAccessToken() }.getOrNull()
                                            statusMsg = gitManager.pull(workspaceManager.projectDir(selectedProjectId), token)
                                                .getOrElse { "Pull error: ${it.message}" }
                                            isBusy = false
                                            reloadGit()
                                        }
                                    },
                                    enabled = !isBusy,
                                    shape = DevxButtonShape,
                                    border = devxCardBorder(),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(Icons.Filled.Sync, contentDescription = null, tint = DevxColors.TextPrimary, modifier = Modifier.size(15.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Pull", color = DevxColors.TextPrimary, fontSize = 12.sp)
                                }

                                Button(
                                    onClick = {
                                        if (settings.offlineMode) {
                                            statusMsg = "Offline Mode active — disable to push"
                                        } else if (settings.askBeforeGitPush) {
                                            showPushConfirm = true
                                        } else {
                                            executePush()
                                        }
                                    },
                                    enabled = !isBusy,
                                    colors = ButtonDefaults.buttonColors(containerColor = DevxColors.AccentBlue),
                                    shape = DevxButtonShape,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(Icons.Filled.CloudUpload, contentDescription = null, modifier = Modifier.size(15.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Push", fontSize = 12.sp)
                                }
                            }

                            OutlinedButton(
                                onClick = {
                                    workspaceManager.injectAndroidWorkflow(selectedProjectId)
                                    onProjectsChanged()
                                    reloadGit()
                                    statusMsg = "Added verified .github/workflows/build-android-apk.yml — ready to commit & push!"
                                    onAudit("git_add_apk_workflow", "workflow", "Injected APK workflow into $selectedProjectId", "ok")
                                },
                                shape = DevxButtonShape,
                                border = devxCardBorder(highlight = true),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(Icons.Filled.Build, contentDescription = null, tint = DevxColors.AccentBlueLight, modifier = Modifier.size(15.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Add Verified Android APK GitHub Workflow", color = DevxColors.AccentBlueLight, fontSize = 12.sp)
                            }

                            // Create Branch
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                OutlinedTextField(
                                    value = newBranchName,
                                    onValueChange = { newBranchName = it },
                                    modifier = Modifier.weight(1f),
                                    singleLine = true,
                                    placeholder = { Text("feature/my-branch", fontSize = 12.sp) },
                                    colors = devxTextFieldColors(),
                                    shape = DevxButtonShape
                                )
                                OutlinedButton(
                                    onClick = {
                                        val br = newBranchName.trim()
                                        if (br.isNotEmpty()) {
                                            scope.launch {
                                                statusMsg = gitManager.createBranch(workspaceManager.projectDir(selectedProjectId), br)
                                                    .getOrElse { "Branch error: ${it.message}" }
                                                newBranchName = ""
                                                reloadGit()
                                            }
                                        }
                                    },
                                    shape = DevxButtonShape,
                                    border = devxCardBorder()
                                ) { Text("New Branch", color = DevxColors.TextPrimary, fontSize = 11.sp) }
                            }

                            // Commit All
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                OutlinedTextField(
                                    value = commitMsg,
                                    onValueChange = { commitMsg = it },
                                    modifier = Modifier.weight(1f),
                                    singleLine = true,
                                    placeholder = { Text("feat: add Android APK workflow", fontSize = 12.sp) },
                                    colors = devxTextFieldColors(),
                                    shape = DevxButtonShape
                                )
                                Button(
                                    onClick = {
                                        val msg = commitMsg.trim()
                                        if (msg.isNotEmpty()) {
                                            scope.launch {
                                                statusMsg = gitManager.commitAll(workspaceManager.projectDir(selectedProjectId), msg)
                                                    .getOrElse { "Commit error: ${it.message}" }
                                                commitMsg = ""
                                                onAudit("git_commit", "github", "Committed to $selectedProjectId: $msg", "ok")
                                                reloadGit()
                                            }
                                        }
                                    },
                                    enabled = commitMsg.isNotBlank(),
                                    colors = ButtonDefaults.buttonColors(containerColor = DevxColors.AccentBlue),
                                    shape = DevxButtonShape
                                ) { Text("Commit", fontSize = 12.sp) }
                            }
                        }
                    }
                }

                // Working Tree Changes + Diff
                if (ov != null && (ov.modifiedFiles.isNotEmpty() || ov.untrackedFiles.isNotEmpty() || ov.diffText.isNotBlank())) {
                    item {
                        Card(colors = devxCardColors(), border = devxCardBorder(), shape = DevxCardShape) {
                            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text("Working Tree & Unified Diff", color = DevxColors.TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                                ov.modifiedFiles.forEach { f ->
                                    Text("M  $f", color = DevxColors.Warning, fontSize = 11.sp, fontFamily = FontFamily.Monospace)
                                }
                                ov.untrackedFiles.forEach { f ->
                                    Text("?  $f", color = DevxColors.Success, fontSize = 11.sp, fontFamily = FontFamily.Monospace)
                                }
                                if (ov.diffText.isNotBlank()) {
                                    HorizontalDivider(color = DevxColors.Border, modifier = Modifier.padding(vertical = 4.dp))
                                    Text(
                                        ov.diffText.take(2500),
                                        color = DevxColors.TextSecondary,
                                        fontSize = 10.sp,
                                        lineHeight = 15.sp,
                                        fontFamily = FontFamily.Monospace
                                    )
                                }
                            }
                        }
                    }
                }

                // Recent Commits
                if (ov != null && ov.commits.isNotEmpty()) {
                    item {
                        Card(colors = devxCardColors(), border = devxCardBorder(), shape = DevxCardShape) {
                            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("Recent Commits (JGit)", color = DevxColors.TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                                ov.commits.forEach { c ->
                                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(c.message, color = DevxColors.TextPrimary, fontSize = 12.sp)
                                            Text("${c.shortHash} · ${c.author}", color = DevxColors.TextSecondary, fontSize = 10.sp, fontFamily = FontFamily.Monospace)
                                        }
                                        Text(c.date, color = DevxColors.TextMuted, fontSize = 10.sp)
                                    }
                                }
                            }
                        }
                    }
                }
            } else {
                // Direct URL Clone Card
                item {
                    Card(colors = devxCardColors(), border = devxCardBorder(), shape = DevxCardShape) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Clone GitHub Repository onto Phone", color = DevxColors.TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                OutlinedTextField(
                                    value = cloneUrl,
                                    onValueChange = { cloneUrl = it },
                                    modifier = Modifier.weight(1f),
                                    singleLine = true,
                                    placeholder = { Text("https://github.com/owner/repo", fontSize = 12.sp) },
                                    colors = devxTextFieldColors(),
                                    shape = DevxButtonShape
                                )
                                Button(
                                    onClick = { cloneRepoUrl(cloneUrl) },
                                    enabled = cloneUrl.startsWith("https://github.com/") && !isBusy,
                                    colors = ButtonDefaults.buttonColors(containerColor = DevxColors.AccentBlue),
                                    shape = DevxButtonShape
                                ) {
                                    Icon(Icons.Filled.CloudDownload, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Clone", fontSize = 12.sp)
                                }
                            }
                        }
                    }
                }

                // Search GitHub Repositories
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = searchQuery,
                            onValueChange = { searchQuery = it },
                            modifier = Modifier.weight(1f),
                            singleLine = true,
                            placeholder = { Text("Search GitHub repositories...", fontSize = 12.sp) },
                            colors = devxTextFieldColors(),
                            shape = DevxButtonShape
                        )
                        Button(
                            onClick = {
                                if (searchQuery.isNotBlank() && !settings.offlineMode) {
                                    scope.launch {
                                        isBusy = true
                                        val token = runCatching { authManager.getAccessToken() }.getOrNull()
                                        apiClient.searchRepositories(searchQuery, token)
                                            .onSuccess { repos = it }
                                            .onFailure { statusMsg = it.message }
                                        isBusy = false
                                    }
                                }
                            },
                            enabled = searchQuery.isNotBlank() && !isBusy && !settings.offlineMode,
                            colors = ButtonDefaults.buttonColors(containerColor = DevxColors.AccentBlue),
                            shape = DevxButtonShape
                        ) {
                            Icon(Icons.Filled.Search, contentDescription = "Search", modifier = Modifier.size(18.dp))
                        }
                    }
                }

                items(repos, key = { it.fullName }) { repo ->
                    Card(colors = devxCardColors(), border = devxCardBorder(), shape = DevxCardShape) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(repo.fullName, color = DevxColors.TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                                if (repo.description.isNotBlank()) {
                                    Text(repo.description, color = DevxColors.TextSecondary, fontSize = 11.sp, maxLines = 2)
                                }
                                Text(
                                    (if (repo.isPrivate) "Private · " else "Public · ") + "${repo.stars} stars" + (if (repo.language.isNotBlank()) " · ${repo.language}" else ""),
                                    color = DevxColors.TextMuted,
                                    fontSize = 10.sp
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            OutlinedButton(
                                onClick = { cloneRepoUrl(repo.htmlUrl) },
                                enabled = !isBusy,
                                shape = DevxButtonShape,
                                border = devxCardBorder(highlight = true)
                            ) {
                                Text("Clone", color = DevxColors.AccentBlueLight, fontSize = 11.sp)
                            }
                        }
                    }
                }
            }
        }
    }

    // Explicit Push Permission Dialog
    if (showPushConfirm) {
        AlertDialog(
            onDismissRequest = { showPushConfirm = false },
            containerColor = DevxColors.BgSurface,
            title = { Text("Approve Git Push?", color = DevxColors.TextPrimary) },
            text = {
                Text(
                    "Push committed changes from $selectedProjectId (branch ${overview?.branch ?: "main"}) to remote origin?",
                    color = DevxColors.TextSecondary
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showPushConfirm = false
                        executePush()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = DevxColors.AccentBlue)
                ) { Text("Approve & Push") }
            },
            dismissButton = {
                TextButton(onClick = { showPushConfirm = false }) { Text("Cancel", color = DevxColors.TextSecondary) }
            }
        )
    }
}
