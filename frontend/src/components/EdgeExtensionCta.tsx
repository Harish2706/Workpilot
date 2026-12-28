import { useEffect, useState } from 'react';

export const EDGE_EXT_CLICKED_KEY = 'wp_edge_ext_clicked_v1';

function readEdgeExtClicked(): boolean {
  try {
    return window.localStorage.getItem(EDGE_EXT_CLICKED_KEY) === 'true';
  } catch {
    return false;
  }
}

function persistEdgeExtClicked(): void {
  try {
    window.localStorage.setItem(EDGE_EXT_CLICKED_KEY, 'true');
  } catch {
    // ignore restricted storage errors
  }
}

function hasInstalledQueryFlag(): boolean {
  try {
    return new URLSearchParams(window.location.search).get('installed') === 'true';
  } catch {
    return false;
  }
}

function isBridgePresent(): boolean {
  try {
    return document.documentElement.getAttribute('data-wp-assist-bridge') === '1';
  } catch {
    return false;
  }
}

export interface EdgeExtensionCtaProps {
  /** True when rendered on /forms (FormAgentPage). */
  onFormsPage?: boolean;
  /** True when the user already has a saved/active form session state. */
  hasActiveFormSession?: boolean;
  /** Optional target Google Form URL when already on /forms. */
  targetFormUrl?: string;
  /** Optional callback to navigate to /forms inside the SPA without full reload. */
  onNavigateToForms?: () => void;
  /** Optional class name for outer wrapper. */
  className?: string;
}

export function EdgeExtensionCta({
  onFormsPage = false,
  hasActiveFormSession = false,
  targetFormUrl,
  onNavigateToForms,
  className = '',
}: EdgeExtensionCtaProps) {
  const edgeStoreUrl = import.meta.env.VITE_EDGE_ADDONS_URL?.trim() || '';
  const chromeStoreUrl = import.meta.env.VITE_CHROME_WEBSTORE_URL?.trim() || '';
  const validTargetFormUrl =
    targetFormUrl && /^https:\/\/docs\.google\.com\/forms\//i.test(targetFormUrl.trim())
      ? targetFormUrl.trim()
      : '';

  const [isReturning, setIsReturning] = useState<boolean>(() => {
    const detected =
      readEdgeExtClicked() ||
      hasInstalledQueryFlag() ||
      hasActiveFormSession ||
      isBridgePresent();
    if (detected) {
      persistEdgeExtClicked();
    }
    return detected;
  });

  // Sync persistence if ?installed=true, active session, or bridge appears after mount.
  useEffect(() => {
    if (hasInstalledQueryFlag() || hasActiveFormSession || isBridgePresent()) {
      persistEdgeExtClicked();
      setIsReturning(true);
    }
  }, [hasActiveFormSession]);

  function goToForms() {
    if (onNavigateToForms) {
      onNavigateToForms();
      return;
    }
    window.location.assign('/forms');
  }

  function handlePrimaryClick() {
    if (!isReturning) {
      persistEdgeExtClicked();
      setIsReturning(true);
      if (edgeStoreUrl) {
        window.open(edgeStoreUrl, '_blank', 'noopener,noreferrer');
      } else {
        goToForms();
      }
      return;
    }

    if (onFormsPage && validTargetFormUrl) {
      window.open(validTargetFormUrl, '_blank', 'noopener,noreferrer');
      return;
    }
    goToForms();
  }

  return (
    <div className={`flex flex-wrap items-center gap-2 ${className}`.trim()}>
      <button
        type="button"
        onClick={handlePrimaryClick}
        className="wp-btn wp-btn-primary py-2 text-xs"
      >
        {isReturning ? 'Open Form Assist' : 'Get WorkPilot Form Assist for Edge'}
      </button>

      {isReturning && edgeStoreUrl && (
        <a
          href={edgeStoreUrl}
          target="_blank"
          rel="noopener noreferrer"
          className="font-mono-wp text-[11px] font-bold text-neutral-600 underline hover:text-[#171717]"
        >
          Edge Store listing
        </a>
      )}

      {!isReturning && chromeStoreUrl && (
        <a
          href={chromeStoreUrl}
          target="_blank"
          rel="noopener noreferrer"
          className="wp-btn wp-btn-secondary py-2 text-xs"
        >
          Chrome Web Store
        </a>
      )}
    </div>
  );
}
