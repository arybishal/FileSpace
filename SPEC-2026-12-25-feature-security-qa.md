# Android File Manager: Feature, Security and QA Spec
For the coding agent · 25 December 2026
Instructions for the agent
The app already exists. Audit before you build.
1.  Read the codebase and mark every item below as Done, Partial, Missing or Not applicable, naming the file that proves it.
2.  Send that report and a plan before changing code.
3.  Work in priority order: P0 (data loss, security, store rejection), then P1 (expected by users), then P2 (extras).
4.  Make small changes and add a test for each file operation you touch.
5.  Test destructive operations only on a dedicated test folder, never on real user files.
6.  Do not add a permission, SDK or network call without saying why.
Platform and Play Store rules (P0)
[ ] targetSdk is at least 36 (Android 16). Also test on Android 17 (API 37).
[ ] MANAGE_EXTERNAL_STORAGE is declared only because file management is the core purpose, and the Play Console declaration is complete.
[ ] A screen explains why all-files access is needed before opening system settings.
[ ] The app stays usable, with no crash or loop, if access is denied or later revoked.
[ ] Android 10 and below use the legacy storage permissions correctly.
[ ] SD card and USB OTG work, using the Storage Access Framework where direct paths fail.
[ ] Android/data and Android/obb restrictions are explained to the user, with no exploit-style workarounds.
[ ] REQUEST_INSTALL_PACKAGES and QUERY_ALL_PACKAGES are present only if a shipped feature needs them.
[ ] For LAN features (FTP, SMB) on target 37+, ACCESS_LOCAL_NETWORK is handled and declared to Play.
[ ] Native libraries support 16 KB page sizes.
[ ] Edge-to-edge, predictive back, rotation, tablets and foldables behave correctly.
[ ] Privacy policy and Data safety form match what the app and its SDKs actually do.
File management features
P0: core
[ ] Browse internal storage, SD card and USB, with breadcrumbs
[ ] Create, rename, copy, move, delete, share, open with
[ ] Multi-select, select all, range select
[ ] Trash with restore and auto-empty; permanent delete asks for confirmation
[ ] Conflict dialog: skip, replace, keep both, apply to all
[ ] Progress, speed, remaining count, cancel, and a final success/failure summary
[ ] Sort by name, size, date, type; show or hide hidden files
[ ] Properties: path, size, dates, type, item count
P1: expected
[ ] Search with filters (type, size, date), cancellable
[ ] Categories: images, video, audio, documents, downloads, APKs, archives
[ ] Recent files, favourites and pinned folders
[ ] ZIP create and extract, including password-protected; 7z and RAR extract if licensing allows
[ ] Storage analyser: space by type and folder, largest files
[ ] Cleaner suggestions: duplicates, large files, old APKs, empty folders. Never delete without review.
[ ] Viewers for images, video, audio, text and PDF
[ ] List and grid views, thumbnails, dark mode, remembered view settings
P2: extras
[ ] Tabs or dual pane, drag and drop
[ ] Batch rename with preview
[ ] Encrypted vault
[ ] FTP/SFTP/SMB/WebDAV and cloud storage
[ ] App manager (APK backup, uninstall)
[ ] Home screen shortcuts, checksum tool, text editor
File operation safety (P0)
[ ] A move across volumes copies, verifies size (checksum for vault files), then deletes the source.
[ ] Write to a temporary file and rename on success; clean up partial files.
[ ] Check free space before starting.
[ ] Block copying or moving a folder into itself.
[ ] Handle the FAT32 4 GB limit, invalid characters, long names and case-only renames.
[ ] Handle removal of the SD card or USB during an operation.
[ ] One failed item does not abort the batch silently; report it.
[ ] Preserve modified dates where the file system allows.
[ ] Update MediaStore after changes so galleries and players stay correct.
[ ] Long operations survive screen-off and app switching, using a foreground service or WorkManager. Respect Android 15+ time limits on dataSync services.
[ ] After process death, operations resume or report clearly that they stopped.
Security and privacy (P0)
[ ] Zip slip: reject archive entries that resolve outside the destination folder.
[ ] Zip bombs: limit extracted size, entry count and nesting; check space.
[ ] Path traversal: canonicalise all paths and names from intents, archives, servers and other apps.
[ ] Share files only through FileProvider content URIs with temporary grants and narrow provider paths.
[ ] Activities, services, receivers and providers are not exported unless required; validate all incoming intents.
[ ] PendingIntents are immutable unless mutability is needed.
[ ] Never run shell commands built from file names.
[ ] No file names, paths or passwords in logs, analytics or crash reports.
[ ] Network credentials are encrypted with a Keystore-backed key and excluded from backups.
[ ] TLS certificates are validated; plain FTP shows a warning; SFTP verifies host keys.
[ ] A built-in FTP server is off by default, password-protected and stops when not in use.
[ ] No hardcoded keys or secrets; release builds use R8; dependencies are scanned for known vulnerabilities.
[ ] WebView previews of local files have JavaScript and broad file access disabled.
Vault requirements (if included)
[ ] Real encryption (AES-GCM with Keystore-protected keys), not just hiding or renaming.
[ ] Biometric or PIN unlock, auto-lock, attempt delay, screenshots blocked.
[ ] No decrypted copies or thumbnails left in cache or shared storage.
[ ] A defined recovery path, and a clear warning about what uninstalling or forgetting the PIN destroys.
Memory and performance
[ ] P0: no file or network work on the main thread.
[ ] P0: copy and hash by streaming with a fixed buffer; never load a whole file into memory.
[ ] P0: folders with 10,000+ items load progressively without freezing.
[ ] P1: lazy lists with stable keys; thumbnails decoded at display size through Coil or Glide.
[ ] P1: size-limited memory and disk caches, cleared under memory pressure.
[ ] P1: cancel scans, thumbnails and searches when the user leaves the screen.
[ ] P1: cache folder sizes and invalidate them on change.
[ ] P1: close all streams and cursors; check with LeakCanary and the Android Studio profiler.
[ ] P1: avoid repeated DocumentFile lookups; query DocumentsContract in bulk.
Testing checklist
[ ] Devices: Android 10, 13, 15, 16, 17; one low-RAM phone; Samsung and Xiaomi if possible
[ ] Names: emoji, Arabic and other right-to-left text, very long names, leading dots, no extension
[ ] Sizes: 0 bytes, over 4 GB, 10,000 small files, deeply nested folders
[ ] Interruptions: cancel, low storage, SD removal, reboot, app killed, permission revoked
[ ] Malicious archives: traversal entries, zip bomb, corrupt file
[ ] Accessibility: TalkBack, large font, contrast, touch target size
[ ] Release build tested, not only debug; crash and ANR monitoring enabled
Definition of done
• All P0 items pass, with tests or written evidence.
• No known path to silent data loss.
• The final report lists what is still Partial or Missing, and why.
Animations, effects, sounds and memory clean-up
Same rules as above: audit first, then build. P0 items here are mandatory; the rest is polish.
Animations (P1)
[ ] Screen and folder transitions (slide or fade, about 200–300 ms)
[ ] List and grid items animate on add, remove, move and sort
[ ] Selection mode: checkmark, highlight and action bar slide in
[ ] Delete: item shrinks or slides into the trash icon, then an Undo bar appears
[ ] Copy and move: progress bar with percentage, and a success tick at the end
[ ] Loading placeholders and simple empty-folder illustrations
[ ] Animated storage chart that shows the space freed
Visual effects and haptics (P2)
[ ] Ripple on touch, light vibration on long press and on delete
[ ] Optional particle or dissolve effect for emptying the trash
[ ] Themes, accent colours and Material You dynamic colour
Delete and action sounds (P2)
[ ] Short sounds for move to trash, empty trash, operation complete and error
[ ] Original or properly licensed audio only
[ ] Play through SoundPool as interface sounds; preload and release correctly
[ ] Settings switches for sounds and vibration
[ ] Stay quiet in silent and vibrate modes and never interrupt music
[ ] One sound per batch, not one per file
Rules for all effects (P0)
[ ] Respect the system setting that turns animations off
[ ] Effects never delay or block the actual file operation
[ ] Success animation and sound play only after the operation really succeeded
[ ] Smooth on a low-RAM phone; no flashing effects
Deletion and memory clean-up (P1)
[ ] Show how much space will be freed before deleting, and how much was freed after
[ ] Make clear that items in the trash still use storage until it is emptied
[ ] Clear this app’s own thumbnail cache and temporary files, with sizes shown
[ ] Clear other apps’ caches only through the system’s ACTION_CLEAR_APP_CACHE prompt (Android 11+)
[ ] Release sounds, animations, bitmaps and caches when the screen closes or memory runs low
[ ] P0: no fake “RAM booster” or invented junk figures
[ ] P0: do not promise unrecoverable “secure delete”; overwriting is unreliable on flash storage
