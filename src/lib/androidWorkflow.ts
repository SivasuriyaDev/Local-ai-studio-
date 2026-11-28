export interface WorkflowValidationIssue {
  severity: 'error' | 'warning';
  code: string;
  message: string;
  fixHint: string;
}

export interface WorkflowValidationReport {
  valid: boolean;
  errorCount: number;
  warningCount: number;
  issues: WorkflowValidationIssue[];
}

export interface AndroidWorkflowOptions {
  appName: string;
  workingDirectory?: string;
  includeNdkCmake?: boolean;
}

/**
 * Generates a GitHub Actions workflow for building Debug & optional Signed Release Android APKs.
 *
 * Explicitly avoids all common GitHub Actions failures & warnings:
 * 1. Never references `secrets.*` inside step `if:` conditions (uses step `env:` -> `$GITHUB_OUTPUT`).
 * 2. Uses Node.js 24 native actions (`actions/checkout@v6`, `actions/setup-java@v5`,
 *    `gradle/actions/setup-gradle@v6`, `actions/upload-artifact@v6`) — zero Node 20 warnings.
 * 3. Uses pre-installed `$ANDROID_HOME` sdkmanager directly instead of deprecated `android-actions/setup-android@v3`.
 * 4. Auto-detects the Android Gradle project directory (`android`, `.`, or nested `settings.gradle.kts`)
 *    so `cd` never fails with "No such file or directory".
 * 5. Pins Gradle 8.14.3 via `setup-gradle@v6` and auto-bootstraps `./gradlew` + `chmod +x`.
 */
