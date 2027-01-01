# FileSpace — Changelog

Dated, verified changes only. Planned work lives in TASK.md/ROADMAP.md.

## 2027-01-01 (v0.4.3, skills comparison P1+P2 implement)
- Motion tokens (Motion.kt): one duration/easing/spring set,
  entrances ease-out <300ms, exits faster, press scale 0.97 on
  pointer-down (glass/viewer buttons), item animation capped
  at 500 items, no duration literals outside Motion.kt.
- Reduced motion + Reduce transparency Settings toggles
  (transparency off-path = near-opaque frostier surfaces).
- Layout shift: skeleton rows for Gallery/Cloud loading,
  tabular numbers (tnum) in typography, scroll-edge fade on
  Browse/Recent lists, typography tracking tokens.
- Hitboxes >=48dp everywhere compact buttons live (visual
  stays 34-40dp): CompactGlassIconButton, viewer buttons,
  photo/video editor icon buttons.
- Worst-case: safeDisplayName strips bidi/zero-width controls
  (emoji/Nepali/RTL kept), formatCount compact badges,
  MotionTest worst-case suite; date single helper
  formatDateLong for viewer surfaces.
- Anchored menus grow from trigger (scale 0.95+fade, origin
  top-end) for Browse/Cloud/VideoEditor more-menus; toast
  unify: one snackbar host, new message replaces current.
- Glass stacking audit: sheets DialogAlpha near-opaque over
  glass bars, viewer buttons dark scrim over bright photos;
  Glass.kt kit tokens unchanged (exact-copy lock).

## 2026-12-30 (v0.4.2, PDF/doc fullscreen + editor redesign + Storage Manager + logo Option 3)
- PDF compact glass control bar: page pill tap-jump, prev/next
  38dp icons, - 100% + (tap % resets), fit width, fullscreen.
  All document viewers (PDF/DOCX/XLSX/PPTX/CSV/RTF/HTML/TXT):
  fullscreen reading hides top/bottom/system bars, tap exit +
  Back exits, pinch zoom kept. Compact preview top bar (16sp
  2-line title) + compact bottom action bar.
- Photo editor professional redesign: dark-grey glass gradient
  (not pure black), large photo pinch/double-tap zoom, hold
  compare, undo/redo, one tool + one slider at a time with
  value/reset, filter thumbnails, crop ratios/rotate/flip/
  straighten, text/emoji/colour/size, hue/tint/fade/vignette/
  grain, histogram, save copy/replace JPG/PNG/WebP + resize.
- BG remover real offline plain-background flood-fill
  (tolerance/feather, transparent PNG, white/black/colour/blur
  replace), honestly not AI; ML Kit subject (~5MB Play
  Services one-time) / U2Netp 4.57MB Apache-2.0 + ONNX runtime
  not in mirror, noted in-app. Perspective/AI erase/upscale
  honest unavailable.
- Storage Manager: internal/SD/USB-OTG volumes used/free/total
  bars, tap browse, app-label rename persisted (volume rename
  not allowed by Android), external format strong confirm ->
  system settings (no fake/internal format), eject guidance.
- Logo Option 3 (two-tone yellow folder): adaptive vector,
  monochrome, legacy PNGs all densities + round; launch audit
  aapt2 verified, manifest/splash unchanged.
- Tests 165 run / 2 skipped / 0 fail; same signing key;
  phone launch UNVERIFIED; parent holds publish for user final.

## 2026-12-30 (v0.4.1, immersive viewer + document viewers)
- Photo/video viewer 25-issue fix: full-bleed black (no white
  bands), compact glass top overlay, small counter/slideshow/info,
  side chevrons removed (swipe only), right rail replaced by
  bottom glass bar Edit/Share/Delete/Favorite/More, tap toggles
  chrome, video seek above the bar.
- In-app document viewers: DOCX/XLSX/PPTX (own OOXML ZIP+XML
  parser, no library in offline mirror), CSV/RTF/HTML/TXT/MD,
  pinch-zoom, sheet/slide navigation, search highlight; PDF
  prev/next/jump + per-page pinch zoom; legacy DOC/XLS/PPT
  honest unsupported (Open with route).
- Tests 165 run / 2 skipped / 0 fail; same signing key;
  phone launch UNVERIFIED.

## 2026-12-30 (v0.4.0, master checklist big update)
- Selection: invert, rotation-saveable, batch rename (pattern/preview/
  collision check), hide/unhide with warning, undo-delete snackbar.
- Search size/date/hidden filters; pull-to-refresh Browser/Recent/
  Gallery; live USB/SD mount/unmount refresh; home-screen shortcut;
  per-folder view/sort verified wired; NTFS/safely-remove guidance.
