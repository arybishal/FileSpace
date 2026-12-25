## v0.1.1 navigation (2026-12-25)
Bottom bar: Recent | Browse (reference). Recent = storage summary + device Recent files newest-first + Recycle Bin + bookmarks + opened-in-app. Browse = Type cards (More expands) + Internal storage list + places + Android access + Recycle Bin. Header menu: Cloud, Storage, Recycle Bin, Transfers, Settings (pushed routes). Back: dialog/sheet → selection → folder parent → route → Recent tab → double-press exit.

# FileSpace — Layouts & Navigation

Step 1 spec, 2026-12-25. Wireframes are text; dimensions/tokens in
DESIGN.md, controls in BUTTONS.md, components in COMPONENTS.md.
Feature IDs: PRODUCT.md.

## 1. Navigation model

Routes (type-safe, single Activity): `home`, `files/{locationId}/{itemId?}`,
`cloud`, `cloud/{accountId}/{folderId?}`, `storage`, `storage/treemap/{path}`,
`settings`, `settings/{section}`, `search`, `transfers`, `preview/{itemRef}`,
`archive/{itemRef}`, `vault`, `network`, `network/{connectionId}/{path}`,
`picker/{mode}` (folder/account destination picker), `properties` (sheet),
`onboarding`.

- Bottom bar (compact <600dp): Home · Files · Cloud · Storage · Settings.
  Rail (medium 600–839, expanded ≥840, landscape phones): same five + FAB.
  Expanded ≥1240: labelled rail. Search + Transfers are top-bar actions on
  every root screen (UI-001), Transfers also a badge + notification deep link.
- Each destination keeps its own back stack and scroll state; re-tapping the
  current destination scrolls to top (never reloads); switching tabs never
  resets folder/selection. Back: sheet/dialog → selection → folder parent →
  destination root → Home → exit (predictive-back preview, UI-008).
- Dual-pane (UI-004, expanded ≥840dp or foldable unfolded): Files/Cloud show
  two panes with independent stacks; divider draggable 40/60–60/40; active
  pane outlined primary; copy/move target = other pane. Compact: single pane.
- Foldables: posture-aware — tabletop puts preview top / controls bottom;
  hinge avoids splitting rows (window layout info). Landscape phone: rail +
  list, top bar collapses on scroll.

## 2. Home (UI-002)

```
┌ TopBar: FileSpace            [Search] [Transfers•2] [⋮]
│ Storage summary card (tinted, not white stat-card):
│   Internal  84.2 GB used of 128 GB   [segmented bar]
│   Free 43.8 GB · SD card 12.1/32 GB · Unknown/inaccessible 6.3 GB
│   [Analyse storage →]
│ Quick categories (horizontal tiles, icon+label+real count):
│   [Images 1,240] [Videos] [Audio] [Documents] [Downloads] [APKs] [Large]
│ Places: Internal · SD card · USB (if present) · Added folders…
│ Cloud accounts (avatar, provider, quota bar or "quota unknown", state):
│   [G  user@gmail.com   11.2/15 GB]  [Dropbox …]  [+ Add account]
│ Bookmarks row · Recent files (list, 5, See all)
│ Active transfers strip (only when running): progress + Pause/View
└ BottomBar: Home Files Cloud Storage Settings
```
States: no cloud accounts → single "Add a cloud account" tonal card (no fake
accounts); no permission for categories → tile shows lock + tap explains;
storage unknown → "Calculating…" then real or unknown, never 0.

## 3. Files (LOCAL-001…017)

```
┌ TopBar: ‹ Folder name        [Search] [Transfers] [⋮ sort/view/hidden]
│ Breadcrumbs: Internal › Download › Receipts        [tabs row if >1 tab]
│ Selection bar replaces TopBar when selecting:
│   [×] 4 selected · 128 MB   [Share][Copy][Move][Delete][⋮]
│ List row (60dp): [thumb40] Name (≤2 lines)            [⋮]
│                    4.2 MB · 12 Dec 2026 · PDF      (meta line)
│ Grid cell: [thumb square] Name 2 lines · size
│ Details row: name + size/date/type/permissions columns (expanded)
│ FAB: [+] New → sheet: Folder / Text file / Paste here (if clipboard) /
│      Add folder (SAF) / Scan storage
└ BottomBar
```
Overflow: Sort (menu w/ checkmarks), View (List/Grid/Details segmented in
sheet), Show hidden, Select all, Properties of folder, Add bookmark,
Open in dual pane (expanded). Long-press = selection mode. Swipe row:
right = bookmark toggle, left = delete (with confirm/undo per trash support;
swipe can be disabled in Settings). Pull-to-refresh re-lists.
States: empty folder (art + New folder/Paste), permission-denied folder
(lock art + Grant/Add via picker + why), disconnected volume, loading
skeleton first load, error + retry, "some items hidden by permission" footer.

## 4. Cloud (CLOUD-001…010)

```
┌ TopBar: Cloud               [Search] [Transfers] [⋮]
│ Account cards: avatar, label, provider, quota bar/unknown, state chip
│   (Connected / Needs sign-in / Offline), [Browse] [⋮ manage]
│ [+ Add account] → provider picker sheet (only viable providers listed;
│   blocked ones absent, not greyed teasers — CLOUD.md verdicts)
│ Account browser = Files layout + provider header chip, offline-pinned
│   badge on items, shared badge, FAB: Upload / New folder
└ BottomBar
```
States: no accounts (explain + Add), reauth needed (CLOUD-008), offline
(cached listing labelled with age), rate-limited (wait message + retry time
if provider gives one), quota full on upload (pre-check message).

