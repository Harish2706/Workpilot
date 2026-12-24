import { useRef, useState } from 'react';
import { DocxEditorModal } from '../components/DocxEditorModal';
import { ImageVisualEditor } from '../components/ImageVisualEditor';
import { PdfVisualEditor } from '../components/PdfVisualEditor';
import { SignatureStudio } from '../components/SignatureStudio';

type StudioMode = 'edit' | 'sign' | 'doc';

export function StudioPage() {
  const [mode, setMode] = useState<StudioMode>('edit');
  const [file, setFile] = useState<File | null>(null);
  const [dragging, setDragging] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const inputRef = useRef<HTMLInputElement>(null);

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
    <div className="mx-auto max-w-6xl space-y-6 px-6 py-8">
      <div className="flex flex-wrap items-center justify-between gap-4">
        <h1 className="text-3xl font-bold tracking-tight">Studio</h1>

        <div className="inline-flex border-2 border-[#171717] bg-white">
          {(
            [
              ['edit', 'PDF & Image'],
              ['sign', 'Sign PDF'],
              ['doc', 'Edit Word / PDF'],
            ] as [StudioMode, string][]
          ).map(([id, label], idx) => (
            <button
              key={id}
              type="button"
              onClick={() => setMode(id)}
              className={`px-4 py-2 text-xs font-bold transition ${
                idx > 0 ? 'border-l-2 border-[#171717]' : ''
              } ${mode === id ? 'bg-[#ffdf38]' : 'hover:bg-neutral-100'}`}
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
