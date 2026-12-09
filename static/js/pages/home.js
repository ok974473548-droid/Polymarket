import { $, api, avatar, compact, date, delta, errorBox, esc, icon, num, pct, route, thumb, unwrap, usd, withQuery, yesNo, state, pageScope } from "../core.js";
import { lineChart, PALETTE } from "../chart.js";
import { marketCard } from "../cards.js";
import { traderRows } from "./traders.js";
import { patchHTML } from "../dom-update.js";

let slide = 0;

export function sparkline(values, w = 120, h = 36) {
  const v = values.filter((x) => x != null && isFinite(x));
  if (v.length < 2) return "";
  const min = Math.min(...v), max = Math.max(...v), span = max - min || 1;
  const pts = v.map((x, i) => `${((i / (v.length - 1)) * w).toFixed(1)},${(h - 3 - ((x - min) / span) * (h - 6)).toFixed(1)}`).join(" ");
  const up = v[v.length - 1] >= v[0];
  return `<svg class="spark" viewBox="0 0 ${w} ${h}" width="${w}" height="${h}" aria-hidden="true"><polyline points="${pts}" fill="none" stroke="${up ? "var(--green)" : "var(--red)"}" stroke-width="1.6" stroke-linejoin="round" stroke-linecap="round"/></svg>`;
}

export function eventCandidates(e) {
  // Multi-market events list one binary contract per candidate; a single contract lists its outcomes.
  const binary = e.contracts.filter((c) => c.outcomes.length === 2);
  const open = binary.filter((c) => !c.closed);
  // all markets of a finished event (a match with a draw), not the Yes/No of its first one
  const list = open.length ? open : e.closed ? binary : open;
  if (list.length > 1) {
    return list.map((c) => ({ name: c.label || c.question, image: c.image, price: c.outcomes[0].price, token: c.outcomes[0].token,
      volume: c.volume, change: c.change24h, condition: c.condition, index: 0, contract: c }))
      .sort((a, b) => (b.price ?? 0) - (a.price ?? 0));
  }
  const c = open[0] || e.contracts[0];
  if (!c) return [];
  return c.outcomes.map((o, i) => ({ name: yesNo(o.name), image: e.image, price: o.price, token: o.token, volume: null,
    change: i === 0 ? c.change24h : c.change24h != null ? -c.change24h : null, condition: c.condition, index: i, contract: c }));
}

export async function homePage(main) {
  const scope = pageScope(main);
  const $ = (selector) => main.querySelector(selector);
  const featuredState = { generation: 0, chart: null };
  scope.onDispose(() => { featuredState.controller?.abort(); featuredState.chart?.destroy(); });
  const q = route().q;
  const tab = q.get("show") === "traders" ? "traders" : "markets";
  main.innerHTML = `<div class="nebula-page-head"><div><div class="nebula-eyebrow">Nebula / Polymarket</div><h1>Обзор рынков прогнозов</h1>
    <p>Исследуйте рынки, цены исходов и сделки игроков. Ручные ставки и копирование работают с виртуальными средствами.</p></div><div class="nebula-head-actions"><a href="/markets">Все рынки</a></div></div>
    <nav class="cat-tabs home-topics" aria-label="Тематики рынков">${[["Обзор", "/"], ["Политика", "/search?q=политика"], ["Экономика", "/search?q=экономика"], ["Крипто", "/search?q=крипто"], ["Спорт", "/search?q=спорт"], ["Технологии", "/search?q=технологии"], ["Все темы", "/tags"]].map(([label, url], i) => `<a href="${url}" class="${i === 0 ? "cur" : ""}">${label}</a>`).join("")}</nav>
    <div class="home-grid nebula-home-grid"><section class="card featured nebula-feature" id="featured">${featureSkeleton()}</section>
      <aside class="home-side nebula-home-side"><div id="first-steps" data-ui-own></div><div id="kpis" class="kpis"><div class="kpi sk-block"></div></div>
      </aside></div>
    <div class="nebula-discover"><div class="nebula-discover-head"><h2>Исследовать рынки</h2><a href="/markets">Открыть каталог →</a></div><div class="switch-row"><div class="big-switch" role="tablist">
      <a href="${withQuery({ show: null })}" class="${tab === "markets" ? "cur" : ""}" role="tab" aria-selected="${tab === "markets"}" data-keep-scroll>Рынки</a>
      <a href="${withQuery({ show: "traders" })}" class="${tab === "traders" ? "cur" : ""}" role="tab" aria-selected="${tab === "traders"}" data-keep-scroll>Трейдеры</a></div></div>
    <div id="home-list"></div></div>`;
  firstSteps($("#first-steps"), scope);
  // The catalog does not depend on the overview aggregates or featured history.
  const catalog = tab === "markets"
    ? marketsList($("#home-list"), "oi", "", { registerRefresh: false, teaser: true })
    : homeTraders($("#home-list"));
  scope.refresh(async () => {
    await Promise.allSettled([
      catalog.then((refresh) => refresh?.()),
      api("/api/home", undefined, { signal: scope.signal }).then((fresh) => {
        if (!scope.active()) return;
        renderKpis($("#kpis"), fresh);
      }),
      refreshFeatured($("#featured"), scope, featuredState),
    ]);
  });
  let data;
  try {
    data = await api("/api/home", undefined, { signal: scope.signal });
    if (!scope.active()) return;
  } catch (e) {
    if (!scope.active()) return;
    $("#featured").innerHTML = errorBox(e);
    $("#kpis").replaceChildren();
    return;
  }
  renderKpis($("#kpis"), data);
  const featured = unwrap(data.featured) || [];
  renderFeatured($("#featured"), featured, scope, featuredState);
}

