"""1.57: the person's own order of the starred items (drag in the Android app)."""
import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch

import app
from kontur import auth, watchlist
from kontur import db as store


class WatchlistOrder(unittest.TestCase):
    def setUp(self):
        self.dir = tempfile.TemporaryDirectory()
        path = str(Path(self.dir.name) / "t.sqlite3")
        store.init(path)
        self.db = store.connect(path)
        self.uid = auth.create_user(self.db, "owner", "password123", admin=True)
        clock = iter(range(1000, 2000))
        self.time = patch.object(watchlist.time, "time", side_effect=lambda: float(next(clock)))
        self.time.start()

    def tearDown(self):
        self.time.stop()
        self.db.close()
        self.dir.cleanup()

    def star(self, kind, key):
        return watchlist.toggle(self.db, self.uid, {"kind": kind, "key": key, "on": True, "label": key})

    def keys(self, kind="event"):
        return [r["key"] for r in watchlist.listing(self.db, self.uid) if r["kind"] == kind]

    def test_column_added_by_migration(self):
        cols = {r[1] for r in self.db.execute("PRAGMA table_info(watchlist)")}
        self.assertIn("pos", cols)

    def test_newest_first_until_placed_by_hand(self):
        for key in ("rain", "snow", "wind"):
            self.star("event", key)
        self.assertEqual(self.keys(), ["wind", "snow", "rain"])     # as before 1.57

    def test_reorder_keeps_the_order_and_a_new_star_goes_on_top(self):
        for key in ("rain", "snow", "wind"):
            self.star("event", key)
        res = watchlist.reorder(self.db, self.uid, {"kind": "event", "keys": ["rain", "wind", "snow"]})
        self.assertEqual(res["keys"], ["rain", "wind", "snow"])
        self.assertEqual(self.keys(), ["rain", "wind", "snow"])
        self.star("event", "hail")
        self.assertEqual(self.keys(), ["hail", "rain", "wind", "snow"])
        watchlist.toggle(self.db, self.uid, {"kind": "event", "key": "wind", "on": False})
        self.assertEqual(self.keys(), ["hail", "rain", "snow"])

    def test_missing_and_unknown_keys(self):
        for key in ("rain", "snow", "wind"):
            self.star("event", key)
        # «wind» is not in the list: it keeps its place after the listed ones; «fog» is not starred: ignored
        res = watchlist.reorder(self.db, self.uid, {"kind": "event", "keys": ["snow", "fog", "rain", "snow"]})
        self.assertEqual(res["keys"], ["snow", "rain", "wind"])
        self.assertEqual(self.keys(), ["snow", "rain", "wind"])

    def test_kinds_are_ordered_apart(self):
        self.star("event", "rain")
        self.star("event", "snow")
        trader = "0x" + "a" * 40
        self.star("trader", trader)
        watchlist.reorder(self.db, self.uid, {"kind": "event", "keys": ["rain", "snow"]})
        self.assertEqual(self.keys(), ["rain", "snow"])
        self.assertEqual(self.keys("trader"), [trader])

    def test_bad_requests(self):
        with self.assertRaises(ValueError):
            watchlist.reorder(self.db, self.uid, {"kind": "market", "keys": []})
        with self.assertRaises(ValueError):
            watchlist.reorder(self.db, self.uid, {"kind": "event", "keys": "rain"})
        with self.assertRaises(ValueError):
            watchlist.reorder(self.db, self.uid, {"kind": "event", "keys": ["bad slug!"]})

    def test_route_is_registered_for_signed_in_people(self):
        route = app.ROUTES[("POST", "/api/watchlist/order")]
        self.assertEqual(route.access, "user")


if __name__ == "__main__":
    unittest.main()