- Gallery Timeline tab, slideshow, animated GIF, EXIF viewer +
  strip-location share; video resume + sidecar SRT subtitles;
  audio background foreground service + focus + notification;
  APK info sheet (package/version/permissions) before install.
- Archives TAR/TAR.GZ/GZ browse+extract (slip-safe); RAR/7z honest
  unsupported. FAT32 4GB message. Ops foreground service + pause.
- Vault (AES-GCM AndroidKeyStore, add/export/delete) + app lock
  (PIN PBKDF2 / device credential, FLAG_SECURE while locked).
- Dual pane browser with copy-across; Nepali language toggle
  (61 strings, tabs/settings); bin retention 7/14/30/90/keep.
- Code 17, same key, tests 158/2 skipped/0 fail, lint NOT RUN
  (mirror), phone UNVERIFIED. Reports APPFULLTEST-v0.4.0.md,
  MASTER-CHECKLIST-AUDIT.md updated. GitHub: parent publishes.

## 2026-12-30 (v0.3.5, Gallery video + rail + appfulltest fixes)
- Gallery pager video: only settled page owns VideoView (autoplay,
  tap play/pause, own seek); neighbours thumbnail+play badge;
  MediaController removed (consumed swipes).
- Right vertical glass rail Edit/Share/Delete/Favorite + top-right
  menu in photo/video viewer; bottom action bar removed there,
  bottom navigation + video seek stay. Edit on video = trim editor.
- Dead VideoEditor More button fixed (Reset trim / Mute export).
- Updater refuses non-GitHub APK URLs (https host allowlist, tested).
- APPFULLTEST-v0.3.4.md + MASTER-CHECKLIST-AUDIT.md reports.
  Code 16, same key, tests 135/2 skipped/0 fail, lint NOT RUN
  (mirror deps). Phone UNVERIFIED; GitHub publish pending approval.

## 2026-12-29 (v0.3.4, Movies list + select + swipe + Play Protect)
- DETAILS column layout removed; unified compact row date | items/size,
  name full width, root breadcrumb duplicate gone, chips padded/lighter,
  dotfiles hidden by name, FAB/list clearance, glass top buttons.
- Explicit Select button + selectMode checkboxes/header/bottom bar;
  DETAILS long-press missing was root cause of no selection UI.
- Photo swipe: transformable canPan only zoomed, pager preload 1,
  prev/next chevrons + counter.
- Play Protect guidance in update dialog (More details → Install
  anyway); permissions audited, both sensitive ones needed, kept.
  Code 15, same key, icon unchanged. Phone UNVERIFIED.

## 2026-12-29 (v0.3.3, system-wide select + OTG + icon)
- Multi-select everywhere via shared Selection.kt: Browse root,
  Recent home/all/history, Favorites, Search, Categories, Storage
  largest, Archive entries (extract selected), Cloud batch
  download/delete; Bin/Clean up back-clear + range/select-all.
  Header count/size + front Select all, bottom Share/Copy to/
  Move to/Delete/More, consent-before-delete + bin.
- OTG/USB: Add USB/OTG/SD place (SAF grant once), Copy to/Move to
  destination picker (Internal folders/Download/places, subfolder
  browse) both directions, progress/cancel/conflict, move =
  copy-verify-delete. Removed device = honest unavailable.
- Photo swipe: Favorites/history passed empty siblings (single
  only) fixed; openItem guarantees item in pager.
- Minimalist icon Option 1 (flat yellow folder on white): adaptive
  fg/bg/monochrome + all-density PNGs + round, launch audit.
  Code 14, same signing cert. Phone launch UNVERIFIED.

## 2026-12-27 (v0.3.2, Gallery file-manager parity)
- Gallery Photos/Albums: long-press multi-select, range select
  (long-press second item), select all, album long-press selects
  whole album, front bottom bar Share/Favorite/Delete/More,
  More = Open with/Copy/Move/Add to album/Compress ZIP/Rename/
  Properties/Select all. Same shared dialogs as Browse/Recent:
  consent-before-delete + Recycle Bin, shared rename, compress.
  Favorite = shared bookmark with heart badge on grid.
  Add to album copies to DCIM/<album> keep-both + media scan.
  ItemActionSheet (Recent/Category/Gallery) gained Open with/Move/
  Add to album/Favorite. Code 13, same signing cert.
  Phone selection/actions UNVERIFIED.
- APK tap anywhere (Browse/Recent/Gallery/Search/Downloads) opens
  package installer directly (FileProvider VIEW, install-packages
  permission flow with resume); long-press/overflow still options.

