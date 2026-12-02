// Trader profile (1.28.0). The head answers three questions at a glance: how much the player made (all time and
// lately), how often they win, what they have in play now — and Nebula's verdict on copying them. Tabs below:
// Overview (result chart), Bets (open and closed: staked, worth now, pays if it wins), Categories, Trades.
//
// One vocabulary everywhere a bet is shown:
//   Поставлено   — what the shares cost the player (entry price × shares)
//   Стоит сейчас — what they are worth at the current price
//   При выигрыше — what they pay if the outcome wins ($1 a share) and how many times the stake that is
//   Получено / Итог — for a closed bet: what came back, and the difference to the stake
import { modal, hint, agoHtml } from "../core.js";
import { toolbar } from "../ui-nav.js";
import { $, ago, api, avatar, CATEGORY_NAMES, cents, compact, dateTime, errorBox, esc, go, icon, num, route, short, signedUsd, starBtn,
  state, tagChips, thumb, toast, unwrap, usd, withQuery, shares as fmtShares, pageScope, minibar } from "../core.js";
import { lineChart } from "../chart.js";
import { patchHTML } from "../dom-update.js";
import { ring, wonLost } from "./traders.js";

const TABS = [["chart", "Обзор", "chart"], ["positions", "Ставки", "wallet"], ["categories", "Категории", "tag"], ["trades", "Сделки", "trend"]];
const info = (t) => `<span class="info" title="${esc(t)}">${icon("info", 13)}</span>`;
const money = (v) => usd(v, Math.abs(v) >= 1000 ? 0 : 2);
const signed = (v) => (v >= 0 ? "+" : "−") + money(Math.abs(v));
const times = (x) => "×" + x.toLocaleString("ru-RU", { maximumFractionDigits: x >= 10 ? 0 : 1 });
const yesNoWord = (s) => ({ yes: "Да", no: "Нет" })[String(s || "").toLowerCase()] || s;
const outcomePill = (o) => `<span class="pill ${String(o).toLowerCase() === "no" ? "pill-red" : "pill-green"}">${esc(yesNoWord(o))}</span>`;

export async function traderPage(main, wallet) {
  const scope = pageScope(main);
  const $ = (selector) => main.querySelector(selector);
  wallet = wallet.toLowerCase();
  const q = route().q;
  const tab = TABS.some((t) => t[0] === q.get("tab")) ? q.get("tab") : "chart";
  main.innerHTML = `<nav class="nb-breadcrumb" aria-label="Навигация по игрокам"><a href="/traders">Трейдеры</a><details class="crumb-sib"><summary aria-label="Соседние разделы">▾</summary><div>${[["", "Рейтинг"], ["pnl_15d", "В форме"], ["score", "Для копирования"], ["networth", "Киты"]].map(([k, l]) => `<a href="/traders${k ? "?sort=" + k : ""}">${l}</a>`).join("")}</div></details><span>/</span><span>Профиль</span></nav>
    <div class="tp"><section class="tp-hero" id="pside"><div class="sk-block tall"></div></section>
    <nav class="tabs p-tabs" aria-label="Разделы профиля" data-swipe-tabs>${TABS.map(([k, l, ic]) =>
      `<a href="${withQuery({ tab: k === "chart" ? null : k, cursor: null, status: null, sort: null, title: null })}" class="${tab === k ? "cur" : ""}" data-keep-scroll>${icon(ic, 15)} ${l}</a>`).join("")}</nav>
    <div id="ptab" data-swipe-pane></div></div>`;
  const host = $("#ptab"), refreshers = [];
  if (tab === "chart") chartTab(host, wallet);
  else if (tab === "positions") positionsTab(host, wallet, refreshers);
  else if (tab === "categories") categoriesTab(host, wallet, refreshers);
  else tradesTab(host, wallet, refreshers);
  scope.refresh(() => Promise.allSettled([
    api("/api/trader?wallet=" + wallet, undefined, { signal: scope.signal }).then((fresh) => { if (scope.active()) hero(main, fresh); }),
    ...refreshers.map((refresh) => refresh()),
  ]));
  let data;
  try {
    data = await api("/api/trader?wallet=" + wallet, undefined, { signal: scope.signal });
    if (!scope.active()) return;
  } catch (e) {
    if (!scope.active()) return;
    $("#pside").innerHTML = errorBox(e);
    return;
  }
  hero(main, data);
  verdict(main, wallet, data);
  // 1.35: copy and the star float above the dock on a phone (UI Lab 5, N5)
  toolbar(scope, [{ cls: "primary", html: `${icon("copy", 16)} Копировать`, href: `/copy-trading/new?leader=${wallet}` },
    { cls: "round", aria: "В избранное", html: icon("star", 18), onClick: () => main.querySelector(".tp-actions .star-btn")?.click() }]);
}

