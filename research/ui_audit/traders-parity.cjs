// Functional Pixel 7 parity check. All requests are routed to local fixture data.
const assert = require("node:assert/strict");
const { createServer } = require("node:http");
const { readFile } = require("node:fs/promises");
const { resolve, join, sep, extname } = require("node:path");
const { chromium, devices } = require("playwright");

const root = resolve(__dirname, "../..");
const delay = (ms) => new Promise((resolve) => setTimeout(resolve, ms));
const mime = { ".js": "text/javascript", ".css": "text/css", ".html": "text/html", ".svg": "image/svg+xml", ".woff2": "font/woff2" };

async function main() {
  const version = (await readFile(join(root, "kontur/__init__.py"), "utf8")).match(/^VERSION\s*=\s*"([^"]+)"/m)[1];
  const rows = Array.from({ length: 63 }, (_, i) => ({
    rank: i + 1, wallet: "0x" + (i + 1).toString(16).padStart(40, "0"),
    name: ["Orion slow", "Orion fast"][i] ?? `Трейдер ${i + 1}`, image: "", pnl: 26000 - i * 400, roi: .107 - i / 1000,
    networth: 376000 - i * 4000, volume: 100000, settled: 50, pwins: 28, pwin: 56,
    last: 1765208000, per_week: 6.2, score: 75 - i, stats_at: i < 32 ? 1765208200 : null, tags: ["whale", "active"],
  }));
  const bins = Array.from({ length: 20 }, (_, i) => i + 1);
  const server = createServer(async (req, res) => {
    const url = new URL(req.url, "http://127.0.0.1");
    const file = resolve(root, url.pathname.startsWith("/static/") ? url.pathname.slice(1) : "static/index.html");
    if (!file.startsWith(root + sep)) return res.writeHead(403).end();
    try {
      const bytes = await readFile(file);
      res.writeHead(200, { "Content-Type": mime[extname(file)] ?? "application/octet-stream" });
      res.end(file.endsWith(".html") ? bytes.toString().replaceAll("{{VERSION}}", version) : bytes);
    } catch { res.writeHead(404).end(); }
  });
  await new Promise((resolve, reject) => server.on("error", reject).listen(0, "127.0.0.1", resolve));
  const origin = `http://127.0.0.1:${server.address().port}`;
  let browser;
  try {
    browser = await chromium.launch({ executablePath: process.env.RATING_CHROMIUM || "/usr/bin/chromium" });
    const desktopDisclosures = process.argv.includes("--disclosures");
    const device = desktopDisclosures ? { viewport: { width: 1100, height: 860 } } : devices["Pixel 7"];
    const context = await browser.newContext({ ...device, timezoneId: "UTC", serviceWorkers: "block" });
    await context.addInitScript(() => { window.EventSource = class extends EventTarget { close() {} }; });
    const calls = [], writes = [], webErrors = [], unexpectedMutations = [];
    let starred = false, fail = false, slowResponse = null, slowBegan = null;
    await context.route("**/*", async (intercept) => {
      const req = intercept.request();
      const url = new URL(req.url());
      const key = url.pathname;
      if (url.origin !== origin) return intercept.abort();
      if (key === "/img") return intercept.abort();
      if (!key.startsWith("/api/")) return intercept.continue();
      const q = Object.fromEntries(url.searchParams);
      calls.push([key, q]);
      const json = (data, status = 200) => intercept.fulfill({ status, json: data }).catch(() => {});
      if (key === "/api/watchlist" && req.method() === "POST") {
        const payload = req.postDataJSON();
        writes.push(payload);
        starred = typeof payload.on === "boolean" ? payload.on : !starred;
        return json({ kind: payload.kind, key: payload.key, on: starred });
      }
      if (req.method() !== "GET") { unexpectedMutations.push(key); return json({ error: "unexpected" }, 405); }
      if (key === "/api/watchlist") return json(starred ? [{ kind: "trader", key: rows[0].wallet, label: rows[0].name }] : []);
      if (key === "/api/session") return json({ user: { id: 1, username: "Локальный тест" }, account: { id: 1, cash: 150 } });
      if (key === "/api/traders") {
        if (fail && q.sort === "roi") return json({ error: "Проверка: рейтинг временно недоступен" }, 503);
        const size = Number(q.size || 25), page = Number(q.page || 1), sort = q.sort || "pnl", dir = q.dir || "desc";
        if (q.search === "slow" && slowResponse) { slowBegan?.(); await slowResponse; }
        let found = q.search ? rows.filter((row) => row.name.toLowerCase().includes(q.search.toLowerCase()) || row.wallet.includes(q.search)) : rows;
        if (q.tag) found = found.filter((row) => row.tags.includes(q.tag));
        if (q.pnl_min) found = found.filter((row) => row.pnl >= Number(q.pnl_min));
        if (dir === "asc") found = [...found].reverse();
        return json({ rows: found.slice((page - 1) * size, page * size), total: found.length, page, size, sort, dir, category: q.category,
          period: q.period || "all", ready: found.filter((row) => row.stats_at).length, hist: { win: bins },
          tags: { whale: "Кит", active: "Активный" }, ranges: { pnl: [1200.45, 26000.19], positions: [1.5, 500.2] } });
      }
      if (key === "/api/trader/brief") return json({ ...rows[0], known: true, wins: rows[0].pwins });
      if (key === "/api/trader") return json({ wallet: q.wallet, stats: rows[0], profile: {}, pstats: {} });
      return json(key === "/api/notifications" ? { rows: [], unread: 0 } : []);
    });
    const page = await context.newPage();
    page.on("pageerror", (error) => webErrors.push(error.message));
    page.setDefaultTimeout(6000);
    const board = page.locator("#board");
    const result = board.locator("tbody tr[data-key]");
    const load = async (query = "") => {
      await page.goto(origin + "/traders" + query, { waitUntil: "domcontentloaded" });
      return result.first().waitFor();
    };
    const expectQuery = async (key, value) => {
      await page.waitForURL((url) => url.searchParams.get(key) === value);
      await page.waitForFunction(() => document.querySelectorAll(".filters-dd > button").length === 1);
      await result.first().waitFor();
    };
    const hasRequests = (predicate) => calls.some(([key, q]) => key === "/api/traders" && predicate(q));

    if (desktopDisclosures) {
      await load();
      await page.locator(".nb-coach [data-skip]").click();
      const trader = result.first().locator('a[href^="/traders/0x"]').first();
      await trader.scrollIntoViewIfNeeded();
      await page.evaluate(() => new Promise(resolve => requestAnimationFrame(() => requestAnimationFrame(resolve))));
      await trader.hover();
      await page.locator(".th-card.on").waitFor();
      const briefCount = () => calls.filter(([key]) => key === "/api/trader/brief").length;
      assert.equal(briefCount(), 1);
      await page.keyboard.press("Escape");
      await page.locator(".th-card.on").waitFor({ state: "hidden" });
      await page.mouse.move(0, 0);
      await trader.evaluate(el => {
        const start = document.createElement("button");
        start.style.position = "absolute";
        el.before(start);
        start.focus({ preventScroll: true });
      });
      await page.keyboard.press("Tab");
      assert.ok(await trader.evaluate(el => el.matches(":focus-visible")));
      await page.locator(".th-card.on").waitFor();
      assert.equal(briefCount(), 1);
      await page.keyboard.press("Escape");
      const label = page.locator(".tr-pulse-row span").first();
      await label.evaluate(el => {
        el.textContent = "Полное название длинной строки рынка, не помещающееся в текущей колонке";
        Object.assign(el.style, { maxWidth: "85px", overflow: "hidden", whiteSpace: "nowrap", textOverflow: "ellipsis" });
        el.removeAttribute("title");
      });
      await label.hover();
      await page.waitForFunction(() => document.querySelector(".nb-tip.on")?.textContent.includes("Полное название"));
      await page.mouse.move(0, 0);
      await page.locator(".nb-tip.on").waitFor({ state: "hidden" });
      assert.deepEqual(webErrors, []);
      console.log("Trader mouse and keyboard brief, Escape, cached response and clipped label passed.");
      return;
    }

    await load("?tab=whales&period=week&category=crypto&dir=asc&size=10&page=2");
    assert.ok(hasRequests((q) => q.sort === "networth" && q.category === "crypto" && q.period === "week" && q.dir === "asc" && q.size === "10" && q.page === "2"));
    assert.equal(await page.locator(".tr-views .cur").innerText(), "Киты");
    assert.match(await board.locator(".calc-note").innerText(), /32 из 63/);
    assert.match(await board.locator(".tr-foot").innerText(), /за неделю.*Polymarket/);
    // Reopen the normalized link. The web sorter retains legacy ?tab=whales unless a view button first clears it.
    await load("?sort=networth&period=week&category=crypto&dir=asc&size=10&page=2");
    await board.getByRole("link", { name: "Вперёд" }).click();
    await expectQuery("page", "3");
    await board.locator(".pg.cur").filter({ hasText: "3" }).waitFor();
    await board.locator("#tr-size").selectOption("50");
    await expectQuery("size", "50");
    assert.equal(new URL(page.url()).searchParams.get("page"), null);
    await page.locator(".tr-sortchips").getByRole("link", { name: "ROI" }).click();
    await expectQuery("sort", "roi");
    await page.locator(".tr-sortchips .on").click();
    await expectQuery("dir", "asc");

    await page.locator(".filters-dd > button").click();
    const filters = page.locator("#fpanel");
    await filters.waitFor();
    assert.equal(await filters.locator(".dw-hist i").count(), 20);
    assert.match(await filters.locator("#dw-v").innerText(), /210 трейдеров/);
    await filters.locator('[name="tag"]').selectOption("whale");
    await filters.locator('[name="active"]').evaluate((input) => input.click());
    await page.waitForFunction(() => document.querySelector('#fpanel [name="active"]')?.checked);
    await filters.locator('[name="pnl_min"]').fill("-2.50");
    await filters.locator("#dw-lo").fill("15");
    await filters.locator("#dw-hi").fill("40");
    assert.match(await filters.locator("#dw-v").innerText(), /15% – 40% · 30 трейдеров/);
    assert.equal(await filters.locator(".dw-hist i.off").count(), 15);
    await filters.getByRole("button", { name: "Показать" }).click();
    await expectQuery("win_min", "15");
    assert.equal(new URL(page.url()).searchParams.get("win_max"), "40");
    assert.equal(new URL(page.url()).searchParams.get("active"), "1");
    await page.locator(".tr-fchip[data-edit=pnl_min]").waitFor();
    await filters.locator('[name="pnl_min"]').waitFor({ state: "attached" });
    await page.locator(".filters-dd > button").click();
    await filters.locator("#fclear").evaluate((button) => button.click());
    await expectQuery("win_min", null);
    await page.waitForFunction(() => document.querySelectorAll(".tr-fchip").length === 0);

    const search = page.locator("#tr-search");
    let release;
    slowResponse = new Promise((resolve) => { release = resolve; });
    const started = new Promise((resolve) => { slowBegan = resolve; });
    await search.fill("slow");
    await Promise.race([started, delay(3500).then(() => { throw new Error("slow search never reached the fixture"); })]);
    await search.fill("fast");
    await result.first().getByText("Orion fast", { exact: true }).waitFor();
    release();
    await delay(400);
    assert.equal(await result.count(), 1);
    assert.equal(await result.first().locator("mark").innerText(), "fast");
    assert.equal(new URL(page.url()).searchParams.get("search"), "fast");
    await search.fill("nobody-here");
    await board.getByText("По этим условиям трейдеров нет.").waitFor();

    await load();
    const amount = board.locator(".num-full[data-tip]").first();
    const expected = await amount.getAttribute("data-tip");
    assert.match(expected, /,00$/);
    await amount.hover();
    const moneyTip = page.locator("#nb-tip.on");
    await moneyTip.waitFor();
    assert.equal(await moneyTip.textContent(), expected);
    await page.mouse.move(4, 4);
    await moneyTip.waitFor({ state: "hidden" });
    const rail = page.locator(".tp-rail");
    await rail.waitFor();
    assert.equal(await page.locator(".tr-pulse-card").count(), 2);
    assert.equal(await rail.locator(".pass").count(), 8);
    assert.ok(hasRequests((q) => q.sort === "pnl" && q.period === "week" && q.size === "10"));
    assert.ok(hasRequests((q) => q.sort === "score" && q.period === "all" && q.size === "10"));
    assert.ok(hasRequests((q) => q.sort === "networth" && q.period === "all" && q.size === "10"));
    const first = rail.locator(".pass-in").first();
    await first.click();
    assert.equal(await first.getAttribute("aria-pressed"), "true");
    assert.match(await first.locator(".pass-back").innerText(), /Как играет.*ROI/s);
    await first.click();
    assert.equal(await first.getAttribute("aria-pressed"), "false");
    await page.getByRole("button", { name: "Трейдер 4", exact: true }).click();
    await page.locator('.rd-dots button[aria-label="Трейдер 4"][aria-current="true"]').waitFor();

    const cdp = await context.newCDPSession(page);
    async function drag(points) {
      await cdp.send("Input.dispatchTouchEvent", { type: "touchStart", touchPoints: [{ x: points[0][0], y: points[0][1], id: 1 }] });
      for (const [x, y] of points.slice(1)) {
        await cdp.send("Input.dispatchTouchEvent", { type: "touchMove", touchPoints: [{ x, y, id: 1 }] });
        await delay(24);
      }
      await cdp.send("Input.dispatchTouchEvent", { type: "touchEnd", touchPoints: [] });
    }
    const scroll = (target, top) => target.evaluate((el, y) => scrollTo({ top: scrollY + el.getBoundingClientRect().top - y, behavior: "instant" }), top);
    await page.locator(".filters-dd > button").click();
    await filters.waitFor();
    await delay(400);
    const panel = await filters.boundingBox();
    const panelX = panel.x + panel.width - 12, panelY = panel.y + 12;
    await drag([[panelX, panelY], [panelX, panelY + 60], [panelX, panelY + 130], [panelX, panelY + 210]]);
    await filters.waitFor({ state: "hidden" });

    await scroll(result.first(), 230);
    await delay(350);
    const row = await result.first().boundingBox();
    const y = row.y + row.height * .35;
    const x = row.x + 55;
    // A long right swipe can swallow the programmatic star click while its click guard is active.
    // The short gesture exposes the actual action and exercises the same watchlist path.
    await drag([[x, y], [x + 32, y], [x + 64, y], [x + 97, y]]);
    const favorite = page.locator(".swipe-lab.right.tap");
    await favorite.waitFor();
    await delay(410);
    await favorite.tap();
    await page.waitForFunction(() => document.querySelector("#board [data-star]")?.getAttribute("aria-pressed") === "true");
    assert.deepEqual(writes.map(({ kind, key }) => [kind, key]), [["trader", rows[0].wallet]]);
    const left = row.x + row.width - 42;
    await drag([[left, y], [left - 80, y], [left - 150, y], [left - 226, y]]);
    await page.waitForURL((url) => url.pathname === "/copy-trading/new" && url.searchParams.get("leader") === rows[0].wallet);

    await load();
    await scroll(result.first(), 240);
    await delay(350);
    const held = await result.first().boundingBox();
    await cdp.send("Input.dispatchTouchEvent", { type: "touchStart", touchPoints: [{ x: held.x + 86, y: held.y + 26, id: 1 }] });
    await page.locator(".lp-menu").waitFor();
    await delay(360);
    const goalAction = page.locator('.lp-menu [data-lp="copy"]');
    const target = await goalAction.boundingBox();
    await cdp.send("Input.dispatchTouchEvent", { type: "touchMove", touchPoints: [{ x: target.x + target.width / 2, y: target.y + target.height / 2, id: 1 }] });
    await page.locator('.lp-menu [data-lp="copy"].lp-hot').waitFor();
    assert.equal(new URL(page.url()).pathname, "/traders");
    await cdp.send("Input.dispatchTouchEvent", { type: "touchEnd", touchPoints: [] });
    await page.waitForURL((url) => url.pathname === "/copy-trading/new" && url.searchParams.get("leader") === rows[0].wallet);

    fail = true;
    await page.goto(origin + "/traders?sort=roi");
    await board.getByText("Проверка: рейтинг временно недоступен").waitFor();
    fail = false;
    await board.getByRole("button", { name: "Повторить" }).click();
    await result.first().waitFor();
    await verifySharedMotion(page);
    await verifyLayerHistory(page);
    assert.deepEqual(unexpectedMutations, []);
    assert.deepEqual(webErrors, []);
    console.log("Traders: legacy routes, pagination, sorting, filter form and histogram, rapid search, pulse flip/rail, close by swipe, row swipes, hold-slide-release, retry, and shared reveal/motion passed.");
  } finally {
    await browser?.close();
    server.close();
  }
}

