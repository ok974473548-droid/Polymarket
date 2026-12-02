# План: довести родное Android-приложение Nebula до уровня сайта

Документ для исполнителя (другой нейросети или разработчика). Цель — **родное приложение (Kotlin + Jetpack Compose) с теми же
функциями и тем же уровнем интерфейса, что у мобильной версии сайта**, без страниц сайта внутри. Читать целиком перед началом.

Состояние на начало: приложение 2.5.0, сервер 1.48.2 (`https://polycontur.up.railway.app`), ветка `claude/deploy-test-model-yhqdyr`.

---

## 1. Что это за проект (коротко)

- **Nebula / «Контур рынка»** — аналитика Polymarket и **виртуальная** торговля: копирование сделок трейдеров и автопилот, который
  сам подбирает трейдеров («игроков») и копирует их. Деньги виртуальные, цены и стаканы — живые Polymarket.
- **Сервер** — Python 3.14 без сторонних пакетов (`app.py`, пакет `kontur/`). Все данные приложение берёт из его JSON API.
- **Сайт** — `static/` (JS без сборки). **Это эталон**: каждая функция, каждая подпись и каждое поведение в приложении должны
  совпадать с сайтом. Если не ясно, как должно быть, — открыть сайт (локально или на сервере) на телефонной ширине и сделать так же.
- **Пользователь говорит по-русски.** Все тексты интерфейса — на русском, простым языком, без англицизмов и жаргона, так же, как
  на сайте. Комментарии в коде — по-английски (так принято в проекте).
- Обязательно прочитать: `CLAUDE.md` (договорённости проекта), `README.md` (разделы «Android-приложение» и «Новое в …»),
  `AUTOPILOT.md` (как работает автопилот — нужно, чтобы правильно подписывать цифры).

## 2. Как устроено приложение сейчас

Папка `android/app/src/main/java/com/kontur/market/`:

| Файл | Что внутри |
|---|---|
| `MainActivity.kt` | `FragmentActivity`, Compose, замок по отпечатку при запуске и после 5 мин в фоне, ссылки из уведомлений (`EXTRA_LINK`), ярлык «Сменить сервер» |
| `App.kt` | Состояние входа (`Stage`), нижняя навигация (`Tab`: Портфель, Автопилот, Рынки, Трейдеры, Ещё), **маршрутизация**: `st.overlay` — экран поверх вкладок (ключи `/event/<slug>`, `/traders/<0x…>`, `/copy`, `/search`, `/watchlist`, `/notify`, `/tags`, `/tags/<slug>?l=`, `/app-settings`, `/ap/rules`, `/ap/team`, `/ap/journal`; префикс `web:` — страница сайта в WebView); перевод ссылок сайта во вкладки (`LaunchedEffect(st.overlay)`); экран «Ещё» |
| `Api.kt` | HTTP-клиент: cookie общие с WebView (`CookieManager`), gzip, ошибки `SignedOut` (401) и `ApiError` (текст `{"error": …}` сервера). Заголовок Origin не шлётся (сервер проверяет его только если он есть) |
| `Load.kt` | `rememberLoad(keys, everySec) { … }` — загрузка с повтором и автообновлением; при ошибке старые данные остаются |
| `Ui.kt` | Тема (`Nb` — палитра сайта), `NbCard`, `Figure`, `Pill`, `BrandButton`, `ErrorCard`, `Placeholder`, `Empty`, `SectionTitle`, `Eyebrow`, `LocalStill` (без анимаций — для снимков) |
| `Fmt.kt` | Форматы как на сайте: `usd`, `signedUsd`, `signedPct`, `cents`, `compact`, `chance`, `nameOf` (имя по умолчанию Polymarket → короткий адрес), `cleanNames` (то же внутри текста) |
| `Ic.kt` | Свои линейные иконки (без библиотеки иконок) |
| `RemoteImage.kt` | Картинки через прокси сервера `/img?u=` с кэшем |
| `PortfolioScreen.kt` | Счета, заявки (отмена), открытые позиции |
| `AutopilotScreen.kt` | Обзор: вкл/выкл и пауза на время, итог по периодам, кривая, «требует внимания», открытые ставки, команда |
| `AutopilotMore.kt` | Правила (10 главных), команда с действиями, журнал, деньги (`MoneySheet`) |
| `MarketsScreen.kt` | Каталог `/api/markets` (сортировки, подгрузка), `YesNo`, `OutcomeButton` |
| `EventScreen.kt` | Событие: график шансов (периоды 1Ч–ВСЕ), исходы, правила; вид `round` → `RoundScreen` |
| `RoundScreen.kt` | Криптораунд: цель, цена, отсчёт, прошлые раунды |
| `Ticket.kt` | Тикет: купить/продать, по рынку/лимитная, стакан, предпросмотр `/api/quote` → `/api/order` |
| `TradersScreen.kt`, `TraderScreen.kt` | Рейтинг; профиль трейдера; `CopySheet` (начать копировать) |
| `CopyScreen.kt` | Профили копирования, кого копирую, пауза, стоп |
| `Lists.kt` | Поиск, избранное (`rememberWatch`, `WatchButton`), уведомления |
| `TagsScreen.kt` | Теги; `SettingsScreen` (пароль) |
| `WebPane.kt` | Один WebView для страниц сайта (UA `NebulaNative/` — сайт прячет свою нижнюю панель) |
| `Lock.kt` | BiometricPrompt |
| `NotifyWorker.kt`, `Prefs.kt` | Фоновые уведомления раз в ~15 мин; настройки (сервер, замок) |

