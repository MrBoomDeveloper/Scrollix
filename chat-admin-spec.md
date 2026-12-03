# Спека: полноценное управление группами и каналами (админ-центр)

## 1. Кратко

Доделать управление группами и каналами до уровня Telegram: отдельный экран
управления с точкой входа в профиле чата (карандаш, виден только при наличии
прав), корректное удаление/выход по роли, публичные каналы с @username,
участники и матрица прав администраторов, инвайт-ссылки, заявки на вступление,
slow mode, авто-удаление, фото, журнал действий и передача владения.

## 2. Текущее состояние (по коду)

### Провайдер

- Контракт: `provider/src/data/provider/AccountSession.kt:1039–1141` —
  `supportsChatManagement`, `createGroup`, `createChannel`, `loadChatMembers`,
  `addChatMembers`, `removeChatMember`, `setChatTitle`, `setChatDescription`,
  `loadChatDescription`, `loadChatInviteLink`.
- Реализация: `telegram/src/data/api/TelegramSessionChatManagement.kt` (326 строк):
  - создание: `createNewSupergroupChat` (пустая группа/канал) или
    `createNewBasicGroupChat` (с участниками);
  - участники: `getSupergroupMembers(SupergroupMembersFilterRecent, limit = 100)`
    или `getBasicGroupFullInfo`, без пагинации и ролей;
  - удаление участника: `setChatMemberStatus(ChatMemberStatusBanned)`;
  - инвайт: каждый раз создаёт **новую** ссылку через `createChatInviteLink`
    (у basic group берёт готовую из `BasicGroupFullInfo.inviteLink`);
  - `isPublic` в `createChannel` не используется.
- Диалог: `provider/src/data/model/Dialog.kt` — есть `memberCount`,
  `canSendMessages`, `canPinMessages`, `canDeleteMessages`; **нет** роли,
  прав администратора, публичности, username, slow mode и авто-удаления.
- Модель участника: `ChatMemberInfo` (`provider/src/data/model/Account.kt:38`) —
  только `userId`, `name`, `username`, `avatar`, `emojiStatusId`; ролей нет.

### UI

- `shared/src/features/chat/CreateChatScreen.kt` — группа/канал, название,
  описание канала; без username, фото и добавления участников на шаге создания.
- `shared/src/features/chat/ChatManageScreen.kt` — один длинный список: заголовок,
  поля Title/Description, Save, Get/Refresh invite link, добавление по @username,
  список участников с Remove, «Leave chat» (через `deleteDialog`). Нет разделов,
  ролей, публичности, slow mode, заявок, журнала, владения.
- Маршруты: `Route.CreateChat(accountId)`, `Route.ChatManage(accountId,
  providerDialogId)` (`shared/src/ui/navigation/NavRoutes.kt:61–67`).
- Вход: главное меню → «New group or channel» (`HomeScreen`/`App.kt`), меню чата →
  «Manage group» (`DialogScreen.kt`).
- Профиль чата: `shared/src/features/profile/ProfileScreen.kt:84` — открывается по
  `Route.Profile(accountId, providerDialogId, userId)`; для групп/каналов уже
  показывает участников (`memberCount`), описание, общие группы.

## 3. Цели

1. Один экран управления с логичными разделами вместо «полотна» полей.
2. Точка входа — карандаш в профиле группы/канала, видна только тем, у кого есть
   права на управление.
3. Корректные действия по роли: владелец — «удалить для всех», участник —
   «покинуть», подписчик канала — «отписаться».
4. Полный набор админ-функций уровня Telegram: публичность, права, участники,
   инвайты, заявки, slow mode, авто-удаление, фото, журнал, передача владения.

## 4. Требования

### R1. Точка входа: карандаш в профиле
- В `ProfileScreen` для `DialogKind.Group` / `DialogKind.Channel` (и forum-групп)
  в шапке профиля показывается кнопка-карандаш.
- Кнопка видна только если у аккаунта есть право управлять чатом: владелец,
  администратор с `canManageChat`, либо создатель basic group.
- Нажатие открывает `Route.ChatManage(accountId, providerDialogId)`.
- Нажатие на заголовок чата в диалоге ведёт в этот же профиль (уже так).
- Старый пункт «Manage group» в меню чата можно оставить как альтернативный путь
  или убрать — решение: оставить, но показывать тем же условием прав.

### R2. Структура экрана управления
Экран — прокручиваемый список разделов (как в Telegram), не набор текстовых полей:

1. **Заголовок**: аватар, название, тип («Group»/«Channel», public/private),
   количество участников/подписчиков, кнопка «Open chat».
2. **Info**: название, описание (с счётчиком символов), публичность и @username
   (для каналов и публичных групп).
