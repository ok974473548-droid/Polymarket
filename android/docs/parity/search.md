# Расширенный поиск

Веб-источник [search.js](../../../static/js/pages/search.js). Android открывает `/search`, `/search?q=…&kind=…` и `/search?saved=…` из палитры, фразового скринера и навигации.

- Начальный экран включает примеры, сохранённые поиски, историю, популярные рынки и состояние индекса. Сбой загрузки индекса оставляет примеры и форму поиска.
- Результаты используют раскладку, перевод и распознанные условия с сервера. Удаление распознанного чипа редактирует исходную фразу. Явные фильтры, сортировка, вкладка и offset кодируются в маршруте. Если условие было распознано из фразы, значение `none` отключает его для выбранного фасета. Страницы загружаются по 50 результатов.
- Сводная вкладка группирует мои результаты, рынки, трейдеров и теги. Вкладка «Сделки» показывает рынки, включённые в запрос, и прокручиваемую таблицу сделок. Поддерживаются переходы к рынку, трейдеру, в копирование и постановка на скамейку Автопилота.
- Шторка сохраняет имя, исходную фразу, тип, параметры, флаги оповещения и закрепления. Стартовый экран позволяет переключить оповещения, удалить сохранённый поиск и очистить историю. Открытие `?saved=…` разворачивает сохранённые параметры и не регистрирует ещё один запрос в истории. Гостевой режим скрывает личную вкладку и направляет к входу для сохранения.

Код маршрутов, экранов и строк выдачи. [SearchData.kt](../../app/src/main/java/com/kontur/market/SearchData.kt), [SearchScreen.kt](../../app/src/main/java/com/kontur/market/SearchScreen.kt), [SearchResults.kt](../../app/src/main/java/com/kontur/market/SearchResults.kt), [таблица фасетов](../../app/src/main/assets/search-facets.json).

[SearchParityTest](../../app/src/test/java/com/kontur/market/SearchParityTest.kt) и [JSON-фикстура](../../app/src/test/resources/fixtures/search_parity.json) проверяют кодирование полного запроса, однократную запись фразы, удаление чипа по диапазону, фасет с взаимоисключающими условиями, сброс фильтров, восстановление сохранённых настроек, итоговые счётчики, выбор винрейта и тело события истории.

Команда `PYTHONPATH=.:tests python -m unittest discover -s tests -p 'test_search.py'` прошла 18 проверок. `node android/scripts/sync-search-and-api.mjs --check` прошла сверку Android-ресурсов с веб-исходником. Снимки пропущены по согласованию. На Android отдельно не прогонялись изменение оповещений и удаление сохранённого запроса, в Chromium обе операции прошли.

Класс `SearchParityTest` прошёл 6 из 6 проверок, включая модель палитры.

Мобильный сценарий Chromium с локальными ответами подтвердил удаление распознанного условия, выбор фасета и сортировки, запрос offset=50, постановку трейдера на скамейку, сохранение, смену оповещения, удаление, открытие сохранённой ссылки и показ сделок. [Сценарий](../../../research/ui_audit/browse-search-parity.cjs) · [Результат](browse-search-dom.json)

## Источники данных

| Блок | Поля |
| --- | --- |
| Выдача | `GET /api/search/full` принимает `q`, `kind`, `offset`, `record` и явные фасеты. Из ответа используются `go`, `kind`, `groups`, `rows`, `total`, `scanned`, `sort`, `relaxed`, `notes`, `filters`, `parsed.chips/words/sort`. |
| Карточки строк | У результата используются `kind/key/title/image/url`, подсказки `watched/mine/external` и `data`. Для рынка — `top`, `volume24h`, `volume`, `tag_labels`, `end`. Для трейдера — `tags`, `rank`, `pnl`, `copy_wr/copy_n`, `win_rate`, `networth`, `behaviour`. |
| Сделки | `timestamp`, `name/pseudonym/proxy_wallet/profile_image`, `side`, `event_slug/title/icon`, `outcome`, `size`, `price`, `tags`. Сумма считается как `size × price`. |
| История и сохранение | `GET /api/search/home` даёт `saved/recent/trending/index`. `GET /api/search/saved` разрешает `id` в `query/kind/params`. На создание уходит `name/query/kind/params/notify/pinned`, на изменение оповещения `id/notify`, на удаление `id`. |

На AOSP API 28 Android открыл шторку, сохранил запрос `Trump` с оповещениями и закреплением, затем открыл сохранённый запрос. Запрос повторного открытия содержал `kind=events/price_max=0.2/sort=hot/offset=0` и сохранил историю без повторной записи. [Сценарий](../../../research/ui_audit/browse-search-device.py) · [Журнал](browse-search-device.json)
