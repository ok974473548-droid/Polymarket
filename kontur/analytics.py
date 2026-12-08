"""1.51: event analytics — money flow of the last 24 hours, the crypto Fear & Greed index, a calendar of event ends.

- `flow(db, event_id)`: the event's trades of the last 24 hours (Data API v2, takers only, up to 1 000 newest) summed per
  outcome: bought and sold in dollars, net flow, number of buyers. When the page holds 1 000 trades and they do not
  reach 24 hours back, `partial` tells how many hours they cover.
- `fear_greed(db)`: alternative.me index (0–100) of the crypto market with 30 days of history; it describes crypto
  only, the page says so.
- `calendar(db, days, tag)`: open events that end in the next N days, most traded first, grouped by day (Gamma
  `end_date_min`/`end_date_max`).
"""

import time
from datetime import datetime, timedelta, timezone

from . import polymarket as pm

FNG = "https://api.alternative.me/fng/?limit=31"
DAY = 86400


def flow_of(trades, now=None):
    """Pure part: per outcome over the last 24 hours."""
    now = now or time.time()
    since = now - DAY
    by, oldest = {}, None
    for t in trades:
        ts = pm.num(t.get("timestamp"))
        if not ts:
            continue
        oldest = ts if oldest is None else min(oldest, ts)
        if ts < since:
            continue
        usd = (t.get("size") or 0) * (t.get("price") or 0)
        key = (t.get("condition_id") or "", t.get("outcome") or "")
        r = by.setdefault(key, {"condition": key[0], "outcome": key[1], "title": t.get("title") or "",
                                "bought": 0.0, "sold": 0.0, "trades": 0, "buyers": set(), "last_price": None, "last_at": 0})
        r["bought" if t.get("side") == "BUY" else "sold"] += usd
        r["trades"] += 1
        if t.get("side") == "BUY":
            r["buyers"].add(t.get("proxy_wallet"))
        if ts > r["last_at"]:
            r["last_at"], r["last_price"] = ts, t.get("price")
    rows = []
    for r in by.values():
        r["net"] = round(r["bought"] - r["sold"], 2)
        r["bought"], r["sold"] = round(r["bought"], 2), round(r["sold"], 2)
        r["buyers"] = len(r["buyers"])
        rows.append(r)
    rows.sort(key=lambda r: -(r["bought"] + r["sold"]))
    total = sum(r["bought"] + r["sold"] for r in rows)
    return {"rows": rows[:12], "total": round(total, 2), "trades": sum(r["trades"] for r in rows),
            "hours": round(min(24.0, (now - oldest) / 3600), 1) if oldest else 0.0}


def flow(db, event_id):
    event_id = "".join(ch for ch in str(event_id) if ch.isdigit())[:20]
    if not event_id:
        raise ValueError("Нужен номер события")

    def load():
        rows, cursor = [], ""
        for _ in range(2):
            page = pm.trades_page(event_id=event_id, limit=500, cursor=cursor, gap=0.05)
            rows += page["rows"]
            cursor = page["next"]
            if not cursor or (rows and pm.num(rows[-1].get("timestamp")) and pm.num(rows[-1]["timestamp"]) < time.time() - DAY):
                break
        out = flow_of(rows)
        out["partial"] = bool(cursor) and out["hours"] < 24
        out["at"] = time.time()
        return out
    return pm.cached(db, "flow:" + event_id, 120, load)


def _mood(v):
    return ("Крайний страх" if v < 25 else "Страх" if v < 45 else "Нейтрально" if v <= 55
            else "Жадность" if v <= 75 else "Крайняя жадность")


def fear_greed(db):
    def load():
        raw = pm.fetch(FNG, timeout=15)
        pts = []
        for r in (raw or {}).get("data") or []:
            try:
                pts.append({"at": int(r["timestamp"]), "value": int(r["value"])})
            except (KeyError, TypeError, ValueError):
                continue
        pts.sort(key=lambda p: p["at"])
        if not pts:
            raise pm.UpstreamError("Индекс страха и жадности недоступен")
        now = pts[-1]

        def ago(days):
            target = now["at"] - days * DAY
            older = [p for p in pts if p["at"] <= target + 3600]
            return older[-1]["value"] if older else None
        return {"value": now["value"], "mood": _mood(now["value"]), "at": now["at"],
                "day": ago(1), "week": ago(7), "month": ago(30), "history": pts,
                "source": "alternative.me", "about": "Индекс крипторынка: волатильность, объём, соцсети, доля биткоина."}
    return pm.cached(db, "fng", 3600, load)


def calendar(db, days=14, tag="", limit=150):
    days = max(1, min(int(days or 14), 60))
    now = datetime.now(timezone.utc)
    end = now + timedelta(days=days)
    params = {"closed": "false", "active": "true", "end_date_min": now.strftime("%Y-%m-%dT%H:%M:%SZ"),
              "end_date_max": end.strftime("%Y-%m-%dT%H:%M:%SZ"), "order": "volume24hr", "ascending": "false",
              "limit": 50}
    if tag:
        params["tag_slug"] = pm.slug(tag)

    def load():
        raw = []
        for offset in range(0, limit, 50):        # pages of 50: an event can carry hundreds of markets
            try:
                page = pm.fetch(pm.gamma_url("/events", {**params, "offset": offset}), gap=0.2, timeout=30)
            except pm.ResponseTooLarge:
                continue
            if not isinstance(page, list) or not page:
                break
            raw += page
        rows = []
        for item in raw:
            try:
                ev = pm.event(item, full=False)
            except (ValueError, TypeError, KeyError):
                continue
            ends = item.get("endDate")
            try:
                ts = datetime.fromisoformat(str(ends).replace("Z", "+00:00")).timestamp()
            except ValueError:
                continue
            rows.append({"slug": ev.get("slug"), "title": ev.get("title"), "image": ev.get("image") or ev.get("icon") or "",
                         "end": ts, "volume24h": ev.get("volume24h") or 0, "volume": ev.get("volume") or 0,
                         "liquidity": ev.get("liquidity") or 0,
                         "top": [{"name": c.get("label") or c.get("question"),
                                  "price": (c.get("outcomes") or [{}])[0].get("price")}
                                 for c in (ev.get("contracts") or [])[:2]]})
        rows.sort(key=lambda r: r["end"])
        return {"rows": rows, "days": days, "at": time.time()}
    return pm.cached(db, f"calendar:{days}:{tag}", 600, load)
