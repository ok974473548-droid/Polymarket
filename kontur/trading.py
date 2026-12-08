"""Virtual trading in US dollars against live Polymarket order books.

* Market orders take liquidity from the current CLOB book (fill-and-kill): a buy spends a
  dollar amount including fees, a sell sells a number of shares.
* Limit orders first take any crossing liquidity, the remainder rests in "Open Orders" and
  fills at its own price once the book reaches it (as a maker, so taker-only fees do not apply).
* Fees follow the market's Polymarket schedule: shares x rate x (p x (1 - p)) ^ exponent,
  charged to the taker side only when the schedule says so.
* Resolved markets pay each share its final outcome price ($1 or $0).
"""

import json
import threading
import time

from . import books
from . import bus
from . import journal
from .journal import m
from . import db as store
from . import polymarket as pm

MIN_BUY = 1.0
EPS = 1e-9
# Callables (db, order, event, shares, cost) told about resting orders, inside the transaction of the change:
# "fill" when the book reached a resting order, "end" when it was cancelled or expired. The autopilot records
# its limit copies this way. Manual sell executions also use the hook so copied lots receive
# their share of actual proceeds after fees, rather than a later mark-price approximation.
ORDER_HOOKS = []
_account_locks = {}
_account_locks_guard = threading.Lock()


def account_lock(aid):
    """Keep allocation checks and copy attribution together across concurrent leaders/fills."""
    with _account_locks_guard:
        return _account_locks.setdefault(int(aid), threading.RLock())


def _copy_buy_reason(db, aid, cid, *, refresh=False):
    if cid is None:
        return None
    ct = store.one(db.execute("""SELECT c.autopilot, c.mode, c.paused, a.user_id,
                                  a.paused AS account_paused, u.blocked
                                  FROM copy_trades c JOIN accounts a ON a.id=c.account_id
                                  JOIN users u ON u.id=a.user_id WHERE c.id=? AND c.account_id=?""", (cid, aid)))
    if not ct:
        return "Профиль копирования удалён: новая покупка отменена"
    if ct["paused"] or ct["account_paused"] or ct["blocked"] or ct["mode"] != "normal":
        return "Копирование приостановлено: новая покупка отменена"
    if ct["autopilot"]:
        from . import autopilot  # local: autopilot uses the trading engine
        if refresh:
            autopilot.check_risk(db, ct["user_id"])
        return autopilot.buy_guard(db, ct["user_id"], copy_trade_id=cid, refresh=False)
    return None


def _hook(db, order, event, shares=0.0, cost=0.0):
    for fn in ORDER_HOOKS:
        fn(db, order, event, shares, cost)


def r6(x):
    return round(float(x) + 0.0, 6)


def fee_per_share(price, rate, exponent=1.0):
    return rate * (price * (1 - price)) ** exponent if rate else 0.0


# ---------------------------------------------------------------- accounts

def main_account(db, uid):
    return store.one(db.execute("SELECT * FROM accounts WHERE user_id=? AND kind='main'", (uid,)))


def owned_account(db, uid, aid):
    acc = store.one(db.execute("SELECT * FROM accounts WHERE id=? AND user_id=?", (int(aid), uid)))
    if not acc:
        raise LookupError("Счёт не найден")
    return acc


CONTRA = {"deposit": "world:deposits", "withdraw": "world:deposits", "transfer_in": "world:transfers",
          "transfer_out": "world:transfers"}


def _move(db, aid, amount, kind, note="", ref=None):
    """Change a balance and append to the ledger (inside an open transaction).

    1.38: also the journal (journal.py). Deposits, withdrawals, transfers, reserves and releases are posted here;
    trades and redemptions have more sides and are posted by their callers (_apply_fills, settle)."""
    bal = db.execute("SELECT balance FROM accounts WHERE id=?", (aid,)).fetchone()[0]
    new = r6(bal + amount)
    if new < -EPS:
        raise ValueError("Недостаточно средств на счёте")
    new = max(new, 0.0)
    moved = m(new) - m(bal)
    if kind in CONTRA:
        journal.post(db, kind, [(journal.cash(aid), moved)], balance_to=CONTRA[kind], ref=ref)
    elif kind in ("reserve", "release"):
        journal.post(db, kind, [(journal.cash(aid), moved), (journal.reserve(aid), m(-amount))], ref=ref,
                     balance_to="world:rounding")

    db.execute("UPDATE accounts SET balance=? WHERE id=?", (new, aid))
    db.execute("INSERT INTO ledger(account_id, kind, amount, balance_after, note, ref, at) VALUES(?,?,?,?,?,?,?)",
               (aid, kind, r6(amount), new, note, ref, time.time()))
    bus.publish("account", {"account_id": aid})  # open pages of this person refresh their numbers
    return new


def _amount(value, name="Сумма"):
    amount = pm.num(value)
    if amount is None or not 0 < amount <= 1e9:
        raise ValueError(f"{name}: укажите положительное число")
    return r6(amount)


def deposit(db, uid, aid, amount):
    acc = owned_account(db, uid, aid)
    amount = _amount(amount)
    with store.tx(db):
        _move(db, acc["id"], amount, "deposit", "Пополнение виртуального счёта")
    return summary(db, uid, acc["id"])


