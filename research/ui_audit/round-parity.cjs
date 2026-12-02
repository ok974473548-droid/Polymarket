// Real mobile event page with deterministic local responses and controllable SSE events.
const { createServer } = require("node:http");
const { readFile, mkdir, writeFile } = require("node:fs/promises");
const { extname, join, resolve, sep } = require("node:path");
const { chromium, devices } = require("playwright");
const assert = require("node:assert/strict");

const root = resolve(__dirname, "../..");
const out = join(root, "android/docs/parity/livechart");
const fixture = async name => JSON.parse(await readFile(join(root, "android/app/src/test/resources/fixtures", name + ".json")));
async function run() {
  const [event, round] = await Promise.all([fixture("round_event"), fixture("round")]);
  const server = createServer(async (req, res) => {
    const path = new URL(req.url, "http://localhost").pathname;
    const file = resolve(root, path.startsWith("/static/") ? path.slice(1) : "static/index.html");
    if (!file.startsWith(root + sep)) return res.writeHead(403).end();
    try {
      const body = await readFile(file);
      const type = {".html":"text/html", ".js":"text/javascript", ".css":"text/css", ".svg":"image/svg+xml", ".woff2":"font/woff2"}[extname(file)];
      res.writeHead(200, {"Content-Type":type || "application/octet-stream"});
      res.end(extname(file) === ".html" ? body.toString().replaceAll("{{VERSION}}", "fixture") : body);
    } catch { res.writeHead(404).end(); }
  });
  await mkdir(out, {recursive:true});
  await new Promise(ok => server.listen(0, "127.0.0.1", ok));
  const origin = "http://127.0.0.1:" + server.address().port;
  const browser = await chromium.launch({executablePath:process.env.EVENT_CHROMIUM});
  try {
    const ctx = await browser.newContext({...devices["Pixel 7"], timezoneId:"UTC", serviceWorkers:"block"});
    await ctx.addInitScript(() => {
      window.EventSource = class extends EventTarget {
        constructor(url) { super(); this.url = url; window.testSources ??= []; window.testSources.push(this); }
        close() { this.closed = true; }
      };
    });
    let data, mode;
    const page = await ctx.newPage();
    page.setDefaultTimeout(7500);
    await ctx.route("**/*", async route => {
      const url = new URL(route.request().url());
      if (url.origin !== origin) return route.abort();
      if (!url.pathname.startsWith("/api/")) return route.continue();
      const send = (json, status = 200) => route.fulfill({json,status}).catch(()=>{});
      switch (url.pathname) {
        case "/api/session": return send({user:{id:1,username:"Orion"},account:null});
        case "/api/event": return send({fetched:round.now,data:event});
        case "/api/crypto-round":
          if (mode === "loading") await new Promise(ok=>setTimeout(ok,2500));
          return mode === "error" ? send({error:"Сервис временно недоступен"},503) : send(data);
        case "/api/news": return send({data:{items:[]}});
        case "/api/notifications": return send({unread:0,rows:[]});
        default: return send([]);
      }
    });
    const enter = async (state, patch = {}) => {
      mode = state;
      data = {...round, ...patch};
      await page.clock.setFixedTime(new Date(data.now * 1000));
      await page.goto(origin + "/event/" + event.slug, {waitUntil:"domcontentloaded"});
      await page.locator(state === "loading" ? "#lv-host .sk-block" : state === "error" ? ".ev-head" : "#lv-host canvas").waitFor();
    };
    await enter("loading");
    await enter("error"); await page.waitForFunction(()=>document.querySelector("#lv-host")?.innerHTML === "");
    await enter("empty",{target:null, points:[]});
    assert.equal((await page.locator(".lv-target").textContent()).trim(),"—");
    await enter("line");
    await page.locator(".rc-canvas").scrollIntoViewIfNeeded();
    const current = await page.locator(".lv-now").getAttribute("aria-label") || await page.locator(".lv-now .roll").getAttribute("aria-label");
    await page.locator('[data-mode="candles"]').click();
    const plot = page.locator(".rc-canvas");
    await plot.scrollIntoViewIfNeeded();
    await page.waitForTimeout(180);
    const rect = await plot.boundingBox();
    await page.mouse.move(rect.x+(rect.width-80)*.46,rect.y+140);
    await page.locator(".rc-ohlc:not([hidden])").waitFor();
    const hover = await page.locator(".rc-ohlc").innerText();
    await page.mouse.move(0,0);
    await page.locator('[data-mode="line"]').click();
    assert.ok(await page.locator('[data-mode="line"]').evaluate(e=>e.classList.contains("cur")));
    const emit = async (kind, msg) => page.evaluate(([kind,msg]) => {
      const source = window.testSources.findLast(s=>!s.closed && s.url.includes("crypto="));
      if (!source) throw Error("Missing round SSE");
      source.dispatchEvent(new MessageEvent(kind,{data:JSON.stringify(msg)}));
    },[kind,msg]);
    await emit("crypto",{t:Math.floor(round.now),v:59783.25});
    await emit("trade",{o:"up",u:25});
    await page.locator(".rc-trades > *").first().waitFor();
    const url = await page.evaluate(()=>window.testSources.findLast(s=>!s.closed && s.url.includes("crypto=")).url);
    assert.equal(new URL(url,origin).searchParams.get("round"),event.slug);
    await enter("finished",{finished:true, now:round.end+1,live:round.next});
    assert.equal(await page.locator(".lv-golive").getAttribute("href"),"/event/"+round.next);
    await page.locator('[data-mode="candles"]').click();
    await enter("long",{end:round.start+14400});
    assert.equal(await page.locator(".lv-timer .t-h").count(),1);
    await writeFile(join(out,"web-actions.json"),JSON.stringify({current,hover,stream:url,live:round.next,latest:59783.25},null,2)+"\n");
  } finally { await browser.close(); server.close(); }
}
run().catch(e=>{console.error(e);process.exitCode=1;});
