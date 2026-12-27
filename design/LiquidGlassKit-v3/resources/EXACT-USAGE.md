# Exact usage (extracted verbatim values, FileSpace v0.3.0)

## Screen topology
```kotlin
val rootBackdrop = rememberGlassBackdrop()
Box(Modifier.fillMaxSize().recordGlassContent(rootBackdrop)) { /* ONLY scrollable content */ }
// glass siblings ABOVE, same parent:
Box(Modifier.align(BottomCenter).glassSurface(rootBackdrop, RoundedCornerShape(999.dp))) { /* tab pill */ }
```
Pushed screens: own backdrop or tint; max 2 real-blur surfaces/screen.

## Top buttons / top boxes (same glass, not lighter)
- Top icon buttons: `GlassIconButton(icon, desc, onClick, backdrop = backdrop)`
  48dp circle, icon 22dp, blur 4dp, lens 16/30dp, spacing 6dp, row
  padding h12/v4. Supply the backdrop sibling wherever the header sits
  over recorded content so buttons get real blur+lens like the pill.
- Top panels/boxes over content: `glassSurface(backdrop, shape)` defaults
  (blur 10dp, lens 24/36dp, SurfaceAlpha 0.62, rim white 0.45).
- In-content boxes/cards: `glassTint(RoundedCornerShape(18.dp), CardAlpha)`
  (0.96), category tile 64dp, icon box 36dp radius 10dp, press scale
  0.98 tween 120ms. Chips: ChipAlpha 0.94, single-line, scroll row.
- Search/panel boxes: PanelAlpha 0.92. Snackbar: glassTint 999dp PanelAlpha.
- Sheets/dialogs/menus: container `surfaceContainerLow` @ DialogAlpha
  0.97, menu shape 20dp min-width 220dp. Theme scheme containers OPAQUE.

## Tab pill (drag-slide, exact)
Padding h34/v10 + navigationBarsPadding, fillMaxWidth, min height
56dp, `glassSurface(backdrop, 999dp)`, clip 999dp, inner h6/v5.
Indicator: width 1/count, height 46dp, surface @0.92, 999dp, spring
damping 0.8 stiffness 500, position `(frac*count-0.5)` clamped.
Drag: `detectHorizontalDragGestures`, fraction = x/width,
`tabIndexForFraction` midpoint, haptic TextHandleMove on target
change, release commits, cancel keeps, tap clickable per item.
Item: weight 1, min 46dp, icon 20dp, label 11sp, selected SemiBold
alpha 1.0, unselected Normal alpha 0.88.

## Bottom action bar (exact)
Padding h14/v8 + navigationBarsPadding, shape 28dp,
`glassSurface(backdrop, shape, surfaceAlpha = PanelAlpha)`, inner
h6/v4. Item weight 1 min 56dp, icon 23dp, label 11sp/13sp,
disabled alpha 0.55, destructive = error colour + LongPress haptic.

## Toggle / slider
`GlassSwitch` / `GlassSlider` from Glass.kt verbatim — see token
table in LIQUID-GLASS.md. No stock Material switch/slider anywhere.

## Theme wiring
`CompositionLocalProvider(LocalGlassConfig provides
GlassConfig(enabled, clampGlassIntensity(intensity)))`; intensity
0.4–1.6 default 1.0; shapes xs10/s14/m20/l26/xl28; scheme containers
opaque (translucent scheme = sheet text show-through defect).

## Xscanner (Views) equivalent — same numbers, honest label
Tint alphas Surface 0.62 / Card 0.96 / Panel 0.92 / Chip 0.94 /
Dialog 0.97 / Fallback 0.94 on #FAFAFA light / #121212 dark; border
1dp (dark white 0.22, light black 0.10); specular rim white 0.45
1.5dp; shadow 0; toggle track 51×31 on #30C453@0.62 off neutral@0.34,
thumb 27 white@0.94 border white 0.7; pill indicator surface@0.92,
unselected alpha 0.88. Call it glass-style, never true refraction.
