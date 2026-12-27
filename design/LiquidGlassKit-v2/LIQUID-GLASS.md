# iPhone Liquid Glass System — Kit v2 (2026-12-27)

Bishal's system-wide translucent glass for Android apps. **v2 supersedes v1**
(Luma Gallery extraction, 2026-12-26) with every defect lesson from the
2026-12-26/27 rollout across MUVI Plus, Samachar, TechKura, FileSpace
(Xscanner via John/Bishal Aryal). User order 2026-12-27: these rules are
standing — **wherever the kit is used, apply v2 automatically**; every new
improvement gets folded into the kit, not left in one app.

Say **"iPhone Liquid Glass System"** in any app project = apply this kit.

Canonical copy: `~/workspace/design/LiquidGlassKit-v2/` (+ `.zip` beside it).
App copies: FileSpace `design/`, MUVI `design/` — replaced with v2 zip on
2026-12-27. When the kit changes, update canonical + zip + every app copy
in the same change and bump `DesignTokens.Glass.KitVersion`.

## Rules R1–R14 (non-negotiable, each from a real phone defect)

- **R1 Visible water lens.** Transparent glass must show a water-like
  concave/convex lens bend at corners/edges: content behind bends at the
  rim, with a specular edge highlight. Blur-only is NOT done. Verify over
  text/folder rows/photos — a white background proves nothing (FileSpace
  v0.2.0: lens invisible on white). Tokens: LensHeight 24 / LensAmount 36
  (buttons 16/30), rim via `glassSpecularRim`. If the stack cannot bend
  (Views tint, API <33), say plainly "glass-style tint", never sell blur
  as refraction.
- **R2 Drag-slide tab pill.** Bottom nav / segmented pill: press-drag
  WITHOUT lifting the finger slides the selected indicator under the
  finger with spring motion; release commits; tap also works. Pill
  consumes horizontal drag. (FileSpace v0.2.0 tap-only defect.)
- **R3 Single surface only.** No double surface anywhere: no grey outer
  frame + offset white inner rectangle on cards/tiles/chips/FAB/action
  bars/empty-state tiles; no octagon highlight inside round top buttons.
  One tint/blur surface + 1dp border + specular rim. Depth comes from
  border + alpha + rim, **never shadow** (shadow under translucent glass
  = grey frame with white band). Bar/CardShadow tokens are 0.
- **R4 Sheets/dialogs/menus near-opaque.** Alpha ≥0.90 (kit 0.94) +
  scrim 0.32. Content behind must never show through or overlap sheet
  text (FileSpace sort/New/⋮ sheets v0.2.0 unreadable). Separate windows
  get tint, never drawBackdrop. Use `GlassSheetSurface` / DialogAlpha
  color-scheme containers.
- **R5 Contrast always.** Unselected tab/chip/label readable over bright,
  dark and busy backgrounds (raise alpha / darken unselected token —
  never washed grey). Selected state is a clean accent tint pill, not a
  heavy grey blob. Check light + dark + AMOLED over photos.
- **R6 Chips never wrap/clip.** Chip label single line (`maxLines=1`,
  `softWrap=false`), row scrolls or wraps as whole chips; masthead/top
  bar reserves its height and never covers chips (TechKura v2.2.0
  masthead-over-chips, FileSpace "Docs"→"Do/cs").
- **R7 Hero integrity.** Hero never blank, never raw filename/title,
  never duplicated in the list below; dedupe across hero/shelves/latest
  (TechKura blank TK hero + duplicate story; MUVI raw "e02" hero).
- **R8 No ghost transitions.** Tab/screen transitions never show both
  screens' text overlapped mid-animation; crossfade/slide cleanly, keep
  tabs warm without double-draw (FileSpace video 2026-12-27).
- **R9 Crash-safe topology.** Glass element is a **sibling above** the
  recorded content layer, never inside it (self-recording = native death
  ~1s after glass appears, no Java crash — Cine Portrait lesson). Max
  **2 real-blur surfaces per screen** (floating nav pill + top bar, or
  action bar). Cards/chips/dialogs/sheets/menus/search = tint. Never
  real blur over playing video, camera/scan preview, or per-thumbnail.
- **R10 Fallback + kill-switch + guarded startup.** Blur API 31+, lens
  API 33+; below that plain translucent tint. Settings glass on/off
  removes blur cost entirely (not just hides it) + intensity 0.4–1.6×.
  Glass init guarded try/catch → tint fallback; a glass fault must never
  stop the app opening (Samachar v1.9.0 not-opening, 2026-12-27).
- **R11 Launch audit before every APK.** Glass/icon/design builds get a
  launch-path audit (topology grep, API guards vs minSdk, startup
  services, adaptive icon refs/densities/round/monochrome, manifest,
  splash/theme, APK resources). Compile success ≠ launch proof; with no
  device, state phone launch unverified.
- **R12 Front icons + scroll-under.** Useful actions as front icons at
  thumb reach (bottom/one-handed), never buried click→options→click;
  glass restyle must not drop/duplicate controls. Content scrolls
  edge-to-edge under floating bars with clearance so last row/labels
  never clip. Thumbnails keep true colour/contrast — never washed out
  by glass overlays.
- **R13 Translucent iPhone glass toggle.** Every switch is `GlassToggle`:
  translucent glass track (green/accent tint alpha 0.62 ON, neutral 0.34
  OFF) with lens edge highlight, glass thumb (white alpha 0.94) with
  specular rim, spring slide on tap **and drag-thumb** (release commits
  by midpoint), readable light/dark. Front control and Settings mirror
  the **same state** — never a second copy. No stock Material switch.
