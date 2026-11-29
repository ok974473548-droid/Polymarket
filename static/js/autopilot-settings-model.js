// Pure helpers for the autopilot settings editor. Backend limits in kontur/autopilot.py remain authoritative.
export const SETTING_RANGES = Object.freeze({
  active_count: [3, 20], bench_size: [0, 12], copy_pct: [2, 50], event_cap_pct: [2, 50],
  min_bets: [15, 300], min_wr: [50, 95], min_lb: [40, 90], min_roi: [-10, 50],
  min_edge: [0, 0.2], max_top_share: [10, 100], min_recent: [0, 30], max_slip: [0.005, 0.1],
  price_min: [0.01, 0.5], min_leader_trade: [1, 1000], min_payout: [1.1, 10],
  max_days_to_end: [0, 730], copy_slip: [0.005, 0.2], limit_wait_min: [1, 30],
  copy_slip_pct: [0.5, 50], min_skill_edge: [0, 30], cat_min_events: [5, 60],
  probation_days: [3, 60], probation_min_bets: [1, 50], early_days: [1, 60],
  loss_streak: [3, 20], recent_min_wr: [20, 90], max_drawdown_pct: [5, 90],
  inactive_days: [3, 90], rotation_margin: [5, 50], min_tenure_days: [3, 120],
  max_swaps_per_day: [1, 10], cooldown_days: [0, 365],
});
export const INTEGER_SETTINGS = new Set([
  'active_count', 'bench_size', 'min_bets', 'min_recent', 'max_days_to_end',
  'limit_wait_min', 'cat_min_events', 'probation_days', 'probation_min_bets', 'early_days',
  'loss_streak', 'inactive_days', 'min_tenure_days', 'max_swaps_per_day', 'cooldown_days',
]);
export const PRIMARY_SETTINGS = new Set([
  'active_count', 'bench_size', 'copy_pct', 'event_cap_pct',
  'selection', 'min_skill_edge', 'min_recent', 'max_slip', 'cat_mode',
  'copy_mode', 'limit_wait_min', 'copy_slip_pct', 'copy_slip', 'min_payout', 'min_leader_trade', 'max_days_to_end',
  'probation_days', 'probation_min_bets', 'allow_early', 'early_days', 'bootstrap',
  'loss_streak', 'recent_min_wr', 'max_drawdown_pct', 'inactive_days', 'rotation', 'max_swaps_per_day',
]);
export const SETTING_GUIDES = Object.freeze({
  active_count: 'Число игроков, чьи покупки система может копировать одновременно.',
  bench_size: 'Резерв игроков на испытании. До включения в состав реальные виртуальные копии не открываются.',
  copy_pct: 'Доля средств, выделенных игроку, для одной новой копии. Не процент от общего баланса.',
  event_cap_pct: 'Общий предел себестоимости открытых копий одного события, даже если его торгуют разные игроки.',
  selection: 'Выбирает метод исторического отбора. Высокий процент выигрышей сам по себе не доказывает преимущество.',
  min_skill_edge: 'Минимальное подтверждённое преимущество над ценой, выраженное в процентных пунктах.',
  min_wr: 'Минимальная историческая доля выигравших копий в режиме отбора по выигрышам.',
  min_lb: 'Нижняя статистическая граница доли выигрышей (метод Уилсона).',
  min_bets: 'Сколько разрешённых исходов нужно для оценки игрока в режиме доли выигрышей.',
  min_roi: 'Исторический порог результата на ставку. Не прогноз будущего дохода.',
  min_edge: 'Минимальное историческое превосходство над ценой контракта.',
  max_top_share: 'Ограничивает влияние одной чрезвычайно прибыльной ставки на оценку игрока.',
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
  probation_min_bets: 'Сколько новых сделок игрок должен совершить для окончания испытания.',
  allow_early: 'Разрешить досрочное включение готового кандидата, когда нет подходящей замены.',
  early_days: 'Самый ранний день, когда досрочное включение возможно.',
  bootstrap: 'Разрешить первоначальное заполнение пустого состава без полного испытания.',
  loss_streak: 'После стольких проигрышей подряд игрок становится кандидатом на замену.',
  recent_min_wr: 'Порог доли выигрышей в последних двадцати копиях, ниже которого возможно исключение.',
  max_drawdown_pct: 'Максимальный убыток копий игрока относительно выделенной ему доли.',
  inactive_days: 'Если игрок не совершает новых ставок указанное время, проверить его на замену.',
  rotation: 'Разрешить замену работающего игрока кандидатом с более сильной оценкой.',
  rotation_margin: 'Насколько баллов кандидат должен быть сильнее текущего игрока.',
  min_tenure_days: 'Минимальный срок в составе до обычной ротации.',
  max_swaps_per_day: 'Защита от слишком частого обновления состава.',
  cooldown_days: 'Пауза перед повторным рассмотрением выбывшего игрока.',
});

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
  return { maxEventCost: cap, nextCopyAmount: size, needsShareRecalculation: draft.active_count !== oldActiveCount };
}
