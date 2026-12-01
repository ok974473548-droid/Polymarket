"""Autopilot: keeps a roster of auto-selected players, copies them from one shared budget and
replaces those who fall behind with the best player who passed probation on the bench.

States of a player for a user: bench (probation without money) → active (copied with money)
→ retired (cooldown) or banned. The rules are documented in AUTOPILOT.md.
"""

import json
import math
import time
from contextlib import nullcontext
from datetime import datetime, timezone

from . import autopilot_policy as policy
from . import autopilot_accounting
from . import bus
from . import categories
from . import copytrade
from . import db as store
from . import notify
from . import packs
from . import polymarket as pm
from . import scout
from . import trading

DAY = 86400
REVIEW_EVERY = 600
EPS = 1e-6
SHARE_MAX_X = 2.0           # the budget is shared among players actually copied, at most twice the nominal share (1.13.0)
EXPECTED_CAP = 0.25         # the most one player adds to the expected return of a copy (1.12.1)
MANUAL_REMOVE_DAYS = 7      # at least this long a player taken off the bench by hand stays off
RISK_QUOTE_TTL = 180        # stale marks pause new buys; they never become zero-value positions

SETTINGS = {
    "policy_version": 2, "retention_mode": "profit", "history_window": "auto", "history_min_events": 15,
    "max_portfolio_drawdown_pct": 10, "profit_giveback_pct": 30, "profit_activation_pct": 5,
    "profit_floor_usd": 5, "trial_budget_pct": 10, "preferred_horizon_days": 30, "reduction_pct": 50,
    # roster and money
    "active_count": 8, "bench_size": 4, "copy_pct": 10, "event_cap_pct": 10,
    # selection (same keys as scout.DEFAULTS)
    **scout.DEFAULTS,
    # what is copied and how
    "price_min": 0.02, "max_days_to_end": 60, "copy_slip": 0.03,
    # "limit": a limit order at the player's price that waits a few minutes for the price to come back;
    # "market": buy at once within the allowed price move (until 1.10.0 the only way)
    "copy_mode": "limit", "limit_wait_min": 2, "copy_slip_pct": 3,
    # probation
    "probation_days": 14, "probation_min_bets": 5, "allow_early": True, "early_days": 7, "bootstrap": True,
    # replacement
    "loss_streak": 5, "recent_min_wr": 55, "max_drawdown_pct": 30, "inactive_days": 14,
    "rotation": True, "rotation_margin": 15, "min_tenure_days": 21, "max_swaps_per_day": 3, "cooldown_days": 30,
}
LIMITS = {
    "retention_mode": (str, ("profit", "legacy")), "history_window": (str, ("auto", "7", "30", "90", "180")),
    "history_min_events": (int, 5, 100), "max_portfolio_drawdown_pct": (float, 1, 50),
    "profit_giveback_pct": (float, 5, 90), "profit_activation_pct": (float, 1, 50),
    "profit_floor_usd": (float, 0, 10000), "trial_budget_pct": (float, 0, 50),
    "preferred_horizon_days": (int, 1, 365), "reduction_pct": (float, 10, 90),
    "active_count": (int, 3, 20), "bench_size": (int, 0, 12), "copy_pct": (float, 2, 50), "event_cap_pct": (float, 2, 50),
    "min_bets": (int, 15, 300), "min_wr": (float, 50, 95), "min_lb": (float, 40, 90), "min_roi": (float, -10, 50),
    "min_edge": (float, 0, 0.2), "max_top_share": (float, 10, 100), "min_recent": (int, 0, 30), "max_slip": (float, 0.005, 0.1),
    "price_min": (float, 0.01, 0.5), "min_leader_trade": (float, 1, 1000),
    "min_payout": (float, 1.1, 10),
    "max_days_to_end": (int, 0, 730), "copy_slip": (float, 0.005, 0.2),
    "copy_mode": (str, ("limit", "market")), "limit_wait_min": (int, 1, 30), "copy_slip_pct": (float, 0.5, 50),
    "selection": (str, tuple(scout.SELECTIONS)), "min_skill_edge": (float, 0, 30),
    "cat_mode": (str, tuple(scout.CAT_MODES)), "cat_min_events": (int, 5, 60),
    "probation_days": (int, 3, 60), "probation_min_bets": (int, 1, 50), "allow_early": (bool,), "early_days": (int, 1, 60),
    "bootstrap": (bool,), "loss_streak": (int, 3, 20), "recent_min_wr": (float, 20, 90), "max_drawdown_pct": (float, 5, 90),
    "inactive_days": (int, 3, 90), "rotation": (bool,), "rotation_margin": (float, 5, 50), "min_tenure_days": (int, 3, 120),
    "max_swaps_per_day": (int, 1, 10), "cooldown_days": (int, 0, 365),
}
NAMES = {  # as in the settings dialog, for error messages
    "retention_mode": "Как удерживать игроков", "history_window": "Окно анализа",
    "history_min_events": "Событий для оценки, от",
    "max_portfolio_drawdown_pct": "Предельная просадка автопилота, %",
    "profit_giveback_pct": "Допустимый возврат прибыли игрока, %",
    "profit_activation_pct": "Защищать прибыль от, % базовой доли",
    "profit_floor_usd": "Защищать прибыль от, $", "trial_budget_pct": "Общий бюджет испытаний, %",
    "preferred_horizon_days": "Предпочтительный срок разрешения, дней", "reduction_pct": "Снижение новых вложений, %",
    "active_count": "Игроков в составе",
    "bench_size": "Мест на скамейке",
    "copy_pct": "Копия ставки, % доли игрока",
    "event_cap_pct": "Лимит на одно событие, % бюджета",
    "min_wr": "Доля выигрышей копий, от",
    "min_lb": "Надёжная граница (Уилсон), от",
    "min_bets": "Решённых позиций в выбранном окне, от",
    "min_roi": "Доходность на ставку, от",
    "min_edge": "Преимущество над ценой, от",
    "max_top_share": "Доля прибыли от лучшего события, до",
    "min_recent": "Новых ставок за 14 дней, от",
    "max_slip": "Проскальзывание через 60 с, до",
    "price_min": "Цена ставки, от",
    "min_payout": "Выигрыш при успехе, не меньше",
    "min_leader_trade": "Сделка игрока, от",
    "max_days_to_end": "До разрешения рынка, дней",
    "copy_slip": "Цена копии хуже цены игрока, не больше",
    "copy_mode": "Как покупать копию",
    "limit_wait_min": "Ждать цену игрока, минут",
    "copy_slip_pct": "Цена копии хуже цены игрока, % цены, не больше",
    "selection": "Как отбирать игроков",
    "cat_mode": "Категории",
    "cat_min_events": "Событий в категории для оценки, от",
    "min_skill_edge": "Доходность после модельных затрат, от",
    "probation_days": "Срок испытания, дней",
    "probation_min_bets": "Новых ставок за испытание, от",
    "early_days": "Досрочно — после дней на скамейке",
    "loss_streak": "Проигрышей подряд",
    "recent_min_wr": "Доля выигрышей последних 20 копий, ниже",
    "max_drawdown_pct": "Убыток копий игрока, % его доли",
    "inactive_days": "Нет новых ставок, дней",
    "rotation_margin": "Ротация, если сильнее на баллов",
    "min_tenure_days": "Ротация не раньше, дней в составе",
    "max_swaps_per_day": "Замен в сутки, не больше",
    "cooldown_days": "Выбывший может вернуться через, дней",
}
LOG_KINDS = {"enable", "disable", "bench", "promote", "bootstrap", "pass", "fail", "replace", "rotate", "retire", "ban",
             "unban", "pin", "unpin", "settings", "release", "done", "manual"}


# ---------------------------------------------------------------- settings and account

