"""Trader rating built from Polymarket Data API v2.

The public leaderboard gives PnL and volume only. Positions, active positions, gains, losses,
win rate and net worth are computed per wallet by a background crawl of the top 200 wallets of
each tab (Leaderboard, Sports, Crypto, Politics). Results refresh once a day; PnL and volume
come straight from the leaderboard every 15 minutes.
"""

import hashlib
import json
import os
import time

from . import jsonx
from . import compress
from . import db as store
from . import polymarket as pm
from . import scout

TOP = 200
BOARDS = ["overall", "sports", "crypto", "politics"]
POSITION_PAGES = {"OPEN": 10, "CLOSED": 25}
STATS_TTL = 24 * 3600
GAP = float(os.environ.get("KONTUR_STATS_GAP", "0.06"))   # shared per-host pace of the statistics threads (was 0.35)
THREADS = max(1, int(os.environ.get("KONTUR_STATS_THREADS", "4")))

TAGS = {
    "whale": "Кит",
    "sniper": "Снайпер",
    "active": "Активный",
    "rookie": "Новичок",
    "hot": "В ударе",
    "top10": "Топ-10",
    "loser": "Серия убытков",
}


def board_name(category, period="all"):
    return f"{category}:{period}"


def sync_board(db, category, period="all"):
    """Refresh one leaderboard (top 200 by PnL) into the board table."""
    res = pm.leaderboard(db, period=period, category=category, limit=TOP, ttl=600, gap=GAP)
    rows = (res["data"] or {}).get("rows") or []
    name, now = board_name(category, period), time.time()
    with store.tx(db):
        db.execute("DELETE FROM board WHERE board=?", (name,))
        for r in rows:
            db.execute("INSERT OR REPLACE INTO board VALUES(?,?,?,?,?,?,?,?)",
                       (name, r["rank"], r["wallet"], r["name"], r["image"], r["pnl"], r["volume"], now))
            db.execute("""INSERT INTO wallets(wallet, name, image, priority) VALUES(?,?,?,0)
                          ON CONFLICT(wallet) DO UPDATE SET name=CASE WHEN excluded.name!='' THEN excluded.name ELSE wallets.name END,
                          image=CASE WHEN excluded.image!='' THEN excluded.image ELSE wallets.image END""",
                       (r["wallet"], r["name"], r["image"]))
            if category == "overall" and period == "all":
                db.execute("UPDATE wallets SET pnl=?, volume=? WHERE wallet=?", (r["pnl"], r["volume"], r["wallet"]))
    return len(rows)


def ensure_board(db, category, period="all"):
    name = board_name(category, period)
    synced = db.execute("SELECT MAX(synced) FROM board WHERE board=?", (name,)).fetchone()[0]
    if not synced or time.time() - synced > 900:
        try:
            sync_board(db, category, period)
        except (pm.UpstreamError, LookupError, ValueError):
            if not synced:
                raise
    return name


def _all_positions(wallet, status, start=None):
    rows, cursor, pages = [], "", 0
    while pages < POSITION_PAGES[status]:
        page = pm.positions_page(user=wallet, status=status, sort="TIMESTAMP", limit=1000, cursor=cursor, start=start, gap=GAP)
        rows.extend(page["rows"])
        pages += 1
        cursor = page["next"]
        if not cursor:
            return rows, False
    return rows, True


