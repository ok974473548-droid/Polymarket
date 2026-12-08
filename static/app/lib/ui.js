// Общие элементы веб-приложения — те же, что в Android (Ui.kt, ui/*): ошибка с повтором, заглушки, шторка,
// «Вернуть», удержание, сегмент, подсказка. Каждая функция либо возвращает HTML, либо работает с узлом.
import { icon } from "./icons.js";
import { esc, ago } from "./fmt.js";
import { errorText } from "./api.js";

export const $ = (sel, root = document) => root.querySelector(sel);
export const $$ = (sel, root = document) => [...root.querySelectorAll(sel)];

/** Короткая вибрация, если телефон умеет и человек не выключил (nb:haptics). */
export function haptic(ms = 8) {
  try { if (localStorage.getItem("nb:haptics") !== "0") navigator.vibrate?.(ms); } catch { /* ignore */ }
}

export const still = () => matchMedia("(prefers-reduced-motion: reduce)").matches;

/** Картинка через прокси сервера; без картинки — первая буква названия (RemoteImage + pictureLetter). */
export function pic(url, label = "", cls = "") {
  const letter = esc((String(label).trim()[0] || "•").toUpperCase());
  if (!url) return `<span class="pic ${cls}" aria-hidden="true">${letter}</span>`;
  const src = /^https?:/.test(url) ? `/img?u=${encodeURIComponent(url)}` : url;
  return `<img class="pic ${cls}" src="${esc(src)}" alt="" loading="lazy" decoding="async" data-letter="${letter}">`;
}
// картинка не загрузилась — буква вместо неё (без встроенных обработчиков: их запрещает политика безопасности)
document.addEventListener("error", (e) => {
  const img = e.target;
  if (!(img instanceof HTMLImageElement) || !img.classList.contains("pic")) return;
  const span = document.createElement("span");
  span.className = img.className;
  span.textContent = img.dataset.letter || "•";
  img.replaceWith(span);
}, true);

/** Клавиша (NbKey). */
export function key(text, { cls = "", attrs = "", ic = "" } = {}) {
  return `<button type="button" class="key ${cls}" ${attrs}>${ic ? icon(ic, 18) : ""}<span>${esc(text)}</span></button>`;
}

/** Пока запрос идёт — крутилка и «…»; возвращает функцию, которая возвращает кнопку как была. */
export function busy(btn, text) {
  if (!btn) return () => {};
  const was = btn.innerHTML, dis = btn.disabled;
  btn.classList.add("busy");
  btn.setAttribute("aria-busy", "true");
  btn.innerHTML = `<span class="spin" aria-hidden="true"></span><span>${esc(text || btn.textContent.trim())}</span>`;
  return () => { btn.classList.remove("busy"); btn.removeAttribute("aria-busy"); btn.innerHTML = was; btn.disabled = dis; };
}

/** Сегмент (SiteSegment): [[значение, подпись], …]. */
export function seg(options, selected, attr = "data-seg") {
  return `<div class="seg" role="tablist">${options.map(([v, label]) =>
    `<button type="button" role="tab" ${attr}="${esc(v)}" aria-selected="${String(v) === String(selected)}">${esc(label)}</button>`).join("")}</div>`;
}

/** Мерцающая заглушка нужной высоты (Placeholder). */
export const sk = (h = 120, extra = "") => `<div class="sk" style="height:${h}px;${extra}" aria-hidden="true"></div>`;
export const skPage = (...heights) => `<div class="stack" aria-busy="true" aria-label="Загрузка">${heights.map((h) => sk(h)).join("")}</div>`;

/** Пусто: значок, заголовок, пояснение и, если нужно, кнопка. */
export function empty(title, text = "", { ic = "search", action = "" } = {}) {
  return `<div class="tile empty"><span class="ico">${icon(ic, 24)}</span><b>${esc(title)}</b>${text ? `<span>${esc(text)}</span>` : ""}${action}</div>`;
}

/** «?» с пояснением по нажатию. */
export const hint = (text) => `<button type="button" class="q" data-hint="${esc(text)}" aria-label="Пояснение">?</button>`;

let popEl = null;
function closePop() { popEl?.remove(); popEl = null; }
document.addEventListener("click", (e) => {
  const q = e.target.closest?.("[data-hint]");
  if (!q) { closePop(); return; }
  e.preventDefault(); e.stopPropagation();
  closePop();
  popEl = document.createElement("div");
  popEl.className = "pop";
  popEl.setAttribute("role", "tooltip");
  popEl.textContent = q.dataset.hint;
  document.body.append(popEl);
  const r = q.getBoundingClientRect(), w = popEl.offsetWidth, h = popEl.offsetHeight;
  const left = Math.max(16, Math.min(innerWidth - w - 16, r.left + r.width / 2 - w / 2));
  const top = r.bottom + 8 + h > innerHeight - 90 ? r.top - h - 8 : r.bottom + 8;
  popEl.style.left = left + "px";
  popEl.style.top = top + "px";
}, true);
addEventListener("scroll", closePop, { passive: true });

