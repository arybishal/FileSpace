# FileSpace — Local Storage, Permissions & Play Policy

Step 1 spec, 2026-12-25. All platform claims verified against official
Android/Play docs on 2026-12-25; sources inline. [!] = unverified, with what
would verify it.

## 1. What Android allows (the honest map)

| Area | Access | Permission |
|---|---|---|
| App-specific internal/external dirs | Full read/write, private, deleted on uninstall | None (external none since API 19) |
| Own media via MediaStore | Add + read own | None (API 29+) |
| Other apps' media via MediaStore | Read images/video/audio | `READ_MEDIA_IMAGES/VIDEO/AUDIO` (target 33+); partial selected-photos access `READ_MEDIA_VISUAL_USER_SELECTED` (API 34+) |
| User-picked files/folders (SAF) | Read/write within picked tree | None — system picker grants URI access; `takePersistableUriPermission()` survives restart |
| Shared storage direct paths (Download/, Documents/, arbitrary folders) | Full file API | `MANAGE_EXTERNAL_STORAGE` (all-files access, §5) or SAF per-folder |
| Other apps' `Android/data`, `Android/obb` | **Restricted even with all-files access**; SAF cannot pick them (API 30+) | None available to normal apps |
| Other apps' private internal storage | **Inaccessible, period** (sandbox) | None; root only — never promised |
| SD card / USB-OTG roots | Via SAF tree or all-files access | As above |
| Document providers (Downloads, other apps) | Per provider capability flags | Picker grant |

Sources: app-specific
https://developer.android.com/training/data-storage/app-specific ; SAF
https://developer.android.com/training/data-storage/shared/documents-files ;
all-files https://developer.android.com/training/data-storage/manage-all-files ;
media/partial access
https://developer.android.com/about/versions/14/changes/partial-photo-video-access ;
granular media https://developer.android.com/about/versions/13/behavior-changes-13 .

Scoped storage: introduced API 29, enforced for target 30+
(`requestLegacyExternalStorage` ignored). Legacy permissions capped:
`READ_EXTERNAL_STORAGE maxSdkVersion=32`, `WRITE_EXTERNAL_STORAGE
maxSdkVersion=28` (only relevant if minSdk 26, D-8).

SAF restrictions (API 30+): `ACTION_OPEN_DOCUMENT_TREE` cannot request
internal-storage root, reliable SD roots, or `Download/`; neither SAF intent
can select files under `Android/data/` or `Android/obb/`. Design consequence:
"add folder" flows must handle picker refusal gracefully and explain.
[!] Maximum persistable URI grants: unverified from retrieved official pages;
verify in Step 2 by granting many trees on device / checking platform docs.

## 2. Access strategy (layered, least privilege first)

1. **Zero-permission core:** app-specific storage, SAF places the user adds,
   document providers, own MediaStore media. App is useful here already.
2. **Media permissions in context:** categories (Images/Videos/Audio) ask
   granular permissions with rationale; partial-access grant respected —
   categories then show only selected media, labelled as partial with a
   "select more" path. Denial → permission state, rest of app unaffected.
3. **All-files access (optional layer, D-7):** unlocks direct-path browsing
   of shared storage, storage analysis completeness, duplicate finder over
   whole volume. Requested only from an explanatory screen, never at first
   launch cold; refusal keeps layers 1–2 fully working. Checked via
   `Environment.isExternalStorageManager()`, granted via
   `ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION` Settings screen.
