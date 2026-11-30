// Trader profile (1.28.0). The head answers three questions at a glance: how much the player made (all time and
// lately), how often they win, what they have in play now — and Nebula's verdict on copying them. Tabs below:
// Overview (result chart), Bets (open and closed: staked, worth now, pays if it wins), Categories, Trades.
//
// One vocabulary everywhere a bet is shown:
//   Поставлено   — what the shares cost the player (entry price × shares)
//   Стоит сейчас — what they are worth at the current price
//   При выигрыше — what they pay if the outcome wins ($1 a share) and how many times the stake that is
//   Получено / Итог — for a closed bet: what came back, and the difference to the stake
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
  main.innerHTML = `<nav class="nb-breadcrumb" aria-label="Навигация по игрокам"><a href="/traders">Трейдеры</a><span>/</span><span>Профиль</span></nav>
    <div class="tp"><section class="tp-hero" id="pside"><div class="sk-block tall"></div></section>
    <nav class="tabs p-tabs" aria-label="Разделы профиля">${TABS.map(([k, l, ic]) =>
      `<a href="${withQuery({ tab: k === "chart" ? null : k, cursor: null, status: null, sort: null, title: null })}" class="${tab === k ? "cur" : ""}" data-keep-scroll>${icon(ic, 15)} ${l}</a>`).join("")}</nav>
    <div id="ptab"></div></div>`;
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
  const facts = [
    d.profile?.volume != null ? ["Оборот", compact(d.profile.volume), "Сумма всех покупок и продаж"] : null,
    s.cap_eff_30d != null ? ["Отдача оборота · 30 дн.", (s.cap_eff_30d >= 0 ? "+" : "") + s.cap_eff_30d.toFixed(2).replace(".", ",") + "%", "Результат за 30 дней к обороту за 30 дней"] : null,
    streak ? ["Серия", `${Math.abs(streak)} дн. ${streak > 0 ? "в плюс" : "в минус"}`, "Дни подряд, когда результат рос или падал"] : null,
    d.overall?.rank ? ["Место в рейтинге", "#" + num(d.overall.rank), "Место по результату за всё время на Polymarket"] : null,
  ].filter(Boolean);
  const html = `
    <div class="tp-id">${avatar(d.wallet, s.image, name, 64)}<div class="tp-who">
      <h1>${esc(name)}${d.overall?.rank && d.overall.rank <= 100 ? ` <span class="rank-chip">#${num(d.overall.rank)}</span>` : ""}</h1>
      <div class="tp-sub"><button class="p-address" data-copyaddr="${d.wallet}" title="Скопировать адрес">${name === short(d.wallet) ? "Скопировать адрес" : short(d.wallet)} ${icon("copy", 12)}</button>
        ${sinceTxt ? `<span>на Polymarket с ${esc(sinceTxt)}</span>` : ""}${d.scout?.kind_label ? `<span class="tp-kind">${esc(d.scout.kind_label)}</span>` : ""}${tags.length ? tagChips(tags) : ""}</div></div>
      <div class="tp-actions"><a class="btn btn-primary" href="/copy-trading/new?leader=${d.wallet}">${icon("copy", 15)} Копировать</a>
        ${starBtn("trader", d.wallet, name, s.image, true).replace("star-btn", "star-btn btn")}
        <a class="btn icon-only" href="https://polymarket.com/profile/${d.wallet}" target="_blank" rel="noopener noreferrer" title="Открыть на Polymarket" aria-label="Открыть на Polymarket">${icon("ext", 15)}</a></div></div>
    <div class="tp-figs">
      <article class="tp-fig tp-main"><span>${pnl >= 0 ? "Заработал" : "Потерял"} за всё время</span>
        <b class="${pnl >= 0 ? "up" : "down"}" data-head-figure data-roll="${esc(signedUsd(pnl, Math.abs(pnl) >= 1e5 ? 0 : 2))}">${signedUsd(pnl, Math.abs(pnl) >= 1e5 ? 0 : 2)}</b>
        ${ready && s.gains != null ? `${wonLost(s.gains, s.losses)}<small><span class="up">выиграно +${compact(s.gains).slice(1)}</span> · <span class="down">проиграно −${compact(Math.abs(s.losses)).slice(1)}</span></small>` : `<small>${ready ? "" : "статистика считается"}</small>`}</article>
      <article class="tp-fig"><span>За 15 дней ${info("Изменение результата за последние 15 дней")}</span>
        ${ready ? (s.pnl_15d ? `<b class="${s.pnl_15d >= 0 ? "up" : "down"}">${signed(s.pnl_15d)}</b><small>${s.pct_15d != null ? `${s.pct_15d >= 0 ? "+" : ""}${s.pct_15d.toFixed(1).replace(".", ",")}% к капиталу` : "форма сейчас"}</small>` : '<b class="muted">0</b><small>за 15 дней без изменений</small>') : calc}</article>
      <article class="tp-fig tp-ringfig"><span>Выигрыши ${info("Доля ставок, закрытых в плюс")}</span>
        ${ready && s.win_rate != null ? `<div>${ring(s.win_rate / 100, Math.round(s.win_rate) + "%", { size: 54 })}<small>${num(s.wins)} из ${num(s.positions)}${s.partial ? "+" : ""} ставок</small></div>` : calc}</article>
      <article class="tp-fig"><span>Сейчас в игре ${info("Сколько стоят открытые ставки по текущим ценам")}</span>
        ${inPlay > 0.5 ? `<b>${money(inPlay)}</b><small>${ready ? num(s.active) + " открытых ставок" : ""} · <a href="${withQuery({ tab: "positions", status: null })}" data-keep-scroll>смотреть</a></small>` : '<b class="muted">$0</b><small>сейчас ставок нет</small>'}</article>
    </div>
    ${facts.length ? `<dl class="tp-facts">${facts.map(([k, v, t]) => `<div title="${esc(t)}"><dt>${k}</dt><dd>${v}</dd></div>`).join("")}</dl>` : ""}`;
  const keep = $(".tp-verdict")?.outerHTML || "";
  patchHTML($("#pside"), html + keep, { preserve: [".tp-verdict"] });
  $("[data-copyaddr]").onclick = async () => {
    try {
      await navigator.clipboard.writeText(d.wallet);
      toast("Адрес скопирован");
    } catch {
      toast(d.wallet);
    }
  };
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
      ${!state.user ? '<p class="muted small">Войдите, чтобы автопилот проверил игрока под ваши настройки.</p>' : ""}</div>
    <div class="tpv-actions">${m ? '<button class="btn btn-sm" id="ap-why">Почему так</button>' : ""}${state.user ? (!p?.card ? '<button class="btn btn-sm" id="ap-bench">На скамейку</button>' : '<a class="btn btn-sm" href="/autopilot">Автопилот</a>') : ""}</div></aside>`;
  side.querySelector(".tp-verdict")?.remove();
  side.insertAdjacentHTML("beforeend", html);
  side.querySelector("#ap-why")?.addEventListener("click", async () => {
    try {
      const { playerDialog } = await import("./autopilot.js");
      if (scope.active()) playerDialog(wallet);
    } catch (err) { if (scope.active()) toast(err.message, "bad"); }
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
    patchHTML($("#pos-table"), `<div class="tp-bets" role="list">${figs.map(([r, f]) => {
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
        <div class="tp-cats">${d.rows.map((r) => `<article class="tp-cat ${r === best ? "best" : ""}" data-key="${esc(r.category)}">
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
