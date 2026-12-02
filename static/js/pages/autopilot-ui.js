// Autopilot 2 (1.29.0): the pieces of the redesigned section. The bridge sits above every tab and answers
// "how much, what now, is it safe"; the overview draws the capital curve with the autopilot's decisions on it,
// the last day in four lines, the funnel of signals and each player's share of the result.
import { api, avatar, cents, dateTime, esc, icon, nameOf, num, pushLayer, sheetSwipe, signedUsd, thumb, usd, withQuery, yesNo } from "../core.js";

const playerName = (p) => nameOf(p.name, p.wallet);
const DAY = 86400;
const money = (v) => usd(v, Math.abs(v) >= 1000 ? 0 : 2);
const signed = (v) => (v >= 0 ? "+" : "−") + money(Math.abs(v));

// ------------------------------------------------------------------ bridge
export function bridge(d) {
  const a = d.account, r = d.risk || {};
  const playing = d.players.active.length;
  const until = d.resume_at ? new Date(d.resume_at * 1000).toLocaleString("ru-RU", { weekday: "short", hour: "2-digit", minute: "2-digit" }) : "";
  const state = !d.enabled ? ["off", until ? `Пауза до ${until} · включится сам` : "Выключен · новые копии не делаются"]
    : r.buy_paused ? ["wait", "Покупки на паузе · сопровождает открытые"]
    : ["live", `Включён · ${playing} ${playing % 10 === 1 && playing % 100 !== 11 ? "игрок" : playing % 10 >= 2 && playing % 10 <= 4 && (playing % 100 < 10 || playing % 100 >= 20) ? "игрока" : "игроков"}`];
  return `<section class="ap-bridge ${d.enabled ? "beam-on" : ""}"><i class="ap-beam" aria-hidden="true"></i>
    <span class="apb-orb">${icon("pilot", 22)}</span>
    <div class="apb-main"><h1>Автопилот</h1><span class="apb-state"><span class="dot ${state[0]}"></span><span class="ap-eyebrow">${state[1]}</span></span></div>
    <div class="apb-cap"><span>Капитал</span><b data-roll="${esc(usd(a.total))}">${usd(a.total)}</b></div>
    <div class="ap-controls"><label class="toggle ap-switch"><input type="checkbox" id="ap-on" ${d.enabled ? "checked" : ""}><span></span><b>${d.enabled ? "Работает" : "Выключен"}</b></label>
      <button class="btn btn-sm" id="ap-money" aria-label="Деньги автопилота: пополнить или вывести">${icon("wallet", 15)}<span class="apb-lbl"> Деньги</span></button>
      <button class="btn btn-sm" id="ap-settings" aria-label="Настроить">${icon("sliders", 15)}<span class="apb-lbl"> Настроить</span></button></div></section>`;
}

// The risk banner is only shown when something needs attention.
export function riskNeedsBanner(d, trialFull) {
  const r = d.risk;
  return !!r && (r.buy_paused || r.data_paused || r.drawdown_latched || trialFull);
}

// ------------------------------------------------------------------ signals: reasons, funnel, last day
const REASONS = [
  [/меньше \$|мелк/i, "Меньше порога суммы", "#6b6478"],
  [/цена ушла|допуск/i, "Цена ушла", "#f5c96a"],
  [/выигрыш|×|payout/i, "Выигрыш меньше порога", "#ec4899"],
  [/событие|лимит автопилота/i, "Лимит на событие", "#67e8f9"],
  [/доля игрока/i, "Доля игрока занята", "#9f7aea"],
  [/до разрешения|срок/i, "Слишком долгий рынок", "#b69af4"],
  [/вне диапазона|диапазон/i, "Цена вне диапазона", "#f08bc3"],
  [/нет копии/i, "Нечего продавать", "#4b4560"],
];
export function reasonGroup(text) {
  const hit = REASONS.find(([re]) => re.test(text || ""));
  return hit ? { key: hit[1], color: hit[2] } : { key: "Другое", color: "#3a3448" };
}
export function signalStats(rows, since = 0) {
  const list = rows.filter((r) => (r.at || 0) >= since);
  const out = { total: list.length, filled: 0, waiting: 0, failed: 0, skipped: 0, amount: 0, reasons: new Map() };
  for (const r of list) {
    out[r.status] = (out[r.status] || 0) + 1;
    if (r.status === "filled") out.amount += r.amount || 0;
    if (r.status === "skipped") {
      const g = reasonGroup(r.reason);
      const cur = out.reasons.get(g.key) || { n: 0, color: g.color };
      cur.n++;
      out.reasons.set(g.key, cur);
    }
  }
  return out;
}
export function reasonsBar(st, { link = true } = {}) {
  const items = [...st.reasons.entries()].sort((a, b) => b[1].n - a[1].n);
  if (!items.length) return '<p class="muted small">Пропусков нет.</p>';
  return `<div class="ap-reasons" role="list">${items.map(([k, v]) => `<${link ? "a" : "span"} role="listitem" ${link ? `href="${withQuery({ tab: "bets", view: "copies", status: "skipped", reason: k })}"` : ""} style="flex:${v.n};background:${v.color}" data-tip="${esc(k)}: ${num(v.n)}"></${link ? "a" : "span"}>`).join("")}</div>
    <div class="ap-legend">${items.map(([k, v]) => `<span><em style="background:${v.color}"></em>${esc(k)} · ${num(v.n)}</span>`).join("")}</div>`;
}
const LOG_IC = { enable: ["play", "var(--green-bg)"], disable: ["pause", "rgba(255,255,255,.06)"], bench: ["users", "rgba(103,232,249,.16)"], promote: ["arrow", "rgba(159,122,234,.22)"],
  bootstrap: ["bolt", "rgba(159,122,234,.22)"], pass: ["check", "var(--green-bg)"], fail: ["x", "var(--red-bg)"], replace: ["swap", "rgba(245,201,106,.18)"],
  rotate: ["swap", "rgba(245,201,106,.18)"], retire: ["logout", "var(--red-bg)"], ban: ["ban", "var(--red-bg)"], unban: ["check", "var(--green-bg)"],
  pin: ["pin", "rgba(255,255,255,.06)"], unpin: ["pin", "rgba(255,255,255,.06)"], settings: ["sliders", "rgba(255,255,255,.06)"], manual: ["plus", "rgba(255,255,255,.06)"] };
