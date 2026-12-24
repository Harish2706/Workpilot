import { useEffect, useState } from 'react';
import { deleteHistory, listHistory } from '../api/workflows';
import type { HistoryItem } from '../types';

const STATUS_BADGE: Record<string, string> = {
  COMPLETED: 'bg-[#ceff75]',
  FAILED: 'bg-[#ff8d63]',
  CANCELLED: 'bg-neutral-200',
  RUNNING: 'bg-[#ffdf38]',
  QUEUED: 'bg-[#ffdf38]',
  WAITING_FOR_APPROVAL: 'bg-[#c4adff]',
  CREATED: 'bg-white',
};

export function HistoryPage() {
  const [items, setItems] = useState<HistoryItem[]>([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);

  async function refresh() {
    setLoading(true);
    setError(null);
    try {
      setItems(await listHistory());
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Failed to load history.');
    } finally {
      setLoading(false);
    }
  }

  useEffect(() => {
    void refresh();
  }, []);

  async function handleDelete(workflowId: number) {
    setError(null);
    try {
      await deleteHistory(workflowId);
      setItems((prev) => prev.filter((item) => item.workflowId !== workflowId));
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Failed to delete workflow.');
    }
  }

  return (
    <div className="mx-auto max-w-5xl space-y-6 px-6 py-8">
      <div className="flex flex-wrap items-end justify-between gap-3">
        <h1 className="text-3xl font-bold tracking-tight">History</h1>
        <button type="button" onClick={() => void refresh()} className="wp-btn wp-btn-secondary">
          Refresh
        </button>
      </div>

      {error && (
        <div role="alert" className="wp-card-sm bg-[#ff8d63] px-4 py-3 text-sm font-bold">
          {error}
        </div>
      )}

      {loading ? (
        <p className="font-mono-wp text-sm font-bold">Loading runs…</p>
      ) : items.length === 0 ? (
        <div className="wp-card p-8 text-center">
          <p className="text-lg font-bold">No runs yet.</p>
          <p className="mt-1 text-sm text-neutral-600">
            Run a task in Workspace or Tools to see your history here.
          </p>
        </div>
      ) : (
        <ul className="space-y-3">
          {items.map((item) => (
            <li
              key={item.workflowId}
              className="wp-card-sm flex flex-wrap items-center justify-between gap-4 p-4"
            >
              <div className="min-w-0 flex-1 space-y-1">
                <div className="flex flex-wrap items-center gap-2">
                  <span className="font-bold">{item.title}</span>
                  <span
                    className={`font-mono-wp border-2 border-[#171717] px-1.5 py-0.5 text-[10px] font-bold uppercase ${
                      STATUS_BADGE[item.status] ?? 'bg-white'
                    }`}
                  >
                    {item.status}
                  </span>
                </div>
                <p className="truncate text-sm text-neutral-700">{item.promptText}</p>
                <p className="font-mono-wp text-[11px] text-neutral-600">
                  {item.artifactCount} output{item.artifactCount === 1 ? '' : 's'}
                  {item.durationMs !== null ? ` · ${item.durationMs} ms` : ''} ·{' '}
                  {new Date(item.createdAt).toLocaleString()}
                </p>
              </div>
              <button
                type="button"
                onClick={() => void handleDelete(item.workflowId)}
                className="wp-btn wp-btn-danger"
              >
                Delete
              </button>
            </li>
          ))}
        </ul>
      )}
    </div>
  );
}
