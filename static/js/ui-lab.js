// UI Lab 2 (1.30.0): behaviour shared by the whole app.
//  - the top menu highlight follows the pointer and returns to the current section;
//  - a thin progress bar at the top while a page loads;
//  - [data-ago] times refresh themselves; a failed load retries by itself after a countdown;
//  - select[data-combo] gets a search field; buttons with [data-repeat] repeat and speed up while held;
//  - hovering a link to a market shows its chance, change and volume;
//  - hot keys (/, g p, g a, g t, g m, ?), a quick-action button on the phone, dense lists, a first-visit tour;
//  - [data-how] figures open their formula; shareCard() draws a result card to a PNG.
import { $, api, compact, esc, go, icon, modal, pct, state, toast, unwrap } from "./core.js";

const reduce = () => window.matchMedia?.("(prefers-reduced-motion: reduce)").matches;
const phone = () => window.matchMedia?.("(max-width: 760px)").matches;
const store = { get: (k) => { try { return localStorage.getItem(k); } catch { return null; } }, set: (k, v) => { try { localStorage.setItem(k, v); } catch { /* private mode */ } } };

// ------------------------------------------------------------------ top menu: highlight follows the pointer
function islandHover() {
  document.addEventListener("pointerover", (e) => {
    const a = e.target.closest?.(".main-nav > a");
    if (!a || e.pointerType === "touch") return;
    const ind = a.parentElement.querySelector(":scope > .seg-ind");
    if (!ind) return;
    ind.style.width = a.offsetWidth + "px";
    ind.style.transform = `translate(${a.offsetLeft}px, ${a.offsetTop}px)`;
  });
  document.addEventListener("pointerout", (e) => {
    const nav = e.target.closest?.(".main-nav");
    if (!nav || nav.contains(e.relatedTarget)) return;
    const cur = nav.querySelector(":scope > .cur"), ind = nav.querySelector(":scope > .seg-ind");
    if (cur && ind) { ind.style.width = cur.offsetWidth + "px"; ind.style.transform = `translate(${cur.offsetLeft}px, ${cur.offsetTop}px)`; }
  });
}

// ------------------------------------------------------------------ top progress bar
let bar = null, barTimer = 0;
export function progressStart() {
  if (!bar) { bar = document.createElement("div"); bar.className = "nb-topbar"; bar.setAttribute("aria-hidden", "true"); document.body.append(bar); }
  clearTimeout(barTimer);
  bar.classList.remove("done");
  bar.style.transition = "none"; bar.style.width = "0"; bar.style.opacity = "1";
  requestAnimationFrame(() => { bar.style.transition = ""; bar.style.width = "72%"; });
}
export function progressEnd() {
  if (!bar) return;
  bar.style.width = "100%";
  barTimer = setTimeout(() => { bar.style.opacity = "0"; }, 260);
}

// ------------------------------------------------------------------ live relative time, auto retry
function agoText(ts) {
  const s = Math.max(0, Date.now() / 1000 - ts);
  return s < 60 ? `${Math.max(1, Math.round(s))} с назад` : s < 3600 ? Math.floor(s / 60) + " мин назад" : s < 86400 ? Math.floor(s / 3600) + " ч назад" : Math.floor(s / 86400) + " дн назад";
}
function liveTimes() {
  setInterval(() => {
    if (document.hidden) return;
    for (const t of document.querySelectorAll("time[data-ago]")) t.textContent = agoText(Number(t.dataset.ago));
  }, 15000);
}
function autoRetry() {
  let timer = 0;
  setInterval(() => {
    if (document.hidden) return;
    const btn = document.querySelector("#main .error-box [data-retry]");
    if (!btn) { timer = 0; return; }
    if (!btn.dataset.wait) { btn.dataset.wait = "15"; }
    const left = Number(btn.dataset.wait) - 1;
    btn.dataset.wait = String(left);
    btn.textContent = left > 0 ? `Повторить (${left} с)` : "Повторяем…";
    if (left <= 0 && !timer) { timer = 1; btn.click(); }
  }, 1000);
}

