// Главная (HomeScreen.kt): деньги всех счетов, автопилот и ставки, «требует внимания», первые шаги, рынок дня,
// избранное, ещё рынки, лучшие трейдеры, объём Polymarket.
import { api } from "../lib/api.js";
import { esc, usd, signedUsd, compact, nameOf, signClass } from "../lib/fmt.js";
import { pic, sk, errorRow, staleNote, on } from "../lib/ui.js";
import { icon } from "../lib/icons.js";
import { marketTile, bindTiles, leaders, outcomeName, yesPrice, probChart, remember, eventHref } from "../lib/market.js";
import { BASE } from "../main.js";

const TOPICS = [["Политика", "politics"], ["Экономика", "economy"], ["Крипто", "crypto"], ["Спорт", "sports"], ["Технологии", "tech"], ["Все темы", ""]];
const STEPS = [
  ["bet", "Сделать первую ставку", "Откройте рынок и купите исход — деньги виртуальные", "/markets"],
  ["watch", "Добавить в избранное", "Звёздочка на рынке или у трейдера", "/traders"],
  ["copy", "Скопировать игрока", "Его новые сделки повторятся на вашем счёте", "/traders"],
  ["autopilot", "Включить автопилот", "Сам подберёт игроков и будет копировать их", "/autopilot"],
];
const ACCOUNT_LIVE = ["account", "copy", "fill", "autopilot"];

function dayText(total, today) {
  const start = total - today;
  const pct = start > 0.005 ? Math.abs(today / start * 100).toLocaleString("ru-RU", { maximumFractionDigits: 1 }) + "%" : null;
  return (today >= 0 ? "▲ " : "▼ ") + usd(Math.abs(today)) + (pct ? " · " + pct : "") + " сегодня";
}
const accountRows = (d) => (d?.accounts || []).map((a) => ({
  label: a.kind === "main" ? "Собственные ставки" : a.id === d.autopilot_account_id ? "Автопилот" : (a.name || "Копирование"),
  path: a.kind === "main" ? "/portfolio" : `/portfolio?acc=${a.id}`, total: +a.total || 0,
}));

