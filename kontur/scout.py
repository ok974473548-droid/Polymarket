"""Player scouting for the autopilot.

Finds candidates on Polymarket leaderboards, turns each wallet's history into "copy bets" (what a
copier would have earned entering a little later and paying fees), and measures how reliably those
copies win. The design is described in AUTOPILOT.md.

Key detail: losing positions are rarely redeemed, so they stay OPEN with redeemable=true and a price
of $0. Resolved OPEN positions are therefore counted together with CLOSED ones; otherwise the win
rate would be heavily inflated.
"""

import collections
import json
import functools
import math
import os
import re
import statistics
import time
from datetime import datetime, timezone

from . import jsonx
from . import categories
from . import db as store
from . import state as svc
from . import packs
from . import polymarket as pm

# Minimum gap between scouting calls to one host, shared by all scouting threads (~16 requests/s).
GAP = float(os.environ.get("KONTUR_SCOUT_GAP", "0.06"))
THREADS = max(1, int(os.environ.get("KONTUR_SCOUT_THREADS", "6")))
DAY = 86400
LOOKBACK_DAYS = 180          # profile window, by entry date
HISTORY_WINDOWS = (7, 30, 90, 180)
CRAWL_DAYS = LOOKBACK_DAYS + 60  # the extra 60 days feed the history check
DELAY = 60                   # seconds between the leader's fill and the copy, for slippage
PAGE = 500
MAX_PAGES = {"CLOSED": 12, "OPEN": 8}
MIN_COST = 5.0
PRICE_MIN, PRICE_MAX = 0.02, 0.97
PUSH = 0.002                 # |return| below this is neither a win nor a loss
DEFAULT_SLIP = 0.005
PROFILE_TTL = 72 * 3600
ROSTER_TTL = 6 * 3600
DISCOVER_EVERY = 6 * 3600
SHORT_TERM = re.compile(r"up or down|updown", re.I)

# Selection rules shared with the autopilot settings (values in the units shown in the UI).
DEFAULTS = {
    "min_bets": 40,       # decided copy bets in the window
    "min_wr": 70,         # %, copy win rate
    "min_lb": 60,         # %, Wilson lower bound of the win rate
    "min_roi": 3,         # %, average return of one copy
    "min_edge": 0.02,     # $ per share over the entry price
    "max_top_share": 40,  # %, share of profit from the best bet
    "min_recent": 2,      # new bets in the last 14 days
    "max_slip": 0.03,     # $, median price move 60 s after the leader's buys
    "selection": "skill",  # "skill": wins against the price paid; "winrate": the share of winning copies (until 1.10.0)
    "min_skill_edge": 2,  # %, return of a copy over what its price promised, shrunk by the amount of evidence
    "min_payout": 1.5,    # x stake: a copy is bought only if a win pays back at least this much (1.12.0)
    "min_leader_trade": 5,  # $, smallest buy of a player that is copied (smaller ones are skipped)
    # by category (1.16.0): "off" — the player as a whole; "soft" — not in categories where the player loses to the
    # price; "strict" — only in categories where the player's skill is proven
    "cat_mode": "off",      # history (research/categories_check.py, 25.11.2026): neither mode beat "off"
    "cat_min_events": 10,   # events of a category before it is judged on its own
    "history_window": "auto",  # 90 days, extended to 180 when either sample minimum is not met
    "history_min_events": 15,
    "retention_mode": "profit",  # net results; "legacy" preserves the old win-rate rules
}
CAT_MODES = {"off": "Без учёта категорий", "soft": "Мягко: кроме слабых категорий", "strict": "Строго: только сильные категории"}
K_CAT = 10                # events of a category for half weight against the player's overall edge
SELECTIONS = {"skill": "Умение против цены", "winrate": "Доля выигрышей"}
METRICS_VERSION = 6       # 5: precomputed history windows and return-based selection; 6: fee by market topic, same-day events as one cluster (1.49)
SKILL_MIN_BETS, SKILL_MIN_EVENTS = 20, 15
K_SHRINK = 40             # events of evidence for half weight
BH_Q = 0.10               # false discovery rate across all candidates (Benjamini–Hochberg)

TYPES = {
    "directional": "Направленный",
    "short_crypto": "Краткосрочные крипторынки",
    "market_maker": "Маркетмейкер",
    "sniper": "Скупщик почти решённых",
    "hft": "Высокочастотный бот",
    "scalper": "Скальпер",
    "thin": "Мало истории",
}


# ---------------------------------------------------------------- maths

FEE_RATE = 0.05     # Historical model only: market-specific fees/old order books are not stored in the position pack.
# (until 1.10.0 the estimate used 0.02, two and a half times less than the copies actually paid)

# 1.49: Polymarket's taker fee rate by topic (docs.polymarket.com/trading/fees, December 2026); until 1.49 the model
# charged 0.05 everywhere — five times too much on politics outside elections, economics, culture, weather and most
# crypto, and a fee where geopolitics has none.
FEE_BY_CAT = {"sports": 0.05, "esports": 0.05, "tech": 0.05, "other": 0.05, "crypto": 0.01, "weather": 0.01,
              "culture": 0.01, "geopolitics": 0.0}
ELECTION = re.compile(r"election|elected|win the|seats|vote|ballot|primary|nominee|mayor|president|prime minister|"
                      r"governor|senate|parliament|referendum|chancellor|coalition", re.I)
ECONOMY = re.compile(r"\bfed\b|interest rate|rate (cut|hike)|cpi|inflation|gdp|unemployment|jobs report|payrolls|"
                     r"recession|central bank|bank of |ecb|boj|tariff", re.I)


@functools.lru_cache(maxsize=1 << 16)
def fee_rate_of(cat, title=""):
    """Taker fee rate of a market by its topic (the category and, for politics and finance, the question)."""
    if cat == "politics":
        return 0.05 if ELECTION.search(title or "") else 0.01
    if cat == "finance":
        return 0.01 if ECONOMY.search(title or "") else 0.05
    return FEE_BY_CAT.get(cat, FEE_RATE)


def bet_fee_rate(b, cats=None):
    """Fee rate of a stored bet's market: short crypto rounds 0.05, the rest by topic."""
    if b.get("short"):
        return 0.05
    return fee_rate_of(_cat_of(b, cats), b.get("title") or "")


def fee_est(price, rate=FEE_RATE):
    """Estimated per-share fee used by the historical copy model."""
    return rate * price * (1 - price)


def payout(price, rate=FEE_RATE):
    """What a winning copy pays back per dollar spent: $1 a share over the price with the fee (×2 at $0.488)."""
    return 1.0 / (price + fee_est(price, rate)) if price > 0 else float("inf")


CALIB_KEY = "calibration"
CALIB_EVERY = 6 * 3600
CALIB_MIN = 30          # a price band with fewer decided bets says nothing


def calibration(bets_iter):
    """How often an outcome bought at a price came true, by 10¢ bands (1.36, «точность цены»).

    Counts only bets decided by the market (resolved, or closed at a payout of 0 or 1); a bet sold before the
    result says nothing about the price. One bet per outcome token. Returns [{lo, hi, n, won}] for every band
    with at least CALIB_MIN bets — what share of 60–70¢ buys won, and so on."""
    bins = [[0, 0] for _ in range(10)]
    for b in bets_iter:
        if b.get("entry") is None:
            continue
        x, paid = decided_exit(b)
        if x not in (0.0, 1.0) or not paid:
            continue
        i = min(9, max(0, int(b["entry"] * 10)))
        bins[i][0] += 1
        bins[i][1] += x == 1.0
    return [{"lo": i / 10, "hi": (i + 1) / 10, "n": n, "won": round(w / n, 4)} for i, (n, w) in enumerate(bins) if n >= CALIB_MIN]


def refresh_calibration(db, now=None):
    """Recounts the price accuracy over all stored bets of the scouted players and keeps it in kv."""
    def every_bet():
        for (blob,) in db.execute("SELECT data FROM scout_packs"):
            try:
                yield from packs.unpack(blob)
            except (ValueError, OSError):
                continue
    rows = calibration(every_bet())
    svc.put(db, CALIB_KEY, json.dumps({"at": now or time.time(), "bins": rows,
                                            "n": sum(r["n"] for r in rows)}, separators=(",", ":")))
    return rows


