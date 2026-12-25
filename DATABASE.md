# FileSpace — Database & Persistence

Step 1 spec, 2026-12-25. Room (3.0.3 preferred, ARCHITECTURE.md §2) for
structured state, DataStore for settings, encrypted storage for secrets
(SECURITY.md). **Tokens/credentials never in plaintext Room.**

## 1. Principles

- DB is an index/cache/queue, not the source of truth for user files: losing
  it loses bookmarks/recents/history/pins metadata, never user files.
- Every row that references a remote item carries (placeId, itemId) — remote
  ids are opaque strings, never parsed.
- Migrations are explicit, tested (TESTING.md), never destructive in
  production builds. Schema exported to repo from v1.
- Backup: Auto Backup excludes secrets, vault, pins content, caches
  (SEC-003); bookmarks/settings may back up. `data_extraction_rules` +
  `backup_rules` both defined (API-split).

## 2. Tables

### places
`id TEXT PK` (stable: `local:internal`, `saf:<uuid>`, `cloud:<accountId>`,
`net:<connectionId>`, `vault`), `kind` (INTERNAL/SD/USB/SAF/PROVIDER/
CLOUD/NETWORK/VAULT), `label`, `rootRef` (path or tree URI or account id —
not a secret), `capabilitiesJson`, `createdAt`, `lastSeenAt`, `state`
(OK/DISCONNECTED/REVOKED/NEEDS_AUTH).

### accounts
`id TEXT PK`, `provider` (DRIVE/DROPBOX/ONEDRIVE/WEBDAV/BOX/PCLOUD/S3/
MEGA/…), `label`, `displayName?`, `emailHint?` (masked where provider
allows), `scopesGranted`, `createdAt`, `lastAuthAt`, `state`.
Secret material lives in encrypted store keyed by account id (SECURITY.md §2).

### network_connections
`id TEXT PK`, `protocol` (SMB/SFTP/WEBDAV/FTP), `label`, `host`, `port`,
`shareOrPath`, `username`, `authKind` (PASSWORD/KEY/GUEST), `hostKeyFingerprint?`,
`certFingerprint?`, `createdAt`. Passwords/keys encrypted-store only.

### file_index (search + storage analysis cache)
`placeId`, `itemId`, `parentId?`, `name`, `nameLower`, `extension`,
`mimeType?`, `isFolder`, `size?`, `modifiedAt?`, `indexedAt`,
PK(placeId,itemId). Indexes: (nameLower), (extension), (size), (modifiedAt),
(placeId,parentId). FTS5 virtual table on name if Room/SQLite build supports
it — verify Step 4, else LIKE with index. Rows are cache: staleness shown,
purge per place, size cap with oldest-first eviction (SEARCH-003).

### bookmarks / recents
bookmarks: `id PK`, `placeId`, `itemId`, `label`, `addedAt`, `sortOrder`.
recents: `placeId`, `itemId`, `name`, `openedAt`, PK(placeId,itemId),
capped 200, clearable. Dead targets marked via state check on open.

### tags / item_tags / saved_searches
tags: `id PK`, `name UNIQUE`, `colorToken`. item_tags: (`placeId`,`itemId`,
`tagId`) PK all. saved_searches: `id PK`, `name`, `queryJson`, `createdAt`.

### transfer_jobs / transfer_items / transfer_history
jobs: `id PK`, `kind` (COPY/MOVE/UPLOAD/DOWNLOAD), `srcPlaceId`,
`dstPlaceId`, `dstFolderId`, `conflictPolicy`, `networkPolicy`,
`state` (QUEUED/RUNNING/PAUSED/WAITING_NETWORK/FAILED/DONE/CANCELLED),
`createdAt`, `startedAt?`, `finishedAt?`, `totalBytes?`, `doneBytes`,
`errorCode?`, `errorMessage?`, `workManagerId?`.
items: `id PK`, `jobId FK`, `srcItemId`, `srcName`, `relativePath`,
`size?`, `state`, `doneBytes`, `resumeToken?` (provider session id — not a
credential, but excluded from backup), `dstItemId?`, `checksum?`,
`errorCode?`. Index (jobId,state).
history: completed jobs archived with summary + verification level;
retention setting (default 30 days / 500 jobs).

### sync_profiles / sync_state
profiles: `id PK`, `name`, `direction` (BACKUP/DOWNLOAD/TWO_WAY),
`localPlaceId+folder`, `remotePlaceId+folder`, `deletePropagation` (default
0), `scheduleJson?`, `conflictPolicy`, `lastRunAt?`, `lastResult?`.
sync_state: `profileId FK`, `relativePath`, `localSize/mtime/hash?`,
`remoteId`, `remoteVersionToken?`, `remoteSize/mtime`, `syncedAt`,
PK(profileId,relativePath) — the three-way-merge baseline (TRANSFERS.md §9).

### storage_snapshots
`id PK`, `placeId`, `takenAt`, `totalBytes`, `freeBytes`, `categoryJson`,
`inaccessibleBytes?`, `scanState` (COMPLETE/PARTIAL/CANCELLED),
`fileCount`. Treemap tree itself is rebuilt from file_index + scan cache,
not stored as blobs.

### folder_prefs
`placeId`, `folderId`, `sortKey`, `sortDir`, `viewMode`, `density`,
`showHidden?`, PK(placeId,folderId). Global defaults in DataStore.

### offline_files
`accountId`, `itemId`, `localPath` (app-specific storage), `size`,
`pinnedAt`, `remoteModifiedAt?`, `remoteVersionToken?`, `state`
(CURRENT/STALE/DOWNLOADING/ERROR), PK(accountId,itemId).

### vault_meta / vault_items
vault_meta: `id=1`, `kdfParamsJson` (if password factor used), `createdAt`,
`autoLockSeconds`. Key material in Keystore only (SECURITY.md §4).
vault_items: `id PK` (random UUID), `cipherFileName`, `sizeCipher`,
`importedAt`; encrypted name/metadata inside the vault container, not in
plaintext DB. Room holds no vault plaintext names.

### listing_cache
`placeId`, `folderId`, `fetchedAt`, `pageComplete`, items serialised or
normalised into file_index with parent link. Prefer normalised (one index
serves search/treemap/listing); serialised only if profiling demands.

## 3. Lifecycle rules

- Account removal: delete account row, secrets, listing/index rows, pins
  (files + rows), queued jobs for that place (cancel + mark), sync profiles
  referencing it (confirm first). Remote data untouched, stated in dialog.
- Place revoked/disconnected: rows kept, state flagged; re-grant restores.
- Uninstall: app-specific storage (pins, vault, caches) deleted by Android —
  warned at vault setup and in Settings (VAULT-003).
- DB corruption: open-failure handler → offer reset of cache tables while
  preserving bookmarks/settings export; never silent wipe of queue/history.

## 4. Settings (DataStore, typed)

Theme mode, AMOLED, dynamic colour, density, default view/sort, hidden
files, thumbnails on/off + cache cap, swipe actions, transfer concurrency,
Wi-Fi-only default, history retention, index cap, auto-lock, onboarding
done, last destinations. One state source; Settings UI and in-context
controls read/write the same keys (SETTINGS-001).
