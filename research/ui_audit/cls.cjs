const { chromium } = require("playwright");
const B = "http://127.0.0.1:8799";
const ROUTES = (process.env.ROUTES || "/,/markets,/event/presidential-election-winner-2028,/tags,/watchlist,/traders,/portfolio,/autopilot?tab=overview,/copy-trading,/search?q=bitcoin").split(",");
const VIEWS = { phone: { viewport: { width: 390, height: 844 }, isMobile: true, hasTouch: true }, tablet: { viewport: { width: 820, height: 1180 }, isMobile: true, hasTouch: true }, desk: { viewport: { width: 1440, height: 900 } } };
(async () => {
  const b = await chromium.launch();
  for (const v of (process.env.VIEWS || "desk,phone").split(",")) {
    const ctx = await b.newContext(VIEWS[v]);
    await ctx.addInitScript(() => { window.__cls = 0; window.__s = []; new PerformanceObserver((l) => l.getEntries().forEach((e) => { if (!e.hadRecentInput) { window.__cls += e.value; if (e.value > 0.01) window.__s.push([Math.round(e.startTime), +e.value.toFixed(3), (e.sources || []).slice(0, 3).map((s) => s.node ? (s.node.id || String(s.node.className).slice(0, 30) || s.node.nodeName) : "?").join("|")]); } })).observe({ type: "layout-shift", buffered: true }); });
    const p = await ctx.newPage();
    await p.goto(B + "/"); await p.evaluate(() => fetch("/api/auth/login", { method: "POST", headers: { "content-type": "application/json" }, body: JSON.stringify({ username: "check", password: "check-12345" }) }));
    for (const r of ROUTES) { await p.goto(B + r); await p.waitForTimeout(4500); const x = await p.evaluate(() => [+window.__cls.toFixed(3), window.__s.slice(0, 5)]); console.log(v, r, x[0], JSON.stringify(x[1])); }
    await ctx.close();
  }
  await b.close();
})();
