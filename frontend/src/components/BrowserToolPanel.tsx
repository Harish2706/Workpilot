import { useState } from 'react';
import { formatBytes } from '../api/client';
import {
  CaseConverterTool,
  DiffCheckerTool,
  FaviconGeneratorTool,
  FlipImageTool,
  GifMakerTool,
  JsonFormatterTool,
  PasswordGeneratorTool,
  RoundedCornersTool,
  ScreenshotFrameTool,
  TextCleanerTool,
  WordCounterTool,
} from './ExtraToolsPanel';

export type BrowserToolId =
  | 'ocr_pdf'
  | 'text_redactor'
  | 'qr_generator'
  | 'file_checksum'
  | 'gif_maker'
  | 'flip_image'
  | 'rounded_corners'
  | 'screenshot_frame'
  | 'favicon_generator'
  | 'json_formatter'
  | 'diff_checker'
  | 'case_converter'
  | 'text_cleaner'
  | 'word_counter'
  | 'password_generator';

export interface BrowserToolDef {
  id: BrowserToolId;
  label: string;
  description: string;
  category: 'pdf' | 'image' | 'word' | 'utilities';
  accent: string;
  rank: number;
}

export const BROWSER_TOOLS: BrowserToolDef[] = [
  { id: 'qr_generator', label: 'QR Generator', description: 'Generate PNG or SVG QR codes for URLs, Wi-Fi, or plain text.', category: 'utilities', accent: 'bg-[#ceff75]', rank: 20 },
  { id: 'password_generator', label: 'Password Generator', description: 'Create strong random passwords and passphrases.', category: 'utilities', accent: 'bg-[#ffdf38]', rank: 21 },
  { id: 'gif_maker', label: 'GIF Maker', description: 'Turn 2 or more images into a looping animated GIF.', category: 'image', accent: 'bg-[#c4adff]', rank: 23 },
  { id: 'ocr_pdf', label: 'OCR Scan', description: 'Extract English text from scanned images or photos.', category: 'pdf', accent: 'bg-[#ff8d63]', rank: 25 },
  { id: 'word_counter', label: 'Word Counter', description: 'Count words, characters, lines, and estimated reading time.', category: 'word', accent: 'bg-[#c4adff]', rank: 28 },
  { id: 'json_formatter', label: 'JSON Formatter', description: 'Validate, beautify, or minify JSON payloads.', category: 'utilities', accent: 'bg-[#ceff75]', rank: 30 },
  { id: 'diff_checker', label: 'Diff Checker', description: 'Compare two text blocks line by line to spot changes.', category: 'word', accent: 'bg-[#ffdf38]', rank: 32 },
  { id: 'file_checksum', label: 'File Checksum', description: 'Verify SHA-256 and SHA-1 hashes for any file.', category: 'utilities', accent: 'bg-[#ffdf38]', rank: 35 },
  { id: 'screenshot_frame', label: 'Screenshot Frame', description: 'Add a colorful border, padding, and shadow mockup to screenshots.', category: 'image', accent: 'bg-[#ffdf38]', rank: 36 },
  { id: 'flip_image', label: 'Flip Image', description: 'Mirror an image horizontally or vertically.', category: 'image', accent: 'bg-[#c4adff]', rank: 38 },
  { id: 'rounded_corners', label: 'Rounded Corners', description: 'Apply smooth rounded corners and export transparent PNG.', category: 'image', accent: 'bg-[#c4adff]', rank: 39 },
  { id: 'favicon_generator', label: 'Favicon Generator', description: 'Create 16, 32, 64, 180, and 512px PNG favicon sets.', category: 'image', accent: 'bg-[#ceff75]', rank: 40 },
  { id: 'case_converter', label: 'Case Converter', description: 'Switch text between UPPER, lower, Title, snake_case, and camelCase.', category: 'word', accent: 'bg-[#c4adff]', rank: 41 },
  { id: 'text_cleaner', label: 'Text Cleaner', description: 'Trim spaces, remove blank lines, and keep unique lines.', category: 'word', accent: 'bg-[#c4adff]', rank: 41 },
  { id: 'text_redactor', label: 'Text Redactor', description: 'Mask emails, phone numbers, and card numbers before sharing.', category: 'word', accent: 'bg-[#c4adff]', rank: 42 },
];

interface BrowserToolPanelProps {
  tool: BrowserToolDef;
}

function downloadBlob(blob: Blob, filename: string) {
  const url = URL.createObjectURL(blob);
  const a = document.createElement('a');
  a.href = url;
  a.download = filename;
  document.body.appendChild(a);
  a.click();
  a.remove();
  window.setTimeout(() => URL.revokeObjectURL(url), 1000);
}

