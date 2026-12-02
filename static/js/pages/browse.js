// Markets, tags (+ one tag), watchlist and search pages.
import { $, api, avatar, CATEGORY_NAMES, compact, emptyBox, errorBox, esc, go, icon, num, route, short, starBtn, state, thumb,
  unwrap, withQuery, pageScope, replaceQuery, loadSession } from "../core.js";
import { marketCard } from "../cards.js";
import { marketsList } from "./home.js";
import { needLogin } from "../layout.js";
import { patchHTML } from "../dom-update.js";
import { swipeRows } from "../ui-nav.js";

const MARKET_TABS = ["politics", "sports", "crypto", "esports", "finance", "geopolitics", "tech", "culture", "economy", "weather", "ai", "elections", "mentions"];

// ------------------------------------------------------------------ /markets
export function marketsPage(main) {
  const $ = (selector) => main.querySelector(selector);
  const q = route().q;
  const tag = MARKET_TABS.includes(q.get("category")) ? q.get("category") : "";
  const order = q.get("sort") === "new" ? "new" : q.get("sort") === "volume" ? "volume" : q.get("sort") === "liquidity" ? "liquidity" : "oi";
  const titles = { oi: "Топ рынков по открытому интересу", new: "Новые рынки", volume: "Топ рынков по объёму за 24 ч", liquidity: "Топ рынков по ликвидности" };
  main.innerHTML = `<header class="nb-page-head"><div><div class="nb-kicker">NEBULA / ПОИСК И СОПОСТАВЛЕНИЕ</div><h1>Рынки Polymarket</h1><p>События, исходы, цены и объёмы. Откройте рынок, чтобы изучить правила и совершить виртуальную ставку.</p></div></header>
    <nav class="cat-tabs" aria-label="Категории">
      <a href="${withQuery({ sort: null, category: null })}" class="${!tag && order !== "new" ? "cur" : ""}">${icon("trend", 14)} Обзор</a>
      <a href="${withQuery({ sort: "new", category: null })}" class="${!tag && order === "new" ? "cur" : ""}">${icon("plus", 14)} Новые</a>
      ${MARKET_TABS.map((t) => `<a href="${withQuery({ category: t })}" class="${tag === t ? "cur" : ""}">${esc(CATEGORY_NAMES[t] || t)}</a>`).join("")}</nav>
    <details class="card screener"><summary>${icon("sliders", 15)} Подобрать рынки фразой <span class="scr-chips" id="scr-chips"></span></summary>
      <form class="scr-f" id="scr"><p class="scr-sentence">Рынки
        <select name="cat" aria-label="Категория"><option value="">любой темы</option>${MARKET_TABS.map((t) => `<option value="${esc((CATEGORY_NAMES[t] || t).toLowerCase())}">${esc(CATEGORY_NAMES[t] || t)}</option>`).join("")}</select>,
        где цена <select name="price" aria-label="Цена"><option value="">любая</option><option value="цена до 30¢">до 30¢</option><option value="цена 30-70¢">30–70¢</option><option value="цена от 70¢">от 70¢</option><option value="цена от 90¢">от 90¢</option></select>,
        объём <select name="vol" aria-label="Объём"><option value="">любой</option><option value="объём от $10k">от $10 тыс.</option><option value="объём от $100k">от $100 тыс.</option><option value="объём от $1m">от $1 млн</option></select>,
        закончатся <select name="end" aria-label="Срок"><option value="">когда угодно</option><option value="до завтра">до завтра</option><option value="до конца недели">до конца недели</option><option value="до конца месяца">до конца месяца</option></select></p>
        <div class="row-between"><code id="scr-q" class="scr-q"></code><button class="btn btn-primary btn-sm">${icon("search", 14)} Найти</button></div></form></details>
    <div class="list-head"><h2>${tag ? esc(CATEGORY_NAMES[tag] || tag) + " · " : ""}${titles[order]}</h2>
      <select id="m-sort" class="input-sm" aria-label="Сортировка"><option value="oi">По открытому интересу</option><option value="volume">По объёму 24 ч</option><option value="liquidity">По ликвидности</option><option value="new">Сначала новые</option></select></div>
    <div id="m-list"></div>`;
  $("#m-sort").value = order;
  // 1.30: the screener writes a smart-search phrase and opens the search with it
  const scr = $("#scr"), phrase = () => [scr.cat.value, scr.price.value, scr.vol.value, scr.end.value].filter(Boolean).join(" ") || "рынки";
  // 1.37 (UI Lab 7, R5): what is chosen stays visible as chips while the form is folded; ✕ drops one condition
  const chipsOf = () => [["cat", scr.cat], ["price", scr.price], ["vol", scr.vol], ["end", scr.end]].filter(([, el]) => el.value)
    .map(([k, el]) => `<span class="chip chip-f" data-k="${k}">${esc(el.selectedOptions[0].textContent)}<button type="button" data-unset="${k}" aria-label="Убрать условие">${icon("x", 11)}</button></span>`).join("");
  const show = () => { $("#scr-q").textContent = "«" + phrase() + "»"; $("#scr-chips").innerHTML = chipsOf(); };
  $("#scr-chips").onclick = (ev) => {
    const u = ev.target.closest("[data-unset]");
    ev.preventDefault();
    if (u) { scr[u.dataset.unset].value = ""; show(); return; }
    if (ev.target.closest(".chip")) $(".screener").open = true;
  };
  scr.onchange = show;
  scr.onsubmit = (ev) => { ev.preventDefault(); go("/search?q=" + encodeURIComponent(phrase())); };
  show();
  $("#m-sort").onchange = (e) => go(withQuery({ sort: e.target.value === "oi" ? null : e.target.value }));
  marketsList($("#m-list"), order, tag);
}

