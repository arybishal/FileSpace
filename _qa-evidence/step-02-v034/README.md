# v0.3.4 QA — Movies 16+ errors, select, swipe, Play Protect
Screenshot 20240_0_tnzv.jpg (Movies, DETAILS view) + 20241_1_wfbw.jpg (long-press no selection UI).
Root causes: DETAILS rows were a separate column layout (Name/Size/Modified) with NO long-press handler — name column narrow/wrapped, empty Size dash, misaligned Modified, tall rows, heavy ⋮. Photo ZoomableImage transformable consumed single-finger pan at scale 1, blocking HorizontalPager swipe.
Fixes: DETAILS+LIST unified compact FileListRow (name full weight 1 line ellipsis, meta date | items/size under name, chevron), columns removed; root breadcrumb hidden (duplicate title); chips end padding, selected chip lighter glass tint; dotfiles filtered by name even if isHidden flag missing; FAB bottom padding + list clearance 132dp; top search/refresh/more = GlassIconButton kit v3; explicit front Select button in folder header + selectMode (checkbox badges list/grid, count+Select all header, bottom bar, FAB hides, back clears); SelectionState.mode shared; pager canPan only when zoomed, beyondViewportPageCount=1 preload, prev/next chevrons + n/N counter, actions follow page.
Play Protect: permissions audited — MANAGE_EXTERNAL_STORAGE (core file manager) + REQUEST_INSTALL_PACKAGES (APK tap + self-update) both needed by shipped features, kept; no QUERY_ALL_PACKAGES. Cannot bypass Play Protect; update dialog + install guide now say More details → Install anyway. Same signing key, release (not debug), targetSdk unchanged.
Icon unchanged from v0.3.3. Phone launch/selection/swipe/Play Protect flow UNVERIFIED.

## Build verification (2026-12-30)
- Root cause of long build blockage: environment TCP interception breaks IPv4 localhost ("Other TCP connections is turned off"); Gradle daemon on 127.0.0.1 unreachable. Fix: JAVA_TOOL_OPTIONS=-Djava.net.preferIPv4Stack=false -Djava.net.preferIPv6Addresses=true (daemon binds ::1). gradle.properties updated to IPv6 preference.
- material-icons-extended pinned 1.7.8 (mirror no longer has BOM's 1.7.6); ExperimentalFoundationApi OptIn added for canPan/beyondViewportPageCount.
- Unit tests: 135 tests, 2 skipped, 0 failures.
- APK: FileSpace-v0.3.4.apk 1,750,615 bytes, sha256 e68cfd5b9625641651b02426783d4010321c664641d1a28ea75b62b9e9e78fc8, versionCode 15, versionName 0.3.4, targetSdk 35, launchable MainActivity, icon res/BW.xml all densities (unchanged).
- Signing cert SHA-256 4f900c6c...e130e — same dedicated key as v0.3.3, not debug.
- Permissions: READ_MEDIA_*, READ_EXTERNAL_STORAGE(max32), MANAGE_EXTERNAL_STORAGE, INTERNET, ACCESS_NETWORK_STATE, REQUEST_INSTALL_PACKAGES. No QUERY_ALL_PACKAGES.
- Phone launch/gestures: UNVERIFIED.
