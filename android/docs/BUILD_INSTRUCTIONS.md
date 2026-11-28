# DEVX AI — Android APK Build Instructions

## Prerequisites
- Android Studio Meerkat (2024.3+) or Gradle 8.14.3+
- Android SDK Platform 35 + NDK r27 (27.2.12479018) + CMake 3.22.1
- JDK 17

## Step 1: Sync llama.cpp Native Engine (Optional for Full Native Inference)
```bash
mkdir -p third_party
git clone --depth 1 --branch b4800 https://github.com/ggml-org/llama.cpp.git third_party/llama.cpp
```

## Step 2: Build Debug APK
```bash
./gradlew :app:assembleDebug
# Output: app/build/outputs/apk/debug/app-debug.apk
```

## Step 3: Build Signed Release APK
```bash
./gradlew :app:assembleRelease
# Output: app/build/outputs/apk/release/app-release.apk
```
