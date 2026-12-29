import { useEffect, useRef, useState, type PointerEvent } from 'react';
import { PDFDocument, degrees } from 'pdf-lib';
import * as pdfjsLib from 'pdfjs-dist';
import pdfjsWorker from 'pdfjs-dist/build/pdf.worker.min.mjs?url';
import { SignatureWhiteboard } from './SignatureWhiteboard';

pdfjsLib.GlobalWorkerOptions.workerSrc = pdfjsWorker;

const SAVED_SIG_KEY = 'workpilot.savedSignature';

type PageMode = 'last' | 'all' | 'custom';
type InkColor = 'black' | 'blue' | 'original';
type SigInputTab = 'draw' | 'type' | 'upload';

interface CropBox {
  x: number;
  y: number;
  w: number;
  h: number;
}

function downloadBytes(bytes: Uint8Array, filename: string, mime: string) {
  const copy = new Uint8Array(bytes.byteLength);
  copy.set(bytes);
  const blob = new Blob([copy], { type: mime });
  const url = URL.createObjectURL(blob);
  const a = document.createElement('a');
  a.href = url;
  a.download = filename;
  document.body.appendChild(a);
  a.click();
  a.remove();
  window.setTimeout(() => URL.revokeObjectURL(url), 1000);
}

function isolateLargestCluster(mask: Uint8Array, w: number, h: number): Uint8Array<ArrayBuffer> | null {
  const labels = new Int32Array(w * h);
  let cur = 0;
  let best = 0;
  let bestSize = 0;
  const queue: number[] = [];

  for (let i = 0; i < mask.length; i++) {
    if (!mask[i] || labels[i] !== 0) continue;
    cur++;
    let size = 0;
    labels[i] = cur;
    queue.length = 0;
    queue.push(i);
    let head = 0;
    while (head < queue.length) {
      const idx = queue[head++];
      size++;
      const x = idx % w;
      const y = Math.floor(idx / w);
      for (let dy = -2; dy <= 2; dy++) {
        for (let dx = -2; dx <= 2; dx++) {
          const nx = x + dx;
          const ny = y + dy;
          if (nx < 0 || ny < 0 || nx >= w || ny >= h) continue;
          const ni = ny * w + nx;
          if (mask[ni] && labels[ni] === 0) {
            labels[ni] = cur;
            queue.push(ni);
          }
        }
      }
    }
    if (size > bestSize) {
      bestSize = size;
      best = cur;
    }
  }
  if (!best) return null;
  const out = new Uint8Array(w * h);
  for (let i = 0; i < mask.length; i++) {
    if (labels[i] === best) out[i] = 1;
  }
  return out;
}

