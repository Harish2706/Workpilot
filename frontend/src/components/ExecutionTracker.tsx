import type { ArtifactDto, ExecutionStatusResponse, StepStatus } from '../types';
import { ArtifactCard } from './ArtifactCard';

interface ExecutionTrackerProps {
  execution: ExecutionStatusResponse;
  onCancel: () => void;
  cancelling: boolean;
  onResume?: () => void;
  resuming?: boolean;
  onChainArtifact?: (artifact: ArtifactDto) => Promise<void>;
  onStartNewTask?: () => void;
}

const STEP_STYLE: Record<StepStatus, { dot: string; pill: string; badge: string }> = {
  PENDING: { dot: 'bg-[#A1A1AA]', pill: 'border border-[var(--wp-border)] bg-[var(--wp-surface-hover)] text-[var(--wp-text-muted)]', badge: 'Pending' },
  RUNNING: { dot: 'bg-[#F59E0B] animate-pulse', pill: 'wp-badge-amber', badge: 'Running' },
  COMPLETED: { dot: 'bg-[#10B981]', pill: 'wp-badge-emerald', badge: 'Done' },
  FAILED: { dot: 'bg-[#F43F5E]', pill: 'wp-badge-rose', badge: 'Failed' },
  SKIPPED: { dot: 'bg-[#71717A]', pill: 'border border-[var(--wp-border)] bg-[var(--wp-surface-hover)] text-[var(--wp-text-muted)]', badge: 'Skipped' },
};

export function ExecutionTracker({
  execution,
  onCancel,
  cancelling,
  onResume,
  resuming,
  onChainArtifact,
  onStartNewTask,
}: ExecutionTrackerProps) {
  const total = execution.steps.length;
  const doneCount = execution.steps.filter(
    (s) => s.status === 'COMPLETED' || s.status === 'FAILED' || s.status === 'SKIPPED',
  ).length;
  const pct = total > 0 ? Math.round((doneCount / total) * 100) : 0;
  const isActive = execution.status === 'QUEUED' || execution.status === 'RUNNING';

  return (
    <div className="wp-card overflow-hidden">
      <div className="flex flex-wrap items-center gap-2 border-b border-[var(--wp-border)] bg-[var(--wp-surface-sunken)] px-5 py-3">
        <span
          aria-hidden="true"
          className={`h-2 w-2 rounded-full ${
            execution.status === 'COMPLETED'
              ? 'bg-[#10B981]'
              : execution.status === 'FAILED'
                ? 'bg-[#F43F5E]'
                : isActive
                  ? 'animate-pulse bg-[#F59E0B]'
                  : 'bg-[#71717A]'
          }`}
        />
        <span className="font-mono-wp text-xs font-semibold uppercase tracking-wide text-[var(--wp-text)]">
          {execution.title} · {execution.status}
        </span>
        {execution.durationMs !== null && (
          <span className="font-mono-wp ml-auto text-[11px] text-[var(--wp-text-muted)]">
            {execution.durationMs} ms
          </span>
        )}
      </div>

      <div className="space-y-5 p-5 sm:p-6">
        <div>
          <div className="font-mono-wp flex justify-between text-[11px] font-medium uppercase text-[var(--wp-text-muted)]">
            <span>Progress</span>
            <span>{pct}%</span>
          </div>
          <div className="mt-2 h-1.5 overflow-hidden rounded-full bg-[var(--wp-surface-hover)]">
            <div
              className="h-full rounded-full bg-[var(--wp-accent)] transition-all duration-200"
              style={{ width: `${pct}%` }}
            />
          </div>
        </div>

        <ul className="space-y-2">
          {execution.steps.map((step) => {
            const style = STEP_STYLE[step.status];
            return (
              <li
                key={step.nodeId}
                className="rounded-lg border border-[var(--wp-border)] bg-[var(--wp-canvas)] px-3.5 py-2.5"
              >
                <div className="flex flex-wrap items-center justify-between gap-2">
                  <div className="flex min-w-0 items-center gap-2.5">
                    <span aria-hidden="true" className={`h-2 w-2 shrink-0 rounded-full ${style.dot}`} />
                    <span className="font-mono-wp text-[11px] text-[var(--wp-text-muted)]">
                      {step.stepOrder}.
                    </span>
                    <span className="truncate text-sm font-medium text-[var(--wp-text)]">
                      {step.label || step.toolName}
                    </span>
                  </div>
                  <div className="flex flex-wrap items-center gap-1.5">
                    {step.output && Boolean((step.output as Record<string, unknown>).memoized) && (
                      <span className="wp-badge-indigo font-mono-wp px-2 py-0.5 text-[10px] font-medium">
                        Cache Hit
                      </span>
                    )}
                    {step.output && Boolean((step.output as Record<string, unknown>).fallbackApplied) && (
                      <span className="wp-badge-amber font-mono-wp px-2 py-0.5 text-[10px] font-medium">
                        Fallback
                      </span>
                    )}
                    <span className={`font-mono-wp rounded-full px-2 py-0.5 text-[10px] font-medium ${style.pill}`}>
                      {style.badge}
                    </span>
                  </div>
                </div>
                {step.errorMessage && (
                  <p className="font-mono-wp mt-1.5 text-xs text-[var(--wp-rose-text)]">{step.errorMessage}</p>
                )}
              </li>
            );
          })}
        </ul>

        {execution.errorMessage && (
          <div className="rounded-lg border border-[var(--wp-rose-border)] bg-[var(--wp-rose-soft)] px-3.5 py-2.5 text-xs font-medium text-[var(--wp-rose-text)]">
            {execution.errorMessage}
          </div>
        )}

        <div className="flex flex-wrap gap-3">
          {isActive && (
            <button
              type="button"
              disabled={cancelling}
              onClick={onCancel}
              className="wp-btn wp-btn-danger"
            >
              {cancelling ? 'Cancelling…' : 'Cancel Run'}
            </button>
          )}
          {execution.status === 'FAILED' && onResume && (
            <button
              type="button"
              disabled={resuming}
              onClick={onResume}
              className="wp-btn wp-btn-lime"
            >
              {resuming ? 'Resuming…' : 'Resume from Failed Step'}
            </button>
          )}
          {!isActive && onStartNewTask && (
            <button type="button" onClick={onStartNewTask} className="wp-btn wp-btn-secondary">
              Start New Task
            </button>
          )}
        </div>

        {execution.artifacts.length > 0 && (
          <div className="space-y-2.5 pt-1">
            <h4 className="font-mono-wp text-xs font-bold uppercase tracking-wider">
              Output Artifacts ({execution.artifacts.length})
            </h4>
            <div className="space-y-2.5">
              {execution.artifacts.map((artifact) => (
                <ArtifactCard
                  key={artifact.id}
                  artifact={artifact}
                  onChain={onChainArtifact}
                />
              ))}
            </div>
          </div>
        )}
      </div>
    </div>
  );
}