// The bot's own phrases, said shorter: "в стартовом составе по истории (балл 53)" → "взят в состав: оценка 53".
export function humanLog(text) {
  return String(text || "")
    // 1.48.1: Polymarket's default name (the address with a number) loses the number too, as nameOf() shows it
    .replace(/0x([0-9a-f]{4})[0-9a-f]{32}([0-9a-f]{4})(-\d+)?/gi, "0x$1…$2")
    .replace(/ — в стартовом составе по истории \(балл (\d+)\)/, ": взят в состав по истории, оценка $1")
    .replace(/: начато испытание \(балл (\d+)\)/, ": начато испытание, оценка $1")
    .replace(/\(балл (\d+)\)/g, "(оценка $1)");
}
// ------------------------------------------------------------------ team: the path of a player
export function pathStrip(d, view, candidates) {
  const trial = d.players.active.filter((c) => c.risk?.trial).length;
  const steps = [["candidates", "Кандидаты", candidates == null ? "…" : num(candidates), "прошли отбор"],
    ["bench", "Скамейка", num(d.players.bench.length), `испытание без денег`],
    ["roster", "Состав", `${d.players.active.length}/${d.settings.active_count}`, trial ? `${trial} на испытании с лимитом` : "копируются"]];
  return `<nav class="ap-path" aria-label="Путь игрока">${steps.map(([k, l, n, s], i) => `<a href="${withQuery({ tab: "team", view: k === "roster" ? null : k })}" class="${view === k ? "cur" : ""}" data-keep-scroll>
    <span class="step">${i + 1}</span><span><b>${l} <em ${k === "candidates" ? 'id="ap-path-cand"' : ""}>${n}</em></b><small>${s}</small></span></a>`).join('<span class="sep" aria-hidden="true">→</span>')}</nav>`;
}
export async function nearMiss(host, signal) {
  try {
    const res = await api("/api/autopilot/candidates?passed=0", undefined, { signal });
    const rows = res.rows.filter((r) => !r.passed && !r.state && (r.failed || []).length).sort((a, b) => (a.failed.length - b.failed.length) || (b.score - a.score)).slice(0, 6);
    host.innerHTML = rows.length ? `<section class="card ap-near"><h3>Почти прошли</h3><p class="muted small">Ближе всех к отбору; чего не хватило — справа.</p>
      ${rows.map((r) => `<div class="ap-near-row" data-key="${r.wallet}" draggable="true">${avatar(r.wallet, r.image, r.name, 28)}<span><b>${esc(playerName(r))}</b><small>оценка ${Math.round(r.score)} · ${esc(r.kind_label || "")}</small></span>
        <em title="${esc(r.failed.join(", "))}">${esc(r.failed[0])}${r.failed.length > 1 ? ` +${r.failed.length - 1}` : ""}</em>
        <button class="btn btn-sm" data-act="bench" data-w="${r.wallet}">${icon("plus", 13)} На скамейку</button></div>`).join("")}</section>` : "";
  } catch { /* the main list already says what it can */ }
}

// ------------------------------------------------------------------ decisions journal
const DAY_FMT = new Intl.DateTimeFormat("ru-RU", { day: "numeric", month: "long" });
const HM = new Intl.DateTimeFormat("ru-RU", { hour: "2-digit", minute: "2-digit" });
const dayName = (ts) => {
  const d = new Date(ts * 1000), t = new Date();
  if (d.toDateString() === t.toDateString()) return "Сегодня";
  const y = new Date(t); y.setDate(t.getDate() - 1);
  if (d.toDateString() === y.toDateString()) return "Вчера";
  return DAY_FMT.format(d);
};
const KIND_GROUP = { enable: "risk", disable: "risk", settings: "rules", bench: "team", promote: "team", bootstrap: "team", pass: "team", fail: "team",
  replace: "team", rotate: "team", retire: "team", ban: "team", unban: "team", pin: "team", unpin: "team", manual: "team" };
export const LOG_FILTERS = [["", "Все"], ["team", "Состав"], ["rules", "Настройки"], ["risk", "Вкл. и риск"]];
export function journal(rows, filter = "") {
  const list = rows.filter((r) => !filter || (KIND_GROUP[r.kind] || "team") === filter);
  if (!list.length) return '<div class="ap-empty-inline">Решений этого вида пока нет.</div>';
  let day = "";
  return `<div class="ap-journal">${list.map((r) => {
    const name = dayName(r.at);
    const sep = name !== day ? `<div class="apj-day">${name}</div>` : "";
    day = name;
    const [ic, bg] = LOG_IC[r.kind] || ["info", "rgba(255,255,255,.06)"];
    return `${sep}<details class="apj" data-key="${r.id ?? r.at + ":" + r.kind}"${r.wallet ? ` data-w="${esc(r.wallet)}"` : ""}><summary><span class="ic" style="background:${bg}">${icon(ic, 13)}</span><span>${esc(humanLog(r.text))}</span><time title="${dateTime(r.at)}">${HM.format(r.at * 1000)}</time></summary>
      <div class="apj-x"><span>${dateTime(r.at)}</span>${r.wallet ? `<a href="/traders/${r.wallet}">Профиль игрока</a><button class="link-btn" data-detail="${r.wallet}">Почему так</button>` : ""}</div></details>`;
  }).join("")}</div>`;
}

