import {
  BookOpen,
  Cpu,
  GitBranch,
  Home,
  Layers,
  Menu,
  MessageSquare,
  Moon,
  Settings,
  Sun,
  Terminal,
  X,
} from 'lucide-react';
import { useCallback, useEffect, useState } from 'react';
import { ChatView } from './components/ChatView';
import { GitHubView } from './components/GitHubView';
import { HomeView } from './components/HomeView';
import { KnowledgeView } from './components/KnowledgeView';
import { ModelsView } from './components/ModelsView';
import { ProjectsView } from './components/ProjectsView';
import { SettingsView } from './components/SettingsView';
import { TerminalView } from './components/TerminalView';
import { apiFetch } from './lib/api';
import { type ActiveModelState, localLlmEngine } from './lib/localLlm';
import type { AgentRun, NavSection, ProjectSummary, SystemStatus } from './types';

const NAV_ITEMS: Array<{
  id: NavSection;
  label: string;
  mobileLabel: string;
  icon: typeof Home;
}> = [
  { id: 'projects', label: 'Build Studio', mobileLabel: 'Build', icon: Layers },
  { id: 'chat', label: 'AI Chat', mobileLabel: 'Chat', icon: MessageSquare },
  { id: 'github', label: 'GitHub & Git', mobileLabel: 'GitHub', icon: GitBranch },
  { id: 'home', label: 'Overview', mobileLabel: 'Home', icon: Home },
  { id: 'models', label: 'AI Models', mobileLabel: 'Models', icon: Cpu },
  { id: 'knowledge', label: 'Knowledge Base', mobileLabel: 'Memory', icon: BookOpen },
  { id: 'terminal', label: 'Terminal', mobileLabel: 'Term', icon: Terminal },
  { id: 'settings', label: 'Settings', mobileLabel: 'Settings', icon: Settings },
];

const MOBILE_PRIMARY_TABS: NavSection[] = ['projects', 'chat', 'github', 'home'];
const LAST_PROJECT_STORAGE_KEY = 'devx_last_project_id';
const THEME_STORAGE_KEY = 'devx_theme';

