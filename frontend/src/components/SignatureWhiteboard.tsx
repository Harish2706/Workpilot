import { useCallback, useEffect, useRef, useState, type PointerEvent } from 'react';

interface Point {
  x: number;
  y: number;
  pressure: number;
}

interface Stroke {
  points: Point[];
  color: string;
  weight: number;
}

const INK_COLORS = [
  { id: 'black', label: 'Ink Black', hex: '#171717' },
  { id: 'navy', label: 'Navy Blue', hex: '#1e3a8a' },
  { id: 'slate', label: 'Slate', hex: '#475569' },
] as const;

const TYPE_FONTS = [
  { id: 'cursive', label: 'Script', css: 'italic 54px "Brush Script MT", "Segoe Script", "Lucida Handwriting", cursive' },
  { id: 'serif', label: 'Classic', css: 'italic 48px Georgia, "Times New Roman", serif' },
  { id: 'modern', label: 'Modern', css: '600 italic 44px "Space Grotesk", system-ui, sans-serif' },
] as const;

export type WhiteboardMode = 'draw' | 'type';

interface SignatureWhiteboardProps {
  mode: WhiteboardMode;
  onExportPng: (dataUrl: string) => void;
  onSaveLocal?: (dataUrl: string) => void;
}

function autoTrimCanvas(src: HTMLCanvasElement, pad = 12): string {
  const ctx = src.getContext('2d', { willReadFrequently: true });
  if (!ctx) return src.toDataURL('image/png');
  const { width, height } = src;
  const data = ctx.getImageData(0, 0, width, height).data;

  let minX = width;
  let minY = height;
  let maxX = -1;
  let maxY = -1;

  for (let y = 0; y < height; y++) {
    for (let x = 0; x < width; x++) {
      if (data[(y * width + x) * 4 + 3] > 16) {
        if (x < minX) minX = x;
        if (y < minY) minY = y;
        if (x > maxX) maxX = x;
        if (y > maxY) maxY = y;
      }
    }
  }

  if (maxX < minX || maxY < minY) return '';
  const sx = Math.max(0, minX - pad);
  const sy = Math.max(0, minY - pad);
  const sw = Math.min(width - sx, maxX - minX + 1 + pad * 2);
  const sh = Math.min(height - sy, maxY - minY + 1 + pad * 2);

  const trimmed = document.createElement('canvas');
  trimmed.width = Math.max(1, sw);
  trimmed.height = Math.max(1, sh);
  const tCtx = trimmed.getContext('2d');
  if (!tCtx) return src.toDataURL('image/png');
  tCtx.drawImage(src, sx, sy, sw, sh, 0, 0, sw, sh);
  return trimmed.toDataURL('image/png');
}

