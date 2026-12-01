// Traders (1.28.0): who is worth copying. A pulse of three short lists (in form, best Nebula score, biggest in play),
// one row of views (rating, in form, for copying, whales) and one row of categories, then the rating as rows:
// result with a won/lost bar, the last 15 days, a win ring, money in play and the Nebula score.
import { $, api, avatar, CATEGORY_NAMES, compact, compactFull, errorBox, esc, go, icon, num, pager, route,
  short, starBtn, TAG_NAMES, withQuery, pageScope, replaceQuery } from "../core.js";
import { patchHTML } from "../dom-update.js";

// A view is a ready ordering of the same rating.
export const VIEWS = [
  ["pnl", "Рейтинг", "trophy", "Самый большой результат за всё время"],
  ["pnl_15d", "В форме", "fire", "Больше всех заработали за 15 дней"],
  ["score", "Для копирования", "pilot", "Лучшая оценка Nebula: умение, стабильность, копируемость"],
  ["networth", "Киты", "whale", "Больше всех денег в открытых ставках"],
];
const CATS = ["overall", "politics", "sports", "crypto", "esports", "finance", "economy", "tech", "culture", "weather", "mentions"];
const RANGES = [["pnl", "Результат, $"], ["networth", "Сейчас в игре, $"], ["win", "Доля выигрышей, %"], ["positions", "Всего ставок"],
  ["active", "Открытых ставок"], ["gains", "Выиграно, $"], ["losses", "Проиграно, $"]];

