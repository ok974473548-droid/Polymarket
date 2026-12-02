"""Check Copy's Android UI against isolated, stateful HTTP fixtures without taking screenshots."""

import argparse
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
import json
from pathlib import Path
import re
import shlex
from subprocess import CalledProcessError, TimeoutExpired, run
from threading import Thread
from time import sleep
from urllib.parse import parse_qs, urlsplit
from xml.etree import ElementTree

PACKAGE = "com.kontur.market"
PROFILE = 37
WALLET = "0x" + "a" * 40
PROFILE_ROUTE = f"/copy-trading?profile={PROFILE}"
WIZARD_ROUTE = f"/copy-trading/new?account={PROFILE}&leader={WALLET}"


class CopyFixture:
    def __init__(self):
        self.reset()

    def reset(self):
        self.profile = {
            "id": PROFILE, "kind": "copy", "name": "Профиль фикстуры", "total": 500,
            "cash": 400, "positions": 100, "invested": 100, "unrealized": 0, "profit": 0, "paused": False,
        }
        self.main = {"id": 1, "kind": "main", "cash": 2000, "total": 2000}
        self.trade = {
            "id": 9, "account": PROFILE, "leader": WALLET, "leader_name": "Трейдер фикстуры",
            "nickname": "", "sizing": "fixed", "amount": 10, "events": 0, "filled": 0,
            "spent": 0, "received": 0, "paused": False,
        }
        self.has_profile = True
        self.has_trade = True
        self.fail_profile_read = True
        self.fail_trades_read = False
        self.fail_wizard_write = True
        self.calls = []

    def answer(self, method, path, query, body):
        request = {"method": method, "path": path, **({"query": query} if query else {})}
        if body is not None:
            request["body"] = body
        self.calls.append(request)
        if method == "GET":
            if path == "/api/session":
                return 200, {"user": {"id": 1, "username": "Fixture", "is_admin": False}, "account": self.main}
            if path == "/api/copy/profiles":
                if self.fail_profile_read:
                    return 503, {"error": "Проверка: список профилей недоступен"}
                return 200, [self.profile] if self.has_profile else []
            if path == "/api/copy/trades":
                if self.fail_trades_read:
                    return 503, {"error": "Проверка: список копий недоступен"}
                return 200, [self.trade] if self.has_trade else []
            if path == "/api/trader":
                return 200, {"stats": {"name": "Трейдер фикстуры", "win_rate": 52.5}, "overall": {"pnl": 123}}
            if path == "/api/traders":
                return 200, {"rows": [{"wallet": WALLET, "name": "Трейдер фикстуры", "pnl": 123}]}
            if path == "/api/copy/trade":
                return 200, self.trade
            if path == "/api/notifications":
                return 200, {"rows": [], "unread": 0}
            if path == "/api/home":
                return 200, {"featured": {"data": []}, "volume": {"data": {}}}
            return 200, []
        if path in ("/api/account/deposit", "/api/account/withdraw") and body.get("id") == PROFILE:
            if path.endswith("deposit"):
                sleep(1.5)
                value = body["amount"]
            else:
                value = -body["amount"]
                self.main["cash"] -= value
                self.main["total"] -= value
            self.profile["cash"] += value
            self.profile["total"] += value
            return 200, self.profile
        if path == "/api/copy/trade/delete" and body == {"id": 9}:
            self.has_trade = False
            return 200, {"ok": True}
        if path == "/api/copy/profile/delete" and body == {"id": PROFILE}:
            self.has_profile = False
            return 200, {"ok": True}
        if path == "/api/copy/trade":
            sleep(1.8)
            if self.fail_wizard_write:
                return 400, {"error": "Проверка: создание копии отклонено"}
            self.has_trade = True
            self.trade = dict(self.trade, id=12, amount=body["amount"])
            return 200, self.trade
        return 400, {"error": "Неизвестная операция фикстуры"}

    def writes(self, path):
        return [request["body"] for request in self.calls if request["method"] == "POST" and request["path"] == path]


