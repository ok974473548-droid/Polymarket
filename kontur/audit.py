"""Money self-check (1.38): does every virtual account add up.

Balances change only through trading._move, which also appends to the ledger. So for every account:

1. `chain`   — each ledger row's balance_after equals the previous one plus its amount (a broken chain means a
               balance was changed past the ledger, or a negative balance was clipped to zero);
2. `balance` — the account's balance equals the last balance_after and the sum of all ledger amounts;
3. `trades`  — the cash of trades, reserves and releases equals what the fills say: sells (price × shares − fee)
               minus buys (price × shares + fee) minus the reserve still held by open orders;
4. `orders`  — no negative reserve, no reserve left on finished orders, an open limit buy holds exactly
               (shares − filled) × limit price;
5. `positions` — no negative shares or cost;
6. `journal`   — the double-entry journal in micro-dollars (journal.py) gives the same balances, reserves and costs.

Each rounding in the ledger is to 1e-6 $, so sums are compared with a tolerance of 1e-6 $ per row; anything over
$0.01 is an error, anything between is a «drift». The check only reads.
"""

import json
import time

from . import jsonx

TOL_ROW = 1e-6
ERROR = 0.01


def _tol(n):
    return TOL_ROW * (n + 1) + 1e-9


def money_check(db, limit=50):
    t0 = time.perf_counter()
    issues = []

    def add(aid, check, diff, detail):
        issues.append({"account_id": aid, "check": check, "diff": round(diff, 6),
                       "level": "error" if abs(diff) >= ERROR else "drift", "detail": detail})

    accounts = {r[0]: r[1] for r in db.execute("SELECT id, balance FROM accounts")}
    ledger = {r[0]: (r[1], r[2] or 0.0) for r in db.execute("SELECT account_id, COUNT(*), SUM(amount) FROM ledger GROUP BY account_id")}
    last = dict(db.execute("""SELECT account_id, balance_after FROM ledger WHERE id IN
                              (SELECT MAX(id) FROM ledger GROUP BY account_id)""").fetchall())
    # 1. chain: balance_after - (previous balance_after + amount), the first row of an account starts from zero
    breaks = db.execute("""SELECT account_id, COUNT(*), MAX(ABS(gap)), MIN(id) FROM (
                             SELECT id, account_id, balance_after - (COALESCE(LAG(balance_after) OVER w, 0) + amount) AS gap
                             FROM ledger WINDOW w AS (PARTITION BY account_id ORDER BY id))
                           WHERE ABS(gap) > ? GROUP BY account_id""", (TOL_ROW * 2,)).fetchall()
    for aid, n, worst, first in breaks:
        add(aid, "chain", worst, f"{n} разрыв(ов) цепочки, первый — запись {first}")
    # 2. balance
    for aid, bal in accounts.items():
        n, total = ledger.get(aid, (0, 0.0))
        if aid in last and abs(bal - last[aid]) > TOL_ROW * 2:
            add(aid, "balance", bal - last[aid], "баланс не равен последней записи журнала")
        elif abs(bal - total) > _tol(n):
            add(aid, "balance", bal - total, f"баланс не равен сумме {n} записей журнала")
    # 3. trades against fills
    cash = dict(db.execute("""SELECT account_id, SUM(amount) FROM ledger WHERE kind IN ('trade','reserve','release')
                              GROUP BY account_id""").fetchall())
    moves = dict(db.execute("""SELECT account_id, COUNT(*) FROM ledger WHERE kind IN ('trade','reserve','release')
                               GROUP BY account_id""").fetchall())
    fills = {r[0]: (r[1] or 0.0, r[2]) for r in db.execute(
        """SELECT account_id, SUM(CASE WHEN side='sell' THEN price*shares - fee ELSE -(price*shares + fee) END), COUNT(*)
           FROM fills GROUP BY account_id""")}
    held = dict(db.execute("SELECT account_id, SUM(reserved) FROM orders WHERE status='open' GROUP BY account_id").fetchall())
    for aid in set(cash) | set(fills):
        expected = fills.get(aid, (0.0, 0))[0] - (held.get(aid) or 0.0)
        diff = (cash.get(aid) or 0.0) - expected
        n = moves.get(aid, 0) + fills.get(aid, (0, 0))[1]
        if abs(diff) > _tol(n) * 2:
            add(aid, "trades", diff, "движение денег по сделкам не сходится со сделками стакана")
    # 4. orders
    for oid, aid, status, side, typ, reserved, shares, filled, price in db.execute(
            """SELECT id, account_id, status, side, type, reserved, shares, filled_shares, limit_price FROM orders
               WHERE reserved < -1e-9 OR (status != 'open' AND reserved > 1e-6)
                  OR (status='open' AND side='buy' AND type='limit' AND ABS(reserved - (shares - filled_shares) * limit_price) > 1e-4)"""):
        want = (shares - filled) * price if status == "open" and side == "buy" and typ == "limit" else 0.0
        add(aid, "orders", reserved - want, f"заявка {oid} ({status}): резерв {reserved:.6f} вместо {want:.6f}")
    # 5. positions
    for aid, tok, shares, cost in db.execute("SELECT account_id, token_id, shares, cost FROM positions WHERE shares < -1e-9 OR cost < -1e-9"):
        add(aid, "positions", min(shares, cost), f"отрицательные акции или стоимость, токен …{str(tok)[-6:]}")
    # 6. the double-entry journal (1.38, shadow mode) agrees with the tables to the micro-dollar
    from . import journal
    for aid, what, diff in journal.check(db):
        add(aid, "journal", diff, f"журнал проводок: {what}")
    issues.sort(key=lambda i: (i["level"] != "error", -abs(i["diff"])))
    return {"ok": not any(i["level"] == "error" for i in issues), "at": time.time(), "accounts": len(accounts),
            "ledger": sum(n for n, _ in ledger.values()), "fills": sum(n for _, n in fills.values()),
            "errors": sum(i["level"] == "error" for i in issues), "drifts": sum(i["level"] == "drift" for i in issues),
            "issues": issues[:limit], "seconds": round(time.perf_counter() - t0, 3)}


def record(db, result):
    """Keep the last 60 results; returns True when this result has errors the previous one did not."""
    prev = db.execute("SELECT errors_sig FROM money_checks ORDER BY at DESC LIMIT 1").fetchone()
    sig = ",".join(sorted(f"{i['account_id']}:{i['check']}" for i in result["issues"] if i["level"] == "error"))
    db.execute("INSERT INTO money_checks(at, ok, accounts, errors, drifts, errors_sig, result) VALUES(?,?,?,?,?,?,?)",
               (result["at"], int(result["ok"]), result["accounts"], result["errors"], result["drifts"], sig,
                json.dumps(result, ensure_ascii=False)))
    db.execute("DELETE FROM money_checks WHERE at NOT IN (SELECT at FROM money_checks ORDER BY at DESC LIMIT 60)")
    return bool(sig) and (not prev or prev[0] != sig)


def latest(db):
    row = db.execute("SELECT result FROM money_checks ORDER BY at DESC LIMIT 1").fetchone()
    return jsonx.loads(row[0]) if row else None
