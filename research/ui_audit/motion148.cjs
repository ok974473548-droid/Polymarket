const { chromium, devices } = require("playwright");
const B = "http://127.0.0.1:8799";
(async () => { const b = await chromium.launch();
 for (const rm of ["no-preference", "reduce"]) {
 const ctx = await b.newContext({ ...devices["Pixel 7"], reducedMotion: rm }); const p = await ctx.newPage();
 const errs = []; p.on("pageerror", (e) => errs.push(e.message));
 await p.goto(B + "/"); await p.evaluate(() => fetch("/api/auth/login", { method: "POST", headers: { "content-type": "application/json" }, body: JSON.stringify({ username: "check", password: "check-12345" }) }));
 await p.evaluate(() => localStorage.setItem("nb:lock", "off"));
 await p.goto(B + "/"); await p.waitForTimeout(2500);
 console.log("==", rm, "tokens", await p.evaluate(() => ["--dur-1","--dur-2","--dur-3","--ease-spring"].map((k) => getComputedStyle(document.documentElement).getPropertyValue(k).trim()).join(" ")));
 // page enter + stagger
 await p.locator('a[href="/markets"]:visible').first().click(); await p.waitForTimeout(120);
 console.log("page-enter:", await p.evaluate(() => { const m = document.querySelector("#main"); const g = m.querySelector(".mgrid > *"); return { cls: m.className, anims: document.getAnimations().map((a) => a.animationName).filter(Boolean).slice(0, 12), cardAnim: g ? getComputedStyle(g).animationName + " " + getComputedStyle(g).animationDelay : "no grid" }; }));
 await p.waitForTimeout(1500);
 // press scale
 const btn = p.locator(".mc-btn:visible, .btn:visible").first(); const bb = await btn.boundingBox();
 if (bb) { await p.mouse.move(bb.x + bb.width / 2, bb.y + bb.height / 2); await p.mouse.down(); await p.waitForTimeout(150);
   console.log("pressed transform:", await btn.evaluate((e) => getComputedStyle(e).transform)); await p.mouse.up(); await p.waitForTimeout(400); }
 // ticket open/close
 await p.goto(B + "/event/presidential-election-winner-2028"); await p.waitForTimeout(3000);
 await p.locator(".out-btns .buy").first().click(); await p.waitForTimeout(700);
 console.log("ticket open:", await p.locator(".ticket.sheet-open").count());
 await p.evaluate(() => document.querySelector(".sheet-backdrop")?.click()); await p.waitForTimeout(60);
 console.log("closing anim:", await p.evaluate(() => ({ closing: !!document.querySelector(".ticket.sheet-closing"), anims: document.getAnimations().map((a) => a.animationName).filter(Boolean) })));
 await p.waitForTimeout(600);
 console.log("after close open?", await p.locator(".ticket.sheet-open").count(), "url", p.url().replace(B, ""));
 // dialog close
 await p.goto(B + "/autopilot"); await p.waitForTimeout(3000);
 const opened = await p.evaluate(async () => { const m = await import("/static/js/core.js"); window.__d = m.modal("Проверка", "<p>Текст</p>"); return !!window.__d?.open; });
 await p.waitForTimeout(500);
 await p.evaluate(() => window.__d.close()); await p.waitForTimeout(120);
 console.log("dialog opened", opened, "closing:", await p.evaluate(() => ({ cls: window.__d.className, open: window.__d.open, anims: document.getAnimations().map((a) => a.animationName).filter(Boolean) })));
 await p.waitForTimeout(600); console.log("dialog open after:", await p.evaluate(() => [window.__d.open, window.__d.isConnected]));
 // progress bar
 console.log("topbar:", await p.evaluate(() => { const t = document.querySelector(".nb-topbar"); return t ? getComputedStyle(t).transform + " w=" + t.getBoundingClientRect().width : "none"; }));
 console.log("errors", errs); await ctx.close(); }
 await b.close(); })();