// ------------------------------------------------------------------ select with search
export function enhanceCombos(root = document) {
  for (const sel of root.querySelectorAll("select[data-combo]:not([data-combo-on])")) {
    if (sel.options.length < 8) continue;
    sel.dataset.comboOn = "1";
    const box = document.createElement("div");
    box.className = "combo";
    box.setAttribute("data-ui-own", "");
    box.innerHTML = `<input type="search" class="combo-q" placeholder="Найти в списке…" aria-label="Поиск в списке"><div class="combo-list" role="listbox" hidden></div>`;
    sel.after(box);
    const q = box.querySelector("input"), list = box.querySelector(".combo-list");
    const draw = () => {
      const v = q.value.trim().toLowerCase();
      const opts = [...sel.options].filter((o) => !v || o.text.toLowerCase().includes(v)).slice(0, 40);
      list.innerHTML = opts.map((o) => {
        const t = o.text, k = v ? t.toLowerCase().indexOf(v) : -1;
        return `<div role="option" data-v="${esc(o.value)}" class="${o.selected ? "on" : ""}">${k < 0 ? esc(t) : esc(t.slice(0, k)) + "<mark>" + esc(t.slice(k, k + v.length)) + "</mark>" + esc(t.slice(k + v.length))}</div>`;
      }).join("") || '<div class="muted">Ничего не нашлось</div>';
      list.hidden = false;
    };
    q.oninput = draw;
    q.onfocus = draw;
    q.onblur = () => setTimeout(() => { list.hidden = true; }, 150);
    list.onmousedown = (e) => {
      const o = e.target.closest("[data-v]");
      if (!o) return;
      sel.value = o.dataset.v;
      sel.dispatchEvent(new Event("change", { bubbles: true }));
      q.value = "";
      list.hidden = true;
    };
  }
}

// ------------------------------------------------------------------ hold to repeat, faster
function holdRepeat() {
  let t = 0, n = 0;
  const stop = () => { clearTimeout(t); t = 0; };
  document.addEventListener("pointerdown", (e) => {
    const b = e.target.closest?.("[data-repeat]");
    if (!b || e.button !== 0) return;
    n = 0;
    const again = () => { n++; b.click(); t = setTimeout(again, n > 12 ? 40 : n > 5 ? 90 : 160); };
    t = setTimeout(again, 380);
  });
  for (const ev of ["pointerup", "pointercancel", "pointerleave", "blur"]) document.addEventListener(ev, stop, true);
}

// ------------------------------------------------------------------ market preview on hover
const previewCache = new Map();
function marketPreview() {
  let pop = null, timer = 0, cur = null;
  const hide = () => { clearTimeout(timer); cur = null; if (pop) pop.hidden = true; };
  document.addEventListener("pointerover", (e) => {
    if (e.pointerType === "touch" || phone()) return;
    const a = e.target.closest?.('a[href^="/event/"]');
    if (!a || a === cur || a.closest(".mcard, .pal-box, .nb-mprev")) return;
    const slug = decodeURIComponent(a.getAttribute("href").split("/")[2].split("?")[0]);
    cur = a;
    clearTimeout(timer);
    timer = setTimeout(async () => {
      try {
        let ev = previewCache.get(slug);
        if (!ev) { ev = unwrap(await api("/api/event?slug=" + encodeURIComponent(slug), undefined, { background: true })); previewCache.set(slug, ev); }
        if (cur !== a || !a.isConnected) return;
        const c = (ev.contracts || []).find((x) => !x.closed) || ev.contracts?.[0];
        if (!c) return;
        if (!pop) { pop = document.createElement("div"); pop.className = "nb-mprev"; pop.setAttribute("role", "tooltip"); document.body.append(pop); }
        const p = c.outcomes?.[0]?.price, ch = c.change24h;
        pop.innerHTML = `<b>${esc(ev.title)}</b><div class="mp-row"><span class="mp-pct">${p != null ? pct(p) : "—"}</span>${ch != null && Math.abs(ch) >= 0.005 ? `<span class="delta ${ch > 0 ? "up" : "down"}">${ch > 0 ? "+" : "−"}${Math.abs(Math.round(ch * 100))} п. за сутки</span>` : ""}</div>
          <small>${esc(c.label || "шанс «Да»")} · объём ${compact(ev.volume)}${ev.end ? ` · до ${new Date(ev.end).toLocaleDateString("ru-RU", { day: "numeric", month: "short" })}` : ""}</small>`;
        const r = a.getBoundingClientRect();
        pop.hidden = false;
        const w = pop.offsetWidth, h = pop.offsetHeight;
        pop.style.left = Math.max(8, Math.min(innerWidth - w - 8, r.left)) + "px";
        pop.style.top = (r.bottom + 8 + h > innerHeight ? r.top - h - 8 : r.bottom + 8) + "px";
      } catch { /* no preview */ }
    }, 450);
  });
  document.addEventListener("pointerout", (e) => { if (cur && !cur.contains(e.relatedTarget)) hide(); });
  addEventListener("scroll", hide, { passive: true });
}

