"""Money at risk: shares of the budget, portfolio and player risk states, the buy guard."""

import math
import time
from contextlib import nullcontext
from datetime import datetime, timezone

from .. import jsonx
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


# ---------------------------------------------------------------- copying (called by copytrade.poll)

def _equity(db, aid):
    return trading.equity(db, aid)


def price_allowance(price, s):
    """How much more than the player a copy may pay: at most copy_slip dollars and at most copy_slip_pct of the
    price (but a cent is always allowed). Until 1.10.0 only the dollar limit applied: with $0.20 allowed, a copy
    of a 15¢ buy was filled at 31¢."""
    return min(s["copy_slip"], max(0.01, price * s["copy_slip_pct"] / 100))


def _open_cost(db, uid, *, wallet=None, event_slug=None, token=None):
    """Money in a player's (or an event's, or an outcome's) open copies, plus what their waiting limit orders hold."""
    sql = "SELECT COALESCE(SUM(CASE WHEN bought>0 THEN cost*shares/bought ELSE 0 END),0) FROM ap_bets WHERE user_id=? AND status='open'"
    params = [uid]
    if wallet:
        sql += " AND wallet=?"
        params.append(wallet)
    if event_slug:
        sql += " AND event_slug=?"
        params.append(event_slug)
    if token:
        sql += " AND token_id=?"
        params.append(token)
    held = db.execute(sql, params).fetchone()[0]
    aid = _config.account_id(db, uid)
    if not aid:
        return held
    sql = """SELECT COALESCE(SUM(o.reserved),0) FROM orders o JOIN copy_trades c ON c.id=o.copy_trade_id
             WHERE o.account_id=? AND o.status='open' AND o.side='buy' AND c.autopilot=1"""
    params = [aid]
    if wallet:
        sql += " AND c.leader=?"
        params.append(wallet)
    if event_slug:
        sql += " AND o.event_slug=?"
        params.append(event_slug)
    if token:
        sql += " AND o.token_id=?"
        params.append(token)
    return held + db.execute(sql, params).fetchone()[0]


def player_share(db, uid, s, total):
    """Money behind one player: the budget divided among the players whose buys are copied (frozen ones only sell),
    but at most SHARE_MAX_X times the nominal share. Until 1.13.0 it was always budget / roster size, and with 7 of
    20 seats copied 86% of the budget stayed unused (25.11.2026)."""
    copied = db.execute("SELECT COUNT(*) FROM ap_players WHERE user_id=? AND state='active' AND frozen=0", (uid,)).fetchone()[0]
    return total / max(copied, s["active_count"] / _config.SHARE_MAX_X, 1)


def _portfolio_key(uid):
    return ("portfolio", uid)


def _player_key(uid, wallet):
    return ("player", uid, wallet)


def _risk_display_state(state):
    """Discrete UI changes; price ticks and high-water updates already have their own stream."""
    return tuple((state or {}).get(key) for key in (
        "state", "buy_paused", "multiplier", "trial", "profit_protected", "pause_latched",
        "drawdown_latched", "data_paused", "analysis_pending"))


def _net_flows(db, aid):
    return db.execute("""SELECT COALESCE(SUM(amount),0) FROM ledger WHERE account_id=?
                         AND kind IN ('deposit','withdraw','transfer_in','transfer_out')""", (aid,)).fetchone()[0]


def _valuation_gap(db, aid, now):
    """Open positions without a fresh price: (how many, their money at the last price or at cost)."""
    n, money = db.execute("""SELECT COUNT(*), COALESCE(SUM(CASE WHEN last_price IS NULL THEN cost ELSE shares*last_price END),0)
                             FROM positions WHERE account_id=? AND status='open' AND shares>?
                             AND (last_price IS NULL OR COALESCE(price_at,updated,0)<?)""",
                          (aid, _config.EPS, now - _config.RISK_QUOTE_TTL)).fetchone()
    return n, money


def _valuation_complete(db, aid, now):
    """Every open position has a fresh price."""
    return _valuation_gap(db, aid, now)[0] == 0


