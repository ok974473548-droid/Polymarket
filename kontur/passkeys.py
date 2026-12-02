"""Sign-in with a passkey (WebAuthn, 1.41, wave 4, П25).

A person who is signed in adds a passkey: the phone or computer makes a key pair, keeps the private half (unlocked
by a fingerprint, face or PIN) and gives us the public half. Later the sign-in page asks the device to sign a fresh
random challenge; a valid signature by a stored key opens a session. The password keeps working.

Only the standard library: CBOR is read by a small decoder here, the ES256 signature (ECDSA on P-256, the only
algorithm we ask for) is checked with the same curve code that signs web pushes (push.py). We ask for no attestation
(«none»): we do not need to know which device made the key, only that the same key signs again.

Checked on every ceremony: the challenge is ours, fresh (5 minutes) and used once; the origin is this site; the
relying-party id hash in the authenticator data is this site's host; the «user present» flag is set; the signature
counter, when the device keeps one, only grows (a cloned key would repeat or go back).
"""

import base64
import hashlib
import hmac
import json
import secrets
import struct
import time
from urllib.parse import urlsplit

from . import auth
from . import db as store
from . import push

CHALLENGE_TTL = 300
ALG_ES256 = -7
MAX_KEYS = 10


def b64u(raw):
    return base64.urlsafe_b64encode(raw).rstrip(b"=").decode()


def unb64u(text):
    text = str(text or "")
    return base64.urlsafe_b64decode(text + "=" * (-len(text) % 4))


# ---------------------------------------------------------------- CBOR (RFC 8949), the part WebAuthn uses

def cbor_decode(data, i=0):
    """(value, next index). Major types 0–5 and simple values; enough for attestation objects and COSE keys."""
    head = data[i]
    major, info = head >> 5, head & 31
    i += 1
    if info < 24:
        arg = info
    elif info in (24, 25, 26, 27):
        size = 1 << (info - 24)
        arg = int.from_bytes(data[i:i + size], "big")
        i += size
    else:
        raise ValueError("CBOR: неподдерживаемая длина")
    if major == 0:
        return arg, i
    if major == 1:
        return -1 - arg, i
    if major in (2, 3):
        raw = bytes(data[i:i + arg])
        return (raw if major == 2 else raw.decode()), i + arg
    if major == 4:
        out = []
        for _ in range(arg):
            v, i = cbor_decode(data, i)
            out.append(v)
        return out, i
    if major == 5:
        out = {}
        for _ in range(arg):
            k, i = cbor_decode(data, i)
            v, i = cbor_decode(data, i)
            out[k] = v
        return out, i
    if major == 7:
        return {20: False, 21: True, 22: None}.get(info), i
    raise ValueError("CBOR: неподдерживаемый тип")


def parse_auth_data(raw):
    """rpIdHash, flags, signCount and, when present, the credential id and its COSE public key."""
    if len(raw) < 37:
        raise ValueError("Ключ прислал слишком короткие данные")
    out = {"rp_hash": raw[:32], "flags": raw[32], "count": struct.unpack(">I", raw[33:37])[0]}
    if raw[32] & 0x40:                       # attested credential data follows
        cred_len = struct.unpack(">H", raw[53:55])[0]
        out["cred_id"] = raw[55:55 + cred_len]
        out["key"], _ = cbor_decode(raw, 55 + cred_len)
    return out


def der_to_raw(sig):
    """ECDSA signature: DER SEQUENCE{r, s} -> r||s, 32 bytes each."""
    if len(sig) < 8 or sig[0] != 0x30:
        raise ValueError("Подпись не в формате DER")
    i = 2
    out = b""
    for _ in range(2):
        if sig[i] != 0x02:
            raise ValueError("Подпись не в формате DER")
        n = sig[i + 1]
        v = int.from_bytes(sig[i + 2:i + 2 + n], "big")
        out += v.to_bytes(32, "big")
        i += 2 + n
    return out


# ---------------------------------------------------------------- the site

def site(headers):
    """(rp id, origin) of the request: the host without port, and the origin the browser reports."""
    host = (headers.get("X-Forwarded-Host") or headers.get("Host") or "").split(",")[0].strip()
    rp_id = host.split(":")[0]
    origin = headers.get("Origin") or ""
    if not origin:
        proto = "https" if (headers.get("X-Forwarded-Proto") or "").startswith("https") else "http"
        origin = f"{proto}://{host}"
    return rp_id, origin


