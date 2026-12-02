const { chromium, devices } = require("playwright");
const B = "http://127.0.0.1:8799";
(async () => { const b = await chromium.launch(); const ctx = await b.newContext({ ...devices["Pixel 7"] }); const p = await ctx.newPage();
 const errs = []; p.on("pageerror", (e) => errs.push(e.message));
 await p.goto(B + "/"); await p.evaluate(() => fetch("/api/auth/login", { method: "POST", headers: { "content-type": "application/json" }, body: JSON.stringify({ username: "check", password: "check-12345" }) }));
 const path = () => p.url().replace(B, "");
 const back = async () => { await p.goBack({ waitUntil: "commit" }).catch(() => {}); await p.waitForTimeout(700); };
 const nav = async (u) => { await p.evaluate((u) => { const a = document.createElement("a"); a.href = u; document.body.append(a); a.click(); a.remove(); }, u); await p.waitForTimeout(2500); };
 await p.goto(B + "/"); await p.waitForTimeout(2000);
 await nav("/markets");
 // 1 dropdown
 await p.locator(".acct-btn").click(); await p.waitForTimeout(300);
 const o1 = await p.locator(".dropdown.acct.open").count(); await back();
 console.log("1 menu:", o1, "→ open after back:", await p.locator(".dropdown.open").count(), path());
 await back(); console.log("  next back →", path());
 // 2 modal: deposit on portfolio
 await nav("/portfolio"); await p.locator(".pf-actions [data-deposit]").click(); await p.waitForTimeout(500);
 const o2 = await p.locator("dialog[open]").count(); await back();
 console.log("2 dialog:", o2, "→", await p.locator("dialog[open]").count(), path());
 // 6 close with ✕, then back goes to the previous page at once
 await p.locator(".pf-actions [data-deposit]").click(); await p.waitForTimeout(500); await p.locator("dialog[open] [data-close]").first().click(); await p.waitForTimeout(600);
 await back(); console.log("6 after ✕, back →", path());
 // 3 ticket sheet
 await nav("/event/presidential-election-winner-2028"); await p.locator(".out-btns .buy").first().click(); await p.waitForTimeout(800);
 const o3 = await p.locator(".ticket.sheet-open").count(); await back();
 console.log("3 ticket:", o3, "→", await p.locator(".ticket.sheet-open").count(), path());
 // 5 details: open a «Диапазон»
 const rp = p.locator("details.range-pick > summary").first(); await rp.click(); await p.waitForTimeout(300);
 const o5 = await p.locator("details.range-pick[open]").count(); await back();
 console.log("5 details:", o5, "→", await p.locator("details.range-pick[open]").count(), path());
 // 4 flip a market card
 await nav("/markets"); const fb = p.locator(".mcard.flip-card .flip-face .flip-btn").first(); await fb.scrollIntoViewIfNeeded(); await fb.click(); await p.waitForTimeout(500);
 const o4 = await p.locator(".mcard.flipped").count(); await back();
 console.log("4 flip:", o4, "→", await p.locator(".mcard.flipped").count(), path());
 // 7 link from the mobile menu: back returns to the page under it, not to the menu
 await p.locator("[data-mobile-menu]").first().click().catch(async () => { await p.evaluate(() => document.querySelector("[data-mobile-menu]")?.click()); }); await p.waitForTimeout(500);
 const menuOpen = await p.locator("dialog[open] .mobile-menu").count();
 await p.locator('dialog[open] .mobile-menu a[href="/traders"]').click(); await p.waitForTimeout(2500);
 console.log("7 menu:", menuOpen, "link →", path(), "dialog:", await p.locator("dialog[open]").count());
 await back(); console.log("  back →", path(), "dialog:", await p.locator("dialog[open]").count());
 console.log("errors", errs); await b.close(); })();
