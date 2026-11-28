import { createPatch } from 'diff';
import {
  AlertTriangle,
  ArrowUp,
  Bot,
  Brain,
  Check,
  CheckCircle2,
  ChevronDown,
  ChevronRight,
  Code2,
  Copy,
  Cpu,
  Download,
  Eye,
  FileCode2,
  FilePlus,
  Folder,
  FolderPlus,
  History,
  Monitor,
  RefreshCw,
  RotateCcw,
  Save,
  Search,
  ShieldAlert,
  Smartphone,
  Square,
  Terminal,
  Trash2,
  Wrench,
  X,
} from 'lucide-react';
import { useCallback, useEffect, useRef, useState } from 'react';
import { extractAiGeneratedFiles } from '../lib/aiCodeParser';
import { apiFetch } from '../lib/api';
import type { WorkflowValidationReport } from '../lib/androidWorkflow';
import { type ActiveModelState, localLlmEngine } from '../lib/localLlm';
import type { AgentRun, FileNode, FileVersion, NavSection, ProjectSummary } from '../types';

interface ProjectsViewProps {
  projects: ProjectSummary[];
  selectedProjectId: string;
  onSelectProject: (id: string) => void;
  onRefreshProjects: () => Promise<void>;
  agentRuns: AgentRun[];
  onRefreshAgentRuns: () => Promise<void>;
  modelState: ActiveModelState;
  onNavigate: (section: NavSection) => void;
}

interface OpenTab {
  path: string;
  content: string;
  savedContent: string;
}

interface PreviewResponse {
  found: boolean;
  path: string | null;
  html: string;
  previewUrl?: string | null;
}

interface WorkflowResponse {
  exists: boolean;
  path: string;
  content: string;
  validation: WorkflowValidationReport;
}

