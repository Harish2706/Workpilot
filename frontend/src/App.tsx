import { Suspense, lazy, useEffect, useState } from 'react';
import { warmUpApi, type ApiHealthState } from './api/client';
import { CommandPalette, type PaletteTab } from './components/CommandPalette';
import { FeedbackModal } from './components/FeedbackModal';
import { PrivacyModal } from './components/PrivacyModal';
import { SeoGuideSection, type SeoFaqItem } from './components/SeoGuideSection';
import type { StudioMode } from './pages/StudioPage';
import type { CreateDropResponse } from './types';
import seoRoutes from '../seo-routes.json';
import { trackSelfPageview } from './utils/selfAnalytics';

interface SeoRouteConfig {
  path: string;
  tab: PaletteTab;
  studioMode?: StudioMode;
  resizerPreset?: string;
  initialPrompt?: string;
  heading: string;
  title: string;
  description: string;
  howTo: string[];
  faqs: SeoFaqItem[];
}

const SEO_ROUTES = seoRoutes as SeoRouteConfig[];

const AdminStatsPage = lazy(() => import('./pages/AdminStatsPage').then((m) => ({ default: m.AdminStatsPage })));
const FormAgentPage = lazy(() => import('./pages/FormAgentPage').then((m) => ({ default: m.FormAgentPage })));
const HistoryPage = lazy(() => import('./pages/HistoryPage').then((m) => ({ default: m.HistoryPage })));
const ProtectedTextPage = lazy(() => import('./pages/ProtectedTextPage').then((m) => ({ default: m.ProtectedTextPage })));
const StudioPage = lazy(() => import('./pages/StudioPage').then((m) => ({ default: m.StudioPage })));
const ToolkitPage = lazy(() => import('./pages/ToolkitPage').then((m) => ({ default: m.ToolkitPage })));
const WorkspacePage = lazy(() => import('./pages/WorkspacePage').then((m) => ({ default: m.WorkspacePage })));

const TABS: { id: PaletteTab; label: string; shortLabel: string; icon: string }[] = [
  { id: 'workspace', label: 'Workspace', shortLabel: 'Home', icon: '⌂' },
  { id: 'studio', label: 'Studio', shortLabel: 'Studio', icon: '✦' },
  { id: 'toolkit', label: 'Tools', shortLabel: 'Tools', icon: '⊞' },
  { id: 'forms', label: 'Form Agent', shortLabel: 'Forms', icon: '▤' },
  { id: 'drop', label: 'Quick Drop', shortLabel: 'Drop', icon: '⇅' },
  { id: 'history', label: 'History', shortLabel: 'History', icon: '◷' },
];

const MOBILE_TABS = TABS.filter((t) => t.id !== 'history');

interface SidebarCategory {
  id: string;
  label: string;
  icon: string;
  tone: string;
  count: number;
  links: { label: string; href: string }[];
}

const SIDEBAR_CATEGORIES: SidebarCategory[] = [
  {
    id: 'pdf',
    label: 'PDF',
    icon: '📄',
    tone: 'bg-[#E5253A]/15 text-[#FF4D60]',
    count: 4,
    links: [
      { label: 'Compress < 200KB', href: '/compress-pdf-to-200kb' },
      { label: 'Compress < 500KB', href: '/compress-pdf-to-500kb' },
      { label: 'Sign PDF', href: '/sign-pdf' },
      { label: 'Merge Excel & PDF', href: '/merge-excel-and-pdf' },
    ],
  },
  {
    id: 'images',
    label: 'Images',
    icon: '🖼',
    tone: 'bg-[#10B981]/15 text-[#34D399]',
    count: 3,
    links: [
      { label: 'Passport Photo', href: '/passport-photo-resizer' },
      { label: 'Signature Resizer', href: '/signature-resizer' },
      { label: 'Scan to PDF', href: '/scan-to-pdf' },
    ],
  },
  {
    id: 'share',
    label: 'Forms & Drop',
    icon: '⚡',
    tone: 'bg-[#F59E0B]/15 text-[#FBBF24]',
    count: 2,
    links: [
      { label: 'Form Autofill', href: '/google-form-autofill' },
      { label: 'Print-Shop Drop', href: '/print-shop-drop' },
    ],
  },
];

type ThemeMode = 'light' | 'dark';

const GOOGLE_FORM_URL_RE = /https?:\/\/docs\.google\.com\/forms\/[^\s]+/i;