def _valuation_enough(db, aid, now, total=None):
    """1.49: enough money has a fresh price to judge the drawdown — the positions without one hold at most
    STALE_SHARE_MAX of the account (until 1.49 one small position without a quote paused every buy)."""
    n, money = _valuation_gap(db, aid, now)
    if n == 0:
        return True
    total = _equity(db, aid)["total"] if total is None else total
    return total > _config.EPS and money <= total * _config.STALE_SHARE_MAX


def _trial_budget(db, uid, aid, total, s):
    # Episodes remain trial allocations after a player leaves the roster; their open exposure
    # must not disappear from the shared cap when another candidate replaces them.
    ids = [r[0] for r in db.execute("""SELECT id FROM copy_trades WHERE account_id=? AND autopilot=1 AND ap_trial=1""", (aid,))]
    used = 0.0
    if ids:
        marks = ",".join("?" for _ in ids)
        used = db.execute(f"""SELECT COALESCE(SUM(CASE WHEN bought>0 THEN cost*shares/bought ELSE 0 END),0)
                              FROM ap_bets WHERE user_id=? AND status='open' AND copy_trade_id IN ({marks})""",
                          (uid, *ids)).fetchone()[0]
        used += db.execute(f"""SELECT COALESCE(SUM(reserved),0) FROM orders WHERE account_id=? AND side='buy'
                                AND status='open' AND copy_trade_id IN ({marks})""", (aid, *ids)).fetchone()[0]
    budget = max(0.0, total) * s["trial_budget_pct"] / 100
    return {"budget": budget, "used": used, "remaining": max(0.0, budget - used), "pct": s["trial_budget_pct"]}


def risk_snapshot(db, uid):
    """Read the observed state without moving peaks or creating historical observations."""
    s, aid = _config.settings(db, uid), _config.account_id(db, uid)
    state = policy.load(db, _portfolio_key(uid)) or {
        "version": policy.VERSION, "state": "normal", "buy_paused": False, "reason": "",
        "drawdown_pct": 0.0, "limit_pct": s["max_portfolio_drawdown_pct"], "equity": 0.0,
        "high_water": 0.0, "adjusted_equity": 0.0, "net_flows": 0.0, "baseline_equity": 0.0, "updated": None}
    total = _equity(db, aid)["total"] if aid else 0.0
    state["trial"] = _trial_budget(db, uid, aid, total, s) if aid else {
        "budget": 0.0, "used": 0.0, "remaining": 0.0, "pct": s["trial_budget_pct"]}
    state["trial"]["minimum_copy"] = copytrade.MIN_COPY
    return state


def _cancel_risk_buys(db, aid, *, wallet=None, reason):
    sql = ("SELECT o.* FROM orders o WHERE o.account_id=? AND o.side='buy' AND o.status='open' AND o.source='copy'"
           " AND o.copy_trade_id IN (SELECT id FROM copy_trades WHERE autopilot=1)")
    params = [aid]
    if wallet:
        sql += " AND o.copy_trade_id IN (SELECT id FROM copy_trades WHERE account_id=? AND leader=?)"
        params += [aid, wallet]
    for order in store.rows(db.execute(sql, params)):
        # The caller owns the transaction. cancel_copy_orders starts its own transaction.
        trading._release(db, order, reason, "cancelled")


