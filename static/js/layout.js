// Header, hot-traders strip, footer, mobile bar, search box, notifications, account menu, sign-in.
import "./palette.js";
import { patchHTML } from "./dom-update.js";
import { haptic, hapticsOn, holdConfirm, privacyOn, setHaptics, setPrivacy, swipeRows } from "./ui-nav.js";
import { installApp, togglePush } from "./pwa.js";
import { failText, passkeysDialog, passkeysSupported, signInWithPasskey } from "./passkey.js";
import { $, $$, ago, announce, api, avatar, compact, esc, go, guardSubmit, icon, loadSession, modal, pageScope, render, route, state, thumb, toast, unwrap, usd, pushLayer } from "./core.js";

export function brand() {
  return `<a href="/" class="brand" aria-label="Nebula — на главную"><span class="brand-mark">${icon("logo", 20)}</span><span class="brand-text"><small>Prediction studio</small><b>Nebula</b></span></a>`;
}

const NAV = [
  ["/", "Обзор"],
  ["/markets", "Рынки"],
  ["/traders", "Трейдеры"],
  ["/copy-trading", "Копирование", '<span class="hot-badge">ХИТ</span>'],
  ["/autopilot", "Автопилот", '<span class="hot-badge new">NEW</span>'],
];

function currentSection() {
  const [section, detail] = route().parts;
  return section === "event" || (section === "tags" && detail) ? "/markets" : "/" + (section || "");
}

// 1.27: the state of the live stream as a dot on the avatar: green — online, amber — reconnecting, grey — off.
const LIVE_TEXT = { on: "Онлайн: изменения приходят сразу", wait: "Переподключение… данные обновляются раз в 30 с", off: "Живой поток выключен" };
const liveDot = () => `<span class="live-state" title="${LIVE_TEXT[document.documentElement.dataset.live || "off"]}" aria-hidden="true"></span>`;
function setLive(stateName) {
  document.documentElement.dataset.live = stateName;
  for (const el of document.querySelectorAll(".live-state")) { el.removeAttribute("data-tip"); el.setAttribute("title", LIVE_TEXT[stateName]); }
}

export function header() {
  const cur = currentSection();
  const u = state.user, a = state.account;
  // 1.32: the header is updated in place: the menus, the account card and the nav indicator are not rebuilt per click
  patchHTML($("#top"), `<div class="wrap top-row">
    <button class="icon-btn nav-burger" data-mobile-menu aria-label="Меню">${icon("menu", 20)}</button>
    ${brand()}
    <button class="search-trigger" data-palette aria-label="Умный поиск: рынки, трейдеры, теги">${icon("search", 16)}<span>Поиск рынков и трейдеров</span></button>
    <nav class="main-nav" aria-label="Основная навигация">
      ${NAV.map(([href, label, extra]) => `<a href="${href}" class="${cur === href ? "cur" : ""}" ${cur === href ? 'aria-current="page"' : ""}>${label}${extra || ""}</a>`).join("")}
      <div class="dropdown more-menu">
        <button class="nav-btn" aria-expanded="false" aria-controls="top-more-links">Ещё ${icon("down", 13)}</button>
        <div class="menu mega" id="top-more-links"><a href="/tags">${icon("tag", 15)}<span><b>Теги</b><small>Темы Polymarket и сколько в них событий</small></span></a><a href="/search">${icon("search", 15)}<span><b>Умный поиск</b><small>Фразой: «крипто 30–70¢ до конца недели»</small></span></a><a href="/api">${icon("code", 15)}<span><b>API</b><small>JSON: рейтинг, рынки, сделки</small></span></a></div>
      </div>
    </nav>
    <div class="top-actions">
      <a href="/watchlist" aria-label="Избранное" class="watch-link ${cur === "/watchlist" ? "cur" : ""}" ${cur === "/watchlist" ? 'aria-current="page"' : ""}>${icon("star", 15)}<span>Избранное</span></a>
      <button class="search-box" data-palette aria-label="Умный поиск" aria-keyshortcuts="Control+K Meta+K /">
        ${icon("search", 15)}<span>Поиск рынков, трейдеров…</span>
      </button>
      ${u ? `<a href="/portfolio" class="pf-chip" ${cur === "/portfolio" ? 'aria-current="page"' : ""}><small>Портфель</small><b>${usd(a?.total ?? 0)}</b></a>
        <button class="btn btn-primary btn-sm" data-deposit>Пополнить</button>
        <div class="dropdown bell">
          <button class="icon-btn bell-btn" aria-label="Уведомления" aria-expanded="false" aria-controls="top-notifications">${icon("bell", 18)}${state.unread ? `<span class="dot">${state.unread > 9 ? "9+" : state.unread}</span>` : ""}</button>
          <div class="menu bell-menu" id="top-notifications"></div>
        </div>
        <div class="dropdown acct">
          <button class="acct-btn" aria-expanded="false" aria-controls="top-account-links" aria-label="Меню аккаунта">${liveDot()}${avatar("0x" + (u.username || "").padEnd(4, "0").slice(0, 4).split("").map((c) => c.charCodeAt(0).toString(16)).join("").slice(0, 4), "", u.username, 26)}${icon("down", 13)}</button>
          <div class="menu" id="top-account-links">
            <div class="menu-head"><b>${esc(u.username)}</b><small>Виртуальные счета</small></div>
            <div class="acc-card" id="acc-card"><div class="sk-line"></div></div>
            <a href="/portfolio">${icon("wallet", 15)} Портфель</a>
            <a href="/copy-trading">${icon("copy", 15)} Копирование</a>
            <a href="/autopilot">${icon("pilot", 15)} Автопилот</a>
            ${u.is_admin ? `<a href="/admin">${icon("users", 15)} Пользователи</a>` : ""}
            <a href="/settings">${icon("sliders", 15)} Настройки</a>
            <button class="danger" data-logout>${icon("logout", 15)} Выйти</button>
          </div>
        </div>`
      : state.sessionKnown ? `<button class="btn btn-primary btn-sm" data-login>Войти</button>` : '<span class="sk-line acc-wait" aria-hidden="true"></span>'}
    </div>
  </div>`, { preserve: ["#acc-card", "#top-notifications"] });
}

