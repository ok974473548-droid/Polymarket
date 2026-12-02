// Verify that nine inventory entries have no applicable control in the current web UI.
const assert = require("node:assert/strict");
const { readFile, readdir } = require("node:fs/promises");
const { extname, join, resolve } = require("node:path");

const root = resolve(__dirname, "../..");
const origin = "http://127.0.0.1:19982";
const switches = 'input[type="checkbox"], [role="checkbox"], [role="switch"]';
const legacyMoney = ".slide-go, .hu-hint, .hu-card, [data-slide]";
const fixture = async name => JSON.parse(await readFile(join(root, "android/app/src/test/resources/fixtures", name + ".json")));

async function sourceCheck() {
  const files = await readdir(join(root, "static"), { recursive: true });
  const source = new Map(await Promise.all(files.filter(file => /\.(js|mjs|html)$/.test(file)).map(async file =>
    [file, await readFile(join(root, "static", file), "utf8")]
  )));
  const linesWith = pattern => [...source].flatMap(([name, text]) => text.split("\n")
    .filter(line => pattern.test(line)).map(line => [name, line.trim()]));
  const exportedFunctions = {
    holdUpConfirm: ["js/nav/money.js", "js/pages/event.js", "js/pages/portfolio.js", "js/ui-nav.js", "js/ui-nav.js"],
    slideConfirm: ["js/cards.js", "js/nav/money.js", "js/pages/event.js", "js/ui-nav.js", "js/ui-nav.js"],
  };
  for (const [name, expected] of Object.entries(exportedFunctions)) {
    // Enumerate every reference, including imported aliases and property references, before classifying the lines.
    const references = linesWith(new RegExp(`\\b${name}\\b`))
      .filter(([, line]) => !line.startsWith("//") && !line.startsWith("/**"));
    assert.deepEqual(references.map(([file]) => file).sort(), expected.sort());
    for (const [, line] of references) {
      assert.match(line, new RegExp(`^export function ${name}\\(|^(?:import|export) \\{[^}]+\\} from "[^"]+";$`));
      assert.equal([...line.matchAll(new RegExp(`\\b${name}\\b`, "g"))].length, 1);
    }
  }
  assert.deepEqual(linesWith(/\bdata-passkeys\b|\.dataset\.passkeys\b/), [
    ["js/layout.js", 'if (e.target.closest("[data-passkeys]")) return passkeysDialog();'],
  ]);
  assert.deepEqual(linesWith(/\bpasskeysDialog\b/).map(([name]) => name).sort(),
    ["js/layout.js", "js/layout.js", "js/passkey.js"]);
  assert.deepEqual(linesWith(/Добавить ключ этого устройства/).map(([name]) => name), ["js/passkey.js"]);
  assert.deepEqual(linesWith(/modal\("Ключи доступа"/).map(([name]) => name), ["js/passkey.js"]);

  const editor = source.get("js/pages/autopilot-settings-dialog.js");
  assert.match(editor, /import \{[^}]*\bhint\b[^}]*\} from "\.\.\/core\.js"/s);
  assert.match(editor, /for \(const \[key, hint\] of Object\.entries\(MONEY_HINTS\)\) \{\s+const node = [^\n]*data-money[^\n]*\n\s+node\.textContent = Number\.isFinite\(draft\[key\]\) \? hint\(draft\[key\], d\) : '';/);
  assert.deepEqual([...editor.matchAll(/\bhint\s*\(([^)]*)\)/g)].map(match => match[1]), ["draft[key], d"]);

  const profile = source.get("js/pages/trader.js");
  assert.deepEqual(profile.split("\n").filter(line => /\btradesTable\s*\(/.test(line)).map(line => line.trim()), [
    "export function tradesTable(rows, { withTrader = false, showTags = false, compactView = false, positionByToken = new Map() } = {}) {",
    'patchHTML($("#tr-table"), rows.length ? tradesTable(rows, { compactView: true, positionByToken }) : empty);',
    'patchHTML($("#tr-table"), rows.length ? tradesTable(rows, { compactView: true, positionByToken }) : empty);',
  ]);

  const shell = source.get("js/ui-shell.js"), reveal = source.get("js/nav/reveal.js");
  const toggledClasses = text => [...text.matchAll(/\.classList\.toggle\("([^"]+)"/g)].map(match => match[1]);
  assert.deepEqual(toggledClasses(shell), ["below", "on", "cap-on"]);
  assert.deepEqual(toggledClasses(reveal), ["clamped", "on", "flipped"]);
  assert.deepEqual([...reveal.matchAll(/\.toggleAttribute\("([^"]+)"/g)].map(match => match[1]), ["inert", "inert"]);
  assert.match(reveal, /addEventListener\("toggle", \(e\) => \{\s+const d = e\.target;\s+if \(!\(d instanceof HTMLDetailsElement\)\) return;/);
  for (const module of [shell, reveal]) {
    assert.doesNotMatch(module, /role\s*=\s*["'](?:switch|checkbox)["']|type\s*=\s*["']checkbox["']|createElement\(["']input["']\)|setAttribute\(["'](?:role|type)["'],\s*["'](?:switch|checkbox)["']/);
  }
}

async function run() {
  await sourceCheck();
  if (process.argv.includes("--source-only")) {
    console.log("PASS: nine entries classified by source references.");
    return;
  }
  const { chromium, devices } = require("playwright");
  const [trader, positions, profile, eventData, accounts, state, summary, quote, book] = await Promise.all([
    "trader", "trader_positions", "trader_parity", "event", "accounts", "ap_parity_state",
    "ap_parity_summary", "quote", "book",
  ].map(fixture));
  const event = {...eventData, slug:"audit-event", count:1, closed:false, live:false,
    contracts:[{...eventData.contracts[0], closed:false, accepting:true}]};
  const user = {id:1, username:"Проверка"};
  const fixtureKey = [{id:"audit-device", name:"Тестовое устройство", created:1796210050}];
  const mime = {".js":"text/javascript", ".css":"text/css", ".html":"text/html", ".svg":"image/svg+xml", ".woff2":"font/woff2"};
  const browser = await chromium.launch({executablePath:process.env.PARITY_CHROMIUM || "/usr/bin/chromium"});
  try {
    for (const device of ["Desktop Chrome", "Pixel 7"]) {
      const mobile = device === "Pixel 7";
      const ctx = await browser.newContext({...devices[device], timezoneId:"UTC", serviceWorkers:"block"});
      const page = await ctx.newPage();
      page.setDefaultTimeout(8500);
      let refreshingTrades = false;
      const reads = [], attemptedWrites = [];
      await ctx.addInitScript(() => {
        window.EventSource = class extends EventTarget { close() {} };
        localStorage.setItem("nb:lock", "off");
      });
      await ctx.route("**/*", async wire => {
        const req = wire.request(), url = new URL(req.url()), path = url.pathname, params = url.searchParams;
        if (url.origin !== origin || path === "/img") return wire.abort();
        if (path === "/sw.js") return wire.fulfill({status:404});
        if (!path.startsWith("/api/")) {
          const file = path.startsWith("/static/") ? path.slice(1) : "static/index.html";
          try {
            const raw = await readFile(join(root, file));
            const body = file === "static/index.html" ? raw.toString().replaceAll("{{VERSION}}", "audit-fixtures") : raw;
            return wire.fulfill({body, contentType:mime[extname(file)] || "application/octet-stream"});
          } catch (error) {
            if (error.code === "ENOENT") return wire.fulfill({status:404});
            throw error;
          }
        }
        const send = data => wire.fulfill({json:data}).catch(()=>{});
        const wrap = data => ({data, fetched:1796210050});
        if (req.method() !== "GET") {
          if (path === "/api/quote") return send(quote);
          attemptedWrites.push(path);
          return wire.fulfill({status:400, json:{error:"Fixture is read-only"}});
        }
        reads.push([path,url.search]);
        switch (path) {
          case "/api/session": return send({user, account:accounts.accounts[0]});
          case "/api/account": return send(accounts.accounts[0]);
          case "/api/passkeys": return send(fixtureKey);
          case "/api/notifications": return send({rows:[], unread:0});
          case "/api/home": return send({featured:wrap([]),volume:wrap({})});
          case "/api/markets": return send(wrap([event]));
          case "/api/accounts/summary": return send(accounts);
          case "/api/autopilot": return send(state);
          case "/api/autopilot/summary": return send(summary);
          case "/api/event": return send(wrap(event));
          case "/api/book": return send(book);
          case "/api/event-trades": return send(wrap({rows:profile.trades, next:null}));
          case "/api/trader": return send(trader);
          case "/api/trader/positions": return send(wrap({rows:params.get("status") === "CLOSED" ? profile.closed : positions, next:null}));
          case "/api/trader/trades": {
            const cursor = params.get("cursor");
            const row = cursor ? profile.trades[1] : profile.trades[0];
            const refreshed = refreshingTrades && !params.has("cursor");
            return send(wrap({rows:[refreshed ? {...row,title:"Сделка обновлена"} : row], next:cursor ? null : "next-audit"}));
          }
          default: return send([]);
        }
      });
      const visit = path => page.goto(origin + path, {waitUntil:"domcontentloaded"});

      await visit("/");
      if (mobile) await page.locator("#mobile [data-mobile-menu]").tap();
      else await page.getByRole("button", {name:"Меню аккаунта"}).click();
      const menu = mobile ? page.getByRole("dialog", {name:"Меню"}) : page.locator("#top-account-links");
      const settings = menu.getByRole("link", {name:"Настройки"});
      await settings.waitFor();
      assert.equal(await menu.locator("[data-passkeys]").count(), 0);
      assert.equal(await menu.getByText("Ключи доступа", {exact:true}).count(), 0);
      if (mobile) await settings.tap(); else await settings.click();
      const passkeys = page.locator("#pk-box");
      await passkeys.getByText(fixtureKey[0].name, {exact:true}).waitFor();
      await passkeys.getByRole("button", {name:"Добавить ещё одно устройство"}).waitFor();
      assert.equal(await page.locator("[data-passkeys]").count(), 0);
      assert.equal(await page.getByRole("dialog", {name:"Ключи доступа"}).count(), 0);
      assert.equal(await page.getByRole("button", {name:"Добавить ключ этого устройства"}).count(), 0);

      await visit("/autopilot?tab=settings");
      await page.locator("#ap-settings-page").click();
      const editor = page.getByRole("dialog", {name:"Настройки автопилота"});
      const money = editor.locator('[data-money="copy_pct"]');
      await money.waitFor();
      const initial = await money.textContent();
      assert.match(initial, /^Сейчас одна копия — /);
      const copyPercent = editor.locator('input[name="copy_pct"]');
      await copyPercent.fill("17");
      await page.waitForFunction(previous => document.querySelector('[data-money="copy_pct"]').textContent !== previous, initial);
      assert.equal(await editor.locator(".qh, [data-q]").count(), 0);

      await visit(`/traders/${trader.wallet}?tab=trades`);
      const table = page.locator("#tr-table");
      const compact = table.locator(".tp-trades > .tpt");
      const noMinibars = async count => {
        assert.equal(await compact.count(), count);
        assert.equal(await table.locator(".trades-table, .mb").count(), 0);
      };
      await compact.first().waitFor();
      await noMinibars(1);
      await page.locator("#tr-more").click();
      await compact.nth(1).waitFor();
      await noMinibars(2);
      assert.ok(reads.some(([path,query])=>path === "/api/trader/trades" && new URLSearchParams(query).get("cursor") === "next-audit"));
      refreshingTrades = true;
      await page.evaluate(async () => {
        const { pageScope } = await import("/static/js/core.js");
        const scope = pageScope(document.querySelector("#main"));
        if (!scope.refreshable) throw Error("Profile refresh is unavailable");
        await scope.update();
      });
      await table.getByText("Сделка обновлена", {exact:true}).waitFor();
      await noMinibars(2);

      await page.evaluate(() => scrollTo({top:480,behavior:"instant"}));
      const capsule = page.locator(".nb-compact-head.on");
      await capsule.waitFor({state:"attached"});
      assert.equal(await page.locator("html.cap-on").count(), 1);
      assert.equal(await capsule.locator(switches).count(), 0);
      await page.evaluate(() => scrollTo({top:0,behavior:"instant"}));
      await page.locator("html.cap-on").waitFor({state:"detached"});

      const details = page.locator(".crumb-sib");
      await details.locator("summary").click();
      await page.locator(".crumb-sib[open]").waitFor();
      await page.waitForFunction(() => !!history.state?.nebulaLayer);
      assert.equal(await details.locator(switches).count(), 0);
      await page.goBack();
      await page.locator(".crumb-sib:not([open])").waitFor();
      assert.equal(new URL(page.url()).searchParams.get("tab"), "trades");

      await visit("/event/audit-event?tab=trades");
      await page.locator("#t-table .trades-table .mb").first().waitFor({state:"attached"});
      assert.equal(await page.locator("#t-table .trades-table .mb").count(), 3 * profile.trades.length);
      await visit("/event/audit-event");
      const pick = page.locator(`[data-pick="${event.contracts[0].condition}"][data-o="0"]`).first();
      await pick.click();
      const buy = page.locator("#tk-go").first();
      await buy.waitFor();
      assert.equal(await buy.evaluate(button => button instanceof HTMLButtonElement && button._holdUp == null), true);
      assert.equal(await page.locator(legacyMoney).count(), 0);

      if (mobile) {
        await visit("/portfolio");
        await page.locator("main [data-withdraw]").first().tap();
        const withdraw = page.getByRole("dialog", {name:"Вывести с виртуального счёта"});
        await withdraw.locator("button[data-hold]").waitFor();
        assert.equal(await withdraw.locator(legacyMoney).count(), 0);
      }
      assert.deepEqual(attemptedWrites, []);
      const tested = "passkey menu, live money hint, compact trade load/next/refresh, capsule, details, active event table and ticket";
      console.log(`PASS ${device}: ${tested}${mobile ? ", hold to withdraw" : ""}.`);
      await ctx.close();
    }
  } finally {
    await browser.close();
  }
}

run().catch(error => { console.error(error); process.exitCode = 1; });
