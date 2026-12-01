// Autopilot 2 (1.29.0): the pieces of the redesigned section. The bridge sits above every tab and answers
// "how much, what now, is it safe"; the overview draws the capital curve with the autopilot's decisions on it,
// the last day in four lines, the funnel of signals and each player's share of the result.
import { api, avatar, cents, dateTime, esc, icon, num, short, signedUsd, usd, withQuery } from "../core.js";

const playerName = (p) => p.name || short(p.wallet);
const DAY = 86400;
const money = (v) => usd(v, Math.abs(v) >= 1000 ? 0 : 2);
const signed = (v) => (v >= 0 ? "+" : "−") + money(Math.abs(v));

// ------------------------------------------------------------------ bridge
export function bridge(d) {
  const a = d.account, r = d.risk || {};
  const dd = r.updated && !r.data_paused ? r.drawdown_pct || 0 : null;
  const share = dd == null || !r.limit_pct ? 0 : Math.min(1, dd / r.limit_pct);
  const color = share < 0.6 ? "#5ee7a0" : share < 0.85 ? "#f5c96a" : "#ff7186";
  const len = 2 * Math.PI * 10;
  const playing = d.players.active.length;
  const state = !d.enabled ? ["off", "Выключен · новые копии не делаются"]
    : r.buy_paused ? ["wait", "Покупки на паузе · сопровождает открытые"]
    : ["live", `Работает · копирует ${playing} ${playing % 10 === 1 && playing !== 11 ? "игрока" : "игроков"}`];
  return `<section class="ap-bridge ${d.enabled ? "beam-on" : ""}"><i class="ap-beam" aria-hidden="true"></i>
    <span class="apb-orb">${icon("pilot", 22)}</span>
    <div class="apb-main"><h1>Автопилот</h1><span class="apb-state"><span class="dot ${state[0]}"></span><span class="ap-eyebrow">${state[1]}</span></span>
      <b data-roll="${esc(usd(a.total))}" data-head-figure>${usd(a.total)}</b></div>
    <div class="apb-kvs"><div class="apb-kv"><span>Сегодня</span><b class="${(a.day_change || 0) >= 0 ? "up" : "down"}">${signedUsd(a.day_change || 0)}</b></div>
    <div class="apb-kv apb-x"><span>За всё время</span><b class="${(a.profit || 0) >= 0 ? "up" : "down"}">${signedUsd(a.profit || 0)}</b></div>
    <div class="apb-kv apb-x" title="${esc(r.definition || "Падение капитала от пика без учёта пополнений и выводов")}"><span>Просадка</span>
      <b class="apb-risk"><svg width="24" height="24" viewBox="0 0 24 24" aria-hidden="true"><circle cx="12" cy="12" r="10" fill="none" stroke="rgba(255,255,255,.1)" stroke-width="3.5"/>
        <circle cx="12" cy="12" r="10" fill="none" stroke="${color}" stroke-width="3.5" stroke-linecap="round" stroke-dasharray="${len.toFixed(1)}" stroke-dashoffset="${(len * (1 - share)).toFixed(1)}" transform="rotate(-90 12 12)"/></svg>
        ${dd == null ? "ждём оценку" : `${num(dd, 1)}% из ${num(r.limit_pct)}%`}</b></div></div>
    <div class="ap-controls"><label class="toggle ap-switch"><input type="checkbox" id="ap-on" ${d.enabled ? "checked" : ""}><span></span><b>${d.enabled ? "Работает" : "Выключен"}</b></label>
      <button class="btn btn-sm" id="ap-settings" aria-label="Настроить">${icon("sliders", 15)}<span class="apb-lbl"> Настроить</span></button></div></section>`;
}

// The risk banner is only shown when something needs attention.
export function riskNeedsBanner(d, trialFull) {
  const r = d.risk;
  return !!r && (r.buy_paused || r.data_paused || r.drawdown_latched || trialFull);
}