export function footer() {
  $("#foot").innerHTML = `<div class="wrap foot-grid">
    <div class="foot-brand">${brand()}<p>Практическая аналитика рынков прогнозов.</p></div>
    <div><h3>Данные Polymarket</h3><a href="/traders">Трейдеры</a><a href="/markets">Рынки</a><a href="/tags">Теги</a></div>
    <div><h3>Ресурсы</h3><a href="/api">API</a><a href="/search">Поиск</a></div>
    <div><h3>Аккаунт</h3><a href="/portfolio">Портфель</a><a href="/copy-trading">Копирование</a><a href="/autopilot">Автопилот</a><a href="/watchlist">Избранное</a></div>
  </div>
  <div class="wrap foot-copy">© ${new Date().getFullYear()} Nebula · Данные Polymarket и DefiLlama. Торговля виртуальная, ключи кошелька не нужны.</div>`;
}

export function mobileBar() {
  const cur = currentSection();
  const items = [["/", "Главная", "home"], ["/markets", "Рынки", "chart"], ["/traders", "Трейдеры", "users"],
    ["/autopilot", "Автопилот", "pilot"], ["/portfolio", "Портфель", "wallet"], ["#menu", "Меню", "menu"]];
  // 1.35: the dock shows icons; the name is read aloud and appears next to the icon when the dock shrinks
  patchHTML($("#mobile"), items.map(([href, label, ic]) => href === "#menu"
    ? `<button data-mobile-menu aria-label="${label}">${icon(ic, 20)}<span>${label}</span></button>`
    : `<a href="${href}" aria-label="${label}" class="${cur === href ? "cur" : ""}" ${cur === href ? 'aria-current="page"' : ""}>${icon(ic, 20)}<span>${label}</span></a>`).join(""));
}

