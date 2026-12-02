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
