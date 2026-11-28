package com.devx.ai.workflow

data class WorkflowIssue(
    val severity: String,
    val code: String,
    val message: String
)

data class WorkflowCheckReport(
    val valid: Boolean,
    val errorCount: Int,
    val warningCount: Int,
    val issues: List<WorkflowIssue>
)

object AndroidWorkflowGenerator {
    fun generate(appName: String, includeNdkCmake: Boolean = false): String {
        val safeName = appName.replace(Regex("[^a-zA-Z0-9 ._-]"), "").trim().ifEmpty { "Android App" }
        val artifactSlug = safeName.lowercase().replace(Regex("[^a-z0-9-]+"), "-")
        val ndkLine = if (includeNdkCmake) {
            """            "ndk;27.2.12479018" \
            "cmake;3.22.1""""
        } else {
            """            "extras;android;m2repository""""
        }
        val llamaSyncStep = if (includeNdkCmake) {
            """
      - name: Sync pinned llama.cpp (b4800) for native on-device GGUF inference
        shell: bash
        working-directory: ${'$'}{{ steps.android_project.outputs.dir }}
        run: |
          set -euo pipefail
          if [ -f "app/src/main/cpp/CMakeLists.txt" ] && [ ! -f "third_party/llama.cpp/CMakeLists.txt" ]; then
            mkdir -p third_party
            git clone --depth 1 --branch b4800 https://github.com/ggml-org/llama.cpp.git third_party/llama.cpp
          fi
"""
        } else {
            ""
        }
        return """name: Build $safeName Android APK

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
    name: Build $safeName Android APK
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
          SDK_ROOT="${'$'}{ANDROID_HOME:-${'$'}{ANDROID_SDK_ROOT:-/usr/local/lib/android/sdk}}"
          SDKMANAGER="${'$'}SDK_ROOT/cmdline-tools/latest/bin/sdkmanager"
          if [ ! -x "${'$'}SDKMANAGER" ]; then
            SDKMANAGER="${'$'}(find "${'$'}SDK_ROOT" -name sdkmanager -type f 2>/dev/null | head -n 1)"
          fi
          yes | "${'$'}SDKMANAGER" --licenses > /dev/null || true
          "${'$'}SDKMANAGER" --install \
            "platform-tools" \
            "platforms;android-35" \
            "build-tools;35.0.0" \
$ndkLine

      - name: Locate Android Gradle project
        id: android_project
        shell: bash
        run: |
          set -euo pipefail
          CANDIDATES=("." "android" "workspace/devx-ai-android")
          FOUND=""
          for dir in "${'$'}{CANDIDATES[@]}"; do
            if [ -f "${'$'}dir/settings.gradle.kts" ] || [ -f "${'$'}dir/settings.gradle" ]; then
              FOUND="${'$'}dir"
              break
            fi
          done
          if [ -z "${'$'}FOUND" ]; then
            FOUND="${'$'}(find . -maxdepth 3 \( -name "settings.gradle.kts" -o -name "settings.gradle" \) -not -path "*/node_modules/*" -printf "%h\n" | head -n 1 || true)"
          fi
          FOUND="${'$'}{FOUND#./}"
          [ -z "${'$'}FOUND" ] && FOUND="."
          echo "dir=${'$'}FOUND" >> "${'$'}GITHUB_OUTPUT"

      - name: Ensure Gradle Wrapper is ready
        shell: bash
        working-directory: ${'$'}{{ steps.android_project.outputs.dir }}
        run: |
          set -euo pipefail
          if [ ! -f "./gradlew" ]; then
            gradle wrapper --gradle-version 8.14.3
          fi
          chmod +x ./gradlew
$llamaSyncStep
      - name: Build Debug APK
        shell: bash
        working-directory: ${'$'}{{ steps.android_project.outputs.dir }}
        run: |
          set -euo pipefail
          ./gradlew :app:assembleDebug --no-daemon --stacktrace

      - name: Upload Debug APK artifact
        uses: actions/upload-artifact@v6
        with:
          name: $artifactSlug-debug-apk
          path: ${'$'}{{ steps.android_project.outputs.dir }}/app/build/outputs/apk/debug/*.apk
          if-no-files-found: error

      - name: Check signing secrets availability
        id: signing_check
        shell: bash
        env:
          KEYSTORE_B64: ${'$'}{{ secrets.ANDROID_KEYSTORE_BASE64 }}
          KEYSTORE_PASS: ${'$'}{{ secrets.ANDROID_KEYSTORE_PASSWORD }}
          KEY_ALIAS: ${'$'}{{ secrets.ANDROID_KEY_ALIAS }}
          KEY_PASS: ${'$'}{{ secrets.ANDROID_KEY_PASSWORD }}
        run: |
          if [ -n "${'$'}KEYSTORE_B64" ] && [ -n "${'$'}KEYSTORE_PASS" ] && [ -n "${'$'}KEY_ALIAS" ] && [ -n "${'$'}KEY_PASS" ]; then
            echo "has_keystore=true" >> "${'$'}GITHUB_OUTPUT"
          else
            echo "has_keystore=false" >> "${'$'}GITHUB_OUTPUT"
          fi

      - name: Build Signed Release APK
        if: steps.signing_check.outputs.has_keystore == 'true'
        shell: bash
        working-directory: ${'$'}{{ steps.android_project.outputs.dir }}
        env:
          KEYSTORE_B64: ${'$'}{{ secrets.ANDROID_KEYSTORE_BASE64 }}
          KEYSTORE_PASS: ${'$'}{{ secrets.ANDROID_KEYSTORE_PASSWORD }}
          KEY_ALIAS: ${'$'}{{ secrets.ANDROID_KEY_ALIAS }}
          KEY_PASS: ${'$'}{{ secrets.ANDROID_KEY_PASSWORD }}
        run: |
          set -euo pipefail
          echo "${'$'}KEYSTORE_B64" | base64 --decode > app/release-keystore.jks
          ./gradlew :app:assembleRelease --no-daemon \
            -Pandroid.injected.signing.store.file="${'$'}(pwd)/app/release-keystore.jks" \
            -Pandroid.injected.signing.store.password="${'$'}KEYSTORE_PASS" \
            -Pandroid.injected.signing.key.alias="${'$'}KEY_ALIAS" \
            -Pandroid.injected.signing.key.password="${'$'}KEY_PASS"
          rm -f app/release-keystore.jks

      - name: Upload Signed Release APK artifact
        if: steps.signing_check.outputs.has_keystore == 'true'
        uses: actions/upload-artifact@v6
        with:
          name: $artifactSlug-release-apk
          path: ${'$'}{{ steps.android_project.outputs.dir }}/app/build/outputs/apk/release/*.apk
          if-no-files-found: warn
"""
    }

