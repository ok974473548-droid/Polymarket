"""Copying a player's buys and sells into the autopilot account, and the bets they make."""

import json
import math
import time
from contextlib import nullcontext
from datetime import datetime, timezone

from .. import autopilot_policy as policy
from .. import autopilot_accounting
from .. import bus
from .. import categories
from .. import copytrade
from .. import db as store
from .. import notify
from .. import packs
from .. import polymarket as pm
from .. import scout
from .. import state as apstate
from .. import trading
from ..learn import prior as _prior
from . import config as _config


def copy_buy(db, uid, ct, trade, info):
    """Size and place an autopilot copy of a leader's buy. Returns (status, reason, extra) like copytrade.

    1.36: extra["checks"] lists the rules the copy went through as [label, value, passed] — «почему скопировано»; a
    skipped copy ends with the rule that stopped it."""
    checks = []

    def ok(label, value):
        checks.append([label, value, True])

    def skip(reason, label=None, value=""):
        if label:
            checks.append([label, value, False])
        return "skipped", reason, {"checks": checks}

    if ct.get("mode") != "normal":
        return skip("Игрок выведен из состава: повторяются только его продажи", "Игрок в составе", "выведен")
    ok("Игрок в составе", "копируются покупки")
    _risk.check_risk(db, uid)
    blocked = _risk.buy_guard(db, uid, ct["id"])
    if blocked:
        return skip(blocked, "Покупки разрешены", "пауза")
    s = _config.settings(db, uid)
    price, size = trade.get("price"), trade.get("size")
    if price is None or size is None:
        return skip("Сделка игрока без цены")
    if price * size < s["min_leader_trade"]:
        return skip(f"Сделка игрока меньше ${s['min_leader_trade']:g}", f"Сделка игрока от ${s['min_leader_trade']:g}", f"${price * size:,.0f}".replace(",", " "))
    ok(f"Сделка игрока от ${s['min_leader_trade']:g}", f"${price * size:,.0f}".replace(",", " "))
    if price < s["price_min"] - _config.EPS:
        return skip(f"Цена ${price:.2f} ниже ${s['price_min']:.2f}", f"Цена от {s['price_min'] * 100:.0f}¢", f"{price * 100:.0f}¢")
    # a win must pay back at least min_payout times the copy (1.12.0: until then any price up to $0.97 was bought,
    # and a $6 copy at $0.92 won $6.50)
    top = scout.payout_price(s["min_payout"])
    want = f"Выигрыш от ×{s['min_payout']:g}".replace(".", ",")
    if price > top + _config.EPS:
        return skip((f"Малый выигрыш: по цене ${price:.2f} ставка вернёт ×{scout.payout(price):.2f}, "
                     f"нужно от ×{s['min_payout']:g}").replace(".", ","), want, f"×{scout.payout(price):.2f}".replace(".", ","))
    ok(want, f"×{scout.payout(price):.2f}".replace(".", ","))
    lost = _history_skip(db, trade, info, price, s)
    if lost:
        return skip(lost, "Такие копии не теряли на истории", "теряли")
    if s.get("history_filter"):
        ok("Такие копии не теряли на истории", "нет")
    skip_cat = _category_skip(db, ct, trade, info, s)
    if skip_cat:
        return skip(skip_cat, "Категория рынка", "не подходит")
    # 1.49: what this copy is expected to earn after the fee and the slippage at this price, not on the player's average
    gate = trade_edge(db, ct, trade, info, price, s)
    mode = s["copy_mode"]
    if gate:
        need = s["min_trade_edge"] / 100
        label = f"Ожидаемая доходность от {s['min_trade_edge']:g}%".replace(".", ",")
        shown = lambda e: f"{e * 100:+.1f}%".replace(".", ",")  # noqa: E731
        if mode == "market" and gate["market"] < need <= gate["limit"]:
            mode = "limit"
            ok(label, f"рыночной {shown(gate['market'])}, по цене игрока {shown(gate['limit'])}: лимитная заявка")
        elif (gate["market"] if mode == "market" else gate["limit"]) < need:
            got = gate["market"] if mode == "market" else gate["limit"]
            return skip(f"Копия не окупает затраты: ожидается {shown(got)} при пороге {s['min_trade_edge']:g}%".replace(".", ","),
                        label, shown(got))
        else:
            ok(label, shown(gate["market"] if mode == "market" else gate["limit"]))
    if scout.SHORT_TERM.search(str(trade.get("title") or "")):
        return skip("Краткосрочный крипторынок: задержка копии слишком велика", "Не краткосрочный крипторынок", "краткосрочный")
    end = scout._date_ts(info.get("end"))
    if s["max_days_to_end"] and end and end - time.time() > s["max_days_to_end"] * _config.DAY:
        return skip(f"До разрешения {int((end - time.time()) / _config.DAY)} дн., лимит {s['max_days_to_end']}",
                    f"Итог не дальше {s['max_days_to_end']} дн.", f"{int((end - time.time()) / _config.DAY)} дн.")
    if s["max_days_to_end"] and end:
        ok(f"Итог не дальше {s['max_days_to_end']} дн.", f"{max(0, int((end - time.time()) / _config.DAY))} дн.")
    aid = ct["account_id"]
    eq = _risk._equity(db, aid)
    share = _risk.player_share(db, uid, s, eq["total"])
    amount = share * s["copy_pct"] / 100
    pr = policy.load(db, _risk._player_key(uid, ct["leader"])) or {}
    amount *= pr.get("multiplier", 1.0)
    if end and end - time.time() > s["preferred_horizon_days"] * _config.DAY:
        amount *= 0.5
    # 1.49: the copy follows the player's conviction — what they have put into this outcome against their usual bet —
    # and tops up the position instead of adding a full copy for every fill; one outcome holds at most max_bet_pct
    token = info.get("token") or trade.get("token_id") or ""
    mine = _risk._open_cost(db, uid, wallet=ct["leader"], token=token) if token else 0.0
    if s["size_by_leader"] and token:
        typical = leader_typical(db, ct["leader"])
        if typical:
            put = _leader_put(db, ct, token) + price * size
            conv = min(_config.CONVICTION_MAX, put / typical)
            ok("Уверенность игрока", (f"${put:,.0f} при обычной ставке ${typical:,.0f}: ×{conv:.2f}").replace(",", " ").replace(".", ","))
            want = amount * conv - mine
            if want < copytrade.MIN_COPY:
                return skip("Копия уже соответствует ставке игрока: докупим, если он добавит",
                            "Копия меньше ставки игрока", f"уже ${mine:,.0f}".replace(",", " "))
            amount = want
    bet_cap = eq["total"] * s["max_bet_pct"] / 100
    in_outcome = _risk._open_cost(db, uid, token=token) if token else 0.0
    if bet_cap - in_outcome < copytrade.MIN_COPY:
        return skip("Ставка на этот исход уже на пределе", f"Одна ставка до {s['max_bet_pct']:g}% капитала".replace(".", ","),
                    f"${in_outcome:,.0f} из ${bet_cap:,.0f}".replace(",", " "))
    ok(f"Одна ставка до {s['max_bet_pct']:g}% капитала".replace(".", ","), f"${in_outcome:,.0f} из ${bet_cap:,.0f}".replace(",", " "))
    amount = min(amount, bet_cap - in_outcome)
    if pr.get("trial"):
        trial = _risk._trial_budget(db, uid, aid, eq["total"], s)
        if trial["remaining"] < copytrade.MIN_COPY:
            return skip("Общий бюджет испытания занят", "Бюджет испытания", "занят")
        ok("Бюджет испытания", f"свободно ${trial['remaining']:,.0f}".replace(",", " "))
        # New fees/spread reduce equity immediately. Reserve room even for the conservative
        # case in which the new position initially has no market value, so the order itself
        # cannot overshoot the shared percentage cap after it executes.
        amount = min(amount, trial["remaining"] / (1 + trial["pct"] / 100))
    used = _risk._open_cost(db, uid, wallet=ct["leader"])
    room = share - used
    if room < copytrade.MIN_COPY:
        return skip("Доля игрока занята открытыми ставками", "Доля игрока", f"занято ${used:,.0f} из ${share:,.0f}".replace(",", " "))
    ok("Доля игрока", f"занято ${used:,.0f} из ${share:,.0f}".replace(",", " "))
    amount = min(amount, room)
    cap_total = eq["total"] * s["event_cap_pct"] / 100
    used_event = _risk._open_cost(db, uid, event_slug=info.get("event_slug") or "")
    event_room = cap_total - used_event
    if event_room < copytrade.MIN_COPY:
        return skip("Достигнут лимит автопилота на одно событие", "Лимит на событие", f"${used_event:,.0f} из ${cap_total:,.0f}".replace(",", " "))
    ok("Лимит на событие", f"${used_event:,.0f} из ${cap_total:,.0f}".replace(",", " "))
    amount = min(amount, event_room)
    cash = db.execute("SELECT balance FROM accounts WHERE id=?", (aid,)).fetchone()[0]
    amount = math.floor(max(0.0, min(amount, cash)) * 100 + 1e-7) / 100
    if amount < copytrade.MIN_COPY:
        return skip("Недостаточно свободных денег в автопилоте" if cash < copytrade.MIN_COPY else "Размер копии меньше $1",
                    "Свободные деньги", f"${cash:,.2f}".replace(",", " "))
    if mode == "limit":
        ok("Вход", f"по цене игрока {price * 100:.0f}¢, ждём {s['limit_wait_min']} мин")
        status, reason, extra = _limit_buy(db, uid, ct, trade, info, s, amount, cash)
        extra["checks"] = checks
        return status, reason, extra
    allow = _risk.price_allowance(price, s)
    cap = min(0.999, price + allow, top)        # not above the price that still pays min_payout
    try:
        order = trading.place(db, uid, {"side": "buy", "type": "market", "condition": info["condition"], "token": info["token"],
                                        "amount": amount, "max_price": cap},
                              account_id=aid, source="copy", copy_trade_id=ct["id"], info=info)
    except ValueError as exc:
        reason = f"Цена ушла больше чем на ${allow:.3f}".rstrip("0").rstrip(".") if "ликвидности" in str(exc) else str(exc)
        checks.append(["Цена в пределах допуска", f"до {cap * 100:.0f}¢", False])
        return "skipped", reason, {"amount": amount, "checks": checks}
    ok("Цена в пределах допуска", f"{(order['avg'] or 0) * 100:.0f}¢ при допуске до {cap * 100:.0f}¢")
    spent = order["filled"] * (order["avg"] or 0) + order["fees"]
    _record_buy(db, uid, aid, ct, info, trade, order["filled"], spent)
    return "filled", "", {"amount": round(spent, 6), "shares": order["filled"], "price": order["avg"], "order_id": order["id"],
                          "checks": checks}


