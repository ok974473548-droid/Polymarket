// Traders (1.28.0): who is worth copying. A pulse of three short lists (in form, best Nebula score, biggest in play),
// one row of views (rating, in form, for copying, whales) and one row of categories, then the rating as rows:
// result with a won/lost bar, the last 15 days, a win ring, money in play and the Nebula score.
import { $, agoHtml, api, avatar, CATEGORY_NAMES, compact, compactFull, errorBox, esc, go, hint, icon, nameOf, num, pager, route,
  sheetSwipe, starBtn, TAG_NAMES, withQuery, pageScope, replaceQuery } from "../core.js";
import { patchHTML } from "../dom-update.js";
import { railDots, swipeRows } from "../ui-nav.js";

// A view is a ready ordering of the same rating.
export const VIEWS = [
  ["pnl", "Рейтинг", "trophy", "Больше всех заработали за выбранный период"],
  ["roi", "Доходность", "trend", "Больше всего прибыли на каждый вложенный доллар"],
  ["score", "Для копирования", "pilot", "Лучшая оценка Nebula: умение, стабильность, копируемость"],
  ["networth", "Киты", "whale", "Больше всех денег в открытых ставках"],
];
// 1.34.0: the period of the rating, as on Polymarket: profit and volume for the day, week, month or all time
export const PERIODS = [["day", "День"], ["week", "Неделя"], ["month", "Месяц"], ["all", "Всё время"]];
const PERIOD_IN = { day: "за день", week: "за неделю", month: "за месяц", all: "за всё время" };
export const TRADER_HINTS = {
  pnl: "Прибыль — сколько трейдер заработал или потерял за период, по данным рейтинга Polymarket.",
  roi: "ROI — прибыль ставок, решённых за период, к деньгам, вложенным в эти ставки. За всё время учитываются и открытые ставки по цене рынка.",
  win: "Победы — доля решённых ставок, закрытых в плюс. Открытые не считаются.",
  vol: "Объём — сумма покупок и продаж за период.",
  last: "Последняя — когда трейдер в последний раз покупал или продавал.",
};
const CATS = ["overall", "politics", "sports", "crypto", "esports", "finance", "economy", "tech", "culture", "weather", "mentions"];
const RANGES = [["pnl", "Результат, $"], ["networth", "Сейчас в игре, $"], ["win", "Доля выигрышей, %"], ["positions", "Всего ставок"],
  ["active", "Открытых ставок"], ["gains", "Выиграно, $"], ["losses", "Проиграно, $"]];

const traderName = (r) => nameOf(r.name, r.wallet);

// ---- small custom elements -----------------------------------------------------------------------------------
// A ring that fills with a share (0..1); the number sits inside.
export function ring(share, label, { size = 34, tone } = {}) {
  const ok = share != null && isFinite(share);
  const s = ok ? Math.max(0, Math.min(1, share)) : 0;
  const r = size / 2 - 3.5, len = 2 * Math.PI * r;
  const color = tone || (s >= 0.6 ? "var(--green)" : s >= 0.45 ? "var(--gold)" : "var(--red)");
  return `<span class="tr-ring" style="--size:${size}px" aria-hidden="true"><svg viewBox="0 0 ${size} ${size}"><circle class="trk" cx="${size / 2}" cy="${size / 2}" r="${r}"/>
    ${ok ? `<circle class="arc" cx="${size / 2}" cy="${size / 2}" r="${r}" stroke="${color}" stroke-dasharray="${len.toFixed(1)}" stroke-dashoffset="${(len * (1 - s)).toFixed(1)}" transform="rotate(-90 ${size / 2} ${size / 2})"/>` : ""}</svg><b class="${ok && String(label).length >= 5 ? "l5" : ok && String(label).length === 4 ? "l4" : ""}">${ok ? label : "—"}</b></span>`;
}
// Won against lost as one thin bar.
// 1.30: zero in the middle — lost to the left, won to the right, each against the larger of the two
export function wonLost(gains, losses) {
  if (gains == null || losses == null) return "";
  const g = Math.max(0, gains), l = Math.abs(losses), m = Math.max(g, l) || 1;
  return `<span class="tr-wl dv" data-tip="Выиграно +${compact(g).slice(1)} · проиграно −${compact(l).slice(1)}"><i class="l" style="width:${((l / m) * 50).toFixed(1)}%"></i><i class="g" style="width:${((g / m) * 50).toFixed(1)}%"></i></span>`;
}
const mark = (text, q) => {
  const t = String(text), k = q ? t.toLowerCase().indexOf(q.toLowerCase()) : -1;
  return k < 0 ? esc(t) : esc(t.slice(0, k)) + "<mark>" + esc(t.slice(k, k + q.length)) + "</mark>" + esc(t.slice(k + q.length));
};
const scoreRing = (score) => score == null ? '<span class="muted small">не оценён</span>' : !(score > 0) ? '<span class="muted small" title="Слишком мало ставок для оценки">мало данных</span>'
  : ring(score / 100, Math.round(score), { size: 34, tone: score >= 60 ? "var(--green)" : score >= 40 ? "var(--gold)" : "#8b84a0" });

