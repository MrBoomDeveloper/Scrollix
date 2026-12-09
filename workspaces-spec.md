# Workspaces — Feature Specification

**Project:** Scrollix (Kotlin Multiplatform + Compose Multiplatform)
**Status:** Specification only — no code changes are part of this document.
**Date:** 2026-12-09

---

## 1. Summary

Workspaces are named, local chat-list scopes modelled after Floorp workspaces. The chat
list header stops showing the Scrollix logo and shows the name of the active workspace
with a dropdown arrow. The dropdown lists every workspace, each workspace's unread-dialog
count, per-workspace notification mute controls, rename/delete actions, and a
**New workspace** action.

A dialog belongs to exactly one workspace. Moving it is explicit through a new
**Move to another workspace** action in the single-row and merged-row context menus.
A special **account workspace** type claims every dialog of one account, live, and is
isolated from manual moves in both directions.

The existing folder chips (`All`, `DM`, `Groups`, `Channels`, `Bots`) are unchanged and
exist in every workspace; they filter only the dialogs of the active workspace. The
current install's pins, merges and read state remain global.

Workspaces are a local-only feature. Nothing is written to Telegram, MAX, VK or any
other provider.

---

## 2. Decisions locked by the interview

| Topic | Decision |
|---|---|
| Default placement | Home is the catch-all. New/unassigned dialogs live in Home until moved. |
| Folders | The existing built-in tabs are identical in every workspace and filter that workspace's dialogs. No folder-driven assignment. |
| Account workspace | Live mirror of the account: every dialog of that account, including future ones, appears only there. |
| Specials count | One special workspace per account; several specials for different accounts may coexist. |
| Moving merged rows | The whole row moves; it never spans workspaces. |
| Special isolation | Hard block both ways: no dialog enters a special manually, and dialogs inside a special cannot be moved out manually. |
| Badge metric | Distinct unread chats, deduplicated by dialog identity (same metric as the existing chips). |
| Badge scope | Includes muted workspaces, special workspaces, marked-as-unread chats, and the active workspace. |
| Workspace mute | Suppresses OS alerts (including mentions, reactions and replies) for the whole workspace; workspace wins over per-chat unmute; badges keep updating. |
| Active workspace | Last active workspace is restored at launch; deleting it falls back to Home. |
| External opens | Notification, hub, search result, deep link or profile open switches to the dialog's workspace automatically. |
| Create flow | Name + type + optional icon. Account picker for the special type. New workspace does **not** become active. |
| Rename | Available for every workspace, including Home. |
| Duplicate account special | Never create a second one; the picker points at the existing workspace. |
| Persistence | Included in settings backup export/import. |
| Search | Workspace-scoped (chat search and message search). |
| Notification hub | Active workspace only. |
| Menu layout | Everything in the workspace row's three-dot menu (rename, mute/unmute, delete). No separate bell in the row. |
| Move modal | Tap a target workspace to move immediately; no radio + confirm step. |
| Home rules | Role and type are fixed, deletion is forbidden, rename is allowed, mute is allowed. |
| Ordering | Home first, then creation order. No reordering, no workspace cap. |
| Per-workspace UI state | Nothing is remembered. Switching workspaces applies `defaultHomeTab` and top-of-list. |
| Account removed | Its special workspace is deleted automatically with no confirmation. |
| Split merges | Show and merge only the copies present in the current workspace; omitted copies do not force the row to split. |
| Icon source | Full Material Symbols catalog bundled at build time, loaded asynchronously, searchable by name/tags/categories in a grid. |
| Icon cache | The parsed catalog is cached on disk and its bytes count toward `mediaCacheLimitBytes`; eviction regenerates it from the bundled asset. |
| Header scope | Only the Home screen header changes; Explore keeps the Scrollix logo. |
| Forward picker | Remains global (all workspaces). |
| Merge picker | Offers only chats of the active workspace (already page-scoped). |
| Back behavior | Unchanged: back on a non-Home tab root selects Home; it never changes the active workspace. |
| Creation result | New workspace created, current workspace stays active. Names must be unique. |

---

## 3. Terminology

- **Home** — the built-in workspace with fixed id `home`. Always present, always first in
  the list, cannot be deleted, can be renamed and muted. Its type is `Normal`.
- **Normal workspace** — a user-created workspace that receives dialogs only through the
  explicit **Move to another workspace** action.
- **Account (special) workspace** — a user-created workspace bound to one account. Its
  effective membership is derived live from the account id, not from per-dialog keys.
- **Effective workspace** — the workspace a dialog is displayed in after applying special
  precedence, explicit membership and the Home fallback.
- **Dialog key** — `"$accountId:$providerDialogId"`, the same key shape used by
  `mergedChatKey`, `pinnedChats` and `keepMediaDialogIds`.
- **Unread dialog** — a dialog where `Dialog.hasUnreadIndicator()` is true
  (`unreadCount > 0 || isMarkedAsUnread`). This is the metric used by the header badge and
  per-workspace counters.

---

## 4. Data model

All state lives in `AppSettings` (`shared/src/data/storage/AppSettings.kt`) so it is
serialized with the existing JSON settings, survives restarts, and participates in
settings backup/import.

### 4.1 New types

Place in `shared/src/data/workspaces/WorkspaceModels.kt` (common code, no UI
dependencies so `NotificationCoordinator`, search and `ApiManager` can use it).

