# Android Test report — FileSpace v0.4.1 | 2026-12-30
Build: signed release | APK FileSpace-v0.4.1.apk 1,865,599 B (v0.4.0 1,849,215 B, +16,384) | fingerprint match v0.4.0: YES (4f900c6c…e130e)
Package com.arybishal.filespace code18/0.4.1 min26 target35 | Devices: none here | phone test: pending
Startup: NOT RUN (no device) | zipalign -P 16: OK | launchable MainActivity: yes

| Rule | Sev | Result | Evidence | Fix |
|---|---|---|---|---|
| R01 clean build | B | PASS* | testDebugUnitTest+assembleRelease BUILD SUCCESSFUL (file mirror); *lint NOT RUN (mirror lacks lint deps, as v0.3.5) | lint when mirror allows |
| R02 nothing fake | B | PASS static | TODO/FIXME 0, empty onClick 0 (grep); RAR/7z/password-ZIP/AI labelled unavailable | phone tap-through |
| R03 secrets | B | PASS static | grep new files: only crypto APIs; APK listing no keystore/secret | — |
| R04 deps | B | PASS | no new dependencies; offline mirror has no POI/PDFBox — own OOXML ZIP+XML parser, legacy OLE honest unsupported | vuln scan NOT RUN offline |
| R05 code review | H | PASS static | IO dispatcher pattern kept; services lifecycle-owned | device leak check |
| R06 unit tests | H | PASS | 165 run / 2 skipped / 0 fail (was 158; +7 DocViewerTest sample DOCX/XLSX/PPTX/CSV/RTF/HTML/OLE) | — |
| R07 integration | H | NOT RUN | no device | phone |
| R08 UI E2E | H | NOT RUN | no device | phone journeys |
| R09 edge/back | H | PASS static | one-Back policy unchanged; selection saveable; batch-rename collision tests | phone |
| R10 lifecycle | H | NOT RUN | rotation selection now rememberSaveable (code) | phone rotate |
| R11 stress | H | NOT RUN | no device | monkey on phone |
| R12 bad network | H | PARTIAL | updater host allowlist (v0.3.5); WebDAV live NOT RUN | live account |
| R13 database | B | N/A-PASS | no Room; prefs/journal/bin index unchanged format + new settings keys defaulted | upgrade install phone |
| R14 backend | B | N/A | no backend; WebDAV user creds only | — |
| R15 cache | M | PASS static | bounded caches unchanged | — |
| R16 storage | B | PASS static | vault AES-GCM Keystore, PIN PBKDF2, no plain secrets | phone vault/lock |
| R17 network | B | PASS static | cleartext false, https cloud/updater | — |
| R18 platform | B | PASS static | exported launcher only + services not exported (manifest), FileProvider | — |
| R19 permissions | H | PASS static | +FGS/mediaPlayback/dataSync/POST_NOTIFICATIONS tied to audio+ops features; deny path must phone-test | phone deny |
| R20 privacy | B | FAIL (Play) | privacy policy/Data safety still absent — Play deferred, GitHub distribution | user Play decision |
| R21 startup | H | NOT RUN | no device | phone cold start |
| R22 smoothness | H | NOT RUN | glass kit v3 unchanged | phone |
| R23 memory | H | NOT RUN | no device | phone |
| R24 images | H | PASS static | sampled decode kept; GIF AnimatedImageDrawable API28+ | phone GIF/HEIC |
| R25 size/release | H | PASS | R8+shrink, +98,600 B explained (vault/lock/dual/timeline/audio FGS), version bumped gradle+changelog | — |
| R26 responsive | H | NOT RUN | dual pane added; tablet/foldable untested | phone rotate/split |
| R27 a11y | M | PARTIAL | labels on new rail/dialogs; font 200% NOT RUN | phone |
| R28 compat | H | NOT RUN | min26 code guards (GIF 28+, FGS types) | device matrix |
| R29 game | H | N/A | not a game | — |
| R30 release | B | FAIL/NOT RUN | GitHub push+release = parent after this; targetSdk35<36 Play; install-over unproven | parent publish + phone |

Blockers open: R20 (Play, user decision), R30 (publish parent + phone), R01 lint NOT RUN.
High open: all device rules NOT RUN (no device here).
Bishal phone check: 1) install over v0.3.5 opens, icon ok 2) Gallery video/swipe/rail + Timeline + slideshow 3) Select invert/batch rename/hide/undo delete 4) Vault add/export + app lock PIN 5) Audio background + notification, video resume/subtitles 6) Dual pane copy across, pull-refresh, Nepali toggle.
Verdict: NOT READY — static-verified only, phone test pending.


## v0.4.1 change evidence (2026-12-30)
- Photo/video viewer: immersive full-bleed black, compact glass top
  overlay (back, small date/time, ⋮), small counter pill, small
  slideshow/info glass icons, side chevrons REMOVED (swipe only),
  right rail replaced by compact bottom glass bar
  Edit·Share·Delete·Favorite·More above bottom nav/safe area,
  tap photo/video toggles chrome, video seek above bottom bar.
- Document viewers: DOCX/XLSX/PPTX own OOXML parser (text/tables/
  sheets/slides), CSV/TSV, RTF, HTML, TXT/MD search+zoom; PDF
  prev/next/jump + per-page pinch zoom/pan (PDF text search not
  available, labelled); legacy DOC/XLS/PPT honest unsupported.
  Pinch-zoom text size, section navigation, search highlight.
- Launch audit: no layoutParams casts, icon unchanged, aapt2
  badging code18/0.4.1, same cert 4f900c6c…e130e, zipalign -P 16 OK.
- Verdict: static-verified only, phone test pending, NOT READY
  (same open B/H as v0.4.0: lint NOT RUN, R20 Play, device rules).
