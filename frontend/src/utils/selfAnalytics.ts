import { API_BASE_URL } from '../api/client';

const VID_KEY = 'workpilot.vid';
let lastTrackedPath = '';

function getAnonymousVisitorId(): string {
  try {
    const existing = window.localStorage.getItem(VID_KEY);
    if (existing && /^[0-9a-f-]{16,40}$/i.test(existing)) {
      return existing;
    }
    const created = crypto.randomUUID();
    window.localStorage.setItem(VID_KEY, created);
    return created;
  } catch {
    return '';
  }
}

/** Sends a lightweight anonymous pageview hit; skips localhost and /wp-ops-stats. */
export function trackSelfPageview(path: string): void {
  try {
    const host = window.location.hostname.toLowerCase();
    if (host === 'localhost' || host === '127.0.0.1' || host === '::1') {
      return;
    }
    if (window.location.pathname.startsWith('/wp-ops-stats') || path.startsWith('/wp-ops-stats')) {
      return;
    }
    const cleanPath = path.startsWith('/') ? path : `/${path}`;
    if (cleanPath === lastTrackedPath) {
      return;
    }
    lastTrackedPath = cleanPath;

    const payload = JSON.stringify({
      path: cleanPath,
      referrer: document.referrer || '',
      vid: getAnonymousVisitorId(),
    });

    void fetch(`${API_BASE_URL}/api/analytics/hit`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: payload,
      keepalive: true,
    }).catch(() => {
      // Never block or surface analytics errors to users.
    });
  } catch {
    // ignore
  }
}
