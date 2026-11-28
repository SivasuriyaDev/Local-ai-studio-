import { Wllama } from '@wllama/wllama';
import type { GgufModelCatalogItem, LocalModelConfig } from '../types';

export interface ActiveModelState {
  loaded: boolean;
  backend: 'none' | 'wllama-gguf' | 'local-endpoint';
  modelId: string | null;
  modelName: string | null;
  estimatedRamMb: number;
  statusMessage: string;
  loading: boolean;
  progress: number;
}

export interface StreamMessage {
  role: 'system' | 'user' | 'assistant';
  content: string;
}

const DEFAULT_CONFIG: LocalModelConfig = {
  contextLength: 2048,
  temperature: 0.35,
  topP: 0.9,
  maxTokens: 768,
  threads: 2,
  localEndpointUrl: '',
};

class LocalLlmEngine {
  private wllama: Wllama | null = null;
  private abortController: AbortController | null = null;
  private config: LocalModelConfig = { ...DEFAULT_CONFIG };
  private state: ActiveModelState = {
    loaded: false,
    backend: 'none',
    modelId: null,
    modelName: null,
    estimatedRamMb: 0,
    statusMessage: 'No local model loaded',
    loading: false,
    progress: 0,
  };
  private listeners = new Set<(state: ActiveModelState) => void>();

  constructor() {
    try {
      const saved = typeof window !== 'undefined' ? window.localStorage.getItem('devx_model_config') : null;
      if (saved) {
        this.config = { ...DEFAULT_CONFIG, ...JSON.parse(saved) };
      }
    } catch {
      // Ignore storage parsing errors
    }
  }

  subscribe(listener: (state: ActiveModelState) => void): () => void {
    this.listeners.add(listener);
    listener(this.getState());
    return () => {
      this.listeners.delete(listener);
    };
  }

  private emit(): void {
    const snapshot = this.getState();
    for (const listener of this.listeners) {
      listener(snapshot);
    }
  }

  getState(): ActiveModelState {
    return { ...this.state };
  }

  getConfig(): LocalModelConfig {
    return { ...this.config };
  }

  updateConfig(partial: Partial<LocalModelConfig>): LocalModelConfig {
    this.config = { ...this.config, ...partial };
    try {
      if (typeof window !== 'undefined') {
        window.localStorage.setItem('devx_model_config', JSON.stringify(this.config));
      }
    } catch {
      // Ignore storage errors
    }
    return this.getConfig();
  }

  private createWllamaInstance(): Wllama {
    // Serve llama.cpp WASM directly from our local Express server for offline execution
    return new Wllama(
      {
        default: '/wasm/wllama.wasm',
        'single-thread/wllama.wasm': '/wasm/wllama.wasm',
        'multi-thread/wllama.wasm': '/wasm/wllama.wasm',
      },
      {
        allowOffline: true,
        suppressNativeLog: true,
      },
    );
  }

  private getSafeWasmThreads(): number {
    const isolated = typeof crossOriginIsolated !== 'undefined' && crossOriginIsolated;
    return isolated ? Math.max(1, Math.min(8, this.config.threads)) : 1;
  }

  /**
   * Loads a user-imported local .gguf file directly into llama.cpp WASM memory.
   */
  async loadLocalGgufFile(file: File, estimatedRamMb: number): Promise<void> {
    await this.unload();
    this.state = {
      loaded: false,
      backend: 'none',
      modelId: null,
      modelName: file.name,
      estimatedRamMb,
      statusMessage: `Loading ${file.name} into local llama.cpp WASM runtime...`,
      loading: true,
      progress: 10,
    };
    this.emit();

    try {
      const instance = this.createWllamaInstance();
      await instance.loadModel([file], {
        n_ctx: this.config.contextLength,
        n_threads: this.getSafeWasmThreads(),
      });
      this.wllama = instance;
      this.state = {
        loaded: true,
        backend: 'wllama-gguf',
        modelId: `file:${file.name}`,
        modelName: file.name,
        estimatedRamMb,
        statusMessage: 'Loaded locally in WebAssembly (offline ready)',
        loading: false,
        progress: 100,
      };
      this.emit();
    } catch (err) {
      const msg = err instanceof Error ? err.message : 'Failed to load GGUF model';
      this.state = {
        loaded: false,
        backend: 'none',
        modelId: null,
        modelName: null,
        estimatedRamMb: 0,
        statusMessage: `Load error: ${msg}`,
        loading: false,
        progress: 0,
      };
      this.emit();
      throw err;
    }
  }