// ------------------------------------------------------------------ rules in one sentence, drawdown scale
export function rulesSentence(d) {
  const s = d.settings;
  const copy = (d.share * s.copy_pct) / 100;
  const b = (group, text) => `<button type="button" class="ap-val" data-set-open="${group}">${text}</button>`;
  return `<p class="ap-sentence">Копирую ${b(0, `${s.active_count} ${s.active_count % 10 === 1 && s.active_count !== 11 ? "игрока" : "игроков"}`)} по ${b(0, `~${usd(copy)}`)} на ставку,
    только с выигрышем от ${b(3, `×${String(s.min_payout ?? 1.5).replace(".", ",")}`)}, вхожу ${b(3, s.copy_mode === "limit" ? `по цене игрока, жду ${s.limit_wait_min} мин` : `по рынку, допуск ${cents(s.copy_slip)}`)},
    на одно событие — не больше ${b(0, `${num(s.event_cap_pct)}% капитала`)}, при просадке ${b(0, `${num(s.max_portfolio_drawdown_pct)}%`)} останавливаю покупки.</p>`;
}
export function drawdownScale(d) {
  const r = d.risk || {}, lim = r.limit_pct || d.settings.max_portfolio_drawdown_pct || 10;
  const now = r.updated && !r.data_paused ? r.drawdown_pct || 0 : null;
  const pos = now == null ? null : Math.min(100, (now / lim) * 100);
  return `<div class="ap-dd"><div class="ap-dd-bar">${pos == null ? "" : `<em style="left:${pos.toFixed(1)}%"></em><small style="left:${pos.toFixed(1)}%">сейчас ${num(now, 1)}%</small>`}
    <em class="lim" style="left:100%"></em><small class="lim" style="left:100%">пауза ${num(lim)}%</small></div>
    <p class="muted small">${now == null ? "Ждём полную оценку открытых позиций — тогда появится текущая просадка." : `Пик капитала ${usd(r.high_water)} (без учёта пополнений и выводов). Ещё ${num(Math.max(0, lim - now), 1)} п. до паузы покупок.`}</p></div>`;
}

// ------------------------------------------------------------------ copy delay histogram
export function delayHistogram(rows) {
  const d = rows.filter((r) => r.leader_ts != null && r.status === "filled").map((r) => Math.max(0, r.at - r.leader_ts));
  if (d.length < 3) return "";
  const edges = [1, 2, 3, 5, 10, 30, 60, 300, Infinity], labels = ["<1 с", "1–2", "2–3", "3–5", "5–10", "10–30", "30–60", "1–5 мин", ">5 мин"];
  const counts = edges.map(() => 0);
  for (const v of d) counts[edges.findIndex((e) => v < e)]++;
  const m = Math.max(...counts);
  const sorted = d.slice().sort((a, b) => a - b), med = sorted[Math.floor(sorted.length / 2)];
  return `<div class="ap-delay"><span class="muted small">Задержка копии</span><div class="ap-hist">${counts.map((c, i) => `<i style="height:${((c / m) * 100).toFixed(0)}%" data-tip="${labels[i]}: ${c}" class="${med < edges[i] && (i === 0 || med >= edges[i - 1]) ? "med" : ""}"></i>`).join("")}</div>
    <span class="small">медиана <b>${med < 10 ? med.toFixed(1).replace(".", ",") : Math.round(med)} с</b> · ${num(d.length)} копий</span></div>`;
}

// ------------------------------------------------------------------ overview, variant A (1.34)
// Five figures (result, wins, last 24 h, in play, fall), what needs attention, the open bets, who brought the result,
// the result by day. Every figure has one short name; how it is counted sits under «?».
export const PERIODS = [["all", "Всё", null], ["30d", "30 дн.", 30], ["7d", "7 дн.", 7], ["1d", "Сутки", 1]];
const pct = (v, d = 1) => (v == null || !isFinite(v) ? "" : (v > 0 ? "+" : v < 0 ? "−" : "") + Math.abs(v * 100).toFixed(d).replace(".", ",") + "%");
const tone = (v) => (v > 0.005 ? "up" : v < -0.005 ? "down" : "");
const cent = (p) => (p == null ? "—" : Math.round(p * 100) + "¢");
const untilText = (end, now) => {
  if (!end) return "—";
  const d = (end - now) / DAY;
  return d < 0 ? "решается" : d < 1 ? "сегодня" : d < 2 ? "завтра" : d < 60 ? `${Math.round(d)} дн.` : `${Math.round(d / 30)} мес.`;
};
// The same on one phone line: «итог через 3 дн.», «итог сегодня», «решается» (not «итог через решается»).
const untilPhrase = (u) => (u === "—" ? "" : u === "решается" ? "решается" : u === "сегодня" || u === "завтра" ? `итог ${u}` : `итог через ${u}`);
export const HINTS = {
  total: "Итог — закрытые копии плюс открытые по цене рынка, комиссии уже вычтены. Пополнения, выводы и переводы не входят. Процент — к внесённым деньгам (за всё время) или к капиталу на начало периода.",
  wins: "Доля решённых копий, закрытых в плюс, за выбранный период. Открытые не считаются, пока цена не зафиксирована.",
  day: "Изменение итога за последние 24 часа: закрытые копии и изменение цены открытых.",
  play: "Сколько стоят открытые ставки сейчас — это и наибольшая возможная потеря. «Можно получить» — выплата, если сыграют все: $1 за акцию.",
  fall: "Насколько капитал опустился от лучшего значения. На пределе автопилот приостанавливает покупки; продажи и погашения продолжаются.",
  now: "Стоимость ставки по цене рынка; ниже — сколько это к поставленному.",
  pay: "Сколько придёт, если исход сыграет: $1 за каждую акцию.",
  who: "Итог копий каждого игрока за всё время и его доля побед среди решённых копий.",
};

