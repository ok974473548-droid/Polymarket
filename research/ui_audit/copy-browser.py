"""Compare the Copy device fixtures with the web UI without taking screenshots."""

import argparse
import json
import mimetypes
import os
from pathlib import Path
from runpy import run_path
from urllib.parse import parse_qs, urlsplit

from playwright.sync_api import expect, sync_playwright

parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument("--output", type=Path)
arguments = parser.parse_args()
root = Path(__file__).resolve().parents[2]
module = run_path(str(root / "research/ui_audit/copy-device.py"))
fixture = module["CopyFixture"]()
base = "http://127.0.0.1:19973"
profile = module["PROFILE_ROUTE"]


def route(handler):
    request = handler.request
    url = urlsplit(request.url)
    if url.netloc != "127.0.0.1:19973":
        return handler.abort()
    if url.path.startswith("/api/"):
        query = {key: values[0] for key, values in parse_qs(url.query).items()}
        body = request.post_data_json if request.method == "POST" else None
        code, payload = fixture.answer(request.method, url.path, query, body)
        return handler.fulfill(status=code, json=payload)
    if url.path == "/sw.js":
        return handler.fulfill(status=404)
    file = root / (url.path[1:] if url.path.startswith("/static/") else "static/index.html")
    if not file.is_file():
        return handler.fulfill(status=404)
    mime = "text/javascript" if file.suffix == ".js" else (mimetypes.guess_type(file.name)[0] or "application/octet-stream")
    body = file.read_bytes()
    if file.suffix == ".html":
        body = body.replace(b"{{VERSION}}", b"copy-parity-fixture")
    return handler.fulfill(content_type=mime, body=body)


