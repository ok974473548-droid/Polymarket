// Isolated browser regression checks. Run in CI with Playwright installed.
// All API calls use fixtures; no live account, external API or trade is touched.
import assert from "node:assert/strict";
import { createServer } from "node:http";
import { readFile, mkdir, writeFile } from "node:fs/promises";
import { execFileSync } from "node:child_process";
import path from "node:path";
import { fileURLToPath } from "node:url";
import { chromium, webkit } from "playwright";

const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), "..");
const settings = JSON.parse(execFileSync("python3", ["-c", "import json; from kontur.autopilot import SETTINGS; print(json.dumps(SETTINGS))"], { cwd: root, encoding: "utf8" }));
const version = execFileSync("python3", ["-c", "from kontur import VERSION; print(VERSION)"], { cwd: root, encoding: "utf8" }).trim();
const types = { ".js": "text/javascript", ".css": "text/css", ".html": "text/html", ".svg": "image/svg+xml", ".woff2": "font/woff2" };
const server = createServer(async (req, res) => {
  const pathname = new URL(req.url, "http://local").pathname;
  const relative = pathname.startsWith("/static/") ? pathname.slice(1) : pathname === "/favicon.ico" ? "static/favicon.svg" : "static/index.html";
  const file = path.resolve(root, relative);
  if (!file.startsWith(root + path.sep)) { res.writeHead(403).end(); return; }
  try {
    let body = await readFile(file);
    if (relative.endsWith("index.html")) body = Buffer.from(body.toString().replaceAll("{{VERSION}}", version));
    res.writeHead(200, { "Content-Type": types[path.extname(file)] || "application/octet-stream", "Cache-Control": "no-cache" });
    res.end(body);
  } catch { res.writeHead(404).end(); }
});
await new Promise((resolve) => server.listen(0, "127.0.0.1", resolve));
const base = `http://127.0.0.1:${server.address().port}`;
const results = [];
const sleep = (ms) => new Promise((resolve) => setTimeout(resolve, ms));
const eventually = async (check, message, timeout = 10000) => {
  const start = Date.now();
  while (!check()) { if (Date.now() - start > timeout) throw new Error(message); await sleep(30); }
};
const wallet = (i) => "0x" + i.toString(16).padStart(40, "0");
const now = Math.floor(Date.now() / 1000);
const account = (id, kind, name) => ({ id, kind, name, total: 2000, cash: 1500, positions: 500, invested: 400, unrealized: 100, profit: 100, reserved: 0, day_change: 25, day_change_pct: 1.25, paused: false });

