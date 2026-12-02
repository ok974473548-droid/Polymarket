// Deliberate gestures for money — slide, hold, hold and pull up (C2, H1) — the countdown and price flash (K6), hiding the sums (H2).
// 1.41 (wave 4, П21): a part of ui-nav.js, which re-exports everything; import from there.
import { icon, toast } from "../core.js";
import { tbEsc } from "./bars.js";
import { coarse, haptic, reduce } from "./shared.js";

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
export function ticker() {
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

// ------------------------------------------------------------------ H1 hold and pull up (1.37, UI Lab 7)
// For big money on a touch screen: holding the button shows what will happen; pulling the finger up confirms,
// letting go cancels. `when()` decides at the moment of the press (e.g. «from $100», «all the shares»); otherwise
// the button works as before. Enter and other keys (click detail 0) are not blocked. Returns a function that undoes it.
export function holdUpConfirm(btn, { when = () => true, summary = () => "" } = {}) {
  if (!btn || !coarse() || btn._holdUp) return () => {};
  let s = null, ok = false, card = null, timer = 0;
  const hint = document.createElement("small");
  hint.className = "hu-hint";
  const label = () => { hint.textContent = when() ? "удерживайте и потяните вверх" : ""; };
  btn.append(hint);
  label();
  const hide = () => { clearTimeout(timer); card?.remove(); card = null; btn.classList.remove("hu-on", "hu-arm"); };
  const onClick = (e) => { if (!ok && e.detail > 0 && when()) { e.preventDefault(); e.stopImmediatePropagation(); } ok = false; };
  const down = (e) => {
    label();
    if (btn.disabled || e.button > 0 || !when()) return;
    s = { y: e.clientY, open: false, arm: false };
    btn.setPointerCapture?.(e.pointerId);
    btn.classList.add("hu-on");
    timer = setTimeout(() => {
      if (!s) return;
      s.open = true;
      card = document.createElement("div");
      card.className = "hu-card";
      card.setAttribute("role", "status");
      card.innerHTML = `${summary()}<p class="hu-say">${icon("right", 14)} Потяните вверх — подтвердить · отпустите — отмена</p>`;
      document.body.append(card);
      const r = btn.getBoundingClientRect();
      card.style.left = Math.max(10, r.left) + "px";
      card.style.width = Math.min(innerWidth - 20, r.width) + "px";
      card.style.bottom = Math.max(10, innerHeight - r.top + 10) + "px";
      haptic([10]);
    }, 320);
  };
  const move = (e) => {
    if (!s?.open) return;
    const arm = s.y - e.clientY > 56;
    if (arm !== s.arm) { s.arm = arm; btn.classList.toggle("hu-arm", arm); card?.classList.toggle("arm", arm); if (arm) haptic([16]); }
  };
  const up = () => {
    if (!s) return;
    const { arm, open } = s;
    s = null;
    hide();
    if (arm) { ok = true; haptic([18]); btn.form ? btn.form.requestSubmit(btn) : btn.click(); }
    else if (open) toast("Отменено — палец отпущен");
  };
  const tm = (e) => { if (s?.open) e.preventDefault(); };
  btn.addEventListener("click", onClick, true);
  btn.addEventListener("pointerdown", down);
  btn.addEventListener("pointermove", move);
  btn.addEventListener("pointerup", up);
  btn.addEventListener("pointercancel", up);
  btn.addEventListener("touchmove", tm, { passive: false });
  btn.classList.add("hu-btn");
  btn._holdUp = () => {
    hide(); hint.remove(); btn.classList.remove("hu-btn");
    btn.removeEventListener("click", onClick, true);
    btn.removeEventListener("pointerdown", down);
    btn.removeEventListener("pointermove", move);
    btn.removeEventListener("pointerup", up);
    btn.removeEventListener("pointercancel", up);
    btn.removeEventListener("touchmove", tm);
    delete btn._holdUp;
  };
  return btn._holdUp;
}
/** Takes back slideConfirm from a button (the ticket switches between slide and hold-and-pull by amount). */
export function unslide(btn) {
  if (!btn?.dataset.slide) return;
  const w = btn.previousElementSibling;
  if (w?.classList.contains("slide-go")) w.remove();
  btn.classList.remove("sg-hidden");
  delete btn.dataset.slide;
}

// ------------------------------------------------------------------ H2 hide the sums (1.37)
// «Скрыть суммы» blurs money on screen (for public places); holding a blurred figure shows them while the finger
// stays. 1.44 (У3): the list covers the big figures of the portfolio and the autopilot, their bets and the ticket too. The choice is kept in this browser only.
const PRIV_KEY = "nb:privacy";
export function privacyOn() { try { return localStorage.getItem(PRIV_KEY) === "on"; } catch { return false; } }
export function setPrivacy(on) {
  try { localStorage.setItem(PRIV_KEY, on ? "on" : "off"); } catch { /* private mode */ }
  document.documentElement.classList.toggle("privacy", on);
}
const PRIV_SEL = ".pf-chip b, .acc-card b, .nebula-total-value, .apb-cap b, .nb-aggregate-grid strong, .account-card strong, .apo-bento b, .account-table td.num .cell-value, .bell-digest b, [data-money], .pf-big, .pf-cash b, .nb-acc-pill b, .nb-money-breakdown :is(b, strong), .apo-v, .ch-fig, .pl-copy-result strong, .apo-bet :is(b, strong), .tk-summary dd";
export function privacy() {
  document.documentElement.classList.toggle("privacy", privacyOn());
  const hold = (e) => { if (document.documentElement.classList.contains("privacy") && e.target.closest?.(PRIV_SEL)) { document.documentElement.classList.add("peek-money"); haptic([8]); } };
  const off = () => document.documentElement.classList.remove("peek-money");
  document.addEventListener("pointerdown", hold, true);
  for (const k of ["pointerup", "pointercancel", "blur"]) addEventListener(k, off, true);
}
