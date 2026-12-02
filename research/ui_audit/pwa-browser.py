"""Exercise Nebula's real Chromium Service Worker and loopback push API."""

import argparse
import json
import os
from contextlib import closing, contextmanager
from pathlib import Path
from queue import Queue
from subprocess import PIPE, Popen
import sys
from tempfile import TemporaryDirectory
from threading import Thread
from urllib.parse import parse_qs, urlsplit


ROOT = Path(__file__).resolve().parents[2]
NOTICE_TITLE = "Копия тестовой сделки"
NOTICE_BODY = "Фикстура Web Push"
NOTICE_LINK = "/settings?from=fixture-notification"
PUSH_TOKEN = "nebula-loopback-registration"
NOTIFICATIONS = "org.freedesktop.Notifications"
BUS_OBJECT = "/org/freedesktop/Notifications"
BUS_SCHEMA = """<node><interface name="org.freedesktop.Notifications">
 <method name="GetCapabilities"><arg type="as" direction="out"/></method>
 <method name="GetServerInformation"><arg type="s" direction="out"/><arg type="s" direction="out"/>
   <arg type="s" direction="out"/><arg type="s" direction="out"/></method>
 <method name="Notify"><arg type="s" direction="in"/><arg type="u" direction="in"/>
   <arg type="s" direction="in"/><arg type="s" direction="in"/><arg type="s" direction="in"/>
   <arg type="as" direction="in"/><arg type="a{sv}" direction="in"/><arg type="i" direction="in"/>
   <arg type="u" direction="out"/></method>
 <method name="CloseNotification"><arg type="u" direction="in"/></method>
 <signal name="ActionInvoked"><arg type="u"/><arg type="s"/></signal>
 <signal name="NotificationClosed"><arg type="u"/><arg type="u"/></signal>
</interface></node>"""


def notification_adapter():
    """Report native Chromium notifications and activate them on a private D-Bus session."""
    from gi.repository import Gio, GLib

    bus = Gio.bus_get_sync(Gio.BusType.SESSION, None)
    bus.call_sync("org.freedesktop.DBus", "/org/freedesktop/DBus", "org.freedesktop.DBus", "RequestName",
                  GLib.Variant("(su)", (NOTIFICATIONS, 0)), None, Gio.DBusCallFlags.NONE, 3000, None)
    schema = Gio.DBusNodeInfo.new_for_xml(BUS_SCHEMA)
    loop = GLib.MainLoop()
    next_id = 0

    def signal(name, wire, *args):
        bus.emit_signal(None, BUS_OBJECT, NOTIFICATIONS, name, GLib.Variant(wire, args))

    def call(_bus, _sender, _object, _interface, name, parameters, invocation):
        nonlocal next_id
        values = parameters.unpack()
        if name == "GetCapabilities":
            result = GLib.Variant("(as)", (["body", "body-markup", "actions", "persistence"],))
        elif name == "GetServerInformation":
            result = GLib.Variant("(ssss)", ("Fixture", "Nebula", "1", "1.2"))
        elif name == "Notify":
            next_id += 1
            identifier = values[1] or next_id
            print(json.dumps({"id": identifier, "title": values[3], "body": values[4], "actions": values[5]}), flush=True)
            result = GLib.Variant("(u)", (identifier,))
        elif name == "CloseNotification":
            signal("NotificationClosed", "(uu)", values[0], 3)
            result = GLib.Variant("()", ())
        else:
            raise ValueError(name)
        invocation.return_value(result)

    def activate(_stream, _condition):
        command = sys.stdin.readline()
        if not command:
            loop.quit()
            return False
        signal("ActionInvoked", "(us)", int(command), "default")
        return True

    bus.register_object(BUS_OBJECT, schema.interfaces[0], call, None, None)
    GLib.io_add_watch(sys.stdin, GLib.PRIORITY_DEFAULT, GLib.IO_IN | GLib.IO_HUP, activate)
    print(json.dumps({"ready": True}), flush=True)
    loop.run()


def lines(process):
    output = Queue()

    def read():
        for line in process.stdout:
            output.put(line)

    Thread(target=read, daemon=True).start()
    return output


