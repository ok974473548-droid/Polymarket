"""How a player does: copy statistics, selection verdicts, probation and problems of active players."""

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


# ---------------------------------------------------------------- player statistics

def _copies(db, uid, wallet, since=None, copy_trade_id=None):
    sql = "SELECT * FROM ap_bets WHERE user_id=? AND wallet=?"
    params = [uid, wallet]
    if since:
        sql += " AND opened>=?"
        params.append(since)
    if copy_trade_id is not None:
        sql += " AND copy_trade_id=?"
        params.append(copy_trade_id)
    return store.rows(db.execute(sql + " ORDER BY opened", params))


def copy_stats(db, uid, wallet, since=None, copy_trade_id=None):
    bets = _copies(db, uid, wallet, since, copy_trade_id)
    aid = _config.account_id(db, uid)
    closed = sorted([b for b in bets if b["status"] == "closed" and abs(b["pnl"] or 0) > 0.002 * max(b["cost"], 1)],
                    key=lambda b: b["closed"])
    wins = sum(1 for b in closed if b["pnl"] > 0)
    streak = 0
    for b in reversed(closed):
        w = b["pnl"] > 0
        if streak == 0:
            streak = 1 if w else -1
        elif (streak > 0) == w:
            streak += 1 if w else -1
        else:
            break
    last = closed[-20:]
    open_cost = open_value = partial = stale_value = 0.0
    unvalued = stale = 0
    now = time.time()
    for b in bets:
        if b["status"] != "open":
            continue
        held = b["shares"] / b["bought"] if b["bought"] else 0
        open_cost += b["cost"] * held
        # Money from a partial sale of a copy that is still open (1.4.2; before, it was left out of the result).
        partial += (b["proceeds"] or 0.0) - b["cost"] * (1 - held) if b["bought"] else 0
        price = db.execute("SELECT last_price, COALESCE(price_at,updated,0) FROM positions WHERE account_id=? AND token_id=?", (aid, b["token_id"])).fetchone()
        if price and price[0] is not None:
            open_value += b["shares"] * price[0]
            if price[1] < now - _config.RISK_QUOTE_TTL:
                stale += 1
                stale_value += b["shares"] * price[0]
        else:
            # Unknown marks are not a 100% loss. Keep cost basis and expose incomplete valuation.
            open_value += b["cost"] * held
            unvalued += 1
    realized = sum(b["pnl"] or 0 for b in bets if b["status"] == "closed") + partial
    events = {}
    for b in bets:
        key = b["event_slug"] or b["condition_id"] or b["token_id"]
        events.setdefault(key, []).append(b)
    completed = sum(1 for rows in events.values() if all(b["status"] == "closed" for b in rows))
    # 1.49: how much of the copies' result came from the single best finished event
    done = [sum(b["pnl"] or 0 for b in rows) for rows in events.values() if all(b["status"] == "closed" for b in rows)]
    observed_since = float(apstate.ap_get(db, uid, "policy_started", 0) or 0)
    legacy = any(not b["copy_trade_id"] or not observed_since or b["opened"] < observed_since for b in bets)
    return {"closed": len(closed), "wins": wins, "losses": len(closed) - wins, "wr": wins / len(closed) if closed else None,
            "streak": streak, "recent_n": len(last), "recent_wr": (sum(1 for b in last if b["pnl"] > 0) / len(last)) if last else None,
            # 1.49: the win rate the prices of those copies promised (their average cost per share)
            "recent_entry": (sum(b["cost"] / b["bought"] for b in last if b["bought"]) / len(last)) if last else None,
            "open": sum(1 for b in bets if b["status"] == "open"), "open_cost": open_cost, "open_value": open_value,
            "realized": realized, "pnl": realized + open_value - open_cost,
            "last_copy": max((b["opened"] for b in bets), default=None),
            "completed_events": completed, "events": len(events),
            "done_pnl": sum(done), "best_event_pnl": max(done, default=0.0),
            # 1.49: a few cents of a player's copies without a fresh quote no longer pause the player's buys
            "valuation_complete": unvalued == 0 and stale_value <= open_value * _config.STALE_SHARE_MAX + _config.EPS,
            "fully_valued": unvalued == 0 and stale == 0,
            "unvalued_positions": unvalued, "stale_positions": stale,
            "history_quality": "legacy_aggregate" if legacy else "observed_episodes"}


