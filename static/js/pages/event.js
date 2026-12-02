// Event card, modelled on polymarketanalytics.com/event/<slug>: header with tags and watchlist, Chart / Largest
// holders / Trades tabs, period selector with a custom range, outcome rows with buy buttons, short rules,
// Live News sidebar and the order ticket (Buy/Sell, Market/Limit, Yes/No, $ amount, To win).
import { $, $$, ago, announce, api, pushLayer, modal, avatar, cents, compact, date, delta, errorBox, esc, go, hint, icon, loadSession, pct, route, short,
  sheetSwipe, signedUsd, starBtn, state, thumb, toast, unwrap, usd, withQuery, yesNo, shares as fmtShares, pageScope } from "../core.js";
import { PALETTE } from "../chart.js";
import { cryptoRound, liveFeed, stopLive } from "../livechart.js";
import { clampMore, detents, holdTo, holdUpConfirm, slideConfirm, toolbar, unslide } from "../ui-nav.js";
import { probChart } from "../probchart.js";
import { bindStream, streamCard } from "../stream.js";
import { roll, rollHtml } from "../roll.js";
import { eventCandidates } from "./home.js";
import { thinMarket } from "../cards.js";
import { bookHtml } from "../bookview.js";
import { tradesTable } from "./trader.js";
import { header } from "../layout.js";

const TABS = [["chart", "График"], ["holders", "Крупные держатели"], ["trades", "Сделки"]];
// the periods of polymarket.com's charts; "ВСЕ" is chosen there by default
const WINDOWS = [["1h", "1Ч"], ["6h", "6Ч"], ["1d", "1Д"], ["1w", "1Н"], ["1m", "1М"], ["max", "ВСЕ"]];
let chart = null;
let ticketCtl = null;

// Which chart the page shows is decided by the server (kontur/views.py), as polymarket.com decides it: a crypto
// round, one line, a match, several outcomes, or no chart at all for independent questions.
function viewOf(e) {
  return e.view || { kind: "none", lines: [], main: [] };     // a copy of the event cached before 1.8.0
}

// the main market of a match (who wins) first in the list and in the ticket, then the rest in their order
function mainFirst(cands, v) {
  if (!v.main?.length) return cands;
  const rank = (c) => (v.main.includes(c.condition) ? v.main.indexOf(c.condition) : v.main.length);
  return cands.map((c, i) => [c, i]).sort((x, y) => rank(x[0]) - rank(y[0]) || x[1] - y[1]).map((x) => x[0]);
}

export async function eventPage(main, slug) {
  const scope = pageScope(main);
  const $ = (selector) => main.querySelector(selector);
  scope.onDispose(() => { stopLive(); chart = null; ticketCtl = null; });
  stopLive();
  chart = null;
  const q = route().q;
  const tab = TABS.some((t) => t[0] === q.get("tab")) ? q.get("tab") : "chart";
  main.innerHTML = `<nav class="nb-breadcrumb" aria-label="Навигация по событиям"><a href="/markets">Рынки</a><span>/</span><span>Событие</span></nav><div class="event-layout nb-event-layout"><div class="ev-main" id="ev-main"><div class="sk-block tall"></div></div>
    <aside class="ev-side"><div id="ticket" class="card ticket"></div><section class="card news" id="news"></section></aside></div>`;
  let e;
  try {
    e = unwrap(await api("/api/event?slug=" + encodeURIComponent(slug), undefined, { signal: scope.signal }));
    if (!scope.active()) return;
  } catch (err) {
    if (!scope.active()) return;
    $("#ev-main").innerHTML = errorBox(err);
    $(".ev-side").remove();
    return;
  }
  document.title = e.title + " · Nebula";
  const v = viewOf(e);
  const cands = mainFirst(eventCandidates(e), v);
  const listOnly = v.kind === "none" || v.kind === "asset";
  const host = $("#ev-main");
  const showAllTags = q.get("alltags") === "1";
  const tags = showAllTags ? e.tags : e.tags.slice(0, 4);
  host.innerHTML = `${streamCard(e)}<header class="ev-head nb-event-head">${thumb(e.image, 72, "ev-img")}<div class="ev-title">
      <div class="chips">${tags.map((t) => `<a class="tchip" href="/tags/${esc(t.slug)}">${esc(t.label)}</a>`).join("")}
        ${e.tags.length > 4 ? `<a class="tchip more" href="${withQuery({ alltags: showAllTags ? null : "1" })}" data-keep-scroll>${showAllTags ? "− Меньше" : "+" + (e.tags.length - 4) + " ещё"}</a>` : ""}</div>
      <h1>${esc(e.title)}</h1>
      <div class="ev-meta"><span>${icon("vol", 14)} ${usd(e.volume, 0)} объём</span>${e.end ? `<span>${icon("calendar", 14)} ${date(e.end)}</span>` : ""}
        ${e.oi != null ? `<span>${icon("bank", 14)} ${compact(e.oi)} открытый интерес</span>` : ""}${e.closed ? '<span class="badge badge-red">Закрыто</span>' : ""}${thinMarket(e) ? `<span class="thin-badge" data-tip="${esc(thinMarket(e))}">мало сделок</span>` : ""}</div></div>
      <div class="ev-actions">${starBtn("event", e.slug, e.title, e.image, true).replace('class="star-btn', 'class="btn btn-sm star-btn')}
        <a class="btn btn-sm" href="https://polymarket.com/event/${esc(e.slug)}" target="_blank" rel="noopener noreferrer">${icon("ext", 14)} Polymarket</a></div></header>
    <nav class="tabs" aria-label="Разделы события" data-swipe-tabs>${TABS.map(([k, l]) =>
      `<a href="${withQuery({ tab: k === "chart" ? null : k, cursor: null })}" class="${tab === k ? "cur" : ""}" data-keep-scroll>${k === "chart" && listOnly ? "Исходы" : l}</a>`).join("")}</nav>
    <div id="ev-tab" data-swipe-pane></div>`;
  bindStream(host);
  const tabHost = $("#ev-tab");
  if (tab === "chart") chartTab(tabHost, e, cands);
  else if (tab === "holders") holdersTab(tabHost, e, cands);
  else tradesTab(tabHost, e);
  ticket(main, e, cands);
  // 1.35: the page's main actions float above the dock on a phone (UI Lab 5, N5)
  const mc = cands.find((c) => c.contract?.outcomes?.length === 2 && !c.contract.closed)?.contract;
  if (mc && !e.closed) {
    const buy = (o) => () => { ticketCtl?.select(mc.condition, o, "buy"); openTicketSheet(main); };
    const star = { cls: "round", aria: "В избранное", html: icon("star", 18), onClick: () => main.querySelector(".ev-actions .star-btn")?.click() };
    toolbar(scope, e.contracts.filter((c) => !c.closed).length > 1
      ? [{ cls: "primary", html: `${icon("plus", 16)} Сделать ставку`, onClick: buy(0) }, star]
      : [{ cls: "yes", html: `${esc(yesNo(mc.outcomes[0].name))} <b>${cents(mc.outcomes[0].price)}</b>`, onClick: buy(0) },
        { cls: "no", html: `${esc(yesNo(mc.outcomes[1].name))} <b>${cents(mc.outcomes[1].price)}</b>`, onClick: buy(1) }, star]);
  }
  newsBox($("#news"), e);
  goLive(main, e, cands, tab);
}