// ---- the rating rows (also on the home page) ---------------------------------------------------------------
export function traderRows(data, sortable = true) {
  const head = (key, label, tip) => {
    if (!sortable) return `<th class="num">${label}</th>`;
    const cur = data.sort === key;
    const next = cur && data.dir === "desc" ? "asc" : "desc";
    return `<th class="num"><span class="th-in"><a class="sort ${cur ? "cur" : ""}" href="${withQuery({ sort: key, dir: next, page: null })}" data-keep-scroll>${label}<span class="sort-ic">${cur ? (data.dir === "desc" ? "▼" : "▲") : ""}</span></a>${tip ? hint(tip) : ""}</span></th>`;
  };
  if (!data.rows.length) return `<p class="muted pad">По этим условиям трейдеров нет.</p>`;
  const top = Math.max(1, ...data.rows.map((r) => Math.abs(r.pnl || 0)));
  const per = data.period || "all";
  const pct = (v) => (v == null ? "—" : (v > 0 ? "+" : v < 0 ? "−" : "") + Math.abs(v * 100).toLocaleString("ru-RU", { maximumFractionDigits: Math.abs(v) < 0.1 ? 1 : 0 }) + "%");
  return `<table class="table tr-table"><thead><tr><th class="tr-rank-h">#</th><th>Трейдер</th>${head("pnl", "Прибыль", TRADER_HINTS.pnl)}
    ${head("roi", "ROI", TRADER_HINTS.roi)}${head("pwin", "Победы", TRADER_HINTS.win)}${head("volume", "Объём", TRADER_HINTS.vol)}${head("last", "Последняя", TRADER_HINTS.last)}<th class="w-star"></th></tr></thead><tbody>
    ${data.rows.map((r) => {
      const ready = r.stats_at != null;
      const wait = '<span class="calc">считается</span>';
      const tags = (r.tags || []).filter((t) => t !== "top10").slice(0, 2);
      const sub = data.sort === "networth" && r.networth > 0.5 ? `в игре ${compact(r.networth)}`
        : data.sort === "score" && r.score > 0 ? `оценка Nebula ${Math.round(r.score)}`
        : r.kind_label ? esc(r.kind_label) : r.per_week != null && ready ? (r.per_week >= 0.1 ? `≈ ${num(r.per_week, r.per_week < 10 ? 1 : 0)} ставок в неделю` : "нет ставок за 30 дн.") : "";
      const subline = sub + tags.map((t) => ` <span class="ttag ttag-${t}">${esc(TAG_NAMES[t] || t)}</span>`).join("");
      return `<tr data-key="${esc(r.wallet)}">
      <td class="tr-rank-c"><span class="lb-rank ${r.rank <= 3 ? "r" + r.rank : ""}">${r.rank}</span></td>
      <td class="tr-who"><a class="trader-cell" href="/traders/${r.wallet}">${avatar(r.wallet, r.image, r.name, 34)}<span><b title="${esc(r.name || r.wallet)}">${mark(traderName(r), route().q.get("search") || "")}</b>
        ${subline ? `<small>${subline}</small>` : ""}</span></a></td>
      <td class="num tr-res" data-label="Прибыль"><b class="${(r.pnl || 0) >= 0 ? "up" : "down"}">${compactFull(r.pnl || 0, true)}</b>
        <span class="lb-bar ${r.pnl < 0 ? "neg" : ""}"><i style="width:${Math.max(2, (Math.abs(r.pnl || 0) / top) * 100).toFixed(1)}%"></i></span></td>
      <td class="num" data-label="ROI">${!ready ? wait : `<b class="${r.roi > 0 ? "up" : r.roi < 0 ? "down" : ""}">${pct(r.roi)}</b>`}</td>
      <td class="num" data-label="Победы">${!ready ? wait : r.settled ? `<b>${Math.round(r.pwin)}%</b><small class="block muted">${num(r.pwins)} из ${num(r.settled)}</small>` : '<span class="muted">нет решённых</span>'}</td>
      <td class="num" data-label="Объём">${r.volume ? compact(r.volume) : "—"}</td>
      <td class="num" data-label="Последняя">${!ready ? wait : r.last ? agoHtml(r.last) : "—"}</td>
      <td class="w-star">${starBtn("trader", r.wallet, r.name, r.image)}</td></tr>`;
    }).join("")}</tbody></table><p class="tr-foot muted small">Прибыль и объём — ${PERIOD_IN[per]}, по рейтингу Polymarket; ROI и победы — по ставкам, решённым ${PERIOD_IN[per]}.</p>`;
}

