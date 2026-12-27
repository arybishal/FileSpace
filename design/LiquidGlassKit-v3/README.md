# LiquidGlassKit v3.0.0

Exact copy of the user-approved FileSpace v0.3.0 transparent/Liquid
Glass implementation. Implement EXACTLY same everywhere (buttons, top
boxes, bars, pill, cards, sheets, toggle) — never a lighter copy.

- `LIQUID-GLASS.md` — R0 exact-copy rule + exact token table + topology
- `resources/Glass.kt` — byte-identical shipped FileSpace Glass.kt
  (sha256 9463cd45…bea75); copy verbatim, change only `package`
- `resources/EXACT-USAGE.md` — tab pill / bottom bar / top buttons /
  sheets usage values extracted from FileSpace App/Components
- `CHANGELOG.md`

Apps: Samachar, TechKura, MUVI, FileSpace (Compose, verbatim);
Xscanner (Views glass-style, same numeric values, honest label).
No extra dependency: native GraphicsLayer + RenderEffect (API 31+)
+ AGSL lens (API 33+), tint fallback below.