function winRing(wr) {
  const C = 2 * Math.PI * 19, v = wr == null ? 0 : wr;
  const col = wr == null ? "rgba(255,255,255,.2)" : wr >= 0.55 ? "var(--green)" : wr >= 0.45 ? "var(--gold)" : "var(--red)";
  return `<svg width="46" height="46" viewBox="0 0 46 46" aria-hidden="true"><circle cx="23" cy="23" r="19" fill="none" stroke="rgba(255,255,255,.09)" stroke-width="5"/>
    <circle cx="23" cy="23" r="19" fill="none" stroke="${col}" stroke-width="5" stroke-linecap="round" stroke-dasharray="${C.toFixed(1)}" stroke-dashoffset="${(C * (1 - v)).toFixed(1)}" transform="rotate(-90 23 23)"/></svg>`;
}

/** The figures part of the overview for one period; `hint` makes a «?» (core.js). */
export function overviewTop(d, sum, per, hint) {
  const p = sum.periods[per] || sum.periods.all, a = d.account, r = d.risk || {};
  const openValue = sum.open.reduce((s, b) => s + (b.value ?? b.cost * (b.shares / (b.bought || 1))), 0);
  const payout = sum.open.reduce((s, b) => s + (b.shares || 0), 0);
  const openResult = sum.open.reduce((s, b) => s + (b.result ?? 0), 0);
  const total = per === "all" ? sum.profit : p.total;
  const dd = r.updated && !r.data_paused ? r.drawdown_pct || 0 : null, limit = r.limit_pct || 0;
  const share = dd == null || !limit ? 0 : Math.min(1, dd / limit);
  const day = sum.periods["1d"];
  // 1.35: money in play by topic (UI Lab 5, K4)
  const byCat = new Map();
  for (const b of sum.open) {
    const k = b.cat_name || "Прочее", v = b.value ?? b.cost ?? 0;
    byCat.set(k, (byCat.get(k) || 0) + Math.max(0, v));
  }
  const cats = [...byCat].sort((x, y) => y[1] - x[1]);
  const catSum = cats.reduce((s, x) => s + x[1], 0) || 1;
  const CAT_COL = ["#a78bfa", "#ec4899", "#67e8f9", "#f5c96a", "#5ee7a0", "#c084fc"];
  const catTop = cats.slice(0, 5), catRest = cats.slice(5).reduce((s, x) => s + x[1], 0);
  const alloc = cats.length ? `<div class="apo-alloc" aria-hidden="true">${catTop.map(([, v], i) => `<i style="flex:${(v / catSum * 100).toFixed(1)};background:${CAT_COL[i]}"></i>`).join("")}${catRest > 0 ? `<i style="flex:${(catRest / catSum * 100).toFixed(1)};background:#8f86a8"></i>` : ""}</div>
      <div class="apo-legend">${catTop.map(([k, v], i) => `<span><em style="background:${CAT_COL[i]}"></em>${esc(k)} ${Math.round(v / catSum * 100)}%</span>`).join("")}${catRest > 0 ? `<span><em style="background:#8f86a8"></em>Другие ${Math.round(catRest / catSum * 100)}%</span>` : ""}</div>` : "";
  return `<div class="apo-hero apo-bento">
    <section class="card apo-total"><div class="apo-row"><span class="apo-lbl">Итог ${hint(HINTS.total)}</span>
        <div class="apo-per" role="group" aria-label="Период" data-scrub>${PERIODS.map(([k, l]) => `<button type="button" data-per="${k}" class="${k === per ? "on" : ""}" aria-pressed="${k === per}">${l}</button>`).join("")}</div></div>
      <div class="apo-big ${tone(total)}" data-head-figure>${signedUsd(total)}</div>
      <div class="apo-sub">${p.pct != null ? `<b class="${tone(p.pct)}">${pct(p.pct)}</b> ${per === "all" ? "к внесённому" : "к капиталу"} · ` : ""}${per === "all"
        ? `закрыто <b>${signedUsd(total - openResult)}</b> · открыто <b class="${tone(openResult)}">${signedUsd(openResult)}</b>`
        : `за ${PERIODS.find((x) => x[0] === per)[1].replace("Сутки", "сутки")}`}</div>
      <div class="apo-curve" id="apo-curve"><svg aria-label="Итог за период"></svg></div>
      <div class="apo-ddrow"><span class="apo-lbl">Спад ${hint(HINTS.fall)}</span><div class="apo-meter"><i style="width:${(share * 100).toFixed(0)}%;background:${share < 0.6 ? "var(--green)" : share < 0.85 ? "var(--gold)" : "var(--red)"}"></i></div>
        <b>${dd == null ? "ждём оценку" : `${num(dd, 1)}% <small>из ${num(limit)}%</small>`}</b></div></section>
    <section class="card apo-tile t-wins"><span class="apo-lbl">Победы ${hint(HINTS.wins)}</span>
      <div class="apo-ring">${winRing(p.wr)}<div><b class="apo-v" data-cap="Победы">${p.wr == null ? "—" : Math.round(p.wr * 100) + "%"}</b><small>${p.closed ? `${num(p.wins)} из ${num(p.closed)} решённых` : "решённых копий нет"}</small></div></div></section>
    <section class="card apo-tile t-day ${sum.day_bets?.length ? "flip-card" : ""}" ${sum.day_bets?.length ? `tabindex="0" role="button" aria-pressed="false" aria-label="За сутки: нажмите, чтобы увидеть закрытые ставки"` : ""}><div class="flip-in">
      <div class="flip-face"><span class="apo-lbl">За сутки ${hint(HINTS.day)}</span>
        <b class="apo-v ${tone(a.day_change || 0)}" data-cap="Сутки">${signedUsd(a.day_change || 0)}</b><small>${day.closed ? `закрыто ${num(day.closed)}, в плюс ${num(day.wins)}` : "копии не закрывались"}</small></div>
      <div class="flip-back" inert aria-hidden="true"><span class="apo-lbl">Закрыто за сутки</span>
        ${(sum.day_bets || []).map((x) => `<a class="flip-row" href="/event/${encodeURIComponent(x.event_slug)}"><span>${esc(x.title)}</span><b class="${tone(x.pnl)}">${signedUsd(x.pnl)}</b></a>`).join("")}
        <a class="flip-more" href="${withQuery({ tab: "journal" })}">Весь журнал ${icon("right", 12)}</a></div></div></section>
    <section class="card apo-tile t-play"><div class="apo-row"><span class="apo-lbl">В игре ${hint(HINTS.play)}</span><small>${sum.open.length ? `${num(sum.open.length)} ${sum.open.length % 10 === 1 && sum.open.length % 100 !== 11 ? "ставка" : sum.open.length % 10 >= 2 && sum.open.length % 10 <= 4 && (sum.open.length % 100 < 10 || sum.open.length % 100 >= 20) ? "ставки" : "ставок"} · можно получить ${usd(payout, 0)}` : "открытых ставок нет"}</small></div>
      <b class="apo-v" data-cap="В игре">${usd(openValue, openValue >= 1000 ? 0 : 2)}</b>${alloc}</section>
    </div>`;
}

