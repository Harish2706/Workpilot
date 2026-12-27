# WorkPilot Form Assist (Manifest V3)

Local-first, privacy-safe Google Forms autofill assistant for WorkPilot. **Zero external network calls, zero login walls, explicit Accept / Reject / Undo on every field.**

## Load Unpacked in Chrome / Edge / Brave
1. Open `chrome://extensions`
2. Enable **Developer mode** (top-right toggle)
3. Click **Load unpacked** and select `E:\labslot\extension`
4. Click the **WorkPilot Form Assist** toolbar icon, paste or import your profile JSON, and click **Save Profile**.

## Supported Field Types & Behavior
- **Text / Email / Phone / URL / Number inputs:** Suggests matches with native setter + `InputEvent` / `change` / `blur` events so Google Forms persists values.
- **Paragraph (`textarea`):** Supported (e.g., Technical Skills, Address).
- **Radios / Checkboxes / Dropdowns:** Only auto-selects on **exact case-insensitive option match**. Otherwise displays **Manual check required**.
- **File uploads, CAPTCHAs, Submit buttons:** Never touched automatically.
- **Already-filled inputs:** Skipped automatically so your edits are never overwritten.

## Keyboard Shortcuts
- `Alt + Enter` (or `Tab` when enabled in popup) — **Accept** focused suggestion
- `Esc` — **Reject** focused suggestion (remembered for this form session)
- `Alt + Z` — **Undo** last accepted fill

## Privacy Guarantees
- Only requests the minimal `storage` permission.
- Content scripts only run on `https://docs.google.com/forms/*`.
- Bridge script only accepts handoffs from `https://workpilotwp.in` and `http://localhost:*` / `http://127.0.0.1:*` **with an explicit trusted user click**.
- Zero analytics, zero background requests, zero remote endpoints. Everything stays inside `chrome.storage.local` and `sessionStorage`.

## Run Unit Tests
```powershell
cd e:\labslot\extension
node --test tests\unit.test.mjs
```

## Manual QA Checklist
- [ ] Open `extension/tests/mock-gform.html` in a browser tab.
- [ ] **Full Name** (required text) shows a `WorkPilot` chip → click **Accept** → input fills cleanly with value persisted.
- [ ] **Email Address** (pre-filled) shows **no** chip (not overwritten).
- [ ] **Referral Name** (negative-match guard) shows **no** chip.
- [ ] **Technical Skills** (paragraph textarea) fills cleanly on **Accept**.
- [ ] **Graduation Year** (`2026` exact radio match) selects `2026` on **Accept**.
- [ ] **Degree** (no exact match among `BA`/`MBA`) displays **Manual check required**.
- [ ] **Resume Upload** (file input) displays **Manual action required** and never opens a dialog.
- [ ] Click **Undo** (or press `Alt+Z`) after accepting → restores previous empty value.
- [ ] Click **Reject** (or press `Esc`) → chip disappears and stays dismissed on reload within the same tab session.
- [ ] Click **Load Dynamic Section** twice → **GitHub Profile URL** and **Mobile Number** appear with exactly **one** chip each (no duplicates).
- [ ] Import valid JSON, malformed JSON, and >32 KB JSON in the popup → valid saves; malformed/oversized show clear error messages.
- [ ] Toggle `Tab`-to-Accept in popup, reload unpacked extension → setting and profile persist via `chrome.storage.local`.
- [ ] Open DevTools **Console** & **Network** tab → **zero** console errors and **zero** external network calls.

## Troubleshooting
- **No chips appear:** Confirm the popup badge reads `READY` and the form URL starts with `https://docs.google.com/forms/`.
- **Dismissed a field by mistake:** Open the popup → click **Reset** under **Dismissed Questions**, then reload the form.
- **Bridge rejected handoff:** Click the Send button directly on WorkPilot (`https://workpilotwp.in` or `http://localhost:5173`); scripts cannot trigger handoff without a real click.
