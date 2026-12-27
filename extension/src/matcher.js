(function (root) {
  'use strict';

  const ACCEPT_THRESHOLD = 0.78;
  const REVIEW_THRESHOLD = 0.56;

  // Canonical exact + alias phrases per WorkPilot profile field
  const FIELD_RULES = {
    fullName: {
      exact: ['full name', 'name', 'student name', 'candidate name', 'applicant name', 'your name', 'legal name'],
      aliases: ['first and last name', 'name of student', 'name of candidate', 'name of applicant', 'participant name'],
      tokens: ['name', 'full', 'student', 'candidate', 'applicant', 'legal'],
      negatives: [
        'referral', 'referee', 'reference', 'parent', 'father', 'mother', 'guardian', 'spouse',
        'emergency', 'company', 'organization', 'organisation', 'employer', 'manager', 'mentor',
        'faculty', 'guide', 'professor', 'teacher', 'college', 'university', 'institute', 'school',
        'team', 'project', 'bank', 'nominee', 'friend', 'sibling', 'brother', 'sister', 'boss',
        'user name', 'username', 'handle', 'file name', 'filename', 'event name', 'branch name',
        'course name', 'department name', 'degree name',
      ],
    },
    email: {
      exact: ['email', 'email address', 'email id', 'mail id', 'e mail', 'college email', 'official email', 'personal email'],
      aliases: ['your email', 'student email', 'contact email', 'work email', 'mail address', 'gmail'],
      tokens: ['email', 'mail', 'gmail', 'address'],
      negatives: [
        'referral', 'referee', 'reference', 'parent', 'father', 'mother', 'guardian', 'emergency',
        'manager', 'mentor', 'faculty', 'guide', 'hr', 'company', 'friend', 'alternate', 'secondary',
        'backup', 'nominee', 'other person', 'team lead',
      ],
    },
    phone: {
      exact: ['phone', 'phone number', 'mobile', 'mobile number', 'contact number', 'whatsapp number', 'cell number'],
      aliases: ['tel', 'telephone', 'your phone', 'student mobile', 'whatsapp', 'ph no', 'mob no', 'contact no'],
      tokens: ['phone', 'mobile', 'contact', 'whatsapp', 'number', 'tel', 'cell'],
      negatives: [
        'referral', 'referee', 'reference', 'parent', 'father', 'mother', 'guardian', 'emergency',
        'alternate', 'secondary', 'backup', 'home landline', 'office', 'hr', 'manager', 'friend',
        'nominee', 'family', 'relative', 'other',
      ],
    },
    rollNo: {
      exact: ['roll no', 'roll number', 'register no', 'register number', 'registration number', 'reg no', 'usn', 'student id'],
      aliases: ['enrollment number', 'enrolment number', 'admission number', 'hall ticket', 'college id', 'university id', 'roll id'],
      tokens: ['roll', 'register', 'registration', 'reg', 'usn', 'enrollment', 'student', 'id'],
      negatives: ['tax', 'gst', 'aadhaar', 'aadhar', 'pan', 'passport', 'transaction', 'payment', 'receipt', 'order', 'ticket', 'team', 'national', 'voter', 'driving', 'license', 'application id'],
    },
    college: {
      exact: [
        'college',
        'college name',
        'university',
        'university name',
        'college university',
        'college university name',
        'college or university',
        'institution',
        'institution name',
        'institute',
      ],
      aliases: ['institute name', 'school name', 'campus', 'alma mater', 'name of college', 'name of institution'],
      tokens: ['college', 'university', 'institution', 'institute', 'campus'],
      negatives: ['college email', 'college id', 'college address', 'college code', 'college city', 'college phone', 'college website', 'previous school', 'high school'],
    },
    degree: {
      exact: ['degree', 'course', 'branch', 'program', 'programme', 'major', 'department', 'stream'],
      aliases: ['degree branch', 'course degree', 'field of study', 'specialization', 'specialisation', 'discipline', 'current degree'],
      tokens: ['degree', 'course', 'branch', 'program', 'major', 'department', 'stream', 'specialization'],
      negatives: ['branch name bank', 'bank branch', 'ifsc', 'year', 'certificate', 'upload', 'transcript', 'duration', 'date'],
    },
    gradYear: {
      exact: ['graduation year', 'year of graduation', 'passing year', 'passout year', 'pass out year', 'batch', 'class of'],
      aliases: ['expected graduation', 'batch year', 'graduation', 'year of passing', 'completion year'],
      tokens: ['graduation', 'passing', 'passout', 'batch', 'year', 'class', 'completion'],
      negatives: ['birth', 'dob', 'date of birth', 'experience', 'admission year', 'joining year', 'start year', 'started', '10th', '12th', 'tenth', 'twelfth', 'sslc', 'hsc'],
    },
    cgpa: {
      exact: ['cgpa', 'gpa', 'current cgpa', 'sgpa', 'cumulative gpa', 'cgpa gpa'],
      aliases: ['grade point average', 'overall cgpa', 'aggregate cgpa', 'overall gpa', 'score cgpa'],
      tokens: ['cgpa', 'gpa', 'sgpa', 'cumulative', 'grade', 'average'],
      negatives: ['10th', '12th', 'tenth', 'twelfth', 'school', 'sslc', 'hsc', 'required', 'minimum', 'cutoff', 'expected'],
    },
    github: {
      exact: ['github', 'github url', 'github link', 'github profile', 'github profile url'],
      aliases: ['git hub', 'github handle', 'github account', 'github username'],
      tokens: ['github', 'git', 'profile', 'url', 'link'],
      negatives: ['project repo', 'repository', 'assignment repo', 'solution link', 'pr link', 'commit'],
    },
    linkedin: {
      exact: ['linkedin', 'linkedin url', 'linkedin link', 'linkedin profile', 'linkedin profile url'],
      aliases: ['linked in', 'linkedin account', 'linkedin handle'],
      tokens: ['linkedin', 'profile', 'url', 'link'],
      negatives: ['company linkedin', 'organization linkedin', 'referral', 'manager'],
    },
    portfolio: {
      exact: ['portfolio', 'portfolio url', 'portfolio link', 'personal website', 'website', 'personal site'],
      aliases: ['blog', 'website url', 'demo link', 'personal portfolio', 'my website'],
      tokens: ['portfolio', 'website', 'site', 'url', 'link', 'personal'],
      negatives: ['company website', 'college website', 'university website', 'project demo', 'hosted app', 'deployed'],
    },
    skills: {
      exact: ['skills', 'technical skills', 'key skills', 'skill set', 'skillset', 'technologies', 'tech stack'],
      aliases: ['programming languages', 'core skills', 'tools and technologies', 'primary skills', 'areas of expertise'],
      tokens: ['skills', 'technical', 'technologies', 'stack', 'programming', 'expertise'],
      negatives: ['soft skills', 'hobbies', 'interests', 'languages spoken', 'spoken languages', 'mother tongue', 'rate your'],
    },
    address: {
      exact: ['address', 'home address', 'permanent address', 'residential address', 'current address', 'postal address'],
      aliases: ['full address', 'mailing address', 'residence', 'street address', 'correspondence address'],
      tokens: ['address', 'home', 'permanent', 'residential', 'postal', 'street', 'residence'],
      negatives: ['email', 'mail id', 'ip address', 'mac address', 'wallet', 'college address', 'office address', 'company address', 'work address', 'url', 'web address', 'website', 'github', 'linkedin'],
    },
  };

  function normalizeLabel(raw) {
    if (!raw || typeof raw !== 'string') return '';
    return raw
      .toLowerCase()
      // Remove required markers and trailing punctuation
      .replace(/[*•:;,?!()[\]{}"'`]/g, ' ')
      .replace(/[\/\\|_\-]+/g, ' ')
      // Strip common Google Forms trailing instructions
      .replace(/\b(required|optional|please enter|enter your|type your|provide your|write your|your)\b/g, ' ')
      .replace(/\s+/g, ' ')
      .trim();
  }

  function tokenize(normalized) {
    if (!normalized) return [];
    return normalized
      .split(' ')
      .map((t) => t.trim())
      .filter((t) => t.length >= 2);
  }

  function hasNegativeGuard(rawLower, normalized, negatives) {
    if (!negatives || negatives.length === 0) return null;
    for (const neg of negatives) {
      const negNorm = neg.toLowerCase().trim();
      const pattern = new RegExp(`\\b${negNorm.replace(/[.*+?^${}()|[\]\\]/g, '\\$&')}\\b`, 'i');
      if (pattern.test(rawLower) || pattern.test(normalized)) {
        return negNorm;
      }
    }
    return null;
  }

  function tokenOverlapScore(labelTokens, ruleTokens) {
    if (labelTokens.length === 0 || ruleTokens.length === 0) return 0;
    const ruleSet = new Set(ruleTokens);
    const labelSet = new Set(labelTokens);
    let hits = 0;
    for (const t of labelSet) {
      if (ruleSet.has(t)) hits++;
    }
    if (hits === 0) return 0;
    const jaccard = hits / (labelSet.size + ruleSet.size - hits);
    const recall = hits / labelSet.size;
    return Math.min(0.84, jaccard * 0.45 + recall * 0.45);
  }

  function scoreFieldRule(rawLower, normalized, labelTokens, fieldKey, rule) {
    // 1. Hard negative-match guard
    const blockedBy = hasNegativeGuard(rawLower, normalized, rule.negatives);
    if (blockedBy) {
      return { score: 0, matchType: 'negative_guard', reason: `Skipped due to "${blockedBy}"` };
    }

    // 2. Exact normalized match
    if (rule.exact.includes(normalized)) {
      return { score: 0.99, matchType: 'exact', reason: `Exact match for "${fieldKey}"` };
    }

    // 3. Whole-phrase match inside a slightly longer label (e.g. "student full name here")
    for (const phrase of rule.exact) {
      const re = new RegExp(`\\b${phrase.replace(/[.*+?^${}()|[\]\\]/g, '\\$&')}\\b`, 'i');
      if (re.test(normalized)) {
        // Longer unrelated labels get slightly lower score -> Review tier instead of blind fill
        const extraTokens = Math.max(0, labelTokens.length - tokenize(phrase).length);
        const penalty = Math.min(0.32, extraTokens * 0.08);
        return {
          score: Number(Math.max(0.55, 0.92 - penalty).toFixed(2)),
          matchType: 'exact_phrase',
          reason: `Matched phrase "${phrase}"`,
        };
      }
    }

    // 4. Alias phrase match
    for (const alias of rule.aliases) {
      if (normalized === alias) {
        return { score: 0.92, matchType: 'alias', reason: `Alias match "${alias}"` };
      }
      const re = new RegExp(`\\b${alias.replace(/[.*+?^${}()|[\]\\]/g, '\\$&')}\\b`, 'i');
      if (re.test(normalized)) {
        const extraTokens = Math.max(0, labelTokens.length - tokenize(alias).length);
        const penalty = Math.min(0.28, extraTokens * 0.07);
        return {
          score: Number(Math.max(0.52, 0.85 - penalty).toFixed(2)),
          matchType: 'alias_phrase',
          reason: `Matched alias "${alias}"`,
        };
      }
    }

    // 5. Token similarity (only surfaces as Review unless very strong)
    const tokenScore = tokenOverlapScore(labelTokens, rule.tokens);
    if (tokenScore >= REVIEW_THRESHOLD) {
      return {
        score: Number(Math.min(0.72, tokenScore).toFixed(2)),
        matchType: 'token',
        reason: 'Partial keyword match — review before filling',
      };
    }

    return { score: 0, matchType: 'none', reason: 'No confident match' };
  }

  /**
   * Matches a Google Form question label against the user's local profile.
   * Returns { key, value, confidence, matchType, tier: 'accept'|'review'|'skip', reason }.
   */
  function matchLabelToProfile(rawLabel, profile) {
    if (!rawLabel || typeof rawLabel !== 'string' || !profile || typeof profile !== 'object') {
      return { key: null, value: '', confidence: 0, matchType: 'none', tier: 'skip', reason: 'Missing input' };
    }

    const rawLower = rawLabel.toLowerCase();
    const normalized = normalizeLabel(rawLabel);
    if (!normalized) {
      return { key: null, value: '', confidence: 0, matchType: 'none', tier: 'skip', reason: 'Empty label' };
    }

    const labelTokens = tokenize(normalized);
    const candidates = [];

    for (const [key, rule] of Object.entries(FIELD_RULES)) {
      const value = profile[key];
      if (!value || typeof value !== 'string' || !value.trim()) continue;
      const scored = scoreFieldRule(rawLower, normalized, labelTokens, key, rule);
      if (scored.score > 0) {
        candidates.push({ key, value: value.trim(), ...scored });
      }
    }

    if (candidates.length === 0) {
      return { key: null, value: '', confidence: 0, matchType: 'none', tier: 'skip', reason: 'No matching profile field' };
    }

    candidates.sort((a, b) => b.score - a.score);
    const best = candidates[0];
    const runnerUp = candidates[1];

    // Collision guard: if two different profile fields score nearly equally, downgrade to 'review'
    if (runnerUp && best.score - runnerUp.score < 0.08 && best.score >= REVIEW_THRESHOLD) {
      return {
        key: best.key,
        value: best.value,
        confidence: best.score,
        matchType: best.matchType,
        tier: 'review',
        reason: `Ambiguous between "${best.key}" and "${runnerUp.key}" — review before filling`,
      };
    }

    const tier =
      best.score >= ACCEPT_THRESHOLD
        ? 'accept'
        : best.score >= REVIEW_THRESHOLD
          ? 'review'
          : 'skip';

    return {
      key: best.key,
      value: best.value,
      confidence: best.score,
      matchType: best.matchType,
      tier,
      reason: best.reason,
    };
  }

  /**
   * Matches an option value strictly (case-insensitive exact trimmed equality only).
   * Never guesses partial/fuzzy radio/checkbox/dropdown selections.
   */
  function findExactOptionMatch(targetValue, optionLabels) {
    if (!targetValue || !Array.isArray(optionLabels)) return -1;
    const normTarget = targetValue.trim().toLowerCase();
    if (!normTarget) return -1;
    return optionLabels.findIndex((label) => String(label || '').trim().toLowerCase() === normTarget);
  }

  /**
   * Matches a Google Form question label against a reviewed per-form answer plan
   * sent directly from WorkPilot Form Agent (covers custom questions too!).
   */
  function matchLabelToFormPlan(rawLabel, formPlan) {
    if (!rawLabel || typeof rawLabel !== 'string' || !formPlan || !Array.isArray(formPlan.answers)) {
      return { key: null, value: '', confidence: 0, matchType: 'none', tier: 'skip', reason: 'No form plan' };
    }

    const normalized = normalizeLabel(rawLabel);
    if (!normalized) {
      return { key: null, value: '', confidence: 0, matchType: 'none', tier: 'skip', reason: 'Empty label' };
    }
    const qTokens = tokenize(normalized);
    let best = null;

    for (const ans of formPlan.answers) {
      if (!ans || !ans.label || !ans.value) continue;
      const aNorm = normalizeLabel(ans.label);
      if (!aNorm) continue;

      if (aNorm === normalized) {
        return {
          key: ans.entryKey || 'plan',
          value: String(ans.value).trim(),
          confidence: 0.99,
          matchType: 'form_plan_exact',
          tier: 'accept',
          reason: 'From WorkPilot Form Agent',
        };
      }

      const aTokens = tokenize(aNorm);
      const overlap = tokenOverlapScore(qTokens, aTokens);
      if (overlap > 0 && (!best || overlap > best.score)) {
        best = {
          score: Number(overlap.toFixed(2)),
          key: ans.entryKey || 'plan',
          value: String(ans.value).trim(),
        };
      }
    }

    if (best && best.score >= ACCEPT_THRESHOLD) {
      return {
        key: best.key,
        value: best.value,
        confidence: best.score,
        matchType: 'form_plan_phrase',
        tier: 'accept',
        reason: 'Matched WorkPilot Form Agent answer',
      };
    }

    if (best && best.score >= REVIEW_THRESHOLD) {
      return {
        key: best.key,
        value: best.value,
        confidence: best.score,
        matchType: 'form_plan_partial',
        tier: 'review',
        reason: 'Close match from WorkPilot — review first',
      };
    }

    return { key: null, value: '', confidence: 0, matchType: 'none', tier: 'skip', reason: 'Not in form plan' };
  }

  const api = {
    ACCEPT_THRESHOLD,
    REVIEW_THRESHOLD,
    FIELD_RULES,
    normalizeLabel,
    matchLabelToProfile,
    matchLabelToFormPlan,
    findExactOptionMatch,
  };

  root.WPAssistMatcher = api;
  if (typeof module !== 'undefined' && module.exports) {
    module.exports = api;
  }
})(typeof globalThis !== 'undefined' ? globalThis : window);
