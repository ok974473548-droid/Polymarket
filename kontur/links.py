"""1.51: linked wallets — who trades together with a wallet.

Signals, strongest first:
- counterparty: another wallet is on the other side of this wallet's own fills again and again (one transaction hash),
  the usual trace of moving money or volume between one's own wallets;
- same bet: another wallet buys or sells the same outcome within WINDOW seconds of this wallet, in several markets;
- common funding (only with KONTUR_ETHERSCAN_KEY): both wallets got USDC on Polygon from the same address that is
  not an exchange or a bridge (an address funding more than HUB_FANOUT of the checked wallets counts as a hub).

Everything comes from public data at request time: the wallet's last trades (Data API v2), the last trades of the
markets it traded most, and, with a key, the USDC transfers into the wallets. Nothing is stored except the cache.
"""

import os
import time

from . import polymarket as pm

WINDOW = 600            # seconds between two trades of one outcome that count as "together"
MARKETS = 10            # the wallet's markets (by its money in them) whose trades are checked
OWN_TRADES = 300
TTL = 1800
HUB_FANOUT = 3
USDC = ("0x2791bca1f2de4661ed88a30c99a7a9449aa84174", "0x3c499c542cef5e3811e1192ce70d8cc03d5c3359")
ETHERSCAN = "https://api.etherscan.io/v2/api"


def _own_trades(wallet):
    rows, cursor = [], ""
    while len(rows) < OWN_TRADES:
        page = pm.trades_page(user=wallet, limit=100, cursor=cursor, taker_only=False, gap=0.05)
        rows += page["rows"]
        cursor = page["next"]
        if not cursor:
            break
    return rows


CROWD = 30              # a market with more traders than this counts less: on a busy market everyone trades "together"


def score(weight, same, counter, funded):
    """One number to sort by: shared quiet markets weigh most, a common funder is decisive.

    weight: shared markets, each counted as min(1, CROWD / its traders)."""
    return round(weight * 4 + min(same, 20) * 0.25 + min(counter, 20) * 0.5 + (10 if funded else 0), 1)


def level(weight, counter, funded, fills):
    """How sure the link is. A counterparty counts only as a share of the wallet's fills: a market maker is on the
    other side of everyone now and then, a second wallet of the same person — of a large part of them."""
    share = counter / fills if fills else 0
    if funded or (counter >= 3 and share >= 0.15) or weight >= 3:
        return "strong"
    if weight >= 1.5 or (counter >= 2 and share >= 0.05):
        return "medium"
    return "weak"


def match(wallet, mine, market_rows, window=WINDOW):
    """Pure part: from the wallet's trades and the trades of its markets, the other wallets that traded with it.

    mine: the wallet's trades; market_rows: {condition: [trades of that market]}. Returns {wallet: stats}."""
    wallet = wallet.lower()
    my_tx = {r.get("transaction_hash") for r in mine if r.get("transaction_hash")}
    by_outcome = {}
    for r in mine:
        if r.get("timestamp"):
            by_outcome.setdefault((r.get("token_id"), r.get("side")), []).append(int(r["timestamp"]))
    out = {}
    for cond, rows in market_rows.items():
        crowd = len({(r.get("proxy_wallet") or "").lower() for r in rows})
        for r in rows:
            other = (r.get("proxy_wallet") or "").lower()
            if not other or other == wallet:
                continue
            ts = int(r.get("timestamp") or 0)
            rec = None
            if r.get("transaction_hash") in my_tx:
                rec = out.setdefault(other, _blank(r))
                rec["counter"] += 1
                rec["markets"].add(cond)
            near = [abs(ts - t) for t in by_outcome.get((r.get("token_id"), r.get("side")), [])]
            if near and min(near) <= window:
                rec = rec or out.setdefault(other, _blank(r))
                rec["same"] += 1
                rec["markets"].add(cond)
                rec["closest"] = min(rec["closest"], min(near))
                rec["usd"] += (r.get("size") or 0) * (r.get("price") or 0)
            if rec and cond not in rec["titles"]:
                rec["titles"][cond] = r.get("title") or ""
                rec["weight"] += min(1.0, CROWD / max(crowd, 1))
    return out


