# Каталог, теги и избранное

Исходник [browse.js](../../../static/js/pages/browse.js) использует [общий список рынков](../../../static/js/pages/home.js), карточку рынка и [жесты строк](../../../static/js/ui-nav.js). Android открывает каталог из вкладки «Рынки», теги из навигации и теги наверху страниц рынков. Избранное доступно по `/watchlist` с вкладками «Трейдеры», «Рынки» и «Теги».

| Сценарий | Android |
| --- | --- |
| `/markets?category=crypto&sort=liquidity` | Сохраняет категорию и сортировку в маршруте. Сервер получает `/api/markets?order=liquidity&tag=crypto&offset=0`. Кнопка «Загрузить ещё» сдвигает offset на 20. Периодическое обновление подменяет данные уже загруженных карточек по slug. |
| Фразовый скринер | Раскрытие, четыре выпадающих условия, предварительный просмотр фразы, возможность убрать условия и перейти по «Найти» в `/search?q=…`. |
| Теги | Поиск с задержкой 400 мс, количество найденных событий, переход на `/tags/<slug>`, сортировка рынков и звезда тега. |
| Избранное | Счётчики вкладок, пустые состояния со ссылками на каталог. До четырёх параллельных запросов за данными рынков или трейдеров. Свайп влево снимает звезду, свайп вправо на трейдере открывает копирование. Восстановление снятой звезды доступно через «Вернуть». |
| Ошибки | Повтор загрузки каталога, тегов и списка избранного. При временном сбое детализации используется последний успешный ответ. |

Код каталога и общих карточек. [BrowseData.kt](../../app/src/main/java/com/kontur/market/BrowseData.kt), [BrowseScreen.kt](../../app/src/main/java/com/kontur/market/BrowseScreen.kt), [BrowseWatchlist.kt](../../app/src/main/java/com/kontur/market/BrowseWatchlist.kt), [MarketCard.kt](../../app/src/main/java/com/kontur/market/MarketCard.kt).

[BrowseParityTest](../../app/src/test/java/com/kontur/market/BrowseParityTest.kt) использует [фикстуру рынков](../../app/src/test/resources/fixtures/markets.json) и подставной загрузчик деталей. Проверяет маршрут, порядок слов и кодирование фразы, загрузку второй страницы и обновление по slug, ограничение параллелизма, порядок ответов, кэш ошибок и пути деталей.

На Android метрики трейдера находятся под именем, на сайте они размещены в горизонтальной таблице. Свайпы трейдера проверены реальными событиями Android в Compose. Сверка оформления и свайпа тега на физическом устройстве остаётся открытой.

Целевая проверка Gradle прошла 4 из 4 сценариев.

Мобильный сценарий Chromium с локальными ответами подтвердил набор из 20 карточек, повтор ошибочного запроса с offset=20, четыре условия фразы, запрос тега после ввода, маршруты трёх вкладок избранного и снятие звезды с возвратом. [Сценарий](../../../research/ui_audit/browse-search-parity.cjs) · [Результат](browse-search-dom.json)

## Источники данных

| Блок | Поля |
| --- | --- |
| Список рынков | `GET /api/markets`, параметры `order`, `tag`, `offset`. Сохраняемый ключ `slug`, карточка получает также `title`, `image`, `end`, `volume24h`, `contracts` и исходы. |
| Теги | `GET /api/tags?q=…` возвращает `at`, `events` и `rows[].slug/label/count`. |
| Избранное | `GET /api/watchlist` даёт `kind`, `key`, `label`, `image`. Трейдер читается по `/api/trader?wallet=…`, используются `stats.name/image/win_rate/pnl`, `overall.rank/pnl`, `networth`. Рынок читается по `/api/event?slug=…`, карточка в избранном получает первые два контракта. Изменение звезды передаёт ключ, тип, подпись, изображение и целевое состояние `on`. |

На AOSP API 28 Android открыл каталог с `order=liquidity&tag=crypto&offset=0`, раскрыл скринер касанием и отправил `GET /api/search/full?q=рынки&offset=0&record=1` по «Найти». Текст `pol` отправил `GET /api/tags?q=pol`, касание результата открыло `/tags/politics` и запросило каталог с `tag=politics`. В избранном два касания в одном Android input-процессе подтвердили снятие звезды и «Вернуть». Сервер записал `on=false` и `on=true`. Обычный сценарий с повторным дампом UI иногда пропускал пятисекундное окно. [Сценарий](../../../research/ui_audit/browse-search-device.py) · [Журнал](browse-search-device.json)

Для повтора короткого сценария отмены скомпилируйте [SearchWatchAction.java](../../../research/ui_audit/SearchWatchAction.java) через `javac` с `android.jar`, переведите класс в DEX через `d8 --min-api 28` и передайте в [Android-сценарий](../../../research/ui_audit/browse-search-device.py) параметры `--watch-action-dex <classes.dex> watch`. Область кнопки по умолчанию соответствует 824 × 1678 px. Для другого разрешения передайте `--undo-point <x> <y>`.

В Compose список запросил страницы с offset `0`, `20` и `20`. Фикстура отклонила первый запрос второй страницы. Кнопка «Повторить» сохранила категорию и сортировку. После ответа каталог показал новую карточку и сохранил первую страницу. Обработчик фонового обновления теперь оставляет ошибку дозагрузки видимой до её повтора. В скринере выбор «Крипто» и «30–70¢» создал два чипа. После сворачивания и удаления первого чипа кнопка «Найти» открыла `/search` с фразой `цена 30-70¢`. [SearchRecoveryTest](../../app/src/test/java/com/kontur/market/SearchRecoveryTest.kt)

На широком экране каталог и избранные рынки используют колонки от 300 dp, а заголовки и кнопки пагинации занимают всю ширину. В тесте каталога две карточки стояли на одной линии, а «Нет» передало первый контракт и `outcome=1`. Тест избранного загрузил `/api/event` с двумя сохранёнными `slug`. Успешный ответ в обёртке `data` дал карточку с исходами, при ошибке появилась ссылка «Недоступный рынок». В пустых вкладках «Найти трейдеров», «Открыть рынки» и «Открыть теги» открыли `/traders`, `/markets` и `/tags`. Свайп вправо открыл мастер копирования с `leader`, свайп влево отправил `kind=trader`, `key` и `on=false`. [Compose](../../app/src/test/java/com/kontur/market/BrowseSearchContentTest.kt) · [Chromium](browse-search-dom.json) · [Веб-сценарий](../../../research/ui_audit/browse-search-parity.cjs)

Из каталога `android` одна команда запускает все сценарии каталога и поиска. В целевом прогоне прошли 36 проверок.

```sh
./gradlew --max-workers=1 -Pkotlin.compiler.execution.strategy=in-process :app:testDebugUnitTest \
  --tests com.kontur.market.BrowseParityTest --tests com.kontur.market.BrowseSearchContentTest \
  --tests com.kontur.market.SearchParityTest --tests com.kontur.market.SearchRecoveryTest \
  --tests com.kontur.market.SearchInteractionsTest
```
