// Autopilot: auto-selected roster copied from one budget, bench with probation, automatic replacement.
import { holdConfirm, toolbar } from "../ui-nav.js";
import { $, $$, delaySummary, ago, api, avatar, cents, confirmBox, dateTime, emptyBox, errorBox, esc, go, hint, icon, loadSession, modal, nameOf, num, route,
  short, signedUsd, state, toast, usd, withQuery, yesNo, pageScope, render, replaceQuery, guardSubmit } from "../core.js";
import { activityTable, betsTable, bindRows, loadExit } from "../trades.js";
import { header, needLogin } from "../layout.js";
import { patchHTML, setText } from "../dom-update.js";
import { copyAvailability, trialBudgetExhausted } from "../autopilot-display.js";
import { attentionRows, betSheet, bridge, showCurveFlag, delayHistogram, drawdownScale, drawResultCurve, journal, LOG_FILTERS, nearMiss,
  openBets, overviewTop, pathStrip, PERIODS, reasonGroup, reasonsBar, resultDays, riskNeedsBanner, rulesSentence, signalStats, whoBrought } from "./autopilot-ui.js";
import { INTEGER_SETTINGS, PRIMARY_SETTINGS, SETTING_GUIDES, SETTING_RANGES, maxPriceForPayout, normalizeSearch, readSettingValue, settingApplies, settingChanges, settingPreview, validateSettingDraft } from "../autopilot-settings-model.js";

// 1.34: five tabs — the overview carries the result (variant A), «Ставки» the bets and copies, «Журнал» the decisions;
// the check on history moved to «Правила». Old links keep working.
const TABS = [["overview", "Обзор", "pilot"], ["bets", "Ставки", "trend"], ["team", "Команда", "users"],
  ["journal", "Журнал", "clock"], ["settings", "Правила", "sliders"]];
const LEGACY_TABS = { roster: "team", bench: "team", candidates: "team", trades: "bets", activity: "bets", log: "journal", decisions: "journal",
  history: "overview", analytics: "overview" };
// 1.32: after an action the page is updated in place (its own refresh), never rebuilt
const refreshPage = (main) => {
  const scope = pageScope(main);
  if (!scope.active()) return;
  if (!scope.refreshable) return render();
  scope.update().catch((error) => { if (error.name !== "AbortError") render(); });
};

const p100 = (v, d = 0) => (v == null || !isFinite(v) ? "—" : (v * 100).toFixed(d).replace(".", ",") + "%");
const sp100 = (v, d = 1) => (v == null || !isFinite(v) ? "—" : (v > 0 ? "+" : "") + (v * 100).toFixed(d).replace(".", ",") + "%");
const days = (ts) => (ts ? Math.max(0, Math.floor((Date.now() / 1000 - ts) / 86400)) : 0);
const playerName = (p) => nameOf(p.name, p.wallet);
const tone = (v, good, bad) => (v == null ? "" : v >= good ? "up" : v < bad ? "down" : "");
const GATE_ROLES = { hard: "Обязательный", ranking: "Влияет на оценку", warning: "Предупреждение", diagnostic: "Для наблюдения" };
const autopilotSnapshots = new WeakMap();
const candidateRequests = new WeakMap();
const lifetimeCopies = (c) => c.copies_lifetime || c.copies || {};
const knownCopyPnl = (cp) => cp?.unvalued_positions > 0 ? null : cp?.pnl;
const copyPnl = (cp) => knownCopyPnl(cp) == null ? "—" : (cp.valuation_complete === false ? "≈ " : "") + signedUsd(cp.pnl);
const copyValuationNote = (cp) => cp?.unvalued_positions > 0 ? `Открытых позиций без котировки: ${num(cp.unvalued_positions)}`
  : cp?.stale_positions > 0 ? `Позиций с устаревшей котировкой: ${num(cp.stale_positions)}. Оценка ожидает обновления`
  : cp?.valuation_complete === false ? "Оценка открытых копий неполна"
  : "Закрытые копии и текущая оценка открытых · все включения";

// 1.26: a ring fills with the used part of a limit: green to 60%, gold to 85%, red near the limit.
function riskRing(used, limit, title, value, hint) {
  const ok = used != null && limit > 0 && isFinite(used);
  const share = ok ? Math.max(0, Math.min(1, used / limit)) : 0;
  const color = share < 0.6 ? "#5ee7a0" : share < 0.85 ? "#f5c96a" : "#ff7186";
  const len = 2 * Math.PI * 30;
  return `<div class="risk-ring" title="${esc(hint)}"><svg viewBox="0 0 76 76" aria-hidden="true"><circle class="trk" cx="38" cy="38" r="30"/>
    <circle class="arc" cx="38" cy="38" r="30" stroke="${color}" stroke-dasharray="${len.toFixed(1)}" stroke-dashoffset="${(len * (1 - share)).toFixed(1)}" transform="rotate(-90 38 38)"/>
    <text x="38" y="43" text-anchor="middle">${ok ? Math.round(share * 100) + "%" : "—"}</text></svg>
    <div class="rr-list"><span>${esc(title)}</span><b>${value}</b><small class="muted">${ok ? "использовано от предела" : "ждём оценку"}</small></div></div>`;
}

function riskSummary(d) {
  const r = d.risk;
  if (!r) return "";
  const trial = r.trial || {};
  const waiting = r.data_paused && !r.drawdown_latched;
  const trialFull = trialBudgetExhausted(d);
  return `<section class="ap-policy-summary ${r.buy_paused ? "is-paused" : ""}" aria-label="Контроль риска">
    <div class="ap-policy-status">${icon(r.buy_paused ? "pause" : "shield", 18)}<div><b>${waiting ? "Новые покупки ждут котировки" : r.buy_paused ? "Новые покупки остановлены" : r.updated ? "Контроль риска включён" : "Ожидается первая оценка риска"}</b>
      <small>${waiting ? "Нужна свежая оценка открытых позиций. После обновления котировок риск проверится автоматически; сбрасывать базу не нужно." : r.buy_paused ? esc(r.reason || "Достигнут предел просадки") + ". Открытые позиции сопровождаются; их убытки могут увеличить просадку." : `При просадке ${num(r.limit_pct)}% новые покупки останавливаются. Открытые позиции сопровождаются и могут увеличить просадку.`}</small></div></div>
    <div class="ap-rings">${riskRing(r.updated && !r.data_paused ? r.drawdown_pct : null, r.limit_pct, "Просадка", `${r.updated && !r.data_paused ? num(r.drawdown_pct, 1) + "%" : "—"} из ${num(r.limit_pct)}%`, r.definition || "От наблюдаемого максимума с поправкой на переводы; не процент от текущего капитала")}
      ${riskRing(trial.used, trial.budget, "Испытание", `${trial.used == null ? "—" : usd(trial.used)} из ${trial.budget == null ? "—" : usd(trial.budget)}`, trialFull ? "Новые испытательные покупки ждут свободного бюджета" : "Деньги в позициях игроков на испытании")}</div>
    <dl><div><dt>Максимум с поправкой на переводы</dt><dd>${r.updated && r.initialized !== false ? usd(r.high_water) : "—"}</dd></div></dl>
    ${r.drawdown_latched && !r.data_paused ? '<button type="button" class="btn btn-sm" data-risk-reset="portfolio">Пересмотреть базу риска</button>' : ""}</section>`;
}

async function resetRisk(wallet, main, after) {
  const player = wallet && wallet !== "portfolio";
  const accepted = await confirmBox("Начать отсчёт риска заново?", player
    ? "Новый отсчёт результата начнётся от текущей точки; базовая доля будет пересчитана. Прежний убыток и история копий сохранятся. Другие лимиты и общая пауза автопилота продолжают действовать."
    : "Текущий капитал станет новой базой отсчёта просадки. Это снимет общую паузу новых покупок. Прошлый убыток и история операций сохранятся; лимит просадки начнёт действовать от новой базы.", "Принять новую базу", true);
  if (!accepted) return;
  try {
    await api("/api/autopilot/risk/reset", player ? { wallet } : {});
    toast("Новая база риска сохранена. Следующие покупки проверяются по действующим ограничениям.", "good");
    after?.();
    refreshPage(main);
  } catch (error) { toast(error.message, "bad"); }
}

function analysisNote(analysis) {
  if (!analysis) return "";
  const status = analysis.pending ? "пересчитывается" : analysis.sufficient ? `${num(analysis.events)} событий` : `мало данных: ${num(analysis.events)} событий`;
  return `<div class="ap-analysis-note" title="${esc(analysis.reason || "")}">${icon("chart", 13)}<span>${analysis.selected_days} дн. · ${status}${analysis.partial ? " · частичная история" : ""}</span></div>`;
}

function analysisWindows(analysis) {
  if (!analysis) return "";
  return `<section class="ap-analysis-detail"><h3 class="sub-h">Период анализа: ${num(analysis.selected_days)} дней</h3>
    <p>${esc(analysis.reason || "")}</p><p class="muted small">Позиции сгруппированы по дате открытия. Это оценка завершённых позиций выбранного периода, а не прибыль, полученная за эти дни. Окна перекрываются.</p>
    ${analysis.windows?.length ? `<div class="tablewrap"><table class="table ap-window-table"><thead><tr><th>Окно</th><th class="num">Позиции</th><th class="num">События</th><th class="num">Модельная доходность</th><th>Данные</th></tr></thead><tbody>${analysis.windows.map((w) => `<tr class="${w.days === analysis.selected_days ? "is-selected" : ""}"><td>${num(w.days)} дн.${w.days === analysis.selected_days ? " · основное" : ""}</td><td class="num">${w.available ? num(w.bets) : "—"}</td><td class="num">${w.available ? num(w.events) : "—"}</td><td class="num ${tone(w.roi, 0.0001, 0)}">${w.available ? sp100(w.roi) : "—"}</td><td>${!w.available ? "Пересчёт" : w.sufficient ? "Данных достаточно" : "Недостаточно наблюдений"}</td></tr>`).join("")}</tbody></table></div>` : ""}
    <p class="muted small">${esc(analysis.model_costs?.label || "Историческая модель: оценочные комиссии и исполнение")}${analysis.partial ? ". История прочитана частично." : "."} ${analysis.as_of ? `Рассчитано ${dateTime(analysis.as_of)}.` : ""}</p></section>`;
}

export async function autopilotPage(main) {
  const $ = (selector, root = main) => root.querySelector(selector);
  const scope = pageScope(main);
  if (!state.user) return needLogin(main, "Автопилот", "Войдите, чтобы автопилот подбирал игроков и копировал их ставки на виртуальный счёт.");
  const q = route().q;
  const requested = q.get("tab");
  const tab = TABS.some((t) => t[0] === requested) ? requested : LEGACY_TABS[requested] || "overview";
  main.innerHTML = '<div class="sk-block tall"></div>';
  let d;
  try {
    d = await api("/api/autopilot");
  } catch (e) {
    if (!scope.active()) return;
    main.innerHTML = errorBox(e);
    return;
  }
  if (!scope.active()) return;
  if (!d.account) return intro(main, d);
  autopilotSnapshots.set(main, d);
  const s = d.settings, a = d.account, st = d.stats;
  const policy = () => riskNeedsBanner(d, trialBudgetExhausted(d)) ? riskSummary(d) : "";
  main.innerHTML = `${bridge(d)}<div id="ap-undo" aria-live="polite"></div>
    <nav class="tabs ap-tabs" aria-label="Разделы автопилота" data-swipe-tabs>${TABS.map(([k, l, ic]) => `<a href="${withQuery({ tab: k === "overview" ? null : k, view: null, status: null, reason: null })}" class="${tab === k ? "cur" : ""}" ${tab === k ? 'aria-current="page"' : ""} data-keep-scroll>${icon(ic, 15)} ${l}${
      k === "team" ? ` <span class="count">${d.players.active.length + d.players.bench.length}</span>` : ""}</a>`).join("")}</nav>
    <div id="ap-policy-status">${policy()}</div><div id="ap-tab" data-swipe-pane></div>`;
  $("#ap-on").onchange = async (e) => {
    const control = e.target, requested = control.checked;
    control.disabled = true;
    try {
      await api("/api/autopilot/enable", { on: requested });
      // 1.35: the switch says what changed and gives 5 seconds to take it back (UI Lab 5, C6)
      undoNote(main, requested);
      refreshPage(main);
    } catch (err) {
      control.checked = d.enabled;
      toast(err.message, "bad");
    } finally { control.disabled = false; }
  };
  $("#ap-settings").onclick = () => settingsDialog(d, () => refreshPage(main));
  // 1.36: money in and out right from the autopilot head
  $("#ap-money").onclick = () => moneySheet(main, () => autopilotSnapshots.get(main) || d);
  // 1.35: the main actions float above the dock on a phone (UI Lab 5, N5)
  const actions = () => toolbar(scope, [
    { cls: d.enabled ? "" : "primary", html: d.enabled ? `${icon("pause", 16)} Пауза` : `${icon("play", 16)} Включить`,
      onClick: () => { const c = $("#ap-on"); if (!c || c.disabled) return; c.checked = !c.checked; c.dispatchEvent(new Event("change")); } },
    { cls: "round", aria: "Настроить", html: icon("sliders", 18), onClick: () => $("#ap-settings")?.click() },
    { cls: "primary", html: `${icon("wallet", 16)} Деньги`, onClick: () => moneySheet(main, () => autopilotSnapshots.get(main) || d) },
  ]);
  actions();
  $("#ap-policy-status").onclick = (event) => {
    const button = event.target.closest("[data-risk-reset]");
    if (button) void resetRisk(button.dataset.riskReset, main);
  };
  const host = $("#ap-tab");
  const drawTab = async (update = false) => {
    const renderer = { overview: overviewTab, bets: tradesTab, team: teamTab, journal: decisionsTab, settings: settingsTab }[tab];
    await renderer(host, d, main, update);
  };
  host.onclick = (e) => onPlayerAction(e, main);
  await drawTab();
  if (!scope.active()) return;
  scope.refresh(async () => {
    const next = await api("/api/autopilot", undefined, { signal: scope.signal });
    if (!scope.active() || !next.account) return;
    d = next;
    autopilotSnapshots.set(main, d);
    const fresh = document.createElement("template");
    fresh.innerHTML = bridge(d);
    const old = $(".ap-bridge");
    if (old) {
      patchHTML(old, fresh.content.firstElementChild.innerHTML, { preserve: [".ap-controls"] });
      old.classList.toggle("beam-on", d.enabled);
    }
    const on = $("#ap-on");
    if (on) on.checked = d.enabled;
    setText(main, ".ap-switch b", d.enabled ? "Работает" : "Выключен");
    setText(main, ".ap-tabs .count", d.players.active.length + d.players.bench.length);
    patchHTML($("#ap-policy-status"), policy());
    actions();
    await drawTab(true);
  });
}