```kotlin
const val HomeWorkspaceId = "home"

@Serializable
enum class WorkspaceType { Normal, Account }

@Serializable
data class Workspace(
    val id: String,
    val name: String,
    val iconName: String? = null,
    val type: WorkspaceType = WorkspaceType.Normal,
    /** Set only when [type] is [WorkspaceType.Account]. */
    val accountId: String? = null,
    /** The single internal flag behind "notifications off" for this workspace. */
    val notificationsMuted: Boolean = false
)
```

Defaults, enforced by migration and on load:

- `workspaces` always contains `Workspace(id = "home", name = "Home", type = Normal)`.
- Home is the first element. Later elements keep creation order.
- Ids are UUID strings; `home` is reserved.
- At most one `WorkspaceType.Account` workspace per `accountId`.
- An `Account` workspace has a non-null `accountId`; a `Normal` workspace has `null`.
- `notificationsMuted` defaults to `false`.

### 4.2 New `AppSettings` fields

```kotlin
val workspaces: List<Workspace> = listOf(
    Workspace(id = HomeWorkspaceId, name = "Home")
),
/**
 * Explicit memberships for Normal workspaces, keyed by dialog key.
 * A missing key means Home. A value pointing to a deleted workspace is treated
 * as Home and pruned by the next workspace deletion/account cleanup.
 */
val dialogWorkspaces: Map<String, String> = emptyMap(),
/** The last active workspace; always the id of an existing workspace. */
val activeWorkspaceId: String = HomeWorkspaceId
```

### 4.3 Settings version and migration

- Bump `CurrentSettingsVersion` from 3 to **4**.
- Add a pure `settingsVersion < 4` step in `migrateSettings`:
  - insert Home if missing;
  - drop duplicate workspace ids and duplicate specials per account, keeping the first;
  - drop `dialogWorkspaces` entries whose workspace id is missing;
  - set `activeWorkspaceId` to Home when it does not resolve.
- Add a migration test against a legacy v3 `settings.json` fixture, and update any
  existing migration expectations that assert the current version.
- Never rewrite a file written by a newer version (existing behavior).
- Backup export/import uses the same `AppSettings` serializer, so workspaces,
  memberships and mute flags are included automatically. `previewSettingsBackup`
  continues to refuse a newer `settingsVersion`. Imported memberships that reference
  missing accounts are kept but resolve to Home until the account returns; imported
  duplicates are normalized by the same pure function used on read.

### 4.4 Resolution rules

Pure, single source of truth:

```kotlin
fun AppSettings.effectiveWorkspaceId(accountId: String, dialogKey: String): String {
    workspaces.firstOrNull {
        it.type == WorkspaceType.Account && it.accountId == accountId
    }?.let { return it.id }

    val explicit = dialogWorkspaces[dialogKey]
    return explicit?.takeIf { id -> workspaces.any { it.id == id } } ?: HomeWorkspaceId
}
```

Precedence:

1. An account workspace for the dialog's account always wins.
2. Otherwise the explicit membership map.
3. Otherwise Home.

Consequences:

- Creating an account workspace removes the need for any map entries for that account.
- While an account workspace exists, there is no way to display one of its dialogs in
  another workspace.
- Deleting a special workspace makes all of its account's dialogs fall back to Home,
  because their map entries were cleared when the special was created.
- An account workspace created for an account with no dialogs is valid and will fill
  itself as dialogs arrive.

### 4.5 Membership lifecycle

- **Move to workspace**: `dialogWorkspaces[key] = targetId`, or remove the key when the
  target is Home.
- **Delete workspace**:
  - never allowed for Home;
  - remove the workspace from `workspaces`;
  - remove every `dialogWorkspaces` entry whose value is the deleted id (dialogs become
    Home);
  - a deleted `Account` workspace leaves no map entries and its account's dialogs become
    Home;
  - if the deleted workspace was active, set `activeWorkspaceId = Home`;
  - no confirmation count, no provider calls.
- **Remove account** (`ApiManager.removeAccount`) additionally:
  - remove `dialogWorkspaces` keys starting with `"$accountId:"`;
  - delete the account's `Account` workspace, if any;
  - if that workspace was active, set `activeWorkspaceId = Home`;
  - normal workspaces that become empty stay in the list.
- **Dialog deleted or omitted from a refresh**: keep its membership quietly. A chat that
  reappears returns to its old workspace. Only account removal prunes keys.
- Memberships never store display names, so renaming a workspace is safe.

---

## 5. Home header and workspace switcher

### 5.1 Header

Replace `ScrollixLogo()` **only** in `HomeScreen` (`shared/src/features/home/HomeScreen.kt`).
`ExploreScreen` keeps the logo.

Layout, left to right:

1. Workspace icon (if set), 22–24 dp, `MaterialTheme.colorScheme.onSurfaceVariant`.
2. Workspace name, `titleLarge`, `maxLines = 1`, `TextOverflow.Ellipsis`, weight capped so
   the app menu stays reachable.
3. Unread badge (see §10), immediately after the name.
4. Dropdown arrow (`expand_more`, newly added static icon; see AGENTS.md material-icons
   skill) at 18–20 dp, `secondary` tint.

The whole title block is one clickable target that opens the workspace dropdown.
Accessibility: `contentDescription = "Workspaces, current: <name>"` and the badge reads
`"N unread chats"`.

The existing overflow menu (Drafts, Settings, QR, Notifications, New group/channel) and the
"Done" button during pinned reordering stay on the right. The workspace title must not
replace the app menu.