async function verifyLayerHistory(page) {
  const fixture = page.locator("#fixture-layer-history");
  await page.evaluate(() => {
    const region = document.createElement("section");
    region.id = "fixture-layer-history";
    region.style.cssText = "position:fixed;left:14px;right:14px;top:100px;z-index:9999;background:#241a38;padding:8px";
    region.innerHTML = `
      <div class="flip-card" id="layer-first" tabindex="0"><div class="flip-in"><div class="flip-face">Первая</div><div class="flip-back" inert aria-hidden="true">Оборот первой</div></div></div>
      <details><summary>Раскрыть детали</summary><p>Подробности</p></details>
      <div class="flip-card" id="layer-second" tabindex="0"><div class="flip-in"><div class="flip-face">Вторая</div><div class="flip-back" inert aria-hidden="true">Оборот второй</div></div></div>`;
    document.body.append(region);
  });
  const first = fixture.locator("#layer-first");
  const second = fixture.locator("#layer-second");
  const details = fixture.locator("details");
  const layerId = () => page.evaluate(() => history.state?.nebulaLayer ?? null);
  const back = () => page.evaluate(() => history.back());
  const url = page.url();
  await second.locator(".flip-face").click();
  await fixture.locator("#layer-second.flipped").waitFor();
  const secondLayer = await layerId();
  assert.notEqual(secondLayer, null);
  await details.locator("summary").click();
  await page.waitForFunction((prior) => history.state?.nebulaLayer > prior, secondLayer);
  await first.locator(".flip-face").click();
  await fixture.locator("#layer-first.flipped").waitFor();
  await back();
  await fixture.locator("#layer-first:not(.flipped)").waitFor();
  assert.equal(await first.getAttribute("aria-pressed"), "false");
  assert.equal(await details.getAttribute("open"), "");
  assert.equal(await second.getAttribute("aria-pressed"), "true");
  await back();
  await fixture.locator("details:not([open])").waitFor();
  assert.equal(await second.getAttribute("aria-pressed"), "true");
  await back();
  await fixture.locator("#layer-second:not(.flipped)").waitFor();
  assert.equal(await layerId(), null);
  assert.equal(page.url(), url);
  await fixture.evaluate((region) => region.remove());
  console.log("Back closes cards and details in reverse opening order, then restores the page history entry.");
}