export function generateAndroidApkWorkflowYaml(options: AndroidWorkflowOptions): string {
  const safeName = options.appName.replace(/[^a-zA-Z0-9 ._-]/g, '').trim() || 'Android App';
  const preferredDir = options.workingDirectory?.replace(/^\/+|\/+$/g, '') || '.';
  const candidateList = Array.from(
    new Set([preferredDir, 'android', '.', 'workspace/devx-ai-android']),
  )
    .map((d) => `"${d}"`)
    .join(' ');

  const ndkInstallLine = options.includeNdkCmake
    ? `            "ndk;27.2.12479018" \\\n            "cmake;3.22.1"`
    : `            "extras;android;m2repository"`;

  const llamaSyncStep = options.includeNdkCmake
    ? `\n      - name: Sync pinned llama.cpp (b4800) for native on-device GGUF inference\n        shell: bash\n        working-directory: \${{ steps.android_project.outputs.dir }}\n        run: |\n          set -euo pipefail\n          if [ -f "app/src/main/cpp/CMakeLists.txt" ] && [ ! -f "third_party/llama.cpp/CMakeLists.txt" ]; then\n            mkdir -p third_party\n            git clone --depth 1 --branch b4800 https://github.com/ggml-org/llama.cpp.git third_party/llama.cpp\n          fi\n`
    : '';

  return `name: Build ${safeName} Android APK

on:
  push:
    branches: [ "main", "master" ]
  pull_request:
    branches: [ "main", "master" ]
  workflow_dispatch:

permissions:
  contents: read

jobs:
  build-android-apk:
    name: Build ${safeName} Android APK
    runs-on: ubuntu-latest

    steps:
      - name: Checkout repository
        uses: actions/checkout@v6

      - name: Set up JDK 17
        uses: actions/setup-java@v5
        with:
          distribution: 'temurin'
          java-version: '17'

      - name: Set up Gradle
        uses: gradle/actions/setup-gradle@v6
        with:
          gradle-version: '8.14.3'

      - name: Configure Android SDK (native runner sdkmanager)
        shell: bash
        run: |
          set -euo pipefail
          SDK_ROOT="\${ANDROID_HOME:-\${ANDROID_SDK_ROOT:-/usr/local/lib/android/sdk}}"
          SDKMANAGER="\$SDK_ROOT/cmdline-tools/latest/bin/sdkmanager"
          if [ ! -x "\$SDKMANAGER" ]; then
            SDKMANAGER="\$(find "\$SDK_ROOT" -name sdkmanager -type f 2>/dev/null | head -n 1)"
          fi
          yes | "\$SDKMANAGER" --licenses > /dev/null || true
          "\$SDKMANAGER" --install \\
            "platform-tools" \\
            "platforms;android-35" \\
            "build-tools;35.0.0" \\
${ndkInstallLine}

      - name: Locate Android Gradle project
        id: android_project
        shell: bash
        run: |
          set -euo pipefail
          CANDIDATES=(${candidateList})
          FOUND=""
          for dir in "\${CANDIDATES[@]}"; do
            if [ -f "\$dir/settings.gradle.kts" ] || [ -f "\$dir/settings.gradle" ]; then
              FOUND="\$dir"
              break
            fi
          done
          if [ -z "\$FOUND" ]; then
            FOUND="\$(find . -maxdepth 3 \\( -name "settings.gradle.kts" -o -name "settings.gradle" \\) -not -path "*/node_modules/*" -printf "%h\\n" | head -n 1 || true)"
          fi
          if [ -z "\$FOUND" ]; then
            echo "ERROR: No Android Gradle project (settings.gradle.kts / settings.gradle) found in repository." >&2
            exit 1
          fi
          FOUND="\${FOUND#./}"
          if [ -z "\$FOUND" ]; then
            FOUND="."
          fi
          echo "Using Android project directory: \$FOUND"
          echo "dir=\$FOUND" >> "\$GITHUB_OUTPUT"

      - name: Ensure Gradle Wrapper is ready
        shell: bash
        working-directory: \${{ steps.android_project.outputs.dir }}
        run: |
          set -euo pipefail
          if [ ! -f "./gradlew" ]; then
            echo "Bootstrapping Gradle wrapper 8.14.3..."
            gradle wrapper --gradle-version 8.14.3
          fi
          chmod +x ./gradlew
${llamaSyncStep}
      - name: Build Debug APK
        shell: bash
        working-directory: \${{ steps.android_project.outputs.dir }}
        run: |
          set -euo pipefail
          ./gradlew :app:assembleDebug --no-daemon --stacktrace

      - name: Upload Debug APK artifact
        uses: actions/upload-artifact@v6
        with:
          name: ${safeName.toLowerCase().replace(/[^a-z0-9-]+/g, '-')}-debug-apk
          path: \${{ steps.android_project.outputs.dir }}/app/build/outputs/apk/debug/*.apk
          if-no-files-found: error

      - name: Check signing secrets availability
        id: signing_check
        shell: bash
        env:
          KEYSTORE_B64: \${{ secrets.ANDROID_KEYSTORE_BASE64 }}
          KEYSTORE_PASS: \${{ secrets.ANDROID_KEYSTORE_PASSWORD }}
          KEY_ALIAS: \${{ secrets.ANDROID_KEY_ALIAS }}
          KEY_PASS: \${{ secrets.ANDROID_KEY_PASSWORD }}
        run: |
          if [ -n "\$KEYSTORE_B64" ] && [ -n "\$KEYSTORE_PASS" ] && [ -n "\$KEY_ALIAS" ] && [ -n "\$KEY_PASS" ]; then
            echo "has_keystore=true" >> "\$GITHUB_OUTPUT"
          else
            echo "has_keystore=false" >> "\$GITHUB_OUTPUT"
            echo "Release signing secrets not configured; skipping signed Release APK."
          fi

      - name: Build Signed Release APK
        if: steps.signing_check.outputs.has_keystore == 'true'
        shell: bash
        working-directory: \${{ steps.android_project.outputs.dir }}
        env:
          KEYSTORE_B64: \${{ secrets.ANDROID_KEYSTORE_BASE64 }}
          KEYSTORE_PASS: \${{ secrets.ANDROID_KEYSTORE_PASSWORD }}
          KEY_ALIAS: \${{ secrets.ANDROID_KEY_ALIAS }}
          KEY_PASS: \${{ secrets.ANDROID_KEY_PASSWORD }}
        run: |
          set -euo pipefail
          echo "\$KEYSTORE_B64" | base64 --decode > app/release-keystore.jks
          ./gradlew :app:assembleRelease --no-daemon \\
            -Pandroid.injected.signing.store.file="\$(pwd)/app/release-keystore.jks" \\
            -Pandroid.injected.signing.store.password="\$KEYSTORE_PASS" \\
            -Pandroid.injected.signing.key.alias="\$KEY_ALIAS" \\
            -Pandroid.injected.signing.key.password="\$KEY_PASS"
          rm -f app/release-keystore.jks

      - name: Upload Signed Release APK artifact
        if: steps.signing_check.outputs.has_keystore == 'true'
        uses: actions/upload-artifact@v6
        with:
          name: ${safeName.toLowerCase().replace(/[^a-z0-9-]+/g, '-')}-release-apk
          path: \${{ steps.android_project.outputs.dir }}/app/build/outputs/apk/release/*.apk
          if-no-files-found: warn
`;
}