/** Things that need a decision: a player left a bet we still hold (1.43: «Сегодня решится» removed). Nothing — nothing drawn. */
export function attentionRows(sum) {
  const rows = (sum.attention || []).filter((x) => x.kind === "leader_out");
  if (!rows.length) return "";
  return `<div class="apo-attn">${rows.map((x) => `<a class="r" href="/event/${encodeURIComponent(x.event_slug)}">${icon("info", 15)}<span><b>${esc(nameOf(x.player, x.wallet))} вышел</b> из «${esc(x.title)}» — наша копия открыта${x.result != null ? `: ${signedUsd(x.result)}` : ""}</span>${icon("right", 13)}</a>`).join("")}</div>`;
}

/** Open bets: market, price from entry to now, stake, value now, payout, time to settlement. */
export function payRing(value, payout, size = 30) {
  const share = payout > 0 && value != null ? Math.max(0, Math.min(1, value / payout)) : 0;
  const r = size / 2 - 3, L = 2 * Math.PI * r;
  return `<svg class="apo-pring" width="${size}" height="${size}" viewBox="0 0 ${size} ${size}" aria-hidden="true"><circle cx="${size / 2}" cy="${size / 2}" r="${r}" fill="none" stroke="rgba(255,255,255,.1)" stroke-width="3.5"/><circle cx="${size / 2}" cy="${size / 2}" r="${r}" fill="none" stroke="url(#apo-pr-g)" stroke-width="3.5" stroke-linecap="round" stroke-dasharray="${L.toFixed(1)}" stroke-dashoffset="${(L * (1 - share)).toFixed(1)}" transform="rotate(-90 ${size / 2} ${size / 2})"/></svg>`;
}
// the gradient of the payout rings lives once in the document, outside any layout
if (typeof document !== "undefined" && !document.getElementById("apo-pr-defs")) {
  document.body?.insertAdjacentHTML("beforeend", '<svg id="apo-pr-defs" width="0" height="0" style="position:absolute;width:0;height:0;overflow:hidden" aria-hidden="true" focusable="false"><defs><linearGradient id="apo-pr-g" x1="0" x2="1"><stop offset="0" stop-color="#8b5cf6"/><stop offset=".6" stop-color="#ec4899"/><stop offset="1" stop-color="#22d3ee"/></linearGradient></defs></svg>');
}