def withdraw(db, uid, aid, amount):
    """Main account: removes virtual dollars. Copy profile: returns free cash to the main account."""
    acc = owned_account(db, uid, aid)
    amount = _amount(amount)
    with store.tx(db):
        if acc["balance"] + EPS < amount:
            raise ValueError("Вывести можно только свободные средства")
        if acc["kind"] == "copy":
            main = main_account(db, uid)
            _move(db, acc["id"], -amount, "transfer_out", "Вывод на основной счёт")
            _move(db, main["id"], amount, "transfer_in", f"Вывод из профиля «{acc['name']}»")
        else:
            _move(db, acc["id"], -amount, "withdraw", "Списание с виртуального счёта")
    return summary(db, uid, acc["id"])


def transfer_from_main(db, uid, aid, amount):
    acc = owned_account(db, uid, aid)
    if acc["kind"] != "copy":
        raise ValueError("Перевод возможен только в профиль копирования")
    main = main_account(db, uid)
    amount = _amount(amount)
    with store.tx(db):
        if main["balance"] + EPS < amount:
            raise ValueError("На основном счёте недостаточно средств")
        _move(db, main["id"], -amount, "transfer_out", f"Перевод в профиль «{acc['name']}»")
        _move(db, acc["id"], amount, "transfer_in", "Перевод с основного счёта")
    return summary(db, uid, acc["id"])


# ---------------------------------------------------------------- market metadata

INFO_TTL = 20.0              # seconds a market's terms are reused (quotes, copies of a burst of fills)
_info_cache = {}
_info_lock = threading.Lock()


def market_info(cond, tok):
    """Gamma terms of one outcome: name, index, fees, size limits and status (reused for INFO_TTL seconds)."""
    cond, tok = pm.condition(cond), pm.token(tok)
    now = time.monotonic()
    with _info_lock:
        hit = _info_cache.get((cond, tok))
        if hit and now - hit[0] < INFO_TTL:
            return hit[1]
    info = _market_info(cond, tok)
    with _info_lock:
        if len(_info_cache) > 2000:
            _info_cache.clear()
        _info_cache[(cond, tok)] = (now, info)
    return info


def market_info_cached(cond, tok):
    with _info_lock:
        hit = _info_cache.get((pm.condition(cond), pm.token(tok)))
    return bool(hit and time.monotonic() - hit[0] < INFO_TTL)


def _market_info(cond, tok):
    raw = pm.markets_by_condition([cond]).get(cond) or pm.markets_by_condition([cond], closed=True).get(cond)
    if not raw:
        raise LookupError("Рынок не найден на Polymarket")
    c = pm.contract(raw)
    index = next((i for i, o in enumerate(c["outcomes"]) if o["token"] == tok), None)
    if index is None:
        raise ValueError("Исход не относится к этому рынку")
    events = raw.get("events") if isinstance(raw.get("events"), list) else []
    ev = events[0] if events and isinstance(events[0], dict) else {}
    return {**c, "index": index, "outcome": c["outcomes"][index]["name"], "token": tok,
            "event_slug": pm.text(ev.get("slug"), 240), "event_title": pm.text(ev.get("title"), 700),
            "event_image": pm.text(ev.get("image"), 600), "raw": raw}


# ---------------------------------------------------------------- matching

def _take(levels, *, side, budget=None, shares=None, cap=None, rate=0.0, exponent=1.0, charge=True):
    """Walk book levels. Buy: spend up to budget (incl. fees). Sell: sell up to shares."""
    legs, spent, got = [], 0.0, 0.0
    for price, size in levels:
        if cap is not None and ((side == "buy" and price > cap + EPS) or (side == "sell" and price < cap - EPS)):
            break
        f = fee_per_share(price, rate, exponent) if charge else 0.0
        if side == "buy":
            left = budget - spent
            if left <= 1e-7:
                break
            q = min(size, left / (price + f))
        else:
            left = shares - got
            if left <= 1e-7:
                break
            q = min(size, left)
        q = int(q * 1e6) / 1e6
        if q <= 0:
            break
        fee = r6(q * f)
        legs.append((price, q, fee))
        if side == "buy":
            spent += q * price + fee
        got += q
    return legs


def _limit_buy_legs(levels, spec, info, balance=None):
    """A limit buy takes the crossing asks first, never spending more than shares × limit price plus fees, and is
    trimmed to the shares asked. The order and its preview (quote) share this (1.36: the preview passed no budget
    and failed with «Некорректные данные» on every limit buy at or above the best ask)."""
    rough = spec["shares"] * spec["price"]
    need = rough + spec["shares"] * fee_per_share(spec["price"], info["fee_rate"], info["fee_exponent"])
    legs = _take(levels, side="buy", budget=need if balance is None else min(need, balance), cap=spec["price"],
                 rate=info["fee_rate"], exponent=info["fee_exponent"])
    trimmed, have = [], 0.0
    for p, q, f in legs:
        q2 = min(q, spec["shares"] - have)
        if q2 <= 1e-7:
            break
        trimmed.append((p, r6(q2), r6(f * q2 / q) if q else 0.0))
        have += q2
    return trimmed


def _fill_summary(legs):
    shares = sum(q for _, q, _ in legs)
    gross = sum(p * q for p, q, _ in legs)
    fees = sum(f for _, _, f in legs)
    return {"shares": r6(shares), "gross": r6(gross), "fees": r6(fees),
            "avg": (gross / shares) if shares else None}


