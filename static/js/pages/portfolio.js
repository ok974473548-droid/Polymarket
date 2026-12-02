// Virtual account: value, day change, available cash, profit, Deposit/Withdraw, equity chart,
// Positions (search, sort, sell) / Open orders (cancel) / History.
import { holdUpConfirm, swipeRows, toolbar } from "../ui-nav.js";
import { $, api, cents, confirmBox, pushLayer, spark, dateTime, delta, emptyBox, errorBox, esc, go, guardSubmit, icon, loadSession, modal, route, signedUsd,
  state, thumb, toast, unwrap, usd, withQuery, yesNo, shares as fmtShares, pageScope, replaceQuery } from "../core.js";
import { lineChart } from "../chart.js";
import { aggregateVirtualAccounts } from "../finance.js";
import { shareCard } from "../ui-lab.js";
import { header, needLogin } from "../layout.js";
import { patchHTML } from "../dom-update.js";

const TABS = [["positions", "Позиции"], ["orders", "Открытые заявки"], ["history", "История"]];
const WINDOWS = [["1d", "1Д"], ["1w", "7Д"], ["1m", "1М"], ["ytd", "YTD"], ["all", "Всё"]];

export async function portfolioPage(main) {
  const $ = (selector, root = main) => root.querySelector(selector);
  const scope = pageScope(main);
  let chart = null, chartAt = 0, chartSignature = "";
  scope.onDispose(() => chart?.destroy());
  if (!state.user) return needLogin(main, "Портфель", "Войдите, чтобы видеть виртуальный счёт, позиции и заявки.");
  const q = route().q;
  const tab = TABS.some((t) => t[0] === q.get("tab")) ? q.get("tab") : "positions";
  const win = WINDOWS.some((w) => w[0] === q.get("w")) ? q.get("w") : "1w";
  let a, accountSnapshot, mainAcc, pilotId;
  try {
    accountSnapshot = await api("/api/accounts/summary");
    mainAcc = accountSnapshot.accounts.find((account) => account.kind === "main");
    if (!mainAcc) throw new Error("Основной счёт не найден");
    pilotId = accountSnapshot.autopilot_account_id;
    const wantId = q.get("acc");
    a = accountSnapshot.accounts.find((account) => String(account.id) === String(wantId)) || mainAcc;
  } catch (e) {
    if (!scope.active()) return;
    main.innerHTML = errorBox(e);
    return;
  }
  if (!scope.active()) return;
  state.account = mainAcc;
  // 1.35: the account's money actions float above the dock on a phone (UI Lab 5, N5)
  toolbar(scope, a.kind === "main"
    ? [{ cls: "primary", html: `${icon("plus", 16)} Пополнить`, attrs: "data-deposit" }, { html: `${icon("bank", 16)} Вывести`, attrs: "data-withdraw" }]
    : [{ cls: "primary", html: `${icon(a.id === pilotId ? "pilot" : "copy", 16)} ${a.id === pilotId ? "Управление автопилотом" : "Профиль копирования"}`,
        href: a.id === pilotId ? "/autopilot" : `/copy-trading?profile=${encodeURIComponent(a.id)}` }]);
  // Собственные ставки — основной счёт; Автопилот и профили копирования — отдельные счета того же пользователя.
  const accLabel = (acc) => acc.kind === "main" ? "Собственные ставки" : acc.id === pilotId ? "Автопилот" : (acc.name || "Счёт копирования");
  const manageLink = (acc) => acc.id === pilotId ? "/autopilot" : `/copy-trading?profile=${encodeURIComponent(acc.id)}`;
  const drawSummary = () => patchHTML(main, `<header class="nb-page-head"><div><div class="nb-kicker">NEBULA / ВИРТУАЛЬНЫЕ СРЕДСТВА</div><h1>Портфель</h1><p>Общий капитал всех счетов и подробности выбранного счёта.</p></div><div class="nb-head-links"><a href="/copy-trading">Профили копирования</a><a href="/autopilot">Автопилот</a></div></header>
    <div id="nb-all-accounts" class="nb-all-accounts" aria-live="polite"><div class="nb-panel-loading">Собираем данные по виртуальным счетам…</div></div>
    <div class="nb-account-scope"><div><div class="nb-kicker">ВЫБРАННЫЙ СЧЁТ</div><h2>${esc(accLabel(a))}</h2><p>График, позиции, заявки и история ниже — по выбранному счёту.</p></div>
      ${accountSnapshot.accounts.length > 1 ? `<div class="nb-acc-switch" role="tablist" aria-label="Виртуальные счета">${accountSnapshot.accounts.map((acc) => `<a href="${withQuery({ acc: acc.kind === "main" ? null : acc.id, tab: null })}" class="nb-acc-pill ${acc.id === a.id ? "cur" : ""}" role="tab" aria-selected="${acc.id === a.id}" data-keep-scroll><span>${esc(accLabel(acc))}</span><b>${usd(acc.total)}</b></a>`).join("")}</div>` : ""}</div>
    <div class="pf-grid nb-pf-grid">
      <section class="card pf-value"><div class="pf-top"><div><small>Капитал · ${esc(accLabel(a))}</small><div class="pf-big" data-roll="${esc(usd(a.total))}" data-roll-in data-head-figure>${usd(a.total)}</div><div id="pf-spark" class="pf-spark"></div>
        <div class="${a.day_change >= 0 ? "up" : "down"} small">${signedUsd(a.day_change)} ${delta(a.day_change_pct, 2)} <span class="muted">за сутки</span></div></div>
        <div class="pf-cash"><small>Доступно для торговли</small><b>${usd(a.cash)}</b>${a.reserved ? `<small class="muted">${usd(a.reserved)} в заявках</small>` : ""}</div></div>
        ${a.kind === "main"
          ? `<div class="pf-actions"><button class="btn btn-primary" data-deposit>${icon("plus", 15)} Пополнить</button><button class="btn" data-withdraw>${icon("bank", 15)} Вывести</button></div>`
          : `<div class="pf-actions"><a class="btn btn-primary" href="${manageLink(a)}">${icon(a.id === pilotId ? "pilot" : "copy", 15)} ${a.id === pilotId ? "Управление автопилотом" : "Профиль копирования"}</a></div>`}
        <p class="muted small">Виртуальный счёт в долларах. Цены и комиссии — с живых рынков Polymarket.${a.kind === "main" ? "" : " Переводы — на странице управления."}</p></section>
      <section class="card pf-chart"><div class="pf-top"><div><small>Финансовый результат · ${esc(accLabel(a))}</small><div class="pf-big ${a.profit >= 0 ? "up" : "down"}" data-roll="${esc(signedUsd(a.profit))}" data-roll-in data-how="Результат = капитал сейчас − всё, что внесли, + всё, что вывели. Капитал — деньги, резерв заявок и стоимость позиций по рынку.">${signedUsd(a.profit)}</div><button type="button" class="link-btn pf-share" data-share>${icon("ext", 13)} Поделиться</button>
        <small class="muted">В позициях ${usd(a.positions)} · нереализовано <span class="${a.unrealized >= 0 ? "up" : "down"}">${signedUsd(a.unrealized)}</span></small></div>
        <div class="seg" data-scrub>${WINDOWS.map(([k, l]) => `<a href="${withQuery({ w: k === "1w" ? null : k })}" class="${win === k ? "cur" : ""}" data-keep-scroll>${l}</a>`).join("")}</div></div>
        <div class="nb-chart-disclaimer">График показывает стоимость счёта, включая денежные переводы. Не является графиком торговой доходности.</div><div id="eq-plot"></div></section></div>
    <section class="nb-money-breakdown" aria-label="Состав счёта"><div><span>Вложено</span><strong>${usd(a.invested)}</strong><small>Себестоимость открытых позиций</small></div><div><span>Стоимость сейчас</span><strong>${usd(a.positions)}</strong><small>Оценка открытых позиций</small></div><div><span>Открытый результат</span><strong class="${a.unrealized >= 0 ? "up" : "down"}">${signedUsd(a.unrealized)}</strong><small>Пока не зафиксирован</small></div><div><span>Результат без переоценки</span><strong class="${a.profit - a.unrealized >= 0 ? "up" : "down"}">${signedUsd(a.profit - a.unrealized)}</strong><small>Общий результат − открытый</small></div><div><span>Резерв заявок</span><strong>${usd(a.reserved || 0)}</strong><small>Не доступен для новых входов</small></div></section>
    <section class="pf-where"><div class="card pf-map"><div class="ap2-head"><h3>Где деньги</h3><span class="muted small">по стоимости сейчас</span></div><div id="pf-tree"></div></div>
      <div class="card pf-goal" id="pf-goal"></div></section>
    <nav class="tabs">${TABS.map(([k, l]) => `<a href="${withQuery({ tab: k === "positions" ? null : k })}" class="${tab === k ? "cur" : ""}" data-keep-scroll>${l}</a>`).join("")}</nav>
    <div id="pf-tab"></div>`, { preserve: ["#eq-plot", "#nb-all-accounts", "#pf-tab", "#pf-spark", "#pf-tree", "#pf-goal"] });
  drawSummary();
  goal(main.querySelector("#pf-goal"), a);
  const refreshChart = async (force = false) => {
    if (!force && Date.now() - chartAt < 60000) return;
    chartAt = Date.now();
    try {
      const pts = await api(`/api/account/history?id=${a.id}&window=${win}`, undefined, { signal: scope.signal });
      if (!scope.active()) return;
      const signature = JSON.stringify(pts);
      if (signature === chartSignature) return;
      chartSignature = signature;
      const sp = $("#pf-spark");
      if (sp) sp.innerHTML = spark(pts);
      chart?.destroy();
      chart = lineChart($("#eq-plot"), [{ name: "Стоимость", color: "#9f7aea", area: true, points: pts }], { unit: "$", height: 200, intraday: win === "1d" || win === "1w", empty: "История появится после первых сделок" });
    } catch { /* retain the last chart during temporary network failures */ }
  };
  main.addEventListener("click", (e) => {
    if (e.target.closest("[data-share]")) shareCard({ title: accLabel(a), value: signedUsd(a.profit), sub: `капитал ${usd(a.total)} · виртуальный счёт`, positive: a.profit >= 0 });
  }, { signal: scope.signal });
  const tree = () => api(`/api/account/positions?id=${a.id}&status=open`, undefined, { signal: scope.signal }).then((rows) => {
    if (scope.active()) patchHTML($("#pf-tree"), treemap(rows, a));
  }).catch(() => {});
  const secondary = [refreshChart(true), allAccountSummary(mainAcc, main, accountSnapshot), tree()];
  const host = $("#pf-tab");
  let refreshTab;
  if (tab === "positions") refreshTab = await positionsTab(host, a.id, a.total);
  else if (tab === "orders") {
    await ordersTab(host, a.id);
    refreshTab = () => ordersTab(host, a.id, true);
  } else {
    await historyTab(host, a.id);
    refreshTab = () => historyTab(host, a.id, true);
  }
  scope.refresh(async () => {
    const [next] = await Promise.all([api("/api/accounts/summary", undefined, { signal: scope.signal }), refreshTab?.()]);
    if (!scope.active()) return;
    const current = next.accounts.find((account) => account.id === a.id);
    const freshMain = next.accounts.find((account) => account.kind === "main");
    if (!current) return;
    a = current;
    state.account = freshMain || mainAcc;
    drawSummary();
    await Promise.all([allAccountSummary(freshMain || mainAcc, main, next), refreshChart()]);
  });
  await Promise.all(secondary);
}