// ------------------------------------------------------------------ head
function hero(main, d) {
  const $ = (selector) => main.querySelector(selector);
  const s = d.stats || {};
  const name = s.name && !/^0x[0-9a-f]{16,}/i.test(s.name) ? s.name : short(d.wallet);
  document.title = name + " · Nebula";
  const pnl = d.profile?.pnl ?? d.overall?.pnl ?? s.pnl ?? 0;
  const ready = s.stats_at != null;
  const calc = '<span class="calc">считается</span>';
  const since = d.profile?.join_date || s.join_date;
  const MONTHS = ["января", "февраля", "марта", "апреля", "мая", "июня", "июля", "августа", "сентября", "октября", "ноября", "декабря"];
  const sinceTxt = since ? `${MONTHS[new Date(since * 1000).getMonth()]} ${new Date(since * 1000).getFullYear()}` : "";
  const inPlay = d.networth ?? s.networth;
  const tags = (s.tags || []).slice(0, 3);
  const streak = s.streak;
  const ps = d.pstats, settled = ps?.all?.n;
  const html = `
    <div class="tp-id">${avatar(d.wallet, s.image, name, 64)}<div class="tp-who">
      <h1>${esc(name)}${d.overall?.rank && d.overall.rank <= 100 ? ` <span class="rank-chip">#${num(d.overall.rank)}</span>` : ""}</h1>
      <div class="tp-sub"><button class="p-address" data-copy="${d.wallet}" title="Скопировать адрес">${name === short(d.wallet) ? "Скопировать адрес" : short(d.wallet)} ${icon("copy", 12)}</button>
        ${sinceTxt ? `<span>на Polymarket с ${esc(sinceTxt)}</span>` : ""}${d.scout?.kind_label ? `<span class="tp-kind">${esc(d.scout.kind_label)}</span>` : ""}${tags.length ? tagChips(tags) : ""}</div></div>
      <div class="tp-actions"><a class="btn btn-primary" href="/copy-trading/new?leader=${d.wallet}">${icon("copy", 15)} Копировать</a>
        ${starBtn("trader", d.wallet, name, s.image, true).replace("star-btn", "star-btn btn")}
        <button type="button" class="btn" data-compare>${icon("swap", 15)} Сравнить</button>
        <a class="btn icon-only" href="https://polymarket.com/profile/${d.wallet}" target="_blank" rel="noopener noreferrer" title="Открыть на Polymarket" aria-label="Открыть на Polymarket">${icon("ext", 15)}</a></div></div>
    <div class="tp-figs">
      <article class="tp-fig tp-main"><span>${pnl >= 0 ? "Заработал" : "Потерял"} за всё время</span>
        <b class="${pnl >= 0 ? "up" : "down"}" data-head-figure data-roll="${esc(signedUsd(pnl, Math.abs(pnl) >= 1e5 ? 0 : 2))}">${signedUsd(pnl, Math.abs(pnl) >= 1e5 ? 0 : 2)}</b>
        ${ready && s.gains != null ? `${wonLost(s.gains, s.losses)}<small><span class="up">выиграно +${compact(s.gains).slice(1)}</span> · <span class="down">проиграно −${compact(Math.abs(s.losses)).slice(1)}</span></small>` : `<small>${ready ? "" : "статистика считается"}</small>`}</article>
      <article class="tp-fig"><span>За 15 дней ${info("Изменение результата за последние 15 дней")}</span>
        ${ready ? (s.pnl_15d ? `<b class="${s.pnl_15d >= 0 ? "up" : "down"}">${signed(s.pnl_15d)}</b><small>${s.pct_15d != null ? `${s.pct_15d >= 0 ? "+" : ""}${s.pct_15d.toFixed(1).replace(".", ",")}% к капиталу` : "форма сейчас"}</small>` : '<b class="muted">0</b><small>за 15 дней без изменений</small>') : calc}</article>
      <article class="tp-fig tp-ringfig"><span>Выигрыши ${info("Доля ставок, закрытых в плюс")}</span>
        ${ready && s.win_rate != null ? `<div>${ring(s.win_rate / 100, Math.round(s.win_rate) + "%", { size: 54 })}<small>${num(s.wins)} из ${num(settled ?? s.positions)}${s.partial ? "+" : ""} решённых</small></div>` : calc}</article>
      <article class="tp-fig"><span>Сейчас в игре ${info("Сколько стоят открытые ставки по текущим ценам")}</span>
        ${inPlay > 0.5 ? `<b>${money(inPlay)}</b><small>${ready ? num(s.active) + " открытых ставок · " : ""}<a href="${withQuery({ tab: "positions", status: null })}" data-keep-scroll>смотреть</a></small>` : '<b class="muted">$0</b><small>сейчас ставок нет</small>'}</article>
    </div>
    ${statsBlock(d)}`;
  const keep = $(".tp-verdict")?.outerHTML || "";
  patchHTML($("#pside"), html + keep, { preserve: [".tp-verdict"] });
  $("[data-compare]").onclick = () => compareDialog(d);
}

// ------------------------------------------------------------------ the trader's own statistics (1.34.0)
// Three cards in the manner of the trader pages of Binance, Bybit and eToro: result, quality, how they play.
const STAT_HINTS = {
  roi: "Прибыль всех ставок к деньгам, вложенным в них. Открытые ставки — по цене рынка.",
  pf: "Сумма выигрышей к сумме проигрышей. Больше 1 — трейдер в плюсе.",
  dd: "Самое большое падение итога от лучшего значения до следующего дна.",
  months: "Сколько из последних месяцев итог вырос.",
  entry: "Средняя цена, по которой трейдер покупает исходы. Около 90¢ — ставит на почти решённое.",
  hold: "Сколько дней в середине проходит от первой покупки до закрытия ставки.",
};
function statsBlock(d) {
  const ps = d.pstats, h = d.history, s = d.stats || {}, prof = d.profile || {};
  if (!ps && !h) return "";
  const pct = (v) => (v == null ? "—" : (v > 0 ? "+" : v < 0 ? "−" : "") + Math.abs(v * 100).toLocaleString("ru-RU", { maximumFractionDigits: 1 }) + "%");
  const usd0 = (v) => (v == null ? "—" : (v < 0 ? "−" : "") + "$" + Math.abs(v).toLocaleString("ru-RU", { maximumFractionDigits: 0 }));
  const sgn = (v) => (v == null ? "—" : (v > 0 ? "+" : "") + usd0(v));
  const cls = (v) => (v > 0 ? "up" : v < 0 ? "down" : "");
  const pf = s.gains && s.losses ? s.gains / Math.abs(s.losses) : null;
  const row = (k, v, c = "", q = "") => `<div><dt>${k}${q ? " " + hint(q) : ""}</dt><dd class="${c}">${v}</dd></div>`;
  const best = ps?.best ?? prof.biggest_win;
  return `<div class="tp-stats" aria-label="Статистика трейдера">
    <section><h3>Результат</h3><dl>
      ${row("ROI · всё время", pct(ps?.roi_all), cls(ps?.roi_all), STAT_HINTS.roi)}
      ${row("Лучшая ставка", sgn(best), cls(best))}
      ${row("Худшая ставка", sgn(ps?.worst), cls(ps?.worst))}
      ${row("Объём · всё время", prof.volume != null ? compact(prof.volume) : "—")}
      ${d.overall?.rank ? row("Место в рейтинге", "#" + num(d.overall.rank)) : ""}</dl></section>
    <section><h3>Качество</h3><dl>
      ${row("Победы", ps?.all?.n ? `${Math.round(ps.all.wins / ps.all.n * 100)}% · ${num(ps.all.wins)} из ${num(ps.all.n)}` : "—")}
      ${row("Выигрыш к проигрышу", pf == null ? "—" : "×" + pf.toLocaleString("ru-RU", { maximumFractionDigits: 2 }), pf == null ? "" : pf >= 1 ? "up" : "down", STAT_HINTS.pf)}
      ${row("Макс. спад", h?.max_dd == null ? "—" : usd0(h.max_dd), h?.max_dd < 0 ? "down" : "", STAT_HINTS.dd)}
      ${row("Месяцев в плюс", h?.months ? `${num(h.months_up)} из ${num(h.months)}` : "—", "", STAT_HINTS.months)}
      ${row("Средняя цена входа", ps?.avg_entry == null ? "—" : Math.round(ps.avg_entry * 100) + "¢", "", STAT_HINTS.entry)}</dl></section>
    <section><h3>Как играет</h3><dl>
      ${row("Ставок в неделю", ps?.per_week == null ? "—" : "≈ " + num(ps.per_week, ps.per_week < 10 ? 1 : 0))}
      ${row("Средняя ставка", ps?.avg_bet == null ? "—" : usd0(ps.avg_bet))}
      ${row("Держит ставку", ps?.hold_days == null ? "—" : "≈ " + num(ps.hold_days, ps.hold_days < 3 ? 1 : 0) + " дн.", "", STAT_HINTS.hold)}
      ${row("Последняя сделка", ps?.last ? agoHtml(ps.last) : "—")}
      ${s.join_date || prof.join_date ? row("На Polymarket с", new Intl.DateTimeFormat("ru-RU", { month: "long", year: "numeric" }).format((s.join_date || prof.join_date) * 1000)) : ""}</dl></section></div>`;
}

// ------------------------------------------------------------------ Nebula's verdict on copying
async function verdict(main, wallet, d) {
  const scope = pageScope(main);
  const side = main.querySelector("#pside");
  if (!scope.active() || !side) return;
  const sc = d.scout;
  let p = null;
  if (state.user) {
    try { p = await api("/api/autopilot/player?wallet=" + wallet, undefined, { signal: scope.signal }); } catch { /* public part is enough */ }
    if (!scope.active() || !side.isConnected) return;
  }
  const states = { active: ["В составе автопилота", "badge-green"], bench: ["На скамейке", "badge-gold"],
    retired: ["Выбыл из автопилота", "badge-gray"], banned: ["Исключён", "badge-red"] };
  const st = p?.card ? states[p.card.state] : null;
  const m = p?.metrics, v = p?.verdict;
  const score = v?.score ?? sc?.score;
  const wr = m?.wr ?? sc?.wr, n = m?.n ?? sc?.n, wins = m?.wins ?? sc?.wins, roi = m?.roi ?? sc?.roi;
  const tone = score == null ? "" : score >= 60 ? "good" : score >= 40 ? "mid" : "low";
  const line = !sc && !m ? "Nebula ещё не проверяла этого игрока."
    : v ? (v.passed ? "Подходит для копирования по вашим настройкам автопилота." : `Не подходит: ${esc(v.failed.slice(0, 2).join(", ").toLowerCase())}.`)
    : score >= 60 ? "Сильный кандидат для копирования." : score >= 40 ? "Средний кандидат: смотрите на форму и категории." : "Слабый кандидат для копирования.";
  const html = `<aside class="tp-verdict ${tone}" aria-label="Оценка Nebula">
    <div class="tpv-score">${score != null ? ring(score / 100, Math.round(score), { size: 64, tone: tone === "good" ? "var(--green)" : tone === "mid" ? "var(--gold)" : "#8b84a0" }) : ring(null, "", { size: 64 })}</div>
    <div class="tpv-body"><div class="tpv-head"><b>Оценка Nebula</b>${st ? `<span class="badge ${st[1]}">${st[0]}</span>` : ""}${v ? `<span class="badge ${v.passed ? "badge-green" : "badge-gray"}">${v.passed ? "проходит отбор" : "не проходит"}</span>` : ""}</div>
      <p>${line}</p>
      ${n ? `<p class="tpv-facts"><span>Копии его ставок за 180 дней: <b>${num(wins)} из ${num(n)}</b> в плюс${wr != null ? ` (${Math.round(wr * 100)}%)` : ""}</span>${roi != null ? `<span>отдача на ставку <b class="${roi >= 0 ? "up" : "down"}">${roi >= 0 ? "+" : ""}${(roi * 100).toFixed(1).replace(".", ",")}%</b></span>` : ""}</p>` : ""}
      ${n && roi != null ? `<div class="tpv-whatif"><label>Если бы копировали по <b id="wif-a">$20</b> на ставку<input type="range" id="wif" min="5" max="100" step="5" value="20" aria-label="Сумма копии"></label>
        <span>за 180 дней ≈ <b id="wif-r" class="${roi >= 0 ? "up" : "down"}"></b> <small class="muted">${num(n)} копий, комиссия учтена</small></span></div>` : ""}
      ${!state.user ? '<p class="muted small">Войдите, чтобы автопилот проверил игрока под ваши настройки.</p>' : ""}</div>
    <div class="tpv-actions">${m ? '<button class="btn btn-sm" id="ap-why">Почему так</button>' : ""}${state.user ? (!p?.card ? '<button class="btn btn-sm" id="ap-bench">На скамейку</button>' : ["banned", "retired"].includes(p.card.state) ? '<button class="btn btn-sm btn-primary" id="ap-restore">Вернуть в состав</button>' : '<a class="btn btn-sm" href="/autopilot">Автопилот</a>') : ""}</div></aside>`;
  side.querySelector(".tp-verdict")?.remove();
  side.insertAdjacentHTML("beforeend", html);
  const wif = side.querySelector("#wif");
  if (wif) {
    const upd = () => {
      const a = Number(wif.value), v = a * n * roi;
      side.querySelector("#wif-a").textContent = "$" + a;
      side.querySelector("#wif-r").textContent = (v >= 0 ? "+" : "−") + "$" + Math.abs(Math.round(v)).toLocaleString("ru-RU");
    };
    wif.oninput = upd;
    upd();
  }
  side.querySelector("#ap-why")?.addEventListener("click", async () => {
    try {
      const { playerDialog } = await import("./autopilot-player.js");
      if (scope.active()) await playerDialog(wallet, main);
    } catch (err) { if (scope.active()) toast(err.message, "bad"); }
  });
  side.querySelector("#ap-restore")?.addEventListener("click", async (e) => {
    e.currentTarget.disabled = true;
    try {
      const res = await api("/api/autopilot/action", { wallet, action: "restore" });
      toast(res?.card?.state === "active" ? "Игрок вернулся в состав автопилота" : "Состав заполнен: игрок на скамейке, войдёт после испытания");
      if (scope.active()) verdict(main, wallet, d);
    } catch (err) {
      toast(err.message, "bad");
      e.currentTarget.disabled = false;
    }
  });
  side.querySelector("#ap-bench")?.addEventListener("click", async () => {
    try {
      await api("/api/autopilot/action", { wallet, action: "bench" });
      toast("Игрок на скамейке автопилота: начато испытание");
      if (scope.active()) verdict(main, wallet, d);
    } catch (err) {
      toast(err.message, "bad");
    }
  });
}

// ------------------------------------------------------------------ Overview: result chart
async function chartTab(host, wallet) {
  const scope = pageScope(host);
  let chart = null;
  scope.onDispose(() => chart?.destroy());
  const $ = (selector) => host.querySelector(selector);
  const q = route().q;
  const series = q.get("series") === "realized" ? "realized" : "total";
  const win = ["7d", "1m", "3m", "ytd", "1y", "max"].includes(q.get("w")) ? q.get("w") : "max";
  host.innerHTML = `<section class="tp-card"><div class="chart-tools"><div class="seg">${[["total", "Весь результат"], ["realized", "Только закрытые"]].map(([k, l]) =>
    `<a href="${withQuery({ series: k === "total" ? null : k })}" class="${series === k ? "cur" : ""}" data-keep-scroll>${l}</a>`).join("")}</div>
    <div class="seg">${[["7d", "7Д"], ["1m", "1М"], ["3m", "3М"], ["ytd", String(new Date().getFullYear())], ["1y", "1Г"], ["max", "Всё"]].map(([k, l]) =>
      `<a href="${withQuery({ w: k === "max" ? null : k })}" class="${win === k ? "cur" : ""}" data-keep-scroll>${l}</a>`).join("")}</div></div>
    <div id="pplot" class="pplot"></div><div id="returns"></div></section>`;
  const monthly = api(`/api/trader/pnl?wallet=${wallet}&window=1m`, undefined, { signal: scope.signal }).then(unwrap).catch(() => []);
  try {
    let pts = unwrap(await api(`/api/trader/pnl?wallet=${wallet}&window=${win}`, undefined, { signal: scope.signal }));
    if (!scope.active()) return;
    const now = Date.now() / 1000;
    const since = { "3m": now - 92 * 86400, "1y": now - 366 * 86400, ytd: Date.UTC(new Date().getUTCFullYear(), 0, 1) / 1000 }[win];
    if (since) pts = pts.filter((p) => p.t >= since);
    const key = series === "realized" ? "realized" : "pnl";
    const line = pts.filter((p) => p[key] != null);
    const up = line.length < 2 || line[line.length - 1][key] >= line[0][key];
    chart?.destroy();
    chart = lineChart($("#pplot"), [{ name: series === "realized" ? "Закрытые ставки" : "Результат", color: up ? "#5ee7a0" : "#ff7186", area: true,
      points: line.map((p) => [p.t, p[key]]) }], { unit: "$", height: 300, intraday: win === "7d", empty: "Истории результата нет" });
    $("#returns").insertAdjacentHTML("beforebegin", '<div id="dd-host"></div>');
    $("#dd-host").innerHTML = drawdownSvg(line.map((p) => p[key]));
    const all = (await monthly).filter((p) => p.pnl != null);
    if (!scope.active()) return;
    const last = all[all.length - 1];
    const change = (days) => {
      if (!last) return null;
      const older = all.filter((p) => p.t <= last.t - days * 86400);
      return last.pnl - (older.length ? older[older.length - 1] : all[0]).pnl;
    };
    $("#returns").innerHTML = `<div class="tp-ribbon"><span class="tp-ribbon-k">Изменение за</span>${[[2, "2 дня"], [7, "неделю"], [14, "2 недели"], [30, "месяц"]].map(([d, l]) => {
      const v = change(d);
      const zero = v == null || Math.abs(v) < 0.5;
      return `<div><span>${l}</span><b class="${zero ? "muted" : v > 0 ? "up" : "down"}">${zero ? "без изменений" : signed(v)}</b></div>`;
    }).join("")}</div>`;
  } catch (e) {
    if (!scope.active()) return;
    $("#pplot").innerHTML = errorBox(e, false);
  }
}

// ------------------------------------------------------------------ Bets
// The price line of a bet: 0…$1, a mark where the player came in, the fill up to the price now.
function priceTrack(entry, now) {
  if (entry == null || now == null) return "";
  const e = Math.max(0, Math.min(1, entry)), n = Math.max(0, Math.min(1, now));
  return `<span class="tp-track ${n >= e ? "up" : "down"}" title="Вход ${cents(entry)} → сейчас ${cents(now)} (выплата $1)"><i style="width:${(n * 100).toFixed(1)}%"></i><em style="left:${(e * 100).toFixed(1)}%"></em></span>`;
}
export function betFigures(r, open) {
  const shares = open ? r.current_size || 0 : r.total_size || 0;
  const stake = open ? (r.total_cost_usdc ?? (r.avg_price || 0) * shares) : (r.avg_price || 0) * shares;
  if (open) {
    const value = r.current_value || 0;
    // a market already decided but not yet paid out stays "open": say so instead of promising a payout
    const fate = r.current_price >= 0.995 ? "won" : r.current_price != null && r.current_price <= 0.005 ? "lost" : "live";
    const payout = fate === "lost" ? 0 : shares;
    return { shares, stake, value, delta: value - stake, payout, fate, x: stake > 0 && payout ? payout / stake : null, realized: r.realized_pnl || 0 };
  }
  const result = r.total_pnl ?? r.realized_pnl ?? 0;
  const back = Math.max(0, stake + result);
  const fate = r.current_price >= 0.99 ? "won" : r.current_price <= 0.01 ? "lost" : "sold";
  return { shares, stake, back, result, fate, pct: stake > 0 ? result / stake : null };
}

async function positionsTab(host, wallet, refreshers) {
  const scope = pageScope(host);
  const $ = (selector) => host.querySelector(selector);
  const q = route().q;
  const status = q.get("status") === "closed" ? "CLOSED" : "OPEN";
  const open = status === "OPEN";
  const sort = ["CURRENT_VALUE", "TOTAL_PNL", "TIMESTAMP"].includes(q.get("sort")) ? q.get("sort") : open ? "CURRENT_VALUE" : "TIMESTAMP";
  host.innerHTML = `<div class="tp-bar-row"><div class="seg">${[["open", "Открытые"], ["closed", "Закрытые"]].map(([k, l]) =>
      `<a href="${withQuery({ status: k === "open" ? null : k, sort: null })}" class="${(k === "open") === open ? "cur" : ""}" data-keep-scroll>${l}</a>`).join("")}</div>
    <label class="search-mini">${icon("search", 14)}<input type="search" id="pos-title" placeholder="Найти рынок" value="${esc(q.get("title") || "")}" aria-label="Найти рынок"></label>
    <label class="field-sm tp-sort">Сначала<select id="pos-sort"><option value="CURRENT_VALUE">${open ? "дорогие сейчас" : "крупные"}</option><option value="TOTAL_PNL">прибыльные</option><option value="TIMESTAMP">новые</option></select></label></div>
    <div class="tp-sum" id="pos-summary"></div>
    <div id="pos-table"><div class="sk-rows"></div></div><div class="center"><button class="btn" id="pos-more" hidden>Показать ещё</button></div>`;
  $("#pos-sort").value = sort;
  $("#pos-sort").onchange = (e) => go(withQuery({ sort: e.target.value }));
  let t = 0;
  scope.onDispose(() => clearTimeout(t));
  $("#pos-title").oninput = (e) => {
    clearTimeout(t);
    t = setTimeout(() => go(withQuery({ title: e.target.value.trim() || null })), 450);
  };
  let rows = [], cursor = "", loading = false;
  const url = (c = "") => `/api/trader/positions?wallet=${wallet}&status=${status}&sort=${sort}&limit=50&cursor=${encodeURIComponent(c)}&title=${encodeURIComponent(q.get("title") || "")}`;
  async function load() {
    if (loading || !scope.active()) return;
    loading = true;
    $("#pos-more").disabled = true;
    try {
      const res = unwrap(await api(url(cursor)));
      if (!scope.active()) return;
      rows = rows.concat(res.rows);
      cursor = res.next || "";
      $("#pos-more").hidden = !cursor;
      draw();
    } catch (e) {
      if (scope.active()) $("#pos-table").innerHTML = errorBox(e, false);
    } finally {
      loading = false;
      $("#pos-more").disabled = false;
    }
  }
  function draw() {
    if (!rows.length) {
      patchHTML($("#pos-table"), `<div class="empty-box tp-empty"><b>${open ? "Открытых ставок нет" : "Закрытых ставок нет"}</b><p>${q.get("title") ? "Попробуйте другое название рынка." : open ? "Сейчас игрок ни на что не ставит." : "История закрытых ставок пуста."}</p></div>`);
      patchHTML($("#pos-summary"), "");
      return;
    }
    const figs = rows.map((r) => [r, betFigures(r, open)]);
    const sum = figs.reduce((a, [, f]) => {
      a.stake += f.stake;
      if (open) { a.value += f.value; a.payout += f.payout; } else { a.back += f.back; a.result += f.result; if (f.fate === "won") a.won++; }
      return a;
    }, { stake: 0, value: 0, payout: 0, back: 0, result: 0, won: 0 });
    const lead = `${num(rows.length)}${cursor ? "+" : ""} ${open ? "открытых" : "закрытых"}`;
    patchHTML($("#pos-summary"), open
      ? `<article><span>Поставлено</span><b>${money(sum.stake)}</b><small>${lead}</small></article>
        <article><span>Стоит сейчас</span><b>${money(sum.value)}</b><small class="${sum.value - sum.stake >= 0 ? "up" : "down"}">${signed(sum.value - sum.stake)} к поставленному</small></article>
        <article class="win"><span>При выигрыше</span><b>${money(sum.payout)}</b><small>если сыграют все нерешённые исходы${sum.stake > 0 && sum.payout ? " · " + times(sum.payout / sum.stake) : ""}</small></article>`
      : `<article><span>Поставлено</span><b>${money(sum.stake)}</b><small>${lead}</small></article>
        <article><span>Получено</span><b>${money(sum.back)}</b><small>${num(sum.won)} из ${num(rows.length)} сыграли</small></article>
        <article class="${sum.result >= 0 ? "win" : "loss"}"><span>Итог</span><b class="${sum.result >= 0 ? "up" : "down"}">${signed(sum.result)}</b><small>${sum.stake > 0 ? `${sum.result >= 0 ? "+" : "−"}${Math.abs((sum.result / sum.stake) * 100).toFixed(1).replace(".", ",")}% к поставленному` : ""}</small></article>`);
    const hist = entryHist(rows);
    patchHTML($("#pos-table"), `${hist}<div class="tp-bets" role="list">${figs.map(([r, f]) => {
      const key = r.token_id || r.condition_id + ":" + r.outcome_index;
      const head = `<a class="tpb-market" href="/event/${esc(r.event_slug)}">${thumb(r.icon, 40)}<span><b>${esc(r.title)}</b>
        <small>${outcomePill(r.outcome)} ${fmtShares(f.shares)} акций · вход ${cents(r.avg_price)}${open ? ` · сейчас ${cents(r.current_price)}` : r.last_event_at ? ` · закрыта ${ago(r.last_event_at)}` : ""}</small>${open ? priceTrack(r.avg_price, r.current_price) : ""}</span></a>`;
      if (open) return `<article class="tpb" role="listitem" data-key="${esc(key)}">${head}
        <div class="tpb-money"><div><span>Поставлено</span><b>${money(f.stake)}</b></div>
          <div><span>Стоит сейчас</span><b>${money(f.value)}</b><small class="${f.delta >= 0 ? "up" : "down"}">${signed(f.delta)}</small></div>
          ${f.fate === "lost" ? '<div class="loss"><span>При выигрыше</span><b class="muted">—</b><small><span class="badge badge-red">Не сыграла</span></small></div>'
            : f.fate === "won" ? `<div class="win"><span>Выплата</span><b>${money(f.payout)}</b><small><span class="badge badge-green" title="Исход сыграл, выплата ещё не получена">Сыграла</span></small></div>`
            : `<div class="win"><span>При выигрыше</span><b>${money(f.payout)}</b><small>${f.x ? times(f.x) + " к ставке" : ""}</small></div>`}</div></article>`;
      const fateTxt = { won: ["Сыграла", "badge-green"], lost: ["Не сыграла", "badge-red"], sold: ["Продана", "badge-gray"] }[f.fate];
      return `<article class="tpb" role="listitem" data-key="${esc(key)}">${head}
        <div class="tpb-money"><div><span>Поставлено</span><b>${money(f.stake)}</b></div>
          <div><span>Получено</span><b>${money(f.back)}</b><small><span class="badge ${fateTxt[1]}">${fateTxt[0]}</span></small></div>
          <div class="${f.result >= 0 ? "win" : "loss"}"><span>Итог</span><b class="${f.result >= 0 ? "up" : "down"}">${signed(f.result)}</b><small>${f.pct != null ? `${f.pct >= 0 ? "+" : "−"}${Math.abs(f.pct * 100).toFixed(0)}% к ставке` : ""}</small></div></div></article>`;
    }).join("")}</div>`);
  }
  refreshers.push(async () => {
    if (loading || !scope.active()) return;
    const fresh = unwrap(await api(url(), undefined, { signal: scope.signal }));
    if (!scope.active() || loading) return;
    const key = (r) => r.token_id || `${r.condition_id}:${r.outcome_index}`;
    const latest = new Map(fresh.rows.map((r) => [key(r), r]));
    if (rows.length <= 50) {
      rows = fresh.rows;
      cursor = fresh.next || "";
      $("#pos-more").hidden = !cursor;
    } else rows = rows.map((r) => latest.get(key(r)) || r);
    draw();
  });
  $("#pos-more").onclick = load;
  load();
}

// ------------------------------------------------------------------ Categories
async function categoriesTab(host, wallet, refreshers) {
  const scope = pageScope(host);
  const $ = (selector) => host.querySelector(selector);
  host.innerHTML = '<div id="cat-grid"><div class="sk-rows"></div></div>';
  const refresh = async (initial = false) => {
    try {
      const d = await api("/api/trader/categories?wallet=" + wallet, undefined, { signal: scope.signal });
      if (!scope.active()) return;
      if (!d.rows.length) {
        patchHTML($("#cat-grid"), '<div class="empty-box tp-empty"><b>Нет данных по категориям</b><p>Игрок почти не торговал в отдельных категориях.</p></div>');
        return;
      }
      const best = d.rows.reduce((a, r) => ((r.pnl || 0) > (a?.pnl || 0) ? r : a), null);
      patchHTML($("#cat-grid"), `${d.detail_ready ? "" : `<p class="calc-note">${icon("clock", 14)} Ставки по категориям считаются в фоне; результат и место уже есть.</p>`}
        ${radar(d.rows)}
        <div class="tp-cats">${d.rows.map((r) => `<article class="tp-cat ${r === best ? "best" : ""}" data-key="${esc(r.category)}" style="--heat:${(Math.min(1, Math.abs(r.pnl || 0) / Math.max(1, ...d.rows.map((x) => Math.abs(x.pnl || 0)))) * 0.22).toFixed(3)};--heat-c:${(r.pnl || 0) >= 0 ? "94,231,160" : "255,113,134"}">
          <header><b>${esc(CATEGORY_NAMES[r.category] || r.category)}</b>${r === best ? '<span class="badge badge-green">сильнейшая</span>' : r.rank && r.rank <= 1000 ? `<span class="muted small" title="Место в рейтинге категории">#${num(r.rank)}</span>` : ""}</header>
          <div class="tp-cat-res ${(r.pnl || 0) >= 0 ? "up" : "down"}">${(r.pnl || 0) >= 0 ? "+" : "−"}${compact(Math.abs(r.pnl || 0)).slice(1)}</div>
          ${r.gains != null ? wonLost(r.gains, r.losses) : ""}
          <dl>${r.win_rate != null ? `<div><dt>Выигрыши</dt><dd>${Math.round(r.win_rate)}%</dd></div>` : ""}
            ${r.positions != null ? `<div><dt>Ставок</dt><dd>${num(r.positions)}${r.active ? ` <small class="muted">· ${num(r.active)} откр.</small>` : ""}</dd></div>` : ""}
            <div><dt>Оборот</dt><dd>${compact(r.volume)}</dd></div></dl></article>`).join("")}</div>`);
    } catch (e) {
      if (!scope.active()) return;
      if (initial) $("#cat-grid").innerHTML = errorBox(e, false);
    }
  };
  refreshers.push(() => refresh());
  await refresh(true);
}

