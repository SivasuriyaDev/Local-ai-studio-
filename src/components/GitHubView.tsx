import {
  Archive,
  Check,
  ExternalLink,
  FolderGit2,
  GitBranch,
  GitCommitHorizontal,
  GitMerge,
  GitPullRequest,
  KeyRound,
  LogOut,
  Plus,
  RefreshCw,
  Search,
  ShieldAlert,
  Smartphone,
  Upload,
} from 'lucide-react';
import { useEffect, useState } from 'react';
import { apiFetch } from '../lib/api';
import type {
  AgentRun,
  GitCommitEntry,
  GitHubPullRequest,
  GitHubRepo,
  GitStatusReport,
  ProjectSummary,
  SystemStatus,
} from '../types';

interface GitHubViewProps {
  status: SystemStatus | null;
  projects: ProjectSummary[];
  selectedProjectId: string;
  onSelectProject: (id: string) => void;
  onRefreshSystem: () => Promise<void>;
  onRefreshProjects: () => Promise<void>;
  onOpenProject: (id: string) => void;
}

interface GitOverview {
  status: GitStatusReport;
  branches: { current: string; branches: string[] };
  log: GitCommitEntry[];
  unstagedDiff: string;
  stagedDiff: string;
}

export function GitHubView({
  status,
  projects,
  selectedProjectId,
  onSelectProject,
  onRefreshSystem,
  onRefreshProjects,
  onOpenProject,
}: GitHubViewProps) {
  const [tab, setTab] = useState<'git' | 'repos' | 'prs'>('git');
  const [overview, setOverview] = useState<GitOverview | null>(null);
  const [commitMsg, setCommitMsg] = useState('');
  const [newBranchName, setNewBranchName] = useState('');
  const [gitOutput, setGitOutput] = useState<string>('');
  const [confirmPushModal, setConfirmPushModal] = useState(false);

  // Natural-language Git AI bar
  const [aiGitCmd, setAiGitCmd] = useState('');
  const [aiGitRun, setAiGitRun] = useState<AgentRun | null>(null);

  // GitHub Auth & Repos
  const [showPatBox, setShowPatBox] = useState(false);
  const [patInput, setPatInput] = useState('');
  const [authError, setAuthError] = useState<string | null>(null);
  const [personalRepos, setPersonalRepos] = useState<GitHubRepo[]>([]);
  const [repoSearchQuery, setRepoSearchQuery] = useState('');
  const [searchResults, setSearchResults] = useState<GitHubRepo[]>([]);
  const [cloneUrl, setCloneUrl] = useState('');
  const [cloneBusy, setCloneBusy] = useState(false);

  // Create Repo
  const [newRepoName, setNewRepoName] = useState('');
  const [newRepoPrivate, setNewRepoPrivate] = useState(false);

  // Remote File Browser
  const [browsingRepo, setBrowsingRepo] = useState<string | null>(null);
  const [remoteContents, setRemoteContents] = useState<Array<{ name: string; path: string; type: string }>>([]);
  const [remoteFilePreview, setRemoteFilePreview] = useState<{ path: string; content: string } | null>(null);

  // Pull Requests
  const [prRepoSlug, setPrRepoSlug] = useState('');
  const [pullRequests, setPullRequests] = useState<GitHubPullRequest[]>([]);
  const [prTitle, setPrTitle] = useState('');
  const [prHead, setPrHead] = useState('');
  const [prBase, setPrBase] = useState('main');
  const [prBody, setPrBody] = useState('');

  const loadGitOverview = async (pid: string) => {
    if (!pid) return;
    const data = await apiFetch<GitOverview>(`/api/git/${encodeURIComponent(pid)}/overview`);
    setOverview(data);
    if (data.status.remoteUrl) {
      const m = data.status.remoteUrl.match(/github\.com\/([^/]+\/[^/.]+)/i);
      if (m && !prRepoSlug) setPrRepoSlug(m[1]);
    }
  };

  useEffect(() => {
    loadGitOverview(selectedProjectId).catch(() => undefined);
  }, [selectedProjectId]);

  useEffect(() => {
    if (status?.githubConnected) {
      apiFetch<GitHubRepo[]>('/api/github/repos').then(setPersonalRepos).catch(() => undefined);
    } else {
      setPersonalRepos([]);
    }
  }, [status?.githubConnected]);

  // Listen for OAuth popup completion
  useEffect(() => {
    const handler = (event: MessageEvent) => {
      const origin = event.origin;
      if (!origin.endsWith('.run.app') && !origin.includes('localhost')) return;
      if (event.data?.type === 'OAUTH_AUTH_SUCCESS') {
        setAuthError(null);
        onRefreshSystem();
      } else if (event.data?.type === 'OAUTH_AUTH_ERROR') {
        setAuthError('GitHub OAuth authorization was cancelled.');
      }
    };
    window.addEventListener('message', handler);
    return () => window.removeEventListener('message', handler);
  }, [onRefreshSystem]);

  const handleOAuthLogin = async () => {
    setAuthError(null);
    try {
      const { url } = await apiFetch<{ url: string }>('/api/github/auth/url');
      const popup = window.open(url, 'devx_github_oauth', 'width=620,height=720');
      if (!popup) {
        setAuthError('Browser blocked the OAuth popup. Allow popups for this site and retry.');
      }
    } catch (err) {
      setAuthError(err instanceof Error ? err.message : 'GitHub OAuth unavailable');
      setShowPatBox(true);
    }
  };

  const handlePatConnect = async (e: React.FormEvent) => {
    e.preventDefault();
    setAuthError(null);
    try {
      await apiFetch('/api/github/auth/pat', {
        method: 'POST',
        body: JSON.stringify({ token: patInput.trim() }),
      });
      setPatInput('');
      setShowPatBox(false);
      await onRefreshSystem();
    } catch (err) {
      setAuthError(err instanceof Error ? err.message : 'Token authentication failed');
    }
  };

  const handleLogout = async () => {
    await apiFetch('/api/github/auth/logout', { method: 'POST' });
    await onRefreshSystem();
  };

  const handleStageToggle = async (filePath: string, staged: boolean) => {
    await apiFetch(`/api/git/${encodeURIComponent(selectedProjectId)}/${staged ? 'unstage' : 'stage'}`, {
      method: 'POST',
      body: JSON.stringify({ path: filePath }),
    });
    await loadGitOverview(selectedProjectId);
  };

  const handleCommit = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!commitMsg.trim()) return;
    const res = await apiFetch<{ stdout: string; stderr: string; exitCode: number }>(
      `/api/git/${encodeURIComponent(selectedProjectId)}/commit`,
      {
        method: 'POST',
        body: JSON.stringify({ message: commitMsg.trim(), stageAll: true }),
      },
    );
    setGitOutput(res.stdout || res.stderr || 'Committed.');
    if (res.exitCode === 0) setCommitMsg('');
    await loadGitOverview(selectedProjectId);
    await onRefreshProjects();
  };

  const handleBranchAction = async (
    action: 'create' | 'checkout' | 'delete' | 'merge',
    branchName: string,
  ) => {
    if (!branchName.trim()) return;
    try {
      const res = await apiFetch<{ stdout: string; stderr: string }>(
        `/api/git/${encodeURIComponent(selectedProjectId)}/branch`,
        {
          method: 'POST',
          body: JSON.stringify({ action, branchName: branchName.trim() }),
        },
      );
      setGitOutput(res.stdout || res.stderr || `Branch ${action} completed.`);
      if (action === 'create') setNewBranchName('');
      await loadGitOverview(selectedProjectId);
      await onRefreshProjects();
    } catch (err) {
      setGitOutput(err instanceof Error ? err.message : 'Branch error');
    }
  };

  const handleSync = async (action: 'fetch' | 'pull' | 'push' | 'stash' | 'stash-pop', confirmed = false) => {
    try {
      const res = await apiFetch<{ stdout: string; stderr: string }>(
        `/api/git/${encodeURIComponent(selectedProjectId)}/sync`,
        {
          method: 'POST',
          body: JSON.stringify({ action, confirmed }),
        },
      );
      setGitOutput(res.stdout || res.stderr || `git ${action} finished.`);
      setConfirmPushModal(false);
      await loadGitOverview(selectedProjectId);
    } catch (err) {
      const e = err as Error & { requiresApproval?: boolean };
      if (e.requiresApproval && action === 'push') {
        setConfirmPushModal(true);
      } else {
        setGitOutput(e.message);
      }
    }
  };

  const handleCloneRepo = async (urlToClone: string) => {
    if (!urlToClone.trim() || cloneBusy) return;
    setCloneBusy(true);
    setGitOutput('');
    try {
      const res = await apiFetch<{ projectId: string; output: string }>('/api/git/clone', {
        method: 'POST',
        body: JSON.stringify({ repoUrl: urlToClone.trim() }),
      });
      setCloneUrl('');
      await onRefreshProjects();
      onSelectProject(res.projectId);
      setGitOutput(res.output);
      setTab('git');
    } catch (err) {
      setGitOutput(err instanceof Error ? err.message : 'Clone failed');
    } finally {
      setCloneBusy(false);
    }
  };

  const handleSearchRepos = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!repoSearchQuery.trim()) return;
    const repos = await apiFetch<GitHubRepo[]>(
      `/api/github/search?q=${encodeURIComponent(repoSearchQuery.trim())}`,
    );
    setSearchResults(repos);
  };

  const handleCreateRemoteRepo = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!newRepoName.trim()) return;
    await apiFetch('/api/github/repos', {
      method: 'POST',
      body: JSON.stringify({ name: newRepoName.trim(), private: newRepoPrivate }),
    });
    setNewRepoName('');
    const list = await apiFetch<GitHubRepo[]>('/api/github/repos');
    setPersonalRepos(list);
  };

  const handleBrowseRemote = async (fullName: string, subPath = '') => {
    const [owner, repo] = fullName.split('/');
    setBrowsingRepo(fullName);
    setRemoteFilePreview(null);
    const data = await apiFetch<
      Array<{ name: string; path: string; type: string }> | { path: string; content?: string; encoding?: string }
    >(
      `/api/github/repos/${encodeURIComponent(owner)}/${encodeURIComponent(repo)}/contents?path=${encodeURIComponent(subPath)}`,
    );
    if (Array.isArray(data)) {
      setRemoteContents(data);
    } else if (data.content && data.encoding === 'base64') {
      const decoded = atob(data.content.replace(/\n/g, ''));
      setRemoteFilePreview({ path: data.path, content: decoded });
    }
  };

  const handleLoadPullRequests = async (e?: React.FormEvent) => {
    e?.preventDefault();
    const [owner, repo] = prRepoSlug.trim().split('/');
    if (!owner || !repo) return;
    const list = await apiFetch<GitHubPullRequest[]>(
      `/api/github/repos/${encodeURIComponent(owner)}/${encodeURIComponent(repo)}/pulls`,
    );
    setPullRequests(list);
  };

  const handleCreatePR = async (e: React.FormEvent) => {
    e.preventDefault();
    const [owner, repo] = prRepoSlug.trim().split('/');
    if (!owner || !repo || !prTitle.trim() || !prHead.trim()) return;
    await apiFetch(`/api/github/repos/${encodeURIComponent(owner)}/${encodeURIComponent(repo)}/pulls`, {
      method: 'POST',
      body: JSON.stringify({ title: prTitle.trim(), head: prHead.trim(), base: prBase.trim(), body: prBody }),
    });
    setPrTitle('');
    setPrBody('');
    await handleLoadPullRequests();
  };

  const handleAiGitCommand = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!aiGitCmd.trim()) return;
    const run = await apiFetch<AgentRun>('/api/agent/plan', {
      method: 'POST',
      body: JSON.stringify({ prompt: aiGitCmd.trim(), projectId: selectedProjectId }),
    });
    setAiGitRun(run);
    setAiGitCmd('');
    await loadGitOverview(selectedProjectId);
    await onRefreshProjects();
  };

  const handleApproveAiGit = async (approve: boolean) => {
    if (!aiGitRun) return;
    const updated = await apiFetch<AgentRun>(
      `/api/agent/runs/${encodeURIComponent(aiGitRun.id)}/${approve ? 'approve' : 'deny'}`,
      { method: 'POST' },
    );
    setAiGitRun(updated);
    await loadGitOverview(selectedProjectId);
  };

  const handleInjectApkWorkflow = async () => {
    if (!selectedProjectId) return;
    try {
      const proj = projects.find((p) => p.id === selectedProjectId);
      const res = await apiFetch<{ path: string; validation: { errorCount: number; warningCount: number } }>(
        `/api/projects/${encodeURIComponent(selectedProjectId)}/workflow/android-apk`,
        {
          method: 'POST',
          body: JSON.stringify({
            appName: proj?.name || selectedProjectId,
            includeNdkCmake: selectedProjectId === 'devx-ai-android',
          }),
        },
      );
      setGitOutput(
        `Added verified ${res.path} (${res.validation.errorCount} errors, ${res.validation.warningCount} warnings — Node 24 native actions, safe signing check via $GITHUB_OUTPUT). Ready to commit & push.`,
      );
      await loadGitOverview(selectedProjectId);
    } catch (err) {
      setGitOutput(err instanceof Error ? err.message : 'Failed to inject Android APK workflow');
    }
  };

  return (
    <div className="mx-auto max-w-6xl space-y-6 p-4 pb-24 sm:p-6 lg:p-8 lg:pb-10">
      {/* GitHub Auth Header */}
      <section className="flex flex-col gap-4 rounded-xl border border-[#2E3033] bg-[#1E1F20] p-5 lg:flex-row lg:items-center lg:justify-between">
        {status?.githubConnected && status.githubUser ? (
          <div className="flex items-center gap-3.5">
            {status.githubUser.avatar_url && (
              <img
                src={status.githubUser.avatar_url}
                alt={status.githubUser.login}
                referrerPolicy="no-referrer"
                className="h-11 w-11 rounded-full border border-[#3C4043] object-cover"
              />
            )}
            <div>
              <div className="flex items-center gap-2">
                <h1 className="text-base font-semibold text-white">
                  {status.githubUser.name || status.githubUser.login}
                </h1>
                <span className="font-mono text-xs text-slate-400">@{status.githubUser.login}</span>
              </div>
              <p className="text-xs text-slate-400">
                {status.githubUser.email || 'Private email'} · {status.githubUser.public_repos} public repos
                {status.githubUser.scopes.length > 0 && ` · Scopes: ${status.githubUser.scopes.join(', ')}`}
              </p>
            </div>
          </div>
        ) : (
          <div className="max-w-xl space-y-1">
            <h1 className="text-lg font-semibold text-white">GitHub & Visual Git Workspace</h1>
            <p className="text-xs text-slate-400">
              Authenticate via GitHub OAuth2 or least-privilege token (stored strictly in server memory, never exposed to logs or AI prompts).
            </p>
          </div>
        )}

        <div className="flex flex-wrap items-center gap-2 lg:shrink-0 lg:flex-nowrap">
          {status?.githubConnected ? (
            <button
              type="button"
              onClick={handleLogout}
              className="inline-flex min-h-[40px] items-center gap-1.5 rounded-lg border border-[#3C4043] px-3.5 py-2 text-xs font-medium text-slate-300 hover:border-slate-600 hover:text-white"
            >
              <LogOut className="h-3.5 w-3.5" />
              <span>Sign Out</span>
            </button>
          ) : (
            <>
              <button
                type="button"
                onClick={handleOAuthLogin}
                className="inline-flex min-h-[40px] items-center gap-2 rounded-lg bg-[#1A73E8] px-4 py-2 text-xs font-medium text-white hover:bg-[#1B66C9] whitespace-nowrap"
              >
                <FolderGit2 className="h-4 w-4" />
                <span>Login with GitHub</span>
              </button>
              <button
                type="button"
                onClick={() => setShowPatBox((v) => !v)}
                className="inline-flex min-h-[40px] items-center gap-1.5 rounded-lg border border-[#3C4043] bg-[#131314] px-3.5 py-2 text-xs font-medium text-slate-200 hover:border-slate-600 whitespace-nowrap"
              >
                <KeyRound className="h-3.5 w-3.5" />
                <span>Use Access Token</span>
              </button>
            </>
          )}
        </div>
      </section>

      {authError && (
        <div className="rounded-lg border border-amber-500/40 bg-amber-500/10 p-3.5 text-xs text-amber-200">
          {authError}
        </div>
      )}

      {showPatBox && !status?.githubConnected && (
        <form
          onSubmit={handlePatConnect}
          className="space-y-3 rounded-xl border border-[#2E3033] bg-[#1E1F20] p-4"
        >
          <p className="text-xs text-slate-300">
            Connect with a GitHub Fine-Grained or Classic Personal Access Token (<code className="text-blue-300">repo, read:user</code>).
            The token is held solely in server-side session memory and is never persisted to disk or exposed to AI models.
          </p>
          <div className="flex flex-col gap-2 sm:flex-row">
            <input
              type="password"
              value={patInput}
              onChange={(e) => setPatInput(e.target.value)}
              placeholder="ghp_... or github_pat_..."
              aria-label="GitHub Personal Access Token"
              className="flex-1 rounded-lg border border-[#3C4043] bg-[#131314] px-3 py-2 font-mono text-xs text-white"
            />
            <button
              type="submit"
              className="min-h-[40px] rounded-lg bg-[#1A73E8] px-4 py-2 text-xs font-medium text-white hover:bg-[#1B66C9]"
            >
              Verify & Connect
            </button>
          </div>
          {status?.appUrl && (
            <p className="font-mono text-[11px] text-slate-500">
              OAuth Callback URL: {status.appUrl}/auth/callback
            </p>
          )}
        </form>
      )}

      {/* Mode Switch Tabs */}
      <div className="flex items-center gap-1 rounded-lg border border-[#2E3033] bg-[#1E1F20] p-1 w-fit">
        {(
          [
            ['git', 'Visual Git (Workspace)'],
            ['repos', 'GitHub Repositories'],
            ['prs', 'Pull Requests'],
          ] as const
        ).map(([id, label]) => (
          <button
            key={id}
            type="button"
            onClick={() => setTab(id)}
            className={`rounded-md px-3.5 py-2 text-xs font-medium transition-colors whitespace-nowrap ${
              tab === id ? 'bg-[#1A73E8] text-white' : 'text-slate-400 hover:text-white'
            }`}
          >
            {label}
          </button>
        ))}
      </div>

      {/* TAB 1: VISUAL GIT MANAGEMENT */}
      {tab === 'git' && (
        <div className="space-y-6">
          {/* Natural-Language Git Automation Bar */}
          <form
            onSubmit={handleAiGitCommand}
            className="flex flex-col gap-2 rounded-xl border border-[#2E3033] bg-[#1E1F20] p-4 sm:flex-row sm:items-center"
          >
            <input
              type="text"
              value={aiGitCmd}
              onChange={(e) => setAiGitCmd(e.target.value)}
              placeholder='Natural-language Git command: e.g. "Create a new branch called feature-ui" or "Show me all changed files"'
              aria-label="Natural language Git automation command"
              className="flex-1 rounded-lg border border-[#3C4043] bg-[#131314] px-3.5 py-2.5 text-xs text-white placeholder-slate-500 focus:border-blue-500 focus:outline-none"
            />
            <button
              type="submit"
              className="min-h-[40px] rounded-lg bg-slate-800 px-4 py-2 text-xs font-medium text-white hover:bg-slate-700 whitespace-nowrap"
            >
              Run Git Agent
            </button>
          </form>

          {aiGitRun && (
            <div className="rounded-xl border border-[#3C4043] bg-[#121824] p-4 text-xs space-y-2">
              <div className="flex items-center justify-between">
                <span className="font-semibold text-white">Git Agent: {aiGitRun.prompt}</span>
                <span className="font-mono text-blue-300">{aiGitRun.status}</span>
              </div>
              {aiGitRun.status === 'awaiting_approval' && (
                <div className="flex items-center gap-2 pt-1">
                  <button
                    type="button"
                    onClick={() => handleApproveAiGit(true)}
                    className="rounded bg-emerald-600 px-3 py-1.5 font-medium text-white"
                  >
                    Approve Git Action
                  </button>
                  <button
                    type="button"
                    onClick={() => handleApproveAiGit(false)}
                    className="rounded border border-[#3C4043] px-3 py-1.5 text-slate-300"
                  >
                    Cancel
                  </button>
                </div>
              )}
              {aiGitRun.finalReport && (
                <pre className="overflow-x-auto rounded bg-[#131314] p-2.5 font-mono text-[11px] text-slate-300 whitespace-pre-wrap">
                  {aiGitRun.finalReport}
                </pre>
              )}
            </div>
          )}

          {/* Repo Controls Row */}
          <div className="flex flex-wrap items-center justify-between gap-3 rounded-xl border border-[#2E3033] bg-[#1E1F20] p-4">
            <div className="flex flex-wrap items-center gap-3">
              <select
                aria-label="Select local Git repository"
                value={selectedProjectId}
                onChange={(e) => onSelectProject(e.target.value)}
                className="min-h-[38px] rounded-lg border border-[#3C4043] bg-[#131314] px-3 py-1.5 text-xs font-medium text-white"
              >
                {projects.map((p) => (
                  <option key={p.id} value={p.id}>
                    {p.name}
                  </option>
                ))}
              </select>

              {overview?.status.isRepo && (
                <div className="flex items-center gap-2">
                  <GitBranch className="h-4 w-4 text-blue-400" />
                  <select
                    aria-label="Active Git branch"
                    value={overview.branches.current}
                    onChange={(e) => handleBranchAction('checkout', e.target.value)}
                    className="min-h-[38px] rounded-lg border border-[#3C4043] bg-[#131314] px-2.5 py-1.5 font-mono text-xs text-white"
                  >
                    {overview.branches.branches.map((b) => (
                      <option key={b} value={b}>
                        {b}
                      </option>
                    ))}
                  </select>
                </div>
              )}

              <div className="flex items-center gap-1.5">
                <input
                  type="text"
                  value={newBranchName}
                  onChange={(e) => setNewBranchName(e.target.value)}
                  placeholder="new-branch-name"
                  aria-label="New branch name"
                  className="w-36 rounded-lg border border-[#3C4043] bg-[#131314] px-2.5 py-1.5 font-mono text-xs text-white"
                />
                <button
                  type="button"
                  onClick={() => handleBranchAction('create', newBranchName)}
                  disabled={!newBranchName.trim()}
                  className="inline-flex min-h-[36px] items-center gap-1 rounded-lg bg-slate-800 px-3 py-1.5 text-xs font-medium text-white hover:bg-slate-700 disabled:opacity-40"
                >
                  <Plus className="h-3.5 w-3.5" />
                  <span>Branch</span>
                </button>
              </div>
            </div>

            <div className="flex flex-wrap items-center gap-2">
              <button
                type="button"
                onClick={() => handleSync('fetch')}
                className="inline-flex min-h-[36px] items-center gap-1 rounded-lg border border-[#3C4043] px-3 py-1.5 text-xs text-slate-200 hover:bg-slate-800"
              >
                <RefreshCw className="h-3.5 w-3.5" />
                <span>Fetch</span>
              </button>
              <button
                type="button"
                onClick={() => handleSync('pull')}
                className="inline-flex min-h-[36px] items-center gap-1 rounded-lg border border-[#3C4043] px-3 py-1.5 text-xs text-slate-200 hover:bg-slate-800"
              >
                <GitMerge className="h-3.5 w-3.5" />
                <span>Pull</span>
              </button>
              <button
                type="button"
                onClick={() => handleSync('stash')}
                className="inline-flex min-h-[36px] items-center gap-1 rounded-lg border border-[#3C4043] px-3 py-1.5 text-xs text-slate-200 hover:bg-slate-800"
              >
                <Archive className="h-3.5 w-3.5" />
                <span>Stash</span>
              </button>
              <button
                type="button"
                onClick={handleInjectApkWorkflow}
                className="inline-flex min-h-[36px] items-center gap-1.5 rounded-lg border border-[#3C4043] bg-[#1E1F20] px-3 py-1.5 text-xs font-medium text-[#8AB4F8] hover:bg-[#282A2C] whitespace-nowrap"
              >
                <Smartphone className="h-3.5 w-3.5" />
                <span>Add APK Workflow</span>
              </button>
              <button
                type="button"
                onClick={() => handleSync('push', false)}
                className="inline-flex min-h-[36px] items-center gap-1.5 rounded-lg bg-[#1A73E8] px-3.5 py-1.5 text-xs font-medium text-white hover:bg-[#1B66C9]"
              >
                <Upload className="h-3.5 w-3.5" />
                <span>Push</span>
              </button>
            </div>
          </div>

          {gitOutput && (
            <pre className="overflow-x-auto rounded-xl border border-[#2E3033] bg-[#0E0F11] p-3.5 font-mono text-xs text-slate-300 whitespace-pre-wrap">
              {gitOutput}
            </pre>
          )}

          {/* Changed Files + Diff Viewer + Commit */}
          <div className="grid grid-cols-1 gap-6 lg:grid-cols-12">
            <div className="space-y-4 lg:col-span-5">
              <div className="rounded-xl border border-[#2E3033] bg-[#1E1F20] p-4 space-y-3">
                <div className="flex items-center justify-between">
                  <h2 className="text-sm font-semibold text-white">Working Tree Changes</h2>
                  <span className="font-mono text-xs text-slate-400 tabular-nums">
                    {overview?.status.files.length ?? 0} changed
                  </span>
                </div>

                {!overview?.status.files.length ? (
                  <p className="text-xs text-slate-400">Working tree clean on branch {overview?.status.branch || 'main'}.</p>
                ) : (
                  <div className="space-y-1.5">
                    {overview.status.files.map((f) => (
                      <div
                        key={f.path}
                        className="flex items-center justify-between gap-2 rounded-lg border border-[#2E3033] bg-[#18191B] px-3 py-2 text-xs"
                      >
                        <div className="min-w-0">
                          <p className="truncate font-mono text-slate-200">{f.path}</p>
                          <p className="font-mono text-[11px] text-slate-500">
                            {f.conflicted
                              ? 'CONFLICT'
                              : f.staged
                                ? 'Staged'
                                : f.untracked
                                  ? 'Untracked'
                                  : 'Modified'}
                          </p>
                        </div>
                        <button
                          type="button"
                          onClick={() => handleStageToggle(f.path, f.staged)}
                          className="shrink-0 rounded bg-slate-800 px-2.5 py-1 text-[11px] text-slate-200 hover:bg-slate-700"
                        >
                          {f.staged ? 'Unstage' : 'Stage'}
                        </button>
                      </div>
                    ))}
                  </div>
                )}

                <form onSubmit={handleCommit} className="space-y-2 border-t border-[#2E3033] pt-3">
                  <textarea
                    rows={2}
                    value={commitMsg}
                    onChange={(e) => setCommitMsg(e.target.value)}
                    placeholder="Commit message (e.g. feat: add offline GGUF verification)"
                    aria-label="Git commit message"
                    className="w-full resize-none rounded-lg border border-[#3C4043] bg-[#131314] p-2.5 text-xs text-white"
                  />
                  <button
                    type="submit"
                    disabled={!commitMsg.trim()}
                    className="inline-flex min-h-[38px] w-full items-center justify-center gap-1.5 rounded-lg bg-[#1A73E8] px-4 py-2 text-xs font-medium text-white hover:bg-[#1B66C9] disabled:opacity-40"
                  >
                    <GitCommitHorizontal className="h-4 w-4" />
                    <span>Stage All & Commit</span>
                  </button>
                </form>
              </div>

              {/* Commit History */}
              <div className="rounded-xl border border-[#2E3033] bg-[#1E1F20] p-4 space-y-3">
                <h2 className="text-sm font-semibold text-white">Recent Commits</h2>
                <div className="space-y-2">
                  {(overview?.log ?? []).slice(0, 8).map((c) => (
                    <div key={c.hash} className="border-b border-[#2E3033]/70 pb-2 text-xs last:border-0 last:pb-0">
                      <p className="font-medium text-slate-200">{c.message}</p>
                      <p className="mt-0.5 font-mono text-[11px] text-slate-500">
                        {c.shortHash} · {c.author} · {new Date(c.date).toLocaleDateString()}
                      </p>
                    </div>
                  ))}
                </div>
              </div>
            </div>

            {/* Diff Viewer */}
            <div className="rounded-xl border border-[#2E3033] bg-[#1E1F20] p-4 lg:col-span-7">
              <div className="mb-3 flex items-center justify-between">
                <h2 className="text-sm font-semibold text-white">Unified Diff Viewer</h2>
                <button
                  type="button"
                  onClick={() => onOpenProject(selectedProjectId)}
                  className="text-xs font-medium text-blue-400 hover:text-blue-300"
                >
                  Edit in IDE
                </button>
              </div>
              {overview?.unstagedDiff || overview?.stagedDiff ? (
                <pre className="max-h-[480px] overflow-auto rounded-lg bg-[#0E0F11] p-4 font-mono text-xs leading-5">
                  {(overview.stagedDiff || overview.unstagedDiff).split('\n').map((line, i) => (
                    <div
                      key={i}
                      className={
                        line.startsWith('+') && !line.startsWith('+++')
                          ? 'bg-emerald-500/10 text-emerald-300'
                          : line.startsWith('-') && !line.startsWith('---')
                            ? 'bg-red-500/10 text-red-300'
                            : line.startsWith('@@')
                              ? 'text-blue-400'
                              : 'text-slate-400'
                      }
                    >
                      {line}
                    </div>
                  ))}
                </pre>
              ) : (
                <div className="rounded-lg bg-[#0E0F11] p-4 text-xs leading-relaxed text-slate-500">
                  No active diffs on this branch. Edit any file in Projects to inspect exact line-by-line additions and deletions before committing.
                </div>
              )}
            </div>
          </div>
        </div>
      )}

      {/* TAB 2: GITHUB REPOSITORIES & CLONE */}
      {tab === 'repos' && (
        <div className="space-y-6">
          {/* Direct Clone by URL */}
          <div className="rounded-xl border border-[#2E3033] bg-[#1E1F20] p-4 space-y-3">
            <h2 className="text-sm font-semibold text-white">Clone Any GitHub Repository</h2>
            <div className="flex flex-col gap-2 sm:flex-row">
              <input
                type="url"
                value={cloneUrl}
                onChange={(e) => setCloneUrl(e.target.value)}
                placeholder="https://github.com/owner/repository"
                aria-label="GitHub repository URL to clone"
                className="flex-1 rounded-lg border border-[#3C4043] bg-[#131314] px-3 py-2 font-mono text-xs text-white"
              />
              <button
                type="button"
                disabled={cloneBusy || !cloneUrl.trim()}
                onClick={() => handleCloneRepo(cloneUrl)}
                className="min-h-[40px] rounded-lg bg-[#1A73E8] px-4 py-2 text-xs font-medium text-white hover:bg-[#1B66C9] disabled:opacity-40 whitespace-nowrap"
              >
                {cloneBusy ? 'Cloning...' : 'Clone into Workspace'}
              </button>
            </div>
          </div>

          <div className="grid grid-cols-1 gap-6 lg:grid-cols-2">
            {/* Search Public GitHub Repos */}
            <div className="rounded-xl border border-[#2E3033] bg-[#1E1F20] p-4 space-y-3">
              <h2 className="text-sm font-semibold text-white">Search GitHub Repositories</h2>
              <form onSubmit={handleSearchRepos} className="flex gap-2">
                <input
                  type="text"
                  value={repoSearchQuery}
                  onChange={(e) => setRepoSearchQuery(e.target.value)}
                  placeholder="e.g. llama.cpp, jgit, jetpack compose"
                  aria-label="Search GitHub repositories"
                  className="flex-1 rounded-lg border border-[#3C4043] bg-[#131314] px-3 py-2 text-xs text-white"
                />
                <button
                  type="submit"
                  className="inline-flex min-h-[38px] items-center gap-1 rounded-lg bg-slate-800 px-3.5 py-2 text-xs text-white hover:bg-slate-700"
                >
                  <Search className="h-3.5 w-3.5" />
                  <span>Search</span>
                </button>
              </form>

              <div className="max-h-80 space-y-2 overflow-y-auto">
                {searchResults.map((repo) => (
                  <div
                    key={repo.id}
                    className="rounded-lg border border-[#2E3033] bg-[#18191B] p-3 text-xs space-y-1.5"
                  >
                    <div className="flex items-center justify-between gap-2">
                      <a
                        href={repo.html_url}
                        target="_blank"
                        rel="noreferrer"
                        className="inline-flex items-center gap-1 font-semibold text-blue-400 hover:underline"
                      >
                        <span>{repo.full_name}</span>
                        <ExternalLink className="h-3 w-3" />
                      </a>
                      <span className="font-mono text-slate-400 tabular-nums">
                        {repo.stargazers_count.toLocaleString()} stars
                      </span>
                    </div>
                    <p className="text-slate-400">{repo.description || 'No description'}</p>
                    <div className="flex items-center gap-2 pt-1">
                      <button
                        type="button"
                        onClick={() => handleCloneRepo(repo.html_url)}
                        className="rounded bg-[#1A73E8]/20 px-2.5 py-1 font-medium text-blue-300 hover:bg-[#1A73E8]/30"
                      >
                        Clone
                      </button>
                      <button
                        type="button"
                        onClick={() => handleBrowseRemote(repo.full_name)}
                        className="rounded bg-slate-800 px-2.5 py-1 text-slate-300 hover:text-white"
                      >
                        Browse Files
                      </button>
                    </div>
                  </div>
                ))}
              </div>
            </div>

            {/* Personal & Private Repos */}
            <div className="rounded-xl border border-[#2E3033] bg-[#1E1F20] p-4 space-y-3">
              <h2 className="text-sm font-semibold text-white">Your Personal & Private Repositories</h2>
              {!status?.githubConnected ? (
                <p className="text-xs text-slate-400">
                  Sign in with GitHub above to view your personal & private repositories and create new repos.
                </p>
              ) : (
                <>
                  <form onSubmit={handleCreateRemoteRepo} className="flex flex-wrap items-center gap-2">
                    <input
                      type="text"
                      value={newRepoName}
                      onChange={(e) => setNewRepoName(e.target.value)}
                      placeholder="New repository name"
                      className="flex-1 rounded-lg border border-[#3C4043] bg-[#131314] px-3 py-1.5 text-xs text-white"
                    />
                    <label className="inline-flex items-center gap-1.5 text-xs text-slate-300">
                      <input
                        type="checkbox"
                        checked={newRepoPrivate}
                        onChange={(e) => setNewRepoPrivate(e.target.checked)}
                      />
                      Private
                    </label>
                    <button
                      type="submit"
                      className="rounded-lg bg-[#1A73E8] px-3 py-1.5 text-xs font-medium text-white"
                    >
                      Create
                    </button>
                  </form>

                  <div className="max-h-72 space-y-2 overflow-y-auto">
                    {personalRepos.map((repo) => (
                      <div
                        key={repo.id}
                        className="flex items-center justify-between gap-2 rounded-lg border border-[#2E3033] bg-[#18191B] p-3 text-xs"
                      >
                        <div className="min-w-0">
                          <p className="truncate font-medium text-white">
                            {repo.full_name}{' '}
                            <span className="font-mono text-slate-500">
                              · {repo.private ? 'Private' : 'Public'}
                            </span>
                          </p>
                          <p className="truncate text-slate-400">{repo.description || repo.language || 'Repository'}</p>
                        </div>
                        <div className="flex shrink-0 items-center gap-1.5">
                          <button
                            type="button"
                            onClick={() => handleCloneRepo(repo.html_url)}
                            className="rounded bg-[#1A73E8]/20 px-2.5 py-1 text-blue-300"
                          >
                            Clone
                          </button>
                          <button
                            type="button"
                            onClick={() => handleBrowseRemote(repo.full_name)}
                            className="rounded bg-slate-800 px-2.5 py-1 text-slate-300"
                          >
                            Browse
                          </button>
                        </div>
                      </div>
                    ))}
                  </div>
                </>
              )}
            </div>
          </div>

          {/* Remote File Browser */}
          {browsingRepo && (
            <div className="rounded-xl border border-[#2E3033] bg-[#1E1F20] p-4 space-y-3">
              <div className="flex items-center justify-between">
                <h3 className="text-sm font-semibold text-white">Remote Browser: {browsingRepo}</h3>
                <button
                  type="button"
                  onClick={() => handleBrowseRemote(browsingRepo, '')}
                  className="text-xs text-blue-400"
                >
                  Root
                </button>
              </div>
              <div className="grid grid-cols-1 gap-4 lg:grid-cols-12">
                <div className="max-h-64 space-y-1 overflow-y-auto lg:col-span-4">
                  {remoteContents.map((item) => (
                    <button
                      key={item.path}
                      type="button"
                      onClick={() => handleBrowseRemote(browsingRepo, item.path)}
                      className="block w-full truncate rounded px-2.5 py-1.5 text-left font-mono text-xs text-slate-300 hover:bg-slate-800"
                    >
                      {item.type === 'dir' ? `${item.name}/` : item.name}
                    </button>
                  ))}
                </div>
                <pre className="max-h-64 overflow-auto rounded-lg bg-[#0E0F11] p-3 font-mono text-xs text-slate-200 lg:col-span-8">
                  {remoteFilePreview
                    ? `// ${remoteFilePreview.path}\n${remoteFilePreview.content}`
                    : 'Click any file on the left to inspect its remote source code.'}
                </pre>
              </div>
            </div>
          )}
        </div>
      )}

      {/* TAB 3: PULL REQUESTS */}
      {tab === 'prs' && (
        <div className="space-y-6">
          <form
            onSubmit={handleLoadPullRequests}
            className="flex flex-col gap-2 rounded-xl border border-[#2E3033] bg-[#1E1F20] p-4 sm:flex-row"
          >
            <input
              type="text"
              value={prRepoSlug}
              onChange={(e) => setPrRepoSlug(e.target.value)}
              placeholder="owner/repository (e.g. octocat/Hello-World)"
              aria-label="Repository owner slash name for pull requests"
              className="flex-1 rounded-lg border border-[#3C4043] bg-[#131314] px-3 py-2 font-mono text-xs text-white"
            />
            <button
              type="submit"
              className="min-h-[40px] rounded-lg bg-[#1A73E8] px-4 py-2 text-xs font-medium text-white hover:bg-[#1B66C9]"
            >
              Load Pull Requests
            </button>
          </form>

          <div className="grid grid-cols-1 gap-6 lg:grid-cols-12">
            <div className="space-y-3 rounded-xl border border-[#2E3033] bg-[#1E1F20] p-4 lg:col-span-7">
              <h2 className="text-sm font-semibold text-white">Pull Requests</h2>
              {pullRequests.length === 0 ? (
                <p className="text-xs text-slate-400">Enter a GitHub repository above to view open and closed Pull Requests.</p>
              ) : (
                pullRequests.map((pr) => (
                  <div
                    key={pr.number}
                    className="rounded-lg border border-[#2E3033] bg-[#18191B] p-3 text-xs space-y-1"
                  >
                    <div className="flex items-center justify-between">
                      <a
                        href={pr.html_url}
                        target="_blank"
                        rel="noreferrer"
                        className="font-semibold text-blue-400 hover:underline"
                      >
                        #{pr.number} {pr.title}
                      </a>
                      <span className={pr.state === 'open' ? 'text-emerald-400' : 'text-slate-500'}>
                        {pr.state}
                      </span>
                    </div>
                    <p className="font-mono text-[11px] text-slate-400">
                      {pr.head.ref} → {pr.base.ref} · by @{pr.user.login}
                    </p>
                  </div>
                ))
              )}
            </div>

            <form
              onSubmit={handleCreatePR}
              className="space-y-3 rounded-xl border border-[#2E3033] bg-[#1E1F20] p-4 lg:col-span-5"
            >
              <div className="flex items-center gap-2">
                <GitPullRequest className="h-4 w-4 text-blue-400" />
                <h2 className="text-sm font-semibold text-white">Create Pull Request</h2>
              </div>
              <input
                type="text"
                value={prTitle}
                onChange={(e) => setPrTitle(e.target.value)}
                placeholder="Pull Request title"
                className="w-full rounded-lg border border-[#3C4043] bg-[#131314] px-3 py-2 text-xs text-white"
              />
              <div className="grid grid-cols-2 gap-2">
                <input
                  type="text"
                  value={prHead}
                  onChange={(e) => setPrHead(e.target.value)}
                  placeholder="Head branch (feature-ui)"
                  className="rounded-lg border border-[#3C4043] bg-[#131314] px-3 py-2 font-mono text-xs text-white"
                />
                <input
                  type="text"
                  value={prBase}
                  onChange={(e) => setPrBase(e.target.value)}
                  placeholder="Base branch (main)"
                  className="rounded-lg border border-[#3C4043] bg-[#131314] px-3 py-2 font-mono text-xs text-white"
                />
              </div>
              <textarea
                rows={3}
                value={prBody}
                onChange={(e) => setPrBody(e.target.value)}
                placeholder="Summary of verified changes..."
                className="w-full rounded-lg border border-[#3C4043] bg-[#131314] p-2.5 text-xs text-white"
              />
              <button
                type="submit"
                disabled={!status?.githubConnected || !prTitle.trim() || !prHead.trim()}
                className="min-h-[40px] w-full rounded-lg bg-[#1A73E8] px-4 py-2 text-xs font-medium text-white hover:bg-[#1B66C9] disabled:opacity-40"
              >
                {status?.githubConnected ? 'Open Pull Request' : 'Sign in with GitHub First'}
              </button>
            </form>
          </div>
        </div>
      )}

      {/* Explicit Push Permission Confirmation Modal */}
      {confirmPushModal && (
        <div className="fixed inset-0 z-50 flex items-center justify-center bg-black/70 p-4">
          <div className="w-full max-w-md space-y-4 rounded-xl border border-amber-500/40 bg-[#1E1F20] p-5">
            <div className="flex items-center gap-2 text-amber-300">
              <ShieldAlert className="h-5 w-5" />
              <h3 className="text-base font-semibold text-white">Confirm Push to GitHub</h3>
            </div>
            <p className="text-xs leading-relaxed text-slate-300">
              DEVX AI will fetch origin first and push commits from branch{' '}
              <span className="font-mono text-white">{overview?.branches.current || 'main'}</span> without force-pushing.
            </p>
            <div className="flex justify-end gap-2">
              <button
                type="button"
                onClick={() => setConfirmPushModal(false)}
                className="rounded-lg border border-[#3C4043] px-3.5 py-2 text-xs text-slate-300"
              >
                Cancel
              </button>
              <button
                type="button"
                onClick={() => handleSync('push', true)}
                className="inline-flex items-center gap-1.5 rounded-lg bg-[#1A73E8] px-4 py-2 text-xs font-medium text-white"
              >
                <Check className="h-3.5 w-3.5" />
                <span>Approve & Push</span>
              </button>
            </div>
          </div>
        </div>
      )}
    </div>
  );
}
