"""1.38 numbered migrations: a fresh database and a 1.37 database reach the same schema; the kv state moves once
into its tables with the same meaning; running the start-up again changes nothing."""
import json
import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch

from kontur import autopilot, copytrade
from kontur import db as store
from kontur import state as svc

OLD_SCHEMA = (Path(__file__).parent / "data" / "schema_1_37.sql").read_text()


def shape(db):
    """Tables -> {column: (type, notnull, default)} and the index names; order of columns is not compared."""
    out = {}
    for (name,) in db.execute("SELECT name FROM sqlite_master WHERE type='table' AND name NOT LIKE 'sqlite_%' AND name NOT LIKE 'search_fts_%'"):
        out[name] = {r[1]: (r[2].upper(), r[3], r[4]) for r in db.execute(f"PRAGMA table_info({name})")}
    out["~indexes"] = sorted(r[0] for r in db.execute("SELECT name FROM sqlite_master WHERE type='index' AND sql IS NOT NULL"))
    return out


class MigrationTest(unittest.TestCase):
    def setUp(self):
        self.dir = tempfile.TemporaryDirectory()
        self.fresh = str(Path(self.dir.name) / "fresh.sqlite3")
        self.old = str(Path(self.dir.name) / "old.sqlite3")

    def tearDown(self):
        self.dir.cleanup()

    def make_old(self):
        db = store.connect(self.old)
        db.executescript(OLD_SCHEMA)
        db.execute("INSERT INTO users(id, username, pw_hash, pw_salt, is_admin, created) VALUES(7, 'boss', 'h', '00', 1, 0)")
        db.execute("INSERT INTO accounts(id, user_id, kind, name, balance, created) VALUES(30, 7, 'copy', 'Автопилот', 0, 0)")
        db.execute("INSERT INTO copy_trades(id, account_id, leader, sizing, created) VALUES(55, 30, '0xabc', 'fixed', 0)")
        db.execute("INSERT INTO copy_trades(id, account_id, leader, sizing, created) VALUES(56, 30, '0xdef', 'fixed', 0)")
        rows = {
            "ap:7:settings": json.dumps({"enabled": True, "active_count": 9}),
            "ap:7:account": "30",
            "ap:7:policy_started": "1700000000.5",
            "ap:7:reviewed": "1700000100",
            "ap:7:review_now": "1",
            "ap:7:bootstrapped": "9",
            "ap:7:backtest": json.dumps({"now": 1}),
            "ap:7:backtest_req": "",
            "ap:7:risk:portfolio": json.dumps({"state": "watch"}),
            "ap:7:risk:player:0xabc": json.dumps({"state": "paused"}),
            "ap:7:trial:55": "1",
            "ap:7:trial:56": "0",
            "ap:99:settings": "{}",                      # a person deleted long ago: not moved
            "scout:wanted": "1", "scout:rescored": "12", "search:crawl": json.dumps({"offset": 300}),
            "tags": json.dumps({"rows": [{"slug": "politics"}]}), "calibration": json.dumps({"n": 3}), "push:vapid": "ab" * 32,
            "cats:0xabc": json.dumps({"_at": 1700000000, "politics": {"positions": 3}}), "catreq:0xdef": "1",
            "something:unknown": "x",
        }
        db.executemany("INSERT INTO kv VALUES(?,?)", rows.items())
        db.close()
        return rows

    def test_old_and_fresh_reach_the_same_schema(self):
        store.init(self.fresh)
        self.make_old()
        store.init(self.old)
        fresh, old = store.connect(self.fresh), store.connect(self.old)
        try:
            self.assertEqual(shape(old), shape(fresh))
            self.assertEqual([v["version"] for v in store.versions(old)], [v for v, _, _ in store.STEPS])
            self.assertEqual(store.version(fresh), store.STEPS[-1][0])
        finally:
            fresh.close()
            old.close()

    def test_kv_state_moves_with_the_same_meaning(self):
        rows = self.make_old()
        store.init(self.old)
        db = store.connect(self.old)
        try:
            self.assertEqual(autopilot.account_id(db, 7), 30)
            self.assertEqual(autopilot.users(db), [7])
            self.assertTrue(autopilot.is_autopilot_account(db, 30))
            self.assertEqual(copytrade._autopilot_ids(db), {30})
            s = autopilot.settings(db, 7)
            self.assertTrue(s["enabled"])
            self.assertEqual(s["active_count"], 9)
            ap = svc.ap(db, 7)
            self.assertEqual((ap["policy_started"], ap["reviewed"], ap["review_now"], ap["bootstrapped"], ap["backtest_req"]),
                             (1700000000.5, 1700000100.0, 1, 9, 0))
            self.assertEqual(autopilot.backtest_result(db, 7), {"now": 1})
            self.assertEqual(svc.risk_load(db, autopilot._portfolio_key(7)), {"state": "watch"})
            self.assertEqual(svc.risk_load(db, autopilot._player_key(7, "0xabc")), {"state": "paused"})
            self.assertEqual(dict(db.execute("SELECT id, ap_trial FROM copy_trades").fetchall()), {55: 1, 56: 0})
            self.assertEqual(svc.get(db, "scout:wanted"), "1")
            self.assertEqual(svc.get_json(db, "search:crawl"), {"offset": 300})
            self.assertEqual(svc.get(db, "push:vapid"), rows["push:vapid"])
            self.assertEqual(db.execute("SELECT at FROM wallet_categories WHERE wallet='0xabc'").fetchone()[0], 1700000000)
            self.assertEqual(db.execute("SELECT wallet FROM wallet_category_requests").fetchall()[0][0], "0xdef")
            info = store.versions(db)[1]["info"]
            self.assertIn("оставлено в kv 2", info)        # the deleted person and the unknown key
            self.assertEqual(db.execute("SELECT COUNT(*) FROM kv").fetchone()[0], len(rows))   # kv kept as a copy
            self.assertIsNone(svc.ap_get(db, 99, "settings"))
        finally:
            db.close()

    def test_running_again_changes_nothing(self):
        self.make_old()
        store.init(self.old)
        db = store.connect(self.old)
        svc.ap_set(db, 7, review_now=0)                  # the app moves on after the migration
        before = (store.versions(db), svc.ap(db, 7))
        db.close()
        store.init(self.old)
        db = store.connect(self.old)
        try:
            self.assertEqual((store.versions(db), svc.ap(db, 7)), before)
        finally:
            db.close()

    def test_a_failing_step_leaves_no_trace(self):
        store.init(self.fresh)
        db = store.connect(self.fresh)

        def broken(d):
            d.execute("UPDATE users SET username='x'")
            raise RuntimeError("сбой посреди шага")

        try:
            with self.assertRaises(RuntimeError):
                store.migrate(db, [*store.STEPS, (99, "тест", broken)])
            self.assertEqual(store.version(db), store.STEPS[-1][0])
        finally:
            db.close()

    def test_side_files_hold_market_and_search_and_can_be_deleted(self):
        """1.40 (П16): Polymarket data and the search index are in their own files; deleting them loses no money."""
        import os
        self.make_old()
        db = store.connect(self.old)
        db.execute("INSERT INTO cache(key, stamp, body) VALUES('k', 1, 'x')")
        db.execute("INSERT INTO search_items(kind, key, title, updated) VALUES('event', 'e', 'Bitcoin', 1)")
        db.execute("INSERT INTO search_fts(rowid, title, body) VALUES(last_insert_rowid(), 'Bitcoin', '')")
        db.close()
        store.init(self.old)
        db = store.connect(self.old)
        try:
            main_tables = {r[0] for r in db.execute("SELECT name FROM main.sqlite_master WHERE type='table'")}
            self.assertFalse(main_tables & set(store.MARKET_TABLES + store.SEARCH_TABLES))
            self.assertEqual(db.execute("SELECT body FROM market.cache WHERE key='k'").fetchone()[0], "x")
            self.assertEqual(db.execute("SELECT rowid FROM search_fts WHERE search_fts MATCH 'bitcoin'").fetchone()[0],
                             db.execute("SELECT id FROM search.search_items WHERE key='e'").fetchone()[0])
            self.assertEqual(autopilot.account_id(db, 7), 30)
        finally:
            db.close()
        for side in store.side_paths(self.old).values():
            for suffix in ("", "-wal", "-shm"):
                if os.path.exists(side + suffix):
                    os.remove(side + suffix)
        store.init(self.old)
        db = store.connect(self.old)
        try:
            self.assertEqual(db.execute("SELECT COUNT(*) FROM cache").fetchone()[0], 0)    # made again, empty
            self.assertEqual(autopilot.account_id(db, 7), 30)                               # the money file is untouched
        finally:
            db.close()

    def test_move_survives_a_stop_between_copy_and_drop(self):
        self.make_old()
        db = store.connect(self.old)
        db.execute("INSERT INTO cache(key, stamp, body) VALUES('k', 1, 'x')")
        db.close()
        store.init(self.fresh)          # the side files of an unrelated base exist; ours are made by init below
        real_drop = store._step_side_files

        def copy_only(d):               # copy, then «the server stops» before the drop
            with store.tx(d):
                d.execute("DELETE FROM market.cache")
                d.execute("INSERT INTO market.cache SELECT * FROM main.cache")
            raise RuntimeError("остановка")

        copy_only.own_tx = True
        steps = [(v, n, copy_only if v == 4 else f) for v, n, f in store.STEPS]
        with self.assertRaises(RuntimeError):
            with patch.object(store, "STEPS", steps):
                store.init(self.old)
        store.init(self.old)            # the real step runs again over the copy
        db = store.connect(self.old)
        try:
            self.assertEqual(db.execute("SELECT COUNT(*) FROM market.cache").fetchone()[0], 1)
            self.assertFalse(store._exists(db, "main", "cache"))
        finally:
            db.close()
        self.assertTrue(real_drop.own_tx)

    def test_unknown_service_names_are_refused(self):
        store.init(self.fresh)
        db = store.connect(self.fresh)
        try:
            with self.assertRaises(KeyError):
                svc.put(db, "anything:else", "1")
            with self.assertRaises(KeyError):
                svc.ap_set(db, 1, colour="red")
        finally:
            db.close()


if __name__ == "__main__":
    unittest.main()
