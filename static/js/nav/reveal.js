// A card flows into its page (R2), «показать ещё N строк» (R4), dots under a rail (S5), a trader's card on hover (O6).
// 1.41 (wave 4, П21): a part of ui-nav.js, which re-exports everything; import from there.
import { icon, pushLayer } from "../core.js";
import { tbEsc } from "./bars.js";
import { reduce } from "./shared.js";

// ------------------------------------------------------------------ R2 card → page (1.37, UI Lab 7)
// A tap on a market card remembers its picture; when the event page appears, the picture flows into the page's own
// (View Transitions API). Only the main object moves; without the API or with «reduce motion» the page just appears.
let morph = null;
export function morphFrom(el) { morph = el ? { el, at: Date.now() } : null; }
/** Runs `swap` (which puts the new page on screen) inside a view transition when a fresh card picture is waiting. */
export function morphSwap(swap, root) {
  const m = morph;
  morph = null;
  const ok = m && Date.now() - m.at < 4000 && m.el.isConnected && document.startViewTransition && !matchMedia("(prefers-reduced-motion: reduce)").matches;
  if (!ok) { swap(); return false; }
  m.el.style.viewTransitionName = "nb-hero";
  const t = document.startViewTransition(() => {
    swap();
    m.el.style.viewTransitionName = "";
    const dst = root.querySelector(".ev-img");
    if (dst) dst.style.viewTransitionName = "nb-hero";
  });
  t.finished.finally(() => root.querySelector(".ev-img")?.style.removeProperty("view-transition-name")).catch(() => {});
  return true;
}

// ------------------------------------------------------------------ R4 «показать полностью» (1.37)
// A long text shows three lines and how many more there are; the button opens the rest smoothly.
export function clampMore(root) {
  for (const box of root.querySelectorAll("[data-clamp]:not([data-clamp-ready])")) {
    box.setAttribute("data-clamp-ready", "");
    const btn = box.nextElementSibling?.matches?.(".more-btn") ? box.nextElementSibling : null;
    if (!btn) continue;
    const lh = parseFloat(getComputedStyle(box).lineHeight) || 21;
    const hidden = () => { box.classList.remove("clamped"); const full = box.scrollHeight; box.classList.add("clamped"); return Math.max(0, Math.round((full - box.clientHeight) / lh)); };
    const n = hidden();
    if (!n) { box.classList.remove("clamped"); btn.hidden = true; continue; }
    const word = (k) => (k % 10 === 1 && k % 100 !== 11 ? "строку" : k % 10 >= 2 && k % 10 <= 4 && (k % 100 < 10 || k % 100 >= 20) ? "строки" : "строк");
    btn.textContent = `Показать ещё ${n} ${word(n)}`;
    btn.setAttribute("aria-expanded", "false");
    btn.onclick = () => {
      const h0 = box.clientHeight, open = box.classList.contains("clamped");
      box.classList.toggle("clamped");
      const h1 = box.clientHeight;
      if (!matchMedia("(prefers-reduced-motion: reduce)").matches) box.animate([{ height: h0 + "px" }, { height: h1 + "px" }], { duration: 380, easing: "cubic-bezier(.05, .7, .1, 1)" });
      btn.textContent = open ? "Свернуть" : `Показать ещё ${n} ${word(n)}`;
      btn.setAttribute("aria-expanded", String(open));
    };
  }
}

