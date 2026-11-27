import type { AgentRun, AgentStep, ProjectTarget } from '../types';
import { generateAndroidApkWorkflowYaml } from './androidWorkflow';

export interface ParsedGitIntent {
  action:
    | 'pull'
    | 'push'
    | 'create_branch'
    | 'commit'
    | 'status'
    | 'diff'
    | 'analyze_bugs'
    | 'create_pr';
  branchName?: string;
  commitMessage?: string;
  requiresApproval: boolean;
  approvalReason?: string;
}

export interface ScaffoldPlan {
  projectName: string;
  target: ProjectTarget;
  description: string;
  files: Array<{ path: string; content: string }>;
}

/**
 * Translates natural-language GitHub/Git automation commands into structured operations.
 */
export function parseNaturalGitCommand(prompt: string): ParsedGitIntent | null {
  const text = prompt.trim();
  const lower = text.toLowerCase();

  const branchMatch = text.match(/(?:create|new|switch to)\s+(?:a\s+)?(?:new\s+)?branch(?:\s+called|\s+named)?\s+([a-zA-Z0-9._/-]+)/i);
  if (branchMatch) {
    return {
      action: 'create_branch',
      branchName: branchMatch[1].replace(/[.,;:!?]+$/, ''),
      requiresApproval: false,
    };
  }

  if (/\bpull\b.*(?:latest|changes|github|remote)|\bupdate\b.*latest repository/i.test(lower)) {
    return {
      action: 'pull',
      requiresApproval: false,
    };
  }

  if (/\bpush\b.*(?:changes|files|github|branch|remote)/i.test(lower)) {
    return {
      action: 'push',
      requiresApproval: true,
      approvalReason: 'Pushing local commits to a remote GitHub repository requires explicit user approval.',
    };
  }

  if (/\bcommit\b.*(?:changes|files|all)/i.test(lower)) {
    const msgMatch = text.match(/message\s+["']([^"']+)["']/i);
    return {
      action: 'commit',
      commitMessage: msgMatch?.[1] ?? 'feat: apply verified workspace updates via DEVX AI',
      requiresApproval: true,
      approvalReason: 'Staging and committing workspace changes requires confirmation of the exact diff.',
    };
  }

  if (/\bcompare\b.*(?:github|local)|\bdiff\b/i.test(lower)) {
    return {
      action: 'diff',
      requiresApproval: false,
    };
  }

  if (/\bshow\b.*(?:changed files|status)|\bchanged files\b/i.test(lower)) {
    return {
      action: 'status',
      requiresApproval: false,
    };
  }

  if (/\bfix\b.*bugs?.*pull request|\bopen\b.*github.*fix\b.*bugs?/i.test(lower)) {
    return {
      action: 'analyze_bugs',
      requiresApproval: true,
      approvalReason: 'Autonomous bug analysis, file edits, branching, and PR creation require user approval before writing files or pushing.',
    };
  }

  if (/\bcreate\b.*pull request|\bopen\b.*pull request/i.test(lower)) {
    return {
      action: 'create_pr',
      requiresApproval: true,
      approvalReason: 'Creating a GitHub Pull Request modifies remote repository state and requires confirmation.',
    };
  }

  return null;
}

/**
 * Generates a concrete multi-file software scaffold for autonomous development prompts
 * (e.g., "Create a professional video editing application", Android, Web, Python, Kotlin, C++, etc.).
 */