**Шаблон каждого экрана** (соблюдать): `XxxScreen(api, onSignedOut, …)` загружает данные через `rememberLoad` и отдаёт их в
`internal fun XxxBody(data, error, …)`, который только рисует. `XxxBody` используется в снимках Paparazzi
(`app/src/test/java/com/kontur/market/ScreensTest.kt`, данные — `app/src/test/resources/fixtures/*.json`, сохранённые ответы сервера).

## 3. Как собирать и проверять

```bash
# сервер локально (нужен для данных и сравнения с сайтом)
python app.py --port 8799 --db /tmp/k.sqlite3
```

Тестовый пользователь создаётся на своей копии базы (`auth.setup` через `POST /api/auth/setup` на пустой базе или приглашение).
**Не работать на рабочей базе и не трогать чужие аккаунты.**

```bash
cd android && ANDROID_HOME=/opt/android-sdk gradle assembleDebug          # отладочная сборка
cd android && ANDROID_HOME=/opt/android-sdk gradle recordPaparazziDebug   # записать снимки экранов
cd android && ANDROID_HOME=/opt/android-sdk gradle verifyPaparazziDebug   # сверить снимки
cd android && ANDROID_HOME=/opt/android-sdk gradle assembleRelease        # выпуск (нужен ключ, см. ниже)
```

- Эмулятора нет (нет KVM), поэтому **каждый новый экран обязательно получает снимок Paparazzi**, и его надо открыть и посмотреть
  глазами (как картинку) — это единственная визуальная проверка. Снимок сравнить со скриншотом сайта той же страницы на ширине
  390 px (Playwright: `devices["Pixel 7"]`, `NODE_PATH=/opt/node-tools/node_modules`).
- Тесты сервера (если меняется сервер): `PYTHONPATH=.:tests python -m unittest discover -s tests -p 'test_*.py'`,
  интерфейс сайта: `node --test tests/*.test.mjs`, `node tests/check_names.mjs`.
- **Ключ выпуска** (`android/nebula-release.jks` + `android/keystore.properties`) **не в git** и хранится у владельца. Попросить у
  владельца и положить в `android/`. Никогда не коммитить. Отладочные сборки подписаны `~/.android/debug.keystore`.
- Версия приложения — `versionCode`/`versionName` в `android/app/build.gradle.kts` (2.6.0 → 20600 и т. д.), строка в README
  (раздел «Android-приложение», список этапов).

## 4. Правила работы (не нарушать)

1. **Сайт — эталон.** Перед каждым экраном прочитать соответствующий JS-модуль (таблица в разделе 6) и повторить: те же данные,
   те же подписи, те же формулы показа (что считается «итогом», «вложено», «при выигрыше» — см. `static/js/trades.js`,
   `pages/trader.js` `betFigures`, `autopilot-display.js`). **Не придумывать свои расчёты денег** — брать готовые поля сервера.
