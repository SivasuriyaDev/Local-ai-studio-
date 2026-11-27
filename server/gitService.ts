import { execFile } from 'node:child_process';
import fs from 'node:fs';
import path from 'node:path';
import { promisify } from 'node:util';
import type { GitCommitEntry, GitFileStatus, GitStatusReport } from '../src/types';
import {
  isValidGitBranchName,
  parseAndValidateGitHubUrl,
  redactSecrets,
  resolveSafePath,
} from './security';

const execFileAsync = promisify(execFile);

export interface GitCommandResult {
  stdout: string;
  stderr: string;
  exitCode: number;
}

export async function runGit(
  cwd: string,
  args: string[],
  extraEnv?: Record<string, string>,
): Promise<GitCommandResult> {
  try {
    const { stdout, stderr } = await execFileAsync('git', args, {
      cwd,
      timeout: 30000,
      maxBuffer: 8 * 1024 * 1024,
      env: {
        ...process.env,
        GIT_TERMINAL_PROMPT: '0',
        ...extraEnv,
      },
    });
    return {
      stdout: redactSecrets(stdout),
      stderr: redactSecrets(stderr),
      exitCode: 0,
    };
  } catch (err: unknown) {
    const e = err as { stdout?: string; stderr?: string; code?: number; message?: string };
    return {
      stdout: redactSecrets(e.stdout ?? ''),
      stderr: redactSecrets(e.stderr ?? e.message ?? 'Git command failed'),
      exitCode: typeof e.code === 'number' ? e.code : 1,
    };
  }
}

export function isGitRepo(projectDir: string): boolean {
  return fs.existsSync(path.join(projectDir, '.git'));
}

export async function getGitStatus(projectDir: string): Promise<GitStatusReport> {
  if (!isGitRepo(projectDir)) {
    return {
      isRepo: false,
      branch: '',
      ahead: 0,
      behind: 0,
      remoteUrl: null,
      files: [],
      clean: true,
    };
  }

  const [statusRes, remoteRes] = await Promise.all([
    runGit(projectDir, ['status', '--porcelain=v1', '-b']),
    runGit(projectDir, ['remote', 'get-url', 'origin']),
  ]);

  const lines = statusRes.stdout.split('\n').filter(Boolean);
  let branch = 'main';
  let ahead = 0;
  let behind = 0;
  const files: GitFileStatus[] = [];

  for (const line of lines) {
    if (line.startsWith('## ')) {
      const header = line.slice(3);
      const branchPart = header.split('...')[0].replace(/^No commits yet on /, '').trim();
      if (branchPart) branch = branchPart;
      const aheadMatch = header.match(/ahead (\d+)/);
      const behindMatch = header.match(/behind (\d+)/);
      if (aheadMatch) ahead = Number(aheadMatch[1]);
      if (behindMatch) behind = Number(behindMatch[1]);
      continue;
    }

    const indexStatus = line[0] ?? ' ';
    const workingStatus = line[1] ?? ' ';
    const filePath = line.slice(3).trim();
    const conflicted =
      (indexStatus === 'U' || workingStatus === 'U') ||
      (indexStatus === 'A' && workingStatus === 'A') ||
      (indexStatus === 'D' && workingStatus === 'D');

    files.push({
      path: filePath,
      indexStatus,
      workingStatus,
      staged: indexStatus !== ' ' && indexStatus !== '?',
      unstaged: workingStatus !== ' ' && workingStatus !== '?',
      untracked: indexStatus === '?' && workingStatus === '?',
      conflicted,
    });
  }

  let remoteUrl: string | null = null;
  if (remoteRes.exitCode === 0 && remoteRes.stdout.trim()) {
    remoteUrl = redactSecrets(remoteRes.stdout.trim());
  }

  return {
    isRepo: true,
    branch,
    ahead,
    behind,
    remoteUrl,
    files,
    clean: files.length === 0,
  };
}

export async function getGitLog(projectDir: string, limit = 30): Promise<GitCommitEntry[]> {
  if (!isGitRepo(projectDir)) return [];
  const res = await runGit(projectDir, [
    'log',
    `-n${Math.min(Math.max(limit, 1), 100)}`,
    '--pretty=format:%H%x1f%h%x1f%an%x1f%aI%x1f%s',
  ]);
  if (res.exitCode !== 0 || !res.stdout.trim()) return [];
  return res.stdout
    .split('\n')
    .filter(Boolean)
    .map((line) => {
      const [hash, shortHash, author, date, message] = line.split('\x1f');
      return { hash, shortHash, author, date, message };
    });
}