3. **Photo**: текущее фото, «Upload photo», «Remove photo».
4. **Permissions** (только владелец/админ с правами): матрица прав администраторов
   и (для групп) права обычных участников по умолчанию.
5. **Members**: список с ролями (Owner/Admin/Member/Restricted/Banned),
   повышение/понижение, бан/разбан, поиск, пагинация.
6. **Invite links**: основная ссылка + дополнительные, создание/редактирование/
   отзыв, лимит участников, срок действия, «заявки на вступление».
7. **Join requests**: список заявок с Approve/Decline и бейджем количества.
8. **Chat settings**: slow mode, авто-удаление истории, «новые участники видят
   историю», «подписывать посты именем канала», привязанная группа обсуждения.
9. **Recent actions**: журнал действий администраторов.
10. **Ownership**: передача владения (только владелец).
11. **Danger zone**: «Leave» / «Delete for everyone» / «Unsubscribe» по роли.

Разделы, недоступные по правам, скрываются или показываются read-only.

### R3. Удаление / выход по роли
- **Владелец группы/канала**: диалог «Delete chat for everyone?» с явным
  предупреждением, что чат исчезнет у всех участников. Действие —
  удаление чата для всех (TDLib `deleteChat`/`leaveChat` для владельца).
  Если владелец не передал владение — предупредить, что восстановить нельзя.
- **Администратор/участник группы**: «Leave chat» — просто выход.
- **Подписчик канала**: «Unsubscribe» — отписка, чат исчезает из списка.
- **Обычный участник канала без права писать**: тот же «Leave».
- Тексты подтверждений и кнопки разные; нельзя показывать «Leave» владельцу,
  если действие удаляет чат у всех.
- После успеха — закрыть экран управления и убрать чат из списка;
  ошибки (нет прав, владелец обязан передать чат) показывать текстом.

### R4. Публичность и @username
- Для канала и публичной группы: тумблер «Public» + поле `@username`.
- Публичный: проверка занятости (`checkChatUsername`), после сохранения
  `setSupergroupUsername`; показывать `t.me/username` и кнопку «Copy».
- Переключение в private: username освобождается, остаются инвайт-ссылки.
- Валидация: 5–32 символа, латиница/цифры/подчёркивания, не начинается с цифры.
- Basic group нельзя сделать публичной — тумблер скрыт.

### R5. Участники, роли и матрица прав
- Роль участника: Owner, Administrator, Member, Restricted, Banned.
- Список участников: аватар, имя, @username, бейдж роли; владелец сверху,
  затем админы, затем остальные.
- Пагинация: `getSupergroupMembers` с `offset` (по 100), фильтры
  `Administrators`, `Banned`, `Recent`; поиск по имени/@username на клиенте
  в загруженной странице + серверный поиск, если доступен.
- Действия: «Promote» (выбор прав), «Demote», «Restrict» (запрет писать),
  «Ban», «Unban», «Remove».
- Матрица прав администратора (TDLib `ChatAdministratorRights`):
  manage chat, delete messages, ban users, invite users, pin messages,
  manage video chats, manage topics, post stories, edit stories, anonymous,
  promote members, manage direct messages.
- Для групп — права по умолчанию (`ChatPermissions`): отправка текста/медиа,
  стикеров/GIF, опросов, ссылок, инвайтов, закрепление, изменение профиля.
- Нельзя повышать/банить владельца; нельзя банить себя; действия без прав
  скрыты/disabled с пояснением.

### R6. Инвайт-ссылки
- Список ссылок: основная (primary) + дополнительные.
- Для каждой: URL, название, создатель, дата создания, срок действия,
  лимит участников, использовано/лимит, «заявки» вкл/выкл, статус (активна/
  истекла/отозвана).
- Действия: Create link (с параметрами), Edit, Revoke, Copy, Share.
- Нельзя отозвать основную ссылку (только пересоздать), дополнительные — можно.
- Для basic group доступна одна ссылка (из `BasicGroupFullInfo`) — UI показывает
  её без создания дополнительных.

### R7. Заявки на вступление
- Раздел «Join requests» с количеством; список: аватар, имя, @username, дата,
  ссылка, по которой пришла заявка.
- Approve / Decline, «Approve all»/«Decline all» (если поддерживается).
- Бейдж с числом заявок в списке разделов и в профиле.
- TDLib: `getChatJoinRequests`, `processChatJoinRequest`,
  `processChatJoinRequests`.

