import { useEffect, useMemo, useState } from 'react';
import { promoteArtifact } from '../api/artifacts';
import { ApiError } from '../api/client';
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
import type {
  ArtifactDto,
  ExecutionStatusResponse,
  PlanResponse,
  ToolDescriptor,
  UploadedFileDto,
} from '../types';

const EXAMPLES = [
  'Convert & merge all into one PDF',
  'Combine PDFs under 4 MB',
  'Merge Excel & remove duplicates',
];

const QUICK_RANK: string[] = [
  'merge_pdf', 'compress_pdf', 'images_to_pdf', 'split_pdf', 'document_to_pdf',
  'spreadsheet_to_pdf', 'resize_image', 'compress_image', 'convert_image',
  'pdf_to_images', 'rotate_pdf', 'reorder_pdf', 'merge_excel', 'remove_duplicates',
  'csv_to_excel', 'excel_to_csv', 'page_numbers_pdf', 'watermark_pdf',
];

interface WorkspacePageProps {
  initialPrompt?: string;
  onOpenToolkit?: (toolName?: string) => void;
}

const PDF_CONVERTIBLE_EXTS = new Set([
  'pdf', 'docx', 'doc', 'xlsx', 'xls', 'pptx', 'ppt', 'csv', 'tsv', 'png', 'jpg', 'jpeg', 'webp', 'txt', 'md',
]);

export function WorkspacePage({ initialPrompt, onOpenToolkit }: WorkspacePageProps) {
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
  const [executing, setExecuting] = useState(false);
  const [cancelling, setCancelling] = useState(false);
  const [execution, setExecution] = useState<ExecutionStatusResponse | null>(null);
  const [resuming, setResuming] = useState(false);
  const [advisories, setAdvisories] = useState<string[]>([]);
  const [error, setError] = useState<string | null>(null);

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

  // Ctrl+V / Cmd+V paste-to-upload for screenshots or copied files
  useEffect(() => {
    const onPaste = (event: ClipboardEvent) => {
      const target = event.target as HTMLElement | null;
      if (target && (target.tagName === 'INPUT' || target.tagName === 'TEXTAREA')) {
        return;
      }
      const items = event.clipboardData?.files;
      if (items && items.length > 0 && !uploading) {
        event.preventDefault();
        void handleUpload(Array.from(items));
      }
    };
    window.addEventListener('paste', onPaste);
    return () => window.removeEventListener('paste', onPaste);
  });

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
    try {
      const res = await runManualTool(tool.name, matchingIds, {});
      setExecution(res);
    } catch (err) {
      setError(err instanceof ApiError ? err.message : `Failed to run ${tool.label}.`);
    } finally {
      setRunningQuick(null);
    }
  }

  async function handleExecute() {
    if (!planned) return;
    setError(null);
    setExecuting(true);
    try {
      const res = await executeWorkflow(planned.workflowId);
      setExecution(res);
      setPlanned(null);
    } catch (err) {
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
      <section className="wp-grid-bg border-b-[3px] border-[#171717]">
        <div className="mx-auto grid max-w-6xl gap-6 px-4 py-7 sm:gap-8 sm:px-6 sm:py-10 lg:grid-cols-[1.08fr_0.92fr] lg:items-start">
          <div>
            <span className="font-mono-wp inline-block border-2 border-[#171717] bg-white px-2.5 py-1 text-[11px] font-bold uppercase tracking-wider">
              No login · Auto-convert · Hybrid OSS Engine
            </span>
            <h1 className="mt-4 text-4xl font-bold leading-[1.02] tracking-tight sm:text-5xl">
              Upload any files.
              <br />
              <span className="mt-2 inline-block border-[3px] border-[#171717] bg-[#c4adff] px-2 pb-1">
                Describe the task.
              </span>
            </h1>
            <p className="mt-4 max-w-xl text-base leading-relaxed">
              Mix PDF, Word, Excel, PowerPoint, CSV, Images, and Markdown — WorkPilot auto-plans
              conversions, chains steps in your exact order, and checks every output file.
            </p>

            {loadingFiles && (
              <p className="font-mono-wp mt-4 border-2 border-[#171717] bg-white px-3 py-2 text-xs font-bold">
                {slowLoad
                  ? 'Waking up the server… free-tier cold starts can take 30–60s.'
                  : 'Connecting to workspace…'}
              </p>
            )}

            <div className="mt-6">
              <label htmlFor="task-prompt" className="font-mono-wp block text-xs font-bold uppercase">
                What should WorkPilot do?
              </label>
              <textarea
                id="task-prompt"
                rows={3}
                value={prompt}
                onChange={(e) => setPrompt(e.target.value)}
                onKeyDown={(e) => {
                  if ((e.ctrlKey || e.metaKey) && e.key === 'Enter' && !planning && !uploading) {
                    e.preventDefault();
                    void handlePlan();
                  }
                }}
                placeholder="e.g. Convert report.xlsx to PDF, then combine with contract.pdf under 4 MB"
                className="wp-input mt-2 resize-y"
              />
              <div className="mt-3 flex flex-wrap gap-2">
                {EXAMPLES.map((ex) => (
                  <button
                    key={ex}
                    type="button"
                    onClick={() => setPrompt(ex)}
                    className="font-mono-wp border-2 border-[#171717] bg-white px-2.5 py-1 text-left text-[11px] font-medium hover:bg-[#ceff75]"
                  >
                    {ex}
                  </button>
                ))}
              </div>
              <div className="mt-5 flex flex-wrap gap-3">
                <button
                  type="button"
                  disabled={planning || uploading}
                  onClick={() => void handlePlan()}
                  className="wp-btn wp-btn-secondary"
                >
                  {planning ? 'Planning DAG…' : 'Plan Workflow'}
                </button>
                {files.length === 0 && (
                  <button
                    type="button"
                    disabled={uploading}
                    onClick={loadSampleCsv}
                    className="wp-btn wp-btn-lime"
                  >
                    Try Sample File
                  </button>
                )}
                <span className="font-mono-wp self-center text-xs font-bold">
                  {orderedSelectedIds.length} file(s) selected
                </span>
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
              Files are isolated to your browser workspace and auto-expire after 2 hours on free
              ephemeral storage.
            </p>
          </div>
        </div>
      </section>

      <div className="mx-auto max-w-6xl space-y-6 px-6 pb-12">
        {planned && (
          <WorkflowPreview
            plan={planned.plan}
            budget={planned.budget}
            executing={executing}
            onExecute={() => void handleApproveAndExecute()}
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
        )}
      </div>
    </div>
  );
}
