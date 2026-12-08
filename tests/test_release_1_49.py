"""1.49: autopilot fixes found on live data — quotes, roster polling, fees by topic, copy size, entry cost, selection."""

import math
import statistics
import time
import unittest
from unittest.mock import patch

from kontur import autopilot, autopilot_policy as policy, copytrade, scout, trading, worker
from kontur import polymarket as pm
from kontur.autopilot import evaluation, execution
import test_autopilot_policy as tap
from test_trading import Base, COND, YES


class PartialValuationMathTests(unittest.TestCase):
    def test_partial_valuation_judges_drawdown_but_never_raises_the_peak(self):
        state = policy.portfolio(None, equity=1000, net_flows=1000, limit_pct=10, now=1)
        # stale positions valued at their last price would show a new high: the peak waits for a full valuation
        state = policy.portfolio(state, equity=1200, net_flows=1000, limit_pct=10, now=2, fully_valued=False)
        self.assertEqual(state["high_water"], 1000)
        self.assertFalse(state["buy_paused"])
        self.assertFalse(state["fully_valued"])
        state = policy.portfolio(state, equity=880, net_flows=1000, limit_pct=10, now=3, fully_valued=False)
        self.assertTrue(state["drawdown_latched"])  # a real loss is still seen with a few marks missing
        state = policy.portfolio(None, equity=1000, net_flows=1000, limit_pct=10, now=1, fully_valued=False)
        self.assertFalse(state["initialized"])  # the first baseline needs every price
        self.assertTrue(state["buy_paused"])

    def test_player_peak_needs_every_copy_priced(self):
        lifetime = {"pnl": 100, "completed_events": 20, "valuation_complete": True, "fully_valued": False}
        state = policy.player(None, lifetime=lifetime, episode=lifetime, baseline=100, copy_trade_id=1,
                              settings=autopilot.SETTINGS, now=1)
        self.assertEqual(state["profit_peak"], 0)
        self.assertFalse(state["data_paused"])


class _Pilot(Base):
    add_player = tap.ProfitPolicyTests.add_player
    ct = tap.ProfitPolicyTests.ct
    result = tap.ProfitPolicyTests.result
    risk = tap.ProfitPolicyTests.risk

    def setUp(self):
        super().setUp()
        execution._TYPICAL.clear()
        self.now = tap.NOW
        self.mocks = [patch.object(time, "time", side_effect=lambda: self.now),
                      patch.object(pm, "trades_page", return_value={"rows": [], "next": None}),
                      patch.object(pm, "positions_page", return_value={"rows": [], "next": None})]
        for mock in self.mocks:
            mock.start()
        autopilot.update_settings(self.db, self.uid, {"active_count": 5, "bench_size": 0, "rotation": False,
                                                      "history_window": "180", "min_recent": 0, "copy_mode": "market"})
        autopilot.enable(self.db, self.uid, True, budget=500)
        self.aid = autopilot.account_id(self.db, self.uid)
        self.w = tap.wallet(9001)
        self.add_player(self.w)
        autopilot.check_risk(self.db, self.uid)

    def tearDown(self):
        for mock in reversed(self.mocks):
            mock.stop()
        super().tearDown()

    def position(self, token, value, age):
        self.db.execute("""INSERT INTO positions(account_id,token_id,condition_id,shares,cost,bought,last_price,price_at,status,updated)
                           VALUES(?,?,?,?,?,?,0.5,?,'open',?)""",
                        (self.aid, token, COND, value * 2, value, value * 2, self.now - age, self.now - age))
        self.db.execute("UPDATE accounts SET balance=balance-? WHERE id=?", (value, self.aid))

    def trade(self, money):
        return {"side": "BUY", "price": 0.4, "size": money / 0.4, "title": "Rain", "event_slug": "rain", "token_id": YES}

    def buy(self, money):
        return autopilot.copy_buy(self.db, self.uid, self.ct(), self.trade(money), trading.market_info(COND, YES))

    def seen(self, money, result):
        """The buy goes to the copy journal, as copytrade.handle does after copy_buy."""
        status, reason, extra = result
        copytrade._record(self.db, self.ct(), status, reason, self.trade(money), **extra)
        return result


