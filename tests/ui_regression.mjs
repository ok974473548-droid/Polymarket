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
const types = { ".js": "text/javascript", ".css": "text/css", ".html": "text/html", ".svg": "image/svg+xml", ".woff2": "font/woff2", ".webmanifest": "application/manifest+json", ".png": "image/png" };
const server = createServer(async (req, res) => {
  const pathname = new URL(req.url, "http://local").pathname;
  const mapped = { "/favicon.ico": "static/favicon.svg", "/manifest.webmanifest": "static/manifest.webmanifest", "/sw.js": "static/sw.js" };
  const relative = pathname.startsWith("/static/") ? pathname.slice(1) : mapped[pathname] || "static/index.html";
  const file = path.resolve(root, relative);
  if (!file.startsWith(root + path.sep)) { res.writeHead(403).end(); return; }
  try {
    let body = await readFile(file);
    if (relative === "static/index.html" || relative === "static/sw.js") body = Buffer.from(body.toString().replaceAll("{{VERSION}}", version));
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
const selectedBrowser = process.env.UI_BROWSER;
const statesOnly = process.argv.includes("--route-states");
if (selectedBrowser && !["chromium", "webkit"].includes(selectedBrowser)) throw new Error("UI_BROWSER must be chromium or webkit");

async function exercise(name, browserType, viewport, mobile) {
  const executablePath = browserType === chromium ? process.env.UI_CHROMIUM_PATH : undefined;
  const browser = await browserType.launch({ headless: true, ...(executablePath ? { executablePath } : {}) });
  const context = await browser.newContext({ viewport, isMobile: mobile, hasTouch: mobile, deviceScaleFactor: 1, serviceWorkers: "block" });
  const page = await context.newPage();
  page.setDefaultTimeout(12000);
  const errors = [], unknown = [], requests = [], counts = new Map(), diagnostics = {};
  const expectedHttpErrors = new Set(), consoleErrors = [], consoleWarnings = [];
  const startedAt = Date.now();
  diagnostics.lifecycle = [];
  const lifecycle = (event, details = {}) => diagnostics.lifecycle.push({ at: Date.now() - startedAt, event, ...details });
  browser.on("disconnected", () => lifecycle("browser-disconnected"));
  context.on("close", () => lifecycle("context-closed"));
  page.on("close", () => lifecycle("page-closed"));
  page.on("crash", () => lifecycle("page-crashed"));
  page.on("framenavigated", (frame) => { if (frame === page.mainFrame()) lifecycle("document-committed", { url: frame.url() }); });
  page.on("domcontentloaded", () => lifecycle("dom-content-loaded", { url: page.url() }));
  page.on("load", () => lifecycle("document-loaded", { url: page.url() }));
  page.on("console", (message) => {
    const value = message.text();
    if (value.startsWith("UI_LIFECYCLE ") && diagnostics.lifecycle.length < 200) lifecycle("window-lifecycle", { message: value.slice(13, 2000) });
    const url = message.location().url;
    const expected = expectedHttpErrors.has(url) && /Failed to load resource.*status of (400|503)/.test(value);
    if (message.type() === "error" && !expected) consoleErrors.push({ url, value });
    if (message.type() === "warning" && value !== "Service Worker registration blocked by Playwright") consoleWarnings.push({ url, value });
  });
  page.on("dialog", async (dialog) => {
    lifecycle("native-dialog", { type: dialog.type(), message: dialog.message() });
    await dialog.dismiss().catch((error) => lifecycle("dialog-dismiss-failed", { message: error.message }));
  });
  page.on("response", (response) => {
    if (response.request().isNavigationRequest()) lifecycle("document-response", { url: response.url(), status: response.status() });
  });
  page.on("requestfinished", (request) => { if (request.isNavigationRequest()) lifecycle("document-finished", { url: request.url() }); });
  page.on("requestfailed", (request) => lifecycle("request-failed", { url: request.url(), failure: request.failure()?.errorText }));
  await context.tracing.start({ screenshots: true, snapshots: true, sources: true });
  let priceRevision = 0, apDelay = 0, writes = 0, riskPaused = false, riskDataPaused = false;
  let pilotEnabled = true, trialExhausted = false, delayedSearch = false, paletteDelay = 0, moneyDelay = 0, noPositions = false;
  let readOverride = null;
  const mainAccount = account(1, "main", "Основной счёт"), pilotAccount = account(2, "copy", "Автопилот"), copyAccount = account(3, "copy", "Политика");
  const positions = Array.from({ length: 60 }, (_, i) => ({ token: String(i + 1), condition: String(i + 100), event_slug: `fixture-${i}`, title: `Тестовый рынок ${i + 1}: произойдёт ли событие?`, outcome: "Yes", image: "", avg: .4, price: .5, shares: 20, cost: 8, value: 10, pnl: 2, to_win: 20, updated: now - i }));
  const analysis = { requested: "auto", selected_days: 90, reason: "За 90 дней достаточно завершённых событий", events: 32, sufficient: true, pending: false, cohort_basis: "opened_at", cohort_label: "По дате открытия позиции", partial: false, as_of: now,
    model_costs: { approximate: true, fee_rate: .05, label: "Историческая модель: оценочные комиссии и исполнение" },
    windows: [7, 30, 90, 180].map((days, i) => ({ days, available: true, bets: [6, 18, 120, 200][i], events: [4, 14, 32, 48][i], roi: .12, skill_edge: .06, wr: .6, sufficient: i > 1 })) };
  const player = (i) => ({ wallet: wallet(i), name: `Трейдер ${i}`, image: "", score: 80, kind_label: "Направленный", active_since: now - 864000, share: 250, used: 100, analysis,
    profile: { wr: .6, lb: .53, roi: .12, n: 120, wins: 72, avg_entry: .4, max_dd: 1.5, analysis },
    copies: { closed: 10, wins: 6, losses: 4, wr: .6, pnl: 25, realized: 20, open_cost: 100, open_value: 105 },
    copies_lifetime: { closed: 10, wins: 6, losses: 4, wr: .6, pnl: 25, realized: 20, open_cost: 100, open_value: 105,
      unvalued_positions: i === 3 ? 1 : 0, stale_positions: i === 4 ? 1 : 0, valuation_complete: i !== 3 && i !== 4 },
    copies_episode: { closed: 2, wins: 1, losses: 1, wr: .5, pnl: 5, realized: 3, open_cost: 40, open_value: 42 },
    risk: { version: 2, state: [3, 4].includes(i) ? "paused" : i === 1 ? "reduced" : "normal", multiplier: [3, 4].includes(i) ? 0 : i === 1 ? .5 : 1, data_paused: [3, 4].includes(i), pause_latched: false,
      reason: [3, 4].includes(i) ? "Покупки ждут свежие котировки" : i === 1 ? "Возврат прибыли 20%: новые вложения сокращены" : "Риск в пределах лимитов", baseline: 250, profit_peak: 31.25, profit_protected: true, giveback_pct: 20, trial: i === 2, trial_events: 2, trial_need_events: 5, updated: now },
    probation: { days: 8, need_days: 14, shadow: { new: 8, decided: 5, wins: 3, wr: .6, completed_events: 4 }, ready: false, early_ok: false, need_bets: 5, need_events: 15 } });
  const events = Array.from({ length: 30 }, (_, i) => ({ id: i + 1, at: now - i * 60, leader: wallet(i + 1), side: "buy", outcome: "Yes", status: "filled", amount: 10, shares: 20, price: .5, fee: .1, leader_size: 100, leader_price: .48, leader_ts: now - i * 60 - 2, detected: now - i * 60 - 1, source: "stream", event_slug: `fixture-${i}`, title: `Копия на тестовый рынок ${i + 1}`, copy_trade_id: 1, image: "" }));
  const pilot = () => ({ settings: { ...settings, active_count: 20, bench_size: 12, enabled: pilotEnabled }, defaults: settings, enabled: pilotEnabled,
    account: { ...pilotAccount, total: pilotAccount.total + priceRevision }, share: 100, selections: {}, payout_price: .65,
    risk: { version: 2, state: riskPaused || riskDataPaused ? "paused" : "normal", buy_paused: riskPaused || riskDataPaused, drawdown_latched: riskPaused, data_paused: riskDataPaused, valuation_complete: !riskDataPaused, reason: riskPaused ? "Просадка достигла 10%" : "", drawdown_pct: riskPaused ? 10 : 0, limit_pct: 10, equity: 2000, high_water: 2000, adjusted_equity: 2000, net_flows: 0, baseline_equity: 2000, updated: now, trial: { budget: 200, used: trialExhausted ? 200 : 80, remaining: trialExhausted ? 0 : 120, pct: 10 } },
    stats: { closed: 20, wins: 12, wr: .6, open: 30, waiting: 0, expected_wr: .6, expected_roi: .12 },
    players: { active: Array.from({ length: 20 }, (_, i) => player(i + 1)), bench: Array.from({ length: 12 }, (_, i) => player(i + 31)), retired: [], banned: [] },
    scout: { profiled: 5000, total: 5000 }, swaps_today: 1, reviewed: now });
  const fixture = (url) => {
    switch (url.pathname) {
      case "/api/passkeys": return [];   // 1.46: the lock asks once whether this person has keys
      case "/api/session": return { user: { id: 1, username: "fixture", is_admin: true }, setup: false, account: mainAccount, unread: 0 };
      case "/api/watchlist": case "/api/hot": return [];
      case "/api/first-steps": return { bet: true, watch: true, copy: true, autopilot: true };
      case "/api/notifications": return { rows: [], unread: 0 };
      case "/api/autopilot": return pilot();
      case "/api/autopilot/backtest": return { result: null };
      case "/api/prices": return Array.from({ length: 30 }, (_, i) => [now - (29 - i) * 3600, 0.4 + (i % 5) / 50]);
      case "/api/autopilot/summary": {
        const period = (total, closed, wins) => ({ total, pct: total / 2000, closed, wins, wr: closed ? wins / closed : null });
        return { profit: 100, equity: 2000, at: now, periods: { all: period(100, 20, 12), "30d": period(60, 10, 6), "7d": period(20, 4, 3), "1d": period(5, 1, 1) },
          curve: Array.from({ length: 48 }, (_, i) => [now - (47 - i) * 3600, i * 2]), daily: Array.from({ length: 7 }, (_, i) => [now - (6 - i) * 86400, i % 3 ? 4 : -2]),
          open: Array.from({ length: 3 }, (_, i) => ({ token_id: "fixture-" + i, condition_id: "c" + i, title: `Копия на тестовый рынок ${i + 1}`, outcome: "Yes",
            event_slug: "fixture-" + i, image: "", wallet: wallet(i + 1), cost: 10, bought: 20, shares: 20, entry: .5, price: .6, value: 12, result: 2, leader_out: i === 2,
            // the second player has Polymarket's default name: one 53-character word (1.34.1 widened the phone layout)
            player: i === 1 ? "0x4bfb41d5b3570defd03c39a9a4d8de6bd8b8982e-1717171717" : `Игрок ${i + 1}`, end: i === 1 ? now - 3600 : now + (i + 1) * 43200 })),
          attention: [{ kind: "soon", title: "Копия на тестовый рынок 1", event_slug: "fixture-0", payout: 20, end: now + 43200 }] };
      }
      case "/api/autopilot/log": return Array.from({ length: 6 }, (_, i) => ({ kind: "review", text: `Проверка команды ${i + 1}`, at: now - i * 60 }));
      case "/api/autopilot/events": return events;
      case "/api/autopilot/candidates": {
        const phrase = url.searchParams.get("q");
        return { scout: { profiled: 5000, total: 5000 }, rows: phrase ? [{ wallet: wallet(199), name: phrase, image: "", kind_label: "Направленный",
          score: 80, n: 120, wr: .6, lb: .53, roi: .12, new_14d: 10, slip: .01, skill_edge: .06, analysis, passed: true, failed: [] }] : [] };
      }
      case "/api/autopilot/player": {
        const card = player(parseInt(url.searchParams.get("wallet").slice(-4), 16));
        return { ...card, card, metrics: card.profile, profiled: now, facts: {}, categories: [], recent_bets: [], verdict: { score: 80, passed: true, failed: [], analysis, checks: [
          { key: "events", label: "Завершённые события", role: "hard", ok: true, value: 32, need: "≥ 15" },
          { key: "wr", label: "Доля выигрышей", role: "diagnostic", ok: false, value: 50, need: "Диагностика", reason: "Не исключает прибыльного игрока" },
        ] } };
      }
      case "/api/autopilot/decisions": return [{ id: 1, at: now, kind: "reduced", wallet: url.searchParams.get("wallet"), policy_version: 2, reason: "Возврат прибыли 20%: новые вложения сокращены", snapshot: {} }];
      case "/api/account": return mainAccount;
      case "/api/accounts/summary": return { accounts: [{ ...mainAccount, total: mainAccount.total + priceRevision, profit: mainAccount.profit + priceRevision }, pilotAccount, copyAccount], autopilot_account_id: 2 };
      case "/api/account/history": return [];
      case "/api/account/positions": return noPositions ? [] : positions.map((item) => ({ ...item, price: item.price + priceRevision / 1000 }));
      case "/api/account/orders": return positions.map((item, i) => ({ ...item, id: i + 1, side: "buy", type: "limit", filled: 0, status: "open", expires: 0 }));
      case "/api/account/activity": return [];
      case "/api/copy/profiles": return [copyAccount];
      case "/api/copy/events": return events;
      case "/api/copy/trades": return [];
      case "/api/home": return { volume: { data: { total24h: 10000, previous24h: 9000, chart: [] } }, markets: { count: 60, series: [] } };
      case "/api/traders": {
        const phrase = url.searchParams.get("search") || "Трейдер";
        const rows = Array.from({ length: 10 }, (_, i) => ({ wallet: wallet(i + 100), name: `${phrase} ${i + 1}`, rank: i + 1,
          image: "", stats_at: now, positions: 20, active: 5, gains: 120, losses: 20, win_rate: 60, networth: 1000, pnl: 100, tags: [] }));
        return { rows, total: rows.length, ready: rows.length, page: 1, size: 10, sort: "pnl", dir: "desc", category: "overall", tags: {}, ranges: {},
          hist: { win: Array.from({ length: 20 }, (_, i) => Math.round(40 * Math.exp(-((i - 11) ** 2) / 12))) } };
      }
      case "/api/tags": {
        const phrase = url.searchParams.get("q") || "Тема";
        return { at: now, events: 60, rows: [{ slug: "fixture-topic", label: `${phrase}: тема`, count: 10 }] };
      }
      case "/api/search/home": return { recent: [], opened: [], saved: [], trending: [], top_traders: [], index: { events: 60, traders: 10, tags: 1 } };
      case "/api/search/saved": return { rows: [] };
      case "/api/search": return { groups: { events: { total: 10, rows: [{ kind: "event", key: "fixture-search", title: `Результат: ${url.searchParams.get("q")}`,
        url: "/event/fixture-search", image: "", data: { top: [], volume24h: 1000 } }] } }, parsed: { chips: [], words: [] }, notes: [] };
      case "/api/search/full": return { kind: url.searchParams.get("kind") || "all", groups: {}, rows: [], total: 0, filters: {}, parsed: { chips: [], words: [] }, notes: [] };
      case "/api/markets": return { data: positions.slice(0, 20).map((item) => ({ slug: item.event_slug, title: item.title, image: "", volume: 1000, contracts: [{ condition: item.condition, outcomes: [{ name: "Yes", price: .5 }, { name: "No", price: .5 }] }] })), fetched: now, stale: false };
      default: unknown.push(url.pathname); return { error: "Unknown fixture " + url.pathname };
    }
  };
  page.on("pageerror", (error) => errors.push(error.message));
  await context.addInitScript(() => {
    const report = (event, persisted) => console.info("UI_LIFECYCLE " + JSON.stringify({ event, persisted, url: location.href, visibility: document.visibilityState }));
    for (const type of ["pagehide", "pageshow", "unload"]) addEventListener(type, (event) => {
      report(type, event.persisted);
      if (type === "pagehide") queueMicrotask(() => report("pagehide-microtask", event.persisted));
    });
    document.addEventListener("visibilitychange", () => report("visibilitychange"));
    window.__streams = [];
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
    if (route.request().method() !== "GET") {
      writes++;
      if (url.pathname === "/api/account/deposit" && moneyDelay) await sleep(moneyDelay);
      expectedHttpErrors.add(url.href);
      return route.fulfill({ status: 400, json: { error: "Mutations are disabled in UI fixtures" } });
    }
    const override = readOverride?.(url);
    const response = override ? await override : { json: fixture(url) };
    if (response.status >= 400) expectedHttpErrors.add(url.href);
    if (url.pathname === "/api/autopilot" && apDelay) await sleep(apDelay);
    if (url.pathname === "/api/search" && paletteDelay) await sleep(paletteDelay);
    if (delayedSearch && ["/api/traders", "/api/tags", "/api/autopilot/candidates"].includes(url.pathname)) {
      const phrase = url.searchParams.get("search") || url.searchParams.get("q");
      if (phrase) await sleep(phrase === "альфа" ? 1000 : 70);
    }
    try { await route.fulfill(response); } catch { /* navigation can cancel a delayed fixture */ }
  });
  const ready = () => page.waitForFunction(() => document.querySelector("#main h1") && !document.querySelector("#main").hasAttribute("aria-busy"));
  const navigate = async (url) => { await page.evaluate(async (url) => (await import("/static/js/core.js")).go(url), url); await ready(); };
  const refresh = async () => page.evaluate(async () => (await import("/static/js/core.js")).pageScope(document.querySelector("#main")).update());
  const scrollSnapshot = () => page.evaluate(() => ({
    y: scrollY, x: scrollX, left: document.querySelector(".ap-tabs")?.scrollLeft,
    height: document.documentElement.scrollHeight, viewport: { width: innerWidth, height: innerHeight },
    busy: document.querySelector("#main")?.hasAttribute("aria-busy"),
    strips: [...document.querySelectorAll("#main .tabs, #main .cat-tabs, #main .chips")].map((element) => ({
      id: element.id, classes: element.className, left: element.scrollLeft,
      width: element.clientWidth, scrollWidth: element.scrollWidth,
      snap: getComputedStyle(element).scrollSnapType,
    })),
  }));
  async function routeStates() {
    const error = { status: 503, json: { error: "Проверка чтения" } };
    const holds = new Map();
    const defer = pathname => {
      const request = Promise.withResolvers();
      holds.set(pathname, request);
      return request.resolve;
    };
    const go = url => page.goto(base + url, { waitUntil: "domcontentloaded" });
    const issues = [];
    readOverride = url => holds.get(url.pathname)?.promise;
    try {
      const session = defer("/api/session");
      await go("/watchlist");
      await page.getByLabel("Загрузка страницы").waitFor();
      assert.equal(await page.locator("#main .gate").count(), 0);
      holds.delete("/api/session");
      session(error);
      const retry = page.locator("#main [data-boot]");
      await retry.waitFor();
      await retry.click();
      await page.getByText("Здесь пока пусто", { exact: true }).waitFor();

      const home = defer("/api/home");
      await go("/");
      await page.locator("#featured .sk-block").waitFor();
      await page.locator("#home-list .mcard").first().waitFor();
      holds.delete("/api/home");
      home(error);
      await page.locator("#featured .error-box").waitFor();
      if (await page.locator("#kpis .sk-block").count()) issues.push("home KPI still loading after the overview request failed");
      await page.locator("#featured [data-retry]").click();
      await page.getByText("Нет данных о событиях.", { exact: true }).waitFor();

      const markets = defer("/api/markets");
      await go("/markets?category=politics");
      await page.locator("#mgrid").waitFor({ state: "attached" });
      if (!await page.getByLabel("Загрузка рынков").isVisible()) issues.push("market catalog has no initial loading state");
      holds.delete("/api/markets");
      markets(error);
      await page.locator("#m-list .error-box").waitFor();
      await refresh();
      await page.locator("#mgrid .mcard").first().waitFor();
      if (await page.locator("#m-list .error-box").count()) issues.push("market catalog kept a stale error after a successful refresh");

      readOverride = url => {
        if (url.pathname === "/api/markets") return { json: { data: [], fetched: now } };
        if (url.pathname === "/api/tags") return { json: { rows: [], at: now, events: 0 } };
        if (url.pathname === "/api/account/positions") return { json: [] };
      };
      for (const [url, empty] of [["/markets", "Активных рынков в этой категории нет."], ["/tags?q=нет", "Теги не найдены"],
        ["/search?q=нет&kind=events", "Ничего не найдено"], ["/portfolio", "Нет открытых позиций"]]) {
        await go(url);
        await page.locator("#main").getByText(empty, { exact: true }).waitFor();
      }

      readOverride = url => holds.get(url.pathname)?.promise;
      await go("/markets");
      await ready();
      await page.locator("#mgrid .mcard").first().waitFor();
      await page.evaluate(() => scrollTo(0, 800));
      await page.waitForFunction(() => scrollY === 800);
      const traders = defer("/api/traders"), accounts = defer("/api/accounts/summary");
      const trigger = async (to, endpoint) => {
        const sent = page.waitForRequest(request => new URL(request.url()).pathname === endpoint);
        await page.evaluate(async url => (await import("/static/js/core.js")).go(url), to);
        await sent;
      };
      await trigger("/traders", "/api/traders");
      await trigger("/portfolio", "/api/accounts/summary");
      await navigate("/tags");
      traders({ json: fixture(new URL("/api/traders", base)) });
      accounts({ json: fixture(new URL("/api/accounts/summary", base)) });
      await page.evaluate(() => new Promise(resolve => requestAnimationFrame(() => requestAnimationFrame(resolve))));
      assert.equal(await page.locator("main").count(), 1);
      assert.equal(await page.locator("main.leaving, main[data-next]").count(), 0);
      assert.equal(await page.locator("#main h1").textContent(), "Теги");
      assert.equal(new URL(page.url()).pathname, "/tags");
      // A fresh, settled route gets its prior scroll position after browser Back.
      readOverride = null;
      await go("/markets");
      await ready();
      await page.evaluate(() => scrollTo(0, 800));
      await page.waitForFunction(() => scrollY === 800);
      await navigate("/tags");
      await page.goBack({ waitUntil: "commit" });
      await page.waitForFunction(() => location.pathname === "/markets" && scrollY === 800);
      assert.deepEqual(issues, []);
    } finally {
      readOverride = null;
      for (const pending of holds.values()) pending.resolve(error);
    }
  }
  try {
    if (statesOnly) {
      await routeStates();
      assert.deepEqual(consoleErrors, [], "unexpected console errors");
      assert.deepEqual(errors, [], "browser errors");
      assert.deepEqual(unknown, [], "all fixture endpoints must be declared");
      await context.tracing.stop();
      console.log(`${name}: route states, retry, quick navigation and Back passed, ${consoleWarnings.length} console warnings`);
      return;
    }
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
    // Window changes, evidence validation and disabled legacy exclusions are usable in the same editor.
    await page.locator('[data-set-tab="1"]').click();
    await page.locator('dialog[open] select[name="history_window"]').selectOption("7");
    await page.locator('dialog[open] input[name="history_min_events"]').fill("4");
    await page.waitForFunction(() => document.querySelector('#set-form [name="history_min_events"]')?.getAttribute("aria-invalid") === "true");
    await page.evaluate(() => { window.__saveIconBeforeClick = document.querySelector("#set-save svg"); });
    await page.locator("#set-save").click();
    await page.waitForFunction(() => {
      const error = document.querySelector("#set-error");
      return error && !error.hidden && /Допустимо/.test(error.textContent);
    });
    assert.match(await page.locator("#set-error").textContent(), /Допустимо/);
    assert.equal(await page.evaluate(() => document.querySelector("#set-save svg") === window.__saveIconBeforeClick), true,
      "committing an input must preserve Save's children until the actual click is handled");
    assert.equal(writes, 0, "invalid evidence must be rejected before an API write");
    await page.locator('dialog[open] input[name="history_min_events"]').fill("15");
    await refresh();
    assert.equal(await page.locator('dialog[open] select[name="history_window"]').inputValue(), "7");
    await page.locator('[data-set-mode="all"]').click();
    await page.locator('[data-set-tab="5"]').click();
    assert.equal(await page.locator('dialog[open] input[name="loss_streak"]').isDisabled(), true);
    assert.equal(await page.locator('dialog[open] input[name="recent_min_wr"]').isDisabled(), true);
    assert.equal(await page.locator('dialog[open] input[name="profit_giveback_pct"]').isEnabled(), true);
    await page.locator("#set-cancel").click();
    await page.locator("dialog[open] [data-ok]").last().click();
    await page.waitForFunction(() => !document.querySelector("dialog[open]"));

    // Lifetime copy profit, current episode, analysis windows and decision reasons stay distinct.
    await navigate("/autopilot?tab=team");
    assert.equal(await page.locator('[data-key="' + wallet(3) + '"] .pl-copy-result strong').textContent(), "—", "missing marks are not a zero return");
    assert.match(await page.locator('[data-key="' + wallet(4) + '"] .pl-copy-result strong').textContent(), /≈/, "stale valuation must be labelled");
    await page.locator('[data-detail="' + wallet(1) + '"]').first().click();
    await page.locator("dialog[open] .ap-window-table").waitFor();
    assert.equal(await page.locator("dialog[open] .ap-window-table tbody tr").count(), 4);
    assert.match(await page.locator(".ap-player-results > div").nth(0).textContent(), /25/);
    assert.match(await page.locator(".ap-player-results > div").nth(2).textContent(), /5/);
    assert.match(await page.locator(".ap-player-policy").textContent(), /Вложения уменьшены/);
    assert.match(await page.locator(".ap-policy-checks .is-warning").textContent(), /Для наблюдения/);
    assert.match(await page.locator(".ap-decision-list").textContent(), /новые вложения сокращены/);
    await page.locator("dialog[open] .modal-head [data-close]").click();
    await page.waitForFunction(() => !document.querySelector("dialog[open]"));

    // A risk reset requires a separate explicit decision; dismissing it never changes the baseline.
    riskPaused = true;
    await refresh();
    assert.match(await page.locator("#ap-policy-status").textContent(), /их убытки могут увеличить просадку/);
    await page.locator('[data-risk-reset="portfolio"]').click();
    assert.match(await page.locator("dialog[open] .modal-body").textContent(), /новой базой отсчёта просадки/);
    await page.locator("dialog[open] .modal-actions [data-close]").click();
    await page.waitForFunction(() => !document.querySelector("dialog[open]"));
    assert.equal(counts.get("/api/autopilot/risk/reset") || 0, 0);
    assert.equal(writes, 0);
    riskPaused = false;
    riskDataPaused = true;
    await refresh();
    assert.match(await page.locator("#ap-policy-status").textContent(), /сбрасывать базу не нужно/);
    assert.equal(await page.locator('[data-risk-reset="portfolio"]').count(), 0, "missing quotes must not encourage a risk reset");
    riskDataPaused = false;
    await refresh();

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
    assert.equal(writes, 0, "navigation and inspection must not submit mutations");

    // Effective buying status includes account-wide stops and the aggregate trial budget.
    const trialCard = () => page.locator('[data-key="' + wallet(2) + '"]');
    for (const [state, label] of [["disabled", /Автопилот выключен/], ["paused", /Общая пауза покупок/], ["trial", /Ожидает бюджета испытания/]]) {
      pilotEnabled = state !== "disabled";
      riskPaused = state === "paused";
      trialExhausted = state === "trial";
      await refresh();
      assert.match(await trialCard().textContent(), label, `effective status: ${state}`);
      assert.doesNotMatch(await trialCard().locator(".pl-head").textContent(), /Копируется/, `blocked player advertised as copying: ${state}`);
      assert.match(await trialCard().locator(".pl-stats").textContent(), /Новые вложения(?: сейчас)?\s*0%/);
    }
    pilotEnabled = true; riskPaused = false; trialExhausted = false;
    await refresh();

    // Money, position actions and order cancellation fit without horizontal page scrolling.
    await mkdir(path.join(root, "test-results"), { recursive: true });
    for (const width of [390, 320]) {
      await page.setViewportSize({ width, height: 844 });
      await navigate("/portfolio");
      await page.locator("#p-table [data-sell]").first().scrollIntoViewIfNeeded();
      const positionLayout = await page.locator("#p-table").evaluate((table) => {
        const button = table.querySelector("[data-sell]").getBoundingClientRect();
        return { pageWidth: document.documentElement.scrollWidth, width: innerWidth, tableWidth: table.clientWidth, tableScroll: table.scrollWidth,
          left: button.left, right: button.right, top: button.top, bottom: button.bottom, height: innerHeight };
      });
      assert.ok(positionLayout.pageWidth <= positionLayout.width + 1, `portfolio page overflow at ${width}: ${JSON.stringify(positionLayout)}`);
      assert.ok(positionLayout.tableScroll <= positionLayout.tableWidth + 1, `positions still require horizontal scrolling at ${width}`);
      assert.ok(positionLayout.left >= 0 && positionLayout.right <= width + 1 && positionLayout.top >= 0 && positionLayout.bottom <= positionLayout.height + 1,
        `Sell is outside the visible position card: ${JSON.stringify(positionLayout)}`);
      if (mobile && width === 390) await page.screenshot({ path: path.join(root, "test-results", `${name}-portfolio-390.png`) });
      await navigate("/portfolio?tab=orders");
      await page.locator("#o-table [data-cancel]").first().scrollIntoViewIfNeeded();
      const orderLayout = await page.locator("#o-table").evaluate((table) => {
        const button = table.querySelector("[data-cancel]").getBoundingClientRect();
        return { pageWidth: document.documentElement.scrollWidth, width: innerWidth, tableWidth: table.clientWidth, tableScroll: table.scrollWidth, left: button.left, right: button.right };
      });
      assert.ok(orderLayout.pageWidth <= width + 1 && orderLayout.tableScroll <= orderLayout.tableWidth + 1 && orderLayout.left >= 0 && orderLayout.right <= width + 1,
        `open orders overflow at ${width}: ${JSON.stringify(orderLayout)}`);
    }

    // A deep link exposes the selected tab horizontally without moving the whole page.
    await page.setViewportSize({ width: 390, height: 844 });
    diagnostics.beforeDeepLink = await page.evaluate(() => ({ url: location.href, history: history.state, readyState: document.readyState, dialogs: document.querySelectorAll("dialog[open]").length }));
    await page.goto(base + "/autopilot?tab=settings"); await ready();
    await page.waitForFunction(() => {
      const link = document.querySelector('.ap-tabs a.cur'), strip = link?.closest('.ap-tabs');
      if (!link || !strip) return false;
      const a = link.getBoundingClientRect(), b = strip.getBoundingClientRect();
      return a.left >= b.left - 1 && a.right <= b.right + 1;
    });
    const deepLinkY = await page.evaluate(() => scrollY);
    assert.ok(deepLinkY < 2, `revealing the selected tab moved the page to ${deepLinkY}`);
    await refresh();
    assert.ok(Math.abs(await page.evaluate(() => scrollY) - deepLinkY) < 2, "quiet refresh moved the deep-linked page");

    // A long one-word player name must not widen the page: Chrome on Android then widens the layout viewport, and the
    // fixed bottom bar and sheets slide past the right and bottom edges (1.34.1). A settled bet reads «решается».
    if (mobile) {
      await page.setViewportSize({ width: 360, height: 780 });
      await navigate("/autopilot");
      const wide = await page.evaluate(() => {
        const bar = document.querySelector(".mobilebar").getBoundingClientRect();
        return { page: document.documentElement.scrollWidth, width: innerWidth, layout: document.documentElement.clientWidth, barRight: bar.right, barBottom: bar.bottom, height: innerHeight,
          mob: [...document.querySelectorAll(".apo-mob")].map((n) => n.textContent.trim()), names: [...document.querySelectorAll(".apo-pl")].map((n) => n.textContent) };
      });
      diagnostics.longName = wide;
      assert.ok(wide.page <= 361 && wide.width <= 361 && wide.barRight <= 361 && wide.barBottom <= wide.height + 1, `a long player name widened the phone layout: ${JSON.stringify(wide)}`);
      assert.ok(wide.names.includes("0x0000…0002") && !wide.names.some((n) => n.includes("-1717")), `default Polymarket names are shown as the short address: ${JSON.stringify(wide.names)}`);
      assert.ok(wide.mob.some((t) => t.endsWith("решается")) && !wide.mob.some((t) => /итог через (решается|сегодня|завтра)/.test(t)), `settlement phrase: ${JSON.stringify(wide.mob)}`);
      // 1.35: the dock with a round search and the page toolbar replace the bottom menu and «+», all inside the screen
      const dock = await page.evaluate(() => {
        const s = document.querySelector(".dock-search")?.getBoundingClientRect(), tb = document.querySelector(".nb-toolbar:not([hidden])"), t = tb?.getBoundingClientRect();
        return { fab: !!document.querySelector(".nb-fab"), search: s ? { right: s.right, bottom: s.bottom } : null, toolbar: tb ? [...tb.querySelectorAll(".tb-b")].map((b) => b.textContent.trim()) : null,
          left: t?.left, right: t?.right, bento: !!document.querySelector(".apo-bento .t-play"), stack: document.querySelector(".apo-bets")?.className };
      });
      diagnostics.dock = dock;
      assert.equal(dock.fab, false, "the old «+» button is gone");
      assert.ok(dock.search && dock.search.right <= 361 && dock.search.bottom <= 781, `dock search outside the screen: ${JSON.stringify(dock)}`);
      assert.ok(dock.toolbar?.some((t) => /Пауза|Включить/.test(t)) && dock.left >= 0 && dock.right <= 361, `autopilot toolbar: ${JSON.stringify(dock)}`);
      assert.ok(dock.bento && /stack/.test(dock.stack || ""), `bento and the stack of tickets: ${JSON.stringify(dock)}`);
      // the stack fans out on the first tap; a tap on a ticket opens it to the whole screen; Escape folds it back
      await page.locator(".apo-bets .apo-bet:not(.apo-hd)").first().click();
      assert.equal(await page.evaluate(() => document.querySelector(".apo-bets").classList.contains("fan")), true, "the stack did not fan out");
      await page.locator(".apo-bets .apo-bet:not(.apo-hd)").first().click();
      await page.waitForSelector(".apo-full .apf-kv");
      await page.keyboard.press("Escape");
      await page.waitForFunction(() => !document.querySelector(".apo-full"));
      await page.setViewportSize(viewport);
    }

    // Short viewports retain a scrollable editor and reachable Save/Close controls.
    for (const size of [{ width: 844, height: 390 }, { width: 390, height: 500 }]) {
      await page.setViewportSize(size);
      await page.locator("#ap-settings").click();
      await page.getByRole("dialog", { name: "Настройки автопилота", exact: true }).waitFor();
      await page.locator('[data-set-tab="1"]').click();
      const lastInput = page.locator('[data-set-page="1"] input[name="min_recent"]');
      await lastInput.scrollIntoViewIfNeeded();
      const editor = await page.locator("dialog[open]").evaluate((dialog) => {
        const rect = (node) => { const r = node.getBoundingClientRect(); return { left: r.left, right: r.right, top: r.top, bottom: r.bottom, height: r.height }; };
        // 1.36: on a short phone screen the whole form scrolls (heading, category tabs and pages together), so the
        // settings are not squeezed under a tall header; on a wide screen the pages scroll inside the form
        const select = dialog.querySelector('select[name="history_window"]');
        const scroller = [dialog.querySelector(".apf-pages"), dialog.querySelector(".ap-settings-v2")]
          .find((n) => n && n.scrollHeight > n.clientHeight + 1 && /auto|scroll/.test(getComputedStyle(n).overflowY)) || dialog.querySelector(".apf-pages");
        const pages = scroller;
        return { width: innerWidth, height: innerHeight, dialog: rect(dialog), pages: rect(pages), scroller: pages.className, scrollHeight: pages.scrollHeight, clientHeight: pages.clientHeight,
          close: rect(dialog.querySelector(".modal-head [data-close]")), save: rect(dialog.querySelector("#set-save")),
          input: rect(dialog.querySelector('[name="min_recent"]')), footer: rect(dialog.querySelector(".apf-actions")),
          selectArrow: getComputedStyle(select).backgroundImage, selectAppearance: getComputedStyle(select).appearance };
      });
      diagnostics[`editor-${size.width}x${size.height}`] = editor;
      assert.ok(editor.pages.height >= 80 && editor.scrollHeight > editor.clientHeight, `editor content cannot scroll: ${JSON.stringify(editor)}`);
      for (const control of [editor.close, editor.save]) assert.ok(control.left >= 0 && control.right <= size.width + 1 && control.top >= 0 && control.bottom <= size.height + 1,
        `dialog action is outside ${size.width}x${size.height}: ${JSON.stringify(editor)}`);
      assert.ok(editor.input.top >= editor.pages.top - 1 && editor.input.bottom <= Math.min(editor.pages.bottom, editor.footer.top) + 1,
        `last field is hidden behind the editor footer: ${JSON.stringify(editor)}`);
      assert.ok(editor.selectAppearance !== "none" || editor.selectArrow !== "none", "a custom select lost its dropdown indicator");
      if (mobile) await page.screenshot({ path: path.join(root, "test-results", `${name}-settings-${size.width}x${size.height}.png`) });
      await page.locator("dialog[open] .modal-head [data-close]").click();
      await page.waitForFunction(() => !document.querySelector("dialog[open]"));
    }
    await page.setViewportSize(viewport);

    // Debounced searches keep the editing node and ignore an older, slower result.
    for (const [url, inputSelector, endpoint, resultSelector, param] of [
      ["/traders", "#tr-search", "/api/traders", "#board", "search"],
      ["/tags", "#tag-q", "/api/tags", "#tag-grid", "q"],
      ["/autopilot?tab=candidates", "#c-q", "/api/autopilot/candidates", "#c-table", "q"],
    ]) {
      await navigate(url);
      const input = page.locator(inputSelector), previousCount = counts.get(endpoint) || 0;
      await input.focus();
      await input.evaluate((node) => { window.__editingInput = node; });
      delayedSearch = true;
      await input.fill("альфа");
      await eventually(() => counts.get(endpoint) > previousCount, `${endpoint} did not start the first search`);
      await input.fill("бета ");
      await eventually(() => counts.get(endpoint) >= previousCount + 2, `${endpoint} did not start the newer search`);
      await page.waitForFunction((selector) => document.querySelector(selector)?.textContent.includes("бета"), resultSelector);
      await page.waitForTimeout(1100);
      assert.equal(await input.evaluate((node) => node === window.__editingInput && document.activeElement === node), true,
        `${inputSelector} was replaced or lost focus during results loading`);
      assert.equal(await input.inputValue(), "бета ", "typing must not be normalized by a completed response");
      assert.match(await page.locator(resultSelector).textContent(), /бета/);
      assert.doesNotMatch(await page.locator(resultSelector).textContent(), /альфа/);
      assert.equal(new URL(page.url()).searchParams.get(param), "бета");
      delayedSearch = false;
    }

    // An older palette lookup cannot replace commands; ordinary result links close the overlay.
    await page.locator("[data-palette]:visible").first().click();
    await page.getByRole("dialog", { name: "Умный поиск", exact: true }).waitFor();
    const paletteInput = page.locator("dialog.pal input"), paletteBefore = counts.get("/api/search") || 0;
    paletteDelay = 700;
    await paletteInput.fill("альфа");
    await eventually(() => counts.get("/api/search") > paletteBefore, "palette did not start the delayed lookup");
    await paletteInput.fill(">портфель");
    await page.waitForFunction(() => document.querySelector(".pal-list")?.textContent.includes("Портфель"));
    await page.waitForTimeout(800);
    assert.match(await page.locator(".pal-list").textContent(), /Портфель/);
    assert.doesNotMatch(await page.locator(".pal-list").textContent(), /Результат: альфа/);
    paletteDelay = 0;
    await paletteInput.fill("рынок");
    await page.locator(".pal-more").first().click();
    await ready();
    assert.equal(new URL(page.url()).pathname, "/search");
    assert.equal(await page.locator("dialog.pal[open]").count(), 0, "following a result group left the search overlay open");

    // An empty search is distinguishable from an account that owns no positions.
    await navigate("/portfolio");
    await page.locator("#p-q").fill("несуществующая позиция");
    assert.match(await page.locator("#p-table").textContent(), /По запросу ничего не найдено/);
    assert.doesNotMatch(await page.locator("#p-table").textContent(), /Нет открытых позиций/);
    await page.locator("[data-clear-position-search]").click();
    assert.equal(await page.locator("#p-q").inputValue(), "");
    assert.equal(await page.locator("#p-table tbody tr").count(), positions.length);
    noPositions = true;
    await refresh();
    assert.match(await page.locator("#p-table").textContent(), /Нет открытых позиций/);
    noPositions = false;

    // A dropdown closes with Escape and returns focus to its trigger.
    await navigate("/copy-trading");
    const profileTrigger = page.locator(".prof-switch > button");
    await profileTrigger.click();
    await page.locator(".prof-switch .menu a").first().focus();
    await page.keyboard.press("Escape");
    assert.equal(await profileTrigger.getAttribute("aria-expanded"), "false");
    assert.equal(await profileTrigger.evaluate((node) => document.activeElement === node), true);
    assert.equal(await page.locator(".prof-switch.open").count(), 0);

    // Repeated submit events cannot double-charge; a rejected fixture restores the form.
    assert.equal(writes, 0, "read-only flows submitted an unexpected mutation");
    await page.locator("#main [data-deposit]").first().click();
    await page.getByRole("dialog", { name: "Пополнить виртуальный счёт", exact: true }).waitFor();
    await page.locator('#money-form input[name="amount"]').fill("100");
    moneyDelay = 450;
    const moneyBefore = counts.get("/api/account/deposit") || 0;
    await page.locator("#money-form").evaluate((form) => { form.requestSubmit(); form.requestSubmit(); });
    assert.equal(await page.locator("#money-form").getAttribute("aria-busy"), "true");
    assert.equal(await page.locator("#money-form button.btn-primary").isDisabled(), true);
    await page.waitForFunction(() => {
      const form = document.querySelector("#money-form"), error = form?.querySelector(".form-error");
      return error && !error.hidden && form.getAttribute("aria-busy") !== "true";
    });
    assert.equal(counts.get("/api/account/deposit") - moneyBefore, 1, "a repeated submit sent duplicate money requests");
    assert.equal(writes, 1, "only the deliberately rejected money fixture may receive a write");
    assert.equal(await page.locator("#money-form button.btn-primary").isEnabled(), true, "failed request left the submit button disabled");
    await page.locator("dialog[open] .modal-head [data-close]").click();
    moneyDelay = 0;

    // 1.42: a loading placeholder is replaced, never turned into content (that was a layout shift on every first page)
    assert.equal(await page.evaluate(async () => {
      const { patchHTML } = await import("/static/js/dom-update.js");
      const host = document.createElement("div");
      host.innerHTML = '<div class="sk-block tall"></div>';
      const placeholder = host.firstElementChild;
      patchHTML(host, '<div class="card">Готово</div>');
      return host.firstElementChild !== placeholder && host.firstElementChild.classList.contains("card");
    }), true, "patchHTML reused the loading placeholder as content");
    // 1.42: the footer starts below the first screen, so a page that grows while loading does not push it down
    assert.ok(await page.evaluate(() => document.querySelector("#foot").getBoundingClientRect().top + scrollY >= innerHeight - 1), "the footer is on the first screen");
    // 1.42: text cut by an ellipsis shows itself in full in the shared tip (a mouse; a phone opens the item instead)
    if (!mobile) {
      await page.evaluate(() => {
        const b = document.createElement("b");
        b.id = "cut-probe";
        b.style.cssText = "display:block;width:60px;overflow:hidden;white-space:nowrap;text-overflow:ellipsis;position:fixed;top:200px;left:200px;z-index:9";
        b.textContent = "Очень длинное имя трейдера, которое не помещается";
        document.body.append(b);
      });
      await page.locator("#cut-probe").hover();
      await page.waitForFunction(() => document.querySelector("#nb-tip:not([hidden])")?.textContent === "Очень длинное имя трейдера, которое не помещается");
      await page.mouse.move(5, 5);
      await page.evaluate(() => document.querySelector("#cut-probe").remove());
    }

    // 1.45: the phone's back closes the open dialog first; the page and its address stay
    {
      const before = page.url();
      await page.locator("#main [data-deposit]").first().click();
      await page.locator("dialog[open]").waitFor();
      await page.goBack({ waitUntil: "commit" });
      await page.waitForFunction(() => !document.querySelector("dialog[open]"));
      assert.equal(page.url(), before, "back closed the dialog but also left the page");
    }

    await routeStates();
    assert.deepEqual(unknown, [], "all fixture endpoints must be declared");
    assert.deepEqual(consoleErrors, [], "unexpected console errors");
    assert.deepEqual(errors, [], "browser errors");
    await context.tracing.stop();
    results.push({ browser: name, viewport, checks: 31, consoleWarnings, status: "passed" });
    console.log(`${name}: 31 UI regression scenarios passed, ${consoleWarnings.length} console warnings`);
  } catch (error) {
    diagnostics.failure = await scrollSnapshot().catch((snapshotError) => ({ error: snapshotError.message }));
    await mkdir(path.join(root, "test-results"), { recursive: true });
    await context.tracing.stop({ path: path.join(root, "test-results", `${name}-trace.zip`) }).catch((traceError) => { diagnostics.traceError = traceError.message; });
    const report = { browser: name, error: error.stack, diagnostics, errors, consoleErrors, consoleWarnings, unknown, requests };
    console.error("UI_REGRESSION_FAILURE " + JSON.stringify(report));
    await page.screenshot({ path: path.join(root, "test-results", `${name}-failure.png`), fullPage: true }).catch(() => {});
    await writeFile(path.join(root, "test-results", `${name}-failure.json`), JSON.stringify(report, null, 2));
    throw error;
  } finally { await context.close(); await browser.close(); }
}

try {
  if (!selectedBrowser || selectedBrowser === "chromium") await exercise("chromium-mobile", chromium, { width: 390, height: 844 }, true);
  if (!selectedBrowser || selectedBrowser === "webkit") await exercise("webkit-mobile", webkit, { width: 390, height: 844 }, true);
  if (!selectedBrowser || selectedBrowser === "chromium") await exercise("chromium-desktop", chromium, { width: 1440, height: 900 }, false);
  await mkdir(path.join(root, "test-results"), { recursive: true });
  if (!statesOnly) await writeFile(path.join(root, "test-results", "ui-regression.json"), JSON.stringify(results, null, 2));
} finally { await new Promise((resolve) => server.close(resolve)); }
