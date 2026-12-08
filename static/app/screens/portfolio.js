// Портфель (PortfolioScreen.kt): счёт на выбор, капитал и его разбивка, график капитала, позиции с продажей,
// заявки с отменой, закрытые ставки, движение денег; пополнить, вывести, перевести.
import { api, errorText } from "../lib/api.js";
import { esc, usd, signedUsd, cents, shares, ago, signClass, cleanNames } from "../lib/fmt.js";
import { pic, sk, seg, errorRow, empty, on, tell, sheet, busy, haptic, offerOrCommit } from "../lib/ui.js";
import { icon } from "../lib/icons.js";
import { probChart, openTicket } from "../lib/market.js";
import { emit } from "../lib/state.js";
import { BASE } from "../main.js";

const TABS = [["open", "Позиции"], ["orders", "Заявки"], ["closed", "Закрытые"], ["ledger", "Движение"]];
const WINDOWS = [["1d", "День"], ["1w", "Неделя"], ["1m", "Месяц"], ["all", "Всё"]];
const KINDS = { deposit: "Пополнение", withdraw: "Вывод", transfer_in: "Перевод на счёт", transfer_out: "Перевод со счёта", buy: "Покупка", sell: "Продажа",
  trade: "Сделка", fee: "Комиссия", redeem: "Выплата по итогу", payout: "Выплата по итогу", reserve: "Резерв заявки", release: "Возврат резерва" };
const yn = (n) => n === "Yes" ? "Да" : n === "No" ? "Нет" : n;
const dayOf = (at) => new Date(at * 1000).toLocaleDateString("ru-RU", { day: "numeric", month: "long" });