class StaleQuoteTests(_Pilot):
    def test_one_small_unpriced_position_does_not_pause_every_buy(self):
        self.position("fresh", 200, 0)
        self.position("stale", 10, 3600)  # $10 of $500: 2%
        state = autopilot.check_risk(self.db, self.uid)
        self.assertFalse(state["data_paused"])
        self.assertFalse(state["buy_paused"])
        self.assertFalse(state["fully_valued"])

    def test_a_large_unpriced_share_still_pauses(self):
        self.position("stale", 100, 3600)  # 20%
        state = autopilot.check_risk(self.db, self.uid)
        self.assertTrue(state["data_paused"])
        self.assertTrue(state["buy_paused"])


class RosterPollTests(_Pilot):
    def test_roster_players_are_polled_every_15_seconds_others_every_2_minutes(self):
        roster = self.db.execute("SELECT id FROM copy_trades WHERE account_id=?", (self.aid,)).fetchone()[0]
        self.db.execute("""INSERT INTO copy_trades(account_id,leader,sizing,amount,created,last_check)
                           VALUES(?,?,'fixed',5,?,?)""", (self.acc["id"], tap.wallet(9050), self.now, self.now - 20))
        self.db.execute("UPDATE copy_trades SET last_check=?, paused=0 WHERE id=?", (self.now - 20, roster))
        polled = []
        with patch.object(worker.stream, "connected", return_value=True), \
                patch.object(worker.copytrade, "poll", side_effect=lambda db, ct: polled.append(ct["id"])):
            worker.job_copy(self.db)
        self.assertEqual(polled, [roster])

    def test_poll_asks_for_ten_fills_and_fifty_only_when_all_are_new(self):
        from kontur import copytrade
        ct = dict(self.db.execute("SELECT * FROM copy_trades WHERE account_id=?", (self.aid,)).fetchone())
        ct["cursor_ts"] = 0
        asked = []

        def page(**kw):
            asked.append(kw["limit"])
            return {"rows": [{"timestamp": 100 + i, "transaction_hash": f"t{i}", "asset": "x", "side": "SELL", "size": 1,
                              "price": 0.5} for i in range(kw["limit"])], "next": None}
        with patch.object(pm, "trades_page", side_effect=page), patch.object(copytrade, "handle", return_value=False):
            copytrade.poll(self.db, ct)
        self.assertEqual(asked, [10, 50])


class CopySizeTests(_Pilot):
    """Б4–Б5: the player's usual bet here is $30 (80 bets at 30¢ × 100 shares); the base copy is $10 ($200 × 10% × ½ trial)."""

    def test_a_small_probe_gets_a_small_copy_and_later_fills_top_it_up(self):
        autopilot.update_settings(self.db, self.uid, {"max_bet_pct": 10, "min_leader_trade": 1})
        self.assertEqual(execution.leader_typical(self.db, tap.wallet(9001)), 30)
        status, reason, extra = self.seen(10, self.buy(10))           # $10 of the usual $30: a third of the copy
        self.assertEqual(status, "filled", reason)
        self.assertAlmostEqual(extra["amount"], 10 / 3, delta=0.02)
        self.assertIn("Уверенность игрока", [c[0] for c in extra["checks"]])
        status, reason, extra = self.seen(20, self.buy(20))           # now $30: the copy grows to the full $10
        self.assertEqual(status, "filled", reason)
        self.assertAlmostEqual(extra["amount"], 10 - 10 / 3, delta=0.05)
        status, reason, _ = self.buy(2)                               # $32: 7¢ more is below the $1 minimum
        self.assertEqual(status, "skipped")
        self.assertIn("соответствует ставке игрока", reason)

    def test_a_big_bet_doubles_the_copy_at_most(self):
        autopilot.update_settings(self.db, self.uid, {"max_bet_pct": 10})
        status, reason, extra = self.buy(400)                         # 13× the usual bet
        self.assertEqual(status, "filled", reason)
        self.assertAlmostEqual(extra["amount"], 20, delta=0.05)

    def test_was_became_one_outcome_holds_at_most_one_percent(self):
        """Было → стало: each fill added a full copy up to the player's share; now one outcome stops at 1% of capital."""
        autopilot.update_settings(self.db, self.uid, {"size_by_leader": False})
        status, reason, extra = self.buy(400)
        self.assertEqual(status, "filled", reason)
        self.assertAlmostEqual(extra["amount"], 5, delta=0.01)        # was $10, became $5 (1% of $500)
        status, reason, extra = self.buy(400)
        self.assertEqual(status, "skipped")                           # was: another $10
        self.assertIn("на пределе", reason)
        self.assertFalse(extra["checks"][-1][2])

    def test_unknown_usual_bet_keeps_the_base_copy(self):
        autopilot.update_settings(self.db, self.uid, {"max_bet_pct": 10})
        execution._TYPICAL[tap.wallet(9001)] = (tap.NOW, None)
        status, reason, extra = self.buy(400)
        self.assertEqual(status, "filled", reason)
        self.assertAlmostEqual(extra["amount"], 10, delta=0.05)