// ------------------------------------------------------------ hot traders strip
const HOT_PAGES = new Set(["", "traders", "watchlist", "portfolio"]);
let hotCache = null, hotAt = 0;
// 1.30: markets pinned to the watchlist with their live price, at the start of the strip
const pinCache = new Map();
async function pins() {
  if (!state.user) return "";
  const evs = [...state.watch.values()].filter((w) => w.kind === "event").slice(0, 3);
  if (!evs.length) return "";
  const out = await Promise.all(evs.map(async (w) => {
    let c = pinCache.get(w.key);
    if (!c || Date.now() - c.at > 60000) {
      try {
        const ev = unwrap(await api("/api/event?slug=" + encodeURIComponent(w.key), undefined, { background: true }));
        const k = (ev.contracts || []).find((x) => !x.closed);
        c = { at: Date.now(), p: k?.outcomes?.[0]?.price, was: c?.p };
        pinCache.set(w.key, c);
      } catch { return ""; }
    }
    const fl = c.was != null && c.p != null && c.p !== c.was ? (c.p > c.was ? "hs-up" : "hs-down") : "";
    return `<a class="hs-pin ${fl}" href="/event/${encodeURIComponent(w.key)}" data-tip="${esc(w.label || w.key)}">${icon("star", 12)}<span>${esc((w.label || w.key).slice(0, 22))}</span><b>${c.p == null ? "—" : Math.round(c.p * 100) + "¢"}</b></a>`;
  }));
  return `<div class="hs-pins">${out.join("")}</div>`;
}
// 1.30: a trader whose 15-day figure moved since the last look flashes green or red once
const hotSeen = new Map();
function hotFlash(t) {
  const was = hotSeen.get(t.wallet), now = t.pct_15d ?? t.pnl;
  hotSeen.set(t.wallet, now);
  return was == null || now == null || was === now ? "" : now > was ? "hs-up" : "hs-down";
}
export async function hotStrip() {
  const host = $("#hotstrip");
  const page = route().parts[0] || "";
  if (!HOT_PAGES.has(page)) {
    host.hidden = true;
    return;
  }
  host.hidden = false;
  if (!hotCache || Date.now() - hotAt > 120000) {
    try {
      hotCache = await api("/api/hot", undefined, { background: true });
      hotAt = Date.now();
    } catch {
      hotCache = hotCache || [];
    }
  }
  if (!hotCache.length) {
    host.innerHTML = `<div class="wrap hs-row">${await pins()}<a class="hs-label" href="/traders">${icon("fire", 14)} Популярные трейдеры ${icon("right", 12)}</a><span class="muted small">Рейтинг загружается…</span></div>`;
    return;
  }
  const item = (t) => `<a class="hs-item ${hotFlash(t)}" href="/traders/${t.wallet}"><small>#${t.hot_rank}</small>${avatar(t.wallet, t.image, t.name, 18)}<b>${esc(t.name || t.wallet.slice(0, 6) + "…")}</b>${t.pct_15d != null ? `<span class="${t.pct_15d >= 0 ? "up" : "down"}">${t.pct_15d >= 0 ? "▲" : "▼"} ${Math.abs(t.pct_15d).toLocaleString("ru-RU", { maximumFractionDigits: 1 })}%</span>` : `<span class="up">${compact(t.pnl)}</span>`}</a>`;
  const run = hotCache.map(item).join("");
  const pinned = await pins();
  const sig = hotCache.map((t) => t.wallet + t.pct_15d).join() + pinned;
  if (host.dataset.sig === sig) return;
  host.dataset.sig = sig;
  patchHTML(host, `<div class="wrap hs-row">${pinned}<a class="hs-label" href="/traders">${icon("fire", 14)} Популярные трейдеры ${icon("right", 12)}</a><div class="hs-viewport"><div class="hs-track"><div class="hs-run">${run}</div><div class="hs-run" aria-hidden="true">${run}</div></div></div></div>`);
  $$('.hs-run[aria-hidden="true"] a', host).forEach((a) => (a.tabIndex = -1));
}

// ------------------------------------------------------------ dropdowns
export function closeDropdown(dropdown, restoreFocus = false) {
  dropdown.classList.remove("open");
  dropdown._layerDone?.();   // 1.45
  dropdown._layerDone = null;
  const trigger = dropdown.querySelector(":scope > button");
  trigger?.setAttribute("aria-expanded", "false");
  if (restoreFocus) trigger?.focus({ preventScroll: true });
}

document.addEventListener("click", async (e) => {
  const btn = e.target.closest(".dropdown > button");
  const open = $$(".dropdown.open");
  for (const d of open) if (btn ? d !== btn.parentElement : !d.contains(e.target)) {
    closeDropdown(d);
  }
  if (btn) {
    const d = btn.parentElement;
    const on = d.classList.toggle("open");
    btn.setAttribute("aria-expanded", on);
    // 1.45: an open menu is a layer — the phone's back closes it
    if (on) d._layerDone = pushLayer(() => closeDropdown(d), d);
    else { d._layerDone?.(); d._layerDone = null; }
    if (on && d.classList.contains("bell")) loadBell(d.querySelector(".bell-menu"));
    if (on && d.classList.contains("acct")) {
      loadAccCard(d.querySelector("#acc-card"));
    }
  } else if (e.target.closest(".menu a, .menu button")) {
    for (const d of $$(".dropdown.open")) closeDropdown(d);
  }
});

document.addEventListener("keydown", (event) => {
  const dropdown = event.target.closest?.(".dropdown");
  if (!dropdown) return;
  if (event.key === "Escape" && dropdown.classList.contains("open")) {
    event.preventDefault(); event.stopPropagation();
    closeDropdown(dropdown, true);
    return;
  }
  const menu = dropdown.querySelector(":scope > .menu");
  // Filters retain ordinary form keyboard behaviour; arrow keys must keep editing fields.
  if (!menu || menu.querySelector("input, select, textarea")) return;
  const trigger = dropdown.querySelector(":scope > button");
  const fromTrigger = event.target === trigger || trigger?.contains(event.target);
  if (!["ArrowDown", "ArrowUp", "Home", "End"].includes(event.key) ||
      (fromTrigger && ["Home", "End"].includes(event.key))) return;
  if (!dropdown.classList.contains("open")) {
    if (!fromTrigger) return;
    trigger.click();
  }
  const items = [...menu.querySelectorAll("a[href], button:not(:disabled)")].filter((item) => item.getClientRects().length);
  if (!items.length) return;
  event.preventDefault();
  const current = items.indexOf(document.activeElement);
  const index = event.key === "Home" ? 0 : event.key === "End" ? items.length - 1 :
    fromTrigger ? (event.key === "ArrowUp" ? items.length - 1 : 0) :
    (current + (event.key === "ArrowDown" ? 1 : -1) + items.length) % items.length;
  items[index].focus();
});