// ---- the page ---------------------------------------------------------------------------------------------------
export async function tradersPage(main) {
  const scope = pageScope(main);
  const $ = (selector) => main.querySelector(selector);
  const q = route().q;
  // old links: ?tab=whales → the whales view, ?tab=sports → the sports category
  const legacy = q.get("tab");
  if (legacy && legacy !== "leaderboard") {
    if (legacy === "whales") q.set("sort", "networth");
    else if (CATS.includes(legacy)) q.set("category", legacy);
    q.delete("tab");
  }
  const sort = VIEWS.some((v) => v[0] === q.get("sort")) || ["pwin", "volume", "last", "win", "positions", "active", "gains", "losses"].includes(q.get("sort")) ? q.get("sort") : "pnl";
  const period = PERIODS.some(([k]) => k === q.get("period")) ? q.get("period") : "all";
  const cat = CATS.includes(q.get("category")) ? q.get("category") : "overall";
  const params = new URLSearchParams(q);
  params.set("sort", sort);
  params.set("category", cat);
  params.set("period", period);
  const view = VIEWS.find((v) => v[0] === sort);
  const filtersOn = ["tag", "active", ...RANGES.flatMap(([k]) => [k + "_min", k + "_max"])].filter((k) => q.get(k)).length;
  main.innerHTML = `<header class="nb-page-head tr-head"><div><div class="nb-kicker">NEBULA / ТРЕЙДЕРЫ</div><h1>Трейдеры Polymarket</h1>
      <p>Прибыль, доходность и победы трейдеров Polymarket за выбранный период.</p></div></header>
    <section class="tr-pulse" id="tr-pulse" aria-label="Подборки"><div class="tr-pass tr-skel"><div class="sk-line"></div><div class="sk-line"></div></div>${[0, 1].map(() => '<div class="tr-pulse-card tr-skel"><div class="sk-line"></div><div class="sk-line"></div><div class="sk-line"></div></div>').join("")}</section>
    <div class="tr-controls">
      <nav class="seg tr-period" aria-label="Период" data-scrub>${PERIODS.map(([k, l]) => `<a href="${withQuery({ period: k === "all" ? null : k, page: null })}" class="${period === k ? "cur" : ""}" data-keep-scroll>${l}</a>`).join("")}</nav>
      <nav class="seg tr-views" aria-label="Вид рейтинга">${VIEWS.map(([k, l, ic, tip]) => `<a href="${withQuery({ sort: k === "pnl" ? null : k, dir: null, page: null, tab: null })}" class="${sort === k ? "cur" : ""}" title="${esc(tip)}" data-keep-scroll>${icon(ic, 14)} ${l}</a>`).join("")}</nav>
      <div class="tr-tools"><label class="search-mini">${icon("search", 14)}<input id="tr-search" type="search" placeholder="Имя или адрес" value="${esc(q.get("search") || "")}" aria-label="Поиск трейдера"></label>
        <div class="dropdown filters-dd"><button class="btn btn-sm">${icon("sliders", 14)} Фильтры${filtersOn ? ` <span class="count">${filtersOn}</span>` : ""}</button><div class="menu filters-panel" id="fpanel"></div></div></div></div>
    <nav class="cat-tabs tr-cats" aria-label="Категория">${CATS.map((k) => `<a href="${withQuery({ category: k === "overall" ? null : k, page: null, tab: null })}" class="${cat === k ? "cur" : ""}" data-keep-scroll>${k === "overall" ? "Все рынки" : CATEGORY_NAMES[k]}</a>`).join("")}</nav>
    ${filterChips(q)}
    <nav class="tr-sortchips" aria-label="Сортировка">${[["pnl", "Прибыль"], ["roi", "ROI"], ["pwin", "Победы"], ["volume", "Объём"], ["last", "Последняя"]].map(([k, l]) => `<a href="${withQuery({ sort: k === "pnl" ? null : k, dir: sort === k && q.get("dir") !== "asc" ? "asc" : null, page: null })}" class="chip ${sort === k ? "on" : ""}" data-keep-scroll>${l}${sort === k ? (q.get("dir") === "asc" ? " ↑" : " ↓") : ""}</a>`).join("")}</nav>
    ${view ? `<p class="tr-view-note">${icon("info", 14)} ${esc(view[3])}${cat !== "overall" ? ` · ${esc(CATEGORY_NAMES[cat])}` : ""}.</p>` : ""}
    <div id="board" class="tablewrap"><div class="sk-block tall"></div></div>`;
  pulse($("#tr-pulse"), cat);
  let data;
  try {
    data = await api("/api/traders?" + params.toString(), undefined, { signal: scope.signal });
    if (!scope.active()) return;
  } catch (e) {
    if (!scope.active()) return;
    $("#board").innerHTML = errorBox(e);
    return;
  }
  const s = $("#tr-search");
  let t = 0, boardRequest = null, boardRevision = 0;
  scope.onDispose(() => { clearTimeout(t); boardRequest?.abort(); });
  s.oninput = () => {
    clearTimeout(t);
    boardRevision++;
    boardRequest?.abort();
    t = setTimeout(() => {
      const phrase = s.value.trim();
      if (phrase) params.set("search", phrase);
      else params.delete("search");
      params.delete("page");
      replaceQuery({ search: phrase || null, page: null });
      refreshBoard();
    }, 350);
  };
  filtersPanel($("#fpanel"), data);
  // 1.44 (Ш4): on a phone the filters are a sheet from the bottom over a shade; pulled down, it closes
  sheetSwipe($("#fpanel"), () => { const dd = main.querySelector(".filters-dd"); dd?.classList.remove("open"); dd?.querySelector(":scope > button")?.setAttribute("aria-expanded", "false"); });
  // 1.37 (UI Lab 7, R5): the chip opens the filters with its field in focus; ✕ removes it
  main.querySelector(".tr-fchips")?.addEventListener("click", (ev) => {
    const c = ev.target.closest(".tr-fchip");
    if (!c || ev.target.closest("a")) return;
    const dd = main.querySelector(".filters-dd");
    dd?.classList.add("open");
    dd?.querySelector("button")?.setAttribute("aria-expanded", "true");
    const k = c.dataset.edit, field = main.querySelector(`#fpanel [name="${CSS.escape(k)}"]`) || (k.startsWith("win") ? main.querySelector("#dw-lo") : null);
    field?.focus({ preventScroll: false });
  });
  const drawBoard = (data) => {
    const note = data.ready < data.total
      ? `<p class="calc-note">${icon("clock", 14)} Статистика готова для ${num(data.ready)} из ${num(data.total)} трейдеров, остальные досчитываются.</p>` : "";
    patchHTML($("#board"), note + traderRows(data) + `<div class="table-foot">${pager(data.page, data.size, data.total, (p) => withQuery({ page: p }))}
    <label class="rows-sel">Строк<select id="tr-size">${[10, 25, 50, 100].map((n) => `<option ${n === data.size ? "selected" : ""}>${n}</option>`).join("")}</select></label></div>`);
    // 1.37 (UI Lab 7, S1): on a phone a rating row swipes both ways — right: ★ to favourites, left: copy the trader
    swipeRows($("#board"), ".tr-table tbody tr[data-key]", (row) => go(`/copy-trading/new?leader=${row.dataset.key}`),
      { part: "td", label: "Копировать", right: { label: "★ Избранное", onCommit: (row) => row.querySelector("[data-star]")?.click() } });
    $("#tr-size").onchange = (e) => go(withQuery({ size: e.target.value, page: null }));
  };
  drawBoard(data);
  const refreshBoard = async (quiet = false) => {
    const revision = ++boardRevision;
    boardRequest?.abort();
    const controller = boardRequest = new AbortController();
    const current = () => scope.active() && revision === boardRevision && !controller.signal.aborted;
    $("#board").setAttribute("aria-busy", "true");
    try {
      const fresh = await api("/api/traders?" + params, undefined, { signal: controller.signal });
      if (current()) drawBoard(fresh);
    } catch (error) {
      if (current() && !quiet && error.name !== "AbortError") patchHTML($("#board"), errorBox(error));
    } finally {
      if (current()) $("#board").removeAttribute("aria-busy");
    }
  };
  scope.refresh(async () => {
    await refreshBoard(true);
    if (scope.active()) await pulse($("#tr-pulse"), cat);
  });
}