// ------------------------------------------------------------------ capital curve with decisions on it
export function equitySvg(points, marks, { width = 640, height = 220 } = {}) {
  const pts = (points || []).filter((p) => p[1] != null);
  if (pts.length < 2) return '<div class="ap-empty-inline">История капитала появится после первых сделок.</div>';
  const W = width, H = height, L = 8, R = 62, T = 12, B = 22;
  const t0 = pts[0][0], t1 = pts[pts.length - 1][0];
  let lo = Math.min(...pts.map((p) => p[1])), hi = Math.max(...pts.map((p) => p[1]));
  if (hi - lo < 1) { lo -= 1; hi += 1; }
  const pad = (hi - lo) * 0.08; lo -= pad; hi += pad;
  const X = (t) => L + ((t - t0) / (t1 - t0 || 1)) * (W - L - R);
  const Y = (v) => T + (1 - (v - lo) / (hi - lo)) * (H - T - B);
  const line = pts.map((p) => `${X(p[0]).toFixed(1)},${Y(p[1]).toFixed(1)}`).join(" ");
  const up = pts[pts.length - 1][1] >= pts[0][1];
  const col = up ? "#5ee7a0" : "#ff7186";
  const valueAt = (t) => { let best = pts[0]; for (const p of pts) { if (p[0] <= t) best = p; else break; } return best[1]; };
  const ticks = [lo + pad, (lo + hi) / 2, hi - pad].map((v) => `<line x1="${L}" x2="${W - R + 4}" y1="${Y(v).toFixed(1)}" y2="${Y(v).toFixed(1)}" stroke="rgba(255,255,255,.06)"/>
    <text x="${W - R + 8}" y="${(Y(v) + 4).toFixed(1)}" font-size="11" fill="#9b91aa">${usd(v, v >= 1000 ? 0 : 2)}</text>`).join("");
  const dates = [t0, (t0 + t1) / 2, t1].map((t, i) => `<text x="${X(t).toFixed(1)}" y="${H - 6}" font-size="11" fill="#9b91aa" text-anchor="${["start", "middle", "end"][i]}">${new Date(t * 1000).toLocaleDateString("ru-RU", { day: "numeric", month: "short" })}</text>`).join("");
  const inside = (marks || []).filter((m) => m.at >= t0 && m.at <= t1).slice(0, 14);
  const mk = inside.map((m) => {
    const x = X(m.at), y = Y(valueAt(m.at));
    return `<g class="apc-mark" tabindex="0" data-tip="${esc(m.text)} · ${new Date(m.at * 1000).toLocaleDateString("ru-RU", { day: "numeric", month: "short" })}"><line x1="${x.toFixed(1)}" x2="${x.toFixed(1)}" y1="${y.toFixed(1)}" y2="${H - B}" stroke="rgba(245,201,106,.4)" stroke-dasharray="2 3"/>
      <circle cx="${x.toFixed(1)}" cy="${y.toFixed(1)}" r="6" fill="#f5c96a" stroke="#0b0712" stroke-width="2"/></g>`;
  }).join("");
  return `<svg class="apc-svg" viewBox="0 0 ${W} ${H}" width="100%" role="img" aria-label="Капитал автопилота"><defs><linearGradient id="apcg" x1="0" x2="0" y1="0" y2="1"><stop offset="0" stop-color="${col}" stop-opacity=".28"/><stop offset="1" stop-color="${col}" stop-opacity="0"/></linearGradient></defs>
    ${ticks}<polygon points="${X(t0).toFixed(1)},${H - B} ${line} ${X(t1).toFixed(1)},${H - B}" fill="url(#apcg)"/><polyline points="${line}" fill="none" stroke="${col}" stroke-width="2.4" stroke-linejoin="round"/>
    <circle cx="${X(t1).toFixed(1)}" cy="${Y(pts[pts.length - 1][1]).toFixed(1)}" r="4.5" fill="${col}"/>${mk}${dates}</svg>`;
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
  return `<div class="ap-reasons" role="list">${items.map(([k, v]) => `<${link ? "a" : "span"} role="listitem" ${link ? `href="${withQuery({ tab: "trades", view: null, status: "skipped", reason: k })}"` : ""} style="flex:${v.n};background:${v.color}" data-tip="${esc(k)}: ${num(v.n)}"></${link ? "a" : "span"}>`).join("")}</div>
    <div class="ap-legend">${items.map(([k, v]) => `<span><em style="background:${v.color}"></em>${esc(k)} · ${num(v.n)}</span>`).join("")}</div>`;
}
export function funnel(st) {
  const max = Math.max(1, st.total);
  const row = (label, n, color, hint) => `<div class="ap-fun" title="${esc(hint)}"><span>${label}</span><i style="width:${Math.max(2, (n / max) * 100).toFixed(1)}%;${color ? `background:${color}` : ""}"></i><b>${num(n)}</b></div>`;
  return `<div class="ap-funnel">${row("Сделки игроков", st.total, "", "Все сделки игроков из состава")}
    ${row("Скопировано", st.filled, "#5ee7a0", "Скопировали на виртуальный счёт")}
    ${st.waiting ? row("Ждут цену", st.waiting, "#f5c96a", "Лимитная заявка ждёт цену игрока") : ""}
    ${row("Пропущено", st.skipped, "#6b6478", "Не подошли под правила — причины ниже")}
    ${st.failed ? row("Ошибка", st.failed, "#ff7186", "Polymarket не ответил или заявка не исполнилась") : ""}</div>`;
}
const LOG_IC = { enable: ["play", "var(--green-bg)"], disable: ["pause", "rgba(255,255,255,.06)"], bench: ["users", "rgba(103,232,249,.16)"], promote: ["arrow", "rgba(159,122,234,.22)"],
  bootstrap: ["bolt", "rgba(159,122,234,.22)"], pass: ["check", "var(--green-bg)"], fail: ["x", "var(--red-bg)"], replace: ["swap", "rgba(245,201,106,.18)"],
  rotate: ["swap", "rgba(245,201,106,.18)"], retire: ["logout", "var(--red-bg)"], ban: ["ban", "var(--red-bg)"], unban: ["check", "var(--green-bg)"],
  pin: ["pin", "rgba(255,255,255,.06)"], unpin: ["pin", "rgba(255,255,255,.06)"], settings: ["sliders", "rgba(255,255,255,.06)"], manual: ["plus", "rgba(255,255,255,.06)"] };
