import { test } from 'node:test';
import assert from 'node:assert/strict';
import { aggregateVirtualAccounts } from '../static/js/finance.js';

const account = (id, fields = {}) => ({
  id, kind: id === 1 ? 'main' : 'copy',
  total: 100, cash: 70, positions: 30, invested: 20,
  profit: 10, unrealized: 10, ...fields,
});

test('adds all separate accounts exactly once', () => {
  const result = aggregateVirtualAccounts(account(1), [account(2)], account(3));
  assert.equal(result.accounts.length, 3);
  assert.equal(result.total, 300);
  assert.equal(result.cash, 210);
  assert.equal(result.positions, 90);
  assert.equal(result.invested, 60);
  assert.equal(result.profit, 30);
  assert.equal(result.unrealized, 30);
});

test('does not count the autopilot if it appears in copy profiles', () => {
  const result = aggregateVirtualAccounts(account(1), [account(2), account(3)], account(3));
  assert.equal(result.accounts.length, 3);
  assert.equal(result.total, 300);
});

test('refuses partial account figures instead of showing invented zeros', () => {
  assert.throws(() => aggregateVirtualAccounts(account(1), [account(2, { invested: null })]), /Неизвестный показатель/);
});

test('handles an uninitialised autopilot account', () => {
  const result = aggregateVirtualAccounts(account(1), [], null);
  assert.equal(result.total, 100);
});
