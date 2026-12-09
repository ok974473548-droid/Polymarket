"""Window selection, profit-first admission and background profile migration; no network."""

import json
import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch

from kontur import packs, scout
from kontur import db as store


NOW = 1_800_000_000.0
DAY = 86400


def positions(count, *, start_days=20, step_days=0.5, entry=0.30, wins=None, exit_win=1.0,
              exit_loss=0.0, prefix="a", events=None):
    wins = count if wins is None else wins
    result = []
    for i in range(count):
        won = (i + 1) * wins // count > i * wins // count
        opened = NOW - (start_days - i * step_days) * DAY
        result.append({"token": f"{prefix}{i}", "condition": f"c{prefix}{i}", "oidx": 0,
                       "outcome": "Yes", "title": "Election result", "event_slug": f"{prefix}-event-{i % (events or count)}",
                       "entry": entry, "size": 100, "opened": opened, "closed": opened + DAY / 10,
                       "end": None, "short": 0, "state": "closed", "exit": exit_win if won else exit_loss,
                       "mark": None})
    return result


def profile(bets, partial=False):
    m = scout.profile_metrics(bets, slip=0.005, now=NOW, partial=partial)
    m.update(slip_measured=0.005, slip_samples=8)
    return m


def policy(**changes):
    return {**scout.DEFAULTS, "retention_mode": "profit", "history_window": "auto", "min_bets": 15,
            "history_min_events": 15, "min_recent": 0, "min_skill_edge": 1, **changes}


