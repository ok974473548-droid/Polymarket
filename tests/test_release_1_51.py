"""1.51: linked wallets, behavioural profile, event analytics, other venues («вилки») and portfolios on other venues.

All pure parts on fixed data — no network."""

import os
import tempfile
import time
import unittest
from unittest.mock import patch

from kontur import analytics, arb, behaviour, external, links
from kontur import db as store

_TMP = tempfile.TemporaryDirectory()


def temp_db():
    path = os.path.join(_TMP.name, f"t{time.monotonic_ns()}.sqlite3")
    store.init(path)
    return path

ME = "0x" + "a" * 40
TWIN = "0x" + "b" * 40
CROWD = "0x" + "c" * 40


def trade(wallet, ts, *, token="t1", side="BUY", cond="c1", tx="", size=10, price=0.5, title="Q"):
    return {"proxy_wallet": wallet, "timestamp": ts, "token_id": token, "side": side, "condition_id": cond,
            "transaction_hash": tx, "size": size, "price": price, "title": title, "outcome": "Yes"}


class LinksTest(unittest.TestCase):
    def test_same_side_near_in_time_and_counterparty(self):
        mine = [trade(ME, 1000, tx="0x1"), trade(ME, 5000, token="t2", cond="c2", tx="0x2")]
        markets = {
            "c1": [trade(TWIN, 1100), trade(CROWD, 1000 + 3600), trade(CROWD, 2000, tx="0x1", side="SELL")],
            "c2": [trade(TWIN, 5050, token="t2", cond="c2")],
        }
        out = links.match(ME, mine, markets)
        self.assertEqual(out[TWIN]["same"], 2)
        self.assertEqual(out[TWIN]["markets"], {"c1", "c2"})
        self.assertEqual(out[TWIN]["closest"], 50)
        self.assertEqual(out[CROWD]["counter"], 1)              # the other side of my fill
        self.assertEqual(out[CROWD]["same"], 0)                 # an hour later and the opposite side: not "near"
        self.assertNotIn(ME, out)

    def test_busy_market_weighs_less(self):
        mine = [trade(ME, 1000)]
        quiet = links.match(ME, mine, {"c1": [trade(TWIN, 1001)]})
        busy = links.match(ME, mine, {"c1": [trade(TWIN, 1001)] + [trade("0x%040x" % i, 99999) for i in range(300)]})
        self.assertGreater(quiet[TWIN]["weight"], busy[TWIN]["weight"])

    def test_levels(self):
        self.assertEqual(links.level(0.5, 0, True, 100), "strong")          # common funder
        self.assertEqual(links.level(0.5, 20, False, 100), "strong")        # 20% of fills against one wallet
        self.assertEqual(links.level(0.5, 4, False, 1000), "weak")          # a market maker meets everyone now and then
        self.assertEqual(links.level(1.6, 0, False, 100), "medium")
        self.assertGreater(links.score(3, 2, 0, False), links.score(1, 2, 0, False))


class BehaviourTest(unittest.TestCase):
    def test_profile_and_labels(self):
        now = 1_800_000_000
        positions = [{"event_slug": "e1", "title": "Bitcoin above 100k", "avg_price": 0.1, "total_size": 1000,
                      "status": "CLOSED", "first_entry_at": now - 86400 * 3, "last_event_at": now - 86400},
                     {"event_slug": "e2", "title": "Ethereum above 5k", "avg_price": 0.15, "total_size": 500,
                      "status": "OPEN", "current_value": 60},
                     {"event_slug": "e3", "title": "Who wins?", "avg_price": 0.9, "total_size": 10, "status": "OPEN",
                      "current_value": 9}]
        trades = [{"timestamp": now - i * 3600, "side": "BUY", "size": 100, "price": 0.1} for i in range(48)]
        p = behaviour.profile(positions, trades, {"e1": "crypto", "e2": "crypto", "e3": "sports"}, now=now)
        self.assertAlmostEqual(p["money"], 100 + 75 + 9)
        self.assertEqual(p["topics"][0]["category"], "crypto")
        self.assertGreater(p["price"]["mix"]["longshot"], 0.9)
        self.assertAlmostEqual(p["pace"]["per_day"], 48 / (47 / 24), places=3)
        self.assertEqual(p["sell_share"], 0)
        self.assertAlmostEqual(p["hold_days"], 2)
        labels = [s["label"] for s in p["style"]]
        self.assertIn("Охотник за дешёвыми исходами", labels)
        self.assertIn("Частый трейдер", labels)
        self.assertIn("Держит до развязки", labels)

    def test_cost_uses_bought_shares_not_the_remainder(self):
        # total_cost_usdc of a closed position is the cost of what is left (0); money in = avg × shares bought
        self.assertEqual(behaviour.cost_of({"avg_price": 0.4, "total_size": 50, "total_cost_usdc": 0}), 20)

    def test_empty(self):
        p = behaviour.profile([], [], {})
        self.assertEqual(p["money"], 0)
        self.assertEqual(p["style"], [])