2. **Никаких страниц сайта внутри** в конце работы: каждый `open("web:…")` и `openWeb(…)` заменить на родной экран. Исключение
   одно — добавление ключа доступа (WebAuthn) — оно делается через Credential Manager (раздел 6.10), а не WebView.
3. Сервер менять только если без этого нельзя; новый маршрут — через `@api(...)` в `app.py`, с тестом и строкой в README (см. `CLAUDE.md`).
4. Имена трейдеров — только `Fmt.nameOf(name, wallet)`; тексты с именами — `Fmt.cleanNames`.
5. Деньги и действия: кнопка не отправляет запрос дважды (флаг `sending`), ошибка сервера показывается его текстом, после действия
   — `refresh()` нужных данных. Подтверждение (диалог) — для вывода денег, выключения автопилота, «Перестать копировать»,
   исключения игрока, удаления профиля — как на сайте.
6. Системный «назад» закрывает верхний слой (шторку, диалог, экран поверх вкладок), а не выходит из приложения (`BackHandler`).
7. Загрузка — заглушки той же высоты, что содержимое (без прыжков). Ошибка — `ErrorCard` с «Повторить». Пусто — `Empty` с понятной фразой.
8. Коммиты — на ветку `claude/deploy-test-model-yhqdyr`, по одному на раздел, с понятным русским описанием. Выкладка сервера —
   только если сервер менялся (`git push origin HEAD:main`, потом проверить `/healthz`).

## 5. Интерфейс: привести к уровню сайта (делать первым — от этого зависят все экраны)

Сейчас экраны собраны из стандартных деталей Material 3 и похожи на сайт только цветом. Нужно перенести **язык интерфейса сайта**.
Источник: `static/css/app.css` (токены `:root`), `css/nebula-motion.css`, `nebula-five.css`, `nebula-seven.css`,
`nebula-autopilot2.css`, `nebula-traders.css`, `nebula-lab.css`; поведение — `static/js/ui-motion.js`, `ui-shell.js`,
`static/js/nav/*.js`, `core.js` (`modal`, `sheetDrag`, `sheetSwipe`, `detents`, `holdTo`).

| № | Что сделать в приложении | Где на сайте |
|---|---|---|
| UI-1 | Токены: радиусы 16/12/999, тени `--surface-shadow`, градиент карточки `--card`, `--well`, шрифт Onest (лежит в `static/fonts/`, подключить как `FontFamily` из assets) | `app.css :root` |
| UI-2 | Движение 1.48: длительности 160/260/380 мс (на телефоне ×1,3 = 210/340/500), кривые `ease-out (.05,.7,.1,1)` для появления, `ease-in (.3,0,.8,.15)` для ухода, пружина ≤ 8 % перелёта; уход быстрее появления; списки выходят по очереди (30 мс, первые 8); нажатие — 0,97 | `README` «Новое в 1.48.0», `nebula-motion.css` |
| UI-3 | Шторка с тремя высотами (половина / почти весь экран / закрыта), свайп вниз с любого места при прокрутке к началу | `detents`, `sheetSwipe` в `core.js` |
| UI-4 | Переключатель-сегмент с «жидкой» подложкой (подложка перетекает к выбранному) вместо стандартного `SegmentedButton` | `.seg-ind`, `glide` в `ui-motion.js` |
| UI-5 | Цифры-барабаны: суммы меняются прокруткой цифр коротким путём | `static/js/roll.js` |
| UI-6 | Переворачивающиеся карточки (нажатие — оборот с подробностями) | `flipCards` в `nav/reveal.js`, `.flip-card` |
| UI-7 | Свайп строки с действием в щели (две стороны) | `swipeRows` в `nav/gestures.js` |
| UI-8 | Удержание для опасных действий (вывод денег): `holdTo` с заливкой | `nav/money.js`, `core.js holdTo` |
| UI-9 | Раскрытие «показать ещё N строк», подсказка «?» с объяснением | `clampMore`, `hint()` в `core.js` |
| UI-10 | Скрыть суммы (приватность, удержание показывает) | `privacyOn`/`setPrivacy` |
| UI-11 | Вибрация на действиях (настройка вкл/выкл) | `haptic` в `nav/shared.js` |
| UI-12 | Сжатие шапки при прокрутке (крупная сумма уходит в маленькую шапку) | `[data-head-figure]` в `ui-shell.js` |
| UI-13 | Пустые состояния с рисунком туманности | `EMPTY_ART` в `core.js` |

