# LiquidGlassKit v2 — iPhone Liquid Glass System (2026-12-27)

Bishal's reusable translucent glass kit. **v2 supersedes v1** with rules
R1–R14 from the MUVI/Samachar/TechKura/FileSpace rollout defects:
visible water-lens edge bend, drag-slide tab pill, single surface only,
near-opaque sheets, readable contrast, chips never wrap, no ghost
transitions, crash-safe topology, guarded startup + launch audit,
front icons, translucent iPhone glass toggle (drag-thumb, spring).

## Use

1. Give Muse this zip (or say **"iPhone Liquid Glass System"**).
2. Follow `LIQUID-GLASS.md`: rules R1–R14, tokens, elements, topology,
   verification checklist. Wherever the kit is already used, v2 applies
   automatically on the app's next update.
3. Rename packages in `resources/*.kt` to the app package.

## Contents

- `LIQUID-GLASS.md` — rules, tokens, elements, checklist
- `CHANGELOG.md` — v1 → v2 changes with defect sources
- `resources/DesignTokens.kt` — v2 tokens (`Glass.KitVersion = "2.0.0"`)
- `resources/GlassElements.kt` — drag pill, glass toggle, rim, sheet, chips
- `resources/UpdateCard.kt` — tint glass update dialog
- `resources/gradle-dependencies.txt` — Backdrop dependency + native fallback note

Canonical: `~/workspace/design/LiquidGlassKit-v2/` + `LiquidGlassKit-v2.zip`.
App copies (FileSpace/MUVI `design/`) hold the same v2 zip. No secrets.
Backdrop © Kyant0, Apache-2.0.