// ------------------------------------------------------------------ S5 rail with dots (1.37, UI Lab 7)
// A native scroll-snap rail; the dots under it show where you are and jump to a card; ← → on the rail and the two
// buttons move one card. (Chrome 135+ can draw the dots itself with ::scroll-marker; this works everywhere.)
export function railDots(rail, label = "Карточка") {
  if (!rail || rail._dots) return;
  const cards = [...rail.children];
  if (cards.length < 2) return;
  rail._dots = true;
  rail.tabIndex = 0;
  const bar = document.createElement("div");
  bar.className = "rail-dots";
  bar.setAttribute("data-ui-own", "");
  bar.innerHTML = `<button type="button" class="rd-arr" data-d="-1" aria-label="Назад">${icon("right", 14)}</button><span class="rd-dots">${cards.map((c, i) => `<button type="button" aria-label="${tbEsc(label)} ${i + 1}"></button>`).join("")}</span><button type="button" class="rd-arr" data-d="1" aria-label="Вперёд">${icon("right", 14)}</button>`;
  rail.after(bar);
  const dots = [...bar.querySelectorAll(".rd-dots button")];
  const cur = () => { let best = 0, bd = Infinity; cards.forEach((c, i) => { const d = Math.abs(c.offsetLeft - rail.scrollLeft - (rail.clientWidth - c.offsetWidth) / 2); if (d < bd) { bd = d; best = i; } }); return best; };
  const go = (i) => { const c = cards[Math.max(0, Math.min(cards.length - 1, i))]; rail.scrollTo({ left: c.offsetLeft - (rail.clientWidth - c.offsetWidth) / 2, behavior: matchMedia("(prefers-reduced-motion: reduce)").matches ? "auto" : "smooth" }); };
  let raf = 0;
  const paint = () => { raf = 0; const k = cur(); dots.forEach((d, i) => { d.classList.toggle("on", i === k); d.setAttribute("aria-current", i === k ? "true" : "false"); }); };
  rail.addEventListener("scroll", () => { raf ||= requestAnimationFrame(paint); }, { passive: true });
  bar.addEventListener("click", (e) => { const a = e.target.closest(".rd-arr"); if (a) return go(cur() + Number(a.dataset.d)); const i = dots.indexOf(e.target.closest("button")); if (i >= 0) go(i); });
  rail.addEventListener("keydown", (e) => { if (e.key === "ArrowRight" || e.key === "ArrowLeft") { e.preventDefault(); go(cur() + (e.key === "ArrowRight" ? 1 : -1)); } });
  paint();
}

// ------------------------------------------------------------------ O6 a trader's card on hover (1.37, UI Lab 7)
// On a computer, resting the pointer (or the keyboard focus) on a trader's name for 0.4 s shows a small card with the
// figures Nebula keeps for that wallet: no network call, so it is instant after the first time.
const briefCache = new Map();
export function traderHover() {
  if (!matchMedia("(hover: hover) and (pointer: fine)").matches) return;
  let card = null, timer = 0, hideT = 0, cur = null;
  const fmt = (v) => (v == null ? "—" : (v < 0 ? "−$" : "$") + Math.abs(v).toLocaleString("ru-RU", { maximumFractionDigits: Math.abs(v) < 1000 ? 0 : 0, notation: Math.abs(v) >= 1e4 ? "compact" : "standard" }));
  const hide = () => { clearTimeout(timer); card?.classList.remove("on"); cur = null; };
  const show = async (a) => {
    const wallet = (a.getAttribute("href").match(/0x[0-9a-fA-F]{40}/) || [])[0];
    if (!wallet) return;
    let d = briefCache.get(wallet);
    if (!d) {
      try { d = await (await fetch("/api/trader/brief?wallet=" + wallet, { credentials: "same-origin" })).json(); } catch { return; }
      briefCache.set(wallet, d);
    }
    if (cur !== a || !d || d.error) return;
    card ||= Object.assign(document.createElement("div"), { className: "th-card" });
    card.setAttribute("role", "tooltip");
    if (!card.isConnected) document.body.append(card);
    const name = d.name && !/^0x[0-9a-f]{6,}/i.test(d.name) && !/^0x.*-\d{6,}$/.test(d.name) ? d.name : wallet.slice(0, 6) + "…" + wallet.slice(-4);
    const pct = (v) => (v == null ? "—" : Math.round(v * 100) + "%");
    card.innerHTML = `<div class="th-head">${d.image ? `<img src="/img?u=${encodeURIComponent(d.image)}" alt="" width="34" height="34">` : `<span class="th-av">${tbEsc(name.slice(0, 2))}</span>`}<span><b>${tbEsc(name)}</b><small>${d.kind_label ? tbEsc(d.kind_label) : "трейдер Polymarket"}</small></span></div>
      <dl><div><dt>Итог</dt><dd class="${(d.pnl || 0) >= 0 ? "up" : "down"}">${fmt(d.pnl)}</dd></div><div><dt>ROI</dt><dd>${pct(d.roi)}</dd></div>
        <div><dt>Победы</dt><dd>${d.settled ? Math.round((d.wins / d.settled) * 100) + "%" : "—"}</dd></div><div><dt>В неделю</dt><dd>${d.per_week != null ? d.per_week.toFixed(d.per_week < 10 ? 1 : 0).replace(".", ",") : "—"}</dd></div></dl>
      ${d.score > 0 ? `<p>Оценка Nebula <b>${Math.round(d.score)}</b></p>` : ""}`;
    const r = a.getBoundingClientRect();
    card.style.left = Math.max(8, Math.min(innerWidth - 268, r.left)) + "px";
    card.style.top = (r.bottom + 8 + 170 > innerHeight ? r.top - 8 - card.offsetHeight : r.bottom + 8) + "px";
    card.classList.add("on");
  };
  const enter = (a) => { clearTimeout(hideT); if (a === cur) return; hide(); cur = a; timer = setTimeout(() => show(a), 400); };
  document.addEventListener("pointerover", (e) => {
    if (e.pointerType !== "mouse") return;
    const a = e.target.closest?.('a[href^="/traders/0x"]');
    if (a && !a.closest(".th-card")) enter(a);
    else if (!e.target.closest?.(".th-card") && cur) { clearTimeout(timer); hideT = setTimeout(hide, 180); }
  });
  document.addEventListener("focusin", (e) => { const a = e.target.closest?.('a[href^="/traders/0x"]'); if (a && a.matches(":focus-visible")) enter(a); });
  document.addEventListener("focusout", () => { hideT = setTimeout(hide, 150); });
  addEventListener("scroll", hide, { passive: true });
  addEventListener("popstate", hide);
  document.addEventListener("keydown", (e) => { if (e.key === "Escape") hide(); });
}