def available_shares(db, aid, tok):
    pos = db.execute("SELECT shares FROM positions WHERE account_id=? AND token_id=? AND status='open'", (aid, tok)).fetchone()
    held = pos[0] if pos else 0.0
    locked = db.execute("""SELECT COALESCE(SUM(shares - filled_shares),0) FROM orders WHERE account_id=? AND token_id=?
                           AND side='sell' AND status='open'""", (aid, tok)).fetchone()[0]
    return max(0.0, r6(held - locked))


def _spec(body):
    side = body.get("side")
    kind = body.get("type", "market")
    if side not in {"buy", "sell"} or kind not in {"market", "limit"}:
        raise ValueError("Укажите сторону (покупка/продажа) и тип заявки")
    spec = {"side": side, "type": kind, "cond": pm.condition(body.get("condition")), "token": pm.token(body.get("token"))}
    if kind == "market" and side == "buy":
        spec["amount"] = _amount(body.get("amount"), "Сумма покупки")
        if spec["amount"] < MIN_BUY:
            raise ValueError("Минимальная покупка — $1")
    else:
        spec["shares"] = _amount(body.get("shares"), "Количество акций")
    if kind == "limit":
        price = pm.num(body.get("price"))
        if price is None or not 0 < price < 1:
            raise ValueError("Лимитная цена должна быть от $0.001 до $0.999")
        spec["price"] = price
        exp = pm.num(body.get("expires"))
        spec["expires"] = exp if exp and exp > time.time() else None
    cap = pm.num(body.get("max_price"))
    spec["cap"] = cap if cap is not None and 0 < cap < 1 else None
    return spec


def quote(db, uid, body):
    """Preview a fill on the current book without changing anything (used by the order ticket)."""
    spec = _spec({**body, "amount": body.get("amount") or 1, "shares": body.get("shares") or 1})
    info = market_info(spec["cond"], spec["token"])
    bk = books.get(spec["token"], watch_ttl=120)   # the ticket re-quotes as the person types: keep this book live
    levels = bk["asks"] if spec["side"] == "buy" else bk["bids"]
    cap = spec.get("price") if spec["type"] == "limit" else spec["cap"]
    if spec["type"] == "limit" and spec["side"] == "buy":
        legs = _limit_buy_legs(levels, spec, info)
    else:
        legs = _take(levels, side=spec["side"], budget=spec.get("amount"), shares=spec.get("shares"), cap=cap,
                     rate=info["fee_rate"], exponent=info["fee_exponent"])
    s = _fill_summary(legs)
    best = levels[0][0] if levels else None
    out = {"best": best, "fee_rate": info["fee_rate"], "min_size": info["min_size"], "tick": info["tick"], **s}
    if spec["side"] == "buy":
        out["to_win"] = s["shares"]
        out["cost"] = r6(s["gross"] + s["fees"])
    else:
        out["receive"] = r6(s["gross"] - s["fees"])
    if spec["type"] == "limit":
        rest = max(0.0, spec["shares"] - s["shares"])
        out["resting"] = r6(rest)
        if spec["side"] == "buy":
            out["cost"] = r6(s["gross"] + s["fees"] + rest * spec["price"])
            out["to_win"] = spec["shares"]
        else:
            out["receive"] = r6(s["gross"] - s["fees"] + rest * spec["price"])
    if uid:
        acc = main_account(db, uid) if not body.get("account") else owned_account(db, uid, body["account"])
        out["balance"] = acc["balance"]
        out["available_shares"] = available_shares(db, acc["id"], spec["token"])
    return out