Результат раздела: набор своих компонентов в `ui/` (например `NbSegment`, `NbSheet`, `RollText`, `FlipCard`, `SwipeRow`, `HoldButton`,
`Hint`, `Clamp`), снимки каждого в Paparazzi, и **все существующие экраны переведены на них**.

## 6. Функции, которых нет в приложении (по разделам)

Для каждого пункта: источник на сайте → маршруты API → что должно получиться. Маршруты — `android/docs/API_ROUTES.md`.

### 6.1 Главная (новая вкладка или верх «Рынков»)
- Сайт: `pages/home.js`, `cards.js`. API: `/api/hot` (лучшие трейдеры недели), `/api/markets`, `/api/first-steps`.
- Сделать: «Сейчас горячо» (полоса трейдеров), карточки рынков как на сайте (живая цена с вспышкой, доля «Да/Нет» полосой,
  выплата ×1,5, мини-тикет на карточке), «Первые шаги» для нового пользователя.

### 6.2 Портфель
- Сайт: `pages/portfolio.js` (+ `fillDrawers`), `finance.js`, `trades.js`. API: `/api/account/history?window=`,
  `/api/account/activity`, `/api/account/positions?status=closed`, `/api/account/orders?status=…`, `/api/account/deposit`,
  `/api/account/withdraw`, `/api/account/transfer`, `/api/order` (продажа), `/api/accounts/summary`.
- Сделать: график капитала по периодам; вкладки «Позиции / Заявки / История / Деньги»; закрытые позиции с итогом; ящик позиции
  (раскрытие: подробности, «Продать» с выбором доли, удержание для «продать всё»); движение денег; пополнение и вывод основного
  счёта; переключение счёта (основной / профили / автопилот, `?id=`).

### 6.3 Событие
- Сайт: `pages/event.js`, `probchart.js`, `chart.js`, `livechart.js`, `bookview.js`, `stream.js`.
  API: `/api/event`, `/api/prices` (в т. ч. `start/end` — сравнение периодов), `/api/holders?condition=`,
  `/api/event-trades?event_id=&side=&cursor=`, `/api/news?title=`, `/api/live` (SSE: живые цены и сделки),
  `/api/account/positions` (мои позиции по событию).
- Сделать: график как `probchart.js` (подписи у концов линий, ось с круглым шагом, перетекание при смене периода, сравнение
  периода); вид `match` (цвета команд, счёт, ничья серой), вид `asset` (цена монеты); живые цены через SSE `/api/live`
  (читать поток событий `text/event-stream` по HttpURLConnection); держатели; лента сделок с подгрузкой; новости;
  трансляция матча (`resolutionSource`: Kick/YouTube — встроить, Twitch — ссылкой); «мои позиции» на событии; точность цены
  (`calibration` в ответе `/api/event`).

### 6.4 Тикет
- Сайт: `pages/event.js` (`openTicketSheet`, `body()`), `bookview.js`.
- Сделать: срок лимитной заявки (до конца дня / дата — поле `expires` как в `body()` сайта); полный стакан (15 уровней) с
  полосами объёма; вспышка цены; «Готово» после покупки на секунду; шторка с высотами (UI-3).

### 6.5 Трейдеры и профиль
- Сайт: `pages/traders.js` (паспорта, кольца `ring`, `wonLost`, гистограмма диапазонов `ranges`, подборки), `pages/trader.js`
  (`betFigures`, вкладки, категории). API: `/api/traders` (все параметры: `sort`, `dir`, `period`, `category`, `ranges`, `page`),
  `/api/trader`, `/api/trader/pnl?window=7d|1m|max`, `/api/trader/positions` (`sort`, `title`, `cursor`),
  `/api/trader/trades?side=&cursor=`, `/api/trader/categories`, `/api/autopilot/player?wallet=` (трейдер в автопилоте),
  `/api/autopilot/action` (`bench` — добавить на скамейку).
