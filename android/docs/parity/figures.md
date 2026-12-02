# Сверка чисел на сайте и Android

Обе платформы использовали один набор сохранённых фикстур для каждого сценария. Ниже приведены значения из уже проверенных состояний и поля, которые их определяют.

| Проверка | Исходные поля и расчёт | Мобильный сайт | Android |
|---|---|---:|---:|
| Портфель, «Все виртуальные счета» | `GET /api/accounts/summary`, сумма `accounts[].total` по уникальным `id`: 629,659905 + 199,798323 + 150 = 979,458228. | $979,46 | $979,46 |
| Итог автопилота за 7 дней | `GET /api/autopilot/summary`, `periods["7d"].total = −0,201677` с округлением до центов. | −$0,20 | −$0,20 |
| P/L трейдера за месяц | `GET /api/trader/pnl?window=1m`, последняя точка ряда `pnl` 309 279,331734 минус первая 306 743,053010 = 2 536,278724. Сумма округляется до целых долларов. | +$2 536 | +$2 536 |
| Предпросмотр покупки на $25 | `POST /api/quote`: `cost=25`, `shares=139,570616`, `fees=0,993854`, `avg≈0,172`, `to_win=139,570616`, `balance=104,52`. Множитель — `to_win / cost`. | 140 акций · $0,99 комиссия · $0,17 средняя цена · $139,57 выплата · ×5,58 · $104,52 свободно | 140 акций · $0,99 комиссия · $0,17 средняя цена · $139,57 выплата · ×5,58 · $104,52 свободно |

- Сводка счетов. [Фикстура](../../app/src/test/resources/fixtures/accounts.json) · [Сайт](portfolio/web-main.png) · [Android](portfolio/app-main.png)
- Семидневный итог. [Фикстура](../../app/src/test/resources/fixtures/ap_parity_summary.json) · [Сайт](autopilot/web-overview-7d.png) · [Android](autopilot/app-overview-7d.png)
- Месячный P/L. [Отчёт о профиле](trader.md#сколько-трейдер-заработал-за-месяц) · [Сайт](trader/web-returns.png) · [Android](trader/device-final-month.png)
- Предпросмотр покупки. [Фикстура](../../app/src/test/resources/fixtures/quote.json) · [Сайт](event/web-ticket-preview.png) · [Android](event/app-ticket-preview.png) · [Журнал тестового запроса](event/device-actions.json)