// ------------------------------------------------------------------ /tags and /tags/<slug>
export async function tagsPage(main) {
  const scope = pageScope(main);
  const $ = (selector) => main.querySelector(selector);
  const q = route().q;
  let phrase = q.get("q") || "";
  main.innerHTML = `<div class="page-head"><h1>Теги</h1><p>Темы Polymarket. Число событий считается по 2 000 самых активных событий за сутки и обновляется в фоне.</p></div>
    <div class="filters-row"><div class="search-inline">${icon("search", 15)}<input id="tag-q" type="search" placeholder="Найти тег" value="${esc(phrase)}" aria-label="Найти тег"></div><span class="muted small" id="tag-meta"></span></div>
    <div id="tag-grid" class="tag-grid"><div class="sk-block tall"></div></div>`;
  let t = 0, request = null, revision = 0;
  scope.onDispose(() => { clearTimeout(t); request?.abort(); });
  $("#tag-q").oninput = (e) => {
    clearTimeout(t);
    revision++;
    request?.abort();
    phrase = e.target.value.trim();
    t = setTimeout(() => {
      replaceQuery({ q: phrase || null });
      refresh(true);
    }, 400);
  };
  const refresh = async (initial = false) => {
    const currentRevision = ++revision;
    request?.abort();
    const controller = request = new AbortController();
    const current = () => scope.active() && revision === currentRevision && !controller.signal.aborted;
    $("#tag-grid").setAttribute("aria-busy", "true");
    try {
      const d = await api("/api/tags?q=" + encodeURIComponent(phrase), undefined, { signal: controller.signal });
      if (!current()) return;
      $("#tag-meta").textContent = d.at ? `Просмотрено событий: ${num(d.events)}` : "Подсчёт тегов идёт в фоне…";
      patchHTML($("#tag-grid"), d.rows.length ? d.rows.slice(0, 300).map((r) => `<div class="tag-card" data-key="${esc(r.slug)}"><a href="/tags/${esc(r.slug)}">${icon("tag", 15)}<b>${esc(r.label)}</b></a>
        <small>${r.count != null ? num(r.count) + " событ." : ""}</small>${starBtn("tag", r.slug, r.label)}</div>`).join("")
        : emptyBox(phrase ? "Теги не найдены" : "Теги ещё считаются", phrase ? "Попробуйте другое слово." : "Обновите страницу через пару минут."));
    } catch (e) {
      if (current() && initial && e.name !== "AbortError") patchHTML($("#tag-grid"), errorBox(e));
    } finally {
      if (current()) $("#tag-grid").removeAttribute("aria-busy");
    }
  };
  scope.refresh(() => refresh());
  await refresh(true);
}