// ------------------------------------------------------------------ hot keys
const KEYS = [["/", "Поиск"], ["g p", "Портфель"], ["g a", "Автопилот"], ["g t", "Трейдеры"], ["g m", "Рынки"], ["g h", "Главная"], ["?", "Эта подсказка"]];
function hotKeys() {
  let g = 0;
  document.addEventListener("keydown", (e) => {
    if (e.ctrlKey || e.metaKey || e.altKey || e.target.closest?.("input, textarea, select, [contenteditable], dialog")) return;
    if (e.key === "/") { e.preventDefault(); document.querySelector("[data-palette]")?.click(); return; }
    if (e.key === "?") { e.preventDefault(); modal("Горячие клавиши", `<div class="kbd-list">${KEYS.map(([k, l]) => `<div>${k.split(" ").map((x) => `<kbd>${x}</kbd>`).join(" ")}<span>${l}</span></div>`).join("")}</div>`); return; }
    if (e.key === "g") { g = Date.now(); return; }
    if (Date.now() - g < 900) {
      const to = { p: "/portfolio", a: "/autopilot", t: "/traders", m: "/markets", h: "/" }[e.key];
      if (to) { e.preventDefault(); g = 0; go(to); }
    }
  });
}

// ------------------------------------------------------------------ quick actions on the phone
function fab() {
  const el = document.createElement("div");
  el.className = "nb-fab";
  el.innerHTML = `<button type="button" class="fab-main" aria-label="Быстрые действия" aria-expanded="false">${icon("plus", 22)}</button>
    <div class="fab-opts"><button type="button" data-palette>${icon("search", 15)} Найти рынок</button><a href="/traders?sort=score">${icon("copy", 15)} Кого копировать</a><button type="button" data-deposit>${icon("wallet", 15)} Пополнить</button></div>`;
  document.body.append(el);
  const main = el.querySelector(".fab-main");
  main.onclick = () => { const on = el.classList.toggle("on"); main.setAttribute("aria-expanded", on); };
  el.addEventListener("click", (e) => { if (e.target.closest(".fab-opts > *")) el.classList.remove("on"); });
  const sync = () => { el.hidden = !state.user || !!document.querySelector("dialog[open]") || /^\/(event|traders\/0x)/.test(location.pathname); };
  sync();
  // 1.33: the button steps aside while the page is scrolled down and comes back on the way up
  let lastY = scrollY;
  addEventListener("scroll", () => {
    const y = scrollY, d = y - lastY;
    if (Math.abs(d) < 6) return;
    if (!el.classList.contains("on")) el.classList.toggle("away", d > 0 && y > 140);
    lastY = y;
  }, { passive: true });
  document.addEventListener("nebula:session", sync);
  addEventListener("popstate", sync);
  setInterval(sync, 1500);
}