with sync_playwright() as manager:
    browser = manager.chromium.launch(executable_path=os.environ.get("PARITY_CHROMIUM", "/usr/bin/chromium"), args=["--no-sandbox"])
    context = browser.new_context(viewport={"width": 393, "height": 852}, is_mobile=True, has_touch=True, service_workers="block")
    context.route("**/*", route)
    context.add_init_script("window.EventSource = class extends EventTarget { close() {} }; localStorage.setItem('nb:lock', 'off');")
    page = context.new_page()
    page.set_default_timeout(8000)
    page.goto(base + profile)
    expect(page.locator("#main")).to_contain_text("Проверка: список профилей недоступен")
    fixture.fail_profile_read = False
    page.locator("#main").get_by_role("button", name="Повторить").click()
    expect(page.locator(".cb-total b")).to_have_text("$500,00")
    fixture.fail_trades_read = True
    page.goto(base + profile)
    expect(page.locator("#c-tab")).to_contain_text("Проверка: список копий недоступен")
    expect(page.locator("#c-tab").get_by_role("button", name="Повторить")).to_have_count(0)
    fixture.fail_trades_read = False

    page.locator("#main [data-deposit]").click()
    page.locator("#money-form [name=amount]").fill("100")
    page.locator("#money-form").evaluate("(form) => { form.requestSubmit(); form.requestSubmit(); }")
    expect(page.locator(".cb-total b")).to_have_text("$600,00")
    assert fixture.writes("/api/account/deposit") == [{"id":37,"amount":100}]
    page.locator("#main [data-withdraw]").click()
    expect(page.locator("dialog[open]")).to_contain_text("Вывести с виртуального счёта")
    page.locator("dialog[open] [data-close]").first.click()
    assert fixture.writes("/api/account/withdraw") == []

    page.goto(base + profile + "&tab=settings")
    page.get_by_role("button", name="Вывести на основной счёт").click()
    page.locator("#money-form [name=amount]").fill("100")
    button = page.locator("#money-form button[type=submit]")
    if button.count() == 0:
        button = page.locator("#money-form button.btn-primary")
    button.click()
    assert fixture.writes("/api/account/withdraw") == []
    button.scroll_into_view_if_needed()
    box = button.bounding_box()
    page.mouse.move(box["x"] + box["width"]/2, box["y"] + box["height"]/2)
    page.mouse.down()
    page.wait_for_timeout(1350)
    page.mouse.move(1, 1)
    page.mouse.up()
    page.wait_for_timeout(450)
    expect(page.locator(".cb-total b")).to_have_text("$500,00")
    assert fixture.writes("/api/account/withdraw") == [{"id":37,"amount":100}]

    page.goto(base + module["WIZARD_ROUTE"])
    expect(page.locator("#wz-body h2")).to_have_text("2. Размер сделки")
    page.locator("[data-v='25']").click()
    page.get_by_role("button", name="Далее").click()
    expect(page.locator("#wz-body h2")).to_have_text("3. Правила")
    page.get_by_role("button", name="Назад").click()
    expect(page.locator("#sz-v")).to_have_value("25")
    page.get_by_role("button", name="Назад").click()
    expect(page.locator("#wz-body h2")).to_have_text("1. Выберите трейдера")
    page.get_by_role("button", name="Далее").click()
    page.get_by_role("button", name="Далее").click()
    page.locator("#wz3").evaluate("(form) => { form.requestSubmit(); form.requestSubmit(); }")
    expect(page.locator("#wz3 .form-error")).to_contain_text("Проверка: создание копии отклонено")
    assert len(fixture.writes("/api/copy/trade")) == 1 and fixture.writes("/api/copy/trade")[0]["amount"] == 25

    page.goto(base + profile)
    page.locator("[data-del='9']").click()
    dialog = page.get_by_role("dialog", name="Удалить копию?", exact=True)
    dialog.get_by_role("button", name="Отмена").click()
    assert fixture.writes("/api/copy/trade/delete") == []
    page.locator("[data-del='9']").click()
    dialog.get_by_role("button", name="Удалить").click()
    expect(page.locator("#c-tab")).to_contain_text("Нет копий")
    orbit = page.locator("#c-tab .empty-art .orbit")
    empty_art = {
        "moving_stars": orbit.locator("circle").count(),
        "fixed_stars": page.locator("#c-tab .empty-art > circle.star").count(),
        "period": orbit.evaluate("(el) => getComputedStyle(el).animationDuration"),
        "timing": orbit.evaluate("(el) => getComputedStyle(el).animationTimingFunction"),
    }
    assert empty_art == {"moving_stars": 2, "fixed_stars": 3, "period": "14s", "timing": "linear"}

    assert fixture.writes("/api/copy/trade/delete") == [{"id":9}]

    page.goto(base + profile + "&tab=settings")
    page.locator("#del-prof").click()
    dialog = page.get_by_role("dialog", name="Удалить профиль?", exact=True)
    dialog.get_by_role("button", name="Отмена").click()
    assert fixture.writes("/api/copy/profile/delete") == []
    page.locator("#del-prof").click()
    dialog.get_by_role("button", name="Удалить").click()
    expect(page.locator("#main")).to_contain_text("Создайте профиль копирования")
    assert fixture.writes("/api/copy/profile/delete") == [{"id":37}]
    evidence = {
        "runtime": "mobile Chromium with intercepted requests",
        "profile_error_retry": "recovered",
        "trades_error": "inline without retry",
        "wizard_back": [3, 2, 1],
        "wizard_double_submit_posts": len(fixture.writes("/api/copy/trade")),
        "cancelled_deletes": 0,
        "resulting_empty_states": ["copies", "profiles"],
        "empty_art": empty_art,
        "writes": [call for call in fixture.calls if call["method"] == "POST"],
    }

    fixture.reset()
    fixture.fail_profile_read = False
    page.goto(base + profile + "&tab=settings")
    page.get_by_role("button", name="Вывести на основной счёт").click()
    page.locator("#money-form [name=amount]").fill("100")
    button = page.locator("#money-form button.btn-primary")
    button.scroll_into_view_if_needed()
    box = button.bounding_box()
    page.mouse.move(box["x"] + box["width"] / 2, box["y"] + box["height"] / 2)
    page.mouse.down()
    page.wait_for_timeout(1550)
    page.mouse.up()
    page.wait_for_timeout(600)
    evidence["fast_hold_released_on_button"] = {
        "writes": fixture.writes("/api/account/withdraw"),
        "remaining_profile_capital": fixture.profile["total"],
    }
    if arguments.output:
        arguments.output.write_text(json.dumps(evidence, indent=2, ensure_ascii=False) + "\n", encoding="utf-8")
    print("Copy browser confirmed retry, empty, money, wizard Back, double submit and both deletes")
    browser.close()
