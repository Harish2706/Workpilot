export interface EdgeExtensionCtaProps {
  /** Optional class name for outer wrapper. */
  className?: string;
}

export function EdgeExtensionCta({ className = '' }: EdgeExtensionCtaProps) {
  return (
    <div className={`space-y-3 ${className}`.trim()}>
      <div className="flex flex-wrap items-center gap-2">
        <a
          href="/downloads/workpilot-form-assist.zip"
          download="workpilot-form-assist.zip"
          className="wp-btn wp-btn-primary py-2 text-xs"
        >
          Download Extension (.zip)
        </a>
      </div>

      <ol className="list-decimal space-y-1 pl-5 text-xs text-neutral-700">
        <li>
          Download and unzip <code className="font-mono-wp font-semibold">workpilot-form-assist.zip</code>.
        </li>
        <li>
          Open <code className="font-mono-wp">chrome://extensions</code> (or{' '}
          <code className="font-mono-wp">edge://extensions</code> /{' '}
          <code className="font-mono-wp">brave://extensions</code>).
        </li>
        <li>
          Turn on <strong>Developer mode</strong> (top-right toggle).
        </li>
        <li>
          Click <strong>Load unpacked</strong> and select the unzipped folder.
        </li>
      </ol>
    </div>
  );
}
