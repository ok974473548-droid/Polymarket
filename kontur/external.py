"""1.51: portfolios on other venues, read by a public wallet address — no keys, nothing is traded from here.

Polymarket: Data API v2 open positions of the address (your real Polymarket wallet next to the virtual accounts).
Limitless: `api.limitless.exchange/portfolio/<address>/positions` (CLOB positions; sums are in USDC units of 6 decimals).
Kalshi is not here: its portfolio is readable only with a signed API key, and Контур keeps no exchange keys.
"""

import re
import time
from datetime import datetime

from . import polymarket as pm

VENUES = {"polymarket": "Polymarket", "limitless": "Limitless"}
LIMITLESS = "https://api.limitless.exchange"
MAX_WALLETS = 10
TTL = 60
DUST = 0.01                # leftovers of a share after selling are not positions
ADDRESS = re.compile(r"^0x[0-9a-fA-F]{40}$")


def _ts(iso):
    try:
        return datetime.fromisoformat(str(iso).replace("Z", "+00:00")).timestamp()
    except ValueError:
        return None


def _usdc(v):
    try:
        return int(v or 0) / 1e6
    except (TypeError, ValueError):
        return 0.0


def limitless_rows(raw):
    """Pure part: open positions of a Limitless portfolio answer."""
    out = []
    for item in (raw or {}).get("clob") or []:
        m = item.get("market") or {}
        last = item.get("latestTrade") or {}
        bal = item.get("tokensBalance") or {}
        for side, label, price_key in (("yes", "Да", "latestYesPrice"), ("no", "Нет", "latestNoPrice")):
            pos = (item.get("positions") or {}).get(side) or {}
            shares = _usdc(bal.get(side))
            if shares < DUST:
                continue
            won = m.get("winningOutcomeIndex")
            if m.get("closed") and won is not None:
                price = 1.0 if (won == 0) == (side == "yes") else 0.0
            else:
                price = pm.num(last.get(price_key))
            cost = _usdc(pos.get("cost"))
            settled = bool(m.get("closed")) and won is not None
            value = shares * price if settled or not pos.get("marketValue") else _usdc(pos.get("marketValue"))
            out.append({"title": m.get("title") or m.get("slug") or "", "outcome": label, "shares": round(shares, 4),
                        "avg": _usdc(pos.get("fillPrice")) or (cost / shares if shares else None), "price": price,
                        "cost": round(cost, 2), "value": round(value, 2),
                        "pnl": round(value - cost + _usdc(pos.get("realisedPnl")), 2),
                        "end": _ts(m.get("expirationDate") or m.get("deadline")), "closed": bool(m.get("closed")),
                        "image": m.get("imageUrl") or "", "url": f"https://limitless.exchange/markets/{m.get('slug')}" if m.get("slug") else ""})
    return out


def polymarket_rows(rows):
    out = []
    for p in rows:
        shares = p.get("current_size") or 0
        if shares < DUST:
            continue
        cost = (p.get("avg_price") or 0) * shares
        out.append({"title": p.get("title") or "", "outcome": p.get("outcome") or "", "shares": round(shares, 4),
                    "avg": p.get("avg_price"), "price": p.get("current_price"), "cost": round(cost, 2),
                    "value": round(p.get("current_value") or 0, 2),
                    "pnl": round((p.get("current_value") or 0) - cost, 2),
                    "end": _ts(p.get("end_date")) if isinstance(p.get("end_date"), str) else pm.num(p.get("end_date")),
                    "closed": bool(p.get("redeemable")), "image": p.get("icon") or "", "slug": p.get("event_slug") or "",
                    "url": f"https://polymarket.com/event/{p.get('event_slug')}" if p.get("event_slug") else ""})
    return out


def positions(db, venue, address):
    if venue not in VENUES or not ADDRESS.match(address or ""):
        raise ValueError("Неизвестная площадка или адрес")

    def load():
        if venue == "polymarket":
            rows = pm.positions_page(user=address, status="OPEN", sort="CURRENT_VALUE", limit=200, gap=0.05)["rows"]
            got = polymarket_rows(rows)
        else:
            try:
                raw = pm.fetch(f"{LIMITLESS}/portfolio/{address}/positions", timeout=20, gap=0.2)
            except LookupError:
                raw = {}                      # an address that never traded there
            got = limitless_rows(raw)
        got.sort(key=lambda r: -r["value"])
        return {"rows": got, "value": round(sum(r["value"] for r in got), 2), "cost": round(sum(r["cost"] for r in got), 2),
                "pnl": round(sum(r["pnl"] for r in got), 2), "at": time.time()}
    return pm.cached(db, f"ext:{venue}:{address.lower()}", TTL, load)


def listing(db, uid):
    wallets = [dict(r) for r in db.execute(
        "SELECT id, venue, address, label, created FROM ext_wallets WHERE user_id=? ORDER BY created", (uid,))]
    total = {"value": 0.0, "cost": 0.0, "pnl": 0.0}
    for w in wallets:
        w["venue_name"] = VENUES.get(w["venue"], w["venue"])
        res = positions(db, w["venue"], w["address"])
        data = res.get("data") or {}
        w["error"] = res.get("error")
        w["stale"] = res.get("stale")
        w["value"], w["cost"], w["pnl"] = data.get("value"), data.get("cost"), data.get("pnl")
        w["count"] = len(data.get("rows") or [])
        w["rows"] = (data.get("rows") or [])[:50]
        w["at"] = data.get("at")
        for k in total:
            total[k] += w[k] or 0
    return {"wallets": wallets, "total": {k: round(v, 2) for k, v in total.items()},
            "venues": [{"id": k, "name": v} for k, v in VENUES.items()],
            "note": "Только чтение по публичному адресу. Kalshi не поддерживается: его портфель открывается только по ключу API, а ключи бирж Контур не хранит."}


def add(db, uid, body):
    venue = str(body.get("venue") or "").strip().lower()
    address = str(body.get("address") or "").strip()
    label = str(body.get("label") or "").strip()[:60]
    if venue not in VENUES:
        raise ValueError("Выберите площадку")
    if not ADDRESS.match(address):
        raise ValueError("Адрес кошелька — 0x и 40 знаков")
    if db.execute("SELECT COUNT(*) FROM ext_wallets WHERE user_id=?", (uid,)).fetchone()[0] >= MAX_WALLETS:
        raise ValueError(f"Не больше {MAX_WALLETS} кошельков")
    address = address.lower()
    db.execute("INSERT OR IGNORE INTO ext_wallets(user_id, venue, address, label, created) VALUES(?,?,?,?,?)",
               (uid, venue, address, label, time.time()))
    return listing(db, uid)


def remove(db, uid, body):
    db.execute("DELETE FROM ext_wallets WHERE id=? AND user_id=?", (int(body.get("id") or 0), uid))
    return listing(db, uid)