export function SignatureStudio() {
  const [sigTab, setSigTab] = useState<SigInputTab>('draw');
  // Step 1: Source image + interactive crop before extraction
  const [sigFile, setSigFile] = useState<File | null>(null);
  const [sigImg, setSigImg] = useState<HTMLImageElement | null>(null);
  const [sigRotation, setSigRotation] = useState(0);
  const [sigZoom, setSigZoom] = useState(1);
  const [sigCrop, setSigCrop] = useState<CropBox>({ x: 0.08, y: 0.2, w: 0.84, h: 0.6 });
  const cropStageRef = useRef<HTMLDivElement>(null);
  const cropSourceCanvasRef = useRef<HTMLCanvasElement>(null);
  const [cropDrag, setCropDrag] = useState<{
    mode: 'move' | 'se';
    startX: number;
    startY: number;
    orig: CropBox;
  } | null>(null);

  // Extraction controls (tuned for dense, crisp, zero-grey ink!)
  const [threshold, setThreshold] = useState(175);
  const [inkBoldness, setInkBoldness] = useState(true);
  const [despeckle, setDespeckle] = useState(true);
  const [largestOnly, setLargestOnly] = useState(false);
  const [inkColor, setInkColor] = useState<InkColor>('black');
  const [sigDataUrl, setSigDataUrl] = useState<string | null>(() => {
    try {
      return window.localStorage.getItem(SAVED_SIG_KEY);
    } catch {
      return null;
    }
  });
  const [savedNotice, setSavedNotice] = useState<string | null>(null);

  // Step 2: PDF placement
  const [pdfFile, setPdfFile] = useState<File | null>(null);
  const [pdfBytes, setPdfBytes] = useState<Uint8Array | null>(null);
  const [pageCount, setPageCount] = useState(0);
  const [previewPage, setPreviewPage] = useState(1);
  const [pageThumbUrl, setPageThumbUrl] = useState<string | null>(null);
  const [pageMode, setPageMode] = useState<PageMode>('last');
  const [customPages, setCustomPages] = useState('1');
  const [xRatio, setXRatio] = useState(0.60);
  const [yRatio, setYRatio] = useState(0.78);
  const [widthRatio, setWidthRatio] = useState(0.26);
  const [placeRotation, setPlaceRotation] = useState(0);
  const [opacity, setOpacity] = useState(1);
  const [exporting, setExporting] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const stageRef = useRef<HTMLDivElement>(null);
  const [sigDrag, setSigDrag] = useState<{
    mode: 'move' | 'resize';
    startX: number;
    startY: number;
    origX: number;
    origY: number;
    origW: number;
  } | null>(null);

  useEffect(() => {
    if (!sigFile) return;
    const url = URL.createObjectURL(sigFile);
    const img = new Image();
    img.onload = () => {
      setSigImg(img);
      setSigRotation(0);
      setSigCrop({ x: 0.08, y: 0.2, w: 0.84, h: 0.6 });
    };
    img.src = url;
    return () => URL.revokeObjectURL(url);
  }, [sigFile]);

  // Draw rotated source photo into crop canvas, then run extraction from cropped area
  useEffect(() => {
    const srcCanvas = cropSourceCanvasRef.current;
    if (!sigImg || !srcCanvas) return;

    const swapped = sigRotation % 180 !== 0;
    const natW = swapped ? sigImg.naturalHeight : sigImg.naturalWidth;
    const natH = swapped ? sigImg.naturalWidth : sigImg.naturalHeight;
    const maxDim = 900;
    const scale = Math.min(1, maxDim / Math.max(natW, natH));
    srcCanvas.width = Math.max(1, Math.round(natW * scale));
    srcCanvas.height = Math.max(1, Math.round(natH * scale));
    const sctx = srcCanvas.getContext('2d');
    if (!sctx) return;

    sctx.fillStyle = '#ffffff';
    sctx.fillRect(0, 0, srcCanvas.width, srcCanvas.height);
    sctx.save();
    sctx.translate(srcCanvas.width / 2, srcCanvas.height / 2);
    sctx.rotate((sigRotation * Math.PI) / 180);
    sctx.drawImage(
      sigImg,
      (-sigImg.naturalWidth * scale) / 2,
      (-sigImg.naturalHeight * scale) / 2,
      sigImg.naturalWidth * scale,
      sigImg.naturalHeight * scale,
    );
    sctx.restore();

    const sx = Math.max(0, Math.floor(sigCrop.x * srcCanvas.width));
    const sy = Math.max(0, Math.floor(sigCrop.y * srcCanvas.height));
    const w = Math.max(1, Math.min(srcCanvas.width - sx, Math.floor(sigCrop.w * srcCanvas.width)));
    const h = Math.max(1, Math.min(srcCanvas.height - sy, Math.floor(sigCrop.h * srcCanvas.height)));

    const imgData = sctx.getImageData(sx, sy, w, h);
    const px = imgData.data;

    let mask: Uint8Array<ArrayBuffer> = new Uint8Array(w * h);
    for (let i = 0; i < w * h; i++) {
      const a = px[i * 4 + 3];
      if (a < 20) continue;
      const lum = 0.299 * px[i * 4] + 0.587 * px[i * 4 + 1] + 0.114 * px[i * 4 + 2];
      if (lum < threshold) mask[i] = 1;
    }

    if (despeckle) {
      for (let y = 0; y < h; y++) {
        let count = 0;
        for (let x = 0; x < w; x++) if (mask[y * w + x]) count++;
        if (count > w * 0.6) {
          for (let x = 0; x < w; x++) mask[y * w + x] = 0;
        }
      }
      const filtered = new Uint8Array(mask);
      for (let y = 1; y < h - 1; y++) {
        for (let x = 1; x < w - 1; x++) {
          const idx = y * w + x;
          if (!mask[idx]) continue;
          let n = 0;
          for (let dy = -1; dy <= 1; dy++) {
            for (let dx = -1; dx <= 1; dx++) {
              if ((dx !== 0 || dy !== 0) && mask[(y + dy) * w + (x + dx)]) n++;
            }
          }
          if (n <= 1) filtered[idx] = 0;
        }
      }
      mask = filtered;
    }

    if (largestOnly) {
      const best = isolateLargestCluster(mask, w, h);
      if (best) mask = best;
    }

    if (inkBoldness) {
      const dilated = new Uint8Array(mask);
      for (let y = 1; y < h - 1; y++) {
        for (let x = 1; x < w - 1; x++) {
          if (mask[y * w + x]) {
            dilated[y * w + (x + 1)] = 1;
            dilated[(y + 1) * w + x] = 1;
          }
        }
      }
      mask = dilated;
    }

    let minX = w, minY = h, maxX = -1, maxY = -1;
    for (let y = 0; y < h; y++) {
      for (let x = 0; x < w; x++) {
        if (!mask[y * w + x]) continue;
        if (x < minX) minX = x;
        if (y < minY) minY = y;
        if (x > maxX) maxX = x;
        if (y > maxY) maxY = y;
      }
    }

    if (maxX < minX || maxY < minY) {
      setSigDataUrl(null);
      return;
    }

    const pad = 10;
    const x0 = Math.max(0, minX - pad);
    const y0 = Math.max(0, minY - pad);
    const x1 = Math.min(w - 1, maxX + pad);
    const y1 = Math.min(h - 1, maxY + pad);
    const ow = x1 - x0 + 1;
    const oh = y1 - y0 + 1;

    const out = document.createElement('canvas');
    out.width = ow;
    out.height = oh;
    const octx = out.getContext('2d')!;
    const outData = octx.createImageData(ow, oh);
    const op = outData.data;

    for (let y = y0; y <= y1; y++) {
      for (let x = x0; x <= x1; x++) {
        const si = y * w + x;
        if (!mask[si]) continue;
        const oi = ((y - y0) * ow + (x - x0)) * 4;
        if (inkColor === 'blue') {
          op[oi] = 11; op[oi + 1] = 61; op[oi + 2] = 145;
        } else if (inkColor === 'original') {
          op[oi] = Math.round(px[si * 4] * 0.55);
          op[oi + 1] = Math.round(px[si * 4 + 1] * 0.55);
          op[oi + 2] = Math.round(px[si * 4 + 2] * 0.55);
        } else {
          op[oi] = 0; op[oi + 1] = 0; op[oi + 2] = 0;
        }
        op[oi + 3] = 255;
      }
    }
    octx.putImageData(outData, 0, 0);
    setSigDataUrl(out.toDataURL('image/png'));
  }, [sigImg, sigRotation, sigCrop, threshold, inkBoldness, despeckle, largestOnly, inkColor]);

  function onCropPointerDown(mode: 'move' | 'se', e: PointerEvent) {
    e.preventDefault();
    e.stopPropagation();
    (e.currentTarget as HTMLElement).setPointerCapture(e.pointerId);
    setCropDrag({ mode, startX: e.clientX, startY: e.clientY, orig: sigCrop });
  }

  function onCropPointerMove(e: PointerEvent) {
    if (!cropDrag || !cropStageRef.current) return;
    const rect = cropStageRef.current.getBoundingClientRect();
    const dx = (e.clientX - cropDrag.startX) / rect.width;
    const dy = (e.clientY - cropDrag.startY) / rect.height;
    if (cropDrag.mode === 'move') {
      setSigCrop({
        ...cropDrag.orig,
        x: Math.max(0, Math.min(1 - cropDrag.orig.w, cropDrag.orig.x + dx)),
        y: Math.max(0, Math.min(1 - cropDrag.orig.h, cropDrag.orig.y + dy)),
      });
    } else {
      setSigCrop({
        ...cropDrag.orig,
        w: Math.max(0.08, Math.min(1 - cropDrag.orig.x, cropDrag.orig.w + dx)),
        h: Math.max(0.08, Math.min(1 - cropDrag.orig.y, cropDrag.orig.h + dy)),
      });
    }
  }

  useEffect(() => {
    if (!pdfFile) return;
    void (async () => {
      try {
        const raw = new Uint8Array(await pdfFile.arrayBuffer());
        setPdfBytes(raw);
        const doc = await pdfjsLib.getDocument({ data: raw.slice() }).promise;
        setPageCount(doc.numPages);
        setPreviewPage(doc.numPages);
        setError(null);
      } catch {
        setError('Could not read PDF. Ensure it is valid and unencrypted.');
      }
    })();
  }, [pdfFile]);

  useEffect(() => {
    if (!pdfBytes || previewPage < 1 || previewPage > pageCount) return;
    let cancelled = false;
    void (async () => {
      const doc = await pdfjsLib.getDocument({ data: pdfBytes.slice() }).promise;
      const page = await doc.getPage(previewPage);
      if (cancelled) return;
      const vp = page.getViewport({ scale: 1.0 });
      const canvas = document.createElement('canvas');
      canvas.width = Math.max(1, Math.floor(vp.width));
      canvas.height = Math.max(1, Math.floor(vp.height));
      const ctx = canvas.getContext('2d')!;
      ctx.fillStyle = '#ffffff';
      ctx.fillRect(0, 0, canvas.width, canvas.height);
      await page.render({ canvas, canvasContext: ctx, viewport: vp }).promise;
      if (!cancelled) setPageThumbUrl(canvas.toDataURL('image/jpeg', 0.9));
    })();
    return () => {
      cancelled = true;
    };
  }, [pdfBytes, previewPage, pageCount]);

  function saveSignature() {
    if (!sigDataUrl) return;
    try {
      window.localStorage.setItem(SAVED_SIG_KEY, sigDataUrl);
      setSavedNotice('Saved for reuse across PDFs.');
      window.setTimeout(() => setSavedNotice(null), 2000);
    } catch {
      setError('Signature image is too large to save. Crop closer around the strokes.');
    }
  }

  function clearSavedSignature() {
    try {
      window.localStorage.removeItem(SAVED_SIG_KEY);
    } catch {
      // ignore
    }
    setSigDataUrl(null);
    setSigFile(null);
    setSigImg(null);
  }

  function onSigPointerDown(mode: 'move' | 'resize', e: PointerEvent) {
    e.preventDefault();
    e.stopPropagation();
    (e.currentTarget as HTMLElement).setPointerCapture(e.pointerId);
    setSigDrag({ mode, startX: e.clientX, startY: e.clientY, origX: xRatio, origY: yRatio, origW: widthRatio });
  }

  function onSigPointerMove(e: PointerEvent) {
    if (!sigDrag || !stageRef.current) return;
    const rect = stageRef.current.getBoundingClientRect();
    const dx = (e.clientX - sigDrag.startX) / rect.width;
    const dy = (e.clientY - sigDrag.startY) / rect.height;
    if (sigDrag.mode === 'move') {
      setXRatio(Math.max(0, Math.min(1 - widthRatio, sigDrag.origX + dx)));
      setYRatio(Math.max(0, Math.min(0.95, sigDrag.origY + dy)));
    } else {
      setWidthRatio(Math.max(0.08, Math.min(0.75, sigDrag.origW + dx)));
    }
  }

  async function handleExportSignedPdf() {
    if (!pdfBytes || !sigDataUrl || !pdfFile) return;
    setError(null);
    setExporting(true);
    try {
      const pdfDoc = await PDFDocument.load(pdfBytes);
      const pngBytes = await fetch(sigDataUrl).then((r) => r.arrayBuffer());
      const embeddedPng = await pdfDoc.embedPng(pngBytes);
      const aspect = embeddedPng.height / Math.max(1, embeddedPng.width);
      const total = pdfDoc.getPageCount();

      const targets = new Set<number>();
      if (pageMode === 'all') {
        for (let i = 1; i <= total; i++) targets.add(i);
      } else if (pageMode === 'custom') {
        for (const tok of customPages.split(',')) {
          const p = parseInt(tok.trim(), 10);
          if (p >= 1 && p <= total) targets.add(p);
        }
        if (targets.size === 0) targets.add(previewPage);
      } else {
        targets.add(total);
      }

      for (const p of targets) {
        const page = pdfDoc.getPage(p - 1);
        const { width, height } = page.getSize();
        const drawW = width * widthRatio;
        const drawH = drawW * aspect;
        const drawX = width * xRatio;
        const drawY = Math.max(0, height - height * yRatio - drawH);
        page.drawImage(embeddedPng, {
          x: drawX,
          y: drawY,
          width: drawW,
          height: drawH,
          opacity,
          rotate: degrees(-placeRotation),
        });
      }

      const out = await pdfDoc.save();
      downloadBytes(out, pdfFile.name.replace(/\.pdf$/i, '') + '_signed.pdf', 'application/pdf');
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Failed to embed signature.');
    } finally {
      setExporting(false);
    }
  }

  const checkerStyle = {
    backgroundImage:
      'linear-gradient(45deg, #f1efe4 25%, transparent 25%), linear-gradient(-45deg, #f1efe4 25%, transparent 25%), linear-gradient(45deg, transparent 75%, #f1efe4 75%), linear-gradient(-45deg, transparent 75%, #f1efe4 75%)',
    backgroundSize: '14px 14px',
    backgroundPosition: '0 0, 0 7px, 7px -7px, -7px 0',
  };

      return (
    <div className="grid gap-6 xl:grid-cols-[400px_1fr] xl:items-start">
      <div className="min-w-0 space-y-4 border-2 border-[#171717] bg-white p-4 sm:p-5">
        <div className="space-y-2.5">
          <h2 className="text-lg font-bold">1. Create Signature</h2>
          <div className="grid grid-cols-3 border-2 border-[#171717] bg-[#fffdf5]">
            {(
              [
                ['draw', 'Draw'],
                ['type', 'Type'],
                ['upload', 'Upload'],
              ] as [SigInputTab, string][]
            ).map(([id, label], idx) => (
              <button
                key={id}
                type="button"
                onClick={() => setSigTab(id)}
                className={`py-1.5 text-xs font-bold ${
                  idx > 0 ? 'border-l-2 border-[#171717]' : ''
                } ${sigTab === id ? 'bg-[#ffdf38]' : 'hover:bg-neutral-100'}`}
              >
                {label}
              </button>
            ))}
          </div>
        </div>

        {sigTab !== 'upload' ? (
          <SignatureWhiteboard
            mode={sigTab}
            onExportPng={(url) => {
              setSigDataUrl(url);
              setSavedNotice('Signature ready — place it on your PDF.');
              window.setTimeout(() => setSavedNotice(null), 2000);
            }}
            onSaveLocal={(url) => {
              setSigDataUrl(url);
              try {
                window.localStorage.setItem(SAVED_SIG_KEY, url);
                setSavedNotice('Saved locally in your browser.');
                window.setTimeout(() => setSavedNotice(null), 2000);
              } catch {
                setError('Signature image too large to save locally.');
              }
            }}
          />
        ) : (
        <>
        <div className="flex items-start justify-between gap-2">
          <p className="text-xs text-neutral-600">
            Drag the yellow box around your signature first, then adjust ink.
          </p>
          {sigImg && (
            <button
              type="button"
              onClick={() => setSigRotation((r) => (r + 90) % 360)}
              title="Rotate photo 90°"
              className="shrink-0 border border-[#171717] bg-white px-2 py-1 text-xs font-bold hover:bg-[#ffdf38]"
            >
              ↻ Rotate
            </button>
          )}
        </div>

        <input
          type="file"
          accept="image/png,image/jpeg,image/webp"
          onChange={(e) => setSigFile(e.target.files?.[0] ?? null)}
          className="wp-input text-xs"
        />

        {sigImg && (
          <div className="space-y-1.5">
            <div className="flex flex-wrap items-center justify-between gap-2 text-[11px] font-bold text-neutral-600">
              <span>Crop area (drag box / corner)</span>
              <div className="flex items-center gap-1.5">
                <button
                  type="button"
                  onClick={() => setSigZoom((z) => Math.max(1, +(z - 0.5).toFixed(1)))}
                  aria-label="Zoom out crop image"
                  className="border border-[#171717] bg-white px-1.5 py-0.5 text-[10px] font-bold hover:bg-neutral-100"
                >
                  −
                </button>
                <button
                  type="button"
                  onClick={() => setSigZoom(1)}
                  className="font-mono-wp border border-[#171717] bg-white px-1.5 py-0.5 text-[10px] font-bold"
                >
                  {Math.round(sigZoom * 100)}%
                </button>
                <button
                  type="button"
                  onClick={() => setSigZoom((z) => Math.min(4, +(z + 0.5).toFixed(1)))}
                  aria-label="Zoom in crop image"
                  className="border border-[#171717] bg-white px-1.5 py-0.5 text-[10px] font-bold hover:bg-neutral-100"
                >
                  +
                </button>
                <button
                  type="button"
                  onClick={() => setSigCrop({ x: 0, y: 0, w: 1, h: 1 })}
                  className="ml-1 underline hover:text-[#171717]"
                >
                  Full
                </button>
              </div>
            </div>
            <div className="max-h-72 overflow-auto border-2 border-[#171717] bg-neutral-100 p-2">
              <div
                ref={cropStageRef}
                onPointerMove={onCropPointerMove}
                onPointerUp={() => setCropDrag(null)}
                className="relative inline-block select-none"
                style={{ width: `${sigZoom * 100}%`, minWidth: '100%' }}
              >
                <canvas ref={cropSourceCanvasRef} className="block h-auto w-full" />
                <div
                  onPointerDown={(e) => onCropPointerDown('move', e)}
                  className="absolute cursor-move border-[3px] border-[#ffdf38] shadow-[0_0_0_9999px_rgba(23,23,23,0.45)]"
                  style={{
                    left: `${sigCrop.x * 100}%`,
                    top: `${sigCrop.y * 100}%`,
                    width: `${sigCrop.w * 100}%`,
                    height: `${sigCrop.h * 100}%`,
                  }}
                >
                  <button
                    type="button"
                    aria-label="Resize crop"
                    onPointerDown={(e) => onCropPointerDown('se', e)}
                    className="absolute -right-2 -bottom-2 h-4 w-4 cursor-nwse-resize border-2 border-[#171717] bg-[#ffdf38]"
                  />
                </div>
              </div>
            </div>
          </div>
        )}

        {sigDataUrl && (
          <div className="space-y-1">
            <p className="text-[11px] font-bold text-neutral-600">Clean signature output</p>
            <div className="flex min-h-[100px] items-center justify-center border-2 border-[#171717] p-3" style={checkerStyle}>
              <img src={sigDataUrl} alt="Extracted signature" className="max-h-24 max-w-full object-contain" />
            </div>
          </div>
        )}

        <div className="space-y-3 border-t border-neutral-200 pt-3">
          <div>
            <div className="flex justify-between text-xs font-bold">
              <span>Ink sensitivity</span>
              <span className="font-mono-wp">{threshold}</span>
            </div>
            <input type="range" min={70} max={240} value={threshold} onChange={(e) => setThreshold(Number(e.target.value))} className="w-full accent-[#171717]" />
          </div>

          <div className="space-y-1.5 text-xs font-bold">
            <label className="flex items-center gap-2">
              <input type="checkbox" checked={inkBoldness} onChange={(e) => setInkBoldness(e.target.checked)} />
              Bold dense ink strokes
            </label>
            <label className="flex items-center gap-2">
              <input type="checkbox" checked={despeckle} onChange={(e) => setDespeckle(e.target.checked)} />
              Remove grain &amp; ruled lines
            </label>
            <label className="flex items-center gap-2">
              <input type="checkbox" checked={largestOnly} onChange={(e) => setLargestOnly(e.target.checked)} />
              Keep largest ink cluster only
            </label>
          </div>

          <div className="grid grid-cols-3 gap-1.5">
            {(['black', 'blue', 'original'] as InkColor[]).map((c) => (
              <button
                key={c}
                type="button"
                onClick={() => setInkColor(c)}
                className={`border-2 border-[#171717] py-1 text-xs font-bold capitalize ${
                  inkColor === c ? 'bg-[#ffdf38]' : 'bg-white hover:bg-neutral-100'
                }`}
              >
                {c}
              </button>
            ))}
          </div>
        </div>

        <div className="flex flex-wrap gap-2">
          <button
            type="button"
            disabled={!sigDataUrl}
            onClick={saveSignature}
            className="wp-btn wp-btn-lime flex-1 py-2 text-xs"
          >
            Save Signature
          </button>
          {sigDataUrl && (
            <a href={sigDataUrl} download="signature.png" className="wp-btn wp-btn-secondary py-2 text-xs">
              PNG ↓
            </a>
          )}
          {sigDataUrl && (
            <button type="button" onClick={clearSavedSignature} className="border-2 border-[#171717] bg-white px-2.5 text-xs font-bold hover:bg-[#ff8d63]">
              Clear
            </button>
          )}
        </div>
        {savedNotice && <p className="font-mono-wp text-[11px] font-bold text-green-800">{savedNotice}</p>}
        </>
        )}
      </div>

      <div className="space-y-4 border-2 border-[#171717] bg-white p-5">
        <div className="flex flex-wrap items-center justify-between gap-2">
          <div>
            <h2 className="text-lg font-bold">2. Place on PDF</h2>
            <p className="mt-0.5 text-xs text-neutral-600">
              Drag the signature into place and resize with the corner square.
            </p>
          </div>
          <input
            type="file"
            accept=".pdf,application/pdf"
            onChange={(e) => setPdfFile(e.target.files?.[0] ?? null)}
            className="wp-input w-auto max-w-xs text-xs"
          />
        </div>

        {error && (
          <div role="alert" className="border-2 border-[#171717] bg-[#ff8d63] px-3 py-2 text-xs font-bold">
            {error}
          </div>
        )}

        {pageThumbUrl ? (
          <div className="space-y-4">
            <div className="flex flex-wrap items-center justify-between gap-2 border-b border-neutral-200 pb-2">
              <div className="flex items-center gap-2">
                <button
                  type="button"
                  disabled={previewPage <= 1}
                  onClick={() => setPreviewPage((p) => Math.max(1, p - 1))}
                  className="border border-[#171717] px-2 py-0.5 text-xs font-bold disabled:opacity-35"
                >
                  ←
                </button>
                <span className="font-mono-wp text-xs font-bold">
                  Page {previewPage} / {pageCount}
                </span>
                <button
                  type="button"
                  disabled={previewPage >= pageCount}
                  onClick={() => setPreviewPage((p) => Math.min(pageCount, p + 1))}
                  className="border border-[#171717] px-2 py-0.5 text-xs font-bold disabled:opacity-35"
                >
                  →
                </button>
              </div>

              <div className="flex flex-wrap items-center gap-2 text-xs font-bold">
                <select
                  value={pageMode}
                  onChange={(e) => setPageMode(e.target.value as PageMode)}
                  className="border-2 border-[#171717] bg-white px-2 py-1 text-xs font-bold"
                >
                  <option value="last">Last page</option>
                  <option value="all">All pages</option>
                  <option value="custom">Custom pages</option>
                </select>
                {pageMode === 'custom' && (
                  <input
                    value={customPages}
                    onChange={(e) => setCustomPages(e.target.value)}
                    placeholder="e.g. 1,3"
                    className="w-24 border-2 border-[#171717] px-2 py-1 text-xs"
                  />
                )}
              </div>
            </div>

            <div className="flex justify-center overflow-auto bg-neutral-100 p-4">
              <div
                ref={stageRef}
                onPointerMove={onSigPointerMove}
                onPointerUp={() => setSigDrag(null)}
                className="relative inline-block max-w-full select-none border-2 border-[#171717] bg-white shadow"
              >
                <img src={pageThumbUrl} alt={`PDF page ${previewPage}`} className="block max-h-[540px] w-auto" draggable={false} />
                {sigDataUrl && (
                  <div
                    onPointerDown={(e) => onSigPointerDown('move', e)}
                    className="absolute cursor-move border-2 border-dashed border-[#7340cb]"
                    style={{
                      left: `${xRatio * 100}%`,
                      top: `${yRatio * 100}%`,
                      width: `${widthRatio * 100}%`,
                      opacity,
                      transform: `rotate(${placeRotation}deg)`,
                      transformOrigin: 'left bottom',
                    }}
                  >
                    <img src={sigDataUrl} alt="Placed signature" className="block w-full" draggable={false} />
                    <button
                      type="button"
                      aria-label="Resize signature"
                      onPointerDown={(e) => onSigPointerDown('resize', e)}
                      className="absolute -right-2 -bottom-2 h-4 w-4 cursor-nwse-resize border-2 border-[#171717] bg-[#ffdf38]"
                    />
                  </div>
                )}
              </div>
            </div>

            <div className="flex flex-wrap items-center justify-between gap-4">
              <div className="flex flex-wrap items-center gap-4 text-xs font-bold">
                <label className="flex items-center gap-2">
                  Width {Math.round(widthRatio * 100)}%
                  <input type="range" min={8} max={60} value={Math.round(widthRatio * 100)} onChange={(e) => setWidthRatio(Number(e.target.value) / 100)} className="w-24 accent-[#171717]" />
                </label>
                <label className="flex items-center gap-2">
                  Opacity {Math.round(opacity * 100)}%
                  <input type="range" min={20} max={100} value={Math.round(opacity * 100)} onChange={(e) => setOpacity(Number(e.target.value) / 100)} className="w-24 accent-[#171717]" />
                </label>
                <div className="flex items-center gap-1" role="group" aria-label="Signature rotation snap">
                  {[-15, 0, 15, 90].map((ang) => (
                    <button
                      key={ang}
                      type="button"
                      onClick={() => setPlaceRotation(ang)}
                      className={`font-mono-wp border border-[#171717] px-1.5 py-0.5 text-[10px] font-bold ${
                        placeRotation === ang ? 'bg-[#ffdf38]' : 'bg-white hover:bg-neutral-100'
                      }`}
                    >
                      {ang}°
                    </button>
                  ))}
                </div>
              </div>
              <button
                type="button"
                disabled={!sigDataUrl || exporting}
                onClick={() => void handleExportSignedPdf()}
                className="wp-btn wp-btn-lime"
              >
                {exporting ? 'Signing PDF…' : 'Download Signed PDF'}
              </button>
            </div>
          </div>
        ) : (
          <div className="border-2 border-dashed border-neutral-300 py-16 text-center text-sm text-neutral-500">
            Choose a PDF above to position your signature interactively.
          </div>
        )}
      </div>
    </div>
  );
}
