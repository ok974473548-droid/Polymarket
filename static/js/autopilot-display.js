// Presentation of the latest server snapshot; this never grants trading permission.
const STATES = {
  normal: ["Копируется", "badge-green"], watch: ["Наблюдение", "badge-gold"],
  reduced: ["Вложения уменьшены", "badge-gold"], paused: ["Покупки на паузе", "badge-red"],
};

export function trialBudgetExhausted(pilot) {
  const trial = pilot?.risk?.trial;
  if (!Number.isFinite(trial?.remaining)) return false;
  // The server reserves percentage-cap headroom and rounds copies down to cents.
  // $1 is only the compatibility default for snapshots predating minimum_copy.
  const minimum = Number.isFinite(trial.minimum_copy) ? trial.minimum_copy : 1;
  const reservePct = Number.isFinite(trial.pct) ? trial.pct : 0;
  const amount = Math.floor(Math.max(0, trial.remaining / (1 + reservePct / 100)) * 100 + 1e-7) / 100;
  return amount < minimum;
}

export function copyAvailability(card, pilot) {
  const risk = card?.risk || {};
  const base = Number.isFinite(risk.multiplier) ? risk.multiplier : card?.frozen ? 0 : 1;
  const blocked = (label, badge, reason) => ({ label, badge, reason, multiplier: 0, baseMultiplier: base, blocked: true });
  if (card?.state && card.state !== "active") {
    return blocked(card.state === "bench" ? "На скамейке" : "Вне состава", "badge-gray",
      "Игрок сейчас не в активном составе. Новые покупки не копируются.");
  }
  if (pilot?.enabled === false) {
    return blocked("Автопилот выключен", "badge-gray", "Новые покупки выключены. Уже открытые позиции продолжают сопровождаться.");
  }
  if (pilot?.risk?.buy_paused) {
    return blocked(pilot.risk.data_paused && !pilot.risk.drawdown_latched ? "Ждём котировки" : "Общая пауза покупок",
      pilot.risk.data_paused ? "badge-gold" : "badge-red",
      pilot.risk.reason || (pilot.risk.data_paused ? "Нужна свежая оценка позиций всего автопилота." : "Сработало ограничение риска всего автопилота."));
  }
  if (risk.data_paused && !risk.pause_latched) {
    return blocked("Ждём котировки", "badge-gold", risk.reason || "Нужна свежая оценка открытых копий игрока.");
  }
  if (card?.frozen || risk.state === "paused" || base <= 0) {
    return blocked("Покупки на паузе", "badge-red", risk.reason || "Новые покупки игрока остановлены действующими правилами.");
  }
  if (risk.trial && trialBudgetExhausted(pilot)) {
    return blocked("Ожидает бюджета испытания", "badge-gold", "Свободного бюджета испытания недостаточно для новой копии. Новые покупки этого игрока ждут освобождения лимита; открытые копии сопровождаются.");
  }
  const [label, badge] = STATES[risk.state] || STATES.normal;
  return { label, badge, reason: risk.reason || "", multiplier: base, baseMultiplier: base, blocked: false };
}
