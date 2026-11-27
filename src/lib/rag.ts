import type { KnowledgeEntry, RagMatch } from '../types';

const STOP_WORDS = new Set([
  'the',
  'and',
  'for',
  'with',
  'that',
  'this',
  'from',
  'are',
  'was',
  'were',
  'have',
  'has',
  'had',
  'not',
  'but',
  'what',
  'all',
  'can',
  'your',
  'into',
  'about',
  'when',
  'how',
  'use',
  'using',
]);

/**
 * Tokenizes text into normalized terms while preserving technical identifiers
 * (e.g., kotlin, llama.cpp, jgit, room, qwen2.5) and Tamil Unicode syllables.
 */
export function tokenizeText(input: string): string[] {
  if (!input.trim()) return [];
  const matches = input.toLowerCase().match(/[\p{L}\p{N}_.-]{2,}/gu) ?? [];
  return matches
    .map((token) => token.replace(/^[._-]+|[._-]+$/g, ''))
    .filter((token) => token.length >= 2 && !STOP_WORDS.has(token));
}

export function buildTermFrequency(tokens: string[]): Map<string, number> {
  const tf = new Map<string, number>();
  for (const token of tokens) {
    tf.set(token, (tf.get(token) ?? 0) + 1);
  }
  return tf;
}

/**
 * Local TF-IDF + cosine similarity retrieval over KnowledgeEntry documents.
 * Runs completely offline without external embedding APIs.
 */
export function retrieveRelevantKnowledge(
  query: string,
  entries: KnowledgeEntry[],
  topK = 5,
): RagMatch[] {
  const queryTokens = tokenizeText(query);
  if (queryTokens.length === 0 || entries.length === 0) {
    return [];
  }

  const docTokensList = entries.map((entry) => {
    const combined = `${entry.title} ${entry.title} ${entry.category} ${entry.content}`;
    return tokenizeText(combined);
  });

  const docCount = entries.length;
  const df = new Map<string, number>();
  for (const tokens of docTokensList) {
    const unique = new Set(tokens);
    for (const term of unique) {
      df.set(term, (df.get(term) ?? 0) + 1);
    }
  }

  const idf = (term: string) => Math.log((docCount + 1) / ((df.get(term) ?? 0) + 1)) + 1;

  const queryTf = buildTermFrequency(queryTokens);
  const queryVec = new Map<string, number>();
  let queryNormSq = 0;
  for (const [term, count] of queryTf.entries()) {
    const weight = (1 + Math.log(count)) * idf(term);
    queryVec.set(term, weight);
    queryNormSq += weight * weight;
  }
  const queryNorm = Math.sqrt(queryNormSq) || 1;

  const matches: RagMatch[] = [];

  for (let i = 0; i < entries.length; i++) {
    const entry = entries[i];
    const docTf = buildTermFrequency(docTokensList[i]);
    let dot = 0;
    let docNormSq = 0;
    const matchedTerms: string[] = [];

    for (const [term, count] of docTf.entries()) {
      const weight = (1 + Math.log(count)) * idf(term);
      docNormSq += weight * weight;
      const qWeight = queryVec.get(term);
      if (qWeight !== undefined) {
        dot += weight * qWeight;
        matchedTerms.push(term);
      }
    }

    if (dot <= 0) continue;

    const docNorm = Math.sqrt(docNormSq) || 1;
    const score = Number((dot / (queryNorm * docNorm)).toFixed(4));

    matches.push({
      entry,
      score,
      matchedTerms: matchedTerms.slice(0, 6),
      excerpt: extractBestExcerpt(entry.content, matchedTerms),
    });
  }

  return matches.sort((a, b) => b.score - a.score).slice(0, topK);
}

function extractBestExcerpt(content: string, matchedTerms: string[]): string {
  const clean = content.replace(/\s+/g, ' ').trim();
  if (clean.length <= 200) return clean;
  const lower = clean.toLowerCase();
  let bestIdx = 0;
  for (const term of matchedTerms) {
    const idx = lower.indexOf(term);
    if (idx !== -1) {
      bestIdx = Math.max(0, idx - 48);
      break;
    }
  }
  const slice = clean.slice(bestIdx, bestIdx + 200).trim();
  return `${bestIdx > 0 ? '...' : ''}${slice}${bestIdx + 200 < clean.length ? '...' : ''}`;
}

export function formatRagContextBlock(matches: RagMatch[]): string {
  if (matches.length === 0) return '';
  const sections = matches.map(
    (m, i) =>
      `[Memory #${i + 1}: ${m.entry.title} (${m.entry.category}, relevance ${(m.score * 100).toFixed(0)}%)]\n${m.entry.content.slice(0, 600)}`,
  );
  return `Retrieved local knowledge base context (RAG — does not retrain model weights):\n\n${sections.join('\n\n')}`;
}
