// The dock (N1), the page toolbar (N5), tabs that follow the finger (N4), scrubbing a switch (C4), the summary that shrinks while the page scrolls (R6).
// 1.41 (wave 4, П21): a part of ui-nav.js, which re-exports everything; import from there.
import { icon } from "../core.js";
import { noSwipe, phone, reduce } from "./shared.js";
import { holdTo } from "./gestures.js";

// ------------------------------------------------------------------ N1 dock
// 1.36: the dock changes its width smoothly. «Stretched to the edge» and «as wide as its content» cannot be animated
// one into the other, so both widths are measured and the width itself slides between them; when it has arrived the
// stylesheet takes over again (and follows a turn of the phone).
let measure = null;
function textWidth(text, font) {
  measure ||= document.createElement("canvas").getContext("2d");
  measure.font = font;
  return measure.measureText(text).width;
}
function miniWidth(bar) {
  const cur = bar.querySelector(":scope > .cur");
  if (!cur) return 0;
  const label = cur.querySelector("span")?.textContent || "";
  const ff = getComputedStyle(cur).fontFamily;
  return Math.ceil(20 + 8 + textWidth(label, `650 13px ${ff}`) + 36 + 14);
}
function setMini(bar, on) {
  if (on === bar.classList.contains("mini")) return;
  clearTimeout(bar._resize);
  clearTimeout(bar._settle);
  const from = bar.getBoundingClientRect().width;
  const search = document.querySelector(".dock-search");
  const fullW = innerWidth - bar.getBoundingClientRect().left - (search ? search.offsetWidth + 18 : 10);
  const to = on ? miniWidth(bar) : fullW;
  if (reduce() || !to || !phone()) {
    bar.classList.toggle("mini", on);
    document.documentElement.classList.toggle("dock-mini", on);
    bar.style.removeProperty("width");
    bar.style.removeProperty("right");
    bar._resize = setTimeout(() => dispatchEvent(new Event("resize")), 40);
    return;
  }
  bar.style.setProperty("right", "auto", "important");
  bar.style.setProperty("width", from + "px", "important");
  bar.getBoundingClientRect();
  bar.classList.toggle("mini", on);
  document.documentElement.classList.toggle("dock-mini", on);
  bar.style.setProperty("width", to + "px", "important");
  bar._settle = setTimeout(() => {
    if (!on) { bar.style.removeProperty("width"); bar.style.removeProperty("right"); }
    dispatchEvent(new Event("resize"));
  }, 520);
}
export function dock() {
  if (!document.querySelector(".dock-search")) {
    const s = document.createElement("button");
    s.type = "button";
    s.className = "dock-search";
    s.setAttribute("data-palette", "");
    s.setAttribute("aria-label", "Поиск рынков и трейдеров");
    s.innerHTML = icon("search", 21);
    document.body.append(s);
  }
  let lastY = scrollY;
  addEventListener("scroll", () => {
    const bar = document.querySelector("#mobile");
    const y = scrollY, d = y - lastY;
    if (!bar || Math.abs(d) < 8) return;
    lastY = y;
    if (!phone()) return setMini(bar, false);
    setMini(bar, d > 0 && y > 160 && !!bar.querySelector(":scope > .cur") && !document.querySelector("dialog[open], .ticket.sheet-open"));
  }, { passive: true });
  // a tap on the shrunk dock opens it instead of reloading the current section
  document.addEventListener("click", (e) => {
    const bar = e.target.closest?.("#mobile.mini");
    if (!bar) return;
    e.preventDefault();
    e.stopPropagation();
    setMini(bar, false);
  }, true);
  addEventListener("popstate", () => { const bar = document.querySelector("#mobile"); if (bar) setMini(bar, false); });
}

// ------------------------------------------------------------------ N5 toolbar
let tbOwner = null;
export const tbEsc = (s) => String(s).replace(/[&<>"']/g, (c) => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;" })[c]);
/**
 * Shows the page's main actions above the dock on a phone. `items`: [{ html, cls, aria, href, onClick }].
 * The set belongs to the page scope: it goes away with the page. Calling again replaces the set; the width flows.
 */
