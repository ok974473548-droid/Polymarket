"""Shadow market making (1.53): «buy at the bid, sell at the ask» on recorded books — no money, only a ledger.

1. `pick` chooses ~20 liquid outcomes (tight spread, price 10–90¢, not a short round, more than a day to the end);
   the main process keeps their books and trades on the tape (`books.record`, table `book_tape`).
2. `run` replays the tape incrementally for every variant in VARIANTS (`simulate`): a quote joins the best bid
   (and, holding shares, the best ask for all of them) at the back of the queue; shares in front of it are the size shown at that
   price when it was placed, reduced by trades at that price and never more than the size shown now (orders in front
   may cancel, ours keeps its place); a trade through our price fills the rest. A maker pays no fee.
3. Results per variant and day go to `mm_days`; fills with the mid a minute later (markout — how much the price
   moved against us right after a fill) to `mm_fills`.

The question this answers: does two-sided quoting earn after adverse selection on real Polymarket books?
"""
import json
import time

from .. import jsonx
from .. import books, categories, scout
from .. import polymarket as pm

PICK_COUNT = 20
PICK_EVERY = 3600
SIZE_USD = 20.0
MARKOUT_S = 60.0
LOOKBACK_S = 3 * 86400
TAPE_DEPTH = 10            # levels per side on the tape (only the best ones matter here)
TAPE_KEEP_S = 3 * 86400    # the replay is incremental: older tape of these outcomes is not needed

# each variant: min spread to quote, step inside the spread when it is wide, inventory limit in $, skew of the ask
VARIANTS = {
    "join": {"min_spread": 0.02, "improve": False, "max_inv": 100.0, "lean": 0.0},
    "improve": {"min_spread": 0.03, "improve": True, "max_inv": 100.0, "lean": 0.0},
    "wide": {"min_spread": 0.04, "improve": False, "max_inv": 100.0, "lean": 0.0},
    "lean": {"min_spread": 0.02, "improve": False, "max_inv": 60.0, "lean": 0.01},
}


# ---------------------------------------------------------------- choosing markets

def candidates(events, now=None):
    """Outcomes worth recording from catalog events (order: 24 h volume)."""
    now = now or time.time()
    out = []
    for ev in events:
        for c in ev.get("contracts") or []:
            if c.get("closed") or not c.get("accepting") or not c.get("outcomes"):
                continue
            tok = c["outcomes"][0].get("token")
            bid, ask = c.get("best_bid"), c.get("best_ask")
            end = pm.iso_to_ts(c.get("end") or ev.get("end"))
            if not tok or bid is None or ask is None or not 0.10 <= (bid + ask) / 2 <= 0.90 or ask - bid > 0.03:
                continue
            if scout.SHORT_TERM.search(c.get("question") or ev.get("title") or "") or (end and end - now < 86400):
                continue
            out.append({"token": tok, "condition": c["condition"], "question": c.get("question") or ev.get("title") or "",
                        "event_slug": ev.get("slug") or "", "title": ev.get("title") or "", "end": end,
                        "volume24h": c.get("volume24h") or 0.0})
    return out


def pick(db, now=None):
    """Refresh the recorded outcomes (at most once an hour): the busiest that pass `candidates`, two per event."""
    now = now or time.time()
    last = db.execute("SELECT MAX(picked) FROM mm_markets WHERE active=1").fetchone()[0]
    if last and now - last < PICK_EVERY:
        return False
    events = []
    for offset in (0, 50):
        events += pm.catalog(db, order="volume", offset=offset, limit=50).get("data") or []
    chosen, per_event = [], {}
    for c in sorted(candidates(events, now), key=lambda c: -c["volume24h"]):
        if per_event.get(c["event_slug"], 0) >= 2:
            continue
        per_event[c["event_slug"]] = per_event.get(c["event_slug"], 0) + 1
        chosen.append(c)
        if len(chosen) >= PICK_COUNT:
            break
    if not chosen:
        return False
    cats = categories.of_events(db, {c["event_slug"]: c["title"] for c in chosen})
    db.execute("UPDATE mm_markets SET active=0")
    for c in chosen:
        db.execute("""INSERT INTO mm_markets(token, condition, question, cat, end_ts, picked, active) VALUES(?,?,?,?,?,?,1)
                      ON CONFLICT(token) DO UPDATE SET active=1, picked=excluded.picked, end_ts=excluded.end_ts""",
                   (c["token"], c["condition"], c["question"], cats.get(c["event_slug"], "other"), c["end"], now))
    return True


def recorded(db):
    return [r[0] for r in db.execute("SELECT token FROM mm_markets WHERE active=1")]


# ---------------------------------------------------------------- the simulation

def new_state():
    return {"cash": 0.0, "inv": 0.0, "bid": None, "ask": None, "mid": None, "pending": [], "traded": 0.0}