document.addEventListener("focusin", (event) => {
  for (const dropdown of $$(".dropdown.open")) if (!dropdown.contains(event.target)) closeDropdown(dropdown);
});

// 1.30: the account menu shows every virtual account with its capital; a tap opens it in the portfolio
async function loadAccCard(box) {
  if (!box) return;
  try {
    const d = await api("/api/accounts/summary", undefined, { background: true });
    const total = d.accounts.reduce((a, x) => a + (x.total || 0), 0);
    const label = (x) => x.kind === "main" ? "Собственные ставки" : x.id === d.autopilot_account_id ? "Автопилот" : (x.name || "Копирование");
    box.innerHTML = `<div class="acc-total"><span>Капитал всех счетов</span><b>${usd(total)}</b></div>${d.accounts.map((x) => `<a href="/portfolio${x.kind === "main" ? "" : "?acc=" + x.id}"><span>${esc(label(x))}</span><b class="num">${usd(x.total)}</b></a>`).join("")}`;
  } catch { box.innerHTML = ""; }
}

async function loadBell(box) {
  box.innerHTML = '<div class="sp-note">Загрузка…</div>';
  try {
    const n = await api("/api/notifications", undefined, { background: true });
    // 1.30: groups — copies, autopilot, searches; a tab shows only its kind
    const group = (r) => /автопилот|состав|скамейк/i.test(r.title + r.body) ? "ap" : /поиск|нов(ые|ое) (рынк|совпад)/i.test(r.title + r.body) ? "search" : "copy";
    const tabs = [["", "Все"], ["copy", "Копии"], ["ap", "Автопилот"], ["search", "Поиски"]].filter(([k]) => !k || n.rows.some((r) => group(r) === k));
    // 1.36 (UI Lab 6): «пока вас не было» on top, then the notifications in groups with counts; a swipe hides one
    const dg = n.digest;
    const plural = (k, one, few, many) => (k % 10 === 1 && k % 100 !== 11 ? one : k % 10 >= 2 && k % 10 <= 4 && (k % 100 < 10 || k % 100 >= 20) ? few : many);
    const sinceTxt = (t) => { const d = new Date(t * 1000), today = new Date(); return d.toDateString() === today.toDateString() ? "с " + d.toLocaleTimeString("ru-RU", { hour: "2-digit", minute: "2-digit" }) : "с " + d.toLocaleDateString("ru-RU", { day: "numeric", month: "short" }); };
    const digestHtml = dg ? `<div class="bell-digest"><small>Пока вас не было · ${sinceTxt(dg.since)}</small>${dg.result != null && Math.abs(dg.result) >= 0.01 ? `<b class="${dg.result >= 0 ? "up" : "down"}">${dg.result >= 0 ? "+" : "−"}${usd(Math.abs(dg.result))}</b><em>итог автопилота</em>` : ""}
      <span>${[dg.copy ? `${dg.copy} ${plural(dg.copy, "копия", "копии", "копий")}` : "", dg.autopilot ? `${dg.autopilot} ${plural(dg.autopilot, "решение", "решения", "решений")} автопилота` : "", dg.search ? `${dg.search} по поискам` : ""].filter(Boolean).join(" · ")}</span></div>` : "";
    const GROUPS = [["copy", "К", "Копии"], ["ap", "А", "Автопилот"], ["search", "П", "Поиски"]];
    const item = (r) => `<div class="note-sw" data-nid="${r.id}"><a href="${esc(r.link || "/copy-trading")}" class="note ${r.read ? "" : "unread"}" data-group="${group(r)}"><b>${esc(r.title)}</b><span>${esc(r.body)}</span><small>${ago(r.at)}</small></a></div>`;
    const groupsHtml = GROUPS.map(([k, ic, title]) => {
      const rows = n.rows.slice(0, 40).filter((r) => group(r) === k);
      if (!rows.length) return "";
      const fresh = rows.filter((r) => !r.read).length;
      return `<section class="bell-group" data-group="${k}"><header><span class="bg-ic bg-${k}">${ic}</span><b>${title} · ${rows.length}</b>${fresh ? `<small>${fresh} ${plural(fresh, "новое", "новых", "новых")}</small>` : ""}</header>
        ${rows.slice(0, 4).map(item).join("")}${rows.length > 4 ? `<details class="bg-more"><summary>Ещё ${rows.length - 4}</summary>${rows.slice(4).map(item).join("")}</details>` : ""}</section>`;
    }).join("");
    box.innerHTML = `<div class="menu-head"><b>Уведомления</b></div>${digestHtml}${n.rows.length && tabs.length > 2 ? `<div class="bell-tabs">${tabs.map(([k, l]) => `<button type="button" data-bell="${k}" class="chip ${k ? "" : "on"}">${l}</button>`).join("")}</div>` : ""}` + (n.rows.length
      ? groupsHtml
      : '<div class="sp-note">Пока нет уведомлений. Здесь появятся сработавшие копии сделок.</div>');
    box.onclick = (e) => {
      const t = e.target.closest("[data-bell]");
      if (!t) return;
      e.preventDefault();
      e.stopPropagation();
      box.querySelectorAll("[data-bell]").forEach((x) => x.classList.toggle("on", x === t));
      box.querySelectorAll(".bell-group").forEach((x) => { x.hidden = !!t.dataset.bell && x.dataset.group !== t.dataset.bell; });
    };
    swipeRows(box, ".note-sw", (row) => {
      api("/api/notifications/hide", { id: Number(row.dataset.nid) }).catch(() => {});
      const g = row.closest(".bell-group");
      row.remove();
      if (g && !g.querySelector(".note-sw")) g.remove();
      announce("Уведомление скрыто");
    }, { part: ".note", label: "Скрыть" });
    if (n.unread) {
      await api("/api/notifications/read", {});
      state.unread = 0;
      $(".bell-btn .dot")?.remove();
    }
  } catch (err) {
    box.innerHTML = `<div class="sp-note">${esc(err.message)}</div>`;
  }
}

