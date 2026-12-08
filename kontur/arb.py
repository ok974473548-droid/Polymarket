"""1.51: the same question on other venues — price gaps and sure-profit pairs («вилки»).

Matching is strict on purpose: words that change the question (dates and months, «before», «top», «vice», «announce»,
«leave», …, `CRITICAL`) must agree, end dates must be within 90 days, and a pair whose prices differ by more than 30
points is dropped as a likely wrong match (`MAX_GAP`). Fewer pairs, fewer false «вилки».

Venues: Kalshi (public market data, no key), bookmakers through The Odds API (only with KONTUR_ODDS_API_KEY).
A background job (`worker.job_arb`, compute process) reads the open Kalshi markets with trading in them and the most
traded open Polymarket markets every 6 hours (`refresh`, ~12 MB on the wire), matches them by their words (rare words weigh more, numbers, years and
the candidate's name must agree), and keeps the pairs; every 5 minutes only their prices are read again (`quick`: 150 Kalshi tickers per ~19 KB request).
The snapshot is in `xvenue`; the page reads the snapshot only.

A pair is a «вилка» when buying «Да» on one venue and «Нет» on the other costs less than the $1 one of them pays,
after both taker fees: Polymarket `fee_rate·(p·(1−p))^exp` (trading.fee_per_share), Kalshi 0.07·p·(1−p) per contract
(its published taker fee, rounded up to a cent per order — here per contract, so small orders pay a little more).
Matching by words can be wrong: the page shows both questions and the match level, and rules may differ (dates,
sources) — the user checks them before trusting a pair.
"""

import json
import math
import os
import re
import time
from datetime import datetime

from . import polymarket as pm, trading

KALSHI = "https://api.elections.kalshi.com/trade-api/v2"
ODDS = "https://api.the-odds-api.com/v4"
KALSHI_FEE = 0.07
MIN_MATCH = 0.55
MIN_VOLUME = 1000          # Kalshi contracts traded in total, or any in the last day
PM_PAGES = 12              # × 50 most traded open Polymarket events

STOP = set("""a an the of in on at by to for from with and or is be will would does do did than then this that these those
it its as are was were has have had who what which when where how any all during into out up down yes no market markets
price end ending new other""".split())
# Words that change what is asked: when one question has such a word and the other does not, they are different
# questions («win» vs «announce a run», «before 2027» vs «before Jul 1, 2027», «top 4» vs «win the league»).
CRITICAL = set("""jan feb mar apr may jun jul aug sep oct nov dec q1 q2 q3 q4 vice exactly top finish announce run leave
drop appear candidate nomination primary election above below over under before after between less more least most
first second third round person athlete meet rank again another next hike cut pause resign impeach fired
president senate house governor mayor secretary coding math""".split())
MIN_ARB = 0.005            # a «вилка» below 0.5% is eaten by rounding of fees and thin order books
MONTHS = {"january": "jan", "february": "feb", "march": "mar", "april": "apr", "june": "jun", "july": "jul",
          "august": "aug", "september": "sep", "sept": "sep", "october": "oct", "november": "nov", "december": "dec"}
MAX_GAP = 0.30             # a larger gap between the same question on two venues is almost always a wrong match
SYN = {"presidential": "president", "presidency": "president", "elected": "win", "wins": "win", "winner": "win",
       "winning": "win", "nominee": "nomination", "nominated": "nomination",
       "leaves": "leave", "leaving": "leave", "announces": "announce", "finishes": "finish", "ranked": "rank",
       "meets": "meet", "hikes": "hike", "elections": "election", "republicans": "republican",
       "democrats": "democratic", "democrat": "democratic", "gop": "republican", "us": "usa", "u.s.": "usa",
       "united": "usa", "states": "", "fed": "fed", "federal": "fed", "reserve": "", "rates": "rate", "cuts": "cut",
       "btc": "bitcoin", "eth": "ethereum", "sol": "solana", "superbowl": "super-bowl"}
NUM = re.compile(r"\$?(\d[\d,]*(?:\.\d+)?)\s*([kmb])?\b", re.I)
WORD = re.compile(r"[a-z0-9][a-z0-9'.-]*")


def _num(m):
    v = float(m.group(1).replace(",", ""))
    v *= {"k": 1e3, "m": 1e6, "b": 1e9}.get((m.group(2) or "").lower(), 1)
    return ("n" + (str(int(v)) if v == int(v) else str(v)))