// The bot's own phrases, said shorter: "в стартовом составе по истории (балл 53)" → "взят в состав: оценка 53".
export function humanLog(text) {
  return String(text || "")
    .replace(/0x([0-9a-f]{4})[0-9a-f]{32}([0-9a-f]{4})/gi, "0x$1…$2")
    .replace(/ — в стартовом составе по истории \(балл (\d+)\)/, ": взят в состав по истории, оценка $1")
    .replace(/: начато испытание \(балл (\d+)\)/, ": начато испытание, оценка $1")
    .replace(/\(балл (\d+)\)/g, "(оценка $1)");
}
export function digest(st, log, d) {
  const lines = [];
  if (st.total) lines.push(["trend", "var(--green-bg)", `Скопировано <b>${num(st.filled)}</b> из ${num(st.total)} сделок игроков${st.amount ? ` на <b>${money(st.amount)}</b>` : ""}`]);
  for (const r of log.slice(0, 3)) lines.push([...(LOG_IC[r.kind] || ["info", "rgba(255,255,255,.06)"]), esc(humanLog(r.text))]);
  if (d.risk?.buy_paused) lines.push(["pause", "var(--red-bg)", "Новые покупки на паузе: " + esc(d.risk.reason || "сработал предел риска")]);
  if (!lines.length) return '<div class="ap-empty-inline">За сутки ничего не произошло: игроки не торговали.</div>';
  return `<div class="ap-digest">${lines.map(([ic, bg, t]) => `<div><span class="ic" style="background:${bg}">${icon(ic, 13)}</span><span>${t}</span></div>`).join("")}</div>`;
}

