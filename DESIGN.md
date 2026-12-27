## Liquid Glass supersession (2026-12-26, user order)

iPhone Liquid Glass System (kit: `design/LiquidGlassKit/`, extracted
from Luma Gallery v0.2.0) applied completely, over the reference
layout below (layout/labels/compact density/front actions unchanged):

- Tokens exactly as kit (`Glass.kt` GlassTokens): Surface 0.42,
  Fallback 0.78, Card 0.66, Panel 0.72, Chip 0.58, Dialog 0.90,
  Highlight 0.35, border 0.55 light / 0.22 dark, blur 10dp, lens
  20/28dp, button blur 4dp lens 12/24dp, shadows 12/3dp.
- Crash-safe topology: glass sibling ABOVE the recorded content
  layer, never inside it. Real recorded blur (platform RenderEffect,
  API 31+; AGSL lens refraction API 33+): floating Recent/Browse tab
  pill, folder selection/paste bars, photo/file preview bottom pill
  — max 2 real-blur surfaces per screen. Cards/tiles/chips/search/
  header icon buttons/breadcrumbs/FAB/video controls = translucent
  tint; dialogs/sheets/menus/snackbar/update = DialogAlpha tint via
  colour-scheme containers (separate windows, never recorded blur).
  VideoView is a SurfaceView that cannot be recorded, so video
  chrome is PanelAlpha tint (stated, not faked).
- Dependency reality: kit Backdrop 2.0.2 needs compileSdk 37.2 /
  AGP 9.1+ / Kotlin 2.4 / Compose 1.13; this app builds AGP 8.7.3 /
  Kotlin 2.0.21 / compileSdk 35 from a local mirror without them.
  Same system implemented natively in `Glass.kt` (GraphicsLayer
  recording + RenderEffect blur/vibrancy/lens) with the kit element
  API, so Backdrop can drop in behind that file later.
- Fallback: API <31, glass off, or any effect failure = tint
  (Fallback 0.78; cards near-opaque 0.97 when off). Settings →
  Appearance: Liquid Glass on/off + intensity slider 0.4x-1.6x
  scaling blur/lens. Colours adapt: light glass #FAFAFA, dark/AMOLED
  #121212, white border; no yellowish/cream; yellow folders/icon stay.

## v0.1.1 reference supersession (2026-12-25)
User supplied a reference screenshot and ordered the UI exactly like it. This supersedes the teal identity below for main browsing UI: white background (no cream), black/grey text, large bold titles, Type category cards (Docs amber, Images purple, Videos purple-blue, Music red), yellow Material folder rows with grey "MM/DD/YYYY | N items" subtitle + chevron, two-tab bottom bar (Recent / Browse), header search/tune/more icons. Dark/AMOLED keep layout with dark surfaces. Material Symbols Rounded icons throughout.

# FileSpace — Design System

Step 1 spec, 2026-12-25. Material 3 (incl. Expressive where stable in the
pinned Compose Material3) is the foundation, not the identity. Identity:
**deep teal + ink slate + coral signal**, dense readable file lists, folders
that are teal — never yellow. **Hard rule (user standing rule): no
yellowish/cream colours anywhere** — no cream backgrounds, no yellow folders,
no amber warnings (warnings use coral/red + icon + text). Plain white
stat-card grids are banned; surfaces are tinted and layered.