// 1.34: variant A — result, wins, last 24 hours, in play, fall; what needs attention; open bets; who brought; by day
const summaries = new WeakMap();
async function overviewTab(host, d, main, update = false) {
  const $ = (selector, root = host) => root.querySelector(selector);
  const scope = pageScope(host);
  const per = PERIODS.some(([k]) => k === route().q.get("p")) ? route().q.get("p") : "all";
  if (!update) patchHTML(host, '<div class="apo"><div class="sk-block tall"></div></div>');
  let sum;
  try {
    sum = await api("/api/autopilot/summary", undefined, { signal: scope.signal });
  } catch (e) {
    if (update || !scope.active()) throw e;
    host.innerHTML = errorBox(e, false);
    return;
  }
  if (!scope.active() || !sum) return;
  summaries.set(host, sum);
  let fan = false;
  const draw = (p) => {
    patchHTML(host, `<div class="apo">${overviewTop(d, sum, p, hint)}${attentionRows(sum)}
      <section class="card apo-open"><div class="apo-row"><h2>Открытые ставки${sum.open.length ? ` <span class="muted">· ${num(sum.open.length)}</span>` : ""}</h2>
        <a class="small" href="${withQuery({ tab: "bets", p: null })}">Все ставки ${icon("right", 12)}</a></div>${openBets(sum, hint, { all: withQuery({ tab: "bets", p: null }), fan })}</section>
      <div class="apo-two"><section class="card"><div class="apo-row"><h2>Кто принёс ${hint("Итог копий каждого игрока за всё время и его доля побед среди решённых копий.")}</h2>
          <a class="small" href="${withQuery({ tab: "team", p: null })}">Команда ${icon("right", 12)}</a></div>${whoBrought([...d.players.active, ...(d.players.retired || [])], lifetimeCopies)}</section>
        <section class="card"><div class="apo-row"><h2>По дням</h2><span class="muted small">${sum.daily.length} дн. · ${num(sum.daily.filter((x) => x[1] > 0).length)} в плюс</span></div>${resultDays(sum.daily)}</section></div></div>`);
    const since = PERIODS.find(([k]) => k === p)?.[2];
    drawResultCurve($("#apo-curve"), sum.curve, since ? sum.at - since * 86400 : null, sum.marks);
  };
  draw(per);
  if (update) return;
  host.addEventListener("click", (e) => {
    // 1.36: a flag on the result curve tells what happened there; a tap elsewhere on the curve hides it
    const flag = e.target.closest(".apo-flag");
    if (flag) { showCurveFlag($("#apo-curve"), Number(flag.dataset.flag)); return; }
    if (e.target.closest("#apo-curve")) $("#apo-curve .apo-pop")?.remove();
    // 1.35: on a phone the open bets are a stack: a tap fans it out, a tap on a ticket opens it (UI Lab 5, K3, K7)
    const fold = e.target.closest(".apo-fold");
    if (fold) { fan = false; fold.closest(".apo-bets")?.classList.remove("fan"); return; }
    const ticket = e.target.closest(".apo-bet:not(.apo-hd)");
    const list = ticket?.closest(".apo-bets");
    if (ticket && list && host.contains(list) && list.getBoundingClientRect().width <= 680) {
      e.preventDefault();
      if (list.classList.contains("stack") && !list.classList.contains("fan")) { fan = true; list.classList.add("fan"); return; }
      const latest = summaries.get(host) || sum;
      const bet = latest.open.find((x) => x.token_id === ticket.dataset.key);
      if (bet) betSheet(bet, ticket, latest.at);
      return;
    }
    const b = e.target.closest("[data-per]");
    if (!b || !host.contains(b)) return;
    replaceQuery({ p: b.dataset.per === "all" ? null : b.dataset.per });
    const latest = summaries.get(host);
    if (latest) { sum = latest; draw(b.dataset.per); }
  }, { signal: scope.signal });
  const ro = new ResizeObserver(() => {
    const p = PERIODS.some(([k]) => k === route().q.get("p")) ? route().q.get("p") : "all";
    const since = PERIODS.find(([k]) => k === p)?.[2], latest = summaries.get(host);
    if (latest) drawResultCurve($("#apo-curve"), latest.curve, since ? latest.at - since * 86400 : null, latest.marks);
  });
  ro.observe(host);
  scope.onDispose(() => ro.disconnect());
}

function teamTab(host, d, main, update = false) {
  const $ = (selector, root = host) => root.querySelector(selector);
  const q = route().q, old = q.get("tab");
  const view = ["bench", "candidates"].includes(q.get("view")) ? q.get("view") : old === "bench" ? "bench" : old === "candidates" ? "candidates" : "roster";
  patchHTML(host, `<div class="ap-team-top">${pathStrip(d, view, d.scout?.passed ?? null)}
      <button class="btn btn-sm" id="ap-review">${icon("sparkle", 14)} Пересмотреть состав</button></div>
    <div id="ap-team-view"></div><div id="ap-near"></div>`, { preserve: update ? ["#ap-team-view", "#ap-near"] : [] });
  $("#ap-review").onclick = async () => {
    await api("/api/autopilot/review", {});
    toast("Пересмотр запущен. Решения появятся во вкладке «Решения»");
  };
  if (view === "candidates" && !update) nearMiss($("#ap-near"), pageScope(host).signal);
  if (!update) {
    host.addEventListener("dragstart", (e) => {
      const card = e.target.closest?.(".pl-card.bench, .ap-near-row");
      if (card) e.dataTransfer.setData("text/wallet", card.dataset.key);
    });
    host.querySelectorAll(".ap-path a").forEach((a) => {
      a.addEventListener("dragover", (e) => { e.preventDefault(); a.classList.add("drop"); });
      a.addEventListener("dragleave", () => a.classList.remove("drop"));
      a.addEventListener("drop", async (e) => {
        e.preventDefault();
        a.classList.remove("drop");
        const w = e.dataTransfer.getData("text/wallet");
        const to = new URL(a.href).searchParams.get("view") || "roster";
        const action = to === "roster" ? "promote" : to === "candidates" ? "remove" : to === "bench" ? "bench" : null;
        if (!w || !action) return;
        try {
          await api("/api/autopilot/action", { wallet: w, action });
          toast(action === "promote" ? "Игрок переведён в состав" : action === "remove" ? "Игрок убран со скамейки" : "Игрок на скамейке", "good");
          refreshPage(main);
        } catch (err) { toast(err.message, "bad"); }
      });
    });
  }
  if (!update) api("/api/autopilot/candidates?passed=1", undefined, { signal: pageScope(host).signal })
    .then((r) => { const el = $("#ap-path-cand"); if (el) el.textContent = num(r.total); }).catch(() => {});
  return (view === "bench" ? benchTab : view === "candidates" ? candidatesTab : rosterTab)($("#ap-team-view"), d, main, update);
}

function tradesTab(host, d, main, update = false) {
  const $ = (selector, root = host) => root.querySelector(selector);
  const old = route().q.get("tab");
  const view = route().q.get("view") === "copies" || route().q.get("view") === "signals" || old === "activity" ? "signals" : "positions";
  patchHTML(host, `<div class="ap-subnav ap-subnav-slim">
    <div class="seg"><a href="${withQuery({ tab: "bets", view: null, status: null })}" class="${view === "positions" ? "cur" : ""}">Ставки</a>
      <a href="${withQuery({ tab: "bets", view: "copies", status: null })}" class="${view === "signals" ? "cur" : ""}">Копии сделок</a></div></div>
    <div id="ap-trades-view"></div>`, { preserve: update ? ["#ap-trades-view"] : [] });
  return (view === "positions" ? betsTab : activityTab)($("#ap-trades-view"), d, main, update);
}

// ------------------------------------------------------------------ decisions
async function decisionsTab(host, d, main, update = false) {
  const $ = (selector, root = host) => root.querySelector(selector);
  const filter = LOG_FILTERS.some(([k]) => k === route().q.get("kind")) ? route().q.get("kind") : "";
  patchHTML(host, `<div class="ap-dec-head"><div class="seg">${LOG_FILTERS.map(([k, l]) => `<a href="${withQuery({ kind: k || null })}" class="${filter === k ? "cur" : ""}" data-keep-scroll>${l}</a>`).join("")}</div>
      <p class="muted small">Что и почему сделал автопилот. Нажмите на запись — подробности.</p></div><div id="ap-journal"><div class="sk-rows"></div></div>`, { preserve: update ? ["#ap-journal"] : [] });
  try {
    const rows = await api("/api/autopilot/log", undefined, { signal: pageScope(host).signal });
    if (!pageScope(host).active()) return;
    patchHTML($("#ap-journal"), journal(rows, filter));
  } catch (e) {
    if (update || !pageScope(host).active()) throw e;
    $("#ap-journal").innerHTML = errorBox(e, false);
  }
}

function settingsTab(host, d, main, update = false) {
  const $ = (selector, root = host) => root.querySelector(selector);
  const s = d.settings, a = d.account;
  const item = (ic, title, value, note) => `<article class="card ap-setting-card"><span class="ap-setting-ic">${icon(ic, 18)}</span><div><small>${title}</small><b>${value}</b><p>${note}</p></div></article>`;
  const trial = d.risk?.trial || {};
  patchHTML(host, `<section class="card ap-rules"><div class="ap2-head"><h2>Стратегия</h2><button class="btn btn-primary btn-sm" id="ap-settings-page">${icon("sliders", 15)} Все настройки</button></div>
      ${rulesSentence(d)}</section>
    <section class="card ap-money"><div class="ap2-head"><h3>Деньги автопилота</h3><span class="muted small">капитал ${usd(a.total)} · свободно ${usd(a.cash)} · в ставках ${usd(a.positions)}</span></div>
      <div class="ap-wallet-actions"><button class="btn btn-sm" id="ap-transfer">${icon("arrow", 14)} Перевести с основного</button>
        <button class="btn btn-sm" data-deposit data-account="${a.id}">${icon("plus", 14)} Пополнить</button>
        <button class="btn btn-sm" data-withdraw data-account="${a.id}">${icon("bank", 14)} Вывести</button></div></section>
    <div class="ap-rules-grid"><section class="card"><div class="ap2-head"><h3>Просадка</h3></div>${drawdownScale(d)}</section>
      <section class="card"><div class="ap2-head"><h3>Бюджет испытания</h3></div>
        <div class="row-between small"><span>Занято новыми игроками</span><b>${trial.used == null ? "—" : usd(trial.used)} из ${trial.budget == null ? "—" : usd(trial.budget)}</b></div>
        <div class="share-bar"><i style="width:${trial.budget ? Math.min(100, (trial.used / trial.budget) * 100).toFixed(1) : 0}%"></i></div>
        <p class="muted small">Общий для всех игроков на испытании: ${num(s.trial_budget_pct)}% капитала.</p></section></div>
    <h3 class="sub-h">Подробно</h3><div class="ap-settings-overview">
      ${item("wallet", "Капитал", `${s.active_count} игроков · копия ${num(s.copy_pct)}%`, `До ${usd((a.total * s.event_cap_pct) / 100)} на одно событие`)}
      ${item("chart", "История", s.history_window === "auto" ? "Авто: 90 → 180 дней" : `${s.history_window} дней`, `От ${s.history_min_events} завершённых событий; окна 7 и 30 дней — для текущей формы`)}
      ${item("trophy", "Отбор", s.selection === "skill" ? "Модельная доходность" : "Доля выигрышей", `${s.min_recent} новых ставок за 14 дней, проскальзывание до ${cents(s.max_slip)}`)}
      ${item("trend", "Исполнение", s.copy_mode === "limit" ? "По цене игрока" : "Сразу по рынку", s.copy_mode === "limit" ? `Лимитная заявка ждёт ${s.limit_wait_min} минут` : `Допуск ${cents(s.copy_slip)} и ${num(s.copy_slip_pct)}%`)}
      ${item("users", "Испытание", `До ${num(s.trial_budget_pct)}% капитала`, `Общий бюджет всех новых игроков · на скамейке ${s.probation_days} дней без вложений`)}
      ${item("swap", "Удержание", s.retention_mode === "legacy" ? "Прежние правила" : "Результат собственных копий", s.retention_mode === "legacy" ? `Серия ${s.loss_streak} проигрышей и доля побед могут вызвать замену` : `До порога — наблюдение и снижение доли; возврат ${num(s.profit_giveback_pct)}% значимой прибыли → пауза покупок`)}
      ${item("shield", "Общая просадка", `До ${num(s.max_portfolio_drawdown_pct)}%`, "От пика капитала без учёта пополнений и выводов; превышение останавливает покупки")}</div>`, { preserve: update ? [] : [] });
  $("#ap-settings-page").onclick = () => settingsDialog(d, () => refreshPage(main));
  $("#ap-transfer").onclick = () => moneySheet(main, () => autopilotSnapshots.get(main) || d, "in");
  if (!update) rulesCheck(host.appendChild(document.createElement("div")), d);
  host.querySelectorAll("[data-set-open]").forEach((b) => b.onclick = () => {
    settingsDialog(d, () => refreshPage(main));
    document.querySelector(`dialog[open] [data-set-tab="${b.dataset.setOpen}"]`)?.click();
  });
}

