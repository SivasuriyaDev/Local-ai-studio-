import crypto from 'node:crypto';
import type { GitHubProfile, GitHubPullRequest, GitHubRepo } from '../src/types';

export interface GitHubSessionData {
  accessToken: string;
  authMode: 'oauth' | 'pat';
  profile: GitHubProfile;
  createdAt: number;
}

const sessions = new Map<string, GitHubSessionData>();
const pendingStates = new Map<string, { sessionId: string; createdAt: number }>();

const GITHUB_API = 'https://api.github.com';

export function isGitHubOAuthConfigured(): boolean {
  return Boolean(process.env.GITHUB_CLIENT_ID && process.env.GITHUB_CLIENT_SECRET);
}

export function createOAuthState(sessionId: string): string {
  const state = crypto.randomBytes(24).toString('hex');
  pendingStates.set(state, { sessionId, createdAt: Date.now() });
  // Prune states older than 15 minutes
  const cutoff = Date.now() - 15 * 60 * 1000;
  for (const [k, v] of pendingStates.entries()) {
    if (v.createdAt < cutoff) pendingStates.delete(k);
  }
  return state;
}

export function consumeOAuthState(state: string): string | null {
  const record = pendingStates.get(state);
  if (!record) return null;
  pendingStates.delete(state);
  return record.sessionId;
}

export function getGitHubSession(sessionId: string | undefined): GitHubSessionData | null {
  if (!sessionId) return null;
  return sessions.get(sessionId) ?? null;
}

export function setGitHubSession(sessionId: string, data: GitHubSessionData): void {
  sessions.set(sessionId, data);
}

export function clearGitHubSession(sessionId: string | undefined): void {
  if (!sessionId) return;
  sessions.delete(sessionId);
}

export async function githubApiRequest<T>(
  endpoint: string,
  accessToken: string | null,
  options: { method?: string; body?: unknown } = {},
): Promise<{ data: T; scopes: string[] }> {
  const headers: Record<string, string> = {
    Accept: 'application/vnd.github+json',
    'User-Agent': 'DEVX-AI-Workspace',
    'X-GitHub-Api-Version': '2022-11-28',
  };
  if (accessToken) {
    headers.Authorization = `Bearer ${accessToken}`;
  }
  if (options.body !== undefined) {
    headers['Content-Type'] = 'application/json';
  }

  const res = await fetch(`${GITHUB_API}${endpoint}`, {
    method: options.method ?? 'GET',
    headers,
    body: options.body !== undefined ? JSON.stringify(options.body) : undefined,
  });

  const scopesHeader = res.headers.get('x-oauth-scopes') ?? '';
  const scopes = scopesHeader
    .split(',')
    .map((s) => s.trim())
    .filter(Boolean);

  const text = await res.text();
  let parsed: unknown = null;
  try {
    parsed = text ? JSON.parse(text) : null;
  } catch {
    parsed = { message: text };
  }

  if (!res.ok) {
    const errMsg =
      (parsed as { message?: string } | null)?.message || `GitHub API error (HTTP ${res.status})`;
    throw new Error(errMsg);
  }

  return { data: parsed as T, scopes };
}

export async function fetchGitHubProfile(
  accessToken: string,
  authMode: 'oauth' | 'pat',
): Promise<GitHubProfile> {
  const { data, scopes } = await githubApiRequest<Record<string, unknown>>('/user', accessToken);
  return {
    login: String(data.login ?? ''),
    name: data.name ? String(data.name) : null,
    email: data.email ? String(data.email) : null,
    avatar_url: String(data.avatar_url ?? ''),
    html_url: String(data.html_url ?? ''),
    public_repos: Number(data.public_repos ?? 0),
    total_private_repos:
      typeof data.total_private_repos === 'number' ? data.total_private_repos : undefined,
    authMode,
    scopes,
  };
}

export async function exchangeGitHubOAuthCode(
  code: string,
  redirectUri: string,
): Promise<string> {
  const clientId = process.env.GITHUB_CLIENT_ID;
  const clientSecret = process.env.GITHUB_CLIENT_SECRET;
  if (!clientId || !clientSecret) {
    throw new Error('GITHUB_CLIENT_ID and GITHUB_CLIENT_SECRET are not configured on the server.');
  }

  const res = await fetch('https://github.com/login/oauth/access_token', {
    method: 'POST',
    headers: {
      Accept: 'application/json',
      'Content-Type': 'application/json',
    },
    body: JSON.stringify({
      client_id: clientId,
      client_secret: clientSecret,
      code,
      redirect_uri: redirectUri,
    }),
  });

  const payload = (await res.json()) as { access_token?: string; error_description?: string; error?: string };
  if (!res.ok || !payload.access_token) {
    throw new Error(payload.error_description || payload.error || 'OAuth token exchange failed.');
  }
  return payload.access_token;
}

export async function listUserRepos(accessToken: string): Promise<GitHubRepo[]> {
  const { data } = await githubApiRequest<GitHubRepo[]>(
    '/user/repos?sort=updated&per_page=50&affiliation=owner,collaborator,organization_member',
    accessToken,
  );
  return data;
}

export async function searchGitHubRepos(
  query: string,
  accessToken: string | null,
): Promise<GitHubRepo[]> {
  const q = encodeURIComponent(query.trim());
  const { data } = await githubApiRequest<{ items: GitHubRepo[] }>(
    `/search/repositories?q=${q}&sort=stars&per_page=15`,
    accessToken,
  );
  return data.items ?? [];
}

export async function listRepoPullRequests(
  owner: string,
  repo: string,
  accessToken: string | null,
): Promise<GitHubPullRequest[]> {
  const { data } = await githubApiRequest<GitHubPullRequest[]>(
    `/repos/${encodeURIComponent(owner)}/${encodeURIComponent(repo)}/pulls?state=all&per_page=25`,
    accessToken,
  );
  return data;
}