async function exercise(name, browserType, viewport, mobile) {
  const browser = await browserType.launch({ headless: true });
  const context = await browser.newContext({ viewport, isMobile: mobile, hasTouch: mobile, deviceScaleFactor: 1 });
  const page = await context.newPage();
  page.setDefaultTimeout(12000);
  const errors = [], unknown = [], requests = [], counts = new Map(), diagnostics = {};
  let priceRevision = 0, apDelay = 0, writes = 0, shortPortfolio = false;
  const mainAccount = account(1, "main", "Основной счёт"), pilotAccount = account(2, "copy", "Автопилот"), copyAccount = account(3, "copy", "Политика");
  const positions = Array.from({ length: 60 }, (_, i) => ({ token: String(i + 1), condition: String(i + 100), event_slug: `fixture-${i}`, title: `Тестовый рынок ${i + 1}: произойдёт ли событие?`, outcome: "Yes", image: "", avg: .4, price: .5, shares: 20, cost: 8, value: 10, pnl: 2, to_win: 20, updated: now - i }));
  const player = (i) => ({ wallet: wallet(i), name: `Трейдер ${i}`, image: "", score: 80, kind_label: "Направленный", active_since: now - 864000, share: 250, used: 100, profile: { wr: .6, lb: .53, roi: .12, n: 120, avg_entry: .4 }, copies: { closed: 10, wins: 6, losses: 4, wr: .6, pnl: 25 }, probation: { days: 8, need_days: 14, shadow: { new: 8, decided: 5, wins: 3, wr: .6 }, ready: false, early_ok: false, need_bets: 5 } });
  const events = Array.from({ length: 30 }, (_, i) => ({ id: i + 1, at: now - i * 60, leader: wallet(i + 1), side: "buy", outcome: "Yes", status: "filled", amount: 10, shares: 20, price: .5, fee: .1, leader_size: 100, leader_price: .48, leader_ts: now - i * 60 - 2, detected: now - i * 60 - 1, source: "stream", event_slug: `fixture-${i}`, title: `Копия на тестовый рынок ${i + 1}`, copy_trade_id: 1, image: "" }));
  const pilot = () => ({ settings: { ...settings, active_count: 20, bench_size: 12, enabled: true }, defaults: settings, enabled: true,
    account: { ...pilotAccount, total: pilotAccount.total + priceRevision }, share: 100, selections: {}, payout_price: .65,
    stats: { closed: 20, wins: 12, wr: .6, open: 30, waiting: 0, expected_wr: .6, expected_roi: .12 },
    players: { active: Array.from({ length: 20 }, (_, i) => player(i + 1)), bench: Array.from({ length: 12 }, (_, i) => player(i + 31)), retired: [], banned: [] },
    scout: { profiled: 5000, total: 5000 }, swaps_today: 1, reviewed: now });
  const fixture = (url) => {
    switch (url.pathname) {
      case "/api/session": return { user: { id: 1, username: "fixture", is_admin: true }, setup: false, account: mainAccount, unread: 0 };
      case "/api/watchlist": case "/api/hot": return [];
      case "/api/notifications": return { rows: [], unread: 0 };
      case "/api/autopilot": return pilot();
      case "/api/autopilot/log": return Array.from({ length: 6 }, (_, i) => ({ kind: "review", text: `Проверка команды ${i + 1}`, at: now - i * 60 }));
      case "/api/autopilot/events": return events;
      case "/api/account": return mainAccount;
      case "/api/accounts/summary": return { accounts: [{ ...mainAccount, total: mainAccount.total + priceRevision, profit: mainAccount.profit + priceRevision }, pilotAccount, copyAccount], autopilot_account_id: 2 };
      case "/api/account/history": return shortPortfolio ? Array.from({ length: 96 }, (_, i) => [now - (96 - i) * 3600, 1900 + i * 2]) : [];
      case "/api/account/positions": return (shortPortfolio ? positions.slice(0, 2) : positions).map((item) => ({ ...item, price: item.price + priceRevision / 1000 }));
      case "/api/account/orders": return positions.map((item, i) => ({ ...item, id: i + 1, side: "buy", type: "limit", filled: 0, status: "open", expires: 0 }));
      case "/api/account/activity": return [];
      case "/api/copy/profiles": return [copyAccount];
      case "/api/copy/events": return events;
      case "/api/copy/trades": return [];
      case "/api/markets": return { data: positions.slice(0, 20).map((item) => ({ slug: item.event_slug, title: item.title, image: "", volume: 1000, contracts: [{ condition: item.condition, outcomes: [{ name: "Yes", price: .5 }, { name: "No", price: .5 }] }] })), fetched: now, stale: false };
      default: unknown.push(url.pathname); return { error: "Unknown fixture " + url.pathname };
    }
  };
  page.on("pageerror", (error) => errors.push(error.message));
  await context.addInitScript(() => {
    window.__streams = [];
    window.__navigationTrace = [];
    const record = (phase, extra = {}) => {
      const main = document.querySelector("#main");
      window.__navigationTrace.push({
        phase, at: Math.round(performance.now()), url: location.pathname + location.search,
        y: scrollY, height: document.documentElement?.scrollHeight, viewportHeight: innerHeight,
        mainHeight: main?.getBoundingClientRect().height, minHeight: main?.style.minHeight,
        busy: main?.hasAttribute("aria-busy"), history: structuredClone(history.state), ...extra,
      });
      if (window.__navigationTrace.length > 160) window.__navigationTrace.shift();
    };
    for (const type of ["pointerdown", "click"]) document.addEventListener(type, (event) => {
      const link = event.target.closest?.("a[href]");
      if (!link) return;
      record(type + ":capture", { href: link.getAttribute("href") });
      queueMicrotask(() => record(type + ":after", { href: link.getAttribute("href") }));
    }, true);
    addEventListener("popstate", () => {
      record("popstate:before");
      queueMicrotask(() => record("popstate:after"));
      requestAnimationFrame(() => record("popstate:frame"));
    });
    addEventListener("scroll", () => record("scroll"), { passive: true });
    const scroll = window.scrollTo;
    window.scrollTo = (...args) => {
      record("scrollTo:before", { args });
      const result = scroll.apply(window, args);
      record("scrollTo:after", { args });
      return result;
    };
    window.EventSource = class extends EventTarget {
      constructor(url) { super(); this.url = url; this.readyState = 1; window.__streams.push(this); queueMicrotask(() => this.onopen?.(new Event("open"))); }
      close() { this.readyState = 2; }
      emit(type) { if (this.readyState === 1) this.dispatchEvent(new MessageEvent(type, { data: "{}" })); }
    };
  });
  await context.route("**/*", async (route) => {
    const url = new URL(route.request().url());
    requests.push(url.pathname);
    if (url.origin !== base) return route.abort();
    if (!url.pathname.startsWith("/api/")) return route.continue();
    counts.set(url.pathname, (counts.get(url.pathname) || 0) + 1);
    if (route.request().method() !== "GET") { writes++; return route.fulfill({ status: 400, json: { error: "Mutations are disabled in UI fixtures" } }); }
    const body = JSON.stringify(fixture(url));
    if (url.pathname === "/api/autopilot" && apDelay) await sleep(apDelay);
    try { await route.fulfill({ status: 200, contentType: "application/json", body }); } catch { /* navigation can cancel a delayed fixture */ }
  });
  const ready = () => page.waitForFunction(() => document.querySelector("#main h1") && !document.querySelector("#main").hasAttribute("aria-busy"));
  const navigate = async (url) => { await page.evaluate(async (url) => (await import("/static/js/core.js")).go(url), url); await ready(); };
  const refresh = async () => page.evaluate(async () => (await import("/static/js/core.js")).pageScope(document.querySelector("#main")).update());
  const scrollSnapshot = () => page.evaluate(() => ({
    y: scrollY, x: scrollX, left: document.querySelector(".ap-tabs")?.scrollLeft,
    height: document.documentElement.scrollHeight, viewport: { width: innerWidth, height: innerHeight },
    scrollRoot: { clientHeight: document.scrollingElement.clientHeight, clientWidth: document.scrollingElement.clientWidth,
      scrollHeight: document.scrollingElement.scrollHeight, scrollWidth: document.scrollingElement.scrollWidth },
    history: structuredClone(history.state), path: location.pathname + location.search,
    mainHeight: document.querySelector("#main")?.getBoundingClientRect().height,
    chartHeight: document.querySelector("#eq-plot")?.getBoundingClientRect().height,
    busy: document.querySelector("#main")?.hasAttribute("aria-busy"),
    strips: [...document.querySelectorAll("#main .tabs, #main .cat-tabs, #main .chips")].map((element) => ({
      id: element.id, classes: element.className, left: element.scrollLeft,
      width: element.clientWidth, scrollWidth: element.scrollWidth,
      snap: getComputedStyle(element).scrollSnapType,
    })),
  }));
  try {
    await page.goto(base + "/autopilot?tab=team");
    await ready();
    assert.equal(await page.locator(".pl-card").count(), 20);
    assert.equal(requests.some((url) => /pages\/(event|portfolio)\.js/.test(url)), false, "unused pages should not load at startup");
    assert.equal(requests.some((url) => url.includes("lightweight-charts")), false, "chart library should load only when needed");

    // A tab change must hold the old document height throughout slow data loading.
    await page.evaluate(() => { scrollTo(0, 600); document.querySelector(".ap-tabs").scrollLeft = 160; });
    await page.waitForTimeout(150);
    const before = diagnostics.tabBefore = await scrollSnapshot();
    apDelay = 500;
    await page.evaluate(async () => (await import("/static/js/core.js")).go("/autopilot?tab=team&view=bench", { keepScroll: true }));
    await page.waitForTimeout(150);
    diagnostics.tabLoading = await scrollSnapshot();
    assert.ok(diagnostics.tabLoading.y > 450, `loading skeleton must not reset mobile scroll: ${JSON.stringify(diagnostics.tabLoading)}`);
    await ready();
    await page.waitForTimeout(100);
    const after = diagnostics.tabAfter = await scrollSnapshot();
    assert.ok(Math.abs(after.y - before.y) < 4, `tab switch must preserve vertical scroll: before=${before.y}, actual=${after.y}`);
    assert.ok(Math.abs(after.left - before.left) < 4, `tab switch must preserve the navigation strip: before=${before.left}, actual=${after.left}; ${JSON.stringify({ before, after })}`);
    apDelay = 0;

    // An update that arrives after the user scrolls must not restore old scrollY.
    await page.evaluate(() => { window.__mainBefore = document.querySelector("#main"); window.__navBefore = document.querySelector(".ap-tabs"); });
    apDelay = 500;
    const initialRequests = counts.get("/api/autopilot");
    await page.evaluate(() => { window.__pendingRefresh = import("/static/js/core.js").then((m) => m.pageScope(document.querySelector("#main")).update()); });
    await eventually(() => counts.get("/api/autopilot") > initialRequests, "refresh request not started");
    await page.evaluate(() => scrollTo(0, 900));
    const during = await page.evaluate(() => scrollY);
    await page.evaluate(() => window.__pendingRefresh);
    assert.equal(await page.evaluate(() => document.querySelector("#main") === window.__mainBefore && document.querySelector(".ap-tabs") === window.__navBefore), true);
    assert.ok(Math.abs(await page.evaluate(() => scrollY) - during) < 4, "late refresh yanked the viewport");
    apDelay = 0;

    // Many SSE ticks share one scheduled refresh; no complete page replacement.
    const apBefore = counts.get("/api/autopilot"), watchBefore = counts.get("/api/watchlist") || 0;
    priceRevision += 25;
    await page.waitForTimeout(1000);
    await page.evaluate(() => { for (let i = 0; i < 25; i++) window.__streams.forEach((stream) => stream.emit("prices")); });
    await eventually(() => counts.get("/api/autopilot") > apBefore, "SSE did not refresh the page", 8000);
    await page.waitForTimeout(300);
    assert.ok(counts.get("/api/autopilot") - apBefore <= 2, "SSE burst caused request storm");
    assert.equal(counts.get("/api/watchlist") || 0, watchBefore, "balance ticks should not reload the watchlist");
    assert.equal(await page.evaluate(() => document.querySelector("#main") === window.__mainBefore), true);

    // The settings draft is not overwritten by new data while the dialog is open.
    await page.locator("#ap-settings").click();
    await page.locator('dialog[open] input[name="copy_pct"]').fill("17");
    await page.evaluate(() => window.__streams.forEach((stream) => stream.emit("autopilot")));
    await page.waitForTimeout(1500);
    assert.equal(await page.locator('dialog[open] input[name="copy_pct"]').inputValue(), "17");
    await page.locator("#set-cancel").click();
    await page.locator("dialog[open] [data-ok]").last().click();
    await page.waitForFunction(() => !document.querySelector("dialog[open]"));

    // Scoped late responses must never paint the destination page.
    apDelay = 600;
    await page.evaluate(async () => (await import("/static/js/core.js")).go("/autopilot?tab=team"));
    await page.waitForTimeout(80);
    await navigate("/portfolio");
    await page.waitForTimeout(650);
    assert.equal((await page.locator("#main h1").textContent()).trim(), "Портфель");
    assert.equal(await page.locator("#p-table tbody tr").count(), 60);
    apDelay = 0;

    // Numeric refresh keeps the search input, filter value and scroll container.
    await page.locator("#p-q").fill("Тестовый рынок");
    await page.locator("#p-q").blur();
    await page.evaluate(() => { scrollTo(0, 650); window.__positions = document.querySelector("#p-table"); window.__filter = document.querySelector("#p-q"); window.__positions.scrollLeft = 140; });
    const tableBefore = await page.evaluate(() => ({ left: window.__positions.scrollLeft, y: scrollY }));
    priceRevision += 10;
    await refresh();
    assert.equal(await page.locator("#p-q").inputValue(), "Тестовый рынок");
    assert.equal(await page.evaluate(() => window.__positions === document.querySelector("#p-table") && window.__filter === document.querySelector("#p-q")), true);
    assert.ok(Math.abs(await page.evaluate(() => document.querySelector("#p-table").scrollLeft) - tableBefore.left) < 4);
    assert.ok(Math.abs(await page.evaluate(() => scrollY) - tableBefore.y) < 4);

    // Rebinding a refreshed transaction table must not toggle a row twice.
    await navigate("/copy-trading?tab=activity");
    await refresh(); await refresh();
    const toggle = page.locator(".tx-toggle").first();
    await toggle.click();
    assert.equal(await toggle.getAttribute("aria-expanded"), "true");
    assert.equal(await page.locator(".tx-detail").first().isVisible(), true);
    await refresh();
    assert.equal(await page.locator(".tx-toggle").first().getAttribute("aria-expanded"), "true");
    await page.locator(".tx-toggle").first().click();
    assert.equal(await page.locator(".tx-toggle").first().getAttribute("aria-expanded"), "false");

    // Back/Forward restores entry scroll rather than always opening at the top.
    await navigate("/portfolio");
    await page.evaluate(() => scrollTo(0, 700));
    await page.waitForTimeout(150);
    const historyBefore = diagnostics.historyBefore = await scrollSnapshot();
    await navigate("/autopilot?tab=team");
    await page.goBack(); await ready(); await page.waitForTimeout(120);
    assert.equal(new URL(page.url()).pathname, "/portfolio");
    const historyAfter = diagnostics.historyAfter = await scrollSnapshot();
    assert.ok(Math.abs(historyAfter.y - historyBefore.y) < 5,
      `Back lost entry scroll position: before=${historyBefore.y}, actual=${historyAfter.y}; ${JSON.stringify({ before: historyBefore, after: historyAfter })}`);
    await page.goForward(); await ready();
    assert.equal(new URL(page.url()).pathname, "/autopilot");

    // Production has short accounts with real charts, and navigation normally
    // happens through a visible sticky/fixed link rather than a direct go() call.
    shortPortfolio = true;
    await navigate("/portfolio");
    await page.waitForFunction(() => document.querySelector("#eq-plot canvas"));
    await page.evaluate(() => document.fonts.ready);
    assert.equal(await page.locator("#p-table tbody tr").count(), 2);
    const nearBottom = await page.evaluate(() => {
      const root = document.scrollingElement;
      const target = Math.max(0, root.scrollHeight - root.clientHeight - 24);
      scrollTo({ top: target, left: 0, behavior: "instant" });
      return target;
    });
    assert.ok(nearBottom > 0, "short portfolio must have a nonzero scroll position to restore");
    await page.waitForFunction((target) => Math.abs(scrollY - target) < 2, nearBottom);
    await page.waitForTimeout(150);
    await page.evaluate(() => { window.__navigationTrace = []; });
    const shortBefore = diagnostics.shortHistoryBefore = await scrollSnapshot();
    const pilotLink = page.locator(mobile ? '#mobile a[href="/autopilot"]' : '#top .main-nav a[href="/autopilot"]');
    await pilotLink.click();
    await ready();
    assert.equal(new URL(page.url()).pathname, "/autopilot");
    diagnostics.shortAutopilot = await scrollSnapshot();
    await page.goBack(); await ready();
    await page.waitForFunction(() => document.querySelector("#eq-plot canvas"));
    await page.waitForTimeout(300);
    const shortAfter = diagnostics.shortHistoryAfter = await scrollSnapshot();
    diagnostics.navigationTrace = await page.evaluate(() => window.__navigationTrace);
    assert.ok(Math.abs(shortAfter.y - shortBefore.y) < 5,
      `Back after a real navigation click lost the short portfolio position: before=${shortBefore.y}, actual=${shortAfter.y}; ${JSON.stringify({ before: shortBefore, autopilot: diagnostics.shortAutopilot, after: shortAfter })}`);

    assert.equal(writes, 0, "UI regressions must not submit mutations");
    assert.deepEqual(unknown, [], "all fixture endpoints must be declared");
    assert.deepEqual(errors, [], "browser errors");
    results.push({ browser: name, viewport, checks: 10, status: "passed" });
    console.log(`${name}: 10 UI regression scenarios passed`);
  } catch (error) {
    diagnostics.failure = await scrollSnapshot().catch((snapshotError) => ({ error: snapshotError.message }));
    diagnostics.navigationTrace = await page.evaluate(() => window.__navigationTrace).catch(() => []);
    const report = { browser: name, error: error.stack, diagnostics, errors, unknown, requests };
    console.error("UI_REGRESSION_FAILURE " + JSON.stringify(report));
    await mkdir(path.join(root, "test-results"), { recursive: true });
    await page.screenshot({ path: path.join(root, "test-results", `${name}-failure.png`), fullPage: true }).catch(() => {});
    await writeFile(path.join(root, "test-results", `${name}-failure.json`), JSON.stringify(report, null, 2));
    throw error;
  } finally { await context.close(); await browser.close(); }
}

try {
  await exercise("chromium-mobile", chromium, { width: 390, height: 844 }, true);
  await exercise("webkit-mobile", webkit, { width: 390, height: 844 }, true);
  await exercise("chromium-desktop", chromium, { width: 1440, height: 900 }, false);
  await mkdir(path.join(root, "test-results"), { recursive: true });
  await writeFile(path.join(root, "test-results", "ui-regression.json"), JSON.stringify(results, null, 2));
} finally { await new Promise((resolve) => server.close(resolve)); }
