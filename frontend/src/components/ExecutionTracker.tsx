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

const STEP_STYLE: Record<StepStatus, { bg: string; badge: string }> = {
  PENDING: { bg: 'bg-white', badge: 'Pending' },
  RUNNING: { bg: 'bg-[#ffdf38]', badge: 'Running' },
  COMPLETED: { bg: 'bg-[#ceff75]', badge: 'Done' },
  FAILED: { bg: 'bg-[#ff8d63]', badge: 'Failed' },
  SKIPPED: { bg: 'bg-neutral-200', badge: 'Skipped' },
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
      <div className="flex flex-wrap items-center gap-2 border-b-[3px] border-[#171717] bg-[#171717] px-4 py-2.5 text-[#ffdf38]">
        <span className="font-mono-wp text-xs font-bold uppercase">
          {execution.title} · {execution.status}
        </span>
        {execution.durationMs !== null && (
          <span className="font-mono-wp ml-auto text-[11px]">{execution.durationMs} ms</span>
        )}
      </div>

      <div className="space-y-5 p-5">
        <div>
          <div className="font-mono-wp flex justify-between text-xs font-bold uppercase">
            <span>Progress</span>
            <span>{pct}%</span>
          </div>
          <div className="mt-2 h-4 border-2 border-[#171717] bg-white">
            <div
              className="h-full bg-[#171717] transition-all duration-200"
              style={{ width: `${pct}%` }}
            />
          </div>
        </div>

        <ul className="space-y-2.5">
          {execution.steps.map((step) => {
            const style = STEP_STYLE[step.status];
            return (
              <li
                key={step.nodeId}
                className={`border-2 border-[#171717] px-3 py-2.5 ${style.bg}`}
                style={{ boxShadow: '3px 3px 0 #171717' }}
              >
                <div className="flex flex-wrap items-center justify-between gap-2">
                  <div className="flex items-center gap-2">
                    <span className="font-mono-wp border-2 border-[#171717] bg-white px-1.5 py-0.5 text-[10px] font-bold">
                      {step.stepOrder}
                    </span>
                    <span className="text-sm font-bold">{step.label || step.toolName}</span>
                  </div>
                  <div className="flex flex-wrap items-center gap-1.5">
                    {step.output && Boolean((step.output as Record<string, unknown>).memoized) && (
                      <span className="font-mono-wp border border-[#171717] bg-[#c4adff] px-1.5 py-0.5 text-[9px] font-bold uppercase">
                        Cache Hit
                      </span>
                    )}
                    {step.output && Boolean((step.output as Record<string, unknown>).fallbackApplied) && (
                      <span className="font-mono-wp border border-[#171717] bg-[#ffdf38] px-1.5 py-0.5 text-[9px] font-bold uppercase">
                        Fallback Applied
                      </span>
                    )}
                    <span className="font-mono-wp border-2 border-[#171717] bg-white px-1.5 py-0.5 text-[10px] font-bold uppercase">
                      {style.badge}
                    </span>
                  </div>
                </div>
                {step.errorMessage && (
                  <p className="font-mono-wp mt-1.5 text-xs text-[#171717]">{step.errorMessage}</p>
                )}
              </li>
            );
          })}
        </ul>

        {execution.errorMessage && (
          <div className="border-2 border-[#171717] bg-[#ff8d63] px-3 py-2 text-sm font-semibold">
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
