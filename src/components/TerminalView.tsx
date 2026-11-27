import { Play, ShieldAlert, Terminal as TerminalIcon, Trash2 } from 'lucide-react';
import { useState } from 'react';
import { apiFetch } from '../lib/api';
import type { ProjectSummary } from '../types';

interface TerminalViewProps {
  projects: ProjectSummary[];
  selectedProjectId: string;
  onSelectProject: (id: string) => void;
}

interface CommandRecord {
  id: number;
  projectId: string;
  command: string;
  exitCode: number;
  stdout: string;
  stderr: string;
  durationMs: number;
  timestamp: string;
}

const QUICK_COMMANDS = [
  'git status',
  'git log -n 5 --oneline',
  'git branch -a',
  'ls -la',
  'node -v',
  'python3 --version',
];

export function TerminalView({
  projects,
  selectedProjectId,
  onSelectProject,
}: TerminalViewProps) {
  const [command, setCommand] = useState('');
  const [history, setHistory] = useState<CommandRecord[]>([]);
  const [historyCursor, setHistoryCursor] = useState<number>(-1);
  const [viewTab, setViewTab] = useState<'terminal' | 'errors' | 'build'>('terminal');
  const [running, setRunning] = useState(false);
  const [pendingApproval, setPendingApproval] = useState<{
    command: string;
    reason: string;
  } | null>(null);

  const executeCommand = async (rawCmd: string, confirmed = false) => {
    const trimmed = rawCmd.trim();
    if (!trimmed || running) return;
    setRunning(true);
    try {
      const res = await apiFetch<{
        exitCode: number;
        stdout: string;
        stderr: string;
        durationMs: number;
      }>('/api/terminal/exec', {
        method: 'POST',
        body: JSON.stringify({
          projectId: selectedProjectId,
          command: trimmed,
          confirmed,
        }),
      });
      setHistory((prev) => [
        {
          id: Date.now(),
          projectId: selectedProjectId,
          command: trimmed,
          exitCode: res.exitCode,
          stdout: res.stdout,
          stderr: res.stderr,
          durationMs: res.durationMs,
          timestamp: new Date().toLocaleTimeString(),
        },
        ...prev,
      ]);
      setCommand('');
      setHistoryCursor(-1);
      setPendingApproval(null);
    } catch (err) {
      const e = err as Error & { requiresApproval?: boolean; destructiveReason?: string };
      if (e.requiresApproval) {
        setPendingApproval({
          command: trimmed,
          reason: e.destructiveReason || e.message,
        });
      } else {
        setHistory((prev) => [
          {
            id: Date.now(),
            projectId: selectedProjectId,
            command: trimmed,
            exitCode: 1,
            stdout: '',
            stderr: e.message,
            durationMs: 0,
            timestamp: new Date().toLocaleTimeString(),
          },
          ...prev,
        ]);
      }
    } finally {
      setRunning(false);
    }
  };

  const errorRecords = history.filter((r) => r.exitCode !== 0 || r.stderr.trim().length > 0);

  return (
    <div className="mx-auto max-w-6xl space-y-5 p-4 pb-24 sm:p-6 lg:p-8 lg:pb-10">
      <div className="flex flex-col gap-3 sm:flex-row sm:items-center sm:justify-between">
        <div>
          <h1 className="text-xl font-semibold text-white">Sandboxed Terminal & Build Console</h1>
          <p className="text-xs text-slate-400">
            Executes allowlisted non-shell commands strictly inside the selected project directory. Destructive commands require approval.
          </p>
        </div>

        <div className="flex items-center gap-2">
          <select
            aria-label="Terminal working directory project"
            value={selectedProjectId}
            onChange={(e) => onSelectProject(e.target.value)}
            className="min-h-[38px] rounded-lg border border-[#3C4043] bg-[#1E1F20] px-3 py-1.5 text-xs font-medium text-white"
          >
            {projects.map((p) => (
              <option key={p.id} value={p.id}>
                workspace/{p.name}
              </option>
            ))}
          </select>

          <button
            type="button"
            onClick={() => setHistory([])}
            aria-label="Clear terminal history"
            className="inline-flex min-h-[38px] items-center gap-1 rounded-lg border border-[#3C4043] px-3 py-1.5 text-xs text-slate-300 hover:text-white"
          >
            <Trash2 className="h-3.5 w-3.5" />
            <span>Clear</span>
          </button>
        </div>
      </div>

      {/* Sub-tabs */}
      <div className="flex items-center gap-1 rounded-lg border border-[#2E3033] bg-[#1E1F20] p-1 w-fit">
        {(
          [
            ['terminal', `Terminal (${history.length})`],
            ['errors', `Error Console (${errorRecords.length})`],
            ['build', 'Android & Desktop Build Info'],
          ] as const
        ).map(([id, label]) => (
          <button
            key={id}
            type="button"
            onClick={() => setViewTab(id)}
            className={`rounded-md px-3.5 py-2 text-xs font-medium whitespace-nowrap ${
              viewTab === id ? 'bg-[#1A73E8] text-white' : 'text-slate-400 hover:text-white'
            }`}
          >
            {label}
          </button>
        ))}
      </div>

      {viewTab === 'build' ? (
        <div className="rounded-xl border border-[#2E3033] bg-[#1E1F20] p-5 text-xs leading-relaxed text-slate-300 space-y-4">
          <h2 className="text-sm font-semibold text-white">Environment-Honest Build Targets</h2>
          <p>
            DEVX AI never assumes Android SDK, NDK, or desktop C++/Windows toolchains are installed
            automatically inside a smartphone or web container. Local commands available right now include{' '}
            <code className="text-blue-300">git</code>, <code className="text-blue-300">node</code>,{' '}
            <code className="text-blue-300">npm</code>, and <code className="text-blue-300">python3</code>.
          </p>
          <div className="grid grid-cols-1 gap-4 md:grid-cols-2">
            <div className="rounded-lg border border-[#2E3033] bg-[#131314] p-4 space-y-2">
              <h3 className="font-semibold text-white">Android Debug & Release APKs</h3>
              <p className="text-slate-400">
                Export <span className="font-mono text-slate-200">devx-ai-android.zip</span> from Projects or Settings,
                sync <span className="font-mono">third_party/llama.cpp</span>, and compile with Android Studio / Gradle:
              </p>
              <pre className="rounded bg-[#0E0F11] p-2.5 font-mono text-[11px] text-slate-200">
                ./gradlew :app:assembleDebug{'\n'}./gradlew :app:assembleRelease
              </pre>
            </div>
            <div className="rounded-lg border border-[#2E3033] bg-[#131314] p-4 space-y-2">
              <h3 className="font-semibold text-white">Python, Node & Web Targets</h3>
              <p className="text-slate-400">
                Execute scripts and unit tests directly in the Terminal tab without leaving DEVX AI:
              </p>
              <pre className="rounded bg-[#0E0F11] p-2.5 font-mono text-[11px] text-slate-200">
                python3 -m unittest discover{'\n'}node --version
              </pre>
            </div>
          </div>
        </div>
      ) : (
        <div className="space-y-4">
          {/* Command Input */}
          <form
            onSubmit={(e) => {
              e.preventDefault();
              executeCommand(command);
            }}
            className="flex flex-col gap-2 rounded-xl border border-[#2E3033] bg-[#1E1F20] p-3.5 sm:flex-row"
          >
            <div className="flex flex-1 items-center gap-2 rounded-lg border border-[#3C4043] bg-[#0E0F11] px-3">
              <TerminalIcon className="h-4 w-4 shrink-0 text-blue-400" />
              <input
                type="text"
                value={command}
                onChange={(e) => setCommand(e.target.value)}
                onKeyDown={(e) => {
                  if (e.key === 'ArrowUp' && history.length > 0) {
                    e.preventDefault();
                    const nextIdx = Math.min(history.length - 1, historyCursor + 1);
                    setHistoryCursor(nextIdx);
                    setCommand(history[nextIdx].command);
                  } else if (e.key === 'ArrowDown') {
                    e.preventDefault();
                    const nextIdx = historyCursor - 1;
                    setHistoryCursor(nextIdx);
                    setCommand(nextIdx >= 0 ? history[nextIdx].command : '');
                  }
                }}
                placeholder="Enter command (e.g. git status, ls -la, python3 --version)"
                aria-label="Sandboxed terminal command input"
                className="min-h-[40px] w-full bg-transparent font-mono text-xs text-white placeholder-slate-500 focus:outline-none"
              />
            </div>
            <button
              type="submit"
              disabled={running || !command.trim()}
              className="inline-flex min-h-[40px] items-center justify-center gap-1.5 rounded-lg bg-[#1A73E8] px-4 py-2 text-xs font-medium text-white hover:bg-[#1B66C9] disabled:opacity-40 whitespace-nowrap"
            >
              <Play className="h-3.5 w-3.5" />
              <span>{running ? 'Running...' : 'Execute'}</span>
            </button>
          </form>

          {/* Quick Command Triggers */}
          <div className="flex flex-wrap items-center gap-2">
            {QUICK_COMMANDS.map((cmd) => (
              <button
                key={cmd}
                type="button"
                onClick={() => executeCommand(cmd)}
                className="rounded-md border border-[#2E3033] bg-[#1E1F20] px-2.5 py-1.5 font-mono text-[11px] text-slate-300 hover:border-[#3C4043] hover:text-white"
              >
                {cmd}
              </button>
            ))}
          </div>

          {/* Output Feed */}
          <div className="space-y-3">
            {(viewTab === 'errors' ? errorRecords : history).length === 0 ? (
              <div className="rounded-xl border border-[#2E3033] bg-[#0E0F11] p-6 font-mono text-xs text-slate-500">
                {viewTab === 'errors'
                  ? 'No command errors recorded in this session.'
                  : 'Ready. Run a command above to inspect real Git, Node, or Python output inside the workspace.'}
              </div>
            ) : (
              (viewTab === 'errors' ? errorRecords : history).map((rec) => (
                <div
                  key={rec.id}
                  className="overflow-hidden rounded-xl border border-[#2E3033] bg-[#0E0F11] font-mono text-xs"
                >
                  <div className="flex flex-wrap items-center justify-between gap-2 border-b border-[#2E3033]/80 bg-[#1E1F20] px-3.5 py-2">
                    <span className="text-slate-200">
                      <span className="text-blue-400">{rec.projectId}$</span> {rec.command}
                    </span>
                    <span
                      className={`tabular-nums ${
                        rec.exitCode === 0 ? 'text-emerald-400' : 'text-red-400'
                      }`}
                    >
                      exit {rec.exitCode} · {rec.durationMs}ms · {rec.timestamp}
                    </span>
                  </div>
                  <div className="space-y-2 p-3.5">
                    {rec.stdout && (
                      <pre className="overflow-x-auto whitespace-pre-wrap text-slate-200">
                        {rec.stdout}
                      </pre>
                    )}
                    {rec.stderr && (
                      <pre className="overflow-x-auto whitespace-pre-wrap text-red-300">
                        {rec.stderr}
                      </pre>
                    )}
                    {!rec.stdout && !rec.stderr && (
                      <p className="text-slate-500">(No output)</p>
                    )}
                  </div>
                </div>
              ))
            )}
          </div>
        </div>
      )}

      {/* Destructive Command Confirmation Modal */}
      {pendingApproval && (
        <div className="fixed inset-0 z-50 flex items-center justify-center bg-black/70 p-4">
          <div className="w-full max-w-md space-y-4 rounded-xl border border-amber-500/40 bg-[#1E1F20] p-5">
            <div className="flex items-center gap-2 text-amber-300">
              <ShieldAlert className="h-5 w-5" />
              <h3 className="text-base font-semibold text-white">Approve Privileged Terminal Command</h3>
            </div>
            <p className="text-xs text-slate-300">{pendingApproval.reason}</p>
            <pre className="rounded bg-[#0E0F11] p-2.5 font-mono text-xs text-white">
              {pendingApproval.command}
            </pre>
            <div className="flex justify-end gap-2">
              <button
                type="button"
                onClick={() => setPendingApproval(null)}
                className="rounded-lg border border-[#3C4043] px-3.5 py-2 text-xs text-slate-300"
              >
                Cancel
              </button>
              <button
                type="button"
                onClick={() => executeCommand(pendingApproval.command, true)}
                className="rounded-lg bg-amber-600 px-4 py-2 text-xs font-medium text-white hover:bg-amber-500"
              >
                Approve & Run
              </button>
            </div>
          </div>
        </div>
      )}
    </div>
  );
}