async function allAccountSummary(mainAccount, main, data) {
  const host = $("#nb-all-accounts", main);
  if (!host) return;
  let accounts, total, invested, positions, profit, unrealized, cash, pilot;
  try {
    data ||= await api("/api/accounts/summary", undefined, { signal: pageScope(main).signal });
    if (!pageScope(main).active()) return;
    const currentMain = data.accounts.find((account) => account.id === mainAccount.id);
    if (!currentMain) throw new Error("Основной счёт не найден в сводке");
    mainAccount = currentMain;
    pilot = data.accounts.find((account) => account.id === data.autopilot_account_id);
    ({ accounts, total, invested, positions, profit, unrealized, cash } = aggregateVirtualAccounts(
      mainAccount, data.accounts.filter((account) => account.id !== mainAccount.id), null));
  } catch (error) {
    if (!pageScope(main).active()) return;
    host.innerHTML = `<div class="nb-aggregate-warning">${icon("info", 16)} Сводка недоступна: ${esc(error.message)}. Ниже показан основной счёт.</div>`;
    return;
  }
  const profiles = accounts.filter((account) => account.kind === "copy" && account.id !== pilot?.id);
  patchHTML(host, `<div class="nb-aggregate-label"><span class="nb-kicker">ВСЕ ВИРТУАЛЬНЫЕ СЧЕТА</span><small>${accounts.length} счет(а) · внутренние переводы не прибавляются повторно</small></div>
    <div class="nb-aggregate-grid">
      <div class="nb-aggregate-primary"><span>Капитал сейчас</span><strong data-roll="${esc(usd(total))}" data-roll-in data-how="Капитал = свободные деньги + резерв заявок + стоимость открытых позиций по рынку, по всем счетам. Переводы между своими счетами не считаются дважды.">${usd(total)}</strong><small>Деньги, резервы и оценка позиций</small></div>
      <div><span>Вложено</span><strong>${usd(invested)}</strong><small>Себестоимость открытых позиций</small></div>
      <div><span>Стоимость позиций</span><strong>${usd(positions)}</strong><small>По рыночной оценке</small></div>
      <div><span>Свободные средства</span><strong>${usd(cash)}</strong><small>На всех доступных счетах</small></div>
      <div><span>Результат</span><strong class="${profit >= 0 ? "up" : "down"}" data-roll="${esc(signedUsd(profit))}">${signedUsd(profit)}</strong><small>Из них открытый: ${signedUsd(unrealized)}</small></div>
    </div>
`);
}

