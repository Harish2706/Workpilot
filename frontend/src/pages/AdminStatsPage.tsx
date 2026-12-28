import { useEffect, useState, type FormEvent } from 'react';
import { API_BASE_URL } from '../api/client';
import { isAnalyticsIgnored, setAnalyticsIgnored } from '../utils/selfAnalytics';

interface Totals {
  pageviews: number;
  uniqueVisitors: number;
  returningVisitors: number;
  avgSessionSeconds: number | null;
}

interface DailyPoint {
  day: string;
  pageviews: number;
  uniqueVisitors: number;
  returningVisitors: number;
  avgSessionSeconds: number | null;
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
  botHitsToday?: number;
  botHitsRange?: number;
}

interface ReviewItem {
  id: number;
  rating: number | null;
  message: string;
  pageUrl: string | null;
  createdAt: string;
}

interface ReviewsResponse {
  totalReviews: number;
  averageRating: number | null;
  items: ReviewItem[];
}

type ReviewFilter = 'all' | '5' | 'low';

const SESSION_KEY = 'workpilot.adminAnalyticsKey';

function formatDuration(seconds: number | null | undefined): string {
  if (seconds === null || seconds === undefined || Number.isNaN(seconds) || seconds <= 0) {
    return '—';
  }
  const rounded = Math.round(seconds);
  const mins = Math.floor(rounded / 60);
  const secs = rounded % 60;
  return mins > 0 ? `${mins}m ${secs}s` : `${secs}s`;
}

