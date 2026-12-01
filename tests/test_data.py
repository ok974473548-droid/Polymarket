"""News parsing, trader statistics, rating listing and HTTP routes (Polymarket calls are mocked)."""
import json
import os
import tempfile
import threading
import time
import unittest
import urllib.error
import urllib.request
from http.server import ThreadingHTTPServer
from pathlib import Path
from unittest.mock import patch

import app
from kontur import db as store
from kontur import news, traders
from kontur import polymarket as pm

GOOGLE = b"""<?xml version="1.0"?><rss><channel>
<item><title>Fed holds rates steady - Reuters</title><link>https://news.google.com/a</link><pubDate>Mon, 23 Nov 2026 10:00:00 GMT</pubDate><source url="https://reuters.com">Reuters</source></item>
<item><title>No link item</title><link>javascript:alert(1)</link></item>
</channel></rss>"""
BING = b"""<?xml version="1.0"?><rss xmlns:News="https://www.bing.com/news/search?q=x&amp;format=rss"><channel>
<item><title>Bitcoin tops $100k</title><link>http://www.bing.com/news/apiclick.aspx?ref=FexRss&amp;url=https%3a%2f%2fexample.com%2fbtc</link><pubDate>Mon, 23 Nov 2026 09:00:00 GMT</pubDate><News:Source>CoinDesk</News:Source></item>
</channel></rss>"""


def wrap(data):
    return {"data": data, "fetched": time.time(), "stale": False, "error": None}


class NewsTest(unittest.TestCase):
    def test_google_title_source_split(self):
        items = news._parse(GOOGLE, "Google News")
        self.assertEqual(len(items), 1)
        self.assertEqual(items[0]["title"], "Fed holds rates steady")
        self.assertEqual(items[0]["source"], "Reuters")
        self.assertIsNotNone(items[0]["at"])

    def test_bing_link_unwrapped(self):
        items = news._parse(BING, "Bing News")
        self.assertEqual(items[0]["link"], "https://example.com/btc")
        self.assertEqual(items[0]["source"], "CoinDesk")

    def test_bad_xml(self):
        self.assertEqual(news._parse(b"<html>", "Google News"), [])

    def test_query_strips_noise(self):
        self.assertTrue(news.query_for("Fed Decision in December?"))


class SeriesTest(unittest.TestCase):
    def test_streak_and_changes(self):
        day = 86400
        pts = [{"t": i * day, "pnl": 100.0 * i, "volume": 1000.0 * i} for i in range(40)]
        pts[-1]["pnl"] = pts[-2]["pnl"] - 50  # last day is a loss
        pnl15, eff, streak = traders._series_stats(pts)
        self.assertAlmostEqual(pnl15, pts[-1]["pnl"] - pts[-16]["pnl"])
        self.assertEqual(streak, -1)
        self.assertAlmostEqual(eff, (pts[-1]["pnl"] - pts[-31]["pnl"]) / (pts[-1]["volume"] - pts[-31]["volume"]) * 100)

    def test_rising_streak(self):
        pts = [{"t": i * 86400, "pnl": float(i)} for i in range(8)]
        self.assertEqual(traders._series_stats(pts)[2], 7)

    def test_too_short(self):
        self.assertEqual(traders._series_stats([{"t": 0, "pnl": 1}]), (None, None, None))

    def test_tags(self):
        tags = traders.tags_for({"networth": 2e6, "win_rate": 75, "positions": 80, "active": 120, "streak": 6}, rank=3)
        self.assertEqual(set(tags), {"whale", "sniper", "active", "hot", "top10"})


BOARD = [{"rank": i + 1, "wallet": "0x" + f"{i:040x}", "name": f"trader{i}", "image": "", "pnl": 1000.0 - i * 10, "volume": 5000.0}
         for i in range(30)]