// 1.30: a small light per position — share of the account and time left to the end
function riskLight(p, total) {
  const share = total > 0 ? (p.value || 0) / total : 0;
  const end = p.end ? Date.parse(p.end) / 1000 : null;
  const days = end ? (end - Date.now() / 1000) / 86400 : null;
  const lvl = share > 0.2 || (p.price != null && p.price < 0.15) ? 2 : share > 0.08 || (days != null && days > 60) ? 1 : 0;
  const why = `${Math.round(share * 100)}% счёта${days != null ? `, до конца ${Math.max(0, Math.round(days))} дн.` : ""}${p.price != null && p.price < 0.15 ? ", исход маловероятен" : ""}`;
  return `<span class="risk-light l${lvl}" data-tip="${["Низкий", "Средний", "Высокий"][lvl]} риск: ${why}"><i></i><i></i><i></i></span>`;
}
const track = (avg, now) => avg == null || now == null ? "" : `<span class="tp-track ${now >= avg ? "up" : "down"}" data-tip="Вход ${cents(avg)} → сейчас ${cents(now)}"><i style="width:${(Math.min(1, now) * 100).toFixed(1)}%"></i><em style="left:${(Math.min(1, avg) * 100).toFixed(1)}%"></em></span>`;
// 1.37 (UI Lab 7, R3): open drawers survive background refreshes (the table is redrawn with them)
const openDrawers = new Set();
const drawerLayers = new Map();   // 1.45: drawer → closing its step of the history
const drawerRow = (p, accountId) => `<tr class="pos-drawer" data-key="${esc(p.token)}:d"><td colspan="6"><div class="pd-in">
    <div class="pd-chart" data-key="pd-${esc(p.token)}" data-token="${esc(p.token)}" data-avg="${p.avg ?? ""}"><small class="muted">Цена за неделю</small></div>
    <div class="pd-acts"><button class="btn btn-sm" data-sell="${p.token}" data-cond="${p.condition}" data-acc="${accountId}" data-max="${p.shares}" data-title="${esc(p.title)}" data-outcome="${esc(yesNo(p.outcome))}">Продать</button>
      <a class="btn btn-sm" href="/event/${esc(p.event_slug)}?contract=${p.condition}">На рынок</a></div></div></td></tr>`;