// ------------------------------------------------------------------ Trades
const tradeKey = (row) => [row.transaction_hash, row.token_id, row.timestamp, row.side, row.size, row.price].join(":");
const DAY = new Intl.DateTimeFormat("ru-RU", { day: "numeric", month: "long" });
const HM = new Intl.DateTimeFormat("ru-RU", { hour: "2-digit", minute: "2-digit" });
function dayLabel(ts) {
  const d = new Date(ts * 1000), today = new Date();
  const same = (a, b) => a.toDateString() === b.toDateString();
  if (same(d, today)) return "Сегодня";
  const y = new Date(today); y.setDate(today.getDate() - 1);
  if (same(d, y)) return "Вчера";
  return DAY.format(d) + (d.getFullYear() !== today.getFullYear() ? " " + d.getFullYear() : "");
}

export function tradesTable(rows, { withTrader = false, showTags = false, compactView = false, positionByToken = new Map() } = {}) {
  if (compactView) {
    let day = "";
    return `<div class="tp-trades" role="list">${rows.map((r) => {
      const v = (r.size || 0) * (r.price || 0);
      const buy = r.side === "BUY";
      const p = positionByToken.get(String(r.token_id)) || positionByToken.get(`c:${r.condition_id}:${r.outcome_index}`);
      const marked = buy && p?.current_price != null ? (r.size || 0) * p.current_price : null;
      const label = dayLabel(r.timestamp);
      const sep = label !== day ? `<div class="tp-day" role="presentation">${label}</div>` : "";
      day = label;
      return `${sep}<article class="tpt" role="listitem" data-key="${esc(tradeKey(r))}"><time title="${dateTime(r.timestamp)}">${HM.format(r.timestamp * 1000)}</time>
        <a class="tpb-market" href="/event/${esc(r.event_slug)}">${thumb(r.icon, 32)}<span><b>${esc(r.title)}</b>
          <small><span class="side ${buy ? "buy" : "sell"}">${buy ? "Купил" : "Продал"}</span> ${outcomePill(r.outcome)} ${fmtShares(r.size)} акций по ${cents(r.price)}</small></span></a>
        <div class="tpb-money">${buy
          ? `<div><span>Поставлено</span><b>${money(v)}</b></div>
             <div><span>Стоит сейчас</span>${marked == null ? '<b class="muted">—</b>' : `<b>${money(marked)}</b><small class="${marked - v >= 0 ? "up" : "down"}">${signed(marked - v)}</small>`}</div>
             <div class="win"><span>При выигрыше</span><b>${money(r.size || 0)}</b><small>${v > 0 ? times((r.size || 0) / v) + " к ставке" : ""}</small></div>`
          : `<div class="wide"><span>Получено при продаже</span><b>${money(v)}</b></div>`}</div></article>`;
    }).join("")}</div>`;
  }
  const maxV = Math.max(...rows.map((r) => (r.size || 0) * (r.price || 0)), 1);
  const maxS = Math.max(...rows.map((r) => r.size || 0), 1);
  return `<table class="table trades-table"><thead><tr><th>Время</th>${withTrader ? "<th>Трейдер</th>" : ""}<th>Сторона</th><th>Рынок</th><th>Исход</th><th class="num">Сумма</th><th class="num">Цена</th><th class="num">Акции</th></tr></thead><tbody>
    ${rows.map((r) => {
      const v = (r.size || 0) * (r.price || 0);
      return `<tr data-key="${esc(tradeKey(r))}"><td class="nowrap small">${dateTime(r.timestamp)}</td>
      ${withTrader ? `<td><a class="trader-cell" href="/traders/${r.proxy_wallet}">${avatar(r.proxy_wallet, r.profile_image, r.name, 22)}<span>${esc(r.name || r.pseudonym || short(r.proxy_wallet))}</span></a>${showTags && r.tags?.length ? `<div class="ttags">${tagChips(r.tags)}</div>` : ""}</td>` : ""}
      <td><span class="side ${r.side === "BUY" ? "buy" : "sell"}">${r.side === "BUY" ? "Покупка" : "Продажа"}</span></td>
      <td><a class="ev-cell" href="/event/${esc(r.event_slug)}">${thumb(r.icon, 24)}<span>${esc(r.title)}</span></a></td>
      <td>${esc(r.outcome)}</td>
      <td class="num"><div class="val-cell">${minibar(v, maxV)}<b>${usd(v, v < 10 ? 2 : 0)}</b></div></td>
      <td class="num"><div class="val-cell">${minibar(r.price || 0, 1)}<b>${cents(r.price)}</b></div></td>
      <td class="num"><div class="val-cell">${minibar(r.size || 0, maxS)}<b>${fmtShares(r.size)}</b></div></td></tr>`;
    }).join("")}</tbody></table>`;
}

