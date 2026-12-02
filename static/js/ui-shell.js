// Interface shell (1.27.0), switched on once for the whole app:
//  - one kind of tooltip instead of the browser's title: glass, after a short pause, above the element (below when
//    there is no room); on a phone an info mark opens it with a tap;
//  - a compact page head: when the page title scrolls away, a slim bar under the top bar keeps the title and the
//    page's key figure ([data-head-figure]); a tap returns to the top;
//  - a living background: the nebula drifts slowly and leans green or red by the day's result of the account.
// Nothing moves when the system asks for reduced motion.
import { state } from "./core.js";
import { haptic } from "./ui-nav.js";

const reduce = () => window.matchMedia?.("(prefers-reduced-motion: reduce)").matches;

// ------------------------------------------------------------ tooltips
let tip = null, tipFor = null, tipTimer = 0, hideTimer = 0;
function tipBox() {
  if (tip) return tip;
  tip = document.createElement("div");
  tip.className = "nb-tip";
  tip.id = "nb-tip";
  tip.setAttribute("role", "tooltip");
  tip.hidden = true;
  document.body.append(tip);
  return tip;
}
// The native title would show a second, plain tooltip: keep the text in data-tip instead.
function takeTitle(el) {
  const t = el.getAttribute("title");
  if (t) {
    el.setAttribute("data-tip", t);
    el.removeAttribute("title");
    if (!el.getAttribute("aria-label") && !el.textContent.trim()) el.setAttribute("aria-label", t);
  }
  return el.getAttribute("data-tip") || "";
}
function place(el) {
  const box = tipBox();
  const r = el.getBoundingClientRect(), b = box.getBoundingClientRect();
  const gap = 8, W = innerWidth;
  let x = r.left + r.width / 2 - b.width / 2;
  x = Math.max(8, Math.min(W - b.width - 8, x));
  let y = r.top - b.height - gap, below = false;
  if (y < 64) { y = r.bottom + gap; below = true; }
  box.style.transform = `translate(${Math.round(x)}px, ${Math.round(y)}px)`;
  box.classList.toggle("below", below);
}
export function showTip(el) {
  const text = takeTitle(el);
  if (!text) return;
  clearTimeout(hideTimer);
  const box = tipBox();
  box.textContent = text;
  box.hidden = false;
  box.classList.remove("on");
  place(el);
  requestAnimationFrame(() => box.classList.add("on"));
  tipFor = el;
  el.setAttribute("aria-describedby", "nb-tip");
}
export function hideTip() {
  clearTimeout(tipTimer);
  if (!tip || tip.hidden) return;
  tip.classList.remove("on");
  tipFor?.removeAttribute("aria-describedby");
  tipFor = null;
  hideTimer = setTimeout(() => { if (tip) tip.hidden = true; }, 160);
}
const TIPPED = "[title], [data-tip]";
// 1.42: text cut by an ellipsis or a line clamp shows itself in full in the same tip (names of traders, markets,
// tags…): one rule here instead of a title on every truncated label. Only when it is really cut right now.
function cutText(start) {
  for (let el = start, i = 0; el && el.nodeType === 1 && i < 3; el = el.parentElement, i++) {
    if (el.closest(TIPPED) || el.matches("input, textarea, select, svg, svg *")) return null;
    const text = el.innerText?.trim();
    if (!text || text.length > 400) continue;
    const cs = getComputedStyle(el);
    const wide = (cs.textOverflow === "ellipsis" || (cs.overflowX === "hidden" && cs.whiteSpace === "nowrap")) && el.scrollWidth > el.clientWidth + 1;
    const tall = cs.webkitLineClamp !== "none" && cs.webkitLineClamp && el.scrollHeight > el.clientHeight + 1;
    if (wide || tall) return el;
  }
  return null;
}
function tipCut(target) {
  const el = cutText(target);
  if (el) el.setAttribute("data-tip", el.innerText.trim().replace(/\s+/g, " "));
}
function startTips() {
  document.addEventListener("pointerover", (e) => {
    if (e.pointerType === "touch") return;
    tipCut(e.target);
    const el = e.target.closest?.(TIPPED);
    if (!el || el === tipFor || el.closest("iframe, .nb-tip")) return;
    takeTitle(el);
    clearTimeout(tipTimer);
    tipTimer = setTimeout(() => el.isConnected && el.matches(":hover") && showTip(el), 320);
  });
  document.addEventListener("pointerout", (e) => {
    const el = e.target.closest?.(TIPPED);
    if (el && !el.contains(e.relatedTarget)) hideTip();
  });
  document.addEventListener("focusin", (e) => {
    if (e.target.matches?.("a, button") && !e.target.closest(TIPPED)) {
      const cut = [...e.target.querySelectorAll("b, span, small, strong")].find((x) => cutText(x) === x);
      if (cut) { tipCut(cut); if (e.target.matches(":focus-visible")) showTip(cut); return; }
    }
    const el = e.target.closest?.(TIPPED);
    if (el && e.target.matches(":focus-visible")) showTip(el);
  });
  document.addEventListener("focusout", hideTip);
  // phone: an info mark (or a figure that only explains itself) opens its tip with a tap
  document.addEventListener("click", (e) => {
    const el = e.target.closest?.(TIPPED);
    if (!el || el.closest("a, button, input, select, label") && !el.matches(".info")) { if (tip && !tip.hidden) hideTip(); return; }
    if (tipFor === el) { hideTip(); return; }
    showTip(el);
    clearTimeout(hideTimer);
    hideTimer = setTimeout(hideTip, 3500);
  });
  addEventListener("scroll", () => { if (tip && !tip.hidden) hideTip(); }, { passive: true });
  // info marks are reachable from the keyboard
  new MutationObserver(() => {
    for (const el of document.querySelectorAll(".info:not([tabindex])")) el.setAttribute("tabindex", "0");
  }).observe(document.body, { childList: true, subtree: true });
}

