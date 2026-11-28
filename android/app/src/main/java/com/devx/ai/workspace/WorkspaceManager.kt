package com.devx.ai.workspace

import android.content.Context
import com.devx.ai.engine.AiGeneratedFile
import com.devx.ai.git.JGitManager
import com.devx.ai.workflow.AndroidWorkflowGenerator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

data class WorkspaceProject(
    val id: String,
    val dir: File,
    val fileCount: Int,
    val hasPreview: Boolean,
    val hasApkWorkflow: Boolean
)

data class FileChangeRecord(
    val path: String,
    val action: String, // "created" | "edited"
    val linesAdded: Int
)

data class AgentActivityEvent(
    val id: String = UUID.randomUUID().toString(),
    val kind: String, // "thought" | "file" | "exec"
    val title: String,
    val detail: String = "",
    val filePath: String? = null,
    val linesAdded: Int = 0,
    val status: String = "done" // "running" | "done" | "error"
)

data class AiWriteReport(
    val projectId: String,
    val changedFiles: List<FileChangeRecord>,
    val previewEntry: String?,
    val gitCommitted: Boolean
)

/**
 * Real local filesystem + JGit workspace manager.
 * Contains ZERO hardcoded example apps or fake placeholder preview templates —
 * every file written comes from the user's loaded AI model or manual edits.
 */