def _apply_fills(db, order, legs, liquidity):
    """Record fills, move cash and update the position (inside a transaction)."""
    aid, tok, now = order["account_id"], order["token_id"], time.time()
    total_q = total_gross = total_fee = 0.0
    for price, q, fee in legs:
        db.execute("INSERT INTO fills(order_id, account_id, token_id, side, price, shares, fee, liquidity, at) VALUES(?,?,?,?,?,?,?,?,?)",
                   (order["id"], aid, tok, order["side"], price, q, fee, liquidity, now))
        total_q += q
        total_gross += price * q
        total_fee += fee
    if total_q <= 0:
        return 0.0
    pos = store.one(db.execute("SELECT * FROM positions WHERE account_id=? AND token_id=?", (aid, tok)))
    if pos and pos["status"] != "open" and pos["cost"]:
        # a closed position kept a crumb of cost from rounding; it starts again from zero
        journal.post(db, "rounding", [(journal.position(aid, tok), -m(pos["cost"]))], balance_to="world:rounding")
    if not pos or pos["status"] != "open":
        db.execute("""INSERT INTO positions(account_id, token_id, condition_id, event_slug, title, outcome, outcome_index, image,
                      shares, cost, bought, realized, status, updated) VALUES(?,?,?,?,?,?,?,?,0,0,0,COALESCE(?,0),'open',?)
                      ON CONFLICT(account_id, token_id) DO UPDATE SET status='open', shares=0, cost=0, bought=0, payout=NULL""",
                   (aid, tok, order["condition_id"], order["event_slug"], order["title"], order["outcome"],
                    order.get("outcome_index"), order["image"], pos["realized"] if pos else 0, now))
        pos = store.one(db.execute("SELECT * FROM positions WHERE account_id=? AND token_id=?", (aid, tok)))
    bal0 = db.execute("SELECT balance FROM accounts WHERE id=?", (aid,)).fetchone()[0]
    res_legs = []
    if order["side"] == "buy":
        cash = -(total_gross + total_fee)
        if order["type"] == "limit" and liquidity == "maker":
            # A resting buy already reserved shares x limit price; release the reserve into the fill.
            res0 = db.execute("SELECT reserved FROM orders WHERE id=?", (order["id"],)).fetchone()[0]
            res1 = max(0.0, r6(res0 - r6(total_q * order["limit_price"])))
            db.execute("UPDATE orders SET reserved=? WHERE id=?", (res1, order["id"]))
            res_legs = [(journal.reserve(aid), m(res1) - m(res0))]
            _move(db, aid, r6(total_q * order["limit_price"] + cash), "trade", order["title"], order["id"])
        else:
            _move(db, aid, r6(cash), "trade", order["title"], order["id"])
        new_cost = r6(pos["cost"] + total_gross + total_fee)
        db.execute("UPDATE positions SET shares=?, cost=?, bought=?, last_price=?, price_at=?, updated=? WHERE account_id=? AND token_id=?",
                   (r6(pos["shares"] + total_q), new_cost, r6(pos["bought"] + total_q),
                    legs[-1][0], now, now, aid, tok))
        bal1 = db.execute("SELECT balance FROM accounts WHERE id=?", (aid,)).fetchone()[0]
        # cash and reserve become the position's cost; what does not match exactly (fee rounding) is rounding
        journal.post(db, "buy", [(journal.cash(aid), m(bal1) - m(bal0)), *res_legs,
                                 (journal.position(aid, tok), m(new_cost) - m(pos["cost"]))],
                     balance_to="world:rounding", ref=order["id"], note=order["title"])
    else:
        proceeds = total_gross - total_fee
        avg_cost = pos["cost"] / pos["shares"] if pos["shares"] > EPS else 0.0
        removed = avg_cost * total_q
        left = r6(pos["shares"] - total_q)
        _move(db, aid, r6(proceeds), "trade", order["title"], order["id"])
        new_cost = r6(max(pos["cost"] - removed, 0.0))
        db.execute("""UPDATE positions SET shares=?, cost=?, realized=?, last_price=?, price_at=?, status=?, updated=?
                      WHERE account_id=? AND token_id=?""",
                   (max(left, 0.0), new_cost, r6(pos["realized"] + proceeds - removed),
                    legs[-1][0], now, "open" if left > 1e-6 else "closed", now, aid, tok))
        bal1 = db.execute("SELECT balance FROM accounts WHERE id=?", (aid,)).fetchone()[0]
        # the sale's money in, the cost basis out; the difference is the profit or loss against the market
        journal.post(db, "sell", [(journal.cash(aid), m(bal1) - m(bal0)), (journal.position(aid, tok), m(new_cost) - m(pos["cost"]))],
                     balance_to="world:market", ref=order["id"], note=order["title"])
    db.execute("""UPDATE orders SET filled_shares=filled_shares+?, filled_cost=filled_cost+?, fees=fees+?, updated=? WHERE id=?""",
               (r6(total_q), r6(total_gross), r6(total_fee), now, order["id"]))
    return total_q


AUTOPILOT_BUY = "Счёт автопилота — только для его копий. Ставьте с основного счёта"


def is_autopilot_account(db, aid):
    """1.51.1: the autopilot's money is not spent on the person's own bets — a manual buy there would mix
    into its result, its protection of profit and its risk limits. Selling what is held stays allowed."""
    return db.execute("SELECT 1 FROM ap_state WHERE account_id=?", (aid,)).fetchone() is not None