### R8. Slow mode, авто-удаление и прочие настройки
- Slow mode: пресеты 0/10/30/60/300/900/3600 секунд, `setChatSlowModeDelay`.
- Авто-удаление: 0/1 день/1 неделя/1 месяц, `setChatMessageAutoDeleteTime`.
- «Новые участники видят историю»: `toggleSupergroupIsAllHistoryAvailable`.
- «Подписывать посты именем канала»: `toggleSupergroupSignMessages`.
- «Группа обсуждения»: показать/привязать/отвязать (`setChatDiscussionGroup`).
- Все переключатели доступны только при соответствующих правах; сохранять
  сразу по изменению с оптимистичным UI и откатом при ошибке.

### R9. Фото чата
- Показ текущего фото из `Dialog.avatar`.
- «Upload photo»: выбор файла через существующий `rememberFilePicker`, кроп
  (квадрат, как в профиле), загрузка `setChatPhoto`
  (`InputFile`/`InputChatPhotoStatic`), затем обновление диалога.
- «Remove photo»: `deleteChatPhoto` с подтверждением.
- Ограничения: размер, форматы (jpg/png), ошибки загрузки показывать в строке.

### R10. Журнал действий
- Раздел «Recent actions»: лента `getChatEventLog` (последние N событий,
  пагинация), фильтр по типу (участники, настройки, сообщения).
- Строка: кто, что сделал, когда, краткое описание; аватар админа.
- Доступен админам с правом управлять чатом; владельцу — всегда.

### R11. Передача владения
- Раздел «Transfer ownership» только для владельца.
- Выбор участника (из админов/участников) + подтверждение с вводом пароля
  двухфакторной аутентификации, если он включён (`transferChatOwnership`).
- После передачи текущий аккаунт становится администратором; UI обновляет
  доступные разделы.

### R12. Права и видимость
- `Dialog` расширяется: `role`, `isPublic`, `username`, `slowModeSeconds`,
  `messageAutoDeleteTime`, `canManageChat`, `hasJoinRequests`, `isForum`.
- Все действия проверяют права локально (кнопка disabled/скрыта) и обрабатывают
  серверный отказ (`SessionException`), показывая понятный текст.

## 5. Модель данных (новое)

```kotlin
enum class ChatRole { Owner, Administrator, Member, Restricted, Banned }

data class ChatMemberInfo(
    val userId: Long,
    val name: String,
    val username: String? = null,
    val avatar: Avatar? = null,
    val emojiStatusId: Long? = null,
    val role: ChatRole = ChatRole.Member,
    val customTitle: String? = null,
    val isAnonymous: Boolean = false,
    val permissions: ChatAdminPermissions? = null
)

data class ChatAdminPermissions(
    val canManageChat: Boolean = false,
    val canDeleteMessages: Boolean = false,
    val canRestrictMembers: Boolean = false,
    val canInviteUsers: Boolean = false,
    val canPinMessages: Boolean = false,
    val canPromoteMembers: Boolean = false,
    val canManageVideoChats: Boolean = false,
    val canManageTopics: Boolean = false,
    val isAnonymous: Boolean = false,
    val canPostStories: Boolean = false,
    val canEditStories: Boolean = false,
    val canManageDirectMessages: Boolean = false
)

data class ChatDefaultPermissions(
    val canSendMessages: Boolean = true,
    val canSendMedia: Boolean = true,
    val canSendPolls: Boolean = true,
    val canAddWebPreviews: Boolean = true,
    val canInviteUsers: Boolean = true,
    val canPinMessages: Boolean = true,
    val canChangeInfo: Boolean = true
)

data class ChatInviteLinkInfo(
    val url: String,
    val name: String = "",
    val creatorUserId: Long? = null,
    val createdAt: Long = 0,
    val expireDate: Long = 0,
    val memberLimit: Int = 0,
    val memberCount: Int = 0,
    val pendingJoinRequestCount: Int = 0,
    val isPrimary: Boolean = false,
    val isRevoked: Boolean = false,
    val requiresApproval: Boolean = false
)

data class ChatJoinRequestInfo(
    val userId: Long,
    val name: String,
    val username: String? = null,
    val avatar: Avatar? = null,
    val date: Long = 0,
    val inviteLink: String? = null
)

data class ChatEventInfo(
    val id: Long,
    val date: Long,
    val actorName: String,
    val actorAvatar: Avatar? = null,
    val action: String,
    val description: String? = null
)

data class ChatAdminSettings(
    val isPublic: Boolean = false,
    val username: String? = null,
    val slowModeSeconds: Int = 0,
    val messageAutoDeleteTime: Int = 0,
    val allHistoryAvailable: Boolean = true,
    val signMessages: Boolean = false,
    val discussionChatId: String? = null,
    val defaultPermissions: ChatDefaultPermissions = ChatDefaultPermissions(),
    val joinRequestsEnabled: Boolean = false
)

data class ChatManageInfo(
    val chatId: String,
    val title: String,
    val description: String,
    val kind: DialogKind,
    val role: ChatRole,
    val memberCount: Int? = null,
    val permissions: ChatAdminPermissions = ChatAdminPermissions(),
    val settings: ChatAdminSettings = ChatAdminSettings(),
    val inviteLinks: List<ChatInviteLinkInfo> = emptyList(),
    val pendingJoinRequests: Int = 0
)
```

