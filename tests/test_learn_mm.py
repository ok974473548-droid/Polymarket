"""Shadow market making (1.53): the queue model, fills, markout and the incremental replay of the tape."""

import json
import tempfile
import time
import unittest
from pathlib import Path

from kontur import compress
from kontur import db as store
from kontur.learn import mm

P = {"min_spread": 0.02, "improve": False, "max_inv": 100.0, "lean": 0.0}


def bk(at, bids, asks):
    return ("book", at, {"bids": [list(x) for x in bids], "asks": [list(x) for x in asks]})


def tr(at, price, size, side):
    return ("trade", at, (price, size, side))


class SimulateTest(unittest.TestCase):
    def test_queue_in_front_fills_first(self):
        tape = [bk(0, [(0.40, 100)], [(0.43, 100)]),
                tr(1, 0.40, 60, "SELL"),          # 60 of the 100 in front go
                tr(2, 0.40, 60, "SELL"),          # 40 more in front, then 20 of ours
                bk(100, [(0.40, 10)], [(0.43, 100)])]
        st, fills = mm.simulate(tape, P)
        self.assertEqual(len(fills), 1)
        self.assertAlmostEqual(fills[0]["shares"], 20)
        self.assertAlmostEqual(st["inv"], 20)
        self.assertAlmostEqual(st["cash"], -8.0)
        self.assertAlmostEqual(fills[0]["markout"], 0.415 - 0.40)   # mid a minute later minus our price

    def test_cancels_in_front_move_us_up(self):
        tape = [bk(0, [(0.40, 100)], [(0.43, 100)]),
                bk(5, [(0.40, 10)], [(0.43, 100)]),   # 90 in front cancelled
                tr(6, 0.40, 15, "SELL"),
                bk(100, [(0.40, 10)], [(0.43, 100)])]
        st, _ = mm.simulate(tape, P)
        self.assertAlmostEqual(st["inv"], 5)

    def test_trade_through_fills_the_rest(self):
        tape = [bk(0, [(0.40, 100)], [(0.43, 100)]), tr(1, 0.39, 1, "SELL"), bk(100, [(0.38, 10)], [(0.41, 10)])]
        st, fills = mm.simulate(tape, P)
        self.assertAlmostEqual(st["inv"], 50)               # the whole $20 at 40¢
        self.assertLess(fills[0]["markout"], 0)             # the price fell after the fill: adverse selection

    def test_no_selling_without_shares_and_no_quotes_in_a_tight_spread(self):
        tape = [bk(0, [(0.40, 100)], [(0.43, 100)]), tr(1, 0.44, 500, "BUY"), bk(2, [(0.40, 100)], [(0.41, 100)]),
                tr(3, 0.39, 500, "SELL")]
        st, _ = mm.simulate(tape, P)
        self.assertEqual(st["inv"], 0)
        self.assertEqual(st["cash"], 0)

    def test_round_trip_earns_the_spread(self):
        tape = [bk(0, [(0.40, 0)], [(0.43, 0)]), tr(1, 0.39, 1, "SELL"),   # bought 50 at 40¢
                bk(2, [(0.40, 0)], [(0.43, 0)]), tr(3, 0.44, 1, "BUY"),    # sold them at 43¢
                bk(100, [(0.40, 0)], [(0.43, 0)])]
        st, fills = mm.simulate(tape, P)
        self.assertAlmostEqual(st["inv"], 0)
        self.assertAlmostEqual(st["cash"], 50 * 0.03)
        self.assertEqual([f["side"] for f in fills], ["buy", "sell"])

    def test_inventory_limit_stops_buying(self):
        p = dict(P, max_inv=15.0)
        tape = [bk(0, [(0.40, 0)], [(0.43, 0)]), tr(1, 0.39, 1, "SELL"), bk(2, [(0.40, 0)], [(0.43, 0)]),
                tr(3, 0.39, 1, "SELL")]
        st, _ = mm.simulate(tape, p)
        self.assertAlmostEqual(st["inv"], 50)               # $20 bought once; with $20 held no new bid

    def test_candidates(self):
        now = time.time()
        ev = {"slug": "e", "title": "E", "end": "", "contracts": [
            {"condition": "0x1", "question": "Will X?", "closed": False, "accepting": True, "best_bid": 0.40, "best_ask": 0.42,
             "end": time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime(now + 5 * 86400)), "volume24h": 1000,
             "outcomes": [{"token": "7"}]},
            {"condition": "0x2", "question": "Wide", "closed": False, "accepting": True, "best_bid": 0.40, "best_ask": 0.50,
             "end": "", "volume24h": 9000, "outcomes": [{"token": "8"}]},
            {"condition": "0x3", "question": "Bitcoin Up or Down - 5 minute", "closed": False, "accepting": True,
             "best_bid": 0.40, "best_ask": 0.41, "end": "", "volume24h": 9000, "outcomes": [{"token": "9"}]}]}
        self.assertEqual([c["token"] for c in mm.candidates([ev], now)], ["7"])