function renderKpis(host, data) {
  const v = data.volume || {};
  const chartVals = (v.data?.chart || []).map((p) => p[1]);
  const vol = v.data?.total24h;
  const move = v.data?.previous24h ? (vol / v.data.previous24h - 1) * 100 : null;
  patchHTML(host, `
    <div class="kpi card"><div><div class="kpi-val">${icon("trend", 16)} ${vol != null ? usd(vol, 0) : "—"}</div><small><span>Объём Polymarket за&nbsp;24&nbsp;ч</span>${delta(move)}</small></div>${sparkline(chartVals)}</div>`);
}


async function renderFeatured(host, list, scope, current) {
  const generation = ++current.generation;
  current.controller?.abort();
  current.controller = new AbortController();
  const signal = current.controller.signal;
  const active = () => scope.active() && generation === current.generation;
  if (!list.length) {
    host.innerHTML = '<p class="muted pad">Нет данных о событиях.</p>';
    return;
  }
  slide = ((slide % list.length) + list.length) % list.length;
  const brief = list[slide];
  let e;
  try {
    e = unwrap(await scope.track(api("/api/event?slug=" + encodeURIComponent(brief.slug), undefined, { signal })));
    if (!active()) return;
  } catch (err) {
    if (!active()) return;
    host.innerHTML = errorBox(err);
    return;
  }
  current.chart?.destroy();
  current.chart = null;
  current.slug = e.slug;
  const cands = eventCandidates(e).slice(0, 4);
  const rules = (e.rules || "").split(/\n+/)[0].slice(0, 260);
  host.innerHTML = `<div class="ft-head">${thumb(e.image, 64, "ft-img")}<div class="ft-title">
      <div class="chips">${e.tags.slice(0, 3).map((t) => `<a class="tchip" href="/tags/${esc(t.slug)}">${esc(t.label)}</a>`).join("")}</div>
      <h2><a href="/event/${esc(e.slug)}">${esc(e.title)}</a></h2><small>${icon("vol", 13)} ${usd(e.volume, 0)} объём</small></div>
      <div class="pager-dots"><button class="round-btn" data-slide="-1" aria-label="Предыдущее событие">${icon("left", 14)}</button><span>${slide + 1} из ${list.length}</span><button class="round-btn" data-slide="1" aria-label="Следующее событие">${icon("right", 14)}</button></div></div>
    <div class="ft-body"><div class="ft-outcomes">${cands.map((c, i) => `<a class="ft-row" href="/event/${esc(e.slug)}?contract=${c.condition}&outcome=${c.index}">
        ${c.image && c.image !== e.image ? thumb(c.image, 36) : `<span class="dot-lg" style="background:${PALETTE[i]}"></span>`}
        <span class="ft-name"><b>${esc(c.name)}</b>${c.volume != null ? `<small>${usd(c.volume, 0)} объём</small>` : ""}</span>
        ${c.change != null ? delta(c.change * 100, 0) : ""}<strong data-ft-price="${c.token}">${pct(c.price)}</strong></a>`).join("")}
        ${rules ? `<div class="ft-rules"><b>Разрешение:</b><p>${esc(rules)}${(e.rules || "").length > 260 ? "…" : ""}</p></div>` : ""}</div>
      <div class="ft-chart"><div class="legend">${cands.map((c, i) => `<span><i style="background:${PALETTE[i]}"></i>${esc(c.name)} <b data-ft-price="${c.token}">${pct(c.price)}</b></span>`).join("")}</div><div id="ft-plot"></div></div></div>`;
  host.querySelectorAll("[data-slide]").forEach((b) => (b.onclick = () => {
    slide += Number(b.dataset.slide);
    renderFeatured(host, list, scope, current);
  }));
  const series = await Promise.all(cands.map(async (c, i) => {
    try {
      const pts = unwrap(await scope.track(api(`/api/prices?token=${c.token}&window=1m`, undefined, { signal })));
      return { name: c.name, color: PALETTE[i], points: pts.map(([t, p]) => [t, p * 100]) };
    } catch {
      return { name: c.name, color: PALETTE[i], points: [] };
    }
  }));
  if (!active()) return;
  const plot = $("#ft-plot", host);
  if (plot) current.chart = lineChart(plot, series, { unit: "%", height: 250 });
  rememberFeatureHeight(host);
}