// 1.30: every active filter is a chip with ×; one tap removes it
function filterChips(q) {
  const items = [];
  if (q.get("tag")) items.push([{ tag: null }, "Метка: " + (TAG_NAMES[q.get("tag")] || q.get("tag"))]);
  if (q.get("active") === "1") items.push([{ active: null }, "Есть открытые ставки"]);
  for (const [k, label] of RANGES) {
    const lo = q.get(k + "_min"), hi = q.get(k + "_max");
    if (lo || hi) items.push([{ [k + "_min"]: null, [k + "_max"]: null }, `${label.replace(/, .*$/, "")}: ${lo ? "от " + lo : ""}${lo && hi ? " " : ""}${hi ? "до " + hi : ""}`]);
  }
  if (q.get("search")) items.push([{ search: null }, "Поиск: " + q.get("search")]);
  if (!items.length) return "";
  const all = Object.assign({}, ...items.map(([c]) => c));
  return `<div class="tr-fchips">${items.map(([c, l]) => `<span class="chip on tr-fchip" data-edit="${esc(Object.keys(c)[0])}" role="button" tabindex="0">${esc(l)}<a href="${withQuery({ ...c, page: null })}" data-keep-scroll aria-label="Убрать фильтр">✕</a></span>`).join("")}<a class="small muted" href="${withQuery({ ...all, page: null })}" data-keep-scroll>Сбросить всё</a></div>`;
}

