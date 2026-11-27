import {
  AlertTriangle,
  BookmarkPlus,
  Database,
  ExternalLink,
  Globe,
  Plus,
  Search,
  Trash2,
} from 'lucide-react';
import { useEffect, useState } from 'react';
import { apiFetch } from '../lib/api';
import type { KnowledgeEntry, RagMatch, ResearchResult } from '../types';

interface KnowledgeViewProps {
  offlineMode: boolean;
  onRefreshSystem: () => Promise<void>;
}

const CATEGORIES: Array<{ id: string; label: string }> = [
  { id: 'all', label: 'All Memory' },
  { id: 'architecture', label: 'Architecture' },
  { id: 'decision', label: 'Coding Decisions' },
  { id: 'error_solution', label: 'Errors & Solutions' },
  { id: 'documentation', label: 'Documentation' },
  { id: 'preference', label: 'Preferences' },
  { id: 'project', label: 'Project Notes' },
];

export function KnowledgeView({ offlineMode, onRefreshSystem }: KnowledgeViewProps) {
  const [subTab, setSubTab] = useState<'rag' | 'research'>('rag');
  const [category, setCategory] = useState('all');
  const [entries, setEntries] = useState<KnowledgeEntry[]>([]);
  const [ragQuery, setRagQuery] = useState('');
  const [ragMatches, setRagMatches] = useState<RagMatch[]>([]);

  // New Knowledge Entry
  const [title, setTitle] = useState('');
  const [entryCategory, setEntryCategory] = useState<KnowledgeEntry['category']>('architecture');
  const [content, setContent] = useState('');

  // Internet Research Agent
  const [researchQuery, setResearchQuery] = useState('');
  const [researchSource, setResearchSource] = useState<'all' | 'github' | 'npm' | 'huggingface'>('all');
  const [researchResults, setResearchResults] = useState<ResearchResult[]>([]);
  const [researchBusy, setResearchBusy] = useState(false);
  const [researchError, setResearchError] = useState<string | null>(null);
  const [savedNotice, setSavedNotice] = useState<string | null>(null);

  const loadEntries = async (cat = category) => {
    const query = cat !== 'all' ? `?category=${encodeURIComponent(cat)}` : '';
    const list = await apiFetch<KnowledgeEntry[]>(`/api/knowledge${query}`);
    setEntries(list);
  };

  useEffect(() => {
    loadEntries(category).catch(() => undefined);
  }, [category]);

  const handleAddEntry = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!title.trim() || !content.trim()) return;
    await apiFetch('/api/knowledge', {
      method: 'POST',
      body: JSON.stringify({ title: title.trim(), category: entryCategory, content: content.trim() }),
    });
    setTitle('');
    setContent('');
    await loadEntries(category);
    await onRefreshSystem();
  };

  const handleDeleteEntry = async (id: string) => {
    await apiFetch(`/api/knowledge/${encodeURIComponent(id)}`, { method: 'DELETE' });
    await loadEntries(category);
    await onRefreshSystem();
  };

  const handleRagSearch = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!ragQuery.trim()) {
      setRagMatches([]);
      return;
    }
    const res = await apiFetch<{ matches: RagMatch[] }>('/api/knowledge/retrieve', {
      method: 'POST',
      body: JSON.stringify({ query: ragQuery.trim(), topK: 5 }),
    });
    setRagMatches(res.matches);
  };

  const handleResearch = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!researchQuery.trim() || researchBusy) return;
    setResearchBusy(true);
    setResearchError(null);
    setSavedNotice(null);
    try {
      const res = await apiFetch<{ results: ResearchResult[] }>(
        `/api/research/search?q=${encodeURIComponent(researchQuery.trim())}&source=${researchSource}`,
      );
      setResearchResults(res.results);
    } catch (err) {
      setResearchError(err instanceof Error ? err.message : 'Research request failed');
    } finally {
      setResearchBusy(false);
    }
  };

  const handleSaveResearchToMemory = async (item: ResearchResult) => {
    await apiFetch('/api/knowledge', {
      method: 'POST',
      body: JSON.stringify({
        title: `${item.source}: ${item.name}`,
        category: 'documentation',
        sourceUrl: item.url,
        content: `${item.description}\nLicense: ${item.license}\nCompatibility: ${item.compatibility}\nDownload size: ${item.downloadSize}${item.securityWarning ? `\nWarning: ${item.securityWarning}` : ''}`,
      }),
    });
    setSavedNotice(`Saved "${item.name}" to local SQLite Knowledge Base.`);
    await loadEntries('all');
    await onRefreshSystem();
  };

  return (
    <div className="mx-auto max-w-6xl space-y-6 p-4 pb-24 sm:p-6 lg:p-8 lg:pb-10">
      <div className="flex flex-col gap-4 sm:flex-row sm:items-end sm:justify-between">
        <div className="space-y-1">
          <h1 className="text-xl font-semibold text-white">Knowledge Base, RAG & Internet Research</h1>
          <p className="text-xs text-slate-400">
            Persistent SQLite memory with offline TF-IDF/cosine Retrieval-Augmented Generation.
            Retrieving documents injects context into prompts and does not retrain underlying LLM weights.
          </p>
        </div>

        <div className="flex items-center gap-1 rounded-lg border border-[#2E3033] bg-[#1E1F20] p-1 w-fit">
          <button
            type="button"
            onClick={() => setSubTab('rag')}
            className={`inline-flex items-center gap-1.5 rounded-md px-3.5 py-2 text-xs font-medium whitespace-nowrap ${
              subTab === 'rag' ? 'bg-[#1A73E8] text-white' : 'text-slate-400 hover:text-white'
            }`}
          >
            <Database className="h-3.5 w-3.5" />
            <span>Local RAG Memory</span>
          </button>
          <button
            type="button"
            onClick={() => setSubTab('research')}
            className={`inline-flex items-center gap-1.5 rounded-md px-3.5 py-2 text-xs font-medium whitespace-nowrap ${
              subTab === 'research' ? 'bg-[#1A73E8] text-white' : 'text-slate-400 hover:text-white'
            }`}
          >
            <Globe className="h-3.5 w-3.5" />
            <span>Internet Research Agent</span>
          </button>
        </div>
      </div>

      {subTab === 'rag' ? (
        <div className="grid grid-cols-1 gap-6 lg:grid-cols-12">
          {/* Left: RAG Query & Stored Entries */}
          <div className="space-y-5 lg:col-span-7">
            <form
              onSubmit={handleRagSearch}
              className="rounded-xl border border-[#2E3033] bg-[#1E1F20] p-4 space-y-3"
            >
              <label htmlFor="rag-query-input" className="block text-xs font-semibold text-white">
                Test Local Offline Vector Retrieval (RAG)
              </label>
              <div className="flex gap-2">
                <input
                  id="rag-query-input"
                  type="text"
                  value={ragQuery}
                  onChange={(e) => setRagQuery(e.target.value)}
                  placeholder="Query local memory (e.g. 6GB RAM GGUF budget or JGit merge conflict)"
                  className="flex-1 rounded-lg border border-[#3C4043] bg-[#131314] px-3 py-2 text-xs text-white"
                />
                <button
                  type="submit"
                  className="inline-flex min-h-[38px] items-center gap-1.5 rounded-lg bg-[#1A73E8] px-3.5 py-2 text-xs font-medium text-white hover:bg-[#1B66C9]"
                >
                  <Search className="h-3.5 w-3.5" />
                  <span>Retrieve</span>
                </button>
              </div>

              {ragMatches.length > 0 && (
                <div className="space-y-2 border-t border-[#2E3033] pt-3">
                  {ragMatches.map((m) => (
                    <div
                      key={m.entry.id}
                      className="rounded-lg border border-blue-500/30 bg-[#18191B] p-3 text-xs space-y-1"
                    >
                      <div className="flex items-center justify-between gap-2">
                        <span className="font-semibold text-white">{m.entry.title}</span>
                        <span className="font-mono text-blue-300 tabular-nums">
                          Score {(m.score * 100).toFixed(1)}%
                        </span>
                      </div>
                      <p className="text-slate-300">{m.excerpt}</p>
                      <p className="font-mono text-[11px] text-slate-500">
                        Matched terms: {m.matchedTerms.join(', ')}
                      </p>
                    </div>
                  ))}
                </div>
              )}
            </form>

            {/* Category Filters & Stored Memory */}
            <div className="rounded-xl border border-[#2E3033] bg-[#1E1F20]">
              <div className="flex flex-wrap items-center gap-1 border-b border-[#2E3033] p-3">
                {CATEGORIES.map((c) => (
                  <button
                    key={c.id}
                    type="button"
                    onClick={() => setCategory(c.id)}
                    className={`rounded-md px-2.5 py-1.5 text-xs transition-colors ${
                      category === c.id
                        ? 'bg-slate-800 font-medium text-white'
                        : 'text-slate-400 hover:text-slate-200'
                    }`}
                  >
                    {c.label}
                  </button>
                ))}
              </div>

              <div className="divide-y divide-slate-800/80">
                {entries.map((entry) => (
                  <article key={entry.id} className="space-y-1.5 p-4 text-xs">
                    <div className="flex items-start justify-between gap-3">
                      <div>
                        <h3 className="font-semibold text-white">{entry.title}</h3>
                        <p className="font-mono text-[11px] text-slate-500">
                          {entry.category} · Updated {new Date(entry.updatedAt).toLocaleDateString()}
                        </p>
                      </div>
                      <button
                        type="button"
                        aria-label={`Delete memory ${entry.title}`}
                        onClick={() => handleDeleteEntry(entry.id)}
                        className="p-1 text-slate-500 hover:text-red-400"
                      >
                        <Trash2 className="h-3.5 w-3.5" />
                      </button>
                    </div>
                    <p className="leading-relaxed text-slate-300 whitespace-pre-wrap">{entry.content}</p>
                    {entry.sourceUrl && (
                      <a
                        href={entry.sourceUrl}
                        target="_blank"
                        rel="noreferrer"
                        className="inline-flex items-center gap-1 font-mono text-[11px] text-blue-400 hover:underline"
                      >
                        <span>{entry.sourceUrl}</span>
                        <ExternalLink className="h-3 w-3" />
                      </a>
                    )}
                  </article>
                ))}
              </div>
            </div>
          </div>

          {/* Right: Add Persistent Memory */}
          <form
            onSubmit={handleAddEntry}
            className="h-fit space-y-3 rounded-xl border border-[#2E3033] bg-[#1E1F20] p-5 lg:col-span-5"
          >
            <div className="flex items-center gap-2">
              <Plus className="h-4 w-4 text-blue-400" />
              <h2 className="text-sm font-semibold text-white">Store Project Knowledge</h2>
            </div>

            <div className="space-y-1">
              <label htmlFor="kb-title" className="block text-xs text-slate-300">
                Title
              </label>
              <input
                id="kb-title"
                type="text"
                value={title}
                onChange={(e) => setTitle(e.target.value)}
                placeholder="e.g. Room DB Migration Checklist"
                className="w-full rounded-lg border border-[#3C4043] bg-[#131314] px-3 py-2 text-xs text-white"
              />
            </div>

            <div className="space-y-1">
              <label htmlFor="kb-category" className="block text-xs text-slate-300">
                Category
              </label>
              <select
                id="kb-category"
                value={entryCategory}
                onChange={(e) => setEntryCategory(e.target.value as KnowledgeEntry['category'])}
                className="w-full rounded-lg border border-[#3C4043] bg-[#131314] px-3 py-2 text-xs text-white"
              >
                <option value="architecture">Project Architecture</option>
                <option value="decision">Coding Decision</option>
                <option value="error_solution">Error & Solution</option>
                <option value="documentation">Documentation Reference</option>
                <option value="preference">User Preference</option>
                <option value="project">Project Knowledge</option>
              </select>
            </div>

            <div className="space-y-1">
              <label htmlFor="kb-content" className="block text-xs text-slate-300">
                Content
              </label>
              <textarea
                id="kb-content"
                rows={6}
                value={content}
                onChange={(e) => setContent(e.target.value)}
                placeholder="Write technical notes, architecture specifications, or error fixes for offline RAG retrieval..."
                className="w-full rounded-lg border border-[#3C4043] bg-[#131314] p-3 text-xs text-white"
              />
            </div>

            <button
              type="submit"
              disabled={!title.trim() || !content.trim()}
              className="min-h-[40px] w-full rounded-lg bg-[#1A73E8] px-4 py-2 text-xs font-medium text-white hover:bg-[#1B66C9] disabled:opacity-40"
            >
              Save to Local SQLite Memory
            </button>
          </form>
        </div>
      ) : (
        /* INTERNET RESEARCH AGENT */
        <div className="space-y-5">
          {offlineMode && (
            <div className="flex items-center gap-2 rounded-lg border border-amber-500/40 bg-amber-500/10 p-3.5 text-xs text-amber-200">
              <AlertTriangle className="h-4 w-4 shrink-0 text-amber-400" />
              <span>Offline Airgap Mode is enabled in Settings. Disable Offline Mode to query online repositories and registries.</span>
            </div>
          )}

          <form
            onSubmit={handleResearch}
            className="flex flex-col gap-3 rounded-xl border border-[#2E3033] bg-[#1E1F20] p-4 sm:flex-row"
          >
            <input
              type="text"
              value={researchQuery}
              onChange={(e) => setResearchQuery(e.target.value)}
              placeholder="Research libraries, GGUF models, frameworks, docs (e.g. llama.cpp, jgit, qwen coder)"
              aria-label="Internet research query"
              className="flex-1 rounded-lg border border-[#3C4043] bg-[#131314] px-3 py-2 text-xs text-white"
            />
            <select
              aria-label="Research source filter"
              value={researchSource}
              onChange={(e) => setResearchSource(e.target.value as typeof researchSource)}
              className="rounded-lg border border-[#3C4043] bg-[#131314] px-3 py-2 text-xs text-white"
            >
              <option value="all">All Sources</option>
              <option value="github">GitHub Repos</option>
              <option value="npm">npm Packages</option>
              <option value="huggingface">Hugging Face GGUF</option>
            </select>
            <button
              type="submit"
              disabled={offlineMode || researchBusy || !researchQuery.trim()}
              className="min-h-[40px] rounded-lg bg-[#1A73E8] px-4 py-2 text-xs font-medium text-white hover:bg-[#1B66C9] disabled:opacity-40 whitespace-nowrap"
            >
              {researchBusy ? 'Searching...' : 'Search Online'}
            </button>
          </form>

          {researchError && (
            <div className="rounded-lg border border-red-500/40 bg-red-500/10 p-3 text-xs text-red-200">
              {researchError}
            </div>
          )}
          {savedNotice && (
            <div className="rounded-lg border border-emerald-500/40 bg-emerald-500/10 p-3 text-xs text-emerald-200">
              {savedNotice}
            </div>
          )}

          <div className="space-y-3">
            {researchResults.map((item) => (
              <div
                key={item.id}
                className="rounded-xl border border-[#2E3033] bg-[#1E1F20] p-4 text-xs space-y-2"
              >
                <div className="flex flex-wrap items-center justify-between gap-2">
                  <div className="flex items-center gap-2">
                    <span className="font-mono text-blue-400">{item.source}</span>
                    <span aria-hidden="true" className="text-slate-600">·</span>
                    <a
                      href={item.url}
                      target="_blank"
                      rel="noreferrer"
                      className="inline-flex items-center gap-1 text-sm font-semibold text-white hover:text-blue-400"
                    >
                      <span>{item.name}</span>
                      <ExternalLink className="h-3.5 w-3.5" />
                    </a>
                  </div>
                  <button
                    type="button"
                    onClick={() => handleSaveResearchToMemory(item)}
                    className="inline-flex items-center gap-1.5 rounded-lg border border-[#3C4043] bg-[#131314] px-3 py-1.5 text-xs text-slate-200 hover:border-slate-600 hover:text-white"
                  >
                    <BookmarkPlus className="h-3.5 w-3.5" />
                    <span>Save to RAG Memory</span>
                  </button>
                </div>

                <p className="text-slate-300">{item.description}</p>
                <div className="flex flex-wrap items-center gap-2 font-mono text-[11px] text-slate-400">
                  <span>License: {item.license}</span>
                  <span aria-hidden="true">·</span>
                  <span>Size: {item.downloadSize}</span>
                  <span aria-hidden="true">·</span>
                  <span>Compatibility: {item.compatibility}</span>
                  {item.starsOrDownloads && (
                    <>
                      <span aria-hidden="true">·</span>
                      <span>{item.starsOrDownloads}</span>
                    </>
                  )}
                </div>
                {item.securityWarning && (
                  <p className="text-amber-300">Security note: {item.securityWarning}</p>
                )}
              </div>
            ))}
          </div>
        </div>
      )}
    </div>
  );
}
