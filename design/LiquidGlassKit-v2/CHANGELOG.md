# LiquidGlassKit changelog

## v2.0.0 — 2026-12-27 (user order: set rules, auto-apply everywhere, fold all improvements in)

Defect sources: FileSpace v0.2.0 phone screenshots/video, TechKura v2.2.0
screenshots, MUVI v1.0.18 screenshots, Samachar v1.9.0 not-opening report.

- R1 visible water concave/convex lens bend at corners/edges + specular
  rim (`glassSpecularRim`); lens tokens 20/28 → 24/36 (buttons 12/24 →
  16/30); verify over text/photo, never white bg. Blur-only ≠ done.
- R2 drag-slide bottom nav/segmented pill: finger slide without lifting,
  spring indicator follows finger, release commits, tap works.
- R3 single surface only (cards/tiles/chips/FAB/bars/empty/top buttons);
  shadows 12/3dp → 0, depth = border + alpha + rim.
- R4 sheets/dialogs/menus/popups alpha 0.90 → 0.94 + scrim 0.32,
  `GlassSheetSurface`; behind-content never overlaps sheet text.
- R5 contrast: unselected tab #3A3A3C→#1C1C1E light, #D1D1D6→#F2F2F7
  dark; SelectedAlpha 0.22 clean pill, no grey blob; card/chip/panel
  alphas raised (0.66/0.58/0.72 → 0.88/0.82/0.86), fallback 0.78→0.82.
- R6 chips single-line never wrap/clip; masthead reserves height.
- R7 hero never blank/raw/duplicate. R8 no ghost double-text transitions.
- R9 topology restated: sibling above recorded layer, max 2 real blur,
  never over video/per-thumbnail, tint cards/chips/dialogs.
- R10 API<31 fallback, glass on/off kill-switch + intensity, guarded
  glass startup try/catch (Samachar v1.9.0 lesson).
- R11 launch audit before APK. R12 front icons one-handed, scroll-under
  clearance, thumbnails not washed out.
- R13 translucent iPhone glass toggle `GlassToggle`: glass track
  (on 0.62 green/accent, off 0.34 neutral) + lens rim, glass thumb 0.94
  specular rim, spring tap + drag-thumb, light/dark readable, settings
  mirror same state. `LumaSwitch` delegates to it.
- R14 honest naming (blur+lens vs glass-style tint); kit auto-update
  rule: canonical + zip + app copies + skill updated together.

## v1 — 2026-12-26

Extracted from Luma Gallery v0.2.0: Backdrop dependency, crash-safe
topology, tokens, elements, fallback, checklist.
