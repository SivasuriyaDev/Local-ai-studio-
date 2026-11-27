package com.devx.ai.ui

import android.content.Intent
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
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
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
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.devx.ai.data.ChatMessageEntity
import com.devx.ai.data.ChatSessionEntity
import com.devx.ai.data.DevxDatabase
import com.devx.ai.data.DevxSettings
import com.devx.ai.engine.ActiveRuntimeState
import com.devx.ai.engine.ChatTurn
import com.devx.ai.engine.LlamaBridge
import com.devx.ai.engine.LocalInferenceClient
import com.devx.ai.rag.LocalRagEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

@Composable
fun ChatScreen(
    db: DevxDatabase,
    llamaBridge: LlamaBridge,
    inferenceClient: LocalInferenceClient,
    runtimeState: ActiveRuntimeState,
    settings: DevxSettings,
    initialSessionId: String = "",
    onSessionSelected: (String) -> Unit = {},
    onOpenModels: () -> Unit,
    onPreviewHtml: (String) -> Unit,
    onAudit: (action: String, category: String, detail: String, outcome: String) -> Unit
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()

    var sessions by remember { mutableStateOf<List<ChatSessionEntity>>(emptyList()) }
    var activeSessionId by remember { mutableStateOf<String?>(null) }
    var messages by remember { mutableStateOf<List<ChatMessageEntity>>(emptyList()) }
    var language by remember { mutableStateOf("en") } // "en" | "ta"
    var useLocalRag by remember { mutableStateOf(true) }
    var inputText by remember { mutableStateOf("") }
    var attachedFileName by remember { mutableStateOf<String?>(null) }
    var attachedText by remember { mutableStateOf("") }
    var isSending by remember { mutableStateOf(false) }

    val attachLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            scope.launch(Dispatchers.IO) {
                val text = runCatching {
                    context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText().take(6000) }.orEmpty()
                }.getOrDefault("")
                withContext(Dispatchers.Main) {
                    attachedFileName = uri.lastPathSegment?.substringAfterLast('/') ?: "document.txt"
                    attachedText = text
                }
            }
        }
    }

    suspend fun reloadSessions(selectId: String? = null) {
        val list = withContext(Dispatchers.IO) { db.chatDao().getSessions() }
        if (list.isEmpty()) {
            val first = ChatSessionEntity(
                id = UUID.randomUUID().toString(),
                title = "New Local Chat",
                language = language
            )
            withContext(Dispatchers.IO) { db.chatDao().upsertSession(first) }
            sessions = listOf(first)
            activeSessionId = first.id
            onSessionSelected(first.id)
            messages = emptyList()
        } else {
            sessions = list
            val remembered = initialSessionId.takeIf { id -> id.isNotBlank() && list.any { it.id == id } }
            val targetId = selectId ?: activeSessionId ?: remembered ?: list.first().id
            activeSessionId = targetId
            onSessionSelected(targetId)
            messages = withContext(Dispatchers.IO) { db.chatDao().getMessages(targetId) }
        }
    }

    LaunchedEffect(Unit) {
        reloadSessions()
    }

    fun sendMessage(promptText: String) {
        val clean = promptText.trim()
        val sessionId = activeSessionId ?: return
        if (clean.isEmpty() || isSending) return
        isSending = true
        inputText = ""

        val userDisplay = if (attachedFileName != null) {
            "$clean\n\n[Attached: $attachedFileName]"
        } else {
            clean
        }
        val docSnippet = attachedText
        attachedFileName = null
        attachedText = ""

        scope.launch {
            val userMsg = ChatMessageEntity(
                id = UUID.randomUUID().toString(),
                sessionId = sessionId,
                role = "user",
                content = userDisplay
            )
            withContext(Dispatchers.IO) {
                db.chatDao().insertMessage(userMsg)
                val currentSess = sessions.firstOrNull { it.id == sessionId }
                if (currentSess != null) {
                    val newTitle = if (currentSess.title == "New Local Chat") clean.take(36) else currentSess.title
                    db.chatDao().upsertSession(currentSess.copy(title = newTitle, language = language, updatedAt = System.currentTimeMillis()))
                }
            }
            messages = withContext(Dispatchers.IO) { db.chatDao().getMessages(sessionId) }
            sessions = withContext(Dispatchers.IO) { db.chatDao().getSessions() }

            // Strict Honesty: Never pretend AI inference is working if no local model or server is active
            if (!runtimeState.connected || (runtimeState.mode != "local_http" && runtimeState.mode != "native_gguf")) {
                val honestMsg = if (language == "ta") {
                    "உள்ளூர் AI மாடல் எதுவும் ஏற்றப்படவில்லை. போலி பதில் உருவாக்கப்படாது.\n\nModels தாவலுக்கு சென்று Qwen2.5-Coder GGUF மாடலை பதிவிறக்கம் செய்து Load அழுத்தவும் (இன்டர்நெட் இல்லாமல் நேரடியாக போனில் இயங்கும்)."
                } else {
                    "No local AI model is loaded yet — DEVX AI refuses to fabricate fake responses.\n\nOpen the Models tab to download & load Qwen2.5-Coder GGUF (runs 100% offline directly inside the app), or connect a local server URL."
                }
                val botMsg = ChatMessageEntity(
                    id = UUID.randomUUID().toString(),
                    sessionId = sessionId,
                    role = "assistant",
                    content = honestMsg,
                    modelUsed = "No Model Loaded"
                )
                withContext(Dispatchers.IO) { db.chatDao().insertMessage(botMsg) }
                messages = withContext(Dispatchers.IO) { db.chatDao().getMessages(sessionId) }
                isSending = false
                return@launch
            }

            // Real Local RAG retrieval from Room SQLite
            val ragHits = if (useLocalRag) {
                val allEntries = withContext(Dispatchers.IO) { db.knowledgeDao().getAll() }
                LocalRagEngine.retrieve(clean, allEntries, topK = 3)
            } else {
                emptyList()
            }
            val ragContext = LocalRagEngine.formatPromptContext(ragHits)
            val langInstruction = if (language == "ta") {
                "Respond clearly in Tamil (தமிழ்) while keeping code snippets accurate."
            } else {
                "Respond concisely and accurately in English."
            }

            val systemPrompt = buildString {
                append("You are DEVX AI, a local offline Android software engineering assistant. ")
                append(langInstruction)
                if (ragContext.isNotBlank()) {
                    append("\n\n")
                    append(ragContext)
                }
                if (docSnippet.isNotBlank()) {
                    append("\n\nAttached user document excerpt:\n")
                    append(docSnippet.take(3500))
                }
            }

            val historyTurns = mutableListOf(ChatTurn("system", systemPrompt))
            messages.takeLast(8).forEach { m ->
                historyTurns.add(ChatTurn(m.role, m.content))
            }

            val result = if (runtimeState.mode == "native_gguf") {
                llamaBridge.generate(
                    messages = historyTurns,
                    temperature = settings.temperature,
                    maxTokens = settings.maxTokens
                )
            } else {
                inferenceClient.chatCompletion(
                    endpointUrl = runtimeState.endpointUrl,
                    modelName = runtimeState.modelName,
                    messages = historyTurns,
                    temperature = settings.temperature,
                    maxTokens = settings.maxTokens
                )
            }

            val replyContent = result.getOrElse { ex ->
                "Local inference failed: ${ex.message ?: "Unknown error"}\nCheck the Models tab to reload your GGUF model or server."
            }

            val assistantMsg = ChatMessageEntity(
                id = UUID.randomUUID().toString(),
                sessionId = sessionId,
                role = "assistant",
                content = replyContent,
                modelUsed = runtimeState.modelName,
                ragSources = ragHits.joinToString(", ") { it.entry.title }
            )
            withContext(Dispatchers.IO) { db.chatDao().insertMessage(assistantMsg) }
            messages = withContext(Dispatchers.IO) { db.chatDao().getMessages(sessionId) }
            onAudit("chat_inference", "chat", "Local inference via ${runtimeState.modelName} (RAG=${ragHits.size})", if (result.isSuccess) "ok" else "error")
            isSending = false
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(DevxColors.BgCanvas)
    ) {
        // Session Bar + EN/தமிழ் + RAG Toggle + Export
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
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    sessions.forEach { sess ->
                        val active = sess.id == activeSessionId
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (active) DevxColors.AccentBlueBg else DevxColors.BgSurface)
                                .border(1.dp, if (active) DevxColors.AccentBlueLight else DevxColors.Border, RoundedCornerShape(8.dp))
                                .clickable {
                                    activeSessionId = sess.id
                                    onSessionSelected(sess.id)
                                    scope.launch {
                                        messages = withContext(Dispatchers.IO) { db.chatDao().getMessages(sess.id) }
                                    }
                                }
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                sess.title,
                                color = if (active) DevxColors.TextPrimary else DevxColors.TextSecondary,
                                fontSize = 12.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                IconButton(onClick = {
                    scope.launch {
                        val fresh = ChatSessionEntity(
                            id = UUID.randomUUID().toString(),
                            title = "New Local Chat",
                            language = language
                        )
                        withContext(Dispatchers.IO) { db.chatDao().upsertSession(fresh) }
                        reloadSessions(fresh.id)
                    }
                }) {
                    Icon(Icons.Filled.Add, contentDescription = "New Chat", tint = DevxColors.AccentBlueLight)
                }

                IconButton(onClick = {
                    if (messages.isNotEmpty()) {
                        val exported = messages.joinToString("\n\n") { "${it.role.uppercase()}:\n${it.content}" }
                        val intent = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_SUBJECT, "DEVX AI Chat Export")
                            putExtra(Intent.EXTRA_TEXT, exported)
                        }
                        context.startActivity(Intent.createChooser(intent, "Export Chat"))
                    }
                }) {
                    Icon(Icons.Filled.Share, contentDescription = "Export Chat", tint = DevxColors.TextSecondary, modifier = Modifier.size(18.dp))
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("en" to "English", "ta" to "தமிழ்").forEach { (code, label) ->
                        val sel = language == code
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (sel) DevxColors.AccentBlue else DevxColors.BgSurface)
                                .clickable { language = code }
                                .padding(horizontal = 10.dp, vertical = 5.dp)
                        ) {
                            Text(label, color = if (sel) Color.White else DevxColors.TextSecondary, fontSize = 11.sp, fontWeight = FontWeight.Medium)
                        }
                    }

                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (useLocalRag) DevxColors.SuccessBg else DevxColors.BgSurface)
                            .border(1.dp, if (useLocalRag) DevxColors.Success else DevxColors.Border, RoundedCornerShape(8.dp))
                            .clickable { useLocalRag = !useLocalRag }
                            .padding(horizontal = 8.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Filled.Psychology, contentDescription = null, tint = if (useLocalRag) DevxColors.Success else DevxColors.TextMuted, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("RAG Memory", color = if (useLocalRag) DevxColors.Success else DevxColors.TextSecondary, fontSize = 11.sp)
                    }
                }

                if (sessions.size > 1 && activeSessionId != null) {
                    IconButton(
                        onClick = {
                            val delId = activeSessionId ?: return@IconButton
                            scope.launch {
                                withContext(Dispatchers.IO) {
                                    db.chatDao().deleteMessagesForSession(delId)
                                    db.chatDao().deleteSession(delId)
                                }
                                activeSessionId = null
                                reloadSessions()
                            }
                        },
                        modifier = Modifier.size(28.dp)
                    ) {
                        Icon(Icons.Filled.Delete, contentDescription = "Delete Session", tint = DevxColors.Danger, modifier = Modifier.size(16.dp))
                    }
                }
            }
        }

        HorizontalDivider(color = DevxColors.Border)

        // Honest Runtime Banner when no local server is connected
        if (!runtimeState.connected) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(DevxColors.WarningBg)
                    .clickable { onOpenModels() }
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Filled.Warning, contentDescription = null, tint = DevxColors.Warning, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(8.dp))
                Text(
                    "No local model connected. Tap here to open Models & connect llama-server / GGUF.",
                    color = DevxColors.Warning,
                    fontSize = 11.sp,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        // Messages List
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            contentPadding = PaddingValues(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (messages.isEmpty()) {
                item {
                    Card(colors = devxCardColors(), border = devxCardBorder(), shape = DevxCardShape) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                if (language == "ta") "வணக்கம்! DEVX AI உள்ளூர் உதவியாளர்" else "DEVX AI Local Conversational Assistant",
                                color = DevxColors.TextPrimary,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                if (language == "ta") {
                                    "ஆஃப்லைன் GGUF மாடல், Room SQLite RAG நினைவகம் மற்றும் கோப்பு இணைப்புடன் தமிழ் மற்றும் ஆங்கிலத்தில் உரையாடுங்கள்."
                                } else {
                                    "Supports English & Tamil, Room SQLite Local RAG memory, document attachments, and offline GGUF inference via llama-server or Ollama."
                                },
                                color = DevxColors.TextSecondary,
                                fontSize = 12.sp
                            )
                            val starters = if (language == "ta") {
                                listOf(
                                    "Kotlin Jetpack Compose MVVM கட்டமைப்பை தமிழில் விளக்கு",
                                    "6GB RAM Android போனுக்கு சிறந்த GGUF மாடல் எது?"
                                )
                            } else {
                                listOf(
                                    "Explain Jetpack Compose state hoisting with a Kotlin example",
                                    "How do I optimize Qwen2.5-Coder GGUF for 6GB RAM Android?"
                                )
                            }
                            starters.forEach { s ->
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(DevxColors.BgElevated)
                                        .clickable { inputText = s }
                                        .padding(10.dp)
                                ) {
                                    Text(s, color = DevxColors.AccentBlueLight, fontSize = 12.sp)
                                }
                            }
                        }
                    }
                }
            }

            items(messages, key = { it.id }) { msg ->
                val isUser = msg.role == "user"
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = if (isUser) Alignment.End else Alignment.Start
                ) {
                    Card(
                        colors = devxCardColors(elevated = isUser),
                        border = devxCardBorder(highlight = isUser),
                        shape = DevxCardShape,
                        modifier = Modifier.fillMaxWidth(0.92f)
                    ) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    if (isUser) "You" else "DEVX AI" + (if (msg.modelUsed.isNotBlank()) " · ${msg.modelUsed}" else ""),
                                    color = if (isUser) DevxColors.AccentBlueLight else DevxColors.Success,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Icon(
                                    Icons.Filled.ContentCopy,
                                    contentDescription = "Copy",
                                    tint = DevxColors.TextMuted,
                                    modifier = Modifier
                                        .size(15.dp)
                                        .clickable { clipboard.setText(AnnotatedString(msg.content)) }
                                )
                            }
                            Text(
                                msg.content,
                                color = DevxColors.TextPrimary,
                                fontSize = 13.sp,
                                lineHeight = 19.sp
                            )
                            if (msg.ragSources.isNotBlank()) {
                                Text(
                                    "RAG Sources: ${msg.ragSources}",
                                    color = DevxColors.TextMuted,
                                    fontSize = 10.sp,
                                    fontFamily = FontFamily.Monospace
                                )
                            }
                            if (!isUser) {
                                val extractedHtml = remember(msg.content) { extractPreviewableHtml(msg.content) }
                                if (extractedHtml != null) {
                                    Button(
                                        onClick = { onPreviewHtml(extractedHtml) },
                                        colors = ButtonDefaults.buttonColors(containerColor = DevxColors.AccentBlue),
                                        shape = DevxButtonShape,
                                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                                    ) {
                                        Icon(Icons.Filled.Visibility, contentDescription = null, modifier = Modifier.size(15.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("Run Live Preview on Local Server", fontSize = 12.sp)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Composer Bar
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(DevxColors.BgRail)
                .padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (attachedFileName != null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(DevxColors.AccentBlueBg)
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Attached: $attachedFileName (${attachedText.length} chars)", color = DevxColors.AccentBlueLight, fontSize = 11.sp)
                    Text("Remove", color = DevxColors.Danger, fontSize = 11.sp, modifier = Modifier.clickable {
                        attachedFileName = null
                        attachedText = ""
                    })
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                IconButton(onClick = { attachLauncher.launch(arrayOf("text/*", "application/json", "application/xml")) }) {
                    Icon(Icons.Filled.AttachFile, contentDescription = "Attach File", tint = DevxColors.TextSecondary)
                }
                OutlinedTextField(
                    value = inputText,
                    onValueChange = { inputText = it },
                    modifier = Modifier.weight(1f),
                    maxLines = 4,
                    placeholder = {
                        Text(
                            if (language == "ta") "தமிழில் அல்லது ஆங்கிலத்தில் கேளுங்கள்..." else "Ask DEVX AI...",
                            fontSize = 13.sp
                        )
                    },
                    colors = devxTextFieldColors(),
                    shape = DevxButtonShape
                )
                Button(
                    onClick = { sendMessage(inputText) },
                    enabled = inputText.isNotBlank() && !isSending,
                    colors = ButtonDefaults.buttonColors(containerColor = DevxColors.AccentBlue),
                    shape = DevxButtonShape,
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 14.dp)
                ) {
                    Icon(Icons.Filled.Send, contentDescription = "Send", modifier = Modifier.size(18.dp))
                }
            }
        }
    }
}

private fun extractPreviewableHtml(markdown: String): String? {
    val fencedRegex = Regex("```(?:html|htm)\\s*([\\s\\S]*?)```", RegexOption.IGNORE_CASE)
    val fenced = fencedRegex.find(markdown)?.groupValues?.getOrNull(1)?.trim()
    if (!fenced.isNullOrBlank() && (fenced.contains("<html", ignoreCase = true) || fenced.contains("<body", ignoreCase = true) || fenced.contains("<div", ignoreCase = true))) {
        return fenced
    }
    val lower = markdown.lowercase()
    val startIdx = lower.indexOf("<!doctype html").takeIf { it >= 0 } ?: lower.indexOf("<html")
    val endIdx = lower.lastIndexOf("</html>")
    if (startIdx >= 0 && endIdx > startIdx) {
        return markdown.substring(startIdx, endIdx + 7).trim()
    }
    return null
}
