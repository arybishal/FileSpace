# LiquidGlassKit v3.0.0 — Exact-Copy Rules (2026-12-27)

Source of truth: **FileSpace v0.3.0** `Glass.kt` (user verdict: transparent
effect PERFECT, implement EXACTLY same everywhere — buttons, top boxes,
all surfaces — not a lighter/fainter copy). `resources/Glass.kt` in this
kit is a byte-identical copy of the shipped file
(sha256 `9463cd455481e2679f4b4cdfed8ae719bf31a0a827ae0f3f3fe487bb130bea75`).

## R0 — EXACT COPY (new, supersedes any per-app tuning)
- Copy `resources/Glass.kt` verbatim into every Compose app
  (Samachar / TechKura / MUVI / FileSpace). The ONLY allowed edits:
  the `package` line and app-specific icon/color references outside
  Glass.kt. No token, alpha, blur, lens, rim, spring or size value may
  be changed, lightened, or "adapted" per app.
- Buttons and top boxes use the SAME glass as the nav pill: top icon
  buttons = `GlassIconButton` (real blur when a backdrop sibling is
  supplied, button lens 16/30dp, blur 4dp); top bars/panels =
  `glassSurface(backdrop, shape)` defaults (blur 10dp, lens 24/36dp,
  SurfaceAlpha 0.62). Never a fainter tint-only imitation where a
  backdrop sibling can be supplied.
- Xscanner (Views, no Compose): glass-style equivalent with the same
  numeric values — tint alphas below, 1dp border, specular rim
  white 0.45 / 1.5dp stroke, shadow 0, toggle track/thumb values —
  labelled glass-style, never true refraction. No lighter values.
- Any future improvement lands in FileSpace first, is user-verified,
  then this kit + zip + app copies + skill update together (R14).

## Exact token table (verbatim from shipped Glass.kt)
| Token | Value |
|---|---|
| SurfaceAlpha | 0.62 |
| FallbackAlpha | 0.94 |
| CardAlpha | 0.96 |
| PanelAlpha | 0.92 |
| ChipAlpha | 0.94 |
| DialogAlpha | 0.97 |
| HighlightAlpha | 0.35 |
| BorderAlphaLight | 0.55 (token; light border drawn black 0.10 — see below) |
| BorderAlphaDark | 0.22 (white) |
| BlurRadius | 10dp |
| LensHeight / LensAmount | 24dp / 36dp |
| ButtonBlurRadius | 4dp |
| ButtonLensHeight / ButtonLensAmount | 16dp / 30dp |
| BarShadow / CardShadow | 0dp / 0dp |
| MinBlurApi / MinLensApi | 31 / 33 |
| Intensity range | 0.4–1.6, default 1.0, NaN→1.0 |
| Glass-off tint alpha | 0.97 |
| Surface colour | light #FAFAFA, dark/AMOLED #121212 |
| Border | 1dp; dark white 0.22, light black 0.10 |
| Specular rim | white 0.45, stroke 1.5dp×density, always drawn |
| Vibrancy | saturation 1.25, chained under blur |
| Lens shader bend | `(1-t)² × lensAmount × 0.9`, t = edge/lensHeight clamped 0–1, sample pulled toward centre |
| Effect chain order | lens (outer) → blur+vibrancy (inner): `chain(lens, chain(blur, colorFilter))` |
| Blur TileMode | CLAMP; radius px = dp × intensity × density, min 0.1 |
| Dark detection | luminance 0.299R+0.587G+0.114B < 0.5 |
| glassTint base | theme `surfaceContainerLow` at token alpha, clip+border 1dp, no shadow |
| GlassCard / GlassPanel shape | 20dp / 24dp rounded |
| GlassIconButton | 48dp circle, icon 22dp, button blur/lens tokens |
| Toggle (GlassSwitch) | target 51×48dp, track 51×31dp pill; on #30C453 @0.62 (off-state glass-off: 1.0), off onSurfaceVariant @0.34 (glass-off 0.45); track border white 0.45 1dp; thumb 27dp white @0.94 (glass-off 1.0), border white 0.7 1dp, shadow 2dp; travel 0→20dp, offset x 2dp+travel; spring damping 0.75 stiffness 600; tap toggles, drag release x>width/2 decides |
| Slider (GlassSlider) | height 48dp, track 6dp pill onSurfaceVariant @0.35, fill #0A84FF, thumb 26dp white shadow 3dp border outlineVariant 1dp, tap+drag |
| Tab pill | padding h34/v10, min height 56dp, shape 999dp, glassSurface defaults; inner padding h6/v5; indicator height 46dp, surface @0.92, shape 999dp; item min 46dp, icon 20dp, label 11sp SemiBold selected / Normal unselected, alpha selected 1.0 / unselected 0.88; indicator spring damping 0.8 stiffness 500; drag: fraction→index midpoint, haptic TextHandleMove on target change, release commits, tap works |
| Bottom action bar | padding h14/v8, shape 28dp, glassSurface PanelAlpha, inner h6/v4; item min 56dp, icon 23dp, label 11sp/13sp, disabled alpha 0.55 |
| Snackbar | glassTint 999dp PanelAlpha, padding h20/v8 outer, h18/v12 inner |
| Category/top boxes | glassTint 18dp CardAlpha, tile 64dp, icon box 36dp/10dp, press scale 0.98 tween 120ms |
| Sheets/dialogs/menus | container surfaceContainerLow @ DialogAlpha 0.97 (menus 20dp shape, min width 220dp); scheme containers stay OPAQUE in theme — glass is explicit modifiers only |
| Shapes (theme) | xs10 / s14 / m20 / l26 / xl28 dp |

## Topology (never break)
- `recordGlassContent(backdrop)` wraps ONLY scrollable content;
  every real-blur surface is a sibling ABOVE it, never inside.
  Recording guarded try/catch → plain content fallback.
- Max 2 real-blur surfaces per screen. In-content cards/chips/search
  and separate-window dialogs/sheets/menus = tint, never recorded blur.
- Never real blur over playing video or per-thumbnail.
- API <31 tint FallbackAlpha; 31–32 blur no lens; 33+ blur+lens.
  Glass off: tint 0.97, blur cost removed. Any effect failure → tint.
- Launch audit before every glass APK (Samachar v1.9.0 lesson).

## Rules R1–R14 (from v2, unchanged, still binding)
Visible water lens bend + specular rim (blur-only ≠ done, verify over
text/photo not white); drag-slide pill; single surface, shadow zero;
sheets/dialogs near-opaque + scrim; readable contrast, chips never
wrap, masthead clear, hero never blank/duplicate, no ghost transitions,
thumbnails not washed; translucent iPhone glass toggle everywhere, no
stock Material switch; guarded startup; front icons one-handed;
scroll-under clearance; honest naming; auto-apply + fold improvements
back into kit/zip/copies/skill in the same change.
