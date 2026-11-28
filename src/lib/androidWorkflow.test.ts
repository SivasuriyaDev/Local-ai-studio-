import assert from 'node:assert/strict';
import test from 'node:test';
import {
  generateAndroidApkWorkflowYaml,
  validateAndroidWorkflowYaml,
} from './androidWorkflow';

test('generateAndroidApkWorkflowYaml produces zero errors and zero deprecation warnings', () => {
  const yaml = generateAndroidApkWorkflowYaml({
    appName: 'DEVX AI',
    includeNdkCmake: true,
  });

  const report = validateAndroidWorkflowYaml(yaml);
  assert.equal(report.valid, true, JSON.stringify(report.issues));
  assert.equal(report.errorCount, 0);
  assert.equal(report.warningCount, 0);

  assert.match(yaml, /actions\/checkout@v6/);
  assert.match(yaml, /actions\/setup-java@v5/);
  assert.match(yaml, /gradle\/actions\/setup-gradle@v6/);
  assert.match(yaml, /gradle-version:\s*'8\.14\.3'/);
  assert.match(yaml, /id:\s*android_project/);
  assert.match(yaml, /working-directory:\s*\$\{\{\s*steps\.android_project\.outputs\.dir\s*\}\}/);
  assert.match(yaml, /git clone --depth 1 --branch b4800 https:\/\/github\.com\/ggml-org\/llama\.cpp\.git third_party\/llama\.cpp/);
  assert.match(yaml, /actions\/upload-artifact@v6/);
  assert.ok(!yaml.includes('android-actions/setup-android'));
  assert.ok(!/^\s*if:.*secrets\./m.test(yaml));

  const pureKotlinYaml = generateAndroidApkWorkflowYaml({
    appName: 'Pure App',
    includeNdkCmake: false,
  });
  assert.ok(!pureKotlinYaml.includes('third_party/llama.cpp'));
});

test('validateAndroidWorkflowYaml catches secrets-in-if and Node 20 deprecated actions', () => {
  const brokenYaml = `
name: Broken
on: [push]
jobs:
  build:
    runs-on: ubuntu-latest
    steps:
      - uses: actions/checkout@v4
      - uses: actions/setup-java@v4
      - uses: android-actions/setup-android@v3
      - name: Sign Release
        if: secrets.ANDROID_KEYSTORE_BASE64 != ''
        run: ./gradlew assembleRelease
`;
  const report = validateAndroidWorkflowYaml(brokenYaml);
  assert.equal(report.valid, false);
  assert.equal(report.errorCount, 1);
  assert.ok(report.issues.some((i) => i.code === 'INVALID_SECRETS_IN_IF'));
  assert.ok(report.issues.some((i) => i.code === 'DEPRECATED_CHECKOUT'));
  assert.ok(report.issues.some((i) => i.code === 'DEPRECATED_SETUP_JAVA'));
  assert.ok(report.issues.some((i) => i.code === 'DEPRECATED_SETUP_ANDROID'));
});