def _blank(r):
    return {"name": r.get("name") or r.get("pseudonym") or "", "image": r.get("profile_image") or "",
            "same": 0, "counter": 0, "markets": set(), "closest": 10 ** 9, "usd": 0.0, "titles": {},
            "weight": 0.0}


# ---------------------------------------------------------------- funding (optional)

def etherscan_key():
    return os.environ.get("KONTUR_ETHERSCAN_KEY", "").strip()


def funders(wallet, key, limit=200):
    """Addresses that sent USDC to the wallet on Polygon: {address: dollars}."""
    out = {}
    for token in USDC:
        url = (f"{ETHERSCAN}?chainid=137&module=account&action=tokentx&contractaddress={token}&address={wallet}"
               f"&page=1&offset={limit}&sort=asc&apikey={key}")
        try:
            raw = pm.fetch(url, gap=0.25)
        except (pm.UpstreamError, LookupError):
            continue
        result = raw.get("result") if isinstance(raw, dict) else None
        for t in result if isinstance(result, list) else []:
            if (t.get("to") or "").lower() != wallet:
                continue
            src = (t.get("from") or "").lower()
            try:
                usd = int(t.get("value") or 0) / 10 ** int(t.get("tokenDecimal") or 6)
            except ValueError:
                continue
            out[src] = out.get(src, 0) + usd
    return out


def common_funders(wallet, others, key):
    """{other: [shared funder addresses]} without hubs (an address that funded many of the checked wallets)."""
    mine = funders(wallet, key)
    theirs = {o: funders(o, key) for o in others}
    seen = {}
    for src in [*mine, *(s for f in theirs.values() for s in f)]:
        seen[src] = seen.get(src, 0) + 1
    hubs = {s for s, n in seen.items() if n > HUB_FANOUT} | {"0x0000000000000000000000000000000000000000"}
    shared = {o: sorted(set(mine) & set(f) - hubs) for o, f in theirs.items()}
    return {o: s for o, s in shared.items() if s}, sorted(((s, round(v, 2)) for s, v in mine.items() if s not in hubs),
                                                         key=lambda x: -x[1])[:8]


# ---------------------------------------------------------------- the view

def linked(db, wallet):
    wallet = pm.address(wallet).lower()

    def load():
        mine = _own_trades(wallet)
        money = {}
        for r in mine:
            money[r.get("condition_id")] = money.get(r.get("condition_id"), 0) + (r.get("size") or 0) * (r.get("price") or 0)
        conds = [c for c, _ in sorted(money.items(), key=lambda x: -x[1]) if c][:MARKETS]
        market_rows = {}
        for c in conds:
            try:
                market_rows[c] = pm.trades_page(cond=c, limit=1000, taker_only=False, gap=0.05)["rows"]
            except (pm.UpstreamError, LookupError, ValueError):
                continue
        found = match(wallet, mine, market_rows)
        rows = sorted(found.items(), key=lambda kv: -score(kv[1]["weight"], kv[1]["same"], kv[1]["counter"], False))[:25]
        key = etherscan_key()
        shared, my_funders = ({}, [])
        if key and rows:
            shared, my_funders = common_funders(wallet, [w for w, _ in rows[:10]], key)
        out = []
        for w, r in rows:
            n = len(r["markets"])
            if n < 2 and r["counter"] < 3 and w not in shared:
                continue                      # one shared market is a coincidence on a busy market
            out.append({"wallet": w, "name": r["name"], "image": r["image"], "markets": n, "same": r["same"],
                        "counter": r["counter"], "closest": None if r["closest"] >= 10 ** 9 else r["closest"],
                        "usd": round(r["usd"], 2), "titles": list(r["titles"].values())[:4],
                        "funder": shared.get(w, []), "weight": round(r["weight"], 2),
                        "level": level(r["weight"], r["counter"], w in shared, len(mine)),
                        "score": score(r["weight"], r["same"], r["counter"], w in shared)})
        out.sort(key=lambda x: -x["score"])
        return {"wallet": wallet, "rows": out, "checked": len(market_rows), "trades": len(mine), "window": WINDOW,
                "funding": bool(key), "funders": [{"address": a, "usd": v} for a, v in my_funders], "at": time.time()}
    return pm.cached(db, "links:" + wallet, TTL, load)