export default function App() {
  // Land directly in Google AI Studio Build split workspace with live Preview tab
  const [section, setSection] = useState<NavSection>('projects');
  const [mobileMenuOpen, setMobileMenuOpen] = useState(false);
  const [status, setStatus] = useState<SystemStatus | null>(null);
  const [projects, setProjects] = useState<ProjectSummary[]>([]);
  const [selectedProjectId, setSelectedProjectIdState] = useState<string>(() => {
    try {
      return localStorage.getItem(LAST_PROJECT_STORAGE_KEY) || 'devx-ai-android';
    } catch {
      return 'devx-ai-android';
    }
  });
  const [darkTheme, setDarkTheme] = useState<boolean>(() => {
    try {
      return localStorage.getItem(THEME_STORAGE_KEY) === 'dark';
    } catch {
      return false;
    }
  });
  const [agentRuns, setAgentRuns] = useState<AgentRun[]>([]);
  const [modelState, setModelState] = useState<ActiveModelState>(() => localLlmEngine.getState());

  const setSelectedProjectId = useCallback((id: string) => {
    setSelectedProjectIdState(id);
    try {
      if (id) localStorage.setItem(LAST_PROJECT_STORAGE_KEY, id);
    } catch {
      // Ignore storage quota errors
    }
  }, []);

  useEffect(() => {
    const root = document.documentElement;
    if (darkTheme) {
      root.classList.add('dark');
    } else {
      root.classList.remove('dark');
    }
    try {
      localStorage.setItem(THEME_STORAGE_KEY, darkTheme ? 'dark' : 'light');
    } catch {
      // Ignore storage quota errors
    }
  }, [darkTheme]);

  useEffect(() => {
    return localLlmEngine.subscribe(setModelState);
  }, []);

  const refreshSystem = useCallback(async () => {
    const s = await apiFetch<SystemStatus>('/api/system/status');
    setStatus(s);
  }, []);

  const refreshProjects = useCallback(async () => {
    const list = await apiFetch<ProjectSummary[]>('/api/projects');
    setProjects(list);
    setSelectedProjectIdState((cur) => {
      const next = list.some((p) => p.id === cur) ? cur : list[0]?.id ?? '';
      try {
        if (next) localStorage.setItem(LAST_PROJECT_STORAGE_KEY, next);
      } catch {
        // Ignore storage errors
      }
      return next;
    });
  }, []);

  const refreshAgentRuns = useCallback(async () => {
    const runs = await apiFetch<AgentRun[]>('/api/agent/runs');
    setAgentRuns(runs);
  }, []);

  useEffect(() => {
    refreshSystem().catch(() => undefined);
    refreshProjects().catch(() => undefined);
    refreshAgentRuns().catch(() => undefined);
  }, [refreshSystem, refreshProjects, refreshAgentRuns]);

  const handleOpenProject = (projectId: string) => {
    setSelectedProjectId(projectId);
    setSection('projects');
    setMobileMenuOpen(false);
  };

  const activeNavLabel = NAV_ITEMS.find((n) => n.id === section)?.label ?? 'Build Studio';

  return (
    <div className="flex h-screen w-full overflow-hidden bg-[#131314] text-[#E3E3E3]">
      {/* Google AI Studio Left Navigation Rail (224px) */}
      <aside className="hidden w-56 shrink-0 flex-col border-r border-[#2E3033] bg-[#18191B] lg:flex">
        <div className="flex h-13 items-center gap-2.5 border-b border-[#2E3033] px-4">
          <button
            type="button"
            onClick={() => setSection('projects')}
            className="flex items-center gap-2 text-left whitespace-nowrap"
          >
            <span className="flex h-7 w-7 items-center justify-center rounded-lg bg-[#1A73E8] font-display text-xs font-bold text-white">
              DX
            </span>
            <span className="font-display text-sm font-semibold tracking-tight text-[#E3E3E3]">
              DEVX AI Studio
            </span>
          </button>
        </div>

        <nav aria-label="Primary navigation" className="flex-1 space-y-0.5 p-2.5">
          {NAV_ITEMS.map((item) => {
            const Icon = item.icon;
            const active = section === item.id;
            return (
              <button
                key={item.id}
                type="button"
                onClick={() => setSection(item.id)}
                className={`flex min-h-[40px] w-full items-center gap-3 rounded-lg px-3 py-2 text-[13px] font-medium transition-colors whitespace-nowrap ${
                  active
                    ? 'bg-[#282A2C] text-[#8AB4F8]'
                    : 'text-[#9AA0A6] hover:bg-[#202124] hover:text-[#E3E3E3]'
                }`}
              >
                <Icon className="h-4 w-4 shrink-0" />
                <span>{item.label}</span>
              </button>
            );
          })}
        </nav>

        <div className="border-t border-[#2E3033] px-4 py-3 text-xs text-[#9AA0A6] space-y-1">
          <p className="truncate font-medium text-[#E3E3E3]">
            {modelState.loaded ? modelState.modelName : 'No local model loaded'}
          </p>
          <p className="font-mono text-[11px] text-[#757B82]">
            {status?.offlineMode ? 'Offline Airgap' : 'Local-First Runtime'}
          </p>
        </div>
      </aside>

      {/* Main Column */}
      <div className="flex min-w-0 flex-1 flex-col">
        {/* Clean Studio Top Header (52px) */}
        <header className="flex h-13 shrink-0 items-center justify-between gap-4 border-b border-[#2E3033] bg-[#131314] px-4 sm:px-5">
          <div className="flex min-w-0 items-center gap-2 text-sm">
            <span className="font-display font-semibold text-[#E3E3E3] lg:hidden whitespace-nowrap">
              DEVX AI
            </span>
            <span aria-hidden="true" className="text-[#5F6368] lg:hidden">
              /
            </span>
            <span className="truncate font-medium text-[#E3E3E3]">{activeNavLabel}</span>
            {section === 'projects' && selectedProjectId && (
              <>
                <span aria-hidden="true" className="hidden text-[#5F6368] sm:inline">
                  ·
                </span>
                <span className="hidden truncate font-mono text-xs text-[#9AA0A6] sm:inline">
                  {selectedProjectId}
                </span>
              </>
            )}
          </div>

          <div className="flex items-center gap-2 shrink-0">
            <button
              type="button"
              onClick={() => setDarkTheme((d) => !d)}
              aria-label={darkTheme ? 'Switch to Light Theme' : 'Switch to Dark Theme'}
              title={darkTheme ? 'Switch to Light Theme' : 'Switch to Dark Theme'}
              className="inline-flex min-h-[34px] items-center gap-1.5 rounded-lg border border-[#3C4043] bg-[#1E1F20] px-2.5 py-1.5 text-xs font-medium text-[#E3E3E3] transition-colors hover:bg-[#282A2C] whitespace-nowrap shrink-0"
            >
              {darkTheme ? (
                <>
                  <Sun className="h-3.5 w-3.5 text-[#8AB4F8]" />
                  <span className="hidden sm:inline">Light</span>
                </>
              ) : (
                <>
                  <Moon className="h-3.5 w-3.5 text-[#8AB4F8]" />
                  <span className="hidden sm:inline">Dark</span>
                </>
              )}
            </button>
            {section !== 'models' ? (
              <button
                type="button"
                onClick={() => setSection('models')}
                className="min-h-[34px] rounded-lg border border-[#3C4043] bg-[#1E1F20] px-3 py-1.5 text-xs font-medium text-[#E3E3E3] transition-colors hover:bg-[#282A2C] whitespace-nowrap shrink-0"
              >
                {modelState.loaded ? 'Model Ready' : 'Load GGUF Model'}
              </button>
            ) : (
              <button
                type="button"
                onClick={() => setSection('chat')}
                className="min-h-[34px] rounded-lg bg-[#1A73E8] px-3.5 py-1.5 text-xs font-medium text-white transition-colors hover:bg-[#1B66C9] whitespace-nowrap shrink-0"
              >
                Open AI Chat
              </button>
            )}
          </div>
        </header>

        {/* Active View Canvas */}
        <main className="min-h-0 flex-1 overflow-y-auto bg-[#131314]">
          {section === 'home' && (
            <HomeView
              status={status}
              modelState={modelState}
              projects={projects}
              agentRuns={agentRuns}
              onNavigate={setSection}
              onOpenProject={handleOpenProject}
              onStartNewChat={() => setSection('chat')}
            />
          )}

          {section === 'chat' && (
            <ChatView modelState={modelState} onNavigate={setSection} />
          )}

          {section === 'projects' && (
            <ProjectsView
              projects={projects}
              selectedProjectId={selectedProjectId}
              onSelectProject={setSelectedProjectId}
              onRefreshProjects={refreshProjects}
              agentRuns={agentRuns}
              onRefreshAgentRuns={refreshAgentRuns}
              modelState={modelState}
              onNavigate={setSection}
            />
          )}

          {section === 'github' && (
            <GitHubView
              status={status}
              projects={projects}
              selectedProjectId={selectedProjectId}
              onSelectProject={setSelectedProjectId}
              onRefreshSystem={refreshSystem}
              onRefreshProjects={refreshProjects}
              onOpenProject={handleOpenProject}
            />
          )}

          {section === 'models' && (
            <ModelsView
              modelState={modelState}
              offlineMode={Boolean(status?.offlineMode)}
            />
          )}

          {section === 'knowledge' && (
            <KnowledgeView
              offlineMode={Boolean(status?.offlineMode)}
              onRefreshSystem={refreshSystem}
            />
          )}

          {section === 'terminal' && (
            <TerminalView
              projects={projects}
              selectedProjectId={selectedProjectId}
              onSelectProject={setSelectedProjectId}
            />
          )}

          {section === 'settings' && (
            <SettingsView
              onRefreshSystem={refreshSystem}
              onOpenAndroidDoc={handleOpenProject}
            />
          )}
        </main>
      </div>

      {/* Mobile Bottom Navigation Bar (Compact 58px) */}
      <nav
        aria-label="Mobile navigation"
        className="fixed right-0 bottom-0 left-0 z-40 grid h-[58px] grid-cols-5 border-t border-[#2E3033] bg-[#18191B]/95 backdrop-blur-md lg:hidden"
      >
        {MOBILE_PRIMARY_TABS.map((id) => {
          const item = NAV_ITEMS.find((n) => n.id === id)!;
          const Icon = item.icon;
          const active = section === id;
          return (
            <button
              key={id}
              type="button"
              onClick={() => {
                setSection(id);
                setMobileMenuOpen(false);
              }}
              className={`flex min-h-[44px] flex-col items-center justify-center gap-0.5 text-[10px] font-medium ${
                active ? 'text-[#8AB4F8]' : 'text-[#9AA0A6]'
              }`}
            >
              <Icon className="h-5 w-5" />
              <span>{item.mobileLabel}</span>
            </button>
          );
        })}
        <button
          type="button"
          onClick={() => setMobileMenuOpen((v) => !v)}
          aria-expanded={mobileMenuOpen}
          aria-label="More navigation sections"
          className={`flex min-h-[44px] flex-col items-center justify-center gap-0.5 text-[10px] font-medium ${
            mobileMenuOpen || !MOBILE_PRIMARY_TABS.includes(section)
              ? 'text-[#8AB4F8]'
              : 'text-[#9AA0A6]'
          }`}
        >
          {mobileMenuOpen ? <X className="h-5 w-5" /> : <Menu className="h-5 w-5" />}
          <span>More</span>
        </button>
      </nav>

      {/* Mobile Slide-Up Navigation Sheet */}
      {mobileMenuOpen && (
        <div
          className="fixed inset-0 z-30 flex items-end bg-black/65 pb-[58px] lg:hidden"
          onClick={() => setMobileMenuOpen(false)}
        >
          <div
            className="w-full rounded-t-2xl border-t border-[#3C4043] bg-[#1E1F20] p-4 space-y-2"
            onClick={(e) => e.stopPropagation()}
          >
            <div className="mx-auto mb-2 h-1 w-10 rounded-full bg-[#3C4043]" />
            <div className="grid grid-cols-2 gap-2">
              {NAV_ITEMS.filter((i) => !MOBILE_PRIMARY_TABS.includes(i.id)).map((item) => {
                const Icon = item.icon;
                const active = section === item.id;
                return (
                  <button
                    key={item.id}
                    type="button"
                    onClick={() => {
                      setSection(item.id);
                      setMobileMenuOpen(false);
                    }}
                    className={`flex min-h-[48px] items-center gap-2.5 rounded-xl border px-3.5 py-2.5 text-xs font-medium ${
                      active
                        ? 'border-[#8AB4F8]/40 bg-[#282A2C] text-[#8AB4F8]'
                        : 'border-[#2E3033] bg-[#131314] text-[#E3E3E3]'
                    }`}
                  >
                    <Icon className="h-4 w-4 shrink-0" />
                    <span>{item.label}</span>
                  </button>
                );
              })}
            </div>
          </div>
        </div>
      )}
    </div>
  );
}