export function BrowserToolPanel({ tool }: BrowserToolPanelProps) {
  return (
    <div className="wp-card space-y-4 p-5">
      <div className="border-b-2 border-[#171717] pb-3">
        <h2 className="text-xl font-bold tracking-tight">{tool.label}</h2>
        <p className="mt-1 text-xs text-neutral-600">{tool.description}</p>
      </div>

      {tool.id === 'qr_generator' && <QrTool />}
      {tool.id === 'file_checksum' && <ChecksumTool />}
      {tool.id === 'text_redactor' && <TextRedactorTool />}
      {tool.id === 'ocr_pdf' && <OcrTool />}
      {tool.id === 'gif_maker' && <GifMakerTool />}
      {tool.id === 'flip_image' && <FlipImageTool />}
      {tool.id === 'rounded_corners' && <RoundedCornersTool />}
      {tool.id === 'screenshot_frame' && <ScreenshotFrameTool />}
      {tool.id === 'favicon_generator' && <FaviconGeneratorTool />}
      {tool.id === 'json_formatter' && <JsonFormatterTool />}
      {tool.id === 'diff_checker' && <DiffCheckerTool />}
      {tool.id === 'case_converter' && <CaseConverterTool />}
      {tool.id === 'text_cleaner' && <TextCleanerTool />}
      {tool.id === 'word_counter' && <WordCounterTool />}
      {tool.id === 'password_generator' && <PasswordGeneratorTool />}
    </div>
  );
}

function QrTool() {
  const [text, setText] = useState('https://workpilot.app');
  const [pngUrl, setPngUrl] = useState<string | null>(null);
  const [svgStr, setSvgStr] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);

  async function generate() {
    setError(null);
    if (!text.trim()) {
      setError('Enter a URL, Wi-Fi string, or text.');
      return;
    }
    try {
      const QRCode = await import('qrcode');
      const dataUrl = await QRCode.toDataURL(text.trim(), { width: 512, margin: 2 });
      const svg = await QRCode.toString(text.trim(), { type: 'svg', margin: 2 });
      setPngUrl(dataUrl);
      setSvgStr(svg);
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Failed to generate QR code.');
    }
  }

  return (
    <div className="space-y-3">
      <div>
        <label htmlFor="qr-input" className="font-mono-wp block text-[11px] font-bold uppercase">
          URL or Text
        </label>
        <textarea
          id="qr-input"
          rows={3}
          value={text}
          onChange={(e) => setText(e.target.value)}
          placeholder="https://... or WIFI:T:WPA;S:MyNet;P:MyPass;;"
          className="wp-input mt-1 text-sm"
        />
      </div>
      <button type="button" onClick={() => void generate()} className="wp-btn wp-btn-primary w-full">
        Generate QR Code
      </button>
      {error && <p className="font-mono-wp text-xs font-bold text-red-700">{error}</p>}
      {pngUrl && (
        <div className="space-y-3 border-2 border-[#171717] bg-[#fffdf5] p-4 text-center">
          <img src={pngUrl} alt="Generated QR code" className="mx-auto h-48 w-48 border-2 border-[#171717] bg-white p-1" />
          <div className="flex flex-wrap justify-center gap-2">
            <a href={pngUrl} download="workpilot-qr.png" className="wp-btn wp-btn-lime py-1.5 text-xs">
              Download PNG
            </a>
            {svgStr && (
              <button
                type="button"
                onClick={() => downloadBlob(new Blob([svgStr], { type: 'image/svg+xml' }), 'workpilot-qr.svg')}
                className="wp-btn wp-btn-secondary py-1.5 text-xs"
              >
                Download SVG
              </button>
            )}
          </div>
        </div>
      )}
    </div>
  );
}

function ChecksumTool() {
  const [result, setResult] = useState<{ name: string; size: number; sha256: string; sha1: string } | null>(null);
  const [busy, setBusy] = useState(false);

  async function hashFile(file: File) {
    setBusy(true);
    try {
      const buf = await file.arrayBuffer();
      const [h256, h1] = await Promise.all([
        crypto.subtle.digest('SHA-256', buf),
        crypto.subtle.digest('SHA-1', buf),
      ]);
      const toHex = (ab: ArrayBuffer) =>
        Array.from(new Uint8Array(ab))
          .map((b) => b.toString(16).padStart(2, '0'))
          .join('');
      setResult({ name: file.name, size: file.size, sha256: toHex(h256), sha1: toHex(h1) });
    } finally {
      setBusy(false);
    }
  }

  return (
    <div className="space-y-3">
      <input
        type="file"
        onChange={(e) => {
          const f = e.target.files?.[0];
          if (f) void hashFile(f);
        }}
        className="wp-input text-xs"
      />
      {busy && <p className="font-mono-wp text-xs font-bold">Computing hashes…</p>}
      {result && (
        <div className="space-y-2 border-2 border-[#171717] bg-[#fffdf5] p-3 font-mono-wp text-[11px]">
          <p className="font-bold">{result.name} · {formatBytes(result.size)}</p>
          <p className="break-all"><span className="font-bold">SHA-256:</span> {result.sha256}</p>
          <p className="break-all"><span className="font-bold">SHA-1:</span> {result.sha1}</p>
        </div>
      )}
    </div>
  );
}

