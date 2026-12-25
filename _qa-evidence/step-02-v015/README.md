# v0.1.5 QA evidence (2026-12-25, Batch B — operation engine)
- Build: gradle 8.9, JDK17, offline combined file-maven init (local-maven + tools/maven-repo + mirror cache), GRADLE_OPTS matching gradle.properties jvmargs, assembleRelease + compileReleaseUnitTestKotlin BUILD SUCCESSFUL.
- APK: FileSpace-v0.1.5.apk 1,509,783 B, sha256 70549343fc3af923854c3a46de3ec6beaeb75caf3281c4c74a0d4c6fe8fd0509 (also in releases/)
- aapt2: com.arybishal.filespace versionCode 6 versionName 0.1.5 minSdk 26 targetSdk 35; ic_launcher/ic_launcher_round/monochrome resources present; permissions identical to v0.1.4 (aapt2 dump permissions diff empty) — NO new permission (no FOREGROUND_SERVICE, no VIBRATE, no POST_NOTIFICATIONS).
- apksigner: V2 cert SHA-256 4f900c6c…e130e identical to v0.1.4 (same key).
- Tests: JUnitCore OperationsTest + SafeCopyTest + CoreLogicTest OK (78 tests = 17 new + 61 existing). Destructive cases only in JUnit TemporaryFolder.
- Launch audit: no layoutParams casts in source; icon unchanged Option 1 (manifest refs + adaptive/monochrome resources in APK); no new permissions/SDK/network/services/notifications; journal read on launch is IO + runCatching guarded, recovery dialog only if journal/orphans exist.
- Decision: in-app engine + app-private journal + stopped report; no foreground service (FOREGROUND_SERVICE/dataSync limits + notification not justified), no WorkManager dependency.
- UNVERIFIED: phone launch, progress/cancel on device, force-stop mid-copy journal report, MediaStore gallery/Recent ghost check, SAF date note, FAT date rounding, SD removal.