def _player_risk(db, uid, p, s, total, now, reset=False):
    lifetime = _evaluation.copy_stats(db, uid, p["wallet"])
    episode = _evaluation.copy_stats(db, uid, p["wallet"], copy_trade_id=p.get("copy_trade_id")) if p.get("copy_trade_id") else {
        **lifetime, "completed_events": 0}
    cand = scout.candidate(db, p["wallet"])
    raw = (cand or {}).get("metrics") or {}
    m = scout.metric_view(raw, s) if raw and hasattr(scout, "metric_view") else raw
    top_share = m.get("event_top_share") if m.get("event_top_share") is not None else m.get("top_share")
    concentration = top_share is not None and top_share * 100 > s["max_top_share"]
    # 1.49: our own copies count too — a profit that disappears without its best event is luck until proven otherwise
    done, best = lifetime.get("done_pnl", 0.0), lifetime.get("best_event_pnl", 0.0)
    concentration = concentration or (lifetime.get("completed_events", 0) >= 3 and done > 0 and done - best <= 0)
    problem = ""
    verdict = None
    if cand and scout.current(raw):
        _, verdict = _evaluation._verdict(db, p["wallet"], s, relaxed=True)
        if verdict and not verdict["passed"]:
            problem = "Историческая оценка требует наблюдения: " + ", ".join(verdict["failed"]).lower()
    key = _player_key(uid, p["wallet"])
    old = policy.load(db, key)
    state = policy.player(old, lifetime=lifetime, episode=episode, baseline=total / max(s["active_count"], 1),
                          copy_trade_id=p.get("copy_trade_id"), settings=s, now=now,
                          concentration=concentration, history_problem=problem,
                          history_pending=not scout.current(raw) or bool((m.get("analysis") or {}).get("pending")), reset=reset)
    changed = not old or state["evidence"] != old.get("evidence") or reset
    if changed:
        policy.save(db, key, state)
        if not old or reset or old["state"] != state["state"] or old.get("trial") != state["trial"]:
            policy.record_decision(db, uid, "player_reset" if reset else "player_risk", state["reason"] or "Оценка риска игрока",
                                   {"risk": state, "copies_lifetime": lifetime, "copies_episode": episode,
                                    "settings": s, "analysis": m.get("analysis"), "verdict": verdict},
                                   wallet=p["wallet"], copy_trade_id=p.get("copy_trade_id"), now=now)
    if p.get("copy_trade_id"):
        db.execute("UPDATE copy_trades SET ap_trial=? WHERE id=? AND ap_trial IS NOT ?",
                   (int(bool(state["trial"])), p["copy_trade_id"], int(bool(state["trial"]))))
    return state


def check_risk(db, uid, now=None):
    """Observe current finances and enforce buy-only pauses; no network or position liquidation."""
    now = now or time.time()
    aid, s = _config.account_id(db, uid), _config.settings(db, uid)
    if not aid:
        return risk_snapshot(db, uid)
    lock = trading.account_lock(aid) if hasattr(trading, "account_lock") else nullcontext()
    visible_change = False
    with lock, (nullcontext() if db.in_transaction else store.tx(db)):
        raw = jsonx.loads(apstate.ap_get(db, uid, "settings", "{}") or "{}")
        if raw.get("policy_version", 0) < policy.VERSION:
            _config._save_settings(db, uid, s)
        if not apstate.ap_get(db, uid, "policy_started"):
            apstate.ap_set(db, uid, policy_started=now)
        eq = _equity(db, aid)
        old = policy.load(db, _portfolio_key(uid))
        state = policy.portfolio(old, equity=eq["total"], net_flows=_net_flows(db, aid),
                                 limit_pct=s["max_portfolio_drawdown_pct"], now=now,
                                 valuation_complete=_valuation_enough(db, aid, now, eq["total"]),
                                 fully_valued=_valuation_complete(db, aid, now))
        visible_change = _risk_display_state(old) != _risk_display_state(state)
        if not old or old.get("evidence") != state["evidence"]:
            policy.save(db, _portfolio_key(uid), state)
            if not old or old["state"] != state["state"]:
                policy.record_decision(db, uid, "portfolio_risk", state["reason"] or "Начато наблюдение за капиталом",
                                       state, now=now)
        if state["buy_paused"]:
            _cancel_risk_buys(db, aid, reason=state["reason"])
        for p in _roster._players(db, uid, "active"):
            before = _risk_display_state(policy.load(db, _player_key(uid, p["wallet"])))
            baseline_total = eq["total"] if state.get("fully_valued", state["valuation_complete"]) else 0.0
            pr = _player_risk(db, uid, p, s, baseline_total, now)
            visible_change |= before != _risk_display_state(pr)
            # A pin and legacy comparison mode never bypass mandatory financial protection.
            frozen = int(state["buy_paused"] or pr["state"] == "paused")
            if s["retention_mode"] == "profit" or frozen:
                if bool(p.get("frozen")) != bool(frozen):
                    db.execute("UPDATE ap_players SET frozen=? WHERE user_id=? AND wallet=?", (frozen, uid, p["wallet"]))
                    visible_change = True
            if pr["state"] == "paused":
                _cancel_risk_buys(db, aid, wallet=p["wallet"], reason=pr["reason"])
        trial = _trial_budget(db, uid, aid, eq["total"], s)
        if trial["used"] > trial["budget"] + _config.EPS:
            # A lower balance or a new cap can make old reservations too large. Existing
            # positions stay; withdraw waiting trial buys so they cannot exceed the new cap.
            for order in store.rows(db.execute("""SELECT o.* FROM orders o JOIN copy_trades c ON c.id=o.copy_trade_id
                                                   WHERE o.account_id=? AND o.side='buy' AND o.status='open' AND c.ap_trial=1""",
                                                (aid,))):
                trading._release(db, order, "Общий бюджет испытания занят", "cancelled")
        result = risk_snapshot(db, uid)
    # Every production caller observes before entering an execution transaction. Never publish
    # an uncommitted nested observation; its owner remains responsible for post-commit events.
    if visible_change and not db.in_transaction:
        bus.publish("autopilot", {"user_id": uid})
    return result


