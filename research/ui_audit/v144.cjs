const { chromium, devices } = require("playwright");
const B = "http://127.0.0.1:8799", O = process.argv[2];
(async () => { const b = await chromium.launch(); const ctx = await b.newContext({ ...devices["Pixel 7"] }); const p = await ctx.newPage();
 const errs = []; p.on("pageerror", (e) => errs.push(e.message)); p.on("console", (m) => { if (m.type() === "error" && !/Failed to load/.test(m.text())) errs.push(m.text()); });
 await p.goto(B + "/"); await p.evaluate(() => fetch("/api/auth/login", { method: "POST", headers: { "content-type": "application/json" }, body: JSON.stringify({ username: "check", password: "check-12345" }) }));
 const log = (...a) => console.log(...a);
 // П3 market card flip
 await p.goto(B + "/markets"); await p.waitForTimeout(3000);
 const fb = p.locator(".mcard.flip-card .flip-face .flip-btn").first();
 log("market flip buttons:", await p.locator(".mcard.flip-card").count());
 if (await fb.count()) { await fb.scrollIntoViewIfNeeded(); await fb.click(); await p.waitForTimeout(1500); log("market back:", await p.locator(".mcard.flipped .mcb-spread").first().textContent().catch(() => "none")); await p.locator(".mcard.flipped").first().screenshot({ path: O + "/market-back.png" }); }
 // П2, У4 autopilot
 await p.goto(B + "/autopilot"); await p.waitForTimeout(3500);
 const dayBtn = p.locator(".t-day .flip-face .flip-btn");
 log("day flip btn:", await dayBtn.count());
 if (await dayBtn.count()) { await dayBtn.click(); await p.waitForTimeout(600); await p.locator(".t-day").screenshot({ path: O + "/day-back.png" }); }
 const sw = p.locator(".ap-switch").first(); const box = await sw.boundingBox();
 await p.mouse.move(box.x + 20, box.y + 10); await p.mouse.down(); await p.waitForTimeout(700); await p.mouse.up(); await p.waitForTimeout(500);
 log("pause menu open:", await p.locator("dialog[open] .pause-list").count(), "switch still on:", await p.locator("#ap-on").isChecked());
 if (await p.locator("dialog[open] .pause-list").count()) { await p.locator("dialog[open]").screenshot({ path: O + "/pause.png" }); await p.locator('dialog[open] [data-h="1"]').click(); await p.waitForTimeout(2000);
   log("bridge state:", (await p.locator(".apb-state").textContent()).trim()); await p.evaluate(() => fetch("/api/autopilot/enable", { method: "POST", headers: { "content-type": "application/json" }, body: JSON.stringify({ on: true }) })); }
 // П4 team
 await p.goto(B + "/autopilot?tab=team"); await p.waitForTimeout(3500);
 const pf = p.locator(".pl-card.flip-card .pl-flip").first();
 log("player flip:", await pf.count());
 if (await pf.count()) { await pf.click(); await p.waitForTimeout(1500); await p.locator(".pl-card.flipped").first().screenshot({ path: O + "/player-back.png" }); }
 // Р4 journal
 await p.goto(B + "/autopilot?tab=journal"); await p.waitForTimeout(3000);
 const det = p.locator("details.apj[data-w] > summary").first();
 if (await det.count()) { await det.click(); await p.waitForTimeout(1800); log("why:", (await p.locator(".apj-why").first().textContent().catch(() => "none")).slice(0, 120)); }
 // Ш3 settings dialog half
 await p.goto(B + "/autopilot"); await p.waitForTimeout(3000); await p.locator("#ap-settings").click(); await p.waitForTimeout(800);
 log("settings detent:", await p.locator("dialog[open]").getAttribute("data-detent"), "height:", Math.round((await p.locator("dialog[open]").boundingBox()).height));
 log("group sums:", (await p.locator(".apf-nav-sum").first().textContent()).slice(0, 80));
 await p.locator("dialog[open] .modal-head").click({ position: { x: 150, y: 8 } }); await p.waitForTimeout(500);
 log("after tap grab:", await p.locator("dialog[open]").getAttribute("data-detent"), Math.round((await p.locator("dialog[open]").boundingBox()).height));
 await p.keyboard.press("Escape");
 // Ш4 traders filters
 await p.goto(B + "/traders"); await p.waitForTimeout(3000); await p.locator(".filters-dd > button").click(); await p.waitForTimeout(600);
 const fp = await p.locator("#fpanel").boundingBox(); log("filters sheet:", fp && [Math.round(fp.y), Math.round(fp.y + fp.height), 839]); await p.screenshot({ path: O + "/filters.png" });
 // Р5 + У5 event
 await p.goto(B + "/event/presidential-election-winner-2028?tab=trades"); await p.waitForTimeout(4000);
 log("trade groups:", await p.locator("#t-groups button").allTextContents());
 await p.goto(B + "/event/presidential-election-winner-2028"); await p.waitForTimeout(3500);
 const w1 = p.locator('.chart-card .seg a[href*="w=1w"]').first(); const wb = await w1.boundingBox();
 await p.mouse.move(wb.x + 10, wb.y + 10); await p.mouse.down(); await p.waitForTimeout(2500);
 log("ghost line while held:", await p.locator('#plot path[stroke-dasharray]').count()); await p.screenshot({ path: O + "/compare.png" });
 await p.mouse.up(); await p.waitForTimeout(500); log("after lift:", await p.locator('#plot path[stroke-dasharray]').count(), "url:", p.url().replace(B, ""));
 log("errors", errs); await b.close(); })();
