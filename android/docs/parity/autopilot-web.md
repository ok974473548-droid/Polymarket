# Мобильный сайт Nebula · Автопилот

Эталон для `/autopilot` версии 1.48.2. Изображения собраны в [autopilot/](autopilot/). Снимки `web-guest.png` и `web-login.png` сделаны на [рабочем сайте](https://polycontur.up.railway.app/autopilot) в новой гостевой сессии. Кнопка «Войти» открыла шторку на той же странице. Форму не отправляли.

Остальные снимки сделаны в Chromium с профилем Playwright Pixel 7, 412 × 839 CSS-пикселей. Браузер отрисовал исходные JS и CSS из репозитория, а перехват маршрутов предоставил тестовый сеанс и JSON из [папки фикстур](../../app/src/test/resources/fixtures/). Запросы на запись обрабатывались в памяти локального прогона. Фотографии рынков отключены на отрисовках с фикстурами, поэтому видны предусмотренные сайтом заглушки.

## Страница и общие действия

| Состояние или действие | Данные и поведение сайта | Снимки |
| --- | --- | --- |
| Проверка сеанса, вход | `GET /api/session` возвращает `user` и основной `account`. Без `user` показаны заголовок, пояснение и кнопка «Войти». Шторка «Вход в Nebula» содержит логин, пароль и вход по отпечатку или лицу. | `web-guest`, `web-login` |
| Загрузка и ошибка | Пока `GET /api/autopilot` ждёт ответа, видна высокая заглушка. Ошибка показывает текст сервера и «Повторить». | `web-loading`, `web-error` |
| Первый запуск | При `account: null` видны объяснение, три шага и «Включить автопилот». Шторка показывает `session.account.cash`, бюджет от 0 с точностью до центов и чипы 25%, 50%, «Всё». Список игроков 3, 5, 8, 10, 12, 15, 20 начинает с `settings.active_count`. По отправке сначала сохраняется состав, затем передаются `{on: true, budget}`. | `web-intro`, `web-enable`, `web-enable-count-open`, `web-enable-count-selected` |
| Мостик и вкладки | `account.total` выводится как «Капитал», `enabled` управляет переключателем, `risk.buy_paused` и `resume_at` меняют подпись рабочего состояния. Счётчик «Команда» равен числу `players.active` плюс `players.bench`. В мобильной полосе видны «Обзор», «Ставки», «Команда», «Журнал», «Правила». | `web-overview`, `web-paused`, `web-team-roster`, `web-rules`, `web-tabs-scrolled` |
| Пауза, удержание, отмена | Нажатие переключателя отправляет `POST /api/autopilot/enable` с `on`. После выключения 5 секунд доступна кнопка «Вернуть». Удержание переключателя или «Пауза» в панели действий открывает интервалы «На час», «На 4 часа», «До утра», «На сутки», «Пока не включу». Запрос времени содержит `hours`, результат сообщает `resume_at`. | `web-pause-hold`, `web-pause`, `web-paused`, `web-pause-undo`, `web-pause-undone` |
| Деньги | Шторка имеет вкладки «Пополнить» и «Вывести», источники «С основного счёта» и «Новые виртуальные». Перед подтверждением показывает старый и новый `account.total`. Доступный остаток берёт из `session.account.cash` или `account.cash`. Используются `/api/account/transfer`, `/api/account/deposit`, `/api/account/withdraw` с `id` и `amount`. На телефоне вывод подтверждается удержанием. | `web-money-transfer`, `web-money-deposit`, `web-money-withdraw`, `web-money-withdraw-hold` |
| Риск | Общая плашка различает исчерпанный лимит, ожидание котировок и заполненный бюджет испытания. Кольца используют `risk.drawdown_pct`, `risk.limit_pct`, `risk.trial.used`, `risk.trial.budget`. «Пересмотреть базу риска» при `drawdown_latched` открывает подтверждение для `POST /api/autopilot/risk/reset`. | `web-risk-latched`, `web-risk-reset`, `web-risk-wait`, `web-risk-scrolled`, `web-risk-capsule` |

Источники сайта для общей страницы, первого запуска и кабинета. [autopilot.js](../../../static/js/pages/autopilot.js), [autopilot-player.js](../../../static/js/pages/autopilot-player.js), [autopilot-ui.js](../../../static/js/pages/autopilot-ui.js)

## Обзор · `/autopilot[?p=30d|7d|1d]`

| Блок | Поля ответа и взаимодействие | Снимки |
| --- | --- | --- |
| «Итог» | `GET /api/autopilot/summary` даёт `profit` за всё время и `periods[p].total`, `periods[p].pct` за выбранный период. «Всё», «30 дн.», «7 дн.», «Сутки» переключаются касанием или скраббером. За всё время «открыто» суммирует `open[].result`, «закрыто» показывает разницу между `profit` и открытым результатом. Кривая читает `curve[]` как пары времени и результата и обрезается по `at` и периоду. Текущая веб-страница рисует чистую кривую, хотя API возвращает `marks`. | `web-overview`, `web-overview-30d`, `web-overview-7d`, `web-overview-1d`, `web-overview-hint`, `web-overview-capsule` |
| «Спад», «Победы», «За сутки», «В игре» | Шкала использует `risk.drawdown_pct` и `risk.limit_pct`, победы используют `periods[p].wr/wins/closed`. Сутки берут `account.day_change` и `periods["1d"]`. Если есть `day_bets`, карточка переворачивается и показывает последние закрытые ставки с `title`, `pnl` и переходом по `event_slug`. «В игре» суммирует стоимость, выплаты и доли тем из `open[].value/shares/cat_name`. | `web-overview`, `web-overview-day-flip`, `web-overview-lower`, `web-overview-drawdown-hint`, `web-overview-wins-hint`, `web-overview-day-hint`, `web-overview-in-play-hint` |
| «Требует внимания» и стопка ставок | `attention[]` с `kind: "leader_out"` показывает игрока, рынок и текущий результат. В `open[]` используются `title`, `outcome`, `player`, `entry`, `price`, `cost`, `value`, `result`, `shares`, `end`, `leader_out`. Нажатие раскрывает стопку, следующее открывает карточку поверх страницы. Карточка рисует кольцо `value / shares` и график из `GET /api/prices?token=…&window=1w`. | `web-overview-lower`, `web-overview-bet-fan`, `web-overview-bet-sheet` |
| «Кто принёс», «По дням» | Первое ранжирует `players.active` и `players.retired` по `copies_lifetime.pnl` и показывает `wr`. Второе рисует `daily`, число дней и число дней в плюс. | `web-overview-results` |
| Пусто, ошибка части страницы | При отсутствии ставок и результата каждый блок показывает свой пустой текст. Ошибка `/summary` находится под мостиком и вкладками. | `web-overview-empty`, `web-overview-empty-lower`, `web-summary-error` |

В фикстуре `ap_parity_summary.json` сохранены капитал $199,80 и итог за 7 дней −$0,20 из `accounts.json` и `ap_summary.json`. Использованы тестовые записи переворота и внимания для проверки раскрытия. [autopilot-ui.js](../../../static/js/pages/autopilot-ui.js)

## Ставки и копии

| Вид или действие | Маршрут и ответ | Снимки |
| --- | --- | --- |
| «Ставки» · «Открытые», «Закрытые», «Все» | `GET /api/autopilot/bets?status=` возвращает список. Рынок, игрок и ценовая цепочка берутся из `title`, `event_slug`, `player`, `wallet`, `entry`, `price`, `proceeds`, `bought`. Строка содержит `cost`, `value`, `result`, `shares` или поля закрытия `closed`, `resolved`, `pnl`. | `web-bets-open`, `web-bets-closed`, `web-bets-all`, `web-bets-loading`, `web-bets-empty`, `web-bets-error` |
| Подробности ставки | Нажатие раскрывает строку. Для открытой ставки подставляется оценка `POST /api/quote` с `side: "sell"`, `type: "market"`, `condition`, `token`, `shares`, из ответа берутся `shares` и `receive`. У закрытой показаны способ и время закрытия. В актуальном веб-коде раскрытие ставки автопилота показывает оценку продажи и ссылки, отдельной кнопки продажи в этой строке нет. | `web-bets-open-details`, `web-bets-closed-details` |
| «Копии сделок» | `GET /api/autopilot/events?status=` возвращает копии с `status`, `reason`, `side`, `leader_size`, `leader_price`, `amount`, `shares`, `price`, `fee`, `at`, `leader_ts`, `source`. Гистограмма задержки строится по успешным строкам, полоска причин группирует пропуски и открывает свой фильтр. Равные соседние пропуски сворачиваются в одну строку с множителем. | `web-copies`, `web-copies-filled`, `web-copies-waiting`, `web-copies-skipped`, `web-copies-failed`, `web-copies-filter-reason`, `web-copies-loading`, `web-copies-empty`, `web-copies-error`, `web-copies-delay-tooltip` |
| Подробности копии | Раскрытие показывает сделку игрока, копию, цену, время, причину, ссылки. Список «Почему скопировано» получает `checks` как массив троек или JSON-строку. | `web-copies-details`, `web-copies-skipped-details` |

Состояния ставок и копий воспроизводятся из `ap_parity_bets.json` и `ap_parity_events.json`. [autopilot-history.js](../../../static/js/pages/autopilot-history.js), [trades.js](../../../static/js/trades.js)

## Команда

| Вид или действие | Данные и поведение | Снимки |
| --- | --- | --- |
| Путь игрока и состав | `GET /api/autopilot` возвращает `players.active`, `players.bench`, `players.retired`, `players.banned`. Число кандидатов в шапке берётся из `GET /api/autopilot/candidates?passed=1`, поле `total`. Карточка состава отображает `copies_lifetime` и `copies_episode`, долю, занятость, текущий риск и пояснения. Свайпы показывают действия в щели. Оборот лениво загружает историю через `/api/autopilot/log` по кошельку. | `web-team-roster`, `web-team-roster-empty`, `web-team-roster-expanded`, `web-team-roster-swipe-left`, `web-team-roster-swipe-right`, `web-team-roster-flip` |
| Скамейка и действия | `probation.days/need_days`, `shadow`, `need_events/need_bets`, `ready/early_ok` управляют прогрессом и подписью. Подтверждения закрепления, замены, исключения, перевода и удаления ведут в `POST /api/autopilot/action` с `wallet` и `action`. «Пересмотреть состав» запускает `POST /api/autopilot/review`. | `web-team-bench`, `web-team-bench-lower`, `web-team-bench-empty`, `web-team-bench-promote`, `web-team-bench-remove`, `web-team-roster-pin`, `web-team-roster-replace`, `web-team-roster-replace-hold`, `web-team-roster-ban`, `web-team-roster-ban-hold`, `web-team-review`, `web-team-retired`, `web-team-retired-restore`, `web-team-banned`, `web-team-banned-tooltip`, `web-team-bench-drag` |
| Кандидаты | Поиск по имени или адресу с задержкой, переключатель `passed` и сортировка. `GET /api/autopilot/candidates?passed=…&q=…` возвращает `rows`, `total`, `scout`. «Почти прошли» отдельно читает `passed=0` и сортирует по количеству причин отсева, затем по баллам. Поле адреса принимает `0x` и 40 шестнадцатеричных знаков. Пока отправляется действие `bench`, форма блокирует повторную отправку. | `web-team-candidates`, `web-team-candidates-near`, `web-team-candidates-unfiltered`, `web-team-candidates-search`, `web-team-candidates-search-focused`, `web-team-candidates-loading`, `web-team-candidates-empty`, `web-team-candidates-error`, `web-team-candidate-tooltip`, `web-team-address-invalid`, `web-team-address-pending` |
| «Оценка игрока» | `GET /api/autopilot/player?wallet=…` возвращает карточку, анализ по периодам, вердикт и проверки, категории, историческую модель и последние ставки. `GET /api/autopilot/decisions?wallet=…&limit=10` возвращает обоснования изменения копирования. Шторка открывается на половину, тяга за ручку разворачивает её. | `web-team-player-half`, `web-team-player-full`, `web-team-player-analysis`, `web-team-player-history`, `web-team-player-loading`, `web-team-player-error`, `web-team-player-collecting-history`, `web-team-roster-risk-expanded`, `web-team-player-risk-reset`, `web-team-bench-player` |

Основные поля команды берутся из `ap_parity_state.json` и дополнений `ap_parity_candidates.json`, `ap_parity_player.json`, `ap_parity_bench_player.json`, `ap_parity_decisions.json` и `ap_parity_journal.json`. [autopilot-team.js](../../../static/js/pages/autopilot-team.js), [autopilot-player.js](../../../static/js/pages/autopilot-player.js)

## Журнал

«Все», «Состав», «Настройки», «Вкл. и риск» фильтруют `GET /api/autopilot/log` на клиенте. Даты группируют записи по дню. Нажатие открывает полное время, «Профиль игрока» и «Почему так» для записи с `wallet`. Подробности запрашивают вердикт и первые шесть проверок у `GET /api/autopilot/player?wallet=…`. Зафиксированы `web-journal`, `web-journal-expanded`, `web-journal-team`, `web-journal-rules`, `web-journal-risk`, `web-journal-loading`, `web-journal-empty`, `web-journal-error`. [autopilot.js](../../../static/js/pages/autopilot.js), [autopilot-ui.js](../../../static/js/pages/autopilot-ui.js)

## Правила и настройки

«Стратегия» выводит редактируемое предложение из `settings.active_count/copy_pct/min_payout/copy_mode/limit_wait_min/copy_slip/event_cap_pct/max_portfolio_drawdown_pct` и `share`. Ниже «Деньги автопилота», «Просадка», «Бюджет испытания» и семь карточек «Подробно». «Сравнение» использует статистику `stats.closed/roi`, `GET /api/autopilot/backtest` и нулевой ориентир «Ничего не делать». Раскрытие «Проверка правил на истории» показывает метрики `result.roster` и `result.baseline`, таблицу `result.players`, дату `as_of` и `limitations`. «Пересчитать» вызывает `POST /api/autopilot/backtest`. Снимки `web-rules`, `web-rules-details`, `web-rules-comparison`, `web-rules-backtest`, `web-rules-backtest-loading`, `web-rules-backtest-running`, `web-rules-backtest-empty` и `web-rules-backtest-error`. [autopilot.js](../../../static/js/pages/autopilot.js), [autopilot-history.js](../../../static/js/pages/autopilot-history.js)

Кнопки «Пополнить» и «Вывести» в карточке правил открывают общие шторки виртуального счёта. В обеих сумма начинается от $1. Чипы предлагают $100, $500, $1 000 и $5 000. Подтверждение вывода на сенсорном устройстве занимает 1,2 секунды. Черновик хранится в этой вкладке 10 минут с привязкой к счёту и виду операции. Ошибка сервера появляется под чипами. Снимки `web-rules-deposit`, `web-rules-withdraw`, `web-rules-withdraw-hold`, `web-rules-deposit-error`, `web-rules-withdraw-error`, `web-rules-deposit-draft-restored` и `web-rules-withdraw-draft-restored`. [Общие денежные шторки](../../../static/js/layout.js)

Настройки открываются с мостика или из «Правил». На телефоне видны ручка, заголовок, статус изменений, прокручиваемые финансовые карточки, поиск, сегмент «Основные / Все параметры», шесть групп и закреплённые действия внизу. Поля, видимые на выбранной вкладке, зависят от черновика `selection`, `copy_mode` и `retention_mode`. Экран рассчитывает предварительный размер копии от `share`, предел события и бюджет испытания от `account.total`. Ввод проходит проверку диапазонов и целых значений. Сохранение отправляет только изменения в `POST /api/autopilot/settings`. «По умолчанию» подставляет `defaults` в черновик. Закрытие изменённой формы показывает подтверждение.

| Группа | Ключи параметров | Снимки |
| --- | --- | --- |
| Капитал и обязательный риск | `active_count`, `copy_pct`, `max_portfolio_drawdown_pct`, `event_cap_pct`, `max_drawdown_pct` | `web-settings-group-capital`, `web-settings-slider` |
| Период и достаточность истории | `history_window`, `history_min_events`, `min_bets`, `min_recent` | `web-settings-group-history`, `web-settings-dropdown`, `web-settings-validation` |
| Отбор игроков | `selection`, `min_skill_edge`, `min_wr`, `min_lb`, `min_roi`, `min_edge`, `max_top_share`, `max_slip`, `cat_mode`, `cat_min_events` | `web-settings-group-selection`, `web-settings-mode-winrate` |
| Что копировать и как | `copy_mode`, `limit_wait_min`, `copy_slip_pct`, `copy_slip`, `min_payout`, `price_min`, `min_leader_trade`, `preferred_horizon_days`, `max_days_to_end` | `web-settings-group-execution`, `web-settings-mode-market` |
| Новые игроки и испытание | `bench_size`, `trial_budget_pct`, `probation_days`, `probation_min_bets`, `allow_early`, `early_days`, `bootstrap` | `web-settings-group-probation`, `web-settings-switch-off` |
| Удержание, прибыль и замены | `retention_mode`, `profit_giveback_pct`, `profit_activation_pct`, `profit_floor_usd`, `reduction_pct`, `loss_streak`, `recent_min_wr`, `inactive_days`, `rotation`, `rotation_margin`, `min_tenure_days`, `max_swaps_per_day`, `cooldown_days` | `web-settings-group-retention`, `web-settings-mode-legacy` |

Дополнительные кадры `web-settings-half`, `web-settings-full`, `web-settings-all`, `web-settings-impact-carousel`, `web-settings-search-empty`, `web-settings-discard`, `web-settings-defaults` показывают переходы редактора. Числовые поля с основными пределами имеют ползунок, а поля с другими шагами сохраняют свой тип ввода. [autopilot-settings-dialog.js](../../../static/js/pages/autopilot-settings-dialog.js), [autopilot-settings-model.js](../../../static/js/autopilot-settings-model.js)

## Расхождение в шторке игрока

В мобильной веб-шторке некоторые вложенные блоки сжимаются по высоте при заполнении всех разделов. В Playwright тело шторки прокручивалось, но контейнер последних ставок имел высоту 2 CSS-пикселя при высоте строки 63. Столбцы «По месяцам» имели нулевую высоту, а строки «По категориям» были обрезаны своим контейнером. В нативных снимках показаны строки и столбцы из той же фикстуры. Это видно в парах анализа и истории игрока. [Стили веб-шторки](../../../static/css/app.css)

## Воспроизведение локальных снимков

Запустить из репозитория при установленном Playwright и Chromium.

```sh
node research/ui_audit/autopilot-parity.cjs
```

`AP_CHROMIUM_PATH` задаёт путь к системному Chromium, `AP_CAPTURE` ограничивает прогон группами через запятую (`overview,bets,team,journal,settings,errors`), `AP_CAPTURE_SETTINGS_ALL=1` добавляет кадры прокрутки настроек. Команда пишет `web-*.png` в [autopilot/](autopilot/) и использует только локальный статический сервер. Гостевые снимки рабочего сайта сделаны отдельным прогоном, поэтому сохраняются при повторном запуске команды.

Снимки фиксируют внешний вид состояний, включая открытую щель свайпа и кадр удержания. Физические вибрации, нативные клавиатуры и поведение рабочего сервера в авторизованном сеансе требуют отдельных проверок на телефоне.
