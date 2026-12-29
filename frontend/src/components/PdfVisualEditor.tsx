import { useEffect, useRef, useState } from 'react';
import { PDFDocument, degrees } from 'pdf-lib';
import * as pdfjsLib from 'pdfjs-dist';
import pdfjsWorker from 'pdfjs-dist/build/pdf.worker.min.mjs?url';
import { formatBytes } from '../api/client';

pdfjsLib.GlobalWorkerOptions.workerSrc = pdfjsWorker;

interface PdfSource {
  id: number;
  name: string;
  bytes: Uint8Array;
}

interface PageItem {
  uid: string;
  sourceId: number;
  sourcePageIndex: number;
  rotation: number;
  thumbUrl: string;
  label: string;
}

interface PdfVisualEditorProps {
  initialFile: File;
  onClose: () => void;
}

type GridSize = 'sm' | 'md' | 'lg';

const GRID_CLASSES: Record<GridSize, string> = {
  sm: 'grid-cols-3 sm:grid-cols-4 md:grid-cols-5 lg:grid-cols-6',
  md: 'grid-cols-2 sm:grid-cols-3 md:grid-cols-4',
  lg: 'grid-cols-1 sm:grid-cols-2 lg:grid-cols-3',
};

function downloadBytes(bytes: Uint8Array, filename: string) {
  const copy = new Uint8Array(bytes.byteLength);
  copy.set(bytes);
  const blob = new Blob([copy], { type: 'application/pdf' });
  const url = URL.createObjectURL(blob);
  const a = document.createElement('a');
  a.href = url;
  a.download = filename;
  document.body.appendChild(a);
  a.click();
  a.remove();
  window.setTimeout(() => URL.revokeObjectURL(url), 1000);
}