class ListingTest(unittest.TestCase):
    def setUp(self):
        self.dir = tempfile.TemporaryDirectory()
        path = str(Path(self.dir.name) / "t.sqlite3")
        store.init(path)
        self.db = store.connect(path)
        self.p = patch.object(pm, "leaderboard", side_effect=lambda db, **kw: wrap({"rows": BOARD, "next": None}))
        self.p.start()
        traders.sync_board(self.db, "overall")
        for i, r in enumerate(BOARD[:10]):
            self.db.execute("UPDATE wallets SET stats_at=?, networth=?, win_rate=?, positions=?, active=? WHERE wallet=?",
                            (time.time(), 100.0 * i, 40.0 + i, 10 + i, i % 3, r["wallet"]))

    def tearDown(self):
        self.p.stop()
        self.db.close()
        self.dir.cleanup()

    def test_default_sort_and_paging(self):
        res = traders.listing(self.db, {"size": "10", "page": "2"})
        self.assertEqual(res["total"], 30)
        self.assertEqual([r["rank"] for r in res["rows"]], list(range(11, 21)))

    def test_sort_asc_nulls_last(self):
        res = traders.listing(self.db, {"sort": "networth", "dir": "asc", "size": "10"})
        self.assertEqual(res["rows"][0]["networth"], 0.0)
        self.assertEqual(res["rows"][9]["networth"], 900.0)

    def test_filters(self):
        res = traders.listing(self.db, {"win_min": "45", "active": "1", "search": "trader"})
        self.assertTrue(all(r["win_rate"] >= 45 for r in res["rows"]))
        self.assertTrue(all(r["active"] > 0 for r in res["rows"]))

    def test_win_histogram_ignores_filters(self):
        # 1.35: 20 bins of 5% of the win rate over the whole board, so the filter shows counts before it is applied
        full = traders.listing(self.db, {"size": "10"})
        narrow = traders.listing(self.db, {"win_min": "45", "size": "10"})
        self.assertEqual(len(full["hist"]["win"]), 20)
        self.assertEqual(full["hist"], narrow["hist"])
        known = self.db.execute("SELECT COUNT(*) FROM board b JOIN wallets w ON w.wallet=b.wallet WHERE b.board=? AND w.win_rate IS NOT NULL",
                                ("overall:all",)).fetchone()[0]
        self.assertEqual(sum(full["hist"]["win"]), known)

    def test_top10_tag(self):
        res = traders.listing(self.db, {"tag": "top10"})
        self.assertEqual(res["total"], 10)

    def test_nebula_score_and_form_views(self):
        # 1.28.0: the "for copying" view orders by Nebula's scout score; unscouted wallets go last, with no score
        for i, score in ((5, 80.0), (12, 65.0)):
            self.db.execute("""INSERT INTO scout_wallets(wallet, added, profiled, kind, score, metrics) VALUES(?,?,?,?,?,?)""",
                            (BOARD[i]["wallet"], time.time(), time.time(), "directional", score, '{"n": 40, "wins": 25, "wr": 0.62, "roi": 0.08}'))
        self.db.execute("UPDATE wallets SET pnl_15d=? WHERE wallet=?", (500.0, BOARD[7]["wallet"]))
        res = traders.listing(self.db, {"sort": "score", "size": "10"})
        self.assertEqual([r["score"] for r in res["rows"][:3]], [80.0, 65.0, None])
        self.assertEqual(res["rows"][0]["kind_label"], "Направленный")
        self.assertEqual(traders.listing(self.db, {"sort": "pnl_15d", "size": "10"})["rows"][0]["wallet"], BOARD[7]["wallet"])
        brief = traders.scout_brief(self.db, BOARD[5]["wallet"])
        self.assertEqual((brief["score"], brief["n"], brief["wins"]), (80.0, 40, 25))
        self.assertIsNone(traders.scout_brief(self.db, BOARD[0]["wallet"]))


    def test_period_board_and_own_statistics_sort(self):
        # 1.34.0: a period picks its own Polymarket board; ROI and wins come from the stored position statistics
        for i, roi in ((3, 0.4), (8, 0.9)):
            ps = {"month": {"n": 4, "wins": 3, "pnl": roi * 100, "cost": 100.0}, "all": {"n": 4, "wins": 3, "pnl": 1, "cost": 1}, "roi_all": roi}
            self.db.execute("UPDATE wallets SET pstats=? WHERE wallet=?", (json.dumps(ps), BOARD[i]["wallet"]))
        res = traders.listing(self.db, {"period": "month", "sort": "roi", "size": "10"})
        self.assertEqual(res["period"], "month")
        self.assertEqual([r["wallet"] for r in res["rows"][:2]], [BOARD[8]["wallet"], BOARD[3]["wallet"]])
        self.assertEqual(res["rows"][0]["pwin"], 75.0)
        self.assertIsNone(res["rows"][2]["roi"])
        self.assertTrue(self.db.execute("SELECT 1 FROM board WHERE board='overall:month'").fetchone())


class RoutesTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.dir = tempfile.TemporaryDirectory()
        path = str(Path(cls.dir.name) / "t.sqlite3")
        store.init(path)
        cls.server = ThreadingHTTPServer(("127.0.0.1", 0), app.Handler)
        cls.server.db_path = path
        cls.base = f"http://127.0.0.1:{cls.server.server_address[1]}"
        threading.Thread(target=cls.server.serve_forever, daemon=True).start()

    @classmethod
    def tearDownClass(cls):
        cls.server.shutdown()
        cls.server.server_close()
        cls.dir.cleanup()

    def call(self, path, body=None, cookie=""):
        headers = {"Origin": self.base, "Content-Type": "application/json"}
        if cookie:
            headers["Cookie"] = cookie
        req = urllib.request.Request(self.base + path, data=json.dumps(body).encode() if body is not None else None, headers=headers)
        try:
            with urllib.request.urlopen(req) as r:
                return r.status, json.loads(r.read() or b"null"), r.headers.get("Set-Cookie", "")
        except urllib.error.HTTPError as e:
            return e.code, json.loads(e.read() or b"null"), ""

    def test_flow(self):
        status, data, _ = self.call("/api/health")
        self.assertEqual((status, data["version"]), (200, app.VERSION))
        self.assertTrue(self.call("/api/session")[1]["setup"])
        self.assertEqual(self.call("/api/account")[0], 401)
        status, _, cookie = self.call("/api/auth/setup", {"username": "owner", "password": "password123"})
        self.assertEqual(status, 200)
        cookie = cookie.split(";")[0]
        status, acc, _ = self.call("/api/account", cookie=cookie)
        self.assertEqual((status, acc["cash"]), (200, 1000))
        self.assertEqual(self.call("/api/account/deposit", {"amount": 250}, cookie)[0], 200)
        self.assertEqual(self.call("/api/account", cookie=cookie)[1]["cash"], 1250)
        self.assertEqual(self.call("/api/account/deposit", {"amount": -5}, cookie)[0], 400)
        status, _, _ = self.call("/api/watchlist", {"kind": "event", "key": "rain", "label": "Rain", "on": True}, cookie)
        self.assertEqual(status, 200)
        self.assertEqual(len(self.call("/api/watchlist", cookie=cookie)[1]), 1)

    def test_post_needs_same_origin(self):
        req = urllib.request.Request(self.base + "/api/auth/login", data=b"{}", headers={"Origin": "https://evil.example", "Content-Type": "application/json"})
        with self.assertRaises(urllib.error.HTTPError) as e:
            urllib.request.urlopen(req)
        self.assertEqual(e.exception.code, 403)

    def test_figma_preview_origin_is_narrowly_allowed(self):
        with patch.dict(os.environ, {"FIGMA": "1", "FIGMA_PUBLIC_URL": "https://preview.example/app"}, clear=False):
            self.assertTrue(app.origin_allowed("https://preview.example", "127.0.0.1:8787"))
            self.assertFalse(app.origin_allowed("https://evil.example", "127.0.0.1:8787"))
            self.assertFalse(app.origin_allowed("http://preview.example", "127.0.0.1:8787"))
        with patch.dict(os.environ, {"FIGMA": "", "FIGMA_PUBLIC_URL": "https://preview.example"}, clear=False):
            self.assertFalse(app.origin_allowed("https://preview.example", "127.0.0.1:8787"))
        self.assertTrue(app.origin_allowed("http://127.0.0.1:8787", "127.0.0.1:8787"))

    def test_upstream_error_maps_to_502(self):
        with patch.object(pm, "event_by_slug", side_effect=pm.UpstreamError("down")):
            self.assertEqual(self.call("/api/event?slug=x")[0], 502)
        with patch.object(pm, "event_by_slug", side_effect=LookupError("no")):
            self.assertEqual(self.call("/api/event?slug=x")[0], 404)

    def test_spa_and_image_guard(self):
        with urllib.request.urlopen(self.base + "/event/some-slug") as r:
            html = r.read().decode()
        self.assertIn(app.VERSION, html)
        self.assertNotIn("{{VERSION}}", html)
        with self.assertRaises(urllib.error.HTTPError) as e:
            urllib.request.urlopen(self.base + "/img?u=https%3A%2F%2Fevil.example%2Fa.png")
        self.assertEqual(e.exception.code, 400)


