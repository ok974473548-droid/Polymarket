"""Settings, limits, the autopilot account and its log."""

import json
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


DAY = 86400
REVIEW_EVERY = 600
EPS = 1e-6
SHARE_MAX_X = 2.0           # the budget is shared among players actually copied, at most twice the nominal share (1.13.0)
EXPECTED_CAP = 0.25         # the most one player adds to the expected return of a copy (1.12.1)
MANUAL_REMOVE_DAYS = 7      # at least this long a player taken off the bench by hand stays off
RISK_QUOTE_TTL = 180        # stale marks pause new buys; they never become zero-value positions
CONVICTION_MAX = 2.0        # 1.49: a copy grows to at most twice the base when the player bets twice their usual
CHURN_MIN_CLOSED = 15      # 1.49: closed copies before a losing streak or a low win rate can retire a player (was 5)
TYPICAL_TTL = 3600          # how long the player's usual bet size is kept in memory
STALE_SHARE_MAX = 0.05      # 1.49: positions without a fresh price may hold up to 5% of the account before buys pause

SETTINGS = {
    "policy_version": 2, "retention_mode": "profit", "history_window": "auto", "history_min_events": 15,
    "max_portfolio_drawdown_pct": 10, "profit_giveback_pct": 30, "profit_activation_pct": 5,
    "profit_floor_usd": 5, "trial_budget_pct": 10, "preferred_horizon_days": 30, "reduction_pct": 50,
    # roster and money
    "active_count": 8, "bench_size": 6, "copy_pct": 10, "event_cap_pct": 10,
    # 1.49: a copy follows how much the player puts in compared with their usual bet, never above max_bet_pct of capital
    "size_by_leader": True, "max_bet_pct": 1.0,
    # selection (same keys as scout.DEFAULTS)
    **scout.DEFAULTS,
    # what is copied and how
    "price_min": 0.02, "max_days_to_end": 60, "copy_slip": 0.03,
    # "limit": a limit order at the player's price that waits a few minutes for the price to come back;
    # "market": buy at once within the allowed price move (until 1.10.0 the only way)
    "copy_mode": "limit", "limit_wait_min": 2, "copy_slip_pct": 3,
    # 1.49: a copy whose expected return after fee and slippage is below this is bought by a limit order or skipped
    "min_trade_edge": 1.0,
    # 1.52: skip copies of a kind that lost with confidence on the open Polymarket history (learn/prior.py)
    "history_filter": True,
    # probation
    "probation_days": 14, "probation_min_bets": 15, "allow_early": True, "early_days": 7, "bootstrap": True,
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
    "size_by_leader": (bool,), "max_bet_pct": (float, 0.2, 10),
    "min_bets": (int, 15, 300), "min_wr": (float, 50, 95), "min_lb": (float, 40, 90), "min_roi": (float, -10, 50),
    "min_edge": (float, 0, 0.2), "max_top_share": (float, 10, 100), "min_recent": (int, 0, 30), "max_slip": (float, 0.005, 0.1),
    "price_min": (float, 0.01, 0.5), "min_leader_trade": (float, 1, 1000),
    "min_payout": (float, 1.1, 10),
    "max_days_to_end": (int, 0, 730), "copy_slip": (float, 0.005, 0.2),
    "copy_mode": (str, ("limit", "market")), "limit_wait_min": (int, 1, 30), "copy_slip_pct": (float, 0.5, 50),
    "min_trade_edge": (float, 0, 20), "history_filter": (bool,),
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
    "size_by_leader": "Размер копии по уверенности игрока",
    "max_bet_pct": "Одна ставка, % капитала, не больше",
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
    "min_trade_edge": "Ожидаемая доходность копии после затрат, от",
    "history_filter": "Не копировать то, что теряло на истории",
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
    raw = jsonx.loads(apstate.ap_get(db, uid, "settings", "{}") or "{}")
    out = {**SETTINGS, **{k: v for k, v in raw.items() if k in SETTINGS}}
    out["enabled"] = bool(raw.get("enabled"))
    return out


def _save_settings(db, uid, s):
    s["policy_version"] = policy.VERSION
    apstate.ap_set(db, uid, settings=json.dumps(s))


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
        apstate.ap_set(db, uid, review_now=1)
    return s


def account_id(db, uid):
    v = apstate.ap_get(db, uid, "account_id")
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
    apstate.ap_set(db, uid, account_id=cur.lastrowid)
    return cur.lastrowid


def enable(db, uid, on, budget=None, hours=None):
    """Switch on or off. 1.44: `hours` with on=False pauses for that long; the autopilot job switches it back on."""
    aid = ensure_account(db, uid)
    apstate.put(db, "scout:wanted", "1")
    if budget:
        trading.transfer_from_main(db, uid, aid, budget)
    s = settings(db, uid)
    s["enabled"] = bool(on)
    _save_settings(db, uid, s)
    db.execute("UPDATE accounts SET paused=? WHERE id=?", (0 if on else 1, aid))
    until = time.time() + float(hours) * 3600 if (not on and hours and float(hours) > 0) else None
    apstate.ap_set(db, uid, resume_at=until)
    text = ("Автопилот включён" if on else
            f"Пауза до {time.strftime('%d.%m %H:%M', time.gmtime(until))} UTC: новые копии не делаются, потом включится сам" if until else
            "Автопилот выключен: новые копии не делаются")
    log(db, uid, "enable" if on else "disable", "", text)
    apstate.ap_set(db, uid, review_now=1)
    return _views.overview(db, uid)


def resume_due(db, uid, now=None):
    """1.44: a pause for a while has ended — switch the autopilot back on. True when it did."""
    at = apstate.ap_get(db, uid, "resume_at")
    if not at or at > (now or time.time()) or settings(db, uid)["enabled"]:
        if at and settings(db, uid)["enabled"]:
            apstate.ap_set(db, uid, resume_at=None)
        return False
    enable(db, uid, True)
    return True


def log(db, uid, kind, wallet, text):
    db.execute("INSERT INTO ap_log(user_id, at, kind, wallet, text) VALUES(?,?,?,?,?)", (uid, time.time(), kind, wallet or "", text))
    bus.publish("autopilot", {"user_id": uid})  # the roster changed: the open autopilot page refreshes


def _who(db, wallet):
    """The player's name for the journal. 1.48.1: Polymarket's default name (the address with a number, one word of
    53 characters) reads as the short address, as nameOf() shows it on the pages."""
    row = db.execute("SELECT name FROM scout_wallets WHERE wallet=?", (wallet,)).fetchone()
    name = (row[0] or "").strip() if row else ""
    if not name or (len(name) >= 50 and name.lower().startswith("0x") and " " not in name):
        return wallet[:6] + "…" + wallet[-4:]
    return name


# the other parts, imported last: they import this one too
from . import views as _views  # noqa: E402
