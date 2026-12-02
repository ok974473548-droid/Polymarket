"""In-process event bus: background work publishes small events, the /api/stream (SSE) clients receive them.

Events are hints ("something changed, refresh"), never the data itself. Each listener has a bounded queue; a slow
listener drops events, never blocks — and then knows it missed something (`lost`).

1.38: every event gets a number. The events a signed-in page cares about (RESUMABLE) are also kept for two minutes,
so a page that lost its connection asks «since number N» and gets only what it missed — not a full refresh. The
numbers start again when the server starts; `BOOT` tells a page that its number is from an earlier run.
"""

import collections
import os
import queue
import threading
import time

_lock = threading.Lock()
_subs = set()
RESUMABLE = {"notify", "autopilot", "copy", "fill", "account", "prices"}
KEEP_SECONDS = 120
KEEP_EVENTS = 5000
BOOT = os.urandom(3).hex()
_seq = 0
_ring = collections.deque()     # (seq, kind, data, at) of RESUMABLE events, oldest first
_dropped = 0                    # the highest number no longer kept
FORWARD = None                  # 1.40: in the compute process, events also go to the outbox for the main process


class Event(tuple):
    """(kind, data, at) as before, with its number in .seq."""

    def __new__(cls, kind, data, at, seq):
        ev = tuple.__new__(cls, (kind, data, at))
        ev.seq = seq
        return ev


class Listener(queue.Queue):
    lost = False                # an event did not fit: the page should refresh instead of trusting the stream


def subscribe(maxsize=256):
    q = Listener(maxsize=maxsize)
    with _lock:
        _subs.add(q)
    return q


def unsubscribe(q):
    with _lock:
        _subs.discard(q)


def _trim(now):
    global _dropped
    while _ring and (len(_ring) > KEEP_EVENTS or now - _ring[0][3] > KEEP_SECONDS):
        _dropped = _ring.popleft()[0]


def publish(kind, data=None):
    global _seq
    now = time.time()
    with _lock:
        _seq += 1
        item = Event(kind, data or {}, now, _seq)
        if kind in RESUMABLE:
            _ring.append((_seq, kind, item[1], now))
            _trim(now)
        subs = list(_subs)
    if FORWARD is not None:
        FORWARD(kind, data or {})
    for q in subs:
        try:
            q.put_nowait(item)
        except queue.Full:
            q.lost = True


def event_id(seq):
    return f"{BOOT}.{seq}"


def parse_id(text):
    """'boot.seq' -> seq of this run, or None (absent, malformed or from another run)."""
    boot, _, seq = str(text or "").partition(".")
    return int(seq) if boot == BOOT and seq.isdigit() else None


def current():
    with _lock:
        return _seq


def since(seq):
    """Events after number seq, oldest first; None when some of them are no longer kept (the page must refresh)."""
    with _lock:
        _trim(time.time())
        if seq < _dropped or seq > _seq:
            return None
        return [Event(kind, data, at, s) for s, kind, data, at in _ring if s > seq]


def listeners():
    with _lock:
        return len(_subs)


def reset():
    """Tests only."""
    global _seq, _dropped
    with _lock:
        _ring.clear()
        _seq = _dropped = 0
