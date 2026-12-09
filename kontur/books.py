"""Live order books from the Polymarket CLOB market stream (WebSocket), kept in memory.

Tokens of open positions and orders, and outcomes the user has just quoted, are watched. A book is
served from memory only while the stream is connected and the book's snapshot came on the current
connection; otherwise callers fetch it over REST as before (`get`).
"""

import collections
import json
import logging
import threading
import time

from . import jsonx
from . import compress
from . import polymarket as pm
from .ws import WebSocket, WsError

URL = "wss://ws-subscriptions-clob.polymarket.com/ws/market"
PING_EVERY = 10
STALE_AFTER = 30          # seconds without any message from the stream -> books are not trusted
MAX_TOKENS = 800
TRADES_KEPT = 500         # last trades per token in memory (1.38: the queue model of resting orders)
TAPE_EVERY = 10.0         # seconds between two books of one token on the tape
TAPE_SAME_EVERY = 60.0    # 1.53: an unchanged book is written again after this long
LOG = logging.getLogger("kontur.books")


class BookStream(threading.Thread):
    def __init__(self):
        super().__init__(name="kontur-books", daemon=True)
        self.stop = threading.Event()
        self.lock = threading.Lock()
        self.want = {}            # token -> watch until (monotonic)
        self.sent = set()         # tokens subscribed on the current connection
        self.books = {}           # token -> {"asks": {p: s}, "bids": {p: s}, "at": ts, "gen": n}
        self.gen = 0
        self.connected = False
        self.last_rx = 0.0
        self.stats = {"connects": 0, "messages": 0, "updates": 0, "errors": 0, "error": "", "since": None,
                      "wire": 0, "plain": 0}
        self.listeners = []
        self.trades = {}          # 1.38: token -> deque of (ts, price, size, taker side) — the queue model reads them
        self.recording = {}       # 1.38: token -> until (monotonic): tokens whose books go to the tape
        self.tape = []            # (token, at, kind, data) waiting to be written by the «tape» job
        self.taped = {}           # token -> time of the last book written to the tape
        self.taped_book = {}      # token -> that book
        self.depth = {}           # 1.53: token -> levels per side written to the tape (30 unless asked otherwise)

    # ---------------------------------------------------------------- public
    def watch(self, tokens, ttl=120):
        until = time.monotonic() + ttl
        with self.lock:
            for tok in map(str, tokens):
                if tok in self.want or len(self.want) < MAX_TOKENS:
                    self.want[tok] = max(self.want.get(tok, 0), until)

    def fresh(self, tok):
        tok = str(tok)
        with self.lock:
            b = self.books.get(tok)
            if not b or b["gen"] != self.gen or not self.connected or time.monotonic() - self.last_rx > STALE_AFTER:
                return None
            asks = sorted((p, s) for p, s in b["asks"].items() if s > 0)
            bids = sorted(((p, s) for p, s in b["bids"].items() if s > 0), reverse=True)
            at = b["at"]
        return {"token": tok, "asks": [[p, s] for p, s in asks], "bids": [[p, s] for p, s in bids],
                "min_size": None, "tick": None, "at": at, "live": True}

    def shown(self, tok):
        """Price Polymarket shows for an outcome: the mid of the best bid and ask, or the last trade when the
        spread is wider than 10 cents (then the mid says little). None without a live book."""
        with self.lock:
            b = self.books.get(str(tok))
            if not b or b["gen"] != self.gen or not self.connected:
                return None
            bid = max((p for p, s in b["bids"].items() if s > 0), default=None)
            ask = min((p for p, s in b["asks"].items() if s > 0), default=None)
            last = b.get("last")
        if bid is not None and ask is not None and ask - bid <= 0.10 + 1e-9:
            price = (bid + ask) / 2
        elif last is not None:
            price = last
        else:  # a one-sided book (an outcome close to certain): its only side
            price = (bid + ask) / 2 if bid is not None and ask is not None else bid if bid is not None else ask
        return {"p": round(price, 4) if price is not None else None, "b": bid, "a": ask}

    def status(self):
        with self.lock:
            live = sum(1 for b in self.books.values() if b["gen"] == self.gen)
            ws = getattr(self, "_ws", None)
            return {"connected": self.connected and time.monotonic() - self.last_rx <= STALE_AFTER, "watched": len(self.want),
                    "books": live, **self.stats, "wire": self.stats["wire"] + (ws.rx_wire if ws else 0),
                    "plain": self.stats["plain"] + (ws.rx_plain if ws else 0)}

    # ---------------------------------------------------------------- stream
    def _apply(self, ev):
        kind = ev.get("event_type")
        if kind == "book":
            tok = str(ev.get("asset_id") or "")
            if tok not in self.want:
                return None
            side = {}
            for name in ("asks", "bids"):
                lv = {}
                for x in ev.get(name) or []:
                    p, s = pm.num(x.get("price")), pm.num(x.get("size"))
                    if p is not None and s and 0 < p < 1:
                        lv[p] = s
                side[name] = lv
            ts = (pm.num(ev.get("timestamp")) or time.time() * 1000) / 1000
            prev = self.books.get(tok) or {}
            self.books[tok] = {"asks": side["asks"], "bids": side["bids"], "at": ts, "gen": self.gen, "last": prev.get("last")}
            return tok
        if kind == "last_trade_price":
            tok = str(ev.get("asset_id") or "")
            b = self.books.get(tok)
            p = pm.num(ev.get("price"))
            if b and b["gen"] == self.gen and p is not None and 0 < p < 1:
                b["last"] = p
                size = pm.num(ev.get("size")) or 0.0
                ts = (pm.num(ev.get("timestamp")) or time.time() * 1000) / 1000
                trade = (ts, p, size, str(ev.get("side") or "").upper())
                self.trades.setdefault(tok, collections.deque(maxlen=TRADES_KEPT)).append(trade)
                if tok in self.recording:
                    self.tape.append((tok, ts, "trade", trade[1:]))
                return tok
            return None
        if kind == "price_change":
            ts = (pm.num(ev.get("timestamp")) or time.time() * 1000) / 1000
            changed = None
            for ch in ev.get("price_changes") or []:
                tok = str(ch.get("asset_id") or "")
                b = self.books.get(tok)
                if not b or b["gen"] != self.gen:
                    continue
                p, s = pm.num(ch.get("price")), pm.num(ch.get("size"))
                if p is None or s is None:
                    continue
                levels = b["bids"] if str(ch.get("side")).upper() == "BUY" else b["asks"]
                if s > 0:
                    levels[p] = s
                else:
                    levels.pop(p, None)
                b["at"] = ts
                changed = tok
            return changed
        return None

    def _tape_books(self):
        """A book of each recorded token at most every TAPE_EVERY seconds (called under the lock after a message)."""
        now = time.time()
        for tok in self.recording:
            b = self.books.get(tok)
            if b and b["gen"] == self.gen and now - self.taped.get(tok, 0) >= TAPE_EVERY:
                depth = self.depth.get(tok, 30)
                book = {"a": sorted(b["asks"].items())[:depth], "b": sorted(b["bids"].items(), reverse=True)[:depth]}
                # 1.53: an unchanged book is written again only once a minute (the tape of 20 busy outcomes stays small)
                if book == self.taped_book.get(tok) and now - self.taped.get(tok, 0) < TAPE_SAME_EVERY:
                    continue
                self.taped[tok] = now
                self.taped_book[tok] = book
                self.tape.append((tok, b["at"], "book", book))

    def _subscribe_new(self, ws):
        now = time.monotonic()
        with self.lock:
            for tok in [t for t, until in self.want.items() if until < now]:
                del self.want[tok]
                self.books.pop(tok, None)
            new = [t for t in self.want if t not in self.sent]
            gone = [t for t in self.sent if t not in self.want]
        if new:
            first = not self.sent
            msg = {"assets_ids": new, "type": "market"} if first else {"assets_ids": new, "operation": "subscribe"}
            ws.send(json.dumps(msg))
            self.sent.update(new)
        if gone:
            ws.send(json.dumps({"assets_ids": gone, "operation": "unsubscribe"}))
            self.sent.difference_update(gone)

    def _session(self):
        ws = WebSocket(URL, timeout=15)
        ws.settimeout(2)
        self._ws = ws
        with self.lock:
            self.gen += 1
            self.sent = set()
            self.connected = True
            self.last_rx = time.monotonic()
        self.stats["connects"] += 1
        self.stats["since"] = time.time()
        last_ping = last_sub = 0.0
        try:
            while not self.stop.is_set():
                now = time.monotonic()
                if now - last_sub >= 1.0:
                    self._subscribe_new(ws)
                    last_sub = now
                if now - last_ping >= PING_EVERY:
                    ws.send("PING")
                    last_ping = now
                try:
                    msg = ws.recv()
                except TimeoutError:
                    if time.monotonic() - self.last_rx > STALE_AFTER:
                        raise WsError("Поток стаканов молчит") from None
                    continue
                self.last_rx = time.monotonic()
                if not msg or msg[0] not in "[{":
                    continue
                try:
                    data = jsonx.loads(msg)
                except ValueError:
                    continue
                self.stats["messages"] += 1
                changed = []
                with self.lock:
                    for ev in data if isinstance(data, list) else [data]:
                        if isinstance(ev, dict):
                            tok = self._apply(ev)
                            if tok:
                                changed.append(tok)
                    if self.recording and changed:
                        self._tape_books()
                if changed:
                    self.stats["updates"] += len(changed)
                    for fn in self.listeners:
                        try:
                            fn(changed)
                        except Exception:  # noqa: BLE001 - a listener must not break the stream
                            LOG.exception("book listener failed")
        finally:
            with self.lock:
                self.connected = False
            ws.close()
            self.stats["wire"] += ws.rx_wire
            self.stats["plain"] += ws.rx_plain
            self._ws = None

    def run(self):
        delay = 1.0
        while not self.stop.is_set():
            with self.lock:
                idle = not self.want
            if idle:
                self.stop.wait(1.0)
                continue
            started = time.monotonic()
            try:
                self._session()
            except (OSError, WsError, ValueError) as exc:
                self.stats["errors"] += 1
                self.stats["error"] = str(exc)[:200]
                LOG.info("book stream: %s", exc)
            if time.monotonic() - started > 60:
                delay = 1.0
            self.stop.wait(delay)
            delay = min(30.0, delay * 2)


