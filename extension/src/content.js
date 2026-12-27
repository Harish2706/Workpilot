(function (root) {
  'use strict';

  const STORAGE_KEY_PROFILE = 'workpilot.assist.profile';
  const STORAGE_KEY_FORM_PLANS = 'workpilot.assist.formPlans';
  const STORAGE_KEY_SETTINGS = 'workpilot.assist.settings';
  const STORAGE_KEY_DISMISSED = 'workpilot.assist.dismissed';

  const matcher = root.WPAssistMatcher;
  const adapter = root.WPAssistGoogleForms;
  const ui = root.WPAssistUI;

  if (!matcher || !adapter || !ui) return;

  const formId = adapter.getFormId(window.location);
  const mountedByBlock = new WeakMap();
  const undoStack = [];
  let activeProfile = null;
  let activeFormPlan = null;
  let tabAcceptEnabled = false;
  let lastFocusedController = null;
  let debounceTimer = null;

  function sessionDismissKey(questionIndex) {
    return `wp.assist.dismiss.${formId}.${questionIndex}`;
  }

  function isDismissedInSession(questionIndex) {
    try {
      return window.sessionStorage.getItem(sessionDismissKey(questionIndex)) === '1';
    } catch {
      return false;
    }
  }

  function markDismissed(questionIndex, label) {
    try {
      window.sessionStorage.setItem(sessionDismissKey(questionIndex), '1');
    } catch {
      // ignore storage errors
    }
    // Also record in chrome.storage.local per-form dismissal list so popup can display/reset it.
    if (typeof chrome !== 'undefined' && chrome.storage?.local) {
      chrome.storage.local.get([STORAGE_KEY_DISMISSED], (res) => {
        const all = (res && res[STORAGE_KEY_DISMISSED]) || {};
        const list = Array.isArray(all[formId]) ? all[formId] : [];
        if (!list.some((item) => item.index === questionIndex)) {
          list.push({ index: questionIndex, label: String(label || '').slice(0, 60) });
          all[formId] = list;
          chrome.storage.local.set({ [STORAGE_KEY_DISMISSED]: all });
        }
      });
    }
  }

  function clearAllBars() {
    document.querySelectorAll('[data-wp-assist-host="1"]').forEach((n) => n.remove());
  }

  function scanAndMount() {
    const hasProfile = activeProfile && Object.keys(activeProfile).length > 0;
    const hasPlan = activeFormPlan && Array.isArray(activeFormPlan.answers) && activeFormPlan.answers.length > 0;
    if (!hasProfile && !hasPlan) return;
    const questions = adapter.discoverQuestions(document);

    for (const q of questions) {
      // WeakMap guard guarantees zero duplicate suggestion bars across dynamic section mutations.
      if (mountedByBlock.has(q.block)) continue;
      if (isDismissedInSession(q.index)) continue;

      if (q.control.type === 'unsafe') {
        const bar = ui.mountSuggestionBar(
          q.block,
          { mode: 'manual', note: q.control.reason, value: '', confidence: 0, canUndo: false, tabAccept: false },
          {
            onAccept: () => {},
            onUndo: () => {},
            onReject: () => {
              markDismissed(q.index, q.label);
              bar.destroy();
            },
          },
        );
        mountedByBlock.set(q.block, { question: q, bar, match: null, prevValue: null });
        continue;
      }

      // Skip already-filled inputs so we never silently overwrite user edits.
      if (adapter.isAlreadyFilled(q.control)) continue;

      // Priority 1: exact reviewed answer synced from WorkPilot Form Agent for THIS Google Form
      let match = hasPlan
        ? matcher.matchLabelToFormPlan(q.label, activeFormPlan)
        : { tier: 'skip' };
      // Priority 2: fall back to reusable local profile for remaining fields
      if (match.tier === 'skip' && hasProfile) {
        match = matcher.matchLabelToProfile(q.label, activeProfile);
      }
      if (match.tier === 'skip') continue;

      const isChoice = q.control.type === 'radio' || q.control.type === 'checkbox' || q.control.type === 'dropdown';
      if (isChoice) {
        const labels = q.control.options.map((o) => o.label);
        const exactIdx = matcher.findExactOptionMatch(match.value, labels);
        if (exactIdx < 0) {
          const bar = ui.mountSuggestionBar(
            q.block,
            {
              mode: 'manual',
              note: `Manual check required (${q.control.type}) — no exact match for "${match.value}"`,
              value: match.value,
              confidence: match.confidence,
              canUndo: false,
              tabAccept: false,
            },
            {
              onAccept: () => {},
              onUndo: () => {},
              onReject: () => {
                markDismissed(q.index, q.label);
                bar.destroy();
              },
            },
          );
          mountedByBlock.set(q.block, { question: q, bar, match, prevValue: null });
          continue;
        }
      }

      const entry = {
        question: q,
        bar: null,
        match,
        prevValue: null,
      };

      const doAccept = () => {
        if (entry.bar?.state.mode === 'applied') return;
        const result = adapter.applyFill(q.control, match.value, matcher);
        if (!result.ok) {
          entry.bar.update({ mode: 'manual', note: result.reason, canUndo: false });
          return;
        }
        entry.prevValue = result.prevValue;
        undoStack.push(entry);
        entry.bar.update({ mode: 'applied', value: match.value, canUndo: true });
      };

      const doUndo = () => {
        if (entry.prevValue === null) return;
        adapter.restoreValue(q.control, entry.prevValue);
        entry.prevValue = null;
        entry.bar.update({
          mode: match.tier === 'review' ? 'review' : 'accept',
          value: match.value,
          note: match.reason,
          canUndo: false,
        });
      };

      const doReject = () => {
        markDismissed(q.index, q.label);
        entry.bar.destroy();
        if (lastFocusedController === entry) lastFocusedController = null;
      };

      entry.bar = ui.mountSuggestionBar(
        q.block,
        {
          mode: match.tier,
          value: match.value,
          confidence: match.confidence,
          note: match.reason,
          canUndo: false,
          tabAccept: tabAcceptEnabled,
        },
        { onAccept: doAccept, onReject: doReject, onUndo: doUndo },
      );

      entry.accept = doAccept;
      entry.undo = doUndo;
      entry.reject = doReject;

      q.block.addEventListener('focusin', () => {
        lastFocusedController = entry;
      });
      mountedByBlock.set(q.block, entry);
      if (!lastFocusedController) lastFocusedController = entry;
    }
  }

  function scheduleScan() {
    if (debounceTimer) window.clearTimeout(debounceTimer);
    debounceTimer = window.setTimeout(scanAndMount, 220);
  }

  // Keyboard-first ergonomics: Alt+Enter (or optional Tab) to Accept, Esc to Reject, Alt+Z to Undo
  document.addEventListener('keydown', (e) => {
    const entry = lastFocusedController;
    if (e.altKey && e.key.toLowerCase() === 'z') {
      const last = undoStack.pop();
      if (last?.undo) {
        e.preventDefault();
        last.undo();
      }
      return;
    }
    if (!entry || !entry.bar?.host?.isConnected) return;

    if (e.altKey && e.key === 'Enter' && entry.accept) {
      e.preventDefault();
      entry.accept();
      return;
    }
    if (tabAcceptEnabled && e.key === 'Tab' && !e.shiftKey && entry.bar.state.mode === 'accept' && entry.accept) {
      e.preventDefault();
      entry.accept();
      return;
    }
    if (e.key === 'Escape' && entry.bar.state.mode !== 'applied' && entry.reject) {
      e.preventDefault();
      entry.reject();
    }
  });

  function loadAndStart() {
    if (typeof chrome !== 'undefined' && chrome.storage?.local) {
      chrome.storage.local.get(
        [STORAGE_KEY_PROFILE, STORAGE_KEY_FORM_PLANS, STORAGE_KEY_SETTINGS],
        (res) => {
          activeProfile = (res && res[STORAGE_KEY_PROFILE]) || null;
          const allPlans = (res && res[STORAGE_KEY_FORM_PLANS]) || {};
          activeFormPlan = allPlans[formId] || null;
          const settings = (res && res[STORAGE_KEY_SETTINGS]) || {};
          tabAcceptEnabled = Boolean(settings.tabAccept);
          scanAndMount();
        },
      );

      chrome.storage.onChanged.addListener((changes, area) => {
        if (area !== 'local') return;
        if (changes[STORAGE_KEY_PROFILE] || changes[STORAGE_KEY_FORM_PLANS]) {
          clearAllBars();
          window.location.reload();
        }
        if (changes[STORAGE_KEY_SETTINGS]) {
          tabAcceptEnabled = Boolean(changes[STORAGE_KEY_SETTINGS].newValue?.tabAccept);
        }
      });
    } else if (root.__WP_MOCK_PROFILE__ || root.__WP_MOCK_FORM_PLAN__) {
      // Allows standalone mock fixture testing without chrome.storage
      activeProfile = root.__WP_MOCK_PROFILE__ || null;
      activeFormPlan = root.__WP_MOCK_FORM_PLAN__ || null;
      scanAndMount();
    }

    const observer = new MutationObserver(scheduleScan);
    observer.observe(document.body, { childList: true, subtree: true });
  }

  if (document.readyState === 'loading') {
    document.addEventListener('DOMContentLoaded', loadAndStart);
  } else {
    loadAndStart();
  }
})(typeof globalThis !== 'undefined' ? globalThis : window);
