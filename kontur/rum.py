"""Speed as people see it (real-user monitoring, 1.38).

The page reports a few numbers from the browser's own performance timeline (static/js/rum.js):

- `inp`  — the slowest response to a tap, click or key on a page, ms (Interaction to Next Paint);
- `lcp`  — when the biggest element of the first page appeared, ms (Largest Contentful Paint);
- `cls`  — how much the layout jumped while the page was open (Cumulative Layout Shift, no unit);
- `nav`  — a move to another section inside the app: click → new page on screen, ms;
- `loaf` — a long animation frame (> 50 ms) that blocked the screen, its length in ms.

Only counts per bucket are kept: per day, page, metric and kind of device (phone or computer). No addresses,
no users, no timings of single people. p75 is read from the buckets, like the Chrome UX Report does.
"""

import json
import time

from . import jsonx
from . import db as store

EDGES_MS = (50, 100, 150, 200, 300, 400, 500, 750, 1000, 1500, 2000, 2500, 3000, 4000, 5000, 8000, 12000)
EDGES_CLS = (0.01, 0.025, 0.05, 0.1, 0.15, 0.25, 0.5, 1.0)
METRICS = {"inp": EDGES_MS, "lcp": EDGES_MS, "nav": EDGES_MS, "loaf": EDGES_MS, "cls": EDGES_CLS}
GOOD = {"inp": 200, "lcp": 2500, "nav": 300, "cls": 0.1, "loaf": 200}       # p75 targets (web.dev, the plan)
PAGES = {"home", "traders", "trader", "markets", "event", "tags", "watchlist", "search", "copy-trading", "portfolio",
         "autopilot", "api", "admin", "join", "other"}
DEVICES = {"mobile", "desktop"}
KEEP_DAYS = 30
MAX_ITEMS = 60


def _bucket(edges, v):
    for i, e in enumerate(edges):
        if v <= e:
            return i
    return len(edges)


def record(db, body):
    """Add the numbers of one page visit. Wrong or unknown items are skipped, not refused."""
    items = body.get("items") if isinstance(body, dict) else None
    device = body.get("device") if isinstance(body, dict) else None
    if not isinstance(items, list) or device not in DEVICES:
        return {"ok": True, "kept": 0}
    day = time.strftime("%Y-%m-%d", time.gmtime())
    add = {}
    for it in items[:MAX_ITEMS]:
        if not isinstance(it, dict):
            continue
        m, page, v = it.get("m"), it.get("p"), it.get("v")
        if m not in METRICS or not isinstance(v, (int, float)) or isinstance(v, bool) or not 0 <= v <= 120_000:
            continue
        page = page if page in PAGES else "other"
        key = (page, m)
        add.setdefault(key, [0] * (len(METRICS[m]) + 1))[_bucket(METRICS[m], float(v))] += 1
    if not add:
        return {"ok": True, "kept": 0}
    with store.tx(db):
        for (page, m), counts in add.items():
            row = db.execute("SELECT counts FROM rum WHERE day=? AND page=? AND metric=? AND device=?", (day, page, m, device)).fetchone()
            have = jsonx.loads(row[0]) if row else [0] * len(counts)
            if len(have) != len(counts):
                have = [0] * len(counts)
            merged = [a + b for a, b in zip(have, counts)]
            db.execute("""INSERT INTO rum(day, page, metric, device, counts, n) VALUES(?,?,?,?,?,?)
                          ON CONFLICT(day, page, metric, device) DO UPDATE SET counts=excluded.counts, n=excluded.n""",
                       (day, page, m, device, json.dumps(merged), sum(merged)))
        cut = time.strftime("%Y-%m-%d", time.gmtime(time.time() - KEEP_DAYS * 86400))
        db.execute("DELETE FROM rum WHERE day < ?", (cut,))
    return {"ok": True, "kept": sum(sum(c) for c in add.values())}


def quantile(edges, counts, q=0.75):
    """The upper edge of the bucket holding the q-th value; above the last edge — None (worse than measured)."""
    n = sum(counts)
    if not n:
        return None
    need, run = q * n, 0
    for i, c in enumerate(counts):
        run += c
        if run >= need:
            return edges[i] if i < len(edges) else None
    return None


def _window(db, days, ago=0):
    now = time.time() - ago * 86400
    lo = time.strftime("%Y-%m-%d", time.gmtime(now - days * 86400))
    hi = time.strftime("%Y-%m-%d", time.gmtime(now))
    op = "<=" if not ago else "<"
    return db.execute(f"SELECT page, metric, device, counts FROM rum WHERE day >= ? AND day {op} ?", (lo, hi))


def summary(db, days=7):
    """p75 of each metric over the last days, overall and per page, for phones and computers.

    1.48: `before` — the overall p75 of the same number of days just before, to see whether a change (the smoother
    motion of 1.48, for one) made long frames or taps better or worse."""
    acc = {}
    for page, m, device, counts in _window(db, days):
        c = jsonx.loads(counts)
        for key in ((m, device, "*"), (m, device, page)):
            have = acc.setdefault(key, [0] * len(c))
            for i, v in enumerate(c[:len(have)]):
                have[i] += v
    out = {"days": days, "good": GOOD, "overall": [], "pages": []}
    for (m, device, page), counts in sorted(acc.items()):
        edges = METRICS[m]
        p75 = quantile(edges, counts)
        row = {"metric": m, "device": device, "page": page, "n": sum(counts), "p75": p75,
               "over": p75 is None, "good": p75 is not None and p75 <= GOOD[m]}
        (out["overall"] if page == "*" else out["pages"]).append(row)
    prev = {}
    for page, m, device, counts in _window(db, days, ago=days):
        c = jsonx.loads(counts)
        have = prev.setdefault((m, device), [0] * len(c))
        for i, v in enumerate(c[:len(have)]):
            have[i] += v
    out["before"] = [{"metric": m, "device": device, "n": sum(c), "p75": quantile(METRICS[m], c),
                      "over": quantile(METRICS[m], c) is None} for (m, device), c in sorted(prev.items()) if sum(c)]
    return out
