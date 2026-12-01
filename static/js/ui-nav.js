// UI Lab 5 in the app (1.35.0): navigation and controls that are shared by every page.
//  - the dock: the phone menu becomes a glass dock with a round search; scrolling down shrinks it to a capsule of the
//    current section, scrolling up opens it again (N1);
//  - toolbar(scope, items): a floating set of the page's main actions above the dock instead of the old «+» (N5);
//  - tabs that follow the finger: a horizontal swipe over [data-swipe-pane] drags the tab and its highlight to the next
//    tab of [data-swipe-tabs] and opens it (N4);
//  - detents(sheet, close): a sheet with three heights — peek, half, full — that follows the finger; a tap on the grab
//    zone switches half ⇄ full, a pull below the peek closes it (N6);
//  - [data-scrub] switches can be led with a finger: the highlight rides under it and the item under the finger opens
//    when it is let go (C4);
//  - slideConfirm / holdConfirm: buying with a deliberate gesture on touch screens; Enter still works (C2);
//  - [data-until] counts down to a market's end every second; a market card's price flashes when it really changes (K6).
// Every gesture has a plain tap or key alternative; with «reduce motion» nothing slides.
import { announce, icon, pageScope, render, toast } from "./core.js";
import { glide } from "./ui-motion.js";

const phone = () => window.matchMedia?.("(max-width: 760px)").matches;
const coarse = () => window.matchMedia?.("(pointer: coarse)").matches;
const reduce = () => window.matchMedia?.("(prefers-reduced-motion: reduce)").matches;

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
function dock() {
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
const tbEsc = (s) => String(s).replace(/[&<>"']/g, (c) => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;" })[c]);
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
function swipeTabs() {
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
    if (!pane || scrollsSideways(e.target, pane.parentElement)) return;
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
      pane.style.transition = "transform .2s ease-out, opacity .2s ease-out";
      pane.style.transform = `translateX(${dx < 0 ? -40 : 40}%)`;
      pane.style.opacity = "0";
      document.documentElement.dataset.swipe = dx < 0 ? "next" : "prev";
      setTimeout(() => { nb.click(); setTimeout(() => { delete document.documentElement.dataset.swipe; }, 700); }, reduce() ? 0 : 170);
      return;
    }
    pane.style.transition = "transform .28s cubic-bezier(.2, .9, .3, 1.2), opacity .2s";
    pane.style.transform = "";
    pane.style.opacity = "";
    setTimeout(() => { pane.style.transition = ""; }, 300);
    dispatchEvent(new Event("resize"));
  };
  document.addEventListener("touchend", end, { passive: true });
  document.addEventListener("touchcancel", end, { passive: true });
}

// ------------------------------------------------------------------ M2 swipe on a row (1.36, UI Lab 6)
/**
 * A left swipe on a row of `host` matching `sel` slides its content (`part`, or the first child) and, past a third of
 * the row, calls onCommit(row). The row says what the swipe does in data-swipe-label; the same action always has a
 * visible button too, the swipe is only a shortcut. A swipe never opens the row's link.
 */
