import assert from 'node:assert/strict';
import { createRequire } from 'node:module';
import test from 'node:test';

const require = createRequire(import.meta.url);
const schema = require('../src/schema.js');
const matcher = require('../src/matcher.js');
const bridge = require('../src/bridge.js');

const SAMPLE_PROFILE = {
  fullName: 'Harish Kumar',
  email: 'harish.kumar@college.edu',
  phone: '+91 98765 43210',
  rollNo: '22CS1045',
  college: 'Anna University College of Engineering',
  degree: 'B.Tech Computer Science',
  gradYear: '2026',
  cgpa: '8.92',
  github: 'https://github.com/harish2706',
  linkedin: 'https://linkedin.com/in/harish-kumar',
  skills: 'Java, Spring Boot, React, TypeScript, PostgreSQL',
  address: '14 Gandhi Nagar, Chennai',
};

test('matches core profile labels and aliases accurately', () => {
  const cases = [
    ['Full Name *', 'fullName', 'accept'],
    ['Student Name', 'fullName', 'accept'],
    ['Email Address', 'email', 'accept'],
    ['Mail ID', 'email', 'accept'],
    ['Mobile Number', 'phone', 'accept'],
    ['WhatsApp Number', 'phone', 'accept'],
    ['College / University Name', 'college', 'accept'],
    ['Degree / Branch', 'degree', 'accept'],
    ['Graduation Year', 'gradYear', 'accept'],
    ['Passout Year', 'gradYear', 'accept'],
    ['Current CGPA', 'cgpa', 'accept'],
    ['GitHub Profile URL', 'github', 'accept'],
    ['LinkedIn Link', 'linkedin', 'accept'],
    ['Technical Skills', 'skills', 'accept'],
    ['Register Number', 'rollNo', 'accept'],
    ['Home Address', 'address', 'accept'],
  ];

  for (const [label, expectedKey, expectedTier] of cases) {
    const res = matcher.matchLabelToProfile(label, SAMPLE_PROFILE);
    assert.equal(res.key, expectedKey, `Expected "${label}" -> ${expectedKey}, got ${res.key} (${res.reason})`);
    assert.equal(res.tier, expectedTier, `Expected tier ${expectedTier} for "${label}", got ${res.tier} (${res.confidence})`);
    assert.equal(res.value, SAMPLE_PROFILE[expectedKey]);
  }
});

test('blocks negative-match collisions (Referral, Parent, Company, Reference)', () => {
  const negatives = [
    'Referral Name',
    "Father's Name",
    'Mother Name',
    'Company Name',
    'Emergency Contact Phone',
    'Reference Email',
    'Alternate Email',
    'Friend Phone Number',
    '10th Percentage / CGPA',
    'Project Repository GitHub Link',
    'Office Address',
  ];

  for (const label of negatives) {
    const res = matcher.matchLabelToProfile(label, SAMPLE_PROFILE);
    assert.equal(res.tier, 'skip', `Negative guard failed for "${label}" -> matched ${res.key} (${res.confidence}, ${res.reason})`);
  }
});

test('uses strict exact equality for non-text option matching', () => {
  assert.equal(matcher.findExactOptionMatch('B.Tech Computer Science', ['BCA', 'b.tech computer science', 'MBA']), 1);
  assert.equal(matcher.findExactOptionMatch('2026', ['2025', '2026', '2027']), 1);
  assert.equal(matcher.findExactOptionMatch('B.Tech', ['B.Tech Computer Science', 'M.Tech']), -1);
});

test('validates profile schema, strips unknown keys, rejects malformed & oversized JSON', () => {
  const ok = schema.validateProfile({
    ...SAMPLE_PROFILE,
    unexpectedHackerField: 'drop-me',
  });
  assert.equal(ok.valid, true);
  assert.equal('unexpectedHackerField' in ok.profile, false);
  assert.ok(ok.warnings.some((w) => w.includes('unexpectedHackerField')));

  // Accepts envelope format from exportProfileEnvelope
  const exported = schema.exportProfileEnvelope(SAMPLE_PROFILE);
  const reimported = schema.validateProfile(exported);
  assert.equal(reimported.valid, true);
  assert.equal(reimported.profile.fullName, 'Harish Kumar');

  // Rejects malformed JSON
  assert.equal(schema.validateProfile('{bad json').valid, false);
  assert.equal(schema.validateProfile('[]').valid, false);
  assert.equal(schema.validateProfile('').valid, false);

  // Rejects oversized payload (> 32 KB)
  const huge = JSON.stringify({ skills: 'x'.repeat(schema.MAX_PROFILE_BYTES + 100) });
  const hugeRes = schema.validateProfile(huge);
  assert.equal(hugeRes.valid, false);
  assert.match(hugeRes.errors[0], /safety limit/i);

  // Rejects non-http URL scheme
  const badUrl = schema.validateProfile({ github: 'javascript:alert(1)' });
  assert.equal(badUrl.valid, false);
});