export function positionsTable(rows, accountId, total = 0) {
  return `<table class="table position-table account-table"><thead><tr><th>Рынок</th><th class="num">Ср. → текущая</th><th class="num">Вложено</th><th class="num">Стоимость</th><th class="num">Выплата при выигрыше</th><th></th></tr></thead><tbody>
    ${rows.map((p) => {
      const ret = p.pnl != null && p.cost ? (p.pnl / p.cost) * 100 : null;
      return `<tr data-key="${esc(p.token)}"><td class="account-market"><a class="ev-cell" href="/event/${esc(p.event_slug)}?contract=${p.condition}">${thumb(p.image, 32)}<span>${esc(p.title)}<small class="block"><span class="pill ${/^no$/i.test(p.outcome) ? "pill-red" : "pill-green"}">${esc(yesNo(p.outcome))}</span> ${fmtShares(p.shares)} акц. ${total ? riskLight(p, total) : ""}</small>${track(p.avg, p.price)}</span></a></td>
      <td class="num" data-label="Ср. → текущая"><span class="cell-value">${cents(p.avg)} → ${cents(p.price)}</span></td><td class="num" data-label="Вложено"><span class="cell-value">${usd(p.cost)}</span></td>
      <td class="num" data-label="Стоимость"><span class="cell-value">${usd(p.value)}<small class="block ${(p.pnl || 0) >= 0 ? "up" : "down"}">${p.pnl != null ? signedUsd(p.pnl) : ""} ${ret != null ? "(" + ret.toFixed(1) + "%)" : ""}</small></span></td>
      <td class="num" data-label="Выплата при выигрыше"><span class="cell-value">${p.to_win != null ? usd(p.to_win) : "—"}${p.to_win != null && p.cost != null ? `<small class="block ${(p.to_win - p.cost) >= 0 ? "up" : "down"}">Прибыль: ${signedUsd(p.to_win - p.cost)}</small>` : ""}</span></td>
      <td class="num account-actions"><button class="btn btn-sm" data-sell="${p.token}" data-cond="${p.condition}" data-acc="${accountId}" data-max="${p.shares}" data-title="${esc(p.title)}" data-outcome="${esc(yesNo(p.outcome))}">Продать</button>
        <button class="icon-btn pd-tg" data-drawer="${esc(p.token)}" aria-expanded="${openDrawers.has(p.token)}" aria-label="Подробнее о позиции">${icon("down", 16)}</button></td></tr>${openDrawers.has(p.token) ? drawerRow(p, accountId) : ""}`;
    }).join("")}</tbody></table>`;
}

// the drawer's chart and what-if are filled after the table is on screen; both are kept by patchHTML (data-ui-own)
export function fillDrawers(host, rows) {
  for (const box of host.querySelectorAll(".pd-chart")) {
    if (box._loading || box.querySelector("svg")) continue;
    box._loading = true;
    api(`/api/prices?token=${encodeURIComponent(box.dataset.token)}&window=1w`, undefined, { background: true }).then((res) => {
      const pts = unwrap(res) || [];
      if (pts.length < 2 || !box.isConnected) return;
      const W = Math.max(200, box.clientWidth), H = 64, vals = pts.map((x) => x[1]), avg = Number(box.dataset.avg) || null;
      const lo = Math.min(...vals, avg ?? 1) - 0.01, hi = Math.max(...vals, avg ?? 0) + 0.01;
      const x = (i) => (i / (pts.length - 1)) * W, y = (v) => H - 4 - ((v - lo) / (hi - lo)) * (H - 8);
      const up = vals[vals.length - 1] >= (avg ?? vals[0]);
      box.insertAdjacentHTML("beforeend", `<svg data-ui-own viewBox="0 0 ${W} ${H}" preserveAspectRatio="none" aria-label="Цена за неделю: ${cents(vals[0])} → ${cents(vals[vals.length - 1])}">
        ${avg != null ? `<line x1="0" x2="${W}" y1="${y(avg).toFixed(1)}" y2="${y(avg).toFixed(1)}" stroke="#a99dc6" stroke-dasharray="3 4" vector-effect="non-scaling-stroke"/>` : ""}
        <path d="${vals.map((v, i) => `${i ? "L" : "M"}${x(i).toFixed(1)},${y(v).toFixed(1)}`).join("")}" fill="none" stroke="${up ? "#5ee7a0" : "#ff7186"}" stroke-width="2" vector-effect="non-scaling-stroke"/></svg>`);
    }).catch(() => {});
  }
}

