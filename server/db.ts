import fs from 'node:fs';
import path from 'node:path';
import { DatabaseSync } from 'node:sqlite';
import type {
  AgentRun,
  AuditLogEntry,
  ChatMessage,
  ChatSession,
  FileVersion,
  KnowledgeEntry,
  PermissionSettings,
} from '../src/types';

const DATA_DIR = path.resolve(process.cwd(), 'data');
const DB_PATH = path.join(DATA_DIR, 'devx.db');

fs.mkdirSync(DATA_DIR, { recursive: true });

export const db = new DatabaseSync(DB_PATH);

db.exec(`
  PRAGMA journal_mode = WAL;
  PRAGMA foreign_keys = ON;

  CREATE TABLE IF NOT EXISTS chat_sessions (
    id TEXT PRIMARY KEY,
    title TEXT NOT NULL,
    language TEXT NOT NULL DEFAULT 'en',
    model_id TEXT,
    created_at TEXT NOT NULL,
    updated_at TEXT NOT NULL
  );

  CREATE TABLE IF NOT EXISTS chat_messages (
    id TEXT PRIMARY KEY,
    session_id TEXT NOT NULL,
    role TEXT NOT NULL,
    content TEXT NOT NULL,
    attachments_json TEXT,
    rag_sources_json TEXT,
    model_used TEXT,
    created_at TEXT NOT NULL,
    FOREIGN KEY (session_id) REFERENCES chat_sessions(id) ON DELETE CASCADE
  );

  CREATE TABLE IF NOT EXISTS knowledge_entries (
    id TEXT PRIMARY KEY,
    title TEXT NOT NULL,
    category TEXT NOT NULL,
    project_id TEXT,
    content TEXT NOT NULL,
    source_url TEXT,
    created_at TEXT NOT NULL,
    updated_at TEXT NOT NULL
  );

  CREATE TABLE IF NOT EXISTS file_versions (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    project_id TEXT NOT NULL,
    file_path TEXT NOT NULL,
    content TEXT NOT NULL,
    summary TEXT NOT NULL,
    created_at TEXT NOT NULL
  );

  CREATE TABLE IF NOT EXISTS agent_runs (
    id TEXT PRIMARY KEY,
    prompt TEXT NOT NULL,
    project_id TEXT,
    intent TEXT NOT NULL,
    status TEXT NOT NULL,
    steps_json TEXT NOT NULL,
    final_report TEXT,
    meta_json TEXT,
    created_at TEXT NOT NULL
  );

  CREATE TABLE IF NOT EXISTS audit_log (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    action TEXT NOT NULL,
    category TEXT NOT NULL,
    detail TEXT NOT NULL,
    outcome TEXT NOT NULL,
    created_at TEXT NOT NULL
  );

  CREATE TABLE IF NOT EXISTS settings (
    key TEXT PRIMARY KEY,
    value_json TEXT NOT NULL
  );
`);

try {
  db.exec(`ALTER TABLE agent_runs ADD COLUMN meta_json TEXT`);
} catch {
  // Column already exists on upgraded databases.
}

const DEFAULT_PERMISSIONS: PermissionSettings = {
  offlineMode: false,
  askBeforeExternalDownload: true,
  askBeforeInstallDeps: true,
  askBeforePrivateRepo: true,
  askBeforeGitPush: true,
  askBeforeDeleteFiles: true,
  askBeforeDestructiveTerminal: true,
  askBeforeConfigModify: true,
};

