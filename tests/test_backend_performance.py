"""Regression coverage for source response budgets, cache fan-out and event crawl progress."""

import gzip
import json
import sqlite3
import tempfile
import threading
import time
import unittest
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path
from unittest.mock import Mock, patch
from urllib.parse import parse_qs, urlsplit

import app
from kontur import db as store
from kontur import state as svc
from kontur import auth, autopilot, copytrade, net, search, trading
from kontur import polymarket as pm
from test_trading import Base, COND, YES


class SourceBudgetTests(unittest.TestCase):
    def pool(self, body, declared=None, encoding=None):
        """A urllib3 pool (1.54) whose answer has this body; read(n) gives at most n bytes like a stream."""
        response = Mock(status=200)
        response.headers = {k: v for k, v in {"Content-Length": declared, "Content-Encoding": encoding}.items() if v}
        response.read.side_effect = lambda limit, decode_content=False: body[:limit]
        pool = Mock(num_connections=0)
        pool.urlopen.return_value = response
        return pool, response

    def test_chunked_response_is_bounded_before_buffering(self):
        pool, response = self.pool(b"x" * 1000)
        with patch.object(net, "_pool", return_value=pool):
            with self.assertRaises(net.ResponseTooLarge):
                net.get("https://source.example/events", limit=100)
        response.read.assert_called_once_with(101, decode_content=False)
        response.close.assert_called_once()
        response.release_conn.assert_not_called()

    def test_declared_oversize_does_not_download_body(self):
        pool, response = self.pool(b"x" * 1000, declared="1000")
        with patch.object(net, "_pool", return_value=pool):
            with self.assertRaises(net.ResponseTooLarge):
                net.get("https://source.example/events", limit=100)
        response.read.assert_not_called()

    def test_compressed_response_has_an_independent_plain_limit(self):
        wire = gzip.compress(b"x" * 10000)
        pool, response = self.pool(wire, declared=str(len(wire)), encoding="gzip")
        with patch.object(net, "_pool", return_value=pool):
            with self.assertRaises(net.ResponseTooLarge):
                net.get("https://source.example/events", limit=100)
        response.read.assert_called_once_with(101, decode_content=False)

    def test_exact_budget_is_valid_and_connection_is_reused(self):
        pool, response = self.pool(b"x" * 100, declared="100")
        with patch.object(net, "_pool", return_value=pool):
            self.assertEqual(net.get("https://source.example/events", limit=100)[2], b"x" * 100)
        response.release_conn.assert_called_once()
        response.close.assert_not_called()

    def test_network_failure_is_net_error(self):
        from urllib3.exceptions import MaxRetryError
        pool = Mock(num_connections=0)
        pool.urlopen.side_effect = MaxRetryError(None, "/events", "reset")
        with patch.object(net, "_pool", return_value=pool):
            with self.assertRaises(net.NetError):
                net.get("https://source.example/events")

    def test_pagination_can_distinguish_size_failure_from_network_failure(self):
        with patch.object(net, "get", side_effect=net.ResponseTooLarge()):
            with self.assertRaises(pm.ResponseTooLarge):
                pm.fetch("https://source.example/events")


class DatabaseTest(unittest.TestCase):
    def setUp(self):
        self.directory = tempfile.TemporaryDirectory()
        self.path = str(Path(self.directory.name) / "test.sqlite3")
        store.init(self.path)
        self.db = store.connect(self.path)

    def tearDown(self):
        self.db.close()
        self.directory.cleanup()