export function swipeRows(host, sel, onCommit, { part = null, label = "" } = {}) {
  if (!host) return;
  host._swipeRows ||= new Set();
  if (host._swipeRows.has(sel)) return;
  host._swipeRows.add(sel);
  let t = null, lab = null;
  const parts = (row) => (part ? [...row.querySelectorAll(part)] : [row.firstElementChild].filter(Boolean));
  // the action word fills the gap that opens on the right while the row slides left (works for table rows too)
  const gap = (row, x, armed) => {
    if (!label || !x) { lab?.remove(); lab = null; return; }
    if (!lab) { lab = document.createElement("div"); lab.className = "swipe-lab"; lab.setAttribute("aria-hidden", "true"); lab.textContent = label; document.body.append(lab); }
    const r = row.getBoundingClientRect();
    Object.assign(lab.style, { top: r.top + "px", height: r.height + "px", left: r.right + x + "px", width: -x + "px" });
    lab.classList.toggle("armed", !!armed);
  };
  const put = (row, x, anim) => parts(row).forEach((el) => { el.style.transition = anim ? "transform .32s cubic-bezier(.3, 1.2, .5, 1)" : "none"; el.style.transform = x ? `translateX(${x}px)` : ""; });
  host.addEventListener("touchstart", (e) => {
    t = null;
    if (e.touches.length !== 1) return;
    const row = e.target.closest?.(sel);
    if (!row || !host.contains(row)) return;
    if (label && !row.dataset.swipeLabel) row.dataset.swipeLabel = label;
    t = { row, x0: e.touches[0].clientX, y0: e.touches[0].clientY, dx: 0, lock: null };
  }, { passive: true });
  host.addEventListener("touchmove", (e) => {
    if (!t) return;
    const dx = e.touches[0].clientX - t.x0, dy = e.touches[0].clientY - t.y0;
    if (t.lock == null) {
      if (Math.abs(dx) < 10 && Math.abs(dy) < 10) return;
      t.lock = dx < 0 && Math.abs(dx) > Math.abs(dy) * 1.3 ? "x" : "y";
      if (t.lock === "x") t.row.classList.add("swiping");
    }
    if (t.lock !== "x") return;
    e.preventDefault();
    t.dx = Math.min(0, dx);
    put(t.row, t.dx);
    const armed = -t.dx > t.row.offsetWidth * 0.35;
    if (armed !== t.row.classList.contains("swipe-armed") && armed) haptic([8]);
    t.row.classList.toggle("swipe-armed", armed);
    gap(t.row, t.dx, armed);
  }, { passive: false });
  const end = () => {
    if (!t || t.lock !== "x") { t = null; return; }
    const { row, dx } = t;
    t = null;
    const stop = (ev) => { ev.preventDefault(); ev.stopPropagation(); };
    row.addEventListener("click", stop, { capture: true, once: true });
    setTimeout(() => row.removeEventListener("click", stop, { capture: true }), 400);
    const armed = -dx > row.offsetWidth * 0.35;
    if (armed) {
      put(row, -row.offsetWidth, true);
      gap(row, -row.offsetWidth, true);
      haptic([12]);
      setTimeout(() => { put(row, 0, false); gap(row, 0); row.classList.remove("swiping", "swipe-armed"); onCommit(row); }, 260);
    } else {
      put(row, 0, true);
      gap(row, 0);
      setTimeout(() => row.classList.remove("swiping", "swipe-armed"), 320);
    }
  };
  host.addEventListener("touchend", end, { passive: true });
  host.addEventListener("touchcancel", end, { passive: true });
}

// ------------------------------------------------------------------ M3 haptics (1.36): short, only at key moments
const HAPTIC_KEY = "nb:haptics";
export function hapticsOn() { try { return localStorage.getItem(HAPTIC_KEY) !== "off"; } catch { return true; } }
export function setHaptics(on) { try { localStorage.setItem(HAPTIC_KEY, on ? "on" : "off"); } catch { /* private mode */ } }
/** Vibrates with `pattern` (ms) on phones that can, when the person has not switched it off. */
export function haptic(pattern = [15]) {
  if (!hapticsOn() || !coarse() || typeof navigator === "undefined" || !navigator.vibrate) return false;
  try { return navigator.vibrate(pattern); } catch { return false; }
}

// ------------------------------------------------------------------ N6 sheet with three heights
/** Peek, half and full heights for a sheet already shown at the bottom of a phone screen. */
export function detents(sheet, close, { grab = 46 } = {}) {
  const H = () => ({ peek: 160, half: Math.round(innerHeight * 0.62), full: Math.round(innerHeight * 0.94) });
  const set = (k) => { sheet.dataset.detent = k; sheet.style.maxHeight = H()[k] + "px"; };
  if (sheet._detents) { set("half"); return; }
  sheet._detents = true;
  set("half");
  let y0 = null, h0 = 0, moved = false;
  sheet.addEventListener("pointerdown", (e) => {
    if (!sheet.classList.contains("sheet-open") || e.button !== 0 || !phone()) return;
    if (e.clientY - sheet.getBoundingClientRect().top > grab || e.target.closest("button, a, input, select")) return;
    y0 = e.clientY; h0 = sheet.offsetHeight; moved = false;
    sheet.setPointerCapture?.(e.pointerId);
    sheet.classList.add("dragging");
  });
  sheet.addEventListener("pointermove", (e) => {
    if (y0 == null) return;
    const dy = y0 - e.clientY;
    if (Math.abs(dy) > 5) moved = true;
    sheet.style.maxHeight = Math.max(60, Math.min(H().full, h0 + dy)) + "px";
  });
  const up = () => {
    if (y0 == null) return;
    y0 = null;
    sheet.classList.remove("dragging");
    if (!moved) {
      set(sheet.dataset.detent === "full" ? "half" : sheet.scrollHeight > H().half + 8 || sheet.dataset.detent === "peek" ? "full" : "half");
      return;
    }
    const h = sheet.offsetHeight, hs = H();
    if (h < hs.peek - 50) { close(); return; }
    set(Object.entries(hs).sort((a, b) => Math.abs(a[1] - h) - Math.abs(b[1] - h))[0][0]);
  };
  sheet.addEventListener("pointerup", up);
  sheet.addEventListener("pointercancel", up);
  sheet.addEventListener("sheet-closed", () => { sheet.style.maxHeight = ""; delete sheet.dataset.detent; });
}

