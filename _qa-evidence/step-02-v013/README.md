# v0.1.3 QA evidence (2026-12-25)
- Build: gradle 8.9, JDK17, offline file-maven (local-maven + tools/maven-repo + mirror cache), assembleRelease BUILD SUCCESSFUL.
- APK: FileSpace-v0.1.3.apk 1,476,939 B, sha256 b78752eb59dfe1fb78cb06da9ebebf930df9e688fed4333605489f29edd4e598
- aapt2: com.arybishal.filespace versionCode 4 versionName 0.1.3 minSdk 26 targetSdk 35; ic_launcher resources present.
- apksigner: V2 cert SHA-256 identical to v0.1.2 (same key).
- Tests: JUnitCore CoreLogicTest OK (35 tests) incl. scroll-anchor key resolution.
- Launch audit: no layoutParams casts; icon unchanged Option 1, densities mdpi-xxxhdpi; no startup services/notifications.
- UNVERIFIED: phone launch, tile look, exact scroll restore on device, animation smoothness, live WebDAV server.