STREAM = None


def start():
    global STREAM
    if STREAM is None:
        STREAM = BookStream()
        STREAM.start()
    return STREAM


def watch(tokens, ttl=120):
    if STREAM is not None:
        STREAM.watch([str(t) for t in tokens if t], ttl)


def fresh(tok):
    return STREAM.fresh(tok) if STREAM is not None else None


def shown(tok):
    return STREAM.shown(tok) if STREAM is not None else None


_prefetched = {}             # token -> (monotonic time, book) fetched ahead by a copy that is being prepared
_prefetch_lock = threading.Lock()
PREFETCH_TTL = 1.5


def prefetch(tok):
    """Fetch a book over REST now, for a `get` that follows within PREFETCH_TTL seconds (copies fetch the book
    while the market terms are being read, instead of one after the other)."""
    bk = pm.book(tok)
    with _prefetch_lock:
        if len(_prefetched) > 200:
            _prefetched.clear()
        _prefetched[str(tok)] = (time.monotonic(), bk)
    return bk


def get(tok, watch_ttl=None):
    """Book from the live stream when trustworthy, a just-prefetched one, or a REST fetch.

    watch_ttl: keep the token on the live stream for that many seconds (the order ticket a person is looking at).
    """
    bk = fresh(tok)
    if bk:
        return bk
    with _prefetch_lock:
        hit = _prefetched.pop(str(tok), None)
    if hit and time.monotonic() - hit[0] <= PREFETCH_TTL:
        bk = hit[1]
    else:
        bk = pm.book(tok)
    if watch_ttl:
        watch([tok], ttl=watch_ttl)
    return bk


