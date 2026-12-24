import { useState } from 'react';

export function GifMakerTool() {
  const [files, setFiles] = useState<File[]>([]);
  const [delayMs, setDelayMs] = useState(400);
  const [width, setWidth] = useState(480);
  const [gifUrl, setGifUrl] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);

  async function buildGif() {
    if (files.length < 2) {
      setError('Select at least 2 images to create a GIF.');
      return;
    }
    setError(null);
    setBusy(true);
    try {
      const { GIFEncoder, quantize, applyPalette } = await import('gifenc');
      const imgs: HTMLImageElement[] = [];
      for (const f of files) {
        const url = URL.createObjectURL(f);
        const img = new Image();
        await new Promise<void>((res, rej) => {
          img.onload = () => res();
          img.onerror = () => rej(new Error(`Could not read ${f.name}`));
          img.src = url;
        });
        URL.revokeObjectURL(url);
        imgs.push(img);
      }

      const targetW = Math.max(64, Math.min(1080, width));
      const aspect = imgs[0].naturalHeight / Math.max(1, imgs[0].naturalWidth);
      const targetH = Math.max(64, Math.round(targetW * aspect));
      const canvas = document.createElement('canvas');
      canvas.width = targetW;
      canvas.height = targetH;
      const ctx = canvas.getContext('2d');
      if (!ctx) throw new Error('Canvas unavailable');

      const encoder = GIFEncoder();
      for (const img of imgs) {
        ctx.fillStyle = '#ffffff';
        ctx.fillRect(0, 0, targetW, targetH);
        const scale = Math.min(targetW / img.naturalWidth, targetH / img.naturalHeight);
        const dw = img.naturalWidth * scale;
        const dh = img.naturalHeight * scale;
        ctx.drawImage(img, (targetW - dw) / 2, (targetH - dh) / 2, dw, dh);
        const rgba = ctx.getImageData(0, 0, targetW, targetH).data;
        const palette = quantize(rgba, 256);
        const index = applyPalette(rgba, palette);
        encoder.writeFrame(index, targetW, targetH, { palette, delay: delayMs });
      }
      encoder.finish();
      const bytes = encoder.bytes();
      const blob = new Blob([bytes], { type: 'image/gif' });
      if (gifUrl) URL.revokeObjectURL(gifUrl);
      setGifUrl(URL.createObjectURL(blob));
    } catch (err) {
      setError(err instanceof Error ? err.message : 'GIF creation failed.');
    } finally {
      setBusy(false);
    }
  }

  return (
    <div className="space-y-3">
      <input
        type="file"
        multiple
        accept="image/png,image/jpeg,image/webp"
        onChange={(e) => {
          setFiles(e.target.files ? Array.from(e.target.files) : []);
          setGifUrl(null);
        }}
        className="wp-input text-xs"
      />
      <p className="font-mono-wp text-[11px] text-neutral-600">
        {files.length} frame{files.length === 1 ? '' : 's'} selected
      </p>
      <div className="grid grid-cols-2 gap-3">
        <div>
          <label className="block text-xs font-bold">Frame delay (ms)</label>
          <input type="number" min={50} max={5000} value={delayMs} onChange={(e) => setDelayMs(Number(e.target.value))} className="wp-input mt-1 py-1.5 text-sm" />
        </div>
        <div>
          <label className="block text-xs font-bold">Width (px)</label>
          <input type="number" min={64} max={1080} value={width} onChange={(e) => setWidth(Number(e.target.value))} className="wp-input mt-1 py-1.5 text-sm" />
        </div>
      </div>
      {error && <p className="text-xs font-bold text-red-700">{error}</p>}
      <button type="button" disabled={busy || files.length < 2} onClick={() => void buildGif()} className="wp-btn wp-btn-primary w-full">
        {busy ? 'Encoding GIF…' : 'Create Animated GIF'}
      </button>
      {gifUrl && (
        <div className="space-y-3 border-2 border-[#171717] bg-[#fffdf5] p-3 text-center">
          <img src={gifUrl} alt="Generated GIF" className="mx-auto max-h-56 border-2 border-[#171717]" />
          <a href={gifUrl} download="workpilot.gif" className="wp-btn wp-btn-lime py-1.5 text-xs">
            Download GIF
          </a>
        </div>
      )}
    </div>
  );
}

