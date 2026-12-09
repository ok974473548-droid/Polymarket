"""Background jobs, each on its own schedule, sharing one thread and one database connection."""

import json
import logging
import threading
import time
from concurrent.futures import ThreadPoolExecutor
from datetime import datetime, timezone
from urllib.parse import urlencode

from . import jsonx
from . import audit
from . import autopilot
from . import books
from . import copytrade
from . import jobs
from . import metrics
from . import notify
from . import db as store
from . import polymarket as pm
from . import scout
from . import search
from . import state as svc
from . import stream
from . import traders
from . import trading
from .learn import mm

LOG = logging.getLogger("kontur.worker")


def _today():
    return datetime.now(timezone.utc).strftime("%Y-%m-%d")


ROSTER_POLL_S = 15  # 1.49: autopilot players whose buys are copied


def job_copy(db):
    """Data API polling: the fallback for fills the live stream missed (the API itself lags by minutes).

    1.49: on live data a third of the autopilot's copies came from here, 3 minutes late, because players polled every
    2 minutes while the stream ran: the stream does not carry every fill (a player's resting orders filled by others
    do not show). The players whose buys the autopilot copies are now polled every 15 s, the rest as before.
    """
    every = 120 if stream.connected() else 30
    now = time.time()
    due = store.rows(db.execute("""SELECT c.* FROM copy_trades c JOIN accounts a ON a.id=c.account_id JOIN users u ON u.id=a.user_id
                                   WHERE c.paused=0 AND a.paused=0 AND u.blocked=0 AND (c.last_check IS NULL OR c.last_check <
                                     CASE WHEN EXISTS(SELECT 1 FROM ap_players p WHERE p.copy_trade_id=c.id AND p.state='active'
                                                      AND p.frozen=0) THEN ? ELSE ? END)
                                   ORDER BY c.last_check LIMIT 25""", (now - min(every, ROSTER_POLL_S), now - every)))
    for ct in due:
        try:
            copytrade.poll(db, ct)
        except (pm.UpstreamError, LookupError, ValueError) as exc:
            db.execute("UPDATE copy_trades SET last_check=?, last_error=? WHERE id=?", (time.time(), str(exc)[:200], ct["id"]))


_BOOK_POOL = ThreadPoolExecutor(8, thread_name_prefix="kontur-books")


def _one_book(tok):
    try:
        return tok, pm.book(tok)
    except (pm.UpstreamError, LookupError, ValueError):
        return tok, None


def _books(tokens):
    """Order books of many tokens: fresh ones from the live stream, the rest fetched 8 at a time."""
    out = {}
    missing = []
    for tok in tokens:
        bk = books.fresh(tok)
        if bk:
            out[tok] = bk
        else:
            missing.append(tok)
    for tok, bk in _BOOK_POOL.map(_one_book, missing):
        if bk:
            out[tok] = bk
    return out


_last_rest = {}


def _due_without_stream(name, every):
    """With the live book stream up, book jobs run on every tick (memory reads); without it, every `every` seconds."""
    if books.status().get("connected"):
        return True
    now = time.time()
    if now - _last_rest.get(name, 0) < every:
        return False
    _last_rest[name] = now
    return True


def job_watch(db):
    """Keep the live book stream subscribed to the outcomes with resting limit orders (they need depth and an
    instant reaction). Positions are valued from batch mid prices instead: a busy market sends its whole book
    after every trade, which for a few dozen positions is gigabytes a day."""
    tokens = [r[0] for r in db.execute("SELECT DISTINCT token_id FROM orders WHERE status='open'")]
    books.watch(tokens, ttl=120)


def job_orders(db):
    trading.expire_orders(db)
    if not _due_without_stream("orders", 20):
        return
    tokens = [r[0] for r in db.execute("SELECT DISTINCT token_id FROM orders WHERE status='open' LIMIT 200")]
    if tokens:
        books.record(tokens)            # 1.38: their books and trades go to the tape (book_tape)
        trading.match_resting(db, _books(tokens))


