"""Nebula: local web server. Public Polymarket analytics plus a password-protected
virtual account (orders, portfolio, copy trading, watchlist)."""

import argparse
import gzip
import hashlib
import hmac
import json
import logging
import mimetypes
import os
import queue
import re
import sys
import threading
import time
from http.cookies import SimpleCookie
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from urllib.parse import parse_qs, unquote, urlsplit

from kontur import VERSION, accounts, analytics, arb, assets, audit, behaviour, external, links, compress, jobs, passkeys, procs, auth, autopilot, books, bus, copytrade, crypto, metrics, net, news, notify, push, rum, scout, search, security, stream, traders, trading, watchlist
from kontur import db as store
from kontur import state as svc
from kontur import polymarket as pm
from kontur.worker import FAST, SLOW, ScoutPool, WalletPool, Worker, HEALTH_SILENT, stream_silence

ROOT = Path(__file__).resolve().parent
STATIC = ROOT / "static"
LOG = logging.getLogger("kontur")
IMAGE_HOSTS = re.compile(r"(polymarket-upload\.s3[\w.-]*\.amazonaws\.com|[\w-]+\.polymarket\.com)\Z")
WORKERS = []
LONG_ROUTES = {"/api/stream", "/api/live"}     # an open event stream lasts up to an hour: counted, not timed
SKIP_AUTH = os.environ.get("KONTUR_SKIP_AUTH", "").strip().lower() in {"1", "true", "yes"}


class HttpError(Exception):
    def __init__(self, status, message):
        super().__init__(message)
        self.status = status


def q1(query, key, default=""):
    return query.get(key, [default])[0]


def need(user):
    if not user:
        raise HttpError(401, "Войдите, чтобы продолжить")
    return user


def request_user(db, token):
    """Use the isolated preview account only when the explicit local flag is enabled."""
    return auth.user_for(db, token) or (auth.preview_user(db) if SKIP_AUTH else None)


def origin_allowed(origin, host):
    """Accept same-origin posts, plus the exact Figma proxy origin in the managed preview."""
    if urlsplit(origin).netloc == host:
        return True
    if not os.environ.get("FIGMA"):
        return False
    public_url = os.environ.get("FIGMA_PUBLIC_URL", "").strip()
    if not public_url:
        return False
    if "://" not in public_url:
        public_url = "https://" + public_url
    actual, trusted = urlsplit(origin), urlsplit(public_url)
    return actual.scheme in {"http", "https"} and actual.scheme == trusted.scheme and actual.netloc == trusted.netloc


# ---------------------------------------------------------------- public views

