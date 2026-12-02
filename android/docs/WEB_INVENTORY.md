# Перечень всего, что есть на сайте (собран из кода `static/js`)

Собран скриптом по исходникам сайта 1.48.2. Это **минимальный** список: каждую строку надо найти в приложении или сделать.
Открывай файл сайта рядом и проверяй глазами — скрипт видит вызовы, но не каждую мелочь внутри них.

Всего пунктов: **547**.

Отметка `[x]` означает, что реализация проверена. На ранних этапах подтверждением служили пары снимков. С раздела криптораунда по просьбе владельца достаточно функциональных проверок. Рядом с пунктом указаны код и подтверждение.


Сверка текущего этапа описана в отчётах об [автопилоте](parity/autopilot.md), [портфеле](parity/portfolio.md), [событии](parity/event.md), [справочнике API](parity/api.md), [профиле трейдера](parity/trader.md), [общих жестах](parity/nav-shared.md) и [пользователях и приглашениях](parity/admin.md). В отмеченных строках указаны исходник Android и пара состояний. Чтение и запись проверялись на фикстурах. В пояснениях указано, где дополнительно использован Android-эмулятор.

## `static/js/pages/admin.js`

Роли, действия, регистрация и сверка снимков описаны в [отчёте о пользователях и приглашениях](parity/admin.md).

**Механизмы интерфейса**

- [x] окно подтверждения — `confirmBox()` — [AdminPage.kt](../app/src/main/java/com/kontur/market/AdminPage.kt), [сайт](parity/admin/web-block.png) и [Android](parity/admin/app-block.png).
- [x] пустое состояние с рисунком — `emptyBox()` — [AdminPage.kt](../app/src/main/java/com/kontur/market/AdminPage.kt), [сайт](parity/admin/web-empty-users.png) и [Android](parity/admin/app-empty-users.png).
- [ ] ошибка с «Повторить» — `errorBox()` — обе карточки сайта передают `false`, и кнопки «Повторить» в этих двух состояниях нет. Перенесён текст ошибки. [Сайт](parity/admin/web-error.png) · [Android](parity/admin/app-error.png).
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
- [ ] `/api/account/transfer` — Кадр перевода есть. POST и обновление основного счёта на устройстве не проверены.
- [ ] `/api/account/withdraw` — Кадр удержания есть. POST вывода и обновление баланса на устройстве не проверены.
- [ ] `/api/autopilot/action` — Кадры действий есть. Их POST и ответы на устройстве не проверены.
- [x] `/api/autopilot/decisions` — [`AutopilotPlayer.kt`](../app/src/main/java/com/kontur/market/AutopilotPlayer.kt), [сайт](parity/autopilot/web-team-player-history.png) и [Android](parity/autopilot/app-team-player-history.png).
- [ ] `/api/autopilot/enable` — Первый запуск реализован. Отправка двух запросов при создании счёта отдельно ещё не воспроизведена на эмуляторе.
- [x] `/api/autopilot/player` — [`AutopilotPlayer.kt`](../app/src/main/java/com/kontur/market/AutopilotPlayer.kt), [сайт](parity/autopilot/web-team-player-full.png) и [Android](parity/autopilot/app-team-player-full.png).
- [ ] `/api/autopilot/settings` — Выбор состава реализован. POST при первом включении и смена состояния на устройстве не проверены.

## `static/js/pages/autopilot-settings-dialog.js`

**Механизмы интерфейса**

- [x] окно подтверждения — `confirmBox()` — [`RuleEditor.kt`](../app/src/main/java/com/kontur/market/RuleEditor.kt), [сайт](parity/autopilot/web-settings-discard.png) и [Android](parity/autopilot/app-settings-discard.png).
- [ ] подсказка «?» — `hint()` — В JS это неиспользуемый импорт. Другие пояснения видны в редакторе.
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
- [ ] цифры-барабаны — `data-roll` — Барабан в ui/RollText.kt использует короткий путь за 600 мс. Переходы через 0 и 9 покрыты тестом. Промежуточного кадра анимации нет.
- [x] скраббер — `data-scrub` — [`AutopilotScreen.kt`](../app/src/main/java/com/kontur/market/AutopilotScreen.kt), [сайт](parity/autopilot/web-overview-1d.png) и [Android](parity/autopilot/app-overview-1d.png). Отпускание пальца выбрало период, ACTION_CANCEL сохранил прежний.
- [ ] подсказка при наведении — `data-tip` — Подсказки открываются нажатием. Для подсказки задержки в таблице копий отдельного Android-кадра пока нет.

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
- [ ] свайп вкладок — `data-swipe-tabs` — Горизонтальная лента и перетекающая подложка реализованы. Для кадра web-tabs-scrolled нет парного Android-кадра.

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
- [ ] `/api/autopilot/review` — Кнопка есть. POST пересмотра и появление решения в журнале на устройстве не проверены.
- [ ] `/api/autopilot/risk/reset` — Снимок подтверждения есть. Результат POST смены базы на устройстве не проверен.
- [x] `/api/autopilot/summary` — [`AutopilotScreen.kt`](../app/src/main/java/com/kontur/market/AutopilotScreen.kt), [сайт](parity/autopilot/web-overview-7d.png) и [Android](parity/autopilot/app-overview-7d.png).

