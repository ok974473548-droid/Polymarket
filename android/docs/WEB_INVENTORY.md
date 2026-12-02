# Перечень всего, что есть на сайте (собран из кода `static/js`)

Собран скриптом по исходникам сайта 1.48.2. Это **минимальный** список: каждую строку надо найти в приложении или сделать.
Открывай файл сайта рядом и проверяй глазами — скрипт видит вызовы, но не каждую мелочь внутри них.

Всего пунктов: **547**.

Из 547 строк **526 подтверждены**, **12 не требуют отдельного действия в APK**, **1 имеет согласованное отличие**, **8 открыты**.

| Открытые строки | Количество | Причина |
|---|---:|---|
| Виброотклик и биометрия | 8 | На эмуляторе проверены события приложения, рисунки импульсов и работа с тестовым провайдером. Физический отклик требует телефона. |


Отметка `[—]` означает, что строка не требует отдельного элемента в приложении. Для девяти таких строк проверены ссылки в исходниках и доступные пользователю действия в Chromium на телефоне и настольном экране. Ещё три строки относятся к установочной подсказке браузера и к получению ключа VAPID. [PWA](parity/pwa.md) · [Сценарий сверки](../../research/ui_audit/unapplied-parity.cjs)

Отметка `[≈]` означает согласованное отличие. Владелец выбрал фоновый опрос Android для доставки уведомлений. На эмуляторе подтверждены получение новой записи и переход из системной шторки по ссылке. [Журнал Android](parity/pwa-android-device.json)

Отметка `[x]` означает, что реализация проверена. На ранних этапах подтверждением служили пары снимков. С раздела криптораунда по просьбе владельца достаточно функциональных проверок. Рядом с пунктом указаны код и подтверждение.


Отчёты по разделам содержат ссылки на Kotlin-код и описывают проверки. Для действий с записью данных использовался тестовый сервер.

- [Главная](parity/home.md), [карточки рынков](parity/cards.md), [скринер](parity/browse.md), [поиск](parity/search.md) и [командная палитра](parity/palette.md).
- [Автопилот](parity/autopilot.md), [портфель](parity/portfolio.md), [событие](parity/event.md), [рейтинг трейдеров](parity/traders.md), [профиль трейдера](parity/trader.md) и [копирование сделок](parity/copy.md).
- [Навигация и сессия](parity/layout.md), [общие жесты](parity/nav-shared.md), [настройки](parity/settings.md), [управление пользователями](parity/admin.md) и [справочник API](parity/api.md).
- [Сверка четырёх сумм на сайте и Android](parity/figures.md) охватывает капитал счетов, итог автопилота за 7 дней, месячный P/L трейдера и предпросмотр покупки на $25.

## `static/js/pages/admin.js`

Роли, действия, регистрация и сверка снимков описаны в [отчёте о пользователях и приглашениях](parity/admin.md).

**Механизмы интерфейса**

- [x] окно подтверждения — `confirmBox()` — [AdminPage.kt](../app/src/main/java/com/kontur/market/AdminPage.kt), [сайт](parity/admin/web-block.png) и [Android](parity/admin/app-block.png).
- [x] пустое состояние с рисунком — `emptyBox()` — [AdminPage.kt](../app/src/main/java/com/kontur/market/AdminPage.kt), [сайт](parity/admin/web-empty-users.png) и [Android](parity/admin/app-empty-users.png).
- [x] ошибка с «Повторить» — `errorBox()` — обе карточки сайта передают `false` и выводят текст ошибки. [AdminPage.kt](../app/src/main/java/com/kontur/market/AdminPage.kt) воспроизводит этот режим для обоих списков. [Сайт](parity/admin/web-error.png) · [Android](parity/admin/app-error.png).
- [x] окно/шторка (modal, на телефоне — шторка снизу) — `modal()` — [AdminInvitations.kt](../app/src/main/java/com/kontur/market/AdminInvitations.kt), [сайт](parity/admin/web-invite.png) и [Android](parity/admin/app-invite.png).

**Элементы ввода**

- [x] выпадающий список — [AdminInvitations.kt](../app/src/main/java/com/kontur/market/AdminInvitations.kt), [сайт](parity/admin/web-invite-options.png) и [Android](parity/admin/app-invite-options.png).

**Окна и шторки**

- [x] «Заблокировать ${bl.dataset.name}?» — [AdminPage.kt](../app/src/main/java/com/kontur/market/AdminPage.kt), [сайт](parity/admin/web-block.png) и [Android](parity/admin/app-block.png).
- [x] «Отозвать приглашение?» — [AdminPage.kt](../app/src/main/java/com/kontur/market/AdminPage.kt), [сайт](parity/admin/web-revoke.png) и [Android](parity/admin/app-revoke.png).
- [x] «Пригласить человека» — [AdminInvitations.kt](../app/src/main/java/com/kontur/market/AdminInvitations.kt), [сайт](parity/admin/web-invite.png) и [Android](parity/admin/app-invite.png).
- [x] «Удалить ${del.dataset.name}?» — [AdminPage.kt](../app/src/main/java/com/kontur/market/AdminPage.kt), [сайт](parity/admin/web-delete.png) и [Android](parity/admin/app-delete.png).

**Кнопки (подписи)**

- [x] «Отозвать» — [AdminPage.kt](../app/src/main/java/com/kontur/market/AdminPage.kt), [сайт](parity/admin/web-revoke.png) и [Android](parity/admin/app-revoke.png).
- [x] «Пригласить» — [AdminInvitations.kt](../app/src/main/java/com/kontur/market/AdminInvitations.kt), [сайт](parity/admin/web-invite.png) и [Android](parity/admin/app-invite.png).
- [x] «Скопировать» — [AdminInvitations.kt](../app/src/main/java/com/kontur/market/AdminInvitations.kt), [сайт](parity/admin/web-copied.png) и [Android](parity/admin/app-copied.png).
- [x] «Создать аккаунт и войти» — [AdminInvitations.kt](../app/src/main/java/com/kontur/market/AdminInvitations.kt), [сайт](parity/admin/web-join.png) и [Android](parity/admin/app-join.png).
- [x] «Создать ссылку» — [AdminInvitations.kt](../app/src/main/java/com/kontur/market/AdminInvitations.kt), [сайт](parity/admin/web-invite-days.png) и [Android](parity/admin/app-invite-days.png).
- [x] «У меня есть аккаунт — войти» — [AdminInvitations.kt](../app/src/main/java/com/kontur/market/AdminInvitations.kt), [сайт](parity/admin/web-invalid.png) и [Android](parity/admin/app-invalid.png).

**Данные с сервера**

- [x] `/api/admin/invite` — [AdminInvitations.kt](../app/src/main/java/com/kontur/market/AdminInvitations.kt), [сайт](parity/admin/web-invite-link.png) и [Android](parity/admin/app-invite-link.png).
- [x] `/api/admin/invite/revoke` — [AdminPage.kt](../app/src/main/java/com/kontur/market/AdminPage.kt), [сайт](parity/admin/web-revoked.png) и [Android](parity/admin/app-revoked.png).
- [x] `/api/admin/invites` — [AdminPage.kt](../app/src/main/java/com/kontur/market/AdminPage.kt), [сайт](parity/admin/web-main.png) и [Android](parity/admin/app-main.png).
- [x] `/api/admin/user/block` — [AdminPage.kt](../app/src/main/java/com/kontur/market/AdminPage.kt), [сайт](parity/admin/web-blocked.png) и [Android](parity/admin/app-blocked.png).
- [x] `/api/admin/user/delete` — [AdminPage.kt](../app/src/main/java/com/kontur/market/AdminPage.kt), [сайт](parity/admin/web-deleted.png) и [Android](parity/admin/app-deleted.png).
- [x] `/api/admin/users` — [AdminPage.kt](../app/src/main/java/com/kontur/market/AdminPage.kt), [сайт](parity/admin/web-users.png) и [Android](parity/admin/app-users.png).
- [x] `/api/auth/invite` — [AdminInvitations.kt](../app/src/main/java/com/kontur/market/AdminInvitations.kt), [сайт](parity/admin/web-invalid.png) и [Android](parity/admin/app-invalid.png).
- [x] `/api/auth/register` — [AdminInvitations.kt](../app/src/main/java/com/kontur/market/AdminInvitations.kt), [сайт](parity/admin/web-join-rejected.png) и [Android](parity/admin/app-join-rejected.png).


## `static/js/pages/api.js`

Полный каталог, результаты запросов, проверка на эмуляторе и отличия описаны в [отчёте о справочнике API](parity/api.md).

**Кнопки (подписи)**

- [x] «Попробовать» — [ApiGuide.kt](../app/src/main/java/com/kontur/market/ApiGuide.kt), [сайт](parity/api/web-actions.png), [Android](parity/api/app-actions.png) и [ответ на эмуляторе](parity/api/device-result.png).

## `static/js/pages/autopilot-history.js`

**Механизмы интерфейса**

- [x] таблица движения денег — `activityTable()` — [`AutopilotHistory.kt`](../app/src/main/java/com/kontur/market/AutopilotHistory.kt), [сайт](parity/autopilot/web-copies.png) и [Android](parity/autopilot/app-copies.png).
- [x] таблица ставок — `betsTable()` — [`AutopilotHistory.kt`](../app/src/main/java/com/kontur/market/AutopilotHistory.kt), [сайт](parity/autopilot/web-bets-open.png) и [Android](parity/autopilot/app-bets-open.png).
- [x] пустое состояние с рисунком — `emptyBox()` — [`AutopilotHistory.kt`](../app/src/main/java/com/kontur/market/AutopilotHistory.kt), [сайт](parity/autopilot/web-bets-empty.png) и [Android](parity/autopilot/app-bets-empty.png).
- [x] ошибка с «Повторить» — `errorBox()` — [`AutopilotHistory.kt`](../app/src/main/java/com/kontur/market/AutopilotHistory.kt), [сайт](parity/autopilot/web-bets-error.png) и [Android](parity/autopilot/app-bets-error.png). Вложенный вызов сайта передаёт false, поэтому выводится ошибка без кнопки «Повторить».

**Кнопки (подписи)**

- [x] «Изменить в настройках» — [`AutopilotHistory.kt`](../app/src/main/java/com/kontur/market/AutopilotHistory.kt), [сайт](parity/autopilot/web-copies-skipped-details.png) и [Android](parity/autopilot/app-copies-skipped-details.png).
- [x] «Пересчитать» — [`AutopilotHistory.kt`](../app/src/main/java/com/kontur/market/AutopilotHistory.kt), [сайт](parity/autopilot/web-rules-backtest.png) и [Android](parity/autopilot/app-rules-backtest.png).

**Данные с сервера**

- [x] `/api/autopilot/backtest` — [`AutopilotHistory.kt`](../app/src/main/java/com/kontur/market/AutopilotHistory.kt), [сайт](parity/autopilot/web-rules-backtest.png) и [Android](parity/autopilot/app-rules-backtest.png). В кадре показан результат GET. POST пересчёта остаётся на проверке на устройстве.
- [x] `/api/autopilot/bets` — [`AutopilotHistory.kt`](../app/src/main/java/com/kontur/market/AutopilotHistory.kt), [сайт](parity/autopilot/web-bets-open.png) и [Android](parity/autopilot/app-bets-open.png).
- [x] `/api/autopilot/events` — [`AutopilotHistory.kt`](../app/src/main/java/com/kontur/market/AutopilotHistory.kt), [сайт](parity/autopilot/web-copies.png) и [Android](parity/autopilot/app-copies.png).

## `static/js/pages/autopilot-player.js`

**Механизмы интерфейса**

- [x] окно подтверждения — `confirmBox()` — [`AutopilotPlayer.kt`](../app/src/main/java/com/kontur/market/AutopilotPlayer.kt), [сайт](parity/autopilot/web-team-retired-restore.png) и [Android](parity/autopilot/app-team-retired-restore.png).
- [x] ошибка с «Повторить» — `errorBox()` — [`AutopilotPlayer.kt`](../app/src/main/java/com/kontur/market/AutopilotPlayer.kt), [сайт](parity/autopilot/web-team-player-error.png) и [Android](parity/autopilot/app-team-player-error.png). Шторка оценки использует вариант ошибки без повтора.
- [x] защита от двойной отправки — `guardSubmit()` — [`AutopilotMoney.kt`](../app/src/main/java/com/kontur/market/AutopilotMoney.kt), [сайт](parity/autopilot/web-money-deposit.png) и [Android](parity/autopilot/app-money-deposit.png). В тесте эмулятора два нажатия отправили один POST.
- [x] подтверждение удержанием — `holdConfirm()` — [`AutopilotMoney.kt`](../app/src/main/java/com/kontur/market/AutopilotMoney.kt), [сайт](parity/autopilot/web-money-withdraw-hold.png) и [Android](parity/autopilot/app-money-withdraw-hold.png).
- [x] окно/шторка (modal, на телефоне — шторка снизу) — `modal()` — [`AutopilotPlayer.kt`](../app/src/main/java/com/kontur/market/AutopilotPlayer.kt), [сайт](parity/autopilot/web-team-player-half.png) и [Android](parity/autopilot/app-team-player-half.png).

**Живые элементы разметки**

- [x] подробности под строкой — `data-detail` — [`AutopilotPlayer.kt`](../app/src/main/java/com/kontur/market/AutopilotPlayer.kt), [сайт](parity/autopilot/web-team-player-half.png) и [Android](parity/autopilot/app-team-player-half.png).

**Элементы ввода**

- [x] выпадающий список — [`ui/NbSelect.kt`](../app/src/main/java/com/kontur/market/ui/NbSelect.kt), [сайт](parity/autopilot/web-enable-count-open.png) и [Android](parity/autopilot/app-enable-count-open.png). На отдельных кадрах виден выбор 8 и 12 игроков.
- [x] переключатели — [`AutopilotMoney.kt`](../app/src/main/java/com/kontur/market/AutopilotMoney.kt), [сайт](parity/autopilot/web-money-deposit.png) и [Android](parity/autopilot/app-money-deposit.png).

**Окна и шторки**

- [x] «Включить автопилот» — [`AutopilotMoney.kt`](../app/src/main/java/com/kontur/market/AutopilotMoney.kt), [сайт](parity/autopilot/web-enable.png) и [Android](parity/autopilot/app-enable.png).
- [x] «Деньги автопилота» — [`AutopilotMoney.kt`](../app/src/main/java/com/kontur/market/AutopilotMoney.kt), [сайт](parity/autopilot/web-money-transfer.png) и [Android](parity/autopilot/app-money-transfer.png).
- [x] «Оценка игрока» — [`AutopilotPlayer.kt`](../app/src/main/java/com/kontur/market/AutopilotPlayer.kt), [сайт](parity/autopilot/web-team-player-half.png) и [Android](parity/autopilot/app-team-player-half.png).

**Кнопки (подписи)**

- [x] «Вернуть в состав» — [`AutopilotPlayer.kt`](../app/src/main/java/com/kontur/market/AutopilotPlayer.kt), [сайт](parity/autopilot/web-team-retired-restore.png) и [Android](parity/autopilot/app-team-retired-restore.png).
- [x] «Включить» — [`AutopilotMoney.kt`](../app/src/main/java/com/kontur/market/AutopilotMoney.kt), [сайт](parity/autopilot/web-enable.png) и [Android](parity/autopilot/app-enable.png).
- [x] «Включить автопилот» — [`AutopilotMoney.kt`](../app/src/main/java/com/kontur/market/AutopilotMoney.kt), [сайт](parity/autopilot/web-intro.png) и [Android](parity/autopilot/app-intro.png).
- [x] «Вывести» — [`AutopilotMoney.kt`](../app/src/main/java/com/kontur/market/AutopilotMoney.kt), [сайт](parity/autopilot/web-money-withdraw.png) и [Android](parity/autopilot/app-money-withdraw.png).
- [x] «Закрыть» — [`AutopilotPlayer.kt`](../app/src/main/java/com/kontur/market/AutopilotPlayer.kt), [сайт](parity/autopilot/web-team-player-full.png) и [Android](parity/autopilot/app-team-player-full.png).
- [x] «На скамейку» — [`AutopilotTeam.kt`](../app/src/main/java/com/kontur/market/AutopilotTeam.kt), [сайт](parity/autopilot/web-team-candidates-near.png) и [Android](parity/autopilot/app-team-candidates-near.png).
- [x] «Пересмотреть базу риска игрока» — [`AutopilotPlayer.kt`](../app/src/main/java/com/kontur/market/AutopilotPlayer.kt), [сайт](parity/autopilot/web-team-player-risk-reset.png) и [Android](parity/autopilot/app-team-player-risk-reset.png).
- [x] «Пополнить» — [`AutopilotMoney.kt`](../app/src/main/java/com/kontur/market/AutopilotMoney.kt), [сайт](parity/autopilot/web-money-transfer.png) и [Android](parity/autopilot/app-money-transfer.png).

**Данные с сервера**