test('enforces strict bridge origin allowlist and user-gesture handoff', () => {
  // Allowed origins
  assert.equal(bridge.isAllowedOrigin('https://workpilotwp.in'), true);
  assert.equal(bridge.isAllowedOrigin('https://www.workpilotwp.in'), true);
  assert.equal(bridge.isAllowedOrigin('http://localhost:5173'), true);
  assert.equal(bridge.isAllowedOrigin('http://127.0.0.1:4173'), true);

  // Rejected origins
  assert.equal(bridge.isAllowedOrigin('http://workpilotwp.in'), false);
  assert.equal(bridge.isAllowedOrigin('https://workpilotwp.in.evil.com'), false);
  assert.equal(bridge.isAllowedOrigin('https://evil.com'), false);
  assert.equal(bridge.isAllowedOrigin('javascript:alert(1)'), false);
  assert.equal(bridge.isAllowedOrigin(''), false);

  // Handoff envelope requires userGesture: true
  const noGesture = bridge.validateBridgeEnvelope(
    'https://workpilotwp.in',
    { type: bridge.BRIDGE_MESSAGE_TYPE, userGesture: false, payload: SAMPLE_PROFILE },
    schema,
  );
  assert.equal(noGesture.ok, false);
  assert.match(noGesture.error, /gesture/i);

  // Valid handoff
  const valid = bridge.validateBridgeEnvelope(
    'http://localhost:5173',
    { type: bridge.BRIDGE_MESSAGE_TYPE, userGesture: true, payload: SAMPLE_PROFILE },
    schema,
  );
  assert.equal(valid.ok, true);
  assert.equal(valid.profile.email, 'harish.kumar@college.edu');
});

test('validates per-form answer plans and matches custom Google Form questions', () => {
  const planPayload = {
    formId: '1FAIpQLSf9_k8rIjuwS_Cg6ISasTKZyvvS7urguyIkFxcbfZ6DJUjYDw',
    formUrl: 'https://docs.google.com/forms/d/e/1FAIpQLSf9_k8rIjuwS_Cg6ISasTKZyvvS7urguyIkFxcbfZ6DJUjYDw/viewform',
    title: 'Hostel & Transport Registration',
    answers: [
      { label: 'Residential Status', value: 'Hosteller', entryKey: 'entry.123456' },
      { label: 'Transportation', value: 'College Bus', entryKey: 'entry.999999' },
      { label: 'Gender', value: 'Male', entryKey: null },
      { label: 'Empty Question', value: '   ', entryKey: null },
    ],
  };

  const checked = schema.validateFormPlan(planPayload);
  assert.equal(checked.valid, true);
  assert.equal(checked.plan.answers.length, 3); // empty stripped

  // Rejects bad formId
  assert.equal(schema.validateFormPlan({ formId: 'bad id!', answers: [{ label: 'Name', value: 'A' }] }).valid, false);

  // Matches custom questions from WorkPilot Form Agent
  const res = matcher.matchLabelToFormPlan('Residential Status *', checked.plan);
  assert.equal(res.tier, 'accept');
  assert.equal(res.value, 'Hosteller');

  const trans = matcher.matchLabelToFormPlan('Transportation', checked.plan);
  assert.equal(trans.tier, 'accept');
  assert.equal(trans.value, 'College Bus');

  // Bridge enforces userGesture + allowlist on form plan handoff
  const okEnvelope = bridge.validateFormPlanEnvelope(
    'https://workpilotwp.in',
    { type: bridge.FORM_PLAN_MESSAGE_TYPE, userGesture: true, payload: planPayload },
    schema,
  );
  assert.equal(okEnvelope.ok, true);
  assert.equal(okEnvelope.plan.formId, planPayload.formId);

  const blocked = bridge.validateFormPlanEnvelope(
    'https://evil.example',
    { type: bridge.FORM_PLAN_MESSAGE_TYPE, userGesture: true, payload: planPayload },
    schema,
  );
  assert.equal(blocked.ok, false);
});