class WorkspaceManager(
    private val context: Context,
    private val gitManager: JGitManager
) {
    val workspaceRoot: File = File(context.filesDir, "devx_workspace").apply {
        if (!exists()) mkdirs()
    }

    fun listProjects(): List<WorkspaceProject> {
        val dirs = workspaceRoot.listFiles { f -> f.isDirectory && !f.name.startsWith(".") }
            ?.sortedByDescending { it.lastModified() }
            ?: return emptyList()

        return dirs.map { dir ->
            val files = listRelativeFiles(dir)
            WorkspaceProject(
                id = dir.name,
                dir = dir,
                fileCount = files.size,
                hasPreview = files.any { it == "index.html" || it == "preview/index.html" || it == "dist/index.html" || it == "public/index.html" },
                hasApkWorkflow = File(dir, ".github/workflows/build-android-apk.yml").exists()
            )
        }
    }

    fun projectDir(projectId: String): File {
        val safe = projectId.replace(Regex("[^a-zA-Z0-9._-]"), "")
        return File(workspaceRoot, safe)
    }

    fun listRelativeFiles(dir: File): List<String> {
        if (!dir.exists()) return emptyList()
        return dir.walkTopDown()
            .onEnter { it.name != ".git" && it.name != "build" && it.name != "node_modules" }
            .filter { it.isFile }
            .map { it.relativeTo(dir).path.replace('\\', '/') }
            .sorted()
            .toList()
    }

    fun readFile(projectId: String, relPath: String): String {
        val file = resolveSafeFile(projectDir(projectId), relPath)
        return if (file.exists() && file.isFile) file.readText(Charsets.UTF_8) else ""
    }

    fun writeFile(projectId: String, relPath: String, content: String) {
        val file = resolveSafeFile(projectDir(projectId), relPath)
        file.parentFile?.mkdirs()
        file.writeText(content, Charsets.UTF_8)
    }

    fun deleteFile(projectId: String, relPath: String): Boolean {
        val file = resolveSafeFile(projectDir(projectId), relPath)
        return if (file.exists() && file.isFile) file.delete() else false
    }

    fun findPreviewHtml(projectId: String): Pair<String?, String> {
        val dir = projectDir(projectId)
        val candidates = listOf("index.html", "preview/index.html", "dist/index.html", "public/index.html", "web/index.html")
        for (c in candidates) {
            val f = File(dir, c)
            if (f.exists() && f.isFile) return c to f.readText(Charsets.UTF_8)
        }
        return null to ""
    }

    fun injectAndroidWorkflow(projectId: String): String {
        val yaml = AndroidWorkflowGenerator.generate(appName = projectId, includeNdkCmake = false)
        writeFile(projectId, ".github/workflows/build-android-apk.yml", yaml)
        writeFile(
            projectId,
            "gradle/wrapper/gradle-wrapper.properties",
            "distributionBase=GRADLE_USER_HOME\ndistributionPath=wrapper/dists\ndistributionUrl=https\\://services.gradle.org/distributions/gradle-8.13-bin.zip\nzipStoreBase=GRADLE_USER_HOME\nzipStorePath=wrapper/dists\n"
        )
        return yaml
    }

    fun searchAcrossFiles(projectId: String, query: String): List<Triple<String, Int, String>> {
        val q = query.trim().lowercase()
        if (q.length < 2) return emptyList()
        val dir = projectDir(projectId)
        val hits = mutableListOf<Triple<String, Int, String>>()
        for (rel in listRelativeFiles(dir)) {
            val lines = runCatching { File(dir, rel).readLines() }.getOrDefault(emptyList())
            lines.forEachIndexed { idx, line ->
                if (line.lowercase().contains(q)) {
                    hits.add(Triple(rel, idx + 1, line.trim().take(120)))
                    if (hits.size >= 40) return hits
                }
            }
        }
        return hits
    }

    fun slugFromPrompt(prompt: String): String {
        val lower = prompt.lowercase()
        return lower
            .replace(Regex("^(create|build|make|generate|design|write)\\s+(?:(an|a|the|me)\\s+)?"), "")
            .replace(Regex("\\b(android|app|application|mobile|please|bro)\\b"), " ")
            .replace(Regex("[^a-z0-9]+"), "-")
            .trim('-')
            .take(26)
            .trimEnd('-')
            .ifEmpty { "project-${System.currentTimeMillis() % 10000}" }
    }

    suspend fun createEmptyProject(explicitName: String): WorkspaceProject = withContext(Dispatchers.IO) {
        val cleanName = explicitName
            .lowercase()
            .replace(Regex("[^a-z0-9_-]+"), "-")
            .trim('-')
            .ifEmpty { "project-${System.currentTimeMillis() % 10000}" }
        val dir = projectDir(cleanName)
        dir.mkdirs()
        if (!File(dir, ".git").exists()) {
            runCatching { gitManager.initRepository(dir) }
        }
        WorkspaceProject(
            id = cleanName,
            dir = dir,
            fileCount = listRelativeFiles(dir).size,
            hasPreview = findPreviewHtml(cleanName).first != null,
            hasApkWorkflow = File(dir, ".github/workflows/build-android-apk.yml").exists()
        )
    }

    /**
     * Writes real AI-generated files into the project workspace, commits via JGit,
     * and returns exact Created/Edited records + runnable preview entry if present.
     */
    suspend fun applyAiGeneratedFiles(
        projectId: String,
        files: List<AiGeneratedFile>,
        commitMessage: String,
        onFileWritten: suspend (FileChangeRecord) -> Unit = {}
    ): AiWriteReport = withContext(Dispatchers.IO) {
        val cleanId = projectId
            .lowercase()
            .replace(Regex("[^a-z0-9_-]+"), "-")
            .trim('-')
            .ifEmpty { "project-${System.currentTimeMillis() % 10000}" }
        val dir = projectDir(cleanId)
        dir.mkdirs()

        val changed = mutableListOf<FileChangeRecord>()
        for (item in files) {
            val target = resolveSafeFile(dir, item.path)
            val existed = target.exists()
            writeFile(cleanId, item.path, item.content)
            val rec = FileChangeRecord(
                path = item.path,
                action = if (existed) "edited" else "created",
                linesAdded = item.content.lines().size
            )
            changed.add(rec)
            onFileWritten(rec)
        }

        if (!File(dir, ".git").exists()) {
            runCatching { gitManager.initRepository(dir) }
        }
        val committed = runCatching {
            gitManager.commitAll(dir, commitMessage.take(72))
        }.isSuccess

        val previewEntry = findPreviewHtml(cleanId).first
        AiWriteReport(
            projectId = cleanId,
            changedFiles = changed,
            previewEntry = previewEntry,
            gitCommitted = committed
        )
    }

    /**
     * Reads the active project's real file tree + compact source excerpt so the loaded AI
     * can inspect and genuinely modify existing files during follow-up turns.
     */
    fun buildProjectContextForAi(projectId: String, maxChars: Int = 2200): String {
        if (projectId.isBlank()) return ""
        val dir = projectDir(projectId)
        if (!dir.exists()) return ""
        val files = listRelativeFiles(dir)
        if (files.isEmpty()) return "Project '$projectId' is currently empty."

        val sb = StringBuilder()
        sb.append("Active project: ").append(projectId).append("\n")
        sb.append("Existing files: ").append(files.take(20).joinToString(", ")).append("\n")

        val priorityFiles = listOf("index.html", "preview/index.html", "style.css", "script.js") +
            files.filter { it.endsWith(".html") || it.endsWith(".css") || it.endsWith(".js") || it.endsWith(".kt") || it.endsWith(".py") }
        val visited = mutableSetOf<String>()
        for (rel in priorityFiles) {
            if (rel !in files || !visited.add(rel)) continue
            val content = readFile(projectId, rel)
            if (content.isBlank()) continue
            val remaining = maxChars - sb.length
            if (remaining < 180) break
            sb.append("\n--- ").append(rel).append(" ---\n")
            sb.append(content.take(remaining - 40))
        }
        return sb.toString()
    }

    private fun resolveSafeFile(base: File, relPath: String): File {
        val cleaned = relPath.trim().removePrefix("/").replace('\\', '/')
        require(cleaned.isNotEmpty() && !cleaned.contains("..")) { "Invalid workspace path: $relPath" }
        val target = File(base, cleaned).canonicalFile
        val root = base.canonicalFile
        require(target.path.startsWith(root.path)) { "Path escapes project workspace" }
        return target
    }
}
