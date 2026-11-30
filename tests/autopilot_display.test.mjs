import { test } from "node:test";
import assert from "node:assert/strict";
import { copyAvailability, trialBudgetExhausted } from "../static/js/autopilot-display.js";

const player = { risk: { state: "normal", multiplier: .5, trial: true } };
const running = { enabled: true, risk: { buy_paused: false, trial: { remaining: 80 } } };

test("global restrictions override a player's positive copy label and allocation", () => {
  for (const pilot of [{ ...running, enabled: false }, { ...running, risk: { buy_paused: true } },
    { ...running, risk: { trial: { remaining: 0 } } }, { ...running, risk: { trial: { remaining: .5 } } }]) {
    const display = copyAvailability(player, pilot);
    assert.equal(display.blocked, true);
    assert.equal(display.multiplier, 0);
    assert.equal(display.baseMultiplier, .5);
    assert.notEqual(display.label, "Копируется");
    assert.ok(display.reason);
  }
});

test("trial budget availability includes the server minimum and percentage reserve", () => {
  const exhausted = (remaining, minimum_copy = 1) => trialBudgetExhausted({ risk: { trial: { remaining, minimum_copy, pct: 10 } } });
  assert.equal(exhausted(1), true);
  assert.equal(exhausted(1.099), true);
  assert.equal(exhausted(1.1), false);
  assert.equal(exhausted(2.1, 2), true);
  assert.equal(exhausted(2.2, 2), false);
  assert.equal(trialBudgetExhausted({}), false);
});

test("trial exhaustion does not mislabel an established player or erase local risk", () => {
  const pilot = { enabled: true, risk: { trial: { remaining: 0 } } };
  assert.equal(copyAvailability({ risk: { state: "normal", multiplier: 1, trial: false } }, pilot).blocked, false);
  const paused = copyAvailability({ risk: { ...player.risk, state: "paused", multiplier: 0, reason: "Убыток игрока" } }, pilot);
  assert.equal(paused.reason, "Убыток игрока");
  assert.equal(paused.multiplier, 0);
  assert.equal(copyAvailability(player, running).multiplier, .5);
});
