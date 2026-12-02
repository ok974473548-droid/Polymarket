// Exercises ui-lab.js in Chromium against a loopback-only fixture.
const assert = require("node:assert/strict");
const { readFile } = require("node:fs/promises");
const { createServer } = require("node:http");
const { resolve, sep } = require("node:path");
const { chromium } = require("playwright");

const root = resolve(__dirname, "../..");
const markup = `<!doctype html><html lang="ru"><meta charset="utf-8">
<style>
body { margin: 16px; }
main > * { display: block; margin: 16px 0; }
.nb-coach, .nb-tip, .nb-mprev { position: fixed; background: #fff; border: 1px solid; padding: 10px; z-index: 4; }
</style>
<main id="main">
  <button id="palette" data-palette>Поиск</button>
  <input id="editor" aria-label="Поле ввода">
  <button id="repeat" data-repeat>+</button>
  <button id="share">Поделиться</button>
  <button id="tip" data-tip="Подсказка о сумме">Сумма</button>
  <a href="/event/sample" id="market-link">Ссылка на событие</a>
  <a href="/event/sample?contract=second&amp;outcome=1" id="same-market">Другой исход того же события</a>
  <label id="contracts">Исход <select data-combo></select></label>
  <section id="tour-first">Первый блок</section>
  <div style="height:1000px"></div>
  <section id="tour-last">Последний блок</section>
  <div style="height:400px"></div>
</main>
<div id="toasts" aria-live="polite"></div>
<script type="module">
  import { startLab, tour, setDensity, shareCard } from "/static/js/ui-lab.js";
  import { startShell } from "/static/js/ui-shell.js";
  const select = document.querySelector("select");
  select.replaceChildren(...Array.from({ length: 50 }, (_, i) => new Option("Кандидат " + i, "k-" + i)));
  startLab();
  startShell();
  window.beginTour = key => tour(key, [["#tour-first","Сначала"],["#missing","Пропущенный"],["#tour-last","Потом"]]);
  window.setDensity = setDensity;
  window.paletteClicks = 0;
  document.querySelector("#palette").onclick = () => ++paletteClicks;
  window.repeats = [];
  window.ticks = [];
  document.querySelector("#repeat").onclick = event => repeats.push(Number(event.target.dataset.mult || "1"));
  document.addEventListener("nebula:haptic", event => ticks.push(event.detail));
  window.changes = [];
  select.addEventListener("change", () => changes.push(select.value));
  document.querySelector("#share").onclick = () => shareCard({title:"Виртуальный счёт",value:"$123,45",sub:"капитал $150",positive:true});
  select.append(new Option("Последний претендент", "new"));
  document.body.dataset.loaded = "1";
</script>`;

