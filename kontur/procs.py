"""Two processes instead of one (1.40, wave 3, П17).

Python runs one thread at a time per process (the GIL). Profiling players, trader statistics, the search index and
the history check are heavy on the CPU; in one process with the trade stream they stretch the tail of the copy delay.
So the server starts a second process, «compute», for the slow jobs and the two per-wallet pools. The main process
keeps the web server, the trade and book streams, copying, trading and the fast jobs: they share live data in memory
(books, the event bus), so they stay together.

The processes share the database files (SQLite WAL lets them read and write side by side). Events that the page
must hear about (a notification, the autopilot changed) cross from compute to main through the small `outbox` table:
compute writes, main reads every half second and publishes them on its bus; a notification there also wakes the push
sender, which lives in main.

The main process watches compute and starts it again if it stops (waiting longer after repeated failures). With
KONTUR_PROCESSES=1 everything runs in one process as before.
"""

import logging
import os
import queue
import subprocess
import sys
import threading
import time

from . import jsonx
from . import bus
from . import db as store

LOG = logging.getLogger("kontur.procs")
POLL = 0.5
KEEP = 120            # seconds an event stays in the outbox (main may be restarting meanwhile)
CHILD = {"proc": None, "starts": 0, "since": None, "exit": None}


def single():
    return os.environ.get("KONTUR_PROCESSES", "2").strip() == "1"


# ---------------------------------------------------------------- compute side: bus events go to the outbox

class Forwarder(threading.Thread):
    """In compute: what the jobs publish on the bus is written to the outbox for main."""

    def __init__(self, path):
        super().__init__(name="kontur-outbox-writer", daemon=True)
        self.path = path
        self.q = queue.Queue(maxsize=5000)
        self.stop = threading.Event()

    def __call__(self, kind, data):
        try:
            self.q.put_nowait((kind, data, time.time()))
        except queue.Full:
            pass

    def run(self):
        db = store.connect(self.path)
        while not self.stop.is_set():
            try:
                items = [self.q.get(timeout=1.0)]
            except queue.Empty:
                continue
            while not self.q.empty() and len(items) < 200:
                items.append(self.q.get_nowait())
            try:
                db.executemany("INSERT INTO outbox(kind, data, at) VALUES(?,?,?)",
                               [(k, jsonx.dumps_str(d), at) for k, d, at in items])
            except Exception:  # noqa: BLE001 - a busy database: the hints are dropped, pages also refresh by time
                LOG.warning("outbox write failed", exc_info=True)
        db.close()


# ---------------------------------------------------------------- main side: read the outbox, watch compute

class Reader(threading.Thread):
    def __init__(self, path, on_notify=None):
        super().__init__(name="kontur-outbox-reader", daemon=True)
        self.path = path
        self.on_notify = on_notify
        self.stop = threading.Event()
        self.last = None
        self.errors = {}

    def step(self, db):
        if self.last is None:      # start from now: events written before this process started are old news
            self.last = db.execute("SELECT COALESCE(MAX(id), 0) FROM outbox").fetchone()[0]
        rows = db.execute("SELECT id, kind, data FROM outbox WHERE id > ? ORDER BY id LIMIT 500", (self.last,)).fetchall()
        for oid, kind, data in rows:
            self.last = oid
            payload = jsonx.loads(data)
            bus.publish(kind, payload)
            if kind == "notify" and self.on_notify and payload.get("user_id"):
                self.on_notify(payload["user_id"])
        db.execute("DELETE FROM outbox WHERE at < ?", (time.time() - KEEP,))
        return len(rows)

    def run(self):
        db = store.connect(self.path)
        while not self.stop.is_set():
            try:
                self.step(db)
            except Exception:  # noqa: BLE001
                LOG.warning("outbox read failed", exc_info=True)
            self.stop.wait(POLL)
        db.close()


def start_compute(argv):
    """Start (or start again) the compute process: this same program with --role compute."""
    proc = subprocess.Popen([sys.executable, *argv, "--role", "compute"])
    CHILD.update(proc=proc, starts=CHILD["starts"] + 1, since=time.time(), exit=None)
    LOG.info("compute process started, pid %s", proc.pid)
    return proc


def watch_compute(argv, stop):
    """Keep the compute process running; after quick repeated exits wait longer (up to a minute)."""
    delay = 1.0
    while not stop.is_set():
        proc = CHILD["proc"]
        if proc is None or proc.poll() is not None:
            if proc is not None:
                CHILD["exit"] = proc.returncode
                LOG.warning("compute process stopped with code %s; starting it again in %.0f s", proc.returncode, delay)
                if stop.wait(delay):
                    break
                delay = min(60.0, delay * 2) if time.time() - (CHILD["since"] or 0) < 120 else 1.0
            start_compute(argv)
        stop.wait(2.0)
    proc = CHILD["proc"]
    if proc is not None and proc.poll() is None:
        proc.terminate()
        try:
            proc.wait(10)
        except subprocess.TimeoutExpired:
            proc.kill()


def status():
    proc = CHILD["proc"]
    if single():
        return {"mode": "один процесс"}
    return {"mode": "два процесса", "compute_running": bool(proc and proc.poll() is None), "compute_pid": proc.pid if proc else None,
            "compute_starts": CHILD["starts"], "compute_since": CHILD["since"], "last_exit": CHILD["exit"]}
