// Page modules load on demand. A navigation owns one mounted main element and scope.
import { $, announce, errorBox, loadSession, onRoute, pageScope, render, route, state, toast } from "./core.js";
import { footer, header, hotStrip, mobileBar, setupPage } from "./layout.js";
import { startMotion } from "./ui-motion.js";
import { startShell } from "./ui-shell.js";
import { morphSwap, startNav } from "./ui-nav.js";
import { startPwa } from "./pwa.js";
import { rumNavShown, rumNavStart, startRum } from "./rum.js";
import { progressEnd, progressStart, startLab, tour } from "./ui-lab.js";
import { captureHorizontalScroll, restoreHorizontalScroll, captureActiveLinks, revealActiveLinks, markCurrentLinks } from "./page-lifecycle.js";

const TITLES = { "": "Аналитика Polymarket", traders: "Трейдеры", markets: "Рынки", "copy-trading": "Копирование", portfolio: "Портфель",
  watchlist: "Избранное", tags: "Теги", search: "Поиск", api: "API", autopilot: "Автопилот",
  admin: "Пользователи", join: "Регистрация" };
let lastPath = null, mounted = null, dirty = false, lastInteraction = 0, inputRevision = 0;
// 1.32: the next page is built out of sight while the current one stays on screen; it is shown when its data is
// in (or after HOLD_MS), so a tab, a sort or a link never flashes a skeleton over the whole page.
const HOLD_MS = 1200;
let pending = null;

async function page(main, scope) {
  const { parts } = route();
  const [a, b] = parts;
  if (state.setup && a !== "setup") return setupPage(main);
  let module, name, parameter;
  switch (a) {
    case undefined:
    case "setup":
      if (a === "setup" && state.setup) return setupPage(main);
      module = import("./pages/home.js"); name = "homePage"; break;
    case "traders":
      if (b && /^0x[0-9a-fA-F]{40}$/.test(b)) {
        module = import("./pages/trader.js"); name = "traderPage"; parameter = b;
      } else { module = import("./pages/traders.js"); name = "tradersPage"; }
      break;
    case "event":
      module = b ? import("./pages/event.js") : import("./pages/browse.js");
      name = b ? "eventPage" : "marketsPage"; parameter = b; break;
    case "markets": module = import("./pages/browse.js"); name = "marketsPage"; break;
    case "tags": module = import("./pages/browse.js"); name = b ? "tagPage" : "tagsPage"; parameter = b; break;
    case "watchlist": module = import("./pages/browse.js"); name = "watchlistPage"; break;
    case "search": module = import("./pages/search.js"); name = "searchPage"; break;
    case "copy-trading": module = import("./pages/copy.js"); name = b === "new" ? "copyWizard" : "copyPage"; break;
    case "portfolio": module = import("./pages/portfolio.js"); name = "portfolioPage"; break;
    case "autopilot": module = import("./pages/autopilot.js"); name = "autopilotPage"; break;
    case "api": module = import("./pages/api.js"); name = "apiPage"; break;
    case "admin": module = import("./pages/admin.js"); name = "adminPage"; break;
    case "join": module = import("./pages/admin.js"); name = "joinPage"; break;
    default:
      main.innerHTML = `<div class="gate"><h2>Страница не найдена</h2><p>Такого раздела нет.</p><a class="btn btn-primary" href="/">На главную</a></div>`;
      return;
  }
  const loaded = await module;
  if (scope.active()) return loaded[name](main, parameter);
}

