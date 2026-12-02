// Reproduce the local mobile web references for Android Autopilot parity.
const { createServer } = require("node:http");
const assert = require("node:assert/strict");
const { mkdir, readFile } = require("node:fs/promises");
const { join, extname, resolve, sep } = require("node:path");
const { chromium, devices } = require("playwright");

const root = resolve(__dirname, "../..");
const out = join(root, "android/docs/parity/autopilot");
const directory = join(root, "android/app/src/test/resources/fixtures");
const groups = (process.env.AP_CAPTURE || "").split(",").filter(Boolean);
const names = ["state", "summary", "bets", "events", "journal", "backtest", "player", "decisions", "candidates", "bench_player"];
const types = { ".js": "text/javascript", ".css": "text/css", ".html": "text/html", ".svg": "image/svg+xml", ".woff2": "font/woff2", ".png": "image/png" };
const delay = (ms) => new Promise((resolve) => setTimeout(resolve, ms));
const external = [];
const failures = [];
const successful = [];

async function main() {
  await mkdir(out, { recursive: true });
  const mock = Object.fromEntries(await Promise.all(names.map(async (name) => [name, JSON.parse(await readFile(join(directory, "ap_parity_" + name + ".json")))])));
  const accounts = JSON.parse(await readFile(join(directory, "accounts.json")));
  const build = await readFile(join(root, "kontur/__init__.py"), "utf8");
  const version = build.match(/^VERSION\s*=\s*["']([^"']+)["']/m)?.[1];
  if (!version) throw new Error("Could not read the web version from kontur/__init__.py");
  const now = Math.floor(mock.summary.at);
  const server = createServer(async (request, response) => {
    const url = new URL(request.url, "http://localhost");
    const relative = url.pathname.startsWith("/static/") ? url.pathname.slice(1) : url.pathname === "/favicon.ico" ? "static/favicon.svg" : "static/index.html";
    try {
      const file = resolve(root, relative);
      if (!file.startsWith(root + sep)) { response.writeHead(403).end(); return; }
      let body = await readFile(file);
      if (relative === "static/index.html") body = Buffer.from(body.toString().replaceAll("{{VERSION}}", version));
      response.writeHead(200, { "Content-Type": types[extname(relative)] || "application/octet-stream" });
      response.end(body);
    } catch {
      response.writeHead(404).end();
    }
  });
  await new Promise((resolve, reject) => server.on("error", reject).listen(0, "127.0.0.1", resolve));
  const base = `http://127.0.0.1:${server.address().port}`;
  const executablePath = process.env.AP_CHROMIUM_PATH;
  const browser = await chromium.launch({ headless: true, ...(executablePath ? { executablePath } : {}) });
  const context = await browser.newContext({ ...devices["Pixel 7"], timezoneId: "UTC", serviceWorkers: "block" });
  await context.addInitScript(() => {
    window.EventSource = class extends EventTarget {
      constructor() { super(); queueMicrotask(() => this.onopen?.(new Event("open"))); }
      close() {}
    };
  });
  const page = await context.newPage();
  page.setDefaultTimeout(3400);
  await page.clock.setFixedTime(new Date(now * 1000));
  page.on("pageerror", (err) => console.error("pageerror", err.message));
  let scenario = "";
  let settingsDraft = {};
  let enabledOverride = null;
  let resumeAt = null;
  let teamActionRequests = 0;
  const routeApi = (url) => {
    const status = url.searchParams.get("status");
    switch (url.pathname) {
      case "/api/session": return { user: { id: 1, username: "Тестовый пользователь", is_admin: false }, setup: false, account: accounts.accounts[0], unread: 0 };
      case "/api/watchlist": case "/api/hot": case "/api/passkeys": return [];
      case "/api/notifications": return { rows: [], unread: 0 };
      case "/api/accounts/summary": return accounts;
      case "/api/autopilot": {
        const state = structuredClone(mock.state);
        Object.assign(state.settings, settingsDraft);
        if (enabledOverride !== null) { state.enabled = enabledOverride; state.resume_at = resumeAt; }
        if (scenario === "intro") { state.account = null; state.enabled = false; }
        if (scenario === "empty") {
          state.players = { active: [], bench: [], retired: [], banned: [] };
          state.scout = { profiled: 0, total: 0, passed: 0 };
        }
        if (scenario === "risk" || scenario === "risk-wait") {
          const waiting = scenario === "risk-wait";
          Object.assign(state.risk, { state: "paused", buy_paused: true, drawdown_latched: !waiting, data_paused: waiting,
            valuation_complete: !waiting, reason: waiting ? "" : "Просадка достигла предела", drawdown_pct: waiting ? null : state.risk.limit_pct });
        }
        return state;
      }
      case "/api/autopilot/summary": return scenario === "empty"
        ? { ...mock.summary, open: [], day_bets: [], attention: [], daily: [], curve: [] }
        : mock.summary;
      case "/api/autopilot/bets": return scenario === "empty" ? [] : mock.bets.filter((row) => !status || row.status === status);
      case "/api/autopilot/events": return scenario === "empty" ? [] : mock.events.filter((row) => !status || row.status === status);
      case "/api/autopilot/log": return scenario === "empty" ? [] : mock.journal;
      case "/api/autopilot/candidates": {
        const q = (url.searchParams.get("q") || "").toLowerCase();
        const rows = scenario === "empty" ? [] : mock.candidates.rows.filter((row) =>
          (!q || row.name.toLowerCase().includes(q) || row.wallet === q) && (url.searchParams.get("passed") !== "1" || row.passed));
        return { ...mock.candidates, rows };
      }
      case "/api/autopilot/player": {
        const player = url.searchParams.get("wallet") === mock.bench_player.wallet ? mock.bench_player : mock.player;
        return scenario === "player-collecting" ? { ...player, metrics: null, verdict: null } : player;
      }
      case "/api/autopilot/decisions": return mock.decisions;
      case "/api/autopilot/backtest": return scenario === "history-empty" ? { result: null } : mock.backtest;
      case "/api/prices": return Array.from({ length: 35 }, (_, index) => [now - (34 - index) * 5400, .235 + Math.cos(index / 5) * .03]);
      default: console.error("unmapped route", url.pathname); return [];
    }
  };
  await context.route("**/*", async (route) => {
    const request = route.request();
    const url = new URL(request.url());
    if (url.origin !== base) { external.push(url.origin); return route.abort(); }
    if (url.pathname === "/img") return route.abort();
    if (!url.pathname.startsWith("/api/")) return route.continue();
    if (request.method() !== "GET") {
      const params = request.postDataJSON();
      if (url.pathname === "/api/quote") return route.fulfill({ json: { shares: params.shares, receive: 1.17 } });
      if (url.pathname === "/api/autopilot/enable") {
        enabledOverride = params.on;
        resumeAt = params.hours ? now + params.hours * 3600 : null;
        return route.fulfill({ json: { resume_at: resumeAt } });
      }
      if (url.pathname === "/api/autopilot/settings") {
        Object.assign(settingsDraft, params);
        return route.fulfill({ json: {} });
      }
      if (scenario === "rules-money-error" && ["/api/account/deposit", "/api/account/withdraw"].includes(url.pathname)) {
        return route.fulfill({ status: 400, json: { error: "Проверка: операция отклонена" } });
      }
      if (url.pathname === "/api/autopilot/action" && scenario === "team-address") {
        teamActionRequests++;
        if (params.action !== "bench" || params.wallet !== "0x00000000000000000000000000000000000000c7") {
          return route.fulfill({ status: 400, json: { error: "Неверная форма тестового запроса" } });
        }
        await delay(2200);
        return route.fulfill({ json: { card: { state: "bench" } } }).catch(() => {});
      }
      if (url.pathname === "/api/autopilot/backtest" && scenario === "backtest-running") await delay(2200);
      if (["/api/autopilot/action", "/api/autopilot/review", "/api/autopilot/backtest"].includes(url.pathname)) {
        return route.fulfill({ json: {} }).catch(() => {});
      }
      return route.fulfill({ status: 400, json: { error: "Учебный ответ без записи" } });
    }
    const endpoint = scenario.replace(/-(error|loading)$/, "");
    if (
      (scenario === "loading" && url.pathname === "/api/autopilot") ||
      (scenario.endsWith("-loading") && url.pathname === "/api/autopilot/" + endpoint)
    ) await delay(2200);
    if (
      (scenario === "error" && url.pathname === "/api/autopilot") ||
      (scenario.endsWith("-error") && url.pathname === "/api/autopilot/" + endpoint)
    ) return route.fulfill({ status: 500, json: { error: "Проверка: сервер временно недоступен" } }).catch(() => {});
    return route.fulfill({ json: routeApi(url) }).catch(() => {});
  });
  const show = (selector) => page.locator(selector).first().waitFor({ state: "visible" });
  const fresh = async (query = "", mode = "", selector = ".ap-bridge") => {
    scenario = mode;
    enabledOverride = null;
    settingsDraft = {};
    resumeAt = null;
    await page.goto(base + "/autopilot" + query, { waitUntil: "domcontentloaded" });
    await show(selector);
  };
  const css = (selector) => page.locator(selector).first();
  const click = (selector) => css(selector).click();
  const fill = (selector, value) => css(selector).fill(value);
  const upper = async (selector, y = 80) => {
    await show(selector);
    await css(selector).evaluate((node, top) => {
      scrollTo({ top: node.getBoundingClientRect().top + scrollY - top, behavior: "instant" });
    }, y);
  };
  const snap = async (name, wait = 280) => {
    await page.waitForTimeout(wait);
    await page.evaluate(() => document.fonts.ready);
    await page.screenshot({ path: join(out, "web-" + name + ".png"), scale: "css", timeout: 3200 });
    successful.push(name);
    console.log("capture", name);
  };
  const section = async (name, fn) => {
    if (groups.length && !groups.some((group) => name === group || name.startsWith(group + "/"))) return;
    try { await fn(); } catch (err) { failures.push(name); console.error("failure", name, err.message); }
  };
  const control = await context.newCDPSession(page);
  const touch = async (type, point) => control.send("Input.dispatchTouchEvent", {
    type, touchPoints: point ? [{ x: point.x, y: point.y, id: 1 }] : [],
  });
  const center = async (selector) => {
    const box = await css(selector).boundingBox();
    if (!box) throw new Error("Missing touch target " + selector);
    return { x: box.x + box.width / 2, y: box.y + box.height / 2 };
  };
  const slide = async (point, dx, dy) => {
    await touch("touchStart", point);
    for (let i = 1; i <= 6; i++) {
      await touch("touchMove", { x: point.x + (dx * i) / 6, y: point.y + (dy * i) / 6 });
      await delay(25);
    }
    await touch("touchEnd");
  };
  const expand = async () => {
    const sheet = await css("dialog[open]").boundingBox();
    await slide({ x: sheet.x + sheet.width / 2, y: sheet.y + 10 }, 0, -240);
    await page.locator('dialog[open][data-detent="full"]').waitFor();
  };
  try {
    if (process.argv.includes("--bridge-scroll")) {
      await page.setViewportSize({ width: 1100, height: 800 });
      await fresh("", "", ".ap-bridge");
      const rows = [];
      for (const y of [0, 40, 80, 140, 160, 0]) {
        await page.evaluate(y => scrollTo({ top: y, behavior: "instant" }), y);
        await page.waitForTimeout(450);
        rows.push(await page.evaluate(() => {
          const style = selector => getComputedStyle(document.querySelector(selector));
          return { y: scrollY, size: parseFloat(style(".ap-bridge h1").fontSize),
            padding: parseFloat(style(".ap-bridge").paddingTop), status: Number(style(".apb-state").opacity),
            orb: document.querySelector(".apb-orb").getBoundingClientRect().width };
        }));
      }
      console.log(JSON.stringify(rows));
      for (const r of rows) {
        const k = Math.min(r.y / 160, 1);
        assert.ok(Math.abs(r.size - (20 - 2 * k)) < .06);
        assert.ok(Math.abs(r.padding - (12 - 4 * k)) < .06);
        assert.ok(Math.abs(r.status - (1 - Math.max(0, Math.min((r.y - 40) / 100, 1)))) < .02);
      }
      assert.ok(rows[0].size > rows[2].size && rows[2].size > rows[4].size);
      assert.ok(rows[0].status > .99 && rows[4].status < .01);
      assert.ok(Math.abs(rows[0].orb * .72 - rows[4].orb) < 1);
      assert.equal(rows[5].size, rows[0].size);
      return;
    }
    if (process.argv.includes("--surface-interactions")) {
      await fresh("", "", ".ap-tabs");
      await upper(".ap-tabs", 175);
      const tabs = css(".ap-tabs");
      const box = await tabs.boundingBox();
      await slide({x:box.x + box.width - 25, y:box.y + box.height / 2}, -290, 0);
      await page.waitForFunction(() => document.querySelector(".ap-tabs").scrollLeft > 40);
      assert.equal(new URL(page.url()).searchParams.get("tab"), null);
      await tabs.getByText("Правила", {exact:true}).tap();
      await page.waitForURL(url => url.searchParams.get("tab") === "settings");

      await fresh("?tab=bets&view=copies", "", "#act .ap-hist i[data-tip]");
      await upper("#act .ap-hist", 225);
      const bucket = css("#act .ap-hist i[data-tip]:visible");
      const expected = await bucket.getAttribute("data-tip");
      await bucket.hover();
      await show("#nb-tip.on");
      assert.equal(await css("#nb-tip.on").textContent(), expected);
      await page.mouse.move(5, 90);
      await css("#nb-tip").waitFor({state:"hidden"});
      await bucket.tap();
      await show("#nb-tip.on");
      assert.equal(await css("#nb-tip.on").textContent(), expected);
      console.log("PASS autopilot tab strip and copy delay tooltip hover, exit and tap");
      return;
    }
    await section("overview/loading", async () => {
      await fresh("", "loading", "#main .sk-block");
      await snap("loading", 60);
    });
    await section("overview/error", async () => {
      await fresh("", "error", "#main .error-box");
      await snap("error");
      await fresh("", "summary-error", "#ap-tab .error-box");
      await snap("summary-error");
    });
    await section("overview/intro", async () => {
      await fresh("", "intro", ".ap-intro");
      await snap("intro");
      await click("#ap-start");
      await show("#en-form");
      await snap("enable");
    });
    await section("overview/enable-count", async () => {
      const picker = "#en-form select[name=count]";
      await fresh("", "intro", ".ap-intro");
      await click("#ap-start");
      await show(picker);
      await click(picker);
      if (await css(picker).evaluate((node) => node.matches(":open"))) {
        await snap("enable-count-open", 80);
      } else {
        console.log("Native count picker omitted by this Chromium session");
      }
      await page.keyboard.press("Escape");
      await fresh("", "intro", ".ap-intro");
      await click("#ap-start");
      await show(picker);
      await css(picker).selectOption("12");
      await snap("enable-count-selected");
    });
    await section("overview/empty", async () => {
      await fresh("", "empty", ".apo-open .ap-empty-inline");
      await snap("overview-empty");
      await upper(".apo-open");
      await snap("overview-empty-lower");
    });
    await section("overview/populated", async () => {
      await fresh("", "", ".apo-hero");
      await snap("overview");
      for (const period of ["7d", "30d", "1d"]) {
        await click('[data-per="' + period + '"]');
        await snap("overview-" + period);
      }
      await click(".apo-total .qh");
      await snap("overview-hint");
      await page.keyboard.press("Escape");
      await upper(".t-day", 170);
      await click(".t-day");
      await show(".t-day.flipped");
      await snap("overview-day-flip");
    });
    await section("overview/bet-stack", async () => {
      await fresh("", "", ".apo-open");
      await upper(".apo-open");
      await snap("overview-lower");
      await click(".apo-bets .apo-bet:not(.apo-hd)");
      await show(".apo-bets.fan");
      await snap("overview-bet-fan");
      await click(".apo-bets .apo-bet:not(.apo-hd)");
      await show(".apo-full .apf-kv");
      await snap("overview-bet-sheet");
      await click(".apf-x");
      await upper(".apo-two");
      await snap("overview-results");
    });
    await section("overview/capsule", async () => {
      await fresh("", "", ".apo-hero");
      await page.evaluate(() => scrollTo({ top: 550, behavior: "instant" }));
      await show(".nb-cap.on .cap-main");
      await click(".nb-cap.on .cap-main");
      await show(".nb-cap.open .cap-more");
      await snap("overview-capsule");
    });
    await section("overview/tooltips", async () => {
      const hints = [
        [".apo-total .qh", "overview-hint"],
        [".apo-ddrow .qh", "overview-drawdown-hint"],
        [".t-wins .qh", "overview-wins-hint"],
        [".t-day .qh", "overview-day-hint"],
        [".t-play .qh", "overview-in-play-hint"],
      ];
      for (const [target, name] of hints) {
        await fresh("", "", ".apo-hero");
        await upper(target, 250);
        await css(target).tap();
        await show(".qh-bubble");
        await page.waitForFunction((selector) => document.querySelector(selector)?.getAttribute("aria-expanded") === "true", target);
        await snap(name);
      }
      await fresh("?tab=bets&view=copies", "", "#act .ap-hist i[data-tip]");
      await upper("#act .ap-hist", 225);
      await css("#act .ap-hist i[data-tip]:visible").tap();
      await show("#nb-tip.on");
      await snap("copies-delay-tooltip");
    });
    await section("overview/scroll-risk", async () => {
      await fresh("", "risk", ".apo-hero");
      await upper(".ap-tabs", 78);
      await show(".nb-cap.on");
      await snap("tabs-scrolled");
      await upper(".apo-hero", 80);
      await show(".nb-cap.on");
      await snap("risk-scrolled");
      await click(".nb-cap.on .cap-main");
      await show(".nb-cap.open .cap-more");
      await snap("risk-capsule");
    });
    await section("overview/risk", async () => {
      await fresh("", "risk", '[data-risk-reset="portfolio"]');
      await snap("risk-latched");
      await click('[data-risk-reset="portfolio"]');
      await show("dialog[open]");
      await snap("risk-reset");
      await fresh("", "risk-wait", "#ap-policy-status .ap-policy-summary");
      await snap("risk-wait");
    });
    await section("overview/pause", async () => {
      await fresh("", "", ".apo-hero");
      await page.waitForTimeout(280);
      await touch("touchStart", await center(".ap-switch"));
      await show(".ap-switch.hold-press");
      await page.waitForTimeout(260);
      await snap("pause-hold", 0);
      await show("dialog[open] .pause-list");
      await touch("touchEnd");
      await snap("pause");
      await fresh("", "", ".apo-hero");
      await page.locator("#ap-on").press("Shift+Enter");
      await show("dialog[open] .pause-list");
      await click('dialog[open] .pause-list button[data-h="1"]');
      await page.getByText("Пауза до", { exact: false }).first().waitFor();
      await snap("paused");
      await fresh("", "", ".apo-hero");
      await click(".ap-switch > span");
      await show("#ap-undo button");
      await snap("pause-undo");
      await click("#ap-undo button");
      await show("#ap-undo .ok");
      await snap("pause-undone");
    });
    await section("overview/money", async () => {
      await fresh("", "", ".apo-hero");
      await click("#ap-money");
      await show("#am-form");
      await click(".am-chips .chip:nth-child(2)");
      await snap("money-transfer");
      await click('[data-src="new"]');
      await click(".am-chips .chip:nth-child(2)");
      await snap("money-deposit");
      await click('[data-k="out"]');
      await click(".am-chips .chip:nth-child(2)");
      await snap("money-withdraw");
      await css(".am-go").scrollIntoViewIfNeeded();
      await touch("touchStart", await center(".am-go"));
      await show(".am-go.holding");
      await snap("money-withdraw-hold", 240);
      await touch("touchEnd");
    });
    await section("bets/status", async () => {
      await fresh("?tab=bets", "", "#b-table .tx-row");
      await snap("bets-open");
      await click("#b-table .tx-toggle");
      await show("#b-table .tx-detail:not([hidden])");
      await upper("#b-table .tx-detail:not([hidden])");
      await snap("bets-open-details");
      await fresh("?tab=bets&status=closed", "", "#b-table .is-closed");
      await snap("bets-closed");
      await click("#b-table .tx-toggle");
      await show("#b-table .tx-detail:not([hidden])");
      await upper("#b-table .tx-detail:not([hidden])");
      await snap("bets-closed-details");
      await fresh("?tab=bets&status=all", "", "#b-table .tx-row");
      await snap("bets-all");
      await fresh("?tab=bets", "empty", "#b-table .empty-box");
      await snap("bets-empty");
    });
    await section("bets/copies", async () => {
      await fresh("?tab=bets&view=copies", "", "#act .tx-row");
      await snap("copies");
      await click("#act .tx-toggle");
      await show("#act .tx-detail:not([hidden])");
      await upper("#act .tx-detail:not([hidden])");
      await snap("copies-details");
      for (const status of ["filled", "waiting", "skipped", "failed"]) {
        await fresh("?tab=bets&view=copies&status=" + status, "", "#act .tx-row");
        await snap("copies-" + status);
      }
      await fresh("?tab=bets&view=copies&status=skipped&reason=" + encodeURIComponent("Цена ушла"), "", "#act .tx-row");
      await snap("copies-filter-reason");
      await fresh("?tab=bets&view=copies", "empty", "#act .empty-box");
      await snap("copies-empty");
    });
    await section("bets/skipped-details", async () => {
      await fresh("?tab=bets&view=copies&status=skipped", "", "#act .tx-row");
      await click("#act .tx-toggle");
      await show("#act .tx-detail:not([hidden]) [data-open-settings]");
      await upper("#act .tx-detail:not([hidden]) .tx-why", 150);
      await snap("copies-skipped-details");
    });
    await section("errors/lists", async () => {
      for (const [stepName, query, route, box] of [
        ["bets", "?tab=bets", "bets", "#b-table"],
        ["copies", "?tab=bets&view=copies", "events", "#act"],
        ["journal", "?tab=journal", "log", "#ap-journal"],
        ["team-candidates", "?tab=team&view=candidates", "candidates", "#c-table"],
      ]) {
        await fresh(query, route + "-loading", box + " .sk-block, " + box + " .sk-rows");
        await snap(stepName + "-loading", 40);
        await fresh(query, route + "-error", box + " .error-box");
        await snap(stepName + "-error");
      }
      for (const stage of ["loading", "error"]) {
        await fresh("?tab=settings", "backtest-" + stage, ".ap-rules");
        await click(".ap-bt-wrap > summary");
        await upper("#ap-analytics-body");
        await snap("rules-backtest-" + stage, stage === "loading" ? 40 : 280);
      }
    });
    await section("team/roster", async () => {
      const card = ".pl-grid .pl-card.pl-row";
      await fresh("?tab=team", "", card);
      await snap("team-roster");
      await click(card + " .pl-more > summary");
      await upper(card);
      await snap("team-roster-expanded");
      await click(card + ' [data-act="pin"]');
      await show("dialog[open]");
      await snap("team-roster-pin");
      await page.keyboard.press("Escape");
      await click(card + ' [data-act="replace"]');
      await show("dialog[open]");
      await snap("team-roster-replace");
      await page.keyboard.press("Escape");
      await click(card + ' [data-act="ban"]');
      await show("dialog[open]");
      await snap("team-roster-ban");
    });
    await section("team/review-hold", async () => {
      await fresh("?tab=team", "", "#ap-review");
      const review = page.waitForRequest((request) =>
        request.method() === "POST" && new URL(request.url()).pathname === "/api/autopilot/review");
      await click("#ap-review");
      await review;
      await page.getByText("Пересмотр запущен.", { exact: false }).first().waitFor();
      await snap("team-review");
      const card = ".pl-grid .pl-card.pl-row";
      const confirmation = 'dialog[open] [data-ok].hold-btn';
      for (const action of ["replace", "ban"]) {
        await fresh("?tab=team", "", card);
        await click(card + " .pl-more > summary");
        await click(card + ' [data-act="' + action + '"]');
        await show(confirmation);
        await page.waitForTimeout(450);
        await touch("touchStart", await center(confirmation));
        try {
          await page.waitForFunction((selector) =>
            parseFloat(document.querySelector(selector + " .hold-fill")?.style.width ?? "") >= 20, confirmation);
          await snap("team-roster-" + action + "-hold", 20);
        } finally {
          await touch("touchEnd");
        }
      }
    });
    await section("team/flip-player", async () => {
      const card = ".pl-grid .pl-card.pl-row";
      await fresh("?tab=team", "", card);
      await upper(card, 120);
      await slide(await center(card + " .pl-share"), -87, 0);
      await show(".swipe-lab.tap");
      await snap("team-roster-swipe-left");
      await page.touchscreen.tap(20, 110);
      await slide(await center(card + " .pl-share"), 90, 0);
      await show(".swipe-lab.tap.right");
      await snap("team-roster-swipe-right");
      await fresh("?tab=team", "", card);
      await upper(card, 120);
      await click(card + " .pl-share");
      await show(card + ".flipped .pl-path .pp-row");
      await snap("team-roster-flip");
      await fresh("?tab=team", "", card);
      await click(card + " .pl-why");
      await show("dialog[open] .ap-player-results");
      await snap("team-player-half");
      await expand();
      await snap("team-player-full");
      const scroll = async (target) => css(target).evaluate((node) => node.scrollIntoView({ block: "start" }));
      await scroll("dialog[open] .ap-analysis-detail");
      await snap("team-player-analysis");
      await scroll("dialog[open] .pb-list");
      await snap("team-player-history");
    });
    await section("team/bench", async () => {
      await fresh("?tab=team&view=bench", "", ".pl-card.bench");
      await snap("team-bench");
      await upper(".pl-card.bench");
      await snap("team-bench-lower");
      await click('.pl-card.bench [data-act="promote"]');
      await show("dialog[open]");
      await snap("team-bench-promote");
      await page.keyboard.press("Escape");
      await click('.pl-card.bench [data-act="remove"]');
      await show("dialog[open]");
      await snap("team-bench-remove");
      await fresh("?tab=team&view=bench", "empty", "#ap-team-view .empty-box");
      await snap("team-bench-empty");
      await fresh("?tab=team", "empty", "#ap-team-view .pl-card.empty");
      await snap("team-roster-empty");
    });
    await section("team/player-variants", async () => {
      const why = ".pl-grid .pl-card.pl-row .pl-why";
      for (const [mode, selector, name] of [
        ["player-loading", "dialog[open] .sk-block", "loading"],
        ["player-error", "dialog[open] .error-box", "error"],
        ["player-collecting", "dialog[open] .pl-id + p, dialog[open] .modal-body > p", "collecting-history"],
      ]) {
        await fresh("?tab=team", mode, why);
        await click(why);
        await show(selector);
        await snap("team-player-" + name, mode === "player-loading" ? 65 : 280);
      }
    });
    await section("team/retired-banned-risk", async () => {
      const retired = '[data-act="restore"][data-w="' + mock.state.players.retired[0].wallet + '"]';
      const risk = '[data-risk-reset="' + mock.state.players.active[1].wallet + '"]';
      const riskCard = '.pl-card[data-key="' + mock.state.players.active[1].wallet + '"]';
      await fresh("?tab=team", "", retired);
      await upper(retired);
      await snap("team-retired");
      await click(retired);
      await show("dialog[open]");
      await snap("team-retired-restore");
      await fresh("?tab=team&view=bench", "", '[data-act="unban"]');
      await upper('[data-act="unban"]');
      await snap("team-banned");
      await fresh("?tab=team", "", riskCard);
      await click(riskCard + " .pl-more > summary");
      await upper(riskCard);
      await snap("team-roster-risk-expanded");
      await click(risk);
      await show("dialog[open]");
      await snap("team-player-risk-reset");
    });
    await section("team/candidates", async () => {
      const query = "?tab=team&view=candidates";
      await fresh(query, "", "#c-table tbody tr");
      await snap("team-candidates");
      await upper(".ap-near");
      await snap("team-candidates-near");
      await fresh(query + "&passed=0", "", "#c-table tbody tr");
      await snap("team-candidates-unfiltered");
      await fill("#c-q", "игрок отбора");
      await page.waitForFunction(() => {
        const rows = document.querySelectorAll("#c-table tbody tr");
        return rows.length === 1 && rows[0].textContent.includes("Игрок отбора");
      });
      await snap("team-candidates-search", 520);
      await fresh(query, "empty", "#c-table .empty-box");
      await snap("team-candidates-empty");
    });
    await section("team/additional-evidence", async () => {
      const candidates = "?tab=team&view=candidates";
      await fresh(candidates, "", ".ap-near .ap-near-row em");
      await upper(".ap-near");
      await css(".ap-near .ap-near-row em").tap();
      await show("#nb-tip.on");
      await snap("team-candidate-tooltip");
      await fresh(candidates + "&passed=0", "", "#c-q");
      await upper("#c-q", 180);
      await fill("#c-q", "игрок отбора");
      await page.waitForFunction(() => {
        const search = document.querySelector("#c-q");
        const rows = document.querySelectorAll("#c-table tbody tr");
        return document.activeElement === search && rows.length === 1 && rows[0].textContent.includes("Игрок отбора");
      });
      await snap("team-candidates-search-focused");
      await fresh(candidates, "team-address", "#c-add");
      await upper("#c-add", 260);
      await fill("#c-add input", "0x123");
      await click("#c-add button");
      if (!await css("#c-add input").evaluate((input) => input.validity.patternMismatch)) {
        throw new Error("invalid address did not fail validation");
      }
      if (teamActionRequests !== 0) throw new Error("invalid form issued a request");
      await snap("team-address-invalid");
      await fill("#c-add input", "0x00000000000000000000000000000000000000c7");
      await click("#c-add button");
      await css("#c-add").evaluate((form) => form.dispatchEvent(new SubmitEvent("submit", { bubbles: true, cancelable: true })));
      await show('#c-add[aria-busy="true"] button:disabled');
      await snap("team-address-pending", 90);
      await page.waitForFunction(() => document.querySelector(".toast")?.textContent.includes("Игрок добавлен на скамейку"));
      if (teamActionRequests !== 1) throw new Error("duplicate form submission was not blocked");
      await fresh("?tab=team&view=bench", "", ".pl-card.bench");
      const roster = ".ap-path a:nth-of-type(3)";
      const data = await page.evaluateHandle(() => new DataTransfer());
      await css(roster).dispatchEvent("dragover", { dataTransfer: data });
      await show(roster + ".drop");
      await snap("team-bench-drag");
      await css(roster).dispatchEvent("dragleave", { dataTransfer: data });
      await click('.pl-card.bench [data-detail]');
      await show('dialog[open] .pl-id');
      await snap("team-bench-player");
      await fresh("?tab=team&view=bench", "", '[data-act="unban"]');
      await upper('[data-act="unban"]', 140);
      await css('[data-act="unban"]').hover();
      await show("#nb-tip.on");
      await snap("team-banned-tooltip");
    });
    await section("journal/states", async () => {
      await fresh("?tab=journal", "", "#ap-journal .apj");
      await snap("journal");
      await click("#ap-journal .apj[data-w] > summary");
      await show(".apj[open] .apj-verdict");
      await snap("journal-expanded");
      for (const name of ["team", "rules", "risk"]) {
        await fresh("?tab=journal&kind=" + name, "", "#ap-journal .apj");
        await snap("journal-" + name);
      }
      await fresh("?tab=journal", "empty", "#ap-journal .ap-empty-inline");
      await snap("journal-empty");
    });
    await section("settings/rules", async () => {
      await fresh("?tab=settings", "", ".ap-rules");
      await snap("rules");
      await upper(".ap-settings-overview");
      await snap("rules-details");
      await upper("#ap-bench-cmp");
      await snap("rules-comparison");
      await click(".ap-bt-wrap > summary");
      await show("#bt-run");
      await upper(".ap-bt-wrap");
      await snap("rules-backtest");
      await fresh("?tab=settings", "history-empty", ".ap-rules");
      await click(".ap-bt-wrap > summary");
      await show("#bt-run");
      await upper(".ap-bt-wrap");
      await snap("rules-backtest-empty");
    });
    await section("settings/backtest-running", async () => {
      await fresh("?tab=settings", "backtest-running", ".ap-rules");
      await click(".ap-bt-wrap > summary");
      await show("#bt-run");
      await click("#bt-run");
      await page.locator('#bt-run:disabled').getByText("Считаю…").waitFor();
      await snap("rules-backtest-running", 65);
    });
    await section("settings/rules-money", async () => {
      for (const [kind, amount] of [["deposit", "100"], ["withdraw", "25"]]) {
        const scene = ".ap-wallet-actions [data-" + kind + "]";
        const form = "#money-form";
        const input = form + ' input[name="amount"]';
        const primary = form + " button.btn-primary";
        await fresh("?tab=settings", "rules-money-error", scene);
        await click(scene);
        await show(form);
        await fill(input, amount);
        await snap("rules-" + kind);
        if (kind === "withdraw") {
          await touch("touchStart", await center(primary));
          try {
            await show(primary + ".holding");
            await snap("rules-withdraw-hold", 285);
          } finally {
            await touch("touchEnd");
          }
        }
        const sent = page.waitForRequest((request) =>
          request.method() === "POST" && new URL(request.url()).pathname === "/api/account/" + kind);
        await css(input).press("Enter");
        const submission = (await sent).postDataJSON();
        if (submission.id !== mock.state.account.id || submission.amount !== Number(amount)) {
          throw new Error("Unexpected rules money request");
        }
        await show(form + " .form-error:not([hidden])");
        await snap("rules-" + kind + "-error");
      }
    });
    await section("settings/rules-money-draft", async () => {
      for (const [kind, entered] of [["deposit", "100"], ["withdraw", "25"]]) {
        const opener = ".ap-wallet-actions [data-" + kind + "]";
        const amount = '#money-form input[name="amount"]';
        await fresh("?tab=settings", "", opener);
        await click(opener);
        await show(amount);
        await fill(amount, entered);
        await page.waitForTimeout(400);
        await slide(await center("dialog[open] .modal-head"), 0, 190);
        await page.locator("dialog[open]").waitFor({ state: "hidden" });
        await click(opener);
        await show(amount);
        if ((await css(amount).inputValue()) !== entered) throw new Error("Money draft was not restored");
        await snap("rules-" + kind + "-draft-restored");
      }
    });
    await section("settings/impact-carousel", async () => {
      const track = ".ap-settings-v2 .apf-impact";
      await fresh("?tab=settings", "", ".ap-rules");
      await click("#ap-settings-page");
      await show(track);
      await expand();
      const bounds = await css(track).boundingBox();
      await slide({ x: bounds.x + bounds.width - 27, y: bounds.y + bounds.height / 2 }, -235, 0);
      await page.waitForFunction((selector) => document.querySelector(selector)?.scrollLeft > 30, track);
      await snap("settings-impact-carousel");
    });
    await section("settings/switch-and-dropdown", async () => {
      await fresh("?tab=settings", "", ".ap-rules");
      await click("#ap-settings-page");
      await show("#set-form");
      await expand();
      await click('[data-set-mode="all"]');
      await click('[data-set-tab="4"]');
      const early = '[data-field-key="allow_early"]';
      await css(early).scrollIntoViewIfNeeded();
      await css(early + " .apf-switch-track").tap();
      await page.waitForFunction((target) => !document.querySelector(target + " input").checked, early);
      await snap("settings-switch-off");
      await click('[data-set-tab="1"]');
      const picker = '#set-form select[name="history_window"]';
      await click(picker);
      if (await css(picker).evaluate((node) => node.matches(":open"))) {
        await snap("settings-dropdown", 80);
      } else {
        console.log("Native history period picker omitted by this Chromium session");
      }
      await page.keyboard.press("Escape");
    });
    await section("settings/editor", async () => {
      await fresh("?tab=settings", "", ".ap-rules");
      await click("#ap-settings-page");
      await show("#set-form");
      await snap("settings-half");
      await expand();
      await snap("settings-full");
      await click('[data-set-mode="all"]');
      await snap("settings-all");
      const tabs = ["capital", "history", "selection", "execution", "probation", "retention"];
      for (const [index, name] of tabs.entries()) {
        await click('[data-set-tab="' + index + '"]');
        const card = css('[data-set-tab="' + index + '"]');
        const pages = css(".apf-pages");
        await card.evaluate((node) => {
          const nav = node.parentElement;
          const b = node.getBoundingClientRect();
          const n = nav.getBoundingClientRect();
          if (node.dataset.setTab === "0") nav.scrollLeft = 0;
          else if (b.left < n.left) nav.scrollLeft -= n.left - b.left + 12;
          else if (b.right > n.right) nav.scrollLeft += b.right - n.right + 12;
        });
        await css(".ap-settings-v2").evaluate((node) => { node.scrollTop = 0; });
        await pages.evaluate((node) => { node.scrollTop = 0; });
        await snap("settings-group-" + name);
        if (process.env.AP_CAPTURE_SETTINGS_ALL) {
          const scroller = css(".ap-settings-v2");
          const dimensions = await scroller.evaluate((node) => ({ max: node.scrollHeight - node.clientHeight, step: node.clientHeight - 230 }));
          let frame = 1;
          for (let top = dimensions.step; dimensions.step > 0 && top < dimensions.max + dimensions.step; top += dimensions.step) {
            await scroller.evaluate((node, offset) => { node.scrollTop = offset; }, top);
            await snap("settings-group-" + name + "-scroll-" + frame++);
          }
        }
      }
      await fill("#set-search", "невозможный запрос");
      await snap("settings-search-empty");
      await fill("#set-search", "");
      await click('[data-set-tab="1"]');
      await fill('input[name="history_min_events"]', "4");
      await click("#set-save");
      await show("#set-error");
      await snap("settings-validation");
      await click("#set-cancel");
      await show("dialog[open] [data-ok]");
      await snap("settings-discard");
    });
    await section("settings/variants", async () => {
      await fresh("?tab=settings", "", ".ap-rules");
      await click("#ap-settings-page");
      await show("#set-form");
      await expand();
      await click('[data-set-mode="all"]');
      await page.locator('input[data-slider-for="active_count"]').press("ArrowRight");
      await show('[data-dirty-dot="active_count"]:not([hidden])');
      await snap("settings-slider");
      for (const [index, key, value, slug] of [
        [2, "selection", "winrate", "winrate"],
        [3, "copy_mode", "market", "market"],
        [5, "retention_mode", "legacy", "legacy"],
      ]) {
        await click('[data-set-tab="' + index + '"]');
        const choice = '[data-card-for="' + key + '"][value="' + value + '"]';
        await click('label.apf-card:has(' + choice + ')');
        await css(".ap-settings-v2").evaluate((node) => { node.scrollTop = 0; });
        await snap("settings-mode-" + slug);
        await css(".ap-settings-v2").evaluate((node) => { node.scrollTop = 650; });
        await snap("settings-mode-" + slug + "-scroll");
      }
      await click("#set-defaults");
      await snap("settings-defaults");
    });
  } finally {
    await browser.close();
    server.close();
    console.log("captures", successful.length, "failed", failures.join(", "), "external-blocked", [...new Set(external)]);
  }
  if (failures.length) process.exitCode = 1;
}

main().catch((err) => { console.error(err); process.exit(1); });