async function verifySharedMotion(page) {
  const result = await page.evaluate(async () => {
    const [{ clampMore }, { glide }, { showTip, hideTip }] = await Promise.all([
      import("/static/js/nav/reveal.js"), import("/static/js/ui-motion.js"), import("/static/js/ui-shell.js"),
    ]);
    const fixture = document.createElement("section");
    fixture.id = "fixture-motion";
    fixture.innerHTML = `
      <style>#fixture-motion p.clamped{display:-webkit-box;-webkit-box-orient:vertical;-webkit-line-clamp:3;overflow:hidden}</style>
      <p class="clamped" data-clamp style="width:100px;line-height:20px">${"строка текста для примера ".repeat(12)}</p><button class="more-btn">Подробнее</button>
      <span class="seg-ind"></span><span data-roll="75%" data-roll-in></span>
      <input type="range" min="0" max="100" value="35"><span data-tip="Тест подсказки"></span>`;
    document.body.append(fixture);
    clampMore(fixture);
    const toggle = fixture.querySelector(".more-btn");
    const collapsed = toggle.textContent;
    toggle.click();
    const expanded = toggle.textContent;
    toggle.click();
    const collapseAgain = toggle.getAttribute("aria-expanded");
    const indicator = fixture.querySelector(".seg-ind");
    let animation;
    indicator.animate = (frames, options) => { animation = { frames, options }; return {}; };
    glide(indicator, { x: 8, y: 4, w: 44, h: 40 });
    glide(indicator, { x: 76, y: 4, w: 57, h: 40 });
    const slider = fixture.querySelector('input[type="range"]');
    slider.value = 65;
    slider.dispatchEvent(new Event("input", { bubbles: true }));
    const fill = slider.style.getPropertyValue("--fill");
    showTip(fixture.querySelector("[data-tip]"));
    const tip = document.querySelector("#nb-tip").textContent;
    hideTip();
    await new Promise((resolve) => requestAnimationFrame(() => requestAnimationFrame(resolve)));
    const roll = fixture.querySelector(".roll")?.getAttribute("aria-label");
    fixture.remove();
    return { collapsed, expanded, collapseAgain, animation, fill, roll, tip };
  });
  assert.match(result.collapsed, /Показать ещё \d+ строк/);
  assert.equal(result.expanded, "Свернуть");
  assert.equal(result.collapseAgain, "false");
  assert.equal(result.animation.options.duration, 460);
  assert.equal(result.animation.frames[1].offset, .42);
  assert.equal(result.animation.frames[1].width, "125px");
  assert.equal(result.fill, "65%");
  assert.equal(result.roll, "75%");
  assert.equal(result.tip, "Тест подсказки");
}

main().catch((failure) => { console.error(failure); process.exitCode = 1; });