## `static/js/pages/browse.js`

_Статус: для этого раздела ещё нет отдельной сверки Playwright и Paparazzi._

**Механизмы интерфейса**

- [ ] пустое состояние с рисунком — `emptyBox()`
- [ ] ошибка с «Повторить» — `errorBox()`
- [ ] карточка рынка — `marketCard()`
- [ ] звёздочка «в избранное» — `starBtn()`
- [ ] свайп строки с действием — `swipeRows()`

**Элементы ввода**

- [ ] раскрывающийся блок (details)
- [ ] выпадающий список

**Кнопки (подписи)**

- [ ] «Найти»

**Данные с сервера**

- [ ] `/api/event`
- [ ] `/api/tags`
- [ ] `/api/trader`

## `static/js/pages/copy.js`

_Статус: для этого раздела ещё нет отдельной сверки Playwright и Paparazzi._

**Механизмы интерфейса**

- [ ] таблица движения денег — `activityTable()`
- [ ] окно подтверждения — `confirmBox()`
- [ ] пустое состояние с рисунком — `emptyBox()`
- [ ] ошибка с «Повторить» — `errorBox()`
- [ ] защита от двойной отправки — `guardSubmit()`
- [ ] окно/шторка (modal, на телефоне — шторка снизу) — `modal()`

**Живые элементы разметки**

- [ ] диапазон с гистограммой — `data-range`

**Элементы ввода**

- [ ] выпадающий список
- [ ] переключатели

**Окна и шторки**

- [ ] «Новый профиль копирования»
- [ ] «Перевод с основного счёта»
- [ ] «Удалить копию?»
- [ ] «Удалить профиль?»

**Кнопки (подписи)**

- [ ] «Вывести»
- [ ] «Вывести на основной счёт»
- [ ] «Назад»
- [ ] «Новый профиль»
- [ ] «Перевести с основного»
- [ ] «Пополнить»
- [ ] «Свой»
- [ ] «Создать профиль»
- [ ] «Сохранить»
- [ ] «Удалить»
- [ ] «Удалить профиль»

**Данные с сервера**

- [ ] `/api/account/positions`
- [ ] `/api/account/transfer`
- [ ] `/api/copy/events`
- [ ] `/api/copy/profile`
- [ ] `/api/copy/profile/delete`
- [ ] `/api/copy/profile/pause`
- [ ] `/api/copy/profile/rename`
- [ ] `/api/copy/profiles`
- [ ] `/api/copy/trade`
- [ ] `/api/copy/trade/delete`
- [ ] `/api/copy/trade/pause`
- [ ] `/api/copy/trade/update`
- [ ] `/api/copy/trades`
- [ ] `/api/trader`
- [ ] `/api/traders`

## `static/js/pages/event.js`

Сопоставление состояний, поведение на эмуляторе и расхождения описаны в [отчёте о событии](parity/event.md).

**Механизмы интерфейса**

