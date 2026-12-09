"""Starred traders, events and tags of a user (stored on the server)."""

import time

from . import db as store
from . import polymarket as pm


KINDS = {"trader", "event", "tag"}


def listing(db, uid):
    """1.57: in the person's own order — items never placed by hand (pos is null) first, newest first, then the
    placed ones by their place. A new star goes above the placed ones of its kind (see `toggle`)."""
    return store.rows(db.execute(
        "SELECT kind, key, label, image, created FROM watchlist WHERE user_id=? "
        "ORDER BY pos IS NOT NULL, pos, created DESC", (uid,)))


def _key(kind, key):
    key = str(key or "")
    if kind == "trader":
        return pm.address(key)
    if not pm.SLUG.fullmatch(key):
        raise ValueError("Некорректный идентификатор")
    return key


def reorder(db, uid, body):
    """1.57: the order of one kind of starred items, as the person dragged them. Keys not in the list keep their
    place after the listed ones; unknown keys are ignored."""
    kind = body.get("kind")
    if kind not in KINDS:
        raise ValueError("Неизвестный тип избранного")
    keys = body.get("keys")
    if not isinstance(keys, list) or len(keys) > 1000:
        raise ValueError("Нужен список ключей")
    order = []
    for key in keys:
        key = _key(kind, key)
        if key not in order:
            order.append(key)
    with store.tx(db):
        have = [r[0] for r in db.execute(
            "SELECT key FROM watchlist WHERE user_id=? AND kind=? ORDER BY pos IS NOT NULL, pos, created DESC", (uid, kind))]
        rest = [k for k in have if k not in order]
        placed = [k for k in order if k in have] + rest
        for i, key in enumerate(placed):
            db.execute("UPDATE watchlist SET pos=? WHERE user_id=? AND kind=? AND key=?", (float(i), uid, kind, key))
    return {"kind": kind, "keys": placed}


def toggle(db, uid, body):
    kind = body.get("kind")
    if kind not in KINDS:
        raise ValueError("Неизвестный тип избранного")
    key = _key(kind, body.get("key"))
    on = body.get("on")
    exists = db.execute("SELECT 1 FROM watchlist WHERE user_id=? AND kind=? AND key=?", (uid, kind, key)).fetchone()
    if on is None:
        on = not exists
    if on and not exists:
        # 1.57: once the kind was placed by hand, a new star goes on top of it
        top = db.execute("SELECT MIN(pos) FROM watchlist WHERE user_id=? AND kind=?", (uid, kind)).fetchone()[0]
        db.execute("INSERT INTO watchlist(user_id, kind, key, label, image, created, pos) VALUES(?,?,?,?,?,?,?)",
                   (uid, kind, key, str(body.get("label") or "")[:200], str(body.get("image") or "")[:600], time.time(),
                    None if top is None else top - 1))
    elif not on:
        db.execute("DELETE FROM watchlist WHERE user_id=? AND kind=? AND key=?", (uid, kind, key))
    return {"kind": kind, "key": key, "on": bool(on)}
