# Skills repo vs FileSpace v0.4.2 — side-by-side comparison (2027-01-01)

Source: https://github.com/arybishal/skills (Emil Kowalski design/motion skills, cloned
2027-01-01, 17 skills + ui/performance cheatsheets). **Details only — no code changed.**

**Honest framing first:** this repo is mostly **web / React Native / Swift** design-motion
skills. FileSpace is **native Kotlin/Compose**. So the *principles* transfer (motion feel,
gestures, layout shift, worst-case data, materials), the *code/recipes mostly do not*.
Skills with no FileSpace application are marked N-A with why — not forced.

FileSpace evidence = v0.4.2 code (code 19), APPFULLTEST-v0.4.1, MASTER-CHECKLIST-AUDIT,
phone screenshots 2026-12-29/30. Phone launch/feel still unverified — several rows below
can only be closed on device.

## Summary score

| Area | Skills | FileSpace today | Biggest gap |
|---|---|---|---|
| Motion quality | emil-design-eng, improve-animations, choreograph, apple-design | Animations exist everywhere (80 animation refs), springs on tab pill/toggle, 240ms nav, animateItem | No motion tokens; durations scattered (120/160/200/240/700ms); no interrupt test |
| Gestures | gestures, apple-design, animate-expo | Swipe pager, drag-slide tab pill, pull-to-refresh, pinch zoom | Sheet drag velocity/snap untested; no swipe-to-dismiss anywhere |
| Layout stability | fix-layout-shift, break-ui | Compact rows fixed after screenshot bugs; ellipsis 1-line | No worst-case data test suite; thumbnail load shift unmeasured |
| Materials | apple-design | Liquid Glass kit v3 exact, real blur+lens, vibrancy | Stacked translucent surfaces audit; scroll-edge fade missing |
| Feedback | ask-sonner, apple-design | Snackbar undo-delete, toasts, haptics | Toast/snackbar consistency, promise-style progress toasts |
| Process | prototype, ui-research, learn-taste, pick-ui-library | Prototype-lock workflow already user rule; DESIGN.md exists | Taste rules not lint-checked; library choices undocumented per feature |
| N-A | write-swift, ask-emil, find-me-a-prompt, animation-vocabulary, mobile-native (web), animate-expo (RN code) | — | Principles only (see rows) |

## Side-by-side detail

