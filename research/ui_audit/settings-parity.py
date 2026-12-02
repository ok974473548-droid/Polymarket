"""Replay Settings on loopback fixtures in Chromium or an isolated Android emulator."""

import argparse
import json
import mimetypes
import os
from pathlib import Path
from runpy import run_path
import shlex
from time import sleep, time
from urllib.parse import parse_qs, urlsplit
from xml.etree import ElementTree

ROOT = Path(__file__).resolve().parents[2]
READ_ERRORS = {
    "/api/passkeys": "Фикстура: список ключей недоступен",
    "/api/admin/health": "Фикстура: состояние сервиса недоступно",
    "/api/admin/rum": "Фикстура: показатели скорости недоступны",
}
JOB = "fixture-copy-job"
TIP = "Фикстура: описание фоновой задачи"
KEY = "Ключ фикстуры"

# This script runs inside the APK's private directory. Publish a complete backup atomically
# before replacing any preferences, so an interrupted replay can safely be undone on its next run.
PREFERENCE_TRANSACTION = """set -eu
umask 077
backup=files/settings-parity-preferences
pending=files/settings-parity-preferences.pending
retired=files/settings-parity-preferences.retired
preferences='kontur.xml copy_display.xml kontur.xml.bak copy_display.xml.bak'
restore() {
    if [ -d "$retired" ]; then rm -r "$retired"; fi
    if [ -d "$backup" ]; then
        mkdir -p shared_prefs
        for name in $preferences; do
            if [ -f "$backup/$name" ]; then
                cp "$backup/$name" "shared_prefs/$name.settings-parity-restore"
                mv "shared_prefs/$name.settings-parity-restore" "shared_prefs/$name"
            else
                test -f "$backup/$name.missing"
                rm -f "shared_prefs/$name"
            fi
        done
        mv "$backup" "$retired"
        rm -r "$retired"
    fi
    if [ -d "$pending" ]; then rm -r "$pending"; fi
}
restore
if [ "$1" = begin ]; then
    mkdir -p "$pending"
    for name in $preferences; do
        if [ -f "shared_prefs/$name" ]; then
            cp "shared_prefs/$name" "$pending/$name"
        else
            touch "$pending/$name.missing"
        fi
    done
    mv "$pending" "$backup"
fi
"""


class Fixture:
    def __init__(self):
        self.calls = []
        self.fail_reads = False
        now = int(time())
        self.account = {"id": 1, "kind": "main", "cash": 1234.56, "total": 1234.56,
                        "positions": 0, "invested": 0, "unrealized": 0, "profit": 0}
        self.session = {"user": {"id": 1, "username": "Fixture", "is_admin": True}, "account": self.account}
        self.health = {
            "version": "fixture", "uptime": 120, "threads": 3,
            "stream": {"running": True, "connected": True, "leaders": 2, "silent": 3},
            "copy_delay": {"stream": None}, "csp": {"mode": "enforce", "reports": 2},
            "jobs": [{"job": JOB, "doc": TIP, "overdue": 5, "runs": 1}],
            "failures": [], "money": {"ok": False, "errors": 1, "accounts": 3, "at": now},
        }
        self.rum = {"overall": [{"metric": "nav", "device": "mobile", "p75": 1100, "n": 2, "good": False}],
                    "before": [], "pages": []}
        self.keys = [{"id": "fixture-key", "name": KEY, "created": now - 600}]
        self.money = {"ok": True, "errors": 0, "accounts": 3, "ledger": 18, "at": now - 10}

    def answer(self, method, path, query, body):
        self.calls.append((method, path, query, body))
        if method != "GET":
            return 400, {"error": "Неожиданная запись"}
        if self.fail_reads and path in READ_ERRORS:
            return 503, {"error": READ_ERRORS[path]}
        if path == "/api/admin/money-check":
            assert query == {"run": "1"}, query
            return 200, self.money
        return 200, {
            "/api/session": self.session,
            "/api/passkeys": self.keys,
            "/api/admin/health": self.health,
            "/api/admin/rum": self.rum,
            "/api/account": self.account,
            "/api/accounts/summary": {"accounts": [self.account]},
            "/api/notifications": {"rows": [], "unread": 0},
            "/api/home": {"featured": {"data": []}, "volume": {"data": {}}},
        }.get(path, [])

    def count(self, path):
        return sum(request == path for _, request, _, _ in self.calls)


