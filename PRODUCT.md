# FileSpace — Product Specification

Status: Step 2 implemented 2026-12-25 (v0.1.0), awaiting user phone test. Name **FileSpace** locked. Feature IDs here are stable: never renumber, only
deprecate. Every ID appears in TASK.md with acceptance criteria and a test.

## 1. Product in one paragraph

FileSpace is a local-first Android file manager that treats internal storage,
SD/USB, document providers, cloud drives and network shares as one set of
places with honest capability differences. It works fully offline with no
account. Cloud and network accounts are optional, added by the user, and only
ever contacted on user action or a user-configured sync. It shows real storage
usage (including what it cannot see), moves files between any two places with
a persistent, resumable queue, and never fakes a feature a platform or
provider does not support — unsupported actions are hidden or explained.

## 2. Who it is for

- People whose phone is their main computer and who manage downloads,
  documents, photos and APKs daily, often on metered data.
- People with files spread over several free cloud accounts who need one
  browser and one transfer queue instead of five apps.
- People freeing space who need to see *what* is large, not a cleaner-app
  promise.

Non-goals: no built-in cloud storage of our own, no account system, no ads
decision yet (see §9), no root features, no access to other apps' private
files (impossible without root; never promised), no "RAM booster"/cleaner
theatre, no automatic deletion of anything.

## 3. Principles

1. **Local-first.** Every local feature works in airplane mode, no sign-in.
2. **Capability-honest.** UI actions derive from provider capabilities
   (CLOUD.md §2). If trash/search/share is unsupported, the action is absent
   or labelled with why — never a dead button.
3. **No fake data.** Sizes, quotas, prices of storage, scan results and
   transfer progress come from real APIs or are shown as unknown.
4. **User files are sacred.** Destructive actions confirm, prefer trash where
   supported, verify destination before deleting a move source, and never
   auto-delete duplicates or "junk".
5. **Compact and fast.** Dense readable lists, smooth scrolling on modest
   hardware, bounded memory, cancellable everything.
6. **Least privilege.** Permissions asked in context, each with a plain
   reason; the app stays useful when a permission is refused.

## 4. Feature catalogue

Priority: P0 = Step 2 core, P1 = Step 3, P2 = Step 4, P3 = polish/Step 5.
"AC" = acceptance criteria summary; full criteria live in TASK.md.

### 4.1 Local files (LOCAL)

