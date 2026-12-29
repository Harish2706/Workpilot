import { useState } from 'react';
import type { BudgetEstimate, PlanNode, WorkflowPlan } from '../types';

interface WorkflowPreviewProps {
  plan: WorkflowPlan;
  budget?: BudgetEstimate | null;
  executing: boolean;
  autoRun?: boolean;
  onToggleAutoRun?: (next: boolean) => void;
  onExecute: (editedPlan?: WorkflowPlan) => void;
  onDiscard: () => void;
  onOpenTool?: (toolName: string) => void;
}

export function WorkflowPreview({
  plan,
  budget,
  executing,
  autoRun = false,
  onToggleAutoRun,
  onExecute,
  onDiscard,
  onOpenTool,
}: WorkflowPreviewProps) {
  const [nodes, setNodes] = useState<PlanNode[]>(plan.nodes);
  const [removedStack, setRemovedStack] = useState<PlanNode[]>([]);
  const [editingNodeId, setEditingNodeId] = useState<string | null>(null);
  const [missingValues, setMissingValues] = useState<Record<string, string>>({});
  const [showRationale, setShowRationale] = useState(false);

  const missing = plan.missingParams ?? [];
  const rationale = plan.rationale ?? [];
  const hasUnfilled = missing.some((m) => !(missingValues[m.param] ?? '').trim());

  function updateNodeParam(nodeId: string, key: string, value: string | number) {
    setNodes((prev) =>
      prev.map((n) =>
        n.id === nodeId
          ? { ...n, params: { ...n.params, [key]: value } }
          : n,
      ),
    );
  }

  function undoLastStep() {
    if (nodes.length <= 1) return;
    const removed = nodes[nodes.length - 1];
    setRemovedStack((s) => [...s, removed]);
    setNodes((prev) => prev.slice(0, -1));
  }

  function restoreLastStep() {
    if (removedStack.length === 0) return;
    const item = removedStack[removedStack.length - 1];
    setRemovedStack((s) => s.slice(0, -1));
    setNodes((prev) => [...prev, item]);
  }

  function runCurrent() {
    const last = nodes[nodes.length - 1];
    const nextPlan: WorkflowPlan = {
      ...plan,
      nodes,
      finalOutputs: last ? [`step:${last.id}.output[0]`] : plan.finalOutputs,
    };
    onExecute(nextPlan);
  }

  return (
    <div className="wp-card overflow-hidden">
      <div className="flex flex-wrap items-center gap-2 border-b border-[var(--wp-border)] bg-[var(--wp-surface-sunken)] px-5 py-3">
        <span aria-hidden="true" className="h-2 w-2 rounded-full bg-[var(--wp-accent)]" />
        <span className="font-mono-wp text-[11px] font-semibold uppercase tracking-wide text-[var(--wp-text)]">
          Review Plan · {nodes.length} step{nodes.length === 1 ? '' : 's'}
        </span>
        {budget && (
          <span
            className="font-mono-wp rounded-full border border-[var(--wp-border)] bg-[var(--wp-surface)] px-2 py-0.5 text-[10px] font-medium text-[var(--wp-text-muted)]"
            title={budget.advice}
          >
            ~{budget.estimatedPeakMb} MB · {(budget.estimatedDurationMs / 1000).toFixed(1)}s
          </span>
        )}
        {typeof plan.confidence === 'number' && (
          <span className="wp-badge-indigo font-mono-wp ml-auto px-2 py-0.5 text-[10px] font-medium">
            {Math.round(plan.confidence * 100)}% match
          </span>
        )}
      </div>

      <div className="space-y-4 p-5 sm:p-6">
        <div className="flex flex-wrap items-center justify-between gap-2">
          <h3 className="text-lg font-semibold tracking-tight">{plan.title}</h3>
          <div className="flex items-center gap-1.5">
            {nodes.length > 1 && (
              <button
                type="button"
                onClick={undoLastStep}
                className="font-mono-wp rounded-md border border-[var(--wp-border)] bg-[var(--wp-surface)] px-2.5 py-1 text-[10px] font-medium text-[var(--wp-text-muted)] transition hover:bg-[var(--wp-surface-hover)] hover:text-[var(--wp-text)]"
              >
                ↶ Undo step
              </button>
            )}
            {removedStack.length > 0 && (
              <button
                type="button"
                onClick={restoreLastStep}
                className="wp-badge-emerald font-mono-wp px-2.5 py-1 text-[10px] font-medium"
              >
                Restore step
              </button>
            )}
          </div>
        </div>

        {/* Flat hairline vertical DAG timeline nodes */}
        <ol className="space-y-2">
          {nodes.map((node, index) => {
            const isEditing = editingNodeId === node.id;
            const hasInlineTweaks =
              node.tool === 'delete_pdf_pages' ||
              node.tool === 'rotate_pdf' ||
              node.tool === 'watermark_pdf' ||
              node.tool === 'insert_pdf' ||
              node.tool === 'compress_pdf_target';

            return (
              <li
                key={node.id}
                className="space-y-2 rounded-lg border border-[var(--wp-border)] bg-[var(--wp-canvas)] px-3.5 py-2.5"
              >
                <div className="flex flex-wrap items-center justify-between gap-2">
                  <div className="flex min-w-0 flex-1 items-center gap-2.5">
                    <span className="wp-badge-indigo font-mono-wp flex h-6 w-6 shrink-0 items-center justify-center text-[11px] font-semibold">
                      {index + 1}
                    </span>
                    <div className="min-w-0">
                      <p className="text-sm font-medium text-[var(--wp-text)]">{node.label}</p>
                      <span className="font-mono-wp text-[10px] text-[var(--wp-text-muted)]">{node.tool}</span>
                    </div>
                  </div>
                  <div className="flex items-center gap-1.5">
                    {hasInlineTweaks && (
                      <button
                        type="button"
                        onClick={() => setEditingNodeId(isEditing ? null : node.id)}
                        className="font-mono-wp border border-[#171717] bg-white px-2 py-0.5 text-[10px] font-bold hover:bg-[#ffdf38]"
                      >
                        {isEditing ? 'Done' : 'Tweak'}
                      </button>
                    )}
                    {onOpenTool && (
                      <button
                        type="button"
                        onClick={() => onOpenTool(node.tool)}
                        className="font-mono-wp border border-[#171717] bg-white px-2 py-0.5 text-[10px] font-bold hover:bg-[#ceff75]"
                      >
                        Tools
                      </button>
                    )}
                  </div>
                </div>

                {/* Inline parameter tweaks */}
                {isEditing && (
                  <div className="grid gap-2 border-t border-neutral-300 pt-2 sm:grid-cols-3">
                    {node.tool === 'delete_pdf_pages' && (
                      <label className="text-[11px] font-bold">
                        Pages (e.g. last, first, 2-4, 1,3)
                        <input
                          type="text"
                          value={String(node.params?.pages ?? 'last')}
                          onChange={(e) => updateNodeParam(node.id, 'pages', e.target.value)}
                          className="wp-input mt-1 py-1 text-xs"
                        />
                      </label>
                    )}
                    {node.tool === 'insert_pdf' && (
                      <label className="text-[11px] font-bold">
                        Insert after page
                        <input
                          type="text"
                          value={String(node.params?.afterPage ?? 'last')}
                          onChange={(e) => updateNodeParam(node.id, 'afterPage', e.target.value)}
                          className="wp-input mt-1 py-1 text-xs"
                        />
                      </label>
                    )}
                    {node.tool === 'rotate_pdf' && (
                      <>
                        <label className="text-[11px] font-bold">
                          Angle
                          <select
                            value={String(node.params?.degrees ?? 90)}
                            onChange={(e) => updateNodeParam(node.id, 'degrees', Number(e.target.value))}
                            className="wp-input mt-1 py-1 text-xs"
                          >
                            <option value="90">90° clockwise</option>
                            <option value="180">180° flip</option>
                            <option value="270">90° counter-clockwise</option>
                          </select>
                        </label>
                        <label className="text-[11px] font-bold">
                          Pages (all, last, 1-3)
                          <input
                            type="text"
                            value={String(node.params?.pages ?? 'all')}
                            onChange={(e) => updateNodeParam(node.id, 'pages', e.target.value)}
                            className="wp-input mt-1 py-1 text-xs"
                          />
                        </label>
                      </>
                    )}
                    {node.tool === 'watermark_pdf' && (
                      <>
                        <label className="text-[11px] font-bold">
                          Text
                          <input
                            type="text"
                            value={String(node.params?.text ?? 'CONFIDENTIAL')}
                            onChange={(e) => updateNodeParam(node.id, 'text', e.target.value)}
                            className="wp-input mt-1 py-1 text-xs"
                          />
                        </label>
                        <label className="text-[11px] font-bold">
                          Position
                          <select
                            value={String(node.params?.position ?? 'diagonal')}
                            onChange={(e) => updateNodeParam(node.id, 'position', e.target.value)}
                            className="wp-input mt-1 py-1 text-xs"
                          >
                            <option value="diagonal">Diagonal</option>
                            <option value="center">Center</option>
                            <option value="top">Top</option>
                            <option value="bottom">Bottom</option>
                          </select>
                        </label>
                        <label className="text-[11px] font-bold">
                          Pages
                          <input
                            type="text"
                            value={String(node.params?.pages ?? 'all')}
                            onChange={(e) => updateNodeParam(node.id, 'pages', e.target.value)}
                            className="wp-input mt-1 py-1 text-xs"
                          />
                        </label>
                      </>
                    )}
                    {node.tool === 'compress_pdf_target' && (
                      <label className="text-[11px] font-bold">
                        Target size (bytes)
                        <input
                          type="number"
                          value={String(node.params?.maxSizeBytes ?? 4194304)}
                          onChange={(e) => {
                            const val = Number(e.target.value) || 4194304;
                            updateNodeParam(node.id, 'maxSizeBytes', val);
                            updateNodeParam(node.id, 'targetBytes', val);
                          }}
                          className="wp-input mt-1 py-1 text-xs"
                        />
                      </label>
                    )}
                  </div>
                )}
              </li>
            );
          })}
        </ol>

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
              <ul className="mt-2 space-y-1 border border-neutral-300 bg-white p-3 text-xs">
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
          <div className="space-y-2 border-2 border-[#171717] bg-[#ffdf38]/50 p-3.5">
            <p className="font-mono-wp text-[11px] font-bold uppercase">Clarification needed</p>
            {missing.map((m) => (
              <div key={`${m.nodeId}-${m.param}`}>
                <label className="block text-xs font-bold">{m.label}</label>
                <p className="text-[11px] text-neutral-700">{m.hint}</p>
                {m.type === 'password' && (
                  <input
                    type="password"
                    value={missingValues[m.param] ?? ''}
                    placeholder={m.hint}
                    onChange={(e) =>
                      setMissingValues((prev) => ({ ...prev, [m.param]: e.target.value }))
                    }
                    className="wp-input mt-1 py-1.5 text-sm"
                  />
                )}
              </div>
            ))}
          </div>
        )}

        <div className="flex flex-wrap items-center gap-3 pt-1">
          {missing.length > 0 && missing[0].type === 'password' && onOpenTool ? (
            <button
              type="button"
              onClick={() => onOpenTool(nodes[0]?.tool ?? 'merge_pdf')}
              className="wp-btn wp-btn-primary"
            >
              Finish in Tools →
            </button>
          ) : (
            <button
              type="button"
              disabled={executing || nodes.length === 0 || (missing.some((m) => m.type === 'password') && hasUnfilled)}
              onClick={runCurrent}
              className="wp-btn wp-btn-lime"
            >
              {executing ? 'Running…' : 'Run Workflow'}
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

          {onToggleAutoRun && (
            <label className="ml-auto inline-flex cursor-pointer items-center gap-1.5 text-xs font-semibold">
              <input
                type="checkbox"
                checked={autoRun}
                onChange={(e) => onToggleAutoRun(e.target.checked)}
                className="h-4 w-4 accent-[#171717]"
              />
              Auto-run
            </label>
          )}
        </div>
      </div>
    </div>
  );
}