def browser(fixture):
    from playwright.sync_api import expect, sync_playwright

    origin = "http://127.0.0.1:19791"

    def route(intercepted):
        request = intercepted.request
        url = urlsplit(request.url)
        if f"{url.scheme}://{url.netloc}" != origin:
            return intercepted.abort()
        if url.path.startswith("/api/"):
            query = {key: values[0] for key, values in parse_qs(url.query).items()}
            status, body = fixture.answer(request.method, url.path, query, request.post_data_json)
            return intercepted.fulfill(status=status, json=body)
        if url.path == "/sw.js":
            return intercepted.fulfill(status=404)
        file = ROOT / (url.path[1:] if url.path.startswith("/static/") else "static/index.html")
        if not file.is_file():
            return intercepted.fulfill(status=404)
        mime = "text/javascript" if file.suffix == ".js" else mimetypes.guess_type(file.name)[0]
        body = file.read_bytes().replace(b"{{VERSION}}", b"settings-parity-fixture")
        return intercepted.fulfill(body=body, content_type=mime or "application/octet-stream")

    with sync_playwright() as runtime:
        engine = runtime.chromium.launch(executable_path=os.environ.get("PARITY_CHROMIUM", "/usr/bin/chromium"),
                                         args=["--no-sandbox"])
        def setup(context):
            context.add_init_script("window.EventSource = class extends EventTarget { close() {} }; localStorage.setItem('nb:lock', 'off');")
            context.route("**/*", route)
            page = context.new_page()
            page.set_default_timeout(8000)
            return page

        mobile = engine.new_context(viewport={"width": 412, "height": 838}, is_mobile=True, has_touch=True,
                                    service_workers="block")
        page = setup(mobile)
        fixture.fail_reads = True
        page.goto(origin + "/settings")
        for panel, path in zip(("pk-box", "svc-box", "rum-box"), READ_ERRORS):
            box = page.locator("#" + panel)
            expect(box).to_contain_text(READ_ERRORS[path])
            expect(box.get_by_role("button", name="Повторить")).to_have_count(0)
        fixture.fail_reads = False
        page.reload()
        expect(page.locator("#pk-box")).to_contain_text(KEY)
        expect(page.locator("#rum-box")).to_contain_text("1,1 с")
        expect(page.locator("#pk-box button#pk-add")).to_have_text("Добавить ещё одно устройство")
        page.locator("#mobile [data-mobile-menu]").click()
        mobile_menu = page.get_by_role("dialog", name="Меню")
        expect(mobile_menu.get_by_role("link", name="Настройки")).to_be_visible()
        expect(mobile_menu.locator("[data-passkeys]")).to_have_count(0)
        expect(page.get_by_role("dialog", name="Ключи доступа")).to_have_count(0)
        expect(page.get_by_role("button", name="Добавить ключ этого устройства")).to_have_count(0)
        mobile_menu.get_by_role("button", name="Закрыть").click()
        for selector, indicator in (("privacy", "[data-privacy-state]"), ("haptics", "[data-haptics-state]"), ("density", ".acc-on")):
            button = page.locator(f"#main button[data-{selector}]")
            label = button.locator(indicator)
            old = label.text_content()
            button.click()
            expect(label).to_have_text("выкл" if old == "вкл" else "вкл")
        assert page.evaluate("localStorage.getItem('nb:privacy')") == "on"
        assert page.evaluate("document.documentElement.classList.contains('privacy')")
        assert page.evaluate("document.documentElement.dataset.density") == "dense"
        page.reload()
        expect(page.locator("#main [data-privacy-state]")).to_have_text("вкл")
        expect(page.locator("#main [data-haptics-state]")).to_have_text("выкл")
        expect(page.locator("#main [data-density] .acc-on")).to_have_text("вкл")
        desktop = engine.new_context(viewport={"width": 1260, "height": 950}, service_workers="block",
                                     storage_state=mobile.storage_state())
        page = setup(desktop)
        page.goto(origin + "/settings")
        account_menu = page.get_by_role("button", name="Меню аккаунта")
        account_menu.click()
        expect(page.locator("#top-account-links").get_by_role("link", name="Настройки")).to_be_visible()
        expect(page.locator("[data-passkeys]")).to_have_count(0)
        expect(page.get_by_role("dialog", name="Ключи доступа")).to_have_count(0)
        account_menu.click()
        amount = page.locator(".pf-chip b")
        expect(amount).to_have_css("filter", "blur(8px)")
        amount.dispatch_event("pointerdown", {"pointerType": "mouse"})
        expect(amount).to_have_css("filter", "none")
        amount.dispatch_event("pointerup", {"pointerType": "mouse"})
        expect(amount).to_have_css("filter", "blur(8px)")
        page.locator(f'td[data-tip="{TIP}"]').hover()
        tip = page.get_by_role("tooltip")
        expect(tip).to_be_visible()
        expect(tip).to_have_text(TIP)
        page.locator("h1").hover()
        expect(tip).to_be_hidden()
        page.locator("#svc-money").click()
        expect(page.locator("#svc-box")).to_contain_text("сходится")
        assert fixture.count("/api/admin/money-check") == 1
        engine.close()
    return {"read_errors": "no retry within the panels; reopened successfully", "preferences_reloaded": True,
            "amount_blurred_and_revealed_while_pressed": True, "hover_and_leave": True,
            "manual_money_check": {"run": "1", "requests": 1},
            "passkey_entry": {"settings_add_button": True, "legacy_menu_hooks": 0, "legacy_dialogs": 0}}