export function seedInitialKnowledge(): void {
  const countRow = db.prepare('SELECT COUNT(*) as count FROM knowledge_entries').get() as {
    count: number;
  };
  if (countRow.count > 0) return;

  const now = new Date().toISOString();
  const insert = db.prepare(`
    INSERT INTO knowledge_entries (id, title, category, project_id, content, source_url, created_at, updated_at)
    VALUES (?, ?, ?, ?, ?, ?, ?, ?)
  `);

  const seeds: Array<
    [string, string, KnowledgeEntry['category'], string | null, string, string | null, string, string]
  > = [
    [
      'kb-android-6gb-memory',
      '6GB RAM Android Local Inference Budget',
      'architecture',
      'devx-ai-android',
      'Target device has 6GB physical RAM (~2.2GB reserved by Android OS & UI). Keep loaded GGUF model footprint under 2.6GB by using Q4_K_M quantized 0.5B-1.5B models (e.g., Qwen2.5-Coder-1.5B-Q4_K_M at ~1.12GB weights + ~200MB KV cache). Never load two LLMs concurrently; share one LlamaBridge singleton across Architect, Developer, Debugger, Tester, and Reviewer agents.',
      null,
      now,
      now,
    ],
    [
      'kb-github-security',
      'GitHub OAuth2 PKCE & Token Isolation Policy',
      'decision',
      'devx-ai-android',
      'Store GitHub OAuth2 access tokens in Android Keystore via EncryptedSharedPreferences on Android and server-side session memory in web workspace. Never log access tokens, never serialize credentials into SQLite history, and never inject tokens into LLM prompts. Require explicit user confirmation before git push, branch deletion, or destructive repository operations.',
      'https://docs.github.com/en/apps/oauth-apps',
      now,
      now,
    ],
    [
      'kb-jgit-android-merge',
      'JGit & Git Non-Fast-Forward Recovery Strategy',
      'error_solution',
      'devx-ai-android',
      'When git push fails with non-fast-forward rejection: always fetch origin first, inspect diverged commits, preserve uncommitted changes via git stash, run merge or rebase with conflict marker detection, and present visual conflict resolution before committing. Never force-push by default.',
      'https://eclipse.dev/jgit/',
      now,
      now,
    ],
    [
      'kb-llama-cpp-jni',
      'llama.cpp Android NDK ARM64 Compilation Notes',
      'documentation',
      'devx-ai-android',
      'Build llama.cpp for Android arm64-v8a with CMake flags -DGGML_OPENMP=OFF -DLLAMA_CURL=OFF -DCMAKE_BUILD_TYPE=Release and enable ARM NEON dotprod acceleration. Map GGUF files using mmap where storage permits to reduce heap spikes during model initialization.',
      'https://github.com/ggerganov/llama.cpp',
      now,
      now,
    ],
  ];

  for (const row of seeds) {
    insert.run(...row);
  }
}

export function getPermissionSettings(): PermissionSettings {
  const row = db.prepare('SELECT value_json FROM settings WHERE key = ?').get('permissions') as
    | { value_json: string }
    | undefined;
  if (!row) return { ...DEFAULT_PERMISSIONS };
  try {
    return { ...DEFAULT_PERMISSIONS, ...JSON.parse(row.value_json) };
  } catch {
    return { ...DEFAULT_PERMISSIONS };
  }
}

export function savePermissionSettings(next: Partial<PermissionSettings>): PermissionSettings {
  const merged = { ...getPermissionSettings(), ...next };
  db.prepare(
    `INSERT INTO settings (key, value_json) VALUES (?, ?)
     ON CONFLICT(key) DO UPDATE SET value_json = excluded.value_json`,
  ).run('permissions', JSON.stringify(merged));
  return merged;
}

export function logAudit(
  action: string,
  category: AuditLogEntry['category'],
  detail: string,
  outcome: AuditLogEntry['outcome'],
): void {
  db.prepare(
    `INSERT INTO audit_log (action, category, detail, outcome, created_at)
     VALUES (?, ?, ?, ?, ?)`,
  ).run(action, category, detail.slice(0, 500), outcome, new Date().toISOString());
}

export function listAuditLogs(limit = 50): AuditLogEntry[] {
  const rows = db
    .prepare(
      `SELECT id, action, category, detail, outcome, created_at as createdAt
       FROM audit_log ORDER BY id DESC LIMIT ?`,
    )
    .all(limit) as unknown as AuditLogEntry[];
  return rows;
}

// --- Chat Sessions & Messages ---

export function listChatSessions(): ChatSession[] {
  return db
    .prepare(
      `SELECT s.id, s.title, s.language, s.model_id as modelId, s.created_at as createdAt,
              s.updated_at as updatedAt,
              (SELECT COUNT(*) FROM chat_messages m WHERE m.session_id = s.id) as messageCount
       FROM chat_sessions s
       ORDER BY s.updated_at DESC`,
    )
    .all() as unknown as ChatSession[];
}

