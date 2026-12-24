import posthog from 'posthog-js';

type EventName =
  | 'workpilot_flow_started'
  | 'workpilot_flow_succeeded'
  | 'workpilot_flow_failed'
  | 'feedback_submitted';

/** Safe, non-blocking PostHog event wrapper — never throws and never sends personal file contents. */
export function trackEvent(
  name: EventName,
  props?: Record<string, string | number | boolean | null | undefined>,
): void {
  try {
    if (!import.meta.env.VITE_POSTHOG_PROJECT_TOKEN?.trim()) {
      return;
    }
    posthog.capture(name, props);
  } catch {
    // Analytics must never interrupt user flows.
  }
}