def android(fixture, adb, serial, dex, pointer_dex, output, selected):
    tools = run_path(str(ROOT / "research/ui_audit/copy-device.py"))
    server = tools["start_server"](fixture)

    class SettingsDevice(tools["CopyDevice"]):
        def labels(self):
            self.latest_labels = super().labels()
            return self.latest_labels

        def preference_transaction(self, step):
            self.shell("run-as", tools["PACKAGE"], "sh", "-c", shlex.quote(PREFERENCE_TRANSACTION),
                       "settings-parity", step)

        def enter(self, port):
            self.shell("am", "force-stop", tools["PACKAGE"])
            self.transaction_active = True
            self.preference_transaction("begin")
            self.command("reverse", f"tcp:{port}", f"tcp:{port}")
            self.port = port
            self.shell("run-as", tools["PACKAGE"], "mkdir", "-p", "shared_prefs")
            self.shell("run-as", tools["PACKAGE"], "rm", "-f", "shared_prefs/kontur.xml.bak",
                       "shared_prefs/copy_display.xml.bak")
            expected = f"http://127.0.0.1:{port}"
            config = ElementTree.Element("map")
            ElementTree.SubElement(config, "string", {"name": "server"}).text = expected
            for name, value in {"lock": False, "hideMoney": False, "denseLists": False, "vibration": True}.items():
                ElementTree.SubElement(config, "boolean", {"name": name, "value": str(value).lower()})
            self.write_pref("kontur", ElementTree.tostring(config, encoding="unicode"))
            self.write_pref("copy_display", '<map><boolean name="hideCopy" value="false"/></map>')
            active = ElementTree.fromstring(self.shell("run-as", tools["PACKAGE"], "cat", "shared_prefs/kontur.xml"))
            if active.findtext("string[@name='server']") != expected:
                raise RuntimeError("Refusing to launch without a verified local fixture URL")
            size = self.shell("wm", "size").splitlines()[-1].split()[-1]
            self.width, self.height = map(int, size.split("x"))
            self.shell("input", "keyevent", "KEYCODE_WAKEUP")
            path = self.shell("pm", "path", tools["PACKAGE"]).splitlines()[0].removeprefix("package:")
            self.apk_id = self.shell("sha256sum", shlex.quote(path)).split()[0]

        def close(self):
            try:
                if getattr(self, "transaction_active", False):
                    self.shell("am", "force-stop", tools["PACKAGE"])
                    self.preference_transaction("restore")
            finally:
                # Let the shared runner remove only its probe and port, with no host preference copy.
                super().close()

    device = SettingsDevice(adb, serial)
    evidence = {"scenarios": {}}
    errors = {}

    def preference(key):
        contents = device.shell("run-as", tools["PACKAGE"], "cat", "shared_prefs/kontur.xml")
        return ElementTree.fromstring(contents).find(f"boolean[@name='{key}']")

    def visible_state(label, state):
        row = device.find(label, scroll=True)
        _, y = device.center(row)
        return any(item.get("text") == state and abs(device.center(item)[1] - y) < 12 for item in device.latest_labels
                   if item.get("text") == state)

    def prefs():
        device.launch("/portfolio", fresh=True)
        device.find("234,56", substring=True, scroll=True)
        device.launch("/settings", fresh=True)
        device.find(KEY)
        for label, key, saved, display in (
            ("Скрыть суммы", "hideMoney", "true", "вкл"),
            ("Вибрация", "vibration", "false", "выкл"),
            ("Плотные списки", "denseLists", "true", "вкл"),
        ):
            device.tap(label, scroll=True)
            assert visible_state(label, display), label
            assert preference(key).get("value") == saved, key
        device.launch("/settings", fresh=True)
        for label, state in (("Скрыть суммы", "вкл"), ("Вибрация", "выкл"), ("Плотные списки", "вкл")):
            assert visible_state(label, state), label
        device.launch("/portfolio", fresh=True)
        device.find("••••", substring=True, scroll=True)
        assert all("234,56" not in row.get("text", "") for row in device.labels())
        return {"hideMoney": True, "vibration": False, "denseLists": True, "retained_on_restart": True,
                "portfolio_amount_masked": True}

    def reads():
        fixture.fail_reads = True
        before = {path: fixture.count(path) for path in READ_ERRORS}
        device.launch("/settings", fresh=True)
        for message in READ_ERRORS.values():
            device.find(message, scroll=True)
            assert all(row.get("text") != "Повторить" for row in device.latest_labels)
        fixture.fail_reads = False
        device.launch("/settings", fresh=True)
        device.find(KEY)
        device.find("1,1 с", scroll=True)
        after = {path: fixture.count(path) - before[path] for path in READ_ERRORS}
        assert set(after.values()) == {2}, after
        return {"read_requests": after, "inline_retry_buttons": 0, "recovered_after_reopen": True}

    def service():
        fixture.fail_reads = False
        device.launch("/settings", fresh=True)
        device.tap("Проверить деньги", scroll=True)
        node = device.find("сходится", scroll=True)
        assert node.get("text") == "сходится"
        assert fixture.count("/api/admin/money-check") == 1
        return {"query": {"run": "1"}, "requests": 1, "manual_result_overrode_stale_health": True}

    def tooltip():
        if not pointer_dex:
            raise ValueError("Build TraderFixturePointer.java and pass --pointer-dex for hover")
        pointer = "/data/local/tmp/settings-parity-pointer.dex"
        device.command("push", pointer_dex, pointer)

        def count_tip(expected):
            items = [row.get("text", "") for row in device.labels() if TIP in row.get("text", "")]
            assert len(items) == expected, f"Expected {expected} description nodes, found {items!r}"

        try:
            device.launch("/settings", fresh=True)
            x, y = device.point(JOB, substring=True, scroll=True)
            count_tip(1)
            device.shell(f"CLASSPATH={pointer} app_process /system/bin TraderFixturePointer {x} {y}")
            sleep(.5)
            count_tip(2)
            device.shell(f"CLASSPATH={pointer} app_process /system/bin TraderFixturePointer {device.width - 8} 45")
            count_tip(1)
        finally:
            device.shell("rm", "-f", pointer)
        return {"documentation": JOB, "hover": "opened", "pointer_leave": "dismissed"}

    try:
        device.reduce_animation_and_resolution()
        device.shell("wm", "size", "412x980")
        device.tree_dex = "/data/local/tmp/settings-parity-tree.dex"
        device.command("push", dex, device.tree_dex)
        device.enter(server.server_port)
        evidence["apk_sha256"] = device.apk_id
        evidence["viewport"] = f"{device.width}×{device.height}"
        for action in (prefs, reads, service, tooltip):
            name = action.__name__
            if selected and name not in selected:
                continue
            print("Starting", name, flush=True)
            try:
                evidence["scenarios"][name] = action()
                print("Passed", name, flush=True)
            except Exception as error:
                errors[name] = str(error)
                print("Failed", name, error, flush=True)
            if errors:
                evidence["unverified"] = errors
            output.write_text(json.dumps(evidence, ensure_ascii=False, indent=2) + "\n")
    finally:
        try:
            device.close()
        finally:
            try:
                device.restore_display()
            finally:
                server.shutdown()
                server.server_close()
    return int(bool(errors))


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--output", type=Path, required=True)
    modes = parser.add_mutually_exclusive_group(required=True)
    modes.add_argument("--browser", action="store_true")
    modes.add_argument("--adb")
    parser.add_argument("--serial", default="emulator-5556")
    parser.add_argument("--tree-dex", type=Path)
    parser.add_argument("--pointer-dex", type=Path)
    parser.add_argument("--only", nargs="+", choices=["prefs", "reads", "service", "tooltip"])
    args = parser.parse_args()
    fixture = Fixture()
    if args.browser:
        args.output.write_text(json.dumps(browser(fixture), ensure_ascii=False, indent=2) + "\n")
    elif args.tree_dex is None:
        parser.error("--tree-dex is required with --adb")
    else:
        raise SystemExit(android(fixture, args.adb, args.serial, args.tree_dex, args.pointer_dex, args.output, args.only))
