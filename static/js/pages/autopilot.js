// Autopilot: auto-selected roster copied from one budget, bench with probation, automatic replacement.
import { holdConfirm, holdTo, toolbar } from "../ui-nav.js";
import { $, $$, delaySummary, ago, api, avatar, cents, confirmBox, dateTime, emptyBox, errorBox, esc, go, hint, icon, loadSession, modal, nameOf, num, route,
  short, signedUsd, state, toast, usd, withQuery, yesNo, pageScope, render, replaceQuery, guardSubmit } from "../core.js";
import { activityTable, betsTable, bindRows, loadExit } from "../trades.js";
import { header, needLogin } from "../layout.js";
import { patchHTML, setText } from "../dom-update.js";
import { copyAvailability, trialBudgetExhausted } from "../autopilot-display.js";
import { attentionRows, betSheet, bridge, showCurveFlag, delayHistogram, drawdownScale, drawResultCurve, journal, LOG_FILTERS, nearMiss,
  openBets, overviewTop, pathStrip, PERIODS, reasonGroup, reasonsBar, resultDays, riskNeedsBanner, rulesSentence, signalStats, whoBrought } from "./autopilot-ui.js";
import { INTEGER_SETTINGS, PRIMARY_SETTINGS, SETTING_GUIDES, SETTING_RANGES, maxPriceForPayout, normalizeSearch, readSettingValue, settingApplies, settingChanges, settingPreview, validateSettingDraft } from "../autopilot-settings-model.js";
import { autopilotSnapshots, lifetimeCopies, refreshPage, sp100, tone } from "./autopilot-common.js";
import { activityTab, betsTab, historyTab } from "./autopilot-history.js";
import { intro, moneySheet, onPlayerAction, undoNote } from "./autopilot-player.js";
import { settingsDialog } from "./autopilot-settings-dialog.js";
import { benchTab, candidatesTab, rosterTab } from "./autopilot-team.js";


// 1.34: five tabs — the overview carries the result (variant A), «Ставки» the bets and copies, «Журнал» the decisions;
// the check on history moved to «Правила». Old links keep working.
const TABS = [["overview", "Обзор", "pilot"], ["bets", "Ставки", "trend"], ["team", "Команда", "users"],
  ["journal", "Журнал", "clock"], ["settings", "Правила", "sliders"]];
const LEGACY_TABS = { roster: "team", bench: "team", candidates: "team", trades: "bets", activity: "bets", log: "journal", decisions: "journal",
  history: "overview", analytics: "overview" };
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

export async function resetRisk(wallet, main, after) {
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

export function analysisNote(analysis) {
  if (!analysis) return "";
  const status = analysis.pending ? "пересчитывается" : analysis.sufficient ? `${num(analysis.events)} событий` : `мало данных: ${num(analysis.events)} событий`;
  return `<div class="ap-analysis-note" title="${esc(analysis.reason || "")}">${icon("chart", 13)}<span>${analysis.selected_days} дн. · ${status}${analysis.partial ? " · частичная история" : ""}</span></div>`;
}

export function analysisWindows(analysis) {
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
      onClick: () => { const c = $("#ap-on"); if (!c || c.disabled) return; c.checked = !c.checked; c.dispatchEvent(new Event("change")); },
      onHold: d.enabled ? () => pauseMenu(main) : null },
    { cls: "round", aria: "Настроить", html: icon("sliders", 18), onClick: () => $("#ap-settings")?.click() },
    { cls: "primary", html: `${icon("wallet", 16)} Деньги`, onClick: () => moneySheet(main, () => autopilotSnapshots.get(main) || d) },
  ]);
  actions();
  // 1.44 (У4): holding the switch (or «Пауза») pauses for a while — it switches itself back on
  holdTo(main.querySelector(".ap-switch"), () => pauseMenu(main), { when: () => !!$("#ap-on")?.checked });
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
    drawResultCurve($("#apo-curve"), sum.curve, since ? sum.at - since * 86400 : null);   // 1.43: a clean curve, no flags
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
    if (latest) drawResultCurve($("#apo-curve"), latest.curve, since ? latest.at - since * 86400 : null);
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
    // 1.44 (Р4): an opened decision about a player shows why — the verdict and its checks — right under it
    if (!host._why) {
      host._why = true;
      host.addEventListener("toggle", async (ev) => {
        const det = ev.target;
        if (!det.matches?.("details.apj[data-w]") || !det.open || det.querySelector(".apj-why")) return;
        const box = document.createElement("div");
        box.className = "apj-why";
        box.setAttribute("data-ui-own", "");
        box.innerHTML = '<div class="sk-line"></div>';
        det.querySelector(".apj-x")?.before(box);
        try {
          const p = await api("/api/autopilot/player?wallet=" + encodeURIComponent(det.dataset.w));
          const v = p.verdict;
          box.innerHTML = !v ? '<p class="muted small">Оценка игрока ещё считается.</p>'
            : `<p class="apj-verdict ${v.passed ? "up" : "down"}">${icon(v.passed ? "check" : "x", 13)} ${v.passed ? "Проходит отбор" : "Не проходит: " + esc((v.failed || []).join(", ").toLowerCase())}${v.score != null ? ` · оценка ${Math.round(v.score)}` : ""}</p>
              <div class="apj-checks">${(v.checks || []).slice(0, 6).map((c) => `<span class="${c.ok ? "ok" : "no"}">${icon(c.ok ? "check" : "x", 11)} ${esc(c.label || c.name || "")}</span>`).join("")}</div>`;
        } catch (err) { box.innerHTML = `<p class="muted small">${esc(err.message)}</p>`; }
      }, true);
    }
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

