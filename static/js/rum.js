// 1.38: speed as people see it. The browser's own performance timeline gives the slowest response to a tap per page
// (INP), when the first page appeared (LCP), how much the layout jumped (CLS) and long frames (LoAF); the app adds how
// long a move between sections took. Numbers only, sent once when the tab is hidden; the server keeps bucket counts.

const items = [];
let page = "other", worstInp = 0, cls = 0, navFrom = 0, lcp = 0, lcpDone = false, loafs = 0;
const MAX = 60;

const device = () => (matchMedia("(pointer: coarse)").matches ? "mobile" : "desktop");

export function pageKey(parts) {
  const [a, b] = parts;
  if (!a) return "home";
  if (a === "traders") return b ? "trader" : "traders";
  if (a === "event") return b ? "event" : "markets";
  return ["markets", "tags", "watchlist", "search", "copy-trading", "portfolio", "autopilot", "api", "admin", "join"].includes(a) ? a : "other";
}

function push(m, v) {
  if (items.length < MAX && Number.isFinite(v) && v >= 0) items.push({ m, p: page, v: m === "cls" ? Math.round(v * 1000) / 1000 : Math.round(v) });
}

function closePage() {
  if (worstInp) push("inp", worstInp);
  if (cls) push("cls", cls);
  worstInp = 0;
  cls = 0;
}

// a move inside the app starts: the page it leaves is closed, the clock for the new one runs
export function rumNavStart(parts, first) {
  if (!first) closePage();
  page = pageKey(parts);
  navFrom = first ? 0 : performance.now();
}

// the new page is on screen
export function rumNavShown() {
  if (navFrom) push("nav", performance.now() - navFrom);
  navFrom = 0;
}

function send() {
  if (!lcpDone && lcp) push("lcp", lcp);
  lcpDone = true;
  closePage();
  if (!items.length) return;
  const body = JSON.stringify({ device: device(), items: items.splice(0) });
  try {
    if (!navigator.sendBeacon?.("/api/rum", new Blob([body], { type: "application/json" }))) {
      fetch("/api/rum", { method: "POST", body, headers: { "content-type": "application/json" }, keepalive: true }).catch(() => {});
    }
  } catch { /* a speed report is never worth an error */ }
}

function observe(type, fn, extra = {}) {
  try {
    const po = new PerformanceObserver((list) => list.getEntries().forEach(fn));
    po.observe({ type, buffered: true, ...extra });
  } catch { /* not supported in this browser: that number is simply not sent */ }
}

export function startRum() {
  if (!("PerformanceObserver" in window)) return;
  observe("event", (e) => {
    if (e.interactionId && e.duration > worstInp) worstInp = e.duration;
  }, { durationThreshold: 40 });
  observe("largest-contentful-paint", (e) => {
    if (!lcpDone) lcp = e.renderTime || e.startTime;
  });
  observe("layout-shift", (e) => {
    if (!e.hadRecentInput) cls += e.value;
  });
  observe("long-animation-frame", (e) => {
    if (e.duration > 50 && loafs < 20) {
      loafs++;
      push("loaf", e.duration);
    }
  });
  // the first page's LCP stops at the first input, as the metric defines
  for (const t of ["pointerdown", "keydown"]) addEventListener(t, () => {
    if (!lcpDone && lcp) push("lcp", lcp);
    lcpDone = true;
  }, { once: true, capture: true, passive: true });
  document.addEventListener("visibilitychange", () => { if (document.visibilityState === "hidden") send(); });
  addEventListener("pagehide", send);
}
