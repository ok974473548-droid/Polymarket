"""Roster moves: promote, retire, the periodic review and manual actions."""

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
from . import config as _config


# ---------------------------------------------------------------- roster moves

def _swaps_today(db, uid):
    return db.execute("SELECT COUNT(*) FROM ap_log WHERE user_id=? AND kind IN ('replace','rotate') AND at>?",
                      (uid, time.time() - _config.DAY)).fetchone()[0]


def _start_copy(db, uid, aid, wallet):
    ts, keys = copytrade._latest_cursor(wallet)
    with store.tx(db):
        cur = db.execute("""INSERT INTO copy_trades(account_id, leader, nickname, sizing, amount, notify, cursor_ts, cursor_keys,
                            created, autopilot, mode) VALUES(?,?,?,?,?,0,?,?,?,1,'normal')""",
                         (aid, wallet, _config._who(db, wallet), "fixed", 1.1, ts, json.dumps(keys), time.time()))
    return cur.lastrowid


def _stop_copy(db, player):
    if player.get("copy_trade_id"):
        db.execute("UPDATE copy_trades SET mode='exit' WHERE id=? AND mode='normal'", (player["copy_trade_id"],))


def _decision_context(db, uid, wallet, s):
    cand, verdict = _evaluation._verdict(db, wallet, s)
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
    _config.log(db, uid, kind, wallet, text)
    db.execute("UPDATE copy_trades SET ap_trial=1 WHERE id=?", (ctid,))
    policy.record_decision(db, uid, "promote", text, {"early": early, **_decision_context(db, uid, wallet, _config.settings(db, uid))},
                           wallet=wallet, copy_trade_id=ctid, now=now)