/**
 * Ошибка загрузки (NbErrorRow): «Не загрузилось», текст ошибки и «Повторить»; без нажатия пробует сама
 * через 15 с, потом 30 с, потом раз в минуту — пока узел на странице и есть сеть.
 */
export function errorRow(host, e, retry, attempt = 0) {
  if (!host) return;
  const wait = attempt === 0 ? 15 : attempt === 1 ? 30 : 60;
  host.innerHTML = `<div class="tile err" role="alert"><span class="down">${icon("warning", 22)}</span>
    <div class="grow"><b>Не загрузилось</b><small>${esc(errorText(e))}</small><small class="muted" data-left> · Повторим сами через ${wait} с</small></div>
    <button type="button" class="key white small" data-retry>Повторить</button></div>`;
  let left = wait;
  const label = host.querySelector("[data-left]");
  const t = setInterval(() => {
    if (!host.isConnected) return clearInterval(t);
    if (!navigator.onLine || document.hidden) return;
    left -= 1;
    if (label) label.textContent = ` · Повторим сами через ${left} с`;
    if (left <= 0) { clearInterval(t); run(true); }
  }, 1000);
  const run = (auto) => {
    clearInterval(t);
    const b = host.querySelector("[data-retry]");
    if (b) { b.disabled = true; b.innerHTML = `<span class="spin"></span><span>Повторяем…</span>`; }
    Promise.resolve(retry(auto ? attempt + 1 : 0)).catch(() => {});
  };
  host.querySelector("[data-retry]").onclick = () => run(false);
}

/** «Не обновилось · данные 5 мин назад» (StaleNote). */
export const staleNote = (at) => `<div class="stale">${icon("warning", 14)}<span>Не обновилось · данные ${esc(ago(at))}</span></div>`;

// ── Слои: шторки и окна закрываются системным «назад» (pushLayer, как в 1.45) ──
const layers = [];
addEventListener("popstate", () => {
  const top = layers.pop();
  if (top) top.close(true);
});
export function pushLayer(close) {
  const entry = { close };
  layers.push(entry);
  history.pushState({ ...(history.state || {}), layer: layers.length }, "");
  return () => {
    const i = layers.indexOf(entry);
    if (i < 0) return;
    layers.splice(i, 1);
    if (history.state?.layer) history.back();
  };
}
export const layerOpen = () => layers.length > 0;

/**
 * Шторка снизу (NbSheet): заголовок, крестик, тело; свайп вниз от ручки или с начала прокрутки закрывает.
 * Возвращает { el, body, close }. onClose вызывается один раз.
 */
export function sheet(title, html = "", { onClose, cls = "" } = {}) {
  const scrim = document.createElement("div");
  scrim.className = "scrim";
  const el = document.createElement("section");
  el.className = "sheet " + cls;
  el.setAttribute("role", "dialog");
  el.setAttribute("aria-modal", "true");
  el.setAttribute("aria-label", title);
  el.innerHTML = `<div class="grab" aria-hidden="true"></div><header><h2>${esc(title)}</h2>
    <button type="button" class="close" aria-label="Закрыть">${icon("close", 22)}</button></header><div class="body">${html}</div>`;
  const last = document.activeElement;
  document.body.append(scrim, el);
  document.documentElement.style.overflow = "hidden";
  let closed = false;
  const drop = pushLayer(() => close(true));
  function close(fromBack = false) {
    if (closed) return;
    closed = true;
    if (!fromBack) drop();
    document.documentElement.style.overflow = "";
    const gone = () => { scrim.remove(); el.remove(); };
    if (still()) gone();
    else {
      scrim.classList.add("out"); el.classList.add("out");
      el.addEventListener("animationend", (e) => { if (e.target === el) gone(); }, { once: false });
      setTimeout(gone, 400);
    }
    last?.focus?.({ preventScroll: true });
    onClose?.();
  }
  scrim.onclick = () => close();
  el.querySelector(".close").onclick = () => close();
  el.addEventListener("keydown", (e) => { if (e.key === "Escape") close(); });
  // свайп вниз
  const body = el.querySelector(".body");
  let y0 = null, dy = 0;
  el.addEventListener("touchstart", (e) => {
    const fromGrab = e.target.closest(".grab, header");
    if (!fromGrab && body.scrollTop > 0) return;
    if (e.target.closest("input, textarea, .seg, .chart, [data-no-swipe]")) return;
    y0 = e.touches[0].clientY; dy = 0;
  }, { passive: true });
  el.addEventListener("touchmove", (e) => {
    if (y0 == null) return;
    dy = Math.max(0, e.touches[0].clientY - y0);
    if (dy > 4) { el.style.transition = "none"; el.style.transform = `translateY(${dy}px)`; }
  }, { passive: true });
  el.addEventListener("touchend", () => {
    if (y0 == null) return;
    y0 = null;
    el.style.transition = "transform 220ms var(--ease)";
    if (dy > 110) { el.style.transform = "translateY(100%)"; setTimeout(() => { el.style.animation = "none"; close(); }, 180); }
    else el.style.transform = "";
  });
  setTimeout(() => (el.querySelector("[autofocus]") || el.querySelector(".close")).focus({ preventScroll: true }), 30);
  return { el, body, close };
}