## 2026-12-27 (v0.3.1, Recent rename + ZIP + animations)
- ZIP: tap .zip opens archive viewer (entries/sizes), Extract here /
  Extract to folder (new folder in Download or picker), Compress to
  ZIP from selection/item/folder menus (name dialog, progress/cancel,
  conflict keep-both on extract, no silent overwrite), front extract
  buttons, zip-slip blocked, zip-bomb limits (10k entries / 2 GB /
  100x ratio), password ZIP honest unsupported, MediaStore/Recent
  ZIP extracts to Download/<name>. Tests: slip/bomb/roundtrip.
- Animations everywhere: tab-order slide, folder/preview open+back
  slide/scale, gallery/album/archive item animateItem, editor tool
  panel 200ms switch, selection bars slide, pill/toggle spring —
  incoming-only opaque (no ghost), system animations-off respected,
  exact scroll restore untouched.
- Cause: Recent/Gallery/category items are MediaStore URIs; rename
  sent them to DocumentsContract.renameDocument (SAF only), which
  Android refuses. Now one shared RenameItemDialog everywhere
  (Browse/Recent/Gallery/Search/categories/preview + Rename row in
  the Recent/category action sheet): MediaStore DISPLAY_NAME update,
  system write-consent sheet (createWriteRequest /
  RecoverableSecurityException) with retry when another app owns the
  file, same-folder conflict check, extension-change warning,
  honest error instead of bare "denied", caches refreshed with
  scroll anchors untouched. Code 12, same signing cert.
  Phone rename/consent flow UNVERIFIED.

## 2026-12-27 (v0.3.0, one big update: glass fixes + Gallery + editors)
- All v0.2.0 phone defects fixed (kit v2 R1-R14): single surface
  (shadow 0), near-opaque sheets/dialogs/menus, contrast, drag-slide
  pill, lens bend + specular rim, glass toggles, chip single-line,
  no ghost transition, lock icon removed, Docs real count.
- Gallery tab (Recent|Browse|Gallery small pill), Photos|Albums
  drag segmented, album buckets cover+count, shared swipe viewer
  (photo+video, zoom-aware) + shared photo editor (crop/rotate/flip/
  straighten/adjust/filters/text/auto-enhance/undo/save-copy;
  AI background/erase/upscale labelled one-time model download,
  not in this build).
- Video reference layout + menu order; scissors editor trim+mute
  real muxer export; music/captions/aspect/adjust/filters and Cast
  honest unavailable; Live photo saves frame photo, labelled.
- Code 11, same signing cert as v0.2.0, launch audit done.
  Phone launch/look UNVERIFIED.

## 2026-12-26 (v0.2.0, iPhone Liquid Glass complete)
- User order: iPhone Liquid Glass System (kit
  `design/LiquidGlassKit/`) implemented completely over the locked
  reference layout. Kit tokens unchanged (Surface 0.42, Fallback
  0.78, Card 0.66, Panel 0.72, Chip 0.58, Dialog 0.90, Highlight
  0.35, border 0.55/0.22, blur 10dp, lens 20/28dp, button 4/12/24dp).
- Dependency verdict: kit Backdrop 2.0.2 requires compileSdk 37.2 /
  AGP 9.1+ / Kotlin 2.4 / Compose 1.13 — not in the local mirror and
  far beyond this app's AGP 8.7.3 / Kotlin 2.0.21 / compileSdk 35.
  Same system implemented natively in `Glass.kt` (GraphicsLayer
  content recording + platform RenderEffect vibrancy/blur API 31+,
  AGSL lens refraction API 33+) behind the kit element API, so
  Backdrop can drop in later. No fake blur claimed anywhere.
- Crash-safe topology (grep-audited): glass sibling ABOVE recorded
  content, never inside. Real recorded blur: floating Recent/Browse
  tab pill, folder selection/paste bars, photo/file preview bottom
  pill (max 2/screen). Tint: category tiles, cards, grid cells,
  chips, search field, header icon buttons, breadcrumbs, FAB,
  settings icon boxes, video chrome (VideoView SurfaceView cannot
  be recorded — stated), dialogs/sheets/menus/snackbar/update via
  DialogAlpha colour-scheme containers.
- Settings → Appearance: Liquid Glass on/off (true kill-switch,
  near-opaque fallback) + intensity slider 0.4x-1.6x scaling
  blur/lens, persisted. API <31 or any effect failure = tint.
  Light #FAFAFA / dark+AMOLED #121212 glass, no cream; yellow
  folders/icon Option 1 unchanged; compact/front-actions/scroll
  restore/back policy preserved; tab content gets 112dp bottom
  clearance under the floating pill.
