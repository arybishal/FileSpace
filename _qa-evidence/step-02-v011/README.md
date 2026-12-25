# FileSpace v0.1.1 QA evidence (2026-12-25)
- Debug + signed release build SUCCESS (Gradle daemon mode, IPv4 stack;
  --no-daemon worker/daemon socket fails in this cell).
- Unit tests 27/27 via JUnitCore (Gradle test executor crashes here):
  back policy 8, Android-access classification, recent merge/relative
  time, trash expiry/purge/metadata/conflict/trashable, plus v0.1.0 set.
- apksigner: v0.1.1 cert SHA-256 identical to v0.1.0 (same key).
- aapt2 badging: com.arybishal.filespace versionCode 2 versionName 0.1.1
  minSdk 26 targetSdk 35; manifest icon/roundIcon/theme refs resolve,
  enableOnBackInvokedCallback=true.
- Launch audit: adaptive icon fg/bg/monochrome + round + PNG densities
  mdpi..xxxhdpi present, no layoutParams casts, API calls gated vs
  minSdk 26 (all-files 30, thumbnails/Downloads/DATE_ADDED 29, media
  perms 33/34, dynamic colour 31, delete-request 30), no startup
  services/notifications/fullscreen, edge-to-edge guarded.
- Phone launch/back/UI visual match/Android-data behaviour: UNVERIFIED
  (no device attached). Compile success is not launch proof.
