import { test } from 'node:test';
import assert from 'node:assert/strict';
import { SETTING_RANGES, SETTING_GUIDES, INTEGER_SETTINGS, PRIMARY_SETTINGS,
  normalizeSearch, readSettingValue, settingApplies, settingChanges, settingPreview, validateSettingDraft,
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

const POLICY_GROUPS = [['Политика', [
  ['history_window', 'Окно', 'select'], ['history_min_events', 'События', ''],
  ['retention_mode', 'Удержание', 'select'], ['max_portfolio_drawdown_pct', 'Просадка', '%'],
  ['profit_giveback_pct', 'Возврат прибыли', '%'], ['trial_budget_pct', 'Испытание', '%'],
  ['preferred_horizon_days', 'Срок', ''], ['reduction_pct', 'Уменьшение', '%'],
]]];
const policy = { history_window: 'auto', history_min_events: 15, retention_mode: 'profit',
  max_portfolio_drawdown_pct: 10, profit_giveback_pct: 30, trial_budget_pct: 10,
  preferred_horizon_days: 30, reduction_pct: 50 };

test('all policy choices validate and unsupported history windows are rejected', () => {
  for (const history_window of ['auto', '7', '30', '90', '180']) {
    assert.deepEqual(validateSettingDraft(POLICY_GROUPS, { ...policy, history_window }), {});
  }
  assert.match(validateSettingDraft(POLICY_GROUPS, { ...policy, history_window: '365' }).history_window, /доступный/);
  assert.match(validateSettingDraft(POLICY_GROUPS, { ...policy, retention_mode: 'ignore_risk' }).retention_mode, /доступный/);
});

test('evidence and financial policy cannot save out-of-range or fractional event counts', () => {
  assert.match(validateSettingDraft(POLICY_GROUPS, { ...policy, history_min_events: 4 }).history_min_events, /Допустимо/);
  assert.match(validateSettingDraft(POLICY_GROUPS, { ...policy, history_min_events: 15.5 }).history_min_events, /целое/);
  assert.match(validateSettingDraft(POLICY_GROUPS, { ...policy, trial_budget_pct: 60 }).trial_budget_pct, /Допустимо/);
  assert.match(validateSettingDraft(POLICY_GROUPS, { ...policy, max_portfolio_drawdown_pct: 0 }).max_portfolio_drawdown_pct, /Допустимо/);
  assert.deepEqual(validateSettingDraft(POLICY_GROUPS, { ...policy, trial_budget_pct: 0 }), {});
});

test('profit policy disables legacy win-count exclusions but leaves risk available', () => {
  for (const key of ['loss_streak', 'recent_min_wr']) {
    assert.equal(settingApplies(key, policy), false);
    assert.equal(settingApplies(key, { ...policy, retention_mode: 'legacy' }), true);
  }
  assert.equal(settingApplies('max_portfolio_drawdown_pct', policy), true);
  assert.equal(settingApplies('max_portfolio_drawdown_pct', { ...policy, retention_mode: 'legacy' }), true);
  assert.equal(settingApplies('profit_giveback_pct', policy), true);
  for (const key of ['profit_giveback_pct', 'profit_activation_pct', 'profit_floor_usd', 'reduction_pct', 'trial_budget_pct', 'preferred_horizon_days']) {
    assert.equal(settingApplies(key, { ...policy, retention_mode: 'legacy' }), true);
  }
});

test('trial preview is one shared budget and reductions are applied to a new copy', () => {
  const result = settingPreview({ ...policy, active_count: 8, copy_pct: 10, event_cap_pct: 20 }, { total: 1000 }, 125, 8);
  assert.equal(result.trialBudget, 100);
  assert.equal(result.nextCopyAmount, 12.5);
  assert.equal(result.reducedCopyAmount, 6.25);
  const changed = settingPreview({ ...policy, active_count: 12, copy_pct: 10, event_cap_pct: 20 }, { total: 1000 }, 125, 8);
  assert.equal(changed.trialBudget, 100);
  assert.equal(changed.reducedCopyAmount, null);
});

test('saving a history window preserves the risk policy and all other settings', () => {
  assert.deepEqual(settingChanges(POLICY_GROUPS, policy, { ...policy, history_window: '7' }), { history_window: '7' });
  for (const key of ['history_window', 'history_min_events', 'profit_giveback_pct', 'trial_budget_pct', 'max_portfolio_drawdown_pct']) {
    assert.ok(PRIMARY_SETTINGS.has(key));
    assert.ok(SETTING_GUIDES[key]);
  }
});
