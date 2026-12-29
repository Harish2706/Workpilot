import { useEffect, useMemo, useState } from 'react';
import { createDrop } from '../api/drops';
import { submitFeedback } from '../api/feedback';
import { deleteFile, listFiles, uploadFiles } from '../api/files';
import {
  matchFormQuestions,
  parsePublicGoogleForm,
  type FormQuestionInput,
  type FormSuggestionItem,
  type PublicFormField,
} from '../api/formAgent';
import { DropZone } from '../components/DropZone';
import { EdgeExtensionCta } from '../components/EdgeExtensionCta';
import type { CreateDropResponse, UploadedFileDto } from '../types';
import { trackEvent } from '../utils/analytics';
import {
  buildPrefilledGoogleFormUrl,
  parseGoogleFormPrefillUrl,
  RECOMMENDED_MAX_URL_LENGTH,
} from '../utils/googleFormUrl';
import { matchQuestionsInBrowser } from '../utils/clientFormExtractor';
import { saveLocalHistoryEntry } from '../utils/localHistory';

type SourceMode = 'upload' | 'text';
type InputMode = 'questions' | 'url';
type ReviewFilter = 'ALL' | 'MISSING' | 'LOW';

interface Preset {
  id: string;
  label: string;
  questions: string[];
}

const PRESETS: Preset[] = [
  {
    id: 'internship',
    label: 'Internship Application',
    questions: [
      'Full Name',
      'Email Address',
      'Phone Number',
      'College / University',
      'Degree / Branch',
      'Graduation Year',
      'CGPA',
      'GitHub Profile URL',
      'LinkedIn Profile URL',
      'Technical Skills',
    ],
  },
  {
    id: 'lab',
    label: 'College Lab Registration',
    questions: [
      'Student Name',
      'Roll / Register Number',
      'Email Address',
      'Phone Number',
      'Degree / Branch',
      'Batch / Year',
    ],
  },
  {
    id: 'scholarship',
    label: 'Scholarship Form',
    questions: [
      'Applicant Full Name',
      'Email ID',
      'Mobile Number',
      'Institution Name',
      'Course / Degree',
      'CGPA / GPA',
      'Graduation Year',
      'Home Address',
    ],
  },
];

const SUPPORTED_SOURCE_EXTS = new Set(['pdf', 'docx', 'doc', 'txt', 'md', 'csv', 'tsv', 'json']);

function confidenceBadge(confidence: FormSuggestionItem['confidence']): {
  label: string;
  bg: string;
} {
  if (confidence === 'EXACT') return { label: 'Exact', bg: 'bg-[#ceff75]' };
  if (confidence === 'SUGGESTED') return { label: 'Suggested', bg: 'bg-[#ffdf38]' };
  return { label: 'Missing', bg: 'bg-[#ff8d63]' };
}

