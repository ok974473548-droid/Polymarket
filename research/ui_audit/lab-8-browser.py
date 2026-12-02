"""Exercise the standalone UI lab and a preview host with a cross-origin base URL."""
from pathlib import Path
from shutil import which

from playwright.sync_api import expect, sync_playwright

LAB = Path(__file__).resolve().parents[2] / "android/docs/lab-8/index.html"
PREVIEW = "https://preview.invalid/?https://source.invalid/lab-8/index.html"
STANDALONE = "https://lab.invalid/lab-8/index.html"


def selected(page, scenario):
    expect(page.locator("#picker")).to_have_value(scenario)
    expect(page.locator("#catalog [aria-current=true]")).to_have_attribute("data-id", scenario)
    page.wait_for_function("id => location.hash === '#' + id", arg=scenario)


def main():
    markup = LAB.read_text().replace("<head>", '<head><base href="https://source.invalid/lab-8/index.html">', 1)
    with sync_playwright() as playwright:
        browser = playwright.chromium.launch(executable_path=which("chromium"))
        context = browser.new_context(reduced_motion="reduce", viewport={"width": 1160, "height": 800})
        errors = []
        page = context.new_page()
        page.on("pageerror", lambda error: errors.append(str(error)))

        def serve(route):
            if route.request.url == PREVIEW and route.request.resource_type == "document":
                route.fulfill(content_type="text/html", body=markup)
            elif route.request.url == STANDALONE and route.request.resource_type == "document":
                route.fulfill(content_type="text/html", path=LAB)
            else:
                route.abort()

        page.route("https://**/*", serve)
        page.goto(PREVIEW)
        selected(page, "freshness")
        assert page.evaluate("document.baseURI") == "https://source.invalid/lab-8/index.html"

        page.locator("#catalog [data-id=rule]").press("Enter")
        selected(page, "rule")
        ticket = page.locator("#catalog [data-id=ticket]")
        ticket.press("Enter")
        selected(page, "ticket")
        page.locator('[data-qty="25"]').press("Enter")
        ticket.press("Enter")
        expect(page.locator("[data-nc=qty]")).to_have_value("25")
        page.locator("#reset").press("Enter")
        expect(page.locator("[data-nc=qty]")).to_have_value("10")

        page.go_back()
        selected(page, "rule")
        page.go_forward()
        selected(page, "ticket")
        page.reload()
        selected(page, "ticket")
        page.goto(PREVIEW + "#unknown")
        selected(page, "freshness")

        page.set_viewport_size({"width": 320, "height": 700})
        expect(page.locator("#catalog")).to_be_hidden()
        picker = page.locator("#picker")
        for scenario in picker.locator("option").evaluate_all("(options) => options.map(o => o.value)"):
            picker.select_option(scenario)
            selected(page, scenario)
            assert page.evaluate("document.documentElement.scrollWidth <= innerWidth"), scenario

        picker.select_option("targets")
        after = page.locator('[data-side="Нет"]')
        expect(after).to_be_visible()
        assert after.bounding_box()["width"] >= 48
        page.locator("[data-mode=before]").press("Enter")
        assert after.bounding_box()["width"] < 48
        page.set_viewport_size({"width": 741, "height": 700})
        expect(picker).to_be_hidden()
        expect(page.locator("#catalog [aria-current=true]")).to_have_attribute("data-id", "targets")
        page.locator("[data-mode=after]").press("Enter")
        assert after.bounding_box()["width"] >= 48

        expect(page.locator("#motion")).to_be_checked()
        page.locator("#catalog [data-id=reorder]").press("Enter")
        page.locator("[data-result]").press("Enter")
        assert page.locator("#sim").evaluate("el => el.getAnimations({subtree:true}).length") == 0
        page.emulate_media(reduced_motion="no-preference")
        expect(page.locator("#motion")).not_to_be_checked()

        page.goto(STANDALONE + "#returnpath")
        selected(page, "returnpath")
        origin = page.locator('[data-market="7"]')
        origin.focus()
        scroll = page.locator(".md-scroll").evaluate("el => el.scrollTop")
        origin.press("Enter")
        expect(page.locator("[data-title]")).to_be_focused()
        page.locator("[data-back]").press("Enter")
        expect(origin).to_be_focused()
        assert scroll > 0 and page.locator(".md-scroll").evaluate("el => el.scrollTop") == scroll
        assert not errors, errors
        browser.close()


if __name__ == "__main__":
    main()
    print("UI lab passed for standalone and preview-host navigation, keyboard, resize and reduced motion.")
