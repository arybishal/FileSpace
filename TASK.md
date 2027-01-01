# FileSpace — Tasks

Step 1 spec, 2026-12-25. Status: `[ ]` pending · `[~]` in progress · `[x]` verified · `[!]` blocked. Every PRODUCT.md feature ID appears here exactly once as a task; acceptance = PRODUCT.md summary plus the test column. Mock-verified never counts as live-verified (TESTING.md).

## Current state
- **v0.4.3 (code 20, 2027-01-01):** skills comparison P1+P2
  (motion tokens, reduced motion/transparency, skeleton,
  tnum, 48dp hitboxes, worst-case names, anchored menus,
  toast unify). Phone UNVERIFIED, parent publishes.
- **v0.4.2 (code 19, 2026-12-30):** PDF/doc compact controls +
  fullscreen reading, editor redesign + BG flood-fill remover,
  Storage Manager, logo Option 3 launch-audited. Tests 165/2/0,
  same cert, phone UNVERIFIED, parent holds publish (user final).
- **v0.4.0 (code 17, 2026-12-30):** master-checklist big update
  (see CHANGELOG). Tests 158/2/0, same key, phone unverified,
  GitHub push/release parent. Remaining: phone acceptance, Play
  decision (targetSdk 36/policy), keystore private backup,
  RAR/7z (no lib), drag-select, cloud OAuth providers.
- **v0.3.5 (code 16, 2026-12-30):** Gallery pager video fix, right
  action rail + top menu, dead-button + updater-host fixes.
  Reports APPFULLTEST-v0.3.4.md, MASTER-CHECKLIST-AUDIT.md.
  Phone unverified; GitHub push/release pending user approval
  (v0.3.4 push approval expired twice, remote still v0.3.3).
- **v0.3.4 (code 15, 2026-12-29):** Movies 16-error list redesign, explicit Select + selectMode, photo swipe gesture fix + chevrons, Play Protect guidance. QA `_qa-evidence/step-02-v034/README.md`. Phone unverified; parent publishes.
- **v0.4.1 (code 18, 2026-12-30):** immersive viewer (black full-bleed, bottom glass bar, no chevrons, tap chrome) + document viewers (own OOXML parser DOCX/XLSX/PPTX, CSV/RTF/HTML, PDF pinch/page nav; legacy OLE honest unsupported). 165 tests, same cert, phone UNVERIFIED, parent publishes. APPFULLTEST-v0.4.1.md.
- **v0.3.3 (code 14, 2026-12-29):** system-wide multi-select parity (shared Selection.kt), OTG/USB Copy to/Move to destination picker, photo swipe from every entry, minimalist icon Option 1. Built+135 tests manual JUnitCore; phone launch unverified; parent publishes. QA `_qa-evidence/step-02-v033/README.md`.
- **Phase:** Step 2 + Step 3 first milestone (WebDAV family) pulled
  into v0.1.2 at user request 2026-12-25. v0.1.2 fixes: access setup
  once at start + Browse card gone forever, Places overlap/clipping,
  scroll restore on back, compact density, Settings/Cloud "Add cloud
  account" (WebDAV/Nextcloud/ownCloud real; OneDrive/Dropbox/Drive
  pending OAuth registration/review), icon Option 1 locked.
