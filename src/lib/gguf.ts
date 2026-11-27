import type { GgufHeaderInfo, GgufModelCatalogItem } from '../types';

export const ANDROID_6GB_SAFE_MODEL_RAM_MB = 2600;
export const ANDROID_6GB_MAX_MODEL_RAM_MB = 3400;

/**
 * Curated open-source, permissively licensed quantized GGUF models suitable for
 * 6GB RAM Android devices and local WebAssembly / llama.cpp execution.
 */
export const GGUF_MODEL_CATALOG: GgufModelCatalogItem[] = [
  {
    id: 'smollm2-135m-q4',
    name: 'SmolLM2 135M Instruct',
    family: 'SmolLM2',
    parameters: '135M',
    quantization: 'Q4_K_M',
    sizeMb: 105,
    estimatedRamMb: 280,
    contextLength: 2048,
    license: 'Apache-2.0',
    hfRepo: 'bartowski/SmolLM2-135M-Instruct-GGUF',
    hfFile: 'SmolLM2-135M-Instruct-Q4_K_M.gguf',
    downloadUrl:
      'https://huggingface.co/bartowski/SmolLM2-135M-Instruct-GGUF/resolve/main/SmolLM2-135M-Instruct-Q4_K_M.gguf',
    ramTier6Gb: 'Recommended',
    languages: ['English'],
    description:
      'Ultra-compact fast test model for instant offline verification and minimal RAM footprint on 6GB Android devices.',
  },
  {
    id: 'qwen25-coder-05b-q4',
    name: 'Qwen2.5-Coder 0.5B Instruct',
    family: 'Qwen2.5-Coder',
    parameters: '0.5B',
    quantization: 'Q4_K_M',
    sizeMb: 398,
    estimatedRamMb: 780,
    contextLength: 4096,
    license: 'Apache-2.0',
    hfRepo: 'Qwen/Qwen2.5-Coder-0.5B-Instruct-GGUF',
    hfFile: 'qwen2.5-coder-0.5b-instruct-q4_k_m.gguf',
    downloadUrl:
      'https://huggingface.co/Qwen/Qwen2.5-Coder-0.5B-Instruct-GGUF/resolve/main/qwen2.5-coder-0.5b-instruct-q4_k_m.gguf',
    ramTier6Gb: 'Recommended',
    languages: ['English', 'Tamil', 'Code'],
    description:
      'Primary fast coding assistant for 6GB smartphones. Supports multi-language code synthesis and quick refactoring.',
  },
  {
    id: 'qwen25-coder-15b-q4',
    name: 'Qwen2.5-Coder 1.5B Instruct',
    family: 'Qwen2.5-Coder',
    parameters: '1.5B',
    quantization: 'Q4_K_M',
    sizeMb: 1120,
    estimatedRamMb: 1850,
    contextLength: 4096,
    license: 'Apache-2.0',
    hfRepo: 'Qwen/Qwen2.5-Coder-1.5B-Instruct-GGUF',
    hfFile: 'qwen2.5-coder-1.5b-instruct-q4_k_m.gguf',
    downloadUrl:
      'https://huggingface.co/Qwen/Qwen2.5-Coder-1.5B-Instruct-GGUF/resolve/main/qwen2.5-coder-1.5b-instruct-q4_k_m.gguf',
    ramTier6Gb: 'Recommended',
    languages: ['English', 'Tamil', 'Code'],
    description:
      'Sweet-spot autonomous coding and debugging model for 6GB Android devices with balanced speed and reasoning accuracy.',
  },
  {
    id: 'llama-32-1b-q4',
    name: 'Llama 3.2 1B Instruct',
    family: 'Llama 3.2',
    parameters: '1B',
    quantization: 'Q4_K_M',
    sizeMb: 808,
    estimatedRamMb: 1380,
    contextLength: 4096,
    license: 'Llama-3.2 Community',
    hfRepo: 'bartowski/Llama-3.2-1B-Instruct-GGUF',
    hfFile: 'Llama-3.2-1B-Instruct-Q4_K_M.gguf',
    downloadUrl:
      'https://huggingface.co/bartowski/Llama-3.2-1B-Instruct-GGUF/resolve/main/Llama-3.2-1B-Instruct-Q4_K_M.gguf',
    ramTier6Gb: 'Recommended',
    languages: ['English', 'General'],
    description:
      'Low-latency mobile conversational model optimized for Android ARM64 NEON quantization.',
  },
  {
    id: 'qwen25-coder-3b-q4',
    name: 'Qwen2.5-Coder 3B Instruct',
    family: 'Qwen2.5-Coder',
    parameters: '3B',
    quantization: 'Q4_K_M',
    sizeMb: 2100,
    estimatedRamMb: 3150,
    contextLength: 4096,
    license: 'Qwen Research',
    hfRepo: 'Qwen/Qwen2.5-Coder-3B-Instruct-GGUF',
    hfFile: 'qwen2.5-coder-3b-instruct-q4_k_m.gguf',
    downloadUrl:
      'https://huggingface.co/Qwen/Qwen2.5-Coder-3B-Instruct-GGUF/resolve/main/qwen2.5-coder-3b-instruct-q4_k_m.gguf',
    ramTier6Gb: 'Tight',
    languages: ['English', 'Tamil', 'Code'],
    description:
      'Highest local coding accuracy for 6GB devices; requires closing background apps and keeping context <= 4096 tokens.',
  },
];

