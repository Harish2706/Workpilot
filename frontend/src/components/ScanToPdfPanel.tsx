import { useCallback, useEffect, useRef, useState } from 'react';
import { formatBytes } from '../api/client';
import { createFileDrop } from '../api/drops';
import type { CreateDropResponse } from '../types';
import { canvasesToCleanPdf } from '../utils/pdfPrintPreflight';

type ScanFilter = 'bw' | 'gray' | 'original';

interface ScanPage {
  id: string;
  name: string;
  rawUrl: string;
  rotation: number;
  filter: ScanFilter;
  autoTrim: boolean;
  contrast: number;
  brightness: number;
  previewUrl: string;
}

interface ScanToPdfPanelProps {
  initialImageFile?: File | null;
  onInitialConsumed?: () => void;
  onDropCreated?: (drop: CreateDropResponse) => void;
}

function loadImage(src: string): Promise<HTMLImageElement> {
  return new Promise((resolve, reject) => {
    const img = new Image();
    img.onload = () => resolve(img);
    img.onerror = () => reject(new Error('Could not decode image.'));
    img.src = src;
  });
}

function autoDetectTrimBounds(
  ctx: CanvasRenderingContext2D,
  w: number,
  h: number,
): { sx: number; sy: number; sw: number; sh: number } {
  const step = Math.max(2, Math.floor(Math.min(w, h) / 220));
  const data = ctx.getImageData(0, 0, w, h).data;

  const isBg = (x: number, y: number): boolean => {
    const idx = (y * w + x) * 4;
    const r = data[idx];
    const g = data[idx + 1];
    const b = data[idx + 2];
    const max = Math.max(r, g, b);
    const min = Math.min(r, g, b);
    const lum = 0.299 * r + 0.587 * g + 0.114 * b;
    // Detect dark table edges or very flat off-white scanner borders.
    return lum < 55 || (lum > 238 && max - min < 16);
  };

  const borderFraction = (coords: [number, number][]): number => {
    let bgCount = 0;
    for (const [x, y] of coords) {
      if (isBg(x, y)) bgCount++;
    }
    return coords.length === 0 ? 0 : bgCount / coords.length;
  };

  const maxTrimX = Math.floor(w * 0.22);
  const maxTrimY = Math.floor(h * 0.22);

  let top = 0;
  while (top < maxTrimY) {
    const row: [number, number][] = [];
    for (let x = 0; x < w; x += step) row.push([x, top]);
    if (borderFraction(row) < 0.88) break;
    top += step;
  }

  let bottom = h - 1;
  while (h - 1 - bottom < maxTrimY) {
    const row: [number, number][] = [];
    for (let x = 0; x < w; x += step) row.push([x, bottom]);
    if (borderFraction(row) < 0.88) break;
    bottom -= step;
  }

  let left = 0;
  while (left < maxTrimX) {
    const col: [number, number][] = [];
    for (let y = top; y <= bottom; y += step) col.push([left, y]);
    if (borderFraction(col) < 0.88) break;
    left += step;
  }

  let right = w - 1;
  while (w - 1 - right < maxTrimX) {
    const col: [number, number][] = [];
    for (let y = top; y <= bottom; y += step) col.push([right, y]);
    if (borderFraction(col) < 0.88) break;
    right -= step;
  }

  const sw = Math.max(Math.floor(w * 0.4), right - left + 1);
  const sh = Math.max(Math.floor(h * 0.4), bottom - top + 1);
  return { sx: left, sy: top, sw, sh };
}