export function FlipImageTool() {
  const [url, setUrl] = useState<string | null>(null);
  const [file, setFile] = useState<File | null>(null);

  async function run(axis: 'h' | 'v') {
    if (!file) return;
    const img = new Image();
    const src = URL.createObjectURL(file);
    await new Promise<void>((r) => { img.onload = () => r(); img.src = src; });
    URL.revokeObjectURL(src);
    const c = document.createElement('canvas');
    c.width = img.naturalWidth;
    c.height = img.naturalHeight;
    const ctx = c.getContext('2d')!;
    ctx.translate(axis === 'h' ? c.width : 0, axis === 'v' ? c.height : 0);
    ctx.scale(axis === 'h' ? -1 : 1, axis === 'v' ? -1 : 1);
    ctx.drawImage(img, 0, 0);
    setUrl(c.toDataURL('image/png'));
  }

  return (
    <div className="space-y-3">
      <input type="file" accept="image/*" onChange={(e) => { setFile(e.target.files?.[0] ?? null); setUrl(null); }} className="wp-input text-xs" />
      <div className="grid grid-cols-2 gap-2">
        <button type="button" disabled={!file} onClick={() => void run('h')} className="wp-btn wp-btn-secondary py-2 text-xs">Flip Horizontal</button>
        <button type="button" disabled={!file} onClick={() => void run('v')} className="wp-btn wp-btn-secondary py-2 text-xs">Flip Vertical</button>
      </div>
      {url && (
        <div className="space-y-2 text-center">
          <img src={url} alt="Flipped" className="mx-auto max-h-48 border border-neutral-300" />
          <a href={url} download="flipped.png" className="wp-btn wp-btn-lime py-1.5 text-xs">Download PNG</a>
        </div>
      )}
    </div>
  );
}

export function RoundedCornersTool() {
  const [file, setFile] = useState<File | null>(null);
  const [radius, setRadius] = useState(32);
  const [outUrl, setOutUrl] = useState<string | null>(null);

  async function render() {
    if (!file) return;
    const img = new Image();
    const src = URL.createObjectURL(file);
    await new Promise<void>((r) => { img.onload = () => r(); img.src = src; });
    URL.revokeObjectURL(src);
    const w = img.naturalWidth;
    const h = img.naturalHeight;
    const c = document.createElement('canvas');
    c.width = w; c.height = h;
    const ctx = c.getContext('2d')!;
    const r = Math.min(radius, w / 2, h / 2);
    ctx.beginPath();
    ctx.roundRect(0, 0, w, h, r);
    ctx.clip();
    ctx.drawImage(img, 0, 0);
    setOutUrl(c.toDataURL('image/png'));
  }

  return (
    <div className="space-y-3">
      <input type="file" accept="image/*" onChange={(e) => { setFile(e.target.files?.[0] ?? null); setOutUrl(null); }} className="wp-input text-xs" />
      <div>
        <div className="flex justify-between text-xs font-bold"><span>Corner radius</span><span>{radius} px</span></div>
        <input type="range" min={8} max={200} value={radius} onChange={(e) => setRadius(Number(e.target.value))} className="w-full accent-[#171717]" />
      </div>
      <button type="button" disabled={!file} onClick={() => void render()} className="wp-btn wp-btn-primary w-full">Apply Corners</button>
      {outUrl && (
        <div className="space-y-2 text-center">
          <img src={outUrl} alt="Rounded" className="mx-auto max-h-48" />
          <a href={outUrl} download="rounded.png" className="wp-btn wp-btn-lime py-1.5 text-xs">Download PNG</a>
        </div>
      )}
    </div>
  );
}

