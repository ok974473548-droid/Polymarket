"""1.38 wave 0: health and metrics, security headers and password hashing, real-user speed (RUM)."""
import json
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
from kontur import auth, bus, compress, jobs, metrics, notify, procs, rum, security, worker
from kontur import db as store


class Server:
    """A real HTTP server on a temporary database; the worker is not started."""

    def __init__(self):
        self.dir = tempfile.TemporaryDirectory()
        self.path = str(Path(self.dir.name) / "t.sqlite3")
        store.init(self.path)
        self.server = ThreadingHTTPServer(("127.0.0.1", 0), app.Handler)
        self.server.db_path = self.path
        self.base = f"http://127.0.0.1:{self.server.server_address[1]}"
        threading.Thread(target=self.server.serve_forever, daemon=True).start()

    def close(self):
        self.server.shutdown()
        self.server.server_close()
        self.dir.cleanup()

    def call(self, path, body=None, cookie="", headers=None, raw=False):
        h = {"Origin": self.base, "Content-Type": "application/json", **(headers or {})}
        if cookie:
            h["Cookie"] = cookie
        req = urllib.request.Request(self.base + path, data=json.dumps(body).encode() if body is not None else None, headers=h)
        try:
            with urllib.request.urlopen(req) as r:
                data = r.read()
                return r.status, (data if raw else json.loads(data or b"null")), r.headers
        except urllib.error.HTTPError as e:
            data = e.read()
            return e.code, (data if raw else json.loads(data or b"null")), e.headers


class HealthMetricsTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.s = Server()
        status, _, h = cls.s.call("/api/auth/setup", {"username": "owner", "password": "password123"})
        assert status == 200
        cls.admin = h["Set-Cookie"].split(";")[0]

    @classmethod
    def tearDownClass(cls):
        cls.s.close()

    def test_healthz_public_and_says_nothing_private(self):
        status, data, _ = self.s.call("/healthz")
        self.assertEqual(status, 200)
        self.assertTrue(data["ok"] and data["db"])
        self.assertEqual(data["version"], app.VERSION)
        self.assertNotIn("owner", json.dumps(data))

    def test_healthz_strict_fails_when_stream_silent(self):
        with patch.object(app, "stream_silence", return_value=worker.HEALTH_SILENT + 5):
            self.assertEqual(self.s.call("/healthz")[0], 200)
            status, data, _ = self.s.call("/healthz?strict=1")
        self.assertEqual(status, 503)
        self.assertFalse(data["ok"])

    def test_metrics_need_admin_or_token(self):
        self.assertEqual(self.s.call("/metrics", raw=True)[0], 401)
        status, body, h = self.s.call("/metrics", cookie=self.admin, raw=True)
        self.assertEqual(status, 200)
        self.assertTrue(h["Content-Type"].startswith("text/plain"))
        text = body.decode()
        self.assertIn('kontur_info{version="%s"} 1' % app.VERSION, text)
        self.assertIn("# TYPE kontur_http_request_seconds histogram", text)
        self.s.call("/api/session")
        text = self.s.call("/metrics", cookie=self.admin, raw=True)[1].decode()
        self.assertIn('kontur_http_requests_total{code="2xx",method="GET",route="/api/session"}', text)
        with patch.dict("os.environ", {"KONTUR_METRICS_TOKEN": "s3cret-token"}):
            self.assertEqual(self.s.call("/metrics", headers={"Authorization": "Bearer s3cret-token"}, raw=True)[0], 200)
            self.assertEqual(self.s.call("/metrics", headers={"Authorization": "Bearer wrong"}, raw=True)[0], 403)

    def test_request_ids_are_collapsed_in_route_labels(self):
        self.assertEqual(metrics.route_label("/api/traders/0xabcdef0123456789abcdef0123456789abcdef01"), "/api/traders/:id")
        self.assertEqual(metrics.route_label("/api/copy/trade/123"), "/api/copy/trade/:id")
        self.assertEqual(metrics.route_label("/static/js/app.js"), "/static")
        self.assertEqual(metrics.route_label("/traders/0xabc"), "/page")


