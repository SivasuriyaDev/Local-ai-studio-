import { Download, ShieldCheck, WifiOff } from 'lucide-react';
import { useEffect, useState } from 'react';
import { apiFetch } from '../lib/api';
import type { AuditLogEntry, PermissionSettings } from '../types';

interface SettingsViewProps {
  onRefreshSystem: () => Promise<void>;
  onOpenAndroidDoc: (projectId: string) => void;
}

const PERMISSION_ROWS: Array<{
  key: keyof PermissionSettings;
  label: string;
  description: string;
}> = [
  {
    key: 'offlineMode',
    label: 'Strict Offline Airgap Mode',
    description:
      'Blocks all outbound network calls (model downloads, online research, remote Git sync). Local chat, RAG, and IDE remain fully active.',
  },
  {
    key: 'askBeforeExternalDownload',
    label: 'Ask before downloading external models or files',
    description: 'Require explicit approval before fetching GGUF weights or remote repositories.',
  },
  {
    key: 'askBeforeInstallDeps',
    label: 'Ask before installing dependencies',
    description: 'Prompt before executing package installation commands inside project workspaces.',
  },
  {
    key: 'askBeforePrivateRepo',
    label: 'Ask before accessing private GitHub repositories',
    description: 'Enforce least-privilege scopes and explicit user consent on private repo operations.',
  },
  {
    key: 'askBeforeGitPush',
    label: 'Ask before pushing changes to GitHub',
    description: 'Show target branch and prevent silent remote overwrites or force pushes.',
  },
  {
    key: 'askBeforeDeleteFiles',
    label: 'Ask before deleting files',
    description: 'Require confirmation and store a pre-delete recovery snapshot in SQLite.',
  },
  {
    key: 'askBeforeDestructiveTerminal',
    label: 'Ask before running destructive terminal commands',
    description: 'Gate rm, git reset --hard, git clean, and force operations behind a confirmation dialog.',
  },
  {
    key: 'askBeforeConfigModify',
    label: 'Ask before modifying critical build configurations',
    description: 'Protect Gradle manifests, AndroidManifest.xml, and package manifests.',
  },
];

