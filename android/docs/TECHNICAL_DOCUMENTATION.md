# DEVX AI — Technical Architecture

## Core Layers
1. **Local Inference Engine**: `llama.cpp` (Android JNI ARM64 NEON + WebAssembly `@wllama/wllama` in browser).
2. **Autonomous Multi-Agent Orchestrator**: 8 specialized roles (Architect, Developer, Debugger, Tester, UI Designer, Code Reviewer, Research, Build) sharing a single loaded LLM instance to minimize memory footprint on 6GB devices.
3. **Git & GitHub Engine**: OAuth2 PKCE + Android Keystore (`EncryptedSharedPreferences`) on Android, server-side memory sessions in web IDE, plus real JGit / Git CLI operations.
4. **Local RAG Memory**: SQLite + Room persistent knowledge store using offline TF-IDF/cosine similarity retrieval. Retrieving documents augments prompts and does not retrain model weights.
5. **Permission & Sandbox Layer**: Mandatory approval gates for file deletion, external downloads, dependency installation, destructive terminal commands, and remote Git pushes.
