import { useCallback, useEffect, useRef, useState } from 'react';
import { formatBytes } from '../api/client';
import { createFileDrop } from '../api/drops';
import type { CreateDropResponse } from '../types';

interface PortalPreset {
  id: string;
  label: string;
  hint: string;
  width: number;
  height: number;
  maxKb: number;
  format: 'jpeg' | 'png';
  cleanWhiteBg: boolean;
  fitMode: 'cover' | 'contain';
}

const PRESETS: PortalPreset[] = [
  {
    id: 'passport',
    label: 'Passport Photo',
    hint: '200×230 · ≤50 KB',
    width: 200,
    height: 230,
    maxKb: 50,
    format: 'jpeg',
    cleanWhiteBg: false,
    fitMode: 'cover',
  },
  {
    id: 'exam',
    label: 'Exam / PAN Photo',
    hint: '213×213 · ≤50 KB',
    width: 213,
    height: 213,
    maxKb: 50,
    format: 'jpeg',
    cleanWhiteBg: false,
    fitMode: 'cover',
  },
  {
    id: 'square-hd',
    label: 'Square HD Photo',
    hint: '350×350 · ≤100 KB',
    width: 350,
    height: 350,
    maxKb: 100,
    format: 'jpeg',
    cleanWhiteBg: false,
    fitMode: 'cover',
  },
  {
    id: 'signature',
    label: 'Signature',
    hint: '140×60 · ≤20 KB',
    width: 140,
    height: 60,
    maxKb: 20,
    format: 'jpeg',
    cleanWhiteBg: true,
    fitMode: 'contain',
  },
  {
    id: 'signature-wide',
    label: 'Wide Signature',
    hint: '300×100 · ≤30 KB',
    width: 300,
    height: 100,
    maxKb: 30,
    format: 'jpeg',
    cleanWhiteBg: true,
    fitMode: 'contain',
  },
  {
    id: 'custom',
    label: 'Custom',
    hint: 'Any px & KB',
    width: 300,
    height: 300,
    maxKb: 50,
    format: 'jpeg',
    cleanWhiteBg: false,
    fitMode: 'cover',
  },
];

interface PortalResizerPanelProps {
  initialImageFile?: File | null;
  initialPreset?: string;
  onInitialConsumed?: () => void;
  onDropCreated?: (drop: CreateDropResponse) => void;
}

function loadImg(url: string): Promise<HTMLImageElement> {
  return new Promise((resolve, reject) => {
    const img = new Image();
    img.onload = () => resolve(img);
    img.onerror = () => reject(new Error('Could not load image.'));
    img.src = url;
  });
}

function canvasToBlob(canvas: HTMLCanvasElement, mime: string, quality: number): Promise<Blob> {
  return new Promise((resolve, reject) => {
    canvas.toBlob(
      (blob) => {
        if (!blob) reject(new Error('Failed to compress image.'));
        else resolve(blob);
      },
      mime,
      quality,
    );
  });
}