def shadow_stats(db, wallet, since, settings=None):
    """Probation: the player's new bets since `since`, valued as copies (no money involved)."""
    cand = scout.candidate(db, wallet)
    slip = (cand["metrics"] or {}).get("slip") if cand and cand["metrics"] else scout.DEFAULT_SLIP
    decided, open_r, new, events = [], [], 0, {}
    for b in scout.stored_bets(db, wallet):
        if b["opened"] < since or b["short"] or not scout.PRICE_MIN <= b["entry"] <= scout.PRICE_MAX:
            continue
        if b["entry"] * b["size"] < scout.MIN_COST:
            continue
        if settings and settings["retention_mode"] == "profit":
            if b["entry"] < settings["price_min"] or b["entry"] > scout.payout_price(settings["min_payout"]):
                continue
            if b["entry"] * b["size"] < settings["min_leader_trade"]:
                continue
            if settings["max_days_to_end"] and b.get("end") and b["end"] - b["opened"] > settings["max_days_to_end"] * _config.DAY:
                continue
        new += 1
        events.setdefault(b.get("event_slug") or b.get("condition") or b["token"], []).append(b["state"] != "open")
        if b["state"] == "open":
            if b["mark"] is not None:
                open_r.append(scout.copy_result(b["entry"], b["mark"], slip or scout.DEFAULT_SLIP, False, scout.bet_fee_rate(b))[0])
        else:
            x, paid = scout.decided_exit(b)
            r, _ = scout.copy_result(b["entry"], x, slip or scout.DEFAULT_SLIP, paid, scout.bet_fee_rate(b))
            if abs(r) >= scout.PUSH:
                decided.append(r)
    wins = sum(1 for r in decided if r > 0)
    every = decided + open_r
    return {"new": new, "decided": len(decided), "wins": wins, "wr": wins / len(decided) if decided else None,
            "roi": sum(decided) / len(decided) if decided else None, "open": len(open_r),
            "roi_all": sum(every) / len(every) if every else None,
            "events": len(events), "completed_events": sum(all(states) for states in events.values()), "modelled": True}


def _relaxed(s):
    """Thresholds with a margin for players already selected, so they are not dropped on noise.

    Activity: half the requirement (until 1.10.0 none, and players with 4 new bets in two weeks stayed in a roster
    that asked for 20)."""
    return {**s, "min_lb": s["min_lb"] - 5, "min_wr": s["min_wr"] - 7, "min_roi": s["min_roi"] - 2,
            "min_recent": s["min_recent"] // 2, "min_skill_edge": max(0.0, s["min_skill_edge"] - 1),
            "min_edge": max(0.0, s["min_edge"] - 0.01), "max_slip": s["max_slip"] + 0.01}


def _cut(db, relaxed=False, settings=None):
    """Significance threshold of skill; a selected player keeps their place up to twice the threshold (at least 2%)."""
    cut = scout.skill_cut(db, settings=settings)
    return max(cut * 2, 0.02) if relaxed else cut


def _cat_cut(db, relaxed=False, settings=None):
    """The same for skill in one category (Benjamini–Hochberg over all player-category pairs)."""
    cut = scout.cat_cut(db, settings=settings)
    return max(cut * 2, 0.02) if relaxed else cut


def _verdict(db, wallet, s, relaxed=False):
    cand = scout.candidate(db, wallet)
    if not cand or not cand["metrics"]:
        return None, None
    if not scout.current(cand["metrics"]):
        # counted by an older version and waiting to be recomputed (worker.job_rescore): not judged until then, or
        # a change of the rules (1.10.0: skill against the price) dropped players for a figure not counted yet
        return cand, None
    return cand, scout.judge(cand["metrics"], cand["kind"], _relaxed(s) if relaxed else s,
                             _cut(db, relaxed, s), _cat_cut(db, relaxed, s))


