"""Exercise the mobile site's header against local fixtures without capturing images."""
import json
from pathlib import Path
import socket
import subprocess
import sys
import time
from urllib.request import urlopen

from playwright.sync_api import sync_playwright

HERE = Path(__file__).resolve().parent
OUT = HERE.parents[1] / "android/docs/parity/layout"
with socket.socket() as sock:
    sock.bind(("127.0.0.1", 0))
    port = sock.getsockname()[1]
origin = f"http://127.0.0.1:{port}"
proc = subprocess.Popen([sys.executable, str(HERE / "layout-fixture.py"), "--port", str(port)])
try:
    for attempt in range(50):
        try:
            with urlopen(origin + "/_test/requests", timeout=1) as response:
                if response.status == 200:
                    break
        except OSError:
            time.sleep(.1)
    with sync_playwright() as pw:
        browser = pw.chromium.launch(executable_path="/usr/bin/chromium")
        context = browser.new_context(**pw.devices["Pixel 7"], service_workers="block")
        page = context.new_page()
        context.route("**/*", lambda route: route.continue_() if route.request.url.startswith(origin + "/") else route.abort())
        page.add_init_script("window.EventSource = class extends EventTarget { close() {} }")
        page.set_default_timeout(8000)
        page.goto(origin + "/api", wait_until="domcontentloaded")
        page.get_by_role("button", name="Меню аккаунта").click()
        card = page.locator("#acc-card")
        card.get_by_text("Капитал всех счетов").wait_for()
        accounts = card.inner_text().splitlines()
        destinations = card.locator("a").evaluate_all("(items) => items.map(item => item.getAttribute('href'))")
        assert destinations[0] == "/portfolio" and any(s.startswith("/portfolio?acc=") for s in destinations)
        page.get_by_role("button", name="Меню аккаунта").click()
        page.get_by_role("button", name="Уведомления").click()
        bell = page.locator("#top-notifications")
        digest = bell.locator(".bell-digest").inner_text()
        bell.get_by_text("Ещё 1", exact=True).click()
        page.wait_for_timeout(450)
        expanded = bell.get_by_text("Копия 5", exact=True).is_visible()
        if not bell.is_visible():
            page.get_by_role("button", name="Уведомления").click()
        bell.get_by_role("button", name="Поиски").click()
        bell.get_by_text("Новое совпадение").wait_for()
        assert not bell.get_by_text("Копия 5", exact=True).is_visible()
        log = json.load(urlopen(origin + "/_test/requests"))
        assert sum(e["method"] == "POST" and e["path"] == "/api/notifications/read" for e in log) == 1
        OUT.mkdir(exist_ok=True)
        (OUT / "web-actions.json").write_text(json.dumps({"browser": "Chromium / Pixel 7", "accounts": accounts,
            "destinations": destinations, "digest": digest, "fifth_copy_visible_after_touch": expanded, "filter": "Поиски",
            "requests": [e for e in log if e["path"].startswith("/api/notifications") or e["path"] == "/api/accounts/summary"]},
            ensure_ascii=False, indent=2) + "\n")
        page.keyboard.press("Escape")
        page.get_by_role("button", name="Меню аккаунта").click()
        page.locator("#top-account-links button[data-logout]").click()
        page.locator("#top button[data-login]").click()
        form = page.locator("#login-form")
        form.locator("input[name=username]").fill("Orion")
        form.locator("input[name=password]").fill("fixture-only")
        form.get_by_role("button", name="Войти", exact=True).click()
        page.get_by_role("button", name="Меню аккаунта").wait_for()
        log = json.load(urlopen(origin + "/_test/requests"))
        auth = [e for e in log if e["method"] == "POST" and e["path"].startswith("/api/auth/")]
        assert [e["path"] for e in auth] == ["/api/auth/logout", "/api/auth/login"]
        (OUT / "web-session.json").write_text(json.dumps({"browser": "Chromium / Pixel 7", "user": "Orion",
            "requests": auth}, ensure_ascii=False, indent=2) + "\n")
        browser.close()
finally:
    proc.terminate()
    proc.wait()