class CacheConcurrencyTests(DatabaseTest):
    def concurrent(self, count, loader):
        entered, release = threading.Event(), threading.Event()
        barrier = threading.Barrier(count)
        initial = pm.cache_status()["coalesced"]
        calls = []

        def load():
            calls.append(1)
            entered.set()
            if not release.wait(3):
                raise AssertionError("cache test failed to release its loader")
            return loader()

        def request():
            db = store.connect(self.path)
            try:
                barrier.wait(timeout=3)
                return pm.cached(db, "shared", 60, load)
            finally:
                db.close()

        with ThreadPoolExecutor(max_workers=count) as pool:
            futures = [pool.submit(request) for _ in range(count)]
            self.assertTrue(entered.wait(3))
            deadline = time.monotonic() + 3
            while pm.cache_status()["coalesced"] - initial < count - 1 and time.monotonic() < deadline:
                release.wait(0.002)
            release.set()
            results = [future.result(timeout=3) for future in futures]
        self.assertEqual(len(calls), 1)
        return results

    def test_eight_identical_misses_make_one_upstream_call_with_owned_results(self):
        results = self.concurrent(8, lambda: {"rows": [{"price": 0.5}]})
        self.assertTrue(all(result["data"] == results[0]["data"] for result in results))
        results[0]["data"]["rows"][0]["price"] = 0.9
        self.assertEqual(results[1]["data"]["rows"][0]["price"], 0.5)
        with patch.object(pm, "fetch", side_effect=AssertionError("fresh data must not load")):
            self.assertEqual(pm.cached(self.db, "shared", 60, pm.fetch)["data"]["rows"][0]["price"], 0.5)

    def test_refresh_failure_coalesces_and_retains_stale_stamp(self):
        self.db.execute("INSERT INTO cache VALUES(?,?,?)", ("shared", time.time() - 120, '{"old":true}'))
        stamp = self.db.execute("SELECT stamp FROM cache WHERE key='shared'").fetchone()[0]

        def fail():
            raise pm.UpstreamError("source offline")

        results = self.concurrent(4, fail)
        self.assertTrue(all(result["stale"] and result["fetched"] == stamp for result in results))
        self.assertEqual(results[0]["error"], "source offline")
        self.assertEqual(pm.cache_status()["inflight"], 0)
        self.assertEqual(pm.cached(self.db, "shared", 60, lambda: {"new": True})["data"], {"new": True})

    def test_an_explicit_transaction_does_not_join_another_writer(self):
        with store.tx(self.db):
            self.assertEqual(pm.cached(self.db, "inside-tx", 60, lambda: {"ok": True})["data"], {"ok": True})
        self.assertEqual(pm.cache_status()["inflight"], 0)

    def test_failed_cold_load_does_not_leave_a_stuck_flight(self):
        with self.assertRaises(pm.UpstreamError):
            pm.cached(self.db, "cold", 60, lambda: (_ for _ in ()).throw(pm.UpstreamError("offline")))
        self.assertEqual(pm.cache_status()["inflight"], 0)
        self.assertEqual(pm.cached(self.db, "cold", 60, lambda: "recovered")["data"], "recovered")

    def test_different_databases_never_share_a_result(self):
        a = sqlite3.connect(":memory:")
        b = sqlite3.connect(":memory:")
        try:
            for connection in (a, b):
                connection.row_factory = sqlite3.Row
                connection.execute("CREATE TABLE cache(key TEXT PRIMARY KEY, stamp REAL, body TEXT)")
            self.assertEqual(pm.cached(a, "same-key", 60, lambda: "A")["data"], "A")
            self.assertEqual(pm.cached(b, "same-key", 60, lambda: "B")["data"], "B")
        finally:
            a.close()
            b.close()


def source_event(index, **kw):
    return {"slug": f"event-{index}", "title": f"Event {index}", "markets": [], **kw}