// 1.56: the skeleton of «Рынок дня» takes the height the card had last time on this screen width (CSS gives a
// close guess on the first visit), so the catalog below does not jump down when the card arrives.
const FEATURE_KEY = () => "nb:ft-h:" + (matchMedia("(max-width:720px)").matches ? "m" : "d");

function featureSkeleton() {
  let h = 0;
  try { h = Number(localStorage.getItem(FEATURE_KEY())) || 0; } catch {}
  return `<div class="sk-block sk-feature"${h > 100 && h < 2000 ? ` style="min-height:${Math.round(h)}px"` : ""}></div>`;
}

function rememberFeatureHeight(host) {
  const box = host.querySelector(".ft-head")?.parentElement;
  if (!box) return;
  const cs = getComputedStyle(host);
  const inner = host.getBoundingClientRect().height - parseFloat(cs.paddingTop) - parseFloat(cs.paddingBottom);
  try { localStorage.setItem(FEATURE_KEY(), String(Math.round(inner))); } catch {}
}

async function refreshFeatured(host, scope, current) {
  if (!current.slug) return;
  const generation = current.generation;
  const event = unwrap(await api("/api/event?slug=" + encodeURIComponent(current.slug), undefined, { signal: scope.signal }));
  if (!scope.active() || generation !== current.generation) return;
  const prices = new Map(event.contracts.flatMap((contract) => contract.outcomes.map((o) => [o.token, o.price])));
  for (const node of host.querySelectorAll("[data-ft-price]")) {
    if (prices.has(node.dataset.ftPrice)) node.textContent = pct(prices.get(node.dataset.ftPrice));
  }
}