    fun validate(yaml: String): WorkflowCheckReport {
        val issues = mutableListOf<WorkflowIssue>()
        yaml.lines().forEachIndexed { idx, line ->
            val n = idx + 1
            if (Regex("^\\s*if\\s*:.*\\bsecrets\\.").containsMatchIn(line)) {
                issues.add(WorkflowIssue("error", "INVALID_SECRETS_IN_IF", "Line $n: secrets.* cannot be used inside if:"))
            }
            if (Regex("uses:\\s*actions/checkout@v[1-4]\\b").containsMatchIn(line)) {
                issues.add(WorkflowIssue("warning", "DEPRECATED_CHECKOUT", "Line $n: checkout@v4 uses deprecated Node 20"))
            }
            if (Regex("uses:\\s*actions/setup-java@v[1-4]\\b").containsMatchIn(line)) {
                issues.add(WorkflowIssue("warning", "DEPRECATED_SETUP_JAVA", "Line $n: setup-java@v4 is deprecated"))
            }
            if (Regex("uses:\\s*android-actions/setup-android@v[1-3]\\b").containsMatchIn(line)) {
                issues.add(WorkflowIssue("warning", "DEPRECATED_SETUP_ANDROID", "Line $n: setup-android@v3 uses deprecated Node 20"))
            }
        }
        val errors = issues.count { it.severity == "error" }
        val warnings = issues.count { it.severity == "warning" }
        return WorkflowCheckReport(errors == 0 && warnings == 0, errors, warnings, issues)
    }
}