// ------------------------------------------------------------------ density, first-visit tour
export function setDensity(v) {
  document.documentElement.dataset.density = v;
  store.set("nb:density", v);
}
export function tour(key, steps) {
  if (store.get("nb:tour:" + key) || phone() || document.querySelector(".nb-coach")) return;
  let i = 0, asked = false;
  const box = document.createElement("div");
  box.className = "nb-coach";
  box.setAttribute("role", "dialog");
  box.setAttribute("aria-label", "Подсказка");
  document.body.append(box);
  const finish = () => { store.set("nb:tour:" + key, "1"); box.remove(); document.querySelector(".coach-on")?.classList.remove("coach-on"); };
  const show = () => {
    document.querySelector(".coach-on")?.classList.remove("coach-on");
    const [sel, text] = steps[i];
    const target = document.querySelector(sel);
    if (!target) { if (++i < steps.length) return show(); return finish(); }
    target.classList.add("coach-on");
    // the page is scrolled only after «Дальше», never on its own when the tour appears
    if (asked) target.scrollIntoView({ block: "center", behavior: reduce() ? "instant" : "smooth" });
    box.innerHTML = `<b>Шаг ${i + 1} из ${steps.length}</b><p>${text}</p><div><button type="button" class="btn btn-sm" data-skip>Пропустить</button><button type="button" class="btn btn-primary btn-sm" data-next>${i + 1 < steps.length ? "Дальше" : "Понятно"}</button></div>`;
    setTimeout(() => {
      const r = target.getBoundingClientRect();
      box.style.top = Math.min(innerHeight - box.offsetHeight - 12, r.bottom + 12) + "px";
      box.style.left = Math.max(12, Math.min(innerWidth - box.offsetWidth - 12, r.left)) + "px";
    }, reduce() ? 0 : 350);
  };
  box.onclick = (e) => { if (e.target.closest("[data-skip]")) finish(); else if (e.target.closest("[data-next]")) { asked = true; if (++i < steps.length) show(); else finish(); } };
  show();
}

// ------------------------------------------------------------------ how a figure is counted
function howToggles() {
  document.addEventListener("click", (e) => {
    const f = e.target.closest?.("[data-how]");
    if (!f) return;
    let box = f.parentElement.querySelector(":scope > .how-box");
    if (box) { box.remove(); return; }
    box = document.createElement("div");
    box.className = "how-box";
    box.textContent = f.dataset.how;
    f.after(box);
  });
}

// ------------------------------------------------------------------ result card to share
export function shareCard({ title, value, sub, positive = true }) {
  const c = document.createElement("canvas");
  c.width = 1200; c.height = 630;
  const x = c.getContext("2d");
  const g = x.createLinearGradient(0, 0, 1200, 630);
  g.addColorStop(0, "#9f7aea"); g.addColorStop(.55, "#ec4899"); g.addColorStop(1, "#67e8f9");
  x.fillStyle = "#0b0712"; x.fillRect(0, 0, 1200, 630);
  x.fillStyle = g; x.globalAlpha = .9; x.beginPath(); x.roundRect(60, 60, 1080, 510, 48); x.fill(); x.globalAlpha = 1;
  x.fillStyle = "#fff"; x.font = "600 40px Onest, sans-serif"; x.fillText("Nebula · " + title, 120, 170);
  x.font = "800 150px Onest, sans-serif"; x.fillText(value, 115, 360);
  x.font = "500 40px Onest, sans-serif"; x.globalAlpha = .9; x.fillText(sub, 120, 450); x.globalAlpha = 1;
  x.font = "500 28px Onest, sans-serif"; x.globalAlpha = .75; x.fillText("Виртуальные ставки по ценам Polymarket", 120, 520);
  c.toBlob((blob) => {
    if (!blob) return toast("Не удалось нарисовать карточку", "bad");
    const a = document.createElement("a");
    a.href = URL.createObjectURL(blob);
    a.download = "nebula-result.png";
    a.click();
    setTimeout(() => URL.revokeObjectURL(a.href), 2000);
    toast("Карточка сохранена", positive ? "good" : "");
  }, "image/png");
}