export async function marketsList(host, order, tag = "", { registerRefresh = true, teaser = false } = {}) {
  const CAP = 8;  // overview teaser: a handful of cards, full catalog is the Markets section
  const scope = pageScope(host);
  let offset = 0, loading = false;
  const entries = [];
  const card = (row) => marketCard(row).replace('class="mcard"', `class="mcard" data-key="${esc(row.slug)}"`);
  host.innerHTML = '<div class="mgrid" id="mgrid"></div><div class="center"><button class="btn" id="more" hidden>Загрузить ещё</button></div>';
  const grid = $("#mgrid", host), more = $("#more", host);
  const clearError = () => host.querySelector(":scope > .error-box")?.remove();
  async function page() {
    if (loading || !scope.active()) return;
    loading = true;
    more.disabled = true;
    more.textContent = "Загрузка…";
    if (!entries.length) grid.innerHTML = '<div class="sk-block tall" role="status" aria-label="Загрузка рынков"></div>';
    try {
      let rows = unwrap(await api(`/api/markets?order=${order}&tag=${encodeURIComponent(tag)}&offset=${offset}`, undefined, { signal: scope.signal }));
      if (!scope.active()) return;
      if (teaser) rows = rows.slice(0, CAP);
      clearError();
      if (!entries.length) grid.replaceChildren();
      entries.push(...rows);
      grid.insertAdjacentHTML("beforeend", rows.map(card).join(""));
      offset += 20;
      more.hidden = teaser || rows.length < 20;
      if (!grid.children.length) grid.innerHTML = '<p class="muted pad">Активных рынков в этой категории нет.</p>';
    } catch (e) {
      if (!scope.active()) return;
      // 1.42: one message under the list (not one more per failed «Загрузить ещё»), with its own retry
      if (!entries.length) grid.replaceChildren();
      clearError();
      grid.insertAdjacentHTML("afterend", errorBox(e, "data-page-retry"));
      grid.nextElementSibling.querySelector("[data-page-retry]").onclick = (ev) => { ev.currentTarget.closest(".error-box").remove(); page(); };
    }
    loading = false;
    more.disabled = false;
    more.textContent = "Загрузить ещё";
  }
  const refresh = async () => {
    if (loading || !scope.active()) return;
    let rows = unwrap(await api(`/api/markets?order=${order}&tag=${encodeURIComponent(tag)}&offset=0`, undefined, { signal: scope.signal }));
    if (!scope.active() || loading) return;
    if (teaser) rows = rows.slice(0, CAP);
    // Keep the reader's order and already loaded pages; only update matching cards.
    const fresh = new Map(rows.map((row) => [row.slug, row]));
    if (!entries.length) {
      clearError();
      entries.push(...rows);
      offset = 20;
      more.hidden = teaser || rows.length < 20;
    }
    for (let i = 0; i < entries.length; i++) if (fresh.has(entries[i].slug)) entries[i] = fresh.get(entries[i].slug);
    patchHTML(grid, entries.map(card).join("") || '<p class="muted pad">Активных рынков в этой категории нет.</p>');
  };
  if (registerRefresh) scope.refresh(refresh);
  more.onclick = page;
  await page();
  return refresh;
}

async function homeTraders(host) {
  const scope = pageScope(host);
  host.innerHTML = '<div class="tablewrap" id="ht"></div><div class="center"><a class="btn" href="/traders">Весь рейтинг</a></div>';
  const refresh = async () => {
    const data = await api("/api/traders?size=10", undefined, { signal: scope.signal });
    if (scope.active()) patchHTML($("#ht", host), traderRows(data, false));
  };
  try { await refresh(); }
  catch (e) { if (scope.active()) $("#ht", host).innerHTML = errorBox(e, false); }
  return refresh;
}

// 1.36 (UI Lab 6, D4): «первые шаги» for a new person — four things worth trying once, ticked off as they happen.
// It goes away when all four are done or when the person closes it.
const STEPS_KEY = "nb:steps-hidden";
async function firstSteps(box, scope) {
  if (!box || !state.user) return;
  try { if (localStorage.getItem(STEPS_KEY) === "1") return; } catch { /* private mode */ }
  let d;
  try { d = await api("/api/first-steps", undefined, { background: true, signal: scope.signal }); } catch { return; }
  if (!scope.active()) return;
  const steps = [["bet", "Сделать первую ставку", "Откройте рынок и купите исход — деньги виртуальные", "/markets"],
    ["watch", "Добавить в избранное", "Звёздочка на рынке или у трейдера", "/traders"],
    ["copy", "Скопировать игрока", "Его новые сделки повторятся на вашем счёте", "/traders"],
    ["autopilot", "Включить автопилот", "Сам подберёт игроков и будет копировать их", "/autopilot"]];
  const done = steps.filter(([k]) => d[k]).length;
  if (done === steps.length) return;
  box.innerHTML = `<section class="card first-steps" aria-label="Первые шаги"><header><b>Первые шаги</b><span class="fs-count">${done} из ${steps.length}</span>
      <button type="button" class="icon-btn fs-x" aria-label="Скрыть первые шаги">${icon("x", 15)}</button></header>
    <div class="fs-bar" role="progressbar" aria-valuemin="0" aria-valuemax="${steps.length}" aria-valuenow="${done}"><i style="transform:scaleX(${(done / steps.length).toFixed(3)})"></i></div>
    <ol>${steps.map(([k, t, sub, href]) => `<li class="${d[k] ? "done" : ""}"><a href="${href}"><span class="fs-tick" aria-hidden="true">${d[k] ? icon("check", 13) : ""}</span><span><b>${t}</b><small>${sub}</small></span>${d[k] ? '<span class="sr-only">— сделано</span>' : icon("right", 14)}</a></li>`).join("")}</ol></section>`;
  box.querySelector(".fs-x").onclick = () => {
    try { localStorage.setItem(STEPS_KEY, "1"); } catch { /* private mode */ }
    box.innerHTML = "";
  };
}
