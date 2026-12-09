"""1.41 (П25): passkeys — a software authenticator signs as a phone would; the server accepts its own challenges only."""
import hashlib
import json
import secrets
import struct
import tempfile
import time
import unittest
from pathlib import Path

from kontur import auth, passkeys, push
from kontur import db as store

ORIGIN, RP = "https://polycontur.example", "polycontur.example"
HEADERS = {"Origin": ORIGIN, "Host": RP}


def cbor(v):
    def head(major, n):
        if n < 24:
            return bytes([major << 5 | n])
        for info, size in ((24, 1), (25, 2), (26, 4), (27, 8)):
            if n < 1 << (8 * size):
                return bytes([major << 5 | info]) + n.to_bytes(size, "big")
    if isinstance(v, bool) or v is None:
        return bytes([0xF5 if v is True else 0xF4 if v is False else 0xF6])
    if isinstance(v, int):
        return head(0, v) if v >= 0 else head(1, -1 - v)
    if isinstance(v, bytes):
        return head(2, len(v)) + v
    if isinstance(v, str):
        return head(3, len(v.encode())) + v.encode()
    if isinstance(v, list):
        return head(4, len(v)) + b"".join(cbor(x) for x in v)
    return head(5, len(v)) + b"".join(cbor(k) + cbor(x) for k, x in v.items())


def der(raw):
    def integer(b):
        b = b.lstrip(b"\x00") or b"\x00"
        if b[0] & 0x80:
            b = b"\x00" + b
        return b"\x02" + bytes([len(b)]) + b
    body = integer(raw[:32]) + integer(raw[32:])
    return b"\x30" + bytes([len(body)]) + body


class Device:
    """A software authenticator: one P-256 key, a counter, signs like a phone."""

    def __init__(self, rp=RP):
        self.d = secrets.randbelow(push.N - 1) + 1
        self.pub = push.public_point(self.d)
        self.cred = secrets.token_bytes(16)
        self.count = 0
        self.rp = rp

    def auth_data(self, attested=False):
        self.count += 1
        flags = 0x01 | 0x04 | (0x40 if attested else 0)
        out = hashlib.sha256(self.rp.encode()).digest() + bytes([flags]) + struct.pack(">I", self.count)
        if attested:
            key = {1: 2, 3: -7, -1: 1, -2: self.pub[0].to_bytes(32, "big"), -3: self.pub[1].to_bytes(32, "big")}
            out += b"\x00" * 16 + struct.pack(">H", len(self.cred)) + self.cred + cbor(key)
        return out

    def create(self, options, origin=ORIGIN):
        client = json.dumps({"type": "webauthn.create", "challenge": options["challenge"], "origin": origin}).encode()
        att = cbor({"fmt": "none", "attStmt": {}, "authData": self.auth_data(attested=True)})
        return {"clientDataJSON": passkeys.b64u(client), "attestationObject": passkeys.b64u(att), "name": "Тест"}

    def get(self, options, origin=ORIGIN):
        client = json.dumps({"type": "webauthn.get", "challenge": options["challenge"], "origin": origin}).encode()
        ad = self.auth_data()
        sig = der(push.sign(self.d, ad + hashlib.sha256(client).digest()))
        return {"id": passkeys.b64u(self.cred), "clientDataJSON": passkeys.b64u(client),
                "authenticatorData": passkeys.b64u(ad), "signature": passkeys.b64u(sig)}


