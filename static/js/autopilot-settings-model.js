// Pure helpers for the autopilot settings editor. Backend limits in kontur/autopilot.py remain authoritative.
export const SETTING_RANGES = Object.freeze({
  active_count: [3, 20], bench_size: [0, 12], copy_pct: [2, 50], event_cap_pct: [2, 50], max_bet_pct: [0.2, 10],
  min_bets: [15, 300], min_wr: [50, 95], min_lb: [40, 90], min_roi: [-10, 50],
  min_edge: [0, 0.2], max_top_share: [10, 100], min_recent: [0, 30], max_slip: [0.005, 0.1],
  price_min: [0.01, 0.5], min_leader_trade: [1, 1000], min_payout: [1.1, 10],
  max_days_to_end: [0, 730], copy_slip: [0.005, 0.2], limit_wait_min: [1, 30],
  copy_slip_pct: [0.5, 50], min_trade_edge: [0, 20], min_skill_edge: [0, 30], cat_min_events: [5, 60],
  probation_days: [3, 60], probation_min_bets: [1, 50], early_days: [1, 60],
  loss_streak: [3, 20], recent_min_wr: [20, 90], max_drawdown_pct: [5, 90],
  inactive_days: [3, 90], rotation_margin: [5, 50], min_tenure_days: [3, 120],
  max_swaps_per_day: [1, 10], cooldown_days: [0, 365],
  history_min_events: [5, 100], max_portfolio_drawdown_pct: [1, 50],
  profit_giveback_pct: [5, 90], profit_activation_pct: [1, 50], profit_floor_usd: [0, 10000],
  trial_budget_pct: [0, 50], preferred_horizon_days: [1, 365], reduction_pct: [10, 90],
});
export const SETTING_OPTIONS = Object.freeze({
  history_window: ['auto', '7', '30', '90', '180'], retention_mode: ['profit', 'legacy'],
  selection: ['skill', 'winrate'], cat_mode: ['off', 'soft', 'strict'], copy_mode: ['limit', 'market'],
});
export const INTEGER_SETTINGS = new Set([
  'active_count', 'bench_size', 'min_bets', 'min_recent', 'max_days_to_end',
  'limit_wait_min', 'cat_min_events', 'probation_days', 'probation_min_bets', 'early_days',
  'loss_streak', 'inactive_days', 'min_tenure_days', 'max_swaps_per_day', 'cooldown_days',
  'history_min_events', 'preferred_horizon_days',
]);
export const PRIMARY_SETTINGS = new Set([
  'active_count', 'bench_size', 'copy_pct', 'event_cap_pct', 'max_bet_pct', 'size_by_leader',
  'selection', 'min_skill_edge', 'min_recent', 'max_slip', 'cat_mode',
  'copy_mode', 'min_trade_edge', 'history_filter', 'limit_wait_min', 'copy_slip_pct', 'copy_slip', 'min_payout', 'min_leader_trade', 'max_days_to_end',
  'probation_days', 'probation_min_bets', 'allow_early', 'early_days', 'bootstrap',
  'max_drawdown_pct', 'inactive_days', 'rotation', 'max_swaps_per_day',
  'history_window', 'history_min_events', 'max_portfolio_drawdown_pct', 'profit_giveback_pct',
  'trial_budget_pct', 'preferred_horizon_days', 'retention_mode', 'reduction_pct',
]);
export const SETTING_GUIDES = Object.freeze({
  active_count: 'Число игроков, чьи покупки система может копировать одновременно.',
  bench_size: 'Резерв игроков на испытании. До включения в состав реальные виртуальные копии не открываются.',
  copy_pct: 'Доля средств, выделенных игроку, для одной новой копии. Не процент от общего баланса.',
  event_cap_pct: 'Общий предел себестоимости открытых копий одного события, даже если его торгуют разные игроки.',
  min_trade_edge: 'Перед каждой копией: насколько исходы игрока выигрывают чаще цены, минус комиссия этого рынка и проскальзывание по этой цене. Не окупается рыночной покупкой — ставится лимитная по цене игрока; не окупается и так — копия пропускается.',
  history_filter: 'Пропускать копии тех видов, которые на открытой истории Polymarket (все сделки всех людей за полгода) уверенно теряли деньги после комиссий: сейчас это цена 50–65¢ и крипторынки.',
  max_bet_pct: 'Сколько капитала может стоять на одном исходе. Одна неудачная ставка не съедает заметную часть счёта.',
  size_by_leader: 'Копия растёт или уменьшается вместе с тем, сколько игрок вложил по сравнению со своей обычной ставкой (до ×2). Пробная мелкая ставка игрока — маленькая копия.',
  selection: 'Выбирает метод исторического отбора. Высокий процент выигрышей сам по себе не доказывает преимущество.',
  min_skill_edge: 'Минимальная модельная доходность копии с поправкой на объём истории. Историческая оценка не гарантирует будущий результат.',
  min_wr: 'Минимальная историческая доля выигравших копий в режиме отбора по выигрышам.',
  min_lb: 'Нижняя статистическая граница доли выигрышей (метод Уилсона).',
  min_bets: 'Минимум завершённых позиций в выбранном окне. Несколько позиций одного события не заменяют независимые наблюдения.',
  min_roi: 'Исторический порог результата на ставку. Не прогноз будущего дохода.',
  min_edge: 'Минимальное историческое превосходство над ценой контракта.',
  max_top_share: 'Порог концентрации прибыли в лучшей ставке. В режиме доходности это предупреждение и снижение оценки, а не самостоятельное исключение прибыльного игрока.',
  min_recent: 'Минимум новых сделок за последние две недели, чтобы считать игрока активным.',
  max_slip: 'Максимально допустимое отклонение цены после сигнала при проверке игрока.',
  cat_mode: 'Решает, учитывать ли специализацию игрока по типам событий.',
  cat_min_events: 'Минимум завершённых событий категории для отдельной оценки навыка.',
  copy_mode: 'Лимитная заявка ждёт цену игрока; рыночная пытается купить сразу с ограничением цены.',
  limit_wait_min: 'Неисполненная лимитная заявка снимается после указанного времени.',
  copy_slip_pct: 'При немедленной покупке не переплачивать относительно цены игрока более заданного процента.',
  copy_slip: 'Абсолютный максимум ухудшения цены при немедленной покупке. Действует более строгий предел.',
  min_payout: 'Минимальный коэффициент полной выплаты при выигрышном исходе. Это не гарантированная доходность.',
  price_min: 'Исключает покупки слишком дешёвых контрактов.',
  min_leader_trade: 'Игнорировать сигналы об исходных сделках игрока меньше указанной суммы.',
  max_days_to_end: 'Игнорировать события, у которых слишком далёкий срок. 0 — без ограничения.',
  probation_days: 'Минимальное время наблюдения за игроком на скамейке.',
  probation_min_bets: 'В режиме доходности нужны завершённые события: действует больший минимум из этого значения и требования к истории. В прежнем режиме считаются новые позиции.',
  allow_early: 'Разрешить досрочное включение кандидата с ограниченным бюджетом испытания, когда нет готовой замены.',
  early_days: 'Самый ранний день, когда досрочное включение возможно.',
  bootstrap: 'Разрешить первый набор без полного наблюдения на скамейке. Новые игроки используют общий ограниченный бюджет испытания.',
  loss_streak: 'Порог исключения в прежней политике. В режиме доходности серия проигрышей остаётся диагностикой и сама по себе не исключает игрока.',
  recent_min_wr: 'Порог исключения в прежней политике. В режиме доходности доля выигрышей сама по себе не исключает игрока.',
  max_drawdown_pct: 'Предельный убыток копий игрока относительно базовой доли. Останавливает новые покупки независимо от закрепления и числа закрытых копий.',
  inactive_days: 'Если игрок не совершает новых ставок указанное время, проверить его на замену.',
  rotation: 'Разрешить замену работающего игрока кандидатом с более сильной оценкой.',
  rotation_margin: 'Насколько баллов кандидат должен быть сильнее текущего игрока.',
  min_tenure_days: 'Минимальный срок в составе до обычной ротации.',
  max_swaps_per_day: 'Защита от слишком частого обновления состава.',
  cooldown_days: 'Пауза перед повторным рассмотрением выбывшего игрока.',
  history_window: 'Период открытия позиций для исторической оценки. Авто выбирает объём данных, а не самый прибыльный отрезок. Результат учитывает только уже завершённые позиции.',
  history_min_events: 'Минимальное число завершённых событий для оценки. Окна перекрываются: их наблюдения нельзя складывать.',
  max_portfolio_drawdown_pct: 'Падение капитала от наблюдаемого максимума с поправкой на переводы. При превышении новые покупки останавливаются; открытые позиции сопровождаются и могут увеличить дальнейшую просадку.',
  profit_giveback_pct: 'При потере этой доли значимой пиковой прибыли новые покупки останавливаются. На трети порога начинается наблюдение, на двух третях — уменьшение вложений. История сохраняется между включениями.',
  profit_activation_pct: 'Защита прибыли включается после достижения этой доли базового капитала игрока и денежного минимума ниже.',
  profit_floor_usd: 'Минимальная прибыль для включения её защиты. Действует больший порог: эта сумма или процент базовой доли.',
  trial_budget_pct: 'Общий предел открытых вложений и ожидающих покупок всех игроков на испытании. Это доля всего капитала, а не каждого игрока.',
  preferred_horizon_days: 'Предпочтительный срок до разрешения. Для более далёкого события размер новой копии уменьшается вдвое; жёсткий срок задаётся отдельно.',
  retention_mode: 'Доходность учитывает результат собственных копий и риск. Прежняя политика оставлена для сравнения и может исключать прибыльного игрока по проценту побед.',
  reduction_pct: 'На сколько процентов уменьшать новые вложения при ухудшении. На испытании применяется не больший размер копии. Открытые позиции продолжают сопровождаться.',
});