- [x] «показать ещё N строк» — `clampMore()` — [EventPage.kt](../app/src/main/java/com/kontur/market/EventPage.kt), [сайт](parity/event/web-rules-expanded.png) и [Android](parity/event/app-rules-expanded.png).
- [ ] шторка с тремя высотами — `detents()` — На эмуляторе проверены половина и раскрытое положение. Сайт также задаёт низкое положение 160 px. Для билета это положение ещё не сопоставлено.
- [x] ошибка с «Повторить» — `errorBox()` — [EventScreen.kt](../app/src/main/java/com/kontur/market/EventScreen.kt), [сайт](parity/event/web-error.png) и [Android](parity/event/app-error.png).
- [ ] подсказка «?» — `hint()` — Подсказка «Как считается» зависит от корзины калибровки. В основной фикстуре такой корзины нет.
- [x] удержание кнопки — `holdTo()` — [EventPeriods.kt](../app/src/main/java/com/kontur/market/EventPeriods.kt), [сайт](parity/event/web-compare.png) и [Android](parity/event/app-compare.png). Удержание выполнено в Chromium, в Paparazzi показано состояние с пунктиром.
- [x] окно/шторка (modal, на телефоне — шторка снизу) — `modal()` — [EventAlert.kt](../app/src/main/java/com/kontur/market/EventAlert.kt), [сайт](parity/event/web-alert.png) и [Android](parity/event/app-alert.png).
- [x] «назад» закрывает слой — `pushLayer()` — [NbSheet.kt](../app/src/main/java/com/kontur/market/ui/NbSheet.kt), [сайт](parity/event/web-alert.png) и [Android](parity/event/app-alert.png). [Эмулятор](parity/event/device-actions.json).
- [ ] шторка закрывается свайпом вниз — `sheetSwipe()` — Системная кнопка «Назад» проверена. Для билета нет отдельного кадра отпускания при свайпе вниз с прокрученного содержимого.
- [ ] звёздочка «в избранное» — `starBtn()` — Шапка и панель используют общий watchlist. Анимация звезды и возврат удалённого избранного через уведомление требуют отдельной пары.
- [x] панель действий над доком — `toolbar()` — [EventScreen.kt](../app/src/main/java/com/kontur/market/EventScreen.kt), [сайт](parity/event/web-main.png) и [Android](parity/event/app-main.png).

**Живые элементы разметки**

- [x] «показать ещё» — `data-clamp` — [EventPage.kt](../app/src/main/java/com/kontur/market/EventPage.kt), [сайт](parity/event/web-rules.png) и [Android](parity/event/app-rules.png).
- [ ] сжатая шапка с суммой — `data-head-figure` — Капсула при прокрутке создана. Изменение вероятности в капсуле при наведении на одиночный график ещё расходится с сайтом.
- [ ] удержание «+/−» с ускорением — `data-repeat` — Компонент поддерживает 380 мс до повтора и шаги ×1/×5/×25. Запись всех порогов и вибрации на устройстве пока отсутствует.
- [ ] скраббер — `data-scrub` — Период выбирается касанием и протягиванием. Для протягивания от одной границы интервала к другой ещё нет парного кадра.
- [x] свайп вкладок — `data-swipe-pane` — [EventScreen.kt](../app/src/main/java/com/kontur/market/EventScreen.kt), [сайт](parity/event/web-holders.png) и [Android](parity/event/app-holders.png). [Эмулятор](parity/event/device-actions.json).
- [ ] свайп вкладок — `data-swipe-tabs` — В области страницы свайп проверен. На полосе вкладок жест может забрать горизонтальная прокрутка. Отдельный прогон на ней не выполнен.
- [ ] подсказка при наведении — `data-tip` — Внешний вид подсказок метки «мало сделок», новостной точки и диапазона коэффициента пока не подтверждён парами.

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

_Статус: для этого раздела ещё нет отдельной сверки Playwright и Paparazzi._

**Механизмы интерфейса**

- [ ] ошибка с «Повторить» — `errorBox()`
- [ ] карточка рынка — `marketCard()`

**Кнопки (подписи)**

- [ ] «Загрузить ещё»

**Данные с сервера**

- [ ] `/api/event`
- [ ] `/api/first-steps`
- [ ] `/api/home`
- [ ] `/api/markets`
- [ ] `/api/prices`
- [ ] `/api/traders`

## `static/js/pages/portfolio.js`

_Сверка мобильного «Портфеля» и причины оставшихся расхождений приведены в [отчёте](parity/portfolio.md)._

**Механизмы интерфейса**