// 1.34: how the rules would have done on history, against copying everyone and doing nothing (was «Результаты»)
function rulesCheck(host, d) {
  const $ = (selector, root = host) => root.querySelector(selector);
  const st = d.stats;
  host.className = "ap-rules-check";
  host.innerHTML = `<section class="card"><div class="ap2-head"><h2>Сравнение</h2><span class="muted small">доходность на ставку</span></div><div id="ap-bench-cmp"><div class="sk-line"></div></div></section>
    <details class="card ap-bt-wrap"><summary><b>Проверка правил на истории</b> <span class="muted small">на дату, без заглядывания вперёд</span></summary><div id="ap-analytics-body"></div></details>`;
  api("/api/autopilot/backtest", undefined, { signal: pageScope(host).signal }).then(({ result: r }) => {
    if (!pageScope(host).active()) return;
    const mine = st.closed ? (st.roi ?? null) : null;
    const items = [["Ваши копии", mine, st.closed ? `${num(st.closed)} решённых` : "ждём первые результаты"],
      ["Состав по правилам", r?.roster?.bets ? r.roster.roi : null, r?.roster?.bets ? `${num(r.roster.bets)} ставок на истории` : "нет данных"],
      ["Копировать всех кандидатов", r?.baseline?.bets ? r.baseline.roi : null, r?.baseline?.bets ? `${num(r.baseline.bets)} ставок на истории` : "нет данных"],
      ["Ничего не делать", 0, "деньги лежат"]];
    const m = Math.max(0.01, ...items.map(([, v]) => Math.abs(v || 0)));
    patchHTML($("#ap-bench-cmp"), `<div class="ap-cmp">${items.map(([l, v, n]) => `<div><span>${l}<small>${n}</small></span><span class="neg">${v != null && v < 0 ? `<i style="width:${((-v / m) * 100).toFixed(0)}%"></i>` : ""}</span><span class="pos">${v != null && v > 0 ? `<i style="width:${((v / m) * 100).toFixed(0)}%"></i>` : ""}</span><b class="${tone(v, 0.0001, 0)}">${v == null ? "—" : sp100(v)}</b></div>`).join("")}</div>
      <p class="muted small">${r?.point_in_time ? "Отбор сделан только по тому, что было известно на дату проверки; сравнивайте состав с кандидатами — набор кошельков сегодняшний." : "История — приближённая проверка правил и завышена (кандидаты взяты из сегодняшних рейтингов)."} Решает работа на виртуальных деньгах.</p>`);
  }).catch(() => patchHTML($("#ap-bench-cmp"), '<div class="ap-empty-inline">Проверка на истории ещё не считалась.</div>'));
  $(".ap-bt-wrap").addEventListener("toggle", (e) => { if (e.target.open && !$("#ap-analytics-body").childElementCount) historyTab($("#ap-analytics-body"), d); });
}

// ------------------------------------------------------------------ first run
function intro(main, d) {
  const $ = (selector, root = main) => root.querySelector(selector);
  main.innerHTML = `<div class="ap-intro"><span class="gate-ic big">${icon("pilot", 28)}</span>
    <h1>Автопилот копирования</h1>
    <p>Nebula оценивает трейдеров Polymarket, формирует команду и копирует сделки на виртуальный счёт. Отбор учитывает модельную доходность и качество данных, удержание — результат ваших копий. Риск ограничивает новые покупки независимо от рейтинга.</p>
    <ol class="ap-steps">
      <li><b>Отбор по истории</b><span>Модель оценивает доходность копирования после издержек и достаточность завершённых событий. Учитываются и разрешённые убыточные позиции, которые источник оставляет «открытыми».</span></li>
      <li><b>Испытание на скамейке</b><span>Новые игроки две недели проверяются без денег на своих свежих ставках.</span></li>
      <li><b>Состав и замены</b><span>${d.defaults.active_count} игроков делят общий бюджет. Серия проигрышей, падение доли выигрышей или убыток — и место занимает лучший со скамейки.</span></li></ol>
    <button class="btn btn-primary btn-lg" id="ap-start">${icon("bolt", 16)} Включить автопилот</button>
    <p class="muted small">Деньги виртуальные. Поиск проверяет кошельки из рейтингов Polymarket в фоне. Состав заполняется по мере появления кандидатов, проходящих ваши правила; недостаток данных виден в их оценке.</p></div>`;
  $("#ap-start").onclick = () => enableDialog(d, () => refreshPage(main));
}

function enableDialog(d, done) {
  const cash = state.account?.cash || 0;
  const dl = modal("Включить автопилот", `<form class="form" id="en-form">
    <p class="muted">Автопилот работает на отдельном бюджете. Переведите на него деньги с основного счёта (свободно ${usd(cash)}).</p>
    <label>Бюджет, $<input name="budget" type="number" min="0" step="0.01" value="${Math.floor(cash * 0.5)}"></label>
    <div class="chips">${[25, 50, 100].map((v) => `<button type="button" class="chip" data-p="${v}">${v === 100 ? "Всё" : v + "%"}</button>`).join("")}</div>
    <label>Игроков в составе<select name="count">${[3, 5, 8, 10, 12, 15, 20].map((v) => `<option ${v === d.settings.active_count ? "selected" : ""}>${v}</option>`).join("")}</select></label>
    <p class="muted small">Остальные параметры можно поменять в настройках. Копия ставки — ${d.settings.copy_pct}% доли игрока.</p>
    <p class="form-error" hidden></p><button class="btn btn-primary btn-block">Включить</button></form>`);
  const f = $("#en-form", dl);
  f.addEventListener("click", (e) => {
    const c = e.target.closest("[data-p]");
    if (c) f.budget.value = Math.floor(cash * Number(c.dataset.p)) / 100;
  });
  f.onsubmit = async (e) => {
    e.preventDefault();
    try {
      await api("/api/autopilot/settings", { active_count: Number(f.count.value) });
      await api("/api/autopilot/enable", { on: true, budget: Number(f.budget.value) || 0 });
      dl.close();
      await loadSession();
      header();
      toast("Автопилот включён. Идёт поиск игроков", "good");
      done();
    } catch (err) {
      const el = $(".form-error", f);
      el.textContent = err.message;
      el.hidden = false;
    }
  };
}

// ------------------------------------------------------------------ settings
const GROUPS = [
  ["Капитал и обязательный риск", [
    ["active_count", "Игроков в составе", "", 1], ["copy_pct", "Одна копия, % доли игрока", "%", 1],
    ["max_portfolio_drawdown_pct", "Просадка всего автопилота, до", "%", 1],
    ["event_cap_pct", "Лимит одного события, % капитала", "%", 1],
    ["max_drawdown_pct", "Убыток игрока, % базовой доли", "%", 1]]],
  ["Период и достаточность истории", [
    ["history_window", "Период анализа", "select"], ["history_min_events", "Завершённых событий для оценки, от", "", 1],
    ["min_bets", "Завершённых позиций в окне, от", "", 1], ["min_recent", "Новых ставок за 14 дней, от", "", 1]]],
  ["Отбор игроков", [
    ["selection", "Как отбирать", "select"],
    ["min_skill_edge", "Модельная доходность с поправкой, от", "%", 0.5, "skill"],
    ["min_wr", "Доля выигрышей копий, от", "%", 1, "winrate"], ["min_lb", "Надёжная граница (Уилсон), от", "%", 1, "winrate"],
    ["min_roi", "Доходность на ставку, от", "%", 0.5, "winrate"],
    ["min_edge", "Преимущество над ценой, от", "$", 0.005, "winrate"], ["max_top_share", "Порог концентрации прибыли", "%", 1],
    ["max_slip", "Проскальзывание, до", "$", 0.005],
    ["cat_mode", "Категории", "select"], ["cat_min_events", "Событий в категории для оценки, от", "", 1]]],
  ["Что копировать и как", [
    ["copy_mode", "Как покупать копию", "select"],
    ["limit_wait_min", "Ждать цену игрока, минут", "", 1, "limit"],
    ["copy_slip_pct", "Копия дороже игрока, % цены, не больше", "%", 0.5, "market"],
    ["copy_slip", "Копия дороже игрока, $, не больше", "$", 0.005, "market"],
    ["min_payout", "Выигрыш при успехе, не меньше", "x", 0.1], ["price_min", "Цена ставки, от", "$", 0.01],
    ["min_leader_trade", "Сделка игрока, от", "$", 1], ["preferred_horizon_days", "Предпочтительный срок события, дней", "", 1],
    ["max_days_to_end", "Жёсткий срок, дней (0 — без лимита)", "", 1]]],
  ["Новые игроки и испытание", [
    ["bench_size", "Мест на скамейке", "", 1], ["trial_budget_pct", "Общий бюджет испытания, % капитала", "%", 1],
    ["probation_days", "Срок испытания, дней", "", 1], ["probation_min_bets", "Наблюдений для завершения испытания, от", "", 1],
    ["allow_early", "Брать досрочно, если готовых нет", "bool"], ["early_days", "Досрочно — после дней на скамейке", "", 1],
    ["bootstrap", "Первый набор состава без испытания", "bool"]]],
  ["Удержание, прибыль и замены", [
    ["retention_mode", "Политика удержания", "select"],
    ["profit_giveback_pct", "Пауза при возврате пиковой прибыли", "%", 1],
    ["profit_activation_pct", "Защищать прибыль от % базовой доли", "%", 1],
    ["profit_floor_usd", "Защищать прибыль не меньше", "$", 1],
    ["reduction_pct", "Сокращать новые вложения на", "%", 1],
    ["loss_streak", "Проигрышей подряд", "", 1], ["recent_min_wr", "Доля выигрышей последних 20 копий, ниже", "%", 1],
    ["inactive_days", "Нет новых ставок, дней", "", 1],
    ["rotation", "Ротация на более сильных со скамейки", "bool"], ["rotation_margin", "Ротация, если сильнее на баллов", "", 1],
    ["min_tenure_days", "Ротация не раньше, дней в составе", "", 1], ["max_swaps_per_day", "Замен в сутки, не больше", "", 1],
    ["cooldown_days", "Выбывший может вернуться через, дней", "", 1]]],
];
const GROUP_META = [
  ["shield", "Капитал и риск", "Обязательные ограничения"],
  ["chart", "История", "Период и качество данных"],
  ["trophy", "Отбор", "Кого считать сильным"],
  ["trend", "Исполнение", "Какие ставки копировать"],
  ["clock", "Испытание", "Общий бюджет новых игроков"],
  ["swap", "Удержание", "Прибыль, снижение доли, замены"],
];

// choices: value, label, what it means
const CHOICES = {
  history_window: [["auto", "Автоматически (рекомендуется)", "Основная оценка — 90 дней. При недостатке завершённых наблюдений окно расширяется до 180 дней; 7 и 30 дней служат для наблюдения за изменениями. Самый прибыльный период не выбирается."],
    ["7", "7 дней", "Короткое окно быстрее отражает изменения, но часто содержит недостаточно завершённых событий."],
    ["30", "30 дней", "Оценка позиций, открытых в последний месяц. Незавершённые позиции показаны отдельно."],
    ["90", "90 дней", "Фиксированное основное окно: последние 90 дней открытия позиций."],
    ["180", "180 дней", "Больше истории для редких решений; старые результаты могут слабее описывать текущее поведение."]],
  retention_mode: [["profit", "Результат копий и риск (рекомендуется)", "Низкий процент побед не исключает прибыльного игрока. При ухудшении сначала сокращаются новые вложения; обязательный риск может сразу остановить покупки."],
    ["legacy", "Прежняя политика — для сравнения", "Возвращает исключение по серии проигрышей и проценту побед. Прибыльный игрок тоже может выбыть. Ограничения риска, бюджет испытания и уменьшение новых вложений продолжают действовать."]],
  cat_mode: [["off", "Без учёта категорий", "Игрок оценивается в целом, копируются его ставки во всех категориях."],
    ["soft", "Мягко: кроме слабых категорий", "Не копируются ставки в категориях со слабой модельной оценкой. При недостатке данных категории используется общая оценка игрока. Отбор могут пройти и узкие специалисты."],
    ["strict", "Строго: только сильные категории", "Копируются только категории, прошедшие модельную оценку при достаточном числе событий. Минимум событий задаётся ниже. Копий будет меньше."]],
  selection: [["skill", "Модельная доходность (рекомендуется)", "Оценка доходности копии после модельных издержек с поправкой на объём истории и число сравнений. Это статистический фильтр, а не доказательство будущей прибыли."],
    ["winrate", "Доля выигрышей копий (как до 1.10)", "Отбор по доле выигрышных копий и надёжной границе. Выбирает в основном покупателей дорогих исходов."]],
  copy_mode: [["limit", "Лимитная по цене игрока", "Заявка ждёт указанную цену ограниченное время. Цена может не вернуться, поэтому часть сигналов останется без исполнения. При паузе новые покупки снимаются."],
    ["market", "Сразу по рынку", "Покупка сразу, но не дороже допуска: в долларах и в процентах цены игрока (срабатывает меньший)."]],
};

// Approximate break-even price for the selected minimum payout (including estimated fees).
const payoutPrice = maxPriceForPayout;
const MONEY_HINTS = {
  copy_pct: (v, d) => `Сейчас одна копия — ${usd((d.share * v) / 100)} (доля игрока ${usd(d.share)})`,
  event_cap_pct: (v, d) => `Не больше ${usd(((d.account?.total || 0) * v) / 100)} на одно событие`,
  trial_budget_pct: (v, d) => `Для всех игроков на испытании вместе — до ${usd(((d.account?.total || 0) * v) / 100)}`,
  min_payout: (v) => v > 1 ? `Для копии $10 целевая полная выплата при успехе — ${usd(10 * v)}: порог входа ${cents(payoutPrice(v))} за акцию с оценочной комиссией` : "",
};