class MetricsFormatTest(unittest.TestCase):
    def setUp(self):
        metrics.reset()

    def test_histogram_buckets_are_cumulative(self):
        for v in (0.003, 0.02, 0.02, 0.4, 99):
            metrics.observe("kontur_test_seconds", v, {"route": "/x"})
        text = metrics.render()
        self.assertIn('kontur_test_seconds_bucket{route="/x",le="0.005"} 1', text)
        self.assertIn('kontur_test_seconds_bucket{route="/x",le="0.025"} 3', text)
        self.assertIn('kontur_test_seconds_bucket{route="/x",le="60"} 4', text)
        self.assertIn('kontur_test_seconds_bucket{route="/x",le="+Inf"} 5', text)
        self.assertIn('kontur_test_seconds_count{route="/x"} 5', text)
        self.assertEqual(metrics.quantile("kontur_test_seconds", 0.5, {"route": "/x"}), 0.025)

    def test_label_values_are_escaped(self):
        metrics.inc("kontur_test_total", {"route": 'a"b\\c'})
        self.assertIn('kontur_test_total{route="a\\"b\\\\c"} 1', metrics.render())

    def test_nan_and_inf_are_ignored_in_histograms(self):
        metrics.observe("kontur_test_seconds", float("nan"))
        metrics.observe("kontur_test_seconds", float("inf"))
        self.assertNotIn("kontur_test_seconds_count", metrics.render())

    def test_json_log_line(self):
        import logging
        rec = logging.LogRecord("kontur", logging.WARNING, __file__, 1, "поток %s", ("молчит",), None)
        line = json.loads(metrics.JsonFormatter().format(rec))
        self.assertEqual((line["level"], line["msg"]), ("warning", "поток молчит"))


class StreamAlertTest(unittest.TestCase):
    def setUp(self):
        self.dir = tempfile.TemporaryDirectory()
        path = str(Path(self.dir.name) / "t.sqlite3")
        store.init(path)
        self.db = store.connect(path)
        auth.create_user(self.db, "boss", "password123", admin=True)
        auth.create_user(self.db, "guest", "password123")
        worker._health["told"] = False

    def tearDown(self):
        self.db.close()
        self.dir.cleanup()
        worker._health["told"] = False

    def titles(self):
        return [r[0] for r in self.db.execute("""SELECT u.username || ': ' || n.title FROM notifications n
                                                   JOIN users u ON u.id=n.user_id ORDER BY n.id""")]

    def test_admins_told_once_when_silent_and_once_when_back(self):
        with patch.object(worker, "stream_silence", return_value=30):
            worker.job_health(self.db)
        self.assertEqual(self.titles(), [])
        with patch.object(worker, "stream_silence", return_value=400):
            worker.job_health(self.db)
            worker.job_health(self.db)
        self.assertEqual(self.titles(), ["boss: Поток сделок молчит 6 мин"])
        with patch.object(worker, "stream_silence", return_value=1):
            worker.job_health(self.db)
        self.assertEqual(self.titles()[-1], "boss: Поток сделок снова работает")
        self.assertEqual(len(self.titles()), 2)

    def test_idle_stream_without_leaders_is_not_silent(self):
        from kontur import stream
        fake = type("S", (), {"leaders": set(), "last_rx": 0.0, "idle_at": 0.0})()
        with patch.object(stream, "STREAM", fake):
            self.assertIsNone(worker.stream_silence())
            fake.leaders = {"0xabc"}
            fake.idle_at = time.monotonic() - 30            # someone to follow appeared 30 s ago, nothing received yet
            self.assertAlmostEqual(worker.stream_silence(), 30, delta=1)

    def test_no_stream_no_alert(self):
        with patch.object(worker, "stream_silence", return_value=None):
            worker.job_health(self.db)
        self.assertEqual(self.titles(), [])


class SecurityTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.s = Server()
        status, _, h = cls.s.call("/api/auth/setup", {"username": "owner", "password": "password123"})
        cls.admin = h["Set-Cookie"].split(";")[0]

    @classmethod
    def tearDownClass(cls):
        cls.s.close()

    def test_page_gets_report_only_policy_and_https_only_headers(self):
        status, _, h = self.s.call("/", raw=True)
        self.assertEqual(status, 200)
        policy = h["Content-Security-Policy-Report-Only"]
        self.assertIn("script-src 'self'", policy)
        self.assertIn("frame-ancestors 'none'", policy)
        self.assertIsNone(h["Content-Security-Policy"])
        self.assertIsNone(h["Strict-Transport-Security"])     # plain http: no HSTS
        _, _, h = self.s.call("/", raw=True, headers={"X-Forwarded-Proto": "https"})
        self.assertEqual(h["Strict-Transport-Security"], security.HSTS)
        with patch.dict("os.environ", {"KONTUR_CSP": "enforce"}):
            _, _, h = self.s.call("/", raw=True)
        self.assertIn("default-src 'self'", h["Content-Security-Policy"])

    def test_session_cookie_secure_behind_https(self):
        _, _, h = self.s.call("/api/auth/login", {"username": "owner", "password": "password123"})
        self.assertNotIn("Secure", h["Set-Cookie"])
        _, _, h = self.s.call("/api/auth/login", {"username": "owner", "password": "password123"},
                              headers={"X-Forwarded-Proto": "https"})
        self.assertIn("; Secure", h["Set-Cookie"])
        self.assertIn("HttpOnly", h["Set-Cookie"])

    def test_csp_reports_counted_and_shown_to_admin_only(self):
        old = {"csp-report": {"document-uri": "https://x/portfolio?secret=1", "effective-directive": "script-src-elem",
                              "blocked-uri": "https://evil.example/a.js?token=abc", "source-file": "https://x/static/js/app.js"}}
        new = [{"type": "csp-violation", "body": {"effectiveDirective": "script-src-elem",
                                                  "blockedURL": "https://evil.example/b.js", "sourceFile": "https://x/static/js/app.js"}}]
        for body, ctype in ((old, "application/csp-report"), (new, "application/reports+json")):
            status, _, _ = self.s.call("/api/csp-report", body, headers={"Content-Type": ctype}, raw=True)
            self.assertEqual(status, 204)
        status, data, _ = self.s.call("/api/admin/csp", cookie=self.admin)
        self.assertEqual(status, 200)
        row = data["rows"][0]
        self.assertEqual((row["directive"], row["blocked"], row["source"], row["count"]),
                         ("script-src-elem", "https://evil.example", "/static/js/app.js", 2))
        self.assertNotIn("token", json.dumps(data))
        self.assertEqual(self.s.call("/api/admin/csp")[0], 401)

    def test_cross_site_post_without_origin_rejected(self):
        req = urllib.request.Request(self.s.base + "/api/auth/logout", data=b"{}", method="POST",
                                     headers={"Content-Type": "application/json", "Sec-Fetch-Site": "cross-site"})
        with self.assertRaises(urllib.error.HTTPError) as err:
            urllib.request.urlopen(req)
        self.assertEqual(err.exception.code, 403)


class PasswordUpgradeTest(unittest.TestCase):
    def setUp(self):
        self.dir = tempfile.TemporaryDirectory()
        path = str(Path(self.dir.name) / "t.sqlite3")
        store.init(path)
        self.db = store.connect(path)

    def tearDown(self):
        self.db.close()
        self.dir.cleanup()

    def test_new_users_get_the_strong_hash(self):
        uid = auth.create_user(self.db, "fresh", "password123")
        row = self.db.execute("SELECT pw_hash, pw_iter FROM users WHERE id=?", (uid,)).fetchone()
        self.assertEqual(row[1], auth.ARGON2)
        self.assertTrue(row[0].startswith("$argon2id$"))
        self.assertTrue(auth.login(self.db, {"username": "fresh", "password": "password123"}, "1.1.1.1"))
        with self.assertRaises(PermissionError):
            auth.login(self.db, {"username": "fresh", "password": "password124"}, "1.1.1.1")
        with self.assertRaises(PermissionError):
            auth.login(self.db, {"username": "nobody", "password": "password123"}, "1.1.1.1")

    def test_old_hash_redone_at_sign_in(self):
        for i, iters in enumerate((auth.LEGACY_ITERATIONS, auth.ITERATIONS)):   # PBKDF2 of 1.0–1.37 and 1.38–1.53
            name = f"old{i}"
            uid = auth.create_user(self.db, name, "password123")
            salt = "ab" * 16
            self.db.execute("UPDATE users SET pw_hash=?, pw_salt=?, pw_iter=? WHERE id=?",
                            (auth._hash("password123", salt, iters), salt, iters, uid))
            with self.assertRaises(PermissionError):
                auth.login(self.db, {"username": name, "password": "wrong-pass"}, "1.1.1.1")
            self.assertEqual(self.db.execute("SELECT pw_iter FROM users WHERE id=?", (uid,)).fetchone()[0], iters)
            self.assertTrue(auth.login(self.db, {"username": name, "password": "password123"}, "1.1.1.1"))
            row = self.db.execute("SELECT pw_iter, pw_salt, pw_hash FROM users WHERE id=?", (uid,)).fetchone()
            self.assertEqual(row[0], auth.ARGON2)
            self.assertTrue(row[2].startswith("$argon2id$"))
            self.assertTrue(auth.login(self.db, {"username": name, "password": "password123"}, "1.1.1.1"))

    def test_existing_database_rows_marked_legacy(self):
        self.db.execute("INSERT INTO users(username, pw_hash, pw_salt, created) VALUES('legacy','x','00',0)")
        self.assertEqual(self.db.execute("SELECT pw_iter FROM users WHERE username='legacy'").fetchone()[0], 240_000)


