"""Mobile header and first-run fixtures served on loopback for browser or Android."""
import argparse
import json
import time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from threading import Lock
from urllib.parse import urlsplit

ROOT = Path(__file__).resolve().parents[2]
SAMPLES = ROOT / "android/app/src/test/resources/fixtures"
accounts = json.loads((SAMPLES / "accounts.json").read_text())
markets = json.loads((SAMPLES / "markets.json").read_text())

def serve(port, setup):
    user = None if setup else "Orion"
    now = int(time.time())
    notes = [
        {"id": i + 1, "title": title, "body": "Тестовая запись", "read": 0, "at": now - i * 60, "link": "/copy-trading"}
        for i, title in enumerate(["Открыта копия", "Копия 2", "Копия 3", "Копия 4", "Копия 5", "Пересмотр состава", "Новое совпадение"])
    ]
    digest = {"since": now - 3600, "copy": 5, "autopilot": 1, "search": 1, "result": -12.35}
    log = []
    lock = Lock()

    def answer(method, path, body):
        nonlocal user, setup
        if path == "/_test/requests":
            return log, 200
        entry = {"method": method, "path": path}
        if method == "POST":
            entry["body"] = {k: v for k, v in body.items() if k not in ("password", "current")}
        log.append(entry)
        unread = sum(n["read"] == 0 for n in notes)
        if path == "/api/session":
            return {"user": {"id": 1, "username": user, "is_admin": True} if user else None, "setup": setup,
                    "account": accounts["accounts"][0] if user else None, "unread": unread}, 200
        if path == "/api/auth/setup" and setup:
            if len(body.get("username", "")) < 3 or len(body.get("password", "")) < 8:
                return {"error": "Проверьте логин и пароль"}, 400
            user, setup = body["username"], False
            return {"ok": True}, 200
        if path == "/api/auth/logout":
            user = None
            return {"ok": True}, 200
        if path == "/api/auth/login" and body.get("password") == "fixture-only":
            user = body["username"]
            return {"ok": True}, 200
        if path == "/api/accounts/summary":
            return accounts, 200
        if path == "/api/notifications":
            return {"rows": notes, "digest": digest if unread else None, "unread": unread}, 200
        if path == "/api/notifications/read":
            for note in notes:
                note["read"] = 1
            return {"ok": True}, 200
        if path == "/api/notifications/hide":
            notes[:] = [n for n in notes if n["id"] != body.get("id")]
            return {"ok": True}, 200
        if path == "/api/home":
            return {"featured": {"data": []}}, 200
        if path == "/api/markets":
            return markets, 200
        if path in ("/api/hot", "/api/watchlist"):
            return [], 200
        return ({}, 200) if method == "GET" else ({"error": "Неизвестный маршрут"}, 404)

    class Handler(BaseHTTPRequestHandler):
        def dispatch(self):
            path = urlsplit(self.path).path
            if path.startswith("/api/") or path == "/_test/requests":
                body = json.loads(self.rfile.read(int(self.headers.get("Content-Length", 0))) or b"{}")
                with lock:
                    data, status = answer(self.command, path, body)
                    raw = json.dumps(data, ensure_ascii=False).encode()
                mime = "application/json"
            else:
                target = (ROOT / path.lstrip("/")).resolve() if path.startswith("/static/") else ROOT / "static/index.html"
                if not target.is_relative_to(ROOT / "static") or not target.is_file():
                    self.send_error(404)
                    return
                import mimetypes
                raw = target.read_bytes().replace(b"{{VERSION}}", b"fixture") if target.suffix == ".html" else target.read_bytes()
                mime = mimetypes.guess_type(str(target))[0] or "application/octet-stream"
                status = 200
            self.send_response(status)
            self.send_header("Content-Type", mime + ("; charset=utf-8" if mime.startswith("text/") else ""))
            self.send_header("Content-Length", str(len(raw)))
            self.end_headers()
            try:
                self.wfile.write(raw)
            except (ConnectionResetError, BrokenPipeError):
                pass
        do_GET = dispatch
        do_POST = dispatch
        def log_message(self, *args):
            pass
    ThreadingHTTPServer(("127.0.0.1", port), Handler).serve_forever()

if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--port", type=int, required=True)
    parser.add_argument("--setup", action="store_true")
    args = parser.parse_args()
    serve(args.port, args.setup)
