import { useEffect, useRef, useState } from 'react';
import { DocxEditorModal } from '../components/DocxEditorModal';
import { ImageVisualEditor } from '../components/ImageVisualEditor';
import { PdfVisualEditor } from '../components/PdfVisualEditor';
import { PortalResizerPanel } from '../components/PortalResizerPanel';
import { ScanToPdfPanel } from '../components/ScanToPdfPanel';
import { SignatureStudio } from '../components/SignatureStudio';
import type { CreateDropResponse } from '../types';

export type StudioMode = 'edit' | 'scan' | 'resizer' | 'sign' | 'doc';

interface StudioPageProps {
  initialMode?: StudioMode;
  initialResizerPreset?: string;
  initialFile?: File | null;
  onInitialConsumed?: () => void;
  onDropCreated?: (drop: CreateDropResponse) => void;
}

export function StudioPage({
  initialMode,
  initialResizerPreset,
  initialFile,
  onInitialConsumed,
  onDropCreated,
}: StudioPageProps) {
  const [mode, setMode] = useState<StudioMode>(initialMode ?? 'edit');
  const [file, setFile] = useState<File | null>(null);
  const [pendingScanFile, setPendingScanFile] = useState<File | null>(null);
  const [pendingResizerFile, setPendingResizerFile] = useState<File | null>(null);
  const [dragging, setDragging] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const inputRef = useRef<HTMLInputElement>(null);

  useEffect(() => {
    if (initialMode) {
      setMode(initialMode);
    }
  }, [initialMode]);

  useEffect(() => {
    if (!initialFile) return;
    const targetMode = initialMode ?? mode;
    if (targetMode === 'scan') {
      setMode('scan');
      setPendingScanFile(initialFile);
      onInitialConsumed?.();
    } else if (targetMode === 'resizer') {
      setMode('resizer');
      setPendingResizerFile(initialFile);
      onInitialConsumed?.();
    } else {
      setMode('edit');
      openFile(initialFile);
      onInitialConsumed?.();
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [initialFile, initialMode]);

  const isPdf = file !== null && (file.type === 'application/pdf' || /\.pdf$/i.test(file.name));
  const isImage =
    file !== null &&
    (file.type.startsWith('image/') || /\.(png|jpe?g|webp)$/i.test(file.name));

  function openFile(picked: File | null) {
    setError(null);
    if (!picked) return;
    const okPdf = picked.type === 'application/pdf' || /\.pdf$/i.test(picked.name);
    const okImg =
      picked.type.startsWith('image/') || /\.(png|jpe?g|webp)$/i.test(picked.name);
    if (!okPdf && !okImg) {
      setError('Drop a PDF or an image (PNG, JPG, WebP) to edit visually.');
      return;
    }
    setFile(picked);
  }

  return (
    <div className="mx-auto max-w-6xl space-y-6 px-4 py-6 sm:px-6 sm:py-8">
      <div className="flex flex-col gap-3 sm:flex-row sm:items-center sm:justify-between">
        <h1 className="text-2xl font-semibold tracking-tight sm:text-3xl">Studio</h1>

        <div className="flex max-w-full gap-1 overflow-x-auto rounded-xl border border-[var(--wp-border-strong)] bg-[var(--wp-surface)] p-1">
          {(
            [
              ['edit', 'PDF & Image'],
              ['scan', 'Scan to PDF'],
              ['resizer', 'Photo / Sign'],
              ['sign', 'Sign PDF'],
              ['doc', 'Edit Doc'],
            ] as [StudioMode, string][]
          ).map(([id, label]) => (
            <button
              key={id}
              type="button"
              onClick={() => setMode(id)}
              className={`min-h-[38px] shrink-0 rounded-lg px-3.5 py-1.5 text-xs font-semibold transition active:scale-[0.98] sm:min-h-[34px] sm:px-4 ${
                mode === id
                  ? 'bg-[var(--wp-accent)] text-[var(--wp-accent-fg)] shadow-sm'
                  : 'text-[var(--wp-text-muted)] hover:bg-[var(--wp-surface-hover)] hover:text-[var(--wp-text)]'
              }`}
            >
              {label}
            </button>
          ))}
        </div>
      </div>

      {mode === 'edit' && (
        !file ? (
          <div className="mx-auto flex min-h-[58dvh] max-w-2xl flex-col items-center justify-center py-8">
            <div
              role="button"
              tabIndex={0}
              onClick={() => inputRef.current?.click()}
              onKeyDown={(e) => {
                if (e.key === 'Enter' || e.key === ' ') {
                  e.preventDefault();
                  inputRef.current?.click();
                }
              }}
              onDragOver={(e) => {
                e.preventDefault();
                setDragging(true);
              }}
              onDragLeave={() => setDragging(false)}
              onDrop={(e) => {
                e.preventDefault();
                setDragging(false);
                openFile(e.dataTransfer.files?.[0] ?? null);
              }}
              className={`wp-drop-hero flex w-full cursor-pointer flex-col items-center px-6 py-14 text-center sm:px-12 sm:py-16 ${
                dragging ? 'wp-drop-hero-active' : ''
              }`}
            >
              <input
                ref={inputRef}
                type="file"
                accept=".pdf,.png,.jpg,.jpeg,.webp,application/pdf,image/png,image/jpeg,image/webp"
                className="hidden"
                onChange={(e) => {
                  openFile(e.target.files?.[0] ?? null);
                  e.target.value = '';
                }}
              />

              <div
                aria-hidden="true"
                className="wp-drop-icon mb-6 grid h-16 w-16 place-items-center rounded-2xl text-2xl"
              >
                ✦
              </div>

              <h2 className="text-2xl font-bold tracking-tight sm:text-3xl">
                Drop a PDF or image to edit
              </h2>
              <p className="mt-2 max-w-md text-sm text-[var(--wp-text-muted)]">
                PDF, PNG, JPG, WebP — rearrange pages, zoom, crop, or clean backgrounds
              </p>

              <div className="mt-7 flex flex-wrap items-center justify-center gap-3">
                <span className="wp-btn wp-btn-primary">Choose file</span>
                <span className="flex items-center gap-1.5 text-xs text-[var(--wp-text-muted)]">
                  <span>or paste</span>
                  <kbd className="wp-kbd">Ctrl</kbd>
                  <kbd className="wp-kbd">V</kbd>
                </span>
              </div>

              <p className="mt-6 inline-flex items-center gap-1.5 text-xs text-[var(--wp-text-muted)]">
                <span aria-hidden="true" className="h-2 w-2 rounded-full bg-[#10B981]" />
                <span>Your files stay on this device</span>
              </p>
            </div>

            {error && (
              <div role="alert" className="wp-badge-rose mt-4 w-full px-4 py-2.5 text-center text-xs font-medium">
                {error}
              </div>
            )}
          </div>
        ) : (
          <div className="wp-card p-4 sm:p-6">
            {isPdf && <PdfVisualEditor initialFile={file} onClose={() => setFile(null)} />}
            {isImage && <ImageVisualEditor initialFile={file} onClose={() => setFile(null)} />}
          </div>
        )
      )}

      {mode === 'scan' && (
        <div className="wp-card p-5 sm:p-6">
          <ScanToPdfPanel
            initialImageFile={pendingScanFile}
            onInitialConsumed={() => setPendingScanFile(null)}
            onDropCreated={onDropCreated}
          />
        </div>
      )}

      {mode === 'resizer' && (
        <div className="wp-card p-5 sm:p-6">
          <PortalResizerPanel
            initialImageFile={pendingResizerFile}
            initialPreset={initialResizerPreset}
            onInitialConsumed={() => setPendingResizerFile(null)}
            onDropCreated={onDropCreated}
          />
        </div>
      )}

      {mode === 'sign' && (
        <div className="wp-card p-4 sm:p-6">
          <SignatureStudio />
        </div>
      )}

      {mode === 'doc' && (
        <div className="wp-card p-4 sm:p-6">
          <DocxEditorModal />
        </div>
      )}
    </div>
  );
}