export function openBets(sum, hint, { limit = 8, all = "", fan = false } = {}) {
  const rows = sum.open.slice(0, limit), now = sum.at;
  if (!rows.length) return `<div class="ap-empty-inline">Открытых ставок нет. Новые появятся, когда игроки из состава сделают ставки.</div>`;
  // 1.35: on a phone the bets are tickets in a stack; a tap fans them out, a tap on a ticket opens it (UI Lab 5, K1–K3, K7)
  return `<div class="apo-bets ${rows.length > 1 ? "stack" : ""} ${fan ? "fan" : ""}" role="table" aria-label="Открытые ставки"><div class="apo-bet apo-hd" role="row"><span>Рынок</span><span>Цена</span><span class="n">Ставка</span><span class="n">Сейчас ${hint(HINTS.now)}</span><span class="n">Выплата ${hint(HINTS.pay)}</span><span class="n">Итог через</span></div>
    ${rows.map((b, i) => {
      const up = (b.price ?? b.entry) >= (b.entry ?? 0), lo = Math.min(b.entry ?? 0, b.price ?? 0), hi = Math.max(b.entry ?? 0, b.price ?? 0);
      const until = untilText(b.end, now), soon = b.end && b.end - now < DAY;
      return `<div class="apo-bet s${Math.min(i, 3)}" role="row" data-key="${esc(b.token_id)}">
      <a class="apo-m" href="/event/${encodeURIComponent(b.event_slug)}">${thumb(b.image, 34)}
        <span><b>${esc(b.title)}</b><small><span class="apo-oc ${/^(no|нет)$/i.test(b.outcome) ? "no" : "yes"}">${esc(yesNo(b.outcome))}</span><span class="apo-pl">${esc(nameOf(b.player, b.wallet))}</span>${b.leader_out ? '<span class="apo-flag">игрок вышел</span>' : ""}</small></span></a>
      <span class="apo-pr">${cent(b.entry)} → ${cent(b.price)}<span class="apo-trk"><em style="left:${(lo * 100).toFixed(1)}%;width:${((hi - lo) * 100).toFixed(1)}%" class="${up ? "u" : "d"}"></em></span></span>
      <span class="n apo-stake">${usd(b.cost)}</span>
      <span class="n"><b>${b.value == null ? "—" : usd(b.value)}</b><small class="${tone(b.result || 0)}">${b.result == null ? "" : signedUsd(b.result)}</small></span>
      <span class="n apo-pay">${usd(b.shares)}</span>
      <span class="n apo-until ${soon ? "soon" : ""}">${until}</span>
      <span class="apo-mob"><span>выплата ${usd(b.shares)}</span><span class="${soon ? "soon" : ""}">${untilPhrase(until)}</span></span>
      <span class="apo-stub"><span>Ставка<b>${usd(b.cost)}</b></span><span>Сейчас<b class="${tone(b.result || 0)}">${b.value == null ? "—" : usd(b.value)}</b></span>
        <span class="apo-stub-pay">${payRing(b.value, b.shares)}<span>${until === "решается" ? "Итог" : "Выплата"}<b class="${soon ? "soon" : ""}">${until === "решается" ? "решается" : usd(b.shares, 0)}</b></span></span></span></div>`;
    }).join("")}${rows.length > 1 ? '<button type="button" class="apo-fold">Свернуть стопку</button>' : ""}${sum.open.length > limit ? `<a class="apo-more" href="${all}">Все ставки · ${num(sum.open.length)} ${icon("right", 12)}</a>` : ""}</div>`;
}

/** Who brought the result: each player's copies over all time, with their share of wins. */
export function whoBrought(players, copiesOf) {
  const rows = players.map((c) => ({ c, cp: copiesOf(c) })).filter((x) => x.cp?.pnl != null && Math.abs(x.cp.pnl) >= 0.005).sort((a, b) => b.cp.pnl - a.cp.pnl).slice(0, 8);
  if (!rows.length) return '<div class="ap-empty-inline">Результатов копий пока нет.</div>';
  const m = Math.max(...rows.map((x) => Math.abs(x.cp.pnl)));
  return `<div class="apo-who">${rows.map(({ c, cp }) => `<a href="/traders/${c.wallet}" data-key="${c.wallet}">${avatar(c.wallet, c.image, c.name, 24)}<span class="nm">${esc(playerName(c))}</span>
    <span class="w">${cp.wr == null ? "—" : Math.round(cp.wr * 100) + "%"}</span><span class="bar"><i class="${cp.pnl >= 0 ? "u" : "d"}" style="width:${(Math.abs(cp.pnl) / m * 100).toFixed(1)}%"></i></span>
    <b class="${cp.pnl >= 0 ? "up" : "down"}">${signedUsd(cp.pnl)}</b></a>`).join("")}</div>`;
}

/** The result by day: green up, red down from a middle line. */
export function resultDays(daily) {
  if (!daily?.length) return '<div class="ap-empty-inline">По дням появится после первого дня работы.</div>';
  const mx = Math.max(0.01, ...daily.map((x) => Math.abs(x[1]))), H = 96, mid = H / 2, w = 300 / daily.length;
  const DF = new Intl.DateTimeFormat("ru-RU", { day: "numeric", month: "short", timeZone: "UTC" });
  return `<svg class="apo-days" viewBox="0 0 300 ${H}" preserveAspectRatio="none" role="img" aria-label="Итог по дням"><line x1="0" x2="300" y1="${mid}" y2="${mid}" stroke="rgba(235,224,255,.18)" stroke-width="1" vector-effect="non-scaling-stroke"/>
    ${daily.map(([t, v], i) => { const h = Math.max(1.2, Math.abs(v) / mx * (mid - 3)); return `<rect x="${(i * w + w * 0.12).toFixed(2)}" y="${(v >= 0 ? mid - h : mid).toFixed(1)}" width="${(w * 0.76).toFixed(2)}" height="${h.toFixed(1)}" rx="1" fill="${v >= 0 ? "#5ee7a0" : "#ff7186"}"><title>${DF.format(t * 1000)}: ${signedUsd(v)}</title></rect>`; }).join("")}</svg>`;
}

/** Draws the result curve of a period into the svg of #apo-curve at its real size. */
const MARK = { swap: ["⇄", "#a78bfa"], on: ["▶", "#5ee7a0"], off: ["II", "#ff7186"], pause: ["II", "#ff7186"], money: ["$", "#f5c96a"],
  win: ["+", "#5ee7a0"], loss: ["−", "#ff7186"], out: ["×", "#ff7186"] };