| ID | Feature | Pri | Acceptance summary |
|---|---|---|---|
| LOCAL-001 | Browse shared storage folders (direct path where permitted) | P0 | Lists real entries with name/size/date/type; unreadable folders show a permission state, not an empty list |
| LOCAL-002 | SAF tree locations: add any folder via system picker, persist grant | P0 | Grant survives restart; revoked grant shows re-grant state; multiple trees allowed |
| LOCAL-003 | Removable SD card and USB-OTG volumes | P0 | Volume appears/disappears live; removal mid-browse shows disconnected state, no crash |
| LOCAL-004 | Create folder / new text file; rename single item | P0 | Name validation (empty, `/`, duplicates) with inline error; rename preserves extension selection behaviour |
| LOCAL-005 | Copy / cut / paste with conflict resolution (skip, replace, keep both, apply-to-all) | P0 | Conflict dialog per TRANSFERS.md; keep-both naming `name (1).ext`; no silent overwrite |
| LOCAL-006 | Delete: trash where supported, permanent delete with confirm | P0 | Trash only offered where platform/provider supports it; permanent delete names count + total size |
| LOCAL-007 | Multi-select: long-press, drag/range select, select-all/invert, selection summary | P0 | Selection survives rotation; count + total size always visible; back clears selection first |
| LOCAL-008 | Batch rename with preview (prefix/suffix, find-replace, numbering, case) | P2 | Live preview of every new name; collisions flagged before apply; undo info shown |
| LOCAL-009 | Share via system sheet; Open with (chooser, remember default per type) | P0 | Shares real content URIs with read grant; multi-share supported; no file:// URIs |
| LOCAL-010 | Properties sheet (size, dates, type, path/URI, permissions, hash on demand) | P0 | Hash computed streaming with progress + cancel; folder size computed cancellably |
| LOCAL-011 | Sort (name/size/date/type, asc/desc, folders-first), filter by type, list/grid/details views | P0 | Choice persists per folder; natural sort (file2 before file10); views keep scroll position sensibly |
| LOCAL-012 | Breadcrumbs, path entry, tabs (multiple folder tabs), back-stack per tab | P0/P2 tabs | Breadcrumb tap navigates; tab state survives process death; back moves one step |
| LOCAL-013 | Bookmarks/favourites and Recents (files + folders) | P0 | Pin/unpin from anywhere; dead bookmarks marked, not crashing; recents capped + clearable |
| LOCAL-014 | Hidden files toggle (dotfiles), per-location | P0 | Off by default; toggle in Files overflow and Settings, same state |
| LOCAL-015 | Quick categories: Images, Videos, Audio, Documents, Downloads, APKs, Archives, Large files | P0 | Backed by MediaStore/index with permission states; counts are real or omitted |
| LOCAL-016 | Document providers browsing (Downloads, Drive-via-SAF, other apps' providers) | P0 | Provider roots listed; capability flags respected; slow providers show loading, not freeze |
| LOCAL-017 | Empty-folder and zero-byte handling, Unicode/RTL/emoji names | P0 | Names render and sort correctly; zero-byte files operable; no truncation crashes |

### 4.2 Interface (UI)

| ID | Feature | Pri | Acceptance summary |
|---|---|---|---|
| UI-001 | Five destinations: Home, Files, Cloud, Storage, Settings; Search + Transfers in top bar | P0 | Bottom bar (compact) / rail (medium+) / drawer-rail (expanded); badges for active transfers |
| UI-002 | Home dashboard: storage summary, categories, cloud accounts, recents, bookmarks | P0 | Every number real or "unknown"; sections hide when empty; no placeholder cards |
| UI-003 | Light / dark / system theme + optional AMOLED; dynamic colour opt-in | P0 | Tokens per DESIGN.md; AMOLED true-black surfaces; choice persists; no yellowish/cream anywhere |
| UI-004 | Dual-pane (two folders side by side) on expanded widths; drag between panes where feasible | P2 | Independent navigation per pane; copy/move-to-other-pane action; phone gets single pane |
| UI-005 | Action sheet / context menu consistent across local, cloud, network | P0 | Same ordering everywhere; unavailable actions explained or hidden per capability |
| UI-006 | Loading, empty, error, permission, offline states for every screen | P0 | States per LAYOUT.md; retry actions work; skeletons only where layout is predictable |
| UI-007 | Accessibility: TalkBack labels, 48dp targets, font scaling, contrast | P0 | File rows announce name/type/size/date; treemap has list alternative; tested at 1.3× font |
| UI-008 | Edge-to-edge, predictive back, insets, landscape/tablet/foldable layouts | P0 | No content under system bars unintentionally; back preview works on API 36 target |
| UI-009 | First-run orientation: what the app can/can't access, permission choices, skip | P0 | No forced sign-in; each permission explained with skip; revisit in Settings |
| UI-010 | In-app update prompt (only if distribution path needs it — decision D-3) | P3 | Update now / Later / Skip version; download verified; never blocks use |

### 4.3 Cloud (CLOUD)

| ID | Feature | Pri | Acceptance summary |
|---|---|---|---|
| CLOUD-001 | Add account via official OAuth (PKCE) or provider login flow; multiple accounts per provider | P1 | No embedded client secret; tokens in encrypted storage only; account label editable |
| CLOUD-002 | Native cloud browsing with pagination, breadcrumbs, sort where supported | P1 | Large folders page without loading all; stale listing marked with refresh |
| CLOUD-003 | Remote create folder, rename, delete/trash, restore where supported | P1 | Capability-gated; trash vs permanent wording matches provider behaviour |
| CLOUD-004 | Remote move/copy, server-side where supported, streamed otherwise with data-use note | P1 | UI states which path is used before a large streamed copy |
| CLOUD-005 | Sharing: create/revoke link, invite where API allows | P1 | Link permissions shown exactly as provider reports; revoke works or is explained |
| CLOUD-006 | Quota display (used/total) where API provides it | P1 | Unknown quota shown as unknown, never estimated |
| CLOUD-007 | Offline pinning: download to app cache, keep updated, unpin | P1 | Pinned state survives restart; storage cost shown; stale copy labelled |
| CLOUD-008 | Reauthorization flow when token expires/revoked | P1 | Account shows "needs sign-in", data not deleted; one-tap re-auth |
| CLOUD-009 | Remote search where provider API supports it; local cached search otherwise, labelled | P1 | Results labelled live vs cached; no silent partial results |
| CLOUD-010 | Provider capability gating + honest "not supported by X" explanations | P1 | Matrix in CLOUD.md is source of truth; UI derives from it |
| CLOUD-011 | Google Drive adapter | P1 | Subject to OAuth verification gate (CLOUD.md §4.1) |
| CLOUD-012 | Dropbox adapter | P1 | Subject to production-approval gate |
| CLOUD-013 | OneDrive (Microsoft Graph) adapter | P1 | App registration + scopes per CLOUD.md |
| CLOUD-014 | WebDAV / Nextcloud / ownCloud adapter | P1 | Server URL + credentials/app-password; TLS identity never silently trusted |
| CLOUD-015 | Box adapter | P2 | Only if app-type/licence review passes |
| CLOUD-016 | pCloud adapter | P2 | Official API only |
| CLOUD-017 | S3-compatible adapter (user's own bucket/keys) | P2 | Keys encrypted at rest; no trash/search promised (API has none natively) |
| CLOUD-018 | MEGA adapter | P2 | [!] Licence-gated: only with written/commercial licence clarity |
| CLOUD-019 | TeraBox | P3 | [!] Blocked unless an official public API is verified; no private endpoints |

### 4.4 Transfers (TRANSFER)

| ID | Feature | Pri | Acceptance summary |
|---|---|---|---|
| TRANSFER-001 | Persistent transfer queue surviving process death and reboot | P1 | Jobs resume or restart safely; queue visible from top bar + Transfers screen |
| TRANSFER-002 | Batch and whole-folder transfers with per-item status | P1 | Folder tree recreated; one failure doesn't kill the batch; summary counts exact |
| TRANSFER-003 | Conflict handling at enqueue and at execution (skip/replace/keep both) | P1 | Choice remembered per job optionally; replace is atomic where supported |
| TRANSFER-004 | Retry with exponential backoff; resumable upload/download where supported | P1 | Resume uses provider session/range; non-resumable restart is stated in history |
| TRANSFER-005 | Pause / resume / cancel per job and all | P1 | Cancel cleans partials or marks them; pause survives restart |
| TRANSFER-006 | Cross-provider transfer (cloud→cloud, cloud→network) via device streaming | P1 | Data-usage warning on metered; server-side copy used when same provider |
| TRANSFER-007 | Wi-Fi-only / metered-network policy, charging-only option | P1 | Policy enforced on network change mid-job; override per job |
| TRANSFER-008 | Progress, speed, ETA, notifications, history with errors | P1 | Notification actions pause/cancel; history keeps failure reason in plain words |
| TRANSFER-009 | Integrity verification (size, provider checksum/hash where available) | P1 | Mismatch = job failed, source kept; verification level shown |
| TRANSFER-010 | Move safety: source deleted only after verified destination | P1 | Kill app mid-move → source intact or destination complete, never neither |
| TRANSFER-011 | Low-storage pre-check and mid-transfer handling | P1 | Pre-check warns with numbers; ENOSPC fails cleanly, partial marked |

### 4.5 Storage analysis (STORAGE)

| ID | Feature | Pri | Acceptance summary |
|---|---|---|---|
| STORAGE-001 | Volume summary: total/used/free per volume, honest unknown/inaccessible portion | P0/P2 full | Numbers from StatFs/StorageStatsManager; inaccessible shown as its own segment |
| STORAGE-002 | Category breakdown (images/video/audio/docs/apps/other) | P2 | Categories sum-check against used; "other/unknown" explicit |
| STORAGE-003 | Interactive treemap, size-proportional, drill-down + breadcrumbs | P2 | Area ∝ size; tap drills; long-press actions; smooth on 10k-node tree (capped) |
| STORAGE-004 | Largest files and largest folders lists | P2 | Real scan results with path, size, date; actions open/delete via confirm |
| STORAGE-005 | Old downloads, empty folders, large APKs/archives finder | P2 | Age threshold adjustable; empty = truly empty (hidden files counted) |
| STORAGE-006 | Duplicate finder: size → partial hash → full hash confirmation | P2 | Never auto-deletes; groups show paths/dates; keep-one helper only preselects |
| STORAGE-007 | Scan progress, cancel, last-scan time, incremental rescan | P2 | Cancel stops promptly; partial results labelled partial |
| STORAGE-008 | Cleanup actions from analysis (delete/trash/move) with confirm + freed-space result | P2 | Freed bytes measured after, not promised before |
| STORAGE-009 | Accessible list alternative to treemap with same data | P2 | Same drill-down via list; TalkBack navigable |

### 4.6 Previews (PREVIEW)

| ID | Feature | Pri | Acceptance summary |
|---|---|---|---|
| PREVIEW-001 | Image viewer: zoom, swipe between folder images, share, details | P0 | Original resolution zoom; EXIF orientation honoured; GIF animation where decodable |
| PREVIEW-002 | Video/audio player (Media3): seek, speed, PiP for video, background audio | P0/P2 PiP | Resume position remembered; unsupported codec error is honest |
| PREVIEW-003 | PDF viewer: page render, zoom, page jump, text search if feasible | P0 | Large PDFs page without OOM; password PDFs ask or explain |
| PREVIEW-004 | Text/code editor: view, edit, safe save (temp + rename), encoding detect | P0 | Unsaved-changes guard; large files open read-only paged; no silent truncation |
| PREVIEW-005 | JSON/XML/CSV structured view (pretty, table for CSV) | P2 | Malformed input shows raw + error position |
| PREVIEW-006 | APK metadata: name, package, version, icon, permissions, signer summary | P2 | Parsed without installing; install action hands to system installer |
| PREVIEW-007 | ZIP create / browse / extract (browse before extract) | P2 | Zip-slip protected; extraction limits enforced; progress + cancel |
| PREVIEW-008 | TAR/GZIP, 7z, RAR evaluation; password archives | P2 | Only formats with clean licence ship; RAR create never; limits stated |
| PREVIEW-009 | External open-with for office/unknown formats | P0 | Correct MIME + URI grants; "no app found" state with store search optional |

### 4.7 Network (NETWORK)

| ID | Feature | Pri | Acceptance summary |
|---|---|---|---|
| NETWORK-001 | SMB shares: discover/manual, browse, file ops | P2 | SMB2/3 only; guest + credential auth; signing/encryption per library support, stated |
| NETWORK-002 | SFTP: password + key auth, host-key verification | P2 | Unknown/changed host key blocks with fingerprint dialog; never silent trust |
| NETWORK-003 | WebDAV/Nextcloud as network place (shared engine with CLOUD-014) | P1 | Same adapter, listed under Cloud or Network per user choice |
| NETWORK-004 | FTP/FTPS (optional) | P3 | FTPS cert verified; plain FTP warns credentials are cleartext |
| NETWORK-005 | Saved connections, credential storage, reconnect | P2 | Credentials encrypted; offline server shows error state, not hang |
| NETWORK-006 | LAN discovery (mDNS/SMB browse) where permitted | P3 | Discovery optional, manual entry always available |

### 4.8 Vault (VAULT)

| ID | Feature | Pri | Acceptance summary |
|---|---|---|---|
| VAULT-001 | Private vault: authenticated encryption, Keystore-backed key, biometric/device-credential unlock | P2 | Wrong credential reveals nothing; file names encrypted too |
| VAULT-002 | Import (move/copy in, verified) and export (decrypt out) | P2 | Import verifies before optionally deleting original; export warns plaintext |
| VAULT-003 | Auto-lock, lock on background, recovery limits, uninstall warning | P2 | No recovery backdoor; warnings shown at setup in plain words |

### 4.9 Sync (SYNC)

| ID | Feature | Pri | Acceptance summary |
|---|---|---|---|
| SYNC-001 | One-way backup (local→cloud/network) and download (remote→local) profiles | P2 | Preview before first run; deletion propagation OFF by default |
| SYNC-002 | Two-way sync with version tracking and conflict detection | P2 | Both-changed = conflict, never silent overwrite; keep-both option |
| SYNC-003 | Sync preview/dry-run and per-run report | P2 | Dry-run lists exact planned ops; report matches what happened |
| SYNC-004 | Scheduled sync subject to OS background limits | P2 | Schedule labelled best-effort; WorkManager constraints honoured |

### 4.10 Search (SEARCH)

| ID | Feature | Pri | Acceptance summary |
|---|---|---|---|
| SEARCH-001 | Global search across local + accounts, results labelled live/cached/indexed | P0 local, P1 cloud | Typing doesn't block UI; partial-source failures shown per source |
| SEARCH-002 | Filters: name, extension, type, size range, date range, location, provider, tags | P2 | Filters combine; clear-all; result count exact or "at least N" |
| SEARCH-003 | Incremental local index, no full scan on startup | P2 | Index updates on observed changes; index size capped + clearable |
| SEARCH-004 | Saved searches and user tags on files/folders | P2 | Tags survive rename/move where identity trackable; orphan tags cleaned |

### 4.11 Settings, security, system (SETTINGS / SEC)

| ID | Feature | Pri | Acceptance summary |
|---|---|---|---|
| SETTINGS-001 | Appearance + browsing defaults (theme, view, sort, hidden, thumbnails) | P0 | Every control works and persists; mirrors in-context controls, one state |
| SETTINGS-002 | Accounts, permissions, storage locations management | P0 | Revoke/remove paths exist; permission states accurate |
| SETTINGS-003 | Transfer, cache, privacy controls (cache size/clear, telemetry off/none) | P1 | Cache clear frees measured bytes; no telemetry by default |
| SETTINGS-004 | About: version, licences, privacy policy, open-source credits | P0 | Licence texts bundled for every shipped library |
| SEC-001 | OAuth + token/credential storage encrypted, Keystore-backed | P1 | No plaintext tokens in Room/logs/backups (SECURITY.md) |
| SEC-002 | TLS verification everywhere; self-signed only via explicit fingerprint pin | P1 | Invalid cert blocks with details; no "trust all" toggle |
| SEC-003 | Backup exclusions: tokens, vault keys, credentials never in Auto Backup | P0 | backup_rules/data_extraction_rules verified by test |
| SEC-004 | Archive safety: traversal + decompression-bomb limits | P2 | Malicious fixture archives rejected safely (TESTING.md) |
| SEC-005 | Safe sharing: scoped URI grants, no world-readable files | P0 | Grants revoked appropriately; FLAG_GRANT_* only as needed |

## 5. User stories (representative)

- As a phone-only user, I open Downloads, sort by size, delete the three
  biggest old installers after seeing exactly what they are. (LOCAL-011/015,
  STORAGE-004)
- As a user with two Google accounts and a Dropbox, I move a folder from
  Drive A to Dropbox overnight on Wi-Fi and see in the morning that it
  finished, or exactly which file failed and why. (CLOUD-001, TRANSFER-001/006)
- As a user freeing space, I see a treemap where one chat-app media folder is
  half my storage, drill in, and delete old videos — and the app tells me
  what it could not inspect instead of pretending. (STORAGE-001/003)
- As a privacy-conscious user, I put documents in the vault, and if I forget
  the credential I was warned there is no recovery. (VAULT-001/003)
- As a user with an SD card, I copy photos to it; pulling the card mid-copy
  fails that job cleanly and my originals are untouched. (LOCAL-003,
  TRANSFER-010)

## 6. Scope by step (gated — see ROADMAP.md)

- Step 1 (this): documentation only. **Stop for approval.**
- Step 2: P0 local manager + previews basics + settings. Offline-verified.
- Step 3: P1 cloud (Drive/Dropbox/OneDrive/WebDAV) + transfer queue.
- Step 4: P2 storage analysis, archives, network, dual-pane, batch rename,
  vault, sync — split into tested milestones.
- Step 5: hardening, accessibility, performance, release prep. No public
  publication without explicit approval.

## 7. Hard limitations (stated in-app, not buried)

- Other apps' private internal storage is unreachable. `Android/data` and
  `Android/obb` of other apps are restricted by Android even with all-files
  access (STORAGE.md). FileSpace shows these as inaccessible, not empty.
- All-files access (`MANAGE_EXTERNAL_STORAGE`) is Play-policy gated:
  file managers are an eligible category but require a declaration form and
  review; approval is not guaranteed (STORAGE.md §5). The app must remain
  fully useful via SAF/MediaStore if it is refused or not requested.
- Cloud features depend on each provider's official API, app registration
  and review gates (CLOUD.md). TeraBox has no verified official API → not
  promised. MEGA is licence-gated.
- Cross-cloud transfers stream through the phone: they cost the user's data
  and battery; there is no server doing it for them.
- Background work is OS-limited (WorkManager/FGS timeouts, TRANSFERS.md §7);
  "sync at exactly 02:00" is best-effort, labelled as such.
- Vault data is unrecoverable without the credential, and uninstalling
  deletes it. Both warnings are shown before first use.

## 8. Assumptions

- A-1 Working name FileSpace; final name/package decided before Step 2 (D-1/D-2).
- A-2 minSdk 26, targetSdk 36 (ARCHITECTURE.md §2) unless user decides else.
- A-3 Distribution undecided: Play vs GitHub APK vs both (D-3) — this changes
  all-files-access strategy, update mechanism and signing.
- A-4 No backend server of ours; all provider calls go phone→provider.
- A-5 No ads/analytics in scope until user decides (D-6); default none.

## 9. Decisions (locked by user 2026-12-25, defaults approved)

D-1 Name **FileSpace**. D-2 Package `com.arybishal.filespace`.
D-3 Distribution **GitHub APK + in-app update** (Play later).
D-4 Dedicated signing key, private backup in `arybishal/App-Keystores`
under `FileSpace/`, same key every update. D-5 Cloud order
WebDAV → Dropbox → OneDrive → Drive (Step 3). D-6 **No ads, no telemetry.**
D-7 All-files access optional in-app (explanatory Settings flow);
app fully useful via SAF/MediaStore without it. D-8 minSdk **26**.
