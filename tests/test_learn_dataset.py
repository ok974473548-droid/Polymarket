"""Training set of the self-learning autopilot: labels are right and no feature looks into the future."""

import sqlite3
import unittest

try:
    import numpy as np
    import pandas as pd
    from kontur.learn import dataset
    HAVE = True
except ImportError:          # the libraries are in requirements.txt; without them the set cannot be built
    HAVE = False

from kontur import packs

DAY = 86400.0


def bet(token, entry, size, opened, closed=None, exit=None, state="closed", mark=None, title="Will it rain?",
        slug="rain", oidx=0):
    return {"token": token, "condition": "c" + token, "oidx": oidx, "outcome": "Yes", "title": title,
            "event_slug": slug, "entry": entry, "size": size, "opened": opened, "closed": closed, "exit": exit,
            "state": state, "mark": mark, "end": opened + 30 * DAY, "short": 0}


def db_with(bets_by_wallet):
    db = sqlite3.connect(":memory:")
    db.execute("CREATE TABLE scout_packs(wallet TEXT PRIMARY KEY, n INTEGER, latest REAL, data BLOB)")
    for w, bets in bets_by_wallet.items():
        packs.save(db, w, bets)
    return db


def built(bets_by_wallet, slip=0.0):
    db = db_with(bets_by_wallet)
    df = dataset.load_bets(db)
    db.close()
    df["cat"] = "weather"
    df = dataset.label(df, slip=slip)
    return dataset.features(df).set_index("token")


@unittest.skipUnless(HAVE, "numpy/pandas are not installed")
class LabelTest(unittest.TestCase):
    def test_resolved_win_and_loss(self):
        df = built({"w": [bet("a", 0.5, 100, 0, 10, 1.0, "resolved"), bet("b", 0.5, 100, 0, 10, 0.0, "resolved")]})
        rate = df.loc["a", "fee_rate"]
        cost = 0.5 + rate * 0.25
        self.assertAlmostEqual(df.loc["a", "r_follow"], (1 - cost) / cost)
        self.assertAlmostEqual(df.loc["b", "r_follow"], -1.0)
        self.assertAlmostEqual(df.loc["a", "r_hold"], df.loc["a", "r_follow"])

    def test_sold_early_pays_exit_fee_and_hold_is_unknown(self):
        df = built({"w": [bet("a", 0.4, 100, 0, 10, 0.6, "closed", mark=0.55)]})
        rate = df.loc["a", "fee_rate"]
        cost = 0.4 + rate * 0.4 * 0.6
        self.assertAlmostEqual(df.loc["a", "r_follow"], (0.6 - rate * 0.6 * 0.4 - cost) / cost)
        self.assertTrue(np.isnan(df.loc["a", "r_hold"]))      # the market has not resolved yet

    def test_open_bet_has_no_follow_label(self):
        df = built({"w": [bet("a", 0.4, 100, 0, state="open", mark=0.5)]})
        self.assertTrue(np.isnan(df.loc["a", "r_follow"]))

    def test_slip_makes_the_copy_dearer(self):
        a = built({"w": [bet("a", 0.5, 100, 0, 10, 1.0, "resolved")]}, slip=0.0).loc["a", "r_follow"]
        b = built({"w": [bet("a", 0.5, 100, 0, 10, 1.0, "resolved")]}, slip=0.02).loc["a", "r_follow"]
        self.assertLess(b, a)


@unittest.skipUnless(HAVE, "numpy/pandas are not installed")
class NoLookAheadTest(unittest.TestCase):
    def test_prior_counts_only_bets_closed_strictly_before_opening(self):
        bets = [
            bet("a", 0.5, 100, opened=0, closed=5 * DAY, exit=1.0, state="resolved"),
            bet("b", 0.5, 100, opened=1 * DAY, closed=9 * DAY, exit=0.0, state="resolved"),
            bet("c", 0.5, 100, opened=5 * DAY),                                  # same second «a» closed
            bet("d", 0.5, 100, opened=6 * DAY, closed=7 * DAY, exit=1.0, state="resolved"),
            bet("e", 0.5, 100, opened=8 * DAY, state="open", mark=0.5),
        ]
        df = built({"w": bets})
        self.assertEqual(df.loc["a", "w_n"], 0)
        self.assertEqual(df.loc["b", "w_n"], 0)        # «a» was still open
        self.assertEqual(df.loc["c", "w_n"], 0)        # closing at the same moment does not count
        self.assertEqual(df.loc["d", "w_n"], 1)        # «a» only; «b» closes later
        self.assertEqual(df.loc["e", "w_n"], 2)        # «a» and «d»
        self.assertAlmostEqual(df.loc["e", "w_hit"], 1.0)

    def test_other_players_do_not_leak(self):
        df = built({"w1": [bet("a", 0.5, 100, 0, DAY, 1.0, "resolved")],
                    "w2": [bet("b", 0.5, 100, 2 * DAY, 3 * DAY, 0.0, "resolved")]})
        self.assertEqual(df.loc["b", "w_n"], 0)

    def test_future_outcome_does_not_change_past_features(self):
        base = [bet("a", 0.5, 100, 0, DAY, 1.0, "resolved"), bet("b", 0.3, 50, 2 * DAY, 9 * DAY, 1.0, "resolved")]
        flipped = [base[0], dict(base[1], exit=0.0)]
        cols = list(dataset.FEATURES)
        x = built({"w": base}).loc["b", cols].astype(float)
        y = built({"w": flipped}).loc["b", cols].astype(float)
        pd.testing.assert_series_equal(x, y)

    def test_size_rel_uses_earlier_stakes_only(self):
        df = built({"w": [bet("a", 0.5, 100, 0), bet("b", 0.5, 400, DAY), bet("c", 0.5, 25, 2 * DAY)]})
        self.assertTrue(np.isnan(df.loc["a", "size_rel"]))
        self.assertAlmostEqual(df.loc["b", "size_rel"], np.log(200) - np.log(50))


if __name__ == "__main__":
    unittest.main()


class PriorTest(unittest.TestCase):
    def test_bands(self):
        from kontur.learn import prior
        self.assertEqual([prior.band(p) for p in (0.05, 0.1, 0.55, 0.65, 0.95)], ["<10", "10-20", "50-65", "65-80", "90+"])

    def test_only_confident_losers_are_skipped(self):
        from kontur.learn import prior
        saved = prior._TABLE
        try:
            prior._TABLE = {"band": {"50-65": {"n": 1000, "events": 500, "mean": -0.05, "se": 0.01},
                                     "<10": {"n": 1000, "events": 500, "mean": -0.15, "se": 0.10},
                                     "35-50": {"n": 100, "events": 50, "mean": -0.30, "se": 0.01}},
                            "topic": {"crypto": {"n": 4000, "events": 500, "mean": -0.08, "se": 0.02}}}
            self.assertEqual(prior.check(0.55)["what"], "по цене 50–65¢")
            self.assertIsNone(prior.check(0.05))                 # lost, but the spread is too wide to be sure
            self.assertIsNone(prior.check(0.40))                 # too few copies
            self.assertEqual(prior.check(0.40, "crypto")["topic"], "crypto")
            self.assertIsNone(prior.check(0.40, "sports"))
        finally:
            prior._TABLE = saved

    def test_shipped_table_loads(self):
        from kontur.learn import prior
        t = prior.table()
        self.assertGreater(t["rows"], 10000)
        self.assertIn("50-65", t["band"])
