// UI audit: every route × three widths. Usage: node audit.cjs <outdir> [label]
const { chromium } = require("playwright");
const fs = require("fs");
const B = process.env.BASE || "http://127.0.0.1:8799";
const OUT = process.argv[2], LABEL = process.argv[3] || "before";
fs.mkdirSync(`${OUT}/${LABEL}`, { recursive: true });
const TRADER = process.env.TRADER || "";
const ROUTES = ["/", "/markets", "/event/presidential-election-winner-2028", "/tags", "/tags/politics", "/watchlist", "/search", "/search?q=bitcoin",
  "/traders", TRADER ? "/traders/" + TRADER : null, "/copy-trading", "/copy-trading/new", "/portfolio",
  "/autopilot?tab=overview", "/autopilot?tab=bets", "/autopilot?tab=team", "/autopilot?tab=journal", "/autopilot?tab=settings",
  "/api", "/admin", "/no-such-page"].filter(Boolean);
const VIEWS = [["phone", { viewport: { width: 390, height: 844 }, isMobile: true, hasTouch: true, deviceScaleFactor: 1 }],
  ["tablet", { viewport: { width: 820, height: 1180 }, isMobile: true, hasTouch: true, deviceScaleFactor: 1 }],
  ["desk", { viewport: { width: 1440, height: 900 }, deviceScaleFactor: 1 }]];

const probe = (AUTO) => { const process = { env: { AUTO_TIP: AUTO } };
  const out = { overflowX: document.documentElement.scrollWidth - innerWidth, clipped: [], small: [], noname: [], noalt: 0, lowContrast: [], dupIds: [], styles: {} };
  const vis = (el) => { const r = el.getBoundingClientRect(); const cs = getComputedStyle(el); return r.width > 0 && r.height > 0 && cs.visibility !== "hidden" && cs.display !== "none" && !el.closest("[hidden],[inert],dialog:not([open])"); };
  const label = (el) => (el.getAttribute("aria-label") || el.getAttribute("title") || el.innerText || el.getAttribute("placeholder") || el.value || "").trim();
  const path = (el) => { const p = []; for (let e = el; e && e !== document.body && p.length < 3; e = e.parentElement) p.unshift(e.tagName.toLowerCase() + (e.className && typeof e.className === "string" ? "." + e.className.trim().split(/\s+/).slice(0, 2).join(".") : "")); return p.join(">"); };
  // clipped text: content wider than the box, cut off, with no way to read it
  for (const el of document.querySelectorAll("body *")) {
    if (el.children.length > 3 || !vis(el)) continue;
    const cs = getComputedStyle(el);
    if ((cs.overflowX === "hidden" || cs.overflow === "hidden" || cs.textOverflow === "ellipsis") && el.scrollWidth > el.clientWidth + 2 && el.innerText?.trim()) {
      const auto = process.env.AUTO_TIP && (cs.textOverflow === "ellipsis" || cs.whiteSpace === "nowrap" || (cs.webkitLineClamp && cs.webkitLineClamp !== "none")) && el.innerText.length <= 400;
      const has = el.title || el.closest("[title],[data-tip],[aria-label]") || auto;
      if (!has) out.clipped.push(path(el) + " «" + el.innerText.trim().slice(0, 40) + "»");
    }
  }
  for (const el of document.querySelectorAll("a[href],button,[role=button],input:not([type=hidden]),select,textarea,summary,[tabindex]:not([tabindex='-1'])")) {
    if (!vis(el)) continue;
    const r = el.getBoundingClientRect();
    if ((r.width < 24 || r.height < 24) && !el.closest(".ac-hint,.hint") && el.tagName !== "A" ) out.small.push(path(el) + ` ${Math.round(r.width)}×${Math.round(r.height)}`);
    if (!label(el) && !el.querySelector("img[alt]:not([alt=''])") && !(el.labels && el.labels.length)) out.noname.push(path(el));
  }
  out.noalt = [...document.querySelectorAll("img")].filter((i) => vis(i) && !i.hasAttribute("alt")).length;
  const ids = {}; document.querySelectorAll("[id]").forEach((e) => ids[e.id] = (ids[e.id] || 0) + 1);
  out.dupIds = Object.entries(ids).filter(([, n]) => n > 1).map(([k]) => k);
  // contrast of small text against the first opaque background up the tree
  const rgb = (s) => (s.match(/[\d.]+/g) || []).map(Number);
  const lum = ([r, g, b]) => { const f = (v) => { v /= 255; return v <= 0.03928 ? v / 12.92 : ((v + 0.055) / 1.055) ** 2.4; }; return 0.2126 * f(r) + 0.7152 * f(g) + 0.0722 * f(b); };
  let n = 0;
  for (const el of document.querySelectorAll("body *")) {
    if (n > 600) break;
    if (![...el.childNodes].some((c) => c.nodeType === 3 && c.textContent.trim())) continue;
    if (!vis(el)) continue;
    n++;
    const cs = getComputedStyle(el);
    const fg = rgb(cs.color); if (fg.length > 3 && fg[3] < 0.99) fg.length = 3;
    let bg = null;
    for (let e = el; e; e = e.parentElement) { const c = rgb(getComputedStyle(e).backgroundColor); if (c.length === 3 || (c.length === 4 && c[3] > 0.9)) { bg = c.slice(0, 3); break; } if (getComputedStyle(e).backgroundImage !== "none") { bg = null; break; } }
    if (!bg) continue;
    const a = lum(fg.slice(0, 3)), b = lum(bg); const ratio = (Math.max(a, b) + 0.05) / (Math.min(a, b) + 0.05);
    const big = parseFloat(cs.fontSize) >= 18.6 || (parseFloat(cs.fontSize) >= 14 && +cs.fontWeight >= 700);
    if (ratio < (big ? 3 : 4.5) && !el.closest("[aria-disabled=true],:disabled,.is-disabled")) out.lowContrast.push(path(el) + ` ${ratio.toFixed(2)} «${el.innerText.trim().slice(0, 24)}»`);
  }
  // style inventory of same-purpose elements
  const sig = (el) => { const c = getComputedStyle(el); return [Math.round(el.getBoundingClientRect().height), c.borderRadius, c.fontSize, c.fontWeight, c.paddingLeft].join(" "); };
  for (const [k, sel] of Object.entries({ btn: ".btn:not(.btn-sm):not(.btn-lg)", btnsm: ".btn.btn-sm", input: "input[type=text],input[type=search],input[type=number],input:not([type])", select: "select", card: ".card", chip: ".chip", badge: ".badge", tab: ".tabs a,.tabs button,.seg button,.seg a" })) {
    const s = {}; document.querySelectorAll(sel).forEach((e) => { if (vis(e)) { const g = sig(e); s[g] = (s[g] || 0) + 1; } }); out.styles[k] = s;
  }
  return out;
};