// One event channel and one refresh scheduler per visible browser tab.
let lastSeen = 0, live = null, liveUser = null, refreshTimer = 0;
let lastChip = 0, lastQuiet = Date.now(), reconnecting = false;
// 1.38: the id of the last live event seen; a new connection sends it and gets only what was missed
let lastId = "", resumeCheck = 0;
const pendingPages = new Set();
const USER_PAGES = ["portfolio", "copy-trading", "autopilot"];
const PUBLIC_EVERY = { "": 60, markets: 60, traders: 60, tags: 60, watchlist: 60 };

function refreshSoon(pages = USER_PAGES) {
  for (const page of pages) pendingPages.add(page);
  if (refreshTimer || document.hidden) return;
  // Coalesce bursts without a sliding debounce: a continuous price stream must
  // neither starve updates nor rebuild a page on every individual tick.
  refreshTimer = setTimeout(flushRefresh, Math.max(500, 5000 - (Date.now() - lastQuiet)));
}
async function flushRefresh() {
  refreshTimer = 0;
  if (document.hidden) return;
  updateChip();
  const page = route().parts[0] || "";
  const relevant = pendingPages.has(page);
  pendingPages.clear();
  if (!relevant) return;
  const result = await state.quietRefresh?.();
  if (result) lastQuiet = Date.now();
  else if (result === null && page === (route().parts[0] || "")) {
    // A gesture, form or dialog deferred the update; keep one pending attempt
    // instead of losing the event or starting an interval for each event.
    pendingPages.add(page);
    if (!refreshTimer) refreshTimer = setTimeout(flushRefresh, 1200);
  }
}

async function updateChip({ force = false } = {}) {
  if (!state.user || document.hidden || (!force && Date.now() - lastChip < 10000)) return;
  lastChip = Date.now();
  try {
    // Balance changes do not require downloading the entire watchlist again.
    await loadSession({ watch: false });
    const chip = document.querySelector(".pf-chip b");
    if (chip && state.account) chip.textContent = usd(state.account.total ?? 0);
  } catch { /* Retry on the next event. */ }
}