class FlowTest(unittest.TestCase):
    def test_flow_by_outcome_last_day(self):
        now = 1_800_000_000
        rows = [trade(ME, now - 60, size=100, price=0.6), trade(TWIN, now - 120, size=50, price=0.6, side="SELL"),
                trade(CROWD, now - 90000, size=1000, price=0.5)]          # older than a day: not counted
        f = analytics.flow_of(rows, now=now)
        r = f["rows"][0]
        self.assertEqual((r["bought"], r["sold"], r["net"], r["buyers"], r["trades"]), (60.0, 30.0, 30.0, 1, 2))
        self.assertEqual(f["total"], 90.0)
        self.assertEqual(f["hours"], 24.0)

    def test_mood(self):
        self.assertEqual(analytics._mood(10), "Крайний страх")
        self.assertEqual(analytics._mood(50), "Нейтрально")
        self.assertEqual(analytics._mood(80), "Крайняя жадность")


def pm_row(title, label="", yes_ask=0.40, yes_bid=0.38, end=None, fee=0.0):
    return {"venue": "polymarket", "id": "0x" + str(abs(hash(title + label)))[:10], "event": title, "slug": "s",
            "title": title, "label": label, "yes_ask": yes_ask, "yes_bid": yes_bid, "no_ask": round(1 - yes_bid, 4),
            "no_bid": round(1 - yes_ask, 4), "fee_rate": fee, "fee_exp": 1, "volume24": 0, "end": end, "image": ""}


def k_row(title, label="", yes_ask=0.45, no_ask=0.57, end=None):
    return {"venue": "kalshi", "id": "K-" + title[:8] + label, "event": title, "title": title, "label": label,
            "yes_ask": yes_ask, "yes_bid": yes_ask - 0.02, "no_ask": no_ask, "no_bid": no_ask - 0.02,
            "volume": 5000, "volume24": 10, "end": end, "url": ""}


class ArbTest(unittest.TestCase):
    def test_tokens(self):
        t = arb.tokens("Will the price of Solana be above $60 on December 8?")
        self.assertTrue({"solana", "above", "n60", "dec", "n8"} <= t)
        self.assertNotIn("will", t)
        self.assertIn("n100000", arb.tokens("Bitcoin above 100k"))

    def test_same_question_matches_and_other_questions_do_not(self):
        end = time.time() + 86400 * 300
        pms = [pm_row("Will Mark Kelly win the 2028 Democratic presidential nomination?", "Mark Kelly", end=end),
               pm_row("Will Liverpool finish in the top 4 of the 2026-27 English Premier League?", "Liverpool", end=end),
               pm_row("Will Marco Rubio leave the Trump administration before 2027?", "Marco Rubio", end=end)]
        others = [k_row("Will Mark Kelly be the Democratic Presidential nominee in 2028?", "Mark Kelly", end=end),
                  k_row("Will Liverpool win the English Premier League?", "Liverpool", end=end),
                  k_row("Will Marco Rubio leave the Trump administration before Jul 1, 2027?", "Marco Rubio", end=end),
                  k_row("Will Jared Polis be the Democratic nominee for the Senate in Colorado?", "Jared Polis", end=end)]
        got = {(p["label"], o["label"]) for p, o, _ in arb.match(pms, others)}
        self.assertEqual(got, {("Mark Kelly", "Mark Kelly")})   # «top 4» ≠ «win», «before 2027» ≠ «before Jul 1»

    def test_far_end_dates_do_not_match(self):
        now = time.time()
        pms = [pm_row("Will Lazio win the Serie A?", "Lazio", end=now + 86400 * 100)]
        others = [k_row("Will Lazio win the Serie A?", "Lazio", end=now + 86400 * 500)]
        self.assertEqual(arb.match(pms, others), [])

    def test_pair_finds_a_sure_pair_with_fees(self):
        end = time.time() + 86400 * 60
        p = pm_row("Q", yes_ask=0.40, yes_bid=0.39, end=end)
        o = k_row("Q", yes_ask=0.62, no_ask=0.50, end=end)
        r = arb.pair(p, o, 0.9)
        # «Да» here 0.40 + «Нет» on Kalshi 0.50 + its fee 0.07·0.5·0.5 = 0.9175 < 1
        self.assertEqual(r["arb"]["side"], "yes_pm")
        self.assertAlmostEqual(r["arb"]["cost"], 0.9175, places=4)
        self.assertAlmostEqual(r["arb"]["profit"], 0.0825, places=4)
        self.assertGreater(r["arb"]["annual"], r["arb"]["pct"])
        self.assertAlmostEqual(r["gap"], 0.395 - 0.61, places=4)

    def test_no_pair_when_cost_is_a_dollar_or_more(self):
        r = arb.pair(pm_row("Q", yes_ask=0.50, yes_bid=0.49), k_row("Q", yes_ask=0.52, no_ask=0.50), 0.9)
        self.assertIsNone(r["arb"])

    def test_tiny_pair_is_not_a_fork(self):
        r = arb.pair(pm_row("Q", yes_ask=0.01, yes_bid=0.009), k_row("Q", yes_ask=0.02, no_ask=0.985), 0.9)
        self.assertIsNone(r["arb"])                              # 0.5% minimum

    def test_snapshot_filters(self):
        db = store.connect(temp_db())
        rows = [arb.pair(pm_row("A", yes_ask=0.40, yes_bid=0.39), k_row("A", yes_ask=0.62, no_ask=0.50), 0.9),
                arb.pair(pm_row("B", yes_ask=0.50, yes_bid=0.49), k_row("B", yes_ask=0.52, no_ask=0.50), 0.7)]
        arb._finish(db, rows, {"polymarket": 2, "kalshi": 2}, [], time.time(), False)
        self.assertEqual(arb.snapshot(db, only="arb")["total"], 1)
        self.assertEqual(arb.snapshot(db)["arbs"], 1)
        self.assertEqual(arb.snapshot(db, min_match=0.8)["total"], 1)

    def test_empty_snapshot_says_it_is_coming(self):
        db = store.connect(temp_db())
        self.assertEqual(arb.snapshot(db)["rows"], [])