def _challenge(db, purpose, uid=None):
    raw = secrets.token_bytes(32)
    db.execute("DELETE FROM passkey_challenges WHERE expires < ?", (time.time(),))
    db.execute("INSERT INTO passkey_challenges(challenge, purpose, user_id, expires) VALUES(?,?,?,?)",
               (b64u(raw), purpose, uid, time.time() + CHALLENGE_TTL))
    return b64u(raw)


def _take_challenge(db, value, purpose, uid=None):
    row = db.execute("SELECT user_id, expires FROM passkey_challenges WHERE challenge=? AND purpose=?", (value, purpose)).fetchone()
    db.execute("DELETE FROM passkey_challenges WHERE challenge=?", (value,))       # used once, whatever happens next
    if not row or row[1] < time.time() or (uid is not None and row[0] != uid):
        raise PermissionError("Запрос ключа устарел — попробуйте ещё раз")


def app_origins(env=None):
    """1.45.2: inside the Android app the device signs for the app, not for the page: clientDataJSON.origin is
    «android:apk-key-hash:<base64url of the SHA-256 of the signing certificate>». The app is ours when that certificate
    is one of those named in assetlinks.json (the same list)."""
    import os
    raw = (env if env is not None else os.environ).get("KONTUR_ANDROID_CERTS") or ANDROID_CERTS
    return {"android:apk-key-hash:" + b64u(bytes.fromhex(c.replace(":", "").strip())) for c in raw.split(",") if c.strip()}


def _origin_ok(got, origin, rp_id):
    if hmac.compare_digest(got, origin) or got in app_origins():
        return True
    # behind a proxy the scheme or the port of the request can differ from what the browser saw: the host decides
    parts = urlsplit(got)
    return parts.scheme == "https" and parts.hostname == rp_id


def _client_data(raw, kind, db, purpose, origin, uid=None, rp_id=""):
    data = json.loads(raw)
    if data.get("type") != kind:
        raise PermissionError("Ключ ответил не на тот запрос")
    if not _origin_ok(str(data.get("origin") or ""), origin, rp_id):
        raise PermissionError("Ключ создан для другого сайта")
    _take_challenge(db, str(data.get("challenge") or ""), purpose, uid)
    return data


def register_options(db, user, headers):
    rp_id, _ = site(headers)
    existing = [r[0] for r in db.execute("SELECT cred_id FROM passkeys WHERE user_id=?", (user["id"],))]
    return {"challenge": _challenge(db, "register", user["id"]), "rp": {"id": rp_id, "name": "Nebula"},
            "user": {"id": b64u(str(user["id"]).encode()), "name": user["username"], "displayName": user["username"]},
            "pubKeyCredParams": [{"type": "public-key", "alg": ALG_ES256}], "timeout": CHALLENGE_TTL * 1000,
            "attestation": "none", "authenticatorSelection": {"residentKey": "required", "userVerification": "preferred"},
            "excludeCredentials": [{"type": "public-key", "id": c} for c in existing]}


def register(db, user, body, headers):
    rp_id, origin = site(headers)
    client_raw = unb64u(body.get("clientDataJSON"))
    _client_data(client_raw, "webauthn.create", db, "register", origin, user["id"], rp_id)
    att, _ = cbor_decode(unb64u(body.get("attestationObject")))
    ad = parse_auth_data(att.get("authData") or b"")
    if not hmac.compare_digest(ad["rp_hash"], hashlib.sha256(rp_id.encode()).digest()):
        raise PermissionError("Ключ создан для другого сайта")
    if not ad["flags"] & 0x01:
        raise PermissionError("Ключ не подтвердил присутствие человека")
    key = ad.get("key") or {}
    if key.get(3) != ALG_ES256 or key.get(1) != 2 or key.get(-1) != 1:
        raise ValueError("Этот ключ использует неподдерживаемый алгоритм")
    pub = (int.from_bytes(key[-2], "big"), int.from_bytes(key[-3], "big"))
    if not push.on_curve(pub):
        raise ValueError("Открытый ключ повреждён")
    if db.execute("SELECT COUNT(*) FROM passkeys WHERE user_id=?", (user["id"],)).fetchone()[0] >= MAX_KEYS:
        raise ValueError(f"Не больше {MAX_KEYS} ключей на человека")
    name = str(body.get("name") or "").strip()[:60] or "Ключ доступа"
    db.execute("""INSERT INTO passkeys(cred_id, user_id, x, y, sign_count, name, created) VALUES(?,?,?,?,?,?,?)""",
               (b64u(ad["cred_id"]), user["id"], key[-2].hex(), key[-3].hex(), ad["count"], name, time.time()))
    return {"ok": True, "keys": listing(db, user["id"])}


