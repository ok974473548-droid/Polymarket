"""Results over time: summary, series, curve marks, the history check."""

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
from . import config as _config


# ---------------------------------------------------------------- overview (1.34)

SUMMARY_PERIODS = (("all", None), ("30d", 30), ("7d", 7), ("1d", 1))
TRANSFER_KINDS = ("deposit", "withdraw", "transfer_in", "transfer_out")
SERIES_POINTS = 240


def result_series(db, aid, now=None):
    """The account's result over time: equity minus the money moved in and out by then (deposits, withdrawals and
    transfers), the same formula as `trading.summary` uses for «profit». Hourly equity snapshots plus the live point."""
    now = now or time.time()
    moves = db.execute(f"""SELECT at, amount FROM ledger WHERE account_id=? AND kind IN ({",".join("?" * len(TRANSFER_KINDS))})
                           ORDER BY at""", (aid, *TRANSFER_KINDS)).fetchall()
    points = db.execute("SELECT at, equity FROM equity_history WHERE account_id=? ORDER BY at", (aid,)).fetchall()
    points = [*points, (now, trading.equity(db, aid)["total"])]
    out, i, net = [], 0, 0.0
    for at, eq in points:
        while i < len(moves) and moves[i][0] <= at:
            net += moves[i][1]
            i += 1
        out.append((at, eq - net, eq))
    return out


def first_steps(db, uid):
    """1.36 (UI Lab 6, D4): what a new person has already tried — a bet of their own, a favourite, a copied player,
    the autopilot switched on. Four cheap existence checks; the page hides the card once all are done."""
    one = lambda sql: db.execute(sql, (uid,)).fetchone() is not None
    return {
        "bet": one("SELECT 1 FROM orders o JOIN accounts a ON a.id=o.account_id WHERE a.user_id=? AND o.source='manual' LIMIT 1"),
        "watch": one("SELECT 1 FROM watchlist WHERE user_id=? LIMIT 1"),
        "copy": one("""SELECT 1 FROM copy_trades c JOIN accounts a ON a.id=c.account_id WHERE a.user_id=?
                       AND a.id IS NOT (SELECT account_id FROM ap_state WHERE user_id=a.user_id) LIMIT 1"""),
        "autopilot": bool(_config.settings(db, uid)["enabled"]),
    }


def result_since(db, uid, since, now=None):
    """Change of the autopilot's result (transfers excluded) from `since` to now, or None without an autopilot (1.36)."""
    aid = _config.account_id(db, uid)
    if not aid or not since:
        return None
    series = result_series(db, aid, now or time.time())
    return round(series[-1][1] - _value_at(series, since)[1], 2)


def period_base(start, moves):
    """What a period's percent is taken of: equity at the period's start plus the money put in during it.
    1.42: before, only the equity at the start — a $1 000 account topped up by $56 000 within the week showed
    +683% for the week instead of +12%. Withdrawals do not shrink the base (the money was at work until it left)."""
    return start[2] + sum(amount for at, amount in moves if at > start[0] and amount > 0)


def _value_at(series, t):
    """Result and equity at time t: the last point not after t (the first point when t is before the history)."""
    best = series[0]
    for p in series:
        if p[0] > t:
            break
        best = p
    return best


def _market_ends(db, conditions):
    """End time of each open market, from Gamma, cached for half an hour (a missing date stays None)."""
    out = {}
    todo = sorted({c for c in conditions if c})
    for k in range(0, len(todo), 20):
        chunk = todo[k:k + 20]
        try:
            raw = pm.cached(db, "ends:" + ",".join(chunk), 1800, lambda chunk=chunk: {
                c: (m.get("endDate") or m.get("end_date_iso")) for c, m in pm.markets_by_condition(chunk).items()})["data"] or {}
        except Exception:  # an outage leaves the dates empty, the rest of the overview still works
            raw = {}
        for c in chunk:
            out[c] = pm.iso_to_ts(raw.get(c.lower()))
    return out


def _leader_out(db, aid, bet):
    """True when the player has sold this outcome after our copy was opened and our copy of that sale did not happen."""
    return db.execute("""SELECT 1 FROM copy_events WHERE account_id=? AND leader=? AND side='sell' AND title=? AND outcome=?
                         AND at>=? AND status!='filled' LIMIT 1""",
                      (aid, bet["wallet"], bet["title"], bet["outcome"], bet["opened"])).fetchone() is not None