def tokens(text):
    """Normalized words of a question: numbers as n<value>, synonyms folded, stop words dropped."""
    text = (text or "").lower().replace("’", "'")
    nums = {_num(m) for m in NUM.finditer(text)}
    words = set()
    for w in WORD.findall(NUM.sub(" ", text)):
        w = w.strip(".'-").removesuffix("'s")
        w = SYN.get(w, MONTHS.get(w, w))
        if w and w not in STOP and len(w) > 1:
            words.add(w)
    return words | nums


def kalshi_fee(p):
    return KALSHI_FEE * p * (1 - p)


def _f(v):
    try:
        x = float(v)
    except (TypeError, ValueError):
        return None
    return x if math.isfinite(x) else None


def _ts(iso):
    try:
        return datetime.fromisoformat(str(iso).replace("Z", "+00:00")).timestamp()
    except ValueError:
        return None


# ---------------------------------------------------------------- venues

def _kalshi_row(m):
    if m.get("status") not in ("active", "open") or str(m.get("event_ticker", "")).startswith("KXMVE"):
        return None
    vol, vol24 = _f(m.get("volume_fp")) or 0, _f(m.get("volume_24h_fp")) or 0
    ya, yb, na, nb = (_f(m.get(k)) for k in ("yes_ask_dollars", "yes_bid_dollars", "no_ask_dollars", "no_bid_dollars"))
    if not (vol >= MIN_VOLUME or vol24 > 0) or not ya or not na or not (0 < ya < 1) or not (0 < na < 1):
        return None
    label = (m.get("yes_sub_title") or "").strip()
    title = m.get("title") or ""
    series = str(m.get("event_ticker") or "").split("-")[0].lower()
    return {"venue": "kalshi", "id": m.get("ticker"), "event": title, "title": title,
            "label": label if label and label.lower() not in title.lower() else "",
            "yes_ask": ya, "yes_bid": yb, "no_ask": na, "no_bid": nb, "volume": vol, "volume24": vol24,
            "end": _ts(m.get("close_time")), "url": f"https://kalshi.com/markets/{series}" if series else ""}


def kalshi_markets(max_pages=400, gap=0.4):
    """Open Kalshi markets with trading in them. Markets, not events, and without the sports parlay combos
    (mve_filter=exclude): about 115 KB on the wire per 1000 markets instead of 290 KB per 200 events."""
    out, cursor = [], ""
    for _ in range(max_pages):
        url = f"{KALSHI}/markets?status=open&limit=1000&mve_filter=exclude" + (f"&cursor={cursor}" if cursor else "")
        raw = pm.fetch(url, gap=gap, timeout=40)
        out += [r for r in map(_kalshi_row, raw.get("markets") or []) if r]
        cursor = raw.get("cursor") or ""
        if not cursor or not raw.get("markets"):
            break
    return out


def kalshi_prices(tickers, gap=0.4):
    """Fresh prices of known markets, 150 tickers per request (~19 KB)."""
    out, tickers = {}, list(dict.fromkeys(tickers))
    for i in range(0, len(tickers), 150):
        raw = pm.fetch(f"{KALSHI}/markets?limit=200&tickers=" + ",".join(tickers[i:i + 150]), gap=gap, timeout=40)
        for m in raw.get("markets") or []:
            r = _kalshi_row(m)
            if r:
                out[r["id"]] = r
    return out


def polymarket_markets(pages=PM_PAGES):
    out = []
    for i in range(pages):
        url = pm.gamma_url("/events", {"closed": "false", "active": "true", "order": "volume24hr", "ascending": "false",
                                       "limit": 50, "offset": i * 50})
        try:
            raw = pm.fetch(url, gap=0.2, timeout=30)
        except pm.ResponseTooLarge:
            continue
        if not isinstance(raw, list) or not raw:
            break
        for item in raw:
            try:
                ev = pm.event(item)
            except (ValueError, TypeError, KeyError):
                continue
            for c in ev.get("contracts") or []:
                r = _pm_row(c, ev)
                if r:
                    out.append(r)
    return out