def trade_edge(db, ct, trade, info, price, s=None):
    """Expected return per $1 of this copy (1.49), or None without a skill estimate of the player.

    The player's measured excess says their outcomes win `excess` more often than the price they paid plus the usual
    slippage. A market copy pays that slippage and the taker fee of this market at this price; a limit copy at the
    player's own price saves the slippage but is credited with only half of it (it fills mostly when the price comes
    back, which is a little bad news about the outcome)."""
    cand = scout.candidate(db, ct["leader"])
    raw = (cand or {}).get("metrics") or {}
    if not raw or not scout.current(raw):
        return None
    m = scout.metric_view(raw, s) if hasattr(scout, "metric_view") else raw
    excess = (m.get("skill") or {}).get("excess")
    if excess is None:
        return None
    slip = max(scout.DEFAULT_SLIP, float(m.get("slip") or 0.0))
    rate = info.get("fee_rate")
    exponent = info.get("fee_exponent") or 1.0
    if rate is None:
        slug = info.get("event_slug") or trade.get("event_slug") or ""
        title = info.get("event_title") or trade.get("title") or ""
        rate = scout.fee_rate_of(categories.of_event(db, slug, title), title)
    cost = min(0.995, price + slip)
    market = (cost + excess) / (cost + trading.fee_per_share(cost, rate, exponent)) - 1
    limit = (price + slip / 2 + excess) / (price + trading.fee_per_share(price, rate, exponent)) - 1
    return {"market": market, "limit": limit, "excess": excess, "slip": slip, "rate": rate}