### 5.2 Dropdown

Use a `DropdownMenu` anchored to the title block. Rows are custom `Row`s rather than
`DropdownMenuItem` so the row click and its trailing three-dot button are independent hit
targets.

Row contents:

- optional workspace icon;
- name;
- a check icon on the active workspace;
- per-workspace unread count (see §10), hidden when 0;
- trailing `IconButton` with `more_vertical_icon` (48 dp minimum touch target).

Row click: set `activeWorkspaceId`, close the menu, stay on the Home screen.

Footer:

- `HorizontalDivider`;
- `DropdownMenuItem` with `add_icon`, label **New workspace**.

Ordering: `AppSettings.workspaces` order (Home first, then creation order). Empty name is
impossible because the editor validates it.

Trailing menu items for every workspace:

- **Rename** (`edit_icon`) — opens the editor in rename mode. Available for Home.
- **Mute notifications** / **Unmute notifications**
  (`notifications_off_icon` / `notifications_icon`) — toggles
  `notificationsMuted` only. Available for Home and specials.
- **Delete** (`delete_icon`) — hidden for Home. Opens `ConfirmDeleteDialog`.

Only one popup (dropdown or trailing menu) is open at a time; opening the trailing menu
closes the parent dropdown or anchors a nested `DropdownMenu` to the three-dot button.

### 5.3 Create workspace

A modal dialog (not a bottom sheet), styled consistently with existing settings dialogs.
Title **New workspace**.

Fields:

1. **Name** — required, trimmed, 1–40 characters, unique case-insensitively across all
   workspaces (including Home). Inline error: *"A workspace with this name already
   exists."*
2. **Type** — two selectable options:
   - **Normal** — "Chats you move here manually."
   - **Account** — "All chats of one account, shown only here."
3. **Account** — visible only for the Account type. A dropdown of
   `ApiManager.accountState` accounts showing avatar, display name and provider.
   - Accounts that already own an Account workspace are marked **Already has a
     workspace**; selecting one shows the inline note
     *"<Account> already has the workspace \"<Name>\"."* and creation stays blocked. This
     is the "reuse existing" rule: no duplicate is created.
   - Creating for an account with existing assignments is allowed after the warning in
     §7.
4. **Icon** — optional row showing the current icon and name, opening the icon picker
   (§6); a **Remove icon** action when one is set.

Actions: **Cancel** first, **Create** primary, disabled until valid.

On create:

- append the workspace to `workspaces` (creation order);
- for Account type: if any of that account's dialogs currently have non-Home memberships,
  show the warning described in §7 before writing;
- clear those memberships;
- **do not** change `activeWorkspaceId`;
- close the dialog and show a short notice (`"Workspace created"`).

### 5.4 Rename

Same editor, title **Edit workspace**. Type and account are immutable and shown read-only.
Name and icon are editable. Saving keeps the same id and all memberships. Duplicate-name
validation applies. Renaming Home is allowed.

---

## 6. Workspace icon picker

This is a user-data feature, not a static UI icon: do **not** add
`material-icons-extended`, and do not add one generated `ImageVector` file per symbol.
The existing `material-icons` skill remains the rule for fixed UI icons such as
`expand_more`.

### 6.1 Catalog source and generation

The full Material Symbols catalog is generated at **build authoring time** and shipped in
the app. No network access happens at runtime.

- New script: `scripts/generate-workspace-icons.py`.
- Metadata: `https://fonts.google.com/metadata/icons?key=material_symbols&incomplete=true`
  (strip the `)]}'` anti-hijack prefix before parsing).
- Symbols: rounded, outlined, 24 px:
  `https://fonts.gstatic.com/s/i/short-term/release/materialsymbolsrounded/{name}/default/24px.svg`
- For each metadata icon, fetch the SVG, assert it contains exactly one `<path d="…">`,
  and record the path data. Fail loudly on missing/malformed icons; do not silently ship
  a partial catalog.
- Source SVG viewport is `0 -960 960 960`, matching existing generated icons such as
  `ArrowDownwardIcon.kt`. Rendering must use
  `viewportWidth = 960f`, `viewportHeight = 960f`, `addGroup(translationY = 960f)`.
- Output: `shared/composeResources/files/workspace_icons.json.gz`.
- JSON shape (short keys keep the asset small):

```json
{
  "version": 1,
  "snapshot": "2026-12-09",
  "icons": [
    {
      "name": "home",
      "path": "M240-200h120v-240h240v240h120v-360L480-740 240-560v360Z",
      "tags": ["house", "building", "home"],
      "categories": ["action"],
      "popularity": 8123
    }
  ]
}
```

- The script caches downloaded SVGs in a gitignored cache directory so re-runs are
  incremental, and records the upstream metadata date.
- Commit the generated `.json.gz` and a short attribution file. Material Symbols are
  Apache-2.0; add the attribution to the existing About/licenses surface.
- The build only consumes the committed asset. CI and local builds need no network for it.

### 6.2 Loading and caching

New `WorkspaceIconCatalog` (common code, e.g.
`shared/src/features/home/workspaces/WorkspaceIconCatalog.kt`):

- `StateFlow<WorkspaceIconCatalogState>` with `Loading`, `Ready(icons)`, `Error(message)`.
- On first request, read `Res.readBytes("files/workspace_icons.json.gz")` on
  `Dispatchers.IO`, decompress with the existing `gunzip` helper
  (`shared/src/data/media/Gzip.kt`), parse with `kotlinx.serialization`, and build a search
  index over lowercased name, tags and categories.