class SelectionWindowsTests(unittest.TestCase):
    def test_precomputed_windows_are_exact_entry_cohorts_and_nonrecursive(self):
        bets = (positions(3, start_days=5, prefix="week") + positions(5, start_days=20, prefix="month")
                + positions(7, start_days=60, prefix="quarter") + positions(11, start_days=150, prefix="half"))
        m = profile(bets)
        self.assertEqual(m["n"], 26)
        self.assertEqual([m["windows"][str(d)]["n"] for d in scout.HISTORY_WINDOWS], [3, 8, 15, 26])
        self.assertTrue(all("windows" not in w for w in m["windows"].values()))
        json.dumps(m, allow_nan=False)

    def test_auto_keeps_90_days_even_when_180_is_more_profitable(self):
        m = profile(positions(20, start_days=40, wins=0, prefix="recent")
                    + positions(80, start_days=160, prefix="old"))
        self.assertLess(m["windows"]["90"]["roi"], m["windows"]["180"]["roi"])
        view = scout.metric_view(m, policy())
        self.assertEqual(view["analysis"]["selected_days"], 90)
        self.assertEqual(view["n"], 20)
        self.assertLess(view["roi"], 0)

    def test_auto_extends_for_event_count_not_positive_recent_profit(self):
        m = profile(positions(15, start_days=20, events=5, prefix="recent")
                    + positions(20, start_days=150, wins=0, prefix="old"))
        self.assertGreater(m["windows"]["90"]["roi"], 0)
        view = scout.metric_view(m, policy())
        self.assertEqual(view["analysis"]["selected_days"], 180)
        self.assertEqual(view["analysis"]["events"], 25)
        self.assertEqual(view["n"], 35)

    def test_auto_extends_for_position_minimum_even_with_enough_events(self):
        m = profile(positions(20, start_days=40, prefix="recent")
                    + positions(60, start_days=150, wins=0, prefix="old"))
        view = scout.metric_view(m, policy(min_bets=40))
        self.assertEqual(view["analysis"]["selected_days"], 180)
        self.assertTrue(view["analysis"]["sufficient"])
        self.assertIn("20 позиций при минимуме 40", view["analysis"]["reason"])
        self.assertLess(view["roi"], m["windows"]["90"]["roi"])

    def test_manual_week_does_not_fall_back_to_longer_successful_window(self):
        m = profile(positions(20, start_days=60) + positions(2, start_days=3, prefix="recent"))
        view = scout.metric_view(m, policy(history_window="7"))
        self.assertEqual(view["n"], 2)
        self.assertEqual(view["analysis"]["selected_days"], 7)
        self.assertFalse(view["analysis"]["sufficient"])
        self.assertFalse(view["analysis"]["pending"])
        verdict = scout.judge(m, "directional", policy(history_window="7"), 1, 1)
        self.assertFalse(verdict["passed"])
        self.assertIn("Достаточность наблюдений", verdict["failed"])

    def test_missing_and_old_windows_are_pending_and_never_admitted(self):
        m = profile(positions(30))
        m["version"] -= 1
        verdict = scout.judge(m, "directional", policy(), 1, 1)
        self.assertTrue(verdict["pending"])
        self.assertFalse(verdict["passed"])
        self.assertEqual(verdict["score"], 0)
        flat = scout.metrics(positions(30), now=NOW)
        flat["slip_measured"] = 0.005
        for requested in ("auto", "30"):
            with self.subTest(requested=requested):
                self.assertTrue(scout.judge(flat, "directional", policy(history_window=requested), 1)["pending"])
        self.assertFalse(scout.metric_view(flat, policy(history_window="180"))["analysis"]["pending"])

    def test_view_is_idempotent_and_keeps_quality_metadata(self):
        m = profile(positions(30), partial=True)
        original = json.dumps(m, sort_keys=True)
        view = scout.metric_view(m, policy())
        self.assertIs(scout.metric_view(view, policy()), view)
        self.assertEqual(view["analysis"]["coverage"]["status"], "partial")
        self.assertTrue(view["analysis"]["model_costs"]["approximate"])
        self.assertEqual(view["analysis"]["cohort_basis"], "opened_at")
        self.assertEqual(original, json.dumps(m, sort_keys=True))

    def test_profitable_early_sales_pass_without_win_rate_or_excess_gate(self):
        bets = positions(40, start_days=60, entry=0.60, wins=12, exit_win=0.90, exit_loss=0.61)
        m = profile(bets)
        s = policy(history_window="90", min_skill_edge=1)
        view = scout.metric_view(m, s)
        self.assertLess(view["wr"], 0.55)
        self.assertLess(view["skill"]["excess"], 0)
        self.assertGreater(view["skill"]["edge"], 0.01)
        verdict = scout.judge(m, "directional", s, 1, 1)
        self.assertTrue(verdict["passed"], verdict["failed"])
        checks = {c["key"]: c for c in verdict["checks"]}
        self.assertEqual(checks["wr"]["role"], "diagnostic")
        self.assertEqual(checks["excess"]["role"], "diagnostic")
        self.assertEqual(view["forecast"]["n"], 0)
        legacy = scout.judge(m, "directional", {**s, "retention_mode": "legacy", "selection": "winrate"}, 1, 1)
        self.assertFalse(legacy["passed"])
        self.assertIn("Доля выигрышей копий", legacy["failed"])

    def test_configurable_event_minimum_can_use_five_events_without_legacy_override(self):
        m = profile(positions(15, start_days=20, events=5))
        self.assertIsNone(m["windows"]["30"]["skill"])
        s = policy(history_window="30", history_min_events=5, min_bets=15)
        verdict = scout.judge(m, "directional", s, 1, 1)
        self.assertTrue(verdict["passed"], verdict["failed"])
        self.assertFalse(scout.judge(m, "directional", {**s, "history_min_events": 6}, 1, 1)["passed"])

    def test_concentration_warns_and_penalizes_profit_but_rejects_legacy(self):
        m = profile(positions(40))
        s = policy(history_window="30")
        before = scout.judge(m, "directional", s, 1, 1)
        for w in m["windows"].values():
            w["event_top_share"] = 0.9
            w["top_share"] = 0.9
        after = scout.judge(m, "directional", s, 1, 1)
        self.assertTrue(after["passed"], after["failed"])
        self.assertLess(after["score"], before["score"])
        self.assertIn("Доля лучшего события", after["warnings"])
        legacy = scout.judge(m, "directional", {**s, "retention_mode": "legacy"}, 1, 1)
        self.assertFalse(legacy["passed"])
        self.assertIn("Доля лучшей ставки", legacy["failed"])

    def test_profit_monthly_stability_counts_returns_not_win_rate(self):
        bets = positions(40, start_days=60, entry=0.60, wins=12, exit_win=0.90, exit_loss=0.61)
        m = scout.metrics(bets, now=NOW)
        self.assertEqual(m["stability"], 0)
        self.assertEqual(m["profit_stability"], 1)

    def test_missing_or_nonfinite_slippage_remains_a_hard_gate(self):
        for value in (None, float("nan")):
            m = profile(positions(30))
            m["slip_measured"] = value
            verdict = scout.judge(m, "directional", policy(), 1, 1)
            self.assertFalse(verdict["passed"])
            self.assertIn("Проскальзывание", verdict["failed"])

    def test_category_filter_does_not_allow_a_stale_profile(self):
        m = profile(positions(30))
        m["version"] -= 1
        self.assertEqual(scout.cat_decision(m, "politics", policy(cat_mode="soft"), 1, 1), (False, "pending"))

    def test_future_resolutions_do_not_leak_into_historical_windows(self):
        bets = positions(20, start_days=100, prefix="known") + positions(20, start_days=80, prefix="future")
        for b in bets[20:]:
            b["closed"] = NOW - 5 * DAY
        m = scout.profile_metrics(bets, now=NOW, as_of=NOW - 60 * DAY)
        self.assertEqual(m["windows"]["90"]["n"], 20)
        self.assertEqual(m["windows"]["30"]["n"], 0)