export function ProjectsView({
  projects,
  selectedProjectId,
  onSelectProject,
  onRefreshProjects,
  agentRuns,
  onRefreshAgentRuns,
  modelState,
  onNavigate,
}: ProjectsViewProps) {
  // Top-level Google AI Studio right-canvas tab (Preview first!)
  const [studioTab, setStudioTab] = useState<'preview' | 'code' | 'workflow'>('preview');
  const [previewViewport, setPreviewViewport] = useState<'mobile' | 'desktop'>('mobile');
  const [previewData, setPreviewData] = useState<PreviewResponse>({
    found: false,
    path: null,
    html: '',
    previewUrl: null,
  });
  const [previewLoading, setPreviewLoading] = useState(false);
  const [previewNonce, setPreviewNonce] = useState(0);

  // Android APK Workflow inspector state
  const [workflowData, setWorkflowData] = useState<WorkflowResponse | null>(null);
  const [workflowBusy, setWorkflowBusy] = useState(false);
  const [copiedYaml, setCopiedYaml] = useState(false);

  // Code IDE state
  const [tree, setTree] = useState<FileNode[]>([]);
  const [expandedDirs, setExpandedDirs] = useState<Record<string, boolean>>({
    '.github': true,
    '.github/workflows': true,
    app: true,
    'app/src': true,
    'app/src/main': true,
    preview: true,
    docs: true,
    src: true,
  });
  const [tabs, setTabs] = useState<OpenTab[]>([]);
  const [activePath, setActivePath] = useState<string | null>(null);
  const [editorMode, setEditorMode] = useState<'code' | 'diff'>('code');
  const [searchQuery, setSearchQuery] = useState('');
  const [searchResults, setSearchResults] = useState<
    Array<{ path: string; line: number; text: string }>
  >([]);
  const [findTerm, setFindTerm] = useState('');
  const [replaceTerm, setReplaceTerm] = useState('');
  const [showFindReplace, setShowFindReplace] = useState(false);

  const [versions, setVersions] = useState<FileVersion[]>([]);
  const [showVersions, setShowVersions] = useState(false);

  // Modals & notifications
  const [showNewProject, setShowNewProject] = useState(false);
  const [newProjectName, setNewProjectName] = useState('');

  const [showNewFile, setShowNewFile] = useState(false);
  const [newFilePath, setNewFilePath] = useState('');

  const [pendingDeletePath, setPendingDeletePath] = useState<string | null>(null);
  const [statusMessage, setStatusMessage] = useState<string | null>(null);

  // Real Local LLM Coding Agent state
  const [agentPrompt, setAgentPrompt] = useState('');
  const [promptMode, setPromptMode] = useState<'edit' | 'new'>('edit');
  const [agentBusy, setAgentBusy] = useState(false);
  const [liveActivityStep, setLiveActivityStep] = useState<string | null>(null);
  const [streamingText, setStreamingText] = useState('');
  const [streamTokens, setStreamTokens] = useState(0);
  const [streamTps, setStreamTps] = useState(0);
  const [agentError, setAgentError] = useState<string | null>(null);
  const [textOnlyReply, setTextOnlyReply] = useState<string | null>(null);
  const abortRef = useRef<AbortController | null>(null);
  const [expandedThoughts, setExpandedThoughts] = useState<Record<string, boolean>>({});
  const [expandedSteps, setExpandedSteps] = useState<Record<string, boolean>>({});

  const activeTab = tabs.find((t) => t.path === activePath) ?? null;
  const activeProject = projects.find((p) => p.id === selectedProjectId) ?? null;

  // All saved build/edit turns for the selected project in chronological order
  const projectRuns = agentRuns
    .filter((r) => (r.projectId || 'devx-ai-android') === selectedProjectId)
    .slice()
    .reverse();

  const loadTree = useCallback(async (pid: string) => {
    const nodes = await apiFetch<FileNode[]>(`/api/projects/${encodeURIComponent(pid)}/tree`);
    setTree(nodes);
  }, []);

  const loadPreview = useCallback(async (pid: string) => {
    setPreviewLoading(true);
    try {
      const data = await apiFetch<PreviewResponse>(
        `/api/projects/${encodeURIComponent(pid)}/preview`,
      );
      setPreviewData(data);
      setPreviewNonce((n) => n + 1);
    } catch {
      setPreviewData({ found: false, path: null, html: '', previewUrl: null });
    } finally {
      setPreviewLoading(false);
    }
  }, []);

  const collectTreeFilePaths = useCallback((nodes: FileNode[]): string[] => {
    const out: string[] = [];
    for (const n of nodes) {
      if (n.type === 'file') out.push(n.path);
      else if (n.children) out.push(...collectTreeFilePaths(n.children));
    }
    return out;
  }, []);

  const loadWorkflow = useCallback(async (pid: string) => {
    try {
      const data = await apiFetch<WorkflowResponse>(
        `/api/projects/${encodeURIComponent(pid)}/workflow/android-apk`,
      );
      setWorkflowData(data);
    } catch {
      setWorkflowData(null);
    }
  }, []);

  useEffect(() => {
    if (!selectedProjectId) return;
    setTabs([]);
    setActivePath(null);
    setVersions([]);
    loadTree(selectedProjectId).catch(() => undefined);
    loadPreview(selectedProjectId).catch(() => undefined);
    loadWorkflow(selectedProjectId).catch(() => undefined);
  }, [selectedProjectId, loadTree, loadPreview, loadWorkflow]);

  // Switch default preview viewport to Desktop for web projects, Mobile for Android/Mobile projects
  useEffect(() => {
    if (!activeProject) return;
    const isWebOnly =
      activeProject.target.toLowerCase().includes('web') &&
      !activeProject.target.toLowerCase().includes('android');
    setPreviewViewport(isWebOnly ? 'desktop' : 'mobile');
  }, [activeProject?.id, activeProject?.target]);

  // Default to latest turn's Thought expanded when project history changes
  useEffect(() => {
    const latest = projectRuns[projectRuns.length - 1];
    if (latest) {
      setExpandedThoughts((prev) =>
        latest.id in prev ? prev : { ...prev, [latest.id]: true },
      );
    }
  }, [projectRuns.length, selectedProjectId]);

  const openFile = async (relPath: string, overrideProjectId?: string) => {
    const targetPid = overrideProjectId || selectedProjectId;
    if (overrideProjectId && overrideProjectId !== selectedProjectId) {
      onSelectProject(overrideProjectId);
    }
    const existing =
      targetPid === selectedProjectId ? tabs.find((t) => t.path === relPath) : undefined;
    if (existing) {
      setActivePath(relPath);
      setStudioTab('code');
      setEditorMode('code');
      return;
    }
    const data = await apiFetch<{ path: string; content: string }>(
      `/api/projects/${encodeURIComponent(targetPid)}/file?path=${encodeURIComponent(relPath)}`,
    );
    setTabs((prev) => {
      const next = targetPid === selectedProjectId ? prev : [];
      if (next.some((t) => t.path === data.path)) return next;
      return [...next, { path: data.path, content: data.content, savedContent: data.content }];
    });
    setActivePath(data.path);
    setStudioTab('code');
    setEditorMode('code');
  };

  const updateActiveContent = (nextContent: string) => {
    if (!activePath) return;
    setTabs((prev) =>
      prev.map((t) => (t.path === activePath ? { ...t, content: nextContent } : t)),
    );
  };

  const saveActiveFile = async () => {
    if (!activeTab) return;
    await apiFetch(`/api/projects/${encodeURIComponent(selectedProjectId)}/file`, {
      method: 'PUT',
      body: JSON.stringify({
        path: activeTab.path,
        content: activeTab.content,
        summary: 'Manual edit in DEVX Studio',
      }),
    });
    setTabs((prev) =>
      prev.map((t) => (t.path === activeTab.path ? { ...t, savedContent: t.content } : t)),
    );
    setStatusMessage(`Saved ${activeTab.path} with automatic rollback snapshot.`);
    if (
      activeTab.path.endsWith('.html') ||
      activeTab.path.endsWith('.css') ||
      activeTab.path.endsWith('.js')
    ) {
      loadPreview(selectedProjectId).catch(() => undefined);
    }
    if (activeTab.path.endsWith('.yml') || activeTab.path.endsWith('.yaml')) {
      loadWorkflow(selectedProjectId).catch(() => undefined);
    }
    if (showVersions) {
      loadVersions(activeTab.path).catch(() => undefined);
    }
  };

  const loadVersions = async (filePath?: string) => {
    const query = filePath ? `?path=${encodeURIComponent(filePath)}` : '';
    const list = await apiFetch<FileVersion[]>(
      `/api/projects/${encodeURIComponent(selectedProjectId)}/versions${query}`,
    );
    setVersions(list);
  };

  const handleRollback = async (versionId: number) => {
    const res = await apiFetch<{ filePath: string; content: string }>(
      `/api/projects/${encodeURIComponent(selectedProjectId)}/rollback`,
      {
        method: 'POST',
        body: JSON.stringify({ versionId }),
      },
    );
    setTabs((prev) =>
      prev.map((t) =>
        t.path === res.filePath ? { ...t, content: res.content, savedContent: res.content } : t,
      ),
    );
    setStatusMessage(`Rolled back ${res.filePath} to snapshot #${versionId}.`);
    loadVersions(res.filePath).catch(() => undefined);
    if (res.filePath.endsWith('.html')) {
      loadPreview(selectedProjectId).catch(() => undefined);
    }
  };

  const handleCreateFile = async (e: React.FormEvent) => {
    e.preventDefault();
    const cleaned = newFilePath.trim();
    if (!cleaned) return;
    await apiFetch(`/api/projects/${encodeURIComponent(selectedProjectId)}/file`, {
      method: 'PUT',
      body: JSON.stringify({ path: cleaned, content: '', summary: 'Created new file' }),
    });
    setNewFilePath('');
    setShowNewFile(false);
    await loadTree(selectedProjectId);
    await openFile(cleaned);
    setStatusMessage(`Created ${cleaned}.`);
  };

  const handleConfirmDeleteFile = async () => {
    if (!pendingDeletePath) return;
    await apiFetch(
      `/api/projects/${encodeURIComponent(selectedProjectId)}/file?path=${encodeURIComponent(pendingDeletePath)}&confirmed=true`,
      { method: 'DELETE' },
    );
    setTabs((prev) => prev.filter((t) => t.path !== pendingDeletePath));
    if (activePath === pendingDeletePath) setActivePath(null);
    setStatusMessage(`Deleted ${pendingDeletePath} (recovery backup stored in SQLite).`);
    setPendingDeletePath(null);
    await loadTree(selectedProjectId);
    loadPreview(selectedProjectId).catch(() => undefined);
    loadWorkflow(selectedProjectId).catch(() => undefined);
  };

  const handleCreateProject = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!newProjectName.trim()) return;
    const res = await apiFetch<{ projectId: string }>('/api/projects', {
      method: 'POST',
      body: JSON.stringify({ name: newProjectName.trim(), empty: true }),
    });
    setShowNewProject(false);
    setNewProjectName('');
    await onRefreshProjects();
    onSelectProject(res.projectId);
    setPromptMode('edit');
    setStatusMessage(`Created empty project "${res.projectId}". Ask your loaded AI to build it.`);
  };

  const handleSearchWorkspace = async (e: React.FormEvent) => {
    e.preventDefault();
    if (searchQuery.trim().length < 2) {
      setSearchResults([]);
      return;
    }
    const list = await apiFetch<Array<{ path: string; line: number; text: string }>>(
      `/api/projects/${encodeURIComponent(selectedProjectId)}/search?q=${encodeURIComponent(searchQuery.trim())}`,
    );
    setSearchResults(list);
  };

  const handleReplaceAll = () => {
    if (!activeTab || !findTerm) return;
    const updated = activeTab.content.split(findTerm).join(replaceTerm);
    updateActiveContent(updated);
    setStatusMessage(`Replaced occurrences of "${findTerm}". Save file to persist.`);
  };

  const handleStopAgent = () => {
    abortRef.current?.abort();
    abortRef.current = null;
  };

  const runRealAiBuild = async (rawPrompt: string) => {
    const cleanPrompt = rawPrompt.trim();
    if (!cleanPrompt || agentBusy) return;

    if (!modelState.loaded) {
      setAgentError(
        'No local AI model is loaded. Open AI Models to download/import a GGUF model or connect your local Ollama/llama-server.',
      );
      return;
    }

    setAgentBusy(true);
    setAgentError(null);
    setTextOnlyReply(null);
    setStreamingText('');
    setStreamTokens(0);
    setStreamTps(0);
    setAgentPrompt('');

    const controller = new AbortController();
    abortRef.current = controller;
    const startMs = performance.now();

    try {
      let targetProjectId = selectedProjectId;
      const isNewProject = promptMode === 'new' || !targetProjectId;

      if (isNewProject) {
        const slug = cleanPrompt
          .toLowerCase()
          .replace(/^(create|build|make|generate|design|write)\s+(?:(an|a|the|me)\s+)?/, '')
          .replace(/\b(android|app|application|mobile|please|bro)\b/g, ' ')
          .replace(/[^a-z0-9]+/g, '-')
          .replace(/^-+|-+$/g, '')
          .slice(0, 28) || `project-${Date.now() % 10000}`;

        setLiveActivityStep(`Creating empty workspace "${slug}"...`);
        const created = await apiFetch<{ projectId: string }>('/api/projects', {
          method: 'POST',
          body: JSON.stringify({ name: slug, empty: true }),
        });
        targetProjectId = created.projectId;
        await onRefreshProjects();
        onSelectProject(targetProjectId);
      }

      let existingFiles: string[] = [];
      let contextExcerpt = '';
      if (!isNewProject && targetProjectId) {
        setLiveActivityStep(`Inspecting files in "${targetProjectId}"...`);
        const nodes = await apiFetch<FileNode[]>(
          `/api/projects/${encodeURIComponent(targetProjectId)}/tree`,
        ).catch(() => [] as FileNode[]);
        existingFiles = collectTreeFilePaths(nodes);
        const previewFile = existingFiles.find(
          (p) => p === 'index.html' || p === 'preview/index.html',
        );
        if (previewFile) {
          const data = await apiFetch<{ content: string }>(
            `/api/projects/${encodeURIComponent(targetProjectId)}/file?path=${encodeURIComponent(previewFile)}`,
          ).catch(() => ({ content: '' }));
          if (data.content) {
            contextExcerpt = `\nExisting ${previewFile}:\n${data.content.slice(0, 1800)}`;
          }
        }
      }

      setLiveActivityStep(`Streaming real code from ${modelState.modelName}...`);
      const systemPrompt = [
        'You are DEVX AI, an autonomous local software coding agent.',
        'Generate real, complete, working code for the user request.',
        'Wrap EVERY file you create or edit in exact markers:',
        '<<<FILE:index.html>>>',
        '...complete code...',
        '<<<END_FILE>>>',
        'For web or mobile UI apps, output a complete, interactive, clean light-theme single-file index.html (inline CSS + JS). Never output placeholders.',
      ].join('\n');

      const userMsg = contextExcerpt
        ? `Active project: ${targetProjectId}\nExisting files: ${existingFiles.slice(0, 20).join(', ')}${contextExcerpt}\n\nUser request: ${cleanPrompt}\n\nOutput updated files using <<<FILE:path>>> ... <<<END_FILE>>>.`
        : `User request: ${cleanPrompt}\n\nOutput complete runnable files using <<<FILE:path>>> ... <<<END_FILE>>>.`;

      let tokCount = 0;
      const aiText = await localLlmEngine.streamChat(
        [
          { role: 'system', content: systemPrompt },
          { role: 'user', content: userMsg },
        ],
        (_delta, full) => {
          tokCount += 1;
          const sec = Math.max(0.05, (performance.now() - startMs) / 1000);
          setStreamingText(full);
          setStreamTokens(tokCount);
          setStreamTps(tokCount / sec);
        },
        controller.signal,
      );

      const elapsedSec = Math.max(1, Math.round((performance.now() - startMs) / 1000));
      const finalTps = tokCount / Math.max(0.1, (performance.now() - startMs) / 1000);
      const extracted = extractAiGeneratedFiles(aiText);

      if (extracted.length === 0) {
        setTextOnlyReply(aiText || 'Model returned an empty response.');
        await apiFetch('/api/agent/runs/record', {
          method: 'POST',
          body: JSON.stringify({
            prompt: cleanPrompt,
            projectId: targetProjectId,
            intent: isNewProject ? 'scaffold_project' : 'general_dev',
            status: 'completed',
            thoughtSummary: aiText.slice(0, 2500),
            changedFiles: [],
            executions: [
              {
                title: `Streamed ${modelState.modelName}`,
                detail: `${tokCount} tokens (${finalTps.toFixed(1)} tok/s) — plain text reply (no files detected)`,
                status: 'done',
              },
            ],
            finalReport: `${modelState.modelName} replied in plain text without generating code files.`,
          }),
        });
        await onRefreshAgentRuns();
        setStatusMessage('AI replied with text only (no HTML/code files written).');
        return;
      }

      const existingSet = new Set(existingFiles);
      const changedFiles: Array<{ path: string; action: 'created' | 'edited'; linesAdded: number }> = [];

      for (const item of extracted) {
        const existed = existingSet.has(item.path);
        setLiveActivityStep(`${existed ? 'Editing' : 'Creating'} ${item.path}...`);
        await apiFetch(`/api/projects/${encodeURIComponent(targetProjectId)}/file`, {
          method: 'PUT',
          body: JSON.stringify({
            path: item.path,
            content: item.content,
            summary: `AI (${modelState.modelName}): ${cleanPrompt.slice(0, 60)}`,
          }),
        });
        changedFiles.push({
          path: item.path,
          action: existed ? 'edited' : 'created',
          linesAdded: item.content.split('\n').length,
        });
      }

      const hasHtml = changedFiles.some((f) => f.path.toLowerCase().endsWith('.html'));
      const thoughtSummary = `Model: ${modelState.modelName}\nGenerated ${tokCount} tokens in ${elapsedSec}s (${finalTps.toFixed(1)} tok/s).\nFiles written: ${changedFiles.map((f) => `${f.path} (+${f.linesAdded})`).join(', ')}`;

      const savedRun = await apiFetch<AgentRun>('/api/agent/runs/record', {
        method: 'POST',
        body: JSON.stringify({
          prompt: cleanPrompt,
          projectId: targetProjectId,
          intent: isNewProject ? 'scaffold_project' : 'general_dev',
          status: 'completed',
          thoughtSummary,
          changedFiles,
          executions: [
            {
              title: `Streamed ${modelState.modelName}`,
              detail: `${tokCount} tokens in ${elapsedSec}s (${finalTps.toFixed(1)} tok/s)`,
              status: 'done',
            },
            {
              title: `Wrote ${changedFiles.length} file(s)`,
              detail: changedFiles.map((f) => f.path).join(', '),
              status: 'done',
            },
          ],
          finalReport: hasHtml
            ? `${modelState.modelName} wrote ${changedFiles.length} file(s) in ${targetProjectId}. Live Preview refreshed.`
            : `${modelState.modelName} wrote ${changedFiles.length} file(s) in ${targetProjectId}.`,
        }),
      });

      setExpandedThoughts((prev) => ({ ...prev, [savedRun.id]: true }));
      await onRefreshAgentRuns();
      await onRefreshProjects();
      await loadTree(targetProjectId);
      await loadPreview(targetProjectId);
      await loadWorkflow(targetProjectId);
      if (hasHtml) {
        setStudioTab('preview');
      } else {
        setStudioTab('code');
      }
      setStatusMessage(
        `${modelState.modelName} wrote ${changedFiles.length} file(s) in "${targetProjectId}".`,
      );
    } catch (err) {
      const msg = err instanceof Error ? err.message : 'Local AI inference failed';
      setAgentError(msg);
      setStatusMessage(`AI Error: ${msg}`);
    } finally {
      abortRef.current = null;
      setLiveActivityStep(null);
      setStreamingText('');
      setAgentBusy(false);
    }
  };

  const handleRunAgent = async (e: React.FormEvent) => {
    e.preventDefault();
    await runRealAiBuild(agentPrompt);
  };

  const handleAgentDecision = async (runId: string, approve: boolean) => {
    if (agentBusy) return;
    setAgentBusy(true);
    setLiveActivityStep(
      approve
        ? 'Creating & editing workspace files, committing Git history, and refreshing Live Preview...'
        : 'Recording decision...',
    );
    try {
      const updated = await apiFetch<AgentRun>(
        `/api/agent/runs/${encodeURIComponent(runId)}/${approve ? 'approve' : 'deny'}`,
        { method: 'POST' },
      );
      setExpandedThoughts((prev) => ({ ...prev, [updated.id]: true }));
      await onRefreshAgentRuns();
      await onRefreshProjects();
      if (approve && updated.projectId) {
        onSelectProject(updated.projectId);
        await loadTree(updated.projectId);
        await loadPreview(updated.projectId);
        await loadWorkflow(updated.projectId);
        // Automatically reveal the live Preview tab for created/edited apps!
        setStudioTab('preview');
        const fileCount = updated.changedFiles?.length ?? 0;
        setStatusMessage(
          `Updated "${updated.projectId}" (${fileCount} file${fileCount === 1 ? '' : 's'} created/edited) — live Preview refreshed.`,
        );
      }
    } finally {
      setLiveActivityStep(null);
      setAgentBusy(false);
    }
  };

  const handleInjectWorkflow = async () => {
    if (!selectedProjectId || workflowBusy) return;
    setWorkflowBusy(true);
    try {
      const res = await apiFetch<WorkflowResponse & { ok: boolean }>(
        `/api/projects/${encodeURIComponent(selectedProjectId)}/workflow/android-apk`,
        {
          method: 'POST',
          body: JSON.stringify({
            appName: activeProject?.name || selectedProjectId,
            includeNdkCmake: selectedProjectId === 'devx-ai-android',
          }),
        },
      );
      setWorkflowData(res);
      await loadTree(selectedProjectId);
      setStatusMessage(
        `Added verified ${res.path} (Node 24 actions, 0 errors, 0 warnings) + gradle-wrapper.properties.`,
      );
    } catch (err) {
      setStatusMessage(err instanceof Error ? err.message : 'Failed to write workflow');
    } finally {
      setWorkflowBusy(false);
    }
  };

  const handleCopyYaml = async () => {
    if (!workflowData?.content) return;
    await navigator.clipboard.writeText(workflowData.content);
    setCopiedYaml(true);
    setTimeout(() => setCopiedYaml(false), 1800);
  };

  const renderTreeNodes = (nodes: FileNode[], depth = 0) =>
    nodes.map((node) => {
      if (node.type === 'directory') {
        const expanded = Boolean(expandedDirs[node.path]);
        return (
          <div key={node.path}>
            <button
              type="button"
              onClick={() =>
                setExpandedDirs((prev) => ({ ...prev, [node.path]: !prev[node.path] }))
              }
              style={{ paddingLeft: `${depth * 12 + 8}px` }}
              className="flex w-full items-center gap-1.5 rounded-md px-2 py-1.5 text-left text-xs text-[#C4C7C5] hover:bg-[#282A2C] hover:text-white"
            >
              {expanded ? (
                <ChevronDown className="h-3.5 w-3.5 shrink-0 text-[#757B82]" />
              ) : (
                <ChevronRight className="h-3.5 w-3.5 shrink-0 text-[#757B82]" />
              )}
              <Folder className="h-3.5 w-3.5 shrink-0 text-[#8AB4F8]/80" />
              <span className="truncate">{node.name}</span>
            </button>
            {expanded && node.children && renderTreeNodes(node.children, depth + 1)}
          </div>
        );
      }

      const isSelected = activePath === node.path;
      return (
        <div
          key={node.path}
          style={{ paddingLeft: `${depth * 12 + 22}px` }}
          className={`group flex items-center justify-between gap-1 rounded-md pr-1.5 text-xs ${
            isSelected
              ? 'bg-[#282A2C] text-[#8AB4F8]'
              : 'text-[#9AA0A6] hover:bg-[#202124] hover:text-[#E3E3E3]'
          }`}
        >
          <button
            type="button"
            onClick={() => openFile(node.path)}
            className="flex min-w-0 flex-1 items-center gap-1.5 py-1.5 text-left"
          >
            <FileCode2 className="h-3.5 w-3.5 shrink-0 text-[#757B82]" />
            <span className="truncate font-mono text-[11.5px]">{node.name}</span>
          </button>
          <button
            type="button"
            aria-label={`Delete ${node.path}`}
            onClick={() => setPendingDeletePath(node.path)}
            className="shrink-0 p-1 text-[#757B82] opacity-0 transition-opacity hover:text-red-400 group-hover:opacity-100"
          >
            <Trash2 className="h-3 w-3" />
          </button>
        </div>
      );
    });

  // Live preview serves from real local HTTP server (/preview-live/...) and falls back to unsaved Code edits
  const liveEditedPreviewTab = tabs.find(
    (t) =>
      t.path === previewData.path ||
      t.path === 'preview/index.html' ||
      t.path === 'index.html',
  );
  const hasUnsavedPreviewEdits = Boolean(
    liveEditedPreviewTab && liveEditedPreviewTab.content !== liveEditedPreviewTab.savedContent,
  );
  const effectivePreviewHtml = liveEditedPreviewTab
    ? liveEditedPreviewTab.content
    : previewData.html;
  const effectivePreviewPath = liveEditedPreviewTab?.path ?? previewData.path;
  const liveServerSrc =
    previewData.previewUrl && !hasUnsavedPreviewEdits
      ? `${previewData.previewUrl}?v=${previewNonce}`
      : null;

  const unifiedDiff =
    activeTab && activeTab.content !== activeTab.savedContent
      ? createPatch(activeTab.path, activeTab.savedContent, activeTab.content, 'Saved', 'Modified')
      : '';

  const workflowIsHealthy = Boolean(workflowData?.exists && workflowData.validation.valid);

  return (
    <div className="flex h-[calc(100vh-52px)] flex-col overflow-hidden bg-[#131314]">
      {statusMessage && (
        <div className="flex items-center justify-between border-b border-[#2E3033] bg-[#1E1F20] px-4 py-2 text-xs text-[#8AB4F8]">
          <span>{statusMessage}</span>
          <button
            type="button"
            aria-label="Close notification"
            onClick={() => setStatusMessage(null)}
            className="text-[#9AA0A6] hover:text-white"
          >
            <X className="h-3.5 w-3.5" />
          </button>
        </div>
      )}

      {/* Google AI Studio Build Split Layout: Left Prompt & Agent | Right Preview / Code / APK Workflow */}
      <div className="flex min-h-0 flex-1 flex-col overflow-y-auto lg:flex-row lg:overflow-hidden">
        {/* LEFT PANE: Studio Prompt & Autonomous Agent Stream */}
        <aside className="flex shrink-0 flex-col border-b border-[#2E3033] bg-[#18191B] lg:w-[370px] lg:border-r lg:border-b-0 xl:w-[400px]">
          {/* Project Selector Header */}
          <div className="flex items-center gap-2 border-b border-[#2E3033] px-3.5 py-2.5">
            <label htmlFor="workspace-project-select" className="sr-only">
              Active Studio project
            </label>
            <select
              id="workspace-project-select"
              value={selectedProjectId}
              onChange={(e) => onSelectProject(e.target.value)}
              className="min-h-[36px] min-w-0 flex-1 rounded-lg border border-[#3C4043] bg-[#1E1F20] px-2.5 py-1.5 text-xs font-medium text-[#E3E3E3] focus:border-[#8AB4F8] focus:outline-none"
            >
              {projects.map((p) => (
                <option key={p.id} value={p.id}>
                  {p.name} ({p.target})
                </option>
              ))}
            </select>
            <button
              type="button"
              onClick={() => setShowNewProject(true)}
              className="inline-flex min-h-[36px] shrink-0 items-center gap-1 rounded-lg border border-[#3C4043] bg-[#1E1F20] px-2.5 py-1.5 text-xs font-medium text-[#E3E3E3] transition-colors hover:bg-[#282A2C] whitespace-nowrap"
            >
              <FolderPlus className="h-3.5 w-3.5 text-[#8AB4F8]" />
              <span>New</span>
            </button>
          </div>

          {/* Agent Conversation & Persistent Multi-Turn Execution History */}
          <div className="max-h-[360px] flex-1 space-y-3 overflow-y-auto p-3.5 lg:max-h-none">
            <div className="flex items-center justify-between text-xs">
              <div className="flex items-center gap-1.5 font-medium text-[#E3E3E3]">
                <Bot className="h-4 w-4 text-[#8AB4F8]" />
                <span>Project Build History</span>
              </div>
              <span className="font-mono text-[11px] text-[#9AA0A6]">
                {projectRuns.length} saved {projectRuns.length === 1 ? 'turn' : 'turns'}
              </span>
            </div>

            {!modelState.loaded && (
              <div className="rounded-xl border border-[#3C4043] bg-[#1E1F20] p-3.5 text-xs space-y-2.5">
                <div className="flex items-center gap-2 font-semibold text-[#E3E3E3]">
                  <Cpu className="h-4 w-4 text-[#8AB4F8]" />
                  <span>No Local AI Model Loaded</span>
                </div>
                <p className="leading-relaxed text-[#9AA0A6]">
                  Build Studio runs directly on your loaded local AI model with zero hardcoded example apps or fake previews. Load a GGUF model or connect Ollama/llama-server in AI Models.
                </p>
                <button
                  type="button"
                  onClick={() => onNavigate('models')}
                  className="inline-flex min-h-[34px] items-center gap-1.5 rounded-lg bg-[#1A73E8] px-3 py-1.5 font-medium text-white hover:bg-[#1B66C9]"
                >
                  <Cpu className="h-3.5 w-3.5" />
                  <span>Open AI Models</span>
                </button>
              </div>
            )}

            {agentError && (
              <div className="rounded-xl border border-red-500/40 bg-red-500/10 p-3 text-xs text-red-200 space-y-1">
                <div className="font-semibold text-red-300">AI Build Error</div>
                <p className="leading-relaxed">{agentError}</p>
              </div>
            )}

            {projectRuns.length === 0 ? (
              <div className="space-y-2 pt-1">
                <p className="text-xs leading-relaxed text-[#9AA0A6]">
                  {modelState.loaded ? (
                    <>
                      Connected to <strong className="text-[#E3E3E3]">{modelState.modelName}</strong>.
                      Describe any app or edit for <strong className="text-[#E3E3E3]">{selectedProjectId || 'a new project'}</strong> — real generated files, history, and Live Preview are saved automatically.
                    </>
                  ) : (
                    <>
                      No build turns saved for <strong className="text-[#E3E3E3]">{selectedProjectId || 'this workspace'}</strong> yet.
                    </>
                  )}
                </p>
              </div>
            ) : (
              <div className="space-y-4">
                {projectRuns.map((run, turnIdx) => {
                  const isThoughtOpen = Boolean(expandedThoughts[run.id]);
                  const isStepsOpen = Boolean(expandedSteps[run.id]);
                  return (
                    <div
                      key={run.id}
                      className="space-y-2.5 border-b border-[#2E3033] pb-4 last:border-b-0 last:pb-0"
                    >
                      {/* User Prompt Bubble */}
                      <div className="rounded-2xl border border-[#2E3033] bg-[#1E1F20] p-3">
                        <div className="flex items-center justify-between font-mono text-[11px] text-[#9AA0A6]">
                          <span>
                            Turn #{turnIdx + 1} · {run.intent === 'scaffold_project' ? 'new app' : 'project edit'}
                          </span>
                          <span
                            className={
                              run.status === 'awaiting_approval'
                                ? 'text-amber-400'
                                : run.status === 'completed'
                                  ? 'text-emerald-400'
                                  : 'text-[#8AB4F8]'
                            }
                          >
                            {run.status.replace('_', ' ')}
                          </span>
                        </div>
                        <p className="mt-1.5 text-xs font-medium leading-relaxed text-[#E3E3E3]">
                          {run.prompt}
                        </p>
                      </div>

                      {/* Permission Gate */}
                      {run.status === 'awaiting_approval' && (
                        <div className="rounded-xl border border-amber-500/40 bg-amber-500/10 p-3 text-xs">
                          <div className="flex items-center gap-2 font-semibold text-amber-200">
                            <ShieldAlert className="h-4 w-4 shrink-0 text-amber-400" />
                            <span>Approve Workspace Action</span>
                          </div>
                          <p className="mt-1.5 leading-relaxed text-amber-100/90">
                            {run.steps.find((s) => s.requiresPermission)?.permissionReason ??
                              'Approve to write project files, update live Preview, and commit local Git snapshot.'}
                          </p>
                          <div className="mt-3 flex items-center gap-2">
                            <button
                              type="button"
                              disabled={agentBusy}
                              onClick={() => handleAgentDecision(run.id, true)}
                              className="inline-flex min-h-[36px] items-center gap-1.5 rounded-lg bg-[#1A73E8] px-3.5 py-1.5 font-medium text-white hover:bg-[#1B66C9]"
                            >
                              <Check className="h-3.5 w-3.5" />
                              <span>Approve & Apply</span>
                            </button>
                            <button
                              type="button"
                              disabled={agentBusy}
                              onClick={() => handleAgentDecision(run.id, false)}
                              className="inline-flex min-h-[36px] items-center gap-1 rounded-lg border border-[#3C4043] bg-[#1E1F20] px-3 py-1.5 font-medium text-[#E3E3E3] hover:bg-[#282A2C]"
                            >
                              <X className="h-3.5 w-3.5" />
                              <span>Deny</span>
                            </button>
                          </div>
                        </div>
                      )}

                      {/* Expandable Thought Accordion */}
                      {run.thoughtSummary && (
                        <div className="rounded-xl border border-[#2E3033] bg-[#131314]">
                          <button
                            type="button"
                            aria-expanded={isThoughtOpen}
                            onClick={() =>
                              setExpandedThoughts((prev) => ({
                                ...prev,
                                [run.id]: !prev[run.id],
                              }))
                            }
                            className="flex w-full items-center justify-between gap-2 px-3 py-2 text-left text-xs font-medium text-[#C4C7C5] hover:text-white"
                          >
                            <span className="flex items-center gap-1.5">
                              <Brain className="h-3.5 w-3.5 text-[#8AB4F8]" />
                              <span>Thought</span>
                            </span>
                            {isThoughtOpen ? (
                              <ChevronDown className="h-3.5 w-3.5 text-[#757B82]" />
                            ) : (
                              <ChevronRight className="h-3.5 w-3.5 text-[#757B82]" />
                            )}
                          </button>
                          {isThoughtOpen && (
                            <p className="border-t border-[#2E3033] px-3 py-2.5 text-[11.5px] leading-relaxed text-[#9AA0A6]">
                              {run.thoughtSummary}
                            </p>
                          )}
                        </div>
                      )}

                      {/* Created / Edited Files List (clickable to jump to Code tab) */}
                      {run.changedFiles && run.changedFiles.length > 0 && (
                        <div className="rounded-xl border border-[#2E3033] bg-[#131314] p-2.5">
                          <div className="mb-2 flex items-center justify-between px-1 text-[11px] font-semibold text-[#E3E3E3]">
                            <span className="flex items-center gap-1.5">
                              <FileCode2 className="h-3.5 w-3.5 text-[#8AB4F8]" />
                              <span>Files Created & Edited ({run.changedFiles.length})</span>
                            </span>
                            <span className="font-mono text-[10px] text-[#757B82]">Click to view</span>
                          </div>
                          <ul className="space-y-1">
                            {run.changedFiles.map((file) => (
                              <li key={`${run.id}-${file.path}`}>
                                <button
                                  type="button"
                                  onClick={() => openFile(file.path, run.projectId ?? undefined)}
                                  className="flex w-full items-center justify-between gap-2 rounded-lg border border-transparent bg-[#1E1F20] px-2.5 py-1.5 text-left text-[11.5px] transition-colors hover:border-[#3C4043] hover:bg-[#282A2C]"
                                >
                                  <span className="flex min-w-0 items-center gap-1.5">
                                    <span
                                      className={`shrink-0 rounded px-1.5 py-0.5 font-mono text-[10px] font-medium ${
                                        file.action === 'created'
                                          ? 'bg-emerald-500/15 text-emerald-300'
                                          : 'bg-blue-500/15 text-[#8AB4F8]'
                                      }`}
                                    >
                                      {file.action === 'created' ? 'Created' : 'Edited'}
                                    </span>
                                    <span className="truncate font-mono text-[#E3E3E3]">{file.path}</span>
                                  </span>
                                  <span className="shrink-0 font-mono text-[10.5px] text-emerald-400">
                                    +{file.linesAdded}
                                  </span>
                                </button>
                              </li>
                            ))}
                          </ul>
                        </div>
                      )}

                      {/* Executed Actions Feed */}
                      {run.executions && run.executions.length > 0 && (
                        <div className="rounded-xl border border-[#2E3033] bg-[#131314] p-2.5">
                          <div className="mb-2 flex items-center gap-1.5 px-1 text-[11px] font-semibold text-[#E3E3E3]">
                            <Terminal className="h-3.5 w-3.5 text-[#8AB4F8]" />
                            <span>Executions</span>
                          </div>
                          <ul className="space-y-1.5">
                            {run.executions.map((exec, idx) => (
                              <li
                                key={`${run.id}-${exec.title}-${idx}`}
                                className="rounded-lg bg-[#1E1F20] px-2.5 py-2 text-[11.5px]"
                              >
                                <div className="flex items-center justify-between gap-2">
                                  <span className="font-medium text-[#E3E3E3]">{exec.title}</span>
                                  {exec.status === 'error' ? (
                                    <AlertTriangle className="h-3.5 w-3.5 shrink-0 text-red-400" />
                                  ) : (
                                    <CheckCircle2 className="h-3.5 w-3.5 shrink-0 text-emerald-400" />
                                  )}
                                </div>
                                <p className="mt-0.5 break-all font-mono text-[10.5px] text-[#9AA0A6]">
                                  {exec.detail}
                                </p>
                              </li>
                            ))}
                          </ul>
                        </div>
                      )}

                      {/* Collapsible 10-Step Plan Timeline */}
                      <div className="rounded-xl border border-[#2E3033] bg-[#131314]">
                        <button
                          type="button"
                          aria-expanded={isStepsOpen}
                          onClick={() =>
                            setExpandedSteps((prev) => ({
                              ...prev,
                              [run.id]: !prev[run.id],
                            }))
                          }
                          className="flex w-full items-center justify-between gap-2 px-3 py-2 text-left text-xs font-medium text-[#9AA0A6] hover:text-white"
                        >
                          <span>
                            10-Step Agent Pipeline (
                            {run.steps.filter((s) => s.status === 'completed').length}/
                            {run.steps.length})
                          </span>
                          {isStepsOpen ? (
                            <ChevronDown className="h-3.5 w-3.5" />
                          ) : (
                            <ChevronRight className="h-3.5 w-3.5" />
                          )}
                        </button>
                        {isStepsOpen && (
                          <ol className="space-y-1.5 border-t border-[#2E3033] p-2">
                            {run.steps.map((step) => (
                              <li
                                key={step.index}
                                className="rounded-lg border border-[#2E3033] bg-[#18191B] p-2 text-xs"
                              >
                                <div className="flex items-center justify-between gap-2">
                                  <span className="font-medium text-[#E3E3E3]">
                                    {step.index}. {step.phase} · {step.role}
                                  </span>
                                  <span
                                    className={`font-mono text-[11px] ${
                                      step.status === 'completed'
                                        ? 'text-emerald-400'
                                        : step.status === 'awaiting_approval'
                                          ? 'text-amber-400'
                                          : step.status === 'failed'
                                            ? 'text-red-400'
                                            : 'text-[#757B82]'
                                    }`}
                                  >
                                    {step.status.replace('_', ' ')}
                                  </span>
                                </div>
                                <p className="mt-0.5 text-[#9AA0A6]">{step.title}</p>
                                {step.output && (
                                  <p className="mt-1.5 rounded-lg bg-[#1E1F20] p-2 font-mono text-[11px] text-[#C4C7C5]">
                                    {step.output}
                                  </p>
                                )}
                              </li>
                            ))}
                          </ol>
                        )}
                      </div>

                      {run.finalReport && (
                        <div className="rounded-xl border border-[#2E3033] bg-[#1E1F20] p-3 text-xs text-[#E3E3E3]">
                          <p className="mb-1 font-semibold text-[#8AB4F8]">Build Summary</p>
                          <p className="whitespace-pre-wrap leading-relaxed">{run.finalReport}</p>
                        </div>
                      )}
                    </div>
                  );
                })}
              </div>
            )}

            {textOnlyReply && !agentBusy && (
              <div className="rounded-xl border border-amber-500/40 bg-amber-500/10 p-3 text-xs space-y-2">
                <p className="font-semibold text-amber-200">
                  AI replied with text only (no HTML file written)
                </p>
                <p className="whitespace-pre-wrap leading-relaxed text-[#E3E3E3]">
                  {textOnlyReply.slice(0, 1200)}
                </p>
                <button
                  type="button"
                  onClick={() =>
                    runRealAiBuild(
                      'Output ONLY a complete single-file index.html wrapped in <<<FILE:index.html>>> and <<<END_FILE>>> for the previous request.',
                    )
                  }
                  className="inline-flex min-h-[32px] items-center gap-1.5 rounded-lg bg-[#1A73E8] px-3 py-1 font-medium text-white hover:bg-[#1B66C9]"
                >
                  <span>Ask AI to write index.html</span>
                </button>
              </div>
            )}

            {/* Live Token Streaming Card while local LLM is generating */}
            {agentBusy && (
              <div className="rounded-xl border border-[#3C4043] bg-[#1E1F20] p-3 text-xs space-y-2">
                <div className="flex items-center justify-between gap-2 font-medium text-[#8AB4F8]">
                  <span className="flex items-center gap-2">
                    <RefreshCw className="h-3.5 w-3.5 animate-spin" />
                    <span>
                      {streamTokens > 0
                        ? `Streaming · ${streamTokens} tok · ${streamTps.toFixed(1)} tok/s`
                        : 'Processing prompt...'}
                    </span>
                  </span>
                </div>
                {liveActivityStep && (
                  <p className="text-[11px] text-[#9AA0A6]">{liveActivityStep}</p>
                )}
                {streamingText && (
                  <pre className="max-h-48 overflow-auto rounded-lg border border-[#2E3033] bg-[#131314] p-2 font-mono text-[10.5px] leading-relaxed text-[#C4C7C5] whitespace-pre-wrap">
                    {streamingText.slice(-1400)}
                  </pre>
                )}
              </div>
            )}
          </div>

          {/* Bottom Real AI Prompt Composer */}
          <form onSubmit={handleRunAgent} className="border-t border-[#2E3033] bg-[#18191B] p-3">
            <div className="mb-2 flex items-center justify-between gap-2 text-[11px]">
              <span className="truncate text-[#9AA0A6]">
                {promptMode === 'new' ? (
                  <strong className="text-[#8AB4F8]">Creating new project</strong>
                ) : (
                  <>
                    Continuing: <strong className="font-mono text-[#E3E3E3]">{selectedProjectId || 'none'}</strong>
                  </>
                )}
              </span>
              <button
                type="button"
                onClick={() => setPromptMode((m) => (m === 'edit' ? 'new' : 'edit'))}
                className="shrink-0 rounded-md border border-[#3C4043] bg-[#1E1F20] px-2 py-0.5 font-medium text-[#8AB4F8] hover:bg-[#282A2C]"
              >
                {promptMode === 'edit' ? 'Mode: Edit Current' : 'Mode: New Project'}
              </button>
            </div>
            <div className="rounded-2xl border border-[#3C4043] bg-[#1E1F20] p-2.5 transition-colors focus-within:border-[#8AB4F8]">
              <textarea
                rows={2}
                value={agentPrompt}
                onChange={(e) => setAgentPrompt(e.target.value)}
                disabled={agentBusy}
                onKeyDown={(e) => {
                  if (e.key === 'Enter' && !e.shiftKey) {
                    e.preventDefault();
                    if (agentPrompt.trim() && !agentBusy && modelState.loaded) {
                      e.currentTarget.form?.requestSubmit();
                    }
                  }
                }}
                placeholder={
                  modelState.loaded
                    ? promptMode === 'edit' && selectedProjectId
                      ? `Ask ${modelState.modelName} to edit ${selectedProjectId}...`
                      : `Describe the app you want ${modelState.modelName} to code...`
                    : 'Load a GGUF model or local server in AI Models first...'
                }
                aria-label="Autonomous app builder prompt"
                className="w-full resize-none bg-transparent text-xs leading-relaxed text-[#E3E3E3] placeholder-[#757B82] focus:outline-none disabled:opacity-60"
              />
              <div className="mt-1.5 flex items-center justify-between gap-2">
                <span className="truncate font-mono text-[10.5px] text-[#757B82]">
                  {modelState.loaded ? modelState.modelName : 'No AI model loaded'}
                </span>
                {agentBusy ? (
                  <button
                    type="button"
                    onClick={handleStopAgent}
                    aria-label="Stop AI generation"
                    className="inline-flex min-h-[34px] items-center gap-1.5 rounded-full bg-red-600 px-3.5 py-1.5 text-xs font-medium text-white transition-colors hover:bg-red-500 whitespace-nowrap shrink-0"
                  >
                    <Square className="h-3 w-3 fill-current" />
                    <span>Stop</span>
                  </button>
                ) : (
                  <button
                    type="submit"
                    disabled={!agentPrompt.trim() || !modelState.loaded}
                    aria-label="Build with Local AI"
                    className="inline-flex min-h-[34px] items-center gap-1.5 rounded-full bg-[#1A73E8] px-3.5 py-1.5 text-xs font-medium text-white transition-colors hover:bg-[#1B66C9] disabled:opacity-40 whitespace-nowrap shrink-0"
                  >
                    <ArrowUp className="h-3.5 w-3.5" />
                    <span>Build</span>
                  </button>
                )}
              </div>
            </div>
          </form>
        </aside>

        {/* RIGHT PANE: Google AI Studio Tabbed Workspace (Preview | Code | APK Workflow) */}
        <section className="flex min-h-[540px] min-w-0 flex-1 flex-col bg-[#131314] pb-16 lg:min-h-0 lg:pb-0">
          {/* Studio Top Segmented Bar */}
          <div className="flex flex-wrap items-center justify-between gap-2 border-b border-[#2E3033] bg-[#18191B] px-3.5 py-2">
            {/* Primary Tabs: Preview | Code | APK Workflow */}
            <div
              role="tablist"
              aria-label="Studio workspace views"
              className="flex items-center gap-0.5 rounded-lg border border-[#2E3033] bg-[#131314] p-0.5"
            >
              <button
                type="button"
                role="tab"
                aria-selected={studioTab === 'preview'}
                onClick={() => setStudioTab('preview')}
                className={`inline-flex min-h-[34px] items-center gap-1.5 rounded-md px-3 py-1 text-xs font-medium transition-colors whitespace-nowrap ${
                  studioTab === 'preview'
                    ? 'bg-[#282A2C] text-[#8AB4F8]'
                    : 'text-[#9AA0A6] hover:text-[#E3E3E3]'
                }`}
              >
                <Eye className="h-3.5 w-3.5" />
                <span>Preview</span>
              </button>

              <button
                type="button"
                role="tab"
                aria-selected={studioTab === 'code'}
                onClick={() => setStudioTab('code')}
                className={`inline-flex min-h-[34px] items-center gap-1.5 rounded-md px-3 py-1 text-xs font-medium transition-colors whitespace-nowrap ${
                  studioTab === 'code'
                    ? 'bg-[#282A2C] text-[#8AB4F8]'
                    : 'text-[#9AA0A6] hover:text-[#E3E3E3]'
                }`}
              >
                <Code2 className="h-3.5 w-3.5" />
                <span>Code</span>
              </button>

              <button
                type="button"
                role="tab"
                aria-selected={studioTab === 'workflow'}
                onClick={() => setStudioTab('workflow')}
                className={`inline-flex min-h-[34px] items-center gap-1.5 rounded-md px-3 py-1 text-xs font-medium transition-colors whitespace-nowrap ${
                  studioTab === 'workflow'
                    ? 'bg-[#282A2C] text-[#8AB4F8]'
                    : 'text-[#9AA0A6] hover:text-[#E3E3E3]'
                }`}
              >
                <Smartphone className="h-3.5 w-3.5" />
                <span>APK Workflow</span>
                {workflowData && (
                  <span
                    className={`font-mono text-[10px] ${
                      workflowIsHealthy ? 'text-emerald-400' : 'text-amber-400'
                    }`}
                  >
                    {workflowIsHealthy ? 'OK' : 'Fix'}
                  </span>
                )}
              </button>
            </div>

            {/* Right Contextual Toolbar */}
            <div className="flex flex-wrap items-center gap-2">
              {studioTab === 'preview' && (
                <>
                  <div className="flex items-center rounded-lg border border-[#2E3033] bg-[#131314] p-0.5">
                    <button
                      type="button"
                      onClick={() => setPreviewViewport('mobile')}
                      aria-label="Mobile phone preview"
                      className={`inline-flex min-h-[30px] items-center gap-1 rounded px-2.5 py-1 text-xs transition-colors whitespace-nowrap ${
                        previewViewport === 'mobile'
                          ? 'bg-[#282A2C] text-[#E3E3E3]'
                          : 'text-[#9AA0A6] hover:text-white'
                      }`}
                    >
                      <Smartphone className="h-3.5 w-3.5" />
                      <span>Phone</span>
                    </button>
                    <button
                      type="button"
                      onClick={() => setPreviewViewport('desktop')}
                      aria-label="Desktop full preview"
                      className={`inline-flex min-h-[30px] items-center gap-1 rounded px-2.5 py-1 text-xs transition-colors whitespace-nowrap ${
                        previewViewport === 'desktop'
                          ? 'bg-[#282A2C] text-[#E3E3E3]'
                          : 'text-[#9AA0A6] hover:text-white'
                      }`}
                    >
                      <Monitor className="h-3.5 w-3.5" />
                      <span>Desktop</span>
                    </button>
                  </div>

                  <button
                    type="button"
                    onClick={() => loadPreview(selectedProjectId)}
                    aria-label="Reload app preview"
                    className="inline-flex min-h-[34px] items-center gap-1 rounded-lg border border-[#3C4043] bg-[#1E1F20] px-2.5 py-1 text-xs text-[#E3E3E3] hover:bg-[#282A2C] whitespace-nowrap"
                  >
                    <RefreshCw className={`h-3.5 w-3.5 ${previewLoading ? 'animate-spin' : ''}`} />
                    <span>Reload</span>
                  </button>
                </>
              )}

              {studioTab === 'code' && (
                <>
                  <button
                    type="button"
                    onClick={() => setShowNewFile(true)}
                    className="inline-flex min-h-[34px] items-center gap-1 rounded-lg border border-[#3C4043] bg-[#1E1F20] px-2.5 py-1 text-xs text-[#E3E3E3] hover:bg-[#282A2C] whitespace-nowrap"
                  >
                    <FilePlus className="h-3.5 w-3.5" />
                    <span>New File</span>
                  </button>
                  {activeTab && (
                    <>
                      <button
                        type="button"
                        onClick={() => setShowFindReplace((v) => !v)}
                        className="inline-flex min-h-[34px] items-center gap-1 rounded-lg border border-[#3C4043] bg-[#1E1F20] px-2.5 py-1 text-xs text-[#E3E3E3] hover:bg-[#282A2C]"
                      >
                        <Search className="h-3.5 w-3.5" />
                        <span>Find</span>
                      </button>
                      <button
                        type="button"
                        onClick={() => {
                          setShowVersions((v) => !v);
                          loadVersions(activeTab.path).catch(() => undefined);
                        }}
                        className="inline-flex min-h-[34px] items-center gap-1 rounded-lg border border-[#3C4043] bg-[#1E1F20] px-2.5 py-1 text-xs text-[#E3E3E3] hover:bg-[#282A2C]"
                      >
                        <History className="h-3.5 w-3.5" />
                        <span>History</span>
                      </button>
                      <button
                        type="button"
                        onClick={saveActiveFile}
                        className="inline-flex min-h-[34px] items-center gap-1.5 rounded-lg bg-[#1A73E8] px-3 py-1 text-xs font-medium text-white hover:bg-[#1B66C9]"
                      >
                        <Save className="h-3.5 w-3.5" />
                        <span>Save</span>
                      </button>
                    </>
                  )}
                </>
              )}

              {studioTab === 'workflow' && (
                <>
                  <button
                    type="button"
                    disabled={workflowBusy}
                    onClick={handleInjectWorkflow}
                    className="inline-flex min-h-[34px] items-center gap-1.5 rounded-lg bg-[#1A73E8] px-3 py-1 text-xs font-medium text-white hover:bg-[#1B66C9] disabled:opacity-50 whitespace-nowrap"
                  >
                    <Wrench className="h-3.5 w-3.5" />
                    <span>
                      {workflowBusy
                        ? 'Applying...'
                        : workflowIsHealthy
                          ? 'Regenerate Workflow'
                          : 'Add / Auto-Fix APK Workflow'}
                    </span>
                  </button>
                  {workflowData?.exists && (
                    <button
                      type="button"
                      onClick={handleCopyYaml}
                      className="inline-flex min-h-[34px] items-center gap-1 rounded-lg border border-[#3C4043] bg-[#1E1F20] px-2.5 py-1 text-xs text-[#E3E3E3] hover:bg-[#282A2C] whitespace-nowrap"
                    >
                      {copiedYaml ? (
                        <Check className="h-3.5 w-3.5 text-emerald-400" />
                      ) : (
                        <Copy className="h-3.5 w-3.5" />
                      )}
                      <span>{copiedYaml ? 'Copied' : 'Copy YAML'}</span>
                    </button>
                  )}
                </>
              )}

              <a
                href={`/api/projects/${encodeURIComponent(selectedProjectId)}/export.zip`}
                className="inline-flex min-h-[34px] items-center gap-1.5 rounded-lg border border-[#3C4043] bg-[#1E1F20] px-2.5 py-1 text-xs font-medium text-[#E3E3E3] hover:bg-[#282A2C] whitespace-nowrap"
              >
                <Download className="h-3.5 w-3.5" />
                <span>Export ZIP</span>
              </a>
            </div>
          </div>

          {/* TAB 1: LIVE LOCAL SERVER APP PREVIEW */}
          {studioTab === 'preview' && (
            <div className="flex min-h-0 flex-1 flex-col bg-[#131314]">
              {/* Local Preview Server Address Bar */}
              <div className="flex items-center justify-between gap-3 border-b border-[#2E3033] bg-[#18191B] px-4 py-2 text-[11px] text-[#9AA0A6]">
                <div className="flex min-w-0 flex-1 items-center gap-2 rounded-md border border-[#2E3033] bg-[#131314] px-2.5 py-1">
                  <span
                    className={`h-2 w-2 shrink-0 rounded-full ${
                      liveServerSrc || effectivePreviewHtml ? 'bg-emerald-400' : 'bg-[#757B82]'
                    }`}
                  />
                  <span className="truncate font-mono text-[#E3E3E3]">
                    {previewData.previewUrl
                      ? `${window.location.origin}${previewData.previewUrl}`
                      : `${window.location.origin}/preview-live/${selectedProjectId}/`}
                  </span>
                </div>
                {effectivePreviewPath && (
                  <button
                    type="button"
                    onClick={() => openFile(effectivePreviewPath)}
                    className="shrink-0 font-medium text-[#8AB4F8] hover:underline"
                  >
                    Edit HTML
                  </button>
                )}
              </div>

              <div className="flex min-h-0 flex-1 items-center justify-center overflow-auto p-4 sm:p-5">
                {liveServerSrc || effectivePreviewHtml ? (
                  previewViewport === 'mobile' ? (
                    <div className="flex h-[740px] max-h-full w-[390px] max-w-full flex-col overflow-hidden rounded-[34px] border-[8px] border-[#282A2C] bg-[#0B0E14] shadow-2xl">
                      <div className="flex h-6 shrink-0 items-center justify-center bg-[#0B0E14]">
                        <div className="h-1.5 w-20 rounded-full bg-[#282A2C]" />
                      </div>
                      <iframe
                        key={`${selectedProjectId}-${previewNonce}-${hasUnsavedPreviewEdits ? 'draft' : 'srv'}`}
                        title={`Live mobile preview for ${selectedProjectId}`}
                        sandbox="allow-scripts allow-same-origin allow-forms"
                        src={liveServerSrc ?? undefined}
                        srcDoc={liveServerSrc ? undefined : effectivePreviewHtml}
                        className="h-full w-full flex-1 border-0 bg-[#0B0E14]"
                      />
                    </div>
                  ) : (
                    <div className="h-full w-full overflow-hidden rounded-xl border border-[#2E3033] bg-[#0B0E14]">
                      <iframe
                        key={`${selectedProjectId}-${previewNonce}-${hasUnsavedPreviewEdits ? 'draft' : 'srv'}`}
                        title={`Live desktop preview for ${selectedProjectId}`}
                        sandbox="allow-scripts allow-same-origin allow-forms"
                        src={liveServerSrc ?? undefined}
                        srcDoc={liveServerSrc ? undefined : effectivePreviewHtml}
                        className="h-full w-full border-0 bg-white"
                      />
                    </div>
                  )
                ) : (
                  <div className="max-w-md space-y-3 rounded-2xl border border-[#2E3033] bg-[#18191B] p-6 text-center">
                    <Eye className="mx-auto h-7 w-7 text-[#757B82]" />
                    <h3 className="text-sm font-semibold text-[#E3E3E3]">
                      No HTML file generated in {selectedProjectId || 'workspace'} yet
                    </h3>
                    <p className="text-xs leading-relaxed text-[#9AA0A6]">
                      Preview only renders real files generated by your loaded local AI or written manually in Code (no placeholder cards).
                    </p>
                    <div className="flex flex-wrap items-center justify-center gap-2">
                      {!modelState.loaded && (
                        <button
                          type="button"
                          onClick={() => onNavigate('models')}
                          className="inline-flex min-h-[38px] items-center gap-1.5 rounded-lg bg-[#1A73E8] px-4 py-2 text-xs font-medium text-white hover:bg-[#1B66C9]"
                        >
                          <Cpu className="h-3.5 w-3.5" />
                          <span>Open AI Models</span>
                        </button>
                      )}
                      <button
                        type="button"
                        onClick={() => setStudioTab('code')}
                        className="inline-flex min-h-[38px] items-center gap-1.5 rounded-lg border border-[#3C4043] bg-[#1E1F20] px-4 py-2 text-xs font-medium text-[#E3E3E3] hover:bg-[#282A2C]"
                      >
                        <Code2 className="h-3.5 w-3.5" />
                        <span>Open Code</span>
                      </button>
                    </div>
                  </div>
                )}
              </div>

              {/* Compact Preview Status Strip */}
              <div className="flex items-center justify-between border-t border-[#2E3033] bg-[#18191B] px-4 py-1.5 text-[11px] text-[#9AA0A6]">
                <span className="truncate font-mono">
                  {effectivePreviewPath
                    ? `Local Preview Server · ${selectedProjectId}/${effectivePreviewPath}${hasUnsavedPreviewEdits ? ' (unsaved draft)' : ''}`
                    : `${selectedProjectId} · no preview file`}
                </span>
                {previewData.previewUrl && (
                  <span className="shrink-0 font-mono text-emerald-400">HTTP 200 · Live</span>
                )}
              </div>
            </div>
          )}

          {/* TAB 2: MULTI-FILE CODE IDE */}
          {studioTab === 'code' && (
            <div className="flex min-h-0 flex-1 flex-col md:flex-row">
              {/* Explorer Column */}
              <aside className="flex max-h-56 w-full shrink-0 flex-col border-b border-[#2E3033] bg-[#18191B] md:max-h-none md:w-60 md:border-r md:border-b-0">
                <form onSubmit={handleSearchWorkspace} className="border-b border-[#2E3033] p-2.5">
                  <div className="relative">
                    <Search className="pointer-events-none absolute top-2.5 left-2.5 h-3.5 w-3.5 text-[#757B82]" />
                    <input
                      type="text"
                      value={searchQuery}
                      onChange={(e) => setSearchQuery(e.target.value)}
                      placeholder="Search project files..."
                      aria-label="Search across project files"
                      className="w-full rounded-lg border border-[#2E3033] bg-[#131314] py-1.5 pr-3 pl-8 text-xs text-[#E3E3E3] placeholder-[#757B82] focus:border-[#8AB4F8] focus:outline-none"
                    />
                  </div>
                </form>

                {searchResults.length > 0 && (
                  <div className="max-h-36 overflow-y-auto border-b border-[#2E3033] bg-[#1E1F20] p-2 text-xs">
                    <div className="mb-1 flex items-center justify-between text-[#9AA0A6]">
                      <span>{searchResults.length} matches</span>
                      <button
                        type="button"
                        onClick={() => setSearchResults([])}
                        className="text-[#757B82] hover:text-white"
                      >
                        Clear
                      </button>
                    </div>
                    {searchResults.slice(0, 15).map((r, i) => (
                      <button
                        key={i}
                        type="button"
                        onClick={() => openFile(r.path)}
                        className="block w-full truncate rounded px-2 py-1 text-left font-mono text-[11px] text-[#C4C7C5] hover:bg-[#282A2C]"
                      >
                        <span className="text-[#8AB4F8]">
                          {r.path}:{r.line}
                        </span>{' '}
                        {r.text}
                      </button>
                    ))}
                  </div>
                )}

                <div className="flex-1 overflow-y-auto p-2">{renderTreeNodes(tree)}</div>
              </aside>

              {/* Editor Area */}
              <div className="flex min-h-0 min-w-0 flex-1 flex-col bg-[#131314]">
                {/* Open File Tabs */}
                <div className="flex items-center justify-between border-b border-[#2E3033] bg-[#18191B] px-2">
                  <div className="flex items-center overflow-x-auto">
                    {tabs.map((tab) => {
                      const dirty = tab.content !== tab.savedContent;
                      return (
                        <div
                          key={tab.path}
                          className={`flex items-center gap-1.5 border-r border-[#2E3033] px-3 py-2 text-xs ${
                            activePath === tab.path
                              ? 'bg-[#131314] text-[#E3E3E3]'
                              : 'text-[#9AA0A6] hover:text-[#E3E3E3]'
                          }`}
                        >
                          <button
                            type="button"
                            onClick={() => setActivePath(tab.path)}
                            className="max-w-[150px] truncate font-mono"
                          >
                            {tab.path.split('/').pop()}
                            {dirty ? ' *' : ''}
                          </button>
                          <button
                            type="button"
                            aria-label={`Close ${tab.path}`}
                            onClick={() => {
                              setTabs((prev) => prev.filter((t) => t.path !== tab.path));
                              if (activePath === tab.path) {
                                const remaining = tabs.filter((t) => t.path !== tab.path);
                                setActivePath(remaining[0]?.path ?? null);
                              }
                            }}
                            className="text-[#757B82] hover:text-white"
                          >
                            <X className="h-3 w-3" />
                          </button>
                        </div>
                      );
                    })}
                  </div>

                  {activeTab && (
                    <div className="flex items-center gap-1 py-1 text-xs">
                      <button
                        type="button"
                        onClick={() => setEditorMode('code')}
                        className={`rounded px-2 py-1 ${
                          editorMode === 'code'
                            ? 'bg-[#282A2C] text-[#E3E3E3]'
                            : 'text-[#9AA0A6]'
                        }`}
                      >
                        Code
                      </button>
                      <button
                        type="button"
                        onClick={() => setEditorMode('diff')}
                        className={`rounded px-2 py-1 ${
                          editorMode === 'diff'
                            ? 'bg-[#282A2C] text-[#E3E3E3]'
                            : 'text-[#9AA0A6]'
                        }`}
                      >
                        Diff
                      </button>
                    </div>
                  )}
                </div>

                {/* Search & Replace Bar */}
                {showFindReplace && activeTab && (
                  <div className="flex flex-wrap items-center gap-2 border-b border-[#2E3033] bg-[#1E1F20] px-3 py-2 text-xs">
                    <input
                      type="text"
                      value={findTerm}
                      onChange={(e) => setFindTerm(e.target.value)}
                      placeholder="Find..."
                      className="w-32 rounded border border-[#3C4043] bg-[#131314] px-2 py-1 text-[#E3E3E3]"
                    />
                    <input
                      type="text"
                      value={replaceTerm}
                      onChange={(e) => setReplaceTerm(e.target.value)}
                      placeholder="Replace with..."
                      className="w-32 rounded border border-[#3C4043] bg-[#131314] px-2 py-1 text-[#E3E3E3]"
                    />
                    <button
                      type="button"
                      onClick={handleReplaceAll}
                      className="rounded bg-[#282A2C] px-2.5 py-1 font-medium text-[#E3E3E3] hover:bg-[#3C4043]"
                    >
                      Replace All
                    </button>
                  </div>
                )}

                {/* Version History Drawer */}
                {showVersions && (
                  <div className="max-h-44 overflow-y-auto border-b border-[#2E3033] bg-[#1E1F20] p-3 text-xs">
                    <div className="mb-2 flex items-center justify-between">
                      <span className="font-semibold text-[#E3E3E3]">
                        File Version History & Rollback
                      </span>
                      <button
                        type="button"
                        onClick={() => setShowVersions(false)}
                        className="text-[#9AA0A6] hover:text-white"
                      >
                        Close
                      </button>
                    </div>
                    {versions.length === 0 ? (
                      <p className="text-[#757B82]">
                        No snapshots recorded for this file yet. Edit and save to create snapshots.
                      </p>
                    ) : (
                      <div className="space-y-1.5">
                        {versions.map((v) => (
                          <div
                            key={v.id}
                            className="flex items-center justify-between gap-2 rounded-lg border border-[#2E3033] bg-[#131314] px-2.5 py-1.5"
                          >
                            <div className="min-w-0">
                              <p className="truncate text-[#E3E3E3]">{v.summary}</p>
                              <p className="font-mono text-[11px] text-[#757B82]">
                                #{v.id} · {new Date(v.createdAt).toLocaleString()}
                              </p>
                            </div>
                            <button
                              type="button"
                              onClick={() => handleRollback(v.id)}
                              className="inline-flex shrink-0 items-center gap-1 rounded bg-[#282A2C] px-2 py-1 text-[#E3E3E3] hover:bg-[#3C4043]"
                            >
                              <RotateCcw className="h-3 w-3" />
                              <span>Restore</span>
                            </button>
                          </div>
                        ))}
                      </div>
                    )}
                  </div>
                )}

                {!activeTab ? (
                  <div className="flex flex-1 flex-col items-center justify-center p-8 text-center">
                    <FileCode2 className="h-8 w-8 text-[#5F6368]" />
                    <h3 className="mt-3 text-sm font-semibold text-[#E3E3E3]">
                      Select any file to edit
                    </h3>
                    <p className="mt-1 max-w-sm text-xs text-[#9AA0A6]">
                      Inspect Kotlin, Jetpack Compose, C++ JNI, preview HTML, or{' '}
                      <code className="text-[#8AB4F8]">.github/workflows/build-android-apk.yml</code>.
                    </p>
                  </div>
                ) : editorMode === 'diff' ? (
                  <pre className="flex-1 overflow-auto bg-[#0E0F11] p-4 font-mono text-xs leading-relaxed text-[#C4C7C5]">
                    {unifiedDiff || 'No unsaved changes in this file.'}
                  </pre>
                ) : (
                  <div className="flex min-h-0 flex-1 flex-col">
                    <div className="border-b border-[#2E3033] px-3 py-1 font-mono text-[11px] text-[#757B82]">
                      {selectedProjectId}/{activeTab.path}
                    </div>
                    <textarea
                      value={activeTab.content}
                      onChange={(e) => updateActiveContent(e.target.value)}
                      onKeyDown={(e) => {
                        if ((e.metaKey || e.ctrlKey) && e.key.toLowerCase() === 's') {
                          e.preventDefault();
                          saveActiveFile();
                        }
                      }}
                      spellCheck={false}
                      aria-label={`Code editor for ${activeTab.path}`}
                      className="h-full w-full flex-1 resize-none bg-[#0E0F11] p-4 font-mono text-xs leading-6 text-[#E3E3E3] focus:outline-none"
                    />
                  </div>
                )}
              </div>
            </div>
          )}

          {/* TAB 3: GITHUB ACTIONS ANDROID APK WORKFLOW INSPECTOR */}
          {studioTab === 'workflow' && (
            <div className="flex-1 overflow-y-auto p-4 sm:p-6">
              <div className="mx-auto max-w-4xl space-y-5">
                {/* Status Card */}
                <div className="rounded-2xl border border-[#2E3033] bg-[#18191B] p-5 space-y-4">
                  <div className="flex flex-col gap-3 sm:flex-row sm:items-center sm:justify-between">
                    <div className="space-y-1">
                      <div className="flex items-center gap-2">
                        {workflowIsHealthy ? (
                          <CheckCircle2 className="h-5 w-5 text-emerald-400" />
                        ) : (
                          <AlertTriangle className="h-5 w-5 text-amber-400" />
                        )}
                        <h2 className="text-base font-semibold text-[#E3E3E3]">
                          GitHub Actions Android APK Workflow
                        </h2>
                      </div>
                      <p className="font-mono text-xs text-[#9AA0A6]">
                        {selectedProjectId}/.github/workflows/build-android-apk.yml ·{' '}
                        {workflowData?.exists
                          ? `${workflowData.validation.errorCount} errors · ${workflowData.validation.warningCount} warnings`
                          : 'Not yet added to this project'}
                      </p>
                    </div>

                    {workflowData?.exists && (
                      <button
                        type="button"
                        onClick={() => openFile(workflowData.path)}
                        className="inline-flex min-h-[36px] shrink-0 items-center gap-1.5 rounded-lg border border-[#3C4043] bg-[#1E1F20] px-3 py-1.5 text-xs font-medium text-[#E3E3E3] hover:bg-[#282A2C] whitespace-nowrap"
                      >
                        <Code2 className="h-3.5 w-3.5 text-[#8AB4F8]" />
                        <span>Edit in Code</span>
                      </button>
                    )}
                  </div>

                  {/* Automated Error-Prevention Guardrails */}
                  <div className="grid grid-cols-1 gap-2.5 sm:grid-cols-2">
                    {[
                      {
                        title: 'Zero secrets.* inside if: expressions',
                        detail:
                          'Maps signing secrets via step env: and exports has_keystore through $GITHUB_OUTPUT.',
                      },
                      {
                        title: 'Node.js 24 Native Actions Only',
                        detail:
                          'Uses checkout@v6, setup-java@v5, setup-gradle@v6, and upload-artifact@v6 (zero Node 20 warnings).',
                      },
                      {
                        title: 'Native Runner Android SDK Setup',
                        detail:
                          'Uses pre-installed $ANDROID_HOME sdkmanager instead of deprecated android-actions/setup-android@v3.',
                      },
                      {
                        title: 'Auto Gradle Wrapper Bootstrap',
                        detail:
                          'Generates ./gradlew automatically if missing and runs chmod +x before assembleDebug.',
                      },
                    ].map((item) => (
                      <div
                        key={item.title}
                        className="rounded-xl border border-[#2E3033] bg-[#131314] p-3 text-xs space-y-1"
                      >
                        <div className="flex items-center gap-1.5 font-medium text-[#E3E3E3]">
                          <Check className="h-3.5 w-3.5 shrink-0 text-emerald-400" />
                          <span>{item.title}</span>
                        </div>
                        <p className="text-[#9AA0A6] leading-relaxed">{item.detail}</p>
                      </div>
                    ))}
                  </div>

                  {/* Validation Issues if Missing or Broken */}
                  {workflowData && !workflowIsHealthy && (
                    <div className="rounded-xl border border-amber-500/40 bg-amber-500/10 p-3.5 text-xs space-y-2">
                      <p className="font-semibold text-amber-200">
                        {workflowData.exists
                          ? 'Issues Detected in Existing Workflow'
                          : 'Workflow File Missing'}
                      </p>
                      {workflowData.exists ? (
                        <ul className="space-y-1.5 text-amber-100/90">
                          {workflowData.validation.issues.map((iss, idx) => (
                            <li key={idx}>
                              <span className="font-mono uppercase">{iss.severity}:</span>{' '}
                              {iss.message}{' '}
                              <span className="text-amber-300">Fix: {iss.fixHint}</span>
                            </li>
                          ))}
                        </ul>
                      ) : (
                        <p className="text-amber-100/90">
                          Click &ldquo;Add / Auto-Fix APK Workflow&rdquo; above to automatically add{' '}
                          <code className="text-white">.github/workflows/build-android-apk.yml</code>{' '}
                          and <code className="text-white">gradle-wrapper.properties</code>.
                        </p>
                      )}
                    </div>
                  )}
                </div>

                {/* Workflow YAML Viewer */}
                {workflowData?.exists && (
                  <div className="overflow-hidden rounded-2xl border border-[#2E3033] bg-[#0E0F11]">
                    <div className="flex items-center justify-between border-b border-[#2E3033] bg-[#18191B] px-4 py-2 text-xs text-[#9AA0A6]">
                      <span className="font-mono">{workflowData.path}</span>
                      <span className="font-mono text-emerald-400">
                        {workflowIsHealthy ? 'Verified · Ready to Push' : 'Needs Auto-Fix'}
                      </span>
                    </div>
                    <pre className="max-h-[460px] overflow-auto p-4 font-mono text-xs leading-6 text-[#E3E3E3]">
                      {workflowData.content}
                    </pre>
                  </div>
                )}
              </div>
            </div>
          )}
        </section>
      </div>

      {/* Modals */}
      {showNewProject && (
        <div className="fixed inset-0 z-50 flex items-center justify-center bg-black/75 p-4">
          <form
            onSubmit={handleCreateProject}
            className="w-full max-w-md space-y-4 rounded-2xl border border-[#3C4043] bg-[#1E1F20] p-5"
          >
            <h3 className="text-base font-semibold text-[#E3E3E3]">Create Empty Studio Project</h3>
            <div className="space-y-1.5">
              <label htmlFor="new-proj-name" className="block text-xs text-[#C4C7C5]">
                Project Name
              </label>
              <input
                id="new-proj-name"
                type="text"
                required
                value={newProjectName}
                onChange={(e) => setNewProjectName(e.target.value)}
                placeholder="e.g. my-local-app"
                className="w-full rounded-lg border border-[#3C4043] bg-[#131314] px-3 py-2 text-sm text-white focus:border-[#8AB4F8] focus:outline-none"
              />
            </div>
            <p className="text-xs text-[#9AA0A6]">
              Creates a clean Git-initialized workspace with zero fake templates. Use your loaded AI in Build Studio or Code to generate files.
            </p>
            <div className="flex justify-end gap-2">
              <button
                type="button"
                onClick={() => setShowNewProject(false)}
                className="rounded-lg border border-[#3C4043] px-3.5 py-2 text-xs text-[#C4C7C5] hover:bg-[#282A2C]"
              >
                Cancel
              </button>
              <button
                type="submit"
                className="rounded-lg bg-[#1A73E8] px-4 py-2 text-xs font-medium text-white hover:bg-[#1B66C9]"
              >
                Create Project
              </button>
            </div>
          </form>
        </div>
      )}

      {showNewFile && (
        <div className="fixed inset-0 z-50 flex items-center justify-center bg-black/75 p-4">
          <form
            onSubmit={handleCreateFile}
            className="w-full max-w-md space-y-4 rounded-2xl border border-[#3C4043] bg-[#1E1F20] p-5"
          >
            <h3 className="text-base font-semibold text-[#E3E3E3]">
              Create File in {selectedProjectId}
            </h3>
            <input
              type="text"
              value={newFilePath}
              onChange={(e) => setNewFilePath(e.target.value)}
              placeholder="e.g. src/Utils.kt or preview/index.html"
              className="w-full rounded-lg border border-[#3C4043] bg-[#131314] px-3 py-2 font-mono text-sm text-white focus:border-[#8AB4F8] focus:outline-none"
            />
            <div className="flex justify-end gap-2">
              <button
                type="button"
                onClick={() => setShowNewFile(false)}
                className="rounded-lg border border-[#3C4043] px-3.5 py-2 text-xs text-[#C4C7C5]"
              >
                Cancel
              </button>
              <button
                type="submit"
                className="rounded-lg bg-[#1A73E8] px-4 py-2 text-xs font-medium text-white hover:bg-[#1B66C9]"
              >
                Create File
              </button>
            </div>
          </form>
        </div>
      )}

      {pendingDeletePath && (
        <div className="fixed inset-0 z-50 flex items-center justify-center bg-black/75 p-4">
          <div className="w-full max-w-md space-y-4 rounded-2xl border border-red-500/40 bg-[#1E1F20] p-5">
            <h3 className="text-base font-semibold text-white">Confirm File Deletion</h3>
            <p className="text-xs text-[#C4C7C5]">
              Are you sure you want to delete{' '}
              <span className="font-mono text-white">{pendingDeletePath}</span>? A pre-delete
              backup snapshot will be preserved in SQLite for rollback.
            </p>
            <div className="flex justify-end gap-2">
              <button
                type="button"
                onClick={() => setPendingDeletePath(null)}
                className="rounded-lg border border-[#3C4043] px-3.5 py-2 text-xs text-[#C4C7C5]"
              >
                Cancel
              </button>
              <button
                type="button"
                onClick={handleConfirmDeleteFile}
                className="rounded-lg bg-red-600 px-4 py-2 text-xs font-medium text-white hover:bg-red-500"
              >
                Delete File
              </button>
            </div>
          </div>
        </div>
      )}
    </div>
  );
}
