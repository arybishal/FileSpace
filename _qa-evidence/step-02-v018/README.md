# v0.1.8 QA evidence (2026-12-25, Browse menu FTP/Transfer/Storage/Clean up)
- Build: gradle 8.9, JDK17, offline combined file-maven init (local-maven + tools/maven-repo + mirror cache), assembleRelease + compileReleaseUnitTestKotlin BUILD SUCCESSFUL (Kotlin daemon fallback, as before).
- APK: FileSpace-v0.1.8.apk 1,608,503 B, sha256 4bee9cc7466d2c52d9cc89f8f9a8d02b9cd4ab4e66840a9555738f87a0517ca5 (also in releases/)
- aapt2: com.arybishal.filespace versionCode 9 versionName 0.1.8 minSdk 26 targetSdk 35; icon resources present (Option 1 unchanged).
- Permissions diff vs v0.1.7: +ACCESS_NETWORK_STATE only (normal, no prompt; FTP Wi-Fi detection). INTERNET already present. No ACCESS_LOCAL_NETWORK (target 35; required before target 37+), no FGS/QUERY_ALL_PACKAGES.
- apksigner: signer cert SHA-256 4f900c6c…e130e identical to v0.1.7 (same key).
- Tests: JUnitCore FtpTest + AnalyzerTest + PerfTest + CoreLogicTest + SafeCopyTest + OperationsTest + SecurityTest OK (117 tests = 11 new + 106 existing). Destructive cases only in JUnit TemporaryFolder.
- FTP wire tests: 2 loopback protocol tests assumption-SKIP in this sandbox — direct TCP (even 127.0.0.1) is intercepted here (greeting was a Muse permissions message, not the server). They run on device/CI. Containment/auth/parsing/config unit tests pass here.
- Launch audit: no layoutParams casts, no whole-file readBytes/readText in app/src/main, icon unchanged, no new services/notifications; FTP server starts only from its Start button and stops on leave.
- UNVERIFIED: phone launch, menu/FTP screens vs reference on device, live FTP from a PC (same Wi-Fi, wrong password, upload/download, Stop), storage/clean-up numbers on a real phone, Wi-Fi-off state.