- Parsed catalog is cached in memory for the session.
- A parsed copy is written through `PlatformStorage` under `workspace-icons/` so later
  launches skip decompression. These bytes are included in the media-cache usage reported
  by `CacheStore` and count toward `mediaCacheLimitBytes`; if evicted, the catalog is
  regenerated from the bundled asset. In-memory entries survive eviction for the running
  session.
- Failure of the bundled asset is effectively impossible; still surface
  `Error(message)` with a **Retry** action and allow saving a workspace without an icon.

### 6.3 Picker UI

A dedicated dialog:

- Phones: full-screen (or nearly full-screen) dialog; desktop/expanded: a large centered
  dialog. Do not use a bottom sheet.
- Header: back/close, title **Choose an icon**, and a **Clear** text action.
- Search field: placeholder **Search icons**, matching against name, tags and categories.
  A query is lowercased and split on whitespace; every token must match at least one field.
- `LazyVerticalGrid(GridCells.Adaptive(56.dp))`:
  - each cell 56 dp with a 24–26 dp glyph centered;
  - default tint `onSurfaceVariant`, selected glyph `primary` with a 2 dp primary ring;
  - `contentDescription` = icon name;
  - default order by `popularity` descending, then name;
  - empty search result shows an empty state with the query.
- Loading: centered progress indicator and **Loading icons…**.
- Ready: show result count for active searches.
- Tap an icon: select it and close the picker, returning to the create/edit dialog.
- Optional icons: the editor also allows no icon; nothing is drawn next to the name then.
- Icon names are stored as the Material Symbols name string (`iconName`), not the path or
  SVG. Rendering resolves the name through the catalog and builds an `ImageVector` lazily
  with `ImageVector.Builder(...).addPath(addPathNodes(path), fill = SolidColor(Color.Black))`,
  cached by name. If an app update removes a name, fall back to drawing no icon rather
  than crashing.

Only one material style is shipped: rounded outlined. No filled variant selection.

---

## 7. Account (special) workspaces

### 7.1 Behavior

- Created only by the user, through the normal creation flow with type **Account**.
- Bound to exactly one account; at most one special per account.
- Effective membership is a live mirror: every dialog of the account, present and future,
  resolves to this workspace; therefore those dialogs disappear from Home and from all
  normal workspaces.
- The special workspace must not appear as a target in **Move to another workspace**.
- Dialogs inside a special workspace do not show **Move to another workspace** at all
  (hard block).
- Special workspaces participate in unread badges, per-workspace counts, header mute and
  all filtering like normal workspaces.
- A special workspace may be renamed, muted and deleted.
- A special workspace with no dialogs is valid and shows the account empty state.

### 7.2 Conflict with existing assignments

When the user creates a special for an account whose dialogs are currently assigned to
normal workspaces:

1. Compute `N` = number of distinct dialogs of that account whose explicit membership is
   not Home.
2. Show a confirmation (before writing):
   - title: **Create "<Name>"?**
   - message: *"N chats will move out of other workspaces into "<Name>". They will only
     be shown there."*
   - confirm: **Create**, cancel first.
3. On confirm, remove those membership keys, add the special workspace, and keep the
   current active workspace unchanged.
4. On cancel, nothing changes.

`N = 1` uses singular wording ("1 chat will move…").

### 7.3 Account removal

Handled in `ApiManager.removeAccount` (or immediately after it in the same transaction):

- delete the account's special workspace without a confirmation dialog (the dialogs are
  gone with the account, so there is nothing to move);
- prune all `dialogWorkspaces` keys of that account;
- if the deleted special was active, set Home active;
- normal workspaces remain.

---

## 8. Chat list filtering and folders

### 8.1 Filter point

In `HomeScreen`, before `entriesForPage`, grouping and paging:

```kotlin
val workspaceEntries = remember(entries, settings.workspaces, settings.dialogWorkspaces,
    settings.activeWorkspaceId) {
    entries.filter { entry ->
        settings.effectiveWorkspaceId(
            accountId = entry.account.id,
            dialogKey = entry.key()
        ) == settings.activeWorkspaceId
    }
}
```

This filtered list feeds:

- folder chips and their unread counters;
- `entriesForPage` and `sortDialogs`;
- `groupDialogs` (custom merges and duplicate merging);
- `DialogList` empty states;
- the move/merge/separate candidate lists;
- pinned-row visibility.

No provider call is added; filtering is pure and local.

### 8.2 Folders

- The set of chips is unchanged: `All` (when enabled), `DM`, `Groups`, `Channels`, `Bots`.
- Every workspace shows the same chips; there is no per-workspace folder configuration.
- A chip's unread count uses only the active workspace's entries.
- `showAllChatsTab`, `singleRowFilters`, `defaultHomeTab`, `largeChatRows` and
  `mergeDuplicateDialogs` are global settings and apply in every workspace.
- Provider-side folders are still not used by the Home list; nothing changes here.

### 8.3 Pins and merges

- `pinnedChats`, `customMergedChats`, `separatedMergedChats` remain global.
- A pin on a dialog that lives in another workspace is invisible here but is not removed.
- Reordering pinned rows changes only the visible workspace's rows; hidden pins keep their
  relative slots (implement by reordering the visible subset and merging it back into the
  global order at the positions the visible rows occupied).