@contextmanager
def chromium_environment(root):
    paths = {key: root / label for key, label in (("XDG_CONFIG_HOME", "config"), ("XDG_DATA_HOME", "data"),
                                                  ("XDG_CACHE_HOME", "cache"), ("XDG_DESKTOP_DIR", "desktop"))}
    for path in paths.values():
        path.mkdir()
    (paths["XDG_DATA_HOME"] / "icons/hicolor").mkdir(parents=True)
    (paths["XDG_CONFIG_HOME"] / "user-dirs.dirs").write_text(f'XDG_DESKTOP_DIR="{paths["XDG_DESKTOP_DIR"]}"\n')
    with Popen(["dbus-daemon", "--session", "--nofork", "--print-address=1"], stdout=PIPE, text=True) as bus:
        try:
            env = {**os.environ, **{key: str(value) for key, value in paths.items()}, "NO_AT_BRIDGE": "1",
                   "DBUS_SESSION_BUS_ADDRESS": lines(bus).get(timeout=10).strip()}
            with Popen(["/usr/bin/python3", str(Path(__file__).resolve()), "--notification-adapter"],
                       stdin=PIPE, stdout=PIPE, env=env, text=True) as adapter:
                try:
                    notifications = lines(adapter)
                    assert json.loads(notifications.get(timeout=10)) == {"ready": True}
                    yield env, adapter, notifications
                finally:
                    adapter.terminate()
        finally:
            bus.terminate()


def fixture_handler(app, commands):
    class Handler(app.Handler):
        def fixture_response(self, payload, mime):
            self.send_response(200)
            self.send_header("Content-Type", mime)
            self.send_header("Content-Length", str(len(payload)))
            self.end_headers()
            self.wfile.write(payload)

        def do_GET(self):
            path = urlsplit(self.path).path
            if path == "/api/home":
                return self.fixture_response(b'{"featured":{"data":[]},"volume":{"data":{}}}', "application/json")
            if path == "/api/markets":
                return self.fixture_response(b'{"data":[]}', "application/json")
            return super().do_GET()

        def do_POST(self):
            if self.path not in ("/test/push-checkin", "/test/push-registration"):
                return super().do_POST()
            body = self.rfile.read(int(self.headers.get("Content-Length", "0")))
            if self.path.endswith("checkin"):
                commands.append("checkin")
                # AndroidCheckinResponse: stats_ok (1), android_id (7), security_token (8).
                payload = b"\x08\x01\x39" + (123).to_bytes(8, "little") + b"\x41" + (456).to_bytes(8, "little")
                mime = "application/x-protobuf"
            else:
                fields = parse_qs(body.decode())
                deleting = "delete" in fields
                commands.append("delete" if deleting else "register")
                payload = b"deleted=fixture" if deleting else f"token={PUSH_TOKEN}".encode()
                mime = "text/plain"
            self.fixture_response(payload, mime)

    return Handler


def install_round_trip(context, cdp, base):
    from playwright.sync_api import Error

    assert cdp.send("Page.getInstallabilityErrors")["installabilityErrors"] == []
    manifest = cdp.send("Page.getAppManifest")
    assert manifest["url"] == base + "/manifest.webmanifest"
    assert json.loads(manifest["data"])["start_url"] == "/?source=app"
    cdp.send("PWA.install", {"manifestId": base + "/", "installUrlOrBundleUrl": base + "/settings"})
    try:
        cdp.send("PWA.getOsAppState", {"manifestId": base + "/"})
        with context.expect_page() as launched:
            cdp.send("PWA.launch", {"manifestId": base + "/"})
        window = launched.value
        window.wait_for_url(base + "/?source=app")
        window.wait_for_load_state("domcontentloaded")
        launch_standalone = window.evaluate("matchMedia('(display-mode: standalone)').matches")
        window.close()
    finally:
        cdp.send("PWA.uninstall", {"manifestId": base + "/"})
    try:
        cdp.send("PWA.getOsAppState", {"manifestId": base + "/"})
    except Error as error:
        assert "unknown web-app manifest id" in str(error).lower(), str(error)
    else:
        raise AssertionError("PWA remained installed")
    return launch_standalone


