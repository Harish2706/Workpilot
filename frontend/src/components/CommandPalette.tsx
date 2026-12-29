import { useEffect, useMemo, useRef, useState } from 'react';
import { listTools } from '../api/tools';
import type { ToolDescriptor } from '../types';
import { smartRankTools } from '../utils/smartToolSearch';
import { BROWSER_TOOLS } from './BrowserToolPanel';

export type PaletteTab = 'studio' | 'workspace' | 'toolkit' | 'forms' | 'drop' | 'history';

interface CommandPaletteProps {
  open: boolean;
  onClose: () => void;
  onNavigate: (tab: PaletteTab) => void;
  onOpenTool: (toolName: string) => void;
  onOpenDropCode: (code: string) => void;
  onRunPrompt: (prompt: string) => void;
  theme?: 'light' | 'dark';
  onToggleTheme?: () => void;
}

const DROP_CODE_PATTERN = /^WP-[A-Z0-9]{4}-[A-Z0-9]{2}$/i;

const QUICK_PAGES: { id: PaletteTab; label: string; hint: string; badge: string }[] = [
  { id: 'studio', label: 'Studio', hint: 'Open a PDF to rearrange pages or an image to crop', badge: 'GO' },
  { id: 'workspace', label: 'Workspace', hint: 'Upload files & describe a task', badge: 'GO' },
  { id: 'toolkit', label: 'Tools', hint: 'Clean list of PDF, image, Excel & doc tools', badge: 'GO' },
  { id: 'forms', label: 'Form Agent', hint: 'Extract facts & prefill Google Forms or copy answers', badge: 'GO' },
  { id: 'drop', label: 'Quick Drop', hint: 'Send or open text & small files by code', badge: 'GO' },
  { id: 'history', label: 'History', hint: 'Past runs & downloads', badge: 'GO' },
];