- [x] окно подтверждения — `confirmBox()` — [`PortfolioOrders.kt`](../app/src/main/java/com/kontur/market/PortfolioOrders.kt), [сайт](parity/portfolio/web-order-cancel-confirm.png) и [Android](parity/portfolio/app-order-cancel-confirm.png).
- [x] пустое состояние с рисунком — `emptyBox()` — [`PortfolioPositions.kt`](../app/src/main/java/com/kontur/market/PortfolioPositions.kt), [сайт](parity/portfolio/web-positions-empty.png) и [Android](parity/portfolio/app-positions-empty.png).
- [x] ошибка с «Повторить» — `errorBox()` — [`PortfolioAccount.kt`](../app/src/main/java/com/kontur/market/PortfolioAccount.kt), [сайт](parity/portfolio/web-error.png) и [Android](parity/portfolio/app-error.png).
- [x] защита от двойной отправки — `guardSubmit()` — [`PortfolioPositions.kt`](../app/src/main/java/com/kontur/market/PortfolioPositions.kt), [сайт](parity/portfolio/web-sale-pending.png) и [Android](parity/portfolio/app-sale-pending.png). Два нажатия на каждое подтверждение дали один запрос продажи и один запрос отмены. [Журнал эмулятора](parity/portfolio/device-actions.json).
- [x] окно/шторка (modal, на телефоне — шторка снизу) — `modal()` — [`PortfolioPositions.kt`](../app/src/main/java/com/kontur/market/PortfolioPositions.kt), [сайт](parity/portfolio/web-sale-25.png) и [Android](parity/portfolio/app-sale-25.png).
- [ ] «назад» закрывает слой — `pushLayer()` — Детали позиции сворачиваются системной кнопкой. Срабатывание в составе нескольких слоёв пока не проверено.
- [x] картинка итога (поделиться) — `shareCard()` — [`PortfolioWidgets.kt`](../app/src/main/java/com/kontur/market/PortfolioWidgets.kt), [сайт](parity/portfolio/web-result-card.png) и [Android](parity/portfolio/app-result-card.png). Сохранение из системного диалога проверено на AOSP API 28. [Сохранённый PNG](parity/portfolio/device-result-card.png). Путь MediaStore на Android 10 и новее остаётся к проверке.
- [x] мини-график (спарклайн) — `spark()` — [`PortfolioCapitalChart.kt`](../app/src/main/java/com/kontur/market/PortfolioCapitalChart.kt), [сайт](parity/portfolio/web-selected-account.png) и [Android](parity/portfolio/app-selected-account.png).
- [x] свайп строки с действием — `swipeRows()` — [`PortfolioPositions.kt`](../app/src/main/java/com/kontur/market/PortfolioPositions.kt), [сайт](parity/portfolio/web-position-swipe-left.png) и [Android](parity/portfolio/app-position-swipe-left.png). Эмулятор подтвердил действия после обоих свайпов. [Слева](parity/portfolio/device-position-swipe-left.png) и [справа](parity/portfolio/device-position-swipe-right.png).
- [x] панель действий над доком — `toolbar()` — [`PortfolioSummary.kt`](../app/src/main/java/com/kontur/market/PortfolioSummary.kt), [сайт](parity/portfolio/web-chart-1w.png) и [Android](parity/portfolio/app-chart-1w.png).

**Живые элементы разметки**

- [x] сжатая шапка с суммой — `data-head-figure` — [`PortfolioCapitalChart.kt`](../app/src/main/java/com/kontur/market/PortfolioCapitalChart.kt), [сайт](parity/portfolio/web-chart-1w.png) и [Android](parity/portfolio/app-chart-1w.png). На паре видна капсула со стоимостью счёта.
- [ ] цифры-барабаны — `data-roll` — Цифры-барабаны используют общий RollText. Движение цифр Портфеля пока не заснято.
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

_Статус: для этого раздела ещё нет отдельной сверки Playwright и Paparazzi._

**Механизмы интерфейса**

- [ ] пустое состояние с рисунком — `emptyBox()`
- [ ] ошибка с «Повторить» — `errorBox()`
- [ ] окно/шторка (modal, на телефоне — шторка снизу) — `modal()`
- [ ] звёздочка «в избранное» — `starBtn()`
- [ ] чипы тегов — `tagChips()`

**Элементы ввода**

- [ ] выпадающий список
- [ ] переключатели

**Окна и шторки**

- [ ] «Сохранить поиск»

**Кнопки (подписи)**

- [ ] «Найти»
- [ ] «Отмена»
- [ ] «Очистить историю»
- [ ] «Сбросить фильтры»
- [ ] «Сохранить»
- [ ] «Сохранить поиск»

**Данные с сервера**

- [ ] `/api/autopilot/action`
- [ ] `/api/search/full`
- [ ] `/api/search/home`
- [ ] `/api/search/recent/clear`
- [ ] `/api/search/saved`
- [ ] `/api/search/saved/delete`
- [ ] `/api/search/saved/update`

## `static/js/pages/settings.js`

_Статус: для этого раздела ещё нет отдельной сверки Playwright и Paparazzi._

**Механизмы интерфейса**

- [ ] ошибка с «Повторить» — `errorBox()`
- [ ] скрытие сумм — `privacyOn()`

**Живые элементы разметки**

- [ ] скрытие сумм — `data-privacy-state`
- [ ] подсказка при наведении — `data-tip`

**Элементы ввода**

- [ ] раскрывающийся блок (details)
- [ ] переключатели

**Кнопки (подписи)**

- [ ] «Проверить деньги»

**Данные с сервера**

