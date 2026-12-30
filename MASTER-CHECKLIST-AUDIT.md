# FileSpace — Master Checklist Audit | 2026-12-30

Source: `~/workspace/user/files/file-manager-master-checklist_0_17u2.md`
(read fully). Method: code audit vs FileSpace v0.3.5 (42 Kotlin files,
~16.5k lines) + APPFULLTEST evidence. **DONE = in code + unit/static
evidence; device-only behaviour is PARTIAL (phone unverified) even when
code exists** — per checklist rule "never mark DONE without testing"
and Bishal's phone-test gate. No extra build was rushed for this audit;
fixes listed under "improved in this run" shipped in v0.3.5.

Legend: ✅ DONE · 🟡 PARTIAL · ❌ MISSING · N/A

## 1. Permissions and storage access
- 🟡 P0 MANAGE_EXTERNAL_STORAGE + explanation screen (onboarding/Settings,
  ask-once, prompt self-removes) — Play declaration ❌ (GitHub-only, Play deferred)
- 🟡 P0 Denied/revoked: SAF+MediaStore limited mode in code; revoke device test NOT RUN
- ✅ Legacy READ_EXTERNAL_STORAGE maxSdk 32 (manifest); no WRITE legacy needed
- 🟡 Android 13+ granular media + 14 partial access ✅ manifest; POST_NOTIFICATIONS ❌ (no notifications feature — add only with FGS, §3)
- 🟡 P0 Android/data+obb: classified + honest message (`Navigation.kt androidAccessOf`), no crash path in code; device NOT RUN
- ✅ No unnecessary permissions (9 total, all feature-tied; see APPFULLTEST R19)

## 2. Home and navigation
- 🟡 Storage cards internal/SD/USB + used/free (`FileEngine.kt:73 places`, Storage screen); live mount/unmount reaction ❌
- ✅ Categories Images/Videos/Audio/Documents/APKs/Archives/Downloads (+Docs count fixed v0.3.0)
- ✅ Recent (newest first), favorites, pinned/bookmarks
- 🟡 Breadcrumbs (root duplicate removed v0.3.4), one-Back policy unit-tested (`Navigation.kt:37`), predictive back opted in, exact scroll restore; gesture device NOT RUN
- ❌ Dual pane / drag-and-drop (P2, conflicts reference lock — user decision)
- 🟡 List/grid + DETAILS unified row; per-folder view setting ❌, zoom sizes ❌
- ✅ Sort name (natural, `Models.kt`)/size/date/type, asc/desc, folders first
- ❌ Pull-to-refresh; 🟡 auto-refresh on resume (resumeTick) + manual refresh button

## 3. File operations
- 🟡 Create folder/file, open, open-with, rename (every surface incl. Recent, consent flow); **batch rename ❌**
- ✅ Copy/cut/paste/move, Copy-to/Move-to destination picker (internal/SD/OTG, v0.3.3); duplicate via copy-to same folder keep-both
- 🟡 P0 Cross-volume move copy→verify→delete source in engine (`SafeCopy.kt`); OTG device NOT RUN
- ✅ P0 Conflicts skip/replace/keep-both/apply-all, never silent overwrite
- ✅ P0 Self-copy/move-into-itself blocked (unit-tested)
- 🟡 P0 Free-space check ✅; FAT32 4 GB limit message ❌
- 🟡 P0 Illegal/long/empty names validated on rename/create; Unicode/emoji device NOT RUN
- ✅ P0 Temp-file + rename, partial cleanup on cancel/failure (`SafeCopy.kt`)
- 🟡 Progress %/speed/ETA/current file + cancel + journal ✅; **pause ❌, queue 🟡** (journal, no real queue UI)
- ❌ P0 Foreground service + notification for long ops (deliberate: `Operations.kt:16` documents no-FGS choice; needs POST_NOTIFICATIONS + FGS permission decision)
- ✅ End summary succeeded/failed with names; retry 🟡 (re-run manually)
- 🟡 Modified date preserved where possible; MediaStore scan after changes ✅
- ✅ Share via FileProvider; properties path/size/date/type/count + SHA-256 compute (`Browser.kt:1071`); home-screen shortcut ❌

## 4. Multiple selection
- 🟡 Long-press start + tap toggle + front Select button (v0.3.4) + range long-press; drag-to-select ❌
- 🟡 Select all ✅ front-visible; deselect-all = clear ✅; invert ❌; select-between = range ✅
- ✅ Count + total size header everywhere (shared `Selection.kt`)
- 🟡 Actions copy/move/delete/share/compress/rename(single)/favorite ✅; hide ❌
- 🟡 P0 Rotation survival: selection in remember (not rememberSaveable) — rotation may drop it, device NOT RUN; filtered-out items: retain() prunes ids ✅
- 🟡 Large batches: ids-only state, no parcel of items; 1000-file device NOT RUN

