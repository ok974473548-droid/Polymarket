// First run, enabling, a player's details and actions, undo, money in and out.
// 1.41 (wave 4, П21): a part of pages/autopilot.js.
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
import { analysisWindows, resetRisk } from "./autopilot.js";
import { GATE_ROLES, autopilotSnapshots, copyPnl, copyValuationNote, knownCopyPnl, lifetimeCopies, p100, refreshPage, sp100, tone } from "./autopilot-common.js";
import { catTable } from "./autopilot-settings-dialog.js";
import { scoreRing } from "./autopilot-team.js";

// ------------------------------------------------------------------ first run
export function intro(main, d) {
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

// ------------------------------------------------------------------ player detail and actions
const ACTIONS = {
  pin: ["Закрепить игрока?", "Автопилот не будет автоматически менять этого игрока. Ограничения риска продолжат действовать и смогут уменьшить или остановить новые покупки.", "Закрепить", false],
  replace: ["Заменить игрока?", "Новые ставки игрока перестанут копироваться, открытые копии закроются вместе с его продажами. Место займёт лучший со скамейки.", "Заменить", true],
  ban: ["Исключить навсегда?", "Автопилот больше не будет выбирать этого игрока. Если он в составе, его новые ставки перестанут копироваться.", "Исключить", true],
  promote: ["Перевести в состав сейчас?", "Игрок войдёт в состав без завершённого испытания. Его новые покупки будут ограничены общим бюджетом испытания и правилами риска.", "Перевести", false],
  remove: ["Убрать со скамейки?", "Игрок вернётся в общий список кандидатов.", "Убрать", false],
  restore: ["Вернуть игрока в состав?", "Если в составе есть свободное место, копирование начнётся сразу, без испытания. Если мест нет — игрок встанет на скамейку. Лимиты денег и защита прибыли действуют как обычно.", "Вернуть", false],
};

export async function onPlayerAction(e, main = $("#main")) {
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

export async function playerDialog(wallet, main = $("#main")) {
  const dl = modal("Оценка игрока", '<div class="sk-block tall"></div>', { wide: true, tall: true });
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
    ${f.bets_total ? `<p class="muted small">Тип: на краткосрочных крипторынках ${p100(f.short_share)} ставок, рынков с позициями на обе стороны ${p100(f.both_sides)}, входов дороже $0,95 — ${p100(f.sniper_share)}, сделок в день ${num(f.trades_day, 1)}, продаж ${p100(f.sell_share)}${f.maker_share != null ? `, заявками в стакане ${p100(f.maker_share)}` : ""}.</p>` : ""}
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


// 1.35: what turning the autopilot off or on changed, with 5 seconds to take it back (UI Lab 5, C6)
export function undoNote(main, on) {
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
export function moneySheet(main, snapshot, start = "in") {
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
