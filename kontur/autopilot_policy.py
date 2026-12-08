"""Cash-flow-neutral portfolio protection and profit-based player retention.

The functions only consume observations available now. A new observation may change a state;
re-reading it never advances a countdown. Peaks start when policy v2 begins observing, not at
an invented historical maximum. Persistent states live in kv; decisions are an append-only audit.
"""

import hashlib
import json

from . import db as store
from . import state as _state

VERSION = 2
EPS = 1e-6
STATES = ("normal", "watch", "reduced", "paused")


def fingerprint(value):
    raw = json.dumps(value, sort_keys=True, separators=(",", ":"), allow_nan=False)
    return hashlib.sha256(raw.encode()).hexdigest()[:24]


def load(db, key):
    """key: ("portfolio", uid) or ("player", uid, wallet) — see autopilot._portfolio_key / _player_key."""
    return _state.risk_load(db, key)


def save(db, key, state):
    _state.risk_save(db, key, state)


def record_decision(db, uid, kind, reason, snapshot, *, wallet="", copy_trade_id=None, now):
    db.execute("""INSERT INTO ap_decisions(user_id,wallet,copy_trade_id,at,kind,policy_version,reason,snapshot)
                  VALUES(?,?,?,?,?,?,?,?)""",
               (uid, wallet, copy_trade_id, now, kind, VERSION, reason,
                json.dumps(snapshot, separators=(",", ":"), allow_nan=False)))


def portfolio(previous, *, equity, net_flows, limit_pct, now, reset=False, valuation_complete=True, fully_valued=None):
    """Drawdown of dollars adjusted for deposits/withdrawals since monitoring began.

    A deposit changes equity and net_flows equally, so it neither hides a loss nor releases a
    latched pause. The denominator is the observed adjusted high-water mark, not today's balance.

    1.49: `valuation_complete` means «enough of the money has a fresh price to judge» (a few small positions without
    a quote no longer pause every buy); `fully_valued` — every position has one. The first baseline and a new peak
    still need a full fresh valuation, so a stale mark never invents a high-water mark.
    """
    full = valuation_complete if fully_valued is None else (fully_valued and valuation_complete)
    old = None if reset else previous
    if not old or not old.get("initialized", True) or (
        old.get("baseline_equity", 0) <= EPS and equity > EPS and not old.get("drawdown_latched") and full
    ):
        observed = equity if full else 0.0
        old = {"baseline_equity": observed, "initial_net_flows": net_flows, "high_water": observed,
               "started": now if full else None, "state": "normal", "buy_paused": False,
               "initialized": full}
    if not old.get("initialized", True):
        valuation_complete = False  # no baseline yet: nothing to measure a drawdown against
    adjusted = equity - (net_flows - old["initial_net_flows"])
    peak = max(old["high_water"], adjusted) if full else old["high_water"]
    drawdown = max(0.0, (peak - adjusted) / peak * 100) if peak > EPS else 0.0
    if not valuation_complete:
        drawdown = old.get("drawdown_pct", 0.0)
    latched = bool(old.get("drawdown_latched", old.get("buy_paused") and not old.get("data_paused"))) or (
        valuation_complete and peak > EPS and drawdown + EPS >= limit_pct)
    paused = latched or not valuation_complete
    reason = (old.get("reason") if old.get("drawdown_latched") else None) or (
        f"Просадка автопилота {drawdown:.1f}% достигла лимита {limit_pct:g}%: новые покупки остановлены"
        if latched else "Нет свежей оценки всех открытых позиций: новые покупки ждут котировки" if not valuation_complete else "")
    evidence = fingerprint([round(equity, 6), round(net_flows, 6), limit_pct, paused, valuation_complete, full])
    return {**old, "version": VERSION, "state": "paused" if paused else "normal", "buy_paused": paused,
            "reason": reason, "equity": equity, "adjusted_equity": adjusted, "high_water": peak,
            "definition": "Просадка от наблюдаемого максимума капитала за вычетом чистых пополнений после начала наблюдения",
            "net_flows": net_flows, "drawdown_pct": round(drawdown, 4), "limit_pct": limit_pct,
            "drawdown_latched": latched, "data_paused": not valuation_complete, "valuation_complete": valuation_complete, "fully_valued": full,
            "evidence": evidence, "updated": old.get("updated", now) if old.get("evidence") == evidence else now}


