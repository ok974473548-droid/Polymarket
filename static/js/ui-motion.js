// Shared interface motion (1.26.0), switched on once for the whole app:
//  - segmented controls (.tabs, .seg, .cat-tabs, .big-switch, .tk-sides, .nb-acc-switch) get one highlight that slides
//    to the chosen item. Pages re-render on every choice, so the last place of each control is remembered and the new
//    highlight starts from there and slides over;
//  - range sliders paint their filled part (--fill);
//  - [data-roll="63%"] fills itself with drum digits and turns them on every change, even when patchHTML
//    re-renders the page (the digits are the interface's own node, patchHTML only changes the attribute);
//    [data-roll-in] first counts up from zeros;
//  - nothing moves when the system asks for reduced motion.

import { roll, rollHtml } from "./roll.js";

const SEL = ".tabs, .seg, .cat-tabs, .big-switch, .tk-sides, .nb-acc-switch, .main-nav, .mobilebar";
const CUR = ":scope > .cur, :scope > [aria-pressed=\"true\"]";
const reduce = () => window.matchMedia?.("(prefers-reduced-motion: reduce)").matches;
const last = new Map();                     // control key -> {x, y, w, h}

// The same control after a re-render: its kind and the words of its items (counts stripped).
export function controlKey(box) {
  const words = [...box.children].filter((x) => !x.classList.contains("seg-ind"))
    .map((x) => (x.textContent || "").replace(/[\d\s.,/%$¢·+−-]+/g, " ").trim().slice(0, 14)).join("|");
  return (box.className.split(" ")[0] || "") + ":" + words;
}

function placeOne(box) {
  const cur = box.querySelector(CUR);
  let ind = box.querySelector(":scope > .seg-ind");
  if (!cur || cur.offsetWidth === 0) {
    if (ind) ind.style.opacity = "0";
    return;
  }
  const at = { x: cur.offsetLeft, y: cur.offsetTop, w: cur.offsetWidth, h: cur.offsetHeight };
  const key = controlKey(box);
  const was = last.get(key);
  last.set(key, at);
  const fresh = !ind;
  if (fresh) {
    ind = document.createElement("span");
    ind.className = "seg-ind";
    ind.setAttribute("aria-hidden", "true");
    ind.setAttribute("data-ui-own", "");
    box.append(ind);
  }
  const set = (p) => {
    ind.style.width = p.w + "px";
    ind.style.height = p.h + "px";
    ind.style.transform = `translate(${p.x}px, ${p.y}px)`;
  };
  const same = ind.dataset.at === `${at.x},${at.y},${at.w},${at.h}`;
  ind.dataset.at = `${at.x},${at.y},${at.w},${at.h}`;
  ind.style.opacity = "1";
  ind.style.borderRadius = getComputedStyle(cur).borderRadius;
  if (same) return;
  if (fresh && was && !reduce() && (was.x !== at.x || was.w !== at.w)) {
    // a re-rendered control: start where the old highlight stood, then slide
    ind.classList.add("still");
    set(was);
    ind.getBoundingClientRect();
    ind.classList.remove("still");
    set(at);
  } else if (fresh || reduce()) {
    ind.classList.add("still");
    set(at);
    ind.getBoundingClientRect();
    ind.classList.remove("still");
  } else set(at);
}

let queued = 0;
const pending = new Set();
function schedule(box) {
  if (box) pending.add(box);
  else document.querySelectorAll(SEL).forEach((b) => pending.add(b));
  if (queued) return;
  queued = requestAnimationFrame(() => {
    queued = 0;
    const boxes = [...pending];
    pending.clear();
    for (const b of boxes) if (b.isConnected) placeOne(b);
  });
}

// ---- rolling numbers
function rollOne(host) {
  const v = host.getAttribute("data-roll") ?? "";
  let drum = host.querySelector(":scope > .roll[data-ui-own]");
  if (!drum) {
    for (const n of [...host.childNodes]) n.remove();
    const start = host.hasAttribute("data-roll-in") && !reduce() ? v.replace(/\d/g, "0") : v;
    host.insertAdjacentHTML("afterbegin", rollHtml(start));
    drum = host.firstElementChild;
    drum.setAttribute("data-ui-own", "");
    if (start !== v) requestAnimationFrame(() => roll(drum, v));
    return;
  }
  roll(drum, v);
}
const rollAll = (root) => {
  if (root.matches?.("[data-roll]")) rollOne(root);
  root.querySelectorAll?.("[data-roll]").forEach(rollOne);
};

// ---- range sliders: the part left of the thumb is filled
function fill(input) {
  const min = Number(input.min || 0), max = Number(input.max || 100), v = Number(input.value);
  input.style.setProperty("--fill", (max > min ? ((v - min) / (max - min)) * 100 : 0) + "%");
}

export function startMotion() {
  if (typeof MutationObserver === "undefined") return;
  const watch = new MutationObserver((records) => {
    for (const r of records) {
      const t = r.target.nodeType === 1 ? r.target : r.target.parentElement;
      if (!t) continue;
      const box = t.matches?.(SEL) ? t : t.parentElement?.matches?.(SEL) ? t.parentElement : null;
      if (box) schedule(box);
      if (r.type === "attributes" && r.attributeName === "data-roll") rollOne(t);
      if (r.type === "childList") {
        for (const n of r.addedNodes) {
          if (n.nodeType !== 1 || n.classList.contains("seg-ind")) continue;
          if (n.matches(SEL)) schedule(n);
          rollAll(n);
          n.querySelectorAll?.(SEL).forEach((b) => schedule(b));
          if (n.matches('input[type="range"]')) fill(n);
          n.querySelectorAll?.('input[type="range"]').forEach(fill);
        }
      }
    }
  });
  watch.observe(document.body, { subtree: true, childList: true, attributes: true, attributeFilter: ["class", "aria-pressed", "data-roll"] });
  addEventListener("resize", () => schedule(), { passive: true });
  document.fonts?.ready.then(() => schedule());
  document.addEventListener("input", (e) => { if (e.target.matches?.('input[type="range"]')) fill(e.target); });
  // a click moves the highlight at once, before the page re-renders with the new choice
  document.addEventListener("click", (e) => {
    const item = e.target.closest?.(`${SEL.split(", ").map((s) => s + " > a, " + s + " > button").join(", ")}`);
    if (!item || e.defaultPrevented || e.button !== 0 || e.metaKey || e.ctrlKey || e.shiftKey) return;
    const box = item.parentElement;
    const ind = box.querySelector(":scope > .seg-ind");
    if (!ind || reduce()) return;
    const at = { x: item.offsetLeft, y: item.offsetTop, w: item.offsetWidth, h: item.offsetHeight };
    ind.style.width = at.w + "px";
    ind.style.height = at.h + "px";
    ind.style.transform = `translate(${at.x}px, ${at.y}px)`;
  }, true);
  schedule();
  rollAll(document.body);
}
