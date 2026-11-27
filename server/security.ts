import path from 'node:path';

/**
 * Resolves a user-supplied relative path strictly inside baseDir, blocking path traversal (`..`),
 * null bytes, and prefix-collision escapes using a trailing path.sep boundary check.
 */
export function resolveSafePath(baseDir: string, relativePath: string): string {
  if (relativePath.includes('\0')) {
    throw new Error('Invalid null byte in path.');
  }
  const normalizedBase = path.resolve(baseDir);
  const cleanedRel = relativePath.replace(/^[/\\]+/, '');
  const resolved = path.resolve(normalizedBase, cleanedRel);
  if (resolved !== normalizedBase && !resolved.startsWith(normalizedBase + path.sep)) {
    throw new Error('Path traversal rejected: target escapes workspace boundary.');
  }
  return resolved;
}

/**
 * Validates a project identifier slug (alphanumeric, hyphen, underscore only).
 */
export function isValidProjectId(id: string): boolean {
  return /^[a-zA-Z0-9][a-zA-Z0-9._-]{0,63}$/.test(id) && !id.includes('..');
}

/**
 * Validates a Git branch name to prevent flag injection (`--...`) or ref traversal.
 */
export function isValidGitBranchName(branch: string): boolean {
  if (!branch || branch.length > 100) return false;
  if (branch.startsWith('-') || branch.startsWith('/') || branch.endsWith('/')) return false;
  if (branch.includes('..') || branch.includes('@{') || branch.includes('\\') || branch.includes(' ')) {
    return false;
  }
  return /^[a-zA-Z0-9._/-]+$/.test(branch);
}

/**
 * Validates that a GitHub clone URL points strictly to github.com over HTTPS (prevents SSRF and
 * git argument injection like `--upload-pack=...`).
 */
export function parseAndValidateGitHubUrl(input: string): {
  owner: string;
  repo: string;
  httpsUrl: string;
} {
  const trimmed = input.trim();
  if (!trimmed || trimmed.startsWith('-')) {
    throw new Error('Invalid GitHub repository URL.');
  }

  let parsed: URL;
  try {
    parsed = new URL(trimmed);
  } catch {
    throw new Error('Enter a valid HTTPS GitHub repository URL (e.g., https://github.com/owner/repo).');
  }

  if (parsed.protocol !== 'https:' || parsed.hostname.toLowerCase() !== 'github.com') {
    throw new Error('Only official https://github.com repository URLs are permitted.');
  }

  const segments = parsed.pathname.split('/').filter(Boolean);
  if (segments.length < 2) {
    throw new Error('GitHub URL must include both owner and repository name.');
  }

  const owner = segments[0];
  const repo = segments[1].replace(/\.git$/i, '');

  if (!/^[a-zA-Z0-9._-]+$/.test(owner) || !/^[a-zA-Z0-9._-]+$/.test(repo)) {
    throw new Error('GitHub owner or repository name contains invalid characters.');
  }

  return {
    owner,
    repo,
    httpsUrl: `https://github.com/${owner}/${repo}.git`,
  };
}

/**
 * Redacts GitHub tokens and authorization headers so credentials never leak into logs,
 * terminal output, or AI prompts.
 */
export function redactSecrets(text: string): string {
  return text
    .replace(/gh[pousr]_[A-Za-z0-9_]{10,}/g, '[REDACTED_GITHUB_TOKEN]')
    .replace(/github_pat_[A-Za-z0-9_]{10,}/g, '[REDACTED_GITHUB_PAT]')
    .replace(/x-access-token:[^@\s]+@/gi, 'x-access-token:[REDACTED]@')
    .replace(/Bearer\s+[A-Za-z0-9._-]+/gi, 'Bearer [REDACTED]');
}

const ALLOWED_TERMINAL_BINARIES = new Set([
  'git',
  'node',
  'npm',
  'python3',
  'ls',
  'cat',
  'pwd',
  'find',
  'grep',
  'wc',
  'head',
  'tail',
  'mkdir',
  'cp',
  'mv',
  'rm',
  'echo',
]);

export interface ParsedTerminalCommand {
  binary: string;
  args: string[];
  destructive: boolean;
  destructiveReason?: string;
}

/**
 * Splits a command string into argv tokens without invoking a shell (`/bin/sh`),
 * validates the binary against an explicit allowlist, and flags destructive invocations
 * so the permission layer can require explicit user approval.
 */
export function parseSandboxedCommand(rawCommand: string): ParsedTerminalCommand {
  const trimmed = rawCommand.trim();
  if (!trimmed) {
    throw new Error('Enter a command to execute.');
  }

  if (/[;&|`$<>]/.test(trimmed)) {
    throw new Error(
      'Shell metacharacters (;, &, |, `, $, <, >) are blocked in sandboxed terminal mode. Run one direct command at a time.',
    );
  }

  const tokens: string[] = [];
  let current = '';
  let quote: '"' | "'" | null = null;

  for (let i = 0; i < trimmed.length; i++) {
    const ch = trimmed[i];
    if (quote) {
      if (ch === quote) {
        quote = null;
      } else {
        current += ch;
      }
    } else if (ch === '"' || ch === "'") {
      quote = ch;
    } else if (/\s/.test(ch)) {
      if (current.length > 0) {
        tokens.push(current);
        current = '';
      }
    } else {
      current += ch;
    }
  }
  if (quote) {
    throw new Error('Unterminated quote in command.');
  }
  if (current.length > 0) {
    tokens.push(current);
  }

  const [binary, ...args] = tokens;
  if (!ALLOWED_TERMINAL_BINARIES.has(binary)) {
    throw new Error(
      `Command "${binary}" is not in the Android-compatible sandbox allowlist (${Array.from(ALLOWED_TERMINAL_BINARIES).join(', ')}).`,
    );
  }

  // Block path escapes in arguments
  for (const arg of args) {
    if (arg.startsWith('/') || arg.includes('..')) {
      throw new Error(`Argument "${arg}" references paths outside the active project workspace.`);
    }
  }

  let destructive = false;
  let destructiveReason: string | undefined;

  if (binary === 'rm') {
    destructive = true;
    destructiveReason = 'Deleting files with rm requires explicit user confirmation.';
  } else if (binary === 'git') {
    const sub = args[0] ?? '';
    if (sub === 'push' || args.includes('--force') || args.includes('-f')) {
      destructive = true;
      destructiveReason = 'Git push or force flag modifies remote history and requires confirmation.';
    } else if (sub === 'reset' && args.includes('--hard')) {
      destructive = true;
      destructiveReason = 'git reset --hard discards uncommitted local modifications.';
    } else if (sub === 'clean') {
      destructive = true;
      destructiveReason = 'git clean permanently removes untracked files.';
    }
  } else if (binary === 'npm' && (args[0] === 'install' || args[0] === 'i' || args[0] === 'uninstall')) {
    destructive = true;
    destructiveReason = 'Installing or removing dependencies requires explicit user permission.';
  }

  return { binary, args, destructive, destructiveReason };
}
