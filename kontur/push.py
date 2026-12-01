"""Web push to the phone (1.36): «пришла копия» even when the site is closed.

Pushes carry no payload: the push service only wakes the service worker, which then asks the site for the newest
notification (`/api/push/latest`) with the person's own cookie. So nothing has to be encrypted for the browser
(RFC 8291 needs ECDH + HKDF + AES-GCM, and the standard library has no AES), and the push service never sees the
text. The site still has to prove it is the one the browser subscribed to: a VAPID token (RFC 8292) signed with
ES256. The P-256 signature is computed here in plain Python (no third-party packages); it signs at most one
token per push service every few hours, so speed and constant time do not matter.

Pushes are sent from one background thread: a burst of notifications for a person becomes one push (the phone
shows the newest one and how many more there are). Endpoints are only accepted from known push services, so a
subscription cannot make the server send requests to an arbitrary address.
"""

import base64
import hashlib
import json
import logging
import queue
import secrets
import threading
import time
from urllib.parse import urlsplit

from . import db as store
from . import net

LOG = logging.getLogger("kontur.push")

# ---------------------------------------------------------------- P-256 (secp256r1), ECDSA with SHA-256
P = 0xffffffff00000001000000000000000000000000ffffffffffffffffffffffff
A = P - 3
B = 0x5ac635d8aa3a93e7b3ebbd55769886bc651d06b0cc53b0f63bce3c3e27d2604b
N = 0xffffffff00000000ffffffffffffffffbce6faada7179e84f3b9cac2fc632551
G = (0x6b17d1f2e12c4247f8bce6e563a440f277037d812deb33a0f4a13945d898c296,
     0x4fe342e2fe1a7f9b8ee7eb4a7c0f9e162bce33576b315ececbb6406837bf51f5)


def _add(p, q):
    if p is None:
        return q
    if q is None:
        return p
    if p[0] == q[0]:
        if (p[1] + q[1]) % P == 0:
            return None
        lam = (3 * p[0] * p[0] + A) * pow(2 * p[1], -1, P) % P
    else:
        lam = (q[1] - p[1]) * pow(q[0] - p[0], -1, P) % P
    x = (lam * lam - p[0] - q[0]) % P
    return x, (lam * (p[0] - x) - p[1]) % P


def _mul(k, pt=G):
    out = None
    while k:
        if k & 1:
            out = _add(out, pt)
        pt = _add(pt, pt)
        k >>= 1
    return out


def on_curve(pt):
    return pt is not None and (pt[1] * pt[1] - (pt[0] ** 3 + A * pt[0] + B)) % P == 0


def sign(d, msg):
    """Raw r||s (64 bytes) ECDSA P-256 signature of msg, as JWS ES256 wants it."""
    z = int.from_bytes(hashlib.sha256(msg).digest(), "big")
    while True:
        k = secrets.randbelow(N - 1) + 1
        r = _mul(k)[0] % N
        s = pow(k, -1, N) * (z + r * d) % N
        if r and s:
            return r.to_bytes(32, "big") + s.to_bytes(32, "big")


def verify(pub, msg, sig):
    """Checks an r||s signature against a public point (for the tests)."""
    r, s = int.from_bytes(sig[:32], "big"), int.from_bytes(sig[32:], "big")
    if not (0 < r < N and 0 < s < N):
        return False
    z = int.from_bytes(hashlib.sha256(msg).digest(), "big")
    w = pow(s, -1, N)
    pt = _add(_mul(z * w % N), _mul(r * w % N, pub))
    return pt is not None and pt[0] % N == r


def b64(raw):
    return base64.urlsafe_b64encode(raw).rstrip(b"=").decode()


def point_bytes(pt):
    return b"\x04" + pt[0].to_bytes(32, "big") + pt[1].to_bytes(32, "big")


# ---------------------------------------------------------------- keys, subscriptions
KEY = "push:vapid"
_keys = {}
PUSH_HOSTS = ("fcm.googleapis.com", "push.services.mozilla.com", "push.apple.com", "notify.windows.com")


def keys(db):
    """(private scalar, public point) of the site, made once and kept in kv; every process uses the same pair."""
    if "d" not in _keys:
        db.execute("INSERT OR IGNORE INTO kv VALUES(?,?)", (KEY, f"{secrets.randbelow(N - 1) + 1:064x}"))
        d = int(store.kv_get(db, KEY), 16)
        _keys.update(d=d, pub=_mul(d))
    return _keys["d"], _keys["pub"]


def public_key(db):
    return b64(point_bytes(keys(db)[1]))


def push_host_ok(endpoint):
    u = urlsplit(str(endpoint or ""))
    host = (u.hostname or "").lower()
    return u.scheme == "https" and any(host == h or host.endswith("." + h) for h in PUSH_HOSTS)