## 6. Provider API (AccountSession)

Добавить (с `Unsupported` по умолчанию для MAX/VK):

- `suspend fun loadChatManageInfo(providerDialogId): Result<ChatManageInfo>`
- `suspend fun setChatPublic(providerDialogId, isPublic: Boolean, username: String?): Result<Unit>`
- `suspend fun checkChatUsername(username: String): Result<Boolean>`
- `suspend fun setChatPhoto(providerDialogId, bytes: ByteArray): Result<Unit>`
- `suspend fun deleteChatPhoto(providerDialogId): Result<Unit>`
- `suspend fun setChatSlowMode(providerDialogId, seconds: Int): Result<Unit>`
- `suspend fun setChatAutoDeleteTime(providerDialogId, seconds: Int): Result<Unit>`
- `suspend fun setChatHistoryVisibleToNewMembers(providerDialogId, visible: Boolean): Result<Unit>`
- `suspend fun setChannelSignMessages(providerDialogId, enabled: Boolean): Result<Unit>`
- `suspend fun setChatDiscussionGroup(providerDialogId, discussionDialogId: String?): Result<Unit>`
- `suspend fun loadChatMembersPage(providerDialogId, filter: ChatMembersFilter, offset: Int, limit: Int): Result<ChatMembersPage>` (владелец/админы/участники/забаненные, `nextOffset`)
- `suspend fun setChatMemberRole(providerDialogId, userId, role: ChatRole, permissions: ChatAdminPermissions?): Result<Unit>`
- `suspend fun setChatMemberRestricted(providerDialogId, userId, permissions: ChatDefaultPermissions): Result<Unit>`
- `suspend fun unbanChatMember(providerDialogId, userId): Result<Unit>`
- `suspend fun promoteChatMember(providerDialogId, userId, permissions: ChatAdminPermissions): Result<Unit>`
- `suspend fun demoteChatMember(providerDialogId, userId): Result<Unit>`
- `suspend fun loadChatInviteLinks(providerDialogId): Result<List<ChatInviteLinkInfo>>`
- `suspend fun createChatInviteLink(providerDialogId, name, expireDate, memberLimit, requiresApproval): Result<ChatInviteLinkInfo>`
- `suspend fun editChatInviteLink(...)` / `revokeChatInviteLink(providerDialogId, url)`
- `suspend fun loadChatJoinRequests(providerDialogId, offset, limit): Result<List<ChatJoinRequestInfo>>`
- `suspend fun processChatJoinRequest(providerDialogId, userId, approve: Boolean): Result<Unit>`
- `suspend fun loadChatEventLog(providerDialogId, fromEventId, limit): Result<List<ChatEventInfo>>`
- `suspend fun transferChatOwnership(providerDialogId, userId, password: String?): Result<Unit>`
- `suspend fun deleteChatForEveryone(providerDialogId): Result<Unit>`
- `suspend fun leaveChat(providerDialogId): Result<Unit>`
- `suspend fun setDefaultChatPermissions(providerDialogId, permissions: ChatDefaultPermissions): Result<Unit>`

Существующие `setChatTitle`, `setChatDescription`, `loadChatMembers`,
`addChatMembers`, `removeChatMember`, `loadChatInviteLink` остаются и
переиспользуются.

## 7. Реализация Telegram (TDLib)

- `getChat` + `Chat.type`, `ChatMemberStatus` для роли и прав.
- `getChatAdministrators`, `getSupergroupMembers` с фильтрами и offset.
- `setChatMemberStatus` с `ChatMemberStatusAdministrator` (права из матрицы)
  и `ChatMemberStatusBanned` (бан/ограничение).
- `createChatInviteLink`/`getChatInviteLinks`/`editChatInviteLink`/
  `revokeChatInviteLink`; basic group — ссылка из `BasicGroupFullInfo`.
- `getChatJoinRequests` / `processChatJoinRequest(s)`.
- `getChatEventLog`.
- `setChatSlowModeDelay`, `setChatMessageAutoDeleteTime`,
  `toggleSupergroupIsAllHistoryAvailable`, `toggleSupergroupSignMessages`,
  `setChatDiscussionGroup`, `setChatPermissions`.
