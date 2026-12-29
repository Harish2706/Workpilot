import { useDeferredValue, useEffect, useMemo, useRef, useState } from 'react';
import { promoteArtifact } from '../api/artifacts';
import { ApiError } from '../api/client';
import { deleteFile, listFiles, uploadFiles } from '../api/files';
import { listTools } from '../api/tools';
import { cancelWorkflow, getWorkflowStatus, runManualTool } from '../api/workflows';
import {
  BROWSER_TOOLS,
  BrowserToolPanel,
  type BrowserToolDef,
} from '../components/BrowserToolPanel';
import { DropZone } from '../components/DropZone';
import { ExecutionTracker } from '../components/ExecutionTracker';
import { smartRankTools } from '../utils/smartToolSearch';
import type {
  ArtifactDto,
  ExecutionStatusResponse,
  ToolDescriptor,
  ToolParamSpec,
  UploadedFileDto,
} from '../types';

type FilterId = 'popular' | 'pdf' | 'image' | 'excel' | 'word' | 'archive' | 'utilities';

type ToolItem =
  | { kind: 'backend'; name: string; label: string; description: string; rank: number; data: ToolDescriptor }
  | { kind: 'browser'; name: string; label: string; description: string; rank: number; data: BrowserToolDef };

const FILTERS: { id: FilterId; label: string }[] = [
  { id: 'popular', label: 'Popular' },
  { id: 'pdf', label: 'PDF' },
  { id: 'image', label: 'Images' },
  { id: 'excel', label: 'Excel' },
  { id: 'word', label: 'Docs & Slides' },
  { id: 'archive', label: 'ZIP' },
  { id: 'utilities', label: 'Utilities' },
];

const HIDDEN_MANUAL_TOOLS = new Set(['validate_pdf']);

function matchesFilter(item: ToolItem, filter: FilterId): boolean {
  if (filter === 'popular') return true;
  if (item.kind === 'browser') {
    return item.data.category === filter;
  }
  const t = item.data;
  switch (filter) {
    case 'pdf':
      return t.name !== 'create_zip' && t.acceptedExtensions.includes('pdf');
    case 'image':
      return (
        t.name !== 'create_zip' &&
        t.acceptedExtensions.some((e) => ['png', 'jpg', 'jpeg', 'webp'].includes(e))
      );
    case 'excel':
      return (
        t.name !== 'create_zip' &&
        t.acceptedExtensions.some((e) => ['xlsx', 'xls', 'csv', 'tsv'].includes(e))
      );
    case 'word':
      return (
        t.name !== 'create_zip' &&
        t.acceptedExtensions.some((e) =>
          ['docx', 'doc', 'txt', 'md', 'pptx', 'ppt'].includes(e),
        )
      );
    case 'archive':
      return t.category === 'ARCHIVE' || t.name === 'create_zip';
    default:
      return false;
  }
}

function selectChoicesFor(toolName: string, spec: ToolParamSpec): string[] | null {
  if (
    (toolName === 'pdf_to_images' ||
      toolName === 'convert_image' ||
      toolName === 'batch_image_process') &&
    spec.name === 'format'
  ) {
    return ['png', 'jpg'];
  }
  if (toolName === 'pdf_to_excel' && spec.name === 'format') return ['xlsx', 'csv'];
  if ((toolName === 'rotate_pdf' || toolName === 'rotate_image') && spec.name === 'degrees') {
    return ['90', '180', '270'];
  }
  if (toolName === 'nup_pdf' && spec.name === 'pagesPerSheet') return ['2', '4', '6', '9'];
  if (toolName === 'crop_image' && spec.name === 'ratio') return ['1:1', '4:5', '16:9', 'circle'];
  if (toolName === 'blur_redact_image' && spec.name === 'mode') return ['pixelate', 'solid'];
  if (
    spec.name === 'removeBlank' ||
    spec.name === 'circle' ||
    spec.name === 'normalizeHeaders' ||
    spec.name === 'deduplicate'
  ) {
    return ['true', 'false'];
  }
  return null;
}

interface ToolkitPageProps {
  initialToolName?: string;
}