def job_mm_watch(db):
    """1.53: choose the outcomes of the shadow market making (hourly) and keep their books and trades on the tape."""
    try:
        mm.pick(db)
    except (pm.UpstreamError, ValueError, LookupError) as exc:
        LOG.warning("mm pick: %s", exc)
    tokens = mm.recorded(db)
    books.watch(tokens, ttl=180)
    books.record(tokens, ttl=180, depth=mm.TAPE_DEPTH)


def job_mm_shadow(db):
    """1.53: replay the new tape through every shadow market-making variant."""
    mm.run(db, budget=90)
    mm.trim_tape(db)


def job_tape(db):
    """1.38: write the collected books and trades of outcomes with resting orders; keep 14 days."""
    books.flush_tape(db)


def _mid(bk):
    bid = bk["bids"][0][0] if bk["bids"] else None
    ask = bk["asks"][0][0] if bk["asks"] else None
    return (bid + ask) / 2 if bid is not None and ask is not None else bid if bid is not None else ask


def job_marks(db):
    """Value open positions at the mid price: books already in memory, then one batch request of mids
    (~45 bytes a token instead of a whole book), and a full book only where the CLOB has no mid."""
    tokens = [r[0] for r in db.execute("""SELECT token_id FROM positions WHERE status='open' AND shares>0.000001
                                          GROUP BY token_id ORDER BY MIN(COALESCE(price_at,0)) LIMIT 500""")]
    marks, rest = {}, []
    for tok in tokens:
        bk = books.fresh(tok)
        if bk:
            marks[tok] = _mid(bk)
        else:
            rest.append(tok)
    if rest:
        try:
            mids = pm.midpoints(rest)
        except (pm.UpstreamError, ValueError):
            mids = {}
        marks.update(mids)
        missing = [t for t in rest if t not in mids]
        for tok, bk in _books(missing[:40]).items():
            marks[tok] = _mid(bk)
    # 1.49: an outcome whose market stopped trading (ended, awaiting resolution) has no book and no mid; until 1.49 its
    # mark aged past RISK_QUOTE_TTL and one such position paused every autopilot buy for hours. Gamma still states the
    # market's price for it, open or closed.
    unpriced = [t for t in tokens if marks.get(t) is None]
    if unpriced:
        marks.update(_gamma_marks(db, unpriced))
    trading.mark_prices(db, marks)
    # The money limit is independent of the ten-minute roster review.
    for uid in autopilot.users(db):
        aid = autopilot.account_id(db, uid)
        if aid:
            with trading.account_lock(aid):
                autopilot.sync_bets(db, uid)
                autopilot.check_risk(db, uid)


def _gamma_marks(db, tokens, limit=40):
    """Prices of outcomes without a book, from Gamma's outcomePrices (open markets first, then closed ones)."""
    want = set(tokens)
    conds = [r[0] for r in db.execute(
        f"SELECT DISTINCT condition_id FROM positions WHERE status='open' AND token_id IN ({','.join('?' * len(want))})",
        list(want)) if r[0]][:limit]
    out, seen = {}, set()
    for closed in (False, True):  # Gamma lists a closed market only when asked for closed ones
        todo = [c for c in conds if c.lower() not in seen]
        for i in range(0, len(todo), 20):
            try:
                markets = pm.markets_by_condition(todo[i:i + 20], closed=closed)
            except (pm.UpstreamError, ValueError):
                continue
            for cond, raw in markets.items():
                c = pm.contract(raw)
                if not c:
                    continue
                seen.add(cond)
                for o in c["outcomes"]:
                    if o["token"] in want and o["price"] is not None:
                        out[o["token"]] = o["price"]
    return out


def job_settle(db):
    conds = [r[0] for r in db.execute("""SELECT DISTINCT condition_id FROM positions WHERE status='open'
                                         UNION SELECT DISTINCT condition_id FROM orders WHERE status='open'""")]
    for i in range(0, len(conds), 20):
        markets = pm.markets_by_condition(conds[i:i + 20], closed=True)
        for cond, raw in markets.items():
            if raw.get("closed"):
                trading.settle(db, cond, raw)


def job_equity(db):
    trading.snapshot_equity(db)


def job_boards(db):
    for cat in traders.BOARDS:
        traders.sync_board(db, cat)


