import { Component, type ErrorInfo, type ReactNode } from 'react';

interface ErrorBoundaryProps {
  children: ReactNode;
}

interface ErrorBoundaryState {
  hasError: boolean;
  isChunkError: boolean;
}

export class ErrorBoundary extends Component<ErrorBoundaryProps, ErrorBoundaryState> {
  state: ErrorBoundaryState = { hasError: false, isChunkError: false };

  static getDerivedStateFromError(error: Error): ErrorBoundaryState {
    const msg = error?.message ?? '';
    const isChunkError =
      /chunk|dynamically imported module|loading css|import\(/i.test(msg);
    return { hasError: true, isChunkError };
  }

  componentDidCatch(_error: Error, _info: ErrorInfo) {
    // Keep console clean in production; user sees friendly recovery card.
  }

  render() {
    if (!this.state.hasError) {
      return this.props.children;
    }
    return (
      <div className="flex min-h-screen items-center justify-center bg-[#fffdf5] p-6 text-[#171717]">
        <div
          className="w-full max-w-md space-y-4 border-[3px] border-[#171717] bg-white p-6"
          style={{ boxShadow: '6px 6px 0 #171717' }}
        >
          <span className="font-mono-wp inline-block border-2 border-[#171717] bg-[#ffdf38] px-2.5 py-0.5 text-[11px] font-bold uppercase">
            {this.state.isChunkError ? 'Update Available' : 'Something went wrong'}
          </span>
          <h1 className="text-2xl font-bold tracking-tight">
            {this.state.isChunkError
              ? 'A new version of WorkPilot is live'
              : 'This view ran into an unexpected hiccup'}
          </h1>
          <p className="text-sm text-neutral-700">
            {this.state.isChunkError
              ? 'Refresh the page to load the latest files cleanly.'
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
