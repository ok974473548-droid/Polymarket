"""Exercise Android/Web autopilot commands through the actual HTTP routes and temporary SQLite."""
import time
import unittest
from unittest.mock import patch

from kontur import autopilot, db as store, state as svc, worker
from kontur import polymarket as pm
from test_autopilot import NOW, store_candidate, wallet
from test_ops import Server


class AutopilotCommandsTest(unittest.TestCase):
    def setUp(self):
        self.server = Server()
        self.addCleanup(self.server.close)
        self.db = store.connect(self.server.path)
        self.addCleanup(self.db.close)
        for fixture in (
            patch.object(time, "time", return_value=NOW),
            patch.object(pm, "fetch", side_effect=AssertionError("Unexpected external API call")),
            patch.object(pm, "trades_page", return_value={"rows": [], "next": None}),
            patch.object(pm, "positions_page", return_value={"rows": [], "next": None}),
        ):
            fixture.start()
            self.addCleanup(fixture.stop)
        status, response, headers = self.server.call(
            "/api/auth/setup", {"username": "Fixture", "password": "fixture-passphrase"}
        )
        self.assertEqual(status, 200, response)
        self.cookie = headers["Set-Cookie"].split(";")[0]
        self.uid = self.db.execute("SELECT id FROM users").fetchone()[0]

    def call(self, path, body=None, status=200):
        code, data, _ = self.server.call(path, body, cookie=self.cookie)
        self.assertEqual(code, status, data)
        return data

    def overview(self):
        return self.call("/api/autopilot")

    def balance(self, account=None):
        path = "/api/account" if account is None else f"/api/account?id={account}"
        return self.call(path)["cash"]

    def start(self, budget=0):
        return self.call("/api/autopilot/enable", {"on": True, "budget": budget})["account"]["id"]

    def test_first_start_saves_lineup_before_creating_account_and_funding_it(self):
        self.assertIsNone(self.overview()["account"])
        self.assertEqual(self.balance(), 1000)
        data = self.call("/api/autopilot/settings", {"active_count": 12})
        self.assertEqual(data["active_count"], 12)
        self.assertIsNone(self.overview()["account"])
        first = self.call("/api/autopilot/enable", {"on": True, "budget": 125.25})
        self.assertTrue(first["enabled"])
        self.assertEqual(first["settings"]["active_count"], 12)
        self.assertEqual(self.balance(first["account"]["id"]), 125.25)
        self.assertEqual(self.balance(), 874.75)
        self.assertEqual(self.call("/api/session")["account"]["cash"], 874.75)
        self.assertEqual([row["kind"] for row in self.call("/api/autopilot/log")][:2], ["enable", "settings"])

    def test_transfer_then_withdraw_moves_money_between_actual_accounts(self):
        account = self.start(100)
        self.call("/api/account/transfer", {"id": account, "amount": 25.75})
        self.assertEqual(self.balance(account), 125.75)
        self.assertEqual(self.balance(), 874.25)
        self.call("/api/account/withdraw", {"id": account, "amount": 10.25})
        self.assertEqual(self.balance(account), 115.5)
        self.assertEqual(self.balance(), 884.5)
        self.call("/api/account/withdraw", {"id": account, "amount": 116}, status=400)
        self.assertEqual(self.balance(account), 115.5)
        self.assertEqual(self.balance(), 884.5)
        self.assertEqual(self.call("/api/session")["account"]["cash"], 884.5)

    def test_player_bench_and_restore_return_card_and_keep_a_real_journal(self):
        self.call("/api/autopilot/settings", {"active_count": 3})
        self.start()
        leader = wallet(211)
        self.call("/api/autopilot/action", {"wallet": leader, "action": "bench"})
        self.assertEqual(self.call(f"/api/autopilot/player?wallet={leader}")["card"]["state"], "bench")
        duplicate = self.call("/api/autopilot/action", {"wallet": leader, "action": "bench"}, status=400)
        self.assertIn("уже в автопилоте", duplicate["error"])
        self.assertEqual(len([r for r in self.call("/api/autopilot/log") if r["wallet"] == leader and r["kind"] == "manual"]), 1)
        self.call("/api/autopilot/action", {"wallet": leader, "action": "ban"})
        self.assertEqual(self.call(f"/api/autopilot/player?wallet={leader}")["card"]["state"], "banned")
        restored = self.call("/api/autopilot/action", {"wallet": leader, "action": "restore"})
        self.assertEqual(restored["card"]["state"], "active")
        self.assertEqual(self.call(f"/api/autopilot/decisions?wallet={leader}&limit=10")[0]["kind"], "promote")
        self.assertEqual(self.call("/api/autopilot/log")[0]["wallet"], leader)
        for member in (wallet(310), wallet(311)):
            self.call("/api/autopilot/action", {"wallet": member, "action": "bench"})
            self.call("/api/autopilot/action", {"wallet": member, "action": "promote"})
        overflow = wallet(312)
        self.call("/api/autopilot/action", {"wallet": overflow, "action": "bench"})
        self.call("/api/autopilot/action", {"wallet": overflow, "action": "ban"})
        restored = self.call("/api/autopilot/action", {"wallet": overflow, "action": "restore"})
        self.assertEqual(restored["card"]["state"], "bench")
        self.assertEqual(len(self.overview()["players"]["active"]), 3)

    def test_review_schedules_real_worker_then_publishes_promotion(self):
        self.call("/api/autopilot/settings", {
            "active_count": 3,
            "bench_size": 0,
            "selection": "winrate",
            "retention_mode": "legacy",
            "history_window": "180",
        })
        self.start(50)
        candidate = wallet(212)
        store_candidate(self.db, candidate, name="Игрок фикстуры")
        svc.ap_set(self.db, self.uid, review_now=0, reviewed=NOW)
        self.assertEqual(self.overview()["players"]["active"], [])
        self.assertEqual(self.call("/api/autopilot/review", {}), {"ok": True})
        self.assertEqual(svc.ap_get(self.db, self.uid, "review_now"), 1)
        self.assertEqual(self.overview()["players"]["active"], [])
        worker.job_autopilot(self.db)
        self.assertEqual(svc.ap_get(self.db, self.uid, "review_now"), 0)
        self.assertEqual([r["wallet"] for r in self.overview()["players"]["active"]], [candidate])
        self.assertTrue(any(r["wallet"] == candidate for r in self.call("/api/autopilot/log")))
        decisions = self.call(f"/api/autopilot/decisions?wallet={candidate}&limit=10")
        self.assertTrue(any(r["kind"] == "promote" for r in decisions))

    def test_player_and_portfolio_reset_keep_closed_history_and_reject_stale_quotes(self):
        self.call("/api/autopilot/settings", {"active_count": 5, "max_portfolio_drawdown_pct": 10, "history_window": "180"})
        account = self.start(500)
        leader = wallet(213)
        self.call("/api/autopilot/action", {"wallet": leader, "action": "bench"})
        self.call("/api/autopilot/action", {"wallet": leader, "action": "promote"})
        autopilot.check_risk(self.db, self.uid)
        copy_id = self.db.execute(
            "SELECT copy_trade_id FROM ap_players WHERE user_id=? AND wallet=?", (self.uid, leader)
        ).fetchone()[0]
        self.db.execute(
            """INSERT INTO ap_bets(user_id,account_id,wallet,copy_trade_id,token_id,condition_id,event_slug,
               opened,shares,bought,cost,proceeds,status,closed,pnl)
               VALUES(?,?,?,?,'closed-fixture','fixture','fixture',?,0,200,100,20,'closed',?,-80)""",
            (self.uid, account, leader, copy_id, NOW - 100, NOW),
        )
        self.db.execute("UPDATE accounts SET balance=balance-80 WHERE id=?", (account,))
        autopilot.check_risk(self.db, self.uid)
        self.assertTrue(self.overview()["risk"]["drawdown_latched"])
        self.assertTrue(self.call(f"/api/autopilot/player?wallet={leader}")["card"]["risk"]["pause_latched"])
        closed = self.call("/api/autopilot/bets?status=closed")
        self.assertEqual(closed[0]["pnl"], -80)
        self.db.execute(
            """INSERT INTO positions(account_id,token_id,condition_id,shares,cost,bought,last_price,price_at,status,updated)
               VALUES(?,'stale-fixture','fixture',10,5,10,0.5,?,'open',?)""",
            (account, NOW - 1000, NOW - 1000),
        )
        error = self.call("/api/autopilot/risk/reset", {}, status=400)
        self.assertIn("котировок", error["error"])
        self.db.execute("DELETE FROM positions WHERE token_id='stale-fixture'")
        reset_player = self.call("/api/autopilot/risk/reset", {"wallet": leader})
        self.assertEqual(reset_player["pnl_anchor"], -80)
        self.assertFalse(reset_player["pause_latched"])
        self.assertTrue(self.overview()["risk"]["drawdown_latched"])
        reset_portfolio = self.call("/api/autopilot/risk/reset", {})
        self.assertFalse(reset_portfolio["drawdown_latched"])
        self.assertEqual(reset_portfolio["baseline_equity"], 420)
        self.assertEqual(self.call("/api/autopilot/bets?status=closed"), closed)
        decisions = self.call("/api/autopilot/decisions")
        self.assertEqual(sum(r["kind"] == "player_reset" for r in decisions), 1)
        self.assertEqual(sum(r["kind"] == "portfolio_reset" for r in decisions), 1)