def _series_stats(points):
    """15-day PnL change, 30-day capital efficiency and current daily streak from daily PnL points."""
    pts = [p for p in points if p.get("pnl") is not None]
    if len(pts) < 2:
        return None, None, None
    last, t_last = pts[-1], pts[-1]["t"]

    def at(days):
        target = t_last - days * 86400
        older = [p for p in pts if p["t"] <= target]
        return older[-1] if older else pts[0]
    p15, p30 = at(15), at(30)
    pnl15 = last["pnl"] - p15["pnl"]
    eff = None
    if last.get("volume") is not None and p30.get("volume") is not None:
        traded = last["volume"] - p30["volume"]
        if traded > 100:
            eff = (last["pnl"] - p30["pnl"]) / traded * 100
    streak, sign = 0, 0
    for a, b in zip(reversed(pts[:-1]), reversed(pts)):
        d = b["pnl"] - a["pnl"]
        s = 1 if d > 1e-6 else -1 if d < -1e-6 else 0
        if s == 0:
            break
        if sign == 0:
            sign = s
        if s != sign:
            break
        streak += 1
    return pnl15, eff, streak * sign


SYNC_MARGIN = 86400          # re-read a day of closed positions on top: the Data API indexes with a delay
CLOSED_CAP = POSITION_PAGES["CLOSED"] * 1000   # a full read sees at most this many (the newest) closed positions


def _token_hash(tok):
    return int.from_bytes(hashlib.blake2b(str(tok).encode(), digest_size=8).digest(), "big", signed=True)


def _closed_load(db, wallet):
    """Stored closed positions: token hash -> (pnl, last event, cost, first purchase, average price).

    Records saved before 1.34.0 have no cost: they are read again in full once (None)."""
    row = db.execute("SELECT synced, capped, data FROM wallet_closed WHERE wallet=?", (wallet,)).fetchone()
    if not row:
        return None
    d = jsonx.loads(compress.unpack(row[2]))
    if "c" not in d:
        return None
    return row[0], bool(row[1]), {h: (p, e, c, f, a) for h, p, e, c, f, a in zip(d["h"], d["p"], d["e"], d["c"], d["f"], d["a"])}


def _closed_save(db, wallet, synced, capped, closed):
    items = sorted(closed.items(), key=lambda kv: -(kv[1][1] or 0))
    blob = compress.pack(json.dumps({"h": [k for k, _ in items], "p": [v[0] for _, v in items], "e": [v[1] for _, v in items],
                                     "c": [v[2] for _, v in items], "f": [v[3] for _, v in items], "a": [v[4] for _, v in items]},
                                    separators=(",", ":")).encode())
    db.execute("""INSERT INTO wallet_closed(wallet, synced, capped, n, data) VALUES(?,?,?,?,?) ON CONFLICT(wallet) DO UPDATE
                  SET synced=excluded.synced, capped=excluded.capped, n=excluded.n, data=excluded.data""",
               (wallet, synced, int(capped), len(items), blob))


def closed_positions(db, wallet, open_rows, now=None):
    """Total P&L of every closed position (token hash -> (pnl, last event)), and whether the history was capped.

    The first time all closed positions are read (up to the same page limit as before); later only those whose last
    event came after the previous sync, minus a day for the Data API's indexing delay. Closed positions do not
    change, so the statistics are the same as with a full read; a position bought again leaves the closed set.
    """
    now = now or time.time()
    prev = _closed_load(db, wallet)
    if prev:
        synced, capped, closed = prev
        rows, more = _all_positions(wallet, "CLOSED", start=int(synced - SYNC_MARGIN))
        if more:  # more changed than one full read covers: read everything again
            prev = None
    if not prev:
        rows, capped = _all_positions(wallet, "CLOSED")
        closed = {}
    for r in rows:
        closed[_token_hash(r.get("token_id"))] = (r["total_pnl"], pm.num(r.get("last_event_at")), position_cost(r),
                                                  pm.num(r.get("first_entry_at")), r.get("avg_price"))
    for r in open_rows:
        closed.pop(_token_hash(r.get("token_id")), None)
    cap = CLOSED_CAP
    if len(closed) > cap:  # a full read keeps only the newest `cap` closed positions
        closed = dict(sorted(closed.items(), key=lambda kv: -(kv[1][1] or 0))[:cap])
        capped = True
    _closed_save(db, wallet, now, capped, closed)
    return closed, capped


