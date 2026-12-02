// Mobile reference interactions against localhost, with all application data and writes mocked.
const assert = require("node:assert/strict");
const { createServer } = require("node:http");
const { readFile } = require("node:fs/promises");
const { extname, resolve, sep } = require("node:path");
const { chromium, devices } = require("playwright");

const root = resolve(__dirname, "../..");
const fixture = async (name) => JSON.parse(await readFile(resolve(root, "android/app/src/test/resources/fixtures/" + name + ".json")));
const mime = { ".html": "text/html", ".js": "text/javascript", ".css": "text/css", ".svg": "image/svg+xml", ".woff2": "font/woff2" };
const now = 1796210050;
const prices = [[now - 7200, .18], [now - 3600, .25], [now, .22]];

async function run() {
  const [event, traders, book, accounts] = await Promise.all(["event", "traders", "book", "accounts"].map(fixture));
  const single = { ...event, slug: "fixture-single", title: "Рынок со стаканом", count: 1, live: false, closed: false,
    end: new Date((now + 7200) * 1000).toISOString(), volume24h: 100, contracts: [{ ...event.contracts[0], closed: false }] };
  const events = [single, ...Array.from({ length: 10 }, (_, i) => ({ ...event, slug: "fixture-" + i, title: "Событие " + i }))];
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
  await new Promise((ok, fail) => { server.once("error", fail); server.listen(0, "127.0.0.1", ok); });
  const origin = "http://127.0.0.1:" + server.address().port;
  let browser;
  try {
    browser = await chromium.launch({ executablePath: process.env.HOME_CHROMIUM || "/usr/bin/chromium" });
    let authenticated = true, missingFeatured = false, failHome = false, failOrder = false, stars = false;
    let waitingForHero = null;
    const writes = [], read = [];
    const context = await browser.newContext({ ...devices["Pixel 7"], timezoneId: "UTC", serviceWorkers: "block" });
    await context.addInitScript((time) => {
      window.parityClock = time * 1000;
      Date.now = () => window.parityClock;
      window.EventSource = class extends EventTarget { close() {} };
    }, now);
    await context.route("**/*", async (route) => {
      const request = route.request(), url = new URL(request.url());
      if (url.origin !== origin || url.pathname === "/img") return route.abort();
      if (!url.pathname.startsWith("/api/")) return route.continue();
      read.push(url.pathname);
      const send = (json, status = 200) => route.fulfill({ json, status }).catch(() => {});
      const wrap = (data) => ({ data, fetched: now });
      switch (url.pathname) {
        case "/api/session": return send(authenticated ? {user:{id:1,username:"Тест"},account:accounts.accounts[0]} : {user:null});
        case "/api/home":
          if (failHome) { failHome = false; return send({error:"Нет агрегата"}, 503); }
          return send({featured:wrap(missingFeatured ? [] : events.slice(0, 2)), volume:wrap({total24h:2400,previous24h:2000,chart:prices})});
        case "/api/event": {
          const slug = url.searchParams.get("slug");
          if (waitingForHero?.slug === slug) await waitingForHero.ready;
          return send(wrap(events.find(item => item.slug === slug) || event));
        }
        case "/api/event-trades": return send(wrap({ rows: [
          { title: "Небольшая сделка", event_slug: "fixture-2", size: 200, price: .25, timestamp: now, side: "BUY", outcome: "Да" },
          { title: "Крупная сделка", event_slug: "fixture-2", size: 1000, price: .50, timestamp: now - 1, side: "SELL", outcome: "Нет" },
        ], next: null }));
        case "/api/prices": return send(wrap(prices));
        case "/api/markets": return send(wrap(events));
        case "/api/hot": return send(traders.slice(0, 3));
        case "/api/traders": return send({rows:traders.slice(0, 3),period:"all",sort:"pnl"});
        case "/api/book": return send(book);
        case "/api/first-steps": return send({bet:true,watch:false,copy:true,autopilot:false});
        case "/api/watchlist":
          if (request.method() === "POST") { stars = !stars; return send({on:stars}); }
          return send(stars ? [{kind:"event",key:single.slug,label:single.title}] : []);
        case "/api/order":
          writes.push(request.postDataJSON());
          return failOrder ? send({error:"Недостаточно средств"}, 400) : send({status:"filled",filled:10,avg:.25});
        case "/api/notifications": return send({rows:[],unread:0});
        default: return send([]);
      }
    });
    const page = await context.newPage();
    page.setDefaultTimeout(7500);
    await page.goto(origin);
    const card = page.locator(".mcard").first();
    await card.waitFor();
    await page.locator(".ft-row").first().waitFor();
    assert.equal(await page.locator(".mcard").count(), 8);
    assert.equal(await page.locator("#more").isVisible(), false);
    assert.equal(await page.locator(".fs-count").textContent(), "2 из 4");
    const firstHref = await page.locator(".ft-row").last().getAttribute("href");
    assert(firstHref.startsWith("/event/fixture-single?contract=") && firstHref.endsWith("&outcome=1"));
    assert(read.includes("/api/prices"));
    if (process.argv.includes("--hero-actions")) {
      const badge = card.locator(".thin-badge");
      const reason = await badge.getAttribute("data-tip");
      await badge.hover();
      const tooltip = page.locator("#nb-tip.on");
      await tooltip.waitFor();
      assert.equal(await tooltip.textContent(), reason);
      const bb = await badge.boundingBox();
      const tb = await tooltip.boundingBox();
      assert.ok(Math.abs((bb.y - 8) - (tb.y + tb.height)) < 2 || Math.abs(tb.y - (bb.y + bb.height + 8)) < 2);
      await page.mouse.move(4, 4);
      await tooltip.waitFor({ state: "hidden" });

      await page.evaluate(() => {
        window.heroTransitions = [];
        const start = document.startViewTransition.bind(document);
        document.startViewTransition = callback => {
          const record = { source: document.querySelector('.mcard .thumb[style*="view-transition-name"]')?.tagName };
          window.heroTransitions.push(record);
          return start(() => {
            callback();
            record.destination = document.querySelector("#main .ev-img")?.style.viewTransitionName;
          });
        };
      });
      const link = page.locator('.mcard .mc-head a[href="/event/fixture-2"]').first();
      await link.scrollIntoViewIfNeeded();
      const sourceScroll = await page.evaluate(() => scrollY);
      let release;
      waitingForHero = { slug: "fixture-2", ready: new Promise(ok => { release = ok; }) };
      await link.click();
      await page.locator(".leaving .mcard").first().waitFor({state:"attached"});
      await page.waitForTimeout(350);
      assert.deepEqual(await page.evaluate(() => window.heroTransitions), []);
      release();
      await page.waitForFunction(() => window.heroTransitions[0]?.destination === "nb-hero");
      assert.ok(await page.evaluate(() => Boolean(window.heroTransitions[0].source)));
      await page.goBack();
      await link.waitFor();
      await page.waitForFunction(y => Math.abs(scrollY - y) < 3, sourceScroll);
      assert.equal(await page.evaluate(() => window.heroTransitions.length), 1);

      await page.goto(origin + "/event/fixture-2?tab=trades");
      const chart = page.locator("#t-table .val-cell .mb i");
      await chart.first().waitFor({state:"attached"});
      assert.deepEqual(await chart.evaluateAll(bars => bars.map(bar => bar.style.width)), ["10%", "25%", "20%", "100%", "50%", "100%"]);
      console.log("Market card tooltip placement, deferred forward thumbnail, Back scroll restore, and three trade minibar scales passed.");
      return;
    }
    await page.locator(".ft-row").last().click();
    await page.waitForURL(origin + firstHref);
    assert.equal(writes.length, 0);
    await page.goto(origin + "/?show=traders");
    await page.locator(".tr-table tbody tr").first().waitFor();
    assert.equal(await page.locator(".tr-table tbody tr").count(), 3);
    await page.getByRole("link", {name:"Весь рейтинг"}).waitFor();

    await page.goto(origin);
    await card.locator(".mc-gauge").click();
    await card.locator(".mc-book .mcb-spread").waitFor();
    assert.equal(await card.locator(".mcb-row").count(), Math.min(3, book.asks.length) + Math.min(3, book.bids.length));
    await page.goBack();
    await card.locator(".mc-gauge").waitFor();
    assert.equal(read.filter(x => x === "/api/book").length, 1);
    await card.locator(".star-btn").click();
    await card.locator(".star-btn.on").waitFor();
    await card.locator(".star-btn").click();
    await page.getByRole("button", {name:"Вернуть", exact:true}).click();
    await card.locator(".star-btn.on").waitFor();

    failOrder = true;
    await card.locator('.mc-btn[data-o="1"]').click();
    await card.locator(".mc-tk").getByRole("button", {name:"$50", exact:true}).click();
    await card.locator(".mc-tk-go").click();
    await page.getByText("Недостаточно средств", {exact:true}).waitFor();
    assert.equal(await card.locator(".mc-tk-go").isEnabled(), true);
    failOrder = false;
    await card.locator(".mc-tk-go").click();
    await card.getByRole("button", {name:"Готово", exact:true}).waitFor();
    assert.deepEqual(writes[1], {condition:single.contracts[0].condition,token:single.contracts[0].outcomes[1].token,side:"buy",type:"market",amount:50});
    await card.locator(".mc-tk").waitFor({state:"detached"});

    const devtools = await context.newCDPSession(page);
    await page.evaluate(async () => {
      const { holdConfirm, setPrivacy } = await import('/static/js/nav/money.js');
      window.moneyClicks = 0;
      window.vibrationRequests = [];
      Object.defineProperty(navigator, "vibrate", { value: pattern => { window.vibrationRequests.push(pattern); return true; }, configurable:true });
      const probe = document.createElement("div");
      probe.style.cssText = "position:fixed;top:80px;left:12px;background:#1a1525;padding:12px;z-index:1000;color:white";
      probe.innerHTML = '<button type="button" id="money-probe">Вывести</button><p class="pf-big" id="amount-probe">$104,52</p><span id="clock-probe"></span><i id="price-probe"></i>';
      document.body.append(probe);
      document.querySelector("#money-probe").onclick = () => window.moneyClicks++;
      holdConfirm(document.querySelector("#money-probe"));
      setPrivacy(true);
      document.querySelector("#clock-probe").dataset.until = String(Date.now() / 1000 + 98);
      document.querySelector("#price-probe").dataset.pay = ".20";
    });
    const contact = async selector => {
      const { x, y, width, height } = await page.locator(selector).boundingBox();
      await devtools.send("Input.dispatchTouchEvent", {type:"touchStart",touchPoints:[{x:x+width/2,y:y+height/2}]});
    };
    const release = type => devtools.send("Input.dispatchTouchEvent", {type,touchPoints:[]});
    await page.locator("#money-probe").waitFor();
    assert.equal(await page.locator("#money-probe").innerText(), "Удерживайте: вывести");
    await contact("#money-probe");
    await page.locator("#money-probe.holding").waitFor();
    await release("touchEnd");
    assert.equal(await page.evaluate(() => window.moneyClicks), 0);
    await contact("#money-probe");
    await page.waitForFunction(() => window.moneyClicks === 1);
    await release("touchEnd");
    await page.locator("#money-probe").press("Enter");
    assert.equal(await page.evaluate(() => window.moneyClicks), 2);
    await contact("#amount-probe");
    await page.waitForFunction(() => document.documentElement.classList.contains("peek-money"));
    await release("touchCancel");
    await page.waitForFunction(() => !document.documentElement.classList.contains("peek-money"));
    assert.deepEqual(await page.evaluate(() => window.vibrationRequests.slice(-2)), [[18], [8]]);
    await contact("#amount-probe");
    await page.waitForFunction(() => document.documentElement.classList.contains("peek-money"));
    await release("touchEnd");
    await page.waitForFunction(() => !document.documentElement.classList.contains("peek-money"));
    assert.equal(await page.evaluate(() => localStorage.getItem("nb:privacy")), "on");
    await page.waitForFunction(() => document.querySelector("#clock-probe").textContent === "итог через 00:01:38");
    await page.evaluate(() => { window.parityClock += 5000; document.querySelector("#price-probe").dataset.pay = ".22"; });
    await page.locator("#price-probe.fl-up").waitFor({state:"attached"});
    await page.waitForFunction(() => document.querySelector("#clock-probe").textContent === "итог через 00:01:33");
    await page.locator("#price-probe.fl-up").waitFor({state:"detached"});
    await page.evaluate(() => { document.querySelector("#price-probe").dataset.pay = ".22"; });
    assert.equal(await page.locator("#price-probe.fl-up, #price-probe.fl-down").count(), 0);
    await page.evaluate(() => { window.parityClock += 95000; document.querySelector("#price-probe").dataset.pay = ".20"; });
    await page.locator("#price-probe.fl-down").waitFor({state:"attached"});
    await page.waitForFunction(() => document.querySelector("#clock-probe").textContent === "решается");
    await page.evaluate(async () => { (await import('/static/js/nav/money.js')).setPrivacy(false); });

    missingFeatured = true;
    await page.goto(origin);
    await page.getByText("Нет данных о событиях.", {exact:true}).waitFor();
    failHome = true;
    await page.reload();
    await page.getByText("Нет агрегата", {exact:true}).waitFor();
    await page.locator("#featured").getByRole("button", {name:"Повторить"}).click();
    await page.getByText("Нет данных о событиях.", {exact:true}).waitFor();

    authenticated = false;
    missingFeatured = false;
    read.length = 0;
    await page.goto(origin);
    await card.locator('.mc-btn[data-o="0"]').waitFor();
    assert(!read.includes("/api/first-steps"));
    assert(!read.includes("/api/watchlist"));
    await card.locator('.mc-btn[data-o="0"]').click();
    await page.waitForURL(url => url.pathname === "/event/fixture-single" && url.searchParams.get("outcome") === "0");
    assert.equal(writes.length, 2);
    console.log("OK: home tabs, featured and guest links, eight cards, steps, book flip, favorite undo, order retry, home retry, hold and keyboard confirmation, privacy, ticker and quote flash");
  } finally {
    await browser?.close();
    await new Promise(ok => server.close(ok));
  }
}

run().catch(error => { console.error(error); process.exitCode = 1; });