- **R14 Honest naming + auto-update.** Name what the stack does: real
  blur+lens only where proven; otherwise "glass-style tint". Kit
  improvements fold back into canonical kit + zip + app copies + skill
  in the same change; apps adopt on their next update automatically.

## Dependency / stack honesty

```kotlin
implementation("io.github.kyant0:backdrop:2.0.2") // Kyant0/AndroidLiquidGlass, Apache-2.0
```
Backdrop 2.0.2 needs compileSdk 37.2 / AGP 9.1+ / Kotlin 2.4 / Compose
1.13. Where the toolchain mirror lacks that (FileSpace, Samachar, MUVI
2026-12-26), implement natively behind the same element API:
GraphicsLayer recording + RenderEffect vibrancy/blur (API 31+) + AGSL
lens (API 33+), same tokens/topology/rules. Views apps (Xscanner): tint
+ border + rim + limited RenderEffect blur = glass-style, no Compose
rewrite for glass alone.

Topology:
```
Box {
    Box(Modifier.layerBackdrop(backdrop)) { /* ONLY scrollable content */ }
    GlassBottomBar(backdrop, ...)   // sibling ABOVE, drag-slide (R2)
    GlassTopBar(backdrop, ...)      // sibling ABOVE
}
```

## Tokens (DesignTokens.Glass v2 — single source, never hard-code)

| Token | v2 | v1 | Note |
|---|---|---|---|
| SurfaceAlpha | 0.42 | 0.42 | over real blur |
| FallbackAlpha | 0.82 | 0.78 | readable fallback |
| CardAlpha | 0.88 | 0.66 | single-surface, no inner rect (R3) |
| PanelAlpha | 0.86 | 0.72 | |
| ChipAlpha | 0.82 | 0.58 | readable chips (R5/R6) |
| Dialog/SheetAlpha | 0.94 | 0.90 | near-opaque (R4), ScrimAlpha 0.32 |
| Highlight/Rim | 0.45 / 0.65L 0.35D | 0.35 | specular lens rim (R1) |
| SelectedAlpha | 0.22 | — | clean selected pill (R5) |
| Bar/CardShadow | 0 / 0 | 12 / 3 | depth = border+alpha+rim (R3) |
| Blur / LensH / LensAmt | 10 / 24 / 36 | 10 / 20 / 28 | visible bend (R1) |
| Button blur/lens | 4 / 16 / 30 | 4 / 12 / 24 | |
| Toggle | 56×34, thumb 30, on 0.62/off 0.34/thumb 0.94 | — | R13 |
| Drag spring | damping 0.78, stiffness 420 | — | R2/R13 |
| MinBlur/Lens API | 31 / 33 | same | R10 |

Colors: light glass #FAFAFA, dark/AMOLED #121212, border white
0.55 light / 0.22 dark. Unselected tab: #1C1C1E light / #F2F2F7 dark.

## Elements (resources/GlassElements.kt)

- `Modifier.glassSurface` — only drawBackdrop site; blur+lens+rim, or
  tint fallback; no shadow.
- `Modifier.glassSpecularRim` — water-lens edge highlight (R1/R3).
- `GlassBottomBar` — drag-slide pill (R2), clean selected indicator.
- `GlassTopBar`, `GlassIconButton` (clean circle, no octagon), `BarIconButton`.
- `GlassToggle` (R13) + `LumaSwitch` back-compat delegate; `LumaSlider`.
- `GlassCard`, `GlassPanel`, `GlassSheetSurface` (R4), `FilterChip`
  (single-line, R6), `CollapsibleSection`, `SettingRow`, `SectionHeader`,
  `EmptyState` (single surface), badges, `UpdateCard.kt` (tint dialog).

## Apply / adopt v2 in an app

1. Copy tokens+elements, rename package; keep values, adapt accent only.
2. Per screen: content in recorded layer, ≤2 glass siblings above (R9).
3. Replace cards/chips/sheets/dialogs/toggles with kit elements (R3–R6,R13).
4. Settings: glass on/off + intensity; toggles mirror front state (R10/R13).
5. Run verification checklist; launch audit before APK (R11).

## Verification checklist (all must pass on screenshots/video)

- [ ] Lens bend visible at pill/bar corners over text/photo, not white (R1)
- [ ] Drag-slide pill + toggle drag, spring, release commits (R2/R13)
- [ ] No double surface / grey frame / octagon anywhere (R3)
- [ ] Sheets/dialogs/menus near-opaque, no text overlap behind (R4)
- [ ] Unselected labels readable bright/dark/busy; selected clean (R5)
- [ ] Chips single-line, masthead clear of chips (R6); hero real, no dup (R7)
- [ ] Transitions no ghost double-text (R8); thumbnails not washed (R12)
- [ ] Topology grep: no glass inside recorded layer; ≤2 blur/screen (R9)
- [ ] Glass off = no blur cost, readable; API<31 fallback; guarded start (R10)
- [ ] Launch audit done; phone launch stated verified/unverified (R11)
- [ ] Scroll smooth under bars, clearance ok, front icons intact (R12)

## Provenance

Backdrop © Kyant0, Apache-2.0. Kit from Luma Gallery (Bishal's project),
v2 rules from MUVI/Samachar/TechKura/FileSpace phone defects 2026-12-26/27.
No secrets/keys in this kit.
