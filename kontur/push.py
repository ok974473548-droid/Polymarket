"""Web push to the phone (1.36): «пришла копия» even when the site is closed.

Pushes carry no payload: the push service only wakes the service worker, which then asks the site for the newest
notification (`/api/push/latest`) with the person's own cookie. So nothing has to be encrypted for the browser
(RFC 8291 needs ECDH + HKDF + AES-GCM, and the standard library has no AES), and the push service never sees the
text. The site still has to prove it is the one the browser subscribed to: a VAPID token (RFC 8292) signed with
ES256. Since 1.54 the P-256 signature comes from the `cryptography` package (OpenSSL); it signs at most one token
per push service every few hours.

Pushes are sent from one background thread: a burst of notifications for a person becomes one push (the phone
shows the newest one and how many more there are). Endpoints are only accepted from known push services, so a
subscription cannot make the server send requests to an arbitrary address.
"""

import base64
import json
import logging
import queue
import secrets
import threading
import time
from urllib.parse import urlsplit

from cryptography.exceptions import InvalidSignature
from cryptography.hazmat.primitives import hashes
from cryptography.hazmat.primitives.asymmetric import ec
from cryptography.hazmat.primitives.asymmetric.utils import decode_dss_signature, encode_dss_signature

from . import db as store
from . import state as svc
from . import net

LOG = logging.getLogger("kontur.push")

# ---------------------------------------------------------------- P-256 (secp256r1), ECDSA with SHA-256
# 1.54: the curve arithmetic is `cryptography` (OpenSSL, constant time) instead of the plain-Python code of 1.36.
# The site's key is still stored as the hex private scalar in kv, so keys made by older versions keep working.
N = 0xffffffff00000000ffffffffffffffffbce6faada7179e84f3b9cac2fc632551
CURVE = ec.SECP256R1()


def private_key(d):
    return ec.derive_private_key(int(d), CURVE)


def public_point(d):
    """(x, y) of the public key that belongs to the private scalar d."""
    nums = private_key(d).public_key().public_numbers()
    return nums.x, nums.y


def _public_key(pt):
    return ec.EllipticCurvePublicNumbers(int(pt[0]), int(pt[1]), CURVE).public_key()


def on_curve(pt):
    if pt is None:
        return False
    try:
        _public_key(pt)
    except (ValueError, TypeError):
        return False
    return True


def sign(d, msg):
    """Raw r||s (64 bytes) ECDSA P-256 signature of msg, as JWS ES256 wants it."""
    r, s = decode_dss_signature(private_key(d).sign(msg, ec.ECDSA(hashes.SHA256())))
    return r.to_bytes(32, "big") + s.to_bytes(32, "big")


def verify_der(pub, msg, sig):
    """Checks a DER signature (what WebAuthn sends) against a public point."""
    try:
        _public_key(pub).verify(sig, msg, ec.ECDSA(hashes.SHA256()))
    except (InvalidSignature, ValueError, TypeError):
        return False
    return True


def verify(pub, msg, sig):
    """Checks a raw r||s signature (JWS ES256) against a public point."""
    if len(sig) != 64:
        return False
    r, s = int.from_bytes(sig[:32], "big"), int.from_bytes(sig[32:], "big")
    if not (0 < r < N and 0 < s < N):
        return False
    return verify_der(pub, msg, encode_dss_signature(r, s))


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
        svc.put_new(db, KEY, f"{secrets.randbelow(N - 1) + 1:064x}")
        d = int(svc.get(db, KEY), 16)
        _keys.update(d=d, pub=public_point(d))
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