def copy_delay(db, last=200):
    """Copy delay over the latest copies: leader's fill -> seen by us -> copy placed (seconds, medians)."""
    out = {}
    for source in ("stream", "poll"):
        rows = db.execute("""SELECT leader_ts, detected, at FROM copy_events WHERE source=? AND leader_ts IS NOT NULL
                             AND detected IS NOT NULL ORDER BY id DESC LIMIT ?""", (source, last)).fetchall()
        if not rows:
            continue
        seen = sorted(max(0.0, r[1] - r[0]) for r in rows)
        done = sorted(max(0.0, r[2] - r[1]) for r in rows)
        total = sorted(max(0.0, r[2] - r[0]) for r in rows)
        out[source] = {"copies": len(rows), "seen_s": round(seen[len(seen) // 2], 2), "placed_s": round(done[len(done) // 2], 3),
                       "total_s": round(total[len(total) // 2], 2), "total_p90_s": round(total[int(len(total) * 0.9)], 2)}
    return out


def home(db):
    out = {}
    try:
        out["volume"] = pm.volume(db)
    except (pm.UpstreamError, LookupError, ValueError) as exc:
        out["volume"] = {"error": str(exc)}
    census = store.one(db.execute("SELECT * FROM census WHERE id=1"))
    out["markets"] = {"count": census["last_count"], "finished": census["last_finished"],
                      "scanning": bool(census["started"]), "seen": census["seen"],
                      "series": [[r[0], r[1]] for r in db.execute("SELECT day, value FROM series WHERE name='markets' ORDER BY day DESC LIMIT 30")][::-1]}
    out["hot"] = traders.hot(db, 10)
    out["featured"] = pm.catalog(db, order="oi", limit=5)
    return out


def trade_rows(db, rows):
    wallets = {r["proxy_wallet"] for r in rows}
    known = {}
    if wallets:
        marks = ",".join("?" * len(wallets))
        for w in db.execute(f"SELECT * FROM wallets WHERE wallet IN ({marks})", list(wallets)):
            w = dict(w)
            rank = db.execute("SELECT rank FROM board WHERE board='overall:all' AND wallet=?", (w["wallet"],)).fetchone()
            known[w["wallet"]] = traders.tags_for(w, rank[0] if rank else None)
    for r in rows:
        tags = list(known.get(r["proxy_wallet"], []))
        if (r["size"] or 0) * (r["price"] or 0) >= 10_000:
            tags.insert(0, "big")
        r["tags"] = tags
    return rows


def trader_view(db, wallet):
    wallet = pm.address(wallet)
    w = traders.wallet_row(db, wallet)
    if not w or not w["ready"]:
        traders.request_stats(db, wallet)
        w = traders.wallet_row(db, wallet)
    overall = None
    try:
        overall = pm.leaderboard(db, period="all", category="overall", user=wallet, ttl=900)["data"]
    except (pm.UpstreamError, LookupError, ValueError):
        pass
    stats = None
    try:
        stats = pm.user_stats(db, wallet)["data"]
    except (pm.UpstreamError, LookupError, ValueError):
        pass
    if not w.get("name"):
        try:
            prof = pm.cached(db, "profile:" + wallet, 86400,
                             lambda: pm.fetch(pm.gamma_url("/public-profile", {"address": wallet})))["data"] or {}
            name = pm.text(prof.get("name") or prof.get("pseudonym"), 120)
            image = pm.text(prof.get("profileImage"), 600)
            if name:
                db.execute("UPDATE wallets SET name=?, image=COALESCE(NULLIF(image,''), ?) WHERE wallet=?", (name, image, wallet))
                w["name"], w["image"] = name, w.get("image") or image
        except (pm.UpstreamError, LookupError, ValueError):
            pass
    try:
        value = pm.value(db, wallet)["data"]
    except (pm.UpstreamError, LookupError, ValueError):
        value = w.get("networth")
    # 1.34.0: the trader's own statistics — by period from the positions, the fall and the months from the result history
    history = None
    try:
        history = traders.drawdown_months(pm.user_pnl(db, wallet, interval="max", fidelity="1d")["data"] or [])
    except (pm.UpstreamError, LookupError, ValueError):
        pass
    pstats = w.pop("pstats", None) if w else None
    return {"wallet": wallet, "stats": w, "overall": overall, "profile": stats, "networth": value,
            "scout": traders.scout_brief(db, wallet), "pstats": json.loads(pstats) if pstats else None, "history": history}


def trader_positions(db, query):
    wallet = pm.address(q1(query, "wallet"))
    status = q1(query, "status", "OPEN").upper()
    status = status if status in {"OPEN", "CLOSED"} else "OPEN"
    sort = q1(query, "sort", "CURRENT_VALUE")
    sort = sort if sort in {"CURRENT_VALUE", "TOTAL_PNL", "TIMESTAMP", "TOKENS", "REALIZED_PNL"} else "CURRENT_VALUE"
    return pm.positions(db, user=wallet, status=status, sort=sort, direction="ASC" if q1(query, "dir") == "asc" else "DESC",
                        limit=int(q1(query, "limit", "50")) if q1(query, "limit", "50").isdigit() else 50,
                        cursor=q1(query, "cursor"), title=q1(query, "title"))


def account_summaries(db, uid):
    """One read snapshot for all owned virtual accounts; no player/strategy payload or account creation."""
    db.execute("SAVEPOINT account_summaries")
    try:
        ids = [row[0] for row in db.execute("SELECT id FROM accounts WHERE user_id=? ORDER BY kind='main' DESC, id", (uid,))]
        return {"accounts": [trading.summary(db, uid, aid) for aid in ids],
                "autopilot_account_id": autopilot.account_id(db, uid)}
    finally:
        db.execute("RELEASE SAVEPOINT account_summaries")


# ---------------------------------------------------------------- routing

SEARCH_FACETS = ("category", "side", "outcome", "behaviour", "tag", "mine", "active", "new", "whale", "end_days",
                 "wr_min", "wr_max", "pnl_min", "pnl_max", "networth_min", "networth_max", "volume_min", "volume_max",
                 "liquidity_min", "liquidity_max", "price_min", "price_max", "amount_min", "amount_max", "period_h", "sort")


def user_message(exc):
    """Our own errors are written in Russian for the person; Python's own (int('x'), a None) are not shown as they are."""
    text = str(exc)
    if re.search("[а-яА-ЯёЁ]", text):
        return text
    LOG.info("bad request data: %s", text)
    return "Некорректные данные в запросе"


def admin_health(db):
    """1.38: the service panel of /admin — stream, copy delay, background jobs, money check, CSP reports."""
    now = time.time()
    rows = []
    jobs.refresh_remote(db)
    for job in jobs.JOBS.values():
        v = job.view(now)
        h = next(((n, total, p95) for lab, n, total, _, p95 in metrics.snapshot("kontur_job_seconds") if lab["job"] == job.name), None)
        v.update(avg=round(h[1] / h[0], 3) if h and h[0] else None, p95=h[2] if h else None, last_ok=job.last_ok,
                 failing=job.last_error if job.fails else None)
        rows.append(v)
    for lab, n, total, _, p95 in metrics.snapshot("kontur_job_seconds"):
        if lab["job"] not in jobs.JOBS:      # the per-wallet pools (scout, wallet)
            rows.append({"job": lab["job"], "every": None, "runs": n, "avg": round(total / n, 3) if n else None, "p95": p95,
                         "last_ok": next((v for l2, v in metrics.gauges("kontur_job_last_success_timestamp") if l2["job"] == lab["job"]), None),
                         "errors": 0, "failing": next((w.errors.get(lab["job"]) for w in WORKERS if lab["job"] in w.errors), None)})
    copy_q = {src: {"p50": metrics.quantile("kontur_copy_seconds", .5, {"source": src}),
                    "p90": metrics.quantile("kontur_copy_seconds", .9, {"source": src})} for src in ("stream", "poll")}
    silent = stream_silence()
    return {"version": VERSION, "uptime": round(now - metrics.STARTED), "threads": threading.active_count(),
            "processes": procs.status(),
            "stream": {**{k: v for k, v in stream.status().items() if k in ("connected", "leaders", "queue", "lag_median", "lag_p90", "errors")},
                       "silent": None if silent is None else round(silent, 1), "running": stream.STREAM is not None},
            "copy_delay": copy_delay(db), "copy_since_start": copy_q, "jobs": sorted(rows, key=lambda j: j["job"]),
            "failures": jobs.failures(db, 20), "schema": store.version(db),
            "money": audit.latest(db), "csp": {"mode": security.mode(),
                                               "reports": db.execute("SELECT COALESCE(SUM(count),0) FROM csp_reports").fetchone()[0]}}


# ---------------------------------------------------------------- route registry (1.38)
# Every /api route is one entry: method, path, who may call it and a line about what it does. The handler looks
# the request up here instead of walking a chain of conditions: the list of routes is known (GET /api/routes),
# a known path with another method answers 405, and each route is timed in /metrics under its own name.

class Call:
    """What a route function gets: the database, the query or JSON body, the person (may be None) and the handler."""
    __slots__ = ("db", "query", "body", "user", "handler")

    def __init__(self, db, query, body, user, handler):
        self.db, self.query, self.body, self.user, self.handler = db, query, body, user, handler

    def q(self, key, default=""):
        return q1(self.query, key, default)

    @property
    def uid(self):
        return need(self.user)["id"]


class Route:
    __slots__ = ("method", "path", "access", "doc", "fn")

    def __init__(self, method, path, access, doc, fn):
        self.method, self.path, self.access, self.doc, self.fn = method, path, access, doc, fn


ROUTES = {}
ACCESS = ("public", "user", "admin")


def api(method, path, access="public", doc=""):
    """Register a route; access: public (no sign-in), user (signed in), admin (signed-in administrator)."""
    assert access in ACCESS and path.startswith("/api/")

    def add(fn):
        key = (method, path)
        if key in ROUTES:
            raise ValueError(f"маршрут {method} {path} уже есть")
        ROUTES[key] = Route(method, path, access, doc or (fn.__doc__ or "").strip().split("\n")[0], fn)
        return fn
    return add


def call_route(db, method, path, query, body, user, handler):
    r = ROUTES.get(("GET" if method == "HEAD" else method, path))
    if r is None:
        if any(p == path for _, p in ROUTES):
            handler.allow = ", ".join(sorted(m for m, p in ROUTES if p == path))
            raise HttpError(405, "Этот адрес так не вызывается")
        raise HttpError(404, "Нет такого запроса" if method != "POST" else "Нет такого действия")
    if r.access != "public":
        uid = need(user)["id"]
        if r.access == "admin":
            accounts.require_admin(db, uid)
    return r.fn(Call(db, query, body, user, handler))


def route_list():
    return [{"method": r.method, "path": r.path, "access": r.access, "doc": r.doc}
            for r in sorted(ROUTES.values(), key=lambda r: (r.path, r.method))]


# ------------------------------------------------ service and access

@api("GET", "/api/health", doc="Сервер отвечает: версия")
def _(c):
    return {"ok": True, "version": VERSION}


def apk_file():
    """1.50: файл Android-приложения для страницы-установщика — путь в KONTUR_APK (например, на томе сервера)."""
    raw = os.environ.get("KONTUR_APK", "").strip()
    if not raw:
        return None
    file = Path(raw)
    return file if file.is_file() and file.suffix == ".apk" else None


@api("GET", "/api/app-info", doc="Для установщика: версия сервера и есть ли файл Android-приложения")
def _(c):
    apk = apk_file()
    return {"version": VERSION, "apk": bool(apk), "apk_size": apk.stat().st_size if apk else 0,
            "apk_version": os.environ.get("KONTUR_APK_VERSION", "")}


@api("GET", "/api/routes", doc="Список маршрутов API: метод, адрес, кому доступен")
def _(c):
    return {"version": VERSION, "routes": route_list()}


@api("GET", "/api/session", doc="Кто вошёл, основной счёт и непрочитанные уведомления")
def _(c):
    user, db = c.user, c.db
    if not user:
        return {"user": None, "setup": not auth.has_users(db)}
    acc = trading.main_account(db, user["id"])
    return {"user": user, "setup": False, "account": trading.summary(db, user["id"], acc["id"]),
            "unread": db.execute("SELECT COUNT(*) FROM notifications WHERE user_id=? AND read=0", (user["id"],)).fetchone()[0]}


@api("GET", "/api/auth/invite", doc="Проверить ссылку-приглашение")
def _(c):
    return accounts.check_invite(c.db, c.q("token"))


@api("POST", "/api/auth/setup", doc="Создать первого пользователя (администратора)")
def _(c):
    c.handler.new_session = auth.setup(c.db, c.body)
    return {"ok": True}


@api("POST", "/api/auth/login", doc="Войти")
def _(c):
    c.handler.new_session = auth.login(c.db, c.body, c.handler.client_address[0])
    return {"ok": True}


@api("POST", "/api/auth/register", doc="Регистрация по приглашению")
def _(c):
    c.handler.new_session = accounts.register(c.db, c.body)
    return {"ok": True}


@api("POST", "/api/auth/logout", doc="Выйти")
def _(c):
    auth.logout(c.db, c.handler.session_token)
    c.handler.new_session = ""
    return {"ok": True}


@api("POST", "/api/auth/password", "user", "Сменить пароль")
def _(c):
    c.handler.new_session = auth.change_password(c.db, c.uid, c.body)
    return {"ok": True}


@api("POST", "/api/passkey/register/options", "user", "Начать добавление ключа доступа")
def _(c):
    return passkeys.register_options(c.db, need(c.user), c.handler.headers)


@api("POST", "/api/passkey/register", "user", "Сохранить ключ доступа этого устройства")
def _(c):
    return passkeys.register(c.db, need(c.user), c.body, c.handler.headers)


@api("POST", "/api/passkey/login/options", doc="Начать вход по ключу доступа")
def _(c):
    return passkeys.login_options(c.db, c.handler.headers)


@api("POST", "/api/passkey/login", doc="Войти по ключу доступа")
def _(c):
    ip = c.handler.client_address[0]
    if auth._throttled(c.db, ip):
        raise PermissionError("Слишком много попыток входа. Подождите 15 минут.")
    try:
        c.handler.new_session = passkeys.login(c.db, c.body, c.handler.headers)
    except (PermissionError, ValueError):
        c.db.execute("INSERT INTO login_attempts VALUES(?,?)", (ip, time.time()))
        raise
    return {"ok": True}


@api("GET", "/api/passkeys", "user", "Ключи доступа человека")
def _(c):
    return passkeys.listing(c.db, c.uid)


@api("POST", "/api/passkey/delete", "user", "Удалить ключ доступа")
def _(c):
    return passkeys.remove(c.db, c.uid, c.body.get("id"))


@api("POST", "/api/rum", doc="Замеры скорости из браузера (только числа)")
def _(c):
    return rum.record(c.db, c.body)


# ------------------------------------------------ administrator

@api("GET", "/api/admin/users", "admin", "Все пользователи")
def _(c):
    return accounts.users(c.db, c.uid)


@api("GET", "/api/admin/invites", "admin", "Приглашения")
def _(c):
    return accounts.invites(c.db, c.uid)


@api("POST", "/api/admin/invite", "admin", "Создать приглашение")
def _(c):
    return accounts.create_invite(c.db, c.uid, c.body.get("note"), c.body.get("days") or accounts.INVITE_DAYS)


@api("POST", "/api/admin/invite/revoke", "admin", "Отозвать приглашение")
def _(c):
    return accounts.revoke_invite(c.db, c.uid, c.body.get("id"))


@api("POST", "/api/admin/user/block", "admin", "Заблокировать или разблокировать")
def _(c):
    return accounts.set_blocked(c.db, c.uid, c.body.get("id"), bool(c.body.get("blocked")))


@api("POST", "/api/admin/user/delete", "admin", "Удалить пользователя со всеми данными")
def _(c):
    return accounts.delete_user(c.db, c.uid, c.body.get("id"))


@api("GET", "/api/admin/money-check", "admin", "Проверка денег (run=1 — запустить сейчас)")
def _(c):
    return audit.money_check(c.db) if c.q("run") == "1" else (audit.latest(c.db) or audit.money_check(c.db))


@api("GET", "/api/admin/rum", "admin", "Скорость у людей: p75 по страницам")
def _(c):
    days = c.q("days", "7")
    return rum.summary(c.db, int(days) if days.isdigit() else 7)


@api("GET", "/api/admin/health", "admin", "Состояние сервиса: поток, копии, задачи, деньги")
def _(c):
    return admin_health(c.db)


@api("GET", "/api/admin/csp", "admin", "Сообщения браузеров о блокировках CSP")
def _(c):
    return security.reports(c.db)


@api("GET", "/api/admin/schema", "admin", "Версии схемы базы и выполненные миграции")
def _(c):
    return {"version": store.version(c.db), "steps": store.versions(c.db)}


@api("GET", "/api/status", doc="Состояние потоков, сети, кэша и поиска")
def _(c):
    db = c.db
    return {"version": VERSION,
            "wallets": db.execute("SELECT COUNT(*), SUM(stats_at IS NOT NULL) FROM wallets").fetchone()[:],
            "jobs": {k: v for w in WORKERS for k, v in w.errors.items()},
            "trades_stream": stream.status(), "books_stream": books.status(), "copy_delay": copy_delay(db),
            "network": dict(net.STATS), "routes": net.top_routes(), "live_clients": bus.listeners(),
            "cache": pm.cache_status(), "search": search.status(db)}


# ------------------------------------------------ markets and events

@api("GET", "/api/home", doc="Главная: подборки рынков")
def _(c):
    return home(c.db)


@api("GET", "/api/crypto-round", doc="Криптораунд «вверх или вниз»: цель и история")
def _(c):
    return crypto.round_info(c.q("slug"))


@api("GET", "/api/markets", doc="Каталог рынков (order, tag, offset)")
def _(c):
    offset = c.q("offset", "0")
    res = pm.catalog(c.db, order=c.q("order", "oi"), tag=c.q("tag"), offset=int(offset) if offset.isdigit() else 0, limit=20)
    if isinstance(res.get("data"), list):
        search.note_events(c.db, res["data"])
    return res


@api("GET", "/api/event", doc="Событие по адресу (slug)")
def _(c):
    ev = pm.event_by_slug(c.db, c.q("slug"))
    if isinstance(ev, dict):
        ev = {**ev, "calibration": scout.calibration_of(c.db)}   # 1.36: «точность цены» next to the price
    return ev


@api("GET", "/api/prices", doc="История цены исхода (token, window, start, end, since)")
def _(c):
    start, end = pm.num(c.q("start")), pm.num(c.q("end"))
    return pm.prices(c.db, c.q("token"), c.q("window", "max"), start, end, since=pm.num(c.q("since")))


@api("GET", "/api/book", doc="Стакан исхода: 15 уровней с каждой стороны")
def _(c):
    # 1.36 (UI Lab 6, D2): the order book of one outcome for the depth chart and the price ladder of the ticket
    bk = books.get(c.q("token"), watch_ttl=60)
    return {"token": bk["token"], "asks": bk["asks"][:15], "bids": bk["bids"][:15], "tick": bk.get("tick"), "at": bk.get("at")}


@api("GET", "/api/holders", doc="Крупнейшие держатели рынка")
def _(c):
    return pm.holders(c.db, c.q("condition"))


@api("GET", "/api/event-trades", doc="Сделки события")
def _(c):
    res = pm.trades(c.db, event_id=re.sub(r"\D", "", c.q("event_id"))[:20], side=c.q("side"), cursor=c.q("cursor"), limit=25)
    res["data"]["rows"] = trade_rows(c.db, res["data"]["rows"])
    return res


@api("GET", "/api/news", doc="Новости по названию события")
def _(c):
    return news.for_event(c.db, c.q("title")[:300])


@api("GET", "/api/event-flow", doc="Куда шли деньги события за 24 часа: купили и продали по исходам")
def _(c):
    return analytics.flow(c.db, c.q("event_id"))


@api("GET", "/api/fear-greed", doc="Индекс страха и жадности крипторынка (alternative.me) с историей за 30 дней")
def _(c):
    return analytics.fear_greed(c.db)


@api("GET", "/api/calendar", doc="Календарь: открытые события, которые заканчиваются в ближайшие дни (days, tag)")
def _(c):
    try:
        days = int(c.q("days") or 14)
    except ValueError:
        days = 14
    return analytics.calendar(c.db, days, c.q("tag")[:80])


@api("GET", "/api/arbitrage", doc="Тот же вопрос на Kalshi и у букмекеров: расхождения и вилки (only=arb|gap, venue, slug)")
def _(c):
    try:
        min_match = float(c.q("min_match") or 0)
    except ValueError:
        min_match = 0.0
    return arb.snapshot(c.db, only=c.q("only"), venue=c.q("venue"), slug=c.q("slug")[:240], min_match=min_match)


@api("GET", "/api/tags", doc="Теги с числом событий (q — поиск)")
def _(c):
    db = c.db
    data = json.loads(svc.get(db, "tags", '{"rows": [], "events": 0, "at": null}'))
    phrase = c.q("q").strip().lower()
    rows = [r for r in data["rows"] if not phrase or phrase in r["label"].lower() or phrase in r["slug"]]
    if phrase and len(rows) < 5:
        try:
            found = pm.search(db, phrase)["data"]["tags"]
            known = {r["slug"] for r in rows}
            rows += [{"slug": t["slug"], "label": t["label"], "count": None} for t in found if t["slug"] not in known]
        except (pm.UpstreamError, LookupError, ValueError):
            pass
    return {"rows": rows, "events": data["events"], "at": data["at"]}


# ------------------------------------------------ search

@api("GET", "/api/search", doc="Быстрый поиск (палитра)")
def _(c):
    return search.quick(c.db, c.user["id"] if c.user else None, c.q("q")[:200])


@api("GET", "/api/search/full", doc="Полный поиск с условиями")
def _(c):
    kind = c.q("kind")
    kind = kind if kind in {"all", "events", "traders", "trades", "tags", "mine"} else None
    params = {k: c.q(k)[:40] for k in SEARCH_FACETS if c.q(k)}
    offset = c.q("offset", "0")
    res = search.full(c.db, c.user["id"] if c.user else None, c.q("q")[:200], kind, params, limit=50,
                      offset=int(offset) if offset.isdigit() else 0, record=c.q("record") == "1")
    if res.get("kind") == "trades":
        res["rows"] = trade_rows(c.db, res["rows"])
    return res


@api("GET", "/api/search/home", doc="Страница поиска: недавнее и сохранённое")
def _(c):
    return search.home(c.db, c.user["id"] if c.user else None)


@api("GET", "/api/search/saved", "user", "Сохранённые поиски")
def _(c):
    return {"rows": search.saved(c.db, c.uid)}


@api("GET", "/api/search/status", doc="Состояние индекса поиска")
def _(c):
    return search.status(c.db)


@api("POST", "/api/search/visit", "user", "Запомнить открытый результат")
def _(c):
    return search.visit(c.db, c.uid, c.body)


@api("POST", "/api/search/saved", "user", "Сохранить поиск")
def _(c):
    return search.save(c.db, c.uid, c.body)


@api("POST", "/api/search/saved/update", "user", "Изменить сохранённый поиск")
def _(c):
    return search.update_saved(c.db, c.uid, c.body)


@api("POST", "/api/search/saved/delete", "user", "Удалить сохранённый поиск")
def _(c):
    return search.delete_saved(c.db, c.uid, c.body.get("id"))


@api("POST", "/api/search/recent/clear", "user", "Очистить историю поиска")
def _(c):
    return search.clear_history(c.db, c.uid)


@api("POST", "/api/search/recent/forget", "user", "Убрать строку из истории поиска")
def _(c):
    return search.forget(c.db, c.uid, c.body.get("kind"), c.body.get("value"))


# ------------------------------------------------ traders

@api("GET", "/api/traders", doc="Рейтинг трейдеров")
def _(c):
    return traders.listing(c.db, {k: v[0] for k, v in c.query.items()})


@api("GET", "/api/hot", doc="Лучшие за неделю")
def _(c):
    return traders.hot(c.db, 10)


@api("GET", "/api/trader", doc="Профиль трейдера")
def _(c):
    return trader_view(c.db, c.q("wallet"))


@api("GET", "/api/trader/brief", doc="Карточка трейдера при наведении (только из базы)")
def _(c):
    return traders.brief(c.db, c.q("wallet"))


@api("GET", "/api/trader/pnl", doc="Кривая прибыли трейдера")
def _(c):
    window = c.q("window", "max")
    interval = {"7d": "1w", "1m": "1m"}.get(window, "max")
    return pm.user_pnl(c.db, c.q("wallet"), interval=interval, fidelity="1h" if window == "7d" else "1d")


@api("GET", "/api/trader/positions", doc="Позиции трейдера")
def _(c):
    return trader_positions(c.db, c.query)


@api("GET", "/api/trader/trades", doc="Сделки трейдера")
def _(c):
    return pm.trades(c.db, user=c.q("wallet"), side=c.q("side"), cursor=c.q("cursor"), limit=25)


@api("GET", "/api/trader/behaviour", doc="Поведенческий профиль трейдера: темы, размер ставки, частота, цены, стиль")
def _(c):
    return behaviour.of_wallet(c.db, c.q("wallet"))


@api("GET", "/api/trader/links", doc="Связанные кошельки: совместные ставки, встречные сделки, общий источник денег")
def _(c):
    return links.linked(c.db, c.q("wallet"))


@api("GET", "/api/trader/categories", doc="Категории трейдера (подробности считаются в фоне)")
def _(c):
    wallet = pm.address(c.q("wallet"))
    data = traders.categories(c.db, wallet)
    if not data["detail_ready"] or time.time() - (data["detail_at"] or 0) > 86400:
        c.db.execute("INSERT OR IGNORE INTO wallet_category_requests(wallet, at) VALUES(?,?)", (wallet, time.time()))
    return data


# ------------------------------------------------ accounts and orders

def _aid(c):
    return c.q("id") or trading.main_account(c.db, c.uid)["id"]


@api("GET", "/api/accounts/summary", "user", "Сводка всех счетов одним снимком")
def _(c):
    return account_summaries(c.db, c.uid)


@api("GET", "/api/external", "user", "Внешние портфели: кошельки на других площадках и их позиции")
def _(c):
    return external.listing(c.db, c.uid)


@api("POST", "/api/external/add", "user", "Подключить кошелёк другой площадки (только чтение по адресу)")
def _(c):
    return external.add(c.db, c.uid, c.body)


@api("POST", "/api/external/remove", "user", "Отключить внешний кошелёк")
def _(c):
    return external.remove(c.db, c.uid, c.body)


@api("GET", "/api/first-steps", "user", "Первые шаги")
def _(c):
    return autopilot.first_steps(c.db, c.uid)


@api("GET", "/api/me", "user", "Основной счёт и профили копирования")
def _(c):
    acc = trading.main_account(c.db, c.uid)
    return {"account": trading.summary(c.db, c.uid, acc["id"]), "profiles": copytrade.profiles(c.db, c.uid)}


@api("GET", "/api/account", "user", "Счёт (id — по умолчанию основной)")
def _(c):
    return trading.summary(c.db, c.uid, _aid(c))


@api("GET", "/api/account/history", "user", "Капитал счёта во времени")
def _(c):
    return trading.history(c.db, c.uid, _aid(c), c.q("window", "1w"))


@api("GET", "/api/account/positions", "user", "Позиции счёта (status=open|closed)")
def _(c):
    aid = _aid(c)
    trading.owned_account(c.db, c.uid, aid)
    return trading.position_rows(c.db, int(aid), c.q("status", "open"))


@api("GET", "/api/account/orders", "user", "Заявки счёта")
def _(c):
    return trading.orders(c.db, c.uid, _aid(c), c.q("status", "open"))


@api("GET", "/api/account/activity", "user", "Движение денег по счёту")
def _(c):
    return trading.activity(c.db, c.uid, _aid(c))


@api("POST", "/api/account/deposit", "user", "Пополнить виртуальный счёт")
def _(c):
    return trading.deposit(c.db, c.uid, c.body.get("id") or trading.main_account(c.db, c.uid)["id"], c.body.get("amount"))


@api("POST", "/api/account/withdraw", "user", "Вывести со счёта")
def _(c):
    return trading.withdraw(c.db, c.uid, c.body.get("id") or trading.main_account(c.db, c.uid)["id"], c.body.get("amount"))


@api("POST", "/api/account/transfer", "user", "Перевести с основного счёта в профиль")
def _(c):
    return trading.transfer_from_main(c.db, c.uid, c.body.get("id"), c.body.get("amount"))


@api("POST", "/api/quote", "user", "Предпросмотр заявки")
def _(c):
    return trading.quote(c.db, c.uid, c.body)


@api("POST", "/api/order", "user", "Разместить заявку")
def _(c):
    return trading.place(c.db, c.uid, c.body)


@api("POST", "/api/order/cancel", "user", "Отменить заявку")
def _(c):
    return trading.cancel(c.db, c.uid, c.body.get("id"))


# ------------------------------------------------ copy trading

@api("GET", "/api/copy/profiles", "user", "Профили копирования")
def _(c):
    return copytrade.profiles(c.db, c.uid)


@api("GET", "/api/copy/trades", "user", "Кого копирует профиль")
def _(c):
    return copytrade.listing(c.db, c.uid, c.q("account"))


@api("GET", "/api/copy/trade", "user", "Одно копирование")
def _(c):
    return copytrade.get(c.db, c.uid, c.q("id"))


@api("GET", "/api/copy/events", "user", "Журнал копий")
def _(c):
    return copytrade.events(c.db, c.uid, c.q("account"), c.q("status"))


@api("POST", "/api/copy/profile", "user", "Создать профиль копирования")
def _(c):
    return copytrade.create_profile(c.db, c.uid, c.body.get("name"))


@api("POST", "/api/copy/profile/rename", "user", "Переименовать профиль")
def _(c):
    return copytrade.rename_profile(c.db, c.uid, c.body.get("id"), c.body.get("name"))


@api("POST", "/api/copy/profile/pause", "user", "Пауза профиля")
def _(c):
    return copytrade.pause_profile(c.db, c.uid, c.body.get("id"), c.body.get("paused"))


@api("POST", "/api/copy/profile/delete", "user", "Удалить профиль")
def _(c):
    return copytrade.delete_profile(c.db, c.uid, c.body.get("id"))


@api("POST", "/api/copy/trade", "user", "Начать копировать трейдера")
def _(c):
    return copytrade.create(c.db, c.uid, c.body.get("account"), c.body)


@api("POST", "/api/copy/trade/update", "user", "Изменить условия копирования")
def _(c):
    return copytrade.update(c.db, c.uid, c.body.get("id"), c.body)


@api("POST", "/api/copy/trade/pause", "user", "Пауза копирования")
def _(c):
    return copytrade.set_paused(c.db, c.uid, c.body.get("id"), c.body.get("paused"))


@api("POST", "/api/copy/trade/delete", "user", "Перестать копировать")
def _(c):
    return copytrade.remove(c.db, c.uid, c.body.get("id"))


# ------------------------------------------------ autopilot

@api("GET", "/api/autopilot", "user", "Обзор автопилота (заодно включает поиск игроков)")
def _(c):
    svc.put(c.db, "scout:wanted", "1")
    return autopilot.overview(c.db, c.uid)


@api("GET", "/api/autopilot/candidates", "user", "Кандидаты в состав (q, passed=1)")
def _(c):
    db, uid = c.db, c.uid
    s = autopilot.settings(db, uid)
    states = {r[0]: r[1] for r in db.execute("SELECT wallet, state FROM ap_players WHERE user_id=?", (uid,))}
    rows = scout.candidates(db, s)
    phrase = c.q("q").strip().lower()
    if phrase:
        rows = [r for r in rows if phrase in (r["name"] or "").lower() or phrase in r["wallet"]]
    if c.q("passed") == "1":
        rows = [r for r in rows if r["passed"]]
    for r in rows:
        r["state"] = states.get(r["wallet"])
    return {"rows": rows[:500], "total": len(rows), "scout": scout.status(db)}


@api("GET", "/api/autopilot/player", "user", "Игрок автопилота")
def _(c):
    return autopilot.player(c.db, c.uid, c.q("wallet"))


@api("GET", "/api/autopilot/summary", "user", "Итог автопилота по периодам")
def _(c):
    return autopilot.summary(c.db, c.uid)


@api("GET", "/api/autopilot/bets", "user", "Ставки автопилота")
def _(c):
    return autopilot.bets(c.db, c.uid, c.q("status"), c.q("wallet"))


@api("GET", "/api/autopilot/log", "user", "Журнал автопилота")
def _(c):
    return autopilot.log_rows(c.db, c.uid)


@api("GET", "/api/autopilot/decisions", "user", "Решения политики автопилота (wallet, limit)")
def _(c):
    wallet = c.q("wallet")
    limit = c.q("limit")
    limit = max(1, min(200, int(limit) if limit.isdigit() else 100))
    sql, params = "SELECT * FROM ap_decisions WHERE user_id=?", [c.uid]
    if wallet:
        sql += " AND wallet=?"
        params.append(pm.address(wallet))
    rows = store.rows(c.db.execute(sql + " ORDER BY id DESC LIMIT ?", (*params, limit)))
    for row in rows:
        row["snapshot"] = json.loads(row["snapshot"])
    return rows


@api("GET", "/api/autopilot/luck", "user", "Насколько итог автопилота не везение (days): только API, без панели")
def _(c):
    days = c.q("days")
    return autopilot.luck_check(c.db, c.uid, int(days) if days.isdigit() and int(days) > 0 else None)


@api("GET", "/api/autopilot/events", "user", "Журнал копий автопилота")
def _(c):
    aid = autopilot.account_id(c.db, c.uid)
    return copytrade.events(c.db, c.uid, aid, c.q("status")) if aid else []


@api("GET", "/api/autopilot/backtest", "user", "Последняя проверка на истории")
def _(c):
    return {"result": autopilot.backtest_result(c.db, c.uid)}


@api("POST", "/api/autopilot/enable", "user", "Включить или выключить автопилот (budget — перевести)")
def _(c):
    budget = pm.num(c.body.get("budget"))
    hours = pm.num(c.body.get("hours"))   # 1.44: a pause for a while (1–168 hours)
    hours = min(168.0, hours) if hours and hours > 0 else None
    return autopilot.enable(c.db, c.uid, bool(c.body.get("on")), budget if budget and budget > 0 else None, hours)


@api("POST", "/api/autopilot/settings", "user", "Настройки автопилота")
def _(c):
    return autopilot.update_settings(c.db, c.uid, c.body)


@api("POST", "/api/autopilot/risk/reset", "user", "Сбросить защиту (портфеля или игрока)")
def _(c):
    wallet = pm.address(c.body["wallet"]) if c.body.get("wallet") else None
    return autopilot.reset_risk(c.db, c.uid, wallet=wallet)


@api("POST", "/api/autopilot/action", "user", "Действие с игроком (закрепить, убрать, …)")
def _(c):
    return autopilot.action(c.db, c.uid, c.body.get("wallet"), c.body.get("action"))


@api("POST", "/api/autopilot/backtest", "user", "Запустить проверку на истории")
def _(c):
    return {"result": autopilot.run_backtest(c.db, c.uid)}


@api("POST", "/api/autopilot/review", "user", "Пересмотреть состав сейчас")
def _(c):
    svc.ap_set(c.db, c.uid, review_now=1)
    return {"ok": True}


# ------------------------------------------------ watchlist, notifications, push

@api("GET", "/api/watchlist", "user", "Избранное")
def _(c):
    return watchlist.listing(c.db, c.uid)


@api("POST", "/api/watchlist", "user", "Добавить или убрать из избранного")
def _(c):
    return watchlist.toggle(c.db, c.uid, c.body)


@api("GET", "/api/notifications", "user", "Уведомления и «пока вас не было»")
def _(c):
    res = notify.listing(c.db, c.uid)
    if res.get("digest"):
        res["digest"]["result"] = autopilot.result_since(c.db, c.uid, res["digest"]["since"])
    return res


@api("POST", "/api/notifications/read", "user", "Отметить прочитанными")
def _(c):
    return notify.mark_read(c.db, c.uid)


@api("POST", "/api/notifications/hide", "user", "Убрать уведомление")
def _(c):
    return notify.hide(c.db, c.uid, c.body.get("id"))


@api("GET", "/api/push/key", doc="Открытый ключ пушей сайта")
def _(c):
    return {"key": push.public_key(c.db)}


@api("GET", "/api/push/latest", "user", "Что показать в пуше")
def _(c):
    return push.latest(c.db, c.uid)


@api("POST", "/api/push/subscribe", "user", "Подписать браузер на пуши")
def _(c):
    host = c.handler.headers.get("Host") or ""
    return push.subscribe(c.db, c.uid, c.body.get("endpoint"), c.handler.headers.get("Origin") or (f"https://{host}" if host else ""))


@api("POST", "/api/push/unsubscribe", "user", "Отписать браузер от пушей")
def _(c):
    return push.unsubscribe(c.db, c.uid, c.body.get("endpoint"))


del _


# ---------------------------------------------------------------- HTTP

COMPRESSIBLE = ("application/json", "text/", "application/javascript", "image/svg+xml")
_static = {}                 # path -> (mtime, body, gzipped body, etag, content type)
_static_lock = threading.Lock()
_db_pools = {}                # database path -> idle connections (one request uses one at a time)
_db_pools_lock = threading.Lock()


def _pool(path):
    with _db_pools_lock:
        return _db_pools.setdefault(path, queue.LifoQueue(maxsize=16))


def db_take(path):
    try:
        return _pool(path).get_nowait()
    except queue.Empty:
        return store.connect(path, shared=True)


def db_give(path, db):
    if db.in_transaction:
        db.execute("ROLLBACK")
    try:
        _pool(path).put_nowait(db)
    except queue.Full:
        db.close()


def static_file(file, transform=None):
    """File bytes, gzip copy and ETag, kept in memory until the file changes on disk."""
    mtime = file.stat().st_mtime_ns
    with _static_lock:
        hit = _static.get(file)
        if hit and hit[0] == mtime:
            return hit
    body = file.read_bytes()
    if transform:
        body = transform(body)
    ctype = mimetypes.guess_type(file.name)[0] or "application/octet-stream"
    if ctype.startswith("text/") or ctype == "application/javascript":
        ctype += "; charset=utf-8"
    packed = None
    if ctype.startswith(COMPRESSIBLE) and len(body) > 512:
        packed = {"gzip": gzip.compress(body, 6), "zstd": compress.pack(body, 19) if compress.available() else None}
    entry = (mtime, body, packed, '"' + hashlib.sha1(body).hexdigest()[:20] + '"', ctype)
    with _static_lock:
        _static[file] = entry
    return entry


_bundle_packed = {}


def index_page(raw):
    """index.html: version in the asset links; 1.41 — one stylesheet bundle instead of nine links."""
    html = raw.replace(b"{{VERSION}}", VERSION.encode()) if not assets.enabled() else raw
    if assets.enabled():
        _, digest, _ = assets.bundle(STATIC)
        html = assets.page_with_bundle(raw.decode(), digest).encode().replace(b"{{VERSION}}", VERSION.encode())
    return html


class Handler(BaseHTTPRequestHandler):
    server_version = "Kontur/" + VERSION
    protocol_version = "HTTP/1.1"     # keep-alive: the browser reuses one connection for many requests
    timeout = 60                      # idle keep-alive connections are closed after a minute
    disable_nagle_algorithm = True    # TCP_NODELAY: headers and body go out at once (no 40 ms delayed-ACK stall)

    def log_message(self, fmt, *args):
        LOG.debug(fmt, *args)

    def gzip_ok(self):
        return "gzip" in (self.headers.get("Accept-Encoding") or "")

    def zstd_ok(self):
        return compress.available() and "zstd" in (self.headers.get("Accept-Encoding") or "")

    def send(self, status, body, ctype, extra=(), packed=None):
        """packed: a ready gzip copy, or {"gzip": ..., "zstd": ...} of a static file. 1.40: zstd where the browser
        takes it (Chrome, Firefox, Safari 18+) and Python has it (3.14+), gzip otherwise."""
        packs = packed if isinstance(packed, dict) else {"gzip": packed}
        enc = "zstd" if self.zstd_ok() else "gzip" if self.gzip_ok() else None
        if enc and packs.get(enc) is None and len(body) > 1024 and ctype.startswith(COMPRESSIBLE):
            packs[enc] = compress.pack(body, 3) if enc == "zstd" else gzip.compress(body, 5)
        small = packs.get(enc) if enc else None
        if small is not None and len(small) < len(body):
            body = small
            extra = [*extra, ("Content-Encoding", enc)]
        if ctype.startswith(COMPRESSIBLE):
            extra = [*extra, ("Vary", "Accept-Encoding")]
        self.status_sent = status
        self.send_response(status)
        self.send_header("Content-Type", ctype)
        self.send_header("Content-Length", str(len(body)))
        self.send_header("X-Content-Type-Options", "nosniff")
        self.send_header("X-Frame-Options", "DENY")
        self.send_header("Referrer-Policy", "no-referrer")
        for k, v in extra:
            self.send_header(k, v)
        for k, v in security.common_headers(self.headers):
            self.send_header(k, v)
        if ctype.startswith("text/html"):
            for k, v in security.page_headers(self.headers):
                self.send_header(k, v)
        if getattr(self, "new_session", None) is not None:
            token = self.new_session
            age = auth.SESSION_DAYS * 86400 if token else 0
            self.send_header("Set-Cookie", f"{auth.COOKIE}={token}; Path=/; Max-Age={age}{security.cookie_flags(self.headers)}")
        self.end_headers()
        if self.command != "HEAD":
            try:
                self.wfile.write(body)
            except (BrokenPipeError, ConnectionResetError):
                pass

    def json(self, status, obj):
        extra = [("Cache-Control", "no-store")]
        if status == 405 and getattr(self, "allow", None):
            extra.append(("Allow", self.allow))
        if getattr(self, "request_started", None) is not None:
            extra.append(("Server-Timing", f"app;dur={(time.perf_counter() - self.request_started) * 1000:.1f}"))
        self.send(status, json.dumps(obj, ensure_ascii=False, allow_nan=False, default=str).encode(),
                  "application/json; charset=utf-8", extra)

    def do_GET(self):
        self.handle_any()

    def do_HEAD(self):
        self.handle_any()

    def do_POST(self):
        self.handle_any()

    def handle_any(self):
        self.request_started = time.perf_counter()
        self.new_session = None
        self.status_sent = 0
        self.allow = None
        path = ""
        try:
            path = unquote(urlsplit(self.path).path)
            return self.dispatch(path)
        finally:
            route = metrics.route_label(path)
            code = f"{self.status_sent // 100}xx" if self.status_sent else "none"
            metrics.inc("kontur_http_requests_total", {"route": route, "method": self.command, "code": code})
            if route not in LONG_ROUTES:
                metrics.observe("kontur_http_request_seconds", time.perf_counter() - self.request_started, {"route": route})

    def dispatch(self, path):
        url = urlsplit(self.path)
        if path == "/healthz":
            return self.healthz(parse_qs(url.query))
        if path == "/metrics":
            return self.metrics()
        if path.startswith("/api/"):
            return self.api(path, parse_qs(url.query))
        if self.command == "POST":
            self.close_connection = True  # the body was not read
            return self.json(405, {"error": "Метод не поддерживается"})
        if path == "/img":
            return self.image(parse_qs(url.query))
        if path == "/static/css/bundle.css" and assets.enabled():
            return self.css_bundle()
        if path.startswith("/static/"):
            file = (STATIC / path.removeprefix("/static/")).resolve()
            if not file.is_relative_to(STATIC) or not file.is_file():
                return self.json(404, {"error": "Файл не найден"})
            versioned = "/fonts/" in path or "/vendor/" in path or "v=" in url.query
            cache = "public, max-age=31536000, immutable" if versioned else "no-cache"
            return self.static(file, cache)
        if path in {"/favicon.ico"}:
            return self.static(STATIC / "favicon.svg", "max-age=86400")
        # 1.36: install to the home screen; the service worker must live at the root to control every page
        if path == "/.well-known/assetlinks.json":   # 1.43: passkeys inside the Android app
            return self.json(200, passkeys.asset_links())
        if path == "/manifest.webmanifest":
            return self.static(STATIC / "manifest.webmanifest", "max-age=3600")
        # 1.50: Nebula в браузере — тот же вид, что у Android-приложения; страница-установщик
        if path == "/app" or path.startswith("/app/"):
            return self.static(STATIC / "app" / "index.html", "no-cache", lambda b: b.replace(b"{{VERSION}}", VERSION.encode()))
        if path == "/download/nebula.apk":
            apk = apk_file()
            if not apk:
                return self.json(404, {"error": "Файла приложения на сервере нет"})
            return self.download(apk)
        if path == "/install":
            return self.static(STATIC / "install.html", "no-cache", lambda b: b.replace(b"{{VERSION}}", VERSION.encode()))
        if path == "/sw.js":
            return self.static(STATIC / "sw.js", "no-cache", lambda b: b.replace(b"{{VERSION}}", VERSION.encode()))
        return self.static(STATIC / "index.html", "no-cache", index_page)

    def css_bundle(self):
        """1.41 (П20): the nine stylesheets as one, minified, from memory."""
        body, digest, _ = assets.bundle(STATIC)
        packed = _bundle_packed.get(digest)
        if packed is None:
            packed = {"gzip": gzip.compress(body, 9), "zstd": compress.pack(body, 19) if compress.available() else None}
            _bundle_packed.clear()
            _bundle_packed[digest] = packed
        etag = f'"css-{digest}"'
        extra = [("Cache-Control", "public, max-age=31536000, immutable"), ("ETag", etag)]
        if etag in (self.headers.get("If-None-Match") or ""):
            self.status_sent = 304
            self.send_response(304)
            for k, v in extra:
                self.send_header(k, v)
            self.send_header("Content-Length", "0")
            self.end_headers()
            return None
        return self.send(200, body, "text/css; charset=utf-8", extra, packed=packed)

    def static(self, file, cache, transform=None):
        """Static file from memory; a repeat visit gets 304 Not Modified instead of the whole file."""
        _, body, packed, etag, ctype = static_file(file, transform)
        extra = [("Cache-Control", cache), ("ETag", etag)]
        if etag in (self.headers.get("If-None-Match") or ""):
            self.status_sent = 304
            self.send_response(304)
            for k, v in extra:
                self.send_header(k, v)
            self.send_header("Content-Length", "0")
            self.end_headers()
            return None
        return self.send(200, body, ctype, extra, packed=packed)

    def download(self, file):
        """1.50: файл приложения целиком (APK уже сжат — без gzip)."""
        body = file.read_bytes()
        return self.send(200, body, "application/vnd.android.package-archive",
                         [("Cache-Control", "no-cache"), ("Content-Disposition", 'attachment; filename="Nebula.apk"')])

    def csp_report(self):
        """1.38: a browser reports what the Content Security Policy blocked (or would block). No sign-in: the browser
        sends it by itself; only a short, counted summary is kept."""
        try:
            length = int(self.headers.get("Content-Length") or 0)
        except ValueError:
            length = -1
        if not 0 <= length <= 65536:
            self.close_connection = True
            return self.json(413, {"error": "Слишком большой запрос"})
        raw = self.rfile.read(length) if length else b""
        db = db_take(self.server.db_path)
        try:
            security.store_reports(db, raw)
        finally:
            db_give(self.server.db_path, db)
        return self.send(204, b"", "text/plain; charset=utf-8", [("Cache-Control", "no-store")])

    def healthz(self, query):
        """1.38: is the service alive. 200 while the database answers; with ?strict=1 also 503 when the trade stream
        has been silent for 2 minutes. Public, so it says nothing about people or money."""
        out = {"version": VERSION, "uptime_s": round(time.time() - metrics.STARTED), "db": False}
        db = None
        try:
            db = db_take(self.server.db_path)
            db.execute("SELECT 1 FROM users LIMIT 1").fetchone()
            out["db"] = True
        except Exception as exc:  # noqa: BLE001
            out["db_error"] = type(exc).__name__
        finally:
            if db is not None:
                db_give(self.server.db_path, db)
        silent = stream_silence()
        out["worker"] = bool(WORKERS) and all(w.is_alive() if hasattr(w, "is_alive") else any(t.is_alive() for t in w.threads)
                                                for w in WORKERS)
        out["stream"] = None if silent is None else {"connected": stream.connected(), "silent_s": round(silent, 1)}
        out["jobs_failing"] = sorted(k for w in WORKERS for k in getattr(w, "errors", {}))
        out["processes"] = procs.status()
        ok = out["db"] and (not WORKERS or out["worker"])
        if q1(query, "strict") == "1" and silent is not None and silent > HEALTH_SILENT:
            ok = False
        out["ok"] = ok
        return self.json(200 if ok else 503, out)

    def metrics(self):
        """1.38: Prometheus text format. For an administrator signed in, or with KONTUR_METRICS_TOKEN as a bearer token."""
        token = os.environ.get("KONTUR_METRICS_TOKEN", "")
        given = (self.headers.get("Authorization") or "").removeprefix("Bearer ").strip()
        allowed = bool(token) and hmac.compare_digest(given.encode(), token.encode())
        if not allowed:
            db = db_take(self.server.db_path)
            try:
                user = request_user(db, self.session_token)
            finally:
                db_give(self.server.db_path, db)
            allowed = bool(user and user.get("is_admin"))
        if not allowed:
            return self.json(401 if not given else 403, {"error": "Метрики доступны администратору"})
        return self.send(200, metrics.render().encode(), "text/plain; version=0.0.4; charset=utf-8", [("Cache-Control", "no-store")])

    @property
    def session_token(self):
        cookie = SimpleCookie(self.headers.get("Cookie", ""))
        return cookie[auth.COOKIE].value if auth.COOKIE in cookie else ""

    def api(self, path, query):
        if path == "/api/stream" and self.command == "GET":
            return self.events()
        if path == "/api/live" and self.command == "GET":
            return self.live(query)
        if path == "/api/csp-report" and self.command == "POST":
            return self.csp_report()
        raw = b""
        if self.command == "POST":  # read the body first: on keep-alive, unread bytes would spoil the next request
            try:
                length = int(self.headers.get("Content-Length") or 0)
            except ValueError:
                length = -1
            if not 0 <= length <= 65536:
                self.close_connection = True
                return self.json(413, {"error": "Слишком большой запрос"})
            raw = self.rfile.read(length) if length else b""
        db = db_take(self.server.db_path)
        try:
            user = request_user(db, self.session_token)
            if self.command == "POST":
                origin = self.headers.get("Origin")
                if origin and not origin_allowed(origin, self.headers.get("Host")):
                    raise HttpError(403, "Запрос с другого сайта отклонён")
                if (self.headers.get("Sec-Fetch-Site") or "").lower() == "cross-site" and not origin:
                    raise HttpError(403, "Запрос с другого сайта отклонён")
                if self.headers.get_content_type() != "application/json":
                    raise HttpError(415, "Нужен JSON")
                try:
                    body = json.loads(raw or b"{}")
                except ValueError:
                    raise HttpError(400, "Запрос не читается: ожидается JSON") from None
                if not isinstance(body, dict):
                    raise HttpError(400, "Ожидается объект JSON")
                result = call_route(db, "POST", path, query, body, user, self)
            else:
                result = call_route(db, self.command, path, query, {}, user, self)
            self.json(200, result)
        except HttpError as exc:
            self.json(exc.status, {"error": str(exc)})
        except PermissionError as exc:
            self.json(401, {"error": str(exc)})
        except LookupError as exc:
            self.json(404, {"error": str(exc) or "Не найдено"})
        except pm.UpstreamError as exc:
            self.json(502, {"error": str(exc)})
        except (ValueError, TypeError) as exc:
            self.json(400, {"error": user_message(exc)})
        except Exception:  # noqa: BLE001
            LOG.exception("request failed: %s", path)
            self.json(500, {"error": "Внутренняя ошибка сервера"})
        finally:
            db_give(self.server.db_path, db)

    def events(self):
        """Server-sent events: tells the page that its data changed (notifications, copies, fills) — no polling.

        1.38: each event carries an id; a page that comes back after a break sends the last id it saw (the
        Last-Event-ID header, or ?last= when it opens a new connection itself) and gets only the events it missed,
        or one «resync» when they are no longer kept — then it refreshes as before."""
        db = db_take(self.server.db_path)
        try:
            user = request_user(db, self.session_token)
            accounts = {r[0] for r in db.execute("SELECT id FROM accounts WHERE user_id=?", (user["id"],))} if user else set()
        finally:
            db_give(self.server.db_path, db)
        if not user:
            return self.json(401, {"error": "Войдите, чтобы продолжить"})
        query = parse_qs(urlsplit(self.path).query)
        last_text = self.headers.get("Last-Event-ID") or q1(query, "last")
        q = bus.subscribe()
        self.close_connection = True
        own = {"accounts": accounts}

        def deliver(kind, data):
            """What of this event goes to this person, or None."""
            if kind not in USER_EVENTS:
                return None  # live prices of event pages go over /api/live
            if kind in ("notify", "autopilot") and data.get("user_id") != user["id"]:
                return None
            if kind in ("copy", "fill", "account", "prices"):
                ids = set(data.get("accounts") or [data.get("account_id")])
                if not ids & own["accounts"]:
                    own["accounts"] = own_accounts(self.server.db_path, user["id"])  # a profile created since the page opened
                    if not ids & own["accounts"]:
                        return None
                # only a hint: which accounts changed is not this page's business; a copy on the owner's own account
                # says who and what for the live capsule (1.35)
                return {k: data[k] for k in COPY_FIELDS if data.get(k) not in (None, "")} if kind == "copy" else {}
            return data

        def write(kind, data, seq):
            self.wfile.write(f"id: {bus.event_id(seq)}\nevent: {kind}\ndata: {json.dumps(data)}\n\n".encode())

        try:
            self.send_response(200)
            self.send_header("Content-Type", "text/event-stream; charset=utf-8")
            self.send_header("Cache-Control", "no-store")
            self.send_header("X-Accel-Buffering", "no")
            self.end_headers()
            self.wfile.write(b"retry: 3000\n\n")
            floor = bus.current()
            if last_text:
                seq = bus.parse_id(last_text)
                missed = bus.since(seq) if seq is not None else None
                if missed is None:
                    write("resync", {}, floor)
                    metrics.inc("kontur_sse_resume_total", {"result": "resync"})
                else:
                    sent = 0
                    for ev in missed:
                        floor = max(floor, ev.seq)
                        out = deliver(ev[0], ev[1])
                        if out is not None:
                            write(ev[0], out, ev.seq)
                            sent += 1
                    write("resumed", {"missed": sent}, floor)
                    metrics.inc("kontur_sse_resume_total", {"result": "resumed"})
            else:
                write("hello", {}, floor)       # gives the browser an id to come back with
            self.wfile.flush()
            until = time.time() + 3600   # the browser reconnects by itself; bounded so threads do not pile up
            while time.time() < until:
                try:
                    ev = q.get(timeout=15)
                except queue.Empty:
                    self.wfile.write(b": ping\n\n")
                    self.wfile.flush()
                    continue
                if q.lost:      # this page fell behind and lost events: one refresh instead of a wrong picture
                    q.lost = False
                    write("resync", {}, getattr(ev, "seq", floor))
                    self.wfile.flush()
                seq = getattr(ev, "seq", 0)
                if seq and seq <= floor:
                    continue    # already sent from the kept events
                out = deliver(ev[0], ev[1])
                if out is None:
                    continue
                write(ev[0], out, seq)
                self.wfile.flush()
        except (BrokenPipeError, ConnectionResetError, OSError):
            pass
        finally:
            bus.unsubscribe(q)
        return None

    def live(self, query):
        """Server-sent live prices for an open event page (no sign-in needed): outcome prices from the order book
        stream ("price") and, on a crypto round, the coin price from Chainlink ("crypto") and the round's buys
        ("trade": up or down, dollars)."""
        toks = list(dict.fromkeys(t for t in q1(query, "tokens").split(",") if pm.TOKEN.fullmatch(t)))[:40]
        sym = q1(query, "crypto").lower()
        sym = sym if sym in crypto.SYMBOLS else ""
        rnd = q1(query, "round")
        rnd = rnd if crypto.parse(rnd) and crypto.parse(rnd)["symbol"] == sym else ""   # the round's trades ("+ $5")
        if not toks and not sym:
            return self.json(400, {"error": "Нужны исходы или монета"})
        with _live_lock:
            if _live_count[0] >= LIVE_MAX:
                return self.json(503, {"error": "Слишком много открытых живых графиков, попробуйте позже"})
            _live_count[0] += 1
            for t in toks:
                LIVE_TOKENS[t] = LIVE_TOKENS.get(t, 0) + 1
        books.start()
        if _on_books not in books.STREAM.listeners:
            books.STREAM.listeners.append(_on_books)
        books.watch(toks, ttl=120)
        if sym:
            crypto.want(rnd or None)
        q = bus.subscribe(maxsize=512)
        self.close_connection = True
        sent = {}
        trade_second = [0, 0]

        def push(kind, data):
            self.wfile.write(f"event: {kind}\ndata: {json.dumps(data, separators=(',', ':'))}\n\n".encode())

        def refresh():  # the current price of every outcome, when it changed since it was last sent
            for t in toks:
                cur = books.shown(t)
                if cur and cur["p"] is not None and sent.get(t) != cur["p"]:
                    sent[t] = cur["p"]
                    push("price", {"t": t, **cur})
        try:
            self.send_response(200)
            self.send_header("Content-Type", "text/event-stream; charset=utf-8")
            self.send_header("Cache-Control", "no-store")
            self.send_header("X-Accel-Buffering", "no")
            self.end_headers()
            self.wfile.write(b"retry: 3000\n\n")
            refresh()
            self.wfile.flush()
            until, last_tick, last_watch = time.time() + 1800, time.monotonic(), time.monotonic()
            while time.time() < until:
                try:
                    kind, data, _ = q.get(timeout=1)
                except queue.Empty:
                    kind = None
                if kind == "book" and data.get("t") in toks:
                    sent[data["t"]] = data.get("p")
                    push("price", data)
                elif kind == "crypto" and data.get("s") == sym:
                    push("crypto", data)
                elif kind == "trade" and rnd and data.get("e") == rnd:
                    # at a round's start there are ten buys a second; the page shows a few floating up, so at most
                    # TRADES_PER_SECOND of them are sent
                    now_s = int(time.monotonic())
                    if now_s != trade_second[0]:
                        trade_second[:] = [now_s, 0]
                    if trade_second[1] < TRADES_PER_SECOND:
                        trade_second[1] += 1
                        push("trade", data)
                now = time.monotonic()
                if now - last_tick >= 2:          # catches anything the throttle held back, and keeps the line alive
                    refresh()
                    self.wfile.write(b": ping\n\n")
                    last_tick = now
                if now - last_watch >= 30:
                    books.watch(toks, ttl=120)
                    if sym:
                        crypto.want(rnd or None)
                    last_watch = now
                self.wfile.flush()
        except (BrokenPipeError, ConnectionResetError, OSError):
            pass
        finally:
            bus.unsubscribe(q)
            with _live_lock:
                _live_count[0] -= 1
                for t in toks:
                    LIVE_TOKENS[t] -= 1
                    if LIVE_TOKENS[t] <= 0:
                        del LIVE_TOKENS[t]
        return None

    def image(self, query):
        """Same-origin proxy and disk cache for Polymarket pictures (event, outcome and avatar images)."""
        url = q1(query, "u")
        parts = urlsplit(url)
        if parts.scheme != "https" or not IMAGE_HOSTS.fullmatch(parts.netloc or ""):
            return self.json(400, {"error": "Недопустимый адрес картинки"})
        folder = Path(self.server.db_path).parent / "img"
        folder.mkdir(parents=True, exist_ok=True)
        key = hashlib.sha256(url.encode()).hexdigest()
        file = folder / key
        meta = folder / (key + ".type")
        if not file.exists():
            try:
                body, ctype = pm.fetch(url, accept="image/*", raw=True, limit=3_000_000, timeout=10)
            except (pm.UpstreamError, LookupError):
                return self.json(502, {"error": "Картинка недоступна"})
            ctype = ctype.split(";")[0].strip()
            if ctype not in {"image/png", "image/jpeg", "image/webp", "image/gif", "image/avif", "image/svg+xml"}:
                return self.json(415, {"error": "Неизвестный формат картинки"})
            file.write_bytes(body)
            meta.write_text(ctype)
        ctype = meta.read_text() if meta.exists() else "image/png"
        extra = [("Cache-Control", "public, max-age=604800")]
        if ctype == "image/svg+xml":
            extra.append(("Content-Security-Policy", "default-src 'none'; style-src 'unsafe-inline'"))
        return self.send(200, file.read_bytes(), ctype, extra)


USER_EVENTS = {"notify", "autopilot", "copy", "fill", "account", "prices"}
COPY_FIELDS = ("status", "who", "side", "outcome", "title", "amount")
LIVE_TOKENS = {}             # outcome token -> open event pages showing it live
LIVE_MAX = 300
TRADES_PER_SECOND = 5     # round buys sent to one page each second ("+ $5" floating up)               # open live connections at most (each holds a server thread)
_live_lock = threading.Lock()
_live_count = [0]
_book_sent = {}


def _on_books(changed):
    """The order book stream changed these outcomes: tell open event pages their new price (at most 4 times a second;
    the page's own 2-second refresh catches anything held back here)."""
    now = time.monotonic()
    with _live_lock:
        toks = [t for t in changed if t in LIVE_TOKENS and now - _book_sent.get(t, 0) >= 0.25]
        for t in toks:
            _book_sent[t] = now
        if len(_book_sent) > 5000:
            _book_sent.clear()
    for t in toks:
        cur = books.shown(t)
        if cur and cur["p"] is not None:
            bus.publish("book", {"t": t, **cur})


def own_accounts(path, uid):
    db = db_take(path)
    try:
        return {r[0] for r in db.execute("SELECT id FROM accounts WHERE user_id=?", (uid,))}
    finally:
        db_give(path, db)


@metrics.collector
def _live_gauges():
    """Gauges read at scrape time from the parts that keep their own state."""
    out = [("kontur_info", {"version": VERSION}, 1), ("kontur_threads", None, threading.active_count()),
           ("kontur_live_clients", None, bus.listeners())]
    st = stream.status()
    if stream.STREAM is not None:
        out += [("kontur_stream_connected", {"stream": "trades"}, int(bool(st.get("connected")))),
                ("kontur_stream_silent_seconds", {"stream": "trades"}, stream_silence()),
                ("kontur_stream_queue", {"stream": "trades"}, st.get("queue", 0)),
                ("kontur_stream_leaders", None, st.get("leaders", 0)),
                ("kontur_stream_lag_seconds", {"q": "0.5"}, st.get("lag_median")),
                ("kontur_stream_lag_seconds", {"q": "0.9"}, st.get("lag_p90")),
                ("kontur_stream_errors", {"stream": "trades"}, st.get("errors", 0))]
    bk = books.status()
    if books.STREAM is not None:
        out += [("kontur_stream_connected", {"stream": "books"}, int(bool(bk.get("connected")))),
                ("kontur_books_watched", None, bk.get("watched", 0)), ("kontur_books_live", None, bk.get("books", 0))]
    out += [("kontur_upstream_requests", None, net.STATS["requests"]), ("kontur_upstream_reused", None, net.STATS["reused"]),
            ("kontur_upstream_bytes", {"kind": "wire"}, net.STATS["bytes"]),
            ("kontur_upstream_bytes", {"kind": "plain"}, net.STATS["bytes_plain"])]
    out += [("kontur_upstream_route_bytes", {"route": r[0]}, r[2]) for r in net.top_routes(12)]
    out += [("kontur_job_failing", {"job": k}, 1) for w in WORKERS for k in w.errors]
    for path in DB_FILES:
        for suffix in ("", "-wal"):
            try:
                out.append(("kontur_db_bytes", {"file": Path(path).name + suffix}, os.path.getsize(path + suffix)))
            except OSError:
                pass
    return out


DB_FILES = []


class Server(ThreadingHTTPServer):
    daemon_threads = True

    def handle_error(self, request, client_address):
        # A browser or phone dropping a keep-alive connection is normal, not a failure worth a traceback in the log.
        if isinstance(sys.exc_info()[1], (ConnectionResetError, BrokenPipeError, ConnectionAbortedError, TimeoutError)):
            return
        super().handle_error(request, client_address)


def main():
    parser = argparse.ArgumentParser(description="Nebula")
    parser.add_argument("--host", default=os.environ.get("HOST", "127.0.0.1"))
    parser.add_argument("--port", type=int, default=int(os.environ.get("PORT", "8787")))
    parser.add_argument("--db", default=os.environ.get("KONTUR_DB", str(ROOT / "data" / "kontur-v1.sqlite3")))
    parser.add_argument("--no-worker", action="store_true", help="не запускать фоновые задачи")
    parser.add_argument("--role", choices=("web", "compute"), default="web",
                        help="web — сервер, потоки, копирование; compute — тяжёлые расчёты (запускается сам)")
    args = parser.parse_args()
    if os.environ.get("KONTUR_LOG_FORMAT", "").lower() == "json":
        handler = logging.StreamHandler()
        handler.setFormatter(metrics.JsonFormatter())
        logging.basicConfig(level=logging.INFO, handlers=[handler])
    else:
        logging.basicConfig(level=logging.INFO, format="%(asctime)s %(levelname)s %(message)s")
    if args.role == "compute":
        return run_compute(args)
    store.init(args.db)
    DB_FILES.extend([args.db, *store.side_paths(args.db).values()])
    if SKIP_AUTH:
        db = store.connect(args.db)
        try:
            auth.preview_user(db)
        finally:
            db.close()
    server = Server((args.host, args.port), Handler)
    server.db_path = args.db
    stop = threading.Event()
    if not args.no_worker:
        groups = ((FAST, "fast"), (SLOW, "slow")) if procs.single() else ((FAST, "fast"),)
        for group, name in groups:
            w = Worker(args.db, group, name)
            w.start()
            WORKERS.append(w)
        if procs.single():
            for pool in (ScoutPool(args.db), WalletPool(args.db)):
                pool.start()
                WORKERS.append(pool)
        else:
            # 1.40 (П17): the heavy jobs run in their own process; its events come back through the outbox
            reader = procs.Reader(args.db, on_notify=push.poke)
            reader.start()
            WORKERS.append(reader)
            argv = [str(ROOT / "app.py"), "--db", args.db]
            threading.Thread(target=procs.watch_compute, args=(argv, stop), name="kontur-supervisor", daemon=True).start()
        books.start()
        stream.start(args.db)
        push.start(args.db)
    print(f"Nebula {VERSION} · http://{args.host}:{args.port}", flush=True)
    try:
        server.serve_forever()
    except KeyboardInterrupt:
        pass
    finally:
        stop.set()
        for w in WORKERS:
            w.stop.set()
        server.server_close()


def run_compute(args):
    """The compute process (1.40, П17): slow jobs and the per-wallet pools, no web server."""
    import signal
    stop = threading.Event()
    signal.signal(signal.SIGTERM, lambda *_: stop.set())
    parent = os.getppid()
    fwd = procs.Forwarder(args.db)
    fwd.start()
    bus.FORWARD = fwd
    workers = [Worker(args.db, SLOW, "slow"), ScoutPool(args.db), WalletPool(args.db)]
    for w in workers:
        w.start()
    LOG.info("compute process: %d slow jobs, scout and wallet pools", len(SLOW))
    try:
        while not stop.wait(2.0):
            if os.getppid() != parent:      # the main process is gone: so is this one
                break
    except KeyboardInterrupt:
        pass
    for w in workers:
        w.stop.set()
    fwd.stop.set()
    return 0


if __name__ == "__main__":
    main()
