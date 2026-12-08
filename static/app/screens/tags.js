// Все темы (TagsScreen.kt): поиск по названию, облако тем с числом событий.
import { api } from "../lib/api.js";
import { esc } from "../lib/fmt.js";
import { sk, errorRow, empty } from "../lib/ui.js";
import { icon } from "../lib/icons.js";
import { BASE } from "../main.js";

const RU = { politics: "Политика", crypto: "Крипто", sports: "Спорт", economy: "Экономика", tech: "Технологии", geopolitics: "Геополитика",
  culture: "Культура", elections: "Выборы", finance: "Финансы", business: "Бизнес", science: "Наука", "pop-culture": "Поп-культура", world: "Мир", ai: "ИИ" };

export default async function tags(ctx) {
  ctx.title("Темы");
  const { el } = ctx;
  el.innerHTML = `<h1 class="h1">Темы</h1>
    <label class="input-wrap"><input class="input" type="search" placeholder="Найти тему" aria-label="Найти тему" data-q></label>
    <div data-list>${sk(300)}</div>`;
  const host = el.querySelector("[data-list]"), q = el.querySelector("[data-q]");
  let seq = 0, timer = 0;
  async function load() {
    const id = ++seq;
    try {
      const r = await api(`/api/tags?q=${encodeURIComponent(q.value.trim())}`);
      if (!ctx.active() || id !== seq) return;
      const rows = (r?.rows || []).slice(0, 240);
      host.innerHTML = rows.length ? `<div class="tagcloud">${rows.map((t) => {
        const l = RU[t.slug] || t.label;
        return `<a class="chip" href="${BASE}/tags/${encodeURIComponent(t.slug)}?l=${encodeURIComponent(l)}">${esc(l)}${t.count ? ` <small>${t.count}</small>` : ""}</a>`;
      }).join("")}</div>` : empty("Ничего не нашли", "Попробуйте другое слово.");
    } catch (e) { if (ctx.active()) errorRow(host, e, load); }
  }
  q.addEventListener("input", () => { clearTimeout(timer); timer = setTimeout(load, 250); });
  ctx.onDispose(() => clearTimeout(timer));
  void icon;
  await load();
}
