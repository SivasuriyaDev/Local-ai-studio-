import {
  CheckCircle2,
  Cpu,
  Download,
  HardDriveUpload,
  Link2,
  Play,
  PowerOff,
  ShieldAlert,
  Sliders,
  X,
} from 'lucide-react';
import { useRef, useState } from 'react';
import { GGUF_MODEL_CATALOG, parseGgufHeader } from '../lib/gguf';
import { type ActiveModelState, localLlmEngine } from '../lib/localLlm';
import type { GgufHeaderInfo, GgufModelCatalogItem, LocalModelConfig } from '../types';

interface ModelsViewProps {
  modelState: ActiveModelState;
  offlineMode: boolean;
}

export function ModelsView({ modelState, offlineMode }: ModelsViewProps) {
  const [config, setConfig] = useState<LocalModelConfig>(() => localLlmEngine.getConfig());
  const [inspectedHeader, setInspectedHeader] = useState<{
    fileName: string;
    file: File;
    info: GgufHeaderInfo;
  } | null>(null);
  const [endpointInput, setEndpointInput] = useState(config.localEndpointUrl || 'http://127.0.0.1:8080');
  const [pendingDownload, setPendingDownload] = useState<GgufModelCatalogItem | null>(null);
  const [feedback, setFeedback] = useState<string | null>(null);
  const [testingAi, setTestingAi] = useState(false);
  const [testOutput, setTestOutput] = useState<string | null>(null);
  const fileInputRef = useRef<HTMLInputElement | null>(null);

  const handleUpdateConfig = (patch: Partial<LocalModelConfig>) => {
    const next = localLlmEngine.updateConfig(patch);
    setConfig(next);
  };

  const handleFileInspect = async (e: React.ChangeEvent<HTMLInputElement>) => {
    const file = e.target.files?.[0];
    if (!file) return;
    setFeedback(null);
    const headerSlice = await file.slice(0, 64).arrayBuffer();
    const info = parseGgufHeader(headerSlice, file.size);
    setInspectedHeader({ fileName: file.name, file, info });
    e.target.value = '';
  };

  const handleLoadInspected = async () => {
    if (!inspectedHeader || !inspectedHeader.info.valid) return;
    setFeedback(null);
    try {
      await localLlmEngine.loadLocalGgufFile(
        inspectedHeader.file,
        inspectedHeader.info.estimatedRamMb,
      );
      setFeedback(`Loaded ${inspectedHeader.fileName} into local llama.cpp WebAssembly runtime.`);
    } catch (err) {
      setFeedback(err instanceof Error ? err.message : 'Failed to load GGUF file');
    }
  };

  const handleConfirmCatalogDownload = async () => {
    if (!pendingDownload) return;
    const item = pendingDownload;
    setPendingDownload(null);
    setFeedback(null);
    try {
      await localLlmEngine.downloadAndLoadCatalogModel(item);
      setFeedback(`${item.name} downloaded, cached locally, and ready for offline inference.`);
    } catch (err) {
      setFeedback(err instanceof Error ? err.message : 'Model download failed');
    }
  };

  const handleConnectEndpoint = async (e: React.FormEvent) => {
    e.preventDefault();
    setFeedback(null);
    try {
      const { modelName } = await localLlmEngine.connectLocalEndpoint(endpointInput);
      setFeedback(`Connected to local runtime (${modelName}).`);
    } catch (err) {
      setFeedback(err instanceof Error ? err.message : 'Could not reach local runtime');
    }
  };

  const handleTestAi = async () => {
    if (!modelState.loaded || testingAi) return;
    setTestingAi(true);
    setTestOutput('Sending test prompt to local model...');
    const startMs = performance.now();
    let tokCount = 0;
    try {
      const reply = await localLlmEngine.streamChat(
        [
          { role: 'system', content: 'You are DEVX AI. Reply concisely.' },
          { role: 'user', content: 'Reply with: DEVX AI local engine is working!' },
        ],
        (_delta, full) => {
          tokCount += 1;
          const sec = Math.max(0.05, (performance.now() - startMs) / 1000);
          setTestOutput(`Streaming (${tokCount} tok · ${(tokCount / sec).toFixed(1)} tok/s): ${full}`);
        },
      );
      const sec = Math.max(0.05, (performance.now() - startMs) / 1000);
      setTestOutput(
        reply.trim()
          ? `OK (${tokCount} tok · ${(tokCount / sec).toFixed(1)} tok/s): ${reply.trim()}`
          : 'Model returned an empty response. Try lowering context length or reconnecting.',
      );
    } catch (err) {
      setTestOutput(`Error: ${err instanceof Error ? err.message : 'Inference failed'}`);
    } finally {
      setTestingAi(false);
    }
  };

  return (
    <div className="mx-auto max-w-6xl space-y-6 p-4 pb-24 sm:p-6 lg:p-8 lg:pb-10">
      {/* Active Local Runtime Card */}
      <section className="rounded-xl border border-[#2E3033] bg-[#1E1F20] p-5">
        <div className="flex flex-col gap-4 sm:flex-row sm:items-center sm:justify-between">
          <div className="space-y-1">
            <div className="flex items-center gap-2 text-xs text-slate-400">
              <Cpu className="h-4 w-4 text-blue-400" />
              <span>On-Device llama.cpp WASM & Local Server Engine</span>
            </div>
            <h1 className="text-lg font-semibold text-white">
              {modelState.loaded ? modelState.modelName : 'No Local Model Loaded'}
            </h1>
            <p className="text-xs text-slate-400">{modelState.statusMessage}</p>
          </div>

          <div className="flex items-center gap-2">
            {modelState.loading && (
              <button
                type="button"
                onClick={() => localLlmEngine.cancelDownload()}
                className="min-h-[40px] rounded-lg border border-red-500/40 px-3.5 py-2 text-xs font-medium text-red-300 hover:bg-red-500/10"
              >
                Cancel Download
              </button>
            )}
            {modelState.loaded && (
              <>
                <button
                  type="button"
                  disabled={testingAi}
                  onClick={handleTestAi}
                  className="inline-flex min-h-[40px] items-center gap-1.5 rounded-lg bg-[#1A73E8] px-3.5 py-2 text-xs font-medium text-white hover:bg-[#1B66C9] disabled:opacity-50"
                >
                  <Play className="h-3.5 w-3.5" />
                  <span>{testingAi ? 'Testing...' : 'Test AI'}</span>
                </button>
                <button
                  type="button"
                  onClick={() => {
                    setTestOutput(null);
                    localLlmEngine.unload();
                  }}
                  className="inline-flex min-h-[40px] items-center gap-1.5 rounded-lg border border-[#3C4043] bg-[#131314] px-3.5 py-2 text-xs font-medium text-slate-200 hover:border-slate-600"
                >
                  <PowerOff className="h-3.5 w-3.5" />
                  <span>Unload Model & Free RAM</span>
                </button>
              </>
            )}
          </div>
        </div>

        {testOutput && (
          <div className="mt-3 rounded-lg border border-[#3C4043] bg-[#131314] px-3.5 py-2.5 font-mono text-xs text-slate-200">
            {testOutput}
          </div>
        )}

        {modelState.loading && (
          <div className="mt-4 space-y-1.5">
            <div className="h-2 w-full overflow-hidden rounded-full bg-slate-800">
              <div
                className="h-full bg-blue-500 transition-all duration-200"
                style={{ width: `${modelState.progress}%` }}
              />
            </div>
            <p className="font-mono text-xs tabular-nums text-slate-400">{modelState.progress}%</p>
          </div>
        )}
      </section>

      {feedback && (
        <div className="flex items-center justify-between rounded-lg border border-[#3C4043] bg-[#18191B] px-4 py-3 text-xs text-slate-200">
          <span>{feedback}</span>
          <button type="button" onClick={() => setFeedback(null)} aria-label="Dismiss message">
            <X className="h-4 w-4 text-slate-400" />
          </button>
        </div>
      )}

      {/* Import Local GGUF + Generation Parameters */}
      <div className="grid grid-cols-1 gap-6 lg:grid-cols-12">
        <section className="space-y-4 rounded-xl border border-[#2E3033] bg-[#1E1F20] p-5 lg:col-span-6">
          <div className="space-y-1">
            <h2 className="text-sm font-semibold text-white">Import Local GGUF File (Offline)</h2>
            <p className="text-xs text-slate-400">
              Verify binary GGUF magic header, tensor metadata, and 6GB RAM compatibility before loading into local memory.
            </p>
          </div>

          <input
            ref={fileInputRef}
            type="file"
            accept=".gguf"
            onChange={handleFileInspect}
            className="hidden"
          />
          <button
            type="button"
            onClick={() => fileInputRef.current?.click()}
            className="flex min-h-[84px] w-full flex-col items-center justify-center gap-2 rounded-lg border border-dashed border-[#3C4043] bg-[#131314] p-4 text-xs text-slate-300 transition-colors hover:border-blue-500 hover:text-white"
          >
            <HardDriveUpload className="h-5 w-5 text-blue-400" />
            <span>Select a local .gguf model file from device storage</span>
          </button>

          {inspectedHeader && (
            <div
              className={`rounded-lg border p-3.5 text-xs space-y-2 ${
                inspectedHeader.info.valid
                  ? 'border-emerald-500/40 bg-emerald-500/10 text-emerald-100'
                  : 'border-red-500/40 bg-red-500/10 text-red-100'
              }`}
            >
              <div className="flex items-center justify-between font-medium">
                <span>{inspectedHeader.fileName}</span>
                <span className="font-mono">
                  {inspectedHeader.info.valid ? `GGUF v${inspectedHeader.info.version}` : 'Invalid'}
                </span>
              </div>
              {inspectedHeader.info.valid ? (
                <>
                  <p className="font-mono text-[11px] tabular-nums">
                    Tensors: {inspectedHeader.info.tensorCount} · KV entries:{' '}
                    {inspectedHeader.info.metadataKvCount} · Est. RAM:{' '}
                    {inspectedHeader.info.estimatedRamMb} MB
                  </p>
                  <p>{inspectedHeader.info.compatibilityNote}</p>
                  <button
                    type="button"
                    onClick={handleLoadInspected}
                    className="inline-flex min-h-[36px] items-center gap-1.5 rounded-md bg-[#1A73E8] px-3 py-1.5 font-medium text-white hover:bg-[#1B66C9]"
                  >
                    <CheckCircle2 className="h-3.5 w-3.5" />
                    <span>Load Into Local Runtime</span>
                  </button>
                </>
              ) : (
                <p>{inspectedHeader.info.error}</p>
              )}
            </div>
          )}

          {/* Local llama-server / Ollama Bridge */}
          <form onSubmit={handleConnectEndpoint} className="space-y-2 border-t border-[#2E3033] pt-4">
            <div className="flex items-center gap-1.5 text-xs font-medium text-slate-200">
              <Link2 className="h-3.5 w-3.5 text-slate-400" />
              <span>Connect Native Local Runtime (Termux llama-server / Ollama)</span>
            </div>
            <div className="flex gap-2">
              <input
                type="url"
                value={endpointInput}
                onChange={(e) => setEndpointInput(e.target.value)}
                placeholder="http://127.0.0.1:8080"
                aria-label="Local llama-server or Ollama URL"
                className="flex-1 rounded-lg border border-[#3C4043] bg-[#131314] px-3 py-2 font-mono text-xs text-white"
              />
              <button
                type="submit"
                className="min-h-[38px] rounded-lg bg-slate-800 px-3.5 py-2 text-xs font-medium text-white hover:bg-slate-700"
              >
                Connect
              </button>
            </div>
          </form>
        </section>

        {/* Context, Temperature & Memory Controls */}
        <section className="space-y-4 rounded-xl border border-[#2E3033] bg-[#1E1F20] p-5 lg:col-span-6">
          <div className="flex items-center gap-2">
            <Sliders className="h-4 w-4 text-blue-400" />
            <h2 className="text-sm font-semibold text-white">Generation & 6GB RAM Controls</h2>
          </div>

          <div className="space-y-3.5 text-xs">
            <label className="block space-y-1.5">
              <div className="flex justify-between">
                <span className="text-slate-300">Context Length (n_ctx)</span>
                <span className="font-mono tabular-nums text-white">{config.contextLength} tokens</span>
              </div>
              <input
                type="range"
                min={512}
                max={8192}
                step={512}
                value={config.contextLength}
                onChange={(e) => handleUpdateConfig({ contextLength: Number(e.target.value) })}
                className="w-full accent-blue-500"
              />
              <span className="block text-[11px] text-slate-500">
                Keep at 2048–4096 on 6GB Android devices to cap KV cache RAM overhead.
              </span>
            </label>

            <label className="block space-y-1.5">
              <div className="flex justify-between">
                <span className="text-slate-300">Temperature</span>
                <span className="font-mono tabular-nums text-white">{config.temperature.toFixed(2)}</span>
              </div>
              <input
                type="range"
                min={0}
                max={1.2}
                step={0.05}
                value={config.temperature}
                onChange={(e) => handleUpdateConfig({ temperature: Number(e.target.value) })}
                className="w-full accent-blue-500"
              />
            </label>

            <div className="grid grid-cols-2 gap-4">
              <label className="block space-y-1">
                <span className="text-slate-300">Max Output Tokens</span>
                <input
                  type="number"
                  min={64}
                  max={4096}
                  value={config.maxTokens}
                  onChange={(e) => handleUpdateConfig({ maxTokens: Number(e.target.value) })}
                  className="w-full rounded-lg border border-[#3C4043] bg-[#131314] px-3 py-2 font-mono text-white"
                />
              </label>

              <label className="block space-y-1">
                <span className="text-slate-300">CPU Threads</span>
                <input
                  type="number"
                  min={1}
                  max={8}
                  value={config.threads}
                  onChange={(e) => handleUpdateConfig({ threads: Number(e.target.value) })}
                  className="w-full rounded-lg border border-[#3C4043] bg-[#131314] px-3 py-2 font-mono text-white"
                />
              </label>
            </div>
          </div>
        </section>
      </div>

      {/* Curated Quantized GGUF Catalog */}
      <section className="rounded-xl border border-[#2E3033] bg-[#1E1F20]">
        <div className="border-b border-[#2E3033] px-5 py-4">
          <h2 className="text-sm font-semibold text-white">Quantized GGUF Models (6GB RAM Curated)</h2>
          <p className="text-xs text-slate-400">
            Open-source GGUF weights cached directly on-device for offline inference after first download.
          </p>
        </div>

        <div className="divide-y divide-slate-800/80">
          {GGUF_MODEL_CATALOG.map((item) => {
            const isLoaded = modelState.modelId === item.id && modelState.loaded;
            return (
              <div
                key={item.id}
                className="flex flex-col gap-3 px-5 py-4 sm:flex-row sm:items-center sm:justify-between"
              >
                <div className="space-y-1">
                  <div className="flex flex-wrap items-center gap-2">
                    <h3 className="text-sm font-semibold text-white">{item.name}</h3>
                    <span className="font-mono text-xs text-slate-400">
                      {item.quantization} · {item.sizeMb} MB · Est. {item.estimatedRamMb} MB RAM
                    </span>
                  </div>
                  <p className="text-xs text-slate-400">{item.description}</p>
                  <p className="font-mono text-[11px] text-slate-500">
                    {item.ramTier6Gb} for 6GB RAM · {item.license} · {item.languages.join(', ')} · {item.hfRepo}
                  </p>
                </div>

                <div className="shrink-0">
                  {isLoaded ? (
                    <span className="inline-flex items-center gap-1.5 font-mono text-xs text-emerald-400">
                      <CheckCircle2 className="h-4 w-4" />
                      <span>Active</span>
                    </span>
                  ) : (
                    <button
                      type="button"
                      disabled={offlineMode || modelState.loading}
                      onClick={() => setPendingDownload(item)}
                      className="inline-flex min-h-[40px] items-center gap-1.5 rounded-lg bg-[#1A73E8] px-3.5 py-2 text-xs font-medium text-white hover:bg-[#1B66C9] disabled:opacity-40 whitespace-nowrap"
                    >
                      <Download className="h-3.5 w-3.5" />
                      <span>{offlineMode ? 'Offline Blocked' : 'Download & Load'}</span>
                    </button>
                  )}
                </div>
              </div>
            );
          })}
        </div>
      </section>

      {/* External Download Permission Gate */}
      {pendingDownload && (
        <div className="fixed inset-0 z-50 flex items-center justify-center bg-black/70 p-4">
          <div className="w-full max-w-md space-y-4 rounded-xl border border-amber-500/40 bg-[#1E1F20] p-5">
            <div className="flex items-center gap-2 text-amber-300">
              <ShieldAlert className="h-5 w-5" />
              <h3 className="text-base font-semibold text-white">Approve External Model Download</h3>
            </div>
            <p className="text-xs leading-relaxed text-slate-300">
              Download <span className="font-semibold text-white">{pendingDownload.name}</span> (
              <span className="font-mono">{pendingDownload.sizeMb} MB</span>, {pendingDownload.license})
              from <span className="font-mono text-blue-300">{pendingDownload.hfRepo}</span>? Once cached,
              this model executes 100% offline.
            </p>
            <div className="flex justify-end gap-2">
              <button
                type="button"
                onClick={() => setPendingDownload(null)}
                className="rounded-lg border border-[#3C4043] px-3.5 py-2 text-xs text-slate-300"
              >
                Cancel
              </button>
              <button
                type="button"
                onClick={handleConfirmCatalogDownload}
                className="rounded-lg bg-[#1A73E8] px-4 py-2 text-xs font-medium text-white hover:bg-[#1B66C9]"
              >
                Approve Download
              </button>
            </div>
          </div>
        </div>
      )}
    </div>
  );
}