_TYPICAL = {}


def leader_typical(db, wallet, now=None):
    """The player's usual bet: the median money of their positions of the last 180 days (None with fewer than 10)."""
    now = now or time.time()
    hit = _TYPICAL.get(wallet)
    if hit and now - hit[0] < _config.TYPICAL_TTL:
        return hit[1]
    try:
        bets = scout.stored_bets(db, wallet)
    except Exception:  # noqa: BLE001 — sizing falls back to the base copy
        bets = []
    sizes = sorted(b["entry"] * b["size"] for b in bets
                   if b.get("opened", 0) >= now - 180 * _config.DAY and b["entry"] * b["size"] >= scout.MIN_COST)
    value = None
    if len(sizes) >= 10:
        mid = len(sizes) // 2
        value = sizes[mid] if len(sizes) % 2 else (sizes[mid - 1] + sizes[mid]) / 2
    if len(_TYPICAL) > 2000:
        _TYPICAL.clear()
    _TYPICAL[wallet] = (now, value)
    return value


def _leader_put(db, ct, token, days=30):
    """Money the player has already put into this outcome in the buys we saw (copied or not)."""
    row = db.execute("""SELECT COALESCE(SUM(e.leader_price*e.leader_size),0) FROM copy_events e JOIN outcomes o ON o.id=e.outcome_id
                        WHERE e.copy_trade_id=? AND o.token=? AND e.side='buy' AND e.at>=?""",
                     (ct["id"], token, time.time() - days * _config.DAY)).fetchone()
    return float(row[0] or 0.0)


