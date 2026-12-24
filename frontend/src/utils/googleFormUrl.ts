export type DatePart = 'year' | 'month' | 'day';

export interface ParsedFormEntry {
  id: string;
  entryKey: string;
  baseKey: string;
  label: string;
  sampleValue: string;
  isCheckbox: boolean;
  datePart: DatePart | null;
  repeatCount: number;
}

export interface ParsedGoogleFormUrl {
  valid: boolean;
  isGoogleFormsHost: boolean;
  baseUrl: string;
  entries: ParsedFormEntry[];
  error: string | null;
}

export interface PrefilledUrlResult {
  url: string;
  length: number;
  exceedsRecommendedLimit: boolean;
  filledCount: number;
}

export const RECOMMENDED_MAX_URL_LENGTH = 2000;

const ENTRY_KEY_REGEX = /^(entry\.\d+)(?:_(year|month|day))?$/;

function formatEntryLabel(entryKey: string, sampleValue: string, datePart: DatePart | null, isCheckbox: boolean): string {
  const cleanedSample = sampleValue.replace(/\+/g, ' ').trim();
  const suffix = datePart
    ? ` (${datePart[0].toUpperCase()}${datePart.slice(1)})`
    : isCheckbox
      ? ' (Checkboxes)'
      : '';
  if (cleanedSample && cleanedSample.length <= 48) {
    return `${cleanedSample}${suffix}`;
  }
  return `Form field ${entryKey}${suffix}`;
}

export function parseGoogleFormPrefillUrl(rawUrl: string): ParsedGoogleFormUrl {
  const trimmed = rawUrl.trim();
  if (!trimmed) {
    return {
      valid: false,
      isGoogleFormsHost: false,
      baseUrl: '',
      entries: [],
      error: 'Paste a Google Forms prefill URL containing entry.<id> parameters.',
    };
  }

  let parsed: URL;
  try {
    parsed = new URL(trimmed);
  } catch {
    return {
      valid: false,
      isGoogleFormsHost: false,
      baseUrl: '',
      entries: [],
      error: 'That does not look like a valid URL. Make sure it starts with https://',
    };
  }

  if (parsed.protocol !== 'https:' && parsed.protocol !== 'http:') {
    return {
      valid: false,
      isGoogleFormsHost: false,
      baseUrl: '',
      entries: [],
      error: 'Only http:// and https:// URLs are supported.',
    };
  }

  const isGoogleFormsHost =
    parsed.hostname === 'docs.google.com' && parsed.pathname.includes('/forms/');

  const entryMap = new Map<string, ParsedFormEntry>();
  const nonEntryPairs: [string, string][] = [];

  for (const [key, value] of parsed.searchParams.entries()) {
    const match = ENTRY_KEY_REGEX.exec(key);
    if (!match) {
      nonEntryPairs.push([key, value]);
      continue;
    }

    const baseKey = match[1];
    const datePart = (match[2] as DatePart | undefined) ?? null;
    const existing = entryMap.get(key);
    if (existing) {
      existing.repeatCount += 1;
      existing.isCheckbox = true;
      if (value && !existing.sampleValue.split(', ').includes(value)) {
        existing.sampleValue = existing.sampleValue
          ? `${existing.sampleValue}, ${value}`
          : value;
      }
      existing.label = formatEntryLabel(key, existing.sampleValue, existing.datePart, existing.isCheckbox);
      continue;
    }

    entryMap.set(key, {
      id: key,
      entryKey: key,
      baseKey,
      label: formatEntryLabel(key, value, datePart, false),
      sampleValue: value,
      isCheckbox: false,
      datePart,
      repeatCount: 1,
    });
  }

  const baseQuery = nonEntryPairs
    .map(([k, v]) => `${encodeURIComponent(k)}=${encodeURIComponent(v)}`)
    .join('&');
  const originPath = `${parsed.origin}${parsed.pathname}`;
  const baseUrl = baseQuery ? `${originPath}?${baseQuery}` : originPath;
  const entries = Array.from(entryMap.values());

  if (entries.length === 0) {
    return {
      valid: false,
      isGoogleFormsHost,
      baseUrl,
      entries: [],
      error: 'No entry.<id> parameters found. Use Google Forms → "Get pre-filled link" and copy the generated URL.',
    };
  }

  return {
    valid: true,
    isGoogleFormsHost,
    baseUrl,
    entries,
    error: null,
  };
}

export interface PrefillFieldValue {
  entryKey: string;
  value: string;
  isCheckbox?: boolean;
}

export function buildPrefilledGoogleFormUrl(
  templateUrl: string,
  fields: PrefillFieldValue[],
): PrefilledUrlResult {
  const parsed = parseGoogleFormPrefillUrl(templateUrl);
  if (!parsed.valid) {
    return {
      url: '',
      length: 0,
      exceedsRecommendedLimit: false,
      filledCount: 0,
    };
  }

  const pairs: string[] = [];
  let filledCount = 0;

  for (const field of fields) {
    const key = field.entryKey.trim();
    if (!ENTRY_KEY_REGEX.test(key)) continue;
    const rawValue = field.value ?? '';
    if (!rawValue.trim()) continue;

    if (field.isCheckbox) {
      const items = rawValue
        .split(/[\n,]+/)
        .map((s) => s.trim())
        .filter(Boolean);
      if (items.length === 0) continue;
      filledCount += 1;
      for (const item of items) {
        pairs.push(`${encodeURIComponent(key)}=${encodeURIComponent(item)}`);
      }
    } else {
      filledCount += 1;
      pairs.push(`${encodeURIComponent(key)}=${encodeURIComponent(rawValue.trim())}`);
    }
  }

  const separator = parsed.baseUrl.includes('?') ? '&' : '?';
  const url = pairs.length > 0 ? `${parsed.baseUrl}${separator}${pairs.join('&')}` : parsed.baseUrl;

  return {
    url,
    length: url.length,
    exceedsRecommendedLimit: url.length > RECOMMENDED_MAX_URL_LENGTH,
    filledCount,
  };
}