## 5. Delete and recycle bin
- 🟡 P0 Delete → Recycle Bin + confirmation; **Undo snackbar ❌**
- ✅ P0 Permanent delete confirmation with count/size
- 🟡 P0 Non-bin volumes (SAF/OTG/cloud): consent + honest message in code; wording audit on device pending
- 🟡 Restore (parent recreate + conflicts), delete forever, empty bin ✅ code; device NOT RUN
- 🟡 Original path + deletion date stored ✅ (`Trash.kt:33`); auto-clean 7 days fixed (checklist example 30, configurable ❌); bin size shown 🟡
- ✅ Bin excluded from backup + `.nomedia`-style handling (`Trash.kt`, backup rules)
- ✅ No secure-shredding promise anywhere

## 6. Hidden files and vault
- ✅ Show/hide dotfiles toggle (`.thumbnails` hidden by default v0.3.4); `.nomedia` respected via MediaStore gallery
- ❌ Hide/unhide action (dot-rename) + not-security warning
- ❌ Vault entirely (no AES vault/PIN/biometric/FLAG_SECURE) — P2 feature, user decision; nothing fake claimed

## 7. External storage, SD, pen drive
- 🟡 StorageManager places ✅; live mount/unmount listener ❌
- ✅ SAF grant + persistable URI (`ExtraScreens.kt` takePersistableUriPermission), OTG Copy/Move both ways (v0.3.3)
- 🟡 P0 Drive removed mid-copy: engine errors, source kept by copy-verify design; device NOT RUN
- ❌ NTFS/exFAT read-only explanation; ❌ safely-remove guidance

## 8. Search
- ✅ By name, current folder + all storage (live search)
- 🟡 Filters: type chips ✅; size/date/hidden filters ❌
- 🟡 Progressive results + cancellable ✅ code; search history clear 🟡

## 9. Gallery
- 🟡 Albums by folder ✅, favorites ✅; timeline-by-date ❌ (Photos is newest-first grid)
- 🟡 Viewer swipe ✅ (canPan fix v0.3.4; pager video fix v0.3.5), pinch + double-tap zoom ✅, rotate 🟡 (editor), **slideshow ❌**
- 🟡 JPG/PNG/WEBP downsampled ✅; GIF animation ❌ (static frame), HEIC device-dependent 🟡
- ❌ EXIF viewer; ❌ strip-location-before-share (privacy win, P1 candidate)
- ✅ Edit crop/rotate/filters/text etc., Save-copy `-Edited` default, Replace only after confirm
- ✅ Wallpaper, share, move-to-album, delete-to-bin; **right rail Edit/Share/Delete/Favorite + top ⋮ (v0.3.5)**

## 10. File viewing
- 🟡 Video: platform VideoView (not Media3), speed/loop/mute/rotate/filmstrip seek ✅; resume position ❌, gestures 🟡 (tap), subtitles ❌
- 🟡 Audio: MediaPlayer + controls; background playback ❌, notification ❌, audio focus ❌
- 🟡 PDF: PdfRenderer viewer; zoom/page-jump 🟡, password PDFs ❌
- 🟡 Text/code viewer+editor, large-file cap message ✅; encoding choice ❌, unsaved-changes warning 🟡
- ✅ Office/unknown → Open with
- 🟡 APK tap → system installer + unknown-sources resume ✅; APK info (name/version/permissions) before install ❌

## 11. Archives
- 🟡 ZIP create/extract/browse-without-extract ✅, selected-entries extract ✅; RAR/7z ❌, password ZIP honest-unsupported 🟡
- ✅ P0 Zip-slip blocked (traversal+absolute, unit-tested), zip-bomb limits 10k entries/2 GB/100×

## 12. Storage analysis and cache
- ✅ Category breakdown, largest files/folders, cleanup review lists
- ✅ Duplicates size→hash (SHA-256 head/tail), review-first, never auto-delete
- ✅ Own cache clear + size; thumbnail cache bounded + trim
- 🟡 Other apps' cache: honest state, no silent clear; ACTION_CLEAR_APP_CACHE route ❌
- ✅ P0 No fake RAM-booster/junk claims

## 13. Security and privacy
- ❌ App lock biometric/PIN
- ✅ P0 FileProvider only, zero `file://`, exported deliberate (launcher only)
- 🟡 P0 Intent/path/name validation in engine/archive/FTP; incoming-intent surface minimal (launcher only)
- ✅ P0 No logs/analytics at all (no Log calls, no telemetry)
- 🟡 P0 No uploads without consent ✅ (WebDAV user-initiated); Data safety/privacy policy ❌ (Play deferred)
- ✅ R8+shrink, no secrets (APPFULLTEST R03), deps current-ish AndroidX (vuln scan NOT RUN offline)
- 🟡 FTP off by default + password + unencrypted warning; cloud https-only; root N/A

