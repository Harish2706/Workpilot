(function (root) {
  'use strict';

  const ALLOWED_ORIGINS = new Set(['https://workpilotwp.in', 'https://www.workpilotwp.in']);
  const BRIDGE_MESSAGE_TYPE = 'WORKPILOT_PROFILE_HANDOFF';
  const BRIDGE_ACK_TYPE = 'WORKPILOT_PROFILE_HANDOFF_ACK';
  const FORM_PLAN_MESSAGE_TYPE = 'WORKPILOT_FORM_PLAN_HANDOFF';
  const FORM_PLAN_ACK_TYPE = 'WORKPILOT_FORM_PLAN_ACK';
  const BRIDGE_PING_TYPE = 'WORKPILOT_BRIDGE_PING';
  const BRIDGE_PONG_TYPE = 'WORKPILOT_BRIDGE_PONG';
  const STORAGE_KEY_PROFILE = 'workpilot.assist.profile';
  const STORAGE_KEY_FORM_PLANS = 'workpilot.assist.formPlans';
  const MAX_STORED_FORM_PLANS = 15;

  function isAllowedOrigin(origin) {
    if (!origin || typeof origin !== 'string') return false;
    let parsed;
    try {
      parsed = new URL(origin);
    } catch {
      return false;
    }
    if (ALLOWED_ORIGINS.has(parsed.origin)) return true;
    // Allow strict loopback HTTP origins only (e.g., http://localhost:5173, http://127.0.0.1:4173)
    if (
      parsed.protocol === 'http:' &&
      (parsed.hostname === 'localhost' || parsed.hostname === '127.0.0.1') &&
      parsed.origin === `${parsed.protocol}//${parsed.host}`
    ) {
      return true;
    }
    return false;
  }

  function validateBridgeEnvelope(eventOrigin, data, schemaApi) {
    if (!isAllowedOrigin(eventOrigin)) {
      return { ok: false, error: 'Origin is not allowlisted for WorkPilot Form Assist.' };
    }
    if (!data || typeof data !== 'object' || data.type !== BRIDGE_MESSAGE_TYPE) {
      return { ok: false, ignored: true };
    }
    // Require explicit user gesture flag from the WorkPilot UI click handler
    if (data.userGesture !== true) {
      return { ok: false, error: 'Handoff rejected: explicit user gesture required.' };
    }
    if (!schemaApi || typeof schemaApi.validateProfile !== 'function') {
      return { ok: false, error: 'Schema validator unavailable.' };
    }
    const checked = schemaApi.validateProfile(data.payload);
    if (!checked.valid) {
      return { ok: false, error: checked.errors[0] || 'Invalid profile payload.' };
    }
    return { ok: true, profile: checked.profile, warnings: checked.warnings };
  }

  function validateFormPlanEnvelope(eventOrigin, data, schemaApi) {
    if (!isAllowedOrigin(eventOrigin)) {
      return { ok: false, error: 'Origin is not allowlisted for WorkPilot Form Assist.' };
    }
    if (!data || typeof data !== 'object' || data.type !== FORM_PLAN_MESSAGE_TYPE) {
      return { ok: false, ignored: true };
    }
    if (data.userGesture !== true) {
      return { ok: false, error: 'Handoff rejected: explicit user gesture required.' };
    }
    if (!schemaApi || typeof schemaApi.validateFormPlan !== 'function') {
      return { ok: false, error: 'Schema validator unavailable.' };
    }
    const checked = schemaApi.validateFormPlan(data.payload);
    if (!checked.valid) {
      return { ok: false, error: checked.errors[0] || 'Invalid form plan payload.' };
    }
    return { ok: true, plan: checked.plan, warnings: checked.warnings };
  }

  function attachBridgeListener() {
    if (typeof window === 'undefined' || !window.addEventListener) return;
    if (!isAllowedOrigin(window.location.origin)) return;
    if (document.documentElement) {
      document.documentElement.setAttribute('data-wp-assist-bridge', '1');
    }

    const schemaApi = root.WPAssistSchema;
    let lastGestureAt = 0;

    // Track genuine trusted user gestures (mouse, touch, or keyboard) so scripts cannot spoof handoff.
    const markGesture = (e) => {
      if (e.isTrusted) lastGestureAt = Date.now();
    };
    window.addEventListener('click', markGesture, true);
    window.addEventListener('pointerdown', markGesture, true);
    window.addEventListener(
      'keydown',
      (e) => {
        if (e.isTrusted && (e.key === 'Enter' || e.key === ' ')) lastGestureAt = Date.now();
      },
      true,
    );

    window.addEventListener('message', (event) => {
      if (event.source !== window) return;

      // 0. Lightweight liveness ping from WorkPilot UI
      if (event.data && typeof event.data === 'object' && event.data.type === BRIDGE_PING_TYPE) {
        if (isAllowedOrigin(event.origin)) {
          window.postMessage({ type: BRIDGE_PONG_TYPE, ok: true }, event.origin);
        }
        return;
      }

      // 1. Handle per-form reviewed answer plan handoff (works for EVERY normal Google Form!)
      const planResult = validateFormPlanEnvelope(event.origin, event.data, schemaApi);
      if (!planResult.ignored) {
        if (!planResult.ok) {
          window.postMessage({ type: FORM_PLAN_ACK_TYPE, ok: false, error: planResult.error }, event.origin);
          return;
        }
        if (Date.now() - lastGestureAt > 5000) {
          window.postMessage(
            { type: FORM_PLAN_ACK_TYPE, ok: false, error: 'Please click the Send button directly to authorize handoff.' },
            event.origin,
          );
          return;
        }
        if (typeof chrome === 'undefined' || !chrome.storage?.local) {
          window.postMessage(
            { type: FORM_PLAN_ACK_TYPE, ok: false, error: 'Extension storage unavailable.' },
            event.origin,
          );
          return;
        }
        chrome.storage.local.get([STORAGE_KEY_FORM_PLANS], (res) => {
          const current = (res && res[STORAGE_KEY_FORM_PLANS]) || {};
          current[planResult.plan.formId] = planResult.plan;
          // Keep storage bounded to the 15 most recently synced forms.
          const orderedIds = Object.keys(current).sort((a, b) =>
            String(current[b]?.updatedAt || '').localeCompare(String(current[a]?.updatedAt || '')),
          );
          const trimmed = {};
          for (const id of orderedIds.slice(0, MAX_STORED_FORM_PLANS)) {
            trimmed[id] = current[id];
          }
          chrome.storage.local.set({ [STORAGE_KEY_FORM_PLANS]: trimmed }, () => {
            const err = chrome.runtime?.lastError?.message;
            window.postMessage(
              err
                ? { type: FORM_PLAN_ACK_TYPE, ok: false, error: err }
                : {
                    type: FORM_PLAN_ACK_TYPE,
                    ok: true,
                    formId: planResult.plan.formId,
                    answerCount: planResult.plan.answers.length,
                    warnings: planResult.warnings,
                  },
              event.origin,
            );
          });
        });
        return;
      }

      // 2. Handle reusable profile handoff
      const result = validateBridgeEnvelope(event.origin, event.data, schemaApi);
      if (result.ignored) return;

      if (!result.ok) {
        window.postMessage({ type: BRIDGE_ACK_TYPE, ok: false, error: result.error }, event.origin);
        return;
      }

      // Require a real trusted click within the last 5 seconds
      if (Date.now() - lastGestureAt > 5000) {
        window.postMessage(
          { type: BRIDGE_ACK_TYPE, ok: false, error: 'Please click the Send button directly to authorize handoff.' },
          event.origin,
        );
        return;
      }

      if (typeof chrome === 'undefined' || !chrome.storage?.local) {
        window.postMessage(
          { type: BRIDGE_ACK_TYPE, ok: false, error: 'Extension storage unavailable.' },
          event.origin,
        );
        return;
      }

      chrome.storage.local.set(
        {
          [STORAGE_KEY_PROFILE]: result.profile,
          'workpilot.assist.updatedAt': new Date().toISOString(),
        },
        () => {
          const err = chrome.runtime?.lastError?.message;
          window.postMessage(
            err
              ? { type: BRIDGE_ACK_TYPE, ok: false, error: err }
              : {
                  type: BRIDGE_ACK_TYPE,
                  ok: true,
                  fieldCount: Object.keys(result.profile).length,
                  warnings: result.warnings,
                },
            event.origin,
          );
        },
      );
    });
  }

  const api = {
    BRIDGE_MESSAGE_TYPE,
    BRIDGE_ACK_TYPE,
    FORM_PLAN_MESSAGE_TYPE,
    FORM_PLAN_ACK_TYPE,
    BRIDGE_PING_TYPE,
    BRIDGE_PONG_TYPE,
    STORAGE_KEY_PROFILE,
    STORAGE_KEY_FORM_PLANS,
    isAllowedOrigin,
    validateBridgeEnvelope,
    validateFormPlanEnvelope,
  };

  root.WPAssistBridge = api;
  if (typeof module !== 'undefined' && module.exports) {
    module.exports = api;
  }

  // Auto-attach only inside browser extension content script context
  if (typeof chrome !== 'undefined' && chrome.storage?.local && typeof document !== 'undefined') {
    attachBridgeListener();
  }
})(typeof globalThis !== 'undefined' ? globalThis : window);