// Three short lists over the same rating: who is in form, who Nebula rates best, who has most in play.
async function pulse(host, cat) {
  const scope = pageScope(host);
  if (!host.dataset.passBound) {
    host.dataset.passBound = "1";
    host.addEventListener("click", (e) => {
      const b = e.target.closest(".pass-in");
      if (!b) return;
      const on = b.getAttribute("aria-pressed") !== "true";
      b.setAttribute("aria-pressed", String(on));
      b.closest(".pass").classList.toggle("flip", on);
    });
  }
  const pick = (sort, period = "all") => api(`/api/traders?sort=${sort}&size=10&category=${cat}&period=${period}`, undefined, { signal: scope.signal }).then((d) => d.rows).catch(() => []);
  const [form, best, whales] = await Promise.all([pick("pnl", "week"), pick("score"), pick("networth")]);
  if (!scope.active()) return;
  const card = (ic, title, sort, rows, value) => `<article class="tr-pulse-card"><header><span>${icon(ic, 15)} ${title}</span>
      <a href="${withQuery(sort === "week" ? { sort: null, period: "week", dir: null, page: null } : { sort, dir: null, page: null })}" data-keep-scroll>Все ${icon("right", 12)}</a></header>
    ${rows.length ? rows.map((r, i) => `<a class="tr-pulse-row" href="/traders/${r.wallet}"><em>${i + 1}</em>${avatar(r.wallet, r.image, r.name, 26)}<span>${esc(traderName(r))}</span>${value(r)}</a>`).join("")
      : '<p class="muted small">Пока нет данных</p>'}</article>`;
  const week = form.filter((r) => r.pnl > 0).slice(0, 8);
  patchHTML(host, (week.length ? passports(week) : card("fire", "Лучшие за неделю", "week", [], () => ""))
    + card("pilot", "Для копирования", "score", best.filter((r) => r.score > 0).slice(0, 3),
      (r) => `<b class="tr-score">${Math.round(r.score)}<small>/100</small></b>`)
    + card("whale", "Больше всех в игре", "networth", whales.filter((r) => r.networth > 0).slice(0, 3),
      (r) => `<b>${compact(r.networth)}</b>`));
  railDots(host.querySelector(".tp-rail"), "Трейдер");   // 1.37 (UI Lab 7, S5)
}

