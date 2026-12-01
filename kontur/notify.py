"""In-app notifications shown under the bell in the header."""

import time

from . import bus
from . import db as store
from . import push


def add(db, uid, kind, title, body="", link=""):
    db.execute("INSERT INTO notifications(user_id, kind, title, body, link, at) VALUES(?,?,?,?,?,?)",
               (uid, kind, title[:200], body[:500], link[:300], time.time()))
    db.execute("""DELETE FROM notifications WHERE user_id=? AND id NOT IN
                  (SELECT id FROM notifications WHERE user_id=? ORDER BY id DESC LIMIT 300)""", (uid, uid))
    bus.publish("notify", {"user_id": uid})
    push.poke(uid)


def listing(db, uid, limit=50):
    rows = store.rows(db.execute("SELECT * FROM notifications WHERE user_id=? ORDER BY id DESC LIMIT ?", (uid, limit)))
    unread = db.execute("SELECT COUNT(*) FROM notifications WHERE user_id=? AND read=0", (uid,)).fetchone()[0]
    return {"rows": rows, "unread": unread, "digest": digest(db, uid)}


def digest(db, uid):
    """1.36: «пока вас не было» — what the unread notifications are about: counts by kind since the oldest of them.
    The autopilot's result over the same time is added by the caller (it knows the autopilot)."""
    row = db.execute("SELECT MIN(at), COUNT(*) FROM notifications WHERE user_id=? AND read=0", (uid,)).fetchone()
    if not row or not row[1]:
        return None
    kinds = dict(db.execute("SELECT kind, COUNT(*) FROM notifications WHERE user_id=? AND read=0 GROUP BY kind", (uid,)).fetchall())
    return {"since": row[0], "total": row[1], "copy": kinds.get("copy", 0), "autopilot": kinds.get("autopilot", 0),
            "search": kinds.get("search", 0)}


def hide(db, uid, nid):
    """Removes one notification of the person (a swipe in the bell)."""
    db.execute("DELETE FROM notifications WHERE user_id=? AND id=?", (uid, int(nid or 0)))
    return {"ok": True}


def mark_read(db, uid):
    db.execute("UPDATE notifications SET read=1 WHERE user_id=? AND read=0", (uid,))
    return {"unread": 0}
