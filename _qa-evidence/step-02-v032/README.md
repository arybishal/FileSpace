# FileSpace v0.3.2 QA (2026-12-27) Gallery parity
Audit Gallery vs Browse: Gallery had tap-open only. Missing: select,
share, delete, favorite, rename, copy/move, add to album, compress,
open with, properties. All implemented shared components.
Long-press select, range (long-press second), select all, album
long-press selects album items, front bottom bar Share/Favorite/
Delete/More, More sheet full parity, consent delete + recycle bin
shared DeleteItemsDialog, favorite=shared bookmark heart badge.
Exact scroll: hoisted grid states, items never nulled on refresh.
Phone UNVERIFIED.
APK direct installer tap anywhere + install permission resume.
Build assembleRelease SUCCESS code13; GalleryParityTest 3/3 JUnitCore
direct (Gradle test executor crashed under parallel memory contention,
full suite rerun owed); same cert SHA-256 4f900c... as v0.3.1,
aapt2 0.3.2/code13/launchable/icon verified, launch audit grep clean.
