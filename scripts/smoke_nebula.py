"""Local-only end-to-end HTTP check. Uses a new disposable SQLite database.

This never contacts Polymarket or modifies a user's actual portfolio.
"""

import json
import re
import os
import socket
import subprocess
import sys
import tempfile
import time
import urllib.error
import urllib.request
from pathlib import Path


ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT))
from kontur import VERSION


def get(url):
    with urllib.request.urlopen(url, timeout=5) as response:
        return response.status, response.read(), dict(response.headers)


def post(url, payload, origin=None):
    req = urllib.request.Request(
        url, data=json.dumps(payload).encode('utf-8'),
        headers={"Content-Type": "application/json", **({"Origin": origin} if origin else {})},
        method="POST",
    )
    with urllib.request.urlopen(req, timeout=5) as response:
        return json.load(response)


def run():
    with socket.socket() as sock:
        sock.bind(("127.0.0.1", 0))
        port = sock.getsockname()[1]
    url = f"http://127.0.0.1:{port}"
    with tempfile.TemporaryDirectory(prefix="nebula-smoke-") as temp:
        log = open(Path(temp) / "server.log", "wb")
        env = os.environ.copy()
        env["KONTUR_SKIP_AUTH"] = "1"  # Test mode on a disposable DB, never production.
        child = subprocess.Popen(
            [sys.executable, "app.py", "--host", "127.0.0.1", "--port", str(port),
             "--db", str(Path(temp) / "smoke.sqlite3"), "--no-worker"],
            cwd=ROOT, env=env, stdin=subprocess.DEVNULL, stdout=log, stderr=log,
        )
        try:
            for _ in range(70):
                try:
                    status, payload, _ = get(url + "/api/health")
                    if status == 200 and json.loads(payload).get("version") == VERSION:
                        break
                except (OSError, ValueError):
                    pass
                time.sleep(.1)
            else:
                raise AssertionError("Server healthcheck did not become ready")

            main = json.loads(get(url + "/api/account")[1])
            assert main["cash"] == 1000 and main["total"] == 1000
            assert not json.loads(get(url + "/api/copy/profiles")[1])
            profile = post(url + "/api/copy/profile", {"name": "Тестовая стратегия"})
            assert profile["id"] != main["id"]
            post(url + "/api/account/transfer", {"id": profile["id"], "amount": 125})
            paused = post(url + "/api/copy/profile/pause", {"id": profile["id"], "paused": True})
            assert paused["paused"] is True
            main = json.loads(get(url + "/api/account")[1])
            copies = json.loads(get(url + "/api/copy/profiles")[1])
            assert len(copies) == 1 and copies[0]["total"] == 125
            assert main["cash"] == 875 and main["total"] + copies[0]["total"] == 1000
            _, summaries_body, summaries_headers = get(url + "/api/accounts/summary")
            summaries = json.loads(summaries_body)
            assert {a["id"] for a in summaries["accounts"]} == {main["id"], profile["id"]}
            assert sum(a["total"] for a in summaries["accounts"]) == 1000 and summaries["autopilot_account_id"] is None
            assert summaries_headers.get("Cache-Control") == "no-store" and "app;dur=" in summaries_headers.get("Server-Timing", "")

            try:
                post(url + "/api/account/deposit", {"amount": 100}, origin="https://evil.example")
                raise AssertionError("Cross-origin write was accepted")
            except urllib.error.HTTPError as error:
                assert error.code == 403
            assert json.loads(get(url + "/api/account")[1])["cash"] == 875

            for path in ["/", "/portfolio", "/autopilot", "/copy-trading", "/markets", "/traders",
                         "/static/css/nebula-workspace.css", "/static/js/finance.js", "/static/js/pages/portfolio.js"]:
                status, body, _ = get(url + path)
                assert status == 200 and len(body) > 250, (path, status)
            home = get(url + "/")[1].decode()
            # 1.41: the page links one stylesheet bundle (KONTUR_CSS_BUNDLE=0 — the separate files as before)
            assert "/static/css/bundle.css?v=" in home or f"nebula-workspace.css?v={VERSION}" in home
            found = re.search(r'href="(/static/css/bundle\.css\?v=\w+)"', home)
            if found:
                status, body = get(url + found.group(1))[:2]
                assert status == 200 and b"/* nebula-workspace.css */" in body, "bundle"
            print("SMOKE PASS: health, auth preview, transfer, account balances, pause, CSRF, routes, assets")
        finally:
            child.terminate()
            try:
                child.wait(timeout=5)
            except subprocess.TimeoutExpired:
                child.kill()
                child.wait()
            log.close()


if __name__ == "__main__":
    run()