- Сделать: сортировки ROI/победы/объём/последняя со стрелкой направления, фильтры-диапазоны с гистограммой, страницы рейтинга;
  в профиле — кольца побед/поражений, кривая прибыли с периодами, категории трейдера, сделки, поиск по позициям, сортировка,
  подгрузка, «В автопилот» (на скамейку), блок «в вашем автопилоте» (`/api/autopilot/player`).

### 6.6 Копирование
- Сайт: `pages/copy.js` (мастер на 3 шага). API: `/api/copy/profiles`, `/api/copy/profile` (создать),
  `/rename`, `/pause`, `/delete`, `/api/copy/trades`, `/api/copy/trade` (GET одно, POST создать), `/api/copy/trade/update`,
  `/api/copy/events?account=&status=`, `/api/account/transfer`, `/api/account/positions?id=`.
- Сделать: мастер целиком (цена от/до, проскальзывание, лимиты, «изменить условия»); профили: создать, переименовать, пауза,
  удалить, пополнить/вывести; журнал копий профиля (с причинами пропуска); позиции профиля.

### 6.7 Автопилот целиком
- Сайт: `pages/autopilot.js` (вкладки Обзор/Ставки/Команда/Журнал/Правила), `autopilot-ui.js` (`overviewTop`, `attentionRows`,
  `openBets`, `betSheet`, `payRing`, `whoBrought`, `resultDays`, `drawResultCurve`, `pathStrip`, `curve_marks`),
  `autopilot-team.js`, `autopilot-history.js`, `autopilot-player.js`, `autopilot-settings-dialog.js`,
  `autopilot-settings-model.js` (**все 50 правил с пределами и группами — перенести целиком**), `autopilot-display.js`.
  API: `/api/autopilot`, `/api/autopilot/summary`, `/api/autopilot/bets?status=&wallet=`, `/api/autopilot/events`,
  `/api/autopilot/decisions?wallet=&limit=`, `/api/autopilot/candidates?q=&passed=1`, `/api/autopilot/player?wallet=`,
  `/api/autopilot/backtest` (GET и POST), `/api/autopilot/review`, `/api/autopilot/risk/reset`, `/api/autopilot/settings`
  (`reset: true` — сброс), `/api/autopilot/action`.
- Сделать: обзор как вариант A сайта (кольцо выплаты, «кто принёс», итог по дням, кривая с отметками пополнений); вкладка
  «Ставки» (открытые/закрытые, «копии сделок», шторка ставки с «почему скопировано» — `checks`); «Команда» — путь игрока,
  кандидаты с поиском, испытание на скамейке, страница игрока (`autopilot-player.js`); «Журнал» с решениями политики;
  «Правила» — **все** правила по группам, как в `autopilot-settings-dialog.js`, со сбросом; защита (риск, сброс защиты);
  проверка на истории (запуск и результат); «пересмотреть состав сейчас».

### 6.8 Поиск
- Сайт: `palette.js`, `pages/search.js`. API: `/api/search/home` (недавнее и сохранённое), `/api/search/full`,
  `/api/search/saved` (GET/POST/update/delete — сохранённые поиски с оповещениями), `/api/search/visit`,
  `/api/search/recent/clear`, `/api/search/recent/forget`.
- Сделать: недавние запросы (удаление свайпом), префиксы-кнопки, полный поиск с условиями, сохранённые поиски и оповещения.

### 6.9 Уведомления
- Сайт: колокольчик в `layout.js`, `ui-lab.js`. API: `/api/notifications`, `/read`, `/hide` (свайп убирает).
- Сделать: свайп «убрать»; группировка по дням; переход по ссылке — во все родные экраны.

### 6.10 Настройки и вход по отпечатку
- Сайт: `pages/settings.js`, `passkey.js`. API: `/api/passkeys` (список), `/api/passkey/register/options`, `/api/passkey/register`,
  `/api/passkey/login/options`, `/api/passkey/login`, удаление ключа — см. `API_ROUTES.md`.