- Tests: GlassTest added (tokens, intensity clamp, blur/lens API
  gates, blur scaling, tint kill-switch) — 123/123 JUnitCore
  (117 + 6). Signed FileSpace-v0.2.0.apk (code 10, 1,605,239 B),
  same cert as v0.1.8 verified, aapt2 badging/icon/manifest
  verified, launch audit done. Phone launch + glass look/smoothness
  UNVERIFIED (no device).

## 2026-12-25 (v0.1.8, Browse menu: FTP / Transfer files / Storage / Clean up)
- Browse/Recent ⋮ menu now matches the user's reference exactly:
  FTP, Transfer files, Storage, Clean up, Settings (rounded card,
  plain compact rows), with Cloud and Recycle Bin kept reachable
  below a divider. Nothing removed.
- FTP (real server, reference screen: back, gear, big title, blue
  Wi-Fi, Wi-Fi status, blue Start pinned bottom): off by default,
  Start only, password always required (user-set stored only as a
  salted hash, or generated per start and shown; anonymous always
  refused), plain-FTP unencrypted warning on screen, running state
  shows ftp://<ip>:<port> + username/password + Stop, stops on Stop,
  on leaving (confirm), and after 15 minutes with no computer
  connected. Root = internal storage (or Download/Documents/DCIM/
  Pictures in gear settings) with canonical containment — "..",
  absolute paths and symlinks cannot escape. LIST/NLST/MLSD/MLST,
  SIZE/MDTM, download, upload (temp file + rename, replace keeps the
  old file until the new one is whole), rename, delete, mkdir/rmdir,
  passive + IP-pinned active data, max 4 clients, read-only toggle,
  port/username/password/root in gear settings. Wi-Fi-off state is
  honest and Start refuses off Wi-Fi. New permission:
  ACCESS_NETWORK_STATE only (normal, no prompt) to detect Wi-Fi;
  INTERNET already existed. Live PC connection UNVERIFIED (sandbox
  intercepts direct TCP, so the loopback wire test assumption-skips
  here and runs on device/CI).
- Transfer files: real Batch B state — in-progress operation with
  progress/speed/ETA + working Cancel, stopped journal from a
  previous process death, and recent finished operations with
  per-item results (persisted app-private history, backup-excluded).
  Honest empty state before any operation.
- Storage: real analyser scan (cancellable, bounded, off main
  thread) — volume total/used/free with animated bar (animations-off
  respected), measured by-type sizes, largest folders (tap to open),
  largest files (tap to preview), inaccessible-folder count stated
  honestly, Recycle Bin size with "still uses storage" wording.
  Step-4 placeholder rows removed.
- Clean up: duplicates (size → partial hash → full SHA-256, keep
  newest shortcut), large files 100 MB+, old APKs 30+ days, empty
  folders, FileSpace's own cache with freed-after number. Review-
  first checkboxes, space-to-free total before, delete goes to the
  Recycle Bin with the usual confirmation (space freed when the bin
  is emptied — stated, not faked). No fake junk, other apps' caches
  untouched. Scans cancellable/bounded.
- Tests: FtpTest + AnalyzerTest added (containment incl. symlink,
  auth/anonymous refusal, parsing, config validation, duplicates/
  old-APK/empty/kinds, bin exclusion, cancellation, history codec)
  — 117/117 JUnitCore (106 + 11 new; 2 FTP wire tests
  assumption-skipped in this sandbox, see above). Signed
  FileSpace-v0.1.8.apk (code 9, 1,608,503 B), same cert as v0.1.7,
  icon Option 1 unchanged, one new normal permission (above).
  Phone launch + live FTP UNVERIFIED.

## 2026-12-25 (v0.1.7, Batch D — memory/perf + one-handed front actions)
- Memory/perf: text preview streams only the first 2 MB (never the
  whole file); image preview decodes sampled near display size
  (2x zoom headroom, 2560px cap, bounds first); thumbnails sampled
  to tile size with a bounded LRU bitmap cache (1/8 heap, 4-32 MB);
  PDF renders page-by-page on demand (max 5 cached page bitmaps,
  evicted pages recycled, renderer closed on leave) instead of up
  to 100 held bitmaps; folder listing is progressive (400-item
  chunks stream in sorted with a loading count, cached lists stay
  untouched until refresh completes so exact scroll restore holds)
  and child counts fill lazily afterwards (skipped over 500
  subfolders, honest "Folder" label); AppState listing/scroll/stack
  caches are bounded LRU (entry + total-item caps) and shed on
  onTrimMemory/onLowMemory; search cancellation is wired into the
  IO walk + media scan (typing/leaving really stops it), other
  scans (category/recent/storage/browse counts/folder size/hash)
  are cancellable; PROPFIND/update/trash-index/journal/mounts reads
  are bounded; VideoView stops on release; folder sizes cached
  (mtime + 60s TTL, invalidated after every mutation).
