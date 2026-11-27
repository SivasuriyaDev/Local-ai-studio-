import {
  ArrowRight,
  Cpu,
  Download,
  FolderCode,
  GitBranch,
  MessageSquarePlus,
  Play,
  ShieldCheck,
} from 'lucide-react';
import type { ActiveModelState } from '../lib/localLlm';
import type { AgentRun, NavSection, ProjectSummary, SystemStatus } from '../types';

interface HomeViewProps {
  status: SystemStatus | null;
  modelState: ActiveModelState;
  projects: ProjectSummary[];
  agentRuns: AgentRun[];
  onNavigate: (section: NavSection) => void;
  onOpenProject: (projectId: string) => void;
  onStartNewChat: () => void;
}

export function HomeView({
  status,
  modelState,
  projects,
  agentRuns,
  onNavigate,
  onOpenProject,
  onStartNewChat,
}: HomeViewProps) {
  const ramTotal = status?.androidTargetRamMb ?? 6144;
  const androidOsBaselineMb = 2150;
  const modelRamMb = modelState.loaded ? modelState.estimatedRamMb : 0;
  const projectedUsageMb = androidOsBaselineMb + modelRamMb;
  const ramPct = Math.min(100, Math.round((projectedUsageMb / ramTotal) * 100));
  const hostRamPct =
    status && status.totalRamMb > 0 ? Math.round((status.usedRamMb / status.totalRamMb) * 100) : 0;

  const latestRun = agentRuns[0] ?? null;
  const completedSteps = latestRun
    ? latestRun.steps.filter((s) => s.status === 'completed').length
    : 0;

  return (
    <div className="mx-auto max-w-6xl space-y-8 p-4 pb-24 sm:p-6 lg:p-8 lg:pb-10">
      {/* Primary Command Header */}
      <section className="flex flex-col gap-6 border-b border-[#2E3033]/80 pb-8 xl:flex-row xl:items-end xl:justify-between">
        <div className="max-w-xl space-y-2">
          <p className="text-xs font-medium text-slate-400">
            Local-first software engineering workspace · Android 6GB RAM profile
          </p>
          <h1 className="text-2xl font-semibold tracking-tight text-white sm:text-3xl">
            DEVX AI Command Center
          </h1>
          <p className="text-sm leading-relaxed text-slate-400">
            Run offline quantized GGUF models, orchestrate autonomous development tasks, and manage
            real Git repositories and GitHub Pull Requests without paid subscriptions or mandatory API keys.
          </p>
        </div>

        <div className="flex flex-wrap items-center gap-2.5 xl:shrink-0 xl:flex-nowrap">
          <button
            type="button"
            onClick={onStartNewChat}
            className="inline-flex min-h-[44px] items-center gap-2 rounded-lg bg-[#1A73E8] px-4 py-2 text-sm font-medium text-white transition-colors hover:bg-[#1B66C9] whitespace-nowrap shrink-0"
          >
            <MessageSquarePlus className="h-4 w-4" />
            <span>New Conversation</span>
          </button>
          <button
            type="button"
            onClick={() => onNavigate('projects')}
            className="inline-flex min-h-[44px] items-center gap-2 rounded-lg border border-[#3C4043] bg-[#1E1F20] px-4 py-2 text-sm font-medium text-slate-200 transition-colors hover:border-slate-600 hover:text-white whitespace-nowrap shrink-0"
          >
            <FolderCode className="h-4 w-4" />
            <span>Continue Project</span>
          </button>
          <button
            type="button"
            onClick={() => onNavigate('github')}
            className="inline-flex min-h-[44px] items-center gap-2 rounded-lg border border-[#3C4043] bg-[#1E1F20] px-4 py-2 text-sm font-medium text-slate-200 transition-colors hover:border-slate-600 hover:text-white whitespace-nowrap shrink-0"
          >
            <GitBranch className="h-4 w-4" />
            <span>Open GitHub Repository</span>
          </button>
        </div>
      </section>

      {/* Hardware, Model & Security Overview Strip */}
      <section className="grid grid-cols-1 gap-4 md:grid-cols-3">
        <div className="rounded-xl border border-[#2E3033] bg-[#1E1F20] p-5">
          <div className="flex items-center justify-between">
            <span className="text-xs font-medium text-slate-400">Local AI Model Engine</span>
            <Cpu className="h-4 w-4 text-slate-500" />
          </div>
          <p className="mt-3 text-base font-semibold text-white">
            {modelState.loaded ? modelState.modelName : 'No Model Loaded'}
          </p>
          <p className="mt-1 text-xs text-slate-400">
            {modelState.loaded
              ? modelState.statusMessage
              : 'Inference stays disabled until a verified GGUF model or local server is loaded.'}
          </p>
          <button
            type="button"
            onClick={() => onNavigate('models')}
            className="mt-4 inline-flex items-center gap-1.5 text-xs font-medium text-blue-400 transition-colors hover:text-blue-300"
          >
            <span>{modelState.loaded ? 'Manage Model & Context' : 'Load a GGUF Model'}</span>
            <ArrowRight className="h-3.5 w-3.5" />
          </button>
        </div>

        <div className="rounded-xl border border-[#2E3033] bg-[#1E1F20] p-5">
          <div className="flex items-center justify-between">
            <span className="text-xs font-medium text-slate-400">6GB Android RAM Budget</span>
            <span className="font-mono text-xs tabular-nums text-slate-300">
              {projectedUsageMb} / {ramTotal} MB
            </span>
          </div>
          <div className="mt-3 h-2 w-full overflow-hidden rounded-full bg-slate-800">
            <div
              className={`h-full transition-all duration-300 ${
                ramPct > 85 ? 'bg-red-500' : ramPct > 70 ? 'bg-amber-500' : 'bg-blue-500'
              }`}
              style={{ width: `${ramPct}%` }}
            />
          </div>
          <div className="mt-3 flex items-center justify-between text-xs text-slate-400 font-mono tabular-nums">
            <span>Model: {modelRamMb} MB</span>
            <span>Host: {hostRamPct}% used</span>
          </div>
          <p className="mt-2 text-xs text-slate-400">
            Single shared model architecture prevents OOM across all 8 agent roles.
          </p>
        </div>

        <div className="rounded-xl border border-[#2E3033] bg-[#1E1F20] p-5">
          <div className="flex items-center justify-between">
            <span className="text-xs font-medium text-slate-400">GitHub & Permission Layer</span>
            <ShieldCheck className="h-4 w-4 text-slate-500" />
          </div>
          <p className="mt-3 text-base font-semibold text-white">
            {status?.githubConnected && status.githubUser
              ? `@${status.githubUser.login}`
              : 'GitHub Not Connected'}
          </p>
          <p className="mt-1 text-xs text-slate-400">
            {status?.offlineMode
              ? 'Offline Airgap active · Outbound network blocked'
              : 'Permission gates active · Tokens isolated on server'}
          </p>
          <div className="mt-4 flex items-center gap-4 text-xs">
            <button
              type="button"
              onClick={() => onNavigate('github')}
              className="inline-flex items-center gap-1 font-medium text-blue-400 hover:text-blue-300"
            >
              <span>{status?.githubConnected ? 'Open Repositories' : 'Connect GitHub'}</span>
              <ArrowRight className="h-3.5 w-3.5" />
            </button>
            <button
              type="button"
              onClick={() => onNavigate('settings')}
              className="text-slate-400 hover:text-slate-200"
            >
              Permissions
            </button>
          </div>
        </div>
      </section>

      {/* Main Two-Column Grid: Recent Projects + Autonomous Agent Activity */}
      <section className="grid grid-cols-1 gap-6 lg:grid-cols-12">
        {/* Recent Projects */}
        <div className="rounded-xl border border-[#2E3033] bg-[#1E1F20] lg:col-span-7">
          <div className="flex items-center justify-between border-b border-[#2E3033] px-5 py-4">
            <div>
              <h2 className="text-sm font-semibold text-white">Recent Workspace Projects</h2>
              <p className="text-xs text-slate-400">
                {projects.length} local {projects.length === 1 ? 'repository' : 'repositories'} with real Git tracking and ZIP export
              </p>
            </div>
            <button
              type="button"
              onClick={() => onNavigate('projects')}
              className="text-xs font-medium text-blue-400 hover:text-blue-300 whitespace-nowrap shrink-0"
            >
              View All
            </button>
          </div>

          <div className="divide-y divide-[#2E3033]">
            {projects.length === 0 ? (
              <div className="p-6 text-center text-sm text-slate-400">
                No workspace projects found yet. Create or clone a project to begin.
              </div>
            ) : (
              projects.slice(0, 5).map((project) => (
                <div
                  key={project.id}
                  className="flex flex-col gap-3 px-5 py-4 transition-colors hover:bg-[#282A2C] sm:flex-row sm:items-center sm:justify-between"
                >
                  <div className="min-w-0 space-y-1">
                    <div className="flex items-center gap-2">
                      <button
                        type="button"
                        onClick={() => onOpenProject(project.id)}
                        className="truncate text-left text-sm font-medium text-white hover:text-blue-400"
                      >
                        {project.name}
                      </button>
                    </div>
                    <p className="truncate text-xs text-slate-400">{project.description}</p>
                    <div className="flex flex-wrap items-center gap-2 text-xs text-slate-500 font-mono tabular-nums">
                      <span>{project.target}</span>
                      <span aria-hidden="true">·</span>
                      <span>{project.fileCount} files</span>
                      {project.branch && (
                        <>
                          <span aria-hidden="true">·</span>
                          <span>branch {project.branch}</span>
                        </>
                      )}
                    </div>
                  </div>

                  <div className="flex items-center gap-2 shrink-0">
                    <a
                      href={`/api/projects/${encodeURIComponent(project.id)}/export.zip`}
                      aria-label={`Export ${project.name} as ZIP`}
                      className="inline-flex min-h-[38px] items-center gap-1.5 rounded-lg border border-[#3C4043] px-3 py-1.5 text-xs font-medium text-slate-300 transition-colors hover:border-slate-600 hover:text-white"
                    >
                      <Download className="h-3.5 w-3.5" />
                      <span>ZIP</span>
                    </a>
                    <button
                      type="button"
                      onClick={() => onOpenProject(project.id)}
                      className="inline-flex min-h-[38px] items-center gap-1.5 rounded-lg bg-slate-800 px-3 py-1.5 text-xs font-medium text-white transition-colors hover:bg-slate-700"
                    >
                      <span>Open IDE</span>
                    </button>
                  </div>
                </div>
              ))
            )}
          </div>
        </div>

        {/* Live Agent Activity Panel */}
        <div className="rounded-xl border border-[#2E3033] bg-[#1E1F20] lg:col-span-5">
          <div className="flex items-center justify-between border-b border-[#2E3033] px-5 py-4">
            <div>
              <h2 className="text-sm font-semibold text-white">Autonomous Agent Activity</h2>
              <p className="text-xs text-slate-400">
                10-step orchestration across 8 specialized engineering roles
              </p>
            </div>
            <button
              type="button"
              onClick={() => onNavigate('projects')}
              className="inline-flex items-center gap-1 text-xs font-medium text-blue-400 hover:text-blue-300 whitespace-nowrap shrink-0"
            >
              <Play className="h-3.5 w-3.5" />
              <span>Run Task</span>
            </button>
          </div>

          <div className="p-5">
            {!latestRun ? (
              <div className="space-y-4">
                <p className="text-sm text-slate-400">
                  No autonomous runs executed yet. Try instructing DEVX AI to scaffold a project,
                  inspect bugs, or run natural-language Git commands.
                </p>
                <div className="space-y-2 border-t border-[#2E3033] pt-4 text-xs text-slate-400">
                  <p className="font-medium text-slate-300">Example autonomous instructions:</p>
                  <p className="font-mono text-slate-400">
                    “Create a professional video editing application.”
                  </p>
                  <p className="font-mono text-slate-400">
                    “Create a new branch called feature-ui.”
                  </p>
                  <p className="font-mono text-slate-400">
                    “Show me all changed files.”
                  </p>
                </div>
              </div>
            ) : (
              <div className="space-y-4">
                <div className="space-y-1">
                  <div className="flex items-center justify-between text-xs text-slate-400">
                    <span className="font-mono uppercase">{latestRun.status.replace('_', ' ')}</span>
                    <span className="font-mono tabular-nums">{completedSteps} / 10 steps</span>
                  </div>
                  <p className="text-sm font-medium text-white">{latestRun.prompt}</p>
                </div>

                <div className="h-1.5 w-full overflow-hidden rounded-full bg-slate-800">
                  <div
                    className={`h-full ${
                      latestRun.status === 'failed'
                        ? 'bg-red-500'
                        : latestRun.status === 'awaiting_approval'
                          ? 'bg-amber-500'
                          : 'bg-emerald-500'
                    }`}
                    style={{ width: `${(completedSteps / 10) * 100}%` }}
                  />
                </div>

                <ol className="space-y-2 text-xs">
                  {latestRun.steps.slice(0, 6).map((step) => (
                    <li key={step.index} className="flex items-start justify-between gap-3">
                      <div className="min-w-0">
                        <span className="font-mono text-slate-500">{step.index}. </span>
                        <span className="text-slate-200">{step.title}</span>
                        <span className="ml-1.5 text-slate-500">· {step.role}</span>
                      </div>
                      <span
                        className={`shrink-0 font-mono ${
                          step.status === 'completed'
                            ? 'text-emerald-400'
                            : step.status === 'awaiting_approval'
                              ? 'text-amber-400'
                              : step.status === 'failed'
                                ? 'text-red-400'
                                : 'text-slate-500'
                        }`}
                      >
                        {step.status.replace('_', ' ')}
                      </span>
                    </li>
                  ))}
                </ol>
              </div>
            )}
          </div>
        </div>
      </section>
    </div>
  );
}
