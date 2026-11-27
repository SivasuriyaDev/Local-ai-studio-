import assert from 'node:assert/strict';
import test from 'node:test';
import type { KnowledgeEntry } from '../types';
import { formatRagContextBlock, retrieveRelevantKnowledge } from './rag';

const SAMPLE_ENTRIES: KnowledgeEntry[] = [
  {
    id: '1',
    title: 'Android 6GB RAM GGUF Quantization',
    category: 'architecture',
    projectId: 'devx-ai-android',
    content: 'Use Q4_K_M quantization with Qwen2.5-Coder 1.5B to stay under 2.6GB RAM on 6GB Android smartphones.',
    sourceUrl: null,
    createdAt: '2026-01-01T00:00:00Z',
    updatedAt: '2026-01-01T00:00:00Z',
  },
  {
    id: '2',
    title: 'GitHub OAuth PKCE Storage',
    category: 'decision',
    projectId: 'devx-ai-android',
    content: 'Store GitHub OAuth2 tokens in Android Keystore EncryptedSharedPreferences and never log them.',
    sourceUrl: null,
    createdAt: '2026-01-01T00:00:00Z',
    updatedAt: '2026-01-01T00:00:00Z',
  },
  {
    id: '3',
    title: 'JGit Merge Conflict Recovery',
    category: 'error_solution',
    projectId: 'devx-ai-android',
    content: 'Stash uncommitted work and fetch origin before resolving non-fast-forward merge conflicts.',
    sourceUrl: null,
    createdAt: '2026-01-01T00:00:00Z',
    updatedAt: '2026-01-01T00:00:00Z',
  },
];

test('retrieveRelevantKnowledge ranks the most relevant memory first', () => {
  const results = retrieveRelevantKnowledge('How should GitHub OAuth tokens be stored securely?', SAMPLE_ENTRIES, 3);
  assert.ok(results.length >= 1);
  assert.equal(results[0].entry.id, '2');
  assert.ok(results[0].score > 0);
});

test('retrieveRelevantKnowledge handles empty query gracefully', () => {
  assert.deepEqual(retrieveRelevantKnowledge('   ', SAMPLE_ENTRIES), []);
});

test('formatRagContextBlock explicitly states retrieval does not retrain model weights', () => {
  const results = retrieveRelevantKnowledge('Q4_K_M Android RAM', SAMPLE_ENTRIES, 2);
  const block = formatRagContextBlock(results);
  assert.match(block, /does not retrain model weights/i);
  assert.match(block, /Android 6GB RAM GGUF Quantization/);
});
