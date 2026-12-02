// Pixel 7 references for the native Portfolio screen, using only loopback fixtures.
const assert = require("node:assert/strict");
const { createServer } = require("node:http");
const { mkdir, readFile } = require("node:fs/promises");
const { join, resolve, extname, sep } = require("node:path");
const { chromium, devices } = require("playwright");

const root = resolve(__dirname, "../..");
const output = join(root, "android/docs/parity/portfolio");
const fixtures = join(root, "android/app/src/test/resources/fixtures");
const types = { ".js": "text/javascript", ".css": "text/css", ".html": "text/html", ".svg": "image/svg+xml", ".woff2": "font/woff2", ".png": "image/png" };
const delay = (ms) => new Promise((resolve) => setTimeout(resolve, ms));

async function main() {
  await mkdir(output, { recursive: true });
  const read = async (name) => JSON.parse(await readFile(join(fixtures, name + ".json"), "utf8"));
  const [data, accountSummary, mainPositions, openOrders, autopilot] = await Promise.all(
    ["portfolio_parity", "accounts", "positions", "orders", "ap_parity_summary"].map(read));
  const accounts = accountSummary.accounts;
  const total = accounts.reduce((sum, account) => sum + account.total, 0);
  assert.ok(Math.abs(total - 979.458228) < .000001);
  const versionFile = await readFile(join(root, "kontur/__init__.py"), "utf8");
  const version = versionFile.match(/^VERSION\s*=\s*["']([^"']+)["']/m)?.[1];
  if (!version) throw new Error("Could not determine the web version");
  const server = createServer(async (request, response) => {
    const pathname = new URL(request.url, "http://localhost").pathname;
    const file = resolve(root, pathname.startsWith("/static/") ? pathname.slice(1) : pathname === "/favicon.ico" ? "static/favicon.svg" : "static/index.html");
    if (!file.startsWith(root + sep)) return response.writeHead(403).end();
    try {
      const asset = await readFile(file);
      response.writeHead(200, { "Content-Type": types[extname(file)] || "application/octet-stream" });
      response.end(file.endsWith("index.html") ? asset.toString().replaceAll("{{VERSION}}", version) : asset);
    } catch {
      response.writeHead(404).end();
    }
  });
  await new Promise((resolve, reject) => server.on("error", reject).listen(0, "127.0.0.1", resolve));
  const base = `http://127.0.0.1:${server.address().port}`;
  const chromiumPath = process.env.PF_CHROMIUM_PATH;
  const browser = await chromium.launch({ headless: true, ...(chromiumPath ? { executablePath: chromiumPath } : {}) });
  try {
    const context = await browser.newContext({ ...devices["Pixel 7"], timezoneId: "UTC", serviceWorkers: "block" });
    await context.addInitScript(() => {
      window.EventSource = class extends EventTarget {
        constructor() { super(); this.readyState = 1; queueMicrotask(() => this.onopen?.(new Event("open"))); }
        close() { this.readyState = 2; }
      };
    });
    const page = await context.newPage();
    await page.clock.setFixedTime(new Date(data.at * 1000));
    page.setDefaultTimeout(4500);
    const errors = [];
    const failures = [];
    const blocked = new Set();
    page.on("pageerror", (error) => errors.push(error.message));
    let mode = "";
    let cancelled = false;
    const posts = [];
    const lists = {
      positions: "/api/account/positions",
      orders: "/api/account/orders",
      ledger: "/api/account/activity",
    };
    const cleared = new Set(["total", "cash", "positions", "invested", "unrealized", "profit", "reserved", "day_change"]);
    const emptyAccounts = accounts.map((account) => Object.fromEntries(Object.entries(account).map(([key, value]) => [key, cleared.has(key) ? 0 : value])));
    const pilotPositions = autopilot.open.map((row) => ({
      token: row.token_id, condition: row.condition_id, title: row.title, event_slug: row.event_slug,
      outcome: row.outcome, image: "", shares: row.shares, avg: row.entry, price: row.price,
      cost: row.cost, value: row.value, pnl: row.result, to_win: row.shares, updated: row.opened, status: "open",
    }));
    const withoutImage = (rows) => rows.map((row) => ({ ...row, image: "" }));
    await context.route("**/*", async (route) => {
      const request = route.request();
      const url = new URL(request.url());
      const endpoint = url.pathname;
      if (url.origin !== base) { blocked.add(url.origin); return route.abort(); }
      if (endpoint === "/img") return route.abort();
      if (!endpoint.startsWith("/api/")) return route.continue();
      const reply = (json, status = 200) => route.fulfill({ status, json }).catch(() => {});
      if (request.method() !== "GET") {
        const body = request.postDataJSON();
        posts.push({ endpoint, body });
        if (endpoint === "/api/quote") {
          if (mode === "quote-error") return reply({ error: "Проверка: не удалось получить стакан" }, 503);
          return reply(data.sell_quotes[String(body.shares)] || data.sell_quotes["1303.5"]);
        }
        if (endpoint === "/api/order" && mode === "sale-success") {
          await delay(1900);
          return reply({ filled: body.shares, avg: data.sell_quotes[String(body.shares)].avg });
        }
        if (endpoint === "/api/order/cancel" && mode === "cancel") {
          cancelled = true;
          return reply({});
        }
        return reply({ error: "Проверка: операция отклонена" }, 400);
      }
      const accountId = url.searchParams.get("id") || "1";
      const status = url.searchParams.get("status");
      if (mode === "loading" && endpoint === "/api/accounts/summary"
          || Object.keys(lists).some((key) => mode === key + "-loading" && endpoint === lists[key])) await delay(2400);
      if (mode === "error" && endpoint === "/api/accounts/summary"
          || Object.keys(lists).some((key) => mode === key + "-error" && endpoint === lists[key])) {
        return reply({ error: "Проверка: сервер временно недоступен" }, 500);
      }
      switch (endpoint) {
        case "/api/session": return reply({ user: mode === "guest" ? null : { id: 1, username: "Тестовый пользователь" }, setup: false, account: accounts[0], unread: 0 });
        case "/api/passkeys": case "/api/watchlist": case "/api/hot": return reply([]);
        case "/api/notifications": return reply({ rows: [], unread: 0 });
        case "/api/accounts/summary": return reply({ ...accountSummary, accounts: mode === "empty" ? emptyAccounts : mode === "missing-main" ? accounts.slice(1) : accounts });
        case "/api/account/history": return reply(mode === "empty" || mode === "chart-empty" ? [] : data.history[accountId][url.searchParams.get("window") ?? "1w"]);
        case "/api/account/positions": {
          if (mode === "empty" || accountId === "3") return reply([]);
          if (status === "closed") return reply(accountId === "1" ? withoutImage(data.positions_closed) : []);
          return reply(accountId === "1" ? withoutImage(mainPositions) : pilotPositions);
        }
        case "/api/account/orders": {
          if (mode === "empty" || accountId !== "1") return reply([]);
          return reply(status === "done" ? withoutImage(data.orders_done) : cancelled ? [] : withoutImage(openOrders));
        }
        case "/api/account/activity": return reply(mode === "empty" || accountId !== "1" ? [] : data.ledger);
        case "/api/prices": return reply(data.prices);
        default: throw new Error("Unexpected fixture endpoint " + endpoint);
      }
    });
    const css = (selector) => page.locator(selector).first();
    const show = (selector) => css(selector).waitFor({ state: "visible" });
    const click = (selector) => css(selector).click();
    const fresh = async ({ query = "", scene = "", ready = ".nb-aggregate-grid" } = {}) => {
      mode = scene;
      cancelled = false;
      await page.goto(base + "/portfolio" + query, { waitUntil: "domcontentloaded" });
      await show(ready);
    };
    if (process.argv.includes("--drawer-back")) {
      await fresh({ ready: "#p-table [data-drawer]" });
      const [first, second] = mainPositions.map((position) => `[data-drawer="${position.token}"]`);
      const opened = (button) => page.locator(button).getAttribute("aria-expanded");
      const back = () => page.evaluate(() => history.back());
      await click(first);
      await click(second);
      assert.equal(await opened(first), "true");
      assert.equal(await opened(second), "true");
      await click(`[data-sell="${mainPositions[1].token}"]`);
      await show("dialog[open]");
      await back();
      await page.locator("dialog[open]").waitFor({ state: "hidden" });
      assert.equal(await opened(second), "true");
      await back();
      await show(second + '[aria-expanded="false"]');
      assert.equal(await opened(first), "true");
      await back();
      await show(first + '[aria-expanded="false"]');
      assert.equal(new URL(page.url()).pathname, "/portfolio");
      assert.deepEqual(errors, []);
      console.log("Portfolio Back closed the sale sheet, second position, then first position.");
      return;
    }
    const scrollTo = async (selector, top = 105) => {
      await show(selector);
      await css(selector).evaluate((node, y) => window.scrollTo({ top: node.getBoundingClientRect().top + scrollY - y, behavior: "instant" }), top);
    };
    let count = 0;
    const shot = async (name, wait = 280) => {
      await page.waitForTimeout(wait);
      await page.evaluate(() => document.fonts.ready);
      await page.screenshot({ path: join(output, `web-${name}.png`), scale: "css" });
      count += 1;
      console.log("capture", name);
    };
    const groups = (process.env.PF_CAPTURE || "").split(",").filter(Boolean);
    const section = async (name, capture) => {
      if (groups.length && !groups.includes(name)) return;
      try { await capture(); } catch (error) { failures.push(name); console.error(name, error); }
    };
    const control = await context.newCDPSession(page);
    const touch = (type, point) => control.send("Input.dispatchTouchEvent", {
      type, touchPoints: point ? [{ id: 1, x: point.x, y: point.y }] : [],
    });
    const slide = async (point, dx, dy) => {
      await touch("touchStart", point);
      try {
        for (let step = 1; step <= 6; step++) {
          await touch("touchMove", { x: point.x + dx * step / 6, y: point.y + dy * step / 6 });
          await delay(25);
        }
      } finally { await touch("touchEnd"); }
    };
    const center = async (selector) => {
      const rect = await css(selector).boundingBox();
      assert.ok(rect, "Missing touch target " + selector);
      return { x: rect.x + rect.width / 2, y: rect.y + rect.height / 2 };
    };
    if (process.argv.includes("--pull-refresh")) {
      await fresh({ ready: "#p-table [data-drawer]" });
      let reads = 0;
      page.on("request", (request) => { if (new URL(request.url()).pathname === "/api/accounts/summary") reads++; });
      await page.evaluate(() => scrollTo(0, 0));
      const start = { x: 85, y: 145 };
      const down = (dy) => ({ x: start.x, y: start.y + dy });
      await slide(start, 0, 40);
      assert.equal(reads, 0);
      await touch("touchStart", start);
      await touch("touchMove", down(80));
      await touch("touchMove", down(190));
      await show(".ptr.ready");
      await touch("touchCancel");
      assert.equal(reads, 0);
      await slide(start, 0, 210);
      await page.waitForFunction(() => document.querySelector(".ptr.spin"));
      await page.locator(".ptr.spin").waitFor({ state: "hidden" });
      assert.equal(reads, 1);
      assert.equal(new URL(page.url()).pathname, "/portfolio");
      assert.deepEqual(errors, []);
      console.log("Portfolio: short pull and cancel kept state; release read the page once.");
      return;
    }
    await section("summary", async () => {
      await fresh({ scene: "guest", ready: "#main .gate" });
      await shot("guest");
      await click("#main [data-login]");
      await show("#login-form");
      await shot("login");
      await fresh({ scene: "loading", ready: "#main[aria-busy]" });
      await shot("loading", 180);
      for (const scene of ["error", "missing-main"]) {
        await fresh({ scene, ready: "#main .error-box" });
        await shot(scene);
      }
      await fresh();
      const aggregate = await css(".nb-aggregate-primary strong").getAttribute("data-roll");
      assert.equal(aggregate, "$979,46");
      await shot("main");
      await click(".nb-aggregate-primary [data-how]");
      await show(".nb-aggregate-primary .how-box");
      await shot("aggregate-explanation");
      for (const [account, name] of [["2", "autopilot-account"], ["3", "copy-account"], ["", "selected-account"]]) {
        const query = account ? "?acc=" + account : "";
        await fresh({ query, ready: ".nb-account-scope .nb-acc-pill.cur" });
        await scrollTo(".nb-account-scope");
        await shot(name);
      }
      await fresh();
      await click(".top-actions .acct-btn");
      await show("#acc-card .acc-total");
      await shot("account-menu");
    });
    await section("chart", async () => {
      for (const window of ["1d", "1w", "1m", "ytd", "all"]) {
        await fresh({ query: "?w=" + window, ready: "#eq-plot canvas" });
        await scrollTo(".pf-chart", 65);
        await shot("chart-" + window);
      }
      await fresh({ scene: "chart-empty", ready: "#eq-plot .chart-empty" });
      await scrollTo(".pf-chart", 65);
      await shot("chart-empty");
      await fresh({ ready: "#eq-plot canvas" });
      await scrollTo(".pf-chart", 70);
      await click(".pf-chart [data-how]");
      await show(".pf-chart .how-box");
      await shot("result-explanation");
      const download = page.waitForEvent("download");
      await click(".pf-chart [data-share]");
      await (await download).saveAs(join(output, "web-result-card.png"));
      await page.getByText("Карточка сохранена", { exact: true }).waitFor();
      await shot("result-shared");
    });
    await section("chart-gestures", async () => {
      await fresh({ ready: "#eq-plot canvas" });
      await scrollTo(".pf-chart", 70);
      const plot = await css("#eq-plot").boundingBox();
      assert.ok(plot);
      await page.mouse.move(plot.x + plot.width / 2, plot.y + plot.height / 3);
      await show("#eq-plot .chart-tip:not([hidden])");
      await shot("chart-tooltip");
      const first = await center(".pf-chart .seg .cur");
      const last = await center('.pf-chart .seg a[href*="w=all"]');
      await touch("touchStart", first);
      try {
        await touch("touchMove", { x: (first.x + last.x) / 2, y: first.y });
        await touch("touchMove", last);
        await show(".pf-chart .seg.scrubbing .scrub-over");
        await shot("chart-scrubber", 55);
      } finally { await touch("touchEnd"); }
      await page.waitForURL((url) => url.searchParams.get("w") === "all");
      await page.locator(".pf-chart .seg .cur").getByText("Всё").waitFor();
    });
    await section("allocation", async () => {
      await fresh({ ready: "#pf-tree .pf-tm" });
      await scrollTo(".nb-money-breakdown");
      await shot("breakdown");
      await scrollTo(".pf-where");
      await shot("allocation");
      await css('.pf-goal-f input[name="g"]').fill("1000");
      await click(".pf-goal-f button");
      await show(".pf-goal-bar");
      await shot("goal");
      await click("[data-goal-reset]");
      await show(".pf-goal-f");
      await fresh({ scene: "empty", ready: "#pf-tree .ap-empty-inline" });
      await scrollTo(".pf-where");
      await shot("allocation-empty");
    });
    await section("positions", async () => {
      await fresh({ ready: "#p-table tbody tr" });
      await scrollTo("#pf-tab");
      await shot("positions");
      await css("#p-status").click();
      assert.ok(await css("#p-status").evaluate((node) => node.matches(":open")));
      await shot("position-status-picker", 75);
      await page.keyboard.press("Escape");
      await css("#p-sort").click();
      assert.ok(await css("#p-sort").evaluate((node) => node.matches(":open")));
      await shot("position-sort-picker", 75);
      await page.keyboard.press("Escape");
      await css("#p-q").fill("Vance");
      await page.waitForFunction(() => document.querySelectorAll("#p-table .account-market").length === 1);
      await shot("positions-search");
      await css("#p-q").fill("несуществующий рынок");
      await show("#p-table [data-clear-position-search]");
      await shot("positions-search-empty");
      await click("[data-clear-position-search]");
      await page.waitForFunction(() => document.querySelectorAll("#p-table .account-market").length === 3);
      await fresh({ query: "?status=closed", ready: "#p-table tbody tr" });
      await scrollTo("#pf-tab");
      await shot("positions-closed");
      await fresh({ query: "?sort=name", ready: "#p-table tbody tr" });
      await scrollTo("#pf-tab");
      await shot("positions-sorted");
    });
    await section("position-tooltips", async () => {
      await fresh({ ready: "#p-table .risk-light" });
      await scrollTo("#p-table .risk-light", 240);
      await css("#p-table .risk-light").hover();
      await show("#nb-tip.on");
      await shot("position-risk-tooltip");
      const track = css("#p-table .tp-track");
      if (await track.isVisible()) {
        await track.hover();
        await show("#nb-tip.on");
        await shot("position-price-tooltip");
      } else {
        const dimensions = await track.evaluate((node) => [node.offsetWidth, node.offsetHeight]);
        console.log("Position price track unavailable at the mobile dimensions", dimensions);
      }
    });
    await section("position-gestures", async () => {
      const row = "#p-table tbody tr[data-key]";
      await fresh({ ready: row });
      await click(row + " [data-drawer]");
      await show(".pos-drawer .pd-chart svg");
      await scrollTo(".pos-drawer", 210);
      await shot("position-drawer");
      await page.evaluate(() => history.back());
      await page.locator(".pos-drawer").waitFor({ state: "detached" });
      for (const [distance, side] of [[-92, "left"], [92, "right"]]) {
        await scrollTo(row, 190);
        const area = await css(row).boundingBox();
        assert.ok(area);
        await slide({ x: area.x + area.width / 2, y: area.y + area.height / 2 }, distance, 0);
        await show(".swipe-lab.tap");
        await shot("position-swipe-" + side);
        await page.touchscreen.tap(20, 126);
      }
    });
    await section("sale", async () => {
      const sell = "#p-table tbody [data-sell]";
      await fresh({ ready: sell });
      await click(sell);
      await show("#sell-sum b");
      await shot("sale-max");
      const maxIsOnStep = await css("#sell-form input").evaluate((node) => !node.validity.stepMismatch);
      assert.equal(maxIsOnStep, false, "This fixture exercises the website's fraction versus step mismatch");
      const ordersBefore = posts.filter((post) => post.endpoint === "/api/order").length;
      await click("#sell-form button.btn-primary");
      await shot("sale-max-invalid", 100);
      assert.equal(posts.filter((post) => post.endpoint === "/api/order").length, ordersBefore, "Invalid maximum must be caught by the HTML field");

      for (const fraction of ["25", "50", "75"]) {
        const response = page.waitForResponse((item) => new URL(item.url()).pathname === "/api/quote");
        await click(`#sell-form [data-part="${fraction}"]`);
        await response;
        await show("#sell-sum b");
        await shot("sale-" + fraction);
      }
      await click("#sell-form button.btn-primary");
      await show("#sell-form > .form-error:not([hidden])");
      await shot("sale-submit-error");
      assert.equal(posts.filter((post) => post.endpoint === "/api/order").at(-1).body.shares, 1955.26);
      await fresh({ scene: "quote-error", ready: sell });
      await click(sell);
      await show("#sell-sum .form-error");
      await shot("sale-quote-error");
    });
    await section("sale-pending", async () => {
      const target = "#p-table tbody [data-sell]";
      await fresh({ scene: "sale-success", ready: target });
      await click(target);
      await show("#sell-sum b");
      const quote = page.waitForResponse((response) => new URL(response.url()).pathname === "/api/quote");
      await click('#sell-form [data-part="50"]');
      await quote;
      const before = posts.filter((post) => post.endpoint === "/api/order").length;
      await click("#sell-form button.btn-primary");
      await show('#sell-form[aria-busy="true"] button.btn-primary:disabled');
      await css("#sell-form").evaluate((form) => form.dispatchEvent(new SubmitEvent("submit", { bubbles: true, cancelable: true })));
      await shot("sale-pending", 80);
      await page.getByText("Продано", { exact: false }).first().waitFor();
      await shot("sale-completed");
      assert.equal(posts.filter((post) => post.endpoint === "/api/order").length, before + 1);
    });
    await section("list-states", async () => {
      for (const [name, box, query, fault] of [
        ["positions", "#p-table", "", "positions"],
        ["positions-closed", "#p-table", "?status=closed", "positions"],
        ["orders", "#o-table", "?tab=orders", "orders"],
        ["ledger", "#h-table", "?tab=history", "ledger"],
        ["order-history", "#h-table", "?tab=history&kind=orders", "orders"],
      ]) {
        await fresh({ query, scene: "empty", ready: box + " .empty-box" });
        await scrollTo("#pf-tab");
        await shot(name + "-empty");
        await fresh({ query, scene: fault + "-error", ready: box + " .error-box" });
        await scrollTo("#pf-tab");
        await shot(name + "-error");
        await fresh({ query, scene: fault + "-loading", ready: box + " .sk-block" });
        await scrollTo("#pf-tab");
        await shot(name + "-loading", 80);
      }
    });
    await section("orders-and-ledger", async () => {
      await fresh({ query: "?tab=orders", scene: "cancel", ready: "#o-table [data-cancel]" });
      await scrollTo("#pf-tab");
      await shot("orders");
      await click("#o-table [data-cancel]");
      await show("dialog[open] [data-ok]");
      await shot("order-cancel-confirm");
      await click("dialog[open] [data-ok]");
      await show("#o-table .empty-box");
      assert.equal(posts.filter((post) => post.endpoint === "/api/order/cancel").at(-1).body.id, openOrders[0].id);
      await shot("order-cancelled");
      for (const [query, name] of [["?tab=history", "ledger"], ["?tab=history&kind=orders", "order-history"]]) {
        await fresh({ query, ready: "#h-table tbody tr" });
        await scrollTo("#pf-tab");
        await shot(name);
      }
    });
    await section("money", async () => {
      for (const [kind, amount] of [["deposit", "100"], ["withdraw", "25"]]) {
        const opener = ".pf-actions [data-" + kind + "]";
        const input = '#money-form input[name="amount"]';
        const confirm = "#money-form button.btn-primary";
        await fresh({ ready: opener });
        await click(opener);
        await show(input);
        await css(input).fill(amount);
        await shot(kind);
        if (kind === "withdraw") {
          await touch("touchStart", await center(confirm));
          try {
            await show(confirm + ".holding");
            await shot("withdraw-hold", 290);
          } finally { await touch("touchEnd"); }
        }
        await slide(await center("dialog[open] .modal-head"), 0, 195);
        await page.locator("dialog[open]").waitFor({ state: "hidden" });
        await click(opener);
        await show(input);
        assert.equal(await css(input).inputValue(), amount);
        await shot(kind + "-draft-restored");
        await css(input).press("Enter");
        await show("#money-form .form-error:not([hidden])");
        assert.deepEqual(posts.filter((post) => post.endpoint === "/api/account/" + kind).at(-1).body, { amount: Number(amount) });
        await shot(kind + "-error");
      }
    });
    console.log("captures", count, "failed", failures, "external-blocked", [...blocked], "page-errors", errors);
    if (failures.length || errors.length) process.exitCode = 1;
  } finally {
    await browser.close();
    server.close();
  }
}

main().catch((error) => { console.error(error); process.exit(1); });