// 1.35: the best of the week as passports (UI Lab 5, K5): the face says who and how the week went, the back — how
// they play. A tap (or Enter) turns the card; the links on the back open the profile or copying.
function passports(rows) {
  const pct = (v) => (v == null ? "—" : (v > 0 ? "+" : v < 0 ? "−" : "") + Math.abs(v * 100).toLocaleString("ru-RU", { maximumFractionDigits: 0 }) + "%");
  return `<section class="tr-pass" aria-label="Лучшие за неделю"><header><span>${icon("fire", 15)} Лучшие за неделю</span>
      <a href="${withQuery({ sort: null, period: "week", dir: null, page: null })}" data-keep-scroll>Все ${icon("right", 12)}</a></header>
    <div class="tp-rail">${rows.map((r, i) => `<article class="pass" data-key="${esc(r.wallet)}"><button type="button" class="pass-in" aria-pressed="false" aria-label="${esc(traderName(r))}: перевернуть карточку">
      <span class="pass-face"><em class="pass-n">#${i + 1}</em>${avatar(r.wallet, r.image, r.name, 52)}<b class="pass-name">${esc(traderName(r))}</b>
        <span class="pass-tags">${r.kind_label ? `<span class="ttag">${esc(r.kind_label)}</span>` : (r.tags || []).filter((t) => t !== "top10").slice(0, 1).map((t) => `<span class="ttag ttag-${t}">${esc(TAG_NAMES[t] || t)}</span>`).join("")}</span>
        <strong class="up">+${compact(r.pnl).slice(1)}<small>за неделю</small></strong>
        <span class="pass-ring">${r.pwin != null ? ring(r.pwin / 100, Math.round(r.pwin) + "%", { size: 40 }) + "<small>побед</small>" : '<small class="muted">победы считаются</small>'}</span></span>
      <span class="pass-back"><b>Как играет</b><span class="pass-kv"><span>ROI<b class="${r.roi > 0 ? "up" : r.roi < 0 ? "down" : ""}">${pct(r.roi)}</b></span>
        <span>Ставок в неделю<b>${r.per_week != null ? "≈ " + num(r.per_week, r.per_week < 10 ? 1 : 0) : "—"}</b></span><span>Объём<b>${r.volume ? compact(r.volume) : "—"}</b></span>
        <span>Оценка Nebula<b>${r.score > 0 ? Math.round(r.score) : "—"}</b></span></span></span></button>
      <span class="pass-links"><a href="/traders/${r.wallet}">Профиль</a><a class="go" href="/copy-trading/new?leader=${r.wallet}">${icon("copy", 13)} Копировать</a></span></article>`).join("")}</div></section>`;
}