def _retire(db, uid, player, kind, reason, s, cooldown=True):
    _stop_copy(db, player)
    until = time.time() + (s["cooldown_days"] * _config.DAY if cooldown else 0)
    db.execute("UPDATE ap_players SET state='retired', reason=?, until=?, pinned=0, frozen=0 WHERE user_id=? AND wallet=?",
               (reason, until, uid, player["wallet"]))
    verb = {"replace": "заменён", "rotate": "выведен из состава", "fail": "не прошёл испытание", "retire": "выбыл"}.get(kind, "выбыл")
    _config.log(db, uid, kind, player["wallet"], f"{_config._who(db, player['wallet'])} {verb}: {reason[:1].lower() + reason[1:]}")
    policy.record_decision(db, uid, kind, reason,
                           {"risk": policy.load(db, _risk._player_key(uid, player["wallet"])),
                            "copies_lifetime": _evaluation.copy_stats(db, uid, player["wallet"]),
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
        _execution._on_order(db, order, "sync", 0.0, 0.0)


def _finish_exits(db, uid, aid):
    """Exit-only copies with nothing left to sell are finished."""
    for ct in store.rows(db.execute("SELECT id FROM copy_trades WHERE account_id=? AND autopilot=1 AND mode='exit'", (aid,))):
        if not db.execute("SELECT 1 FROM ap_bets WHERE user_id=? AND copy_trade_id=? AND status='open'", (uid, ct["id"])).fetchone():
            db.execute("UPDATE copy_trades SET mode='done', paused=1 WHERE id=?", (ct["id"],))


def review(db, uid, now=None):
    """One autopilot cycle for a user: probation, problems, replacements, refills."""
    now = now or time.time()
    s = _config.settings(db, uid)
    aid = _config.account_id(db, uid)
    if not aid:
        return
    _execution.sync_bets(db, uid)
    portfolio_risk = _risk.check_risk(db, uid, now)
    for p in _players(db, uid, "retired"):
        if p["until"] and p["until"] < now:
            db.execute("DELETE FROM ap_players WHERE user_id=? AND wallet=?", (uid, p["wallet"]))
    if not s["enabled"]:
        _finish_exits(db, uid, aid)
        apstate.ap_set(db, uid, reviewed=now)
        return
    eq = _risk._equity(db, aid)
    share = _risk.player_share(db, uid, s, eq["total"])
    swaps_left = s["max_swaps_per_day"] - _swaps_today(db, uid)
    vacancies = 0

    # 1. active players that fall behind
    takers = None
    for p in sorted(_players(db, uid, "active"), key=lambda r: r["active_since"] or 0):
        if s["retention_mode"] == "profit":
            pr = policy.load(db, _risk._player_key(uid, p["wallet"])) or {}
            reason = portfolio_risk.get("reason") or pr.get("reason") or ""
            db.execute("UPDATE ap_players SET checked=?, reason=? WHERE user_id=? AND wallet=?", (now, reason, uid, p["wallet"]))
            continue
        problem, st = _evaluation._active_problem(db, uid, p, s, share, now)
        # a player who no longer passes keeps the seat until someone can take it, but their buys are no longer
        # copied (1.13.0: 7 such players lost $35 in a day, the ones who passed $2); a pinned player is the user's call
        frozen = int(bool(problem and st.get("soft")) and not p["pinned"])
        db.execute("UPDATE ap_players SET checked=?, reason=?, frozen=? WHERE user_id=? AND wallet=?",
                   (now, problem or "", frozen, uid, p["wallet"]))
        if problem and st.get("soft"):
            if takers is None:     # bench players who may enter the roster now
                prs = [_evaluation._probation(db, b, s, now) for b in _players(db, uid, "bench")]
                takers = sum(1 for pr in prs if pr["ready"] or (s["allow_early"] and pr["early_ok"]))
            if takers <= 0:
                continue           # nobody to take the place: an inactive player is better than an empty seat
            takers -= 1
        if problem and not p["pinned"] and swaps_left > 0:
            _retire(db, uid, p, "replace", problem, s)
            notify.add(db, uid, "autopilot", "Автопилот заменил игрока", f"{_config._who(db, p['wallet'])}: {problem}", "/autopilot?tab=log")
            swaps_left -= 1
            vacancies += 1

    # 2. bench probation
    probation = {}
    for p in _players(db, uid, "bench"):
        pr = _evaluation._probation(db, p, s, now)
        probation[p["wallet"]] = pr
        db.execute("UPDATE ap_players SET shadow=?, checked=? WHERE user_id=? AND wallet=?",
                   (json.dumps({k: v for k, v in pr.items() if k != "fail"}), now, uid, p["wallet"]))
        if pr["fail"] and not p["pinned"]:
            _retire(db, uid, p, "fail", pr["fail"], s)
            probation.pop(p["wallet"])
        elif pr["ready"] and not jsonx.loads(p["shadow"] or "{}").get("ready"):
            _config.log(db, uid, "pass", p["wallet"], f"{_config._who(db, p['wallet'])} прошёл испытание и готов войти в состав")

    def bench_by_score(only_ready):
        out = []
        for p in _players(db, uid, "bench"):
            pr = probation.get(p["wallet"])
            if not pr or not (pr["ready"] or (not only_ready and pr["early_ok"])):
                continue
            cand = scout.candidate(db, p["wallet"])
            _, verdict = _evaluation._verdict(db, p["wallet"], s)
            out.append((verdict["score"] if verdict else 0, p, pr))
        return sorted(out, key=lambda x: -x[0])

    if s["retention_mode"] == "profit" and swaps_left > 0 and not portfolio_risk["buy_paused"]:
        ready = bench_by_score(only_ready=True)
        for p in _players(db, uid, "active"):
            if not ready or swaps_left <= 0:
                break
            if p["pinned"]:
                continue
            risk = policy.load(db, _risk._player_key(uid, p["wallet"])) or {}
            st = _evaluation.copy_stats(db, uid, p["wallet"])
            # One unresolved quote move can pause exposure, but it cannot force a replacement.
            # Require several independent finished events and a fully tested successor.
            financial_pause = risk.get("pause_latched") and not risk.get("data_paused") and st["completed_events"] >= 3
            cand = scout.candidate(db, p["wallet"])
            latest = max(x for x in (packs.latest(db, p["wallet"]), st["last_copy"], p["active_since"]) if x)
            inactive = (cand and cand.get("profiled") and cand["profiled"] >= now - scout.ROSTER_TTL
                        and now - latest >= s["inactive_days"] * _config.DAY
                        and now - p["active_since"] >= s["min_tenure_days"] * _config.DAY
                        and st["open"] == 0 and _risk._open_cost(db, uid, wallet=p["wallet"]) <= _config.EPS)
            if not financial_pause and not inactive:
                continue
            reason = risk.get("reason") if financial_pause else "Нет новых ставок; место передано прошедшему испытание игроку"
            _retire(db, uid, p, "replace", reason, s)
            _, successor, _ = ready.pop(0)
            _promote(db, uid, aid, successor["wallet"], "promote",
                     f"{_config._who(db, successor['wallet'])} вошёл в состав вместо {_config._who(db, p['wallet'])} после испытания")
            probation.pop(successor["wallet"], None)
            swaps_left -= 1

    # 3. fill free places
    active = _players(db, uid, "active")
    if len(active) > s["active_count"]:
        extra = sorted([p for p in active if not p["pinned"]],
                       key=lambda p: (_evaluation._verdict(db, p["wallet"], s)[1] or {}).get("score", 0))[:len(active) - s["active_count"]]
        for p in extra:
            _retire(db, uid, p, "retire", "Размер состава уменьшен", s, cooldown=False)
        active = _players(db, uid, "active")
    free = s["active_count"] - len(active)
    # Until the roster has been full once, places go straight to players who pass selection:
    # suitable players are rare and are found gradually while the pool is being checked.
    filled_at = apstate.ap_get(db, uid, "bootstrapped")
    first_time = filled_at is None or int(filled_at) < s["active_count"]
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
                     f"{_config._who(db, p['wallet'])} вошёл в состав" + (" досрочно: готовых на скамейке не было" if early else
                                                                  f" после испытания ({pr['shadow']['new']} ставок за {pr['days']:.0f} дн.)"),
                     early=early)

    # 4. rotation: a clearly stronger ready player replaces the weakest settled one
    if s["rotation"] and swaps_left > 0:
        ready = bench_by_score(only_ready=True)
        settled = []
        for p in _players(db, uid, "active"):
            if p["pinned"] or now - (p["active_since"] or now) < s["min_tenure_days"] * _config.DAY:
                continue
            if s["retention_mode"] == "profit":
                life = _evaluation.copy_stats(db, uid, p["wallet"])
                risk = policy.load(db, _risk._player_key(uid, p["wallet"])) or {}
                if life["pnl"] > 0 and not risk.get("pause_latched"):
                    continue  # a higher historical score alone cannot replace a profitable live copier
            _, verdict = _evaluation._verdict(db, p["wallet"], s)
            settled.append((verdict["score"] if verdict else 0, p))
        settled.sort(key=lambda x: x[0])
        if ready and settled and ready[0][0] >= settled[0][0] + s["rotation_margin"]:
            weak_score, weak = settled[0]
            best_score, best, _ = ready[0]
            _retire(db, uid, weak, "rotate", f"Ротация: на скамейке игрок сильнее на {best_score - weak_score:.0f} баллов", s, cooldown=False)
            _promote(db, uid, aid, best["wallet"], "promote", f"{_config._who(db, best['wallet'])} вошёл в состав вместо {_config._who(db, weak['wallet'])}")
            notify.add(db, uid, "autopilot", "Автопилот усилил состав",
                       f"{_config._who(db, best['wallet'])} вместо {_config._who(db, weak['wallet'])}", "/autopilot?tab=log")

    # 5. keep the bench full
    bench = _players(db, uid, "bench")
    need = s["bench_size"] - len(bench)
    if need > 0:
        for c in _pool(db, uid, s)[:need]:
            db.execute("INSERT INTO ap_players(user_id, wallet, state, since, bench_since) VALUES(?,?,'bench',?,?)",
                       (uid, c["wallet"], now, now))
            _config.log(db, uid, "bench", c["wallet"], f"{c['name'] or c['wallet'][:10]} на скамейке: начато испытание (балл {c['score']:.0f})")
    _finish_exits(db, uid, aid)
    _sync_waiting(db, aid)
    _risk.check_risk(db, uid, now)
    if len(_players(db, uid, "active")) >= s["active_count"]:
        # the size it was full at: a bigger roster later fills its new places the same way (until 1.10.0 a flag,
        # and places added after the first full roster waited a week or two for the bench)
        apstate.ap_set(db, uid, bootstrapped=s["active_count"])
    apstate.ap_set(db, uid, reviewed=now, review_now=0)


# ---------------------------------------------------------------- manual actions

def action(db, uid, wallet, what):
    wallet = pm.address(wallet).lower()
    s = _config.settings(db, uid)
    p = store.one(db.execute("SELECT * FROM ap_players WHERE user_id=? AND wallet=?", (uid, wallet)))
    who = _config._who(db, wallet)
    if what == "bench":
        scout.add_wallet(db, wallet)
        apstate.put(db, "scout:wanted", "1")
        if p and p["state"] in ("active", "bench"):
            raise ValueError("Игрок уже в автопилоте")
        now = time.time()
        db.execute("""INSERT INTO ap_players(user_id, wallet, state, since, bench_since, manual) VALUES(?,?,'bench',?,?,1)
                      ON CONFLICT(user_id, wallet) DO UPDATE SET state='bench', bench_since=?, manual=1, reason='', until=NULL""",
                   (uid, wallet, now, now, now))
        _config.log(db, uid, "manual", wallet, f"{who} добавлен на скамейку вручную")
    elif not p:
        raise LookupError("Игрока нет в автопилоте")
    elif what in ("pin", "unpin"):
        db.execute("UPDATE ap_players SET pinned=? WHERE user_id=? AND wallet=?", (int(what == "pin"), uid, wallet))
        _config.log(db, uid, what, wallet, f"{who} {'закреплён: автопилот не будет его менять' if what == 'pin' else 'откреплён'}")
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
        aid = _config.ensure_account(db, uid)
        _promote(db, uid, aid, wallet, "promote", f"{who} переведён в состав вручную", early=True)
    elif what == "ban":
        if p["state"] == "active":
            _stop_copy(db, p)
        db.execute("UPDATE ap_players SET state='banned', pinned=0, reason='Исключён вручную', until=NULL WHERE user_id=? AND wallet=?",
                   (uid, wallet))
        _config.log(db, uid, "ban", wallet, f"{who} исключён: автопилот больше не будет его выбирать")
    elif what == "restore":
        # 1.31: an excluded or retired player is put back by hand: straight into the roster when a place is free,
        # otherwise onto the bench, where the usual trial decides. Money limits and the player's risk state stay as they are.
        if p["state"] not in ("banned", "retired"):
            raise ValueError("Вернуть можно исключённого или выбывшего игрока")
        db.execute("UPDATE ap_players SET until=NULL, pinned=0, frozen=0, manual=1 WHERE user_id=? AND wallet=?", (uid, wallet))
        if len(_players(db, uid, "active")) < s["active_count"]:
            aid = _config.ensure_account(db, uid)
            _promote(db, uid, aid, wallet, "promote", f"{who} возвращён в состав вручную", early=True)
        else:
            now = time.time()
            db.execute("UPDATE ap_players SET state='bench', bench_since=?, shadow=NULL, reason='' WHERE user_id=? AND wallet=?",
                       (now, uid, wallet))
            _config.log(db, uid, "manual", wallet, f"{who} возвращён на скамейку: состав заполнен, войдёт после испытания")
    elif what == "remove" and p["state"] == "bench":
        # until 1.10.0 the row was deleted and the next review put the same player back on the bench at once
        days = max(_config.MANUAL_REMOVE_DAYS, s["cooldown_days"])
        db.execute("UPDATE ap_players SET state='retired', pinned=0, reason=?, until=? WHERE user_id=? AND wallet=?",
                   ("Убран со скамейки вручную", time.time() + days * _config.DAY, uid, wallet))
        _config.log(db, uid, "retire", wallet, f"{who} убран со скамейки вручную: автопилот не вернёт его {days} дн.")
    elif what in ("unban", "remove"):
        if p["state"] == "active":
            raise ValueError("Игрок в составе: сначала замените его")
        db.execute("DELETE FROM ap_players WHERE user_id=? AND wallet=?", (uid, wallet))
        _config.log(db, uid, "unban" if what == "unban" else "retire", wallet,
            f"{who} {'снова может быть выбран' if what == 'unban' else 'снова может быть выбран автопилотом'}")
    else:
        raise ValueError("Неизвестное действие")
    apstate.ap_set(db, uid, review_now=1)
    return _views.player(db, uid, wallet)


# the other parts, imported last: they import this one too
from . import evaluation as _evaluation  # noqa: E402
from . import execution as _execution  # noqa: E402
from . import risk as _risk  # noqa: E402
from . import views as _views  # noqa: E402