def _history_skip(db, trade, info, price, s):
    """1.52: reason to skip a copy whose kind (price band, topic) lost with confidence on the open history, or None."""
    if not s.get("history_filter"):
        return None
    slug = info.get("event_slug") or trade.get("event_slug") or ""
    topic = categories.of_event(db, slug, info.get("event_title") or trade.get("title") or "")
    cell = _prior.check(price, topic)
    if not cell:
        return None
    what = cell["what"]
    if cell.get("topic"):
        what = f"в теме «{categories.CATS.get(cell['topic'], cell['topic'])}»"
    return (f"Копии {what} на истории Polymarket теряли {abs(cell['mean']) * 100:.1f}% "
            f"(±{cell['se'] * 200:.1f}%, {cell['n']:,} копий)").replace(",", " ").replace(".", ",")


def _category_skip(db, ct, trade, info, s):
    """Reason not to copy this buy because of its category (1.16.0), or None to copy it."""
    if s.get("cat_mode", "off") == "off":
        return None
    cand = scout.candidate(db, ct["leader"])
    m = (cand or {}).get("metrics") or {}
    if m and hasattr(scout, "metric_view"):
        m = scout.metric_view(m, s)
    slug = info.get("event_slug") or trade.get("event_slug") or ""
    cat = categories.of_event(db, slug, info.get("event_title") or trade.get("title") or "", fetch=True)
    ok, verdict = scout.cat_decision(m, cat, s, _evaluation._cut(db, settings=s), _evaluation._cat_cut(db, settings=s))
    if ok:
        return None
    name = categories.CATS.get(cat, cat)
    if verdict == "weak":
        return f"Категория «{name}»: игрок в ней проигрывает цене"
    if verdict == "unknown":
        return f"Категория «{name}»: мало ставок игрока, чтобы судить" + ("" if s["cat_mode"] == "strict" else ", а общее умение не доказано")
    return f"Категория «{name}»: умение игрока в ней не доказано"


def category_table(m, s, db):
    """Rows of the player's skill by category for the player view (best first)."""
    if not scout.current(m):
        return []
    m = scout.metric_view(m, s) if hasattr(scout, "metric_view") else m
    cut, ccut = _evaluation._cut(db, settings=s), _evaluation._cat_cut(db, settings=s)
    rows = []
    for cat, cs in (m.get("cats") or {}).items():
        ok, v = scout.cat_decision(m, cat, {**s, "cat_mode": s["cat_mode"] if s["cat_mode"] != "off" else "soft"}, cut, ccut)
        rows.append({"cat": cat, "name": categories.CATS.get(cat, cat), "bets": cs["n"], "events": cs["n_ev"],
                     "edge": cs["edge"], "excess": cs["excess"], "p": cs["p"], "verdict": v, "copied": ok if s["cat_mode"] != "off" else True})
    rows.sort(key=lambda r: ({"strong": 0, "neutral": 1, "unknown": 2, "weak": 3}[r["verdict"]], -r["events"]))
    return rows


