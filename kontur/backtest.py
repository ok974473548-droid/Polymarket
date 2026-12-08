"""Point-in-time history check of player selection, walk-forward (1.39, wave 2, П15).

Selection at a date may use only what was known on that date. `known_at` cuts a player's positions down to that:
positions opened later are dropped; positions closed later are open again, without exit or today's price. The
selection (`select_at`) gets nothing else — no profile computed today, no behaviour type from today's trades, no
slippage measured later — so it cannot look into the future: the trap test changes everything after the date and
checks that the picks stay the same.

What happened after the date is measured separately (`outcome`), over a fixed window, for the picked players and
for every player who was a candidate then (the baseline). The difference roster − baseline is the selection's
contribution: the universe of wallets is still today's (found on today's leaderboards, so it leans to players who
did well — survivorship), but that lean is shared by the picks and the baseline.

Walk-forward: several consecutive windows, each selection made only from data before it.

Remaining limits, stated in every result: positions are whole (a position opened before the date and added to
later shows the later average price and size), and the historical fills are estimated (fee model, fixed slippage).
"""

import time

from . import scout

DAY = 86400
SLIP = scout.DEFAULT_SLIP
LIMITS = [
    "Набор кошельков — сегодняшний (найден по сегодняшним рейтингам): и отобранные, и база сравнения смещены одинаково",
    "Позиция целиком: докупки после даты отбора меняют среднюю цену и размер",
    "Исполнение оценочное: комиссия по модели, проскальзывание постоянное 0,5 п. п.",
]


def known_at(bets, as_of):
    """A player's positions as they were known at `as_of`."""
    out = []
    for b in bets:
        if b["opened"] > as_of:
            continue
        if b["state"] != "open" and b["closed"] is not None and b["closed"] > as_of:
            b = {**b, "state": "open", "closed": None, "exit": None, "mark": None}
        elif b["state"] == "open":
            b = {**b, "mark": None}            # today's price was not known then
        out.append(b)
    return out


def select_at(packs, as_of, settings, count):
    """Players the selection would have picked at `as_of`. packs: {wallet: positions as known at as_of}.
    Returns (picks [(wallet, score, {n, wr, roi})] best first, at most `count` (all with count=None),
    candidates [wallet]) — candidates are the directional players of that date."""
    known = []
    for wallet, bets in packs.items():
        if not bets:
            continue
        m = scout.profile_metrics(bets, slip=SLIP, now=as_of, as_of=as_of, target_wr=settings.get("min_wr", 70))
        m["slip_measured"] = SLIP        # assumed (stated in LIMITS): a slippage measured later would be the future
        m = scout.metric_view(m, settings)
        kind, _ = scout.behaviour(bets, None, m, now=as_of)
        known.append((wallet, kind, m))
    cut = scout.bh_cut([m["skill"]["p"] for _, k, m in known if k == "directional" and m.get("skill")])
    ccut = scout.bh_cut([c["p"] for _, k, m in known if k == "directional" for c in (m.get("cats") or {}).values()
                         if c["n_ev"] >= settings.get("cat_min_events", scout.DEFAULTS["cat_min_events"])])
    picks, candidates = [], []
    for wallet, kind, m in known:
        if kind != "directional":
            continue
        candidates.append(wallet)
        verdict = scout.judge(m, kind, settings, cut, ccut)
        if verdict["passed"]:
            picks.append((wallet, verdict["score"], {"n": m.get("n"), "wr": m.get("wr"), "roi": m.get("roi")}))
    picks.sort(key=lambda p: (-p[1], p[0]))
    return (picks if count is None else picks[:count]), sorted(candidates)


def outcome(bets, start, end):
    """Copy results of positions opened in [start, end), with everything known today."""
    out = []
    for b in bets:
        if not start <= b["opened"] < end or b["short"] or not scout.PRICE_MIN <= b["entry"] <= scout.PRICE_MAX:
            continue
        if b["entry"] * b["size"] < scout.MIN_COST:
            continue
        if b["state"] == "open":
            if b["mark"] is None:
                continue
            r, _ = scout.copy_result(b["entry"], b["mark"], SLIP, False, scout.bet_fee_rate(b))
            out.append({"r": r, "decided": False})
        else:
            x, paid = scout.decided_exit(b)
            r, _ = scout.copy_result(b["entry"], x, SLIP, paid, scout.bet_fee_rate(b))
            if abs(r) >= scout.PUSH:
                out.append({"r": r, "decided": True})
    return out


def summary(items):
    decided = [x for x in items if x["decided"]]
    wins = sum(1 for x in decided if x["r"] > 0)
    open_ = [x for x in items if not x["decided"]]
    return {"bets": len(decided), "wins": wins, "wr": wins / len(decided) if decided else None,
            "roi": sum(x["r"] for x in decided) / len(decided) if decided else None,
            "open": len(open_), "open_roi": sum(x["r"] for x in open_) / len(open_) if open_ else None}


def window(full, as_of, horizon, settings, count):
    """One step: select at as_of from the past only, measure the next `horizon` seconds."""
    picks, candidates = select_at({w: known_at(b, as_of) for w, b in full.items()}, as_of, settings, count)
    chosen = [w for w, _, _ in picks]
    roster = [x for w in chosen for x in outcome(full[w], as_of, as_of + horizon)]
    base = [x for w in candidates for x in outcome(full[w], as_of, as_of + horizon)]
    r, b = summary(roster), summary(base)
    return {"as_of": as_of, "until": as_of + horizon, "picked": chosen, "candidates": len(candidates),
            "roster": r, "baseline": b,
            "edge": (r["roi"] - b["roi"]) if r["roi"] is not None and b["roi"] is not None else None}


def walk_forward(full, settings, count, *, now, windows=6, horizon_days=10):
    """Consecutive windows ending `horizon_days` before now at the latest; full: {wallet: all positions}."""
    h = horizon_days * DAY
    steps = []
    for k in range(windows, 0, -1):
        as_of = now - k * h
        steps.append(window(full, as_of, h, settings, count))
    rois = [s["edge"] for s in steps if s["edge"] is not None]
    bets = sum(s["roster"]["bets"] for s in steps)
    pooled = [x for s in steps for x in [s["roster"]]]
    return {"now": now, "windows": steps, "horizon_days": horizon_days, "count": count,
            "edge_mean": sum(rois) / len(rois) if rois else None,
            "edge_positive": sum(1 for e in rois if e > 0), "edge_windows": len(rois),
            "roster_bets": bets, "roster_roi": _pooled_roi(pooled),
            "limitations": LIMITS, "point_in_time": True}


def _pooled_roi(summaries):
    n = sum(s["bets"] for s in summaries)
    return sum((s["roi"] or 0) * s["bets"] for s in summaries) / n if n else None


def load(db, wallets=None):
    """All stored positions of the profiled players: {wallet: positions}."""
    rows = wallets or [r[0] for r in db.execute("SELECT wallet FROM scout_wallets WHERE metrics IS NOT NULL")]
    return {w: scout.stored_bets(db, w) for w in rows}


def run(db, settings, count, now=None, windows=6, horizon_days=10):
    now = now or time.time()
    return walk_forward(load(db), settings, count, now=now, windows=windows, horizon_days=horizon_days)
