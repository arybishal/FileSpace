# Android Test report — FileSpace v0.3.4 → v0.3.5 | 2026-12-30

Build: signed release | APK `FileSpace-v0.3.5.apk` 1,750,615 B (v0.3.4 same size, delta 0 B; sha256 `feb22da3…d5e0`) | fingerprint match vs v0.3.3/v0.3.4: **yes** (`4f900c6c…e130e`)
Package `com.arybishal.filespace`, minSdk 26, targetSdk 35, compileSdk 35, versionCode 16 / 0.3.5 (bumped: code fixes in this run)
Devices/Android versions: **none — no device/emulator in this environment** | phone test: **pending**
Startup: cold/warm **NOT RUN** (no device) | size vs last release: 0 B

Method: static/code/APK checks all runnable here were run. Clean build
attempted first (`clean` ran; lint then failed on missing lint
dependencies in the local mirror — see R01). Final verified run:
`testDebugUnitTest assembleRelease` **BUILD SUCCESSFUL**, unit tests
**135 run, 2 skipped, 0 failures**. Lint = NOT RUN (mirror lacks
lint-gradle transitive deps; fetching them one-by-one was abandoned —
honest gap, not a pass).

## Fixes made in this run (v0.3.4 → v0.3.5)

1. **R02 dead button (H):** VideoEditor top-right ⋮ had `onClick = {}`
   (`VideoEditor.kt:127`). Now a real menu: Reset trim, Mute/Unmute export.
2. **R17 updater trust (H):** update APK URL from release JSON was not
   host-validated. `UpdateChecker.isTrustedApkUrl` now requires https +
   github.com / objects.githubusercontent.com /
   release-assets.githubusercontent.com, enforced in parse + download,
   unit-tested incl. evil-host and http rejection.
3. **Gallery video (user, H):** pager video pages each owned an
   autoplaying VideoView with MediaController (neighbour preload pages
   played off-screen; controller consumed swipes). Now only the settled
   page owns a VideoView (`Preview.kt` `PagerVideoPage`), autoplay,
   tap play/pause, own seek slider; neighbours show thumbnail + play badge.
4. **Photo viewer rail (user design):** right-side vertical glass rail
   Edit · Share · Delete · Favorite with labels (`MediaActionRail`,
   kit v3 PanelAlpha tint), top-right ⋮ menu, bottom action bar removed
   in media viewer (no duplication), bottom navigation stays, video
   seek kept, single-video screen gets the same rail (Edit = trim).

