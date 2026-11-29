"""Offline portfolio-summary benchmark on a disposable database, never the user's portfolio.

Run from the repository root:
    PYTHONPATH=.:tests python research/bench_account_summary.py

Compares the data work for the previous three responses with /api/accounts/summary. Timings
exclude HTTP, browser rendering and external network latency; they are not production SLOs.
"""

import gzip
import json
import statistics
import tempfile
import time
from pathlib import Path
from unittest.mock import patch

import app
from kontur import auth, autopilot, copytrade, trading
from kontur import db as store
from kontur import polymarket as pm
from test_autopilot import NOW, store_candidate, wallet


def measure(db, function, response_count, iterations=100):
    times = []
    for _ in range(iterations):
        start = time.perf_counter()
        result = function()
        times.append((time.perf_counter() - start) * 1000)
    statements = []
    db.set_trace_callback(statements.append)
    try:
        result = function()
    finally:
        db.set_trace_callback(None)
    responses = result if response_count > 1 else [result]
    bodies = [json.dumps(item, ensure_ascii=False, allow_nan=False).encode() for item in responses]
    return {"median_ms": round(statistics.median(times), 3), "p95_ms": round(sorted(times)[94], 3),
            "sql_statements": len(statements), "json_bytes": sum(len(body) for body in bodies),
            "gzip_bytes": sum(len(gzip.compress(body, 5)) for body in bodies), "http_requests": response_count}


def run():
    with tempfile.TemporaryDirectory(prefix="nebula-summary-bench-") as folder:
        path = str(Path(folder) / "benchmark.sqlite3")
        store.init(path)
        db = store.connect(path)
        try:
            uid = auth.create_user(db, "benchmark", "benchmark-only-pass")
            main = trading.main_account(db, uid)["id"]
            autopilot.ensure_account(db, uid)
            for i in range(3):
                copytrade.create_profile(db, uid, f"Profile {i}")
            for i in range(32):
                address = wallet(i + 1)
                store_candidate(db, address, name=f"Player {i + 1}")
                state = "active" if i < 20 else "bench"
                db.execute("""INSERT INTO ap_players(user_id,wallet,state,since,active_since,bench_since)
                              VALUES(?,?,?,?,?,?)""", (uid, address, state, NOW - 86400, NOW - 86400, NOW - 172800))
            with patch.object(pm, "fetch", side_effect=AssertionError("offline benchmark must not contact a source")):
                old = measure(db, lambda: [trading.summary(db, uid, main), copytrade.profiles(db, uid),
                                           autopilot.overview(db, uid)], 3)
                new = measure(db, lambda: app.account_summaries(db, uid), 1)
            return {"fixture": {"accounts": 5, "active_players": 20, "bench_players": 12, "iterations": 100},
                    "before_three_responses": old, "after_one_response": new}
        finally:
            db.close()


if __name__ == "__main__":
    print(json.dumps(run(), ensure_ascii=False, indent=2))
