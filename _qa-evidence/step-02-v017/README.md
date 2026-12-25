# v0.1.7 QA evidence (2026-12-25, Batch D + one-handed front actions)
- Build: gradle 8.9, JDK17, offline combined file-maven init (local-maven + tools/maven-repo + mirror cache), assembleRelease + compileReleaseUnitTestKotlin BUILD SUCCESSFUL.
- APK: FileSpace-v0.1.7.apk 1,559,147 B, sha256 e6e2411e952a57c6fde07da32aed560a4c249eb20cb27f51a75c8e7bcdbed8da (also in releases/)
- aapt2: com.arybishal.filespace versionCode 8 versionName 0.1.7 minSdk 26 targetSdk 35; ic_launcher/ic_launcher_round/monochrome resources present; permissions identical to v0.1.6 (diff empty) — NO new permission/SDK/network.
- apksigner: signer cert SHA-256 4f900c6c…e130e identical to v0.1.6 (same key).
- Tests: JUnitCore PerfTest + CoreLogicTest + SafeCopyTest + OperationsTest + SecurityTest OK (106 tests = 12 new PerfTest + 94 existing). Destructive cases only in JUnit TemporaryFolder.
- Launch audit: no layoutParams casts, no readBytes/readText whole-file reads left in app/src/main; icon unchanged Option 1; no new services/notifications/permissions; onTrimMemory handlers guarded with runCatching; startup path unchanged.
- UNVERIFIED: phone launch, one-handed feel, photo/video reference layouts on device, filmstrip frames/rotate/loop/speed on real videos, wallpaper/gallery/editor intents, 10k-folder timing, low-RAM behaviour, live WebDAV.
