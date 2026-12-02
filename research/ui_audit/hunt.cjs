// Hunt for: squeezed controls (a box much smaller than its content, clipped), overlays without a way to swipe them away,
// fixed bars over the last content, focusable things hidden under fixed bars at rest, text overflowing its card.
const { chromium, devices } = require("playwright");
const B = "http://127.0.0.1:8799";
const ROUTES = process.env.ROUTES ? process.env.ROUTES.split(",") : ["/", "/markets", "/event/presidential-election-winner-2028", "/tags", "/watchlist", "/search?q=bitcoin", "/traders", "/traders/0x56687bf447db6ffa42ffe2204a05edaa20f55839",
  "/copy-trading", "/copy-trading/new", "/portfolio", "/autopilot?tab=overview", "/autopilot?tab=bets", "/autopilot?tab=team", "/autopilot?tab=journal", "/autopilot?tab=settings", "/settings", "/admin"];
(async () => { const b = await chromium.launch();
 for (const [name, opts] of [["phone", devices["Pixel 7"]], ["desk", { viewport: { width: 1440, height: 900 } }]]) {
  const ctx = await b.newContext(opts); const p = await ctx.newPage(); const errs = []; p.on("pageerror", (e) => errs.push(e.message));
  await p.goto(B + "/"); await p.evaluate(() => fetch("/api/auth/login", { method: "POST", headers: { "content-type": "application/json" }, body: JSON.stringify({ username: "check", password: "check-12345" }) }));
  for (const r of ROUTES) {
   await p.goto(B + r); await p.waitForTimeout(3000);
   // open every <details> so hidden content is measured too
   await p.evaluate(() => document.querySelectorAll("#main details:not([open])").forEach((d) => d.open = true));
   await p.waitForTimeout(300);
   const res = await p.evaluate(() => {
     const out = { squeezed: [], overflow: [] };
     const vis = (e) => { const cs = getComputedStyle(e); return cs.display !== "none" && cs.visibility !== "hidden" && !e.closest("[hidden],.sg-hidden,[aria-hidden=true]"); };
     const path = (el) => { const q = []; for (let e = el; e && e.id !== "main" && q.length < 3; e = e.parentElement) q.unshift(e.tagName.toLowerCase() + (typeof e.className === "string" && e.className ? "." + e.className.trim().split(/\s+/)[0] : "")); return q.join(">"); };
     for (const e of document.querySelectorAll("#main *, dialog[open] *")) {
       if (!vis(e) || e.closest("svg")) continue;
       const cs = getComputedStyle(e), r = e.getBoundingClientRect();
       // squeezed: content much taller than the box and the box clips it
       if (["hidden", "clip"].includes(cs.overflowY) && e.scrollHeight > 24 && r.height < e.scrollHeight * 0.5 && r.height < 30 && e.innerText?.trim() && !/sk-|sr-only|visually/.test(e.className)) out.squeezed.push(path(e) + ` ${Math.round(r.height)}/${e.scrollHeight}`);
       // content wider than its card and visible past the edge
       if (e.children.length === 0 && e.innerText?.trim() && r.width > 0) {
         const card = e.closest(".card, .apo-bet, .tr-pulse-card, .pass, dialog");
         let scroller = false; for (let a = e.parentElement; a && a !== card; a = a.parentElement) if (getComputedStyle(a).overflowX !== "visible") { scroller = true; break; }
         if (card && !scroller) { const c = card.getBoundingClientRect(); if (r.right > c.right + 2 && getComputedStyle(card).overflowX === "visible" && cs.overflowX === "visible") out.overflow.push(path(e) + ` +${Math.round(r.right - c.right)}px «${e.innerText.trim().slice(0, 24)}»`); }
       }
     }
     out.squeezed = [...new Set(out.squeezed)].slice(0, 8); out.overflow = [...new Set(out.overflow)].slice(0, 8);
     return out;
   });
   if (res.squeezed.length || res.overflow.length) console.log(name, r, JSON.stringify(res));
  }
  console.log(name, "errors", errs); await ctx.close(); }
 await b.close(); })();