if __name__ == "__main__":
    unittest.main()


class TraderStatsTest(unittest.TestCase):
    """1.34.0: the trader's own statistics (by period, ROI, wins of settled bets, fall, months)."""

    def test_position_stats_by_period_and_wins_of_settled_only(self):
        now = 1_800_000_000
        day = 86400
        # closed: (pnl, last event, cost, first purchase, average price)
        closed = {1: (10.0, now - 2 * day, 20.0, now - 3 * day, 0.4), 2: (-5.0, now - 10 * day, 15.0, now - 12 * day, 0.6),
                  3: (8.0, now - 40 * day, 10.0, now - 50 * day, 0.5)}
        open_rows = [{"total_cost_usdc": 30.0, "total_size": 100.0, "total_pnl": 6.0, "avg_price": 0.3, "first_entry_at": now - day, "last_event_at": now - 3600}]
        ps = traders.position_stats(open_rows, closed, now=now)
        self.assertEqual((ps["week"]["n"], ps["week"]["wins"]), (1, 1))
        self.assertEqual((ps["month"]["n"], ps["month"]["wins"], ps["month"]["pnl"], ps["month"]["cost"]), (2, 1, 5.0, 35.0))
        self.assertEqual((ps["all"]["n"], ps["all"]["wins"]), (3, 2))
        self.assertAlmostEqual(ps["roi_all"], (13.0 + 6.0) / (45.0 + 30.0))
        self.assertAlmostEqual(ps["avg_bet"], 75.0 / 4)
        self.assertEqual(ps["last"], now - 3600)
        self.assertEqual((ps["best"], ps["worst"]), (10.0, -5.0))
        self.assertAlmostEqual(ps["avg_entry"], (0.4 * 20 + 0.6 * 15 + 0.5 * 10 + 0.3 * 30) / 75)
        # before 1.34.0 wins were counted over open and closed positions: the open one in profit made 3 of 4 (75%);
        # now only settled bets count: 2 of 3
        old_rate = sum(1 for p in [10.0, -5.0, 8.0, 6.0] if p > 0) / 4 * 100
        self.assertEqual(old_rate, 75.0)
        self.assertAlmostEqual(ps["all"]["wins"] / ps["all"]["n"] * 100, 200 / 3)
        fig = traders.period_figures(ps, "month")
        self.assertAlmostEqual(fig["roi"], 5.0 / 35.0)
        self.assertEqual(fig["pwin"], 50.0)

    def test_drawdown_and_months(self):
        t0 = 1_700_000_000
        pts = [{"t": t0 + i * 86400 * 10, "pnl": v} for i, v in enumerate([0, 100, 60, 150, 90, 200])]
        r = traders.drawdown_months(pts)
        self.assertEqual(r["max_dd"], -60)  # from 150 down to 90
        self.assertGreaterEqual(r["months"], 2)
        self.assertEqual(traders.drawdown_months([])["max_dd"], None)

    def test_position_cost_is_price_times_shares(self):
        # a closed position on the Data API keeps total_cost_usdc of what is left (0); the stake is avg × bought shares
        closed = {"avg_price": 0.6862, "total_size": 154812.1275, "total_cost_usdc": 0.0, "total_pnl": -106246.4794}
        self.assertAlmostEqual(traders.position_cost(closed), 106232.08, places=1)
        self.assertEqual(traders.position_cost({"total_cost_usdc": 12.0}), 12.0)


