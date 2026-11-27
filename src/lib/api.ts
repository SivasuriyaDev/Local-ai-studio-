let memorySessionId: string | null = null;

export function setMemorySessionId(id: string | null): void {
  if (id) memorySessionId = id;
}

export function getMemorySessionId(): string | null {
  return memorySessionId;
}

export async function apiFetch<T>(url: string, options: RequestInit = {}): Promise<T> {
  const headers = new Headers(options.headers);
  if (options.body && !headers.has('Content-Type')) {
    headers.set('Content-Type', 'application/json');
  }
  if (memorySessionId) {
    headers.set('X-DEVX-Session', memorySessionId);
  }

  const res = await fetch(url, {
    ...options,
    headers,
    credentials: 'include',
  });

  const text = await res.text();
  let data: unknown = null;
  try {
    data = text ? JSON.parse(text) : null;
  } catch {
    data = { message: text };
  }

  if (data && typeof data === 'object' && 'sessionId' in data) {
    const sid = (data as { sessionId?: unknown }).sessionId;
    if (typeof sid === 'string') setMemorySessionId(sid);
  }

  if (!res.ok) {
    const errObj = data as { error?: string; requiresApproval?: boolean; destructiveReason?: string } | null;
    const error = new Error(errObj?.error || `Request failed (${res.status})`) as Error & {
      status?: number;
      requiresApproval?: boolean;
      destructiveReason?: string;
    };
    error.status = res.status;
    error.requiresApproval = errObj?.requiresApproval;
    error.destructiveReason = errObj?.destructiveReason;
    throw error;
  }

  return data as T;
}