export function toolbar(scope, items = []) {
  let el = document.querySelector(".nb-toolbar");
  if (!el) {
    el = document.createElement("div");
    el.className = "nb-toolbar";
    el.setAttribute("role", "toolbar");
    el.setAttribute("aria-label", "Действия страницы");
    el.hidden = true;
    document.body.append(el);
    el.addEventListener("click", (e) => {
      const b = e.target.closest("[data-i]");
      const it = b && el._items?.[Number(b.dataset.i)];
      if (it?.onClick) { e.preventDefault(); it.onClick(b); }
    });
    // 1.44: an item with `onHold` has a second meaning under a held finger (the pause button: pause for a while)
    holdTo(el, (b) => el._items?.[Number(b.dataset.i)]?.onHold?.(b), { sel: "[data-i]", when: (b) => !!el._items?.[Number(b.dataset.i)]?.onHold });
  }
  const sig = JSON.stringify(items.map((it) => [it.html, it.cls, it.href]));
  tbOwner = scope;
  el._items = items;
  if (el._sig !== sig) {
    el._sig = sig;
    const was = el.hidden ? 0 : el.offsetWidth;
    el.innerHTML = `<div class="tb-in">${items.map((it, i) => it.href
      ? `<a class="tb-b ${it.cls || ""}" href="${tbEsc(it.href)}" data-i="${i}"${it.aria ? ` aria-label="${tbEsc(it.aria)}"` : ""} ${it.attrs || ""}>${it.html}</a>`
      : `<button type="button" class="tb-b ${it.cls || ""}" data-i="${i}"${it.aria ? ` aria-label="${tbEsc(it.aria)}"` : ""} ${it.attrs || ""}>${it.html}</button>`).join("")}</div>`;
    const appearing = el.hidden && items.length;
    el.hidden = !items.length;
    if (appearing && !reduce()) { el.classList.remove("tb-in-anim"); void el.offsetWidth; el.classList.add("tb-in-anim"); }
    if (was && !reduce() && items.length) {
      el.style.width = "auto";
      const w = el.offsetWidth;
      el.style.width = was + "px";
      el.getBoundingClientRect();
      el.style.width = w + "px";
      clearTimeout(el._t);
      el._t = setTimeout(() => { el.style.width = ""; }, 420);
    }
  }
  document.body.classList.toggle("has-toolbar", items.length > 0);
  scope?.onDispose?.(() => {
    if (tbOwner !== scope) return;
    tbOwner = null;
    el.hidden = true;
    el._sig = "";
    document.body.classList.remove("has-toolbar");
  });
}

// ------------------------------------------------------------------ N4 tabs that follow the finger
function scrollsSideways(node, stop) {
  for (let n = node; n && n !== stop; n = n.parentElement) {
    if (n.matches?.("input, textarea, select, [contenteditable], .no-swipe, .apo-bets.stack:not(.fan)")) return true;
    const o = getComputedStyle(n).overflowX;
    if ((o === "auto" || o === "scroll") && n.scrollWidth > n.clientWidth + 2) return true;
  }
  return false;
}
export function swipeTabs() {
  let t = null;
  const tabsOf = (pane) => pane.closest("#main")?.querySelector("[data-swipe-tabs]");
  const neighbours = (tabs) => {
    const links = [...tabs.querySelectorAll(":scope > a, :scope > button")];
    const i = links.findIndex((a) => a.classList.contains("cur"));
    return { links, i, prev: links[i - 1], next: links[i + 1] };
  };
  document.addEventListener("touchstart", (e) => {
    t = null;
    if (e.touches.length !== 1 || !phone()) return;
    const pane = e.target.closest?.("[data-swipe-pane]");
    if (!pane || noSwipe(e.target) || scrollsSideways(e.target, pane.parentElement)) return;
    const tabs = tabsOf(pane);
    if (!tabs) return;
    t = { pane, tabs, x0: e.touches[0].clientX, y0: e.touches[0].clientY, at: performance.now(), dx: 0, lock: null, ...neighbours(tabs) };
  }, { passive: true });
  document.addEventListener("touchmove", (e) => {
    if (!t) return;
    const dx = e.touches[0].clientX - t.x0, dy = e.touches[0].clientY - t.y0;
    if (t.lock == null) {
      if (Math.abs(dx) < 10 && Math.abs(dy) < 10) return;
      t.lock = Math.abs(dx) > Math.abs(dy) * 1.4 ? "x" : "y";
      if (t.lock === "x") t.pane.classList.add("swiping");
    }
    if (t.lock !== "x") return;
    e.preventDefault();
    const nb = dx < 0 ? t.next : t.prev;
    t.dx = nb ? dx : dx * 0.25;
    if (!reduce()) {
      t.pane.style.transform = `translateX(${t.dx * 0.9}px)`;
      t.pane.style.opacity = String(1 - Math.min(0.5, Math.abs(t.dx) / innerWidth * 0.6));
    }
    const ind = t.tabs.querySelector(":scope > .seg-ind"), cur = t.links[t.i];
    if (ind && cur && nb) {
      const k = Math.min(1, Math.abs(dx) / (innerWidth * 0.55));
      ind.classList.add("still");
      ind.style.transform = `translate(${cur.offsetLeft + (nb.offsetLeft - cur.offsetLeft) * k}px, ${cur.offsetTop}px)`;
      ind.style.width = cur.offsetWidth + (nb.offsetWidth - cur.offsetWidth) * k + "px";
    }
  }, { passive: false });
  const end = () => {
    if (!t || t.lock !== "x") { t = null; return; }
    const { pane, tabs, dx } = t, nb = dx < 0 ? t.next : t.prev;
    const fast = Math.abs(dx) / Math.max(1, performance.now() - t.at) > 0.5;
    t = null;
    pane.classList.remove("swiping");
    const ind = tabs.querySelector(":scope > .seg-ind");
    ind?.classList.remove("still");
    if (nb && (Math.abs(dx) > innerWidth * 0.28 || (fast && Math.abs(dx) > 40))) {
      pane.style.transition = "transform var(--dur-1) var(--ease-in), opacity var(--dur-1) var(--ease-in)";
      pane.style.transform = `translateX(${dx < 0 ? -40 : 40}%)`;
      pane.style.opacity = "0";
      document.documentElement.dataset.swipe = dx < 0 ? "next" : "prev";
      setTimeout(() => { nb.click(); setTimeout(() => { delete document.documentElement.dataset.swipe; }, 700); }, reduce() ? 0 : 170);
      return;
    }
    pane.style.transition = "transform var(--dur-2) var(--ease-spring), opacity var(--dur-1) var(--ease)";
    pane.style.transform = "";
    pane.style.opacity = "";
    setTimeout(() => { pane.style.transition = ""; }, 300);
    dispatchEvent(new Event("resize"));
  };
  document.addEventListener("touchend", end, { passive: true });
  document.addEventListener("touchcancel", end, { passive: true });
}

