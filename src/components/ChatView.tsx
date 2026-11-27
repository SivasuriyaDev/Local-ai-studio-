import {
  AlertTriangle,
  Database,
  Download,
  Paperclip,
  Plus,
  Send,
  Square,
  Trash2,
  X,
} from 'lucide-react';
import { useEffect, useRef, useState } from 'react';
import { apiFetch } from '../lib/api';
import { type ActiveModelState, localLlmEngine } from '../lib/localLlm';
import { formatRagContextBlock } from '../lib/rag';
import type { ChatAttachment, ChatMessage, ChatSession, NavSection, RagMatch } from '../types';
import { MarkdownRenderer } from './MarkdownRenderer';

interface ChatViewProps {
  modelState: ActiveModelState;
  onNavigate: (section: NavSection) => void;
}

const STARTERS = {
  en: [
    'Explain how Q4_K_M quantization keeps Qwen2.5-Coder within a 6GB Android RAM budget.',
    'Write a Kotlin Jetpack Compose ViewModel using StateFlow and Coroutines.',
    'How should JGit resolve a non-fast-forward push conflict without force pushing?',
  ],
  ta: [
    '6GB RAM Android போனில் GGUF மாடலை ஆஃப்லைனில் எப்படி வேகமாக இயக்குவது?',
    'Kotlin Jetpack Compose-இல் சுத்தமான MVVM கட்டமைப்பை விளக்குக.',
    'Git branch உருவாக்கி Pull Request அனுப்புவது எப்படி?',
  ],
};

const LAST_CHAT_STORAGE_KEY = 'devx_last_chat_session_id';

