(function (root) {
  'use strict';

  function getFormId(loc) {
    const locationObj = loc || (typeof window !== 'undefined' ? window.location : null);
    if (!locationObj) return 'unknown-form';
    const m = locationObj.pathname.match(/\/forms\/d\/(?:e\/)?([A-Za-z0-9_-]+)/);
    return m ? m[1] : locationObj.pathname || 'mock-form';
  }

  function extractQuestionLabel(block) {
    // Primary Google Forms heading selectors (works on live Google Forms & mock fixture)
    const candidates = [
      block.querySelector('[role="heading"]'),
      block.querySelector('.M7eMe'),
      block.querySelector('[data-wp-label]'),
      block.querySelector('legend'),
    ].filter(Boolean);

    for (const el of candidates) {
      const clone = el.cloneNode(true);
      // Strip required asterisk spans / visually-hidden nodes
      clone.querySelectorAll('[aria-label="Required question"], .vnumgf, .freebirdFormviewerComponentsQuestionBaseRequiredAsterisk').forEach((n) => n.remove());
      const text = (clone.textContent || '').replace(/\s+/g, ' ').replace(/\*+$/, '').trim();
      if (text) return text;
    }
    return '';
  }

  function hasUnsafeMarker(block) {
    if (block.querySelector('input[type="file"]')) {
      return { unsafe: true, reason: 'File upload — manual action required' };
    }
    if (block.querySelector('iframe[src*="recaptcha"], .g-recaptcha, [data-sitekey]')) {
      return { unsafe: true, reason: 'CAPTCHA detected — skipped for safety' };
    }
    const roleBtn = block.querySelector('button[type="submit"], [role="button"][aria-label*="Submit" i]');
    if (roleBtn && !block.querySelector('input, textarea, [role="radio"], [role="checkbox"], [role="listbox"]')) {
      return { unsafe: true, reason: 'Submit control — never touched' };
    }
    return { unsafe: false, reason: null };
  }

  function isRequired(block) {
    return Boolean(
      block.querySelector('[aria-required="true"], input[required], textarea[required], [aria-label="Required question"]'),
    );
  }

  function detectQuestionControl(block) {
    const unsafe = hasUnsafeMarker(block);
    if (unsafe.unsafe) {
      return { type: 'unsafe', reason: unsafe.reason, element: null, options: [] };
    }

    // Standard single-line text / email / url / tel / number input
    const textInput = block.querySelector(
      'input:not([type="hidden"]):not([type="radio"]):not([type="checkbox"]):not([type="file"]):not([type="submit"]):not([type="button"])',
    );
    if (textInput) {
      return { type: 'text', element: textInput, options: [] };
    }

    // Paragraph textarea
    const textarea = block.querySelector('textarea');
    if (textarea) {
      return { type: 'textarea', element: textarea, options: [] };
    }

    // Radio group
    const radios = Array.from(block.querySelectorAll('[role="radio"], input[type="radio"]'));
    if (radios.length > 0) {
      const options = radios.map((el) => ({
        element: el,
        label: extractOptionLabel(el),
      }));
      return { type: 'radio', element: radios[0], options };
    }

    // Checkbox group
    const checkboxes = Array.from(block.querySelectorAll('[role="checkbox"], input[type="checkbox"]'));
    if (checkboxes.length > 0) {
      const options = checkboxes.map((el) => ({
        element: el,
        label: extractOptionLabel(el),
      }));
      return { type: 'checkbox', element: checkboxes[0], options };
    }

    // Native select or Google Forms ARIA listbox dropdown
    const select = block.querySelector('select');
    if (select) {
      const options = Array.from(select.options)
        .filter((opt) => opt.value !== '')
        .map((opt) => ({ element: opt, label: (opt.textContent || opt.value || '').trim() }));
      return { type: 'dropdown', element: select, options };
    }

    const listbox = block.querySelector('[role="listbox"]');
    if (listbox) {
      const options = Array.from(listbox.querySelectorAll('[role="option"]'))
        .map((el) => ({ element: el, label: (el.getAttribute('data-value') || el.textContent || '').trim() }))
        .filter((o) => o.label && !/^choose$/i.test(o.label));
      return { type: 'dropdown', element: listbox, options };
    }

    return { type: 'unsupported', element: null, options: [] };
  }

  function extractOptionLabel(el) {
    const dataVal = el.getAttribute('data-value');
    if (dataVal) return dataVal.trim();
    const aria = el.getAttribute('aria-label');
    if (aria) return aria.trim();
    const id = el.id;
    if (id && el.ownerDocument) {
      const lbl = el.ownerDocument.querySelector(`label[for="${CSS.escape ? CSS.escape(id) : id}"]`);
      if (lbl && lbl.textContent) return lbl.textContent.trim();
    }
    const parentLabel = el.closest('label');
    if (parentLabel && parentLabel.textContent) return parentLabel.textContent.trim();
    return (el.textContent || '').trim();
  }

  function readCurrentValue(control) {
    if (!control) return '';
    if (control.type === 'text' || control.type === 'textarea') {
      return (control.element.value || '').trim();
    }
    if (control.type === 'dropdown' && control.element.tagName === 'SELECT') {
      return (control.element.value || '').trim();
    }
    if (control.type === 'dropdown') {
      const selected = control.element.querySelector('[role="option"][aria-selected="true"]');
      return selected ? (selected.getAttribute('data-value') || selected.textContent || '').trim() : '';
    }
    if (control.type === 'radio') {
      const chosen = control.options.find(
        (o) => o.element.checked || o.element.getAttribute('aria-checked') === 'true',
      );
      return chosen ? chosen.label : '';
    }
    if (control.type === 'checkbox') {
      return control.options
        .filter((o) => o.element.checked || o.element.getAttribute('aria-checked') === 'true')
        .map((o) => o.label)
        .join(', ');
    }
    return '';
  }

  function isAlreadyFilled(control) {
    return readCurrentValue(control).length > 0;
  }

  function setNativeTextValue(el, nextValue) {
    const proto = el.tagName === 'TEXTAREA' ? window.HTMLTextAreaElement.prototype : window.HTMLInputElement.prototype;
    const descriptor = Object.getOwnPropertyDescriptor(proto, 'value');
    if (descriptor && descriptor.set) {
      descriptor.set.call(el, nextValue);
    } else {
      el.value = nextValue;
    }

    // Dispatch full event sequence so Google Forms / React / vanilla listeners persist the change.
    el.focus();
    try {
      el.dispatchEvent(new InputEvent('input', { bubbles: true, cancelable: true, data: nextValue, inputType: 'insertText' }));
    } catch {
      el.dispatchEvent(new Event('input', { bubbles: true }));
    }
    el.dispatchEvent(new Event('change', { bubbles: true }));
    el.blur();
  }

  function applyFill(control, value, matcherApi) {
    if (!control) return { ok: false, prevValue: '', reason: 'No input element.' };
    const prevValue = readCurrentValue(control);

    if (control.type === 'text' || control.type === 'textarea') {
      setNativeTextValue(control.element, value);
      control.element.setAttribute('data-wp-dirty', '1');
      return { ok: true, prevValue };
    }

    if (control.type === 'radio' || control.type === 'checkbox') {
      const labels = control.options.map((o) => o.label);
      const idx = matcherApi.findExactOptionMatch(value, labels);
      if (idx < 0) return { ok: false, prevValue, reason: 'No exact option match — manual check required.' };
      const target = control.options[idx].element;
      if (target.tagName === 'INPUT') {
        target.click();
        target.dispatchEvent(new Event('change', { bubbles: true }));
      } else {
        target.click();
      }
      return { ok: true, prevValue };
    }

    if (control.type === 'dropdown') {
      const labels = control.options.map((o) => o.label);
      const idx = matcherApi.findExactOptionMatch(value, labels);
      if (idx < 0) return { ok: false, prevValue, reason: 'No exact dropdown match — manual check required.' };
      if (control.element.tagName === 'SELECT') {
        control.element.value = control.options[idx].element.value;
        control.element.dispatchEvent(new Event('change', { bubbles: true }));
      } else {
        control.options[idx].element.click();
      }
      return { ok: true, prevValue };
    }

    return { ok: false, prevValue, reason: 'Unsupported field type.' };
  }

  function restoreValue(control, prevValue) {
    if (!control) return;
    if (control.type === 'text' || control.type === 'textarea') {
      setNativeTextValue(control.element, prevValue || '');
      if (!prevValue) control.element.removeAttribute('data-wp-dirty');
      return;
    }
    if (control.type === 'dropdown' && control.element.tagName === 'SELECT') {
      control.element.value = prevValue || '';
      control.element.dispatchEvent(new Event('change', { bubbles: true }));
      return;
    }
    if (control.type === 'radio') {
      for (const opt of control.options) {
        if (opt.label === prevValue && opt.element.tagName === 'INPUT') {
          opt.element.click();
        } else if (!prevValue && opt.element.tagName === 'INPUT') {
          opt.element.checked = false;
        }
      }
    }
  }

  function discoverQuestions(doc) {
    const documentObj = doc || document;
    const blocks = Array.from(documentObj.querySelectorAll('[role="listitem"]'));
    return blocks
      .map((block, index) => {
        const label = extractQuestionLabel(block);
        if (!label) return null;
        const control = detectQuestionControl(block);
        if (control.type === 'unsupported') return null;
        return {
          index,
          block,
          label,
          required: isRequired(block),
          control,
        };
      })
      .filter(Boolean);
  }

  const api = {
    getFormId,
    extractQuestionLabel,
    detectQuestionControl,
    readCurrentValue,
    isAlreadyFilled,
    applyFill,
    restoreValue,
    discoverQuestions,
  };

  root.WPAssistGoogleForms = api;
  if (typeof module !== 'undefined' && module.exports) {
    module.exports = api;
  }
})(typeof globalThis !== 'undefined' ? globalThis : window);