class TradeEdgeTests(_Pilot):
    """В6–В7: the expected return of each copy after the fee and slippage at its own price."""

    def edge(self, excess, price, slip=0.01, rate=0.05):
        cand = {"metrics": {"version": scout.METRICS_VERSION, "skill": {"excess": excess}, "slip": slip}}
        with patch.object(scout, "candidate", return_value=cand), patch.object(scout, "metric_view", side_effect=lambda m, s: m):
            return execution.trade_edge(self.db, self.ct(), {}, {"fee_rate": rate}, price, {})

    def test_formula(self):
        e = self.edge(0.02, 0.60)
        cost = 0.61
        self.assertAlmostEqual(e["market"], (cost + 0.02) / (cost + 0.05 * cost * (1 - cost)) - 1, places=9)   # +1.30%
        self.assertAlmostEqual(e["limit"], (0.60 + 0.005 + 0.02) / (0.60 + 0.05 * 0.6 * 0.4) - 1, places=9)  # +2.12%
        self.assertLess(self.edge(0.0, 0.60)["market"], 0)                 # no skill: the fee is a sure loss
        self.assertGreater(self.edge(0.0, 0.60, rate=0)["market"], -1e-12)  # geopolitics: no fee
        self.assertIsNone(self.edge(None, 0.60))

    def gate(self, market, limit):
        return patch.object(execution, "trade_edge", return_value={"market": market, "limit": limit, "excess": 0, "slip": 0, "rate": 0})

    def test_market_copy_that_does_not_pay_for_itself_waits_at_the_players_price(self):
        autopilot.update_settings(self.db, self.uid, {"max_bet_pct": 10, "size_by_leader": False})
        with self.gate(0.005, 0.02):
            status, reason, extra = self.buy(100)
        self.assertIn("лимитная заявка", " ".join(str(c[1]) for c in extra["checks"]))
        self.assertTrue(self.db.execute("SELECT COUNT(*) FROM orders WHERE account_id=? AND type='limit'", (self.aid,)).fetchone()[0])

    def test_copy_below_the_bar_either_way_is_skipped(self):
        with self.gate(-0.01, 0.004):
            status, reason, extra = self.buy(100)
        self.assertEqual(status, "skipped")
        self.assertIn("не окупает затраты", reason)
        self.assertFalse(extra["checks"][-1][2])

    def test_a_good_copy_goes_through_at_market(self):
        with self.gate(0.03, 0.04):
            status, reason, extra = self.buy(100)
        self.assertEqual(status, "filled", reason)


class OwnConcentrationTests(_Pilot):
    def test_profit_that_is_one_lucky_event_reduces_new_money(self):
        self.result(60)
        self.result(-15)
        self.result(-15)
        autopilot.check_risk(self.db, self.uid)
        self.assertEqual(self.risk()["financial_state"], "reduced")
        self.assertIn("крупных выигрышей", self.risk()["financial_reason"])

    def test_a_spread_profit_is_left_alone(self):
        for pnl in (10, 12, 9, -5):
            self.result(pnl)
        autopilot.check_risk(self.db, self.uid)
        self.assertEqual(self.risk()["financial_state"], "normal")