document.addEventListener("click", (e) => {
  const b = e.target.closest("[data-sell]");
  if (b) sellDialog(b.dataset);
});

function sellDialog(d0) {
  const max = Number(d0.max);
  const d = modal("Продать позицию", `<p><b>${esc(d0.title)}</b> · ${esc(d0.outcome)}</p>
    <form class="form" id="sell-form"><label>Акции (у вас ${fmtShares(max)})<input name="shares" type="number" min="0.01" step="0.01" max="${max}" value="${max}" required></label>
    <div class="chips">${[25, 50, 75, 100].map((v) => `<button type="button" class="chip" data-part="${v}">${v === 100 ? "Макс." : v + "%"}</button>`).join("")}</div>
    <div class="tk-summary" id="sell-sum"></div><p class="form-error" hidden></p>
    <button class="btn btn-primary btn-block">Продать по рынку</button></form>`);
  const f = $("#sell-form", d);
  let timer = 0;
  const base = { condition: d0.cond, token: d0.sell, side: "sell", type: "market", account: Number(d0.acc) };
  const quote = () => {
    clearTimeout(timer);
    timer = setTimeout(async () => {
      try {
        const r = await api("/api/quote", { ...base, shares: Number(f.shares.value) || 1 });
        $("#sell-sum", d).innerHTML = `<div><span>Ср. цена</span><span>${cents(r.avg)}</span></div>${r.fees ? `<div><span>Комиссия</span><span>${usd(r.fees)}</span></div>` : ""}<div><span>Вы получите</span><span><b class="up">${usd(r.receive)}</b></span></div>`;
      } catch (err) {
        $("#sell-sum", d).innerHTML = `<p class="form-error">${esc(err.message)}</p>`;
      }
    }, 250);
  };
  f.shares.oninput = quote;
  // 1.37 (UI Lab 7, H1): selling every share on a touch screen — hold, read, pull up
  holdUpConfirm(f.querySelector("button.btn-primary"), {
    when: () => Number(f.shares.value) >= max - 1e-6,
    summary: () => `<b>Продать все акции</b><p class="muted small" style="margin:4px 0 0">${esc(d0.title)} · ${esc(d0.outcome)}</p>${$("#sell-sum", d).innerHTML ? `<div class="tk-summary">${$("#sell-sum", d).innerHTML}</div>` : ""}`,
  });
  f.addEventListener("click", (e) => {
    const c = e.target.closest("[data-part]");
    if (!c) return;
    f.shares.value = c.dataset.part === "100" ? max : Math.floor((max * Number(c.dataset.part)) / 100 * 100) / 100;
    quote();
  });
  quote();
  f.onsubmit = guardSubmit(f, async (e) => {
    e.preventDefault();
    try {
      const o = await api("/api/order", { ...base, shares: Math.min(max, Number(f.shares.value)) });
      d.close();
      toast(`Продано ${fmtShares(o.filled)} акц. по ${cents(o.avg)}`, "good");
      await loadSession();
      header();
      go(location.pathname + location.search);
    } catch (err) {
      const el = $(".form-error", f);
      el.textContent = err.message;
      el.hidden = false;
    }
  });
}