- [ ] `/api/admin/health`
- [ ] `/api/admin/money-check`
- [ ] `/api/admin/rum`
- [ ] `/api/passkey/delete`
- [ ] `/api/passkeys`

## `static/js/pages/trader.js`

Маршруты, числовая сверка за месяц, снимки и результаты на эмуляторе собраны в [отчёте о профиле](parity/trader.md).

**Механизмы интерфейса**

- [x] ошибка с «Повторить» — `errorBox()` — [TraderProfile.kt](../app/src/main/java/com/kontur/market/TraderProfile.kt), [сайт](parity/trader/web-error.png) и [Android](parity/trader/app-error.png).
- [x] подсказка «?» — `hint()` — [TraderHeader.kt](../app/src/main/java/com/kontur/market/TraderHeader.kt), [сайт](parity/trader/web-hint.png) и [Android](parity/trader/app-hint.png). [Эмулятор](parity/trader/device-hint.png).
- [ ] мини-полоса — `minibar()` — Функция используется полной таблицей сделок. Мобильная вкладка профиля передаёт compactView и выводит карточки.
- [x] окно/шторка (modal, на телефоне — шторка снизу) — `modal()` — [TraderVerdict.kt](../app/src/main/java/com/kontur/market/TraderVerdict.kt), [сайт](parity/trader/web-compare-result.png) и [Android](parity/trader/app-compare-result.png).
- [x] звёздочка «в избранное» — `starBtn()` — [TraderHeader.kt](../app/src/main/java/com/kontur/market/TraderHeader.kt), [сайт](parity/trader/web-watched.png) и [Android](parity/trader/app-watched.png). [Эмулятор](parity/trader/device-watched.png).
- [x] чипы тегов — `tagChips()` — [TraderHeader.kt](../app/src/main/java/com/kontur/market/TraderHeader.kt), [сайт](parity/trader/web-main.png) и [Android](parity/trader/app-main.png).
- [x] панель действий над доком — `toolbar()` — [TraderProfile.kt](../app/src/main/java/com/kontur/market/TraderProfile.kt), [сайт](parity/trader/web-main.png) и [Android](parity/trader/app-main.png).

**Живые элементы разметки**

- [x] сжатая шапка с суммой — `data-head-figure` — [TraderProfile.kt](../app/src/main/java/com/kontur/market/TraderProfile.kt), [сайт](parity/trader/web-stats.png) и [Android](parity/trader/app-stats.png). [Эмулятор](parity/trader/device-month.png).
- [ ] цифры-барабаны — `data-roll` — Начало и конец изменения суммы не записаны одним прогоном на устройстве. Статичная сумма и капсула проверены.
- [x] свайп вкладок — `data-swipe-pane` — [TraderProfile.kt](../app/src/main/java/com/kontur/market/TraderProfile.kt), [сайт](parity/trader/web-positions.png) и [Android](parity/trader/app-positions.png). [Эмулятор](parity/trader/device-positions.png).
- [ ] свайп вкладок — `data-swipe-tabs` — Панель меняет раздел после отпускания. На сайте индикатор за пальцем перемещается до отпускания.
- [ ] подсказка при наведении — `data-tip` — Гистограмма Android отвечает на касание текстом внутри карточки. Всплывающее объяснение выигрышей и проигрышей ещё расходится с сайтом.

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
- [ ] «Почему так» — Сайт показывает ошибку playerDialog is not a function. В Android открывается «Оценка игрока». См. парные снимки why.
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

Для переключателя периода есть [парные снимки и проверка на эмуляторе](parity/nav-shared.md). Остальные элементы рейтинга ждут сверки страницы.

**Механизмы интерфейса**

- [ ] ошибка с «Повторить» — `errorBox()`
- [ ] подсказка «?» — `hint()`
- [ ] страницы списка — `pager()`
- [ ] точки под лентой карточек — `railDots()`
- [ ] шторка закрывается свайпом вниз — `sheetSwipe()`
- [ ] звёздочка «в избранное» — `starBtn()`
- [ ] свайп строки с действием — `swipeRows()`

**Живые элементы разметки**

- [x] скраббер — `data-scrub` — [TradersScreen.kt](../app/src/main/java/com/kontur/market/TradersScreen.kt), [кадр сайта](parity/nav-shared/web-period-drag.png), [кадр Android](parity/nav-shared/app-period-drag.png) и [запрос после отпускания](parity/nav-shared/device-gestures.json).
- [ ] подсказка при наведении — `data-tip`

**Элементы ввода**

- [ ] ползунок (range)
- [ ] выпадающий список
- [ ] переключатели

**Кнопки (подписи)**