export function SignatureWhiteboard({
  mode,
  onExportPng,
  onSaveLocal,
}: SignatureWhiteboardProps) {
  const canvasRef = useRef<HTMLCanvasElement>(null);
  const drawingRef = useRef(false);
  const activeStrokeRef = useRef<Stroke | null>(null);

  const [strokes, setStrokes] = useState<Stroke[]>([]);
  const [redoStack, setRedoStack] = useState<Stroke[]>([]);
  const [color, setColor] = useState<string>(INK_COLORS[0].hex);
  const [weight, setWeight] = useState<number>(3);
  const [showBaseline, setShowBaseline] = useState(true);
  const [autoTrim, setAutoTrim] = useState(true);

  // Type mode state
  const [typedText, setTypedText] = useState('');
  const [fontId, setFontId] = useState<(typeof TYPE_FONTS)[number]['id']>('cursive');

  const drawStrokesToCanvas = useCallback(
    (includeBaseline: boolean) => {
      const canvas = canvasRef.current;
      if (!canvas) return;
      const dpr = Math.max(1, Math.min(3, window.devicePixelRatio || 1));
      const rect = canvas.getBoundingClientRect();
      const targetW = Math.max(300, Math.round(rect.width * dpr));
      const targetH = Math.max(160, Math.round(rect.height * dpr));
      if (canvas.width !== targetW || canvas.height !== targetH) {
        canvas.width = targetW;
        canvas.height = targetH;
      }

      const ctx = canvas.getContext('2d');
      if (!ctx) return;
      ctx.setTransform(1, 0, 0, 1, 0, 0);
      ctx.clearRect(0, 0, canvas.width, canvas.height);
      ctx.scale(dpr, dpr);

      const cssW = rect.width || 340;
      const cssH = rect.height || 180;

      if (includeBaseline) {
        const y = cssH * 0.72;
        ctx.save();
        ctx.strokeStyle = '#cbd5e1';
        ctx.lineWidth = 1.25;
        ctx.setLineDash([5, 5]);
        ctx.beginPath();
        ctx.moveTo(16, y);
        ctx.lineTo(cssW - 16, y);
        ctx.stroke();
        ctx.restore();
      }

      const list = activeStrokeRef.current ? [...strokes, activeStrokeRef.current] : strokes;
      for (const stroke of list) {
        if (stroke.points.length === 0) continue;
        ctx.save();
        ctx.lineCap = 'round';
        ctx.lineJoin = 'round';
        ctx.strokeStyle = stroke.color;
        ctx.fillStyle = stroke.color;

        if (stroke.points.length === 1) {
          const p = stroke.points[0];
          const r = Math.max(1, (stroke.weight * (0.65 + p.pressure * 0.75)) / 2);
          ctx.beginPath();
          ctx.arc(p.x, p.y, r, 0, Math.PI * 2);
          ctx.fill();
          ctx.restore();
          continue;
        }

        // Quadratic curve smoothing with pressure-sensitive stroke width
        for (let i = 1; i < stroke.points.length; i++) {
          const prev = stroke.points[i - 1];
          const curr = stroke.points[i];
          const midX = (prev.x + curr.x) / 2;
          const midY = (prev.y + curr.y) / 2;
          const p = (prev.pressure + curr.pressure) / 2;
          ctx.lineWidth = Math.max(0.9, stroke.weight * (0.55 + p * 0.9));
          ctx.beginPath();
          ctx.moveTo(prev.x, prev.y);
          ctx.quadraticCurveTo(prev.x, prev.y, midX, midY);
          ctx.lineTo(curr.x, curr.y);
          ctx.stroke();
        }
        ctx.restore();
      }
    },
    [strokes],
  );

  useEffect(() => {
    if (mode === 'draw') {
      drawStrokesToCanvas(showBaseline);
    }
  }, [mode, strokes, showBaseline, drawStrokesToCanvas]);

  // Keyboard undo/redo while inside whiteboard
  useEffect(() => {
    if (mode !== 'draw') return;
    const onKey = (e: KeyboardEvent) => {
      if (!(e.ctrlKey || e.metaKey) || e.key.toLowerCase() !== 'z') return;
      const target = e.target as HTMLElement | null;
      if (target && (target.tagName === 'INPUT' || target.tagName === 'TEXTAREA')) return;
      if (e.shiftKey) {
        if (redoStack.length === 0) return;
        e.preventDefault();
        const next = redoStack[redoStack.length - 1];
        setRedoStack((r) => r.slice(0, -1));
        setStrokes((s) => [...s, next]);
      } else {
        if (strokes.length === 0) return;
        e.preventDefault();
        const last = strokes[strokes.length - 1];
        setStrokes((s) => s.slice(0, -1));
        setRedoStack((r) => [...r, last]);
      }
    };
    window.addEventListener('keydown', onKey);
    return () => window.removeEventListener('keydown', onKey);
  }, [mode, strokes, redoStack]);

  function getPoint(e: PointerEvent<HTMLCanvasElement>): Point {
    const rect = e.currentTarget.getBoundingClientRect();
    // Use real stylus pressure when available; fall back smoothly for mouse/touch.
    const rawPressure = e.pressure && e.pressure > 0 ? e.pressure : 0.5;
    return {
      x: e.clientX - rect.left,
      y: e.clientY - rect.top,
      pressure: Math.max(0.15, Math.min(1, rawPressure)),
    };
  }

  function onPointerDown(e: PointerEvent<HTMLCanvasElement>) {
    e.preventDefault();
    e.currentTarget.setPointerCapture(e.pointerId);
    drawingRef.current = true;
    activeStrokeRef.current = {
      points: [getPoint(e)],
      color,
      weight,
    };
    drawStrokesToCanvas(showBaseline);
  }

  function onPointerMove(e: PointerEvent<HTMLCanvasElement>) {
    if (!drawingRef.current || !activeStrokeRef.current) return;
    e.preventDefault();
    activeStrokeRef.current.points.push(getPoint(e));
    drawStrokesToCanvas(showBaseline);
  }

  function finishStroke() {
    if (!drawingRef.current || !activeStrokeRef.current) return;
    const done = activeStrokeRef.current;
    drawingRef.current = false;
    activeStrokeRef.current = null;
    setRedoStack([]);
    setStrokes((prev) => [...prev, done]);
  }

  function handleUndo() {
    if (strokes.length === 0) return;
    const last = strokes[strokes.length - 1];
    setStrokes((prev) => prev.slice(0, -1));
    setRedoStack((prev) => [...prev, last]);
  }

  function handleRedo() {
    if (redoStack.length === 0) return;
    const next = redoStack[redoStack.length - 1];
    setRedoStack((prev) => prev.slice(0, -1));
    setStrokes((prev) => [...prev, next]);
  }

  function handleClear() {
    setStrokes([]);
    setRedoStack([]);
    activeStrokeRef.current = null;
  }

  function buildExportPng(): string {
    if (mode === 'type') {
      const text = typedText.trim();
      if (!text) return '';
      const font = TYPE_FONTS.find((f) => f.id === fontId) ?? TYPE_FONTS[0];
      const off = document.createElement('canvas');
      off.width = 900;
      off.height = 240;
      const ctx = off.getContext('2d');
      if (!ctx) return '';
      ctx.clearRect(0, 0, off.width, off.height);
      ctx.fillStyle = color;
      ctx.font = font.css;
      ctx.textBaseline = 'middle';
      ctx.textAlign = 'center';
      ctx.fillText(text, off.width / 2, off.height / 2);
      return autoTrim ? autoTrimCanvas(off, 14) : off.toDataURL('image/png');
    }

    if (strokes.length === 0) return '';
    // Re-render without guide baseline onto a clean transparent export canvas
    drawStrokesToCanvas(false);
    const canvas = canvasRef.current;
    const dataUrl = canvas ? (autoTrim ? autoTrimCanvas(canvas, 12) : canvas.toDataURL('image/png')) : '';
    drawStrokesToCanvas(showBaseline);
    return dataUrl;
  }

  const canExport = mode === 'draw' ? strokes.length > 0 : typedText.trim().length > 0;

  return (
    <div className="space-y-3">
      {mode === 'draw' ? (
        <>
          <div className="relative overflow-hidden border-2 border-[#171717] bg-white">
            <canvas
              ref={canvasRef}
              onPointerDown={onPointerDown}
              onPointerMove={onPointerMove}
              onPointerUp={finishStroke}
              onPointerCancel={finishStroke}
              aria-label="Signature drawing whiteboard"
              className="block h-44 w-full cursor-crosshair touch-none bg-white"
            />
            {strokes.length === 0 && (
              <span className="font-mono-wp pointer-events-none absolute inset-x-0 bottom-3 text-center text-[10px] text-neutral-400">
                Draw with mouse, stylus, or finger
              </span>
            )}
          </div>

          <div className="flex flex-wrap items-center justify-between gap-2">
            <div className="flex items-center gap-1">
              <button
                type="button"
                disabled={strokes.length === 0}
                onClick={handleUndo}
                aria-label="Undo last stroke"
                className="font-mono-wp border border-[#171717] bg-white px-2 py-1 text-[10px] font-bold hover:bg-[#ffdf38] disabled:opacity-40"
              >
                ↶ Undo
              </button>
              <button
                type="button"
                disabled={redoStack.length === 0}
                onClick={handleRedo}
                aria-label="Redo stroke"
                className="font-mono-wp border border-[#171717] bg-white px-2 py-1 text-[10px] font-bold hover:bg-[#ffdf38] disabled:opacity-40"
              >
                ↷ Redo
              </button>
              <button
                type="button"
                disabled={strokes.length === 0}
                onClick={handleClear}
                aria-label="Clear whiteboard"
                className="font-mono-wp border border-[#171717] bg-white px-2 py-1 text-[10px] font-bold hover:bg-[#ff8d63] disabled:opacity-40"
              >
                Clear
              </button>
            </div>

            <label className="inline-flex cursor-pointer items-center gap-1.5 text-[10px] font-bold">
              <input
                type="checkbox"
                checked={showBaseline}
                onChange={(e) => setShowBaseline(e.target.checked)}
                className="h-3.5 w-3.5 accent-[#171717]"
              />
              Guide line
            </label>
          </div>
        </>
      ) : (
        <div className="space-y-2.5">
          <input
            type="text"
            value={typedText}
            onChange={(e) => setTypedText(e.target.value)}
            placeholder="Type your full name…"
            aria-label="Typed signature text"
            className="wp-input text-sm"
          />
          <div className="grid grid-cols-3 gap-1.5">
            {TYPE_FONTS.map((f) => (
              <button
                key={f.id}
                type="button"
                onClick={() => setFontId(f.id)}
                className={`border-2 border-[#171717] px-2 py-2 text-center transition ${
                  fontId === f.id ? 'bg-[#ffdf38]' : 'bg-white hover:bg-neutral-100'
                }`}
              >
                <span className="block truncate text-sm italic" style={{ color }}>
                  {typedText.trim() || 'Sign'}
                </span>
                <span className="font-mono-wp block text-[9px] font-bold uppercase text-neutral-600">
                  {f.label}
                </span>
              </button>
            ))}
          </div>
        </div>
      )}

      {/* Shared Ink Color + Weight + Auto-trim */}
      <div className="flex flex-wrap items-center justify-between gap-2 border-t border-neutral-200 pt-2.5">
        <div className="flex items-center gap-1.5" role="group" aria-label="Stroke ink color">
          {INK_COLORS.map((c) => (
            <button
              key={c.id}
              type="button"
              title={c.label}
              aria-label={c.label}
              onClick={() => setColor(c.hex)}
              className={`h-6 w-6 rounded-full border-2 transition ${
                color === c.hex ? 'border-[#ffdf38] ring-2 ring-[#171717]' : 'border-[#171717]'
              }`}
              style={{ backgroundColor: c.hex }}
            />
          ))}
        </div>

        {mode === 'draw' && (
          <label className="flex items-center gap-1.5 text-[10px] font-bold">
            <span>Weight</span>
            <input
              type="range"
              min={1.5}
              max={6.5}
              step={0.5}
              value={weight}
              onChange={(e) => setWeight(Number(e.target.value))}
              className="w-20 accent-[#171717]"
            />
          </label>
        )}

        <label className="inline-flex cursor-pointer items-center gap-1.5 text-[10px] font-bold">
          <input
            type="checkbox"
            checked={autoTrim}
            onChange={(e) => setAutoTrim(e.target.checked)}
            className="h-3.5 w-3.5 accent-[#171717]"
          />
          Auto-trim
        </label>
      </div>

      <div className="flex flex-wrap gap-2">
        <button
          type="button"
          disabled={!canExport}
          onClick={() => {
            const url = buildExportPng();
            if (url) onExportPng(url);
          }}
          className="wp-btn wp-btn-primary flex-1 py-2 text-xs disabled:opacity-40"
        >
          Use This Signature
        </button>
        {onSaveLocal && (
          <button
            type="button"
            disabled={!canExport}
            onClick={() => {
              const url = buildExportPng();
              if (url) onSaveLocal(url);
            }}
            className="font-mono-wp border-2 border-[#171717] bg-white px-2.5 py-2 text-[10px] font-bold hover:bg-[#ceff75] disabled:opacity-40"
          >
            Save Locally
          </button>
        )}
      </div>
    </div>
  );
}