export function PdfVisualEditor({ initialFile, onClose }: PdfVisualEditorProps) {
  const [sources, setSources] = useState<PdfSource[]>([]);
  const [pages, setPages] = useState<PageItem[]>([]);
  const [loading, setLoading] = useState(true);
  const [exporting, setExporting] = useState(false);
  const [draggedUid, setDraggedUid] = useState<string | null>(null);
  const [gridSize, setGridSize] = useState<GridSize>('md');
  const [previewIdx, setPreviewIdx] = useState<number | null>(null);
  const [zoom, setZoom] = useState(1.25);
  const [renderingPreview, setRenderingPreview] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [outName, setOutName] = useState(() =>
    initialFile.name.replace(/\.pdf$/i, '') + '_edited.pdf',
  );

  const nextSourceId = useRef(1);
  const addInputRef = useRef<HTMLInputElement>(null);
  const previewCanvasRef = useRef<HTMLCanvasElement>(null);

  async function loadPdfFile(file: File, replace: boolean) {
    setError(null);
    setLoading(true);
    setPreviewIdx(null);
    try {
      const arrayBuf = await file.arrayBuffer();
      const rawBytes = new Uint8Array(arrayBuf);
      const pdfDoc = await pdfjsLib.getDocument({ data: rawBytes.slice() }).promise;
      const sourceId = nextSourceId.current++;
      const newPages: PageItem[] = [];

      for (let i = 1; i <= pdfDoc.numPages; i++) {
        const page = await pdfDoc.getPage(i);
        const vp = page.getViewport({ scale: 0.75 });
        const canvas = document.createElement('canvas');
        canvas.width = Math.max(1, Math.floor(vp.width));
        canvas.height = Math.max(1, Math.floor(vp.height));
        const ctx = canvas.getContext('2d');
        if (ctx) {
          ctx.fillStyle = '#ffffff';
          ctx.fillRect(0, 0, canvas.width, canvas.height);
          await page.render({ canvas, canvasContext: ctx, viewport: vp }).promise;
        }
        newPages.push({
          uid: `${sourceId}-${i}-${Math.random().toString(36).slice(2, 7)}`,
          sourceId,
          sourcePageIndex: i - 1,
          rotation: 0,
          thumbUrl: canvas.toDataURL('image/jpeg', 0.86),
          label: `Page ${i}`,
        });
      }

      if (replace) {
        setSources([{ id: sourceId, name: file.name, bytes: rawBytes }]);
        setPages(newPages);
      } else {
        setSources((prev) => [...prev, { id: sourceId, name: file.name, bytes: rawBytes }]);
        setPages((prev) => [...prev, ...newPages]);
      }
    } catch {
      setError(`Could not open "${file.name}". Make sure it is a valid, unencrypted PDF.`);
    } finally {
      setLoading(false);
    }
  }

  useEffect(() => {
    void loadPdfFile(initialFile, true);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [initialFile]);

  // High-resolution single-page preview rendering
  useEffect(() => {
    if (previewIdx === null) return;
    const item = pages[previewIdx];
    if (!item) {
      setPreviewIdx(null);
      return;
    }
    const source = sources.find((s) => s.id === item.sourceId);
    if (!source) return;

    let cancelled = false;
    setRenderingPreview(true);
    void (async () => {
      try {
        const pdfDoc = await pdfjsLib.getDocument({ data: source.bytes.slice() }).promise;
        const page = await pdfDoc.getPage(item.sourcePageIndex + 1);
        if (cancelled) return;
        const baseRotation = (page.rotate + item.rotation) % 360;
        const vp = page.getViewport({ scale: zoom, rotation: baseRotation });
        const canvas = previewCanvasRef.current;
        if (!canvas) return;
        canvas.width = Math.max(1, Math.floor(vp.width));
        canvas.height = Math.max(1, Math.floor(vp.height));
        const ctx = canvas.getContext('2d');
        if (!ctx) return;
        ctx.fillStyle = '#ffffff';
        ctx.fillRect(0, 0, canvas.width, canvas.height);
        await page.render({ canvas, canvasContext: ctx, viewport: vp }).promise;
      } finally {
        if (!cancelled) setRenderingPreview(false);
      }
    })();

    return () => {
      cancelled = true;
    };
  }, [previewIdx, zoom, pages, sources]);

  // Keyboard shortcuts inside preview lightbox
  useEffect(() => {
    if (previewIdx === null) return;
    const onKey = (e: KeyboardEvent) => {
      if (e.key === 'Escape') setPreviewIdx(null);
      else if (e.key === 'ArrowLeft') setPreviewIdx((i) => (i !== null && i > 0 ? i - 1 : i));
      else if (e.key === 'ArrowRight')
        setPreviewIdx((i) => (i !== null && i < pages.length - 1 ? i + 1 : i));
      else if (e.key === '+' || e.key === '=') setZoom((z) => Math.min(2.75, +(z + 0.25).toFixed(2)));
      else if (e.key === '-') setZoom((z) => Math.max(0.75, +(z - 0.25).toFixed(2)));
    };
    window.addEventListener('keydown', onKey);
    return () => window.removeEventListener('keydown', onKey);
  }, [previewIdx, pages.length]);

  function movePage(fromUid: string, toUid: string) {
    if (fromUid === toUid) return;
    setPages((prev) => {
      const fromIdx = prev.findIndex((p) => p.uid === fromUid);
      const toIdx = prev.findIndex((p) => p.uid === toUid);
      if (fromIdx < 0 || toIdx < 0) return prev;
      const next = [...prev];
      const [item] = next.splice(fromIdx, 1);
      next.splice(toIdx, 0, item);
      return next;
    });
  }

  function nudge(idx: number, delta: number) {
    setPages((prev) => {
      const target = idx + delta;
      if (target < 0 || target >= prev.length) return prev;
      const next = [...prev];
      const [item] = next.splice(idx, 1);
      next.splice(target, 0, item);
      return next;
    });
  }

  function rotatePage(uid: string) {
    setPages((prev) =>
      prev.map((p) => (p.uid === uid ? { ...p, rotation: (p.rotation + 90) % 360 } : p)),
    );
  }

  function deletePage(uid: string) {
    setPages((prev) => {
      if (prev.length <= 1) return prev;
      const idx = prev.findIndex((p) => p.uid === uid);
      const next = prev.filter((p) => p.uid !== uid);
      if (previewIdx !== null && idx >= 0) {
        setPreviewIdx(Math.min(previewIdx, next.length - 1));
      }
      return next;
    });
  }

  async function handleExport() {
    if (pages.length === 0) return;
    setError(null);
    setExporting(true);
    try {
      const merged = await PDFDocument.create();
      const loadedMap = new Map<number, PDFDocument>();
      for (const s of sources) {
        loadedMap.set(s.id, await PDFDocument.load(s.bytes));
      }
      for (const item of pages) {
        const srcDoc = loadedMap.get(item.sourceId);
        if (!srcDoc) continue;
        const [copied] = await merged.copyPages(srcDoc, [item.sourcePageIndex]);
        if (item.rotation !== 0) {
          const current = copied.getRotation().angle;
          copied.setRotation(degrees((current + item.rotation) % 360));
        }
        merged.addPage(copied);
      }
      const bytes = await merged.save();
      const finalName = outName.trim().toLowerCase().endsWith('.pdf')
        ? outName.trim()
        : `${outName.trim() || 'edited'}.pdf`;
      downloadBytes(bytes, finalName);
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Failed to export PDF.');
    } finally {
      setExporting(false);
    }
  }

  const activePreview = previewIdx !== null ? pages[previewIdx] : null;

  return (
    <div className="space-y-5">
      {/* Toolbar */}
      <div className="flex flex-wrap items-center justify-between gap-3 border-b-2 border-[#171717] pb-4">
        <div className="min-w-0">
          <div className="flex flex-wrap items-center gap-2">
            <h2 className="truncate text-xl font-bold">{initialFile.name}</h2>
            <span className="font-mono-wp text-xs text-neutral-500">
              {pages.length} page{pages.length === 1 ? '' : 's'} · {formatBytes(initialFile.size)}
            </span>
          </div>
          <p className="mt-0.5 text-xs text-neutral-600">
            Click any page to view full-size &amp; zoom. Drag cards to reorder.
          </p>
        </div>

        <div className="flex flex-wrap items-center gap-2">
          <div className="inline-flex border-2 border-[#171717] bg-white" aria-label="Thumbnail size">
            {(['sm', 'md', 'lg'] as GridSize[]).map((s, idx) => (
              <button
                key={s}
                type="button"
                onClick={() => setGridSize(s)}
                className={`px-2.5 py-1 text-[11px] font-bold uppercase ${
                  idx > 0 ? 'border-l border-[#171717]' : ''
                } ${gridSize === s ? 'bg-[#ffdf38]' : 'hover:bg-neutral-100'}`}
              >
                {s}
              </button>
            ))}
          </div>

          <input
            ref={addInputRef}
            type="file"
            accept=".pdf,application/pdf"
            className="hidden"
            onChange={(e) => {
              const f = e.target.files?.[0];
              if (f) void loadPdfFile(f, false);
              e.target.value = '';
            }}
          />
          <button
            type="button"
            onClick={() => addInputRef.current?.click()}
            className="border-2 border-[#171717] bg-white px-3 py-1.5 text-xs font-bold hover:bg-neutral-100"
          >
            + Add PDF
          </button>
          <button
            type="button"
            onClick={() => void loadPdfFile(initialFile, true)}
            className="border-2 border-[#171717] bg-white px-3 py-1.5 text-xs font-bold hover:bg-neutral-100"
          >
            Reset
          </button>
          <button
            type="button"
            onClick={onClose}
            className="border-2 border-[#171717] bg-white px-3 py-1.5 text-xs font-bold hover:bg-neutral-100"
          >
            New File
          </button>
        </div>
      </div>

      {error && (
        <div role="alert" className="border-2 border-[#171717] bg-[#ff8d63] px-3 py-2 text-xs font-bold">
          {error}
        </div>
      )}

      {loading ? (
        <div className="grid grid-cols-2 gap-4 sm:grid-cols-3 md:grid-cols-4">
          <div className="wp-skeleton aspect-[3/4]" />
          <div className="wp-skeleton aspect-[3/4]" />
          <div className="wp-skeleton aspect-[3/4]" />
          <div className="wp-skeleton aspect-[3/4]" />
        </div>
      ) : (
        <div className={`grid gap-4 ${GRID_CLASSES[gridSize]}`}>
          {pages.map((page, idx) => (
            <div
              key={page.uid}
              draggable
              onDragStart={() => setDraggedUid(page.uid)}
              onDragOver={(e) => {
                if (draggedUid !== null) e.preventDefault();
              }}
              onDrop={(e) => {
                e.preventDefault();
                if (draggedUid) movePage(draggedUid, page.uid);
                setDraggedUid(null);
              }}
              onDragEnd={() => setDraggedUid(null)}
              className={`group flex cursor-grab flex-col border-2 border-[#171717] bg-white p-2 transition active:cursor-grabbing ${
                draggedUid === page.uid ? 'opacity-50 ring-2 ring-[#ffdf38]' : 'hover:shadow-[4px_4px_0_#171717]'
              }`}
            >
              <button
                type="button"
                onClick={() => setPreviewIdx(idx)}
                title="Click to inspect & zoom"
                className="relative flex aspect-[3/4] w-full cursor-zoom-in items-center justify-center overflow-hidden bg-neutral-50"
              >
                <img
                  src={page.thumbUrl}
                  alt={`Page ${idx + 1}`}
                  className="max-h-full max-w-full object-contain transition-transform duration-150"
                  style={{ transform: `rotate(${page.rotation}deg)` }}
                />
                <span className="font-mono-wp absolute top-1.5 left-1.5 border border-[#171717] bg-[#fffdf5] px-1.5 py-0.5 text-[10px] font-bold">
                  {idx + 1}
                </span>
                <span className="font-mono-wp absolute right-1.5 bottom-1.5 border border-[#171717] bg-[#ffdf38] px-1.5 py-0.5 text-[10px] font-bold opacity-0 transition group-hover:opacity-100">
                  Zoom
                </span>
              </button>

              <div className="mt-2 flex items-center justify-between gap-1">
                <div className="flex gap-1">
                  <button
                    type="button"
                    disabled={idx === 0}
                    onClick={() => nudge(idx, -1)}
                    title="Move left"
                    className="border border-[#171717] bg-white px-1.5 py-0.5 text-[11px] font-bold hover:bg-neutral-100 disabled:opacity-30"
                  >
                    ←
                  </button>
                  <button
                    type="button"
                    disabled={idx === pages.length - 1}
                    onClick={() => nudge(idx, 1)}
                    title="Move right"
                    className="border border-[#171717] bg-white px-1.5 py-0.5 text-[11px] font-bold hover:bg-neutral-100 disabled:opacity-30"
                  >
                    →
                  </button>
                </div>
                <div className="flex gap-1">
                  <button
                    type="button"
                    onClick={() => setPreviewIdx(idx)}
                    title="Zoom / inspect page"
                    className="border border-[#171717] bg-white px-1.5 py-0.5 text-[11px] font-bold hover:bg-[#ceff75]"
                  >
                    ⤢
                  </button>
                  <button
                    type="button"
                    onClick={() => rotatePage(page.uid)}
                    title="Rotate 90°"
                    className="border border-[#171717] bg-white px-1.5 py-0.5 text-[11px] font-bold hover:bg-[#ffdf38]"
                  >
                    ↻
                  </button>
                  <button
                    type="button"
                    disabled={pages.length <= 1}
                    onClick={() => deletePage(page.uid)}
                    title="Remove page"
                    className="border border-[#171717] bg-white px-1.5 py-0.5 text-[11px] font-bold hover:bg-[#ff8d63] disabled:opacity-30"
                  >
                    ×
                  </button>
                </div>
              </div>
            </div>
          ))}
        </div>
      )}

      {/* Export bar */}
      <div className="flex flex-col gap-3 border-t border-[var(--wp-border)] pt-4 sm:flex-row sm:items-center sm:justify-between">
        <div className="flex w-full min-w-0 items-center gap-2 sm:w-auto">
          <label htmlFor="pdf-out-name" className="font-mono-wp shrink-0 text-xs font-medium uppercase text-[var(--wp-text-muted)]">
            Save as
          </label>
          <input
            id="pdf-out-name"
            type="text"
            value={outName}
            onChange={(e) => setOutName(e.target.value)}
            className="wp-input min-w-0 flex-1 py-1.5 text-sm sm:w-56 sm:flex-none"
          />
        </div>
        <button
          type="button"
          disabled={loading || exporting || pages.length === 0}
          onClick={() => void handleExport()}
          className="wp-btn wp-btn-lime w-full sm:w-auto"
        >
          {exporting ? 'Building PDF…' : 'Download PDF'}
        </button>
      </div>

      {/* Full-size zoomable page preview modal with Apple-style floating glass toolbar */}
      {activePreview && previewIdx !== null && (
        <div
          role="dialog"
          aria-modal="true"
          aria-label={`Preview page ${previewIdx + 1}`}
          onClick={() => setPreviewIdx(null)}
          className="wp-sheet-backdrop fixed inset-0 z-50 flex flex-col p-3 sm:p-5"
        >
          <div
            onClick={(e) => e.stopPropagation()}
            className="mx-auto flex w-full max-w-5xl flex-1 items-start justify-center overflow-auto rounded-2xl border border-[var(--wp-border)] bg-[var(--wp-surface-sunken)] p-4 pb-24 sm:p-6"
          >
            {renderingPreview && (
              <span className="wp-glass-toolbar font-mono-wp fixed top-6 z-10 rounded-full px-3 py-1 text-[11px] font-medium text-[var(--wp-text)]">
                Rendering crisp view…
              </span>
            )}
            <canvas
              ref={previewCanvasRef}
              className="rounded-md bg-white shadow-xl"
            />
          </div>

          {/* Floating glass action pill (thumb-zone friendly on mobile) */}
          <div
            onClick={(e) => e.stopPropagation()}
            className="wp-glass-toolbar safe-bottom fixed inset-x-3 bottom-3 mx-auto flex max-w-3xl flex-wrap items-center justify-between gap-2 rounded-2xl px-3 py-2 sm:inset-x-auto sm:bottom-6 sm:rounded-full sm:px-4"
          >
            <div className="flex items-center gap-1.5">
              <button
                type="button"
                disabled={previewIdx === 0}
                onClick={() => setPreviewIdx((i) => (i !== null && i > 0 ? i - 1 : i))}
                className="min-h-[38px] rounded-full border border-[var(--wp-border)] bg-[var(--wp-surface)] px-3 text-xs font-medium transition active:scale-[0.96] disabled:opacity-35"
              >
                ← Prev
              </button>
              <span className="font-mono-wp px-1.5 text-xs font-medium text-[var(--wp-text)]">
                {previewIdx + 1} / {pages.length}
              </span>
              <button
                type="button"
                disabled={previewIdx === pages.length - 1}
                onClick={() => setPreviewIdx((i) => (i !== null && i < pages.length - 1 ? i + 1 : i))}
                className="min-h-[38px] rounded-full border border-[var(--wp-border)] bg-[var(--wp-surface)] px-3 text-xs font-medium transition active:scale-[0.96] disabled:opacity-35"
              >
                Next →
              </button>
            </div>

            <div className="flex flex-wrap items-center gap-1.5">
              <button
                type="button"
                onClick={() => setZoom((z) => Math.max(0.75, +(z - 0.25).toFixed(2)))}
                className="min-h-[38px] min-w-[38px] rounded-full border border-[var(--wp-border)] bg-[var(--wp-surface)] text-sm font-medium transition active:scale-[0.96]"
                aria-label="Zoom out"
              >
                −
              </button>
              <button
                type="button"
                onClick={() => setZoom(1.25)}
                className="font-mono-wp min-h-[38px] rounded-full border border-[var(--wp-border)] bg-[var(--wp-surface)] px-2.5 text-[11px] font-medium"
              >
                {Math.round(zoom * 100)}%
              </button>
              <button
                type="button"
                onClick={() => setZoom((z) => Math.min(2.75, +(z + 0.25).toFixed(2)))}
                className="min-h-[38px] min-w-[38px] rounded-full border border-[var(--wp-border)] bg-[var(--wp-surface)] text-sm font-medium transition active:scale-[0.96]"
                aria-label="Zoom in"
              >
                +
              </button>
              <button
                type="button"
                onClick={() => rotatePage(activePreview.uid)}
                className="min-h-[38px] rounded-full border border-[var(--wp-border)] bg-[var(--wp-surface)] px-3 text-xs font-medium transition active:scale-[0.96]"
              >
                ↻ Rotate
              </button>
              <button
                type="button"
                disabled={pages.length <= 1}
                onClick={() => deletePage(activePreview.uid)}
                className="min-h-[38px] rounded-full border border-[var(--wp-rose-border)] bg-[var(--wp-rose-soft)] px-3 text-xs font-medium text-[var(--wp-rose-text)] transition active:scale-[0.96] disabled:opacity-35"
              >
                Delete
              </button>
              <button
                type="button"
                onClick={() => setPreviewIdx(null)}
                className="min-h-[38px] rounded-full bg-[var(--wp-accent)] px-3.5 text-xs font-medium text-[var(--wp-accent-fg)] transition active:scale-[0.96] hover:bg-[var(--wp-accent-hover)]"
              >
                Done
              </button>
            </div>
          </div>
        </div>
      )}
    </div>
  );
}