/**
 * Estimates total runtime RAM required (model weights + KV cache + runtime overhead)
 * for a given GGUF file size and context length on 6GB Android hardware.
 */
export function estimateModelRamMb(fileSizeBytes: number, contextLength = 2048): number {
  const weightsMb = fileSizeBytes / (1024 * 1024);
  const kvCacheMb = Math.round((contextLength / 1024) * 48);
  const runtimeOverheadMb = 180;
  return Math.round(weightsMb * 1.18 + kvCacheMb + runtimeOverheadMb);
}

/**
 * Parses the binary header of a GGUF file (spec v1/v2/v3) to verify authenticity
 * and evaluate compatibility with 6GB RAM Android devices.
 *
 * GGUF Header Layout (Little-Endian):
 * - bytes 0..3:  magic "GGUF" (0x47, 0x47, 0x55, 0x46)
 * - bytes 4..7:  uint32 version (1, 2, or 3)
 * - bytes 8..15: uint64 tensor_count (v2/v3) or uint32 (v1)
 * - bytes 16..23: uint64 metadata_kv_count (v2/v3) or uint32 (v1)
 */
export function parseGgufHeader(buffer: ArrayBuffer, totalFileSizeBytes?: number): GgufHeaderInfo {
  const byteLength = totalFileSizeBytes ?? buffer.byteLength;
  if (buffer.byteLength < 24) {
    return {
      valid: false,
      error: 'File is smaller than the minimum 24-byte GGUF header.',
      magic: '',
      version: 0,
      tensorCount: 0,
      metadataKvCount: 0,
      fileSizeBytes: byteLength,
      estimatedRamMb: 0,
      compatible6Gb: false,
      compatibilityNote: 'Invalid file format',
    };
  }

  const view = new DataView(buffer);
  const magic = String.fromCharCode(
    view.getUint8(0),
    view.getUint8(1),
    view.getUint8(2),
    view.getUint8(3),
  );

  if (magic !== 'GGUF') {
    return {
      valid: false,
      error: `Invalid magic bytes "${magic.replace(/[^\x20-\x7e]/g, '?')}". Expected "GGUF".`,
      magic,
      version: 0,
      tensorCount: 0,
      metadataKvCount: 0,
      fileSizeBytes: byteLength,
      estimatedRamMb: 0,
      compatible6Gb: false,
      compatibilityNote: 'Not a valid GGUF model container',
    };
  }

  const version = view.getUint32(4, true);
  if (version < 1 || version > 3) {
    return {
      valid: false,
      error: `Unsupported GGUF version ${version}. Supported versions are 1, 2, and 3.`,
      magic,
      version,
      tensorCount: 0,
      metadataKvCount: 0,
      fileSizeBytes: byteLength,
      estimatedRamMb: 0,
      compatible6Gb: false,
      compatibilityNote: `Unsupported GGUF v${version}`,
    };
  }

  let tensorCount = 0;
  let metadataKvCount = 0;
  if (version === 1) {
    tensorCount = view.getUint32(8, true);
    metadataKvCount = view.getUint32(12, true);
  } else {
    tensorCount = Number(view.getBigUint64(8, true));
    metadataKvCount = Number(view.getBigUint64(16, true));
  }

  const estimatedRamMb = estimateModelRamMb(byteLength, 2048);
  const compatible6Gb = estimatedRamMb <= ANDROID_6GB_MAX_MODEL_RAM_MB;

  let compatibilityNote = 'Recommended for 6GB RAM Android devices';
  if (estimatedRamMb > ANDROID_6GB_MAX_MODEL_RAM_MB) {
    compatibilityNote = `Exceeds 6GB RAM safe threshold (~${estimatedRamMb} MB estimated). Use Q4_K_M or smaller quantization.`;
  } else if (estimatedRamMb > ANDROID_6GB_SAFE_MODEL_RAM_MB) {
    compatibilityNote = `Tight fit on 6GB RAM (~${estimatedRamMb} MB estimated). Close background apps and limit context to 2048–4096.`;
  }

  return {
    valid: true,
    magic,
    version,
    tensorCount,
    metadataKvCount,
    fileSizeBytes: byteLength,
    estimatedRamMb,
    compatible6Gb,
    compatibilityNote,
  };
}
