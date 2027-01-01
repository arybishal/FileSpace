# Android Test report - FileSpace v0.4.3 | 2027-01-01

Build: signed release | FileSpace-v0.4.3.apk 1,877,843 B |
sha256 e5779342…9283 | code 20/0.4.3 | fingerprint match v0.4.2: YES
(4f900c6c…e130e both, apksigner) | zipalign 16K OK |
launchable MainActivity, icon res present (aapt2) |
no `layoutParams as` casts.
Devices: none here | phone test: pending
Startup: NOT RUN (no device) | size vs v0.4.2: same bytes
(1,877,843), R8/resource shrink absorbed the additions.

Scope: skills comparison P1+P2 implement (SKILLS-COMPARISON-2027-01-01.md).
Tests: 170 run / 2 skipped / 0 fail (was 165; +5 MotionTest).
First build attempt OOM-killed daemon under parallel-build memory
contention; retry assembleRelease BUILD SUCCESSFUL (21m23s, cell
contention). Lint NOT RUN (mirror lacks lint deps, as before).

| Rule | Sev | Result | Evidence | Fix |
|---|---|---|---|---|
| R01 clean build | B | PASS* | testDebugUnitTest 170/2/0 + assembleRelease success; *lint NOT RUN | lint when mirror has deps |
| R02 nothing fake | B | PASS | reduced-motion/transparency real settings; skeleton/anchored menu real | - |
| R03 secrets | B | PASS | no new secrets; keystore untouched/excluded | - |
| R06 unit tests | H | PASS | MotionTest: tokens, item cap, worst-case names/counts/dates | - |
| R09 edge/worst-case | H | PASS (static) | safeDisplayName bidi/zero-width strip, emoji/Nepali/RTL kept, 200-char, 9999 count; phone screenshot NOT RUN | phone pass |
| R19 permissions | H | PASS | no new permissions | - |
| R20 privacy/policy | B | FAIL (known) | Play deferred: targetSdk 35<36, Data safety open | user Play decision |
| R25 size/release | H | PASS | same size, version bumped code+name+changelog, APK name exact | - |
| R26 responsive | H | NOT RUN | 48dp hitboxes code-verified; 200% font no device | phone pass |
| R27 accessibility | M | PASS (static) | reduce motion/transparency toggles, tnum, tracking, hitbox >=48dp; TalkBack NOT RUN | phone pass |
| R30 release | B | NOT RUN | GitHub push/release = parent; install-over unproven | parent + phone |
| Device rules R07-R11,R21-R24,R28 | H | NOT RUN | no device/emulator here | phone check below |

Skills rows closed this build: #1 item cap 500, #2 motion tokens
(no duration literals outside Motion.kt except tween(0) off-path),
#4 anchored menus, #6 reduced motion/transparency, #7 press scale,
#13 skeleton + reserved rows, #14 tnum, #15 date helper,
#16 press scale glass/viewer, #17 worst-case tests+safe names,
#18 glass stacking audit + scroll-edge fade, #19 viewer scrim,
#20 tracking tokens, #22 toast unify (replace-current),
#23 48dp hitboxes.
Still open: #8/#9 gesture velocity (phone), #10 rubber-band editor,
#24 jank/decode perf (phone), #28 taste lint, R20/R30 above.

Blockers open: R20 Play, R30 publish/phone. High open: device NOT RUNs.
Phone check: 1) install over v0.4.2 opens/icon 2) Settings Reduce
motion/transparency toggles 3) Gallery/Cloud loading skeleton,
anchored ⋮ menu grow-from-trigger 4) press scale + 48dp buttons
5) long/emoji filename rows, 200% font.
Verdict: NOT READY - static-verified only, phone test pending.