- [ ] «Показать»
- [ ] «Сбросить»

**Данные с сервера**

- [ ] `/api/traders`

## `static/js/cards.js`

_Статус: для этого раздела ещё нет отдельной сверки Playwright и Paparazzi._

**Механизмы интерфейса**

- [ ] отсчёт времени — `countdown()`
- [ ] карточка рынка — `marketCard()`
- [ ] перетекание карточки в страницу — `morphFrom()`
- [ ] звёздочка «в избранное» — `starBtn()`

**Живые элементы разметки**

- [ ] вспышка цены — `data-pay`
- [ ] цифры-барабаны — `data-roll`
- [ ] подсказка при наведении — `data-tip`
- [ ] отсчёт — `data-until`

**Элементы ввода**

- [ ] переключатели

**Данные с сервера**

- [ ] `/api/book`
- [ ] `/api/order`

## `static/js/core.js`

_Статус: для этого раздела ещё нет отдельной сверки Playwright и Paparazzi._

**Механизмы интерфейса**

- [ ] окно подтверждения — `confirmBox()`
- [ ] пустое состояние с рисунком — `emptyBox()`
- [ ] ошибка с «Повторить» — `errorBox()`
- [ ] защита от двойной отправки — `guardSubmit()`
- [ ] подсказка «?» — `hint()`
- [ ] мини-полоса — `minibar()`
- [ ] окно/шторка (modal, на телефоне — шторка снизу) — `modal()`
- [ ] страницы списка — `pager()`
- [ ] «назад» закрывает слой — `pushLayer()`
- [ ] шторка тянется за ручку — `sheetDrag()`
- [ ] шторка закрывается свайпом вниз — `sheetSwipe()`
- [ ] мини-график (спарклайн) — `spark()`
- [ ] звёздочка «в избранное» — `starBtn()`
- [ ] чипы тегов — `tagChips()`

**Живые элементы разметки**

- [ ] скраббер — `data-scrub`
- [ ] подсказка при наведении — `data-tip`

**Элементы ввода**

- [ ] переключатели

**Кнопки (подписи)**

- [ ] «Отмена»
- [ ] «Повторить»

**Данные с сервера**

- [ ] `/api/session`
- [ ] `/api/watchlist`

## `static/js/layout.js`

_Статус: для этого раздела ещё нет отдельной сверки Playwright и Paparazzi._

**Механизмы интерфейса**

- [ ] защита от двойной отправки — `guardSubmit()`
- [ ] вибрация — `haptic()`
- [ ] подтверждение удержанием — `holdConfirm()`
- [ ] окно/шторка (modal, на телефоне — шторка снизу) — `modal()`
- [ ] скрытие сумм — `privacyOn()`
- [ ] «назад» закрывает слой — `pushLayer()`
- [ ] плотность списка — `setDensity()`
- [ ] скрытие сумм — `setPrivacy()`
- [ ] свайп строки с действием — `swipeRows()`

**Живые элементы разметки**

- [ ] скрытие сумм — `data-privacy-state`
- [ ] подсказка при наведении — `data-tip`

**Элементы ввода**

- [ ] раскрывающийся блок (details)
- [ ] переключатели

**Окна и шторки**

- [ ] «Вход в Nebula»
- [ ] «Меню»
- [ ] «Смена пароля»

**Кнопки (подписи)**

- [ ] «Войти»
- [ ] «Войти по отпечатку или лицу»
- [ ] «Выйти»
- [ ] «Пополнить»
- [ ] «Создать и войти»
- [ ] «Сохранить пароль»

**Данные с сервера**

- [ ] `/api/account/`
- [ ] `/api/accounts/summary`
- [ ] `/api/auth/login`
- [ ] `/api/auth/logout`
- [ ] `/api/auth/password`
- [ ] `/api/auth/setup`
- [ ] `/api/event`
- [ ] `/api/hot`
- [ ] `/api/notifications`
- [ ] `/api/notifications/hide`
- [ ] `/api/notifications/read`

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

_Статус: для этого раздела ещё нет отдельной сверки Playwright и Paparazzi._

**Механизмы интерфейса**

- [ ] палитра поиска — `openPalette()`
- [ ] «назад» закрывает слой — `pushLayer()`
- [ ] шторка закрывается свайпом вниз — `sheetSwipe()`
- [ ] звёздочка «в избранное» — `starBtn()`
- [ ] свайп строки с действием — `swipeRows()`
- [ ] чипы тегов — `tagChips()`

**Элементы ввода**

- [ ] переключатели

**Кнопки (подписи)**