PERIOD_DAYS = {"day": 1, "week": 7, "month": 30, "all": None}


def position_cost(r):
    """Money put into a position: average price × shares bought. The Data API's total_cost_usdc of a closed position
    is the cost of what is left (usually 0), not of what was bought (checked on live positions, 01.12.2026)."""
    if r.get("avg_price") is not None and r.get("total_size") is not None:
        return round(r["avg_price"] * r["total_size"], 4)
    return r.get("total_cost_usdc")


def position_stats(open_rows, closed, now=None):
    """The trader's own statistics from their positions (1.34.0).

    For each period: positions settled in it (last event inside the period), how many were won, their P&L and cost,
    so ROI = P&L ÷ cost of what was settled. For all time ROI also counts the open positions at their current value.
    Wins count settled positions only: an open position in profit is not a win yet (until 1.34.0 it counted)."""
    now = now or time.time()
    out = {}
    rows = list(closed.values())
    for key, days in PERIOD_DAYS.items():
        since = now - days * 86400 if days else 0
        c = [x for x in rows if (x[1] or 0) >= since]
        out[key] = {"n": len(c), "wins": sum(1 for x in c if (x[0] or 0) > 0),
                    "pnl": round(sum(x[0] or 0 for x in c), 2), "cost": round(sum(x[2] or 0 for x in c), 2)}
    open_cost = sum(position_cost(r) or 0 for r in open_rows)
    open_pnl = sum(r.get("total_pnl") or 0 for r in open_rows)
    all_cost = out["all"]["cost"] + open_cost
    out["roi_all"] = (out["all"]["pnl"] + open_pnl) / all_cost if all_cost > 0 else None
    n = len(rows) + len(open_rows)
    out["avg_bet"] = all_cost / n if n else None
    priced = [(x[4], x[2]) for x in rows if x[4] is not None and x[2]] + [(r.get("avg_price"), position_cost(r)) for r in open_rows
                                                                          if r.get("avg_price") is not None and position_cost(r)]
    weight = sum(c for _, c in priced)
    out["avg_entry"] = sum(p * c for p, c in priced) / weight if weight else None
    holds = sorted((x[1] - x[3]) / 86400 for x in rows if x[1] and x[3] and x[1] >= x[3])
    out["hold_days"] = holds[len(holds) // 2] if holds else None
    firsts = [x[3] for x in rows if x[3]] + [pm.num(r.get("first_entry_at")) for r in open_rows if r.get("first_entry_at")]
    out["per_week"] = sum(1 for f in firsts if f >= now - 30 * 86400) * 7 / 30
    lasts = [x[1] for x in rows if x[1]] + [pm.num(r.get("last_event_at")) for r in open_rows if r.get("last_event_at")]
    out["last"] = max(lasts) if lasts else None
    pnls = [x[0] for x in rows if x[0] is not None]
    out["best"] = max(pnls) if pnls else None
    out["worst"] = min(pnls) if pnls else None
    return out


def drawdown_months(points):
    """Largest fall of the result from its best value so far (in $ and as a share of the best capital proxy) and
    how many of the last 8 months the result grew, from the daily P&L series of the Data API."""
    pts = [p for p in points if p.get("pnl") is not None]
    if len(pts) < 2:
        return {"max_dd": None, "months_up": None, "months": 0}
    peak, worst = pts[0]["pnl"], 0.0
    for p in pts:
        peak = max(peak, p["pnl"])
        worst = min(worst, p["pnl"] - peak)
    by_month = {}
    for p in pts:
        m = time.strftime("%Y-%m", time.gmtime(p["t"]))
        by_month.setdefault(m, [p["pnl"], p["pnl"]])[1] = p["pnl"]
    changes, prev_end = [], None
    for m in sorted(by_month):
        start, end = by_month[m]
        changes.append(end - (prev_end if prev_end is not None else start))
        prev_end = end
    changes = changes[-8:]
    return {"max_dd": worst, "months_up": sum(1 for c in changes if c > 0), "months": len(changes)}


def compute_wallet(db, wallet):
    """Full statistics of one wallet. Large wallets are capped and marked partial."""
    wallet = pm.address(wallet)
    networth = pm.value(db, wallet, gap=GAP)["data"]
    stats = pm.user_stats(db, wallet, gap=GAP)["data"] or {}
    open_rows, open_capped = _all_positions(wallet, "OPEN")
    closed, closed_capped = closed_positions(db, wallet, open_rows)
    pnls = [r["total_pnl"] for r in open_rows] + [x[0] for x in closed.values()]
    gains = sum(p for p in pnls if (p or 0) > 0)
    losses = sum(p for p in pnls if (p or 0) < 0)
    total = len(pnls)
    ps = position_stats(open_rows, closed)
    # 1.34.0: wins are settled positions in profit out of settled positions (open ones in profit used to count)
    wins, settled = ps["all"]["wins"], ps["all"]["n"]
    points = pm.user_pnl(db, wallet, interval="1m", fidelity="1d", gap=GAP)["data"] or []
    pnl15, eff, streak = _series_stats(points)
    base = networth if networth and networth > 1000 else None
    pct15 = (pnl15 / base * 100) if pnl15 is not None and base else None
    with store.tx(db):
        db.execute("INSERT OR IGNORE INTO wallets(wallet) VALUES(?)", (wallet,))
        db.execute("""UPDATE wallets SET positions=?, active=?, gains=?, losses=?, wins=?, win_rate=?, networth=?,
                      pnl=COALESCE(pnl, ?), volume=COALESCE(volume, ?), pnl_15d=?, pct_15d=?, cap_eff_30d=?, streak=?,
                      join_date=?, partial=?, stats_at=?, hot_at=?, error='', priority=0, pstats=? WHERE wallet=?""",
                   (total, len(open_rows), gains, losses, wins, (wins / settled * 100) if settled else None, networth,
                    stats.get("pnl"), stats.get("volume"), pnl15, pct15, eff, streak, stats.get("join_date"),
                    int(open_capped or closed_capped), time.time(), time.time(), json.dumps(ps, separators=(",", ":")), wallet))
    return wallet_row(db, wallet)


def next_wallet(db, skip=()):
    """Wallet that most needs fresh statistics: requested ones first, then the oldest. `skip`: being computed."""
    skip = list(skip)
    busy = f" AND wallet NOT IN ({','.join('?' * len(skip))})" if skip else ""
    row = db.execute(f"""SELECT wallet FROM wallets WHERE (stats_at IS NULL OR stats_at < ? OR priority > 0)
                        AND (error = '' OR stats_at IS NULL OR stats_at < ?){busy}
                        ORDER BY priority DESC, stats_at IS NOT NULL, stats_at LIMIT 1""",
                     (time.time() - STATS_TTL, time.time() - 3600, *skip)).fetchone()
    return row[0] if row else None


def request_stats(db, wallet):
    db.execute("INSERT INTO wallets(wallet, priority) VALUES(?,1) ON CONFLICT(wallet) DO UPDATE SET priority=1", (wallet,))


def tags_for(w, rank=None):
    tags = []
    if (w.get("networth") or 0) >= 1_000_000:
        tags.append("whale")
    if (w.get("win_rate") or 0) >= 70 and (w.get("positions") or 0) >= 50:
        tags.append("sniper")
    if (w.get("active") or 0) >= 100:
        tags.append("active")
    if w.get("join_date") and time.time() - w["join_date"] < 60 * 86400:
        tags.append("rookie")
    if (w.get("streak") or 0) >= 5:
        tags.append("hot")
    if (w.get("streak") or 0) <= -5:
        tags.append("loser")
    if rank is not None and rank <= 10:
        tags.append("top10")
    return tags


def wallet_row(db, wallet):
    w = store.one(db.execute("SELECT * FROM wallets WHERE wallet=?", (wallet,)))
    if not w:
        return None
    rank = db.execute("SELECT rank FROM board WHERE board='overall:all' AND wallet=?", (wallet,)).fetchone()
    w["tags"] = tags_for(w, rank[0] if rank else None)
    w["ready"] = w["stats_at"] is not None
    return w


SORTS = {"rank": "b.rank", "positions": "w.positions", "active": "w.active", "gains": "w.gains", "losses": "w.losses",
         "win": "w.win_rate", "networth": "w.networth", "pnl": "b.pnl", "volume": "b.volume", "name": "b.name",
         "pnl_15d": "w.pnl_15d", "score": "s.score"}
# 1.34.0: sorts by the trader's own statistics of the chosen period, computed from `pstats` after the query
PERIOD_SORTS = {"roi", "pwin", "bets", "last"}
PERIODS = ("day", "week", "month", "all")


def period_figures(pstats, period):
    """The figures of one period for the list: ROI, wins, settled bets; for all time ROI also counts open positions."""
    ps = jsonx.loads(pstats) if isinstance(pstats, str) and pstats else (pstats or {})
    p = ps.get(period) or {}
    roi = ps.get("roi_all") if period == "all" else (p["pnl"] / p["cost"] if p.get("cost") else None)
    return {"roi": roi, "settled": p.get("n"), "pwins": p.get("wins"), "pwin": (p["wins"] / p["n"] * 100) if p.get("n") else None,
            "last": ps.get("last"), "per_week": ps.get("per_week")}
RANGES = {"pnl": "b.pnl", "networth": "w.networth", "active": "w.active", "gains": "w.gains",
          "losses": "w.losses", "positions": "w.positions", "win": "w.win_rate"}


def win_histogram(db, board):
    """Traders of a board in each 5% of the win rate (20 bins), whatever the filters: the filter shows how many fall in
    a range before it is applied (1.35)."""
    bins = [0] * 20
    for b, n in db.execute("""SELECT MIN(19, MAX(0, CAST(w.win_rate / 5 AS INTEGER))), COUNT(*) FROM board b JOIN wallets w ON w.wallet=b.wallet
                              WHERE b.board=? AND w.win_rate IS NOT NULL GROUP BY 1""", (board,)):
        bins[int(b)] += n
    return bins


def listing(db, q):
    """Rating table: tabs (overall/whales/sports/crypto/politics), category, sort, filters, paging."""
    tab = q.get("tab", "leaderboard")
    category = q.get("category") or ("overall" if tab in {"leaderboard", "whales"} else tab)
    if category not in pm.LEADER_CATEGORIES:
        category = "overall"
    period = q.get("period") if q.get("period") in PERIODS else "all"
    name = ensure_board(db, category, period)
    if category not in BOARDS or period != "all":
        db.execute("""UPDATE wallets SET priority=MAX(priority, 1) WHERE stats_at IS NULL AND wallet IN
                      (SELECT wallet FROM board WHERE board=?)""", (name,))
    default = "networth" if tab == "whales" else "pnl"
    sort = q.get("sort") if q.get("sort") in SORTS or q.get("sort") in PERIOD_SORTS else default
    direction = "ASC" if q.get("dir") == "asc" else "DESC"
    where, params = ["b.board=?"], [name]
    if q.get("search"):
        where.append("(b.name LIKE ? OR b.wallet LIKE ?)")
        params += ["%" + q["search"][:60] + "%"] * 2
    if q.get("active") == "1":
        where.append("COALESCE(w.active, 1) > 0")
    for key, col in RANGES.items():
        lo, hi = pm.num(q.get(key + "_min")), pm.num(q.get(key + "_max"))
        if lo is not None:
            where.append(f"{col} >= ?")
            params.append(lo)
        if hi is not None:
            where.append(f"{col} <= ?")
            params.append(hi)
    size = int(q.get("size") or 25) if str(q.get("size") or "25").isdigit() else 25
    size = size if size in {10, 25, 50, 100} else 25
    page = max(1, int(q.get("page") or 1)) if str(q.get("page") or "1").isdigit() else 1
    sql = f"""SELECT b.rank, b.wallet, b.name, b.image, b.pnl, b.volume, w.positions, w.active, w.gains, w.losses, w.wins,
              w.win_rate, w.networth, w.pnl_15d, w.pct_15d, w.streak, w.join_date, w.partial, w.stats_at, w.pstats,
              s.kind, CASE WHEN s.profiled IS NULL THEN NULL ELSE s.score END AS score
              FROM board b LEFT JOIN wallets w ON w.wallet=b.wallet LEFT JOIN scout_wallets s ON s.wallet=b.wallet WHERE {' AND '.join(where)}"""
    order = SORTS.get(sort, "b.rank")
    rows = store.rows(db.execute(sql + f" ORDER BY {order} IS NULL, {order} {direction}, b.rank", params))
    tag = q.get("tag")
    for r in rows:
        r["tags"] = tags_for(r, r["rank"] if category == "overall" else None)
        r["kind_label"] = scout.TYPES.get(r["kind"], r["kind"]) if r.get("kind") else None
        r.update(period_figures(r.pop("pstats"), period))
    if sort in PERIOD_SORTS:
        key = {"roi": "roi", "pwin": "pwin", "bets": "settled", "last": "last"}[sort]
        rows.sort(key=lambda r: (r[key] is None, -(r[key] or 0) if direction == "DESC" else (r[key] or 0)))
    if tag in TAGS:
        rows = [r for r in rows if tag in r["tags"]]
    total = len(rows)
    ranges = {k: [min((r[k2] for r in rows if r[k2] is not None), default=None), max((r[k2] for r in rows if r[k2] is not None), default=None)]
              for k, k2 in (("pnl", "pnl"), ("networth", "networth"), ("active", "active"), ("gains", "gains"),
                            ("losses", "losses"), ("positions", "positions"), ("win", "win_rate"))}
    ready = sum(1 for r in rows if r["stats_at"])
    return {"rows": rows[(page - 1) * size: page * size], "total": total, "page": page, "size": size, "sort": sort,
            "dir": direction.lower(), "category": category, "tab": tab, "ranges": ranges, "ready": ready, "period": period,
            "hist": {"win": win_histogram(db, name)},
            "tags": TAGS}


def scout_brief(db, wallet):
    """Nebula's own look at a wallet (1.28.0): type of player and score, with the facts behind them, when scouted."""
    row = db.execute("SELECT kind, score, profiled, metrics FROM scout_wallets WHERE wallet=?", (wallet,)).fetchone()
    if not row or row[2] is None:
        return None
    m = jsonx.loads(row[3] or "{}")
    return {"kind": row[0], "kind_label": scout.TYPES.get(row[0], row[0]), "score": row[1], "profiled": row[2],
            "n": m.get("n") or 0, "wins": m.get("wins") or 0, "wr": m.get("wr"), "roi": m.get("roi"),
            "recent_n": m.get("recent_n") or 0, "hold_days": m.get("hold_days")}


def brief(db, wallet):
    """1.37: what the hover card over a trader's name shows — only what Nebula already keeps, no network call."""
    w = pm.address(wallet).lower()
    row = store.one(db.execute("""SELECT wallet, name, image, pnl, pnl_15d, win_rate, volume, networth, pstats
                                  FROM wallets WHERE wallet=?""", (w,)))
    if not row:
        return {"wallet": w, "known": False}
    ps = jsonx.loads(row.pop("pstats") or "null") or {}
    whole = ps.get("all") or {}
    out = {**row, "known": True, "roi": ps.get("roi_all"), "settled": whole.get("n"), "wins": whole.get("wins"),
           "per_week": ps.get("per_week"), "last": ps.get("last")}
    sb = scout_brief(db, w)
    if sb:
        out.update(score=sb["score"], kind_label=sb["kind_label"])
    return out


def hot(db, limit=10):
    rows = store.rows(db.execute("""SELECT b.rank, b.wallet, b.name, b.image, b.pnl, w.pnl_15d, w.pct_15d, w.networth
                                    FROM board b JOIN wallets w ON w.wallet=b.wallet
                                    WHERE b.board='overall:all' AND w.pct_15d IS NOT NULL AND w.pnl_15d > 0
                                    ORDER BY w.pnl_15d DESC LIMIT ?""", (limit,)))
    if len(rows) < limit:
        seen = {r["wallet"] for r in rows}
        extra = store.rows(db.execute("""SELECT b.rank, b.wallet, b.name, b.image, b.pnl, NULL AS pnl_15d, NULL AS pct_15d, NULL AS networth
                                         FROM board b WHERE b.board='overall:all' ORDER BY b.rank LIMIT ?""", (limit * 2,)))
        rows += [r for r in extra if r["wallet"] not in seen][: limit - len(rows)]
    for i, r in enumerate(rows):
        r["hot_rank"] = i + 1
    return rows


def categories(db, wallet):
    """Per-category rank, PnL and volume from the leaderboard; position counts when computed."""
    wallet = pm.address(wallet)
    out = []
    for cat in pm.LEADER_CATEGORIES[1:]:
        try:
            row = pm.leaderboard(db, period="all", category=cat, user=wallet, ttl=3600)["data"]
        except (pm.UpstreamError, LookupError, ValueError):
            row = None
        if row and (row.get("volume") or 0) > 0:
            out.append({"category": cat, **row})
    cached = db.execute("SELECT detail FROM wallet_categories WHERE wallet=?", (wallet,)).fetchone()
    detail = jsonx.loads(cached[0]) if cached else {}
    for r in out:
        r.update(detail.get(r["category"], {}))
    out.sort(key=lambda r: -(r.get("pnl") or 0))
    return {"rows": out, "detail_ready": bool(detail), "detail_at": detail.get("_at")}


def compute_categories(db, wallet, limit_events=150):
    """Group a wallet's recent positions by event category (positions, active, markets, win rate, gains/losses)."""
    rows = []
    for status in ("OPEN", "CLOSED"):
        page = pm.positions_page(user=wallet, status=status, sort="TIMESTAMP", limit=1000, gap=GAP)
        rows += page["rows"]
    slugs = []
    for r in rows:
        if r.get("event_slug") and r["event_slug"] not in slugs:
            slugs.append(r["event_slug"])
    tagmap = pm.events_tags(db, slugs[:limit_events])
    groups = {}
    for r in rows:
        for cat in set(tagmap.get(r.get("event_slug"), [])) & set(pm.LEADER_CATEGORIES[1:]):
            g = groups.setdefault(cat, {"positions": 0, "active": 0, "markets": set(), "wins": 0, "gains": 0.0, "losses": 0.0})
            g["positions"] += 1
            g["active"] += 1 if r["status"] == "OPEN" else 0
            g["markets"].add(r.get("condition_id"))
            pnl = r.get("total_pnl") or 0
            g["wins"] += 1 if pnl > 0 else 0
            g["gains"] += max(pnl, 0)
            g["losses"] += min(pnl, 0)
    detail = {k: {"positions": g["positions"], "active": g["active"], "markets": len(g["markets"]),
                  "win_rate": g["wins"] / g["positions"] * 100 if g["positions"] else None,
                  "gains": g["gains"], "losses": g["losses"]} for k, g in groups.items()}
    detail["_at"] = time.time()
    db.execute("INSERT OR REPLACE INTO wallet_categories(wallet, detail, at) VALUES(?,?,?)", (wallet, json.dumps(detail), detail["_at"]))
    return detail