export function settingApplies(key, draft, dependency = '') {
  if (['loss_streak', 'recent_min_wr'].includes(key) && draft.retention_mode !== 'legacy') return false;
  return !dependency || ({
    skill: draft.selection === 'skill', winrate: draft.selection === 'winrate',
    limit: draft.copy_mode === 'limit', market: draft.copy_mode === 'market',
    early: draft.allow_early, rotation: draft.rotation, category: draft.cat_mode !== 'off',
  })[dependency] === true;
}

export function maxPriceForPayout(times) {
  const fee = (price) => 0.05 * price * (1 - price);
  let lo = 0, hi = 1;
  for (let i = 0; i < 40; i++) {
    const mid = (lo + hi) / 2;
    if (1 / (mid + fee(mid)) >= times) lo = mid;
    else hi = mid;
  }
  return lo;
}

export function normalizeSearch(value) {
  return String(value || '').toLocaleLowerCase('ru').replace(/ё/g, 'е').trim();
}

export function readSettingValue(input, unit) {
  if (!input) return NaN;
  if (unit === 'bool') return Boolean(input.checked);
  if (unit === 'select') return String(input.value);
  const raw = String(input.value).trim().replace(',', '.');
  return raw ? Number(raw) : NaN;
}

export function settingChanges(groups, saved, draft) {
  const changes = {};
  for (const [, fields] of groups) for (const [key] of fields) {
    if (!Object.is(saved[key], draft[key])) changes[key] = draft[key];
  }
  return changes;
}

