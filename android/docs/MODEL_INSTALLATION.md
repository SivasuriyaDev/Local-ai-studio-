# DEVX AI — Offline GGUF Model Installation Guide (6GB RAM Android)

1. Open **AI Models** in DEVX AI.
2. Select a quantized `Q4_K_M` model under 2.2 GB:
   - **Qwen2.5-Coder-0.5B-Instruct (Q4_K_M, ~398 MB)** — fastest response, ~780 MB RAM.
   - **Qwen2.5-Coder-1.5B-Instruct (Q4_K_M, ~1.12 GB)** — recommended balance for 6GB RAM phones.
   - **Llama-3.2-1B-Instruct (Q4_K_M, ~808 MB)** — fast general assistant.
3. Alternatively, copy any verified `.gguf` file onto device storage and import it via **Import Local GGUF**.
4. DEVX AI verifies the `GGUF` binary header and calculates RAM overhead before loading.
