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
  { id: 'studio', label: 'Studio', shortLabel: 'Studio', icon: '✦' },
  { id: 'workspace', label: 'Workspace', shortLabel: 'Home', icon: '⌂' },
  { id: 'toolkit', label: 'Tools', shortLabel: 'Tools', icon: '⊞' },
  { id: 'forms', label: 'Form Agent', shortLabel: 'Forms', icon: '▤' },
  { id: 'drop', label: 'Quick Drop', shortLabel: 'Drop', icon: '⇅' },
  { id: 'history', label: 'History', shortLabel: 'History', icon: '◷' },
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

  useEffect(() => {
    document.documentElement.setAttribute('data-theme', theme);
  }, [theme]);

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
    if (initial.seoMeta && initial.seoMeta.tab === tab) {
      document.title = initial.seoMeta.title;
      trackSelfPageview(initial.seoMeta.path);
      return;
    }
    const routePath = tab === 'workspace' ? '/' : `/${tab}`;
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
      <div className="min-h-screen">
        <Suspense
          fallback={
            <div className="font-mono-wp mx-auto max-w-4xl px-6 py-12 text-xs font-bold uppercase text-neutral-600">
              Loading stats…
            </div>
          }
        >
          <AdminStatsPage />
        </Suspense>
      </div>
    );
  }

  return (
    <div className="flex min-h-screen flex-col">
      <header className="border-b-2 border-[#171717] bg-[#fffdf5]">
        <div className="mx-auto flex max-w-6xl items-center justify-between gap-2 px-4 py-2.5 sm:gap-4 sm:px-6 sm:py-3">
          <button
            type="button"
            onClick={() => setTab('workspace')}
            className="flex shrink-0 items-center gap-2 text-left"
          >
            <span
              aria-hidden="true"
              className="font-mono-wp grid h-8 w-8 place-items-center border-2 border-[#171717] bg-[#ffdf38] text-xs font-bold"
            >
              WP
            </span>
            <span className="text-lg font-bold tracking-tight sm:text-xl">WorkPilot</span>
          </button>

          <nav className="hidden items-center gap-1 md:flex" aria-label="Main navigation">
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
                  className={`px-3 py-1.5 text-xs font-bold transition ${
                    active
                      ? 'border-2 border-[#171717] bg-[#ffdf38]'
                      : 'border-2 border-transparent text-neutral-700 hover:bg-neutral-100 hover:text-[#171717]'
                  }`}
                >
                  {item.label}
                </button>
              );
            })}
          </nav>

          <div className="flex shrink-0 items-center gap-1.5 sm:gap-2">
            <button
              type="button"
              onClick={() => setFeedbackOpen(true)}
              aria-label="Suggestions or comments"
              title="Suggestions or comments"
              className="font-mono-wp inline-flex min-h-[36px] items-center gap-1.5 border-2 border-[#171717] bg-white px-2.5 py-1 text-[11px] font-bold hover:bg-[#ffdf38] md:hidden"
            >
              <span aria-hidden="true">💬</span>
            </button>

            <button
              type="button"
              onClick={toggleTheme}
              aria-label={`Switch to ${theme === 'dark' ? 'light' : 'dark'} mode`}
              title={`Switch to ${theme === 'dark' ? 'light' : 'dark'} mode`}
              className="font-mono-wp inline-flex min-h-[36px] items-center gap-1.5 border-2 border-[#171717] bg-white px-2.5 py-1 text-[11px] font-bold hover:bg-neutral-100"
            >
              <span aria-hidden="true">{theme === 'dark' ? '☀' : '☾'}</span>
              <span className="hidden sm:inline">{theme === 'dark' ? 'Light' : 'Dark'}</span>
            </button>

            <button
              type="button"
              onClick={() => setPaletteOpen(true)}
              aria-label="Search"
              className="font-mono-wp inline-flex min-h-[36px] items-center gap-2 border-2 border-[#171717] bg-white px-2.5 py-1 text-[11px] font-bold hover:bg-neutral-100 sm:px-3"
            >
              <span>Search</span>
              <kbd className="hidden text-[10px] text-neutral-500 sm:inline">⌘K</kbd>
            </button>
          </div>
        </div>
      </header>

      <main className="flex-1">
        <Suspense
          fallback={
            <div className="font-mono-wp mx-auto max-w-6xl px-6 py-12 text-xs font-bold uppercase text-neutral-600">
              Loading view…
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

      <footer className="mb-16 border-t border-neutral-300 bg-[#fffdf5] md:mb-0">
        <div className="font-mono-wp mx-auto max-w-6xl space-y-3 px-4 py-4 text-[11px] text-neutral-500 sm:px-6">
          <nav aria-label="Popular tools" className="flex flex-wrap items-center gap-x-3 gap-y-1.5">
            <span className="font-bold uppercase tracking-wider text-neutral-600">Popular tools:</span>
            {SEO_ROUTES.map((route) => (
              <a
                key={route.path}
                href={route.path}
                className="underline-offset-2 hover:underline hover:text-[#171717]"
              >
                {route.heading.split(' (')[0]}
              </a>
            ))}
          </nav>
          <div className="flex flex-wrap items-center justify-between gap-3 border-t border-neutral-300 pt-3">
            <div className="flex items-center gap-3">
              <span>WorkPilot</span>
              <button
                type="button"
                onClick={() => setFeedbackOpen(true)}
                className="border border-[#171717] bg-white px-2.5 py-1 text-[11px] font-bold text-[#171717] hover:bg-[#ffdf38]"
              >
                Suggestions / Comment
              </button>
              <button
                type="button"
                onClick={() => setPrivacyOpen(true)}
                className="underline hover:text-[#171717]"
              >
                Privacy
              </button>
            </div>
            <span className="inline-flex items-center gap-1.5 text-[11px] text-neutral-500">
              <span
                aria-hidden="true"
                className={`h-2 w-2 rounded-full ${
                  apiState === 'ready'
                    ? 'bg-emerald-500'
                    : apiState === 'warming'
                      ? 'animate-pulse bg-amber-400'
                      : 'bg-neutral-400'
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

      {/* Mobile app-like bottom tab bar */}
      <nav
        aria-label="Mobile navigation"
        className="wp-mobile-nav fixed inset-x-0 bottom-0 z-30 grid grid-cols-6 border-t-2 border-[#171717] bg-[#fffdf5] md:hidden"
        style={{ paddingBottom: 'env(safe-area-inset-bottom, 0px)' }}
      >
        {TABS.map((item) => {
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
              className={`flex min-h-[54px] flex-col items-center justify-center gap-0.5 px-1 py-1.5 text-[10px] font-bold transition ${
                active
                  ? 'bg-[#ffdf38] text-[#171717]'
                  : 'text-neutral-600 hover:text-[#171717]'
              }`}
            >
              <span aria-hidden="true" className="text-sm leading-none">
                {item.icon}
              </span>
              <span className="truncate">{item.shortLabel}</span>
            </button>
          );
        })}
      </nav>

      {/* Highly visible, unobtrusive floating Suggestions pill on tablet/desktop */}
      <button
        type="button"
        onClick={() => setFeedbackOpen(true)}
        aria-label="Send suggestions or comments"
        className="wp-fab-feedback fixed bottom-5 right-5 z-30 hidden items-center gap-2 border-2 border-[#171717] bg-[#ffdf38] px-4 py-2.5 text-xs font-bold text-[#171717] transition hover:-translate-y-0.5 md:inline-flex"
        style={{ boxShadow: '4px 4px 0 #171717' }}
      >
        <span aria-hidden="true">💬</span>
        <span>Suggestions</span>
      </button>

      {/* Smart Paste Image Quick Action Bar */}
      {pastedImage && (
        <div
          role="dialog"
          aria-label="Clipboard image actions"
          className="fixed inset-x-4 bottom-20 z-40 mx-auto max-w-2xl border-[3px] border-[#171717] bg-[#ffdf38] p-3 md:bottom-6"
          style={{ boxShadow: '6px 6px 0 #171717' }}
        >
          <div className="flex flex-wrap items-center gap-3">
            <img
              src={pastedImage.previewUrl}
              alt="Pasted clipboard preview"
              className="h-12 w-12 shrink-0 border-2 border-[#171717] bg-white object-cover"
            />
            <div className="min-w-0 flex-1">
              <p className="font-mono-wp text-[10px] font-bold uppercase tracking-wider">
                Image pasted from clipboard
              </p>
              <div className="mt-1.5 flex flex-wrap gap-1.5">
                <button
                  type="button"
                  onClick={() => routePastedImageToStudio('scan')}
                  className="font-mono-wp border-2 border-[#171717] bg-[#ceff75] px-2.5 py-1 text-[11px] font-bold hover:bg-white"
                >
                  Scan to Clean PDF
                </button>
                <button
                  type="button"
                  onClick={() => routePastedImageToStudio('resizer')}
                  className="font-mono-wp border-2 border-[#171717] bg-[#c4adff] px-2.5 py-1 text-[11px] font-bold hover:bg-white"
                >
                  Portal Photo/Sign Resizer
                </button>
                <button
                  type="button"
                  onClick={() => routePastedImageToStudio('edit')}
                  className="font-mono-wp border-2 border-[#171717] bg-white px-2.5 py-1 text-[11px] font-bold hover:bg-neutral-100"
                >
                  Add to Studio
                </button>
              </div>
            </div>
            <button
              type="button"
              onClick={dismissPastedImage}
              aria-label="Dismiss pasted image bar"
              className="font-mono-wp border-2 border-[#171717] bg-white px-2 py-1 text-xs font-bold hover:bg-[#ff8d63]"
            >
              ×
            </button>
          </div>
        </div>
      )}

      {/* Subtle Smart Paste Toast */}
      {smartPasteToast && (
        <div
          role="status"
          className="font-mono-wp fixed right-4 top-16 z-40 border-2 border-[#171717] bg-[#ceff75] px-3 py-1.5 text-[11px] font-bold"
          style={{ boxShadow: '3px 3px 0 #171717' }}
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