// The player's skill by category: what is copied and why (1.16.0)
const CAT_VERDICT = { strong: ["Сильная", "badge-green"], neutral: ["Не доказана", "badge-gray"], unknown: ["Мало данных", "badge-gray"], weak: ["Слабая", "badge-red"] };
function catTable(rows) {
  if (!rows.length) return "";
  return `<h3 class="sub-h">По категориям</h3><div class="tablewrap"><table class="table cat-table"><thead><tr><th>Категория</th><th class="num">Ставок</th>
    <th class="num">Событий</th><th class="num">Сверх цены</th><th>Оценка</th><th>Копируем</th></tr></thead><tbody>${rows.map((r) => `<tr>
      <td>${esc(r.name)}</td><td class="num">${num(r.bets)}</td><td class="num">${num(r.events)}</td>
      <td class="num ${r.edge > 0 ? "up" : r.edge < 0 ? "down" : ""}">${sp100(r.edge)}</td>
      <td><span class="badge ${CAT_VERDICT[r.verdict][1]}">${CAT_VERDICT[r.verdict][0]}</span></td>
      <td>${r.copied ? icon("check", 14) : '<span class="muted">—</span>'}</td></tr>`).join("")}</tbody></table></div>`;
}

function settingsDialog(d, done) {
  const saved = { ...d.defaults, ...d.settings };
  const groupDescription = [
    'Размер копии и пределы риска. Закрепление игрока и лимит замен не отменяют эти ограничения.',
    'Окна содержат позиции по дате открытия. Их результат не равен прибыли, заработанной за эти календарные дни.',
    'Как выбирать игроков: оценка по истории, активность и специализация.',
    'Какие сигналы разрешено повторять и как ограничивать цену входа.',
    'На скамейке — наблюдение без вложений; после включения новые игроки делят ограниченный бюджет испытания.',
    'Главное — результат ваших копий. Ограничение новых покупок сохраняет сопровождение уже открытых позиций.',
  ];
  const dependentOn = (key, mode) => mode || ({
    early_days: 'early', cat_min_events: 'category', rotation_margin: 'rotation', min_tenure_days: 'rotation',
  })[key] || '';
  const field = ([key, label, unit, step, mode], group) => {
    const help = SETTING_GUIDES[key] || '';
    const limits = SETTING_RANGES[key];
    const searchable = normalizeSearch(`${label} ${help} ${key}`);
    const attrs = `data-set-field data-field-key="${key}" data-field-group="${group}" data-search="${esc(searchable)}" data-primary="${PRIMARY_SETTINGS.has(key) ? '1' : '0'}" data-dependency="${dependentOn(key, mode)}"`;
    let input;
    if (unit === 'bool') {
      input = `<span class="apf-switch"><input type="checkbox" name="${key}" ${saved[key] ? 'checked' : ''}><span class="apf-switch-track" aria-hidden="true"></span><span class="apf-switch-state" data-switch-label="${key}">${saved[key] ? 'Включено' : 'Выключено'}</span></span>`;
    } else if (unit === 'select' && CHOICES[key].length <= 3) {
      // 1.30: two or three options are cards side by side, not a list
      // the hidden select stays the saved field; the cards only switch it
      input = `<select name="${key}" class="apf-select apf-cards-src" hidden>${CHOICES[key].map(([value, name]) => `<option value="${esc(value)}" ${saved[key] === value ? 'selected' : ''}>${esc(name)}</option>`).join('')}</select><div class="apf-cards" role="radiogroup" aria-label="${esc(label)}">${CHOICES[key].map(([value, name]) => `<label class="apf-card"><input type="radio" name="apf-card-${key}" data-card-for="${key}" value="${esc(value)}" ${saved[key] === value ? 'checked' : ''}><span>${esc(name)}</span></label>`).join('')}</div>`;
    } else if (unit === 'select') {
      input = `<select name="${key}" class="apf-select">${CHOICES[key].map(([value, name]) => `<option value="${esc(value)}" ${saved[key] === value ? 'selected' : ''}>${esc(name)}</option>`).join('')}</select>`;
    } else {
      const minMax = limits ? ` min="${limits[0]}" max="${limits[1]}"` : '';
      const unitBefore = unit === '$' ? '<span aria-hidden="true">$</span>' : unit === 'x' ? '<span aria-hidden="true">×</span>' : '';
      const unitAfter = unit === '%' ? '<span aria-hidden="true">%</span>' : '';
      input = `<span class="apf-number">${unitBefore}<input type="number" name="${key}" step="any"${minMax} inputmode="decimal" value="${esc(saved[key])}" required>${unitAfter}</span>`;
      // 1.26: a slider beside the number for limited values; both stay in step, the number is what is saved
      if (limits && PRIMARY_SETTINGS.has(key)) input += `<input type="range" class="apf-slider" data-slider-for="${key}" min="${limits[0]}" max="${limits[1]}" step="${INTEGER_SETTINGS.has(key) ? 1 : "any"}" value="${esc(saved[key])}" aria-label="${esc(label)}">`;
    }
    const note = limits ? `<span class="apf-range">Допустимо: ${num(limits[0], 3)}–${num(limits[1], 3)}${unit === '%' ? '%' : unit === '$' ? ' $' : unit === 'x' ? '×' : ''}</span>` : '';
    return `<label class="apf-field" ${attrs}>
      <span class="apf-title"><span>${esc(label)}</span><em data-dirty-dot="${key}" hidden>Изменено</em></span>
      ${input}
      <span class="apf-description">${esc(help)}</span>
      ${['loss_streak', 'recent_min_wr'].includes(key) ? '<span class="apf-inactive-note">Применяется только в прежней политике удержания</span>' : ''}
      ${unit === 'select' ? `<span class="apf-option-description" data-hint="${key}"></span>` : ''}
      ${MONEY_HINTS[key] ? `<span class="apf-money-hint" data-money="${key}"></span>` : ''}
      ${note}
      <span class="apf-field-error" data-field-error="${key}" hidden></span>
    </label>`;
  };
  const dl = modal('Настройки автопилота', `<form class="form ap-settings ap-settings-v2" id="set-form" novalidate>
    <header class="apf-heading">
      <div class="apf-heading-row"><div><div class="apf-kicker">NEBULA / ВИРТУАЛЬНАЯ СТРАТЕГИЯ</div>
        <h3>Управление правилами</h3>
        <p>Параметры влияют на новые копии и пересмотр состава. Существующие позиции не продаются автоматически из-за изменения настроек.</p></div>
        <span class="apf-dirty-status" id="set-dirty-header" role="status" aria-live="polite">Все изменения сохранены</span></div>
      <div class="apf-impact" aria-label="Влияние настроек на капитал">
        <div><small>Капитал автопилота</small><strong>${usd(d.account?.total)}</strong><span>Виртуальные средства</span></div>
        <div><small>Размер новой копии</small><strong id="set-impact-copy">—</strong><span id="set-impact-copy-note">От доли одного игрока</span></div>
        <div><small>Предел на событие</small><strong id="set-impact-cap">—</strong><span>От капитала автопилота</span></div>
        <div><small>Бюджет испытания</small><strong id="set-impact-trial">—</strong><span>Общий для всех новых игроков</span></div></div>
      <div class="apf-toolbar"><label class="apf-search">${icon('search', 17)}<input type="search" id="set-search" placeholder="Найти параметр: копия, испытание, замены…" autocomplete="off" aria-label="Поиск по настройкам"></label>
        <div class="apf-mode" aria-label="Количество параметров"><button type="button" class="cur" data-set-mode="primary" aria-pressed="true">Основные</button><button type="button" data-set-mode="all" aria-pressed="false">Все параметры</button></div></div>
    </header>
    <div class="set-layout apf-layout">
      <nav class="set-nav apf-nav" aria-label="Категории настроек">${GROUP_META.map(([ic, title, note], i) => `<button type="button" data-set-tab="${i}" class="${i === 0 ? 'cur' : ''}" aria-current="${i === 0 ? 'step' : 'false'}"><span>${icon(ic, 17)}</span><b>${title}</b><small>${note}</small><em data-nav-count="${i}"></em></button>`).join('')}</nav>
      <div class="set-pages apf-pages" id="set-pages">${GROUPS.map(([title, items], i) => `<fieldset data-set-page="${i}" ${i ? 'hidden' : ''}><legend><span class="apf-step-index">${String(i + 1).padStart(2, '0')}</span><span><b>${title}</b><small>${GROUP_META[i][2]}</small></span></legend>
        <p class="apf-group-lead">${groupDescription[i]}</p><div class="set-grid apf-grid">${items.map(row => field(row, i)).join('')}</div>
        <div class="apf-empty" data-empty-group="${i}" hidden>Нет подходящих параметров. Попробуйте изменить поиск или включить все параметры.</div></fieldset>`).join('')}</div>
    </div>
    <div class="apf-form-errors form-error" id="set-error" role="alert" hidden></div>
    <footer class="modal-actions set-actions apf-actions">
      <button type="button" class="btn apf-defaults" id="set-defaults">${icon('back', 14)} По умолчанию</button>
      <span class="apf-changes" id="set-dirty">Изменений нет</span>
      <div class="apf-diff" id="set-diff" hidden></div>
      <button type="button" class="btn apf-cancel" id="set-cancel">Отмена</button>
      <button type="submit" class="btn btn-primary apf-save" id="set-save" disabled>${icon('check', 15)} Сохранить</button>
    </footer>
  </form>`, { wide: true });
  dl.classList.add('ap-settings-modal', 'ap-settings-modal-v2');
  const form = $('#set-form', dl);
  const sliderDigits = (el) => { const span = Number(el.max) - Number(el.min); return el.step === '1' || span >= 50 ? 0 : span >= 5 ? 1 : 2; };
  const syncSliders = () => form.querySelectorAll('[data-slider-for]').forEach((slider) => {
    const v = Number(form.elements.namedItem(slider.dataset.sliderFor)?.value);
    if (!isFinite(v)) return;
    slider.value = v;
    const lo = Number(slider.min), hi = Number(slider.max);
    slider.style.setProperty('--fill', (hi > lo ? Math.max(0, Math.min(100, ((v - lo) / (hi - lo)) * 100)) : 0) + '%');
  });
  form.addEventListener('input', (event) => {
    const slider = event.target.closest?.('[data-slider-for]');
    if (!slider) { if (event.target.type === 'number') syncSliders(); return; }
    const box = form.elements.namedItem(slider.dataset.sliderFor);
    if (!box) return;
    box.value = String(Number(Number(slider.value).toFixed(sliderDigits(slider))));
    box.dispatchEvent(new Event('input', { bubbles: true }));
  });
  form.addEventListener('change', (event) => {
    const card = event.target.closest?.('[data-card-for]');
    if (!card) return;
    const src = option(card.dataset.cardFor);
    src.value = card.value;
    src.dispatchEvent(new Event('change', { bubbles: true }));
  });
  $('#set-defaults', dl)?.addEventListener('click', () => setTimeout(syncSliders, 0));
  syncSliders();
  const controls = GROUPS.flatMap(([, items]) => items);
  const current = { group: 0, mode: 'primary', search: '', saving: false, confirming: false, count: 0, saveMarkup: null };
  const readDraft = () => Object.fromEntries(controls.map(([key, , unit]) => [key, readSettingValue(form.elements.namedItem(key), unit)]));
  const option = (key) => form.elements.namedItem(key);
  const changed = () => settingChanges(GROUPS, saved, readDraft());
  const selectGroup = (group) => {
    current.group = group;
    form.querySelectorAll('[data-set-tab]').forEach((el) => {
      const on = Number(el.dataset.setTab) === group;
      el.classList.toggle('cur', on);
      el.setAttribute('aria-current', on ? 'step' : 'false');
    });
    form.querySelectorAll('[data-set-page]').forEach((el) => (el.hidden = Number(el.dataset.setPage) !== group));
    const content = $('#set-pages', form);
    content.scrollTop = 0;
  };
  const refresh = () => {
    const draft = readDraft();
    const diff = settingChanges(GROUPS, saved, draft);
    const errors = validateSettingDraft(GROUPS, draft);
    current.count = Object.keys(diff).length;
    const search = normalizeSearch(current.search);
    const groupsFound = Array(GROUPS.length).fill(0);
    const groupChanged = Array(GROUPS.length).fill(0);
    form.querySelectorAll('[data-set-field]').forEach((el) => {
      const key = el.dataset.fieldKey;
      const group = Number(el.dataset.fieldGroup);
      const dep = el.dataset.dependency;
      const relevant = settingApplies(key, draft, dep);
      const legacyDiagnostic = ['loss_streak', 'recent_min_wr'].includes(key);
      const show = (relevant || legacyDiagnostic) && (current.mode === 'all' || el.dataset.primary === '1' || !!search) && (!search || el.dataset.search.includes(search));
      el.hidden = !show;
      el.classList.toggle('apf-inactive', !relevant);
      if (show) groupsFound[group]++;
      const dirty = Object.hasOwn(diff, key);
      if (dirty) groupChanged[group]++;
      el.classList.toggle('apf-modified', dirty);
      $('[data-dirty-dot="' + key + '"]', el).hidden = !dirty;
      const fieldError = $('[data-field-error="' + key + '"]', el);
      fieldError.textContent = errors[key] || '';
      fieldError.hidden = !errors[key] || !dirty;
      option(key).setAttribute('aria-invalid', errors[key] ? 'true' : 'false');
      if (option(key).type === 'checkbox') $('[data-switch-label="' + key + '"]', el).textContent = draft[key] ? 'Включено' : 'Выключено';
    });
    form.querySelectorAll('[data-set-tab]').forEach((el) => {
      const i = Number(el.dataset.setTab);
      el.hidden = !!search && !groupsFound[i];
      $('[data-nav-count="' + i + '"]', el).textContent = groupChanged[i] ? `+${groupChanged[i]}` : String(groupsFound[i]);
      el.classList.toggle('apf-has-dirty', groupChanged[i] > 0);
    });
    if (!groupsFound[current.group] && groupsFound.some(Boolean)) selectGroup(groupsFound.findIndex(Boolean));
    form.querySelectorAll('[data-empty-group]').forEach((el) => (el.hidden = groupsFound[Number(el.dataset.emptyGroup)] > 0));
    for (const [key, choices] of Object.entries(CHOICES)) {
      const hint = $('[data-hint="' + key + '"]', form);
      hint.textContent = choices.find(([v]) => v === draft[key])?.[2] || '';
    }
    for (const [key, hint] of Object.entries(MONEY_HINTS)) {
      const node = $('[data-money="' + key + '"]', form);
      node.textContent = Number.isFinite(draft[key]) ? hint(draft[key], d) : '';
    }
    const preview = settingPreview(draft, d.account, d.share, saved.active_count);
    $('#set-impact-copy', form).textContent = preview.nextCopyAmount == null ? 'После пересмотра' : usd(preview.nextCopyAmount);
    $('#set-impact-copy-note', form).textContent = preview.needsShareRecalculation ? 'Изменится распределение доли игроков' : 'При неизменной доле игрока';
    $('#set-impact-cap', form).textContent = preview.maxEventCost == null ? '—' : usd(preview.maxEventCost);
    $('#set-impact-trial', form).textContent = preview.trialBudget == null ? '—' : usd(preview.trialBudget);
    $('#set-dirty', form).textContent = current.count ? `Изменено параметров: ${current.count}` : 'Изменений нет';
    $('#set-dirty-header', form).textContent = current.count ? `${current.count} не сохранено` : 'Все изменения сохранены';
    $('#set-dirty-header', form).classList.toggle('apf-has-changes', current.count > 0);
    form.querySelectorAll('input, select, button').forEach((control) => { control.disabled = current.saving; });
    form.querySelectorAll('[data-set-field]').forEach((el) => {
      option(el.dataset.fieldKey).disabled = current.saving || !settingApplies(el.dataset.fieldKey, draft, el.dataset.dependency);
    });
    const save = $('#set-save', form);
    save.disabled = !current.count || current.saving;
    const saveMarkup = current.saving ? `${icon('clock', 15)} Сохранение…` : `${icon('check', 15)} Сохранить${current.count ? ` · ${current.count}` : ''}`;
    // WebKit commits the focused number input before activating Save. Replacing the button's
    // children during that change event can discard the pending click, even when text is unchanged.
    if (saveMarkup !== current.saveMarkup) {
      save.innerHTML = saveMarkup;
      current.saveMarkup = saveMarkup;
    }
    form.querySelectorAll('[data-card-for]').forEach((r) => {
      const src = option(r.dataset.cardFor);
      r.checked = src.value === r.value;
      r.disabled = src.disabled;
    });
    form.querySelectorAll('[data-set-mode]').forEach((button) => {
      const selected = button.dataset.setMode === current.mode;
      button.classList.toggle('cur', selected);
      button.setAttribute('aria-pressed', String(selected));
    });
    // 1.30: what will change, before «Сохранить»: old → new for every edited field
    const box = $('#set-diff', form);
    if (box) {
      const keys = Object.keys(diff);
      const label = (k) => form.querySelector(`[data-field-key="${k}"] .apf-title > span`)?.textContent || k;
      const show = (k, v) => typeof v === 'boolean' ? (v ? 'вкл' : 'выкл') : CHOICES[k] ? (CHOICES[k].find(([x]) => x === v)?.[1] || v) : String(v).replace('.', ',');
      box.hidden = !keys.length;
      box.innerHTML = keys.slice(0, 6).map((k) => `<div><span>${esc(label(k))}</span><span><s>${esc(show(k, saved[k]))}</s> → <ins>${esc(show(k, diff[k]))}</ins></span></div>`).join('') + (keys.length > 6 ? `<div class="muted">и ещё ${keys.length - 6}</div>` : '');
    }
    return { draft, diff, errors };
  };
  const setValues = (source) => {
    for (const [key, , unit] of controls) {
      const input = option(key);
      if (source[key] == null) continue;
      if (unit === 'bool') input.checked = !!source[key];
      else input.value = source[key];
    }
    $('#set-error', form).hidden = true;
    refresh();
  };
  const cancel = async () => {
    if (current.saving || current.confirming) return;
    if (!current.count) return dl.close();
    current.confirming = true;
    try {
      const discard = await confirmBox('Закрыть без сохранения?', `Есть ${current.count} несохранённых изменений. Отменить их?`, 'Закрыть без сохранения');
      if (discard) dl.close();
    } finally { current.confirming = false; }
  };
  dl.addEventListener('click', (event) => {
    if (event.target === dl || event.target.closest('[data-close]')) {
      if (!current.count && !current.saving) return;
      event.preventDefault();
      event.stopImmediatePropagation();
      if (!current.saving) void cancel();
    }
  }, true);
  dl.addEventListener('cancel', (event) => {
    if (!current.count && !current.saving) return;
    event.preventDefault();
    if (!current.saving) void cancel();
  });
  form.querySelectorAll('[data-set-tab]').forEach((button) => {
    button.onclick = () => selectGroup(Number(button.dataset.setTab));
  });
  form.querySelectorAll('[data-set-mode]').forEach((button) => {
    button.onclick = () => { current.mode = button.dataset.setMode; refresh(); };
  });
  $('#set-search', form).oninput = (event) => { current.search = event.target.value; refresh(); };
  form.addEventListener('input', (event) => {
    if (!event.target.name) return;
    $('#set-error', form).hidden = true;
    refresh();
  });
  form.addEventListener('change', (event) => {
    if (!event.target.name) return;
    $('#set-error', form).hidden = true;
    refresh();
  });
  $('#set-defaults', form).onclick = () => {
    setValues(d.defaults);
    toast('Значения по умолчанию подготовлены. Чтобы применить их, нажмите «Сохранить».');
  };
  $('#set-cancel', form).onclick = () => void cancel();
  form.onsubmit = async (event) => {
    event.preventDefault();
    if (current.saving) return;
    const { diff, errors } = refresh();
    if (!Object.keys(diff).length) return;
    const invalidKey = Object.keys(errors)[0];
    if (invalidKey) {
      const group = Number(form.querySelector(`[data-field-key="${invalidKey}"]`).dataset.fieldGroup);
      current.mode = 'all';
      current.search = '';
      $('#set-search', form).value = '';
      selectGroup(group);
      refresh();
      const target = option(invalidKey);
      target.focus();
      target.scrollIntoView({ block: 'center', behavior: 'smooth' });
      $('#set-error', form).textContent = errors[invalidKey];
      $('#set-error', form).hidden = false;
      return;
    }
    current.saving = true;
    refresh();
    try {
      await api('/api/autopilot/settings', diff);
      current.count = 0;
      dl.close();
      toast(`Сохранено параметров: ${Object.keys(diff).length}. Новые правила применятся при ближайшей проверке.`, 'good');
      done();
    } catch (error) {
      $('#set-error', form).textContent = error.message || 'Не удалось сохранить настройки';
      $('#set-error', form).hidden = false;
    } finally {
      current.saving = false;
      if (dl.open) refresh();
    }
  };
  selectGroup(0);
  refresh();
}