def start_server(fixture):
    class Handler(BaseHTTPRequestHandler):
        def exchange(self):
            uri = urlsplit(self.path)
            if uri.path == "/api/stream":
                self.send_response(200)
                self.send_header("Content-Type", "text/event-stream")
                self.end_headers()
                self.wfile.write(b": local fixture\n\n")
                self.wfile.flush()
                sleep(45)
                return
            query = {key: value[0] for key, value in parse_qs(uri.query, keep_blank_values=True).items()}
            body = json.loads(self.rfile.read(int(self.headers["Content-Length"]))) if self.command == "POST" else None
            status, result = fixture.answer(self.command, uri.path, query, body)
            payload = json.dumps(result, ensure_ascii=False).encode()
            self.send_response(status)
            self.send_header("Content-Type", "application/json")
            self.send_header("Content-Length", str(len(payload)))
            self.end_headers()
            self.wfile.write(payload)

        do_GET = do_POST = exchange

        def log_message(self, *_):
            pass

    server = ThreadingHTTPServer(("127.0.0.1", 0), Handler)
    Thread(target=server.serve_forever, daemon=True).start()
    return server


class CopyDevice:
    def __init__(self, adb, serial):
        if serial not in {"emulator-5560", "emulator-5556"}:
            raise ValueError("Use only the dedicated emulator or the released shared test emulator")
        self.adb = adb
        self.serial = serial
        self.preferences = {}
        self.port = None
        self.tree_dex = None
        self.saved_display = None

    def command(self, *args, content=None, timeout=65):
        return run([self.adb, "-s", self.serial, *map(str, args)], input=content, capture_output=True,
                   check=True, timeout=timeout).stdout.decode().strip()

    def shell(self, *args):
        return self.command("shell", *args)

    def reduce_animation_and_resolution(self):
        size = re.search(r"Override size: (\S+)", self.shell("wm", "size"))
        density = re.search(r"Override density: (\S+)", self.shell("wm", "density"))
        animator = self.shell("settings", "get", "global", "animator_duration_scale")
        self.saved_display = (size[1] if size else "reset", density[1] if density else "reset", animator)
        self.shell("wm", "size", "412x838")
        self.shell("wm", "density", "160")
        self.shell("settings", "put", "global", "animator_duration_scale", "0")

    def restore_display(self):
        if self.saved_display is None:
            return
        size, density, animator = self.saved_display
        self.shell("wm", "size", size)
        self.shell("wm", "density", density)
        if animator == "null":
            self.shell("settings", "delete", "global", "animator_duration_scale")
        else:
            self.shell("settings", "put", "global", "animator_duration_scale", animator)

    def enter(self, port):
        self.port = port
        self.shell("am", "force-stop", PACKAGE)
        self.command("reverse", f"tcp:{port}", f"tcp:{port}")
        self.shell("run-as", PACKAGE, "mkdir", "-p", "shared_prefs")
        for name in ("kontur", "copy_display"):
            try:
                self.preferences[name] = self.shell("run-as", PACKAGE, "cat", f"shared_prefs/{name}.xml")
            except CalledProcessError:
                self.preferences[name] = None
        config = ElementTree.fromstring(self.preferences["kontur"] or "<map/>")
        expected = f"http://127.0.0.1:{port}"
        for attr, value in {"server": expected, "lock": False, "hideMoney": False, "denseLists": False}.items():
            field = next((item for item in config if item.get("name") == attr), None)
            if field is not None:
                config.remove(field)
            if isinstance(value, str):
                ElementTree.SubElement(config, "string", {"name": attr}).text = value
            else:
                ElementTree.SubElement(config, "boolean", {"name": attr, "value": "false"})
        self.write_pref("kontur", ElementTree.tostring(config, encoding="unicode"))
        self.write_pref("copy_display", '<map><boolean name="hideCopy" value="false"/></map>')
        active = ElementTree.fromstring(self.shell("run-as", PACKAGE, "cat", "shared_prefs/kontur.xml"))
        if active.findtext("string[@name='server']") != expected:
            raise RuntimeError("Refusing to launch without a verified local fixture URL")
        dims = re.findall(r"(\d+)x(\d+)", self.shell("wm", "size"))
        self.width, self.height = map(int, dims[-1])
        self.shell("input", "keyevent", "KEYCODE_WAKEUP")
        path = self.shell("pm", "path", PACKAGE).splitlines()[0].removeprefix("package:")
        self.apk_id = self.shell("sha256sum", shlex.quote(path)).split()[0]

    def write_pref(self, name, contents):
        redirect = shlex.quote(f"cat > shared_prefs/{name}.xml")
        self.command("shell", "run-as", PACKAGE, "sh", "-c", redirect, content=contents.encode())

    def close(self):
        try:
            if self.preferences:
                self.shell("am", "force-stop", PACKAGE)
            for name, contents in self.preferences.items():
                if contents is None:
                    self.shell("run-as", PACKAGE, "rm", "-f", f"shared_prefs/{name}.xml")
                else:
                    self.write_pref(name, contents)
        finally:
            if self.tree_dex:
                self.shell("rm", "-f", self.tree_dex)
            if self.port is not None:
                self.command("reverse", "--remove", f"tcp:{self.port}")

    def launch(self, route, fresh=False):
        if fresh:
            self.shell("am", "force-stop", PACKAGE)
        output = self.shell("am", "start", "-n", PACKAGE + "/.MainActivity", "--es", "link", shlex.quote(route))
        if "Error" in output:
            raise RuntimeError(output)

    def labels(self):
        if self.tree_dex:
            try:
                data = self.command("shell", f"CLASSPATH={self.tree_dex} app_process /system/bin CopyUiTree", timeout=18)
            except CalledProcessError as error:
                raise LookupError(error.stderr.decode().strip()) from error
            return list(ElementTree.fromstring(data).iter("node"))
        path = "/data/local/tmp/copy-parity.xml"
        data = self.command("shell", "uiautomator", "dump", "--compressed", path, timeout=25)
        if "dumped to" not in data:
            raise LookupError(data)
        return list(ElementTree.fromstring(self.command("exec-out", "cat", path)).iter("node"))

    def find(self, name, *, substring=False, text_only=False, tries=6, scroll=False, last=False):
        nodes = []
        failure = None
        for _ in range(tries):
            try:
                nodes = self.labels()
            except (LookupError, ElementTree.ParseError, TimeoutExpired, CalledProcessError) as error:
                failure = str(error)
                continue
            labels = {node.get("text", "") for node in nodes}
            if any("isn't responding" in label for label in labels) and "Wait" in labels:
                wait = next(node for node in nodes if node.get("text") == "Wait")
                self.shell("input", "tap", *self.center(wait))
                sleep(1)
                continue
            for node in reversed(nodes) if last else nodes:
                values = [node.get("text", "")]
                if not text_only:
                    values.append(node.get("content-desc", ""))
                if any(name in value if substring else name == value for value in values):
                    if len(re.findall(r"\d+", node.get("bounds", ""))) == 4:
                        return node
            if scroll:
                self.scroll()
            else:
                sleep(.3)
        visible = [n.get("text") or n.get("content-desc") for n in nodes if n.get("text") or n.get("content-desc")]
        raise LookupError(f"{name!r} not in {visible!r}; probe error: {failure!r}")

    def point(self, name, **kwargs):
        return self.center(self.find(name, **kwargs))

    @staticmethod
    def center(node):
        x1, y1, x2, y2 = map(int, re.findall(r"\d+", node.get("bounds", "")))
        return (x1 + x2) // 2, (y1 + y2) // 2

    def tap(self, name, **kwargs):
        self.shell("input", "tap", *self.point(name, **kwargs))

    def key(self, code):
        self.shell("input", "keyevent", code)

    def swipe(self, x1, y1, x2, y2, milliseconds=360):
        self.shell("input", "swipe", x1, y1, x2, y2, milliseconds)

    def scroll(self):
        if self.tree_dex:
            try:
                result = self.command("shell", f"CLASSPATH={self.tree_dex} app_process /system/bin CopyUiTree scroll", timeout=18)
                if result.endswith("true"):
                    return
            except (CalledProcessError, TimeoutExpired):
                pass
        self.swipe(self.width // 2, self.height * 3 // 4, self.width // 2, self.height // 3, 1600)

    def double_tap(self, name, **kwargs):
        x, y = self.point(name, **kwargs)
        self.shell(f"input tap {x} {y}; input tap {x} {y}")

    def hold(self, name, **kwargs):
        x, y = self.point(name, **kwargs)
        self.swipe(x, y, x, y, 3500)

    def assert_absent(self, name):
        assert all(name not in (item.get("text"), item.get("content-desc")) for item in self.labels()), name


def perform(device, fixture, scenario):
    if scenario == "profile-retry":
        device.launch(PROFILE_ROUTE, fresh=True)
        device.find("Проверка: список профилей недоступен")
        retry = device.point("Повторить")
        fixture.fail_profile_read = False
        device.shell("input", "tap", *retry)
        device.find("Капитал профиля")
        assert len([call for call in fixture.calls if call["path"] == "/api/copy/profiles"]) >= 2
        return {"profile_retry": "recovered"}

    fixture.fail_profile_read = False
    if scenario == "trades-error":
        fixture.fail_trades_read = True
        device.launch(PROFILE_ROUTE, fresh=True)
        device.find("Проверка: список копий недоступен", scroll=True)
        device.assert_absent("Повторить")
        return {"trades_error": "shown inline without retry"}

    if scenario == "wizard":
        device.launch(WIZARD_ROUTE, fresh=True)
        device.find("2. Размер сделки")
        device.tap("$25")
        device.tap("Далее", scroll=True)
        device.find("3. Правила")
        device.tap("Назад", text_only=True, scroll=True)
        assert device.find("$25").get("enabled") == "true"
        device.tap("Назад", text_only=True, scroll=True)
        device.find("1. Выберите трейдера")
        device.find(WALLET)
        device.tap("Далее", scroll=True)
        device.find("2. Размер сделки")
        device.tap("Далее", scroll=True)
        device.double_tap("Начать копирование", scroll=True)
        device.find("Проверка: создание копии отклонено", scroll=True)
        calls = fixture.writes("/api/copy/trade")
        assert len(calls) == 1 and calls[0]["amount"] == 25 and calls[0]["account"] == PROFILE, calls
        fixture.fail_wizard_write = False
        device.tap("Начать копирование", scroll=True)
        device.find("Капитал профиля")
        assert fixture.writes("/api/copy/trade") == calls + calls, fixture.writes("/api/copy/trade")
        return {"wizard_back": [3, 2, 1], "amount_preserved": 25, "double_tap_posts": 1, "retry": "opened profile"}

    if scenario == "topup":
        device.launch(PROFILE_ROUTE, fresh=True)
        device.tap("Пополнить")
        device.find("Пополнить виртуальный счёт")
        device.tap("$100")
        device.double_tap("Пополнить", text_only=True)
        device.find("$600,00")
        deposited = fixture.writes("/api/account/deposit")
        assert deposited == [{"id": PROFILE, "amount": 100}], deposited
        return {"capital": [500, 600], "double_tap_posts": deposited}

    if scenario == "withdraw-header":
        device.launch(PROFILE_ROUTE, fresh=True)
        device.tap("Вывести")
        device.find("Вывести с виртуального счёта")
        device.tap("Закрыть")
        device.find("Капитал профиля")
        assert fixture.writes("/api/account/withdraw") == []
        return {"opened_sheet": "Вывести с виртуального счёта", "close_posts": 0}

    if scenario == "withdraw-settings":
        device.launch(PROFILE_ROUTE + "&tab=settings", fresh=True)
        device.tap("Вывести на основной счёт", scroll=True)
        device.find("Вывести с виртуального счёта")
        device.tap("$100")
        device.tap("Удерживайте: вывести")
        assert fixture.writes("/api/account/withdraw") == []
        device.hold("Удерживайте: вывести")
        device.find("$400,00")
        withdrawn = fixture.writes("/api/account/withdraw")
        assert withdrawn == [{"id": PROFILE, "amount": 100}], withdrawn
        assert fixture.profile["total"] == 400 and fixture.main["cash"] == 2100, fixture.profile
        return {"withdraw_posts": withdrawn, "short_tap_posts": 0, "capital": [500, 400]}

    if scenario == "delete-copy":
        device.launch(PROFILE_ROUTE, fresh=True)
        device.tap("Удалить", scroll=True)
        device.find("Удалить копию?")
        device.tap("Отмена")
        device.find("Удалить", scroll=True)
        assert fixture.writes("/api/copy/trade/delete") == []
        device.tap("Удалить")
        device.find("Удалить копию?")
        device.tap("Удалить")
        device.find("Нет копий", scroll=True)
        assert fixture.writes("/api/copy/trade/delete") == [{"id": 9}]
        return {"cancel_writes": 0, "deletion": {"id": 9}, "empty_state": "Нет копий"}

    if scenario == "delete-profile":
        device.launch(PROFILE_ROUTE + "&tab=settings", fresh=True)
        device.tap("Удалить профиль", scroll=True, last=True)
        device.find("Удалить профиль?")
        device.tap("Отмена")
        device.find("Удалить профиль", scroll=True)
        assert fixture.writes("/api/copy/profile/delete") == []
        device.tap("Удалить профиль", scroll=True, last=True)
        device.find("Удалить профиль?")
        device.tap("Удалить")
        device.find("Создайте профиль копирования")
        assert fixture.writes("/api/copy/profile/delete") == [{"id": PROFILE}]
        return {"cancel_writes": 0, "deletion": {"id": PROFILE}, "empty_state": "Создайте профиль копирования"}

    if scenario == "sheet":
        device.launch(PROFILE_ROUTE, fresh=True)
        device.tap("Перевести с основного")
        _, y = device.point("Перевод с основного счёта")
        x = device.width // 2
        device.swipe(x, y, x, min(device.height - 25, y + device.height // 3), 390)
        device.find("Капитал профиля")
        device.assert_absent("Перевод с основного счёта")
        assert fixture.writes("/api/account/transfer") == []
        return {"dismissed_with_touch": True, "transfer_writes": 0}

    raise ValueError(scenario)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--adb", required=True)
    parser.add_argument("--serial", required=True)
    parser.add_argument("--output", type=Path, required=True)
    parser.add_argument("--tree-dex", type=Path, help="Host dex built from CopyUiTree.java")
    parser.add_argument("--fast", action="store_true", help="Temporarily reduce AVD resolution and animation duration")
    parser.add_argument("scenarios", nargs="+", choices=[
        "profile-retry", "trades-error", "topup", "withdraw-header", "withdraw-settings", "wizard",
        "delete-copy", "delete-profile", "sheet",
    ])
    arguments = parser.parse_args()
    results = {}
    failures = {}
    fixture = CopyFixture()
    server = start_server(fixture)
    device = CopyDevice(arguments.adb, arguments.serial)
    try:
        if arguments.fast:
            device.reduce_animation_and_resolution()
        if arguments.tree_dex:
            device.tree_dex = "/data/local/tmp/copy-parity-tree.dex"
            device.command("push", arguments.tree_dex, device.tree_dex)
        device.enter(server.server_port)
        for scenario in arguments.scenarios:
            fixture.reset()
            try:
                print(f"Starting {scenario} on {device.serial}", flush=True)
                results[scenario] = perform(device, fixture, scenario)
                print(f"Passed {scenario}", flush=True)
            except Exception as error:
                failures[scenario] = str(error)
                print(f"Failed {scenario}: {error}", flush=True)
                print("Fixture requests:", fixture.calls[-12:], flush=True)
            evidence = {
                "runtime": f"Android AOSP emulator {device.serial}, {device.width}×{device.height}",
                "apk_sha256": device.apk_id,
                "scenarios": results,
            }
            if failures:
                evidence["unverified"] = failures
            arguments.output.write_text(json.dumps(evidence, indent=2, ensure_ascii=False) + "\n")
    finally:
        try:
            device.close()
        finally:
            try:
                device.restore_display()
            finally:
                server.shutdown()
                server.server_close()
    if failures:
        raise SystemExit(f"Failed scenarios: {list(failures)}")

if __name__ == "__main__":
    main()