async function positionsTab(host, aid, total = 0) {
  const $ = (selector, root = host) => root.querySelector(selector);
  const q = route().q;
  const status = q.get("status") === "closed" ? "closed" : "open";
  const sort = q.get("sort") || "value";
  host.innerHTML = `<div class="filters-row"><div class="search-inline">${icon("search", 15)}<input id="p-q" type="search" placeholder="Поиск по рынку" value="${esc(q.get("q") || "")}" aria-label="Поиск по рынку"></div>
    <select id="p-status" class="input-sm"><option value="open">Активные</option><option value="closed" ${status === "closed" ? "selected" : ""}>Закрытые</option></select>
    <select id="p-sort" class="input-sm" ${status === "closed" ? "hidden" : ""}><option value="value">По стоимости</option><option value="pnl">По прибыли, $</option><option value="ret">По прибыли, %</option><option value="cost">По вложенному</option><option value="name">По алфавиту</option><option value="recent">Недавние</option></select></div>
    <div class="tablewrap" id="p-table"><div class="sk-block tall"></div></div>`;
  $("#p-sort").value = sort;
  $("#p-status").onchange = (e) => go(withQuery({ status: e.target.value === "closed" ? "closed" : null }));
  $("#p-sort").onchange = (e) => go(withQuery({ sort: e.target.value === "value" ? null : e.target.value }));
  let rows;
  try {
    rows = await api(`/api/account/positions?id=${aid}&status=${status}`);
  } catch (e) {
    patchHTML($("#p-table"), errorBox(e, false));
    return;
  }
  const draw = () => {
    const phrase = $("#p-q").value.trim().toLowerCase();
    let list = rows.filter((r) => !phrase || r.title.toLowerCase().includes(phrase) || r.outcome.toLowerCase().includes(phrase));
    const key = { value: (r) => r.value ?? 0, pnl: (r) => r.pnl ?? 0, ret: (r) => (r.cost ? (r.pnl ?? 0) / r.cost : 0), cost: (r) => r.cost, recent: (r) => r.updated }[sort];
    if (sort === "name") list.sort((a, b) => a.title.localeCompare(b.title, "ru"));
    else if (key) list.sort((a, b) => key(b) - key(a));
    if (!list.length) {
      if (phrase && rows.length) {
        patchHTML($("#p-table"), emptyBox("По запросу ничего не найдено", "Попробуйте другое название рынка или очистите поиск.", '<button type="button" class="btn" data-clear-position-search>Очистить поиск</button>'));
        $("[data-clear-position-search]").onclick = () => {
          $("#p-q").value = "";
          replaceQuery({ q: null });
          draw();
          $("#p-q").focus();
        };
        return;
      }
      patchHTML($("#p-table"), emptyBox(status === "open" ? "Нет открытых позиций" : "Нет закрытых позиций", status === "open" ? "Откройте любой рынок и купите исход в тикете." : "", status === "open" ? '<a class="btn btn-primary" href="/markets">Открыть рынки</a>' : ""));
      return;
    }
    // 1.37 (UI Lab 7, R3): the ▾ of a row opens its drawer
    $("#p-table").onclick = (ev) => {
      const t = ev.target.closest("[data-drawer]");
      if (!t) return;
      const k = t.dataset.drawer;
      if (openDrawers.has(k)) { openDrawers.delete(k); drawerLayers.get(k)?.(); drawerLayers.delete(k); }
      else {
        openDrawers.add(k);
        // 1.45: the phone's back folds the drawer
        drawerLayers.set(k, pushLayer(() => { openDrawers.delete(k); drawerLayers.delete(k); draw(); }));
      }
      draw();
    };
    // 1.36 (UI Lab 6, M2): on a phone an open position is sold by swiping its row to the left
    // 1.44 (С3): right — to the market of the position (selling needs the ticket's confirmation, moving to a page does not)
    if (status === "open") swipeRows($("#p-table"), "tr[data-key]:not(.pos-drawer)", (row) => row.querySelector("[data-sell]")?.click(), { part: "td", label: "Продать",
      right: { label: "На рынок", onCommit: (row) => { const a = row.querySelector('a[href^="/event/"]'); if (a) go(a.getAttribute("href")); } } });
    patchHTML($("#p-table"), status === "open" ? positionsTable(list, aid, total)
      : `<table class="table account-table"><thead><tr><th>Рынок</th><th>Итог</th><th class="num">Реализовано</th><th class="num">Закрыта</th></tr></thead><tbody>
        ${list.map((p) => `<tr data-key="${esc(p.token)}"><td class="account-market"><a class="ev-cell" href="/event/${esc(p.event_slug)}">${thumb(p.image, 28)}<span>${esc(p.title)} <small class="muted">${esc(yesNo(p.outcome))}</small></span></a></td>
          <td data-label="Итог"><span class="cell-value">${p.status === "redeemed" ? `<span class="badge ${p.payout > 0 ? "badge-green" : "badge-red"}">${p.payout > 0 ? "Выигрыш" : "Проигрыш"}</span>` : '<span class="badge badge-gray">Продана</span>'}</span></td>
          <td class="num ${p.realized >= 0 ? "up" : "down"}" data-label="Реализовано"><span class="cell-value">${signedUsd(p.realized)}</span></td><td class="num small" data-label="Закрыта"><span class="cell-value">${dateTime(p.updated)}</span></td></tr>`).join("")}</tbody></table>`);
    if (status === "open") fillDrawers($("#p-table"), list);
  };
  $("#p-q").oninput = () => {
    replaceQuery({ q: $("#p-q").value.trim() || null });
    draw();
  };
  draw();
  return async () => {
    const next = await api(`/api/account/positions?id=${aid}&status=${status}`);
    if (!pageScope(host).active()) return;
    rows = next;
    draw();
  };
}