export default async function home(ctx) {
  ctx.title("Главная");
  const { el } = ctx;
  let feature = 0;
  el.innerHTML = `<h1 class="h1">Главная</h1>
    <div class="chips">${TOPICS.map(([l, s]) => `<a class="chip" href="${BASE}${s ? `/tags/${s}?l=${encodeURIComponent(l)}` : "/tags"}">${l}</a>`).join("")}</div>
    <div data-money>${sk(150)}</div>
    <div data-tiles class="grid2">${sk(96)}${sk(96)}</div>
    <div data-attn></div><div data-steps></div>
    <div data-feature>${sk(380)}</div>
    <div data-watched></div>
    <section class="shelf"><div class="section"><h2>Ещё рынки</h2><a class="more" href="${BASE}/markets">все →</a></div><div data-more class="rail tiles">${sk(170, "width:196px")}${sk(170, "width:196px")}</div></section>
    <section class="shelf" data-hot-s hidden><div class="section"><h2>Лучшие трейдеры</h2><a class="more" href="${BASE}/traders">рейтинг →</a></div><div data-hot class="rail tiles"></div></section>
    <div data-kpi>${sk(90)}</div>`;
  const $ = (q) => el.querySelector(q);
  bindTiles(el);

  // деньги и автопилот
  async function money() {
    try {
      const [acc, pilot] = await Promise.all([api("/api/accounts/summary"), api("/api/autopilot/summary").catch(() => null)]);
      if (!ctx.active()) return;
      const rows = accountRows(acc), list = acc?.accounts || [];
      const total = rows.reduce((t, r) => t + r.total, 0);
      const today = list.reduce((t, a) => t + (Number.isFinite(+a.day_change) ? +a.day_change : 0), 0);
      $("[data-money]").innerHTML = `<div class="tile hero"><span class="muted small">Всего на счетах</span>
        <a href="${BASE}/portfolio" class="big money" style="display:block;margin:4px 0 6px">${usd(total)}</a>
        <span class="day-pill ${today >= -0.004 ? "up" : "down"} money">${dayText(total, today)}</span>
        ${rows.length ? `<div class="money-boxes">${rows.map((r) => `<a href="${BASE}${r.path}"><small>${esc(r.label)}</small><b class="money">${usd(r.total)}</b></a>`).join("")}</div>` : ""}</div>`;
      const inPlay = list.reduce((t, a) => t + (+a.positions || 0), 0), unreal = list.reduce((t, a) => t + (+a.unrealized || 0), 0);
      const week = pilot?.periods?.["7d"]?.total;
      const none = !acc?.autopilot_account_id;
      $("[data-tiles]").innerHTML = `<a class="tile tight" href="${BASE}/autopilot"><span class="muted small">Автопилот</span>
          <div class="mid ${none ? "" : signClass(week)} money" style="font-size:${none ? 16 : 20}px;margin:3px 0">${none ? "выключен" : Number.isFinite(+week) ? signedUsd(week) : "—"}</div>
          <span class="muted tiny">${none ? "подберёт игроков сам" : "за неделю"}</span></a>
        <a class="tile tight" href="${BASE}/portfolio"><span class="muted small">В ставках</span>
          <div class="mid money" style="font-size:20px;margin:3px 0">${usd(inPlay)}</div>
          <span class="tiny ${signClass(unreal)} money">${signedUsd(unreal)} к цене входа</span></a>`;
      // требует внимания: пауза автопилота и игроки, вышедшие из рынка
      const alerts = [];
      if (acc?.autopilot_account_id && list.some((a) => a.id === acc.autopilot_account_id && a.paused)) alerts.push(["Автопилот на паузе — новые копии не покупаются", "Открыть", "/autopilot"]);
      for (const r of pilot?.attention || []) if (r.kind === "leader_out")
        alerts.push([`${nameOf(r.player, r.wallet)} вышел из «${r.title}»`, "Смотреть", `/event/${encodeURIComponent(r.event_slug)}`]);
      $("[data-attn]").innerHTML = alerts.length ? `<div class="well attn"><b>Требует внимания</b>${alerts.map(([t, a, p]) =>
        `<div class="row"><span class="clamp2">${esc(t)}</span><a class="key white small" href="${BASE}${p}">${a}</a></div>`).join("")}</div>` : "";
    } catch (e) { if (ctx.active()) errorRow($("[data-money]"), e, money); }
  }

  async function steps() {
    let hidden = false;
    try { hidden = localStorage.getItem("nb:hide-steps") === "1"; } catch { /* */ }
    if (hidden) return;
    try {
      const f = await api("/api/first-steps");
      const done = STEPS.filter(([k]) => f?.[k]).length;
      if (!ctx.active() || done >= STEPS.length) { $("[data-steps]").innerHTML = ""; return; }
      $("[data-steps]").innerHTML = `<div class="tile"><div class="row"><b class="grow">Первые шаги · ${done} из ${STEPS.length}</b>
        <button type="button" class="link small" data-hide-steps>Скрыть</button></div>
        <div class="list steps-list">${STEPS.map(([k, t, d, p]) => `<a class="li" href="${BASE}${p}"><span class="mic ${f[k] ? "done" : ""}">${icon(f[k] ? "check" : "next", 18)}</span>
          <span class="main"><b style="${f[k] ? "text-decoration:line-through;color:var(--muted)" : ""}">${t}</b><small>${d}</small></span></a>`).join("")}</div></div>`;
    } catch { /* не важно */ }
  }
  on(el, "click", "[data-hide-steps]", () => { try { localStorage.setItem("nb:hide-steps", "1"); } catch { /* */ } $("[data-steps]").innerHTML = ""; });

  // рынок дня: пять избранных событий Polymarket, листаются
  let featured = [];
  async function drawFeature() {
    const host = $("[data-feature]");
    const ev = featured[feature];
    if (!ev) { host.innerHTML = `<div class="tile muted">Нет данных о событиях.</div>`; return; }
    remember(ev);
    const { single, rows } = leaders(ev, 3);
    const colors = ["#7048E0", "#C2307A", "#0E7C93"];
    host.innerHTML = `<div class="tile" data-slug="${esc(ev.slug)}">
      <div class="row" style="margin-bottom:10px"><span class="eyebrow grow">Рынок дня</span>
        <button type="button" class="key white small" data-feat="-1" aria-label="Предыдущий">${icon("back", 16)}</button>
        <span class="tiny muted">${feature + 1} / ${featured.length}</span>
        <button type="button" class="key white small" data-feat="1" aria-label="Следующий">${icon("next", 16)}</button></div>
      <a class="row" href="${eventHref(ev.slug)}">${pic(ev.image, ev.title, "")}<b class="grow clamp2" style="font:700 17px/1.3 var(--display)">${esc(ev.title)}</b></a>
      <div class="chart-box" data-fchart style="margin:10px 0">${sk(200)}</div>
      ${single ? "" : `<div class="legend">${rows.map((c, i) => `<span><i style="background:${colors[i]}"></i>${esc(outcomeName(c))}</span>`).join("")}</div>`}
      <div class="list">${rows.map((c) => `<div class="oc-row" data-cond="${esc(c.condition)}"><span class="name"><b>${esc(single ? "Да" : outcomeName(c))}</b></span>
        <span class="pct">${Math.round((yesPrice(c) ?? 0) * 100)}%</span>
        <button type="button" class="yes" data-buy="0" data-cond="${esc(c.condition)}">Да</button><button type="button" class="no" data-buy="1" data-cond="${esc(c.condition)}">Нет</button></div>`).join("")}</div>
      <div class="tiny muted" style="margin-top:6px">${compact(ev.volume)} объём</div></div>`;
    const at = feature;
    try {
      const series = await Promise.all(rows.map(async (c, i) => {
        const r = await api(`/api/prices?token=${encodeURIComponent(c.outcomes?.[0]?.token || "")}&window=1m`);
        return { name: single ? "Да" : outcomeName(c), color: colors[i], points: r?.data || [] };
      }));
      if (!ctx.active() || at !== feature) return;
      const box = host.querySelector("[data-fchart]");
      if (box) probChart(box, series, { height: 200 });
    } catch { host.querySelector("[data-fchart]")?.replaceChildren(); }
  }
  on(el, "click", "[data-feat]", (e, b) => { feature = (feature + +b.dataset.feat + featured.length) % featured.length; drawFeature(); });

  async function overview() {
    try {
      const d = await api("/api/home");
      if (!ctx.active()) return;
      featured = (d?.featured?.data || []).filter((e) => e?.contracts?.length);
      drawFeature();
      const hot = d?.hot || [];
      $("[data-hot-s]").hidden = !hot.length;
      $("[data-hot]").innerHTML = hot.map((t, i) => {
        const pct = +t.pct_15d;
        return `<a class="tile trader-tile" href="${BASE}/traders/${esc(t.wallet)}"><div class="row">${pic(t.image, nameOf(t.name, t.wallet), "sm round")}<span class="tiny muted">#${t.hot_rank || i + 1}</span></div>
          <b class="ell" style="margin-top:6px">${esc(nameOf(t.name, t.wallet))}</b>
          <span class="${Number.isFinite(pct) ? signClass(pct) : "up"}" style="font-weight:600">${Number.isFinite(pct) ? (pct >= 0 ? "+" : "−") + Math.abs(pct).toLocaleString("ru-RU", { maximumFractionDigits: 1 }) + "%" : compact(t.pnl)}</span>
          <span class="tiny muted">за 15 дней</span></a>`;
      }).join("");
      const v = d?.volume?.data;
      if (v) {
        const ch = v.previous24h ? (v.total24h - v.previous24h) / v.previous24h : null;
        $("[data-kpi]").innerHTML = `<div class="kpi"><div class="tile tight"><span class="muted small">Объём Polymarket за сутки</span><div class="mid" style="font-size:19px;margin-top:4px">${compact(v.total24h)}</div>
          ${ch != null ? `<span class="tiny ${signClass(ch)}">${ch >= 0 ? "+" : "−"}${Math.abs(Math.round(ch * 100))}% к прошлым суткам</span>` : ""}</div>
          <a class="tile tight" href="${BASE}/markets"><span class="muted small">Рынков в каталоге</span><div class="mid" style="font-size:19px;margin-top:4px">${d?.markets?.count ?? d?.markets?.seen ?? "—"}</div><span class="tiny muted">открыть каталог →</span></a></div>`;
      } else $("[data-kpi]").innerHTML = "";
      if (d?.featured?.stale && d?.featured?.fetched) $("[data-kpi]").insertAdjacentHTML("afterbegin", staleNote(d.featured.fetched));
    } catch (e) { if (ctx.active()) errorRow($("[data-feature]"), e, overview); }
  }

  async function shelves() {
    try {
      const [cat, watch] = await Promise.all([api("/api/markets?order=volume&offset=0"), api("/api/watchlist").catch(() => [])]);
      if (!ctx.active()) return;
      const rows = (cat?.data || []).slice(0, 12);
      $("[data-more]").innerHTML = rows.length ? rows.map((ev, i) => marketTile(ev, { wide: i === 0 })).join("") : `<span class="muted">Активных рынков сейчас нет.</span>`;
      const events = (Array.isArray(watch) ? watch : []).filter((w) => (w.kind || "event") === "event" && w.slug).slice(0, 10);
      if (events.length) {
        const full = await Promise.all(events.map((w) => api(`/api/event?slug=${encodeURIComponent(w.slug)}`).then((r) => r?.data).catch(() => null)));
        const evs = full.filter((x) => x?.contracts?.length);
        if (evs.length && ctx.active()) $("[data-watched]").innerHTML = `<section class="shelf"><div class="section"><h2>Избранное</h2><a class="more" href="${BASE}/watchlist">все →</a></div>
          <div class="rail tiles">${evs.map((ev) => marketTile(ev)).join("")}</div></section>`;
      }
    } catch (e) { if (ctx.active()) errorRow($("[data-more]"), e, shelves); }
  }

  money(); steps(); overview(); shelves();
  let t = 0;
  ctx.live(ACCOUNT_LIVE, () => { clearTimeout(t); t = setTimeout(money, 600); });
  ctx.every(60, overview);
}