// ------------------------------------------------------------ compact page head
// 1.35: the compact head is a live capsule (UI Lab 5, N2): a black pill with the page and its main figure. A tap opens the
// figures the page marked with [data-cap="label"] and a «Наверх» button; with no such figures a tap goes to the top.
// A new copy opens the capsule for a moment and says what was copied, even when the page is at its top.
let bar = null, barShown = false, queued = 0, pulseTimer = 0;
const capItems = () => [...(document.querySelector("#main")?.querySelectorAll("[data-cap]") || [])].slice(0, 3);
function headBar() {
  if (bar) return bar;
  bar = document.createElement("div");
  bar.className = "nb-compact-head nb-cap";
  bar.innerHTML = `<button type="button" class="cap-main" aria-expanded="false"><span class="cap-dot" aria-hidden="true"></span><span class="ch-title"></span><span class="ch-fig"></span></button>
    <div class="cap-more" hidden></div><p class="cap-msg" role="status" hidden></p>`;
  const main = bar.querySelector(".cap-main");
  main.tabIndex = -1;
  main.addEventListener("click", () => {
    if (bar.classList.contains("open")) return closeCap();
    const items = capItems();
    if (!items.length) { scrollTo({ top: 0, behavior: reduce() ? "instant" : "smooth" }); return; }
    const more = bar.querySelector(".cap-more");
    more.innerHTML = items.map(() => "<span><small></small><b></b></span>").join("") + '<button type="button" class="cap-top">↑ Наверх</button>';
    items.forEach((n, i) => {
      const cell = more.children[i];
      cell.querySelector("small").textContent = n.dataset.cap;
      cell.querySelector("b").textContent = figureText(n);
      cell.querySelector("b").className = n.classList.contains("up") ? "up" : n.classList.contains("down") ? "down" : "";
    });
    more.querySelector(".cap-top").onclick = () => { closeCap(); scrollTo({ top: 0, behavior: reduce() ? "instant" : "smooth" }); };
    more.hidden = false;
    bar.classList.add("open");
    main.setAttribute("aria-expanded", "true");
  });
  document.body.append(bar);
  return bar;
}
function closeCap() {
  if (!bar) return;
  bar.classList.remove("open");
  bar.querySelector(".cap-more").hidden = true;
  bar.querySelector(".cap-main").setAttribute("aria-expanded", "false");
}
/** Opens the capsule for a moment with a short message (a new copy). */
export function capPulse(text) {
  const b = headBar();
  const msg = b.querySelector(".cap-msg");
  msg.textContent = text;
  msg.hidden = false;
  if (!b.querySelector(".ch-title").textContent) b.querySelector(".ch-title").textContent = "Nebula";
  const edge = document.querySelector("#top")?.getBoundingClientRect().bottom || 0;
  if (!barShown) b.style.top = Math.max(0, Math.round(edge)) + "px";
  b.classList.add("on", "pulse");
  document.documentElement.classList.add("cap-on");
  haptic([12, 50, 12]);        // 1.36 (M3): a copy happened — felt, not only seen
  clearTimeout(pulseTimer);
  pulseTimer = setTimeout(() => {
    b.classList.remove("pulse");
    msg.hidden = true;
    if (!barShown) { b.classList.remove("on"); document.documentElement.classList.remove("cap-on"); }
  }, 3200);
}
function figureText(el) {
  if (!el) return "";
  const roll = el.querySelector(".roll[aria-label]");
  return (roll?.getAttribute("aria-label") || el.getAttribute("data-roll") || el.textContent || "").trim();
}
function checkHead() {
  queued = 0;
  const main = document.querySelector("#main");
  const h1 = main?.querySelector("h1");
  const top = document.querySelector("#top");
  const edge = top ? top.getBoundingClientRect().bottom : 0;
  const show = !!h1 && !main.hasAttribute("aria-busy") && h1.getBoundingClientRect().bottom < edge && scrollY > 120;
  if (show) {
    const b = headBar();
    b.style.top = Math.max(0, Math.round(edge)) + "px";
    b.querySelector(".ch-title").textContent = h1.textContent.trim();
    const fig = main.querySelector("[data-head-figure]");
    b.querySelector(".ch-fig").textContent = figureText(fig);
    b.querySelector(".ch-fig").className = "ch-fig " + (fig?.classList.contains("up") ? "up" : fig?.classList.contains("down") ? "down" : "");
  }
  if (show !== barShown && (bar || show)) {
    barShown = show;
    if (!show) closeCap();
    if (!headBar().classList.contains("pulse")) {
      headBar().classList.toggle("on", show);
      document.documentElement.classList.toggle("cap-on", show);
    }
    headBar().querySelector(".cap-main").tabIndex = show ? 0 : -1;
  }
}
const scheduleHead = () => { if (!queued) queued = requestAnimationFrame(checkHead); };

