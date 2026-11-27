package com.devx.ai.ui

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
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.devx.ai.data.AuditLogEntity
import com.devx.ai.data.DevxDatabase
import com.devx.ai.data.DevxSettings
import com.devx.ai.data.KnowledgeEntity
import com.devx.ai.rag.LocalRagEngine
import com.devx.ai.rag.RagHit
import com.devx.ai.research.ResearchClient
import com.devx.ai.research.ResearchItem
import com.devx.ai.terminal.LocalShellRunner
import com.devx.ai.terminal.TerminalOutput
import com.devx.ai.workspace.WorkspaceManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

@Composable
fun MoreToolsScreen(
    db: DevxDatabase,
    researchClient: ResearchClient,
    shellRunner: LocalShellRunner,
    workspaceManager: WorkspaceManager,
    settings: DevxSettings,
    selectedProjectId: String,
    onUpdateSettings: (DevxSettings) -> Unit,
    onAudit: (action: String, category: String, detail: String, outcome: String) -> Unit
) {
    var section by remember { mutableStateOf("knowledge") } // knowledge | terminal | settings

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(DevxColors.BgCanvas)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(DevxColors.BgRail)
                .padding(horizontal = 12.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            listOf(
                Triple("knowledge", "RAG & Research", Icons.Filled.MenuBook),
                Triple("terminal", "Terminal", Icons.Filled.Terminal),
                Triple("settings", "Settings", Icons.Filled.Settings)
            ).forEach { (id, label, icon) ->
                val sel = section == id
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (sel) DevxColors.BgElevated else DevxColors.BgSurface)
                        .border(1.dp, if (sel) DevxColors.AccentBlueLight else DevxColors.Border, RoundedCornerShape(10.dp))
                        .clickable { section = id }
                        .padding(vertical = 8.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(icon, contentDescription = null, tint = if (sel) DevxColors.AccentBlueLight else DevxColors.TextSecondary, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(5.dp))
                    Text(label, color = if (sel) DevxColors.TextPrimary else DevxColors.TextSecondary, fontSize = 11.sp, fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal)
                }
            }
        }
        HorizontalDivider(color = DevxColors.Border)

        when (section) {
            "knowledge" -> KnowledgeAndResearchSection(db, researchClient, settings, onAudit)
            "terminal" -> TerminalSection(shellRunner, workspaceManager, settings, selectedProjectId, onAudit)
            "settings" -> SettingsAndAuditSection(db, settings, onUpdateSettings, onAudit)
        }
    }
}

