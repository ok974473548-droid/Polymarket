// API failure / slow / empty per route; reports what the page shows after load.
const { chromium } = require("playwright");
const B = "http://127.0.0.1:8799";
const ROUTES = process.env.ROUTES ? process.env.ROUTES.split(",") : ["/", "/markets", "/event/presidential-election-winner-2028", "/tags", "/watchlist", "/traders", "/traders/0x56687bf447db6ffa42ffe2204a05edaa20f55839", "/copy-trading", "/portfolio", "/autopilot?tab=overview", "/autopilot?tab=team", "/search?q=bitcoin"];
const MODES = (process.env.MODES || "error,slow,empty").split(",");
(async () => {
  const b = await chromium.launch();
  for (const mode of MODES) {
    const ctx = await b.newContext({ viewport: { width: 390, height: 844 }, isMobile: true, hasTouch: true });
    const p = await ctx.newPage();
    await p.goto(B + "/"); await p.evaluate(() => fetch("/api/auth/login", { method: "POST", headers: { "content-type": "application/json" }, body: JSON.stringify({ username: "check", password: "check-12345" }) }));
    const errs = []; p.on("pageerror", (e) => errs.push(e.message.slice(0, 120)));
    await p.route(/\/api\/(?!auth|me\b|stream|live|routes|rum|push|accounts\/summary$)/, async (route) => {
      const u = route.request().url();
      if (route.request().method() !== "GET") return route.continue();
      if (mode === "error") return route.fulfill({ status: 500, contentType: "application/json", body: JSON.stringify({ error: "Тестовая ошибка сервера" }) });
      if (mode === "slow") { await new Promise((r) => setTimeout(r, 6000)); return route.continue().catch(() => {}); }
      if (mode === "empty") {
        const r = await route.fetch().catch(() => null); if (!r) return route.abort().catch(() => {}); let j; try { j = await r.json(); } catch { return route.fulfill({ response: r }); }
        const strip = (o) => { if (Array.isArray(o)) return []; if (o && typeof o === "object") { for (const k of Object.keys(o)) if (Array.isArray(o[k])) o[k] = []; } return o; };
        return route.fulfill({ status: 200, contentType: "application/json", body: JSON.stringify(strip(j)) });
      }
    });
    for (const r of ROUTES) {
      errs.length = 0;
      await p.goto(B + r, { waitUntil: "domcontentloaded" });
      await p.waitForTimeout(mode === "slow" ? 2500 : 4000);
      const s = await p.evaluate(() => { const m = document.querySelector("#main"); const t = (m?.innerText || "").replace(/\s+/g, " ").trim();
        return { busy: !!document.querySelector("#main[aria-busy]"), sk: document.querySelectorAll("#main .sk-line,#main .sk-block,#main .skeleton").length, err: document.querySelectorAll("#main .error-box,#main .err,#main [role=alert]").length, retry: !!document.querySelector("#main [data-retry], #main .retry"), empty: document.querySelectorAll("#main .empty, #main .nb-empty, #main .empty-state").length, len: t.length, text: t.slice(0, 140) }; });
      await p.screenshot({ path: `states/${mode}${r.replace(/[^\w]+/g, "_")}.png` });
      console.log(mode, r, JSON.stringify(s), errs.length ? "JS:" + errs.join(" | ") : "");
    }
    await ctx.close();
  }
  await b.close();
})();