function closeLive() {
  live?.close();
  live = null;
  setLive("off");
}
function connectLive() {
  const user = state.user?.id ?? null;
  if (liveUser !== user) {
    closeLive();
    liveUser = user;
    lastSeen = 0;
    lastChip = 0;
    reconnecting = false;
    lastId = "";
  }
  if (live || !user || document.hidden || !window.EventSource) return;
  live = new EventSource("/api/stream" + (lastId ? "?last=" + encodeURIComponent(lastId) : ""));
  setLive("wait");
  live.onopen = () => {
    setLive("on");
    // without an id the server cannot say what was missed: refresh as before; with one it replays or says «resync»
    if (reconnecting && !lastId) refreshSoon();
    reconnecting = true;
  };
  const seen = (e) => { if (e.lastEventId) lastId = e.lastEventId; };
  for (const kind of ["hello", "resumed", "notify", "copy", "fill", "account", "prices", "autopilot", "resync"]) live.addEventListener(kind, seen);
  live.addEventListener("resync", () => {
    checkNotifications();
    updateChip({ force: true });
    refreshSoon();
  });
  live.addEventListener("notify", () => checkNotifications());
  for (const kind of ["copy", "fill", "account", "prices"]) live.addEventListener(kind, () => refreshSoon());
  // 1.35: a copy says who and what — the live capsule shows it for a moment
  live.addEventListener("copy", (e) => {
    let detail = {};
    try { detail = JSON.parse(e.data || "{}"); } catch { /* an old server sends nothing */ }
    document.dispatchEvent(new CustomEvent("nebula:copy", { detail }));
  });
  live.addEventListener("autopilot", () => refreshSoon(["autopilot"]));
  live.onerror = () => {
    if (!state.user || document.hidden) closeLive();
    else setLive(live?.readyState === 1 ? "on" : "wait");
  };
}

document.addEventListener("nebula:session", connectLive);
setInterval(async () => {
  if (document.hidden) return;
  const page = route().parts[0] || "";
  // User pages still reconcile once a minute with a healthy stream, and every
  // thirty seconds while it is unavailable (events may be missed during sleep).
  const every = PUBLIC_EVERY[page] ?? (USER_PAGES.includes(page) ? (live?.readyState === 1 ? 60 : 30) : null);
  if (every && Date.now() - Math.max(lastQuiet, state.pageLoadedAt || 0) >= every * 1000) {
    if (await state.quietRefresh?.()) lastQuiet = Date.now();
  }
}, 5000);

document.addEventListener("visibilitychange", () => {
  if (document.hidden) {
    closeLive();
    clearTimeout(refreshTimer);
    refreshTimer = 0;
    return;
  }
  connectLive();
  if (Date.now() - lastQuiet < 10000) return;
  const catchUp = () => {
    updateChip({ force: true });
    checkNotifications();
    refreshSoon([route().parts[0] || ""]);
  };
  // 1.38: with an id the stream itself brings what was missed (or «resync»); refresh only if it does not open
  if (!lastId) return catchUp();
  clearTimeout(resumeCheck);
  resumeCheck = setTimeout(() => { if (!document.hidden && live?.readyState !== 1) catchUp(); }, 4000);
});
addEventListener("pagehide", closeLive);
setInterval(() => {
  if (document.hidden) return;
  connectLive();
  if (!live || live.readyState !== 1) {
    checkNotifications();
    updateChip();
  }
}, 30000);
setTimeout(connectLive, 1500);

async function checkNotifications() {
  if (!state.user || document.hidden) return;
  const user = state.user.id;
  try {
    const n = await api("/api/notifications", undefined, { background: true });
    if (state.user?.id !== user) return;
    const fresh = n.rows.filter((r) => !r.read && r.id > lastSeen);
    if (lastSeen) for (const r of fresh.slice(0, 3).reverse()) toast(r.title + " — " + r.body);
    lastSeen = Math.max(lastSeen, ...n.rows.map((r) => r.id), 0);
    if (n.unread !== state.unread) {
      state.unread = n.unread;
      const btn = $(".bell-btn");
      btn?.querySelector(".dot")?.remove();
      if (btn && n.unread) btn.insertAdjacentHTML("beforeend", `<span class="dot">${n.unread > 9 ? "9+" : n.unread}</span>`);
    }
  } catch { /* Offline: keep the last known count. */ }
}

// ------------------------------------------------------------ account actions
document.addEventListener("click", async (e) => {
  if (e.target.closest("[data-login]")) return loginDialog();
  if (e.target.closest("[data-logout]")) {
    await api("/api/auth/logout", {});
    await loadSession();
    toast("Вы вышли из аккаунта");
    go("/");
  }
  if (e.target.closest("[data-password]")) return passwordDialog();
  if (e.target.closest("[data-passkeys]")) return passkeysDialog();
  const dens = e.target.closest("button[data-density]");
  if (dens) {
    const next = document.documentElement.dataset.density === "dense" ? "comfy" : "dense";
    import("./ui-lab.js").then((m) => m.setDensity(next));
    dens.querySelector(".acc-on").textContent = next === "dense" ? "вкл" : "выкл";
    return;
  }
  // 1.36 (UI Lab 6): install to the home screen, pushes and vibration from the account menu
  if (e.target.closest("button[data-install]")) return installApp();
  const pb = e.target.closest("button[data-push]");
  if (pb) return togglePush(pb);
  // 1.37 (UI Lab 7, H2): blur the money on screen; holding a figure shows it
  const pv = e.target.closest("button[data-privacy]");
  if (pv) {
    setPrivacy(!privacyOn());
    pv.querySelector("[data-privacy-state]").textContent = privacyOn() ? "вкл" : "выкл";
    toast(privacyOn() ? "Суммы скрыты: удерживайте сумму, чтобы увидеть" : "Суммы снова видны");
    return;
  }
  const hb = e.target.closest("button[data-haptics]");
  if (hb) {
    setHaptics(!hapticsOn());
    hb.querySelector("[data-haptics-state]").textContent = hapticsOn() ? "вкл" : "выкл";
    haptic([20]);
    return;
  }
  const dep = e.target.closest("[data-deposit]");
  if (dep) return moneyDialog("deposit", dep.dataset.account);
  const wd = e.target.closest("[data-withdraw]");
  if (wd) return moneyDialog("withdraw", wd.dataset.account);
  if (e.target.closest("[data-mobile-menu]")) return mobileMenu();
});

