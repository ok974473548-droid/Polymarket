// Избранное (Lists.kt): рынки, трейдеры и темы со звёздочкой; убрать — с «Вернуть».
import { api } from "../lib/api.js";
import { esc, nameOf } from "../lib/fmt.js";
import { pic, sk, seg, errorRow, empty, on, offerOrCommit, tell } from "../lib/ui.js";
import { icon } from "../lib/icons.js";
import { BASE } from "../main.js";

const KINDS = [["event", "Рынки"], ["trader", "Трейдеры"], ["tag", "Темы"]];

export default async function watchlist(ctx) {
  ctx.title("Избранное");
  const { el } = ctx;
  let kind = { markets: "event", traders: "trader", tags: "tag" }[ctx.query.get("tab")] || "event", rows = [];
  el.innerHTML = `<h1 class="h1">Избранное</h1><div data-kind>${seg(KINDS, kind)}</div><div data-list>${sk(260)}</div>`;
  const host = el.querySelector("[data-list]");
  const href = (w) => w.kind === "event" ? `${BASE}/event/${encodeURIComponent(w.key)}` : w.kind === "trader" ? `${BASE}/traders/${w.key}` : `${BASE}/tags/${encodeURIComponent(w.key)}?l=${encodeURIComponent(w.label || w.key)}`;
  function draw() {
    const list = rows.filter((w) => w.kind === kind);
    host.innerHTML = list.length ? `<div class="tile"><div class="list">${list.map((w) => `<div class="li" data-w="${esc(w.kind)}|${esc(w.key)}">
      ${w.kind === "tag" ? `<span class="mic">${icon("grid", 18)}</span>` : pic(w.image, w.label || w.key, w.kind === "trader" ? "round" : "")}
      <a class="main" href="${href(w)}"><b>${esc(w.kind === "trader" ? nameOf(w.label, w.key) : w.label || w.key)}</b><small>добавлено ${new Date(w.created * 1000).toLocaleDateString("ru-RU", { day: "numeric", month: "short" })}</small></a>
      <button type="button" class="key white small" data-un aria-label="Убрать из избранного" style="color:var(--gold)">${icon("star", 16)}</button></div>`).join("")}</div></div>`
      : empty(kind === "event" ? "Нет избранных рынков" : kind === "trader" ? "Нет избранных трейдеров" : "Нет избранных тем", "Нажмите звёздочку на странице рынка или трейдера.", { ic: "star" });
  }
  async function load() {
    try { rows = await api("/api/watchlist") || []; if (ctx.active()) draw(); }
    catch (e) { if (ctx.active()) errorRow(host, e, load); }
  }
  on(el, "click", "[data-kind] [data-seg]", (e, b) => {
    kind = b.dataset.seg; ctx.setQuery({ tab: { event: "markets", trader: "traders", tag: "tags" }[kind] });
    el.querySelectorAll("[data-kind] [data-seg]").forEach((x) => x.setAttribute("aria-selected", String(x === b))); draw();
  });
  on(el, "click", "[data-un]", (e, b) => {
    const li = b.closest("[data-w]");
    const [k, key] = li.dataset.w.split("|");
    offerOrCommit("Убрано из избранного", {
      apply: () => { li.hidden = true; },
      revert: () => { li.hidden = false; },
      commit: async () => { try { await api("/api/watchlist", { kind: k, key, on: false }); rows = rows.filter((w) => !(w.kind === k && w.key === key)); } catch (x) { li.hidden = false; tell(x.message); } },
    });
  });
  await load();
}