def subscribe(db, uid, endpoint, origin=""):
    if not push_host_ok(endpoint) or len(endpoint) > 1000:
        raise ValueError("Этот адрес не похож на службу пуш-уведомлений браузера")
    # the VAPID «sub» is how a push service can reach the site's owner: the site's own https address
    origin = origin if str(origin).startswith("https://") else "https://polycontur.up.railway.app"
    db.execute("""INSERT INTO push_subs(user_id, endpoint, origin, created, fails) VALUES(?,?,?,?,0)
                  ON CONFLICT(endpoint) DO UPDATE SET user_id=excluded.user_id, origin=excluded.origin, fails=0""",
               (uid, endpoint, origin[:200], time.time()))
    return {"ok": True}


def unsubscribe(db, uid, endpoint):
    db.execute("DELETE FROM push_subs WHERE user_id=? AND endpoint=?", (uid, str(endpoint or "")))
    return {"ok": True}


def latest(db, uid):
    """What the woken service worker shows: the newest unread notification and how many more there are."""
    row = store.one(db.execute("SELECT title, body, link, at FROM notifications WHERE user_id=? AND read=0 ORDER BY id DESC LIMIT 1", (uid,)))
    unread = db.execute("SELECT COUNT(*) FROM notifications WHERE user_id=? AND read=0", (uid,)).fetchone()[0]
    return {"note": row, "unread": unread}


# ---------------------------------------------------------------- sending
_tokens = {}            # (push service origin, contact) -> (token, valid until)


def vapid_header(db, endpoint, contact, now=None):
    now = now or time.time()
    u = urlsplit(endpoint)
    aud = f"{u.scheme}://{u.netloc}"
    hit = _tokens.get((aud, contact))
    if not hit or hit[1] < now + 600:
        d, pub = keys(db)
        exp = int(now) + 12 * 3600
        head = b64(json.dumps({"typ": "JWT", "alg": "ES256"}, separators=(",", ":")).encode())
        claims = b64(json.dumps({"aud": aud, "exp": exp, "sub": contact}, separators=(",", ":")).encode())
        token = f"{head}.{claims}.{b64(sign(d, f'{head}.{claims}'.encode()))}"
        hit = _tokens[(aud, contact)] = (token, exp)
    return f"vapid t={hit[0]}, k={public_key(db)}"


def deliver(db, uid, send=None):
    """One push to every phone/browser of the person; dead subscriptions (404/410, or 5 failures) are dropped."""
    send = send or net.request
    sent = 0
    for sid, endpoint, origin in db.execute("SELECT id, endpoint, origin FROM push_subs WHERE user_id=?", (uid,)).fetchall():
        try:
            status, _, _ = send("POST", endpoint, body=b"", timeout=10,
                                headers={"TTL": "86400", "Urgency": "normal", "Authorization": vapid_header(db, endpoint, origin)})
        except OSError as exc:
            LOG.info("push %s: %s", urlsplit(endpoint).hostname, exc)
            status = 0
        if status in (404, 410):
            db.execute("DELETE FROM push_subs WHERE id=?", (sid,))
        elif 200 <= status < 300:
            sent += 1
            db.execute("UPDATE push_subs SET fails=0 WHERE id=?", (sid,))
        else:
            db.execute("UPDATE push_subs SET fails=fails+1 WHERE id=?", (sid,))
            db.execute("DELETE FROM push_subs WHERE id=? AND fails>=5", (sid,))
    return sent


_q = None
GATHER = 2.0            # wait this long for more notifications of the same moment
GAP = 15.0              # and send at most one push per person this often


def poke(uid):
    """A notification was added for uid (called by notify.add); cheap and never blocks."""
    if _q is not None and uid:
        try:
            _q.put_nowait(uid)
        except queue.Full:
            pass


def start(path):
    global _q
    if _q is not None:
        return
    _q = queue.Queue(maxsize=2000)
    threading.Thread(target=_run, args=(path,), name="kontur-push", daemon=True).start()


def _run(path):
    db = store.connect(path)
    pending, last = {}, {}
    while True:
        try:
            uid = _q.get(timeout=1)
            pending.setdefault(uid, time.time())
        except queue.Empty:
            pass
        now = time.time()
        for uid, t0 in list(pending.items()):
            if now - t0 < GATHER or now - last.get(uid, 0) < GAP:
                continue
            pending.pop(uid)
            last[uid] = now
            try:
                if db.execute("SELECT 1 FROM push_subs WHERE user_id=? LIMIT 1", (uid,)).fetchone():
                    deliver(db, uid)
            except Exception:  # noqa: BLE001 - the push thread must keep running
                LOG.exception("push to %s failed", uid)
