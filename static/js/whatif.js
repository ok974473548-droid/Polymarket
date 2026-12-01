// 1.36 (UI Lab 6, D1): «что если продать раньше» — a slider of a future price and what a bet would bring if sold
// there, next to what it brings if it wins and if it loses. Plain arithmetic of the shares held: no prediction.
import { usd } from "./core.js";

const signed = (v) => (v >= 0 ? "+" : "−") + usd(Math.abs(v));

/** Markup of the block; `shares` and `cost` are filled later with `setWhatIf` when they are not known yet. */
export function whatIfHtml(id, price) {
  const c = Math.max(1, Math.min(99, Math.round((price ?? 0.5) * 100)));
  return `<div class="whatif" id="${id}" data-ui-own hidden>
    <div class="wi-top"><b>Что если продать раньше</b><output class="wi-c">${c}¢</output></div>
    <input type="range" min="1" max="99" step="1" value="${c}" aria-label="Цена, по которой продать" class="wi-range">
    <div class="wi-bars" aria-hidden="true"><i class="wi-sell"></i><i class="wi-win"></i></div>
    <dl class="wi-kv"><div><dt>Продать по <span class="wi-c2">${c}¢</span></dt><dd class="wi-sellv">—</dd></div>
      <div><dt>Если выиграет</dt><dd class="wi-winv">—</dd></div><div><dt>Если проиграет</dt><dd class="wi-lossv">—</dd></div></dl>
    <small class="muted">Без комиссии и сдвига цены при продаже; цена на рынке может и не дойти сюда.</small></div>`;
}

/** Fills the block for `shares` bought for `cost` (dollars); hides it while there is nothing to show. */
export function setWhatIf(el, shares, cost) {
  if (!el) return;
  el.hidden = !(shares > 0 && cost > 0);
  el._wi = { shares, cost };
  paint(el);
  if (!el._bound) {
    el._bound = true;
    el.querySelector(".wi-range").addEventListener("input", () => paint(el));
  }
}

function paint(el) {
  const { shares = 0, cost = 0 } = el._wi || {};
  if (!(shares > 0)) return;
  const c = Number(el.querySelector(".wi-range").value);
  const sell = shares * c / 100;
  el.querySelectorAll(".wi-c, .wi-c2").forEach((x) => { x.textContent = c + "¢"; });
  const put = (sel, v, total) => {
    const d = el.querySelector(sel);
    d.innerHTML = `${usd(total)} <small class="${v >= 0 ? "up" : "down"}">${signed(v)}</small>`;
  };
  put(".wi-sellv", sell - cost, sell);
  put(".wi-winv", shares - cost, shares);
  put(".wi-lossv", -cost, 0);
  el.querySelector(".wi-sell").style.width = Math.min(100, (sell / shares) * 100).toFixed(1) + "%";
  el.querySelector(".wi-sell").classList.toggle("down", sell < cost);
  el.querySelector(".wi-win").style.left = Math.min(100, (cost / shares) * 100).toFixed(1) + "%";
}