// ------------------------------------------------------------------ C4 scrubbing a switch
function scrubber() {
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

// ------------------------------------------------------------------ C2 deliberate gestures for money
/**
 * On a touch screen the button becomes a track: drag the round handle to the end to confirm. A tap on the handle only
 * reminds to drag it; Enter and Space on the handle confirm at once. The original button stays in the page (hidden)
 * and is clicked on confirmation, so its own handler does the work.
 */
export function slideConfirm(btn, label) {
  if (!btn || !coarse() || btn.dataset.slide) return;
  btn.dataset.slide = "1";
  const wrap = document.createElement("div");
  wrap.className = "slide-go" + (btn.disabled ? " off" : "");
  wrap.innerHTML = `<i class="sg-fill" aria-hidden="true"></i><span class="sg-lbl">${tbEsc(label || btn.textContent.trim())}</span>
    <button type="button" class="sg-th" aria-label="${tbEsc((label || btn.textContent.trim()) + ": протяните вправо или нажмите Enter")}" ${btn.disabled ? "disabled" : ""}>${icon("right", 18)}</button>`;
  btn.before(wrap);
  btn.classList.add("sg-hidden");
  const th = wrap.querySelector(".sg-th"), fill = wrap.querySelector(".sg-fill"), lbl = wrap.querySelector(".sg-lbl");
  const max = () => wrap.clientWidth - th.offsetWidth - 8;
  let x0 = 0, x = 0, on = false;
  const pos = (v, anim) => {
    x = Math.max(0, Math.min(max(), v));
    th.style.transition = fill.style.transition = anim ? "transform .3s cubic-bezier(.3, 1.3, .5, 1), width .3s cubic-bezier(.3, 1.3, .5, 1)" : "none";
    th.style.transform = `translateX(${x}px)`;
    fill.style.width = x + th.offsetWidth / 2 + 4 + "px";
  };
  const first = lbl.textContent;
  const go = () => {
    pos(max(), true);
    haptic([18]);
    wrap.classList.add("done");
    lbl.textContent = "Отправляем…";
    btn.click();
    // a refused order gives the button back: the handle returns to the start
    const check = (n) => setTimeout(() => {
      if (!btn.isConnected || btn.classList.contains("is-done")) return;
      if (!btn.disabled && !btn.classList.contains("is-loading")) { wrap.classList.remove("done"); lbl.textContent = first; pos(0, true); return; }
      if (n < 30) check(n + 1);
    }, 400);
    check(0);
  };
  th.addEventListener("pointerdown", (e) => { if (th.disabled) return; on = true; x0 = e.clientX - x; th.setPointerCapture?.(e.pointerId); });
  th.addEventListener("pointermove", (e) => { if (on) pos(e.clientX - x0); });
  const up = () => {
    if (!on) return;
    on = false;
    if (x > max() * 0.9) return go();
    if (x < 6) { wrap.classList.add("nudge"); setTimeout(() => wrap.classList.remove("nudge"), 600); }
    pos(0, true);
  };
  th.addEventListener("pointerup", up);
  th.addEventListener("pointercancel", up);
  th.addEventListener("keydown", (e) => { if (e.key === "Enter" || e.key === " ") { e.preventDefault(); go(); } });
}

/** On a touch screen a submit button confirms only after being held for 1.2 s; Enter in the form still submits. */
export function holdConfirm(btn) {
  if (!btn || !coarse() || btn.dataset.hold) return;
  btn.dataset.hold = "1";
  btn.classList.add("hold-btn", "nb-hold");
  const text = btn.textContent.trim();
  btn.innerHTML = `<i class="hold-fill" aria-hidden="true"></i><span>Удерживайте: ${tbEsc(text.toLowerCase())}</span>`;
  let t = 0, ok = false;
  // a pointer click needs the hold; Enter in the form and keys on the button (detail 0) submit at once
  btn.addEventListener("click", (e) => { if (!ok && e.detail > 0) { e.preventDefault(); e.stopPropagation(); } ok = false; }, true);
  const start = (e) => {
    if (btn.disabled || e.button > 0) return;
    btn.classList.add("holding");
    t = setTimeout(() => { btn.classList.remove("holding"); ok = true; haptic([18]); btn.form ? btn.form.requestSubmit(btn) : btn.click(); }, 1200);
  };
  const stop = () => { clearTimeout(t); btn.classList.remove("holding"); };
  btn.addEventListener("pointerdown", start);
  ["pointerup", "pointerleave", "pointercancel"].forEach((k) => btn.addEventListener(k, stop));
}

// ------------------------------------------------------------------ K6 countdown and price flash
const pad = (n) => String(n).padStart(2, "0");
export function untilText(ts) {
  const left = Math.round(ts - Date.now() / 1000);
  if (!(left > 0)) return "решается";
  const d = Math.floor(left / 86400), h = Math.floor((left % 86400) / 3600), m = Math.floor((left % 3600) / 60), s = left % 60;
  return `итог через ${d ? d + " д " : ""}${pad(h)}:${pad(m)}:${pad(s)}`;
}
function ticker() {
  setInterval(() => {
    if (document.hidden) return;
    document.querySelectorAll("[data-until]").forEach((n) => { const v = untilText(Number(n.dataset.until)); if (n.textContent !== v) n.textContent = v; });
  }, 1000);
  // a card's price flashes green or red once when it really changes (an equal re-render does nothing)
  if (typeof MutationObserver === "undefined") return;
  new MutationObserver((records) => {
    if (reduce()) return;
    for (const r of records) {
      const el = r.target, was = Number(r.oldValue), now = Number(el.getAttribute("data-pay"));
      if (!(was > 0) || !(now > 0) || Math.abs(now - was) < 0.0049) continue;
      el.classList.remove("fl-up", "fl-down");
      void el.offsetWidth;
      el.classList.add(now > was ? "fl-up" : "fl-down");
      setTimeout(() => el.classList.remove("fl-up", "fl-down"), 650);
    }
  }).observe(document.body, { subtree: true, attributes: true, attributeOldValue: true, attributeFilter: ["data-pay"] });
}

export function startNav() {
  document.addEventListener("nebula:haptic", (e) => haptic(e.detail || [15]));
  longPress();
  pullToRefresh();
  dock();
  swipeTabs();
  scrubber();
  ticker();
}
export { glide };

// ------------------------------------------------------------------ M4 long press (1.36): a preview with actions
// Holding a market card or a trader row for half a second opens a small card: what it is, and what can be done
// with it right there (open, favourite, copy, share). A tap still opens the thing as before; the browser's own
// link menu is replaced only on these elements and only on a touch screen.
const LP_TARGETS = ".mcard, tr[data-key]:has(.trader-cell), .pass[data-key]";
function lpModel(el) {
  const link = el.querySelector("h3 a, a.trader-cell, .pass-links a, a[href]");
  const href = link?.getAttribute("href") || "";
  const trader = /^\/traders\/0x/i.test(href);
  const title = (el.querySelector("h3, .trader-cell b, .pass-name, b")?.textContent || "").trim();
  const img = el.querySelector("img")?.getAttribute("src") || "";
  const star = el.querySelector("[data-star]");
  const wallet = trader ? href.split("/").pop() : "";
  const sub = trader ? (el.querySelector(".tr-res b")?.textContent || "").trim() : (el.querySelector(".mc-foot span")?.textContent || "").trim();
  return { href, trader, title, img, star, wallet, sub };
}
function lpMenu(el) {
  const m = lpModel(el);
  if (!m.href) return;
  document.querySelector(".lp-menu")?.remove();
  const box = document.createElement("div");
  box.className = "lp-menu";
  box.setAttribute("role", "menu");
  box.setAttribute("aria-label", m.title);
  // a manual popover: «auto» would close at once on the very finger lift that opened it
  const pop = "popover" in HTMLElement.prototype;
  if (pop) box.setAttribute("popover", "manual");
  const starOn = m.star?.classList.contains("on");
  const items = [
    ["open", icon("right", 16), m.trader ? "Открыть профиль" : "Открыть рынок"],
    m.star ? ["star", icon("star", 16), starOn ? "Убрать из избранного" : "В избранное"] : null,
    m.trader ? ["copy", icon("copy", 16), "Копировать сделки"] : null,
    ["share", icon("ext", 16), navigator.share ? "Поделиться" : "Копировать ссылку"],
  ].filter(Boolean);
  box.innerHTML = `<div class="lp-head">${m.img ? `<img src="${m.img}" alt="" width="40" height="40">` : ""}<span><b></b><small></small></span></div>
    ${items.map(([k, ic, t]) => `<button type="button" role="menuitem" data-lp="${k}">${ic}<span>${t}</span></button>`).join("")}`;
  box.querySelector(".lp-head b").textContent = m.title;
  box.querySelector(".lp-head small").textContent = m.sub;
  document.body.append(box);
  const outside = (e) => { if (!box.contains(e.target)) close(); };
  const onKey = (e) => { if (e.key === "Escape") close(); };
  const close = () => {
    document.removeEventListener("pointerdown", outside, true);
    document.removeEventListener("keydown", onKey);
    removeEventListener("popstate", close);
    if (pop && box.matches(":popover-open")) box.hidePopover();
    box.remove();
    el.classList.remove("lp-lift");
  };
  box.addEventListener("click", async (e) => {
    const b = e.target.closest("[data-lp]");
    if (!b) return;
    const k = b.dataset.lp, url = new URL(m.href, location.origin).href;
    close();
    if (k === "open") link(m.href);
    if (k === "star") m.star.click();
    if (k === "copy") link(`/copy-trading/new?leader=${m.wallet}`);
    if (k === "share") {
      if (navigator.share) navigator.share({ title: m.title, url }).catch(() => {});
      else navigator.clipboard?.writeText(url).then(() => toast("Ссылка скопирована", "good"), () => {});
    }
  });
  if (pop) box.showPopover();
  else box.classList.add("lp-open");
  // closes on the next touch outside it (not on the lift of the finger that opened it), on Escape and on Back
  setTimeout(() => {
    document.addEventListener("pointerdown", outside, true);
    document.addEventListener("keydown", onKey);
    addEventListener("popstate", close);
  }, 0);
  el.classList.add("lp-lift");
  box.querySelector("[data-lp]")?.focus({ preventScroll: true });
}
function link(href) {
  // through the router: a click on a temporary link inside the page
  const a = document.createElement("a");
  a.href = href;
  a.hidden = true;
  document.querySelector("#main")?.append(a);
  a.click();
  a.remove();
}
function longPress() {
  if (!coarse()) return;
  let t = null;
  const cancel = () => { if (t) { clearTimeout(t.timer); t.el.classList.remove("lp-press"); t = null; } };
  document.addEventListener("pointerdown", (e) => {
    if (e.pointerType !== "touch") return;
    const el = e.target.closest?.(LP_TARGETS);
    if (!el || e.target.closest("[data-star], .mc-btn, .mc-row a, input, button.pass-in")) return;
    cancel();
    t = { el, x: e.clientX, y: e.clientY, fired: false };
    el.classList.add("lp-press");
    t.timer = setTimeout(() => {
      if (!t) return;
      t.fired = true;
      el.classList.remove("lp-press");
      haptic([18]);
      lpMenu(el);
      const stop = (ev) => { ev.preventDefault(); ev.stopPropagation(); };
      el.addEventListener("click", stop, { capture: true, once: true });
      setTimeout(() => el.removeEventListener("click", stop, { capture: true }), 700);
    }, 480);
  }, { passive: true });
  document.addEventListener("pointermove", (e) => { if (t && !t.fired && Math.hypot(e.clientX - t.x, e.clientY - t.y) > 9) cancel(); }, { passive: true });
  document.addEventListener("pointerup", () => { if (t && !t.fired) cancel(); else t = null; }, { passive: true });
  document.addEventListener("pointercancel", cancel, { passive: true });
  // the browser's own link menu would open at the same moment
  document.addEventListener("contextmenu", (e) => { if (e.target.closest?.(LP_TARGETS) && matchMedia("(pointer: coarse)").matches) e.preventDefault(); });
}

// ------------------------------------------------------------------ M5 pull to refresh (1.36)
// The page's own refresh (scope.update) instead of the browser reloading everything: the scroll, open details and
// the live stream stay; a page without one is drawn again in place. The browser's own pull is switched off on touch
// screens (overscroll-behavior), and an installed app has none at all.
function pullToRefresh() {
  if (!coarse()) return;
  const el = document.createElement("div");
  el.className = "ptr";
  el.setAttribute("aria-hidden", "true");
  el.setAttribute("data-ui-own", "");
  el.innerHTML = `<svg viewBox="0 0 40 40" width="40" height="40"><circle class="ptr-track" cx="20" cy="20" r="14"/><circle class="ptr-arc" cx="20" cy="20" r="14" pathLength="100"/><path class="ptr-arrow" d="M20 13v12m-5-5 5 5 5-5"/></svg>`;
  document.body.append(el);
  let t = null, busy = false;
  const TRIGGER = 72;
  const set = (pull, anim) => {
    el.style.transition = anim ? "transform .35s cubic-bezier(.2, 1.1, .3, 1), opacity .25s ease" : "none";
    el.style.transform = `translate(-50%, ${pull - 56}px) rotate(${pull * 2.2}deg)`;
    el.style.opacity = pull > 6 ? "1" : "0";
    el.style.setProperty("--p", Math.min(100, (pull / TRIGGER) * 100).toFixed(0));
    el.classList.toggle("ready", pull >= TRIGGER);
  };
  const blocked = (target) => {
    if (document.querySelector("dialog[open], .modal-back, .lp-menu, .dropdown.open, .sheet.open")) return true;
    for (let n = target; n && n !== document.body; n = n.parentElement) {
      if (n.scrollTop > 0 || n.matches?.("input, textarea, select, [data-scrub], .apo-curve, canvas, .rc-wrap")) return true;
    }
    return false;
  };
  document.addEventListener("touchstart", (e) => {
    t = null;
    if (busy || e.touches.length !== 1 || (document.scrollingElement?.scrollTop || 0) > 0 || blocked(e.target)) return;
    t = { y0: e.touches[0].clientY, x0: e.touches[0].clientX, pull: 0, lock: null };
  }, { passive: true });
  document.addEventListener("touchmove", (e) => {
    if (!t) return;
    const dy = e.touches[0].clientY - t.y0, dx = e.touches[0].clientX - t.x0;
    if (t.lock == null && (Math.abs(dy) > 8 || Math.abs(dx) > 8)) t.lock = dy > 0 && Math.abs(dy) > Math.abs(dx) * 1.2 ? "y" : "no";
    if (t.lock !== "y") return;
    const before = t.pull;
    t.pull = Math.max(0, Math.min(120, dy * 0.5));
    if (before < TRIGGER && t.pull >= TRIGGER) haptic([8]);
    set(t.pull, false);
  }, { passive: true });
  const end = async () => {
    if (!t) return;
    const { pull } = t;
    t = null;
    if (pull < TRIGGER) { set(0, true); return; }
    busy = true;
    el.classList.add("spin");
    set(TRIGGER - 6, true);
    announce("Обновляем страницу…");
    const started = performance.now();
    try {
      const main = document.querySelector("#main");
      const scope = main ? pageScope(main) : null;
      if (scope?.refreshable) await scope.update();
      else render({ keepScroll: true });
    } catch { /* the page shows its own error */ }
    await new Promise((r) => setTimeout(r, Math.max(0, 450 - (performance.now() - started))));
    el.classList.remove("spin", "ready");
    set(0, true);
    announce("Страница обновлена");
    busy = false;
  };
  document.addEventListener("touchend", end, { passive: true });
  document.addEventListener("touchcancel", () => { if (t) { t = null; set(0, true); } }, { passive: true });
}
