// Nebula в браузере: оболочка как у Android-приложения — шапка с поиском, док из пяти разделов и меню,
// шторки, «Вернуть». Экраны лежат в screens/*.js и рисуют себя в выданный им узел.
import { api, onSignedOut, SignedOut, errorText } from "./lib/api.js";
import { icon } from "./lib/icons.js";
import { esc, usd, setMasked, isMasked } from "./lib/fmt.js";
import { state, loadSession, listen, setUnread } from "./lib/state.js";
import { sheet, setStripHost, tell, holdTo, avatarHue, errorRow, skPage, layerOpen, haptic, busy } from "./lib/ui.js";

const VERSION = document.documentElement.dataset.version || "";
export const BASE = "/app";

// ── маршруты: те же адреса, что у сайта, под /app ──
const SCREENS = {
  home: () => import("./screens/home.js"),
  markets: () => import("./screens/markets.js"),
  tags: () => import("./screens/tags.js"),
  event: () => import("./screens/event.js"),
  traders: () => import("./screens/traders.js"),
  trader: () => import("./screens/trader.js"),
  portfolio: () => import("./screens/portfolio.js"),
  autopilot: () => import("./screens/autopilot.js"),
  copy: () => import("./screens/copy.js"),
  search: () => import("./screens/search.js"),
  watchlist: () => import("./screens/watchlist.js"),
  notify: () => import("./screens/notify.js"),
  settings: () => import("./screens/settings.js"),
  admin: () => import("./screens/admin.js"),
  analytics: () => import("./screens/analytics.js"),
  calendar: () => import("./screens/calendar.js"),
  arbitrage: () => import("./screens/arbitrage.js"),
  wallets: () => import("./screens/wallets.js"),
};
const TABS = [
  ["home", "Главная", "/", "home"],
  ["markets", "Рынки", "/markets", "chart"],
  ["traders", "Трейдеры", "/traders", "people"],
  ["autopilot", "Автопилот", "/autopilot", "pilot"],
  ["portfolio", "Портфель", "/portfolio", "wallet"],
];

/** Какой экран и с каким параметром у адреса (без /app). */
export function resolve(path) {
  const [a, b] = path.split("/").filter(Boolean).map(decodeURIComponent);
  switch (a) {
    case undefined: return ["home"];
    case "markets": return ["markets"];
    case "tags": return b ? ["markets", b] : ["tags"];
    case "event": return b ? ["event", b] : ["markets"];
    case "traders": return b && /^0x[0-9a-fA-F]{40}$/.test(b) ? ["trader", b.toLowerCase()] : ["traders"];
    case "portfolio": return ["portfolio"];
    case "autopilot": return ["autopilot"];
    case "copy-trading": return ["copy", b];
    case "search": return ["search"];
    case "watchlist": return ["watchlist"];
    case "notify": return ["notify"];
    case "settings": return ["settings"];
    case "admin": return ["admin"];
    case "analytics": return ["analytics"];
    case "calendar": return ["calendar"];
    case "arbitrage": return ["arbitrage"];
    case "wallets": return ["wallets"];
    default: return null;
  }
}
const tabOf = (screen) => ({ home: "home", markets: "markets", tags: "markets", event: "markets", traders: "traders", trader: "traders",
  autopilot: "autopilot", portfolio: "portfolio" })[screen] || null;

/** Ссылка сайта («/event/x», «/autopilot?tab=bets») → адрес приложения. */
export function appHref(link) {
  if (!link) return BASE + "/";
  try {
    const u = new URL(link, location.origin);
    if (u.origin !== location.origin) return link;
    if (u.pathname === BASE || u.pathname.startsWith(BASE + "/")) return u.pathname + u.search + u.hash;
    return BASE + (u.pathname === "/" ? "/" : u.pathname) + u.search + u.hash;
  } catch { return BASE + "/"; }
}
const local = () => (location.pathname.slice(BASE.length) || "/");

// ── каркас ──
const root = document.getElementById("app");
let top, view, dockNav, strips;

function frame() {
  root.innerHTML = `<div class="sky" aria-hidden="true"><i class="v"></i><i class="p"></i><i class="t"></i></div>
    <header class="top" id="top"></header>
    <main id="view" tabindex="-1"></main>
    <div class="dock"><div class="strips" id="strips" style="display:flex;flex-direction:column;gap:8px"></div>
      <nav aria-label="Разделы" id="dock"></nav></div>
    <div id="a11y-live" class="sr" aria-live="polite"></div>`;
  top = root.querySelector("#top");
  view = root.querySelector("#view");
  dockNav = root.querySelector("#dock");
  strips = root.querySelector("#strips");
  setStripHost(strips);
  drawTop();
  drawDock();
}

