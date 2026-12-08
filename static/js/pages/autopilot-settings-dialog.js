// The settings dialog of the autopilot: groups, choices, money hints, categories.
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
import { sp100 } from "./autopilot-common.js";

// ------------------------------------------------------------------ settings
const GROUPS = [
  ["Капитал и обязательный риск", [
    ["active_count", "Игроков в составе", "", 1], ["copy_pct", "Одна копия, % доли игрока", "%", 1],
    ["max_portfolio_drawdown_pct", "Просадка всего автопилота, до", "%", 1],
    ["event_cap_pct", "Лимит одного события, % капитала", "%", 1],
    ["max_bet_pct", "Одна ставка, % капитала, не больше", "%", 0.1],
    ["size_by_leader", "Размер копии по уверенности игрока", "bool"],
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
    ["min_trade_edge", "Ожидаемая доходность копии после затрат, от", "%", 0.5],
    ["history_filter", "Не копировать то, что теряло на истории", "bool"],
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
export function catTable(rows) {
  if (!rows.length) return "";
  return `<h3 class="sub-h">По категориям</h3><div class="tablewrap"><table class="table cat-table"><thead><tr><th>Категория</th><th class="num">Ставок</th>
    <th class="num">Событий</th><th class="num">Сверх цены</th><th>Оценка</th><th>Копируем</th></tr></thead><tbody>${rows.map((r) => `<tr>
      <td>${esc(r.name)}</td><td class="num">${num(r.bets)}</td><td class="num">${num(r.events)}</td>
      <td class="num ${r.edge > 0 ? "up" : r.edge < 0 ? "down" : ""}">${sp100(r.edge)}</td>
      <td><span class="badge ${CAT_VERDICT[r.verdict][1]}">${CAT_VERDICT[r.verdict][0]}</span></td>
      <td>${r.copied ? icon("check", 14) : '<span class="muted">—</span>'}</td></tr>`).join("")}</tbody></table></div>`;
}

export function settingsDialog(d, done) {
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
      <nav class="set-nav apf-nav" aria-label="Категории настроек">${GROUP_META.map(([ic, title, note], i) => `<button type="button" data-set-tab="${i}" class="${i === 0 ? 'cur' : ''}" aria-current="${i === 0 ? 'step' : 'false'}"><span>${icon(ic, 17)}</span><b>${title}</b><small>${note}</small><i class="apf-nav-sum" data-nav-sum="${i}"></i><em data-nav-count="${i}"></em></button>`).join('')}</nav>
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
  </form>`, { wide: true, tall: true });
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
    // 1.44 (Р3): each group shows what it is set to now, so a closed group still tells its story
    GROUPS.forEach(([, items], gi) => {
      const out = $('[data-nav-sum="' + gi + '"]', form);
      if (!out) return;
      out.textContent = items.slice(0, 2).map(([k, label, unit]) => {
        const name = label.split(/[,(—]/)[0].trim();
        const v = draft[k];
        if (unit === 'bool') return `${name}: ${v ? 'да' : 'нет'}`;
        if (unit === 'select') return `${name}: ${form.querySelector('[name="' + k + '"]')?.selectedOptions?.[0]?.textContent?.trim() || v}`;
        return Number.isFinite(v) ? `${name}: ${String(v).replace('.', ',')}${unit === '%' ? '%' : unit === '$' ? ' $' : ''}` : '';
      }).filter(Boolean).join(' · ');
    });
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