## 14. Performance and memory
- ✅ P0 IO dispatcher for file work (78 sites); 2 raw Threads remain (M)
- 🟡 Lazy lists + async thumbs + cache ✅ (own loader, not Coil — deliberate, no extra dep); off-screen cancel 🟡
- ❌ 10k-folder + 4 GB file device test NOT RUN
- ✅ Streaming copy/download, bounded reads, sampled decode — no whole-file loads
- 🟡 Player release on dispose ✅; LeakCanary ❌; process-death restore 🟡

## 15. UI, animation, sound
- ✅ Light/dark/system, Material 3, dynamic color (`Theme.kt`), Liquid Glass kit v3 exact
- ✅ Empty/loading/error/no-permission states
- 🟡 150–300 ms animations, no-ghost transitions, animations-off respected ✅ code; device feel pending
- 🟡 Haptics ✅; delete sound ❌ (haptics-only decision stands), silent-mode N/A without sound
- 🟡 TalkBack labels partial (35 labelled/31 decorative-null), 48dp targets mostly, rail 52dp; font-scaling device NOT RUN
- 🟡 Edge-to-edge ✅; tablet/foldable/landscape NOT RUN
- 🟡 Settings toggles ✅; strings not externalized (hardcoded English), Nepali localisation ❌

## 16. Release requirements
- ❌ P0 targetSdk 35 (Play needs 36+; compileSdk 36 platform not in SDK here) — Play decision pending
- ✅ 16 KB: zipalign `-P 16` OK, ELF LOAD 0x4000 arm64/x86_64
- 🟡 Crash reporting ❌ (no-telemetry rule); signed APK ✅ same key; AAB ❌ (GitHub distribution); versioning ✅

## 17. Never-do list
- ✅ No silent delete/overwrite; source deleted only after verified copy; partial failures reported with counts; nothing called encrypted/secure that is only hidden; no ads at all.

## 18. Acceptance tests — all device tests NOT RUN (no device here)
1–9: ❌ NOT RUN. Code/unit evidence covers parts of 2 (cancel cleanup),
5 (bin restore logic), 7 (zip-slip unit test). Rest need Bishal's phone.

## Improved in this run (v0.3.5)
Gallery pager video (only current page plays, seek, tap pause, swipe
unblocked), right vertical rail + top ⋮ (photo + video, Edit=trim),
dead VideoEditor ⋮ fixed, updater GitHub-host validation + tests.
Full evidence: `APPFULLTEST-v0.3.4.md`.

## Improvement plan (priority order)
**P0:** 1) Phone acceptance run (§18) on v0.3.5. 2) GitHub push+release
(approval) so in-app update works. 3) Keystore private backup completion.
4) Play decision → targetSdk 36, privacy policy, Data safety, all-files
declaration. 5) Foreground-service decision for long copies (checklist
P0 vs current no-FGS design).
**P1:** batch rename w/ preview; undo-delete snackbar; search size/date
filters; EXIF view + strip-location-on-share; audio background+focus;
video resume; APK info sheet; pull-to-refresh; invert selection;
selection rememberSaveable; hide/unhide with warning; FAT32 message;
live mount/unmount; GIF playback; slideshow.
**P2:** vault (real AES-GCM+biometric), app lock, dual pane, drag-drop,
per-folder view, timeline gallery, RAR/7z, Nepali strings, tablet pass.

## Counts (approx, 18 sections)
✅ ~34 · 🟡 ~44 · ❌ ~30 · N/A 2. Biggest gaps: device verification,
Play readiness, FGS, vault/app-lock, batch rename, audio background.

## v0.4.0 update (2026-12-30) — implemented, phone unverified
Code-complete now (🟡 until phone test, per rule): batch rename,
undo-delete, search size/date/hidden filters, EXIF + strip-location
share, audio background+focus+notification, video resume, SRT
subtitles, APK info, pull-to-refresh, invert selection, selection
rotation-saveable, hide/unhide, FAT32 message, live mount/unmount,
GIF animation, slideshow, vault AES-GCM+PIN, app lock PIN/device
credential, dual pane + copy-across, timeline gallery, TAR/TAR.GZ/GZ,
Nepali toggle (61 strings), bin retention setting, ops FGS+pause,
home shortcut, NTFS/safely-remove guidance.
Still ❌/user items: phone acceptance §18, GitHub publish (parent),
keystore private backup, Play targetSdk36/policy/Data safety,
RAR/7z (no maintained lib in mirror — honest unsupported in UI),
drag-to-select, password ZIP/PDF, cloud OAuth (Dropbox/OneDrive/
Drive review gates), AI gallery features (model decision).
Tests 158/2 skipped/0 fail; lint NOT RUN; APK 1,849,215 B code17
same cert. Evidence APPFULLTEST-v0.4.0.md.
