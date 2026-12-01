"""Risk checks at execution boundaries and durable, user-isolated decision history."""

import json
import time
from unittest.mock import patch

import app
from kontur import auth, autopilot, copytrade, trading
from kontur import db as store
from kontur import state as svc
from test_trading import Base, COND, YES, book


class CopyExecutionGuards(Base):
    def setUp(self):
        super().setUp()
        self.aid = copytrade.create_profile(self.db, self.uid, "Проверка ограничений")["id"]
        trading.transfer_from_main(self.db, self.uid, self.aid, 100)
        self.cid = self.db.execute("""INSERT INTO copy_trades(account_id,leader,sizing,amount,created)
                                       VALUES(?,?,'fixed',10,?)""",
                                   (self.aid, "0x" + "12" * 20, time.time())).lastrowid

    def waiting_buy(self):
        return trading.place(self.db, self.uid,
                             {"side": "buy", "type": "limit", "condition": COND, "token": YES,
                              "shares": 20, "price": .30},
                             account_id=self.aid, source="copy", copy_trade_id=self.cid)

    def test_paused_account_cancels_waiting_buy_and_returns_reserve(self):
        order = self.waiting_buy()
        self.assertEqual(order["status"], "open")
        self.assertAlmostEqual(self.balance(self.aid), 94)
        copytrade.pause_profile(self.db, self.uid, self.aid, True)
        count = trading.match_resting(self.db, {YES: book(asks=((.29, 100),))})
        self.assertEqual(count, 0)
        row = self.db.execute("SELECT status,reserved FROM orders WHERE id=?", (order["id"],)).fetchone()
        self.assertEqual(tuple(row), ("cancelled", 0))
        self.assertAlmostEqual(self.balance(self.aid), 100)
        self.assertEqual(self.db.execute("SELECT COUNT(*) FROM fills").fetchone()[0], 0)

    def test_removed_player_cannot_fill_old_limit_buy(self):
        order = self.waiting_buy()
        self.db.execute("UPDATE copy_trades SET mode='exit' WHERE id=?", (self.cid,))
        trading.match_resting(self.db, {YES: book(asks=((.29, 100),))})
        self.assertEqual(self.db.execute("SELECT status FROM orders WHERE id=?", (order["id"],)).fetchone()[0], "cancelled")
        self.assertAlmostEqual(self.balance(self.aid), 100)

    def test_buy_guard_rechecked_inside_placement_transaction(self):
        with patch.object(trading, "_copy_buy_reason", side_effect=[None, "Достигнут предел риска"]):
            with self.assertRaisesRegex(ValueError, "предел риска"):
                self.waiting_buy()
        self.assertEqual(self.db.execute("SELECT COUNT(*) FROM orders").fetchone()[0], 0)
        self.assertAlmostEqual(self.balance(self.aid), 100)

    def test_guard_rechecked_before_resting_fill(self):
        order = self.waiting_buy()
        with patch.object(trading, "_copy_buy_reason", side_effect=[None, "Покупки на паузе"]):
            self.assertEqual(trading.match_resting(self.db, {YES: book(asks=((.29, 100),))}), 0)
        self.assertEqual(self.db.execute("SELECT status FROM orders WHERE id=?", (order["id"],)).fetchone()[0], "cancelled")
        self.assertAlmostEqual(self.balance(self.aid), 100)

    def test_exit_mode_keeps_leader_sales_available(self):
        bought = trading.place(self.db, self.uid,
                               {"side": "buy", "type": "market", "condition": COND, "token": YES, "amount": 20},
                               account_id=self.aid, source="copy", copy_trade_id=self.cid)
        self.db.execute("UPDATE copy_trades SET mode='exit' WHERE id=?", (self.cid,))
        sold = trading.place(self.db, self.uid,
                             {"side": "sell", "type": "market", "condition": COND, "token": YES,
                              "shares": bought["filled"]},
                             account_id=self.aid, source="copy", copy_trade_id=self.cid)
        self.assertEqual(sold["status"], "filled")
        self.assertAlmostEqual(trading.available_shares(self.db, self.aid, YES), 0)

    def copied_lot(self, wallet, shares, cost):
        self.db.execute("""INSERT INTO ap_bets(user_id,account_id,wallet,token_id,condition_id,opened,shares,bought,cost)
                           VALUES(?,?,?,?,?,?,?,?,?)""",
                        (self.uid, self.aid, wallet, YES, COND, time.time(), shares, shares, cost))

    def test_manual_sale_allocates_actual_net_proceeds_across_players(self):
        bought = trading.place(self.db, self.uid,
                               {"side": "buy", "type": "market", "condition": COND, "token": YES, "amount": 40},
                               account_id=self.aid)
        self.copied_lot("0x" + "12" * 20, bought["filled"] * .6, 24)
        self.copied_lot("0x" + "34" * 20, bought["filled"] * .4, 16)
        self.book = book(bids=((.38, 20), (.35, 100)))
        sold = trading.place(self.db, self.uid,
                             {"side": "sell", "type": "market", "condition": COND, "token": YES,
                              "shares": round(bought["filled"] / 2, 6)}, account_id=self.aid)
        net = sold["filled"] * sold["avg"] - sold["fees"]
        lots = store.rows(self.db.execute("SELECT * FROM ap_bets ORDER BY id"))
        self.assertAlmostEqual(lots[0]["proceeds"], net * .6, places=5)
        self.assertAlmostEqual(lots[1]["proceeds"], net * .4, places=5)
        self.assertAlmostEqual(sum(lot["shares"] for lot in lots), bought["filled"] - sold["filled"], places=5)
        svc.ap_set(self.db, self.uid, account_id=self.aid)
        autopilot.sync_bets(self.db, self.uid)
        self.assertAlmostEqual(self.db.execute("SELECT SUM(proceeds) FROM ap_bets").fetchone()[0], net, places=5)

    def test_manual_resting_sell_includes_fees_and_unattributed_holdings(self):
        self.market["feeSchedule"]["takerOnly"] = False
        bought = trading.place(self.db, self.uid,
                               {"side": "buy", "type": "market", "condition": COND, "token": YES, "amount": 40},
                               account_id=self.aid)
        self.copied_lot("0x" + "12" * 20, bought["filled"] * .6, 24)
        order = trading.place(self.db, self.uid,
                              {"side": "sell", "type": "limit", "condition": COND, "token": YES,
                               "shares": 20, "price": .70}, account_id=self.aid)
        self.assertEqual(order["status"], "open")
        self.assertEqual(trading.match_resting(self.db, {YES: book(bids=((.72, 100),))}), 1)
        result = self.db.execute("SELECT filled_cost,fees FROM orders WHERE id=?", (order["id"],)).fetchone()
        self.assertGreater(result["fees"], 0)
        lot = self.db.execute("SELECT shares,proceeds FROM ap_bets").fetchone()
        self.assertAlmostEqual(lot["proceeds"], (result["filled_cost"] - result["fees"]) * .6, places=5)
        self.assertAlmostEqual(lot["shares"], bought["filled"] * .6 - 12, places=5)