export function ChatView({ modelState, onNavigate }: ChatViewProps) {
  const [sessions, setSessions] = useState<ChatSession[]>([]);
  const [activeSessionId, setActiveSessionId] = useState<string | null>(() => {
    try {
      return localStorage.getItem(LAST_CHAT_STORAGE_KEY);
    } catch {
      return null;
    }
  });
  const [messages, setMessages] = useState<ChatMessage[]>([]);
  const [language, setLanguage] = useState<'en' | 'ta'>('en');
  const [useRag, setUseRag] = useState(true);
  const [input, setInput] = useState('');
  const [attachments, setAttachments] = useState<ChatAttachment[]>([]);
  const [streamingText, setStreamingText] = useState('');
  const [isGenerating, setIsGenerating] = useState(false);
  const [notice, setNotice] = useState<string | null>(null);
  const abortRef = useRef<AbortController | null>(null);
  const fileInputRef = useRef<HTMLInputElement | null>(null);
  const endRef = useRef<HTMLDivElement | null>(null);

  const loadSessions = async () => {
    const list = await apiFetch<ChatSession[]>('/api/chats');
    setSessions(list);
    if (list.length > 0) {
      let savedId: string | null = null;
      try {
        savedId = localStorage.getItem(LAST_CHAT_STORAGE_KEY);
      } catch {
        savedId = null;
      }
      const preferred =
        list.find((s) => s.id === activeSessionId) ??
        list.find((s) => s.id === savedId) ??
        list[0];
      setActiveSessionId(preferred.id);
      setLanguage(preferred.language);
    }
  };

  useEffect(() => {
    loadSessions().catch(() => undefined);
  }, []);

  useEffect(() => {
    try {
      if (activeSessionId) {
        localStorage.setItem(LAST_CHAT_STORAGE_KEY, activeSessionId);
      } else {
        localStorage.removeItem(LAST_CHAT_STORAGE_KEY);
      }
    } catch {
      // Ignore storage errors
    }
    if (!activeSessionId) {
      setMessages([]);
      return;
    }
    apiFetch<ChatMessage[]>(`/api/chats/${encodeURIComponent(activeSessionId)}/messages`)
      .then(setMessages)
      .catch(() => undefined);
  }, [activeSessionId]);

  useEffect(() => {
    endRef.current?.scrollIntoView({ behavior: 'smooth' });
  }, [messages, streamingText]);

  const createNewSession = async (lang: 'en' | 'ta' = language, title = 'New Conversation') => {
    const created = await apiFetch<ChatSession>('/api/chats', {
      method: 'POST',
      body: JSON.stringify({ title, language: lang }),
    });
    setSessions((prev) => [created, ...prev]);
    setActiveSessionId(created.id);
    setMessages([]);
    setNotice(null);
    return created;
  };

  const handleDeleteSession = async (id: string) => {
    await apiFetch(`/api/chats/${encodeURIComponent(id)}`, { method: 'DELETE' });
    setSessions((prev) => {
      const next = prev.filter((s) => s.id !== id);
      if (activeSessionId === id) {
        setActiveSessionId(next[0]?.id ?? null);
      }
      return next;
    });
  };

  const handleFileAttach = async (e: React.ChangeEvent<HTMLInputElement>) => {
    const files = e.target.files;
    if (!files) return;
    const nextList: ChatAttachment[] = [];
    for (const file of Array.from(files)) {
      const rawBuffer = await file.arrayBuffer();
      let extractedText = '';
      if (file.name.toLowerCase().endsWith('.pdf')) {
        // Extract printable UTF-8/ASCII text streams from PDF locally without cloud upload
        const rawText = new TextDecoder('latin1').decode(rawBuffer);
        const matches = rawText.match(/\(([^()]{3,200})\)/g) ?? [];
        extractedText = matches
          .map((m) => m.slice(1, -1).replace(/\\[rn]/g, ' '))
          .join(' ')
          .slice(0, 6000);
        if (!extractedText.trim()) {
          extractedText = `[PDF file attached: ${file.name}, ${Math.round(file.size / 1024)} KB — compressed stream requires OCR or text copy]`;
        }
      } else {
        extractedText = new TextDecoder('utf-8', { fatal: false }).decode(rawBuffer).slice(0, 8000);
      }
      nextList.push({
        name: file.name,
        type: file.type || 'text/plain',
        size: file.size,
        extractedText,
      });
    }
    setAttachments((prev) => [...prev, ...nextList]);
    e.target.value = '';
  };

  const handleExport = (format: 'md' | 'json') => {
    if (!activeSessionId || messages.length === 0) return;
    const session = sessions.find((s) => s.id === activeSessionId);
    const content =
      format === 'json'
        ? JSON.stringify({ session, messages }, null, 2)
        : `# ${session?.title ?? 'DEVX AI Conversation'}\n\n${messages
            .map((m) => `## ${m.role.toUpperCase()} (${m.createdAt})\n\n${m.content}\n`)
            .join('\n---\n\n')}`;
    const blob = new Blob([content], { type: format === 'json' ? 'application/json' : 'text/markdown' });
    const url = URL.createObjectURL(blob);
    const a = document.createElement('a');
    a.href = url;
    a.download = `devx-chat-${activeSessionId}.${format}`;
    a.click();
    URL.revokeObjectURL(url);
  };

  const handleSend = async (overrideText?: string) => {
    const promptText = (overrideText ?? input).trim();
    if (!promptText || isGenerating) return;
    setNotice(null);

    let sessionId = activeSessionId;
    if (!sessionId) {
      const created = await createNewSession(language, promptText.slice(0, 48));
      sessionId = created.id;
    }

    // Retrieve local RAG context if enabled
    let ragContext = '';
    let ragSources: string[] = [];
    if (useRag) {
      try {
        const res = await apiFetch<{ matches: RagMatch[] }>('/api/knowledge/retrieve', {
          method: 'POST',
          body: JSON.stringify({ query: promptText, topK: 3 }),
        });
        if (res.matches.length > 0) {
          ragContext = formatRagContextBlock(res.matches);
          ragSources = res.matches.map((m) => m.entry.title);
        }
      } catch {
        // Proceed without RAG if retrieval fails
      }
    }

    // Persist user message to SQLite
    const savedUserMsg = await apiFetch<ChatMessage>(
      `/api/chats/${encodeURIComponent(sessionId)}/messages`,
      {
        method: 'POST',
        body: JSON.stringify({
          role: 'user',
          content: promptText,
          attachments: attachments.length > 0 ? attachments : undefined,
        }),
      },
    );
    setMessages((prev) => [...prev, savedUserMsg]);
    setInput('');
    const usedAttachments = [...attachments];
    setAttachments([]);

    // Strict honesty rule: Never simulate AI if no local model is loaded
    if (!modelState.loaded) {
      setNotice(
        'No local GGUF model is loaded. DEVX AI never simulates AI answers — open AI Models to load a quantized GGUF model or connect a local llama-server.',
      );
      return;
    }

    setIsGenerating(true);
    setStreamingText('');
    abortRef.current = new AbortController();

    try {
      const systemPrompt = [
        'You are DEVX AI, a local offline software engineering assistant running on-device.',
        language === 'ta'
          ? 'Respond clearly in Tamil (தமிழ்) while keeping code identifiers and technical snippets accurate.'
          : 'Respond clearly and concisely in English with clean, accurate code examples.',
        ragContext,
      ]
        .filter(Boolean)
        .join('\n\n');

      const attachmentContext =
        usedAttachments.length > 0
          ? `\n\nAttached files:\n${usedAttachments
              .map((a) => `--- ${a.name} ---\n${a.extractedText}`)
              .join('\n\n')}`
          : '';

      const historyMessages = [...messages, savedUserMsg].slice(-8).map((m, idx, arr) => ({
        role: m.role as 'user' | 'assistant' | 'system',
        content: idx === arr.length - 1 ? `${m.content}${attachmentContext}` : m.content,
      }));

      const fullReply = await localLlmEngine.streamChat(
        [{ role: 'system', content: systemPrompt }, ...historyMessages],
        (_delta, full) => setStreamingText(full),
        abortRef.current.signal,
      );

      const finalContent = fullReply.trim() || '(Generation stopped before producing output.)';
      const savedAssistant = await apiFetch<ChatMessage>(
        `/api/chats/${encodeURIComponent(sessionId)}/messages`,
        {
          method: 'POST',
          body: JSON.stringify({
            role: 'assistant',
            content: finalContent,
            ragSources: ragSources.length > 0 ? ragSources : undefined,
            modelUsed: modelState.modelName,
          }),
        },
      );
      setMessages((prev) => [...prev, savedAssistant]);
      setStreamingText('');
      loadSessions().catch(() => undefined);
    } catch (err) {
      const msg = err instanceof Error ? err.message : 'Local inference error';
      setNotice(msg);
    } finally {
      setIsGenerating(false);
      abortRef.current = null;
    }
  };

  return (
    <div className="flex h-[calc(100vh-52px)] flex-col lg:flex-row">
      {/* Sessions Sidebar */}
      <aside className="flex w-full flex-col border-b border-[#2E3033] bg-[#18191B] lg:w-64 lg:border-r lg:border-b-0">
        <div className="flex items-center justify-between gap-2 border-b border-[#2E3033] p-3">
          <button
            type="button"
            onClick={() => createNewSession()}
            className="inline-flex min-h-[40px] flex-1 items-center justify-center gap-1.5 rounded-lg bg-[#1A73E8] px-3 py-2 text-xs font-medium text-white transition-colors hover:bg-[#1B66C9]"
          >
            <Plus className="h-4 w-4" />
            <span>New Chat</span>
          </button>
          <div className="flex items-center rounded-lg border border-[#2E3033] bg-[#1E1F20] p-0.5">
            <button
              type="button"
              onClick={() => setLanguage('en')}
              className={`rounded-md px-2.5 py-1.5 text-xs font-medium transition-colors ${
                language === 'en' ? 'bg-slate-700 text-white' : 'text-slate-400 hover:text-white'
              }`}
            >
              EN
            </button>
            <button
              type="button"
              onClick={() => setLanguage('ta')}
              className={`rounded-md px-2.5 py-1.5 text-xs font-medium transition-colors ${
                language === 'ta' ? 'bg-slate-700 text-white' : 'text-slate-400 hover:text-white'
              }`}
            >
              தமிழ்
            </button>
          </div>
        </div>

        <div className="flex max-h-36 gap-1 overflow-x-auto p-2 lg:max-h-none lg:flex-1 lg:flex-col lg:overflow-y-auto">
          {sessions.length === 0 ? (
            <p className="p-3 text-xs text-slate-500">No saved conversations yet.</p>
          ) : (
            sessions.map((s) => (
              <div
                key={s.id}
                className={`group flex items-center justify-between gap-2 rounded-lg px-3 py-2 text-xs transition-colors ${
                  activeSessionId === s.id
                    ? 'bg-[#282A2C] text-white'
                    : 'text-slate-400 hover:bg-[#131823] hover:text-slate-200'
                }`}
              >
                <button
                  type="button"
                  onClick={() => {
                    setActiveSessionId(s.id);
                    setLanguage(s.language);
                  }}
                  className="min-w-0 flex-1 truncate text-left"
                >
                  {s.title}
                </button>
                <button
                  type="button"
                  aria-label={`Delete conversation ${s.title}`}
                  onClick={() => handleDeleteSession(s.id)}
                  className="shrink-0 p-1 text-slate-500 opacity-70 hover:text-red-400 hover:opacity-100"
                >
                  <Trash2 className="h-3.5 w-3.5" />
                </button>
              </div>
            ))
          )}
        </div>
      </aside>

      {/* Main Chat Pane */}
      <div className="flex min-h-0 flex-1 flex-col bg-[#131314]">
        {/* Toolbar */}
        <div className="flex flex-wrap items-center justify-between gap-2 border-b border-[#2E3033] px-4 py-2.5 text-xs">
          <div className="flex items-center gap-3 text-slate-400">
            <span className="font-medium text-slate-200">
              {modelState.loaded ? modelState.modelName : 'No local model loaded'}
            </span>
            <span aria-hidden="true">·</span>
            <label className="inline-flex cursor-pointer items-center gap-1.5 text-slate-300">
              <input
                type="checkbox"
                checked={useRag}
                onChange={(e) => setUseRag(e.target.checked)}
                className="rounded border-[#3C4043] bg-slate-900 accent-blue-500"
              />
              <Database className="h-3.5 w-3.5 text-slate-400" />
              <span>Local RAG Memory</span>
            </label>
          </div>

          <div className="flex items-center gap-2">
            <button
              type="button"
              onClick={() => handleExport('md')}
              disabled={messages.length === 0}
              className="inline-flex items-center gap-1 rounded-md border border-[#2E3033] px-2.5 py-1 text-slate-300 hover:border-[#3C4043] hover:text-white disabled:opacity-40"
            >
              <Download className="h-3.5 w-3.5" />
              <span>Export MD</span>
            </button>
            <button
              type="button"
              onClick={() => handleExport('json')}
              disabled={messages.length === 0}
              className="inline-flex items-center gap-1 rounded-md border border-[#2E3033] px-2.5 py-1 text-slate-300 hover:border-[#3C4043] hover:text-white disabled:opacity-40"
            >
              <Download className="h-3.5 w-3.5" />
              <span>JSON</span>
            </button>
          </div>
        </div>

        {/* Honest Model Requirement Banner */}
        {!modelState.loaded && (
          <div className="flex flex-wrap items-center justify-between gap-3 border-b border-amber-500/30 bg-amber-500/10 px-4 py-3 text-xs text-amber-200">
            <div className="flex items-center gap-2">
              <AlertTriangle className="h-4 w-4 shrink-0 text-amber-400" />
              <span>
                No local GGUF model is loaded. DEVX AI runs strictly on-device and never simulates AI
                replies.
              </span>
            </div>
            <button
              type="button"
              onClick={() => onNavigate('models')}
              className="rounded-md bg-amber-500/20 px-3 py-1.5 font-medium text-amber-100 hover:bg-amber-500/30 whitespace-nowrap shrink-0"
            >
              Open AI Models
            </button>
          </div>
        )}

        {/* Message List */}
        <div className="flex-1 space-y-5 overflow-y-auto p-4 sm:p-6">
          {messages.length === 0 && !streamingText ? (
            <div className="mx-auto max-w-2xl space-y-6 py-8">
              <div className="space-y-1.5">
                <h2 className="text-lg font-semibold text-white">
                  {language === 'ta' ? 'DEVX AI உள்ளூர் உரையாடல்' : 'Local Offline AI Assistant'}
                </h2>
                <p className="text-sm text-slate-400">
                  {language === 'ta'
                    ? 'தமிழ் மற்றும் ஆங்கிலத்தில் நிரலாக்கம், பிழை திருத்தம், மற்றும் ஆவண பகுப்பாய்வு செய்யுங்கள்.'
                    : 'Ask engineering questions, analyze attached PDF or source documents, and inject local SQLite RAG memory.'}
                </p>
              </div>
              <div className="grid grid-cols-1 gap-2.5">
                {STARTERS[language].map((starter) => (
                  <button
                    key={starter}
                    type="button"
                    onClick={() => setInput(starter)}
                    className="rounded-lg border border-[#2E3033] bg-[#1E1F20] p-3.5 text-left text-sm text-slate-300 transition-colors hover:border-[#3C4043] hover:text-white"
                  >
                    {starter}
                  </button>
                ))}
              </div>
            </div>
          ) : (
            <div className="mx-auto max-w-3xl space-y-5">
              {messages.map((msg) => (
                <article
                  key={msg.id}
                  className={`rounded-xl border p-4 ${
                    msg.role === 'user'
                      ? 'border-[#2E3033] bg-[#1E1F20]'
                      : 'border-[#2E3033]/80 bg-[#18191B]'
                  }`}
                >
                  <div className="mb-2 flex flex-wrap items-center gap-2 text-xs text-slate-400">
                    <span className="font-semibold text-slate-200">
                      {msg.role === 'user' ? 'You' : 'DEVX AI'}
                    </span>
                    {msg.modelUsed && (
                      <>
                        <span aria-hidden="true">·</span>
                        <span className="font-mono">{msg.modelUsed}</span>
                      </>
                    )}
                    {msg.ragSources && msg.ragSources.length > 0 && (
                      <>
                        <span aria-hidden="true">·</span>
                        <span>RAG: {msg.ragSources.join(', ')}</span>
                      </>
                    )}
                  </div>
                  <MarkdownRenderer content={msg.content} />
                  {msg.attachments && msg.attachments.length > 0 && (
                    <div className="mt-2.5 flex flex-wrap gap-2 text-xs text-slate-400 font-mono">
                      {msg.attachments.map((att, idx) => (
                        <span key={idx}>
                          Attached: {att.name} ({Math.max(1, Math.round(att.size / 1024))} KB)
                        </span>
                      ))}
                    </div>
                  )}
                </article>
              ))}

              {streamingText && (
                <article className="rounded-xl border border-blue-500/30 bg-[#18191B] p-4">
                  <div className="mb-2 text-xs font-semibold text-blue-300">
                    DEVX AI · Streaming from {modelState.modelName}
                  </div>
                  <MarkdownRenderer content={streamingText} />
                </article>
              )}
              <div ref={endRef} />
            </div>
          )}
        </div>

        {/* Notice */}
        {notice && (
          <div className="mx-4 mb-2 flex items-center justify-between gap-3 rounded-lg border border-amber-500/40 bg-amber-500/10 px-3.5 py-2.5 text-xs text-amber-200">
            <span>{notice}</span>
            <button
              type="button"
              onClick={() => setNotice(null)}
              aria-label="Dismiss notice"
              className="text-amber-300 hover:text-white"
            >
              <X className="h-4 w-4" />
            </button>
          </div>
        )}

        {/* Composer */}
        <div className="border-t border-[#2E3033] bg-[#18191B] p-3 pb-20 lg:p-4 lg:pb-4">
          <div className="mx-auto max-w-3xl space-y-2">
            {attachments.length > 0 && (
              <div className="flex flex-wrap items-center gap-3 text-xs text-slate-300 font-mono">
                {attachments.map((att, i) => (
                  <span key={i} className="inline-flex items-center gap-1.5">
                    <span>{att.name}</span>
                    <button
                      type="button"
                      aria-label={`Remove ${att.name}`}
                      onClick={() => setAttachments((prev) => prev.filter((_, idx) => idx !== i))}
                      className="text-slate-500 hover:text-red-400"
                    >
                      <X className="h-3.5 w-3.5" />
                    </button>
                  </span>
                ))}
              </div>
            )}

            <div className="flex items-end gap-2">
              <input
                ref={fileInputRef}
                type="file"
                multiple
                accept=".txt,.md,.pdf,.kt,.java,.py,.ts,.tsx,.js,.json,.xml,.gradle,.kts,.cpp,.h"
                onChange={handleFileAttach}
                className="hidden"
              />
              <button
                type="button"
                aria-label="Attach document or source file"
                onClick={() => fileInputRef.current?.click()}
                className="inline-flex min-h-[44px] min-w-[44px] items-center justify-center rounded-lg border border-[#3C4043] bg-[#1E1F20] text-slate-300 hover:border-slate-600 hover:text-white"
              >
                <Paperclip className="h-4 w-4" />
              </button>

              <textarea
                rows={2}
                value={input}
                onChange={(e) => setInput(e.target.value)}
                onKeyDown={(e) => {
                  if (e.key === 'Enter' && !e.shiftKey) {
                    e.preventDefault();
                    handleSend();
                  }
                }}
                placeholder={
                  language === 'ta'
                    ? 'தமிழ் அல்லது ஆங்கிலத்தில் கேள்வி கேளுங்கள்...'
                    : 'Ask a technical question, attach a PDF/code file, or instruct DEVX AI...'
                }
                aria-label="Chat message input"
                className="flex-1 resize-none rounded-lg border border-[#3C4043] bg-[#1E1F20] px-3.5 py-2.5 text-sm text-white placeholder-slate-500 focus:border-blue-500 focus:outline-none"
              />

              {isGenerating ? (
                <button
                  type="button"
                  onClick={() => abortRef.current?.abort()}
                  aria-label="Stop generation"
                  className="inline-flex min-h-[44px] items-center gap-1.5 rounded-lg bg-red-600 px-4 py-2 text-sm font-medium text-white hover:bg-red-500"
                >
                  <Square className="h-4 w-4" />
                  <span>Stop</span>
                </button>
              ) : (
                <button
                  type="button"
                  onClick={() => handleSend()}
                  disabled={!input.trim()}
                  aria-label="Send message"
                  className="inline-flex min-h-[44px] items-center gap-1.5 rounded-lg bg-[#1A73E8] px-4 py-2 text-sm font-medium text-white transition-colors hover:bg-[#1B66C9] disabled:opacity-40"
                >
                  <Send className="h-4 w-4" />
                  <span>Send</span>
                </button>
              )}
            </div>
          </div>
        </div>
      </div>
    </div>
  );
}
