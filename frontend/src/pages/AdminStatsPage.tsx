import { useEffect, useState, type FormEvent } from 'react';
import { API_BASE_URL } from '../api/client';

interface Totals {
  pageviews: number;
  uniqueVisitors: number;
}

interface DailyPoint {
  day: string;
  pageviews: number;
  uniqueVisitors: number;
}

interface PathStat {
  path: string;
  pageviews: number;
  uniqueVisitors: number;
}

interface ReferrerStat {
  referrerHost: string;
  hits: number;
}

interface SummaryResponse {
  days: number;
  today: Totals;
  rangeTotals: Totals;
  dailySeries: DailyPoint[];
  topPaths: PathStat[];
  topReferrers: ReferrerStat[];
}

const SESSION_KEY = 'workpilot.adminAnalyticsKey';

export function AdminStatsPage() {
  const [adminKeyInput, setAdminKeyInput] = useState('');
  const [activeKey, setActiveKey] = useState<string>(() => {
    try {
      return window.sessionStorage.getItem(SESSION_KEY) ?? '';
    } catch {
      return '';
    }
  });
  const [days, setDays] = useState<number>(7);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [summary, setSummary] = useState<SummaryResponse | null>(null);

  // Add noindex, nofollow dynamically so search engines never index this unlinked page.
  useEffect(() => {
    const meta = document.createElement('meta');
    meta.name = 'robots';
    meta.content = 'noindex, nofollow';
    document.head.appendChild(meta);
    const prevTitle = document.title;
    document.title = 'WorkPilot Stats';
    return () => {
      meta.remove();
      document.title = prevTitle;
    };
  }, []);

  async function fetchSummary(key: string, rangeDays: number) {
    setLoading(true);
    setError(null);
    try {
      const response = await fetch(`${API_BASE_URL}/api/admin/analytics/summary?days=${rangeDays}`, {
        method: 'GET',
        headers: {
          Accept: 'application/json',
          'X-Admin-Key': key,
        },
        cache: 'no-store',
      });
      if (response.status === 401 || response.status === 403) {
        setSummary(null);
        setError('Invalid or missing Admin Key (or ADMIN_ANALYTICS_KEY is not set on Render).');
        return;
      }
      if (!response.ok) {
        setError(`Could not load stats (${response.status}).`);
        return;
      }
      const data = (await response.json()) as SummaryResponse;
      setSummary(data);
    } catch {
      setError('Unable to reach backend API. Try again shortly.');
    } finally {
      setLoading(false);
    }
  }

  useEffect(() => {
    if (activeKey) {
      void fetchSummary(activeKey, days);
    }
  }, [activeKey, days]);

  function handleUnlock(e: FormEvent) {
    e.preventDefault();
    const trimmed = adminKeyInput.trim();
    if (!trimmed) return;
    try {
      window.sessionStorage.setItem(SESSION_KEY, trimmed);
    } catch {
      // ignore storage restrictions
    }
    setActiveKey(trimmed);
    setAdminKeyInput('');
  }

  function handleLock() {
    try {
      window.sessionStorage.removeItem(SESSION_KEY);
    } catch {
      // ignore
    }
    setActiveKey('');
    setSummary(null);
    setError(null);
  }

  const maxDailyPv = summary
    ? Math.max(1, ...summary.dailySeries.map((d) => d.pageviews))
    : 1;

  return (
    <div className="mx-auto max-w-4xl space-y-6 px-4 py-8 sm:px-6">
      <div className="flex flex-wrap items-center justify-between gap-3 border-b-2 border-[#171717] pb-4">
        <div>
          <h1 className="text-2xl font-bold tracking-tight">Ops Stats</h1>
          <p className="font-mono-wp mt-0.5 text-[11px] text-neutral-500">
            Private owner analytics · session-only key
          </p>
        </div>

        {activeKey && (
          <div className="flex flex-wrap items-center gap-2">
            <div className="inline-flex border-2 border-[#171717] bg-white">
              {[7, 14, 30].map((d, idx) => (
                <button
                  key={d}
                  type="button"
                  onClick={() => setDays(d)}
                  className={`font-mono-wp px-2.5 py-1 text-[11px] font-bold ${
                    idx > 0 ? 'border-l-2 border-[#171717]' : ''
                  } ${days === d ? 'bg-[#ffdf38]' : 'hover:bg-neutral-100'}`}
                >
                  {d}d
                </button>
              ))}
            </div>
            <button
              type="button"
              disabled={loading}
              onClick={() => void fetchSummary(activeKey, days)}
              className="wp-btn wp-btn-secondary py-1.5 text-xs"
            >
              {loading ? 'Loading…' : 'Refresh'}
            </button>
            <button
              type="button"
              onClick={handleLock}
              className="wp-btn wp-btn-danger py-1.5 text-xs"
            >
              Lock / Clear Key
            </button>
          </div>
        )}
      </div>

      {!activeKey ? (
        <form onSubmit={handleUnlock} className="wp-card mx-auto max-w-md space-y-4 p-6">
          <div>
            <h2 className="text-lg font-bold">Enter Admin Key</h2>
            <p className="mt-1 text-xs text-neutral-600">
              Stored only in this browser tab&apos;s sessionStorage and sent as{' '}
              <code className="font-mono-wp">X-Admin-Key</code>.
            </p>
          </div>
          <input
            type="password"
            value={adminKeyInput}
            onChange={(e) => setAdminKeyInput(e.target.value)}
            placeholder="ADMIN_ANALYTICS_KEY"
            autoComplete="off"
            aria-label="Admin Analytics Key"
            className="wp-input"
            required
          />
          <button type="submit" className="wp-btn wp-btn-primary w-full">
            Unlock Stats
          </button>
        </form>
      ) : (
        <div className="space-y-6">
          {error && (
            <div role="alert" className="border-2 border-[#171717] bg-[#ff8d63] p-3 text-xs font-bold">
              {error}
            </div>
          )}

          {summary && (
            <>
              <div className="grid gap-4 sm:grid-cols-2 lg:grid-cols-4">
                <div className="wp-card-sm p-4">
                  <p className="font-mono-wp text-[10px] font-bold uppercase text-neutral-500">
                    Today Pageviews
                  </p>
                  <p className="mt-1 text-3xl font-bold">{summary.today.pageviews}</p>
                </div>
                <div className="wp-card-sm p-4">
                  <p className="font-mono-wp text-[10px] font-bold uppercase text-neutral-500">
                    Today Unique
                  </p>
                  <p className="mt-1 text-3xl font-bold">{summary.today.uniqueVisitors}</p>
                </div>
                <div className="wp-card-sm p-4">
                  <p className="font-mono-wp text-[10px] font-bold uppercase text-neutral-500">
                    {summary.days}d Pageviews
                  </p>
                  <p className="mt-1 text-3xl font-bold">{summary.rangeTotals.pageviews}</p>
                </div>
                <div className="wp-card-sm p-4">
                  <p className="font-mono-wp text-[10px] font-bold uppercase text-neutral-500">
                    {summary.days}d Unique
                  </p>
                  <p className="mt-1 text-3xl font-bold">{summary.rangeTotals.uniqueVisitors}</p>
                </div>
              </div>

              {/* Daily series */}
              <div className="wp-card space-y-3 p-5">
                <h2 className="text-base font-bold">Daily Activity ({summary.days}d, UTC)</h2>
                <div className="overflow-x-auto">
                  <table className="w-full text-left text-xs">
                    <thead className="font-mono-wp border-b-2 border-[#171717] text-[10px] uppercase text-neutral-500">
                      <tr>
                        <th className="py-2 pr-3">Day</th>
                        <th className="py-2 pr-3">Pageviews</th>
                        <th className="py-2 pr-3">Unique</th>
                        <th className="w-1/2 py-2">Trend</th>
                      </tr>
                    </thead>
                    <tbody className="divide-y divide-neutral-200 font-mono-wp">
                      {summary.dailySeries.map((point) => (
                        <tr key={point.day}>
                          <td className="py-2 pr-3 whitespace-nowrap">{point.day}</td>
                          <td className="py-2 pr-3 font-bold">{point.pageviews}</td>
                          <td className="py-2 pr-3">{point.uniqueVisitors}</td>
                          <td className="py-2">
                            <div className="h-3 w-full bg-neutral-100">
                              <div
                                className="h-full bg-[#171717]"
                                style={{ width: `${Math.round((point.pageviews / maxDailyPv) * 100)}%` }}
                              />
                            </div>
                          </td>
                        </tr>
                      ))}
                    </tbody>
                  </table>
                </div>
              </div>

              <div className="grid gap-5 md:grid-cols-2">
                <div className="wp-card space-y-3 p-5">
                  <h2 className="text-base font-bold">Top Paths</h2>
                  {summary.topPaths.length === 0 ? (
                    <p className="text-xs text-neutral-500">No hits recorded yet.</p>
                  ) : (
                    <table className="w-full text-left text-xs">
                      <thead className="font-mono-wp border-b border-neutral-300 text-[10px] uppercase text-neutral-500">
                        <tr>
                          <th className="py-1.5 pr-2">Path</th>
                          <th className="py-1.5 pr-2">Views</th>
                          <th className="py-1.5">Unique</th>
                        </tr>
                      </thead>
                      <tbody className="divide-y divide-neutral-200 font-mono-wp">
                        {summary.topPaths.map((p) => (
                          <tr key={p.path}>
                            <td className="py-1.5 pr-2 font-bold">{p.path}</td>
                            <td className="py-1.5 pr-2">{p.pageviews}</td>
                            <td className="py-1.5">{p.uniqueVisitors}</td>
                          </tr>
                        ))}
                      </tbody>
                    </table>
                  )}
                </div>

                <div className="wp-card space-y-3 p-5">
                  <h2 className="text-base font-bold">Top Referrers</h2>
                  {summary.topReferrers.length === 0 ? (
                    <p className="text-xs text-neutral-500">No external referrers yet.</p>
                  ) : (
                    <table className="w-full text-left text-xs">
                      <thead className="font-mono-wp border-b border-neutral-300 text-[10px] uppercase text-neutral-500">
                        <tr>
                          <th className="py-1.5 pr-2">Host</th>
                          <th className="py-1.5">Hits</th>
                        </tr>
                      </thead>
                      <tbody className="divide-y divide-neutral-200 font-mono-wp">
                        {summary.topReferrers.map((r) => (
                          <tr key={r.referrerHost}>
                            <td className="py-1.5 pr-2 font-bold">{r.referrerHost}</td>
                            <td className="py-1.5">{r.hits}</td>
                          </tr>
                        ))}
                      </tbody>
                    </table>
                  )}
                </div>
              </div>
            </>
          )}
        </div>
      )}
    </div>
  );
}