def place(db, uid, body, *, account_id=None, source="manual", copy_trade_id=None, info=None, book=None):
    """Validate, match against the live book and store an order. Returns the stored order."""
    spec = _spec(body)
    acc = owned_account(db, uid, account_id or body.get("account") or main_account(db, uid)["id"])
    if spec["side"] == "buy" and source == "manual" and is_autopilot_account(db, acc["id"]):
        raise ValueError(AUTOPILOT_BUY)
    if spec["side"] == "buy" and copy_trade_id is not None:
        reason = _copy_buy_reason(db, acc["id"], copy_trade_id, refresh=True)
        if reason:
            raise ValueError(reason)
    info = info or market_info(spec["cond"], spec["token"])
    if info["closed"] or not info["accepting"]:
        raise ValueError("Рынок закрыт для торговли")
    if spec["type"] == "limit" and spec["shares"] + EPS < info["min_size"]:
        raise ValueError(f"Минимум для лимитной заявки — {info['min_size']:g} акций")
    if spec["type"] == "limit":
        tick = info["tick"] or 0.01
        spec["price"] = round(round(spec["price"] / tick) * tick, 6)
        if not 0 < spec["price"] < 1:
            raise ValueError("Цена вне допустимого шага рынка")
    bk = book or books.get(spec["token"])
    side = spec["side"]
    levels = bk["asks"] if side == "buy" else bk["bids"]
    now = time.time()
    with store.tx(db):
        acc = store.one(db.execute("SELECT * FROM accounts WHERE id=?", (acc["id"],)))
        if side == "buy" and copy_trade_id is not None:
            reason = _copy_buy_reason(db, acc["id"], copy_trade_id)
            if reason:
                raise ValueError(reason)
        if side == "sell" and spec["shares"] > available_shares(db, acc["id"], spec["token"]) + 1e-6:
            raise ValueError("Недостаточно акций для продажи")
        budget = None
        if side == "buy":
            budget = spec["amount"] if spec["type"] == "market" else None
            if spec["type"] == "market" and budget > acc["balance"] + EPS:
                raise ValueError("Недостаточно средств на счёте")
        cap = spec["price"] if spec["type"] == "limit" else spec["cap"]
        if spec["type"] == "limit" and side == "buy":
            # Take crossing asks first, but never spend more than shares x limit price plus fees.
            if spec["shares"] * spec["price"] > acc["balance"] + EPS:
                raise ValueError("Недостаточно средств для лимитной заявки")
            legs = _limit_buy_legs(levels, spec, info, acc["balance"])
        else:
            legs = _take(levels, side=side, budget=budget, shares=spec.get("shares"), cap=cap,
                         rate=info["fee_rate"], exponent=info["fee_exponent"])
        cur = db.execute("""INSERT INTO orders(account_id, token_id, condition_id, event_slug, title, outcome, image, side, type,
                            amount, shares, limit_price, fee_rate, fee_exponent, taker_only, status, source, copy_trade_id,
                            expires, created, updated) VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)""",
                         (acc["id"], spec["token"], spec["cond"], info["event_slug"], info["question"] or info["event_title"],
                          info["outcome"], info["image"] or info["event_image"], side, spec["type"], spec.get("amount"),
                          spec.get("shares"), spec.get("price"), info["fee_rate"], info["fee_exponent"], int(info["taker_only"]),
                          "pending", source, copy_trade_id, spec.get("expires"), now, now))
        order = store.one(db.execute("SELECT * FROM orders WHERE id=?", (cur.lastrowid,)))
        order["outcome_index"] = info["index"]
        filled = _apply_fills(db, order, legs, "taker") if legs else 0.0
        if spec["type"] == "market":
            status = "filled" if filled > 0 else "rejected"
            reason = "" if filled > 0 else "В стакане нет подходящей ликвидности"
            db.execute("UPDATE orders SET status=?, reason=?, updated=? WHERE id=?", (status, reason, now, order["id"]))
            if not filled:
                raise ValueError(reason)
        else:
            rest = r6(spec["shares"] - filled)
            if rest <= 1e-6:
                db.execute("UPDATE orders SET status='filled', updated=? WHERE id=?", (now, order["id"]))
            else:
                # 1.38: the queue model — the order stands behind everything already waiting at its price
                ahead = queue_at_price(bk, side, spec["price"])
                if side == "buy":
                    reserve = r6(rest * spec["price"])
                    _move(db, acc["id"], -reserve, "reserve", "Резерв лимитной заявки", order["id"])
                    db.execute("UPDATE orders SET reserved=?, status='open', queue_ahead=?, seen_at=?, updated=? WHERE id=?",
                               (reserve, ahead, now, now, order["id"]))
                else:
                    db.execute("UPDATE orders SET status='open', queue_ahead=?, seen_at=?, updated=? WHERE id=?",
                               (ahead, now, now, order["id"]))
        db.execute("UPDATE positions SET outcome_index=COALESCE(outcome_index, ?) WHERE account_id=? AND token_id=?",
                   (info["index"], acc["id"], spec["token"]))
        if source == "manual" and side == "sell" and filled > EPS:
            fresh = store.one(db.execute("SELECT * FROM orders WHERE id=?", (order["id"],)))
            _hook(db, fresh, "fill", filled, r6(fresh["filled_cost"] - fresh["fees"]))
    return public_order(store.one(db.execute("SELECT * FROM orders WHERE id=?", (order["id"],))))


def cancel(db, uid, oid, reason="Отменена пользователем", status="cancelled"):
    with store.tx(db):
        order = store.one(db.execute("""SELECT o.* FROM orders o JOIN accounts a ON a.id=o.account_id
                                        WHERE o.id=? AND a.user_id=?""", (int(oid), uid)))
        if not order:
            raise LookupError("Заявка не найдена")
        if order["status"] != "open":
            raise ValueError("Заявка уже не активна")
        _release(db, order, reason, status)
    return public_order(store.one(db.execute("SELECT * FROM orders WHERE id=?", (order["id"],))))


def _release(db, order, reason, status):
    if order["side"] == "buy" and order["reserved"] > 0:
        _move(db, order["account_id"], order["reserved"], "release", "Возврат резерва заявки", order["id"])
    db.execute("UPDATE orders SET status=?, reserved=0, reason=?, updated=? WHERE id=?",
               (status, reason, time.time(), order["id"]))
    _hook(db, store.one(db.execute("SELECT * FROM orders WHERE id=?", (order["id"],))), "end")


def cancel_copy_orders(db, account_id, token, copy_trade_id, reason):
    """Withdraw a copy's waiting buys of one outcome (the player has sold before they filled). Returns how many."""
    n = 0
    for order in store.rows(db.execute("""SELECT * FROM orders WHERE account_id=? AND token_id=? AND copy_trade_id=?
                                          AND side='buy' AND status='open'""", (account_id, token, copy_trade_id))):
        with store.tx(db):
            _release(db, order, reason, "cancelled")
        n += 1
    return n