async function main() {
  let eventReads = 0;
  const server = createServer(async (request, response) => {
    const url = new URL(request.url, "http://localhost");
    if (url.pathname === "/api/event") {
      eventReads++;
      const contract = {label:"Да", outcomes:[{price:.44}], change24h:.05};
      return response.writeHead(200, {"Content-Type":"application/json"}).end(JSON.stringify({fetched:Date.now()/1000,data:{title:"Тестовый рынок",volume:1200,contracts:[contract]}}));
    }
    if (!url.pathname.startsWith("/static/")) return response.writeHead(200, {"Content-Type":"text/html"}).end(markup);
    const file = resolve(root, url.pathname.slice(1));
    if (!file.startsWith(root + sep)) return response.writeHead(403).end();
    try { response.writeHead(200, {"Content-Type":"text/javascript"}).end(await readFile(file)); }
    catch { response.end(); }
  });
  await new Promise((ok, fail) => { server.once("error", fail); server.listen(0, "127.0.0.1", ok); });
  const origin = "http://127.0.0.1:" + server.address().port;
  let browser;
  try {
    browser = await chromium.launch({ executablePath: process.env.HOME_CHROMIUM || "/usr/bin/chromium" });
    const context = await browser.newContext({viewport:{width:1040,height:800},reducedMotion:"reduce",acceptDownloads:true,serviceWorkers:"block"});
    await context.route("**/*", route => new URL(route.request().url()).origin === origin ? route.continue() : route.abort());
    const page = await context.newPage();
    page.setDefaultTimeout(6000);
    await page.goto(origin);
    await page.locator('body[data-loaded="1"]').waitFor();
    const combo = page.getByRole("searchbox", {name:"Поиск в списке"});
    const options = page.locator(".combo-list").getByRole("option");
    await combo.focus();
    assert.equal(await options.count(), 40);
    await combo.fill("ПРЕТЕНДЕНТ");
    assert.equal(await options.count(), 1);
    await options.click();
    assert.deepEqual(await page.evaluate(() => changes), ["new"]);
    await combo.fill("нет совпадений");
    await page.getByText("Ничего не нашлось").waitFor();

    await page.locator("#editor").press("/");
    assert.equal(await page.locator("#editor").inputValue(), "/");
    await page.locator("#palette").focus();
    await page.keyboard.press("/");
    assert.equal(await page.evaluate(() => paletteClicks), 1);
    await page.keyboard.press("?");
    const help = page.getByRole("dialog", {name:"Горячие клавиши"});
    await help.waitFor();
    assert.equal(await help.locator(".kbd-list > div").count(), 7);
    await page.keyboard.press("Escape");
    await help.waitFor({state:"detached"});
    for (const [key, path] of Object.entries({ p:"/portfolio", a:"/autopilot", m:"/markets", t:"/traders", h:"/" })) {
      await page.keyboard.press("g");
      await page.keyboard.press(key);
      await page.waitForURL(origin + path);
    }
    await page.keyboard.press("g");
    await page.waitForTimeout(910);
    await page.keyboard.press("m");
    assert.equal(new URL(page.url()).pathname, "/");

    await page.evaluate(() => beginTour("test"));
    const coach = page.getByRole("dialog", {name:"Подсказка"});
    await coach.getByText("Шаг 1 из 3").waitFor();
    assert.equal(await page.evaluate(() => scrollY), 0);
    await coach.getByRole("button", {name:"Дальше"}).click();
    await coach.getByText("Шаг 3 из 3").waitFor();
    assert((await page.evaluate(() => scrollY)) > 500);
    await coach.getByRole("button", {name:"Понятно"}).click();
    assert.equal(await page.evaluate(() => localStorage.getItem("nb:tour:test")), "1");
    await page.evaluate(() => { scrollTo(0, 0); beginTour("skip"); });
    await coach.getByRole("button", {name:"Пропустить"}).click();
    await coach.waitFor({state:"detached"});
    assert.equal(await page.evaluate(() => localStorage.getItem("nb:tour:skip")), "1");
    await page.setViewportSize({width:760,height:800});
    await page.evaluate(() => beginTour("phone"));
    assert.equal(await coach.count(), 0);
    await page.setViewportSize({width:1040,height:800});
    await page.evaluate(() => setDensity("dense"));
    await page.reload();
    await page.locator('html[data-density="dense"]').waitFor();
    await page.evaluate(() => beginTour("test"));
    assert.equal(await coach.count(), 0);

    await page.locator("#tip").hover();
    await page.getByRole("tooltip").filter({hasText:"Подсказка о сумме"}).waitFor();
    await page.locator("#market-link").hover();
    const preview = page.getByRole("tooltip").filter({hasText:"Тестовый рынок"});
    await preview.waitFor();
    assert.match(await preview.innerText(), /44%/);
    await page.locator("#tip").hover();
    await preview.waitFor({state:"hidden"});
    await page.locator("#same-market").hover();
    await preview.waitFor();
    assert.equal(eventReads, 1);
    await page.locator("#tip").hover();
    await page.setViewportSize({width:760,height:800});
    await page.locator("#market-link").hover();
    await page.waitForTimeout(500);
    assert.equal(await preview.isVisible(), false);
    assert.equal(eventReads, 1);
    await page.setViewportSize({width:1040,height:800});

    await page.clock.install();
    await page.locator("#repeat").hover();
    await page.mouse.down();
    await page.clock.runFor(3200);
    await page.mouse.up();
    const values = await page.evaluate(() => repeats);
    assert.deepEqual(values.slice(0, 8), Array(8).fill(1));
    assert.deepEqual(values.slice(8, 20), Array(12).fill(5));
    assert(values.slice(20, -1).length > 0);
    assert(values.slice(20, -1).every(value => value === 25));
    assert.equal(values.at(-1), 1);
    assert.deepEqual(await page.evaluate(() => ticks), [[5], [5], [5], [5]]);
    await page.mouse.down();
    await page.locator("#repeat").dispatchEvent("pointercancel");
    await page.clock.runFor(550);
    assert.equal(await page.evaluate(() => repeats.length), values.length);
    await page.mouse.up();

    const [download] = await Promise.all([
      page.waitForEvent("download", {timeout:20000}),
      page.locator("#share").click(),
    ]);
    assert.equal(download.suggestedFilename(), "nebula-result.png");
    const stream = await download.createReadStream();
    const chunks = [];
    for await (const chunk of stream) chunks.push(chunk);
    const png = Buffer.concat(chunks);
    assert.equal(png.subarray(0, 8).toString("hex"), "89504e470d0a1a0a");
    assert.equal(png.readUInt32BE(16), 1200);
    assert.equal(png.readUInt32BE(20), 630);
    await download.delete();
    await page.getByText("Карточка сохранена", {exact:true}).waitFor();
    console.log("OK: searchable combo, shortcuts and dialog, desktop tour and skip, density persistence, tooltip, cached market preview, repeat/cancel and result export");
  } finally {
    if (browser) await browser.close();
    await new Promise(ok => server.close(ok));
  }
}

main().catch(error => { console.error(error); process.exitCode = 1; });