- System animations-off respected: NavMotion, selection/paste bar
  slide-in and tile press become instant when animator duration
  scale is 0.
- Photo preview matches the user's reference exactly: white
  (theme) background, back top-left, centred date + grey time, no
  filename on top, swipe pager + pinch zoom, bottom Send / Edit /
  Delete / More. Edit = external editor (ACTION_EDIT + grants,
  honest no-editor message). More popup anchored bottom-right:
  Add/Remove favorites (persisted bookmarks, shown in Recent +
  Browse Favorites), Set as wallpaper (system crop/chooser),
  View in Gallery, Open in another app, Details (name/path/size/
  dates/type/dimensions), then Rename/Copy/Move. Delete keeps the
  Recycle Bin confirmation (now with total size) and returns to
  the list at its exact scroll position; deleted/renamed rows are
  purged from listing caches so nothing stale flashes.
- Video preview matches the user's reference: back + rotate
  top-right (orientation toggle, position preserved), tap
  play/pause, filmstrip thumbnail scrubber (12 bounded frames off
  main thread, drag/tap seek, position indicator, seek-bar
  fallback), current/total time, bottom volume/mute, large
  pause/play, More. More = Additional settings sheet: Loop one
  toggle, Playback speed 0.5/0.75/1/1.25/1.5/2x (both real,
  session-remembered), Close, plus Send/Delete/Details/Open in
  another app/Add to favorites.
- One-handed front actions elsewhere: selection actions moved to
  a bottom bar (Copy/Move/Share/Delete/More, count visible,
  Select all + Rename in More); paste is a bottom Paste here/
  Cancel bar (breadcrumb/overflow/new-sheet duplicates removed);
  audio/PDF/text/unknown preview bottom Info/Share/Rename/
  Open with/Delete; Recycle Bin Empty bin (+ size) and selection
  Restore/Select all/Clear/Delete at the bottom; Cloud Add
  account + connect button pinned bottom; remote Upload/New
  folder/Refresh bottom; Search Clear/Cancel search above the
  keyboard; Storage Recycle Bin/Clear cache and Settings
  Updates/Add cloud/Recycle Bin bottom bars. Browse/Recent
  reference header (search/tune/more) unchanged; no swipe
  actions (accidental-delete risk, row chevron + sheets stay).
- Tests: PerfTest added (bounded read incl. probe-byte limit,
  sample maths, cache bounds/LRU, chunk listing + lazy counts,
  cancellation seams, folder-size cache, animations-off) —
  count in TASK.md/QA evidence. Signed FileSpace-v0.1.7.apk
  (code 8), same key, no new permission/SDK/network, icon
  Option 1 unchanged. Phone launch + one-handed feel UNVERIFIED.

## 2026-12-25 (v0.1.6, Batch C — security hardening)
- WebDAV credential pinning: every request URL (including
  server-supplied PROPFIND hrefs and the MOVE Destination) must stay
  on the account's exact https origin (scheme + host + effective
  port) before the Basic-auth header is attached. Other-host hrefs,
  http downgrades, different ports, protocol-relative host changes
  and embedded credentials are refused with an honest error naming
  that the password was not sent. Plain http:// server URLs are
  refused in the Add-account UI and in the client (no localhost
  exception); an old http account fails with a clear re-add message.
- Untrusted-name sanitisation: single `safeChildName` (path
  components stripped, control/FAT-invalid chars replaced, reserved
  names prefixed, 255-byte cap) + `safeChildFile` canonical
  containment, applied to server/SAF/picker names in copy target
  names, trash stored names + SAF tree copy + restore, cloud
  download/upload/rename names, SAF create/rename choke point, and
  low-level temp writers (traversal targets refused). Sanitised
  collisions are deduped keep-both, never overwritten.
- Backup exclusion fixed: `shared_prefs/filespace_cloud.xml`
  (credentials + account metadata) excluded from Auto Backup,
  cloud backup and device transfer. Policy decision: settings/
  bookmarks/recents/searches/SAF places live in one mixed prefs
  file, so `filespace_settings.xml` is excluded whole too (settings
  re-chosen, cloud accounts re-added on a new phone); journal,
  update downloads and the Recycle Bin also excluded. The old
  ineffective `datastore/` exclusion is gone.