- `checkChatUsername`, `setSupergroupUsername`.
- `setChatPhoto` (`InputChatPhotoStatic` с `InputFile`), `deleteChatPhoto`.
- `transferChatOwnership`.
- `leaveChat` для участников; `deleteChat` для владельца (удаление для всех).
- Все вызовы — через `TdlResult`, `CancellationException` пробрасывать,
  ошибки в `SessionException`.

## 8. UI/UX

- `ChatManageScreen` переписать как список разделов с навигацией на подэкраны
  (те же composable-файлы или `ChatManageSection` enum + отдельные экраны).
- Состояния: skeleton на первой загрузке, ошибки с retry, пустые состояния
  для «нет заявок», «нет дополнительных ссылок», «журнал пуст».
- Все действия — с прогрессом на кнопке и snackbar/строкой статуса.
- Опасные действия (удаление, бан, передача владения) — подтверждение.
- Кнопка-карандаш: иконка edit/pencil в шапке `ProfileScreen`; для чатов без
  прав не показывается.
- `CreateChatScreen`: добавить (опционально) фото и username канала на шаге
  создания; после создания вести сразу в `ChatManage`.

## 9. Крайние случаи

- Владелец не может выйти, не передав владение (для канала с подписчиками).
- Basic group нельзя сделать публичной и нельзя задать username.
- Удаление участника = бан; «Remove» и «Ban» должны различаться в UI.
- Ограниченный участник (`Restricted`) остаётся в чате, но не может писать.
- Slow mode не действует на админов; в канале не нужен.
- Авто-удаление стирает историю по таймеру — предупреждение.
- Публичный username занят/невалиден — показать ошибку под полем.
- Большие чаты: пагинация участников/ссылок/событий, не тянуть всё сразу.
- Флуд-лимиты Telegram: не ретраить автоматически, показывать ошибку.
- Офлайн: разделы показывают последнее загруженное, действия недоступны.
- MAX/VK: `supportsChatManagement = false`, экран не показывается.

## 10. Тесты

- `telegram/tests`: расширить `MutatingChecks`:
  - создание публичного канала с username, смена публичности, занятый username;
  - удаление владельцем для всех и выход участником (второй аккаунт);
  - повышение/понижение админа, бан/разбан, ограничение;
  - создание/редактирование/отзыв инвайт-ссылки, заявка и её approve;
  - slow mode, авто-удаление, история, подпись, обсуждение (чтение настроек);
  - фото: загрузка/удаление;
  - журнал действий и передача владения (осторожно, двухакаунтно);
  - удаление всех созданных чатов в конце.
- Юнит-тесты: маппинг TDLib-прав, валидация username, парсинг ссылок.
- Ручная проверка на Android-эмуляторе (первый и второй аккаунт):
  карандаш виден только с правами, все разделы, удаление/выход, публичный канал.

## 11. Вне задачи

- Полноценные видео-чаты и голосовые чаты канала.
- Управление историями (stories) канала.
- Массовые операции над участниками (кроме Approve/Decline all для заявок).
- Поддержка админ-центра для MAX/VK.

## 12. Принятые решения (ответы пользователя)

- Объём — полный админ-центр, как в Telegram.
- Удаление/выход — разные действия по роли (владелец/админ/участник/подписчик).
- Управление — отдельный экран; вход — карандаш в профиле чата, виден только
  при наличии прав.
- Публичность и @username — в управлении, с проверкой занятости.
- Админы — матрица прав, а не одна фиксированная роль.
- Инвайты — основная + дополнительные ссылки (лимит, срок, заявки, отзыв).
- Заявки на вступление — полноценный раздел.
- Дополнительно: slow mode и авто-удаление, история для новых, подпись канала,
  группа обсуждения.
- Фото — загрузка и удаление.
- Журнал действий и передача владения — включать.
- Готовность — код + тесты + визуальный прогон на эмуляторе.

## 13. Критерии готовности

- Карандаш в профиле виден только при правах; открывает админ-центр.
- Владелец удаляет чат для всех, участник выходит, подписчик отписывается —
  с разными подтверждениями.
- Публичный канал с @username создаётся и переключается, занятость проверяется.
- Участники: роли, пагинация, повышение с матрицей прав, бан/разбан.
- Инвайт-ссылки и заявки работают end-to-end.
- Slow mode, авто-удаление, история, подпись и обсуждение читаются и меняются.
- Фото загружается и удаляется.
- Журнал действий и передача владения работают.
- `./kotlin test -m shared`, `./kotlin test -m telegram`,
  `./kotlin build -m desktopApp`, `./kotlin build -m androidApp` — зелёные;
  визуальный прогон на эмуляторе выполнен.

