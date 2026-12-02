// Bets, activity, the log and the history check of the autopilot page.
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
import { p100, playerName, sp100, tone } from "./autopilot-common.js";

// ------------------------------------------------------------------ bets, activity, log
export async function betsTab(host, d, main, update = false) {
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

export async function activityTab(host, d, main, update = false) {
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
export async function historyTab(host, d) {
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