async function tradesTab(host, wallet, refreshers) {
  const scope = pageScope(host);
  const $ = (selector) => host.querySelector(selector);
  const q = route().q;
  const side = ["BUY", "SELL"].includes(q.get("side")) ? q.get("side") : "";
  host.innerHTML = `<div class="tp-bar-row"><div class="seg">${[["", "Все"], ["BUY", "Покупки"], ["SELL", "Продажи"]].map(([k, l]) =>
    `<a href="${withQuery({ side: k || null })}" class="${side === k ? "cur" : ""}" data-keep-scroll>${l}</a>`).join("")}</div>
    <p class="tp-hint">${icon("info", 14)} Каждая покупка и продажа отдельно. Итог по рынку — во вкладке «Ставки».</p></div>
    <div id="tr-table"><div class="sk-rows"></div></div><div class="center"><button class="btn" id="tr-more" hidden>Показать ещё</button></div>`;
  let rows = [], cursor = "", loading = false;
  const positionCache = new Map();
  const loadPositions = () => Promise.all([["OPEN", "CURRENT_VALUE"], ["CLOSED", "TIMESTAMP"]].map(([status, sort]) =>
    api(`/api/trader/positions?wallet=${wallet}&status=${status}&sort=${sort}&limit=50`, undefined, { signal: scope.signal })
      .then(unwrap).then((part) => { positionCache.set(status, part); return part; })
      .catch(() => positionCache.get(status) || { rows: [] })
  )).then((parts) => {
    const map = new Map();
    for (const p of parts.flatMap((part) => part.rows || [])) {
      map.set(String(p.token_id), p);
      map.set(`c:${p.condition_id}:${p.outcome_index}`, p);
    }
    return map;
  });
  let positions = loadPositions();
  const empty = '<div class="empty-box tp-empty"><b>Сделок нет</b><p>Игрок пока ничего не покупал и не продавал.</p></div>';
  async function load() {
    if (loading || !scope.active()) return;
    loading = true;
    $("#tr-more").disabled = true;
    try {
      const [res, positionByToken] = await Promise.all([
        api(`/api/trader/trades?wallet=${wallet}&side=${side}&cursor=${encodeURIComponent(cursor)}`).then(unwrap), positions,
      ]);
      if (!scope.active()) return;
      rows = rows.concat(res.rows);
      cursor = res.next || "";
      $("#tr-more").hidden = !cursor;
      patchHTML($("#tr-table"), rows.length ? tradesTable(rows, { compactView: true, positionByToken }) : empty);
    } catch (e) {
      if (scope.active()) $("#tr-table").innerHTML = errorBox(e, false);
    } finally {
      loading = false;
      $("#tr-more").disabled = false;
    }
  }
  refreshers.push(async () => {
    if (loading || !scope.active()) return;
    positions = loadPositions();
    const [fresh, positionByToken] = await Promise.all([
      api(`/api/trader/trades?wallet=${wallet}&side=${side}`, undefined, { signal: scope.signal }).then(unwrap), positions,
    ]);
    if (!scope.active() || loading) return;
    if (rows.length <= fresh.rows.length) {
      rows = fresh.rows;
      cursor = fresh.next || "";
      $("#tr-more").hidden = !cursor;
    } else {
      const latest = new Map(fresh.rows.map((r) => [tradeKey(r), r]));
      rows = rows.map((r) => latest.get(tradeKey(r)) || r);
    }
    patchHTML($("#tr-table"), rows.length ? tradesTable(rows, { compactView: true, positionByToken }) : empty);
  });
  $("#tr-more").onclick = load;
  load();
}