export function ScreenshotFrameTool() {
  const [file, setFile] = useState<File | null>(null);
  const [pad, setPad] = useState(48);
  const [bg, setBg] = useState('#ffdf38');
  const [outUrl, setOutUrl] = useState<string | null>(null);

  async function render() {
    if (!file) return;
    const img = new Image();
    const src = URL.createObjectURL(file);
    await new Promise<void>((r) => { img.onload = () => r(); img.src = src; });
    URL.revokeObjectURL(src);
    const w = img.naturalWidth + pad * 2;
    const h = img.naturalHeight + pad * 2;
    const c = document.createElement('canvas');
    c.width = w; c.height = h;
    const ctx = c.getContext('2d')!;
    ctx.fillStyle = bg;
    ctx.fillRect(0, 0, w, h);
    ctx.shadowColor = 'rgba(0,0,0,0.28)';
    ctx.shadowBlur = 24;
    ctx.shadowOffsetY = 12;
    ctx.fillStyle = '#ffffff';
    ctx.beginPath();
    ctx.roundRect(pad, pad, img.naturalWidth, img.naturalHeight, 14);
    ctx.fill();
    ctx.shadowColor = 'transparent';
    ctx.save();
    ctx.beginPath();
    ctx.roundRect(pad, pad, img.naturalWidth, img.naturalHeight, 14);
    ctx.clip();
    ctx.drawImage(img, pad, pad);
    ctx.restore();
    setOutUrl(c.toDataURL('image/png'));
  }

  return (
    <div className="space-y-3">
      <input type="file" accept="image/*" onChange={(e) => { setFile(e.target.files?.[0] ?? null); setOutUrl(null); }} className="wp-input text-xs" />
      <div className="flex items-center gap-3">
        <input type="color" value={bg} onChange={(e) => setBg(e.target.value)} className="h-9 w-12 border-2 border-[#171717]" />
        <input type="range" min={16} max={120} value={pad} onChange={(e) => setPad(Number(e.target.value))} className="flex-1 accent-[#171717]" />
        <span className="font-mono-wp text-xs font-bold">{pad}px</span>
      </div>
      <button type="button" disabled={!file} onClick={() => void render()} className="wp-btn wp-btn-primary w-full">Create Frame</button>
      {outUrl && (
        <div className="space-y-2 text-center">
          <img src={outUrl} alt="Framed" className="mx-auto max-h-52 border border-neutral-300" />
          <a href={outUrl} download="framed-screenshot.png" className="wp-btn wp-btn-lime py-1.5 text-xs">Download PNG</a>
        </div>
      )}
    </div>
  );
}

export function FaviconGeneratorTool() {
  const [file, setFile] = useState<File | null>(null);
  const [items, setItems] = useState<{ size: number; url: string }[]>([]);

  async function build() {
    if (!file) return;
    const img = new Image();
    const src = URL.createObjectURL(file);
    await new Promise<void>((r) => { img.onload = () => r(); img.src = src; });
    URL.revokeObjectURL(src);
    const sizes = [16, 32, 64, 180, 512];
    const generated = sizes.map((size) => {
      const c = document.createElement('canvas');
      c.width = size; c.height = size;
      const ctx = c.getContext('2d')!;
      ctx.drawImage(img, 0, 0, size, size);
      return { size, url: c.toDataURL('image/png') };
    });
    setItems(generated);
  }

  return (
    <div className="space-y-3">
      <input type="file" accept="image/*" onChange={(e) => { setFile(e.target.files?.[0] ?? null); setItems([]); }} className="wp-input text-xs" />
      <button type="button" disabled={!file} onClick={() => void build()} className="wp-btn wp-btn-primary w-full">Generate Favicons</button>
      {items.length > 0 && (
        <div className="flex flex-wrap gap-2">
          {items.map((it) => (
            <a key={it.size} href={it.url} download={`favicon-${it.size}x${it.size}.png`} className="border-2 border-[#171717] bg-white px-2.5 py-1.5 text-xs font-bold hover:bg-[#ceff75]">
              {it.size}×{it.size} ↓
            </a>
          ))}
        </div>
      )}
    </div>
  );
}