export function ToolkitPage({ initialToolName }: ToolkitPageProps) {
  const [tools, setTools] = useState<ToolDescriptor[]>([]);
  const [files, setFiles] = useState<UploadedFileDto[]>([]);
  const [selectedIds, setSelectedIds] = useState<number[]>([]);
  const [activeFilter, setActiveFilter] = useState<FilterId>('popular');
  const [showAll, setShowAll] = useState(false);
  const [search, setSearch] = useState('');
  const [selectedItemName, setSelectedItemName] = useState<string | null>(null);
  const [paramValues, setParamValues] = useState<Record<string, string>>({});
  const [loading, setLoading] = useState(true);
  const [uploading, setUploading] = useState(false);
  const [running, setRunning] = useState(false);
  const [cancelling, setCancelling] = useState(false);
  const [execution, setExecution] = useState<ExecutionStatusResponse | null>(null);
  const [error, setError] = useState<string | null>(null);
  const runnerRef = useRef<HTMLDivElement>(null);

  useEffect(() => {
    setLoading(true);
    void Promise.all([listTools(), listFiles()])
      .then(([toolList, fileList]) => {
        const sorted = [...toolList].sort(
          (a, b) => (a.popularityRank ?? 999) - (b.popularityRank ?? 999),
        );
        setTools(sorted);
        setSelectedItemName(initialToolName ?? sorted[0]?.name ?? BROWSER_TOOLS[0].id);
        setFiles(fileList);
        setSelectedIds(fileList.map((f) => f.id));
      })
      .catch((err) => setError(err instanceof Error ? err.message : 'Failed to load tools.'))
      .finally(() => setLoading(false));
  }, []);

  useEffect(() => {
    if (!initialToolName) return;
    setSelectedItemName(initialToolName);
    setParamValues({});
    setError(null);
    setActiveFilter('popular');
    setShowAll(true);
  }, [initialToolName]);

  useEffect(() => {
    if (!execution || (execution.status !== 'QUEUED' && execution.status !== 'RUNNING')) {
      return;
    }
    const timer = window.setInterval(() => {
      void getWorkflowStatus(execution.workflowId).then(setExecution).catch(() => {});
    }, 1500);
    return () => window.clearInterval(timer);
  }, [execution]);

  const allItems: ToolItem[] = useMemo(() => {
    const backend: ToolItem[] = tools
      .filter((t) => !HIDDEN_MANUAL_TOOLS.has(t.name))
      .map((t) => ({
        kind: 'backend',
        name: t.name,
        label: t.label,
        description: t.description,
        rank: t.popularityRank ?? 999,
        data: t,
      }));
    const browser: ToolItem[] = BROWSER_TOOLS.map((b) => ({
      kind: 'browser',
      name: b.id,
      label: b.label,
      description: b.description,
      rank: b.rank,
      data: b,
    }));
    return [...backend, ...browser].sort((a, b) => a.rank - b.rank);
  }, [tools]);

  const deferredSearch = useDeferredValue(search);
  const query = deferredSearch.trim().toLowerCase();

  const filteredItems = useMemo(() => {
    const byCategory = allItems.filter((item) => matchesFilter(item, activeFilter));
    if (!query) return byCategory;
    // Search across ALL tools when typing so users never miss a tool behind a category tab
    const ranked = smartRankTools(
      allItems.map((item) => ({
        ...item,
        extensions: item.kind === 'backend' ? item.data.acceptedExtensions : undefined,
      })),
      deferredSearch,
    );
    return ranked;
  }, [allItems, activeFilter, query, deferredSearch]);

  const visibleItems =
    activeFilter === 'popular' && !query && !showAll
      ? filteredItems.slice(0, 12)
      : filteredItems;

  const selectedItem = allItems.find((i) => i.name === selectedItemName) ?? allItems[0] ?? null;
  const selectedTool = selectedItem?.kind === 'backend' ? selectedItem.data : null;

  const orderedSelectedCompatible = useMemo(() => {
    if (!selectedTool) return [];
    return files.filter(
      (f) =>
        selectedIds.includes(f.id) &&
        selectedTool.acceptedExtensions.includes(f.fileExtension.toLowerCase()),
    );
  }, [files, selectedIds, selectedTool]);

  function handlePickItem(item: ToolItem) {
    setSelectedItemName(item.name);
    setParamValues({});
    setError(null);
    if (item.kind === 'backend') {
      const compatibleIds = files
        .filter((f) => item.data.acceptedExtensions.includes(f.fileExtension.toLowerCase()))
        .map((f) => f.id);
      if (compatibleIds.length > 0) setSelectedIds(compatibleIds);
    }
    if (window.innerWidth < 1024) {
      window.setTimeout(
        () => runnerRef.current?.scrollIntoView({ behavior: 'smooth', block: 'start' }),
        50,
      );
    }
  }

  async function handleUpload(selected: File[]) {
    setError(null);
    setUploading(true);
    try {
      const uploaded = await uploadFiles(selected);
      setFiles((prev) => [...prev, ...uploaded]);
      setSelectedIds((prev) => [...prev, ...uploaded.map((f) => f.id)]);
    } catch (err) {
      setError(err instanceof ApiError ? err.message : 'Upload failed.');
    } finally {
      setUploading(false);
    }
  }

  async function handleRemove(id: number) {
    try {
      await deleteFile(id);
      setFiles((prev) => prev.filter((f) => f.id !== id));
      setSelectedIds((prev) => prev.filter((item) => item !== id));
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Delete failed.');
    }
  }

  function handleReorder(orderedIds: number[]) {
    setFiles((prev) => {
      const byId = new Map(prev.map((f) => [f.id, f]));
      return orderedIds.map((id) => byId.get(id)).filter((f): f is UploadedFileDto => Boolean(f));
    });
  }

  async function handleRun() {
    if (!selectedTool) return;
    setError(null);
    setExecution(null);

    if (orderedSelectedCompatible.length < selectedTool.minInputs) {
      const need = selectedTool.minInputs - orderedSelectedCompatible.length;
      setError(
        `Add ${need} more ${selectedTool.acceptedExtensions[0]?.toUpperCase() ?? ''} file(s).`,
      );
      return;
    }

    const idsToSend = orderedSelectedCompatible
      .slice(0, selectedTool.maxInputs)
      .map((f) => f.id);

    const params: Record<string, unknown> = {};
    for (const spec of selectedTool.parameters) {
      const raw = paramValues[spec.name];
      if (raw !== undefined && raw.trim() !== '') {
        params[spec.name] = spec.type === 'number' ? Number(raw) : raw.trim();
      } else if (
        spec.defaultValue !== null &&
        spec.defaultValue !== undefined &&
        spec.defaultValue !== ''
      ) {
        params[spec.name] = spec.defaultValue;
      }
    }

    setRunning(true);
    try {
      const res = await runManualTool(selectedTool.name, idsToSend, params);
      setExecution(res);
    } catch (err) {
      setError(err instanceof ApiError ? err.message : 'Execution failed.');
    } finally {
      setRunning(false);
    }
  }

  async function handleChainArtifact(artifact: ArtifactDto) {
    setError(null);
    const promoted = await promoteArtifact(artifact.id);
    setFiles((prev) => [...prev, promoted]);
    setSelectedIds([promoted.id]);
    setExecution(null);
    runnerRef.current?.scrollIntoView({ behavior: 'smooth', block: 'start' });
  }

  const canRunSelected =
    selectedTool !== null && orderedSelectedCompatible.length >= selectedTool.minInputs;

  return (
    <div className="mx-auto max-w-6xl space-y-6 px-4 py-6 sm:px-6 sm:py-8">
      {/* Minimal header + search */}
      <div className="flex flex-wrap items-center justify-between gap-4">
        <h1 className="text-3xl font-bold tracking-tight">Tools</h1>
        <input
          type="search"
          value={search}
          onChange={(e) => setSearch(e.target.value)}
          onKeyDown={(e) => {
            if (e.key === 'Enter' && filteredItems.length > 0) {
              e.preventDefault();
              handlePickItem(filteredItems[0]);
            }
          }}
          placeholder="What do you want to do? (e.g. shrink pdf, transparent sign, blur)…"
          aria-label="Search tools"
          className="wp-input w-full py-2 text-sm sm:w-96"
        />
      </div>

      {/* Quiet category tabs */}
      <div className="flex flex-wrap gap-2" role="tablist" aria-label="Tool categories">
        {FILTERS.map((f) => {
          const active = activeFilter === f.id;
          return (
            <button
              key={f.id}
              type="button"
              role="tab"
              aria-selected={active}
              onClick={() => setActiveFilter(f.id)}
              className={`border-2 border-[#171717] px-3.5 py-1.5 text-xs font-bold transition ${
                active ? 'bg-[#171717] text-[#ffdf38]' : 'bg-white hover:bg-[#ffdf38]/40'
              }`}
            >
              {f.label}
            </button>
          );
        })}
      </div>

      {/* Calm 2-column layout: clean list on left, focused runner on right */}
      <div className="grid gap-6 xl:grid-cols-[1fr_400px] xl:items-start">
        <div className="min-w-0 space-y-4">
          {loading ? (
            <p className="py-6 text-sm text-neutral-600">Loading tools…</p>
          ) : visibleItems.length === 0 ? (
            <div className="py-10 text-center">
              <p className="text-sm font-bold">No matching tools.</p>
              <button
                type="button"
                onClick={() => {
                  setSearch('');
                  setActiveFilter('popular');
                }}
                className="mt-3 text-xs font-bold underline"
              >
                Clear search
              </button>
            </div>
          ) : (
            <>
              <div className="grid gap-2 sm:grid-cols-2">
                {visibleItems.map((item) => {
                  const active = selectedItem?.name === item.name;
                  return (
                    <button
                      key={item.name}
                      type="button"
                      title={item.description}
                      onClick={() => handlePickItem(item)}
                      className={`border px-4 py-3 text-left text-sm font-semibold transition ${
                        active
                          ? 'border-2 border-[#171717] bg-[#ffdf38] font-bold'
                          : 'border-neutral-300 bg-white hover:border-[#171717] hover:bg-[#fffdf5]'
                      }`}
                    >
                      {item.label}
                    </button>
                  );
                })}
              </div>

              {activeFilter === 'popular' && !query && filteredItems.length > 12 && (
                <button
                  type="button"
                  onClick={() => setShowAll((v) => !v)}
                  className="text-xs font-bold text-neutral-700 underline hover:text-[#171717]"
                >
                  {showAll ? 'Show fewer' : `Show all ${filteredItems.length} tools`}
                </button>
              )}
            </>
          )}
        </div>

        {/* Focused single runner */}
        <div ref={runnerRef} className="space-y-4 lg:sticky lg:top-6">
          {selectedItem?.kind === 'browser' ? (
            <BrowserToolPanel tool={selectedItem.data} />
          ) : selectedTool ? (
            <div className="wp-card space-y-4 p-5">
              <div className="border-b border-neutral-200 pb-3">
                <h2 className="text-xl font-bold tracking-tight">{selectedTool.label}</h2>
                <p className="mt-1 text-xs text-neutral-600">{selectedTool.description}</p>
              </div>

              <DropZone
                files={files}
                uploading={uploading}
                onUpload={handleUpload}
                onRemove={handleRemove}
                onReorder={handleReorder}
                selectedIds={selectedIds}
                onToggleSelect={(id) =>
                  setSelectedIds((prev) =>
                    prev.includes(id) ? prev.filter((x) => x !== id) : [...prev, id],
                  )
                }
                error={error}
              />

              {selectedTool.parameters.length > 0 && (
                <div className="space-y-3 border-t border-neutral-200 pt-3">
                  {selectedTool.parameters.map((spec) => {
                    const choices = selectChoicesFor(selectedTool.name, spec);
                    const defaultText =
                      spec.defaultValue !== null &&
                      spec.defaultValue !== undefined &&
                      spec.defaultValue !== ''
                        ? String(spec.defaultValue)
                        : '';
                    return (
                      <div key={spec.name}>
                        <label className="block text-xs font-bold">
                          {spec.label}
                          {spec.required && <span className="ml-1 text-red-700">*</span>}
                        </label>
                        {choices ? (
                          <select
                            value={paramValues[spec.name] ?? defaultText}
                            onChange={(e) =>
                              setParamValues((prev) => ({ ...prev, [spec.name]: e.target.value }))
                            }
                            className="wp-input mt-1 py-2 text-sm"
                          >
                            {choices.map((c) => (
                              <option key={c} value={c}>
                                {c.toUpperCase()}
                              </option>
                            ))}
                          </select>
                        ) : (
                          <input
                            type={
                              spec.type === 'password'
                                ? 'password'
                                : spec.type === 'number'
                                  ? 'number'
                                  : 'text'
                            }
                            value={paramValues[spec.name] ?? ''}
                            placeholder={defaultText || spec.description}
                            onChange={(e) =>
                              setParamValues((prev) => ({ ...prev, [spec.name]: e.target.value }))
                            }
                            className="wp-input mt-1 py-2 text-sm"
                          />
                        )}
                      </div>
                    );
                  })}
                </div>
              )}

              <button
                type="button"
                disabled={running || !canRunSelected}
                onClick={() => void handleRun()}
                className="wp-btn wp-btn-lime w-full"
              >
                {running
                  ? 'Running…'
                  : canRunSelected
                    ? `Run ${selectedTool.label}`
                    : `Add ${selectedTool.acceptedExtensions[0]?.toUpperCase() ?? ''} file`}
              </button>
            </div>
          ) : null}

          {execution && (
            <ExecutionTracker
              execution={execution}
              cancelling={cancelling}
              onChainArtifact={handleChainArtifact}
              onStartNewTask={() => {
                setExecution(null);
                setError(null);
              }}
              onCancel={async () => {
                setCancelling(true);
                try {
                  setExecution(await cancelWorkflow(execution.workflowId));
                } finally {
                  setCancelling(false);
                }
              }}
            />
          )}
        </div>
      </div>
    </div>
  );
}