## 14. Поэтапный план реализации

Приоритеты: **P0** — без этого админ-центр не работает и нельзя проверять
остальное; **P1** — обязательный объём задачи; **P2** — важное, но не блокирует
остальное; **P3** — после готовности.

Оценка размера: **S** — до дня, **M** — несколько дней, **L** — крупный этап.

### Общая картина

```
Stage 0 (P0, M) — модели + контракт провайдера + маппинг TDLib
        │
Stage 1 (P0, S) — права доступа, карандаш в профиле, роут
        │
Stage 2 (P0, S) — удаление/выход/отписка по роли
        │
Stage 3 (P1, M) — каркас админ-центра + Info/Photo/публичность
        │
        ├── Stage 4 (P1, L) — участники, роли, матрица прав
        ├── Stage 5 (P1, M) — инвайт-ссылки и заявки
        ├── Stage 6 (P1, M) — slow mode, авто-удаление, история, подпись, обсуждение
        ├── Stage 7 (P2, M) — журнал действий
        └── Stage 8 (P2, M) — передача владения
                │
Stage 9 (P0, M) — сквозные тесты и визуальный прогон на эмуляторе
```

Этапы 4–8 зависят только от 0 и 3 и могут выполняться параллельно
разными людьми/ветками; конфликтов не будет, если каждый этап добавляет
свои методы в конец `AccountSession` и отдельный файл реализации
`TelegramSessionChatManagement*.kt`.

---

### Stage 0. Фундамент: модели, контракт, маппинг — P0 / M

**Зачем:** все экраны и действия читают одни и те же роли/права/настройки;
без этого нельзя ни скрыть карандаш, ни построить матрицу прав.

**Задачи:**
- `provider/src/data/model/Account.kt`: расширить `ChatMemberInfo` (роль,
  `customTitle`, `isAnonymous`, `ChatAdminPermissions`), добавить `ChatRole`.
- Новый `provider/src/data/model/ChatManagement.kt`: `ChatAdminPermissions`,
  `ChatDefaultPermissions`, `ChatInviteLinkInfo`, `ChatJoinRequestInfo`,
  `ChatEventInfo`, `ChatAdminSettings`, `ChatManageInfo`, `ChatMembersPage`,
  `ChatMembersFilter`.
- `provider/src/data/model/Dialog.kt`: добавить `role`, `isPublic`, `username`,
  `slowModeSeconds`, `messageAutoDeleteTime`, `canManageChat`,
  `pendingJoinRequestCount` (со значениями по умолчанию — кэш и старые
  сохранённые диалоги должны читаться).
- `provider/src/data/provider/AccountSession.kt`: объявить новые методы
  (раздел 6 спеки) с `Unsupported` по умолчанию; существующие не ломать.
- `telegram/src/data/api/TelegramSessionChatManagement.kt`: разбить на
  `...Members.kt`, `...InviteLinks.kt`, `...Settings.kt`, `...Events.kt`,
  `...Photos.kt` по мере роста; базовый маппинг ролей/прав/настроек
  (`getChat`, `getChatMember`, `getSupergroupFullInfo`,
  `getBasicGroupFullInfo`) — в `loadChatManageInfo`.
- `TelegramSessionChats.kt`: заполнить новые поля `Dialog` при маппинге.

**Зависимости:** нет.
**Критерии выхода:** `./kotlin build -m desktopApp`, `./kotlin test -m shared`
и `./kotlin test -m telegram` зелёные; `loadChatManageInfo` возвращает роль и
права для группы, канала и basic group (проверяется тестом-пробой).
**Риск:** TDLib-права приходят в разных типах (`ChatMemberStatusOwner`,
`Administrator`, `Restricted`, `Banned`) — покрыть тестами маппинга.

---

### Stage 1. Доступ и точка входа — P0 / S

**Зачем:** экран управления не должен открываться тем, кто ничего не может
менять; карандаш — единственная точка входа.

**Задачи:**
- `ProfileScreen`: кнопка-карандаш в шапке для `DialogKind.Group/Channel`;
  условие — `dialog.role == Owner/Administrator && canManageChat` (или создатель
  basic group).
- `DialogScreen`: пункт «Manage group» показывать по тому же условию.
- `Route.ChatManage` оставить; при отсутствии `supportsChatManagement` или прав
  экран показывает «No permission» и кнопку назад (защита от прямого перехода).
- Убрать старую кнопку «Open chat» из управления? Нет — оставить.

**Зависимости:** Stage 0 (`Dialog.role`, `canManageChat`).
**Критерии выхода:** на двух аккаунтах карандаш виден только владельцу/админу;
переход из профиля и из меню чата открывает один и тот же экран; сборка и тесты
зелёные.

