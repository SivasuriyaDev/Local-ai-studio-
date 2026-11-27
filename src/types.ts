export type NavSection =
  | 'home'
  | 'chat'
  | 'projects'
  | 'github'
  | 'models'
  | 'knowledge'
  | 'terminal'
  | 'settings';

export type AgentRole =
  | 'Architect Agent'
  | 'Developer Agent'
  | 'Debugger Agent'
  | 'Tester Agent'
  | 'UI Designer Agent'
  | 'Code Reviewer Agent'
  | 'Research Agent'
  | 'Build Agent';

export interface SystemStatus {
  totalRamMb: number;
  usedRamMb: number;
  freeRamMb: number;
  androidTargetRamMb: number;
  projectCount: number;
  knowledgeCount: number;
  chatSessionCount: number;
  offlineMode: boolean;
  githubOAuthConfigured: boolean;
  githubConnected: boolean;
  githubUser: GitHubProfile | null;
  appUrl: string;
}

export interface GitHubProfile {
  login: string;
  name: string | null;
  email: string | null;
  avatar_url: string;
  html_url: string;
  public_repos: number;
  total_private_repos?: number;
  authMode: 'oauth' | 'pat';
  scopes: string[];
}

export interface GitHubRepo {
  id: number;
  name: string;
  full_name: string;
  private: boolean;
  description: string | null;
  html_url: string;
  clone_url: string;
  default_branch: string;
  language: string | null;
  stargazers_count: number;
  updated_at: string;
  size: number;
  license?: { spdx_id?: string; name?: string } | null;
  owner: { login: string; avatar_url: string };
}

export interface GitHubPullRequest {
  number: number;
  title: string;
  body: string | null;
  state: 'open' | 'closed';
  html_url: string;
  user: { login: string; avatar_url: string };
  head: { ref: string; sha: string };
  base: { ref: string; sha: string };
  created_at: string;
  updated_at: string;
  mergeable_state?: string;
}

export interface ChatSession {
  id: string;
  title: string;
  language: 'en' | 'ta';
  modelId: string | null;
  createdAt: string;
  updatedAt: string;
  messageCount?: number;
}

export interface ChatMessage {
  id: string;
  sessionId: string;
  role: 'user' | 'assistant' | 'system';
  content: string;
  attachments?: ChatAttachment[];
  ragSources?: string[];
  modelUsed?: string | null;
  createdAt: string;
}

export interface ChatAttachment {
  name: string;
  type: string;
  size: number;
  extractedText: string;
}

export interface ProjectSummary {
  id: string;
  name: string;
  target: ProjectTarget;
  description: string;
  hasGit: boolean;
  branch: string | null;
  fileCount: number;
  updatedAt: string;
}

export type ProjectTarget =
  | 'android'
  | 'web'
  | 'website'
  | 'python'
  | 'kotlin'
  | 'java'
  | 'cpp'
  | 'javascript'
  | 'linux'
  | 'windows';

export interface FileNode {
  name: string;
  path: string;
  type: 'file' | 'directory';
  size?: number;
  children?: FileNode[];
}

export interface FileVersion {
  id: number;
  projectId: string;
  filePath: string;
  content: string;
  summary: string;
  createdAt: string;
}

export interface GitFileStatus {
  path: string;
  indexStatus: string;
  workingStatus: string;
  staged: boolean;
  unstaged: boolean;
  untracked: boolean;
  conflicted: boolean;
}

export interface GitStatusReport {
  isRepo: boolean;
  branch: string;
  ahead: number;
  behind: number;
  remoteUrl: string | null;
  files: GitFileStatus[];
  clean: boolean;
}

export interface GitCommitEntry {
  hash: string;
  shortHash: string;
  author: string;
  date: string;
  message: string;
}

export interface KnowledgeEntry {
  id: string;
  title: string;
  category:
    | 'architecture'
    | 'decision'
    | 'error_solution'
    | 'documentation'
    | 'preference'
    | 'project';
  projectId: string | null;
  content: string;
  sourceUrl: string | null;
  createdAt: string;
  updatedAt: string;
}

export interface RagMatch {
  entry: KnowledgeEntry;
  score: number;
  matchedTerms: string[];
  excerpt: string;
}

export interface ResearchResult {
  id: string;
  source: 'GitHub' | 'npm' | 'PyPI' | 'Hugging Face';
  name: string;
  url: string;
  description: string;
  license: string;
  downloadSize: string;
  compatibility: string;
  securityWarning: string | null;
  starsOrDownloads?: string;
}

export interface GgufModelCatalogItem {
  id: string;
  name: string;
  family: string;
  parameters: string;
  quantization: string;
  sizeMb: number;
  estimatedRamMb: number;
  contextLength: number;
  license: string;
  hfRepo: string;
  hfFile: string;
  downloadUrl: string;
  ramTier6Gb: 'Recommended' | 'Balanced' | 'Tight';
  languages: string[];
  description: string;
}

export interface GgufHeaderInfo {
  valid: boolean;
  error?: string;
  magic: string;
  version: number;
  tensorCount: number;
  metadataKvCount: number;
  fileSizeBytes: number;
  estimatedRamMb: number;
  compatible6Gb: boolean;
  compatibilityNote: string;
}

export interface LocalModelConfig {
  contextLength: number;
  temperature: number;
  topP: number;
  maxTokens: number;
  threads: number;
  localEndpointUrl: string;
}

export interface PermissionSettings {
  offlineMode: boolean;
  askBeforeExternalDownload: boolean;
  askBeforeInstallDeps: boolean;
  askBeforePrivateRepo: boolean;
  askBeforeGitPush: boolean;
  askBeforeDeleteFiles: boolean;
  askBeforeDestructiveTerminal: boolean;
  askBeforeConfigModify: boolean;
}

export interface AgentStep {
  index: number;
  phase:
    | 'Understand'
    | 'Analyze'
    | 'Plan'
    | 'Identify Tools'
    | 'Execute'
    | 'Inspect'
    | 'Detect Errors'
    | 'Correct'
    | 'Verify'
    | 'Report';
  role: AgentRole;
  title: string;
  detail: string;
  toolUsed?: string;
  requiresPermission?: boolean;
  permissionReason?: string;
  status: 'pending' | 'running' | 'awaiting_approval' | 'completed' | 'failed' | 'skipped';
  output?: string;
}

export interface AgentFileChange {
  path: string;
  action: 'created' | 'edited';
  linesAdded: number;
}

export interface AgentExecutionItem {
  title: string;
  detail: string;
  status: 'done' | 'running' | 'error';
}

export interface AgentRun {
  id: string;
  prompt: string;
  projectId: string | null;
  intent: 'scaffold_project' | 'git_command' | 'analyze_fix' | 'research' | 'general_dev';
  status: 'planning' | 'awaiting_approval' | 'running' | 'completed' | 'failed';
  steps: AgentStep[];
  finalReport: string | null;
  thoughtSummary?: string | null;
  changedFiles?: AgentFileChange[];
  executions?: AgentExecutionItem[];
  createdAt: string;
}

export interface AuditLogEntry {
  id: number;
  action: string;
  category: 'permission' | 'git' | 'github' | 'filesystem' | 'terminal' | 'research' | 'model';
  detail: string;
  outcome: 'allowed' | 'denied' | 'completed' | 'error';
  createdAt: string;
}
