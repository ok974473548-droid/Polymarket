const { chromium } = require("playwright");
const B = "http://127.0.0.1:8799";
(async () => { const b = await chromium.launch();
 for (const [name, vp] of [["desk", { width: 1440, height: 900 }], ["phone", { width: 390, height: 844, isMobile: true, hasTouch: true }]]) {
 const ctx = await b.newContext({ viewport: { width: vp.width, height: vp.height }, isMobile: !!vp.isMobile, hasTouch: !!vp.hasTouch });
 const p = await ctx.newPage(); const errs = []; p.on("pageerror", (e) => errs.push(e.message));
 await p.goto(B + "/"); await p.evaluate(() => fetch("/api/auth/login", { method: "POST", headers: { "content-type": "application/json" }, body: JSON.stringify({ username: "check", password: "check-12345" }) }));
 const cases = [["/portfolio", "[data-deposit]"], ["/portfolio", "[data-withdraw]"], ["/autopilot?tab=overview", "[data-settings], .ap-settings-btn, button[aria-label*='Настройки']"], ["/", "[data-notify], .bell-btn"]];
 for (const [url, sel] of cases) {
  await p.goto(B + url); await p.waitForTimeout(3000);
  const btn = p.locator(sel).filter({ visible: true }).first();
  if (!(await btn.count())) { console.log(name, url, sel, "NO BUTTON"); continue; }
  await btn.focus(); await p.keyboard.press("Enter"); await p.waitForTimeout(700);
  const info = await p.evaluate(() => { const d = document.querySelector("dialog[open], [role=dialog]:not([hidden]), .dropdown.open .menu, [popover]:popover-open"); const a = document.activeElement;
    return { dlg: d ? d.tagName + "." + String(d.className).split(" ")[0] : null, modal: d?.matches?.(":modal") || false, name: d?.getAttribute("aria-label") || d?.getAttribute("aria-labelledby") || "", focusIn: !!(d && d.contains(a)), active: a.tagName + "." + String(a.className).split(" ")[0] }; });
  // tab 25 times: does focus stay inside?
  let escaped = 0; for (let i = 0; i < 25; i++) { await p.keyboard.press("Tab"); if (info.dlg && !(await p.evaluate(() => { const d = document.querySelector("dialog[open], [role=dialog]:not([hidden]), .dropdown.open .menu"); return !d || d.contains(document.activeElement); }))) escaped++; }
  await p.keyboard.press("Escape"); await p.waitForTimeout(500);
  const after = await p.evaluate(() => ({ open: !!document.querySelector("dialog[open], .dropdown.open .menu"), active: document.activeElement.tagName + "." + String(document.activeElement.className).split(" ")[0] + " " + (document.activeElement.innerText || document.activeElement.getAttribute("aria-label") || "").trim().slice(0, 20) }));
  console.log(name, url, JSON.stringify(info), "escaped:", escaped, "after Esc:", JSON.stringify(after));
 }
 console.log(name, "errors", errs); await ctx.close(); }
 await b.close(); })();
