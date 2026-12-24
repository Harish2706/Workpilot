import type { ApiErrorBody } from '../types';

export const API_BASE_URL = (
  import.meta.env.VITE_API_BASE_URL || 'http://localhost:8080'
).replace(/\/+$/, '');

const REQUEST_TIMEOUT_MS = 75_000;
const WORKSPACE_STORAGE_KEY = 'workpilot.workspaceId';

export type ApiHealthState = 'warming' | 'ready' | 'offline';

let warmedUpPromise: Promise<ApiHealthState> | null = null;

/** Fires a single silent, non-blocking GET /api/ping on load so Render is hot before the first action. */
export function warmUpApi(): Promise<ApiHealthState> {
  if (warmedUpPromise) return warmedUpPromise;
  warmedUpPromise = fetch(`${API_BASE_URL}/api/ping`, {
    method: 'GET',
    cache: 'no-store',
  })
    .then((res) => (res.ok ? 'ready' : 'offline') as ApiHealthState)
    .catch(() => 'offline' as ApiHealthState);
  return warmedUpPromise;
}

export class ApiError extends Error {
  readonly status: number;

  constructor(status: number, message: string) {
    super(message);
    this.name = 'ApiError';
    this.status = status;
  }
}

export function getWorkspaceId(): string {
  try {
    const existing = window.localStorage.getItem(WORKSPACE_STORAGE_KEY);
    if (existing && /^[0-9a-f-]{36}$/i.test(existing)) {
      return existing;
    }
    const created = crypto.randomUUID();
    window.localStorage.setItem(WORKSPACE_STORAGE_KEY, created);
    return created;
  } catch {
    return '00000000-0000-4000-8000-000000000001';
  }
}

export async function apiRequest<T>(path: string, init?: RequestInit): Promise<T> {
  const method = (init?.method ?? 'GET').toUpperCase();
  const canRetry = method === 'GET';
  const maxAttempts = canRetry ? 2 : 1;

  for (let attempt = 1; attempt <= maxAttempts; attempt++) {
    const controller = new AbortController();
    const externalSignal = init?.signal;
    const onExternalAbort = () => controller.abort();
    if (externalSignal) {
      if (externalSignal.aborted) {
        controller.abort();
      } else {
        externalSignal.addEventListener('abort', onExternalAbort, { once: true });
      }
    }
    const timeoutId = window.setTimeout(() => controller.abort(), REQUEST_TIMEOUT_MS);
    const isFormData = init?.body instanceof FormData;

    try {
      const response = await fetch(`${API_BASE_URL}${path}`, {
        ...init,
        headers: {
          Accept: 'application/json',
          'X-Workspace-Id': getWorkspaceId(),
          ...(!isFormData && init?.body ? { 'Content-Type': 'application/json' } : {}),
          ...init?.headers,
        },
        signal: controller.signal,
      });

      if (!response.ok) {
        const transient = response.status === 429 || response.status === 502 || response.status === 503 || response.status === 504;
        if (canRetry && attempt < maxAttempts && transient) {
          await new Promise((r) => window.setTimeout(r, 1200));
          continue;
        }
        let message = `Request failed (${response.status})`;
        try {
          const body = (await response.json()) as Partial<ApiErrorBody>;
          if (typeof body.message === 'string' && body.message.trim().length > 0) {
            message = body.message;
          }
        } catch {
          // Keep status fallback when error body isn't JSON.
        }
        throw new ApiError(response.status, message);
      }

      if (response.status === 204) {
        return undefined as T;
      }
      return (await response.json()) as T;
    } catch (error) {
      if (error instanceof ApiError) {
        throw error;
      }
      if (canRetry && attempt < maxAttempts) {
        await new Promise((r) => window.setTimeout(r, 1200));
        continue;
      }
      if (error instanceof DOMException && error.name === 'AbortError') {
        throw new ApiError(
          0,
          'The server is taking too long to respond (free-tier cold starts can take 30–60s). Please retry.',
        );
      }
      throw new ApiError(
        0,
        'Unable to reach WorkPilot API. Confirm the backend is running and CORS allows this origin.',
      );
    } finally {
      window.clearTimeout(timeoutId);
      if (externalSignal) {
        externalSignal.removeEventListener('abort', onExternalAbort);
      }
    }
  }

  throw new ApiError(0, 'Unable to reach WorkPilot API.');
}

export function formatBytes(bytes: number): string {
  if (bytes < 1024) return `${bytes} B`;
  if (bytes < 1024 * 1024) return `${(bytes / 1024).toFixed(1)} KB`;
  return `${(bytes / (1024 * 1024)).toFixed(2)} MB`;
}