async function ordersTab(host, aid, update = false) {
  const $ = (selector, root = host) => root.querySelector(selector);
  if (!update) host.innerHTML = '<div class="tablewrap" id="o-table"><div class="sk-block tall"></div></div>';
  try {
    const rows = await api(`/api/account/orders?id=${aid}&status=open`);
    patchHTML($("#o-table"), rows.length ? `<table class="table account-table"><thead><tr><th>Рынок</th><th>Сторона</th><th class="num">Цена</th><th class="num">Исполнено</th><th class="num">Сумма</th><th>Срок</th><th></th></tr></thead><tbody>
      ${rows.map((o) => `<tr data-key="${o.id}"><td class="account-market"><a class="ev-cell" href="/event/${esc(o.event_slug)}?contract=${o.condition}">${thumb(o.image, 28)}<span>${esc(o.title)} <small class="muted">${esc(yesNo(o.outcome))}</small></span></a></td>
        <td data-label="Сторона"><span class="cell-value"><span class="side ${o.side === "buy" ? "buy" : "sell"}">${o.side === "buy" ? "Покупка" : "Продажа"}</span></span></td><td class="num" data-label="Цена"><span class="cell-value">${cents(o.price)}</span></td>
        <td class="num" data-label="Исполнено"><span class="cell-value">${fmtShares(o.filled)} / ${fmtShares(o.shares)}</span></td><td class="num" data-label="Сумма"><span class="cell-value">${usd(o.shares * o.price)}</span></td>
        <td class="small" data-label="Срок"><span class="cell-value">${o.expires ? dateTime(o.expires) : "Без срока"}</span></td><td class="num account-actions"><button class="btn btn-sm btn-danger-ghost" data-cancel="${o.id}">Отменить</button></td></tr>`).join("")}</tbody></table>`
      : emptyBox("Открытых заявок нет", "Лимитные заявки, которые ещё не исполнились, появятся здесь.", '<a class="btn" href="/markets">Открыть рынки</a>'));
    host.onclick = async (e) => {
      const b = e.target.closest("[data-cancel]");
      if (!b || !(await confirmBox("Отменить заявку?", "Зарезервированные средства вернутся на счёт.", "Отменить заявку", true))) return;
      try {
        await api("/api/order/cancel", { id: Number(b.dataset.cancel) });
        toast("Заявка отменена");
        await loadSession();
        header();
        ordersTab(host, aid);
      } catch (err) {
        toast(err.message, "bad");
      }
    };
  } catch (e) {
    if (update || !pageScope(host).active()) throw e;
    patchHTML($("#o-table"), errorBox(e, false));
  }
}

const LEDGER = { deposit: "Пополнение", withdraw: "Вывод", transfer_in: "Перевод на счёт", transfer_out: "Перевод со счёта", trade: "Сделка",
  reserve: "Резерв заявки", release: "Возврат резерва", redeem: "Погашение" };

async function historyTab(host, aid, update = false) {
  const $ = (selector, root = host) => root.querySelector(selector);
  const q = route().q;
  const kind = q.get("kind") === "orders" ? "orders" : "ledger";
  if (!update) host.innerHTML = `<div class="filters-row"><div class="seg"><a href="${withQuery({ kind: null })}" class="${kind === "ledger" ? "cur" : ""}" data-keep-scroll>Движение средств</a><a href="${withQuery({ kind: "orders" })}" class="${kind === "orders" ? "cur" : ""}" data-keep-scroll>Заявки</a></div></div>
    <div class="tablewrap" id="h-table"><div class="sk-block tall"></div></div>`;
  try {
    if (kind === "orders") {
      const rows = await api(`/api/account/orders?id=${aid}&status=done`);
      const st = { filled: ["Исполнена", "badge-green"], cancelled: ["Отменена", "badge-gray"], expired: ["Истекла", "badge-gray"], rejected: ["Отклонена", "badge-red"] };
      patchHTML($("#h-table"), rows.length ? `<table class="table account-table"><thead><tr><th>Время</th><th>Рынок</th><th>Тип</th><th class="num">Акции</th><th class="num">Ср. цена</th><th class="num">Комиссия</th><th>Статус</th></tr></thead><tbody>
        ${rows.map((o) => `<tr data-key="${o.id}"><td class="small" data-label="Время"><span class="cell-value">${dateTime(o.created)}</span></td><td class="account-market"><a class="ev-cell" href="/event/${esc(o.event_slug)}">${thumb(o.image, 24)}<span>${esc(o.title)} <small class="muted">${esc(yesNo(o.outcome))}</small></span></a></td>
          <td data-label="Тип"><span class="cell-value"><span class="side ${o.side === "buy" ? "buy" : "sell"}">${o.side === "buy" ? "Покупка" : "Продажа"}</span> <small class="muted">${o.type === "limit" ? "лимит" : "рынок"}${o.source === "copy" ? " · копия" : ""}</small></span></td>
          <td class="num" data-label="Акции"><span class="cell-value">${fmtShares(o.filled)}</span></td><td class="num" data-label="Ср. цена"><span class="cell-value">${cents(o.avg)}</span></td><td class="num" data-label="Комиссия"><span class="cell-value">${usd(o.fees)}</span></td>
          <td data-label="Статус"><span class="cell-value"><span class="badge ${(st[o.status] || ["", "badge-gray"])[1]}">${(st[o.status] || [o.status])[0]}</span>${o.reason ? `<small class="muted block">${esc(o.reason)}</small>` : ""}</span></td></tr>`).join("")}</tbody></table>` : emptyBox("Заявок ещё не было"));
    } else {
      const rows = await api(`/api/account/activity?id=${aid}`);
      patchHTML($("#h-table"), rows.length ? `<table class="table account-table"><thead><tr><th>Время</th><th>Операция</th><th>Описание</th><th class="num">Сумма</th><th class="num">Баланс</th></tr></thead><tbody>
        ${rows.map((r) => `<tr data-key="${r.id}"><td class="small" data-label="Время"><span class="cell-value">${dateTime(r.at)}</span></td><td data-label="Операция"><span class="cell-value">${esc(LEDGER[r.kind] || r.kind)}</span></td><td class="small" data-label="Описание"><span class="cell-value">${esc(r.note || "") || "—"}</span></td>
          <td class="num ${r.amount >= 0 ? "up" : "down"}" data-label="Сумма"><span class="cell-value">${signedUsd(r.amount)}</span></td><td class="num" data-label="Баланс"><span class="cell-value">${usd(r.balance_after)}</span></td></tr>`).join("")}</tbody></table>` : emptyBox("Операций нет"));
    }
  } catch (e) {
    if (update || !pageScope(host).active()) throw e;
    patchHTML($("#h-table"), errorBox(e, false));
  }
}


