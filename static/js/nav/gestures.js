// Swipe on a row (M2), the sheet with three heights (N6), long press with a preview (M4), pull to refresh (M5).
// 1.41 (wave 4, П21): a part of ui-nav.js, which re-exports everything; import from there.
import { announce, icon, pageScope, pushLayer, render, sheetSwipe, toast } from "../core.js";
import { tbEsc } from "./bars.js";
import { coarse, haptic, noSwipe, phone } from "./shared.js";

// ------------------------------------------------------------------ M2 swipe on a row (1.36, UI Lab 6)
/**
 * A left swipe on a row of `host` matching `sel` slides its content (`part`, or the first child) and, past a third of
 * the row, calls onCommit(row). The row says what the swipe does in data-swipe-label; the same action always has a
 * visible button too, the swipe is only a shortcut. A swipe never opens the row's link.
 */
export function swipeRows(host, sel, onCommit, { part = null, label = "", right = null } = {}) {
  // 1.36: left swipe with the action word in the gap. 1.37 (UI Lab 7, S1): `right: { label, onCommit }` adds the
  // other side; a short swipe (past 64 px) leaves the row open on a real button, a long one (past 35%) acts at once.
  if (!host) return;
  host._swipeRows ||= new Set();
  if (host._swipeRows.has(sel)) return;
  host._swipeRows.add(sel);
  let t = null, lab = null, open = null;
  const parts = (row) => (part ? [...row.querySelectorAll(part)] : [row.firstElementChild].filter(Boolean));
  const side = (x) => (x > 0 ? right : { label, onCommit });
  const gap = (row, x, armed, tappable = false) => {
    if (!x || !side(x)?.label) { lab?.remove(); lab = null; return; }
    if (!lab) { lab = document.createElement("button"); lab.type = "button"; lab.className = "swipe-lab"; document.body.append(lab); }
    const r = row.getBoundingClientRect();
    lab.textContent = side(x).label;
    lab.classList.toggle("right", x > 0);
    lab.classList.toggle("armed", !!armed);
    lab.classList.toggle("tap", tappable);
    lab.tabIndex = tappable ? 0 : -1;
    lab.setAttribute("aria-hidden", tappable ? "false" : "true");
    Object.assign(lab.style, { top: r.top + "px", height: r.height + "px", left: (x > 0 ? r.left : r.right + x) + "px", width: Math.abs(x) + "px" });
    if (tappable) lab.onclick = () => { const o = open; shut(true); side(o.x).onCommit(o.row); haptic([12]); };
  };
  const put = (row, x, anim) => parts(row).forEach((el) => { el.style.transition = anim ? "transform var(--dur-2) var(--ease-spring)" : "none"; el.style.transform = x ? `translateX(${x}px)` : ""; });
  const shut = (anim = true) => {
    if (!open) return;
    const { row } = open;
    open = null;
    put(row, 0, anim);
    gap(row, 0);
    row.classList.remove("swiping", "swipe-armed");
    document.removeEventListener("pointerdown", outside, true);
    removeEventListener("scroll", onScroll, true);
  };
  const outside = (e) => { if (!lab?.contains(e.target)) shut(); };
  const onScroll = () => shut(false);
  host.addEventListener("touchstart", (e) => {
    t = null;
    if (e.touches.length !== 1) return;
    const row = e.target.closest?.(sel);
    if (!row || !host.contains(row) || noSwipe(e.target)) return;
    if (open && open.row !== row) shut();
    t = { row, x0: e.touches[0].clientX - (open?.row === row ? open.x : 0), y0: e.touches[0].clientY, dx: 0, lock: null };
  }, { passive: true });
  host.addEventListener("touchmove", (e) => {
    if (!t) return;
    const dx = e.touches[0].clientX - t.x0, dy = e.touches[0].clientY - t.y0;
    if (t.lock == null) {
      if (Math.abs(dx) < 10 && Math.abs(dy) < 10) return;
      t.lock = (dx < 0 || right) && Math.abs(dx) > Math.abs(dy) * 1.3 ? "x" : "y";
      if (t.lock === "x") t.row.classList.add("swiping");
    }
    if (t.lock !== "x") return;
    e.preventDefault();
    t.dx = right ? dx : Math.min(0, dx);
    put(t.row, t.dx);
    const armed = Math.abs(t.dx) > t.row.offsetWidth * 0.35;
    if (armed && !t.row.classList.contains("swipe-armed")) haptic([8]);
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
    const W = row.offsetWidth;
    if (Math.abs(dx) > W * 0.35 && side(dx)) {
      put(row, dx > 0 ? W : -W, true);
      gap(row, dx > 0 ? W : -W, true);
      haptic([12]);
      setTimeout(() => { put(row, 0, false); gap(row, 0); row.classList.remove("swiping", "swipe-armed"); side(dx).onCommit(row); }, 260);
    } else if (Math.abs(dx) > 64 && side(dx)) {
      const x = dx > 0 ? 116 : -116;
      open = { row, x };
      put(row, x, true);
      setTimeout(() => { if (open?.row === row) gap(row, x, false, true); }, 10);
      document.addEventListener("pointerdown", outside, true);
      addEventListener("scroll", onScroll, true);
    } else {
      put(row, 0, true);
      gap(row, 0);
      setTimeout(() => row.classList.remove("swiping", "swipe-armed"), 320);
    }
  };
  host.addEventListener("touchend", end, { passive: true });
  host.addEventListener("touchcancel", end, { passive: true });
}

// ------------------------------------------------------------------ N6 sheet with three heights
/** Peek, half and full heights for a sheet already shown at the bottom of a phone screen. */
export function detents(sheet, close, { grab = 46 } = {}) {
  const H = () => ({ peek: 160, half: Math.round(innerHeight * 0.62), full: Math.round(innerHeight * 0.94) });
  const set = (k) => { sheet.dataset.detent = k; sheet.style.maxHeight = H()[k] + "px"; };
  if (sheet._detents) { set("half"); return; }
  sheet._detents = true;
  set("half");
  let y0 = null, h0 = 0, moved = false, down = false, trail = [];
  sheet.addEventListener("pointerdown", (e) => {
    if (!sheet.classList.contains("sheet-open") || e.button !== 0 || !phone()) return;
    if (e.clientY - sheet.getBoundingClientRect().top > grab || e.target.closest("button, a, input, select")) return;
    y0 = e.clientY; h0 = sheet.offsetHeight; moved = false; down = false; trail = [[e.timeStamp, e.clientY]];
    sheet.setPointerCapture?.(e.pointerId);
    sheet.classList.add("dragging");
  });
  // 1.45.1: while the grab is held upward the page must not scroll the form instead (it took the touch and cancelled the pull)
  sheet.addEventListener("touchmove", (e) => { if (y0 != null && !down) e.preventDefault(); }, { passive: false });
  sheet.addEventListener("pointermove", (e) => {
    if (y0 == null) return;
    const dy = y0 - e.clientY, hs = H();
    // 1.45.1: a pull down belongs to the sheet's swipe (sheetSwipe: it follows the finger and closes); the grab only
    // grows the sheet up and switches heights on a tap
    if (dy < -5 && !moved) { down = true; return; }
    if (down) return;
    if (Math.abs(dy) > 5) moved = true;
    // 1.37 (UI Lab 7, S4): past the top the sheet resists like rubber instead of stopping dead
    let h = h0 + dy;
    if (h > hs.full) h = hs.full + (h - hs.full) * 0.22;
    sheet.style.maxHeight = Math.max(60, h) + "px";
    trail.push([e.timeStamp, e.clientY]);
    if (trail.length > 6) trail.shift();
  });
  const up = () => {
    if (y0 == null) return;
    y0 = null;
    sheet.classList.remove("dragging");
    if (down) return;
    if (!moved) {
      set(sheet.dataset.detent === "full" ? "half" : sheet.scrollHeight > H().half + 8 || sheet.dataset.detent === "peek" ? "full" : "half");
      return;
    }
    const h = sheet.offsetHeight, hs = H();
    // a quick flick decides by its direction: down from any height closes, up opens fully
    const [t0, ya] = trail[0], [t1, yb] = trail[trail.length - 1], v = (yb - ya) / Math.max(1, t1 - t0);
    if (v > 0.8) { close(); return; }
    if (v < -0.8) { set("full"); return; }
    // 1.45.1: pulled down by a quarter of its height (at most 140 px), the sheet goes — as every other sheet does
    if (h0 - h > Math.min(140, h0 * 0.25)) { close(); return; }
    set(Object.entries(hs).sort((a, b) => Math.abs(a[1] - h) - Math.abs(b[1] - h))[0][0]);
  };
  sheet.addEventListener("pointerup", up);
  sheet.addEventListener("pointercancel", up);
  sheet.addEventListener("sheet-closed", () => { sheet.style.maxHeight = ""; delete sheet.dataset.detent; });
}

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
  // 1.37 (H5): the figures of the row itself — what a quick look needs (ROI, wins, volume, last bet)
  const facts = trader ? [...el.querySelectorAll("td[data-label]")].filter((td) => !/Прибыль/.test(td.dataset.label))
    .map((td) => [td.dataset.label, (td.querySelector("b")?.textContent || td.textContent || "").trim().replace(/\s+/g, " ")]).filter(([, v]) => v && v !== "считается").slice(0, 4) : [];
  return { href, trader, title, img, star, wallet, sub, facts };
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
    ${m.facts?.length ? `<dl class="lp-facts">${m.facts.map(([k, v]) => `<div><dt>${tbEsc(k)}</dt><dd>${tbEsc(v)}</dd></div>`).join("")}</dl>` : ""}
    ${items.map(([k, ic, t]) => `<button type="button" role="menuitem" data-lp="${k}">${ic}<span>${t}</span></button>`).join("")}
    <p class="lp-tip">Не отпуская палец, ведите к действию и отпустите на нём</p>`;
  box.querySelector(".lp-head b").textContent = m.title;
  box.querySelector(".lp-head small").textContent = m.sub;
  document.body.append(box);
  const outside = (e) => { if (!box.contains(e.target)) close(); };
  const onKey = (e) => { if (e.key === "Escape") close(); };
  let doneLayer = null;
  const close = () => {
    if (!box.isConnected) return;
    doneLayer?.();
    document.removeEventListener("pointerdown", outside, true);
    document.removeEventListener("keydown", onKey);
    if (pop && box.matches(":popover-open")) box.hidePopover();
    box.remove();
    el.classList.remove("lp-lift");
  };
  sheetSwipe(box, close, { phoneOnly: false });   // 1.43: the card leaves when pulled down, like every other sheet
  doneLayer = pushLayer(close, box);   // 1.45: the phone's back closes the card (it listened to popstate itself before)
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
export function longPress() {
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
      t.slide = true;
      haptic([18]);
      lpMenu(el);
      const stop = (ev) => { ev.preventDefault(); ev.stopPropagation(); };
      el.addEventListener("click", stop, { capture: true, once: true });
      setTimeout(() => el.removeEventListener("click", stop, { capture: true }), 700);
    }, 480);
  }, { passive: true });
  // 1.37 (H5): while the finger that opened the card is still down, it highlights an action; lifting it there runs it
  let hot = null;
  const pick = (x, y) => {
    const it = document.elementFromPoint(x, y)?.closest?.(".lp-menu [data-lp]") || null;
    if (it !== hot) { hot?.classList.remove("lp-hot"); hot = it; if (hot) { hot.classList.add("lp-hot"); haptic([6]); } }
  };
  document.addEventListener("touchmove", (e) => { if (t?.slide) { e.preventDefault(); pick(e.touches[0].clientX, e.touches[0].clientY); } }, { passive: false });
  document.addEventListener("pointermove", (e) => { if (t && !t.fired && Math.hypot(e.clientX - t.x, e.clientY - t.y) > 9) cancel(); }, { passive: true });
  document.addEventListener("pointerup", () => {
    if (t && !t.fired) { cancel(); return; }
    if (t?.slide && hot) { const h = hot; hot = null; h.classList.remove("lp-hot"); setTimeout(() => h.click(), 0); }
    t = null;
  }, { passive: true });
  document.addEventListener("pointercancel", cancel, { passive: true });
  // the browser's own link menu would open at the same moment
  document.addEventListener("contextmenu", (e) => { if (e.target.closest?.(LP_TARGETS) && matchMedia("(pointer: coarse)").matches) e.preventDefault(); });
}

// ------------------------------------------------------------------ M5 pull to refresh (1.36)
// The page's own refresh (scope.update) instead of the browser reloading everything: the scroll, open details and
// the live stream stay; a page without one is drawn again in place. The browser's own pull is switched off on touch
// screens (overscroll-behavior), and an installed app has none at all.
export function pullToRefresh() {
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
    el.style.transition = anim ? "transform var(--dur-2) var(--ease-spring), opacity var(--dur-1) var(--ease)" : "none";
    el.style.transform = `translate(-50%, ${pull - 56}px) rotate(${pull * 2.2}deg)`;
    el.style.opacity = pull > 6 ? "1" : "0";
    el.style.setProperty("--p", Math.min(100, (pull / TRIGGER) * 100).toFixed(0));
    el.classList.toggle("ready", pull >= TRIGGER);
  };
  const blocked = (target) => {
    if (document.querySelector("dialog[open], .modal-back, .lp-menu, .dropdown.open, .sheet.open") || noSwipe(target)) return true;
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

// ------------------------------------------------------------------ 1.44: hold a control for its second meaning
/** Holding `el` (or anything matching `sel` inside it) for `ms` runs `onHold(target)` instead of the tap: the click that
 *  follows the lift is swallowed. A finger that moves is a scroll, not a hold. Keyboard: Shift+Enter does the same. */
export function holdTo(el, onHold, { sel = null, ms = 480, when = null } = {}) {
  if (!el || el._holdTo?.has(sel || "")) return;
  (el._holdTo ||= new Set()).add(sel || "");
  let t = null;
  const cancel = () => { if (t) { clearTimeout(t.timer); t.node.classList.remove("hold-press"); t = null; } };
  el.addEventListener("pointerdown", (e) => {
    const node = sel ? e.target.closest(sel) : el;
    if (!node || !el.contains(node) || e.button > 0 || (when && !when(node))) return;
    cancel();
    t = { node, x: e.clientX, y: e.clientY };
    node.classList.add("hold-press");
    t.timer = setTimeout(() => {
      const n = t?.node;
      cancel();
      if (!n) return;
      haptic([18]);
      // the click that comes with the lift — however long the finger stays — is not a tap
      const stop = (ev) => { ev.preventDefault(); ev.stopPropagation(); };
      n.addEventListener("click", stop, { capture: true, once: true });
      addEventListener("pointerup", () => setTimeout(() => n.removeEventListener("click", stop, { capture: true }), 60), { once: true, capture: true });
      onHold(n);
    }, ms);
  });
  el.addEventListener("pointermove", (e) => { if (t && Math.hypot(e.clientX - t.x, e.clientY - t.y) > 9) cancel(); });
  for (const k of ["pointerup", "pointercancel", "pointerleave"]) el.addEventListener(k, cancel);
  el.addEventListener("contextmenu", (e) => { const n = sel ? e.target.closest(sel) : el; if (n && (!when || when(n))) e.preventDefault(); });
  el.addEventListener("keydown", (e) => {
    const node = sel ? e.target.closest(sel) : el;
    if (node && e.key === "Enter" && e.shiftKey && (!when || when(node))) { e.preventDefault(); onHold(node); }
  });
}