const traderName = (r) => {
  const n = r.name || "";
  return /^0x[0-9a-f]{16,}/i.test(n) || !n ? short(r.wallet) : n;
};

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
    return `<th class="num"><a class="sort ${cur ? "cur" : ""}" href="${withQuery({ sort: key, dir: next, page: null })}" data-keep-scroll ${tip ? `title="${esc(tip)}"` : ""}>${label}<span class="sort-ic">${cur ? (data.dir === "desc" ? "▼" : "▲") : ""}</span></a></th>`;
  };
  if (!data.rows.length) return `<p class="muted pad">По этим условиям трейдеров нет.</p>`;
  const top = Math.max(1, ...data.rows.map((r) => Math.abs(r.pnl || 0)));
  return `<table class="table tr-table"><thead><tr><th class="tr-rank-h">#</th><th>Трейдер</th>${head("pnl", "Результат", "Сколько заработал или потерял за всё время")}
    ${head("pnl_15d", "15 дней", "Результат за последние 15 дней")}${head("win", "Выигрыши", "Доля ставок, закрытых в плюс")}
    ${head("networth", "В игре", "Сколько стоят открытые ставки сейчас")}${head("score", "Оценка", "Оценка Nebula для копирования, 0–100")}<th class="w-star"></th></tr></thead><tbody>
    ${data.rows.map((r) => {
      const ready = r.stats_at != null;
      const wait = '<span class="calc">считается</span>';
      const tags = (r.tags || []).filter((t) => t !== "top10").slice(0, 2);
      const winShare = r.win_rate != null ? r.win_rate / 100 : null;
      return `<tr data-key="${esc(r.wallet)}">
      <td class="tr-rank-c"><span class="lb-rank ${r.rank <= 3 ? "r" + r.rank : ""}">${r.rank}</span></td>
      <td class="tr-who"><a class="trader-cell" href="/traders/${r.wallet}">${avatar(r.wallet, r.image, r.name, 34)}<span><b title="${esc(r.name || r.wallet)}">${mark(traderName(r), route().q.get("search") || "")}</b>
        ${(() => { const sub = (r.kind_label ? esc(r.kind_label) : ready ? `${num(r.positions)}${r.partial ? "+" : ""} ставок` : "") + tags.map((t) => ` <span class="ttag ttag-${t}">${esc(TAG_NAMES[t] || t)}</span>`).join(""); return sub ? `<small>${sub}</small>` : ""; })()}</span></a></td>
      <td class="num tr-res" data-label="Результат"><b class="${(r.pnl || 0) >= 0 ? "up" : "down"}">${compactFull(r.pnl || 0, true)}</b>
        <span class="lb-bar ${r.pnl < 0 ? "neg" : ""}"><i style="width:${Math.max(2, (Math.abs(r.pnl || 0) / top) * 100).toFixed(1)}%"></i></span></td>
      <td class="num" data-label="15 дней">${!ready ? wait : r.pnl_15d ? `<span class="${r.pnl_15d >= 0 ? "up" : "down"}">${r.pnl_15d >= 0 ? "+" : "−"}${compact(Math.abs(r.pnl_15d)).slice(1)}</span>` : '<span class="muted">0</span>'}</td>
      <td class="num" data-label="Выигрыши">${!ready ? wait : `<span class="tr-win">${ring(winShare, Math.round(r.win_rate ?? 0) + "%", { size: 34 })}<small>${num(r.wins)} из ${num(r.positions)}${r.partial ? "+" : ""}</small></span>`}</td>
      <td class="num" data-label="В игре">${!ready ? wait : r.networth > 0.5 ? `<b>${compact(r.networth)}</b><small class="block muted">${num(r.active)} ставок</small>` : '<span class="muted">нет ставок</span>'}</td>
      <td class="num" data-label="Оценка">${scoreRing(r.score)}</td>
      <td class="w-star">${starBtn("trader", r.wallet, r.name, r.image)}</td></tr>`;
    }).join("")}</tbody></table>`;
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
  const sort = VIEWS.some((v) => v[0] === q.get("sort")) || ["win", "positions", "active", "gains", "losses"].includes(q.get("sort")) ? q.get("sort") : "pnl";
  const cat = CATS.includes(q.get("category")) ? q.get("category") : "overall";
  const params = new URLSearchParams(q);
  params.set("sort", sort);
  params.set("category", cat);
  const view = VIEWS.find((v) => v[0] === sort);
  const filtersOn = ["tag", "active", ...RANGES.flatMap(([k]) => [k + "_min", k + "_max"])].filter((k) => q.get(k)).length;
  main.innerHTML = `<header class="nb-page-head tr-head"><div><div class="nb-kicker">NEBULA / ТРЕЙДЕРЫ</div><h1>Трейдеры Polymarket</h1>
      <p>Кого стоит копировать: результат, форма сейчас и оценка Nebula.</p></div></header>
    <section class="tr-pulse" id="tr-pulse" aria-label="Подборки">${[0, 1, 2].map(() => '<div class="tr-pulse-card"><div class="sk-line"></div><div class="sk-line"></div><div class="sk-line"></div></div>').join("")}</section>
    <div class="tr-controls">
      <nav class="seg tr-views" aria-label="Вид рейтинга">${VIEWS.map(([k, l, ic, tip]) => `<a href="${withQuery({ sort: k === "pnl" ? null : k, dir: null, page: null, tab: null })}" class="${sort === k ? "cur" : ""}" title="${esc(tip)}" data-keep-scroll>${icon(ic, 14)} ${l}</a>`).join("")}</nav>
      <div class="tr-tools"><label class="search-mini">${icon("search", 14)}<input id="tr-search" type="search" placeholder="Имя или адрес" value="${esc(q.get("search") || "")}" aria-label="Поиск трейдера"></label>
        <div class="dropdown filters-dd"><button class="btn btn-sm">${icon("sliders", 14)} Фильтры${filtersOn ? ` <span class="count">${filtersOn}</span>` : ""}</button><div class="menu filters-panel" id="fpanel"></div></div></div></div>
    <nav class="cat-tabs tr-cats" aria-label="Категория">${CATS.map((k) => `<a href="${withQuery({ category: k === "overall" ? null : k, page: null, tab: null })}" class="${cat === k ? "cur" : ""}" data-keep-scroll>${k === "overall" ? "Все рынки" : CATEGORY_NAMES[k]}</a>`).join("")}</nav>
    ${filterChips(q)}
    <nav class="tr-sortchips" aria-label="Сортировка">${[["pnl", "Результат"], ["pnl_15d", "15 дней"], ["win", "Выигрыши"], ["networth", "В игре"], ["score", "Оценка"]].map(([k, l]) => `<a href="${withQuery({ sort: k === "pnl" ? null : k, dir: sort === k && q.get("dir") !== "asc" ? "asc" : null, page: null })}" class="chip ${sort === k ? "on" : ""}" data-keep-scroll>${l}${sort === k ? (q.get("dir") === "asc" ? " ↑" : " ↓") : ""}</a>`).join("")}</nav>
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
  const drawBoard = (data) => {
    const note = data.ready < data.total
      ? `<p class="calc-note">${icon("clock", 14)} Статистика готова для ${num(data.ready)} из ${num(data.total)} трейдеров, остальные досчитываются.</p>` : "";
    patchHTML($("#board"), note + traderRows(data) + `<div class="table-foot">${pager(data.page, data.size, data.total, (p) => withQuery({ page: p }))}
    <label class="rows-sel">Строк<select id="tr-size">${[10, 25, 50, 100].map((n) => `<option ${n === data.size ? "selected" : ""}>${n}</option>`).join("")}</select></label></div>`);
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
  return `<div class="tr-fchips">${items.map(([c, l]) => `<a class="chip on" href="${withQuery({ ...c, page: null })}" data-keep-scroll>${esc(l)} ✕</a>`).join("")}<a class="small muted" href="${withQuery({ ...all, page: null })}" data-keep-scroll>Сбросить всё</a></div>`;
}

// Three short lists over the same rating: who is in form, who Nebula rates best, who has most in play.
async function pulse(host, cat) {
  const scope = pageScope(host);
  const pick = (sort) => api(`/api/traders?sort=${sort}&size=10&category=${cat}`, undefined, { signal: scope.signal }).then((d) => d.rows).catch(() => []);
  const [form, best, whales] = await Promise.all([pick("pnl_15d"), pick("score"), pick("networth")]);
  if (!scope.active()) return;
  const card = (ic, title, sort, rows, value) => `<article class="tr-pulse-card"><header><span>${icon(ic, 15)} ${title}</span>
      <a href="${withQuery({ sort, dir: null, page: null })}" data-keep-scroll>Все ${icon("right", 12)}</a></header>
    ${rows.length ? rows.map((r, i) => `<a class="tr-pulse-row" href="/traders/${r.wallet}"><em>${i + 1}</em>${avatar(r.wallet, r.image, r.name, 26)}<span>${esc(traderName(r))}</span>${value(r)}</a>`).join("")
      : '<p class="muted small">Пока нет данных</p>'}</article>`;
  patchHTML(host, card("fire", "В форме · 15 дней", "pnl_15d", form.filter((r) => r.pnl_15d > 0).slice(0, 3),
    (r) => `<b class="up">+${compact(r.pnl_15d).slice(1)}</b>`)
    + card("pilot", "Для копирования", "score", best.filter((r) => r.score > 0).slice(0, 3),
      (r) => `<b class="tr-score">${Math.round(r.score)}<small>/100</small></b>`)
    + card("whale", "Больше всех в игре", "networth", whales.filter((r) => r.networth > 0).slice(0, 3),
      (r) => `<b>${compact(r.networth)}</b>`));
}

function filtersPanel(box, data) {
  const $ = (selector) => box.querySelector(selector);
  const q = route().q;
  box.innerHTML = `<form id="fform"><div class="fgrid">
    <label class="field-sm">Метка<select name="tag"><option value="">Любая</option>${Object.entries(data.tags).map(([k, l]) =>
      `<option value="${k}" ${q.get("tag") === k ? "selected" : ""}>${esc(l)}</option>`).join("")}</select></label>
    <label class="toggle field-sm"><input type="checkbox" name="active" ${q.get("active") === "1" ? "checked" : ""}><span></span> Только с открытыми ставками</label>
    <div class="range dual-win"><span>Доля выигрышей, %</span><div class="dual"><div class="tr"><i id="dw-fill"></i></div>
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
    $("#dw-v").textContent = `${lo}% – ${hi}%`;
  };
  $("#dw-lo").oninput = $("#dw-hi").oninput = dw;
  dw();
  $("#fclear").onclick = () => {
    const ch = { page: null, tag: null, active: null };
    for (const [k] of RANGES) ch[k + "_min"] = ch[k + "_max"] = null;
    go(withQuery(ch));
  };
}