// ------------------------------------------------------------------ 1.44 (У4): a pause for a while
function pauseMenu(main) {
  const now = new Date(), morning = new Date(now);
  morning.setHours(9, 0, 0, 0);
  if (morning <= now) morning.setDate(morning.getDate() + 1);
  const toMorning = (morning - now) / 3600000;
  const choices = [[1, "На час"], [4, "На 4 часа"], [toMorning, `До утра (${morning.toLocaleTimeString("ru-RU", { hour: "2-digit", minute: "2-digit" })})`], [24, "На сутки"], [0, "Пока не включу"]];
  const d = modal("Пауза автопилота", `<p class="muted">Новые копии не делаются, открытые ставки сопровождаются. По сроку автопилот включится сам.</p>
    <div class="set-list pause-list">${choices.map(([h, l], i) => `<button type="button" data-h="${h}">${icon(i === 4 ? "pause" : "clock", 15)} <span>${l}</span>${icon("right", 13)}</button>`).join("")}</div>`);
  d.addEventListener("click", async (e) => {
    const b = e.target.closest("[data-h]");
    if (!b) return;
    const hours = Number(b.dataset.h);
    d.querySelectorAll("[data-h]").forEach((x) => { x.disabled = true; });
    try {
      const r = await api("/api/autopilot/enable", hours > 0 ? { on: false, hours } : { on: false });
      d.close();
      toast(r.resume_at ? `Пауза до ${new Date(r.resume_at * 1000).toLocaleString("ru-RU", { weekday: "short", hour: "2-digit", minute: "2-digit" })}` : "Автопилот на паузе, пока вы его не включите");
      refreshPage(main);
    } catch (err) {
      toast(err.message, "bad");
      d.querySelectorAll("[data-h]").forEach((x) => { x.disabled = false; });
    }
  });
}

// 1.44 (П4): the back of a player's card — the autopilot's decisions about this player, newest first, read once when turned
document.addEventListener("flip-open", async (e) => {
  const back = e.detail?.back, wallet = back?.dataset.path, box = back?.querySelector(".pl-path");
  if (!wallet || !box) return;
  try {
    const rows = (await api("/api/autopilot/log")).filter((r) => r.wallet === wallet).slice(0, 6);
    box.innerHTML = rows.length ? rows.map((r) => `<div class="pp-row"><time>${dateTime(r.at)}</time><span>${esc(r.text)}</span></div>`).join("")
      : '<p class="muted small">Решений по игроку пока нет.</p>';
  } catch (err) { box.innerHTML = `<p class="muted small">${esc(err.message)}</p>`; }
});
