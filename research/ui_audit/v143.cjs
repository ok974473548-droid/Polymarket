const { chromium, devices } = require("playwright");
const B = "http://127.0.0.1:8799";
(async () => { const b = await chromium.launch(); const ctx = await b.newContext({ ...devices["Pixel 7"] }); const p = await ctx.newPage();
 const errs = []; p.on("pageerror", (e) => errs.push(e.message));
 await p.goto(B + "/"); await p.evaluate(() => fetch("/api/auth/login", { method: "POST", headers: { "content-type": "application/json" }, body: JSON.stringify({ username: "check", password: "check-12345" }) }));
 await p.goto(B + "/settings"); await p.waitForTimeout(2500); await p.screenshot({ path: "v143/settings.png", fullPage: true });
 await p.goto(B + "/"); await p.waitForTimeout(3000); console.log("home my-card:", await p.locator(".nebula-my-card").count());
 // event: open the ticket from the first outcome's buy button
 await p.goto(B + "/event/presidential-election-winner-2028"); await p.waitForTimeout(3500);
 const tabsBefore = p.url();
 // horizontal swipe across the chart
 const plot = await p.locator("#plot").boundingBox();
 if (plot) { const y = plot.y + plot.height / 2; const cdp = await ctx.newCDPSession(p);
   await cdp.send("Input.dispatchTouchEvent", { type: "touchStart", touchPoints: [{ x: plot.x + plot.width * 0.8, y }] });
   for (let i = 1; i <= 10; i++) { await cdp.send("Input.dispatchTouchEvent", { type: "touchMove", touchPoints: [{ x: plot.x + plot.width * (0.8 - i * 0.06), y }] }); await p.waitForTimeout(16); }
   await cdp.send("Input.dispatchTouchEvent", { type: "touchEnd", touchPoints: [] }); await p.waitForTimeout(900); }
 console.log("swipe on chart kept the page:", p.url() === tabsBefore, await p.evaluate(() => getComputedStyle(document.querySelector("[data-swipe-pane]") || document.body).transform));
 const buy = p.locator(".out-btns .buy, .outcome .buy, button.buy").filter({ visible: true }).first();
 await buy.click(); await p.waitForTimeout(1200);
 const go = await p.evaluate(() => { const g = document.querySelector(".ticket.sheet-open > .tk-go, .ticket.sheet-open > .slide-go"); if (!g) return null; const r = g.getBoundingClientRect(); return [Math.round(r.top), Math.round(r.bottom), innerHeight]; });
 console.log("buy button in sheet (top,bottom,vh):", go);
 await p.screenshot({ path: "v143/ticket.png" });
 await p.goto(B + "/autopilot"); await p.waitForTimeout(3500);
 console.log("autopilot soon rows:", await p.locator("text=Сегодня решится").count(), "curve marks:", await p.locator(".apo-curve .cm, .apo-mark, .curve-mark, [data-mark]").count());
 await p.screenshot({ path: "v143/autopilot.png" });
 console.log("errors", errs); await b.close(); })();
