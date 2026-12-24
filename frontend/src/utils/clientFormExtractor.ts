import type { FormQuestionInput, FormSuggestionItem } from '../api/formAgent';

export interface ClientFactMatch {
  value: string;
  confidence: 'EXACT' | 'SUGGESTED' | 'MISSING';
  sourceSnippet: string;
}

const EMAIL_RE = /[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}/;
const PHONE_RE = /(?:\+?\d{1,3}[\s-]?)?(?:\(?\d{3,5}\)?[\s-]?)?\d{3,5}[\s-]?\d{4,5}/g;
const GITHUB_RE = /(?:https?:\/\/)?(?:www\.)?github\.com\/[A-Za-z0-9_-]+(?:\/[A-Za-z0-9._-]+)?/i;
const LINKEDIN_RE = /(?:https?:\/\/)?(?:www\.)?linkedin\.com\/in\/[A-Za-z0-9._%-]+\/?/i;
const CGPA_RE = /(?:cgpa|gpa|sgpa)\s*[:=-]?\s*(\d+(?:\.\d{1,2})?)(?:\s*\/\s*(?:10|4)(?:\.0)?)?/i;
const ROLL_RE = /(?:roll\s*(?:no|number)?|reg(?:ister|istration)?\s*(?:no|number)?|usn|student\s*id|id\s*no)\s*[:=-]?\s*([A-Z0-9][A-Z0-9\-/]{4,20})/i;
const DEGREE_RE = /\b((?:B\.?Tech|M\.?Tech|B\.?E\.?|M\.?E\.?|B\.?Sc|M\.?Sc|BCA|MCA|BBA|MBA|B\.?Com|Ph\.?D|Bachelor(?:'s)?|Master(?:'s)?)[^\n,;|]{0,45})/i;
const COLLEGE_RE = /([A-Z][A-Za-z0-9&.,'()\- ]{3,70}\b(?:University|College|Institute of Technology|Institute|Academy|School of Engineering)\b[^\n,;|]{0,30})/;
const GRAD_YEAR_RE = /(?:graduation|batch|class of|pass(?:ing)?\s*out|expected|year)\s*[:=-]?\s*(20\d{2})|\b(202[4-9]|203[0-5])\b/i;
const LABELED_NAME_RE = /(?:full\s*name|candidate\s*name|student\s*name|name)\s*[:=-]\s*([A-Za-z][A-Za-z .'-]{2,55})/i;
const LABELED_ADDRESS_RE = /(?:address|location|city|residence)\s*[:=-]\s*([^\n]{6,120})/i;
const LABELED_SKILLS_RE = /(?:technical\s*skills|skills|technologies|stack)\s*[:=-]\s*([^\n]{3,220})/i;

function snippetAround(text: string, start: number, end: number): string {
  const s = Math.max(0, start - 20);
  const e = Math.min(text.length, end + 20);
  return text.slice(s, e).replace(/\n/g, ' ').replace(/\s+/g, ' ').trim();
}

function putRegex(
  out: Record<string, ClientFactMatch>,
  key: string,
  re: RegExp,
  text: string,
  group: number,
  confidence: 'EXACT' | 'SUGGESTED',
) {
  const m = re.exec(text);
  if (!m) return;
  const raw = (group > 0 ? m[group] : m[0])?.trim();
  if (!raw) return;
  const idx = m.index ?? 0;
  out[key] = { value: raw, confidence, sourceSnippet: snippetAround(text, idx, idx + m[0].length) };
}

export function extractFactsInBrowser(text: string): Record<string, ClientFactMatch> {
  const facts: Record<string, ClientFactMatch> = {};
  if (!text || !text.trim()) return facts;
  const normalized = text.replace(/\r\n/g, '\n');
  const lines = normalized.split('\n');

  putRegex(facts, 'email', EMAIL_RE, normalized, 0, 'EXACT');

  PHONE_RE.lastIndex = 0;
  let pm: RegExpExecArray | null;
  while ((pm = PHONE_RE.exec(normalized)) !== null) {
    const raw = pm[0].trim();
    const digits = raw.replace(/\D/g, '');
    if (digits.length >= 10 && digits.length <= 13) {
      facts.phone = {
        value: raw,
        confidence: 'EXACT',
        sourceSnippet: snippetAround(normalized, pm.index, pm.index + pm[0].length),
      };
      break;
    }
  }

  putRegex(facts, 'github', GITHUB_RE, normalized, 0, 'EXACT');
  putRegex(facts, 'linkedin', LINKEDIN_RE, normalized, 0, 'EXACT');
  putRegex(facts, 'cgpa', CGPA_RE, normalized, 1, 'EXACT');
  putRegex(facts, 'rollNo', ROLL_RE, normalized, 1, 'EXACT');
  putRegex(facts, 'degree', DEGREE_RE, normalized, 1, 'SUGGESTED');
  putRegex(facts, 'college', COLLEGE_RE, normalized, 1, 'SUGGESTED');

  const gm = GRAD_YEAR_RE.exec(normalized);
  if (gm) {
    const yr = gm[1] || gm[2];
    if (yr) {
      facts.gradYear = {
        value: yr,
        confidence: gm[1] ? 'EXACT' : 'SUGGESTED',
        sourceSnippet: snippetAround(normalized, gm.index, gm.index + gm[0].length),
      };
    }
  }

  const nm = LABELED_NAME_RE.exec(normalized);
  if (nm?.[1]?.trim()) {
    facts.fullName = {
      value: nm[1].trim(),
      confidence: 'EXACT',
      sourceSnippet: snippetAround(normalized, nm.index, nm.index + nm[0].length),
    };
  } else {
    for (let i = 0; i < Math.min(4, lines.length); i++) {
      const line = lines[i].trim();
      if (!line || line.includes('@') || /\d{4,}/.test(line)) continue;
      if (/^[A-Za-z][A-Za-z .'-]{2,45}$/.test(line) && line.split(/\s+/).length <= 4) {
        facts.fullName = { value: line, confidence: 'SUGGESTED', sourceSnippet: line };
        break;
      }
    }
  }

  putRegex(facts, 'address', LABELED_ADDRESS_RE, normalized, 1, 'SUGGESTED');

  const sm = LABELED_SKILLS_RE.exec(normalized);
  if (sm?.[1]?.trim()) {
    facts.skills = {
      value: sm[1].trim(),
      confidence: 'EXACT',
      sourceSnippet: snippetAround(normalized, sm.index, sm.index + sm[0].length),
    };
  } else {
    for (let i = 0; i < lines.length - 1; i++) {
      const header = lines[i].trim().toLowerCase();
      if (header === 'skills' || header === 'technical skills' || header === 'key skills') {
        const next = lines[i + 1].trim();
        if (next) {
          facts.skills = { value: next, confidence: 'SUGGESTED', sourceSnippet: `${lines[i].trim()} → ${next}` };
          break;
        }
      }
    }
  }

  return facts;
}

function resolveFieldKey(label: string): string | null {
  const q = label.toLowerCase();
  const has = (...terms: string[]) => terms.some((t) => q.includes(t));
  if (has('email', 'e-mail', 'mail id', 'gmail')) return 'email';
  if (has('phone', 'mobile', 'contact', 'whatsapp', 'tel', 'cell')) return 'phone';
  if (has('github', 'git hub', 'repo')) return 'github';
  if (has('linkedin', 'linked in')) return 'linkedin';
  if (has('roll', 'register', 'reg no', 'reg.', 'usn', 'student id', 'enrollment', 'enrolment')) return 'rollNo';
  if (has('cgpa', 'gpa', 'sgpa', 'grade', 'marks', 'score')) return 'cgpa';
  if (has('degree', 'program', 'branch', 'course', 'major', 'qualification')) return 'degree';
  if (has('college', 'university', 'institution', 'institute', 'school', 'campus')) return 'college';
  if (has('graduation', 'grad year', 'passing year', 'batch', 'year of pass', 'expected year', 'yop')) return 'gradYear';
  if (has('skill', 'tech stack', 'technologies', 'programming', 'languages known', 'tools')) return 'skills';
  if (has('address', 'residence', 'hometown', 'location', 'city', 'postal')) return 'address';
  if (has('full name', 'your name', 'candidate name', 'student name', 'applicant name', 'name')) return 'fullName';
  return null;
}

export function matchQuestionsInBrowser(
  sourceText: string,
  questions: FormQuestionInput[],
): FormSuggestionItem[] {
  const facts = extractFactsInBrowser(sourceText);
  return questions.map((q, idx) => {
    const id = q.id?.trim() || `q-${idx + 1}`;
    const key = resolveFieldKey(q.label);
    const found = key ? facts[key] : undefined;
    if (!found || !found.value) {
      return {
        id,
        label: q.label,
        entryKey: q.entryKey ?? null,
        value: '',
        confidence: 'MISSING',
        sourceSnippet: '',
        isCheckbox: q.isCheckbox,
        datePart: q.datePart ?? null,
      };
    }
    if (key === 'gradYear' && q.datePart && q.datePart !== 'year') {
      return {
        id,
        label: q.label,
        entryKey: q.entryKey ?? null,
        value: '',
        confidence: 'MISSING',
        sourceSnippet: 'Only graduation year was found',
        isCheckbox: q.isCheckbox,
        datePart: q.datePart,
      };
    }
    return {
      id,
      label: q.label,
      entryKey: q.entryKey ?? null,
      value: found.value,
      confidence: found.confidence,
      sourceSnippet: found.sourceSnippet,
      isCheckbox: q.isCheckbox,
      datePart: q.datePart ?? null,
    };
  });
}
