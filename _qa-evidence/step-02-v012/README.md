# v0.1.2 QA evidence (2026-12-25)
- Build: gradle 8.9 local, JDK17, offline file-maven init (mirror cache + tools/maven-repo), assembleDebug+assembleRelease BUILD SUCCESSFUL.
- APK: FileSpace-v0.1.2.apk 1,476,943 B, sha256 75280bf3181c1e544dac8de37ac72f696b87557f574cd7fb625e42a4fac97aac
- aapt2 badging: com.arybishal.filespace versionCode 3 versionName 0.1.2 minSdk 26 targetSdk 35.
- apksigner: V2 cert SHA-256 identical to v0.1.1 (same key).
- aapt2 resources: drawable/ic_launcher_background/foreground/monochrome, mipmap/ic_launcher + ic_launcher_round; manifest icon=@0x7f080000 roundIcon=@0x7f080001.
- Tests: JUnitCore CoreLogicTest OK (34 tests).
- Launch audit: no layoutParams casts; icon vector+PNG densities mdpi-xxxhdpi; no startup services/notifications.
- UNVERIFIED: phone launch, setup flow on device, scroll restore visual, compact look, live WebDAV/Nextcloud server.