- [x] `/api/account/deposit` — [`AutopilotMoney.kt`](../app/src/main/java/com/kontur/market/AutopilotMoney.kt), [сайт](parity/autopilot/web-money-deposit.png) и [Android](parity/autopilot/app-money-deposit.png). Эмулятор отправил один POST с id 2 и amount 100 на локальное API.
- [x] `/api/account/transfer` — Контракт `id` и `amount`, списание с основного и рост баланса автопилота проверены через реальные HTTP-обработчики на локальной БД. [Проверка команд](parity/autopilot.md#команды-и-серверные-эффекты).
- [x] `/api/account/withdraw` — Списание свободной суммы с автопилота, возврат на основной и отказ при недостатке проверены через HTTP на локальной БД. [Проверка команд](parity/autopilot.md#команды-и-серверные-эффекты).
- [x] `/api/autopilot/action` — Реальный HTTP-обработчик проверен для скамейки, повторного добавления и возврата при свободном и заполненном составе. [Проверка команд](parity/autopilot.md#команды-и-серверные-эффекты).
- [x] `/api/autopilot/decisions` — [`AutopilotPlayer.kt`](../app/src/main/java/com/kontur/market/AutopilotPlayer.kt), [сайт](parity/autopilot/web-team-player-history.png) и [Android](parity/autopilot/app-team-player-history.png).
- [x] `/api/autopilot/enable` — Первый запуск после настройки состава создаёт отдельный счёт, зачисляет бюджет и меняет `enabled`. Проверено через HTTP на локальной БД. [Проверка команд](parity/autopilot.md#команды-и-серверные-эффекты).
- [x] `/api/autopilot/player` — [`AutopilotPlayer.kt`](../app/src/main/java/com/kontur/market/AutopilotPlayer.kt), [сайт](parity/autopilot/web-team-player-full.png) и [Android](parity/autopilot/app-team-player-full.png).
- [x] `/api/autopilot/settings` — Запись размера состава предшествует созданию счёта, число сохраняется после запуска. Проверено через HTTP на локальной БД. [Проверка команд](parity/autopilot.md#команды-и-серверные-эффекты).

## `static/js/pages/autopilot-settings-dialog.js`

**Механизмы интерфейса**

- [x] окно подтверждения — `confirmBox()` — [`RuleEditor.kt`](../app/src/main/java/com/kontur/market/RuleEditor.kt), [сайт](parity/autopilot/web-settings-discard.png) и [Android](parity/autopilot/app-settings-discard.png).
- [—] подсказка «?» — `hint()` — Редактор выводит описания рядом с полями. Импорт `core.hint` не используется, а вызов `hint(draft[key], d)` форматирует суммы функцией из `MONEY_HINTS`. Кнопка «?» здесь недоступна. [Исходник](../../static/js/pages/autopilot-settings-dialog.js#L244).
- [x] окно/шторка (modal, на телефоне — шторка снизу) — `modal()` — [`RuleEditor.kt`](../app/src/main/java/com/kontur/market/RuleEditor.kt), [сайт](parity/autopilot/web-settings-half.png) и [Android](parity/autopilot/app-settings-half.png).

**Живые элементы разметки**

- [x] ползунок — `data-slider-for` — [`RuleFields.kt`](../app/src/main/java/com/kontur/market/RuleFields.kt), [сайт](parity/autopilot/web-settings-group-capital.png) и [Android](parity/autopilot/app-settings-group-capital.png).

**Элементы ввода**

- [x] ползунок (range) — [`RuleFields.kt`](../app/src/main/java/com/kontur/market/RuleFields.kt), [сайт](parity/autopilot/web-settings-group-capital.png) и [Android](parity/autopilot/app-settings-group-capital.png).
- [x] выпадающий список — [`RuleFields.kt`](../app/src/main/java/com/kontur/market/RuleFields.kt), [сайт](parity/autopilot/web-settings-dropdown.png) и [Android](parity/autopilot/app-settings-dropdown.png).
- [x] переключатели — [`RuleFields.kt`](../app/src/main/java/com/kontur/market/RuleFields.kt), [сайт](parity/autopilot/web-settings-switch-off.png) и [Android](parity/autopilot/app-settings-switch-off.png).

**Окна и шторки**

- [x] «Закрыть без сохранения?» — [`RuleEditor.kt`](../app/src/main/java/com/kontur/market/RuleEditor.kt), [сайт](parity/autopilot/web-settings-discard.png) и [Android](parity/autopilot/app-settings-discard.png).
- [x] «Настройки автопилота» — [`RuleEditor.kt`](../app/src/main/java/com/kontur/market/RuleEditor.kt), [сайт](parity/autopilot/web-settings-full.png) и [Android](parity/autopilot/app-settings-full.png).

**Кнопки (подписи)**

- [x] «Все параметры» — [`RuleEditor.kt`](../app/src/main/java/com/kontur/market/RuleEditor.kt), [сайт](parity/autopilot/web-settings-all.png) и [Android](parity/autopilot/app-settings-all.png).
- [x] «Основные» — [`RuleEditor.kt`](../app/src/main/java/com/kontur/market/RuleEditor.kt), [сайт](parity/autopilot/web-settings-half.png) и [Android](parity/autopilot/app-settings-half.png).
- [x] «Отмена» — [`RuleEditor.kt`](../app/src/main/java/com/kontur/market/RuleEditor.kt), [сайт](parity/autopilot/web-settings-discard.png) и [Android](parity/autopilot/app-settings-discard.png).
- [x] «По умолчанию» — [`RuleEditor.kt`](../app/src/main/java/com/kontur/market/RuleEditor.kt), [сайт](parity/autopilot/web-settings-full.png) и [Android](parity/autopilot/app-settings-full.png).
- [x] «Сохранить» — [`RuleEditor.kt`](../app/src/main/java/com/kontur/market/RuleEditor.kt), [сайт](parity/autopilot/web-settings-full.png) и [Android](parity/autopilot/app-settings-full.png).

**Данные с сервера**

- [x] `/api/autopilot/settings` — [`RuleEditor.kt`](../app/src/main/java/com/kontur/market/RuleEditor.kt), [сайт](parity/autopilot/web-settings-slider.png) и [Android](parity/autopilot/app-settings-slider.png). Эмулятор подтвердил один POST только с изменённым `active_count` и сброс без POST.

## `static/js/pages/autopilot-team.js`

**Механизмы интерфейса**

- [x] пустое состояние с рисунком — `emptyBox()` — [`AutopilotTeam.kt`](../app/src/main/java/com/kontur/market/AutopilotTeam.kt), [сайт](parity/autopilot/web-team-roster-empty.png) и [Android](parity/autopilot/app-team-roster-empty.png).
- [x] ошибка с «Повторить» — `errorBox()` — [`AutopilotTeam.kt`](../app/src/main/java/com/kontur/market/AutopilotTeam.kt), [сайт](parity/autopilot/web-team-candidates-error.png) и [Android](parity/autopilot/app-team-candidates-error.png). Вкладка кандидатов использует вариант ошибки без повтора.
- [x] защита от двойной отправки — `guardSubmit()` — [`AutopilotTeam.kt`](../app/src/main/java/com/kontur/market/AutopilotTeam.kt), [сайт](parity/autopilot/web-team-address-pending.png) и [Android](parity/autopilot/app-team-address-pending.png). Тест фальшивого API подтверждает один запрос с адресом и действием bench.
- [x] свайп строки с действием — `swipeRows()` — [`AutopilotTeam.kt`](../app/src/main/java/com/kontur/market/AutopilotTeam.kt), [сайт](parity/autopilot/web-team-roster-swipe-left.png) и [Android](parity/autopilot/app-team-roster-swipe-left.png).

**Живые элементы разметки**

- [x] подробности под строкой — `data-detail` — [`AutopilotTeam.kt`](../app/src/main/java/com/kontur/market/AutopilotTeam.kt), [сайт](parity/autopilot/web-team-player-half.png) и [Android](parity/autopilot/app-team-player-half.png).
- [x] подсказка при наведении — `data-tip` — [`AutopilotTeam.kt`](../app/src/main/java/com/kontur/market/AutopilotTeam.kt), [сайт](parity/autopilot/web-team-candidate-tooltip.png) и [Android](parity/autopilot/app-team-candidate-tooltip.png).

**Элементы ввода**

- [x] раскрывающийся блок (details) — [`AutopilotTeam.kt`](../app/src/main/java/com/kontur/market/AutopilotTeam.kt), [сайт](parity/autopilot/web-team-roster-expanded.png) и [Android](parity/autopilot/app-team-roster-expanded.png).
- [x] переключатели — [`AutopilotTeam.kt`](../app/src/main/java/com/kontur/market/AutopilotTeam.kt), [сайт](parity/autopilot/web-team-candidates-unfiltered.png) и [Android](parity/autopilot/app-team-candidates-unfiltered.png).

**Кнопки (подписи)**

- [x] «База риска» — [`AutopilotTeam.kt`](../app/src/main/java/com/kontur/market/AutopilotTeam.kt), [сайт](parity/autopilot/web-team-roster-risk-expanded.png) и [Android](parity/autopilot/app-team-roster-risk-expanded.png).
- [x] «В состав» — [`AutopilotTeam.kt`](../app/src/main/java/com/kontur/market/AutopilotTeam.kt), [сайт](parity/autopilot/web-team-roster-swipe-left.png) и [Android](parity/autopilot/app-team-roster-swipe-left.png).
- [x] «В состав сейчас» — [`AutopilotTeam.kt`](../app/src/main/java/com/kontur/market/AutopilotTeam.kt), [сайт](parity/autopilot/web-team-bench-promote.png) и [Android](parity/autopilot/app-team-bench-promote.png).
- [x] «Вернуть» — [`AutopilotTeam.kt`](../app/src/main/java/com/kontur/market/AutopilotTeam.kt), [сайт](parity/autopilot/web-team-retired-restore.png) и [Android](parity/autopilot/app-team-retired-restore.png).
- [x] «Заменить» — [`AutopilotTeam.kt`](../app/src/main/java/com/kontur/market/AutopilotTeam.kt), [сайт](parity/autopilot/web-team-roster-replace.png) и [Android](parity/autopilot/app-team-roster-replace.png).
- [x] «Исключить» — [`AutopilotTeam.kt`](../app/src/main/java/com/kontur/market/AutopilotTeam.kt), [сайт](parity/autopilot/web-team-roster-ban.png) и [Android](parity/autopilot/app-team-roster-ban.png).
- [x] «На скамейку» — [`AutopilotTeam.kt`](../app/src/main/java/com/kontur/market/AutopilotTeam.kt), [сайт](parity/autopilot/web-team-candidates-near.png) и [Android](parity/autopilot/app-team-candidates-near.png).
- [x] «Подробнее» — [`AutopilotTeam.kt`](../app/src/main/java/com/kontur/market/AutopilotTeam.kt), [сайт](parity/autopilot/web-team-roster-expanded.png) и [Android](parity/autopilot/app-team-roster-expanded.png).
- [x] «Почему выбран» — [`AutopilotTeam.kt`](../app/src/main/java/com/kontur/market/AutopilotTeam.kt), [сайт](parity/autopilot/web-team-roster-expanded.png) и [Android](parity/autopilot/app-team-roster-expanded.png).
- [x] «Снять запрет» — [`AutopilotTeam.kt`](../app/src/main/java/com/kontur/market/AutopilotTeam.kt), [сайт](parity/autopilot/web-team-banned.png) и [Android](parity/autopilot/app-team-banned.png).
- [x] «Убрать» — [`AutopilotTeam.kt`](../app/src/main/java/com/kontur/market/AutopilotTeam.kt), [сайт](parity/autopilot/web-team-bench-remove.png) и [Android](parity/autopilot/app-team-bench-remove.png).

**Данные с сервера**

- [x] `/api/autopilot/action` — [`AutopilotTeam.kt`](../app/src/main/java/com/kontur/market/AutopilotTeam.kt), [сайт](parity/autopilot/web-team-address-pending.png) и [Android](parity/autopilot/app-team-address-pending.png). Тест фальшивого API подтверждает запрос bench и ответ. Остальные действия проверены на уровне шторок.
- [x] `/api/autopilot/candidates` — [`AutopilotTeam.kt`](../app/src/main/java/com/kontur/market/AutopilotTeam.kt), [сайт](parity/autopilot/web-team-candidates-search.png) и [Android](parity/autopilot/app-team-candidates-search.png).

## `static/js/pages/autopilot-ui.js`

**Механизмы интерфейса**

- [x] подсказка «?» — `hint()` — [`ui/NbTooltip.kt`](../app/src/main/java/com/kontur/market/ui/NbTooltip.kt), [сайт](parity/autopilot/web-overview-hint.png) и [Android](parity/autopilot/app-overview-hint.png).
- [x] «назад» закрывает слой — `pushLayer()` — [`AutopilotTicket.kt`](../app/src/main/java/com/kontur/market/AutopilotTicket.kt), [сайт](parity/autopilot/web-overview-bet-sheet.png) и [Android](parity/autopilot/app-overview-bet-sheet.png). Системная кнопка «Назад» вернула раскрытую стопку на эмуляторе.
- [x] шторка закрывается свайпом вниз — `sheetSwipe()` — [`ui/NbSheet.kt`](../app/src/main/java/com/kontur/market/ui/NbSheet.kt), [сайт](parity/autopilot/web-overview-bet-sheet.png) и [Android](parity/autopilot/app-overview-bet-sheet.png). Свайп вниз из тела билета вернул ту же стопку на эмуляторе.

**Живые элементы разметки**

- [x] живая капсула — `data-cap` — [`AutopilotCapsule.kt`](../app/src/main/java/com/kontur/market/AutopilotCapsule.kt), [сайт](parity/autopilot/web-overview-capsule.png) и [Android](parity/autopilot/app-overview-capsule.png).
- [x] подробности под строкой — `data-detail` — [`AutopilotJournal.kt`](../app/src/main/java/com/kontur/market/AutopilotJournal.kt), [сайт](parity/autopilot/web-journal-expanded.png) и [Android](parity/autopilot/app-journal-expanded.png).
- [x] сжатая шапка с суммой — `data-head-figure` — [`AutopilotChrome.kt`](../app/src/main/java/com/kontur/market/AutopilotChrome.kt), [сайт](parity/autopilot/web-risk-capsule.png) и [Android](parity/autopilot/app-risk-capsule.png). Положение верхней капсулы видно после прокрутки.
- [x] цифры-барабаны — `data-roll` — [RollText](../app/src/main/java/com/kontur/market/ui/RollText.kt) выводит серверную сумму. Проверены короткий переход 9→0, обратный 0→9 и равные расстояния. Длительность анимации задана кодом. [Функциональный тест](../app/src/test/java/com/kontur/market/SiteMotionParityTest.kt) · [Сверенные суммы](parity/figures.md).
- [x] скраббер — `data-scrub` — [`AutopilotScreen.kt`](../app/src/main/java/com/kontur/market/AutopilotScreen.kt), [сайт](parity/autopilot/web-overview-1d.png) и [Android](parity/autopilot/app-overview-1d.png). Отпускание пальца выбрало период, ACTION_CANCEL сохранил прежний.
- [x] подсказка при наведении — `data-tip` — Chromium и Compose подтвердили наведение, скрытие при уходе указателя и повторное открытие тапом по столбцу задержки копий. [Код](../app/src/main/java/com/kontur/market/AutopilotHistory.kt) · [Отчёт](parity/autopilot.md#проверка).

**Элементы ввода**

- [x] раскрывающийся блок (details) — [`AutopilotJournal.kt`](../app/src/main/java/com/kontur/market/AutopilotJournal.kt), [сайт](parity/autopilot/web-journal-expanded.png) и [Android](parity/autopilot/app-journal-expanded.png).
- [x] переключатели — [`AutopilotPage.kt`](../app/src/main/java/com/kontur/market/AutopilotPage.kt), [сайт](parity/autopilot/web-overview.png) и [Android](parity/autopilot/app-overview.png).

**Кнопки (подписи)**

- [x] «На скамейку» — [`AutopilotTeam.kt`](../app/src/main/java/com/kontur/market/AutopilotTeam.kt), [сайт](parity/autopilot/web-team-candidates-near.png) и [Android](parity/autopilot/app-team-candidates-near.png).
- [x] «Почему так» — [`AutopilotJournal.kt`](../app/src/main/java/com/kontur/market/AutopilotJournal.kt), [сайт](parity/autopilot/web-journal-expanded.png) и [Android](parity/autopilot/app-journal-expanded.png).
- [x] «Свернуть стопку» — [`AutopilotScreen.kt`](../app/src/main/java/com/kontur/market/AutopilotScreen.kt), [сайт](parity/autopilot/web-overview-bet-fan.png) и [Android](parity/autopilot/app-overview-bet-fan.png).

**Данные с сервера**

- [x] `/api/autopilot/candidates` — [`AutopilotTeam.kt`](../app/src/main/java/com/kontur/market/AutopilotTeam.kt), [сайт](parity/autopilot/web-team-candidates-near.png) и [Android](parity/autopilot/app-team-candidates-near.png).
- [x] `/api/prices` — [`AutopilotTicket.kt`](../app/src/main/java/com/kontur/market/AutopilotTicket.kt), [сайт](parity/autopilot/web-overview-bet-sheet.png) и [Android](parity/autopilot/app-overview-bet-sheet.png).

## `static/js/pages/autopilot.js`

**Механизмы интерфейса**

- [x] окно подтверждения — `confirmBox()` — [`AutopilotPage.kt`](../app/src/main/java/com/kontur/market/AutopilotPage.kt), [сайт](parity/autopilot/web-risk-reset.png) и [Android](parity/autopilot/app-risk-reset.png).
- [x] ошибка с «Повторить» — `errorBox()` — [`AutopilotPage.kt`](../app/src/main/java/com/kontur/market/AutopilotPage.kt), [сайт](parity/autopilot/web-error.png) и [Android](parity/autopilot/app-error.png).
- [x] подсказка «?» — `hint()` — [`ui/NbTooltip.kt`](../app/src/main/java/com/kontur/market/ui/NbTooltip.kt), [сайт](parity/autopilot/web-overview-drawdown-hint.png) и [Android](parity/autopilot/app-overview-drawdown-hint.png).
- [x] удержание кнопки — `holdTo()` — [`ui/HoldToAction.kt`](../app/src/main/java/com/kontur/market/ui/HoldToAction.kt), [сайт](parity/autopilot/web-pause-hold.png) и [Android](parity/autopilot/app-pause-hold.png). Удержание кнопки «Пауза» на эмуляторе открыло окно без POST.
- [x] окно/шторка (modal, на телефоне — шторка снизу) — `modal()` — [`AutopilotPage.kt`](../app/src/main/java/com/kontur/market/AutopilotPage.kt), [сайт](parity/autopilot/web-pause.png) и [Android](parity/autopilot/app-pause.png).
- [x] панель действий над доком — `toolbar()` — [`AutopilotChrome.kt`](../app/src/main/java/com/kontur/market/AutopilotChrome.kt), [сайт](parity/autopilot/web-risk-capsule.png) и [Android](parity/autopilot/app-risk-capsule.png). Панель действий снята вместе с доком.

**Живые элементы разметки**

- [x] свайп вкладок — `data-swipe-pane` — [`AutopilotPage.kt`](../app/src/main/java/com/kontur/market/AutopilotPage.kt), [сайт](parity/autopilot/web-overview.png) и [Android](parity/autopilot/app-overview.png). Эмулятор подтвердил переключение вне графика и блокировку свайпа на графике.
- [x] свайп вкладок — `data-swipe-tabs` — В Chromium и Compose протягивание ленты сделало пункт «Правила» видимым. Раздел сменился после тапа. [Код](../app/src/main/java/com/kontur/market/AutopilotPage.kt) · [Отчёт](parity/autopilot.md#проверка).

**Элементы ввода**

- [x] раскрывающийся блок (details) — [`AutopilotJournal.kt`](../app/src/main/java/com/kontur/market/AutopilotJournal.kt), [сайт](parity/autopilot/web-journal-expanded.png) и [Android](parity/autopilot/app-journal-expanded.png).
- [x] переключатели — [`AutopilotPage.kt`](../app/src/main/java/com/kontur/market/AutopilotPage.kt), [сайт](parity/autopilot/web-overview.png) и [Android](parity/autopilot/app-overview.png).

**Окна и шторки**

- [x] «Начать отсчёт риска заново?» — [`AutopilotPage.kt`](../app/src/main/java/com/kontur/market/AutopilotPage.kt), [сайт](parity/autopilot/web-risk-reset.png) и [Android](parity/autopilot/app-risk-reset.png).
- [x] «Пауза автопилота» — [`AutopilotPage.kt`](../app/src/main/java/com/kontur/market/AutopilotPage.kt), [сайт](parity/autopilot/web-pause.png) и [Android](parity/autopilot/app-pause.png).

**Кнопки (подписи)**

- [x] «Все настройки» — [`AutopilotHistory.kt`](../app/src/main/java/com/kontur/market/AutopilotHistory.kt), [сайт](parity/autopilot/web-rules.png) и [Android](parity/autopilot/app-rules.png).
- [x] «Вывести» — [`AccountMoneyDialog.kt`](../app/src/main/java/com/kontur/market/AccountMoneyDialog.kt), [сайт](parity/autopilot/web-rules-withdraw.png) и [Android](parity/autopilot/app-rules-withdraw.png).
- [x] «Перевести с основного» — [`AutopilotMoney.kt`](../app/src/main/java/com/kontur/market/AutopilotMoney.kt), [сайт](parity/autopilot/web-money-transfer.png) и [Android](parity/autopilot/app-money-transfer.png).
- [x] «Пересмотреть базу риска» — [`AutopilotPage.kt`](../app/src/main/java/com/kontur/market/AutopilotPage.kt), [сайт](parity/autopilot/web-risk-latched.png) и [Android](parity/autopilot/app-risk-latched.png).
- [x] «Пересмотреть состав» — [`AutopilotTeam.kt`](../app/src/main/java/com/kontur/market/AutopilotTeam.kt), [сайт](parity/autopilot/web-team-roster.png) и [Android](parity/autopilot/app-team-roster.png).
- [x] «Пополнить» — [`AccountMoneyDialog.kt`](../app/src/main/java/com/kontur/market/AccountMoneyDialog.kt), [сайт](parity/autopilot/web-rules-deposit.png) и [Android](parity/autopilot/app-rules-deposit.png).

**Данные с сервера**

- [x] `/api/autopilot` — [`AutopilotPage.kt`](../app/src/main/java/com/kontur/market/AutopilotPage.kt), [сайт](parity/autopilot/web-overview.png) и [Android](parity/autopilot/app-overview.png).
- [x] `/api/autopilot/action` — [`AutopilotTeam.kt`](../app/src/main/java/com/kontur/market/AutopilotTeam.kt), [сайт](parity/autopilot/web-team-address-pending.png) и [Android](parity/autopilot/app-team-address-pending.png). Ручное добавление покрыто тестом запроса и ответа.
- [x] `/api/autopilot/backtest` — [`AutopilotHistory.kt`](../app/src/main/java/com/kontur/market/AutopilotHistory.kt), [сайт](parity/autopilot/web-rules-backtest.png) и [Android](parity/autopilot/app-rules-backtest.png). В кадре показан результат GET. POST пересчёта остаётся на проверке на устройстве.
- [x] `/api/autopilot/candidates` — [`AutopilotTeam.kt`](../app/src/main/java/com/kontur/market/AutopilotTeam.kt), [сайт](parity/autopilot/web-team-candidates.png) и [Android](parity/autopilot/app-team-candidates.png).
- [x] `/api/autopilot/enable` — [`AutopilotPage.kt`](../app/src/main/java/com/kontur/market/AutopilotPage.kt), [сайт](parity/autopilot/web-paused.png) и [Android](parity/autopilot/app-paused.png). После выбора часа эмулятор отправил ровно один запрос on=false, hours=1.
- [x] `/api/autopilot/log` — [`AutopilotJournal.kt`](../app/src/main/java/com/kontur/market/AutopilotJournal.kt), [сайт](parity/autopilot/web-journal.png) и [Android](parity/autopilot/app-journal.png).
- [x] `/api/autopilot/player` — [`AutopilotPlayer.kt`](../app/src/main/java/com/kontur/market/AutopilotPlayer.kt), [сайт](parity/autopilot/web-team-player-full.png) и [Android](parity/autopilot/app-team-player-full.png).
- [x] `/api/autopilot/review` — POST ставит пересмотр в очередь. Реальный фоновый цикл в тесте меняет состав, добавляет запись в журнал и решение по игроку. [Проверка команд](parity/autopilot.md#команды-и-серверные-эффекты).
- [x] `/api/autopilot/risk/reset` — HTTP проверен отдельно для игрока и портфеля. Новая база сохраняется, история остаётся, при устаревших котировках сервер отклоняет запрос. [Проверка команд](parity/autopilot.md#команды-и-серверные-эффекты).
- [x] `/api/autopilot/summary` — [`AutopilotScreen.kt`](../app/src/main/java/com/kontur/market/AutopilotScreen.kt), [сайт](parity/autopilot/web-overview-7d.png) и [Android](parity/autopilot/app-overview-7d.png).

## `static/js/pages/browse.js`

Каталог, фразовый скринер, теги и избранное реализованы. Модель и действия на экранах проверены с локальными данными. [Сверка Browse](parity/browse.md).

**Механизмы интерфейса**

- [x] пустое состояние с рисунком — `emptyBox()` — Все три пустые вкладки избранного показали сообщение и открыли соответствующий каталог по кнопке. [Compose-проверка](../app/src/test/java/com/kontur/market/BrowseSearchContentTest.kt) · [Chromium](parity/browse-search-dom.json).
- [x] ошибка с «Повторить» — `errorBox()` — Каталог повторил вторую страницу с прежним offset и показал старые и новые карточки. [Compose-проверка](../app/src/test/java/com/kontur/market/SearchRecoveryTest.kt).
- [x] карточка рынка — `marketCard()` — На широком экране две карточки каталога заняли соседние колонки. «Нет» открыло выбранный контракт с `outcome=1`. В избранном проверены карточка и ссылка при недоступных деталях. [Compose-проверка](../app/src/test/java/com/kontur/market/BrowseSearchContentTest.kt) · [Chromium](parity/browse-search-dom.json).
- [x] звёздочка «в избранное» — `starBtn()` — Android отправил снятие и восстановление тега. [Компонент](../app/src/main/java/com/kontur/market/MarketCard.kt) · [Журнал](parity/browse-search-device.json).
- [x] свайп строки с действием — `swipeRows()` — Свайп вправо на трейдере открыл копирование с `leader`, свайп влево снял звезду и опустошил вкладку. Жесты переданы реальными событиями Android в Compose. [Compose-проверка](../app/src/test/java/com/kontur/market/BrowseSearchContentTest.kt).

**Элементы ввода**

- [x] раскрывающийся блок (details) — скринер открыт касанием. [Нативный экран](../app/src/main/java/com/kontur/market/BrowseScreen.kt) · [Журнал](parity/browse-search-device.json).
- [x] выпадающий список — Скринер открыл списки категории и цены, сохранил условия в свёрнутом виде и удалил один чип. [Compose-проверка](../app/src/test/java/com/kontur/market/SearchRecoveryTest.kt).

**Кнопки (подписи)**

- [x] «Найти» — касание отправило нативный запрос с фразой `рынки`. [Нативный экран](../app/src/main/java/com/kontur/market/BrowseScreen.kt) · [Журнал](parity/browse-search-device.json).

**Данные с сервера**

- Дополнительно проверен `/api/markets` — параметры каталога прошли нативный запрос. Повтор второй страницы и сохранение первого набора карточек проверены в Compose и Chromium. [Журнал Android](parity/browse-search-device.json) · [Chromium](parity/browse-search-dom.json) · [Compose-проверка](../app/src/test/java/com/kontur/market/SearchRecoveryTest.kt).
- [x] `/api/event` — Избранное запрашивает сохранённый `slug`, показывает детали из обёртки ответа и сохраняет ссылку при ошибке загрузки карточки. [Compose-проверка](../app/src/test/java/com/kontur/market/BrowseSearchContentTest.kt) · [Chromium](parity/browse-search-dom.json).
- [x] `/api/tags` — на Android ввод `pol` отправил поисковый запрос, касание открыло каталог по тегу. [Экран](../app/src/main/java/com/kontur/market/BrowseScreen.kt) · [Журнал](parity/browse-search-device.json).
- [x] `/api/trader` — [BrowseParityTest](../app/src/test/java/com/kontur/market/BrowseParityTest.kt) проверил запросы, порядок, ограничение параллелизма и резервный кэш.

## `static/js/pages/copy.js`

Мастер, подтверждения, переводы и ошибки сверены с Chromium и локальными HTTP-обработчиками. Android-действия с частичным подтверждением указаны в [сверке Copy](parity/copy.md).

**Механизмы интерфейса**

- [x] таблица движения денег — `activityTable()` — события, чеки и задержка в `CopyParityTest`.
- [x] окно подтверждения — `confirmBox()` — на Android отмена удаления копии оставила список без изменений, после подтверждения ушёл один POST. [Android](parity/copy-device-actions.json) · [Chromium](parity/copy-browser-actions.json).
- [x] пустое состояние с рисунком — `emptyBox()` — [EmptyNebula.kt](../app/src/main/java/com/kontur/market/ui/EmptyNebula.kt), [журнал браузера](parity/copy-browser-actions.json) и [Compose-тест пустого профиля](../app/src/test/java/com/kontur/market/CopyEmptyStateTest.kt).
- [x] ошибка с «Повторить» — `errorBox()` — на Android нажатие после HTTP 503 загрузило профиль вторым запросом. Встроенная ошибка чтения копий без кнопки повтора подтверждена на обеих платформах. [Android](parity/copy-device-actions.json) · [Chromium](parity/copy-browser-actions.json).
- [x] защита от двойной отправки — `guardSubmit()` — два нажатия в мастере Android дали один POST. Повтор после отказа отправил то же тело и открыл профиль. [Android](parity/copy-device-actions.json) · [JUnit](../app/src/test/java/com/kontur/market/CopyWizardInteractionTest.kt) · [Chromium](parity/copy-browser-actions.json).
- [x] окно/шторка (modal, на телефоне — шторка снизу) — `modal()` — на Android свайп вниз закрыл шторку перевода без POST. [Android](parity/copy-device-actions.json).

**Живые элементы разметки**

- [x] диапазон с гистограммой — `data-range` — фактический диапазон цен `data-range` состоит из пресетов и двух полей, гистограммы в `copy.js` нет. Границы и пресеты в `CopyParityTest`.

**Элементы ввода**

- [x] выпадающий список — модель выбора существующего профиля и подстановки первого в `CopyParityTest`, поведение раскрытия не прогонялось.
- [x] переключатели — уведомления в теле мастера и серверная пауза проверены на фикстурах.

**Окна и шторки**

- [x] «Новый профиль копирования» — ветка создания и повтор после ошибки перевода в `CopyParityTest`.
- [x] «Перевод с основного счёта» — проценты, центы и тело в `CopyParityTest`.
- [x] «Удалить копию?» — открыта на Android, подтверждение отправило `id:9`; реальный HTTP-обработчик сохраняет позиции. [Android](parity/copy-device-actions.json) · [HTTP](../../tests/test_copy_commands.py).
- [x] «Удалить профиль?» — в Android отмена оставила профиль, подтверждение отправило `id:37` и открыло экран создания профиля. [Android](parity/copy-device-actions.json) · [Chromium](parity/copy-browser-actions.json).

**Кнопки (подписи)**

- [x] «Вывести» — на Android открывает шторку профиля, закрытие без подтверждения оставляет баланс без изменений. [Android](parity/copy-device-actions.json).
- [x] «Вывести на основной счёт» — Android открыл шторку из настроек. Короткое касание не отправило запрос, удержание один раз вывело фактически введённые $7 из профиля 37 и обновило доступный остаток с $400 до $393. [Android](parity/copy-device-actions.json) · [HTTP](../../tests/test_copy_commands.py).
- [x] «Назад» — Android прошёл 3 → 2 → 1 и сохранил $25. Отсутствие нижней кнопки на втором шаге редактирования проверено через общий обработчик в JUnit. [Android](parity/copy-device-actions.json) · [JUnit](../app/src/test/java/com/kontur/market/CopyWizardInteractionTest.kt) · [Chromium](parity/copy-browser-actions.json).
- [x] «Новый профиль» — создание и повтор после отказа перевода покрыты тестом.
- [x] «Перевести с основного» — подсчёт суммы и контракт запроса покрыты тестом.
- [x] «Пополнить» — на Android две попытки отправить $100 породили один POST выбранного профиля, капитал вырос с $500 до $600. [Android](parity/copy-device-actions.json).
- [x] «Свой» — ручные границы и их валидация в `CopyParityTest`.
- [x] «Создать профиль» — вызов и тело проверены на фикстуре.
- [x] «Сохранить» — тело изменения копии в `CopyParityTest`.
- [x] «Удалить» — в карточке Android открывает подтверждение; отмена не отправляет запрос, подтверждение отправляет один POST удаления. [Android](parity/copy-device-actions.json).
- [x] «Удалить профиль» — на Android кнопка настроек открывает подтверждение. Удаление сверено с реальным HTTP-обработчиком, который возвращает остаток и отклоняет запрос при открытых позициях. [Android](parity/copy-device-actions.json) · [HTTP](../../tests/test_copy_commands.py).

**Данные с сервера**

- [x] `/api/account/positions` — путь и статус в `CopyParityTest`.
- [x] `/api/account/transfer` — тело и повтор после отказа в `CopyParityTest`.
- [x] `/api/copy/events` — путь, статус и поля событий в `CopyParityTest`.
- [x] `/api/copy/profile` — создание и отсутствие повторного создания на фикстуре.
- [x] `/api/copy/profile/delete` — путь и тело с ID профиля в `CopyParityTest.copyWritesTargetOnlyTheSelectedProfileOrTrade`.
- [x] `/api/copy/profile/pause` — действие подключено, поведение остановки в `CopyTests.test_paused_profile_does_nothing`.
- [x] `/api/copy/profile/rename` — имя и ID профиля в `CopyParityTest.copyWritesTargetOnlyTheSelectedProfileOrTrade`.
- [x] `/api/copy/profiles` — ответ списка и выбор профиля в `CopyParityTest`.
- [x] `/api/copy/trade` — создание и тело запроса в `CopyParityTest`.
- [x] `/api/copy/trade/delete` — путь и тело с ID копии в `CopyParityTest.copyWritesTargetOnlyTheSelectedProfileOrTrade`.
- [x] `/api/copy/trade/pause` — путь, ID копии и флаг паузы в `CopyParityTest.copyWritesTargetOnlyTheSelectedProfileOrTrade`.
- [x] `/api/copy/trade/update` — тело изменения и ID копии в `CopyParityTest`.
- [x] `/api/copy/trades` — путь и ID профиля в `CopyParityTest`.
- [x] `/api/trader` — запрос после чтения копии проверен на фикстуре Android.
- [x] `/api/traders` — запрос рейтинга с `size=8` проверен на фикстуре Android.

## `static/js/pages/event.js`

Сопоставление состояний, поведение на эмуляторе и расхождения описаны в [отчёте о событии](parity/event.md).

**Механизмы интерфейса**

- [x] «показать ещё N строк» — `clampMore()` — [EventPage.kt](../app/src/main/java/com/kontur/market/EventPage.kt), [сайт](parity/event/web-rules-expanded.png) и [Android](parity/event/app-rules-expanded.png).
- [x] шторка с тремя высотами — `detents()` — [Ticket](../app/src/main/java/com/kontur/market/Ticket.kt) включает для билета 160 dp, 62 % и 94 % высоты. Проверены выбор ближайшей позиции и быстрый жест. Половина и раскрытие также проверены на устройстве. [Тест положений](../app/src/test/java/com/kontur/market/TicketDetentTest.kt) · [Билет](parity/event.md).
- [x] ошибка с «Повторить» — `errorBox()` — [EventScreen.kt](../app/src/main/java/com/kontur/market/EventScreen.kt), [сайт](parity/event/web-error.png) и [Android](parity/event/app-error.png).
- [x] подсказка «?» — `hint()` — Chromium и Compose открыли в билете пояснение по 12 345 решённым ставкам. Compose подтвердил закрытие повторным тапом. Проверены доля побед 46% и границы интервала. [Код](../app/src/main/java/com/kontur/market/TicketSummary.kt) · [Отчёт](parity/event.md).
- [x] удержание кнопки — `holdTo()` — [EventPeriods.kt](../app/src/main/java/com/kontur/market/EventPeriods.kt), [сайт](parity/event/web-compare.png) и [Android](parity/event/app-compare.png). Удержание выполнено в Chromium, в Paparazzi показано состояние с пунктиром.
- [x] окно/шторка (modal, на телефоне — шторка снизу) — `modal()` — [EventAlert.kt](../app/src/main/java/com/kontur/market/EventAlert.kt), [сайт](parity/event/web-alert.png) и [Android](parity/event/app-alert.png).
- [x] «назад» закрывает слой — `pushLayer()` — [NbSheet.kt](../app/src/main/java/com/kontur/market/ui/NbSheet.kt), [сайт](parity/event/web-alert.png) и [Android](parity/event/app-alert.png). [Эмулятор](parity/event/device-actions.json).
- [x] шторка закрывается свайпом вниз — `sheetSwipe()` — Chromium и Compose подтвердили прокрутку тела первым жестом и закрытие вторым жестом из верхней позиции. [Код](../app/src/main/java/com/kontur/market/ui/NbSheet.kt) · [Отчёт](parity/event.md).
- [x] звёздочка «в избранное» — `starBtn()` — Шапка и панель обновляются вместе. Снятие и «Вернуть» проверены в Chromium и Compose, а Compose подтвердил POST `on=true/false/true`. [Отчёт](parity/event.md).
- [x] панель действий над доком — `toolbar()` — [EventScreen.kt](../app/src/main/java/com/kontur/market/EventScreen.kt), [сайт](parity/event/web-main.png) и [Android](parity/event/app-main.png).

**Живые элементы разметки**

- [x] «показать ещё» — `data-clamp` — [EventPage.kt](../app/src/main/java/com/kontur/market/EventPage.kt), [сайт](parity/event/web-rules.png) и [Android](parity/event/app-rules.png).
- [x] сжатая шапка с суммой — `data-head-figure` — На странице события шапка показывает вероятность. Chromium и Compose подтвердили 17% в шапке, 16% в графике при наведении и в шапке после прокрутки, затем возврат к 17% после ухода указателя и прокрутки. [Код](../app/src/main/java/com/kontur/market/EventScreen.kt) · [Отчёт](parity/event.md).
- [x] удержание «+/−» с ускорением — `data-repeat` — Проверены задержка, три ступени, отмена и программные тактильные события. Отклик вибромотора остаётся к проверке. [Отчёт](parity/event.md).
- [x] скраббер — `data-scrub` — Chromium и Compose подтвердили выбор при отпускании и при отмене начатого протягивания. Отмена до движения сохраняет период. Compose проверяет `/api/prices` для каждой линии. [Код](../app/src/main/java/com/kontur/market/EventPeriods.kt) · [Отчёт](parity/event.md).
- [x] свайп вкладок — `data-swipe-pane` — [EventScreen.kt](../app/src/main/java/com/kontur/market/EventScreen.kt), [сайт](parity/event/web-holders.png) и [Android](parity/event/app-holders.png). [Эмулятор](parity/event/device-actions.json).
- [x] свайп вкладок — `data-swipe-tabs` — Сдвиг по полосе сохраняет вкладку, жест в содержимом переключает соседнюю. Воспроизведены оба жеста в Chromium и через `MotionEvent` в Compose. [Отчёт](parity/event.md).
- [x] подсказка при наведении — `data-tip` — Compose показал пояснения тонкого рынка и новостной точки. Тап передал исходный адрес новости обработчику ссылки. Chromium проверил тонкий рынок при 412 px и новость при 1000 px. При 412 px ссылка новости в Chromium имела нулевую ширину. [Код](../app/src/main/java/com/kontur/market/EventDetails.kt) · [Отчёт](parity/event.md).

**Элементы ввода**

- [x] ползунок (range) — [Ticket.kt](../app/src/main/java/com/kontur/market/Ticket.kt), [сайт](parity/event/web-ticket-limit.png) и [Android](parity/event/app-ticket-limit.png).
- [x] раскрывающийся блок (details) — [EventBook.kt](../app/src/main/java/com/kontur/market/EventBook.kt), [сайт](parity/event/web-book.png) и [Android](parity/event/app-book.png).
- [x] выпадающий список — [EventDetails.kt](../app/src/main/java/com/kontur/market/EventDetails.kt), [сайт](parity/event/web-holders.png) и [Android](parity/event/app-holders.png).
- [x] переключатели — [EventDetails.kt](../app/src/main/java/com/kontur/market/EventDetails.kt), [сайт](parity/event/web-trades-large.png) и [Android](parity/event/app-trades-large.png).

**Окна и шторки**

- [x] «Оповестить о цене» — [EventAlert.kt](../app/src/main/java/com/kontur/market/EventAlert.kt), [сайт](parity/event/web-alert.png) и [Android](parity/event/app-alert.png).

**Кнопки (подписи)**

- [x] «Войдите, чтобы торговать» — [Ticket.kt](../app/src/main/java/com/kontur/market/Ticket.kt), [сайт](parity/event/web-guest-ticket.png) и [Android](parity/event/app-guest-ticket.png).
- [x] «Загрузить ещё» — [EventDetails.kt](../app/src/main/java/com/kontur/market/EventDetails.kt), [сайт](parity/event/web-trades-more.png) и [Android](parity/event/app-trades-more.png).
- [x] «Купить» — [Ticket.kt](../app/src/main/java/com/kontur/market/Ticket.kt), [сайт](parity/event/web-ticket-buy.png) и [Android](parity/event/app-ticket-buy.png).
- [x] «Макс.» — [Ticket.kt](../app/src/main/java/com/kontur/market/Ticket.kt), [сайт](parity/event/web-ticket-sell.png) и [Android](parity/event/app-ticket-sell.png).
- [x] «Оповестить о цене» — [EventAlert.kt](../app/src/main/java/com/kontur/market/EventAlert.kt), [сайт](parity/event/web-alert.png) и [Android](parity/event/app-alert.png).
- [x] «Отмена» — [EventAlert.kt](../app/src/main/java/com/kontur/market/EventAlert.kt), [сайт](parity/event/web-alert.png) и [Android](parity/event/app-alert.png).
- [x] «Показать» — [EventPeriods.kt](../app/src/main/java/com/kontur/market/EventPeriods.kt), [сайт](parity/event/web-range.png) и [Android](parity/event/app-range.png).
- [x] «Показать полностью» — [EventPage.kt](../app/src/main/java/com/kontur/market/EventPage.kt), [сайт](parity/event/web-rules-expanded.png) и [Android](parity/event/app-rules-expanded.png). После измерения текста сайт заменяет исходную подпись на «Показать ещё N строк».
- [x] «Создать» — [EventAlert.kt](../app/src/main/java/com/kontur/market/EventAlert.kt), [сайт](parity/event/web-alert.png) и [Android](parity/event/app-alert.png).

**Данные с сервера**

- [x] `/api/book` — [EventBook.kt](../app/src/main/java/com/kontur/market/EventBook.kt), [сайт](parity/event/web-book.png) и [Android](parity/event/app-book.png).
- [x] `/api/event` — [EventScreen.kt](../app/src/main/java/com/kontur/market/EventScreen.kt), [сайт](parity/event/web-main.png) и [Android](parity/event/app-main.png).
- [x] `/api/event-trades` — [EventDetails.kt](../app/src/main/java/com/kontur/market/EventDetails.kt), [сайт](parity/event/web-trades-more.png) и [Android](parity/event/app-trades-more.png).
- [x] `/api/holders` — [EventDetails.kt](../app/src/main/java/com/kontur/market/EventDetails.kt), [сайт](parity/event/web-holders.png) и [Android](parity/event/app-holders.png).
- [x] `/api/news` — [EventDetails.kt](../app/src/main/java/com/kontur/market/EventDetails.kt), [сайт](parity/event/web-news.png) и [Android](parity/event/app-news.png).
- [x] `/api/order` — [Ticket.kt](../app/src/main/java/com/kontur/market/Ticket.kt), [сайт](parity/event/web-ticket-preview.png) и [Android](parity/event/app-ticket-preview.png). [Эмулятор](parity/event/device-actions.json).
- [x] `/api/prices` — [EventScreen.kt](../app/src/main/java/com/kontur/market/EventScreen.kt), [сайт](parity/event/web-chart.png) и [Android](parity/event/app-chart.png).
- [x] `/api/quote` — [TicketSummary.kt](../app/src/main/java/com/kontur/market/TicketSummary.kt), [сайт](parity/event/web-ticket-preview.png) и [Android](parity/event/app-ticket-preview.png).
- [x] `/api/search/saved` — [EventAlert.kt](../app/src/main/java/com/kontur/market/EventAlert.kt), [сайт](parity/event/web-alert.png) и [Android](parity/event/app-alert.png). [Эмулятор](parity/event/device-actions.json).

## `static/js/pages/home.js`

_Статус: [логика Android на фикстурах и локальный веб-прогон](parity/home.md)._

**Механизмы интерфейса**

- [x] ошибка с «Повторить» — `errorBox()` — [`HomeScreen.kt`](../app/src/main/java/com/kontur/market/HomeScreen.kt), [локальный Playwright Pixel 7](../../research/ui_audit/home-card-parity.cjs).
- [x] карточка рынка — `marketCard()` — [`MarketCard.kt`](../app/src/main/java/com/kontur/market/MarketCard.kt), [JUnit HomeCardParityTest](../app/src/test/java/com/kontur/market/HomeCardParityTest.kt), [локальный Playwright Pixel 7](../../research/ui_audit/home-card-parity.cjs).

**Кнопки (подписи)**

- [x] «Загрузить ещё» — На главной скрыта при ограничении в восемь элементов, в каталоге показана в [`BrowseScreen.kt`](../app/src/main/java/com/kontur/market/BrowseScreen.kt). [JUnit HomeCardParityTest](../app/src/test/java/com/kontur/market/HomeCardParityTest.kt), [локальный Playwright Pixel 7](../../research/ui_audit/home-card-parity.cjs).

**Данные с сервера**

- [x] `/api/event` — [`HomeScreen.kt`](../app/src/main/java/com/kontur/market/HomeScreen.kt), [JUnit HomeCardParityTest](../app/src/test/java/com/kontur/market/HomeCardParityTest.kt), [локальный Playwright Pixel 7](../../research/ui_audit/home-card-parity.cjs).
- [x] `/api/first-steps` — [`HomeScreen.kt`](../app/src/main/java/com/kontur/market/HomeScreen.kt), [JUnit HomeCardParityTest](../app/src/test/java/com/kontur/market/HomeCardParityTest.kt), [локальный Playwright Pixel 7](../../research/ui_audit/home-card-parity.cjs).
- [x] `/api/home` — [`HomeScreen.kt`](../app/src/main/java/com/kontur/market/HomeScreen.kt), [локальный Playwright Pixel 7](../../research/ui_audit/home-card-parity.cjs).
- [x] `/api/markets` — [`HomeScreen.kt`](../app/src/main/java/com/kontur/market/HomeScreen.kt), [JUnit HomeCardParityTest](../app/src/test/java/com/kontur/market/HomeCardParityTest.kt), [локальный Playwright Pixel 7](../../research/ui_audit/home-card-parity.cjs).
- [x] `/api/prices` — [`HomeFeatureChart.kt`](../app/src/main/java/com/kontur/market/HomeFeatureChart.kt), [JUnit HomeCardParityTest](../app/src/test/java/com/kontur/market/HomeCardParityTest.kt), [локальный Playwright Pixel 7](../../research/ui_audit/home-card-parity.cjs).
- [x] `/api/traders` — [`HomeScreen.kt`](../app/src/main/java/com/kontur/market/HomeScreen.kt), [локальный Playwright Pixel 7](../../research/ui_audit/home-card-parity.cjs).


## `static/js/pages/portfolio.js`

_Сверка мобильного «Портфеля» и причины оставшихся расхождений приведены в [отчёте](parity/portfolio.md)._

**Механизмы интерфейса**

- [x] окно подтверждения — `confirmBox()` — [`PortfolioOrders.kt`](../app/src/main/java/com/kontur/market/PortfolioOrders.kt), [сайт](parity/portfolio/web-order-cancel-confirm.png) и [Android](parity/portfolio/app-order-cancel-confirm.png).
- [x] пустое состояние с рисунком — `emptyBox()` — [`PortfolioPositions.kt`](../app/src/main/java/com/kontur/market/PortfolioPositions.kt), [сайт](parity/portfolio/web-positions-empty.png) и [Android](parity/portfolio/app-positions-empty.png).
- [x] ошибка с «Повторить» — `errorBox()` — [`PortfolioAccount.kt`](../app/src/main/java/com/kontur/market/PortfolioAccount.kt), [сайт](parity/portfolio/web-error.png) и [Android](parity/portfolio/app-error.png).
- [x] защита от двойной отправки — `guardSubmit()` — [`PortfolioPositions.kt`](../app/src/main/java/com/kontur/market/PortfolioPositions.kt), [сайт](parity/portfolio/web-sale-pending.png) и [Android](parity/portfolio/app-sale-pending.png). Два нажатия на каждое подтверждение дали один запрос продажи и один запрос отмены. [Журнал эмулятора](parity/portfolio/device-actions.json).
- [x] окно/шторка (modal, на телефоне — шторка снизу) — `modal()` — [`PortfolioPositions.kt`](../app/src/main/java/com/kontur/market/PortfolioPositions.kt), [сайт](parity/portfolio/web-sale-25.png) и [Android](parity/portfolio/app-sale-25.png).
- [x] «назад» закрывает слой — `pushLayer()` — Две строки портфеля участвуют в общем порядке закрытия. Chromium проверяет возврат из продажи к обеим строкам, AndroidX — возврат через карточку между двумя позициями. [Сверка](parity/portfolio.md).
- [x] картинка итога (поделиться) — `shareCard()` — [`PortfolioWidgets.kt`](../app/src/main/java/com/kontur/market/PortfolioWidgets.kt), [сайт](parity/portfolio/web-result-card.png) и [Android](parity/portfolio/app-result-card.png). Сохранение из системного диалога проверено на AOSP API 28. [Сохранённый PNG](parity/portfolio/device-result-card.png). Путь MediaStore на Android 10 и новее остаётся к проверке.
- [x] мини-график (спарклайн) — `spark()` — [`PortfolioCapitalChart.kt`](../app/src/main/java/com/kontur/market/PortfolioCapitalChart.kt), [сайт](parity/portfolio/web-selected-account.png) и [Android](parity/portfolio/app-selected-account.png).
- [x] свайп строки с действием — `swipeRows()` — [`PortfolioPositions.kt`](../app/src/main/java/com/kontur/market/PortfolioPositions.kt), [сайт](parity/portfolio/web-position-swipe-left.png) и [Android](parity/portfolio/app-position-swipe-left.png). Эмулятор подтвердил действия после обоих свайпов. [Слева](parity/portfolio/device-position-swipe-left.png) и [справа](parity/portfolio/device-position-swipe-right.png).
- [x] панель действий над доком — `toolbar()` — [`PortfolioSummary.kt`](../app/src/main/java/com/kontur/market/PortfolioSummary.kt), [сайт](parity/portfolio/web-chart-1w.png) и [Android](parity/portfolio/app-chart-1w.png).

**Живые элементы разметки**

- [x] сжатая шапка с суммой — `data-head-figure` — [`PortfolioCapitalChart.kt`](../app/src/main/java/com/kontur/market/PortfolioCapitalChart.kt), [сайт](parity/portfolio/web-chart-1w.png) и [Android](parity/portfolio/app-chart-1w.png). На паре видна капсула со стоимостью счёта.
- [x] цифры-барабаны — `data-roll` — [RollText](../app/src/main/java/com/kontur/market/ui/RollText.kt) выводит серверную сумму. Проверены короткий переход 9→0, обратный 0→9 и равные расстояния. Длительность анимации задана кодом. [Функциональный тест](../app/src/test/java/com/kontur/market/SiteMotionParityTest.kt) · [Сверенные суммы](parity/figures.md).
- [x] скраббер — `data-scrub` — [`PortfolioCapitalChart.kt`](../app/src/main/java/com/kontur/market/PortfolioCapitalChart.kt), [сайт](parity/portfolio/web-chart-ytd.png) и [Android](parity/portfolio/app-chart-ytd.png). Перетягивание с 7Д на YTD проверено на эмуляторе. [Кадр после отпускания](parity/portfolio/device-chart-scrub-release.png).
- [x] подсказка при наведении — `data-tip` — [`PortfolioPositions.kt`](../app/src/main/java/com/kontur/market/PortfolioPositions.kt), [сайт](parity/portfolio/web-position-risk-tooltip.png) и [Android](parity/portfolio/app-position-risk-tooltip.png).

**Элементы ввода**

- [x] выпадающий список — [`ui/NbSelect.kt`](../app/src/main/java/com/kontur/market/ui/NbSelect.kt), [сайт](parity/portfolio/web-position-status-picker.png) и [Android](parity/portfolio/app-position-status-picker.png).

**Окна и шторки**

- [x] «Отменить заявку?» — [`PortfolioOrders.kt`](../app/src/main/java/com/kontur/market/PortfolioOrders.kt), [сайт](parity/portfolio/web-order-cancel-confirm.png) и [Android](parity/portfolio/app-order-cancel-confirm.png).
- [x] «Продать позицию» — [`PortfolioPositions.kt`](../app/src/main/java/com/kontur/market/PortfolioPositions.kt), [сайт](parity/portfolio/web-sale-25.png) и [Android](parity/portfolio/app-sale-25.png).

**Кнопки (подписи)**

- [x] «Вывести» — [`AccountMoneyDialog.kt`](../app/src/main/java/com/kontur/market/AccountMoneyDialog.kt), [сайт](parity/portfolio/web-withdraw.png) и [Android](parity/portfolio/app-withdraw.png).
- [x] «Изменить» — [`PortfolioWidgets.kt`](../app/src/main/java/com/kontur/market/PortfolioWidgets.kt), [сайт](parity/portfolio/web-goal.png) и [Android](parity/portfolio/app-goal.png).
- [x] «Отменить» — [`PortfolioOrders.kt`](../app/src/main/java/com/kontur/market/PortfolioOrders.kt), [сайт](parity/portfolio/web-orders.png) и [Android](parity/portfolio/app-orders.png).
- [x] «Очистить поиск» — [`PortfolioPositions.kt`](../app/src/main/java/com/kontur/market/PortfolioPositions.kt), [сайт](parity/portfolio/web-positions-search-empty.png) и [Android](parity/portfolio/app-positions-search-empty.png).
- [x] «Поделиться» — [`PortfolioCapitalChart.kt`](../app/src/main/java/com/kontur/market/PortfolioCapitalChart.kt), [сайт](parity/portfolio/web-chart-1w.png) и [Android](parity/portfolio/app-chart-1w.png).
- [x] «Пополнить» — [`AccountMoneyDialog.kt`](../app/src/main/java/com/kontur/market/AccountMoneyDialog.kt), [сайт](parity/portfolio/web-deposit.png) и [Android](parity/portfolio/app-deposit.png).
- [x] «Поставить» — [`PortfolioWidgets.kt`](../app/src/main/java/com/kontur/market/PortfolioWidgets.kt), [сайт](parity/portfolio/web-allocation.png) и [Android](parity/portfolio/app-allocation.png).
- [x] «Продать» — [`PortfolioPositions.kt`](../app/src/main/java/com/kontur/market/PortfolioPositions.kt), [сайт](parity/portfolio/web-position-drawer.png) и [Android](parity/portfolio/app-position-drawer.png).
- [x] «Продать по рынку» — [`PortfolioPositions.kt`](../app/src/main/java/com/kontur/market/PortfolioPositions.kt), [сайт](parity/portfolio/web-sale-25.png) и [Android](parity/portfolio/app-sale-25.png).

**Данные с сервера**

- [x] `/api/account/activity` — [`PortfolioOrders.kt`](../app/src/main/java/com/kontur/market/PortfolioOrders.kt), [сайт](parity/portfolio/web-ledger.png) и [Android](parity/portfolio/app-ledger.png).
- [x] `/api/account/history` — [`PortfolioCapitalChart.kt`](../app/src/main/java/com/kontur/market/PortfolioCapitalChart.kt), [сайт](parity/portfolio/web-chart-1w.png) и [Android](parity/portfolio/app-chart-1w.png).
- [x] `/api/account/orders` — [`PortfolioOrders.kt`](../app/src/main/java/com/kontur/market/PortfolioOrders.kt), [сайт](parity/portfolio/web-orders.png) и [Android](parity/portfolio/app-orders.png).
- [x] `/api/account/positions` — [`PortfolioPositions.kt`](../app/src/main/java/com/kontur/market/PortfolioPositions.kt), [сайт](parity/portfolio/web-positions.png) и [Android](parity/portfolio/app-positions.png).
- [x] `/api/accounts/summary` — [`PortfolioAccount.kt`](../app/src/main/java/com/kontur/market/PortfolioAccount.kt), [сайт](parity/portfolio/web-main.png) и [Android](parity/portfolio/app-main.png).
- [x] `/api/order` — [`PortfolioPositions.kt`](../app/src/main/java/com/kontur/market/PortfolioPositions.kt), [сайт](parity/portfolio/web-sale-completed.png) и [Android на эмуляторе](parity/portfolio/device-sale-complete.png). Одна отправка для 1 303,50 акции при двойном нажатии. [Журнал](parity/portfolio/device-actions.json).
- [x] `/api/order/cancel` — [`PortfolioOrders.kt`](../app/src/main/java/com/kontur/market/PortfolioOrders.kt), [сайт](parity/portfolio/web-order-cancel-confirm.png) и [Android](parity/portfolio/app-order-cancel-confirm.png). Два нажатия на эмуляторе дали один POST с `id=5`. [Список после отмены](parity/portfolio/device-orders-after.png).
- [x] `/api/prices` — [`PortfolioPositions.kt`](../app/src/main/java/com/kontur/market/PortfolioPositions.kt), [сайт](parity/portfolio/web-position-drawer.png) и [Android](parity/portfolio/app-position-drawer.png).
- [x] `/api/quote` — [`PortfolioPositions.kt`](../app/src/main/java/com/kontur/market/PortfolioPositions.kt), [сайт](parity/portfolio/web-sale-25.png) и [Android](parity/portfolio/app-sale-25.png). Продажа и цена показаны на одном наборе котировок.

## `static/js/pages/search.js`

Расширенный поиск, история и управление сохранёнными запросами реализованы. Маршруты и условия проверены на фикстурах. [Сверка Search](parity/search.md).

**Механизмы интерфейса**

- [x] пустое состояние с рисунком — `emptyBox()` — Проверены пустая общая выдача, ссылка «Сделки по запросу», пустые сделки и вкладка рынков. [Compose-проверка](../app/src/test/java/com/kontur/market/BrowseSearchContentTest.kt) · [Chromium](parity/browse-search-dom.json).
- [x] ошибка с «Повторить» — `errorBox()` — Сбой первого GET показывает ошибку. Повтор сохраняет фасет и offset. [Compose-проверка](../app/src/test/java/com/kontur/market/SearchRecoveryTest.kt).
- [x] окно/шторка (modal, на телефоне — шторка снизу) — `modal()` — открыта и отправлена на Android. [Экран](../app/src/main/java/com/kontur/market/SearchScreen.kt) · [Журнал](parity/browse-search-device.json).
- [x] звёздочка «в избранное» — `starBtn()` — Из полной выдачи рынка, трейдера и тега отправлены их `kind/key/on`, интерфейс обновил звёзды. [Compose-проверка](../app/src/test/java/com/kontur/market/BrowseSearchContentTest.kt) · [Chromium](parity/browse-search-dom.json).
- [x] чипы тегов — `tagChips()` — В результате трейдера проверены три переведённые метки и исходная подпись незнакомой. Нажатие отдельного результата тега открывает его каталог и записывает посещение. [Compose-проверка](../app/src/test/java/com/kontur/market/BrowseSearchContentTest.kt) · [Chromium](parity/browse-search-dom.json).

**Элементы ввода**

- [x] выпадающий список — В фасете цены открыли список и заменили верхнюю границу нижней, сохранив фразу и вкладку. [Compose-проверка](../app/src/test/java/com/kontur/market/SearchRecoveryTest.kt).
- [x] переключатели — два переключателя изменяют флаги в теле нативного POST. [Compose-проверка](../app/src/test/java/com/kontur/market/SearchInteractionsTest.kt).

**Окна и шторки**

- [x] «Сохранить поиск» — открытие шторки и отправка подтверждены. [Android](parity/browse-search-device.json).

**Кнопки (подписи)**

- [x] «Найти» — настоящее действие Compose проверяет обрезание пробелов, повтор GET и защиту от дублей. [Compose-проверка](../app/src/test/java/com/kontur/market/SearchInteractionsTest.kt).
- [x] «Отмена» — Закрывает шторку сохранения и сбрасывает черновик. Тест проверил повторное открытие и отсутствие POST. [Compose-проверка](../app/src/test/java/com/kontur/market/SearchRecoveryTest.kt).
- [x] «Очистить историю» — После одного POST раздел недавних запросов исчезает, примеры остаются. [Compose-проверка](../app/src/test/java/com/kontur/market/SearchRecoveryTest.kt).
- [x] «Сбросить фильтры» — в Android снимаются фасеты, сортировка и offset, сохраняются фраза и вкладка. [Compose-проверка](../app/src/test/java/com/kontur/market/SearchInteractionsTest.kt).
- [x] «Сохранить» — касание отправило имя, запрос, тип, параметры и оба флага. [Журнал Android](parity/browse-search-device.json).
- [x] «Сохранить поиск» — открытие шторки и отправка подтверждены. [Android](parity/browse-search-device.json).

**Данные с сервера**

- [x] `/api/autopilot/action` — Полная выдача отправила один POST с `wallet/action=bench` при двух нажатиях до ответа. У гостя открывается вход. [Compose-проверка](../app/src/test/java/com/kontur/market/BrowseSearchContentTest.kt) · [Chromium](parity/browse-search-dom.json).
- [x] `/api/search/full` — параметры, снятие условий, группировка, пагинация и запись фразы проверены в [SearchParityTest](../app/src/test/java/com/kontur/market/SearchParityTest.kt) и серверных тестах.
- [x] `/api/search/home` — Android загружает стартовый экран и перечитывает его после очистки истории. [Compose-проверка](../app/src/test/java/com/kontur/market/SearchRecoveryTest.kt).
- [x] `/api/search/recent/clear` — Кнопка страницы отправляет пустой JSON один раз даже при повторном нажатии до ответа. [Compose-проверка](../app/src/test/java/com/kontur/market/SearchRecoveryTest.kt).
- [x] `/api/search/saved` — Android создал поиск, прочитал сохранённый и восстановил канонический маршрут без повторной записи в историю. [Журнал Android](parity/browse-search-device.json).
- [x] `/api/search/saved/delete` — нативный обработчик отправляет один POST с `id`, строка исчезает после успеха. [Compose-проверка](../app/src/test/java/com/kontur/market/SearchInteractionsTest.kt).
- [x] `/api/search/saved/update` — целочисленный флаг читается, нативное действие отправляет `id/notify` и блокирует одновременный второй POST для строки. [Compose-проверка](../app/src/test/java/com/kontur/market/SearchInteractionsTest.kt).

## `static/js/pages/settings.js`

Состояние сервиса, RUM и пароль проверены на фикстурах. Реализация системных действий и пределы проверки описаны в [сверке Settings](parity/settings.md).

**Механизмы интерфейса**

- [x] ошибка с «Повторить» — `errorBox()` — для ключей, Health и RUM сайт использует `errorBox(e, false)`. Android повторяет чтение при возврате в настройки без кнопки внутри панели. Три ветки HTTP 503 и восстановление проверены. [Android](parity/settings-device-actions.json) · [Chromium](parity/settings-web-actions.json).
- [x] скрытие сумм — `privacyOn()` — в нативном агрегате Портфеля сумма скрыта до касания, видна при удержании и снова скрыта после отпускания. [MotionEvent в Compose](../app/src/test/java/com/kontur/market/SettingsGestureParityTest.kt) · [Chromium](parity/settings-web-actions.json).

**Живые элементы разметки**

- [x] скрытие сумм — `data-privacy-state` — касание в Android показало «вкл» и сохранило `hideMoney=true`. В Chromium индикатор сохранился после перезагрузки. [Android](parity/settings-device-actions.json) · [Chromium](parity/settings-web-actions.json).
- [x] подсказка при наведении — `data-tip` — движение мыши над строкой фоновой задачи показало её описание, уход указателя скрыл подсказку. [MotionEvent в Compose](../app/src/test/java/com/kontur/market/SettingsGestureParityTest.kt) · [Chromium](parity/settings-web-actions.json).

**Элементы ввода**

- [x] раскрывающийся блок (details) — начальное раскрытие при ошибке или отставании в `SettingsParityTest`.
- [x] переключатели — Android сохранил после касаний приватность и плотность включёнными, вибрацию выключенной. Системный маршрут уведомлений проверен в `SettingsParityTest`. [Android](parity/settings-device-actions.json) · [Chromium](parity/settings-web-actions.json).

**Кнопки (подписи)**

- [x] «Проверить деньги» — в Android и Chromium нажатие отправило один `GET ?run=1`. Индикатор показал ответ ручной проверки при прежнем Health. [Android](parity/settings-device-actions.json) · [Chromium](parity/settings-web-actions.json).

**Данные с сервера**

- [x] `/api/admin/health` — шесть индикаторов и ошибки задач проверены на фикстуре `SettingsParityTest`.
- [x] `/api/admin/money-check` — параметр `run=1`, ошибки и результат в `SettingsParityTest`.
- [x] `/api/admin/rum` — порядок метрик, устройства и единицы в `SettingsParityTest` и `test_ops.RumTest`.
- [x] `/api/passkey/delete` — контракт удаления и список после удаления в `tests/test_passkeys.py`.
- [x] `/api/passkeys` — серверный список и поля проверены в `tests/test_passkeys.py`.

## `static/js/pages/trader.js`

Маршруты, числовая сверка за месяц, снимки и результаты на эмуляторе собраны в [отчёте о профиле](parity/trader.md).

**Механизмы интерфейса**

- [x] ошибка с «Повторить» — `errorBox()` — [TraderProfile.kt](../app/src/main/java/com/kontur/market/TraderProfile.kt), [сайт](parity/trader/web-error.png) и [Android](parity/trader/app-error.png).
- [x] подсказка «?» — `hint()` — [TraderHeader.kt](../app/src/main/java/com/kontur/market/TraderHeader.kt), [сайт](parity/trader/web-hint.png) и [Android](parity/trader/app-hint.png). [Эмулятор](parity/trader/device-hint.png).
- [—] мини-полоса — `minibar()` — Оба вызова `tradesTable` в профиле передают `compactView: true`. Chromium подтвердил карточки между 412 и 1280 CSS px. Полная таблица с `minibar()` доступна в событии и поиске. [Сверка](parity/trader.md).
- [x] окно/шторка (modal, на телефоне — шторка снизу) — `modal()` — [TraderVerdict.kt](../app/src/main/java/com/kontur/market/TraderVerdict.kt), [сайт](parity/trader/web-compare-result.png) и [Android](parity/trader/app-compare-result.png).
- [x] звёздочка «в избранное» — `starBtn()` — [TraderHeader.kt](../app/src/main/java/com/kontur/market/TraderHeader.kt), [сайт](parity/trader/web-watched.png) и [Android](parity/trader/app-watched.png). [Эмулятор](parity/trader/device-watched.png).
- [x] чипы тегов — `tagChips()` — [TraderHeader.kt](../app/src/main/java/com/kontur/market/TraderHeader.kt), [сайт](parity/trader/web-main.png) и [Android](parity/trader/app-main.png).
- [x] панель действий над доком — `toolbar()` — [TraderProfile.kt](../app/src/main/java/com/kontur/market/TraderProfile.kt), [сайт](parity/trader/web-main.png) и [Android](parity/trader/app-main.png).

**Живые элементы разметки**

- [x] сжатая шапка с суммой — `data-head-figure` — [TraderProfile.kt](../app/src/main/java/com/kontur/market/TraderProfile.kt), [сайт](parity/trader/web-stats.png) и [Android](parity/trader/app-stats.png). [Эмулятор](parity/trader/device-month.png).
- [x] цифры-барабаны — `data-roll` — [`TraderHeader.kt`](../app/src/main/java/com/kontur/market/TraderHeader.kt), общий разворот на короткий путь проверен [JUnit](../app/src/test/java/com/kontur/market/SiteMotionParityTest.kt).
- [x] свайп вкладок — `data-swipe-pane` — [TraderProfile.kt](../app/src/main/java/com/kontur/market/TraderProfile.kt), [сайт](parity/trader/web-positions.png) и [Android](parity/trader/app-positions.png). [Эмулятор](parity/trader/device-positions.png).
- [x] свайп вкладок — `data-swipe-tabs` — [Эмулятор](parity/trader/device-actions.json) подтвердил переход из обзора в ставки. Смещение подложки во время жеста и пороги перехода проверены в [`SiteMotionParityTest`](../app/src/test/java/com/kontur/market/SiteMotionParityTest.kt).
- [x] подсказка при наведении — `data-tip` — В Chromium и Android Compose под указателем появилась подсказка гистограммы «70–80¢: 4» и закрылась при уходе мыши. [Сверка](parity/trader.md).

**Элементы ввода**

- [x] ползунок (range) — [TraderVerdict.kt](../app/src/main/java/com/kontur/market/TraderVerdict.kt), [сайт](parity/trader/web-slider.png) и [Android](parity/trader/app-slider.png).
- [x] раскрывающийся блок (details) — [TraderProfile.kt](../app/src/main/java/com/kontur/market/TraderProfile.kt), [сайт](parity/trader/web-crumbs.png) и [Android](parity/trader/app-crumbs.png).
- [x] выпадающий список — [TraderBets.kt](../app/src/main/java/com/kontur/market/TraderBets.kt), [сайт](parity/trader/web-positions.png) и [Android](parity/trader/app-positions.png). [Эмулятор](parity/trader/device-sort.png).
- [x] переключатели — [TraderVerdict.kt](../app/src/main/java/com/kontur/market/TraderVerdict.kt), [сайт](parity/trader/web-compare-diff.png) и [Android](parity/trader/app-compare-diff.png).

**Окна и шторки**

- [x] «Сравнить игроков» — [TraderVerdict.kt](../app/src/main/java/com/kontur/market/TraderVerdict.kt), [сайт](parity/trader/web-compare.png) и [Android](parity/trader/app-compare.png).

**Кнопки (подписи)**

- [x] «Вернуть в состав» — [TraderVerdict.kt](../app/src/main/java/com/kontur/market/TraderVerdict.kt), [сайт](parity/trader/web-restore.png) и [Android](parity/trader/app-restore.png).
- [x] «На скамейку» — [TraderVerdict.kt](../app/src/main/java/com/kontur/market/TraderVerdict.kt), [сайт](parity/trader/web-bench.png) и [Android](parity/trader/app-bench.png).
- [x] «Показать ещё» — [TraderProfile.kt](../app/src/main/java/com/kontur/market/TraderProfile.kt), [сайт](parity/trader/web-load-more.png) и [Android](parity/trader/app-load-more.png).
- [x] «Почему так» — Chromium на компьютере и Pixel 7, а также Compose в Android подтвердили открытие «Оценка игрока», оба GET для выбранного кошелька и закрытие. [Сверка](parity/trader.md).
- [x] «Сравнить» — [TraderHeader.kt](../app/src/main/java/com/kontur/market/TraderHeader.kt), [сайт](parity/trader/web-compare-result.png) и [Android](parity/trader/app-compare-result.png).

**Данные с сервера**

- [x] `/api/autopilot/action` — [TraderProfile.kt](../app/src/main/java/com/kontur/market/TraderProfile.kt), [сайт](parity/trader/web-restore.png) и [Android](parity/trader/app-restore.png).
- [x] `/api/autopilot/player` — [TraderProfile.kt](../app/src/main/java/com/kontur/market/TraderProfile.kt), [сайт](parity/trader/web-verdict.png) и [Android](parity/trader/app-verdict.png).
- [x] `/api/trader` — [TraderProfile.kt](../app/src/main/java/com/kontur/market/TraderProfile.kt), [сайт](parity/trader/web-main.png) и [Android](parity/trader/app-main.png).
- [x] `/api/trader/categories` — [TraderCategories.kt](../app/src/main/java/com/kontur/market/TraderCategories.kt), [сайт](parity/trader/web-categories.png) и [Android](parity/trader/app-categories.png).
- [x] `/api/trader/pnl` — [TraderChart.kt](../app/src/main/java/com/kontur/market/TraderChart.kt), [сайт](parity/trader/web-returns.png) и [Android](parity/trader/app-returns.png).
- [x] `/api/trader/positions` — [TraderProfile.kt](../app/src/main/java/com/kontur/market/TraderProfile.kt), [сайт](parity/trader/web-more.png) и [Android](parity/trader/app-more.png).
- [x] `/api/trader/trades` — [TraderProfile.kt](../app/src/main/java/com/kontur/market/TraderProfile.kt), [сайт](parity/trader/web-trades.png) и [Android](parity/trader/app-trades.png).
- [x] `/api/traders` — [TraderVerdict.kt](../app/src/main/java/com/kontur/market/TraderVerdict.kt), [сайт](parity/trader/web-compare-result.png) и [Android](parity/trader/app-compare-result.png).


## `static/js/pages/traders.js`

[Сверка рейтинга](parity/traders.md) · [Chromium Pixel 7](../../research/ui_audit/traders-parity.cjs) · [JUnit](../app/src/test/java/com/kontur/market/TradersParityTest.kt).

**Механизмы интерфейса**

- [x] ошибка с «Повторить» — `errorBox()` — [`TradersScreen.kt`](../app/src/main/java/com/kontur/market/TradersScreen.kt), локальный ответ 503 и успешный повтор в Chromium.
- [x] подсказка «?» — `hint()` — [`ui/NbTooltip.kt`](../app/src/main/java/com/kontur/market/ui/NbTooltip.kt), общий механизм подтверждён [на эмуляторе](parity/trader/device-hint.png).
- [x] страницы списка — `pager()` — [`TradersScreen.kt`](../app/src/main/java/com/kontur/market/TradersScreen.kt) и [`TradersParityTest.kt`](../app/src/test/java/com/kontur/market/TradersParityTest.kt).
- [x] точки под лентой карточек — `railDots()` — Chromium и Android Compose подтвердили выбор «Трейдер 4». В видимой части ленты показан четвёртый паспорт. [Сверка](parity/traders.md).
- [x] шторка закрывается свайпом вниз — `sheetSwipe()` — Chromium и Android Compose подтвердили закрытие шторки свайпом вниз. Android не отправил черновой фильтр. [Сверка](parity/traders.md).
- [x] звёздочка «в избранное» — `starBtn()` — После короткого правого свайпа кнопка отправила `POST /api/watchlist` для выбранного кошелька. Повторное действие сняло звезду. [Сверка](parity/traders.md).
- [x] свайп строки с действием — `swipeRows()` — В Android короткий ход вправо раскрыл звезду, длинный влево открыл копирование выбранного кошелька. Chromium подтвердил обе ветви. [Сверка](parity/traders.md).

**Живые элементы разметки**

- [x] скраббер — `data-scrub` — [TradersScreen.kt](../app/src/main/java/com/kontur/market/TradersScreen.kt), [кадр сайта](parity/nav-shared/web-period-drag.png), [кадр Android](parity/nav-shared/app-period-drag.png) и [запрос после отпускания](parity/nav-shared/device-gestures.json).
- [x] подсказка при наведении — `data-tip` — В Chromium и Android Compose наведение на сокращённую прибыль открыло полную сумму. Уход указателя закрыл подсказку. [Сверка](parity/traders.md).

**Элементы ввода**

- [x] ползунок (range) — [`TradersFilters.kt`](../app/src/main/java/com/kontur/market/TradersFilters.kt), проверены две границы, подсчёт участников и поля запроса.
- [x] выпадающий список — [`TradersFilters.kt`](../app/src/main/java/com/kontur/market/TradersFilters.kt), выбор метки и размера страницы.
- [x] переключатели — [`TradersFilters.kt`](../app/src/main/java/com/kontur/market/TradersFilters.kt), проверено `active=1`.

**Кнопки (подписи)**

- [x] «Показать» — [`TradersFilters.kt`](../app/src/main/java/com/kontur/market/TradersFilters.kt), запрос с применёнными диапазонами.
- [x] «Сбросить» — [`TradersFilters.kt`](../app/src/main/java/com/kontur/market/TradersFilters.kt), сброс подтверждён без изменения категории и периода.

**Данные с сервера**

- [x] `/api/traders` — [`TradersData.kt`](../app/src/main/java/com/kontur/market/TradersData.kt), локальный тест конкурентного поиска и подборок, [запрос AOSP по прямой ссылке](parity/traders/device-actions.json).

## `static/js/cards.js`

_Статус: [логика Android на фикстурах и локальный веб-прогон](parity/cards.md)._

**Механизмы интерфейса**

- [x] отсчёт времени — `countdown()` — [`MarketCard.kt`](../app/src/main/java/com/kontur/market/MarketCard.kt), [JUnit HomeCardParityTest](../app/src/test/java/com/kontur/market/HomeCardParityTest.kt).
- [x] карточка рынка — `marketCard()` — [`MarketCard.kt`](../app/src/main/java/com/kontur/market/MarketCard.kt), [JUnit HomeCardParityTest](../app/src/test/java/com/kontur/market/HomeCardParityTest.kt), [локальный Playwright Pixel 7](../../research/ui_audit/home-card-parity.cjs).
- [x] перетекание карточки в страницу — `morphFrom()` — Chromium и нативный Compose связали фото с событием после нажатия заголовка. Android сохранил пару при задержанном GET события. [Сверка](parity/cards.md).
- [x] звёздочка «в избранное» — `starBtn()` — Общие MarketStar и CardWatches прошли добавление, удаление и «Вернуть» на событии. Шапка и док обновились вместе. В мобильном Chromium та же последовательность проверена на карточке. [Карточки](parity/cards.md).

**Живые элементы разметки**

- [x] вспышка цены — `data-pay` — [`MarketCard.kt`](../app/src/main/java/com/kontur/market/MarketCard.kt), [JUnit HomeCardParityTest](../app/src/test/java/com/kontur/market/HomeCardParityTest.kt) проверяет порог и направление.
- [x] цифры-барабаны — `data-roll` — [`MarketCard.kt`](../app/src/main/java/com/kontur/market/MarketCard.kt), [общие жесты и вибрация](parity/nav-shared.md) и [JUnit SharedGesturesTest](../app/src/test/java/com/kontur/market/SharedGesturesTest.kt).
- [x] подсказка при наведении — `data-tip` — Chromium и нативный Compose проверили открытие причины «мало сделок», зазор 8 и закрытие при уходе указателя. [Сверка](parity/cards.md).
- [x] отсчёт — `data-until` — [`MarketCardData.kt`](../app/src/main/java/com/kontur/market/MarketCardData.kt), [JUnit HomeCardParityTest](../app/src/test/java/com/kontur/market/HomeCardParityTest.kt) проверяет формат и истечение.

**Элементы ввода**

- [x] переключатели — [`MarketCard.kt`](../app/src/main/java/com/kontur/market/MarketCard.kt), [JUnit HomeCardParityTest](../app/src/test/java/com/kontur/market/HomeCardParityTest.kt), [локальный Playwright Pixel 7](../../research/ui_audit/home-card-parity.cjs) проверяют переключение суммы и стороны.

**Данные с сервера**

- [x] `/api/book` — [`MarketCard.kt`](../app/src/main/java/com/kontur/market/MarketCard.kt), [JUnit HomeCardParityTest](../app/src/test/java/com/kontur/market/HomeCardParityTest.kt), [локальный Playwright Pixel 7](../../research/ui_audit/home-card-parity.cjs) проверяют один запрос и три уровня стакана.
- [x] `/api/order` — [`MarketCard.kt`](../app/src/main/java/com/kontur/market/MarketCard.kt), [JUnit HomeCardParityTest](../app/src/test/java/com/kontur/market/HomeCardParityTest.kt), [локальный Playwright Pixel 7](../../research/ui_audit/home-card-parity.cjs) проверяют тело запроса, блокировку повтора и локальный ответ.


## `static/js/core.js`

[Сверка и наблюдения](parity/core.md).

**Механизмы интерфейса**

- [x] окно подтверждения — `confirmBox()` — NbSheet и AdminPage. Проверены подтверждение и отмена отзыва приглашения. [Сверка](parity/core.md).
- [x] пустое состояние с рисунком — `emptyBox()` — TraderProfile и AdminPage. Проверены пустые списки. [Сверка](parity/core.md).
- [x] ошибка с «Повторить» — `errorBox()` — ErrorCard. Сверены ошибка и повтор на главной. [Сверка](parity/core.md).
- [x] защита от двойной отправки — `guardSubmit()` — Ticket. При двух нажатиях ушёл один POST на $25. [Сверка](parity/core.md).
- [x] подсказка «?» — `hint()` — NbTooltip и TraderProfile. В профиле по нажатию открылось пояснение. [Сверка](parity/core.md).
- [x] мини-полоса — `minibar()` — Общие полосы суммы, цены и акций в таблицах события и поиска. Chromium подтвердил шесть ширин, `TradeMiniBarParityTest` — знаменатели и пределы 2–100 %. [Сверка](parity/core.md).
- [x] окно/шторка (modal, на телефоне — шторка снизу) — `modal()` — NbSheet. Проверены шторки билета, настроек и пользователя. [Сверка](parity/core.md).
- [x] страницы списка — `pager()` — TradersData и TradersScreen. Параметры страницы, размера и порядка покрыты TradersParityTest. [Сверка](parity/core.md).
- [x] «назад» закрывает слой — `pushLayer()` — NbSheet. Системная кнопка закрыла верхний билет и отдельно вызвала подтверждение в несохранённом редакторе. [Сверка](parity/core.md).
- [x] шторка тянется за ручку — `sheetDrag()` — NbSheet. Перетягивание вверх раскрыло редактор настроек. [Сверка](parity/core.md).
- [x] шторка закрывается свайпом вниз — `sheetSwipe()` — NbSheet. Свайп вниз из тела закрыл билет. [Сверка](parity/core.md).
- [x] мини-график (спарклайн) — `spark()` — AutopilotTeam и Canvas. Сверены мини-графики карточек состава. [Сверка](parity/core.md).
- [x] звёздочка «в избранное» — `starBtn()` — TraderProfile и Lists. Переключение подтверждено записью ключа в избранное. [Сверка](parity/core.md).
- [x] чипы тегов — `tagChips()` — Цветные подписи отображают признаки трейдера и сделки. Переход в тему выполняется отдельной строкой результата поиска. Chromium и Compose проверили подписи и маршрут. [Сверка](parity/core.md).

**Живые элементы разметки**

- [x] скраббер — `data-scrub` — NbScrubSegment. Проверены отмена и отпускание на другом периоде. [Сверка](parity/core.md).
- [x] подсказка при наведении — `data-tip` — Chromium и нативный Compose проверили появление и закрытие общих подсказок на сумме рейтинга и интервале профиля. [Сверка](parity/core.md).

**Элементы ввода**

- [x] переключатели — SiteControls. Проверены смена периода и отмена перетягивания. [Сверка](parity/core.md).

**Кнопки (подписи)**

- [x] «Отмена» — AdminPage. Отмена оставила приглашение действительным. [Сверка](parity/core.md).
- [x] «Повторить» — HomeScreen и ErrorCard. Проверены подпись и повторная загрузка веб-эталона. [Сверка](parity/core.md).

**Данные с сервера**

- [x] `/api/session` — App. Состояние сессии перечитано после регистрации по приглашению. [Сверка](parity/core.md).
- [x] `/api/watchlist` — Lists и TraderProfile. На устройстве записан запрос с ключом трейдера. [Сверка](parity/core.md).

## `static/js/layout.js`

[Сверка и наблюдения](parity/layout.md).

**Механизмы интерфейса**

- [x] защита от двойной отправки — `guardSubmit()` — AccountMoneyDialog блокирует повтор; при подтверждении в автопилоте зафиксирован один POST. [Сверка](parity/layout.md).
- [ ] вибрация — `haptic()` — при включении настройки запрос на 20 мс проходит через `NbHaptics`, выключение блокирует запрос. [Тест передачи рисунков и выключателей](../app/src/test/java/com/kontur/market/SiteHapticsParityTest.kt). Физический отклик мотора не проверен.
- [x] подтверждение удержанием — `holdConfirm()` — AccountMoneyDialog и HoldButton. В Портфеле проверены стадии удержания вывода. [Сверка](parity/layout.md).
- [x] окно/шторка (modal, на телефоне — шторка снизу) — `modal()` — SiteMenu, SiteAccountMenu и SiteBell. Данные меню и действия в открытом слое проверены на Android. [Сверка](parity/layout.md).
- [x] скрытие сумм — `privacyOn()` — DisplayPrefs и SettingsPage. Проверены исходные суммы и маскирование. [Сверка](parity/layout.md).
- [x] «назад» закрывает слой — `pushLayer()` — NbSheet. Системная кнопка закрывает меню счёта с возвратом на ту же страницу. [Сверка](parity/layout.md).
- [x] плотность списка — `setDensity()` — В плотной таблице сделок соседние строки стали ближе на 8 dp. Настройка восстановилась при повторном чтении хранилища. [Сверка](parity/layout.md).
- [x] скрытие сумм — `setPrivacy()` — SettingsPage сохраняет выбор режима сумм. Проверка настройки описана в settings и nav-money. [Сверка](parity/layout.md).
- [x] свайп строки с действием — `swipeRows()` — SiteBell и SwipeRow. На эмуляторе свайп убрал уведомление 7. [Сверка](parity/layout.md).

**Живые элементы разметки**

- [x] скрытие сумм — `data-privacy-state` — SettingsPage. Проверены состояния «вкл» и «выкл» и их связь с настройкой. [Сверка](parity/layout.md).
- [x] подсказка при наведении — `data-tip` — Chromium и события мыши Android показали полный заголовок пина и закрыли подсказку после ухода указателя. [Сверка](parity/layout.md).

**Элементы ввода**

- [x] раскрывающийся блок (details) — В мобильном Chromium «Ещё 1» показывает и скрывает пятую запись, сохраняя меню открытым. Нажатие снаружи и переход по уведомлению закрывают его. Раскрытие и сворачивание проверены и в Compose. [Сверка](parity/layout.md).
- [x] переключатели — SiteBell. Переключение на «Поиски» отфильтровало записи. [Сверка](parity/layout.md).

**Окна и шторки**

- [x] «Вход в Nebula» — PilotLoginSheet. Заголовок проверен в гостевом сценарии автопилота. [Сверка](parity/layout.md).
- [x] «Меню» — SiteMenu. Состав ссылок соответствует роли пользователя; используется общий NbSheet. [Сверка](parity/layout.md).
- [x] «Смена пароля» — SettingsPassword. Проверены форма и валидация. [Сверка](parity/layout.md).

**Кнопки (подписи)**

- [x] «Войти» — PilotLoginSheet. Гостевой вход и кнопка воспроизведены в сценарии автопилота. [Сверка](parity/layout.md).
- [ ] «Войти по отпечатку или лицу» — Кнопка входа и работа с ответом Credential Manager прошли проверку с тестовым провайдером. Ожидается физическая проверка биометрии. [Сверка](parity/passkey.md).
- [x] «Выйти» — SiteAccountMenu. Кнопка видна в меню авторизованного пользователя на устройстве. [Сверка](parity/layout.md).
- [x] «Пополнить» — AccountMoneyDialog. Пополнение на $100 подтверждено журналом автопилота. [Сверка](parity/layout.md).
- [x] «Создать и войти» — InitialAccountScreen. Ошибка повтора не отправила запрос, исправленная форма открыла сессию. [Эмулятор](parity/layout/device-setup.json). [Сверка](parity/layout.md).
- [x] «Сохранить пароль» — SettingsPassword. Kotlin-тесты проверяют валидацию и поля серверной формы. [Сверка](parity/layout.md).

**Данные с сервера**

- [x] `/api/account/` — AccountMoneyDialog. Проверены поле суммы, ID счёта и запрос пополнения. [Сверка](parity/layout.md).
- [x] `/api/accounts/summary` — SiteAccountMenu. Сумма $979,46 совпала в обеих реализациях. [Сверка](parity/layout.md).
- [x] `/api/auth/login` — PilotLoginSheet и SiteSessionCommands передают логин и пароль один раз. Проверены повторная отправка и ошибка сервера, в браузере воспроизведён выход и вход. [Android-тест](../app/src/test/java/com/kontur/market/SiteSessionCommandsTest.kt) · [Браузер](parity/layout/web-session.json).
- [x] `/api/auth/logout` — App и Passkeys. Контракт выхода проверен на контролируемом клиенте. [Сверка](parity/layout.md).
- [x] `/api/auth/password` — SettingsPassword. Веб-форма и Kotlin-тест передают current и password. [Сверка](parity/layout.md).
- [x] `/api/auth/setup` — InitialAccountScreen. Проверены один POST и последующее чтение сессии. [Эмулятор](parity/layout/device-setup.json). [Сверка](parity/layout.md).
- [x] `/api/event` — [SiteMarketPins.kt](../app/src/main/java/com/kontur/market/SiteMarketPins.kt) берёт цену первого открытого контракта. В Chromium и Kotlin проверены срок кеша и обновление цены. [Журнал](parity/layout/market-pins.json) · [Сверка](parity/layout.md).
- [x] `/api/hot` — SiteHotStrip и HomeScreen. Данные ленты приходят из того же списка трейдеров; движение ленты требует отдельной сверки. [Сверка](parity/layout.md).
- [x] `/api/notifications` — SiteBell. На устройстве получены семь уведомлений и сводка. [Сверка](parity/layout.md).
- [x] `/api/notifications/hide` — SiteBell. После свайпа выбранной строки отправлен ID 7. [Сверка](parity/layout.md).
- [x] `/api/notifications/read` — SiteBell. Семь непрочитанных записей дали один запрос отметки. [Сверка](parity/layout.md).

## `static/js/livechart.js`

Сверены браузер, тесты Kotlin и приложение на эмуляторе. [Результаты](parity/livechart.md)

**Элементы ввода**

- [x] переключатели — [RoundScreen.kt](../app/src/main/java/com/kontur/market/RoundScreen.kt), [проверка на Android](parity/livechart/device-actions.json).

**Кнопки (подписи)**

- [x] «Линия» — [RoundScreen.kt](../app/src/main/java/com/kontur/market/RoundScreen.kt), [проверка на Android](parity/livechart/device-actions.json).
- [x] «Свечи» — [RoundScreen.kt](../app/src/main/java/com/kontur/market/RoundScreen.kt), [проверка на Android](parity/livechart/device-actions.json).

**Данные с сервера**

- [x] `/api/crypto-round` — [RoundScreen.kt](../app/src/main/java/com/kontur/market/RoundScreen.kt), [проверка на Android](parity/livechart/device-actions.json).

## `static/js/palette.js`

Быстрый слой, история, команды и предпросмотр реализованы. Модель результатов и маршруты проверены на фикстурах. [Сверка Palette](parity/palette.md).

**Механизмы интерфейса**

- [x] палитра поиска — `openPalette()` — Android открыл историю, отработал ввод и переход «ещё 65». [Слой](../app/src/main/java/com/kontur/market/SearchPalette.kt) · [Журнал](parity/browse-search-device.json).
- [x] «назад» закрывает слой — `pushLayer()` — AndroidX Back закрыл палитру с раскрытым действием строки. Следующее нажатие передано исходному экрану. [Compose-проверка](../app/src/test/java/com/kontur/market/PaletteSurfaceTest.kt) · [Chromium](parity/browse-search-dom.json).
- [x] шторка закрывается свайпом вниз — `sheetSwipe()` — Короткое движение из поля оставило шторку открытой, длинное от начала списка закрыло её. Широкая палитра осталась открытой после того же жеста. [Compose-проверка](../app/src/test/java/com/kontur/market/PaletteSurfaceTest.kt).
- [x] звёздочка «в избранное» — `starBtn()` — действие широкого предпросмотра отправляет `kind/key/on`. [Compose-проверка](../app/src/test/java/com/kontur/market/SearchInteractionsTest.kt).
- [x] свайп строки с действием — `swipeRows()` — Два свайпа влево удалили запрос и открытие из истории. Обработчики отправили `kind=query` с фразой и `kind=open` с полным ключом. Палитра осталась открытой. [Compose-проверка](../app/src/test/java/com/kontur/market/PaletteSurfaceTest.kt) · [Chromium](parity/browse-search-dom.json).
- [x] чипы тегов — `tagChips()` — В широком предпросмотре показаны первые четыре темы рынка. После выбора трейдера появились его переведённые метки и чип стиля. [Compose-проверка](../app/src/test/java/com/kontur/market/PaletteSurfaceTest.kt).

**Элементы ввода**

- [x] переключатели — Кнопки `@ трейдеров` и `# теги` меняют префикс, `Ctrl+Enter` открывает полный поиск по изменённой фразе. [Compose-проверка](../app/src/test/java/com/kontur/market/SearchRecoveryTest.kt).

**Кнопки (подписи)**

- [x] «Копировать» — открывает мастер с `leader` из предпросмотра. [Compose-проверка](../app/src/test/java/com/kontur/market/SearchInteractionsTest.kt).
- [x] «Купить Да» — запускает маршрут рынка и однократную запись посещения. [Compose-проверка](../app/src/test/java/com/kontur/market/SearchInteractionsTest.kt).
- [x] «Купить Нет» — действие передаёт `outcome=1` и записывает одно посещение. [Compose-проверка](../app/src/test/java/com/kontur/market/SearchInteractionsTest.kt).
- [x] «На скамейку» — Android отправляет `wallet/action` один раз за запрос. Гостю открывается вход. [Compose-проверка](../app/src/test/java/com/kontur/market/SearchInteractionsTest.kt).
- [x] «Открыть» — проверены маршруты рынка и тега из предпросмотра. [Compose-проверка](../app/src/test/java/com/kontur/market/SearchInteractionsTest.kt).
- [x] «Очистить» — Крестик очищает поле и возвращает историю. Кнопка группы отдельно очищает недавние запросы. [Compose-проверка](../app/src/test/java/com/kontur/market/SearchRecoveryTest.kt).
- [x] «Повторить» — После сбоя кнопка повторяет короткий запрос к тому же адресу с исходной фразой. [Compose-проверка](../app/src/test/java/com/kontur/market/SearchRecoveryTest.kt).
- [x] «Профиль» — открывается маршрут трейдера и пишется одно посещение. [Compose-проверка](../app/src/test/java/com/kontur/market/SearchInteractionsTest.kt).

**Данные с сервера**

- [x] `/api/autopilot/action` — из Compose отправлялся один POST с `wallet` и `action=bench`, повтор во время ожидания подавлен. [Compose-проверка](../app/src/test/java/com/kontur/market/SearchInteractionsTest.kt).
- [x] `/api/search` — путь, структура ответа, распознанные ссылки и распределение групп проверены в [SearchParityTest](../app/src/test/java/com/kontur/market/SearchParityTest.kt).
- [x] `/api/search/home` — Android загрузил историю при открытии палитры. Структура ответа покрыта JVM. [Журнал](parity/browse-search-device.json).
- [x] `/api/search/recent/clear` — Палитра отправляет один POST с пустым объектом. После ответа исчезают недавние запросы, раздел «Вы открывали» остаётся. [Compose-проверка](../app/src/test/java/com/kontur/market/SearchRecoveryTest.kt).
- [x] `/api/search/recent/forget` — для запроса и открытия проверены `kind` и `value` в [SearchParityTest](../app/src/test/java/com/kontur/market/SearchParityTest.kt).
- [x] `/api/search/visit` — переход к трейдеру формирует тело с ссылкой и видом, а команды не записываются. [SearchParityTest](../app/src/test/java/com/kontur/market/SearchParityTest.kt).

## `static/js/passkey.js`

Сверены доступные точки входа и нативный механизм. Контракты и ограничения описаны в [отчёте о ключах доступа](parity/passkey.md).

**Механизмы интерфейса**

- [—] окно/шторка (modal, на телефоне — шторка снизу) — `modal()` — устаревший вызов охраняет `data-passkeys`. Chromium подтвердил отсутствие точки входа в мобильном и настольном меню. [Сверка](parity/passkey.md) · [Chromium](parity/settings-web-actions.json).

**Окна и шторки**

- [—] «Ключи доступа» — отдельное окно недостижимо в обоих меню. В текущем веб-интерфейсе доступен раздел входа в «Настройках». [Сверка](parity/passkey.md) · [Chromium](parity/settings-web-actions.json).

**Кнопки (подписи)**

- [x] «Войти паролем» — В Compose нажатие завершило сеанс, открыло гостевую главную и позволило выбрать вход паролем. [Сверка](parity/passkey.md).
- [—] «Добавить ключ этого устройства» — подпись принадлежит недостижимому старому окну. Chromium подтвердил рабочую кнопку «Добавить ещё одно устройство» в разделе входа. [Сверка](parity/passkey.md) · [Chromium](parity/settings-web-actions.json).
- [ ] «Открыть по отпечатку» — Программные запрос и повтор после отмены подтверждены тестовым провайдером. Физическая биометрия остаётся открытой по согласованию с владельцем. [Сверка](parity/passkey.md).

**Данные с сервера**

- [x] `/api/auth/logout` — Проверены запрос выхода, обработка ошибки и повторное нажатие на тестовом API. [Сверка](parity/passkey.md).
- [x] `/api/passkey/delete` — локально проверены получение списка и удаление в `tests/test_passkeys.py`.
- [x] `/api/passkey/login` — серверная подпись и Android origin в `tests/test_passkeys.py`.
- [x] `/api/passkey/login/options` — сервер выдаёт одноразовый challenge, `tests/test_passkeys.py`.
- [x] `/api/passkey/register` — регистрация и Android origin в `tests/test_passkeys.py`.
- [x] `/api/passkey/register/options` — получение параметров и регистрация в `tests/test_passkeys.py`.
- [x] `/api/passkeys` — список и удаление ключа в `tests/test_passkeys.py`.

## `static/js/pwa.js`

Chromium прошёл цикл регистрации, получения и удаления тестового уведомления. Для доставки в Service Worker событие подано локально. В Android уведомления показывает NotifyWorker. [Сверка PWA](parity/pwa.md)

**Механизмы интерфейса**

- [—] окно/шторка (modal, на телефоне — шторка снизу) — `modal()` — браузер показывает инструкцию по добавлению сайта на главный экран. Она воспроизведена с iPhone User-Agent. В установленном APK пользователь уже прошёл установку. [Сверка PWA](parity/pwa.md).

**Живые элементы разметки**

- [x] скрытие сумм — `data-privacy-state` — `menuRows()` используется в «Настройках». Касание в APK переключило индикатор на «вкл» и сохранило `hideMoney=true`. [Сверка PWA](parity/pwa.md) · [Android](parity/settings-device-actions.json).

**Элементы ввода**

- [x] переключатели — состояния браузера в Chromium, выбор системного запроса или настроек в `SettingsParityTest`.

**Окна и шторки**

- [—] «Nebula на главный экран» — заголовок браузерной инструкции виден в мобильном сценарии. В локальном Chromium подтверждены установка PWA, запуск и удаление. У нативного приложения эту задачу выполняет установщик Android. [Журнал](parity/pwa-browser-actions.json).

**Данные с сервера**

- [—] `/api/push/key` — Chromium получил действительный публичный VAPID-ключ для PushManager. Этот шаг относится к регистрации браузера. Нативный клиент читает `/api/notifications` с cookie. [Журнал](parity/pwa-browser-actions.json).
- [≈] `/api/push/subscribe` — успешная регистрация через браузерный PushManager, сервер и БД проверена на локальной фикстуре. При отклонении регистрации сайт ошибочно показывает «вкл», что по решению владельца зафиксировано в отчёте. В APK фоновые уведомления зависят от расписания WorkManager с интервалом от 15 минут. Владелец подтвердил, что пока оставляет фоновый опрос. [Журнал Android](parity/pwa-android-device.json). [Сверка PWA](parity/pwa.md).
- [x] `/api/push/unsubscribe` — после отключения в Chromium подписка удалена из браузера и БД. В APK проверен системный эквивалент: на Android 9 отключение меняет важность канала на NONE, повторное включение восстанавливает показ. [Браузер](parity/pwa-browser-actions.json) · [Android](parity/pwa-android-device.json).

## `static/js/trades.js`

Общие таблицы Истории в Автопилоте и Copy и контракт котировки описаны в [сверке сделок и ставок](parity/trades.md).

**Механизмы интерфейса**

- [x] таблица движения денег — `activityTable()` — данные журнала, чеки и задержка в `CopyParityTest`, открытие в Chromium.
- [x] таблица ставок — `betsTable()` — детали Web в Chromium, открытые и закрытые Android-состояния в отчёте Автопилота.
- [x] «назад» закрывает слой — `pushLayer()` — AndroidX Back первым закрыл сделку, следующим нажатием вернул лицевую сторону ранее открытой карточки. После закрытия обеих деталей возврат передался навигации. [Сверка](parity/trades.md).

**Элементы ввода**

- [x] переключатели — таблица использует фильтры работы с сервером и кнопку раскрытия, проверены данные из выбранного статуса.

**Данные с сервера**

- [x] `/api/quote` — запрос только при раскрытии, тело подтверждено Chromium и `TradeExitQuotesTest`.

## `static/js/ui-lab.js`

_Статус: Chromium на локальных фикстурах, JVM и существующий тест PNG. [Отчёт](parity/ui-lab.md)._

**Механизмы интерфейса**

- [x] выпадающие списки — `enhanceCombos()` — В Android-билете проверены фокус поля, пустая выдача, поиск кириллицей и котировка с `condition` и `token` выбранного контракта. [Compose-проверка](../app/src/test/java/com/kontur/market/UiLabSurfaceTest.kt) · [Сверка](parity/ui-lab.md).
- [x] окно/шторка (modal, на телефоне — шторка снизу) — `modal()` — [NbSheet.kt](../app/src/main/java/com/kontur/market/ui/NbSheet.kt), [жесты и состояния автопилота](parity/autopilot.md). Десктопное окно не сверялось.
- [x] плотность списка — `setDensity()` — Настройка меняет фактическую геометрию строк сделок и восстанавливается через `SettingsDensity.load`. [Compose-проверка](../app/src/test/java/com/kontur/market/UiLabSurfaceTest.kt) · [Сверка](parity/ui-lab.md).
- [x] картинка итога (поделиться) — `shareCard()` — [PortfolioWidgets.kt](../app/src/main/java/com/kontur/market/PortfolioWidgets.kt), [портфель](parity/portfolio.md), Chromium проверяет PNG 1200 × 630.
- [x] знакомство (подсказки по шагам) — `tour()` — В Compose на 824 dp первый шаг сохранил позицию, «Дальше» переключило две цели, завершение сохранилось при повторном открытии. [Compose-проверка](../app/src/test/java/com/kontur/market/UiLabSurfaceTest.kt) · [Chromium и Android](parity/ui-lab.md).

**Живые элементы разметки**

- [x] удержание «+/−» с ускорением — `data-repeat` — [RepeatButton.kt](../app/src/main/java/com/kontur/market/ui/RepeatButton.kt), [сценарий и тест](parity/ui-lab.md).
- [x] подсказка при наведении — `data-tip` — `MotionEvent` мыши открыл и закрыл подпись пина через общий `NbTooltip`. Подсказка настроек проверена отдельно. [Пин](../app/src/test/java/com/kontur/market/UiLabSurfaceTest.kt) · [Настройки](../app/src/test/java/com/kontur/market/SettingsGestureParityTest.kt).

**Окна и шторки**

- [x] «Горячие клавиши» — [SiteKeyHost.kt](../app/src/main/java/com/kontur/market/ui/SiteKeyHost.kt), [Chromium, JVM и открытие клавишей на Android](parity/ui-lab.md).

**Кнопки (подписи)**

- [x] «Пропустить» — В Compose на 824 dp пропуск сохранился для тура рейтинга после открытия страницы. Тур Автопилота остался доступен. [Compose-проверка](../app/src/test/java/com/kontur/market/UiLabSurfaceTest.kt).

**Данные с сервера**

- [x] `/api/event` — [EventLinkPreview.kt](../app/src/main/java/com/kontur/market/EventLinkPreview.kt), [Chromium и 5 JVM-сценариев](parity/ui-lab.md). Подтверждены единый GET для одного slug и повтор после ошибки.

## `static/js/ui-motion.js`

[Перенос движения](parity/ui-motion.md) · [Исполняемые сравнения](../app/src/test/java/com/kontur/market/SiteMotionParityTest.kt).

**Механизмы интерфейса**

- [x] перетекающая подложка переключателя — `glide()` — [`ui/NbGlide.kt`](../app/src/main/java/com/kontur/market/ui/NbGlide.kt), ведущий край, длительность и начало/конец подтверждены [Chromium](../../research/ui_audit/traders-parity.cjs) и [JUnit](../app/src/test/java/com/kontur/market/SiteMotionParityTest.kt).

**Живые элементы разметки**

- [x] цифры-барабаны — `data-roll` — [`ui/RollText.kt`](../app/src/main/java/com/kontur/market/ui/RollText.kt), короткий оборот и направление подтверждены в JUnit.

**Элементы ввода**

- [x] ползунок (range) — [`ui/NbSlider.kt`](../app/src/main/java/com/kontur/market/ui/NbSlider.kt), [жест диапазона](parity/nav-shared.md), двойная граница и гистограмма в [`TradersParityTest.kt`](../app/src/test/java/com/kontur/market/TradersParityTest.kt).

## `static/js/ui-nav.js`

Действия дока и меню проверены в мобильном Chromium. Удержание паузы, свайп вкладки и скраббер проверены на Android по отдельным сценариям. [Сверка общего дока и навигации](parity/nav-bars.md).

**Механизмы интерфейса**

- [x] шторка с тремя высотами — `detents()` — [Ticket](../app/src/main/java/com/kontur/market/Ticket.kt) включает для билета 160 dp, 62 % и 94 % высоты. Проверены выбор ближайшей позиции и быстрый жест. Половина и раскрытие также проверены на устройстве. [Тест положений](../app/src/test/java/com/kontur/market/TicketDetentTest.kt) · [Билет](parity/event.md).
- [x] нижний док — `dock()` — по просьбе владельца в Android все шесть кнопок остаются на месте при прокрутке. Поиск доступен в шапке. [Панель и проверки](parity/nav-bars.md).
- [x] переворачивающиеся карточки — `flipCards()` — Chromium и тест Compose подтвердили обе стороны карточек и восстановление по Back в порядке, обратном открытию. [Сверка](parity/nav-reveal.md).
- [ ] вибрация — `haptic()` — `NbHaptics` передаёт одиночные импульсы и последовательности Android. Действия автопилота передают для ошибки 30–60–30 мс. [Программный тест](../app/src/test/java/com/kontur/market/SiteHapticsParityTest.kt). Физический отклик мотора не проверен.
- [x] долгое нажатие → меню — `longPress()` — Обработчики удержания и выбора при отпускании проверены касанием карточки рынка и строки рейтинга в Compose. [Сценарии](parity/nav-gestures.md).
- [x] скрытие сумм — `privacy()` — Жест раскрывает скрытые значения на время касания. Проверены отпускание в портфеле и дайджесте, а также отмена в билете. В Android используется маска из точек, на сайте — размытие. [Сверка](parity/nav-money.md).
- [x] потяни, чтобы обновить — `pullToRefresh()` — Общая область обновления повторяет чтения текущего маршрута. Встроенные списки используют индикатор приложения и собственные запросы. Проверены веб-портфель и нативные уведомления. [Сверка](parity/nav-gestures.md).
- [x] скраббер (ведение пальцем по шкале) — `scrubber()` — перетягивание периода в рейтинге, отмена и запрос после отпускания. [Проверка Android](parity/nav-shared/device-gestures.json).
- [x] сжатие при прокрутке — `shrinkOnScroll()` — Chromium и Compose проверили сжатие мостика при прокрутке широкого экрана и восстановление исходного размера. [Сверка](parity/nav-bars.md).
- [x] свайп вкладок — `swipeTabs()` — На событии, Автопилоте и в профиле трейдера подложка следует за пальцем; отпускание выбирает соседнюю вкладку. Полоса, график и содержимое принимают разные жесты. [Сверка](parity/nav-bars.md).
- [x] бегущая строка — `ticker()` — в исходнике это таймер событий и вспышка цены. Секунды, окончание и изменение цены проверены в [сверке](parity/nav-money.md).
- [x] панель действий над доком — `toolbar()` — Действия над доком проверены в портфеле, Автопилоте, событии и профиле трейдера на локальных данных. [Сверка](parity/nav-bars.md).
- [x] карточка трейдера при наведении/нажатии — `traderHover()` — Предпросмотр добавлен к ссылкам трейдеров в поиске, сделках, составе, копиях и на главной. Chromium и Compose проверили наведение, фокус клавиатуры и один GET для повторного просмотра. Нажатие в поиске открывает профиль. [Сверка](parity/nav-reveal.md).

**Живые элементы разметки**

- [x] скраббер — `data-scrub` — эквивалент шкалы рейтинга. [Проверка Android](parity/nav-shared/device-gestures.json).
- [x] свайп вкладок — `data-swipe-pane` — переход по свайпу области содержимого. [Событие](parity/event/device-actions.json) и [трейдер](parity/trader/device-actions.json).
- [x] свайп вкладок — `data-swipe-tabs` — после отпускания обновляется выбранная вкладка. [Событие](parity/event/device-actions.json) и [трейдер](parity/trader/device-actions.json).
- [x] отсчёт — `data-until` — обновление подписи и завершение проверены в [сверке](parity/nav-money.md).

## `static/js/ui-shell.js`

[Сверка оболочки](parity/ui-shell.md).

**Механизмы интерфейса**

- [x] живая капсула — `capPulse()` — Три теста SiteDeliveryParityTest прошли с локальным SSE, уходом в фон и возобновлением с Last-Event-ID. [Сверка](parity/ui-shell.md).
- [ ] вибрация — `haptic()` — событие копирования передаёт 12–50–12 мс. В Android API это `[0, 12, 50, 12]` с начальной паузой длиной 0 мс. [Программный тест](../app/src/test/java/com/kontur/market/SiteHapticsParityTest.kt). Физический отклик мотора не проверен.

**Живые элементы разметки**

- [x] живая капсула — `data-cap` — [`AutopilotCapsule.kt`](../app/src/main/java/com/kontur/market/AutopilotCapsule.kt), [сайт](parity/autopilot/web-risk-capsule.png) и [сверка](parity/autopilot.md).
- [x] сжатая шапка с суммой — `data-head-figure` — Капсула пересчитывается при уходе заголовка выше панели и прокрутке дальше 120 dp, меняет сумму либо вероятность и скрывается при возврате. Проверены 120/121 dp, перенос заголовка и курсор события. [Сверка](parity/nav-bars.md).
- [x] цифры-барабаны — `data-roll` — [`ui/RollText.kt`](../app/src/main/java/com/kontur/market/ui/RollText.kt) и [`SiteMotionParityTest.kt`](../app/src/test/java/com/kontur/market/SiteMotionParityTest.kt).
- [x] подсказка при наведении — `data-tip` — Полное название появляется при фактическом переполнении заголовка. Chromium и Compose проверили показ и закрытие при движении мыши. В поисковой выдаче короткое название не открыло подсказку. [Сверка](parity/ui-shell.md).

**Элементы ввода**

- [—] переключатели — В ui-shell.js переключаются CSS-классы `below`, `on` и `cap-on` у подсказки и капсулы. Отдельный переключатель в форме отсутствует. [Источник](../../static/js/ui-shell.js).

## `static/js/nav/bars.js`

Управление нижним доком, открытие меню и возврат проверены в мобильном Chromium. Скраббер и переходы вкладок подтверждены на Android. [Сверка общего дока и навигации](parity/nav-bars.md).

**Механизмы интерфейса**

- [x] нижний док — `dock()` — по просьбе владельца в Android все шесть кнопок остаются на месте при прокрутке. Поиск доступен в шапке. [Панель и проверки](parity/nav-bars.md).
- [x] удержание кнопки — `holdTo()` — удержание паузы открыло варианты без отправки, короткое действие осталось отдельным. [Журнал Android](parity/autopilot/device-actions.json).
- [x] скраббер (ведение пальцем по шкале) — `scrubber()` — перемещение по периодам, отмена и запрос при отпускании. [Проверка Android](parity/nav-shared/device-gestures.json).
- [x] сжатие при прокрутке — `shrinkOnScroll()` — На широком экране шапка Автопилота остаётся закреплённой. Chromium проверил интервал 0–160 px, Compose проверил уменьшение на 0/80/160 dp и возврат. [Сверка](parity/nav-bars.md).
- [x] свайп вкладок — `swipeTabs()` — Подложка события интерполирует положение и ширину между вкладками. Граница, медленный и быстрый свайпы, выбор после отпускания и защита полосы проверены. [Сверка](parity/nav-bars.md).
- [x] панель действий над доком — `toolbar()` — Проверены переключение/настройки/деньги Автопилота, четыре действия счетов портфеля, звёзды события и трейдера. [Сверка](parity/nav-bars.md).

**Живые элементы разметки**

- [x] скраббер — `data-scrub` — нативный эквивалент шкалы проверен. [Проверка Android](parity/nav-shared/device-gestures.json).
- [x] свайп вкладок — `data-swipe-pane` — переход по свайпу области содержимого. [Событие](parity/event/device-actions.json) и [трейдер](parity/trader/device-actions.json).
- [x] свайп вкладок — `data-swipe-tabs` — после свайпа вкладка активируется. [Событие](parity/event/device-actions.json) и [трейдер](parity/trader/device-actions.json).

**Элементы ввода**

- [x] переключатели — Сегмент выбора периода использует `data-scrub`. Движение пальца, отпускание и отмена после начала жеста проверены для реального графика события. [Проверка](../app/src/test/java/com/kontur/market/EventInteractionsTest.kt).

## `static/js/nav/gestures.js`

[Сверка и наблюдения](parity/nav-gestures.md).

**Механизмы интерфейса**

- [x] шторка с тремя высотами — `detents()` — [Ticket](../app/src/main/java/com/kontur/market/Ticket.kt) включает для билета 160 dp, 62 % и 94 % высоты. Проверены выбор ближайшей позиции и быстрый жест. Половина и раскрытие также проверены на устройстве. [Тест положений](../app/src/test/java/com/kontur/market/TicketDetentTest.kt) · [Билет](parity/event.md).
- [ ] вибрация — `haptic()` — `NbHaptics` получает 8/12 мс для порога и действия свайпа, 18/6 мс для открытия меню и выбора действия, 8 мс для порога обновления в автопилоте. [Тест передачи](../app/src/test/java/com/kontur/market/SiteHapticsParityTest.kt). Физический отклик мотора не проверен.
- [x] удержание кнопки — `holdTo()` — HoldToAction и AutopilotChrome. Удержание открыло срок паузы без преждевременной отправки. [Сверка](parity/nav-gestures.md).
- [x] долгое нажатие → меню — `longPress()` — Реальные MotionEvent открыли меню рынка и трейдера, переместили палец на пункт и запустили по одному переходу при отпускании. [Сверка](parity/nav-gestures.md).
- [x] потяни, чтобы обновить — `pullToRefresh()` — Потягивание сверху повторяет GET уведомлений, удерживая открытой ту же страницу. Короткий жест не вызвал запроса. Мобильный Chromium проверяет также отмену. [Сверка](parity/nav-gestures.md).
- [x] «назад» закрывает слой — `pushLayer()` — Системная кнопка закрыла верхнюю шторку на устройстве. AndroidX-диспетчер в тесте Compose закрыл карточки и подробности в порядке, обратном открытию. [Сверка](parity/nav-reveal.md).
- [x] шторка закрывается свайпом вниз — `sheetSwipe()` — NbSheet. Билет закрылся движением вниз из содержимого. [Сверка](parity/nav-gestures.md).
- [x] свайп строки с действием — `swipeRows()` — SwipeRow. На счёте и в уведомлениях проверены действия в щели и исходящие запросы. [Сверка](parity/nav-gestures.md).

**Живые элементы разметки**

- [x] скраббер — `data-scrub` — NbScrubSegment. Отмена и выбор другого периода проверены через запросы. [Сверка](parity/nav-gestures.md).

**Элементы ввода**

- [x] переключатели — SiteControls. Рейтинг меняет период при отпускании. [Сверка](parity/nav-gestures.md).

## `static/js/nav/money.js`

_Статус: локальная проверка Chromium, JVM-тесты карточки и состояния Android. [Отчёт](parity/nav-money.md)._

**Механизмы интерфейса**

- [ ] вибрация — `haptic()` — ожидаемые 18 мс при подтверждении вывода удержанием и 8 мс при открытии скрытой суммы передаются через `NbHaptics`. [Тест передачи](../app/src/test/java/com/kontur/market/SiteHapticsParityTest.kt). Физический отклик мотора не проверен.
- [x] подтверждение удержанием — `holdConfirm()` — [HoldButton.kt](../app/src/main/java/com/kontur/market/ui/HoldButton.kt), [Playwright и состояния Android](parity/nav-money.md).
- [—] удержи и потяни вверх — `holdUpConfirm()` — Экспорт присутствует в исходниках. Экраны не назначают этот жест кнопкам. [Проверка точек вызова](parity/nav-money.md).
- [x] скрытие сумм — `privacy()` — В Android удержание в билете раскрыло комиссию, выплату и остаток, отмена снова скрыла все три. В дайджесте отпускание скрыло результат. Chromium подтвердил общую обработку указателя. [Сценарии и различия внешнего вида](parity/nav-money.md).
- [x] скрытие сумм — `privacyOn()` — [DisplayPrefs](../app/src/main/java/com/kontur/market/Ui.kt), [проверка](parity/nav-money.md).
- [x] скрытие сумм — `setPrivacy()` — [SettingsPage.kt](../app/src/main/java/com/kontur/market/SettingsPage.kt), [проверка](parity/nav-money.md).
- [—] сдвиньте, чтобы подтвердить — `slideConfirm()` — Экспорт присутствует в исходниках. Экраны не назначают этот жест кнопкам. [Проверка точек вызова](parity/nav-money.md).
- [x] бегущая строка — `ticker()` — [MarketCard.kt](../app/src/main/java/com/kontur/market/MarketCard.kt), [проверки отсчёта и цены](parity/nav-money.md).

**Живые элементы разметки**

- [x] вспышка цены — `data-pay` — [MarketCard.kt](../app/src/main/java/com/kontur/market/MarketCard.kt), [проверки отсчёта и цены](parity/nav-money.md).
- [x] отсчёт — `data-until` — [MarketCard.kt](../app/src/main/java/com/kontur/market/MarketCard.kt), [проверки отсчёта и цены](parity/nav-money.md).

**Элементы ввода**

- [x] переключатели — [SettingsPage.kt](../app/src/main/java/com/kontur/market/SettingsPage.kt), [проверки настроек](parity/nav-money.md).

## `static/js/nav/reveal.js`

[Сверка раскрытия и лент](parity/nav-reveal.md).

**Механизмы интерфейса**

- [x] «показать ещё N строк» — `clampMore()` — [`EventPage.kt`](../app/src/main/java/com/kontur/market/EventPage.kt), [`SiteMotionParityTest.kt`](../app/src/test/java/com/kontur/market/SiteMotionParityTest.kt).
- [x] переворачивающиеся карточки — `flipCards()` — В Chromium и тесте Compose с [`FlipCard.kt`](../app/src/main/java/com/kontur/market/ui/FlipCard.kt) проверены открытие оборота и возврат по Back. [Сверка](parity/nav-reveal.md).
- [x] перетекание карточки в страницу — `morphFrom()` — Chromium подтвердил исходное фото, а тест Android зарегистрировал общий элемент при входе в событие до ответа `/api/event`. [Сверка](parity/cards.md).
- [x] перетекание карточки в страницу — `morphSwap()` — Chromium связал фото при прямом переходе и восстановил прокрутку при Back. В Android Back вернул ту же карточку до повторного GET каталога и сохранил её координату после него. [Сверка](parity/nav-reveal.md).
- [x] «назад» закрывает слой — `pushLayer()` — Chromium и [`SiteRevealParityTest`](../app/src/test/java/com/kontur/market/SiteRevealParityTest.kt) подтвердили порядок «последняя карточка → подробности → первая карточка». После закрытия слоёв Back возвращается навигации. [Сверка](parity/nav-reveal.md).
- [x] точки под лентой карточек — `railDots()` — В Chromium и на обычном экране рейтинга в Android Compose нажали «Трейдер 4», точка активировалась и открылся четвёртый паспорт. Клавиатуру отдельно не прогоняли. [Сверка](parity/traders.md).
- [x] карточка трейдера при наведении/нажатии — `traderHover()` — Предпросмотр добавлен к ссылкам трейдеров в поиске, сделках, составе, копиях и на главной. Chromium и Compose проверили наведение, фокус клавиатуры и один GET для повторного просмотра. Нажатие в поиске открывает профиль. [Сверка](parity/nav-reveal.md).

**Живые элементы разметки**

- [x] «показать ещё» — `data-clamp` — [`EventPage.kt`](../app/src/main/java/com/kontur/market/EventPage.kt) и [`SiteMotionParityTest.kt`](../app/src/test/java/com/kontur/market/SiteMotionParityTest.kt).
- [x] подсказка при наведении — `data-tip` — Chromium и Android Compose проверили открытие и закрытие общей подсказки движением мыши на сумме рейтинга и гистограмме профиля. [Сверка](parity/nav-reveal.md).

**Элементы ввода**

- [x] раскрывающийся блок (details) — Детали игрока раскрываются в карточке состава. Подробности и другой открытый слой проходят проверку AndroidX Back. [Сверка](parity/nav-reveal.md).
- [—] переключатели — Обработчик `toggle` применяется к HTMLDetailsElement при открытии сведений. Остальные вызовы toggle меняют CSS-классы и атрибут inert; отдельный переключатель в модуле отсутствует. [Источник](../../static/js/nav/reveal.js).

## `static/js/nav/shared.js`

Сверены шесть пар снимков и жесты на эмуляторе. [Отчёт](parity/nav-shared.md)

**Механизмы интерфейса**

- [ ] вибрация — `haptic()` — настройка сохраняется. [Программный тест](../app/src/test/java/com/kontur/market/SiteHapticsParityTest.kt) проверяет выключатели Nebula и Android и отсутствие доступного мотора. AOSP API 28 сообщает об отсутствии мотора. Физический отклик мотора не проверен.

**Живые элементы разметки**

- [x] скраббер — `data-scrub` — [NbScrubSegment.kt](../app/src/main/java/com/kontur/market/ui/NbScrubSegment.kt). Палец перемещает подложку, один запрос уходит при отпускании, отмена сохраняет период. [Сайт](parity/nav-shared/web-period-drag.png) · [Android](parity/nav-shared/app-period-drag.png).
