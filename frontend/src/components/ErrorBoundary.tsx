import { Component, type ErrorInfo, type ReactNode } from 'react';

interface ErrorBoundaryProps {
  children: ReactNode;
}

interface ErrorBoundaryState {
  hasError: boolean;
  isChunkError: boolean;
}

const CHUNK_RELOAD_KEY = 'wp_chunk_reload_at';

function isChunkLoadError(error: Error): boolean {
  const msg = error?.message ?? '';
  return /chunk|dynamically imported module|loading css|failed to fetch dynamically/i.test(msg);
}

export class ErrorBoundary extends Component<ErrorBoundaryProps, ErrorBoundaryState> {
  state: ErrorBoundaryState = { hasError: false, isChunkError: false };

  static getDerivedStateFromError(error: Error): ErrorBoundaryState {
    return { hasError: true, isChunkError: isChunkLoadError(error) };
  }

  componentDidCatch(error: Error, _info: ErrorInfo) {
    // Auto-reload once on stale deploy chunk mismatch (never loops).
    if (!isChunkLoadError(error)) return;
    try {
      const last = Number(window.sessionStorage.getItem(CHUNK_RELOAD_KEY) || '0');
      if (Date.now() - last > 15000) {
        window.sessionStorage.setItem(CHUNK_RELOAD_KEY, String(Date.now()));
        window.location.reload();
      }
    } catch {
      // sessionStorage unavailable; fall through to friendly recovery card.
    }
  }

  render() {
    if (!this.state.hasError) {
      return this.props.children;
    }
    return (
      <div
        data-nosnippet
        className="flex min-h-dvh items-center justify-center bg-[var(--wp-canvas)] p-4 text-[var(--wp-text)]"
      >
        <div className="wp-card w-full max-w-md space-y-4 p-6">
          <span className="wp-badge-indigo font-mono-wp inline-block px-2.5 py-0.5 text-[11px] font-medium uppercase">
            {this.state.isChunkError ? 'Update Available' : 'Temporary Issue'}
          </span>
          <h2 className="text-xl font-semibold tracking-tight">
            {this.state.isChunkError
              ? 'Loading the latest version'
              : 'This view ran into a hiccup'}
          </h2>
          <p className="text-sm text-[var(--wp-text-muted)]">
            {this.state.isChunkError
              ? 'Please refresh to open the updated workspace.'
              : 'Your uploaded workspace files are safe. Refresh to continue.'}
          </p>
          <button
            type="button"
            onClick={() => window.location.reload()}
            className="wp-btn wp-btn-primary w-full"
          >
            Refresh Page
          </button>
        </div>
      </div>
    );
  }
}