def _wallet_stats(db, wallet):
    try:
        traders.compute_wallet(db, wallet)
    except (pm.UpstreamError, LookupError, ValueError) as exc:
        if db.in_transaction:
            db.execute("ROLLBACK")
        db.execute("UPDATE wallets SET error=?, stats_at=COALESCE(stats_at, ?), priority=0 WHERE wallet=?",
                   (str(exc)[:200], time.time(), wallet))


def job_wallet(db):
    wallet = traders.next_wallet(db)
    if wallet:
        _wallet_stats(db, wallet)


def job_categories(db):
    row = db.execute("SELECT wallet FROM wallet_category_requests ORDER BY at LIMIT 1").fetchone()
    if not row:
        return
    wallet = row[0]
    db.execute("DELETE FROM wallet_category_requests WHERE wallet=?", (wallet,))
    traders.compute_categories(db, wallet)


def job_census(db):
    """Count active, open markets with a keyset scan (one page per run); once a day."""
    st = store.one(db.execute("SELECT * FROM census WHERE id=1"))
    if not st["started"]:
        if st["last_finished"] and time.time() - st["last_finished"] < 86400:
            return
        db.execute("UPDATE census SET started=?, cursor=NULL, seen=0 WHERE id=1", (time.time(),))
        st = store.one(db.execute("SELECT * FROM census WHERE id=1"))
    params = {"active": "true", "closed": "false", "limit": 500, "order": "id", "ascending": "true"}
    if st["cursor"]:
        params["after_cursor"] = st["cursor"]
    raw = pm.fetch(pm.GAMMA + "/markets/keyset?" + urlencode(params), gap=0.3)
    rows = raw.get("markets") if isinstance(raw, dict) else None
    if not isinstance(rows, list):
        raise pm.UpstreamError("Gamma изменила формат списка рынков")
    seen = st["seen"] + sum(1 for r in rows if r.get("active") is True and r.get("closed") is False)
    cursor = raw.get("next_cursor")
    if cursor and rows:
        db.execute("UPDATE census SET cursor=?, seen=? WHERE id=1", (cursor, seen))
    else:
        db.execute("UPDATE census SET cursor=NULL, seen=0, started=NULL, last_count=?, last_finished=? WHERE id=1",
                   (seen, time.time()))
        db.execute("INSERT OR REPLACE INTO series VALUES('markets', ?, ?)", (_today(), seen))


def job_tags(db):
    """Count tags over the top 2,000 active events by 24h volume (one page of 100 per run, daily)."""
    state = jsonx.loads(svc.get(db, "tagscan", "{}"))
    if not state.get("running"):
        if state.get("finished") and time.time() - state["finished"] < 86400:
            return
        state = {"running": True, "cursor": None, "pages": 0, "counts": {}, "labels": {}}
    # only the tags are needed: events without their markets weigh ~75 times less (30 MB -> 0.4 MB a page)
    params = {"active": "true", "closed": "false", "limit": 100, "order": "volume24hr", "ascending": "false",
              "include_markets": "false"}
    if state["cursor"]:
        params["after_cursor"] = state["cursor"]
    raw = pm.fetch(pm.GAMMA + "/events/keyset?" + urlencode(params), gap=0.5)
    events = raw.get("events") if isinstance(raw, dict) else None
    if not isinstance(events, list):
        raise pm.UpstreamError("Gamma изменила формат списка событий")
    for ev in events:
        for t in ev.get("tags") or []:
            if isinstance(t, dict) and t.get("slug"):
                slug = pm.text(t["slug"], 120)
                state["counts"][slug] = state["counts"].get(slug, 0) + 1
                state["labels"][slug] = pm.text(t.get("label"), 120)
    state["pages"] += 1
    state["cursor"] = raw.get("next_cursor")
    if not state["cursor"] or state["pages"] >= 20 or not events:
        rows = sorted(({"slug": k, "label": state["labels"].get(k, k), "count": v} for k, v in state["counts"].items()),
                      key=lambda r: -r["count"])
        svc.put(db, "tags", json.dumps({"rows": rows, "events": state["pages"] * 100, "at": time.time()}))
        state = {"running": False, "finished": time.time()}
    svc.put(db, "tagscan", json.dumps(state))