class RumTest(unittest.TestCase):
    def setUp(self):
        self.dir = tempfile.TemporaryDirectory()
        path = str(Path(self.dir.name) / "t.sqlite3")
        store.init(path)
        self.db = store.connect(path)

    def tearDown(self):
        self.db.close()
        self.dir.cleanup()

    def test_p75_from_buckets_per_device_and_page(self):
        # 8 phone taps on the event page: 6 fast, 2 slow -> p75 falls in the 150 ms bucket
        items = [{"m": "inp", "p": "event", "v": v} for v in (40, 60, 90, 120, 130, 140, 600, 900)]
        items += [{"m": "cls", "p": "event", "v": 0.04}, {"m": "nav", "p": "portfolio", "v": 280}]
        self.assertEqual(rum.record(self.db, {"device": "mobile", "items": items})["kept"], 10)
        rum.record(self.db, {"device": "desktop", "items": [{"m": "inp", "p": "event", "v": 30}]})
        out = rum.summary(self.db)
        get = lambda rows, m, d, p="*": next(r for r in rows if r["metric"] == m and r["device"] == d and r["page"] == p)  # noqa: E731
        self.assertEqual(get(out["overall"], "inp", "mobile")["p75"], 150)
        self.assertTrue(get(out["overall"], "inp", "mobile")["good"])
        self.assertEqual(get(out["overall"], "inp", "desktop")["p75"], 50)
        self.assertEqual(get(out["pages"], "cls", "mobile", "event")["p75"], 0.05)
        self.assertEqual(get(out["pages"], "nav", "mobile", "portfolio")["n"], 1)

    def test_before_is_the_previous_window(self):
        import time as _t
        old = _t.strftime("%Y-%m-%d", _t.gmtime(_t.time() - 10 * 86400))
        self.db.execute("INSERT INTO rum(day, page, metric, device, counts, n) VALUES(?,?,?,?,?,?)",
                        (old, "home", "loaf", "mobile", json.dumps([0] * 5 + [4] + [0] * 12), 4))
        rum.record(self.db, {"device": "mobile", "items": [{"m": "loaf", "p": "home", "v": 90}]})
        out = rum.summary(self.db)
        self.assertEqual([(r["metric"], r["p75"]) for r in out["overall"]], [("loaf", 100)])
        self.assertEqual([(r["metric"], r["device"], r["p75"], r["n"]) for r in out["before"]], [("loaf", "mobile", 400, 4)])

    def test_bad_items_skipped_and_unknown_pages_folded(self):
        body = {"device": "mobile", "items": [{"m": "inp", "p": "/secret/0xabc", "v": 100}, {"m": "evil", "p": "home", "v": 1},
                                              {"m": "lcp", "p": "home", "v": -5}, {"m": "lcp", "p": "home", "v": True}, "x"]}
        self.assertEqual(rum.record(self.db, body)["kept"], 1)
        self.assertEqual(self.db.execute("SELECT page FROM rum").fetchall()[0][0], "other")
        self.assertEqual(rum.record(self.db, {"device": "fridge", "items": [{"m": "inp", "p": "home", "v": 1}]})["kept"], 0)

    def test_slower_than_the_last_bucket_is_not_a_number(self):
        rum.record(self.db, {"device": "mobile", "items": [{"m": "lcp", "p": "home", "v": 60_000}]})
        row = rum.summary(self.db)["overall"][0]
        self.assertTrue(row["over"])
        self.assertIsNone(row["p75"])


class AdminPanelsTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.s = Server()
        _, _, h = cls.s.call("/api/auth/setup", {"username": "owner", "password": "password123"})
        cls.admin = h["Set-Cookie"].split(";")[0]

    @classmethod
    def tearDownClass(cls):
        cls.s.close()

    def test_rum_beacon_without_sign_in_and_admin_views(self):
        status, data, _ = self.s.call("/api/rum", {"device": "desktop", "items": [{"m": "nav", "p": "traders", "v": 210}]})
        self.assertEqual((status, data["kept"]), (200, 1))
        status, data, _ = self.s.call("/api/admin/rum", cookie=self.admin)
        self.assertEqual(status, 200)
        self.assertEqual(data["overall"][0]["p75"], 300)
        status, health, _ = self.s.call("/api/admin/health", cookie=self.admin)
        self.assertEqual(status, 200)
        self.assertEqual(health["version"], app.VERSION)
        self.assertIn("jobs", health)
        status, money, _ = self.s.call("/api/admin/money-check?run=1", cookie=self.admin)
        self.assertEqual((status, money["ok"], money["accounts"]), (200, True, 1))
        for path in ("/api/admin/rum", "/api/admin/health", "/api/admin/money-check"):
            self.assertEqual(self.s.call(path)[0], 401, path)


class BusResumeTest(unittest.TestCase):
    def setUp(self):
        bus.reset()

    def test_since_returns_only_what_was_missed(self):
        bus.publish("notify", {"user_id": 1})
        mark = bus.current()
        bus.publish("book", {"t": "x"})             # live prices are not kept
        bus.publish("account", {"account_id": 5})
        bus.publish("copy", {"account_id": 5})
        missed = bus.since(mark)
        self.assertEqual([e[0] for e in missed], ["account", "copy"])
        self.assertEqual([e.seq for e in missed], [mark + 2, mark + 3])
        self.assertEqual(bus.since(bus.current()), [])

    def test_too_old_or_foreign_ids_ask_for_a_refresh(self):
        bus.publish("notify", {"user_id": 1})
        old = bus.current()
        with patch.object(bus, "KEEP_EVENTS", 3):
            for _ in range(5):
                bus.publish("account", {"account_id": 1})
            self.assertIsNone(bus.since(old))
        self.assertIsNone(bus.parse_id("ffffff.3") if bus.BOOT != "ffffff" else None)
        self.assertEqual(bus.parse_id(bus.event_id(7)), 7)
        self.assertIsNone(bus.parse_id("garbage"))
        self.assertIsNone(bus.since(bus.current() + 10))    # a number from the future: refresh

    def test_old_events_expire_after_two_minutes(self):
        bus.publish("account", {"account_id": 1})
        mark = bus.current() - 1
        with patch.object(bus.time, "time", return_value=time.time() + bus.KEEP_SECONDS + 1):
            self.assertIsNone(bus.since(mark))

    def test_a_full_listener_knows_it_lost_events(self):
        q = bus.subscribe(maxsize=1)
        try:
            bus.publish("account", {})
            self.assertFalse(q.lost)
            bus.publish("account", {})
            self.assertTrue(q.lost)
            kind, data, at = q.get_nowait()          # still a (kind, data, at) tuple for old readers
            self.assertEqual(kind, "account")
        finally:
            bus.unsubscribe(q)