def test_desktop(context, server, storage, push_module, commands, desktop, notices):
    from playwright.sync_api import expect
    from unittest.mock import patch

    base = server.base
    context.grant_permissions(["notifications"], origin=base)
    page = context.pages[0]
    cdp = context.new_cdp_session(page)
    registrations = {}

    def registrations_changed(event):
        registrations.update({entry["scopeURL"]: entry for entry in event["registrations"] if not entry["isDeleted"]})

    cdp.on("ServiceWorker.workerRegistrationUpdated", registrations_changed)
    cdp.send("ServiceWorker.enable")
    page.goto(base + "/settings")
    expect(page.get_by_role("heading", name="Настройки")).to_be_visible()
    page.wait_for_function("navigator.serviceWorker.controller?.scriptURL.endsWith('/sw.js')")
    registration_id = registrations[base + "/"]["registrationId"]

    toggle = page.locator("#main [data-push]")
    status = toggle.locator("[data-push-state]")
    expect(status).to_have_text("выкл")

    def push_response(path):
        return page.expect_response(lambda result: result.url == base + "/api/push/" + path, timeout=15000)

    registration = "async () => await (await navigator.serviceWorker.ready).pushManager.getSubscription()"
    with push_response("key") as key_reply, push_response("subscribe") as subscribe_reply:
        toggle.click()
    assert key_reply.value.ok and len(key_reply.value.json()["key"]) == 87
    assert subscribe_reply.value.request.method == "POST"
    endpoint = subscribe_reply.value.request.post_data_json["endpoint"]
    assert urlsplit(endpoint).scheme == "https" and endpoint.endswith(PUSH_TOKEN)
    assert page.evaluate(f"async () => (await ({registration})()).endpoint") == endpoint
    policy_status = subscribe_reply.value.status

    if policy_status == 400:
        # Debian Chromium can return its staging hostname. Exercise the actual rejection first,
        # then admit only this fixture token in the private test server for the positive UI cycle.
        assert not push_module.push_host_ok(endpoint)
        assert storage.execute("SELECT COUNT(*) FROM push_subs").fetchone()[0] == 0
        expect(status).to_have_text("вкл")
        with push_response("unsubscribe") as unsubscribe_reply:
            toggle.click()
        assert unsubscribe_reply.value.ok
        expect(status).to_have_text("выкл")
        assert page.evaluate(registration) is None
        original_host_check = push_module.push_host_ok
        with patch.object(push_module, "push_host_ok",
                          side_effect=lambda value: original_host_check(value) or value == endpoint):
            with push_response("subscribe") as subscribe_reply:
                toggle.click()
            assert subscribe_reply.value.ok
            assert subscribe_reply.value.request.post_data_json == {"endpoint": endpoint}
    else:
        assert policy_status == 200

    expect(status).to_have_text("вкл")
    assert storage.execute("SELECT endpoint FROM push_subs").fetchall()[0][0] == endpoint
    def deliver():
        cdp.send("ServiceWorker.deliverPushMessage", {"origin": base, "registrationId": registration_id, "data": ""})
        shown = json.loads(notices.get(timeout=12))
        assert shown["title"] == NOTICE_TITLE and NOTICE_BODY in shown["body"] and " · и ещё 1" in shown["body"]
        assert shown["actions"][0] == "default"
        return shown["id"]

    def activate(identifier):
        desktop.stdin.write(str(identifier) + "\n")
        desktop.stdin.flush()

    identifier = deliver()
    notification = page.evaluate("""async () => {
        const ready = await navigator.serviceWorker.ready;
        return (await ready.getNotifications({tag:'nebula'})).map(value => value.data.link);
    }""")
    assert notification == [NOTICE_LINK]
    activate(identifier)
    page.wait_for_url(base + NOTICE_LINK, timeout=8000)
    expect(page.get_by_role("heading", name="Настройки")).to_be_visible()
    assert len(context.pages) == 1

    page.goto("about:blank")
    identifier = deliver()
    with context.expect_page() as opened:
        activate(identifier)
    page.close()
    page = opened.value
    page.wait_for_url(base + NOTICE_LINK, timeout=8000)
    toggle = page.locator("#main [data-push]")
    status = toggle.locator("[data-push-state]")
    expect(status).to_have_text("вкл")

    with push_response("unsubscribe") as unsubscribe_reply:
        toggle.click()
    assert unsubscribe_reply.value.ok and unsubscribe_reply.value.request.method == "POST"
    assert unsubscribe_reply.value.request.post_data_json == {"endpoint": endpoint}
    expect(status).to_have_text("выкл")
    assert page.evaluate(registration) is None
    assert storage.execute("SELECT COUNT(*) FROM push_subs").fetchone()[0] == 0
    assert "checkin" in commands and "register" in commands
    launch_standalone = install_round_trip(context, context.new_cdp_session(page), base)
    return {"installability_errors": [], "installed_launched_and_uninstalled": True,
            "launch_path": "/?source=app", "standalone_media_query": launch_standalone, "service_worker": "/sw.js",
            "browser_subscribed_and_unsubscribed": True, "provider_host": urlsplit(endpoint).hostname,
            "default_server_subscription_status": policy_status, "fixture_policy_override": policy_status == 400,
            "browser_still_reports_enabled_after_server_rejection": policy_status == 400,
            "site_api": ["GET /api/push/key", "POST /api/push/subscribe", "POST /api/push/unsubscribe"],
            "notification": {"source": "CDP push event in the real Service Worker", "desktop_transport": "private D-Bus",
                             "default_action_reused_existing_tab": True, "default_action_opened_missing_tab": True,
                             "link": NOTICE_LINK}}