4. **Usage access (optional, Storage):** per-app storage ranking needs
   `PACKAGE_USAGE_STATS` via Settings grant
   (https://developer.android.com/reference/android/app/usage/StorageStatsManager).
   Without it, apps segment is aggregate/unknown — labelled, not faked.

Permission UX: ask in context, plain reason, skip always available, revisit
in Settings → Permissions with accurate state (SETTINGS-002). No permission
is requested for a feature the user hasn't opened.

## 3. Volumes: SD / USB

Enumerate via `StorageManager.storageVolumes`; removable volumes appear/
disappear live (broadcast/callback). Each volume is a Place (DATABASE.md)
with state OK/DISCONNECTED. Removal mid-browse/transfer: listing shows
disconnected state, running jobs fail that item cleanly with source intact
(TRANSFER-010), no crash, no phantom empty folder. USB via SAF tree or
all-files; direct-path USB roots only with all-files access. Eject is a
system action — link to Settings, don't fake it.

## 4. MediaStore operations

- Categories query MediaStore with projection limited to needed columns,
  paged/cursor-windowed, off main thread.
- Modify/delete other apps' media: `MediaStore.createWriteRequest()` /
  `createTrashRequest()` user-consent flows (API 30+)
  (https://developer.android.com/training/data-storage/use-cases).
- Trash: MediaStore trash request and DocumentsContract `trashDocument()`
  gated on provider `FLAG_SUPPORTS_TRASH`
  (https://developer.android.com/reference/android/provider/DocumentsContract).
  [!] Trash retention/auto-delete period unverified from retrieved docs —
  UI must not state a retention period until verified on device/docs.
- Direct-path deletes (all-files/SAF) have no trash unless provider offers
  it: confirm dialog says "permanently", count + size (LOCAL-006).

## 5. All-files access & Play policy (critical decision D-7)

Verified 2026-12-25 from Play policy
(https://support.google.com/googleplay/android-developer/answer/10467955):
- **File managers are an explicitly permitted use** of
  `MANAGE_EXTERNAL_STORAGE` — core purpose = access/edit/manage files
  outside app-specific storage. Also permitted: backup/restore, antivirus,
  document management, on-device search, encryption, device migration.
- Conditions: only when SAF/MediaStore cannot effectively serve core
  functionality; use directly tied to core purpose (app "broken" without
  it); prominently documented in store listing; **Permissions Declaration
  Form approval in Play Console before release**. Undeclared/deceptive use
  risks removal/suspension. Invalid uses include plain media access and
  manual single-file selection.
- What it grants: read/write shared storage (paths + `MediaStore.Files`),
  SD/USB roots; write to internal dirs **except** `/Android/data/`,
  `/sdcard/Android` and most subdirs. It does **not** widen SAF and does
  **not** open other apps' app-specific dirs.
  [!] Explicit `Android/obb` treatment under all-files access and any
  Android 13/14 tightening beyond API-30 rules: unverified from retrieved
  official pages; verify on device (API 33/34/35/36) in Step 2 and update
  this file. UI copy stays conservative until then ("some app folders are
  protected by Android").

Strategy options for D-7:
(a) Play + declaration form: widest reach, review risk, must prove SAF
insufficient — plausible for a true file manager + storage analyzer.
(b) GitHub APK with all-files + Play build SAF/MediaStore-only (flavours):
no Play risk, two behaviours to test, update path splits.
(c) SAF/MediaStore only everywhere: safest, but whole-volume analysis,
duplicates and arbitrary-folder browsing are materially weaker — must be
stated honestly, not hidden.
Recommendation: (a) if Play is the distribution (D-3), with (c)-grade
fallback built anyway because approval/refusal by user or Google must never
break the app. Decide before Step 2: it shapes LOCAL-001 design.

## 6. Storage analysis data sources

Volume total/free: `StatFs` + `StorageStatsManager.getTotalBytes/
getFreeBytes` per volume. Category breakdown: MediaStore aggregates +
indexed scan of accessible areas + (optional) usage-access per-app stats.
Inaccessible/unknown = used − accounted, shown as its own segment
(STORAGE-001). Never present estimates as measured. Scan is cancellable,
incremental via file_index (DATABASE.md), last-scan time shown.

## 7. Revocation & edge cases

- SAF grant revoked / folder deleted / SD removed → Place state REVOKED/
  DISCONNECTED, re-grant action, bookmarks to it marked dead.
- Media permission downgraded to partial → categories relabel, index rows
  for now-inaccessible media purged or marked inaccessible (privacy).
- All-files toggled off in Settings → direct-path places degrade to
  permission state; queued jobs to them pause with reason.
- Zero-byte, Unicode/RTL/emoji, very long names, deep trees, symlink loops
  (don't follow cycles; cap depth), case-sensitive duplicates on SD
  (FAT/exFAT) vs internal — handled per TESTING.md fixtures.


## v0.1.1 notes (2026-12-25)
- Recycle Bin pulled forward at user request: app-managed trash in
  external-files dir (same volume, rename moves; copy fallback),
  metadata index with original location/size/deleted-at, 7-day
  auto-purge on launch + bin open, restore with conflicts. Items that
  cannot be trashed (MediaStore-owned, restricted Android/data, read-only
  SAF) keep explicit permanent-delete confirmation. Uninstall removes bin.
- Android/data + Android/obb: shown with restricted state; SAF grant
  aimed at a single Android/data/<app> folder saved as a place where the
  OS allows the grant. No bypass; hard limit unchanged from §2/§5.