class BotFilterTests(unittest.TestCase):
    """Г8: wallets whose edge a copy cannot take are not players."""

    def kind(self, trades, taker=None, both=False):
        bets = [{"short": 0, "condition": f"c{i}", "oidx": 0, "entry": 0.5} for i in range(40)]
        if both:
            bets += [{"short": 0, "condition": f"c{i}", "oidx": 1, "entry": 0.5} for i in range(9)]  # 9 of 40 = 22%
        return scout.behaviour(bets, trades, {"first_seen": tap.NOW - 100 * 86400, "n": 40, "hold_days": 5}, tap.NOW, taker)

    @staticmethod
    def fills(n, per_day):
        return [{"timestamp": tap.NOW - i * 86400 / per_day, "side": "BUY"} for i in range(n)]

    def test_resting_orders_make_a_market_maker(self):
        trades = self.fills(100, 20)
        kind, facts = self.kind(trades, taker=trades[:10])
        self.assertEqual(kind, "market_maker")
        self.assertAlmostEqual(facts["maker_share"], 0.9)
        self.assertEqual(self.kind(trades, taker=trades[:60])[0], "directional")

    def test_was_became_bot_and_both_sides_thresholds(self):
        self.assertEqual(self.kind(self.fills(300, 250))[0], "hft")       # was directional below 300 a day
        self.assertEqual(self.kind(self.fills(100, 20), both=True)[0], "market_maker")  # 22%: was directional below 25%