def queue_at_price(bk, side, price):
    """Shares already waiting on our side of the book at our price: a buy stands behind the bids at its price."""
    levels = bk.get("bids" if side == "buy" else "asks") or []
    return r6(sum(s for p, s in levels if abs(p - price) <= EPS))


def match_resting(db, tokens_books, now=None, trades=None):
    """Fill resting limit orders by the queue model (1.38). Called by the worker.

    Virtual orders do not stand in the real book, so a fill must be something that would have reached us:
      1. liquidity on the other side at our price or better (an ask at or below our buy price means everything
         waiting at our price is gone); each displayed share is used once — the same 20 shares shown again
         later are the same shares, not new ones (`used`; when the level shrinks below it, `used` shrinks too);
      2. trades at our price or better since the last look: they first eat the queue that was ahead of us
         (`queue_ahead`, the shares waiting at our price when the order was placed), then fill us;
      3. when the shares waiting at our price fall below the queue ahead (cancellations), the queue shrinks.
    Without the live stream there are no trades, and only (1) applies.
    Before 1.38: a partly filled order could count the same displayed liquidity again every 20 seconds, and trades
    through our price never filled it.
    """
    done = 0
    now = now or time.time()
    for tok, bk in tokens_books.items():
        orders = store.rows(db.execute("SELECT * FROM orders WHERE status='open' AND token_id=? ORDER BY created", (tok,)))
        for order in orders:
            with account_lock(order["account_id"]):
                done += _match_resting_order(db, order["id"], bk, now, trades)
    return done


def _queue_fill(order, bk, trades):
    """(shares to fill now, new used, new queue_ahead, new seen_at) for one resting order — no database."""
    buy = order["side"] == "buy"
    price = order["limit_price"]
    rest = r6(order["shares"] - order["filled_shares"])
    used = order.get("used") or 0.0
    ahead = order.get("queue_ahead")
    if ahead is None:          # an order of an older version: it stands behind what waits at its price now
        ahead = queue_at_price(bk, order["side"], price)
    other = bk["asks"] if buy else bk["bids"]
    opp = sum(s for p, s in other if (p <= price + EPS if buy else p >= price - EPS))
    used = min(used, opp)                                   # liquidity that went away is not ours any more
    q1 = min(rest, max(0.0, opp - used))
    used += q1
    q2, seen = 0.0, order.get("seen_at") or order["created"]
    if trades:
        through = [t for t in trades if t[0] > seen and (t[1] <= price + EPS if buy else t[1] >= price - EPS)
                   and t[3] != ("BUY" if buy else "SELL")]           # takers on the other side reach our queue
        if through:
            seen = max(t[0] for t in through)
            if any((t[1] < price - EPS) if buy else (t[1] > price + EPS) for t in through):
                ahead = 0.0                                 # a trade beyond our price: nothing waits before us
            volume = sum(t[2] for t in through)
            q2 = min(rest - q1, max(0.0, volume - ahead))
            ahead = max(0.0, ahead - volume)
    waiting = queue_at_price(bk, order["side"], price)
    ahead = min(ahead, waiting)                             # those ahead of us who cancelled
    return r6(q1 + q2), r6(used), r6(ahead), seen


def _match_resting_order(db, oid, bk, now, trades=None):
    order = store.one(db.execute("SELECT * FROM orders WHERE id=? AND status='open'", (oid,)))
    if not order:
        return 0
    if order["side"] == "buy":
        reason = _copy_buy_reason(db, order["account_id"], order["copy_trade_id"], refresh=True)
        if reason:
            with store.tx(db):
                fresh = store.one(db.execute("SELECT * FROM orders WHERE id=? AND status='open'", (oid,)))
                if fresh:
                    _release(db, fresh, reason, "cancelled")
            return 0
    if r6(order["shares"] - order["filled_shares"]) <= 1e-6:
        return 0
    tape = trades.get(order["token_id"]) if trades is not None else books.trades_since(order["token_id"], order["seen_at"] or order["created"])
    q, used, ahead, seen = _queue_fill(order, bk, tape)
    if q <= 1e-6:
        if (used, ahead, seen) != (order["used"], order["queue_ahead"], order["seen_at"]):
            db.execute("UPDATE orders SET used=?, queue_ahead=?, seen_at=? WHERE id=?", (used, ahead, seen, oid))
        return 0
    fee = 0.0 if order["taker_only"] else r6(q * fee_per_share(order["limit_price"], order["fee_rate"], order["fee_exponent"]))
    with store.tx(db):
        fresh = store.one(db.execute("SELECT * FROM orders WHERE id=? AND status='open'", (oid,)))
        if not fresh:
            return 0
        if fresh["side"] == "buy":
            reason = _copy_buy_reason(db, fresh["account_id"], fresh["copy_trade_id"])
            if reason:
                _release(db, fresh, reason, "cancelled")
                return 0
        if fresh["side"] == "sell" and available_shares(db, fresh["account_id"], fresh["token_id"]) + r6(fresh["shares"] - fresh["filled_shares"]) + 1e-6 < q:
            _release(db, fresh, "Недостаточно акций", "cancelled")
            return 0
        _apply_fills(db, fresh, [(fresh["limit_price"], q, fee)], "maker")
        db.execute("UPDATE orders SET used=?, queue_ahead=?, seen_at=? WHERE id=?", (used, ahead, seen, oid))
        left = r6(fresh["shares"] - fresh["filled_shares"] - q)
        if left <= 1e-6:
            # 1.38: a crumb of reserve left by rounding goes back to free money (before, it was set to 0 and lost)
            crumb = db.execute("SELECT reserved FROM orders WHERE id=?", (oid,)).fetchone()[0]
            if crumb > 0:
                _move(db, fresh["account_id"], crumb, "release", "Остаток резерва исполненной заявки", oid)
            db.execute("UPDATE orders SET status='filled', reserved=0, updated=? WHERE id=?", (time.time(), oid))
        net = q * fresh["limit_price"] + (fee if fresh["side"] == "buy" else -fee)
        _hook(db, store.one(db.execute("SELECT * FROM orders WHERE id=?", (oid,))), "fill", q, r6(net))
    bus.publish("fill", {"account_id": fresh["account_id"], "order_id": oid})
    return 1


