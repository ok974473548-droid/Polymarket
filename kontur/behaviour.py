"""1.51: behavioural profile of a trader — how they bet, not only how much they made.

From the wallet's public positions (open and closed) and its last trades: preferred topics, bet size, how often they
trade, which prices they buy (long shots or favourites), how long they hold, at what hours they are active, how
concentrated the open money is; a few plain labels describe the style. Every figure is computed from the data on the
page's date; the labels are thresholds on those figures (STYLE), nothing is inferred beyond them.
"""

import statistics
import time
from collections import Counter

from . import categories, polymarket as pm

TTL = 3600
LONGSHOT, FAVOURITE = 0.25, 0.75     # entry price below / above: a long shot / a favourite


def _median(xs):
    xs = [x for x in xs if x is not None]
    return statistics.median(xs) if xs else None


def _pct(xs, q):
    xs = sorted(x for x in xs if x is not None)
    if not xs:
        return None
    return xs[min(len(xs) - 1, int(q * len(xs)))]


def cost_of(p):
    """Money put into a position: average price × shares bought (traders.position_cost; total_cost_usdc of a closed
    position is the cost of what is left, usually 0)."""
    if p.get("avg_price") is not None and p.get("total_size"):
        return p["avg_price"] * p["total_size"]
    if p.get("avg_price") is not None and p.get("current_size"):
        return p["avg_price"] * p["current_size"]
    return p.get("total_cost_usdc")


