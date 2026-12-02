// Small things every gesture module uses: what kind of screen this is, and the vibration (M3).
// 1.41 (wave 4, П21): a part of ui-nav.js, which re-exports everything; import from there.

export const phone = () => window.matchMedia?.("(max-width: 760px)").matches;
export const coarse = () => window.matchMedia?.("(pointer: coarse)").matches;
export const reduce = () => window.matchMedia?.("(prefers-reduced-motion: reduce)").matches;
// ------------------------------------------------------------------ M3 haptics (1.36): short, only at key moments
const HAPTIC_KEY = "nb:haptics";
export function hapticsOn() { try { return localStorage.getItem(HAPTIC_KEY) !== "off"; } catch { return true; } }
export function setHaptics(on) { try { localStorage.setItem(HAPTIC_KEY, on ? "on" : "off"); } catch { /* private mode */ } }
/** Vibrates with `pattern` (ms) on phones that can, when the person has not switched it off. */
export function haptic(pattern = [15]) {
  if (!hapticsOn() || !coarse() || typeof navigator === "undefined" || !navigator.vibrate) return false;
  try { return navigator.vibrate(pattern); } catch { return false; }
}
// 1.43: a finger on a chart, a slider or a scrubber moves that thing — never the page's tabs or rows. One list for every
// gesture (swipe between tabs, swipe on a row, pull to refresh); mark anything else with [data-no-swipe].
export const NO_SWIPE = "[data-no-swipe], .chart-card, .plot, .apo-curve, .rc-wrap, .pd-chart, .apf-chart, .pf-spark, .tp-chart, canvas, input[type=range], [data-scrub]";
export const noSwipe = (target) => {
  if (!target?.closest) return false;
  if (target.closest(NO_SWIPE)) return true;
  const svg = target.closest("svg");               // any drawn chart, not an icon
  return !!svg && svg.getBoundingClientRect().width > 160;
};