  /**
   * Downloads (and caches in browser Cache/OPFS) a quantized GGUF model from Hugging Face
   * and loads it into llama.cpp WASM for offline inference.
   */
  async downloadAndLoadCatalogModel(item: GgufModelCatalogItem): Promise<void> {
    await this.unload();
    this.abortController = new AbortController();
    this.state = {
      loaded: false,
      backend: 'none',
      modelId: item.id,
      modelName: item.name,
      estimatedRamMb: item.estimatedRamMb,
      statusMessage: `Downloading ${item.name} (${item.sizeMb} MB)...`,
      loading: true,
      progress: 0,
    };
    this.emit();

    try {
      const instance = this.createWllamaInstance();
      await instance.loadModelFromUrl(item.downloadUrl, {
        n_ctx: Math.min(this.config.contextLength, item.contextLength),
        n_threads: this.getSafeWasmThreads(),
        useCache: true,
        signal: this.abortController.signal,
        progressCallback: ({ loaded, total }) => {
          const pct = total > 0 ? Math.min(99, Math.round((loaded / total) * 100)) : 0;
          this.state = {
            ...this.state,
            progress: pct,
            statusMessage:
              pct < 99
                ? `Downloading ${item.name} (${pct}% · ${(loaded / (1024 * 1024)).toFixed(1)} / ${(total / (1024 * 1024)).toFixed(1)} MB)`
                : `Initializing ${item.name} weights in local memory...`,
          };
          this.emit();
        },
      });
      this.wllama = instance;
      this.state = {
        loaded: true,
        backend: 'wllama-gguf',
        modelId: item.id,
        modelName: `${item.name} (${item.quantization})`,
        estimatedRamMb: item.estimatedRamMb,
        statusMessage: 'Cached & loaded locally (works offline)',
        loading: false,
        progress: 100,
      };
      this.emit();
    } catch (err) {
      const msg = err instanceof Error ? err.message : 'Download or load failed';
      this.state = {
        loaded: false,
        backend: 'none',
        modelId: null,
        modelName: null,
        estimatedRamMb: 0,
        statusMessage: `Model unavailable: ${msg}`,
        loading: false,
        progress: 0,
      };
      this.emit();
      throw err;
    } finally {
      this.abortController = null;
    }
  }

  cancelDownload(): void {
    if (this.abortController) {
      this.abortController.abort();
      this.abortController = null;
    }
  }

  /**
   * Connects to a local llama.cpp server (`llama-server`) or Ollama instance running on loopback
   * (e.g., Termux on Android or desktop localhost:8080 / localhost:11434).
   */
  async connectLocalEndpoint(endpointUrl: string): Promise<{ modelName: string }> {
    const clean = endpointUrl.trim().replace(/\/+$/, '');
    let parsed: URL;
    try {
      parsed = new URL(clean);
    } catch {
      throw new Error('Enter a valid local URL such as http://127.0.0.1:8080 or http://localhost:11434');
    }
    if (!['127.0.0.1', 'localhost'].includes(parsed.hostname)) {
      throw new Error('For privacy and offline guarantees, Local Runtime Bridge only connects to localhost / 127.0.0.1.');
    }

    await this.unload();
    const res = await fetch(`${clean}/v1/models`, { method: 'GET' });
    if (!res.ok) {
      throw new Error(`Local server responded with HTTP ${res.status}. Ensure llama-server or Ollama is running.`);
    }
    const data = (await res.json()) as { data?: Array<{ id: string }> };
    const detectedModel = data.data?.[0]?.id ?? 'local-gguf-model';

    this.updateConfig({ localEndpointUrl: clean });
    this.state = {
      loaded: true,
      backend: 'local-endpoint',
      modelId: detectedModel,
      modelName: `${detectedModel} (Local Server)`,
      estimatedRamMb: 0,
      statusMessage: `Connected to local runtime at ${clean}`,
      loading: false,
      progress: 100,
    };
    this.emit();
    return { modelName: detectedModel };
  }