// ------------------------------------------------------------------ contribution of players
export function contributions(players, copiesOf) {
  const rows = players.map((c) => ({ c, v: copiesOf(c)?.pnl })).filter((x) => x.v != null && Math.abs(x.v) >= 0.005).sort((a, b) => b.v - a.v);
  if (!rows.length) return '<div class="ap-empty-inline">Результатов копий пока нет: ни одна копия ещё не закрыта и не переоценена.</div>';
  const m = Math.max(...rows.map((x) => Math.abs(x.v)));
  return `<div class="ap-contrib">${rows.slice(0, 10).map(({ c, v }) => `<a href="/traders/${c.wallet}" data-key="${c.wallet}">
    <span class="nm">${avatar(c.wallet, c.image, c.name, 22)}<span>${esc(playerName(c))}</span></span>
    <span class="neg">${v < 0 ? `<i style="width:${((-v / m) * 100).toFixed(1)}%"></i>` : ""}</span><span class="pos">${v > 0 ? `<i style="width:${((v / m) * 100).toFixed(1)}%"></i>` : ""}</span>
    <b class="${v >= 0 ? "up" : "down"}">${signed(v)}</b></a>`).join("")}</div>`;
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
    return `${sep}<details class="apj" data-key="${r.id ?? r.at + ":" + r.kind}"><summary><span class="ic" style="background:${bg}">${icon(ic, 13)}</span><span>${esc(humanLog(r.text))}</span><time title="${dateTime(r.at)}">${HM.format(r.at * 1000)}</time></summary>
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

// ------------------------------------------------------------------ results by day
export function dayBars(points) {
  const pts = (points || []).filter((p) => p[1] != null);
  if (pts.length < 3) return '<div class="ap-empty-inline">Результат по дням появится через несколько дней работы.</div>';
  const byDay = new Map();
  for (const [t, v] of pts) byDay.set(Math.floor(t / DAY), v);
  const daysList = [...byDay.entries()].sort((a, b) => a[0] - b[0]);
  const diffs = daysList.slice(1).map(([k, v], i) => [k, v - daysList[i][1]]).slice(-30);
  if (!diffs.length) return '<div class="ap-empty-inline">Нужно хотя бы два дня истории.</div>';
  const m = Math.max(0.01, ...diffs.map(([, v]) => Math.abs(v)));
  const W = 600, H = 120, w = W / diffs.length;
  const best = diffs.reduce((a, b) => (b[1] > a[1] ? b : a)), worst = diffs.reduce((a, b) => (b[1] < a[1] ? b : a));
  return `<svg viewBox="0 0 ${W} ${H}" width="100%" role="img" aria-label="Результат по дням"><line x1="0" x2="${W}" y1="${H / 2}" y2="${H / 2}" stroke="rgba(255,255,255,.15)"/>
    ${diffs.map(([k, v], i) => { const h = (Math.abs(v) / m) * (H / 2 - 6) + 1; return `<rect x="${(i * w + 1.5).toFixed(1)}" width="${Math.max(1, w - 3).toFixed(1)}" y="${(v >= 0 ? H / 2 - h : H / 2).toFixed(1)}" height="${h.toFixed(1)}" rx="2" fill="${v >= 0 ? "#5ee7a0" : "#ff7186"}" data-tip="${DAY_FMT.format(k * DAY * 1000)}: ${signed(v)}"/>`; }).join("")}</svg>
    <div class="row-between small"><span class="muted">${DAY_FMT.format(diffs[0][0] * DAY * 1000)}</span><span>лучший день <b class="up">${signed(best[1])}</b> · худший <b class="down">${signed(worst[1])}</b></span><span class="muted">${DAY_FMT.format(diffs[diffs.length - 1][0] * DAY * 1000)}</span></div>
    <p class="muted small">Изменение стоимости счёта за день, включая пополнения и выводы в этот день.</p>`;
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