// ------------------------------------------------------------------ player cards
function scoreRing(score) {
  const v = Math.max(0, Math.min(100, score || 0));
  return `<span class="ring" style="--v:${v}" title="Балл игрока">${score == null ? "—" : Math.round(v)}</span>`;
}

function activeCard(c, s, d) {
  const pr = c.profile || {}, cp = lifetimeCopies(c), episode = c.copies_episode;
  const risk = Number.isFinite(c.risk?.multiplier) ? c.risk : null;
  const available = copyAvailability(c, d);
  const status = available.label, statusClass = available.badge;
  const used = c.share ? Math.min(100, (c.used / c.share) * 100) : 0;
  const mult = available.multiplier;
  const how = mult >= 0.999 ? "на полную" : mult > 0 ? `на ${num(mult * 100)}%` : "не копирует";
  // 1.29: one compact row — who, state, result, how much is copied; the rest under «Подробнее»
  return `<article class="card pl-card pl-row ${c.warnings?.length ? "warn" : ""}" data-key="${c.wallet}">
    <div class="pl-head">${avatar(c.wallet, c.image, c.name, 36)}<div class="pl-id"><a href="/traders/${c.wallet}"><b>${c.pinned ? icon("pin", 12) + " " : ""}${esc(playerName(c))}</b></a>
      <small>${esc(c.kind_label || "")} · в&nbsp;составе&nbsp;${days(c.active_since)}&nbsp;дн.</small>
      <div class="pl-badges"><span class="badge ${statusClass}">${status}</span>${risk?.trial ? '<span class="badge badge-gray">Испытание</span>' : ""}</div></div>
      <div class="pl-copy-result"><strong class="${tone(knownCopyPnl(cp), 0, 0)}" title="${esc(copyValuationNote(cp))}">${copyPnl(cp)}</strong><span>за всё время</span></div></div>
    <div class="pl-share"><span>${mult > 0 ? `Копирует ${how}` : "Не копирует"}</span><div class="share-bar"><i style="width:${used}%"></i></div><small>${usd(c.used)} из ${usd(c.share)}</small></div>
    ${available.reason ? `<div class="pl-policy-reason">${icon(available.blocked ? "pause" : "info", 14)}<span>${esc(available.reason)}</span></div>` : ""}
    <details class="pl-more"><summary>Подробнее</summary>
      <dl class="pl-stats">
        <div><dt>Зафиксировано</dt><dd class="${tone(cp.realized, 0, 0)}">${cp.realized == null ? "—" : signedUsd(cp.realized)}</dd></div>
        <div><dt>С последнего включения</dt><dd class="${tone(knownCopyPnl(episode), 0, 0)}">${copyPnl(episode)}</dd></div>
        <div><dt>Новые вложения</dt><dd>${num(available.multiplier * 100)}%<small> от базовой копии</small></dd>${available.blocked && available.baseMultiplier > 0 ? `<small>После снятия ограничения — до ${num(available.baseMultiplier * 100)}%</small>` : ""}</div>
        <div><dt>Копии</dt><dd>${num(cp.closed || 0)} закрыто${cp.closed ? ` · ${p100(cp.wr)} в плюс` : ""}</dd></div></dl>
      <div class="pl-diagnostic">${pr.roi != null ? `<span>На истории: ${sp100(pr.roi)} на ставку</span>` : ""}
        ${risk?.trial ? `<span>Испытание: ${num(risk.trial_events)} из ${num(risk.trial_need_events)} событий</span>` : ""}
        ${risk?.profit_protected ? `<span>Отдал от пика: ${num(risk.giveback_pct, 1)}% · предел ${num(s.profit_giveback_pct)}%</span>` : ""}
        ${episode?.history_quality === "legacy_aggregate" ? "<span>Старые копии посчитаны вместе, по включениям неточно</span>" : ""}</div>
      ${c.warnings?.length ? `<div class="pl-warn">${icon("alert", 14)} ${c.warnings.map(esc).join(" · ")}</div>` : ""}
      <div class="pl-actions"><button class="btn btn-sm" data-act="${c.pinned ? "unpin" : "pin"}" data-w="${c.wallet}">${icon("pin", 14)} ${c.pinned ? "Открепить" : "Закрепить"}</button>
        <button class="btn btn-sm" data-act="replace" data-w="${c.wallet}">${icon("swap", 14)} Заменить</button>
        ${risk?.pause_latched && !risk.data_paused ? `<button class="btn btn-sm" data-risk-reset="${c.wallet}">База риска</button>` : ""}
        <button class="btn btn-sm btn-danger-ghost" data-act="ban" data-w="${c.wallet}">${icon("ban", 14)} Исключить</button></div></details>
    <button class="btn btn-sm pl-why" data-detail="${c.wallet}">${icon("info", 14)} Почему выбран</button></article>`;
}

function benchCard(c, s) {
  const pr = c.probation || {}, sh = pr.shadow || {}, pf = c.profile || {};
  const dayPct = Math.min(100, ((pr.days || 0) / (pr.need_days || s.probation_days)) * 100);
  const profitMode = s.retention_mode !== "legacy";
  const observed = profitMode ? sh.completed_events || 0 : sh.new || 0;
  const need = profitMode ? pr.need_events || Math.max(s.probation_min_bets, s.history_min_events) : pr.need_bets || s.probation_min_bets;
  const betPct = Math.min(100, (observed / need) * 100);
  const label = pr.ready ? '<span class="badge badge-green">Готов войти в состав</span>' : pr.early_ok ? '<span class="badge badge-gold">Можно досрочно</span>' : '<span class="badge badge-gray">Испытание</span>';
  return `<article class="card pl-card bench" data-key="${c.wallet}" draggable="true" title="Перетащите на «Состав», чтобы перевести">
    <div class="pl-head">${avatar(c.wallet, c.image, c.name, 40)}<div class="pl-id"><a href="/traders/${c.wallet}"><b>${esc(playerName(c))}</b></a>
      <small>${esc(c.kind_label || "")} · на скамейке ${days(c.bench_since)} дн.</small><div class="pl-badges">${label}${c.manual ? '<span class="badge badge-gray">Вручную</span>' : ""}${c.recounting ? '<span class="badge badge-gray" title="Оценка пересчитывается по новым правилам отбора">Пересчёт</span>' : ""}</div></div>
      ${scoreRing(c.score)}</div>
    <div class="probation"><div><span>Срок</span><div class="share-bar"><i style="width:${dayPct}%"></i></div><small>${Math.floor(pr.days || 0)} из ${pr.need_days || s.probation_days} дн.</small></div>
      <div><span>${profitMode ? "Завершённые события" : "Новые ставки"}</span><div class="share-bar"><i style="width:${betPct}%"></i></div><small>${observed} из ${need}</small></div></div>
    <dl class="pl-stats">
      <div><dt>Историческая модель</dt><dd class="${tone(pf.roi, 0.0001, 0)}">${sp100(pf.roi)} <small>на позицию</small></dd></div>
      <div><dt>Завершено на испытании</dt><dd>${num(sh.decided || 0)} <small>позиций</small></dd></div>
      <div><dt>Теневая оценка</dt><dd class="${tone(sh.roi_all, 0.0001, 0)}">${sp100(sh.roi_all)} <small>${sh.open || 0} открытых</small></dd></div></dl>
    ${analysisNote(c.analysis || pf.analysis)}
    <div class="pl-actions"><button class="btn btn-sm" data-detail="${c.wallet}">${icon("info", 14)} Подробнее</button>
      <button class="btn btn-sm" data-act="promote" data-w="${c.wallet}">${icon("arrow", 14)} В состав сейчас</button>
      <button class="btn btn-sm" data-act="remove" data-w="${c.wallet}">${icon("x", 14)} Убрать</button>
      <button class="btn btn-sm btn-danger-ghost" data-act="ban" data-w="${c.wallet}" title="Исключить навсегда">${icon("ban", 14)}</button></div></article>`;
}