function TextRedactorTool() {
  const [raw, setRaw] = useState('');
  const [maskEmails, setMaskEmails] = useState(true);
  const [maskPhones, setMaskPhones] = useState(true);
  const [maskCards, setMaskCards] = useState(true);

  let redacted = raw;
  if (maskEmails) redacted = redacted.replace(/[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}/g, '[EMAIL]');
  if (maskCards) redacted = redacted.replace(/\b(?:\d[ -]*?){13,16}\b/g, '[CARD]');
  if (maskPhones) redacted = redacted.replace(/(?:\+?\d[\d\s\-()]{7,}\d)/g, '[PHONE]');

  return (
    <div className="space-y-3">
      <div className="flex flex-wrap gap-3 font-mono-wp text-[11px] font-bold">
        <label className="flex items-center gap-1.5">
          <input type="checkbox" checked={maskEmails} onChange={(e) => setMaskEmails(e.target.checked)} /> Emails
        </label>
        <label className="flex items-center gap-1.5">
          <input type="checkbox" checked={maskPhones} onChange={(e) => setMaskPhones(e.target.checked)} /> Phones
        </label>
        <label className="flex items-center gap-1.5">
          <input type="checkbox" checked={maskCards} onChange={(e) => setMaskCards(e.target.checked)} /> Card Numbers
        </label>
      </div>
      <textarea
        rows={4}
        value={raw}
        onChange={(e) => setRaw(e.target.value)}
        placeholder="Paste text containing emails, phone numbers, or card numbers..."
        className="wp-input font-mono-wp text-xs"
      />
      {raw && (
        <div className="space-y-2">
          <pre className="font-mono-wp max-h-40 overflow-auto border-2 border-[#171717] bg-[#fffdf5] p-3 text-xs whitespace-pre-wrap">
            {redacted}
          </pre>
          <button
            type="button"
            onClick={() => void navigator.clipboard.writeText(redacted)}
            className="wp-btn wp-btn-lime py-1.5 text-xs"
          >
            Copy Redacted Text
          </button>
        </div>
      )}
    </div>
  );
}

function OcrTool() {
  const [status, setStatus] = useState<string | null>(null);
  const [text, setText] = useState('');
  const [busy, setBusy] = useState(false);

  async function runOcr(file: File) {
    setBusy(true);
    setText('');
    setStatus('Loading Tesseract.js WASM (first run downloads English model)…');
    try {
      const { createWorker } = await import('tesseract.js');
      const worker = await createWorker('eng', 1, {
        logger: (m: { status?: string; progress?: number }) => {
          if (m.status) {
            const pct = typeof m.progress === 'number' ? ` ${Math.round(m.progress * 100)}%` : '';
            setStatus(`${m.status}${pct}`);
          }
        },
      });
      const { data } = await worker.recognize(file);
      await worker.terminate();
      setText(data.text);
      setStatus('Done.');
    } catch (err) {
      setStatus(err instanceof Error ? `OCR error: ${err.message}` : 'OCR failed.');
    } finally {
      setBusy(false);
    }
  }

  return (
    <div className="space-y-3">
      <input
        type="file"
        accept="image/png,image/jpeg,image/webp"
        disabled={busy}
        onChange={(e) => {
          const f = e.target.files?.[0];
          if (f) void runOcr(f);
        }}
        className="wp-input text-xs"
      />
      {status && <p className="font-mono-wp text-[11px] font-bold">{status}</p>}
      {text && (
        <div className="space-y-2">
          <pre className="font-mono-wp max-h-48 overflow-auto border-2 border-[#171717] bg-[#fffdf5] p-3 text-xs whitespace-pre-wrap">
            {text}
          </pre>
          <div className="flex flex-wrap gap-2">
            <button
              type="button"
              onClick={() => void navigator.clipboard.writeText(text)}
              className="wp-btn wp-btn-secondary py-1.5 text-xs"
            >
              Copy Text
            </button>
            <button
              type="button"
              onClick={() => downloadBlob(new Blob([text], { type: 'text/plain' }), 'ocr-output.txt')}
              className="wp-btn wp-btn-lime py-1.5 text-xs"
            >
              Download .txt
            </button>
          </div>
        </div>
      )}
    </div>
  );
}
