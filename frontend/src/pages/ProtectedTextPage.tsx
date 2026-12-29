import { useEffect, useRef, useState } from 'react';
import QRCode from 'qrcode';
import { formatBytes } from '../api/client';
import {
  createDrop,
  createFileDrop,
  downloadDrop,
  getDropMeta,
  promoteDropToWorkspace,
  retrieveDrop,
} from '../api/drops';
import type {
  CreateDropResponse,
  DropFormat,
  DropMetaResponse,
  DropTtl,
  RetrieveDropResponse,
} from '../types';
import { applyPrintPreflight } from '../utils/pdfPrintPreflight';

interface ProtectedTextPageProps {
  initialCode?: string;
  initialCreatedDrop?: CreateDropResponse | null;
  onInitialCreatedConsumed?: () => void;
  onSentToWorkspace?: (fileId: number) => void;
}

const FORMAT_OPTIONS: { id: DropFormat; label: string }[] = [
  { id: 'txt', label: 'TXT' },
  { id: 'md', label: 'MD' },
  { id: 'json', label: 'JSON' },
  { id: 'csv', label: 'CSV' },
];

const TTL_OPTIONS: { id: DropTtl; label: string }[] = [
  { id: '15m-burn', label: 'Burn after 1 download / 15 min (Print-Shop)' },
  { id: '15m', label: '15 minutes' },
  { id: '1h', label: '1 hour' },
  { id: '24h', label: '24 hours' },
  { id: '7d', label: '7 days' },
  { id: 'burn', label: 'Burn after 1 download (24h max)' },
];

const MAX_TEXT_BYTES = 512 * 1024;
const MAX_FILE_BYTES = 5 * 1024 * 1024;
const ACCEPT_ATTR = '.pdf,.docx,.doc,.xlsx,.xls,.pptx,.ppt,.csv,.tsv,.png,.jpg,.jpeg,.webp,.txt,.md,.json,.zip';

