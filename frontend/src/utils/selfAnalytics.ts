import { API_BASE_URL } from '../api/client';

const VID_KEY = 'workpilot.vid';
const VID_COOKIE = 'wp_vid';
export const IGNORE_ANALYTICS_KEY = 'wp_ignore_analytics';
const SESSION_ID_KEY = 'workpilot.sid';
const SESSION_LAST_KEY = 'workpilot.sid.lastAt';
const SESSION_START_KEY = 'workpilot.sid.startedAt';
const SESSION_TIMEOUT_MS = 30 * 60 * 1000; // 30-min inactivity timeout
const HEARTBEAT_MS = 30 * 1000; // lightweight 30s visible heartbeat
const DEDUPE_MS = 2_000;

const EXCLUDED_PATHS = new Set([
  '/sitemap.xml',
  '/robots.txt',
  '/wp-metrics',
  '/favicon.ico',
  '/favicon.svg',
  '/manifest.json',
]);

let lastTrackedPath = '';
let lastTrackedAt = 0;
let heartbeatTimer: number | null = null;
let lifecycleBound = false;

function isLocalhost(): boolean {
  const host = window.location.hostname.toLowerCase();
  return host === 'localhost' || host === '127.0.0.1' || host === '::1';
}

function isIgnoredBrowser(): boolean {
  try {
    if (navigator.webdriver === true) return true;
    return window.localStorage.getItem(IGNORE_ANALYTICS_KEY) === '1';
  } catch {
    return false;
  }
}

export function isAnalyticsIgnored(): boolean {
  try {
    return window.localStorage.getItem(IGNORE_ANALYTICS_KEY) === '1';
  } catch {
    return false;
  }
}

export function setAnalyticsIgnored(ignore: boolean): void {
  try {
    if (ignore) window.localStorage.setItem(IGNORE_ANALYTICS_KEY, '1');
    else window.localStorage.removeItem(IGNORE_ANALYTICS_KEY);
  } catch {
    // ignore storage errors
  }
}

function isExcludedPath(path: string): boolean {
  return (
    window.location.pathname.startsWith('/wp-ops-stats') ||
    path.startsWith('/wp-ops-stats') ||
    path.startsWith('/api/') ||
    EXCLUDED_PATHS.has(path.toLowerCase())
  );
}

function collectEndpoint(): string {
  // Neutral first-party Vercel rewrite on workpilotwp.in avoids ad-blocker drops.
  const host = window.location.hostname.toLowerCase();
  if (host === 'workpilotwp.in' || host === 'www.workpilotwp.in') {
    return '/wp-metrics';
  }
  return `${API_BASE_URL}/api/stats/collect`;
}

function readCookie(name: string): string {
  try {
    const match = document.cookie.match(new RegExp(`(?:^|; )${name}=([^;]+)`));
    return match ? decodeURIComponent(match[1]) : '';
  } catch {
    return '';
  }
}

function writeCookie(name: string, value: string): void {
  try {
    const secureFlag = window.location.protocol === 'https:' ? '; Secure' : '';
    document.cookie = `${name}=${encodeURIComponent(value)}; path=/; max-age=31536000; SameSite=Lax${secureFlag}`;
  } catch {
    // ignore
  }
}

function getAnonymousVisitorId(): string {
  let fromStorage = '';
  let fromCookie = '';
  try {
    fromStorage = window.localStorage.getItem(VID_KEY) || '';
  } catch {
    fromStorage = '';
  }
  fromCookie = readCookie(VID_COOKIE);

  const validRe = /^[0-9a-f-]{16,40}$/i;
  const chosen = validRe.test(fromStorage)
    ? fromStorage
    : validRe.test(fromCookie)
      ? fromCookie
      : '';

  if (chosen) {
    // Sync both stores cleanly if one was cleared.
    if (fromStorage !== chosen) {
      try { window.localStorage.setItem(VID_KEY, chosen); } catch { /* ignore */ }
    }
    if (fromCookie !== chosen) {
      writeCookie(VID_COOKIE, chosen);
    }
    return chosen;
  }

  try {
    const created = crypto.randomUUID();
    try { window.localStorage.setItem(VID_KEY, created); } catch { /* ignore */ }
    writeCookie(VID_COOKIE, created);
    return created;
  } catch {
    return '';
  }
}

