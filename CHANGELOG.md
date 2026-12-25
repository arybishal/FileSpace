# FileSpace — Changelog

Dated, verified changes only. Planned work lives in TASK.md/ROADMAP.md.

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
