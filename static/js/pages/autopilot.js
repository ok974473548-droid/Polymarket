// Autopilot: auto-selected roster copied from one budget, bench with probation, automatic replacement.
import { $, $$, delaySummary, ago, api, avatar, cents, confirmBox, dateTime, emptyBox, errorBox, esc, go, icon, loadSession, modal, num, route,
  short, signedUsd, state, toast, usd, withQuery, yesNo, pageScope, render } from "../core.js";
import { activityTable, betsTable, bindRows, loadExit } from "../trades.js";
import { header, needLogin } from "../layout.js";
import { patchHTML, setText } from "../dom-update.js";
import { PRIMARY_SETTINGS, SETTING_GUIDES, SETTING_RANGES, maxPriceForPayout, normalizeSearch, readSettingValue, settingChanges, settingPreview, validateSettingDraft } from "../autopilot-settings-model.js";

const TABS = [["overview", "Обзор", "pilot"], ["team", "Команда", "users"], ["candidates", "Кандидаты", "search"],
  ["trades", "Сделки", "trend"], ["analytics", "Аналитика", "chart"], ["settings", "Настройки", "sliders"]];
const LEGACY_TABS = { roster: "team", bench: "team", bets: "trades", activity: "trades", log: "overview", history: "analytics" };
const refreshPage = (main) => { if (pageScope(main).active()) render(); };

const p100 = (v, d = 0) => (v == null || !isFinite(v) ? "—" : (v * 100).toFixed(d).replace(".", ",") + "%");
const sp100 = (v, d = 1) => (v == null || !isFinite(v) ? "—" : (v > 0 ? "+" : "") + (v * 100).toFixed(d).replace(".", ",") + "%");
const days = (ts) => (ts ? Math.max(0, Math.floor((Date.now() / 1000 - ts) / 86400)) : 0);
const playerName = (p) => p.name || short(p.wallet);
const tone = (v, good, bad) => (v == null ? "" : v >= good ? "up" : v < bad ? "down" : "");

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
  const s = d.settings, a = d.account, st = d.stats;
  main.innerHTML = `<section class="ap-command">
      <div class="ap-orbit" aria-hidden="true"><span>${icon("pilot", 24)}</span></div>
      <div class="ap-command-copy"><div class="ap-eyebrow"><i class="${d.enabled ? "on" : ""}"></i>${d.enabled ? "Система работает" : "Система на паузе"} · обновлено сейчас</div>
        <h1>Автопилот</h1><p>Команда виртуальных трейдеров, которую Nebula отбирает, проверяет и обновляет автоматически.</p></div>
      <div class="ap-controls"><label class="toggle ap-switch"><input type="checkbox" id="ap-on" ${d.enabled ? "checked" : ""}><span></span><b>${d.enabled ? "Работает" : "Выключен"}</b></label>
        <button class="btn" id="ap-settings">${icon("sliders", 15)} Настроить</button></div></section>
    <nav class="tabs ap-tabs">${TABS.map(([k, l, ic]) => `<a href="${withQuery({ tab: k === "overview" ? null : k, view: null, status: null })}" class="${tab === k ? "cur" : ""}" data-keep-scroll>${icon(ic, 15)} ${l}${
      k === "team" ? ` <span class="count">${d.players.active.length + d.players.bench.length}</span>` : ""}</a>`).join("")}</nav>
    <div id="ap-tab"></div>`;
  $("#ap-on").onchange = async (e) => {
    try {
      await api("/api/autopilot/enable", { on: e.target.checked });
      toast(e.target.checked ? "Автопилот включён" : "Автопилот выключен: новые копии не делаются");
      refreshPage(main);
    } catch (err) {
      toast(err.message, "bad");
    }
  };
  $("#ap-settings").onclick = () => settingsDialog(d, () => refreshPage(main));
  const host = $("#ap-tab");
  const drawTab = async (update = false) => {
    const renderer = { overview: overviewTab, team: teamTab, candidates: candidatesTab, trades: tradesTab, analytics: analyticsTab, settings: settingsTab }[tab];
    await renderer(host, d, main, update);
  };
  host.onclick = (e) => onPlayerAction(e, main);
  await drawTab();
  if (!scope.active()) return;
  scope.refresh(async () => {
    const next = await api("/api/autopilot", undefined, { signal: scope.signal });
    if (!scope.active() || !next.account) return;
    d = next;
    const on = $("#ap-on");
    if (on) on.checked = d.enabled;
    setText(main, ".ap-switch b", d.enabled ? "Работает" : "Выключен");
    patchHTML($(".ap-eyebrow"), `<i class="${d.enabled ? "on" : ""}"></i>${d.enabled ? "Система работает" : "Система на паузе"} · обновлено сейчас`);
    setText(main, ".ap-tabs .count", d.players.active.length + d.players.bench.length);
    await drawTab(true);
  });
}

// ------------------------------------------------------------------ command centre
function moneyBar(a) {
  const total = Math.max(a.total || 0, 1);
  const used = Math.max(0, Math.min(100, ((a.positions || 0) / total) * 100));
  return `<div class="ap-moneybar" title="${usd(a.positions)} в позициях"><i style="width:${used}%"></i></div>
    <div class="ap-money-legend"><span><i class="free"></i>Свободно ${usd(a.cash)}</span><span><i class="used"></i>В позициях ${usd(a.positions)}</span>${a.reserved ? `<span><i class="reserved"></i>Резерв заявок ${usd(a.reserved)}</span>` : ""}</div>`;
}

function teamPreview(c) {
  const cp = c.copies || {};
  return `<article class="ap-person" data-key="${c.wallet}"><a href="/traders/${c.wallet}">${avatar(c.wallet, c.image, c.name, 34)}<span><b>${esc(playerName(c))}</b>
    <small>${c.frozen ? "Только продажи" : "Копируется"} · балл ${Math.round(c.score || 0)}</small></span></a>
    <strong class="${(cp.pnl || 0) >= 0 ? "up" : "down"}">${signedUsd(cp.pnl || 0)}</strong></article>`;
}