export function drawResultCurve(host, curve, since, marks = []) {
  const svg = host?.querySelector("svg");
  if (!svg) return;
  let pts = since ? curve.filter((p) => p[0] >= since) : curve.slice();
  if (since && curve.length) {
    const before = curve.filter((p) => p[0] < since).pop();
    if (before) pts = [[since, before[1]], ...pts];
  }
  const W = host.clientWidth || 600, H0 = host.clientHeight || 150;
  const shown = (marks || []).filter((m) => pts.length > 1 && m.t >= pts[0][0] && m.t <= pts[pts.length - 1][0]);
  const H = shown.length ? H0 - 22 : H0;   // 1.36: a row of flags under the curve
  svg.setAttribute("viewBox", `0 0 ${W} ${H0}`);
  if (pts.length < 2) { svg.innerHTML = `<text x="${W / 2}" y="${H / 2}" text-anchor="middle" fill="#9b91aa" font-size="13">Кривая появится после первых часов работы</text>`; return; }
  const base = since ? pts[0][1] : 0, vals = pts.map((p) => p[1] - base);
  const t0 = pts[0][0], t1 = pts[pts.length - 1][0] || t0 + 1;
  const lo = Math.min(0, ...vals), hi = Math.max(0, ...vals);
  const x = (t) => 4 + (t - t0) / (t1 - t0 || 1) * (W - 10), y = (v) => H - 10 - (v - lo) / (hi - lo || 1) * (H - 24);
  const path = pts.map((p, i) => (i ? "L" : "M") + x(p[0]).toFixed(1) + " " + y(vals[i]).toFixed(1)).join(" ");
  const last = vals[vals.length - 1], col = last >= 0 ? "#5ee7a0" : "#ff7186";
  svg.innerHTML = `<defs><linearGradient id="apo-cg" x1="0" x2="0" y1="0" y2="1"><stop offset="0" stop-color="${col}" stop-opacity=".28"/><stop offset="1" stop-color="${col}" stop-opacity="0"/></linearGradient></defs>
    <line x1="0" x2="${W}" y1="${y(0).toFixed(1)}" y2="${y(0).toFixed(1)}" stroke="rgba(235,224,255,.16)" stroke-dasharray="3 4"/>
    <path d="${path} L${x(t1).toFixed(1)} ${y(0).toFixed(1)} L${x(t0).toFixed(1)} ${y(0).toFixed(1)}Z" fill="url(#apo-cg)"/>
    <path d="${path}" fill="none" stroke="${col}" stroke-width="2.2" stroke-linejoin="round"/>
    <circle cx="${x(t1).toFixed(1)}" cy="${y(last).toFixed(1)}" r="4.5" fill="${col}" stroke="#0b0712" stroke-width="2"/>` + flagsSvg();
  // flags of what happened: close ones join into one with a number; a tap tells what it was (UI Lab 6, 1.36)
  function flagsSvg() {
    if (!shown.length) { host._marks = []; return ""; }
    const groups = [];
    for (const m of shown) {
      const px = x(m.t), g = groups[groups.length - 1];
      if (g && px - g.x < 20) g.items.push(m); else groups.push({ x: px, items: [m] });
    }
    host._marks = groups;
    const fy = H0 - 11;
    return groups.map((g, i) => {
      const [glyph, c] = MARK[g.items[g.items.length - 1].kind] || ["•", "#a78bfa"];
      return `<g class="apo-flag" data-flag="${i}" tabindex="0" role="button" aria-label="${g.items.length} ${g.items.length === 1 ? "событие" : "события"}: ${esc(g.items.map((m) => m.text).join("; ").slice(0, 160))}">
        <line x1="${g.x.toFixed(1)}" x2="${g.x.toFixed(1)}" y1="${(fy - 10).toFixed(1)}" y2="8" stroke="${c}" stroke-opacity=".28" stroke-dasharray="2 4"/>
        <circle cx="${g.x.toFixed(1)}" cy="${fy}" r="10" fill="#1b1429" stroke="${c}" stroke-width="2"/>
        <text x="${g.x.toFixed(1)}" y="${fy + 3.5}" text-anchor="middle" font-size="${g.items.length > 1 ? 10 : 10.5}" font-weight="800" fill="${c}">${g.items.length > 1 ? g.items.length : glyph}</text></g>`;
    }).join("");
  }
}
/** The texts of one flag of the curve as a small card next to it. */
export function showCurveFlag(host, i) {
  const g = host._marks?.[i];
  host.querySelector(".apo-pop")?.remove();
  if (!g) return;
  const DF = new Intl.DateTimeFormat("ru-RU", { day: "numeric", month: "short", hour: "2-digit", minute: "2-digit" });
  const pop = document.createElement("div");
  pop.className = "apo-pop";
  pop.setAttribute("role", "status");
  pop.innerHTML = g.items.slice(-5).reverse().map((m) => `<p><small>${DF.format(m.t * 1000)}</small>${esc(m.text)}</p>`).join("") + (g.items.length > 5 ? `<p class="muted">и ещё ${g.items.length - 5}</p>` : "");
  host.append(pop);
  pop.style.left = Math.max(0, Math.min(host.clientWidth - pop.offsetWidth, g.x - pop.offsetWidth / 2)) + "px";
}

