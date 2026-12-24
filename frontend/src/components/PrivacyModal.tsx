import { useEffect } from 'react';

interface PrivacyModalProps {
  open: boolean;
  onClose: () => void;
}

export function PrivacyModal({ open, onClose }: PrivacyModalProps) {
  useEffect(() => {
    if (!open) return;
    const onKey = (e: KeyboardEvent) => {
      if (e.key === 'Escape') onClose();
    };
    window.addEventListener('keydown', onKey);
    return () => window.removeEventListener('keydown', onKey);
  }, [open, onClose]);

  if (!open) return null;

  return (
    <div
      role="dialog"
      aria-modal="true"
      aria-labelledby="privacy-modal-title"
      onClick={onClose}
      className="fixed inset-0 z-50 flex items-end justify-center bg-[#171717]/45 p-0 sm:items-center sm:p-4"
    >
      <div
        onClick={(e) => e.stopPropagation()}
        className="max-h-[85vh] w-full max-w-lg overflow-y-auto border-[3px] border-[#171717] bg-[#fffdf5] p-5 pb-7 sm:p-6"
        style={{
          boxShadow: '6px 6px 0 #171717',
          paddingBottom: 'calc(1.5rem + env(safe-area-inset-bottom, 0px))',
        }}
      >
        <div className="flex items-start justify-between gap-3">
          <div>
            <h2 id="privacy-modal-title" className="text-xl font-bold tracking-tight">
              Privacy &amp; Safety
            </h2>
            <p className="mt-1 text-xs text-neutral-600">
              How WorkPilot keeps your files and text private.
            </p>
          </div>
          <button
            type="button"
            onClick={onClose}
            aria-label="Close privacy dialog"
            className="grid h-9 w-9 shrink-0 place-items-center border-2 border-[#171717] bg-white text-sm font-bold hover:bg-neutral-100"
          >
            ×
          </button>
        </div>

        <ul className="mt-5 space-y-3 text-xs leading-relaxed text-neutral-800">
          <li className="border-2 border-[#171717] bg-white p-3">
            <strong>Processed inside your browser:</strong> Form Agent (Paste Text), Signature
            extraction, OCR, QR, Password generator, JSON formatter, Diff checker, Checksum, GIF
            maker, Word counter, and Text redactor never upload your content to any server.
          </li>
          <li className="border-2 border-[#171717] bg-white p-3">
            <strong>Quick Drop encryption:</strong> When you set a passphrase, payloads are encrypted
            with PBKDF2-SHA256 + AES-256-GCM before storage. The passphrase is never saved—nobody
            (including the developer) can unlock it without your passphrase.
          </li>
          <li className="border-2 border-[#171717] bg-white p-3">
            <strong>Temporary file processing:</strong> Files uploaded for PDF/Office conversions
            are isolated to your random browser workspace ID, never stored inside PostgreSQL, and
            automatically purged after 2 hours (intermediate files are deleted right after each run).
            PDF passwords are redacted before logging.
          </li>
          <li className="border-2 border-[#171717] bg-white p-3">
            <strong>No invasive analytics:</strong> Session recording and autocapture are disabled,
            Do Not Track is respected, and Quick Drop share codes are stripped before any pageview
            event is sent.
          </li>
        </ul>

        <button type="button" onClick={onClose} className="wp-btn wp-btn-primary mt-5 w-full">
          Got it
        </button>
      </div>
    </div>
  );
}