class PushTest(unittest.TestCase):
    """1.36: web push — a VAPID token signed in plain Python, only real push services, dead phones dropped."""

    def setUp(self):
        from kontur import auth, push
        self.push = push
        push._keys.clear()
        push._tokens.clear()
        self.dir = tempfile.TemporaryDirectory()
        path = str(Path(self.dir.name) / "t.sqlite3")
        store.init(path)
        self.db = store.connect(path)
        self.uid = auth.create_user(self.db, "owner", "password123", admin=True)

    def tearDown(self):
        self.db.close()
        self.push._keys.clear()
        self.dir.cleanup()

    def test_vapid_token_verifies(self):
        import base64
        push = self.push
        d, pub = push.keys(self.db)
        self.assertTrue(push.on_curve(pub))
        self.assertEqual(push.keys(self.db)[0], d, "one key pair for the site")
        head = push.vapid_header(self.db, "https://fcm.googleapis.com/fcm/send/abc", "https://site.example", now=1000)
        token, key = head.removeprefix("vapid t=").split(", k=")
        self.assertEqual(key, push.public_key(self.db))
        h, c, s = token.split(".")
        pad = lambda x: base64.urlsafe_b64decode(x + "=" * (-len(x) % 4))
        self.assertEqual(json.loads(pad(c)), {"aud": "https://fcm.googleapis.com", "exp": 1000 + 12 * 3600, "sub": "https://site.example"})
        self.assertTrue(push.verify(pub, f"{h}.{c}".encode(), pad(s)))
        self.assertFalse(push.verify(pub, f"{h}.{c}x".encode(), pad(s)))

    def test_only_push_services_and_dead_ones_dropped(self):
        push = self.push
        with self.assertRaises(ValueError):
            push.subscribe(self.db, self.uid, "https://127.0.0.1/steal")
        with self.assertRaises(ValueError):
            push.subscribe(self.db, self.uid, "http://fcm.googleapis.com/x")
        push.subscribe(self.db, self.uid, "https://fcm.googleapis.com/fcm/send/a", "https://site.example")
        push.subscribe(self.db, self.uid, "https://updates.push.services.mozilla.com/wpush/v2/b", "")
        calls = []

        def send(method, url, body=None, headers=None, timeout=None):
            calls.append((method, url, body, headers))
            return (201, {}, b"") if "fcm" in url else (410, {}, b"")
        self.assertEqual(push.deliver(self.db, self.uid, send=send), 1)
        self.assertEqual(len(calls), 2)
        self.assertEqual(calls[0][2], b"", "the push carries no data")
        self.assertTrue(calls[0][3]["Authorization"].startswith("vapid t="))
        left = [r[0] for r in self.db.execute("SELECT endpoint FROM push_subs")]
        self.assertEqual(left, ["https://fcm.googleapis.com/fcm/send/a"])
        from kontur import notify
        notify.add(self.db, self.uid, "copy", "Копия", "Купили Да по 40¢", "/copy-trading")
        notify.add(self.db, self.uid, "copy", "Копия 2", "Купили Нет по 55¢", "/copy-trading")
        got = push.latest(self.db, self.uid)
        self.assertEqual((got["note"]["title"], got["unread"]), ("Копия 2", 2))


class TraderBriefTest(unittest.TestCase):
    """1.37: the hover card over a trader's name reads only what is stored (no network), ROI and wins from pstats."""

    def test_brief_from_stored_stats(self):
        d = tempfile.TemporaryDirectory()
        path = str(Path(d.name) / "t.sqlite3")
        store.init(path)
        db = store.connect(path)
        w = "0x" + "ab" * 20
        db.execute("INSERT INTO wallets(wallet, name, image, pnl, pstats) VALUES(?,?,?,?,?)",
                   (w, "Lucerys", "", 48200.0, json.dumps({"all": {"n": 50, "wins": 32}, "roi_all": 0.31, "per_week": 11})))
        with patch.object(pm, "fetch", side_effect=AssertionError("no network")):
            b = traders.brief(db, w.upper().replace("0X", "0x"))
            self.assertEqual((b["known"], b["name"], b["settled"], b["wins"], b["roi"], b["per_week"]), (True, "Lucerys", 50, 32, 0.31, 11))
            self.assertFalse(traders.brief(db, "0x" + "cd" * 20)["known"])
        with self.assertRaises(ValueError):
            traders.brief(db, "not-a-wallet")
        db.close()
        d.cleanup()