@Composable
private fun KnowledgeAndResearchSection(
    db: DevxDatabase,
    researchClient: ResearchClient,
    settings: DevxSettings,
    onAudit: (action: String, category: String, detail: String, outcome: String) -> Unit
) {
    val scope = rememberCoroutineScope()

    var entries by remember { mutableStateOf<List<KnowledgeEntity>>(emptyList()) }
    var ragQuery by remember { mutableStateOf("") }
    var ragHits by remember { mutableStateOf<List<RagHit>>(emptyList()) }
    var newTitle by remember { mutableStateOf("") }
    var newContent by remember { mutableStateOf("") }

    var researchQuery by remember { mutableStateOf("") }
    var researchResults by remember { mutableStateOf<List<ResearchItem>>(emptyList()) }
    var researchStatus by remember { mutableStateOf<String?>(null) }
    var isSearching by remember { mutableStateOf(false) }

    fun reloadEntries() {
        scope.launch {
            entries = withContext(Dispatchers.IO) { db.knowledgeDao().getAll() }
        }
    }

    LaunchedEffect(Unit) { reloadEntries() }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Live Internet Research Agent
        item {
            Card(colors = devxCardColors(), border = devxCardBorder(), shape = DevxCardShape) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.Public, contentDescription = null, tint = DevxColors.AccentBlueLight, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Internet Research Agent", color = DevxColors.TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    }
                    Text(
                        "Searches GitHub open-source repos, Hugging Face GGUF models, and npm packages. Respects Offline Airgap Mode.",
                        color = DevxColors.TextSecondary,
                        fontSize = 11.sp
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = researchQuery,
                            onValueChange = { researchQuery = it },
                            modifier = Modifier.weight(1f),
                            singleLine = true,
                            placeholder = { Text("e.g. llama.cpp android, qwen coder", fontSize = 12.sp) },
                            colors = devxTextFieldColors(),
                            shape = DevxButtonShape
                        )
                        Button(
                            onClick = {
                                if (settings.offlineMode) {
                                    researchStatus = "Blocked by Offline Airgap Mode (disable in Settings)."
                                    return@Button
                                }
                                if (researchQuery.isNotBlank()) {
                                    scope.launch {
                                        isSearching = true
                                        researchStatus = "Searching GitHub, HuggingFace & npm..."
                                        researchClient.search(researchQuery).onSuccess { list ->
                                            researchResults = list
                                            researchStatus = "Found ${list.size} open-source resources"
                                            onAudit("internet_research", "research", "Researched '${researchQuery.take(40)}' (${list.size} results)", "ok")
                                        }.onFailure { ex ->
                                            researchStatus = "Research failed: ${ex.message}"
                                        }
                                        isSearching = false
                                    }
                                }
                            },
                            enabled = researchQuery.isNotBlank() && !isSearching,
                            colors = ButtonDefaults.buttonColors(containerColor = DevxColors.AccentBlue),
                            shape = DevxButtonShape
                        ) {
                            Icon(Icons.Filled.Search, contentDescription = "Research", modifier = Modifier.size(18.dp))
                        }
                    }
                    if (researchStatus != null) {
                        Text(researchStatus.orEmpty(), color = DevxColors.AccentBlueLight, fontSize = 11.sp)
                    }
                }
            }
        }

        items(researchResults, key = { it.id }) { item ->
            Card(colors = devxCardColors(elevated = true), border = devxCardBorder(), shape = DevxCardShape) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(item.name, color = DevxColors.TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                        Text(item.source, color = DevxColors.AccentBlueLight, fontSize = 10.sp)
                    }
                    Text(item.description, color = DevxColors.TextSecondary, fontSize = 11.sp, maxLines = 2)
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("${item.license} · ${item.meta}", color = DevxColors.TextMuted, fontSize = 10.sp, fontFamily = FontFamily.Monospace)
                        TextButton(onClick = {
                            scope.launch {
                                withContext(Dispatchers.IO) {
                                    db.knowledgeDao().upsert(
                                        KnowledgeEntity(
                                            id = UUID.randomUUID().toString(),
                                            title = "${item.source}: ${item.name}",
                                            category = "research",
                                            content = "${item.description} (${item.meta}, License: ${item.license})",
                                            sourceUrl = item.url
                                        )
                                    )
                                }
                                reloadEntries()
                                researchStatus = "Saved '${item.name}' to offline Room SQLite RAG memory"
                                onAudit("save_research_rag", "knowledge", "Saved ${item.name} to RAG", "ok")
                            }
                        }) { Text("+ Save to RAG", color = DevxColors.Success, fontSize = 11.sp) }
                    }
                }
            }
        }

        // Offline Local RAG Tester + Add Note
        item {
            Card(colors = devxCardColors(), border = devxCardBorder(), shape = DevxCardShape) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Local SQLite RAG Memory (${entries.size})", color = DevxColors.TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    Text(
                        "Prompt augmentation only — stores project rules & error fixes locally on your phone (never retrains model weights).",
                        color = DevxColors.TextSecondary,
                        fontSize = 11.sp
                    )
                    OutlinedTextField(
                        value = ragQuery,
                        onValueChange = { q ->
                            ragQuery = q
                            ragHits = LocalRagEngine.retrieve(q, entries, topK = 3)
                        },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        placeholder = { Text("Test TF-IDF retrieval (e.g. 6GB RAM, keystore, APK)...", fontSize = 12.sp) },
                        colors = devxTextFieldColors(),
                        shape = DevxButtonShape
                    )
                    ragHits.forEach { hit ->
                        Text(
                            "Match ${(hit.score * 100).toInt()}%: ${hit.entry.title}",
                            color = DevxColors.Success,
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace
                        )
                    }

                    HorizontalDivider(color = DevxColors.Border, modifier = Modifier.padding(vertical = 4.dp))
                    OutlinedTextField(
                        value = newTitle,
                        onValueChange = { newTitle = it },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        placeholder = { Text("New memory title...", fontSize = 12.sp) },
                        colors = devxTextFieldColors(),
                        shape = DevxButtonShape
                    )
                    OutlinedTextField(
                        value = newContent,
                        onValueChange = { newContent = it },
                        modifier = Modifier.fillMaxWidth(),
                        minLines = 2,
                        placeholder = { Text("Project note, bug fix, or architectural pattern...", fontSize = 12.sp) },
                        colors = devxTextFieldColors(),
                        shape = DevxButtonShape
                    )
                    Button(
                        onClick = {
                            if (newTitle.isNotBlank() && newContent.isNotBlank()) {
                                scope.launch {
                                    withContext(Dispatchers.IO) {
                                        db.knowledgeDao().upsert(
                                            KnowledgeEntity(
                                                id = UUID.randomUUID().toString(),
                                                title = newTitle.trim(),
                                                category = "architecture",
                                                content = newContent.trim()
                                            )
                                        )
                                    }
                                    newTitle = ""
                                    newContent = ""
                                    reloadEntries()
                                }
                            }
                        },
                        enabled = newTitle.isNotBlank() && newContent.isNotBlank(),
                        colors = ButtonDefaults.buttonColors(containerColor = DevxColors.AccentBlue),
                        shape = DevxButtonShape
                    ) {
                        Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Save to Local Memory", fontSize = 12.sp)
                    }
                }
            }
        }

        items(entries, key = { it.id }) { entry ->
            Card(colors = devxCardColors(), border = devxCardBorder(), shape = DevxCardShape) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(12.dp),
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(entry.title, color = DevxColors.TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        Text(entry.category, color = DevxColors.AccentBlueLight, fontSize = 10.sp, fontFamily = FontFamily.Monospace)
                        Text(entry.content, color = DevxColors.TextSecondary, fontSize = 11.sp)
                    }
                    IconButton(onClick = {
                        scope.launch {
                            withContext(Dispatchers.IO) { db.knowledgeDao().deleteById(entry.id) }
                            reloadEntries()
                        }
                    }) {
                        Icon(Icons.Filled.Delete, contentDescription = "Delete", tint = DevxColors.Danger, modifier = Modifier.size(16.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun TerminalSection(
    shellRunner: LocalShellRunner,
    workspaceManager: WorkspaceManager,
    settings: DevxSettings,
    selectedProjectId: String,
    onAudit: (action: String, category: String, detail: String, outcome: String) -> Unit
) {
    val scope = rememberCoroutineScope()
    var cmdInput by remember { mutableStateOf("") }
    var history by remember { mutableStateOf<List<TerminalOutput>>(emptyList()) }
    var pendingDestructive by remember { mutableStateOf<String?>(null) }

    fun executeCommand(cmd: String) {
        scope.launch {
            val out = shellRunner.run(workspaceManager.projectDir(selectedProjectId), cmd)
            history = listOf(out) + history
            onAudit("terminal_exec", "terminal", "$selectedProjectId$ $cmd (exit=${out.exitCode})", if (out.exitCode == 0) "ok" else "error")
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(
            "Sandboxed Project Terminal · $selectedProjectId",
            color = DevxColors.TextPrimary,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold
        )

        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            listOf("git status", "git branch", "git log", "git diff", "ls -la", "pwd", "uname -a").forEach { quick ->
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(DevxColors.BgSurface)
                        .border(1.dp, DevxColors.BorderStrong, RoundedCornerShape(8.dp))
                        .clickable { executeCommand(quick) }
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                ) {
                    Text(quick, color = DevxColors.AccentBlueLight, fontSize = 11.sp, fontFamily = FontFamily.Monospace)
                }
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = cmdInput,
                onValueChange = { cmdInput = it },
                modifier = Modifier.weight(1f),
                singleLine = true,
                placeholder = { Text("git status, ls -la, cat README.md...", fontSize = 12.sp) },
                colors = devxTextFieldColors(),
                shape = DevxButtonShape
            )
            Button(
                onClick = {
                    val cmd = cmdInput.trim()
                    if (cmd.isNotEmpty()) {
                        cmdInput = ""
                        if (settings.askBeforeDestructiveTerminal && shellRunner.isDestructive(cmd)) {
                            pendingDestructive = cmd
                        } else {
                            executeCommand(cmd)
                        }
                    }
                },
                enabled = cmdInput.isNotBlank(),
                colors = ButtonDefaults.buttonColors(containerColor = DevxColors.AccentBlue),
                shape = DevxButtonShape
            ) {
                Icon(Icons.Filled.PlayArrow, contentDescription = "Run", modifier = Modifier.size(18.dp))
            }
        }

        LazyColumn(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(history) { item ->
                Card(colors = devxCardColors(), border = devxCardBorder(), shape = DevxCardShape) {
                    Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("$ ${item.command}", color = DevxColors.AccentBlueLight, fontSize = 12.sp, fontFamily = FontFamily.Monospace)
                            Text(
                                "exit ${item.exitCode} · ${item.durationMs}ms",
                                color = if (item.exitCode == 0) DevxColors.Success else DevxColors.Danger,
                                fontSize = 10.sp,
                                fontFamily = FontFamily.Monospace
                            )
                        }
                        if (item.stdout.isNotBlank()) {
                            Text(item.stdout, color = DevxColors.TextPrimary, fontSize = 11.sp, fontFamily = FontFamily.Monospace)
                        }
                        if (item.stderr.isNotBlank()) {
                            Text(item.stderr, color = DevxColors.Danger, fontSize = 11.sp, fontFamily = FontFamily.Monospace)
                        }
                    }
                }
            }
        }
    }

    val destructiveCmd = pendingDestructive
    if (destructiveCmd != null) {
        val cmd = destructiveCmd
        AlertDialog(
            onDismissRequest = { pendingDestructive = null },
            containerColor = DevxColors.BgSurface,
            title = { Text("Approve Potentially Destructive Command?", color = DevxColors.TextPrimary) },
            text = { Text("Run '$cmd' inside $selectedProjectId?", color = DevxColors.TextSecondary) },
            confirmButton = {
                Button(
                    onClick = {
                        pendingDestructive = null
                        executeCommand(cmd)
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = DevxColors.Danger)
                ) { Text("Run", color = DevxColors.BgCanvas) }
            },
            dismissButton = {
                TextButton(onClick = { pendingDestructive = null }) { Text("Cancel", color = DevxColors.TextSecondary) }
            }
        )
    }
}

@Composable
private fun SettingsAndAuditSection(
    db: DevxDatabase,
    settings: DevxSettings,
    onUpdateSettings: (DevxSettings) -> Unit,
    onAudit: (action: String, category: String, detail: String, outcome: String) -> Unit
) {
    var auditLogs by remember { mutableStateOf<List<AuditLogEntity>>(emptyList()) }

    LaunchedEffect(Unit) {
        auditLogs = withContext(Dispatchers.IO) { db.auditDao().recent() }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Card(colors = devxCardColors(), border = devxCardBorder(), shape = DevxCardShape) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.Security, contentDescription = null, tint = DevxColors.AccentBlueLight, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Privacy, Offline Airgap & Permission Gates", color = DevxColors.TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    }

                    SettingToggleRow(
                        title = "Offline Airgap Mode",
                        subtitle = "Block all GitHub, Research & model downloads; local workspace & RAG remain 100% functional.",
                        checked = settings.offlineMode,
                        onCheckedChange = {
                            onUpdateSettings(settings.copy(offlineMode = it))
                            onAudit("toggle_offline", "security", "Offline Airgap Mode = $it", "ok")
                        }
                    )
                    SettingToggleRow(
                        title = "Ask Before External Model Downloads",
                        subtitle = "Require explicit confirmation before downloading GGUF files from Hugging Face.",
                        checked = settings.askBeforeExternalDownload,
                        onCheckedChange = { onUpdateSettings(settings.copy(askBeforeExternalDownload = it)) }
                    )
                    SettingToggleRow(
                        title = "Ask Before Git Push",
                        subtitle = "Require explicit confirmation before pushing commits to GitHub.",
                        checked = settings.askBeforeGitPush,
                        onCheckedChange = { onUpdateSettings(settings.copy(askBeforeGitPush = it)) }
                    )
                    SettingToggleRow(
                        title = "Ask Before Deleting Project Files",
                        subtitle = "Protect workspace files from accidental deletion.",
                        checked = settings.askBeforeDeleteFiles,
                        onCheckedChange = { onUpdateSettings(settings.copy(askBeforeDeleteFiles = it)) }
                    )
                    SettingToggleRow(
                        title = "Ask Before Destructive Terminal Commands",
                        subtitle = "Require approval for destructive operations inside the project terminal.",
                        checked = settings.askBeforeDestructiveTerminal,
                        onCheckedChange = { onUpdateSettings(settings.copy(askBeforeDestructiveTerminal = it)) }
                    )
                }
            }
        }

        item {
            Text(
                "Local Security Audit Log (${auditLogs.size})",
                color = DevxColors.TextPrimary,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold
            )
        }

        items(auditLogs, key = { it.id }) { log ->
            Card(colors = devxCardColors(), border = devxCardBorder(), shape = DevxCardShape) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("${log.category} · ${log.action}", color = DevxColors.AccentBlueLight, fontSize = 11.sp, fontFamily = FontFamily.Monospace)
                        Text(log.detail, color = DevxColors.TextPrimary, fontSize = 12.sp)
                    }
                    Text(
                        log.outcome.uppercase(),
                        color = if (log.outcome == "ok") DevxColors.Success else DevxColors.Warning,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}

@Composable
private fun SettingToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
            Text(title, color = DevxColors.TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
            Text(subtitle, color = DevxColors.TextSecondary, fontSize = 11.sp)
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White,
                checkedTrackColor = DevxColors.AccentBlue,
                uncheckedThumbColor = DevxColors.TextSecondary,
                uncheckedTrackColor = DevxColors.BgElevated
            )
        )
    }
}