- FileProvider narrowed: cache root removed, internal/external
  app-files roots limited to `updates/` (journal, cloud temps and
  Recycle Bin are not shareable). `external-path "."` remains —
  required to share/open the user's own files anywhere in primary
  shared storage; per-URI read grants only, provider not exported,
  no root-path (SD/USB share via SAF content URIs).
- Release build fails loudly without the dedicated keystore (no
  debug-signing fallback; verified in a keystore-less copy, debug
  variant unaffected).
- Main-thread IO fixed: paste decisions + existing-names on IO,
  places computed on IO and cached (composition is a cache read),
  cloud account + password loaded on IO, bin directory resolved
  once on IO instead of per bin row, upload picker query on IO.
- Exported-component audit: only MainActivity (launcher) exported
  in app code; FileProvider not exported; no PendingIntent, no
  services. Merged manifest also carries AndroidX
  ProfileInstallReceiver (exported, DUMP-permission protected).
- Batch A leftovers closed: cloud download writes via temp +
  rename with size verify; Downloads save sanitises the name,
  deletes the pending MediaStore row on failure (API 29+), and
  pre-29 uses temp+rename keep-both instead of silent overwrite;
  trash SAF restore uses temp document/folder + rename, deletes a
  replace target only after the restored copy is complete, and
  cleans partial temps (bin copy kept on failure).
- Tests 94/94 (78 + 16 new SecurityTest: href pinning same/other
  host, http downgrade, port, sanitisation traversal, containment
  in temp folders, backup/provider XML). Signed
  FileSpace-v0.1.6.apk (code 7), same certificate as v0.1.5,
  permissions identical, icon unchanged Option 1. Phone launch +
  live-server UNVERIFIED.

## 2026-12-25 (v0.1.5, Batch B — operation engine)
- Real progress dialog for copy/move/delete/trash/restore/permanent
  bin delete: bytes done/total, %, speed, ETA, items done/remaining,
  current item. Cancel actually stops between and within files
  (Batch A cancel seam), cleans temp partials, keeps sources and old
  destinations; cancelled folder deletes report partial honestly.
  One operation at a time. Compose haptics on long-press/delete/
  cancel — no VIBRATE permission, no sounds.
- Per-item summary report dialog (done/skipped/failed/cancelled/
  unknown with reasons + notes) whenever anything needs explaining;
  clean runs keep a one-line snackbar. One failure never aborts the
  batch.
- Modified dates preserved where the filesystem allows: path
  copy/move (files + folder trees), trash move/restore, cloud
  download (MediaStore DATE_MODIFIED / path stamp). SAF destinations
  cannot set dates through the picker — stated in the report notes.
- MediaStore scan after path copy/move/rename/delete/trash/restore/
  create (and pre-API-29 cloud download) so galleries/Recent stay
  correct; temp partials and the Recycle Bin are never scanned.
- Process-death journal in app-private storage (backup-excluded):
  planned/in-progress items recorded before and during the operation;
  on next launch an unfinished journal shows a clear stopped report
  (done/failed/unknown/never-started), temp partials in destination
  folders are removed and named, replace-backup leftovers are named
  and kept. Decision: in-app engine + journal, NO foreground service
  and no new permission (FGS would need FOREGROUND_SERVICE/dataSync
  limits + a persistent notification; WorkManager a new dependency).
  Long ops therefore still stop if Android kills the app — now
  reported, never silent.
- Cross-volume move copy-verify-delete confirmed: destination exists
  + exact size verified before source deletion (path and SAF file;
  SAF folder verified per child); mismatch keeps the source.
- Trash index hardened: index entry saved BEFORE the move (rolled
  back on failure), launch/bin-open orphan scan adopts bin files
  with no index entry (restore falls back to Download), permanent
  delete removes files before index save so deleted items never
  resurrect.
- Tests 78/78 (61 + 17 new OperationsTest, temp folders only).
  Signed FileSpace-v0.1.5.apk (code 6), same certificate as v0.1.4,
  permissions identical, icon unchanged Option 1. Phone launch
  UNVERIFIED.

## 2026-12-25 (v0.1.4, Batch A — stop data loss in copy/move)
- Folder into itself/descendant blocked in paste UI and engine
  (canonical path check; SAF document-id check where ids are
  path-like). Move into the same folder is a no-op; copy into the
  same folder auto keep-both — an item never replaces itself.
- Temp-file + rename writes for path destinations (files and whole
  folder trees); SAF destinations create a temp document, verify,
  then rename where the provider supports it — if rename is refused
  the completed temp copy is kept and named in the result, never
  deleted. Replace swaps via backup rename: the old destination is
  never deleted before the new copy is complete and size-verified,
  and is restored if the swap fails. Partial temp files/trees are
  cleaned on failure and cancel.
