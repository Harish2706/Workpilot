import { useEffect, useState, type FormEvent } from 'react';
import { submitFeedback } from '../api/feedback';
import { trackEvent } from '../utils/analytics';

interface FeedbackModalProps {
  open: boolean;
  onClose: () => void;
}

const MAX_LEN = 1000;

export function FeedbackModal({ open, onClose }: FeedbackModalProps) {
  const [rating, setRating] = useState<number | null>(null);
  const [message, setMessage] = useState('');
  const [website, setWebsite] = useState(''); // hidden honeypot
  const [submitting, setSubmitting] = useState(false);
  const [submitted, setSubmitted] = useState(false);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    if (!open) return;
    const onKey = (e: KeyboardEvent) => {
      if (e.key === 'Escape') onClose();
    };
    window.addEventListener('keydown', onKey);
    return () => window.removeEventListener('keydown', onKey);
  }, [open, onClose]);

  useEffect(() => {
    if (!open) {
      setError(null);
      setSubmitted(false);
    }
  }, [open]);

  if (!open) return null;

  async function handleSubmit(e: FormEvent) {
    e.preventDefault();
    setError(null);
    const trimmed = message.trim();
    if (!trimmed) {
      setError('Please write a short comment or suggestion.');
      return;
    }
    if (trimmed.length > MAX_LEN) {
      setError(`Keep it under ${MAX_LEN} characters.`);
      return;
    }
    setSubmitting(true);
    try {
      await submitFeedback({
        rating,
        message: trimmed,
        pageUrl: `${window.location.pathname}${window.location.search}`,
        website,
      });
      trackEvent('feedback_submitted', { rating: rating ?? 0, source: 'modal' });
      setSubmitted(true);
      setMessage('');
      setRating(null);
      setWebsite('');
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Could not send comment. Please try again.');
    } finally {
      setSubmitting(false);
    }
  }

  return (
    <div
      role="dialog"
      aria-modal="true"
      aria-labelledby="feedback-modal-title"
      onClick={onClose}
      className="wp-sheet-backdrop fixed inset-0 z-50 flex items-end justify-center p-0 sm:items-center sm:p-4"
    >
      <div
        onClick={(e) => e.stopPropagation()}
        className="wp-bottom-sheet w-full max-w-md rounded-t-2xl border border-[var(--wp-border)] bg-[var(--wp-surface)] p-5 pb-7 sm:rounded-xl sm:p-6"
        style={{
          paddingBottom: 'calc(1.5rem + env(safe-area-inset-bottom, 0px))',
        }}
      >
        <div aria-hidden="true" className="mx-auto mb-3 h-1 w-9 rounded-full bg-[var(--wp-border-strong)] sm:hidden" />
        <div className="flex items-start justify-between gap-3">
          <div>
            <h2 id="feedback-modal-title" className="text-lg font-semibold tracking-tight">
              Suggestions &amp; Comments
            </h2>
            <p className="mt-1 text-xs text-[var(--wp-text-muted)]">
              Private feedback — only visible to the developer.
            </p>
          </div>
          <button
            type="button"
            onClick={onClose}
            aria-label="Close suggestions dialog"
            className="grid h-10 w-10 shrink-0 place-items-center rounded-lg border border-[var(--wp-border)] bg-[var(--wp-surface)] text-sm text-[var(--wp-text-muted)] transition active:scale-[0.96] hover:bg-[var(--wp-surface-hover)] hover:text-[var(--wp-text)]"
          >
            ×
          </button>
        </div>

        {submitted ? (
          <div className="mt-6 space-y-4">
            <div className="border-2 border-[#171717] bg-[#ceff75] p-4 text-sm font-bold">
              Thanks! Your comment was sent.
            </div>
            <button
              type="button"
              onClick={onClose}
              className="wp-btn wp-btn-primary w-full"
            >
              Done
            </button>
          </div>
        ) : (
          <form onSubmit={(e) => void handleSubmit(e)} className="mt-5 space-y-4">
            {/* Optional 1-5 star selector */}
            <div>
              <span className="font-mono-wp block text-[11px] font-bold uppercase text-neutral-600">
                Rating (optional)
              </span>
              <div className="mt-2 flex items-center gap-2">
                {[1, 2, 3, 4, 5].map((star) => {
                  const active = rating !== null && star <= rating;
                  return (
                    <button
                      key={star}
                      type="button"
                      onClick={() => setRating((prev) => (prev === star ? null : star))}
                      aria-label={`Rate ${star} out of 5`}
                      aria-pressed={active}
                      className={`grid h-11 w-11 place-items-center border-2 border-[#171717] text-lg transition ${
                        active
                          ? 'bg-[#ffdf38] font-bold'
                          : 'bg-white text-neutral-500 hover:bg-neutral-100'
                      }`}
                    >
                      {active ? '★' : '☆'}
                    </button>
                  );
                })}
              </div>
            </div>

            {/* Comment textarea */}
            <div>
              <div className="flex items-center justify-between">
                <label
                  htmlFor="feedback-message"
                  className="font-mono-wp text-[11px] font-bold uppercase text-neutral-600"
                >
                  Your suggestion or comment
                </label>
                <span className="font-mono-wp text-[11px] text-neutral-500">
                  {message.length} / {MAX_LEN}
                </span>
              </div>
              <textarea
                id="feedback-message"
                rows={4}
                maxLength={MAX_LEN}
                value={message}
                onChange={(e) => setMessage(e.target.value)}
                placeholder="Tell us what works great, what felt confusing, or a feature you'd love next…"
                className="wp-input mt-2 resize-y"
                required
              />
            </div>

            {/* Hidden honeypot field for spam bots */}
            <div
              aria-hidden="true"
              style={{
                position: 'absolute',
                left: '-9999px',
                width: '1px',
                height: '1px',
                overflow: 'hidden',
              }}
            >
              <label htmlFor="feedback-website">Website</label>
              <input
                id="feedback-website"
                name="website"
                type="text"
                tabIndex={-1}
                autoComplete="off"
                value={website}
                onChange={(e) => setWebsite(e.target.value)}
              />
            </div>

            {error && (
              <div
                role="alert"
                className="border-2 border-[#171717] bg-[#ff8d63] px-3 py-2 text-xs font-bold"
              >
                {error}
              </div>
            )}

            <button
              type="submit"
              disabled={submitting || !message.trim()}
              className="wp-btn wp-btn-primary w-full"
            >
              {submitting ? 'Sending…' : 'Send Suggestion'}
            </button>
          </form>
        )}
      </div>
    </div>
  );
}