function drawTop() {
  const u = state.user;
  top.innerHTML = `<a class="mark" href="${BASE}/" aria-label="Nebula — на главную"><img src="/static/app/mark.png" alt="" width="42" height="42"></a>
    <div class="capsule tile" style="padding-top:0;padding-bottom:0">
      <button type="button" class="find" data-open-search aria-label="Умный поиск: рынки, трейдеры, теги">${icon("search", 16)}<span>Поиск рынков и трейдеров</span></button>
      <a class="bell" href="${BASE}/notify" aria-label="Уведомления${state.unread ? ": " + state.unread + " новых" : ""}">${icon("bell", 18)}${state.unread ? `<b>${state.unread > 9 ? "9+" : state.unread}</b>` : ""}</a>
      <button type="button" class="avatar-btn" data-account aria-label="Меню аккаунта"><span class="avatar" style="--h:${avatarHue(u?.username)}"></span>${icon("down", 12)}</button>
    </div>`;
  top.querySelector("[data-open-search]").onclick = () => go("/search");
  top.querySelector("[data-account]").onclick = accountMenu;
}

function drawDock() {
  const cur = tabOf(current?.screen);
  dockNav.innerHTML = TABS.map(([id, label, path, ic]) =>
    `<a href="${BASE}${path}" aria-label="${label}" ${id === cur ? 'aria-current="page"' : ""} data-tab="${id}">${icon(ic, 20)}</a>`).join("")
    + `<button type="button" aria-label="Меню" data-menu>${icon("menu", 20)}</button>`;
  dockNav.querySelector("[data-menu]").onclick = siteMenu;
}
function markDock() {
  const cur = tabOf(current?.screen);
  dockNav?.querySelectorAll("[data-tab]").forEach((a) => {
    if (a.dataset.tab === cur) a.setAttribute("aria-current", "page"); else a.removeAttribute("aria-current");
  });
}

// ── меню (SiteMenu, 3.19): кто вошёл, группы «Разделы» и «Аккаунт», выход удержанием ──
const MENU_NOTES = { "/notify": "Копии, сделки, автопилот", "/copy-trading": "Повторять сделки трейдеров", "/search": "Рынки, трейдеры, теги",
  "/watchlist": "Отмеченные рынки и люди", "/tags": "Все темы рынков", "/admin": "Приглашения и доступ", "/settings": "Вход, уведомления, устройство",
  "/install": "На экран «Домой» или APK",
  "/analytics": "Страх и жадность, развязки, расхождения", "/calendar": "Что решится в ближайшие дни", "/arbitrage": "Polymarket против Kalshi",
  "/wallets": "Polymarket и Limitless по адресу" };
function siteMenu() {
  const u = state.user, admin = !!u?.is_admin;
  const row = ([label, path, ic, count]) => `<a class="mrow" href="${path.startsWith("/install") ? path : BASE + path}">
    <span class="mic">${icon(ic, 19)}</span><span class="grow"><b>${label}</b><small>${MENU_NOTES[path] || ""}</small></span>
    ${count ? `<span class="badge">${count > 99 ? "99+" : count}</span>` : ""}${icon("next", 14)}</a>`;
  const group = (title, rows) => `<div class="mgroup"><span class="eyebrow">${title}</span><div class="tile mlist">${rows.map(row).join("")}</div></div>`;
  const s = sheet("Меню", `<div class="tile who"><span class="avatar big-av" style="--h:${avatarHue(u?.username)}">${esc((u?.username || "?").slice(0, 1).toUpperCase())}</span>
      <span class="grow"><b>${esc(u?.username || "")}</b><small>${admin ? "Администратор" : "Виртуальные счета"}</small></span>${admin ? `<span class="pill gold">Админ</span>` : ""}</div>
    ${group("Разделы", [["Уведомления", "/notify", "bell", state.unread], ["Копирование", "/copy-trading", "swap"], ["Поиск", "/search", "search"],
      ["Избранное", "/watchlist", "star"], ["Теги", "/tags", "grid"]])}
    ${group("Аналитика", [["Обзор", "/analytics", "trend"], ["Календарь", "/calendar", "clock"], ["Вилки", "/arbitrage", "bolt"], ["Мои кошельки", "/wallets", "bank"]])}
    ${group("Аккаунт", [...(admin ? [["Пользователи", "/admin", "people"]] : []), ["Настройки", "/settings", "sliders"], ["Установить приложение", "/install", "download"]])}
    <button type="button" class="tile leave" data-out>${icon("logout", 18)}<span class="grow">Выйти</span><small>удерживайте</small></button>
    <p class="muted small" style="text-align:center;margin:0">Nebula ${esc(VERSION)} в браузере</p>`);
  s.body.addEventListener("click", (e) => { if (e.target.closest("a.mrow[href^='/app']")) s.close(); });
  const out = s.body.querySelector("[data-out]");
  holdTo(out, () => { s.close(); logout(); }, { ms: 1200, say: "Удерживайте, чтобы выйти" });
  out.addEventListener("click", () => { out.querySelector("small").textContent = "Удерживайте"; out.classList.add("told"); });
}