export function loginDialog(reason = "") {
  if (state.setup) return go("/setup");
  const d = modal("Вход в Nebula", `${reason ? `<p class="muted">${esc(reason)}</p>` : ""}
    <form class="form" id="login-form">
      <label>Логин<input name="username" autocomplete="username" required></label>
      <label>Пароль<input name="password" type="password" autocomplete="current-password" required></label>
      <p class="form-error" hidden></p>
      <button class="btn btn-primary btn-block">Войти</button>
      ${passkeysSupported() ? `<button class="btn btn-block" type="button" id="login-passkey">${icon("key", 15)} Войти по отпечатку или лицу</button>` : ""}
      <p class="muted small">Нет аккаунта? Попросите у администратора ссылку-приглашение.</p>
    </form>`);
  const f = $("#login-form", d);
  f.username.focus();
  const pk = $("#login-passkey", d);
  if (pk) pk.onclick = async () => {
    try {
      await signInWithPasskey();
      await loadSession();
      d.close();
      toast("Добро пожаловать, " + state.user.username);
      render();
    } catch (err) {
      const p = $(".form-error", f);
      p.textContent = failText(err);
      p.hidden = false;
    }
  };
  f.onsubmit = async (ev) => {
    ev.preventDefault();
    try {
      await api("/api/auth/login", { username: f.username.value, password: f.password.value });
      await loadSession();
      d.close();
      toast("Добро пожаловать, " + state.user.username);
      render();
    } catch (err) {
      const p = $(".form-error", f);
      p.textContent = err.message;
      p.hidden = false;
    }
  };
}
state.requireLogin = loginDialog;

function passwordDialog() {
  const d = modal("Смена пароля", `<form class="form" id="pw-form">
    <label>Текущий пароль<input name="current" type="password" autocomplete="current-password" required></label>
    <label>Новый пароль<input name="password" type="password" autocomplete="new-password" minlength="8" required></label>
    <label>Повторите новый пароль<input name="again" type="password" autocomplete="new-password" minlength="8" required></label>
    <p class="form-error" hidden></p>
    <button class="btn btn-primary btn-block">Сохранить пароль</button></form>`);
  const f = $("#pw-form", d);
  f.onsubmit = async (ev) => {
    ev.preventDefault();
    const err = $(".form-error", f);
    if (f.password.value !== f.again.value) {
      err.textContent = "Пароли не совпадают";
      err.hidden = false;
      return;
    }
    try {
      await api("/api/auth/password", { current: f.current.value, password: f.password.value });
      d.close();
      toast("Пароль изменён. Другие сеансы завершены.");
    } catch (e2) {
      err.textContent = e2.message;
      err.hidden = false;
    }
  };
}