export function PortalResizerPanel({
  initialImageFile,
  initialPreset,
  onInitialConsumed,
  onDropCreated,
}: PortalResizerPanelProps) {
  const startPreset = PRESETS.find((p) => p.id === initialPreset) ?? PRESETS[0];
  const [sourceFile, setSourceFile] = useState<File | null>(null);
  const [sourceUrl, setSourceUrl] = useState<string | null>(null);
  const [origDims, setOrigDims] = useState<{ w: number; h: number } | null>(null);

  const [presetId, setPresetId] = useState<string>(startPreset.id);
  const [targetW, setTargetW] = useState(startPreset.width);
  const [targetH, setTargetH] = useState(startPreset.height);
  const [maxKb, setMaxKb] = useState(startPreset.maxKb);
  const [format, setFormat] = useState<'jpeg' | 'png'>(startPreset.format);
  const [fitMode, setFitMode] = useState<'cover' | 'contain'>(startPreset.fitMode);
  const [zoom, setZoom] = useState(1);
  const [panX, setPanX] = useState(50);
  const [panY, setPanY] = useState(50);
  const [cleanWhiteBg, setCleanWhiteBg] = useState(startPreset.cleanWhiteBg);
  const [whiteThreshold, setWhiteThreshold] = useState(205);

  const [outputBlob, setOutputBlob] = useState<Blob | null>(null);
  const [outputUrl, setOutputUrl] = useState<string | null>(null);
  const [usedQuality, setUsedQuality] = useState<number | null>(null);
  const [busyDrop, setBusyDrop] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const fileInputRef = useRef<HTMLInputElement>(null);

  const selectFile = useCallback(async (file: File | null) => {
    setError(null);
    if (!file) return;
    if (!file.type.startsWith('image/') && !/\.(png|jpe?g|webp)$/i.test(file.name)) {
      setError('Please choose an image file (JPG, PNG, or WebP).');
      return;
    }
    if (sourceUrl) URL.revokeObjectURL(sourceUrl);
    const url = URL.createObjectURL(file);
    setSourceFile(file);
    setSourceUrl(url);
    try {
      const img = await loadImg(url);
      setOrigDims({ w: img.naturalWidth, h: img.naturalHeight });
    } catch {
      setError('Unable to decode that image.');
    }
  }, [sourceUrl]);

  useEffect(() => {
    if (initialImageFile) {
      void selectFile(initialImageFile);
      onInitialConsumed?.();
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [initialImageFile]);

  function applyPreset(preset: PortalPreset) {
    setPresetId(preset.id);
    if (preset.id !== 'custom') {
      setTargetW(preset.width);
      setTargetH(preset.height);
      setMaxKb(preset.maxKb);
      setFormat(preset.format);
      setCleanWhiteBg(preset.cleanWhiteBg);
      setFitMode(preset.fitMode);
    }
    setZoom(1);
    setPanX(50);
    setPanY(50);
  }

  // Live aspect-ratio-safe render + iterative binary-search compression to exact KB target
  useEffect(() => {
    if (!sourceUrl) return;
    let cancelled = false;

    const timer = window.setTimeout(async () => {
      try {
        const img = await loadImg(sourceUrl);
        if (cancelled) return;
        const w = Math.max(20, Math.min(2400, Math.round(targetW)));
        const h = Math.max(20, Math.min(2400, Math.round(targetH)));
        const canvas = document.createElement('canvas');
        canvas.width = w;
        canvas.height = h;
        const ctx = canvas.getContext('2d', { willReadFrequently: true });
        if (!ctx) return;

        ctx.fillStyle = '#ffffff';
        ctx.fillRect(0, 0, w, h);

        // Preserve aspect ratio strictly (never stretch!).
        const imgRatio = img.naturalWidth / img.naturalHeight;
        const boxRatio = w / h;
        let baseW: number;
        let baseH: number;
        if (fitMode === 'cover') {
          if (imgRatio > boxRatio) {
            baseH = h;
            baseW = h * imgRatio;
          } else {
            baseW = w;
            baseH = w / imgRatio;
          }
        } else {
          if (imgRatio > boxRatio) {
            baseW = w;
            baseH = w / imgRatio;
          } else {
            baseH = h;
            baseW = h * imgRatio;
          }
        }

        const drawW = baseW * zoom;
        const drawH = baseH * zoom;
        const excessX = w - drawW;
        const excessY = h - drawH;
        const dx = excessX * (panX / 100);
        const dy = excessY * (panY / 100);

        ctx.imageSmoothingEnabled = true;
        ctx.imageSmoothingQuality = 'high';
        ctx.drawImage(img, dx, dy, drawW, drawH);

        if (cleanWhiteBg) {
          const imgData = ctx.getImageData(0, 0, w, h);
          const data = imgData.data;
          for (let i = 0; i < data.length; i += 4) {
            const lum = 0.299 * data[i] + 0.587 * data[i + 1] + 0.114 * data[i + 2];
            if (lum >= whiteThreshold) {
              data[i] = 255;
              data[i + 1] = 255;
              data[i + 2] = 255;
            } else {
              // Darken signature strokes so they look crisp and dense after resizing.
              const dark = Math.max(0, Math.round((lum / whiteThreshold) * 95));
              data[i] = dark;
              data[i + 1] = dark;
              data[i + 2] = dark;
            }
          }
          ctx.putImageData(imgData, 0, 0);
        }

        const targetBytes = Math.max(1024, maxKb * 1024);
        let finalBlob: Blob;
        let finalQuality: number | null = null;

        if (format === 'jpeg') {
          let low = 0.08;
          let high = 0.96;
          let best = await canvasToBlob(canvas, 'image/jpeg', 0.92);
          finalQuality = 0.92;
          if (best.size > targetBytes) {
            best = await canvasToBlob(canvas, 'image/jpeg', low);
            finalQuality = low;
            for (let i = 0; i < 8; i++) {
              const mid = (low + high) / 2;
              const trial = await canvasToBlob(canvas, 'image/jpeg', mid);
              if (trial.size <= targetBytes) {
                best = trial;
                finalQuality = mid;
                low = mid;
              } else {
                high = mid;
              }
            }
          }
          finalBlob = best;
        } else {
          finalBlob = await canvasToBlob(canvas, 'image/png', 1);
          finalQuality = null;
        }

        if (cancelled) return;
        const nextUrl = URL.createObjectURL(finalBlob);
        setOutputBlob(finalBlob);
        setUsedQuality(finalQuality);
        setOutputUrl((prev) => {
          if (prev) URL.revokeObjectURL(prev);
          return nextUrl;
        });
      } catch {
        // ignore transient render error
      }
    }, 120);

    return () => {
      cancelled = true;
      window.clearTimeout(timer);
    };
  }, [sourceUrl, targetW, targetH, maxKb, format, fitMode, zoom, panX, panY, cleanWhiteBg, whiteThreshold]);

  function makeOutputFile(): File | null {
    if (!outputBlob) return null;
    const ext = format === 'jpeg' ? 'jpg' : 'png';
    const base = (sourceFile?.name ?? 'portal-image').replace(/\.[^.]+$/, '');
    return new File([outputBlob], `${base}-${targetW}x${targetH}.${ext}`, {
      type: format === 'jpeg' ? 'image/jpeg' : 'image/png',
    });
  }

  function handleDownload() {
    const file = makeOutputFile();
    if (!file) return;
    const url = URL.createObjectURL(file);
    const a = document.createElement('a');
    a.href = url;
    a.download = file.name;
    document.body.appendChild(a);
    a.click();
    a.remove();
    window.setTimeout(() => URL.revokeObjectURL(url), 1000);
  }

  async function handleSendToQuickDrop() {
    const file = makeOutputFile();
    if (!file) return;
    setBusyDrop(true);
    setError(null);
    try {
      const drop = await createFileDrop(file, { title: file.name, ttl: '15m-burn' });
      onDropCreated?.(drop);
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Quick Drop failed.');
    } finally {
      setBusyDrop(false);
    }
  }

  const meetsCap = outputBlob !== null && outputBlob.size <= maxKb * 1024;

  return (
    <div className="space-y-5">
      <div className="flex flex-wrap items-start justify-between gap-3 border-b-2 border-[#171717] pb-3">
        <div>
          <h2 className="text-xl font-bold tracking-tight">Portal Photo &amp; Signature Resizer</h2>
          <p className="mt-1 text-xs text-neutral-600">
            Hit exact exam, job, and college upload limits without stretching. Auto-compresses to your KB target inside your browser.
          </p>
        </div>
        <span className="font-mono-wp border-2 border-[#171717] bg-[#ceff75] px-2.5 py-1 text-[10px] font-bold uppercase">
          Local only · Zero upload
        </span>
      </div>

      {/* Preset strip */}
      <div className="grid grid-cols-2 gap-2 sm:grid-cols-3 lg:grid-cols-6">
        {PRESETS.map((p) => {
          const active = presetId === p.id;
          return (
            <button
              key={p.id}
              type="button"
              onClick={() => applyPreset(p)}
              className={`border-2 border-[#171717] px-2.5 py-2 text-left transition ${
                active ? 'bg-[#ffdf38] shadow-[3px_3px_0_#171717]' : 'bg-white hover:bg-neutral-100'
              }`}
            >
              <p className="text-xs font-bold leading-tight">{p.label}</p>
              <p className="font-mono-wp mt-0.5 text-[10px] text-neutral-600">{p.hint}</p>
            </button>
          );
        })}
      </div>

      {error && (
        <div role="alert" className="border-2 border-[#171717] bg-[#ff8d63] px-3 py-2 text-xs font-bold">
          {error}
        </div>
      )}

      <input
        ref={fileInputRef}
        type="file"
        accept="image/*,.png,.jpg,.jpeg,.webp"
        className="hidden"
        onChange={(e) => {
          void selectFile(e.target.files?.[0] ?? null);
          e.target.value = '';
        }}
      />

      {!sourceUrl ? (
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
            ▣
          </div>
          <p className="text-xl font-bold tracking-tight">Drop a photo or signature image</p>
          <p className="mt-1.5 text-xs text-[var(--wp-text-muted)]">JPG · PNG · WebP — exact KB caps, zero stretching</p>
          <div className="mt-5 flex flex-wrap items-center justify-center gap-3">
            <span className="wp-btn wp-btn-primary inline-flex">Choose Image</span>
            <span className="hidden items-center gap-1.5 text-xs text-[var(--wp-text-muted)] sm:flex">
              <span>or paste</span>
              <kbd className="wp-kbd">Ctrl</kbd>
              <kbd className="wp-kbd">V</kbd>
            </span>
          </div>
          <p className="mt-4 inline-flex items-center gap-1.5 text-[11px] text-[var(--wp-text-muted)]">
            <span aria-hidden="true" className="h-1.5 w-1.5 rounded-full bg-[#10B981]" />
            <span>Runs locally inside your browser</span>
          </p>
        </div>
      ) : (
        <div className="grid gap-5 xl:grid-cols-[1.1fr_0.9fr]">
          {/* Before / After Live Comparison */}
          <div className="min-w-0 space-y-3">
            <div className="grid gap-3 sm:grid-cols-2">
              <div className="border-2 border-[#171717] bg-white p-3">
                <div className="font-mono-wp flex items-center justify-between text-[10px] font-bold uppercase text-neutral-600">
                  <span>Before</span>
                  <span>{origDims ? `${origDims.w}×${origDims.h}` : '…'}</span>
                </div>
                <div className="mt-2 grid h-44 place-items-center bg-neutral-100 p-2">
                  <img src={sourceUrl} alt="Original" className="max-h-40 max-w-full object-contain" />
                </div>
                <p className="font-mono-wp mt-2 text-center text-xs font-bold">
                  {sourceFile ? formatBytes(sourceFile.size) : '—'}
                </p>
              </div>

              <div className="border-[3px] border-[#171717] bg-white p-3">
                <div className="font-mono-wp flex items-center justify-between text-[10px] font-bold uppercase">
                  <span>After</span>
                  <span>
                    {targetW}×{targetH}
                  </span>
                </div>
                <div className="mt-2 grid h-44 place-items-center bg-neutral-100 p-2">
                  {outputUrl && (
                    <img
                      src={outputUrl}
                      alt="Resized preview"
                      className="max-h-40 max-w-full border border-neutral-400 bg-white object-contain"
                    />
                  )}
                </div>
                <div className="mt-2 flex items-center justify-center gap-2">
                  <span className="font-mono-wp text-xs font-bold">
                    {outputBlob ? formatBytes(outputBlob.size) : '…'}
                  </span>
                  {outputBlob && (
                    <span
                      className={`font-mono-wp border border-[#171717] px-1.5 py-0.5 text-[10px] font-bold ${
                        meetsCap ? 'bg-[#ceff75]' : 'bg-[#ff8d63]'
                      }`}
                    >
                      {meetsCap ? `PASS ≤${maxKb} KB` : `OVER ${maxKb} KB`}
                    </span>
                  )}
                </div>
              </div>
            </div>

            {outputBlob && !meetsCap && format === 'png' && (
              <div className="flex flex-wrap items-center justify-between gap-2 border-2 border-[#171717] bg-[#ffdf38] px-3 py-2 text-xs font-bold">
                <span>PNG is too large for {maxKb} KB. Switch to JPEG to hit the exact cap.</span>
                <button
                  type="button"
                  onClick={() => setFormat('jpeg')}
                  className="font-mono-wp border-2 border-[#171717] bg-white px-2.5 py-1 text-[11px]"
                >
                  Switch to JPEG
                </button>
              </div>
            )}

            <div className="flex justify-between">
              <button
                type="button"
                onClick={() => fileInputRef.current?.click()}
                className="font-mono-wp text-xs font-bold underline"
              >
                Replace Image
              </button>
              {usedQuality !== null && (
                <span className="font-mono-wp text-[11px] text-neutral-600">
                  JPEG quality: {Math.round(usedQuality * 100)}%
                </span>
              )}
            </div>
          </div>

          {/* Fine controls */}
          <div className="space-y-4 border-2 border-[#171717] bg-[#fffdf5] p-4">
            <div className="grid grid-cols-3 gap-2.5">
              <label className="block">
                <span className="font-mono-wp text-[10px] font-bold uppercase">Width px</span>
                <input
                  type="number"
                  min={20}
                  max={2400}
                  value={targetW}
                  onChange={(e) => {
                    setPresetId('custom');
                    setTargetW(Number(e.target.value) || 200);
                  }}
                  className="wp-input mt-1 px-2 py-1.5 text-sm"
                />
              </label>
              <label className="block">
                <span className="font-mono-wp text-[10px] font-bold uppercase">Height px</span>
                <input
                  type="number"
                  min={20}
                  max={2400}
                  value={targetH}
                  onChange={(e) => {
                    setPresetId('custom');
                    setTargetH(Number(e.target.value) || 200);
                  }}
                  className="wp-input mt-1 px-2 py-1.5 text-sm"
                />
              </label>
              <label className="block">
                <span className="font-mono-wp text-[10px] font-bold uppercase">Max KB</span>
                <input
                  type="number"
                  min={5}
                  max={5000}
                  value={maxKb}
                  onChange={(e) => {
                    setPresetId('custom');
                    setMaxKb(Number(e.target.value) || 50);
                  }}
                  className="wp-input mt-1 px-2 py-1.5 text-sm"
                />
              </label>
            </div>

            <div className="grid grid-cols-2 gap-2.5">
              <div>
                <span className="font-mono-wp block text-[10px] font-bold uppercase">Fit Mode</span>
                <div className="mt-1 grid grid-cols-2 border-2 border-[#171717] bg-white">
                  <button
                    type="button"
                    onClick={() => setFitMode('cover')}
                    className={`font-mono-wp py-1.5 text-[11px] font-bold ${
                      fitMode === 'cover' ? 'bg-[#171717] text-[#ffdf38]' : ''
                    }`}
                  >
                    Fill
                  </button>
                  <button
                    type="button"
                    onClick={() => setFitMode('contain')}
                    className={`font-mono-wp border-l-2 border-[#171717] py-1.5 text-[11px] font-bold ${
                      fitMode === 'contain' ? 'bg-[#171717] text-[#ffdf38]' : ''
                    }`}
                  >
                    Fit
                  </button>
                </div>
              </div>
              <div>
                <span className="font-mono-wp block text-[10px] font-bold uppercase">Format</span>
                <div className="mt-1 grid grid-cols-2 border-2 border-[#171717] bg-white">
                  <button
                    type="button"
                    onClick={() => setFormat('jpeg')}
                    className={`font-mono-wp py-1.5 text-[11px] font-bold ${
                      format === 'jpeg' ? 'bg-[#171717] text-[#ffdf38]' : ''
                    }`}
                  >
                    JPEG
                  </button>
                  <button
                    type="button"
                    onClick={() => setFormat('png')}
                    className={`font-mono-wp border-l-2 border-[#171717] py-1.5 text-[11px] font-bold ${
                      format === 'png' ? 'bg-[#171717] text-[#ffdf38]' : ''
                    }`}
                  >
                    PNG
                  </button>
                </div>
              </div>
            </div>

            <div className="space-y-2">
              <label className="block">
                <span className="font-mono-wp flex justify-between text-[10px] font-bold uppercase">
                  <span>Zoom</span>
                  <span>{zoom.toFixed(2)}×</span>
                </span>
                <input
                  type="range"
                  min={1}
                  max={3}
                  step={0.05}
                  value={zoom}
                  onChange={(e) => setZoom(Number(e.target.value))}
                  className="mt-1 w-full accent-[#171717]"
                />
              </label>
              <div className="grid grid-cols-2 gap-3">
                <label className="block">
                  <span className="font-mono-wp text-[10px] font-bold uppercase">Pan X</span>
                  <input
                    type="range"
                    min={0}
                    max={100}
                    value={panX}
                    onChange={(e) => setPanX(Number(e.target.value))}
                    className="mt-1 w-full accent-[#171717]"
                  />
                </label>
                <label className="block">
                  <span className="font-mono-wp text-[10px] font-bold uppercase">Pan Y</span>
                  <input
                    type="range"
                    min={0}
                    max={100}
                    value={panY}
                    onChange={(e) => setPanY(Number(e.target.value))}
                    className="mt-1 w-full accent-[#171717]"
                  />
                </label>
              </div>
            </div>

            <div className="space-y-2 border-t border-neutral-300 pt-3">
              <label className="inline-flex cursor-pointer items-center gap-2 text-xs font-bold">
                <input
                  type="checkbox"
                  checked={cleanWhiteBg}
                  onChange={(e) => setCleanWhiteBg(e.target.checked)}
                  className="h-4 w-4 accent-[#171717]"
                />
                White background cleanup (best for signatures)
              </label>
              {cleanWhiteBg && (
                <label className="block">
                  <span className="font-mono-wp flex justify-between text-[10px] font-bold uppercase">
                    <span>Paper threshold</span>
                    <span>{whiteThreshold}</span>
                  </span>
                  <input
                    type="range"
                    min={130}
                    max={245}
                    value={whiteThreshold}
                    onChange={(e) => setWhiteThreshold(Number(e.target.value))}
                    className="mt-1 w-full accent-[#171717]"
                  />
                </label>
              )}
            </div>

            <div className="space-y-2">
              <button
                type="button"
                disabled={!outputBlob}
                onClick={handleDownload}
                className="wp-btn wp-btn-primary w-full"
              >
                Download {format.toUpperCase()} ({outputBlob ? formatBytes(outputBlob.size) : '…'})
              </button>
              <button
                type="button"
                disabled={!outputBlob || busyDrop}
                onClick={() => void handleSendToQuickDrop()}
                className="wp-btn wp-btn-lime w-full"
              >
                {busyDrop ? 'Creating 6-digit code…' : 'Send via Quick Drop →'}
              </button>
            </div>
          </div>
        </div>
      )}
    </div>
  );
}
