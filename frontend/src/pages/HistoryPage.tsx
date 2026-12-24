import { useEffect, useState } from 'react';
import { formatBytes } from '../api/client';
import { deleteHistory, listHistory } from '../api/workflows';
import type { HistoryItem } from '../types';
import {
  clearAllLocalHistory,
  deleteLocalHistoryEntry,
  downloadStoredBlob,
  listLocalHistoryEntries,
  type LocalHistoryEntry,
} from '../utils/localHistory';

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
  const [localRuns, setLocalRuns] = useState<LocalHistoryEntry[]>([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);

  async function refresh() {
    setLoading(true);
    setError(null);
    try {
      const [remote, local] = await Promise.all([
        listHistory().catch(() => [] as HistoryItem[]),
        listLocalHistoryEntries(),
      ]);
      setItems(remote);
      setLocalRuns(local);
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

  async function handleDeleteLocal(id: string) {
    await deleteLocalHistoryEntry(id);
    setLocalRuns((prev) => prev.filter((r) => r.id !== id));
  }

  async function handleClearLocal() {
    await clearAllLocalHistory();
    setLocalRuns([]);
  }

  return (
    <div className="mx-auto max-w-5xl space-y-8 px-4 py-7 sm:px-6 sm:py-8">
      <div className="flex flex-wrap items-end justify-between gap-3">
        <div>
          <h1 className="text-3xl font-bold tracking-tight">History</h1>
          <p className="mt-1 text-xs text-neutral-600">
            Before &amp; after files are saved directly in your browser—never on our servers.
          </p>
        </div>
        <button type="button" onClick={() => void refresh()} className="wp-btn wp-btn-secondary">
          Refresh
        </button>
      </div>

      {error && (
        <div role="alert" className="wp-card-sm bg-[#ff8d63] px-4 py-3 text-sm font-bold">
          {error}
        </div>
      )}

      {/* User-side Before/After History (IndexedDB — 0 server storage) */}
      <section className="space-y-3">
        <div className="flex flex-wrap items-center justify-between gap-2">
          <div className="flex flex-wrap items-center gap-2">
            <h2 className="text-lg font-bold">Saved on Your Device</h2>
            <span className="font-mono-wp border border-[#171717] bg-[#ceff75] px-2 py-0.5 text-[10px] font-bold uppercase">
              Stored in your browser
            </span>
          </div>
          {localRuns.length > 0 && (
            <button
              type="button"
              onClick={() => void handleClearLocal()}
              className="font-mono-wp border-2 border-[#171717] bg-white px-2.5 py-1 text-[11px] font-bold hover:bg-[#ff8d63]"
            >
              Clear Saved History
            </button>
          )}
        </div>

        {localRuns.length === 0 ? (
          <div className="wp-card-sm bg-[#fffdf5] p-5 text-sm text-neutral-700">
            Run a task in <strong>Workspace</strong> or <strong>Form Agent</strong> to save both the
            <strong> original (before)</strong> and <strong>processed (after)</strong> copies right
            in this browser for quick re-downloading.
          </div>
        ) : (
          <ul className="space-y-3">
            {localRuns.map((run) => (
              <li
                key={run.id}
                className="wp-card-sm flex flex-col gap-3 p-4 sm:flex-row sm:items-center sm:justify-between"
              >
                <div className="min-w-0 flex-1 space-y-1">
                  <div className="flex flex-wrap items-center gap-2">
                    <span className="font-bold">{run.title}</span>
                    <span className="font-mono-wp border border-[#171717] bg-[#ffdf38] px-1.5 py-0.5 text-[10px] font-bold">
                      ~{run.timeSavedMin} min saved
                    </span>
                  </div>
                  {run.summary && (
                    <p className="truncate text-xs text-neutral-700">{run.summary}</p>
                  )}
                  <p className="font-mono-wp text-[11px] text-neutral-500">
                    {run.toolLabel} · {new Date(run.createdAt).toLocaleString()}
                  </p>
                </div>

                <div className="flex flex-wrap items-center gap-2">
                  {run.beforeFile && (
                    <button
                      type="button"
                      onClick={() => downloadStoredBlob(run.beforeFile!)}
                      className="font-mono-wp border-2 border-[#171717] bg-white px-2.5 py-1.5 text-[11px] font-bold hover:bg-neutral-100"
                      title={`Download original: ${run.beforeFile.name}`}
                    >
                      ↓ Before ({formatBytes(run.beforeFile.blob.size)})
                    </button>
                  )}
                  {run.afterFile && (
                    <button
                      type="button"
                      onClick={() => downloadStoredBlob(run.afterFile!)}
                      className="font-mono-wp border-2 border-[#171717] bg-[#ceff75] px-2.5 py-1.5 text-[11px] font-bold hover:bg-[#ffdf38]"
                      title={`Download result: ${run.afterFile.name}`}
                    >
                      ↓ After ({formatBytes(run.afterFile.blob.size)})
                    </button>
                  )}
                  <button
                    type="button"
                    aria-label={`Remove ${run.title}`}
                    onClick={() => void handleDeleteLocal(run.id)}
                    className="font-mono-wp border-2 border-[#171717] bg-white px-2 py-1.5 text-xs font-bold hover:bg-[#ff8d63]"
                  >
                    ×
                  </button>
                </div>
              </li>
            ))}
          </ul>
        )}
      </section>

      {/* Workflow Execution Log */}
      <section className="space-y-3">
        <h2 className="text-lg font-bold">Recent Runs</h2>
        {loading ? (
          <p className="font-mono-wp text-sm font-bold">Loading runs…</p>
        ) : items.length === 0 ? (
          <div className="wp-card p-6 text-center">
            <p className="text-base font-bold">No server runs yet.</p>
            <p className="mt-1 text-xs text-neutral-600">
              Run a task in Workspace or Tools to see execution records here.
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
      </section>
    </div>
  );
}