function filtersPanel(box, data) {
  const $ = (selector) => box.querySelector(selector);
  const q = route().q;
  box.innerHTML = `<form id="fform"><div class="fgrid">
    <label class="field-sm">Метка<select name="tag"><option value="">Любая</option>${Object.entries(data.tags).map(([k, l]) =>
      `<option value="${k}" ${q.get("tag") === k ? "selected" : ""}>${esc(l)}</option>`).join("")}</select></label>
    <label class="toggle field-sm"><input type="checkbox" name="active" ${q.get("active") === "1" ? "checked" : ""}><span></span> Только с открытыми ставками</label>
    <div class="range dual-win"><span>Доля выигрышей, %</span>${data.hist?.win?.some((n) => n > 0) ? `<div class="dw-hist" aria-hidden="true">${data.hist.win.map((n) => `<i style="height:${Math.max(3, n / Math.max(...data.hist.win) * 100).toFixed(1)}%"></i>`).join("")}</div>` : ""}<div class="dual"><div class="tr"><i id="dw-fill"></i></div>
      <input type="range" id="dw-lo" min="0" max="100" step="1" value="${esc(q.get("win_min") || 0)}" aria-label="Выигрыши от"><input type="range" id="dw-hi" min="0" max="100" step="1" value="${esc(q.get("win_max") || 100)}" aria-label="Выигрыши до"></div><small id="dw-v"></small></div>
    ${RANGES.filter(([k]) => k !== "win").map(([k, label]) => {
      const [lo, hi] = data.ranges[k] || [];
      return `<div class="range"><span>${label}</span><div class="range-in">
        <input name="${k}_min" type="number" step="any" placeholder="${lo != null ? "от " + Math.floor(lo).toLocaleString("ru-RU") : "от"}" value="${esc(q.get(k + "_min") || "")}" aria-label="${esc(label)} от">
        <input name="${k}_max" type="number" step="any" placeholder="${hi != null ? "до " + Math.ceil(hi).toLocaleString("ru-RU") : "до"}" value="${esc(q.get(k + "_max") || "")}" aria-label="${esc(label)} до"></div></div>`;
    }).join("")}</div>
    <div class="factions"><button class="btn btn-primary btn-sm">${icon("check", 14)} Показать</button><button type="button" class="btn btn-sm" id="fclear">${icon("x", 14)} Сбросить</button></div></form>`;
  box.addEventListener("click", (e) => e.stopPropagation());
  const f = $("#fform");
  f.onsubmit = (ev) => {
    ev.preventDefault();
    const ch = { page: null, tag: f.tag.value || null, active: f.active.checked ? "1" : null };
    for (const [k] of RANGES.filter(([k]) => k !== "win")) {
      ch[k + "_min"] = f[k + "_min"].value || null;
      ch[k + "_max"] = f[k + "_max"].value || null;
    }
    const lo = Math.min(+$("#dw-lo").value, +$("#dw-hi").value), hi = Math.max(+$("#dw-lo").value, +$("#dw-hi").value);
    ch.win_min = lo > 0 ? lo : null;
    ch.win_max = hi < 100 ? hi : null;
    box.parentElement.classList.remove("open");
    go(withQuery(ch));
  };
  const dw = () => {
    const lo = Math.min(+$("#dw-lo").value, +$("#dw-hi").value), hi = Math.max(+$("#dw-lo").value, +$("#dw-hi").value);
    $("#dw-fill").style.left = lo + "%";
    $("#dw-fill").style.width = hi - lo + "%";
    // 1.35: the bars outside the range dim, the count says how many traders the range keeps (UI Lab 5, C5)
    const hist = data.hist?.win || [];
    const inside = (i) => i * 5 + 2.5 >= lo && i * 5 + 2.5 <= hi;
    box.querySelectorAll(".dw-hist i").forEach((bar, i) => bar.classList.toggle("off", !inside(i)));
    const n = hist.reduce((s, v, i) => s + (inside(i) ? v : 0), 0);
    $("#dw-v").textContent = `${lo}% – ${hi}%${hist.length ? ` · ${n.toLocaleString("ru-RU")} ${n % 10 === 1 && n % 100 !== 11 ? "трейдер" : n % 10 >= 2 && n % 10 <= 4 && (n % 100 < 10 || n % 100 >= 20) ? "трейдера" : "трейдеров"}` : ""}`;
  };
  $("#dw-lo").oninput = $("#dw-hi").oninput = dw;
  dw();
  $("#fclear").onclick = () => {
    const ch = { page: null, tag: null, active: null };
    for (const [k] of RANGES) ch[k + "_min"] = ch[k + "_max"] = null;
    go(withQuery(ch));
  };
}