export function ProtectedTextPage({
  initialCode,
  initialCreatedDrop,
  onInitialCreatedConsumed,
  onSentToWorkspace,
}: ProtectedTextPageProps) {
  const [mode, setMode] = useState<'create' | 'open'>(initialCode ? 'open' : 'create');
  const [sendKind, setSendKind] = useState<'text' | 'file'>('text');

  // Create state
  const [title, setTitle] = useState('');
  const [format, setFormat] = useState<DropFormat>('txt');
  const [ttl, setTtl] = useState<DropTtl>('15m-burn');
  const [passphrase, setPassphrase] = useState('');
  const [content, setContent] = useState('');
  const [pickedFile, setPickedFile] = useState<File | null>(null);
  const [draggingFile, setDraggingFile] = useState(false);
  const fileInputRef = useRef<HTMLInputElement>(null);

  // Print-Shop Pre-Flight options (for PDFs)
  const [printPreflightEnabled, setPrintPreflightEnabled] = useState(false);
  const [preflightGrayscale, setPreflightGrayscale] = useState(true);
  const [preflightNUp, setPreflightNUp] = useState<1 | 2 | 4>(1);
  const [preflightSummary, setPreflightSummary] = useState<string | null>(null);

  const [creating, setCreating] = useState(false);
  const [created, setCreated] = useState<CreateDropResponse | null>(null);
  const [qrDataUrl, setQrDataUrl] = useState<string | null>(null);
  const [createError, setCreateError] = useState<string | null>(null);
  const [copiedKey, setCopiedKey] = useState<string | null>(null);

  // Retrieve state
  const [lookupCode, setLookupCode] = useState(initialCode ?? '');
  const [openPassphrase, setOpenPassphrase] = useState('');
  const [checking, setChecking] = useState(false);
  const [opening, setOpening] = useState(false);
  const [meta, setMeta] = useState<DropMetaResponse | null>(null);
  const [opened, setOpened] = useState<RetrieveDropResponse | null>(null);
  const [openError, setOpenError] = useState<string | null>(null);
  const [busyAction, setBusyAction] = useState<'download' | 'promote' | null>(null);
  const [actionNotice, setActionNotice] = useState<string | null>(null);

  useEffect(() => {
    if (initialCode) {
      setMode('open');
      setLookupCode(initialCode);
      void runCheck(initialCode);
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [initialCode]);

  useEffect(() => {
    if (initialCreatedDrop) {
      setMode('create');
      setCreated(initialCreatedDrop);
      setCreateError(null);
      setPreflightSummary(null);
      onInitialCreatedConsumed?.();
    }
  }, [initialCreatedDrop, onInitialCreatedConsumed]);

  const shareBase =
    typeof window !== 'undefined' &&
    (window.location.hostname === 'localhost' || window.location.hostname === '127.0.0.1')
      ? window.location.origin
      : 'https://workpilotwp.in';
  const shareUrl = created ? `${shareBase}/d/${created.code}` : '';

  useEffect(() => {
    if (!created || !shareUrl) {
      setQrDataUrl(null);
      return;
    }
    let active = true;
    void QRCode.toDataURL(shareUrl, {
      width: 200,
      margin: 1,
      color: { dark: '#171717', light: '#ffffff' },
    })
      .then((url) => {
        if (active) setQrDataUrl(url);
      })
      .catch(() => {
        if (active) setQrDataUrl(null);
      });
    return () => {
      active = false;
    };
  }, [created, shareUrl]);

  const byteCount = new TextEncoder().encode(content).length;
  const textOverLimit = byteCount > MAX_TEXT_BYTES;
  const fileOverLimit = pickedFile !== null && pickedFile.size > MAX_FILE_BYTES;

  async function copyText(key: string, value: string) {
    try {
      await navigator.clipboard.writeText(value);
      setCopiedKey(key);
      window.setTimeout(() => setCopiedKey((prev) => (prev === key ? null : prev)), 1800);
    } catch {
      // Clipboard unavailable in restricted contexts
    }
  }

  function handleSelectFile(file: File | null) {
    setCreateError(null);
    if (!file) {
      setPickedFile(null);
      return;
    }
    if (file.size === 0) {
      setCreateError('That file is empty.');
      return;
    }
    if (file.size > MAX_FILE_BYTES) {
      setCreateError(`File exceeds the ${formatBytes(MAX_FILE_BYTES)} Quick Drop limit.`);
      return;
    }
    setPickedFile(file);
  }

  const isPickedPdf =
    pickedFile !== null &&
    (pickedFile.type === 'application/pdf' || /\.pdf$/i.test(pickedFile.name));

  async function handleCreate() {
    setCreateError(null);
    setCreated(null);
    setPreflightSummary(null);

    if (sendKind === 'text') {
      if (!content.trim()) {
        setCreateError('Paste some text before creating a Quick Drop.');
        return;
      }
      if (textOverLimit) {
        setCreateError(`Content exceeds the ${formatBytes(MAX_TEXT_BYTES)} free-tier limit.`);
        return;
      }
      setCreating(true);
      try {
        const res = await createDrop({
          content,
          title: title.trim() || undefined,
          format,
          passphrase: passphrase.trim() || undefined,
          ttl,
        });
        setCreated(res);
      } catch (err) {
        setCreateError(err instanceof Error ? err.message : 'Failed to create Quick Drop.');
      } finally {
        setCreating(false);
      }
    } else {
      if (!pickedFile) {
        setCreateError('Choose a file (PDF, Word, Excel, PPT, Image, ZIP) up to 5 MB.');
        return;
      }
      if (fileOverLimit && !(isPickedPdf && printPreflightEnabled)) {
        setCreateError(`File exceeds the ${formatBytes(MAX_FILE_BYTES)} limit.`);
        return;
      }
      setCreating(true);
      try {
        let uploadCandidate = pickedFile;
        if (isPickedPdf && printPreflightEnabled && (preflightGrayscale || preflightNUp > 1)) {
          uploadCandidate = await applyPrintPreflight(pickedFile, {
            grayscale: preflightGrayscale,
            nUp: preflightNUp,
          });
          setPreflightSummary(
            `Print-Shop Pre-Flight applied: ${formatBytes(pickedFile.size)} → ${formatBytes(uploadCandidate.size)}` +
              `${preflightGrayscale ? ' · B&W ink-saver' : ''}` +
              `${preflightNUp > 1 ? ` · ${preflightNUp}-up layout` : ''}`,
          );
          if (uploadCandidate.size > MAX_FILE_BYTES) {
            setCreateError(`Pre-flighted PDF (${formatBytes(uploadCandidate.size)}) still exceeds 5 MB.`);
            return;
          }
        }
        const res = await createFileDrop(uploadCandidate, {
          title: title.trim() || uploadCandidate.name,
          passphrase: passphrase.trim() || undefined,
          ttl,
        });
        setCreated(res);
      } catch (err) {
        setCreateError(err instanceof Error ? err.message : 'Failed to upload Quick Drop file.');
      } finally {
        setCreating(false);
      }
    }
  }

  async function runCheck(rawCode?: string) {
    const code = (rawCode ?? lookupCode).trim();
    if (!code) {
      setOpenError('Enter a 6-digit Quick Drop code (or legacy WP-XXXX-XX code).');
      return;
    }
    setOpenError(null);
    setActionNotice(null);
    setOpened(null);
    setMeta(null);
    setChecking(true);
    try {
      const res = await getDropMeta(code);
      setMeta(res);
    } catch (err) {
      setOpenError(err instanceof Error ? err.message : 'Quick Drop not found or expired.');
    } finally {
      setChecking(false);
    }
  }

  async function handleUnlock() {
    const code = lookupCode.trim();
    if (!code) return;
    setOpenError(null);
    setActionNotice(null);
    setOpening(true);
    try {
      const res = await retrieveDrop(code, openPassphrase.trim() || undefined);
      setOpened(res);
      setMeta({
        code: res.code,
        title: res.title,
        filename: res.filename,
        format: res.format,
        dropKind: res.dropKind,
        mimeType: res.mimeType,
        sizeBytes: res.sizeBytes,
        sha256: res.sha256,
        encrypted: res.encrypted,
        burnAfterRead: res.burnAfterRead,
        remainingReads: res.remainingReads,
        expiresAt: res.expiresAt,
        createdAt: new Date().toISOString(),
      });
    } catch (err) {
      setOpenError(err instanceof Error ? err.message : 'Unable to open Quick Drop.');
    } finally {
      setOpening(false);
    }
  }

  async function handleDownload(target: { code: string; filename: string; actionToken?: string; burnAfterRead?: boolean }) {
    setOpenError(null);
    setActionNotice(null);
    setBusyAction('download');
    try {
      await downloadDrop(target.code, target.filename, {
        passphrase: openPassphrase.trim() || undefined,
        actionToken: target.actionToken,
      });
      setActionNotice(
        target.burnAfterRead && !target.actionToken
          ? `Downloaded ${target.filename} · destroyed from server.`
          : `Downloaded ${target.filename}`,
      );
      if (target.burnAfterRead && !target.actionToken) {
        setMeta(null);
      }
    } catch (err) {
      setOpenError(err instanceof Error ? err.message : 'Download failed.');
    } finally {
      setBusyAction(null);
    }
  }

  async function handleSendToWorkspace(target: { code: string; actionToken?: string }) {
    setOpenError(null);
    setActionNotice(null);
    setBusyAction('promote');
    try {
      const file = await promoteDropToWorkspace(target.code, {
        passphrase: openPassphrase.trim() || undefined,
        actionToken: target.actionToken,
      });
      if (onSentToWorkspace) {
        onSentToWorkspace(file.id);
      } else {
        setActionNotice(`Sent "${file.originalName}" to AI Workspace.`);
      }
    } catch (err) {
      setOpenError(err instanceof Error ? err.message : 'Could not send drop to workspace.');
    } finally {
      setBusyAction(null);
    }
  }

  const canCreate = sendKind === 'text' ? content.trim().length > 0 && !textOverLimit : pickedFile !== null && !fileOverLimit;

  return (
    <div className="mx-auto max-w-4xl space-y-6 px-4 py-6 sm:px-6 sm:py-8">
      <div className="flex flex-wrap items-end justify-between gap-4">
        <div>
          <h1 className="text-3xl font-bold tracking-tight">Quick Drop</h1>
          <p className="mt-1 text-sm text-neutral-700">
            Share text or small files (PDF, Word, Excel, images ≤ 5 MB) with a short code. No login.
          </p>
        </div>

        <div className="inline-flex border-2 border-[#171717] bg-white" style={{ boxShadow: '3px 3px 0 #171717' }}>
          <button
            type="button"
            onClick={() => setMode('create')}
            className={`font-mono-wp px-4 py-2 text-xs font-bold uppercase transition ${
              mode === 'create' ? 'bg-[#ffdf38]' : 'hover:bg-neutral-100'
            }`}
          >
            Send
          </button>
          <button
            type="button"
            onClick={() => setMode('open')}
            className={`font-mono-wp border-l-2 border-[#171717] px-4 py-2 text-xs font-bold uppercase transition ${
              mode === 'open' ? 'bg-[#ceff75]' : 'hover:bg-neutral-100'
            }`}
          >
            Open Code
          </button>
        </div>
      </div>

      {mode === 'create' && (
        <div className="wp-card space-y-5 p-6">
          {/* Text vs File toggle */}
          <div className="inline-flex border-2 border-[#171717] bg-white">
            <button
              type="button"
              onClick={() => {
                setSendKind('text');
                setCreateError(null);
              }}
              className={`font-mono-wp px-3.5 py-1.5 text-xs font-bold uppercase ${
                sendKind === 'text' ? 'bg-[#171717] text-[#ffdf38]' : 'hover:bg-neutral-100'
              }`}
            >
              Paste Text
            </button>
            <button
              type="button"
              onClick={() => {
                setSendKind('file');
                setCreateError(null);
              }}
              className={`font-mono-wp border-l-2 border-[#171717] px-3.5 py-1.5 text-xs font-bold uppercase ${
                sendKind === 'file' ? 'bg-[#171717] text-[#ceff75]' : 'hover:bg-neutral-100'
              }`}
            >
              Small File (≤ 5 MB)
            </button>
          </div>

          {sendKind === 'text' ? (
            <>
              <div className="grid gap-4 sm:grid-cols-3">
                <div className="sm:col-span-2">
                  <label htmlFor="drop-title" className="font-mono-wp block text-[11px] font-bold uppercase">
                    Title / filename (optional)
                  </label>
                  <input
                    id="drop-title"
                    type="text"
                    value={title}
                    onChange={(e) => setTitle(e.target.value)}
                    placeholder="meeting-notes"
                    maxLength={180}
                    className="wp-input mt-1"
                  />
                </div>
                <div>
                  <span className="font-mono-wp block text-[11px] font-bold uppercase">Format</span>
                  <div className="mt-1 grid grid-cols-4 border-2 border-[#171717] bg-white">
                    {FORMAT_OPTIONS.map((opt, idx) => (
                      <button
                        key={opt.id}
                        type="button"
                        onClick={() => setFormat(opt.id)}
                        className={`font-mono-wp py-2.5 text-[11px] font-bold ${
                          idx > 0 ? 'border-l-2 border-[#171717]' : ''
                        } ${format === opt.id ? 'bg-[#171717] text-[#ffdf38]' : 'hover:bg-neutral-100'}`}
                      >
                        {opt.label}
                      </button>
                    ))}
                  </div>
                </div>
              </div>

              <div>
                <div className="flex items-center justify-between">
                  <label htmlFor="drop-content" className="font-mono-wp text-[11px] font-bold uppercase">
                    Text content
                  </label>
                  <span className={`font-mono-wp text-[11px] font-bold ${textOverLimit ? 'text-red-700' : 'text-neutral-600'}`}>
                    {formatBytes(byteCount)} / {formatBytes(MAX_TEXT_BYTES)}
                  </span>
                </div>
                <textarea
                  id="drop-content"
                  rows={8}
                  value={content}
                  onChange={(e) => setContent(e.target.value)}
                  placeholder="Paste notes, JSON payload, CSV rows, or Markdown draft..."
                  className="wp-input font-mono-wp mt-1 text-sm"
                />
              </div>
            </>
          ) : (
            <div className="space-y-3">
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
                onDragOver={(e) => {
                  e.preventDefault();
                  setDraggingFile(true);
                }}
                onDragLeave={() => setDraggingFile(false)}
                onDrop={(e) => {
                  e.preventDefault();
                  setDraggingFile(false);
                  const dropped = e.dataTransfer.files?.[0] ?? null;
                  if (dropped) handleSelectFile(dropped);
                }}
                className={`wp-drop-hero flex w-full cursor-pointer flex-col items-center px-6 py-10 text-center sm:py-12 ${
                  draggingFile ? 'wp-drop-hero-active' : ''
                }`}
              >
                <input
                  ref={fileInputRef}
                  type="file"
                  accept={ACCEPT_ATTR}
                  className="hidden"
                  onChange={(e) => {
                    handleSelectFile(e.target.files?.[0] ?? null);
                    e.target.value = '';
                  }}
                />
                <div
                  aria-hidden="true"
                  className="wp-drop-icon mb-4 grid h-14 w-14 place-items-center rounded-2xl text-xl"
                >
                  ⇅
                </div>
                {pickedFile ? (
                  <div className="space-y-1.5">
                    <p className="text-lg font-bold tracking-tight">{pickedFile.name}</p>
                    <p className="font-mono-wp text-xs text-[var(--wp-text-muted)]">
                      {formatBytes(pickedFile.size)} · Ready to drop
                    </p>
                    <span className="wp-btn wp-btn-secondary mt-3 inline-flex">Replace file</span>
                  </div>
                ) : (
                  <>
                    <p className="text-xl font-bold tracking-tight">Drop a file to send</p>
                    <p className="mt-1.5 max-w-sm text-xs text-[var(--wp-text-muted)]">
                      PDF · Word · Excel · PPT · Images · CSV · JSON · TXT/MD · ZIP (max 5 MB)
                    </p>
                    <span className="wp-btn wp-btn-primary mt-5 inline-flex">Choose file</span>
                    <p className="mt-4 inline-flex items-center gap-1.5 text-[11px] text-[var(--wp-text-muted)]">
                      <span aria-hidden="true" className="h-1.5 w-1.5 rounded-full bg-[#10B981]" />
                      <span>6-digit code &amp; QR · Auto-expires</span>
                    </p>
                  </>
                )}
              </div>

              {pickedFile && (
                <div className="flex justify-end">
                  <button
                    type="button"
                    onClick={() => {
                      setPickedFile(null);
                      setPrintPreflightEnabled(false);
                      setPreflightSummary(null);
                    }}
                    className="font-mono-wp text-xs font-bold underline"
                  >
                    Clear file
                  </button>
                </div>
              )}

              {isPickedPdf && (
                <div className="space-y-3 border-2 border-[#171717] bg-[#fffdf5] p-3.5">
                  <label className="inline-flex cursor-pointer items-center gap-2 text-xs font-bold">
                    <input
                      type="checkbox"
                      checked={printPreflightEnabled}
                      onChange={(e) => setPrintPreflightEnabled(e.target.checked)}
                      className="h-4 w-4 accent-[#171717]"
                    />
                    Print-Shop Pre-Flight (prepare PDF before sending)
                  </label>
                  {printPreflightEnabled && (
                    <div className="flex flex-wrap items-center gap-4 pt-1">
                      <label className="inline-flex cursor-pointer items-center gap-2 text-xs font-semibold">
                        <input
                          type="checkbox"
                          checked={preflightGrayscale}
                          onChange={(e) => setPreflightGrayscale(e.target.checked)}
                          className="h-4 w-4 accent-[#171717]"
                        />
                        B&amp;W ink-saver
                      </label>
                      <div className="inline-flex items-center gap-2">
                        <span className="font-mono-wp text-[11px] font-bold uppercase">Layout:</span>
                        <div className="inline-flex border-2 border-[#171717] bg-white">
                          {([1, 2, 4] as (1 | 2 | 4)[]).map((n, idx) => (
                            <button
                              key={n}
                              type="button"
                              onClick={() => setPreflightNUp(n)}
                              className={`font-mono-wp px-2.5 py-1 text-[11px] font-bold ${
                                idx > 0 ? 'border-l-2 border-[#171717]' : ''
                              } ${preflightNUp === n ? 'bg-[#171717] text-[#ffdf38]' : 'hover:bg-neutral-100'}`}
                            >
                              {n === 1 ? '1-up' : `${n}-up`}
                            </button>
                          ))}
                        </div>
                      </div>
                    </div>
                  )}
                </div>
              )}
            </div>
          )}

          <div className="grid gap-4 sm:grid-cols-2">
            <div>
              <label htmlFor="drop-pass" className="font-mono-wp block text-[11px] font-bold uppercase">
                Passphrase (optional · AES-256)
              </label>
              <input
                id="drop-pass"
                type="password"
                value={passphrase}
                onChange={(e) => setPassphrase(e.target.value)}
                placeholder="Leave blank for code-only access"
                maxLength={128}
                className="wp-input mt-1"
              />
            </div>

            <div>
              <label htmlFor="drop-ttl" className="font-mono-wp block text-[11px] font-bold uppercase">
                Auto-delete
              </label>
              <select
                id="drop-ttl"
                value={ttl}
                onChange={(e) => setTtl(e.target.value as DropTtl)}
                className="wp-input mt-1"
              >
                {TTL_OPTIONS.map((opt) => (
                  <option key={opt.id} value={opt.id}>
                    {opt.label}
                  </option>
                ))}
              </select>
            </div>
          </div>

          {createError && (
            <div role="alert" className="border-2 border-[#171717] bg-[#ff8d63] px-3 py-2 text-xs font-bold">
              {createError}
            </div>
          )}

          <button
            type="button"
            disabled={creating || !canCreate}
            onClick={() => void handleCreate()}
            className="wp-btn wp-btn-primary w-full"
          >
            {creating
              ? sendKind === 'file'
                ? 'Validating & uploading…'
                : 'Encrypting & generating code…'
              : sendKind === 'file'
                ? 'Create File Drop'
                : 'Create Quick Drop'}
          </button>

          {created && (
            <div className="space-y-4 border-[3px] border-[#171717] bg-[#ceff75] p-5">
              <div className="flex flex-wrap items-center justify-between gap-4">
                <div className="space-y-2">
                  <div className="flex flex-wrap items-center gap-2">
                    <p className="font-mono-wp text-[10px] font-bold uppercase tracking-wider">
                      Your 6-digit retrieval code
                    </p>
                    <span
                      className={`font-mono-wp border-2 border-[#171717] px-2 py-0.5 text-[10px] font-bold uppercase ${
                        created.burnAfterRead ? 'bg-[#ff8d63]' : 'bg-[#ffdf38]'
                      }`}
                    >
                      {created.burnAfterRead
                        ? 'Burn after 1 download'
                        : 'Auto-expires'}
                    </span>
                  </div>
                  <p className="font-mono-wp text-4xl font-bold tracking-[0.2em]">
                    {created.code}
                  </p>
                  <p className="font-mono-wp break-all text-xs font-bold underline">
                    {shareUrl}
                  </p>
                  <div className="flex flex-wrap gap-2 pt-1">
                    <button
                      type="button"
                      onClick={() => void copyText('code', created.code)}
                      className="wp-btn wp-btn-secondary py-2 text-xs"
                    >
                      {copiedKey === 'code' ? 'Copied!' : 'Copy Code'}
                    </button>
                    <button
                      type="button"
                      onClick={() => void copyText('link', shareUrl)}
                      className="wp-btn wp-btn-secondary py-2 text-xs"
                    >
                      {copiedKey === 'link' ? 'Copied!' : 'Copy Share Link'}
                    </button>
                  </div>
                </div>

                {qrDataUrl && (
                  <div className="shrink-0 border-[3px] border-[#171717] bg-white p-2 text-center shadow-[4px_4px_0_#171717]">
                    <img
                      src={qrDataUrl}
                      alt={`QR code for ${shareUrl}`}
                      className="h-32 w-32"
                    />
                    <p className="font-mono-wp mt-1 text-[10px] font-bold uppercase">
                      Scan at Print Shop
                    </p>
                  </div>
                )}
              </div>

              {preflightSummary && (
                <div className="font-mono-wp border-2 border-[#171717] bg-white px-3 py-1.5 text-[11px] font-bold">
                  {preflightSummary}
                </div>
              )}

              <div className="font-mono-wp flex flex-wrap gap-x-4 gap-y-1 text-[11px] font-medium">
                <span>{created.filename}</span>
                <span>{formatBytes(created.sizeBytes)}</span>
                <span>{created.encrypted ? 'AES-256 encrypted' : 'Stored safely'}</span>
                <span>
                  {created.burnAfterRead
                    ? `1 download max · expires ${new Date(created.expiresAt).toLocaleTimeString([], { hour: '2-digit', minute: '2-digit' })}`
                    : `Expires ${new Date(created.expiresAt).toLocaleString()}`}
                </span>
              </div>
              {created.privacyWarnings && created.privacyWarnings.length > 0 && (
                <div className="space-y-1 border-2 border-[#171717] bg-[#ffdf38] px-3 py-2 text-xs font-semibold">
                  <p className="font-mono-wp text-[10px] font-bold uppercase">Privacy Check</p>
                  {created.privacyWarnings.map((w, i) => (
                    <p key={i}>{w}</p>
                  ))}
                </div>
              )}
            </div>
          )}
        </div>
      )}

      {mode === 'open' && (
        <div className="wp-card space-y-5 p-6">
          <div className="flex flex-wrap gap-3">
            <div className="min-w-0 w-full flex-1 sm:min-w-[200px]">
              <label htmlFor="open-code" className="font-mono-wp block text-[11px] font-bold uppercase">
                Retrieval code
              </label>
              <input
                id="open-code"
                type="text"
                value={lookupCode}
                onChange={(e) => setLookupCode(e.target.value.toUpperCase())}
                onKeyDown={(e) => {
                  if (e.key === 'Enter') void runCheck();
                }}
                placeholder="482910 or WP-7K4M-9X"
                className="wp-input font-mono-wp mt-1 font-bold tracking-wider uppercase"
              />
            </div>
            <div className="flex items-end">
              <button
                type="button"
                disabled={checking || !lookupCode.trim()}
                onClick={() => void runCheck()}
                className="wp-btn wp-btn-secondary"
              >
                {checking ? 'Checking…' : 'Check Code'}
              </button>
            </div>
          </div>

          {openError && (
            <div role="alert" className="border-2 border-[#171717] bg-[#ff8d63] px-3 py-2 text-xs font-bold">
              {openError}
            </div>
          )}

          {actionNotice && (
            <div className="font-mono-wp border-2 border-[#171717] bg-[#ceff75] px-3 py-2 text-xs font-bold">
              {actionNotice}
            </div>
          )}

          {meta && !opened && (
            <div className="space-y-4 border-2 border-[#171717] bg-[#fffdf5] p-4">
              <div className="flex flex-wrap items-center justify-between gap-2">
                <div>
                  <p className="text-base font-bold">{meta.title || meta.filename}</p>
                  <p className="font-mono-wp text-[11px] text-neutral-600">
                    {meta.dropKind === 'FILE' ? 'FILE' : 'TEXT'} · {meta.filename} · {formatBytes(meta.sizeBytes)} ·{' '}
                    {meta.encrypted ? 'Passphrase required' : 'No passphrase'}
                  </p>
                </div>
                <span
                  className={`font-mono-wp border-2 border-[#171717] px-2 py-0.5 text-[10px] font-bold uppercase ${
                    meta.burnAfterRead ? 'bg-[#ff8d63]' : 'bg-[#ffdf38]'
                  }`}
                >
                  {meta.burnAfterRead
                    ? 'Burn after 1 access'
                    : `Expires ${new Date(meta.expiresAt).toLocaleDateString()}`}
                </span>
              </div>

              {meta.encrypted && (
                <div>
                  <label htmlFor="open-pass" className="font-mono-wp block text-[11px] font-bold uppercase">
                    Passphrase
                  </label>
                  <input
                    id="open-pass"
                    type="password"
                    value={openPassphrase}
                    onChange={(e) => setOpenPassphrase(e.target.value)}
                    onKeyDown={(e) => {
                      if (e.key === 'Enter' && meta.dropKind === 'TEXT') void handleUnlock();
                    }}
                    placeholder="Enter passphrase to decrypt"
                    className="wp-input mt-1"
                  />
                </div>
              )}

              {meta.dropKind === 'FILE' ? (
                <div className="flex flex-wrap gap-3">
                  <button
                    type="button"
                    disabled={busyAction !== null || (meta.encrypted && !openPassphrase.trim())}
                    onClick={() =>
                      void handleDownload({
                        code: meta.code,
                        filename: meta.filename,
                        burnAfterRead: meta.burnAfterRead,
                      })
                    }
                    className="wp-btn wp-btn-primary"
                  >
                    {busyAction === 'download' ? 'Decrypting…' : 'Download File'}
                  </button>
                  <button
                    type="button"
                    disabled={busyAction !== null || (meta.encrypted && !openPassphrase.trim())}
                    onClick={() => void handleSendToWorkspace({ code: meta.code })}
                    className="wp-btn wp-btn-lime"
                  >
                    {busyAction === 'promote' ? 'Sending…' : 'Send to Workspace →'}
                  </button>
                </div>
              ) : (
                <button
                  type="button"
                  disabled={opening || (meta.encrypted && !openPassphrase.trim())}
                  onClick={() => void handleUnlock()}
                  className="wp-btn wp-btn-lime w-full"
                >
                  {opening ? 'Decrypting…' : meta.burnAfterRead ? 'Read Once & Reveal' : 'Reveal Content'}
                </button>
              )}
            </div>
          )}

          {opened && (
            <div className="space-y-4">
              <div className="flex flex-wrap items-center justify-between gap-2 border-b-2 border-[#171717] pb-2">
                <div>
                  <p className="text-lg font-bold">{opened.filename}</p>
                  <p className="font-mono-wp text-[11px] text-neutral-600">
                    {formatBytes(opened.sizeBytes)} ·{' '}
                    {opened.burnAfterRead ? 'Destroyed on server after this read' : 'Active until expiry'}
                  </p>
                </div>
                <button
                  type="button"
                  onClick={() => void copyText('content', opened.content)}
                  className="wp-btn wp-btn-secondary py-1.5 text-xs"
                >
                  {copiedKey === 'content' ? 'Copied!' : 'Copy Text'}
                </button>
              </div>

              <pre className="font-mono-wp max-h-[360px] overflow-auto border-2 border-[#171717] bg-[#fffdf5] p-4 text-xs whitespace-pre-wrap break-words">
                {opened.content}
              </pre>

              <div className="flex flex-wrap gap-3">
                <button
                  type="button"
                  disabled={busyAction !== null}
                  onClick={() =>
                    void handleDownload({
                      code: opened.code,
                      filename: opened.filename,
                      actionToken: opened.actionToken,
                      burnAfterRead: opened.burnAfterRead,
                    })
                  }
                  className="wp-btn wp-btn-primary"
                >
                  {busyAction === 'download' ? 'Preparing…' : 'Download as File'}
                </button>
                <button
                  type="button"
                  disabled={busyAction !== null}
                  onClick={() =>
                    void handleSendToWorkspace({
                      code: opened.code,
                      actionToken: opened.actionToken,
                    })
                  }
                  className="wp-btn wp-btn-lime"
                >
                  {busyAction === 'promote' ? 'Sending…' : 'Send to Workspace →'}
                </button>
              </div>
            </div>
          )}
        </div>
      )}
    </div>
  );
}