- Free-space pre-check before paste (StatFs for path destinations,
  folder totals computed; SAF free space unknown and reported as
  unchecked, never invented). Same-filesystem moves rename instead
  of copying. FAT32 4 GB guard where the filesystem type is
  detectable (/proc/mounts); FAT invalid characters, trailing
  dot/space, reserved names and 255-byte name limit enforced for
  create/rename/copy targets; case-only rename via temp name.
- A failed child inside a folder copy fails the whole item, removes
  the partial temp tree, keeps any old destination intact and names
  the failed child — no silent partial success.
- Tests 61/61 (35 existing + 26 new SafeCopyTest, destructive cases
  in JUnit TemporaryFolder only; JUnitCore route). Signed
  FileSpace-v0.1.4.apk (code 5), same certificate as v0.1.3,
  permissions identical, icon unchanged Option 1. Phone launch
  UNVERIFIED. Still open from audit: trash/cloud-download writes
  (not Batch A scope), progress/cancel UI + journal (Batch B).

## 2026-12-25 (v0.1.3, user phone-test fixes 3)
- Equal compact Type tiles: Docs/Images/Videos/Music (and expanded
  Downloads/APKs/Archives/Large) are a true 2-column grid — every
  tile fills its column, exactly 64dp tall, 36dp icon square, count
  line always reserved so Docs matches the others. Root cause:
  card sized to content inside a weighted Box. Tile press ripple +
  subtle 0.98 press scale.
- Scroll restore root-cause fix (v0.1.2 still jumped to top on
  phone): Browse/Recent recomposed on return with data=null, so the
  retained LazyListState was clamped by a few placeholder items
  before reload. Listings now cached in AppState (Browse, Recent,
  Recent-all, category, search, folder, remote), screens initialise
  from cache and refresh in place without nulling; explicit scroll
  anchor (item key + pixel offset) recorded/restored on Browse,
  Recent, Recent-all, category, search, folder list/grid, remote.
  Folder/remote navigation stacks persist in AppState, so
  preview -> back returns to the exact deep folder.
- Navigation motion: 240ms slide+fade forward, reverse on back,
  tab crossfade, preview fade+scale, folder open/back inside the
  browser; opaque background (no flash), restored list already in
  place under the animation. Dialogs/sheets keep Material motion.
- Tests 35/35 (JUnitCore; Gradle test executor crashes in this
  environment). Signed FileSpace-v0.1.3.apk (code 4), same
  certificate as v0.1.2. Phone launch UNVERIFIED.

## 2026-12-25 (v0.1.2, user phone-test fixes 2)
- File access asked once at the start: fresh installs get Welcome →
  "Allow file access" (media permission + all-files system settings,
  Skip available); existing installs without all-files access see the
  one-time setup once on first open after update; already-granted
  installs see nothing. Granting auto-dismisses the setup on return
  from system settings. The permanent giant "Android folder access"
  card in Browse is deleted — Browse never shows an access card again
  (grant or skip). Settings keeps permission status rows (On/Off +
  link) and a compact "Add an app folder" row; Browse keeps one
  compact "Add an app folder (Android/data)" line.
- Places/title overlap + clipped button text fixed: opaque header
  background, explicit line heights, all fixed button heights changed
  to heightIn(min=48dp) so text can never clip.
- Scroll restore on back: retained LazyList/LazyGrid state per
  destination (Browse, Recent, category, search, settings, cloud,
  storage, bin, per-folder browser list/grid, remote folders).
  Root cause: no list state was retained, so route pop recreated
  lists at the top. Tapping/selecting never scrolls to top.
- Compact density pass: titles 40sp Bold → 30sp SemiBold, row names
  17sp SemiBold → 15sp Medium, smaller tiles/icons/cards/padding
  across every screen; 48dp touch targets kept.
- Cloud Add account (Step 3 first milestone pulled forward at user
  request): visible "Add cloud account" in Settings + Cloud screen.
  Real WebDAV/Nextcloud/ownCloud connect (PROPFIND test before save),
  password AES-GCM encrypted via AndroidKeyStore, browse/download to
  Downloads/upload/new folder/rename/delete, remove account deletes
  stored password. Nextcloud via app password + remote.php/dav
  discovery; Login Flow v2 not in this build. OneDrive/Dropbox/Google
  Drive shown with exact registration/review needs, no fake login.
  Live server verification UNVERIFIED (no real account tested).
- Launcher icon Option 1 locked by user 2026-12-25 (yellow folder,
  white up-arrow, white background): clean vector adaptive icon +
  monochrome + legacy PNGs mdpi→xxxhdpi (ic_launcher +
  ic_launcher_round), manifest refs verified in APK resources.
