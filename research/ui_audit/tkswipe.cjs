const { chromium, devices } = require("playwright");
const B = "http://127.0.0.1:8799";
(async () => { const b = await chromium.launch(); const ctx = await b.newContext({ ...devices["Pixel 7"] }); const p = await ctx.newPage();
 await p.goto(B + "/"); await p.evaluate(() => fetch("/api/auth/login", { method: "POST", headers: { "content-type": "application/json" }, body: JSON.stringify({ username: "check", password: "check-12345" }) }));
 const cdp = await ctx.newCDPSession(p);
 const drag = async (x, y0, dy) => { await cdp.send("Input.dispatchTouchEvent", { type: "touchStart", touchPoints: [{ x, y: y0 }] });
   for (let i = 1; i <= 12; i++) { await cdp.send("Input.dispatchTouchEvent", { type: "touchMove", touchPoints: [{ x, y: y0 + dy * i / 12 }] }); await p.waitForTimeout(16); }
   await cdp.send("Input.dispatchTouchEvent", { type: "touchEnd", touchPoints: [] }); await p.waitForTimeout(700); };
 for (const [name, sel, off] of [["grab", null, 14], ["label", ".tk-label", 5], ["select", ".tk-head select, .tk-head .combo, .tk-head input", 10], ["sides", ".tk-sides", 10], ["outs", ".tk-outs", 10], ["chips", ".tk-quick", 10]]) {
   await p.goto(B + "/event/presidential-election-winner-2028"); await p.waitForTimeout(3000);
   await p.locator(".out-btns .buy").first().click(); await p.waitForTimeout(900);
   const box = await p.locator(".ticket.sheet-open").boundingBox();
   let y = box.y + off;
   if (sel) { const r = await p.locator(".ticket.sheet-open").locator(sel).first().boundingBox(); y = r.y + off; }
   await drag(box.x + box.width / 2, y, 300);
   console.log(name, "start y", Math.round(y), "→ still open:", await p.locator(".ticket.sheet-open").count());
 }
 await b.close(); })();