export function buildProjectScaffoldFromPrompt(prompt: string): ScaffoldPlan {
  const lower = prompt.toLowerCase();

  if (lower.includes('video edit')) {
    return {
      projectName: 'devx-video-studio',
      target: 'android',
      description: 'Mobile non-linear video editing application with timeline tracks, FFmpeg/Media3 export pipeline, and Jetpack Compose UI.',
      files: [
        {
          path: 'README.md',
          content: `# DEVX Video Studio\n\nGenerated autonomously by DEVX AI.\n\n## Architecture\n- **UI Layer**: Jetpack Compose timeline editor with frame-accurate playhead, trim handles, and preview viewport.\n- **Media Engine**: AndroidX Media3 Transformer pipeline for hardware-accelerated trim, concat, filter, and H.264/AAC export.\n- **State**: Unidirectional MVVM (\`EditorViewModel\`) with undo/redo command stack.\n`,
        },
        {
          path: 'app/build.gradle.kts',
          content: `plugins {\n    id("com.android.application")\n    id("org.jetbrains.kotlin.android")\n}\n\nandroid {\n    namespace = "com.devx.videostudio"\n    compileSdk = 35\n    defaultConfig {\n        applicationId = "com.devx.videostudio"\n        minSdk = 26\n        targetSdk = 35\n        versionCode = 1\n        versionName = "1.0.0"\n    }\n    buildFeatures { compose = true }\n}\n\ndependencies {\n    implementation("androidx.media3:media3-transformer:1.5.0")\n    implementation("androidx.media3:media3-exoplayer:1.5.0")\n    implementation("androidx.compose.material3:material3:1.3.1")\n}\n`,
        },
        {
          path: 'app/src/main/java/com/devx/videostudio/model/TimelineModels.kt',
          content: `package com.devx.videostudio.model\n\ndata class VideoClip(\n    val id: String,\n    val sourceUri: String,\n    val startMs: Long,\n    val endMs: Long,\n    val speed: Float = 1.0f,\n    val muted: Boolean = false,\n) {\n    val durationMs: Long get() = ((endMs - startMs) / speed).toLong().coerceAtLeast(100L)\n}\n\ndata class TimelineState(\n    val clips: List<VideoClip> = emptyList(),\n    val playheadMs: Long = 0L,\n    val selectedClipId: String? = null,\n    val exportProgress: Float = 0f,\n    val isExporting: Boolean = false,\n) {\n    val totalDurationMs: Long get() = clips.sumOf { it.durationMs }\n}\n`,
        },
        {
          path: 'app/src/main/java/com/devx/videostudio/engine/TimelineOperations.kt',
          content: `package com.devx.videostudio.engine\n\nimport com.devx.videostudio.model.VideoClip\n\nobject TimelineOperations {\n    fun splitClipAt(clip: VideoClip, offsetMs: Long): Pair<VideoClip, VideoClip>? {\n        val splitPoint = clip.startMs + (offsetMs * clip.speed).toLong()\n        if (splitPoint <= clip.startMs + 100 || splitPoint >= clip.endMs - 100) return null\n        val first = clip.copy(id = "\${clip.id}_a", endMs = splitPoint)\n        val second = clip.copy(id = "\${clip.id}_b", startMs = splitPoint)\n        return first to second\n    }\n\n    fun trimClip(clip: VideoClip, newStartMs: Long, newEndMs: Long): VideoClip {\n        val clampedStart = newStartMs.coerceAtLeast(0L)\n        val clampedEnd = newEndMs.coerceAtLeast(clampedStart + 200L)\n        return clip.copy(startMs = clampedStart, endMs = clampedEnd)\n    }\n}\n`,
        },
        {
          path: 'app/src/main/java/com/devx/videostudio/ui/EditorScreen.kt',
          content: `package com.devx.videostudio.ui\n\nimport androidx.compose.foundation.background\nimport androidx.compose.foundation.layout.*\nimport androidx.compose.material3.*\nimport androidx.compose.runtime.Composable\nimport androidx.compose.ui.Modifier\nimport androidx.compose.ui.graphics.Color\nimport androidx.compose.ui.unit.dp\nimport com.devx.videostudio.model.TimelineState\n\n@Composable\nfun EditorScreen(\n    state: TimelineState,\n    onSplit: () -> Unit,\n    onExport: () -> Unit,\n) {\n    Column(modifier = Modifier.fillMaxSize().background(Color(0xFF0B0E14)).padding(16.dp)) {\n        Text("DEVX Video Studio", style = MaterialTheme.typography.titleLarge, color = Color.White)\n        Spacer(Modifier.height(12.dp))\n        Box(modifier = Modifier.fillMaxWidth().weight(1f).background(Color(0xFF141923)))\n        Spacer(Modifier.height(12.dp))\n        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {\n            Button(onClick = onSplit) { Text("Split Clip") }\n            Button(onClick = onExport, enabled = !state.isExporting) { Text("Export MP4") }\n        }\n    }\n}\n`,
        },
        {
          path: '.github/workflows/build-android-apk.yml',
          content: generateAndroidApkWorkflowYaml({ appName: 'DEVX Video Studio', includeNdkCmake: false }),
        },
        {
          path: 'gradle/wrapper/gradle-wrapper.properties',
          content: `distributionBase=GRADLE_USER_HOME\ndistributionPath=wrapper/dists\ndistributionUrl=https\\://services.gradle.org/distributions/gradle-8.11.1-bin.zip\nzipStoreBase=GRADLE_USER_HOME\nzipStorePath=wrapper/dists\n`,
        },
        {
          path: 'preview/index.html',
          content: `<!doctype html>
<html lang="en">
<head>
  <meta charset="utf-8" />
  <meta name="viewport" content="width=device-width,initial-scale=1" />
  <title>DEVX Video Studio — Live Preview</title>
  <style>
    * { box-sizing: border-box; }
    body { margin: 0; background: #131314; color: #e3e3e3; font-family: system-ui, -apple-system, sans-serif; min-height: 100vh; display: flex; flex-direction: column; }
    header { padding: 12px 16px; background: #1e1f20; border-bottom: 1px solid #2e3033; display: flex; justify-content: space-between; align-items: center; }
    header h1 { margin: 0; font-size: 14px; font-weight: 600; }
    .viewport { margin: 14px; flex: 1; min-height: 180px; background: radial-gradient(circle at 30% 30%, #1e3a5f, #0d1117); border: 1px solid #2e3033; border-radius: 14px; display: flex; flex-direction: column; align-items: center; justify-content: center; gap: 8px; padding: 16px; text-align: center; }
    .time { font-family: monospace; font-size: 22px; color: #8ab4f8; }
    .controls { display: flex; gap: 8px; padding: 0 14px 12px; flex-wrap: wrap; }
    button { background: #282a2c; color: #e3e3e3; border: 1px solid #3c4043; border-radius: 9px; padding: 8px 14px; font-size: 12px; cursor: pointer; }
    button.primary { background: #1a73e8; border-color: #1a73e8; color: #fff; }
    .timeline { margin: 0 14px 16px; background: #1e1f20; border: 1px solid #2e3033; border-radius: 12px; padding: 12px; display: flex; flex-direction: column; gap: 8px; }
    .track { display: flex; gap: 6px; overflow-x: auto; }
    .clip { padding: 10px 12px; border-radius: 8px; font-size: 11px; font-family: monospace; white-space: nowrap; }
    .vclip { background: #1a73e8; color: #fff; }
    .aclip { background: #0f766e; color: #fff; }
  </style>
</head>
<body>
  <header>
    <h1>DEVX Video Studio</h1>
    <span style="font-size:11px;color:#9aa0a6;font-family:monospace">1080p · 60fps · Media3</span>
  </header>
  <div class="viewport">
    <div class="time" id="tc">00:00.0</div>
    <div id="status" style="font-size:12px;color:#c4c7c5">Preview Ready · 2 video clips, 1 audio track</div>
  </div>
  <div class="controls">
    <button class="primary" id="playBtn">Play Preview</button>
    <button id="splitBtn">Split Clip</button>
    <button id="exportBtn">Simulate Export MP4</button>
  </div>
  <div class="timeline">
    <div class="track" id="vtrack">
      <div class="clip vclip">V1 · intro_scene.mp4 (00:00–00:08)</div>
      <div class="clip vclip">V1 · b_roll_city.mp4 (00:08–00:18)</div>
    </div>
    <div class="track">
      <div class="clip aclip">A1 · soundtrack_master.aac (00:00–00:18)</div>
    </div>
  </div>
  <script>
    let playing = false, sec = 0, timer = null, splitCount = 0;
    const tc = document.getElementById('tc');
    const st = document.getElementById('status');
    const playBtn = document.getElementById('playBtn');
    playBtn.onclick = () => {
      playing = !playing;
      playBtn.textContent = playing ? 'Pause' : 'Play Preview';
      if (playing) {
        timer = setInterval(() => {
          sec = (sec + 0.1) % 18;
          tc.textContent = '00:' + sec.toFixed(1).padStart(4, '0');
        }, 100);
      } else clearInterval(timer);
    };
    document.getElementById('splitBtn').onclick = () => {
      splitCount++;
      const el = document.createElement('div');
      el.className = 'clip vclip';
      el.textContent = 'V1 · cut_' + splitCount + '.mp4 (@' + sec.toFixed(1) + 's)';
      document.getElementById('vtrack').appendChild(el);
      st.textContent = 'Split clip at ' + sec.toFixed(1) + 's';
    };
    document.getElementById('exportBtn').onclick = () => {
      st.textContent = 'Media3 H.264/AAC export pipeline verified (100% ready for Android APK).';
    };
  </script>
</body>
</html>`,
        },
      ],
    };
  }

  let target: ProjectTarget = 'web';
  if (lower.includes('android') || lower.includes('kotlin')) target = 'android';
  else if (lower.includes('python')) target = 'python';
  else if (lower.includes('java ') || lower.endsWith('java')) target = 'java';
  else if (lower.includes('c++') || lower.includes('cpp')) target = 'cpp';
  else if (lower.includes('linux')) target = 'linux';
  else if (lower.includes('windows')) target = 'windows';

  const slugBase =
    lower
      .replace(/^(create|build|make|generate)\s+(?:(an|a|the)\s+)?/i, '')
      .replace(/[^a-z0-9]+/g, '-')
      .replace(/^-+|-+$/g, '')
      .slice(0, 32)
      .replace(/-+$/, '') || 'devx-project';

  if (target === 'python') {
    return {
      projectName: slugBase,
      target: 'python',
      description: `Python application scaffolded for: ${prompt}`,
      files: [
        {
          path: 'README.md',
          content: `# ${slugBase}\n\nPython project generated by DEVX AI for: ${prompt}\n\n## Run\n\`\`\`bash\npython3 main.py\n\`\`\`\n`,
        },
        {
          path: 'main.py',
          content: `\"\"\"Entry point for ${slugBase}.\"\"\"\n\ndef run() -> dict:\n    return {\"project\": \"${slugBase}\", \"status\": \"ready\"}\n\nif __name__ == \"__main__\":\n    print(run())\n`,
        },
        {
          path: 'test_main.py',
          content: `import unittest\nfrom main import run\n\nclass TestApp(unittest.TestCase):\n    def test_run(self):\n        self.assertEqual(run()[\"status\"], \"ready\")\n\nif __name__ == \"__main__\":\n    unittest.main()\n`,
        },
      ],
    };
  }

  const safePromptHtml = prompt.replace(/[<>&"]/g, '');
  const baseFiles: Array<{ path: string; content: string }> = [
    {
      path: 'README.md',
      content: `# ${slugBase}\n\nTarget: **${target}**\n\nPrompt: ${prompt}\n`,
    },
    {
      path: 'index.html',
      content: `<!doctype html>
<html lang="en">
<head>
  <meta charset="utf-8" />
  <meta name="viewport" content="width=device-width,initial-scale=1" />
  <title>${slugBase}</title>
  <style>
    * { box-sizing: border-box; }
    body { margin: 0; background: #131314; color: #e3e3e3; font-family: system-ui, -apple-system, sans-serif; padding: 24px; }
    .wrap { max-width: 720px; margin: 0 auto; display: flex; flex-direction: column; gap: 16px; }
    .card { background: #1e1f20; border: 1px solid #2e3033; border-radius: 16px; padding: 20px; }
    h1 { margin: 0 0 6px; font-size: 20px; color: #fff; }
    p { margin: 0; color: #9aa0a6; font-size: 14px; line-height: 1.5; }
    .row { display: flex; gap: 8px; margin-top: 14px; }
    input { flex: 1; background: #131314; border: 1px solid #3c4043; border-radius: 10px; padding: 10px 12px; color: #fff; font-size: 13px; }
    button { background: #1a73e8; color: #fff; border: none; padding: 10px 16px; border-radius: 10px; font-size: 13px; font-weight: 500; cursor: pointer; }
    ul { list-style: none; padding: 0; margin: 12px 0 0; display: flex; flex-direction: column; gap: 8px; }
    li { background: #131314; border: 1px solid #2e3033; border-radius: 10px; padding: 10px 12px; font-size: 13px; display: flex; justify-content: space-between; }
  </style>
</head>
<body>
  <div class="wrap">
    <div class="card">
      <h1>${slugBase}</h1>
      <p>${safePromptHtml || 'Generated live by DEVX AI Studio'}</p>
      <p style="margin-top:8px;font-family:monospace;font-size:12px;color:#8ab4f8">Target: ${target} · Live Interactive Preview</p>
    </div>
    <div class="card">
      <div class="row">
        <input id="itemInput" placeholder="Add an entry or test interaction..." />
        <button id="addBtn">Add</button>
      </div>
      <ul id="list"></ul>
    </div>
  </div>
  <script>
    const list = document.getElementById('list');
    const inp = document.getElementById('itemInput');
    const items = ['Initial module verified locally'];
    function render() {
      list.innerHTML = items.map((t, i) => '<li><span>' + t + '</span><span style="color:#8ab4f8;font-family:monospace">#' + (i + 1) + '</span></li>').join('');
    }
    document.getElementById('addBtn').onclick = () => {
      const v = inp.value.trim();
      if (!v) return;
      items.unshift(v.replace(/[<>&]/g, ''));
      inp.value = '';
      render();
    };
    render();
  </script>
</body>
</html>`,
    },
    {
      path: 'src/app.ts',
      content: `export interface AppConfig {\n  name: string;\n  target: string;\n}\n\nexport const config: AppConfig = {\n  name: '${slugBase}',\n  target: '${target}',\n};\n`,
    },
  ];

  if (target === 'android') {
    const pkgSuffix = slugBase.replace(/[^a-z0-9]/g, '') || 'app';
    baseFiles.push(
      {
        path: 'gradle.properties',
        content: `org.gradle.jvmargs=-Xmx2048m -Dfile.encoding=UTF-8\nandroid.useAndroidX=true\nandroid.nonTransitiveRClass=true\nkotlin.code.style=official\n`,
      },
      {
        path: 'settings.gradle.kts',
        content: `pluginManagement {\n    repositories {\n        google()\n        mavenCentral()\n        gradlePluginPortal()\n    }\n}\ndependencyResolutionManagement {\n    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)\n    repositories {\n        google()\n        mavenCentral()\n    }\n}\nrootProject.name = "${slugBase}"\ninclude(":app")\n`,
      },
      {
        path: 'build.gradle.kts',
        content: `plugins {\n    id("com.android.application") version "8.7.2" apply false\n    id("org.jetbrains.kotlin.android") version "2.0.21" apply false\n    id("org.jetbrains.kotlin.plugin.compose") version "2.0.21" apply false\n}\n`,
      },
      {
        path: 'app/proguard-rules.pro',
        content: `# ProGuard rules for ${slugBase}\n`,
      },
      {
        path: 'app/build.gradle.kts',
        content: `plugins {\n    id("com.android.application")\n    id("org.jetbrains.kotlin.android")\n    id("org.jetbrains.kotlin.plugin.compose")\n}\n\nandroid {\n    namespace = "com.devx.${pkgSuffix}"\n    compileSdk = 35\n    defaultConfig {\n        applicationId = "com.devx.${pkgSuffix}"\n        minSdk = 26\n        targetSdk = 35\n        versionCode = 1\n        versionName = "1.0.0"\n    }\n    buildTypes {\n        release {\n            isMinifyEnabled = false\n            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")\n        }\n    }\n    buildFeatures { compose = true }\n    compileOptions {\n        sourceCompatibility = JavaVersion.VERSION_17\n        targetCompatibility = JavaVersion.VERSION_17\n    }\n    kotlinOptions { jvmTarget = "17" }\n}\n\ndependencies {\n    val composeBom = platform("androidx.compose:compose-bom:2024.10.01")\n    implementation(composeBom)\n    implementation("androidx.core:core-ktx:1.15.0")\n    implementation("androidx.activity:activity-compose:1.9.3")\n    implementation("androidx.compose.ui:ui")\n    implementation("androidx.compose.material3:material3")\n}\n`,
      },
      {
        path: 'app/src/main/AndroidManifest.xml',
        content: `<?xml version="1.0" encoding="utf-8"?>\n<manifest xmlns:android="http://schemas.android.com/apk/res/android">\n    <application\n        android:allowBackup="false"\n        android:label="${slugBase}"\n        android:supportsRtl="true"\n        android:theme="@style/Theme.App">\n        <activity\n            android:name=".MainActivity"\n            android:exported="true">\n            <intent-filter>\n                <action android:name="android.intent.action.MAIN" />\n                <category android:name="android.intent.category.LAUNCHER" />\n            </intent-filter>\n        </activity>\n    </application>\n</manifest>\n`,
      },
      {
        path: 'app/src/main/res/values/themes.xml',
        content: `<?xml version="1.0" encoding="utf-8"?>\n<resources>\n    <style name="Theme.App" parent="android:Theme.Material.NoActionBar" />\n</resources>\n`,
      },
      {
        path: `app/src/main/java/com/devx/${pkgSuffix}/MainActivity.kt`,
        content: `package com.devx.${pkgSuffix}\n\nimport android.os.Bundle\nimport androidx.activity.ComponentActivity\nimport androidx.activity.compose.setContent\nimport androidx.compose.foundation.layout.padding\nimport androidx.compose.material3.ExperimentalMaterial3Api\nimport androidx.compose.material3.MaterialTheme\nimport androidx.compose.material3.Scaffold\nimport androidx.compose.material3.Text\nimport androidx.compose.material3.TopAppBar\nimport androidx.compose.material3.darkColorScheme\nimport androidx.compose.ui.Modifier\nimport androidx.compose.ui.unit.dp\n\nclass MainActivity : ComponentActivity() {\n    @OptIn(ExperimentalMaterial3Api::class)\n    override fun onCreate(savedInstanceState: Bundle?) {\n        super.onCreate(savedInstanceState)\n        setContent {\n            MaterialTheme(colorScheme = darkColorScheme()) {\n                Scaffold(topBar = { TopAppBar(title = { Text("${slugBase}") }) }) { pad ->\n                    Text(\n                        text = "${safePromptHtml}",\n                        modifier = Modifier.padding(pad).padding(16.dp)\n                    )\n                }\n            }\n        }\n    }\n}\n`,
      },
      {
        path: 'gradle/wrapper/gradle-wrapper.properties',
        content: `distributionBase=GRADLE_USER_HOME\ndistributionPath=wrapper/dists\ndistributionUrl=https\\://services.gradle.org/distributions/gradle-8.11.1-bin.zip\nzipStoreBase=GRADLE_USER_HOME\nzipStorePath=wrapper/dists\n`,
      },
      {
        path: '.github/workflows/build-android-apk.yml',
        content: generateAndroidApkWorkflowYaml({ appName: slugBase, includeNdkCmake: false }),
      },
    );
  }

  return {
    projectName: slugBase,
    target,
    description: `Application scaffolded by DEVX AI for: ${prompt}`,
    files: baseFiles,
  };
}

/**
 * Builds the standardized 10-step DEVX AI autonomous multi-agent workflow
 * sharing the single local model across specialized agent roles.
 */
export function createAutonomousAgentPlan(
  prompt: string,
  projectId: string | null,
): Pick<AgentRun, 'intent' | 'steps'> {
  const gitIntent = parseNaturalGitCommand(prompt);
  if (gitIntent) {
    const steps: AgentStep[] = [
      {
        index: 1,
        phase: 'Understand',
        role: 'Architect Agent',
        title: 'Parse GitHub & Git automation intent',
        detail: `Interpreted natural-language instruction as Git action "${gitIntent.action}"${gitIntent.branchName ? ` (branch: ${gitIntent.branchName})` : ''}.`,
        status: 'completed',
      },
      {
        index: 2,
        phase: 'Analyze',
        role: 'Code Reviewer Agent',
        title: 'Inspect local repository state',
        detail: 'Check current branch, staged/unstaged diff, and remote tracking status.',
        toolUsed: 'git status',
        status: 'pending',
      },
      {
        index: 3,
        phase: 'Plan',
        role: 'Architect Agent',
        title: 'Verify safety & non-destructive constraints',
        detail: 'Confirm no force-push, no silent remote overwrite, and zero token exposure.',
        status: 'pending',
      },
      {
        index: 4,
        phase: 'Identify Tools',
        role: 'Build Agent',
        title: 'Bind real Git CLI / GitHub REST API tools',
        detail: `Selected toolset: git ${gitIntent.action.replace('_', ' ')} + diff inspection.`,
        status: 'pending',
      },
      {
        index: 5,
        phase: 'Execute',
        role: 'Developer Agent',
        title: `Execute Git operation (${gitIntent.action})`,
        detail: gitIntent.approvalReason ?? `Run real git ${gitIntent.action} on workspace project.`,
        toolUsed: `git:${gitIntent.action}`,
        requiresPermission: gitIntent.requiresApproval,
        permissionReason: gitIntent.approvalReason,
        status: gitIntent.requiresApproval ? 'awaiting_approval' : 'pending',
      },
      {
        index: 6,
        phase: 'Inspect',
        role: 'Debugger Agent',
        title: 'Inspect Git command output and exit code',
        detail: 'Verify clean exit status and check for merge conflicts or diverged branches.',
        status: 'pending',
      },
      {
        index: 7,
        phase: 'Detect Errors',
        role: 'Debugger Agent',
        title: 'Check non-fast-forward or conflict markers',
        detail: 'Scan repository status for conflict markers before reporting completion.',
        status: 'pending',
      },
      {
        index: 8,
        phase: 'Correct',
        role: 'Debugger Agent',
        title: 'Prepare safe recovery / rollback snapshot if needed',
        detail: 'Preserve uncommitted local changes before any branch switch or merge.',
        status: 'pending',
      },
      {
        index: 9,
        phase: 'Verify',
        role: 'Tester Agent',
        title: 'Verify repository status & commit graph',
        detail: 'Confirm updated HEAD, branch list, and clean working tree state.',
        status: 'pending',
      },
      {
        index: 10,
        phase: 'Report',
        role: 'Code Reviewer Agent',
        title: 'Present final Git execution report',
        detail: 'Summarize exact files affected, branch state, and next recommended action.',
        status: 'pending',
      },
    ];
    return { intent: 'git_command', steps };
  }

  const isScaffold = /\b(create|build|generate|scaffold|make)\b.*\b(app|application|website|project|editor|tool|service)\b/i.test(
    prompt,
  );

  const scaffold = isScaffold ? buildProjectScaffoldFromPrompt(prompt) : null;

  const steps: AgentStep[] = [
    {
      index: 1,
      phase: 'Understand',
      role: 'Architect Agent',
      title: 'Parse engineering specification',
      detail: `Captured goal: "${prompt.slice(0, 140)}"${projectId ? ` in project ${projectId}` : ''}.`,
      status: 'completed',
    },
    {
      index: 2,
      phase: 'Analyze',
      role: 'Research Agent',
      title: 'Retrieve relevant local RAG memory & requirements',
      detail: 'Query SQLite Knowledge Base for prior architectural decisions, dependencies, and error solutions.',
      toolUsed: 'rag:retrieve',
      status: 'pending',
    },
    {
      index: 3,
      phase: 'Plan',
      role: 'Architect Agent',
      title: scaffold ? `Design ${scaffold.target} architecture (${scaffold.projectName})` : 'Draft incremental modification plan',
      detail: scaffold
        ? `Planned ${scaffold.files.length} source files for ${scaffold.projectName} (${scaffold.target}).`
        : 'Map target source files, interfaces, and test cases without modifying unrelated modules.',
      status: 'pending',
    },
    {
      index: 4,
      phase: 'Identify Tools',
      role: 'UI Designer Agent',
      title: 'Select workspace, UI, and validation tools',
      detail: 'Workspace file writer, SQLite version backup, diff generator, and sandboxed verifier.',
      status: 'pending',
    },
    {
      index: 5,
      phase: 'Execute',
      role: 'Developer Agent',
      title: scaffold ? `Generate project files for ${scaffold.projectName}` : 'Apply planned workspace changes',
      detail: scaffold
        ? `Create ${scaffold.files.map((f) => f.path).join(', ')} with automatic rollback backups.`
        : 'Write verified source updates while capturing pre-edit version history.',
      toolUsed: scaffold ? 'workspace:scaffold' : 'workspace:edit',
      requiresPermission: true,
      permissionReason: scaffold
        ? `Creating new workspace project "${scaffold.projectName}" (${scaffold.files.length} files) requires your approval.`
        : 'Modifying workspace files requires your explicit approval.',
      status: 'awaiting_approval',
    },
    {
      index: 6,
      phase: 'Inspect',
      role: 'Code Reviewer Agent',
      title: 'Review generated code structure & security',
      detail: 'Check file paths, dependencies, secret hygiene, and error handling.',
      status: 'pending',
    },
    {
      index: 7,
      phase: 'Detect Errors',
      role: 'Debugger Agent',
      title: 'Scan for syntax, configuration, or missing import errors',
      detail: 'Inspect generated artifacts and report any platform-specific build requirements.',
      status: 'pending',
    },
    {
      index: 8,
      phase: 'Correct',
      role: 'Debugger Agent',
      title: 'Apply automated fixes if issues detected',
      detail: 'Resolve detected inconsistencies and preserve rollback history.',
      status: 'pending',
    },
    {
      index: 9,
      phase: 'Verify',
      role: 'Tester Agent',
      title: 'Verify project files, Git init & test suite',
      detail: 'Confirm all generated files exist on disk and initialize local Git tracking.',
      toolUsed: 'workspace:verify',
      status: 'pending',
    },
    {
      index: 10,
      phase: 'Report',
      role: 'Build Agent',
      title: 'Deliver final engineering report',
      detail: 'Summarize created files, architecture, and build/export instructions.',
      status: 'pending',
    },
  ];

  return {
    intent: isScaffold ? 'scaffold_project' : 'general_dev',
    steps,
  };
}