def expire_orders(db):
    now = time.time()
    for order in store.rows(db.execute("SELECT * FROM orders WHERE status='open' AND expires IS NOT NULL AND expires < ?", (now,))):
        with store.tx(db):
            _release(db, order, "Срок заявки истёк", "expired")


def settle(db, cond, raw):
    """Redeem positions and cancel open orders of a resolved market."""
    c = pm.contract(raw)
    if not c or not raw.get("closed"):
        return 0
    prices = [o["price"] for o in c["outcomes"]]
    if any(p is None for p in prices):
        return 0
    binary = all(abs(p - round(p)) < 1e-6 for p in prices)
    # A market voided as 50-50 pays $0.50 a share; only once Polymarket marks it resolved (closed markets show
    # their last prices until then). Before 1.4.4 such positions stayed open forever.
    fifty = raw.get("resolutionStatus") == "resolved" and all(abs(p - 0.5) < 1e-6 for p in prices)
    if not (binary or fifty):
        return 0  # not final yet (disputed or partially resolved)
    count = 0
    by_token = {o["token"]: o["price"] for o in c["outcomes"]}
    for order in store.rows(db.execute("SELECT * FROM orders WHERE status='open' AND condition_id=?", (cond,))):
        with store.tx(db):
            _release(db, order, "Рынок разрешён", "cancelled")
    for pos in store.rows(db.execute("SELECT * FROM positions WHERE condition_id=? AND status='open'", (cond,))):
        payout = by_token.get(pos["token_id"])
        if payout is None:
            continue
        with store.tx(db):
            amount = r6(pos["shares"] * payout)
            if amount:
                _move(db, pos["account_id"], amount, "redeem", "Погашение: " + pos["title"])
            journal.post(db, "redeem", [(journal.cash(pos["account_id"]), m(amount)),
                                        (journal.position(pos["account_id"], pos["token_id"]), -m(pos["cost"]))],
                         balance_to="world:market", note=pos["title"])
            db.execute("""UPDATE positions SET status='redeemed', payout=?, realized=?, last_price=?, cost=0, shares=0, updated=?
                          WHERE account_id=? AND token_id=?""",
                       (amount, r6(pos["realized"] + amount - pos["cost"]), payout, time.time(), pos["account_id"], pos["token_id"]))
        bus.publish("account", {"account_id": pos["account_id"]})  # a losing position pays nothing but still closes
        count += 1
    return count


# ---------------------------------------------------------------- views

def public_order(o):
    filled = o["filled_shares"]
    return {"id": o["id"], "account": o["account_id"], "token": o["token_id"], "condition": o["condition_id"],
            "event_slug": o["event_slug"], "title": o["title"], "outcome": o["outcome"], "image": o["image"],
            "side": o["side"], "type": o["type"], "amount": o["amount"], "shares": o["shares"], "price": o["limit_price"],
            "filled": filled, "avg": (o["filled_cost"] / filled) if filled else None, "fees": o["fees"],
            "status": o["status"], "reason": o["reason"], "source": o["source"], "expires": o["expires"],
            "created": o["created"], "updated": o["updated"]}


def position_rows(db, aid, status="open"):
    if status == "open":
        sql = "SELECT * FROM positions WHERE account_id=? AND status='open' AND shares > 0.000001 ORDER BY updated DESC"
    else:
        sql = "SELECT * FROM positions WHERE account_id=? AND status IN ('closed','redeemed') ORDER BY updated DESC"
    out = []
    for p in store.rows(db.execute(sql, (aid,))):
        price = p["last_price"]
        avg = p["cost"] / p["shares"] if p["shares"] > EPS else None
        value = r6(p["shares"] * price) if price is not None else None
        out.append({"token": p["token_id"], "condition": p["condition_id"], "event_slug": p["event_slug"], "title": p["title"],
                    "outcome": p["outcome"], "image": p["image"], "shares": p["shares"], "avg": avg, "price": price,
                    "cost": p["cost"], "value": value, "to_win": p["shares"],
                    "pnl": r6(value - p["cost"]) if value is not None else None,
                    "realized": p["realized"], "status": p["status"], "payout": p["payout"], "updated": p["updated"]})
    return out