// ── «Вернуть» и сообщения в общей полосе над доком (UndoBoard) ──
let strips = null;
export function setStripHost(el) { strips = el; }
/** Время показа зависит от длины текста (undoMillis): 4…10 с. */
const stripMillis = (text, undo) => Math.min(10000, Math.max(undo ? 6000 : 4000, 2500 + text.length * 60));
export function tell(text, { undo, label = "Вернуть" } = {}) {
  if (!strips) return;
  strips.querySelectorAll(".strip:not(.offline)").forEach((s) => s.remove());
  const el = document.createElement("div");
  el.className = "strip";
  el.setAttribute("role", "status");
  const ms = stripMillis(text, !!undo);
  el.innerHTML = `<span class="grow">${esc(text)}</span>${undo ? `<button type="button">${esc(label)}</button>` : ""}<i class="time" style="animation-duration:${ms}ms"></i>`;
  strips.prepend(el);
  let done = false;
  const out = () => {
    if (done) return;
    done = true;
    el.classList.add("out");
    setTimeout(() => el.remove(), 260);
  };
  const timer = setTimeout(out, ms);
  if (undo) el.querySelector("button").onclick = () => { clearTimeout(timer); out(); undo(); };
  // смахнуть в сторону
  let x0 = null;
  el.addEventListener("touchstart", (e) => { x0 = e.touches[0].clientX; }, { passive: true });
  el.addEventListener("touchmove", (e) => { if (x0 != null) el.style.transform = `translateX(${e.touches[0].clientX - x0}px)`; }, { passive: true });
  el.addEventListener("touchend", (e) => {
    const dx = (e.changedTouches[0]?.clientX ?? x0) - x0;
    x0 = null;
    if (Math.abs(dx) > 90) { clearTimeout(timer); out(); } else el.style.transform = "";
  });
  return out;
}

/**
 * Действие с «Вернуть»: сначала прячем/меняем у себя, запрос уходит, когда полоса ушла, а «Вернуть» его отменяет
 * (offerOrCommit в Android).
 */
export function offerOrCommit(text, { apply, revert, commit }) {
  apply?.();
  let undone = false;
  const ms = stripMillis(text, true);
  tell(text, { undo: () => { undone = true; revert?.(); } });
  setTimeout(() => { if (!undone) commit?.(); }, ms + 50);
}

/**
 * Удержание (HoldButton/holdTo): действие срабатывает, если держать кнопку ~0,9 с; короткое нажатие говорит,
 * что нужно удерживать.
 */
export function holdTo(btn, onHold, { ms = 900, say = "Удерживайте, чтобы подтвердить" } = {}) {
  if (!btn) return;
  btn.classList.add("hold");
  btn.style.setProperty("--hold", ms + "ms");
  let timer = null, fired = false;
  const start = (e) => {
    if (e.button > 0) return;
    fired = false;
    btn.classList.add("holding");
    haptic(6);
    timer = setTimeout(() => { fired = true; btn.classList.remove("holding"); haptic(20); onHold(); }, ms);
  };
  const stop = () => {
    if (!timer) return;
    clearTimeout(timer); timer = null;
    btn.classList.remove("holding");
  };
  btn.addEventListener("pointerdown", start);
  for (const t of ["pointerup", "pointerleave", "pointercancel"]) btn.addEventListener(t, stop);
  btn.addEventListener("click", (e) => { e.preventDefault(); if (!fired) tell(say); });
  btn.addEventListener("contextmenu", (e) => e.preventDefault());
  btn.addEventListener("keydown", (e) => { if (e.key === "Enter" || e.key === " ") { e.preventDefault(); onHold(); } });
}

/** Подписаться на событие делегированием внутри корня: on(root, "click", "[data-x]", (e, el) => …). */
export function on(root, type, sel, fn, opts) {
  const h = (e) => {
    const el = e.target.closest?.(sel);
    if (el && root.contains(el)) fn(e, el);
  };
  root.addEventListener(type, h, opts);
  return () => root.removeEventListener(type, h, opts);
}

/** Объявить для чтения с экрана. */
export function announce(text) {
  const live = document.getElementById("a11y-live");
  if (!live) return;
  live.textContent = "";
  setTimeout(() => { live.textContent = text; }, 30);
}

/** Аватар по имени: оттенок из первых букв, как в Android (PilotSiteTop). */
export function avatarHue(name) {
  const hues = [210, 150, 280, 20, 330, 190, 45, 100];
  const s = String(name || "").padEnd(4, "0").slice(0, 4);
  const seed = parseInt([...s].map((c) => c.charCodeAt(0).toString(16)).join("").slice(0, 4), 16) || 0;
  return hues[seed % hues.length];
}