Research basis (accessed 2026-12-25): Material 3 + M3 Expressive
(https://m3.material.io/get-started), Compose Material3 incl. dynamic colour
(https://developer.android.com/develop/ui/compose/designsystems/material3),
adaptive layouts / window size classes
(https://developer.android.com/develop/adaptive-apps/guides/get-started-with-adaptive-apps),
edge-to-edge target 35+ / predictive back target 36
(https://developer.android.com/about/versions/15/summary,
https://developer.android.com/about/versions/16/behavior-changes-16).

## 1. Identity

- Name (working): FileSpace. Voice: plain, exact, no cleaner-app hype.
  Numbers always with units; "unknown" said out loud.
- Motif: layered rounded squares (places) with a cut corner — used in icon,
  empty states, treemap corner radius. No mascot.
- App icon direction: deep-teal rounded square, two overlapping folder/place
  shapes in teal-light + white, coral dot (transfer signal) bottom-right.
  Adaptive icon: foreground/background layers + monochrome variant; verify
  all densities + round + themed icon before any release (launch audit,
  RULES.md). Icon options to be judged honestly before user pick in Step 2;
  dated-looking options get replaced, not defended.

## 2. Colour tokens (exact)

Semantic tokens map to Material3 colour roles; components use tokens only,
never raw hex. Dynamic colour (API 31+) is opt-in in Settings and replaces
primary/secondary/tertiary families only — semantic danger/success/file-type
colours stay fixed so meaning never shifts.

### 2.1 Light
| Token | Hex | Use |
|---|---|---|
| primary | #0B6E63 | key actions, selected nav, links |
| onPrimary | #FFFFFF | text/icon on primary |
| primaryContainer | #C9EDE6 | selected rows/chips, tonal buttons |
| onPrimaryContainer | #063F38 | text on primaryContainer |
| secondary | #3E5C76 | secondary actions, breadcrumbs |
| onSecondary | #FFFFFF | |
| secondaryContainer | #D7E6F2 | category tiles, info surfaces |
| onSecondaryContainer | #1D3448 | |
| tertiary (signal) | #D64F2A | transfer activity, badges, FAB accent — sparing |
| onTertiary | #FFFFFF | |
| tertiaryContainer | #FBDCD2 | transfer banners |
| onTertiaryContainer | #5C1E0C | |
| background | #F4F7F7 | app background (cool grey-teal tint, not cream) |
| onBackground | #14201F | primary text |
| surface | #FFFFFF | sheets, dialogs, cards |
| onSurface | #14201F | |
| surfaceVariant | #DEE8E6 | list section headers, search field |
| onSurfaceVariant | #3C4C4A | secondary text, metadata |
| surfaceContainerLow | #EDF3F2 | home section surfaces |
| surfaceContainer | #E3ECEA | bottom bar, rails |
| surfaceContainerHigh | #D8E4E1 | pressed/hover emphasis |
| outline | #6E7F7C | borders, dividers strong |
| outlineVariant | #B9C8C5 | hairlines |
| error | #B3261E | destructive, errors |
| onError | #FFFFFF | |
| errorContainer | #F9DEDC | error banners |
| onErrorContainer | #410E0B | |
| success | #1E7A34 | completed, verified |
| warning | #C2510F | caution (burnt orange, never yellow/amber) |
| scrim | #0A1514 @ 40% | modal scrim |

### 2.2 Dark
| Token | Hex |
|---|---|
| primary | #4FD8C4 |
| onPrimary | #00382F |
| primaryContainer | #0A5A50 |
| onPrimaryContainer | #A7F0E2 |
| secondary | #A8C6DE |
| onSecondary | #16324A |
| secondaryContainer | #2C4A63 |
| onSecondaryContainer | #D7E6F2 |
| tertiary | #FF9B78 |
| onTertiary | #571E08 |
| tertiaryContainer | #7A2E14 |
| onTertiaryContainer | #FFDBCF |
| background | #0E1514 |
| onBackground | #DCE8E5 |
| surface | #131C1B |
| onSurface | #DCE8E5 |
| surfaceVariant | #2A3836 |
| onSurfaceVariant | #B4C6C2 |
| surfaceContainerLow | #16201F |
| surfaceContainer | #1B2726 |
| surfaceContainerHigh | #243231 |
| outline | #84968F |
| outlineVariant | #35443F |
| error | #F2B8B5 |
| onError | #601410 |
| errorContainer | #8C1D18 |
| onErrorContainer | #F9DEDC |
| success | #7BD88F |
| warning | #FFB27A |

### 2.3 AMOLED (optional, dark variant)
background #000000, surface #050807, surfaceContainerLow #0A0F0E,
surfaceContainer #0E1413, surfaceContainerHigh #161E1C, onBackground/
onSurface #E2EDEA, outlineVariant #232E2B; all other tokens = dark.
AMOLED is a Settings toggle under Theme=Dark, not a fourth theme.

### 2.4 File-type colours (icon tile background / glyph), both themes
Folder: bg #0B6E63→#12877A gradient, glyph #FFFFFF (dark: #0A5A50→#0F766E).
Image #7C4DBD, Video #3949AB, Audio #C2187A, PDF #C62828, Document #1565C0,
Spreadsheet #2E7D32, Presentation #AD4E00, Archive #546E7A, APK #1B7A43,
Code #00838F, Text #455A64, Unknown #607D8B. Glyph always white on tile.
Treemap palette: teal/blue/slate/coral/violet/green families, 8 hues ×
3 depths, assigned by category then depth; labels contrast-checked.

Contrast: body text ≥4.5:1, large text/icons ≥3:1 against their surface in
both themes; verify token pairs with a script in Step 2 and record results
in TESTING.md evidence — do not claim pass before measuring.

## 3. Typography

- Display/headline: bundled variable font **Plus Jakarta Sans** (OFL-1.1 —
  licence text verified and bundled in Step 2 before shipping; fallback:
  system sans). Body/UI: **Inter** (OFL-1.1, same gate) or system sans if
  bundling is rejected for size. Mono (paths, hashes, sizes in properties):
  system monospace.
- Scale (sp, line-height): displaySmall 36/44, headlineMedium 28/36,
  headlineSmall 24/32, titleLarge 22/28, titleMedium 16/24 (600),
  titleSmall 14/20 (600), bodyLarge 16/24, bodyMedium 14/20,
  bodySmall 12/16, labelLarge 14/20 (600), labelMedium 12/16 (600),
  labelSmall 11/16 (600, +0.5 tracking, uppercase only for section labels).
- File names: bodyMedium→15sp in list rows (compact-readable), max 2 lines
  list / 2 lines grid, ellipsize end, never shrink-to-fit. Metadata
  bodySmall onSurfaceVariant. Sizes/dates use tabular figures where the font
  supports it. Respect system font scale to 1.3×+ without clipping (rows
  grow; metadata wraps under name).

## 4. Spacing, radii, elevation, density

- Spacing scale (dp): 4 / 8 / 12 / 16 / 20 / 24 / 32 / 40 / 48. Screen edge
  padding 16 compact, 24 medium, 32 expanded. Section gap 24, card padding
  16, row horizontal padding 16, icon-to-text 12.
- Radii: xs 6 (chips small), sm 10 (file tiles, thumbnails), md 14 (cards,
  category tiles), lg 20 (sheets top, dialogs), xl 28 (FAB, search pill),
  full (pills, avatars). Cut-corner motif only on icon/empty-state art.
- Elevation: tonal first. Level 0 background, 1 surfaceContainerLow cards,
  2 surface + 1dp shadow (menus), 3 sheets/dialogs + 3dp. No heavy shadows.
- Density: list row min-height 60dp (thumb 40), compact option 52dp
  (thumb 32), details row 68dp with 3 metadata lines. Grid cell min 104dp
  compact (auto-fit columns), thumb aspect 1:1 images / 4:3 folders.
  Touch targets ≥48dp regardless of visual density (BUTTONS.md).

## 5. Iconography

Material Symbols Rounded (Apache-2.0), filled for selected nav, outlined
otherwise; 24dp default, 20dp inline, 40dp file tiles (glyph 22). Provider
marks: use provider brand assets only per their brand rules (CLOUD.md);
otherwise initial-letter avatar in provider-neutral colour — never redraw a
logo from memory. File-type glyphs per §2.4.

## 6. Motion

- Durations: 120ms micro (press, chip), 220ms standard (sheet, tab),
  320ms emphasized (screen, treemap drill). Easing: M3 emphasized
  cubic-bezier(0.2,0,0,1) enter, (0.3,0,1,1) exit; spring for selection
  check + FAB only. Predictive-back system animation honoured.
- List item placement animation on sort/filter (no full re-layout flash);
  transfer progress animates width, never jumps backwards. Reduce-motion:
  honour animator duration scale 0; no parallax, no auto-playing animation.
- Smoothness is a feature: thumbnail decode off main thread, placeholder =
  file-type tile (no shimmer over lists), scroll state preserved per tab.

## 7. System bars and insets

Edge-to-edge always (target 36: no opt-out). Status/nav bar transparent,
icons adapt to theme; content pads for insets; bottom bar sits above nav
inset with surfaceContainer fill; keyboard insets push sheets/search.
Fullscreen only in media/image preview (tap toggles chrome, swipe-down exits).

## 8. States (every screen, LAYOUT.md wireframes)

- Loading: skeleton rows only for first load of predictable lists; spinner +
  label for actions; determinate progress for scans/transfers.
- Empty: motif art + one-line reason + one primary action (e.g. "No files
  here yet — Add a folder"). Never a blank screen.
- Error: icon + plain cause + Retry + (details expander with technical
  error for bug reports). Permission: what is blocked, why, Grant/Open
  settings + Continue without. Offline: banner + cached content labelled
  with age. Partial: "Showing 1,200 of 4,300 — load more / some items hidden
  by permission".

## 9. Accessibility

TalkBack: rows read "name, type, size, modified date, selected/not";
actions via custom actions + action sheet; treemap list alternative
(STORAGE-009); focus order = visual order; headings marked; colour never
the only signal (icons + text for status); contrast per §2.4; targets
48dp; font scaling; RTL mirroring (breadcrumbs, back affordance, progress).
