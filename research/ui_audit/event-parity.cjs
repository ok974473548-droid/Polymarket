// Pixel 7 reference frames of the real event page, served from the checkout with local fixture API responses.
const { createServer } = require("node:http");
const { readFile, mkdir } = require("node:fs/promises");
const { join, resolve, extname, sep } = require("node:path");
const assert = require("node:assert/strict");
const { chromium, devices } = require("playwright");
const root = resolve(__dirname, "../..");
const out = join(root, "android/docs/parity/event");
const fixture = async name => JSON.parse(await readFile(join(root, "android/app/src/test/resources/fixtures", name + ".json"), "utf8"));
async function run() {
  const interactions = process.argv.includes("--interactions");
  const [event, data, lines, accounts, quote, limit, book, roundEvent, roundData] = await Promise.all(
    ["event", "event_parity", "lines", "accounts", "quote", "quote_limit", "book","round_event","round"].map(fixture));
  const version = (await readFile(join(root, "kontur/__init__.py"), "utf8")).match(/^VERSION\s*=\s*"([^"]+)"/m)[1];
  const types = { ".js":"text/javascript", ".css":"text/css", ".svg":"image/svg+xml", ".woff2":"font/woff2", ".html":"text/html" };
  const server = createServer(async (req, res) => {
    const path = new URL(req.url, "http://localhost").pathname;
    const file = resolve(root, path.startsWith("/static/") ? path.slice(1) : "static/index.html");
    if (!file.startsWith(root + sep)) return res.writeHead(403).end();
    try {
      const raw = await readFile(file);
      res.writeHead(200, {"Content-Type": types[extname(file)] || "application/octet-stream"});
      res.end(file.endsWith(".html") ? raw.toString().replaceAll("{{VERSION}}", version) : raw);
    } catch { res.writeHead(404).end(); }
  });
  await mkdir(out, { recursive:true });
  await new Promise(resolve => server.listen(0, "127.0.0.1", resolve));
  const base = "http://127.0.0.1:" + server.address().port;
  const browser = await chromium.launch({ ...(process.env.EVENT_CHROMIUM ? {executablePath: process.env.EVENT_CHROMIUM} : {}) });
  try {
    const ctx = await browser.newContext({...devices["Pixel 7"], timezoneId:"UTC", serviceWorkers:"block"});
    await ctx.addInitScript(() => { window.EventSource = class extends EventTarget { close() {} }; });
    const page = await ctx.newPage();
    page.setDefaultTimeout(7000);
    const now = new Date("2026-12-02T12:00:00Z");
    if (interactions) await page.clock.install({time:now});
    else await page.clock.setFixedTime(now);
    let mode = "", lastQuote, comparisons = 0;
    let starred = false;
    const stars = [];
    function currentEvent() {
      if (mode === "round") return roundEvent;
      if (mode === "hints") {
        const e = structuredClone(event);
        e.volume24h = 120;
        e.calibration = {bins: [{lo:0, hi:1, won:.46, n:12345}]};
        return e;
      }
      if (!["single","match","asset","closed"].includes(mode)) return event;
      const e = structuredClone(event);
      if (mode === "closed") {
        e.closed = true;
        e.contracts.forEach(c => {c.closed = true; c.accepting = false;});
      } else {
        e.view.kind = mode;
        if (mode === "single") { e.contracts = e.contracts.slice(0,1); e.view.lines = e.view.lines.slice(0,1); }
      }
      return e;
    }
    await ctx.route("**/*", async route => {
      const url = new URL(route.request().url());
      if (url.origin !== base || url.pathname === "/img") return route.abort();
      if (!url.pathname.startsWith("/api/")) return route.continue();
      const reply = (json, status=200) => route.fulfill({json,status}).catch(()=>{});
      switch(url.pathname) {
        case "/api/session": if(mode==="guest") return reply({user:null,account:null}); return reply({user:{id:1,username:"Orion"},account:accounts.accounts[0],unread:0});
        case "/api/event":
          if (mode === "loading") await new Promise(resolve=>setTimeout(resolve,1700));
          return mode==="error" ? reply({error:"Сервис временно недоступен"},503) : reply({fetched:1796200800,data:currentEvent()});
        case "/api/crypto-round": return reply(roundData);
        case "/api/prices": {
          if (url.searchParams.has("start") && !url.searchParams.has("window")) comparisons++;
          const line = event.view.lines.find(l=>l.token===url.searchParams.get("token"));
          return reply({fetched:1796200800,data:lines.find(l=>l.name===line?.name)?.points || []});
        }
        case "/api/holders": return reply({fetched:1796200800,data:mode==="empty" ? [] : data.holders});
        case "/api/news": return reply({fetched:1796200800,data:{items:data.news}});
        case "/api/event-trades": {
          let rows = url.searchParams.get("cursor") ? data.more : data.trades;
          if (url.searchParams.get("side")) rows = rows.filter(r=>r.side===url.searchParams.get("side"));
          return reply({fetched:1796200800,data:{rows:mode==="empty"?[]:rows,next:mode==="empty"||url.searchParams.get("cursor") ? null : "page2"}});
        }
        case "/api/quote":
          lastQuote=route.request().postDataJSON();
          return reply(lastQuote.type==="limit"?limit:quote);
        case "/api/book": return reply(book);
        case "/api/watchlist": {
          if (route.request().method() === "POST") {
            stars.push(route.request().postDataJSON());
            starred = !starred;
            return reply({on:starred});
          }
          return reply(starred ? [{kind:"event", key:event.slug, label:event.title, image:event.image}] : []);
        }
        case "/api/notifications": return reply({rows:[],unread:0});
        default: if(route.request().method()!=="GET") throw Error(url.pathname); return reply([]);
      }
    });
    const fresh=async (query="",state="")=>{
      mode=state;
      await page.goto(base+"/event/"+currentEvent().slug+query,{waitUntil:"domcontentloaded"});
      await page.locator(state==="loading"?"#ev-main .sk-block":state==="error"?"#ev-main .error-box":".ev-head").waitFor();
    };
    if (interactions) {
      const cdp = await ctx.newCDPSession(page);
      const touch = (type, point) => cdp.send("Input.dispatchTouchEvent", {type, touchPoints:point ? [point] : []});
      const middle = el => el.evaluate(node => {
        node.scrollIntoView({block:"center", inline:"nearest", behavior:"instant"});
        const {x,y,width,height} = node.getBoundingClientRect();
        return {x:x+width/2,y:y+height/2};
      });
      const drag = async (from, to, release = true) => {
        await touch("touchStart", from);
        for (let step=1; step<=6; step++) await touch("touchMove", {x:from.x+(to.x-from.x)*step/6,y:from.y+(to.y-from.y)*step/6});
        if (release) await touch("touchEnd");
      };

      await fresh();
      const star = page.locator(".ev-head [data-star]");
      await star.click();
      await page.waitForFunction(() => document.querySelector(".ev-head [data-star]").getAttribute("aria-pressed") === "true");
      await star.click();
      await page.getByRole("button", {name:"Вернуть", exact:true}).click();
      await page.waitForFunction(() => document.querySelector(".ev-head [data-star]").getAttribute("aria-pressed") === "true");
      assert.equal(stars.length, 3);
      assert(stars.every(payload => payload.kind === "event" && payload.key === event.slug));

      await fresh("?w=1h");
      const periods = page.locator("[data-scrub]").first();
      const from = await middle(periods.getByText("1Ч", {exact:true}));
      const to = await middle(periods.getByText("ВСЕ", {exact:true}));
      await drag(from, to, false);
      assert.equal(new URL(page.url()).searchParams.get("w"), "1h");
      await periods.locator(".scrub-over").filter({hasText:/^ВСЕ$/}).waitFor();
      await touch("touchEnd");
      await page.waitForURL(url => !url.searchParams.has("w"));
      await periods.locator(".cur").filter({hasText:/^ВСЕ$/}).waitFor();
      await fresh("?w=1h");
      const cancelFrom = await middle(periods.getByText("1Ч", {exact:true}));
      const cancelTo = await middle(periods.getByText("ВСЕ", {exact:true}));
      await touch("touchStart", cancelFrom);
      await touch("touchCancel");
      assert.equal(new URL(page.url()).searchParams.get("w"), "1h");
      await drag(cancelFrom, cancelTo, false);
      await periods.locator(".scrub-over").filter({hasText:/^ВСЕ$/}).waitFor();
      await touch("touchCancel");
      await page.waitForURL(url => !url.searchParams.has("w"));

      const strip = page.locator("nav[data-swipe-tabs]");
      const startTab = await middle(strip.getByText("Сделки", {exact:true}));
      await drag(startTab, {x:25,y:startTab.y});
      assert.equal(new URL(page.url()).searchParams.get("tab"), null);
      const pane = await middle(page.locator(".rules-card h2"));
      const startPane = {x:280,y:pane.y};
      assert(await page.evaluate(({x,y}) => !!document.elementFromPoint(x,y)?.closest("[data-swipe-pane]"), startPane));
      await drag(startPane, {x:47,y:pane.y}, false);
      await page.locator("#ev-tab.swiping").waitFor();
      await touch("touchEnd");
      await page.waitForURL(url => url.searchParams.get("tab") === "holders");

      await fresh();
      await page.locator('[data-pick="'+event.contracts[0].condition+'"][data-o="0"]').first().click();
      const ticket = page.locator(".sheet-open");
      const amount = ticket.locator("#tk-amount");
      await amount.fill("0");
      await amount.evaluate(node => node.blur());
      const plus = ticket.locator('[data-amt="1"]');
      await plus.hover();
      await page.evaluate(() => {
        window.ticketTicks = [];
        document.addEventListener("nebula:haptic", event => window.ticketTicks.push(event.detail));
        document.addEventListener("pointerdown", event => {
          window.ticketPress = event.target.closest('[data-amt="1"]')?.dataset.amt;
        }, {once:true, capture:true});
      });
      const pause = await page.evaluate(() => Date.now() + 250);
      await page.clock.pauseAt(new Date(pause));
      await plus.hover();
      await page.mouse.down();
      assert.equal(await page.evaluate(() => window.ticketPress), "1", "pointerdown reaches the repeat button");
      let elapsed = 0;
      for (const [at, value] of [[379,"0"],[390,"1"],[1580,"8"],[1750,"13"],[2960,"68"],[3070,"93"]]) {
        await page.clock.runFor(at - elapsed);
        elapsed = at;
        assert.equal(await amount.inputValue(), value, "total at " + at + " ms");
      }
      await plus.dispatchEvent("pointercancel", {pointerType:"touch", button:0, pointerId:1, bubbles:true});
      await page.clock.runFor(510);
      assert.equal(await amount.inputValue(), "93");
      assert.deepEqual(await page.evaluate(() => ticketTicks), [[5],[5],[5],[5]]);
      assert.equal(lastQuote.amount, 93);
      await page.mouse.move(0, 0);
      await page.mouse.up();
      await page.clock.resume();
      console.log("PASS event favorite/undo, scrub release and cancel, strip and pane swipes, ticket 380/1570/1740/2950/3060 ms, cancel and haptics");
      return;
    }
    if (process.argv.includes("--head-figure")) {
      await fresh("", "single");
      const figure = page.locator(".lv-single [data-head-figure] .roll");
      const capsule = page.locator(".ch-fig");
      const plot = page.locator("#plot .pc-svg");
      await plot.waitFor();
      await page.evaluate(() => {
        const title = document.querySelector("#main h1").getBoundingClientRect();
        const top = document.querySelector("#top").getBoundingClientRect();
        window.scrollTo({top:Math.max(130, window.scrollY + title.bottom - top.bottom + 30), behavior:"instant"});
      });
      await capsule.waitFor();
      const current = await figure.getAttribute("aria-label");
      assert.equal(await capsule.textContent(), current);
      await plot.hover({position:{x:12,y:120}});
      await page.waitForFunction(value => document.querySelector(".lv-single .roll").getAttribute("aria-label") !== value, current);
      const hovered = await figure.getAttribute("aria-label");
      const stationary = await capsule.textContent();
      assert.equal(stationary, current);
      await page.evaluate(() => window.scrollBy({top:2, behavior:"instant"}));
      await page.waitForFunction(value => document.querySelector(".ch-fig").textContent === value, hovered);
      await page.mouse.move(5, 80);
      await page.waitForFunction(value => document.querySelector(".lv-single .roll").getAttribute("aria-label") === value, current);
      await page.evaluate(() => window.scrollBy({top:2, behavior:"instant"}));
      await page.waitForFunction(value => document.querySelector(".ch-fig").textContent === value, current);
      console.log(`PASS event compact figure: current ${current}, hover ${hovered}, stationary capsule ${stationary}`);
      return;
    }
    if (process.argv.includes("--sheet-swipe")) {
      await fresh();
      await page.locator('[data-pick="'+event.contracts[0].condition+'"][data-o="0"]').first().tap();
      const sheet = page.locator(".ticket.sheet-open");
      await sheet.waitFor();
      const box = await sheet.boundingBox();
      const start = {x:box.x + 24, y:box.y + 85};
      assert(await page.evaluate(({x,y}) => !!document.elementFromPoint(x,y)?.closest(".ticket.sheet-open"), start));
      const cdp = await ctx.newCDPSession(page);
      const touch = (type, point) => cdp.send("Input.dispatchTouchEvent", {type, touchPoints:point ? [point] : []});
      async function pull(expectDrag) {
        await touch("touchStart", start);
        for (let i=1; i<=6; i++) await touch("touchMove", {x:start.x,y:start.y+30*i});
        assert.equal(await sheet.evaluate(el => el.classList.contains("dragging")), expectDrag);
        await touch("touchEnd");
      }
      assert(await sheet.evaluate(el => { el.scrollTop = 100; return el.scrollTop; }) > 0);
      await pull(false);
      assert.equal(await sheet.count(), 1);
      await sheet.evaluate(el => { el.scrollTop = 0; });
      await pull(true);
      await sheet.waitFor({state:"detached"});
      console.log("PASS ticket stays open from scrolled content, closes on downward pull from the top");
      return;
    }
    if (process.argv.includes("--tooltips")) {
      await fresh("", "hints");
      const thin = page.locator(".ev-head .thin-badge");
      assert.equal(await thin.innerText(), "мало сделок");
      assert.match(await thin.getAttribute("data-tip"), /За сутки сделок на/);
      const bubble = page.locator("#nb-tip");
      await thin.hover();
      await bubble.waitFor();
      assert.equal(await bubble.textContent(), await thin.getAttribute("data-tip"));
      await page.setViewportSize({width:1000,height:839});
      const news = page.locator(".news-strip a[data-tip]").first();
      await news.hover();
      await page.waitForFunction(text => document.querySelector("#nb-tip")?.textContent === text, await news.getAttribute("data-tip"));
      await page.setViewportSize({width:412,height:839});
      await page.locator('[data-pick="' + event.contracts[0].condition + '"][data-o="0"]').first().click();
      const calibration = page.locator(".sheet-open .tk-cal");
      assert.match(await calibration.innerText(), /0–100¢ сбывались в 46% случаев/);
      const why = calibration.locator(".qh");
      await why.click();
      const help = await why.getAttribute("data-qhint") ?? await why.getAttribute("title") ?? "";
      const tip = await page.locator("body").innerText();
      assert.match(help + tip, /По 12[\s\u00a0\u202f]345 решённым ставкам/);
      assert.equal(await calibration.locator(".tk-cal-bar i").evaluate(el => el.style.left), "50%");
      assert.equal(await calibration.locator(".tk-cal-bar b").evaluate(el => el.style.left), "46%");
      console.log("PASS event thin market and news hover, calibration 50% and 46%, explanation based on 12 345 bets");
      return;
    }
    const shot=async(name,sel,wait=280)=>{
      if (sel) await page.locator(sel).first().evaluate(el => {
        const sheet = el.closest(".sheet-open");
        if (sheet && el !== sheet) sheet.scrollTop += el.getBoundingClientRect().top - sheet.getBoundingClientRect().top - 30;
        else scrollTo({top: Math.max(0, el.getBoundingClientRect().top + scrollY - 75), behavior:"instant"});
      });
      await page.waitForTimeout(wait);
      await page.evaluate(()=>document.fonts.ready);
      await page.screenshot({path:join(out,"web-"+name+".png"),scale:"css"});
    };
    await fresh("","loading"); await shot("loading",null,20);
    await fresh("","error"); await shot("error");
    await fresh(); await shot("main"); await shot("chart",".chart-card"); await shot("outcomes","#outcomes"); await shot("rules",".rules-card");
    await page.locator(".rules-card .more-btn").click(); await shot("rules-expanded",".rules-card");
    await fresh(); await page.locator(".chart-card details summary").first().click(); await shot("range",".chart-card");
    await shot("news","#news");
    for (const variant of ["single", "match", "asset", "closed", "round"]) {
      await fresh("", variant);
      await shot(variant, variant === "round" ? "#lv-host" : variant === "asset" ? "#outcomes" : variant === "closed" ? ".ev-head" : ".chart-card");
    }
    await fresh("?w=1w");
    const week = page.locator('.chart-card [data-scrub] a').nth(3);
    await week.scrollIntoViewIfNeeded();
    await week.dispatchEvent("pointerdown", { pointerType:"touch", button:0, bubbles:true });
    await page.waitForFunction(() => !!document.querySelector(".chart-card .comparing"));
    await shot("compare",".chart-card");
    assert.ok(comparisons > 0);
    await week.dispatchEvent("pointerup", {pointerType:"touch", bubbles:true});
    await fresh("?alltags=1"); await shot("tags");
    await fresh("?tab=holders&contract="+data.condition+"&side=1"); await shot("holders","#ev-tab");
    assert.equal(await page.locator("#h-contract").inputValue(),data.condition);
    await fresh("?tab=holders","empty"); await shot("holders-empty","#ev-tab");
    await fresh("?tab=trades"); await shot("trades","#ev-tab");
    await page.locator("#t-more").click(); await shot("trades-more","#ev-tab");
    await fresh("?tab=trades&big=1"); await shot("trades-large","#ev-tab");
    await fresh("?tab=trades","empty"); await shot("trades-empty","#ev-tab");
    await fresh();
    await page.locator('[data-pick="'+event.contracts[0].condition+'"][data-o="0"]').first().click();
    await page.locator(".sheet-open #tk-amount").fill("25"); await page.waitForTimeout(500);
    assert.equal(lastQuote.amount,25); assert.equal(lastQuote.token,event.contracts[0].outcomes[0].token);
    const payout = await page.locator("#tk-sum .tk-pay3").innerText();
    for (const expected of ["140", "$0,99", "$139,57", "×5,58"]) assert.ok(payout.includes(expected), payout);
    await shot("ticket-buy"); await shot("ticket-preview","#tk-sum");
    await page.locator("#tk-alert").click(); await shot("alert");
    await page.locator("#al-form [data-close]").click();
    await page.locator('#ticket [data-type="limit"]').click(); await shot("ticket-limit");
    await page.locator('#ticket [data-side="sell"]').click();
    await page.locator('#ticket [data-type="market"]').click(); await shot("ticket-sell");
    await page.locator(".tk-book summary").click(); await shot("book",".tk-book");
    await fresh("?contract="+data.condition+"&outcome=1");
    assert.equal(await page.locator('#ticket [data-o].cur').getAttribute("data-o"),"1");
    await page.waitForTimeout(450);
    assert.equal(lastQuote.token,event.contracts[2].outcomes[1].token);
    await shot("linked-ticket","#ticket");
    await fresh("","guest");
    await page.locator('[data-pick="'+event.contracts[0].condition+'"][data-o="0"]').first().click();
    await page.locator(".sheet-open [data-login]").waitFor();
    await shot("guest-ticket");
    console.log("Event references verified");
  } finally { await browser.close(); server.close(); }
}
run().catch(e=>{console.error(e);process.exitCode=1});