export function tagPage(main, slug) {
  const $ = (selector) => main.querySelector(selector);
  const q = route().q;
  const order = q.get("sort") === "new" ? "new" : q.get("sort") === "volume" ? "volume" : "oi";
  const label = state.watch.get("tag:" + slug)?.label || slug.replace(/-/g, " ");
  main.innerHTML = `<div class="page-head row"><div><a class="back" href="/tags">${icon("back", 14)} Все теги</a><h1>${icon("tag", 20)} ${esc(label)}</h1></div>${starBtn("tag", slug, label, "", true)}</div>
    <div class="list-head"><h2>События</h2><select id="tg-sort" class="input-sm" aria-label="Сортировка"><option value="oi">По открытому интересу</option><option value="volume">По объёму 24 ч</option><option value="new">Сначала новые</option></select></div>
    <div id="tg-list"></div>`;
  $("#tg-sort").value = order;
  $("#tg-sort").onchange = (e) => go(withQuery({ sort: e.target.value === "oi" ? null : e.target.value }));
  marketsList($("#tg-list"), order, slug);
}

// ------------------------------------------------------------------ /watchlist
export async function watchlistPage(main) {
  const scope = pageScope(main);
  const $ = (selector) => main.querySelector(selector);
  if (!state.user) return needLogin(main, "Избранное", "Войдите, чтобы отмечать трейдеров, рынки и теги звёздочкой и видеть их здесь.");
  if (state.watchFailed) {
    // 1.42: the list itself did not load — say so (with a retry) instead of «Здесь пока пусто»
    await loadSession({ watch: true }).catch(() => {});
    if (!scope.active()) return;
    if (state.watchFailed) return void (main.innerHTML = `<div class="page-head"><h1>${icon("star", 20)} Избранное</h1></div>${errorBox(state.watchFailed)}`);
  }
  const q = route().q;
  const tab = ["traders", "markets", "tags"].includes(q.get("tab")) ? q.get("tab") : "traders";
  const kind = { traders: "trader", markets: "event", tags: "tag" }[tab];
  const counts = { trader: 0, event: 0, tag: 0 };
  for (const r of state.watch.values()) counts[r.kind]++;
  main.innerHTML = `<div class="page-head"><h1>${icon("star", 20)} Избранное</h1><p>Трейдеры, рынки и теги, отмеченные звёздочкой.</p></div>
    <nav class="tabs">${[["traders", "Трейдеры", "trader"], ["markets", "Рынки", "event"], ["tags", "Теги", "tag"]].map(([k, l, kd]) =>
      `<a href="${withQuery({ tab: k === "traders" ? null : k })}" class="${tab === k ? "cur" : ""}">${l} <span class="count" data-watch-count="${kd}">${counts[kd]}</span></a>`).join("")}</nav>
    <div id="w-list"></div>`;
  const traderCache = new Map(), eventCache = new Map();
  const refresh = async (initial = false) => {
    if (!scope.active()) return;
    for (const node of main.querySelectorAll("[data-watch-count]")) {
      node.textContent = [...state.watch.values()].filter((r) => r.kind === node.dataset.watchCount).length;
    }
    const items = [...state.watch.values()].filter((r) => r.kind === kind);
    const host = $("#w-list");
    // 1.44 (С6): left — out of favourites (the star, so it can be put back the same way); right — copy the trader
    swipeRows(host, "tbody tr[data-key], .tag-card[data-key]", (row) => row.querySelector("[data-star]")?.click(), { part: "td, :scope > *", label: "Убрать",
      right: kind === "trader" ? { label: "Копировать", onCommit: (row) => go(`/copy-trading/new?leader=${row.dataset.key}`) } : null });
    if (!items.length) {
      const action = { trader: '<a class="btn btn-primary" href="/traders">Найти трейдеров</a>', event: '<a class="btn btn-primary" href="/markets">Открыть рынки</a>', tag: '<a class="btn btn-primary" href="/tags">Открыть теги</a>' }[kind];
      patchHTML(host, emptyBox("Здесь пока пусто", "Нажмите на звёздочку рядом с трейдером, рынком или тегом.", action));
      return;
    }
    if (kind === "tag") {
      patchHTML(host, `<div class="tag-grid">${items.map((r) => `<div class="tag-card" data-key="${esc(r.key)}"><a href="/tags/${esc(r.key)}">${icon("tag", 15)}<b>${esc(r.label || r.key)}</b></a>${starBtn("tag", r.key, r.label)}</div>`).join("")}</div>`);
      return;
    }
    if (kind === "trader") {
      if (initial) host.innerHTML = '<div class="tablewrap"><div class="sk-block tall"></div></div>';
      const rows = await mapLimited(items, scope, async (r) => {
        try {
          const d = await api("/api/trader?wallet=" + r.key, undefined, { signal: scope.signal });
          traderCache.set(r.key, d);
          return { r, d };
        } catch {
          return { r, d: traderCache.get(r.key) || null };
        }
      });
      if (!scope.active()) return;
      patchHTML(host, `<div class="tablewrap"><table class="table"><thead><tr><th></th><th>Трейдер</th><th class="num">Ранг</th><th class="num">PnL</th><th class="num">Стоимость</th><th class="num">Win rate</th><th></th></tr></thead><tbody>
        ${rows.map(({ r, d }) => {
          const s = d?.stats || {};
          const pnl = d?.overall?.pnl ?? s.pnl;
          return `<tr data-key="${esc(r.key)}"><td>${starBtn("trader", r.key, r.label, r.image)}</td><td><a class="trader-cell" href="/traders/${r.key}">${avatar(r.key, s.image || r.image, s.name || r.label, 28)}<span>${esc(s.name || r.label || short(r.key))}</span></a></td>
            <td class="num">${d?.overall?.rank ? "#" + num(d.overall.rank) : "—"}</td><td class="num ${(pnl || 0) >= 0 ? "up" : "down"}">${pnl != null ? compact(pnl) : "—"}</td>
            <td class="num">${d?.networth != null ? compact(d.networth) : "—"}</td><td class="num">${s.win_rate != null ? s.win_rate.toFixed(1) + "%" : "—"}</td>
            <td class="num"><a class="btn btn-sm" href="/copy-trading/new?leader=${r.key}">${icon("copy", 14)} Копировать</a></td></tr>`;
        }).join("")}</tbody></table></div>`);
      return;
    }
    if (!$("#w-grid")) host.innerHTML = '<div class="mgrid" id="w-grid"></div>';
    const grid = $("#w-grid");
    if (initial) grid.innerHTML = items.map(() => '<div class="mcard sk-block tall"></div>').join("");
    const cards = await mapLimited(items, scope, async (r) => {
      try {
        const e = unwrap(await api("/api/event?slug=" + encodeURIComponent(r.key), undefined, { signal: scope.signal }));
        const card = marketCard({ ...e, contracts: e.contracts.slice(0, 2) }).replace('class="mcard"', `class="mcard" data-key="${esc(r.key)}"`);
        eventCache.set(r.key, card);
        return card;
      } catch {
        if (eventCache.has(r.key)) return eventCache.get(r.key);
        return `<article class="mcard" data-key="${esc(r.key)}"><div class="mc-head">${thumb(r.image, 36)}<h3><a href="/event/${esc(r.key)}">${esc(r.label || r.key)}</a></h3></div><p class="muted small">Событие недоступно или завершено.</p><div class="mc-foot"><span></span>${starBtn("event", r.key, r.label, r.image, true)}</div></article>`;
      }
    });
    if (scope.active()) patchHTML(grid, cards.join(""));
  };
  scope.refresh(() => refresh());
  await refresh(true);
}

// ------------------------------------------------------------------ /search

// Bound fan-out for long watchlists while keeping each result in its original position.
async function mapLimited(items, scope, read) {
  const results = new Array(items.length);
  let next = 0;
  await Promise.all(Array.from({ length: Math.min(4, items.length) }, async () => {
    while (scope.active() && next < items.length) {
      const index = next++;
      results[index] = await read(items[index], index);
    }
  }));
  return results;
}