function dispatchCollect(payloadObj: Record<string, unknown>, preferBeacon = true): void {
  const url = collectEndpoint();
  const body = JSON.stringify(payloadObj);
  if (preferBeacon && navigator.sendBeacon) {
    try {
      const blob = new Blob([body], { type: 'text/plain' });
      if (navigator.sendBeacon(url, blob)) return;
    } catch {
      // fall through to fetch keepalive
    }
  }
  void fetch(url, {
    method: 'POST',
    headers: { 'Content-Type': 'text/plain' },
    body,
    keepalive: true,
  }).catch(() => {});
}

function getOrStartSession(path: string): { sessionId: string; isNew: boolean; durationSeconds: number } {
  const now = Date.now();
  try {
    const existingId = window.sessionStorage.getItem(SESSION_ID_KEY);
    const lastAt = Number(window.sessionStorage.getItem(SESSION_LAST_KEY) || '0');
    const startedAt = Number(window.sessionStorage.getItem(SESSION_START_KEY) || '0');

    if (existingId && startedAt > 0 && now - lastAt < SESSION_TIMEOUT_MS) {
      window.sessionStorage.setItem(SESSION_LAST_KEY, String(now));
      return {
        sessionId: existingId,
        isNew: false,
        durationSeconds: Math.max(0, Math.round((now - startedAt) / 1000)),
      };
    }

    const created = crypto.randomUUID();
    window.sessionStorage.setItem(SESSION_ID_KEY, created);
    window.sessionStorage.setItem(SESSION_START_KEY, String(now));
    window.sessionStorage.setItem(SESSION_LAST_KEY, String(now));
    dispatchCollect({
      kind: 'session',
      type: 'session_start',
      vid: getAnonymousVisitorId(),
      sessionId: created,
      path: path.startsWith('/') ? path : `/${path}`,
      durationSeconds: 0,
    });
    return { sessionId: created, isNew: true, durationSeconds: 0 };
  } catch {
    return { sessionId: '', isNew: false, durationSeconds: 0 };
  }
}

function flushCurrentSession(type: 'heartbeat' | 'end'): void {
  if (isLocalhost() || isIgnoredBrowser()) return;
  try {
    const sid = window.sessionStorage.getItem(SESSION_ID_KEY);
    const startedAt = Number(window.sessionStorage.getItem(SESSION_START_KEY) || '0');
    if (!sid || !startedAt) return;
    const durationSeconds = Math.max(0, Math.round((Date.now() - startedAt) / 1000));
    window.sessionStorage.setItem(SESSION_LAST_KEY, String(Date.now()));
    dispatchCollect({
      kind: 'session',
      type,
      vid: getAnonymousVisitorId(),
      sessionId: sid,
      path: lastTrackedPath || '/',
      durationSeconds,
    });
  } catch {
    // ignore
  }
}

function ensureLifecycleListeners(): void {
  if (lifecycleBound) return;
  lifecycleBound = true;

  heartbeatTimer = window.setInterval(() => {
    if (document.visibilityState === 'visible') {
      flushCurrentSession('heartbeat');
    }
  }, HEARTBEAT_MS);

  document.addEventListener('visibilitychange', () => {
    if (document.visibilityState === 'hidden') {
      flushCurrentSession('end');
    }
  });

  window.addEventListener('pagehide', () => {
    flushCurrentSession('end');
    if (heartbeatTimer !== null) {
      window.clearInterval(heartbeatTimer);
      heartbeatTimer = null;
    }
  });
}

/** Sends a lightweight anonymous first-party pageview hit via /wp-metrics. */
export function trackSelfPageview(path: string): void {
  try {
    if (isLocalhost() || isIgnoredBrowser()) return;
    const cleanPath = path.startsWith('/') ? path : `/${path}`;
    if (isExcludedPath(cleanPath)) return;

    const now = Date.now();
    // Deduplicate rapid React StrictMode double-mounts & accidental same-route reloads within 2s.
    if (cleanPath === lastTrackedPath && now - lastTrackedAt < DEDUPE_MS) {
      return;
    }
    lastTrackedPath = cleanPath;
    lastTrackedAt = now;

    const vid = getAnonymousVisitorId();
    const { sessionId } = getOrStartSession(cleanPath);
    ensureLifecycleListeners();

    dispatchCollect({
      kind: 'hit',
      path: cleanPath,
      referrer: document.referrer || '',
      vid,
      sessionId,
    });
  } catch {
    // ignore
  }
}