def _level(levels, price):
    for p, s in levels:
        if abs(p - price) < 1e-9:
            return s
    return 0.0


def simulate(tape, params, state=None, end_ts=None):
    """Replay one token's tape [(kind, at, data)] with one variant. Returns (state, fills whose markout is known).

    A fill is {"at", "side", "price", "shares", "mid", "markout"} where markout = (mid a minute later − price) for a
    buy and (price − mid a minute later) for a sell: positive when the fill was good for us."""
    st = state or new_state()
    fills = []
    tick = 0.01
    for kind, at, data in tape:
        if kind == "book":
            bids, asks = data["bids"], data["asks"]
            if not bids or not asks:
                continue
            bb, ba = bids[0][0], asks[0][0]
            mid = (bb + ba) / 2
            st["mid"] = mid
            for f in [f for f in st["pending"] if at - f["at"] >= MARKOUT_S]:
                f["markout"] = (mid - f["price"]) if f["side"] == "buy" else (f["price"] - mid)
                st["pending"].remove(f)
                fills.append(f)             # a fill is reported once its markout is known
            quoting = ba - bb >= params["min_spread"] - 1e-9 and 0.05 <= mid <= 0.95 and not (end_ts and end_ts - at < 3600)
            # bid
            want = None
            if quoting and st["inv"] * mid < params["max_inv"]:
                want = bb + tick if params["improve"] and ba - bb >= 3 * tick - 1e-9 else bb
            st["bid"] = _requote(st["bid"], want, bids, SIZE_USD / want if want else 0)
            # ask: only shares held (no shorting); leaning lowers it when holding a lot
            want = None
            if quoting and st["inv"] > 1e-9:
                want = ba - tick if params["improve"] and ba - bb >= 3 * tick - 1e-9 else ba
                if params["lean"] and st["inv"] * mid > params["max_inv"] / 2:
                    want = max(bb + tick, want - params["lean"])
            st["ask"] = _requote(st["ask"], want, asks, st["inv"] if want else 0)   # offer everything held
        else:
            price, size, side = data
            if side == "SELL" and st["bid"]:          # a seller hits the bids
                q = _consume(st["bid"], price, size, below=True)
                if q > 1e-9:
                    _fill(st, at, "buy", st["bid"]["price"], q)
            elif side == "BUY" and st["ask"]:         # a buyer lifts the asks
                q = _consume(st["ask"], price, size, below=False)
                if q > 1e-9:
                    _fill(st, at, "sell", st["ask"]["price"], min(q, st["inv"]))
    return st, fills


def _requote(quote, price, levels, shares):
    if price is None or shares < 1e-9:
        return None
    price = round(price, 4)
    shown = _level(levels, price)
    if quote and abs(quote["price"] - price) < 1e-9:
        quote["ahead"] = min(quote["ahead"], shown)
        quote["left"] = shares
        return quote
    return {"price": price, "ahead": shown, "left": shares}


def _consume(quote, price, size, below):
    """Shares of ours a trade at `price` fills: all that is left when it trades through, the part beyond the queue at it."""
    through = price < quote["price"] - 1e-9 if below else price > quote["price"] + 1e-9
    if through:
        q = quote["left"]
    elif abs(price - quote["price"]) < 1e-9:
        q = min(quote["left"], max(0.0, size - quote["ahead"]))
        quote["ahead"] = max(0.0, quote["ahead"] - size)
    else:
        return 0.0
    quote["left"] -= q
    return q


def _fill(st, at, side, price, shares):
    if side == "buy":
        st["cash"] -= price * shares
        st["inv"] += shares
        if st["bid"] and st["bid"]["left"] < 1e-9:
            st["bid"] = None
    else:
        st["cash"] += price * shares
        st["inv"] -= shares
        if st["ask"] and (st["ask"]["left"] < 1e-9 or st["inv"] < 1e-9):
            st["ask"] = None
    st["traded"] += price * shares
    f = {"at": at, "side": side, "price": price, "shares": shares, "mid": st["mid"], "markout": None}
    st["pending"].append(f)
    return f


def equity(st):
    return st["cash"] + st["inv"] * (st["mid"] or 0.0)


# ---------------------------------------------------------------- the job