def _limit_buy(db, uid, ct, trade, info, s, amount, cash):
    """A limit order at the player's own price, waiting limit_wait_min minutes for the price to come back.

    Right after a player's buy the cheap asks are gone; they often come back within a minute or two. Research on
    1 512 wallets (research/limit_entry.py): copies bought only when the price returned within a minute earned
    +6.3% per copy (95% interval +2.9…+10.1%) against +1.5% for buying at once, with 42% of buys filled. What is
    not filled in time is cancelled; what fills later is recorded by _on_order."""
    price = trade["price"]
    unit_cost = price + trading.fee_per_share(price, info["fee_rate"], info["fee_exponent"])
    shares = round(int(amount / unit_cost * 100) / 100, 2)
    if shares < info["min_size"]:
        need = info["min_size"] * unit_cost
        if need > min(amount, cash) + _config.EPS:
            return "skipped", f"Копия меньше минимальной заявки рынка ({info['min_size']:g} акций)", {"amount": amount}
        shares = info["min_size"]
    wait = s["limit_wait_min"]
    try:
        order = trading.place(db, uid, {"side": "buy", "type": "limit", "condition": info["condition"], "token": info["token"],
                                        "shares": shares, "price": price, "expires": time.time() + wait * 60},
                              account_id=ct["account_id"], source="copy", copy_trade_id=ct["id"], info=info)
    except ValueError as exc:
        return "skipped", str(exc), {"amount": amount}
    filled = order["filled"] or 0.0
    spent = filled * (order["avg"] or 0) + (order["fees"] or 0)
    if filled > _config.EPS:
        _record_buy(db, uid, ct["account_id"], ct, info, trade, filled, spent)
    extra = {"amount": round(spent, 6) if filled > _config.EPS else None, "shares": filled or None, "price": order["avg"],
             "order_id": order["id"]}
    if order["status"] == "filled":
        return "filled", "", extra
    return "waiting", f"Ждёт цену игрока ${price:.3f} до {wait} мин".replace(".", ",", 1), extra


def _record_buy(db, uid, aid, ct, info, trade, shares, spent):
    if shares <= _config.EPS:
        return
    row = db.execute("SELECT id FROM ap_bets WHERE user_id=? AND wallet=? AND token_id=? AND copy_trade_id=? AND status='open'",
                     (uid, ct["leader"], info["token"], ct["id"])).fetchone()
    if row:
        db.execute("UPDATE ap_bets SET shares=shares+?, bought=bought+?, cost=cost+? WHERE id=?", (shares, shares, spent, row[0]))
    else:
        db.execute("""INSERT INTO ap_bets(user_id, account_id, wallet, copy_trade_id, token_id, condition_id, title, outcome, event_slug,
                      image, opened, shares, bought, cost) VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,?)""",
                   (uid, aid, ct["leader"], ct["id"], info["token"], info["condition"],
                    info.get("question") or trade.get("title") or "", info.get("outcome") or trade.get("outcome") or "",
                    info.get("event_slug") or trade.get("event_slug") or "", info.get("event_image") or trade.get("icon") or "",
                    time.time(), shares, shares, spent))


def _on_order(db, order, event, shares, cost):
    """A waiting limit copy filled later, or ended (expired, cancelled): keep the copy and its journal row right."""
    if not order or order["source"] != "copy" or order["side"] != "buy" or not order["copy_trade_id"]:
        return
    ct = store.one(db.execute("SELECT * FROM copy_trades WHERE id=? AND autopilot=1", (order["copy_trade_id"],)))
    if not ct:
        return
    uid = db.execute("SELECT user_id FROM accounts WHERE id=?", (ct["account_id"],)).fetchone()[0]
    if event == "fill" and shares > _config.EPS:
        info = {"token": order["token_id"], "condition": order["condition_id"], "question": order["title"],
                "outcome": order["outcome"], "event_slug": order["event_slug"], "event_image": order["image"]}
        _record_buy(db, uid, ct["account_id"], ct, info, {}, shares, cost)
    filled = order["filled_shares"] or 0.0
    done = order["status"] != "open"
    if filled > _config.EPS:
        status, reason = ("filled", "") if done else ("waiting", "Исполнена часть, остальное ждёт цену игрока")
        if done and order["status"] != "filled":
            reason = f"Исполнено {filled:g} из {order['shares']:g} акций: остальное не дождалось цены игрока"
    elif done:
        status = "skipped"
        reason = ("Игрок продал раньше, чем цена вернулась" if "продал" in (order["reason"] or "")
                  else "Цена не вернулась к цене игрока за отведённое время")
    else:
        return
    db.execute("""UPDATE copy_events SET status=?, reason=?, shares=?, amount=?, price=? WHERE order_id=?""",
               (status, reason, filled or None, round(order["filled_cost"] + order["fees"], 6) if filled > _config.EPS else None,
                order["filled_cost"] / filled if filled > _config.EPS else None, order["id"]))
    bus.publish("copy", {"account_id": ct["account_id"], "status": status})