- **Last verified build:** FileSpace-v0.3.2.apk (code 13) Gallery parity +
  APK direct installer; previous FileSpace-v0.3.1.apk (code 12) Recent rename
  fix (MediaStore DISPLAY_NAME + write consent, shared dialog);
  previous FileSpace-v0.3.0.apk (code 11, 1,638,007 B),
  tests 123/123 JUnitCore (117 + 6 GlassTest), same cert as v0.1.8,
  aapt2 badging + icon/manifest verified, launch audit done.
  Phone launch + glass look/smoothness + live FTP UNVERIFIED.
  v0.2.0 = iPhone Liquid Glass complete (user order 2026-12-26):
  kit tokens/topology/elements in native Glass.kt (Backdrop 2.0.2
  needs compileSdk 37.2/AGP 9.1+/Kotlin 2.4 — unavailable here;
  RenderEffect blur API 31+ + AGSL lens API 33+ instead, tint
  fallback API<31/glass-off), real blur tab pill + selection/paste
  + preview pill, tint cards/chips/search/dialogs/sheets/menus/
  snackbar/video chrome, Settings glass on/off + intensity
  0.4x-1.6x. Detail: DESIGN.md Liquid Glass supersession.
  v0.1.8 = user reference menu (FTP / Transfer files / Storage /
  Clean up / Settings + Cloud/Recycle Bin below divider): real FTP
  server (off default, password, plain-FTP warning, containment,
  temp+rename uploads, auto-stop), Transfer files from Batch B
  engine/journal/history, Storage analyser, Clean up (duplicates
  size→partial→full hash, large, old APKs, empty folders, own
  cache; review-first to Recycle Bin).
  v0.1.7 = audit Batch D (memory/perf: bounded text/image/PDF/
  thumbnail work, progressive chunked listing + lazy child counts,
  bounded caches + onTrimMemory, search/scan cancellation wired,
  folder-size cache, animations-off respected) + one-handed
  front-actions pass (selection/paste/preview/bin/cloud/search/
  storage/settings bottom bars) + reference photo preview
  (Send/Edit/Delete/More + exact More popup) and video preview
  (rotate, filmstrip scrubber, volume/pause/More, Additional
  settings loop/speed) at user request 2026-12-25.
  v0.1.6 = audit Batch C (security): WebDAV https-origin pinning +
  http refusal, safeChildName/safeChildFile sanitisation +
  containment, backup exclusion for cloud credentials + settings
  prefs (policy in CHANGELOG), FileProvider narrowed (external-path
  breadth documented), release fails without keystore, main-thread
  IO fixes, exported/PendingIntent audit, Batch A leftovers
  (cloud download-to-Downloads, trash SAF restore temp+rename).
  v0.1.5 = audit Batch B (operation engine): real progress +
  working cancel + per-item report dialog, modified-date
  preservation, MediaStore scan after path mutations,
  process-death journal with stopped report on next launch
  (in-app + journal; no FGS/new permission), cross-volume
  copy-verify-delete confirmed, trash index-before-move + orphan
  adoption. Delete/trash/restore share progress/cancel/report.
  v0.1.4 = audit Batch A (stop data loss): folder-into-itself block
  (path + SAF ids), same-folder move no-op / copy keep-both,
  temp-file+rename writes, replace backup-swap (old destination
  never deleted first), free-space pre-check (StatFs; SAF unknown
  reported), folder totals, partial cleanup, FAT32 4 GB guard where
  detectable, FAT name rules + 255-byte limit, case-only rename,
  per-child folder failure named with no partial success.
  v0.1.3: equal compact Type tiles (64dp), scroll-restore root-cause
  fix (listing caches + item-key anchors + persisted folder stacks),
  240ms navigation motion.
- **Blockers:** [!] phone launch/behaviour UNVERIFIED (no device).
  [!] cloud live-server verification needs a real account.
  [!] keystore private backup still incomplete (local keystore/ safe,
  never delete). GitHub v0.1.2 upload/release handled by parent.
- **Next task:** user phone retest of v0.1.8 (FTP from a PC on the
  same Wi-Fi incl. wrong password + Stop, menu vs reference, Clean
  up review→bin, Storage numbers) + v0.1.7 checklist + live WebDAV.
  Audit Batches A-D done; storage/cleaner/FTP-server parts of H/J
  pulled forward at user request 2026-12-25; E (Play) only on user
  choice, F-I remainder on user go.
- Step rows below are `[~]` = implemented + compile/unit verified,
  device verification still owed; `[x]` only after phone evidence.

## Step 1 tasks

- [x] S1: Inspect repo/environment, preserve existing work
- [x] S1: Research official Android/Play/Material docs with sources+dates
- [x] S1: Research official provider APIs, licence/review gates, verdicts
- [x] S1: Write all 19 documents + PROMPTS.md copy
- [x] S1: Cross-check feature IDs ↔ tasks, screens ↔ components, capabilities ↔ claims, permission honesty
- [x] S1: Verify file list/sizes; confirm no application code; stop at approval gate

## Step 2 tasks