export function SettingsView({ onRefreshSystem, onOpenAndroidDoc }: SettingsViewProps) {
  const [settings, setSettings] = useState<PermissionSettings | null>(null);
  const [auditLogs, setAuditLogs] = useState<AuditLogEntry[]>([]);
  const [savingKey, setSavingKey] = useState<string | null>(null);

  const loadData = async () => {
    const [s, logs] = await Promise.all([
      apiFetch<PermissionSettings>('/api/settings'),
      apiFetch<AuditLogEntry[]>('/api/audit'),
    ]);
    setSettings(s);
    setAuditLogs(logs);
  };

  useEffect(() => {
    loadData().catch(() => undefined);
  }, []);

  const handleToggle = async (key: keyof PermissionSettings) => {
    if (!settings) return;
    setSavingKey(key);
    try {
      const updated = await apiFetch<PermissionSettings>('/api/settings', {
        method: 'PUT',
        body: JSON.stringify({ [key]: !settings[key] }),
      });
      setSettings(updated);
      await onRefreshSystem();
      const logs = await apiFetch<AuditLogEntry[]>('/api/audit');
      setAuditLogs(logs);
    } finally {
      setSavingKey(null);
    }
  };

  return (
    <div className="mx-auto max-w-6xl space-y-6 p-4 pb-24 sm:p-6 lg:p-8 lg:pb-10">
      <div className="space-y-1">
        <h1 className="text-xl font-semibold text-white">Security, Permissions & Android Deliverables</h1>
        <p className="text-xs text-slate-400">
          Configure DEVX AI&apos;s permission layer, offline airgap controls, and export the complete Android Studio Kotlin/Compose/llama.cpp project.
        </p>
      </div>

      {/* Android Project Export Card */}
      <section className="flex flex-col gap-4 rounded-xl border border-[#2E3033] bg-[#1E1F20] p-5 sm:flex-row sm:items-center sm:justify-between">
        <div className="space-y-1">
          <h2 className="text-sm font-semibold text-white">DEVX AI Android Studio Source Package</h2>
          <p className="text-xs text-slate-400">
            Includes Gradle Kotlin DSL, Jetpack Compose Material 3 UI, llama.cpp ARM64 JNI bridge,
            Room SQLite, JGit engine, GitHub OAuth2 PKCE + Android Keystore, unit tests, and build documentation.
          </p>
        </div>
        <div className="flex flex-wrap items-center gap-2 shrink-0">
          <button
            type="button"
            onClick={() => onOpenAndroidDoc('devx-ai-android')}
            className="min-h-[40px] rounded-lg border border-[#3C4043] px-3.5 py-2 text-xs font-medium text-slate-200 hover:border-slate-600 hover:text-white"
          >
            Inspect Source & Docs
          </button>
          <a
            href="/api/projects/devx-ai-android/export.zip"
            className="inline-flex min-h-[40px] items-center gap-1.5 rounded-lg bg-[#1A73E8] px-4 py-2 text-xs font-medium text-white hover:bg-[#1B66C9]"
          >
            <Download className="h-4 w-4" />
            <span>Download Android ZIP</span>
          </a>
        </div>
      </section>

      {/* Permission Layer Toggles */}
      <section className="rounded-xl border border-[#2E3033] bg-[#1E1F20]">
        <div className="flex items-center gap-2 border-b border-[#2E3033] px-5 py-4">
          <ShieldCheck className="h-4 w-4 text-blue-400" />
          <h2 className="text-sm font-semibold text-white">Permission & Network Controls</h2>
        </div>

        <div className="divide-y divide-slate-800/80">
          {PERMISSION_ROWS.map((row) => {
            const checked = settings ? settings[row.key] : true;
            return (
              <div
                key={row.key}
                className="flex items-center justify-between gap-4 px-5 py-4"
              >
                <div className="space-y-0.5">
                  <div className="flex items-center gap-2">
                    {row.key === 'offlineMode' && <WifiOff className="h-3.5 w-3.5 text-amber-400" />}
                    <span className="text-sm font-medium text-slate-100">{row.label}</span>
                  </div>
                  <p className="text-xs text-slate-400">{row.description}</p>
                </div>

                <button
                  type="button"
                  role="switch"
                  aria-checked={checked}
                  aria-label={row.label}
                  disabled={!settings || savingKey === row.key}
                  onClick={() => handleToggle(row.key)}
                  className={`relative inline-flex h-6 w-11 shrink-0 items-center rounded-full transition-colors ${
                    checked ? 'bg-[#1A73E8]' : 'bg-slate-700'
                  }`}
                >
                  <span
                    className={`inline-block h-4 w-4 transform rounded-full bg-white transition-transform ${
                      checked ? 'translate-x-6' : 'translate-x-1'
                    }`}
                  />
                </button>
              </div>
            );
          })}
        </div>
      </section>

      {/* Redacted Security Audit Log */}
      <section className="rounded-xl border border-[#2E3033] bg-[#1E1F20]">
        <div className="border-b border-[#2E3033] px-5 py-4">
          <h2 className="text-sm font-semibold text-white">Redacted Activity & Security Audit Log</h2>
          <p className="text-xs text-slate-400">
            Records workspace mutations, Git actions, and permission decisions. Access tokens are never logged.
          </p>
        </div>

        <div className="overflow-x-auto">
          <table className="w-full text-left text-xs">
            <thead className="border-b border-[#2E3033] text-slate-400">
              <tr>
                <th className="px-5 py-3 font-medium">Action</th>
                <th className="px-4 py-3 font-medium">Category</th>
                <th className="px-4 py-3 font-medium">Detail</th>
                <th className="px-4 py-3 font-medium">Outcome</th>
                <th className="px-5 py-3 text-right font-medium">Time</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-slate-800/70">
              {auditLogs.length === 0 ? (
                <tr>
                  <td colSpan={5} className="px-5 py-6 text-center text-slate-500">
                    No audit entries recorded yet.
                  </td>
                </tr>
              ) : (
                auditLogs.slice(0, 20).map((log) => (
                  <tr key={log.id} className="hover:bg-[#282A2C]">
                    <td className="px-5 py-2.5 font-medium text-slate-200">{log.action}</td>
                    <td className="px-4 py-2.5 font-mono text-slate-400">{log.category}</td>
                    <td className="max-w-xs truncate px-4 py-2.5 font-mono text-slate-400">{log.detail}</td>
                    <td
                      className={`px-4 py-2.5 font-mono ${
                        log.outcome === 'error' || log.outcome === 'denied'
                          ? 'text-amber-400'
                          : 'text-emerald-400'
                      }`}
                    >
                      {log.outcome}
                    </td>
                    <td className="px-5 py-2.5 text-right font-mono tabular-nums text-slate-500">
                      {new Date(log.createdAt).toLocaleTimeString()}
                    </td>
                  </tr>
                ))
              )}
            </tbody>
          </table>
        </div>
      </section>
    </div>
  );
}