// ------------------------------------------------------------------ 1.30: drawdown, entry prices, radar, compare
// How far the result fell from its own peak, as an "underwater" line.
function drawdownSvg(vals) {
  if (vals.length < 3) return "";
  // the result can go below zero, so the fall is measured in dollars from the best point so far
  let peak = -Infinity, worst = 0, worstAt = 0;
  const dd = vals.map((v, i) => { peak = Math.max(peak, v); const d = Math.min(0, v - peak); if (d < worst) { worst = d; worstAt = i; } return d; });
  const span = Math.max(...vals) - Math.min(...vals) || 1;
  if (worst > -span * 0.01) return '<p class="muted small tp-dd-note">Результат почти не падал от своего лучшего значения.</p>';
  const W = 600, H = 70, m = worst;
  const X = (i) => (i / (dd.length - 1)) * W, Y = (d) => 4 + (d / m) * (H - 8);
  const line = dd.map((d, i) => `${X(i).toFixed(1)},${Y(d).toFixed(1)}`).join(" ");
  return `<div class="tp-dd"><span class="muted small">Падение от лучшего значения: худшее <b class="down">−${compact(-worst).slice(1)}</b></span>
    <svg viewBox="0 0 ${W} ${H}" width="100%" preserveAspectRatio="none" aria-hidden="true"><line x1="0" x2="${W}" y1="4" y2="4" stroke="rgba(255,255,255,.15)"/><polygon points="0,4 ${line} ${W},4" fill="rgba(255,113,134,.22)"/><polyline points="${line}" fill="none" stroke="#ff7186" stroke-width="1.6" vector-effect="non-scaling-stroke"/><circle cx="${X(worstAt).toFixed(1)}" cy="${Y(worst).toFixed(1)}" r="3" fill="#ff7186"/></svg></div>`;
}
// What prices the player usually buys at: favourites (70–99¢) or long shots.
function entryHist(rows) {
  const bins = Array(10).fill(0);
  for (const r of rows) if (r.avg_price != null) bins[Math.min(9, Math.floor(r.avg_price * 10))]++;
  const total = bins.reduce((a, b) => a + b, 0);
  if (total < 5) return "";
  const m = Math.max(...bins), fav = bins.slice(7).reduce((a, b) => a + b, 0) / total, long = bins.slice(0, 3).reduce((a, b) => a + b, 0) / total;
  const verdict = fav > 0.55 ? "чаще берёт фаворитов 70–99¢" : long > 0.45 ? "часто ставит на аутсайдеров до 30¢" : "входит по разным ценам";
  return `<div class="tp-entry"><span class="muted small">Цена входа · ${verdict}</span><div class="tp-entry-bars">${bins.map((b, i) => `<i style="height:${((b / m) * 100).toFixed(0)}%" class="${i >= 7 ? "fav" : ""}" data-tip="${i * 10}–${i * 10 + 10}¢: ${b}"></i>`).join("")}</div><div class="row-between small muted"><span>0¢</span><span>50¢</span><span>$1</span></div></div>`;
}
// Where the player earns: each category's result against the best one, as one shape.
function radar(rows) {
  const r = rows.filter((x) => x.pnl != null).slice(0, 8);
  if (r.length < 3) return "";
  const m = Math.max(...r.map((x) => Math.abs(x.pnl))) || 1;
  const W = 300, H = 220, cx = 150, cy = 110, R = 78, N = r.length;
  const P = (i, k) => { const a = -Math.PI / 2 + (i * 2 * Math.PI) / N; return [cx + Math.cos(a) * R * k, cy + Math.sin(a) * R * k]; };
  const ring = (k) => `<polygon points="${r.map((_, i) => P(i, k).map((v) => v.toFixed(1)).join(",")).join(" ")}" fill="none" stroke="rgba(255,255,255,.08)"/>`;
  const shape = r.map((x, i) => P(i, Math.max(0.04, Math.max(0, x.pnl) / m)).map((v) => v.toFixed(1)).join(",")).join(" ");
  const labels = r.map((x, i) => { const [lx, ly] = P(i, 1.24); return `<text x="${lx.toFixed(1)}" y="${(ly + 4).toFixed(1)}" font-size="11" fill="${x.pnl >= 0 ? "#d6cfe1" : "#ff7186"}" text-anchor="middle">${esc(CATEGORY_NAMES[x.category] || x.category)}</text>`; }).join("");
  return `<section class="tp-radar"><svg viewBox="0 0 ${W} ${H}" width="100%" role="img" aria-label="Где игрок зарабатывает">${ring(0.33)}${ring(0.66)}${ring(1)}<polygon points="${shape}" fill="rgba(159,122,234,.32)" stroke="#b69af4" stroke-width="2"/>${labels}</svg>
    <p class="muted small">Чем дальше от центра, тем больше заработал в категории (красным — где в минусе).</p></section>`;
}
// Two players side by side: mirrored bars on the same scale.
function compareDialog(me) {
  const d = modal("Сравнить игроков", `<div class="cmp-pick"><input type="search" id="cmp-q" placeholder="Имя или адрес второго игрока" aria-label="Второй игрок"><div id="cmp-list" class="cmp-list"></div></div><div id="cmp-out"></div>`, { wide: true, tall: true });
  const q = d.querySelector("#cmp-q"), list = d.querySelector("#cmp-list"), out = d.querySelector("#cmp-out");
  let t = 0;
  const search = async () => {
    const v = q.value.trim();
    const res = await api(`/api/traders?size=10${v ? "&search=" + encodeURIComponent(v) : "&sort=score"}`).catch(() => ({ rows: [] }));
    list.innerHTML = res.rows.filter((r) => r.wallet !== me.wallet).slice(0, 8).map((r) => `<button type="button" data-w="${r.wallet}">${avatar(r.wallet, r.image, r.name, 22)}<span>${esc(r.name && !/^0x[0-9a-f]{16,}/i.test(r.name) ? r.name : short(r.wallet))}</span></button>`).join("") || '<p class="muted small">Никого не нашли</p>';
  };
  q.oninput = () => { clearTimeout(t); t = setTimeout(search, 300); };
  search();
  list.onclick = async (e) => {
    const b = e.target.closest("[data-w]");
    if (!b) return;
    out.innerHTML = '<div class="sk-rows"></div>';
    const other = await api("/api/trader?wallet=" + b.dataset.w).catch(() => null);
    if (!other) { out.innerHTML = '<p class="muted">Не удалось загрузить игрока.</p>'; return; }
    const pick = (x) => {
      const s = x.stats || {}, ps = x.pstats || {}, all = ps.all || {};
      return { name: s.name && !/^0x[0-9a-f]{16,}/i.test(s.name) ? s.name : short(x.wallet), pnl: x.profile?.pnl ?? x.overall?.pnl ?? s.pnl, d15: s.pnl_15d,
        roi: ps.roi_all != null ? ps.roi_all * 100 : null, win: all.n ? (all.wins / all.n) * 100 : s.win_rate, n: all.n ?? s.positions,
        bet: ps.avg_bet, entry: ps.avg_entry != null ? ps.avg_entry * 100 : null, hold: ps.hold_days, week: ps.per_week,
        play: x.networth ?? s.networth, score: x.scout?.score };
    };
    const A = pick(me), B = pick(other);
    const n0 = (v, d = 0) => (v == null ? "—" : num(v, d));
    // 1.36 (UI Lab 6, D3): more rows, and «только различия» hides the rows where the two are within 15% of each other
    const rowsC = [["Результат", "pnl", (v) => compact(v ?? 0, true)], ["15 дней", "d15", (v) => compact(v ?? 0, true)],
      ["ROI", "roi", (v) => v == null ? "—" : `${v > 0 ? "+" : ""}${Math.round(v)}%`], ["Выигрыши", "win", (v) => v == null ? "—" : Math.round(v) + "%"],
      ["Решённых ставок", "n", (v) => n0(v)], ["Средняя ставка", "bet", (v) => v == null ? "—" : compact(v)],
      ["Цена входа", "entry", (v) => v == null ? "—" : Math.round(v) + "¢"], ["Держит ставку", "hold", (v) => v == null ? "—" : n0(v, v < 10 ? 1 : 0) + " дн."],
      ["Ставок в неделю", "week", (v) => n0(v, 1)], ["Сейчас в игре", "play", (v) => compact(v ?? 0)], ["Оценка Nebula", "score", (v) => v == null ? "—" : Math.round(v)]];
    const same = (a, b) => (a == null && b == null) || (a != null && b != null && Math.abs(a - b) <= 0.15 * Math.max(Math.abs(a), Math.abs(b), 1e-9));
    const diffs = rowsC.filter(([, k]) => !same(A[k], B[k])).length;
    out.innerHTML = `<label class="cmp-only"><input type="checkbox" id="cmp-diff"> Только различия <small>${diffs} из ${rowsC.length}</small></label>
      <div class="cmp"><b class="cmp-a">${esc(A.name)}</b><span></span><b class="cmp-b">${esc(B.name)}</b>${rowsC.map(([l, k, f]) => {
      const a = Math.max(0, A[k] ?? 0), bb = Math.max(0, B[k] ?? 0), m = Math.max(a, bb) || 1, eq = same(A[k], B[k]) ? " cmp-same" : "";
      return `<div class="cmp-l${eq}"><small>${f(A[k])}</small><i style="width:${((a / m) * 100).toFixed(0)}%"></i></div><span class="cmp-k${eq}">${l}</span><div class="cmp-r${eq}"><i style="width:${((bb / m) * 100).toFixed(0)}%"></i><small>${f(B[k])}</small></div>`;
    }).join("")}</div><p class="muted small">Полосы — на одной шкале для каждой строки; минус показан нулевой полосой. «Похожи» — разница меньше 15%.</p>`;
    out.querySelector("#cmp-diff").onchange = (ev) => out.querySelector(".cmp").classList.toggle("only-diff", ev.target.checked);
  };
}