def calibration_of(db):
    """The stored price accuracy, or None before the first count."""
    raw = svc.get(db, CALIB_KEY)
    try:
        return jsonx.loads(raw) if raw else None
    except ValueError:
        return None


def payout_price(times):
    """The highest price at which a winning copy still pays back `times` its cost (×1.5: $0.655, ×2: $0.488)."""
    lo, hi = 0.0, 1.0
    for _ in range(40):
        mid = (lo + hi) / 2
        if payout(mid) >= times:
            lo = mid
        else:
            hi = mid
    return lo


ENTRY_BINS = 20                 # entry prices of decided bets, in steps of $0.05


def wilson_lb(wins, n, z=1.96):
    if n <= 0:
        return 0.0
    p = wins / n
    z2 = z * z
    centre = p + z2 / (2 * n)
    spread = z * math.sqrt(p * (1 - p) / n + z2 / (4 * n * n))
    return max(0.0, (centre - spread) / (1 + z2 / n))


def copy_result(entry, exit_price, slip, resolved, rate=FEE_RATE):
    """Return per $1 and per-share edge of a copy that entered `slip` dollars worse than the leader."""
    e = min(0.995, max(0.001, entry + slip))
    fb = fee_est(e, rate)
    fs = 0.0 if resolved else fee_est(exit_price, rate)
    gain = exit_price - fs - e - fb
    return gain / (e + fb), gain


def _date_ts(value):
    if not value:
        return None
    try:
        d = datetime.fromisoformat(str(value).replace("Z", "+00:00"))
    except ValueError:
        return None
    if d.tzinfo is None:
        d = d.replace(tzinfo=timezone.utc)
    return d.timestamp()


def _clamp(x, lo=0.0, hi=1.0):
    return max(lo, min(hi, x))


SETTLE_EDGE = 0.0005  # exits this close to $0 / $1 are payouts at resolution (the Data API rounds the average entry price)


def settled(x):
    """An exit price with the rounding noise of a payout removed: 0.99990 -> 1.0 (until 1.4.4 such exits stayed as they were)."""
    if x is None:
        return None
    return 1.0 if x >= 1 - SETTLE_EDGE else 0.0 if x <= SETTLE_EDGE else x


def decided_exit(b):
    """Exit price of a decided bet and whether it was paid out at resolution (no fee on the way out)."""
    x = settled(b["exit"])
    return x, b["state"] == "resolved" or x in (0.0, 1.0)


# ---------------------------------------------------------------- bets from positions

def bet_from_position(r, now):
    """Compact bet from a Data API v2 position, or None when it cannot be a copy bet."""
    entry, size = r.get("avg_price"), r.get("total_size")
    if entry is None or not size or size <= 0:
        return None
    opened = pm.num(r.get("first_entry_at")) or pm.num(r.get("last_event_at"))
    last = pm.num(r.get("last_event_at")) or opened
    if not opened:
        return None
    end_ts = _date_ts(r.get("end_date"))
    title = str(r.get("title") or "")[:160]
    bet = {"token": str(r.get("token_id") or ""), "condition": str(r.get("condition_id") or "").lower(),
           "oidx": r.get("outcome_index"), "outcome": str(r.get("outcome") or "")[:40], "title": title,
           "event_slug": str(r.get("event_slug") or "")[:240], "entry": float(entry), "size": float(size),
           "opened": float(opened), "end": end_ts,
           "short": int(bool(SHORT_TERM.search(title) or SHORT_TERM.search(str(r.get("slug") or "")))),
           "state": "open", "exit": None, "closed": None, "mark": r.get("current_price")}
    if str(r.get("status")).upper() == "CLOSED":
        realized = r.get("realized_pnl") or 0.0
        bet["state"] = "closed"
        bet["exit"] = settled(_clamp(entry + realized / size))
        bet["closed"] = float(last)
    elif r.get("redeemable"):
        price = r.get("current_price")
        if price is None:
            return None
        bet["state"] = "resolved"
        bet["exit"] = 1.0 if price >= 0.5 else 0.0
        bet["closed"] = float(end_ts if end_ts and end_ts <= now else max(last, opened))
    return bet


SYNC_MARGIN = 86400          # re-read a day of closed positions on top: the Data API indexes with a delay


def crawl(wallet, since, now=None, prev=None, prev_at=None, prev_partial=False):
    """Positions of a wallet active since `since`, newest first, both statuses.

    With `prev` (the bets stored at `prev_at`): open positions are read in full as before, closed ones only if
    their last event is after prev_at minus a day; closed positions do not change, so the result is the same
    as a full crawl, for a fraction of the traffic. A position bought again (open now) leaves the closed set.
    """
    now = now or time.time()
    incremental = prev is not None and bool(prev_at)
    bets, partial, open_tokens = [], False, set()
    closed_rows = 0
    for status in ("CLOSED", "OPEN"):
        cursor, pages = "", 0
        start = int(prev_at - SYNC_MARGIN) if incremental and status == "CLOSED" else None
        while True:
            page = pm.positions_page(user=wallet, status=status, sort="TIMESTAMP", direction="DESC", limit=PAGE,
                                     cursor=cursor, start=start, gap=GAP)
            rows = page["rows"]
            for r in rows:
                if status == "OPEN":
                    open_tokens.add(str(r.get("token_id") or ""))
                b = bet_from_position(r, now)
                if b and b["opened"] >= since - 30 * DAY:
                    bets.append(b)
            pages += 1
            closed_rows += len(rows) if status == "CLOSED" else 0
            cursor = page["next"]
            oldest = min((pm.num(r.get("last_event_at")) or now for r in rows), default=0)
            if not cursor or not rows or oldest < since:
                break
            if pages >= MAX_PAGES[status]:
                if incremental and status == "CLOSED":
                    # more changed than a full crawl would read: fall back to a full crawl
                    return crawl(wallet, since, now)
                partial = True
                break
    if not incremental:
        return bets, partial
    merged = {b["token"]: b for b in prev if b["state"] == "closed" and b["token"] not in open_tokens
              and b["opened"] >= since - 30 * DAY}
    for b in bets:  # fresh closed, then open/resolved: the newest record of a token wins, as in a full crawl
        merged[b["token"]] = b
    out = list(merged.values())
    closed = sorted((b for b in out if b["state"] == "closed"), key=lambda b: -(b["closed"] or 0))
    cap = MAX_PAGES["CLOSED"] * PAGE
    if len(closed) > cap or prev_partial:  # a full crawl keeps only the newest `cap` closed positions
        keep = {id(b) for b in closed[:cap]}
        out = [b for b in out if b["state"] != "closed" or id(b) in keep]
        partial = partial or prev_partial or len(closed) > cap
    return out, partial


def measure_slip(trades, now=None, samples=12):
    """Median price change DELAY seconds after the leader's recent buys (positive = the copy pays more)."""
    now = now or time.time()
    picked, seen = [], set()
    for t in trades:
        if (t.get("side") or "").upper() != "BUY" or not t.get("price") or not t.get("size"):
            continue
        ts = int(t.get("timestamp") or 0)
        tok = str(t.get("token_id") or "")
        if t["price"] * t["size"] < MIN_COST or tok in seen or ts > now - DELAY - 120:
            continue
        if not PRICE_MIN <= t["price"] <= PRICE_MAX:
            continue
        seen.add(tok)
        picked.append((tok, ts, t["price"]))
        if len(picked) >= samples:
            break
    moves = []
    for tok, ts, price in picked:
        try:
            pts = pm.price_window(tok, ts - 60, ts + DELAY + 900, fidelity=1, gap=GAP)
        except (pm.UpstreamError, LookupError, ValueError):
            continue
        after = next((p for t, p in pts if t >= ts + DELAY), None)
        if after is not None:
            moves.append(after - price)
    if not moves:
        return None
    return {"median": statistics.median(moves), "samples": len(moves),
            "over": sum(1 for m in moves if m > DEFAULTS["max_slip"]) / len(moves)}


# ---------------------------------------------------------------- profile

