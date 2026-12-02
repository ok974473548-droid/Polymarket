const { chromium, devices } = require("playwright");
const B = "http://127.0.0.1:8799";
(async () => { const b = await chromium.launch();
 for (const native of [false, true]) {
  const d = devices["Pixel 7"]; const ctx = await b.newContext({ ...d, userAgent: d.userAgent + (native ? " KonturAndroid/2.0.0 NebulaNative/2.0.0" : "") }); const p = await ctx.newPage();
  await p.goto(B + "/?login=1"); await p.waitForTimeout(2000);
  console.log(native ? "native" : "browser", { inApp: await p.evaluate(() => document.documentElement.classList.contains("in-app")),
    bar: await p.locator(".mobilebar").isVisible(), loginDialog: await p.locator("dialog[open]").count(), passkeyBtn: await p.locator("#login-passkey").count() });
  await ctx.close(); }
 await b.close(); })();
