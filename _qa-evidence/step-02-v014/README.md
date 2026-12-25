# v0.1.4 QA evidence (2026-12-25, Batch A — stop data loss)
- Build: gradle 8.9, JDK17, offline combined file-maven init (local-maven + tools/maven-repo + mirror cache), assembleRelease + compileReleaseUnitTestKotlin BUILD SUCCESSFUL. Note: file-mirror-init alone lacks material-icons-extended 1.7.6; combined init required. Daemon died repeatedly until GRADLE_OPTS matched gradle.properties jvmargs.
- APK: FileSpace-v0.1.4.apk 1,493,319 B, sha256 805785e8f27bf3b051bce622176992d4c008a7052788746b73ee2d4d13ba3701 (also in releases/)
- aapt2: com.arybishal.filespace versionCode 5 versionName 0.1.4 minSdk 26 targetSdk 35; ic_launcher/ic_launcher_round/monochrome resources present; permissions identical to v0.1.3 (aapt2 dump permissions diff empty).
- apksigner: V2 cert SHA-256 identical to v0.1.3 (same key).
- Tests: JUnitCore SafeCopyTest + CoreLogicTest OK (61 tests = 26 new + 35 existing). Destructive cases only in JUnit TemporaryFolder. Gradle test executor not used (known environment issue).
- Launch audit: no layoutParams casts in source; icon unchanged Option 1 (manifest refs + adaptive/monochrome resources in APK); no new permissions/SDK/network; no startup services/notifications added.
- UNVERIFIED: phone launch, paste/replace/block behaviour on device, SAF provider rename support, real FAT32 SD/USB, SD removal mid-copy.