- Custom merges operate on present copies only: copies in another workspace are omitted.
  If at least two members are present, they render merged; if one is present, it renders
  as a normal single row. The merge group is not destroyed.
- Moving a merged row moves all of its copies together (§9), so a merge cannot end up
  split by a move.

### 8.4 Empty states

- Normal empty workspace (no chats yet):
  - title **No chats in this workspace**
  - message **Move chats here from their menu, or switch to Home.**
  - action **Switch to Home**
- Account workspace empty:
  - title **No chats yet**
  - message **Chats from <Account> will appear here.**
- Home empty with no accounts: keep the existing "No accounts yet" state.
- Home empty with accounts: keep the existing "No dialogs yet" state.

---

## 9. Move to another workspace

### 9.1 Entry points

Single rows (`DialogItem` in `HomeScreenRows.kt`):

- add a `DropdownMenuItem` **Move to another workspace** with a move/folder icon
  (reuse `folder_icon` or add a dedicated icon only if needed);
- placed after Pin/Unpin and before Merge, visually grouped with chat organization;
- hidden when no eligible target exists;
- hidden for dialogs inside an Account workspace.

Merged rows (`MergedDialogItem` in `MergedDialogRows.kt`):

- add the same item to the **top-level merged row menu** (the menu that currently has
  Pin/Unpin and Reorder pinned);
- do **not** add it to the per-copy menu (`MergedEntryRow`), because a merged row moves as
  one block;
- hidden when the row cannot move all copies or no eligible target exists.

Eligible targets for a dialog/row whose effective workspace is `current`:

- every `WorkspaceType.Normal` workspace except `current`;
- Home is included when `current != Home`;
- Account workspaces are never targets;
- if the dialog is in Home and Home is the only workspace, the item is hidden.

### 9.2 Modal

Title **Move to workspace**, subtitle with the dialog title (or "N chats" for a merged
row).

- A simple list of eligible workspaces: optional icon, name, no counts required.
- No radio buttons and no Move button: tapping a row performs the move immediately and
  closes the modal.
- A short notice on success: **Moved to "<Name>"**.
- Dismissing does nothing.
- If there are no eligible targets, the entry point is hidden (the modal is never opened
  empty).

### 9.3 Write

For a single dialog:

- `target == Home` → remove the key from `dialogWorkspaces`;
- otherwise → `dialogWorkspaces[key] = target`.

For a merged row: apply the same rule to every member key in one atomic settings update,
so all copies land in the same workspace.

Moving a dialog that is already in the target is impossible because the current workspace
is omitted.

### 9.4 Merge safety

A merged row is eligible only if **every** member's effective workspace equals the current
workspace. Since filtering already guarantees this, the only additional check is that no
member's account owns an Account workspace (defensive; such a copy could not be in a
normal workspace anyway). If any member is ineligible, the item is hidden rather than
splitting the row.

---

## 10. Unread badges and counters

### 10.1 Metric

A **workspace unread count** is the number of distinct chats in that workspace with
`hasUnreadIndicator()` true:

- include `unreadCount > 0`;
- include `isMarkedAsUnread == true`;
- deduplicate across accounts by `DialogIdentity`, exactly like `homeUnreadCounts`;
- when an identity is blank, fall back to the dialog key so distinct unknown chats are not
  collapsed;
- a merged row's copies count once;
- muted workspaces are not excluded;
- Account workspaces are not excluded.

### 10.2 Header badge

- Shown immediately after the active workspace name, before the arrow.
- Hidden when 0.
- Counts **all workspaces**, including the active one. The interview resolved the original
  "other workspaces" wording to include the current workspace, so the badge is the total
  number of unread chats across every workspace.
- Style: compact pill reusing `UnreadCountBadge` sizing, but on the header it uses
  `secondaryContainer` / `onSecondaryContainer` so it does not compete with the primary
  action color.
- Tapping the badge opens the workspace dropdown (it is part of the title block).
- Content description: `"N unread chats"`.

### 10.3 Dropdown per-workspace count

- Each workspace row shows its own count from §10.1, hidden at 0.
- Home shows the count of dialogs whose effective workspace is Home, which is also the
  count of unassigned dialogs.
- Counts update live as `ApiManager.dialogs` emits; no extra provider calls.
- The count is also shown for muted and Account workspaces.

### 10.4 Chip counts

Existing folder chip counts keep their dedup rules but run on the active workspace's
filtered entries, so they always sum consistently with the per-workspace count.

---

## 11. Notifications

### 11.1 One internal flag

Each workspace has exactly one local flag: `Workspace.notificationsMuted`. Toggling it
from the workspace menu:

- must not call `setDialogMuted`, `setScopeMuted`, `loadNotificationSettings`, or any
  provider API;
- must not edit `Dialog` mute state or server notification settings;
- only writes `AppSettings.workspaces[i].notificationsMuted`.

### 11.2 Coordinator behavior

In `NotificationCoordinator.handleDialog`, after the visible-chat check and before the
provider scope/dialog mute lookups for an actual event:

```kotlin
val workspace = settings.effectiveWorkspace(entry.account.id, key)
if (workspace.notificationsMuted) {
    AppLog.debug("notifications", "${dialog.title}: the workspace is muted")
    return
}
```

- Applies to all three triggers: new unread messages, reactions and replies.
- Workspace mute wins over an explicitly unmuted dialog (the interview decision). A
  per-dialog unmute on the provider does not override it.