class CrawlProgressTests(DatabaseTest):
    def state(self):
        return json.loads(svc.get(self.db, "search:crawl", "{}"))

    def test_size_reduction_does_not_skip_unread_events(self):
        calls = []

        def fetch(url, **_):
            q = parse_qs(urlsplit(url).query)
            size, offset = int(q["limit"][0]), int(q["offset"][0])
            calls.append((size, offset))
            if size > 12:
                raise pm.ResponseTooLarge("large")
            return [source_event(i) for i in range(offset, offset + size)]

        with patch.object(pm, "fetch", side_effect=fetch):
            self.assertEqual(search.index_events_page(self.db, now=1000), 12)
            self.assertEqual(search.index_events_page(self.db, now=1020), 12)
        self.assertEqual(calls, [(50, 0), (25, 0), (12, 0), (12, 12)])
        self.assertEqual(self.state()["offset"], 24)
        self.assertEqual(self.db.execute("SELECT COUNT(*) FROM search_items").fetchone()[0], 24)

    def test_failed_source_keeps_cursor_and_backs_off(self):
        svc.put(self.db, "search:crawl", json.dumps({"page": 4}))
        with patch.object(pm, "fetch", side_effect=pm.UpstreamError("offline")) as fetch:
            with self.assertRaises(pm.UpstreamError):
                search.index_events_page(self.db, now=1000)
            self.assertEqual(search.index_events_page(self.db, now=1001), 0)
            with self.assertRaises(pm.UpstreamError):
                search.index_events_page(self.db, now=1020)
            self.assertEqual(search.index_events_page(self.db, now=1040), 0)
        self.assertEqual(fetch.call_count, 2)
        self.assertEqual((self.state()["offset"], self.state()["retry_at"]), (200, 1060))
        self.assertEqual(search.status(self.db)["crawl"]["error"], "offline")

    def test_malformed_response_does_not_complete_a_cycle(self):
        with patch.object(pm, "fetch", return_value={"error": "shape changed"}):
            with self.assertRaises(pm.UpstreamError):
                search.index_events_page(self.db, now=1000)
        self.assertNotIn("cycle", self.state())
        self.assertEqual(self.state()["offset"], 0)

    def test_end_of_top_events_still_scans_the_newest(self):
        with patch.object(pm, "fetch", return_value=[source_event(1)]):
            search.index_events_page(self.db, now=1000)
        self.assertEqual((self.state()["order"], self.state()["offset"]), ("startDate", 0))
        with patch.object(pm, "fetch", return_value=[]):
            search.index_events_page(self.db, now=1020)
        self.assertEqual((self.state()["order"], self.state()["cycle"]), ("volume24hr", 1020))

    def test_single_huge_event_metadata_is_explicit_and_crawl_continues(self):
        calls = []

        def fetch(url, **_):
            q = parse_qs(urlsplit(url).query)
            calls.append(q)
            if q.get("include_markets") != ["false"]:
                raise pm.ResponseTooLarge("large")
            return [source_event(0)]

        with patch.object(pm, "fetch", side_effect=fetch):
            self.assertEqual(search.index_events_page(self.db, now=1000), 1)
        self.assertEqual(self.state()["offset"], 1)
        self.assertEqual(search.status(self.db)["incomplete_events"], 1)
        data = json.loads(self.db.execute("SELECT data FROM search_items WHERE key='event-0'").fetchone()[0])
        self.assertTrue(data["details_incomplete"])
        self.assertEqual(calls[-1]["include_markets"], ["false"])

    def test_invalid_or_closed_rows_still_advance_source_offset(self):
        svc.put(self.db, "search:crawl", json.dumps({"batch_size": 2}))
        with patch.object(pm, "fetch", return_value=[source_event(0, closed=True), {"slug": "bad slug"}]):
            self.assertEqual(search.index_events_page(self.db, now=1000), 0)
        self.assertEqual((self.state()["order"], self.state()["offset"]), ("volume24hr", 2))

    def test_batch_size_recovers_after_a_large_event_without_skipping_rows(self):
        svc.put(self.db, "search:crawl", json.dumps({"batch_size": 1}))
        offsets = []

        def fetch(url, **_):
            q = parse_qs(urlsplit(url).query)
            size, offset = int(q["limit"][0]), int(q["offset"][0])
            offsets.append((size, offset))
            return [source_event(i) for i in range(offset, offset + size)]

        with patch.object(pm, "fetch", side_effect=fetch):
            for now in (1000, 1020, 1040, 1060):
                search.index_events_page(self.db, now=now)
        self.assertEqual(offsets, [(1, 0), (1, 1), (1, 2), (2, 3)])
        self.assertEqual(self.state()["offset"], 5)

    def test_metadata_fallback_preserves_prior_price_filters_and_search_terms(self):
        raw = source_event(0, markets=[{
            "conditionId": "0x" + "a" * 64, "question": "Candidate Bardella", "groupItemTitle": "Bardella",
            "outcomes": '["Yes", "No"]', "outcomePrices": '["0.3", "0.7"]', "clobTokenIds": '["1", "2"]',
        }])
        search.index_event(self.db, pm.event(raw))
        metadata = pm.event(source_event(0))
        metadata["details_incomplete"] = True
        search.index_event(self.db, metadata)
        row = self.db.execute("SELECT id, data FROM search_items WHERE key='event-0'").fetchone()
        data = json.loads(row["data"])
        self.assertEqual(data["prices"], [0.3])
        self.assertEqual(data["count"], 1)
        body = self.db.execute("SELECT body FROM search_fts WHERE rowid=?", (row["id"],)).fetchone()[0]
        self.assertIn("Bardella", body)
        search.index_event(self.db, pm.event(raw))
        restored = json.loads(self.db.execute("SELECT data FROM search_items WHERE key='event-0'").fetchone()[0])
        self.assertNotIn("details_incomplete", restored)