async function renderProcessedCanvas(page: ScanPage, maxEdge = 1800): Promise<HTMLCanvasElement> {
  const img = await loadImage(page.rawUrl);
  const rotated = page.rotation % 180 !== 0;
  const baseW = rotated ? img.naturalHeight : img.naturalWidth;
  const baseH = rotated ? img.naturalWidth : img.naturalHeight;
  const scale = Math.min(1, maxEdge / Math.max(baseW, baseH));
  const dw = Math.max(1, Math.round(baseW * scale));
  const dh = Math.max(1, Math.round(baseH * scale));

  const stage = document.createElement('canvas');
  stage.width = dw;
  stage.height = dh;
  const sCtx = stage.getContext('2d', { willReadFrequently: true });
  if (!sCtx) return stage;

  sCtx.fillStyle = '#ffffff';
  sCtx.fillRect(0, 0, dw, dh);
  sCtx.save();
  sCtx.translate(dw / 2, dh / 2);
  sCtx.rotate((page.rotation * Math.PI) / 180);
  const drawW = rotated ? dh : dw;
  const drawH = rotated ? dw : dh;
  sCtx.drawImage(img, -drawW / 2, -drawH / 2, drawW, drawH);
  sCtx.restore();

  const bounds = page.autoTrim ? autoDetectTrimBounds(sCtx, dw, dh) : { sx: 0, sy: 0, sw: dw, sh: dh };
  const out = document.createElement('canvas');
  out.width = bounds.sw;
  out.height = bounds.sh;
  const ctx = out.getContext('2d', { willReadFrequently: true });
  if (!ctx) return stage;
  ctx.drawImage(stage, bounds.sx, bounds.sy, bounds.sw, bounds.sh, 0, 0, bounds.sw, bounds.sh);

  if (page.filter !== 'original' || page.contrast !== 100 || page.brightness !== 100) {
    const imgData = ctx.getImageData(0, 0, out.width, out.height);
    const data = imgData.data;
    const contrastFactor = Math.max(0.2, page.contrast / 100);
    const brightnessShift = (page.brightness - 100) * 2.1;

    for (let i = 0; i < data.length; i += 4) {
      let r = data[i];
      let g = data[i + 1];
      let b = data[i + 2];

      if (page.filter === 'gray' || page.filter === 'bw') {
        const lum = 0.299 * r + 0.587 * g + 0.114 * b;
        let val = (lum - 128) * contrastFactor + 128 + brightnessShift;
        if (page.filter === 'bw') {
          // Adaptive-style high-contrast document curve: pure white paper, crisp dark ink.
          if (val > 176) val = 255;
          else if (val < 118) val = 15;
          else val = ((val - 118) / (176 - 118)) * 240 + 15;
        }
        val = Math.max(0, Math.min(255, Math.round(val)));
        r = val;
        g = val;
        b = val;
      } else {
        r = Math.max(0, Math.min(255, Math.round((r - 128) * contrastFactor + 128 + brightnessShift)));
        g = Math.max(0, Math.min(255, Math.round((g - 128) * contrastFactor + 128 + brightnessShift)));
        b = Math.max(0, Math.min(255, Math.round((b - 128) * contrastFactor + 128 + brightnessShift)));
      }

      data[i] = r;
      data[i + 1] = g;
      data[i + 2] = b;
    }
    ctx.putImageData(imgData, 0, 0);
  }

  return out;
}

