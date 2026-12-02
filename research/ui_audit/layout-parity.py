"""Exercise the mobile site's header against local fixtures without capturing images."""
import json
from pathlib import Path
import socket
import subprocess
import sys
import time
from urllib.request import urlopen

from playwright.sync_api import expect, sync_playwright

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
        bell_button = page.get_by_role("button", name="Уведомления")
        bell_button.tap()
        bell = page.locator("#top-notifications")
        digest = bell.locator(".bell-digest").inner_text()
        summary = bell.locator("details > summary").filter(has_text="Ещё 1")
        fifth_copy = bell.get_by_role("link", name="Копия 5", exact=False)
        expect(fifth_copy).to_be_hidden()
        summary.tap()
        expect(fifth_copy).to_be_visible()
        expect(bell_button).to_have_attribute("aria-expanded", "true")
        summary.tap()
        expect(fifth_copy).to_be_hidden()
        expect(bell).to_be_visible()
        expect(bell_button).to_have_attribute("aria-expanded", "true")
        bell.get_by_role("button", name="Поиски").tap()
        expect(bell.get_by_text("Новое совпадение")).to_be_visible()
        expect(fifth_copy).to_be_hidden()
        # The mobile bell has a 14 px gutter, so this lands outside the panel.
        page.touchscreen.tap(4, 200)
        expect(bell).to_be_hidden()
        expect(bell_button).to_have_attribute("aria-expanded", "false")
        assert page.url == origin + "/api"

        bell_button.tap()
        summary.tap()
        expect(fifth_copy).to_be_visible()
        link = fifth_copy.get_attribute("href")
        assert link == "/copy-trading"
        fifth_copy.tap()
        page.wait_for_url(origin + link)
        expect(bell).to_be_hidden()
        expect(bell_button).to_have_attribute("aria-expanded", "false")
        log = json.load(urlopen(origin + "/_test/requests"))
        assert sum(e["method"] == "POST" and e["path"] == "/api/notifications/read" for e in log) == 1
        OUT.mkdir(exist_ok=True)
        (OUT / "web-actions.json").write_text(json.dumps({"browser": "Chromium / Pixel 7", "accounts": accounts,
            "destinations": destinations, "digest": digest, "fifth_copy_visible_after_touch": True,
            "fifth_copy_hidden_after_second_touch": True, "menu_open_after_toggle": True, "filter": "Поиски",
            "closed_by_outside_touch": True, "notification_link": link, "closed_by_notification_link": True,
            "requests": [e for e in log if e["path"].startswith("/api/notifications") or e["path"] == "/api/accounts/summary"]},
            ensure_ascii=False, indent=2) + "\n")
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
        wide = browser.new_context(viewport={"width": 980, "height": 820}, service_workers="block")
        wide.route("**/*", lambda r: r.continue_() if r.request.url.startswith(origin + "/") else r.abort())
        wide.add_init_script("window.EventSource = class extends EventTarget { close() {} }")
        price = .505
        requests = []
        wide.route("**/api/watchlist", lambda r: r.fulfill(json=[
            {"kind": "tag", "key": "excluded"},
            {"kind": "event", "key": "rates June", "label": "Решение по ставке в июне"},
        ]))
        def event_quote(r):
            requests.append(r.request.url.split(origin)[1])
            r.fulfill(json={"fetched": 1, "data": {"contracts": [
                {"closed": True, "outcomes": [{"price": .99}]},
                {"closed": False, "outcomes": [{"price": price}]},
            ]}})
        wide.route("**/api/event?slug=*", event_quote)
        tablet = wide.new_page()
        tablet.goto(origin, wait_until="domcontentloaded")
        pin = tablet.locator(".hs-pin").first
        pin.wait_for(timeout=12000)
        assert pin.locator("b").inner_text() == "51¢"
        assert pin.get_attribute("href") == "/event/rates%20June"
        # Invoke the site's own price refresh with its original module instance.
        module = tablet.evaluate("performance.getEntriesByType('resource').map(r=>r.name).find(u=>u.includes('/js/layout.js'))")
        assert module
        tablet.evaluate("async url => (await import(url)).hotStrip()", module)
        assert len(requests) == 1
        price = .20
        tablet.evaluate("Date.now = ((original) => () => original() + 61000)(Date.now)")
        tablet.evaluate("async url => (await import(url)).hotStrip()", module)
        assert pin.locator("b").inner_text() == "20¢"
        assert "hs-down" in pin.get_attribute("class").split()
        pin.hover()
        tooltip = tablet.locator("#nb-tip.on")
        tooltip.wait_for()
        assert tooltip.inner_text() == "Решение по ставке в июне"
        tablet.mouse.move(2, 2)
        tooltip.wait_for(state="hidden")
        tablet.set_viewport_size({"width": 760, "height": 820})
        assert not pin.is_visible()
        (OUT / "market-pins.json").write_text(json.dumps({"browser": "Chromium", "wide_css_px": 980,
            "hidden_at_css_px": 760, "initial": "51¢", "after_61_seconds": "20¢", "direction": "down",
            "destination": "/event/rates%20June", "tooltip_on_hover": True, "tooltip_closed_on_mouseout": True,
            "requests": requests}, ensure_ascii=False, indent=2) + "\n")
        browser.close()
finally:
    proc.terminate()
    proc.wait()
