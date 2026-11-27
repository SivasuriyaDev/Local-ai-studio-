import assert from 'node:assert/strict';
import path from 'node:path';
import test from 'node:test';
import {
  isValidGitBranchName,
  parseAndValidateGitHubUrl,
  parseSandboxedCommand,
  redactSecrets,
  resolveSafePath,
} from './security';

test('resolveSafePath confines paths inside workspace and blocks traversal', () => {
  const base = path.resolve('/tmp/devx-workspace/demo');
  const ok = resolveSafePath(base, 'src/Main.kt');
  assert.equal(ok, path.join(base, 'src/Main.kt'));

  assert.throws(() => resolveSafePath(base, '../../etc/passwd'), /Path traversal rejected/);
  assert.throws(() => resolveSafePath(base, '../demo2/secret.txt'), /Path traversal rejected/);
});

test('parseAndValidateGitHubUrl allows official HTTPS GitHub repos and blocks SSRF/flags', () => {
  const parsed = parseAndValidateGitHubUrl('https://github.com/octocat/Hello-World');
  assert.equal(parsed.owner, 'octocat');
  assert.equal(parsed.repo, 'Hello-World');
  assert.equal(parsed.httpsUrl, 'https://github.com/octocat/Hello-World.git');

  assert.throws(() => parseAndValidateGitHubUrl('http://127.0.0.1:8080/foo/bar'));
  assert.throws(() => parseAndValidateGitHubUrl('--upload-pack=evil'));
  assert.throws(() => parseAndValidateGitHubUrl('https://evil.example.com/a/b'));
});

test('isValidGitBranchName blocks option injection and invalid refs', () => {
  assert.equal(isValidGitBranchName('feature-ui'), true);
  assert.equal(isValidGitBranchName('fix/issue-42'), true);
  assert.equal(isValidGitBranchName('--delete'), false);
  assert.equal(isValidGitBranchName('bad..branch'), false);
});

test('parseSandboxedCommand blocks shell metacharacters and flags destructive ops', () => {
  const safe = parseSandboxedCommand('git status -s');
  assert.equal(safe.binary, 'git');
  assert.deepEqual(safe.args, ['status', '-s']);
  assert.equal(safe.destructive, false);

  const push = parseSandboxedCommand('git push origin main');
  assert.equal(push.destructive, true);

  assert.throws(() => parseSandboxedCommand('git status && rm -rf /'), /Shell metacharacters/);
  assert.throws(() => parseSandboxedCommand('curl https://evil.test'), /not in the Android-compatible sandbox/);
});

test('redactSecrets strips GitHub tokens from logs', () => {
  const clean = redactSecrets('Authorization: Bearer ghp_1234567890abcdefghij');
  assert.ok(!clean.includes('ghp_1234567890abcdefghij'));
});
