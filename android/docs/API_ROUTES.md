# Маршруты сервера Nebula (из `app.py`, 1.48.2)

Живой список с доступом: `GET /api/routes`. Пример ответа любого маршрута — запустить сервер локально (см. HANDOFF.md, раздел 3) и запросить.

| Метод | Адрес | Доступ | Что делает |
|---|---|---|---|
| GET | `/api/health` | все | Сервер отвечает: версия |
| GET | `/api/routes` | все | Список маршрутов API: метод, адрес, кому доступен |
| GET | `/api/session` | все | Кто вошёл, основной счёт и непрочитанные уведомления |
| GET | `/api/auth/invite` | все | Проверить ссылку-приглашение |
| POST | `/api/auth/setup` | все | Создать первого пользователя (администратора) |
| POST | `/api/auth/login` | все | Войти |
| POST | `/api/auth/register` | все | Регистрация по приглашению |
| POST | `/api/auth/logout` | все | Выйти |
| POST | `/api/auth/password` | user | Сменить пароль |
| POST | `/api/passkey/register/options` | user | Начать добавление ключа доступа |
| POST | `/api/passkey/register` | user | Сохранить ключ доступа этого устройства |
| POST | `/api/passkey/login/options` | все | Начать вход по ключу доступа |
| POST | `/api/passkey/login` | все | Войти по ключу доступа |
| GET | `/api/passkeys` | user | Ключи доступа человека |
| POST | `/api/passkey/delete` | user | Удалить ключ доступа |
| POST | `/api/rum` | все | Замеры скорости из браузера (только числа) |
| GET | `/api/admin/users` | admin | Все пользователи |
| GET | `/api/admin/invites` | admin | Приглашения |
| POST | `/api/admin/invite` | admin | Создать приглашение |
| POST | `/api/admin/invite/revoke` | admin | Отозвать приглашение |
| POST | `/api/admin/user/block` | admin | Заблокировать или разблокировать |
| POST | `/api/admin/user/delete` | admin | Удалить пользователя со всеми данными |
| GET | `/api/admin/money-check` | admin | Проверка денег (run=1 — запустить сейчас) |
| GET | `/api/admin/rum` | admin | Скорость у людей: p75 по страницам |
| GET | `/api/admin/health` | admin | Состояние сервиса: поток, копии, задачи, деньги |
| GET | `/api/admin/csp` | admin | Сообщения браузеров о блокировках CSP |
| GET | `/api/admin/schema` | admin | Версии схемы базы и выполненные миграции |
| GET | `/api/status` | все | Состояние потоков, сети, кэша и поиска |
| GET | `/api/home` | все | Главная: подборки рынков |
| GET | `/api/crypto-round` | все | Криптораунд «вверх или вниз»: цель и история |
| GET | `/api/markets` | все | Каталог рынков (order, tag, offset) |
| GET | `/api/event` | все | Событие по адресу (slug) |
| GET | `/api/prices` | все | История цены исхода (token, window, start, end, since) |
| GET | `/api/book` | все | Стакан исхода: 15 уровней с каждой стороны |
| GET | `/api/holders` | все | Крупнейшие держатели рынка |
| GET | `/api/event-trades` | все | Сделки события |
| GET | `/api/news` | все | Новости по названию события |
| GET | `/api/tags` | все | Теги с числом событий (q — поиск) |
| GET | `/api/search` | все | Быстрый поиск (палитра) |
| GET | `/api/search/full` | все | Полный поиск с условиями |
| GET | `/api/search/home` | все | Страница поиска: недавнее и сохранённое |
| GET | `/api/search/saved` | user | Сохранённые поиски |
| GET | `/api/search/status` | все | Состояние индекса поиска |
| POST | `/api/search/visit` | user | Запомнить открытый результат |
| POST | `/api/search/saved` | user | Сохранить поиск |
| POST | `/api/search/saved/update` | user | Изменить сохранённый поиск |
| POST | `/api/search/saved/delete` | user | Удалить сохранённый поиск |
| POST | `/api/search/recent/clear` | user | Очистить историю поиска |
| POST | `/api/search/recent/forget` | user | Убрать строку из истории поиска |
| GET | `/api/traders` | все | Рейтинг трейдеров |
| GET | `/api/hot` | все | Лучшие за неделю |
| GET | `/api/trader` | все | Профиль трейдера |
| GET | `/api/trader/brief` | все | Карточка трейдера при наведении (только из базы) |
| GET | `/api/trader/pnl` | все | Кривая прибыли трейдера |
| GET | `/api/trader/positions` | все | Позиции трейдера |
| GET | `/api/trader/trades` | все | Сделки трейдера |
| GET | `/api/trader/categories` | все | Категории трейдера (подробности считаются в фоне) |
| GET | `/api/accounts/summary` | user | Сводка всех счетов одним снимком |
| GET | `/api/first-steps` | user | Первые шаги |
| GET | `/api/me` | user | Основной счёт и профили копирования |
| GET | `/api/account` | user | Счёт (id — по умолчанию основной) |
| GET | `/api/account/history` | user | Капитал счёта во времени |
| GET | `/api/account/positions` | user | Позиции счёта (status=open|closed) |
| GET | `/api/account/orders` | user | Заявки счёта |
| GET | `/api/account/activity` | user | Движение денег по счёту |
| POST | `/api/account/deposit` | user | Пополнить виртуальный счёт |
| POST | `/api/account/withdraw` | user | Вывести со счёта |
| POST | `/api/account/transfer` | user | Перевести с основного счёта в профиль |
| POST | `/api/quote` | user | Предпросмотр заявки |
| POST | `/api/order` | user | Разместить заявку |
| POST | `/api/order/cancel` | user | Отменить заявку |
| GET | `/api/copy/profiles` | user | Профили копирования |
| GET | `/api/copy/trades` | user | Кого копирует профиль |
| GET | `/api/copy/trade` | user | Одно копирование |
| GET | `/api/copy/events` | user | Журнал копий |
| POST | `/api/copy/profile` | user | Создать профиль копирования |
| POST | `/api/copy/profile/rename` | user | Переименовать профиль |
| POST | `/api/copy/profile/pause` | user | Пауза профиля |
| POST | `/api/copy/profile/delete` | user | Удалить профиль |
| POST | `/api/copy/trade` | user | Начать копировать трейдера |
| POST | `/api/copy/trade/update` | user | Изменить условия копирования |
| POST | `/api/copy/trade/pause` | user | Пауза копирования |
| POST | `/api/copy/trade/delete` | user | Перестать копировать |
| GET | `/api/autopilot` | user | Обзор автопилота (заодно включает поиск игроков) |
| GET | `/api/autopilot/candidates` | user | Кандидаты в состав (q, passed=1) |
| GET | `/api/autopilot/player` | user | Игрок автопилота |
| GET | `/api/autopilot/summary` | user | Итог автопилота по периодам |
| GET | `/api/autopilot/bets` | user | Ставки автопилота |
| GET | `/api/autopilot/log` | user | Журнал автопилота |
| GET | `/api/autopilot/decisions` | user | Решения политики автопилота (wallet, limit) |
| GET | `/api/autopilot/events` | user | Журнал копий автопилота |
| GET | `/api/autopilot/backtest` | user | Последняя проверка на истории |
| POST | `/api/autopilot/enable` | user | Включить или выключить автопилот (budget — перевести) |
| POST | `/api/autopilot/settings` | user | Настройки автопилота |
| POST | `/api/autopilot/risk/reset` | user | Сбросить защиту (портфеля или игрока) |
| POST | `/api/autopilot/action` | user | Действие с игроком (закрепить, убрать, …) |
| POST | `/api/autopilot/backtest` | user | Запустить проверку на истории |
| POST | `/api/autopilot/review` | user | Пересмотреть состав сейчас |
| GET | `/api/watchlist` | user | Избранное |
| POST | `/api/watchlist` | user | Добавить или убрать из избранного |
| GET | `/api/notifications` | user | Уведомления и «пока вас не было» |
| POST | `/api/notifications/read` | user | Отметить прочитанными |
| POST | `/api/notifications/hide` | user | Убрать уведомление |
| GET | `/api/push/key` | все | Открытый ключ пушей сайта |
| GET | `/api/push/latest` | user | Что показать в пуше |
| POST | `/api/push/subscribe` | user | Подписать браузер на пуши |
| POST | `/api/push/unsubscribe` | user | Отписать браузер от пушей |
## Потоки событий (SSE, вне реестра `@api`)

Обе — `GET`, ответ `text/event-stream` (строки `event: …` / `data: {json}` / пустая строка). Читать по `HttpURLConnection`
в фоне с cookie сессии; при обрыве переподключаться через 2–5 с.

| Адрес | Параметры | События |
|---|---|---|
| `/api/stream` | `last=<id>` (или заголовок `Last-Event-ID`) — получить только пропущенное за 2 мин, иначе придёт `resync` | `account` (движение денег), `prices` (счета с изменившейся ценой), `copy`, `fill`, `autopilot`, `notify` — по ним обновлять нужные экраны вместо опроса |
| `/api/live` | `tokens=<t1,t2,…>` (до 40 исходов страницы события), `crypto=<btc|eth|…>`, `round=<slug>` | `price` (цены из стаканов), `crypto` (цена монеты Chainlink), `trade` (покупки раунда, не больше 5 в секунду) — см. `static/js/livechart.js` |