class DecisionHistoryTests(Base):
    def record(self, uid, wallet="", value=123):
        self.db.execute("""INSERT INTO ap_decisions(user_id,wallet,at,kind,policy_version,reason,snapshot)
                           VALUES(?,?,?,'risk',2,'Ограничение риска',?)""",
                        (uid, wallet, time.time(), json.dumps({"pnl": value})))

    def test_history_reads_only_current_user_and_decodes_snapshot(self):
        other = auth.create_user(self.db, "second", "password123")
        wallet = "0x" + "34" * 20
        self.record(self.uid, wallet, 123)
        self.record(other, wallet, 999)
        self.record(self.uid, "0x" + "56" * 20, 456)
        rows = app.call_route(self.db, "GET", "/api/autopilot/decisions", {"wallet": [wallet]}, {}, {"id": self.uid}, None)
        self.assertEqual(len(rows), 1)
        self.assertEqual(rows[0]["snapshot"], {"pnl": 123})
        rows = app.call_route(self.db, "GET", "/api/autopilot/decisions", {"limit": ["1"]}, {}, {"id": self.uid}, None)
        self.assertEqual(len(rows), 1)
        self.assertEqual(rows[0]["snapshot"], {"pnl": 456})

    def test_repeated_schema_init_preserves_history_and_money(self):
        self.record(self.uid)
        balance = self.balance()
        self.db.close()
        store.init(self.path)
        store.init(self.path)
        self.db = store.connect(self.path)
        self.assertEqual(self.balance(), balance)
        self.assertEqual(self.db.execute("SELECT COUNT(*) FROM ap_decisions").fetchone()[0], 1)

    def test_user_deletion_cascades_decision_history(self):
        self.record(self.uid)
        self.db.execute("DELETE FROM users WHERE id=?", (self.uid,))
        self.assertEqual(self.db.execute("SELECT COUNT(*) FROM ap_decisions").fetchone()[0], 0)
