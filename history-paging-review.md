# Разбор пагинации истории у четырёх клиентов + план улучшений Scrollix

## 0. Метод и что именно читалось

Смотрел исходники (ветки по умолчанию, декабрь 2026):

| Проект | Стек | Объём | Ключевые файлы |
| --- | --- | --- | --- |
| [monogram-android/monogram](https://github.com/monogram-android/monogram) | Kotlin, Compose, Decompose, MTProto на Rust | 1155 файлов | `feature/dialog/.../store/DialogHistory.kt`, `ui/DialogHistoryPane.kt`, `DialogNavigation.kt`, `core/database/HistorySlice.kt`, `HistoryHoleRanges.kt`, `network/bridge/DialogPage.kt` |
| [kyra-labs/pingogram-android](https://github.com/kyra-labs/pingogram-android) | Kotlin, Compose, TDLib | 8448 файлов | `core/data/.../HistoryLoads.kt`, `HistoryCache.kt`, `core/domain/.../ChatHistory.kt`, `usecase/PrefetchChatHistory.kt`, `core/ui/.../ScrollingListState.kt`, `docs/PERFORMANCE.md` |
| [MG-Devs-Team/Mategram](https://github.com/MG-Devs-Team/Mategram) | Kotlin, Compose, TDLib, порт td_api в домен | 3759 файлов | `data/utils/ChatHistoryProcessor.kt`, `presentation/messages/.../MessagesContent.kt`, `MessagesViewModel.kt` |
| [JettaXP/pixelGram-android](https://github.com/JettaXP/pixelGram-android) | Kotlin, Compose, TDLib | 261 файл | `feature/chat/ChatController.kt`, `ChatScreen.kt` |

Это не обзор «кто красивее»: интересуют только решения, которые снимают наши баги
(прыжок при открытии, «одно сообщение вместо хвоста», вечная загрузка, разрывы
после jump-to-first) и наши будущие риски.

TDLib есть у всех четырёх, поэтому сравнение с нами честное: те же `getChatHistory`,
те же ограничения на `onlyLocal`, те же страницы по 50.

---

## 1. Что у нас сейчас (для предметности плана)

- `provider/src/data/model/MessageHistory.kt` — окно = **один непрерывный блок**
  (`messages`, `hasMoreOlder`, `hasMoreNewer`, `hasUnloadedGap`, `newerMessages`,
  `totalCount`). Нет ни `windowId`, ни подтверждённых границ начала/конца.
- `provider/src/data/provider/MessageHistoryController.kt` — `pageSize = 50`,
  единый `pageMutex` на **все** запросы (старше/новее/latest/around идут строго по
  очереди), `maxRequestsPerPage = 8`, `maxJumpPages = 100`, «превью-окно» из кэша
  (`isPreviewWindow`), `pendingLive`, `deletedIds`, `aliases`.
- `loadNewerPage()` считает конец так:
  `reachedEnd = page.messages.size < pageLimit || applicable.size < pageLimit - 1`.
- `loadAround()` выводит «есть ли старше» из id: `hasMoreOlder = block.first().messageId > 1`.
- `telegram/src/data/api/TelegramSessionProfiles.kt` — всегда `onlyLocal = false`;
  `MessagePage` не несёт серверного курсора.
- `shared/src/data/storage/CacheStore.kt` — ровно `MaxCachedMessages = 50`
  последних сообщений на диалог, `.takeLast(50)`, без покрытия и без границ.
- `shared/src/features/dialog/DialogMessageListState.kt` — pin-механика
  (`requestBottomPin`, `requestScrollToItem(lastIndex, Int.MAX_VALUE)`),
  `isJumping`/`isJumpingToFirst`, бюджет `MaxNewerPagesAtBottom = 5`.
- `DialogMessageArea.kt` — обычный (не `reverseLayout`) `LazyColumn`,
  `key = rowId`, **без `contentType`**, без `LazyLayoutCacheWindow`.
- `DialogScrollPositionStore` — уже хранит `anchorMessageId + offset + atBottom`
  (это лучше, чем у Mategram/pixelGram, у которых индекс).
- `openChat`/`closeChat` в TDLib не вызываются вовсе; `viewMessages` — с
  `forceRead = true`.

---

## 2. Monogram

### 2.1 Модель запросов

`DialogHistory.kt` держит три независимых «шкалы»:

- `historyGen` — растёт на **каждую замену окна** (jump, переход по дате, поиск,
  jump внутри окна). Любой ответ перед публикацией проверяет `gen == historyGen`.
- `olderRequestId` / `newerRequestId` + `activeOlderRequestId` — на каждое
  направление ровно один актуальный запрос; `ownsRequest()` проверяется **после
  каждого `suspend`**, не только на входе.
- `serverHistoryBoundaryId` — сетевой курсор, который **никогда не выводится из
  кэша**: «A local cache can contain ID 1 while missing the IDs between it and the
  server page. Only a server-derived cursor may establish the true endpoint.»

Это ровно тот класс гонок, который у нас закрыт частично (мьютекс + флаг
`isJumping`), но не структурно: у нас нет способа отбросить ответ, пришедший в
старое окно, кроме как по флагу.

### 2.2 Кэш с дырами, а не «список»

- `HistorySlice(rows, covered, holes, confirmedStart, confirmedEnd, fresh)` —
  покрытие считается по таблице `message_holes` (Room), а `covered` истинно
  **только когда промежуток доказан**, «never because the row count happens to look
  full».
- `subtractHistoryRange` / `mergeHistoryHoles` — чистая арифметика дыр, покрытая
  `HistoryHoleRangesTest`, `HistorySliceTest`, `HistoryPruneTest`,
  `HistoryInvalidationTest`.
- Кэш читается дважды: сначала по `beforeId/afterId`, и если `slice.covered` и
  страница полная — сеть не дергается вообще; иначе кэш показывается как
  «preview», а курсором становится серверная страница.

### 2.3 Пейджинг «вверх» и «вниз»

- `olderHistoryPage()` **крутит запросы**, пока TDLib отдаёт `nextOffsetId`, но не
  отдаёт сообщений и `historyHasMore(rawCount)`: пустая страница не считается
  концом, а «доехали» определяется курсором и `atHistoryOldest(id)`.
- Ошибка **не закрывает** историю: `emit(Msg.HasOlder(true))`, курсор сохраняется,
  а `HistoryPageAdmission` запоминает пару `(generation, cursor)` неудачной
  страницы, чтобы не долбить её в цикле.
- `loadNewer()` зеркально: `offsetId = newest, addOffset = -HISTORY_PAGE_LIMIT`,
  `hasNewer` снимается только по серверному ответу.

### 2.4 Окно ограниченного размера

`HISTORY_PAGE_LIMIT = 80`, `HISTORY_FIRST_LIMIT = 80`, `HISTORY_CACHE_LIMIT = 100`,
а **`HISTORY_PAINT_LIMIT = 40`**: в `LazyColumn` попадает только 40 строк,
остальное лежит в `cachedOlderTail` и подставляется при скролле
(`publishPaintedHistory`, `contiguousOlderCache`). Список в Compose не растёт до
тысяч элементов даже после долгого чтения.

### 2.5 «Следовать за низом» как чистая функция

```kotlin
fun shouldFollowIncomingNewest(
    followBottom: Boolean, scrolling: Boolean,
    newestArrived: Boolean, olderPageGrew: Boolean, cacheToNetwork: Boolean = false,
): Boolean = followBottom && !scrolling && newestArrived && !olderPageGrew && !cacheToNetwork

fun followBottomFromScroll(currentlyFollowing, scrolling, firstVisibleIndex, firstVisibleOffset)
```

Правила отделены от UI и тестируются. Ровно то, что у нас размазано по
`DialogMessageArea`/`DialogMessageListState` и из-за чего мы ловили «прыжок на
одно сообщение».

`shouldPageOlder`: `lastVisibleIndex >= size - 10` **и** `firstVisibleItemIndex != 0`;
`shouldPageNewer`: `firstVisibleItemIndex <= 3`. Порог в элементах, а не «доехал до
края».

### 2.6 UI-гигиена

- `reverseLayout = true` — низ это индекс 0, `scrollToItem(0)` не требует знания
  количества строк и не «прыгает» при препенде.
- `contentType = { msg.mediaKind ?: "text" }` + `key = historyRowKey(msg)`.
- `LazyLayoutCacheWindow(ahead = 1000.dp, behind = 1000.dp)`.
- `MediaScrollGate` — автоплей медиа выключается, пока список скроллится.
- Позиция сохраняется **по id сообщения** (`onSaveScroll(id)`), якорь при
  восстановлении ищется по id, а не по индексу.
- `anchorRequestId` — монотонный счётчик, чтобы один и тот же якорь не
  перескролливался повторно.
- Jump = `getChatHistory(offsetId = messageId, addOffset = -20)` (центрированная
  страница) + отдельный `Msg.Anchor(id, atTop)`; никогда не «листаем до цели».
- Unread-якорь: `anchorUnreadIfNeeded()` + `continueUnreadPaging()` — догружает
  вверх, пока граница непрочитанного не окажется в окне, иначе якорится на самое
  старое.

### 2.7 Тесты

`HistoryLoadingDeviceTest` (Compose + фейковый клиент) проверяет сценарий
целиком: открытие без кэша → incoming → older page → ещё incoming → **проверка
непрерывности** `assertEquals((ids.first()..242).toList(), ids)` и отсутствия
дублей → jump на 50 → `onLoadNewer()` (страниц «новее» ≥ 2) → снова older.
Отдельно `cachedUnreadOpeningSurvivesOfflineAndRetry` — открытие из кэша офлайн и
ретрай.

---

## 3. Pingogram

### 3.1 `ChatHistory` как контракт

```kotlin
data class ChatHistory(messages, reachedStart, reachedEnd = true, windowId = 0)
```

`reachedEnd` явно false, пока окно, загруженное вокруг старого сообщения, не
дотянулось до конца; `windowId` растёт на каждую **замену** окна — «a caller that
gets snapshots on more than one path can tell from it whether one is from before a
replacement». У нас этого идентификатора нет, и UI может отрисовать снапшот,
снятый до замены.

### 3.2 `HistoryLoads` — дедупликация и владение запросом

- `ConcurrentHashMap<LoadKey, Deferred>`: все, кто просит ту же страницу, ждут один
  запрос. `LoadKey(history, kind ∈ {Older, Newer, Around, Newest}, messageId)`.
- `chatLocks` — `Mutex` **на историю**, а не глобальный: older и newer одного чата
  не блокируют друг друга… но выполняются последовательно внутри чата, зато разные
  чаты параллельны.
- Загрузки живут в **application scope**: ушедший экран не отменяет загрузку для
  остальных, кто её ждёт. Отменяема только prefetch-загрузка и только пока к ней
  никто не присоединился.
- `loadId` окна: изменения, пришедшие во время загрузки, копятся в
  `changesWhileLoading` и применяются повторно после merge страницы («TDLib's
  answers and its updates reach the app on different paths»).

### 3.3 `localFirst` и дозаполнение до экрана

- `getChatHistory(limit=50, onlyLocal=true)` — сначала локальная выдача TDLib,
  затем сеть, если локального мало (`accept`-предикат).
- `filled()`: локальные чтения продолжаются, пока страница не наберёт
  `SCREENFUL = 20` или `MAX_FILL_READS = 5` — «TDLib's first local answer often
  holds a single message».
- `around(messageId, offset = -AROUND_NEWER)` где `AROUND_NEWER = 30` — прыжок
  даёт несколько экранов вниз, а не сообщение-в-пустоте.
- Конец истории: `reachedStart = !local && older.isEmpty()` — **только пустая
  серверная страница**; отдельно оговорено: «TDLib can answer with fewer messages
  than asked although there are more».

### 3.4 Окно и память

`HistoryCache`: `MAX_WINDOWS = 3` (LRU, кроме наблюдаемых), `MAX_WINDOW_MESSAGES = 300`
(шесть страниц); «a page loaded past that drops as many from the other end, which
loads again as pages when the list comes back to it». Обновления чата без окна
игнорируются целиком — не надо мапить то, чего никто не видит.

### 3.5 Prefetch по тапу

`PrefetchChatHistory.prefetch(chatId, timeout = 150.ms)`:

- читается **открывающая** страница (`prefetchOpening`), без `openChat`/`viewMessages`;
- загрузка идёт в application scope и живёт дольше таймаута;
- открытие чата **присоединяется** к уже идущей загрузке («the conversation joins
  it rather than asking TDLib again»);
- при одном пейне переход в чат откладывается до готовности страницы, но не дольше
  150 мс — «so its messages compose before the slide».

### 3.6 Compose

`rememberScrollingListState()` = `rememberLazyListState(cacheWindow =
LazyLayoutCacheWindow(aheadFraction = 0.5f, behindFraction = 1f))`: половина экрана
вперёд композитится в простое, экран назад остаётся скомпонованным.

`docs/PERFORMANCE.md` §3 фиксирует правила текстом: страница 50, prefetch за 20
элементов до края **в обе стороны**, unread-открытие через
`from_message_id = last_read_inbox_message_id, offset = -30`, окно ≤ 300,
`openChat`/`closeChat`, `viewMessages` батчем не чаще раза в 300 мс и с
`forceRead = false`, приоритеты файлов 32 (видимое) / 16 (prefetch) / 1 (фон).

---

## 4. Mategram

Плюсы:

- `reverseLayout = true`, `LazyLayoutCacheWindow(0.5f, 0.5f)`.
- **Автодобор до экрана**: после страницы `if (_items.value.size < 15) loadMoreHistory(limit)`
  — не «пустой экран с плашкой», а ещё страница.
- Конец истории ставится только по **пустой** странице (`from != 0L && list.isEmpty()`).
- `loadHistoryAround(startMessageId)` поднимает `canLoadNewer = true`,
  `isAtLiveHead = false`.
- Точечные мутации состояния на апдейты (`processUpdateContent`,
  `processUpdateInteractionInfo`, `processUpdatedMessage`, `processDeleteMessages`)
  вместо перезагрузки окна.
- Буфер альбомов: `albumMessageBuffer` + debounce 500 мс, потому что TDLib присылает
  элементы альбома по одному.

Минусы (антипаттерны, которые **не** копируем):

- `canLoadNewer` инициализируется в `false`: после jump `loadHistoryAround` его
  поднимает, но любая ветка, закрывшая окно, оставляет флаг снятым до
  следующего jump.
- Один общий `isLoadingHistory` на оба направления: `loadMoreNewer`/`loadMoreHistory`
  молча выходят, если в этот момент идёт загрузка другого направления — запрос
  просто теряется.
- `if (rawMessages.size < limit) { canLoadNewer = false; isAtLiveHead = true }` —
  короткая страница объявлена концом.
- Прокрутка по индексу (`animateScrollToItem(index)`, `scrollToItem(state.messages.lastIndex)`)
  — то, от чего мы уже ушли к pin/якорю.

---

## 5. pixelGram

Плюсы:

- `messages: MutableMap<Long, TdApi.Message>` — дедупликация по id «бесплатно».
- **Трёхступенчатый `reveal(id)`**: (1) догрузка вниз от текущего минимума, пока
  цель не появится (с лимитом `RevealPages`), (2) `getChatHistory(id, -20, 60)`
  вокруг цели, (3) `getMessage(chatId, id)`. Даже для удалённых/недоступных
  сообщений есть третий шанс.
- `reachedEnd` включается **только** пустой страницей: `page != null &&
  list.isEmpty() && from != 0L`.
- Первая страница докручивается, если пришло 1..9 сообщений.

Минусы:

- `publish()` пересортировывает весь словарь и перегруппировывает альбомы на каждый
  апдейт.
- Нет ограничения окна — при долгом чтении словарь растёт без конца.
- Нет `reverseLayout` и нет id-якоря: прокрутка индексная.
- `ViewMessages` с `forceRead = true` на каждое новое сообщение.

---

## 6. Сводные best practices

1. **Идентичность окна.** Монотонный `windowId`/`generation`, который меняется на
   каждую замену окна (jump, поиск, переход по дате) и проверяется перед каждой
   публикацией. (Monogram, Pingogram)
2. **Идентификатор запроса на направление.** `older` и `newer` — независимые
   каналы со своими request id и «последний побеждает». (Monogram)
3. **Курсор — только серверный.** Локальный кэш не имеет права двигать сетевой
   курсор и объявлять конец. (Monogram)
4. **Конец истории доказывается, а не угадывается.** Пустая серверная страница,
   `id <= 1` для начала; короткая страница — не доказательство. (Pingogram,
   Mategram, pixelGram — все три это подчёркивают)
5. **Ошибка страницы ≠ конец истории.** Флаг `hasMore*` сохраняется, курсор тоже,
   повтор возможен; неудачная пара `(generation, cursor)` запоминается, чтобы не
   зациклиться. (Monogram)
6. **Локальный проход первым.** `onlyLocal = true`, затем сеть; дозаполнение до
   экрана (`~20` сообщений / `≤5` чтений). (Pingogram)
7. **Окно ограниченного размера.** 300 сообщений LRU (Pingogram) или 40
   отрисованных строк + tail-буфер (Monogram); выброшенное возвращается страницей.
8. **Кэш с покрытием.** Дыры/подтверждённые границы в БД, `covered` только по
   доказанному диапазону. (Monogram)
9. **«Следовать за низом» — чистая функция** от событий, а не от разницы размеров
   списка. (Monogram)
10. **Порог предзагрузки в элементах** (10–20) и запрет пейджинга у live edge.
    (Monogram 10/3/20, Pingogram 20)
11. **Jump = центрированная страница** (`offset = -20…-30`) + отдельный якорь,
    никогда не «листаем до цели». (все четыре)
12. **Unread-якорь:** открывать у первого непрочитанного, догружая вверх, с
    фолбэком на самое старое, если история кончилась. (Monogram, Pingogram)
13. **Prefetch по тапу в списке чатов** с бюджетом ~150 мс и присоединением
    открытия к той же загрузке. (Pingogram)
14. **reverseLayout** — стратегическое упрощение низа. (Monogram, Mategram)
15. **Compose:** `contentType`, `LazyLayoutCacheWindow`, стабильные ключи,
    `snapshotFlow`/`derivedStateOf` вместо чтения layout в композиции, scroll gate
    для автоплея. (все)
16. **TDLib-гигиена:** `openChat`/`closeChat`, батчинг `viewMessages` (300 мс,
    `forceRead = false`), приоритеты файлов. (Pingogram)
17. **Наблюдаемость и тесты:** спаны на каждую страницу (Monogram `PerfLog`),
    device-тест сценария с проверкой непрерывности id, бенчмарк скролла, документ с
    бюджетами (Pingogram `PERFORMANCE.md`).

---

## 7. Где мы проигрываем (gap analysis)

| Аспект | У нас | У них | Вывод |
| --- | --- | --- | --- |
| Отбрасывание устаревших страниц | флаги `isJumping`, мьютекс | generation + request id на направление | переделать на generation |
| Параллельность направлений | один `pageMutex` на всё | два независимых канала | развести |
| Конец «новее» | короткая страница = конец | только пустая страница / курсор | исправить (реальный баг-класс) |
| Конец «старше» | `firstId > 1` + пустая страница | курсор + подтверждённые границы | усилить |
| Первая отрисовка | сеть всегда (`onlyLocal = false`) | локальный проход первым | самый дешёвый выигрыш по латентности |
| Заполнение экрана | бюджет 5 страниц «новее» при скролле | автодобор до экрана (20 / <15) | переделать на «пока не покрыт вьюпорт» |
| Кэш | 50 последних, без покрытия | дыры + `covered` + 100/300 | расширить, хранить покрытие |
| Окно | растёт без предела | 300 (Pingogram) / 40 строк (Monogram) | ограничить |
| Prefetch при открытии | нет | `prefetchOpening` 150 мс + join | добавить |
| Compose-обвязка | `key` есть, `contentType`/cacheWindow нет | есть у всех | добавить |
| Скролл-гейт медиа | нет | `MediaScrollGate` | добавить |
| Навигация TDLib | нет `openChat`/`closeChat`, `forceRead = true` | есть + батчинг | выправить |
| Тесты пагинации | `MessageHistoryControllerTest` | device-тесты сценариев + бенчмарк | расширить |

Что у нас **уже лучше** и ломать нельзя:

- непрерывность проверяется **пересечением страниц** (`pageIsDetached`,
  `mergeLists`), а не эвристикой по медианному зазору id, как
  `typicalOlderIdSlack` у Monogram;
- `deletedIds` (страница в полёте не воскрешает удалённое) и `aliases`
  (временный id → финальный) — у Monogram это есть, у Mategram/pixelGram нет;
- скелетон на `jumpToFirstMessage` вместо молчаливого no-op;
- позиция скролла хранится по id, а не по индексу;
- `migrateCachedMessage` и версия payload — у Monogram своя схема, у остальных
  кэш сообщений вообще не версионируется.

---

## 8. Второй проход: данные, кэш, медиа, Compose

### 8.1 Практики, которые стоит перенять (не про пагинацию)

1. **Интент в дельте состояния.** Monogram: `Msg.Messages(value, fromCache,
   replace, liveEdge, searchHit)` — UI знает, *почему* список изменился, и не
   автоскроллит на переходе кэш→сеть (`shouldFollowIncomingNewest(...,
   cacheToNetwork)`). У нас снапшот = список + флаги, «откуда пришло» не видно.
2. **Кэш разбора текста.** `DialogRenderCache` (Monogram): LRU 48 на
   `(text, entities, parseMarkdown)` → разобранные блоки, отдельно подсветка кода
   и формулы. В комментарии прямо: «native parsing is synchronous on the main
   thread, so re-parsing on every scroll back is the visible cost».
3. **Инлайн-время вместо наложения.** `TextWithTimestampLayout`: время садится в
   последнюю строку, если влезает (`FooterPlacementMode.Inline`), иначе уходит
   под контент (`Stacked`); RTL учтён. Вся математика — чистая
   `calculateFooterPlacement`. Прямо связано с нашей недавней правкой футера.
4. **Снимок списка чатов.** `ChatListSnapshot`: `ids` + `mutableStateMapOf<Long,
   Chat>`, строка обновляется только при `rows[id] != chat` — перекомпоновывается
   одна строка, а не весь список.
5. **Тёплая память чатов.** `RecentHistoryMemory`: LRU 8 чатов × 30 сообщений,
   `thumbKeys()` для прогрева картинок, `warmedMessages()` для аватаров. Дешевле
   полноценного prefetch-пайплайна, эффект тот же: повторное открытие мгновенное.
6. **Медиа: приоритеты и защита.** `DialogMediaPreloader` (Monogram): план по
   видимым сообщениям с учётом направления скролла, `protectCacheKeys(scope,
   keys)` (кэш не выкинет то, что на экране), `cancelChat(belowPriority =
   VISIBLE)` при уходе; сам план — чистая функция `DialogMediaPreload.plan()`.
7. **Кэш окна как объект.** Pingogram `HistoryCache`: `changesWhileLoading`
   (изменения, пришедшие во время страницы, применяются повторно после merge),
   `replied` (кэш цитат), `MAX_WINDOWS = 3` LRU + `trimmed()`, обновления чатов
   без окна игнорируются целиком.
8. **Контракт «загрузка = Unit».** `loadOlder/loadNewer/loadAround/loadNewest:
   Outcome<Unit>`, а «есть ли ещё» живёт только в `ChatHistory.reachedStart/End`;
   `holdsHistory()` отвечает, можно ли открыть чат без ожидания. У нас
   `Result<Boolean>` **и** `hasMoreOlder/hasMoreNewer` — два источника правды.
9. **Тримминг по сигналу системы.** `trimMemory()` из
   `ComponentCallbacks2.onTrimMemory` — у нас такого хука нет.
10. **Тесты списка чатов.** `ChatsLazyListPagingTest` формулирует требования
    готовыми фразами: «idle initial render auto requested 0 pages», «each
    remaining page must load exactly once», «reopening an exhausted list auto
    requested a page: 0», «same eight rows only request more in the taller
    viewport».
11. **Инструментовка пересборок.** `RecompositionProbe`/`perfSpan` (Monogram):
    считают, сколько раз пересчитывается `remember`-блок, а не только время
    кадра.

### 8.2 Что нашлось уже у нас (по коду)

1. **`TelegramSession.histories` не вытесняется.** `Map<String,
   MessageHistoryController>` чистится только при удалении чата или выходе из
   него (`TelegramSessionDialogs.kt:57,136`); после простого закрытия экрана окно
   живёт вечно (`TelegramSession.kt:151`). Каждый когда-либо открытый чат навсегда
   несёт свой список сообщений.
2. **Каждый user-update проходит по всем окнам.** `refreshMessageSenders()` и
   `refreshReactionAvatars()` (`TelegramSessionUpdates.kt:254,314,346`) вызывают
   `mutate` по всем сообщениям **всех** окон. При 100 окнах по 400 сообщений это
   40 000 `copy` на одно событие, и это умножается на число живых окон (п.1).
3. **Кэш пишется раз в 2 с по всем изменившимся окнам** (`TelegramSession.kt:362`)
   — JSON-сериализация 50 сообщений на диалог; пишется только `messages` (head),
   хвост `newerMessages` не кэшируется.
4. **`CustomEmojiText` собирает `AnnotatedString` в теле композиции**
   (`CustomEmojiText.kt:122`), без `remember` — работа на каждый рекомпоз строки,
   то есть практически на кадр скролла.
5. **`enforceMediaLimit` не защищает видимое.** Вытеснение идёт по возрасту
   (`CacheStore.kt:279`), аналога `protectCacheKeys` для открытого окна нет:
   картинка с экрана может быть вытеснена и загружена заново.
6. **TDLib не знает приоритетного чата**: `openChat`/`closeChat` не вызываются,
   `viewMessages` идёт с `forceRead = true` (`TelegramSessionMessages.kt:907`).
7. **`MessagePage` не несёт ни признака локальности, ни границ** — `onlyLocal`
   нельзя включить, не доработав модель страницы.

### 8.3 Пересмотр решений первого прохода

- **Дыры в кэше (Monogram) нам не нужны.** Наш инвариант «окно = один
  непрерывный блок» проще и безопаснее; Pingogram живёт вообще без дыр, только с
  `reachedStart/reachedEnd`. Дыры Monogram нужны потому, что он рисует историю из
  кэша несколькими диапазонами и не ходит в сеть. Нам достаточно блока +
  подтверждённых границ — вопрос «новая таблица дыр» снимается.
- **`reverseLayout` не делаем.** Pin-механика уже отлажена; выигрыш только в
  упрощении, а цена — переписать якоря, unread-разделитель и date pills.
  Monogram и Mategram на нём потому, что начинали так.
- **Prefetch по тапу — не приоритет.** Дешёвый эквивалент: LRU живых окон (3–5) +
  `onlyLocal`. После них prefetch даёт уже единицы миллисекунд.
- **Абсолютный кап окна — только после ограничения числа окон.** 300 сообщений в
  одном чате не помогут, если открыто 200 окон. Сначала LRU контроллеров, потом
  кап head (300–400) и отдельный кап tail (30).
- **Порядок P0 меняется:** память (LRU окон, точечные апдейты вместо полного
  `mutate`) и `onlyLocal` — такие же P0, как честный конец истории.

---

## 9. План улучшений

Порядок пересмотрен после второго прохода: **сначала память и честные флаги**,
потом латентность, потом Compose, потом полировка. Фазы независимы: каждую можно
остановить, ничего не сломав.

### Фаза 0. Зафиксировать инварианты тестами (без изменения поведения)

Цель: чтобы фазы 1–3 не «улучшали» вслепую.

1. Вынести правила вьюпорта в чистые функции (по образцу
   `DialogNavigation.kt`): `shouldPageOlder(lastVisible, size, hasOlder, loading)`,
   `shouldPageNewer(firstVisible, hasNewer, loading)`,
   `shouldFollowIncomingNewest(followBottom, scrolling, newestArrived, olderPageGrew)`,
   `isHistoryLiveEdge(firstVisible, canScrollBackward)`. Сейчас это условия внутри
   `LaunchedEffect`/`SideEffect`.
2. Юнит-тесты на них (`shared/test/features/dialog/…`).
3. Compose-тест сценария по образцу `HistoryLoadingDeviceTest`:
   открытие без кэша → все строки видны → incoming → older → incoming →
   **`ids` непрерывны и без дублей** → jump в обе стороны → incoming в середине
   (не должен попасть в чужую половину окна).

**Готово, когда:** правила покрыты тестами, сценарий зелёный на текущем коде.

### Фаза 1. Корректность и память (P0)

1. **`windowId` в `MessageHistory`.** Растёт в `loadLatest` (replace),
   `loadAround`, `jumpToBeginning`, `loadGap`-замене. UI сравнивает его со своим
   последним и игнорирует снапшоты из прошлого окна.
2. **Развести направления.** Вместо одного `pageMutex` — `olderMutex` и
   `newerMutex` (+ `latest` идёт через оба, но не блокирует второй канал);
   `olderRequestId`/`newerRequestId`, проверка владения после каждого `suspend`.
3. **Честный конец «новее».** `hasMoreNewer` снимается только когда серверная
   страница пуста или когда в ней уже есть `newestMessageId` чата (аналог
   `reaches(lastMessageId)` у Pingogram). Короткую страницу считать концом
   перестать. Плюс тест: страница из 10 сообщений при лимите 50 не закрывает
   `hasMoreNewer`.
4. **Честный конец «старше».** Завести `confirmedStart`/`confirmedEnd` (по
   образцу `HistorySlice`) и не выводить «больше нет» из `firstId > 1` без
   серверного подтверждения.
5. **Автодобор до вьюпорта.** Заменить `MaxNewerPagesAtBottom = 5` на «крутить
   страницы, пока строк меньше, чем нужно для покрытия вьюпорта (минимум N
   сообщений / пока не появится скролл)», с жёстким пределом и без повторов
   (как `filled()` / `< 15`).
6. **Ограничить число живых окон.** LRU 3–5 на `histories` (открытый чат всегда
   остаётся), счётчик наблюдателей `observe`/`release` как у Pingogram либо
   просто «последние N». Плюс хук `trimMemory()` на Android. Сейчас каждое
   когда-либо открытое окно живёт до удаления чата.
7. **Точечные апдейты вместо полного `mutate`.** `refreshMessageSenders` и
   `refreshReactionAvatars` не должны перебирать все окна и все сообщения на
   каждый user-update: адресно по `senderId`/`reactorIds` либо лениво при
   отрисовке.
8. **Ограничить размер окна.** Head ≤ 300–400 сообщений (дальний край
   выбрасывается и догружается при возврате), tail ≤ 30. Делать после п.6.

**Готово, когда:** тест из фазы 0 проходит, плюс новые тесты на п.3/4; ручная
проверка: открытие чата, скролл вверх/вниз до конца в обе стороны, jump в чат с
3000 сообщений; открыть 10 чатов подряд и убедиться, что память не растёт
линейно.

### Фаза 2. Латентность открытия (P0 для TDLib)

1. **`onlyLocal = true` первым проходом** в `TelegramSession.fetchChatHistory`:
   локальная страница → рендер → сеть. Нужен флаг в `MessagePage`
   (`isLocal`), чтобы `loadLatest` не считал локальную страницу доказательством
   конца.
2. **`prefetchOpening(dialogId)`** при тапе в списке чатов: один запланированный
   `Deferred` на диалог в application scope, `withTimeoutOrNull(150.ms)` на
   ожидание при открытии, открытие **присоединяется** к нему. Отменяется, когда
   список ушёл с экрана. Никакого `viewMessages` из prefetch.
3. **Кэш сообщений:** поднять `MaxCachedMessages` (100–150) и хранить
   `confirmedStart/End` + покрытие окна; иначе кэш навсегда остаётся «превью» и
   каждое открытие ждёт сети. Миграцию схемы — по правилам репозитория
   (`CacheDatabaseVersion` + тест vN→vN+1).
4. **TDLib-гигиена:** `openChat` при входе / `closeChat` при выходе;
   `viewMessages` батчить (не чаще ~300 мс) и с `forceRead = false`.
5. **Кэш по dirty-флагу, а не по таймеру.** Писать окно, когда оно изменилось и
   перестало меняться (debounce ~500 мс), вместо сравнения identity раз в 2 с по
   всем окнам; писать и `newerMessages`.
6. **Защита видимых медиа от вытеснения.** `enforceMediaLimit` получает набор
   ключей, которые нельзя выкидывать (открытое окно + видимые строки) — аналог
   `protectCacheKeys`.

**Готово, когда:** открытие тёплого чата не показывает скелетон; холодный —
меньше 250 мс до первой строки на десктопе.

### Фаза 3. Compose и ощущение скролла (P1)

1. `contentType` в `items(...)` (медиа-тип или `"text"`) и
   `LazyLayoutCacheWindow(ahead = 0.5f, behind = 1f)` в `rememberLazyListState`.
2. Scroll gate: не запускать автоплей стикеров/видео/гифок, пока
   `isScrollInProgress`.
3. Пороги пейджинга — из фазы 0, применённые в `DialogMessageArea` (10 элементов
   до края; не пейджить у live edge).
4. **`reverseLayout`: решено не делать** (см. §8.3). Pin-механика уже работает;
   выигрыш только в упрощении, цена — переписать якоря, unread-разделитель и
   date pills.
5. **`remember` для `AnnotatedString`** в `CustomEmojiText` (ключи: text, spans,
   formatting, linkColor, mentionAvatars), клики — через `rememberUpdatedState`,
   чтобы новые лямбды не сбрасывали кэш. Самый дешёвый выигрыш в скролле после
   `contentType`.
6. **LRU разбора текста** (подсветка кода, формулы, rich-блоки): глобальный
   аналог `DialogRenderCache` на 48–64 записи, если п.5 не хватает.
7. По желанию, отдельным PR: **`ChatListSnapshot`-подход** к агрегированному
   списку чатов (`ids` + `mutableStateMapOf`), чтобы обновление одного чата не
   перекомпоновывало весь список.

### Фаза 4. Наблюдаемость и защита от регрессий (P2)

1. Спаны (по образцу `PerfLog`): `openChat → first row`, время каждой страницы,
   число страниц на открытие, время jump.
2. Бенчмарк/замер скролла (desktop: Compose Hot Reload + `get_logs`; Android:
   `benchmark`-модуль или ручной лог), baseline до фазы 3 и после.
3. Дописать в `seamless-history-gap-spec.md` новые инварианты (окно, конец
   истории, prefetch), чтобы спека не разошлась с кодом.
4. Продуктовое: unread-якорь при открытии (`last_read_inbox_message_id`,
   `offset = -30`) — сейчас мы всегда открываем низ; это заметная разница с
   Telegram.
5. **Время в последней строке.** `TextWithTimestampLayout`-подход: инлайн, если
   влезает, иначе «стопкой»; `calculateFooterPlacement` вынести в чистую функцию
   с тестами (RTL-ветка обязательно).
6. **Тесты списка чатов** по рецепту `ChatsLazyListPagingTest`: простой на
   открытом списке не грузит страницу, исчерпанный список не грузит ничего,
   каждая страница грузится ровно один раз, высокий вьюпорт просит больше.
7. **`RecompositionProbe`/`perfSpan`** в диагностике: число пересборок
   `DialogMessageArea`/`MessageBubble` на кадр скролла.

---

## 10. Что решить до старта

После второго прохода четыре вопроса из первого закрыты решениями:

- **Покрытие кэша:** без таблицы дыр — окно остаётся непрерывным блоком,
  в записи диалога хранятся `confirmedStart/End` и границы блока. Миграция
  `CacheDatabaseVersion` + тест vN→vN+1 всё равно нужна (добавляются поля).
- **Предел окна:** 300–400 на head, 30 на tail, но **только после** LRU живых
  окон; иначе кап одного чата ничего не даёт.
- **`reverseLayout`:** нет.
- **Prefetch на десктопе:** не нужен; на Android — после `onlyLocal` и LRU окон,
  как полировка.

Остаются открытыми:

- Кто владеет LRU окон: `TelegramSession` (проще) или счётчик наблюдателей в
  контроллере (точнее при быстрых переходах между двумя чатами).
- Начинать ли с `onlyLocal` или с честных флагов конца: обе правки трогают
  `MessagePage`, разумно сделать их одним PR.

---

## 11. Третий проход: ошибки, тесты, замеры, папки

### 11.1 Ошибки как таксономия, а не строка

Monogram `TelegramError` разбирает ответ в структуру: `httpCode`, `type`, `kind`
(Flood, Auth, Session, Network, FileReference, Peer, Media, Privacy, SeeOther,
NotFound, FreshAuthorization, NotAcceptable, Internal, Generic), `argument`,
`retryAfterSeconds`, `migrateDcId`, `premiumFlood`, `recognized`, и `logLine()`
для логов. Три правила оттуда стоит забрать:

- `canAutoRetry = kind == Flood && retryAfterSeconds in 1..5` — короткий flood
  повторяется сам, длинный показывается человеку, а не крутит backoff вслепую.
- `requiresReauth` **исключает** `AUTH_KEY_UNSYNCHRONIZED` и `AUTH_KEY_PERM_EMPTY`:
  это восстановимые состояния, а не «сессия умерла».
- `SeeOther` с `migrateDcId` — миграция DC как отдельный сценарий, а не ошибка.

У нас `SessionException(code, message, retryable)`, `SessionErrorCode.FloodWait`
есть, но серверное время ожидания теряется (`"flood" in lower` → просто код), а
признака «нужен ре-логин» нет вовсе: `Unauthorized` и `AUTH_KEY_UNSYNCHRONIZED`
неразличимы.

### 11.2 Тестовая дисциплина

Pingogram `docs/TESTING.md` — коротко и жёстко:

- «A ViewModel without a test does not merge»; тест покрывает начальное состояние,
  каждое событие, каждый путь ошибки (`FloodWait`, `Network`, `Unauthorized`) и
  восстановление после смерти процесса через `SavedStateHandle`.
- `FakeTdlibClient` и фикстуры-билдеры вместо мока TDLib; `StandardTestDispatcher`,
  без `Thread.sleep`.
- Скриншот-голдены коммитятся и записываются **на Linux как в CI** (другая
  платформа растеризует текст иначе); кадр не должен быть «плавающим» (тестовые
  часы или застывший кадр).
- Доступность в каждом экране (`assertAccessible()`, 48 dp) плюс тест контраста тем.
- Свои detekt-правила: `PingogramHardcodedToken` (в feature-коде нельзя литеральные
  цвета и `dp`, только токены темы) и `PingogramMotionDefault` (нельзя оставлять
  анимации без спек). Идея не про Gradle, а про правило ревью: у нас в AGENTS.md
  уже написано «`MaterialTheme.colorScheme`», но ничем не проверяется.

### 11.3 Замеры, которые не врут

ADR 0042: `latePercent` из FrameTimeline считает и Buffer Stuffing (очередь
переполнена, но кадры не теряются) — на 120 Гц это ~55% «опоздавших» кадров при
визуально плавной прокрутке. Бюджет заменили на **stutter**: доля кадров,
опоздавших больше чем на 16 мс, ≤ 0,5%. ADR 0047: бюджеты привязаны к конкретному
тесту (`…BaselineProfile` и `…CompilationNone` отдельно), а тест без ключа бюджета
вызывает предупреждение — переименованный бенчмарк не может молча остаться без
лимита.

Для нас: в фазе 4 мерить stutter и P90 CPU, а не «jank %», иначе будем
оптимизировать артефакт пайплайна, а не работу приложения.

### 11.4 Папки и список чатов

- `FolderScroll` (чистые функции + `FolderScrollTest`): повторный тап по активной
  папке прокручивает список в начало и сбрасывает сохранённую позицию;
  переключение сохраняет позицию ушедшей папки; `clampFolderScroll` защищает от
  протухшего индекса, когда фильтр сузился. В `features/home` у нас нет ни
  сохранения позиции по папкам, ни «тап по активной вкладке → наверх».
- `ChatsFolderPagingDeviceTest` проверяет то, что обычно ломается: вторая страница
  архива приходит по своей папке, терминальная страница каталога не «прячет»
  участника папки, бейдж папки считается отдельно для unmuted/muted, у активации
  папки есть `cachedMembers` и `remainingPages`.

### 11.5 Что из третьего прохода стоит взять

| Идея | Приоритет | Куда |
| --- | --- | --- |
| `retryAfterSeconds` + `requiresReauth` в `SessionException`, авто-ретрай только короткого flood | P0 | `provider`, `OutboxManager` |
| Stutter-бюджет вместо `latePercent` | P1 | фаза 4 |
| Позиция скролла по папкам + тап по активной вкладке → наверх | P1 | `features/home` |
| Скриншот-голдены ключевых состояний диалога | P2 | тесты |
| Правило ревью «никаких литеральных цветов и размеров в UI» | P2 | AGENTS.md / ревью |

---

## 12. Источники

- Monogram: `feature/dialog/src/main/java/org/monogram/feature/dialog/store/DialogHistory.kt`,
  `.../ui/DialogHistoryPane.kt`, `.../DialogNavigation.kt`,
  `core/database/src/main/java/org/monogram/core/database/{HistorySlice,HistoryHoleRanges}.kt`,
  `feature/dialog/src/androidTest/java/org/monogram/feature/dialog/HistoryLoadingDeviceTest.kt`.
- Pingogram: `core/data/src/main/kotlin/dev/kyralabs/pingogram/core/data/repository/{HistoryLoads,HistoryCache}.kt`,
  `core/domain/.../model/ChatHistory.kt`, `core/domain/.../usecase/PrefetchChatHistory.kt`,
  `core/ui/.../component/ScrollingListState.kt`, `docs/PERFORMANCE.md` §3.
- Mategram: `mategram/data/src/main/java/com/xxcactussell/data/utils/ChatHistoryProcessor.kt`,
  `mategram/presentation/.../messages/{viewmodel/MessagesViewModel.kt,screen/MessagesContent.kt}`.
- Monogram, второй проход: `feature/dialog/.../store/Msg.kt`, `ui/DialogRenderCache.kt`,
  `ui/TextWithTimestampLayout.kt`, `DialogMediaPreloader.kt`,
  `core/database/.../RecentHistoryMemory.kt`, `entity/MessageHoleEntity.kt`,
  `core/ui/.../perf/RecompositionProbe.kt`,
  `feature/chats/ui/ChatListSnapshot.kt`, `feature/chats/androidTest/.../ChatsLazyListPagingTest.kt`.
- Pingogram, второй проход: `core/domain/.../repository/MessageRepository.kt`,
  `core/data/.../HistoryEdits.kt`, `HistoryPolls.kt`,
  `core/ui/.../image/TdlibFileFetcher.kt`, `feature/chat/ui/ChatAutoDownloads.kt`,
  `benchmark/.../ScrollBenchmarks.kt`, `docs/adr/0042`, `docs/adr/0047`, `docs/adr/0048`.
- Monogram, третий проход: `core/common/.../telegram/TelegramError.kt`, `core/common/Outcome.kt`,
  `feature/dialog/ui/MessageBubbleChrome.kt`, `ui/AlbumMosaic.kt`,
  `feature/chats/FolderScroll.kt`, `feature/chats/androidTest/.../ChatsFolderPagingDeviceTest.kt`.
- Pingogram, третий проход: `docs/TESTING.md`, `docs/adr/0042-stutter-instead-of-late-frames.md`,
  `docs/adr/0047-budgets-by-compilation-mode.md`, `docs/adr/0048-animated-content-plays-in-the-chat.md`.
- pixelGram: `app/src/main/java/com/pixelgram/android/feature/chat/{ChatController.kt,ChatScreen.kt}`.
