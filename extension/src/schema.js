(function (root) {
  'use strict';

  const MAX_PROFILE_BYTES = 32 * 1024; // 32 KB strict cap
  const MAX_FIELD_LENGTH = 600;
  const SCHEMA_VERSION = 1;

  const ALLOWED_PROFILE_KEYS = [
    'fullName',
    'email',
    'phone',
    'rollNo',
    'college',
    'degree',
    'gradYear',
    'cgpa',
    'github',
    'linkedin',
    'portfolio',
    'skills',
    'address',
  ];

  const KEY_SET = new Set(ALLOWED_PROFILE_KEYS);

  const FIELD_LABELS = {
    fullName: 'Full Name',
    email: 'Email Address',
    phone: 'Phone Number',
    rollNo: 'Roll / Register No',
    college: 'College / University',
    degree: 'Degree / Branch',
    gradYear: 'Graduation Year',
    cgpa: 'CGPA / GPA',
    github: 'GitHub URL',
    linkedin: 'LinkedIn URL',
    portfolio: 'Portfolio URL',
    skills: 'Skills',
    address: 'Address',
  };

  function utf8ByteLength(str) {
    if (typeof TextEncoder !== 'undefined') {
      return new TextEncoder().encode(str).length;
    }
    return Buffer.byteLength(str, 'utf8');
  }

  function isSafeHttpUrl(raw) {
    try {
      const parsed = new URL(raw);
      return parsed.protocol === 'https:' || parsed.protocol === 'http:';
    } catch {
      return false;
    }
  }

  function normalizeUrlValue(raw) {
    const trimmed = raw.trim();
    if (!trimmed) return '';
    if (/^https?:\/\//i.test(trimmed)) return trimmed;
    if (/^(www\.)?(github\.com|linkedin\.com)\//i.test(trimmed)) {
      return 'https://' + trimmed;
    }
    return trimmed;
  }

  /**
   * Validates and sanitizes an imported or bridged profile object.
   * Strips unknown keys, rejects oversized/malformed payloads, and checks formats lightly.
   */
  function validateProfile(input) {
    const errors = [];
    const warnings = [];
    let parsed = input;

    if (typeof input === 'string') {
      if (!input.trim()) {
        return { valid: false, profile: null, errors: ['JSON input is empty.'], warnings };
      }
      if (utf8ByteLength(input) > MAX_PROFILE_BYTES) {
        return {
          valid: false,
          profile: null,
          errors: [`Profile JSON exceeds the ${MAX_PROFILE_BYTES / 1024} KB safety limit.`],
          warnings,
        };
      }
      try {
        parsed = JSON.parse(input);
      } catch {
        return { valid: false, profile: null, errors: ['Malformed JSON syntax.'], warnings };
      }
    } else if (input !== null && typeof input === 'object') {
      let serialized = '';
      try {
        serialized = JSON.stringify(input);
      } catch {
        return { valid: false, profile: null, errors: ['Profile object is not serializable.'], warnings };
      }
      if (utf8ByteLength(serialized) > MAX_PROFILE_BYTES) {
        return {
          valid: false,
          profile: null,
          errors: [`Profile payload exceeds the ${MAX_PROFILE_BYTES / 1024} KB safety limit.`],
          warnings,
        };
      }
    } else {
      return { valid: false, profile: null, errors: ['Profile must be a JSON object.'], warnings };
    }

    if (!parsed || typeof parsed !== 'object' || Array.isArray(parsed)) {
      return { valid: false, profile: null, errors: ['Profile must be a plain JSON object.'], warnings };
    }

    // Unwrap optional `{ schemaVersion, profile }` envelope if present
    const sourceObj =
      parsed.profile && typeof parsed.profile === 'object' && !Array.isArray(parsed.profile)
        ? parsed.profile
        : parsed;

    const clean = {};
    const strippedKeys = [];

    for (const [key, rawVal] of Object.entries(sourceObj)) {
      if (key === 'schemaVersion' || key === 'updatedAt') continue;
      if (!KEY_SET.has(key)) {
        strippedKeys.push(key);
        continue;
      }
      if (rawVal === null || rawVal === undefined) continue;
      if (typeof rawVal !== 'string' && typeof rawVal !== 'number') {
        errors.push(`Field "${key}" must be a string.`);
        continue;
      }

      let value = String(rawVal).replace(/[\u0000-\u0008\u000B\u000C\u000E-\u001F]/g, '').trim();
      if (!value) continue;

      if (value.length > MAX_FIELD_LENGTH) {
        errors.push(`Field "${key}" exceeds ${MAX_FIELD_LENGTH} characters.`);
        continue;
      }

      if (key === 'email' && !/^[^\s@]+@[^\s@]+\.[^\s@]{2,}$/.test(value)) {
        warnings.push('Email format looks unusual; double-check before accepting.');
      }

      if (key === 'github' || key === 'linkedin' || key === 'portfolio') {
        value = normalizeUrlValue(value);
        if (!isSafeHttpUrl(value)) {
          errors.push(`Field "${key}" must be a valid http:// or https:// URL.`);
          continue;
        }
      }

      if (key === 'gradYear' && !/^(19|20)\d{2}$/.test(value)) {
        warnings.push('Graduation year usually has 4 digits (e.g., 2026).');
      }

      clean[key] = value;
    }

    if (strippedKeys.length > 0) {
      warnings.push(`Ignored unsupported field(s): ${strippedKeys.slice(0, 5).join(', ')}`);
    }

    if (Object.keys(clean).length === 0 && errors.length === 0) {
      errors.push('Profile has no recognized non-empty fields.');
    }

    return {
      valid: errors.length === 0,
      profile: errors.length === 0 ? clean : null,
      errors,
      warnings,
    };
  }

  function exportProfileEnvelope(profile) {
    const res = validateProfile(profile);
    if (!res.valid) {
      throw new Error(res.errors[0] || 'Invalid profile');
    }
    return JSON.stringify(
      {
        schemaVersion: SCHEMA_VERSION,
        updatedAt: new Date().toISOString(),
        profile: res.profile,
      },
      null,
      2,
    );
  }

  const MAX_FORM_ANSWERS = 120;

  function validateFormPlan(input) {
    const errors = [];
    const warnings = [];
    let parsed = input;

    if (typeof input === 'string') {
      if (!input.trim()) return { valid: false, plan: null, errors: ['Form plan JSON is empty.'], warnings };
      if (utf8ByteLength(input) > MAX_PROFILE_BYTES) {
        return { valid: false, plan: null, errors: [`Form plan exceeds ${MAX_PROFILE_BYTES / 1024} KB limit.`], warnings };
      }
      try {
        parsed = JSON.parse(input);
      } catch {
        return { valid: false, plan: null, errors: ['Malformed form plan JSON.'], warnings };
      }
    } else if (input !== null && typeof input === 'object') {
      let serialized = '';
      try {
        serialized = JSON.stringify(input);
      } catch {
        return { valid: false, plan: null, errors: ['Form plan is not serializable.'], warnings };
      }
      if (utf8ByteLength(serialized) > MAX_PROFILE_BYTES) {
        return { valid: false, plan: null, errors: [`Form plan exceeds ${MAX_PROFILE_BYTES / 1024} KB limit.`], warnings };
      }
    } else {
      return { valid: false, plan: null, errors: ['Form plan must be an object.'], warnings };
    }

    if (!parsed || typeof parsed !== 'object' || Array.isArray(parsed)) {
      return { valid: false, plan: null, errors: ['Form plan must be a plain object.'], warnings };
    }

    const rawFormId = String(parsed.formId || '').trim();
    if (!rawFormId || !/^[A-Za-z0-9_-]{3,120}$/.test(rawFormId)) {
      errors.push('Form plan requires a valid formId.');
    }

    let formUrl = '';
    if (parsed.formUrl) {
      const candidate = String(parsed.formUrl).trim();
      try {
        const u = new URL(candidate);
        if (u.protocol === 'https:' && u.hostname === 'docs.google.com' && u.pathname.startsWith('/forms/')) {
          formUrl = candidate;
        } else {
          warnings.push('Ignored non-Google-Forms URL.');
        }
      } catch {
        warnings.push('Ignored invalid formUrl.');
      }
    }

    const title = String(parsed.title || '')
      .replace(/[\u0000-\u001F]/g, '')
      .trim()
      .slice(0, 120);

    const rawAnswers = Array.isArray(parsed.answers) ? parsed.answers : [];
    const answers = [];
    for (const item of rawAnswers.slice(0, MAX_FORM_ANSWERS)) {
      if (!item || typeof item !== 'object') continue;
      const label = String(item.label || '')
        .replace(/[\u0000-\u001F]/g, ' ')
        .trim()
        .slice(0, 220);
      const value = String(item.value || '')
        .replace(/[\u0000-\u0008\u000B\u000C\u000E-\u001F]/g, '')
        .trim()
        .slice(0, MAX_FIELD_LENGTH);
      if (!label || !value) continue;
      const entryKey = item.entryKey && /^entry\.\d+$/.test(String(item.entryKey).trim())
        ? String(item.entryKey).trim()
        : null;
      answers.push({ label, value, entryKey });
    }

    if (rawAnswers.length > MAX_FORM_ANSWERS) {
      warnings.push(`Trimmed answers to first ${MAX_FORM_ANSWERS} fields.`);
    }
    if (answers.length === 0) {
      errors.push('Form plan has no non-empty answers to sync.');
    }

    return {
      valid: errors.length === 0,
      plan:
        errors.length === 0
          ? {
              formId: rawFormId,
              formUrl,
              title,
              updatedAt: new Date().toISOString(),
              answers,
            }
          : null,
      errors,
      warnings,
    };
  }

  const api = {
    SCHEMA_VERSION,
    MAX_PROFILE_BYTES,
    MAX_FIELD_LENGTH,
    MAX_FORM_ANSWERS,
    ALLOWED_PROFILE_KEYS,
    FIELD_LABELS,
    validateProfile,
    validateFormPlan,
    exportProfileEnvelope,
    isSafeHttpUrl,
  };

  root.WPAssistSchema = api;
  if (typeof module !== 'undefined' && module.exports) {
    module.exports = api;
  }
})(typeof globalThis !== 'undefined' ? globalThis : window);