class RunTest(unittest.TestCase):
    def setUp(self):
        self.dir = tempfile.TemporaryDirectory()
        path = str(Path(self.dir.name) / "t.sqlite3")
        store.init(path)
        self.db = store.connect(path)
        self.db.execute("INSERT INTO mm_markets(token, condition, question, cat, end_ts, picked, active) VALUES('7','0x1','Q','politics',NULL,0,1)")

    def tearDown(self):
        self.db.close()
        self.dir.cleanup()

    def put(self, rows):
        for kind, at, data in rows:
            if kind == "book":
                data = {"a": data["asks"], "b": data["bids"]}
            self.db.execute("INSERT INTO book_tape(token, at, kind, data) VALUES('7',?,?,?)",
                            (at, kind, compress.pack(json.dumps(data).encode(), 6)))

    def test_incremental_equals_one_pass(self):
        t0 = time.time() - 3 * 3600
        tape = [bk(t0, [(0.40, 0)], [(0.43, 0)]), tr(t0 + 1, 0.39, 1, "SELL"), bk(t0 + 100, [(0.40, 0)], [(0.43, 0)]),
                tr(t0 + 200, 0.44, 1, "BUY"), bk(t0 + 400, [(0.41, 0)], [(0.44, 0)])]
        self.put(tape[:3])
        mm.run(self.db, now=t0 + 150)
        self.put(tape[3:])
        mm.run(self.db, now=t0 + 3600)
        one, _ = mm.simulate(tape, mm.VARIANTS["join"])
        st = json.loads(self.db.execute("SELECT state FROM mm_state WHERE variant='join'").fetchone()[0])
        self.assertAlmostEqual(st["cash"], one["cash"])
        self.assertAlmostEqual(st["inv"], one["inv"])
        fills = self.db.execute("SELECT side, markout FROM mm_fills WHERE variant='join' ORDER BY at").fetchall()
        self.assertEqual([f[0] for f in fills], ["buy", "sell"])
        self.assertTrue(all(f[1] is not None for f in fills))
        rep = {r["variant"]: r for r in mm.report(self.db)["variants"]}
        self.assertAlmostEqual(rep["join"]["pnl"], 50 * 0.03, places=6)
        self.assertEqual(rep["join"]["fills"], 2)

    def test_trim_keeps_tape_not_yet_replayed(self):
        now = time.time()
        old = now - 5 * 86400
        self.put([bk(old, [(0.40, 1)], [(0.43, 1)]), bk(now - 100, [(0.40, 1)], [(0.43, 1)])])
        self.db.execute("INSERT INTO mm_state(variant, token, state, through) VALUES('join','7','{}',?)", (old - 1,))
        mm.trim_tape(self.db, now)
        self.assertEqual(self.db.execute("SELECT COUNT(*) FROM book_tape").fetchone()[0], 2)   # not replayed yet
        self.db.execute("UPDATE mm_state SET through=?", (now - 50,))
        mm.trim_tape(self.db, now)
        self.assertEqual(self.db.execute("SELECT COUNT(*) FROM book_tape").fetchone()[0], 1)   # older than 3 days goes


if __name__ == "__main__":
    unittest.main()