def settings(db, uid):
    raw = json.loads(store.kv_get(db, f"ap:{uid}:settings", "{}") or "{}")
    out = {**SETTINGS, **{k: v for k, v in raw.items() if k in SETTINGS}}
    out["enabled"] = bool(raw.get("enabled"))
    return out


def _save_settings(db, uid, s):
    s["policy_version"] = policy.VERSION
    store.kv_set(db, f"ap:{uid}:settings", json.dumps(s))


def update_settings(db, uid, body):
    s = settings(db, uid)
    changed = []
    if body and "reset" in body and not isinstance(body["reset"], bool):
        raise ValueError("«Сброс настроек»: требуется логическое значение")
    for key, value in (body or {}).items():
        if key not in LIMITS:
            continue
        spec = LIMITS[key]
        if spec[0] is bool:
            if not isinstance(value, bool):
                raise ValueError(f"«{NAMES.get(key, key)}»: требуется логическое значение")
            v = value
        elif spec[0] is str:
            v = str(value)
            if v not in spec[1]:
                raise ValueError(f"«{NAMES.get(key, key)}»: неизвестный вариант")
        else:
            v = pm.num(value)
            if isinstance(value, bool) or v is None or not math.isfinite(v) or not spec[1] <= v <= spec[2]:
                lo, hi = (f"{x:g}".replace(".", ",") for x in spec[1:3])
                raise ValueError(f"«{NAMES.get(key, key)}»: допустимо от {lo} до {hi}")
            if spec[0] is int and not float(v).is_integer():
                raise ValueError(f"«{NAMES.get(key, key)}»: требуется целое число")
            v = int(v) if spec[0] is int else round(float(v), 4)
        if s.get(key) != v:
            s[key] = v
            changed.append(key)
    if s["price_min"] >= scout.payout_price(s["min_payout"]):
        raise ValueError(f"При выигрыше ×{s['min_payout']:g} покупка не дороже ${scout.payout_price(s['min_payout']):.2f}: "
                         "нижняя граница цены должна быть меньше")
    if body and body.get("reset"):
        s = {**SETTINGS, "enabled": s["enabled"]}
        changed = ["reset"]
    _save_settings(db, uid, s)
    if changed:
        log(db, uid, "settings", "", "Настройки изменены" if changed != ["reset"] else "Настройки сброшены по умолчанию")
        policy.record_decision(db, uid, "settings", "Изменены параметры политики", {"changed": changed, "settings": s}, now=time.time())
        store.kv_set(db, f"ap:{uid}:review_now", "1")
    return s


def account_id(db, uid):
    v = store.kv_get(db, f"ap:{uid}:account", "")
    if not v:
        return None
    row = db.execute("SELECT id FROM accounts WHERE id=? AND user_id=?", (int(v), uid)).fetchone()
    return row[0] if row else None


def ensure_account(db, uid):
    aid = account_id(db, uid)
    if aid:
        return aid
    with store.tx(db):
        cur = db.execute("INSERT INTO accounts(user_id, kind, name, balance, paused, created) VALUES(?,?,?,0,1,?)",
                         (uid, "copy", "Автопилот", time.time()))
    store.kv_set(db, f"ap:{uid}:account", str(cur.lastrowid))
    return cur.lastrowid


def enable(db, uid, on, budget=None):
    aid = ensure_account(db, uid)
    store.kv_set(db, "scout:wanted", "1")
    if budget:
        trading.transfer_from_main(db, uid, aid, budget)
    s = settings(db, uid)
    s["enabled"] = bool(on)
    _save_settings(db, uid, s)
    db.execute("UPDATE accounts SET paused=? WHERE id=?", (0 if on else 1, aid))
    log(db, uid, "enable" if on else "disable", "", "Автопилот включён" if on else "Автопилот выключен: новые копии не делаются")
    store.kv_set(db, f"ap:{uid}:review_now", "1")
    return overview(db, uid)


def log(db, uid, kind, wallet, text):
    db.execute("INSERT INTO ap_log(user_id, at, kind, wallet, text) VALUES(?,?,?,?,?)", (uid, time.time(), kind, wallet or "", text))
    bus.publish("autopilot", {"user_id": uid})  # the roster changed: the open autopilot page refreshes


def _who(db, wallet):
    row = db.execute("SELECT name FROM scout_wallets WHERE wallet=?", (wallet,)).fetchone()
    return (row[0] if row and row[0] else wallet[:6] + "…" + wallet[-4:])


# ---------------------------------------------------------------- copying (called by copytrade.poll)

def _equity(db, aid):
    return trading.equity(db, aid)


def price_allowance(price, s):
    """How much more than the player a copy may pay: at most copy_slip dollars and at most copy_slip_pct of the
    price (but a cent is always allowed). Until 1.10.0 only the dollar limit applied: with $0.20 allowed, a copy
    of a 15¢ buy was filled at 31¢."""
    return min(s["copy_slip"], max(0.01, price * s["copy_slip_pct"] / 100))


def _open_cost(db, uid, *, wallet=None, event_slug=None):
    """Money in a player's (or an event's) open copies, plus what their waiting limit orders hold."""
    sql = "SELECT COALESCE(SUM(CASE WHEN bought>0 THEN cost*shares/bought ELSE 0 END),0) FROM ap_bets WHERE user_id=? AND status='open'"
    params = [uid]
    if wallet:
        sql += " AND wallet=?"
        params.append(wallet)
    if event_slug:
        sql += " AND event_slug=?"
        params.append(event_slug)
    held = db.execute(sql, params).fetchone()[0]
    aid = account_id(db, uid)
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
    return held + db.execute(sql, params).fetchone()[0]


def player_share(db, uid, s, total):
    """Money behind one player: the budget divided among the players whose buys are copied (frozen ones only sell),
    but at most SHARE_MAX_X times the nominal share. Until 1.13.0 it was always budget / roster size, and with 7 of
    20 seats copied 86% of the budget stayed unused (25.11.2026)."""
    copied = db.execute("SELECT COUNT(*) FROM ap_players WHERE user_id=? AND state='active' AND frozen=0", (uid,)).fetchone()[0]
    return total / max(copied, s["active_count"] / SHARE_MAX_X, 1)


def _portfolio_key(uid):
    return f"ap:{uid}:risk:portfolio"


def _player_key(uid, wallet):
    return f"ap:{uid}:risk:player:{wallet}"


def _risk_display_state(state):
    """Discrete UI changes; price ticks and high-water updates already have their own stream."""
    return tuple((state or {}).get(key) for key in (
        "state", "buy_paused", "multiplier", "trial", "profit_protected", "pause_latched",
        "drawdown_latched", "data_paused", "analysis_pending"))


def _net_flows(db, aid):
    return db.execute("""SELECT COALESCE(SUM(amount),0) FROM ledger WHERE account_id=?
                         AND kind IN ('deposit','withdraw','transfer_in','transfer_out')""", (aid,)).fetchone()[0]


def _valuation_complete(db, aid, now):
    return not db.execute("""SELECT 1 FROM positions WHERE account_id=? AND status='open' AND shares>?
                             AND (last_price IS NULL OR COALESCE(price_at,updated,0)<?) LIMIT 1""",
                          (aid, EPS, now - RISK_QUOTE_TTL)).fetchone()