function rosterTab(host, d, main, update = false) {
  const $ = (selector, root = host) => root.querySelector(selector);
  const s = d.settings, act = d.players.active, ret = d.players.retired;
  const empty = s.active_count - act.length;
  patchHTML(host, `${!d.enabled ? `<p class="note-line">${icon("pause", 14)} Автопилот выключен: состав не меняется, новые ставки не копируются.</p>` : ""}
    <div class="pl-grid">${act.map((c) => activeCard(c, s, d)).join("")}
      ${empty > 0 ? Array.from({ length: Math.min(empty, 4) }, () => `<article class="card pl-card empty"><span>${icon("users", 22)}</span><b>Свободное место</b>
        <small>${d.players.bench.some((b) => b.probation?.ready || b.probation?.early_ok) ? "Займёт лучший со скамейки при следующем пересмотре" :
          d.scout.profiled < 20 ? "Идёт проверка кандидатов…" : "Ждём, пока кто-то пройдёт испытание"}</small></article>`).join("") : ""}</div>
    ${ret.length ? `<h2 class="sub-h">Недавно выбыли</h2><div class="tablewrap"><table class="table"><thead><tr><th>Игрок</th><th>Причина</th><th class="num">Копии</th><th class="num">Результат</th><th>Может вернуться</th><th></th></tr></thead><tbody>
      ${ret.slice(0, 12).map((c) => `<tr><td><a class="trader-cell" href="/traders/${c.wallet}">${avatar(c.wallet, c.image, c.name, 24)}<span>${esc(playerName(c))}</span></a></td>
        <td class="small">${esc(c.reason)}</td><td class="num">${c.copies?.closed ? `${c.copies.wins}–${c.copies.losses}` : "—"}</td>
        <td class="num ${(c.copies?.pnl || 0) >= 0 ? "up" : "down"}">${c.copies ? signedUsd(c.copies.pnl) : "—"}</td>
        <td class="small">${c.until && c.until > Date.now() / 1000 ? new Date(c.until * 1000).toLocaleDateString("ru-RU") : "сейчас"}</td>
        <td class="num nowrap"><button class="btn btn-sm" data-act="restore" data-w="${c.wallet}">${icon("arrow", 13)} Вернуть</button> <button class="btn btn-sm" data-detail="${c.wallet}">Подробнее</button></td></tr>`).join("")}</tbody></table></div>` : ""}`, { preserve: update ? [] : [] });
}

function benchTab(host, d, main, update = false) {
  const $ = (selector, root = host) => root.querySelector(selector);
  const s = d.settings, bench = d.players.bench, banned = d.players.banned;
  patchHTML(host, `<p class="note-line">${icon("info", 14)} На скамейке игроки ${s.probation_days} дней проверяются без денег: их новые ставки оцениваются как копии. Прошедшие испытание занимают места выбывших.</p>
    ${bench.length ? `<div class="pl-grid">${bench.map((c) => benchCard(c, s)).join("")}</div>` : emptyBox("Скамейка пуста", d.scout.profiled < 20 ? "Фоновый поиск ещё проверяет кандидатов." : "Сейчас нет свободных кандидатов, прошедших отбор. Ослабьте пороги в настройках или добавьте игрока вручную во вкладке «Кандидаты».")}
    ${banned.length ? `<h2 class="sub-h">Исключённые вручную</h2><div class="list-cards">${banned.map((c) => `<div class="row-card">${avatar(c.wallet, c.image, c.name, 32)}<span><b>${esc(playerName(c))}</b><small>${short(c.wallet)}</small></span>
      <span class="row-card-acts"><button class="btn btn-sm btn-primary" data-act="restore" data-w="${c.wallet}">${icon("arrow", 13)} В состав</button>
      <button class="btn btn-sm" data-act="unban" data-w="${c.wallet}" data-tip="Автопилот снова сможет выбрать игрока сам">Снять запрет</button></span></div>`).join("")}</div>` : ""}`, { preserve: update ? [] : [] });
}

// ------------------------------------------------------------------ candidates
const CAND_SORTS = { score: (r) => r.score, wr: (r) => r.wr ?? -1, lb: (r) => r.lb ?? -1, roi: (r) => r.roi ?? -9, n: (r) => r.n, events: (r) => r.analysis?.events || 0, new: (r) => r.new_14d,
  slip: (r) => -(r.slip ?? 9), excess: (r) => r.skill_excess ?? -9, skill: (r) => r.skill_edge ?? -9 };

async function candidatesTab(host, d, main, update = false) {
  const $ = (selector, root = host) => root.querySelector(selector);
  const scope = pageScope(host);
  let pending = candidateRequests.get(host);
  if (!pending) {
    pending = { timer: 0, controller: null, revision: 0 };
    candidateRequests.set(host, pending);
    scope.onDispose(() => { clearTimeout(pending.timer); pending.controller?.abort(); });
  }
  const q = route().q;
  const passed = q.get("passed") !== "0";
  const sort = CAND_SORTS[q.get("sort")] ? q.get("sort") : "score";
  patchHTML(host, `<div class="filters-row"><div class="search-inline">${icon("search", 15)}<input id="c-q" type="search" placeholder="Имя или адрес" value="${esc(q.get("q") || "")}" aria-label="Поиск игрока"></div>
      <label class="toggle"><input type="checkbox" id="c-passed" ${passed ? "checked" : ""}><span></span> Только прошедшие отбор</label>
      <form class="add-wallet" id="c-add"><input name="w" placeholder="Добавить по адресу 0x…" pattern="0x[0-9a-fA-F]{40}" required spellcheck="false" aria-label="Адрес игрока"><button class="btn btn-sm">${icon("plus", 14)} На скамейку</button></form></div>
    <p class="muted small" id="c-meta"></p><div class="tablewrap" id="c-table"><div class="sk-block tall"></div></div>`, { preserve: update ? [".filters-row", "#c-table"] : [] });
  $("#c-q").oninput = (e) => {
    clearTimeout(pending.timer);
    pending.revision++;
    pending.controller?.abort();
    pending.timer = setTimeout(() => {
      if (!scope.active()) return;
      replaceQuery({ q: e.target.value.trim() || null });
      void candidatesTab(host, autopilotSnapshots.get(main) || d, main, true);
    }, 400);
  };
  $("#c-passed").onchange = (e) => go(withQuery({ passed: e.target.checked ? null : "0" }));
  $("#c-add").onsubmit = guardSubmit($("#c-add"), async (e) => {
    try {
      await api("/api/autopilot/action", { wallet: e.target.w.value.trim(), action: "bench" });
      toast("Игрок добавлен на скамейку. Его история проверяется в фоне");
      go(withQuery({ tab: "bench" }));
    } catch (err) {
      toast(err.message, "bad");
    }
  });
  pending.controller?.abort();
  const controller = pending.controller = new AbortController(), revision = ++pending.revision;
  const current = () => scope.active() && pending.revision === revision && !controller.signal.aborted;
  $("#c-table").setAttribute("aria-busy", "true");
  try {
    const res = await api(`/api/autopilot/candidates?passed=${passed ? 1 : 0}&q=${encodeURIComponent(q.get("q") || "")}`, undefined, { signal: controller.signal });
    if (!current()) return;
    const dir = q.get("dir") === "asc" ? 1 : -1;
    const rows = res.rows.slice().sort((a, b) => dir * (CAND_SORTS[sort](a) - CAND_SORTS[sort](b)));
    $("#c-meta").textContent = `Проверено игроков: ${num(res.scout.profiled)} из ${num(res.scout.total)} найденных в рейтингах Polymarket. Отбор пересчитывается с вашими порогами.`;
    const th = (key, label) => {
      const cur = sort === key;
      return `<th class="num"><a class="sort ${cur ? "cur" : ""}" href="${withQuery({ sort: key, dir: cur && dir < 0 ? "asc" : null })}" data-keep-scroll>${label}${cur ? `<span class="sort-ic">${dir < 0 ? "▼" : "▲"}</span>` : ""}</a></th>`;
    };
    const stateLabel = { active: '<span class="badge badge-green">В составе</span>', bench: '<span class="badge badge-gold">На скамейке</span>',
      retired: '<span class="badge badge-gray">Выбыл</span>', banned: '<span class="badge badge-red">Исключён</span>' };
    const skill = d.settings.selection === "skill";
    const mid = skill ? `${th("events", "Событий")}${th("skill", "Модельная оценка")}` : `${th("lb", "Надёжно")}${th("roi", "Доходность")}`;
    const midCells = (r) => skill
      ? `<td class="num">${r.analysis ? num(r.analysis.events) : "—"}</td>
         <td class="num ${tone(r.skill_edge, 0.0001, 0)}" title="Историческая доходность копии с поправкой на объём истории; не прогноз">${r.skill_edge == null ? "—" : sp100(r.skill_edge)}</td>`
      : `<td class="num">${p100(r.lb)}</td><td class="num ${tone(r.roi, 0.0001, 0)}">${sp100(r.roi)}</td>`;
    patchHTML($("#c-table"), rows.length ? `<table class="table table-tight"><thead><tr><th>Игрок</th><th>Тип</th>${th("n", "Ставок")}${th("wr", "Выигрыши")}${mid}${th("new", "Новых 14 дн")}${th("slip", "Проскальз.")}${th("score", "Балл")}<th>Отбор</th><th></th></tr></thead><tbody>
      ${rows.map((r) => `<tr data-key="${esc(r.wallet)}"><td><a class="trader-cell" href="/traders/${r.wallet}">${avatar(r.wallet, r.image, r.name, 26)}<span>${esc(playerName(r))}${r.analysis ? `<small title="${esc(r.analysis.reason)}">${r.analysis.selected_days} дн. · ${r.analysis.sufficient ? "данных достаточно" : "мало данных"}</small>` : ""}</span></a></td>
        <td class="small">${esc(r.kind_label)}</td><td class="num">${num(r.n)}</td><td class="num">${p100(r.wr)}</td>
        ${midCells(r)}<td class="num">${num(r.new_14d)}</td>
        <td class="num">${r.slip == null ? "—" : cents(r.slip)}</td><td class="num"><b>${Math.round(r.score)}</b></td>
        <td class="small">${r.state ? stateLabel[r.state] : r.passed ? '<span class="badge badge-green">Проходит</span>' : `<span class="muted" title="${esc(r.failed.join(", "))}">${esc(r.failed.slice(0, 2).join(", "))}${r.failed.length > 2 ? "…" : ""}</span>`}</td>
        <td class="num nowrap"><button class="btn btn-sm" data-detail="${r.wallet}" title="Подробнее">${icon("info", 14)}<span class="btn-label">Подробнее</span></button>${!r.state ? ` <button class="btn btn-sm" data-act="bench" data-w="${r.wallet}" title="На скамейку">${icon("plus", 14)}<span class="btn-label">На скамейку</span></button>` : ""}</td></tr>`).join("")}</tbody></table>`
      : `<div class="pad">${emptyBox(res.scout.profiled ? "Никто не проходит отбор" : "Кандидаты ещё проверяются", res.scout.profiled ? "Снимите флажок «Только прошедшие отбор», чтобы увидеть всех, или ослабьте пороги в настройках." : "Фоновый поиск читает рейтинги Polymarket и историю игроков. Первые результаты появятся через несколько минут.")}</div>`);
  } catch (e) {
    if (!current() || e.name === "AbortError") return;
    patchHTML($("#c-table"), errorBox(e, false));
  } finally {
    if (current()) $("#c-table").removeAttribute("aria-busy");
  }
}

// ------------------------------------------------------------------ bets, activity, log
async function betsTab(host, d, main, update = false) {
  const $ = (selector, root = host) => root.querySelector(selector);
  const q = route().q;
  const status = ["all", "closed"].includes(q.get("status")) ? (q.get("status") === "all" ? "" : "closed") : "open";
  patchHTML(host, `<div class="filters-row"><div class="seg">${[["open", "Открытые"], ["closed", "Закрытые"], ["", "Все"]].map(([k, l]) =>
    `<a href="${withQuery({ status: k === "open" ? null : k || "all" })}" class="${status === k ? "cur" : ""}" data-keep-scroll>${l}</a>`).join("")}</div>
    <span class="muted small">Нажмите на строку — подробности и продажа.</span></div>
    <div class="tablewrap" id="b-table"><div class="sk-block tall"></div></div>`, { preserve: update ? [".filters-row", "#b-table"] : [] });
  try {
    const rows = await api("/api/autopilot/bets?status=" + status);
    const box = $("#b-table");
    patchHTML(box, rows.length ? betsTable(rows, status) : `<div class="pad">${emptyBox("Ставок пока нет", "Копии появятся, когда игроки из состава сделают новые ставки.")}</div>`);
    bindRows(box, loadExit(rows));
  } catch (e) {
    if (update || !pageScope(host).active()) throw e;
    $("#b-table").innerHTML = errorBox(e, false);
  }
}

