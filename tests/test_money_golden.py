"""1.38 golden money tests: a fixed sequence of trades must give exactly the recorded balances, ledger, positions and
orders, to 1e-6 $. Any later change of the trading engine (integer money, a ledger of entries, a queue model) is
checked against this reference first: the same scenario must keep giving the same money unless the change is
intended, explained in README («было → стало») and the reference is rewritten with KONTUR_GOLDEN_UPDATE=1.

The money self-check (kontur/audit.py) must find nothing in the result, and must find a planted error.
"""
import json
import os
import unittest
from pathlib import Path

from test_trading import COND, NO, YES, Base, book, gamma_market

from kontur import audit, copytrade, journal, trading
from kontur import db as store

GOLDEN = Path(__file__).parent / "data" / "money_golden.json"


def dump(snap):
    """One row per line: a change of the reference reads as a short diff."""
    parts = [f' "{k}": [\n' + ",\n".join("  " + json.dumps(r, ensure_ascii=False) for r in v) + "\n ]" for k, v in snap.items()]
    return "{\n" + ",\n".join(parts) + "\n}\n"


class GoldenMoneyTest(Base):
    def scenario(self):
        db, uid, main = self.db, self.uid, self.acc["id"]
        buy = lambda **kw: trading.place(db, uid, {"condition": COND, "side": "buy", **kw})            # noqa: E731
        sell = lambda **kw: trading.place(db, uid, {"condition": COND, "side": "sell", **kw})          # noqa: E731
        trading.deposit(db, uid, main, 250)
        trading.withdraw(db, uid, main, 50.5)
        buy(type="market", token=YES, amount=40)                                   # taker fee, one level
        buy(type="market", token=YES, amount=73.37)                                # walks two levels
        rest = buy(type="limit", token=YES, shares=50, price=0.30)                 # rests, reserve 15
        self.book = book(asks=((0.29, 20),))
        trading.match_resting(db, {YES: self.book}, now=1e12)                      # 20 filled as maker
        self.book = book(asks=((0.28, 500),))
        trading.match_resting(db, {YES: self.book}, now=2e12)                      # the other 30
        open_one = buy(type="limit", token=YES, shares=40, price=0.21)
        trading.cancel(db, uid, open_one["id"])                                    # reserve back
        self.book = book(bids=((0.52, 30), (0.50, 400)))
        held = trading.available_shares(db, main, YES)
        sell(type="market", token=YES, shares=round(held / 3, 4))                  # partial sale, two bid levels
        profile = copytrade.create_profile(db, uid, "Киты")
        trading.transfer_from_main(db, uid, profile["id"], 120)
        self.book = book(asks=((0.62, 1000),))
        trading.place(db, uid, {"condition": COND, "side": "buy", "type": "market", "token": NO, "amount": 33.33},
                      account_id=profile["id"])
        trading.withdraw(db, uid, profile["id"], 20)                               # back to main
        left = buy(type="limit", token=YES, shares=10, price=0.15)                 # still open at settlement
        trading.settle(db, COND, gamma_market(closed=True, prices=("1", "0")))     # YES wins, open order released
        return [main, profile["id"]], rest, left

    def snapshot(self, accounts):
        db = self.db

        def rows(sql, args=()):
            return [[round(v, 6) if isinstance(v, float) else v for v in r] for r in db.execute(sql, args)]

        marks = ",".join("?" * len(accounts))
        return {
            "balances": rows(f"SELECT id, balance FROM accounts WHERE id IN ({marks}) ORDER BY id", accounts),
            "ledger": rows(f"SELECT account_id, kind, amount, balance_after FROM ledger WHERE account_id IN ({marks}) ORDER BY id", accounts),
            "positions": rows(f"""SELECT account_id, token_id, shares, cost, bought, realized, status, payout FROM positions
                                  WHERE account_id IN ({marks}) ORDER BY account_id, token_id""", accounts),
            "orders": rows(f"""SELECT account_id, side, type, status, filled_shares, filled_cost, fees, reserved FROM orders
                               WHERE account_id IN ({marks}) ORDER BY id""", accounts),
            "fills": rows(f"SELECT account_id, side, price, shares, fee, liquidity FROM fills WHERE account_id IN ({marks}) ORDER BY id", accounts),
            "equity": [[a, trading.equity(db, a)["total"]] for a in accounts],
        }

    def test_scenario_matches_reference(self):
        accounts, _, _ = self.scenario()
        got = self.snapshot(accounts)
        if os.environ.get("KONTUR_GOLDEN_UPDATE") == "1" or not GOLDEN.exists():
            GOLDEN.write_text(dump(got))
            if os.environ.get("KONTUR_GOLDEN_UPDATE") != "1":
                self.fail(f"Эталон не найден — записан заново в {GOLDEN.name}; проверьте его и запустите тесты ещё раз")
        want = json.loads(GOLDEN.read_text())
        for part in want:
            self.assertEqual(len(got[part]), len(want[part]), part)
            for g, w in zip(got[part], want[part]):
                self.assertEqual(len(g), len(w), part)
                for a, b in zip(g, w):
                    if isinstance(b, (int, float)) and not isinstance(b, bool) and b is not None and a is not None:
                        self.assertAlmostEqual(a, b, places=6, msg=f"{part}: {g} != {w}")
                    else:
                        self.assertEqual(a, b, f"{part}: {g} != {w}")

    def test_reference_is_sane(self):
        """Hand-checked facts the reference must contain, so a wrong reference cannot be recorded silently."""
        accounts, rest, left = self.scenario()
        snap = self.snapshot(accounts)
        main, profile = accounts
        # money only moves between the two accounts: start 1000 + 250 deposit − 50.5 withdrawn
        self.assertAlmostEqual(sum(x[2] for x in snap["ledger"] if x[1] in ("deposit", "withdraw")), 1000 + 250 - 50.5, places=6)
        self.assertAlmostEqual(sum(x[2] for x in snap["ledger"] if x[1] in ("transfer_in", "transfer_out")), 0, places=6)
        # the resting buy filled as maker at its own price, without a fee
        maker = [f for f in snap["fills"] if f[5] == "maker"]
        self.assertEqual([round(f[3], 6) for f in maker], [20, 30])
        self.assertTrue(all(f[2] == 0.30 and f[4] == 0 for f in maker))
        # nothing stays reserved after settlement; the order left open was released
        self.assertTrue(all(o[7] == 0 for o in snap["orders"]))
        status = {r[0]: r[1] for r in self.db.execute("SELECT id, status FROM orders")}
        self.assertEqual((status[rest["id"]], status[left["id"]]), ("filled", "cancelled"))
        # YES paid $1 a share, NO nothing; positions are closed
        pos = {(p[0], p[1]): p for p in snap["positions"]}
        self.assertEqual(pos[(main, YES)][6], "redeemed")
        self.assertEqual(pos[(profile, NO)][7], 0)
        self.assertEqual(self.db.execute("SELECT COUNT(*) FROM positions WHERE status='open'").fetchone()[0], 0)

    def test_self_check_finds_nothing_then_finds_a_planted_error(self):
        accounts, _, _ = self.scenario()
        res = audit.money_check(self.db)
        self.assertTrue(res["ok"], res["issues"])
        self.assertEqual((res["errors"], res["drifts"]), (0, 0))
        self.assertGreater(res["fills"], 5)
        # a balance changed past the ledger
        self.db.execute("UPDATE accounts SET balance=balance+0.37 WHERE id=?", (accounts[0],))
        res = audit.money_check(self.db)
        self.assertFalse(res["ok"])
        self.assertEqual({i["check"] for i in res["issues"]}, {"balance", "journal"})   # two independent checks
        self.assertTrue(all(abs(abs(i["diff"]) - 0.37) < 1e-6 for i in res["issues"]))
        self.db.execute("UPDATE accounts SET balance=balance-0.37 WHERE id=?", (accounts[0],))
        # a fill whose cash never reached the ledger
        self.db.execute("""INSERT INTO fills(order_id, account_id, token_id, side, price, shares, fee, liquidity, at)
                           SELECT id, account_id, token_id, 'buy', 0.5, 10, 0, 'taker', 0 FROM orders WHERE account_id=? LIMIT 1""",
                        (accounts[1],))
        res = audit.money_check(self.db)
        self.assertEqual([(i["account_id"], i["check"]) for i in res["issues"]], [(accounts[1], "trades")])
        self.assertAlmostEqual(res["issues"][0]["diff"], 5.0, places=6)

    def test_journal_agrees_with_the_tables_to_the_micro_dollar(self):
        """1.38 (П11): every movement of the scenario is a balanced transaction in whole micro-dollars, and the
        journal's balances are exactly the tables' balances, reserves and position costs."""
        accounts, _, _ = self.scenario()
        self.assertEqual(journal.check(self.db), [])
        self.assertEqual(self.db.execute("SELECT COUNT(*) FROM (SELECT tx FROM journal GROUP BY tx HAVING SUM(amount)!=0)").fetchone()[0], 0)
        world = journal.totals(self.db)
        # the person put in 1000 + 250 − 50.5; transfers between own accounts net to zero
        self.assertAlmostEqual(-world["deposits"], 1199.5, places=6)
        self.assertNotIn("transfers", {k for k, v in world.items() if v})
        # money now = money put in + market result (+ rounding); nothing appears or disappears
        held = sum(journal.balance(self.db, journal.cash(a)) for a in accounts)
        self.assertEqual(held, -sum(journal.m(v) for v in world.values()))
        # every account type is used by the scenario
        kinds = {r[0] for r in self.db.execute("SELECT DISTINCT kind FROM journal_tx")}
        self.assertTrue({"deposit", "withdraw", "buy", "sell", "reserve", "release", "transfer_in", "transfer_out", "redeem"} <= kinds)

    def test_deleted_profile_and_journal(self):
        accounts, _, _ = self.scenario()
        prof = copytrade.create_profile(self.db, self.uid, "Пустой")
        trading.transfer_from_main(self.db, self.uid, prof["id"], 10)
        copytrade.delete_profile(self.db, self.uid, prof["id"])
        self.assertEqual(journal.check(self.db), [])
        self.assertEqual(journal.balance(self.db, journal.cash(prof["id"])), 0)

    def test_planted_journal_error_is_found(self):
        self.scenario()
        self.db.execute("UPDATE positions SET cost=cost+0.25 WHERE rowid=(SELECT MIN(rowid) FROM positions)")
        res = audit.money_check(self.db)
        self.assertIn("journal", {i["check"] for i in res["issues"]})

    def test_record_tells_only_about_new_errors(self):
        self.scenario()
        ok = audit.money_check(self.db)
        self.assertFalse(audit.record(self.db, ok))
        self.db.execute("UPDATE accounts SET balance=balance+1 WHERE id=?", (self.acc["id"],))
        bad = audit.money_check(self.db)
        self.assertTrue(audit.record(self.db, {**bad, "at": bad["at"] + 1}))
        self.assertFalse(audit.record(self.db, {**bad, "at": bad["at"] + 2}))       # the same errors: no repeat
        self.assertEqual(audit.latest(self.db)["errors"], 2)                       # the balance and the journal


if __name__ == "__main__":
    unittest.main()