// ------------------------------------------------------------------ C4 scrubbing a switch
export function scrubber() {
  let s = null, swallow = false;
  const items = (box) => [...box.querySelectorAll(":scope > a, :scope > button")];
  const under = (box, x) => items(box).find((b) => { const r = b.getBoundingClientRect(); return x >= r.left && x <= r.right; });
  document.addEventListener("pointerdown", (e) => {
    const box = e.target.closest?.("[data-scrub]");
    if (!box || e.button !== 0) return;
    s = { box, x0: e.clientX, on: false, id: e.pointerId };
  });
  document.addEventListener("pointermove", (e) => {
    if (!s || e.pointerId !== s.id) return;
    if (!s.on) {
      if (Math.abs(e.clientX - s.x0) < 8) return;
      s.on = true;
      s.box.classList.add("scrubbing");
      try { s.box.setPointerCapture(e.pointerId); } catch { /* the pointer is gone */ }
    }
    const ind = s.box.querySelector(":scope > .seg-ind"), r = s.box.getBoundingClientRect(), b = under(s.box, e.clientX);
    items(s.box).forEach((x) => x.classList.toggle("scrub-over", x === b));
    if (ind && b) {
      ind.classList.add("still");
      const w = b.offsetWidth;
      ind.style.width = w + "px";
      ind.style.transform = `translate(${Math.max(0, Math.min(r.width - w, e.clientX - r.left - w / 2))}px, ${b.offsetTop}px)`;
    }
  });
  const up = (e) => {
    if (!s || e.pointerId !== s.id) return;
    const { box, on } = s;
    s = null;
    if (!on) return;
    box.classList.remove("scrubbing");
    box.querySelector(":scope > .seg-ind")?.classList.remove("still");
    const b = under(box, e.clientX) || box.querySelector(".scrub-over");
    items(box).forEach((x) => x.classList.remove("scrub-over"));
    swallow = true;
    setTimeout(() => { swallow = false; }, 0);
    if (b && !b.classList.contains("cur") && !b.classList.contains("on")) b.click();
    else dispatchEvent(new Event("resize"));
  };
  document.addEventListener("pointerup", up);
  document.addEventListener("pointercancel", up);
  // the click that ends a scrub is not a second choice
  document.addEventListener("click", (e) => { if (swallow && e.isTrusted && e.target.closest?.("[data-scrub]")) { e.preventDefault(); e.stopPropagation(); } }, true);
}

// ------------------------------------------------------------------ R6 the summary shrinks while the page scrolls (1.37)
// Where CSS scroll-driven animations exist the browser does it (nebula-seven.css); elsewhere a class at 90 px.
export function shrinkOnScroll() {
  if (CSS.supports?.("animation-timeline: scroll()")) return;
  let on = null, raf = 0;
  addEventListener("scroll", () => {
    if (raf) return;
    raf = requestAnimationFrame(() => {
      raf = 0;
      const v = scrollY > 90;
      if (v !== on) { on = v; document.documentElement.classList.toggle("scrolled-head", v); }
    });
  }, { passive: true });
}