def _pm_row(c, ev=None):
    if not c or c.get("closed") or not c.get("accepting") or c.get("best_ask") is None or c.get("best_bid") is None:
        return None
    if not (0 < c["best_ask"] < 1) or not (0 < c["best_bid"] < 1):
        return None
    ev = ev or {}
    return {"venue": "polymarket", "id": c["condition"], "event": ev.get("title") or "", "slug": ev.get("slug") or "",
            "title": c.get("question") or ev.get("title") or "", "label": c.get("label") or "",
            "yes_ask": c["best_ask"], "yes_bid": c["best_bid"], "no_ask": round(1 - c["best_bid"], 4),
            "no_bid": round(1 - c["best_ask"], 4), "fee_rate": c.get("fee_rate") or 0,
            "fee_exp": c.get("fee_exponent") or 1, "volume24": c.get("volume24h") or 0,
            "end": _ts(c.get("end")), "image": c.get("image") or ev.get("image") or ""}


def polymarket_prices(known):
    """Fresh prices of the matched Polymarket markets only (Gamma, 50 conditions per request); titles and slugs stay
    from the full pass. known: {condition: row of the full pass}."""
    out, conds = {}, list(known)
    for i in range(0, len(conds), 50):
        params = "&".join(f"condition_ids={c}" for c in conds[i:i + 50])
        rows = pm.fetch(pm.GAMMA + "/markets?limit=50&" + params, gap=0.2, timeout=30)
        for item in rows if isinstance(rows, list) else []:
            c = pm.contract(item)
            old = known.get((c or {}).get("condition"))
            r = _pm_row(c, {"title": old["event"], "slug": old["slug"], "image": old["image"]} if old else None)
            if r and old:
                r["title"], r["label"] = old["title"], old["label"]
                out[r["id"]] = r
    return out


# ---------------------------------------------------------------- matching

def _text(m):
    return f"{m['title']} {m['label']}" if m["label"] and m["label"].lower() not in m["title"].lower() else m["title"]


def match(pms, others, min_score=MIN_MATCH):
    """[(polymarket market, other market, score)] — the best other market for each Polymarket one, by idf-weighted
    overlap of words. Numbers must agree (all of one side's numbers are in the other), and so must the names in the
    labels ("JD Vance" of a «who will win» list)."""
    docs = [(o, tokens(_text(o)), tokens(o["label"])) for o in others]
    df = {}
    for _, t, _ in docs:
        for w in t:
            df[w] = df.get(w, 0) + 1
    n = max(len(docs), 1)
    idf = {w: math.log(1 + n / c) for w, c in df.items()}
    index = {}
    for i, (_, t, _) in enumerate(docs):
        for w in t:
            if df[w] <= 300:                       # common words do not open candidates
                index.setdefault(w, []).append(i)
    out = []
    for p in pms:
        pt, plabel = tokens(_text(p)), tokens(p["label"])
        cand = {}
        for w in pt:
            for i in index.get(w, ()):
                cand[i] = cand.get(i, 0) + 1
        best = None
        for i, hits in cand.items():
            if hits < 2:
                continue
            o, ot, olabel = docs[i]
            pn, on = {w for w in pt if w.startswith("n")} & _numbers(pt), {w for w in ot if w.startswith("n")} & _numbers(ot)
            if pn and on and not (pn <= on or on <= pn):
                continue
            if plabel and not (plabel <= ot):
                continue
            if olabel and not (olabel <= pt):
                continue
            if (pt ^ ot) & CRITICAL:
                continue                              # the same names, another question
            if p.get("end") and o.get("end") and abs(p["end"] - o["end"]) > 90 * 86400:
                continue                              # same words, other year or season
            inter = sum(idf.get(w, 1) for w in pt & ot)
            union = sum(idf.get(w, 1) for w in pt | ot)
            s = inter / union if union else 0
            if s >= min_score and (not best or s > best[1]):
                best = (o, s)
        if best:
            out.append((p, best[0], round(best[1], 3)))
    return out


def _numbers(ws):
    return {w for w in ws if re.fullmatch(r"n\d+(\.\d+)?", w)}


# ---------------------------------------------------------------- prices