def profile(positions, trades, cats, now=None):
    """Pure part. positions: open + closed rows of Data API v2; trades: the wallet's trades; cats: {event_slug: category}."""
    now = now or time.time()
    costs = [(p, cost_of(p)) for p in positions]
    costs = [(p, c) for p, c in costs if c and c > 0]
    total = sum(c for _, c in costs) or 0

    # topics by money
    by_cat = Counter()
    for p, c in costs:
        by_cat[cats.get(p.get("event_slug")) or categories.of_text(p.get("event_slug"), p.get("title"))] += c
    topics = [{"category": k, "label": categories.CATS.get(k, k), "share": round(v / total, 3)}
              for k, v in by_cat.most_common(5)] if total else []

    # entry prices
    priced = [(p.get("avg_price"), c) for p, c in costs if p.get("avg_price") is not None]
    w = sum(c for _, c in priced)
    price_mix = {"longshot": 0.0, "middle": 0.0, "favourite": 0.0}
    for price, c in priced:
        price_mix["longshot" if price < LONGSHOT else "favourite" if price > FAVOURITE else "middle"] += c
    price_mix = {k: round(v / w, 3) for k, v in price_mix.items()} if w else None
    avg_entry = sum(pr * c for pr, c in priced) / w if w else None

    # size
    sizes = [c for _, c in costs]
    trade_usd = [(t.get("size") or 0) * (t.get("price") or 0) for t in trades]

    # frequency and hours
    stamps = sorted(int(t["timestamp"]) for t in trades if t.get("timestamp"))
    span_days = max(1.0, (stamps[-1] - stamps[0]) / 86400) if len(stamps) > 1 else None
    per_day = len(stamps) / span_days if span_days else None
    active_days = len({s // 86400 for s in stamps})
    hours = [0] * 24
    for s in stamps:
        hours[time.gmtime(s).tm_hour] += 1
    sells = sum(1 for t in trades if t.get("side") == "SELL")
    sell_share = sells / len(trades) if trades else None

    # holding time of closed positions
    holds = [(pm.num(p.get("last_event_at")) - pm.num(p.get("first_entry_at"))) / 86400 for p in positions
             if (p.get("status") or "").upper() == "CLOSED" and pm.num(p.get("last_event_at")) and pm.num(p.get("first_entry_at"))
             and pm.num(p.get("last_event_at")) >= pm.num(p.get("first_entry_at"))]

    # concentration (results are on the profile already, from all positions; this sample is the last 500)
    open_rows = [p for p in positions if (p.get("status") or "").upper() != "CLOSED" and (p.get("current_value") or 0) > 0]
    open_value = sum(p["current_value"] for p in open_rows)
    top_share = max((p["current_value"] for p in open_rows), default=0) / open_value if open_value else None

    out = {
        "positions": len(positions), "trades": len(trades), "money": round(total, 2),
        "topics": topics,
        "bet": {"median": _median(sizes), "p90": _pct(sizes, 0.9), "trade_median": _median(trade_usd)},
        "price": {"avg_entry": avg_entry, "mix": price_mix},
        "pace": {"per_day": per_day, "active_days": active_days, "span_days": span_days,
                 "last": stamps[-1] if stamps else None},
        "hours": hours, "sell_share": sell_share,
        "hold_days": _median(holds),
        "open": {"count": len(open_rows), "value": round(open_value, 2), "top_share": top_share},
    }
    out["style"] = style(out)
    return out


# label: (test, text, hint). The tests read the profile; the first matching of each group is kept.
def style(p):
    """Plain labels of the trading style, each with the figure behind it."""
    out = []
    mix = (p["price"] or {}).get("mix") or {}
    if mix.get("longshot", 0) >= 0.5:
        out.append(("Охотник за дешёвыми исходами", f"{round(mix['longshot'] * 100)}% денег — в исходы дешевле {round(LONGSHOT * 100)}¢"))
    elif mix.get("favourite", 0) >= 0.5:
        out.append(("Ставит на фаворитов", f"{round(mix['favourite'] * 100)}% денег — в исходы дороже {round(FAVOURITE * 100)}¢"))
    elif mix:
        out.append(("Средние цены", "чаще покупает исходы от 25¢ до 75¢"))
    per_day = (p["pace"] or {}).get("per_day")
    if per_day is not None:
        if per_day >= 50:
            out.append(("Похож на робота", f"{round(per_day)} сделок в день"))
        elif per_day >= 10:
            out.append(("Частый трейдер", f"{round(per_day)} сделок в день"))
        elif per_day < 0.5:
            out.append(("Редкие ставки", f"сделка раз в {round(1 / per_day) if per_day else '—'} дн."))
    bet = (p["bet"] or {}).get("median")
    if bet is not None:
        if bet >= 5000:
            out.append(("Крупный игрок", f"обычная ставка ≈ ${round(bet):,}".replace(",", " ")))
        elif bet < 20:
            out.append(("Мелкие ставки", f"обычная ставка ≈ ${bet:.2f}" if bet < 1 else f"обычная ставка ≈ ${bet:.0f}"))
    if p["sell_share"] is not None:
        if p["sell_share"] < 0.1:
            out.append(("Держит до развязки", "почти не продаёт до решения рынка"))
        elif p["sell_share"] > 0.4:
            out.append(("Перепродаёт", f"{round(p['sell_share'] * 100)}% сделок — продажи"))
    if p["topics"] and p["topics"][0]["share"] >= 0.7 and p["topics"][0]["category"] != "other":
        out.append((f"Узкий специалист: {p['topics'][0]['label'].lower()}", f"{round(p['topics'][0]['share'] * 100)}% денег в одной теме"))
    top = (p["open"] or {}).get("top_share")
    if top is not None and top >= 0.4 and (p["open"] or {}).get("count", 0) >= 3:
        out.append(("Всё в одну корзину", f"{round(top * 100)}% открытых денег — в одной ставке"))
    hold = p.get("hold_days")
    if hold is not None and hold < 0.05:
        out.append(("Краткосрочный", "закрывает ставки в течение часа"))
    return [{"label": a, "why": b} for a, b in out]


def of_wallet(db, wallet):
    wallet = pm.address(wallet)

    def load():
        rows = []
        for status in ("OPEN", "CLOSED"):
            try:
                rows += pm.positions_page(user=wallet, status=status, sort="TIMESTAMP", limit=500, gap=0.05)["rows"]
            except (pm.UpstreamError, LookupError):
                pass
        for r in rows:
            r.setdefault("status", "")
        trades, cursor = [], ""
        for _ in range(3):
            page = pm.trades_page(user=wallet, limit=100, cursor=cursor, taker_only=False, gap=0.05)
            trades += page["rows"]
            cursor = page["next"]
            if not cursor:
                break
        titles = {r.get("event_slug"): r.get("title") for r in rows if r.get("event_slug")}
        cats = categories.of_events(db, dict(list(titles.items())[:300]), fetch=False)
        out = profile(rows, trades, cats)
        out["at"] = time.time()
        return out
    return pm.cached(db, "behaviour:" + wallet, TTL, load)