async function accountMenu() {
  const u = state.user;
  const s = sheet(u?.username || "Аккаунт", `<span class="muted small">Виртуальные счета</span><div class="tile" data-accs>${skPage(72)}</div>
    <div class="list">
      <a class="li" href="${BASE}/portfolio">${icon("wallet", 18)}<span class="grow">Портфель</span></a>
      <a class="li" href="${BASE}/copy-trading">${icon("swap", 18)}<span class="grow">Копирование</span></a>
      <a class="li" href="${BASE}/autopilot">${icon("pilot", 18)}<span class="grow">Автопилот</span></a>
      ${u?.is_admin ? `<a class="li" href="${BASE}/admin">${icon("people", 18)}<span class="grow">Пользователи</span></a>` : ""}
      <a class="li" href="${BASE}/settings">${icon("sliders", 18)}<span class="grow">Настройки</span></a>
      <button type="button" class="li" data-mask>${icon(isMasked() ? "eye" : "eyeOff", 18)}<span class="grow">${isMasked() ? "Показать суммы" : "Скрыть суммы"}</span></button>
    </div>
    <button type="button" class="key white wide danger-text" data-out>Удерживайте, чтобы выйти</button>`);
  s.body.addEventListener("click", (e) => { if (e.target.closest("a[href^='/app']")) s.close(); });
  s.body.querySelector("[data-mask]").onclick = () => { setMasked(!isMasked()); s.close(); rerender(); tell(isMasked() ? "Суммы скрыты" : "Суммы снова видны"); };
  holdTo(s.body.querySelector("[data-out]"), () => { s.close(); logout(); }, { say: "Удерживайте, чтобы выйти" });
  const box = s.body.querySelector("[data-accs]");
  const load = async () => {
    try {
      const d = await api("/api/accounts/summary");
      const rows = (d.accounts || []).map((a) => {
        const label = a.kind === "main" ? "Собственные ставки" : a.id === d.autopilot_account_id ? "Автопилот" : (a.name || "Копирование");
        const path = a.kind === "main" ? "/portfolio" : `/portfolio?acc=${a.id}`;
        return [label, path, +a.total || 0];
      });
      const total = rows.reduce((t, r) => t + r[2], 0);
      box.innerHTML = `<div class="list"><div class="li"><span class="grow text2 small">Капитал всех счетов</span><b class="money">${usd(total)}</b></div>
        ${rows.map(([label, path, v]) => `<a class="li" href="${BASE}${path}"><span class="grow text2 small">${esc(label)}</span><b class="money">${usd(v)}</b></a>`).join("")}</div>`;
    } catch (e) { errorRow(box, e, load); }
  };
  load();
}

async function logout() {
  try { await api("/api/auth/logout", {}); } catch { /* всё равно выходим */ }
  state.user = null;
  location.href = BASE + "/";
}

// ── экраны ──
let current = null;            // { screen, arg, ctl, disposers }
let seq = 0;
const scrolls = new Map();     // прокрутка по записи истории

