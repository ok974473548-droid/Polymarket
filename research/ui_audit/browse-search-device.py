"""Run the native catalogue and search on a dedicated loopback-fixture Android emulator."""
import argparse
from copy import deepcopy
from hashlib import sha256
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
import json
from pathlib import Path
import re
import shlex
from subprocess import CalledProcessError, TimeoutExpired, run, PIPE, STDOUT
from threading import Thread
from time import monotonic, sleep, time
from urllib.parse import parse_qs, urlsplit
from xml.etree import ElementTree

ROOT = Path(__file__).resolve().parents[2]
FIXTURES = ROOT / "android/app/src/test/resources/fixtures"
PACKAGE = "com.kontur.market"


def load(name):
    return json.loads((FIXTURES / (name + ".json")).read_text())


class Fixture:
    def __init__(self):
        self.search = load("search_parity")
        self.home = deepcopy(self.search["home"])
        self.event = load("event")
        self.account = load("accounts")["accounts"][0]
        seeds = load("markets")
        self.rows = [dict(seeds[index % len(seeds)], slug=f"fixture-{index}", title=f"Рынок {index}") for index in range(21)]
        self.watch = [
            {"kind": "tag", "key": "politics", "label": "Политика"},
            {"kind": "trader", "key": "0x0123456789abcdef", "label": "Alpha"},
        ]
        self.calls = []
        self.guest = False

    def reply(self, method, path, query, body):
        self.calls.append({"method": method, "path": path, **({"query": query} if query else {}),
                           **({"body": body} if body is not None else {})})
        match method, path:
            case "GET", "/api/session":
                return {"user": None} if self.guest else {"user": {"id": 1, "username": "Test"}, "account": self.account}
            case "GET", "/api/markets":
                offset = int(query.get("offset", 0))
                return {"data": self.rows[offset:offset + 20], "fetched": int(time())}
            case "GET", "/api/tags":
                return {"events": 1400, "at": int(time()), "rows": [{"slug": "politics", "label": "Политика", "count": 31}]}
            case "GET", "/api/event":
                return {"data": dict(self.event, slug=query["slug"]), "fetched": int(time())}
            case "GET", "/api/trader":
                return {"stats": {"name": "Alpha", "win_rate": 64}, "overall": {"rank": 4, "pnl": 4200}, "networth": 19200}
            case "GET", "/api/watchlist":
                return self.watch
            case "POST", "/api/watchlist":
                self.watch = [row for row in self.watch if (row["kind"], row["key"]) != (body["kind"], body["key"])]
                if body["on"]:
                    self.watch.append(body)
                return {"on": body["on"]}
            case "GET", "/api/search/home":
                return self.home
            case "GET", "/api/search/saved":
                return {"rows": self.home["saved"]}
            case "GET", "/api/search":
                return self.search["result"]
            case "GET", "/api/search/full":
                kind = query.get("kind") or "all"
                group = self.search["result"]["groups"].get(kind, {})
                return dict(self.search["result"], kind=kind, rows=group.get("rows", []),
                            total=group.get("total", len(group.get("rows", []))), sort=query.get("sort", ""))
            case "POST", "/api/search/saved":
                self.home["saved"].append(dict(body, id=16))
                return {"id": 16}
            case "POST", "/api/search/recent/forget":
                if body["kind"] == "query":
                    self.home["recent"] = [query for query in self.home["recent"] if query != body["value"]]
                else:
                    self.home["opened"] = [row for row in self.home["opened"] if row["key"] != body["value"]]
                return {"ok": True}
            case "POST", "/api/search/recent/clear":
                self.home["recent"] = []
                return {"ok": True}
            case "POST", "/api/search/visit":
                return {"ok": True}
            case "GET", "/api/notifications":
                return {"rows": [], "unread": 0}
            case "GET", "/api/home":
                return {"featured": {"data": []}, "volume": {"data": {}}}
            case _:
                if method != "GET":
                    raise ValueError(f"Unsupported test write {path}")
                return []


def serve(fixture):
    class LocalHandler(BaseHTTPRequestHandler):
        def exchange(self):
            request = urlsplit(self.path)
            query = {key: values[0] for key, values in parse_qs(request.query, keep_blank_values=True).items()}
            body = json.loads(self.rfile.read(int(self.headers.get("content-length", "0")))) if self.command == "POST" else None
            try:
                answer = fixture.reply(self.command, request.path, query, body)
                status = 200
            except (ValueError, KeyError) as failure:
                answer, status = {"error": str(failure)}, 400
            data = json.dumps(answer, ensure_ascii=False).encode()
            self.send_response(status)
            self.send_header("Content-Type", "application/json")
            self.send_header("Content-Length", str(len(data)))
            self.end_headers()
            self.wfile.write(data)

        do_GET = do_POST = exchange

        def log_message(self, *args):
            pass

    server = ThreadingHTTPServer(("127.0.0.1", 0), LocalHandler)
    Thread(target=server.serve_forever, daemon=True).start()
    return server