def pair(p, o, score):
    """Gap and sure profit of one matched pair; costs include both taker fees."""
    pm_fee = lambda x: trading.fee_per_share(x, p.get("fee_rate") or 0, p.get("fee_exp") or 1)   # noqa: E731
    o_fee = kalshi_fee if o["venue"] == "kalshi" else (lambda x: 0.0)
    pm_mid = (p["yes_ask"] + p["yes_bid"]) / 2
    o_mid = (o["yes_ask"] + (o.get("yes_bid") or o["yes_ask"])) / 2
    ways = [("yes_pm", p["yes_ask"] + pm_fee(p["yes_ask"]) + o["no_ask"] + o_fee(o["no_ask"])),
            ("no_pm", p["no_ask"] + pm_fee(p["no_ask"]) + o["yes_ask"] + o_fee(o["yes_ask"]))]
    side, cost = min(ways, key=lambda x: x[1])
    pct = (1 - cost) / cost
    ends = [e for e in (p.get("end"), o.get("end")) if e]
    days = max(1.0, (max(ends) - time.time()) / 86400) if ends else None
    arb = {"side": side, "cost": round(cost, 4), "profit": round(1 - cost, 4), "pct": round(pct, 4), "days": round(days, 1) if days else None,
           "annual": round((1 + pct) ** (365 / days) - 1, 3) if days and days >= 30 and pct < 1 else None} if pct >= MIN_ARB else None
    return {"pm": {k: p.get(k) for k in ("id", "slug", "event", "title", "label", "yes_ask", "yes_bid", "no_ask", "volume24", "end", "image", "fee_rate")},
            "other": {k: o.get(k) for k in ("venue", "id", "event", "title", "label", "yes_ask", "yes_bid", "no_ask", "volume", "volume24", "end", "url", "book")},
            "match": score, "gap": round(pm_mid - o_mid, 4), "pm_mid": round(pm_mid, 4), "other_mid": round(o_mid, 4),
            "best_cost": round(cost, 4), "arb": arb}


# ---------------------------------------------------------------- bookmakers (optional key)

SPORTS = ("basketball_nba", "americanfootball_nfl", "icehockey_nhl", "baseball_mlb", "mma_mixed_martial_arts",
          "basketball_ncaab", "americanfootball_ncaaf", "tennis_atp_aus_open_singles")


def odds_key():
    return os.environ.get("KONTUR_ODDS_API_KEY", "").strip()


def bookmaker_markets(key, sports=SPORTS):
    """Two-way match odds as «markets»: one per team, «Да» = that team wins at the best price among bookmakers.
    A decimal price o pays 1 for a stake of 1/o, so the cost of a $1 payout is 1/o; «Нет» is the other team."""
    out = []
    for sport in sports:
        url = f"{ODDS}/sports/{sport}/odds?regions=eu,us,uk&markets=h2h&oddsFormat=decimal&apiKey={key}"
        try:
            games = pm.fetch(url, gap=0.5, timeout=30)
        except (pm.UpstreamError, LookupError):
            continue
        for g in games if isinstance(games, list) else []:
            best = {}
            for b in g.get("bookmakers") or []:
                for mk in b.get("markets") or []:
                    if mk.get("key") != "h2h":
                        continue
                    for oc in mk.get("outcomes") or []:
                        price = _f(oc.get("price"))
                        if price and price > 1 and price > best.get(oc.get("name"), (0, ""))[0]:
                            best[oc.get("name")] = (price, b.get("title") or b.get("key") or "")
            if len(best) != 2:
                continue                              # a draw is possible or a side is missing: not a two-way pair
            (a, (pa, ba)), (h, (ph, bh)) = list(best.items())
            event = f"{g.get('away_team')} vs. {g.get('home_team')}"
            for team, price, book, other, oprice in ((a, pa, ba, h, ph), (h, ph, bh, a, pa)):
                out.append({"venue": "bookmaker", "id": f"{g.get('id')}:{team}", "event": event, "title": f"{event}: {team}",
                            "label": team, "yes_ask": round(1 / price, 4), "yes_bid": None, "no_ask": round(1 / oprice, 4),
                            "no_bid": None, "volume": 0, "volume24": 0, "end": _ts(g.get("commence_time")),
                            "book": book, "url": ""})
    return out


# ---------------------------------------------------------------- the job and the page

def _save(db, key, body):
    db.execute("INSERT INTO xvenue(key, at, body) VALUES(?, ?, ?) ON CONFLICT(key) DO UPDATE SET at=excluded.at, body=excluded.body",
               (key, time.time(), json.dumps(body, ensure_ascii=False, separators=(",", ":"))))


def _load(db, key):
    row = db.execute("SELECT at, body FROM xvenue WHERE key=?", (key,)).fetchone()
    return (row[0], json.loads(row[1])) if row else (None, None)


