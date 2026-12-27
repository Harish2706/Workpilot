(function () {
  'use strict';

  const STORAGE_KEY_PROFILE = 'workpilot.assist.profile';
  const STORAGE_KEY_FORM_PLANS = 'workpilot.assist.formPlans';
  const STORAGE_KEY_SETTINGS = 'workpilot.assist.settings';
  const STORAGE_KEY_DISMISSED = 'workpilot.assist.dismissed';

  const schema = window.WPAssistSchema;
  const statusBadge = document.getElementById('status-badge');
  const fieldCount = document.getElementById('field-count');
  const jsonBox = document.getElementById('profile-json');
  const msgBox = document.getElementById('msg');
  const chkTabAccept = document.getElementById('chk-tab-accept');
  const plansList = document.getElementById('plans-list');
  const dismissList = document.getElementById('dismiss-list');
  const fileInput = document.getElementById('file-import');

  function showMessage(text, kind) {
    msgBox.textContent = text;
    msgBox.className = `msg show ${kind}`;
  }

  function updateStatus(profile) {
    const keys = profile && typeof profile === 'object' ? Object.keys(profile) : [];
    if (keys.length > 0) {
      statusBadge.textContent = 'Ready';
      statusBadge.className = 'status mono ready';
      fieldCount.textContent = `${keys.length} field${keys.length === 1 ? '' : 's'}`;
    } else {
      statusBadge.textContent = 'Empty';
      statusBadge.className = 'status mono';
      fieldCount.textContent = '0 fields';
    }
  }

  function renderDismissed(allDismissed) {
    dismissList.textContent = '';
    const entries = Object.entries(allDismissed || {}).filter(([, items]) => Array.isArray(items) && items.length > 0);
    if (entries.length === 0) {
      dismissList.textContent = 'None dismissed.';
      return;
    }
    for (const [formId, items] of entries) {
      const row = document.createElement('div');
      row.className = 'dismiss-item';
      const label = document.createElement('span');
      label.textContent = `${formId.slice(0, 12)}… (${items.length})`;
      const detail = document.createElement('span');
      detail.style.color = '#525252';
      detail.textContent = items.map((i) => i.label || `#${i.index + 1}`).slice(0, 2).join(', ');
      row.appendChild(label);
      row.appendChild(detail);
      dismissList.appendChild(row);
    }
  }

  function renderPlans(allPlans) {
    if (!plansList) return;
    plansList.textContent = '';
    const entries = Object.values(allPlans || {}).filter((p) => p && Array.isArray(p.answers) && p.answers.length > 0);
    if (entries.length === 0) {
      plansList.textContent = 'None synced from WorkPilot yet.';
      return;
    }
    for (const plan of entries.slice(0, 6)) {
      const row = document.createElement('div');
      row.className = 'dismiss-item';
      const label = document.createElement('span');
      label.textContent = (plan.title || plan.formId).slice(0, 22);
      const count = document.createElement('span');
      count.style.color = '#525252';
      count.textContent = `${plan.answers.length} ans`;
      row.appendChild(label);
      row.appendChild(count);
      plansList.appendChild(row);
    }
  }

  function loadAll() {
    chrome.storage.local.get(
      [STORAGE_KEY_PROFILE, STORAGE_KEY_FORM_PLANS, STORAGE_KEY_SETTINGS, STORAGE_KEY_DISMISSED],
      (res) => {
        const profile = (res && res[STORAGE_KEY_PROFILE]) || null;
        const plans = (res && res[STORAGE_KEY_FORM_PLANS]) || {};
        const settings = (res && res[STORAGE_KEY_SETTINGS]) || {};
        const dismissed = (res && res[STORAGE_KEY_DISMISSED]) || {};
        updateStatus(profile);
        if (profile && Object.keys(profile).length > 0) {
          jsonBox.value = JSON.stringify(profile, null, 2);
        }
        chkTabAccept.checked = Boolean(settings.tabAccept);
        renderPlans(plans);
        renderDismissed(dismissed);
      },
    );
  }

  function saveRawJson(raw) {
    const result = schema.validateProfile(raw);
    if (!result.valid) {
      showMessage(result.errors.join(' '), 'err');
      return;
    }
    chrome.storage.local.set(
      {
        [STORAGE_KEY_PROFILE]: result.profile,
        'workpilot.assist.updatedAt': new Date().toISOString(),
      },
      () => {
        updateStatus(result.profile);
        jsonBox.value = JSON.stringify(result.profile, null, 2);
        if (result.warnings.length > 0) {
          showMessage(`Saved (${Object.keys(result.profile).length} fields). Note: ${result.warnings[0]}`, 'warn');
        } else {
          showMessage(`Saved ${Object.keys(result.profile).length} fields locally.`, 'ok');
        }
      },
    );
  }

  document.getElementById('btn-save').addEventListener('click', () => {
    saveRawJson(jsonBox.value);
  });

  document.getElementById('btn-import').addEventListener('click', () => {
    fileInput.click();
  });

  fileInput.addEventListener('change', () => {
    const file = fileInput.files?.[0];
    fileInput.value = '';
    if (!file) return;
    if (file.size > schema.MAX_PROFILE_BYTES) {
      showMessage(`File exceeds ${schema.MAX_PROFILE_BYTES / 1024} KB safety cap.`, 'err');
      return;
    }
    const reader = new FileReader();
    reader.onload = () => saveRawJson(String(reader.result || ''));
    reader.onerror = () => showMessage('Could not read selected file.', 'err');
    reader.readAsText(file);
  });

  document.getElementById('btn-export').addEventListener('click', () => {
    chrome.storage.local.get([STORAGE_KEY_PROFILE], (res) => {
      const profile = res && res[STORAGE_KEY_PROFILE];
      if (!profile || Object.keys(profile).length === 0) {
        showMessage('Nothing to export — save a profile first.', 'err');
        return;
      }
      try {
        const envelope = schema.exportProfileEnvelope(profile);
        const blob = new Blob([envelope], { type: 'application/json' });
        const url = URL.createObjectURL(blob);
        const a = document.createElement('a');
        a.href = url;
        a.download = 'workpilot-profile.json';
        document.body.appendChild(a);
        a.click();
        a.remove();
        window.setTimeout(() => URL.revokeObjectURL(url), 1000);
        showMessage('Exported workpilot-profile.json', 'ok');
      } catch (err) {
        showMessage(err instanceof Error ? err.message : 'Export failed.', 'err');
      }
    });
  });

  chkTabAccept.addEventListener('change', () => {
    chrome.storage.local.set({
      [STORAGE_KEY_SETTINGS]: { tabAccept: chkTabAccept.checked },
    });
    showMessage(chkTabAccept.checked ? 'Tab-to-Accept enabled.' : 'Tab-to-Accept disabled (Alt+Enter active).', 'ok');
  });

  const clearPlansBtn = document.getElementById('btn-clear-plans');
  if (clearPlansBtn) {
    clearPlansBtn.addEventListener('click', () => {
      chrome.storage.local.set({ [STORAGE_KEY_FORM_PLANS]: {} }, () => {
        renderPlans({});
        showMessage('Cleared synced Google Form plans.', 'ok');
      });
    });
  }

  document.getElementById('btn-clear-dismissed').addEventListener('click', () => {
    chrome.storage.local.set({ [STORAGE_KEY_DISMISSED]: {} }, () => {
      renderDismissed({});
      showMessage('Cleared dismissal history. Reload any open form to re-show chips.', 'ok');
    });
  });

  document.getElementById('btn-clear-profile').addEventListener('click', () => {
    chrome.storage.local.remove([STORAGE_KEY_PROFILE, 'workpilot.assist.updatedAt'], () => {
      jsonBox.value = '';
      updateStatus(null);
      showMessage('Local profile wiped from browser storage.', 'ok');
    });
  });

  loadAll();
})();
