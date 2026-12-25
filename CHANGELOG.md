# FileSpace — Changelog

Dated, verified changes only. Planned work lives in TASK.md/ROADMAP.md.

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