def run(db, now=None, budget=60.0):
    """Advance every (variant, token) through the tape recorded since its last run; write fills and day results."""
    now = now or time.time()
    upto = now - MARKOUT_S                 # leave the last minute for the next run (its trades may still be coming)
    started = time.monotonic()
    tokens = db.execute("SELECT token, end_ts FROM mm_markets").fetchall()
    done = 0
    for tok, end_ts in tokens:
        if time.monotonic() - started > budget:
            break
        rows = {r[0]: r for r in db.execute("SELECT variant, state, through FROM mm_state WHERE token=?", (tok,))}
        since = min([r[2] for r in rows.values()] + [upto]) if len(rows) == len(VARIANTS) else upto - LOOKBACK_S
        tape = list(books.replay(db, tok, since, upto))
        for name, params in VARIANTS.items():
            row = rows.get(name)
            st = jsonx.loads(row[1]) if row else new_state()
            through = row[2] if row else since
            part = [x for x in tape if x[1] > through]
            if not part:
                continue
            day_eq = {}
            st, fills = _run_days(part, params, st, end_ts, day_eq)
            for day, (start_eq, end_eq, n, traded) in day_eq.items():
                db.execute("""INSERT INTO mm_days(variant, token, day, pnl, fills, traded) VALUES(?,?,?,?,?,?)
                              ON CONFLICT(variant, token, day) DO UPDATE SET pnl=pnl+excluded.pnl, fills=fills+excluded.fills,
                              traded=traded+excluded.traded""", (name, tok, day, end_eq - start_eq, n, traded))
            db.executemany("INSERT INTO mm_fills(variant, token, at, side, price, shares, mid, markout) VALUES(?,?,?,?,?,?,?,?)",
                           [(name, tok, f["at"], f["side"], f["price"], f["shares"], f["mid"], f["markout"]) for f in fills])
            db.execute("""INSERT INTO mm_state(variant, token, state, through) VALUES(?,?,?,?)
                          ON CONFLICT(variant, token) DO UPDATE SET state=excluded.state, through=excluded.through""",
                       (name, tok, json.dumps(st), part[-1][1]))
            done += 1
    return done


def _run_days(tape, params, st, end_ts, day_eq):
    """simulate() day by day (UTC), so each day gets its change of equity; markouts are filled in later fills too."""
    out = []
    day = None
    chunk = []

    def flush():
        nonlocal st
        if not chunk:
            return
        before = equity(st)
        traded_before = st["traded"]
        st, fills = simulate(chunk, params, st, end_ts)
        out.extend(fills)
        prev = day_eq.get(day)
        n = len(fills) + (prev[2] if prev else 0)
        day_eq[day] = (prev[0] if prev else before, equity(st), n, st["traded"] - traded_before + (prev[3] if prev else 0))
    for x in tape:
        d = time.strftime("%Y-%m-%d", time.gmtime(x[1]))
        if d != day:
            flush()
            day, chunk = d, []
        chunk.append(x)
    flush()
    return st, out


def trim_tape(db, now=None):
    """Drop tape of the recorded outcomes that every variant has already passed and that is older than TAPE_KEEP_S
    (outcomes that also have resting orders keep theirs: the general 14-day rule of books.flush_tape)."""
    now = now or time.time()
    cut = now - TAPE_KEEP_S
    for tok, through in db.execute("SELECT token, MIN(through) FROM mm_state GROUP BY token").fetchall():
        if db.execute("SELECT 1 FROM orders WHERE token_id=? AND status='open' LIMIT 1", (tok,)).fetchone():
            continue
        db.execute("DELETE FROM book_tape WHERE token=? AND at<?", (tok, min(cut, through)))


def report(db):
    """Per variant: days, fills, traded $, result $ (marked at the mid), result per $100 traded, mean markout."""
    rows = []
    for name in VARIANTS:
        days = db.execute("SELECT day, SUM(pnl), SUM(fills), SUM(traded) FROM mm_days WHERE variant=? GROUP BY day ORDER BY day",
                          (name,)).fetchall()
        mk = db.execute("SELECT AVG(markout * shares) / AVG(price * shares), COUNT(markout) FROM mm_fills WHERE variant=? AND markout IS NOT NULL",
                        (name,)).fetchone()
        inv = db.execute("SELECT state FROM mm_state WHERE variant=?", (name,)).fetchall()
        held = sum((jsonx.loads(s)["inv"] * (jsonx.loads(s)["mid"] or 0)) for (s,) in inv)
        pnl = sum(d[1] for d in days)
        traded = sum(d[3] for d in days)
        rows.append({"variant": name, **VARIANTS[name], "days": len(days), "fills": int(sum(d[2] for d in days)),
                     "traded": round(traded, 2), "pnl": round(pnl, 2),
                     "per_100": round(pnl / traded * 100, 3) if traded else None,
                     "days_up": sum(1 for d in days if d[1] > 0), "markout": round(mk[0], 4) if mk[0] is not None else None,
                     "held": round(held, 2), "by_day": [{"day": d[0], "pnl": round(d[1], 2), "fills": d[2]} for d in days[-30:]]})
    markets = [dict(zip(("token", "question", "cat", "active"), r))
               for r in db.execute("SELECT token, question, cat, active FROM mm_markets ORDER BY active DESC, picked DESC LIMIT 40")]
    return {"variants": rows, "markets": markets, "size_usd": SIZE_USD}
