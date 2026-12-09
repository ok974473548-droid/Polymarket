"""Typed state that used to live in the kv table (1.38).

Before 1.38 the autopilot, the background jobs and the search kept their state as text under keys like
`ap:7:settings` or `search:crawl`. It now has tables with columns:

- `ap_state`        — one row per person with an autopilot: its account, settings, review times, the portfolio risk
                      state, the last history check;
- `ap_player_risk`  — the risk state of each player per person;
- `copy_trades.ap_trial` — whether an autopilot copy episode counts against the trial budget;
- `service_state`   — named state of background services; only the names in SERVICE may be used;
- `wallet_categories`, `wallet_category_requests` — a trader's categories (a cache) and the queue to count them.

The numbered migration 2 in db.py moves the old kv rows here once; the kv table itself is left untouched as a copy.
"""

import json
import time

from . import jsonx

AP_FIELDS = {"account_id", "settings", "policy_started", "reviewed", "review_now", "bootstrapped", "backtest",
             "backtest_req", "risk", "resume_at"}
SERVICE = {
    "scout:wanted": "автопилот открыт хотя бы раз — искать игроков",
    "scout:discovered": "когда последний раз искали новых игроков",
    "scout:rescored": "версия формулы, по которой пересчитаны профили",
    "search:crawl": "курсор обхода событий для поиска",
    "search:people": "когда последний раз индексировали трейдеров",
    "tagscan": "курсор подсчёта тегов",
    "tags": "теги с числом событий",
    "calibration": "точность цен по ставкам игроков",
    "push:vapid": "ключ пушей сайта",
}


# ---------------------------------------------------------------- autopilot

def ap(db, uid):
    row = db.execute("SELECT * FROM ap_state WHERE user_id=?", (uid,)).fetchone()
    return dict(row) if row else {}


def ap_get(db, uid, field, default=None):
    if field not in AP_FIELDS:
        raise KeyError(field)
    row = db.execute(f"SELECT {field} FROM ap_state WHERE user_id=?", (uid,)).fetchone()
    return default if not row or row[0] is None else row[0]


def ap_set(db, uid, **fields):
    bad = set(fields) - AP_FIELDS
    if bad:
        raise KeyError(", ".join(sorted(bad)))
    cols = list(fields)
    db.execute(f"""INSERT INTO ap_state(user_id, {", ".join(cols)}) VALUES(?{",?" * len(cols)})
                   ON CONFLICT(user_id) DO UPDATE SET {", ".join(f"{c}=excluded.{c}" for c in cols)}""",
               (uid, *fields.values()))


def ap_users(db):
    """People who have an autopilot account."""
    return [r[0] for r in db.execute("SELECT user_id FROM ap_state WHERE account_id IS NOT NULL ORDER BY user_id")]


def ap_accounts(db):
    return {r[0] for r in db.execute("SELECT account_id FROM ap_state WHERE account_id IS NOT NULL")}


def risk_load(db, key):
    """key: ("portfolio", uid) or ("player", uid, wallet)."""
    if key[0] == "portfolio":
        raw = ap_get(db, key[1], "risk")
    else:
        row = db.execute("SELECT state FROM ap_player_risk WHERE user_id=? AND wallet=?", (key[1], key[2])).fetchone()
        raw = row[0] if row else None
    return jsonx.loads(raw) if raw else None


def risk_save(db, key, value):
    raw = None if value is None else json.dumps(value, separators=(",", ":"), allow_nan=False)
    if key[0] == "portfolio":
        ap_set(db, key[1], risk=raw)
    elif raw is None:
        db.execute("DELETE FROM ap_player_risk WHERE user_id=? AND wallet=?", (key[1], key[2]))
    else:
        db.execute("""INSERT INTO ap_player_risk(user_id, wallet, state) VALUES(?,?,?)
                      ON CONFLICT(user_id, wallet) DO UPDATE SET state=excluded.state""", (key[1], key[2], raw))


# ---------------------------------------------------------------- services

