# FileSpace — Components

Step 1 spec, 2026-12-25. Each component: inputs (state), events, states.
Components are dumb: state hoisted to ViewModels (ARCHITECTURE.md UDF).
Tokens DESIGN.md, controls BUTTONS.md, screens LAYOUT.md.

## 1. Chrome

- **AppTopBar** — inputs: title, subtitle?, actions[], selectionState?,
  badgeCounts. Events: navBack, action(id), closeSelection. States: normal,
  selection (count+size), search. Selection actions ordered share/copy/move/
  delete/overflow; capability-filtered by caller.
- **BottomNav / NavRail** — inputs: destinations, selected, badges.
  Events: select (re-tap = scroll-top event). States per BUTTONS.md §3.
- **Breadcrumbs** — inputs: crumbs[{id,label}], currentId. Events: tap,
  longPress(copy path). Scrolls to end on change; RTL mirrored.
- **FolderTabs** — inputs: tabs[{id,title,icon}], activeId. Events: select,
  close, new. Overflow collapses to menu beyond width.

## 2. File presentation

- **FileListItem** — inputs: item (name, type, size?, modified?, thumbRef?,
  badges: pinned/shared/offline/vault/symlink?), selected, selectionMode,
  density. Events: tap, longPress, overflow, swipe actions. States: normal,
  selected (primaryContainer + check flip), pressed, disabled (inaccessible,
  lock badge + reason), loading-thumb (type tile placeholder). Meta line
  omits unknown fields, never shows "null"/0 B for unknown.
- **FileGridItem** — same inputs/events; thumb square, name 2 lines, size;
  folder tile uses folder gradient + item count if known.
- **FileDetailsRow** — expanded widths: name/size/date/type columns,
  sortable headers.
- **Thumbnail** — inputs: itemRef, size, type. Coil-backed, bounded cache,
  video frame + duration badge, PDF first page, APK icon, archive type tile.
  Never blocks scroll; decode size = display size.
- **CategoryTile** — icon, label, count? (omitted if unknown), lock state.
- **SectionHeader** — labelSmall uppercase + optional action (See all).

## 3. Actions & dialogs

- **ActionSheet** — inputs: item(s), capability-filtered actions with
  enabled/reason. Events: action(id). Destructive last, divider before.
  Same ordering local/cloud/network (UI-005): Open, Open with, Share,
  Copy, Move, Rename, Bookmark, Pin offline, Properties, Delete/Trash.
- **ConflictDialog** — inputs: source item, existing item (name/size/date/
  thumb both), remaining count. Events: skip/replace/keepBoth × applyToAll.
- **ConfirmDialog** — destructive variant: names count + total size, verb
  button in error, never default focus on destructive.
- **RenameDialog / BatchRenameSheet** — live validation/preview, collision
  flags (LOCAL-008), extension-aware selection.
- **PropertiesSheet** — rows label/value, copyable values, hash section with
  compute/cancel, location path, provider/account, permissions.
- **FolderAccountPicker** — LAYOUT.md §13; inputs: mode, allowed place
  types; events: destination chosen, new folder. Remembers last per mode.
- **SortViewSheet** — sort radio + direction + folders-first switch + view
  segmented + density; applies immediately, persists per folder.

## 4. States

- **EmptyState** — motif art, title, one-line reason, primary action?.
- **ErrorState** — icon, plain cause, Retry, details expander (technical).
- **PermissionState** — what/why, Grant / Open settings / Continue without.
- **LoadingSkeleton** — list rows only, first load only; **InlineProgress**
  for actions; **OfflineBanner** with cached-age label.
- **PartialResultsFooter** — "Showing N of M" + Load more / reason.

## 5. Storage

- **StorageSummaryCard** — volume name, used/total/free, segmented bar with
  legend incl. inaccessible segment; tap → Storage. Tinted surface, not a
  white stat card. Unknown values labelled.
- **CategoryBar** — segments ∝ bytes, min-width sliver + legend rows with
  exact sizes; colour + label (never colour alone).
- **Treemap** — inputs: node tree (capped, aggregated "Other" node),
  breadcrumbs. Events: drill, longPress actions, list-toggle. Layout
  squarified, area ∝ size, labels only if fit (name+size), animation 320ms
  drill, TalkBack delegates to list alternative (STORAGE-009).
- **ScanProgress** — determinate where countable, else indeterminate +
  files-scanned counter, Cancel, partial label.

## 6. Cloud & network

- **AccountCard** — avatar/initial, label, provider, quota bar or "quota
  unknown", state chip (Connected/Needs sign-in/Offline/Rate-limited),
  Browse + manage menu (rename label, reauth, remove — remove explains
  local pins/cache deletion, remote untouched).
- **ProviderPickerSheet** — only viable providers (CLOUD.md verdicts), each
  with one-line auth note; WebDAV/Nextcloud/S3 show server/keys form entry.
- **ConnectionCard / ConnectionForm** — NETWORK screens; test-connection
  result inline (success/failure reason), host-key dialog component with
  fingerprint mono text + trust options.

## 7. Transfers & sync

- **TransferRow** — direction icon, name, source→dest, progress, speed/ETA,
  pause/resume/cancel/retry; failed reason + details. ETA omitted until
  speed stable; progress never moves backwards.
- **TransferStrip** (Home) — aggregate progress + View/Pause.
- **SyncProfileCard / SyncPreviewList** — profile summary, last run result,
  dry-run op list grouped add/update/delete/conflict with counts.
- **ConflictListItem** (sync) — both versions' size/date, keep local/remote/
  both radio per item + apply-all.

## 8. Search & settings

- **SearchField** — pill, clear ×, voice input optional later; **FilterChips**
  row; **SavedSearchRow**; result row = FileListItem + location line +
  source label chip (Live/Cached/Indexed).
- **SettingsRow** variants: navigation (value + chevron), switch, radio
  group sheet, slider with value; all 56dp min, description optional.
- **QuotaBar** — used/total, warning colour ≥90% (burnt orange, icon+text).

## 9. Reuse rules

One FileListItem everywhere (Files, Search, Recents, Archive, Vault,
Picker). Capability filtering happens in domain layer, components receive
final action lists. No component does I/O. Preview components (image pager,
player, PDF, editor) specified in LAYOUT.md §8, built Step 2/4.