export default async function portfolio(ctx) {
  ctx.title("Портфель");
  const { el } = ctx;
  let tab = ctx.query.get("tab") || "open", win = "1w", sum = null;
  let accId = +ctx.query.get("acc") || null;
  el.innerHTML = `<h1 class="h1">Портфель</h1><div data-accs></div><div data-hero>${sk(190)}</div>
    <div class="tile"><div class="chart-box" data-chart style="min-height:160px">${sk(160)}</div><div data-win style="margin-top:8px">${seg(WINDOWS, win)}</div></div>
    <div class="tabs fit" role="tablist" data-tabs>${TABS.map(([v, l]) => `<button type="button" class="tab" role="tab" data-tab="${v}" aria-selected="${v === tab}">${l}</button>`).join("")}</div>
    <div data-list>${sk(240)}</div>
    <a class="tile li ext-link" href="${BASE}/wallets"><span class="mic">${icon("bank", 18)}</span><span class="main"><b>Мои кошельки на других площадках</b><small>Polymarket и Limitless по адресу — только чтение</small></span>${icon("next", 14)}</a>`;
  const $ = (q) => el.querySelector(q);
  const label = (a) => a.kind === "main" ? "Собственные ставки" : a.id === sum?.autopilot_account_id ? "Автопилот" : (a.name || "Копирование");

  async function head() {
    try {
      sum = await api("/api/accounts/summary");
      if (!ctx.active()) return;
      const accs = sum?.accounts || [];
      if (!accId || !accs.some((a) => a.id === accId)) accId = accs.find((a) => a.kind === "main")?.id || accs[0]?.id;
      const a = accs.find((x) => x.id === accId);
      $("[data-accs]").innerHTML = accs.length > 1 ? `<div class="chips">${accs.map((x) => `<button type="button" class="chip ${x.id === accId ? "on" : ""}" data-acc="${x.id}">${esc(label(x))}</button>`).join("")}</div>` : "";
      if (!a) { $("[data-hero]").innerHTML = empty("Счёта нет", ""); return; }
      const parts = [["Свободно", a.cash, "#4FDF9C"], ["В заявках", a.reserved, "#FFC86B"], ["В ставках", a.positions, "#9F84FF"]];
      const total = Math.max(0.01, parts.reduce((t, p) => t + Math.max(0, +p[1] || 0), 0));
      $("[data-hero]").innerHTML = `<div class="tile hero"><div class="row"><span class="muted small grow">${esc(label(a))}${a.paused ? " · на паузе" : ""}</span>
          ${Number.isFinite(+a.day_change) ? `<span class="day-pill ${a.day_change >= -0.004 ? "up" : "down"} money">${signedUsd(a.day_change)} сегодня</span>` : ""}</div>
        <div class="big money" style="margin:6px 0 10px">${usd(a.total)}</div>
        <div class="bar" style="background:rgba(255,255,255,.1)">${parts.map(([, v, c]) => `<i style="width:${Math.max(0, v) / total * 100}%;background:${c}"></i>`).join("")}</div>
        <div class="grid3" style="margin-top:10px">${parts.map(([l, v, c]) => `<div class="fig"><small><span style="color:${c}">●</span> ${l}</small><b class="money">${usd(v)}</b></div>`).join("")}</div>
        <div class="grid2" style="margin-top:10px"><div class="fig"><small>Прибыль всего</small><b class="${signClass(a.profit)} money">${signedUsd(a.profit)}</b></div>
          <div class="fig"><small>К цене входа</small><b class="${signClass(a.unrealized)} money">${signedUsd(a.unrealized)}</b></div></div>
        <div class="grid3" style="margin-top:12px">
          <button type="button" class="key small" data-money="deposit">${icon("plus", 16)}Пополнить</button>
          <button type="button" class="key small white" data-money="withdraw">${icon("minus", 16)}Вывести</button>
          ${a.kind === "main" ? (accs.length > 1 ? `<button type="button" class="key small white" data-money="transfer">${icon("swap", 16)}Перевести</button>` : "") : `<button type="button" class="key small white" data-money="topup">${icon("swap", 16)}С основного</button>`}
        </div></div>`;
    } catch (e) { if (ctx.active()) errorRow($("[data-hero]"), e, head); }
  }

  async function chart() {
    if (!accId) return;
    try {
      const pts = await api(`/api/account/history?id=${accId}&window=${win}`);
      if (!ctx.active()) return;
      const host = $("[data-chart]");
      if (!pts || pts.length < 2) { host.innerHTML = `<div class="empty small" style="padding:30px 0">График появится через час работы счёта</div>`; return; }
      const lo = Math.min(...pts.map((p) => p[1])), hi = Math.max(...pts.map((p) => p[1]));
      const span = Math.max(1, hi - lo);
      probChart(host, [{ name: "Капитал", color: pts[pts.length - 1][1] >= pts[0][1] ? "#087D4D" : "#CC2C42", points: pts.map(([t, v]) => [t, 0.1 + 0.8 * (v - lo) / span]) }], { height: 160 });
      host.querySelectorAll("svg text").forEach((t) => { if (/%$/.test(t.textContent)) t.remove(); });
      host.querySelector(".chart-tip")?.remove();
      host.insertAdjacentHTML("afterbegin", `<div class="row tiny muted" style="justify-content:space-between"><span class="money">${usd(lo)}</span><span class="money">${usd(hi)}</span></div>`);
    } catch { $("[data-chart]").innerHTML = ""; }
  }

  async function list() {
    const host = $("[data-list]");
    if (!accId) return;
    try {
      if (tab === "open" || tab === "closed") {
        const rows = await api(`/api/account/positions?id=${accId}&status=${tab}`);
        if (!ctx.active()) return;
        if (!rows?.length) { host.innerHTML = empty(tab === "open" ? "Открытых ставок нет" : "Закрытых ставок пока нет", tab === "open" ? "Купите исход на странице рынка — он появится здесь." : "", { ic: "chart", action: tab === "open" ? `<a class="key small" href="${BASE}/markets">К рынкам</a>` : "" }); return; }
        const total = rows.reduce((t, p) => t + (+p.value || 0), 0);
        host.innerHTML = `<div class="tile">${tab === "open" ? `<div class="row small muted" style="margin-bottom:4px"><span class="grow">${rows.length} ставок</span><span class="money">${usd(total)}</span></div>` : ""}
          <div class="list">${rows.map((p) => {
            const pnl = tab === "open" ? p.pnl : p.realized;
            return `<div class="li"><a href="${BASE}/event/${encodeURIComponent(p.event_slug)}">${pic(p.image, p.title, "")}</a>
              <a class="main" href="${BASE}/event/${encodeURIComponent(p.event_slug)}"><b>${esc(p.title)}</b><small>«${esc(yn(p.outcome))}» · ${shares(p.shares)} акц. · вход ${cents(p.avg)}${tab === "open" && p.price != null ? " → " + cents(p.price) : ""}</small></a>
              <span class="side"><b class="money">${tab === "open" ? usd(p.value) : p.status === "redeemed" ? "выплата" : "продано"}</b><small class="${signClass(pnl)} money">${signedUsd(pnl)}</small></span>
              ${tab === "open" ? `<button type="button" class="key white small" data-sell="${esc(p.event_slug)}" data-cond="${esc(p.condition)}" data-tok="${esc(p.token)}" data-sh="${p.shares}" aria-label="Продать">${icon("down", 14)}</button>` : ""}</div>`;
          }).join("")}</div></div>`;
      } else if (tab === "orders") {
        const [openRows, done] = await Promise.all([api(`/api/account/orders?id=${accId}&status=open`), api(`/api/account/orders?id=${accId}&status=done`)]);
        if (!ctx.active()) return;
        const row = (o, live) => `<div class="li" data-order="${o.id}">${pic(o.image, o.title, "sm")}<span class="main"><b>${esc(o.title)}</b>
          <small>${o.side === "buy" ? "Купить" : "Продать"} «${esc(yn(o.outcome))}» · ${o.type === "limit" ? "по " + cents(o.price) : "рыночная"} · ${shares(o.shares || o.filled)} акц.</small></span>
          <span class="side">${live ? `<button type="button" class="key white small" data-cancel="${o.id}">Отменить</button>` : `<small class="muted">${o.status === "filled" ? "исполнена" : o.status === "cancelled" ? "отменена" : esc(o.status)}</small><small class="muted">${ago(o.updated || o.created)}</small>`}</span></div>`;
        host.innerHTML = (openRows?.length ? `<div class="tile"><b>Ждут исполнения</b><div class="list">${openRows.map((o) => row(o, true)).join("")}</div></div>` : "")
          + (done?.length ? `<div class="tile"><b>Исполненные и отменённые</b><div class="list">${done.slice(0, 60).map((o) => row(o, false)).join("")}</div></div>` : "")
          || empty("Заявок нет", "Лимитная заявка ждёт своей цены — её можно выставить в тикете.", { ic: "chart" });
      } else {
        const rows = await api(`/api/account/activity?id=${accId}`);
        if (!ctx.active()) return;
        if (!rows?.length) { host.innerHTML = empty("Движений пока нет", ""); return; }
        let day = "";
        host.innerHTML = `<div class="tile"><div class="list">${rows.map((r) => {
          const d = dayOf(r.at), h = d !== day ? `<div class="day-h">${d}</div>` : "";
          day = d;
          return h + `<div class="li"><span class="main"><b>${esc(KINDS[r.kind] || r.kind)}</b><small>${esc(cleanNames(r.note || ""))}</small></span>
            <span class="side"><b class="${signClass(r.amount)} money">${signedUsd(r.amount)}</b><small class="muted money">остаток ${usd(r.balance_after)}</small></span></div>`;
        }).join("")}</div></div>`;
      }
    } catch (e) { if (ctx.active()) errorRow(host, e, list); }
  }

  on(el, "click", "[data-acc]", (e, b) => { accId = +b.dataset.acc; ctx.setQuery({ acc: accId }); head(); chart(); list(); });
  on(el, "click", "[data-tab]", (e, b) => {
    tab = b.dataset.tab; ctx.setQuery({ tab: tab === "open" ? null : tab });
    el.querySelectorAll("[data-tab]").forEach((x) => x.setAttribute("aria-selected", String(x === b)));
    $("[data-list]").innerHTML = sk(240); list();
  });
  on(el, "click", "[data-win] [data-seg]", (e, b) => { win = b.dataset.seg; el.querySelectorAll("[data-win] [data-seg]").forEach((x) => x.setAttribute("aria-selected", String(x === b))); chart(); });
  on(el, "click", "[data-sell]", async (e, b) => {
    const restore = busy(b, "");
    try {
      const ev = (await api(`/api/event?slug=${encodeURIComponent(b.dataset.sell)}`))?.data;
      const c = ev?.contracts?.find((x) => x.condition === b.dataset.cond);
      if (!c) { tell("Рынок не найден"); return; }
      openTicket({ event: ev, contract: c, outcome: Math.max(0, c.outcomes.findIndex((o) => o.token === b.dataset.tok)), side: "sell", account: accId, shares: +b.dataset.sh, onDone: refresh });
    } catch (x) { tell(errorText(x)); } finally { restore(); }
  });
  on(el, "click", "[data-cancel]", (e, b) => {
    const row = b.closest("[data-order]");
    offerOrCommit("Заявка будет отменена", {
      apply: () => { row.hidden = true; },
      revert: () => { row.hidden = false; },
      commit: async () => { try { await api("/api/order/cancel", { id: +b.dataset.cancel }); emit("account", {}); refresh(); } catch (x) { row.hidden = false; tell(errorText(x)); } },
    });
  });
  on(el, "click", "[data-money]", (e, b) => moneySheet(b.dataset.money));

  function moneySheet(kind) {
    const accs = sum?.accounts || [];
    const a = accs.find((x) => x.id === accId);
    const others = accs.filter((x) => x.kind !== "main");
    const title = { deposit: "Пополнить счёт", withdraw: "Вывести со счёта", transfer: "Перевести на другой счёт", topup: "Перевести с основного счёта" }[kind];
    const s = sheet(title, `<p class="muted small" style="margin:0">${kind === "deposit" ? "Деньги виртуальные: пополнение просто добавляет сумму на счёт." : kind === "withdraw" ? `Свободно: <b class="money">${usd(a?.cash)}</b>` : `На основном свободно: <b class="money">${usd(accs.find((x) => x.kind === "main")?.cash)}</b>`}</p>
      ${kind === "transfer" ? `<label class="field"><span>Куда</span><select class="input" data-to>${others.map((x) => `<option value="${x.id}">${esc(label(x))}</option>`).join("")}</select></label>` : ""}
      <label class="field"><span>Сумма, $</span><input class="input big-in" inputmode="decimal" data-amt></label>
      <div class="chips">${[50, 100, 500, 1000].map((v) => `<button type="button" class="chip" data-v="${v}">$${v}</button>`).join("")}</div>
      <div class="err-line small" hidden></div><button type="button" class="key wide" data-ok>${kind === "withdraw" ? "Вывести" : kind === "deposit" ? "Пополнить" : "Перевести"}</button>`);
    const amt = s.body.querySelector("[data-amt]"), err = s.body.querySelector(".err-line");
    on(s.body, "click", "[data-v]", (ev, x) => { amt.value = x.dataset.v; });
    s.body.querySelector("[data-ok]").onclick = async (ev) => {
      const v = parseFloat(amt.value.replace(",", "."));
      if (!(v > 0)) { err.textContent = "Введите сумму"; err.hidden = false; return; }
      const restore = busy(ev.currentTarget);
      try {
        if (kind === "deposit") await api("/api/account/deposit", { id: accId, amount: v });
        else if (kind === "withdraw") await api("/api/account/withdraw", { id: accId, amount: v });
        else await api("/api/account/transfer", { id: kind === "transfer" ? +s.body.querySelector("[data-to]").value : accId, amount: v });
        haptic(20); s.close(); tell("Готово"); emit("account", {}); refresh();
      } catch (x) { restore(); err.textContent = errorText(x); err.hidden = false; }
    };
    setTimeout(() => amt.focus(), 300);
  }

  function refresh() { head(); chart(); list(); }
  await head();
  chart(); list();
  let t = 0;
  ctx.live(["account", "fill", "copy", "prices", "autopilot"], () => { clearTimeout(t); t = setTimeout(() => { head(); if (tab !== "ledger") list(); }, 800); });
}