class Device:
    def __init__(self, executable, serial, released_shared_avd, low_resolution):
        if serial != "emulator-5558" and not (serial == "emulator-5556" and released_shared_avd):
            raise ValueError("Use emulator-5558, or explicitly confirm that the test AVD emulator-5556 is released")
        self.executable = executable
        self.serial = serial
        self.low_resolution = low_resolution
        self.original_preferences = None
        self.fixture_port = None

    def write_preferences(self, data):
        self.adb("shell", "run-as", PACKAGE, "sh", "-c", "'cat > shared_prefs/kontur.xml'", stdin=data)

    def restore(self):
        if self.serial != "emulator-5556":
            return
        try:
            if self.original_preferences is not None:
                self.shell("am", "force-stop", PACKAGE, timeout=85)
                self.write_preferences(self.original_preferences)
        finally:
            if self.fixture_port is not None:
                self.adb("reverse", "--remove", f"tcp:{self.fixture_port}")

    def adb(self, *args, timeout=40, stdin=None):
        done = run([self.executable, "-s", self.serial, *map(str, args)], input=stdin,
                   stdout=PIPE, stderr=STDOUT, check=True, timeout=timeout)
        return done.stdout.decode().strip()

    def shell(self, *args, timeout=35):
        return self.adb("shell", *args, timeout=timeout)

    def provision(self, apk, port, already_installed=False):
        deadline = monotonic() + 130
        while monotonic() < deadline:
            try:
                if self.shell("getprop", "sys.boot_completed") == "1":
                    break
            except CalledProcessError:
                pass
            sleep(2)
        else:
            raise TimeoutError("Isolated Android AVD is still starting")
        if already_installed:
            installed = self.shell("pm", "path", PACKAGE, timeout=85).removeprefix("package:")
            installed_sha = self.shell("sha256sum", shlex.quote(installed), timeout=85).split()[0]
            if installed_sha != sha256(apk.read_bytes()).hexdigest():
                raise RuntimeError("Existing APK differs from the requested build")
        else:
            print("Installing APK with non-streamed transfer on the dedicated AVD", flush=True)
            print(self.adb("install", "--no-streaming", "-r", apk, timeout=260), flush=True)
        self.shell("am", "force-stop", PACKAGE, timeout=85)
        self.adb("reverse", f"tcp:{port}", f"tcp:{port}")
        self.fixture_port = port
        self.shell("run-as", PACKAGE, "mkdir", "-p", "shared_prefs")
        base = f"http://127.0.0.1:{port}"
        try:
            existing = self.shell("run-as", PACKAGE, "cat", "shared_prefs/kontur.xml").encode()
        except CalledProcessError:
            existing = b"<map />"
        self.original_preferences = existing
        settings = ElementTree.fromstring(existing)
        server = next((field for field in settings if field.get("name") == "server"), None)
        if server is None:
            server = ElementTree.SubElement(settings, "string", {"name": "server"})
        server.text = base
        self.write_preferences(ElementTree.tostring(settings, encoding="utf-8", xml_declaration=True))
        if base not in self.shell("run-as", PACKAGE, "cat", "shared_prefs/kontur.xml"):
            raise RuntimeError("Refusing to launch with an unverified fixture endpoint")
        if self.low_resolution:
            self.shell("wm", "size", "412x838", timeout=85)
            self.shell("wm", "density", "160", timeout=85)
        self.shell("input", "keyevent", "KEYCODE_WAKEUP")
        self.shell("cmd", "statusbar", "collapse")
        self.shell("wm", "dismiss-keyguard")
        print(f"Fixture API verified at {base}", flush=True)

    def launch(self, route):
        output = self.shell("am", "start", "-n", PACKAGE + "/.MainActivity", "--es", "link", shlex.quote(route), timeout=85)
        if "Error" in output:
            raise RuntimeError(output)

    def nodes(self):
        file = "/data/local/tmp/search-parity.xml"
        for attempt in range(3):
            try:
                message = self.shell("uiautomator", "dump", "--compressed", file)
                if "dumped to" not in message:
                    raise LookupError(message)
                xml = self.adb("exec-out", "cat", file)
                return list(ElementTree.fromstring(xml).iter("node"))
            except (CalledProcessError, TimeoutExpired, ElementTree.ParseError, LookupError):
                if attempt == 2:
                    raise
                sleep(.5)

    def node(self, label, exact=True, seconds=75):
        deadline = monotonic() + seconds
        visible = []
        while monotonic() < deadline:
            try:
                nodes = self.nodes()
            except (LookupError, ElementTree.ParseError, TimeoutExpired):
                sleep(.35)
                continue
            visible = [node.get("text") or node.get("content-desc") for node in nodes
                       if node.get("text") or node.get("content-desc")]
            for node in nodes:
                labels = [node.get("text", ""), node.get("content-desc", "")]
                if any(value == label if exact else label in value for value in labels):
                    if len(re.findall(r"\d+", node.get("bounds", ""))) == 4:
                        return node
            sleep(.3)
        raise LookupError(f"{label!r} not reached. Visible Android labels: {visible}")

    def point(self, label, exact=True, seconds=75):
        match = self.node(label, exact=exact, seconds=seconds)
        left, top, right, bottom = map(int, re.findall(r"\d+", match.get("bounds", "")))
        return (left + right) // 2, (top + bottom) // 2

    def tap(self, label, exact=True):
        self.shell("input", "tap", *self.point(label, exact=exact))

    def back(self):
        self.shell("input", "keyevent", "KEYCODE_BACK")

    def type(self, value):
        self.shell("input", "text", shlex.quote(value))

    def swipe(self, x1, y1, x2, y2, duration=410):
        self.shell("input", "swipe", x1, y1, x2, y2, duration)