---

### Stage 2. Удаление, выход, отписка — P0 / S

**Зачем:** сейчас «Leave chat» у владельца молча удаляет чат у всех — это
опасно и вводит в заблуждение.

**Задачи:**
- `AccountSession`: `leaveChat` и `deleteChatForEveryone` (Telegram:
  `leaveChat` / `deleteChat`), дефолт `Unsupported`.
- `ChatManageScreen`/новый экран: действие и текст подтверждения по роли
  (Owner — «Delete for everyone», Administrator/Member — «Leave chat»,
  подписчик канала — «Unsubscribe»).
- После успеха — `onBack()` и удаление чата из списка; ошибки (владелец не
  передал владение) показывать текстом.
- Обновить `telegram/tests`: владелец удаляет созданный чат, второй аккаунт
  выходит из группы.

**Зависимости:** Stage 0 (роль), Stage 1 (навигация).
**Критерии выхода:** три сценария на двух аккаунтах проходят в тестах;
владелец видит предупреждение об удалении для всех.

---

### Stage 3. Каркас админ-центра + Info/Photo/публичность — P1 / M

**Зачем:** даёт структуру, куда добавляются остальные разделы, и закрывает
самый частый сценарий — переименовать/описать/сделать публичным.

**Задачи:**
- Переписать `ChatManageScreen` в список разделов (Info, Photo, Permissions,
  Members, Invite links, Join requests, Settings, Recent actions, Ownership,
  Danger zone) с навигацией на подэкраны (`ChatManageSection`).
- Info: название, описание, счётчик, публичность + @username
  (`checkChatUsername`, `setSupergroupUsername`), копирование `t.me/...`.
- Photo: текущее фото, загрузка через `rememberFilePicker` + кроп, удаление
  (`setChatPhoto`/`deleteChatPhoto`).
- `CreateChatScreen`: опционально фото и username канала; после создания —
  сразу в админ-центр.
- Ошибки/состояния загрузки для каждого раздела.

**Зависимости:** Stage 0, Stage 2 (Danger zone использует те же действия).
**Критерии выхода:** публичный канал с username создаётся и переключается
обратно в private; занятый username даёт понятную ошибку; фото ставится и
удаляется; тесты `telegram` покрывают публичность.

---

### Stage 4. Участники, роли, матрица прав — P1 / L

**Зачем:** ядро админ-центра и самая объёмная часть.

**Задачи:**
- Провайдер: `loadChatMembersPage` (фильтры + offset), `getChatAdministrators`,
  `promoteChatMember`, `demoteChatMember`, `setChatMemberRestricted`,
  `unbanChatMember`, `removeChatMember` (уже есть).
- UI: список с бейджами Owner/Admin/Restricted/Banned, поиск, подгрузка
  страниц, фильтры (All/Admins/Banned).
- Матрица прав: экран с чекбоксами `ChatAdminPermissions`, сохранение
  `setChatMemberStatus(Administrator)`; для групп — экран прав по умолчанию
  (`setChatPermissions`).
- Защита: нельзя менять владельца, нельзя банить себя, кнопки без прав скрыты.
- Тесты: повышение/понижение второго аккаунта, бан/разбан, ограничение,
  пагинация больше 100 участников (на тестовом чате — хотя бы 2 страницы).

**Зависимости:** Stage 0, Stage 3 (каркас).
**Критерии выхода:** второй аккаунт получает права, теряет их, банится и
разбанивается; матрица сохраняется и читается обратно; тесты зелёные.
**Риск:** у basic group нет полноценного списка админов — для неё показывать
только участников, повышение скрыть.

---

### Stage 5. Инвайт-ссылки и заявки — P1 / M

**Задачи:**
- Провайдер: `loadChatInviteLinks`, `createChatInviteLink` с параметрами,
  `editChatInviteLink`, `revokeChatInviteLink`, `loadChatJoinRequests`,
  `processChatJoinRequest`; для basic group — одна ссылка из full info.
- UI: список ссылок (основная/дополнительные, лимит, срок, использовано,
  заявки), Create/Edit/Revoke/Copy/Share; раздел заявок с Approve/Decline и
  бейджем количества.
- Тесты: создание ссылки с лимитом и сроком, отзыв, заявка и approve вторым
  аккаунтом.

**Зависимости:** Stage 0, Stage 3.
**Критерии выхода:** заявка от второго аккаунта появляется в списке и
одобряется; отозванная ссылка перестаёт работать (проверить join по ней).

---

### Stage 6. Настройки чата — P1 / M

