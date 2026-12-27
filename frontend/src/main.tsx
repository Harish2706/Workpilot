import { PostHogProvider } from '@posthog/react';
import posthog from 'posthog-js';
import { StrictMode } from 'react';
import { createRoot } from 'react-dom/client';
import App from './App.tsx';
import { ErrorBoundary } from './components/ErrorBoundary.tsx';
import './index.css';

const posthogToken = import.meta.env.VITE_POSTHOG_PROJECT_TOKEN?.trim();
const posthogHost = import.meta.env.VITE_POSTHOG_HOST?.trim() || 'https://us.i.posthog.com';

if (posthogToken) {
  posthog.init(posthogToken, {
    api_host: posthogHost,
    capture_pageview: true,
    capture_pageleave: true,
    // Strict privacy-first settings: never record screens, form inputs, or Quick Drop share codes.
    autocapture: false,
    disable_session_recording: true,
    mask_all_text: true,
    mask_all_element_attributes: true,
    respect_dnt: true,
    person_profiles: 'identified_only',
    sanitize_properties: (props) => {
      const cleaned = { ...props };
      for (const key of ['$current_url', '$pathname', '$referrer']) {
        if (typeof cleaned[key] === 'string') {
          cleaned[key] = cleaned[key]
            .replace(/([?&]code=)[^&#]+/gi, '$1[REDACTED]')
            .replace(/(\/d\/)[^/?#]+/gi, '$1[REDACTED]');
        }
      }
      return cleaned;
    },
  });
}

const appTree = (
  <ErrorBoundary>
    <App />
  </ErrorBoundary>
);

createRoot(document.getElementById('root')!).render(
  <StrictMode>
    {posthogToken ? <PostHogProvider client={posthog}>{appTree}</PostHogProvider> : appTree}
  </StrictMode>,
);
