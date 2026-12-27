# v0.2.0 Liquid Glass QA evidence (2026-12-26)
- Build: gradle 8.9 local, JDK17, offline combined file-maven init,
  assembleRelease + compileReleaseUnitTestKotlin BUILD SUCCESSFUL
  (first R8 attempt OOM-killed under competing builds; retry at
  -Xmx1024m succeeded). FileSpace-v0.2.0.apk code 10, 1,605,239 B,
  sha256 ea783e87c57aa4058bded022e53299e7ec9fd63cdd0b45347dd9b99a4936fdc7.
- Tests: 123/123 JUnitCore (117 prior + 6 GlassTest).
- Same cert as v0.1.8: apksigner SHA-256 identical. aapt2 badging
  com.arybishal.filespace code 10 / 0.2.0, minSdk 26 target 35;
  icon/roundIcon refs + adaptive layers + all densities present.
- Topology grep: recordGlassContent sites App.kt (tab root),
  Browser.kt (folder content, preview); glassSurface siblings
  App.kt nav pill, Browser.kt paste bar, Components.kt
  BottomActionBar (selection/preview via backdrop param). No glass
  inside its recorded layer. No layoutParams casts, no startup
  services/notifications added.
- Phone launch/glass look UNVERIFIED (no device). Retest: Browse/
  Recent scroll under tab pill (blur + labels), photo/video/settings
  light+dark+AMOLED, glass off, intensity 0.4x/1.6x, selection/paste
  bars, dialogs/sheets/menus tint, scroll smoothness, label
  readability over photos/dark.
