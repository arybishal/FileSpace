# FileSpace v0.3.3 QA — system-wide multi-select, OTG copy/move, swipe, icon

User 2026-12-29: multi-select/select-all/specific+delete still not
system-wide; OTG/USB copy/move to internal missing; photo swipe to
next must work from every entry; minimalist icon Option 1 picked.

## Selection parity table
Shared component: Selection.kt (SelectionState + SelectionHeader +
SelectionActions + DestinationPickerSheet). Long-press starts, tap
toggles, 2nd long-press range-selects, Select all front in header,
count/size header, bottom Share/Copy to/Move to/Delete/More
(More: select all, copy/cut-paste, favorite, rename single,
compress, info, clear), back clears selection first, delete =
shared consent-before-delete + Recycle Bin dialog, truthful counts.

| Surface | Multi | Select all | Range | Delete | Notes |
|---|---|---|---|---|---|
| Browse folder list/grid/details (incl OTG/SAF) | yes | header | yes | yes | Copy to/Move to picker |
| Browse root internal list | yes | header | yes | yes | was open-browser only |
| Recent home | yes | header | yes | yes | was action-sheet only |
| Recent all | yes | header | yes | yes | |
| Recent history / Favorites lists | yes | header | yes | yes | FileListRow now |
| Gallery Photos/Albums/album grid | yes | header | yes | yes | v0.3.2, unchanged |
| Search results | yes | header | yes | yes | long-press was no-op |
| Categories Docs/Images/Videos/Music/APKs/Downloads/Archives/Large | yes | header | yes | yes | |
| Recycle Bin | yes | header+bar | yes | permanent confirm | back clears |
| Cloud/WebDAV remote | yes | bar | yes | batch server delete confirm | batch download too |
| Storage largest files | yes | header | yes | yes | |
| Clean up lists | checkbox | bar | n/a review list | bin confirm | back clears, count header |
| Archive entries | yes | header | yes | n/a | Extract selected only |

## OTG/USB
- Browse Places: "Add USB / OTG / SD storage" SAF grant once,
  persisted; removable volumes labelled USB/OTG/SD; removed device
  shows unavailable, not hang.
- Inside OTG folder: select -> Copy to / Move to -> Internal
  Download/DCIM/Documents/Pictures/Movies/Music or any place,
  browse subfolders, confirm. Internal -> OTG same picker.
- Engine: SAF DocumentsContract streams, progress/cancel, conflict
  dialog (keep both/replace/skip, apply-all), move = copy-verify
  then delete source (FileEngine.copyOrMove), self-copy blocked.

## Photo swipe parity
Pager = entry list media in order (Preview.kt HorizontalPager),
zoomed pans / unzoomed swipes, actions+date follow page.
Browse folder, Recent home/all/history, Gallery Photos/Albums,
Search, Categories, Favorites, OTG folder: all pass siblings;
Favorites/history previously passed emptyList (single-only) — fixed;
openItem guarantees opened item is in pager list.

## Icon (minimalist Option 1)
Source icon-options-v3/...min-1...webp (flat yellow folder #FFC93C
on white). Adaptive foreground vector + white background +
monochrome silhouette, mipmap PNGs mdpi..xxxhdpi + round, manifest
icon/roundIcon unchanged refs, theme/splash unchanged
(Theme.FileSpace, windowBackground #F4F7F7), no layoutParams casts,
glass startup guarded. aapt2 inspect after build (below).
Phone launch UNVERIFIED (no device) — compile/aapt2 is not launch proof.

## Build/test
(see final report; assembleRelease SUCCESS (in-process GradleMain, matching jvmargs; daemon IPC broken on cell). APK FileSpace-v0.3.3.apk 1,734,231 B sha256 60036882de7bd6c8eb670876742038a79c2bd4bcf207f243c34dba175f83e02a, code14/0.3.3, cert SHA256 4f900c6c...130e identical v0.3.2. Gradle test task IPC-failed (executor NPE, no XML); compiled tests run via JUnitCore: OK 135 tests. aapt2: ic_launcher + ic_launcher_round all 5 densities PNG + anydpi adaptive XML, foreground/background/monochrome drawables present, launchable MainActivity. Phone launch UNVERIFIED.)