function escapeCsvCell(value: string): string {
  if (/[",\n\r]/.test(value)) {
    return `"${value.replace(/"/g, '""')}"`;
  }
  return value;
}

function triggerTextDownload(content: string, filename: string, mimeType: string) {
  const blob = new Blob([content], { type: mimeType });
  const url = URL.createObjectURL(blob);
  const link = document.createElement('a');
  link.href = url;
  link.download = filename;
  document.body.appendChild(link);
  link.click();
  link.remove();
  window.setTimeout(() => URL.revokeObjectURL(url), 1000);
}

const DRAFT_STORAGE_KEY = 'workpilot.formAgentDraft';
const PROFILE_STORAGE_KEY = 'workpilot.savedProfile';

interface SavedProfile {
  fullName: string;
  rollNo: string;
  phone: string;
  email: string;
  college: string;
  degree: string;
  gradYear: string;
  cgpa: string;
  github: string;
  linkedin: string;
}

const EMPTY_PROFILE: SavedProfile = {
  fullName: '',
  rollNo: '',
  phone: '',
  email: '',
  college: '',
  degree: '',
  gradYear: '',
  cgpa: '',
  github: '',
  linkedin: '',
};

function profileToSourceText(p: SavedProfile): string {
  const lines: string[] = [];
  if (p.fullName.trim()) lines.push(`Name: ${p.fullName.trim()}`);
  if (p.rollNo.trim()) lines.push(`Roll No: ${p.rollNo.trim()}`);
  if (p.phone.trim()) lines.push(`Phone: ${p.phone.trim()}`);
  if (p.email.trim()) lines.push(`Email: ${p.email.trim()}`);
  if (p.college.trim()) lines.push(p.college.trim());
  if (p.degree.trim()) lines.push(`Degree: ${p.degree.trim()}`);
  if (p.gradYear.trim()) lines.push(`Graduation Year: ${p.gradYear.trim()}`);
  if (p.cgpa.trim()) lines.push(`CGPA: ${p.cgpa.trim()}`);
  if (p.github.trim()) lines.push(`GitHub: ${p.github.trim()}`);
  if (p.linkedin.trim()) lines.push(`LinkedIn: ${p.linkedin.trim()}`);
  return lines.join('\n');
}

const SAMPLE_RESUME = `Harish Kumar
Email: harish.kumar@college.edu
Phone: +91 98765 43210
Roll No: 22CS1045
GitHub: https://github.com/harish2706
LinkedIn: https://linkedin.com/in/harish-kumar
Degree: B.Tech Computer Science and Engineering
Anna University College of Engineering
Graduation Year: 2026
CGPA: 8.92 / 10
Address: 14 Gandhi Nagar, Chennai, Tamil Nadu
Technical Skills: Java, Spring Boot, React, TypeScript, PostgreSQL`;

interface FormAgentPageProps {
  initialPreset?: string;
  autoDemo?: boolean;
  initialFormUrl?: string;
  onInitialUrlConsumed?: () => void;
}

export function FormAgentPage({
  initialPreset,
  autoDemo,
  initialFormUrl,
  onInitialUrlConsumed,
}: FormAgentPageProps) {
  const [sourceMode, setSourceMode] = useState<SourceMode>('upload');
  const [sourceText, setSourceText] = useState('');
  const [files, setFiles] = useState<UploadedFileDto[]>([]);
  const [selectedIds, setSelectedIds] = useState<number[]>([]);
  const [uploading, setUploading] = useState(false);
  const [fileError, setFileError] = useState<string | null>(null);

  const [inputMode, setInputMode] = useState<InputMode>('questions');
  const [questionsText, setQuestionsText] = useState(() => {
    const preset = PRESETS.find((p) => p.id === initialPreset);
    return (preset ?? PRESETS[0]).questions.join('\n');
  });
  const [prefillTemplateUrl, setPrefillTemplateUrl] = useState('');
  const [useAiHook] = useState(false);
  const [draftLoaded, setDraftLoaded] = useState(false);

  const [matching, setMatching] = useState(false);
  const [matchStage, setMatchStage] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [suggestions, setSuggestions] = useState<FormSuggestionItem[]>([]);
  const [providerNote, setProviderNote] = useState<string | null>(null);
  const [filter, setFilter] = useState<ReviewFilter>('ALL');

  const [copiedKey, setCopiedKey] = useState<string | null>(null);
  const [sendingDrop, setSendingDrop] = useState(false);
  const [dropResult, setDropResult] = useState<CreateDropResponse | null>(null);
  const [dropError, setDropError] = useState<string | null>(null);
  const [extStatus, setExtStatus] = useState<{ kind: 'ok' | 'info' | 'err'; text: string; openUrl?: string } | null>(null);
  const [showExtInstall, setShowExtInstall] = useState(false);
  const [extInstalled, setExtInstalled] = useState(() =>
    typeof document !== 'undefined' && document.documentElement.getAttribute('data-wp-assist-bridge') === '1',
  );
  const [sendingExt, setSendingExt] = useState(false);
  const [viewMode, setViewMode] = useState<'ready' | 'raw'>('ready');
  const [ratingSent, setRatingSent] = useState<'up' | 'down' | null>(null);
  const [timeSavedMin, setTimeSavedMin] = useState<number>(0);

  // Regular public /viewform parsing state
  const [loadingPublicForm, setLoadingPublicForm] = useState(false);
  const [publicFormTitle, setPublicFormTitle] = useState('');
  const [publicFormFields, setPublicFormFields] = useState<PublicFormField[]>([]);
  const [publicFormError, setPublicFormError] = useState<string | null>(null);

  // Opt-in localStorage Saved Details profile (never sent to server/PostHog)
  const [profileOpen, setProfileOpen] = useState(false);
  const [profile, setProfile] = useState<SavedProfile>(() => {
    try {
      const raw = window.localStorage.getItem(PROFILE_STORAGE_KEY);
      if (raw) return { ...EMPTY_PROFILE, ...(JSON.parse(raw) as Partial<SavedProfile>) };
    } catch {
      // ignore storage errors
    }
    return EMPTY_PROFILE;
  });
  const [profileNotice, setProfileNotice] = useState<string | null>(null);

  // Restore saved local draft (unless deep-linked with a specific preset)
  useEffect(() => {
    try {
      const raw = window.localStorage.getItem(DRAFT_STORAGE_KEY);
      if (raw) {
        const draft = JSON.parse(raw) as {
          sourceText?: string;
          questionsText?: string;
          prefillTemplateUrl?: string;
          sourceMode?: SourceMode;
        };
        if (draft.sourceText) setSourceText(draft.sourceText);
        if (!initialPreset && draft.questionsText) setQuestionsText(draft.questionsText);
        if (draft.prefillTemplateUrl) setPrefillTemplateUrl(draft.prefillTemplateUrl);
        if (draft.sourceMode === 'text' && draft.sourceText) setSourceMode('text');
      }
    } catch {
      // ignore corrupted draft
    } finally {
      setDraftLoaded(true);
    }
  }, [initialPreset]);

  // Autosave draft locally so accidental refreshes never lose work
  useEffect(() => {
    if (!draftLoaded) return;
    const timer = window.setTimeout(() => {
      try {
        window.localStorage.setItem(
          DRAFT_STORAGE_KEY,
          JSON.stringify({ sourceText, questionsText, prefillTemplateUrl, sourceMode }),
        );
      } catch {
        // ignore quota errors
      }
    }, 400);
    return () => window.clearTimeout(timer);
  }, [draftLoaded, sourceText, questionsText, prefillTemplateUrl, sourceMode]);

  function clearSavedDraft() {
    setSourceText('');
    setPrefillTemplateUrl('');
    setQuestionsText(PRESETS[0].questions.join('\n'));
    setSuggestions([]);
    setProviderNote(null);
    setError(null);
    try {
      window.localStorage.removeItem(DRAFT_STORAGE_KEY);
    } catch {
      // ignore storage errors
    }
  }

  function loadSampleResume(runNow = false) {
    setSourceMode('text');
    setSourceText(SAMPLE_RESUME);
    setInputMode('questions');
    const qList = PRESETS[0].questions;
    setQuestionsText(qList.join('\n'));
    setError(null);
    if (runNow) {
      const inputs: FormQuestionInput[] = qList.map((label, idx) => ({
        id: `q-${idx + 1}`,
        label,
        entryKey: null,
        isCheckbox: false,
        datePart: null,
      }));
      const localMatches = matchQuestionsInBrowser(SAMPLE_RESUME, inputs);
      setSuggestions(localMatches);
      setProviderNote('Processed privately inside your browser — nothing uploaded.');
      setTimeSavedMin(Math.max(2, Math.round(localMatches.filter((m) => m.value).length * 0.6)));
      setRatingSent(null);
      setViewMode('ready');
      setFilter('ALL');
    }
  }

  useEffect(() => {
    if (autoDemo) {
      loadSampleResume(true);
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [autoDemo]);

  useEffect(() => {
    if (!initialFormUrl) return;
    setInputMode('url');
    setPrefillTemplateUrl(initialFormUrl);
    setPublicFormError(null);
    setError(null);
    onInitialUrlConsumed?.();
  }, [initialFormUrl, onInitialUrlConsumed]);

  useEffect(() => {
    void listFiles()
      .then((loaded) => {
        const eligible = loaded.filter((f) =>
          SUPPORTED_SOURCE_EXTS.has(f.fileExtension.toLowerCase()),
        );
        setFiles(eligible);
        if (eligible.length > 0) {
          setSelectedIds([eligible[0].id]);
        }
      })
      .catch(() => {});
  }, []);

  const parsedUrl = useMemo(
    () => (inputMode === 'url' ? parseGoogleFormPrefillUrl(prefillTemplateUrl) : null),
    [inputMode, prefillTemplateUrl],
  );

  const looksLikeRegularViewForm = useMemo(() => {
    const trimmed = prefillTemplateUrl.trim();
    return /^https:\/\/docs\.google\.com\/forms\/d\/(?:e\/)?[A-Za-z0-9_-]{10,}\/viewform/i.test(trimmed)
      && !trimmed.includes('entry.');
  }, [prefillTemplateUrl]);

  const activeQuestions = useMemo<FormQuestionInput[]>(() => {
    if (inputMode === 'url') {
      if (parsedUrl?.valid) {
        return parsedUrl.entries.map((entry) => ({
          id: entry.id,
          label: entry.label,
          entryKey: entry.entryKey,
          isCheckbox: entry.isCheckbox,
          datePart: entry.datePart,
        }));
      }
      if (publicFormFields.length > 0) {
        return publicFormFields.map((f) => ({
          id: f.id,
          label: f.label,
          entryKey: f.entryKey,
          isCheckbox: f.isCheckbox,
          datePart: null,
        }));
      }
      return [];
    }
    return questionsText
      .split(/\r?\n/)
      .map((line) => line.trim())
      .filter(Boolean)
      .map((label, idx) => ({
        id: `q-${idx + 1}`,
        label,
        entryKey: null,
        isCheckbox: false,
        datePart: null,
      }));
  }, [inputMode, parsedUrl, questionsText]);

  const counts = useMemo(() => {
    let exact = 0;
    let suggested = 0;
    let missing = 0;
    for (const s of suggestions) {
      if (s.confidence === 'EXACT') exact += 1;
      else if (s.confidence === 'SUGGESTED') suggested += 1;
      else missing += 1;
    }
    return { exact, suggested, missing };
  }, [suggestions]);

  const visibleSuggestions = useMemo(() => {
    if (filter === 'MISSING') return suggestions.filter((s) => !s.value.trim() || s.confidence === 'MISSING');
    if (filter === 'LOW') return suggestions.filter((s) => s.confidence !== 'EXACT');
    return suggestions;
  }, [suggestions, filter]);

  const prefilledResult = useMemo(() => {
    if (inputMode !== 'url' || !parsedUrl?.valid || suggestions.length === 0) return null;
    const withEntryKeys = suggestions
      .filter((s) => s.entryKey)
      .map((s) => ({
        entryKey: s.entryKey as string,
        value: s.value,
        isCheckbox: s.isCheckbox,
      }));
    return buildPrefilledGoogleFormUrl(prefillTemplateUrl, withEntryKeys);
  }, [inputMode, parsedUrl, prefillTemplateUrl, suggestions]);

  async function handleUpload(selected: File[]) {
    setUploading(true);
    setFileError(null);
    try {
      const uploaded = await uploadFiles(selected);
      const eligible = uploaded.filter((f) =>
        SUPPORTED_SOURCE_EXTS.has(f.fileExtension.toLowerCase()),
      );
      if (eligible.length === 0) {
        setFileError('Upload PDF, DOCX, TXT, MD, CSV, or JSON files for form extraction.');
      } else {
        setFiles((prev) => [...eligible, ...prev]);
        setSelectedIds((prev) => [...new Set([...eligible.map((f) => f.id), ...prev])]);
      }
    } catch (err) {
      setFileError(err instanceof Error ? err.message : 'Upload failed.');
    } finally {
      setUploading(false);
    }
  }

  async function handleRemove(id: number) {
    try {
      await deleteFile(id);
      setFiles((prev) => prev.filter((f) => f.id !== id));
      setSelectedIds((prev) => prev.filter((fid) => fid !== id));
    } catch (err) {
      setFileError(err instanceof Error ? err.message : 'Could not remove file.');
    }
  }

  function handleToggleSelect(id: number) {
    setSelectedIds((prev) =>
      prev.includes(id) ? prev.filter((fid) => fid !== id) : [...prev, id],
    );
  }

  async function handleParsePublicForm() {
    setPublicFormError(null);
    setError(null);
    setLoadingPublicForm(true);
    try {
      const result = await parsePublicGoogleForm(prefillTemplateUrl.trim());
      setPublicFormTitle(result.title || 'Google Form');
      setPublicFormFields(result.fields);
    } catch (err) {
      setPublicFormFields([]);
      setPublicFormTitle('');
      setPublicFormError(
        err instanceof Error
          ? err.message
          : 'This form could not be read automatically. Use Paste Questions instead.',
      );
    } finally {
      setLoadingPublicForm(false);
    }
  }

  function handleSaveProfileLocally() {
    try {
      window.localStorage.setItem(PROFILE_STORAGE_KEY, JSON.stringify(profile));
      setProfileNotice('Saved locally in this browser.');
      window.setTimeout(() => setProfileNotice(null), 2000);
    } catch {
      setProfileNotice('Could not save in browser storage.');
    }
  }

  function handleUseProfile() {
    const text = profileToSourceText(profile);
    if (!text) {
      setProfileNotice('Fill at least one field first.');
      return;
    }
    setSourceMode('text');
    setSourceText(text);
    setProfileNotice('Loaded into source text.');
    window.setTimeout(() => setProfileNotice(null), 2000);
  }

  function handleClearProfile() {
    setProfile(EMPTY_PROFILE);
    try {
      window.localStorage.removeItem(PROFILE_STORAGE_KEY);
    } catch {
      // ignore
    }
    setProfileNotice('Saved details cleared.');
    window.setTimeout(() => setProfileNotice(null), 2000);
  }

  async function handleExtractAndMatch() {
    setError(null);
    setPublicFormError(null);
    setDropResult(null);
    setDropError(null);
    const trimmedSourceText = sourceText.trim();
    const effectiveFileIds = sourceMode === 'upload' ? selectedIds : [];
    const effectiveText = sourceMode === 'text' ? trimmedSourceText : '';

    if (effectiveFileIds.length === 0 && !effectiveText) {
      setError(
        sourceMode === 'text'
          ? 'Paste your resume, profile, or notes first.'
          : 'Upload and select at least one source document (or switch to Paste Text).',
      );
      return;
    }

    let resolvedQuestions = activeQuestions;

    // Auto-fetch public /viewform questions seamlessly when user clicks Extract & Match directly.
    if (inputMode === 'url' && looksLikeRegularViewForm && resolvedQuestions.length === 0) {
      setLoadingPublicForm(true);
      setMatching(true);
      setMatchStage('Reading form link…');
      try {
        const result = await parsePublicGoogleForm(prefillTemplateUrl.trim());
        setPublicFormTitle(result.title || 'Google Form');
        setPublicFormFields(result.fields);
        resolvedQuestions = result.fields.map((f) => ({
          id: f.id,
          label: f.label,
          entryKey: f.entryKey,
          isCheckbox: f.isCheckbox,
          datePart: null,
        }));
      } catch (err) {
        setPublicFormFields([]);
        setPublicFormTitle('');
        setPublicFormError(
          err instanceof Error
            ? err.message
            : 'This form could not be read automatically. Use Paste Questions instead.',
        );
        setLoadingPublicForm(false);
        setMatching(false);
        setMatchStage(null);
        return;
      } finally {
        setLoadingPublicForm(false);
      }
    }

    if (resolvedQuestions.length === 0) {
      setError(
        inputMode === 'url'
          ? looksLikeRegularViewForm
            ? 'Could not find readable questions in that form link. Use Paste Questions instead.'
            : 'Paste a public Google Form link ending in /viewform, or switch to Paste Questions.'
          : 'Add at least one question (one per line).',
      );
      setMatching(false);
      setMatchStage(null);
      return;
    }

    // Privacy-first fast path: pasted resume text is processed 100% inside the browser (0 bytes sent to server).
    if (effectiveFileIds.length === 0 && effectiveText && !useAiHook) {
      trackEvent('workpilot_flow_started', { flow: 'form_agent_browser' });
      const localMatches = matchQuestionsInBrowser(effectiveText, resolvedQuestions);
      const filled = localMatches.filter((m) => m.value).length;
      const savedMin = Math.max(1, Math.round(filled * 0.6));
      setSuggestions(localMatches);
      setProviderNote('Processed privately inside your browser — nothing uploaded.');
      setTimeSavedMin(savedMin);
      setRatingSent(null);
      setViewMode('ready');
      setFilter('ALL');
      setMatching(false);
      setMatchStage(null);
      trackEvent('workpilot_flow_succeeded', { flow: 'form_agent_browser', itemCount: filled });
      const answerPack = localMatches
        .map((s) => `${s.label}${s.entryKey ? ` (${s.entryKey})` : ''}: ${s.value || '—'}`)
        .join('\n');
      void saveLocalHistoryEntry({
        title: 'Form Answer Pack',
        toolLabel: 'Form Agent',
        timeSavedMin: savedMin,
        summary: `${filled} of ${localMatches.length} fields matched`,
        beforeFile: {
          name: 'source-text.txt',
          mimeType: 'text/plain',
          blob: new Blob([effectiveText], { type: 'text/plain;charset=utf-8' }),
        },
        afterFile: {
          name: 'form-answers.txt',
          mimeType: 'text/plain',
          blob: new Blob([answerPack], { type: 'text/plain;charset=utf-8' }),
        },
      });
      return;
    }

    setMatching(true);
    setMatchStage('Reading source…');
    trackEvent('workpilot_flow_started', { flow: 'form_agent_server' });
    const stageTimer = window.setTimeout(() => setMatchStage('Matching fields…'), 600);
    try {
      const response = await matchFormQuestions(
        effectiveFileIds,
        resolvedQuestions,
        useAiHook,
        effectiveText || undefined,
      );
      const filled = response.suggestions.filter((m) => m.value).length;
      const savedMin = Math.max(1, Math.round(filled * 0.6));
      setSuggestions(response.suggestions);
      setProviderNote(response.providerNote);
      setTimeSavedMin(savedMin);
      setRatingSent(null);
      setViewMode('ready');
      setFilter('ALL');
      trackEvent('workpilot_flow_succeeded', { flow: 'form_agent_server', itemCount: filled });
      const answerPack = response.suggestions
        .map((s) => `${s.label}${s.entryKey ? ` (${s.entryKey})` : ''}: ${s.value || '—'}`)
        .join('\n');
      void saveLocalHistoryEntry({
        title: 'Form Answer Pack',
        toolLabel: 'Form Agent',
        timeSavedMin: savedMin,
        summary: `${filled} of ${response.suggestions.length} fields matched`,
        beforeFile: effectiveText
          ? {
              name: 'source-text.txt',
              mimeType: 'text/plain',
              blob: new Blob([effectiveText], { type: 'text/plain;charset=utf-8' }),
            }
          : undefined,
        afterFile: {
          name: 'form-answers.txt',
          mimeType: 'text/plain',
          blob: new Blob([answerPack], { type: 'text/plain;charset=utf-8' }),
        },
      });
    } catch (err) {
      trackEvent('workpilot_flow_failed', { flow: 'form_agent_server' });
      setError(err instanceof Error ? err.message : 'Could not extract answers from the document.');
    } finally {
      window.clearTimeout(stageTimer);
      setMatchStage(null);
      setMatching(false);
    }
  }

  function updateSuggestionValue(id: string, value: string) {
    setSuggestions((prev) =>
      prev.map((item) => (item.id === id ? { ...item, value } : item)),
    );
  }

  function updateSuggestionLabel(id: string, label: string) {
    setSuggestions((prev) =>
      prev.map((item) => (item.id === id ? { ...item, label } : item)),
    );
  }

  async function copyText(text: string, key: string) {
    try {
      await navigator.clipboard.writeText(text);
      setCopiedKey(key);
      window.setTimeout(() => setCopiedKey((prev) => (prev === key ? null : prev)), 1600);
    } catch {
      setError('Clipboard copy was blocked by your browser.');
    }
  }

  function formatAsTextPack(): string {
    return suggestions
      .map((s) => `${s.label}${s.entryKey ? ` (${s.entryKey})` : ''}: ${s.value || '—'}`)
      .join('\n');
  }

  function formatAsTsv(): string {
    return suggestions
      .map((s) => `${s.label.replace(/\t|\n/g, ' ')}\t${s.value.replace(/\t|\n/g, ' ')}`)
      .join('\n');
  }

  function formatAsCsv(): string {
    const header = ['Question', 'Entry Key', 'Answer', 'Confidence', 'Source'].join(',');
    const rows = suggestions.map((s) =>
      [s.label, s.entryKey ?? '', s.value, s.confidence, s.sourceSnippet]
        .map(escapeCsvCell)
        .join(','),
    );
    return [header, ...rows].join('\n');
  }

  async function handleSendToQuickDrop() {
    if (suggestions.length === 0) return;
    setSendingDrop(true);
    setDropError(null);
    try {
      const created = await createDrop({
        title: 'Form Answer Pack',
        content: formatAsTextPack(),
        format: 'txt',
        ttl: '24h',
      });
      setDropResult(created);
    } catch (err) {
      setDropError(err instanceof Error ? err.message : 'Could not create Quick Drop.');
    } finally {
      setSendingDrop(false);
    }
  }

  const shareUrl = dropResult
    ? `${window.location.origin}/?tab=drop&code=${encodeURIComponent(dropResult.code)}`
    : '';

  function extractGoogleFormId(rawUrl: string): string | null {
    const trimmed = rawUrl.trim();
    const m = trimmed.match(/\/forms\/d\/(?:e\/)?([A-Za-z0-9_-]{3,120})/);
    return m ? m[1] : null;
  }

  function isValidGoogleFormUrl(rawUrl: string): boolean {
    try {
      const parsed = new URL(rawUrl.trim());
      return parsed.protocol === 'https:' && parsed.hostname === 'docs.google.com' && parsed.pathname.startsWith('/forms/');
    } catch {
      return false;
    }
  }

  function handleSendToExtension(openAfter = false) {
    const answers = suggestions
      .filter((s) => s.value && s.value.trim())
      .map((s) => ({
        label: s.label,
        value: s.value.trim(),
        entryKey: s.entryKey ?? null,
      }));
    if (answers.length === 0) {
      setExtStatus({ kind: 'err', text: 'Fill or match at least one answer before sending to the extension.' });
      return;
    }

    const cleanUrl = prefillTemplateUrl.trim();
    const formId = extractGoogleFormId(cleanUrl);
    const canOpenUrl = openAfter && isValidGoogleFormUrl(cleanUrl);
    const bridgePresent = document.documentElement.getAttribute('data-wp-assist-bridge') === '1';
    setExtInstalled(bridgePresent);

    if (!bridgePresent) {
      setShowExtInstall(true);
      setExtStatus(
        canOpenUrl
          ? {
              kind: 'info',
              text: 'Install the extension to auto-show Accept/Reject chips, or open the form directly:',
              openUrl: cleanUrl,
            }
          : null,
      );
      return;
    }

    if (!formId) {
      setSendingExt(true);
      setExtStatus(null);
      const profilePayload: Record<string, string> = {};
      for (const a of answers) {
        const l = a.label.toLowerCase();
        if (l.includes('email') || l.includes('mail id')) profilePayload.email = a.value;
        else if (l.includes('phone') || l.includes('mobile')) profilePayload.phone = a.value;
        else if (l.includes('roll') || l.includes('reg')) profilePayload.rollNo = a.value;
        else if (l.includes('college') || l.includes('university')) profilePayload.college = a.value;
        else if (l.includes('degree') || l.includes('branch')) profilePayload.degree = a.value;
        else if (l.includes('graduation') || l.includes('batch')) profilePayload.gradYear = a.value;
        else if (l.includes('cgpa') || l.includes('gpa')) profilePayload.cgpa = a.value;
        else if (l.includes('github')) profilePayload.github = a.value;
        else if (l.includes('linkedin')) profilePayload.linkedin = a.value;
        else if (l.includes('skill')) profilePayload.skills = a.value;
        else if (l.includes('address')) profilePayload.address = a.value;
        else if (l.includes('name') && !l.includes('college') && !l.includes('referral')) profilePayload.fullName = a.value;
      }

      let settled = false;
      const onAck = (event: MessageEvent) => {
        if (event.source !== window || event.data?.type !== 'WORKPILOT_PROFILE_HANDOFF_ACK') return;
        settled = true;
        window.removeEventListener('message', onAck);
        setSendingExt(false);
        if (event.data.ok) {
          setShowExtInstall(false);
          setExtStatus({
            kind: 'ok',
            text: `Synced ${event.data.fieldCount} profile field(s) to WorkPilot Form Assist!`,
          });
        } else {
          setExtStatus({ kind: 'err', text: event.data.error || 'Extension rejected handoff.' });
        }
      };
      window.addEventListener('message', onAck);
      window.postMessage(
        { type: 'WORKPILOT_PROFILE_HANDOFF', userGesture: true, payload: profilePayload },
        window.location.origin,
      );
      window.setTimeout(() => {
        if (settled) return;
        window.removeEventListener('message', onAck);
        setSendingExt(false);
        setShowExtInstall(true);
        setExtStatus({ kind: 'info', text: 'Extension did not reply. Click Refresh Status after reloading the extension.' });
      }, 2500);
      return;
    }

    // Reserve the new tab SYNCHRONOUSLY inside the click handler so Chrome/Edge popup blockers never kill the redirect!
    const reservedTab = canOpenUrl ? window.open('about:blank', '_blank') : null;
    if (reservedTab) {
      try {
        reservedTab.document.title = 'Opening Google Form…';
        reservedTab.document.body.textContent = 'Syncing answers with WorkPilot Form Assist…';
      } catch {
        // ignore cross-origin restrictions
      }
    }

    setSendingExt(true);
    setExtStatus(null);
    let settled = false;
    const onAck = (event: MessageEvent) => {
      if (event.source !== window || event.data?.type !== 'WORKPILOT_FORM_PLAN_ACK') return;
      settled = true;
      window.removeEventListener('message', onAck);
      setSendingExt(false);
      if (event.data.ok) {
        setShowExtInstall(false);
        if (canOpenUrl) {
          if (reservedTab && !reservedTab.closed) {
            try {
              reservedTab.opener = null;
              reservedTab.location.replace(cleanUrl);
            } catch {
              reservedTab.close();
              window.open(cleanUrl, '_blank', 'noopener,noreferrer');
            }
          } else {
            window.open(cleanUrl, '_blank', 'noopener,noreferrer');
          }
        }
        setExtStatus({
          kind: 'ok',
          text: `Sent ${event.data.answerCount} reviewed answer(s) to Form Assist!`,
          openUrl: canOpenUrl ? cleanUrl : undefined,
        });
      } else {
        if (reservedTab && !reservedTab.closed) reservedTab.close();
        setExtStatus({ kind: 'err', text: event.data.error || 'Extension rejected form plan.' });
      }
    };
    window.addEventListener('message', onAck);
    window.postMessage(
      {
        type: 'WORKPILOT_FORM_PLAN_HANDOFF',
        userGesture: true,
        payload: {
          formId,
          formUrl: isValidGoogleFormUrl(cleanUrl) ? cleanUrl : '',
          title: publicFormTitle || 'Google Form',
          answers,
        },
      },
      window.location.origin,
    );
    window.setTimeout(() => {
      if (settled) return;
      window.removeEventListener('message', onAck);
      setSendingExt(false);
      if (reservedTab && !reservedTab.closed) {
        try {
          reservedTab.opener = null;
          reservedTab.location.replace(cleanUrl);
        } catch {
          reservedTab.close();
        }
      }
      setShowExtInstall(true);
      setExtStatus({
        kind: 'info',
        text: 'Extension did not reply in time. Make sure it is enabled, then refresh this tab.',
        openUrl: canOpenUrl ? cleanUrl : undefined,
      });
    }, 2500);
  }

  return (
    <div className="mx-auto max-w-5xl space-y-6 px-4 py-6 sm:px-6 sm:py-8">
      {/* Header */}
      <div className="flex flex-wrap items-end justify-between gap-4 border-b-2 border-[#171717] pb-4">
        <div>
          <div className="flex items-center gap-2.5">
            <h1 className="text-3xl font-bold tracking-tight">Form Agent</h1>
            <span className="font-mono-wp border-2 border-[#171717] bg-[#ffdf38] px-2 py-0.5 text-[10px] font-bold uppercase tracking-wider">
              Beta
            </span>
          </div>
          <p className="mt-1 text-sm text-neutral-600">
            Match your resume to any Google Form, review answers, and autofill in one click.
          </p>
        </div>

        <div className="flex items-center gap-2">
          <button
            type="button"
            onClick={() => setProfileOpen((p) => !p)}
            className="font-mono-wp border-2 border-[#171717] bg-white px-3 py-1.5 text-[11px] font-bold hover:bg-neutral-100"
          >
            {profileOpen ? 'Hide Saved' : 'Saved Details'}
          </button>
          <button
            type="button"
            onClick={() => loadSampleResume(true)}
            className="font-mono-wp border-2 border-[#171717] bg-white px-3 py-1.5 text-[11px] font-bold hover:bg-[#ceff75]"
          >
            Try Sample
          </button>
          {(sourceText || suggestions.length > 0) && (
            <button
              type="button"
              onClick={clearSavedDraft}
              className="font-mono-wp px-2 py-1.5 text-[11px] font-bold text-neutral-600 underline hover:text-[#171717]"
            >
              Clear
            </button>
          )}
        </div>
      </div>

      {/* Collapsible Saved Details (stored locally in browser only) */}
      {profileOpen && (
        <section className="space-y-3 border-2 border-[#171717] bg-white p-4">
          <div className="flex flex-wrap items-center justify-between gap-2">
            <h2 className="text-sm font-bold">Saved Details</h2>
            <span className="font-mono-wp text-[10px] text-neutral-500">
              Browser local storage only · never uploaded
            </span>
          </div>
          <div className="grid gap-2 sm:grid-cols-2 lg:grid-cols-5">
            {(
              [
                ['fullName', 'Full Name'],
                ['rollNo', 'Reg / Roll No'],
                ['phone', 'Mobile'],
                ['email', 'Email'],
                ['college', 'College'],
                ['degree', 'Degree / Branch'],
                ['gradYear', 'Grad Year'],
                ['cgpa', 'CGPA'],
                ['github', 'GitHub URL'],
                ['linkedin', 'LinkedIn URL'],
              ] as [keyof SavedProfile, string][]
            ).map(([key, label]) => (
              <input
                key={key}
                type="text"
                value={profile[key]}
                onChange={(e) => setProfile((prev) => ({ ...prev, [key]: e.target.value }))}
                placeholder={label}
                aria-label={label}
                className="border border-neutral-400 bg-[#fffdf5] px-2.5 py-1.5 text-xs focus:border-[#171717] focus:outline-none"
              />
            ))}
          </div>
          <div className="flex flex-wrap items-center gap-2 pt-1">
            <button
              type="button"
              onClick={handleSaveProfileLocally}
              className="font-mono-wp border-2 border-[#171717] bg-[#ceff75] px-3 py-1 text-[11px] font-bold"
            >
              Save Locally
            </button>
            {Object.values(profile).some((v) => v.trim()) && (
              <button
                type="button"
                onClick={handleUseProfile}
                className="font-mono-wp border-2 border-[#171717] bg-[#ffdf38] px-3 py-1 text-[11px] font-bold"
              >
                Use Saved Details
              </button>
            )}
            <button
              type="button"
              onClick={handleClearProfile}
              className="font-mono-wp ml-auto text-[11px] font-bold text-neutral-600 underline hover:text-[#171717]"
            >
              Clear Saved
            </button>
            {profileNotice && (
              <span className="font-mono-wp text-[11px] text-neutral-600">{profileNotice}</span>
            )}
          </div>
        </section>
      )}

      {/* Main 2-column Input Area */}
      <div className="grid gap-5 lg:grid-cols-2">
        {/* Step 1: Your Info */}
        <section className="flex flex-col space-y-3 border-2 border-[#171717] bg-white p-5">
          <div className="flex items-center justify-between gap-2">
            <h2 className="text-base font-bold">1. Your Info</h2>
            <div className="inline-flex border-2 border-[#171717] bg-[#fffdf5]">
              <button
                type="button"
                onClick={() => setSourceMode('upload')}
                className={`px-3 py-1 text-xs font-bold ${
                  sourceMode === 'upload' ? 'bg-[#ffdf38]' : 'hover:bg-neutral-100'
                }`}
              >
                Upload File
              </button>
              <button
                type="button"
                onClick={() => setSourceMode('text')}
                className={`border-l-2 border-[#171717] px-3 py-1 text-xs font-bold ${
                  sourceMode === 'text' ? 'bg-[#ffdf38]' : 'hover:bg-neutral-100'
                }`}
              >
                Paste Text
              </button>
            </div>
          </div>

          {sourceMode === 'upload' ? (
            <div className="flex-1 space-y-2">
              <DropZone
                files={files}
                uploading={uploading}
                onUpload={handleUpload}
                onRemove={handleRemove}
                selectedIds={selectedIds}
                onToggleSelect={handleToggleSelect}
                error={fileError}
              />
              <p className="font-mono-wp text-[10px] text-neutral-500">
                PDF · Word · TXT · MD · CSV · JSON
              </p>
            </div>
          ) : (
            <div className="flex flex-1 flex-col space-y-1.5">
              <textarea
                rows={9}
                maxLength={120_000}
                value={sourceText}
                onChange={(e) => setSourceText(e.target.value)}
                placeholder={'Paste your resume or details here…\n\nName: Harish Kumar\nEmail: harish@college.edu\nPhone: +91 98765 43210\nCGPA: 8.9'}
                aria-label="Paste source text document"
                className="font-mono-wp w-full flex-1 border-2 border-neutral-300 bg-[#fffdf5] p-3 text-xs leading-relaxed focus:border-[#171717] focus:outline-none"
              />
              <div className="font-mono-wp flex items-center justify-between text-[10px] text-neutral-500">
                <span>Processed in your browser</span>
                <span>{sourceText.length.toLocaleString()} chars</span>
              </div>
            </div>
          )}
        </section>

        {/* Step 2: Form */}
        <section className="flex flex-col space-y-3 border-2 border-[#171717] bg-white p-5">
          <div className="flex items-center justify-between gap-2">
            <h2 className="text-base font-bold">2. Form</h2>
            <div className="inline-flex border-2 border-[#171717] bg-[#fffdf5]">
              <button
                type="button"
                onClick={() => setInputMode('url')}
                className={`px-3 py-1 text-xs font-bold ${
                  inputMode === 'url' ? 'bg-[#ffdf38]' : 'hover:bg-neutral-100'
                }`}
              >
                Google Form Link
              </button>
              <button
                type="button"
                onClick={() => setInputMode('questions')}
                className={`border-l-2 border-[#171717] px-3 py-1 text-xs font-bold ${
                  inputMode === 'questions' ? 'bg-[#ffdf38]' : 'hover:bg-neutral-100'
                }`}
              >
                Questions List
              </button>
            </div>
          </div>

          {inputMode === 'questions' ? (
            <div className="flex flex-1 flex-col space-y-2.5">
              <div className="flex flex-wrap gap-1.5">
                {PRESETS.map((preset) => (
                  <button
                    key={preset.id}
                    type="button"
                    onClick={() => setQuestionsText(preset.questions.join('\n'))}
                    className="font-mono-wp border border-neutral-400 bg-[#fffdf5] px-2.5 py-1 text-[11px] font-medium hover:border-[#171717] hover:bg-[#ffdf38]"
                  >
                    {preset.label}
                  </button>
                ))}
              </div>
              <textarea
                rows={7}
                value={questionsText}
                onChange={(e) => setQuestionsText(e.target.value)}
                placeholder={'Full Name\nEmail Address\nPhone Number\nCGPA'}
                aria-label="Form questions, one per line"
                className="font-mono-wp w-full flex-1 border-2 border-neutral-300 bg-[#fffdf5] p-3 text-xs leading-relaxed focus:border-[#171717] focus:outline-none"
              />
            </div>
          ) : (
            <div className="flex flex-1 flex-col space-y-2.5">
              <input
                type="url"
                value={prefillTemplateUrl}
                onChange={(e) => {
                  setPrefillTemplateUrl(e.target.value);
                  setPublicFormError(null);
                  setPublicFormFields([]);
                  setPublicFormTitle('');
                }}
                placeholder="https://docs.google.com/forms/d/e/.../viewform"
                aria-label="Google Forms URL"
                className="font-mono-wp w-full border-2 border-neutral-300 bg-[#fffdf5] px-3 py-2.5 text-xs focus:border-[#171717] focus:outline-none"
              />
              <p className="text-xs text-neutral-500">
                Works with regular public <code>/viewform</code> links and pre-filled <code>entry.&lt;id&gt;</code> links.
              </p>

              {looksLikeRegularViewForm && publicFormFields.length === 0 && (
                <button
                  type="button"
                  disabled={loadingPublicForm}
                  onClick={() => void handleParsePublicForm()}
                  className="font-mono-wp self-start border-2 border-[#171717] bg-white px-3 py-1 text-[11px] font-bold hover:bg-[#ffdf38] disabled:opacity-60"
                >
                  {loadingPublicForm ? 'Loading questions…' : 'Preview Questions'}
                </button>
              )}

              {publicFormError && (
                <div className="flex flex-wrap items-center justify-between gap-2 border-2 border-[#171717] bg-[#ff8d63] p-2.5 text-xs font-bold">
                  <span>{publicFormError}</span>
                  <button
                    type="button"
                    onClick={() => {
                      setInputMode('questions');
                      setPublicFormError(null);
                    }}
                    className="font-mono-wp border border-[#171717] bg-white px-2 py-0.5 text-[10px] font-bold"
                  >
                    Use Questions List
                  </button>
                </div>
              )}

              {publicFormFields.length > 0 && (
                <div className="border border-neutral-300 bg-[#fffdf5] p-3 text-xs">
                  <p className="font-bold">
                    {publicFormFields.length} question{publicFormFields.length === 1 ? '' : 's'} loaded
                    {publicFormTitle ? ` · ${publicFormTitle}` : ''}
                  </p>
                  <p className="font-mono-wp mt-1 line-clamp-2 text-[11px] text-neutral-600">
                    {publicFormFields.map((f) => f.label).join(' · ')}
                  </p>
                </div>
              )}

              {!looksLikeRegularViewForm && prefillTemplateUrl.trim() && parsedUrl && (
                parsedUrl.valid ? (
                  <p className="font-mono-wp border border-neutral-300 bg-[#ceff75]/45 px-3 py-2 text-[11px] font-bold">
                    Parsed {parsedUrl.entries.length} pre-fill field{parsedUrl.entries.length === 1 ? '' : 's'}
                  </p>
                ) : (
                  <p className="border-2 border-[#171717] bg-[#ff8d63] px-3 py-2 text-xs font-bold">
                    {parsedUrl.error}
                  </p>
                )
              )}
            </div>
          )}

          <div className="flex items-center justify-end gap-3 pt-2">
            <button
              type="button"
              disabled={matching}
              onClick={() => void handleExtractAndMatch()}
              className="wp-btn wp-btn-primary w-full sm:w-auto disabled:opacity-60"
            >
              {matching ? (matchStage ?? 'Matching…') : 'Extract & Match'}
            </button>
          </div>

          {error && (
            <div
              role="alert"
              className="flex flex-wrap items-center justify-between gap-2 border-2 border-[#171717] bg-[#ff8d63] px-3 py-2 text-xs font-bold"
            >
              <span>{error}</span>
              <button
                type="button"
                onClick={() => void handleExtractAndMatch()}
                className="font-mono-wp border border-[#171717] bg-white px-2 py-0.5 text-[10px] font-bold"
              >
                Retry
              </button>
            </div>
          )}
        </section>
      </div>

      {/* Step 3: Clean Review Table */}
      {suggestions.length > 0 && (
        <section className="space-y-4 border-2 border-[#171717] bg-white p-5">
          <div className="flex flex-wrap items-center justify-between gap-3 border-b border-neutral-300 pb-3">
            <div className="flex flex-wrap items-baseline gap-3">
              <h2 className="text-lg font-bold">3. Review Answers</h2>
              <span className="font-mono-wp text-xs text-neutral-600">
                {counts.exact + counts.suggested} matched · {counts.missing} empty
                {timeSavedMin > 0 ? ` · ~${timeSavedMin} min saved` : ''}
              </span>
            </div>

            <div className="inline-flex border border-neutral-400 bg-[#fffdf5]">
              {(['ALL', 'MISSING', 'LOW'] as ReviewFilter[]).map((key, idx) => (
                <button
                  key={key}
                  type="button"
                  onClick={() => setFilter(key)}
                  className={`px-2.5 py-1 text-[11px] font-bold ${
                    idx > 0 ? 'border-l border-neutral-400' : ''
                  } ${filter === key ? 'bg-[#171717] text-[#ffdf38]' : 'hover:bg-neutral-100'}`}
                >
                  {key === 'ALL' ? 'All' : key === 'MISSING' ? 'Empty' : 'Review'}
                </button>
              ))}
            </div>
          </div>

          {viewMode === 'raw' && sourceText.trim() ? (
            <div className="space-y-2">
              <div className="flex items-center justify-between">
                <span className="font-mono-wp text-xs font-bold uppercase text-neutral-600">Raw Source Text</span>
                <button
                  type="button"
                  onClick={() => setViewMode('ready')}
                  className="font-mono-wp text-xs font-bold underline"
                >
                  Back to Answers
                </button>
              </div>
              <pre className="font-mono-wp max-h-72 overflow-auto whitespace-pre-wrap border border-neutral-300 bg-[#fffdf5] p-3 text-xs leading-relaxed">
                {sourceText}
              </pre>
            </div>
          ) : (
            <div className="divide-y divide-[var(--wp-border)] overflow-hidden rounded-xl border border-[var(--wp-border)] bg-[var(--wp-surface)]">
              {visibleSuggestions.length === 0 ? (
                <p className="py-6 text-center text-sm text-[var(--wp-text-muted)]">
                  No fields match this filter.
                </p>
              ) : (
                visibleSuggestions.map((item) => {
                  const badge = confidenceBadge(item.confidence);
                  const isAutoMatched =
                    Boolean(item.value.trim()) &&
                    (item.confidence === 'EXACT' || item.confidence === 'SUGGESTED');
                  return (
                    <div
                      key={item.id}
                      className={`grid gap-2.5 p-3.5 transition md:grid-cols-[210px_1fr_auto] md:items-center ${
                        isAutoMatched ? 'bg-[var(--wp-accent-soft)]/50' : 'hover:bg-[var(--wp-surface-hover)]'
                      }`}
                    >
                      <div className="min-w-0">
                        <input
                          type="text"
                          value={item.label}
                          onChange={(e) => updateSuggestionLabel(item.id, e.target.value)}
                          aria-label={`Field label for ${item.id}`}
                          className="w-full border-none bg-transparent text-xs font-medium text-[var(--wp-text)] focus:bg-[var(--wp-surface)] focus:shadow-none focus:outline-none focus:ring-1 focus:ring-[var(--wp-accent)]"
                        />
                        <span
                          className={`font-mono-wp mt-1 inline-block rounded-full border px-2 py-0.5 text-[9px] font-medium uppercase ${badge.bg}`}
                        >
                          {badge.label}
                        </span>
                      </div>

                      <input
                        type="text"
                        value={item.value}
                        onChange={(e) => updateSuggestionValue(item.id, e.target.value)}
                        placeholder={item.isCheckbox ? 'Option 1, Option 2' : 'Type answer…'}
                        aria-label={`Answer for ${item.label}`}
                        className={`w-full rounded-lg border px-3 py-2 text-sm text-[var(--wp-text)] transition focus:border-[var(--wp-accent)] focus:outline-none ${
                          isAutoMatched
                            ? 'border-[var(--wp-accent-border)] bg-[var(--wp-accent-soft)]'
                            : 'border-[var(--wp-border)] bg-[var(--wp-surface)]'
                        }`}
                      />

                      <button
                        type="button"
                        disabled={!item.value.trim()}
                        onClick={() => void copyText(item.value, item.id)}
                        className="font-mono-wp min-h-[40px] rounded-lg border border-[var(--wp-border)] bg-[var(--wp-surface)] px-3 py-1.5 text-[11px] font-medium text-[var(--wp-text)] transition active:scale-[0.98] hover:bg-[var(--wp-surface-hover)] disabled:opacity-40"
                      >
                        {copiedKey === item.id ? 'Copied' : 'Copy'}
                      </button>
                    </div>
                  );
                })
              )}
            </div>
          )}

          {/* Clean Primary Action Toolbar */}
          <div className="flex flex-wrap items-center gap-2.5 pt-2">
            <button
              type="button"
              disabled={sendingExt}
              onClick={() => handleSendToExtension(Boolean(extractGoogleFormId(prefillTemplateUrl)))}
              className="wp-btn wp-btn-primary text-xs disabled:opacity-60"
            >
              {sendingExt
                ? 'Sending…'
                : extractGoogleFormId(prefillTemplateUrl)
                  ? 'Send to Extension & Open Form ↗'
                  : 'Send Profile to Extension'}
            </button>

            <button
              type="button"
              onClick={() => {
                const md = suggestions
                  .map((s) => `${s.label}: ${s.value || '—'}`)
                  .join('\n');
                void copyText(md, 'all-md');
              }}
              className="wp-btn wp-btn-secondary text-xs"
            >
              {copiedKey === 'all-md' ? 'Copied!' : 'Copy All'}
            </button>

            <details className="relative">
              <summary className="wp-btn wp-btn-secondary list-none cursor-pointer text-xs">
                More ▾
              </summary>
              <div className="absolute left-0 bottom-full z-20 mb-2 flex w-48 flex-col border-2 border-[#171717] bg-white shadow-[4px_4px_0_#171717]">
                <button
                  type="button"
                  onClick={() => void copyText(formatAsTsv(), 'all-tsv')}
                  className="px-3 py-2 text-left text-xs font-bold hover:bg-[#ffdf38]"
                >
                  {copiedKey === 'all-tsv' ? 'Copied TSV!' : 'Copy as TSV'}
                </button>
                <button
                  type="button"
                  onClick={() =>
                    void copyText(
                      JSON.stringify(
                        suggestions.map(({ label, entryKey, value, confidence }) => ({
                          label,
                          entryKey,
                          value,
                          confidence,
                        })),
                        null,
                        2,
                      ),
                      'all-json',
                    )
                  }
                  className="border-t border-neutral-200 px-3 py-2 text-left text-xs font-bold hover:bg-[#ffdf38]"
                >
                  {copiedKey === 'all-json' ? 'Copied JSON!' : 'Copy as JSON'}
                </button>
                <button
                  type="button"
                  onClick={() => triggerTextDownload(formatAsCsv(), 'form-answers.csv', 'text/csv;charset=utf-8')}
                  className="border-t border-neutral-200 px-3 py-2 text-left text-xs font-bold hover:bg-[#ffdf38]"
                >
                  Download CSV
                </button>
                <button
                  type="button"
                  onClick={() => triggerTextDownload(formatAsTextPack(), 'form-answers.txt', 'text/plain;charset=utf-8')}
                  className="border-t border-neutral-200 px-3 py-2 text-left text-xs font-bold hover:bg-[#ffdf38]"
                >
                  Download TXT
                </button>
                <button
                  type="button"
                  disabled={sendingDrop}
                  onClick={() => void handleSendToQuickDrop()}
                  className="border-t border-neutral-200 px-3 py-2 text-left text-xs font-bold hover:bg-[#ceff75] disabled:opacity-50"
                >
                  {sendingDrop ? 'Creating code…' : 'Send via Quick Drop'}
                </button>
                {sourceText.trim() && (
                  <button
                    type="button"
                    onClick={() => setViewMode((v) => (v === 'raw' ? 'ready' : 'raw'))}
                    className="border-t border-neutral-200 px-3 py-2 text-left text-xs font-bold hover:bg-neutral-100"
                  >
                    {viewMode === 'raw' ? 'Show Answers' : 'View Raw Source'}
                  </button>
                )}
              </div>
            </details>

            <div className="ml-auto flex items-center gap-1.5">
              <button
                type="button"
                disabled={ratingSent !== null}
                aria-label="Helpful"
                onClick={() => {
                  setRatingSent('up');
                  trackEvent('feedback_submitted', { rating: 5, source: 'form_agent_thumb' });
                  void submitFeedback({ rating: 5, message: '[Form Agent] Helpful output', pageUrl: '/?tab=forms' }).catch(() => {});
                }}
                className={`border border-neutral-300 px-2 py-1 text-xs ${ratingSent === 'up' ? 'bg-[#ceff75] border-[#171717]' : 'bg-white hover:bg-[#ceff75]'}`}
              >
                👍
              </button>
              <button
                type="button"
                disabled={ratingSent !== null}
                aria-label="Needs improvement"
                onClick={() => {
                  setRatingSent('down');
                  trackEvent('feedback_submitted', { rating: 2, source: 'form_agent_thumb' });
                  void submitFeedback({ rating: 2, message: '[Form Agent] Wrong or missing output', pageUrl: '/?tab=forms' }).catch(() => {});
                }}
                className={`border border-neutral-300 px-2 py-1 text-xs ${ratingSent === 'down' ? 'bg-[#ff8d63] border-[#171717]' : 'bg-white hover:bg-[#ff8d63]'}`}
              >
                👎
              </button>
            </div>
          </div>

          {providerNote && (
            <p className="font-mono-wp text-[10px] text-neutral-500">{providerNote}</p>
          )}

          {showExtInstall && !extInstalled && (
            <div className="flex flex-wrap items-start justify-between gap-4 border-2 border-[#171717] bg-[#fffdf5] p-4">
              <div className="min-w-0 flex-1 space-y-2.5">
                <div>
                  <p className="text-sm font-bold">WorkPilot Form Assist</p>
                  <p className="text-xs text-neutral-600">
                    Works in Chrome, Edge, Brave, Arc, and Opera — no store account or login required.
                  </p>
                </div>
                <EdgeExtensionCta />
              </div>
              <button
                type="button"
                onClick={() => {
                  const ready = document.documentElement.getAttribute('data-wp-assist-bridge') === '1';
                  setExtInstalled(ready);
                  if (ready) {
                    setShowExtInstall(false);
                    setExtStatus({ kind: 'ok', text: 'Extension connected! Click Send to autofill your form.' });
                  } else {
                    setExtStatus({ kind: 'info', text: 'Extension not detected yet. Refresh this tab after installing.' });
                  }
                }}
                className="font-mono-wp shrink-0 border-2 border-[#171717] bg-white px-3 py-2 text-xs font-bold hover:bg-[#ceff75]"
              >
                Refresh Status
              </button>
            </div>
          )}

          {extStatus && (
            <div
              role="status"
              className={`flex flex-wrap items-center justify-between gap-2 border-2 border-[#171717] px-3 py-2 text-xs font-bold ${
                extStatus.kind === 'ok'
                  ? 'bg-[#ceff75]'
                  : extStatus.kind === 'err'
                    ? 'bg-[#ff8d63]'
                    : 'bg-[#ffdf38]'
              }`}
            >
              <span>{extStatus.text}</span>
              {extStatus.openUrl && (
                <a
                  href={extStatus.openUrl}
                  target="_blank"
                  rel="noopener noreferrer"
                  className="font-mono-wp shrink-0 border-2 border-[#171717] bg-white px-2.5 py-1 text-[11px] font-bold hover:bg-[#ffdf38]"
                >
                  Open Google Form ↗
                </a>
              )}
            </div>
          )}

          {dropError && (
            <div className="border-2 border-[#171717] bg-[#ff8d63] px-3 py-2 text-xs font-bold">
              {dropError}
            </div>
          )}

          {dropResult && (
            <div className="flex flex-wrap items-center justify-between gap-3 border-2 border-[#171717] bg-[#ceff75] p-3">
              <div>
                <p className="text-[10px] font-bold uppercase">Quick Drop code</p>
                <p className="font-mono-wp text-xl font-bold tracking-widest">{dropResult.code}</p>
              </div>
              <div className="flex flex-wrap gap-2">
                <button
                  type="button"
                  onClick={() => void copyText(dropResult.code, 'drop-code')}
                  className="font-mono-wp border-2 border-[#171717] bg-white px-3 py-1.5 text-xs font-bold"
                >
                  {copiedKey === 'drop-code' ? 'Copied!' : 'Copy Code'}
                </button>
                <button
                  type="button"
                  onClick={() => void copyText(shareUrl, 'drop-link')}
                  className="font-mono-wp border-2 border-[#171717] bg-white px-3 py-1.5 text-xs font-bold"
                >
                  {copiedKey === 'drop-link' ? 'Copied!' : 'Copy Link'}
                </button>
              </div>
            </div>
          )}

          {/* Prefilled Google Forms URL (only shown when entry.<id> link was provided) */}
          {prefilledResult && (
            <div className="space-y-2 border border-neutral-300 bg-[#fffdf5] p-3.5">
              <div className="flex flex-wrap items-center justify-between gap-2">
                <h3 className="text-xs font-bold uppercase">Prefilled Google Form Link</h3>
                <span className="font-mono-wp text-[10px] text-neutral-600">
                  {prefilledResult.filledCount} field{prefilledResult.filledCount === 1 ? '' : 's'}
                </span>
              </div>
              {prefilledResult.exceedsRecommendedLimit && (
                <p className="text-[11px] font-bold text-amber-800">
                  Note: URL exceeds {RECOMMENDED_MAX_URL_LENGTH.toLocaleString()} characters — long links may be truncated.
                </p>
              )}
              <div className="flex flex-wrap gap-2">
                <button
                  type="button"
                  onClick={() => void copyText(prefilledResult.url, 'prefill-url')}
                  className="font-mono-wp border-2 border-[#171717] bg-white px-3 py-1.5 text-xs font-bold hover:bg-[#ffdf38]"
                >
                  {copiedKey === 'prefill-url' ? 'Copied!' : 'Copy Prefilled URL'}
                </button>
                <a
                  href={prefilledResult.url}
                  target="_blank"
                  rel="noopener noreferrer"
                  className="font-mono-wp border-2 border-[#171717] bg-[#ffdf38] px-3 py-1.5 text-xs font-bold"
                >
                  Open Prefilled Form ↗
                </a>
              </div>
            </div>
          )}
        </section>
      )}
    </div>
  );
}