async function overviewTab(host, d, main, update = false) {
  const $ = (selector, root = host) => root.querySelector(selector);
  const s = d.settings, a = d.account, st = d.stats;
  const copySize = d.share * s.copy_pct / 100;
  patchHTML(host, `<div class="ap-overview">
    <section class="card ap-wallet">
      <div class="ap-card-label">${icon("wallet", 15)} Капитал автопилота · виртуальный</div>
      <div class="ap-wallet-total"><b>${usd(a.total)}</b><span class="${a.profit >= 0 ? "up" : "down"}">${signedUsd(a.profit)} за всё время</span></div>
      ${moneyBar(a)}
      <div class="ap-wallet-actions"><button class="btn btn-sm" id="ap-transfer">${icon("arrow", 14)} Перевести</button>
        <button class="btn btn-sm" data-deposit data-account="${a.id}">${icon("plus", 14)} Пополнить</button>
        <button class="btn btn-sm" data-withdraw data-account="${a.id}">${icon("bank", 14)} Вывести</button></div>
    </section>
    <section class="ap-metrics">
      <article class="card ap-metric"><span>Результат копий</span><b class="${a.profit >= 0 ? "up" : "down"}">${signedUsd(a.profit)}</b><small>${st.closed ? `${st.wins} из ${st.closed} решённых выиграны` : "Ждём первые результаты"}</small></article>
      <article class="card ap-metric"><span>Вложено в копии</span><b>${usd(a.invested)}</b><small>Себестоимость открытых позиций</small></article>
      <article class="card ap-metric"><span>Стоимость открытых копий</span><b>${usd(a.positions)}</b><small>${num(st.open)} копий · ${st.waiting ? `${num(st.waiting)} ждут цену` : "цены получены"}</small></article>
      <article class="card ap-metric"><span>Открытый результат</span><b class="${a.unrealized >= 0 ? "up" : "down"}">${signedUsd(a.unrealized)}</b><small>Не зафиксирован · новая копия ${usd(copySize)}</small></article>
    </section>
    <section class="card ap-team-glance"><div class="ap-section-head"><div><span class="ap-card-label">${icon("users", 15)} Команда</span>
      <h2>${d.players.active.length} из ${s.active_count} мест занято</h2></div><a class="btn btn-sm" href="${withQuery({ tab: "team" })}">Открыть команду ${icon("right", 13)}</a></div>
      <div class="ap-people">${d.players.active.length ? d.players.active.slice(0, 5).map(teamPreview).join("") :
        `<div class="ap-empty-inline">${icon("search", 18)} Nebula проверяет кандидатов для первого состава</div>`}</div></section>
    <section class="card ap-pulse"><div class="ap-card-label">${icon("sparkle", 15)} Пульс системы</div>
      <div class="ap-pulse-list"><div><span>Проверено профилей</span><b>${num(d.scout.profiled)} / ${num(d.scout.total)}</b></div>
        <div><span>На испытании</span><b>${num(d.players.bench.length)}</b></div><div><span>Замен за сутки</span><b>${d.swaps_today} / ${s.max_swaps_per_day}</b></div>
        <div><span>Последний пересмотр</span><b>${d.reviewed ? ago(d.reviewed) : "скоро"}</b></div></div>
      <button class="btn btn-sm btn-block" id="ap-review">${icon("sparkle", 14)} Пересмотреть состав сейчас</button></section>
    <section class="card ap-timeline"><div class="ap-section-head"><div><span class="ap-card-label">${icon("clock", 15)} Последние решения</span><h2>Что делает автопилот</h2></div></div>
      <div id="ap-timeline"><div class="sk-line"></div><div class="sk-line"></div><div class="sk-line"></div></div></section>
    <section class="card ap-risk"><div class="ap-card-label">${icon("shield", 15)} Рамки стратегии</div>
      <div class="ap-risk-grid"><div><span>Лимит события</span><b>${num(s.event_cap_pct)}%</b><small>${usd((a.total * s.event_cap_pct) / 100)}</small></div>
        <div><span>Игроков</span><b>${s.active_count}</b><small>доля ${usd(d.share)}</small></div>
        <div><span>Цена входа</span><b>${s.copy_mode === "limit" ? "Лимитная" : "Рыночная"}</b><small>${s.copy_mode === "limit" ? `ожидание ${s.limit_wait_min} мин` : `допуск ${cents(s.copy_slip)}`}</small></div></div></section>
    </div>`, { preserve: update ? ["#ap-timeline"] : [] });
  $("#ap-transfer").onclick = () => transferDialog(a, () => refreshPage(main));
  $("#ap-review").onclick = async () => {
    await api("/api/autopilot/review", {});
    toast("Пересмотр запущен. Решения появятся в ленте");
  };
  try {
    const rows = await api("/api/autopilot/log");
    patchHTML($("#ap-timeline"), rows.length ? rows.slice(0, 6).map((r) => `<div class="ap-timeline-row" data-key="${r.id ?? r.at + ":" + r.kind}"><span class="log-ic">${icon(LOG_ICONS[r.kind] || "info", 14)}</span>
      <div><p>${esc(r.text)}</p><small>${dateTime(r.at)}</small></div>${r.wallet ? `<button class="link-btn" data-detail="${r.wallet}">Подробнее</button>` : ""}</div>`).join("")
      : '<div class="ap-empty-inline">Решений пока нет — система собирает данные.</div>');
  } catch (e) {
    if (update || !pageScope(host).active()) throw e;
    patchHTML($("#ap-timeline"), `<p class="muted">${esc(e.message)}</p>`);
  }
}

function teamTab(host, d, main, update = false) {
  const $ = (selector, root = host) => root.querySelector(selector);
  const old = route().q.get("tab");
  const view = route().q.get("view") === "bench" || old === "bench" ? "bench" : "roster";
  patchHTML(host, `<div class="ap-subnav"><div><h2>Команда</h2><p>Состав работает с виртуальным капиталом, скамейка проходит испытание без денег.</p></div>
    <div class="seg"><a href="${withQuery({ tab: "team", view: null })}" class="${view === "roster" ? "cur" : ""}">Состав <span class="count">${d.players.active.length}/${d.settings.active_count}</span></a>
      <a href="${withQuery({ tab: "team", view: "bench" })}" class="${view === "bench" ? "cur" : ""}">Скамейка <span class="count">${d.players.bench.length}/${d.settings.bench_size}</span></a></div></div>
    <div id="ap-team-view"></div>`, { preserve: update ? ["#ap-team-view"] : [] });
  return (view === "bench" ? benchTab : rosterTab)($("#ap-team-view"), d, main, update);
}

function tradesTab(host, d, main, update = false) {
  const $ = (selector, root = host) => root.querySelector(selector);
  const old = route().q.get("tab");
  const view = route().q.get("view") === "positions" || old === "bets" ? "positions" : "signals";
  patchHTML(host, `<div class="ap-subnav"><div><h2>Сделки</h2><p>Сигналы игроков, решения автопилота и состояние виртуальных позиций.</p></div>
    <div class="seg"><a href="${withQuery({ tab: "trades", view: null, status: null })}" class="${view === "signals" ? "cur" : ""}">Сигналы</a>
      <a href="${withQuery({ tab: "trades", view: "positions", status: null })}" class="${view === "positions" ? "cur" : ""}">Позиции</a></div></div>
    <div id="ap-trades-view"></div>`, { preserve: update ? ["#ap-trades-view"] : [] });
  return (view === "positions" ? betsTab : activityTab)($("#ap-trades-view"), d, main, update);
}