class StreamResumeTest(unittest.TestCase):
    """/api/stream with ?last=: only the missed events of this person, or one «resync»."""

    @classmethod
    def setUpClass(cls):
        cls.s = Server()
        _, _, h = cls.s.call("/api/auth/setup", {"username": "owner", "password": "password123"})
        cls.cookie = h["Set-Cookie"].split(";")[0]
        db = store.connect(cls.s.path)
        cls.uid = db.execute("SELECT id FROM users").fetchone()[0]
        db.close()

    @classmethod
    def tearDownClass(cls):
        cls.s.close()

    def open(self, last=None):
        import http.client
        from test_speed import read_event
        c = http.client.HTTPConnection("127.0.0.1", self.s.server.server_address[1], timeout=5)
        c.request("GET", "/api/stream" + (f"?last={last}" if last else ""), headers={"Cookie": self.cookie})
        r = c.getresponse()
        return c, (lambda: read_event(r))

    def test_resume_replays_own_missed_events_only(self):
        c, nxt = self.open()
        hello = nxt()
        self.assertEqual(hello["event"], "hello")
        c.close()
        db = store.connect(self.s.path)
        notify.add(db, self.uid, "copy", "Пока вас не было")        # missed while away
        bus.publish("notify", {"user_id": self.uid + 1})            # someone else's
        db.close()
        c, nxt = self.open(hello["id"])
        first = nxt()
        self.assertEqual((first["event"], json.loads(first["data"])), ("notify", {"user_id": self.uid}))
        done = nxt()
        self.assertEqual((done["event"], json.loads(done["data"])), ("resumed", {"missed": 1}))
        c.close()

    def test_unknown_id_gets_resync(self):
        c, nxt = self.open("zzzzzz.5")
        self.assertEqual(nxt()["event"], "resync")
        c.close()


class JobsTest(unittest.TestCase):
    def setUp(self):
        self.dir = tempfile.TemporaryDirectory()
        path = str(Path(self.dir.name) / "t.sqlite3")
        store.init(path)
        self.db = store.connect(path)
        self.calls = []

    def tearDown(self):
        self.db.close()
        self.dir.cleanup()

    def job(self, fail=None, every=10):
        def fn(db):
            self.calls.append(1)
            if fail:
                raise fail
        return jobs.Job("t", fn, every, budget=5)

    def test_failures_back_off_and_one_success_restores_the_pace(self):
        j = self.job(ValueError("Polymarket не ответил"))
        now = 1_000_000.0
        for expect in (20, 40, 80):
            self.assertEqual(jobs.run(self.db, j, now=now), "error")
            self.assertEqual(j.next_due - now, expect)
            now = j.next_due
        self.assertEqual(j.fails, 3)
        j.fn = lambda db: None
        self.assertEqual(jobs.run(self.db, j, now=now), "ok")
        self.assertEqual((j.fails, j.next_due - now, j.last_error), (0, 10, ""))

    def test_backoff_is_capped_at_an_hour(self):
        j = self.job(ValueError("x"))
        j.fails = 30
        self.assertEqual(jobs.backoff(j), 3600)

    def test_a_crash_is_recorded_not_raised(self):
        j = self.job(RuntimeError("boom"))
        self.assertEqual(jobs.run(self.db, j), "crash")
        row = jobs.failures(self.db)[0]
        self.assertEqual((row["job"], row["result"]), ("t", "crash"))
        self.assertIn("RuntimeError: boom", row["error"])

    def test_state_survives_a_restart(self):
        j = self.job()
        jobs.run(self.db, j, now=time.time())
        fresh = self.job()
        jobs.load(self.db, [fresh])
        self.assertAlmostEqual(fresh.next_due, j.next_due, places=3)
        self.assertEqual(fresh.last_ok, j.last_ok)
        self.assertEqual(fresh.last_seconds, j.last_seconds)   # 1.55: shown for the other process's jobs too

    def test_failure_log_is_bounded(self):
        j = self.job(ValueError("x"))
        with patch.object(jobs, "KEEP_FAILURES", 5):
            for _ in range(12):
                jobs.run(self.db, j)
        self.assertEqual(self.db.execute("SELECT COUNT(*) FROM job_failures").fetchone()[0], 5)

    def test_overdue_after_two_missed_runs_and_admins_told_once(self):
        auth.create_user(self.db, "boss", "password123", admin=True)
        j = jobs.Job("late_job", lambda db: None, 60, budget=10, doc="Тестовая задача")
        now = time.time()
        j.last_ok = now - 100
        self.assertEqual(j.overdue(now), 0)                 # 100 s < 2 × 60 + 10
        j.last_ok = now - 200
        self.assertEqual(round(j.overdue(now)), 70)
        with patch.dict(jobs.JOBS, {"late_job": j}, clear=True):
            worker._overdue_told.clear()
            worker._jobs_overdue(self.db, now)
            worker._jobs_overdue(self.db, now + 30)
            titles = [r[0] for r in self.db.execute("SELECT title FROM notifications")]
            self.assertEqual(titles, ["Задача «Тестовая задача» отстаёт"])
            j.last_ok = now + 40                             # back on time, then late again: told again
            worker._jobs_overdue(self.db, now + 41)
            j.last_ok = now - 500
            worker._jobs_overdue(self.db, now + 42)
            self.assertEqual(self.db.execute("SELECT COUNT(*) FROM notifications").fetchone()[0], 2)

    def test_every_declared_job_has_a_description_and_group(self):
        self.assertGreaterEqual(len(worker.FAST) + len(worker.SLOW), 20)
        for j in worker.FAST + worker.SLOW:
            self.assertTrue(j.doc, j.name)
            self.assertIn(j.group, ("fast", "slow"))
            self.assertIs(jobs.JOBS[j.name], j)