export function JsonFormatterTool() {
  const [raw, setRaw] = useState('');
  const [out, setOut] = useState('');
  const [err, setErr] = useState<string | null>(null);

  function fmt(spaces: number) {
    setErr(null);
    try {
      setOut(JSON.stringify(JSON.parse(raw), null, spaces));
    } catch (e) {
      setErr(e instanceof Error ? e.message : 'Invalid JSON');
    }
  }

  return (
    <div className="space-y-3">
      <textarea rows={5} value={raw} onChange={(e) => setRaw(e.target.value)} placeholder='{"hello":"world"}' className="wp-input font-mono-wp text-xs" />
      <div className="grid grid-cols-2 gap-2">
        <button type="button" onClick={() => fmt(2)} className="wp-btn wp-btn-primary py-2 text-xs">Beautify</button>
        <button type="button" onClick={() => fmt(0)} className="wp-btn wp-btn-secondary py-2 text-xs">Minify</button>
      </div>
      {err && <p className="text-xs font-bold text-red-700">{err}</p>}
      {out && (
        <div className="space-y-2">
          <pre className="font-mono-wp max-h-48 overflow-auto border-2 border-[#171717] bg-[#fffdf5] p-3 text-xs">{out}</pre>
          <button type="button" onClick={() => void navigator.clipboard.writeText(out)} className="wp-btn wp-btn-lime py-1.5 text-xs">Copy JSON</button>
        </div>
      )}
    </div>
  );
}

export function DiffCheckerTool() {
  const [a, setA] = useState('');
  const [b, setB] = useState('');
  const la = a.split('\n');
  const lb = b.split('\n');
  const max = Math.max(la.length, lb.length);
  const rows = Array.from({ length: max }, (_, i) => ({
    line: i + 1,
    a: la[i] ?? '',
    b: lb[i] ?? '',
    diff: (la[i] ?? '') !== (lb[i] ?? ''),
  }));

  return (
    <div className="space-y-3">
      <div className="grid grid-cols-2 gap-2">
        <textarea rows={4} value={a} onChange={(e) => setA(e.target.value)} placeholder="Original text" className="wp-input font-mono-wp text-xs" />
        <textarea rows={4} value={b} onChange={(e) => setB(e.target.value)} placeholder="Changed text" className="wp-input font-mono-wp text-xs" />
      </div>
      {(a || b) && (
        <div className="max-h-48 overflow-auto border-2 border-[#171717] bg-white font-mono-wp text-[11px]">
          {rows.filter((r) => r.diff).length === 0 ? (
            <p className="p-3 font-bold text-green-800">Both texts match identically.</p>
          ) : (
            rows.filter((r) => r.diff).map((r) => (
              <div key={r.line} className="border-b border-neutral-200 px-3 py-1.5">
                <p className="text-red-700">- L{r.line}: {r.a}</p>
                <p className="text-green-800">+ L{r.line}: {r.b}</p>
              </div>
            ))
          )}
        </div>
      )}
    </div>
  );
}

export function CaseConverterTool() {
  const [text, setText] = useState('');
  const toTitle = (s: string) => s.replace(/\w\S*/g, (w) => w[0].toUpperCase() + w.slice(1).toLowerCase());
  const toSnake = (s: string) => s.trim().toLowerCase().replace(/[^a-z0-9]+/g, '_').replace(/^_+|_+$/g, '');
  const toCamel = (s: string) =>
    s.trim().toLowerCase().replace(/[^a-z0-9]+(.)/g, (_, ch: string) => ch.toUpperCase());

  return (
    <div className="space-y-3">
      <textarea rows={4} value={text} onChange={(e) => setText(e.target.value)} placeholder="Paste text to convert..." className="wp-input text-sm" />
      <div className="grid grid-cols-2 gap-2">
        <button type="button" onClick={() => setText((t) => t.toUpperCase())} className="border-2 border-[#171717] bg-white py-1.5 text-xs font-bold hover:bg-[#ffdf38]">UPPERCASE</button>
        <button type="button" onClick={() => setText((t) => t.toLowerCase())} className="border-2 border-[#171717] bg-white py-1.5 text-xs font-bold hover:bg-[#ffdf38]">lowercase</button>
        <button type="button" onClick={() => setText(toTitle)} className="border-2 border-[#171717] bg-white py-1.5 text-xs font-bold hover:bg-[#ffdf38]">Title Case</button>
        <button type="button" onClick={() => setText(toSnake)} className="border-2 border-[#171717] bg-white py-1.5 text-xs font-bold hover:bg-[#ffdf38]">snake_case</button>
        <button type="button" onClick={() => setText(toCamel)} className="border-2 border-[#171717] bg-white py-1.5 text-xs font-bold hover:bg-[#ffdf38]">camelCase</button>
        <button type="button" onClick={() => void navigator.clipboard.writeText(text)} className="border-2 border-[#171717] bg-[#ceff75] py-1.5 text-xs font-bold">Copy</button>
      </div>
    </div>
  );
}

