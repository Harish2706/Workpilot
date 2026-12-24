import { useState } from 'react';
import type { BudgetEstimate, WorkflowPlan } from '../types';

interface WorkflowPreviewProps {
  plan: WorkflowPlan;
  budget?: BudgetEstimate | null;
  executing: boolean;
  onExecute: () => void;
  onDiscard: () => void;
  onOpenTool?: (toolName: string) => void;
}

export function WorkflowPreview({
  plan,
  budget,
  executing,
  onExecute,
  onDiscard,
  onOpenTool,
}: WorkflowPreviewProps) {
  const [missingValues, setMissingValues] = useState<Record<string, string>>({});
  const [showRationale, setShowRationale] = useState(false);
  const missing = plan.missingParams ?? [];
  const rationale = plan.rationale ?? [];
  const slots = plan.slots ?? [];
  const hasUnfilled = missing.some((m) => !(missingValues[m.param] ?? '').trim());

  return (
    <div className="wp-card overflow-hidden">
      <div className="flex flex-wrap items-center gap-2 border-b-[3px] border-[#171717] bg-[#c4adff] px-4 py-2.5">
        <span className="font-mono-wp text-[11px] font-bold uppercase">
          Plan · {plan.nodes.length} step{plan.nodes.length === 1 ? '' : 's'}
        </span>
        {budget && (
          <span
            className="font-mono-wp border border-[#171717] bg-white px-1.5 py-0.5 text-[10px] font-bold"
            title={budget.advice}
          >
            ~{budget.estimatedPeakMb} MB · {(budget.estimatedDurationMs / 1000).toFixed(1)}s
          </span>
        )}
        {plan.requiresApproval && (
          <span className="font-mono-wp border border-[#171717] bg-[#ffdf38] px-1.5 py-0.5 text-[10px] font-bold uppercase">
            Approval required
          </span>
        )}
        {typeof plan.confidence === 'number' && (
          <span className="font-mono-wp ml-auto border border-[#171717] bg-white px-1.5 py-0.5 text-[10px] font-bold">
            {Math.round(plan.confidence * 100)}% match
          </span>
        )}
      </div>

      <div className="space-y-4 p-5">
        <h3 className="text-xl font-bold tracking-tight">{plan.title}</h3>

        <ol className="space-y-2">
          {plan.nodes.map((node, index) => (
            <li
              key={node.id}
              className="flex flex-wrap items-center justify-between gap-3 border-2 border-[#171717] bg-[#fffdf5] px-3 py-2.5"
            >
              <div className="flex min-w-0 flex-1 items-center gap-3">
                <span className="font-mono-wp flex h-6 w-6 shrink-0 items-center justify-center border-2 border-[#171717] bg-[#ffdf38] text-xs font-bold">
                  {index + 1}
                </span>
                <div className="min-w-0">
                  <p className="text-sm font-bold">{node.label}</p>
                  <div className="mt-0.5 flex flex-wrap items-center gap-1.5">
                    {node.dependsOn.length > 0 && (
                      <span className="font-mono-wp text-[10px] text-neutral-500">
                        after {node.dependsOn.join(', ')}
                      </span>
                    )}
                    {node.assertions && node.assertions.length > 0 && (
                      <span className="font-mono-wp border border-[#171717]/40 bg-[#ceff75]/50 px-1.5 py-0.2 text-[9px] font-bold">
                        Gate: {node.assertions[0].description || node.assertions[0].metric}
                      </span>
                    )}
                  </div>
                </div>
              </div>
              {onOpenTool && (
                <button
                  type="button"
                  onClick={() => onOpenTool(node.tool)}
                  className="font-mono-wp border border-[#171717] bg-white px-2 py-0.5 text-[10px] font-bold hover:bg-[#ffdf38]"
                >
                  Open in Tools
                </button>
              )}
            </li>
          ))}
        </ol>

        {slots.length > 0 && (
          <div className="flex flex-wrap gap-1.5">
            {slots.map((slot, i) => (
              <span
                key={`${slot.name}-${i}`}
                title={slot.reason}
                className={`font-mono-wp border border-[#171717] px-2 py-0.5 text-[10px] font-bold ${
                  slot.status === 'explicit'
                    ? 'bg-[#ceff75]'
                    : slot.status === 'missing'
                      ? 'bg-[#ff8d63]'
                      : 'bg-[#ffdf38]/70'
                }`}
              >
                {slot.name}: {slot.value || 'missing'} ({slot.status})
              </span>
            ))}
          </div>
        )}

        {rationale.length > 0 && (
          <div>
            <button
              type="button"
              onClick={() => setShowRationale((prev) => !prev)}
              className="font-mono-wp text-[11px] font-bold underline"
            >
              {showRationale ? 'Hide why this plan' : 'Why this plan?'}
            </button>
            {showRationale && (
              <ul className="mt-2 space-y-1 border-2 border-[#171717] bg-white p-3 text-xs">
                {rationale.map((r, i) => (
                  <li key={`${r.nodeId}-${i}`}>
                    <strong className="font-mono-wp">{r.tool}:</strong> {r.reason}
                  </li>
                ))}
              </ul>
            )}
          </div>
        )}

        {missing.length > 0 && (
          <div className="space-y-3 border-2 border-[#171717] bg-[#ffdf38]/40 p-3.5">
            <p className="font-mono-wp text-[11px] font-bold uppercase">
              Quick input needed — open in Tools to finish securely
            </p>
            {missing.map((m) => (
              <div key={`${m.nodeId}-${m.param}`}>
                <label className="block text-xs font-bold">{m.label}</label>
                <input
                  type={m.type === 'password' ? 'password' : 'text'}
                  value={missingValues[m.param] ?? ''}
                  placeholder={m.hint}
                  onChange={(e) =>
                    setMissingValues((prev) => ({ ...prev, [m.param]: e.target.value }))
                  }
                  className="wp-input mt-1 py-1.5 text-sm"
                />
              </div>
            ))}
          </div>
        )}

        <div className="flex flex-wrap gap-3 pt-1">
          {missing.length > 0 && onOpenTool ? (
            <button
              type="button"
              onClick={() => onOpenTool(plan.nodes[0]?.tool ?? 'merge_pdf')}
              className="wp-btn wp-btn-primary"
            >
              Finish in Tools →
            </button>
          ) : (
            <button
              type="button"
              disabled={executing || hasUnfilled}
              onClick={onExecute}
              className="wp-btn wp-btn-lime"
            >
              {executing ? 'Starting…' : 'Approve & Execute'}
            </button>
          )}
          <button
            type="button"
            disabled={executing}
            onClick={onDiscard}
            className="wp-btn wp-btn-secondary"
          >
            Edit Prompt
          </button>
        </div>
      </div>
    </div>
  );
}