- Сделать: **вход и добавление ключа доступа родными средствами** — `androidx.credentials` (Credential Manager,
  `CreatePublicKeyCredentialRequest` / `GetPublicKeyCredentialOption` с JSON из `…/options`). Сервер уже принимает origin
  приложения (`android:apk-key-hash:…`, `passkeys.app_origins`) и отдаёт `/.well-known/assetlinks.json` с обоими сертификатами —
  проверить вход на телефоне владельца. Список ключей с удалением; вибрация вкл/выкл; скрытие сумм; для администратора —
  «Состояние сервиса» и «Скорость у людей» (`/api/admin/*`, таблицы как в `settings.js`), пользователи и приглашения
  (`pages/admin.js`, `/api/admin/users`, приглашения).

### 6.11 Теги
- Сайт: `pages/browse.js`. Сделать: подборки и сортировка тегов как на сайте, «☆ В избранное» для тега.

## 7. Порядок работы

1. Раздел 5 (компоненты интерфейса) — потом перевести на них все текущие экраны. Снимки до/после.
2. 6.7 Автопилот (главная ценность для владельца), 6.2 Портфель, 6.4 Тикет, 6.3 Событие.
3. 6.5 Трейдеры, 6.6 Копирование, 6.1 Главная.
4. 6.8–6.11.
5. Убрать `WebPane` из маршрутов (оставить файл только если нужен для чего-то, чего нельзя иначе — согласовать с владельцем).
6. Выпуск: версия, README (таблица этапов в «Android-приложение»), `assembleRelease` с ключом владельца, проверка подписи
   (`apksigner verify --print-certs` — SHA-256 `26:70:B7:47:…:1A:11:3E`), APK владельцу.

После каждого пункта: сборка без ошибок и предупреждений, снимки Paparazzi записаны и **просмотрены**, `verifyPaparazziDebug`
проходит, коммит, короткий отчёт владельцу по-русски (что сделано, что не проверено на телефоне).

## 8. Критерии приёмки

- Для каждой строки разделов 5 и 6 есть родной экран или компонент; поиск по коду `web:` и `openWeb` ничего не находит
  (кроме согласованных исключений).
- На одних и тех же данных цифры в приложении и на сайте совпадают (сверить вручную минимум: сумма счетов, итог автопилота
  за 7 дней, прибыль трейдера за месяц, предпросмотр покупки $25).
- Снимки всех экранов в `app/src/test/snapshots/images/` и они похожи на сайт той же страницы на ширине 390 px.
- Ни одного ключа, пароля или файла `.jks` в git.

## 9. Известные ловушки

- Именованные параметры: у `MarketsScreen` последний параметр — `title`, поэтому замыкание в конце вызова попадает не туда;
  передавать `openSearch = { … }` по имени.
- `@Composable` нельзя читать внутри `LazyColumn { item { … } }`-построителя вне `item` — поднимать (`val still = LocalStill.current`).
- `LocalInspectionMode` в Paparazzi не включён — для снимков использовать `LocalStill`.
- Кликабельный `Surface` даёт минимум 48 dp — для плотных строк (стакан) брать `Modifier.clickable`.
- Ответ `/api/markets`, `/api/event`, `/api/trader/positions` обёрнут: `{"data": …}`; `/api/traders` — `{"rows": …}`;
  `/api/account/*` и `/api/copy/*` — массив или объект без обёртки. Смотреть фактический ответ.
- Криптораунд идущий отдаёт только последние минуты (`points`), завершённый — целиком.
- Сервер кладёт в журнал имена уже коротко (1.48.1), но старые записи — длинные: `Fmt.cleanNames`.

## 10. Приложенные материалы

- `android/HANDOFF.md` — этот план.
- `android/docs/API_ROUTES.md` — все 107 маршрутов сервера.
- `android/docs/PARITY_PROMPT.md` — **главное задание: перенести абсолютно всё с сайта**; договор — перечень `android/docs/WEB_INVENTORY.md` (547 пунктов).
- `android/docs/UI_PROMPT.md` — задание по интерфейсу и новым способам взаимодействия; живые примеры — `android/docs/ui-proposals.html` (открыть в браузере).
- `CLAUDE.md`, `README.md`, `AUTOPILOT.md` — договорённости, история версий, устройство автопилота.
- `static/js/**`, `static/css/**` — эталон интерфейса и поведения (таблица модулей — в `CLAUDE.md`, раздел «Карта»).
- `android/app/src/test/` — снимки и данные текущих экранов (образец, как делать новые).
- Ключ выпуска — у владельца (вне репозитория).