// ------------------------------------------------------------------ live prices on the page
// One connection brings every price change of the outcomes shown (and the coin price on a crypto round); the numbers
// roll to their new values, the chart lines grow.
function goLive(main, e, cands, tab) {
  const scope = pageScope(main);
  if (e.closed) return;
  const v = viewOf(e);
  const toks = v.lines.map((l) => l.token).filter(Boolean);
  const shown = [...new Set([...cands.slice(0, 12).map((c) => c.contract), ...e.contracts.filter((c) => !c.closed)])];
  for (const c of shown) for (const o of c.outcomes.slice(0, 2)) if (o.token) toks.push(o.token);
  const coin = v.kind === "round" && tab === "chart" ? v.symbol : "";
  liveFeed([...new Set(toks)], coin, (tok, p) => {
    if (!scope.active()) return;
    for (const c of e.contracts) for (const o of c.outcomes) if (o.token === tok) o.price = p;
    main.querySelectorAll(`[data-p="${tok}"]`).forEach((el) => roll(el, pct(p)));
    main.querySelectorAll(`[data-c="${tok}"]`).forEach((el) => roll(el, cents(p)));
    chart?.price?.(tok, p);
  }, (t, v) => chart?.coin?.(t, v), { scope, round: coin ? e.slug : "", onTrade: (side, usd) => chart?.trade?.(side, usd) });
}