function renderStars(rating: number | null): string {
  if (!rating) return 'No rating';
  return '★'.repeat(rating) + '☆'.repeat(Math.max(0, 5 - rating));
}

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

  const [reviews, setReviews] = useState<ReviewsResponse | null>(null);
  const [reviewFilter, setReviewFilter] = useState<ReviewFilter>('all');
  const [archivingId, setArchivingId] = useState<number | null>(null);
  const [ignoringSelf, setIgnoringSelf] = useState<boolean>(() => isAnalyticsIgnored());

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

  async function fetchDashboard(key: string, rangeDays: number, filter: ReviewFilter) {
    setLoading(true);
    setError(null);
    try {
      const [statsRes, reviewsRes] = await Promise.all([
        fetch(`${API_BASE_URL}/api/admin/analytics/summary?days=${rangeDays}`, {
          method: 'GET',
          headers: { Accept: 'application/json', 'X-Admin-Key': key },
          cache: 'no-store',
        }),
        fetch(`${API_BASE_URL}/api/admin/analytics/reviews?filter=${filter}`, {
          method: 'GET',
          headers: { Accept: 'application/json', 'X-Admin-Key': key },
          cache: 'no-store',
        }),
      ]);

      if (statsRes.status === 401 || statsRes.status === 403) {
        setSummary(null);
        setReviews(null);
        setError('Invalid or missing Admin Key (or ADMIN_ANALYTICS_KEY is not set on Render).');
        return;
      }
      if (!statsRes.ok) {
        setError(`Could not load stats (${statsRes.status}).`);
        return;
      }
      setSummary((await statsRes.json()) as SummaryResponse);
      if (reviewsRes.ok) {
        setReviews((await reviewsRes.json()) as ReviewsResponse);
      }
    } catch {
      setError('Unable to reach backend API. Try again shortly.');
    } finally {
      setLoading(false);
    }
  }

  async function handleArchiveReview(id: number) {
    if (!activeKey) return;
    setArchivingId(id);
    try {
      const res = await fetch(`${API_BASE_URL}/api/admin/analytics/reviews/${id}`, {
        method: 'DELETE',
        headers: { 'X-Admin-Key': activeKey },
      });
      if (res.ok) {
        setReviews((prev) =>
          prev
            ? {
                ...prev,
                totalReviews: Math.max(0, prev.totalReviews - 1),
                items: prev.items.filter((item) => item.id !== id),
              }
            : prev,
        );
      }
    } finally {
      setArchivingId(null);
    }
  }

  useEffect(() => {
    if (activeKey) {
      void fetchDashboard(activeKey, days, reviewFilter);
    }
  }, [activeKey, days, reviewFilter]);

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
    setReviews(null);
    setError(null);
  }

  const returningPct =
    summary && summary.rangeTotals.uniqueVisitors > 0
      ? Math.round((summary.rangeTotals.returningVisitors / summary.rangeTotals.uniqueVisitors) * 100)
      : 0;
  const newUsers =
    summary
      ? Math.max(0, summary.rangeTotals.uniqueVisitors - summary.rangeTotals.returningVisitors)
      : 0;

  return (
    <div className="mx-auto max-w-5xl space-y-6 px-4 py-8 sm:px-6">
      <div className="flex flex-wrap items-center justify-between gap-3 border-b-2 border-[#171717] pb-4">
        <div>
          <h1 className="text-2xl font-bold tracking-tight">Ops Stats</h1>
          <p className="font-mono-wp mt-0.5 text-[11px] text-neutral-500">
            Private owner analytics &amp; reviews · session-only key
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
              onClick={() => {
                const next = !ignoringSelf;
                setAnalyticsIgnored(next);
                setIgnoringSelf(next);
              }}
              className={`font-mono-wp border-2 border-[#171717] px-2.5 py-1.5 text-[11px] font-bold ${
                ignoringSelf ? 'bg-[#ceff75]' : 'bg-white hover:bg-neutral-100'
              }`}
              title="Skip analytics events from this browser (wp_ignore_analytics=1)"
            >
              {ignoringSelf ? 'Ignoring this browser' : 'Ignore this browser'}
            </button>
            <button
              type="button"
              disabled={loading}
              onClick={() => void fetchDashboard(activeKey, days, reviewFilter)}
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
              {/* Top KPI Cards */}
              <div className="grid gap-3 sm:grid-cols-2 lg:grid-cols-5">
                <div className="wp-card-sm p-4">
                  <p className="font-mono-wp text-[10px] font-bold uppercase text-neutral-500">
                    Unique Users ({summary.days}d)
                  </p>
                  <p className="mt-1 text-3xl font-bold">{summary.rangeTotals.uniqueVisitors}</p>
                  <p className="font-mono-wp mt-1 text-[10px] text-neutral-500">
                    Today: {summary.today.uniqueVisitors}
                  </p>
                </div>
                <div className="wp-card-sm p-4">
                  <p className="font-mono-wp text-[10px] font-bold uppercase text-neutral-500">
                    Pageviews ({summary.days}d)
                  </p>
                  <p className="mt-1 text-3xl font-bold">{summary.rangeTotals.pageviews}</p>
                  <p className="font-mono-wp mt-1 text-[10px] text-neutral-500">
                    Today: {summary.today.pageviews}
                  </p>
                </div>
                <div className="wp-card-sm p-4">
                  <p className="font-mono-wp text-[10px] font-bold uppercase text-neutral-500">
                    Returning Users
                  </p>
                  <p className="mt-1 text-3xl font-bold">{summary.rangeTotals.returningVisitors}</p>
                  <p className="font-mono-wp mt-1 text-[10px] text-neutral-500">
                    {returningPct}% of unique
                  </p>
                </div>
                <div className="wp-card-sm p-4">
                  <p className="font-mono-wp text-[10px] font-bold uppercase text-neutral-500">
                    Avg Session
                  </p>
                  <p className="mt-1 text-3xl font-bold">
                    {formatDuration(summary.rangeTotals.avgSessionSeconds)}
                  </p>
                  <p className="font-mono-wp mt-1 text-[10px] text-neutral-500">
                    Today: {formatDuration(summary.today.avgSessionSeconds)}
                  </p>
                </div>
                <div className="wp-card-sm p-4">
                  <p className="font-mono-wp text-[10px] font-bold uppercase text-neutral-500">
                    New vs Returning
                  </p>
                  <p className="mt-1 text-xl font-bold">
                    {newUsers} / {summary.rangeTotals.returningVisitors}
                  </p>
                  <div className="mt-2 flex h-2 w-full overflow-hidden border border-[#171717] bg-white">
                    <div
                      className="bg-[#ffdf38]"
                      style={{ width: `${Math.max(0, 100 - returningPct)}%` }}
                    />
                    <div className="bg-[#ceff75]" style={{ width: `${returningPct}%` }} />
                  </div>
                </div>
              </div>

              {/* Daily Activity Table — NO Trend column */}
              <div className="wp-card space-y-3 p-5">
                <h2 className="text-base font-bold">Daily Activity ({summary.days}d, UTC)</h2>
                <div className="overflow-x-auto">
                  <table className="w-full text-left text-xs">
                    <thead className="font-mono-wp border-b-2 border-[#171717] text-[10px] uppercase text-neutral-500">
                      <tr>
                        <th className="py-2 pr-4">Day</th>
                        <th className="py-2 pr-4">Pageviews</th>
                        <th className="py-2 pr-4">Unique Users</th>
                        <th className="py-2 pr-4">Returning Users</th>
                        <th className="py-2">Avg Session</th>
                      </tr>
                    </thead>
                    <tbody className="divide-y divide-neutral-200 font-mono-wp">
                      {summary.dailySeries.map((point) => (
                        <tr key={point.day}>
                          <td className="py-2 pr-4 whitespace-nowrap">{point.day}</td>
                          <td className="py-2 pr-4 font-bold">{point.pageviews}</td>
                          <td className="py-2 pr-4">{point.uniqueVisitors}</td>
                          <td className="py-2 pr-4">{point.returningVisitors}</td>
                          <td className="py-2">{formatDuration(point.avgSessionSeconds)}</td>
                        </tr>
                      ))}
                    </tbody>
                  </table>
                </div>
                <p className="font-mono-wp text-[10px] text-neutral-500">
                  Older pre-upgrade rows retain their original pageviews &amp; unique counts (avg session shows — until new session events arrive).
                  {typeof summary.botHitsRange === 'number' && (
                    <> · Filtered bots ({summary.days}d): <strong>{summary.botHitsRange}</strong> (today: {summary.botHitsToday ?? 0})</>
                  )}
                </p>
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

              {/* Built-in Comments & Reviews Panel */}
              <div className="wp-card space-y-4 p-5">
                <div className="flex flex-wrap items-center justify-between gap-3 border-b-2 border-[#171717] pb-3">
                  <div>
                    <h2 className="text-base font-bold">Comments &amp; Reviews</h2>
                    <p className="font-mono-wp text-[11px] text-neutral-600">
                      {reviews ? (
                        <>
                          {reviews.totalReviews} active · Avg rating:{' '}
                          <strong>{reviews.averageRating !== null ? `${reviews.averageRating} / 5 ★` : '—'}</strong>
                        </>
                      ) : (
                        'Loading reviews…'
                      )}
                    </p>
                  </div>

                  <div className="inline-flex border-2 border-[#171717] bg-white">
                    {(
                      [
                        ['all', 'All'],
                        ['5', '5★'],
                        ['low', 'Needs Attention ≤3★'],
                      ] as [ReviewFilter, string][]
                    ).map(([id, label], idx) => (
                      <button
                        key={id}
                        type="button"
                        onClick={() => setReviewFilter(id)}
                        className={`font-mono-wp px-2.5 py-1 text-[10px] font-bold ${
                          idx > 0 ? 'border-l-2 border-[#171717]' : ''
                        } ${reviewFilter === id ? 'bg-[#ffdf38]' : 'hover:bg-neutral-100'}`}
                      >
                        {label}
                      </button>
                    ))}
                  </div>
                </div>

                {!reviews || reviews.items.length === 0 ? (
                  <p className="py-4 text-center text-xs text-neutral-500">
                    No comments match this filter.
                  </p>
                ) : (
                  <div className="divide-y divide-neutral-200 border border-neutral-300">
                    {reviews.items.map((item) => (
                      <div key={item.id} className="flex flex-wrap items-start justify-between gap-3 p-3.5">
                        <div className="min-w-0 flex-1 space-y-1">
                          <div className="flex flex-wrap items-center gap-2 text-[11px]">
                            <span className="font-bold text-amber-600">{renderStars(item.rating)}</span>
                            <span className="font-mono-wp text-neutral-500">
                              {new Date(item.createdAt).toLocaleString()}
                            </span>
                            {item.pageUrl && (
                              <span className="font-mono-wp border border-neutral-300 bg-[#fffdf5] px-1.5 py-0.5 text-[10px]">
                                {item.pageUrl}
                              </span>
                            )}
                          </div>
                          <p className="text-sm leading-relaxed">{item.message}</p>
                        </div>

                        <button
                          type="button"
                          disabled={archivingId === item.id}
                          onClick={() => void handleArchiveReview(item.id)}
                          className="font-mono-wp shrink-0 border border-[#171717] bg-white px-2.5 py-1 text-[10px] font-bold hover:bg-[#ff8d63] disabled:opacity-50"
                        >
                          {archivingId === item.id ? 'Archiving…' : 'Archive'}
                        </button>
                      </div>
                    ))}
                  </div>
                )}
              </div>
            </>
          )}
        </div>
      )}
    </div>
  );
}
