"""Profit retention, observed high-water marks, trial exposure and episode ownership."""

import json
import time
import unittest
from unittest.mock import patch

from kontur import autopilot, autopilot_policy as policy, copytrade, packs, scout, trading
from kontur import db as store
from kontur import state as svc
from kontur import polymarket as pm
from test_autopilot import NOW, bets_events, wallet
from test_trading import Base, COND, YES, book


def stats(pnl, events=20, **extra):
    return {"pnl": pnl, "completed_events": events, "valuation_complete": True, **extra}


class ProfitPolicyMathTests(unittest.TestCase):
    def player(self, old, pnl, events=20, now=1, **kw):
        return policy.player(old, lifetime=stats(pnl, events), episode=stats(pnl, events), baseline=100,
                             copy_trade_id=1, settings=autopilot.SETTINGS, now=now, **kw)

    def test_profit_giveback_stages_do_not_advance_on_timer(self):
        state = self.player(None, 100)
        state = self.player(state, 90, now=2)
        self.assertEqual(state["state"], "watch")
        repeated = self.player(state, 90, now=3600)
        self.assertEqual(repeated, state)
        state = self.player(state, 80, now=3)
        self.assertEqual((state["state"], state["multiplier"]), ("reduced", 0.5))
        state = self.player(state, 70, now=4)
        self.assertEqual((state["state"], state["multiplier"]), ("paused", 0))
        self.assertTrue(state["pause_latched"])
        self.assertEqual(self.player(state, 110, events=21, now=5)["state"], "paused")

    def test_small_profit_is_not_a_protection_peak(self):
        state = self.player(None, 4)
        state = self.player(state, 0, now=2)
        self.assertFalse(state["profit_protected"])
        self.assertEqual(state["state"], "normal")

    def test_recovery_requires_new_completed_events(self):
        state = self.player(self.player(None, 100), 80, now=2)
        state = self.player(state, 100, now=3)
        self.assertEqual(state["state"], "reduced")
        state = self.player(state, 101, events=21, now=4)
        self.assertEqual(state["state"], "normal")

    def test_cash_flows_do_not_hide_drawdown_or_release_pause(self):
        state = policy.portfolio(None, equity=1000, net_flows=1000, limit_pct=10, now=1)
        state = policy.portfolio(state, equity=1100, net_flows=1000, limit_pct=10, now=2)
        before = state["high_water"]
        state = policy.portfolio(state, equity=2100, net_flows=2000, limit_pct=10, now=3)
        self.assertEqual((state["high_water"], state["drawdown_pct"]), (before, 0))
        state = policy.portfolio(state, equity=1600, net_flows=1500, limit_pct=10, now=4)
        self.assertEqual(state["drawdown_pct"], 0)
        state = policy.portfolio(state, equity=1490, net_flows=1500, limit_pct=10, now=5)
        self.assertTrue(state["buy_paused"])
        self.assertEqual(state["drawdown_pct"], 10)
        state = policy.portfolio(state, equity=11490, net_flows=11500, limit_pct=10, now=6)
        self.assertTrue(state["buy_paused"])
        self.assertEqual(state["drawdown_pct"], 10)

    def test_data_pause_does_not_invent_loss_or_latch(self):
        state = policy.portfolio(None, equity=1000, net_flows=1000, limit_pct=10, now=1)
        state = policy.portfolio(state, equity=0, net_flows=1000, limit_pct=10, now=2, valuation_complete=False)
        self.assertTrue(state["data_paused"])
        self.assertFalse(state["drawdown_latched"])
        self.assertEqual(state["drawdown_pct"], 0)
        state = policy.portfolio(state, equity=1000, net_flows=1000, limit_pct=10, now=3)
        self.assertFalse(state["buy_paused"])

    def test_first_unvalued_snapshot_cannot_create_a_historical_peak(self):
        state = policy.portfolio(None, equity=1000, net_flows=1000, limit_pct=10, now=1, valuation_complete=False)
        self.assertFalse(state["initialized"])
        self.assertEqual(state["high_water"], 0)
        state = policy.portfolio(state, equity=850, net_flows=1000, limit_pct=10, now=2)
        self.assertEqual((state["baseline_equity"], state["high_water"], state["drawdown_pct"]), (850, 850, 0))
        self.assertFalse(state["buy_paused"])

    def test_missing_quote_does_not_erase_previous_reduction(self):
        state = self.player(self.player(None, 100), 80, now=2)
        state = policy.player(state, lifetime=stats(80, valuation_complete=False), episode=stats(80), baseline=100,
                              copy_trade_id=1, settings=autopilot.SETTINGS, now=3)
        self.assertEqual(state["financial_state"], "reduced")
        state = self.player(state, 100, now=4)
        self.assertEqual(state["state"], "reduced")
        self.assertFalse(state["data_paused"])
        self.assertEqual(self.player(state, 100, events=21, now=5)["state"], "normal")


