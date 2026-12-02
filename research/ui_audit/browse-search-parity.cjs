// Run with Node and Playwright. Chromium serves the original web JS from localhost;
// all API calls, including actions that write, are handled by these fixtures.
const assert = require("node:assert/strict");
const { createServer } = require("node:http");
const { readFile } = require("node:fs/promises");
const { extname, resolve, sep } = require("node:path");
const { chromium, devices } = require("playwright");

const root = resolve(__dirname, "../..");
const mime = { ".html": "text/html", ".js": "text/javascript", ".css": "text/css", ".svg": "image/svg+xml", ".woff2": "font/woff2" };
const fixture = async name => JSON.parse(await readFile(resolve(root, `android/app/src/test/resources/fixtures/${name}.json`)));

async function run() {
  const [search, marketSeeds, eventSeed] = await Promise.all(["search_parity", "markets", "event"].map(fixture));
  const now = Math.floor(Date.now() / 1000);
  const markets = Array.from({ length: 21 }, (_, index) => ({
    ...marketSeeds[index % marketSeeds.length], slug: `fixture-${index}`, title: `Рынок ${index}`,
  }));
  const server = createServer(async (request, response) => {
    const path = new URL(request.url, "http://localhost").pathname;
    const file = resolve(root, path.startsWith("/static/") ? path.slice(1) : "static/index.html");
    if (!file.startsWith(root + sep)) return response.writeHead(403).end();
    try {
      const body = await readFile(file);
      response.writeHead(200, { "Content-Type": mime[extname(file)] || "application/octet-stream" });
      response.end(extname(file) === ".html" ? body.toString().replaceAll("{{VERSION}}", "fixture") : body);
    } catch { response.writeHead(404).end(); }
  });
  await new Promise((ok, fail) => server.once("error", fail).listen(0, "127.0.0.1", ok));
  const origin = `http://127.0.0.1:${server.address().port}`;
  let browser;
  try {
    browser = await chromium.launch({ executablePath: process.env.PARITY_CHROMIUM || "/usr/bin/chromium" });
    const context = await browser.newContext({ ...devices["Pixel 7"], timezoneId: "UTC", serviceWorkers: "block" });
    await context.addInitScript(() => { window.EventSource = class extends EventTarget { close() {} }; });
    const calls = [], writes = [], unexpected = [];
    const home = structuredClone(search.home);
    search.result.groups.traders.rows[0].data.tags = ["whale", "active", "loser", "custom"];
    let watched = [
      { kind: "trader", key: "0x0123456789abcdef", label: "Alpha" },
      { kind: "event", key: "fixture-0", label: "Рынок 0" },
      { kind: "tag", key: "politics", label: "Политика" },
    ];
    let failPage = true, failQuick = true, authenticated = true;
    const interceptApi = async interception => {
      const request = interception.request(), url = new URL(request.url());
      if (url.origin !== origin || url.pathname === "/img") return interception.abort();
      if (!url.pathname.startsWith("/api/")) return interception.continue();
      const path = url.pathname, query = Object.fromEntries(url.searchParams);
      const send = (json, status = 200) => interception.fulfill({ json, status }).catch(() => {});
      const wrap = data => ({ data, fetched: now });
      calls.push({ path, ...query });
      if (request.method() === "POST") {
        const body = request.postDataJSON();
        writes.push({ path, body });
        switch (path) {
          case "/api/watchlist": {
            const id = row => row.kind === body.kind && row.key === body.key;
            const on = typeof body.on === "boolean" ? body.on : !watched.some(id);
            watched = watched.filter(row => !id(row));
            if (on) watched.push(body);
            return send({ on });
          }
          case "/api/search/saved":
            home.saved.push({ ...body, id: 16 });
            return send({ id: 16 });
          case "/api/search/saved/update":
            home.saved.find(row => String(row.id) === String(body.id)).notify = body.notify;
            return send({ ok: true });
          case "/api/search/saved/delete":
            home.saved = home.saved.filter(row => String(row.id) !== String(body.id));
            return send({ ok: true });
          case "/api/search/recent/forget":
            if (body.kind === "query") home.recent = home.recent.filter(row => row !== body.value);
            else home.opened = home.opened.filter(row => row.key !== body.value);
            return send({ ok: true });
          case "/api/search/recent/clear":
            home.recent = [];
            return send({ ok: true });
          case "/api/search/visit":
          case "/api/autopilot/action": return send({ ok: true });
          default: unexpected.push(path); return send({ error: "Неожиданное изменение" }, 405);
        }
      }
      switch (path) {
        case "/api/session": return send(authenticated
          ? { user: { id: 1, username: "Локальный тест" }, account: { id: 1, cash: 400 } } : { user: null });
        case "/api/watchlist": return send(watched);
        case "/api/markets": {
          if (query.offset === "20" && failPage) {
            failPage = false;
            return send({ error: "Тестовая ошибка страницы" }, 503);
          }
          const offset = Number(query.offset || 0);
          return send(wrap(markets.slice(offset, offset + 20)));
        }
        case "/api/tags": return send({ at: now, events: 1400, rows: query.q.includes("нет") ? [] : [{ slug: "politics", label: "Политика", count: 31 }] });
        case "/api/event": return query.slug === "missing-market"
          ? send({ error: "Событие не найдено" }, 404) : send(wrap({ ...eventSeed, slug: query.slug }));
        case "/api/trader": return send({ stats: { name: "Alpha", win_rate: 64 }, overall: { rank: 4, pnl: 4200 }, networth: 19200 });
        case "/api/search/home": return send(home);
        case "/api/search/saved": return send({ rows: home.saved });
        case "/api/search": {
          if (query.q === "ошибка" && failQuick) { failQuick = false; return send({ error: "Тестовая ошибка быстрого поиска" }, 503); }
          if (query.q === "0xABC") return send({ go: "/traders/0xABC" });
          return send(wrap(search.result));
        }
        case "/api/search/full": {
          const kind = query.kind || "all";
          if (query.q === "пусто") return send({ kind, groups: {}, rows: [], total: 0 });
          if (kind === "trades") return send({ kind, scanned: [{ slug: "fixture-0", title: "Рынок 0" }],
            total: 1, rows: [{ event_slug: "fixture-0", title: "Рынок 0", timestamp: now, proxy_wallet: "0x0123456789abcdef",
              name: "Alpha", side: "BUY", outcome: "Yes", price: .22, size: 50, tags: ["whale"] }] });
          const group = search.result.groups[kind];
          return send({
            ...search.result, kind, sort: query.sort, rows: group?.rows || [], total: group?.total,
            filters: { ...search.result.filters, ...Object.fromEntries(Object.entries(query).filter(([key]) => key === "category" || key.startsWith("price"))) },
          });
        }
        case "/api/notifications": return send({ rows: [], unread: 0 });
        default: return send([]);
      }
    };
    await context.route("**/*", interceptApi);
    const page = await context.newPage();
    page.setDefaultTimeout(8000);
    const open = suffix => page.goto(origin + suffix, { waitUntil: "domcontentloaded" });
    const routeParameter = (name, value) => page.waitForURL(url => url.searchParams.get(name) === value);
    const shown = (text, where = page) => where.getByText(text, { exact: true }).first().waitFor();
    const changed = (path, predicate = () => true) => calls.some(call => call.path === path && predicate(call));
    const write = (path, predicate = () => true) => writes.find(item => item.path === path && predicate(item.body))?.body;
    const report = {};

    await open("/markets?category=crypto&sort=liquidity");
    await page.locator(".mcard").first().waitFor();
    assert.equal(await page.locator(".mcard").count(), 20);
    assert(changed("/api/markets", q => q.order === "liquidity" && q.tag === "crypto" && q.offset === "0"));
    await page.getByRole("button", { name: "Загрузить ещё" }).click();
    await shown("Тестовая ошибка страницы");
    await page.getByRole("button", { name: "Повторить" }).click();
    await shown("Рынок 20");
    assert.equal(calls.filter(q => q.path === "/api/markets" && q.offset === "20").length, 2);
    await page.locator("summary", { hasText: "Подобрать рынки фразой" }).click();
    const screener = page.locator("#scr");
    await screener.locator("[name=cat]").selectOption("спорт");
    await screener.locator("[name=price]").selectOption("цена от 90¢");
    await screener.locator("[name=vol]").selectOption("объём от $10k");
    await screener.locator("[name=end]").selectOption("до завтра");
    await shown("«спорт цена от 90¢ объём от $10k до завтра»");
    await screener.getByRole("button", { name: "Найти" }).click();
    await routeParameter("q", "спорт цена от 90¢ объём от $10k до завтра");
    report.markets = { firstPage: 20, retriedOffset: 20, screener: new URL(page.url()).searchParams.get("q") };

    await open("/tags");
    await shown("Политика", page.locator("#tag-grid"));
    await page.locator("#tag-q").fill("нет такой темы");
    await routeParameter("q", "нет такой темы");
    await shown("Теги не найдены");
    await page.locator("#tag-q").fill("пол");
    await routeParameter("q", "пол");
    await page.locator("#tag-grid").getByRole("link", { name: "Политика" }).click();
    await page.waitForURL(origin + "/tags/politics");
    const tagged = page.waitForRequest(req => {
      const url = new URL(req.url());
      return url.pathname === "/api/markets" && url.searchParams.get("order") === "volume" && url.searchParams.get("tag") === "politics";
    });
    await page.locator("#tg-sort").selectOption("volume");
    await tagged;
    await routeParameter("sort", "volume");
    await page.locator("#tg-list .mcard").first().waitFor();
    assert.equal(new URL((await tagged).url()).searchParams.get("tag"), "politics");
    await open("/watchlist");
    await shown("Alpha", page.locator("#w-list"));
    await page.getByRole("link", { name: /^Рынки\s*1$/ }).click();
    await routeParameter("tab", "markets");
    await page.locator("#w-grid .mcard").waitFor();
    await page.getByRole("link", { name: /^Теги\s*1$/ }).click();
    await routeParameter("tab", "tags");
    const tagStar = page.locator("#w-list .tag-card .star-btn");
    await tagStar.click();
    await shown("Убрано из избранного");
    await page.locator("#w-list .tag-card .star-btn[aria-pressed=false]").waitFor();
    await page.getByRole("button", { name: "Вернуть" }).click();
    await page.locator("#w-list .tag-card .star-btn[aria-pressed=true]").waitFor();
    assert(changed("/api/event", q => q.slug === "fixture-0"));
    assert(changed("/api/trader", q => q.wallet === "0x0123456789abcdef"));
    report.tagsAndWatchlist = { tagQuery: "пол", selectedTagSort: "volume", watchTabs: ["traders", "markets", "tags"], undo: true };

    const phrase = "трейдеры политика трамп";
    await open("/search?q=" + encodeURIComponent(phrase));
    await page.locator(".s-notes").filter({ hasText: "Понял как:" }).waitFor();
    assert(changed("/api/search/full", q => q.q === phrase && q.record === "1"));
    await page.locator(".s-chips [data-chip='1']").click();
    await routeParameter("q", "трейдеры трамп");
    await page.locator("#s-tabs").getByRole("link", { name: "Трейдеры" }).click();
    await routeParameter("kind", "traders");
    await page.locator(".facet select").first().selectOption("category=crypto");
    await routeParameter("category", "crypto");
    await page.locator("#s-sort").selectOption("pnl");
    await routeParameter("sort", "pnl");
    await page.getByRole("link", { name: "Дальше" }).click();
    await routeParameter("offset", "50");
    await page.locator(".pager").filter({ hasText: "51–66 из 66" }).waitFor();
    assert(changed("/api/search/full", q => q.kind === "traders" && q.offset === "50" && q.sort === "pnl"));
    await page.locator("[data-bench]").click();
    await shown("Alpha — на скамейке автопилота");
    assert.deepEqual(write("/api/autopilot/action"), { wallet: "0x0123456789abcdef", action: "bench" });
    await page.locator("#s-save").click();
    const save = page.locator("#sv-form");
    await save.locator("[name=name]").fill("Мобильный тест");
    await save.locator("[name=notify]").check();
    await save.getByRole("button", { name: "Сохранить", exact: true }).click();
    await shown("Поиск сохранён");
    const saved = write("/api/search/saved");
    assert.deepEqual(saved, { name: "Мобильный тест", query: "трейдеры трамп", kind: "traders",
      params: { category: "crypto", sort: "pnl" }, notify: true, pinned: true });
    await page.locator("#s-tabs").getByRole("link", { name: "Сделки" }).click();
    await routeParameter("kind", "trades");
    await page.locator(".trades-table tbody tr").waitFor();
    assert.match(await page.locator(".trades-table tbody tr").innerText(), /Alpha.*Покупка.*Рынок 0.*Yes/s);
    await open("/search");
    await page.locator("[data-saved-act=notify][data-id='12']").click();
    await page.locator("[data-saved-act=notify][data-id='12'][data-on='0']").waitFor();
    await page.locator("[data-saved-act=delete][data-id='14']").click();
    await page.locator("[data-saved-act=delete][data-id='14']").waitFor({ state: "detached" });
    await open("/search?saved=12");
    await routeParameter("price_max", "0.2");
    assert.equal(new URL(page.url()).searchParams.get("kind"), "events");
    const resumedSavedRoute = page.url().slice(origin.length);
    await page.locator("#f-reset").click();
    await page.waitForURL(url => url.searchParams.get("q") === "крипто" && !url.searchParams.has("price_max") && !url.searchParams.has("sort"));
    await page.locator("#main #s-form [name=q]").fill("  новый рынок  ");
    await page.locator("#main #s-form").getByRole("button", { name: "Найти" }).click();
    await routeParameter("q", "новый рынок");
    assert.equal(new URL(page.url()).searchParams.get("kind"), "events");
    report.search = { parsedChip: "политика", selectedFacet: "crypto", pagedOffset: 50, save: saved, savedRoute: resumedSavedRoute, reset: true, find: "новый рынок",
      notificationUpdated: Boolean(write("/api/search/saved/update")), savedDeleted: Boolean(write("/api/search/saved/delete")) };

    await page.locator("[data-palette]:visible").first().click();
    const palette = page.locator("dialog.pal");
    const paletteInput = palette.locator("input");
    await shown("Вы открывали", palette);
    await palette.locator('[data-prefix=">"]').click();
    await paletteInput.fill("> кандидаты автопилот");
    await palette.getByRole("option", { name: /Кандидаты автопилота/ }).waitFor();
    assert.equal(await palette.getByRole("option").count(), 1);
    await paletteInput.fill("ошибка");
    await shown("Тестовая ошибка быстрого поиска", palette);
    await palette.getByRole("button", { name: "Повторить" }).click();
    await shown("Трейдеры", palette);
    await palette.locator(".pal-head").filter({ hasText: "Трейдеры" }).getByRole("link", { name: "ещё 65" }).click();
    await routeParameter("kind", "traders");
    await routeParameter("q", "ошибка");
    await page.locator("[data-palette]:visible").first().click();
    await paletteInput.fill("0xABC");
    await shown("Распознана ссылка или адрес", palette);
    assert(!page.url().endsWith("/traders/0xABC"));
    await page.goBack();
    await palette.waitFor({ state: "detached" });
    await page.locator("[data-palette]:visible").first().click();
    const historyRow = palette.locator(".pal-row[data-hist]").filter({ hasText: "киты купили за сутки" });
    await historyRow.waitFor();
    const touch = await context.newCDPSession(page);
    const box = await historyRow.boundingBox();
    const x = box.x + box.width * 0.82, y = box.y + box.height / 2;
    const contact = (type, xx, yy) => touch.send("Input.dispatchTouchEvent", { type, touchPoints: type === "touchEnd" ? [] : [{ x: xx, y: yy }] });
    await contact("touchStart", x, y);
    for (let i = 1; i <= 5; i++) await contact("touchMove", x - box.width * .12 * i, y);
    await contact("touchEnd");
    await historyRow.waitFor({ state: "detached" });
    assert.deepEqual(write("/api/search/recent/forget"), { kind: "query", value: "киты купили за сутки" });
    await palette.getByRole("button", { name: "Очистить", exact: true }).click();
    await shown("История поиска очищена");
    await palette.locator("[data-pal-close]").click();
    await palette.waitFor({ state: "detached" });
    report.palette = { commands: true, requestRetry: true, groupMore: 65, address: true, back: true, swipeForget: true,
      historyCleared: Boolean(write("/api/search/recent/clear")) };
    const dock = page.locator("#mobile");
    const roundSearch = page.locator(".dock-search");
    const scroll = top => page.evaluate(y => scrollTo({ top: y, behavior: "instant" }), top);
    await open("/markets");
    await page.locator(".mcard").first().waitFor();
    await dock.locator('a.cur[href="/markets"]').waitFor();
    await scroll(159);
    await page.waitForFunction(() => scrollY === 159);
    assert.equal(await dock.evaluate(el => el.classList.contains("mini")), false);
    const unchanged = page.url();
    const expandedWidth = (await dock.boundingBox()).width;
    await scroll(225);
    await dock.locator(".cur span").waitFor();
    await page.waitForFunction(max => document.querySelector("#mobile").getBoundingClientRect().width < max - 100, expandedWidth);
    const compactWidth = (await dock.boundingBox()).width;
    await dock.locator(".cur").click();
    assert.equal(page.url(), unchanged);
    await page.waitForFunction(() => !document.querySelector("#mobile").classList.contains("mini"));
    await scroll(300);
    await dock.locator(".cur span").waitFor();
    await scroll(210);
    await page.waitForFunction(() => !document.querySelector("#mobile").classList.contains("mini"));
    await scroll(140);
    await page.waitForFunction(() => scrollY <= 140);
    await dock.getByRole("button", { name: "Меню" }).click();
    const menu = page.locator("dialog .mobile-menu");
    await menu.getByRole("link", { name: "Настройки" }).waitFor();
    await roundSearch.waitFor({ state: "hidden" });
    await menu.getByRole("link", { name: "Поиск", exact: true }).click();
    await page.waitForURL(origin + "/search");
    assert.equal(await dock.locator("a.cur").count(), 0);
    await page.goBack();
    await page.waitForURL(origin + "/markets");
    await dock.locator('a.cur[href="/markets"]').waitFor();
    assert.equal(await dock.evaluate(el => el.classList.contains("mini")), false);
    await roundSearch.click();
    await palette.waitFor();
    await roundSearch.waitFor({ state: "hidden" });
    await page.goBack();
    await palette.waitFor({ state: "detached" });
    await roundSearch.waitFor();
    authenticated = false;
    await open("/markets");
    await page.locator(".mcard").first().waitFor();
    await scroll(235);
    await dock.locator(".cur span").waitFor();
    await dock.locator(".cur").click();
    await dock.getByRole("button", { name: "Меню" }).click();
    await menu.getByRole("button", { name: "Войти" }).waitFor();
    assert.equal(await menu.getByRole("link", { name: "Настройки" }).count(), 0);
    report.dock = { expandedWidth, compactWidth, expandByTap: true, expandOnScrollUp: true, backReset: true,
      hiddenSearchUnderModal: true, guestCollapse: true, guestMenuLogin: true };
    authenticated = true;
    const wide = await browser.newContext({ viewport: { width: 1100, height: 850 }, timezoneId: "UTC", serviceWorkers: "block" });
    await wide.addInitScript(() => { window.EventSource = class extends EventTarget { close() {} }; });
    await wide.route("**/*", interceptApi);
    const desk = await wide.newPage();
    desk.setDefaultTimeout(8000);
    const preview = desk.locator(".pal-prev");
    const choosePreview = async (value, title) => {
      await desk.goto(origin + "/markets", { waitUntil: "domcontentloaded" });
      await desk.locator("[data-palette]:visible").first().click();
      await desk.locator(".pal input").fill(value);
      await desk.locator(".pal").getByRole("option", { name: new RegExp(title) }).first().hover();
      await preview.locator(".pp-head").filter({ hasText: title }).waitFor();
    };
    await choosePreview("trump", "Trump wins");
    await preview.getByRole("button", { name: "Купить Нет", exact: true }).click();
    await desk.waitForURL(origin + "/event/fixture-market?outcome=1");
    await choosePreview("trump", "Trump wins");
    await preview.getByRole("button", { name: "Купить Да", exact: true }).click();
    await desk.waitForURL(origin + "/event/fixture-market");
    await choosePreview("alpha", "Alpha");
    const priorBench = writes.filter(item => item.path === "/api/autopilot/action").length;
    await preview.getByRole("button", { name: "На скамейку", exact: true }).click();
    await desk.getByText("Alpha — на скамейке автопилота", { exact: true }).waitFor();
    assert.equal(writes.filter(item => item.path === "/api/autopilot/action").length, priorBench + 1);
    await preview.getByRole("button", { name: "Копировать", exact: true }).click();
    await desk.waitForURL(origin + "/copy-trading/new?leader=0x0123456789abcdef");
    await choosePreview("alpha", "Alpha");
    await preview.getByRole("button", { name: "Профиль", exact: true }).click();
    await desk.waitForURL(origin + "/traders/0x0123456789abcdef");
    await choosePreview("politics", "Политика");
    const starRequest = desk.waitForRequest(req => req.method() === "POST" && new URL(req.url()).pathname === "/api/watchlist");
    await preview.locator(".star-btn").click();
    const starPayload = (await starRequest).postDataJSON();
    assert.equal(starPayload.kind, "tag");
    assert.equal(starPayload.key, "politics");
    await preview.getByRole("button", { name: "Открыть", exact: true }).click();
    await desk.waitForURL(origin + "/tags/politics");
    report.widePreview = { viewport: [1100, 850], buyYes: true, buyNo: true, bench: true, copy: true, profile: true, tag: true };

    const deskOpen = path => desk.goto(origin + path, { waitUntil: "domcontentloaded" });
    await deskOpen("/markets");
    const catalogueCards = desk.locator("#m-list .mcard");
    await catalogueCards.nth(1).waitFor();
    const [first, second] = await Promise.all([catalogueCards.nth(0).boundingBox(), catalogueCards.nth(1).boundingBox()]);
    assert(first && second && first.x < second.x && Math.abs(first.y - second.y) < 2);
    await catalogueCards.first().locator(".mc-row .no").first().click();
    await desk.waitForURL(url => url.pathname === "/event/fixture-0" && url.searchParams.get("outcome") === "1");
    const outcome = new URL(desk.url()).searchParams.get("contract");
    assert.equal(outcome, markets[0].contracts[0].condition);

    watched = [{ kind: "event", key: "fixture-0", label: "Рынок 0" }, { kind: "event", key: "missing-market", label: "Недоступный рынок" }];
    await deskOpen("/watchlist?tab=markets");
    await shown("Presidential Election Winner 2028", desk.locator("#w-list"));
    await shown("Событие недоступно или завершено.", desk.locator("#w-list"));
    assert(changed("/api/event", q => q.slug === "missing-market"));
    assert.equal(await desk.getByRole("link", { name: "Недоступный рынок", exact: true }).getAttribute("href"), "/event/missing-market");

    watched = [];
    for (const [tab, label, path] of [["traders", "Найти трейдеров", "/traders"],
      ["markets", "Открыть рынки", "/markets"], ["tags", "Открыть теги", "/tags"]]) {
      await deskOpen("/watchlist?tab=" + tab);
      await shown("Здесь пока пусто", desk.locator("#w-list"));
      assert.equal(await desk.locator("#w-list .empty-box .empty-art").count(), 1);
      await desk.locator("#w-list").getByRole("link", { name: label }).click();
      await desk.waitForURL(origin + path);
    }

    await deskOpen("/search?q=" + encodeURIComponent("пусто"));
    await shown("Ничего не найдено", desk.locator("#s-res"));
    await desk.locator(".s-trades-hint").click();
    await shown("Сделок не найдено", desk.locator("#s-res"));
    assert.equal(await desk.locator("#s-res .empty-box .empty-art").count(), 1);

    const starKinds = [["events", "event", "fixture-market"], ["traders", "trader", "0x0123456789abcdef"], ["tags", "tag", "politics"]];
    for (const [tab, kind, key] of starKinds) {
      await deskOpen("/search?q=fixture&kind=" + tab);
      if (tab === "traders") {
        for (const label of ["Кит", "Активный", "Серия убытков", "custom"]) await shown(label, desk.locator("#s-res .ttags"));
      }
      const request = desk.waitForRequest(req => req.method() === "POST" && new URL(req.url()).pathname === "/api/watchlist");
      const star = desk.locator(`#s-res [data-star="${kind}"]`);
      await star.click();
      await desk.locator(`#s-res [data-star="${kind}"][aria-pressed="true"]`).waitFor();
      const payload = (await request).postDataJSON();
      assert.equal(payload.kind, kind);
      assert.equal(payload.key, key);
    }
    await desk.locator("#s-res .s-main").click();
    await desk.waitForURL(origin + "/tags/politics");
    assert(write("/api/search/visit", body => body.kind === "tag" && body.key === "politics"));
    report.resultsAndWatchlist = { marketColumns: true, cardOutcome: 1, missingEventFallback: true,
      emptyWatchTabs: ["/traders", "/markets", "/tags"], emptySearchTrades: true, resultStars: starKinds.map(([, kind]) => kind),
      traderTags: true, resultTagVisit: true, resultBench: Boolean(write("/api/autopilot/action", body => body.action === "bench")) };
    assert.deepEqual(unexpected, []);
    console.log(JSON.stringify(report, null, 2));
  } finally {
    await browser?.close();
    await new Promise(resolve => server.close(resolve));
  }
}

run().catch(error => { console.error(error); process.exitCode = 1; });
