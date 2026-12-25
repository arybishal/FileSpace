# Step 2 QA evidence (2026-12-25)

No device/emulator attached (`adb devices` empty) — **no screenshots,
phone launch UNVERIFIED**. Compile success is not launch proof.

Verified here:
- Debug APK build: BUILD SUCCESSFUL (app-debug.apk, 9,140,771 bytes).
- Signed release APK: BUILD SUCCESSFUL, `FileSpace-v0.1.0.apk`,
  1,387,883 bytes, SHA-256
  eddc76f3aded1d7e2022d8e33b00e85dc39b17fc0bee7ec938523d4eb89f147b.
- Unit tests: 11/11 pass via JUnitCore (Gradle test executor crashes
  in this environment with an NPE before running tests).
- aapt2 badging: package com.arybishal.filespace, versionCode 1,
  versionName 0.1.0, minSdk 26, targetSdk 35, label FileSpace.
- apksigner verify: signed with dedicated FileSpace release cert.
- Launch-path audit: adaptive icon XML (background/foreground/
  monochrome) + round variant + PNG densities mdpi→xxxhdpi present in
  source; manifest icon/roundIcon/theme refs resolve in built APK
  (aapt2 xmltree); no `layoutParams as` casts; API-gated calls checked
  (isExternalStorageManager ≥30, loadThumbnail/video thumb ≥29,
  media permissions branched 33/34, partial access ≥34); no startup
  services/notifications/fullscreen; edge-to-edge wrapped in
  runCatching; old-data migration N/A (first release).

Owed (user phone test): cold launch, onboarding, permission flows,
SAF add-folder, SD/USB, copy/move/delete on real files, previews,
update check against the published release.