def job_autopilot(db):
    """Review each user's autopilot every 10 minutes, or right away after a change."""
    for uid in autopilot.users(db):
        aid = autopilot.account_id(db, uid)
        if not aid:
            continue
        autopilot.resume_due(db, uid)   # 1.44: a pause for a while ends by itself
        with trading.account_lock(aid):
            due = svc.ap_get(db, uid, "review_now", 0) == 1
            last = float(svc.ap_get(db, uid, "reviewed", 0) or 0)
            if due or time.time() - last >= autopilot.REVIEW_EVERY:
                autopilot.review(db, uid)
            else:
                autopilot.sync_bets(db, uid)
                autopilot.check_risk(db, uid)


def _scouting(db):
    return svc.get(db, "scout:wanted", "") == "1"


def job_discover(db):
    if _scouting(db):
        scout.discover(db)


def job_rescore(db):
    """Profiles stored by an older version are recomputed from the bets kept (no network), 200 at a time.
    Once nothing is left to recompute, the job stops looking until the metrics version changes again."""
    if not _scouting(db) or svc.get(db, "scout:rescored", "") == str(scout.METRICS_VERSION):
        return
    if not scout.refresh_metrics(db, limit=200):
        svc.put(db, "scout:rescored", str(scout.METRICS_VERSION))


def job_scout(db, skip=()):
    """Profile one wallet; returns it (None when there is nothing to do)."""
    if not _scouting(db):
        return None
    wallet = scout.next_wallet(db, skip)
    if not wallet:
        return None
    _profile(db, wallet)
    return wallet


def _profile(db, wallet):
    try:
        scout.profile_wallet(db, wallet)
    except (pm.UpstreamError, LookupError, ValueError) as exc:
        if db.in_transaction:
            db.execute("ROLLBACK")
        db.execute("UPDATE scout_wallets SET error=?, profiled=?, priority=0 WHERE wallet=?", (str(exc)[:200], time.time(), wallet))


def _measure(name, t0, result):
    """1.38: how long a background job took and how it ended, for /metrics and the jobs panel of /admin."""
    metrics.observe("kontur_job_seconds", time.perf_counter() - t0, {"job": name})
    metrics.inc("kontur_job_runs_total", {"job": name, "result": result})
    if result == "ok":
        metrics.gauge("kontur_job_last_success_timestamp", time.time(), {"job": name})


class JobPool:
    """Several threads of their own for one kind of slow per-wallet work, so it neither waits for nor slows
    the other jobs. Threads share the per-host request pace in polymarket.fetch: more threads hide network
    latency without raising the request rate above 1 / gap per host.

    claim(db, busy) -> item or None picks the next item not held by another thread; work(db, item) does it.
    """

    def __init__(self, path, name, claim, work, threads):
        self.path = path
        self.name = name
        self.claim, self.work = claim, work
        self.count = threads
        self.stop = threading.Event()
        self.errors = {}
        self._busy = set()
        self._lock = threading.Lock()
        self.threads = [threading.Thread(target=self._run, name=f"kontur-{name}-{i}", daemon=True) for i in range(self.count)]

    def start(self):
        for t in self.threads:
            t.start()

    def _claim(self, db):
        with self._lock:
            item = self.claim(db, self._busy)
            if item:
                self._busy.add(item)
            return item

    def _run(self):
        db = store.connect(self.path)
        while not self.stop.is_set():
            item = None
            try:
                item = self._claim(db)
                if item:
                    t0 = time.perf_counter()
                    self.work(db, item)
                    self.errors.pop(self.name, None)
                    _measure(self.name, t0, "ok")
            except Exception:  # noqa: BLE001 - a background job must never kill the thread
                LOG.exception("job %s failed", self.name)
                self.errors[self.name] = "внутренняя ошибка"
                metrics.inc("kontur_job_runs_total", {"job": self.name, "result": "crash"})
                if db.in_transaction:
                    db.execute("ROLLBACK")
            finally:
                if item:
                    with self._lock:
                        self._busy.discard(item)
            if not item:
                self.stop.wait(2.0)
        db.close()


def ScoutPool(path, threads=None):
    """Player scouting for the autopilot (only once the autopilot page was opened)."""
    return JobPool(path, "scout", lambda db, busy: scout.next_wallet(db, busy) if _scouting(db) else None,
                   _profile, threads or scout.THREADS)