trading.ORDER_HOOKS.append(_on_order)
trading.ORDER_HOOKS.append(autopilot_accounting.record_manual_sale)


def _close_part(db, bet, shares, proceeds):
    left = max(0.0, bet["shares"] - shares)
    if left <= _config.EPS:
        total = bet["proceeds"] + proceeds
        db.execute("UPDATE ap_bets SET shares=0, proceeds=?, status='closed', closed=?, pnl=? WHERE id=?",
                   (total, time.time(), total - bet["cost"], bet["id"]))
    else:
        db.execute("UPDATE ap_bets SET shares=?, proceeds=proceeds+? WHERE id=?", (left, proceeds, bet["id"]))


def copy_sell(db, uid, ct, trade, info):
    """Mirror a leader's sale within the shares this player's copies hold."""
    # a copy still waiting for the player's price is not bought after the player has left
    withdrawn = trading.cancel_copy_orders(db, ct["account_id"], info["token"], ct["id"], "Игрок продал до исполнения")
    bet = store.one(db.execute("SELECT * FROM ap_bets WHERE user_id=? AND wallet=? AND token_id=? AND copy_trade_id=? AND status='open'",
                               (uid, ct["leader"], info["token"], ct["id"])))
    if not bet:
        return "skipped", ("Покупка ещё ждала цену игрока — снята" if withdrawn else "У автопилота нет копии этой позиции"), {}
    # Until 1.4.4 the Data API position was taken as post-sale even when it was not updated yet: a full exit of the
    # player sold only about half of the copy.
    fraction = copytrade.sell_fraction(ct["leader"], info, trade)
    have = trading.available_shares(db, ct["account_id"], info["token"])
    shares = round(min(have, bet["shares"] * fraction if fraction < 0.999 else bet["shares"]), 6)
    if shares <= _config.EPS:
        return "skipped", "Слишком маленький объём продажи", {}
    s = _config.settings(db, uid)
    floor = max(0.001, (trade.get("price") or 0) - s["copy_slip"])
    try:
        order = trading.place(db, uid, {"side": "sell", "type": "market", "condition": info["condition"], "token": info["token"],
                                        "shares": shares, "max_price": floor},
                              account_id=ct["account_id"], source="copy", copy_trade_id=ct["id"], info=info)
    except ValueError as exc:
        reason = f"Цена ушла больше чем на ${s['copy_slip']:.2f}" if "ликвидности" in str(exc) else str(exc)
        return "skipped", reason, {"shares": shares}
    got = order["filled"] * (order["avg"] or 0) - order["fees"]
    _close_part(db, bet, order["filled"], got)
    return "filled", "", {"amount": round(got, 6), "shares": order["filled"], "price": order["avg"], "order_id": order["id"]}


def sync_bets(db, uid):
    """Close copies of resolved markets and of positions the user sold by hand."""
    aid = _config.account_id(db, uid)
    if not aid:
        return
    open_bets = store.rows(db.execute("SELECT * FROM ap_bets WHERE user_id=? AND status='open'", (uid,)))
    by_token = {}
    for b in open_bets:
        by_token.setdefault(b["token_id"], []).append(b)
    for tok, bets in by_token.items():
        pos = store.one(db.execute("SELECT * FROM positions WHERE account_id=? AND token_id=?", (aid, tok)))
        if not pos:
            continue
        with store.tx(db):
            if pos["status"] == "redeemed":
                per_share = pos["last_price"] or 0.0
                for b in bets:
                    _close_part(db, b, b["shares"], b["shares"] * per_share)
                continue
            held = sum(b["shares"] for b in bets)
            if pos["shares"] < held - _config.EPS:
                ratio = 1 - max(0.0, pos["shares"]) / held
                for b in bets:
                    _close_part(db, b, b["shares"] * ratio, b["shares"] * ratio * (pos["last_price"] or 0.0))


# the other parts, imported last: they import this one too
from . import evaluation as _evaluation  # noqa: E402
from . import risk as _risk  # noqa: E402
