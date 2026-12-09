"""Password accounts and cookie sessions.

The first person to open the app creates the owner (administrator) account. Other people join by an
invitation from an administrator (see accounts.py); everything is kept per user.
"""

import hashlib
import hmac
import re
import secrets
import time

from argon2 import PasswordHasher
from argon2.exceptions import InvalidHashError, VerificationError, VerifyMismatchError

from . import db as store
from . import journal

ITERATIONS = 600_000       # 1.38: OWASP 2023+ for PBKDF2-HMAC-SHA256 (hashes of 1.38–1.53)
LEGACY_ITERATIONS = 240_000
# 1.54: new passwords are hashed with Argon2id (argon2-cffi, RFC 9106 low-memory profile: 64 MiB, 3 passes), which
# GPUs cannot guess cheaply. pw_iter = 0 marks such a row; the salt is inside the hash. Older PBKDF2 hashes are
# checked as before and redone with Argon2id at the next sign-in, while the password is at hand.
ARGON2 = 0
PH = PasswordHasher()
_dummy = []
SESSION_DAYS = 30
COOKIE = "kontur_session"
NAME = re.compile(r"[A-Za-z0-9_.@-]{3,40}\Z")
START_BALANCE = 1000.0
PREVIEW_USER = "figma_preview"


def _hash(password, salt, iterations=ITERATIONS):
    """PBKDF2-HMAC-SHA256 of 1.38–1.53; only for checking old rows now."""
    return hashlib.pbkdf2_hmac("sha256", password.encode("utf-8"), bytes.fromhex(salt), int(iterations)).hex()


def _new_hash(password):
    """(pw_hash, pw_salt, pw_iter) for a new password: Argon2id."""
    return PH.hash(password), "", ARGON2


def _verify(row, password):
    """(right password?, should the hash be redone?) for a users row; None row costs the same time."""
    if row is None or row["pw_iter"] == ARGON2:
        if row is None:
            if not _dummy:
                _dummy.append(PH.hash(secrets.token_urlsafe(16)))
            encoded = _dummy[0]
        else:
            encoded = row["pw_hash"]
        try:
            PH.verify(encoded, password)
        except (VerifyMismatchError, VerificationError, InvalidHashError):
            return False, False
        return row is not None, PH.check_needs_rehash(encoded)
    ok = hmac.compare_digest(row["pw_hash"], _hash(password, row["pw_salt"], row["pw_iter"]))
    return ok, True


def _check_password(password):
    if not isinstance(password, str) or not 8 <= len(password) <= 200:
        raise ValueError("Пароль должен содержать от 8 до 200 символов")
    return password


def _check_name(name):
    if not isinstance(name, str) or not NAME.fullmatch(name.strip()):
        raise ValueError("Логин: от 3 до 40 латинских букв, цифр и символов _ . @ -")
    return name.strip()


def has_users(db):
    return db.execute("SELECT 1 FROM users LIMIT 1").fetchone() is not None


def create_user(db, username, password, *, admin=False):
    username, password = _check_name(username), _check_password(password)
    with store.tx(db):
        if db.execute("SELECT 1 FROM users WHERE username=?", (username,)).fetchone():
            raise ValueError("Такой логин уже есть")
        cur = db.execute("INSERT INTO users(username, pw_hash, pw_salt, pw_iter, is_admin, created) VALUES(?,?,?,?,?,?)",
                         (username, *_new_hash(password), int(admin), time.time()))
        uid = cur.lastrowid
        db.execute("INSERT INTO accounts(user_id, kind, name, balance, created) VALUES(?,?,?,?,?)",
                   (uid, "main", "Основной счёт", START_BALANCE, time.time()))
        acc = db.execute("SELECT id FROM accounts WHERE user_id=? AND kind='main'", (uid,)).fetchone()[0]
        db.execute("INSERT INTO ledger(account_id, kind, amount, balance_after, note, at) VALUES(?,?,?,?,?,?)",
                   (acc, "deposit", START_BALANCE, START_BALANCE, "Стартовый виртуальный баланс", time.time()))
        journal.post(db, "deposit", [(journal.cash(acc), journal.m(START_BALANCE))], balance_to="world:deposits")
    return uid