function ctxFor(entry, el) {
  const q = new URLSearchParams(location.search);
  return {
    el, arg: entry.arg, query: q, signal: entry.ctl.signal,
    active: () => current === entry && !entry.ctl.signal.aborted,
    onDispose: (fn) => entry.disposers.push(fn),
    live: (kinds, fn) => entry.disposers.push(listen(kinds, (k, d) => { if (current === entry) fn(k, d); })),
    every: (sec, fn) => {
      const t = setInterval(() => { if (!document.hidden && current === entry) fn(); }, sec * 1000);
      entry.disposers.push(() => clearInterval(t));
    },
    go, replace: (p) => go(p, { replace: true }), back,
    setQuery: (params) => {
      const u = new URL(location.href);
      for (const [k, v] of Object.entries(params)) { if (v == null || v === "") u.searchParams.delete(k); else u.searchParams.set(k, v); }
      history.replaceState(history.state, "", u.pathname + u.search);
    },
    refresh: () => rerender(true),
    title: (t) => { document.title = t ? `${t} — Nebula` : "Nebula"; },
  };
}

async function render({ keepScroll = false, quiet = false } = {}) {
  const path = local();
  const target = resolve(path);
  const id = ++seq;
  if (current) {
    if (!quiet) scrolls.set(current.key, scrollY);
    current.ctl.abort();
    current.disposers.forEach((fn) => { try { fn(); } catch { /* ignore */ } });
  }
  const entry = { screen: target?.[0] || "missing", arg: target?.[1], ctl: new AbortController(), disposers: [], key: history.state?.key || location.href };
  current = entry;
  markDock();
  const el = document.createElement("div");
  el.className = "page" + (quiet || keepScroll ? "" : " enter");
  if (!target) {
    el.innerHTML = `<div class="tile empty"><b>Страница не найдена</b><span>Такого раздела нет.</span><a class="key" href="${BASE}/">На главную</a></div>`;
    view.replaceChildren(el);
    return;
  }
  try {
    const mod = await SCREENS[entry.screen]();
    if (id !== seq) return;
    view.replaceChildren(el);
    if (!keepScroll && !quiet) scrollTo(0, scrolls.get(entry.key) || 0);
    await mod.default(ctxFor(entry, el));
  } catch (e) {
    if (id !== seq || e?.name === "AbortError") return;
    if (e instanceof SignedOut) return;
    view.replaceChildren(el);
    errorRow(el, e, () => render({ keepScroll: true }));
  }
}
function rerender(quiet = false) { return render({ keepScroll: true, quiet }); }

export function go(path, { replace = false } = {}) {
  const href = path.startsWith(BASE) ? path : appHref(path);
  if (!href.startsWith(BASE)) { location.href = href; return; }
  if (current) scrolls.set(current.key, scrollY);
  const key = Math.random().toString(36).slice(2);
  if (replace) history.replaceState({ key }, "", href); else history.pushState({ key }, "", href);
  render();
}
function back() {
  if (history.length > 1 && history.state?.key) history.back(); else go("/");
}

addEventListener("popstate", () => {
  if (layerOpen()) return;              // «назад» закрыл шторку (ui.js)
  if (history.state?.layer) return;
  render();
});

document.addEventListener("click", (e) => {
  if (e.defaultPrevented || e.button !== 0 || e.metaKey || e.ctrlKey || e.shiftKey || e.altKey) return;
  const a = e.target.closest?.("a[href]");
  if (!a || a.target === "_blank" || a.hasAttribute("download")) return;
  const href = a.getAttribute("href");
  if (!href.startsWith(BASE + "/") && href !== BASE) return;
  e.preventDefault();
  haptic(4);
  // повторное нажатие на текущий раздел — наверх
  if (a.closest("#dock") && a.getAttribute("aria-current") === "page" && local() === href.slice(BASE.length)) {
    scrollTo({ top: 0, behavior: "smooth" });
    return;
  }
  go(href);
});

// уведомление из пуша просит открыть адрес
navigator.serviceWorker?.addEventListener("message", (e) => { if (e.data?.nav) go(appHref(e.data.nav)); });

