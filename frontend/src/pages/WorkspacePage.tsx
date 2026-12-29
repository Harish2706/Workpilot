import { useEffect, useMemo, useRef, useState } from 'react';
import { promoteArtifact } from '../api/artifacts';
import { API_BASE_URL, ApiError, getWorkspaceId } from '../api/client';
import { analyzeFiles, deleteFile, listFiles, uploadFiles } from '../api/files';
import { listTools } from '../api/tools';
import {
  approveWorkflow,
  cancelWorkflow,
  executeWorkflow,
  getWorkflowStatus,
  planWorkflow,
  resumeWorkflow,
  runManualTool,
} from '../api/workflows';
import { DropZone } from '../components/DropZone';
import { ExecutionTracker } from '../components/ExecutionTracker';
import { WorkflowPreview } from '../components/WorkflowPreview';
import type { PaletteTab } from '../components/CommandPalette';
import type {
  ArtifactDto,
  ExecutionStatusResponse,
  PlanResponse,
  ToolDescriptor,
  UploadedFileDto,
} from '../types';
import { trackEvent } from '../utils/analytics';
import { saveLocalHistoryEntry } from '../utils/localHistory';

const EXAMPLES = [
  'Remove last page',
  'Insert PDF after page 1',
  'Rotate 90°',
  'Watermark CONFIDENTIAL',
  'Compress < 4MB',
  'Convert & merge all into one PDF',
];

const QUICK_RANK: string[] = [
  'merge_pdf', 'compress_pdf', 'images_to_pdf', 'split_pdf', 'document_to_pdf',
  'spreadsheet_to_pdf', 'resize_image', 'compress_image', 'convert_image',
  'pdf_to_images', 'rotate_pdf', 'reorder_pdf', 'merge_excel', 'remove_duplicates',
  'csv_to_excel', 'excel_to_csv', 'page_numbers_pdf', 'watermark_pdf',
];

interface WorkspacePageProps {
  initialPrompt?: string;
  initialPromptKey?: number;
  pendingUploadFiles?: File[] | null;
  onPendingUploadConsumed?: () => void;
  onNavigate?: (tab: PaletteTab) => void;
  onOpenToolkit?: (toolName?: string) => void;
}

const PDF_CONVERTIBLE_EXTS = new Set([
  'pdf', 'docx', 'doc', 'xlsx', 'xls', 'pptx', 'ppt', 'csv', 'tsv', 'png', 'jpg', 'jpeg', 'webp', 'txt', 'md',
]);

