import { test } from 'node:test';
import assert from 'node:assert/strict';
import { SETTING_RANGES, SETTING_GUIDES, INTEGER_SETTINGS, PRIMARY_SETTINGS,
  normalizeSearch, readSettingValue, settingChanges, settingPreview, validateSettingDraft,
  maxPriceForPayout } from '../static/js/autopilot-settings-model.js';

const GROUPS = [["Состав", [
  ['active_count', 'Игроков', '', 1], ['copy_pct', 'Размер копии', '%', 1],
  ['min_payout', 'Выплата', 'x', .1], ['price_min', 'Цена', '$', .01],
  ['rotation', 'Ротация', 'bool'], ['selection', 'Отбор', 'select'],
]]];
const valid = { active_count: 8, copy_pct: 10, min_payout: 1.5, price_min: .02,
  rotation: true, selection: 'skill' };

test('range and main views contain the important money controls', () => {
  for (const key of ['active_count','copy_pct','event_cap_pct','min_payout','max_days_to_end']) {
    assert.ok(SETTING_RANGES[key]);
    assert.ok(PRIMARY_SETTINGS.has(key));
    assert.ok(SETTING_GUIDES[key]);
  }
  assert.ok(INTEGER_SETTINGS.has('active_count'));
  assert.ok(!INTEGER_SETTINGS.has('copy_pct'));
});

test('search handles Russian case and ё', () => {
  assert.equal(normalizeSearch('  РЕШЁННЫЕ  '), 'решенные');
  assert.equal(normalizeSearch(null), '');
});

test('blank input is invalid, rather than silently becoming zero', () => {
  assert.ok(Number.isNaN(readSettingValue({ value: '' }, '')));
  assert.equal(readSettingValue({ value: ' 0,025 ' }, '$'), .025);
  assert.equal(readSettingValue({ checked: false }, 'bool'), false);
});

test('submit only changes, preserving other fields', () => {
  assert.deepEqual(settingChanges(GROUPS, valid, { ...valid }), {});
  assert.deepEqual(settingChanges(GROUPS, valid, { ...valid, copy_pct: 15 }), { copy_pct: 15 });
  assert.deepEqual(settingChanges(GROUPS, valid, { ...valid, rotation: false }), { rotation: false });
});

test('reject invalid number, non-integer count and out-of-range value', () => {
  assert.match(validateSettingDraft(GROUPS, { ...valid, copy_pct: NaN }).copy_pct, /Введите число/);
  assert.match(validateSettingDraft(GROUPS, { ...valid, active_count: 8.5 }).active_count, /целое/);
  assert.match(validateSettingDraft(GROUPS, { ...valid, copy_pct: 90 }).copy_pct, /Допустимо/);
});

test('reject impossible price and payout combination before calling API', () => {
  assert.deepEqual(validateSettingDraft(GROUPS, valid), {});
  const invalid = validateSettingDraft(GROUPS, { ...valid, min_payout: 8, price_min: .5 });
  assert.match(invalid.price_min, /Минимальная цена/);
  assert.ok(maxPriceForPayout(8) < .5);
});

test('preview never invents a share after roster size changes', () => {
  const before = settingPreview({ active_count: 8, copy_pct: 10, event_cap_pct: 10 }, { total: 1000 }, 250, 8);
  assert.equal(before.nextCopyAmount, 25);
  assert.equal(before.maxEventCost, 100);
  const after = settingPreview({ active_count: 12, copy_pct: 10, event_cap_pct: 20 }, { total: 1000 }, 250, 8);
  assert.equal(after.nextCopyAmount, null);
  assert.equal(after.needsShareRecalculation, true);
  assert.equal(after.maxEventCost, 200);
});