/**
 * Audits a GitHub Actions workflow YAML for the exact parse errors & Node 20 deprecation warnings
 * that break Android APK CI pipelines.
 */
export function validateAndroidWorkflowYaml(yaml: string): WorkflowValidationReport {
  const issues: WorkflowValidationIssue[] = [];
  const lines = yaml.split('\n');

  lines.forEach((line, idx) => {
    const lineNum = idx + 1;
    // Rule 1: `secrets.` cannot be referenced directly in an `if:` expression
    if (/^\s*if\s*:.*\bsecrets\./.test(line)) {
      issues.push({
        severity: 'error',
        code: 'INVALID_SECRETS_IN_IF',
        message: `Line ${lineNum}: Direct reference to "secrets.*" inside an "if:" expression causes GitHub Actions parse failure ("Unrecognized named-value: 'secrets'").`,
        fixHint: 'Map secrets into step-level env: and export a boolean flag via $GITHUB_OUTPUT.',
      });
    }

    // Rule 2: Deprecated Node.js 20 actions
    if (/uses:\s*actions\/checkout@v[1-4]\b/.test(line)) {
      issues.push({
        severity: 'warning',
        code: 'DEPRECATED_CHECKOUT',
        message: `Line ${lineNum}: actions/checkout@v4 targets deprecated Node.js 20.`,
        fixHint: 'Upgrade to actions/checkout@v6.',
      });
    }
    if (/uses:\s*actions\/setup-java@v[1-4]\b/.test(line)) {
      issues.push({
        severity: 'warning',
        code: 'DEPRECATED_SETUP_JAVA',
        message: `Line ${lineNum}: actions/setup-java@v4 is deprecated (Node.js 20).`,
        fixHint: 'Upgrade to actions/setup-java@v5.',
      });
    }
    if (/uses:\s*actions\/setup-node@v[1-4]\b/.test(line)) {
      issues.push({
        severity: 'warning',
        code: 'DEPRECATED_SETUP_NODE',
        message: `Line ${lineNum}: actions/setup-node@v4 targets deprecated Node.js 20.`,
        fixHint: 'Upgrade to actions/setup-node@v5 or remove if unused.',
      });
    }
    if (/uses:\s*android-actions\/setup-android@v[1-3]\b/.test(line)) {
      issues.push({
        severity: 'warning',
        code: 'DEPRECATED_SETUP_ANDROID',
        message: `Line ${lineNum}: android-actions/setup-android@v3 runs on deprecated Node.js 20 and frequently breaks on runners.`,
        fixHint: 'Use the pre-installed $ANDROID_HOME sdkmanager directly in a bash step.',
      });
    }
    if (/uses:\s*actions\/upload-artifact@v[1-3]\b/.test(line)) {
      issues.push({
        severity: 'error',
        code: 'DEPRECATED_UPLOAD_ARTIFACT',
        message: `Line ${lineNum}: actions/upload-artifact@v3 or older is shut down.`,
        fixHint: 'Upgrade to actions/upload-artifact@v6.',
      });
    }
  });

  if (!/chmod\s+\+x\s+\.?\/?gradlew/.test(yaml)) {
    issues.push({
      severity: 'warning',
      code: 'MISSING_GRADLEW_CHMOD',
      message: 'Workflow does not ensure ./gradlew has executable permission.',
      fixHint: 'Add chmod +x ./gradlew (and gradle wrapper fallback) before assembleDebug.',
    });
  }

  const errorCount = issues.filter((i) => i.severity === 'error').length;
  const warningCount = issues.filter((i) => i.severity === 'warning').length;

  return {
    valid: errorCount === 0 && warningCount === 0,
    errorCount,
    warningCount,
    issues,
  };
}
