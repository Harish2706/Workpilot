import { useEffect, useRef, useState, type PointerEvent } from 'react';
import { formatBytes } from '../api/client';

type AspectPreset = 'free' | '1:1' | '4:5' | '16:9' | 'circle';

interface CropRect {
  x: number; // 0..1
  y: number; // 0..1
  w: number; // 0..1
  h: number; // 0..1
}

interface ImageVisualEditorProps {
  initialFile: File;
  onClose: () => void;
}

export function ImageVisualEditor({ initialFile, onClose }: ImageVisualEditorProps) {
  const [imgEl, setImgEl] = useState<HTMLImageElement | null>(null);
  const [crop, setCrop] = useState<CropRect>({ x: 0, y: 0, w: 1, h: 1 });
  const [preset, setPreset] = useState<AspectPreset>('free');
  const [rotation, setRotation] = useState(0);
  const [flipH, setFlipH] = useState(false);
  const [removeBg, setRemoveBg] = useState(false);
  const [bgTolerance, setBgTolerance] = useState(32);
  const [format, setFormat] = useState<'png' | 'jpg'>('png');
  const [quality, setQuality] = useState(88);
  const [dragState, setDragState] = useState<{
    mode: 'move' | 'se';
    startX: number;
    startY: number;
    orig: CropRect;
  } | null>(null);

  const stageRef = useRef<HTMLDivElement>(null);
  const previewCanvasRef = useRef<HTMLCanvasElement>(null);

  useEffect(() => {
    const url = URL.createObjectURL(initialFile);
    const img = new Image();
    img.onload = () => {
      setImgEl(img);
      setCrop({ x: 0, y: 0, w: 1, h: 1 });
      setRotation(0);
      setFlipH(false);
    };
    img.src = url;
    return () => URL.revokeObjectURL(url);
  }, [initialFile]);

  // Compute effective rotated dimensions
  const swapped = rotation % 180 !== 0;
  const effW = imgEl ? (swapped ? imgEl.naturalHeight : imgEl.naturalWidth) : 1;
  const effH = imgEl ? (swapped ? imgEl.naturalWidth : imgEl.naturalHeight) : 1;

  // Render full transformed source into preview canvas
  useEffect(() => {
    const canvas = previewCanvasRef.current;
    if (!canvas || !imgEl) return;
    canvas.width = effW;
    canvas.height = effH;
    const ctx = canvas.getContext('2d');
    if (!ctx) return;
    ctx.clearRect(0, 0, effW, effH);
    ctx.save();
    ctx.translate(effW / 2, effH / 2);
    ctx.rotate((rotation * Math.PI) / 180);
    if (flipH) ctx.scale(-1, 1);
    ctx.drawImage(imgEl, -imgEl.naturalWidth / 2, -imgEl.naturalHeight / 2);
    ctx.restore();

    if (removeBg) {
      const data = ctx.getImageData(0, 0, effW, effH);
      const px = data.data;
      const threshold = 255 - bgTolerance;
      for (let i = 0; i < px.length; i += 4) {
        if (px[i] >= threshold && px[i + 1] >= threshold && px[i + 2] >= threshold) {
          px[i + 3] = 0;
        }
      }
      ctx.putImageData(data, 0, 0);
    }
  }, [imgEl, effW, effH, rotation, flipH, removeBg, bgTolerance]);

  function applyPreset(next: AspectPreset) {
    setPreset(next);
    if (next === 'free') {
      setCrop({ x: 0, y: 0, w: 1, h: 1 });
      return;
    }
    const targetRatio =
      next === '1:1' || next === 'circle' ? 1 : next === '4:5' ? 4 / 5 : 16 / 9;
    const currentRatio = effW / effH;
    let w = 0.86;
    let h = 0.86;
    if (currentRatio > targetRatio) {
      w = Math.min(1, (h * effH * targetRatio) / effW);
    } else {
      h = Math.min(1, (w * effW) / (targetRatio * effH));
    }
    setCrop({ x: (1 - w) / 2, y: (1 - h) / 2, w, h });
  }

  function handlePointerDown(mode: 'move' | 'se', e: PointerEvent) {
    e.preventDefault();
    e.stopPropagation();
    (e.currentTarget as HTMLElement).setPointerCapture(e.pointerId);
    setDragState({ mode, startX: e.clientX, startY: e.clientY, orig: crop });
  }

  function handlePointerMove(e: PointerEvent) {
    if (!dragState || !stageRef.current) return;
    const rect = stageRef.current.getBoundingClientRect();
    const dx = (e.clientX - dragState.startX) / rect.width;
    const dy = (e.clientY - dragState.startY) / rect.height;

    if (dragState.mode === 'move') {
      const nx = Math.max(0, Math.min(1 - dragState.orig.w, dragState.orig.x + dx));
      const ny = Math.max(0, Math.min(1 - dragState.orig.h, dragState.orig.y + dy));
      setCrop({ ...dragState.orig, x: nx, y: ny });
    } else {
      let nw = Math.max(0.08, Math.min(1 - dragState.orig.x, dragState.orig.w + dx));
      let nh = Math.max(0.08, Math.min(1 - dragState.orig.y, dragState.orig.h + dy));
      if (preset !== 'free') {
        const targetRatio =
          preset === '1:1' || preset === 'circle' ? 1 : preset === '4:5' ? 4 / 5 : 16 / 9;
        nh = Math.max(0.08, Math.min(1 - dragState.orig.y, (nw * effW) / (targetRatio * effH)));
      }
      setCrop({ ...dragState.orig, w: nw, h: nh });
    }
  }

  function handleDownload() {
    const srcCanvas = previewCanvasRef.current;
    if (!srcCanvas) return;
    const sx = Math.round(crop.x * effW);
    const sy = Math.round(crop.y * effH);
    const sw = Math.max(1, Math.round(crop.w * effW));
    const sh = Math.max(1, Math.round(crop.h * effH));

    const out = document.createElement('canvas');
    out.width = sw;
    out.height = sh;
    const ctx = out.getContext('2d');
    if (!ctx) return;

    const usePng = format === 'png' || preset === 'circle' || removeBg;
    if (!usePng) {
      ctx.fillStyle = '#ffffff';
      ctx.fillRect(0, 0, sw, sh);
    }
    if (preset === 'circle') {
      ctx.beginPath();
      ctx.ellipse(sw / 2, sh / 2, sw / 2, sh / 2, 0, 0, Math.PI * 2);
      ctx.closePath();
      ctx.clip();
    }
    ctx.drawImage(srcCanvas, sx, sy, sw, sh, 0, 0, sw, sh);

    const mime = usePng ? 'image/png' : 'image/jpeg';
    const ext = usePng ? 'png' : 'jpg';
    const outName = initialFile.name.replace(/\.[^.]+$/, '') + `_edited.${ext}`;
    const url = out.toDataURL(mime, quality / 100);
    const a = document.createElement('a');
    a.href = url;
    a.download = outName;
    document.body.appendChild(a);
    a.click();
    a.remove();
  }

  const outPxW = Math.round(crop.w * effW);
  const outPxH = Math.round(crop.h * effH);

  return (
    <div className="space-y-5">
      {/* Header */}
      <div className="flex flex-wrap items-center justify-between gap-3 border-b-2 border-[#171717] pb-4">
        <div className="min-w-0">
          <h2 className="truncate text-xl font-bold">{initialFile.name}</h2>
          <p className="font-mono-wp mt-0.5 text-xs text-neutral-500">
            {effW}×{effH} → {outPxW}×{outPxH} px · {formatBytes(initialFile.size)}
          </p>
        </div>
        <div className="flex flex-wrap gap-2">
          <button
            type="button"
            onClick={() => {
              setCrop({ x: 0, y: 0, w: 1, h: 1 });
              setPreset('free');
              setRotation(0);
              setFlipH(false);
              setRemoveBg(false);
            }}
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

      <div className="grid gap-6 xl:grid-cols-[1fr_270px] xl:items-start">
        {/* Live Interactive Canvas */}
        <div
          className="flex min-h-[300px] min-w-0 items-center justify-center overflow-hidden border-2 border-[#171717] p-4"
          style={{
            backgroundImage:
              'linear-gradient(45deg, #f1efe4 25%, transparent 25%), linear-gradient(-45deg, #f1efe4 25%, transparent 25%), linear-gradient(45deg, transparent 75%, #f1efe4 75%), linear-gradient(-45deg, transparent 75%, #f1efe4 75%)',
            backgroundSize: '18px 18px',
            backgroundPosition: '0 0, 0 9px, 9px -9px, -9px 0',
          }}
        >
          <div
            ref={stageRef}
            onPointerMove={handlePointerMove}
            onPointerUp={() => setDragState(null)}
            className="relative inline-block max-h-[480px] max-w-full select-none"
          >
            <canvas
              ref={previewCanvasRef}
              className="block max-h-[480px] max-w-full"
            />
            {/* Interactive Crop Overlay */}
            <div
              onPointerDown={(e) => handlePointerDown('move', e)}
              className="absolute cursor-move border-[3px] border-[#ffdf38] shadow-[0_0_0_9999px_rgba(23,23,23,0.45)]"
              style={{
                left: `${crop.x * 100}%`,
                top: `${crop.y * 100}%`,
                width: `${crop.w * 100}%`,
                height: `${crop.h * 100}%`,
                borderRadius: preset === 'circle' ? '9999px' : '0px',
              }}
            >
              <button
                type="button"
                aria-label="Resize crop area"
                onPointerDown={(e) => handlePointerDown('se', e)}
                className="absolute -right-2 -bottom-2 h-4 w-4 cursor-nwse-resize border-2 border-[#171717] bg-[#ffdf38]"
              />
            </div>
          </div>
        </div>

        {/* Minimal side controls */}
        <div className="space-y-4 border-2 border-[#171717] bg-white p-4">
          <div>
            <p className="font-mono-wp mb-2 text-[11px] font-bold uppercase text-neutral-600">Crop</p>
            <div className="grid grid-cols-3 gap-1.5">
              {(['free', '1:1', '4:5', '16:9', 'circle'] as AspectPreset[]).map((p) => (
                <button
                  key={p}
                  type="button"
                  onClick={() => applyPreset(p)}
                  className={`border-2 border-[#171717] py-1 text-xs font-bold capitalize ${
                    preset === p ? 'bg-[#ffdf38]' : 'bg-white hover:bg-neutral-100'
                  }`}
                >
                  {p}
                </button>
              ))}
            </div>
          </div>

          <div className="flex gap-2 border-t border-neutral-200 pt-3">
            <button
              type="button"
              onClick={() => setRotation((r) => (r + 90) % 360)}
              className="flex-1 border-2 border-[#171717] bg-white py-1.5 text-xs font-bold hover:bg-neutral-100"
            >
              ↻ Rotate
            </button>
            <button
              type="button"
              onClick={() => setFlipH((f) => !f)}
              className={`flex-1 border-2 border-[#171717] py-1.5 text-xs font-bold ${
                flipH ? 'bg-[#ffdf38]' : 'bg-white hover:bg-neutral-100'
              }`}
            >
              ⇄ Flip
            </button>
          </div>

          <div className="space-y-2 border-t border-neutral-200 pt-3">
            <label className="flex items-center gap-2 text-xs font-bold">
              <input
                type="checkbox"
                checked={removeBg}
                onChange={(e) => setRemoveBg(e.target.checked)}
              />
              Remove white background
            </label>
            {removeBg && (
              <div>
                <div className="flex justify-between font-mono-wp text-[10px] text-neutral-600">
                  <span>Sensitivity</span>
                  <span>{bgTolerance}</span>
                </div>
                <input
                  type="range"
                  min={10}
                  max={80}
                  value={bgTolerance}
                  onChange={(e) => setBgTolerance(Number(e.target.value))}
                  className="w-full accent-[#171717]"
                />
              </div>
            )}
          </div>

          <div className="space-y-2 border-t border-neutral-200 pt-3">
            <div className="grid grid-cols-2 gap-1.5">
              {(['png', 'jpg'] as const).map((fmt) => (
                <button
                  key={fmt}
                  type="button"
                  onClick={() => setFormat(fmt)}
                  className={`border-2 border-[#171717] py-1 text-xs font-bold uppercase ${
                    format === fmt ? 'bg-[#171717] text-[#ffdf38]' : 'bg-white hover:bg-neutral-100'
                  }`}
                >
                  {fmt}
                </button>
              ))}
            </div>
            {format === 'jpg' && !removeBg && preset !== 'circle' && (
              <div>
                <div className="flex justify-between font-mono-wp text-[10px] text-neutral-600">
                  <span>Quality</span>
                  <span>{quality}%</span>
                </div>
                <input
                  type="range"
                  min={25}
                  max={100}
                  value={quality}
                  onChange={(e) => setQuality(Number(e.target.value))}
                  className="w-full accent-[#171717]"
                />
              </div>
            )}
          </div>

          <button type="button" onClick={handleDownload} className="wp-btn wp-btn-lime w-full">
            Download {format === 'jpg' && !removeBg && preset !== 'circle' ? 'JPG' : 'PNG'}
          </button>
        </div>
      </div>
    </div>
  );
}
