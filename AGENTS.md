# FileSpace — Agent Guide

## Reading order (every session)
1. This file → RULES.md → TASK.md (current phase, blockers, next task)
2. ROADMAP.md (approved scope) → PRODUCT.md (feature IDs)
3. Spec for the work at hand: DESIGN/LAYOUT/BUTTONS/COMPONENTS (UI),
   ARCHITECTURE/DATABASE (code), STORAGE (local/permissions), CLOUD
   (providers), TRANSFERS (queue/sync), SECURITY, TESTING.
4. SKILL.md workflow for the task type. PROMPTS.md = original user pack.

## Session continuity
- Inspect before acting: docs state, git status (once a repo exists),
  last verified build/commit in TASK.md, `_qa-evidence/` for screenshots.
- Preserve existing work; smallest change that fixes the issue; no
  unrelated refactoring inside a bug fix or milestone.
- Update TASK.md statuses (`[ ]` pending, `[~]` in progress, `[x]`
  verified, `[!]` blocked) and CHANGELOG.md (verified changes only, dated)
  in the same change as the work.
- Handoff = TASK.md header (phase, last verified, blockers, next task) +
  a plain report: done / not done / blocked / evidence paths / decisions
  needed. Never claim device/live verification that didn't happen.

## Approval gates
- Step boundaries (ROADMAP.md) need explicit user approval to cross.
- Decisions D-1…D-8 (PRODUCT.md §9) gate Step 2 start.
- Public release/push/publish: explicit approval each time (RULES.md 13).
- Batched user change lists: collect, acknowledge each, build/update only
  when user says done/update — direct fix orders override the batch.
- When user says stop: stop cleanly, record state, wait for them to reopen.

## Environment (verified 2026-12-25)
JDK Temurin 17.0.21.1 `~/workspace/toolchains/jdk17` (set JAVA_HOME; not on
PATH). Android SDK `~/workspace/toolchains/android-sdk` (platforms 35/37,
build-tools to 37, adb 37.0.3; no android-36 platform yet). Gradle 8.9 /
9.3.1 present; wrapper pins per AGP. No device attached 2026-12-25.
Detail: ARCHITECTURE.md §10.
