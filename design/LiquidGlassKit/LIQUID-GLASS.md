# iPhone Liquid Glass System — Reusable Kit

Bishal's system-wide iPhone-style translucent glass for Android apps,
extracted from Luma Gallery v0.2.0 (26 Dec 2026). Give this kit back in any
future app project and say **"iPhone Liquid Glass System"** — apply the same
glass everywhere, easily, without re-deciding values.

## 1. Dependency

```kotlin
// app/build.gradle.kts
implementation("io.github.kyant0:backdrop:2.0.2") // Kyant0/AndroidLiquidGlass, Apache-2.0
```
- Backdrop 2.0.2 requires **compileSdk 37.2 / AGP 9.1+** (minorApiLevel 2).
- It ships effects only (blur, lens refraction, vibrancy) — all components
  in this kit are ours, built from the repo's documented examples.
- No proguard/consumer rules needed beyond defaults (no reflection).

## 2. Crash-safe topology (NEVER break — Cine Portrait lesson)

A glass element must **never be inside the layer it records**.
Self-referential backdrop recording killed the process natively on a Xiaomi
(Android 16) ~1s after glass nav appeared, with no Java crash.

```
Box {
    Box(Modifier.layerBackdrop(backdrop)) { /* ONLY scrollable content */ }
    GlassBottomBar(backdrop, ...)   // sibling ABOVE the recorded layer
    GlassTopBar(backdrop, ...)      // sibling ABOVE
}
val backdrop = rememberLayerBackdrop { drawRect(background); drawContent() }
```

- **Real backdrop blur** (`drawBackdrop`): floating bottom bar, top bars,
  selection/action bar, viewer chrome, editor tool panel + tab bar
  (preview = recorded layer, panel = sibling below it).
- **Translucent tint** (no backdrop): in-content cards, chips, collapsible
  headers, search field, dialogs/sheets/menus/update card (separate
  windows — real blur there would self-record or blur nothing), toast pill.
- At most **two** real-blur surfaces per screen. Never per-thumbnail glass.
  Never blur huge scrolling areas.

## 3. Fallback

- Blur needs Android 12+ (API 31), lens refraction Android 13+ (API 33).
- Below that, or glass switched off in Settings, every element automatically
  uses plain translucent tint (FallbackAlpha 0.78; cards near-opaque 0.97).
- One switch removes every `drawBackdrop` call (`Modifier.glassSurface`).
- Intensity setting 0.4×–1.6× scales blur + lens.

## 4. Glass tokens (DesignTokens.Glass — single source, never hard-code)

| Token | Value | Used for |
|---|---|---|
| SurfaceAlpha | 0.42 | onDrawSurface rect over real blur |
| FallbackAlpha | 0.78 | plain translucent fallback |
| CardAlpha | 0.66 | in-content cards |
| PanelAlpha | 0.72 | editor panels / tab bar / toast |
| ChipAlpha | 0.58 | filter chips, collapsible headers, search |
| DialogAlpha | 0.90 | dialogs/sheets/menus (color-scheme containers) |
| HighlightAlpha | 0.35 | top edge highlight |
| BorderAlphaLight / Dark | 0.55 / 0.22 | 1dp glass border |
| BlurRadius / LensHeight / LensAmount | 10 / 20 / 28 dp | bars |
| ButtonBlurRadius / Lens | 4 / 12 / 24 dp | buttons |
| BarShadow / CardShadow | 12 / 3 dp | floating bars / cards |
| MinBlurApi / MinLensApi | 31 / 33 | fallback gates |

Colors: light glass surface #FAFAFA, dark #121212, border white at
BorderAlpha. Accent is user-customizable; selected states use accent at
0.88 alpha. Typography light/minimalist: titleLarge 18 SemiBold,
titleMedium 15 Medium, bodyLarge 15, bodyMedium 14.

## 5. Elements (GlassElements.kt — screens compose these only)

- `Modifier.glassSurface(backdrop, shape, ...)` — real glass or fallback,
  shadow + border included. The only place `drawBackdrop` is called.
- `GlassBottomBar` / `GlassTopBar` — floating pill bars, real blur.
- `GlassIconButton` (real blur circle) / `BarIconButton` (plain, inside bars).
- `GlassButton` — pill, primary = accent 0.72 alpha, real blur if backdrop given.
- `GlassCard` — in-content translucent card, glass border, subtle shadow.
- `GlassPanel` — editor panels/tab bar/toast; real blur with backdrop,
  PanelAlpha tint without.
- `FilterChip` — ChipAlpha glass pill, accent when selected.
- `CollapsibleSection` — dropdown section header as ChipAlpha glass pill,
  chevron rotates, summary when closed (crowded sections go in dropdowns).
- `SettingRow` + `LumaSwitch` (0.82 scale) + `LumaSlider` (custom iOS slider:
  continuous track, visible 26dp thumb, 48dp target).
- `SectionHeader`, `EmptyState`, `DurationBadge`, `SelectionBadge`.
- `UpdateCard.kt` — fixed 340×480dp translucent glass dialog with swipeable
  feature pages (separate window = tint, never drawBackdrop).
- Dialogs/sheets/menus: set color-scheme `surface`/`surfaceContainer`/
  `surfaceContainerHigh` to glassSurface at DialogAlpha — every Material
  dialog inherits glass tint automatically.
- Toast: replace Android Toast with a GlassPanel pill overlay above the
  bottom bar, auto-dismiss ~2.6s.

## 6. Performance rules

- Record only the content layer; keep glass surfaces few and small.
- Thumbnails at cell size, cached, stable keys; no per-frame recomposition.
- Heavy work (bitmap pipelines, ML) off the main thread, debounced preview.
- Glass off must be a true kill-switch for blur cost.

## 7. Apply in a NEW app (step by step)

1. Add Backdrop dependency; compileSdk 37.2.
2. Copy `resources/DesignTokens.kt` → `ui/theme/`, rename package.
   Keep tokens; change accent/background only with approval.
3. Copy `resources/GlassElements.kt` → `ui/elements/`, rename package,
   fix imports. Copy `UpdateCard.kt` if the app has an updater.
4. Wrap theme: `LumaTheme`-style provider exposing colors +
   `LocalGlassConfig(enabled, intensity)` from Settings prefs.
5. Per screen: content in `layerBackdrop`, bars/panels as siblings.
6. Replace cards/chips/headers/search/dialogs/toast with kit elements.
7. Settings: Glass on/off + intensity slider; minimalist dropdown sections.
8. One Back press = one step back; crowded sections = dropdowns.

## 8. Verification checklist

- [ ] No glass element inside its recorded layer (grep layerBackdrop sites)
- [ ] Bottom/top bar blur over scrolling photos; labels readable on dark
- [ ] Glass off → plain translucent, no blur cost, still readable
- [ ] Intensity slider visibly changes blur/lens
- [ ] Dialogs/menus/toast tinted; editor panel blurs preview
- [ ] Old Android (<12) fallback renders; no crash on open
- [ ] Scroll stays smooth; no jitter from backdrop recording
- [ ] Dark + light theme both checked on device screenshots

## 9. Provenance / license

Backdrop © Kyant0, Apache-2.0. Kit code from Luma Gallery
(arybishal/LumaGallery), Bishal's own project — reuse freely in his apps.
No secrets/keys in this kit.
