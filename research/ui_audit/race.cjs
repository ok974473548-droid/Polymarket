const { chromium } = require("playwright");
const B = "http://127.0.0.1:8799";
(async () => { const b = await chromium.launch(); const p = await b.newPage({ viewport: { width: 1440, height: 900 } });
 const errs = []; p.on("pageerror", (e) => errs.push(e.message));
 await p.goto(B + "/"); await p.evaluate(() => fetch("/api/auth/login", { method: "POST", headers: { "content-type": "application/json" }, body: JSON.stringify({ username: "check", password: "check-12345" }) }));
 // 1) double submit of a deposit
 await p.goto(B + "/portfolio"); await p.waitForTimeout(2500);
 const posts = []; p.on("request", (r) => { if (r.method() === "POST" && /deposit|transfer|account/.test(r.url())) posts.push(r.url().replace(B, "")); });
 await p.locator(".pf-actions [data-deposit]").click(); await p.waitForTimeout(500);
 await p.locator("dialog[open] input").first().fill("1");
 await p.evaluate(() => { const b = [...document.querySelectorAll("dialog[open] .btn-primary")].pop(); b.click(); b.click(); b.click(); b.form?.requestSubmit?.(); });
 await p.waitForTimeout(1500);
 console.log("deposit POSTs:", posts.length, posts);
 // 2) interrupted navigation: three sections in 150 ms, the last must win
 await p.goto(B + "/markets"); await p.waitForTimeout(2000);
 for (const href of ["/traders", "/portfolio", "/tags"]) { await p.evaluate((h) => { const a = document.createElement("a"); a.href = h; document.body.append(a); a.click(); a.remove(); }, href); await p.waitForTimeout(50); }
 await p.waitForTimeout(3000);
 console.log("after rapid nav:", p.url().replace(B, ""), await p.evaluate(() => [document.querySelectorAll("main.main").length, document.querySelector("#main h1")?.innerText, document.querySelectorAll(".main.leaving,[data-next]").length]));
 // 3) back / forward restores scroll
 await p.goto(B + "/traders"); await p.waitForTimeout(2500); await p.evaluate(() => scrollTo(0, 1500)); await p.waitForTimeout(300);
 await p.locator("table a[href^='/traders/0x']").filter({ visible: true }).first().click(); await p.waitForTimeout(2500);
 await p.goBack(); await p.waitForTimeout(2500);
 console.log("scroll after back:", await p.evaluate(() => Math.round(scrollY)));
 console.log("errors", errs); await b.close(); })();