  async unload(): Promise<void> {
    this.cancelDownload();
    if (this.wllama) {
      try {
        await this.wllama.exit();
      } catch {
        // Ignore cleanup errors
      }
      this.wllama = null;
    }
    this.state = {
      loaded: false,
      backend: 'none',
      modelId: null,
      modelName: null,
      estimatedRamMb: 0,
      statusMessage: 'No local model loaded',
      loading: false,
      progress: 0,
    };
    this.emit();
  }

  /**
   * Streams tokens from the active local model. Throws honestly if no model is installed/loaded.
   */
  async streamChat(
    messages: StreamMessage[],
    onToken: (delta: string, fullText: string) => void,
    signal?: AbortSignal,
  ): Promise<string> {
    if (!this.state.loaded || this.state.backend === 'none') {
      throw new Error(
        'NO_MODEL_LOADED: No local GGUF model is installed or loaded. Open AI Models to download a quantized GGUF model, import a .gguf file, or connect a local llama-server endpoint.',
      );
    }

    if (this.state.backend === 'wllama-gguf' && this.wllama) {
      let fullText = '';
      const stream = await this.wllama.createChatCompletion({
        messages,
        stream: true,
        temperature: this.config.temperature,
        top_p: this.config.topP,
        max_tokens: this.config.maxTokens,
      });

      for await (const chunk of stream) {
        if (signal?.aborted) break;
        const delta = chunk.choices?.[0]?.delta?.content ?? '';
        if (delta) {
          fullText += delta;
          onToken(delta, fullText);
        }
      }
      return fullText;
    }

    if (this.state.backend === 'local-endpoint' && this.config.localEndpointUrl) {
      const response = await fetch(`${this.config.localEndpointUrl}/v1/chat/completions`, {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        signal,
        body: JSON.stringify({
          model: this.state.modelId ?? 'local',
          messages,
          stream: true,
          temperature: this.config.temperature,
          top_p: this.config.topP,
          max_tokens: this.config.maxTokens,
        }),
      });

      if (!response.ok || !response.body) {
        throw new Error(`Local inference server error (HTTP ${response.status}).`);
      }

      const reader = response.body.getReader();
      const decoder = new TextDecoder();
      let fullText = '';
      let buffer = '';

      while (true) {
        const { done, value } = await reader.read();
        if (done) break;
        buffer += decoder.decode(value, { stream: true });
        const lines = buffer.split('\n');
        buffer = lines.pop() ?? '';
        for (const line of lines) {
          const trimmed = line.trim();
          if (!trimmed.startsWith('data:')) continue;
          const payload = trimmed.slice(5).trim();
          if (payload === '[DONE]') continue;
          try {
            const parsed = JSON.parse(payload);
            const delta = parsed.choices?.[0]?.delta?.content ?? '';
            if (delta) {
              fullText += delta;
              onToken(delta, fullText);
            }
          } catch {
            // Skip malformed SSE chunk
          }
        }
      }
      return fullText;
    }

    throw new Error('NO_MODEL_LOADED: Local inference runtime is not initialized.');
  }
}

export const localLlmEngine = new LocalLlmEngine();