def equity(db, aid):
    acc = db.execute("SELECT balance FROM accounts WHERE id=?", (aid,)).fetchone()[0]
    reserved = db.execute("SELECT COALESCE(SUM(reserved),0) FROM orders WHERE account_id=? AND status='open'", (aid,)).fetchone()[0]
    value = db.execute("""SELECT COALESCE(SUM(shares * COALESCE(last_price, cost / NULLIF(shares,0), 0)),0) FROM positions
                          WHERE account_id=? AND status='open'""", (aid,)).fetchone()[0]
    cost = db.execute("SELECT COALESCE(SUM(cost),0) FROM positions WHERE account_id=? AND status='open'", (aid,)).fetchone()[0]
    return {"cash": r6(acc), "reserved": r6(reserved), "positions": r6(value), "invested": r6(cost),
            "unrealized": r6(value - cost), "total": r6(acc + reserved + value)}


def summary(db, uid, aid):
    acc = owned_account(db, uid, aid)
    eq = equity(db, aid)
    day_ago = time.time() - 86400
    past = db.execute("SELECT equity FROM equity_history WHERE account_id=? AND at <= ? ORDER BY at DESC LIMIT 1",
                      (aid, day_ago)).fetchone()
    first = db.execute("SELECT equity FROM equity_history WHERE account_id=? ORDER BY at LIMIT 1", (aid,)).fetchone()
    base = past[0] if past else (first[0] if first else eq["total"])
    flows = db.execute("""SELECT COALESCE(SUM(amount),0) FROM ledger WHERE account_id=? AND at > ? AND
                          kind IN ('deposit','withdraw','transfer_in','transfer_out')""", (aid, day_ago if past else 0)).fetchone()[0]
    net_in = db.execute("""SELECT COALESCE(SUM(amount),0) FROM ledger WHERE account_id=? AND
                           kind IN ('deposit','withdraw','transfer_in','transfer_out')""", (aid,)).fetchone()[0]
    day_change = r6(eq["total"] - base - (flows if past else 0))
    return {"id": acc["id"], "kind": acc["kind"], "name": acc["name"], "paused": bool(acc["paused"]), **eq,
            "day_change": day_change if past else r6(eq["total"] - net_in),
            "day_change_pct": (day_change / base * 100) if past and base else None,
            "profit": r6(eq["total"] - net_in)}


def history(db, uid, aid, window="1w"):
    owned_account(db, uid, aid)
    span = {"1d": 86400, "1w": 7 * 86400, "1m": 31 * 86400, "ytd": None, "all": None}.get(window, 7 * 86400)
    if window == "ytd":
        lt = time.gmtime()
        since = time.mktime((lt.tm_year, 1, 1, 0, 0, 0, 0, 0, 0))
    else:
        since = time.time() - span if span else 0
    points = [[r[0], r[1]] for r in db.execute("SELECT at, equity FROM equity_history WHERE account_id=? AND at >= ? ORDER BY at",
                                               (aid, since))]
    points.append([time.time(), equity(db, aid)["total"]])
    return points


def orders(db, uid, aid, status="open"):
    owned_account(db, uid, aid)
    if status == "open":
        rows = db.execute("SELECT * FROM orders WHERE account_id=? AND status='open' ORDER BY created DESC", (aid,))
    else:
        rows = db.execute("SELECT * FROM orders WHERE account_id=? AND status!='open' AND status!='pending' ORDER BY created DESC LIMIT 500", (aid,))
    return [public_order(dict(r)) for r in rows]


def activity(db, uid, aid, limit=200):
    owned_account(db, uid, aid)
    return store.rows(db.execute("SELECT id, kind, amount, balance_after, note, ref, at FROM ledger WHERE account_id=? ORDER BY id DESC LIMIT ?",
                                 (aid, limit)))


def snapshot_equity(db):
    now = time.time()
    for (aid,) in db.execute("SELECT id FROM accounts").fetchall():
        last = db.execute("SELECT MAX(at) FROM equity_history WHERE account_id=?", (aid,)).fetchone()[0]
        if last and now - last < 3600:
            continue
        db.execute("INSERT OR REPLACE INTO equity_history VALUES(?,?,?)", (aid, now, equity(db, aid)["total"]))


def mark_prices(db, prices_by_token):
    """Store new mid prices; returns the accounts whose positions changed in value (their pages refresh live)."""
    now = time.time()
    moved = []
    for tok, price in prices_by_token.items():
        if price is None:
            continue
        cur = db.execute("""UPDATE positions SET last_price=?, price_at=? WHERE token_id=? AND status='open'
                            AND (last_price IS NULL OR abs(last_price - ?) > 1e-9)""", (price, now, tok, price))
        if cur.rowcount:
            moved.append(tok)
        db.execute("UPDATE positions SET price_at=? WHERE token_id=? AND status='open'", (now, tok))
    accounts = sorted({r[0] for i in range(0, len(moved), 500) for r in db.execute(
        f"SELECT DISTINCT account_id FROM positions WHERE status='open' AND token_id IN ({','.join('?' * len(moved[i:i + 500]))})",
        moved[i:i + 500])})
    if accounts:
        bus.publish("prices", {"accounts": accounts})
    return accounts
