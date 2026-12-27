(function (root) {
  'use strict';

  const CHIP_STYLES = `
    :host {
      display: block;
      margin-top: 8px;
      font-family: -apple-system, BlinkMacSystemFont, "Segoe UI", Roboto, sans-serif;
      all: initial;
      display: block;
      margin-top: 8px;
    }
    .wp-bar {
      display: flex;
      flex-wrap: wrap;
      align-items: center;
      gap: 8px;
      background: #fffdf5;
      color: #171717;
      border: 2px solid #171717;
      box-shadow: 3px 3px 0 #171717;
      padding: 6px 10px;
      font-family: ui-monospace, SFMono-Regular, Menlo, monospace;
      font-size: 11px;
      line-height: 1.3;
      max-width: 100%;
      box-sizing: border-box;
    }
    .wp-bar.review { background: #fff8db; }
    .wp-bar.applied { background: #ceff75; }
    .wp-bar.manual { background: #f3f4f6; }
    .wp-badge {
      background: #ffdf38;
      border: 1.5px solid #171717;
      padding: 1px 6px;
      font-weight: 700;
      font-size: 10px;
      text-transform: uppercase;
      letter-spacing: 0.04em;
      white-space: nowrap;
    }
    .wp-badge.review { background: #ff8d63; color: #171717; }
    .wp-badge.applied { background: #171717; color: #ceff75; }
    .wp-badge.manual { background: #c4adff; }
    .wp-val {
      font-weight: 700;
      max-width: 240px;
      overflow: hidden;
      text-overflow: ellipsis;
      white-space: nowrap;
    }
    .wp-note {
      color: #525252;
      font-size: 10px;
    }
    .wp-actions {
      display: flex;
      align-items: center;
      gap: 6px;
      margin-left: auto;
    }
    button {
      font-family: ui-monospace, SFMono-Regular, Menlo, monospace;
      font-size: 10px;
      font-weight: 700;
      padding: 3px 8px;
      border: 1.5px solid #171717;
      background: #ffffff;
      color: #171717;
      cursor: pointer;
      white-space: nowrap;
    }
    button:hover { background: #ffdf38; }
    button.accept { background: #ceff75; }
    button.accept:hover { background: #ffdf38; }
    button.reject:hover { background: #ff8d63; }
    button:focus-visible { outline: 2px solid #7340cb; outline-offset: 2px; }
    kbd {
      font-size: 9px;
      opacity: 0.7;
      margin-left: 3px;
    }
  `;

  function createSuggestionHost(block) {
    const existing = block.querySelector('[data-wp-assist-host="1"]');
    if (existing) existing.remove();
    const host = document.createElement('div');
    host.setAttribute('data-wp-assist-host', '1');
    const shadow = host.attachShadow({ mode: 'open' });
    const style = document.createElement('style');
    style.textContent = CHIP_STYLES;
    shadow.appendChild(style);
    const container = document.createElement('div');
    shadow.appendChild(container);
    block.appendChild(host);
    return { host, container };
  }

  function renderChip(controller) {
    const { container, state } = controller;
    container.textContent = '';

    const bar = document.createElement('div');
    bar.className = `wp-bar ${state.mode}`;
    bar.setAttribute('role', 'region');
    bar.setAttribute('aria-label', 'WorkPilot Form Assist suggestion');

    const badge = document.createElement('span');
    badge.className = `wp-badge ${state.mode}`;
    if (state.mode === 'applied') badge.textContent = 'Filled';
    else if (state.mode === 'review') badge.textContent = 'Review';
    else if (state.mode === 'manual') badge.textContent = 'Manual check';
    else badge.textContent = 'WorkPilot';
    bar.appendChild(badge);

    if (state.mode === 'manual') {
      const note = document.createElement('span');
      note.className = 'wp-note';
      note.textContent = state.note || 'Manual check required';
      bar.appendChild(note);
    } else if (state.mode === 'applied') {
      const val = document.createElement('span');
      val.className = 'wp-val';
      val.textContent = state.value;
      bar.appendChild(val);
    } else {
      const val = document.createElement('span');
      val.className = 'wp-val';
      val.title = state.value;
      val.textContent = state.value;
      bar.appendChild(val);

      if (state.note) {
        const note = document.createElement('span');
        note.className = 'wp-note';
        note.textContent = `${Math.round(state.confidence * 100)}% · ${state.note}`;
        bar.appendChild(note);
      }
    }

    const actions = document.createElement('div');
    actions.className = 'wp-actions';

    if (state.mode === 'accept' || state.mode === 'review') {
      const acceptBtn = document.createElement('button');
      acceptBtn.type = 'button';
      acceptBtn.className = 'accept';
      acceptBtn.textContent = state.mode === 'review' ? 'Fill anyway' : 'Accept';
      const hint = document.createElement('kbd');
      hint.textContent = state.tabAccept ? 'Tab' : 'Alt+↵';
      acceptBtn.appendChild(hint);
      acceptBtn.addEventListener('click', () => controller.onAccept());
      actions.appendChild(acceptBtn);
    }

    if (state.mode === 'applied' && state.canUndo) {
      const undoBtn = document.createElement('button');
      undoBtn.type = 'button';
      undoBtn.textContent = 'Undo';
      const hint = document.createElement('kbd');
      hint.textContent = 'Alt+Z';
      undoBtn.appendChild(hint);
      undoBtn.addEventListener('click', () => controller.onUndo());
      actions.appendChild(undoBtn);
    }

    const rejectBtn = document.createElement('button');
    rejectBtn.type = 'button';
    rejectBtn.className = 'reject';
    rejectBtn.textContent = state.mode === 'manual' ? 'Dismiss' : 'Reject';
    if (state.mode !== 'applied') {
      const hint = document.createElement('kbd');
      hint.textContent = 'Esc';
      rejectBtn.appendChild(hint);
    }
    rejectBtn.addEventListener('click', () => controller.onReject());
    actions.appendChild(rejectBtn);

    bar.appendChild(actions);
    container.appendChild(bar);
  }

  function mountSuggestionBar(block, initialState, handlers) {
    const { host, container } = createSuggestionHost(block);
    const controller = {
      host,
      container,
      state: { ...initialState },
      onAccept: handlers.onAccept,
      onReject: handlers.onReject,
      onUndo: handlers.onUndo,
      update(patch) {
        controller.state = { ...controller.state, ...patch };
        renderChip(controller);
      },
      destroy() {
        host.remove();
      },
    };
    renderChip(controller);
    return controller;
  }

  const api = { mountSuggestionBar };
  root.WPAssistUI = api;
  if (typeof module !== 'undefined' && module.exports) {
    module.exports = api;
  }
})(typeof globalThis !== 'undefined' ? globalThis : window);