// ------------------------------------------------------------------ copy with a tick
function copyTicks() {
  document.addEventListener("click", async (e) => {
    const b = e.target.closest?.("[data-copy]");
    if (!b) return;
    try { await navigator.clipboard.writeText(b.dataset.copy); } catch { return toast(b.dataset.copy); }
    const old = b.innerHTML;
    b.classList.add("copied");
    b.innerHTML = `${icon("check", 13)} Скопировано`;
    setTimeout(() => { b.classList.remove("copied"); b.innerHTML = old; }, 1500);
  });
}

// ------------------------------------------------------------------ sparkline hover
function sparkHover() {
  document.addEventListener("pointermove", (e) => {
    const s = e.target.closest?.("svg.kspark[data-vals]");
    if (!s) return;
    const vals = s.dataset.vals.split(",").map(Number);
    const r = s.getBoundingClientRect();
    const i = Math.max(0, Math.min(vals.length - 1, Math.round(((e.clientX - r.left) / r.width) * (vals.length - 1))));
    s.setAttribute("data-tip", "$" + vals[i].toLocaleString("ru-RU", { maximumFractionDigits: 2 }));
    let dot = s.querySelector(".kdot");
    if (!dot) { dot = document.createElementNS("http://www.w3.org/2000/svg", "line"); dot.setAttribute("class", "kdot"); dot.setAttribute("y1", "0"); dot.setAttribute("y2", "30"); s.append(dot); }
    const x = (i / (vals.length - 1)) * 100;
    dot.setAttribute("x1", x); dot.setAttribute("x2", x);
  }, { passive: true });
}

// ------------------------------------------------------------------ «?» hints (1.34)
// A small round button next to a figure; a tap (or Enter) opens the explanation beside it, a tap elsewhere closes it.
function questionHints() {
  let bubble = null, owner = null;
  const close = () => { bubble?.remove(); bubble = null; owner?.setAttribute("aria-expanded", "false"); owner = null; };
  document.addEventListener("click", (e) => {
    const b = e.target.closest?.("button.qh");
    if (!b) { if (!e.target.closest?.(".qh-bubble")) close(); return; }
    e.preventDefault();
    e.stopPropagation();
    const same = owner === b;
    close();
    if (same) return;
    bubble = document.createElement("div");
    bubble.className = "qh-bubble";
    bubble.setAttribute("role", "tooltip");
    bubble.id = "qh-" + Math.random().toString(36).slice(2, 8);
    bubble.textContent = b.dataset.q || "";
    document.body.append(bubble);
    owner = b;
    b.setAttribute("aria-expanded", "true");
    b.setAttribute("aria-describedby", bubble.id);
    const r = b.getBoundingClientRect(), w = bubble.offsetWidth, h = bubble.offsetHeight;
    bubble.style.left = Math.max(10, Math.min(innerWidth - w - 10, r.left + r.width / 2 - w / 2)) + "px";
    bubble.style.top = (r.bottom + 8 + h > innerHeight - 70 ? r.top - h - 8 : r.bottom + 8) + "px";
  }, true);
  document.addEventListener("keydown", (e) => { if (e.key === "Escape") close(); });
  addEventListener("scroll", close, { passive: true });
  addEventListener("popstate", close);
}

export function startLab() {
  questionHints();
  islandHover();
  liveTimes();
  autoRetry();
  holdRepeat();
  marketPreview();
  hotKeys();
  fab();
  howToggles();
  copyTicks();
  sparkHover();
  setDensity(store.get("nb:density") || "comfy");
  new MutationObserver(() => enhanceCombos()).observe(document.body, { childList: true, subtree: true });
}