def WalletPool(path, threads=None):
    """Statistics of the top-200 traders of every leaderboard tab."""
    return JobPool(path, "wallet", traders.next_wallet, _wallet_stats, threads or traders.THREADS)


def job_calibration(db):
    """Price accuracy (how often a 70¢ outcome comes true) from the stored bets: every 6 hours (1.36)."""
    cur = scout.calibration_of(db)
    if cur and time.time() - cur.get("at", 0) < scout.CALIB_EVERY:
        return
    scout.refresh_calibration(db)


def job_backtest(db):
    """History check for each autopilot user: on request, otherwise twice a day once enough players are profiled."""
    for uid in autopilot.users(db):
        res = autopilot.backtest_result(db, uid)
        asked = svc.ap_get(db, uid, "backtest_req", 0) == 1
        enough = db.execute("SELECT COUNT(*) FROM scout_wallets WHERE metrics IS NOT NULL").fetchone()[0] >= 20
        if asked or (enough and (not res or time.time() - res["now"] > 12 * 3600)):
            autopilot.run_backtest(db, uid)


def job_index_events(db):
    search.index_events_page(db)


def job_index_people(db):
    search.index_people(db)


def job_search_alerts(db):
    search.check_alerts(db)


HEALTH_SILENT = 120     # seconds without a single message from the trade stream before the administrators are told
_health = {"told": False}


def stream_silence():
    """Seconds since the trade stream last received anything; None when the stream is not running here."""
    st = stream.STREAM
    if st is None or not st.leaders:        # nobody to follow: the stream is idle on purpose, not silent
        return None
    since = max(st.last_rx, getattr(st, "idle_at", 0.0)) or metrics.STARTED_MONO
    return max(0.0, time.monotonic() - since)


def job_health(db):
    """1.38: tell the administrators once when the trade stream has been silent for 2 minutes, and once when it is back
    (copies then go only through the Data API fallback, minutes late); and once when a job misses two runs in a row."""
    _jobs_overdue(db)
    silent = stream_silence()
    if silent is None:
        return
    down = silent > HEALTH_SILENT
    if down == _health["told"]:
        return
    admins = [r[0] for r in db.execute("SELECT id FROM users WHERE is_admin=1 AND blocked=0")]
    if down:
        title = f"Поток сделок молчит {int(silent // 60)} мин"
        body = "Копии идут только через запасной опрос Polymarket, с опозданием в минуты. Подробности — /healthz."
    else:
        title, body = "Поток сделок снова работает", "Копирование снова идёт за секунды."
    for uid in admins:
        notify.add(db, uid, "system", title, body, "/admin")
    _health["told"] = down
    LOG.warning("health: %s", title)


_overdue_told = set()


def _jobs_overdue(db, now=None):
    now = now or time.time()
    jobs.refresh_remote(db)          # 1.40: the slow jobs run in the compute process
    late = {j.name for j in jobs.JOBS.values() if j.overdue(now) > 0}
    for name in sorted(late - _overdue_told):
        job = jobs.JOBS[name]
        for (uid,) in db.execute("SELECT id FROM users WHERE is_admin=1 AND blocked=0").fetchall():
            notify.add(db, uid, "system", f"Задача «{job.doc or name}» отстаёт",
                       f"Последний удачный запуск {int((now - (job.last_ok or job.last_start)) // 60)} мин назад при норме раз в "
                       f"{int(job.every)} с. {('Ошибка: ' + job.last_error) if job.last_error else ''}".strip(), "/admin")
        LOG.warning("job %s is overdue", name)
    _overdue_told.intersection_update(late)
    _overdue_told.update(late)


def job_money_check(db):
    """1.38: the money self-check every 6 hours; administrators hear about new errors once."""
    last = db.execute("SELECT MAX(at) FROM money_checks").fetchone()[0]
    if last and time.time() - last < MONEY_CHECK_EVERY:
        return
    result = audit.money_check(db)
    metrics.gauge("kontur_money_errors", result["errors"])
    metrics.gauge("kontur_money_drifts", result["drifts"])
    if audit.record(db, result):
        for (uid,) in db.execute("SELECT id FROM users WHERE is_admin=1 AND blocked=0").fetchall():
            notify.add(db, uid, "system", f"Проверка денег: {result['errors']} расхожд.",
                       "Баланс некоторых счетов не сходится с журналом или сделками. Подробности — в разделе «Администрирование».", "/admin")
        LOG.warning("money check: %s errors", result["errors"])