function readInitialRoute(): {
  tab: PaletteTab;
  dropCode: string;
  studioMode?: StudioMode;
  resizerPreset?: string;
  initialPrompt?: string;
  seoMeta?: SeoRouteConfig;
  formPreset?: string;
  demoResume?: boolean;
} {
  const cleanPath = window.location.pathname.replace(/\/+$/, '') || '/';
  const seoMatch = SEO_ROUTES.find((r) => r.path === cleanPath);
  if (seoMatch) {
    return {
      tab: seoMatch.tab,
      dropCode: '',
      studioMode: seoMatch.studioMode,
      resizerPreset: seoMatch.resizerPreset,
      initialPrompt: seoMatch.initialPrompt,
      seoMeta: seoMatch,
    };
  }
  const pathMatch = window.location.pathname.match(/^\/d\/([A-Za-z0-9-]+)\/?$/i);
  if (pathMatch) {
    return { tab: 'drop', dropCode: pathMatch[1].toUpperCase() };
  }
  if (/^\/forms\/?$/i.test(window.location.pathname)) {
    return { tab: 'forms', dropCode: '' };
  }
  if (/^\/toolkit\/?$/i.test(window.location.pathname)) {
    return { tab: 'toolkit', dropCode: '' };
  }
  if (/^\/studio\/?$/i.test(window.location.pathname)) {
    return { tab: 'studio', dropCode: '' };
  }
  if (/^\/drop\/?$/i.test(window.location.pathname)) {
    return { tab: 'drop', dropCode: '' };
  }
  if (/^\/history\/?$/i.test(window.location.pathname)) {
    return { tab: 'history', dropCode: '' };
  }
  const params = new URLSearchParams(window.location.search);
  const rawTab = params.get('tab')?.toLowerCase();
  const rawTool = params.get('tool')?.toLowerCase();
  const preset = params.get('preset')?.toLowerCase() ?? undefined;
  const demo = params.get('demo')?.toLowerCase();
  const code = params.get('code')?.trim().toUpperCase() ?? '';
  if (rawTab === 'drop' || rawTool === 'drop' || code) return { tab: 'drop', dropCode: code };
  if (rawTool === 'scan' || rawTool === 'scanner') return { tab: 'studio', dropCode: '', studioMode: 'scan' };
  if (rawTool === 'resizer' || rawTool === 'passport') return { tab: 'studio', dropCode: '', studioMode: 'resizer' };
  if (rawTab === 'studio' || rawTool === 'studio') return { tab: 'studio', dropCode: '' };
  if (rawTab === 'toolkit' || rawTool === 'toolkit' || rawTool === 'tools') return { tab: 'toolkit', dropCode: '' };
  if (rawTab === 'forms' || rawTool === 'form-agent' || rawTool === 'forms' || preset || demo === 'resume') {
    return { tab: 'forms', dropCode: '', formPreset: preset, demoResume: demo === 'resume' };
  }
  if (rawTab === 'history' || rawTool === 'history') return { tab: 'history', dropCode: '' };
  return { tab: 'workspace', dropCode: '' };
}