function analyticsTab(host, d, main, update = false) {
  const $ = (selector, root = host) => root.querySelector(selector);
  const st = d.stats;
  patchHTML(host, `<div class="ap-subnav"><div><h2>Аналитика</h2><p>Результаты виртуальных копий и отдельная историческая проверка правил.</p></div></div>
    <div class="ap-analytics-strip"><article class="card"><span>Доля выигрышей</span><b>${p100(st.wr)}</b><small>${st.closed || 0} решённых копий</small></article>
      <article class="card"><span>Историческая медиана доходности</span><b class="${tone(st.expected_roi, 0.0001, 0)}">${sp100(st.expected_roi)}</b><small>по прошлым сделкам игроков · не прогноз</small></article>
      <article class="card"><span>Открыто сейчас</span><b>${num(st.open)}</b><small>${num(st.waiting || 0)} ждут цену</small></article></div>
    <div id="ap-analytics-body"></div>`, { preserve: update ? ["#ap-analytics-body"] : [] });
  if (!update) return historyTab($("#ap-analytics-body"), d);
}

function settingsTab(host, d, main, update = false) {
  const $ = (selector, root = host) => root.querySelector(selector);
  const s = d.settings, a = d.account;
  const item = (ic, title, value, note) => `<article class="card ap-setting-card"><span class="ap-setting-ic">${icon(ic, 18)}</span><div><small>${title}</small><b>${value}</b><p>${note}</p></div></article>`;
  patchHTML(host, `<div class="ap-subnav"><div><h2>Настройки стратегии</h2><p>Правила отбора, исполнения и замены игроков собраны в одном месте.</p></div>
      <button class="btn btn-primary" id="ap-settings-page">${icon("sliders", 15)} Изменить настройки</button></div>
    <div class="ap-settings-overview">
      ${item("wallet", "Капитал", `${s.active_count} игроков · копия ${num(s.copy_pct)}%`, `До ${usd((a.total * s.event_cap_pct) / 100)} на одно событие`)}
      ${item("trophy", "Отбор", s.selection === "skill" ? "Умение против цены" : "Доля выигрышей", `${s.min_recent} новых ставок за 14 дней, проскальзывание до ${cents(s.max_slip)}`)}
      ${item("trend", "Исполнение", s.copy_mode === "limit" ? "По цене игрока" : "Сразу по рынку", s.copy_mode === "limit" ? `Лимитная заявка ждёт ${s.limit_wait_min} минут` : `Допуск ${cents(s.copy_slip)} и ${num(s.copy_slip_pct)}%`)}
      ${item("users", "Испытание", `${s.probation_days} дней`, `Нужно ${s.probation_min_bets} новых ставок, мест на скамейке — ${s.bench_size}`)}
      ${item("swap", "Замены", `До ${s.max_swaps_per_day} в сутки`, `После ${s.loss_streak} проигрышей подряд или ${s.inactive_days} дней без ставок`)}
      ${item("shield", "Категории", { off: "Не учитываются", soft: "Мягкий режим", strict: "Строгий режим" }[s.cat_mode], `Оценка от ${s.cat_min_events} событий категории`)}</div>
    <section class="card ap-settings-note">${icon("info", 18)}<div><b>Текущая конфигурация</b><p>Одна копия — ${usd((d.share * s.copy_pct) / 100)}. При выигрыше ставка должна вернуть не меньше ×${num(s.min_payout)}. Все сделки виртуальные.</p></div></section>`, { preserve: update ? [] : [] });
  $("#ap-settings-page").onclick = () => settingsDialog(d, () => refreshPage(main || document.querySelector("#main")));
}