// ------------------------------------------------------------ living background
export function setMood() {
  const ch = state.account?.day_change;
  document.documentElement.dataset.mood = ch > 0.005 ? "up" : ch < -0.005 ? "down" : "calm";
}

export function startShell() {
  startTips();
  document.addEventListener("nebula:copy", (e) => {
    const c = e.detail || {};
    if (!c.status || ["skipped", "failed"].includes(c.status)) return;
    const side = c.side === "sell" ? "Продажа" : "Копия";
    const oc = { yes: "Да", no: "Нет" }[String(c.outcome || "").toLowerCase()] || c.outcome || "";
    const amount = c.amount > 0 ? " · $" + Number(c.amount).toLocaleString("ru-RU", { maximumFractionDigits: 2 }) : "";
    capPulse(side + (c.who ? ": " + c.who : "") + (oc ? " · " + oc : "") + amount + (c.title ? " · " + c.title : ""));
  });
  addEventListener("popstate", closeCap);
  addEventListener("scroll", scheduleHead, { passive: true });
  addEventListener("resize", scheduleHead, { passive: true });
  document.addEventListener("nebula:session", setMood);
  setInterval(setMood, 15000);
  if (!document.querySelector(".nb-sky")) {
    const sky = document.createElement("div");
    sky.className = "nb-sky";
    sky.setAttribute("aria-hidden", "true");
    sky.innerHTML = "<i></i><i></i><i></i>";
    document.body.prepend(sky);
  }
  setMood();
}