class PasskeyTest(unittest.TestCase):
    def setUp(self):
        self.dir = tempfile.TemporaryDirectory()
        path = str(Path(self.dir.name) / "t.sqlite3")
        store.init(path)
        self.db = store.connect(path)
        uid = auth.create_user(self.db, "owner", "password123", admin=True)
        self.user = {"id": uid, "username": "owner"}
        self.dev = Device()

    def tearDown(self):
        self.db.close()
        self.dir.cleanup()

    def enrol(self):
        opts = passkeys.register_options(self.db, self.user, HEADERS)
        self.assertEqual(opts["rp"]["id"], RP)
        return passkeys.register(self.db, self.user, self.dev.create(opts), HEADERS)

    def test_register_then_sign_in(self):
        self.assertEqual(len(self.enrol()["keys"]), 1)
        token = passkeys.login(self.db, self.dev.get(passkeys.login_options(self.db, HEADERS)), HEADERS)
        self.assertEqual(auth.user_for(self.db, token)["username"], "owner")

    def test_a_challenge_works_once(self):
        self.enrol()
        opts = passkeys.login_options(self.db, HEADERS)
        passkeys.login(self.db, self.dev.get(opts), HEADERS)
        with self.assertRaises(PermissionError):
            passkeys.login(self.db, self.dev.get(opts), HEADERS)

    def test_a_made_up_challenge_is_refused(self):
        self.enrol()
        with self.assertRaises(PermissionError):
            passkeys.login(self.db, self.dev.get({"challenge": passkeys.b64u(secrets.token_bytes(32))}), HEADERS)

    def test_another_site_is_refused(self):
        self.enrol()
        opts = passkeys.login_options(self.db, HEADERS)
        with self.assertRaisesRegex(PermissionError, "другого сайта"):
            passkeys.login(self.db, self.dev.get(opts, origin="https://evil.example"), HEADERS)
        stranger = Device(rp="evil.example")
        stranger.cred, stranger.d, stranger.pub = self.dev.cred, self.dev.d, self.dev.pub
        stranger.count = self.dev.count
        with self.assertRaisesRegex(PermissionError, "другого сайта"):
            passkeys.login(self.db, stranger.get(passkeys.login_options(self.db, HEADERS)), HEADERS)

    def test_a_wrong_signature_is_refused(self):
        self.enrol()
        other = Device()
        other.cred = self.dev.cred                     # the same id, another private key
        with self.assertRaisesRegex(PermissionError, "Подпись"):
            passkeys.login(self.db, other.get(passkeys.login_options(self.db, HEADERS)), HEADERS)

    def test_a_counter_going_back_means_a_copied_key(self):
        self.enrol()
        passkeys.login(self.db, self.dev.get(passkeys.login_options(self.db, HEADERS)), HEADERS)
        self.dev.count = 0
        with self.assertRaisesRegex(PermissionError, "Счётчик"):
            passkeys.login(self.db, self.dev.get(passkeys.login_options(self.db, HEADERS)), HEADERS)

    def test_blocked_person_cannot_sign_in(self):
        self.enrol()
        self.db.execute("UPDATE users SET blocked=1 WHERE id=?", (self.user["id"],))
        with self.assertRaisesRegex(PermissionError, "заблокирована"):
            passkeys.login(self.db, self.dev.get(passkeys.login_options(self.db, HEADERS)), HEADERS)

    def test_expired_challenge(self):
        self.enrol()
        opts = passkeys.login_options(self.db, HEADERS)
        self.db.execute("UPDATE passkey_challenges SET expires=?", (time.time() - 1,))
        with self.assertRaises(PermissionError):
            passkeys.login(self.db, self.dev.get(opts), HEADERS)

    def test_android_app_is_named_in_asset_links(self):
        links = passkeys.asset_links({})
        self.assertIn("delegate_permission/common.get_login_creds", links[0]["relation"])
        self.assertEqual(links[0]["target"]["package_name"], "com.kontur.market")
        self.assertEqual(passkeys.asset_links({"KONTUR_ANDROID_CERTS": "aa:bb, cc:dd"})[0]["target"]["sha256_cert_fingerprints"], ["AA:BB", "CC:DD"])

    def test_android_app_origin_is_accepted_only_for_our_certificate(self):
        """1.45.2: inside the Android app the origin is the app's certificate hash, not the site.
        1.48.2: two certificates — the release key of the native app 2.5 and the debug key of test builds."""
        certs = [c.strip() for c in passkeys.ANDROID_CERTS.split(",")]
        self.assertEqual(len(certs), 2)
        apps = ["android:apk-key-hash:" + passkeys.b64u(bytes.fromhex(c.replace(":", ""))) for c in certs]
        self.assertEqual(set(apps), passkeys.app_origins({}))
        app = apps[0]
        opts = passkeys.register_options(self.db, self.user, HEADERS)
        self.assertEqual(len(passkeys.register(self.db, self.user, self.dev.create(opts, origin=app), HEADERS)["keys"]), 1)
        token = passkeys.login(self.db, self.dev.get(passkeys.login_options(self.db, HEADERS), origin=app), HEADERS)
        self.assertEqual(auth.user_for(self.db, token)["username"], "owner")
        other = "android:apk-key-hash:" + passkeys.b64u(b"\x01" * 32)
        with self.assertRaisesRegex(PermissionError, "другого сайта"):
            passkeys.login(self.db, self.dev.get(passkeys.login_options(self.db, HEADERS), origin=other), HEADERS)

    def test_remove_and_list(self):
        keys = self.enrol()["keys"]
        self.assertEqual(passkeys.remove(self.db, self.user["id"], keys[0]["id"])["keys"], [])
        with self.assertRaises(PermissionError):
            passkeys.login(self.db, self.dev.get(passkeys.login_options(self.db, HEADERS)), HEADERS)


if __name__ == "__main__":
    unittest.main()


class LibraryCryptoTest(unittest.TestCase):
    """1.54: P-256 from `cryptography`, CBOR from cbor2 — same keys and answers as the plain-Python code."""

    def test_old_stored_scalar_gives_same_point(self):
        g = (0x6b17d1f2e12c4247f8bce6e563a440f277037d812deb33a0f4a13945d898c296,
             0x4fe342e2fe1a7f9b8ee7eb4a7c0f9e162bce33576b315ececbb6406837bf51f5)
        self.assertEqual(push.public_point(1), g)
        self.assertTrue(push.on_curve(g))
        self.assertFalse(push.on_curve((1, 2)))

    def test_raw_and_der_signatures_agree(self):
        d = secrets.randbelow(push.N - 1) + 1
        sig = push.sign(d, b"hello")
        pub = push.public_point(d)
        self.assertTrue(push.verify(pub, b"hello", sig))
        self.assertTrue(push.verify_der(pub, b"hello", der(sig)))
        self.assertEqual(passkeys.der_to_raw(der(sig)), sig)
        self.assertFalse(push.verify(pub, b"hello", b"\x00" * 64))

    def test_cbor_item_and_tail(self):
        raw = cbor({1: 2, -2: b"x"}) + b"tail"
        value, end = passkeys.cbor_decode(raw)
        self.assertEqual(value, {1: 2, -2: b"x"})
        self.assertEqual(raw[end:], b"tail")
        with self.assertRaises(ValueError):
            passkeys.cbor_decode(b"\xff\xff")
