// Событие (EventScreen.kt / EventMine.kt / RoundScreen): график по виду события, исходы с «Да»/«Нет», моё в событии
// со всех счетов, правила, держатели, последние сделки. Раунд «вверх или вниз» — цель, цена и кнопки.
import { api } from "../lib/api.js";
import { esc, usd, signedUsd, cents, chance, compact, shares, nameOf, ago, signClass } from "../lib/fmt.js";
import { pic, sk, seg, errorRow, on, tell, haptic, staleNote, hint } from "../lib/ui.js";
import { icon } from "../lib/icons.js";
import { remember, leaders, outcomeName, yesPrice, probChart, openTicket, deadline } from "../lib/market.js";
import { state } from "../lib/state.js";
import { BASE } from "../main.js";

const WINDOWS = [["1h", "1Ч"], ["6h", "6Ч"], ["1d", "1Д"], ["1w", "1Н"], ["1m", "1М"], ["max", "ВСЕ"]];
const PALETTE = ["#7048E0", "#C2307A", "#0E7C93", "#A17517"];
const yn = (name) => name === "Yes" ? "Да" : name === "No" ? "Нет" : name;

export default async function event(ctx) {
  const slug = ctx.arg;
  const { el } = ctx;
  el.innerHTML = `${sk(90)}${sk(260)}${sk(200)}`;
  const r = await api(`/api/event?slug=${encodeURIComponent(slug)}`, undefined, { signal: ctx.signal });
  const ev = r?.data;
  if (!ctx.active()) return;
  if (!ev) { el.innerHTML = `<div class="tile empty"><b>Событие не найдено</b><a class="key" href="${BASE}/markets">К рынкам</a></div>`; return; }
  remember(ev);
  ctx.title(ev.title);
  const kind = ev.view?.kind || (ev.contracts.length > 1 ? "multi" : "single");
  if (kind === "round") return round(ctx, ev);
  let win = ctx.query.get("w") || "1w", showAll = false, watched = false;
  const open = ev.contracts.filter((c) => !c.closed);
  const sorted = (open.length ? open : ev.contracts).slice().sort((a, b) => (yesPrice(b) ?? -1) - (yesPrice(a) ?? -1));
  const closed = ev.contracts.filter((c) => c.closed);
  const dl = deadline(ev.end);
  const teams = ev.teams || [];

  el.innerHTML = `<div class="ev-head">${pic(ev.image, ev.title, "lg")}<div class="grow"><h1>${esc(ev.title)}</h1>
      <div class="row tiny muted" style="margin-top:6px;flex-wrap:wrap;gap:6px">${ev.live ? `<span class="pill red">● идёт</span>` : ""}${ev.closed ? `<span class="pill">Закрыто</span>` : ""}
        <span>${compact(ev.volume)} объём</span>${dl && !ev.closed ? `<span>· ${esc(dl)}</span>` : ""}</div></div>
      <button type="button" class="key white small" data-watch aria-label="В избранное">${icon("star", 18)}</button></div>
    ${r.stale && r.fetched ? staleNote(r.fetched) : ""}
    ${kind === "match" && teams.length >= 2 ? `<div class="tile score"><div>${pic(teams[0].logo || teams[0].image, teams[0].name, "")}<div class="small" style="margin-top:4px">${esc(teams[0].name)}</div></div>
      <b>${esc(ev.score || "vs")}</b><div>${pic(teams[1].logo || teams[1].image, teams[1].name, "")}<div class="small" style="margin-top:4px">${esc(teams[1].name)}</div></div></div>` : ""}
    ${kind !== "none" ? `<div class="tile"><div data-legend class="legend" style="margin-bottom:8px"></div><div class="chart-box" data-chart>${sk(220)}</div>
      <div data-win style="margin-top:10px">${seg(WINDOWS, win)}</div></div>` : ""}
    <div data-mine></div>
    <div class="tile" data-outs></div>
    ${ev.rules ? `<div class="tile"><b>Правила</b><div class="rules clamp-rules" data-rules style="margin-top:8px;max-height:7.5em;overflow:hidden">${esc(ev.rules)}</div>
      <button type="button" class="link small" data-more-rules style="margin-top:6px">Показать полностью</button>${ev.resolution ? `<div class="tiny muted" style="margin-top:8px">Источник: ${esc(ev.resolution)}</div>` : ""}</div>` : ""}
    <section class="shelf" data-analytics><div class="section"><h2>Аналитика</h2></div><div class="tile stack">
      <div class="grid3">${[["Объём за 24 ч", compact(ev.volume24h)], ["Ликвидность", compact(ev.liquidity)], ["Открытый интерес", compact(ev.oi)]].map(([k, v]) => `<div class="fig"><small>${k}</small><b>${v}</b></div>`).join("")}</div>
      <div data-flow>${sk(110)}</div></div></section>
    <section class="shelf" data-venues hidden><div class="section"><h2>На других площадках</h2>${hint("Тот же вопрос на Kalshi (и у букмекеров, если подключён ключ). Сопоставление по словам: прежде чем верить расхождению, сверьте правила обеих площадок.")}</div><div class="tile" data-venue-rows></div></section>
    <section class="shelf"><div class="section"><h2>Новости</h2></div><div class="tile" data-news>${sk(120)}</div></section>
    <section class="shelf"><div class="section"><h2>Крупные держатели</h2></div><div class="tile" data-holders>${sk(120)}</div></section>
    <section class="shelf"><div class="section"><h2>Последние сделки</h2></div><div class="tile" data-trades>${sk(160)}</div></section>
    ${(ev.tags || []).length ? `<div class="chips">${ev.tags.slice(0, 8).map((t) => `<a class="chip" href="${BASE}/tags/${esc(t.slug)}?l=${encodeURIComponent(t.label)}">${esc(t.label)}</a>`).join("")}</div>` : ""}`;
  const $ = (q) => el.querySelector(q);

  // исходы: у одного вопроса — две кнопки на всю ширину, у нескольких — строки с ценой и «Да»/«Нет»
  function drawOutcomes() {
    const host = $("[data-outs]");
    if (ev.contracts.length === 1) {
      const c = ev.contracts[0];
      host.innerHTML = `<div class="row" style="margin-bottom:10px"><span class="big">${chance(yesPrice(c))}</span><span class="muted small">шанс «${esc(yn(c.outcomes?.[0]?.name || "Yes"))}»</span></div>
        ${c.closed ? `<span class="pill">Рынок закрыт</span>` : `<div class="yn">${c.outcomes.slice(0, 2).map((o, i) => `<button type="button" class="${i ? "no" : "yes"}" data-t="${esc(c.condition)}" data-o="${i}" style="min-height:52px;font-size:16px">${esc(yn(o.name))} <small>${cents(o.price)}</small></button>`).join("")}</div>`}`;
      return;
    }
    const rows = showAll ? sorted : sorted.slice(0, 8);
    host.innerHTML = `<div class="list">${rows.map((c) => {
      const named = c.outcomes?.length === 2 && !/^(yes|no)$/i.test(c.outcomes[0].name);
      return `<div class="oc-row">${c.image && c.image !== ev.image ? pic(c.image, outcomeName(c), "sm") : ""}<span class="name"><b>${esc(outcomeName(c))}</b>
        ${Number.isFinite(+c.volume) ? `<small class="tiny muted">${compact(c.volume)}</small>` : ""}</span><span class="pct">${chance(yesPrice(c))}</span>
        ${c.closed ? `<span class="pill">закрыт</span>` : `<button type="button" class="yes" data-t="${esc(c.condition)}" data-o="0">${named ? esc(c.outcomes[0].name).slice(0, 8) : "Да"}</button>
        <button type="button" class="no" data-t="${esc(c.condition)}" data-o="1">${named ? esc(c.outcomes[1].name).slice(0, 8) : "Нет"}</button>`}</div>`;
    }).join("")}</div>
    ${sorted.length > 8 ? `<button type="button" class="link small" data-all style="margin-top:8px">${showAll ? "Свернуть" : `Ещё ${sorted.length - 8}`}</button>` : ""}
    ${closed.length && open.length ? `<div class="tiny muted" style="margin-top:8px">Решено вопросов: ${closed.length}</div>` : ""}`;
  }
  drawOutcomes();
  on(el, "click", "[data-t]", (e, b) => {
    if (!state.user) return ctx.go("/");
    const c = ev.contracts.find((x) => x.condition === b.dataset.t);
    if (c) openTicket({ event: ev, contract: c, outcome: +b.dataset.o, onDone: mine });
  });
  on(el, "click", "[data-all]", () => { showAll = !showAll; drawOutcomes(); });
  on(el, "click", "[data-more-rules]", (e, b) => { const x = $("[data-rules]"); const open = x.style.maxHeight === "none"; x.style.maxHeight = open ? "7.5em" : "none"; b.textContent = open ? "Показать полностью" : "Свернуть"; });

  // график: линии из вида события (цвета Polymarket), иначе первые четыре исхода
  async function chart() {
    const host = $("[data-chart]");
    if (!host) return;
    let lines = (ev.view?.lines || []).slice(0, 4);
    if (!lines.length) lines = sorted.slice(0, kind === "single" ? 1 : 4).map((c, i) => ({ token: c.outcomes?.[0]?.token, name: ev.contracts.length > 1 ? outcomeName(c) : "Да", color: PALETTE[i] }));
    $("[data-legend]").innerHTML = lines.length > 1 ? lines.map((l) => `<span><i style="background:${esc(l.color)}"></i>${esc(l.name)}</span>`).join("") : "";
    const since = Date.parse(ev.created || ev.start || "") / 1000 || "";
    try {
      const series = await Promise.all(lines.map(async (l) => {
        const p = await api(`/api/prices?token=${encodeURIComponent(l.token)}&window=${win}${win === "max" && since ? "&since=" + Math.floor(since) : ""}`);
        return { name: l.name, color: l.color, points: p?.data || [] };
      }));
      if (ctx.active()) probChart(host, series);
    } catch (e) { if (ctx.active()) errorRow(host, e, chart); }
  }
  on(el, "click", "[data-win] [data-seg]", (e, b) => {
    win = b.dataset.seg;
    el.querySelectorAll("[data-win] [data-seg]").forEach((x) => x.setAttribute("aria-selected", String(x === b)));
    ctx.setQuery({ w: win === "1w" ? null : win });
    $("[data-chart]").innerHTML = sk(220);
    chart();
  });

  // моё в событии: позиции и заявки со всех счетов (loadEventMine)
  async function mine() {
    if (!state.user) return;
    try {
      const sum = await api("/api/accounts/summary");
      const accs = sum?.accounts || [];
      const lists = await Promise.all(accs.map((a) => Promise.all([
        api(`/api/account/positions?id=${a.id}&status=open`).catch(() => []),
        api(`/api/account/orders?id=${a.id}&status=open`).catch(() => []),
      ]).then(([p, o]) => ({ a, pos: (p || []).filter((x) => x.event_slug === slug), ord: (o || []).filter((x) => x.event_slug === slug) }))));
      if (!ctx.active()) return;
      const rows = lists.filter((x) => x.pos.length || x.ord.length);
      const label = (a) => a.kind === "main" ? "Собственные ставки" : a.id === sum.autopilot_account_id ? "Автопилот" : a.name;
      $("[data-mine]").innerHTML = rows.length ? `<div class="tile"><b>Моё в событии</b><div class="list" style="margin-top:6px">${rows.map(({ a, pos, ord }) =>
        pos.map((p) => `<div class="li"><span class="main"><b>${esc(yn(p.outcome))}${ev.contracts.length > 1 ? " · " + esc(p.title) : ""}</b><small>${esc(label(a))} · ${shares(p.shares)} акц. по ${cents(p.avg)}</small></span>
          <span class="side"><b class="money">${usd(p.value)}</b><small class="${signClass(p.pnl)} money">${signedUsd(p.pnl)}</small></span>
          <button type="button" class="key white small" data-sell="${esc(p.condition)}" data-tok="${esc(p.token)}" data-acc="${a.id}" data-sh="${p.shares}">Продать</button></div>`).join("")
        + ord.map((o) => `<div class="li"><span class="main"><b>Заявка: ${o.side === "buy" ? "купить" : "продать"} ${esc(yn(o.outcome || ""))}</b><small>${esc(label(a))} · ${shares(o.shares)} по ${cents(o.price)}</small></span>
          <button type="button" class="key white small" data-cancel="${o.id}">Отменить</button></div>`).join("")).join("")}</div></div>` : "";
    } catch { /* не мешает странице */ }
  }
  on(el, "click", "[data-sell]", (e, b) => {
    const c = ev.contracts.find((x) => x.condition === b.dataset.sell);
    if (!c) return;
    const idx = Math.max(0, c.outcomes.findIndex((o) => o.token === b.dataset.tok));
    openTicket({ event: ev, contract: c, outcome: idx, side: "sell", account: +b.dataset.acc, shares: +b.dataset.sh, onDone: mine });
  });
  on(el, "click", "[data-cancel]", async (e, b) => {
    try { await api("/api/order/cancel", { id: +b.dataset.cancel }); tell("Заявка отменена"); mine(); }
    catch (x) { tell(x.message); }
  });

  // избранное
  const watchBtn = $("[data-watch]");
  const paintWatch = () => { watchBtn.style.color = watched ? "var(--gold)" : ""; watchBtn.setAttribute("aria-pressed", String(watched)); watchBtn.setAttribute("aria-label", watched ? "Убрать из избранного" : "В избранное"); };
  if (state.user) api("/api/watchlist").then((w) => { watched = (w || []).some((x) => x.kind === "event" && x.key === slug); paintWatch(); }).catch(() => {});
  watchBtn.onclick = async () => {
    if (!state.user) return;
    watched = !watched; paintWatch(); haptic(8);
    try { await api("/api/watchlist", { kind: "event", key: slug, on: watched, label: ev.title, image: ev.image }); tell(watched ? "Добавлено в избранное" : "Убрано из избранного"); }
    catch (x) { watched = !watched; paintWatch(); tell(x.message); }
  };

  async function holders() {
    const host = $("[data-holders]");
    const c = sorted[0];
    if (!c) { host.closest("section").remove(); return; }
    try {
      const h = await api(`/api/holders?condition=${encodeURIComponent(c.condition)}`);
      if (!ctx.active()) return;
      const all = (h?.data || []).flatMap((g) => (g.rows || []).map((x) => ({ ...x, side: g.token === c.outcomes?.[1]?.token ? 1 : 0 })));
      all.sort((a, b) => (b.value || 0) - (a.value || 0));
      host.innerHTML = all.length ? `${ev.contracts.length > 1 ? `<div class="tiny muted" style="margin-bottom:4px">${esc(outcomeName(c))}</div>` : ""}<div class="list">${all.slice(0, 8).map((x) => `<a class="li" href="${BASE}/traders/${esc(x.wallet)}">${pic(x.image, nameOf(x.name, x.wallet), "sm round")}
        <span class="main"><b>${esc(nameOf(x.name, x.wallet))}</b><small>${shares(x.shares)} акц. «${x.side ? "Нет" : "Да"}» · вход ${cents(x.avg)}</small></span><span class="side"><b>${compact(x.value)}</b></span></a>`).join("")}</div>`
        : `<span class="muted small">Держателей пока нет</span>`;
    } catch { host.closest("section")?.remove(); }
  }
  async function trades() {
    const host = $("[data-trades]");
    try {
      const t = await api(`/api/event-trades?event_id=${encodeURIComponent(ev.id)}`);
      if (!ctx.active()) return;
      const rows = (t?.data?.rows || []).slice(0, 12);
      host.innerHTML = rows.length ? `<div class="list">${rows.map((x) => `<a class="li" href="${BASE}/traders/${esc(x.proxy_wallet)}">${pic(x.profile_image, nameOf(x.name || x.pseudonym, x.proxy_wallet), "sm round")}
        <span class="main"><b>${esc(nameOf(x.name || x.pseudonym, x.proxy_wallet))}</b><small>${x.side === "BUY" ? "купил" : "продал"} «${esc(yn(x.outcome || ""))}»${ev.contracts.length > 1 ? " · " + esc(x.title || "") : ""}</small></span>
        <span class="side"><b class="${x.side === "BUY" ? "up" : "down"}">${usd(x.size * x.price)}</b><small class="muted">${cents(x.price)} · ${ago(x.timestamp)}</small></span></a>`).join("")}</div>`
        : `<span class="muted small">Сделок пока нет</span>`;
    } catch { host.closest("section")?.remove(); }
  }

  // ссылка с ?m=условие открывает тикет сразу
  const m = ctx.query.get("m");
  if (m && state.user) { const c = ev.contracts.find((x) => x.condition === m); if (c) openTicket({ event: ev, contract: c, outcome: +(ctx.query.get("side") || 0), onDone: mine }); }

  async function flow() {
    const host = $("[data-flow]");
    try {
      const f = (await api(`/api/event-flow?event_id=${encodeURIComponent(ev.id)}`))?.data;
      if (!ctx.active()) return;
      const rows = (f?.rows || []).filter((x) => x.bought + x.sold > 0).slice(0, 6);
      if (!rows.length) { host.innerHTML = `<span class="muted small">За сутки сделок не было</span>`; return; }
      const peak = Math.max(...rows.map((x) => Math.max(x.bought, x.sold)));
      const span = f.partial ? `за последние ${String(f.hours).replace(".", ",")} ч (${f.trades} сделок)` : "за 24 часа";
      host.innerHTML = `<div class="row" style="justify-content:space-between"><small class="muted">Куда шли деньги ${span}</small>${hint("Сделки по инициатору: «купили» — кто брал исход по цене продавца, «продали» — кто отдавал по цене покупателя. Чистый поток — разница.")}</div>
        <div class="flow">${rows.map((x) => `<div class="flow-row"><span class="clamp1">${esc(ev.contracts.length > 1 ? ((c) => c ? outcomeName(c) : (x.title || x.outcome))(ev.contracts.find((c) => c.condition === x.condition)) : yn(x.outcome))}${ev.contracts.length > 1 ? ` · ${esc(yn(x.outcome))}` : ""}</span>
          <div class="flow-bars"><i class="buy" style="--w:${(x.bought / peak * 100).toFixed(1)}%"></i><i class="sell" style="--w:${(x.sold / peak * 100).toFixed(1)}%"></i></div>
          <b class="${x.net >= 0 ? "up" : "down"}">${x.net >= 0 ? "+" : "−"}${compact(Math.abs(x.net))}</b></div>`).join("")}</div>
        <div class="row tiny muted"><span><i class="dot buy"></i> купили</span><span><i class="dot sell"></i> продали</span><span style="margin-left:auto">всего ${compact(f.total)}</span></div>`;
    } catch { host.innerHTML = `<span class="muted small">Поток денег сейчас недоступен</span>`; }
  }
  async function venues() {
    try {
      const a = await api(`/api/arbitrage?slug=${encodeURIComponent(slug)}`);
      const rows = a?.rows || [];
      if (!ctx.active() || !rows.length) return;
      const box = $("[data-venues]");
      box.hidden = false;
      box.querySelector("[data-venue-rows]").innerHTML = `<div class="list">${rows.slice(0, 6).map((x) => pairRow(x)).join("")}</div>`;
    } catch { /* нет снимка — блок не показываем */ }
  }
  async function newsBlock() {
    const host = $("[data-news]");
    try {
      const n = (await api(`/api/news?title=${encodeURIComponent(ev.title)}`))?.data;
      if (!ctx.active()) return;
      const items = (n?.items || []).slice(0, 5);
      host.innerHTML = items.length ? `<div class="list">${items.map((x) => `<a class="li" href="${esc(x.link)}" target="_blank" rel="noopener noreferrer">
        <span class="main"><b style="white-space:normal">${esc(x.title)}</b><small>${esc(x.source || x.provider || "")}${x.at ? " · " + ago(x.at) : ""}</small></span>${icon("next", 14)}</a>`).join("")}</div>`
        : `<span class="muted small">Свежих новостей не нашли</span>`;
    } catch { host.closest("section")?.remove(); }
  }

  chart(); mine(); holders(); trades(); flow(); venues(); newsBlock();
  ctx.live(["fill", "account", "copy"], () => mine());
  ctx.every(30, async () => {
    try {
      const fresh = (await api(`/api/event?slug=${encodeURIComponent(slug)}`))?.data;
      if (!fresh || !ctx.active()) return;
      for (const c of fresh.contracts) { const o = ev.contracts.find((x) => x.condition === c.condition); if (o) Object.assign(o, c); }
      drawOutcomes();
    } catch { /* следующий раз */ }
  });
  void leaders;
}

