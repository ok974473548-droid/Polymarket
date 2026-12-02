const { chromium, devices } = require("playwright");
const B = "http://localhost:8799";
(async () => { const b = await chromium.launch(); const ctx = await b.newContext({ ...devices["Pixel 7"] }); const p = await ctx.newPage();
 const errs = []; p.on("pageerror", (e) => errs.push(e.message));
 const cdp = await ctx.newCDPSession(p);
 await cdp.send("WebAuthn.enable");
 const { authenticatorId: id } = await cdp.send("WebAuthn.addVirtualAuthenticator", { options: { protocol: "ctap2", transport: "internal", hasResidentKey: true, hasUserVerification: true, isUserVerified: true, automaticPresenceSimulation: true } });
 await p.goto(B + "/"); await p.evaluate(() => fetch("/api/auth/login", { method: "POST", headers: { "content-type": "application/json" }, body: JSON.stringify({ username: "check", password: "check-12345" }) }));
 await p.evaluate(() => localStorage.removeItem("nb:lock"));
 // clean old keys of this user
 await p.evaluate(async () => { const ks = await (await fetch("/api/passkeys")).json(); for (const k of ks) await fetch("/api/passkey/delete", { method: "POST", headers: { "content-type": "application/json" }, body: JSON.stringify({ id: k.id }) }); });
 await p.goto(B + "/settings"); await p.waitForTimeout(2500);
 await p.locator("#pk-add").click(); await p.waitForTimeout(2500);
 console.log("lock flag after adding a key:", await p.evaluate(() => localStorage.getItem("nb:lock")), "| row:", (await p.locator("#pk-lock").textContent().catch(() => "none")).replace(/\s+/g, " ").trim());
 // the finger is not there: the app must stay hidden behind the lock
 await cdp.send("WebAuthn.setAutomaticPresenceSimulation", { authenticatorId: id, enabled: false });
 await p.goto(B + "/portfolio"); await p.waitForTimeout(3000);
 console.log("locked:", await p.locator(".nb-lock").count(), "| page drawn behind:", await p.evaluate(() => document.querySelector("#main")?.innerText.trim().length || 0), "| html.locked:", await p.evaluate(() => document.documentElement.classList.contains("locked")));
 await p.screenshot({ path: "v144/lock.png" });
 // now the finger: tap the button
 await cdp.send("WebAuthn.setAutomaticPresenceSimulation", { authenticatorId: id, enabled: true });
 await p.goto(B + "/portfolio"); await p.waitForTimeout(4000);
 console.log("after fingerprint — lock:", await p.locator(".nb-lock").count(), "| page:", (await p.locator("#main h1").first().textContent().catch(() => "none")).trim());
 // switch it off in settings: opens straight away
 await p.goto(B + "/settings"); await p.waitForTimeout(4000); await p.locator("#pk-lock").click(); await p.waitForTimeout(800);
 await cdp.send("WebAuthn.setAutomaticPresenceSimulation", { authenticatorId: id, enabled: false });
 await p.goto(B + "/portfolio"); await p.waitForTimeout(3000);
 console.log("switched off — lock:", await p.locator(".nb-lock").count(), "| page:", (await p.locator("#main h1").first().textContent().catch(() => "none")).trim());
 console.log("errors", errs); await b.close(); })();
