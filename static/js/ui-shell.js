// Interface shell (1.27.0), switched on once for the whole app:
//  - one kind of tooltip instead of the browser's title: glass, after a short pause, above the element (below when
//    there is no room); on a phone an info mark opens it with a tap;
//  - a compact page head: when the page title scrolls away, a slim bar under the top bar keeps the title and the
//    page's key figure ([data-head-figure]); a tap returns to the top;
//  - a living background: the nebula drifts slowly and leans green or red by the day's result of the account.
// Nothing moves when the system asks for reduced motion.
import { state } from "./core.js";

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
function startTips() {
  document.addEventListener("pointerover", (e) => {
    if (e.pointerType === "touch") return;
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
let bar = null, barShown = false, queued = 0;
function headBar() {
  if (bar) return bar;
  bar = document.createElement("button");
  bar.type = "button";
  bar.className = "nb-compact-head";
  bar.setAttribute("aria-label", "Наверх");
  bar.innerHTML = '<span class="ch-title"></span><span class="ch-fig"></span><span class="ch-up" aria-hidden="true">↑</span>';
  bar.tabIndex = -1;
  bar.addEventListener("click", () => scrollTo({ top: 0, behavior: reduce() ? "instant" : "smooth" }));
  document.body.append(bar);
  return bar;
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
    headBar().classList.toggle("on", show);
    headBar().tabIndex = show ? 0 : -1;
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
