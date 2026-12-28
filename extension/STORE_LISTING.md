# WorkPilot Form Assist — Microsoft Edge Add-ons Store Listing

## Short Description (under 132 chars)
Local-first Google Forms autofill assistant with explicit Accept, Reject, and Undo controls. Zero network calls, no login required.

## Detailed Description
WorkPilot Form Assist helps students, applicants, and professionals fill Google Forms faster without giving up privacy or control.

- **Explicit Accept / Reject / Undo on every field:** Nothing is ever overwritten silently. Press `Alt+Enter` (or optional `Tab`) to Accept, `Esc` to Reject, and `Alt+Z` to Undo.
- **Sync any Google Form from WorkPilot:** Prepare answers inside WorkPilot Form Agent (`https://workpilotwp.in/?tab=forms`) and send your reviewed answer pack straight to the extension in one click — including custom questions.
- **Smart Matching & Safety Guards:** Protects against wrong fills on negative-match labels (e.g., *Referral Name*, *Father's Name*, *Company Name*), skips already-filled inputs, never guesses non-text selections, and never touches file uploads, CAPTCHAs, or submit buttons.
- **100% Local-First:** Your profile and synced form answers live strictly inside `chrome.storage.local` in your own browser.

## Permission Justifications
- **`storage`**: Stores the user's locally saved profile, optional keyboard preferences, per-form dismissal state, and synced WorkPilot answer plans exclusively on the user's device (`chrome.storage.local`).
- **Content script on `https://docs.google.com/forms/*`**: Discovers question labels and displays an isolated Shadow DOM Accept/Reject/Undo suggestion chip beneath matching fields.
- **Content script on `https://workpilotwp.in/*` (and loopback dev origins)**: Listens only for explicit trusted user-click handoffs from WorkPilot Form Agent to save reviewed answers locally.

## Privacy Policy Summary
- **Data collected remotely:** None. This extension makes **zero external network calls**.
- **Data stored locally:** Optional profile fields and synced form answer packs saved strictly inside `chrome.storage.local` (can be cleared anytime from the popup).
- **Third-party sharing / tracking:** None. No analytics, ads, cookies, or telemetry inside the extension.
- **Support / Website:** https://workpilotwp.in/

## Build Store Package
```powershell
cd e:\labslot\frontend
npm run zip:extension
```
Output: `extension/dist/workpilot-form-assist.zip`