// ------------------------------------------------------------------ chart + outcomes
// 1.30: how the market resolves in three lines — source, date, condition; the full text on demand
function rulesHtml(e) {
  if (!e.rules) return "";
  requestAnimationFrame(() => clampMore(document.body));   // 1.37: three lines and «показать ещё N строк»
  const src = e.resolution ? (/^https?:\/\//.test(e.resolution) ? `<a href="${esc(e.resolution)}" target="_blank" rel="noopener noreferrer">${esc(e.resolution.replace(/^https?:\/\/(www\.)?/, "").split("/")[0])}</a>` : esc(e.resolution)) : "";
  const end = e.end ? new Date(e.end).toLocaleString("ru-RU", { day: "numeric", month: "long", hour: "2-digit", minute: "2-digit" }) : "";
  return `<section class="card rules rules-card"><h2>${icon("info", 16)} Как решится</h2>
    <div class="rc-lines">${src ? `<div>${icon("ext", 14)}<span>Источник: <b>${src}</b></span></div>` : ""}${end ? `<div>${icon("calendar", 14)}<span>Срок: <b>${esc(end)}</b></span></div>` : ""}
      <div>${icon("check", 14)}<span>${esc(shortRules(e.rules))}</span></div></div>
    <div class="rc-full"><b class="rc-h">Полные правила</b><p class="clamped" data-clamp>${esc(e.rules)}</p><button type="button" class="link-btn more-btn">Показать полностью</button></div></section>`;
}

function chartTab(host, e, cands) {
  const $ = (selector, root = host) => root.querySelector(selector);
  const v = viewOf(e);
  if (v.kind === "round") return cryptoTab(host, e, cands);
  if (v.kind === "single" || v.kind === "match") return linesTab(host, e, cands, v);
  if (v.kind === "multi") return multiTab(host, e, cands, v);
  // independent questions ("will he say…", "by which date…"): polymarket.com shows the list only, no chart
  host.innerHTML = `<section class="outcomes" id="outcomes"></section>${rulesHtml(e)}`;
  outcomes($("#outcomes"), e, cands);
}

async function cryptoTab(host, e, cands) {
  const scope = pageScope(host);
  const $ = (selector, root = host) => root.querySelector(selector);
  host.innerHTML = `<div id="lv-host"></div><section class="outcomes" id="outcomes"></section>${rulesHtml(e)}`;
  outcomes($("#outcomes"), e, cands);
  const round = await cryptoRound($("#lv-host"), e.slug);
  if (!scope.active()) return;
  if (round) chart = { coin: (t, v) => round.coin(t, v), trade: (side, usd) => round.trade(side, usd) };
}

const windowOf = (q) => (WINDOWS.some((w) => w[0] === q.get("w")) ? q.get("w") : "max");
const periods = (win, custom = false) => `<div class="seg" role="group" aria-label="Период" data-scrub>${WINDOWS.map(([k, l]) =>
  `<a href="${withQuery({ w: k === "max" ? null : k, from: null, to: null })}" class="${win === k && !custom ? "cur" : ""}" data-keep-scroll>${l}</a>`).join("")}</div>`;
// the event's creation: "ВСЕ" of a young market then comes in fine steps (see polymarket.prices)
const sinceOf = (e) => Math.floor(Date.parse(e.created || e.start || "") / 1000) || 0;
// "Yes" / "Up" in the header of a one-line chart, in Polymarket's words
const OUTCOME_WORDS = { yes: "Да", no: "Нет", up: "Вырастет", down: "Упадёт" };
const outcomeWord = (name) => OUTCOME_WORDS[String(name || "").toLowerCase()] || name;

async function loadLines(e, list, win, range = "", visible = () => true, scope) {
  const since = win === "max" && !range ? sinceOf(e) : 0;
  return Promise.all(list.map(async (l, i) => {
    let pts = [];
    try {
      pts = l.token ? unwrap(await api(`/api/prices?token=${l.token}&window=${win}${range}${since ? "&since=" + since : ""}`, undefined, { signal: scope?.signal })) : [];
    } catch { /* an empty line */ }
    return { name: yesNo(l.name), color: l.color, points: pts, token: l.token, visible: visible(i) };
  }));
}

const SPANS = { "1h": 3600, "6h": 6 * 3600, "1d": 86400, "1w": 7 * 86400, "1m": 30 * 86400 };
function comparePrevious(host, scope, lines, redraw) {
  const seg = host.querySelector(".chart-card .seg");
  if (!seg) return;
  let held = null;
  holdTo(seg, async (a) => {
    const w = new URL(a.href, location.href).searchParams.get("w"), span = SPANS[w];
    const line = lines.find((l) => l.visible !== false && l.token);
    if (!span || !line) return toast("Сравнение есть у периодов 1Ч–1М");
    const at = Math.floor(Date.now() / 1000);
    held = a;
    a.classList.add("comparing");
    try {
      const pts = unwrap(await api(`/api/prices?token=${line.token}&start=${at - 2 * span}&end=${at - span}`, undefined, { signal: scope.signal }));
      if (held !== a) return;
      redraw([{ name: "Прошлый период", color: "#b3a6c6", ghost: true, points: pts.map(([t, p]) => [t + span, p]) }]);
      announce(`Пунктиром — ${a.textContent} до этого`);
    } catch { /* nothing to compare with */ }
  }, { sel: "a", when: (a) => !!SPANS[new URL(a.href, location.href).searchParams.get("w")] });
  const drop = () => { if (!held) return; held.classList.remove("comparing"); held = null; redraw([]); };
  for (const k of ["pointerup", "pointercancel"]) addEventListener(k, drop, { signal: scope.signal });
}

function changeOf(e, line) {
  const c = e.contracts.find((x) => x.condition === line.condition);
  if (c?.change24h == null) return "";
  const ch = (line.index ? -c.change24h : c.change24h) * 100;
  return delta(ch, Math.abs(ch) < 1 ? 1 : 0);
}

// one line ("3% chance") or a match (the sides in their colours)
async function linesTab(host, e, cands, v) {
  const scope = pageScope(host);
  const $ = (selector, root = host) => root.querySelector(selector);
  const q = route().q;
  const win = windowOf(q);
  const single = v.kind === "single";
  const first = v.lines[0];
  const head = single
    ? `<div class="lv-single"><small>${esc(outcomeWord(first.name))}</small>
        <div><b><span data-p="${first.token}" data-head-figure>${rollHtml(pct(first.price))}</span> вероятность</b>${changeOf(e, first)}</div></div>`
    : `<div class="lv-teams">${v.lines.map((l) => `<span><i style="background:${l.color}"></i>${esc(yesNo(l.name))}</span>`).join("")}</div>
       ${e.live ? '<span class="lv-live">В эфире</span>' : ""}`;
  host.innerHTML = `<section class="card chart-card lv-card ${single ? "lv-one" : ""}">
      <div class="lv-pair-head">${head}${periods(win)}</div>
      <div id="plot"></div></section>
    <section class="outcomes" id="outcomes"></section>${rulesHtml(e)}`;
  outcomes($("#outcomes"), e, cands);
  const lines = await loadLines(e, v.lines, win, "", undefined, scope);
  if (!scope.active() || !$("#plot")) return;
  // one line: the header shows the chance at the moment under the pointer, and the current one again after
  const headNum = single ? $(".lv-single [data-p]") : null;
  const current = () => e.contracts.find((c) => c.condition === first.condition)?.outcomes[first.index]?.price;
  const draw = (extra = []) => probChart($("#plot"), [...lines, ...extra], { height: 300, tags: !single,
    onHover: headNum ? (vals) => roll(headNum, pct(vals ? vals[0] : current())) : null });
  let pc = draw();
  chart = { price: (tok, p) => lines.forEach((l, i) => l.token === tok && pc.add(i, p)) };
  // 1.44 (У5): hold a period — the same span just before it appears dashed over the line; lift — it goes
  comparePrevious(host, scope, lines, (extra) => { if (scope.active() && $("#plot")) pc = draw(extra); });
}

// several outcomes: the four most likely drawn, the rest a click away in the legend
function multiTab(host, e, cands, v) {
  const $ = (selector, root = host) => root.querySelector(selector);
  const q = route().q;
  const win = windowOf(q);
  const start = q.get("from"), end = q.get("to");
  const showAll = q.get("all") === "1";
  const top = v.lines;
  const hidden = new Set((q.get("hide") || "").split(",").filter(Boolean).map(Number));
  host.innerHTML = `<section class="card chart-card">
      <div class="chart-tools">${periods(win, Boolean(start))}
        <details class="range-pick"><summary class="btn btn-sm">${icon("calendar", 14)} ${start ? esc(start) + " — " + esc(end || "сегодня") : "Диапазон"}</summary>
          <form class="range-form"><label>С<input type="date" name="from" value="${esc(start || "")}" required></label>
          <label>По<input type="date" name="to" value="${esc(end || "")}"></label><button class="btn btn-primary btn-sm">Показать</button>
          ${start ? `<a class="btn btn-sm" href="${withQuery({ from: null, to: null })}" data-keep-scroll>Сбросить</a>` : ""}</form></details></div>
      <div class="legend" id="legend">${top.map((l, i) => `<button class="lg ${hidden.has(i) ? "off" : ""} ${i >= 4 && !showAll ? "extra" : ""}" data-i="${i}" aria-pressed="${!hidden.has(i)}"><i style="background:${l.color}"></i>${esc(l.name)} <b data-p="${l.token}">${rollHtml(pct(l.price))}</b></button>`).join("")}
        ${top.length > 4 ? `<a class="lg-more" href="${withQuery({ all: showAll ? null : "1" })}" data-keep-scroll>${showAll ? "− Меньше" : "+" + (top.length - 4) + " ещё"}</a>` : ""}</div>
      <div id="plot" class="plot"></div></section>
    <section class="outcomes" id="outcomes"></section>
    ${rulesHtml(e)}`;
  $(".range-form", host).onsubmit = (ev) => {
    ev.preventDefault();
    const f = ev.target;
    go(withQuery({ from: f.from.value, to: f.to.value || null, w: null }));
  };
  outcomes($("#outcomes"), e, cands);
  drawChart(host, e, top, win, start, end, hidden, showAll);
}

function shortRules(text) {
  const first = text.split(/\n\s*\n/)[0].trim();
  return first.length > 600 ? first.slice(0, 600).replace(/\s+\S*$/, "") + "…" : first;
}

async function drawChart(host, e, top, win, start, end, hidden, showAll) {
  const scope = pageScope(host);
  const $ = (selector) => host.querySelector(selector);
  const $$ = (selector) => [...host.querySelectorAll(selector)];
  const plot = $("#plot");
  const toTs = (d, endOfDay) => (d ? Math.floor(new Date(d + (endOfDay ? "T23:59:59" : "T00:00:00")).getTime() / 1000) : "");
  const range = start ? `&start=${toTs(start)}&end=${toTs(end, true) || Math.floor(Date.now() / 1000)}` : "";
  const series = await loadLines(e, top, win, range, (i) => !hidden.has(i) && (i < 4 || showAll), scope);
  if (!scope.active() || !plot.isConnected) return;
  let pc = probChart(plot, series, { height: 320 });
  // a chosen past range does not grow with live prices
  chart = { price: (tok, p) => !start && series.forEach((l, i) => l.token === tok && pc.add(i, p)) };
  // 1.44 (У5): hold a period — the leading outcome's previous span, dashed (series keeps its visibility marks)
  if (!start) comparePrevious(host, scope, series, (extra) => { if (scope.active() && plot.isConnected) pc = probChart(plot, [...series, ...extra], { height: 320 }); });
  for (const b of $$("#legend .lg")) {
    b.onclick = () => {
      const i = Number(b.dataset.i);
      const off = !b.classList.toggle("off");
      b.setAttribute("aria-pressed", !off);
      pc.setVisible(i, !off);
      if (series[i]) series[i].visible = !off;   // kept when the chart is drawn again (the held comparison)
      const now = new Set($$("#legend .lg.off").map((x) => x.dataset.i));
      history.replaceState({}, "", withQuery({ hide: [...now].join(",") || null }));
    };
  }
}

function outcomes(host, e, cands) {
  const main = host.closest("#main");
  const $ = (selector) => main.querySelector(selector);
  const q = route().q;
  const all = q.get("rows") === "all";
  const list = all ? cands : cands.slice(0, 8);
  const multi = cands.length && cands[0].contract !== cands[cands.length - 1].contract;
  const closed = e.contracts.filter((c) => c.closed);
  // the row's dot in the colour of its line on the chart; a match's Yes/No markets (a team, the draw) by the line's name
  const v = viewOf(e);
  const lineColor = new Map(v.lines.map((l) => [l.token, l.color]));
  const lineName = new Map(v.kind === "match" ? v.lines.filter((l) => l.name === "Ничья").map((l) => [l.token, l.name]) : []);
  host.innerHTML = `<div class="out-head"><span>Исход</span><span>Вероятность</span><span></span></div>
    ${list.map((c, i) => {
      const yes = c.contract.outcomes[0], no = c.contract.outcomes[1];
      const live = !c.contract.closed && c.contract.accepting;
      return `<div class="out-row">
        <div class="out-name">${multi && c.image ? thumb(c.image, 40) : `<span class="dot-lg" style="background:${lineColor.get(c.token) || PALETTE[i % PALETTE.length]}"></span>`}
          <div><b>${esc(lineName.get(c.token) || c.name)}</b><small>${c.volume != null ? usd(c.volume, 0) + " объём" : ""}</small></div></div>
        <div class="out-pct"><strong data-p="${c.token}">${rollHtml(pct(c.price))}</strong>${c.change != null ? delta(c.change * 100, 0) : '<span class="dpill-gap" aria-hidden="true"></span>'}</div>
        <div class="out-btns">${multi
          ? `<button class="buy yes" data-pick="${c.contract.condition}" data-o="0" ${live ? "" : "disabled"}><span class="bn">Купить ${esc(yesNo(yes.name))}</span> <span data-c="${yes.token}">${rollHtml(cents(yes.price))}</span></button>
             <button class="buy no" data-pick="${c.contract.condition}" data-o="1" ${live ? "" : "disabled"}><span class="bn">Купить ${esc(yesNo(no.name))}</span> <span data-c="${no.token}">${rollHtml(cents(no.price))}</span></button>`
          : `<button class="buy ${c.index ? "no" : "yes"}" data-pick="${c.contract.condition}" data-o="${c.index}" ${live ? "" : "disabled"}>Купить <span data-c="${c.token}">${rollHtml(cents(c.price))}</span></button>`}</div></div>`;
    }).join("")}
    ${cands.length > 8 ? `<a class="show-all" href="${withQuery({ rows: all ? null : "all" })}" data-keep-scroll>${all ? "Свернуть" : `Показать все позиции (${cands.length})`}</a>` : ""}
    ${closed.length && multi ? `<details class="closed-list"><summary>Завершённые рынки (${closed.length})</summary>${closed.map((c) =>
      `<div class="out-row closed"><div class="out-name"><div><b>${esc(c.label || c.question)}</b></div></div><div class="out-pct">${c.outcomes.map((o) => `${esc(yesNo(o.name))} ${pct(o.price)}`).join(" · ")}</div><div></div></div>`).join("")}</details>` : ""}`;
  host.onclick = (ev) => {
    const b = ev.target.closest("[data-pick]");
    if (!b) return;
    ticketCtl?.select(b.dataset.pick, Number(b.dataset.o), "buy");
    if (window.matchMedia?.("(max-width: 760px)").matches) openTicketSheet(host.closest("#main") || document);
    else if (innerWidth < 1000) $("#ticket").scrollIntoView({ behavior: "smooth", block: "start" });
  };
}

// 1.27: on a phone the ticket rises as a sheet over the page; a tap on the shade, Escape or a pull down puts it back.
function openTicketSheet(root) {
  const box = root.querySelector("#ticket");
  if (!box || box.classList.contains("sheet-open")) return;
  const shade = document.createElement("div");
  shade.className = "sheet-backdrop";
  document.body.append(shade);
  requestAnimationFrame(() => shade.classList.add("on"));
  box.classList.add("sheet-open");
  box.setAttribute("role", "dialog");
  box.setAttribute("aria-label", "Ставка");
  let doneLayer = null;
  const close = () => {
    if (!box.classList.contains("sheet-open")) return;
    doneLayer?.();
    box.classList.remove("sheet-open");
    box.removeAttribute("role");
    box.removeAttribute("aria-label");
    box.dispatchEvent(new CustomEvent("sheet-closed"));
    shade.remove();
    removeEventListener("keydown", onKey);
    observer.disconnect();
  };
  const onKey = (e) => { if (e.key === "Escape") close(); };
  shade.addEventListener("click", close);
  addEventListener("keydown", onKey);
  // the page went away: take the shade with it
  const observer = new MutationObserver(() => { if (!box.isConnected) close(); });
  observer.observe(document.body, { childList: true, subtree: true });
  // 1.35: three heights — peek, half, full (UI Lab 5, N6); a tap on the grab zone switches half ⇄ full
  detents(box, () => box.dispatchEvent(new CustomEvent("sheet-close")));
  // 1.43: pulled down from anywhere on the form (scrolled to its top) the ticket closes too; the grab strip keeps resizing
  sheetSwipe(box, () => box.dispatchEvent(new CustomEvent("sheet-close")), { skip: (e) => !box.classList.contains("sheet-open") || e.touches[0].clientY - box.getBoundingClientRect().top < 46 });
  box.addEventListener("sheet-close", close, { once: true });
  doneLayer = pushLayer(close);   // 1.45: the phone's back closes the ticket, the page stays
  box.focus?.({ preventScroll: true });
}

// ------------------------------------------------------------------ largest holders
async function holdersTab(host, e, cands) {
  const scope = pageScope(host);
  const $ = (selector, root = host) => root.querySelector(selector);
  const q = route().q;
  const contracts = e.contracts.filter((c) => c.outcomes.length === 2);
  const multi = contracts.length > 1;
  const sel = contracts.find((c) => c.condition === q.get("contract")) || (cands[0]?.contract || contracts[0]);
  if (!sel) {
    host.innerHTML = '<p class="muted pad">Нет рынков.</p>';
    return;
  }
  const side = q.get("side") === "1" ? 1 : 0;
  host.innerHTML = `<section class="card"><div class="filters-row">
      ${multi ? `<label class="field-inline">Исход <select id="h-contract" class="input-sm">${contracts.map((c) =>
        `<option value="${c.condition}" ${c === sel ? "selected" : ""}>${esc(c.label || c.question)}</option>`).join("")}</select></label>` : ""}
      <div class="seg">${sel.outcomes.map((o, i) => `<a href="${withQuery({ side: i ? "1" : null })}" class="${side === i ? "cur" : ""}" data-keep-scroll>${esc(yesNo(o.name))} · ${cents(o.price)}</a>`).join("")}</div></div>
    <div class="tablewrap" id="h-table"><div class="sk-block tall"></div></div></section>`;
  if (multi) $("#h-contract").onchange = (ev) => go(withQuery({ contract: ev.target.value, side: null }));
  try {
    const groups = unwrap(await api("/api/holders?condition=" + sel.condition, undefined, { signal: scope.signal }));
    if (!scope.active()) return;
    const tok = sel.outcomes[side].token;
    const group = groups.find((g) => g.token === tok) || groups.find((g) => g.rows.some((r) => r.outcome_index === side)) || { rows: [] };
    const rows = group.rows;
    if (!rows.length) {
      $("#h-table").innerHTML = '<p class="muted pad">Держателей нет.</p>';
      return;
    }
    $("#h-table").innerHTML = `<table class="table"><thead><tr><th>#</th><th>Трейдер</th><th class="num">Акции</th><th class="num">Ср. цена</th><th class="num">Стоимость</th><th class="num">PnL</th></tr></thead><tbody>
      ${rows.map((r, i) => `<tr><td class="muted">${i + 1}</td><td><a class="trader-cell" href="/traders/${r.wallet}">${avatar(r.wallet, r.image, r.name, 26)}<span>${esc(r.name || short(r.wallet))}</span></a></td>
        <td class="num">${fmtShares(r.shares)}</td><td class="num">${cents(r.avg)}</td><td class="num">${usd(r.value, 0)}</td>
        <td class="num ${(r.pnl || 0) >= 0 ? "up" : "down"}">${r.pnl != null ? signedUsd(r.pnl, 0) : "—"}${r.pnl_pct != null ? ` <small>(${r.pnl_pct.toFixed(1)}%)</small>` : ""}</td></tr>`).join("")}</tbody></table>`;
  } catch (err) {
    if (!scope.active()) return;
    $("#h-table").innerHTML = errorBox(err, false);
  }
}

// ------------------------------------------------------------------ trades
async function tradesTab(host, e) {
  const scope = pageScope(host);
  const $ = (selector, root = host) => root.querySelector(selector);
  const q = route().q;
  const buy = q.get("buy") !== "0", sell = q.get("sell") !== "0";
  const tagsOn = q.get("tags") !== "0";
  const side = buy && !sell ? "BUY" : sell && !buy ? "SELL" : "";
  host.innerHTML = `<section class="card"><div class="filters-row">
      <label class="check"><input type="checkbox" id="f-buy" ${buy ? "checked" : ""}> Покупки</label>
      <label class="check"><input type="checkbox" id="f-sell" ${sell ? "checked" : ""}> Продажи</label>
      <label class="toggle"><input type="checkbox" id="f-tags" ${tagsOn ? "checked" : ""}><span></span> Показать метки</label>
      <label class="toggle"><input type="checkbox" id="f-whale" ${q.get("big") === "1" ? "checked" : ""}><span></span> Только от $1 000</label>
      <span class="muted small">Сделки тейкеров по всем рынкам события, новые сверху. Метка «Крупная сделка» — от $10 000.</span></div>
    <div class="t-groups" id="t-groups" role="group" aria-label="Сделки по исходу"></div>
    <div class="tablewrap" id="t-table"><div class="sk-block tall"></div></div>
    <div class="center"><button class="btn" id="t-more" hidden>Загрузить ещё</button></div></section>`;
  $("#f-buy").onchange = (ev) => go(withQuery({ buy: ev.target.checked ? null : "0", sell: !ev.target.checked && !sell ? null : q.get("sell") }));
  $("#f-sell").onchange = (ev) => go(withQuery({ sell: ev.target.checked ? null : "0", buy: !ev.target.checked && !buy ? null : q.get("buy") }));
  $("#f-tags").onchange = (ev) => go(withQuery({ tags: ev.target.checked ? null : "0" }));
  $("#f-whale").onchange = (ev) => go(withQuery({ big: ev.target.checked ? "1" : null }));
  const big = q.get("big") === "1";
  if (!buy && !sell) {
    $("#t-table").innerHTML = '<p class="muted pad">Выберите хотя бы одну сторону сделки.</p>';
    return;
  }
  let rows = [], cursor = "", loading = false, only = "";
  // 1.44 (Р5): the loaded trades by outcome — count and money of each; a tap shows one outcome only
  const paint = () => {
    const base = big ? rows.filter((r) => (r.size || 0) * (r.price || 0) >= 1000) : rows;
    const groups = new Map();
    for (const r of base) {
      const k = yesNo(r.outcome || "—"), g = groups.get(k) || { n: 0, usd: 0 };
      g.n++; g.usd += (r.size || 0) * (r.price || 0);
      groups.set(k, g);
    }
    if (only && !groups.has(only)) only = "";
    $("#t-groups").innerHTML = groups.size > 1 ? [["", { n: base.length, usd: base.reduce((s, r) => s + (r.size || 0) * (r.price || 0), 0) }], ...[...groups].sort((a, b) => b[1].usd - a[1].usd)]
      .map(([k, g]) => `<button type="button" class="${only === k ? "cur" : ""}" data-only="${esc(k)}" aria-pressed="${only === k}"><b>${k ? esc(k) : "Все"}</b> ${g.n} · ${usd(g.usd, 0)}</button>`).join("") : "";
    const shown = only ? base.filter((r) => yesNo(r.outcome || "—") === only) : base;
    $("#t-table").innerHTML = shown.length ? tradesTable(shown, { withTrader: true, showTags: tagsOn }) : `<p class="muted pad">${big ? "Крупных сделок среди загруженных нет — нажмите «Загрузить ещё»." : "Сделок нет."}</p>`;
  };
  $("#t-groups").onclick = (ev) => { const b = ev.target.closest("[data-only]"); if (!b) return; only = b.dataset.only; paint(); };
  async function load() {
    if (loading || !scope.active()) return;
    loading = true;
    const more = $("#t-more");
    more.disabled = true;
    try {
      const res = unwrap(await api(`/api/event-trades?event_id=${e.id}&side=${side}&cursor=${encodeURIComponent(cursor)}`));
      if (!scope.active()) return;
      rows = rows.concat(res.rows);
      cursor = res.next || "";
      $("#t-more").hidden = !cursor;
      paint();
    } catch (err) {
      if (scope.active()) $("#t-table").innerHTML = errorBox(err, false);
    } finally {
      loading = false;
      more.disabled = false;
    }
  }
  $("#t-more").onclick = load;
  load();
}

// ------------------------------------------------------------------ live news
async function newsBox(box, e) {
  const scope = pageScope(box);
  box.innerHTML = `<h2>${icon("news", 16)} Новости <span class="live-dot" aria-hidden="true"></span></h2><div class="news-list">${'<div class="sk-line"></div>'.repeat(4)}</div>`;
  try {
    const d = unwrap(await api("/api/news?title=" + encodeURIComponent(e.title), undefined, { signal: scope.signal }));
    if (!scope.active()) return;
    const items = d.items || [];
    // 1.30: a week of news as dots on one line (hover a dot), then the list as a timeline
    const now = Date.now() / 1000, week = items.filter((n) => n.at && now - n.at < 7 * 86400);
    const strip = week.length > 1 ? `<div class="news-strip" aria-label="Новости за неделю">${week.map((n) => `<a href="${esc(n.link)}" target="_blank" rel="noopener noreferrer" aria-label="${esc(n.title)}, ${ago(n.at)}" style="left:${(100 - ((now - n.at) / (7 * 86400)) * 100).toFixed(1)}%" data-tip="${esc(n.title)} · ${ago(n.at)}"></a>`).join("")}<span>7 дней назад</span><span>сейчас</span></div>` : "";
    $(".news-list", box).classList.add("news-tl");
    $(".news-list", box).innerHTML = items.length ? strip + items.slice(0, 12).map((n) => `<a class="news-item" href="${esc(n.link)}" target="_blank" rel="noopener noreferrer">
      <small class="nt-when">${n.at ? ago(n.at) : ""}</small><b>${esc(n.title)}</b><small>${esc(n.source)} · ${n.provider === "bing" ? "Bing" : "Google"}</small></a>`).join("")
      : '<p class="muted small">Свежих новостей по событию не найдено.</p>';
  } catch (err) {
    if (!scope.active()) return;
    $(".news-list", box).innerHTML = `<p class="muted small">Новости недоступны: ${esc(err.message)}</p>`;
  }
}

// ------------------------------------------------------------------ order ticket
const EXPIRY = [["", "Без срока"], ["3600", "1 час"], ["21600", "6 часов"], ["86400", "24 часа"], ["604800", "7 дней"], ["eod", "До конца дня"]];

function ticket(main, e, cands) {
  const scope = pageScope(main);
  const box = $("#ticket", main);
  const q = route().q;
  const contracts = e.contracts.filter((c) => c.outcomes.length === 2 || c.outcomes.length > 0);
  const first = contracts.find((c) => c.condition === q.get("contract")) || cands[0]?.contract || contracts[0];
  const st = { c: first, o: Number(q.get("outcome")) === 1 ? 1 : 0, side: "buy", type: "market", amount: "", shares: "", price: "", expiry: "", info: null,
    bookOpen: false, book: null };
  if (!first) {
    box.innerHTML = '<p class="muted">Нет доступных рынков.</p>';
    return;
  }
  st.price = (first.outcomes[st.o]?.price ?? 0.5).toFixed(2);
  let quoteTimer = 0, quoteSeq = 0, quoteAbort = null, submitting = false, bookTimer = 0;
  scope.onDispose(() => { clearTimeout(quoteTimer); clearTimeout(bookTimer); quoteAbort?.abort(); quoteSeq++; });
  const multi = contracts.filter((c) => !c.closed).length > 1;

  function draw() {
    if (!scope.active()) return;
    const c = st.c;
    const live = !c.closed && c.accepting;
    const out = c.outcomes;
    const label = multi ? c.label || c.question : e.title;
    box.innerHTML = `<div class="tk-head">${thumb(multi ? c.image || e.image : e.image, 36)}<div class="tk-title">
        ${multi ? `<select id="tk-contract" class="tk-select" aria-label="Исход" data-combo>${contracts.filter((x) => !x.closed).map((x) => `<option value="${x.condition}" ${x === c ? "selected" : ""}>${esc(x.label || x.question)}</option>`).join("")}</select>` : `<b>${esc(label)}</b>`}</div></div>
      <div class="tk-row"><div class="tk-sides" role="tablist">${["buy", "sell"].map((s) => `<button role="tab" aria-selected="${st.side === s}" class="${st.side === s ? "cur" : ""}" data-side="${s}">${s === "buy" ? "Купить" : "Продать"}</button>`).join("")}</div>
        <div class="seg tk-typeseg" role="group" aria-label="Тип заявки">${[["market", "Рыночная", "Сразу, по лучшей цене"], ["limit", "Лимитная", "Ждёт вашей цены"]].map(([k, l, t]) => `<button type="button" data-type="${k}" class="${st.type === k ? "cur" : ""}" title="${t}">${l}</button>`).join("")}</div></div>
      <div class="tk-outs">${out.slice(0, 2).map((o, i) => `<button class="tk-out ${i ? "no" : "yes"} ${st.o === i ? "cur" : ""}" data-o="${i}">${esc(yesNo(o.name))} <b data-c="${o.token}">${rollHtml(cents(o.price))}</b></button>`).join("")}</div>
      ${!live ? '<p class="tk-closed">Рынок закрыт для торговли.</p>' : st.type === "limit" ? limitFields() : st.side === "buy" ? buyFields() : sellFields()}
      <div class="tk-summary" id="tk-sum"></div>
      ${state.user ? `<button class="btn btn-primary btn-block tk-go" id="tk-go" ${live ? "" : "disabled"}>${st.side === "buy" ? "Купить" : "Продать"} ${esc(yesNo(out[st.o]?.name || ""))}</button>`
        : `<button class="btn btn-primary btn-block" data-login>Войдите, чтобы торговать</button>`}
      ${state.user ? `<button type="button" class="link-btn tk-alert" id="tk-alert">${icon("bell", 13)} Оповестить о цене</button>` : ""}
      ${live && out[st.o]?.token ? `<details class="tk-book" ${st.bookOpen ? "open" : ""}><summary>${icon("chart", 14)} Стакан «${esc(yesNo(out[st.o]?.name || ""))}» <small>глубина и уровни цены</small></summary>
        <div class="tkb-body" id="tk-book">${st.book && st.book.token === out[st.o].token ? bookHtml(st.book, st.type === "limit" ? Number(st.price) : null) : '<div class="sk-block"></div>'}</div></details>` : ""}
      <p class="tk-note">${icon("info", 13)} Виртуальная торговля по живому стакану Polymarket. ${c.fee_rate ? `Комиссия тейкера по формуле Polymarket (ставка ${(c.fee_rate * 100).toFixed(2)}%).` : "На этом рынке нет комиссии."}</p>`;
    bind();
    if (submitting && $("#tk-go", box)) $("#tk-go", box).disabled = true;
    requestQuote();
  }

  const buyFields = () => `<label class="tk-label">Сумма</label>
    <div class="tk-amount tk-amount-pm"><button type="button" class="tk-pm" data-amt="-1" data-repeat aria-label="Меньше на $1 (удерживайте — быстрее)">−</button><span>$</span><input id="tk-amount" type="number" inputmode="decimal" min="1" step="0.01" placeholder="0" value="${esc(st.amount)}"><button type="button" class="tk-pm" data-amt="1" data-repeat aria-label="Больше на $1 (удерживайте — быстрее)">+</button></div>
    <div class="chips tk-quick">${[10, 50, 100].map((v) => `<button class="chip" data-add="${v}">+$${v}</button>`).join("")}<button class="chip" data-max>Макс.</button></div>
    ${state.account?.cash > 1 ? `<div class="tk-share"><input type="range" id="tk-share" min="0" max="100" step="1" value="${Math.min(100, Math.round(((Number(st.amount) || 0) / state.account.cash) * 100))}" aria-label="Доля свободных денег"><small id="tk-share-v">${Math.min(100, Math.round(((Number(st.amount) || 0) / state.account.cash) * 100))}% свободных денег</small></div>` : ""}`;
  const sellFields = () => `<label class="tk-label">Акции</label>
    <div class="tk-amount"><input id="tk-shares" type="number" inputmode="decimal" min="0" step="0.01" placeholder="0" value="${esc(st.shares)}"></div>
    <div class="chips tk-quick">${[25, 50, 75].map((v) => `<button class="chip" data-part="${v}">${v}%</button>`).join("")}<button class="chip" data-part="100">Макс.</button></div>`;
  const limitFields = () => `<label class="tk-label">Лимитная цена</label>
    <div class="tk-step"><button data-step="-1" data-repeat aria-label="Уменьшить цену">−</button><span>$</span><input id="tk-price" type="number" min="0.001" max="0.999" step="0.01" value="${esc(st.price)}" aria-label="Цена в долларах"><button data-step="1" data-repeat aria-label="Увеличить цену">+</button></div>
    <input type="range" id="tk-pslide" min="1" max="99" step="1" value="${Math.round((Number(st.price) || 0.5) * 100)}" aria-label="Лимитная цена"><small class="tk-fill" id="tk-fill"></small>
    <label class="tk-label">Акции</label>
    <div class="tk-amount"><input id="tk-shares" type="number" inputmode="decimal" min="0" step="0.01" placeholder="0" value="${esc(st.shares)}"></div>
    ${st.side === "sell" ? `<div class="chips tk-quick">${[25, 50, 75].map((v) => `<button class="chip" data-part="${v}">${v}%</button>`).join("")}<button class="chip" data-part="100">Макс.</button></div>` : ""}
    <label class="tk-label">Срок действия</label><select id="tk-exp" class="input-sm tk-exp">${EXPIRY.map(([v, l]) => `<option value="${v}" ${st.expiry === v ? "selected" : ""}>${l}</option>`).join("")}</select>`;

  function bind() {
    $("#tk-contract", box)?.addEventListener("change", (ev) => select(ev.target.value, st.o));
    $$("[data-side]", box).forEach((b) => (b.onclick = () => {
      st.side = b.dataset.side;
      st.shares = "";
      draw();
    }));
    $$("[data-type]", box).forEach((b) => (b.onclick = () => { st.type = b.dataset.type; draw(); }));
    const shareR = $("#tk-share", box), pslide = $("#tk-pslide", box);
    if (shareR) shareR.oninput = () => {
      st.amount = String(Math.floor(((state.account?.cash || 0) * Number(shareR.value)) / 100 * 100) / 100);
      $("#tk-amount", box).value = st.amount;
      $("#tk-share-v", box).textContent = shareR.value + "% свободных денег";
      requestQuote();
    };
    // 1.30: where a limit price stands against the book: at or above the ask it fills at once
    const fillHint = () => {
      const f = $("#tk-fill", box);
      if (!f) return;
      const ask = st.o === 0 ? st.c.best_ask : st.c.best_bid != null ? 1 - st.c.best_bid : null;
      const p = Number(st.price) || 0;
      f.textContent = ask == null || st.side !== "buy" ? "" : p >= ask - 1e-9 ? `исполнится сразу: лучшая цена продажи ${cents(ask)}` : `встанет в стакан и подождёт: сейчас продают по ${cents(ask)}`;
      f.className = "tk-fill " + (st.side === "buy" && ask != null && p >= ask - 1e-9 ? "up" : "muted");
    };
    if (pslide) pslide.oninput = () => {
      st.price = (Number(pslide.value) / 100).toFixed(2);
      $("#tk-price", box).value = st.price;
      fillHint();
      requestQuote();
    };
    fillHint();
    $$(".tk-out", box).forEach((b) => (b.onclick = () => {
      st.o = Number(b.dataset.o);
      st.price = (st.c.outcomes[st.o]?.price ?? 0.5).toFixed(2);
      draw();
    }));
    const amount = $("#tk-amount", box), sh = $("#tk-shares", box), price = $("#tk-price", box), exp = $("#tk-exp", box);
    if (amount) amount.oninput = () => { st.amount = amount.value; requestQuote(); armGo(); };
    $$("[data-amt]", box).forEach((b) => (b.onclick = () => {
      const step = Number(b.dataset.amt) * Number(b.dataset.mult || 1);
      st.amount = String(Math.max(0, Math.round(((Number(st.amount) || 0) + step) * 100) / 100));
      amount.value = st.amount;
      requestQuote();
      armGo();
    }));
    if (sh) sh.oninput = () => { st.shares = sh.value; requestQuote(); };
    if (price) price.oninput = () => { st.price = price.value; if ($("#tk-pslide", box)) $("#tk-pslide", box).value = Math.round(Number(price.value) * 100); fillHint(); requestQuote(); };
    if (exp) exp.onchange = () => { st.expiry = exp.value; };
    $$("[data-add]", box).forEach((b) => (b.onclick = () => {
      st.amount = String(Math.round(((Number(st.amount) || 0) + Number(b.dataset.add)) * 100) / 100);
      amount.value = st.amount;
      requestQuote();
    }));
    $("[data-max]", box)?.addEventListener("click", () => {
      st.amount = String(Math.floor((state.account?.cash || 0) * 100) / 100);
      amount.value = st.amount;
      requestQuote();
    });
    $$("[data-part]", box).forEach((b) => (b.onclick = () => {
      const have = st.info?.available_shares || 0;
      st.shares = String(Math.floor((have * Number(b.dataset.part)) / 100 * 100) / 100);
      sh.value = st.shares;
      requestQuote();
    }));
    $$("[data-step]", box).forEach((b) => (b.onclick = () => {
      const tick = st.c.tick || 0.01;
      const v = Math.min(1 - tick, Math.max(tick, (Number(st.price) || 0) + Number(b.dataset.step) * tick));
      st.price = v.toFixed(tick < 0.01 ? 3 : 2);
      price.value = st.price;
      if ($("#tk-pslide", box)) $("#tk-pslide", box).value = Math.round(v * 100);
      fillHint();
      requestQuote();
    }));
    $("#tk-go", box)?.addEventListener("click", submit);
    armGo(true);
    $("#tk-alert", box)?.addEventListener("click", () => alertDialog());
    // 1.36 (UI Lab 6, D2): the book under the ticket; a tap on a level makes it the limit price
    const det = $(".tk-book", box);
    if (det) {
      det.ontoggle = () => { st.bookOpen = det.open; clearTimeout(bookTimer); if (det.open) loadBook(); };
      det.onclick = (ev) => {
        const lv = ev.target.closest("[data-book-price]");
        if (!lv) return;
        const tick = st.c.tick || 0.01;
        st.type = "limit";
        st.price = Number(lv.dataset.bookPrice).toFixed(tick < 0.01 ? 3 : 2);
        if (!(Number(st.shares) > 0) && Number(st.amount) > 0) st.shares = String(Math.floor((Number(st.amount) / Number(st.price)) * 100) / 100);
        draw();
      };
      if (det.open) loadBook();
    }
  }

  async function loadBook() {
    clearTimeout(bookTimer);
    const tok = st.c.outcomes[st.o]?.token, det = $(".tk-book", box);
    if (!tok || !det?.open || !scope.active()) return;
    if (document.visibilityState === "visible") {
      try {
        const bk = await api("/api/book?token=" + encodeURIComponent(tok), undefined, { background: true, signal: scope.signal });
        if (!scope.active() || st.c.outcomes[st.o]?.token !== tok) return;
        st.book = bk;
        const body = $("#tk-book", box);
        if (body) body.innerHTML = bookHtml(bk, st.type === "limit" ? Number(st.price) : null);
      } catch (err) {
        if (err.name === "AbortError") return;
        const body = $("#tk-book", box);
        if (body && !st.book) body.innerHTML = `<p class="muted small">Стакан не загрузился: ${esc(err.message)}</p>`;
      }
    }
    bookTimer = setTimeout(loadBook, 4000);
  }


  // 1.35: on a touch screen a purchase is a slide to the end (UI Lab 5, C2); 1.37 (UI Lab 7, H1): from $100 —
  // hold the button to read what will happen and pull the finger up to confirm. Selling every share works the same.
  let bigGo = null;
  function armGo(force = false) {
    const goBtn = $("#tk-go", box);
    if (!goBtn) return;
    const buy = st.side === "buy" && st.type === "market";
    const big = buy ? Number(st.amount) >= 100 : st.side === "sell" && st.type === "market";
    if (!force && big === bigGo) return;
    bigGo = big;
    goBtn._holdUp?.();
    unslide(goBtn);
    if (big) holdUpConfirm(goBtn, {
      when: () => (st.side === "buy" ? Number(st.amount) >= 100 : (Number(st.shares) || 0) >= (st.info?.available_shares || Infinity) - 1e-6),
      summary: () => {
        const r = st.info || {};
        return st.side === "buy"
          ? `<b>${esc(goBtn.textContent.replace(/удерживайте.*$/, "").trim())} · ${usd(Number(st.amount))}</b><dl class="hu-kv"><dt>Акций</dt><dd>${r.to_win ? fmtShares(r.to_win) : "—"}</dd><dt>Ср. цена</dt><dd>${r.avg != null ? cents(r.avg) : "—"}</dd><dt>Комиссия</dt><dd>${usd(r.fees || 0)}</dd><dt>При выигрыше</dt><dd class="up">${r.to_win ? usd(r.to_win) : "—"}</dd></dl>`
          : `<b>Продать все акции</b><dl class="hu-kv"><dt>Акций</dt><dd>${fmtShares(Number(st.shares) || 0)}</dd><dt>Ср. цена</dt><dd>${r.avg != null ? cents(r.avg) : "—"}</dd><dt>Вы получите</dt><dd class="up">${r.receive != null ? usd(r.receive) : "—"}</dd></dl>`;
      },
    });
    else if (buy) slideConfirm(goBtn, `Протяните: ${goBtn.textContent.trim().toLowerCase()}`);
  }

  function body() {
    const tok = st.c.outcomes[st.o]?.token;
    const b = { condition: st.c.condition, token: tok, side: st.side, type: st.type };
    if (st.type === "market" && st.side === "buy") b.amount = Number(st.amount);
    else b.shares = Number(st.shares);
    if (st.type === "limit") {
      b.price = Number(st.price);
      if (st.expiry === "eod") {
        const d = new Date();
        d.setHours(23, 59, 59, 0);
        b.expires = Math.floor(d.getTime() / 1000);
      } else if (st.expiry) b.expires = Math.floor(Date.now() / 1000) + Number(st.expiry);
    }
    return b;
  }

  function requestQuote() {
    if (!scope.active()) return;
    clearTimeout(quoteTimer);
    quoteAbort?.abort();
    const seq = ++quoteSeq;
    const sum = $("#tk-sum", box);
    if (!sum) return;
    const b = body();
    const avg = (st.c.outcomes[st.o]?.price ?? null);
    if (!state.user) {
      sum.innerHTML = summaryHtml(null, b, avg);
      return;
    }
    quoteTimer = setTimeout(async () => {
      if (!scope.active()) return;
      quoteAbort = new AbortController();
      try {
        const qb = { ...b };
        if (!(qb.amount > 0) && st.type === "market" && st.side === "buy") qb.amount = 1;
        if (!(qb.shares > 0) && !(st.type === "market" && st.side === "buy")) qb.shares = 1;
        if (st.type === "limit" && !(qb.price > 0 && qb.price < 1)) return;
        const res = await api("/api/quote", qb, { signal: quoteAbort.signal });
        if (seq !== quoteSeq || !scope.active()) return;
        st.info = res;
        sum.innerHTML = summaryHtml(res, b, avg);
      } catch (err) {
        if (seq === quoteSeq && scope.active() && err.name !== "AbortError") sum.innerHTML = `<p class="form-error">${esc(err.message)}</p>`;
      }
    }, 300);
  }

  function summaryHtml(res, b, fallback) {
    const empty = st.type === "market" && st.side === "buy" ? !(b.amount > 0) : !(b.shares > 0);
    const rows = [];
    if (res && state.user) {
      rows.push(st.side === "buy" ? ["Доступно", usd(res.balance)] : ["Ваши акции", fmtShares(res.available_shares)]);
    }
    if (!empty && res) {
      if (st.side === "buy") {
        rows.push(["Ср. цена", res.avg != null ? cents(res.avg) : st.type === "limit" ? cents(b.price) : "—"]);
        if (res.fees && st.type === "limit") rows.push(["Комиссия", usd(res.fees)]);
        if (st.type === "limit") rows.push(["Итого", usd(res.cost)]);
        if (res.resting) rows.push(["В стакан", fmtShares(res.resting) + " акц."]);
      } else {
        rows.push(["Ср. цена", res.avg != null ? cents(res.avg) : st.type === "limit" ? cents(b.price) : "—"]);
        if (res.fees) rows.push(["Комиссия", usd(res.fees)]);
        if (res.resting) rows.push(["В стакан", fmtShares(res.resting) + " акц."]);
        rows.push(["Вы получите", `<b class="up">${usd(res.receive)}</b>`]);
      }
    } else if (!empty && !state.user) {
      rows.push(["Цена", cents(fallback)]);
    }
    if (res && !empty && st.type === "market" && st.side === "buy" && res.cost != null && b.amount - res.cost > 0.01)
      rows.push(["", `<small class="muted">Ликвидности хватает на ${usd(res.cost)}</small>`]);
    return payStrip(res, b, fallback, empty) + liqLine() + calibLine() + rows.map(([k, v]) => `<div><span>${k}</span><span>${v}</span></div>`).join("");
  }

  // 1.26: what the bet returns when it wins, at a glance: the amount entered (or $10 before one is) → payout, ×multiple
  // 1.30: liquidity said plainly: the spread and how much is waiting in the market
  function liqLine() {
    const c = st.c;
    const spread = c.best_bid != null && c.best_ask != null ? c.best_ask - c.best_bid : null;
    if (spread == null && !e.liquidity) return "";
    const ok = spread != null && spread <= 0.02;
    return `<p class="tk-liq"><span class="dot ${ok ? "live" : "wait"}"></span>${spread != null ? (spread < 0.01 ? "Спред меньше 1¢" : `Спред ${Math.round(spread * 100)}¢`) : ""}${spread != null && e.liquidity ? " · " : ""}${e.liquidity ? `в стакане ~${compact(e.liquidity)}` : ""}${ok ? " — войти можно без заметного сдвига цены" : spread != null ? " — крупная сумма сдвинет цену" : ""}</p>`;
  }

  // 1.36 (UI Lab 6, T4): how often outcomes at this price came true among the stored bets of the players
  function calibLine() {
    const p = st.c.outcomes[st.o]?.price, bins = e.calibration?.bins;
    if (p == null || !bins?.length || st.side !== "buy") return "";
    const bin = bins.find((x) => p >= x.lo - 1e-9 && p < x.hi + (x.hi >= 1 ? 1e-9 : 0));
    if (!bin) return "";
    const diff = Math.round((bin.won - (bin.lo + bin.hi) / 2) * 100);
    const say = Math.abs(diff) < 4 ? "цена честная" : diff > 0 ? `сбываются чаще цены на ~${diff} п. п.` : `сбываются реже цены на ~${-diff} п. п.`;
    return `<p class="tk-cal"><span class="tk-cal-bar" aria-hidden="true"><i style="left:${(bin.lo + bin.hi) * 50}%"></i><b style="left:${bin.won * 100}%"></b></span>
      Исходы по ${Math.round(bin.lo * 100)}–${Math.round(bin.hi * 100)}¢ сбывались в <b>${Math.round(bin.won * 100)}%</b> случаев — ${say}
      ${hint(`По ${bin.n.toLocaleString("ru-RU")} решённым ставкам игроков, которых изучает автопилот: доля выигравших среди купленных по такой цене. Ставки, проданные до итога, не учитываются. Это история, а не обещание.`)}</p>`;
  }

  function payStrip(res, b, fallback, empty) {
    if (st.side !== "buy") return "";
    const stake = !empty ? (res?.cost > 0 ? res.cost : b.amount) : 10;
    const win = !empty && res?.to_win > 0 ? res.to_win : fallback > 0 && fallback < 1 ? stake / fallback : null;
    if (!(stake > 0) || !(win > 0)) return "";
    const x = win / stake;
    // 1.35: shares, fee and payout side by side under the amount (UI Lab 5, C1)
    return `<div class="tk-pay3"><span>Акций<b>${fmtShares(win)}</b></span><span>Комиссия<b>${!empty && res ? usd(res.fees || 0) : "—"}</b></span>
      <span>При выигрыше<b class="up">${usd(win)}</b><em class="x ${x >= 1.5 ? "" : "low"}" title="${x >= 1.5 ? "Выигрыш от ×1,5 — такие ставки копирует автопилот" : "Меньше ×1,5: автопилот такие ставки не копирует"}">×${x.toLocaleString("ru-RU", { maximumFractionDigits: 2 })}</em></span></div>
      ${empty ? '<p class="muted small tk-eg">Пример для $10 — введите свою сумму</p>' : ""}`;
  }

  // 1.30: a price alert as one sentence; it is kept as a saved search with notifications on
  function alertDialog() {
    const out = st.c.outcomes[st.o] || {};
    const now = Math.round((out.price ?? 0.5) * 100);
    const d = modal("Оповестить о цене", `<form class="alert-b" id="al-form"><p class="alert-sentence">Сообщи, когда <b>«${esc(yesNo(out.name || ""))}»</b> в «${esc(st.c.label || e.title)}» станет
        <select name="dir" aria-label="Выше или ниже"><option value="up">дороже</option><option value="down">дешевле</option></select>
        <input name="cents" type="number" min="1" max="99" value="${Math.min(99, now + 10)}" aria-label="Цена в центах">¢</p>
      <p class="muted small">Сейчас ${now}¢. Уведомление придёт в колокольчик, когда рынок подойдёт под условие.</p>
      <div class="modal-actions"><button type="button" class="btn" data-close>Отмена</button><button class="btn btn-primary">${icon("bell", 14)} Создать</button></div></form>`);
    $("#al-form", d).onsubmit = async (ev) => {
      ev.preventDefault();
      const f = ev.target, c = Math.max(1, Math.min(99, Number(f.cents.value) || now));
      const q = `${e.title} цена ${f.dir.value === "up" ? "от" : "до"} ${c}¢`;
      try {
        await api("/api/search/saved", { name: `${f.dir.value === "up" ? "Дороже" : "Дешевле"} ${c}¢ · ${e.title}`.slice(0, 80), query: q, kind: "events", notify: true });
        d.close();
        toast("Оповещение создано", "good");
      } catch (err) { toast(err.message, "bad"); }
    };
  }

  async function submit() {
    if (submitting || !scope.active()) return;
    submitting = true;
    const b = body();
    const btn = $("#tk-go", box);
    btn.disabled = true;
    btn.classList.add("is-loading");
    try {
      const o = await api("/api/order", b);
      const filled = o.filled ? `${fmtShares(o.filled)} акц. по ${cents(o.avg)}` : "";
      toast(o.status === "filled" ? `Исполнено: ${filled}` : o.status === "open" ? `Заявка размещена${o.filled ? ", частично исполнена: " + filled : ""}` : "Заявка: " + o.status, "good");
      st.amount = "";
      st.shares = "";
      btn.classList.remove("is-loading");
      btn.classList.add("is-done");
      btn.innerHTML = `${icon("check", 16)} Готово`;
      await loadSession();
      header();
      await new Promise((r) => setTimeout(r, 900));
      submitting = false;
      if (scope.active()) draw();
    } catch (err) {
      submitting = false;
      toast(err.message, "bad");
      btn.disabled = false;
      btn.classList.remove("is-loading");
      btn.textContent = st.side === "buy" ? "Купить" : "Продать";
    }
  }

  function select(cond, o, side) {
    if (submitting || !scope.active()) return;
    const c = e.contracts.find((x) => x.condition === cond);
    if (!c) return;
    st.c = c;
    st.o = o;
    if (side) st.side = side;
    st.price = (c.outcomes[o]?.price ?? 0.5).toFixed(2);
    st.info = null;
    history.replaceState({}, "", withQuery({ contract: cond, outcome: o || null }));
    draw();
  }
  ticketCtl = { select };
  draw();
}