// ------------------------------------------------------------------ first run
function intro(main, d) {
  const $ = (selector, root = main) => root.querySelector(selector);
  main.innerHTML = `<div class="ap-intro"><span class="gate-ic big">${icon("pilot", 28)}</span>
    <h1>Автопилот копирования</h1>
    <p>Система сама находит трейдеров Polymarket, чьи ставки выгодно повторять, держит из них состав и меняет тех, кто начал проигрывать. Цель — копировать тех, кто выигрывает чаще, чем обещает цена, и только ставки, где выигрыш хотя бы в полтора раза больше вложенного.</p>
    <ol class="ap-steps">
      <li><b>Отбор по истории</b><span>Для каждого кандидата считается, выигрывали бы ваши копии его ставок чаще, чем обещала цена, с задержкой и комиссией, и не удача ли это. Учитываются и проигрыши, которые Polymarket оставляет «открытыми».</span></li>
      <li><b>Испытание на скамейке</b><span>Новые игроки две недели проверяются без денег на своих свежих ставках.</span></li>
      <li><b>Состав и замены</b><span>${d.defaults.active_count} игроков делят общий бюджет. Серия проигрышей, падение доли выигрышей или убыток — и место занимает лучший со скамейки.</span></li></ol>
    <button class="btn btn-primary btn-lg" id="ap-start">${icon("bolt", 16)} Включить автопилот</button>
    <p class="muted small">Деньги виртуальные. Поиск проверяет тысячи кошельков из рейтингов Polymarket. Игроков с доказанным умением немного, поэтому состав заполняется постепенно: первые — через полчаса-час, полностью — за несколько часов.</p></div>`;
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

function transferDialog(a, done) {
  const cash = state.account?.cash || 0;
  const dl = modal("Перевод в автопилот", `<form class="form" id="tr-form"><p class="muted">Свободно на основном счёте: <b>${usd(cash)}</b></p>
    <label>Сумма, $<input name="amount" type="number" min="0.01" step="0.01" required></label>
    <div class="chips">${[25, 50, 100].map((v) => `<button type="button" class="chip" data-p="${v}">${v === 100 ? "Всё" : v + "%"}</button>`).join("")}</div>
    <p class="form-error" hidden></p><button class="btn btn-primary btn-block">Перевести</button></form>`);
  const f = $("#tr-form", dl);
  f.addEventListener("click", (e) => {
    const c = e.target.closest("[data-p]");
    if (c) f.amount.value = Math.floor(cash * Number(c.dataset.p)) / 100;
  });
  f.onsubmit = async (e) => {
    e.preventDefault();
    try {
      await api("/api/account/transfer", { id: a.id, amount: Number(f.amount.value) });
      dl.close();
      await loadSession();
      header();
      toast("Бюджет автопилота пополнен");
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
  ["Состав и деньги", [
    ["active_count", "Игроков в составе", "", 1], ["bench_size", "Мест на скамейке", "", 1],
    ["copy_pct", "Копия ставки, % доли игрока", "%", 1], ["event_cap_pct", "Лимит на одно событие, % бюджета", "%", 1]]],
  ["Отбор игроков", [
    ["selection", "Как отбирать", "select"],
    ["min_skill_edge", "Доходность сверх цены, от", "%", 0.5, "skill"],
    ["min_wr", "Доля выигрышей копий, от", "%", 1, "winrate"], ["min_lb", "Надёжная граница (Уилсон), от", "%", 1, "winrate"],
    ["min_bets", "Решённых ставок за 180 дней, от", "", 1, "winrate"], ["min_roi", "Доходность на ставку, от", "%", 0.5, "winrate"],
    ["min_edge", "Преимущество над ценой, от", "$", 0.005, "winrate"], ["max_top_share", "Доля прибыли от лучшей ставки, до", "%", 1],
    ["min_recent", "Новых ставок за 14 дней, от", "", 1], ["max_slip", "Проскальзывание, до", "$", 0.005],
    ["cat_mode", "Категории", "select"], ["cat_min_events", "Событий в категории для оценки, от", "", 1]]],
  ["Что копировать и как", [
    ["copy_mode", "Как покупать копию", "select"],
    ["limit_wait_min", "Ждать цену игрока, минут", "", 1, "limit"],
    ["copy_slip_pct", "Копия дороже игрока, % цены, не больше", "%", 0.5, "market"],
    ["copy_slip", "Копия дороже игрока, $, не больше", "$", 0.005, "market"],
    ["min_payout", "Выигрыш при успехе, не меньше", "x", 0.1], ["price_min", "Цена ставки, от", "$", 0.01],
    ["min_leader_trade", "Сделка игрока, от", "$", 1], ["max_days_to_end", "До разрешения рынка, дней (0 — без лимита)", "", 1]]],
  ["Испытание на скамейке", [
    ["probation_days", "Срок испытания, дней", "", 1], ["probation_min_bets", "Новых ставок за испытание, от", "", 1],
    ["allow_early", "Брать досрочно, если готовых нет", "bool"], ["early_days", "Досрочно — после дней на скамейке", "", 1],
    ["bootstrap", "Первый набор состава без испытания", "bool"]]],
  ["Замена отстающих", [
    ["loss_streak", "Проигрышей подряд", "", 1], ["recent_min_wr", "Доля выигрышей последних 20 копий, ниже", "%", 1],
    ["max_drawdown_pct", "Убыток копий игрока, % его доли", "%", 1], ["inactive_days", "Нет новых ставок, дней", "", 1],
    ["rotation", "Ротация на более сильных со скамейки", "bool"], ["rotation_margin", "Ротация, если сильнее на баллов", "", 1],
    ["min_tenure_days", "Ротация не раньше, дней в составе", "", 1], ["max_swaps_per_day", "Замен в сутки, не больше", "", 1],
    ["cooldown_days", "Выбывший может вернуться через, дней", "", 1]]],
];
const GROUP_META = [
  ["wallet", "Состав", "Капитал и размер копии"],
  ["trophy", "Отбор", "Кого считать сильным"],
  ["trend", "Исполнение", "Какие ставки копировать"],
  ["clock", "Испытание", "Проверка без денег"],
  ["swap", "Замены", "Когда обновлять состав"],
];

// choices: value, label, what it means
const CHOICES = {
  cat_mode: [["off", "Без учёта категорий", "Игрок оценивается в целом, копируются его ставки во всех категориях."],
    ["soft", "Мягко: кроме слабых категорий", "Не копируются ставки в категориях, где копии игрока проигрывают цене. В категориях, где данных мало, — только если умение игрока доказано в целом. В состав попадают и узкие специалисты: сильные хотя бы в одной категории."],
    ["strict", "Строго: только сильные категории", "Копируются только ставки в категориях, где умение игрока доказано (10+ событий, проверка на удачу по всем парам «игрок × категория»). Копий меньше."]],
  selection: [["skill", "Умение против цены (рекомендуется)", "Игрок выигрывает чаще, чем обещала цена его ставок, и это не удача: проверено поправкой на сотни сравнений. Покупатель дорогих исходов с 90% выигрышей сюда не проходит — у него выигрывает цена, а не умение."],
    ["winrate", "Доля выигрышей копий (как до 1.10)", "Отбор по доле выигрышных копий и надёжной границе. Выбирает в основном покупателей дорогих исходов."]],
  copy_mode: [["limit", "Лимитная по цене игрока (рекомендуется)", "Заявка по цене игрока ждёт несколько минут: сразу после его покупки дешёвые предложения выкуплены, но часто возвращаются. Что не исполнилось — снимается. По истории 1 512 кошельков: +6,3% на копию против +1,5% у покупки сразу, исполняется около 40% копий."],
    ["market", "Сразу по рынку", "Покупка сразу, но не дороже допуска: в долларах и в процентах цены игрока (срабатывает меньший)."]],
};

// Approximate break-even price for the selected minimum payout (including estimated fees).
const payoutPrice = maxPriceForPayout;
const MONEY_HINTS = {
  copy_pct: (v, d) => `Сейчас одна копия — ${usd((d.share * v) / 100)} (доля игрока ${usd(d.share)})`,
  event_cap_pct: (v, d) => `Не больше ${usd(((d.account?.total || 0) * v) / 100)} на одно событие`,
  min_payout: (v) => v > 1 ? `Копия $10 при выигрыше вернёт не меньше ${usd(10 * v)}: копируются покупки до ${cents(payoutPrice(v))} за акцию (с комиссией)` : "",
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
  const saved = d.settings;
  const groupDescription = [
    'Сколько игроков может торговать и какая часть капитала приходится на новые копии.',
    'Как выбирать игроков: оценка по истории, активность и специализация.',
    'Какие сигналы разрешено повторять и как ограничивать цену входа.',
    'Когда кандидат готов перейти из наблюдения в действующий состав.',
    'При каких условиях игрок уходит из состава и кто может его заменить.',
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
    } else if (unit === 'select') {
      input = `<select name="${key}" class="apf-select">${CHOICES[key].map(([value, name]) => `<option value="${esc(value)}" ${saved[key] === value ? 'selected' : ''}>${esc(name)}</option>`).join('')}</select>`;
    } else {
      const minMax = limits ? ` min="${limits[0]}" max="${limits[1]}"` : '';
      const unitBefore = unit === '$' ? '<span aria-hidden="true">$</span>' : unit === 'x' ? '<span aria-hidden="true">×</span>' : '';
      const unitAfter = unit === '%' ? '<span aria-hidden="true">%</span>' : '';
      input = `<span class="apf-number">${unitBefore}<input type="number" name="${key}" step="any"${minMax} inputmode="decimal" value="${esc(saved[key])}" required>${unitAfter}</span>`;
    }
    const note = limits ? `<span class="apf-range">Допустимо: ${num(limits[0], 3)}–${num(limits[1], 3)}${unit === '%' ? '%' : unit === '$' ? ' $' : unit === 'x' ? '×' : ''}</span>` : '';
    return `<label class="apf-field" ${attrs}>
      <span class="apf-title"><span>${esc(label)}</span><em data-dirty-dot="${key}" hidden>Изменено</em></span>
      ${input}
      <span class="apf-description">${esc(help)}</span>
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
        <div><small>Предел на событие</small><strong id="set-impact-cap">—</strong><span>От капитала автопилота</span></div></div>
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
      <button type="button" class="btn apf-cancel" id="set-cancel">Отмена</button>
      <button type="submit" class="btn btn-primary apf-save" id="set-save" disabled>${icon('check', 15)} Сохранить</button>
    </footer>
  </form>`, { wide: true });
  dl.classList.add('ap-settings-modal', 'ap-settings-modal-v2');
  const form = $('#set-form', dl);
  const controls = GROUPS.flatMap(([, items]) => items);
  const current = { group: 0, mode: 'primary', search: '', saving: false, confirming: false, count: 0 };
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
      const relevant = !dep || (
        dep === 'skill' && draft.selection === 'skill' ||
        dep === 'winrate' && draft.selection === 'winrate' ||
        dep === 'limit' && draft.copy_mode === 'limit' ||
        dep === 'market' && draft.copy_mode === 'market' ||
        dep === 'early' && draft.allow_early ||
        dep === 'rotation' && draft.rotation ||
        dep === 'category' && draft.cat_mode !== 'off'
      );
      const show = relevant && (current.mode === 'all' || el.dataset.primary === '1' || !!search) && (!search || el.dataset.search.includes(search));
      el.hidden = !show;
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
    $('#set-dirty', form).textContent = current.count ? `Изменено параметров: ${current.count}` : 'Изменений нет';
    $('#set-dirty-header', form).textContent = current.count ? `${current.count} не сохранено` : 'Все изменения сохранены';
    $('#set-dirty-header', form).classList.toggle('apf-has-changes', current.count > 0);
    form.querySelectorAll('input, select, button').forEach((control) => { control.disabled = current.saving; });
    const save = $('#set-save', form);
    save.disabled = !current.count || current.saving;
    save.innerHTML = current.saving ? `${icon('clock', 15)} Сохранение…` : `${icon('check', 15)} Сохранить${current.count ? ` · ${current.count}` : ''}`;
    form.querySelectorAll('[data-set-mode]').forEach((button) => {
      const selected = button.dataset.setMode === current.mode;
      button.classList.toggle('cur', selected);
      button.setAttribute('aria-pressed', String(selected));
    });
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

function activeCard(c, s) {
  const pr = c.profile || {}, cp = c.copies || {};
  const used = c.share ? Math.min(100, (c.used / c.share) * 100) : 0;
  return `<article class="card pl-card ${c.warnings?.length ? "warn" : ""}" data-key="${c.wallet}">
    <div class="pl-head">${avatar(c.wallet, c.image, c.name, 40)}<div class="pl-id"><a href="/traders/${c.wallet}"><b>${esc(playerName(c))}</b></a>
      <small>${esc(c.kind_label || "")} · в составе ${days(c.active_since)} дн.</small>
      <div class="pl-badges">${c.pinned ? `<span class="badge badge-gold">${icon("pin", 12)} Закреплён</span>` : ""}${c.early ? '<span class="badge badge-gray">Досрочно</span>' : ""}${c.manual ? '<span class="badge badge-gray">Вручную</span>' : ""}${c.recounting ? '<span class="badge badge-gray" title="Оценка пересчитывается по новым правилам отбора">Пересчёт</span>' : ""}${c.frozen ? `<span class="badge badge-red" title="${esc(c.reason || "Не проходит отбор")}: новые покупки не копируются, продажи — да. Игрок уйдёт, когда на скамейке появится замена.">Только продажи</span>` : ""}</div></div>
      ${scoreRing(c.score)}</div>
    <dl class="pl-stats">
      <div><dt>Выигрыши копий по истории</dt><dd>${p100(pr.wr)} <small>надёжно ≥ ${p100(pr.lb)}</small></dd></div>
      <div><dt>Доходность на ставку</dt><dd class="${tone(pr.roi, 0.0001, 0)}">${sp100(pr.roi)}</dd></div>
      <div><dt>Решённых ставок</dt><dd>${num(pr.n)} <small>ср. вход ${cents(pr.avg_entry)}</small></dd></div>
      <div><dt>Копии автопилота</dt><dd>${cp.closed ? `${cp.wins}–${cp.losses} <small>${p100(cp.wr)}</small>` : '<small class="muted">ещё нет решённых</small>'}</dd></div>
      <div><dt>Результат копий</dt><dd class="${(cp.pnl || 0) >= 0 ? "up" : "down"}">${signedUsd(cp.pnl || 0)}</dd></div>
      <div><dt>Занято доли</dt><dd><div class="share-bar"><i style="width:${used}%"></i></div><small>${usd(c.used)} из ${usd(c.share)}</small></dd></div></dl>
    ${c.warnings?.length ? `<div class="pl-warn">${icon("alert", 14)} ${c.warnings.map(esc).join(" · ")}</div>` : ""}
    <div class="pl-actions"><button class="btn btn-sm" data-detail="${c.wallet}">${icon("info", 14)} Почему выбран</button>
      <button class="btn btn-sm" data-act="${c.pinned ? "unpin" : "pin"}" data-w="${c.wallet}">${icon("pin", 14)} ${c.pinned ? "Открепить" : "Закрепить"}</button>
      <button class="btn btn-sm" data-act="replace" data-w="${c.wallet}">${icon("swap", 14)} Заменить</button>
      <button class="btn btn-sm btn-danger-ghost" data-act="ban" data-w="${c.wallet}" title="Исключить навсегда">${icon("ban", 14)}</button></div></article>`;
}

function benchCard(c, s) {
  const pr = c.probation || {}, sh = pr.shadow || {}, pf = c.profile || {};
  const dayPct = Math.min(100, ((pr.days || 0) / (pr.need_days || s.probation_days)) * 100);
  const betPct = Math.min(100, ((sh.new || 0) / (pr.need_bets || s.probation_min_bets)) * 100);
  const label = pr.ready ? '<span class="badge badge-green">Готов войти в состав</span>' : pr.early_ok ? '<span class="badge badge-gold">Можно досрочно</span>' : '<span class="badge badge-gray">Испытание</span>';
  return `<article class="card pl-card bench" data-key="${c.wallet}">
    <div class="pl-head">${avatar(c.wallet, c.image, c.name, 40)}<div class="pl-id"><a href="/traders/${c.wallet}"><b>${esc(playerName(c))}</b></a>
      <small>${esc(c.kind_label || "")} · на скамейке ${days(c.bench_since)} дн.</small><div class="pl-badges">${label}${c.manual ? '<span class="badge badge-gray">Вручную</span>' : ""}${c.recounting ? '<span class="badge badge-gray" title="Оценка пересчитывается по новым правилам отбора">Пересчёт</span>' : ""}</div></div>
      ${scoreRing(c.score)}</div>
    <div class="probation"><div><span>Срок</span><div class="share-bar"><i style="width:${dayPct}%"></i></div><small>${Math.floor(pr.days || 0)} из ${pr.need_days || s.probation_days} дн.</small></div>
      <div><span>Новые ставки</span><div class="share-bar"><i style="width:${betPct}%"></i></div><small>${sh.new || 0} из ${pr.need_bets || s.probation_min_bets}</small></div></div>
    <dl class="pl-stats">
      <div><dt>По истории</dt><dd>${p100(pf.wr)} <small>надёжно ≥ ${p100(pf.lb)}</small></dd></div>
      <div><dt>На испытании</dt><dd>${sh.decided ? `${sh.wins} из ${sh.decided} <small>${p100(sh.wr)}</small>` : '<small class="muted">нет решённых</small>'}</dd></div>
      <div><dt>Теневые копии</dt><dd class="${tone(sh.roi_all, 0.0001, 0)}">${sp100(sh.roi_all)} <small>${sh.open || 0} открытых</small></dd></div></dl>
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
    <div class="pl-grid">${act.map((c) => activeCard(c, s)).join("")}
      ${empty > 0 ? Array.from({ length: Math.min(empty, 4) }, () => `<article class="card pl-card empty"><span>${icon("users", 22)}</span><b>Свободное место</b>
        <small>${d.players.bench.some((b) => b.probation?.ready || b.probation?.early_ok) ? "Займёт лучший со скамейки при следующем пересмотре" :
          d.scout.profiled < 20 ? "Идёт проверка кандидатов…" : "Ждём, пока кто-то пройдёт испытание"}</small></article>`).join("") : ""}</div>
    ${ret.length ? `<h2 class="sub-h">Недавно выбыли</h2><div class="tablewrap"><table class="table"><thead><tr><th>Игрок</th><th>Причина</th><th class="num">Копии</th><th class="num">Результат</th><th>Может вернуться</th><th></th></tr></thead><tbody>
      ${ret.slice(0, 12).map((c) => `<tr><td><a class="trader-cell" href="/traders/${c.wallet}">${avatar(c.wallet, c.image, c.name, 24)}<span>${esc(playerName(c))}</span></a></td>
        <td class="small">${esc(c.reason)}</td><td class="num">${c.copies?.closed ? `${c.copies.wins}–${c.copies.losses}` : "—"}</td>
        <td class="num ${(c.copies?.pnl || 0) >= 0 ? "up" : "down"}">${c.copies ? signedUsd(c.copies.pnl) : "—"}</td>
        <td class="small">${c.until && c.until > Date.now() / 1000 ? new Date(c.until * 1000).toLocaleDateString("ru-RU") : "сейчас"}</td>
        <td class="num"><button class="btn btn-sm" data-detail="${c.wallet}">Подробнее</button></td></tr>`).join("")}</tbody></table></div>` : ""}`, { preserve: update ? [] : [] });
}

function benchTab(host, d, main, update = false) {
  const $ = (selector, root = host) => root.querySelector(selector);
  const s = d.settings, bench = d.players.bench, banned = d.players.banned;
  patchHTML(host, `<p class="note-line">${icon("info", 14)} На скамейке игроки ${s.probation_days} дней проверяются без денег: их новые ставки оцениваются как копии. Прошедшие испытание занимают места выбывших.</p>
    ${bench.length ? `<div class="pl-grid">${bench.map((c) => benchCard(c, s)).join("")}</div>` : emptyBox("Скамейка пуста", d.scout.profiled < 20 ? "Фоновый поиск ещё проверяет кандидатов." : "Сейчас нет свободных кандидатов, прошедших отбор. Ослабьте пороги в настройках или добавьте игрока вручную во вкладке «Кандидаты».")}
    ${banned.length ? `<h2 class="sub-h">Исключённые вручную</h2><div class="list-cards">${banned.map((c) => `<div class="row-card">${avatar(c.wallet, c.image, c.name, 32)}<span><b>${esc(playerName(c))}</b><small>${short(c.wallet)}</small></span>
      <button class="btn btn-sm" data-act="unban" data-w="${c.wallet}">Вернуть</button></div>`).join("")}</div>` : ""}`, { preserve: update ? [] : [] });
}

// ------------------------------------------------------------------ candidates
const CAND_SORTS = { score: (r) => r.score, wr: (r) => r.wr ?? -1, lb: (r) => r.lb ?? -1, roi: (r) => r.roi ?? -9, n: (r) => r.n, new: (r) => r.new_14d,
  slip: (r) => -(r.slip ?? 9), excess: (r) => r.skill_excess ?? -9, skill: (r) => r.skill_edge ?? -9 };

async function candidatesTab(host, d, main, update = false) {
  const $ = (selector, root = host) => root.querySelector(selector);
  const q = route().q;
  const passed = q.get("passed") !== "0";
  const sort = CAND_SORTS[q.get("sort")] ? q.get("sort") : "score";
  patchHTML(host, `<div class="filters-row"><div class="search-inline">${icon("search", 15)}<input id="c-q" type="search" placeholder="Имя или адрес" value="${esc(q.get("q") || "")}" aria-label="Поиск игрока"></div>
      <label class="toggle"><input type="checkbox" id="c-passed" ${passed ? "checked" : ""}><span></span> Только прошедшие отбор</label>
      <form class="add-wallet" id="c-add"><input name="w" placeholder="Добавить по адресу 0x…" pattern="0x[0-9a-fA-F]{40}" required spellcheck="false" aria-label="Адрес игрока"><button class="btn btn-sm">${icon("plus", 14)} На скамейку</button></form></div>
    <p class="muted small" id="c-meta"></p><div class="tablewrap" id="c-table"><div class="sk-block tall"></div></div>`, { preserve: update ? [".filters-row", "#c-table"] : [] });
  let t = 0;
  pageScope(host).onDispose(() => clearTimeout(t));
  $("#c-q").oninput = (e) => {
    clearTimeout(t);
    t = setTimeout(() => go(withQuery({ q: e.target.value.trim() || null }), { replace: true }), 400);
  };
  $("#c-passed").onchange = (e) => go(withQuery({ passed: e.target.checked ? null : "0" }));
  $("#c-add").onsubmit = async (e) => {
    e.preventDefault();
    try {
      await api("/api/autopilot/action", { wallet: e.target.w.value.trim(), action: "bench" });
      toast("Игрок добавлен на скамейку. Его история проверяется в фоне");
      go(withQuery({ tab: "bench" }));
    } catch (err) {
      toast(err.message, "bad");
    }
  };
  try {
    const res = await api(`/api/autopilot/candidates?passed=${passed ? 1 : 0}&q=${encodeURIComponent(q.get("q") || "")}`);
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
    const mid = skill ? `${th("excess", "Чаще цены")}${th("skill", "Сверх цены")}` : `${th("lb", "Надёжно")}${th("roi", "Доходность")}`;
    const midCells = (r) => skill
      ? `<td class="num ${tone(r.skill_excess, 0.0001, 0)}" title="Насколько чаще выигрывает, чем обещала цена (п. п.)">${r.skill_excess == null ? "—" : sp100(r.skill_excess)}</td>
         <td class="num ${tone(r.skill_edge, 0.0001, 0)}" title="Доходность копии сверх цены, с поправкой на объём истории">${r.skill_edge == null ? "—" : sp100(r.skill_edge)}</td>`
      : `<td class="num">${p100(r.lb)}</td><td class="num ${tone(r.roi, 0.0001, 0)}">${sp100(r.roi)}</td>`;
    patchHTML($("#c-table"), rows.length ? `<table class="table table-tight"><thead><tr><th>Игрок</th><th>Тип</th>${th("n", "Ставок")}${th("wr", "Выигрыши")}${mid}${th("new", "Новых 14 дн")}${th("slip", "Проскальз.")}${th("score", "Балл")}<th>Отбор</th><th></th></tr></thead><tbody>
      ${rows.map((r) => `<tr data-key="${esc(r.wallet)}"><td><a class="trader-cell" href="/traders/${r.wallet}">${avatar(r.wallet, r.image, r.name, 26)}<span>${esc(playerName(r))}</span></a></td>
        <td class="small">${esc(r.kind_label)}</td><td class="num">${num(r.n)}</td><td class="num">${p100(r.wr)}</td>
        ${midCells(r)}<td class="num">${num(r.new_14d)}</td>
        <td class="num">${r.slip == null ? "—" : cents(r.slip)}</td><td class="num"><b>${Math.round(r.score)}</b></td>
        <td class="small">${r.state ? stateLabel[r.state] : r.passed ? '<span class="badge badge-green">Проходит</span>' : `<span class="muted" title="${esc(r.failed.join(", "))}">${esc(r.failed.slice(0, 2).join(", "))}${r.failed.length > 2 ? "…" : ""}</span>`}</td>
        <td class="num nowrap"><button class="btn btn-sm" data-detail="${r.wallet}" title="Подробнее">${icon("info", 14)}<span class="btn-label">Подробнее</span></button>${!r.state ? ` <button class="btn btn-sm" data-act="bench" data-w="${r.wallet}" title="На скамейку">${icon("plus", 14)}<span class="btn-label">На скамейку</span></button>` : ""}</td></tr>`).join("")}</tbody></table>`
      : `<div class="pad">${emptyBox(res.scout.profiled ? "Никто не проходит отбор" : "Кандидаты ещё проверяются", res.scout.profiled ? "Снимите флажок «Только прошедшие отбор», чтобы увидеть всех, или ослабьте пороги в настройках." : "Фоновый поиск читает рейтинги Polymarket и историю игроков. Первые результаты появятся через несколько минут.")}</div>`);
  } catch (e) {
    if (update || !pageScope(host).active()) throw e;
    patchHTML($("#c-table"), errorBox(e, false));
  }
}

// ------------------------------------------------------------------ bets, activity, log
async function betsTab(host, d, main, update = false) {
  const $ = (selector, root = host) => root.querySelector(selector);
  const q = route().q;
  const status = ["open", "closed"].includes(q.get("status")) ? q.get("status") : "";
  patchHTML(host, `<div class="filters-row"><div class="seg">${[["", "Все"], ["open", "Открытые"], ["closed", "Закрытые"]].map(([k, l]) =>
    `<a href="${withQuery({ status: k || null })}" class="${status === k ? "cur" : ""}" data-keep-scroll>${l}</a>`).join("")}</div>
    <span class="muted small">Стоимость — по цене рынка сейчас, под ней — результат. Выплата при выигрыше — сколько вернётся, если исход сыграет. Нажмите на строку — подробности.</span></div>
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
    const rows = await api("/api/autopilot/events?status=" + status);
    const box = $("#act");
    const st = d?.settings || {};
    const slip = st.copy_mode === "limit" ? `лимитная заявка по цене игрока, ждёт ${st.limit_wait_min} мин`
      : st.copy_slip != null ? `до ${cents(st.copy_slip)} и до ${num(st.copy_slip_pct)}% цены игрока` : "";
    patchHTML(box, rows.length ? `${delaySummary(rows) ? `<div class="pad-x">${delaySummary(rows)}</div>` : ""}${activityTable(rows, {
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

async function logTab(host) {
  const $ = (selector, root = host) => root.querySelector(selector);
  host.innerHTML = '<div class="card ap-log" id="log"><div class="sk-block tall"></div></div>';
  try {
    const rows = await api("/api/autopilot/log");
    $("#log").innerHTML = rows.length ? rows.map((r) => `<div class="log-row log-${r.kind}"><span class="log-ic">${icon(LOG_ICONS[r.kind] || "info", 15)}</span>
      <div><p>${esc(r.text)}</p><small>${dateTime(r.at)}${r.wallet ? ` · <a href="/traders/${r.wallet}">профиль</a> · <button class="link-btn" data-detail="${r.wallet}">оценка</button>` : ""}</small></div></div>`).join("")
      : '<p class="muted pad">Журнал пуст. Здесь появятся входы в состав, испытания и замены с причинами.</p>';
  } catch (e) {
    $("#log").innerHTML = errorBox(e, false);
  }
}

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
  host.innerHTML = `<section class="card bt"><div class="list-head"><h2>Что было бы, если бы автопилот выбрал состав ${res ? res.days : 60} дней назад</h2>
      <button class="btn btn-sm" id="bt-run">${icon("clock", 14)} Пересчитать</button></div>
    <p class="muted">Профили считаются только по ставкам, решённым до той даты. Затем по вашим правилам выбирается ${d.settings.active_count} игроков и оценивается результат их ставок, сделанных после, — как копий с задержкой и комиссией.</p>
    ${res ? `<div class="bt-grid">${block("Состав по правилам", res.roster, `${res.players.length} игроков из ${res.eligible} прошедших отбор на ${new Date(res.as_of * 1000).toLocaleDateString("ru-RU")}`)}
      ${block("Все кандидаты без отбора", res.baseline, "Для сравнения: все проверенные игроки")}</div>
      ${res.players.length ? `<div class="tablewrap"><table class="table"><thead><tr><th>Игрок</th><th class="num">Балл тогда</th><th class="num">До: ставок</th><th class="num">До: выигрыши</th><th class="num">После: ставок</th><th class="num">После: выигрыши</th><th class="num">После: доходность</th></tr></thead><tbody>
        ${res.players.map((p) => `<tr><td><a class="trader-cell" href="/traders/${p.wallet}">${avatar(p.wallet, p.image, p.name, 24)}<span>${esc(playerName(p))}</span></a></td>
          <td class="num">${Math.round(p.score)}</td><td class="num">${num(p.before.n)}</td><td class="num">${p100(p.before.wr)}</td>
          <td class="num">${num(p.after?.bets)}</td><td class="num ${tone(p.after?.wr, d.settings.min_wr / 100, 0.55)}">${p100(p.after?.wr)}</td>
          <td class="num ${tone(p.after?.roi, 0.0001, 0)}">${sp100(p.after?.roi)}</td></tr>`).join("")}</tbody></table></div>` : ""}
      <p class="note-line">${icon("alert", 14)} Оценка завышена: кандидаты берутся из сегодняшних рейтингов, куда трейдеры попали в том числе благодаря успехам после этой даты. Решающая проверка — работа автопилота на виртуальных деньгах. Посчитано ${ago(res.now)}.</p>`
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
  pin: ["Закрепить игрока?", "Автопилот не будет заменять этого игрока, даже если он отстаёт.", "Закрепить", false],
  replace: ["Заменить игрока?", "Новые ставки игрока перестанут копироваться, открытые копии закроются вместе с его продажами. Место займёт лучший со скамейки.", "Заменить", true],
  ban: ["Исключить навсегда?", "Автопилот больше не будет выбирать этого игрока. Если он в составе, его новые ставки перестанут копироваться.", "Исключить", true],
  promote: ["Перевести в состав сейчас?", "Игрок войдёт в состав без завершённого испытания.", "Перевести", false],
  remove: ["Убрать со скамейки?", "Игрок вернётся в общий список кандидатов.", "Убрать", false],
};

async function onPlayerAction(e, main = $("#main")) {
  const det = e.target.closest("[data-detail]");
  if (det) return playerDialog(det.dataset.detail, main);
  const b = e.target.closest("[data-act]");
  if (!b) return;
  const what = b.dataset.act;
  const ask = ACTIONS[what];
  if (ask && !(await confirmBox(ask[0], ask[1], ask[2], ask[3]))) return;
  try {
    await api("/api/autopilot/action", { wallet: b.dataset.w, action: what });
    toast({ pin: "Игрок закреплён", unpin: "Игрок откреплён", replace: "Игрок выведен из состава, замена — в течение минуты", ban: "Игрок исключён",
      unban: "Игрок снова может быть выбран", promote: "Игрок переведён в состав", remove: "Игрок убран со скамейки", bench: "Игрок на скамейке" }[what] || "Готово");
    if (location.pathname === "/autopilot") refreshPage(main);
  } catch (err) {
    toast(err.message, "bad");
  }
}

function checkValue(c) {
  if (c.value == null) return "—";
  if (["wr", "lb", "roi", "top"].includes(c.key)) return String(c.value).replace(".", ",") + "%";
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
  let p;
  try {
    p = await api("/api/autopilot/player?wallet=" + wallet);
  } catch (e) {
    $(".modal-body", dl).innerHTML = errorBox(e, false);
    return;
  }
  // a profile counted by an older version has no verdict until it is recomputed (a few minutes after an update)
  const m = p.metrics, v = p.verdict || { score: null, passed: false, failed: [], checks: [], recounting: true }, f = p.facts || {};
  const body = $(".modal-body", dl);
  if (!m) {
    body.innerHTML = `<div class="pl-head">${avatar(wallet, p.image, p.name, 44)}<div class="pl-id"><b>${esc(p.name || short(wallet))}</b><small>${short(wallet)}</small></div></div>
      <p class="muted">История игрока ещё проверяется в фоне. Обычно это занимает несколько минут.</p>`;
    return;
  }
  const months = m.monthly || [];
  body.innerHTML = `<div class="pl-head">${avatar(wallet, p.image, p.name, 44)}<div class="pl-id"><a href="/traders/${wallet}"><b>${esc(p.name || short(wallet))}</b></a>
      <small>${esc(p.kind_label)} · проверен ${ago(p.profiled)}${m.partial ? " · история прочитана частично" : ""}</small></div>${scoreRing(v.score)}</div>
    ${v.recounting ? `<div class="verdict">${icon("clock", 16)} Оценка пересчитывается по новым правилам отбора — это займёт несколько минут</div>`
      : `<div class="verdict ${v.passed ? "ok" : "no"}">${v.passed ? icon("check", 16) + " Проходит отбор по вашим правилам" : icon("x", 16) + " Не проходит: " + esc(v.failed.join(", ").toLowerCase())}</div>`}
    <div class="checks">${v.checks.map((c) => `<div class="${c.ok ? "ok" : "no"}">${icon(c.ok ? "check" : "x", 14)}<span>${esc(c.label)}</span><b>${checkValue(c)}</b><small>${c.key === "type" ? "" : esc(c.need.replace(".", ","))}</small></div>`).join("")}</div>
    ${catTable(p.categories || [])}
    <h3 class="sub-h">Копии его ставок за 180 дней</h3>
    <dl class="pl-stats wide">
      <div><dt>Выигрыши</dt><dd>${m.wins} из ${m.n} <small>${p100(m.wr, 1)}</small></dd></div>
      <div><dt>Надёжная граница</dt><dd>${p100(m.lb, 1)}</dd></div>
      <div><dt>Доходность на ставку</dt><dd class="${tone(m.roi, 0.0001, 0)}">${sp100(m.roi)}</dd></div>
      <div><dt>Средний вход</dt><dd>${cents(m.avg_entry)} <small>преимущество ${m.edge == null ? "—" : "$" + m.edge.toFixed(3).replace(".", ",")}</small></dd></div>
      <div><dt>Коэф. прибыли</dt><dd>${m.pf == null ? "—" : m.pf.toFixed(2).replace(".", ",")}</dd></div>
      <div><dt>Макс. просадка</dt><dd>${m.max_dd.toFixed(1).replace(".", ",")} ставки</dd></div>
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
    <div class="modal-actions">${p.card ? "" : `<button class="btn" data-act="bench" data-w="${wallet}">${icon("plus", 14)} На скамейку</button>`}
      <a class="btn" href="/traders/${wallet}">${icon("user", 14)} Профиль</a><button class="btn btn-primary" data-close>Закрыть</button></div>`;
  body.addEventListener("click", (e) => {
    if (e.target.closest("[data-act]")) {
      dl.close();
      onPlayerAction(e, main);
    }
  });
}

export { playerDialog };