export async function getGitBranches(projectDir: string): Promise<{
  current: string;
  branches: string[];
}> {
  if (!isGitRepo(projectDir)) return { current: '', branches: [] };
  const res = await runGit(projectDir, ['branch', '--format=%(HEAD)|%(refname:short)']);
  let current = '';
  const branches: string[] = [];
  for (const line of res.stdout.split('\n').filter(Boolean)) {
    const sepIdx = line.indexOf('|');
    if (sepIdx === -1) continue;
    const head = line.slice(0, sepIdx).trim();
    const name = line.slice(sepIdx + 1).trim();
    if (name) {
      branches.push(name);
      if (head === '*') current = name;
    }
  }
  return { current, branches };
}

export async function getGitDiff(
  projectDir: string,
  options: { staged?: boolean; filePath?: string } = {},
): Promise<string> {
  if (!isGitRepo(projectDir)) return '';
  const args = ['diff'];
  if (options.staged) args.push('--cached');
  if (options.filePath) {
    resolveSafePath(projectDir, options.filePath);
    args.push('--', options.filePath);
  }
  const res = await runGit(projectDir, args);
  return res.stdout;
}

/**
 * Clones a validated GitHub repository via HTTPS. If an OAuth/PAT token is supplied,
 * passes it transiently via HTTP extraHeader (never embedded in .git/config or logs!).
 */
export async function cloneGitHubRepo(
  workspaceRoot: string,
  repoUrl: string,
  folderName: string | undefined,
  accessToken: string | null,
): Promise<{ projectId: string; output: string }> {
  const { repo, httpsUrl } = parseAndValidateGitHubUrl(repoUrl);
  const safeName = (folderName || repo).replace(/[^a-zA-Z0-9._-]/g, '-').slice(0, 60);
  const targetDir = resolveSafePath(workspaceRoot, safeName);

  if (fs.existsSync(targetDir)) {
    throw new Error(`Workspace folder "${safeName}" already exists. Pick a different folder name.`);
  }

  const args: string[] = [];
  if (accessToken) {
    const basic = Buffer.from(`x-access-token:${accessToken}`).toString('base64');
    args.push('-c', `http.https://github.com/.extraheader=AUTHORIZATION: basic ${basic}`);
  }
  args.push('clone', '--', httpsUrl, targetDir);

  const res = await runGit(workspaceRoot, args);
  if (res.exitCode !== 0) {
    throw new Error(res.stderr || 'Failed to clone repository.');
  }

  // Configure local committer identity if absent
  await runGit(targetDir, ['config', 'user.name', 'DEVX AI Developer']);
  await runGit(targetDir, ['config', 'user.email', 'dev@devx.local']);

  return {
    projectId: safeName,
    output: res.stderr || res.stdout || `Cloned ${httpsUrl} into ${safeName}`,
  };
}

export async function runAuthenticatedRemoteGit(
  projectDir: string,
  subArgs: string[],
  accessToken: string | null,
): Promise<GitCommandResult> {
  const args: string[] = [];
  if (accessToken) {
    const basic = Buffer.from(`x-access-token:${accessToken}`).toString('base64');
    args.push('-c', `http.https://github.com/.extraheader=AUTHORIZATION: basic ${basic}`);
  }
  args.push(...subArgs);
  return runGit(projectDir, args);
}

export async function manageBranch(
  projectDir: string,
  action: 'create' | 'checkout' | 'rename' | 'delete' | 'merge',
  branchName: string,
  newName?: string,
): Promise<GitCommandResult> {
  if (!isValidGitBranchName(branchName)) {
    throw new Error(`Invalid branch name "${branchName}".`);
  }
  if (action === 'create') {
    return runGit(projectDir, ['checkout', '-b', branchName]);
  }
  if (action === 'checkout') {
    return runGit(projectDir, ['checkout', branchName]);
  }
  if (action === 'delete') {
    return runGit(projectDir, ['branch', '-d', branchName]);
  }
  if (action === 'merge') {
    return runGit(projectDir, ['merge', '--no-ff', branchName]);
  }
  if (action === 'rename') {
    if (!newName || !isValidGitBranchName(newName)) {
      throw new Error('Provide a valid new branch name.');
    }
    return runGit(projectDir, ['branch', '-m', branchName, newName]);
  }
  throw new Error('Unsupported branch action.');
}