export function ScanToPdfPanel({
  initialImageFile,
  onInitialConsumed,
  onDropCreated,
}: ScanToPdfPanelProps) {
  const [pages, setPages] = useState<ScanPage[]>([]);
  const [activeId, setActiveId] = useState<string | null>(null);
  const [docTitle, setDocTitle] = useState('scanned-notes');
  const [cameraOpen, setCameraOpen] = useState(false);
  const [busy, setBusy] = useState<'pdf' | 'drop' | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [notice, setNotice] = useState<string | null>(null);
  const [lastSize, setLastSize] = useState<number | null>(null);

  const fileInputRef = useRef<HTMLInputElement>(null);
  const mobileCamInputRef = useRef<HTMLInputElement>(null);
  const videoRef = useRef<HTMLVideoElement>(null);
  const streamRef = useRef<MediaStream | null>(null);

  const activePage = pages.find((p) => p.id === activeId) ?? pages[0] ?? null;

  const stopCamera = useCallback(() => {
    if (streamRef.current) {
      streamRef.current.getTracks().forEach((t) => t.stop());
      streamRef.current = null;
    }
    setCameraOpen(false);
  }, []);

  useEffect(() => () => stopCamera(), [stopCamera]);

  const regeneratePreview = useCallback(async (page: ScanPage) => {
    try {
      const canvas = await renderProcessedCanvas(page, 900);
      const url = canvas.toDataURL('image/jpeg', 0.82);
      setPages((prev) =>
        prev.map((p) => (p.id === page.id ? { ...p, previewUrl: url } : p)),
      );
    } catch {
      // keep existing preview
    }
  }, []);

  const addFiles = useCallback(
    async (incoming: File[]) => {
      setError(null);
      setNotice(null);
      const valid = incoming.filter((f) => f.type.startsWith('image/') || /\.(png|jpe?g|webp)$/i.test(f.name));
      if (valid.length === 0) {
        setError('Please choose image files (JPG, PNG, or WebP).');
        return;
      }

      const created: ScanPage[] = valid.map((f, idx) => {
        const rawUrl = URL.createObjectURL(f);
        return {
          id: `${Date.now()}-${idx}-${Math.random().toString(36).slice(2, 7)}`,
          name: f.name,
          rawUrl,
          rotation: 0,
          filter: 'bw',
          autoTrim: true,
          contrast: 128,
          brightness: 108,
          previewUrl: rawUrl,
        };
      });

      setPages((prev) => [...prev, ...created]);
      setActiveId((prev) => prev ?? created[0].id);

      for (const page of created) {
        void regeneratePreview(page);
      }
    },
    [regeneratePreview],
  );

  useEffect(() => {
    if (initialImageFile) {
      void addFiles([initialImageFile]);
      onInitialConsumed?.();
    }
  }, [initialImageFile, addFiles, onInitialConsumed]);

  function updateActivePage(patch: Partial<ScanPage>) {
    if (!activePage) return;
    const next: ScanPage = { ...activePage, ...patch };
    setPages((prev) => prev.map((p) => (p.id === activePage.id ? next : p)));
    void regeneratePreview(next);
  }

  function removePage(id: string) {
    setPages((prev) => {
      const target = prev.find((p) => p.id === id);
      if (target) URL.revokeObjectURL(target.rawUrl);
      const rest = prev.filter((p) => p.id !== id);
      if (activeId === id) setActiveId(rest[0]?.id ?? null);
      return rest;
    });
  }

  function movePage(id: string, dir: -1 | 1) {
    setPages((prev) => {
      const idx = prev.findIndex((p) => p.id === id);
      const nextIdx = idx + dir;
      if (idx < 0 || nextIdx < 0 || nextIdx >= prev.length) return prev;
      const copy = [...prev];
      const [item] = copy.splice(idx, 1);
      copy.splice(nextIdx, 0, item);
      return copy;
    });
  }

  async function openCamera() {
    setError(null);
    if (!navigator.mediaDevices?.getUserMedia) {
      mobileCamInputRef.current?.click();
      return;
    }
    try {
      const stream = await navigator.mediaDevices.getUserMedia({
        video: { facingMode: { ideal: 'environment' }, width: { ideal: 1920 }, height: { ideal: 1080 } },
        audio: false,
      });
      streamRef.current = stream;
      setCameraOpen(true);
      window.setTimeout(() => {
        if (videoRef.current) {
          videoRef.current.srcObject = stream;
          void videoRef.current.play().catch(() => {});
        }
      }, 30);
    } catch {
      // Fallback cleanly to native mobile camera file picker
      mobileCamInputRef.current?.click();
    }
  }

  function captureFrame() {
    const video = videoRef.current;
    if (!video || !video.videoWidth) return;
    const canvas = document.createElement('canvas');
    canvas.width = video.videoWidth;
    canvas.height = video.videoHeight;
    const ctx = canvas.getContext('2d');
    if (!ctx) return;
    ctx.drawImage(video, 0, 0);
    canvas.toBlob(
      (blob) => {
        if (!blob) return;
        const captured = new File([blob], `scan-page-${pages.length + 1}.jpg`, { type: 'image/jpeg' });
        void addFiles([captured]);
        setNotice(`Captured page ${pages.length + 1}. Snap another or export PDF.`);
      },
      'image/jpeg',
      0.92,
    );
  }

  async function buildPdfFile(): Promise<File> {
    const canvases: HTMLCanvasElement[] = [];
    for (const page of pages) {
      canvases.push(await renderProcessedCanvas(page, 1800));
    }
    const cleanName = (docTitle.trim() || 'workpilot-scan').replace(/[^\w.-]+/g, '-');
    return canvasesToCleanPdf(canvases, cleanName, 0.85);
  }

  async function handleDownloadPdf() {
    if (pages.length === 0) return;
    setBusy('pdf');
    setError(null);
    setNotice(null);
    try {
      const pdfFile = await buildPdfFile();
      setLastSize(pdfFile.size);
      const url = URL.createObjectURL(pdfFile);
      const a = document.createElement('a');
      a.href = url;
      a.download = pdfFile.name;
      document.body.appendChild(a);
      a.click();
      a.remove();
      window.setTimeout(() => URL.revokeObjectURL(url), 1000);
      setNotice(`Saved ${pdfFile.name} (${formatBytes(pdfFile.size)}) locally in your browser.`);
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Failed to build PDF.');
    } finally {
      setBusy(null);
    }
  }

  async function handleSendToQuickDrop() {
    if (pages.length === 0) return;
    setBusy('drop');
    setError(null);
    setNotice(null);
    try {
      const pdfFile = await buildPdfFile();
      setLastSize(pdfFile.size);
      if (pdfFile.size > 5 * 1024 * 1024) {
        setError(`Scanned PDF is ${formatBytes(pdfFile.size)}, over Quick Drop's 5 MB cap. Remove a page or lower quality.`);
        return;
      }
      const drop = await createFileDrop(pdfFile, {
        title: docTitle.trim() || pdfFile.name,
        ttl: '15m-burn',
      });
      if (onDropCreated) {
        onDropCreated(drop);
      } else {
        setNotice(`Ready! 6-digit Quick Drop code: ${drop.code}`);
      }
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Could not send scanned PDF to Quick Drop.');
    } finally {
      setBusy(null);
    }
  }

  return (
    <div className="space-y-5">
      <div className="flex flex-wrap items-start justify-between gap-3 border-b-2 border-[#171717] pb-3">
        <div>
          <h2 className="text-xl font-bold tracking-tight">Scan to Clean PDF</h2>
          <p className="mt-1 text-xs text-neutral-600">
            Snap notes or upload photos, auto-trim borders, apply crisp B&amp;W cleanup, and hand off via Quick Drop. Runs inside your browser.
          </p>
        </div>
        <span className="font-mono-wp border-2 border-[#171717] bg-[#ceff75] px-2.5 py-1 text-[10px] font-bold uppercase">
          Local only · Client-side
        </span>
      </div>

      {/* Capture / Upload controls */}
      <div className="flex flex-wrap gap-2.5">
        <button type="button" onClick={() => void openCamera()} className="wp-btn wp-btn-primary">
          📷 {cameraOpen ? 'Camera Active' : 'Scan with Camera'}
        </button>
        <button type="button" onClick={() => fileInputRef.current?.click()} className="wp-btn wp-btn-secondary">
          + Add Photos
        </button>
        <input
          ref={fileInputRef}
          type="file"
          accept="image/*,.png,.jpg,.jpeg,.webp"
          multiple
          className="hidden"
          onChange={(e) => {
            if (e.target.files?.length) void addFiles(Array.from(e.target.files));
            e.target.value = '';
          }}
        />
        <input
          ref={mobileCamInputRef}
          type="file"
          accept="image/*"
          capture="environment"
          className="hidden"
          onChange={(e) => {
            if (e.target.files?.length) void addFiles(Array.from(e.target.files));
            e.target.value = '';
          }}
        />
      </div>

      {/* Live camera viewfinder */}
      {cameraOpen && (
        <div className="space-y-3 border-[3px] border-[#171717] bg-[#171717] p-3">
          <video ref={videoRef} playsInline muted className="max-h-[380px] w-full bg-black object-contain" />
          <div className="flex flex-wrap justify-between gap-2">
            <button type="button" onClick={stopCamera} className="wp-btn wp-btn-secondary py-2 text-xs">
              Close Camera
            </button>
            <button type="button" onClick={captureFrame} className="wp-btn wp-btn-lime py-2 text-xs">
              Capture Page ({pages.length + 1})
            </button>
          </div>
        </div>
      )}

      {error && (
        <div role="alert" className="border-2 border-[#171717] bg-[#ff8d63] px-3 py-2 text-xs font-bold">
          {error}
        </div>
      )}
      {notice && (
        <div className="font-mono-wp border-2 border-[#171717] bg-[#ceff75] px-3 py-2 text-xs font-bold">
          {notice}
        </div>
      )}

      {!activePage ? (
        <div
          role="button"
          tabIndex={0}
          onClick={() => fileInputRef.current?.click()}
          onKeyDown={(e) => {
            if (e.key === 'Enter' || e.key === ' ') {
              e.preventDefault();
              fileInputRef.current?.click();
            }
          }}
          className="wp-drop-hero flex w-full cursor-pointer flex-col items-center px-5 py-9 text-center sm:px-8 sm:py-12"
        >
          <div aria-hidden="true" className="wp-drop-icon mb-4 grid h-14 w-14 place-items-center rounded-2xl text-xl">
            ▤
          </div>
          <p className="text-xl font-bold tracking-tight">Snap a page or drop photos here</p>
          <p className="mt-1.5 max-w-sm text-xs text-[var(--wp-text-muted)]">
            Multi-page notes, receipts, whiteboards, and ID copies — auto-trimmed &amp; B&amp;W cleaned.
          </p>
          <span className="wp-btn wp-btn-primary mt-5 inline-flex">Choose Photos</span>
          <p className="mt-4 inline-flex items-center gap-1.5 text-[11px] text-[var(--wp-text-muted)]">
            <span aria-hidden="true" className="h-1.5 w-1.5 rounded-full bg-[#10B981]" />
            <span>Processed privately on your device</span>
          </p>
        </div>
      ) : (
        <div className="grid gap-5 xl:grid-cols-[1.2fr_0.8fr]">
          {/* Preview */}
          <div className="min-w-0 space-y-3">
            <div className="grid min-h-[300px] place-items-center border-[3px] border-[#171717] bg-neutral-100 p-3">
              <img
                src={activePage.previewUrl}
                alt={activePage.name}
                className="max-h-[420px] w-auto border border-neutral-300 bg-white shadow-sm"
              />
            </div>

            {/* Thumbnail strip */}
            <div className="flex gap-2.5 overflow-x-auto pb-1">
              {pages.map((p, idx) => (
                <div
                  key={p.id}
                  onClick={() => setActiveId(p.id)}
                  className={`relative w-20 shrink-0 cursor-pointer border-2 p-1 transition ${
                    p.id === activePage.id
                      ? 'border-[#171717] bg-[#ffdf38]'
                      : 'border-neutral-300 bg-white hover:border-[#171717]'
                  }`}
                >
                  <img src={p.previewUrl} alt={`Page ${idx + 1}`} className="h-20 w-full bg-white object-contain" />
                  <div className="font-mono-wp mt-1 flex items-center justify-between text-[10px] font-bold">
                    <span>P{idx + 1}</span>
                    <button
                      type="button"
                      onClick={(e) => {
                        e.stopPropagation();
                        removePage(p.id);
                      }}
                      className="text-red-700 hover:underline"
                      aria-label={`Remove page ${idx + 1}`}
                    >
                      ×
                    </button>
                  </div>
                  <div className="mt-1 flex justify-between text-[10px]">
                    <button
                      type="button"
                      disabled={idx === 0}
                      onClick={(e) => {
                        e.stopPropagation();
                        movePage(p.id, -1);
                      }}
                      className="disabled:opacity-30"
                      aria-label="Move page left"
                    >
                      ←
                    </button>
                    <button
                      type="button"
                      disabled={idx === pages.length - 1}
                      onClick={(e) => {
                        e.stopPropagation();
                        movePage(p.id, 1);
                      }}
                      className="disabled:opacity-30"
                      aria-label="Move page right"
                    >
                      →
                    </button>
                  </div>
                </div>
              ))}
            </div>
          </div>

          {/* Cleanup controls & export */}
          <div className="space-y-4 border-2 border-[#171717] bg-[#fffdf5] p-4">
            <div>
              <span className="font-mono-wp block text-[11px] font-bold uppercase">Document Filter</span>
              <div className="mt-1.5 grid grid-cols-3 border-2 border-[#171717] bg-white">
                {(
                  [
                    ['bw', 'Magic B&W'],
                    ['gray', 'Grayscale'],
                    ['original', 'Original'],
                  ] as [ScanFilter, string][]
                ).map(([id, label], idx) => (
                  <button
                    key={id}
                    type="button"
                    onClick={() => updateActivePage({ filter: id })}
                    className={`font-mono-wp py-2 text-[11px] font-bold ${
                      idx > 0 ? 'border-l-2 border-[#171717]' : ''
                    } ${activePage.filter === id ? 'bg-[#171717] text-[#ffdf38]' : 'hover:bg-neutral-100'}`}
                  >
                    {label}
                  </button>
                ))}
              </div>
            </div>

            <div className="flex flex-wrap items-center justify-between gap-2">
              <label className="inline-flex cursor-pointer items-center gap-2 text-xs font-bold">
                <input
                  type="checkbox"
                  checked={activePage.autoTrim}
                  onChange={(e) => updateActivePage({ autoTrim: e.target.checked })}
                  className="h-4 w-4 accent-[#171717]"
                />
                Auto-trim dark/white borders
              </label>
              <button
                type="button"
                onClick={() => updateActivePage({ rotation: (activePage.rotation + 90) % 360 })}
                className="font-mono-wp border-2 border-[#171717] bg-white px-2.5 py-1 text-[11px] font-bold hover:bg-[#ffdf38]"
              >
                ↻ Rotate 90°
              </button>
            </div>

            <div className="space-y-2.5">
              <label className="block">
                <span className="font-mono-wp flex justify-between text-[11px] font-bold uppercase">
                  <span>Contrast</span>
                  <span>{activePage.contrast}%</span>
                </span>
                <input
                  type="range"
                  min={70}
                  max={190}
                  value={activePage.contrast}
                  onChange={(e) => updateActivePage({ contrast: Number(e.target.value) })}
                  className="mt-1 w-full accent-[#171717]"
                />
              </label>
              <label className="block">
                <span className="font-mono-wp flex justify-between text-[11px] font-bold uppercase">
                  <span>Brightness</span>
                  <span>{activePage.brightness}%</span>
                </span>
                <input
                  type="range"
                  min={70}
                  max={150}
                  value={activePage.brightness}
                  onChange={(e) => updateActivePage({ brightness: Number(e.target.value) })}
                  className="mt-1 w-full accent-[#171717]"
                />
              </label>
            </div>

            <div>
              <label htmlFor="scan-doc-name" className="font-mono-wp block text-[11px] font-bold uppercase">
                PDF filename
              </label>
              <input
                id="scan-doc-name"
                type="text"
                value={docTitle}
                onChange={(e) => setDocTitle(e.target.value)}
                placeholder="scanned-notes"
                className="wp-input mt-1 text-sm"
              />
            </div>

            <div className="space-y-2 pt-1">
              <button
                type="button"
                disabled={busy !== null}
                onClick={() => void handleDownloadPdf()}
                className="wp-btn wp-btn-primary w-full"
              >
                {busy === 'pdf'
                  ? 'Building Clean PDF…'
                  : `Export Clean PDF (${pages.length} page${pages.length === 1 ? '' : 's'})`}
              </button>
              <button
                type="button"
                disabled={busy !== null}
                onClick={() => void handleSendToQuickDrop()}
                className="wp-btn wp-btn-lime w-full"
              >
                {busy === 'drop' ? 'Generating 6-digit code…' : 'Send via Quick Drop (15-min burn) →'}
              </button>
            </div>

            {lastSize !== null && (
              <p className="font-mono-wp text-center text-[11px] text-neutral-600">
                Last generated PDF: {formatBytes(lastSize)}
              </p>
            )}
          </div>
        </div>
      )}
    </div>
  );
}