MONEY_CHECK_EVERY = 6 * 3600

# 1.38: declared jobs (kontur/jobs.py): name, function, every N seconds, budget of one run, thread group
FAST = [
    jobs.declare("copy", job_copy, 5, budget=20, doc="Запасное копирование через Data API"),
    jobs.declare("watch", job_watch, 15, doc="Новые сделки отслеживаемых трейдеров"),
    jobs.declare("orders", job_orders, 2, budget=10, doc="Исполнение стоящих лимитных заявок"),
    jobs.declare("marks", job_marks, 15, doc="Переоценка открытых позиций"),
    jobs.declare("settle", job_settle, 600, budget=120, doc="Погашение разрешённых рынков"),
    jobs.declare("equity", job_equity, 300, doc="Снимок капитала счетов"),
    jobs.declare("autopilot", job_autopilot, 30, budget=60, doc="Пересмотр состава и риска автопилота"),
    jobs.declare("health", job_health, 30, doc="Тревоги: молчащий поток, отстающие задачи"),
    jobs.declare("tape", job_tape, 30, doc="Лента стаканов и сделок для проверки исполнения"),
    jobs.declare("mm_watch", job_mm_watch, 60, budget=30, doc="Тень: рынки для своих заявок, их стаканы на ленту"),
]
SLOW = [
    jobs.declare("boards", job_boards, 900, budget=300, group="slow", doc="Рейтинги трейдеров"),
    jobs.declare("categories", job_categories, 15, budget=120, group="slow", doc="Категории трейдера по запросу"),
    jobs.declare("census", job_census, 4, budget=60, group="slow", doc="Перепись рынков"),
    jobs.declare("tags", job_tags, 8, budget=60, group="slow", doc="Подсчёт тегов"),
    jobs.declare("discover", job_discover, 300, budget=600, group="slow", doc="Поиск новых игроков"),
    jobs.declare("backtest", job_backtest, 120, budget=600, group="slow", doc="Проверка автопилота на истории"),
    jobs.declare("rescore", job_rescore, 60, budget=120, group="slow", doc="Пересчёт профилей по новой формуле"),
    jobs.declare("calibration", job_calibration, 600, budget=300, group="slow", doc="Точность цен"),
    jobs.declare("index_events", job_index_events, 20, budget=120, group="slow", doc="Индекс событий для поиска"),
    jobs.declare("index_people", job_index_people, 600, budget=300, group="slow", doc="Индекс трейдеров для поиска"),
    jobs.declare("search_alerts", job_search_alerts, 60, budget=60, group="slow", doc="Оповещения сохранённых поисков"),
    jobs.declare("mm_shadow", job_mm_shadow, 600, budget=120, group="slow", doc="Тень: свои заявки по ленте стаканов"),
    jobs.declare("money_check", job_money_check, 600, budget=120, group="slow", doc="Проверка денег (раз в 6 часов)"),
]


class Worker(threading.Thread):
    """Runs one group of declared jobs, each when it is due (kontur/jobs.py)."""

    def __init__(self, path, group, name):
        super().__init__(name="kontur-" + name, daemon=True)
        self.path = path
        self.jobs = group
        self.stop = threading.Event()

    @property
    def errors(self):
        return {j.name: j.last_error for j in self.jobs if j.fails}

    def run(self):
        jobs.LOCAL.update(j.group for j in self.jobs)
        db = store.connect(self.path)
        try:
            jobs.load(db, self.jobs)
        except Exception:  # noqa: BLE001 - without the saved state every job simply runs once now
            LOG.exception("job state not loaded")
        while not self.stop.is_set():
            ran = False
            for job in self.jobs:
                if self.stop.is_set():
                    break
                if time.time() < job.next_due:
                    continue
                jobs.run(db, job)
                ran = True
            if db.in_transaction:
                db.execute("ROLLBACK")
            self.stop.wait(0.5 if ran else 1.0)
        db.close()
