"""Old fill rule against the queue model on the recorded tape (1.38, П12–П13).

    PYTHONPATH=. python research/queue_replay.py /path/to/db.sqlite3 [token ...]

For every token on the tape (or the ones given) a virtual resting buy is placed one tick below the best ask at the
first recorded book, for 100 shares, and both rules are replayed over the tape:

- «было» (до 1.38): fill from asks at or below the price, and count the same displayed shares again after 20 s;
- «стало»: the queue model of trading._queue_fill (displayed shares once, trades eat the queue ahead first).

Prints filled shares and the time of the first fill for each rule. Reads only.
"""
import sqlite3
import sys

from kontur import books, trading

SIZE, TICK, REFILL = 100.0, 0.01, 20.0


def simulate(db, tok):
    tape = list(books.replay(db, tok))
    first = next((d for k, _, d in tape if k == "book" and d["asks"]), None)
    if not first:
        return None
    price = round(min(p for p, _ in first["asks"]) - TICK, 2)
    if price <= 0:
        return None
    start = next(at for k, at, d in tape if k == "book")
    old = {"filled": 0.0, "first": None, "last": None}
    new = {"shares": SIZE, "filled_shares": 0.0, "limit_price": price, "side": "buy", "created": start, "used": 0.0,
           "queue_ahead": trading.queue_at_price(first, "buy", price), "seen_at": start}
    new_first, trades = None, []
    for kind, at, data in tape:
        if kind == "trade":
            trades.append((at, *data))
            continue
        avail = sum(s for p, s in data["asks"] if p <= price + 1e-9)
        if avail and old["filled"] < SIZE and (old["last"] is None or at - old["last"] >= REFILL):
            q = min(SIZE - old["filled"], avail)
            old["filled"] += q
            old["last"] = at
            old["first"] = old["first"] or at
        q, used, ahead, seen = trading._queue_fill(new, data, trades)
        if q > 0:
            new["filled_shares"] += q
            new_first = new_first or at
        new.update(used=used, queue_ahead=ahead, seen_at=seen)
    return {"price": price, "old": round(old["filled"], 2), "old_first": old["first"] and round(old["first"] - start),
            "new": round(new["filled_shares"], 2), "new_first": new_first and round(new_first - start)}


def main(path, tokens):
    db = sqlite3.connect(f"file:{path}?mode=ro", uri=True)
    tokens = tokens or [r[0] for r in db.execute("SELECT DISTINCT token FROM book_tape")]
    for tok in tokens:
        res = simulate(db, tok)
        if res:
            print(f"…{tok[-8:]} цена {res['price']:.2f}: было {res['old']:>6} (через {res['old_first']} с), "
                  f"стало {res['new']:>6} (через {res['new_first']} с)")
    db.close()


if __name__ == "__main__":
    if len(sys.argv) < 2:
        sys.exit(__doc__)
    main(sys.argv[1], sys.argv[2:])
