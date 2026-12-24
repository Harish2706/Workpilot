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
}

export function FormAgentPage({ initialPreset, autoDemo }: FormAgentPageProps) {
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
  const [useAiHook, setUseAiHook] = useState(false);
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

  return (
    <div className="mx-auto max-w-6xl space-y-6 px-6 py-8">
      <div className="flex flex-wrap items-end justify-between gap-4 border-b-2 border-[#171717] pb-4">
        <div>
          <div className="flex flex-wrap items-center gap-2.5">
            <h1 className="text-3xl font-bold tracking-tight">Form Agent</h1>
            <span className="font-mono-wp border-2 border-[#171717] bg-[#ffdf38] px-2 py-0.5 text-[11px] font-bold uppercase tracking-wider">
              Beta
            </span>
          </div>
          <p className="mt-1 text-sm text-neutral-700">
            Extract facts from your resume or document, review answers, copy in one click, or build a prefilled Google Form link.
          </p>
        </div>
        <div className="flex flex-wrap items-center gap-2">
          <button
            type="button"
            onClick={() => loadSampleResume(true)}
            className="font-mono-wp border-2 border-[#171717] bg-[#ceff75] px-2.5 py-1 text-[11px] font-bold hover:bg-[#ffdf38]"
          >
            Try Sample Resume
          </button>
          <button
            type="button"
            onClick={clearSavedDraft}
            className="font-mono-wp border-2 border-[#171717] bg-white px-2.5 py-1 text-[11px] font-bold hover:bg-neutral-100"
          >
            Clear Draft
          </button>
        </div>
      </div>

      {/* Opt-in Safe Local Details Profile (100% browser localStorage) */}
      <section className="border-2 border-[#171717] bg-white px-4 py-3">
        <div className="flex flex-wrap items-center justify-between gap-2">
          <div className="flex flex-wrap items-center gap-2">
            <button
              type="button"
              onClick={() => setProfileOpen((p) => !p)}
              className="text-xs font-bold underline"
            >
              {profileOpen ? 'Hide Saved Details' : 'Save My Details Locally (Optional)'}
            </button>
            <span className="font-mono-wp border border-[#171717] bg-[#ceff75] px-1.5 py-0.5 text-[10px] font-bold">
              Stored locally in your browser · Never saved on our server
            </span>
          </div>
          {Object.values(profile).some((v) => v.trim()) && (
            <button
              type="button"
              onClick={handleUseProfile}
              className="font-mono-wp border-2 border-[#171717] bg-[#ffdf38] px-2.5 py-1 text-[10px] font-bold hover:bg-[#ceff75]"
            >
              Use Saved Details
            </button>
          )}
        </div>
        {profileOpen && (
          <div className="mt-3 space-y-3 border-t border-neutral-300 pt-3">
            <div className="grid gap-2 sm:grid-cols-2 lg:grid-cols-5">
              {(
                [
                  ['fullName', 'Full Name'],
                  ['rollNo', 'Reg / Roll No'],
                  ['phone', 'Mobile'],
                  ['email', 'Mail ID'],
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
                  className="border border-[#171717] bg-[#fffdf5] px-2.5 py-1.5 text-xs"
                />
              ))}
            </div>
            <div className="flex flex-wrap items-center gap-2">
              <button
                type="button"
                onClick={handleSaveProfileLocally}
                className="font-mono-wp border-2 border-[#171717] bg-[#ceff75] px-3 py-1 text-[11px] font-bold"
              >
                Save My Details Locally
              </button>
              <button
                type="button"
                onClick={handleUseProfile}
                className="font-mono-wp border-2 border-[#171717] bg-[#ffdf38] px-3 py-1 text-[11px] font-bold"
              >
                Use Saved Details
              </button>
              <button
                type="button"
                onClick={handleClearProfile}
                className="font-mono-wp border-2 border-[#171717] bg-white px-3 py-1 text-[11px] font-bold hover:bg-[#ff8d63]"
              >
                Clear Saved Details
              </button>
              {profileNotice && (
                <span className="font-mono-wp text-[11px] text-neutral-600">{profileNotice}</span>
              )}
            </div>
          </div>
        )}
      </section>

      <div className="grid gap-6 lg:grid-cols-2">
        {/* Step 1: Source Document */}
        <section
          className="space-y-3 border-[3px] border-[#171717] bg-[#fffdf5] p-5"
          style={{ boxShadow: '5px 5px 0 #171717' }}
        >
          <div className="flex flex-wrap items-center justify-between gap-2">
            <h2 className="text-lg font-bold">1. Source Document</h2>
            <div className="inline-flex border-2 border-[#171717] bg-white">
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
            <div className="space-y-2">
              <div className="flex items-center justify-between text-[11px] font-mono-wp text-neutral-600">
                <span>PDF · Word (.docx/.doc) · Text (.txt/.md) · CSV · JSON</span>
                <span className="font-bold">{selectedIds.length} selected</span>
              </div>
              <DropZone
                files={files}
                uploading={uploading}
                onUpload={handleUpload}
                onRemove={handleRemove}
                selectedIds={selectedIds}
                onToggleSelect={handleToggleSelect}
                error={fileError}
              />
            </div>
          ) : (
            <div className="space-y-2">
              <div className="flex items-center justify-between gap-2">
                <div className="flex items-center gap-2">
                  <span className="font-mono-wp border border-[#171717] bg-[#ceff75] px-1.5 py-0.5 text-[10px] font-bold">
                    Nothing uploaded
                  </span>
                  <span className="font-mono-wp text-[11px] text-neutral-600">
                    {sourceText.length.toLocaleString()} / 120,000 chars
                  </span>
                </div>
                {sourceText && (
                  <button
                    type="button"
                    onClick={() => setSourceText('')}
                    className="font-mono-wp border border-[#171717] bg-white px-2 py-0.5 text-[10px] font-bold hover:bg-neutral-100"
                  >
                    Clear
                  </button>
                )}
              </div>
              <textarea
                rows={10}
                maxLength={120_000}
                value={sourceText}
                onChange={(e) => setSourceText(e.target.value)}
                placeholder={'Paste your resume, profile, or plain text notes here…\n\nExample:\nHarish Kumar\nEmail: harish@college.edu\nPhone: +91 98765 43210\nRoll No: 22CS1045\nCGPA: 8.9'}
                aria-label="Paste source text document"
                className="font-mono-wp w-full border-2 border-[#171717] bg-white p-3 text-xs leading-relaxed focus:outline-none focus:ring-2 focus:ring-[#171717]"
              />
            </div>
          )}
        </section>

        {/* Step 2: Form Questions / Google Form URL */}
        <section
          className="space-y-4 border-[3px] border-[#171717] bg-[#fffdf5] p-5"
          style={{ boxShadow: '5px 5px 0 #171717' }}
        >
          <div className="flex flex-wrap items-center justify-between gap-2">
            <h2 className="text-lg font-bold">2. Form Fields</h2>
            <div className="inline-flex border-2 border-[#171717] bg-white">
              <button
                type="button"
                onClick={() => setInputMode('questions')}
                className={`px-3 py-1 text-xs font-bold ${
                  inputMode === 'questions' ? 'bg-[#ffdf38]' : 'hover:bg-neutral-100'
                }`}
              >
                Paste Questions
              </button>
              <button
                type="button"
                onClick={() => setInputMode('url')}
                className={`border-l-2 border-[#171717] px-3 py-1 text-xs font-bold ${
                  inputMode === 'url' ? 'bg-[#ffdf38]' : 'hover:bg-neutral-100'
                }`}
              >
                Google Form URL
              </button>
            </div>
          </div>

          {inputMode === 'questions' ? (
            <div className="space-y-3">
              <div className="flex flex-wrap gap-1.5">
                {PRESETS.map((preset) => (
                  <button
                    key={preset.id}
                    type="button"
                    onClick={() => setQuestionsText(preset.questions.join('\n'))}
                    className="font-mono-wp border-2 border-[#171717] bg-white px-2.5 py-1 text-[11px] font-bold hover:bg-[#ceff75]"
                  >
                    {preset.label}
                  </button>
                ))}
              </div>
              <textarea
                rows={8}
                value={questionsText}
                onChange={(e) => setQuestionsText(e.target.value)}
                placeholder={'Full Name\nEmail Address\nPhone Number\nCGPA'}
                aria-label="Form questions, one per line"
                className="font-mono-wp w-full border-2 border-[#171717] bg-white p-3 text-xs leading-relaxed focus:outline-none focus:ring-2 focus:ring-[#171717]"
              />
            </div>
          ) : (
            <div className="space-y-3">
              <p className="text-xs text-neutral-700">
                Paste a <strong>regular public Google Form link</strong> (<code>.../viewform</code>)
                or a <strong>pre-filled link</strong> containing <code>entry.&lt;id&gt;</code>.
              </p>
              <textarea
                rows={4}
                value={prefillTemplateUrl}
                onChange={(e) => {
                  setPrefillTemplateUrl(e.target.value);
                  setPublicFormError(null);
                  setPublicFormFields([]);
                  setPublicFormTitle('');
                }}
                placeholder="https://docs.google.com/forms/d/e/.../viewform"
                aria-label="Google Forms URL"
                className="font-mono-wp w-full border-2 border-[#171717] bg-white p-3 text-xs focus:outline-none focus:ring-2 focus:ring-[#171717]"
              />

              {looksLikeRegularViewForm && (
                <button
                  type="button"
                  disabled={loadingPublicForm}
                  onClick={() => void handleParsePublicForm()}
                  className="font-mono-wp border-2 border-[#171717] bg-[#c4adff] px-3 py-1.5 text-xs font-bold hover:bg-[#ffdf38] disabled:opacity-60"
                >
                  {loadingPublicForm ? 'Reading form…' : 'Load Questions from Form Link'}
                </button>
              )}

              {publicFormError && (
                <div className="space-y-2 border-2 border-[#171717] bg-[#ff8d63] p-3 text-xs font-bold">
                  <p>{publicFormError}</p>
                  <button
                    type="button"
                    onClick={() => {
                      setInputMode('questions');
                      setPublicFormError(null);
                    }}
                    className="font-mono-wp border border-[#171717] bg-white px-2.5 py-1 text-[10px] font-bold uppercase"
                  >
                    Switch to Paste Questions
                  </button>
                </div>
              )}

              {publicFormFields.length > 0 && (
                <div className="space-y-1.5 border-2 border-[#171717] bg-[#ceff75]/55 p-3 text-xs">
                  <p className="font-bold">
                    Loaded {publicFormFields.length} question{publicFormFields.length === 1 ? '' : 's'}
                    {publicFormTitle ? ` from "${publicFormTitle}"` : ''}
                  </p>
                  <ul className="font-mono-wp max-h-32 space-y-1 overflow-y-auto text-[11px]">
                    {publicFormFields.map((f) => (
                      <li key={f.id} className="truncate">
                        <strong>{f.label}{f.required ? ' *' : ''}</strong>{' '}
                        <span className="text-neutral-600">({f.type})</span>
                      </li>
                    ))}
                  </ul>
                </div>
              )}

              {!looksLikeRegularViewForm && prefillTemplateUrl.trim() && parsedUrl && (
                parsedUrl.valid ? (
                  <div className="space-y-1.5 border-2 border-[#171717] bg-[#ceff75]/55 p-3 text-xs">
                    <p className="font-bold">
                      Parsed {parsedUrl.entries.length} form field{parsedUrl.entries.length === 1 ? '' : 's'}
                      {!parsedUrl.isGoogleFormsHost && ' (non-Google URL — check entry keys carefully)'}
                    </p>
                    <ul className="font-mono-wp max-h-28 space-y-1 overflow-y-auto text-[11px]">
                      {parsedUrl.entries.map((entry) => (
                        <li key={entry.id} className="truncate">
                          <strong>{entry.entryKey}</strong> → {entry.label}
                        </li>
                      ))}
                    </ul>
                  </div>
                ) : (
                  <div className="space-y-2 border-2 border-[#171717] bg-[#ff8d63] p-2.5 text-xs font-bold">
                    <p>{parsedUrl.error}</p>
                    <button
                      type="button"
                      onClick={() => setInputMode('questions')}
                      className="font-mono-wp border border-[#171717] bg-white px-2.5 py-1 text-[10px] font-bold uppercase"
                    >
                      Switch to Paste Questions
                    </button>
                  </div>
                )
              )}
            </div>
          )}

          <div className="flex flex-wrap items-center justify-between gap-3 pt-1">
            <label className="inline-flex cursor-pointer items-center gap-2 text-xs font-semibold">
              <input
                type="checkbox"
                checked={useAiHook}
                onChange={(e) => setUseAiHook(e.target.checked)}
                className="h-4 w-4 accent-[#171717]"
              />
              <span>Try AI hook for open-ended fields</span>
            </label>

            <button
              type="button"
              disabled={matching}
              onClick={() => void handleExtractAndMatch()}
              className="wp-btn wp-btn-primary disabled:opacity-60"
            >
              {matching ? (matchStage ?? 'Extracting…') : 'Extract & Match'}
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
                className="font-mono-wp border border-[#171717] bg-white px-2 py-0.5 text-[10px] font-bold uppercase"
              >
                Retry
              </button>
            </div>
          )}
        </section>
      </div>

      {/* Step 3: Review Workbench */}
      {suggestions.length > 0 && (
        <section
          className="space-y-4 border-[3px] border-[#171717] bg-[#fffdf5] p-5"
          style={{ boxShadow: '5px 5px 0 #171717' }}
        >
          <div className="flex flex-wrap items-center justify-between gap-3 border-b-2 border-[#171717] pb-3">
            <div className="flex flex-wrap items-center gap-2">
              <h2 className="text-lg font-bold">3. Review Workbench</h2>
              <span className="font-mono-wp border-2 border-[#171717] bg-[#ceff75] px-2 py-0.5 text-[10px] font-bold">
                {counts.exact} Exact
              </span>
              <span className="font-mono-wp border-2 border-[#171717] bg-[#ffdf38] px-2 py-0.5 text-[10px] font-bold">
                {counts.suggested} Suggested
              </span>
              <span className="font-mono-wp border-2 border-[#171717] bg-[#ff8d63] px-2 py-0.5 text-[10px] font-bold">
                {counts.missing} Missing
              </span>
              {timeSavedMin > 0 && (
                <span className="font-mono-wp border-2 border-[#171717] bg-[#c4adff] px-2 py-0.5 text-[10px] font-bold">
                  ~{timeSavedMin} min saved
                </span>
              )}
            </div>

            <div className="flex flex-wrap items-center gap-2">
              {sourceText.trim() && (
                <div className="inline-flex border-2 border-[#171717] bg-white">
                  <button
                    type="button"
                    onClick={() => setViewMode('ready')}
                    className={`px-2 py-1 text-[11px] font-bold ${
                      viewMode === 'ready' ? 'bg-[#ceff75]' : 'hover:bg-neutral-100'
                    }`}
                  >
                    Ready
                  </button>
                  <button
                    type="button"
                    onClick={() => setViewMode('raw')}
                    className={`border-l-2 border-[#171717] px-2 py-1 text-[11px] font-bold ${
                      viewMode === 'raw' ? 'bg-[#ffdf38]' : 'hover:bg-neutral-100'
                    }`}
                  >
                    Raw
                  </button>
                </div>
              )}
              <div className="inline-flex border-2 border-[#171717] bg-white">
              {(['ALL', 'LOW', 'MISSING'] as ReviewFilter[]).map((key, idx) => (
                <button
                  key={key}
                  type="button"
                  onClick={() => setFilter(key)}
                  className={`px-2.5 py-1 text-[11px] font-bold ${
                    idx > 0 ? 'border-l-2 border-[#171717]' : ''
                  } ${filter === key ? 'bg-[#c4adff]' : 'hover:bg-neutral-100'}`}
                >
                  {key === 'ALL' ? 'All' : key === 'LOW' ? 'Low Confidence' : 'Missing'}
                </button>
              ))}
              </div>
            </div>
          </div>

          {providerNote && (
            <p className="font-mono-wp text-[11px] text-neutral-600">{providerNote}</p>
          )}

          {viewMode === 'raw' && sourceText.trim() ? (
            <pre className="font-mono-wp max-h-72 overflow-auto whitespace-pre-wrap border-2 border-[#171717] bg-white p-3 text-xs leading-relaxed">
              {sourceText}
            </pre>
          ) : (
          <div className="space-y-2.5">
            {visibleSuggestions.length === 0 ? (
              <p className="py-4 text-center text-sm text-neutral-600">
                No fields match this filter.
              </p>
            ) : (
              visibleSuggestions.map((item) => {
                const badge = confidenceBadge(item.confidence);
                return (
                  <div
                    key={item.id}
                    className="grid gap-2 border-2 border-[#171717] bg-white p-3 md:grid-cols-[220px_1fr_auto] md:items-center"
                  >
                    <div className="min-w-0 space-y-1">
                      <input
                        type="text"
                        value={item.label}
                        onChange={(e) => updateSuggestionLabel(item.id, e.target.value)}
                        aria-label={`Field label for ${item.id}`}
                        className="w-full border border-neutral-300 bg-[#fffdf5] px-2 py-1 text-xs font-bold focus:border-[#171717] focus:outline-none"
                      />
                      <div className="flex flex-wrap items-center gap-1.5">
                        <span
                          className={`font-mono-wp border border-[#171717] px-1.5 py-0.5 text-[10px] font-bold uppercase ${badge.bg}`}
                        >
                          {badge.label}
                        </span>
                        {item.entryKey && (
                          <span className="font-mono-wp text-[10px] text-neutral-500">
                            {item.entryKey}
                          </span>
                        )}
                        {item.isCheckbox && (
                          <span className="font-mono-wp text-[10px] text-neutral-500">
                            comma-separated
                          </span>
                        )}
                      </div>
                    </div>

                    <div className="min-w-0 space-y-1">
                      <input
                        type="text"
                        value={item.value}
                        onChange={(e) => updateSuggestionValue(item.id, e.target.value)}
                        placeholder={
                          item.isCheckbox
                            ? 'Option 1, Option 2'
                            : 'Enter answer manually…'
                        }
                        aria-label={`Answer for ${item.label}`}
                        className="w-full border-2 border-[#171717] bg-white px-3 py-1.5 text-sm font-semibold focus:bg-[#fffdf5] focus:outline-none"
                      />
                      {item.sourceSnippet && (
                        <p className="font-mono-wp truncate text-[10px] text-neutral-500" title={item.sourceSnippet}>
                          Source: {item.sourceSnippet}
                        </p>
                      )}
                    </div>

                    <button
                      type="button"
                      disabled={!item.value.trim()}
                      onClick={() => void copyText(item.value, item.id)}
                      className="font-mono-wp border-2 border-[#171717] bg-[#ffdf38] px-3 py-1.5 text-[11px] font-bold uppercase hover:bg-[#ceff75] disabled:bg-neutral-100 disabled:opacity-45"
                    >
                      {copiedKey === item.id ? 'Copied!' : 'Copy'}
                    </button>
                  </div>
                );
              })
            )}
          </div>
          )}

          {/* Export Actions */}
          <div className="flex flex-wrap items-center gap-2 border-t-2 border-[#171717] pt-4">
            <button
              type="button"
              onClick={() => {
                const md = suggestions
                  .map((s) => `- **${s.label}:** ${s.value || '—'}`)
                  .join('\n') + '\n\n_Made with WorkPilot_';
                void copyText(md, 'all-md');
              }}
              className="wp-btn wp-btn-secondary text-xs"
            >
              {copiedKey === 'all-md' ? 'Copied MD!' : 'Copy Markdown'}
            </button>
            <button
              type="button"
              onClick={() => void copyText(formatAsTsv(), 'all-tsv')}
              className="wp-btn wp-btn-secondary text-xs"
            >
              {copiedKey === 'all-tsv' ? 'Copied TSV!' : 'Copy All (TSV)'}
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
              className="wp-btn wp-btn-secondary text-xs"
            >
              {copiedKey === 'all-json' ? 'Copied JSON!' : 'Copy All (JSON)'}
            </button>
            <button
              type="button"
              onClick={() => triggerTextDownload(formatAsCsv(), 'form-answers.csv', 'text/csv;charset=utf-8')}
              className="wp-btn wp-btn-secondary text-xs"
            >
              Download CSV
            </button>
            <button
              type="button"
              onClick={() => triggerTextDownload(formatAsTextPack(), 'form-answers.txt', 'text/plain;charset=utf-8')}
              className="wp-btn wp-btn-secondary text-xs"
            >
              Download TXT
            </button>
            <button
              type="button"
              disabled={sendingDrop}
              onClick={() => void handleSendToQuickDrop()}
              className="wp-btn wp-btn-primary text-xs disabled:opacity-60"
            >
              {sendingDrop ? 'Creating code…' : 'Send to Quick Drop'}
            </button>
            <div className="ml-auto flex items-center gap-1.5">
              <span className="font-mono-wp text-[10px] text-neutral-500">Helpful?</span>
              <button
                type="button"
                disabled={ratingSent !== null}
                aria-label="Thumbs up"
                onClick={() => {
                  setRatingSent('up');
                  trackEvent('feedback_submitted', { rating: 5, source: 'form_agent_thumb' });
                  void submitFeedback({ rating: 5, message: '[Form Agent] Helpful output', pageUrl: '/?tab=forms' }).catch(() => {});
                }}
                className={`border-2 border-[#171717] px-2 py-1 text-xs font-bold ${ratingSent === 'up' ? 'bg-[#ceff75]' : 'bg-white hover:bg-[#ceff75]'}`}
              >
                👍
              </button>
              <button
                type="button"
                disabled={ratingSent !== null}
                aria-label="Report wrong output"
                onClick={() => {
                  setRatingSent('down');
                  trackEvent('feedback_submitted', { rating: 2, source: 'form_agent_thumb' });
                  void submitFeedback({ rating: 2, message: '[Form Agent] Wrong or missing output', pageUrl: '/?tab=forms' }).catch(() => {});
                }}
                className={`border-2 border-[#171717] px-2 py-1 text-xs font-bold ${ratingSent === 'down' ? 'bg-[#ff8d63]' : 'bg-white hover:bg-[#ff8d63]'}`}
              >
                👎
              </button>
            </div>
          </div>

          {dropError && (
            <div className="border-2 border-[#171717] bg-[#ff8d63] px-3 py-2 text-xs font-bold">
              {dropError}
            </div>
          )}

          {dropResult && (
            <div className="flex flex-wrap items-center justify-between gap-3 border-2 border-[#171717] bg-[#ceff75] p-3">
              <div>
                <p className="text-xs font-bold uppercase">Quick Drop ready (24h)</p>
                <p className="font-mono-wp text-lg font-bold tracking-wider">{dropResult.code}</p>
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

          {/* Prefilled Google Forms URL Builder */}
          {prefilledResult && (
            <div className="space-y-3 border-2 border-[#171717] bg-[#c4adff]/35 p-4">
              <div className="flex flex-wrap items-center justify-between gap-2">
                <h3 className="text-sm font-bold">Prefilled Google Forms URL</h3>
                <span className="font-mono-wp text-[11px] font-bold">
                  {prefilledResult.filledCount} field{prefilledResult.filledCount === 1 ? '' : 's'} · {prefilledResult.length} chars
                </span>
              </div>

              {prefilledResult.exceedsRecommendedLimit && (
                <div className="border-2 border-[#171717] bg-[#ffdf38] px-3 py-2 text-xs font-bold">
                  Warning: URL exceeds {RECOMMENDED_MAX_URL_LENGTH.toLocaleString()} characters. Some browsers or apps may truncate it—shorten long answers or copy them individually.
                </div>
              )}

              <textarea
                readOnly
                rows={3}
                value={prefilledResult.url}
                aria-label="Generated prefilled Google Form URL"
                className="font-mono-wp w-full border-2 border-[#171717] bg-white p-2.5 text-xs"
              />

              <div className="flex flex-wrap gap-2">
                <button
                  type="button"
                  onClick={() => void copyText(prefilledResult.url, 'prefill-url')}
                  className="wp-btn wp-btn-secondary text-xs"
                >
                  {copiedKey === 'prefill-url' ? 'Copied URL!' : 'Copy URL'}
                </button>
                <a
                  href={prefilledResult.url}
                  target="_blank"
                  rel="noopener noreferrer"
                  className="wp-btn wp-btn-primary text-xs"
                >
                  Open Prefilled Form ↗
                </a>
              </div>

              <p className="text-[11px] text-neutral-700">
                <strong>Privacy notice:</strong> Prefilled URL parameters are visible in your browser history and can be edited by anyone opening the link. Avoid putting passwords or sensitive IDs in prefilled links.
              </p>
            </div>
          )}
        </section>
      )}
    </div>
  );
}