class ClusterSkillTests(unittest.TestCase):
    def test_was_became_same_day_events_count_as_one(self):
        """Было → стало: 30 events in 15 pairs decided together; the luck test now sees about 15 observations."""
        d = []
        for i in range(30):
            win = (i // 2) % 3 != 0
            d.append({"ev": f"e{i}", "win": win, "entry": 0.5, "r": 0.9 if win else -1.0, "cat": "sports",
                      "closed": tap.NOW + (i // 2) * 86400})
        st = scout.skill_stats(d, 0.01)
        rets = [x["r"] for x in d]
        old_t = st["mean"] / (statistics.pstdev(rets) / math.sqrt(30))
        self.assertEqual(st["n_cl"], 15)
        self.assertAlmostEqual(st["t"], old_t / math.sqrt(2), places=6)
        self.assertGreater(st["p"], 0.5 * math.erfc(old_t / math.sqrt(2)))
        for x in d:
            x["closed"] += int(x["ev"][1:]) * 86400 * 30   # every event its own day: as before
        self.assertAlmostEqual(scout.skill_stats(d, 0.01)["t"], old_t, places=6)


class ChurnTests(unittest.TestCase):
    """Г10: a player is not retired for a short bad run or for a low win rate their prices explain."""

    def problem(self, **st):
        base = {"closed": 20, "streak": 0, "recent_n": 20, "recent_wr": 0.6, "recent_entry": 0.5, "pnl": 0,
                "last_copy": tap.NOW}
        s = {**autopilot.SETTINGS, "retention_mode": "legacy"}
        player = {"wallet": "0xa", "active_since": tap.NOW - 86400}
        with patch.object(evaluation, "copy_stats", return_value={**base, **st}), \
                patch.object(evaluation.scout, "candidate", return_value=None), \
                patch.object(evaluation.packs, "latest", return_value=tap.NOW), patch.object(time, "time", return_value=tap.NOW):
            return evaluation._active_problem(None, 1, player, s, 100, tap.NOW)[0]

    def test_was_became(self):
        self.assertIsNone(self.problem(closed=6, streak=-5))              # was retired after 5 closed copies
        self.assertIn("Серия из 5", self.problem(closed=15, streak=-5))
        self.assertIsNone(self.problem(recent_wr=0.45, recent_entry=0.35))  # 45% at 35¢: beats the price, was retired
        self.assertIn("средней цене 60¢", self.problem(recent_wr=0.45, recent_entry=0.60))


class LuckCheckTests(_Pilot):
    """Д: the figures exist in the API only."""

    def test_one_big_win_shows_up_everywhere(self):
        self.result(100, event="big")
        for i in range(9):
            self.result(-5, event=f"small{i}")
        res = autopilot.luck_check(self.db, self.uid)
        self.assertEqual(res["result"], 55)
        self.assertEqual(res["without_best"]["1"], -45)
        self.assertEqual(res["events"], 10)
        self.assertGreater(res["bootstrap"]["loss_share"], 0.2)   # one draw in three misses the big event
        self.assertEqual(res["top2_share"], 1.0)
        self.assertAlmostEqual(res["win_rate"], 0.1)

    def test_route_is_in_the_api_and_no_page_reads_it(self):
        import app
        import pathlib
        self.assertIn(("GET", "/api/autopilot/luck"), app.ROUTES)
        pages = "".join(p.read_text(encoding="utf-8") for p in pathlib.Path("static").rglob("*.js"))
        self.assertNotIn("/api/autopilot/luck", pages)


class FeeByTopicTests(unittest.TestCase):
    def test_fee_rate_follows_polymarkets_table(self):
        from kontur import scout
        self.assertEqual(scout.fee_rate_of("geopolitics"), 0)
        self.assertEqual(scout.fee_rate_of("sports"), 0.05)
        self.assertEqual(scout.fee_rate_of("weather"), 0.01)
        self.assertEqual(scout.fee_rate_of("politics", "Will Labor win the most seats?"), 0.05)
        self.assertEqual(scout.fee_rate_of("politics", "Will Trump say 'tariff' this week?"), 0.01)
        self.assertEqual(scout.fee_rate_of("finance", "Fed rate cut in January?"), 0.01)
        self.assertEqual(scout.fee_rate_of("finance", "Will NVIDIA close above $200?"), 0.05)
        self.assertEqual(scout.bet_fee_rate({"short": 1, "title": "Bitcoin Up or Down"}), 0.05)

    def test_was_became_a_winning_geopolitics_copy(self):
        """Было → стало: a copy at 40¢ (+1¢ slip) of a geopolitics outcome that came true."""
        from kontur import scout
        was, _ = scout.copy_result(0.40, 1.0, 0.01, True)
        became, _ = scout.copy_result(0.40, 1.0, 0.01, True, scout.fee_rate_of("geopolitics"))
        self.assertAlmostEqual(was, 1 / (0.41 + 0.05 * 0.41 * 0.59) - 1, places=9)   # +136.9% per $1
        self.assertAlmostEqual(became, 1 / 0.41 - 1, places=9)                          # +143.9% per $1
        self.assertGreater(became, was)


class GammaMarksTests(Base):
    def test_outcome_without_book_gets_gammas_price_open_or_closed(self):
        self.db.execute("""INSERT INTO positions(account_id,token_id,condition_id,shares,cost,bought,status,updated)
                           VALUES(?,?,?,10,4,10,'open',?)""", (self.acc["id"], YES, COND, time.time()))
        self.assertEqual(worker._gamma_marks(self.db, [YES]), {YES: 0.40})
        self.market["closed"] = True  # ended, awaiting settlement: Gamma lists it only with closed=true
        self.assertEqual(worker._gamma_marks(self.db, [YES]), {YES: 0.40})

    def test_marks_job_prices_a_bookless_outcome(self):
        self.db.execute("""INSERT INTO positions(account_id,token_id,condition_id,shares,cost,bought,status,updated)
                           VALUES(?,?,?,10,4,10,'open',?)""", (self.acc["id"], YES, COND, time.time()))
        with patch.object(pm, "midpoints", return_value={}), patch.object(pm, "book", side_effect=LookupError("нет")), \
                patch.object(autopilot, "users", return_value=[]):
            worker.job_marks(self.db)
        price, at = self.db.execute("SELECT last_price, price_at FROM positions WHERE token_id=?", (YES,)).fetchone()
        self.assertEqual(price, 0.40)
        self.assertGreater(at, time.time() - 60)


if __name__ == "__main__":
    unittest.main()
