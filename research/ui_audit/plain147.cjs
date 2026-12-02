const { chromium, devices } = require("playwright");
const B = "http://127.0.0.1:8799";
(async () => { const b = await chromium.launch(); const ctx = await b.newContext({ ...devices["Pixel 7"] }); const p = await ctx.newPage();
 const errs = []; p.on("pageerror", (e) => errs.push(e.message));
 await p.goto(B + "/"); await p.evaluate(() => fetch("/api/auth/login", { method: "POST", headers: { "content-type": "application/json" }, body: JSON.stringify({ username: "check", password: "check-12345" }) }));
 await p.evaluate(() => localStorage.setItem("nb:lock", "off"));
 await p.goto(B + "/event/presidential-election-winner-2028"); await p.waitForTimeout(3000);
 await p.locator(".out-btns .buy").first().click(); await p.waitForTimeout(900);
 for (const amt of ["10", "150"]) {
   await p.locator(".ticket.sheet-open .tk-amount input").first().fill(amt); await p.waitForTimeout(800);
   console.log("$" + amt, "slide:", await p.locator(".ticket .slide-go").count(), "hold-up:", await p.locator(".ticket .hu-btn, .ticket .hu-hint").count(), "button visible:", await p.locator("#tk-go").isVisible());
 }
 const posts = []; p.on("request", (r) => { if (r.method() === "POST" && /order/.test(r.url())) posts.push(r.url()); });
 await p.evaluate(() => { const b = document.querySelector("#tk-go"); b.click(); b.click(); b.click(); }); await p.waitForTimeout(2500);
 console.log("one tap → orders sent:", posts.length, posts.map((u) => u.replace(B, "")));
 console.log("sideways overflow in sheet:", await p.evaluate(() => { const t = document.querySelector(".ticket"); return t ? t.scrollWidth - t.clientWidth : "closed"; }));
 await p.screenshot({ path: "v144/plain-ticket.png" });
 console.log("errors", errs); await b.close(); })();