**Задачи:**
- Провайдер: `setChatSlowMode`, `setChatAutoDeleteTime`,
  `setChatHistoryVisibleToNewMembers`, `setChannelSignMessages`,
  `setChatDiscussionGroup` (+ чтение в `loadChatManageInfo`).
- UI: экран Chat settings с пресетами slow mode (0/10/30/60/300/900/3600),
  авто-удаление (0/1д/1н/1м), тумблеры истории и подписи, выбор группы
  обсуждения; оптимистичное сохранение с откатом при ошибке.
- Тесты: смена и чтение каждого значения; для канала slow mode скрыт.

**Зависимости:** Stage 0, Stage 3.
**Критерии выхода:** значения меняются и переживают перезапуск сессии
(читаются с сервера), ошибки не оставляют UI в неправильном состоянии.

---

### Stage 7. Журнал действий — P2 / M

**Задачи:**
- Провайдер: `getChatEventLog` с пагинацией и фильтрами; маппинг в
  `ChatEventInfo`.
- UI: лента событий (кто, что, когда), фильтр по типу, подгрузка.
- Тесты: после переименования/добавления участника событие появляется в логе.

**Зависимости:** Stage 0, Stage 3.
**Критерии выхода:** журнал показывает реальные действия и не ломает
остальные разделы при отсутствии прав.

---

### Stage 8. Передача владения — P2 / M

**Задачи:**
- Провайдер: `transferChatOwnership` (+ пароль 2FA при необходимости).
- UI: выбор участника, подтверждение, ввод пароля при 2FA; после успеха —
  обновление роли и скрытие раздела Ownership.
- Тесты (осторожно, двухакаунтно): передать владение второму аккаунту и
  вернуть обратно; проверить, что первый стал админом.

**Зависимости:** Stage 0, Stage 3, Stage 4 (список участников).
**Критерии выхода:** владение передаётся в обе стороны, UI обновляется без
перезапуска, опасное действие защищено подтверждением.

---

### Stage 9. Сквозные тесты и визуальный прогон — P0 / M

**Задачи:**
- Расширить `telegram/tests/MutatingChecks.kt` и `TwoAccountChecks.kt` всеми
  сценариями из раздела 10; каждый этап добавляет свои проверки сразу, этот
  этап — финальная сквозная прогонка и уборка тестовых чатов.
- Юнит-тесты: маппинг прав, валидация username, форматирование ссылок.
- Собрать Android APK, прогнать на двух эмуляторах: карандаш только с правами,
  все разделы, удаление/выход/отписка, публичный канал, заявки, передача
  владения.

**Зависимости:** все этапы.
**Критерии выхода:** `./kotlin test -m shared`, `./kotlin test -m telegram`,
`./kotlin build -m desktopApp`, `./kotlin build -m androidApp` — зелёные;
визуальные сценарии пройдены, найденные дефекты исправлены.

---

## 15. Приоритеты и что можно отложить

| Приоритет | Этапы | Смысл |
|---|---|---|
| P0 | 0, 1, 2, 9 | Безопасность действий и точка входа; без этого нельзя выпускать |
| P1 | 3, 4, 5, 6 | Основной пользовательский объём админ-центра |
| P2 | 7, 8 | Полезно, но не блокирует повседневное управление |
| P3 | — | Видео-чаты, stories, массовые операции, MAX/VK |

Если нужно сократить объём: этапы 7 и 8 можно вынести в отдельные задачи без
изменения остального кода — они изолированы разделами UI и методами API.

## 16. Риски и меры

| Риск | Мера |
|---|---|
| Разные типы чатов (basic group / supergroup / channel) | `loadChatManageInfo` нормализует всё в один тип; для basic group скрывать недоступное |
| Ошибки прав приходят с сервера | локальная проверка + понятный текст, без автоматических ретраев |
| Флуд-лимиты при массовых операциях | батчи только для Approve/Decline all; остальное по одному действию |
| Кэш диалогов не знает новых полей | значения по умолчанию в `Dialog`, миграция не нужна |
| Передача владения необратима | двойное подтверждение и пароль 2FA, тест на двух аккаунтах |
| Большие списки тормозят UI | пагинация по 100, `LazyColumn` с ключами, поиск на клиенте по загруженным |

## 17. Порядок проверок по этапам

1. После Stage 0: `./kotlin build -m desktopApp`, `./kotlin test -m telegram`.
2. После Stage 1–2: те же + ручной прогон карандаша и удаления на двух
   аккаунтах.
3. После Stage 3: публичный канал и фото через `telegram/tests`.
4. После каждого из Stage 4–8: юнит-тесты маппинга + соответствующий
   интеграционный сценарий.
5. Stage 9: полный набор команд, Android-сборка и визуальный прогон на двух
   эмуляторах.