async function draw(options = {}) {
  dirty = false;
  const { parts, path } = route();
  // a newer click wins: the page still being built for the previous one is dropped, the visible one stays
  if (pending) {
    pending.scope.dispose();
    pending.main.remove();
    pending.shown.id = "main";
    pending.shown.classList.remove("leaving");
    pending.shown.inert = false;
    mounted = pending.shownScope;
    pending = null;
  }
  const old = $("#main");
  const point = options.scroll || (lastPath === null ? history.state?.nebulaScroll : null) || { x: scrollX, y: scrollY };
  const preserve = options.keepScroll ?? (lastPath === path || (lastPath === null && point.y > 0));
  const restoreEntry = preserve && (options.reason === "history" || lastPath === null);
  const startedAtInput = inputRevision;
  const scrollSelectors = ".tabs, .cat-tabs, .chips";
  const horizontal = preserve && lastPath === path ? captureHorizontalScroll(old, scrollSelectors) : new Map();
  const activeLinks = preserve && lastPath === path ? captureActiveLinks(old, scrollSelectors) : new Map();
  const oldHeight = old.getBoundingClientRect().height;
  const oldTop = old.getBoundingClientRect().top + scrollY;
  const previous = mounted;
  const first = lastPath === null || !old.childElementCount;
  if (lastPath !== path) rumNavStart(parts, lastPath === null);
  const main = old.cloneNode(false);
  main.style.minHeight = preserve ? Math.ceil(Math.max(oldHeight, point.y + innerHeight - oldTop)) + "px" : "";
  main.setAttribute("aria-busy", "true");
  main.classList.remove("page-enter");
  progressStart();
  main.innerHTML = '<div class="sk-block tall" aria-label="Загрузка страницы"></div>';
  const scope = mounted = pageScope(main);
  let shown = false;
  const show = () => {
    if (shown) return;
    shown = true;
    if (pending?.main === main) pending = null;
    previous?.dispose();
    // 1.37 (UI Lab 7, R2): a tapped market card flows into the event page
    if (!first && morphSwap(() => { place(true); rumNavShown(); }, main)) return;
    place(false);
    rumNavShown();
  };
  const place = (morphing) => {
    main.removeAttribute("data-next");
    main.style.removeProperty("position");
    main.style.removeProperty("top");
    main.style.removeProperty("left");
    main.style.removeProperty("right");
    main.style.removeProperty("visibility");
    main.style.removeProperty("pointer-events");
    old.replaceWith(main);
    // a new section eases in once, at the moment it appears; a tab or a sort inside a page does not animate
    if (!preserve && !first && !morphing) {
      main.classList.add("page-enter");
      const done = setTimeout(() => main.classList.remove("page-enter"), 700);
      scope.onDispose(() => clearTimeout(done));
    }
    if (!preserve) scrollTo({ left: 0, top: 0, behavior: "instant" });
    else if (restoreEntry) scrollTo({ left: point.x, top: point.y, behavior: "instant" });
  };
  if (first) {
    // the very first page has nothing to keep on screen
    show();
  } else {
    old.id = "";
    old.classList.add("leaving");
    old.inert = true;
    main.setAttribute("data-next", "");
    Object.assign(main.style, { position: "absolute", top: Math.round(oldTop) + "px", left: "0", right: "0", visibility: "hidden", pointerEvents: "none" });
    old.after(main);
  }
  if (!shown) pending = { main, scope, shown: old, shownScope: previous };
  const touched = new WeakSet();
  const touchStrip = (event) => {
    const strip = event.target.closest?.(scrollSelectors);
    if (strip && main.contains(strip)) touched.add(strip);
  };
  for (const type of ["pointerdown", "touchstart", "wheel", "keydown"]) {
    main.addEventListener(type, touchStrip, { capture: true, passive: true, signal: scope.signal });
  }
  state.pageSignal = scope.signal;
  state.pageLoadedAt = Date.now();
  lastPath = path;
  document.title = (TITLES[parts[0] || ""] || "Nebula") + " · Nebula";
  header();
  mobileBar();
  hotStrip();
  const hold = setTimeout(() => { if (scope.active()) show(); }, HOLD_MS);
  scope.onDispose(() => clearTimeout(hold));
  try {
    await page(main, scope);
    if (!scope.active()) return;
    clearTimeout(hold);
    show();
    await scope.settled();
  } catch (error) {
    clearTimeout(hold);
    if (!scope.active() || error.name === "AbortError") return;
    console.error(error);
    show();
    main.innerHTML = errorBox(error);
  } finally {
    if (scope.active()) {
      // Hold the document height until child requests finish. Shrinking it to a
      // loading skeleton used to clamp mobile scroll to the top on every tab change.
      const frame = requestAnimationFrame(() => {
        if (!scope.active()) return;
        main.style.minHeight = "";
        restoreHorizontalScroll(main, scrollSelectors, horizontal, touched);
        markCurrentLinks(main);
        revealActiveLinks(main, scrollSelectors, activeLinks, touched);
        // Header strips and the loading placeholder can change document geometry.
        // Finish restoring Back/Forward after layout settles, unless the user has
        // already interacted with the destination while its data was loading.
        if (restoreEntry && inputRevision === startedAtInput) {
          scrollTo({ left: point.x, top: point.y, behavior: "instant" });
        }
        main.removeAttribute("aria-busy");
        progressEnd();
        // 1.36 (UI Lab 6): a screen reader hears where the page went (a single-page app does not reload)
        if (options.reason === "navigate") announce("Открыто: " + document.title.replace(/ · Nebula$/, ""));
        // 1.30: a short tour on the first visit to the sections people use to decide
        if (parts[0] === "autopilot") tour("autopilot", [[".ap-bridge", "Это мостик: капитал автопилота, результат сегодня и просадка. Он виден на всех вкладках."], [".ap-tabs", "Команда — кто копируется, Сделки — что скопировано и почему пропущено, Решения — что и почему сделал автопилот."], ["#ap-on", "Здесь автопилот включается и выключается."]]);
        if (parts[0] === "traders" && !parts[1]) tour("traders", [[".tr-pulse", "Три подборки: кто в форме, кого лучше копировать и у кого больше всего в игре."], [".tr-views", "Виды рейтинга. «Для копирования» — по оценке Nebula."]]);
      });
      scope.onDispose(() => cancelAnimationFrame(frame));
    }
  }
}