| # | Skill rule | FileSpace current evidence | Gap | Improvement | Priority / effort |
|---|---|---|---|---|---|
| 1 | emil: animate only with purpose; frequent actions little/no animation | Tab/nav/folder/preview animate; selection bars animate | Every list item animateItem may be too much on 10k folders | Audit frequency tiers; disable item animation >500 items | P1 / S |
| 2 | emil: ease-out entrances, never ease-in; <300ms UI | FastOutSlowIn 240ms nav; sheets 200/160ms | Mixed easings, 700ms tween in MenuScreens:999 unexplained | Motion tokens file (durations/easings/springs), replace literals | P1 / M |
| 3 | emil: never scale(0), start 0.9–0.97 + fade | Tile press scale exists (ExtraScreens:138) | Dialog/sheet entrances not audited for scale origin | Entrance audit vs rule | P2 / S |
| 4 | emil: popover/menu origin = trigger | Menus are sheets/dialogs centred/bottom | ⋮ menus don't grow from ⋮ | Anchored dropdown where menu is small | P2 / M |
| 5 | emil: exit same path, slightly faster | Sheet exit 160 < enter 200 ✓; nav slide symmetric ✓ | Viewer chrome exit path untested | Keep; verify on phone | P2 / S |
| 6 | emil/apple: reduced motion ships with animation | Animations-off respected (system setting) | No in-app reduced-motion toggle; transparency reduction missing | Settings toggle: reduce motion / reduce transparency (glass→frostier) | P1 / M |
| 7 | apple: respond on pointer-down, continuous feedback | Ripple + tile press; long-press highlight existed before selection (bug history) | Press feedback consistency on glass buttons unmeasured | Press-state audit all glass controls | P1 / S |
| 8 | apple/gestures: 1:1 tracking, velocity handoff, interruptible | Tab pill drag-slide spring 0.8/500; pager swipe; pinch zoom | Sheets (sort/New/⋮) drag-dismiss velocity unknown; animation interrupt (rapid back) untested | Gesture test pass on phone; spring-seeded sheet dismiss | P0* / M (*phone) |
| 9 | gestures: dismiss on distance OR velocity; flick-back cancels | Bottom sheets Material default | Not verified | Verify; custom only if default fails | P2 / S |
| 10 | gestures: rubber-band soft boundaries | Lazy lists overscroll default; pager edge behaviour default | Editor crop/straighten boundaries hard-stop | Rubber-band in editor sliders/crop | P2 / M |
| 11 | choreograph: group motion reads as one; stagger sparingly | animateItem in gallery/archive; tab slide | Stagger on folder open may feel slow on big folders; hero/category entrance none | Cap stagger count; category tile entrance once | P2 / S |
| 12 | improve-animations: audit/remove unneeded motion | Animations added by user order everywhere | No removal audit done | Run audit list, remove motion that delays task (e.g. selection bar) | P1 / S |
| 13 | fix-layout-shift: content must not jump when data/images arrive | Thumbnails async; counts load after list (Docs count bug history); storage bars load async | Skeleton/placeholder sizes not reserved everywhere; count text shifts | Reserve thumbnail box (done grid?), skeleton rows, tabular numbers for sizes/counts | P1 / M |
| 14 | ui-cheatsheet: tabular-nums for changing numbers | Sizes/dates/progress % plain font | Progress % and size columns jitter | FontFeature tnum on meta/progress/counter | P2 / S |
| 15 | ui-cheatsheet: absolute date after a week | Recent uses Today/date mix ✓ (screenshot) | Verify all surfaces same rule | Date-format single helper audit | P2 / S |
| 16 | ui-cheatsheet: press scale 0.97 | Tile press exists | Glass buttons/chips maybe none | Add to GlassButton/chips | P2 / S |
| 17 | break-ui: worst-case data (long names, emoji, RTL, huge counts, empty) | Long folder names wrapped (fixed); ellipsis now | No systematic worst-case pass: 200-char name, emoji name, Nepali/RTL name, 0-byte, 9999 items, empty album/cloud | Worst-case test folder + screenshot pass; unit tests for name/size formatting | P1 / M |
| 18 | apple materials: translucent nav, content scrolls under; never stack light-on-light; scroll-edge fade | Glass v3 tab pill/bars, content under pill (clearance added) | Glass sheet over glass bar stacking; hard divider under headers; no scroll-edge blur fade | Stacking audit; scroll-edge gradient under top bars | P1 / M |
| 19 | apple: vibrancy/contrast over blur | Kit tokens contrast-tested on paper; Recent tab low-contrast fixed v0.3.0 | Over busy photos (viewer bar) contrast untested | Viewer bar scrim/vibrancy check on bright photo | P1 / S |
| 20 | apple typography: tracking size-specific, Dynamic Type | Theme type scale compact; no letterSpacing tokens | Large headings tracking default; font-scale 200% untested (appfulltest NOT RUN) | Tracking tokens; large-font screenshot pass | P1 / M |
| 21 | apple feedback: status/completion/warning/error; undo over confirm | Undo-delete snackbar ✓; consent-before-delete ✓; progress+cancel ✓ | Copy/move completion feedback consistency; error toasts vs dialogs mixed | Feedback matrix doc + unify | P2 / S |
| 22 | ask-sonner: toast system (promise/loading/update/dismiss) | Snackbar+Toast mixed (11 refs) | No single toast system; long ops use notification+dialog | One in-app toast/snackbar host, loading→success update pattern | P2 / M |
| 23 | mobile-native principles: safe areas, tap targets ≥44, no sticky hover | Bottom nav/safe clearance; compact rows | Some 38dp icon buttons <44dp target (PDF bar) — visual small ok, hitbox must be ≥48dp | Hitbox audit (sizeIn min 48dp, visual stays compact) | P1 / S |
| 24 | performance cheatsheet: animate transform/opacity, virtualize, blur <20px | Lazy lists ✓; glass blur 10dp, max 2 real-blur/screen ✓ | Recomposition hotspots unmeasured; thumbnail decode size audit partial | Perf pass: jank stats on phone, decode-size check | P1 / M |
| 25 | animate-expo principles: motion off main thread, haptics on snap | Compose animations GPU; haptics on tab drag | Haptic consistency (selection, slider centre, delete) partial | Haptic map: snap/commit/error only | P2 / S |
| 26 | prototype: multiple variants behind picker | User workflow: samples→pick→lock (icon/logo) ✓ already | In-app variant switcher for design A/B not present (not needed) | Keep current workflow | — |
| 27 | ui-research: research best apps, exact values before build | User rule research-before-design ✓ | Research notes not saved per feature | Save research note in DESIGN.md per big feature | P2 / S |
| 28 | learn-taste: corrections → rules with why | DESIGN.md + kit rules R0–R14 + memory locks ✓ strong | Rules not machine-checked (lint) | Custom lint/grep checks: glass tokens, duration literals, yellow bg | P2 / M |
| 29 | pick-ui-library: curated library over hand-rolled | Hand-rolled OOXML parser, BG flood-fill (mirror limits, honest) | Each hand-roll lacks written library-rejection note | Decision log in ARCHITECTURE.md | P2 / S |
| 30 | animation-vocabulary / ask-emil / find-me-a-prompt | Naming/router/prompt skills | No app gap | Use vocabulary in future motion requests | N-A |
| 31 | write-swift | Swift only | No app gap | — | N-A |

## Recommended order (when user says implement)

1. **P1 quick wins (S):** motion tokens, tnum numbers, press scale glass, hitbox ≥48dp,
   date helper audit, feedback matrix.
2. **P1 medium:** reduced motion/transparency toggle, layout-shift skeletons,
   worst-case data pass, glass stacking + scroll-edge fade, typography tracking + 200% font.
3. **Phone-gated:** gesture velocity/interrupt test, jank/perf, viewer contrast on bright photo.
4. **P2:** anchored menus, rubber-band editor, toast host unify, taste lint checks.

## What FileSpace already does better than the skills ask

- Real Liquid Glass (blur+lens refraction) beyond web backdrop-filter recipes.
- Consent-before-delete + undo + recycle bin (apple Agency/Forgiveness).
- Exact scroll restore, one-Back, front-icon one-handed rule — stricter than mobile-native.
- Honest unavailable labelling (BG AI, RAR/7z, legacy DOC) — no fake features.