// ------------------------------------------------------------------ K7: a bet opens into the whole screen (1.35)
/** Opens bet `b` from the ticket `from`: the card grows into a sheet with its details and folds back on close. */
export function betSheet(b, from, now) {
  const reduce = window.matchMedia?.("(prefers-reduced-motion: reduce)").matches;
  const until = untilText(b.end, now);
  const box = document.createElement("div");
  box.className = "apo-full";
  box.setAttribute("role", "dialog");
  box.setAttribute("aria-modal", "true");
  box.setAttribute("aria-label", b.title);
  const x = b.entry > 0 ? 1 / b.entry : null;
  box.innerHTML = `<div class="apf-in"><button type="button" class="icon-btn apf-x" aria-label="Закрыть">${icon("x", 18)}</button>
    <div class="apf-head">${thumb(b.image, 44)}<div><b>${esc(b.title)}</b><small><span class="apo-oc ${/^(no|нет)$/i.test(b.outcome) ? "no" : "yes"}">${esc(yesNo(b.outcome))}</span> ${esc(nameOf(b.player, b.wallet))}${b.leader_out ? ' · <span class="apo-flag">игрок вышел</span>' : ""}</small></div></div>
    <div class="apf-ring">${payRing(b.value, b.shares, 120)}<span><b>${b.shares > 0 && b.value != null ? Math.round(b.value / b.shares * 100) + "%" : "—"}</b><small>выплаты уже стоит</small></span></div>
    <dl class="apf-kv"><div><dt>Вход → сейчас</dt><dd>${cent(b.entry)} → ${cent(b.price)}</dd></div><div><dt>Ставка</dt><dd>${usd(b.cost)}</dd></div>
      <div><dt>Стоит сейчас</dt><dd class="${tone(b.result || 0)}">${b.value == null ? "—" : usd(b.value)} <small>${b.result == null ? "" : signedUsd(b.result)}</small></dd></div>
      <div><dt>При выигрыше</dt><dd>${usd(b.shares)}${x ? ` <small>×${x.toLocaleString("ru-RU", { maximumFractionDigits: 2 })}</small>` : ""}</dd></div>
      <div><dt>Итог</dt><dd>${["решается", "—", "сегодня", "завтра"].includes(until) ? until : "через " + until}</dd></div></dl>
    <div class="apf-chart"><svg aria-label="Цена за неделю"></svg></div>
    <a class="btn btn-primary btn-block" href="/event/${encodeURIComponent(b.event_slug)}">${icon("ext", 15)} Открыть рынок</a></div>`;
  document.body.append(box);
  const inner = box.querySelector(".apf-in");
  const flip = (a, z, back) => {
    if (reduce || !a || typeof inner.animate !== "function") return null;
    const r = inner.getBoundingClientRect();
    const frames = [{ transform: `translate(${a.left - r.left}px, ${a.top - r.top}px) scale(${a.width / r.width}, ${a.height / r.height})`, opacity: .6 }, { transform: "none", opacity: 1 }];
    return inner.animate(back ? frames.reverse() : frames, { duration: back ? 260 : 420, easing: back ? "cubic-bezier(.3, 0, .8, .15)" : "cubic-bezier(.05, .7, .1, 1)", fill: "both" });
  };
  const start = from?.getBoundingClientRect();
  requestAnimationFrame(() => box.classList.add("on"));
  flip(start, inner);
  let doneLayer = null;
  const close = () => {
    if (!box.isConnected || box.classList.contains("closing")) return;
    box.classList.add("closing");
    doneLayer?.();
    removeEventListener("keydown", onKey);
    box.classList.remove("on");
    const anim = from?.isConnected ? flip(from.getBoundingClientRect(), inner, true) : null;
    const done = () => { box.remove(); from?.focus?.({ preventScroll: true }); };
    if (anim) anim.onfinish = done; else done();
  };
  const onKey = (e) => { if (e.key === "Escape") close(); };
  addEventListener("keydown", onKey);
  // 1.43: pulled down, the sheet leaves at once (it has already slid away; no folding back into the card)
  sheetSwipe(inner, () => { doneLayer?.(); removeEventListener("keydown", onKey); box.remove(); from?.focus?.({ preventScroll: true }); });
  doneLayer = pushLayer(close);   // 1.45: the phone's back folds the bet back into its ticket
  box.addEventListener("click", (e) => { if (e.target === box || e.target.closest(".apf-x") || e.target.closest("a")) close(); });
  box.querySelector(".apf-x").focus({ preventScroll: true });
  // the price of the week, drawn at its real size
  if (b.token_id) api(`/api/prices?token=${encodeURIComponent(b.token_id)}&window=1w`).then((res) => {
    const pts = res?.data || res || [];
    const svg = box.querySelector(".apf-chart svg");
    if (!svg || !Array.isArray(pts) || pts.length < 2) { box.querySelector(".apf-chart")?.remove(); return; }
    const W = svg.parentElement.clientWidth || 300, H = svg.parentElement.clientHeight || 90;
    const ps = pts.map((p) => (Array.isArray(p) ? p : [p.t, p.p]));
    const lo = Math.min(...ps.map((p) => p[1])), hi = Math.max(...ps.map((p) => p[1]));
    const t0 = ps[0][0], t1 = ps[ps.length - 1][0] || t0 + 1;
    const X = (t) => 2 + (t - t0) / (t1 - t0 || 1) * (W - 4), Y = (v) => H - 6 - (v - lo) / (hi - lo || 1) * (H - 14);
    svg.setAttribute("viewBox", `0 0 ${W} ${H}`);
    const col = (b.price ?? 0) >= (b.entry ?? 0) ? "#5ee7a0" : "#ff7186";
    svg.innerHTML = `<path d="${ps.map((p, i) => (i ? "L" : "M") + X(p[0]).toFixed(1) + " " + Y(p[1]).toFixed(1)).join(" ")}" fill="none" stroke="${col}" stroke-width="2"/>`
      + (b.entry != null && b.entry >= lo && b.entry <= hi ? `<line x1="0" x2="${W}" y1="${Y(b.entry).toFixed(1)}" y2="${Y(b.entry).toFixed(1)}" stroke="rgba(235,224,255,.35)" stroke-dasharray="3 4"/><text x="${W - 4}" y="${(Y(b.entry) - 4).toFixed(1)}" text-anchor="end" fill="#b8afcf" font-size="11">вход ${cent(b.entry)}</text>` : "");
  }).catch(() => box.querySelector(".apf-chart")?.remove());
  return close;
}