// ------------------------------------------------------------------ 1.30: where the money is, a goal
function treemap(rows, a) {
  const parts = rows.filter((r) => (r.value || 0) > 0.005).sort((x, y) => y.value - x.value);
  const top = parts.slice(0, 5).map((r) => [r.title, r.value, `/event/${r.event_slug}`]);
  const other = parts.slice(5).reduce((s2, r) => s2 + r.value, 0);
  if (other > 0.005) top.push([`Ещё ${parts.length - 5}`, other, ""]);
  if ((a.cash || 0) > 0.005) top.push(["Свободно", a.cash, ""]);
  const sum = top.reduce((s2, x) => s2 + x[1], 0);
  if (!top.length || !sum) return '<div class="ap-empty-inline">Денег на счёте нет.</div>';
  const COL = ["rgba(159,122,234,.5)", "rgba(236,72,153,.42)", "rgba(103,232,249,.32)", "rgba(245,201,106,.34)", "rgba(94,231,160,.3)", "rgba(155,145,170,.25)", "rgba(255,255,255,.08)"];
  return `<div class="pf-tm">${top.map(([n, v, href], i) => {
    const w = (v / sum) * 100;
    const tag = href ? "a" : "div";
    return `<${tag} ${href ? `href="${esc(href)}"` : ""} style="flex:${w.toFixed(2)};background:${n === "Свободно" ? COL[6] : COL[i]}" data-tip="${esc(n)} · ${usd(v)} · ${Math.round(w)}%"><b>${esc(n.length > 34 ? n.slice(0, 33) + "…" : n)}</b><small>${usd(v)} · ${Math.round(w)}%</small></${tag}>`;
  }).join("")}</div>`;
}
function goal(box, a) {
  if (!box) return;
  const key = "nb:goal:" + a.id;
  let g = 0;
  try { g = Number(localStorage.getItem(key)) || 0; } catch { /* private mode */ }
  const draw = () => {
    if (!g) {
      box.innerHTML = `<div class="ap2-head"><h3>Цель капитала</h3></div><p class="muted small">Поставьте цель — покажем, сколько осталось.</p><form class="pf-goal-f"><input type="number" min="1" step="1" name="g" placeholder="$ ${Math.round((a.total || 100) * 2)}" aria-label="Цель в долларах"><button class="btn btn-sm">Поставить</button></form>`;
    } else {
      const k = Math.max(0, Math.min(1, (a.total || 0) / g));
      box.innerHTML = `<div class="ap2-head"><h3>Цель капитала</h3><button type="button" class="link-btn" data-goal-reset>Изменить</button></div>
        <div class="row-between"><b>${usd(a.total)} из ${usd(g)}</b><span class="muted small">${Math.round(k * 100)}%</span></div>
        <div class="pf-goal-bar"><i style="width:${(k * 100).toFixed(1)}%"></i>${[25, 50, 75].map((m) => `<em style="left:${m}%"></em>`).join("")}</div>
        <p class="muted small">${k >= 1 ? "Цель достигнута 🎯" : `Осталось ${usd(g - (a.total || 0))}`}</p>`;
    }
  };
  box.onsubmit = (e) => { e.preventDefault(); g = Number(e.target.g.value) || 0; try { localStorage.setItem(key, String(g)); } catch { /* private */ } draw(); };
  box.onclick = (e) => { if (e.target.closest("[data-goal-reset]")) { g = 0; try { localStorage.removeItem(key); } catch { /* private */ } draw(); } };
  draw();
}