def _finish(db, rows, counts, notes, t0, key_on):
    rows.sort(key=lambda r: (r["arb"] is None, -(r["arb"] or {}).get("pct", 0), -abs(r["gap"])))
    snap = {"at": time.time(), "seconds": round(time.time() - t0, 1), "rows": rows, "counts": counts,
            "bookmakers": key_on, "notes": notes}
    _save(db, "arb", snap)
    return snap


def refresh(db):
    """Full pass: every open market of every venue, matching anew (every 6 hours)."""
    t0 = time.time()
    pms = polymarket_markets()
    venues, notes = {}, []
    try:
        venues["kalshi"] = kalshi_markets()
    except (pm.UpstreamError, LookupError, ValueError) as exc:
        notes.append(f"Kalshi: {exc}")
    key = odds_key()
    if key:
        try:
            venues["bookmaker"] = bookmaker_markets(key)
        except (pm.UpstreamError, LookupError, ValueError) as exc:
            notes.append(f"Букмекеры: {exc}")
    rows, pairs = [], []
    for name, others in venues.items():
        for p, o, s in match(pms, others):
            r = pair(p, o, s)
            if abs(r["gap"]) > MAX_GAP:
                continue                              # almost always two different questions
            rows.append(r)
            pairs.append([p["id"], name, o["id"], s])
    used_pm, used_o = {x[0] for x in pairs}, {x[2] for x in pairs}
    _save(db, "arb_pairs", {"pairs": pairs, "pms": {p["id"]: p for p in pms if p["id"] in used_pm},
                            "others": {o["id"]: o for v in venues.values() for o in v if o["id"] in used_o}})
    return _finish(db, rows, {"polymarket": len(pms), **{k: len(v) for k, v in venues.items()}}, notes, t0, bool(key))


def quick(db):
    """Prices only, for the pairs the last full pass found (every 5 minutes): the Polymarket pages and the matched
    Kalshi tickers; bookmaker prices stay from the full pass (the free plan of The Odds API counts requests)."""
    t0 = time.time()
    _, saved = _load(db, "arb_pairs")
    _, last = _load(db, "arb")
    if not saved or not last:
        return None
    pms, others, notes = dict(saved.get("pms") or {}), dict(saved["others"]), []
    try:
        pms.update(polymarket_prices(pms))
    except (pm.UpstreamError, LookupError, ValueError) as exc:
        notes.append(f"Polymarket: {exc}")
    try:
        others.update(kalshi_prices([o for _, v, o, _ in saved["pairs"] if v == "kalshi"]))
    except (pm.UpstreamError, LookupError, ValueError) as exc:
        notes.append(f"Kalshi: {exc}")
    rows = [r for r in (pair(pms[p], others[o], s) for p, _, o, s in saved["pairs"] if p in pms and o in others)
            if abs(r["gap"]) <= MAX_GAP]
    return _finish(db, rows, last.get("counts") or {}, notes, t0, last.get("bookmakers", False))


FULL_EVERY, QUICK_EVERY = 6 * 3600, 300


def step(db):
    """The background job: a full pass when due, otherwise a price pass."""
    full_at, _ = _load(db, "arb_pairs")
    if not full_at or time.time() - full_at >= FULL_EVERY:
        return refresh(db)
    at, _ = _load(db, "arb")
    if not at or time.time() - at >= QUICK_EVERY:
        return quick(db)
    return None


def snapshot(db, *, only="", venue="", slug="", min_match=0.0, limit=200):
    row = db.execute("SELECT body FROM xvenue WHERE key='arb'").fetchone()
    if not row:
        return {"at": None, "rows": [], "counts": {}, "total": 0, "arbs": 0, "bookmakers": bool(odds_key()),
                "notes": ["Первое сравнение ещё идёт — обычно несколько минут после запуска сервера."]}
    snap = json.loads(row[0])
    rows = snap["rows"]
    if only == "arb":
        rows = [r for r in rows if r["arb"]]
    elif only == "gap":
        rows = [r for r in rows if abs(r["gap"]) >= 0.05]
    if venue:
        rows = [r for r in rows if r["other"]["venue"] == venue]
    if slug:
        rows = [r for r in rows if r["pm"].get("slug") == slug]
    if min_match:
        rows = [r for r in rows if r["match"] >= min_match]
    snap["arbs"] = sum(1 for r in snap["rows"] if r["arb"])
    snap["total"] = len(rows)
    snap["rows"] = rows[:limit]
    return snap