def _probation(db, player, s, now):
    shadow = shadow_stats(db, player["wallet"], player["bench_since"], s)
    days = (now - player["bench_since"]) / _config.DAY
    cand, verdict = _verdict(db, player["wallet"], s, relaxed=True)
    if s["retention_mode"] == "profit":
        need = max(s["probation_min_bets"], s["history_min_events"])
        enough = shadow["completed_events"] >= need
        fail = None
        if enough and shadow["roi_all"] is not None and shadow["roi_all"] < -0.25:
            fail = f"Результат теневых копий {shadow['roi_all'] * 100:.0f}% на {shadow['completed_events']} событиях"
        elif days >= 2 * s["probation_days"] and shadow["new"] < 2:
            fail = "За время испытания почти нет новых ставок"
        healthy = fail is None and bool(verdict and verdict["passed"]) and (shadow["roi_all"] is None or shadow["roi_all"] >= -0.05)
        return {"days": days, "need_days": s["probation_days"], "need_bets": s["probation_min_bets"],
                "need_events": need, "ready": healthy and days >= s["probation_days"] and enough,
                "early_ok": healthy and days >= s["early_days"] and shadow["events"] > 0,
                "fail": fail, "shadow": shadow}
    target = s["min_wr"] / 100
    fail = None
    if verdict is not None and not verdict["passed"] and cand["profiled"] and cand["profiled"] > player["bench_since"]:
        fail = "Перестал проходить отбор: " + ", ".join(verdict["failed"]).lower()
    elif shadow["decided"] >= 5 and shadow["wr"] < target - 0.25:
        fail = f"На испытании выиграно {shadow['wr'] * 100:.0f}% из {shadow['decided']} ставок"
    elif shadow["roi_all"] is not None and shadow["roi_all"] < -0.25:
        fail = f"Результат теневых копий {shadow['roi_all'] * 100:.0f}%"
    elif days >= 2 * s["probation_days"] and shadow["new"] < 2:
        fail = "За время испытания почти нет новых ставок"
    healthy = fail is None and (shadow["roi_all"] is None or shadow["roi_all"] >= -0.05) and \
        (shadow["decided"] < 3 or shadow["wr"] >= target - 0.15)
    ready = healthy and days >= s["probation_days"] and shadow["new"] >= s["probation_min_bets"]
    early = healthy and days >= s["early_days"]
    return {"days": days, "need_days": s["probation_days"], "need_bets": s["probation_min_bets"], "ready": ready,
            "early_ok": early, "fail": fail, "shadow": shadow}


def _active_problem(db, uid, player, s, share, now):
    if s["retention_mode"] == "profit":
        # The risk machine controls allocation and buy pauses. A low win rate or several small
        # losses never retires a profitable player; replacement remains a separate roster decision.
        st = copy_stats(db, uid, player["wallet"])
        risk = policy.load(db, _risk._player_key(uid, player["wallet"])) or {}
        return None, {**st, "risk": risk}
    st = copy_stats(db, uid, player["wallet"], player["active_since"])
    # 1.49: a streak or a low win rate is judged after CHURN_MIN_CLOSED copies (was 5), and a low win rate only when it
    # is also below what the prices promised: a buyer of 35¢ outcomes winning 45% is beating the price, not losing
    if st["closed"] >= _config.CHURN_MIN_CLOSED:
        if st["streak"] <= -s["loss_streak"]:
            return f"Серия из {-st['streak']} проигрышей подряд", st
        if st["recent_n"] >= _config.CHURN_MIN_CLOSED and st["recent_wr"] * 100 < s["recent_min_wr"] \
                and st["recent_wr"] < (st.get("recent_entry") or 1.0):
            return (f"Выиграно {st['recent_wr'] * 100:.0f}% из последних {st['recent_n']} копий "
                    f"при средней цене {st['recent_entry'] * 100:.0f}¢"), st
    if st["closed"] >= 5:
        if share > 0 and st["pnl"] <= -share * s["max_drawdown_pct"] / 100:
            return f"Убыток копий ${-st['pnl']:,.2f} — {(-st['pnl'] / share) * 100:.0f}% доли игрока", st
    cand = scout.candidate(db, player["wallet"])
    last_bet = packs.latest(db, player["wallet"])
    last = max(x for x in (st["last_copy"], last_bet, player["active_since"]) if x)
    if now - last >= s["inactive_days"] * _config.DAY:
        return f"Нет новых ставок {int((now - last) / _config.DAY)} дн.", st
    if cand and cand["metrics"] and cand["profiled"] and cand["profiled"] > player["active_since"]:
        _, verdict = _verdict(db, player["wallet"], s, relaxed=True)
        if verdict and not verdict["passed"]:
            # replaced only when someone can take the place (1.10.0): after a change of the selection rules or with
            # low activity an empty seat is worse than the player; losses, a losing streak and silence stay hard rules
            return "Больше не проходит отбор: " + ", ".join(verdict["failed"]).lower(), {**st, "soft": True}
    return None, st


# the other parts, imported last: they import this one too
from . import risk as _risk  # noqa: E402
