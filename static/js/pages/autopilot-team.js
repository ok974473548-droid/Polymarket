// Player cards, roster, bench and candidates of the autopilot page.
// 1.41 (wave 4, П21): a part of pages/autopilot.js.
import { holdConfirm, swipeRows, toolbar } from "../ui-nav.js";
import { $, $$, delaySummary, ago, api, avatar, cents, confirmBox, dateTime, emptyBox, errorBox, esc, go, hint, icon, loadSession, modal, nameOf, num, route,
  short, signedUsd, state, toast, usd, withQuery, yesNo, pageScope, render, replaceQuery, guardSubmit } from "../core.js";
import { activityTable, betsTable, bindRows, loadExit } from "../trades.js";
import { header, needLogin } from "../layout.js";
import { patchHTML, setText } from "../dom-update.js";
import { copyAvailability, trialBudgetExhausted } from "../autopilot-display.js";
import { attentionRows, betSheet, bridge, showCurveFlag, delayHistogram, drawdownScale, drawResultCurve, journal, LOG_FILTERS, nearMiss,
  openBets, overviewTop, pathStrip, PERIODS, reasonGroup, reasonsBar, resultDays, riskNeedsBanner, rulesSentence, signalStats, whoBrought } from "./autopilot-ui.js";
import { INTEGER_SETTINGS, PRIMARY_SETTINGS, SETTING_GUIDES, SETTING_RANGES, maxPriceForPayout, normalizeSearch, readSettingValue, settingApplies, settingChanges, settingPreview, validateSettingDraft } from "../autopilot-settings-model.js";
import { analysisNote } from "./autopilot.js";
import { autopilotSnapshots, candidateRequests, copyPnl, copyValuationNote, days, knownCopyPnl, lifetimeCopies, p100, playerName, sp100, tone } from "./autopilot-common.js";

// ------------------------------------------------------------------ player cards
export function scoreRing(score) {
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
  return `<article class="card pl-card pl-row flip-card ${c.warnings?.length ? "warn" : ""}" data-key="${c.wallet}"><div class="flip-in"><div class="flip-face">
    <div class="pl-head">${avatar(c.wallet, c.image, c.name, 36)}<div class="pl-id"><a href="/traders/${c.wallet}"><b>${c.pinned ? icon("pin", 12) + " " : ""}${esc(playerName(c))}</b></a>
      <small>${esc(c.kind_label || "")} · в&nbsp;составе&nbsp;${days(c.active_since)}&nbsp;дн.</small>
      <div class="pl-badges"><span class="badge ${statusClass}">${status}</span>${risk?.trial ? '<span class="badge badge-gray">Испытание</span>' : ""}</div></div>
      <button type="button" class="flip-btn pl-flip" data-flip aria-label="Путь игрока: когда пришёл и что с ним решал автопилот">${icon("swap", 13)}</button>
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
    <button class="btn btn-sm pl-why" data-detail="${c.wallet}">${icon("info", 14)} Почему выбран</button></div>
    <div class="flip-back" inert aria-hidden="true" data-path="${c.wallet}"><div class="pp-head"><b>Путь: ${esc(playerName(c))}</b><button type="button" class="flip-btn" data-flip aria-label="Назад к карточке игрока">${icon("swap", 13)}</button></div>
      <div class="pl-path"><div class="sk-line"></div><div class="sk-line"></div></div></div></div></article>`;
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

export function rosterTab(host, d, main, update = false) {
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
  // 1.44 (С4): on a phone a player's card swipes — right: pin or unpin, left: open the details under it
  swipeRows(host, ".pl-grid > .pl-card.pl-row[data-key]", (card) => { const m = card.querySelector("details.pl-more"); if (m) m.open = !m.open; },
    { part: ":scope > *", label: "Подробнее", right: { label: "Закрепление", onCommit: (card) => card.querySelector('[data-act="pin"], [data-act="unpin"]')?.click() } });
}

export function benchTab(host, d, main, update = false) {
  const $ = (selector, root = host) => root.querySelector(selector);
  const s = d.settings, bench = d.players.bench, banned = d.players.banned;
  patchHTML(host, `<p class="note-line">${icon("info", 14)} На скамейке игроки ${s.probation_days} дней проверяются без денег: их новые ставки оцениваются как копии. Прошедшие испытание занимают места выбывших.</p>
    ${bench.length ? `<div class="pl-grid">${bench.map((c) => benchCard(c, s)).join("")}</div>` : emptyBox("Скамейка пуста", d.scout.profiled < 20 ? "Фоновый поиск ещё проверяет кандидатов." : "Сейчас нет свободных кандидатов, прошедших отбор. Ослабьте пороги в настройках или добавьте игрока вручную во вкладке «Кандидаты».")}
    ${banned.length ? `<h2 class="sub-h">Исключённые вручную</h2><div class="list-cards">${banned.map((c) => `<div class="row-card">${avatar(c.wallet, c.image, c.name, 32)}<span><b>${esc(playerName(c))}</b><small>${short(c.wallet)}</small></span>
      <span class="row-card-acts"><button class="btn btn-sm btn-primary" data-act="restore" data-w="${c.wallet}">${icon("arrow", 13)} В состав</button>
      <button class="btn btn-sm" data-act="unban" data-w="${c.wallet}" data-tip="Автопилот снова сможет выбрать игрока сам">Снять запрет</button></span></div>`).join("")}</div>` : ""}`, { preserve: update ? [] : [] });
  // 1.44 (С4): a bench card — right: into the roster now, left: the player's details
  swipeRows(host, ".pl-grid > .pl-card.bench[data-key]", (card) => card.querySelector("[data-detail]")?.click(),
    { part: ":scope > *", label: "Подробнее", right: { label: "В состав", onCommit: (card) => card.querySelector('[data-act="promote"]')?.click() } });
}

// ------------------------------------------------------------------ candidates
const CAND_SORTS = { score: (r) => r.score, wr: (r) => r.wr ?? -1, lb: (r) => r.lb ?? -1, roi: (r) => r.roi ?? -9, n: (r) => r.n, events: (r) => r.analysis?.events || 0, new: (r) => r.new_14d,
  slip: (r) => -(r.slip ?? 9), excess: (r) => r.skill_excess ?? -9, skill: (r) => r.skill_edge ?? -9 };

export async function candidatesTab(host, d, main, update = false) {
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
