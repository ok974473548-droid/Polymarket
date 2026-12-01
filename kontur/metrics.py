"""Service health and metrics (1.38): counters and histograms in memory, the Prometheus text format, health checks.

Only the standard library. Everything is in-process and cheap: an observation is a lock, a dict lookup and a few
additions. `render()` turns the collected numbers plus the gauges of the live parts (trade stream, order books,
background jobs, network) into the text that Prometheus, Grafana Agent or any scraper reads from /metrics.
"""

import json
import logging
import math
import re
import threading
import time

_lock = threading.Lock()
STARTED = time.time()
STARTED_MONO = time.monotonic()

# seconds: from a 2 ms API answer to a 30 s background job
BUCKETS = (0.005, 0.01, 0.025, 0.05, 0.1, 0.25, 0.5, 1.0, 2.5, 5.0, 10.0, 30.0, 60.0)
COPY_BUCKETS = (0.25, 0.5, 0.75, 1.0, 1.25, 1.5, 2.0, 2.5, 3.0, 5.0, 10.0, 30.0, 60.0, 300.0)

HELP = {
    "kontur_http_requests_total": "HTTP-запросы по маршруту, методу и классу ответа",
    "kontur_http_request_seconds": "Время ответа по маршруту",
    "kontur_copy_seconds": "Сделка лидера → копия в базе, по источнику (stream / poll)",
    "kontur_copies_total": "Копии по источнику и итогу",
    "kontur_job_seconds": "Длительность фоновой задачи",
    "kontur_job_runs_total": "Запуски фоновых задач по итогу",
    "kontur_job_last_success_timestamp": "Время последнего успешного запуска задачи",
}
_counters = {}      # (name, labels) -> value
_hists = {}         # (name, labels) -> [buckets, counts, sum, count]
_gauges = {}        # (name, labels) -> value (set directly)
_collectors = []    # callables returning [(name, labels dict, value, help)]
_ID = re.compile(r"/(0x[0-9a-fA-F]{6,}|[0-9]{2,}|[0-9a-f]{16,})(?=/|$)")


def _key(name, labels):
    return name, tuple(sorted((labels or {}).items()))


def inc(name, labels=None, n=1.0):
    k = _key(name, labels)
    with _lock:
        _counters[k] = _counters.get(k, 0.0) + n


def gauge(name, value, labels=None):
    with _lock:
        _gauges[_key(name, labels)] = float(value)


def observe(name, value, labels=None, buckets=BUCKETS):
    if value is None or not math.isfinite(value):
        return
    k = _key(name, labels)
    with _lock:
        h = _hists.get(k)
        if h is None:
            h = _hists[k] = [buckets, [0] * len(buckets), 0.0, 0]
        for i, b in enumerate(h[0]):
            if value <= b:
                h[1][i] += 1
        h[2] += value
        h[3] += 1


def collector(fn):
    """Register a function called at scrape time: returns [(name, labels, value)] for gauges of live state."""
    _collectors.append(fn)
    return fn


def route_label(path):
    """Short, bounded label for a request path: ids collapsed, static files folded into one label."""
    if path.startswith("/api/"):
        return _ID.sub("/:id", path)[:60]
    if path.startswith("/static/"):
        return "/static"
    if path in ("/img", "/healthz", "/metrics", "/sw.js", "/manifest.webmanifest", "/favicon.ico"):
        return path
    return "/page"


def quantile(name, q, labels=None):
    """Approximate quantile from a histogram (upper bound of the bucket holding it); None when empty."""
    with _lock:
        h = _hists.get(_key(name, labels))
        if not h or not h[3]:
            return None
        need = q * h[3]
        for b, c in zip(h[0], h[1]):
            if c >= need:
                return b
        return math.inf


def snapshot(name):
    """[(labels dict, count, sum, p50, p95)] of a histogram family, for /admin and tests."""
    with _lock:
        rows = [(dict(k[1]), h[3], h[2]) for k, h in _hists.items() if k[0] == name]
    return [(lab, n, s, quantile(name, .5, lab), quantile(name, .95, lab)) for lab, n, s in rows]


def gauges(name):
    """[(labels dict, value)] of a gauge family set with gauge()."""
    with _lock:
        return [(dict(k[1]), v) for k, v in _gauges.items() if k[0] == name]


def counters(name):
    with _lock:
        return [(dict(k[1]), v) for k, v in _counters.items() if k[0] == name]


def _fmt_labels(labels):
    if not labels:
        return ""
    parts = []
    for k, v in labels:
        v = str(v).replace("\\", "\\\\").replace("\n", "\\n").replace('"', '\\"')
        parts.append(f'{k}="{v}"')
    return "{" + ",".join(parts) + "}"


def _num(v):
    v = math.nan if v is None else float(v)
    if math.isnan(v):
        return "NaN"
    if math.isinf(v):
        return "+Inf" if v > 0 else "-Inf"
    return str(int(v)) if v.is_integer() and abs(v) < 1e15 else repr(v)


def render():
    """The Prometheus text exposition format (version 0.0.4)."""
    lines, seen = [], set()

    def head(name, kind):
        if name not in seen:
            seen.add(name)
            if name in HELP:
                lines.append(f"# HELP {name} {HELP[name]}")
            lines.append(f"# TYPE {name} {kind}")

    with _lock:
        counters = sorted(_counters.items())
        gauges = dict(_gauges)
        hists = sorted(_hists.items(), key=lambda kv: kv[0])
    for fn in list(_collectors):
        try:
            for name, labels, value in fn():
                gauges[_key(name, labels)] = value
        except Exception:  # noqa: BLE001 - a broken collector must not break the scrape
            logging.getLogger("kontur").exception("metrics collector failed")
    gauges[_key("kontur_uptime_seconds", None)] = time.time() - STARTED
    for (name, labels), v in counters:
        head(name, "counter")
        lines.append(f"{name}{_fmt_labels(labels)} {_num(v)}")
    for (name, labels), v in sorted(gauges.items(), key=lambda kv: kv[0]):
        if v is None:
            continue
        head(name, "gauge")
        lines.append(f"{name}{_fmt_labels(labels)} {_num(v)}")
    for (name, labels), (buckets, counts, total, n) in hists:
        head(name, "histogram")
        for b, c in zip(buckets, counts):
            lines.append(f"{name}_bucket{_fmt_labels(labels + (('le', _num(b)),))} {c}")
        lines.append(f"{name}_bucket{_fmt_labels(labels + (('le', '+Inf'),))} {n}")
        lines.append(f"{name}_sum{_fmt_labels(labels)} {_num(round(total, 6))}")
        lines.append(f"{name}_count{_fmt_labels(labels)} {n}")
    return "\n".join(lines) + "\n"


def reset():
    """Tests only."""
    with _lock:
        _counters.clear()
        _hists.clear()
        _gauges.clear()


# ---------------------------------------------------------------- logs

class JsonFormatter(logging.Formatter):
    """One JSON object per line: time, level, logger, message and the traceback when there is one."""

    def format(self, record):
        out = {"t": round(record.created, 3), "level": record.levelname.lower(), "logger": record.name,
               "msg": record.getMessage(), "thread": record.threadName}
        if record.exc_info:
            out["exc"] = self.formatException(record.exc_info)
        return json.dumps(out, ensure_ascii=False)