class StoredSelectionWindowsTests(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        path = str(Path(self.tmp.name) / "windows.sqlite3")
        store.init(path)
        self.db = store.connect(path)
        scout._cut_cache["at"] = 0

    def tearDown(self):
        self.db.close()
        self.tmp.cleanup()
        scout._cut_cache["at"] = 0

    def insert(self, wallet, m):
        scout.add_wallet(self.db, wallet)
        self.db.execute("UPDATE scout_wallets SET profiled=?,kind='directional',metrics=? WHERE wallet=?",
                        (NOW, json.dumps(m), wallet))

    def test_candidates_use_identical_window_and_score_without_reading_packs(self):
        wallet = "0x" + "1" * 40
        m = profile(positions(30))
        self.insert(wallet, m)
        s = policy(history_window="30", cat_mode="soft")
        with patch.object(packs, "load", side_effect=AssertionError("GET must not load position packs")):
            rows = scout.candidates(self.db, s)
            cut = scout.skill_cut(self.db, settings=s)
            ccut = scout.cat_cut(self.db, settings=s)
            verdict = scout.judge(m, "directional", s, cut, ccut)
        self.assertEqual(rows[0]["score"], verdict["score"])
        self.assertEqual(rows[0]["passed"], verdict["passed"])
        self.assertTrue(rows[0]["passed"], rows[0]["failed"])
        self.assertEqual(rows[0]["analysis"]["selected_days"], 30)
        self.assertEqual(rows[0]["analysis"]["events"], 30)

    def test_background_migration_loads_one_pack_and_builds_all_windows(self):
        wallet = "0x" + "2" * 40
        bets = positions(30)
        old = scout.metrics(bets, now=NOW)
        old.update(version=scout.METRICS_VERSION - 1, slip_measured=0.02, partial=True)
        self.insert(wallet, old)
        packs.save(self.db, wallet, bets)
        original_load = packs.load
        with patch.object(packs, "load", wraps=original_load) as load:
            self.assertEqual(scout.refresh_metrics(self.db), 1)
            self.assertEqual(load.call_count, 1)
        m = scout.candidate(self.db, wallet)["metrics"]
        self.assertEqual(set(m["windows"]), {"7", "30", "90", "180"})
        self.assertEqual(m["slip_measured"], 0.02)
        self.assertTrue(m["partial"])
        self.assertEqual(scout.refresh_metrics(self.db), 0)

    def test_bh_thresholds_use_the_requested_window(self):
        wallet = "0x" + "3" * 40
        m = profile(positions(30, start_days=20, wins=0, prefix="recent")
                    + positions(100, start_days=165, prefix="old"))
        self.insert(wallet, m)
        self.assertEqual(scout.skill_cut(self.db, settings=policy(history_window="30")), 0)
        self.assertGreater(scout.skill_cut(self.db, settings=policy(history_window="180")), 0)

    def test_auto_threshold_cache_tracks_position_minimum(self):
        wallet = "0x" + "4" * 40
        m = profile(positions(30, start_days=20, wins=0, prefix="recent")
                    + positions(100, start_days=165, prefix="old"))
        self.insert(wallet, m)
        self.assertEqual(scout.skill_cut(self.db, settings=policy(min_bets=15)), 0)
        self.assertGreater(scout.skill_cut(self.db, settings=policy(min_bets=40)), 0)

    def test_backtest_discloses_execution_and_survivorship_limitations(self):
        result = scout.backtest(self.db, policy(), 5, now=NOW)
        self.assertTrue(result["approximate"])
        self.assertGreaterEqual(len(result["limitations"]), 3)


if __name__ == "__main__":
    unittest.main()


class SharedDecidedTest(unittest.TestCase):
    """1.55: the windows of one profile share one pass over the bets; every number stays as computed alone."""

    def test_windows_equal_separate_metrics(self):
        import random
        from kontur import scout
        now = 1796700000.0
        rnd = random.Random(7)
        bets = []
        for i in range(400):
            opened = now - rnd.uniform(0, 200) * 86400
            entry = rnd.uniform(0.05, 0.95)
            b = {"token": f"t{i}", "condition": f"c{i}", "oidx": 0, "outcome": "Yes", "title": f"nba game {i % 50}",
                 "event_slug": f"nba-game-{i % 50}", "entry": entry, "size": rnd.uniform(10, 900), "opened": opened,
                 "end": None, "short": 0, "state": "open", "exit": None, "closed": None, "mark": rnd.random()}
            if rnd.random() < 0.8:
                b.update(state="resolved", exit=1.0 if rnd.random() < entry else 0.0,
                         closed=min(now, opened + rnd.uniform(0.1, 9) * 86400))
            bets.append(b)
        for as_of in (None, now - 15 * 86400):
            prof = scout.profile_metrics(bets, now=now, as_of=as_of)
            for days in scout.HISTORY_WINDOWS:
                alone = scout.metrics(bets, now=now, as_of=as_of, lookback=days)
                shared = dict(prof["windows"][str(days)])
                for relaxed, legacy in (("profit_skill", "skill"), ("profit_cats", "cats")):
                    shared.setdefault(relaxed, shared[legacy])
                self.assertEqual(shared, alone, days)
