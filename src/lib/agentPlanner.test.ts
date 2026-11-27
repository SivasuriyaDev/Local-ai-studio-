import assert from 'node:assert/strict';
import test from 'node:test';
import {
  buildProjectScaffoldFromPrompt,
  createAutonomousAgentPlan,
  parseNaturalGitCommand,
} from './agentPlanner';

test('parseNaturalGitCommand parses branch creation command cleanly', () => {
  const parsed = parseNaturalGitCommand('Create a new branch called feature-ui.');
  assert.ok(parsed);
  assert.equal(parsed.action, 'create_branch');
  assert.equal(parsed.branchName, 'feature-ui');
  assert.equal(parsed.requiresApproval, false);
});

test('parseNaturalGitCommand gates git push behind explicit user approval', () => {
  const parsed = parseNaturalGitCommand('Push my modified files to GitHub');
  assert.ok(parsed);
  assert.equal(parsed.action, 'push');
  assert.equal(parsed.requiresApproval, true);
});

test('buildProjectScaffoldFromPrompt builds multi-file video editing Android project', () => {
  const plan = buildProjectScaffoldFromPrompt('Create a professional video editing application.');
  assert.equal(plan.projectName, 'devx-video-studio');
  assert.equal(plan.target, 'android');
  assert.ok(plan.files.length >= 5);
  assert.ok(plan.files.some((f) => f.path.endsWith('TimelineOperations.kt')));
});

test('createAutonomousAgentPlan produces all 10 structured multi-agent steps', () => {
  const plan = createAutonomousAgentPlan('Create a professional video editing application', 'devx-ai-android');
  assert.equal(plan.intent, 'scaffold_project');
  assert.equal(plan.steps.length, 10);
  assert.equal(plan.steps[0].phase, 'Understand');
  assert.equal(plan.steps[9].phase, 'Report');
  assert.equal(plan.steps[4].requiresPermission, true);
});

test('buildProjectScaffoldFromPrompt builds domain-matched Expense Tracker preview', () => {
  const plan = buildProjectScaffoldFromPrompt('Create an Android expense tracker app with Material 3.');
  assert.equal(plan.target, 'android');
  const preview = plan.files.find((f) => f.path === 'preview/index.html');
  assert.ok(preview, 'Android expense tracker should include preview/index.html');
  assert.ok(preview.content.includes('Add Expense'));
  assert.ok(preview.content.includes('Monthly Spend'));
});

test('buildProjectScaffoldFromPrompt builds domain-matched Calculator preview', () => {
  const plan = buildProjectScaffoldFromPrompt('Build a calculator web app');
  assert.equal(plan.target, 'web');
  const preview = plan.files.find((f) => f.path === 'index.html');
  assert.ok(preview, 'Calculator web app should include index.html');
  assert.ok(preview.content.includes("'AC','DEL'"));
});

