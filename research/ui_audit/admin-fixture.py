"""Loopback-only test accounts for the Android administrator and invitation screen captures."""
import argparse
import json
import threading
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from urllib.parse import parse_qs, urlsplit

FIXTURE = Path(__file__).resolve().parents[2] / "android/app/src/test/resources/fixtures/admin_parity.json"

def serve(port, role):
    sample = json.loads(FIXTURE.read_text())
    log = []
    lock = threading.Lock()
    session = {"role": role, "username": "Orion" if role == "admin" else "Vega"}
    def response(method, url, body):
        path = url.path
        query = {k: v[0] for k, v in parse_qs(url.query).items()}
        if path == "/_test/requests":
            return log, 200
        entry = {"method": method, "path": path}
        if query:
            entry["query"] = query
        if method == "POST":
            entry["body"] = {k:v for k,v in body.items() if k != "password"}
        log.append(entry)
        if path == "/api/session":
            user = None if session["role"] == "guest" else {"id":1, "username":session["username"], "is_admin": session["role"] == "admin"}
            return {"user":user, "account":{"id":1,"cash":1000} if user else None}, 200
        if path == "/api/auth/invite":
            if query.get("token") != sample["issued"]["token"]:
                return {"error":"Срок приглашения истёк"}, 400
            return {"ok": True}, 200
        if path == "/api/auth/register" and method == "POST":
            if session["role"] != "guest" or body.get("invite") != sample["issued"]["token"]:
                return {"error":"Приглашение не работает"}, 400
            if len(body.get("password","")) < 8 or len(body.get("username","")) < 3:
                return {"error":"Проверьте логин и пароль"},400
            session.update(role="member",username=body["username"])
            return {"ok":True}, 200
        if path.startswith("/api/admin/"):
            if session["role"] != "admin":
                return {"error":"Только для администратора"}, 403
            if method == "GET" and path in ("/api/admin/invites","/api/admin/users"):
                return sample[path.split("/")[-1]], 200
            if path == "/api/admin/invite":
                if body.get("days") not in (1,3,7,30):
                    return {"error":"Неверный срок"},400
                sample["invites"].insert(0, {"id":42,"note":body.get("note",""),"status":"open","created":sample["now"],"expires":sample["issued"]["expires"]})
                return sample["issued"], 200
            if path == "/api/admin/invite/revoke":
                for invite in sample["invites"]:
                    if invite["id"] == body.get("id"):
                        invite["status"]="revoked"
                        return {"ok":True},200
            if path in ("/api/admin/user/block", "/api/admin/user/delete"):
                for u in sample["users"]:
                    if u["id"] == body.get("id") and not (u["me"] or u["is_admin"]):
                        if path.endswith("delete"):
                            sample["users"].remove(u)
                        else:
                            u["blocked"] = body["blocked"]
                        return {"ok":True}, 200
            return {"error":"Запись не найдена"}, 404
        if method != "GET":
            return {"error":"Нет тестового обработчика"},404
        return ({"rows":[],"unread":0} if path == "/api/notifications" else []), 200

    class Handler(BaseHTTPRequestHandler):
        def dispatch(self):
            body = json.loads(self.rfile.read(int(self.headers.get("Content-Length", "0"))) or b"{}")
            with lock:
                data, status = response(self.command, urlsplit(self.path), body)
                raw = json.dumps(data, ensure_ascii=False).encode()
            self.send_response(status)
            self.send_header("Content-Type", "application/json; charset=utf-8")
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
    parser=argparse.ArgumentParser()
    parser.add_argument("--port", type=int, required=True)
    parser.add_argument("--role", choices=("admin","member","guest"), required=True)
    args=parser.parse_args()
    serve(args.port,args.role)
