"""Double-entry journal in whole micro-dollars (1.38, wave 2: package П11, shadow mode).

Every movement of virtual money is one transaction of two or more entries that add up to exactly zero. Amounts are
integers of 1e-6 $ (micro-dollars), so sums are exact: no float drift, ever. Accounts of the journal:

    cash:<id>              free money of a virtual account (accounts.balance)
    reserve:<id>           money held by open limit buys of that account (Σ orders.reserved)
    position:<id>:<token>  cost basis of a position (positions.cost)
    world:deposits         virtual money added or removed by the person
    world:transfers        money moving between a person's own accounts
    world:market           the other side of trades and redemptions: profit and loss
    world:rounding         differences of rounding to 1e-6 $
    world:opening          balances that existed before the journal (migration step 3)
    world:closed           what a deleted account still had

Shadow mode: the tables (accounts, orders, positions) still hold the money the app shows and uses; the journal is
written in the same transactions next to them. The money self-check (audit.py) compares the journal's balances with
the tables; once they agree for a week on the server, the tables can become projections of the journal.
"""

import time

MICRO = 1_000_000


def m(x):
    """Dollars -> whole micro-dollars."""
    return int(round((x or 0.0) * MICRO))


def dollars(n):
    return (n or 0) / MICRO


def cash(aid):
    return f"cash:{aid}"


def reserve(aid):
    return f"reserve:{aid}"


def position(aid, token):
    return f"position:{aid}:{token}"


class Unbalanced(ValueError):
    pass


def post(db, kind, legs, *, ref=None, note="", balance_to=None):
    """Write one transaction. legs: [(account, micro-dollars)], zero legs are skipped. balance_to: an account that takes
    whatever makes the sum zero (the market side of a trade); without it an unbalanced transaction is refused."""
    legs = [(a, int(v)) for a, v in legs if int(v)]
    total = sum(v for _, v in legs)
    if total and balance_to:
        legs.append((balance_to, -total))
    elif total:
        raise Unbalanced(f"проводка «{kind}» не сходится на {total} мкд")
    if not legs:
        return None
    cur = db.execute("INSERT INTO journal_tx(at, kind, ref, note) VALUES(?,?,?,?)", (time.time(), kind, ref, note[:120]))
    tx = cur.lastrowid
    db.executemany("INSERT INTO journal(tx, account, amount) VALUES(?,?,?)", [(tx, a, v) for a, v in legs])
    return tx


def balance(db, account):
    return db.execute("SELECT COALESCE(SUM(amount),0) FROM journal WHERE account=?", (account,)).fetchone()[0]


def close_account(db, aid):
    """Before an account is deleted: whatever its journal accounts still hold goes to world:closed."""
    rows = db.execute("""SELECT account, SUM(amount) FROM journal WHERE account=? OR account=? OR account LIKE ?
                         GROUP BY account HAVING SUM(amount) != 0""", (cash(aid), reserve(aid), f"position:{aid}:%")).fetchall()
    if rows:
        post(db, "close", [(a, -v) for a, v in rows], balance_to="world:closed", note=f"счёт {aid} удалён")


def open_balances(db):
    """Migration step 3: the money that existed before the journal, as opening entries. Returns how many accounts."""
    n = 0
    for aid, bal in db.execute("SELECT id, balance FROM accounts").fetchall():
        legs = [(cash(aid), m(bal))]
        held = db.execute("SELECT COALESCE(SUM(reserved),0) FROM orders WHERE account_id=? AND status='open'", (aid,)).fetchone()[0]
        legs.append((reserve(aid), m(held)))
        legs += [(position(aid, tok), m(cost)) for tok, cost in
                 db.execute("SELECT token_id, cost FROM positions WHERE account_id=? AND cost != 0", (aid,))]
        if post(db, "opening", legs, balance_to="world:opening", note="остатки до журнала"):
            n += 1
    return n


def check(db):
    """Journal against the tables. Returns [(account id, what, difference in $)] — empty when everything agrees."""
    out = []
    unbalanced = db.execute("SELECT tx, SUM(amount) FROM journal GROUP BY tx HAVING SUM(amount) != 0 LIMIT 20").fetchall()
    out += [(None, f"проводка {tx} не сходится", dollars(v)) for tx, v in unbalanced]
    book = dict(db.execute("SELECT account, SUM(amount) FROM journal WHERE account NOT LIKE 'world:%' GROUP BY account").fetchall())
    for aid, bal in db.execute("SELECT id, balance FROM accounts"):
        d = book.pop(cash(aid), 0) - m(bal)
        if abs(d) > 1:
            out.append((aid, "свободные деньги", dollars(d)))
        held = db.execute("SELECT COALESCE(SUM(reserved),0) FROM orders WHERE account_id=? AND status='open'", (aid,)).fetchone()[0]
        d = book.pop(reserve(aid), 0) - m(held)
        if abs(d) > 1:
            out.append((aid, "резерв заявок", dollars(d)))
        for tok, cost in db.execute("SELECT token_id, cost FROM positions WHERE account_id=?", (aid,)):
            d = book.pop(position(aid, tok), 0) - m(cost)
            if abs(d) > 1:
                out.append((aid, f"стоимость позиции …{str(tok)[-6:]}", dollars(d)))
    for account, v in book.items():           # journal money on accounts or positions that no longer exist
        if v:
            parts = account.split(":")
            out.append((int(parts[1]) if parts[1].isdigit() else None, f"в журнале, но нет в таблицах: {parts[0]}", dollars(v)))
    return out


def totals(db):
    """The world side: deposits, transfers (should be 0), market result, rounding."""
    return {a.split(":", 1)[1]: dollars(v) for a, v in
            db.execute("SELECT account, SUM(amount) FROM journal WHERE account LIKE 'world:%' GROUP BY account")}