/** Строка пары «Polymarket ↔ другая площадка» (вилки, страница события). */
export function pairRow(x) {
  const venue = { kalshi: "Kalshi", bookmaker: x.other.book || "Букмекер" }[x.other.venue] || x.other.venue;
  const arb = x.arb ? `<span class="pill green">вилка +${(x.arb.pct * 100).toFixed(1).replace(".", ",")}%</span>` : "";
  return `<div class="li pair-row"><span class="main"><b style="white-space:normal">${esc(x.other.title)}${x.other.label ? ` · ${esc(x.other.label)}` : ""}</b>
    <small>${esc(venue)}: «Да» ${cents(x.other.yes_ask)} · здесь ${cents(x.pm.yes_ask)} · совпадение ${Math.round(x.match * 100)}%</small></span>
    <span class="side"><b class="${Math.abs(x.gap) >= 0.05 ? (x.gap > 0 ? "up" : "down") : ""}">${x.gap > 0 ? "+" : x.gap < 0 ? "−" : ""}${Math.abs(Math.round(x.gap * 100))} п.</b>${arb}
    ${x.other.url ? `<a class="link small" href="${esc(x.other.url)}" target="_blank" rel="noopener noreferrer">${esc(venue)}</a>` : ""}</span></div>`;
}

// ── раунд «вверх или вниз» (RoundScreen): цель, цена Chainlink, кнопки, раз в 2 с ──
async function round(ctx, ev) {
  const { el } = ctx;
  const c = ev.contracts[0];
  el.innerHTML = `<div class="ev-head">${pic(ev.image, ev.title, "lg")}<div class="grow"><h1>${esc(ev.title)}</h1><div class="tiny muted" data-when style="margin-top:6px"></div></div></div>
    <div class="tile hero" data-round>${sk(140, "opacity:.2")}</div>
    <div class="tile"><div class="chart-box" data-chart>${sk(200)}</div></div>
    ${c ? `<div class="yn" data-ud>${c.outcomes.slice(0, 2).map((o, i) => `<button type="button" class="${i ? "no" : "yes"}" data-o="${i}" style="min-height:56px;font-size:16px">${i ? "Вниз" : "Вверх"} <small>${cents(o.price)}</small></button>`).join("")}</div>` : ""}
    <div class="row"><a class="key white small grow" data-prev>← Прошлый</a><a class="key white small grow" data-live>Идущий сейчас</a><a class="key white small grow" data-next>Следующий →</a></div>`;
  const $ = (q) => el.querySelector(q);
  on(el, "click", "[data-o]", (e, b) => { if (state.user && c) openTicket({ event: ev, contract: c, outcome: +b.dataset.o }); });
  async function tick() {
    try {
      const r = await api(`/api/crypto-round?slug=${encodeURIComponent(ev.slug)}`);
      if (!ctx.active() || !r) return;
      const last = r.points?.length ? r.points[r.points.length - 1][1] : null;
      const diff = last != null && r.target != null ? last - r.target : null;
      const fmt = (v) => v == null ? "—" : "$" + (+v).toLocaleString("ru-RU", { maximumFractionDigits: v < 10 ? 4 : 2 });
      const left = r.end - r.now;
      $("[data-when]").textContent = r.finished ? "Раунд завершён" : left > 0 ? `До конца ${Math.floor(left / 60)}:${String(Math.floor(left % 60)).padStart(2, "0")}` : "Подводим итог";
      $("[data-round]").innerHTML = `<div class="grid2"><div class="fig"><small>Цель</small><b class="mid" style="font-size:20px">${fmt(r.target)}</b></div>
        <div class="fig"><small>Цена ${esc(r.name || "")}</small><b class="mid ${diff == null ? "" : diff >= 0 ? "up" : "down"}" style="font-size:20px">${fmt(last)}</b></div></div>
        ${diff != null ? `<div class="small ${diff >= 0 ? "up" : "down"}" style="margin-top:8px">${diff >= 0 ? "▲ выше" : "▼ ниже"} цели на ${fmt(Math.abs(diff))}</div>` : ""}`;
      const pts = r.points || [];
      if (pts.length > 1) {
        const lo = Math.min(r.target ?? Infinity, ...pts.map((p) => p[1])), hi = Math.max(r.target ?? -Infinity, ...pts.map((p) => p[1]));
        const norm = (v) => (v - lo) / Math.max(1e-9, hi - lo) * 0.8 + 0.1;
        probChart($("[data-chart]"), [{ name: r.name || "Цена", color: diff != null && diff < 0 ? "#CC2C42" : "#087D4D", points: pts.map(([t, v]) => [t, norm(v)]) },
          ...(r.target != null ? [{ name: "Цель", color: "#605776", points: [[pts[0][0], norm(r.target)], [pts[pts.length - 1][0], norm(r.target)]] }] : [])], { height: 200 });
        $("[data-chart]").querySelectorAll("svg text").forEach((t) => { if (/%$/.test(t.textContent)) t.remove(); });
      }
      for (const [k, s] of [["prev", r.prev], ["next", r.next], ["live", r.live]]) $(`[data-${k}]`).href = `${BASE}/event/${encodeURIComponent(s)}`;
    } catch (e) { if (ctx.active() && !$("[data-round] .fig")) errorRow($("[data-round]"), e, tick); }
  }
  await tick();
  ctx.every(2, tick);
}