// ------------------------------------------------------------------ 1.44: a card with two sides
/** `.flip-card > .flip-in > (.flip-face, .flip-back)`; any `[data-flip]` inside turns it. The hidden side is inert and
 *  hidden from screen readers; `onFlip(card, back)` (the card's `_onFlip`) can fill the back the first time. */
export function flipCards() {
  // 1.45.3: the whole card turns — a tap anywhere on it except its own links, buttons, fields and «Подробнее»; on a
  // keyboard, Enter or Space on the card itself. No separate turn button any more.
  const flip = (card) => {
    const back = !card.classList.contains("flipped");
    turn(card, back);
    // 1.45: a turned card is a layer — the phone's back turns it face up again
    if (back) card._layerDone = pushLayer(() => { card._layerDone = null; turn(card, false); }, card);
    else { card._layerDone?.(); card._layerDone = null; }
    if (back && !card._flipped) { card._flipped = true; card._onFlip?.(card, card.querySelector(".flip-back")); card.dispatchEvent(new CustomEvent("flip-open", { bubbles: true, detail: { back: card.querySelector(".flip-back") } })); }
  };
  document.addEventListener("click", (e) => {
    const card = e.target.closest?.(".flip-card");
    if (!card || e.defaultPrevented) return;
    if (e.target.closest("a, button, input, select, textarea, label, summary, details[open] > :not(summary), [data-tip], .info, [role=slider]") ) return;
    if (getSelection?.()?.toString()) return;   // the person was selecting text
    flip(card);
  });
  document.addEventListener("keydown", (e) => {
    if ((e.key === "Enter" || e.key === " ") && e.target.classList?.contains("flip-card")) { e.preventDefault(); flip(e.target); }
  });
  // 1.45: a <details> the person opened is a layer too (one opened by the page itself is not)
  let touched = 0;
  for (const k of ["pointerdown", "keydown"]) document.addEventListener(k, () => { touched = Date.now(); }, true);
  document.addEventListener("toggle", (e) => {
    const d = e.target;
    if (!(d instanceof HTMLDetailsElement)) return;
    if (d.open && Date.now() - touched < 1000 && !d._layerDone) d._layerDone = pushLayer(() => { d._layerDone = null; d.open = false; }, d);
    else if (!d.open) { d._layerDone?.(); d._layerDone = null; }
  }, true);
}
function turn(card, back) {
    card.classList.toggle("flipped", back);
    card.setAttribute("aria-pressed", String(back));
    const face = card.querySelector(".flip-face"), rear = card.querySelector(".flip-back");
    face?.toggleAttribute("inert", back); rear?.toggleAttribute("inert", !back);
    face?.setAttribute("aria-hidden", String(back)); rear?.setAttribute("aria-hidden", String(!back));
}