export default function App() {
  const isOpsStatsRoute = window.location.pathname === '/wp-ops-stats';
  const initial = readInitialRoute();
  const [tab, setTab] = useState<PaletteTab>(initial.tab);
  const [dropCode, setDropCode] = useState<string>(initial.dropCode);
  const [createdDropHandoff, setCreatedDropHandoff] = useState<CreateDropResponse | null>(null);
  const [studioMode, setStudioMode] = useState<StudioMode | undefined>(initial.studioMode);
  const [resizerPreset] = useState<string | undefined>(initial.resizerPreset);
  const [studioFile, setStudioFile] = useState<File | null>(null);
  const [initialFormUrl, setInitialFormUrl] = useState<string | undefined>(undefined);
  const [initialTool, setInitialTool] = useState<string | undefined>(undefined);
  const [initialPrompt, setInitialPrompt] = useState<string | undefined>(initial.initialPrompt);
  const [initialPromptKey, setInitialPromptKey] = useState(0);
  const [pendingWorkspaceFiles, setPendingWorkspaceFiles] = useState<File[] | null>(null);
  const [pastedImage, setPastedImage] = useState<{ file: File; previewUrl: string } | null>(null);
  const [smartPasteToast, setSmartPasteToast] = useState<string | null>(null);
  const [paletteOpen, setPaletteOpen] = useState(false);
  const [feedbackOpen, setFeedbackOpen] = useState(false);
  const [privacyOpen, setPrivacyOpen] = useState(false);
  const [workspaceRefreshKey, setWorkspaceRefreshKey] = useState(0);
  const [apiState, setApiState] = useState<ApiHealthState>('warming');
  const [theme, setTheme] = useState<ThemeMode>('dark');
  const [scrolled, setScrolled] = useState(false);
  const [sidebarCollapsed, setSidebarCollapsed] = useState(false);
  const [openCat, setOpenCat] = useState<string | null>('pdf');

  useEffect(() => {
    document.documentElement.setAttribute('data-theme', theme);
  }, [theme]);

  useEffect(() => {
    const onScroll = () => setScrolled(window.scrollY > 16);
    onScroll();
    window.addEventListener('scroll', onScroll, { passive: true });
    return () => window.removeEventListener('scroll', onScroll);
  }, []);

  const toggleTheme = () => setTheme((prev) => (prev === 'dark' ? 'light' : 'dark'));

  useEffect(() => {
    let active = true;
    void warmUpApi().then((state) => {
      if (active) setApiState(state);
    });
    return () => {
      active = false;
    };
  }, []);

  useEffect(() => {
    if (isOpsStatsRoute) return;
    const setCanonical = (canonicalPath: string) => {
      const href = `https://workpilotwp.in${canonicalPath}`;
      const link = document.querySelector('link[rel="canonical"]');
      if (link) link.setAttribute('href', href);
      const ogUrl = document.querySelector('meta[property="og:url"]');
      if (ogUrl) ogUrl.setAttribute('content', href);
    };
    if (initial.seoMeta && initial.seoMeta.tab === tab) {
      document.title = initial.seoMeta.title;
      setCanonical(initial.seoMeta.path);
      trackSelfPageview(initial.seoMeta.path);
      return;
    }
    const routePath = tab === 'workspace' ? '/' : `/${tab}`;
    setCanonical(routePath);
    // Clean legacy ?tab=/?tool= query params out of the visible URL when safe.
    if (window.location.search) {
      const params = new URLSearchParams(window.location.search);
      if ((params.has('tab') || params.has('tool')) && !params.has('code') && !params.has('preset') && !params.has('demo')) {
        window.history.replaceState(null, '', routePath);
      }
    }
    trackSelfPageview(routePath);
  }, [tab, isOpsStatsRoute, initial.seoMeta]);

  useEffect(() => {
    const onKey = (e: KeyboardEvent) => {
      if ((e.ctrlKey || e.metaKey) && e.key.toLowerCase() === 'k') {
        e.preventDefault();
        setPaletteOpen((prev) => !prev);
      }
    };
    window.addEventListener('keydown', onKey);
    return () => window.removeEventListener('keydown', onKey);
  }, []);

  // Global Smart Paste (Ctrl+V / Cmd+V) — ignores typing inside inputs/textareas
  useEffect(() => {
    if (isOpsStatsRoute) return;
    const showToast = (msg: string) => {
      setSmartPasteToast(msg);
      window.setTimeout(() => setSmartPasteToast((prev) => (prev === msg ? null : prev)), 3000);
    };

    const onPaste = (e: ClipboardEvent) => {
      const target = e.target as HTMLElement | null;
      if (
        target &&
        (target.tagName === 'INPUT' ||
          target.tagName === 'TEXTAREA' ||
          target.tagName === 'SELECT' ||
          target.isContentEditable)
      ) {
        return;
      }

      const data = e.clipboardData;
      if (!data) return;

      // 1. Pasted image/screenshot → show quick action bar
      const pastedFiles = Array.from(data.files ?? []);
      const imageItem = Array.from(data.items ?? []).find((item) => item.type.startsWith('image/'));
      const imageFile =
        pastedFiles.find((f) => f.type.startsWith('image/')) ??
        (imageItem ? imageItem.getAsFile() : null);

      if (imageFile) {
        e.preventDefault();
        const namedFile =
          imageFile.name && imageFile.name !== 'image.png'
            ? imageFile
            : new File([imageFile], `pasted-${Date.now()}.png`, { type: imageFile.type || 'image/png' });
        const previewUrl = URL.createObjectURL(namedFile);
        setPastedImage((prev) => {
          if (prev) URL.revokeObjectURL(prev.previewUrl);
          return { file: namedFile, previewUrl };
        });
        return;
      }

      // 2. Non-image files on landing screen → upload to workspace
      if (pastedFiles.length > 0 && tab === 'workspace') {
        e.preventDefault();
        setPendingWorkspaceFiles(pastedFiles);
        showToast(`Uploading ${pastedFiles.length} pasted file${pastedFiles.length === 1 ? '' : 's'}…`);
        return;
      }

      // 3. Plain text → Google Form URL jumps to Form Agent; other text fills DAG prompt bar
      const text = data.getData('text/plain')?.trim() ?? '';
      if (!text) return;

      const formMatch = text.match(GOOGLE_FORM_URL_RE);
      if (formMatch) {
        e.preventDefault();
        setInitialFormUrl(formMatch[0]);
        setTab('forms');
        showToast('Google Form link detected — opened Form Agent');
        return;
      }

      if (tab === 'workspace') {
        e.preventDefault();
        setInitialPrompt(text);
        setInitialPromptKey((k) => k + 1);
        showToast('Pasted text into prompt bar');
      }
    };

    window.addEventListener('paste', onPaste);
    return () => window.removeEventListener('paste', onPaste);
  }, [isOpsStatsRoute, tab]);

  const dismissPastedImage = () => {
    setPastedImage((prev) => {
      if (prev) URL.revokeObjectURL(prev.previewUrl);
      return null;
    });
  };

  const routePastedImageToStudio = (targetMode: StudioMode) => {
    if (!pastedImage) return;
    setStudioMode(targetMode);
    setStudioFile(pastedImage.file);
    setTab('studio');
    dismissPastedImage();
  };

  if (isOpsStatsRoute) {
    return (
      <div className="min-h-dvh overflow-x-hidden">
        <Suspense
          fallback={
            <div className="mx-auto max-w-4xl space-y-4 px-4 py-10 sm:px-6">
              <div className="wp-skeleton h-8 w-44" />
              <div className="grid grid-cols-2 gap-3 sm:grid-cols-4">
                <div className="wp-skeleton h-20" />
                <div className="wp-skeleton h-20" />
                <div className="wp-skeleton h-20" />
                <div className="wp-skeleton h-20" />
              </div>
              <div className="wp-skeleton h-52" />
            </div>
          }
        >
          <AdminStatsPage />
        </Suspense>
      </div>
    );
  }

  const activeTabMeta = TABS.find((t) => t.id === tab) ?? TABS[0];
  const isLocalFirstTab = tab === 'studio' || tab === 'forms';

  return (
    <div className="flex min-h-dvh w-full overflow-x-clip bg-[var(--wp-canvas)]">
      {/* Desktop App-Shell Sidebar (shows at lg >=1024px so phones & tablets get full width) */}
      <aside
        aria-label="Workspace sidebar"
        className={`wp-sidebar sticky top-0 hidden h-dvh shrink-0 flex-col overflow-hidden lg:flex ${
          sidebarCollapsed ? 'w-[68px]' : 'w-[240px]'
        }`}
      >
        {/* Brand + collapse toggle (stacked cleanly when collapsed — zero overlap) */}
        {sidebarCollapsed ? (
          <div className="flex flex-col items-center gap-2 border-b border-[var(--wp-border)] py-3">
            <button
              type="button"
              onClick={() => setTab('workspace')}
              title="WorkPilot Home"
              className="transition-transform duration-100 active:scale-[0.96]"
            >
              <span
                aria-hidden="true"
                className="wp-brand-mark-box font-mono-wp grid h-8 w-8 place-items-center rounded-lg bg-[var(--wp-accent)] text-[11px] font-bold text-[var(--wp-accent-fg)]"
              >
                WP
              </span>
            </button>
            <button
              type="button"
              onClick={() => setSidebarCollapsed(false)}
              aria-label="Expand sidebar"
              title="Expand sidebar"
              className="inline-flex h-8 w-8 items-center justify-center rounded-lg border border-[var(--wp-border-strong)] bg-[var(--wp-surface)] text-xs font-bold text-[var(--wp-text)] transition hover:bg-[var(--wp-accent)] hover:text-[var(--wp-accent-fg)]"
            >
              »
            </button>
          </div>
        ) : (
          <div className="flex h-14 items-center justify-between gap-2 border-b border-[var(--wp-border)] px-3.5">
            <button
              type="button"
              onClick={() => setTab('workspace')}
              className="flex min-w-0 items-center gap-2.5 text-left transition-transform duration-100 active:scale-[0.98]"
            >
              <span
                aria-hidden="true"
                className="wp-brand-mark-box font-mono-wp grid h-7 w-7 shrink-0 place-items-center rounded-lg bg-[var(--wp-accent)] text-[11px] font-bold text-[var(--wp-accent-fg)]"
              >
                WP
              </span>
              <span className="truncate text-[15px] font-semibold tracking-tight text-[var(--wp-text)]">
                WorkPilot
              </span>
            </button>

            <button
              type="button"
              onClick={() => setSidebarCollapsed(true)}
              aria-label="Collapse sidebar"
              title="Collapse sidebar"
              className="inline-flex h-7 w-7 shrink-0 items-center justify-center rounded-md border border-[var(--wp-border-strong)] bg-[var(--wp-surface)] text-xs font-semibold text-[var(--wp-text-muted)] transition hover:bg-[var(--wp-surface-hover)] hover:text-[var(--wp-text)]"
            >
              «
            </button>
          </div>
        )}

        {/* Search trigger */}
        <div className="p-3 pb-2">
          <button
            type="button"
            onClick={() => setPaletteOpen(true)}
            aria-label="Search tools and commands"
            className={`flex w-full items-center rounded-xl border border-[var(--wp-border)] bg-[var(--wp-surface)] text-xs text-[var(--wp-text-muted)] transition hover:border-[var(--wp-border-strong)] hover:text-[var(--wp-text)] ${
              sidebarCollapsed ? 'h-10 justify-center px-0' : 'justify-between gap-2 px-3 py-2.5'
            }`}
          >
            <span className="flex items-center gap-2 truncate">
              <span aria-hidden="true" className="text-sm leading-none">⌕</span>
              {!sidebarCollapsed && <span>Search everything</span>}
            </span>
            {!sidebarCollapsed && <kbd className="wp-kbd">⌘K</kbd>}
          </button>
        </div>

        {/* Scrollable navigation rail */}
        <div className="min-h-0 flex-1 overflow-y-auto px-2.5 py-1.5">
          <nav className="space-y-0.5" aria-label="Main navigation">
            {TABS.map((item) => {
              const active = tab === item.id;
              return (
                <button
                  key={item.id}
                  type="button"
                  onClick={() => {
                    setTab(item.id);
                    if (item.id !== 'drop') setDropCode('');
                  }}
                  title={sidebarCollapsed ? item.label : undefined}
                  aria-current={active ? 'page' : undefined}
                  className={`flex items-center gap-2.5 rounded-xl text-[13px] font-medium transition-colors duration-150 ${
                    sidebarCollapsed ? 'mx-auto h-10 w-10 justify-center px-0' : 'w-full px-2.5 py-2'
                  } ${
                    active
                      ? 'bg-[var(--wp-sidebar-active)] font-semibold text-[var(--wp-accent-fg)]'
                      : 'text-[var(--wp-text-muted)] hover:bg-[var(--wp-surface-hover)] hover:text-[var(--wp-text)]'
                  }`}
                >
                  <span
                    aria-hidden="true"
                    className="w-5 shrink-0 text-center text-sm leading-none"
                  >
                    {item.icon}
                  </span>
                  {!sidebarCollapsed && <span className="truncate">{item.label}</span>}
                </button>
              );
            })}
          </nav>

          {/* Expandable category quick-jump list */}
          {!sidebarCollapsed && (
            <div className="mt-5 border-t border-[var(--wp-border)] pt-4">
              <p className="font-mono-wp mb-2 px-2.5 text-[10px] font-medium uppercase tracking-wider text-[var(--wp-text-subtle)]">
                Quick Tools
              </p>
              <div className="space-y-1">
                {SIDEBAR_CATEGORIES.map((cat) => {
                  const isOpen = openCat === cat.id;
                  return (
                    <div key={cat.id}>
                      <button
                        type="button"
                        onClick={() => setOpenCat((prev) => (prev === cat.id ? null : cat.id))}
                        className={`flex w-full items-center justify-between gap-2 rounded-lg px-2 py-1.5 text-left text-[13px] font-medium transition ${
                          isOpen
                            ? 'bg-[var(--wp-sidebar-active)] text-[var(--wp-text)]'
                            : 'text-[var(--wp-text-muted)] hover:bg-[var(--wp-surface-hover)] hover:text-[var(--wp-text)]'
                        }`}
                      >
                        <span className="flex min-w-0 items-center gap-2">
                          <span aria-hidden="true" className={`wp-cat-icon ${cat.tone}`}>
                            {cat.icon}
                          </span>
                          <span className="truncate">{cat.label}</span>
                        </span>
                        <span className="font-mono-wp flex shrink-0 items-center gap-1.5 text-[10px] text-[var(--wp-text-subtle)]">
                          <span>{cat.count}</span>
                          <span>{isOpen ? '▾' : '›'}</span>
                        </span>
                      </button>
                      {isOpen && (
                        <ul className="ml-8 mt-1 space-y-0.5 border-l border-[var(--wp-border)] pl-3">
                          {cat.links.map((link) => (
                            <li key={link.href}>
                              <a
                                href={link.href}
                                className="block rounded-md px-2 py-1 text-xs text-[var(--wp-text-muted)] transition hover:bg-[var(--wp-surface-hover)] hover:text-[var(--wp-text)]"
                              >
                                {link.label}
                              </a>
                            </li>
                          ))}
                        </ul>
                      )}
                    </div>
                  );
                })}
              </div>
            </div>
          )}
        </div>

        {/* Bottom sidebar utilities (compact so Engine ready is never clipped) */}
        <div className="shrink-0 space-y-1.5 border-t border-[var(--wp-border)] px-3 py-2.5">
          {!sidebarCollapsed ? (
            <>
              <button
                type="button"
                onClick={() => setFeedbackOpen(true)}
                className="flex w-full items-center justify-center gap-2 rounded-lg border border-[var(--wp-border-strong)] bg-[var(--wp-surface)] px-3 py-2 text-xs font-medium text-[var(--wp-text)] transition hover:border-[var(--wp-accent)] hover:text-[var(--wp-accent-text)]"
              >
                <span aria-hidden="true">💬</span>
                <span>Send Feedback</span>
              </button>
              <div className="flex items-center justify-between px-1 pt-0.5 text-[11px] text-[var(--wp-text-muted)]">
                <button
                  type="button"
                  onClick={() => setPrivacyOpen(true)}
                  className="transition hover:text-[var(--wp-text)]"
                >
                  Privacy
                </button>
                <button
                  type="button"
                  onClick={toggleTheme}
                  className="inline-flex items-center gap-1 transition hover:text-[var(--wp-text)]"
                >
                  <span aria-hidden="true">{theme === 'dark' ? '☀' : '☾'}</span>
                  <span>{theme === 'dark' ? 'Light' : 'Dark'}</span>
                </button>
              </div>
              <div className="font-mono-wp flex items-center gap-1.5 px-1 text-[10px] text-[var(--wp-text-subtle)]">
                <span
                  aria-hidden="true"
                  className={`h-1.5 w-1.5 rounded-full ${
                    apiState === 'ready'
                      ? 'bg-[#10B981]'
                      : apiState === 'warming'
                        ? 'animate-pulse bg-[#F59E0B]'
                        : 'bg-[#71717A]'
                  }`}
                />
                <span>
                  {apiState === 'ready'
                    ? 'Engine ready'
                    : apiState === 'warming'
                      ? 'Waking engine…'
                      : 'Browser-only mode'}
                </span>
              </div>
            </>
          ) : (
            <button
              type="button"
              onClick={toggleTheme}
              aria-label={`Switch to ${theme === 'dark' ? 'light' : 'dark'} mode`}
              className="mx-auto flex h-9 w-9 items-center justify-center rounded-lg border border-[var(--wp-border)] text-sm text-[var(--wp-text-muted)] hover:bg-[var(--wp-surface-hover)] hover:text-[var(--wp-text)]"
            >
              {theme === 'dark' ? '☀' : '☾'}
            </button>
          )}
        </div>
      </aside>

      {/* Right Main Column */}
      <div className="flex min-w-0 w-full flex-1 flex-col">
        <header
          className={`wp-header safe-top sticky top-0 z-30 ${
            scrolled ? 'wp-header-scrolled' : ''
          }`}
        >
          <div className="flex h-14 items-center justify-between gap-2 px-4 sm:px-6">
            {/* Mobile/Tablet brand mark / Desktop breadcrumb */}
            <div className="flex min-w-0 items-center gap-2.5">
              <button
                type="button"
                onClick={() => setTab('workspace')}
                className="flex shrink-0 items-center gap-2 text-left lg:hidden"
              >
                <span
                  aria-hidden="true"
                  className="wp-brand-mark-box font-mono-wp grid h-7 w-7 place-items-center rounded-lg bg-[var(--wp-accent)] text-[11px] font-bold text-[var(--wp-accent-fg)]"
                >
                  WP
                </span>
                <span className="text-[15px] font-semibold tracking-tight">WorkPilot</span>
              </button>

              <div className="hidden items-center gap-2 text-xs lg:flex">
                {sidebarCollapsed && (
                  <button
                    type="button"
                    onClick={() => setSidebarCollapsed(false)}
                    aria-label="Open sidebar"
                    title="Open sidebar"
                    className="inline-flex h-7 items-center gap-1 rounded-md border border-[var(--wp-border-strong)] bg-[var(--wp-surface)] px-2 text-[11px] font-medium text-[var(--wp-text)] transition hover:bg-[var(--wp-surface-hover)]"
                  >
                    <span aria-hidden="true">☰</span>
                    <span>Menu</span>
                  </button>
                )}
                <button
                  type="button"
                  onClick={() => setTab('workspace')}
                  className="text-[var(--wp-text-muted)] transition hover:text-[var(--wp-text)]"
                >
                  WorkPilot
                </button>
                <span className="text-[var(--wp-text-subtle)]">/</span>
                <span className="font-medium text-[var(--wp-text)]">{activeTabMeta.label}</span>
              </div>
            </div>

            {/* Right contextual status & quick controls (Theme toggle placed right next to Zero-login) */}
            <div className="flex shrink-0 items-center gap-2">
              <span
                className="wp-badge-emerald hidden items-center gap-1.5 px-2.5 py-1 font-mono-wp text-[11px] font-medium sm:inline-flex"
                title="Privacy status"
              >
                <span aria-hidden="true" className="h-1.5 w-1.5 rounded-full bg-[#10B981]" />
                {isLocalFirstTab ? 'Local-first' : 'Zero-login'}
              </span>

              <button
                type="button"
                onClick={toggleTheme}
                aria-label={`Switch to ${theme === 'dark' ? 'light' : 'dark'} mode`}
                title={`Switch to ${theme === 'dark' ? 'light' : 'dark'} mode`}
                className="inline-flex min-h-[38px] min-w-[38px] items-center justify-center gap-1.5 rounded-lg border border-[var(--wp-border)] bg-[var(--wp-surface)] px-2 text-xs font-medium text-[var(--wp-text)] transition active:scale-[0.98] hover:bg-[var(--wp-surface-hover)] sm:min-h-[32px] sm:px-2.5"
              >
                <span aria-hidden="true" className="text-sm leading-none">{theme === 'dark' ? '☀' : '☾'}</span>
                <span className="hidden sm:inline">{theme === 'dark' ? 'Light' : 'Dark'}</span>
              </button>

              <button
                type="button"
                onClick={() => setPaletteOpen(true)}
                aria-label="Search tools"
                className="inline-flex min-h-[38px] min-w-[38px] items-center justify-center rounded-lg border border-[var(--wp-border)] bg-[var(--wp-surface)] text-sm text-[var(--wp-text-muted)] transition active:scale-[0.98] hover:bg-[var(--wp-surface-hover)] lg:hidden"
              >
                <span aria-hidden="true">⌕</span>
              </button>
            </div>
          </div>
        </header>

        <main className="min-w-0 flex-1">
        <Suspense
          fallback={
            <div className="mx-auto max-w-6xl space-y-5 px-4 py-8 sm:px-6">
              <div className="space-y-2">
                <div className="wp-skeleton h-8 w-52" />
                <div className="wp-skeleton h-4 w-80 max-w-full" />
              </div>
              <div className="wp-skeleton h-48 w-full" />
              <div className="grid gap-3 sm:grid-cols-3">
                <div className="wp-skeleton h-28" />
                <div className="wp-skeleton h-28" />
                <div className="wp-skeleton h-28" />
              </div>
            </div>
          }
        >
          {tab === 'studio' && (
            <StudioPage
              initialMode={studioMode}
              initialResizerPreset={resizerPreset}
              initialFile={studioFile}
              onInitialConsumed={() => setStudioFile(null)}
              onDropCreated={(drop) => {
                setDropCode('');
                setCreatedDropHandoff(drop);
                setTab('drop');
              }}
            />
          )}
          {tab === 'workspace' && (
            <WorkspacePage
              key={workspaceRefreshKey}
              initialPrompt={initialPrompt}
              initialPromptKey={initialPromptKey}
              pendingUploadFiles={pendingWorkspaceFiles}
              onPendingUploadConsumed={() => setPendingWorkspaceFiles(null)}
              onNavigate={(next) => setTab(next)}
              onOpenToolkit={(toolName) => {
                if (toolName) setInitialTool(toolName);
                setTab('toolkit');
              }}
            />
          )}
          {tab === 'toolkit' && <ToolkitPage initialToolName={initialTool} />}
          {tab === 'forms' && (
            <FormAgentPage
              initialPreset={initial.formPreset}
              autoDemo={initial.demoResume}
              initialFormUrl={initialFormUrl}
              onInitialUrlConsumed={() => setInitialFormUrl(undefined)}
            />
          )}
          {tab === 'drop' && (
            <ProtectedTextPage
              initialCode={dropCode || undefined}
              initialCreatedDrop={createdDropHandoff}
              onInitialCreatedConsumed={() => setCreatedDropHandoff(null)}
              onSentToWorkspace={() => {
                setWorkspaceRefreshKey((k) => k + 1);
                setTab('workspace');
              }}
            />
          )}
          {tab === 'history' && <HistoryPage />}
        </Suspense>
      </main>

      {initial.seoMeta && (
        <SeoGuideSection
          route={initial.seoMeta}
          relatedRoutes={SEO_ROUTES.filter((r) => r.path !== initial.seoMeta?.path).slice(0, 5)}
        />
      )}

      <footer className="mb-20 border-t border-[var(--wp-border)] bg-[var(--wp-canvas)] lg:mb-0">
        <div className="mx-auto max-w-6xl space-y-3 px-4 py-5 text-[11px] text-[var(--wp-text-muted)] sm:px-6">
          <nav aria-label="Popular tools" className="flex flex-wrap items-center gap-x-3.5 gap-y-2">
            <span className="font-mono-wp text-[10px] font-semibold uppercase tracking-wider text-[var(--wp-text-subtle)]">
              Popular tools
            </span>
            {SEO_ROUTES.map((route) => (
              <a
                key={route.path}
                href={route.path}
                className="transition-colors hover:text-[var(--wp-text)] hover:underline underline-offset-4"
              >
                {route.heading.split(' (')[0]}
              </a>
            ))}
          </nav>
          <div className="flex flex-wrap items-center justify-between gap-3 border-t border-[var(--wp-border)] pt-3">
            <div className="flex flex-wrap items-center gap-3">
              <span className="font-medium text-[var(--wp-text)]">WorkPilot</span>
              <button
                type="button"
                onClick={() => setTab('history')}
                className="transition-colors hover:text-[var(--wp-text)] lg:hidden"
              >
                History
              </button>
              <button
                type="button"
                onClick={() => setFeedbackOpen(true)}
                className="rounded-md border border-[var(--wp-border)] bg-[var(--wp-surface)] px-2.5 py-1 text-[11px] font-medium text-[var(--wp-text)] transition hover:bg-[var(--wp-surface-hover)]"
              >
                Suggestions
              </button>
              <button
                type="button"
                onClick={() => setPrivacyOpen(true)}
                className="transition-colors hover:text-[var(--wp-text)]"
              >
                Privacy
              </button>
            </div>
            <span className="font-mono-wp inline-flex items-center gap-1.5 text-[11px] text-[var(--wp-text-muted)]">
              <span
                aria-hidden="true"
                className={`h-2 w-2 rounded-full ${
                  apiState === 'ready'
                    ? 'bg-[#10B981]'
                    : apiState === 'warming'
                      ? 'animate-pulse bg-[#F59E0B]'
                      : 'bg-[#71717A]'
                }`}
              />
              <span>
                {apiState === 'ready'
                  ? 'Ready'
                  : apiState === 'warming'
                    ? 'Waking up…'
                    : 'Offline'}
              </span>
            </span>
          </div>
        </div>
      </footer>

      {/* Mobile/Tablet native translucent bottom tab bar (5 core destinations) */}
      <nav
        aria-label="Mobile navigation"
        className="wp-mobile-nav safe-bottom fixed inset-x-0 bottom-0 z-30 grid grid-cols-5 lg:hidden"
      >
        {MOBILE_TABS.map((item) => {
          const active = tab === item.id;
          return (
            <button
              key={item.id}
              type="button"
              onClick={() => {
                setTab(item.id);
                if (item.id !== 'drop') setDropCode('');
                window.scrollTo({ top: 0 });
              }}
              aria-current={active ? 'page' : undefined}
              className={`flex min-h-[56px] flex-col items-center justify-center gap-0.5 px-1 py-1.5 text-[10px] font-medium transition-colors active:scale-[0.96] ${
                active
                  ? 'text-[var(--wp-accent)]'
                  : 'text-[var(--wp-text-muted)]'
              }`}
            >
              <span aria-hidden="true" className="text-[17px] leading-none">
                {item.icon}
              </span>
              <span className="truncate">{item.shortLabel}</span>
            </button>
          );
        })}
      </nav>

      {/* Subtle desktop floating Feedback pill removed since it lives cleanly inside the sidebar */}
      </div>

      {/* Smart Paste Image Quick Action Bar (Apple-style floating glass) */}
      {pastedImage && (
        <div
          role="dialog"
          aria-label="Clipboard image actions"
          className="wp-glass-toolbar fixed inset-x-4 bottom-20 z-40 mx-auto max-w-2xl rounded-2xl p-3 md:bottom-6"
        >
          <div className="flex flex-wrap items-center gap-3">
            <img
              src={pastedImage.previewUrl}
              alt="Pasted clipboard preview"
              className="h-12 w-12 shrink-0 rounded-lg border border-[var(--wp-border)] bg-white object-cover"
            />
            <div className="min-w-0 flex-1">
              <p className="font-mono-wp text-[10px] font-medium uppercase tracking-wider text-[var(--wp-text-muted)]">
                Image pasted from clipboard
              </p>
              <div className="mt-1.5 flex flex-wrap gap-1.5">
                <button
                  type="button"
                  onClick={() => routePastedImageToStudio('scan')}
                  className="wp-btn wp-btn-primary px-2.5 py-1 text-[11px]"
                >
                  Scan to Clean PDF
                </button>
                <button
                  type="button"
                  onClick={() => routePastedImageToStudio('resizer')}
                  className="wp-btn wp-btn-secondary px-2.5 py-1 text-[11px]"
                >
                  Photo/Sign Resizer
                </button>
                <button
                  type="button"
                  onClick={() => routePastedImageToStudio('edit')}
                  className="wp-btn wp-btn-secondary px-2.5 py-1 text-[11px]"
                >
                  Add to Studio
                </button>
              </div>
            </div>
            <button
              type="button"
              onClick={dismissPastedImage}
              aria-label="Dismiss pasted image bar"
              className="inline-flex h-9 w-9 items-center justify-center rounded-lg border border-[var(--wp-border)] bg-[var(--wp-surface)] text-sm text-[var(--wp-text-muted)] hover:bg-[var(--wp-surface-hover)] hover:text-[var(--wp-text)]"
            >
              ×
            </button>
          </div>
        </div>
      )}

      {/* Subtle Smart Paste Toast (floating glass pill) */}
      {smartPasteToast && (
        <div
          role="status"
          className="wp-glass-toolbar fixed right-4 top-16 z-40 rounded-full px-3.5 py-1.5 text-xs font-medium text-[var(--wp-text)]"
        >
          {smartPasteToast}
        </div>
      )}

      <FeedbackModal open={feedbackOpen} onClose={() => setFeedbackOpen(false)} />
      <PrivacyModal open={privacyOpen} onClose={() => setPrivacyOpen(false)} />

      <CommandPalette
        open={paletteOpen}
        onClose={() => setPaletteOpen(false)}
        onNavigate={(next) => setTab(next)}
        onOpenTool={(toolName) => {
          setInitialTool(toolName);
          setTab('toolkit');
        }}
        onOpenDropCode={(code) => {
          setDropCode(code);
          setTab('drop');
        }}
        onRunPrompt={(text) => {
          setInitialPrompt(text);
          setWorkspaceRefreshKey((k) => k + 1);
          setTab('workspace');
        }}
        theme={theme}
        onToggleTheme={toggleTheme}
      />
    </div>
  );
}