- [ ] «Копировать»
- [ ] «Купить Да»
- [ ] «Купить Нет»
- [ ] «На скамейку»
- [ ] «Открыть»
- [ ] «Очистить»
- [ ] «Повторить»
- [ ] «Профиль»

**Данные с сервера**

- [ ] `/api/autopilot/action`
- [ ] `/api/search`
- [ ] `/api/search/home`
- [ ] `/api/search/recent/clear`
- [ ] `/api/search/recent/forget`
- [ ] `/api/search/visit`

## `static/js/passkey.js`

_Статус: для этого раздела ещё нет отдельной сверки Playwright и Paparazzi._

**Механизмы интерфейса**

- [ ] окно/шторка (modal, на телефоне — шторка снизу) — `modal()`

**Окна и шторки**

- [ ] «Ключи доступа»

**Кнопки (подписи)**

- [ ] «Войти паролем»
- [ ] «Добавить ключ этого устройства»
- [ ] «Открыть по отпечатку»

**Данные с сервера**

- [ ] `/api/auth/logout`
- [ ] `/api/passkey/delete`
- [ ] `/api/passkey/login`
- [ ] `/api/passkey/login/options`
- [ ] `/api/passkey/register`
- [ ] `/api/passkey/register/options`
- [ ] `/api/passkeys`

## `static/js/pwa.js`

_Статус: для этого раздела ещё нет отдельной сверки Playwright и Paparazzi._

**Механизмы интерфейса**

- [ ] окно/шторка (modal, на телефоне — шторка снизу) — `modal()`

**Живые элементы разметки**

- [ ] скрытие сумм — `data-privacy-state`

**Элементы ввода**

- [ ] переключатели

**Окна и шторки**

- [ ] «Nebula на главный экран»

**Данные с сервера**

- [ ] `/api/push/key`
- [ ] `/api/push/subscribe`
- [ ] `/api/push/unsubscribe`

## `static/js/trades.js`

_Статус: для этого раздела ещё нет отдельной сверки Playwright и Paparazzi._

**Механизмы интерфейса**

- [ ] таблица движения денег — `activityTable()`
- [ ] таблица ставок — `betsTable()`
- [ ] «назад» закрывает слой — `pushLayer()`

**Элементы ввода**

- [ ] переключатели

**Данные с сервера**

- [ ] `/api/quote`

## `static/js/ui-lab.js`

_Статус: для этого раздела ещё нет отдельной сверки Playwright и Paparazzi._

**Механизмы интерфейса**

- [ ] выпадающие списки — `enhanceCombos()`
- [ ] окно/шторка (modal, на телефоне — шторка снизу) — `modal()`
- [ ] плотность списка — `setDensity()`
- [ ] картинка итога (поделиться) — `shareCard()`
- [ ] знакомство (подсказки по шагам) — `tour()`

**Живые элементы разметки**

- [ ] удержание «+/−» с ускорением — `data-repeat`
- [ ] подсказка при наведении — `data-tip`

**Окна и шторки**

- [ ] «Горячие клавиши»

**Кнопки (подписи)**

- [ ] «Пропустить»

**Данные с сервера**

- [ ] `/api/event`

## `static/js/ui-motion.js`

_Статус: для этого раздела ещё нет отдельной сверки Playwright и Paparazzi._

**Механизмы интерфейса**

- [ ] перетекающая подложка переключателя — `glide()`

**Живые элементы разметки**

- [ ] цифры-барабаны — `data-roll`

**Элементы ввода**

- [ ] ползунок (range)

## `static/js/ui-nav.js`

_Статус: для этого раздела ещё нет отдельной сверки Playwright и Paparazzi._

**Механизмы интерфейса**

- [ ] шторка с тремя высотами — `detents()`
- [ ] нижний док — `dock()`
- [ ] переворачивающиеся карточки — `flipCards()`
- [ ] вибрация — `haptic()`
- [ ] долгое нажатие → меню — `longPress()`
- [ ] скрытие сумм — `privacy()`
- [ ] потяни, чтобы обновить — `pullToRefresh()`
- [ ] скраббер (ведение пальцем по шкале) — `scrubber()`
- [ ] сжатие при прокрутке — `shrinkOnScroll()`
- [ ] свайп вкладок — `swipeTabs()`
- [ ] бегущая строка — `ticker()`
- [ ] панель действий над доком — `toolbar()`
- [ ] карточка трейдера при наведении/нажатии — `traderHover()`

**Живые элементы разметки**

- [ ] скраббер — `data-scrub`
- [ ] свайп вкладок — `data-swipe-pane`
- [ ] свайп вкладок — `data-swipe-tabs`
- [ ] отсчёт — `data-until`