def setup(db, body):
    """Create the owner account; allowed only while the database has no users."""
    if has_users(db):
        raise PermissionError("Учётная запись уже создана. Войдите с паролем.")
    uid = create_user(db, body.get("username"), body.get("password"), admin=True)
    return start_session(db, uid)


def _throttled(db, ip):
    since = time.time() - 900
    db.execute("DELETE FROM login_attempts WHERE at < ?", (since,))
    return db.execute("SELECT COUNT(*) FROM login_attempts WHERE ip=?", (ip,)).fetchone()[0] >= 10


def login(db, body, ip):
    if _throttled(db, ip):
        raise PermissionError("Слишком много попыток входа. Подождите 15 минут.")
    username = str(body.get("username") or "").strip()
    password = str(body.get("password") or "")
    row = db.execute("SELECT id, pw_hash, pw_salt, pw_iter, blocked FROM users WHERE username=?", (username,)).fetchone()
    # an unknown login costs the same time as a known one, so the answer time does not tell which logins exist
    ok, redo = _verify(row, password)
    if not ok:
        db.execute("INSERT INTO login_attempts VALUES(?,?)", (ip, time.time()))
        raise PermissionError("Неверный логин или пароль")
    if row["blocked"]:
        raise PermissionError("Учётная запись заблокирована администратором")
    if redo:
        _set_password(db, row["id"], password)   # Argon2id (1.54), done while the password is at hand
    return start_session(db, row["id"])


def _set_password(db, uid, password):
    db.execute("UPDATE users SET pw_hash=?, pw_salt=?, pw_iter=? WHERE id=?", (*_new_hash(password), uid))


def start_session(db, uid):
    token = secrets.token_urlsafe(32)
    now = time.time()
    db.execute("INSERT INTO sessions VALUES(?,?,?,?)",
               (hashlib.sha256(token.encode()).hexdigest(), uid, now, now + SESSION_DAYS * 86400))
    db.execute("DELETE FROM sessions WHERE expires < ?", (now,))
    db.execute("UPDATE users SET last_login=? WHERE id=?", (now, uid))
    return token


def user_for(db, token):
    if not token or len(token) > 100:
        return None
    row = db.execute("""SELECT u.id, u.username, u.is_admin FROM sessions s JOIN users u ON u.id=s.user_id
                        WHERE s.token_hash=? AND s.expires > ? AND u.blocked=0""",
                     (hashlib.sha256(token.encode()).hexdigest(), time.time())).fetchone()
    return _person(row) if row else None


def _person(row):
    """1.50: is_admin — true/false, not 1/0: the Android app reads it as a boolean (optBoolean(1) is false)."""
    person = dict(row)
    person["is_admin"] = bool(person["is_admin"])
    return person


def preview_user(db):
    """Return a dedicated local preview account, creating it on first use."""
    row = db.execute("SELECT id, username, is_admin FROM users WHERE username=?", (PREVIEW_USER,)).fetchone()
    if not row:
        uid = create_user(db, PREVIEW_USER, secrets.token_urlsafe(32), admin=True)
        row = db.execute("SELECT id, username, is_admin FROM users WHERE id=?", (uid,)).fetchone()
    return _person(row)


def logout(db, token):
    if token:
        db.execute("DELETE FROM sessions WHERE token_hash=?", (hashlib.sha256(token.encode()).hexdigest(),))


def change_password(db, uid, body):
    row = db.execute("SELECT pw_hash, pw_salt, pw_iter FROM users WHERE id=?", (uid,)).fetchone()
    if not row or not _verify(row, str(body.get("current") or ""))[0]:
        raise PermissionError("Текущий пароль указан неверно")
    password = _check_password(body.get("password"))
    with store.tx(db):
        _set_password(db, uid, password)
        db.execute("DELETE FROM sessions WHERE user_id=?", (uid,))
    return start_session(db, uid)
