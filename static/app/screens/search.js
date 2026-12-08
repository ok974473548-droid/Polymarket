// Поиск (Lists.kt / палитра): строка с подсказками, группы «События / Трейдеры / Темы», недавнее и популярное.
import { api } from "../lib/api.js";
import { esc, compact, nameOf } from "../lib/fmt.js";
import { pic, sk, errorRow, empty, on, tell } from "../lib/ui.js";
import { icon } from "../lib/icons.js";
import { appHref } from "../main.js";

const GROUPS = [["events", "События"], ["traders", "Трейдеры"], ["tags", "Темы"]];

export default async function search(ctx) {
  ctx.title("Поиск");
  const { el } = ctx;
  el.innerHTML = `<div class="search-in"><label class="input-wrap"><input class="input" type="search" enterkeyhint="search" placeholder="Рынки, трейдеры, адрес 0x… — можно по-русски" aria-label="Поиск" data-q autocomplete="off" value="${esc(ctx.query.get("q") || "")}">
    <button type="button" class="eye" data-clear aria-label="Очистить">${icon("close", 18)}</button></label></div><div data-res></div>`;
  const q = el.querySelector("[data-q]"), res = el.querySelector("[data-res]");
  let seq = 0, timer = 0;
  const row = (r) => {
    const sub = r.kind === "event" ? (r.data?.top || []).slice(0, 2).map((t) => `${esc(t.name)} ${Math.round((t.price ?? 0) * 100)}%`).join(" · ") || (r.pop ? compact(r.pop) + " объём" : "")
      : r.kind === "trader" ? (r.data?.pnl != null ? "прибыль " + compact(r.data.pnl) : "")
      : r.data?.count ? `${r.data.count} событий` : "";
    const title = r.kind === "trader" ? nameOf(r.title, r.key) : r.title;
    return `<a class="li" href="${appHref(r.url)}" data-visit="${esc(r.kind)}|${esc(r.key)}">${r.kind === "tag" ? `<span class="mic">${icon("grid", 18)}</span>` : pic(r.image, title, r.kind === "trader" ? "round" : "")}
      <span class="main"><b>${esc(title)}</b>${sub ? `<small>${sub}</small>` : ""}</span>${r.watched ? icon("star", 14) : ""}</a>`;
  };
  async function home() {
    try {
      const h = await api("/api/search/home");
      if (!ctx.active() || q.value.trim()) return;
      const recent = h?.recent || [], opened = h?.opened || [], trending = h?.trending || [];
      res.innerHTML = (recent.length ? `<section class="shelf"><div class="section"><h2>Недавние запросы</h2><button type="button" class="more" data-clear-recent>Очистить</button></div>
          <div class="chips">${recent.slice(0, 12).map((r) => `<button type="button" class="chip" data-phrase="${esc(r.q || r.query || r)}">${esc(r.q || r.query || r)}</button>`).join("")}</div></section>` : "")
        + (opened.length ? `<section class="shelf"><div class="section"><h2>Вы открывали</h2></div><div class="tile"><div class="list">${opened.slice(0, 8).map(row).join("")}</div></div></section>` : "")
        + (trending.length ? `<section class="shelf"><div class="section"><h2>Популярное</h2></div><div class="tile"><div class="list">${trending.slice(0, 10).map(row).join("")}</div></div></section>` : "")
        || empty("Ищите рынки и трейдеров", "Например: «выборы», «биткоин выше 100k», «трейдеры спорт».");
    } catch (e) { if (ctx.active()) errorRow(res, e, home); }
  }
  async function find() {
    const phrase = q.value.trim();
    ctx.setQuery({ q: phrase || null });
    if (!phrase) return home();
    const id = ++seq;
    res.innerHTML = sk(260);
    try {
      const r = await api(`/api/search?q=${encodeURIComponent(phrase)}`);
      if (!ctx.active() || id !== seq) return;
      const parts = GROUPS.map(([k, l]) => {
        const g = r?.groups?.[k];
        return g?.rows?.length ? `<section class="shelf"><div class="section"><h2>${l}</h2><span class="muted small">${g.total ?? g.rows.length}</span></div><div class="tile"><div class="list">${g.rows.slice(0, 10).map(row).join("")}</div></div></section>` : "";
      }).join("");
      const goRow = r?.go ? `<div class="tile"><div class="list"><a class="li" href="${appHref(r.go)}" data-go>${icon(r.go.startsWith("/traders/") ? "user" : "next", 18)}
          <span class="main"><b>${r.go.startsWith("/traders/") ? "Кошелёк " + esc(r.go.split("/")[2].slice(0, 6) + "…" + r.go.split("/")[2].slice(-4)) : "Открыть"}</b><small>${r.go.startsWith("/traders/") ? "Профиль, ставки и связанные кошельки — любой адрес Polymarket" : esc(r.go)}</small></span>${icon("next", 16)}</a></div></div>` : "";
      res.innerHTML = (r?.notes?.length ? `<div class="stale">${esc(r.notes.join(" · "))}</div>` : "") + goRow + (parts || (goRow ? "" : empty("Ничего не нашли", "Попробуйте другое слово, английское название или адрес кошелька 0x…")));
    } catch (e) { if (ctx.active() && id === seq) errorRow(res, e, find); }
  }
  q.addEventListener("input", () => { clearTimeout(timer); timer = setTimeout(find, 260); });
  q.addEventListener("keydown", async (e) => {
    if (e.key !== "Enter") return;
    clearTimeout(timer);
    const m = q.value.trim().match(/0x[0-9a-fA-F]{40}/);
    if (m) { ctx.go(`/traders/${m[0].toLowerCase()}`); return; }   // адрес — сразу в профиль
    find(); q.blur();
  });
  on(el, "click", "[data-clear]", () => { q.value = ""; find(); q.focus(); });
  on(el, "click", "[data-phrase]", (e, b) => { q.value = b.dataset.phrase; find(); });
  on(el, "click", "[data-clear-recent]", async () => { try { await api("/api/search/recent/clear", {}); home(); } catch (x) { tell(x.message); } });
  on(el, "click", "[data-visit]", (e, a) => { const [kind, key] = a.dataset.visit.split("|"); api("/api/search/visit", { kind, key, query: q.value.trim() }).catch(() => {}); });
  ctx.onDispose(() => clearTimeout(timer));
  if (q.value.trim()) find(); else home();
  setTimeout(() => q.focus({ preventScroll: true }), 120);
}