| Rule | Sev | Result | Evidence | Fix |
|------|-----|--------|----------|-----|
| R01 Clean build | B | **PARTIAL / NOT RUN lint** | `clean` executed; lint failed: mirror missing `lint-gradle:31.7.3` transitives (uast/lint/groovy…). `testDebugUnitTest assembleRelease` BUILD SUCCESSFUL (8m14s), R8+shrink on | Re-run lint when mirror deps available |
| R02 Nothing fake | B | **PASS after fix** | 0 TODO/FIXME in main; mock/dummy hits are honest-unavailable labels + example URL placeholder text; 1 empty onClick found & fixed (above); unavailable features labelled (AI tools, Cast, transcode tools, Dropbox/OneDrive/Drive OAuth) | Done v0.3.5 |
| R03 No secrets | B | **PASS** | Code scan: no key/token/password literals, no ghp_/sk-/AKIA/private-key; APK dex strings scan 0; no keystore/.env in APK (84 files); `.gitignore` covers keystore/*.jks/*.apk; keystore local only, private backup still incomplete (known) | Backup keystore privately (open, user-gated) |
| R04 Dependencies | B | **PASS (static)** | Only AndroidX/Compose/Material3/icons/lifecycle + junit/org.json test; all real, maintained, Apache-2.0; no ads/billing/analytics SDKs. Vuln DB scan NOT RUN (offline mirror) | — |
| R05 Code review | H | **PARTIAL** | No GlobalScope/runBlocking; 78 IO-dispatcher sites; 31 `!!` mostly after null-checks in Compose branches (reviewed, low risk); 2 raw `Thread {}` in Preview.kt (album copy, frame save) — works, should move to IO coroutine; empty catches are best-effort probes (thumbnail/permission) | Thread→coroutine (M) |
| R06 Unit tests | H | **PASS** | 135 run, 2 skipped, 0 fail (11 suites: core, safe-copy, operations, security, perf, FTP, analyzer, glass, archive, gallery parity) | — |
| R07 Integration | H | **PARTIAL** | File-operation logic unit-tested (copy/conflict/zip-slip/rename); live SAF/WebDAV/FTP/OTG NOT RUN (no device/server) | Device + live server test |
| R08 UI/E2E | H | **NOT RUN** | No device/emulator; no Compose UI tests in repo | Phone journeys |
| R09 Edge + one-Back | H | **PARTIAL** | Back policy pure + unit-tested (`Navigation.kt:37 decideBack`, dialog→selection→folder→route→home→exit-prompt); selection back-clear wired; Unicode names handled by FS; rapid-tap/emoji/long-text device NOT RUN | Phone check |
| R10 Lifecycle | H | **NOT RUN** | Scroll anchors + hoisted grid states in code; rotate/kill/restore unproven | Phone check |
| R11 Stress/monkey | H | **NOT RUN** | No device; no crash reporting (no-telemetry rule) | Phone 10–15 min session |
| R12 Bad network | H | **PARTIAL** | Updater: timeouts, 403/429/404 handling, bounded read, size-verified download, host validation (new); WebDAV https-only, host pinning; live bad-network NOT RUN | Live test |
| R13 Database | B | **N-A/PASS** | No Room/SQLite; SharedPreferences only (settings/cloud/ftp), credentials Keystore AES-GCM (`Cloud.kt`), backup exclusions for all three prefs files + journal + bin | — |
| R14 Backend rules | B | **N-A** | No backend/accounts of ours; WebDAV is user's own server, https-only | — |
| R15 Cache | M | **PASS (static)** | ThumbCache bounded + trim on memory pressure (`Components.kt:52`, `MainActivity.kt:24`); cloud temp in cacheDir; own-cache clear with size | — |
| R16 Storage security | B | **PASS** | Cloud passwords Keystore-backed AES-GCM; no Log/println in main; backup/data-extraction exclusions; no hardcoded keys, no MD5/SHA-1/DES/ECB (SHA-256 only) | — |
| R17 Network security | B | **PASS after fix** | `usesCleartextTraffic=false`; http WebDAV refused in code; no trust-all certs/hostnames; updater host validation added. FTP is plain by design, off by default, password + warning (documented) | Done v0.3.5 |
| R18 Platform | B | **PASS** | aapt2: debuggable absent (=false), MainActivity exported=true (launcher), FileProvider exported=false + grantUriPermissions, narrow file_paths (external root for share + updates only); no WebView at all | — |
| R19 Permissions | H | **PASS (static)** | 9 permissions, all feature-tied: media (granular + partial + legacy maxSdk 32), MANAGE_EXTERNAL_STORAGE (core purpose, explained), INTERNET/ACCESS_NETWORK_STATE (updater/FTP), REQUEST_INSTALL_PACKAGES (APK install/update). No location/contacts/SMS/notifications. Deny/revoke device NOT RUN | Phone deny test |
| R20 Privacy/policy | B | **PARTIAL** | No telemetry/ads/accounts; in-app Privacy section; **no privacy policy URL / Data safety form** (GitHub-only distribution; Play deferred). Play would need: policy, Data safety, all-files declaration, targetSdk 36 | Play decision (user) |
| R21 Startup | H | **NOT RUN** | No device; baseline profile present in APK (`assets/dexopt/baseline.prof`) | Phone cold start |
| R22 Smoothness | H | **NOT RUN** | Lazy lists with keys on main surfaces (some small lists keyless); glass max-2-blur rule in kit; jank unmeasured | Phone scroll test |
| R23 Memory/battery | H | **NOT RUN** | Sampled bitmap decode everywhere; bitmap recycle on page leave; no wake locks/polling found | Phone soak |
| R24 Images | H | **PASS (static)** | Bounds+inSampleSize decode (thumbs, preview 2× cap, editor); thumbnail cache; vector icons; launcher PNGs all densities | — |
| R25 Size/release | H | **PASS** | R8 minify + resource shrink on; 1,750,615 B, delta 0 vs v0.3.4 (+16,384 vs v0.3.3 explained: selection/OTG/icon); version surfaces: Gradle 0.3.5/16, in-app via BuildConfig, changelog updated; APK named `FileSpace-v0.3.5.apk`. AAB not built (GitHub APK distribution) | — |
| R26 Responsive/mockup | H | **NOT RUN** | Compact density + reference locks in code; tablet/foldable/landscape/split unproven; rail placement needs phone eye | Phone check |
| R27 Accessibility | M | **PARTIAL** | 35 labelled contentDescriptions, 31 null (decorative/next-to-label); rail items 52dp+ with labels; TalkBack/font-200%/contrast device NOT RUN | Phone a11y pass |
| R28 Compatibility | H | **NOT RUN** | minSdk 26/target 35 static only; no Android 8–16 matrix run | Device matrix |
| R29 Game | H | **N-A** | Not a game | — |
| R30 Release readiness | B | **FAIL (open items)** | Signing continuity verified (same cert v0.3.3→v0.3.5); zipalign `-P 16` OK; ELF LOAD align 0x4000 (16 KB) arm64+x86_64; updater logic verified + hardened. **Open:** GitHub push/release of v0.3.4+v0.3.5 not done (approval expired twice; parent/user-gated — in-app update still offers v0.3.3); targetSdk 35 < Play 36; fresh-install + install-over device NOT RUN; keystore private backup incomplete | User approves push; phone install-over |

**Blockers open:** R30 (GitHub publish blocked on approval; Play items deferred by decision), R01 lint NOT RUN, R20 policy if Play.
**High open:** all device-only rules (R07–R11, R21–R23, R26, R28) NOT RUN — no device here.

**Bishal phone check (short):**
1. Install v0.3.5 over v0.3.4 — opens? new icon ok?
2. Gallery: video tap → plays, tap pause, seek works; swipe photo↔video both ways.
3. Right rail Edit/Share/Delete/Favorite + top-right ⋮; bottom nav visible, nothing covered.
4. Movies folder: front Select → multiple select → delete; long-press select.
5. Back: selection clears first, folder steps back one, never closes early.

**Verdict: static-verified only, phone test pending** (not READY per skill: B-rule NOT RUN/FAIL open above).
