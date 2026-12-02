// Small helpers of the autopilot page shared by its parts (formatting, risk rings, analysis notes).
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

// 1.32: after an action the page is updated in place (its own refresh), never rebuilt
export const refreshPage = (main) => {
  const scope = pageScope(main);
  if (!scope.active()) return;
  if (!scope.refreshable) return render();
  scope.update().catch((error) => { if (error.name !== "AbortError") render(); });
};

export const p100 = (v, d = 0) => (v == null || !isFinite(v) ? "—" : (v * 100).toFixed(d).replace(".", ",") + "%");
export const sp100 = (v, d = 1) => (v == null || !isFinite(v) ? "—" : (v > 0 ? "+" : "") + (v * 100).toFixed(d).replace(".", ",") + "%");
export const days = (ts) => (ts ? Math.max(0, Math.floor((Date.now() / 1000 - ts) / 86400)) : 0);
export const playerName = (p) => nameOf(p.name, p.wallet);
export const tone = (v, good, bad) => (v == null ? "" : v >= good ? "up" : v < bad ? "down" : "");
export const GATE_ROLES = { hard: "Обязательный", ranking: "Влияет на оценку", warning: "Предупреждение", diagnostic: "Для наблюдения" };
export const autopilotSnapshots = new WeakMap();
export const candidateRequests = new WeakMap();
export const lifetimeCopies = (c) => c.copies_lifetime || c.copies || {};
export const knownCopyPnl = (cp) => cp?.unvalued_positions > 0 ? null : cp?.pnl;
export const copyPnl = (cp) => knownCopyPnl(cp) == null ? "—" : (cp.valuation_complete === false ? "≈ " : "") + signedUsd(cp.pnl);
export const copyValuationNote = (cp) => cp?.unvalued_positions > 0 ? `Открытых позиций без котировки: ${num(cp.unvalued_positions)}`
  : cp?.stale_positions > 0 ? `Позиций с устаревшей котировкой: ${num(cp.stale_positions)}. Оценка ожидает обновления`
  : cp?.valuation_complete === false ? "Оценка открытых копий неполна"
  : "Закрытые копии и текущая оценка открытых · все включения";
