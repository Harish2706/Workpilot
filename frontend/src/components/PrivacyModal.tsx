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
      className="wp-sheet-backdrop fixed inset-0 z-50 flex items-end justify-center p-0 sm:items-center sm:p-4"
    >
      <div
        onClick={(e) => e.stopPropagation()}
        className="wp-bottom-sheet max-h-[85dvh] w-full max-w-lg overflow-y-auto rounded-t-2xl border border-[var(--wp-border)] bg-[var(--wp-surface)] p-5 pb-7 sm:rounded-xl sm:p-6"
        style={{
          paddingBottom: 'calc(1.5rem + env(safe-area-inset-bottom, 0px))',
        }}
      >
        <div aria-hidden="true" className="mx-auto mb-3 h-1 w-9 rounded-full bg-[var(--wp-border-strong)] sm:hidden" />
        <div className="flex items-start justify-between gap-3">
          <div>
            <h2 id="privacy-modal-title" className="text-lg font-semibold tracking-tight">
              Privacy &amp; Safety
            </h2>
            <p className="mt-1 text-xs text-[var(--wp-text-muted)]">
              How WorkPilot keeps your files and text private.
            </p>
          </div>
          <button
            type="button"
            onClick={onClose}
            aria-label="Close privacy dialog"
            className="grid h-10 w-10 shrink-0 place-items-center rounded-lg border border-[var(--wp-border)] bg-[var(--wp-surface)] text-sm text-[var(--wp-text-muted)] transition active:scale-[0.96] hover:bg-[var(--wp-surface-hover)] hover:text-[var(--wp-text)]"
          >
            ×
          </button>
        </div>

        <ul className="mt-5 divide-y divide-[var(--wp-border)] rounded-xl border border-[var(--wp-border)] bg-[var(--wp-canvas)] text-xs leading-relaxed text-[var(--wp-text)]">
          <li className="p-3.5">
            <strong>Processed inside your browser:</strong> Form Agent (Paste Text), Signature
            extraction, OCR, QR, Password generator, JSON formatter, Diff checker, Checksum, GIF
            maker, Word counter, and Text redactor never upload your content to any server.
          </li>
          <li className="p-3.5">
            <strong>Quick Drop encryption:</strong> When you set a passphrase, payloads are encrypted
            with PBKDF2-SHA256 + AES-256-GCM before storage. The passphrase is never saved—nobody
            (including the developer) can unlock it without your passphrase.
          </li>
          <li className="p-3.5">
            <strong>Temporary file processing:</strong> Files uploaded for PDF/Office conversions
            are isolated to your random browser workspace ID, never stored inside PostgreSQL, and
            automatically purged after 2 hours (intermediate files are deleted right after each run).
            PDF passwords are redacted before logging.
          </li>
          <li className="p-3.5">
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