def _trial_budget(db, uid, aid, total, s):
    # Episodes remain trial allocations after a player leaves the roster; their open exposure
    # must not disappear from the shared cap when another candidate replaces them.
    ids = [r[0] for r in db.execute("""SELECT c.id FROM copy_trades c JOIN kv k ON k.key=? || c.id
                                     WHERE c.account_id=? AND c.autopilot=1 AND k.value='1'""",
                                  (f"ap:{uid}:trial:", aid))]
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
    s, aid = settings(db, uid), account_id(db, uid)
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
    lifetime = copy_stats(db, uid, p["wallet"])
    episode = copy_stats(db, uid, p["wallet"], copy_trade_id=p.get("copy_trade_id")) if p.get("copy_trade_id") else {
        **lifetime, "completed_events": 0}
    cand = scout.candidate(db, p["wallet"])
    raw = (cand or {}).get("metrics") or {}
    m = scout.metric_view(raw, s) if raw and hasattr(scout, "metric_view") else raw
    top_share = m.get("event_top_share") if m.get("event_top_share") is not None else m.get("top_share")
    concentration = top_share is not None and top_share * 100 > s["max_top_share"]
    problem = ""
    verdict = None
    if cand and scout.current(raw):
        _, verdict = _verdict(db, p["wallet"], s, relaxed=True)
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
        trial_key = f"ap:{uid}:trial:{p['copy_trade_id']}"
        trial_value = "1" if state["trial"] else "0"
        if store.kv_get(db, trial_key, "") != trial_value:
            store.kv_set(db, trial_key, trial_value)
    return state


def check_risk(db, uid, now=None):
    """Observe current finances and enforce buy-only pauses; no network or position liquidation."""
    now = now or time.time()
    aid, s = account_id(db, uid), settings(db, uid)
    if not aid:
        return risk_snapshot(db, uid)
    lock = trading.account_lock(aid) if hasattr(trading, "account_lock") else nullcontext()
    visible_change = False
    with lock, (nullcontext() if db.in_transaction else store.tx(db)):
        raw = json.loads(store.kv_get(db, f"ap:{uid}:settings", "{}") or "{}")
        if raw.get("policy_version", 0) < policy.VERSION:
            _save_settings(db, uid, s)
        if not store.kv_get(db, f"ap:{uid}:policy_started", ""):
            store.kv_set(db, f"ap:{uid}:policy_started", str(now))
        eq = _equity(db, aid)
        old = policy.load(db, _portfolio_key(uid))
        state = policy.portfolio(old, equity=eq["total"], net_flows=_net_flows(db, aid),
                                 limit_pct=s["max_portfolio_drawdown_pct"], now=now,
                                 valuation_complete=_valuation_complete(db, aid, now))
        visible_change = _risk_display_state(old) != _risk_display_state(state)
        if not old or old.get("evidence") != state["evidence"]:
            policy.save(db, _portfolio_key(uid), state)
            if not old or old["state"] != state["state"]:
                policy.record_decision(db, uid, "portfolio_risk", state["reason"] or "Начато наблюдение за капиталом",
                                       state, now=now)
        if state["buy_paused"]:
            _cancel_risk_buys(db, aid, reason=state["reason"])
        for p in _players(db, uid, "active"):
            before = _risk_display_state(policy.load(db, _player_key(uid, p["wallet"])))
            baseline_total = eq["total"] if state["valuation_complete"] else 0.0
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
        if trial["used"] > trial["budget"] + EPS:
            # A lower balance or a new cap can make old reservations too large. Existing
            # positions stay; withdraw waiting trial buys so they cannot exceed the new cap.
            for order in store.rows(db.execute("""SELECT o.* FROM orders o JOIN kv k ON k.key=? || o.copy_trade_id
                                                   WHERE o.account_id=? AND o.side='buy' AND o.status='open' AND k.value='1'""",
                                                (f"ap:{uid}:trial:", aid))):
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
    s, aid = settings(db, uid), account_id(db, uid)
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
        if budget["pct"] <= 0 or budget["used"] > budget["budget"] + EPS:
            return "Общий бюджет испытания занят"
    return None


def reset_risk(db, uid, wallet=None):
    """Explicitly restart observation at today's value; enabling or depositing never does this."""
    aid, s, now = account_id(db, uid), settings(db, uid), time.time()
    if not aid:
        raise LookupError("Счёт автопилота не найден")
    lock = trading.account_lock(aid) if hasattr(trading, "account_lock") else nullcontext()
    with lock, (nullcontext() if db.in_transaction else store.tx(db)):
        total = _equity(db, aid)["total"]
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
                                     valuation_complete=_valuation_complete(db, aid, now))
            policy.save(db, _portfolio_key(uid), state)
            policy.record_decision(db, uid, "portfolio_reset", "Наблюдение за просадкой начато заново по запросу пользователя", state, now=now)
    check_risk(db, uid, now)
    return risk_snapshot(db, uid) if not wallet else policy.load(db, _player_key(uid, wallet))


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
    check_risk(db, uid)
    blocked = buy_guard(db, uid, ct["id"])
    if blocked:
        return skip(blocked, "Покупки разрешены", "пауза")
    s = settings(db, uid)
    price, size = trade.get("price"), trade.get("size")
    if price is None or size is None:
        return skip("Сделка игрока без цены")
    if price * size < s["min_leader_trade"]:
        return skip(f"Сделка игрока меньше ${s['min_leader_trade']:g}", f"Сделка игрока от ${s['min_leader_trade']:g}", f"${price * size:,.0f}".replace(",", " "))
    ok(f"Сделка игрока от ${s['min_leader_trade']:g}", f"${price * size:,.0f}".replace(",", " "))
    if price < s["price_min"] - EPS:
        return skip(f"Цена ${price:.2f} ниже ${s['price_min']:.2f}", f"Цена от {s['price_min'] * 100:.0f}¢", f"{price * 100:.0f}¢")
    # a win must pay back at least min_payout times the copy (1.12.0: until then any price up to $0.97 was bought,
    # and a $6 copy at $0.92 won $6.50)
    top = scout.payout_price(s["min_payout"])
    want = f"Выигрыш от ×{s['min_payout']:g}".replace(".", ",")
    if price > top + EPS:
        return skip((f"Малый выигрыш: по цене ${price:.2f} ставка вернёт ×{scout.payout(price):.2f}, "
                     f"нужно от ×{s['min_payout']:g}").replace(".", ","), want, f"×{scout.payout(price):.2f}".replace(".", ","))
    ok(want, f"×{scout.payout(price):.2f}".replace(".", ","))
    skip_cat = _category_skip(db, ct, trade, info, s)
    if skip_cat:
        return skip(skip_cat, "Категория рынка", "не подходит")
    if scout.SHORT_TERM.search(str(trade.get("title") or "")):
        return skip("Краткосрочный крипторынок: задержка копии слишком велика", "Не краткосрочный крипторынок", "краткосрочный")
    end = scout._date_ts(info.get("end"))
    if s["max_days_to_end"] and end and end - time.time() > s["max_days_to_end"] * DAY:
        return skip(f"До разрешения {int((end - time.time()) / DAY)} дн., лимит {s['max_days_to_end']}",
                    f"Итог не дальше {s['max_days_to_end']} дн.", f"{int((end - time.time()) / DAY)} дн.")
    if s["max_days_to_end"] and end:
        ok(f"Итог не дальше {s['max_days_to_end']} дн.", f"{max(0, int((end - time.time()) / DAY))} дн.")
    aid = ct["account_id"]
    eq = _equity(db, aid)
    share = player_share(db, uid, s, eq["total"])
    amount = share * s["copy_pct"] / 100
    pr = policy.load(db, _player_key(uid, ct["leader"])) or {}
    amount *= pr.get("multiplier", 1.0)
    if end and end - time.time() > s["preferred_horizon_days"] * DAY:
        amount *= 0.5
    if pr.get("trial"):
        trial = _trial_budget(db, uid, aid, eq["total"], s)
        if trial["remaining"] < copytrade.MIN_COPY:
            return skip("Общий бюджет испытания занят", "Бюджет испытания", "занят")
        ok("Бюджет испытания", f"свободно ${trial['remaining']:,.0f}".replace(",", " "))
        # New fees/spread reduce equity immediately. Reserve room even for the conservative
        # case in which the new position initially has no market value, so the order itself
        # cannot overshoot the shared percentage cap after it executes.
        amount = min(amount, trial["remaining"] / (1 + trial["pct"] / 100))
    used = _open_cost(db, uid, wallet=ct["leader"])
    room = share - used
    if room < copytrade.MIN_COPY:
        return skip("Доля игрока занята открытыми ставками", "Доля игрока", f"занято ${used:,.0f} из ${share:,.0f}".replace(",", " "))
    ok("Доля игрока", f"занято ${used:,.0f} из ${share:,.0f}".replace(",", " "))
    amount = min(amount, room)
    cap_total = eq["total"] * s["event_cap_pct"] / 100
    used_event = _open_cost(db, uid, event_slug=info.get("event_slug") or "")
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
    if s["copy_mode"] == "limit":
        ok("Вход", f"по цене игрока {price * 100:.0f}¢, ждём {s['limit_wait_min']} мин")
        status, reason, extra = _limit_buy(db, uid, ct, trade, info, s, amount, cash)
        extra["checks"] = checks
        return status, reason, extra
    allow = price_allowance(price, s)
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
    ok, verdict = scout.cat_decision(m, cat, s, _cut(db, settings=s), _cat_cut(db, settings=s))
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
    cut, ccut = _cut(db, settings=s), _cat_cut(db, settings=s)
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
        if need > min(amount, cash) + EPS:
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
    if filled > EPS:
        _record_buy(db, uid, ct["account_id"], ct, info, trade, filled, spent)
    extra = {"amount": round(spent, 6) if filled > EPS else None, "shares": filled or None, "price": order["avg"],
             "order_id": order["id"]}
    if order["status"] == "filled":
        return "filled", "", extra
    return "waiting", f"Ждёт цену игрока ${price:.3f} до {wait} мин".replace(".", ",", 1), extra