def _decided(bets, slip, start, end, cats=None):
    out = []
    for b in bets:
        if b["state"] == "open" or b["closed"] is None or b["closed"] > end:
            continue
        if not start <= b["opened"] <= end:
            continue
        if not PRICE_MIN <= b["entry"] <= PRICE_MAX or b["entry"] * b["size"] < MIN_COST or b["short"]:
            continue
        x, paid = decided_exit(b)
        r, edge = copy_result(b["entry"], x, slip, paid, bet_fee_rate(b, cats))
        if abs(r) < PUSH:
            continue
        out.append({"closed": b["closed"], "opened": b["opened"], "r": r, "edge": edge, "entry": b["entry"],
                    "win": r > 0, "hold": max(0.0, b["closed"] - b["opened"]) / DAY,
                    "resolved_outcome": x if b["state"] == "resolved" else None,
                    "ev": b.get("event_slug") or b.get("condition") or b["token"],
                    "cat": _cat_of(b, cats)})
    out.sort(key=lambda x: x["closed"])
    return out


def _cat_of(b, cats):
    slug = b.get("event_slug") or ""
    return (cats or {}).get(slug) or categories.of_text(slug, b.get("title") or "")


def event_titles(bets, now, lookback=LOOKBACK_DAYS):
    """{event slug: title} of the bets a profile is judged on (their categories are looked up)."""
    start = now - lookback * DAY
    return {b["event_slug"]: b.get("title") or "" for b in bets if b.get("event_slug") and b["opened"] >= start}


def cat_stats(d, slip, overall=None):
    """Skill against the price in each category (1.16.0): the same per-event copy return as skill_stats, with its
    t statistic and p-value, and an edge drawn towards the player's overall edge while the category has few events
    (half weight at K_CAT events), so six lucky esports events are not yet a specialist."""
    by = {}
    for x in d:
        c = by.setdefault(x["cat"], {})
        e = c.setdefault(x["ev"], [0.0, 0.0, 0])
        e[0] += (1.0 if x["win"] else 0.0) - min(0.995, x["entry"] + slip)
        e[1] += x["r"]
        e[2] += 1
    base = overall["edge"] if overall else 0.0
    out = {}
    for cat, evs in by.items():
        n_ev = len(evs)
        rets = [e[1] / e[2] for e in evs.values()]
        mean = statistics.mean(rets)
        sd = statistics.pstdev(rets) if n_ev > 1 else 0.0
        t = mean / (sd / math.sqrt(n_ev)) if sd > 0 else (0.0 if mean == 0 else math.copysign(8.0, mean))
        excess = sum(e[0] for e in evs.values()) / sum(e[2] for e in evs.values())
        out[cat] = {"n": sum(e[2] for e in evs.values()), "n_ev": n_ev, "mean": round(mean, 5),
                    "edge": round((n_ev * mean + K_CAT * base) / (n_ev + K_CAT), 5),
                    "excess": round(excess * n_ev / (n_ev + K_CAT), 5), "t": round(t, 3),
                    "p": 0.5 * math.erfc(t / math.sqrt(2))}
    return out


def overall_ok(m, s, cut):
    """The selected window passes the model's return checks; this is not proof of future profit."""
    m = metric_view(m, s)
    sk = m.get("skill")
    return not m["analysis"]["pending"] and bool(sk) and cut is not None and cut > 0 and sk["p"] <= cut \
        and sk["edge"] * 100 >= s["min_skill_edge"] and (_profit_mode(s) or sk["excess"] > 0)


def cat_verdict(cs, s, cut):
    """strong: skill proven in this category; weak: enough events and the copies lose to the price;
    neutral: enough events, not proven either way; unknown: too few events."""
    if not cs or cs["n_ev"] < s["cat_min_events"]:
        return "unknown"
    if cut and cs["p"] <= cut and cs["edge"] * 100 >= s["min_skill_edge"] and (_profit_mode(s) or cs["excess"] > 0):
        return "strong"
    if cs["edge"] <= 0 or (not _profit_mode(s) and cs["excess"] <= 0):
        return "weak"
    return "neutral"


def cat_decision(m, cat, s, cut, cat_cut):
    """(copy?, verdict) for a buy of this category: strict copies strong categories only; soft copies strong ones,
    and neutral or unknown ones of a player whose skill is proven as a whole; off copies everything."""
    mode = s.get("cat_mode", "off")
    if mode == "off":
        return True, None
    m = metric_view(m, s)
    if m["analysis"]["pending"]:
        return False, "pending"
    v = cat_verdict((m.get("cats") or {}).get(cat), s, cat_cut)
    if v == "strong":
        return True, v
    if mode == "strict" or v == "weak":
        return False, v
    # proven as a whole: by skill against the price, or (win-rate selection) by having been selected at all
    return (overall_ok(m, s, cut) if _profit_mode(s) or s.get("selection", "skill") == "skill" else True), v


def strong_cats(m, s, cat_cut):
    return [c for c, cs in (m.get("cats") or {}).items() if cat_verdict(cs, s, cat_cut) == "strong"]