## 5. Storage (STORAGE-001…009)

```
┌ TopBar: Storage             [Search] [Transfers] [⋮ rescan/settings]
│ Volume selector chips: Internal | SD card
│ Big summary: used/free/total + segmented category bar + legend
│   (Images/Video/Audio/Documents/Apps/Other/Inaccessible-unknown)
│ [Treemap] [Largest files] [Largest folders] [Duplicates]
│ [Old downloads] [Empty folders]  ← entry rows with real counts/sizes
│ Last scan: 25 Dec 2026 10:41 · [Rescan]  (progress + Cancel while scanning)
└ BottomBar
Treemap screen: breadcrumbs, full-bleed rectangles (label+size if fits),
tap=drill, long-press=actions, [List view] toggle (STORAGE-009).
```
States: never scanned (explain + Scan), scanning (progress, partial results
labelled), permission limited (inaccessible segment explained + Grant),
scan cancelled (partial + Resume/Restart).

## 6. Search (SEARCH-001…004)

```
┌ [‹] [ Search files…            ] [Filters]
│ Scope chips: All · This folder · Local · Cloud · (account…)
│ Filter sheet: type, extension, size range, date range, tags, saved
│ Recent searches · Saved searches (empty state: tips)
│ Results grouped by source with source label (live/cached/indexed),
│   row = file row + location path line; per-source error rows
└ (keyboard inset aware; bottom bar hidden)
```
States: typing (debounced, cancellable), no results (suggest widen scope),
partial sources failed, index building (progress, results still shown).

## 7. Transfers (TRANSFER-001…011)

```
┌ TopBar: ‹ Transfers          [Pause all] [⋮ history/clear done]
│ Tabs/chips: Active (3) · Queued · Done · Failed
│ Job row: direction icon, name, source → destination (small),
│   progress bar, 42% · 3.1 MB/s · ~2 min left, [Pause][Cancel]
│   failed: reason in plain words + [Retry] [Details]
│ Job detail sheet: items list w/ per-item status, conflict choices,
│   verification result, data used
└
```
States: empty ("No transfers yet — copy or upload something"), all paused
(policy banner: waiting for Wi-Fi), low storage failure, history retained
per retention setting.

## 8. Previews (PREVIEW-001…009)

- Image: full-bleed, pinch zoom, swipe pager within folder, tap toggles
  chrome (name, share, details, delete), filmstrip on expanded.
- Video/audio: Media3 player, seek bar + buffered, speed, PiP button
  (video), background audio with notification; aspect control on player
  screen; resume position chip.
- PDF: page pager/continuous scroll toggle, zoom, page indicator + jump,
  outline if present.
- Text: editor with line numbers optional, find, save state ("Saved",
  "Unsaved changes"), encoding label, read-only banner for huge files.
- JSON/XML/CSV: structured tree/table + Raw toggle; parse error banner.
- APK: icon, name, package, version, size, permissions list, signer,
  [Install] (system installer) [Share].
- Archive: browse tree first, select entries, [Extract…] destination picker,
  password prompt if encrypted, limits/errors per SECURITY.md.
- Unknown: type icon, size, [Open with] [Share] [Properties].

## 9. Vault (VAULT-001…003)

Locked screen: motif, Unlock (biometric prompt / device credential),
auto-lock note, "Forgot? There is no recovery — read why" link.
Unlocked: Files layout inside vault, FAB Import, export via action sheet,
lock button in top bar, backgrounding re-locks per setting.

## 10. Network (NETWORK-001…006)

Connection list (protocol icon, name, host, state) + Add connection form
(protocol segmented SMB/SFTP/WebDAV/FTP, host, port, share/path, username,
password/key, test-connection button with real result). Host-key/cert
dialog: fingerprint, Trust once / Trust always / Cancel — never silent.
Browser = Files layout with connection header.

## 11. Settings (SETTINGS-001…004)

Grouped list: Appearance (theme radio, AMOLED switch, dynamic colour,
density), Browsing (default view/sort, hidden files, thumbnails, swipe
actions), Places & accounts (locations, cloud accounts, network),
Permissions (each permission: state + open settings), Transfers (Wi-Fi-only,
concurrency, history retention), Storage & cache (cache size, clear, index
size/clear), Privacy (telemetry: none/off state, vault, sync profiles),
About (version, licences, privacy policy). Every row shows current value;
controls mirror in-context ones (single state, SETTINGS-001).

## 12. Onboarding (UI-009)

3 screens max, skippable: (1) what FileSpace can access and what Android
blocks, (2) choose access: media permission / add folders via picker /
all-files (only if D-7 says so) — each explained, skip allowed,
(3) optional add cloud account or Start. No account wall, no dark patterns.

## 13. Picker (destination)

Used by copy/move/extract/upload/sync: places list (local volumes, SAF
trees, cloud accounts, network, vault) → folder browser with breadcrumbs,
New folder, [Paste/Copy here] filled button with item count+size, conflict
policy selector. Remembers last destination per source type.
