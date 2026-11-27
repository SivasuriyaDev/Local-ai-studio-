import assert from 'node:assert/strict';
import test from 'node:test';
import { estimateModelRamMb, parseGgufHeader } from './gguf';

function makeValidGgufHeader(version = 3, tensors = 240n, kvCount = 32n): ArrayBuffer {
  const buf = new ArrayBuffer(32);
  const view = new DataView(buf);
  view.setUint8(0, 'G'.charCodeAt(0));
  view.setUint8(1, 'G'.charCodeAt(0));
  view.setUint8(2, 'U'.charCodeAt(0));
  view.setUint8(3, 'F'.charCodeAt(0));
  view.setUint32(4, version, true);
  view.setBigUint64(8, tensors, true);
  view.setBigUint64(16, kvCount, true);
  return buf;
}

test('parseGgufHeader accepts valid GGUF v3 header and computes 6GB RAM compatibility', () => {
  const header = makeValidGgufHeader(3, 291n, 28n);
  const fileSize = 1120 * 1024 * 1024; // 1.12 GB (Qwen2.5-Coder 1.5B Q4_K_M)
  const info = parseGgufHeader(header, fileSize);

  assert.equal(info.valid, true);
  assert.equal(info.magic, 'GGUF');
  assert.equal(info.version, 3);
  assert.equal(info.tensorCount, 291);
  assert.equal(info.metadataKvCount, 28);
  assert.equal(info.compatible6Gb, true);
  assert.ok(info.estimatedRamMb > 1200 && info.estimatedRamMb < 2000);
});

test('parseGgufHeader rejects non-GGUF binary files', () => {
  const buf = new ArrayBuffer(32);
  const view = new DataView(buf);
  view.setUint32(0, 0x504b0304, false); // ZIP magic
  const info = parseGgufHeader(buf);

  assert.equal(info.valid, false);
  assert.match(info.error ?? '', /Invalid magic bytes/);
});

test('parseGgufHeader flags oversized 7B models as incompatible with 6GB RAM Android devices', () => {
  const header = makeValidGgufHeader(3, 400n, 40n);
  const fileSize = 4600 * 1024 * 1024; // 4.6 GB
  const info = parseGgufHeader(header, fileSize);

  assert.equal(info.valid, true);
  assert.equal(info.compatible6Gb, false);
  assert.match(info.compatibilityNote, /Exceeds 6GB RAM/);
});

test('estimateModelRamMb increases with larger context lengths', () => {
  const size = 400 * 1024 * 1024;
  assert.ok(estimateModelRamMb(size, 4096) > estimateModelRamMb(size, 1024));
});
