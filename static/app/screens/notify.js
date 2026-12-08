// Уведомления (NotificationsScreen): «пока вас не было», группы по виду, переход по ссылке, скрыть свайпом/кнопкой.
import { api } from "../lib/api.js";
import { esc, ago, cleanNames } from "../lib/fmt.js";
import { sk, errorRow, empty, on, tell, offerOrCommit } from "../lib/ui.js";
import { icon } from "../lib/icons.js";
import { setUnread } from "../lib/state.js";
import { appHref } from "../main.js";

const KIND = { copy: ["Копии", "swap"], fill: ["Сделки", "check"], autopilot: ["Автопилот", "pilot"], system: ["Сервис", "warning"], price: ["Цены", "trend"], search: ["Поиск", "search"] };

export default async function notify(ctx) {
  ctx.title("Уведомления");
  const { el } = ctx;
  el.innerHTML = `<div class="head-row"><h1 class="h1">Уведомления</h1><button type="button" class="key white small" data-hideall>Скрыть все</button></div><div data-list>${sk(300)}</div>`;
  const host = el.querySelector("[data-list]");
  let rows = [];
  async function load() {
    try {
      const r = await api("/api/notifications");
      if (!ctx.active()) return;
      rows = r?.rows || [];
      const d = r?.digest;
      host.innerHTML = (d?.total ? `<div class="tile hero"><span class="muted small">Пока вас не было</span><div class="mid" style="margin:4px 0">${d.total} событий</div>
          <div class="small" style="color:var(--hero-muted)">${[["копий", d.copy], ["автопилот", d.autopilot]].filter(([, v]) => v).map(([l, v]) => `${l}: ${v}`).join(" · ")}</div></div>` : "")
        + (rows.length ? `<div class="tile"><div class="list">${rows.map((n) => {
          const [label, ic] = KIND[n.kind] || ["Событие", "bell"];
          return `<div class="li ${n.read ? "" : "unread"}" data-n="${n.id}"><span class="mic">${icon(ic, 17)}</span>
            ${n.link ? `<a class="main" href="${appHref(n.link)}">` : `<span class="main">`}<b style="white-space:normal">${esc(cleanNames(n.title))}</b>${n.body ? `<small style="white-space:normal">${esc(cleanNames(n.body))}</small>` : ""}<small>${label} · ${ago(n.at)}</small>${n.link ? "</a>" : "</span>"}
            <button type="button" class="key white small" data-hide aria-label="Скрыть">${icon("close", 14)}</button></div>`;
        }).join("")}</div></div>` : empty("Уведомлений нет", "Здесь появятся копии сделок, исполненные заявки и решения автопилота.", { ic: "bell" }));
      if (r?.unread) api("/api/notifications/read", {}).then(() => setUnread(0)).catch(() => {});
    } catch (e) { if (ctx.active()) errorRow(host, e, load); }
  }
  on(el, "click", "[data-hide]", (e, b) => {
    const li = b.closest("[data-n]");
    offerOrCommit("Уведомление скрыто", { apply: () => { li.hidden = true; }, revert: () => { li.hidden = false; },
      commit: () => api("/api/notifications/hide", { id: +li.dataset.n }).catch((x) => { li.hidden = false; tell(x.message); }) });
  });
  on(el, "click", "[data-hideall]", () => {
    const lis = [...host.querySelectorAll("[data-n]")];
    if (!lis.length) return;
    offerOrCommit("Все уведомления скрыты", { apply: () => lis.forEach((l) => { l.hidden = true; }), revert: () => lis.forEach((l) => { l.hidden = false; }),
      commit: async () => { for (const l of lis) await api("/api/notifications/hide", { id: +l.dataset.n }).catch(() => {}); load(); } });
  });
  await load();
  ctx.live(["notify"], () => load());
}