def summary(db, uid, now=None):
    """Everything the autopilot overview shows (1.34): the result for each period, wins, the result curve and days,
    open bets with their end date, and the short list of things that need attention."""
    now = now or time.time()
    aid = _config.account_id(db, uid)
    if not aid:
        return None
    series = result_series(db, aid, now)
    profit, equity_now = series[-1][1], series[-1][2]
    copies = store.rows(db.execute("SELECT status, pnl, cost, closed, title, outcome, event_slug FROM ap_bets WHERE user_id=?", (uid,)))
    closed = [b for b in copies if b["status"] == "closed" and abs(b["pnl"] or 0) > 0.002 * max(b["cost"], 1)]
    net_in = db.execute(f"""SELECT COALESCE(SUM(amount),0) FROM ledger WHERE account_id=? AND kind IN ({",".join("?" * len(TRANSFER_KINDS))})""",
                        (aid, *TRANSFER_KINDS)).fetchone()[0]
    moves = db.execute(f"""SELECT at, amount FROM ledger WHERE account_id=? AND kind IN ({",".join("?" * len(TRANSFER_KINDS))})""",
                       (aid, *TRANSFER_KINDS)).fetchall()
    periods = {}
    for key, days in SUMMARY_PERIODS:
        since = now - days * _config.DAY if days else 0
        start = _value_at(series, since) if days else (series[0][0], 0.0, net_in)
        total = profit - start[1]
        base = period_base(start, moves) if days else net_in
        c = [b for b in closed if (b["closed"] or 0) >= since]
        wins = sum(1 for b in c if b["pnl"] > 0)
        periods[key] = {"total": total, "pct": total / base if base and base > 0 else None,
                        "closed": len(c), "wins": wins, "wr": wins / len(c) if c else None}
    # the curve: at most SERIES_POINTS points, the last one is always «now»
    step = max(1, len(series) // SERIES_POINTS)
    curve = [[round(p[0]), round(p[1], 2)] for p in series[::step]]
    if curve[-1][0] != round(series[-1][0]):
        curve.append([round(series[-1][0]), round(series[-1][1], 2)])
    # days: the change of the result over each of the last 30 calendar days (UTC)
    today = int(now // _config.DAY) * _config.DAY
    daily = []
    for d in range(29, -1, -1):
        a, b = today - d * _config.DAY, today - d * _config.DAY + _config.DAY
        if a + _config.DAY < series[0][0]:
            continue
        daily.append([a, round(_value_at(series, min(b, now))[1] - _value_at(series, a)[1], 2)])
    bets_open = _views.bets(db, uid, "open")
    ends = _market_ends(db, [r["condition_id"] for r in bets_open])
    # 1.35: the topic of each bet, for «in play» split by topic (cached tags or the words of the title, no request)
    cats = categories.of_events(db, {r["event_slug"]: r["title"] for r in bets_open if r.get("event_slug")})
    for r in bets_open:
        r["cat"] = cats.get(r.get("event_slug"), "other")
        r["cat_name"] = categories.CATS.get(r["cat"], categories.CATS["other"])
    attention = []
    for r in bets_open:
        r["end"] = ends.get(r["condition_id"])
        r["payout"] = r["shares"]
        r["leader_out"] = _leader_out(db, aid, r)
        if r["leader_out"]:
            attention.append({"kind": "leader_out", "title": r["title"], "event_slug": r["event_slug"], "player": r.get("player") or "",
                              "wallet": r["wallet"], "result": r["result"]})
    bets_open.sort(key=lambda r: (r["end"] is None, r["end"] or 0, -(r["value"] or 0)))
    # 1.44 (П2): the back of «За сутки» — the copies settled in the last 24 hours that moved the result most
    day = sorted((b for b in closed if (b["closed"] or 0) >= now - _config.DAY), key=lambda b: -abs(b["pnl"] or 0))
    day_bets = [{"title": b["title"], "outcome": b["outcome"], "event_slug": b["event_slug"], "pnl": b["pnl"]} for b in day[:4]]
    return {"profit": profit, "equity": equity_now, "periods": periods, "curve": curve, "daily": daily, "day_bets": day_bets,
            "open": bets_open, "attention": attention[:4], "at": now, "marks": curve_marks(db, uid, aid, series[0][0], now)}


def curve_marks(db, uid, aid, since, now, limit=24):
    """1.36: what happened on the result curve — flags for the overview: replacements and on/off of the autopilot, risk
    pauses, money moved in or out, and the biggest settled copies. Each mark is {t, kind, text}; the newest `limit`."""
    marks = []
    for at, kind, wallet, text in db.execute("""SELECT at, kind, wallet, text FROM ap_log WHERE user_id=? AND at>=?
                                                AND kind IN ('replace','rotate','retire','ban','enable','disable') ORDER BY at""", (uid, since)):
        k = {"replace": "swap", "rotate": "swap", "retire": "out", "ban": "out", "enable": "on", "disable": "off"}[kind]
        marks.append({"t": at, "kind": k, "text": text})
    for at, reason, data in db.execute("""SELECT at, reason, snapshot FROM ap_decisions WHERE user_id=? AND at>=? AND kind='portfolio_risk'
                                          ORDER BY at""", (uid, since)):
        paused = '"buy_paused": true' in (data or "") or '"buy_paused":true' in (data or "")
        if paused:
            marks.append({"t": at, "kind": "pause", "text": reason or "Покупки на паузе"})
    for at, kind, amount in db.execute(f"""SELECT at, kind, amount FROM ledger WHERE account_id=? AND at>=?
                                           AND kind IN ({",".join("?" * len(TRANSFER_KINDS))}) ORDER BY at""", (aid, since, *TRANSFER_KINDS)):
        marks.append({"t": at, "kind": "money", "text": ("Пополнение" if amount > 0 else "Вывод") + f" ${abs(amount):,.2f}".replace(",", " ")
                      + " — в итог не входит"})
    big = db.execute("""SELECT closed, pnl, title FROM ap_bets WHERE user_id=? AND status='closed' AND closed>=? AND pnl IS NOT NULL
                        ORDER BY ABS(pnl) DESC LIMIT 4""", (uid, since)).fetchall()
    for at, pnl, title in big:
        if abs(pnl or 0) >= 1:
            marks.append({"t": at, "kind": "win" if pnl > 0 else "loss", "text": f"«{title}» решилась: {'+' if pnl > 0 else '−'}${abs(pnl):,.2f}".replace(",", " ")})
    marks.sort(key=lambda m: m["t"])
    return [{**m, "t": round(m["t"])} for m in marks if m["t"] <= now][-limit:]


def bet_result(r):
    """Profit or loss of one copy so far: what it brought back (sales, payout) plus what is left at the mid price, minus its cost.

    Until 1.4.2 an open copy showed only its unsold part (value - cost of the shares left): money from a partial sale was lost.
    """
    if r["status"] == "closed":
        return r["pnl"]
    if r["value"] is None:
        return None
    return r["value"] + (r["proceeds"] or 0.0) - r["cost"]


def log_rows(db, uid, limit=300):
    rows = store.rows(db.execute("""SELECT l.*, s.name, s.image FROM ap_log l LEFT JOIN scout_wallets s ON s.wallet=l.wallet
                                    WHERE l.user_id=? ORDER BY l.id DESC LIMIT ?""", (uid, limit)))
    return rows


def backtest_result(db, uid):
    raw = apstate.ap_get(db, uid, "backtest")
    return json.loads(raw) if raw else None


def run_backtest(db, uid):
    s = _config.settings(db, uid)
    res = scout.backtest(db, s, s["active_count"])
    apstate.ap_set(db, uid, backtest=json.dumps(res), backtest_req=0)
    return res


def users(db):
    """Users who have an autopilot account."""
    blocked = {r[0] for r in db.execute("SELECT id FROM users WHERE blocked=1")}
    return [uid for uid in apstate.ap_users(db) if uid not in blocked]  # a blocked person's autopilot waits until they are unblocked


def is_autopilot_account(db, aid):
    return db.execute("SELECT 1 FROM ap_state WHERE account_id=?", (aid,)).fetchone() is not None


def day_start():
    now = datetime.now(timezone.utc)
    return datetime(now.year, now.month, now.day, tzinfo=timezone.utc).timestamp()


# the other parts, imported last: they import this one too
from . import views as _views  # noqa: E402
