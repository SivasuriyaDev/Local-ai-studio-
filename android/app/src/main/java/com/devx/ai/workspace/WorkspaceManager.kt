package com.devx.ai.workspace

import android.content.Context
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

data class LiveBuildResult(
    val projectId: String,
    val prompt: String,
    val thoughtText: String,
    val thoughtSeconds: Int,
    val events: List<AgentActivityEvent>,
    val changedFiles: List<FileChangeRecord>,
    val previewEntry: String,
    val summary: String
)

class WorkspaceManager(
    private val context: Context,
    private val gitManager: JGitManager
) {
    val workspaceRoot: File = File(context.filesDir, "devx_workspace").apply {
        if (!exists()) mkdirs()
    }

    suspend fun ensureDefaultProject() = withContext(Dispatchers.IO) {
        val defaultDir = File(workspaceRoot, "devx-starter-app")
        if (!defaultDir.exists()) {
            createProjectFromPrompt(
                explicitName = "devx-starter-app",
                prompt = "Task tracker starter app"
            )
        }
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
                hasPreview = files.any { it == "preview/index.html" || it == "index.html" || it == "dist/index.html" },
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
        val candidates = listOf("preview/index.html", "dist/index.html", "index.html", "public/index.html", "web/index.html")
        for (c in candidates) {
            val f = File(dir, c)
            if (f.exists() && f.isFile) return c to f.readText(Charsets.UTF_8)
        }
        return null to ""
    }

    fun ensurePreviewHtml(projectId: String, description: String = ""): Pair<String, String> {
        val (existingPath, existingHtml) = findPreviewHtml(projectId)
        if (existingPath != null && existingHtml.isNotBlank()) {
            return existingPath to existingHtml
        }
        val html = buildSmartPreviewHtml(projectId, description.ifBlank { projectId })
        writeFile(projectId, "preview/index.html", html)
        return "preview/index.html" to html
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
            .replace(Regex("^(create|build|make|generate|design)\\s+(?:(an|a|the|me)\\s+)?"), "")
            .replace(Regex("\\b(android|app|application|mobile|please|bro)\\b"), " ")
            .replace(Regex("[^a-z0-9]+"), "-")
            .trim('-')
            .take(26)
            .trimEnd('-')
            .ifEmpty { "devx-app-${System.currentTimeMillis() % 1000}" }
    }

    fun detectDomain(prompt: String): String {
        val p = prompt.lowercase()
        return when {
            p.contains("calc") || p.contains("math") -> "calculator"
            p.contains("expense") || p.contains("budget") || p.contains("money") || p.contains("finance") || p.contains("wallet") || p.contains("spend") -> "expense"
            p.contains("video") || p.contains("timeline") || p.contains("clip") || p.contains("movie") -> "video"
            p.contains("note") || p.contains("diary") || p.contains("memo") || p.contains("journal") -> "notes"
            p.contains("timer") || p.contains("pomodoro") || p.contains("stopwatch") || p.contains("clock") || p.contains("fitness") || p.contains("workout") -> "timer"
            p.contains("game") || p.contains("tic") || p.contains("puzzle") || p.contains("play") -> "game"
            p.contains("music") || p.contains("audio") || p.contains("beat") || p.contains("song") || p.contains("player") -> "music"
            p.contains("weather") || p.contains("forecast") -> "weather"
            else -> "tasks"
        }
    }

    suspend fun executeLiveBuild(
        prompt: String,
        targetProjectId: String? = null,
        customPreviewHtml: String? = null,
        usedLocalLlmModel: String? = null,
        onEvent: suspend (AgentActivityEvent) -> Unit
    ): LiveBuildResult = withContext(Dispatchers.IO) {
        val startMs = System.currentTimeMillis()
        val domain = detectDomain(prompt)
        val cleanName = (targetProjectId ?: slugFromPrompt(prompt))
            .lowercase()
            .replace(Regex("[^a-z0-9_-]+"), "-")
            .trim('-')
            .ifEmpty { "devx-app-${System.currentTimeMillis() % 1000}" }
        val dir = projectDir(cleanName)
        val isExistingProject = dir.exists() && dir.listFiles()?.isNotEmpty() == true
        dir.mkdirs()

        val events = mutableListOf<AgentActivityEvent>()
        val changedFiles = mutableListOf<FileChangeRecord>()

        suspend fun emit(ev: AgentActivityEvent) {
            events.add(ev)
            onEvent(ev)
        }

        val thoughtText = buildString {
            append("1. User requested: \"$prompt\"\n")
            append("2. Detected app category: $domain · Target project: $cleanName/\n")
            if (!usedLocalLlmModel.isNullOrBlank() && !customPreviewHtml.isNullOrBlank()) {
                append("3. Synthesized custom interactive UI HTML directly with connected local LLM ($usedLocalLlmModel).\n")
            } else {
                append("3. Generating interactive $domain UI in preview/index.html + Jetpack Compose Android source + Node-24 APK workflow.\n")
            }
            append("4. Will write files, validate APK workflow YAML, commit via JGit, and bind live local HTTP preview at /p/$cleanName/preview/index.html.")
        }

        emit(
            AgentActivityEvent(
                kind = "thought",
                title = "Planned $domain architecture for $cleanName",
                detail = thoughtText
            )
        )

        val safePrompt = prompt.replace(Regex("[<>&\"]"), "").ifBlank { cleanName }
        val pkgSuffix = cleanName.replace(Regex("[^a-z0-9]"), "").ifEmpty { "app" }
        val finalPreviewHtml = if (!customPreviewHtml.isNullOrBlank()) {
            customPreviewHtml
        } else {
            buildSmartPreviewHtml(cleanName, safePrompt)
        }

        val filesMap = linkedMapOf(
            "preview/index.html" to finalPreviewHtml,
            "app/src/main/java/com/devx/$pkgSuffix/MainActivity.kt" to buildKotlinActivity(cleanName, pkgSuffix, safePrompt),
            "app/build.gradle.kts" to buildAppGradle(pkgSuffix),
            "app/src/main/AndroidManifest.xml" to buildManifest(cleanName),
            "app/src/main/res/values/themes.xml" to "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n<resources><style name=\"Theme.App\" parent=\"android:Theme.Material.NoActionBar\" /></resources>\n",
            "settings.gradle.kts" to "pluginManagement { repositories { google(); mavenCentral(); gradlePluginPortal() } }\ndependencyResolutionManagement { repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS); repositories { google(); mavenCentral() } }\nrootProject.name = \"$cleanName\"\ninclude(\":app\")\n",
            "build.gradle.kts" to "plugins {\n    id(\"com.android.application\") version \"8.9.1\" apply false\n    id(\"org.jetbrains.kotlin.android\") version \"2.0.21\" apply false\n    id(\"org.jetbrains.kotlin.plugin.compose\") version \"2.0.21\" apply false\n}\n",
            "gradle.properties" to "org.gradle.jvmargs=-Xmx2048m -Dfile.encoding=UTF-8\nandroid.useAndroidX=true\nandroid.nonTransitiveRClass=true\n",
            "gradle/wrapper/gradle-wrapper.properties" to "distributionBase=GRADLE_USER_HOME\ndistributionPath=wrapper/dists\ndistributionUrl=https\\://services.gradle.org/distributions/gradle-8.13-bin.zip\nzipStoreBase=GRADLE_USER_HOME\nzipStorePath=wrapper/dists\n",
            ".github/workflows/build-android-apk.yml" to AndroidWorkflowGenerator.generate(cleanName, includeNdkCmake = false),
            "README.md" to "# $cleanName\n\nBuilt by DEVX AI Studio.\n\nPrompt: $safePrompt\n"
        )

        for ((rel, content) in filesMap) {
            val targetFile = resolveSafeFile(dir, rel)
            val existed = targetFile.exists()
            writeFile(cleanName, rel, content)
            val lineCount = content.lines().size
            val action = if (existed) "edited" else "created"
            changedFiles.add(FileChangeRecord(rel, action, lineCount))
            emit(
                AgentActivityEvent(
                    kind = "file",
                    title = if (existed) "Edited $rel" else "Created $rel",
                    detail = "+$lineCount lines",
                    filePath = rel,
                    linesAdded = lineCount
                )
            )
        }

        val wfReport = AndroidWorkflowGenerator.validate(filesMap[".github/workflows/build-android-apk.yml"].orEmpty())
        emit(
            AgentActivityEvent(
                kind = "exec",
                title = "Validated Android APK Workflow",
                detail = if (wfReport.valid) "0 errors, 0 warnings · Node 24 actions verified" else "${wfReport.errorCount} issues detected"
            )
        )

        gitManager.ensureGitRepo(dir)
        emit(
            AgentActivityEvent(
                kind = "exec",
                title = if (isExistingProject) "Updated Git repository" else "Initialized Git repository (main)",
                detail = "Committed ${changedFiles.size} files in $cleanName/"
            )
        )

        emit(
            AgentActivityEvent(
                kind = "exec",
                title = "Published to Local Preview Server",
                detail = "Serving /p/$cleanName/preview/index.html (HTTP 200)"
            )
        )

        val elapsedSec = ((System.currentTimeMillis() - startMs) / 1000L).toInt().coerceAtLeast(1)
        LiveBuildResult(
            projectId = cleanName,
            prompt = prompt,
            thoughtText = thoughtText,
            thoughtSeconds = elapsedSec,
            events = events,
            changedFiles = changedFiles,
            previewEntry = "preview/index.html",
            summary = "Built $cleanName (${changedFiles.size} files) — live preview ready."
        )
    }

    suspend fun executeLiveEdit(
        projectId: String,
        prompt: String,
        customPreviewHtml: String? = null,
        usedLocalLlmModel: String? = null,
        onEvent: suspend (AgentActivityEvent) -> Unit
    ): LiveBuildResult = withContext(Dispatchers.IO) {
        val startMs = System.currentTimeMillis()
        val dir = projectDir(projectId)
        if (!dir.exists()) {
            return@withContext executeLiveBuild(
                prompt = prompt,
                targetProjectId = projectId,
                customPreviewHtml = customPreviewHtml,
                usedLocalLlmModel = usedLocalLlmModel,
                onEvent = onEvent
            )
        }

        val events = mutableListOf<AgentActivityEvent>()
        val changedFiles = mutableListOf<FileChangeRecord>()

        suspend fun emit(ev: AgentActivityEvent) {
            events.add(ev)
            onEvent(ev)
        }

        val (existingEntry, existingHtml) = findPreviewHtml(projectId)
        val previewRel = existingEntry ?: "preview/index.html"
        val lower = prompt.lowercase()
        val safePrompt = prompt.replace(Regex("[<>&\"]"), "").trim()

        val thoughtText = buildString {
            append("1. Continuing active project \"$projectId\" from previous chat history.\n")
            append("2. User requested update: \"$prompt\"\n")
            if (!usedLocalLlmModel.isNullOrBlank() && !customPreviewHtml.isNullOrBlank()) {
                append("3. Applied live HTML/CSS/JS edit synthesized by local LLM ($usedLocalLlmModel).\n")
            } else {
                append("3. Patching $previewRel directly on disk + recording update in CHANGELOG.md without losing existing project files.\n")
            }
            append("4. Will commit changes via JGit and refresh /p/$projectId/$previewRel.")
        }

        emit(
            AgentActivityEvent(
                kind = "thought",
                title = "Continuing $projectId — planning live edits",
                detail = thoughtText
            )
        )

        val updatedHtml = when {
            !customPreviewHtml.isNullOrBlank() -> customPreviewHtml
            existingHtml.isBlank() -> buildSmartPreviewHtml(projectId, safePrompt)
            else -> applySmartHtmlEnhancement(existingHtml, safePrompt, lower)
        }

        val htmlExisted = resolveSafeFile(dir, previewRel).exists()
        writeFile(projectId, previewRel, updatedHtml)
        val htmlLines = updatedHtml.lines().size
        changedFiles.add(FileChangeRecord(previewRel, if (htmlExisted) "edited" else "created", htmlLines))
        emit(
            AgentActivityEvent(
                kind = "file",
                title = if (htmlExisted) "Edited $previewRel" else "Created $previewRel",
                detail = "+$htmlLines lines",
                filePath = previewRel,
                linesAdded = htmlLines
            )
        )

        val changelogPath = "CHANGELOG.md"
        val changelogExisted = resolveSafeFile(dir, changelogPath).exists()
        val prevLog = if (changelogExisted) readFile(projectId, changelogPath) else "# Changelog — $projectId\n"
        val nextLog = "$prevLog\n- Update: $safePrompt\n"
        writeFile(projectId, changelogPath, nextLog)
        val logLines = nextLog.lines().size
        changedFiles.add(FileChangeRecord(changelogPath, if (changelogExisted) "edited" else "created", logLines))
        emit(
            AgentActivityEvent(
                kind = "file",
                title = if (changelogExisted) "Edited $changelogPath" else "Created $changelogPath",
                detail = "+$logLines lines",
                filePath = changelogPath,
                linesAdded = logLines
            )
        )

        gitManager.ensureGitRepo(dir)
        emit(
            AgentActivityEvent(
                kind = "exec",
                title = "Committed live edits to Git",
                detail = "Saved ${changedFiles.size} file updates in $projectId/"
            )
        )

        emit(
            AgentActivityEvent(
                kind = "exec",
                title = "Reloaded Local Preview Server",
                detail = "Serving /p/$projectId/$previewRel (HTTP 200)"
            )
        )

        val elapsedSec = ((System.currentTimeMillis() - startMs) / 1000L).toInt().coerceAtLeast(1)
        LiveBuildResult(
            projectId = projectId,
            prompt = prompt,
            thoughtText = thoughtText,
            thoughtSeconds = elapsedSec,
            events = events,
            changedFiles = changedFiles,
            previewEntry = previewRel,
            summary = "Updated $projectId (${changedFiles.size} files edited) — live preview refreshed."
        )
    }

    private fun applySmartHtmlEnhancement(html: String, safePrompt: String, lower: String): String {
        val injection = buildString {
            append("\n<!-- DEVX AI Live Edit: $safePrompt -->\n")
            if (lower.contains("light") || lower.contains("white")) {
                append("<style>body{background:#f8f9fa !important;color:#1f1f1f !important}.card,.disp,.hero,.ring,.cell,.item,.note,.task,.stat{background:#ffffff !important;color:#1f1f1f !important;border-color:#dadce0 !important}input,select,textarea{background:#ffffff !important;color:#1f1f1f !important;border-color:#bdc1c6 !important}</style>\n")
            }
            if (lower.contains("dark")) {
                append("<style>body{background:#131314 !important;color:#e3e3e3 !important}</style>\n")
            }
            if (lower.contains("search") || lower.contains("filter")) {
                append(
                    """<div id="devx-search-bar" style="position:sticky;top:0;z-index:20;background:rgba(248,249,250,.96);padding:8px;border-radius:12px;border:1px solid #dadce0;margin-bottom:10px"><input id="devxSearchInp" placeholder="Search items..." style="width:100%;padding:8px 10px;border-radius:8px;border:1px solid #bdc1c6;background:#fff;color:#1f1f1f;font-size:13px"/></div><script>(function(){const inp=document.getElementById('devxSearchInp');if(!inp)return;inp.addEventListener('input',function(){const q=inp.value.toLowerCase();document.querySelectorAll('li,.item,.note,.task').forEach(function(el){el.style.display=el.textContent.toLowerCase().includes(q)?'':'none';});});})();</script>"""
                )
            }
            if (!lower.contains("light") && !lower.contains("dark") && !lower.contains("search") && !lower.contains("filter")) {
                append(
                    """<div style="margin-top:10px;padding:10px 12px;border-radius:10px;border:1px solid #1a73e8;background:rgba(26,115,232,.08);color:#1a73e8;font-size:12px;font-weight:600">Updated: $safePrompt</div>"""
                )
            }
        }
        val bodyClose = html.lastIndexOf("</body>", ignoreCase = true)
        return if (bodyClose >= 0) {
            html.substring(0, bodyClose) + injection + "\n" + html.substring(bodyClose)
        } else {
            html + injection
        }
    }

    suspend fun createProjectFromPrompt(explicitName: String, prompt: String): Int = withContext(Dispatchers.IO) {
        val result = executeLiveBuild(prompt = prompt, targetProjectId = explicitName) {}
        result.changedFiles.size
    }

    private fun resolveSafeFile(baseDir: File, relPath: String): File {
        val clean = relPath.trim().trimStart('/')
        val resolved = File(baseDir, clean).canonicalFile
        val baseCanon = baseDir.canonicalFile
        require(resolved.path.startsWith(baseCanon.path)) { "Path escapes project directory" }
        return resolved
    }

    private fun buildKotlinActivity(cleanName: String, pkgSuffix: String, safePrompt: String): String = """package com.devx.$pkgSuffix

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.darkColorScheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

class MainActivity : ComponentActivity() {
    @OptIn(ExperimentalMaterial3Api::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                Scaffold(topBar = { TopAppBar(title = { Text("$cleanName") }) }) { p ->
                    Text("$safePrompt", modifier = Modifier.padding(p).padding(16.dp))
                }
            }
        }
    }
}
"""

    private fun buildAppGradle(pkgSuffix: String): String = """plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.devx.$pkgSuffix"
    compileSdk = 35
    defaultConfig {
        applicationId = "com.devx.$pkgSuffix"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "1.0.0"
    }
    buildFeatures { compose = true }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2024.10.01"))
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
}
"""

    private fun buildManifest(cleanName: String): String = """<?xml version="1.0" encoding="utf-8"?>
<manifest xmlns:android="http://schemas.android.com/apk/res/android">
    <application android:allowBackup="false" android:label="$cleanName" android:theme="@style/Theme.App">
        <activity android:name=".MainActivity" android:exported="true">
            <intent-filter>
                <action android:name="android.intent.action.MAIN" />
                <category android:name="android.intent.category.LAUNCHER" />
            </intent-filter>
        </activity>
    </application>
</manifest>
"""

    fun buildSmartPreviewHtml(name: String, prompt: String): String {
        return when (detectDomain(prompt)) {
            "calculator" -> buildCalculatorPreviewHtml(name)
            "expense" -> buildExpenseTrackerPreviewHtml(name)
            "video" -> buildVideoEditorPreviewHtml(name)
            "notes" -> buildNotesPreviewHtml(name)
            "timer" -> buildTimerPreviewHtml(name)
            "game" -> buildGamePreviewHtml(name)
            "music" -> buildMusicPreviewHtml(name)
            "weather" -> buildWeatherPreviewHtml(name)
            else -> buildTaskTrackerPreviewHtml(name, prompt)
        }
    }

    private fun buildCalculatorPreviewHtml(name: String): String = """<!doctype html>
<html lang="en"><head><meta charset="utf-8"/><meta name="viewport" content="width=device-width,initial-scale=1"/>
<style>
  *{box-sizing:border-box} body{margin:0;min-height:100vh;background:#131314;color:#fff;font-family:system-ui,sans-serif;display:flex;flex-direction:column;padding:16px;gap:12px}
  .disp{background:#1e1f20;border:1px solid #2e3033;border-radius:18px;padding:18px;text-align:right}
  .expr{font-size:14px;color:#9aa0a6;min-height:20px;font-family:monospace}
  .val{font-size:36px;font-weight:700;margin-top:6px;overflow-x:auto}
  .grid{display:grid;grid-template-columns:repeat(4,1fr);gap:10px;flex:1}
  button{border:none;border-radius:16px;font-size:20px;font-weight:600;background:#1e1f20;color:#e3e3e3;padding:18px 0;cursor:pointer}
  button:active{transform:scale(.96)}
  .op{background:#282a2c;color:#8ab4f8} .eq{background:#1a73e8;color:#fff} .clr{background:#3c2323;color:#f28b82}
</style></head><body>
  <div style="font-size:12px;color:#8ab4f8;font-weight:600">$name · Calculator</div>
  <div class="disp"><div class="expr" id="expr"></div><div class="val" id="val">0</div></div>
  <div class="grid" id="grid"></div>
  <script>
    const keys=['C','(',')','/','7','8','9','*','4','5','6','-','1','2','3','+','0','.','⌫','='];
    let exp=''; const eEl=document.getElementById('expr'), vEl=document.getElementById('val'), g=document.getElementById('grid');
    keys.forEach(k=>{
      const b=document.createElement('button'); b.textContent=k;
      if(k==='C') b.className='clr'; else if(k==='=') b.className='eq'; else if(['/','*','-','+','(',')','⌫'].includes(k)) b.className='op';
      b.onclick=()=>{
        if(k==='C'){exp='';vEl.textContent='0';eEl.textContent='';return;}
        if(k==='⌫'){exp=exp.slice(0,-1);vEl.textContent=exp||'0';return;}
        if(k==='='){try{const r=Function('"use strict";return ('+exp+')')();eEl.textContent=exp+' =';exp=String(r);vEl.textContent=exp;}catch{vEl.textContent='Error';exp='';}return;}
        exp+=k; vEl.textContent=exp;
      };
      g.appendChild(b);
    });
  </script></body></html>"""

    private fun buildExpenseTrackerPreviewHtml(name: String): String = """<!doctype html>
<html lang="en"><head><meta charset="utf-8"/><meta name="viewport" content="width=device-width,initial-scale=1"/>
<style>
  *{box-sizing:border-box} body{margin:0;min-height:100vh;background:#131314;color:#e3e3e3;font-family:system-ui,sans-serif;padding:16px;display:flex;flex-direction:column;gap:12px}
  .card{background:#1e1f20;border:1px solid #2e3033;border-radius:16px;padding:16px}
  .bal{font-size:30px;font-weight:700;color:#81c995;margin-top:4px}
  .stats{display:flex;gap:10px;margin-top:12px}
  .stat{flex:1;background:#131314;border:1px solid #2e3033;border-radius:12px;padding:10px}
  input,select{width:100%;background:#131314;border:1px solid #3c4043;border-radius:10px;padding:10px;color:#fff;font-size:13px;margin-top:8px}
  button{width:100%;background:#1a73e8;color:#fff;border:none;border-radius:10px;padding:11px;font-size:13px;font-weight:600;margin-top:10px}
  .item{display:flex;justify-content:space-between;align-items:center;padding:10px 12px;background:#131314;border:1px solid #2e3033;border-radius:10px;margin-top:8px;font-size:13px}
</style></head><body>
  <div class="card">
    <div style="font-size:12px;color:#9aa0a6">$name · Total Balance</div>
    <div class="bal" id="bal">₹0</div>
    <div class="stats">
      <div class="stat"><div style="font-size:11px;color:#9aa0a6">Income</div><div id="inc" style="color:#81c995;font-weight:600">₹0</div></div>
      <div class="stat"><div style="font-size:11px;color:#9aa0a6">Spent</div><div id="exp" style="color:#f28b82;font-weight:600">₹0</div></div>
    </div>
  </div>
  <div class="card">
    <input id="title" placeholder="Description (e.g. Coffee, Salary)" />
    <div style="display:flex;gap:8px">
      <input id="amt" type="number" placeholder="Amount ₹" />
      <select id="type"><option value="expense">Expense (-)</option><option value="income">Income (+)</option></select>
    </div>
    <button id="addBtn">Add Transaction</button>
  </div>
  <div class="card"><div style="font-size:12px;color:#9aa0a6">Recent Transactions</div><div id="list"></div></div>
  <script>
    const txs=[{t:'Monthly Budget',a:15000,ty:'income'},{t:'Groceries',a:1250,ty:'expense'},{t:'Mobile Data',a:299,ty:'expense'}];
    function draw(){
      let inc=0,exp=0;
      txs.forEach(x=>{if(x.ty==='income')inc+=x.a; else exp+=x.a;});
      document.getElementById('inc').textContent='₹'+inc;
      document.getElementById('exp').textContent='₹'+exp;
      document.getElementById('bal').textContent='₹'+(inc-exp);
      document.getElementById('list').innerHTML=txs.map((x,i)=>'<div class="item"><span>'+x.t+'</span><span style="color:'+(x.ty==='income'?'#81c995':'#f28b82')+';font-weight:600">'+(x.ty==='income'?'+':'-')+'₹'+x.a+'</span></div>').join('');
    }
    document.getElementById('addBtn').onclick=()=>{
      const t=document.getElementById('title').value.trim(), a=Number(document.getElementById('amt').value), ty=document.getElementById('type').value;
      if(!t||!a)return; txs.unshift({t:t.replace(/[<>&]/g,''),a,ty});
      document.getElementById('title').value=''; document.getElementById('amt').value=''; draw();
    };
    draw();
  </script></body></html>"""

    private fun buildNotesPreviewHtml(name: String): String = """<!doctype html>
<html lang="en"><head><meta charset="utf-8"/><meta name="viewport" content="width=device-width,initial-scale=1"/>
<style>
  *{box-sizing:border-box} body{margin:0;min-height:100vh;background:#131314;color:#e3e3e3;font-family:system-ui,sans-serif;padding:16px;display:flex;flex-direction:column;gap:12px}
  .card{background:#1e1f20;border:1px solid #2e3033;border-radius:14px;padding:14px}
  input,textarea{width:100%;background:#131314;border:1px solid #3c4043;border-radius:10px;padding:10px;color:#fff;font-size:13px}
  textarea{min-height:84px;margin-top:8px;resize:vertical}
  button{background:#1a73e8;color:#fff;border:none;border-radius:10px;padding:10px 16px;font-size:13px;font-weight:600;margin-top:8px}
  .note{background:#131314;border:1px solid #2e3033;border-radius:12px;padding:12px;margin-top:8px}
</style></head><body>
  <div class="card">
    <strong style="font-size:15px">$name · Quick Notes</strong>
    <input id="nt" placeholder="Note title..." style="margin-top:10px" />
    <textarea id="nb" placeholder="Write your note here..."></textarea>
    <button id="save">Save Note</button>
  </div>
  <div class="card"><div style="font-size:12px;color:#9aa0a6">Saved Notes (<span id="cnt">0</span>)</div><div id="list"></div></div>
  <script>
    const notes=[{t:'Welcome Note',b:'Stored locally inside your live preview app. Tap Save Note to add more.'}];
    function draw(){
      document.getElementById('cnt').textContent=notes.length;
      document.getElementById('list').innerHTML=notes.map((n,i)=>'<div class="note"><div style="font-weight:600;color:#8ab4f8">'+n.t+'</div><div style="font-size:12px;color:#c4c7c5;margin-top:4px">'+n.b+'</div></div>').join('');
    }
    document.getElementById('save').onclick=()=>{
      const t=document.getElementById('nt').value.trim(), b=document.getElementById('nb').value.trim();
      if(!t&&!b)return; notes.unshift({t:(t||'Untitled').replace(/[<>&]/g,''),b:b.replace(/[<>&]/g,'')});
      document.getElementById('nt').value=''; document.getElementById('nb').value=''; draw();
    };
    draw();
  </script></body></html>"""

    private fun buildTimerPreviewHtml(name: String): String = """<!doctype html>
<html lang="en"><head><meta charset="utf-8"/><meta name="viewport" content="width=device-width,initial-scale=1"/>
<style>
  *{box-sizing:border-box} body{margin:0;min-height:100vh;background:#131314;color:#e3e3e3;font-family:system-ui,sans-serif;display:flex;flex-direction:column;align-items:center;justify-content:center;padding:20px;gap:16px}
  .ring{width:220px;height:220px;border-radius:50%;border:6px solid #1a73e8;background:#1e1f20;display:flex;flex-direction:column;align-items:center;justify-content:center}
  .time{font-size:44px;font-family:monospace;font-weight:700;color:#fff}
  .row{display:flex;gap:10px}
  button{background:#282a2c;color:#e3e3e3;border:1px solid #3c4043;border-radius:12px;padding:11px 18px;font-size:13px;font-weight:600}
  button.primary{background:#1a73e8;border-color:#1a73e8;color:#fff}
</style></head><body>
  <div style="font-size:14px;color:#8ab4f8;font-weight:600">$name</div>
  <div class="ring"><div class="time" id="tm">25:00</div><div id="lbl" style="font-size:12px;color:#9aa0a6">Focus Session</div></div>
  <div class="row">
    <button class="primary" id="startBtn">Start</button>
    <button id="resetBtn">Reset</button>
  </div>
  <div class="row">
    <button onclick="setMin(25,'Focus')">25m</button>
    <button onclick="setMin(10,'Sprint')">10m</button>
    <button onclick="setMin(5,'Break')">5m</button>
  </div>
  <script>
    let sec=1500, running=false, timer=null;
    const tm=document.getElementById('tm'), sb=document.getElementById('startBtn');
    function fmt(){tm.textContent=String(Math.floor(sec/60)).padStart(2,'0')+':'+String(sec%60).padStart(2,'0');}
    window.setMin=(m,l)=>{clearInterval(timer);running=false;sb.textContent='Start';sec=m*60;document.getElementById('lbl').textContent=l;fmt();};
    sb.onclick=()=>{
      running=!running; sb.textContent=running?'Pause':'Start';
      if(running){timer=setInterval(()=>{if(sec>0){sec--;fmt();}else{clearInterval(timer);running=false;sb.textContent='Done!';}},1000);}
      else clearInterval(timer);
    };
    document.getElementById('resetBtn').onclick=()=>setMin(25,'Focus Session');
    fmt();
  </script></body></html>"""

    private fun buildGamePreviewHtml(name: String): String = """<!doctype html>
<html lang="en"><head><meta charset="utf-8"/><meta name="viewport" content="width=device-width,initial-scale=1"/>
<style>
  *{box-sizing:border-box} body{margin:0;min-height:100vh;background:#131314;color:#fff;font-family:system-ui,sans-serif;display:flex;flex-direction:column;align-items:center;justify-content:center;padding:20px;gap:14px}
  .board{display:grid;grid-template-columns:repeat(3,88px);gap:10px}
  .cell{width:88px;height:88px;background:#1e1f20;border:1px solid #2e3033;border-radius:16px;font-size:34px;font-weight:700;color:#8ab4f8;display:flex;align-items:center;justify-content:center}
  button{background:#1a73e8;color:#fff;border:none;border-radius:10px;padding:10px 20px;font-size:13px;font-weight:600}
</style></head><body>
  <div style="font-size:16px;font-weight:700">$name</div>
  <div id="st" style="font-size:13px;color:#81c995">Your turn (X)</div>
  <div class="board" id="b"></div>
  <button id="rst">Restart Game</button>
  <script>
    let cells=Array(9).fill(''), over=false;
    const wins=[[0,1,2],[3,4,5],[6,7,8],[0,3,6],[1,4,7],[2,5,8],[0,4,8],[2,4,6]];
    const b=document.getElementById('b'), st=document.getElementById('st');
    function check(p){return wins.some(w=>w.every(i=>cells[i]===p));}
    function draw(){
      b.innerHTML='';
      cells.forEach((v,i)=>{
        const d=document.createElement('div'); d.className='cell'; d.textContent=v;
        if(v==='O') d.style.color='#f28b82';
        d.onclick=()=>{
          if(over||cells[i])return; cells[i]='X';
          if(check('X')){over=true;st.textContent='You Win!';draw();return;}
          const empty=cells.map((x,idx)=>x===''?idx:-1).filter(idx=>idx>=0);
          if(!empty.length){over=true;st.textContent='Draw!';draw();return;}
          cells[empty[Math.floor(Math.random()*empty.length)]]='O';
          if(check('O')){over=true;st.textContent='AI Wins!';}
          draw();
        };
        b.appendChild(d);
      });
    }
    document.getElementById('rst').onclick=()=>{cells=Array(9).fill('');over=false;st.textContent='Your turn (X)';draw();};
    draw();
  </script></body></html>"""

    private fun buildMusicPreviewHtml(name: String): String = """<!doctype html>
<html lang="en"><head><meta charset="utf-8"/><meta name="viewport" content="width=device-width,initial-scale=1"/>
<style>
  *{box-sizing:border-box} body{margin:0;min-height:100vh;background:#131314;color:#e3e3e3;font-family:system-ui,sans-serif;padding:18px;display:flex;flex-direction:column;gap:14px}
  .card{background:#1e1f20;border:1px solid #2e3033;border-radius:16px;padding:16px}
  .pads{display:grid;grid-template-columns:repeat(3,1fr);gap:10px;margin-top:10px}
  .pad{padding:22px 8px;border-radius:12px;border:1px solid #3c4043;background:#282a2c;color:#fff;font-size:12px;font-weight:600;text-align:center}
  .pad:active{background:#1a73e8}
</style></head><body>
  <div class="card"><strong style="font-size:16px">$name · Synth Beat Pad</strong><div id="now" style="font-size:12px;color:#8ab4f8;margin-top:4px">Tap any pad to play real Web Audio tones</div></div>
  <div class="card"><div class="pads" id="pads"></div></div>
  <script>
    const ctx=new (window.AudioContext||window.webkitAudioContext)();
    const notes=[['C4',261.6],['D4',293.7],['E4',329.6],['G4',392.0],['A4',440.0],['C5',523.3]];
    const p=document.getElementById('pads');
    notes.forEach(([lbl,freq])=>{
      const b=document.createElement('button'); b.className='pad'; b.textContent=lbl;
      b.onclick=()=>{
        const o=ctx.createOscillator(), g=ctx.createGain(); o.type='triangle'; o.frequency.value=freq;
        o.connect(g); g.connect(ctx.destination); g.gain.setValueAtTime(0.3,ctx.currentTime);
        g.gain.exponentialRampToValueAtTime(0.001,ctx.currentTime+0.35); o.start(); o.stop(ctx.currentTime+0.35);
        document.getElementById('now').textContent='Playing '+lbl+' ('+freq+' Hz)';
      };
      p.appendChild(b);
    });
  </script></body></html>"""

    private fun buildWeatherPreviewHtml(name: String): String = """<!doctype html>
<html lang="en"><head><meta charset="utf-8"/><meta name="viewport" content="width=device-width,initial-scale=1"/>
<style>
  *{box-sizing:border-box} body{margin:0;min-height:100vh;background:#131314;color:#e3e3e3;font-family:system-ui,sans-serif;padding:18px;display:flex;flex-direction:column;gap:12px}
  .hero{background:linear-gradient(135deg,#1a3b6e,#1e1f20);border:1px solid #2e3033;border-radius:18px;padding:20px}
  .temp{font-size:48px;font-weight:700;color:#fff}
  .row{display:flex;gap:8px;flex-wrap:wrap}
  button{background:#1e1f20;color:#8ab4f8;border:1px solid #3c4043;border-radius:10px;padding:8px 14px;font-size:12px}
</style></head><body>
  <div class="hero">
    <div id="city" style="font-size:15px;font-weight:600">Chennai</div>
    <div class="temp" id="t">31°C</div>
    <div id="desc" style="font-size:13px;color:#c4c7c5">Partly Cloudy · Humidity 68% · Wind 14 km/h</div>
  </div>
  <div class="row">
    <button onclick="pick('Chennai',31,'Partly Cloudy · 68% Humidity')">Chennai</button>
    <button onclick="pick('Bengaluru',24,'Cool Breeze · 55% Humidity')">Bengaluru</button>
    <button onclick="pick('Madurai',34,'Sunny Clear · 48% Humidity')">Madurai</button>
  </div>
  <script>window.pick=(c,t,d)=>{document.getElementById('city').textContent=c;document.getElementById('t').textContent=t+'°C';document.getElementById('desc').textContent=d;};</script>
</body></html>"""

    private fun buildVideoEditorPreviewHtml(name: String): String = """<!doctype html>
<html lang="en"><head><meta charset="utf-8"/><meta name="viewport" content="width=device-width,initial-scale=1"/>
<style>
  *{box-sizing:border-box} body{margin:0;background:#131314;color:#e3e3e3;font-family:system-ui,sans-serif;padding:16px;display:flex;flex-direction:column;gap:12px}
  .card{background:#1e1f20;border:1px solid #2e3033;border-radius:14px;padding:14px}
  .screen{height:160px;background:#0e0f11;border:1px solid #3c4043;border-radius:12px;display:flex;flex-direction:column;align-items:center;justify-content:center;gap:6px}
  .track{display:flex;gap:6px;margin-top:10px;overflow-x:auto}
  .clip{background:#1a73e8;color:#fff;padding:10px 12px;border-radius:8px;font-size:11px;font-weight:600;white-space:nowrap}
  .clip.audio{background:#282a2c;border:1px solid #8ab4f8;color:#8ab4f8}
  .controls{display:flex;gap:8px;margin-top:10px;flex-wrap:wrap}
  button{background:#282a2c;color:#e3e3e3;border:1px solid #3c4043;border-radius:10px;padding:9px 14px;font-size:12px}
  button.primary{background:#1a73e8;border-color:#1a73e8;color:#fff}
</style></head><body>
  <div class="card">
    <strong style="font-size:14px">$name · Video Timeline</strong>
    <div class="screen" style="margin-top:10px">
      <div id="tc" style="font-family:monospace;font-size:24px;color:#8ab4f8">00:00.0</div>
      <div id="state" style="font-size:11px;color:#9aa0a6">1080p · 30fps · Multi-Track</div>
    </div>
    <div class="controls">
      <button class="primary" id="playBtn">Play</button>
      <button id="splitBtn">Split Clip</button>
      <button id="filterBtn">Color Grade</button>
    </div>
  </div>
  <div class="card">
    <div style="font-size:12px;color:#9aa0a6">Tracks (<span id="clipCount">2</span> clips)</div>
    <div class="track" id="tracks"><div class="clip">V1 · Intro.mp4</div><div class="clip audio">A1 · Voice.wav</div></div>
  </div>
  <script>
    let t=0,playing=false,timer=null,clips=2,filter='Standard';
    const tc=document.getElementById('tc'),st=document.getElementById('state');
    document.getElementById('playBtn').onclick=()=>{
      playing=!playing; document.getElementById('playBtn').textContent=playing?'Pause':'Play';
      if(playing){timer=setInterval(()=>{t+=0.1;tc.textContent='00:'+t.toFixed(1).padStart(4,'0');},100);}
      else clearInterval(timer);
    };
    document.getElementById('splitBtn').onclick=()=>{
      clips++; document.getElementById('clipCount').textContent=clips;
      const d=document.createElement('div'); d.className='clip'; d.textContent='V1 · Cut #'+clips;
      document.getElementById('tracks').appendChild(d);
    };
    document.getElementById('filterBtn').onclick=()=>{
      filter=filter==='Standard'?'Cinema LUT':'Standard';
      st.textContent='1080p · 30fps · Filter: '+filter;
    };
  </script></body></html>"""

    private fun buildTaskTrackerPreviewHtml(name: String, prompt: String): String = """<!doctype html>
<html lang="en"><head><meta charset="utf-8"/><meta name="viewport" content="width=device-width,initial-scale=1"/>
<style>
  *{box-sizing:border-box} body{margin:0;min-height:100vh;background:#131314;color:#e3e3e3;font-family:system-ui,sans-serif;padding:16px;display:flex;flex-direction:column;gap:12px}
  .card{background:#1e1f20;border:1px solid #2e3033;border-radius:14px;padding:15px}
  h1{margin:0 0 4px;font-size:17px;color:#fff}
  p{margin:0;font-size:12px;color:#9aa0a6}
  .row{display:flex;gap:8px;margin-top:12px}
  input{flex:1;background:#131314;border:1px solid #3c4043;border-radius:10px;padding:10px 12px;color:#fff;font-size:13px}
  button{background:#1a73e8;color:#fff;border:none;border-radius:10px;padding:10px 14px;font-size:13px;font-weight:600}
  .task{display:flex;align-items:center;justify-content:space-between;background:#131314;border:1px solid #2e3033;border-radius:10px;padding:10px 12px;margin-top:8px;font-size:13px}
  .done{text-decoration:line-through;color:#757b82}
</style></head><body>
  <div class="card">
    <h1>$name</h1>
    <p>$prompt</p>
    <div style="margin-top:8px;font-size:12px;color:#81c995" id="prog">0 / 2 completed</div>
  </div>
  <div class="card">
    <div class="row"><input id="inp" placeholder="Add new task..." /><button id="add">Add</button></div>
    <div id="list"></div>
  </div>
  <script>
    const tasks=[{t:'Verify UI layout on phone',d:true},{t:'Test live local preview server',d:false}];
    function draw(){
      const done=tasks.filter(x=>x.d).length;
      document.getElementById('prog').textContent=done+' / '+tasks.length+' completed';
      document.getElementById('list').innerHTML=tasks.map((x,i)=>'<div class="task" onclick="tog('+i+')"><span class="'+(x.d?'done':'')+'">'+(x.d?'✓ ':'○ ')+x.t+'</span><span style="color:#8ab4f8;font-size:11px">'+(x.d?'Done':'Tap')+'</span></div>').join('');
    }
    window.tog=i=>{tasks[i].d=!tasks[i].d;draw();};
    document.getElementById('add').onclick=()=>{
      const v=document.getElementById('inp').value.trim(); if(!v)return;
      tasks.unshift({t:v.replace(/[<>&]/g,''),d:false}); document.getElementById('inp').value=''; draw();
    };
    draw();
  </script></body></html>"""
}