class ProfitPolicyTests(Base):
    def setUp(self):
        super().setUp()
        self.now = NOW
        self.clock = patch.object(time, "time", side_effect=lambda: self.now)
        self.trades = patch.object(pm, "trades_page", return_value={"rows": [], "next": None})
        self.positions = patch.object(pm, "positions_page", return_value={"rows": [], "next": None})
        for mock in (self.clock, self.trades, self.positions):
            mock.start()
        autopilot.update_settings(self.db, self.uid, {"active_count": 5, "bench_size": 0, "rotation": False,
                                                      "history_window": "180", "min_recent": 0,
                                                      "copy_mode": "market", "event_cap_pct": 50,
                                                      "size_by_leader": False, "max_bet_pct": 10})
        autopilot.enable(self.db, self.uid, True, budget=500)
        self.aid = autopilot.account_id(self.db, self.uid)
        self.w = wallet(9001)
        self.add_player(self.w)
        autopilot.check_risk(self.db, self.uid)

    def tearDown(self):
        for mock in (self.positions, self.trades, self.clock):
            mock.stop()
        super().tearDown()

    def add_player(self, address, name="player"):
        bets = bets_events(80, 0.3, 40)
        m = scout.profile_metrics(bets, now=self.now)
        m["slip_measured"] = 0.005
        # Per-window measurements accompany the profile in production.
        for window in m["windows"].values():
            window["slip_measured"] = 0.005
        self.db.execute("""INSERT OR REPLACE INTO scout_wallets(wallet,name,image,sources,added,profiled,kind,facts,metrics,score)
                           VALUES(?,?,'','[]',?,?,'directional','{}',?,80)""",
                        (address, name, self.now, self.now, json.dumps(m)))
        packs.save(self.db, address, bets)
        autopilot._promote(self.db, self.uid, self.aid, address, "bootstrap", "Начало испытания", early=True)
        return store.one(self.db.execute("SELECT * FROM copy_trades WHERE account_id=? AND leader=? ORDER BY id DESC LIMIT 1",
                                         (self.aid, address)))

    def ct(self, address=None):
        return store.one(self.db.execute("SELECT * FROM copy_trades WHERE account_id=? AND leader=? ORDER BY id DESC LIMIT 1",
                                         (self.aid, address or self.w)))

    def result(self, pnl, *, ct=None, event=None, cost=1000):
        ct = ct or self.ct()
        index = self.db.execute("SELECT COUNT(*) FROM ap_bets").fetchone()[0]
        token = f"fixture-{index}"
        self.db.execute("""INSERT INTO ap_bets(user_id,account_id,wallet,copy_trade_id,token_id,condition_id,event_slug,
                           opened,shares,bought,cost,proceeds,status,closed,pnl)
                           VALUES(?,?,?,?,?,?,?,?,0,2000,?,?,'closed',?,?)""",
                        (self.uid, self.aid, ct["leader"], ct["id"], token, token, event or token,
                         self.now, cost, cost + pnl, self.now, pnl))
        self.db.execute("UPDATE accounts SET balance=balance+? WHERE id=?", (pnl, self.aid))

    def risk(self, address=None):
        return policy.load(self.db, autopilot._player_key(self.uid, address or self.w))

    def buy(self, ct=None, info=None):
        ct = ct or self.ct()
        info = info or trading.market_info(COND, YES)
        return autopilot.copy_buy(self.db, self.uid, ct,
                                  {"side": "BUY", "price": 0.4, "size": 1000, "title": "Rain", "event_slug": "rain"}, info)

    def ready_bench(self):
        ct = self.add_player(wallet(9010))
        self.db.execute("UPDATE copy_trades SET mode='exit' WHERE id=?", (ct["id"],))
        self.db.execute("UPDATE ap_players SET state='bench',bench_since=?,active_since=NULL WHERE user_id=? AND wallet=?",
                        (self.now - 20 * 86400, self.uid, ct["leader"]))
        return ct["leader"]

    @staticmethod
    def probation_ready(*args):
        return {"days": 20, "need_days": 14, "need_bets": 5, "need_events": 15,
                "ready": True, "early_ok": True, "fail": None, "shadow": {"new": 20, "completed_events": 20}}

    def test_hi774c_4455_profit_and_50_percent_wins_survives_small_losses(self):
        self.db.execute("UPDATE scout_wallets SET name='hi774c' WHERE wallet=?", (self.w,))
        for _ in range(5):
            self.result(892)
            self.result(-1, cost=100)
        autopilot.check_risk(self.db, self.uid)
        self.assertEqual(autopilot.copy_stats(self.db, self.uid, self.w)["pnl"], 4455)
        self.assertEqual(autopilot.copy_stats(self.db, self.uid, self.w)["wr"], 0.5)
        for _ in range(6):
            self.result(-2, cost=100)
        autopilot.review(self.db, self.uid)
        row = store.one(self.db.execute("SELECT * FROM ap_players WHERE wallet=? AND user_id=?", (self.w, self.uid)))
        self.assertEqual(row["state"], "active")
        self.assertFalse(row["frozen"])
        self.assertEqual(self.risk()["state"], "normal")
        card = autopilot.overview(self.db, self.uid)["players"]["active"][0]
        self.assertEqual(card["copies_lifetime"]["pnl"], 4443)
        self.assertEqual(card["copies_episode"]["pnl"], 4443)

    def test_mrworldwide_positive_lifetime_is_not_erased_by_new_episode(self):
        self.result(200)
        autopilot.check_risk(self.db, self.uid)
        old = store.one(self.db.execute("SELECT * FROM ap_players WHERE user_id=? AND wallet=?", (self.uid, self.w)))
        autopilot._retire(self.db, self.uid, old, "retire", "Смена эпизода", autopilot.settings(self.db, self.uid))
        self.now += 1
        autopilot._promote(self.db, self.uid, self.aid, self.w, "promote", "Новый эпизод")
        self.result(-2)
        autopilot.review(self.db, self.uid)
        card = autopilot.overview(self.db, self.uid)["players"]["active"][0]
        self.assertEqual((card["copies_lifetime"]["pnl"], card["copies_episode"]["pnl"]), (198, -2))
        self.assertNotEqual(card["risk"]["state"], "paused")

    def test_profitable_players_cannot_be_rotated_for_score_alone(self):
        autopilot.update_settings(self.db, self.uid, {"active_count": 3, "rotation": True, "rotation_margin": 5})
        active = [self.ct(), self.add_player(wallet(9002)), self.add_player(wallet(9003))]
        for ct in active:
            self.result(10, ct=ct)
        candidate = self.ready_bench()
        self.db.execute("UPDATE ap_players SET active_since=? WHERE user_id=? AND state='active'", (self.now - 30 * 86400, self.uid))
        original = autopilot._verdict

        def stronger(db, address, s, relaxed=False):
            cand, verdict = original(db, address, s, relaxed)
            return cand, {**verdict, "score": 100 if address == candidate else 0}

        with patch.object(autopilot.evaluation, "_probation", side_effect=self.probation_ready), patch.object(autopilot.evaluation, "_verdict", side_effect=stronger):
            autopilot.review(self.db, self.uid)
        selected = {r[0] for r in self.db.execute("SELECT wallet FROM ap_players WHERE user_id=? AND state='active'", (self.uid,))}
        self.assertEqual(selected, {ct["leader"] for ct in active})
        self.assertEqual(self.db.execute("SELECT COUNT(*) FROM ap_log WHERE kind='rotate'").fetchone()[0], 0)

    def test_financial_pause_can_be_replaced_by_fully_tested_successor(self):
        autopilot.update_settings(self.db, self.uid, {"active_count": 3})
        self.add_player(wallet(9002))
        self.add_player(wallet(9003))
        candidate = self.ready_bench()
        for _ in range(3):
            self.result(-12)
        with patch.object(autopilot.evaluation, "_probation", side_effect=self.probation_ready):
            autopilot.review(self.db, self.uid)
        self.assertEqual(self.db.execute("SELECT state FROM ap_players WHERE user_id=? AND wallet=?", (self.uid, self.w)).fetchone()[0], "retired")
        self.assertEqual(self.db.execute("SELECT state FROM ap_players WHERE user_id=? AND wallet=?", (self.uid, candidate)).fetchone()[0], "active")

    def test_kaxel_loss_pauses_before_five_closes_despite_pin_and_quota(self):
        autopilot.action(self.db, self.uid, self.w, "pin")
        for _ in range(3):
            autopilot.log(self.db, self.uid, "replace", wallet(9999), "Лимит замен израсходован")
        self.result(-35)
        autopilot.review(self.db, self.uid)
        self.assertEqual(autopilot.copy_stats(self.db, self.uid, self.w)["closed"], 1)
        self.assertEqual(self.risk()["state"], "paused")
        self.assertIsNotNone(autopilot.buy_guard(self.db, self.uid, self.ct()["id"]))
        self.assertEqual(self.db.execute("SELECT state FROM ap_players WHERE wallet=?", (self.w,)).fetchone()[0], "active")
        self.assertFalse(autopilot.risk_snapshot(self.db, self.uid)["buy_paused"])  # only 7% account loss

    def test_legacy_mode_cannot_bypass_mandatory_player_risk(self):
        autopilot.update_settings(self.db, self.uid, {"retention_mode": "legacy"})
        self.result(-35)
        autopilot.check_risk(self.db, self.uid)
        self.assertIsNotNone(autopilot.buy_guard(self.db, self.uid, self.ct()["id"]))

    def test_legacy_mode_still_reduces_trial_size_and_shares_cap(self):
        autopilot.update_settings(self.db, self.uid, {"retention_mode": "legacy"})
        status, reason, extra = self.buy()
        self.assertEqual(status, "filled", reason)
        self.assertAlmostEqual(extra["amount"], 10, places=1)  # $200 share *10% *50%
        for _ in range(15):
            self.buy()
        trial = autopilot.risk_snapshot(self.db, self.uid)["trial"]
        self.assertLessEqual(trial["used"], trial["budget"] + 1e-5)

    def test_trial_budget_is_shared_and_includes_waiting_orders(self):
        autopilot.update_settings(self.db, self.uid, {"copy_mode": "limit"})
        self.book = book(asks=((0.5, 1000),))
        second = self.add_player(wallet(9002))
        for i in range(20):
            self.buy(self.ct() if i % 2 else second)
        snapshot = autopilot.risk_snapshot(self.db, self.uid)
        self.assertEqual(snapshot["trial"]["minimum_copy"], copytrade.MIN_COPY)
        self.assertLessEqual(snapshot["trial"]["used"], snapshot["trial"]["budget"] + 1e-5)
        self.assertGreater(snapshot["trial"]["used"], snapshot["trial"]["budget"] - 2)
        self.assertGreater(self.db.execute("SELECT COUNT(*) FROM orders WHERE account_id=? AND status='open'", (self.aid,)).fetchone()[0], 1)
        self.assertEqual(self.buy()[0], "skipped")

    def test_same_event_closes_do_not_finish_trial(self):
        for _ in range(20):
            self.result(0.01, event="one-election")
        autopilot.check_risk(self.db, self.uid)
        self.assertEqual(self.risk()["trial_events"], 1)
        self.assertTrue(self.risk()["trial"])

    def test_trial_requires_nonnegative_actual_episode_result(self):
        for _ in range(15):
            self.result(-0.1)
        autopilot.check_risk(self.db, self.uid)
        self.assertEqual(self.risk()["trial_events"], 15)
        self.assertTrue(self.risk()["trial"])
        self.result(2)
        autopilot.check_risk(self.db, self.uid)
        self.assertFalse(self.risk()["trial"])

    def test_new_episode_starts_trial_again_after_previous_graduation(self):
        for _ in range(15):
            self.result(0.1)
        autopilot.check_risk(self.db, self.uid)
        self.assertFalse(self.risk()["trial"])
        old_player = store.one(self.db.execute("SELECT * FROM ap_players WHERE user_id=? AND wallet=?", (self.uid, self.w)))
        autopilot._retire(self.db, self.uid, old_player, "retire", "Смена эпизода", autopilot.settings(self.db, self.uid))
        autopilot._promote(self.db, self.uid, self.aid, self.w, "promote", "Новый эпизод")
        autopilot.check_risk(self.db, self.uid)
        self.assertTrue(self.risk()["trial"])
        self.assertEqual(self.risk()["trial_events"], 0)

    def test_preferred_horizon_halves_new_size_but_hard_cap_remains(self):
        info = trading.market_info(COND, YES)
        from datetime import datetime, timezone
        end = datetime.fromtimestamp(self.now + 45 * 86400, timezone.utc).isoformat()
        status, reason, extra = self.buy(info={**info, "end": end})
        self.assertEqual(status, "filled", reason)
        self.assertAlmostEqual(extra["amount"], 5, places=1)  # share200 *10% *trial50% *horizon50%
        end = datetime.fromtimestamp(self.now + 75 * 86400, timezone.utc).isoformat()
        self.assertEqual(self.buy(info={**info, "end": end})[0], "skipped")

    def test_new_episode_has_separate_open_bet_and_sale(self):
        first = self.ct()
        self.assertEqual(self.buy(first)[0], "filled")
        old_player = store.one(self.db.execute("SELECT * FROM ap_players WHERE user_id=? AND wallet=?", (self.uid, self.w)))
        autopilot._retire(self.db, self.uid, old_player, "retire", "Смена эпизода", autopilot.settings(self.db, self.uid))
        self.now += 1
        autopilot._promote(self.db, self.uid, self.aid, self.w, "promote", "Новый эпизод")
        second = self.ct()
        self.assertEqual(self.buy(second)[0], "filled")
        bets = store.rows(self.db.execute("SELECT * FROM ap_bets WHERE wallet=? ORDER BY id", (self.w,)))
        self.assertEqual(len(bets), 2)
        self.assertEqual([b["copy_trade_id"] for b in bets], [first["id"], second["id"]])
        info = trading.market_info(COND, YES)
        sale = {"side": "SELL", "price": 0.38, "size": 1000}
        self.assertEqual(autopilot.copy_sell(self.db, self.uid, first, sale, info)[0], "filled")
        self.assertEqual(autopilot.copy_sell(self.db, self.uid, first, sale, info)[0], "skipped")
        self.assertEqual(self.db.execute("SELECT status FROM ap_bets WHERE copy_trade_id=?", (second["id"],)).fetchone()[0], "open")
        self.assertEqual(autopilot.copy_sell(self.db, self.uid, second, sale, info)[0], "filled")

    def test_pause_cancels_waiting_buys_and_preserves_sales(self):
        self.assertEqual(self.buy()[0], "filled")
        autopilot.update_settings(self.db, self.uid, {"copy_mode": "limit"})
        self.book = book(asks=((0.5, 1000),))
        self.assertEqual(self.buy()[0], "waiting")
        self.db.execute("UPDATE accounts SET balance=balance-60 WHERE id=?", (self.aid,))
        autopilot.check_risk(self.db, self.uid)
        self.assertEqual(self.db.execute("SELECT COUNT(*) FROM orders WHERE account_id=? AND side='buy' AND status='open'", (self.aid,)).fetchone()[0], 0)
        info = trading.market_info(COND, YES)
        self.assertEqual(autopilot.copy_sell(self.db, self.uid, self.ct(), {"side": "SELL", "price": 0.38, "size": 1000}, info)[0], "filled")

    def test_stale_quote_pause_recovers_without_reset_or_loss(self):
        self.assertEqual(self.buy()[0], "filled")
        self.now += 181
        autopilot.check_risk(self.db, self.uid)
        self.assertTrue(self.risk()["data_paused"])
        self.assertFalse(self.risk()["pause_latched"])
        with self.assertRaisesRegex(ValueError, "котировок"):
            autopilot.reset_risk(self.db, self.uid)
        self.db.execute("UPDATE positions SET price_at=?, updated=? WHERE account_id=?", (self.now, self.now, self.aid))
        autopilot.check_risk(self.db, self.uid)
        self.assertFalse(autopilot.risk_snapshot(self.db, self.uid)["buy_paused"])
        self.assertNotEqual(self.risk()["state"], "paused")

    def test_player_baseline_waits_for_complete_fresh_portfolio(self):
        svc.risk_save(self.db, autopilot._portfolio_key(self.uid), None)
        svc.risk_save(self.db, autopilot._player_key(self.uid, self.w), None)
        self.db.execute("""INSERT INTO positions(account_id,token_id,condition_id,shares,cost,bought,last_price,price_at,status,updated)
                           VALUES(?,?,?,1000,500,1000,0.5,?,'open',?)""",
                        (self.aid, YES, COND, self.now - 181, self.now - 181))
        first = autopilot.check_risk(self.db, self.uid)
        self.assertTrue(first["data_paused"])
        self.assertEqual(first["equity"], 1000)
        self.assertEqual(self.risk()["baseline"], 0)
        self.db.execute("UPDATE positions SET last_price=0.35,price_at=?,updated=? WHERE account_id=?", (self.now, self.now, self.aid))
        fresh = autopilot.check_risk(self.db, self.uid)
        self.assertEqual(fresh["baseline_equity"], 850)
        self.assertEqual(self.risk()["baseline"], 850 / 5)
        self.db.execute("UPDATE positions SET last_price=0.9,price_at=? WHERE account_id=?", (self.now - 181, self.aid))
        autopilot.check_risk(self.db, self.uid)
        self.assertEqual(self.risk()["baseline"], 850 / 5)

    def test_risk_transition_publishes_once_after_commit_without_price_change(self):
        self.assertEqual(self.buy()[0], "filled")
        autopilot.check_risk(self.db, self.uid)
        observed = []

        def published(kind, payload):
            if kind == "autopilot":
                observed.append((kind, payload, self.db.in_transaction))

        with patch.object(autopilot.bus, "publish", side_effect=published):
            self.now += 181
            autopilot.check_risk(self.db, self.uid)
            self.assertEqual(observed, [("autopilot", {"user_id": self.uid}, False)])
            autopilot.check_risk(self.db, self.uid)
            self.assertEqual(len(observed), 1)
            self.db.execute("UPDATE positions SET price_at=?,updated=? WHERE account_id=?", (self.now, self.now, self.aid))
            autopilot.check_risk(self.db, self.uid)
            self.assertEqual(len(observed), 2)
            self.db.execute("UPDATE accounts SET balance=balance+1 WHERE id=?", (self.aid,))
            autopilot.check_risk(self.db, self.uid)
            self.assertEqual(len(observed), 2)  # an ordinary high-water update is not a UI-state transition

    def test_explicit_player_reset_anchors_loss_without_rewriting_history(self):
        self.result(-35)
        autopilot.check_risk(self.db, self.uid)
        self.assertEqual(self.risk()["state"], "paused")
        before = autopilot.copy_stats(self.db, self.uid, self.w)
        reset = autopilot.reset_risk(self.db, self.uid, self.w)
        self.assertEqual(reset["pnl_anchor"], -35)
        self.assertEqual(reset["pnl_since_anchor"], 0)
        self.assertFalse(reset["pause_latched"])
        self.assertEqual(autopilot.copy_stats(self.db, self.uid, self.w), before)
        self.assertIsNone(autopilot.buy_guard(self.db, self.uid, self.ct()["id"]))

    def test_repeated_review_does_not_append_identical_risk_decisions(self):
        before = self.db.execute("SELECT COUNT(*) FROM ap_decisions WHERE kind IN ('player_risk','portfolio_risk')").fetchone()[0]
        for _ in range(8):
            self.now += 10
            autopilot.check_risk(self.db, self.uid)
        after = self.db.execute("SELECT COUNT(*) FROM ap_decisions WHERE kind IN ('player_risk','portfolio_risk')").fetchone()[0]
        self.assertEqual(after, before)

    def test_settings_reject_ambiguous_boolean_fractional_integer_and_nonfinite(self):
        before = autopilot.settings(self.db, self.uid)
        for change in ({"rotation": "false"}, {"bootstrap": 0}, {"history_min_events": 15.8},
                       {"active_count": True}, {"profit_giveback_pct": float("nan")},
                       {"trial_budget_pct": float("inf")}, {"reset": "false"}):
            with self.subTest(change=change), self.assertRaises(ValueError):
                autopilot.update_settings(self.db, self.uid, change)
        self.assertEqual(autopilot.settings(self.db, self.uid), before)


if __name__ == "__main__":
    unittest.main()
