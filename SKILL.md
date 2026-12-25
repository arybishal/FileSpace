# FileSpace — Project Workflows (agent skill)

Prerequisites for all: read AGENTS.md/RULES.md/TASK.md; confirm approved
step; inspect git status + last verified build. Verification = evidence
(test output, screenshot path, device + Android version), not assertion.

## UI work
1. Research first (Material 3/adaptive guidance, file-manager patterns);
   narrate what's being researched. 2. Spec against DESIGN/LAYOUT/BUTTONS/
   COMPONENTS tokens — no raw hex, no yellowish/cream, 48dp targets.
3. Build full feature surface + all states (loading/empty/error/permission/
   offline). 4. Screenshot light/dark/AMOLED, compact + expanded, font
   1.3×; compare against spec/prototype screen-by-screen; fix drift.
5. TalkBack labels + focus order check. Evidence: `_qa-evidence/step-NN/`.

## Provider adapter (cloud/network)
1. Re-verify official API docs + licence + review gates; update CLOUD.md
   matrix first. 2. Implement contract (ARCHITECTURE.md §4) + capability
   flags; map errors to `PlaceError`. 3. Pass shared contract test suite
   against fake/recorded HTTP. 4. Live test with real test account
   (TESTING.md §5) or mark `[!]` blocked — never fake success.
5. Capability-gate UI; unsupported actions hidden/explained.

## Transfers / sync changes
1. State invariant being protected (move safety, conflict, resume).
2. Failure-injection tests: kill process, drop network, 429/401, ENOSPC,
   destination race. 3. Verify source/destination end-state, not just UI.
4. Update TRANSFERS.md + TASK.md with mock vs live evidence.

## Room schema / migration
1. Edit entities + bump version + explicit migration; export schema.
2. Migration test every shipped version → new. 3. No destructive fallback
   in release. 4. Update DATABASE.md same change.

## Testing & screenshots
Fixtures per TESTING.md §2 in dedicated test folder only. Capture actual
screenshots from running app; inspect them (clipping, contrast, insets,
states) before reporting. No device = say verification owed, ask user for
screenshot; never claim visual pass unseen.

## Debugging
Reproduce with fixtures → root cause → smallest fix → regression test →
verify affected flow + neighbours. Believe user screenshots/recordings over
code reading; diagnose every visible problem incl. our own faults; never
report a circled item fixed without evidence it renders/behaves.

## Release (Step 5 / any APK)
1. Version bump (code always up), changelog, licence bundle check.
2. Launch-path audit (icon layers/densities/round/monochrome, manifest,
   splash, APK resources) + cold launch + update-over-previous launch.
3. Sign with the lasting key (private, backed up); name
   `FileSpace-vX.Y.Z.apk`. 4. Scan repo/release for secrets/keystore.
5. Verify asset exists where promised (version + size). No publish/push
   without explicit approval.

## Documentation
Behaviour change ⇒ PRODUCT/TASK/CHANGELOG + relevant spec updated same
change. New claims need official source + date or `[!]` unverified.
Feature IDs stable; deprecate, never renumber.