export function createChatSession(id: string, title: string, language: 'en' | 'ta'): ChatSession {
  const now = new Date().toISOString();
  db.prepare(
    `INSERT INTO chat_sessions (id, title, language, model_id, created_at, updated_at)
     VALUES (?, ?, ?, NULL, ?, ?)`,
  ).run(id, title, language, now, now);
  return { id, title, language, modelId: null, createdAt: now, updatedAt: now, messageCount: 0 };
}

export function deleteChatSession(id: string): void {
  db.prepare('DELETE FROM chat_sessions WHERE id = ?').run(id);
}

export function listChatMessages(sessionId: string): ChatMessage[] {
  const rows = db
    .prepare(
      `SELECT id, session_id as sessionId, role, content, attachments_json, rag_sources_json,
              model_used as modelUsed, created_at as createdAt
       FROM chat_messages WHERE session_id = ? ORDER BY created_at ASC`,
    )
    .all(sessionId) as Array<Record<string, unknown>>;

  return rows.map((r) => ({
    id: String(r.id),
    sessionId: String(r.sessionId),
    role: r.role as ChatMessage['role'],
    content: String(r.content),
    attachments: r.attachments_json ? JSON.parse(String(r.attachments_json)) : undefined,
    ragSources: r.rag_sources_json ? JSON.parse(String(r.rag_sources_json)) : undefined,
    modelUsed: r.modelUsed ? String(r.modelUsed) : null,
    createdAt: String(r.createdAt),
  }));
}

export function insertChatMessage(msg: ChatMessage): void {
  db.prepare(
    `INSERT INTO chat_messages (id, session_id, role, content, attachments_json, rag_sources_json, model_used, created_at)
     VALUES (?, ?, ?, ?, ?, ?, ?, ?)`,
  ).run(
    msg.id,
    msg.sessionId,
    msg.role,
    msg.content,
    msg.attachments ? JSON.stringify(msg.attachments) : null,
    msg.ragSources ? JSON.stringify(msg.ragSources) : null,
    msg.modelUsed ?? null,
    msg.createdAt,
  );
  db.prepare('UPDATE chat_sessions SET updated_at = ?, model_id = COALESCE(?, model_id) WHERE id = ?').run(
    msg.createdAt,
    msg.modelUsed ?? null,
    msg.sessionId,
  );
}

// --- Knowledge Base ---

export function listKnowledgeEntries(category?: string): KnowledgeEntry[] {
  if (category && category !== 'all') {
    return db
      .prepare(
        `SELECT id, title, category, project_id as projectId, content, source_url as sourceUrl,
                created_at as createdAt, updated_at as updatedAt
         FROM knowledge_entries WHERE category = ? ORDER BY updated_at DESC`,
      )
      .all(category) as unknown as KnowledgeEntry[];
  }
  return db
    .prepare(
      `SELECT id, title, category, project_id as projectId, content, source_url as sourceUrl,
              created_at as createdAt, updated_at as updatedAt
       FROM knowledge_entries ORDER BY updated_at DESC`,
    )
    .all() as unknown as KnowledgeEntry[];
}

export function upsertKnowledgeEntry(entry: KnowledgeEntry): void {
  db.prepare(
    `INSERT INTO knowledge_entries (id, title, category, project_id, content, source_url, created_at, updated_at)
     VALUES (?, ?, ?, ?, ?, ?, ?, ?)
     ON CONFLICT(id) DO UPDATE SET
       title = excluded.title,
       category = excluded.category,
       project_id = excluded.project_id,
       content = excluded.content,
       source_url = excluded.source_url,
       updated_at = excluded.updated_at`,
  ).run(
    entry.id,
    entry.title,
    entry.category,
    entry.projectId,
    entry.content,
    entry.sourceUrl,
    entry.createdAt,
    entry.updatedAt,
  );
}

export function deleteKnowledgeEntry(id: string): void {
  db.prepare('DELETE FROM knowledge_entries WHERE id = ?').run(id);
}

// --- File Version History & Rollback ---

export function recordFileVersion(
  projectId: string,
  filePath: string,
  content: string,
  summary: string,
): void {
  db.prepare(
    `INSERT INTO file_versions (project_id, file_path, content, summary, created_at)
     VALUES (?, ?, ?, ?, ?)`,
  ).run(projectId, filePath, content, summary, new Date().toISOString());
}