async function activityTab(host, d, main, update = false) {
  const $ = (selector, root = host) => root.querySelector(selector);
  const q = route().q;
  const status = ["filled", "waiting", "skipped", "failed"].includes(q.get("status")) ? q.get("status") : "";
  patchHTML(host, `<div class="filters-row"><div class="seg">${[["", "Все"], ["filled", "Скопировано"], ["waiting", "Ждут цену"], ["skipped", "Пропущено"], ["failed", "Ошибка"]].map(([k, l]) =>
    `<a href="${withQuery({ status: k || null })}" class="${status === k ? "cur" : ""}" data-keep-scroll>${l}</a>`).join("")}</div>
    <span class="muted small">Каждая сделка игроков из состава: сколько вложил игрок и сколько мы. Нажмите на строку — подробности.</span></div><div class="tablewrap" id="act"><div class="sk-block tall"></div></div>`, { preserve: update ? [".filters-row", "#act"] : [] });
  try {
    let rows = await api("/api/autopilot/events?status=" + status);
    const box = $("#act");
    const reason = route().q.get("reason");
    const all = rows;
    if (reason) rows = rows.filter((r) => r.status === "skipped" && reasonGroup(r.reason).key === reason);
    // 1.29: a run of the same skipped trade (same player, market, reason) is one row with "×N"
    const grouped = [];
    for (const r of rows) {
      const last = grouped[grouped.length - 1];
      if (last && r.status === "skipped" && last.status === "skipped" && last.leader === r.leader && last.title === r.title && reasonGroup(last.reason).key === reasonGroup(r.reason).key) last.group_n = (last.group_n || 1) + 1;
      else grouped.push({ ...r });
    }
    rows = grouped;
    const st = d?.settings || {};
    const slip = st.copy_mode === "limit" ? `лимитная заявка по цене игрока, ждёт ${st.limit_wait_min} мин`
      : st.copy_slip != null ? `до ${cents(st.copy_slip)} и до ${num(st.copy_slip_pct)}% цены игрока` : "";
    const sig = signalStats(all);
    patchHTML(box, rows.length ? `<div class="ap-sig-head">${sig.skipped ? `<div class="ap-sig-reasons"><span class="muted small">Почему пропущено${reason ? ` · <a href="${withQuery({ reason: null })}" data-keep-scroll>сбросить «${esc(reason)}»</a>` : ""}</span>${reasonsBar(sig)}</div>` : ""}${delayHistogram(all)}</div>${activityTable(rows, {
      who: "Игрок", filled: "Скопировано", slip,
      settings: () => `<button class="btn btn-sm" type="button" data-open-settings>${icon("sliders", 14)} Изменить в настройках</button>` })}`
      : `<div class="pad">${emptyBox("Событий пока нет", "Здесь появятся сделки игроков из состава.")}</div>`);
    bindRows(box);
    box.onclick = (e) => e.target.closest("[data-open-settings]") && $("#ap-settings", main)?.click();
  } catch (e) {
    if (update || !pageScope(host).active()) throw e;
    $("#act").innerHTML = errorBox(e, false);
  }
}

const LOG_ICONS = { enable: "play", disable: "pause", bench: "users", promote: "arrow", bootstrap: "bolt", pass: "check", fail: "x",
  replace: "swap", rotate: "swap", retire: "logout", ban: "ban", unban: "check", pin: "pin", unpin: "pin", settings: "sliders", manual: "plus" };

// ------------------------------------------------------------------ history check
async function historyTab(host, d) {
  const $ = (selector, root = host) => root.querySelector(selector);
  host.innerHTML = '<div class="sk-block tall"></div>';
  let res;
  try {
    res = (await api("/api/autopilot/backtest")).result;
  } catch (e) {
    host.innerHTML = errorBox(e, false);
    return;
  }
  const block = (title, x, note) => `<div class="bt-col"><h3>${title}</h3>${x && x.bets ? `<dl>
      <div><dt>Решённых ставок</dt><dd>${num(x.bets)}</dd></div><div><dt>Выиграно</dt><dd class="${tone(x.wr, d.settings.min_wr / 100, 0.55)}">${p100(x.wr, 1)}</dd></div>
      <div><dt>Доходность на ставку</dt><dd class="${tone(x.roi, 0.0001, 0)}">${sp100(x.roi)}</dd></div><div><dt>Ещё открыто</dt><dd>${num(x.open)} <small>${sp100(x.open_roi)} по рынку</small></dd></div></dl>` : '<p class="muted">Нет данных</p>'}<small class="muted">${note}</small></div>`;
  host.innerHTML = `<section class="card bt"><div class="list-head"><h2>Проверка на истории · ${res ? res.days : 60} дней</h2>
      <button class="btn btn-sm" id="bt-run">${icon("clock", 14)} Пересчитать</button></div>
    <p class="muted">${res?.point_in_time ? "Игроки выбраны только по тому, что было известно на дату: позиции, открытые позже, не видны, закрытые позже считаются открытыми без итога и цены. Потом их копии сравниваются со всеми кандидатами той даты." : "Используются сохранённые сегодня позиции и кандидаты."} Расчёт помогает исследовать правила, но не доказывает доходность стратегии.</p>
    ${res ? `<div class="bt-grid">${block("Состав по правилам", res.roster, `${res.players.length} игроков из ${res.eligible} прошедших отбор на ${new Date(res.as_of * 1000).toLocaleDateString("ru-RU")}`)}
      ${block("Все кандидаты без отбора", res.baseline, "Для сравнения: все проверенные игроки")}</div>
      ${res.players.length ? `<div class="tablewrap"><table class="table"><thead><tr><th>Игрок</th><th class="num">Балл тогда</th><th class="num">До: ставок</th><th class="num">До: выигрыши</th><th class="num">После: ставок</th><th class="num">После: выигрыши</th><th class="num">После: доходность</th></tr></thead><tbody>
        ${res.players.map((p) => `<tr><td><a class="trader-cell" href="/traders/${p.wallet}">${avatar(p.wallet, p.image, p.name, 24)}<span>${esc(playerName(p))}</span></a></td>
          <td class="num">${Math.round(p.score)}</td><td class="num">${num(p.before.n)}</td><td class="num">${p100(p.before.wr)}</td>
          <td class="num">${num(p.after?.bets)}</td><td class="num ${tone(p.after?.wr, d.settings.min_wr / 100, 0.55)}">${p100(p.after?.wr)}</td>
          <td class="num ${tone(p.after?.roi, 0.0001, 0)}">${sp100(p.after?.roi)}</td></tr>`).join("")}</tbody></table></div>` : ""}
      ${res.roster?.roi != null && res.baseline?.roi != null ? `<p class="note-line"><b>Вклад отбора: ${sp100(res.roster.roi - res.baseline.roi)}</b> на ставку против копирования всех кандидатов.</p>` : ""}
      <p class="note-line">${icon("alert", 14)} ${(res.limitations || ["Оценка завышена: кандидаты берутся из сегодняшних рейтингов."]).map(esc).join(". ")}. Решающая проверка — работа автопилота на виртуальных деньгах. Посчитано ${ago(res.now)}.</p>`
      : `<p class="muted">Проверка ещё не считалась. Для неё нужно хотя бы 20 проверенных игроков (сейчас ${num(d.scout.profiled)}).</p>`}</section>`;
  $("#bt-run").onclick = async (e) => {
    e.target.disabled = true;
    e.target.textContent = "Считаю…";
    try {
      await api("/api/autopilot/backtest", {});
      historyTab(host, d);
    } catch (err) {
      toast(err.message, "bad");
      e.target.disabled = false;
    }
  };
}

// ------------------------------------------------------------------ player detail and actions
const ACTIONS = {
  pin: ["Закрепить игрока?", "Автопилот не будет автоматически менять этого игрока. Ограничения риска продолжат действовать и смогут уменьшить или остановить новые покупки.", "Закрепить", false],
  replace: ["Заменить игрока?", "Новые ставки игрока перестанут копироваться, открытые копии закроются вместе с его продажами. Место займёт лучший со скамейки.", "Заменить", true],
  ban: ["Исключить навсегда?", "Автопилот больше не будет выбирать этого игрока. Если он в составе, его новые ставки перестанут копироваться.", "Исключить", true],
  promote: ["Перевести в состав сейчас?", "Игрок войдёт в состав без завершённого испытания. Его новые покупки будут ограничены общим бюджетом испытания и правилами риска.", "Перевести", false],
  remove: ["Убрать со скамейки?", "Игрок вернётся в общий список кандидатов.", "Убрать", false],
  restore: ["Вернуть игрока в состав?", "Если в составе есть свободное место, копирование начнётся сразу, без испытания. Если мест нет — игрок встанет на скамейку. Лимиты денег и защита прибыли действуют как обычно.", "Вернуть", false],
};

async function onPlayerAction(e, main = $("#main")) {
  const reset = e.target.closest("[data-risk-reset]");
  if (reset) return resetRisk(reset.dataset.riskReset, main);
  const det = e.target.closest("[data-detail]");
  if (det) return playerDialog(det.dataset.detail, main);
  const b = e.target.closest("[data-act]");
  if (!b) return;
  const what = b.dataset.act;
  const ask = ACTIONS[what];
  if (ask && !(await confirmBox(ask[0], ask[1], ask[2], ask[3], { hold: what === "ban" || what === "replace" }))) return;
  try {
    const res = await api("/api/autopilot/action", { wallet: b.dataset.w, action: what });
    if (what === "restore") toast(res?.card?.state === "active" ? "Игрок вернулся в состав" : "Состав заполнен: игрок на скамейке, войдёт после испытания");
    else toast({ pin: "Игрок закреплён", unpin: "Игрок откреплён", replace: "Игрок выведен из состава, замена — в течение минуты", ban: "Игрок исключён",
      unban: "Игрок снова может быть выбран", promote: "Игрок переведён в состав", remove: "Игрок убран со скамейки", bench: "Игрок на скамейке" }[what] || "Готово");
    if (location.pathname === "/autopilot") refreshPage(main);
  } catch (err) {
    toast(err.message, "bad");
  }
}

function checkValue(c) {
  if (c.value == null) return "—";
  if (["wr", "lb", "roi", "top"].includes(c.key) || (c.key === "edge" && c.group === "skill")) return String(c.value).replace(".", ",") + "%";
  if (c.key === "excess") return String(c.value).replace(".", ",") + " п. п.";
  if (["edge", "slip"].includes(c.key)) return "$" + Number(c.value).toFixed(3).replace(".", ",");
  return esc(String(c.value));
}

// One of the player's own bets: what it cost, entry -> exit price and how it ended (open ones at the current price).
function recentBet(b) {
  const open = b.state === "open";
  const end = open ? b.mark : b.exit;
  const ret = end != null && b.entry ? (end - b.entry) / b.entry : null;
  const pct = ret == null ? "" : (ret >= 0 ? "+" : "−") + Math.abs(ret * 100).toFixed(Math.abs(ret) < 0.1 ? 1 : 0).replace(".", ",") + "%";
  const [label, tone] = open ? ["идёт", ret == null ? "" : ret >= 0 ? "up" : "down"] : end === 1 ? ["выигрыш", "up"] : end === 0 ? ["проигрыш", "down"]
    : ["продана", ret >= 0 ? "up" : "down"];
  return `<div class="pb-row"><div class="pb-main"><a href="/event/${esc(b.event_slug)}">${esc(b.title)}</a>
      <small><span class="pill ${/^no$/i.test(b.outcome || "") ? "pill-red" : "pill-green"}">${esc(yesNo(b.outcome) || "—")}</span> ${dateTime(b.opened).slice(0, -3)} · ${usd(b.entry * b.size, 0)}</small></div>
    <div class="pb-num"><b>${cents(b.entry)} → ${end == null ? "—" : cents(end)}</b><small class="${tone}">${label}${pct ? " · " + pct : ""}</small></div></div>`;
}