- Tests 34/34 (JUnitCore). Signed FileSpace-v0.1.2.apk (code 3),
  same certificate as v0.1.1. Phone launch UNVERIFIED.

## 2026-12-25 (v0.1.1, user phone-test fixes)
- Back navigation fixed: one back press = one step (dialog/sheet →
  selection → parent folder → route → Recent tab → double-press exit).
  Root cause in v0.1.0: only the folder browser had a BackHandler;
  preview/category/search/transfers/settings/tabs fell through to the
  system, which closed the app. Single decideBack policy, unit-tested,
  predictive-back opted in.
- Google Material icons throughout (Material Symbols Rounded via
  material-icons-extended, Apache-2.0), replacing hand-drawn icons.
- Reference UI (user screenshot, supersedes teal direction): white
  background, black/grey text, large bold titles, Type category cards
  (Docs amber / Images purple / Videos purple-blue / Music red),
  yellow folder rows "MM/DD/YYYY | N items" with chevron, two-tab
  bottom bar (Recent / Browse). Cloud/Storage/Settings/Transfers/
  Recycle Bin reachable from the header menu; nothing removed.
- Recent tab: newest device files first (MediaStore DATE_ADDED desc
  across images/videos/audio/downloads/documents), refresh on resume,
  See-all full list, long-press actions. App-opened recents kept as a
  separate "Opened in FileSpace" section.
- Recycle Bin: deletes move to an app bin with original location,
  size and deleted-at recorded; auto-purge after 7 days on launch and
  bin open; restore with conflict handling, permanent delete, empty
  bin, multi-select. Non-trashable items (MediaStore-owned, restricted
  Android/data) keep explicit permanent-delete confirmation stating
  they will NOT go to the bin. Failed trash move leaves file untouched.
- Android folder: all-files access flow in Browse + Settings with
  resume refresh, Android/media browsable where permitted, Android/data
  + Android/obb shown with honest restricted state, SAF per-app-folder
  grant aimed at Android/data saved as a place. Hard limit stated:
  Android blocks other apps' Android/data/obb even with all-files access.
- versionName 0.1.1 / versionCode 2, same package + signing key.

## 2026-12-25 (Step 2, v0.1.0)
- User approved Step 1 with defaults: name FileSpace, package
  `com.arybishal.filespace`, GitHub APK + in-app update, dedicated
  signing key with private backup, no ads/telemetry, minSdk 26.
- Implemented local manager: Home/Files/Cloud/Storage/Settings,
  internal/SD/USB/SAF/category browsing, create/rename/copy/cut/paste/
  delete with conflict dialog (skip/replace/keep-both), multi-select,
  share/open-with, properties + SHA-256, sort/filter/list-grid-details,
  breadcrumbs, bookmarks/recents, hidden toggle, local search,
  image/video/audio/PDF/text previews, onboarding, light/dark/AMOLED/
  dynamic themes, in-app GitHub update check/download/install flow.
  Cloud (Step 3) and treemap/duplicates (Step 4) tabs show honest
  coming-next states; no fake data anywhere.
- Dedicated release keystore generated before first release, kept out
  of the repo. (Correction 2026-12-25: private backup was NOT completed;
  key exists only in local keystore/ — never delete it.)
- Verified: debug + signed release APK build; 11/11 JVM unit tests
  (natural sort, conflicts naming, name validation, size format,
  version compare, search filter, kind detection, release parsing).
  Gradle's test executor crashes in this environment, so tests were
  run directly with JUnitCore. **Phone launch UNVERIFIED** — no device
  attached; compile success is not launch proof.

## 2026-12-25 (Step 1)
- Step 1 blueprint created in `~/workspace/filespace/`: PRODUCT, DESIGN,
  LAYOUT, BUTTONS, COMPONENTS, ARCHITECTURE, DATABASE, STORAGE, CLOUD,
  TRANSFERS, SECURITY, TASK, ROADMAP, TESTING, README, AGENTS, RULES,
  SKILL, CHANGELOG; original prompt pack copied as PROMPTS.md.
- Environment inspected: no prior FileSpace project; JDK 17.0.21.1 +
  Android SDK (platforms 35/37) under `~/workspace/toolchains/`; no device
  attached. No application code written, no dependencies installed, no
  repo created, nothing published.
- Platform/provider claims verified against official documentation
  accessed 2026-12-25 (sources in STORAGE.md, CLOUD.md, ARCHITECTURE.md,
  TRANSFERS.md); unverified items marked `[!]`.