def get(db, name, default=None):
    if name not in SERVICE:
        raise KeyError(name)
    row = db.execute("SELECT value FROM service_state WHERE name=?", (name,)).fetchone()
    return row[0] if row else default


def put(db, name, value):
    if name not in SERVICE:
        raise KeyError(name)
    db.execute("""INSERT INTO service_state(name, value, updated) VALUES(?,?,?)
                  ON CONFLICT(name) DO UPDATE SET value=excluded.value, updated=excluded.updated""", (name, str(value), time.time()))


def put_new(db, name, value):
    """Set only when not set yet (two processes making a key at once keep the first)."""
    if name not in SERVICE:
        raise KeyError(name)
    db.execute("INSERT OR IGNORE INTO service_state(name, value, updated) VALUES(?,?,?)", (name, str(value), time.time()))


def get_json(db, name, default=None):
    raw = get(db, name)
    try:
        return jsonx.loads(raw) if raw else default
    except ValueError:
        return default


# ---------------------------------------------------------------- migration from kv (numbered step 2)

LEGACY_FILLED = 1_000_000      # «bootstrapped» held a time instead of a roster size before: the roster was filled


def from_kv(db):
    """Move every known kv key into its table. Returns {"moved": n, "skipped": [keys]}; kv is not changed."""
    users = {r[0] for r in db.execute("SELECT id FROM users")}
    trades = {r[0] for r in db.execute("SELECT id FROM copy_trades")}
    moved, skipped = 0, []
    for key, value in db.execute("SELECT key, value FROM kv ORDER BY key").fetchall():
        parts = key.split(":")
        try:
            if parts[0] == "ap" and len(parts) >= 3 and parts[1].isdigit():
                uid = int(parts[1])
                if uid not in users:
                    skipped.append(key)
                    continue
                rest = parts[2:]
                if rest == ["settings"]:
                    ap_set(db, uid, settings=value or "{}")
                elif rest == ["account"] and str(value).isdigit():
                    ap_set(db, uid, account_id=int(value))
                elif rest[0] in ("policy_started", "reviewed") and len(rest) == 1:
                    ap_set(db, uid, **{rest[0]: float(value) if value else None})
                elif rest == ["review_now"]:
                    ap_set(db, uid, review_now=int(value == "1"))
                elif rest == ["backtest_req"]:
                    ap_set(db, uid, backtest_req=int(value == "1"))
                elif rest == ["backtest"]:
                    ap_set(db, uid, backtest=value or None)
                elif rest == ["bootstrapped"]:
                    ap_set(db, uid, bootstrapped=int(value) if value.isdigit() else (LEGACY_FILLED if value else None))
                elif rest == ["risk", "portfolio"]:
                    ap_set(db, uid, risk=value or None)
                elif rest[:2] == ["risk", "player"] and len(rest) == 3:
                    if value:
                        db.execute("INSERT OR REPLACE INTO ap_player_risk(user_id, wallet, state) VALUES(?,?,?)", (uid, rest[2], value))
                elif rest[0] == "trial" and len(rest) == 2 and rest[1].isdigit():
                    if int(rest[1]) in trades:
                        db.execute("UPDATE copy_trades SET ap_trial=? WHERE id=?", (int(value == "1"), int(rest[1])))
                else:
                    skipped.append(key)
                    continue
            elif key in SERVICE:
                db.execute("INSERT OR REPLACE INTO service_state(name, value, updated) VALUES(?,?,?)", (key, value, time.time()))
            elif key.startswith("cats:"):
                detail = jsonx.loads(value) if value else {}
                db.execute("INSERT OR REPLACE INTO wallet_categories(wallet, detail, at) VALUES(?,?,?)",
                           (key[5:], value, float(detail.get("_at") or 0)))
            elif key.startswith("catreq:"):
                db.execute("INSERT OR IGNORE INTO wallet_category_requests(wallet, at) VALUES(?,?)", (key[7:], time.time()))
            else:
                skipped.append(key)
                continue
            moved += 1
        except (ValueError, TypeError):
            skipped.append(key)
    return {"moved": moved, "skipped": skipped}