| Status | Task | Feature | Acceptance criteria | Test |
|---|---|---|---|---|
| [~] | T-LOCAL-001 Browse shared storage folders (direct path where permitted) | LOCAL-001 | Lists real entries with name/size/date/type; unreadable folders show a permission state, not an empty list | unit + device fixtures |
| [~] | T-LOCAL-002 SAF tree locations: add any folder via system picker, persist grant | LOCAL-002 | Grant survives restart; revoked grant shows re-grant state; multiple trees allowed | unit + device fixtures |
| [~] | T-LOCAL-003 Removable SD card and USB-OTG volumes | LOCAL-003 | Volume appears/disappears live; removal mid-browse shows disconnected state, no crash | unit + device fixtures |
| [~] | T-LOCAL-004 Create folder / new text file; rename single item | LOCAL-004 | Name validation (empty, `/`, duplicates) with inline error; rename preserves extension selection behaviour | unit + device fixtures |
| [~] | T-LOCAL-005 Copy / cut / paste with conflict resolution (skip, replace, keep both, apply-to-all) | LOCAL-005 | Conflict dialog per TRANSFERS.md; keep-both naming `name (1).ext`; no silent overwrite | unit + device fixtures |
| [~] | T-LOCAL-006 Delete: trash where supported, permanent delete with confirm | LOCAL-006 | Trash only offered where platform/provider supports it; permanent delete names count + total size | unit + device fixtures |
| [~] | T-LOCAL-007 Multi-select: long-press, drag/range select, select-all/invert, selection summary | LOCAL-007 | Selection survives rotation; count + total size always visible; back clears selection first | unit + device fixtures |
| [~] | T-LOCAL-009 Share via system sheet; Open with (chooser, remember default per type) | LOCAL-009 | Shares real content URIs with read grant; multi-share supported; no file:// URIs | unit + device fixtures |
| [~] | T-LOCAL-010 Properties sheet (size, dates, type, path/URI, permissions, hash on demand) | LOCAL-010 | Hash computed streaming with progress + cancel; folder size computed cancellably | unit + device fixtures |
| [~] | T-LOCAL-011 Sort (name/size/date/type, asc/desc, folders-first), filter by type, list/grid/details views | LOCAL-011 | Choice persists per folder; natural sort (file2 before file10); views keep scroll position sensibly | unit + device fixtures |
| [~] | T-LOCAL-012 Breadcrumbs, path entry, tabs (multiple folder tabs), back-stack per tab | LOCAL-012 | Breadcrumb tap navigates; tab state survives process death; back moves one step | unit + device fixtures |
| [~] | T-LOCAL-013 Bookmarks/favourites and Recents (files + folders) | LOCAL-013 | Pin/unpin from anywhere; dead bookmarks marked, not crashing; recents capped + clearable | unit + device fixtures |
| [~] | T-LOCAL-014 Hidden files toggle (dotfiles), per-location | LOCAL-014 | Off by default; toggle in Files overflow and Settings, same state | unit + device fixtures |
| [~] | T-LOCAL-015 Quick categories: Images, Videos, Audio, Documents, Downloads, APKs, Archives, Large files | LOCAL-015 | Backed by MediaStore/index with permission states; counts are real or omitted | unit + device fixtures |
| [~] | T-LOCAL-016 Document providers browsing (Downloads, Drive-via-SAF, other apps' providers) | LOCAL-016 | Provider roots listed; capability flags respected; slow providers show loading, not freeze | unit + device fixtures |
| [~] | T-LOCAL-017 Empty-folder and zero-byte handling, Unicode/RTL/emoji names | LOCAL-017 | Names render and sort correctly; zero-byte files operable; no truncation crashes | unit + device fixtures |
| [~] | T-UI-001 Five destinations: Home, Files, Cloud, Storage, Settings; Search + Transfers in top bar | UI-001 | Bottom bar (compact) / rail (medium+) / drawer-rail (expanded); badges for active transfers | Compose UI test + screenshots |
| [~] | T-UI-002 Home dashboard: storage summary, categories, cloud accounts, recents, bookmarks | UI-002 | Every number real or "unknown"; sections hide when empty; no placeholder cards | Compose UI test + screenshots |
| [~] | T-UI-003 Light / dark / system theme + optional AMOLED; dynamic colour opt-in | UI-003 | Tokens per DESIGN.md; AMOLED true-black surfaces; choice persists; no yellowish/cream anywhere | Compose UI test + screenshots |
| [~] | T-UI-005 Action sheet / context menu consistent across local, cloud, network | UI-005 | Same ordering everywhere; unavailable actions explained or hidden per capability | Compose UI test + screenshots |
| [~] | T-UI-006 Loading, empty, error, permission, offline states for every screen | UI-006 | States per LAYOUT.md; retry actions work; skeletons only where layout is predictable | Compose UI test + screenshots |
| [~] | T-UI-007 Accessibility: TalkBack labels, 48dp targets, font scaling, contrast | UI-007 | File rows announce name/type/size/date; treemap has list alternative; tested at 1.3× font | Compose UI test + screenshots |
| [~] | T-UI-008 Edge-to-edge, predictive back, insets, landscape/tablet/foldable layouts | UI-008 | No content under system bars unintentionally; back preview works on API 36 target | Compose UI test + screenshots |
| [~] | T-UI-009 First-run orientation: what the app can/can't access, permission choices, skip | UI-009 | No forced sign-in; each permission explained with skip; revisit in Settings | Compose UI test + screenshots |
| [~] | T-STORAGE-001 Volume summary: total/used/free per volume, honest unknown/inaccessible portion | STORAGE-001 | Numbers from StatFs/StorageStatsManager; inaccessible shown as its own segment | unit + fixture scan on device |
| [~] | T-PREVIEW-001 Image viewer: zoom, swipe between folder images, share, details | PREVIEW-001 | Original resolution zoom; EXIF orientation honoured; GIF animation where decodable | UI test + fixture files on device |
| [~] | T-PREVIEW-002 Video/audio player (Media3): seek, speed, PiP for video, background audio | PREVIEW-002 | Resume position remembered; unsupported codec error is honest | UI test + fixture files on device |
| [~] | T-PREVIEW-003 PDF viewer: page render, zoom, page jump, text search if feasible | PREVIEW-003 | Large PDFs page without OOM; password PDFs ask or explain | UI test + fixture files on device |
| [~] | T-PREVIEW-004 Text/code editor: view, edit, safe save (temp + rename), encoding detect | PREVIEW-004 | Unsaved-changes guard; large files open read-only paged; no silent truncation | UI test + fixture files on device |
| [~] | T-PREVIEW-009 External open-with for office/unknown formats | PREVIEW-009 | Correct MIME + URI grants; "no app found" state with store search optional | UI test + fixture files on device |
| [~] | T-SEARCH-001 Global search across local + accounts, results labelled live/cached/indexed | SEARCH-001 | Typing doesn't block UI; partial-source failures shown per source | unit + index integration |
| [~] | T-SETTINGS-001 Appearance + browsing defaults (theme, view, sort, hidden, thumbnails) | SETTINGS-001 | Every control works and persists; mirrors in-context controls, one state | UI test + persistence |
| [~] | T-SETTINGS-002 Accounts, permissions, storage locations management | SETTINGS-002 | Revoke/remove paths exist; permission states accurate | UI test + persistence |
| [~] | T-SETTINGS-004 About: version, licences, privacy policy, open-source credits | SETTINGS-004 | Licence texts bundled for every shipped library | UI test + persistence |
| [~] | T-SEC-003 Backup exclusions: tokens, vault keys, credentials never in Auto Backup | SEC-003 | backup_rules/data_extraction_rules verified by test | unit + audit checklist |
| [~] | T-SEC-005 Safe sharing: scoped URI grants, no world-readable files | SEC-005 | Grants revoked appropriately; FLAG_GRANT_* only as needed | unit + audit checklist |
## Step 3 tasks

| Status | Task | Feature | Acceptance criteria | Test |
|---|---|---|---|---|
| [ ] | T-CLOUD-001 Add account via official OAuth (PKCE) or provider login flow; multiple accounts per provider | CLOUD-001 | No embedded client secret; tokens in encrypted storage only; account label editable | contract mock + live account [!] until credentials |
| [ ] | T-CLOUD-002 Native cloud browsing with pagination, breadcrumbs, sort where supported | CLOUD-002 | Large folders page without loading all; stale listing marked with refresh | contract mock + live account [!] until credentials |
| [ ] | T-CLOUD-003 Remote create folder, rename, delete/trash, restore where supported | CLOUD-003 | Capability-gated; trash vs permanent wording matches provider behaviour | contract mock + live account [!] until credentials |
| [ ] | T-CLOUD-004 Remote move/copy, server-side where supported, streamed otherwise with data-use note | CLOUD-004 | UI states which path is used before a large streamed copy | contract mock + live account [!] until credentials |
| [ ] | T-CLOUD-005 Sharing: create/revoke link, invite where API allows | CLOUD-005 | Link permissions shown exactly as provider reports; revoke works or is explained | contract mock + live account [!] until credentials |
| [ ] | T-CLOUD-006 Quota display (used/total) where API provides it | CLOUD-006 | Unknown quota shown as unknown, never estimated | contract mock + live account [!] until credentials |
| [ ] | T-CLOUD-007 Offline pinning: download to app cache, keep updated, unpin | CLOUD-007 | Pinned state survives restart; storage cost shown; stale copy labelled | contract mock + live account [!] until credentials |
| [ ] | T-CLOUD-008 Reauthorization flow when token expires/revoked | CLOUD-008 | Account shows "needs sign-in", data not deleted; one-tap re-auth | contract mock + live account [!] until credentials |
| [ ] | T-CLOUD-009 Remote search where provider API supports it; local cached search otherwise, labelled | CLOUD-009 | Results labelled live vs cached; no silent partial results | contract mock + live account [!] until credentials |
| [ ] | T-CLOUD-010 Provider capability gating + honest "not supported by X" explanations | CLOUD-010 | Matrix in CLOUD.md is source of truth; UI derives from it | contract mock + live account [!] until credentials |
| [ ] | T-CLOUD-011 Google Drive adapter | CLOUD-011 | Subject to OAuth verification gate (CLOUD.md §4.1) | contract mock + live account [!] until credentials |
| [ ] | T-CLOUD-012 Dropbox adapter | CLOUD-012 | Subject to production-approval gate | contract mock + live account [!] until credentials |
| [ ] | T-CLOUD-013 OneDrive (Microsoft Graph) adapter | CLOUD-013 | App registration + scopes per CLOUD.md | contract mock + live account [!] until credentials |
| [ ] | T-CLOUD-014 WebDAV / Nextcloud / ownCloud adapter | CLOUD-014 | Server URL + credentials/app-password; TLS identity never silently trusted | contract mock + live account [!] until credentials |
| [ ] | T-TRANSFER-001 Persistent transfer queue surviving process death and reboot | TRANSFER-001 | Jobs resume or restart safely; queue visible from top bar + Transfers screen | failure-injection integration + device |
| [ ] | T-TRANSFER-002 Batch and whole-folder transfers with per-item status | TRANSFER-002 | Folder tree recreated; one failure doesn't kill the batch; summary counts exact | failure-injection integration + device |
| [ ] | T-TRANSFER-003 Conflict handling at enqueue and at execution (skip/replace/keep both) | TRANSFER-003 | Choice remembered per job optionally; replace is atomic where supported | failure-injection integration + device |
| [ ] | T-TRANSFER-004 Retry with exponential backoff; resumable upload/download where supported | TRANSFER-004 | Resume uses provider session/range; non-resumable restart is stated in history | failure-injection integration + device |
| [ ] | T-TRANSFER-005 Pause / resume / cancel per job and all | TRANSFER-005 | Cancel cleans partials or marks them; pause survives restart | failure-injection integration + device |
| [ ] | T-TRANSFER-006 Cross-provider transfer (cloud→cloud, cloud→network) via device streaming | TRANSFER-006 | Data-usage warning on metered; server-side copy used when same provider | failure-injection integration + device |
| [ ] | T-TRANSFER-007 Wi-Fi-only / metered-network policy, charging-only option | TRANSFER-007 | Policy enforced on network change mid-job; override per job | failure-injection integration + device |
| [ ] | T-TRANSFER-008 Progress, speed, ETA, notifications, history with errors | TRANSFER-008 | Notification actions pause/cancel; history keeps failure reason in plain words | failure-injection integration + device |
| [ ] | T-TRANSFER-009 Integrity verification (size, provider checksum/hash where available) | TRANSFER-009 | Mismatch = job failed, source kept; verification level shown | failure-injection integration + device |
| [ ] | T-TRANSFER-010 Move safety: source deleted only after verified destination | TRANSFER-010 | Kill app mid-move → source intact or destination complete, never neither | failure-injection integration + device |
| [ ] | T-TRANSFER-011 Low-storage pre-check and mid-transfer handling | TRANSFER-011 | Pre-check warns with numbers; ENOSPC fails cleanly, partial marked | failure-injection integration + device |
| [ ] | T-NETWORK-003 WebDAV/Nextcloud as network place (shared engine with CLOUD-014) | NETWORK-003 | Same adapter, listed under Cloud or Network per user choice | mock server + live server [!] until available |
| [ ] | T-SETTINGS-003 Transfer, cache, privacy controls (cache size/clear, telemetry off/none) | SETTINGS-003 | Cache clear frees measured bytes; no telemetry by default | UI test + persistence |
| [ ] | T-SEC-001 OAuth + token/credential storage encrypted, Keystore-backed | SEC-001 | No plaintext tokens in Room/logs/backups (SECURITY.md) | unit + audit checklist |
| [ ] | T-SEC-002 TLS verification everywhere; self-signed only via explicit fingerprint pin | SEC-002 | Invalid cert blocks with details; no "trust all" toggle | unit + audit checklist |
## Step 4 tasks

| Status | Task | Feature | Acceptance criteria | Test |
|---|---|---|---|---|
| [ ] | T-LOCAL-008 Batch rename with preview (prefix/suffix, find-replace, numbering, case) | LOCAL-008 | Live preview of every new name; collisions flagged before apply; undo info shown | unit + device fixtures |
| [ ] | T-UI-004 Dual-pane (two folders side by side) on expanded widths; drag between panes where feasible | UI-004 | Independent navigation per pane; copy/move-to-other-pane action; phone gets single pane | Compose UI test + screenshots |
| [ ] | T-CLOUD-015 Box adapter | CLOUD-015 | Only if app-type/licence review passes | contract mock + live account [!] until credentials |
| [ ] | T-CLOUD-016 pCloud adapter | CLOUD-016 | Official API only | contract mock + live account [!] until credentials |
| [ ] | T-CLOUD-017 S3-compatible adapter (user's own bucket/keys) | CLOUD-017 | Keys encrypted at rest; no trash/search promised (API has none natively) | contract mock + live account [!] until credentials |
| [ ] [!] | T-CLOUD-018 MEGA adapter | CLOUD-018 | [!] Licence-gated: only with written/commercial licence clarity | contract mock + live account [!] until credentials |
| [ ] | T-STORAGE-002 Category breakdown (images/video/audio/docs/apps/other) | STORAGE-002 | Categories sum-check against used; "other/unknown" explicit | unit + fixture scan on device |
| [ ] | T-STORAGE-003 Interactive treemap, size-proportional, drill-down + breadcrumbs | STORAGE-003 | Area ∝ size; tap drills; long-press actions; smooth on 10k-node tree (capped) | unit + fixture scan on device |
| [ ] | T-STORAGE-004 Largest files and largest folders lists | STORAGE-004 | Real scan results with path, size, date; actions open/delete via confirm | unit + fixture scan on device |
| [ ] | T-STORAGE-005 Old downloads, empty folders, large APKs/archives finder | STORAGE-005 | Age threshold adjustable; empty = truly empty (hidden files counted) | unit + fixture scan on device |
| [ ] | T-STORAGE-006 Duplicate finder: size → partial hash → full hash confirmation | STORAGE-006 | Never auto-deletes; groups show paths/dates; keep-one helper only preselects | unit + fixture scan on device |
| [ ] | T-STORAGE-007 Scan progress, cancel, last-scan time, incremental rescan | STORAGE-007 | Cancel stops promptly; partial results labelled partial | unit + fixture scan on device |
| [ ] | T-STORAGE-008 Cleanup actions from analysis (delete/trash/move) with confirm + freed-space result | STORAGE-008 | Freed bytes measured after, not promised before | unit + fixture scan on device |
| [ ] | T-STORAGE-009 Accessible list alternative to treemap with same data | STORAGE-009 | Same drill-down via list; TalkBack navigable | unit + fixture scan on device |
| [ ] | T-PREVIEW-005 JSON/XML/CSV structured view (pretty, table for CSV) | PREVIEW-005 | Malformed input shows raw + error position | UI test + fixture files on device |
| [ ] | T-PREVIEW-006 APK metadata: name, package, version, icon, permissions, signer summary | PREVIEW-006 | Parsed without installing; install action hands to system installer | UI test + fixture files on device |
| [ ] | T-PREVIEW-007 ZIP create / browse / extract (browse before extract) | PREVIEW-007 | Zip-slip protected; extraction limits enforced; progress + cancel | UI test + fixture files on device |
| [ ] | T-PREVIEW-008 TAR/GZIP, 7z, RAR evaluation; password archives | PREVIEW-008 | Only formats with clean licence ship; RAR create never; limits stated | UI test + fixture files on device |
| [ ] | T-NETWORK-001 SMB shares: discover/manual, browse, file ops | NETWORK-001 | SMB2/3 only; guest + credential auth; signing/encryption per library support, stated | mock server + live server [!] until available |
| [ ] | T-NETWORK-002 SFTP: password + key auth, host-key verification | NETWORK-002 | Unknown/changed host key blocks with fingerprint dialog; never silent trust | mock server + live server [!] until available |
| [ ] | T-NETWORK-005 Saved connections, credential storage, reconnect | NETWORK-005 | Credentials encrypted; offline server shows error state, not hang | mock server + live server [!] until available |
| [ ] | T-VAULT-001 Private vault: authenticated encryption, Keystore-backed key, biometric/device-credential unlock | VAULT-001 | Wrong credential reveals nothing; file names encrypted too | unit + device biometric |
| [ ] | T-VAULT-002 Import (move/copy in, verified) and export (decrypt out) | VAULT-002 | Import verifies before optionally deleting original; export warns plaintext | unit + device biometric |
| [ ] | T-VAULT-003 Auto-lock, lock on background, recovery limits, uninstall warning | VAULT-003 | No recovery backdoor; warnings shown at setup in plain words | unit + device biometric |
| [ ] | T-SYNC-001 One-way backup (local→cloud/network) and download (remote→local) profiles | SYNC-001 | Preview before first run; deletion propagation OFF by default | merge unit + fake-provider integration |
| [ ] | T-SYNC-002 Two-way sync with version tracking and conflict detection | SYNC-002 | Both-changed = conflict, never silent overwrite; keep-both option | merge unit + fake-provider integration |
| [ ] | T-SYNC-003 Sync preview/dry-run and per-run report | SYNC-003 | Dry-run lists exact planned ops; report matches what happened | merge unit + fake-provider integration |
| [ ] | T-SYNC-004 Scheduled sync subject to OS background limits | SYNC-004 | Schedule labelled best-effort; WorkManager constraints honoured | merge unit + fake-provider integration |
| [ ] | T-SEARCH-002 Filters: name, extension, type, size range, date range, location, provider, tags | SEARCH-002 | Filters combine; clear-all; result count exact or "at least N" | unit + index integration |
| [ ] | T-SEARCH-003 Incremental local index, no full scan on startup | SEARCH-003 | Index updates on observed changes; index size capped + clearable | unit + index integration |
| [ ] | T-SEARCH-004 Saved searches and user tags on files/folders | SEARCH-004 | Tags survive rename/move where identity trackable; orphan tags cleaned | unit + index integration |
| [ ] | T-SEC-004 Archive safety: traversal + decompression-bomb limits | SEC-004 | Malicious fixture archives rejected safely (TESTING.md) | unit + audit checklist |
## Step 5 tasks

| Status | Task | Feature | Acceptance criteria | Test |
|---|---|---|---|---|
| [~] | T-UI-010 In-app update prompt (only if distribution path needs it — decision D-3) | UI-010 | Update now / Later / Skip version; download verified; never blocks use | Compose UI test + screenshots |
| [ ] [!] | T-CLOUD-019 TeraBox | CLOUD-019 | [!] Blocked unless an official public API is verified; no private endpoints | contract mock + live account [!] until credentials |
| [ ] | T-NETWORK-004 FTP/FTPS (optional) | NETWORK-004 | FTPS cert verified; plain FTP warns credentials are cleartext | mock server + live server [!] until available |
| [ ] | T-NETWORK-006 LAN discovery (mDNS/SMB browse) where permitted | NETWORK-006 | Discovery optional, manual entry always available | mock server + live server [!] until available |

## Cross-cutting tasks

- [ ] T-X1 Launch-path audit + cold-launch test every icon/design build (RULES.md 4) — test: device install/update
- [ ] T-X2 Contrast measurement of DESIGN.md token pairs, record values — test: script + TESTING.md evidence
- [ ] T-X3 Dependency licence + 16 KB alignment audit each step — test: licence bundle diff
- [ ] T-X4 Play declarations (all-files form if D-7a, Data Safety) kept current — test: Step 5 audit
- [ ] [!] T-X5 Google OAuth verification / Dropbox production approval — blocked on user accounts + provider review (CLOUD.md)
