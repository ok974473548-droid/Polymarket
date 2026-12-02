"""Verify Copy financial and deletion commands against HTTP handlers and isolated SQLite."""

import unittest
from unittest.mock import patch

from kontur import db as store
from kontur import polymarket as pm
from test_ops import Server


class CopyCommandsTest(unittest.TestCase):
    def setUp(self):
        self.server = Server()
        self.addCleanup(self.server.close)
        self.db = store.connect(self.server.path)
        self.addCleanup(self.db.close)
        offline = patch.object(pm, "fetch", side_effect=AssertionError("Unexpected external API call"))
        offline.start()
        self.addCleanup(offline.stop)
        source = patch.object(pm, "trades_page", return_value={"rows": [], "next": None})
        source.start()
        self.addCleanup(source.stop)
        status, result, headers = self.server.call(
            "/api/auth/setup", {"username": "Fixture", "password": "fixture-passphrase"}
        )
        self.assertEqual(status, 200, result)
        self.cookie = headers["Set-Cookie"].split(";")[0]

    def call(self, path, body=None, status=200):
        actual, result, _ = self.server.call(path, body, cookie=self.cookie)
        self.assertEqual(actual, status, result)
        return result

    def balance(self, profile=None):
        path = "/api/account" if profile is None else f"/api/account?id={profile}"
        return self.call(path)["cash"]

    def test_profile_deposit_and_withdraw_target_only_the_selected_account(self):
        left = self.call("/api/copy/profile", {"name": "Первый"})["id"]
        right = self.call("/api/copy/profile", {"name": "Второй"})["id"]
        self.call("/api/account/deposit", {"id": right, "amount": 100})
        self.assertEqual((self.balance(), self.balance(left), self.balance(right)), (1000, 0, 100))
        self.call("/api/account/withdraw", {"id": right, "amount": 25.75})
        self.assertEqual((self.balance(), self.balance(left), self.balance(right)), (1025.75, 0, 74.25))
        self.call("/api/account/withdraw", {"id": right, "amount": 100}, status=400)
        self.assertEqual((self.balance(), self.balance(left), self.balance(right)), (1025.75, 0, 74.25))

    def test_delete_one_copy_preserves_positions_and_delete_profile_requires_selling(self):
        self.assertEqual(self.call("/api/copy/profiles"), [])
        profile = self.call("/api/copy/profile", {"name": "Фикстура"})["id"]
        self.call("/api/account/deposit", {"id": profile, "amount": 100})
        first = self.call("/api/copy/trade", {
            "account": profile, "leader": "0x" + "a" * 40, "sizing": "fixed", "amount": 25,
        })["id"]
        second = self.call("/api/copy/trade", {
            "account": profile, "leader": "0x" + "b" * 40, "sizing": "fixed", "amount": 25,
        })["id"]
        self.db.execute(
            """INSERT INTO positions(account_id, token_id, condition_id, shares, cost, bought, last_price, status, updated)
               VALUES(?, 'fixture-token', 'fixture-condition', 20, 10, 20, 0.5, 'open', 1)""",
            (profile,),
        )
        positions = self.call(f"/api/account/positions?id={profile}&status=open")
        self.assertEqual(len(positions), 1)
        self.assertEqual(self.call("/api/copy/trade/delete", {"id": first}), {"deleted": first})
        self.assertEqual(self.call(f"/api/account/positions?id={profile}&status=open"), positions)
        self.assertEqual([row["id"] for row in self.call(f"/api/copy/trades?account={profile}")], [second])
        refusal = self.call("/api/copy/profile/delete", {"id": profile}, status=400)
        self.assertIn("Сначала продайте", refusal["error"])
        self.assertEqual(self.balance(profile), 100)
        self.db.execute("DELETE FROM positions WHERE account_id=?", (profile,))
        self.assertEqual(self.call("/api/copy/profile/delete", {"id": profile}), {"deleted": profile})
        self.assertEqual(self.call("/api/copy/profiles"), [])
        self.assertEqual(self.balance(), 1100)