export function listFileVersions(projectId: string, filePath?: string): FileVersion[] {
  if (filePath) {
    return db
      .prepare(
        `SELECT id, project_id as projectId, file_path as filePath, content, summary, created_at as createdAt
         FROM file_versions WHERE project_id = ? AND file_path = ? ORDER BY id DESC LIMIT 30`,
      )
      .all(projectId, filePath) as unknown as FileVersion[];
  }
  return db
    .prepare(
      `SELECT id, project_id as projectId, file_path as filePath, content, summary, created_at as createdAt
       FROM file_versions WHERE project_id = ? ORDER BY id DESC LIMIT 40`,
    )
    .all(projectId) as unknown as FileVersion[];
}

export function getFileVersionById(id: number): FileVersion | null {
  const row = db
    .prepare(
      `SELECT id, project_id as projectId, file_path as filePath, content, summary, created_at as createdAt
       FROM file_versions WHERE id = ?`,
    )
    .get(id) as unknown as FileVersion | undefined;
  return row ?? null;
}

// --- Agent Runs ---

function parseAgentMeta(raw: unknown): Pick<AgentRun, 'thoughtSummary' | 'changedFiles' | 'executions'> {
  if (!raw) return {};
  try {
    const parsed = JSON.parse(String(raw)) as Pick<
      AgentRun,
      'thoughtSummary' | 'changedFiles' | 'executions'
    >;
    return {
      thoughtSummary: parsed.thoughtSummary ?? null,
      changedFiles: Array.isArray(parsed.changedFiles) ? parsed.changedFiles : undefined,
      executions: Array.isArray(parsed.executions) ? parsed.executions : undefined,
    };
  } catch {
    return {};
  }
}

export function saveAgentRun(run: AgentRun): void {
  const metaJson = JSON.stringify({
    thoughtSummary: run.thoughtSummary ?? null,
    changedFiles: run.changedFiles ?? [],
    executions: run.executions ?? [],
  });
  db.prepare(
    `INSERT INTO agent_runs (id, prompt, project_id, intent, status, steps_json, final_report, meta_json, created_at)
     VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
     ON CONFLICT(id) DO UPDATE SET
       project_id = excluded.project_id,
       status = excluded.status,
       steps_json = excluded.steps_json,
       final_report = excluded.final_report,
       meta_json = excluded.meta_json`,
  ).run(
    run.id,
    run.prompt,
    run.projectId,
    run.intent,
    run.status,
    JSON.stringify(run.steps),
    run.finalReport,
    metaJson,
    run.createdAt,
  );
}

export function listAgentRuns(limit = 20): AgentRun[] {
  const rows = db
    .prepare(
      `SELECT id, prompt, project_id as projectId, intent, status, steps_json, final_report as finalReport, meta_json as metaJson, created_at as createdAt
       FROM agent_runs ORDER BY created_at DESC LIMIT ?`,
    )
    .all(limit) as Array<Record<string, unknown>>;

  return rows.map((r) => ({
    id: String(r.id),
    prompt: String(r.prompt),
    projectId: r.projectId ? String(r.projectId) : null,
    intent: r.intent as AgentRun['intent'],
    status: r.status as AgentRun['status'],
    steps: JSON.parse(String(r.steps_json)),
    finalReport: r.finalReport ? String(r.finalReport) : null,
    ...parseAgentMeta(r.metaJson),
    createdAt: String(r.createdAt),
  }));
}

export function getAgentRunById(id: string): AgentRun | null {
  const r = db
    .prepare(
      `SELECT id, prompt, project_id as projectId, intent, status, steps_json, final_report as finalReport, meta_json as metaJson, created_at as createdAt
       FROM agent_runs WHERE id = ?`,
    )
    .get(id) as Record<string, unknown> | undefined;
  if (!r) return null;
  return {
    id: String(r.id),
    prompt: String(r.prompt),
    projectId: r.projectId ? String(r.projectId) : null,
    intent: r.intent as AgentRun['intent'],
    status: r.status as AgentRun['status'],
    steps: JSON.parse(String(r.steps_json)),
    finalReport: r.finalReport ? String(r.finalReport) : null,
    ...parseAgentMeta(r.metaJson),
    createdAt: String(r.createdAt),
  };
}