def buy_guard(db, uid, copy_trade_id=None, refresh=False):
    """Pure final read inside an execution transaction; sells never call this guard."""
    if refresh:
        if db.in_transaction:
            raise RuntimeError("Проверка риска с обновлением должна выполняться до транзакции исполнения")
        check_risk(db, uid)
    s, aid = _config.settings(db, uid), _config.account_id(db, uid)
    if not aid:
        return "Счёт автопилота не найден"
    state = policy.load(db, _portfolio_key(uid)) or {}
    if state.get("buy_paused"):
        return state.get("reason") or "Новые покупки приостановлены защитой капитала"
    if copy_trade_id is None:
        return None
    ct = store.one(db.execute("SELECT * FROM copy_trades WHERE id=? AND account_id=? AND autopilot=1", (copy_trade_id, aid)))
    if not ct or ct["mode"] != "normal":
        return "Игрок выведен из состава: повторяются только его продажи"
    p = store.one(db.execute("SELECT * FROM ap_players WHERE user_id=? AND wallet=? AND state='active' AND copy_trade_id=?",
                             (uid, ct["leader"], copy_trade_id)))
    if not p:
        return "Эпизод копирования уже завершён"
    pr = policy.load(db, _player_key(uid, ct["leader"])) or {}
    if pr.get("state") == "paused":
        return pr.get("reason") or "Новые покупки игрока приостановлены"
    if p.get("frozen"):
        return "Новые покупки игрока приостановлены; копируются только его продажи"
    if pr.get("trial"):
        budget = _trial_budget(db, uid, aid, _equity(db, aid)["total"], s)
        if budget["pct"] <= 0 or budget["used"] > budget["budget"] + _config.EPS:
            return "Общий бюджет испытания занят"
    return None


def reset_risk(db, uid, wallet=None):
    """Explicitly restart observation at today's value; enabling or depositing never does this."""
    aid, s, now = _config.account_id(db, uid), _config.settings(db, uid), time.time()
    if not aid:
        raise LookupError("Счёт автопилота не найден")
    lock = trading.account_lock(aid) if hasattr(trading, "account_lock") else nullcontext()
    with lock, (nullcontext() if db.in_transaction else store.tx(db)):
        total = _equity(db, aid)["total"]
        # A reset starts a new baseline: that needs every position freshly priced.
        if not _valuation_complete(db, aid, now):
            raise ValueError("Дождитесь свежих котировок всех открытых позиций перед возобновлением покупок")
        if wallet:
            wallet = pm.address(wallet).lower()
            p = store.one(db.execute("SELECT * FROM ap_players WHERE user_id=? AND wallet=?", (uid, wallet)))
            if not p:
                raise LookupError("Игрока нет в автопилоте")
            _player_risk(db, uid, p, s, total, now, reset=True)
        else:
            state = policy.portfolio(None, equity=total, net_flows=_net_flows(db, aid),
                                     limit_pct=s["max_portfolio_drawdown_pct"], now=now, reset=True,
                                     valuation_complete=True)
            policy.save(db, _portfolio_key(uid), state)
            policy.record_decision(db, uid, "portfolio_reset", "Наблюдение за просадкой начато заново по запросу пользователя", state, now=now)
    check_risk(db, uid, now)
    return risk_snapshot(db, uid) if not wallet else policy.load(db, _player_key(uid, wallet))


# the other parts, imported last: they import this one too
from . import evaluation as _evaluation  # noqa: E402
from . import roster as _roster  # noqa: E402