class ExternalTest(unittest.TestCase):
    LIMITLESS = {"clob": [
        {"market": {"slug": "btc-daily", "title": "BTC Up or Down Daily", "closed": False, "winningOutcomeIndex": None,
                    "expirationDate": "2026-12-08T17:00:00.000Z", "imageUrl": ""},
         "latestTrade": {"latestYesPrice": 0.486012, "latestNoPrice": 0.513988},
         "positions": {"no": {"cost": "1540580", "fillPrice": "512501", "marketValue": "1545048", "realisedPnl": "0"},
                       "yes": {"cost": "0", "fillPrice": "0", "marketValue": "0", "realisedPnl": "0"}},
         "tokensBalance": {"no": "3006000", "yes": "0"}},
        {"market": {"slug": "eth-15", "title": "ETH 15 Min", "closed": True, "winningOutcomeIndex": 1},
         "latestTrade": {}, "positions": {"no": {"cost": "2130000", "fillPrice": "710500", "marketValue": "2220000"}},
         "tokensBalance": {"no": "3000000", "yes": "400"}}]}

    def test_limitless_rows(self):
        rows = external.limitless_rows(self.LIMITLESS)
        self.assertEqual(len(rows), 2)                           # the 0.0004 «Да» share is dust
        live, settled = rows
        self.assertEqual((live["outcome"], live["shares"], live["cost"], live["value"]), ("Нет", 3.006, 1.54, 1.55))
        self.assertEqual((settled["price"], settled["value"], settled["pnl"]), (1.0, 3.0, 0.87))   # «Нет» won: $1 a share

    def test_polymarket_rows(self):
        rows = external.polymarket_rows([{"title": "T", "outcome": "Yes", "current_size": 10, "avg_price": 0.3,
                                          "current_price": 0.5, "current_value": 5, "event_slug": "e"},
                                         {"title": "dust", "current_size": 0.001}])
        self.assertEqual(len(rows), 1)
        self.assertEqual((rows[0]["cost"], rows[0]["pnl"]), (3.0, 2.0))

    def test_add_list_remove(self):
        db = store.connect(temp_db())
        db.execute("INSERT INTO users(id, username, pw_hash, pw_salt, created) VALUES(7, 'u', 'x', 'x', 0)")
        with self.assertRaises(ValueError):
            external.add(db, 7, {"venue": "kalshi", "address": ME})
        with self.assertRaises(ValueError):
            external.add(db, 7, {"venue": "polymarket", "address": "0x123"})
        fake = {"data": {"rows": [], "value": 1.5, "cost": 1.0, "pnl": 0.5, "at": 1}, "error": None, "stale": False}
        with patch.object(external, "positions", return_value=fake):
            got = external.add(db, 7, {"venue": "limitless", "address": ME.upper().replace("0X", "0x"), "label": "Мой"})
            self.assertEqual(len(got["wallets"]), 1)
            self.assertEqual(got["wallets"][0]["address"], ME)
            self.assertEqual(got["total"]["value"], 1.5)
            external.add(db, 7, {"venue": "limitless", "address": ME})            # the same twice — once
            self.assertEqual(len(external.listing(db, 7)["wallets"]), 1)
            self.assertEqual(external.listing(db, 8)["wallets"], [])              # someone else's list is empty
            external.remove(db, 7, {"id": got["wallets"][0]["id"]})
            self.assertEqual(external.listing(db, 7)["wallets"], [])


if __name__ == "__main__":
    unittest.main()
