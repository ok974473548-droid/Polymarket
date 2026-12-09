"""What the autopilot page shows: overview, player cards, bets."""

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


# ---------------------------------------------------------------- views

def _card(db, uid, p, s, share, now):
    cand = scout.candidate(db, p["wallet"])
    raw = (cand or {}).get("metrics") or {}
    verdict = scout.judge(raw, cand["kind"], s, _evaluation._cut(db, settings=s), _evaluation._cat_cut(db, settings=s)) if scout.current(raw) else None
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
            "analysis": m.get("analysis"), "risk": policy.load(db, _risk._player_key(uid, p["wallet"]))}
    if p["state"] in ("active", "retired"):
        st = _evaluation.copy_stats(db, uid, p["wallet"])
        card["copies"] = st
        card["copies_lifetime"] = st
        card["copies_episode"] = _evaluation.copy_stats(db, uid, p["wallet"], copy_trade_id=p["copy_trade_id"]) if p["copy_trade_id"] else None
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
        card["probation"] = jsonx.loads(p["shadow"]) if p["shadow"] else None
    return card


def overview(db, uid):
    s = _config.settings(db, uid)
    aid = _config.account_id(db, uid)
    now = time.time()
    acc = trading.summary(db, uid, aid) if aid else None
    share = _risk.player_share(db, uid, s, acc["total"]) if acc else 0
    players = _roster._players(db, uid)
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
    return {"settings": s, "defaults": _config.SETTINGS, "enabled": s["enabled"], "resume_at": apstate.ap_get(db, uid, "resume_at"), "account": acc, "share": share,
            "risk": _risk.risk_snapshot(db, uid),
            "selections": scout.SELECTIONS, "payout_price": scout.payout_price(s["min_payout"]),
            "stats": {"closed": len(closed), "wins": wins, "wr": wins / len(closed) if closed else None,
                      "realized": sum(b["pnl"] or 0 for b in closed),
                      "open": sum(1 for b in bets if b["status"] == "open"),
                      "waiting": db.execute("SELECT COUNT(*) FROM orders WHERE account_id=? AND status='open' AND side='buy'",
                                            (aid,)).fetchone()[0] if aid else 0,
                      "expected_wr": sum(expected) / len(expected) if expected else None,
                      "expected_roi": roster_return(returns)},
            "players": cards, "swaps_today": _roster._swaps_today(db, uid),
            "reviewed": float(apstate.ap_get(db, uid, "reviewed", 0) or 0) or None, "scout": scout.status(db)}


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
    return min(edge, _config.EXPECTED_CAP)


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
    s = _config.settings(db, uid)
    cand = scout.candidate(db, wallet)
    p = store.one(db.execute("SELECT * FROM ap_players WHERE user_id=? AND wallet=?", (uid, wallet)))
    aid = _config.account_id(db, uid)
    share = _risk.player_share(db, uid, s, trading.equity(db, aid)["total"]) if aid else 0
    out = {"wallet": wallet, "in_roster": bool(p), "card": _card(db, uid, p, s, share, time.time()) if p else None,
           "name": (cand or {}).get("name") or "", "image": (cand or {}).get("image") or "", "profiled": (cand or {}).get("profiled"),
           "kind": (cand or {}).get("kind"), "kind_label": scout.TYPES.get((cand or {}).get("kind"), ""),
           "facts": (cand or {}).get("facts"), "sources": (cand or {}).get("sources") or [], "metrics": None, "verdict": None}
    if cand and cand["metrics"]:
        out["metrics"] = scout.metric_view(cand["metrics"], s) if hasattr(scout, "metric_view") else cand["metrics"]
        out["metric_windows"] = cand["metrics"].get("windows", {})
        out["analysis"] = out["metrics"].get("analysis")
        out["verdict"] = scout.judge(cand["metrics"], cand["kind"], s, _evaluation._cut(db, settings=s), _evaluation._cat_cut(db, settings=s)) if scout.current(cand["metrics"]) else None
        out["categories"] = _execution.category_table(cand["metrics"], s, db)
    keys = ("title", "outcome", "event_slug", "entry", "exit", "state", "mark", "opened", "closed", "size")
    recent = [{k: b[k] for k in keys} for b in sorted(scout.stored_bets(db, wallet), key=lambda b: -b["opened"])[:25]]
    for b in recent:
        b["exit"] = scout.settled(b["exit"])  # bets stored before 1.4.4 keep the rounding noise: 0.99990 is a payout of $1
    out["recent_bets"] = recent
    out["copies"] = _evaluation._copies(db, uid, wallet)[-50:][::-1] if p else []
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
    aid = _config.account_id(db, uid)
    for r in rows:
        pos = db.execute("SELECT last_price, status FROM positions WHERE account_id=? AND token_id=?", (aid, r["token_id"])).fetchone()
        r["price"] = pos[0] if pos else None
        r["entry"] = r["cost"] / r["bought"] if r["bought"] else None
        r["value"] = r["shares"] * r["price"] if r["status"] == "open" and r["price"] is not None else None
        r["resolved"] = r["status"] == "closed" and bool(pos) and pos[1] == "redeemed"
        r["result"] = _reporting.bet_result(r)
    return rows


# the other parts, imported last: they import this one too
from . import evaluation as _evaluation  # noqa: E402
from . import execution as _execution  # noqa: E402
from . import reporting as _reporting  # noqa: E402
from . import risk as _risk  # noqa: E402
from . import roster as _roster  # noqa: E402
