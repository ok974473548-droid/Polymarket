"""Background jobs as declared entries (1.38).

A job says what it is: a name, the function, how often it runs, how long one run may take (budget) and which
thread group runs it. The runner keeps for each job: the last start and success, how long it took, how many
times in a row it failed and when it runs next. After a failure the next run waits longer (doubling, up to an
hour) instead of hammering a failing service every few seconds; one success returns it to its usual pace.

The state is kept in the `job_state` table (one row per job, so a restart does not run every job at once),
failures in `job_failures` (the last 200). /admin shows both; a job that misses two of its runs in a row is
reported to the administrators (worker.job_health).
"""

import logging
import time

from . import metrics
from . import polymarket as pm

LOG = logging.getLogger("kontur.jobs")
MAX_BACKOFF = 3600
KEEP_FAILURES = 200
JOBS = {}
LOCAL = set()         # 1.40: groups run by this process; the others' state is read from job_state


class Job:
    __slots__ = ("name", "fn", "every", "budget", "group", "doc", "last_start", "last_ok", "last_seconds", "fails",
                 "next_due", "last_error", "runs", "errors", "slow")

    def __init__(self, name, fn, every, *, budget=None, group="fast", doc=""):
        self.name, self.fn, self.every, self.group = name, fn, float(every), group
        self.budget = float(budget if budget is not None else max(10.0, every))
        self.doc = doc or (fn.__doc__ or "").strip().split("\n")[0]
        self.last_start = self.last_ok = self.last_seconds = None
        self.fails = self.runs = self.errors = self.slow = 0
        self.next_due = 0.0
        self.last_error = ""

    def overdue(self, now=None):
        """Seconds past two missed runs (0 when on time). A job that never succeeded counts from its first start."""
        now = now or time.time()
        since = self.last_ok or self.last_start
        if since is None:
            return 0.0
        late = now - since - (2 * self.every + self.budget)
        return max(0.0, late)

    def view(self, now=None):
        now = now or time.time()
        return {"job": self.name, "group": self.group, "every": self.every, "budget": self.budget, "doc": self.doc,
                "last_start": self.last_start, "last_ok": self.last_ok, "last_seconds": self.last_seconds,
                "fails": self.fails, "next_due": self.next_due, "error": self.last_error or None, "runs": self.runs,
                "errors": self.errors, "slow": self.slow, "overdue": round(self.overdue(now), 1)}


def declare(name, fn, every, **kw):
    job = Job(name, fn, every, **kw)
    if name in JOBS:
        raise ValueError(f"задача {name} уже объявлена")
    JOBS[name] = job
    return job


def load(db, jobs):
    """Pick up where the previous run of the server stopped: no job runs before its time just because of a restart."""
    for name, last_start, last_ok, fails, next_due, last_error, last_seconds in db.execute(
            "SELECT job, last_start, last_ok, fails, next_due, last_error, last_seconds FROM job_state"):
        job = next((j for j in jobs if j.name == name), None)
        if job:
            job.last_start, job.last_ok, job.fails, job.last_error = last_start, last_ok, fails or 0, last_error or ""
            job.last_seconds = last_seconds     # 1.55: the admin panel shows how long the other process's jobs take
            job.next_due = min(next_due or 0, time.time() + job.every * 2)     # a long-gone backoff does not stick


def backoff(job):
    return min(job.every * 2 ** min(job.fails, 12), max(job.every, MAX_BACKOFF))


def run(db, job, now=None):
    """Run one job once and record how it went; never raises. Returns 'ok', 'error' or 'crash'."""
    started = now or time.time()
    job.last_start = started
    t0 = time.perf_counter()
    result, error = "ok", ""
    try:
        job.fn(db)
    except (pm.UpstreamError, LookupError, ValueError) as exc:
        result, error = "error", str(exc)[:200]
        LOG.info("job %s: %s", job.name, exc)
    except Exception as exc:  # noqa: BLE001 - a background job must never kill the thread
        result, error = "crash", f"{type(exc).__name__}: {str(exc)[:160]}"
        LOG.exception("job %s failed", job.name)
    if db.in_transaction:
        db.execute("ROLLBACK")
    seconds = time.perf_counter() - t0
    job.last_seconds = round(seconds, 4)
    job.runs += 1
    if seconds > job.budget:
        job.slow += 1
        LOG.warning("job %s took %.1f s (budget %.0f s)", job.name, seconds, job.budget)
    if result == "ok":
        job.last_ok, job.fails, job.last_error = started, 0, ""
        job.next_due = started + job.every
    else:
        job.errors += 1
        job.fails += 1
        job.last_error = error
        job.next_due = started + backoff(job)
    metrics.observe("kontur_job_seconds", seconds, {"job": job.name})
    metrics.inc("kontur_job_runs_total", {"job": job.name, "result": result})
    if result == "ok":
        metrics.gauge("kontur_job_last_success_timestamp", started, {"job": job.name})
    try:
        db.execute("""INSERT INTO job_state(job, last_start, last_ok, last_seconds, fails, next_due, last_error, updated)
                      VALUES(?,?,?,?,?,?,?,?) ON CONFLICT(job) DO UPDATE SET last_start=excluded.last_start,
                      last_ok=excluded.last_ok, last_seconds=excluded.last_seconds, fails=excluded.fails,
                      next_due=excluded.next_due, last_error=excluded.last_error, updated=excluded.updated""",
                   (job.name, job.last_start, job.last_ok, job.last_seconds, job.fails, job.next_due, job.last_error, time.time()))
        if result != "ok":
            db.execute("INSERT INTO job_failures(job, at, seconds, result, error) VALUES(?,?,?,?,?)",
                       (job.name, started, job.last_seconds, result, error))
            db.execute("""DELETE FROM job_failures WHERE id <= (SELECT id FROM job_failures ORDER BY id DESC LIMIT 1 OFFSET ?)""",
                       (KEEP_FAILURES,))
    except Exception:  # noqa: BLE001 - a busy database must not stop the jobs; the state is written next time
        LOG.debug("job state not saved", exc_info=True)
    return result


def refresh_remote(db):
    """State of the jobs another process runs, from job_state (their counters stay in that process)."""
    load(db, [j for j in JOBS.values() if j.group not in LOCAL])


def failures(db, limit=30):
    return [dict(r) for r in db.execute("SELECT job, at, seconds, result, error FROM job_failures ORDER BY id DESC LIMIT ?", (limit,))]
