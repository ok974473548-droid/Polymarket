"""1.56: the autopilot overview and the candidate list without repeated work; no network."""

import json
import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch

from kontur import db as store
from kontur import polymarket as pm
from kontur import scout
from kontur.autopilot import reporting
from test_selection_windows import NOW, policy, positions, profile


class Base(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        path = str(Path(self.tmp.name) / "k.sqlite3")
        store.init(path)
        self.db = store.connect(path)

    def tearDown(self):
        self.db.close()
        self.tmp.cleanup()


class LeaderOutIndexTest(Base):
    def test_query_uses_covering_index(self):
        plan = " ".join(str(r[-1]) for r in self.db.execute(
            """EXPLAIN QUERY PLAN SELECT 1 FROM copy_events WHERE account_id=? AND leader=? AND side='sell' AND title=?
               AND outcome=? AND at>=? AND status!='filled' LIMIT 1""", (1, "w", "t", "Yes", 0)))
        self.assertIn("copy_events_out", plan)


class CandidatesMemoTest(Base):
    def add(self, wallet, bets, kind="sniper"):
        self.db.execute("INSERT OR REPLACE INTO scout_wallets(wallet, name, sources, added, profiled, kind, metrics) "
                        "VALUES(?,?,?,?,?,?,?)", (wallet, wallet.upper(), "[]", NOW, NOW, kind, json.dumps(profile(bets))))
        self.db.commit()

    def test_same_rows_as_without_memo_and_follows_changes(self):
        self.add("a", positions(30, wins=24, prefix="a"))
        self.add("b", positions(30, wins=10, prefix="b"))
        s = policy()
        scout._cand_memo.clear()
        first = scout.candidates(self.db, s)
        again = scout.candidates(self.db, s)
        self.assertEqual(first, again)
        again[0]["state"] = "x"  # the route writes into rows; the memo must not see it
        self.assertNotIn("state", scout.candidates(self.db, s)[0])
        self.add("b", positions(30, wins=27, prefix="b"))
        self.db.execute("UPDATE scout_wallets SET name='Renamed' WHERE wallet='a'")
        warm = scout.candidates(self.db, s)
        scout._cand_memo.clear()
        self.assertEqual(warm, scout.candidates(self.db, s))
        self.assertIn("Renamed", [r["name"] for r in warm])


class MarketEndsTest(Base):
    def test_each_market_is_asked_once(self):
        asked = []

        def fake(chunk):
            asked.append(list(chunk))
            return {c.lower(): {"endDate": "2030-01-01T00:00:00Z"} for c in chunk}

        with patch.object(pm, "markets_by_condition", side_effect=fake):
            first = reporting._market_ends(self.db, ["c1", "c2"], now=NOW)
            second = reporting._market_ends(self.db, ["c1", "c2", "c3"], now=NOW + 60)
            reporting._market_ends(self.db, ["c1", "c3"], now=NOW + 120)
        self.assertEqual(asked, [["c1", "c2"], ["c3"]])
        self.assertEqual(first["c1"], second["c3"])
        self.assertIsNotNone(second["c2"])

    def test_outage_leaves_dates_empty_and_retries(self):
        with patch.object(pm, "markets_by_condition", side_effect=OSError("down")):
            self.assertEqual(reporting._market_ends(self.db, ["c9"], now=NOW), {"c9": None})
        with patch.object(pm, "markets_by_condition", return_value={"c9": {"endDate": "2030-01-01T00:00:00Z"}}):
            self.assertIsNotNone(reporting._market_ends(self.db, ["c9"], now=NOW + 1)["c9"])


if __name__ == "__main__":
    unittest.main()