export function WorkspacePage({
  initialPrompt,
  initialPromptKey,
  pendingUploadFiles,
  onPendingUploadConsumed,
  onOpenToolkit,
}: WorkspacePageProps) {
  const [files, setFiles] = useState<UploadedFileDto[]>([]);
  const [tools, setTools] = useState<ToolDescriptor[]>([]);
  const [selectedIds, setSelectedIds] = useState<number[]>([]);
  const [loadingFiles, setLoadingFiles] = useState(true);
  const [slowLoad, setSlowLoad] = useState(false);
  const [uploading, setUploading] = useState(false);
  const [runningQuick, setRunningQuick] = useState<string | null>(null);

  const [prompt, setPrompt] = useState(initialPrompt ?? '');
  const [planning, setPlanning] = useState(false);
  const [planned, setPlanned] = useState<PlanResponse | null>(null);
  const [autoRun, setAutoRun] = useState(false);
  const [executing, setExecuting] = useState(false);
  const [cancelling, setCancelling] = useState(false);
  const [execution, setExecution] = useState<ExecutionStatusResponse | null>(null);
  const [resuming, setResuming] = useState(false);
  const [advisories, setAdvisories] = useState<string[]>([]);
  const [error, setError] = useState<string | null>(null);
  const rawFilesRef = useRef<Map<number, File>>(new Map());
  const savedExecIdsRef = useRef<Set<number>>(new Set());
  const lastRunBeforeFileRef = useRef<File | null>(null);
  const resultsRef = useRef<HTMLDivElement>(null);
  const lastScrolledExecRef = useRef<number | null>(null);

  // Smoothly scroll directly to the Planned Workflow or Execution Tracker (clears sticky header)
  useEffect(() => {
    if (!planned) return;
    const timer = window.setTimeout(() => {
      resultsRef.current?.scrollIntoView({ behavior: 'smooth', block: 'start' });
    }, 60);
    return () => window.clearTimeout(timer);
  }, [planned?.workflowId]);

  useEffect(() => {
    if (!execution || lastScrolledExecRef.current === execution.executionId) return;
    lastScrolledExecRef.current = execution.executionId;
    const timer = window.setTimeout(() => {
      resultsRef.current?.scrollIntoView({ behavior: 'smooth', block: 'start' });
    }, 60);
    return () => window.clearTimeout(timer);
  }, [execution?.executionId]);

  useEffect(() => {
    let active = true;
    setLoadingFiles(true);
    Promise.all([listFiles(), listTools().catch(() => [] as ToolDescriptor[])])
      .then(([data, toolList]) => {
        if (!active) return;
        setFiles(data);
        setSelectedIds(data.map((f) => f.id));
        setTools(toolList);
      })
      .catch((err) => {
        if (active) setError(err instanceof Error ? err.message : 'Failed to load workspace files.');
      })
      .finally(() => {
        if (active) setLoadingFiles(false);
      });
    return () => {
      active = false;
    };
  }, []);

  useEffect(() => {
    if (!loadingFiles) {
      setSlowLoad(false);
      return;
    }
    const timer = window.setTimeout(() => setSlowLoad(true), 3000);
    return () => window.clearTimeout(timer);
  }, [loadingFiles]);

  useEffect(() => {
    if (initialPrompt !== undefined && initialPromptKey) {
      setPrompt(initialPrompt);
    }
  }, [initialPrompt, initialPromptKey]);

  useEffect(() => {
    if (pendingUploadFiles && pendingUploadFiles.length > 0 && !uploading) {
      void handleUpload(pendingUploadFiles);
      onPendingUploadConsumed?.();
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [pendingUploadFiles]);

  function loadSampleCsv() {
    const csv = 'id,student_name,department,cgpa\n1,Harish Kumar,CSE,8.92\n2,Priya Nair,ECE,9.10\n3,Arjun Rao,CSE,8.45\n1,Harish Kumar,CSE,8.92\n';
    const sample = new File([csv], 'sample-students.csv', { type: 'text/csv' });
    setPrompt('Convert this CSV to Excel and remove duplicates');
    void handleUpload([sample]);
  }

  useEffect(() => {
    if (!execution || (execution.status !== 'QUEUED' && execution.status !== 'RUNNING')) {
      return;
    }
    const timer = window.setInterval(() => {
      void getWorkflowStatus(execution.workflowId)
        .then(setExecution)
        .catch(() => {});
    }, 1500);
    return () => window.clearInterval(timer);
  }, [execution]);

  // Semantic content routing advisories (scanned PDFs, mixed orientation, diverging Excel/CSV schemas)
  useEffect(() => {
    if (selectedIds.length === 0) {
      setAdvisories([]);
      return;
    }
    let active = true;
    const timer = window.setTimeout(() => {
      void analyzeFiles(selectedIds)
        .then((res) => {
          if (!active) return;
          const all: string[] = [...res.crossFileAdvisories];
          for (const f of res.files) all.push(...f.advisories);
          setAdvisories(all);
        })
        .catch(() => {});
    }, 350);
    return () => {
      active = false;
      window.clearTimeout(timer);
    };
  }, [selectedIds]);

  // Persist completed run's BEFORE (original) & AFTER (processed) blobs locally in IndexedDB
  useEffect(() => {
    if (!execution || !execution.executionId) return;
    const execId = execution.executionId;
    if (savedExecIdsRef.current.has(execId)) return;

    if (execution.status === 'FAILED') {
      savedExecIdsRef.current.add(execId);
      trackEvent('workpilot_flow_failed', { flow: 'workspace_dag' });
      return;
    }
    if (execution.status !== 'COMPLETED' || execution.artifacts.length === 0) return;

    savedExecIdsRef.current.add(execId);
    trackEvent('workpilot_flow_succeeded', {
      flow: 'workspace_dag',
      itemCount: execution.artifacts.length,
    });

    const firstArt = execution.artifacts[0];
    const beforeRaw = lastRunBeforeFileRef.current;
    void fetch(`${API_BASE_URL}/api/artifacts/${firstArt.id}/download`, {
      headers: { 'X-Workspace-Id': getWorkspaceId() },
    })
      .then((res) => (res.ok ? res.blob() : null))
      .then((afterBlob) => {
        if (!afterBlob && !beforeRaw) return;
        return saveLocalHistoryEntry({
          id: `ws-exec-${execId}`,
          title: execution.title,
          toolLabel: `${execution.steps.length} step${execution.steps.length === 1 ? '' : 's'}`,
          timeSavedMin: Math.max(2, execution.steps.length * 2),
          summary: firstArt.fileName,
          beforeFile: beforeRaw
            ? { name: beforeRaw.name, mimeType: beforeRaw.type || 'application/octet-stream', blob: beforeRaw }
            : undefined,
          afterFile: afterBlob
            ? { name: firstArt.fileName, mimeType: firstArt.mimeType, blob: afterBlob }
            : undefined,
        });
      })
      .catch(() => {});
  }, [execution]);

  // Preserve exact visual UI order when sending IDs to the planner/merge tool
  const orderedSelectedFiles = useMemo(
    () => files.filter((f) => selectedIds.includes(f.id)),
    [files, selectedIds],
  );
  const orderedSelectedIds = useMemo(
    () => orderedSelectedFiles.map((f) => f.id),
    [orderedSelectedFiles],
  );

  const hasMixedConvertible = useMemo(() => {
    if (orderedSelectedFiles.length < 2) return false;
    const allConvertible = orderedSelectedFiles.every((f) =>
      PDF_CONVERTIBLE_EXTS.has(f.fileExtension.toLowerCase()),
    );
    const hasNonPdf = orderedSelectedFiles.some((f) => f.fileExtension.toLowerCase() !== 'pdf');
    return allConvertible && hasNonPdf;
  }, [orderedSelectedFiles]);

  const compatibleTools = useMemo(() => {
    if (orderedSelectedFiles.length === 0 || tools.length === 0) return [];
    return tools
      .map((tool) => {
        const matching = orderedSelectedFiles.filter((f) =>
          tool.acceptedExtensions.includes(f.fileExtension.toLowerCase()),
        );
        if (matching.length === 0) return null;
        const canRunNow = matching.length >= tool.minInputs && matching.length <= tool.maxInputs;
        const needsMore = matching.length < tool.minInputs ? tool.minInputs - matching.length : 0;
        const tooMany = matching.length > tool.maxInputs;
        return { tool, matchingIds: matching.map((f) => f.id), canRunNow, needsMore, tooMany };
      })
      .filter((entry): entry is NonNullable<typeof entry> => entry !== null && !entry.tooMany)
      .sort((a, b) => {
        if (a.canRunNow !== b.canRunNow) return Number(b.canRunNow) - Number(a.canRunNow);
        const ra = QUICK_RANK.indexOf(a.tool.name);
        const rb = QUICK_RANK.indexOf(b.tool.name);
        return (ra === -1 ? 999 : ra) - (rb === -1 ? 999 : rb);
      })
      .slice(0, 6);
  }, [orderedSelectedFiles, tools]);

  async function handleUpload(selected: File[]) {
    setError(null);
    setUploading(true);
    try {
      const uploaded = await uploadFiles(selected);
      uploaded.forEach((dto, idx) => {
        if (selected[idx]) {
          rawFilesRef.current.set(dto.id, selected[idx]);
        }
      });
      setFiles((prev) => [...prev, ...uploaded]);
      setSelectedIds((prev) => [...prev, ...uploaded.map((f) => f.id)]);
      setPlanned(null);
    } catch (err) {
      setError(err instanceof ApiError ? err.message : 'File upload failed. Check file type and size.');
    } finally {
      setUploading(false);
    }
  }

  async function handleRemove(id: number) {
    setError(null);
    try {
      await deleteFile(id);
      setFiles((prev) => prev.filter((f) => f.id !== id));
      setSelectedIds((prev) => prev.filter((item) => item !== id));
      setPlanned(null);
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Failed to remove file.');
    }
  }

  function handleReorder(orderedIds: number[]) {
    setFiles((prev) => {
      const byId = new Map(prev.map((f) => [f.id, f]));
      return orderedIds.map((id) => byId.get(id)).filter((f): f is UploadedFileDto => Boolean(f));
    });
    setPlanned(null);
  }

  function toggleSelect(id: number) {
    setSelectedIds((prev) =>
      prev.includes(id) ? prev.filter((item) => item !== id) : [...prev, id],
    );
    setPlanned(null);
  }

  async function handlePlan(overridePrompt?: string) {
    const taskPrompt = (overridePrompt ?? prompt).trim();
    if (overridePrompt) setPrompt(overridePrompt);
    setError(null);
    setExecution(null);
    setPlanned(null);
    if (orderedSelectedIds.length === 0) {
      setError('Upload and select at least 1 file first.');
      return;
    }
    if (!taskPrompt) {
      setError("Describe what you want to do (or click a quick-action chip below your files).");
      return;
    }

    setPlanning(true);
    try {
      const res = await planWorkflow(taskPrompt, orderedSelectedIds);
      setPlanned(res);
    } catch (err) {
      setError(err instanceof ApiError ? err.message : 'Could not build a workflow plan.');
    } finally {
      setPlanning(false);
    }
  }

  async function handleQuickRun(tool: ToolDescriptor, matchingIds: number[]) {
    setError(null);
    setPlanned(null);
    setRunningQuick(tool.name);
    lastRunBeforeFileRef.current = matchingIds.length > 0 ? (rawFilesRef.current.get(matchingIds[0]) ?? null) : null;
    trackEvent('workpilot_flow_started', { flow: 'workspace_quick_tool' });
    try {
      const res = await runManualTool(tool.name, matchingIds, {});
      setExecution(res);
    } catch (err) {
      trackEvent('workpilot_flow_failed', { flow: 'workspace_quick_tool' });
      setError(err instanceof ApiError ? err.message : `Failed to run ${tool.label}.`);
    } finally {
      setRunningQuick(null);
    }
  }

  async function handleExecute() {
    if (!planned) return;
    setError(null);
    setExecuting(true);
    lastRunBeforeFileRef.current = orderedSelectedIds.length > 0
      ? (rawFilesRef.current.get(orderedSelectedIds[0]) ?? null)
      : null;
    trackEvent('workpilot_flow_started', { flow: 'workspace_dag' });
    try {
      const res = await executeWorkflow(planned.workflowId);
      setExecution(res);
      setPlanned(null);
    } catch (err) {
      trackEvent('workpilot_flow_failed', { flow: 'workspace_dag' });
      setError(err instanceof ApiError ? err.message : 'Failed to execute workflow.');
    } finally {
      setExecuting(false);
    }
  }

  async function handleCancel() {
    if (!execution) return;
    setCancelling(true);
    try {
      const res = await cancelWorkflow(execution.workflowId);
      setExecution(res);
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Failed to cancel run.');
    } finally {
      setCancelling(false);
    }
  }

  async function handleChainArtifact(artifact: ArtifactDto) {
    setError(null);
    const promoted = await promoteArtifact(artifact.id);
    setFiles((prev) => [...prev, promoted]);
    setSelectedIds([promoted.id]);
    setExecution(null);
    setPlanned(null);
    setPrompt('');
    window.scrollTo({ top: 0, behavior: 'smooth' });
  }

  async function handleResume() {
    if (!execution) return;
    setResuming(true);
    setError(null);
    try {
      const status = await resumeWorkflow(execution.workflowId);
      setExecution(status);
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Could not resume workflow.');
    } finally {
      setResuming(false);
    }
  }

  async function handleApproveAndExecute() {
    if (!planned) return;
    if (planned.plan.requiresApproval) {
      await approveWorkflow(planned.workflowId).catch(() => {});
    }
    await handleExecute();
  }

  function handleStartNewTask() {
    setExecution(null);
    setPlanned(null);
    setPrompt('');
    setError(null);
    window.scrollTo({ top: 0, behavior: 'smooth' });
  }

  return (
    <div className="space-y-8">
      <section className="wp-grid-bg border-b border-[var(--wp-border)]">
        <div className="mx-auto grid max-w-6xl gap-5 px-4 py-5 sm:gap-7 sm:px-6 sm:py-6 lg:grid-cols-[1.12fr_0.88fr] lg:items-start">
          <div>
            <span className="font-mono-wp inline-flex items-center gap-2 rounded-full border border-[var(--wp-border)] bg-[var(--wp-surface)] px-2.5 py-0.5 text-[10px] font-medium text-[var(--wp-text-muted)]">
              <span aria-hidden="true" className="h-1.5 w-1.5 rounded-full bg-[var(--wp-accent)]" />
              Zero login · Private · No watermarks
            </span>
            <h1 className="mt-3 text-3xl font-bold leading-[1.06] tracking-tight sm:text-4xl lg:text-[42px]">
              Upload any files.{' '}
              <span className="mt-0.5 inline-block text-[var(--wp-accent)] sm:mt-1 sm:block">
                Describe the task.
              </span>
            </h1>
            <p className="mt-2.5 max-w-lg text-sm leading-relaxed text-[var(--wp-text-muted)]">
              PDF, Word, Excel, PowerPoint, images, and forms — auto-converted and chained privately in seconds.
            </p>

            {/* Quick-launch high-demand shortcuts (single-row scroll on mobile) */}
            <div className="mt-3 flex gap-1.5 overflow-x-auto pb-0.5 sm:flex-wrap sm:overflow-visible sm:pb-0">
              <a
                href="/passport-photo-resizer"
                className="shrink-0 rounded-full border border-[var(--wp-border)] bg-[var(--wp-surface)] px-2.5 py-1 text-[11px] font-medium text-[var(--wp-text)] transition hover:border-[var(--wp-accent)] hover:text-[var(--wp-accent-text)]"
              >
                Passport Photo &lt; 50KB
              </a>
              <a
                href="/compress-pdf-to-200kb"
                className="shrink-0 rounded-full border border-[var(--wp-border)] bg-[var(--wp-surface)] px-2.5 py-1 text-[11px] font-medium text-[var(--wp-text)] transition hover:border-[var(--wp-accent)] hover:text-[var(--wp-accent-text)]"
              >
                PDF &lt; 200KB
              </a>
              <a
                href="/print-shop-drop"
                className="shrink-0 rounded-full border border-[var(--wp-border)] bg-[var(--wp-surface)] px-2.5 py-1 text-[11px] font-medium text-[var(--wp-text)] transition hover:border-[var(--wp-accent)] hover:text-[var(--wp-accent-text)]"
              >
                Print-Shop Drop
              </a>
              <a
                href="/google-form-autofill"
                className="shrink-0 rounded-full border border-[var(--wp-border)] bg-[var(--wp-surface)] px-2.5 py-1 text-[11px] font-medium text-[var(--wp-text)] transition hover:border-[var(--wp-accent)] hover:text-[var(--wp-accent-text)]"
              >
                Form Autofill
              </a>
            </div>

            {loadingFiles && (
              <p className="font-mono-wp mt-3 rounded-lg border border-[var(--wp-border)] bg-[var(--wp-surface)] px-3 py-1.5 text-[11px] text-[var(--wp-text-muted)]">
                {slowLoad
                  ? 'Waking up the server… free-tier cold starts can take 30–60s.'
                  : 'Connecting to workspace…'}
              </p>
            )}

            {/* Highlighted AI Workflow Planner Composer Card — fits above the fold! */}
            <div className="wp-ai-composer mt-4 overflow-hidden">
              <div className="flex items-center justify-between gap-2 border-b border-[var(--wp-border)] bg-[var(--wp-surface-sunken)] px-3.5 py-2">
                <label
                  htmlFor="task-prompt"
                  className="flex items-center gap-2 text-xs font-semibold text-[var(--wp-text)]"
                >
                  <span
                    aria-hidden="true"
                    className="grid h-5 w-5 place-items-center rounded-md bg-[var(--wp-accent)] text-[10px] font-bold text-[var(--wp-accent-fg)]"
                  >
                    ✦
                  </span>
                  <span>AI Workflow Planner</span>
                </label>
                <span className="hidden items-center gap-1 text-[10px] text-[var(--wp-text-muted)] sm:flex">
                  <kbd className="wp-kbd">Ctrl</kbd>
                  <kbd className="wp-kbd">Enter</kbd>
                  <span>to plan</span>
                </span>
              </div>

              <div className="p-3.5">
                <textarea
                  id="task-prompt"
                  rows={2}
                  value={prompt}
                  onChange={(e) => setPrompt(e.target.value)}
                  onKeyDown={(e) => {
                    if ((e.ctrlKey || e.metaKey) && e.key === 'Enter' && !planning && !uploading) {
                      e.preventDefault();
                      void handlePlan();
                    }
                  }}
                  placeholder="Type anything — e.g. Remove last page, watermark DRAFT, compress under 500 KB"
                  className="w-full resize-y border-none bg-transparent text-base leading-snug text-[var(--wp-text)] placeholder:text-[var(--wp-text-subtle)] focus:shadow-none focus:outline-none sm:text-[14px]"
                />

                <div className="mt-2.5 flex gap-1.5 overflow-x-auto pb-0.5 sm:flex-wrap sm:overflow-visible sm:pb-0">
                  {EXAMPLES.map((ex) => (
                    <button
                      key={ex}
                      type="button"
                      onClick={() => setPrompt(ex)}
                      className="shrink-0 rounded-full border border-[var(--wp-border)] bg-[var(--wp-surface-sunken)] px-2.5 py-1 text-left text-[11px] font-medium text-[var(--wp-text-muted)] transition hover:border-[var(--wp-border-strong)] hover:text-[var(--wp-text)]"
                    >
                      {ex}
                    </button>
                  ))}
                </div>

                {error && (
                  <p role="alert" className="wp-badge-rose mt-2.5 px-3 py-1.5 text-[11px] font-medium">
                    {error}
                  </p>
                )}

                <div className="mt-3 flex flex-wrap items-center justify-between gap-2.5 border-t border-[var(--wp-border)] pt-3">
                  <span className="font-mono-wp text-[11px] text-[var(--wp-text-muted)]">
                    {orderedSelectedIds.length} file{orderedSelectedIds.length === 1 ? '' : 's'} selected
                  </span>
                  <div className="flex flex-wrap items-center gap-2">
                    {files.length === 0 && (
                      <button
                        type="button"
                        disabled={uploading}
                        onClick={loadSampleCsv}
                        className="wp-btn wp-btn-secondary"
                      >
                        Try Sample File
                      </button>
                    )}
                    <button
                      type="button"
                      disabled={planning || uploading}
                      onClick={() => void handlePlan()}
                      className="wp-btn wp-btn-primary"
                    >
                      {planning ? 'Planning…' : 'Plan Workflow →'}
                    </button>
                  </div>
                </div>
              </div>
            </div>
          </div>

          <div className="space-y-3">
            <DropZone
              files={files}
              uploading={uploading}
              onUpload={handleUpload}
              onRemove={handleRemove}
              onReorder={handleReorder}
              selectedIds={selectedIds}
              onToggleSelect={toggleSelect}
              error={error}
            />
            {advisories.length > 0 && (
              <div className="space-y-1 border-2 border-[#171717] bg-[#ffdf38]/55 px-3 py-2 text-xs">
                <p className="font-mono-wp text-[10px] font-bold uppercase">Content Checks</p>
                {advisories.map((msg, i) => (
                  <p key={i}>{msg}</p>
                ))}
              </div>
            )}

            {(hasMixedConvertible || compatibleTools.length > 0) && (
              <div className="wp-card-sm bg-[#fffdf5] p-3.5">
                <div className="flex items-center justify-between gap-2">
                  <p className="font-mono-wp text-[10px] font-bold uppercase tracking-wider text-neutral-700">
                    Quick actions
                  </p>
                  {onOpenToolkit && (
                    <button
                      type="button"
                      onClick={() => onOpenToolkit()}
                      className="font-mono-wp text-[10px] font-bold uppercase underline hover:text-[#7340cb]"
                    >
                      All tools →
                    </button>
                  )}
                </div>
                <div className="mt-2.5 flex flex-wrap gap-2">
                  {hasMixedConvertible && (
                    <button
                      type="button"
                      disabled={planning}
                      onClick={() => void handlePlan('Convert & merge all into one PDF')}
                      className="font-mono-wp border-2 border-[#171717] bg-[#ffdf38] px-3 py-1.5 text-[11px] font-bold hover:bg-[#ceff75]"
                    >
                      Convert &amp; Merge to PDF
                    </button>
                  )}
                  {compatibleTools.map(({ tool, matchingIds, canRunNow, needsMore }) => {
                    const isRunningThis = runningQuick === tool.name;
                    return (
                      <button
                        key={tool.name}
                        type="button"
                        disabled={!canRunNow || runningQuick !== null}
                        title={
                          canRunNow
                            ? tool.description
                            : `Add ${needsMore} more ${tool.acceptedExtensions[0]?.toUpperCase() ?? ''} file(s)`
                        }
                        onClick={() => void handleQuickRun(tool, matchingIds)}
                        className={`font-mono-wp border-2 border-[#171717] px-2.5 py-1.5 text-[11px] font-bold transition ${
                          canRunNow
                            ? 'bg-[#ceff75] hover:bg-[#ffdf38]'
                            : 'cursor-not-allowed border-dashed bg-neutral-100 text-neutral-500'
                        }`}
                      >
                        {isRunningThis
                          ? `Running ${tool.label}…`
                          : canRunNow
                            ? tool.label
                            : `${tool.label} (+${needsMore})`}
                      </button>
                    );
                  })}
                </div>
              </div>
            )}

            <p className="font-mono-wp text-[11px] text-neutral-800">
              Tip: Press <kbd className="border border-[#171717] bg-white px-1 font-bold">Ctrl+V</kbd> anywhere with a screenshot, Google Form link, or prompt text.
            </p>
          </div>
        </div>
      </section>

      <div ref={resultsRef} className="scroll-mt-20 mx-auto max-w-6xl space-y-6 px-4 pb-12 sm:px-6">
        {planned && (
          <WorkflowPreview
            key={planned.workflowId}
            plan={planned.plan}
            budget={planned.budget}
            executing={executing}
            autoRun={autoRun}
            onToggleAutoRun={setAutoRun}
            onExecute={(editedPlan) => {
              if (editedPlan) {
                setPlanned((prev) => (prev ? { ...prev, plan: editedPlan } : prev));
              }
              void handleApproveAndExecute();
            }}
            onDiscard={() => setPlanned(null)}
            onOpenTool={onOpenToolkit ? (toolName) => onOpenToolkit(toolName) : undefined}
          />
        )}

        {execution && (
          <ExecutionTracker
            execution={execution}
            onCancel={() => void handleCancel()}
            cancelling={cancelling}
            onResume={() => void handleResume()}
            resuming={resuming}
            onChainArtifact={handleChainArtifact}
            onStartNewTask={handleStartNewTask}
          />
        )}

        {!planned && !execution && (
          <div className="space-y-10">
            {/* 3 Core Use Cases */}
            <div className="grid gap-5 md:grid-cols-3">
              <div className="wp-card bg-[#c4adff] p-5">
                <p className="font-mono-wp text-xs font-bold uppercase">Merge &amp; Compress</p>
                <h3 className="mt-2 text-lg font-bold">Ready for any upload portal</h3>
                <p className="mt-1.5 text-sm leading-relaxed">
                  Combine Word, Excel, PPT, photos, and PDFs into one file—and shrink it to fit
                  200 KB, 500 KB, or 2 MB submission limits.
                </p>
              </div>
              <div className="wp-card bg-[#ceff75] p-5">
                <p className="font-mono-wp text-xs font-bold uppercase">Edit, Sign &amp; Fill</p>
                <h3 className="mt-2 text-lg font-bold">Handle paperwork in one place</h3>
                <p className="mt-1.5 text-sm leading-relaxed">
                  Reorder or delete PDF pages, extract a clean signature from a photo, edit Word/PDF
                  text, and auto-fill forms from your resume.
                </p>
              </div>
              <div className="wp-card bg-[#ff8d63] p-5">
                <p className="font-mono-wp text-xs font-bold uppercase">Share Anywhere</p>
                <h3 className="mt-2 text-lg font-bold">Move files across devices fast</h3>
                <p className="mt-1.5 text-sm leading-relaxed">
                  Generate a short code to send text or small files between your phone and lab PC—no
                  login, with optional password and auto-delete.
                </p>
              </div>
            </div>

            {/* Clean Guide to Every Section */}
            <section className="space-y-4">
              <div className="flex flex-wrap items-end justify-between gap-2">
                <div>
                  <h2 className="text-xl font-bold tracking-tight">Explore every section</h2>
                  <p className="mt-0.5 text-sm text-neutral-600">
                    Jump straight to the tool that fits your task.
                  </p>
                </div>
                <span className="font-mono-wp text-[11px] text-neutral-500">
                  Press ⌘K anytime to search
                </span>
              </div>

              <div className="grid gap-4 sm:grid-cols-2 lg:grid-cols-3">
                {[
                  {
                    href: '/passport-photo-resizer',
                    cat: 'Images',
                    title: 'Passport Photo Resizer',
                    desc: 'Exact 200×230 px under 50KB with locked aspect ratio — runs inside your browser.',
                    preview: (
                      <div className="flex items-center gap-3">
                        <div className="grid h-16 w-14 place-items-center rounded-md border border-[var(--wp-border-strong)] bg-[var(--wp-surface)] text-[10px] font-medium text-[var(--wp-text-muted)]">
                          200×230
                        </div>
                        <div className="space-y-1.5 text-left">
                          <span className="wp-badge-emerald font-mono-wp inline-block px-2 py-0.5 text-[10px] font-medium">
                            PASS · 42 KB
                          </span>
                          <div className="h-1.5 w-16 rounded-full bg-[var(--wp-border-strong)]" />
                          <div className="h-1.5 w-10 rounded-full bg-[var(--wp-border)]" />
                        </div>
                      </div>
                    ),
                  },
                  {
                    href: '/compress-pdf-to-200kb',
                    cat: 'PDF',
                    title: 'Compress PDF',
                    desc: 'Shrink PDFs cleanly under 200KB, 500KB, or 1MB for strict portal limits.',
                    preview: (
                      <div className="flex items-center gap-3">
                        <div className="grid h-16 w-12 place-items-center rounded border border-[var(--wp-border-strong)] bg-[var(--wp-surface)] font-mono-wp text-[9px] text-[var(--wp-text-muted)]">
                          4.2 MB
                        </div>
                        <span className="font-mono-wp text-xs text-[var(--wp-accent-text)]">→</span>
                        <div className="grid h-12 w-10 place-items-center rounded border border-[var(--wp-accent-border)] bg-[var(--wp-accent-soft)] font-mono-wp text-[9px] font-semibold text-[var(--wp-accent-text)]">
                          190 KB
                        </div>
                      </div>
                    ),
                  },
                  {
                    href: '/print-shop-drop',
                    cat: 'Quick Drop',
                    title: 'Print-Shop Drop',
                    desc: 'Send files with a 6-digit code & QR — burns automatically after 1 download / 15 min.',
                    preview: (
                      <div className="flex items-center gap-3 rounded-lg border border-[var(--wp-border-strong)] bg-[var(--wp-surface)] px-3.5 py-2.5">
                        <div className="grid grid-cols-3 gap-0.5">
                          <span className="h-2.5 w-2.5 rounded-[2px] bg-[var(--wp-text)]" />
                          <span className="h-2.5 w-2.5 rounded-[2px] bg-[var(--wp-border)]" />
                          <span className="h-2.5 w-2.5 rounded-[2px] bg-[var(--wp-text)]" />
                          <span className="h-2.5 w-2.5 rounded-[2px] bg-[var(--wp-border)]" />
                          <span className="h-2.5 w-2.5 rounded-[2px] bg-[var(--wp-accent)]" />
                          <span className="h-2.5 w-2.5 rounded-[2px] bg-[var(--wp-border)]" />
                          <span className="h-2.5 w-2.5 rounded-[2px] bg-[var(--wp-text)]" />
                          <span className="h-2.5 w-2.5 rounded-[2px] bg-[var(--wp-text)]" />
                          <span className="h-2.5 w-2.5 rounded-[2px] bg-[var(--wp-text)]" />
                        </div>
                        <span className="font-mono-wp text-sm font-bold tracking-[0.18em] text-[var(--wp-text)]">
                          482 910
                        </span>
                      </div>
                    ),
                  },
                  {
                    href: '/sign-pdf',
                    cat: 'Studio',
                    title: 'Sign PDF',
                    desc: 'Draw with mouse or touch, extract clean ink from paper, and place on any page.',
                    preview: (
                      <div className="flex h-16 w-40 items-center justify-center rounded-lg border border-[var(--wp-border-strong)] bg-[var(--wp-surface)] px-4">
                        <svg viewBox="0 0 120 32" className="h-7 w-full" fill="none" aria-hidden="true">
                          <path
                            d="M6 24 C 16 4, 24 28, 34 12 C 42 2, 46 24, 58 14 C 66 8, 72 20, 82 14 C 94 7, 102 18, 114 10"
                            stroke="currentColor"
                            strokeWidth="2.4"
                            strokeLinecap="round"
                            className="text-[var(--wp-accent-text)]"
                          />
                        </svg>
                      </div>
                    ),
                  },
                  {
                    href: '/google-form-autofill',
                    cat: 'Forms',
                    title: 'Form Agent',
                    desc: 'Match your resume to public Google Forms, review answers, and copy in one click.',
                    preview: (
                      <div className="w-44 space-y-1.5 rounded-lg border border-[var(--wp-border-strong)] bg-[var(--wp-surface)] p-2.5 text-left">
                        <div className="flex items-center justify-between text-[9px]">
                          <span className="font-mono-wp text-[var(--wp-text-muted)]">Email</span>
                          <span className="wp-badge-emerald px-1.5 py-0 text-[8px] font-medium">Exact</span>
                        </div>
                        <div className="rounded border border-[var(--wp-accent-border)] bg-[var(--wp-accent-soft)] px-2 py-1 font-mono-wp text-[9px] text-[var(--wp-text)]">
                          alex@college.edu
                        </div>
                      </div>
                    ),
                  },
                  {
                    href: '/merge-excel-and-pdf',
                    cat: 'Workspace',
                    title: 'Convert & Merge',
                    desc: 'Mix Excel, Word, images, and PDFs — auto-converted and merged in your exact order.',
                    preview: (
                      <div className="flex items-center gap-2 font-mono-wp text-[9px] font-semibold">
                        <span className="rounded border border-[var(--wp-border-strong)] bg-[var(--wp-surface)] px-2 py-1 text-[var(--wp-text-muted)]">
                          XLSX
                        </span>
                        <span className="text-[var(--wp-text-subtle)]">+</span>
                        <span className="rounded border border-[var(--wp-border-strong)] bg-[var(--wp-surface)] px-2 py-1 text-[var(--wp-text-muted)]">
                          DOCX
                        </span>
                        <span className="text-[var(--wp-accent-text)]">→</span>
                        <span className="rounded border border-[var(--wp-accent-border)] bg-[var(--wp-accent-soft)] px-2 py-1 text-[var(--wp-accent-text)]">
                          PDF
                        </span>
                      </div>
                    ),
                  },
                ].map((card) => (
                  <a
                    key={card.href}
                    href={card.href}
                    className="wp-card group flex h-full flex-col overflow-hidden text-left transition hover:-translate-y-0.5 hover:border-[var(--wp-border-strong)]"
                  >
                    <div className="wp-preview-stage flex h-32 items-center justify-center p-4">
                      {card.preview}
                    </div>
                    <div className="flex flex-1 flex-col justify-between p-4">
                      <div>
                        <span className="font-mono-wp text-[10px] font-medium uppercase tracking-wider text-[var(--wp-accent-text)]">
                          {card.cat}
                        </span>
                        <h3 className="mt-1 text-sm font-semibold text-[var(--wp-text)]">
                          {card.title}
                        </h3>
                        <p className="mt-1 text-xs leading-relaxed text-[var(--wp-text-muted)]">
                          {card.desc}
                        </p>
                      </div>
                      <span className="mt-3 inline-flex items-center gap-1 text-xs font-medium text-[var(--wp-text-muted)] transition group-hover:text-[var(--wp-text)]">
                        Open <span aria-hidden="true">→</span>
                      </span>
                    </div>
                  </a>
                ))}
              </div>
            </section>

            {/* How It Works + What Makes WorkPilot Different */}
            <section className="grid gap-5 lg:grid-cols-2">
              <div className="wp-card-sm space-y-3 p-5">
                <h2 className="text-base font-bold">How it works</h2>
                <ol className="space-y-2.5 text-sm">
                  <li className="flex items-start gap-3">
                    <span className="font-mono-wp mt-0.5 grid h-6 w-6 shrink-0 place-items-center border-2 border-[#171717] bg-[#ffdf38] text-xs font-bold">
                      1
                    </span>
                    <span className="text-neutral-700">
                      <strong className="text-[#171717]">Add your files</strong> by dragging,
                      pasting (<kbd className="font-mono-wp text-[11px]">Ctrl+V</kbd>), or trying
                      a one-click sample.
                    </span>
                  </li>
                  <li className="flex items-start gap-3">
                    <span className="font-mono-wp mt-0.5 grid h-6 w-6 shrink-0 place-items-center border-2 border-[#171717] bg-[#c4adff] text-xs font-bold">
                      2
                    </span>
                    <span className="text-neutral-700">
                      <strong className="text-[#171717]">Describe the result</strong> or open a
                      specific tool—WorkPilot plans the exact order and checks every output.
                    </span>
                  </li>
                  <li className="flex items-start gap-3">
                    <span className="font-mono-wp mt-0.5 grid h-6 w-6 shrink-0 place-items-center border-2 border-[#171717] bg-[#ceff75] text-xs font-bold">
                      3
                    </span>
                    <span className="text-neutral-700">
                      <strong className="text-[#171717]">Download or share</strong> via a quick
                      code, and grab before/after copies anytime from History.
                    </span>
                  </li>
                </ol>
              </div>

              <div className="wp-card-sm space-y-3 p-5">
                <h2 className="text-base font-bold">Why people choose WorkPilot</h2>
                <ul className="grid gap-2.5 text-xs leading-relaxed sm:grid-cols-2">
                  <li className="border border-neutral-300 bg-[#fffdf5] p-3">
                    <strong className="block text-sm">No account wall</strong>
                    <span className="text-neutral-600">
                      Zero login, zero signup, zero watermarks. Open and finish your task in seconds.
                    </span>
                  </li>
                  <li className="border border-neutral-300 bg-[#fffdf5] p-3">
                    <strong className="block text-sm">Privacy first</strong>
                    <span className="text-neutral-600">
                      Many tools run right inside your browser; Quick Drop supports AES-256
                      passphrase encryption and burn-after-read.
                    </span>
                  </li>
                  <li className="border border-neutral-300 bg-[#fffdf5] p-3">
                    <strong className="block text-sm">Multi-step in one click</strong>
                    <span className="text-neutral-600">
                      Mix Word, Excel, images, and PDFs without bouncing between five separate
                      websites.
                    </span>
                  </li>
                  <li className="border border-neutral-300 bg-[#fffdf5] p-3">
                    <strong className="block text-sm">Safe on-device history</strong>
                    <span className="text-neutral-600">
                      Before &amp; after files stay in your own browser storage—never kept on our
                      servers.
                    </span>
                  </li>
                </ul>
              </div>
            </section>
          </div>
        )}
      </div>
    </div>
  );
}
