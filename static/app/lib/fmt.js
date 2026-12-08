// Numbers and dates as the Android app writes them (android/…/Fmt.kt): $1 234,56, +2,4 %, −$3,10, «5 мин назад».
const MINUS = "−";
const NB = " ";
let masked = false;
try { masked = localStorage.getItem("nb:masked") === "1"; } catch { /* private mode */ }

/** Sums hidden («••••») until the person shows them again; the choice is kept on this device. */
export function setMasked(on) {
  masked = !!on;
  try { localStorage.setItem("nb:masked", masked ? "1" : "0"); } catch { /* ignore */ }
  document.documentElement.classList.toggle("masked", masked);
}
export const isMasked = () => masked;

const groups = (digits, min = digits) => new Intl.NumberFormat("ru-RU", { minimumFractionDigits: min, maximumFractionDigits: digits, useGrouping: true });
const MONEY = groups(2), WHOLE = groups(0), ONE = groups(1, 1), UPTO1 = groups(1, 0), UPTO2 = groups(2, 0);
// Intl writes a narrow no-break space between groups; the app writes a plain space, as the site does.
const clean = (s) => s.replace(/[  ]/g, " ");
const ok = (v) => v != null && Number.isFinite(+v);

export function usd(v) {
  if (masked) return "••••";
  if (!ok(v)) return "—";
  return (v < 0 ? MINUS : "") + "$" + clean(MONEY.format(Math.abs(v)));
}
export function wholeMoney(v, signed = false) {
  if (masked) return "••••";
  if (!ok(v)) return "—";
  const sign = v < 0 ? MINUS : signed && v > 0 ? "+" : "";
  return sign + "$" + clean(WHOLE.format(Math.abs(v)));
}
export function signedUsd(v) {
  if (masked) return "••••";
  if (!ok(v)) return "—";
  return (v > 0.004 ? "+" : v < -0.004 ? MINUS : "") + "$" + clean(MONEY.format(Math.abs(v)));
}
/** A share (0.024) as percent: +2,4 % */
export function signedPct(share) {
  if (!ok(share)) return "—";
  return (share > 0.0004 ? "+" : share < -0.0004 ? MINUS : "") + ONE.format(Math.abs(share * 100)) + " %";
}
export const pctPlain = (share) => (ok(share) ? ONE.format(share * 100) + " %" : "—");
export const cents = (price) => (ok(price) ? clean(UPTO1.format(price * 100)) + " ¢" : "—");
export const oneDecimal = (v) => (ok(v) ? clean(UPTO1.format(v)) : "—");
export const shares = (v) => (ok(v) ? clean(UPTO2.format(v)) : "—");

/** Big sums short: $748,7 млн, $150,2 тыс. */
export function compact(v) {
  if (masked) return "••••";
  if (!ok(v)) return "—";
  const a = Math.abs(v);
  if (a >= 1e9) return "$" + ONE.format(v / 1e9) + NB + "млрд";
  if (a >= 1e6) return "$" + ONE.format(v / 1e6) + NB + "млн";
  if (a >= 1e3) return "$" + ONE.format(v / 1e3) + NB + "тыс.";
  return usd(v);
}

/** A price as chance: 0.1715 → 17 %, below 1 % → «<1 %». */
export function chance(p) {
  if (!ok(p)) return "—";
  if (p < 0.005) return "<1" + NB + "%";
  if (p > 0.995) return ">99" + NB + "%";
  return Math.round(p * 100) + NB + "%";
}

/** Polymarket's default name (the address with a number, one word of 53 characters) shows as a short address. */
export function nameOf(name, wallet) {
  const w = wallet || "";
  const short = w.length > 10 ? w.slice(0, 6) + "…" + w.slice(-4) : w;
  const n = (name || "").trim();
  if (!n) return short;
  if (n.length >= 50 && n.startsWith("0x") && !n.includes(" ")) return short;
  return n;
}

/** Default names inside a sentence (journal, reasons) shortened to an address, as nameOf does. */
export const cleanNames = (text) => String(text || "")
  .replace(/0x[0-9a-fA-F]{40}-\d+/g, (m) => m.slice(0, 6) + "…" + m.slice(38, 42))
  .replace(/\(балл (\d+)\)/g, "(оценка $1)");

const MONTHS = ["янв", "фев", "мар", "апр", "мая", "июн", "июл", "авг", "сен", "окт", "ноя", "дек"];
const dayMonth = (at, now) => `${at.getDate()} ${MONTHS[at.getMonth()]}` + (at.getFullYear() !== now.getFullYear() ? ` ${at.getFullYear()}` : "");
const pad = (n) => String(n).padStart(2, "0");

/** «только что», «5 мин назад», «3 ч назад», «вчера в 14:05», «4 дн назад», then «12 дек». */
export function ago(epochSec, nowSec = Date.now() / 1000) {
  if (!ok(epochSec) || !epochSec) return "—";
  const seconds = Math.floor(nowSec - epochSec);
  const at = new Date(epochSec * 1000), now = new Date(nowSec * 1000);
  const startOf = (d) => new Date(d.getFullYear(), d.getMonth(), d.getDate()).getTime();
  const days = Math.round((startOf(now) - startOf(at)) / 86400000);
  if (seconds < 0) return dayMonth(at, now);
  if (seconds < 60) return "только что";
  if (seconds < 3600) return `${Math.floor(seconds / 60)} мин назад`;
  if (days === 0) return `${Math.floor(seconds / 3600)} ч назад`;
  if (days === 1) return `вчера в ${pad(at.getHours())}:${pad(at.getMinutes())}`;
  if (days < 7) return `${days} дн назад`;
  return dayMonth(at, now);
}

/** «через 3 ч», «через 2 дн», «решается». */
export function until(ts, nowSec = Date.now() / 1000) {
  const s = ts - nowSec;
  if (s <= 0) return "решается";
  const m = Math.floor(s / 60);
  if (m < 60) return `через ${m} мин`;
  if (m < 60 * 24) return `через ${Math.floor(m / 60)} ч`;
  return `через ${Math.floor(m / 60 / 24)} дн`;
}

/** Colour class of a signed sum, as Nb.sign. */
export const signClass = (v) => (v > 0.004 ? "up" : v < -0.004 ? "down" : "flat");

export const esc = (s) => String(s ?? "").replace(/[&<>"']/g, (c) => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;" })[c]);