export function moneyDialog(kind, accountId) {
  if (!state.user) return loginDialog();
  const deposit = kind === "deposit";
  const d = modal(deposit ? "Пополнить виртуальный счёт" : "Вывести с виртуального счёта", `
    <p class="muted">${deposit ? "Добавьте виртуальные доллары на счёт. Реальные деньги не используются." : "Свободные средства будут списаны с виртуального счёта."}</p>
    <form class="form" id="money-form">
      <label>Сумма, $<input name="amount" type="number" min="1" step="0.01" inputmode="decimal" required></label>
      <div class="chips">${[100, 500, 1000, 5000].map((v) => `<button type="button" class="chip" data-v="${v}">$${v.toLocaleString("ru-RU")}</button>`).join("")}</div>
      <p class="form-error" hidden></p>
      <button class="btn btn-primary btn-block">${deposit ? "Пополнить" : "Вывести"}</button>
    </form>`);
  const f = $("#money-form", d);
  // 1.35: taking money out on a touch screen is a 1.2 s hold (UI Lab 5, C2); Enter in the amount still submits
  if (!deposit) holdConfirm(f.querySelector("button.btn-primary"));
  // 1.44 (Ш5): a sum typed and then pulled away comes back on the next opening (10 minutes, this tab only)
  const draftKey = "nb:money:" + kind + ":" + (accountId || "main");
  try { const dr = JSON.parse(sessionStorage.getItem(draftKey) || "null"); if (dr && Date.now() - dr.at < 600000) f.amount.value = dr.v; } catch { /* no storage */ }
  const keep = () => { try { if (f.amount.value) sessionStorage.setItem(draftKey, JSON.stringify({ v: f.amount.value, at: Date.now() })); else sessionStorage.removeItem(draftKey); } catch { /* no storage */ } };
  f.addEventListener("input", keep);
  f.addEventListener("click", () => setTimeout(keep, 0));
  f.amount.focus();
  f.addEventListener("click", (e) => {
    const c = e.target.closest("[data-v]");
    if (c) f.amount.value = c.dataset.v;
  });
  f.onsubmit = guardSubmit(f, async (ev) => {
    ev.preventDefault();
    try {
      await api("/api/account/" + kind, { id: accountId ? Number(accountId) : undefined, amount: Number(f.amount.value) });
      try { sessionStorage.removeItem(draftKey); } catch { /* no storage */ }
      d.close();
      await loadSession();
      toast(deposit ? "Счёт пополнен" : "Средства выведены");
      // 1.32: the balance changes in place; the page is not rebuilt
      const scope = pageScope($("#main"));
      if (scope.refreshable) scope.update().catch(() => render());
      else render();
    } catch (err) {
      const p = $(".form-error", f);
      p.textContent = err.message;
      p.hidden = false;
    }
  });
}

function mobileMenu() {
  const u = state.user;
  const d = modal("Меню", `<nav class="mobile-menu">
    <a href="/markets">${icon("chart", 18)} Рынки</a><a href="/traders">${icon("users", 18)} Трейдеры</a>
    <a href="/copy-trading">${icon("copy", 18)} Копирование</a><a href="/autopilot">${icon("pilot", 18)} Автопилот</a>
    <a href="/portfolio">${icon("wallet", 18)} Портфель</a><a href="/search">${icon("search", 18)} Поиск</a>
    <a href="/watchlist">${icon("star", 18)} Избранное</a><a href="/tags">${icon("tag", 18)} Теги</a><a href="/api">${icon("api", 18)} API</a>
    ${u?.is_admin ? `<a href="/admin">${icon("users", 18)} Пользователи</a>` : ""}
    ${u ? `<a href="/settings">${icon("sliders", 18)} Настройки</a><button data-logout class="danger">${icon("logout", 18)} Выйти</button>` : `<button data-login>${icon("user", 18)} Войти</button>`}
  </nav>`);
  d.addEventListener("click", (e) => e.target.closest("a, button[data-login], button[data-logout], button[data-password]") && d.close());
}

// ------------------------------------------------------------ setup screen (first start)
export function setupPage(main) {
  main.innerHTML = `<div class="auth-page">
    <div class="auth-card">
      ${brand()}
      <h1>Создайте учётную запись</h1>
      <p class="muted">Первый запуск. Придумайте логин и пароль — с ними вы будете входить в портфель, копирование и избранное. На счёт будет зачислено $1 000 виртуальных долларов.</p>
      <form class="form" id="setup-form">
        <label>Логин<input name="username" autocomplete="username" minlength="3" required placeholder="например, trader"></label>
        <label>Пароль<input name="password" type="password" autocomplete="new-password" minlength="8" required></label>
        <label>Повторите пароль<input name="again" type="password" autocomplete="new-password" minlength="8" required></label>
        <p class="form-error" hidden></p>
        <button class="btn btn-primary btn-block">Создать и войти</button>
      </form>
    </div></div>`;
  const f = $("#setup-form", main);
  f.onsubmit = async (ev) => {
    ev.preventDefault();
    const err = $(".form-error", f);
    if (f.password.value !== f.again.value) {
      err.textContent = "Пароли не совпадают";
      err.hidden = false;
      return;
    }
    try {
      await api("/api/auth/setup", { username: f.username.value, password: f.password.value });
      await loadSession();
      toast("Учётная запись создана");
      go("/");
    } catch (e) {
      err.textContent = e.message;
      err.hidden = false;
    }
  };
}

export function needLogin(main, title, text) {
  main.innerHTML = `<div class="gate"><span class="gate-ic">${icon("user", 22)}</span><h2>${esc(title)}</h2><p>${esc(text)}</p><button class="btn btn-primary" data-login>Войти</button></div>`;
}