class AccountsSummaryTests(Base):
    def test_authentication_is_required(self):
        with self.assertRaises(app.HttpError) as error:
            app.call_route(self.db, "GET", "/api/accounts/summary", {}, {}, None, None)
        self.assertEqual(error.exception.status, 401)

    def test_summary_is_read_only_and_does_not_initialize_autopilot(self):
        before = self.db.total_changes
        result = app.call_route(self.db, "GET", "/api/accounts/summary", {}, {}, {"id": self.uid}, None)
        self.assertEqual(result, {"accounts": [trading.summary(self.db, self.uid, self.acc["id"])],
                                  "autopilot_account_id": None})
        self.assertEqual(self.db.total_changes, before)
        self.assertFalse(self.db.in_transaction)
        self.assertIsNone(autopilot.account_id(self.db, self.uid))

    def test_each_owned_account_once_and_totals_match_existing_formulas(self):
        profile = copytrade.create_profile(self.db, self.uid, "Copy")
        auto = autopilot.ensure_account(self.db, self.uid)
        trading.transfer_from_main(self.db, self.uid, profile["id"], 300)
        trading.transfer_from_main(self.db, self.uid, auto, 200)
        trading.place(self.db, self.uid, {"side": "buy", "type": "limit", "condition": COND,
                                        "token": YES, "shares": 50, "price": 0.30})
        other = auth.create_user(self.db, "other", "password123")
        foreign = copytrade.create_profile(self.db, other, "Private")
        expected = [trading.summary(self.db, self.uid, aid) for aid in (self.acc["id"], profile["id"], auto)]
        before = self.db.total_changes
        with patch.object(autopilot.views, "overview", side_effect=AssertionError("no roster needed")), \
             patch.object(pm, "fetch", side_effect=AssertionError("no upstream calls")):
            result = app.call_route(self.db, "GET", "/api/accounts/summary", {"id": [str(foreign["id"])]}, {}, {"id": self.uid}, None)
        self.assertEqual(result["accounts"], expected)
        self.assertEqual(result["autopilot_account_id"], auto)
        self.assertEqual(len({account["id"] for account in result["accounts"]}), 3)
        self.assertAlmostEqual(sum(account["total"] for account in result["accounts"]), 1000)
        self.assertGreater(result["accounts"][0]["reserved"], 0)
        self.assertEqual(self.db.total_changes, before)

    def test_foreign_autopilot_reference_is_not_exposed(self):
        other = auth.create_user(self.db, "other", "password123")
        foreign = autopilot.ensure_account(self.db, other)
        svc.ap_set(self.db, self.uid, account_id=foreign)
        result = app.account_summaries(self.db, self.uid)
        self.assertIsNone(result["autopilot_account_id"])
        self.assertNotIn(foreign, {account["id"] for account in result["accounts"]})

    def test_activity_rows_have_unique_stable_ids_for_background_updates(self):
        trading.deposit(self.db, self.uid, self.acc["id"], 25)
        trading.deposit(self.db, self.uid, self.acc["id"], 25)
        result = app.call_route(self.db, "GET", "/api/account/activity", {"id": [str(self.acc["id"])]}, {}, {"id": self.uid}, None)
        ids = [row["id"] for row in result]
        self.assertGreaterEqual(len(ids), 3)
        self.assertEqual(ids, sorted(set(ids), reverse=True))
        reread = trading.activity(self.db, self.uid, self.acc["id"])
        self.assertEqual(ids, [row["id"] for row in reread])


if __name__ == "__main__":
    unittest.main()