class OutboxTest(unittest.TestCase):
    """1.40 (П17): events of the compute process reach the main process's bus and wake the push sender."""

    def setUp(self):
        self.dir = tempfile.TemporaryDirectory()
        self.path = str(Path(self.dir.name) / "t.sqlite3")
        store.init(self.path)
        self.db = store.connect(self.path)
        bus.reset()

    def tearDown(self):
        bus.FORWARD = None
        self.db.close()
        self.dir.cleanup()

    def test_compute_events_cross_to_main(self):
        poked = []
        reader = procs.Reader(self.path, on_notify=poked.append)
        reader.step(self.db)                                    # starts from now
        fwd = procs.Forwarder(self.path)
        fwd.start()
        bus.FORWARD = fwd
        try:
            bus.publish("notify", {"user_id": 7})
            bus.publish("autopilot", {"user_id": 7})
            deadline = time.time() + 5
            while self.db.execute("SELECT COUNT(*) FROM outbox").fetchone()[0] < 2 and time.time() < deadline:
                time.sleep(0.05)
        finally:
            bus.FORWARD = None
            fwd.stop.set()
        q = bus.subscribe()
        try:
            self.assertEqual(reader.step(self.db), 2)
            got = [q.get_nowait()[0], q.get_nowait()[0]]
        finally:
            bus.unsubscribe(q)
        self.assertEqual(got, ["notify", "autopilot"])
        self.assertEqual(poked, [7])
        self.assertEqual(reader.step(self.db), 0)               # each event once

    def test_old_outbox_rows_are_not_replayed_by_a_new_main(self):
        self.db.execute("INSERT INTO outbox(kind, data, at) VALUES('notify', '{}', ?)", (time.time(),))
        reader = procs.Reader(self.path)
        self.assertEqual(reader.step(self.db), 0)


class CompressTest(unittest.TestCase):
    """1.40 (П18): zstd where Python has it, zlib otherwise; both are always read."""

    def test_old_zlib_blobs_are_read(self):
        import zlib
        raw = b'{"a": [1, 2, 3]}' * 50
        self.assertEqual(compress.unpack(zlib.compress(raw, 9)), raw)
        self.assertEqual(compress.unpack(compress.pack(raw)), raw)

    @unittest.skipUnless(compress.available(), "zstd нужен Python 3.14+")
    def test_new_blobs_are_zstd(self):
        self.assertEqual(compress.pack(b"x" * 1000)[:4], compress.ZSTD_MAGIC)

    @unittest.skipUnless(compress.available(), "zstd нужен Python 3.14+")
    def test_http_answers_in_zstd_when_asked(self):
        s = Server()
        try:
            for path in ("/static/js/app.js", "/api/routes"):
                req = urllib.request.Request(s.base + path, headers={"Accept-Encoding": "zstd, gzip"})
                with urllib.request.urlopen(req) as r:
                    self.assertEqual(r.headers["Content-Encoding"], "zstd", path)
                    body = compress.unpack(r.read())
                self.assertTrue(body)
            req = urllib.request.Request(s.base + "/static/js/app.js", headers={"Accept-Encoding": "gzip"})
            with urllib.request.urlopen(req) as r:
                self.assertEqual(r.headers["Content-Encoding"], "gzip")
        finally:
            s.close()


if __name__ == "__main__":
    unittest.main()