- Applies to OS/system notifications only.
- It must not suppress:
  - unread counters, header badge, dropdown counts;
  - the in-app Notifications hub (which has its own workspace filter, §12);
  - the chat appearing normally in its workspace.
- The check uses `AppSettingsStore.state.value`, already available in the coordinator, so
  no provider round-trip is added to the hot path.
- No change to Android's connection service, notification channels, or `NotificationExtras`.

### 11.3 Deleting or renaming

- Deleting a workspace deletes its mute flag. Provider notification settings are
  untouched.
- Renaming does not change the flag.
- An account workspace deleted by account removal also loses its flag.

---

## 12. Search, hub and navigation

### 12.1 Search

`SearchScreen` becomes workspace-scoped:

- **Chats**: filter `ApiManager.dialogs` by
  `effectiveWorkspaceId(entry.account.id, entry.key()) == activeWorkspaceId` before
  applying the query.
- **Messages**: the provider fan-out may stay as is, but results are filtered to chats
  whose effective workspace is the active workspace before display. A result from another
  workspace must not appear.
- **Hashtags** open Search as today; the result set is scoped the same way.
- The search UI does not need a workspace label because everything shown belongs to the
  active workspace. No "search all workspaces" toggle.

### 12.2 Notifications hub

`NotificationCenterScreen` filters its events (mentions, reactions, replies) to the active
workspace. It keeps using the same aggregated dialog list, so an event disappears when the
chat is read on any client. The empty state remains, but is scoped: if other workspaces
have events, this workspace still shows "You are all caught up".

### 12.3 External opens and auto-switch

Any open of a dialog from outside the current workspace must first switch
`activeWorkspaceId` to the dialog's effective workspace:

- OS notification tap (`ChatOpenHandler.publish` → `App.kt` effect);
- in-app Notifications hub row;
- global search result;
- deep link / `t.me` / start-link target that resolves to a chat;
- profile, shared media or any `Route.Dialog` jump for a known account/dialog.

Implementation point: in `App.kt`, where `pendingChatOpen` and the deep-link target are
turned into `Route.Dialog`, call a shared helper:

```kotlin
fun prepareWorkspaceForDialog(accountId: String, providerDialogId: String) {
    val settings = AppSettingsStore.state.value
    val id = settings.effectiveWorkspaceId(
        accountId,
        mergedChatKey(accountId, providerDialogId)
    )
    if (settings.activeWorkspaceId != id) {
        AppSettingsStore.update { it.copy(activeWorkspaceId = id) }
    }
}
```