def trades_since(tok, ts):
    """Trades of a token after time ts from the live stream: [(ts, price, size, taker side)]; None without a live
    stream (then nothing is known about trades and the queue model waits)."""
    st = STREAM
    if st is None or not st.connected:
        return None
    with st.lock:
        return [t for t in st.trades.get(str(tok), ()) if t[0] > ts]


def record(tokens, ttl=120, depth=30):
    """Write the books and trades of these tokens to the tape (book_tape) for the next ttl seconds.
    depth: levels per side kept (1.53; resting orders keep 30, the shadow market making 10)."""
    if STREAM is not None:
        until = time.monotonic() + ttl
        with STREAM.lock:
            for tok in map(str, tokens):
                STREAM.recording[tok] = until
                STREAM.depth[tok] = max(depth, STREAM.depth.get(tok, 0))   # resting orders need the full 30
            for tok in [t for t, u in STREAM.recording.items() if u < time.monotonic()]:
                del STREAM.recording[tok]


def flush_tape(db, keep_days=14):
    """Write what the stream collected to book_tape (zlib JSON, one row per book or trade); old rows go."""
    if STREAM is None:
        return 0
    with STREAM.lock:
        rows, STREAM.tape = STREAM.tape, []
    if rows:
        db.executemany("INSERT INTO book_tape(token, at, kind, data) VALUES(?,?,?,?)",
                       [(tok, at, kind, compress.pack(json.dumps(data, separators=(",", ":")).encode(), 6)) for tok, at, kind, data in rows])
    db.execute("DELETE FROM book_tape WHERE at < ?", (time.time() - keep_days * 86400,))
    return len(rows)


def replay(db, tok, start=0, end=None):
    """The tape of one token in time order: ("book", at, {"asks": [[p, s]], "bids": [[p, s]]}) or
    ("trade", at, (price, size, side))."""
    for at, kind, blob in db.execute("SELECT at, kind, data FROM book_tape WHERE token=? AND at>=? AND at<=? ORDER BY at, rowid",
                                     (str(tok), start, end if end is not None else 1e18)):
        data = jsonx.loads(compress.unpack(blob))
        if kind == "book":
            yield kind, at, {"asks": [list(x) for x in data["a"]], "bids": [list(x) for x in data["b"]]}
        else:
            yield kind, at, tuple(data)


def status():
    return STREAM.status() if STREAM is not None else {"connected": False, "watched": 0, "books": 0}