def skill_stats(d, slip, min_bets=SKILL_MIN_BETS, min_events=SKILL_MIN_EVENTS):
    """How much better a player's copies did than their price promised (research/compare_logics.py, logic L3).

    A copy bought at p wins with probability p if the price is fair, so its "excess" is win - p. Bets of one event
    move together, so the evidence is counted by event: the mean copy return of each event, its t statistic over
    events and a one-sided p-value. Edge and excess are shrunk towards zero by n / (n + 40) events. None when the
    history is too short to say."""
    if len(d) < min_bets:
        return None
    by = {}
    for x in d:
        e = by.setdefault(x["ev"], [0.0, 0.0, 0, x.get("cat") or "", 0.0])
        e[0] += (1.0 if x["win"] else 0.0) - min(0.995, x["entry"] + slip)
        e[1] += x["r"]
        e[2] += 1
        e[4] = max(e[4], x.get("closed") or 0.0)
    n_ev = len(by)
    if n_ev < min_events:
        return None
    rets = [e[1] / e[2] for e in by.values()]
    mean = statistics.mean(rets)
    # 1.49: events of one category decided on the same day (an election night, a slate of games) move together, so
    # the spread of the mean is counted over these clusters (cluster-robust); one event a cluster gives the old value
    clusters = {}
    for e, r in zip(by.values(), rets):
        key = (e[3], int(e[4] // DAY))
        clusters[key] = clusters.get(key, 0.0) + (r - mean)
    se = math.sqrt(sum(v * v for v in clusters.values())) / n_ev or 1e-9
    t = mean / se
    k = n_ev / (n_ev + K_SHRINK)
    excess = sum(e[0] for e in by.values()) / sum(e[2] for e in by.values())
    return {"t": t, "p": 0.5 * math.erfc(t / math.sqrt(2)), "edge": mean * k, "excess": excess * k,
            "n_ev": n_ev, "n": len(d), "mean": mean, "n_cl": len(clusters)}


def bh_cut(pvalues, q=BH_Q):
    """Benjamini–Hochberg: the largest p-value still significant among all candidates (0 when none is)."""
    ps = sorted(p for p in pvalues if p is not None)
    m = len(ps)
    cut = 0.0
    for i, p in enumerate(ps, 1):
        if p <= q * i / m:
            # A tail probability can underflow to zero. Keep zero reserved for "no passing tests".
            cut = max(p, math.nextafter(0.0, 1.0))
    return cut


def metrics(bets, *, slip=DEFAULT_SLIP, now=None, as_of=None, lookback=LOOKBACK_DAYS, target_wr=70, cats=None,
            decided=None):
    """Copy statistics of one wallet. With `as_of`, only what was known at that moment is used.
    `cats`: {event slug: category} known from tags; other events get theirs from slug and title.
    `decided`: `_decided` of the same bets for a longer window ending at the same moment (1.55: the windows of one
    profile share it; the shorter window is the part opened since its start, in the same order)."""
    now = now or time.time()
    end = as_of or now
    start = end - lookback * DAY
    if decided is None:
        d = _decided(bets, slip, start, end, cats)
    else:
        d = [x for x in decided if x["opened"] >= start]
    n = len(d)
    wins = sum(1 for x in d if x["win"])
    rs = [x["r"] for x in d]
    pos, neg = sum(r for r in rs if r > 0), -sum(r for r in rs if r < 0)
    equity, peak, dd = 0.0, 0.0, 0.0
    for r in rs:
        equity += r
        peak = max(peak, equity)
        dd = max(dd, peak - equity)
    months = {}
    for x in d:
        key = datetime.fromtimestamp(x["closed"], timezone.utc).strftime("%Y-%m")
        m = months.setdefault(key, [0, 0, 0.0])
        m[0] += 1
        m[1] += int(x["win"])
        m[2] += x["r"]
    monthly = [{"month": k, "n": v[0], "wr": v[1] / v[0], "roi": v[2] / v[0]} for k, v in sorted(months.items())]
    counted = [m for m in monthly if m["n"] >= 5]
    good = sum(1 for m in counted if m["wr"] >= target_wr / 100 - 0.10)
    recent = d[-20:]
    streak = 0
    for x in reversed(d):
        if streak == 0:
            streak = 1 if x["win"] else -1
        elif (streak > 0) == x["win"]:
            streak += 1 if x["win"] else -1
        else:
            break
    live = [b for b in bets if b["opened"] <= end and PRICE_MIN <= b["entry"] <= PRICE_MAX
            and b["entry"] * b["size"] >= MIN_COST and not b["short"]]
    open_now = [b for b in live if b["state"] == "open" and as_of is None and b["opened"] >= start]
    open_r = [copy_result(b["entry"], b["mark"], slip, False, bet_fee_rate(b))[0] for b in open_now
              if b["mark"] is not None and PRICE_MIN <= b["entry"] <= PRICE_MAX and not b["short"]]
    resolved = [x for x in d if x["resolved_outcome"] is not None]
    event_returns = {}
    for x in d:
        event_returns.setdefault(x["ev"], []).append(x["r"])
    event_means = [sum(rs) / len(rs) for rs in event_returns.values()]
    positive_events = sum(r for r in event_means if r > 0)
    profit_skill = skill_stats(d, slip, min_bets=1, min_events=2)
    return {
        "n": n, "wins": wins, "losses": n - wins, "wr": wins / n if n else None, "lb": wilson_lb(wins, n),
        "roi": sum(rs) / n if n else None, "edge": sum(x["edge"] for x in d) / n if n else None,
        "avg_entry": sum(x["entry"] for x in d) / n if n else None,
        "pf": (pos / neg) if neg > 0 else (None if pos == 0 else 99.0), "max_dd": dd,
        "top_share": (max(rs) / pos) if pos > 0 else None,
        "monthly": monthly[-8:], "stability": (good / len(counted)) if counted else None,
        "profit_stability": sum(m["roi"] > 0 for m in counted) / len(counted) if counted else None,
        "event_top_share": max(event_means) / positive_events if positive_events > 0 else None,
        "n_events": len(event_returns),
        "recent_n": len(recent), "recent_wr": (sum(1 for x in recent if x["win"]) / len(recent)) if recent else None,
        "streak": streak,
        "new_14d": sum(1 for b in live if b["opened"] >= end - 14 * DAY),
        "new_30d": sum(1 for b in live if b["opened"] >= end - 30 * DAY),
        "hold_days": statistics.median([x["hold"] for x in d]) if d else None,
        "open_n": len(open_r), "open_r": (sum(open_r) / len(open_r)) if open_r else None,
        "first_seen": min((b["opened"] for b in bets), default=None),
        "slip": slip,
        "skill": (sk := skill_stats(d, slip)),
        "profit_skill": profit_skill,
        "cats": cat_stats(d, slip, sk),
        "profit_cats": cat_stats(d, slip, profit_skill),
        "forecast": {"n": len(resolved), "basis": "explicit_resolved_positions_only",
                     "excess": sum(x["resolved_outcome"] - min(0.995, x["entry"] + slip) for x in resolved) / len(resolved)
                     if resolved else None},
        "entries": _entries(d),
        "version": METRICS_VERSION, "lookback_days": lookback, "as_of": end,
    }


def profile_metrics(bets, *, slip=DEFAULT_SLIP, now=None, as_of=None, target_wr=70, cats=None, partial=False):
    """Precompute all supported windows from one already loaded position pack, in the worker only."""
    now = now or time.time()
    end = as_of or now
    decided = _decided(bets, slip, end - max(HISTORY_WINDOWS) * DAY, end, cats)
    snapshots = {str(days): metrics(bets, slip=slip, now=now, as_of=as_of, lookback=days,
                                   target_wr=target_wr, cats=cats, decided=decided) for days in HISTORY_WINDOWS}
    for snapshot in snapshots.values():
        # Most established players meet both sample rules. Store identical estimates only once;
        # the relaxed-sample fields are needed only when profit and legacy estimates differ.
        for relaxed, legacy in (("profit_skill", "skill"), ("profit_cats", "cats")):
            if snapshot[relaxed] == snapshot[legacy]:
                del snapshot[relaxed]
    result = dict(snapshots[str(LOOKBACK_DAYS)])
    result.update(windows=snapshots, partial=bool(partial))
    return result


def _profit_mode(settings):
    return (settings or {}).get("retention_mode", DEFAULTS["retention_mode"]) == "profit"


def metric_view(m, settings=None):
    """Select a precomputed cohort, without loading a pack or silently substituting a manual window.

    The top-level snapshot stays at 180 days for old readers. Automatic selection depends on sample size,
    never on profit. Window entries contain no nested windows, and calling this on a view is idempotent.
    """
    m = m or {}
    s = {**DEFAULTS, **(settings or {})}
    requested = str(s["history_window"])
    if requested not in {"auto", *(str(d) for d in HISTORY_WINDOWS)}:
        requested = DEFAULTS["history_window"]
    minimum = int(s["history_min_events"])
    min_bets = int(s["min_bets"])
    existing = m.get("analysis") or {}
    if existing.get("requested") == requested and existing.get("min_events") == minimum \
            and existing.get("min_bets") == min_bets and existing.get("retention_mode") == s["retention_mode"]:
        return m
    windows = m.get("windows") or {}
    if not windows and m.get("lookback_days") in HISTORY_WINDOWS:
        windows = {str(m["lookback_days"]): m}
    elif not windows and current(m) and not m.get("lookback_days"):
        windows = {str(LOOKBACK_DAYS): m}

    def events(snapshot):
        return int(snapshot.get("n_events", (snapshot.get("skill") or {}).get("n_ev", 0)))

    selected = 90 if requested == "auto" else int(requested)
    quarter = windows.get("90") or {}
    shortfall = []
    if events(quarter) < minimum:
        shortfall.append(f"{events(quarter)} событий при минимуме {minimum}")
    if int(quarter.get("n", 0)) < min_bets:
        shortfall.append(f"{quarter.get('n', 0)} позиций при минимуме {min_bets}")
    if requested == "auto" and shortfall:
        selected = 180
    snapshot = windows.get(str(selected)) or {}
    pending = not current(m) or not current(snapshot) or not snapshot \
        or (requested == "auto" and not current(windows.get("90")))
    common = {k: m[k] for k in ("slip_measured", "slip_samples", "slip_over", "slip_live", "slip_live_n",
                                "partial", "first_seen", "new_14d", "new_30d") if k in m}
    view = {**{k: v for k, v in snapshot.items() if k not in ("windows", "analysis")}, **common}
    if _profit_mode(s):
        view["skill"] = snapshot.get("profit_skill", snapshot.get("skill"))
        view["cats"] = snapshot.get("profit_cats", snapshot.get("cats", {}))
    count = events(snapshot)
    sufficient = not pending and count >= minimum and int(snapshot.get("n", 0)) >= min_bets
    stamp = snapshot.get("as_of", m.get("as_of"))
    partial = bool(m.get("partial"))
    if pending:
        reason = f"Окно {selected} дней ещё не пересчитано; автоматический допуск приостановлен"
    elif requested != "auto":
        reason = f"Выбрано вручную: {selected} дней; {count} событий"
    elif selected == 90:
        reason = f"За 90 дней есть {count} событий — достаточно для основного окна"
    else:
        reason = "За 90 дней " + ", ".join(shortfall) + "; основное окно расширено до 180 дней"
    if not pending and not sufficient:
        reason += f"; нужно от {min_bets} позиций и {minimum} событий"
    overview = []
    for days in HISTORY_WINDOWS:
        w = windows.get(str(days)) or {}
        sk = (w.get("profit_skill", w.get("skill")) if _profit_mode(s) else w.get("skill")) or {}
        available = current(m) and current(w)
        overview.append({"days": days, "available": available, "bets": w.get("n", 0), "events": events(w),
                         "roi": w.get("roi"), "skill_edge": sk.get("edge"), "wr": w.get("wr"),
                         "sufficient": available and events(w) >= minimum and w.get("n", 0) >= min_bets})
    view["analysis"] = {"requested": requested, "selected_days": selected, "reason": reason, "events": count,
                        "sufficient": sufficient, "pending": bool(pending), "cohort_basis": "opened_at",
                        "cohort_label": "По дате открытия позиции", "partial": partial, "as_of": stamp,
                        "min_events": minimum, "min_bets": min_bets, "retention_mode": s["retention_mode"],
                        "coverage": {"status": "pending" if pending else "partial" if partial else "stored",
                                     "observed_from": m.get("first_seen"),
                                     "sample_start": stamp - selected * DAY if stamp is not None else None,
                                     "sample_end": stamp},
                        "windows": overview,
                        "model_costs": {"approximate": True, "fee_rate": "by_topic",
                                        "label": "Историческая модель: оценочные комиссии и исполнение"}}
    return view


def _entries(d):
    bins = [0] * ENTRY_BINS
    for x in d:
        bins[min(ENTRY_BINS - 1, int(x["entry"] * ENTRY_BINS))] += 1
    return bins


HFT_PER_DAY = 200     # 1.49: fills a day of a bot (was 300); research: wallets with 200+ fills a day are bots
MM_BOTH_SIDES = 0.20  # share of markets where both outcomes were bought (was 0.25)
MM_MAKER_SHARE = 0.80 # share of fills from resting orders: the edge is the spread, which a copy pays instead


def behaviour(bets, trades, m, now=None, taker=None):
    """Classify how the wallet trades (only directional wallets are worth copying).

    `taker`: the wallet's taker-only fills of the same period (1.49), to tell how much it trades by resting orders."""
    now = now or time.time()
    total = len(bets)
    short = sum(b["short"] for b in bets) / total if total else 0.0
    sides = {}
    for b in bets:
        sides.setdefault(b["condition"], set()).add(b["oidx"])
    both = sum(1 for v in sides.values() if len(v) > 1) / len(sides) if sides else 0.0
    sniper = sum(1 for b in bets if b["entry"] >= 0.95) / total if total else 0.0
    per_day, sells = 0.0, 0.0
    if trades:
        stamps = [int(t.get("timestamp") or 0) for t in trades]
        span = max(1.0, (max(stamps) - min(stamps)) / DAY) if len(stamps) > 1 else 1.0
        per_day = len(trades) / span if len(trades) >= 20 else len(trades) / max(span, 7)
        sells = sum(1 for t in trades if (t.get("side") or "").upper() == "SELL") / len(trades)
    maker = None
    if trades and taker is not None and len(trades) >= 30:
        first = min(int(t.get("timestamp") or 0) for t in trades)
        took = sum(1 for t in taker if int(t.get("timestamp") or 0) >= first)
        maker = max(0.0, 1 - took / len(trades))
    facts = {"short_share": short, "both_sides": both, "sniper_share": sniper, "trades_day": per_day,
             "sell_share": sells, "bets_total": total, "maker_share": maker}
    age_days = (now - m["first_seen"]) / DAY if m.get("first_seen") else 0
    if short >= 0.4:
        kind = "short_crypto"
    elif per_day >= HFT_PER_DAY:
        kind = "hft"
    elif both >= MM_BOTH_SIDES or (per_day >= 150 and sells >= 0.4) or (maker is not None and maker >= MM_MAKER_SHARE):
        kind = "market_maker"
    elif sniper >= 0.5:
        kind = "sniper"
    elif m.get("hold_days") is not None and m["hold_days"] < 1 and sells >= 0.6:
        kind = "scalper"
    elif age_days < 45 or m["n"] < 15:
        kind = "thin"
    else:
        kind = "directional"
    return kind, facts


def gates(m, kind, settings, cut=None, cat_cut=None):
    """Explain every selection condition and its role; only hard checks can deny admission."""
    s = {**DEFAULTS, **{k: v for k, v in (settings or {}).items() if k in DEFAULTS}}
    m = metric_view(m, s)
    profit = _profit_mode(s)
    analysis = m["analysis"]
    pct = lambda v: None if v is None else round(v * 100, 1)  # noqa: E731
    out = [
        {"key": "data", "label": "Актуальность данных", "ok": not analysis["pending"],
         "value": f"{analysis['selected_days']} дней", "need": "Рассчитанное окно текущей версии",
         "reason": analysis["reason"], "role": "hard"},
        {"key": "type", "label": "Тип поведения", "ok": kind == "directional", "value": TYPES.get(kind, kind),
         "need": TYPES["directional"], "role": "hard", "reason": "Проверка пригодности стратегии для копирования"},
    ]
    if profit:
        out.append({"key": "sample", "label": "Достаточность наблюдений", "ok": analysis["sufficient"],
                    "value": f"{m.get('n', 0)} позиций, {analysis['events']} событий",
                    "need": f"от {s['min_bets']} позиций и {s['history_min_events']} событий", "role": "hard",
                    "reason": "События одного окна; пересекающиеся периоды не суммируются"})
    if profit or s.get("selection") == "skill":
        sk = m.get("skill")
        cut = 0.0 if cut is None else cut
        out += [
            {"key": "history", "label": "История для оценки умения", "ok": sk is not None, "group": "skill",
             "value": f"{m.get('n', 0)} позиций, {sk['n_ev']} событий" if sk else f"{m.get('n', 0)} позиций",
             "need": "Доходность по разным событиям" if profit else f"от {SKILL_MIN_BETS} ставок и {SKILL_MIN_EVENTS} событий"},
            {"key": "skill", "label": "Статистическая проверка модели", "ok": bool(sk) and sk["p"] <= cut and cut > 0, "group": "skill",
             "value": None if not sk else f"p = {sk['p']:.4f}", "need": f"p ≤ {cut:.4f} (поправка на {int(BH_Q * 100)}% ложных)"},
            {"key": "edge", "label": "Доходность после модельных затрат", "ok": bool(sk) and sk["edge"] * 100 >= s["min_skill_edge"],
             "group": "skill", "value": None if not sk else pct(sk["edge"]), "need": f"от {s['min_skill_edge']}%"},
            *([{"key": "cats", "label": "Сильные категории", "group": "cats", "ok": bool(strong),
                "value": ", ".join(categories.CATS[c] for c in strong) or "нет",
                "need": f"от 1 (модель прошла проверку на {s['cat_min_events']}+ событиях категории)"}]
              if (strong := strong_cats(m, s, cat_cut)) is not None and s["cat_mode"] != "off" else []),
        ]
        excess = {"key": "excess", "label": "Частота прибыльных копий относительно цены", "ok": bool(sk) and sk["excess"] > 0,
                  "value": None if not sk else pct(sk["excess"]), "need": "Диагностика" if profit else "больше 0 п. п.",
                  "role": "diagnostic" if profit else "hard",
                  "reason": "Прибыльная продажа до исхода не равна угаданному событию"}
        if not profit:
            excess["group"] = "skill"
        out.append(excess)
    else:
        out += [
        {"key": "bets", "label": "Решённых ставок", "ok": m.get("n", 0) >= s["min_bets"], "value": m.get("n", 0), "need": f"от {s['min_bets']}"},
        {"key": "wr", "label": "Доля выигрышей копий", "ok": (m.get("wr") or 0) * 100 >= s["min_wr"], "value": pct(m.get("wr")),
         "need": f"от {s['min_wr']}%"},
        {"key": "lb", "label": "Надёжная граница", "ok": m.get("lb", 0) * 100 >= s["min_lb"], "value": pct(m.get("lb")),
         "need": f"от {s['min_lb']}%"},
        {"key": "roi", "label": "Доходность на ставку", "ok": m.get("roi") is not None and m["roi"] * 100 >= s["min_roi"], "value": pct(m.get("roi")),
         "need": f"от {s['min_roi']}%"},
        {"key": "edge", "label": "Преимущество над ценой", "ok": m.get("edge") is not None and m["edge"] >= s["min_edge"],
         "value": None if m.get("edge") is None else round(m["edge"], 3), "need": f"от ${s['min_edge']}"},
        ]
    if profit:
        out.append({"key": "wr", "label": "Доля выигрышей копий", "ok": True, "value": pct(m.get("wr")),
                    "need": "Без минимального процента", "role": "diagnostic",
                    "reason": "Учитывается денежный результат, а не число выигрышей"})
    top = m.get("event_top_share", m.get("top_share")) if profit else m.get("top_share")
    slip = m.get("slip")
    finite = lambda x: isinstance(x, (int, float)) and math.isfinite(x)  # noqa: E731
    sk = m.get("skill") or {}
    integrity = all(finite(m.get(k)) for k in ("n", "slip")) and all(finite(v) for v in sk.values())
    out += [
        {"key": "integrity", "label": "Корректность расчёта", "ok": integrity, "value": "Проверено" if integrity else "Нет данных",
         "need": "Конечные числовые значения", "role": "hard"},
        {"key": "top", "label": "Доля лучшего события" if profit else "Доля лучшей ставки",
         "ok": top is not None and top * 100 <= s["max_top_share"], "value": pct(top), "need": f"до {s['max_top_share']}%",
         "role": "warning" if profit else "hard", "reason": "Снижает рейтинг до 10 баллов; не запрещает отбор" if profit else "Условие допуска"},
        {"key": "recent", "label": "Новых ставок за 14 дней", "ok": m.get("new_14d", 0) >= s["min_recent"], "value": m.get("new_14d", 0),
         "need": f"от {s['min_recent']}"},
        {"key": "slip", "label": "Проскальзывание", "ok": finite(m.get("slip_measured")) and finite(slip) and slip <= s["max_slip"],
         "value": None if not finite(slip) or m.get("slip_measured") is None else round(slip, 3), "need": f"до ${s['max_slip']}"},
        {"key": "coverage", "label": "Полнота загруженной истории", "ok": not analysis["partial"],
         "value": "Частичная" if analysis["partial"] else "По сохранённым позициям", "need": "Учитывать ограничения источника",
         "role": "warning", "reason": "При частичной истории оценка может быть смещена"},
        {"key": "cost_model", "label": "Точность исторического исполнения", "ok": True,
         "value": "Приближённая модель", "need": "Проверять результат собственных копий", "role": "diagnostic",
         "reason": analysis["model_costs"]["label"]},
    ]
    for check in out:
        check.setdefault("role", "hard")
        check.setdefault("reason", "Обязательное условие допуска" if check["role"] == "hard" else "Информация для оценки")
    return out


def score(m, selection="winrate", settings=None):
    """0–100. Skill: return over the price 50, evidence 20, stability 15, copyability 15.
    Win rate: reliability 40, return 25, stability 15, copyability 10, recent form 10."""
    profit = settings is not None and _profit_mode(settings)
    if settings is not None:
        m = metric_view(m, settings)
    if not m.get("n") or (m.get("analysis") or {}).get("pending"):
        return 0.0
    if profit or selection == "skill":
        sk = m.get("skill")
        if not sk:
            return 0.0
        part = 50 * _clamp(sk["edge"] / 0.12)
        part += 20 * _clamp((sk["t"] - 2) / 4)
        stability = m.get("profit_stability" if profit else "stability")
        part += 15 * (stability if stability is not None else 0.5)
        part += 15 * _clamp(1 - (m["slip"] or 0) / 0.04)
        if profit:
            part -= concentration_penalty(m, settings)
        return round(max(0, part), 1)
    part = 40 * _clamp((m["lb"] - 0.55) / 0.30)
    part += 25 * _clamp((m["roi"] or 0) / 0.25)
    part += 15 * (m["stability"] if m["stability"] is not None else 0.5)
    part += 10 * _clamp(1 - (m["slip"] or 0) / 0.04)
    part += 10 * _clamp(((m["recent_wr"] if m["recent_wr"] is not None else m["wr"] or 0) - 0.5) / 0.4)
    return round(part, 1)


def concentration_penalty(m, settings):
    top = m.get("event_top_share", m.get("top_share"))
    threshold = (settings or {}).get("max_top_share", DEFAULTS["max_top_share"]) / 100
    if top is None or threshold >= 1:
        return 0.0
    return 10 * _clamp((top - threshold) / (1 - threshold))


def judge(m, kind, settings, cut=None, cat_cut=None):
    """Verdict on a player. With skill selection the overall skill checks and the strong-categories check combine
    by the category mode: off — the overall skill; soft — either; strict — strong categories (1.16.0)."""
    s = {**DEFAULTS, **(settings or {})}
    m = metric_view(m, s)
    checks = gates(m, kind, s, cut, cat_cut)
    mode = s["selection"]
    cat_mode = s["cat_mode"]
    hard = [c for c in checks if c["role"] == "hard"]
    base = [c for c in hard if not c.get("group")]
    by_skill = [c for c in hard if c.get("group") == "skill"]
    by_cats = [c for c in hard if c.get("group") == "cats"]
    skill_ok, cats_ok = all(c["ok"] for c in by_skill), any(c["ok"] for c in by_cats)
    route = {"off": skill_ok, "soft": skill_ok or cats_ok, "strict": cats_ok}.get(cat_mode, skill_ok) if by_cats else skill_ok
    failed = [c["label"] for c in base if not c["ok"]]
    if not route:
        failed += [c["label"] for c in (by_cats if cat_mode == "strict" else by_skill + by_cats) if not c["ok"]]
    pts = score(m, mode, s)
    if by_cats and cats_ok:     # a specialist is scored by the best of their strong categories
        best = max((m["cats"][c] for c in strong_cats(m, s, cat_cut)), key=lambda x: x["edge"])
        pts = max(pts, score({**m, "skill": best}, mode, s))
    checks.append({"key": "score", "label": "Рейтинг для сравнения", "ok": True, "value": pts,
                   "need": "Выше — раньше в очереди", "role": "ranking", "reason": "Не является вероятностью выигрыша"})
    return {"passed": all(c["ok"] for c in base) and route, "checks": checks, "score": pts, "failed": failed,
            "warnings": [c["label"] for c in checks if c["role"] == "warning" and not c["ok"]],
            "selection": mode, "evaluation_mode": "profit" if _profit_mode(s) else mode,
            "analysis": m["analysis"], "pending": m["analysis"]["pending"],
            "score_penalty": round(concentration_penalty(m, s), 2) if _profit_mode(s) else 0}


_infos = collections.OrderedDict()   # 1.56.2: (database, view settings) -> {wallet: (metrics mark, info)}
VIEW_KEYS = ("history_window", "history_min_events", "min_bets", "retention_mode")


def _mark(raw):
    return hash(raw), len(raw)


def _info(m):
    """What the BH thresholds act on in a selected view: (pending, overall p or None, ((category p, events), …))."""
    sk = m.get("skill")
    return (bool(m["analysis"]["pending"]), sk["p"] if sk else None,
            tuple((cs["p"], cs["n_ev"]) for cs in (m.get("cats") or {}).values()))


def _view_infos(database, s):
    key = (database, *(s[k] for k in VIEW_KEYS))
    infos = _infos.get(key)
    if infos is None:
        infos = _infos[key] = {}
        while len(_infos) > 8:
            _infos.popitem(last=False)
    return infos


def _row_info(infos, wallet, raw, s, m=None):
    mark = _mark(raw)
    hit = infos.get(wallet)
    if hit and hit[0] == mark:
        return hit[1]
    info = _info(m if m is not None else metric_view(jsonx.loads(raw), s))
    infos[wallet] = (mark, info)
    return info


def _cut_sign(info, cut, ccut):
    """The only way the thresholds enter a verdict: which comparisons p ≤ threshold hold (gates, cat_verdict)."""
    return (cut is not None and cut > 0, None if info[1] is None or cut is None else info[1] <= cut, bool(ccut),
            tuple(bool(ccut) and p <= ccut for p, _ in info[2]))


_cut_cache = {"at": 0.0, "cut": 0.0, "cat": 0.0, "variants": {}}


def _cuts(db, ttl=300, settings=None):
    """BH over matching precomputed windows; no position packs are read by this query."""
    s = {**DEFAULTS, **(settings or {})}
    database = db.execute("PRAGMA database_list").fetchone()[2]
    key = (database or id(db), *(s[k] for k in
                               ("history_window", "history_min_events", "min_bets", "retention_mode", "cat_min_events")))
    variants = _cut_cache.setdefault("variants", {})
    if not _cut_cache["at"]:
        variants.clear()
    cached = variants.get(key)
    now = time.time()
    if cached and now - cached["at"] < ttl:
        _cut_cache.update(at=cached["at"], cut=cached["cut"], cat=cached["cat"])
        return cached
    ps, cps = [], []
    infos = _view_infos(database, s)
    for wallet, kind, raw in db.execute("SELECT wallet, kind, metrics FROM scout_wallets WHERE metrics IS NOT NULL"):
        if kind != "directional":
            continue
        info = _row_info(infos, wallet, raw, s)
        if info[0]:
            continue
        if info[1] is not None:
            ps.append(info[1])
        # every (player, category) pair with enough events is one more test: the threshold accounts for all of them
        cps += [p for p, n_ev in info[2] if n_ev >= s["cat_min_events"]]
    result = {"at": now, "cut": bh_cut(ps), "cat": bh_cut(cps)}
    if len(variants) >= 32:
        variants.clear()
    variants[key] = result
    _cut_cache.update(result)
    return result


def skill_cut(db, ttl=300, settings=None):
    return _cuts(db, ttl, settings)["cut"]


def cat_cut(db, ttl=300, settings=None):
    """The Benjamini–Hochberg threshold over every (player, category) pair (1.16.0)."""
    return _cuts(db, ttl, settings)["cat"]


# ---------------------------------------------------------------- storage and crawl jobs

def discover(db):
    """Add leaderboard wallets with positive PnL to the candidate pool (every 6 hours).

    Copies of most profitable traders win only 40–55% of the time, and about 3% reach 70%, so the
    pool has to be wide: top 200 of every category for the week, the month and all time.
    """
    last = float(svc.get(db, "scout:discovered", "0") or 0)
    if time.time() - last < DISCOVER_EVERY:
        return 0
    added = 0
    for category in pm.LEADER_CATEGORIES:
        for period in ("week", "month", "all"):
            res = pm.leaderboard(db, period=period, category=category, limit=200, ttl=3600, gap=GAP)
            for r in (res["data"] or {}).get("rows") or []:
                if (r["pnl"] or 0) <= 0:
                    continue
                row = db.execute("SELECT sources FROM scout_wallets WHERE wallet=?", (r["wallet"],)).fetchone()
                sources = set(jsonx.loads(row[0])) if row else set()
                sources.add(f"{category}:{period}")
                if row:
                    db.execute("UPDATE scout_wallets SET name=CASE WHEN ?!='' THEN ? ELSE name END, image=CASE WHEN ?!='' THEN ? ELSE image END, sources=? WHERE wallet=?",
                               (r["name"], r["name"], r["image"], r["image"], json.dumps(sorted(sources)), r["wallet"]))
                else:
                    db.execute("INSERT INTO scout_wallets(wallet, name, image, sources, added) VALUES(?,?,?,?,?)",
                               (r["wallet"], r["name"], r["image"], json.dumps(sorted(sources)), time.time()))
                    added += 1
    svc.put(db, "scout:discovered", str(time.time()))
    return added


def add_wallet(db, wallet, source="manual", name="", image=""):
    wallet = pm.address(wallet).lower()
    row = db.execute("SELECT sources FROM scout_wallets WHERE wallet=?", (wallet,)).fetchone()
    if row:
        sources = sorted(set(jsonx.loads(row[0])) | {source})
        db.execute("UPDATE scout_wallets SET sources=?, priority=1 WHERE wallet=?", (json.dumps(sources), wallet))
    else:
        db.execute("INSERT INTO scout_wallets(wallet, name, image, sources, added, priority) VALUES(?,?,?,?,?,1)",
                   (wallet, name, image, json.dumps([source]), time.time()))
    return wallet


def next_wallet(db, skip=()):
    """Roster wallets first (every 6 h), then requested and new ones, then the stalest (every 72 h).

    New wallets found on more leaderboards go first. `skip` holds wallets other threads are profiling.
    """
    now = time.time()
    skip = list(skip)
    holes = ",".join("?" * len(skip))
    not_busy = f" AND s.wallet NOT IN ({holes})" if skip else ""
    row = db.execute(f"""SELECT s.wallet FROM scout_wallets s JOIN ap_players p ON p.wallet=s.wallet
                        WHERE p.state IN ('active','bench') AND (s.profiled IS NULL OR s.profiled < ?){not_busy}
                        ORDER BY s.profiled IS NOT NULL, s.profiled LIMIT 1""", (now - ROSTER_TTL, *skip)).fetchone()
    if row:
        return row[0]
    row = db.execute(f"""SELECT s.wallet FROM scout_wallets s WHERE (s.priority>0 OR s.profiled IS NULL OR s.profiled < ?){not_busy}
                        ORDER BY s.priority DESC, s.profiled IS NOT NULL, s.profiled, length(s.sources) DESC, s.added
                        LIMIT 1""", (now - PROFILE_TTL, *skip)).fetchone()
    return row[0] if row else None


def profile_wallet(db, wallet, now=None):
    """Crawl a wallet, store its bets (for directional or roster wallets) and its metrics."""
    now = now or time.time()
    since = now - CRAWL_DAYS * DAY
    prev_row = db.execute("SELECT profiled, metrics FROM scout_wallets WHERE wallet=?", (wallet,)).fetchone()
    prev = packs.load(db, wallet) if prev_row and prev_row[0] else []
    if prev:  # bets kept from the last profile: only what changed since then is downloaded
        prev_partial = bool(jsonx.loads(prev_row[1] or "{}").get("partial"))
        bets, partial = crawl(wallet, since, now, prev=prev, prev_at=prev_row[0], prev_partial=prev_partial)
    else:
        bets, partial = crawl(wallet, since, now)
    trades = pm.trades_page(user=wallet, limit=100, taker_only=False, gap=GAP)["rows"]
    # 1.49: the same page of taker fills only tells how much of the trading is resting orders (one more request)
    taker = pm.trades_page(user=wallet, limit=100, taker_only=True, gap=GAP)["rows"] if len(trades) >= 30 else None
    cats = categories.of_events(db, event_titles(bets, now))       # tags already known; the rest by slug and title
    m = profile_metrics(bets, now=now, cats=cats, partial=partial)
    kind, facts = behaviour(bets, trades, m, now, taker)
    in_roster = db.execute("SELECT 1 FROM ap_players WHERE wallet=? AND state IN ('active','bench')", (wallet,)).fetchone()
    # worth a closer look: wins often, or wins more often than its prices promised (a buyer of cheap outcomes
    # with 40% wins can be the better player; until 1.10.0 only wr >= 55% was kept)
    promising = kind == "directional" and any(w["n"] >= 15 and ((w["wr"] or 0) >= 0.55 or
                (w.get("profit_skill", w.get("skill")) or {}).get("edge", 0) > 0) for w in m["windows"].values())
    slip = None
    if promising or in_roster:
        slip = measure_slip(trades, now)
    if in_roster:   # tags of their events (cached a week); everyone else by slug and title, which agree in 95%
        cats = categories.of_events(db, event_titles(bets, now), fetch=True)
    live = live_slip(db, wallet)
    used = copy_slip(slip["median"] if slip else None, live)
    if used is not None or promising or in_roster:
        m = profile_metrics(bets, slip=used if used is not None else DEFAULT_SLIP, now=now, cats=cats, partial=partial)
    m["slip_measured"] = slip["median"] if slip else (live["mean"] if live else None)
    m["slip_samples"] = slip["samples"] if slip else 0
    m["slip_over"] = slip["over"] if slip else None
    m["slip_live"] = live["mean"] if live else None
    m["slip_live_n"] = live["n"] if live else 0
    m["partial"] = partial
    keep = promising or in_roster
    with store.tx(db):
        packs.save(db, wallet, bets if keep else [])
        name = next((t.get("pseudonym") or t.get("name") for t in trades if t.get("pseudonym") or t.get("name")), "")
        db.execute("""UPDATE scout_wallets SET profiled=?, kind=?, facts=?, metrics=?, score=?, error='', priority=0,
                      name=CASE WHEN name='' THEN ? ELSE name END WHERE wallet=?""",
                   (now, kind, json.dumps(facts), json.dumps(m), score(m), name or "", wallet))
    return m


LIVE_SLIP_MIN = 5            # live market copies of a player before their price counts
LIVE_SLIP_DAYS = 60


def live_slip(db, wallet):
    """What copies of this player really paid over the player's price: market-order buys of every user's copies.

    The price a minute after the player's buy (measure_slip) misses that the player's own buy has just taken the
    cheap asks; live copies of thin markets paid about four times more (24.11.2026: $0.058 against $0.014)."""
    rows = db.execute("""SELECT e.price - e.leader_price FROM copy_events e JOIN orders o ON o.id=e.order_id
                         WHERE e.leader=? AND e.status='filled' AND e.side='buy' AND o.type='market'
                         AND e.leader_price > 0 AND e.price > 0 AND e.at > ?""",
                      (wallet, time.time() - LIVE_SLIP_DAYS * DAY)).fetchall()
    moves = [r[0] for r in rows if r[0] is not None]
    if len(moves) < LIVE_SLIP_MIN:
        return None
    return {"mean": sum(moves) / len(moves), "n": len(moves)}


def copy_slip(measured, live):
    """Slippage a copy is valued with: the worse of the minute-after price and what live copies paid."""
    vals = [v for v in (measured, live["mean"] if live else None) if v is not None]
    return max(DEFAULT_SLIP, *vals) if vals else None


def current(m):
    """Metrics counted by this version (older ones lack fields the rules use and are not judged until recomputed)."""
    return bool(m) and m.get("version") == METRICS_VERSION


def refresh_metrics(db, limit=200):
    """Recompute stored metrics of an older version from the bets kept for the wallet (no network).

    Players of an autopilot come first. Wallets whose bets were not kept stay as they are until their next profile."""
    done = 0
    rows = store.rows(db.execute("""SELECT wallet, metrics, profiled FROM scout_wallets WHERE metrics IS NOT NULL
                                    ORDER BY wallet IN (SELECT wallet FROM ap_players) DESC"""))
    for row in rows:
        old = jsonx.loads(row["metrics"])
        if current(old) and all(current((old.get("windows") or {}).get(str(d))) for d in HISTORY_WINDOWS):
            continue
        bets = packs.load(db, row["wallet"])
        if not bets:
            db.execute("UPDATE scout_wallets SET priority=MAX(priority,1) WHERE wallet=?", (row["wallet"],))
            continue
        stamp = row["profiled"] or time.time()
        cats = categories.of_events(db, event_titles(bets, stamp))
        # as of the stored profile: the bets kept end there, so "new bets in 14 days" stays what it was
        m = profile_metrics(bets, slip=old.get("slip") or DEFAULT_SLIP, now=stamp, cats=cats,
                            partial=old.get("partial", False))
        for k in ("slip_measured", "slip_samples", "slip_over", "slip_live", "slip_live_n", "partial"):
            if k in old:
                m[k] = old[k]
        db.execute("UPDATE scout_wallets SET metrics=?, score=? WHERE wallet=?", (json.dumps(m), score(m), row["wallet"]))
        done += 1
        if done >= limit:
            break
    if done:
        _cut_cache["at"] = 0.0
    return done


def stored_bets(db, wallet):
    return packs.load(db, wallet)


def candidate(db, wallet):
    row = store.one(db.execute("SELECT * FROM scout_wallets WHERE wallet=?", (wallet,)))
    if not row:
        return None
    row["metrics"] = jsonx.loads(row["metrics"]) if row["metrics"] else None
    row["facts"] = jsonx.loads(row["facts"]) if row["facts"] else None
    row["sources"] = jsonx.loads(row["sources"] or "[]")
    return row


_cand_memo = collections.OrderedDict()  # settings -> {wallet: (mark, cut sign, row)}; 1.56, 1.56.2


def candidates(db, settings):
    """All profiled wallets with the user's verdict, best first.

    1.56: the verdict is a pure function of the stored metrics, the kind, the settings and the BH thresholds, so a
    row is recomputed only when its metrics changed. 1.56.2: the thresholds move a little every few minutes, and a
    verdict depends on them only through «p ≤ threshold», so a row is recomputed only when one of its comparisons
    turns, not on every move of the threshold."""
    out = []
    s_full = {**DEFAULTS, **(settings or {})}
    cut, ccut = skill_cut(db, settings=settings), cat_cut(db, settings=settings)
    database = db.execute("PRAGMA database_list").fetchone()[2]
    key = (jsonx.dumps_str(settings or {}, sort_keys=True), database)
    memo = _cand_memo.get(key)
    if memo is None:
        memo = _cand_memo[key] = {}
        while len(_cand_memo) > 8:
            _cand_memo.popitem(last=False)
    else:
        _cand_memo.move_to_end(key)
    infos = _view_infos(database, s_full)
    seen = set()
    for row in store.rows(db.execute("SELECT * FROM scout_wallets WHERE metrics IS NOT NULL")):
        seen.add(row["wallet"])
        mark = (row["kind"], *_mark(row["metrics"]))
        hit = memo.get(row["wallet"])
        if hit and hit[0] == mark:
            info = _row_info(infos, row["wallet"], row["metrics"], s_full)
            if hit[1] == _cut_sign(info, cut, ccut):
                item = dict(hit[2])
                item.update(name=row["name"], image=row["image"], sources=jsonx.loads(row["sources"] or "[]"),
                            profiled=row["profiled"])
                out.append(item)
                continue
        raw = jsonx.loads(row["metrics"])
        m = metric_view(raw, settings)
        info = _row_info(infos, row["wallet"], row["metrics"], s_full, m)
        verdict = judge(m, row["kind"], settings, cut, ccut)
        sk = m.get("skill") or {}
        item = {"wallet": row["wallet"], "name": row["name"], "image": row["image"], "kind": row["kind"],
                "kind_label": TYPES.get(row["kind"], row["kind"]), "sources": jsonx.loads(row["sources"] or "[]"),
                "profiled": row["profiled"], "n": m.get("n", 0), "wr": m.get("wr"), "lb": m.get("lb"), "roi": m.get("roi"), "edge": m.get("edge"),
                "avg_entry": m.get("avg_entry"), "new_14d": m.get("new_14d", 0), "slip": m.get("slip"),
                "recent_wr": m.get("recent_wr"), "skill_edge": sk.get("edge"), "skill_excess": sk.get("excess"),
                "skill_p": sk.get("p"), "score": verdict["score"], "passed": verdict["passed"],
                "failed": verdict["failed"], "warnings": verdict["warnings"],
                "analysis": {k: verdict["analysis"][k] for k in
                             ("requested", "selected_days", "reason", "events", "sufficient", "pending", "partial", "as_of")},
                "pending": verdict["pending"], "score_penalty": verdict["score_penalty"]}
        memo[row["wallet"]] = (mark, _cut_sign(info, cut, ccut), item)
        out.append(dict(item))
    for gone in memo.keys() - seen:
        del memo[gone]
    for gone in infos.keys() - seen:
        del infos[gone]
    out.sort(key=lambda r: (not r["passed"], -r["score"]))
    return out


def status(db):
    total = db.execute("SELECT COUNT(*) FROM scout_wallets").fetchone()[0]
    done = db.execute("SELECT COUNT(*) FROM scout_wallets WHERE profiled IS NOT NULL").fetchone()[0]
    return {"total": total, "profiled": done, "discovered": float(svc.get(db, "scout:discovered", "0") or 0) or None}


# ---------------------------------------------------------------- history check (walk-forward)

def backtest(db, settings, count, days_back=60, now=None):
    """History check of the selection, point in time (1.39, kontur/backtest.py): the players are chosen from what
    was known `days_back` days ago only, then their copies since are compared with every candidate of that date.

    Before 1.39 the check took the behaviour type, the slippage and the profile window from today's profiles, so it
    partly knew how the players did after the date."""
    from . import backtest as bt
    now = now or time.time()
    as_of = now - days_back * DAY
    rows = {r["wallet"]: r for r in store.rows(db.execute("SELECT wallet, name, image FROM scout_wallets WHERE metrics IS NOT NULL"))}
    full = {w: stored_bets(db, w) for w in rows}
    picks, candidates = bt.select_at({w: bt.known_at(b, as_of) for w, b in full.items()}, as_of, settings, None)
    chosen = picks[:count]
    players = [{"wallet": w, "name": rows[w]["name"], "image": rows[w]["image"], "score": score, "before": before,
                "after": bt.summary(bt.outcome(full[w], as_of, now))} for w, score, before in chosen]
    return {"as_of": as_of, "days": days_back, "now": now, "count": count, "eligible": len(picks),
            "roster": bt.summary([x for w, _, _ in chosen for x in bt.outcome(full[w], as_of, now)]) if chosen else None,
            "baseline": bt.summary([x for w in candidates for x in bt.outcome(full[w], as_of, now)]),
            "players": players, "candidates": len(candidates), "approximate": True, "point_in_time": True,
            "limitations": bt.LIMITS}