// Background changes are applied by the visible page, in place. Never clone,
// hide or rebuild the document and never restore an old scrollY after a request.
const markDirty = (event) => {
  if (event.target.closest?.("#main") && event.target.closest("form, .ticket, [data-unsaved-form]")) dirty = true;
};
for (const type of ["input", "change", "click"]) document.addEventListener(type, markDirty, true);
for (const type of ["scroll", "touchstart", "touchmove", "pointerdown", "wheel", "keydown"]) addEventListener(type, (event) => {
  lastInteraction = Date.now();
  if (event.type !== "scroll") inputRevision++;
}, { passive: true });

state.quietRefresh = async () => {
  const main = $("#main");
  const editing = main.contains(document.activeElement) && document.activeElement?.matches("input, textarea, select, [contenteditable]");
  if (!mounted?.active() || !mounted.refreshable) return false;
  if (document.hidden || editing || dirty || main.hasAttribute("aria-busy") || document.querySelector("dialog[open]") || state.setup || Date.now() - lastInteraction < 900) return null;
  try { return await mounted.update(); }
  catch (error) {
    if (error.name !== "AbortError") console.debug("Background refresh deferred:", error.message);
    return false;
  }
};

document.addEventListener("click", (event) => {
  if (event.target.closest("[data-retry]")) render();
});

let checkingSession = false;
state.onAuthLost = async () => {
  if (checkingSession) return;
  checkingSession = true;
  const had = !!state.user;
  try {
    await loadSession({ watch: false });
    if (had && !state.user) {
      toast("Сеанс завершён. Войдите снова.", "bad");
      render();
    }
  } catch { /* Retry when the connection recovers. */ }
  finally { checkingSession = false; }
};

onRoute(draw);
startMotion();
startShell();
startLab();
startNav();
startPwa();
startRum();
footer();
loadSession({ watch: location.pathname === "/watchlist" })
  .catch(() => toast("Сервер недоступен", "bad"))
  .finally(draw);