export function CommandPalette({
  open,
  onClose,
  onNavigate,
  onOpenTool,
  onOpenDropCode,
  onRunPrompt,
  theme,
  onToggleTheme,
}: CommandPaletteProps) {
  const [query, setQuery] = useState('');
  const [tools, setTools] = useState<ToolDescriptor[]>([]);
  const [loaded, setLoaded] = useState(false);
  const inputRef = useRef<HTMLInputElement>(null);

  useEffect(() => {
    if (!open) {
      setQuery('');
      return;
    }
    window.setTimeout(() => inputRef.current?.focus(), 20);
    if (!loaded) {
      setLoaded(true);
      void listTools().then(setTools).catch(() => {});
    }
  }, [open, loaded]);

  useEffect(() => {
    if (!open) return;
    const onKey = (e: KeyboardEvent) => {
      if (e.key === 'Escape') onClose();
    };
    window.addEventListener('keydown', onKey);
    return () => window.removeEventListener('keydown', onKey);
  }, [open, onClose]);

  const trimmed = query.trim();
  const q = trimmed.toLowerCase();
  const looksLikeDropCode = DROP_CODE_PATTERN.test(trimmed);

  const matchedPages = useMemo(
    () =>
      !q
        ? QUICK_PAGES
        : QUICK_PAGES.filter(
            (p) => p.label.toLowerCase().includes(q) || p.hint.toLowerCase().includes(q),
          ),
    [q],
  );

  const matchedTools = useMemo(() => {
    const combined = [
      ...tools
        .filter((t) => t.name !== 'validate_pdf')
        .map((t) => ({
          name: t.name,
          label: t.label,
          description: t.description,
          extensions: t.acceptedExtensions,
          hint: t.acceptedExtensions.slice(0, 3).join(' · '),
        })),
      ...BROWSER_TOOLS.map((b) => ({
        name: b.id,
        label: b.label,
        description: b.description,
        extensions: undefined,
        hint: b.category.toUpperCase(),
      })),
    ];
    if (!q) return combined.slice(0, 6);
    return smartRankTools(combined, trimmed).slice(0, 8);
  }, [tools, q, trimmed]);

  if (!open) return null;

  function submitTopAction() {
    if (looksLikeDropCode) {
      onOpenDropCode(trimmed.toUpperCase());
      onClose();
      return;
    }
    if (matchedTools.length > 0 && q.length > 0) {
      onOpenTool(matchedTools[0].name);
      onClose();
      return;
    }
    if (trimmed.length >= 3) {
      onRunPrompt(trimmed);
      onClose();
    }
  }

  return (
    <div
      role="dialog"
      aria-modal="true"
      aria-label="WorkPilot Command Palette"
      className="wp-sheet-backdrop fixed inset-0 z-50 flex items-end justify-center p-0 sm:items-start sm:px-4 sm:pt-[12vh]"
      onClick={onClose}
    >
      <div
        className="wp-bottom-sheet w-full max-w-xl overflow-hidden rounded-t-2xl border border-[var(--wp-border)] bg-[var(--wp-surface)] sm:rounded-xl"
        onClick={(e) => e.stopPropagation()}
      >
        <div aria-hidden="true" className="mx-auto mt-2.5 h-1 w-9 rounded-full bg-[var(--wp-border-strong)] sm:hidden" />
        <div className="flex items-center gap-2.5 border-b border-[var(--wp-border)] px-4 py-3">
          <span className="font-mono-wp rounded border border-[var(--wp-border)] bg-[var(--wp-canvas)] px-1.5 py-0.5 text-[10px] font-medium text-[var(--wp-text-muted)]">
            ⌘K
          </span>
          <input
            ref={inputRef}
            type="text"
            value={query}
            onChange={(e) => setQuery(e.target.value)}
            onKeyDown={(e) => {
              if (e.key === 'Enter') {
                e.preventDefault();
                submitTopAction();
              }
            }}
            placeholder="Find a tool, paste drop code, or type a task…"
            className="w-full border-none bg-transparent text-base font-medium text-[var(--wp-text)] placeholder:text-[var(--wp-text-subtle)] focus:shadow-none focus:outline-none sm:text-sm"
          />
          <button
            type="button"
            onClick={onClose}
            className="font-mono-wp rounded-md border border-[var(--wp-border)] bg-[var(--wp-canvas)] px-2 py-1 text-[10px] font-medium uppercase text-[var(--wp-text-muted)] hover:text-[var(--wp-text)]"
          >
            Esc
          </button>
        </div>

        <div className="max-h-[60dvh] divide-y divide-[var(--wp-border)] overflow-y-auto p-2" style={{ paddingBottom: 'calc(0.5rem + env(safe-area-inset-bottom, 0px))' }}>
          {looksLikeDropCode && (
            <button
              type="button"
              onClick={() => {
                onOpenDropCode(trimmed.toUpperCase());
                onClose();
              }}
              className="flex w-full items-center justify-between border-2 border-[#171717] bg-[#ceff75] px-3 py-2.5 text-left font-bold"
            >
              <span>Open Quick Drop {trimmed.toUpperCase()}</span>
              <span className="font-mono-wp text-[10px] uppercase">Enter ↵</span>
            </button>
          )}

          {!looksLikeDropCode && trimmed.length >= 4 && (
            <button
              type="button"
              onClick={() => {
                onRunPrompt(trimmed);
                onClose();
              }}
              className="flex w-full items-center justify-between gap-2 bg-[#c4adff]/50 px-3 py-2.5 text-left hover:bg-[#c4adff]"
            >
              <span className="truncate text-sm font-bold">
                Ask AI Workspace: &ldquo;{trimmed}&rdquo;
              </span>
              <span className="font-mono-wp shrink-0 text-[10px] font-bold uppercase">Plan</span>
            </button>
          )}

          {matchedPages.length > 0 && (
            <div className="py-1.5">
              <p className="font-mono-wp px-3 py-1 text-[10px] font-bold uppercase text-neutral-500">
                Pages
              </p>
              {matchedPages.map((p) => (
                <button
                  key={p.id}
                  type="button"
                  onClick={() => {
                    onNavigate(p.id);
                    onClose();
                  }}
                  className="flex w-full items-center justify-between px-3 py-2 text-left hover:bg-[#ffdf38]"
                >
                  <div>
                    <p className="text-sm font-bold">{p.label}</p>
                    <p className="text-xs text-neutral-600">{p.hint}</p>
                  </div>
                  <span className="font-mono-wp border border-[#171717] bg-white px-1.5 py-0.5 text-[9px] font-bold">
                    {p.badge}
                  </span>
                </button>
              ))}
            </div>
          )}

          {onToggleTheme && (!q || 'dark light theme mode appearance'.includes(q) || q.includes('dark') || q.includes('light') || q.includes('theme')) && (
            <div className="py-1.5">
              <button
                type="button"
                onClick={() => {
                  onToggleTheme();
                  onClose();
                }}
                className="flex w-full items-center justify-between px-3 py-2 text-left hover:bg-[#ffdf38]"
              >
                <span className="text-sm font-bold">
                  Switch to {theme === 'dark' ? 'Light' : 'Dark'} Mode
                </span>
                <span className="font-mono-wp border border-[#171717] bg-white px-1.5 py-0.5 text-[9px] font-bold">
                  {theme === 'dark' ? '☀' : '☾'}
                </span>
              </button>
            </div>
          )}

          {matchedTools.length > 0 && (
            <div className="py-1.5">
              <p className="font-mono-wp px-3 py-1 text-[10px] font-bold uppercase text-neutral-500">
                Tools
              </p>
              {matchedTools.map((t) => (
                <button
                  key={t.name}
                  type="button"
                  onClick={() => {
                    onOpenTool(t.name);
                    onClose();
                  }}
                  className="flex w-full items-center justify-between px-3 py-2 text-left hover:bg-[#ceff75]"
                >
                  <span className="text-sm font-bold">{t.label}</span>
                  <span className="font-mono-wp text-[10px] uppercase text-neutral-600">
                    {t.hint}
                  </span>
                </button>
              ))}
            </div>
          )}
        </div>
      </div>
    </div>
  );
}