Then push the route. If the dialog is unknown, the helper falls back to Home (or the
account's special workspace, which resolves without the dialog list).

Switching tabs at the bottom does not change the active workspace. Switching workspaces
does not clear another bottom tab's `NavBackStack`.

### 12.4 Other pickers

- **Forward picker** (`ForwardPicker` / `ForwardTargets.kt`): remains global; targets from
  every workspace are allowed, even after this feature. This is an explicit decision.
- **Merge picker** (`MergeChatsDialog`): already receives the current page's candidates;
  keep it workspace-scoped by passing the filtered list.
- **Chat pickers in bots / share-message / mini apps**: unchanged and global unless they
  already derive from the home page list.
- **Back**: unchanged. On a non-Home tab root, back selects Home; it never changes the
  active workspace.

### 12.5 Switching workspaces

- Tapping a workspace row updates `activeWorkspaceId`, closes the dropdown and stays on the
  Home screen.
- The selected folder chip is **not** remembered per workspace: after a switch, apply
  `AppSettings.defaultHomeTab` (and `showAllChatsTab` rules) and scroll to top.
- Pager state resets to that default tab.
- The active workspace is persisted immediately.
- On cold launch, restore the persisted workspace after settings load. If it is missing
  (corrupt/edited file), fall back to Home and repair `activeWorkspaceId`.

---

## 13. Edge cases

| Case | Behavior |
|---|---|
| Home renamed | Id stays `home`; delete remains hidden; memberships unaffected. |
| Deleting the active workspace | Delete allowed (not Home); active becomes Home. |
| Deleting a workspace containing merged rows | Memberships are removed per dialog key, so every copy falls back to Home and the merge stays intact. |
| Deleting an Account workspace | Its dialogs fall back to Home; no manual moves were possible, so no orphan keys. |
| Account workspace for an account with existing assignments | Warning with N, then assignments are cleared and the special wins. |
| Second special for the same account | Blocked in the picker; the existing workspace is named in the notice. |
| Special workspace's account removed | Special workspace auto-deleted, keys pruned, active falls back to Home. |
| A dialog disappears from the list | Membership is kept; a returning chat reappears in its workspace. |
| A membership points to a deleted workspace | Resolves to Home; pruned on the next workspace deletion/account cleanup. |
| Merged row with copies in another workspace | Only present copies render merged; omitted copies are not shown or counted in this workspace. |
| Moving a merged row | All member keys are written atomically to the same target. |
| Only Home exists | No move item is shown anywhere. |
| Dialog inside an Account workspace | Move item hidden; no target accepts a manual move out. |
| Muted workspace | OS notifications suppressed for all event types; badge and hub unaffected. |
| Muted workspace with an unmuted chat | Still silent (workspace wins). |
| Current workspace is a special and a notification for it arrives | OS notification shown unless the workspace is muted; tapping it switches to that special. |
| Search or hub after switching workspace | Results immediately reflect the new active workspace; no stale results from the previous one. |
| Pin reorder inside a workspace | Only visible pins are reordered; hidden pins keep their relative slots. |
| Workspace name duplicate | Refused case-insensitively with an inline error. |
| Empty workspace name / whitespace only | Create/Save disabled. |
| Icon name missing after an app update | Render no icon; never crash. |
| Catalog asset unreadable | Picker shows an error with Retry; workspace can still be saved without an icon. |
| Settings file from a newer build | Existing rule: refuse import / never rewrite. |
| Workspace list empty in a edited settings file | Migration inserts Home and repairs `activeWorkspaceId`. |

---

## 14. UI copy

- Header content description: `"Workspaces, current: <name>"`
- Header badge: `"N unread chats"`
- Dropdown footer: **New workspace**
- Create dialog title: **New workspace**
- Rename dialog title: **Edit workspace**
- Type labels: **Normal**, **Account**
- Type descriptions:
  - **Normal** — "Chats you move here manually."
  - **Account** — "All chats of one account, shown only here."
- Duplicate account note: `<Account> already has the workspace "<Name>".`
- Duplicate name error: **A workspace with this name already exists.**
- Special conflict dialog:
  - title: **Create "<Name>"?**
  - message: **N chats will move out of other workspaces into "<Name>". They will only be shown there.**
  - confirm: **Create**
- Workspace menu: **Rename**, **Mute notifications** / **Unmute notifications**,
  **Delete**
- Delete confirmation:
  - title: **Delete "<Name>"?**
  - message: **Its chats will move to Home.**
  - confirm: **Delete** (red, Cancel first)
- Move menu item: **Move to another workspace**
- Move modal title: **Move to workspace**
- Move success notice: **Moved to "<Name>"**
- Normal empty workspace: **No chats in this workspace** / **Move chats here from their
  menu, or switch to Home.** / **Switch to Home**
- Account empty workspace: **No chats yet** / **Chats from <Account> will appear here.**
- Icon picker title: **Choose an icon**
- Icon search: **Search icons**
- Icon picker loading: **Loading icons…**
- Icon clear: **Clear**

---

## 15. Implementation map

New files (keep each well under the 2000-line limit):

- `shared/src/data/workspaces/WorkspaceModels.kt` — `Workspace`, `WorkspaceType`,
  `HomeWorkspaceId`, effective-workspace resolution, pure filtering/counting helpers.
- `shared/src/data/workspaces/WorkspaceActions.kt` — pure functions for move, delete,
  special-conflict plan, account-removal cleanup, membership pruning, workspace
  normalization/migration helpers.
- `shared/src/data/workspaces/WorkspaceIconCatalog.kt` — asset loading, gunzip, parsing,
  search index, in-memory/disk cache, disk accounting.
- `shared/src/features/home/workspaces/WorkspaceSwitcher.kt` — header title, dropdown,
  per-row trailing menu, badges.
- `shared/src/features/home/workspaces/WorkspaceEditorDialog.kt` — create/rename dialog.
- `shared/src/features/home/workspaces/WorkspaceIconPicker.kt` — searchable grid dialog and
  dynamic `ImageVector` builder.
- `shared/src/features/home/workspaces/MoveToWorkspaceDialog.kt` — immediate-tap target
  list.
- `scripts/generate-workspace-icons.py` — build-authoring catalog generator.
- `shared/composeResources/files/workspace_icons.json.gz` — generated, committed.
- `shared/composeResources/files/workspace_icons.NOTICE.txt` — Apache-2.0 attribution.
- `shared/src/ui/icons/ExpandMoreIcon.kt` — static dropdown arrow (material-icons skill).

Modified files:

- `shared/src/data/storage/AppSettings.kt` — new fields, version 4, pure migration,
  normalization on read, default Home.
- `shared/src/features/home/HomeScreen.kt` — workspace filter, header replacement, dropdown
  wiring, move modal state, default-tab reset on workspace switch.
- `shared/src/features/home/HomeScreenViewModel.kt` — active workspace handling, reset on
  switch, helpers for visible entries/pins.
- `shared/src/features/home/HomeScreenRows.kt` — new context-menu item for single rows.
- `shared/src/features/home/MergedDialogRows.kt` — new top-level context-menu item.
- `shared/src/features/home/HomeScreenTabs.kt` — no chip changes; ensure counts are fed the
  filtered list (may only be a call-site change).
- `shared/src/data/notifications/NotificationCoordinator.kt` — workspace mute gate.
- `shared/src/features/notifications/NotificationCenterScreen.kt` — workspace filter.
- `shared/src/features/search/SearchScreen.kt` — workspace-scoped chat/message results.
- `shared/src/App.kt` — auto-switch workspace before `Route.Dialog` from external opens.
- `shared/src/data/api/ApiManager.kt` — account-removal cleanup hook.
- `shared/src/data/storage/CacheStore.kt` — include `workspace-icons/` in cache accounting
  and eviction.
- `shared/src/features/home/MergeChatsDialog.kt` (call site) — keep workspace-filtered
  candidates.
- `shared/src/features/settings/SettingsAboutContent.kt` — Material Symbols attribution.

No changes to `AccountSession`, providers, `CacheDatabaseVersion`, Room schemas, or the
outbox.

---

## 16. Tests

Pure tests in `shared/test` (no UI, no provider):

1. **Workspace resolution**
   - special beats explicit membership;
   - explicit membership beats Home;
   - unknown/deleted workspace id resolves Home;
   - account with no special and no key resolves Home;
   - blank provider ids still resolve by key.
2. **Badges/counters**
   - dedup across accounts by `DialogIdentity`;
   - marked-as-unread counts;
   - merged copies count once;
   - muted, special and active workspace all included;
   - per-workspace counts sum correctly against the total (excluding cross-workspace
     duplicate identities, which are intentionally deduped).
3. **Migration**
   - v3 settings fixture → v4 adds Home, keeps all old fields, sets Home active;
   - duplicate ids/specials normalized;
   - export/import round-trip preserves workspaces, memberships, mute flags;
   - newer `settingsVersion` still refused.
4. **Actions**
   - delete workspace removes its memberships and falls back to Home;
   - deleting the active workspace sets Home;
   - deleting Home is rejected;
   - account removal prunes its keys and deletes its special;
   - special creation clears existing assignments and reports the correct count;
   - account with an existing special is rejected by the picker/creation plan;
   - move writes every key of a merged row atomically;
   - move to Home removes keys;
   - no eligible target when only Home exists.
5. **Filtering/grouping**
   - entries are filtered before grouping;
   - folder chip counts use only workspace entries;
   - a custom merge with one present copy renders as a single row;
   - a custom merge with two present copies remains merged;
   - pins from other workspaces are not visible but are preserved.
6. **Icon catalog**
   - sample gzip asset parses;
   - search matches name, tag and category tokens;
   - popularity ordering is stable;
   - a missing icon name yields no `ImageVector` and does not throw;
   - evicted disk cache regenerates from the bundled asset.

UI verification is manual on the Android emulator per AGENTS.md; desktop hot reload may be
used for layout inspection.

---

## 17. Verification commands

After implementation:

```sh
./kotlin test -m shared
./kotlin build -m desktopApp
```

The fast check required by AGENTS.md. Android interaction/layout verification uses the
emulator and a debug build:

```sh
./kotlin build -m androidApp
adb install -r <debug APK>
adb shell am start -n com.mrboomdev.scrollix/.MainActivity
```

Manual checks:

1. Header shows workspace name + badge + arrow; Explore still shows the Scrollix logo.
2. Create normal and account workspaces; icon picker loads the bundled catalog, searches
   by tag, selects an icon, and survives a restart.
3. Move a single chat and a merged row; verify both appear only in the target workspace,
   with folders working there.
4. Create an account workspace over existing assignments; verify the warning count and
   that the dialogs disappear from the old workspace.
5. In an account workspace, verify **Move to another workspace** is absent.
6. Delete a workspace; verify dialogs return to Home and the confirmation copy.
7. Mute a workspace; verify no OS notifications for messages, reactions or replies while
   badges and the hub still update.
8. Search and the Notifications hub only show the active workspace.
9. Tap a notification for a chat in another workspace; verify the workspace switches and
   the chat opens.
10. Restart the app and verify the last workspace is restored.

---

## 18. Non-goals

- No server-side or cross-device workspace sync.
- No provider folder creation, editing or mapping to workspaces.
- No per-workspace pins, merges, wallpaper, theme, language or data-saver settings.
- No workspace reordering UI and no workspace count cap.
- No nested workspaces, workspace sharing, or workspace invites.
- No moving dialogs into or out of Account workspaces manually.
- No converting an Account workspace into a Normal workspace, or vice versa.
- No workspace switcher on Explore, Settings, Accounts or any other screen.
- No new provider APIs, notification settings writes, or database schema changes.
- No "search all workspaces" escape hatch; search is always scoped to the active
  workspace.

---

## 19. Acceptance criteria

- [ ] The Home header shows the active workspace name, unread badge and dropdown arrow
      instead of the Scrollix logo; Explore is unchanged.
- [ ] The dropdown lists every workspace in Home-first creation order, with each
      workspace's distinct unread-chat count and a three-dot menu.
- [ ] Any workspace can be renamed; Home cannot be deleted; deleting any other workspace
      moves its chats to Home and uses `ConfirmDeleteDialog`.
- [ ] A workspace can be created with a unique name, Normal or Account type, and an
      optional icon from a searchable, offline, bundled Material Symbols grid.
- [ ] Single and merged rows have **Move to another workspace**; the modal lists only
      eligible normal workspaces and moves on tap.
- [ ] Moved dialogs appear only in their workspace; the folder chips work there and count
      only that workspace's chats.
- [ ] Account workspaces live-mirror one account, are never move targets, and their chats
      cannot be moved out manually.
- [ ] Creating an account workspace over existing assignments warns and then takes the
      chats; a second special for the same account is blocked.
- [ ] Removing an account deletes its special workspace; deleting any workspace sends its
      chats to Home.
- [ ] The badge counts distinct unread chats across all workspaces, including muted ones,
      specials, marked-unread and the active workspace.
- [ ] A workspace muted from its menu suppresses all OS notifications for its chats
      without touching provider settings, dialog mute state, badges or the in-app hub.
- [ ] Chat search, message search and the Notifications hub are scoped to the active
      workspace.
- [ ] Notification, hub, search-result and deep-link opens switch to the dialog's
      workspace automatically.
- [ ] The last active workspace is restored after restart; deleting it falls back to Home.
- [ ] Workspaces, memberships and mute flags survive upgrades and settings backup/import
      with a tested v3 → v4 migration.
- [ ] Forwarding remains global; the merge picker stays workspace-scoped; Back behavior is
      unchanged.