// ── вход (LoginScreen), первый запуск и приглашение ──
function loginScreen({ setup = false, invite = null } = {}) {
  document.title = "Вход — Nebula";
  const title = setup ? "Первый вход" : invite ? "Регистрация" : "Вход";
  const lead = setup ? "Создайте администратора: имя и пароль от 8 знаков."
    : invite ? "Вас пригласили в Nebula. Придумайте имя и пароль."
    : "Аналитика Polymarket и виртуальная торговля. Войдите тем же именем и паролем, что на сайте.";
  root.innerHTML = `<div class="sky" aria-hidden="true"><i class="v"></i><i class="p"></i><i class="t"></i></div>
    <div class="login-hero"></div>
    <main class="login">
      <div class="brand-row"><img src="/static/app/mark.png" alt="" width="52" height="52"></div>
      <h1 class="big" style="margin:0;color:#F3F0F8">Nebula</h1>
      <p style="margin:0;color:#B9B1CA">${esc(lead)}</p>
      <form class="tile stack" novalidate>
        <h2 class="h2" style="font-size:18px">${title}</h2>
        <input class="input" name="username" autocomplete="username" placeholder="Имя" aria-label="Имя" autocapitalize="none" spellcheck="false" required>
        <div class="input-wrap"><input class="input" name="password" type="password" autocomplete="${setup || invite ? "new-password" : "current-password"}" placeholder="Пароль" aria-label="Пароль" required>
          <button type="button" class="eye" aria-label="Показать пароль">${icon("eye", 20)}</button></div>
        <div class="error" role="alert" hidden></div>
        <button class="key wide" type="submit" disabled>${setup ? "Создать и войти" : invite ? "Зарегистрироваться" : "Войти"}</button>
      </form>
      ${!setup && !invite ? `<p class="note" style="text-align:center">${/iPhone|iPad/.test(navigator.userAgent) ? "Сохраните пароль, когда iPhone предложит, — дальше вход по Face ID или Touch ID одним касанием поля «Имя». " : ""}Нет аккаунта? Попросите у администратора ссылку-приглашение.</p>` : ""}
      <p class="note" style="text-align:center"><a class="link" href="/install">Установить на телефон</a></p>
    </main>`;
  const f = root.querySelector("form"), err = f.querySelector(".error"), submit = f.querySelector("[type=submit]");
  const check = () => { submit.disabled = !(f.username.value.trim() && f.password.value); };
  f.addEventListener("input", check);
  f.querySelector(".eye").onclick = (e) => {
    const shown = f.password.type === "text";
    f.password.type = shown ? "password" : "text";
    e.currentTarget.innerHTML = icon(shown ? "eye" : "eyeOff", 20);
    e.currentTarget.setAttribute("aria-label", shown ? "Показать пароль" : "Скрыть пароль");
  };
  f.onsubmit = async (e) => {
    e.preventDefault();
    if (submit.disabled) return;
    err.hidden = true;
    const restore = busy(submit, setup ? "Создаём…" : "Входим…");
    try {
      const body = { username: f.username.value.trim(), password: f.password.value };
      if (invite) await api("/api/auth/register", { ...body, token: invite });
      else await api(setup ? "/api/auth/setup" : "/api/auth/login", body);
      if (invite) history.replaceState(null, "", BASE + "/");
      await start();
    } catch (x) {
      restore();
      err.textContent = errorText(x);
      err.hidden = false;
      haptic(30);
    }
  };
  setTimeout(() => f.username.focus(), 50);
}

// ── запуск ──
async function start() {
  const q = new URLSearchParams(location.search);
  let s;
  try { s = await loadSession(); }
  catch (e) {
    root.innerHTML = `<main class="login"><div class="brand-row"><img src="/static/app/mark.png" alt="" width="52" height="52"></div><div data-err></div></main>`;
    errorRow(root.querySelector("[data-err]"), e, start);
    return;
  }
  if (location.pathname.startsWith(BASE + "/join") && q.get("token") && !s.user) return loginScreen({ invite: q.get("token") });
  if (!s.user) return loginScreen({ setup: s.setup });
  if (!history.state?.key) history.replaceState({ key: "root" }, "", location.pathname + location.search);
  setMasked(isMasked());
  frame();
  render();
}

onSignedOut(() => {
  if (!state.user) return;
  state.user = null;
  tell("Сессия закончилась — войдите снова");
  setTimeout(() => loginScreen(), 600);
});
listen("unread", () => { if (top) drawTop(); });
listen("notify", () => {});

// сети нет — полоса над доком (OfflineStrip)
function offline() {
  if (!strips) return;
  let el = strips.querySelector(".offline");
  if (navigator.onLine) { el?.remove(); return; }
  if (el) return;
  el = document.createElement("div");
  el.className = "strip offline";
  el.innerHTML = `${icon("alert", 18)}<span class="grow">Нет сети. Покажем свежие данные, когда связь вернётся</span>`;
  strips.append(el);
}
addEventListener("offline", offline);
addEventListener("online", () => { offline(); if (current) rerender(true); });

if ("serviceWorker" in navigator) navigator.serviceWorker.register("/sw.js").catch(() => {});
start();
export { setUnread };
