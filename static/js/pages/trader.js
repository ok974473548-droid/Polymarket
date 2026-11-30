import { $, api, avatar, bar, CATEGORY_NAMES, cents, compact, dateTime, errorBox, esc, go, icon, minibar, num, pctRaw,
  pnlBadge, route, short, signedUsd, starBtn, state, tagChips, thumb, toast, unwrap, usd, winBadge, withQuery, shares as fmtShares, pageScope } from "../core.js";
import { lineChart } from "../chart.js";
import { patchHTML } from "../dom-update.js";

const TABS = [["chart", "Обзор", "chart"], ["positions", "Результаты", "wallet"], ["categories", "Категории", "tag"], ["trades", "История сделок", "trend"]];

const info = (t) => `<span class="info" title="${esc(t)}">${icon("info", 13)}</span>`;

export async function traderPage(main, wallet) {
  const scope = pageScope(main);
  const $ = (selector) => main.querySelector(selector);
  wallet = wallet.toLowerCase();
  const q = route().q;
  const tab = TABS.some((t) => t[0] === q.get("tab")) ? q.get("tab") : "chart";
  main.innerHTML = `<nav class="nb-breadcrumb" aria-label="Навигация по игрокам"><a href="/traders">Трейдеры</a><span>/</span><span>Профиль</span></nav><div class="profile nb-trader-profile"><section class="pside" id="pside">${'<div class="sk-block tall"></div>'}</section>
    <section class="pmain"><nav class="tabs p-tabs" aria-label="Разделы профиля">${TABS.map(([k, l, ic]) =>
      `<a href="${withQuery({ tab: k === "chart" ? null : k, cursor: null })}" class="${tab === k ? "cur" : ""}" data-keep-scroll>${icon(ic, 15)} ${l}</a>`).join("")}</nav>
    <div id="ptab"></div></section></div>`;
  const host = $("#ptab"), refreshers = [];
  if (tab === "chart") chartTab(host, wallet);
  else if (tab === "positions") positionsTab(host, wallet, refreshers);
  else if (tab === "categories") categoriesTab(host, wallet, refreshers);
  else tradesTab(host, wallet, refreshers);
  scope.refresh(() => Promise.allSettled([
    api("/api/trader?wallet=" + wallet, undefined, { signal: scope.signal }).then((fresh) => {
      if (scope.active()) side(main, fresh);
    }),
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
  side(main, data);
  apBlock(main, wallet);
}

function side(main, d) {
  const $ = (selector) => main.querySelector(selector);
  const s = d.stats || {};
  const name = s.name || short(d.wallet);
  document.title = name + " · Nebula";
  // Prefer Polymarket's wallet-wide economic result over the leaderboard snapshot.
  const pnl = d.profile?.pnl ?? d.overall?.pnl ?? s.pnl;
  const resultWord = pnl > 0 ? "Заработал" : pnl < 0 ? "Потерял" : "Результат";
  const ready = s.stats_at != null;
  const calc = '<span class="calc">считается</span>';
  const streak = s.streak;
  const streakTxt = streak == null || streak === 0 ? "—" : `<span class="badge ${streak > 0 ? "badge-green" : "badge-red"}">${Math.abs(streak)} дн. ${streak > 0 ? "прибыли" : "убытка"}</span>`;
  const html = `
    <div class="p-hero-top"><div class="p-id">${avatar(d.wallet, s.image, name, 52)}<div class="p-who"><span class="p-kicker">Профиль игрока</span>
      <div><h1>${esc(name)}</h1>${d.overall?.rank ? `<span class="rank-chip">#${num(d.overall.rank)}</span>` : ""}</div>
      <button class="p-address" data-copyaddr="${d.wallet}" title="Скопировать адрес">${short(d.wallet)} ${icon("copy", 13)}</button></div></div>
      <div class="p-actions"><a class="btn btn-primary" href="/copy-trading/new?leader=${d.wallet}">${icon("copy", 15)} Копировать</a>${starBtn("trader", d.wallet, name, s.image, true).replace("star-btn", "star-btn btn")}</div></div>
    <div class="p-hero-grid"><section class="p-balance"><span>${resultWord} за всё время</span><div class="p-pnl ${pnl >= 0 ? "up" : "down"}" data-head-figure>${signedUsd(pnl || 0)}</div>
      <small>${ready ? "за всё время на Polymarket" : "статистика считается"}</small>
      ${ready ? `<div class="p-bar">${bar(s.gains, s.losses).replace('class="gl"', 'class="gl gl-wide"')}</div>` : ""}</section>
    <dl class="p-stats p-primary-stats">
      <div><dt>Зафиксировано ${info("Результат уже закрытых частей позиций; общий итог Polymarket также учитывает комиссии и корректировки")}</dt><dd class="${(d.profile?.realized || 0) >= 0 ? "up" : "down"}">${d.profile?.realized != null ? signedUsd(d.profile.realized) : "—"}</dd></div>
      <div><dt>Ещё открыто ${info("Текущий результат частей позиций, которые ещё не закрыты")}</dt><dd class="${(d.profile?.unrealized || 0) >= 0 ? "up" : "down"}">${d.profile?.unrealized != null ? signedUsd(d.profile.unrealized) : "—"}</dd></div>
      <div><dt>Стоимость позиций ${info("Текущая стоимость открытых позиций")}</dt><dd>${d.networth != null ? `<span class="badge badge-green">${compact(d.networth)}</span>` : "—"}</dd></div>
      <div><dt>Win rate ${info("Доля позиций с положительным результатом")}</dt><dd>${ready ? winBadge(s.win_rate) : calc}</dd></div>
      <div><dt>Активные позиции ${info("Открытые сейчас позиции")}</dt><dd>${ready ? num(s.active) : calc}</dd></div>
    </dl></div>
    <div class="p-hero-foot"><div>${s.tags?.length ? `<div class="ttags">${tagChips(s.tags)}</div>` : '<span class="muted small">Без тематических меток</span>'}</div>
    <dl class="p-stats p-detail-stats">
      <div><dt>Всего позиций ${info("Все позиции кошелька" + (s.partial ? "; у очень крупных кошельков считается не больше 35 тыс." : ""))}</dt><dd>${ready ? num(s.positions) + (s.partial ? "+" : "") : calc}</dd></div>
      <div><dt>Эффективность капитала (30д) ${info("PnL за 30 дней к объёму торгов за 30 дней")}</dt><dd>${s.cap_eff_30d != null ? pctRaw(s.cap_eff_30d, 2) : "—"}</dd></div>
      <div><dt>Текущая серия ${info("Дни подряд с ростом или падением PnL")}</dt><dd>${streakTxt}</dd></div>
      ${d.profile?.join_date ? `<div><dt>На Polymarket с</dt><dd>${new Date(d.profile.join_date * 1000).toLocaleDateString("ru-RU")}</dd></div>` : ""}
      ${d.profile?.volume != null ? `<div><dt>Объём торгов</dt><dd>${compact(d.profile.volume)}</dd></div>` : ""}
    </dl><a class="btn" href="https://polymarket.com/profile/${d.wallet}" target="_blank" rel="noopener noreferrer">${icon("ext", 14)} Polymarket</a></div>`;
  const mini = $(".ap-mini")?.outerHTML || "";
  patchHTML($("#pside"), html + mini, { preserve: [".ap-mini"] });
  $("[data-copyaddr]").onclick = async () => {
    try {
      await navigator.clipboard.writeText(d.wallet);
      toast("Адрес скопирован");
    } catch {
      toast(d.wallet);
    }
  };
}

async function chartTab(host, wallet) {
  const scope = pageScope(host);
  let chart = null;
  scope.onDispose(() => chart?.destroy());
  const $ = (selector) => host.querySelector(selector);
  const q = route().q;
  const series = q.get("series") === "realized" ? "realized" : "total";
  const win = ["7d", "1m", "3m", "ytd", "1y", "max"].includes(q.get("w")) ? q.get("w") : "max";
  host.innerHTML = `<div class="chart-tools"><div class="seg">${[["total", "Общий PnL"], ["realized", "Реализованный PnL"]].map(([k, l]) =>
    `<a href="${withQuery({ series: k === "total" ? null : k })}" class="${series === k ? "cur" : ""}" data-keep-scroll>${l}</a>`).join("")}</div>
    <div class="seg">${[["7d", "7Д"], ["1m", "1М"], ["3m", "3М"], ["ytd", "YTD"], ["1y", "1Г"], ["max", "Всё"]].map(([k, l]) =>
      `<a href="${withQuery({ w: k === "max" ? null : k })}" class="${win === k ? "cur" : ""}" data-keep-scroll>${l}</a>`).join("")}</div></div>
    <div id="pplot" class="pplot"></div><div id="returns"></div>`;
  const monthly = api(`/api/trader/pnl?wallet=${wallet}&window=1m`, undefined, { signal: scope.signal }).then(unwrap).catch(() => []);
  try {
    let pts = unwrap(await api(`/api/trader/pnl?wallet=${wallet}&window=${win}`, undefined, { signal: scope.signal }));
    if (!scope.active()) return;
    const now = Date.now() / 1000;
    const since = { "3m": now - 92 * 86400, "1y": now - 366 * 86400, ytd: Date.UTC(new Date().getUTCFullYear(), 0, 1) / 1000 }[win];
    if (since) pts = pts.filter((p) => p.t >= since);
    const key = series === "realized" ? "realized" : "pnl";
    chart?.destroy();
    chart = lineChart($("#pplot"), [{ name: series === "realized" ? "Реализованный PnL" : "Общий PnL", color: "#34ca5b", area: true,
      points: pts.filter((p) => p[key] != null).map((p) => [p.t, p[key]]) }], { unit: "$", height: 300, intraday: win === "7d", empty: "Нет истории PnL" });
    const all = (await monthly).filter((p) => p.pnl != null);
    if (!scope.active()) return;
    const last = all[all.length - 1];
    const change = (days) => {
      if (!last) return null;
      const target = last.t - days * 86400;
      const older = all.filter((p) => p.t <= target);
      return last.pnl - (older.length ? older[older.length - 1] : all[0]).pnl;
    };
    $("#returns").innerHTML = `<div class="returns">${[[2, "2 дня"], [7, "7 дней"], [14, "14 дней"], [30, "30 дней"]].map(([d, l]) => {
      const v = change(d);
      return `<div><span>${l}</span><b class="${v >= 0 ? "up" : "down"}">${v == null ? "—" : (v >= 0 ? "▲ " : "▼ ") + signedUsd(v, 0).slice(1)}</b></div>`;
    }).join("")}</div>`;
  } catch (e) {
    if (!scope.active()) return;
    $("#pplot").innerHTML = errorBox(e, false);
  }
}

async function positionsTab(host, wallet, refreshers) {
  const scope = pageScope(host);
  const $ = (selector) => host.querySelector(selector);
  const q = route().q;
  const status = q.get("status") === "closed" ? "CLOSED" : "OPEN";
  const sort = ["CURRENT_VALUE", "TOTAL_PNL", "TIMESTAMP"].includes(q.get("sort")) ? q.get("sort") : status === "OPEN" ? "CURRENT_VALUE" : "TIMESTAMP";
  host.innerHTML = `<div class="filters-row">
    <input type="search" id="pos-title" class="input-sm" placeholder="Поиск по событию…" value="${esc(q.get("title") || "")}">
    <select id="pos-status" class="input-sm"><option value="open">Активные позиции</option><option value="closed" ${status === "CLOSED" ? "selected" : ""}>Закрытые позиции</option></select>
    <select id="pos-sort" class="input-sm"><option value="CURRENT_VALUE">По стоимости</option><option value="TOTAL_PNL">По PnL</option><option value="TIMESTAMP">По дате</option></select>
    <select id="pos-event" class="input-sm"><option value="">Все события</option></select></div>
    <div class="position-summary" id="pos-summary"></div>
    <div class="tablewrap" id="pos-table">${'<div class="sk-block tall"></div>'}</div><div class="center"><button class="btn" id="pos-more" hidden>Загрузить ещё</button></div>`;
  $("#pos-sort").value = sort;
  $("#pos-status").onchange = (e) => go(withQuery({ status: e.target.value === "closed" ? "closed" : null, sort: null }));
  $("#pos-sort").onchange = (e) => go(withQuery({ sort: e.target.value }));
  let t = 0;
  scope.onDispose(() => clearTimeout(t));
  $("#pos-title").oninput = (e) => {
    clearTimeout(t);
    t = setTimeout(() => go(withQuery({ title: e.target.value.trim() || null })), 450);
  };
  let rows = [], cursor = "", loading = false;
  const evSel = $("#pos-event");
  evSel.onchange = draw;
  async function load() {
    if (loading || !scope.active()) return;
    loading = true;
    const more = $("#pos-more") || $("#tr-more");
    more.disabled = true;
    try {
      const res = unwrap(await api(`/api/trader/positions?wallet=${wallet}&status=${status}&sort=${sort}&limit=50&cursor=${encodeURIComponent(cursor)}&title=${encodeURIComponent(q.get("title") || "")}`));
      if (!scope.active()) return;
      rows = rows.concat(res.rows);
      cursor = res.next || "";
      $("#pos-more").hidden = !cursor;
      const events = [...new Map(rows.map((r) => [r.event_slug, r.title])).entries()];
      const cur = evSel.value;
      evSel.innerHTML = '<option value="">Все события</option>' + events.map(([s, t2]) => `<option value="${esc(s)}">${esc(t2.slice(0, 70))}</option>`).join("");
      evSel.value = cur;
      draw();
    } catch (e) {
      if (scope.active()) $("#pos-table").innerHTML = errorBox(e, false);
    } finally {
      loading = false;
      more.disabled = false;
    }
  }
  function draw() {
    const list = rows.filter((r) => !evSel.value || r.event_slug === evSel.value);
    if (!list.length) {
      patchHTML($("#pos-table"), '<p class="muted pad">Позиций нет.</p>');
      patchHTML($("#pos-summary"), "");
      return;
    }
    const totals = list.reduce((a, r) => {
      a.cost += r.total_cost_usdc || 0;
      a.value += r.current_value || 0;
      a.pnl += r.total_pnl || 0;
      a.win += status === "OPEN" ? r.current_size || 0 : r.total_size || 0;
      return a;
    }, { cost: 0, value: 0, pnl: 0, win: 0 });
    const shownValue = status === "OPEN" ? totals.value : Math.max(0, totals.cost + totals.pnl);
    patchHTML($("#pos-summary"), `<article><span>Поставил</span><b>${usd(totals.cost)}</b><small>по показанным позициям</small></article>
      <article class="${totals.pnl >= 0 ? "good" : "bad"}"><span>${status === "OPEN" ? "Вышло бы сейчас" : "Вышло в итоге"}</span><b>${usd(shownValue)}</b>
        <small class="${totals.pnl >= 0 ? "up" : "down"}">${signedUsd(totals.pnl)} к ставке</small></article>
      <article><span>${status === "OPEN" ? "Если выиграет" : "Если бы выиграл"}</span><b>${usd(totals.win)}</b><small>выплата по $1 за акцию</small></article>`);
    patchHTML($("#pos-table"), `<table class="table position-table"><thead><tr><th>Рынок и исход</th><th class="num">Поставил</th>
      <th class="num">${status === "OPEN" ? "Вышло бы сейчас" : "Вышло в итоге"}</th><th class="num">${status === "OPEN" ? "Если выиграет" : "Если бы выиграл"}</th></tr></thead><tbody>
      ${list.map((r) => {
        const value = status === "OPEN" ? r.current_value : Math.max(0, (r.total_cost_usdc || 0) + (r.total_pnl || 0));
        const win = status === "OPEN" ? r.current_size || 0 : r.total_size || 0;
        return `<tr data-key="${esc(r.token_id || r.condition_id + ":" + r.outcome_index)}"><td><a class="ev-cell" href="/event/${esc(r.event_slug)}">${thumb(r.icon, 28)}<span>${esc(r.title)}
          <small><span class="pill ${String(r.outcome).toLowerCase() === "no" ? "pill-red" : "pill-green"}">${esc(r.outcome)}</span> вход ${cents(r.avg_price)}</small></span></a></td>
        <td class="num" data-label="Поставил"><div class="position-result"><b>${usd(r.total_cost_usdc)}</b><small>${fmtShares(r.total_size)} акций</small></div></td>
        <td class="num" data-label="${status === "OPEN" ? "Вышло бы сейчас" : "Вышло в итоге"}"><div class="position-result"><b>${usd(value)}</b>
          <small class="${(r.total_pnl || 0) >= 0 ? "up" : "down"}">${signedUsd(r.total_pnl || 0)}${r.percent_pnl == null ? "" : " · " + pctRaw(r.percent_pnl, 1)}</small></div></td>
        <td class="num" data-label="${status === "OPEN" ? "Если выиграет" : "Если бы выиграл"}"><div class="position-result position-win"><b>${usd(win)}</b>
          <small>${fmtShares(win)} акций × $1</small></div></td></tr>`;
      }).join("")}</tbody></table>`);
  }
  refreshers.push(async () => {
    if (loading || !scope.active()) return;
    const fresh = unwrap(await api(`/api/trader/positions?wallet=${wallet}&status=${status}&sort=${sort}&limit=50&title=${encodeURIComponent(q.get("title") || "")}`, undefined, { signal: scope.signal }));
    if (!scope.active()) return;
    const key = (r) => r.token_id || `${r.condition_id}:${r.outcome_index}`;
    const latest = new Map(fresh.rows.map((r) => [key(r), r]));
    if (loading) return;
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

async function categoriesTab(host, wallet, refreshers) {
  const scope = pageScope(host);
  const $ = (selector) => host.querySelector(selector);
  host.innerHTML = '<div class="tablewrap" id="cat-table"><div class="sk-block tall"></div></div>';
  const refresh = async (initial = false) => {
    try {
      const d = await api("/api/trader/categories?wallet=" + wallet, undefined, { signal: scope.signal });
      if (!scope.active()) return;
      if (!d.rows.length) {
        patchHTML($("#cat-table"), '<p class="muted pad">Нет данных по категориям.</p>');
        return;
      }
      patchHTML($("#cat-table"), `${d.detail_ready ? "" : `<p class="calc-note">${icon("clock", 14)} Позиции по категориям считаются в фоне. Ранг и PnL уже доступны.</p>`}
        <table class="table"><thead><tr><th>Категория</th><th class="num">Ранг</th><th class="num">Всего позиций</th><th class="num">Активные</th><th class="num">Рынки</th><th class="num">Win rate</th><th class="num">Прибыль/убыток</th><th class="num">PnL</th><th class="num">Объём</th></tr></thead><tbody>
        ${d.rows.map((r) => `<tr><td><b>${esc(CATEGORY_NAMES[r.category] || r.category)}</b></td><td class="num">${r.rank ? "#" + num(r.rank) : "—"}</td>
          <td class="num">${num(r.positions)}</td><td class="num">${num(r.active)}</td><td class="num">${num(r.markets)}</td>
          <td class="num">${r.win_rate != null ? winBadge(r.win_rate) : "—"}</td><td class="num">${r.gains != null ? bar(r.gains, r.losses) : "—"}</td>
          <td class="num">${pnlBadge(r.pnl)}</td><td class="num">${compact(r.volume)}</td></tr>`).join("")}</tbody></table>`);
    } catch (e) {
      if (!scope.active()) return;
      if (initial) $("#cat-table").innerHTML = errorBox(e, false);
    }
  };
  refreshers.push(() => refresh());
  await refresh(true);
}

const tradeKey = (row) => [row.transaction_hash, row.token_id, row.timestamp, row.side, row.size, row.price].join(":");

export function tradesTable(rows, { withTrader = false, showTags = false, compactView = false, positionByToken = new Map() } = {}) {
  const maxV = Math.max(...rows.map((r) => (r.size || 0) * (r.price || 0)), 1);
  const maxS = Math.max(...rows.map((r) => r.size || 0), 1);
  if (compactView) return `<table class="table trades-table trades-compact"><thead><tr><th>Время</th><th>Рынок и сделка</th>
    <th class="num">Поставил</th><th class="num">Вышло</th><th class="num">Если выиграет</th></tr></thead><tbody>
    ${rows.map((r) => {
      const v = (r.size || 0) * (r.price || 0);
      const buy = r.side === "BUY";
      const p = positionByToken.get(String(r.token_id)) || positionByToken.get(`c:${r.condition_id}:${r.outcome_index}`);
      const marked = buy && p?.current_price != null ? (r.size || 0) * p.current_price : null;
      const delta = marked == null ? null : marked - v;
      return `<tr data-key="${esc(tradeKey(r))}"><td class="nowrap small">${dateTime(r.timestamp)}</td><td><a class="ev-cell" href="/event/${esc(r.event_slug)}">${thumb(r.icon, 24)}
        <span>${esc(r.title)}<small><span class="pill ${String(r.outcome).toLowerCase() === "no" ? "pill-red" : "pill-green"}">${esc(r.outcome)}</span>
          <span class="side ${buy ? "buy" : "sell"}">${buy ? "Покупка" : "Продажа"}</span> по ${cents(r.price)}</small></span></a></td>
        <td class="num" data-label="Поставил"><div class="trade-money">${buy ? `<b>${usd(v, v < 10 ? 2 : 0)}</b><small>${fmtShares(r.size)} акций</small>` : '<span class="muted">—</span>'}</div></td>
        <td class="num" data-label="Вышло"><div class="trade-money">${buy
          ? marked == null ? '<span class="muted">ещё нет данных</span>' : `<b>${usd(marked)}</b><small class="${delta >= 0 ? "up" : "down"}">${signedUsd(delta)}${p.status === "CLOSED" ? " по итогу" : " сейчас"}</small>`
          : `<b>${usd(v, v < 10 ? 2 : 0)}</b><small>получил при продаже</small>`}</div></td>
        <td class="num" data-label="Если выиграет"><div class="trade-money">${buy
          ? `<b class="trade-win">${usd(r.size || 0)}</b><small>${fmtShares(r.size)} акций × $1</small>`
          : '<span class="muted">позиция продана</span>'}</div></td></tr>`;
    }).join("")}</tbody></table>`;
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
  host.innerHTML = `<div class="filters-row"><div class="seg">${[["", "Все"], ["BUY", "Покупки"], ["SELL", "Продажи"]].map(([k, l]) =>
    `<a href="${withQuery({ side: k || null })}" class="${side === k ? "cur" : ""}" data-keep-scroll>${l}</a>`).join("")}</div></div>
    <p class="trade-note">${icon("info", 14)} Здесь показаны отдельные покупки и продажи. Сколько игрок заработал или потерял по рынку, смотрите во вкладке «Результаты».</p>
    <div class="tablewrap" id="tr-table"><div class="sk-block tall"></div></div><div class="center"><button class="btn" id="tr-more" hidden>Загрузить ещё</button></div>`;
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
  async function load() {
    if (loading || !scope.active()) return;
    loading = true;
    const more = $("#pos-more") || $("#tr-more");
    more.disabled = true;
    try {
      const [res, positionByToken] = await Promise.all([
        api(`/api/trader/trades?wallet=${wallet}&side=${side}&cursor=${encodeURIComponent(cursor)}`).then(unwrap),
        positions,
      ]);
      if (!scope.active()) return;
      rows = rows.concat(res.rows);
      cursor = res.next || "";
      $("#tr-more").hidden = !cursor;
      $("#tr-table").innerHTML = rows.length ? tradesTable(rows, { compactView: true, positionByToken }) : '<p class="muted pad">Сделок нет.</p>';
    } catch (e) {
      if (scope.active()) $("#tr-table").innerHTML = errorBox(e, false);
    } finally {
      loading = false;
      more.disabled = false;
    }
  }
  refreshers.push(async () => {
    if (loading || !scope.active()) return;
    positions = loadPositions();
    const [fresh, positionByToken] = await Promise.all([
      api(`/api/trader/trades?wallet=${wallet}&side=${side}`, undefined, { signal: scope.signal }).then(unwrap), positions,
    ]);
    if (!scope.active()) return;
    if (loading) return;
    if (rows.length <= fresh.rows.length) {
      rows = fresh.rows;
      cursor = fresh.next || "";
      $("#tr-more").hidden = !cursor;
    } else {
      const latest = new Map(fresh.rows.map((r) => [tradeKey(r), r]));
      rows = rows.map((r) => latest.get(tradeKey(r)) || r);
    }
    patchHTML($("#tr-table"), rows.length ? tradesTable(rows, { compactView: true, positionByToken }) : '<p class="muted pad">Сделок нет.</p>');
  });
  $("#tr-more").onclick = load;
  load();
}

// Autopilot verdict on this trader, for signed-in users.
async function apBlock(main, wallet) {
  const scope = pageScope(main);
  const $ = (selector) => main.querySelector(selector);
  if (!state.user || !scope.active()) return;
  const side = $("#pside");
  let p;
  try {
    p = await api("/api/autopilot/player?wallet=" + wallet, undefined, { signal: scope.signal });
  } catch {
    return;
  }
  if (!scope.active() || !side.isConnected) return;
  const states = { active: ["В составе автопилота", "badge-green"], bench: ["На скамейке автопилота", "badge-gold"],
    retired: ["Выбыл из автопилота", "badge-gray"], banned: ["Исключён из автопилота", "badge-red"] };
  const st = p.card ? states[p.card.state] : null;
  const v = p.verdict, m = p.metrics;
  side.insertAdjacentHTML("beforeend", `<div class="ap-mini">
    <div class="ap-mini-head">${icon("pilot", 16)} <b>Автопилот</b>${st ? `<span class="badge ${st[1]}">${st[0]}</span>` : ""}</div>
    ${m ? `<p class="small">${v.passed ? '<span class="up">Проходит отбор</span>' : `<span class="muted">Не проходит: ${esc(v.failed.slice(0, 3).join(", ").toLowerCase())}</span>`} · балл ${Math.round(v.score)}</p>
      <p class="small muted">Копии его ставок за 180 дней: ${m.wins} из ${m.n} выиграно (${m.wr == null ? "—" : Math.round(m.wr * 100) + "%"}), доходность ${m.roi == null ? "—" : (m.roi * 100).toFixed(1).replace(".", ",") + "%"} на ставку.</p>`
      : '<p class="small muted">Игрок ещё не проверен. Добавьте его на скамейку — история проверится в фоне.</p>'}
    <div class="ap-mini-actions">${m ? '<button class="btn btn-sm" id="ap-why">Подробнее</button>' : ""}${!p.card ? '<button class="btn btn-sm" id="ap-bench">На скамейку</button>' : '<a class="btn btn-sm" href="/autopilot">Открыть автопилот</a>'}</div></div>`);
  $("#ap-why")?.addEventListener("click", async () => {
    try {
      const { playerDialog } = await import("./autopilot.js");
      if (scope.active()) playerDialog(wallet);
    } catch (err) { if (scope.active()) toast(err.message, "bad"); }
  });
  $("#ap-bench")?.addEventListener("click", async () => {
    try {
      await api("/api/autopilot/action", { wallet, action: "bench" });
      toast("Игрок на скамейке автопилота: начато испытание");
      if (!scope.active()) return;
      $(".ap-mini")?.remove();
      apBlock(main, wallet);
    } catch (err) {
      toast(err.message, "bad");
    }
  });
}