def login_options(db, headers):
    rp_id, _ = site(headers)
    return {"challenge": _challenge(db, "login"), "rpId": rp_id, "timeout": CHALLENGE_TTL * 1000,
            "userVerification": "preferred", "allowCredentials": []}


def login(db, body, headers):
    """Returns a new session token for the owner of the key that signed."""
    rp_id, origin = site(headers)
    row = db.execute("""SELECT p.cred_id, p.user_id, p.x, p.y, p.sign_count, u.blocked FROM passkeys p JOIN users u ON u.id=p.user_id
                        WHERE p.cred_id=?""", (str(body.get("id") or ""),)).fetchone()
    client_raw = unb64u(body.get("clientDataJSON"))
    _client_data(client_raw, "webauthn.get", db, "login", origin, rp_id=rp_id)
    if not row:
        raise PermissionError("Такой ключ здесь не зарегистрирован")
    if row["blocked"]:
        raise PermissionError("Учётная запись заблокирована администратором")
    auth_raw = unb64u(body.get("authenticatorData"))
    ad = parse_auth_data(auth_raw)
    if not hmac.compare_digest(ad["rp_hash"], hashlib.sha256(rp_id.encode()).digest()):
        raise PermissionError("Ключ создан для другого сайта")
    if not ad["flags"] & 0x01:
        raise PermissionError("Ключ не подтвердил присутствие человека")
    pub = (int(row["x"], 16), int(row["y"], 16))
    signed = auth_raw + hashlib.sha256(client_raw).digest()
    if not push.verify(pub, signed, der_to_raw(unb64u(body.get("signature")))):
        raise PermissionError("Подпись ключа не сходится")
    if (ad["count"] or row["sign_count"]) and ad["count"] <= row["sign_count"]:
        raise PermissionError("Счётчик ключа не вырос — возможно, ключ скопирован")
    db.execute("UPDATE passkeys SET sign_count=?, used=? WHERE cred_id=?", (ad["count"], time.time(), row["cred_id"]))
    return auth.start_session(db, row["user_id"])


# 1.43: the Android app (a WebView) may use this site's passkeys only when the site names the app and its signing
# certificate here. The fingerprint is public (it is printed by `keytool -list`); KONTUR_ANDROID_CERTS replaces the default
# with a comma-separated list, e.g. when the app is signed with a release key.
ANDROID_PACKAGE = "com.kontur.market"
# 2.5 (1.48.2): the release key of the native app first, the debug key of the test builds second
ANDROID_CERTS = ("26:70:B7:47:8B:FA:C8:11:7C:48:40:EE:59:DD:51:4B:57:40:74:A8:CB:C8:47:64:DB:DE:B8:5E:21:1A:11:3E,"
                 "6E:75:0E:D1:DD:B9:AA:E7:26:A7:85:71:F3:95:09:94:D4:30:DC:63:C1:73:3C:65:FC:B2:24:1A:CA:99:1D:EF")


def asset_links(env=None):
    """/.well-known/assetlinks.json: lets the app sign in with this site's passkeys (and open its links)."""
    import os
    raw = (env if env is not None else os.environ).get("KONTUR_ANDROID_CERTS") or ANDROID_CERTS
    certs = [c.strip().upper() for c in raw.split(",") if c.strip()]
    return [{"relation": ["delegate_permission/common.handle_all_urls", "delegate_permission/common.get_login_creds"],
             "target": {"namespace": "android_app", "package_name": ANDROID_PACKAGE, "sha256_cert_fingerprints": certs}}]


def listing(db, uid):
    return store.rows(db.execute("SELECT cred_id AS id, name, created, used FROM passkeys WHERE user_id=? ORDER BY created", (uid,)))


def remove(db, uid, cred_id):
    db.execute("DELETE FROM passkeys WHERE user_id=? AND cred_id=?", (uid, str(cred_id or "")))
    return {"ok": True, "keys": listing(db, uid)}