def test_mobile_install(browser, server, cookie):
    from playwright.sync_api import expect

    iphone = "Mozilla/5.0 (iPhone; CPU iPhone OS 17_0 like Mac OS X) AppleWebKit/605.1.15 Version/17.0 Mobile/15E148 Safari/604.1"
    context = browser.new_context(viewport={"width": 390, "height": 844}, is_mobile=True, has_touch=True, user_agent=iphone)
    try:
        context.add_init_script("localStorage.setItem('nb:lock','off');")
        context.add_cookies([cookie])
        page = context.new_page()
        page.goto(server.base + "/settings")
        expect(page.locator("#main [data-push-state]")).to_have_text("из приложения")
        page.locator("#main [data-install]").tap()
        instructions = page.get_by_role("dialog", name="Nebula на главный экран")
        expect(instructions).to_be_visible()
        expect(instructions).to_contain_text("Поделиться")
        expect(instructions).to_contain_text("На экран „Домой“")
        instructions.get_by_role("button", name="Закрыть").tap()
        expect(instructions).to_have_count(0)
        page.locator("#main [data-push]").tap()
        expect(instructions).to_be_visible()
        return {"engine": "Chromium with iPhone user agent", "install_and_push_open_safari_instructions": True}
    finally:
        context.close()


def run():
    from playwright.sync_api import sync_playwright
    from unittest.mock import patch

    sys.path[:0] = [str(ROOT), str(ROOT / "tests")]
    import app
    from kontur import db, net, notify, push
    from test_ops import Server

    server = Server()
    commands = []
    server.server.RequestHandlerClass = fixture_handler(app, commands)
    with closing(db.connect(server.path)) as storage, patch.object(net, "request", side_effect=AssertionError("External request")):
        try:
            status, _, headers = server.call("/api/auth/setup", {"username": "pwa-fixture", "password": "pwa-fixture-only"})
            assert status == 200
            name, value = headers["Set-Cookie"].split(";", 1)[0].split("=", 1)
            cookie = {"name": name, "value": value, "url": server.base}
            session = f"{name}={value}"
            accepted = {"endpoint": f"https://fcm.googleapis.com/fcm/send/{PUSH_TOKEN}"}
            assert server.call("/api/push/subscribe", accepted)[0] == 401
            assert server.call("/api/push/subscribe", accepted, cookie=session)[0] == 200
            assert storage.execute("SELECT endpoint FROM push_subs").fetchall()[0][0] == accepted["endpoint"]
            assert server.call("/api/push/unsubscribe", accepted, cookie=session)[0] == 200
            assert storage.execute("SELECT COUNT(*) FROM push_subs").fetchone()[0] == 0
            uid = storage.execute("SELECT id FROM users").fetchone()[0]
            notify.add(storage, uid, "copy", "Старое уведомление фикстуры", "", "/")
            notify.add(storage, uid, "copy", NOTICE_TITLE, NOTICE_BODY, NOTICE_LINK)
            args = ["--no-sandbox", "--no-proxy-server",
                    "--host-resolver-rules=MAP * ~NOTFOUND, EXCLUDE 127.0.0.1, EXCLUDE localhost",
                    f"--gcm-checkin-url={server.base}/test/push-checkin",
                    f"--gcm-registration-url={server.base}/test/push-registration",
                    "--gcm-mcs-endpoint=https://127.0.0.1:1", "--enable-features=NativeNotifications"]
            chromium = os.environ.get("PARITY_CHROMIUM", "/usr/bin/chromium")
            with TemporaryDirectory() as temporary, chromium_environment(Path(temporary)) as (env, desktop, notices), sync_playwright() as playwright:
                context = playwright.chromium.launch_persistent_context(
                    str(Path(temporary) / "profile"), executable_path=chromium, env=env, args=args,
                    ignore_default_args=["--disable-background-networking"],
                )
                try:
                    context.add_init_script("localStorage.setItem('nb:lock','off');")
                    context.add_cookies([cookie])
                    desk = test_desktop(context, server, storage, push, commands, desktop, notices)
                finally:
                    context.close()
                browser = playwright.chromium.launch(executable_path=chromium, env=env, args=args)
                try:
                    mobile = test_mobile_install(browser, server, cookie)
                finally:
                    browser.close()
            return {"desktop": desk, "mobile_install": mobile, "standard_fcm_endpoint_with_default_server_policy": {
                "anonymous_subscribe": 401, "authenticated_subscribe": 200, "authenticated_unsubscribe": 200,
            }}
        finally:
            server.close()


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--output", type=Path)
    parser.add_argument("--notification-adapter", action="store_true", help=argparse.SUPPRESS)
    options = parser.parse_args()
    if options.notification_adapter:
        notification_adapter()
    else:
        evidence = json.dumps(run(), ensure_ascii=False, indent=2) + "\n"
        if options.output:
            options.output.write_text(evidence)
        else:
            print(evidence, end="")