def execute(device, fixture, apk, output, scenarios, watch_action_dex, undo_hint):
    width, height = map(int, re.findall(r"(\d+)x(\d+)", device.shell("wm", "size"))[-1])
    density = int(re.findall(r"\d+", device.shell("wm", "density"))[-1])
    api = device.shell("getprop", "ro.build.version.sdk")
    evidence = {"runtime": f"Android AOSP API {api}, {width}×{height} px at {density} dpi",
                "apk_sha256": sha256(apk.read_bytes()).hexdigest(), "scenarios": {}}

    def event(path, predicate=lambda entry: True, seconds=75):
        end = monotonic() + seconds
        while monotonic() < end:
            found = next((entry for entry in reversed(fixture.calls) if entry["path"] == path and predicate(entry)), None)
            if found:
                return found
            sleep(.25)
        raise AssertionError(f"Expected {path} was not observed")

    def browse():
        device.launch("/markets?category=crypto&sort=liquidity")
        event("/api/markets", lambda call: call.get("query", {}) == {"order": "liquidity", "tag": "crypto", "offset": "0"})
        device.node("Рынки Polymarket")
        device.tap("Подобрать рынки фразой")
        device.tap("Найти")
        event("/api/search/full", lambda call: call.get("query", {}).get("q") == "рынки")
        device.node("Сохранить поиск")
        return {"catalogOrder": "liquidity", "category": "crypto", "screenerQuery": "рынки"}

    def tags():
        device.launch("/tags")
        device.tap("Найти тег", exact=False)
        device.type("pol")
        event("/api/tags", lambda call: call.get("query", {}).get("q") == "pol")
        device.back()
        device.tap("Политика")
        event("/api/markets", lambda call: call.get("query", {}).get("tag") == "politics")
        return {"typed": "pol", "destination": "/tags/politics"}

    def watch():
        device.launch("/watchlist?tab=tags")
        device.node("Политика")
        if watch_action_dex is None:
            device.tap("Убрать из избранного", exact=False)
            removed = event("/api/watchlist", lambda call: call.get("body", {}).get("on") is False)
            device.tap("Вернуть")
            restored = event("/api/watchlist", lambda call: call.get("body", {}).get("on") is True, seconds=15)
            return {"remove": removed["body"], "restore": restored["body"]}
        undo_point = tuple(undo_hint)
        star_point = device.point("Убрать из избранного", exact=False)
        print(f"Android taps at star {star_point}, then within the Undo area around {undo_point}", flush=True)
        working_dex = "/data/local/tmp/SearchWatchAction.dex"
        device.adb("push", watch_action_dex, working_dex)
        try:
            device.shell(f"CLASSPATH={working_dex}", "app_process", "/system/bin", "SearchWatchAction", *star_point, *undo_point, timeout=30)
        finally:
            device.shell("rm", working_dex)
        removed = event("/api/watchlist", lambda call: call.get("body", {}).get("on") is False, seconds=15)
        restored = event("/api/watchlist", lambda call: call.get("body", {}).get("on") is True, seconds=15)
        return {"remove": removed["body"], "restore": restored["body"], "firstUndoTapMs": 900,
                "points": {"star": star_point, "undo": undo_point}}

    def search():
        device.launch("/search?q=Trump&kind=events")
        device.node("Trump wins")
        device.tap("Сохранить поиск")
        device.node("Показывать в быстром поиске")
        device.tap("Сохранить")
        saved = event("/api/search/saved", lambda call: call["method"] == "POST")
        assert saved["body"] == {"name": "Trump", "query": "Trump", "kind": "events", "params": {}, "notify": True, "pinned": True}
        device.launch("/search?saved=12")
        opened = event("/api/search/full", lambda call: call.get("query", {}).get("price_max") == "0.2")
        assert opened["query"]["kind"] == "events" and "record" not in opened["query"]
        return {"submit": saved["body"], "reopen": opened["query"]}

    def palette():
        device.launch("/markets")
        device.tap("Поиск рынков и трейдеров")
        device.node("Повторить поиск")
        device.tap("Поиск", exact=False)
        device.type("trump")
        event("/api/search", lambda call: call.get("query", {}).get("q") == "trump")
        device.tap("ещё 65", exact=False)
        full = event("/api/search/full", lambda call: call.get("query", {}).get("q") == "trump" and call["query"].get("kind") == "traders")
        device.node("Alpha")
        return {"entered": "trump", "groupMore": full["query"]}

    def dock():
        device.launch("/markets")
        device.node("Рынки Polymarket")
        labels = ["Главная", "Рынки", "Трейдеры", "Автопилот", "Портфель", "Меню"]

        def geometry(nodes):
            targets = {}
            for label in labels:
                # Android marks the current tab as selected and exposes clicks for the other tabs.
                action = next((node for node in reversed(nodes)
                               if (node.get("clickable") == "true" or node.get("selected") == "true")
                               and any(label in (child.get("content-desc"), child.get("text"))
                                       for child in node.iter("node"))), None)
                if action is None:
                    raise AssertionError(f"Missing navigation target: {label}")
                targets[label] = [int(v) for v in re.findall(r"-?\d+", action.get("bounds"))]
            return targets

        def market_rows(nodes):
            return {node.get("text"): node.get("bounds") for node in nodes
                    if re.fullmatch(r"Рынок \d+", node.get("text", ""))}

        device.node("Рынок 0")
        initial = device.nodes()
        before, rows = geometry(initial), market_rows(initial)
        scale = density / 160
        assert all(right - left >= 48 * scale and bottom - top >= 48 * scale
                   for left, top, right, bottom in before.values()), before
        for _ in range(3):
            device.swipe(round(12 * scale), round(height * .77), round(12 * scale), round(height * .26))
            after = device.nodes()
            assert geometry(after) == before, "Navigation moves or drops an action on scroll"
            scrolled_rows = market_rows(after)
            if scrolled_rows and scrolled_rows != rows:
                break
        else:
            raise AssertionError("Market rows did not move during scrolling")
        return {"visible": labels, "touchBounds": before, "rowsBefore": rows, "rowsAfter": scrolled_rows}

    available = {"browse": browse, "tags": tags, "watch": watch, "search": search, "palette": palette, "dock": dock}
    for name in scenarios or available:
        print(f"Checking {name}", flush=True)
        try:
            evidence["scenarios"][name] = {"passed": True, **available[name]()}
        except CalledProcessError as failure:
            evidence["scenarios"][name] = {"passed": False, "reason": failure.stdout.decode().strip() or str(failure)}
        except Exception as failure:
            evidence["scenarios"][name] = {"passed": False, "reason": str(failure)}
        print(json.dumps(evidence["scenarios"][name], ensure_ascii=False), flush=True)
        evidence["requests"] = [entry for entry in fixture.calls if entry["path"] in
                                {"/api/markets", "/api/tags", "/api/watchlist", "/api/search/full", "/api/search/saved", "/api/search/home", "/api/search"}]
        output.write_text(json.dumps(evidence, ensure_ascii=False, indent=2) + "\n")
    return all(entry["passed"] for entry in evidence["scenarios"].values())


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--apk", required=True, type=Path)
    parser.add_argument("--adb", required=True)
    parser.add_argument("--serial", default="emulator-5558")
    parser.add_argument("--output", required=True, type=Path)
    parser.add_argument("--already-installed", action="store_true")
    parser.add_argument("--released-shared-avd", action="store_true")
    parser.add_argument("--low-resolution", action="store_true")
    parser.add_argument("--watch-action-dex", type=Path)
    parser.add_argument("--undo-point", type=int, nargs=2, default=(565, 1470))
    parser.add_argument("scenario", nargs="*")
    args = parser.parse_args()
    device, fixture = Device(args.adb, args.serial, args.released_shared_avd, args.low_resolution), Fixture()
    with serve(fixture) as server:
        try:
            device.provision(args.apk, server.server_port, args.already_installed)
            return execute(device, fixture, args.apk, args.output, args.scenario, args.watch_action_dex, args.undo_point)
        finally:
            device.restore()


if __name__ == "__main__":
    raise SystemExit(0 if main() else 1)
