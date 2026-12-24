import assert from 'node:assert/strict';
import test from 'node:test';
import {
  buildPrefilledGoogleFormUrl,
  parseGoogleFormPrefillUrl,
  RECOMMENDED_MAX_URL_LENGTH,
} from './googleFormUrl.ts';

test('parses entry.<id>, repeated checkboxes, and date parts from Google Forms prefill URL', () => {
  const sample =
    'https://docs.google.com/forms/d/e/1FAIpQLScExample/viewform?usp=pp_url' +
    '&entry.101=Full+Name' +
    '&entry.202=Java&entry.202=React' +
    '&entry.303_year=2026&entry.303_month=05&entry.303_day=15';

  const parsed = parseGoogleFormPrefillUrl(sample);
  assert.equal(parsed.valid, true);
  assert.equal(parsed.isGoogleFormsHost, true);
  assert.equal(parsed.entries.length, 5);

  const name = parsed.entries.find((e) => e.entryKey === 'entry.101');
  assert.equal(name.label, 'Full Name');
  assert.equal(name.isCheckbox, false);

  const skills = parsed.entries.find((e) => e.entryKey === 'entry.202');
  assert.equal(skills.isCheckbox, true);
  assert.equal(skills.repeatCount, 2);
  assert.equal(skills.label, 'Java, React (Checkboxes)');

  const year = parsed.entries.find((e) => e.entryKey === 'entry.303_year');
  assert.equal(year.baseKey, 'entry.303');
  assert.equal(year.datePart, 'year');
  assert.equal(year.label, '2026 (Year)');

  const month = parsed.entries.find((e) => e.entryKey === 'entry.303_month');
  assert.equal(month.datePart, 'month');
  const day = parsed.entries.find((e) => e.entryKey === 'entry.303_day');
  assert.equal(day.datePart, 'day');
});

test('builds encoded prefilled URL with repeated checkbox keys and warns over 2000 chars', () => {
  const template =
    'https://docs.google.com/forms/d/e/1FAIpQLScExample/viewform?usp=pp_url&entry.101=x&entry.202=a&entry.202=b';

  const result = buildPrefilledGoogleFormUrl(template, [
    { entryKey: 'entry.101', value: 'Harish Kumar & Co', isCheckbox: false },
    { entryKey: 'entry.202', value: 'Java, Spring Boot, React', isCheckbox: true },
  ]);

  assert.equal(result.filledCount, 2);
  assert.equal(result.exceedsRecommendedLimit, false);
  assert.match(result.url, /usp=pp_url/);
  assert.match(result.url, /entry\.101=Harish%20Kumar%20%26%20Co/);
  assert.match(result.url, /entry\.202=Java&entry\.202=Spring%20Boot&entry\.202=React/);

  const longValue = 'a'.repeat(RECOMMENDED_MAX_URL_LENGTH + 50);
  const longResult = buildPrefilledGoogleFormUrl(template, [
    { entryKey: 'entry.101', value: longValue, isCheckbox: false },
  ]);
  assert.equal(longResult.exceedsRecommendedLimit, true);
  assert.ok(longResult.length > RECOMMENDED_MAX_URL_LENGTH);
});

test('rejects invalid URLs and URLs without entry.<id> params', () => {
  assert.equal(parseGoogleFormPrefillUrl('').valid, false);
  assert.equal(parseGoogleFormPrefillUrl('not a url').valid, false);
  assert.equal(parseGoogleFormPrefillUrl('https://docs.google.com/forms/d/e/abc/viewform').valid, false);
});