export function validateSettingDraft(groups, draft) {
  const errors = {};
  for (const [, fields] of groups) for (const [key, , unit] of fields) {
    const value = draft[key];
    if (unit === 'bool') {
      if (typeof value !== 'boolean') errors[key] = 'Нужно выбрать состояние переключателя.';
    } else if (unit === 'select') {
      if (typeof value !== 'string' || !value) errors[key] = 'Нужно выбрать вариант.';
      else if (SETTING_OPTIONS[key] && !SETTING_OPTIONS[key].includes(value)) errors[key] = 'Выберите доступный вариант.';
    } else {
      const limits = SETTING_RANGES[key];
      if (!Number.isFinite(value)) errors[key] = 'Введите число.';
      else if (INTEGER_SETTINGS.has(key) && !Number.isInteger(value)) errors[key] = 'Введите целое число.';
      else if (limits && (value < limits[0] || value > limits[1])) {
        errors[key] = `Допустимо от ${limits[0]} до ${limits[1]}.`;
      }
    }
  }
  if (!errors.price_min && !errors.min_payout && draft.price_min >= maxPriceForPayout(draft.min_payout)) {
    errors.price_min = `Минимальная цена должна быть ниже ${(maxPriceForPayout(draft.min_payout)).toFixed(3)} $ при выбранной выплате.`;
  }
  return errors;
}

export function settingPreview(draft, account, share, oldActiveCount) {
  const total = Number(account?.total);
  const cap = Number.isFinite(total) && total >= 0 ? total * draft.event_cap_pct / 100 : null;
  const size = draft.active_count === oldActiveCount && Number.isFinite(share)
    ? share * draft.copy_pct / 100 : null;
  const trial = Number.isFinite(total) && total >= 0 && Number.isFinite(draft.trial_budget_pct)
    ? total * draft.trial_budget_pct / 100 : null;
  const reduced = size != null && Number.isFinite(draft.reduction_pct) ? size * (1 - draft.reduction_pct / 100) : null;
  return { maxEventCost: cap, nextCopyAmount: size, trialBudget: trial, reducedCopyAmount: reduced,
    needsShareRecalculation: draft.active_count !== oldActiveCount };
}