def _record_buy(db, uid, aid, ct, info, trade, shares, spent):
    if shares <= EPS:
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
    if event == "fill" and shares > EPS:
        info = {"token": order["token_id"], "condition": order["condition_id"], "question": order["title"],
                "outcome": order["outcome"], "event_slug": order["event_slug"], "event_image": order["image"]}
        _record_buy(db, uid, ct["account_id"], ct, info, {}, shares, cost)
    filled = order["filled_shares"] or 0.0
    done = order["status"] != "open"
    if filled > EPS:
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
               (status, reason, filled or None, round(order["filled_cost"] + order["fees"], 6) if filled > EPS else None,
                order["filled_cost"] / filled if filled > EPS else None, order["id"]))
    bus.publish("copy", {"account_id": ct["account_id"], "status": status})


trading.ORDER_HOOKS.append(_on_order)
trading.ORDER_HOOKS.append(autopilot_accounting.record_manual_sale)


def _close_part(db, bet, shares, proceeds):
    left = max(0.0, bet["shares"] - shares)
    if left <= EPS:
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
    if shares <= EPS:
        return "skipped", "Слишком маленький объём продажи", {}
    s = settings(db, uid)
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
    aid = account_id(db, uid)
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
            if pos["shares"] < held - EPS:
                ratio = 1 - max(0.0, pos["shares"]) / held
                for b in bets:
                    _close_part(db, b, b["shares"] * ratio, b["shares"] * ratio * (pos["last_price"] or 0.0))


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
    aid = account_id(db, uid)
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
    open_cost = open_value = partial = 0.0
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
            stale += int(price[1] < now - RISK_QUOTE_TTL)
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
    observed_since = float(store.kv_get(db, f"ap:{uid}:policy_started", "0") or 0)
    legacy = any(not b["copy_trade_id"] or not observed_since or b["opened"] < observed_since for b in bets)
    return {"closed": len(closed), "wins": wins, "losses": len(closed) - wins, "wr": wins / len(closed) if closed else None,
            "streak": streak, "recent_n": len(last), "recent_wr": (sum(1 for b in last if b["pnl"] > 0) / len(last)) if last else None,
            "open": sum(1 for b in bets if b["status"] == "open"), "open_cost": open_cost, "open_value": open_value,
            "realized": realized, "pnl": realized + open_value - open_cost,
            "last_copy": max((b["opened"] for b in bets), default=None),
            "completed_events": completed, "events": len(events), "valuation_complete": unvalued == 0 and stale == 0,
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
            if settings["max_days_to_end"] and b.get("end") and b["end"] - b["opened"] > settings["max_days_to_end"] * DAY:
                continue
        new += 1
        events.setdefault(b.get("event_slug") or b.get("condition") or b["token"], []).append(b["state"] != "open")
        if b["state"] == "open":
            if b["mark"] is not None:
                open_r.append(scout.copy_result(b["entry"], b["mark"], slip or scout.DEFAULT_SLIP, False)[0])
        else:
            x, paid = scout.decided_exit(b)
            r, _ = scout.copy_result(b["entry"], x, slip or scout.DEFAULT_SLIP, paid)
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
    days = (now - player["bench_since"]) / DAY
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
        risk = policy.load(db, _player_key(uid, player["wallet"])) or {}
        return None, {**st, "risk": risk}
    st = copy_stats(db, uid, player["wallet"], player["active_since"])
    if st["closed"] >= 5:
        if st["streak"] <= -s["loss_streak"]:
            return f"Серия из {-st['streak']} проигрышей подряд", st
        if st["recent_n"] >= 10 and st["recent_wr"] * 100 < s["recent_min_wr"]:
            return f"Выиграно {st['recent_wr'] * 100:.0f}% из последних {st['recent_n']} копий", st
        if share > 0 and st["pnl"] <= -share * s["max_drawdown_pct"] / 100:
            return f"Убыток копий ${-st['pnl']:,.2f} — {(-st['pnl'] / share) * 100:.0f}% доли игрока", st
    cand = scout.candidate(db, player["wallet"])
    last_bet = packs.latest(db, player["wallet"])
    last = max(x for x in (st["last_copy"], last_bet, player["active_since"]) if x)
    if now - last >= s["inactive_days"] * DAY:
        return f"Нет новых ставок {int((now - last) / DAY)} дн.", st
    if cand and cand["metrics"] and cand["profiled"] and cand["profiled"] > player["active_since"]:
        _, verdict = _verdict(db, player["wallet"], s, relaxed=True)
        if verdict and not verdict["passed"]:
            # replaced only when someone can take the place (1.10.0): after a change of the selection rules or with
            # low activity an empty seat is worse than the player; losses, a losing streak and silence stay hard rules
            return "Больше не проходит отбор: " + ", ".join(verdict["failed"]).lower(), {**st, "soft": True}
    return None, st


# ---------------------------------------------------------------- roster moves

def _swaps_today(db, uid):
    return db.execute("SELECT COUNT(*) FROM ap_log WHERE user_id=? AND kind IN ('replace','rotate') AND at>?",
                      (uid, time.time() - DAY)).fetchone()[0]


def _start_copy(db, uid, aid, wallet):
    ts, keys = copytrade._latest_cursor(wallet)
    with store.tx(db):
        cur = db.execute("""INSERT INTO copy_trades(account_id, leader, nickname, sizing, amount, notify, cursor_ts, cursor_keys,
                            created, autopilot, mode) VALUES(?,?,?,?,?,0,?,?,?,1,'normal')""",
                         (aid, wallet, _who(db, wallet), "fixed", 1.1, ts, json.dumps(keys), time.time()))
    return cur.lastrowid


def _stop_copy(db, player):
    if player.get("copy_trade_id"):
        db.execute("UPDATE copy_trades SET mode='exit' WHERE id=? AND mode='normal'", (player["copy_trade_id"],))


def _decision_context(db, uid, wallet, s):
    cand, verdict = _verdict(db, wallet, s)
    raw = (cand or {}).get("metrics") or {}
    view = scout.metric_view(raw, s) if raw else {}
    return {"settings": s, "profiled": (cand or {}).get("profiled"), "kind": (cand or {}).get("kind"),
            "analysis": view.get("analysis"), "verdict": verdict,
            "metrics": {k: view.get(k) for k in ("n", "wr", "roi", "skill", "top_share", "slip")}}


def _promote(db, uid, aid, wallet, kind, text, early=False):
    ctid = _start_copy(db, uid, aid, wallet)
    now = time.time()
    db.execute("""INSERT INTO ap_players(user_id, wallet, state, since, active_since, early, copy_trade_id, reason)
                  VALUES(?,?,'active',?,?,?,?, '') ON CONFLICT(user_id, wallet) DO UPDATE SET state='active', active_since=?,
                  early=?, copy_trade_id=?, reason=''""",
               (uid, wallet, now, now, int(early), ctid, now, int(early), ctid))
    log(db, uid, kind, wallet, text)
    store.kv_set(db, f"ap:{uid}:trial:{ctid}", "1")
    policy.record_decision(db, uid, "promote", text, {"early": early, **_decision_context(db, uid, wallet, settings(db, uid))},
                           wallet=wallet, copy_trade_id=ctid, now=now)


def _retire(db, uid, player, kind, reason, s, cooldown=True):
    _stop_copy(db, player)
    until = time.time() + (s["cooldown_days"] * DAY if cooldown else 0)
    db.execute("UPDATE ap_players SET state='retired', reason=?, until=?, pinned=0, frozen=0 WHERE user_id=? AND wallet=?",
               (reason, until, uid, player["wallet"]))
    verb = {"replace": "заменён", "rotate": "выведен из состава", "fail": "не прошёл испытание", "retire": "выбыл"}.get(kind, "выбыл")
    log(db, uid, kind, player["wallet"], f"{_who(db, player['wallet'])} {verb}: {reason[:1].lower() + reason[1:]}")
    policy.record_decision(db, uid, kind, reason,
                           {"risk": policy.load(db, _player_key(uid, player["wallet"])),
                            "copies_lifetime": copy_stats(db, uid, player["wallet"]),
                            **_decision_context(db, uid, player["wallet"], s)},
                           wallet=player["wallet"], copy_trade_id=player.get("copy_trade_id"), now=time.time())


def _players(db, uid, state=None):
    sql, params = "SELECT * FROM ap_players WHERE user_id=?", [uid]
    if state:
        sql += " AND state=?"
        params.append(state)
    return store.rows(db.execute(sql, params))


def _pool(db, uid, s):
    """Passing candidates that are not in this user's roster in any state."""
    taken = {r["wallet"] for r in _players(db, uid)}
    return [c for c in scout.candidates(db, s) if c["passed"] and c["wallet"] not in taken]


def _sync_waiting(db, aid):
    """Journal rows still "waiting" whose order is over (it may have filled before the row was written)."""
    for order in store.rows(db.execute("""SELECT o.* FROM orders o JOIN copy_events e ON e.order_id=o.id
                                          WHERE o.account_id=? AND e.status='waiting' AND o.status!='open'""", (aid,))):
        _on_order(db, order, "sync", 0.0, 0.0)


def _finish_exits(db, uid, aid):
    """Exit-only copies with nothing left to sell are finished."""
    for ct in store.rows(db.execute("SELECT id FROM copy_trades WHERE account_id=? AND autopilot=1 AND mode='exit'", (aid,))):
        if not db.execute("SELECT 1 FROM ap_bets WHERE user_id=? AND copy_trade_id=? AND status='open'", (uid, ct["id"])).fetchone():
            db.execute("UPDATE copy_trades SET mode='done', paused=1 WHERE id=?", (ct["id"],))


def review(db, uid, now=None):
    """One autopilot cycle for a user: probation, problems, replacements, refills."""
    now = now or time.time()
    s = settings(db, uid)
    aid = account_id(db, uid)
    if not aid:
        return
    sync_bets(db, uid)
    portfolio_risk = check_risk(db, uid, now)
    for p in _players(db, uid, "retired"):
        if p["until"] and p["until"] < now:
            db.execute("DELETE FROM ap_players WHERE user_id=? AND wallet=?", (uid, p["wallet"]))
    if not s["enabled"]:
        _finish_exits(db, uid, aid)
        store.kv_set(db, f"ap:{uid}:reviewed", str(now))
        return
    eq = _equity(db, aid)
    share = player_share(db, uid, s, eq["total"])
    swaps_left = s["max_swaps_per_day"] - _swaps_today(db, uid)
    vacancies = 0

    # 1. active players that fall behind
    takers = None
    for p in sorted(_players(db, uid, "active"), key=lambda r: r["active_since"] or 0):
        if s["retention_mode"] == "profit":
            pr = policy.load(db, _player_key(uid, p["wallet"])) or {}
            reason = portfolio_risk.get("reason") or pr.get("reason") or ""
            db.execute("UPDATE ap_players SET checked=?, reason=? WHERE user_id=? AND wallet=?", (now, reason, uid, p["wallet"]))
            continue
        problem, st = _active_problem(db, uid, p, s, share, now)
        # a player who no longer passes keeps the seat until someone can take it, but their buys are no longer
        # copied (1.13.0: 7 such players lost $35 in a day, the ones who passed $2); a pinned player is the user's call
        frozen = int(bool(problem and st.get("soft")) and not p["pinned"])
        db.execute("UPDATE ap_players SET checked=?, reason=?, frozen=? WHERE user_id=? AND wallet=?",
                   (now, problem or "", frozen, uid, p["wallet"]))
        if problem and st.get("soft"):
            if takers is None:     # bench players who may enter the roster now
                prs = [_probation(db, b, s, now) for b in _players(db, uid, "bench")]
                takers = sum(1 for pr in prs if pr["ready"] or (s["allow_early"] and pr["early_ok"]))
            if takers <= 0:
                continue           # nobody to take the place: an inactive player is better than an empty seat
            takers -= 1
        if problem and not p["pinned"] and swaps_left > 0:
            _retire(db, uid, p, "replace", problem, s)
            notify.add(db, uid, "autopilot", "Автопилот заменил игрока", f"{_who(db, p['wallet'])}: {problem}", "/autopilot?tab=log")
            swaps_left -= 1
            vacancies += 1

    # 2. bench probation
    probation = {}
    for p in _players(db, uid, "bench"):
        pr = _probation(db, p, s, now)
        probation[p["wallet"]] = pr
        db.execute("UPDATE ap_players SET shadow=?, checked=? WHERE user_id=? AND wallet=?",
                   (json.dumps({k: v for k, v in pr.items() if k != "fail"}), now, uid, p["wallet"]))
        if pr["fail"] and not p["pinned"]:
            _retire(db, uid, p, "fail", pr["fail"], s)
            probation.pop(p["wallet"])
        elif pr["ready"] and not json.loads(p["shadow"] or "{}").get("ready"):
            log(db, uid, "pass", p["wallet"], f"{_who(db, p['wallet'])} прошёл испытание и готов войти в состав")

    def bench_by_score(only_ready):
        out = []
        for p in _players(db, uid, "bench"):
            pr = probation.get(p["wallet"])
            if not pr or not (pr["ready"] or (not only_ready and pr["early_ok"])):
                continue
            cand = scout.candidate(db, p["wallet"])
            _, verdict = _verdict(db, p["wallet"], s)
            out.append((verdict["score"] if verdict else 0, p, pr))
        return sorted(out, key=lambda x: -x[0])

    if s["retention_mode"] == "profit" and swaps_left > 0 and not portfolio_risk["buy_paused"]:
        ready = bench_by_score(only_ready=True)
        for p in _players(db, uid, "active"):
            if not ready or swaps_left <= 0:
                break
            if p["pinned"]:
                continue
            risk = policy.load(db, _player_key(uid, p["wallet"])) or {}
            st = copy_stats(db, uid, p["wallet"])
            # One unresolved quote move can pause exposure, but it cannot force a replacement.
            # Require several independent finished events and a fully tested successor.
            financial_pause = risk.get("pause_latched") and not risk.get("data_paused") and st["completed_events"] >= 3
            cand = scout.candidate(db, p["wallet"])
            latest = max(x for x in (packs.latest(db, p["wallet"]), st["last_copy"], p["active_since"]) if x)
            inactive = (cand and cand.get("profiled") and cand["profiled"] >= now - scout.ROSTER_TTL
                        and now - latest >= s["inactive_days"] * DAY
                        and now - p["active_since"] >= s["min_tenure_days"] * DAY
                        and st["open"] == 0 and _open_cost(db, uid, wallet=p["wallet"]) <= EPS)
            if not financial_pause and not inactive:
                continue
            reason = risk.get("reason") if financial_pause else "Нет новых ставок; место передано прошедшему испытание игроку"
            _retire(db, uid, p, "replace", reason, s)
            _, successor, _ = ready.pop(0)
            _promote(db, uid, aid, successor["wallet"], "promote",
                     f"{_who(db, successor['wallet'])} вошёл в состав вместо {_who(db, p['wallet'])} после испытания")
            probation.pop(successor["wallet"], None)
            swaps_left -= 1

    # 3. fill free places
    active = _players(db, uid, "active")
    if len(active) > s["active_count"]:
        extra = sorted([p for p in active if not p["pinned"]],
                       key=lambda p: (_verdict(db, p["wallet"], s)[1] or {}).get("score", 0))[:len(active) - s["active_count"]]
        for p in extra:
            _retire(db, uid, p, "retire", "Размер состава уменьшен", s, cooldown=False)
        active = _players(db, uid, "active")
    free = s["active_count"] - len(active)
    # Until the roster has been full once, places go straight to players who pass selection:
    # suitable players are rare and are found gradually while the pool is being checked.
    filled_at = store.kv_get(db, f"ap:{uid}:bootstrapped", "")
    first_time = not filled_at or (filled_at.isdigit() and int(filled_at) < s["active_count"])
    if free > 0 and first_time and s["bootstrap"]:
        picks = _pool(db, uid, s)[:free]
        for c in picks:
            _promote(db, uid, aid, c["wallet"], "bootstrap",
                     f"{c['name'] or c['wallet'][:10]} — в стартовом составе по истории (балл {c['score']:.0f})")
        free -= len(picks)
    if free > 0:
        ready = bench_by_score(only_ready=True)
        if len(ready) < free and s["allow_early"]:
            ready += [x for x in bench_by_score(only_ready=False) if x[1]["wallet"] not in {r[1]["wallet"] for r in ready}]
        for sc, p, pr in ready[:free]:
            early = not pr["ready"]
            _promote(db, uid, aid, p["wallet"], "promote",
                     f"{_who(db, p['wallet'])} вошёл в состав" + (" досрочно: готовых на скамейке не было" if early else
                                                                  f" после испытания ({pr['shadow']['new']} ставок за {pr['days']:.0f} дн.)"),
                     early=early)

    # 4. rotation: a clearly stronger ready player replaces the weakest settled one
    if s["rotation"] and swaps_left > 0:
        ready = bench_by_score(only_ready=True)
        settled = []
        for p in _players(db, uid, "active"):
            if p["pinned"] or now - (p["active_since"] or now) < s["min_tenure_days"] * DAY:
                continue
            if s["retention_mode"] == "profit":
                life = copy_stats(db, uid, p["wallet"])
                risk = policy.load(db, _player_key(uid, p["wallet"])) or {}
                if life["pnl"] > 0 and not risk.get("pause_latched"):
                    continue  # a higher historical score alone cannot replace a profitable live copier
            _, verdict = _verdict(db, p["wallet"], s)
            settled.append((verdict["score"] if verdict else 0, p))
        settled.sort(key=lambda x: x[0])
        if ready and settled and ready[0][0] >= settled[0][0] + s["rotation_margin"]:
            weak_score, weak = settled[0]
            best_score, best, _ = ready[0]
            _retire(db, uid, weak, "rotate", f"Ротация: на скамейке игрок сильнее на {best_score - weak_score:.0f} баллов", s, cooldown=False)
            _promote(db, uid, aid, best["wallet"], "promote", f"{_who(db, best['wallet'])} вошёл в состав вместо {_who(db, weak['wallet'])}")
            notify.add(db, uid, "autopilot", "Автопилот усилил состав",
                       f"{_who(db, best['wallet'])} вместо {_who(db, weak['wallet'])}", "/autopilot?tab=log")

    # 5. keep the bench full
    bench = _players(db, uid, "bench")
    need = s["bench_size"] - len(bench)
    if need > 0:
        for c in _pool(db, uid, s)[:need]:
            db.execute("INSERT INTO ap_players(user_id, wallet, state, since, bench_since) VALUES(?,?,'bench',?,?)",
                       (uid, c["wallet"], now, now))
            log(db, uid, "bench", c["wallet"], f"{c['name'] or c['wallet'][:10]} на скамейке: начато испытание (балл {c['score']:.0f})")
    _finish_exits(db, uid, aid)
    _sync_waiting(db, aid)
    check_risk(db, uid, now)
    if len(_players(db, uid, "active")) >= s["active_count"]:
        # the size it was full at: a bigger roster later fills its new places the same way (until 1.10.0 a flag,
        # and places added after the first full roster waited a week or two for the bench)
        store.kv_set(db, f"ap:{uid}:bootstrapped", str(s["active_count"]))
    store.kv_set(db, f"ap:{uid}:reviewed", str(now))
    store.kv_set(db, f"ap:{uid}:review_now", "")


# ---------------------------------------------------------------- manual actions

def action(db, uid, wallet, what):
    wallet = pm.address(wallet).lower()
    s = settings(db, uid)
    p = store.one(db.execute("SELECT * FROM ap_players WHERE user_id=? AND wallet=?", (uid, wallet)))
    who = _who(db, wallet)
    if what == "bench":
        scout.add_wallet(db, wallet)
        store.kv_set(db, "scout:wanted", "1")
        if p and p["state"] in ("active", "bench"):
            raise ValueError("Игрок уже в автопилоте")
        now = time.time()
        db.execute("""INSERT INTO ap_players(user_id, wallet, state, since, bench_since, manual) VALUES(?,?,'bench',?,?,1)
                      ON CONFLICT(user_id, wallet) DO UPDATE SET state='bench', bench_since=?, manual=1, reason='', until=NULL""",
                   (uid, wallet, now, now, now))
        log(db, uid, "manual", wallet, f"{who} добавлен на скамейку вручную")
    elif not p:
        raise LookupError("Игрока нет в автопилоте")
    elif what in ("pin", "unpin"):
        db.execute("UPDATE ap_players SET pinned=? WHERE user_id=? AND wallet=?", (int(what == "pin"), uid, wallet))
        log(db, uid, what, wallet, f"{who} {'закреплён: автопилот не будет его менять' if what == 'pin' else 'откреплён'}")
    elif what == "replace":
        if p["state"] != "active":
            raise ValueError("Заменить можно только игрока из состава")
        _retire(db, uid, p, "retire", "Заменён вручную", s)
    elif what == "promote":
        if p["state"] != "bench":
            raise ValueError("В состав переводится игрок со скамейки")
        active = len(_players(db, uid, "active"))
        if active >= s["active_count"]:
            raise ValueError("Состав заполнен: сначала замените кого-то или увеличьте размер состава")
        aid = ensure_account(db, uid)
        _promote(db, uid, aid, wallet, "promote", f"{who} переведён в состав вручную", early=True)
    elif what == "ban":
        if p["state"] == "active":
            _stop_copy(db, p)
        db.execute("UPDATE ap_players SET state='banned', pinned=0, reason='Исключён вручную', until=NULL WHERE user_id=? AND wallet=?",
                   (uid, wallet))
        log(db, uid, "ban", wallet, f"{who} исключён: автопилот больше не будет его выбирать")
    elif what == "restore":
        # 1.31: an excluded or retired player is put back by hand: straight into the roster when a place is free,
        # otherwise onto the bench, where the usual trial decides. Money limits and the player's risk state stay as they are.
        if p["state"] not in ("banned", "retired"):
            raise ValueError("Вернуть можно исключённого или выбывшего игрока")
        db.execute("UPDATE ap_players SET until=NULL, pinned=0, frozen=0, manual=1 WHERE user_id=? AND wallet=?", (uid, wallet))
        if len(_players(db, uid, "active")) < s["active_count"]:
            aid = ensure_account(db, uid)
            _promote(db, uid, aid, wallet, "promote", f"{who} возвращён в состав вручную", early=True)
        else:
            now = time.time()
            db.execute("UPDATE ap_players SET state='bench', bench_since=?, shadow=NULL, reason='' WHERE user_id=? AND wallet=?",
                       (now, uid, wallet))
            log(db, uid, "manual", wallet, f"{who} возвращён на скамейку: состав заполнен, войдёт после испытания")
    elif what == "remove" and p["state"] == "bench":
        # until 1.10.0 the row was deleted and the next review put the same player back on the bench at once
        days = max(MANUAL_REMOVE_DAYS, s["cooldown_days"])
        db.execute("UPDATE ap_players SET state='retired', pinned=0, reason=?, until=? WHERE user_id=? AND wallet=?",
                   ("Убран со скамейки вручную", time.time() + days * DAY, uid, wallet))
        log(db, uid, "retire", wallet, f"{who} убран со скамейки вручную: автопилот не вернёт его {days} дн.")
    elif what in ("unban", "remove"):
        if p["state"] == "active":
            raise ValueError("Игрок в составе: сначала замените его")
        db.execute("DELETE FROM ap_players WHERE user_id=? AND wallet=?", (uid, wallet))
        log(db, uid, "unban" if what == "unban" else "retire", wallet,
            f"{who} {'снова может быть выбран' if what == 'unban' else 'снова может быть выбран автопилотом'}")
    else:
        raise ValueError("Неизвестное действие")
    store.kv_set(db, f"ap:{uid}:review_now", "1")
    return player(db, uid, wallet)


# ---------------------------------------------------------------- views

def _card(db, uid, p, s, share, now):
    cand = scout.candidate(db, p["wallet"])
    raw = (cand or {}).get("metrics") or {}
    verdict = scout.judge(raw, cand["kind"], s, _cut(db, settings=s), _cat_cut(db, settings=s)) if scout.current(raw) else None
    m = scout.metric_view(raw, s) if raw and hasattr(scout, "metric_view") else raw
    card = {"wallet": p["wallet"], "name": (cand or {}).get("name") or "", "image": (cand or {}).get("image") or "",
            "state": p["state"], "pinned": bool(p["pinned"]), "manual": bool(p["manual"]), "early": bool(p["early"]),
            "frozen": bool(p.get("frozen")),
            "since": p["since"], "bench_since": p["bench_since"], "active_since": p["active_since"], "reason": p["reason"],
            "until": p["until"], "kind": (cand or {}).get("kind"), "kind_label": scout.TYPES.get((cand or {}).get("kind"), "Считается"),
            "profiled": (cand or {}).get("profiled"),
            "profile": {**{k: m.get(k) for k in ("n", "wr", "lb", "roi", "edge", "avg_entry", "new_14d", "slip_measured",
                                                  "recent_wr", "slip_live", "slip_live_n")},
                        "skill": m.get("skill")} if m else None,
            "score": verdict["score"] if verdict else None, "passed": verdict["passed"] if verdict else None,
            "failed": verdict["failed"] if verdict else [], "recounting": bool(raw) and not scout.current(raw),
            "analysis": m.get("analysis"), "risk": policy.load(db, _player_key(uid, p["wallet"]))}
    if p["state"] in ("active", "retired"):
        st = copy_stats(db, uid, p["wallet"])
        card["copies"] = st
        card["copies_lifetime"] = st
        card["copies_episode"] = copy_stats(db, uid, p["wallet"], copy_trade_id=p["copy_trade_id"]) if p["copy_trade_id"] else None
        card["history_quality"] = st["history_quality"]
        card["share"] = share
        card["used"] = st["open_cost"]
        warn = []
        if s["retention_mode"] == "legacy" and st["streak"] <= -2:
            warn.append(f"{-st['streak']} проигрыша подряд")
        if p["reason"] and p["state"] == "active":
            warn.append(p["reason"] + (" — игрок закреплён" if p["pinned"] else ""))
        card["warnings"] = warn
    if p["state"] == "bench":
        card["probation"] = json.loads(p["shadow"]) if p["shadow"] else None
    return card


def overview(db, uid):
    s = settings(db, uid)
    aid = account_id(db, uid)
    now = time.time()
    acc = trading.summary(db, uid, aid) if aid else None
    share = player_share(db, uid, s, acc["total"]) if acc else 0
    players = _players(db, uid)
    cards = {k: [] for k in ("active", "bench", "retired", "banned")}
    for p in players:
        cards[p["state"]].append(_card(db, uid, p, s, share, now))
    cards["active"].sort(key=lambda c: -(c["score"] or 0))
    cards["bench"].sort(key=lambda c: (not (c.get("probation") or {}).get("ready"), -(c["score"] or 0)))
    cards["retired"].sort(key=lambda c: -(c["until"] or 0))
    bets = store.rows(db.execute("SELECT status, pnl, cost FROM ap_bets WHERE user_id=?", (uid,)))
    closed = [b for b in bets if b["status"] == "closed" and abs(b["pnl"] or 0) > 0.002 * max(b["cost"], 1)]
    wins = sum(1 for b in closed if b["pnl"] > 0)
    expected = [c["profile"]["wr"] for c in cards["active"] if c.get("profile") and c["profile"].get("wr") is not None]
    returns = [expected_return(c["profile"]) for c in cards["active"] if c.get("profile")]
    returns = [r for r in returns if r is not None]
    return {"settings": s, "defaults": SETTINGS, "enabled": s["enabled"], "account": acc, "share": share,
            "risk": risk_snapshot(db, uid),
            "selections": scout.SELECTIONS, "payout_price": scout.payout_price(s["min_payout"]),
            "stats": {"closed": len(closed), "wins": wins, "wr": wins / len(closed) if closed else None,
                      "realized": sum(b["pnl"] or 0 for b in closed),
                      "open": sum(1 for b in bets if b["status"] == "open"),
                      "waiting": db.execute("SELECT COUNT(*) FROM orders WHERE account_id=? AND status='open' AND side='buy'",
                                            (aid,)).fetchone()[0] if aid else 0,
                      "expected_wr": sum(expected) / len(expected) if expected else None,
                      "expected_roi": roster_return(returns)},
            "players": cards, "swaps_today": _swaps_today(db, uid),
            "reviewed": float(store.kv_get(db, f"ap:{uid}:reviewed", "0") or 0) or None, "scout": scout.status(db)}


def expected_return(profile):
    """What a copy of this player is expected to earn per $1, after the price paid, slippage and fees: the skill
    edge, shrunk towards zero by how little history there is. Without enough history for that: the average copy
    return, shrunk the same way. Until 1.10.0 the page showed only the historical win rate (79% on 24.11.2026),
    which mostly reflects how expensive the bought outcomes were."""
    sk = profile.get("skill")
    if sk:
        edge = sk["edge"]
    elif profile.get("roi") is None or not profile.get("n"):
        return None
    else:
        edge = profile["roi"] * profile["n"] / (profile["n"] + scout.K_SHRINK)
    # one player counts at most EXPECTED_CAP: a buyer of long shots averages +135% on a few big wins (24.11.2026:
    # entries at $0.06), which says little about the next copies
    return min(edge, EXPECTED_CAP)


def roster_return(returns):
    """The roster's expected return per copy: the median player (until 1.12.0 the mean, 21% on 25.11.2026,
    pulled up by one long-shot buyer; the median was 14%)."""
    vals = sorted(r for r in returns if r is not None)
    if not vals:
        return None
    mid = len(vals) // 2
    return vals[mid] if len(vals) % 2 else (vals[mid - 1] + vals[mid]) / 2


def player(db, uid, wallet):
    wallet = pm.address(wallet).lower()
    s = settings(db, uid)
    cand = scout.candidate(db, wallet)
    p = store.one(db.execute("SELECT * FROM ap_players WHERE user_id=? AND wallet=?", (uid, wallet)))
    aid = account_id(db, uid)
    share = player_share(db, uid, s, trading.equity(db, aid)["total"]) if aid else 0
    out = {"wallet": wallet, "in_roster": bool(p), "card": _card(db, uid, p, s, share, time.time()) if p else None,
           "name": (cand or {}).get("name") or "", "image": (cand or {}).get("image") or "", "profiled": (cand or {}).get("profiled"),
           "kind": (cand or {}).get("kind"), "kind_label": scout.TYPES.get((cand or {}).get("kind"), ""),
           "facts": (cand or {}).get("facts"), "sources": (cand or {}).get("sources") or [], "metrics": None, "verdict": None}
    if cand and cand["metrics"]:
        out["metrics"] = scout.metric_view(cand["metrics"], s) if hasattr(scout, "metric_view") else cand["metrics"]
        out["metric_windows"] = cand["metrics"].get("windows", {})
        out["analysis"] = out["metrics"].get("analysis")
        out["verdict"] = scout.judge(cand["metrics"], cand["kind"], s, _cut(db, settings=s), _cat_cut(db, settings=s)) if scout.current(cand["metrics"]) else None
        out["categories"] = category_table(cand["metrics"], s, db)
    keys = ("title", "outcome", "event_slug", "entry", "exit", "state", "mark", "opened", "closed", "size")
    recent = [{k: b[k] for k in keys} for b in sorted(scout.stored_bets(db, wallet), key=lambda b: -b["opened"])[:25]]
    for b in recent:
        b["exit"] = scout.settled(b["exit"])  # bets stored before 1.4.4 keep the rounding noise: 0.99990 is a payout of $1
    out["recent_bets"] = recent
    out["copies"] = _copies(db, uid, wallet)[-50:][::-1] if p else []
    return out


def bets(db, uid, status="", wallet=""):
    sql, params = "SELECT b.*, s.name AS player FROM ap_bets b LEFT JOIN scout_wallets s ON s.wallet=b.wallet WHERE b.user_id=?", [uid]
    if status in ("open", "closed"):
        sql += " AND b.status=?"
        params.append(status)
    if wallet:
        sql += " AND b.wallet=?"
        params.append(wallet.lower())
    rows = store.rows(db.execute(sql + " ORDER BY b.opened DESC LIMIT 300", params))
    aid = account_id(db, uid)
    for r in rows:
        pos = db.execute("SELECT last_price, status FROM positions WHERE account_id=? AND token_id=?", (aid, r["token_id"])).fetchone()
        r["price"] = pos[0] if pos else None
        r["entry"] = r["cost"] / r["bought"] if r["bought"] else None
        r["value"] = r["shares"] * r["price"] if r["status"] == "open" and r["price"] is not None else None
        r["resolved"] = r["status"] == "closed" and bool(pos) and pos[1] == "redeemed"
        r["result"] = bet_result(r)
    return rows


# ---------------------------------------------------------------- overview (1.34)

SUMMARY_PERIODS = (("all", None), ("30d", 30), ("7d", 7), ("1d", 1))
TRANSFER_KINDS = ("deposit", "withdraw", "transfer_in", "transfer_out")
SERIES_POINTS = 240
SOON = DAY  # a bet whose market ends within a day is shown as «сегодня»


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
                       AND a.id IS NOT (SELECT CAST(value AS INTEGER) FROM kv WHERE key='ap:' || a.user_id || ':account') LIMIT 1"""),
        "autopilot": bool(settings(db, uid)["enabled"]),
    }


def result_since(db, uid, since, now=None):
    """Change of the autopilot's result (transfers excluded) from `since` to now, or None without an autopilot (1.36)."""
    aid = account_id(db, uid)
    if not aid or not since:
        return None
    series = result_series(db, aid, now or time.time())
    return round(series[-1][1] - _value_at(series, since)[1], 2)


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
    aid = account_id(db, uid)
    if not aid:
        return None
    series = result_series(db, aid, now)
    profit, equity_now = series[-1][1], series[-1][2]
    copies = store.rows(db.execute("SELECT status, pnl, cost, closed FROM ap_bets WHERE user_id=?", (uid,)))
    closed = [b for b in copies if b["status"] == "closed" and abs(b["pnl"] or 0) > 0.002 * max(b["cost"], 1)]
    net_in = db.execute(f"""SELECT COALESCE(SUM(amount),0) FROM ledger WHERE account_id=? AND kind IN ({",".join("?" * len(TRANSFER_KINDS))})""",
                        (aid, *TRANSFER_KINDS)).fetchone()[0]
    periods = {}
    for key, days in SUMMARY_PERIODS:
        since = now - days * DAY if days else 0
        start = _value_at(series, since) if days else (series[0][0], 0.0, net_in)
        total = profit - start[1]
        base = start[2] if days else net_in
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
    today = int(now // DAY) * DAY
    daily = []
    for d in range(29, -1, -1):
        a, b = today - d * DAY, today - d * DAY + DAY
        if a + DAY < series[0][0]:
            continue
        daily.append([a, round(_value_at(series, min(b, now))[1] - _value_at(series, a)[1], 2)])
    bets_open = bets(db, uid, "open")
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
        if r["end"] and now <= r["end"] <= now + SOON:
            attention.append({"kind": "soon", "title": r["title"], "event_slug": r["event_slug"], "payout": r["shares"], "end": r["end"]})
    bets_open.sort(key=lambda r: (r["end"] is None, r["end"] or 0, -(r["value"] or 0)))
    return {"profit": profit, "equity": equity_now, "periods": periods, "curve": curve, "daily": daily,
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
    raw = store.kv_get(db, f"ap:{uid}:backtest", "")
    return json.loads(raw) if raw else None


def run_backtest(db, uid):
    s = settings(db, uid)
    res = scout.backtest(db, s, s["active_count"])
    store.kv_set(db, f"ap:{uid}:backtest", json.dumps(res))
    store.kv_set(db, f"ap:{uid}:backtest_req", "")
    return res


def users(db):
    """Users who have an autopilot account."""
    blocked = {r[0] for r in db.execute("SELECT id FROM users WHERE blocked=1")}
    return [uid for uid in (int(r[0].split(":")[1]) for r in db.execute("SELECT key FROM kv WHERE key LIKE 'ap:%:account'"))
            if uid not in blocked]  # a blocked person's autopilot waits until they are unblocked


def is_autopilot_account(db, aid):
    return db.execute("SELECT 1 FROM kv WHERE key LIKE 'ap:%:account' AND value=?", (str(aid),)).fetchone() is not None


def day_start():
    now = datetime.now(timezone.utc)
    return datetime(now.year, now.month, now.day, tzinfo=timezone.utc).timestamp()
