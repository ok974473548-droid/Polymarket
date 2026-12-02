const { chromium } = require("playwright");
(async () => { const b = await chromium.launch(); const ctx = await b.newContext({ viewport: { width: 1440, height: 900 }, reducedMotion: "reduce" }); const p = await ctx.newPage();
 await p.goto("http://127.0.0.1:8799/"); await p.evaluate(() => fetch("/api/auth/login", { method: "POST", headers: { "content-type": "application/json" }, body: JSON.stringify({ username: "check", password: "check-12345" }) }));
 for (const r of ["/", "/markets", "/traders", "/portfolio", "/autopilot", "/event/presidential-election-winner-2028"]) {
  await p.goto("http://127.0.0.1:8799" + r); await p.waitForTimeout(300);
  const a = await p.evaluate(() => document.getAnimations().filter((x) => { const t = x.effect?.getTiming?.(); return t && (t.iterations === Infinity || t.duration > 120); }).map((x) => { const el = x.effect.target; return (x.animationName || x.transitionProperty || "js") + "@" + (el ? (el.id || String(el.className?.baseVal ?? el.className).split(" ")[0] || el.tagName) : "?") + ":" + x.effect.getTiming().duration + (x.effect.getTiming().iterations === Infinity ? "∞" : ""); }));
  console.log(r, [...new Set(a)].slice(0, 12));
 }
 await b.close(); })();