export function TextCleanerTool() {
  const [text, setText] = useState('');
  function clean(mode: 'spaces' | 'lines' | 'dupes') {
    if (mode === 'spaces') setText((t) => t.split('\n').map((l) => l.trim().replace(/\s+/g, ' ')).join('\n'));
    if (mode === 'lines') setText((t) => t.split('\n').filter((l) => l.trim().length > 0).join('\n'));
    if (mode === 'dupes') setText((t) => Array.from(new Set(t.split('\n'))).join('\n'));
  }

  return (
    <div className="space-y-3">
      <textarea rows={5} value={text} onChange={(e) => setText(e.target.value)} placeholder="Paste messy text here..." className="wp-input text-sm" />
      <div className="grid grid-cols-3 gap-2">
        <button type="button" onClick={() => clean('spaces')} className="border-2 border-[#171717] bg-white py-1.5 text-xs font-bold hover:bg-[#ffdf38]">Trim Spaces</button>
        <button type="button" onClick={() => clean('lines')} className="border-2 border-[#171717] bg-white py-1.5 text-xs font-bold hover:bg-[#ffdf38]">Drop Blanks</button>
        <button type="button" onClick={() => clean('dupes')} className="border-2 border-[#171717] bg-white py-1.5 text-xs font-bold hover:bg-[#ffdf38]">Unique Lines</button>
      </div>
    </div>
  );
}

export function WordCounterTool() {
  const [text, setText] = useState('');
  const words = text.trim() ? text.trim().split(/\s+/).length : 0;
  const chars = text.length;
  const lines = text ? text.split('\n').length : 0;
  const readMin = Math.max(1, Math.ceil(words / 200));

  return (
    <div className="space-y-3">
      <textarea rows={5} value={text} onChange={(e) => setText(e.target.value)} placeholder="Paste or type text..." className="wp-input text-sm" />
      <div className="grid grid-cols-4 gap-2 text-center">
        {[['Words', words], ['Chars', chars], ['Lines', lines], ['Min Read', words ? readMin : 0]].map(([k, v]) => (
          <div key={String(k)} className="border-2 border-[#171717] bg-[#fffdf5] py-2">
            <p className="text-lg font-bold">{v}</p>
            <p className="font-mono-wp text-[10px] uppercase text-neutral-500">{k}</p>
          </div>
        ))}
      </div>
    </div>
  );
}

export function PasswordGeneratorTool() {
  const [length, setLength] = useState(18);
  const [symbols, setSymbols] = useState(true);
  const [password, setPassword] = useState('');

  function generate() {
    const base = 'abcdefghijkmnopqrstuvwxyzABCDEFGHJKLMNPQRSTUVWXYZ23456789';
    const chars = symbols ? base + '!@#$%^&*-_=+' : base;
    const arr = new Uint32Array(length);
    crypto.getRandomValues(arr);
    setPassword(Array.from(arr, (x) => chars[x % chars.length]).join(''));
  }

  return (
    <div className="space-y-3">
      <div className="flex items-center justify-between text-xs font-bold">
        <span>Length: {length}</span>
        <label className="flex items-center gap-1.5">
          <input type="checkbox" checked={symbols} onChange={(e) => setSymbols(e.target.checked)} /> Symbols
        </label>
      </div>
      <input type="range" min={8} max={48} value={length} onChange={(e) => setLength(Number(e.target.value))} className="w-full accent-[#171717]" />
      <button type="button" onClick={generate} className="wp-btn wp-btn-primary w-full">Generate Password</button>
      {password && (
        <div className="flex items-center justify-between gap-2 border-2 border-[#171717] bg-[#ceff75] p-3 font-mono-wp text-sm font-bold">
          <span className="break-all">{password}</span>
          <button type="button" onClick={() => void navigator.clipboard.writeText(password)} className="shrink-0 border-2 border-[#171717] bg-white px-2 py-1 text-[10px]">
            Copy
          </button>
        </div>
      )}
    </div>
  );
}