(async () => {
  const b = await chromium.launch();
  const report = {};
  for (const [vname, opts] of VIEWS) {
    const ctx = await b.newContext(opts);
    await ctx.addInitScript(() => {
      window.__cls = 0; window.__shifts = [];
      try { new PerformanceObserver((l) => l.getEntries().forEach((e) => { if (!e.hadRecentInput) { window.__cls += e.value; if (e.value > 0.02) window.__shifts.push([Math.round(performance.now()), +e.value.toFixed(3), (e.sources || []).slice(0, 2).map((s) => s.node ? (s.node.className || s.node.nodeName) + "" : "?").join(" | ")]); } })).observe({ type: "layout-shift", buffered: true }); } catch {}
    });
    const p = await ctx.newPage();
    const errs = [];
    p.on("pageerror", (e) => errs.push("JS " + e.message.slice(0, 160)));
    p.on("console", (m) => { if (m.type() === "error" && !/Failed to load resource/.test(m.text())) errs.push("console " + m.text().slice(0, 160)); });
    p.on("response", (r) => { if (r.status() >= 400 && !/no-such|\/push\/|favicon/.test(r.url())) errs.push(r.status() + " " + r.url().replace(B, "")); });
    await p.goto(B + "/");
    await p.evaluate(() => fetch("/api/auth/login", { method: "POST", headers: { "content-type": "application/json" }, body: JSON.stringify({ username: "check", password: "check-12345" }) }));
    for (const route of ROUTES) {
      errs.length = 0;
      const t0 = Date.now();
      await p.goto(B + route, { waitUntil: "domcontentloaded" });
      await p.waitForTimeout(5000);
      const ready = await p.evaluate(() => !document.querySelector("#main[aria-busy]"));
      const r = await p.evaluate(probe, LABEL !== "before");
      r.cls = await p.evaluate(() => +window.__cls.toFixed(3));
      r.shifts = await p.evaluate(() => window.__shifts.slice(0, 6));
      r.errors = [...new Set(errs)];
      r.ready = ready;
      // fixed bars over the end of the page
      r.coveredEnd = await p.evaluate(() => { scrollTo(0, document.body.scrollHeight); const bar = [...document.querySelectorAll(".mobilebar,.dock,#mobile")].find((e) => e.getBoundingClientRect().height > 0 && getComputedStyle(e).position === "fixed"); if (!bar) return null; const last = [...document.querySelectorAll("#main *")].filter((e) => e.getBoundingClientRect().height > 0 && e.children.length === 0).pop(); if (!last) return null; return Math.round(last.getBoundingClientRect().bottom - bar.getBoundingClientRect().top); });
      await p.evaluate(() => scrollTo(0, 0));
      const name = route.replace(/[^\w]+/g, "_") || "home";
      await p.screenshot({ path: `${OUT}/${LABEL}/${vname}${name}.png`, fullPage: vname !== "desk" ? false : true });
      report[vname + " " + route] = r;
      process.stdout.write(".");
    }
    // keyboard: is focus visible on the first focusable elements of the markets page
    await p.goto(B + "/markets"); await p.waitForTimeout(3000);
    const focus = [];
    for (let i = 0; i < 14; i++) {
      await p.keyboard.press("Tab");
      focus.push(await p.evaluate(() => { const e = document.activeElement; if (!e || e === document.body) return "body"; const c = getComputedStyle(e); const ring = (c.outlineStyle !== "none" && parseFloat(c.outlineWidth) > 0) || c.boxShadow !== "none"; return (ring ? "" : "NO-RING ") + e.tagName + "." + String(e.className).split(" ")[0] + " " + (e.innerText || e.getAttribute("aria-label") || "").trim().slice(0, 20); }));
    }
    report[vname + " focus"] = focus;
    await ctx.close();
  }
  fs.writeFileSync(`${OUT}/${LABEL}/report.json`, JSON.stringify(report, null, 1));
  await b.close();
  console.log("\ndone");
})();