def player(previous, *, lifetime, episode, baseline, copy_trade_id, settings, now,
           concentration=False, history_problem="", history_pending=False, reset=False):
    """Profit protection uses lifetime economics; episode evidence controls the trial allocation.

    Soft deterioration first reduces new exposure. The final giveback/loss boundary pauses buys
    immediately, regardless of how many positions closed, whether the player is pinned, or swaps.
    Recovery to normal requires new completed-event evidence; a paused state requires explicit reset.
    """
    old = None if reset else previous
    base = (old or {}).get("baseline") or max(0.0, baseline)
    lifetime_pnl = float(lifetime.get("pnl") or 0.0)
    anchor = lifetime_pnl if reset else float((old or {}).get("pnl_anchor") or 0.0)
    pnl = lifetime_pnl - anchor
    valued = lifetime.get("valuation_complete", True)
    full = valued and lifetime.get("fully_valued", True)
    peak = max(float((old or {}).get("profit_peak") or 0.0), pnl if full else 0.0, 0.0)
    activation = max(settings["profit_floor_usd"], base * settings["profit_activation_pct"] / 100)
    protected = peak >= activation and peak > EPS
    giveback = max(0.0, (peak - pnl) / peak * 100) if peak > EPS else 0.0
    giveback_ratio = giveback / settings["profit_giveback_pct"] if protected else 0.0
    loss_limit = base * settings["max_drawdown_pct"] / 100
    loss_ratio = max(0.0, -pnl) / loss_limit if loss_limit > EPS else 0.0
    severity = max(giveback_ratio, loss_ratio)
    target = "paused" if severity + EPS >= 1 else "reduced" if severity >= 2 / 3 else "watch" if severity >= 1 / 3 else "normal"
    reason = ""
    if protected and giveback_ratio >= loss_ratio and giveback_ratio >= 1 / 3:
        reason = f"Возврат {giveback:.1f}% накопленной прибыли (предел {settings['profit_giveback_pct']:g}%)"
    elif loss_ratio >= 1 / 3:
        reason = f"Убыток копий ${-pnl:,.2f} относительно базовой доли ${base:,.2f}"
    if concentration and STATES.index(target) < STATES.index("reduced"):
        target, reason = "reduced", "Результат зависит от отдельных крупных выигрышей: новые вложения уменьшены"
    elif history_problem and target == "normal":
        target, reason = "watch", history_problem
    data_pause = not valued or history_pending
    old_state = (old or {}).get("financial_state", "normal" if (old or {}).get("data_paused") else (old or {}).get("state", "normal"))
    old_reason = (old or {}).get("financial_reason", (old or {}).get("reason", ""))
    if not valued:
        target, reason = old_state, old_reason
    latched = bool((old or {}).get("pause_latched", old_state == "paused")) or (target == "paused" and valued)
    if latched:
        target = "paused"
        if (old or {}).get("pause_latched"):
            reason = old_reason or reason
    # A tiny price bounce must not repeatedly restore full size. Require new resolved events and
    # recovery below the first warning band; updates of the same profile do not count as evidence.
    completed = int(lifetime.get("completed_events") or 0)
    if old and STATES.index(target) < STATES.index(old_state):
        recovered = completed > int(old.get("transition_events") or 0) and severity < 1 / 3
        if not recovered:
            target, reason = old_state, old_reason or reason
    financial_state, financial_reason = target, reason
    if data_pause:
        target = "paused"
        if not latched:
            reason = ("Выбранное окно истории ещё пересчитывается: новые покупки приостановлены" if history_pending
                      else "Нет свежей оценки открытых копий игрока: покупки ждут котировки")
    events = int(episode.get("completed_events") or 0)
    need = max(int(settings["history_min_events"]), int(settings["probation_min_bets"]))
    episode_pnl = float(episode.get("pnl") or 0.0)
    graduated = bool(old and old.get("copy_trade_id") == copy_trade_id and not old.get("trial", True) and events >= need)
    trial = not (graduated or (events >= need and episode_pnl >= 0 and episode.get("valuation_complete", True)))
    scale = 0.0 if target == "paused" else 1 - settings["reduction_pct"] / 100 if target == "reduced" else 1.0
    if trial:
        scale = min(scale, 1 - settings["reduction_pct"] / 100)
    evidence = fingerprint([round(pnl, 6), round(episode_pnl, 6), round(base, 6), completed, events, copy_trade_id, concentration, history_problem, history_pending,
                            lifetime.get("valuation_complete", True), settings["profit_giveback_pct"],
                            settings["profit_activation_pct"], settings["profit_floor_usd"],
                            settings["max_drawdown_pct"], settings["reduction_pct"], need])
    return {"version": VERSION, "state": target, "reason": reason, "multiplier": scale, "allocation_scale": scale,
            "baseline": base, "profit_peak": peak, "profit_protected": protected, "profit_activation": activation,
            "giveback_pct": round(giveback, 4), "giveback_limit_pct": settings["profit_giveback_pct"],
            "loss_limit": loss_limit, "pnl": pnl, "lifetime_pnl": lifetime_pnl, "pnl_anchor": anchor,
            "pnl_since_anchor": pnl, "trial": trial, "trial_events": events, "trial_need_events": need,
            "trial_pnl": episode_pnl, "trial_passed_at": ((old or {}).get("trial_passed_at") or now) if not trial else None,
            "copy_trade_id": copy_trade_id, "completed_events": completed,
            "pause_latched": latched, "data_paused": data_pause, "analysis_pending": history_pending,
            "financial_state": financial_state, "financial_reason": financial_reason,
            "transition_events": completed if old_state != financial_state or not old else old.get("transition_events", completed),
            "started": (old or {}).get("started", now), "evidence": evidence,
            "updated": old.get("updated", now) if old and old.get("evidence") == evidence else now}
