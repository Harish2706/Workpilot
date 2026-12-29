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

        <div className="flex max-w-full overflow-x-auto rounded-xl border border-[var(--wp-border)] bg-[var(--wp-surface)] p-1">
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
              className={`min-h-[38px] shrink-0 rounded-lg px-3 py-1.5 text-xs font-medium transition active:scale-[0.98] sm:min-h-[34px] sm:px-3.5 ${
                mode === id
                  ? 'bg-[var(--wp-accent-soft)] text-[var(--wp-accent)]'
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
          <div className="mx-auto max-w-2xl space-y-5 py-8 text-center">
            <p className="text-base text-neutral-600">
              Open a PDF to view, zoom, rearrange, rotate, or delete pages—or open an image to crop and clean its background.
            </p>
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
              className={`cursor-pointer border-[3px] border-dashed border-[#171717] p-12 transition ${
                dragging ? 'bg-[#ceff75]' : 'bg-white hover:bg-[#ffdf38]/25'
              }`}
              style={{ boxShadow: '6px 6px 0 #171717' }}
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
              <p className="text-xl font-bold">Drop a PDF or image to open</p>
              <p className="font-mono-wp mt-2 text-xs text-neutral-500">PDF · PNG · JPG · WebP</p>
              <span className="wp-btn wp-btn-primary mt-6 inline-flex">Choose File</span>
            </div>
            {error && (
              <div role="alert" className="border-2 border-[#171717] bg-[#ff8d63] px-4 py-2 text-sm font-bold">
                {error}
              </div>
            )}
          </div>
        ) : (
          <div className="wp-card p-6">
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
        <div className="wp-card p-6">
          <SignatureStudio />
        </div>
      )}

      {mode === 'doc' && (
        <div className="wp-card p-6">
          <DocxEditorModal />
        </div>
      )}
    </div>
  );
}