## `static/js/ui-shell.js`

_Статус: для этого раздела ещё нет отдельной сверки Playwright и Paparazzi._

**Механизмы интерфейса**

- [ ] живая капсула — `capPulse()`
- [ ] вибрация — `haptic()`

**Живые элементы разметки**

- [ ] живая капсула — `data-cap`
- [ ] сжатая шапка с суммой — `data-head-figure`
- [ ] цифры-барабаны — `data-roll`
- [ ] подсказка при наведении — `data-tip`

**Элементы ввода**

- [ ] переключатели

## `static/js/nav/bars.js`

_Статус: для этого раздела ещё нет отдельной сверки Playwright и Paparazzi._

**Механизмы интерфейса**

- [ ] нижний док — `dock()`
- [ ] удержание кнопки — `holdTo()`
- [ ] скраббер (ведение пальцем по шкале) — `scrubber()`
- [ ] сжатие при прокрутке — `shrinkOnScroll()`
- [ ] свайп вкладок — `swipeTabs()`
- [ ] панель действий над доком — `toolbar()`

**Живые элементы разметки**

- [ ] скраббер — `data-scrub`
- [ ] свайп вкладок — `data-swipe-pane`
- [ ] свайп вкладок — `data-swipe-tabs`

**Элементы ввода**

- [ ] переключатели

## `static/js/nav/gestures.js`

_Статус: для этого раздела ещё нет отдельной сверки Playwright и Paparazzi._

**Механизмы интерфейса**

- [ ] шторка с тремя высотами — `detents()`
- [ ] вибрация — `haptic()`
- [ ] удержание кнопки — `holdTo()`
- [ ] долгое нажатие → меню — `longPress()`
- [ ] потяни, чтобы обновить — `pullToRefresh()`
- [ ] «назад» закрывает слой — `pushLayer()`
- [ ] шторка закрывается свайпом вниз — `sheetSwipe()`
- [ ] свайп строки с действием — `swipeRows()`

**Живые элементы разметки**

- [ ] скраббер — `data-scrub`

**Элементы ввода**

- [ ] переключатели

## `static/js/nav/money.js`

_Статус: для этого раздела ещё нет отдельной сверки Playwright и Paparazzi._

**Механизмы интерфейса**

- [ ] вибрация — `haptic()`
- [ ] подтверждение удержанием — `holdConfirm()`
- [ ] удержи и потяни вверх — `holdUpConfirm()`
- [ ] скрытие сумм — `privacy()`
- [ ] скрытие сумм — `privacyOn()`
- [ ] скрытие сумм — `setPrivacy()`
- [ ] сдвиньте, чтобы подтвердить — `slideConfirm()`
- [ ] бегущая строка — `ticker()`

**Живые элементы разметки**

- [ ] вспышка цены — `data-pay`
- [ ] отсчёт — `data-until`

**Элементы ввода**

- [ ] переключатели

## `static/js/nav/reveal.js`

_Статус: для этого раздела ещё нет отдельной сверки Playwright и Paparazzi._

**Механизмы интерфейса**

- [ ] «показать ещё N строк» — `clampMore()`
- [ ] переворачивающиеся карточки — `flipCards()`
- [ ] перетекание карточки в страницу — `morphFrom()`
- [ ] перетекание карточки в страницу — `morphSwap()`
- [ ] «назад» закрывает слой — `pushLayer()`
- [ ] точки под лентой карточек — `railDots()`
- [ ] карточка трейдера при наведении/нажатии — `traderHover()`

**Живые элементы разметки**

- [ ] «показать ещё» — `data-clamp`
- [ ] подсказка при наведении — `data-tip`

**Элементы ввода**

- [ ] раскрывающийся блок (details)
- [ ] переключатели

## `static/js/nav/shared.js`

Сверены шесть пар снимков и жесты на эмуляторе. [Отчёт](parity/nav-shared.md)

**Механизмы интерфейса**

- [ ] вибрация — `haptic()` — настройка сохраняется, AOSP API 28 сообщает об отсутствии вибромотора. Для проверки импульса требуется физический телефон. [Сайт](parity/nav-shared/web-vibration-on.png) · [Android](parity/nav-shared/app-vibration-on.png).

**Живые элементы разметки**

- [x] скраббер — `data-scrub` — [NbScrubSegment.kt](../app/src/main/java/com/kontur/market/ui/NbScrubSegment.kt). Палец перемещает подложку, один запрос уходит при отпускании, отмена сохраняет период. [Сайт](parity/nav-shared/web-period-drag.png) · [Android](parity/nav-shared/app-period-drag.png).