async function playerDialog(wallet, main = $("#main")) {
  const dl = modal("Оценка игрока", '<div class="sk-block tall"></div>', { wide: true });
  let p, decisions;
  try {
    [p, decisions] = await Promise.all([
      api("/api/autopilot/player?wallet=" + wallet),
      api("/api/autopilot/decisions?wallet=" + wallet + "&limit=10").catch(() => null),
    ]);
  } catch (e) {
    if (!dl.open) return;
    $(".modal-body", dl).innerHTML = errorBox(e, false);
    return;
  }
  if (!dl.open) return;
  // a profile counted by an older version has no verdict until it is recomputed (a few minutes after an update)
  const m = p.metrics, v = p.verdict || { score: null, passed: false, failed: [], checks: [], recounting: true }, f = p.facts || {};
  const body = $(".modal-body", dl);
  if (!m) {
    body.innerHTML = `<div class="pl-head">${avatar(wallet, p.image, p.name, 44)}<div class="pl-id"><b>${esc(p.name || short(wallet))}</b><small>${short(wallet)}</small></div></div>
      <p class="muted">История игрока ещё проверяется в фоне. Обычно это занимает несколько минут.</p>`;
    return;
  }
  const months = m.monthly || [], card = p.card, cp = card && lifetimeCopies(card);
  const risk = Number.isFinite(card?.risk?.multiplier) ? card.risk : null;
  const available = copyAvailability(card, autopilotSnapshots.get(main));
  const analysis = card?.analysis || p.analysis || m.analysis || v.analysis;
  body.innerHTML = `<div class="pl-head">${avatar(wallet, p.image, p.name, 44)}<div class="pl-id"><a href="/traders/${wallet}"><b>${esc(p.name || short(wallet))}</b></a>
      <small>${esc(p.kind_label)} · проверен ${ago(p.profiled)}${m.partial ? " · история прочитана частично" : ""}</small></div>${scoreRing(v.score)}</div>
    ${cp ? `<section class="ap-player-results"><div><small>Ваши копии за всё время</small><strong class="${tone(knownCopyPnl(cp), 0, 0)}">${copyPnl(cp)}</strong><span>${copyValuationNote(cp)}</span></div>
      <div><small>Зафиксировано</small><strong class="${tone(cp.realized, 0, 0)}">${cp.realized == null ? "—" : signedUsd(cp.realized)}</strong><span>Продажи и разрешённые позиции</span></div>
      <div><small>Текущее включение</small><strong class="${tone(knownCopyPnl(card.copies_episode), 0, 0)}">${copyPnl(card.copies_episode)}</strong><span>С ${dateTime(card.active_since || card.since)}${card.copies_episode?.history_quality === "legacy_aggregate" ? " · старые агрегированные данные" : ""}</span></div></section>` : ""}
    ${cp?.history_quality === "legacy_aggregate" ? '<p class="muted small">В старой истории покупки одного токена могли объединяться между включениями. Общий финансовый результат сохранён; точность распределения старых копий по эпизодам ограничена.</p>' : ""}
    ${risk ? `<section class="ap-player-policy"><div><span class="badge ${available.badge}">${available.label}</span>${risk.trial ? '<span class="badge badge-gray">Испытание с лимитом</span>' : ""}</div><p>${esc(available.reason || "Новые покупки разрешены в пределах действующих лимитов")}</p>
      <dl><div><dt>Новые вложения сейчас</dt><dd>${num(available.multiplier * 100)}% базового размера</dd></div><div><dt>База риска игрока</dt><dd>${usd(risk.baseline)}</dd></div>
      <div><dt>Наблюдаемый пик результата</dt><dd>${signedUsd(risk.profit_peak || 0)}</dd></div><div><dt>Защита прибыли</dt><dd>${risk.data_paused ? "Ждём свежую оценку" : risk.profit_protected ? `Действует · возврат ${num(risk.giveback_pct, 1)}%` : "Порог ещё не достигнут"}</dd></div></dl>
      <small>Максимум сохраняется по наблюдаемым оценкам; прошлый пик не восстанавливается из сегодняшних цен. Пауза покупок сохраняет сопровождение открытых позиций.</small>
      ${risk.pause_latched && !risk.data_paused ? `<button class="btn btn-sm" data-risk-reset="${wallet}">Пересмотреть базу риска игрока</button>` : ""}</section>` : ""}
    ${v.recounting ? `<div class="verdict">${icon("clock", 16)} Оценка пересчитывается по новым правилам отбора — это займёт несколько минут</div>`
      : `<div class="verdict ${v.passed ? "ok" : "no"}">${v.passed ? icon("check", 16) + " Проходит отбор по вашим правилам" : icon("x", 16) + " Не проходит: " + esc(v.failed.join(", ").toLowerCase())}</div>`}
    <div class="checks ap-policy-checks">${v.checks.map((c) => `<div class="${c.ok ? "ok" : c.role && c.role !== "hard" ? "is-warning" : "no"}" title="${esc(c.reason || "")}">${icon(c.ok ? "check" : c.role && c.role !== "hard" ? "info" : "x", 14)}<span>${esc(c.label)}${c.role ? `<em>${GATE_ROLES[c.role] || esc(c.role)}</em>` : ""}</span><b>${checkValue(c)}</b><small>${c.key === "type" ? "" : esc(String(c.need || "").replace(".", ","))}</small></div>`).join("")}</div>
    ${analysisWindows(analysis)}
    ${catTable(p.categories || [])}
    <h3 class="sub-h">Историческая модель · ${analysis?.selected_days || 180} дней открытия позиций</h3>
    <dl class="pl-stats wide">
      <div><dt>Выигрыши</dt><dd>${m.wins} из ${m.n} <small>${p100(m.wr, 1)}</small></dd></div>
      <div><dt>Надёжная граница</dt><dd>${p100(m.lb, 1)}</dd></div>
      <div><dt>Доходность на ставку</dt><dd class="${tone(m.roi, 0.0001, 0)}">${sp100(m.roi)}</dd></div>
      <div><dt>Средний вход</dt><dd>${cents(m.avg_entry)} <small>преимущество ${m.edge == null ? "—" : "$" + m.edge.toFixed(3).replace(".", ",")}</small></dd></div>
      <div><dt>Коэф. прибыли</dt><dd>${m.pf == null ? "—" : m.pf.toFixed(2).replace(".", ",")}</dd></div>
      <div><dt>Макс. модельная просадка</dt><dd>${m.max_dd == null ? "—" : m.max_dd.toFixed(1).replace(".", ",")} ставки</dd></div>
      <div><dt>Последние ${m.recent_n}</dt><dd>${p100(m.recent_wr)}</dd></div>
      <div><dt>Серия сейчас</dt><dd class="${m.streak >= 0 ? "up" : "down"}">${m.streak > 0 ? m.streak + " выигр." : m.streak < 0 ? -m.streak + " проигр." : "—"}</dd></div>
      <div><dt>Удержание</dt><dd>${m.hold_days == null ? "—" : m.hold_days.toFixed(1).replace(".", ",") + " дн."}</dd></div>
      <div><dt>Новых за 14 / 30 дн.</dt><dd>${m.new_14d} / ${m.new_30d}</dd></div>
      <div><dt>Проскальзывание</dt><dd>${m.slip_measured == null ? "не измерено" : cents(m.slip_measured)} <small>${m.slip_samples || 0} замеров</small></dd></div>
      <div><dt>Открыто сейчас</dt><dd>${m.open_n} <small>${sp100(m.open_r)}</small></dd></div></dl>
    ${months.length ? `<h3 class="sub-h">По месяцам</h3><div class="months">${months.map((x) => `<div title="${x.n} ставок"><i style="height:${Math.max(4, x.wr * 100)}%" class="${x.wr >= 0.7 ? "g" : x.wr >= 0.55 ? "y" : "r"}"></i><b>${p100(x.wr)}</b><small>${x.month.slice(5)}.${x.month.slice(2, 4)}</small></div>`).join("")}</div>` : ""}
    ${f.bets_total ? `<p class="muted small">Тип: на краткосрочных крипторынках ${p100(f.short_share)} ставок, рынков с позициями на обе стороны ${p100(f.both_sides)}, входов дороже $0,95 — ${p100(f.sniper_share)}, сделок в день ${num(f.trades_day, 1)}, продаж ${p100(f.sell_share)}.</p>` : ""}
    ${p.recent_bets?.length ? `<h3 class="sub-h">Последние ставки игрока</h3>
      <p class="muted small">Цена за акцию при входе → при выходе. Выход по $1 — исход сыграл, по $0 — проиграл.</p>
      <div class="pb-list">${p.recent_bets.slice(0, 12).map(recentBet).join("")}</div>` : ""}
    ${decisions?.length ? `<h3 class="sub-h">Почему изменилось копирование</h3><div class="ap-decision-list">${decisions.map((x) => `<article><div><time>${dateTime(x.at)}</time><span>Политика ${num(x.policy_version)}</span></div><p>${esc(x.reason)}</p></article>`).join("")}</div>` : `<p class="muted small">${decisions == null ? "Журнал подробных решений сейчас недоступен." : "Подробные решения сохраняются с момента включения новой политики."}</p>`}
    <div class="modal-actions">${p.card ? (["banned", "retired"].includes(p.card.state) ? `<button class="btn" data-act="restore" data-w="${wallet}">${icon("arrow", 14)} Вернуть в состав</button>` : "") : `<button class="btn" data-act="bench" data-w="${wallet}">${icon("plus", 14)} На скамейку</button>`}
      <a class="btn" href="/traders/${wallet}">${icon("user", 14)} Профиль</a><button class="btn btn-primary" data-close>Закрыть</button></div>`;
  body.addEventListener("click", (e) => {
    const reset = e.target.closest("[data-risk-reset]");
    if (reset) {
      void resetRisk(reset.dataset.riskReset, main, () => dl.close());
      return;
    }
    if (e.target.closest("[data-act]")) {
      dl.close();
      onPlayerAction(e, main);
    }
  });
}

export { playerDialog };

// 1.35: what turning the autopilot off or on changed, with 5 seconds to take it back (UI Lab 5, C6)
function undoNote(main, on) {
  const box = main.querySelector("#ap-undo");
  if (!box) return;
  clearInterval(box._t);
  if (on) {
    box.innerHTML = `<div class="ap-undo ok">${icon("check", 15)}<span>Автопилот работает: новые копии снова делаются.</span></div>`;
    box._t = setTimeout(() => { box.innerHTML = ""; }, 3200);
    return;
  }
  let k = 5;
  box.innerHTML = `<div class="ap-undo">${icon("pause", 15)}<span>Покупки остановлены. Продажи и погашения продолжаются.</span><button type="button" class="btn btn-sm">Вернуть · ${k}</button></div>`;
  const b = box.querySelector("button");
  b.onclick = async () => {
    clearInterval(box._t);
    b.disabled = true;
    try {
      await api("/api/autopilot/enable", { on: true });
      const c = main.querySelector("#ap-on");
      if (c) c.checked = true;
      undoNote(main, true);
      refreshPage(main);
    } catch (err) {
      toast(err.message, "bad");
      b.disabled = false;
    }
  };
  box._t = setInterval(() => {
    k -= 1;
    if (k <= 0) { clearInterval(box._t); b.remove(); } else b.textContent = `Вернуть · ${k}`;
  }, 1000);
}

// 1.36: money of the autopilot in one sheet. «Пополнить» takes it from the main account (or adds new virtual dollars),
// «Вывести» returns free cash to the main account; the capital before → after is visible while typing. On a touch
// screen the withdrawal is confirmed by holding the button (Enter in the amount still submits).
function moneySheet(main, snapshot, start = "in") {
  const d = snapshot(), a = d.account || {};
  const mainFree = state.account?.cash || 0, apFree = a.cash ?? 0;
  let mode = start, src = "main";
  const dl = modal("Деньги автопилота", `<form class="form ap-moneysheet" id="am-form">
    <div class="seg am-tabs" role="tablist" aria-label="Что сделать"><button type="button" role="tab" data-k="in">${icon("plus", 14)} Пополнить</button><button type="button" role="tab" data-k="out">${icon("bank", 14)} Вывести</button></div>
    <div class="am-src" role="radiogroup" aria-label="Откуда"><button type="button" role="radio" data-src="main"><b>С основного счёта</b><small>свободно ${usd(mainFree)}</small></button>
      <button type="button" role="radio" data-src="new"><b>Новые виртуальные</b><small>добавить на счёт автопилота</small></button></div>
    <p class="am-out muted">Свободные деньги автопилота вернутся на основной счёт. Свободно ${usd(apFree)}; деньги в открытых ставках остаются в ставках.</p>
    <label>Сумма, $<input name="amount" type="number" min="0.01" step="0.01" inputmode="decimal" required></label>
    <div class="chips am-chips"></div>
    <p class="am-preview" aria-live="polite"></p>
    <p class="form-error" hidden></p>
    <button class="btn btn-primary btn-block am-go"></button></form>`);
  const f = dl.querySelector("#am-form");
  const free = () => (mode === "out" ? apFree : src === "main" ? mainFree : null);
  const draw = () => {
    f.querySelectorAll(".am-tabs button").forEach((b) => { const on = b.dataset.k === mode; b.classList.toggle("cur", on); b.setAttribute("aria-selected", on); });
    f.querySelectorAll(".am-src button").forEach((b) => { const on = b.dataset.src === src; b.classList.toggle("cur", on); b.setAttribute("aria-checked", on); });
    f.querySelector(".am-src").hidden = mode !== "in";
    f.querySelector(".am-out").hidden = mode !== "out";
    const fr = free();
    f.querySelector(".am-chips").innerHTML = fr == null
      ? [100, 500, 1000, 5000].map((v) => `<button type="button" class="chip" data-v="${v}">$${v.toLocaleString("ru-RU")}</button>`).join("")
      : [25, 50, 100].map((p) => `<button type="button" class="chip" data-v="${Math.floor(fr * p) / 100}">${p === 100 ? "Всё" : p + "%"}</button>`).join("");
    const go = f.querySelector(".am-go");
    go.textContent = mode === "out" ? "Вывести на основной счёт" : src === "main" ? "Перевести в автопилот" : "Пополнить автопилот";
    delete go.dataset.hold;
    go.classList.remove("hold-btn", "nb-hold");
    if (mode === "out") holdConfirm(go);
    preview();
  };
  const preview = () => {
    const v = Number(f.amount.value) || 0, total = a.total || 0;
    const next = mode === "out" ? total - v : total + v;
    f.querySelector(".am-preview").innerHTML = v > 0 ? `Капитал автопилота: <b>${usd(total)}</b> → <b class="${mode === "out" ? "" : "up"}">${usd(Math.max(0, next))}</b>` : "";
  };
  f.addEventListener("click", (e) => {
    const t = e.target.closest("[data-k]"), s = e.target.closest("[data-src]"), c = e.target.closest("[data-v]");
    if (t) { mode = t.dataset.k; draw(); }
    if (s) { src = s.dataset.src; draw(); }
    if (c) { f.amount.value = c.dataset.v; preview(); }
  });
  f.amount.addEventListener("input", preview);
  f.onsubmit = guardSubmit(f, async (e) => {
    e.preventDefault();
    const amount = Number(f.amount.value), err = f.querySelector(".form-error");
    err.hidden = true;
    try {
      if (mode === "out") await api("/api/account/withdraw", { id: a.id, amount });
      else if (src === "main") await api("/api/account/transfer", { id: a.id, amount });
      else await api("/api/account/deposit", { id: a.id, amount });
      dl.close();
      await loadSession();
      header();
      toast(mode === "out" ? `Выведено на основной счёт: ${usd(amount)}` : `Автопилот пополнен на ${usd(amount)}`, "good");
      refreshPage(main);
    } catch (x) {
      err.textContent = x.message;
      err.hidden = false;
    }
  });
  draw();
  f.amount.focus({ preventScroll: true });
}
