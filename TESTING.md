# FileSpace — Testing Plan

Step 1 spec, 2026-12-25. Rule: **mock-verified ≠ live-verified.** Every
result records which. No device was attached on 2026-12-25 (`adb devices`
empty) — all device verification below is owed, none claimed.

## 1. Layers

- **Unit (JVM):** domain logic, conflict resolution, batch rename, sync
  merge, treemap layout math, duplicate grouping, error mapping, capability
  gating, path/name validation, quota/format helpers.
- **Integration (JVM/Robolectric/instrumented):** Room DAOs + migrations
  (every version pair), DataStore, provider adapters against recorded/
  fake HTTP (MockWebServer-style), transfer engine against fake providers
  (failure injection: drop mid-stream, 429, 401, ENOSPC, kill process).
- **UI (Compose test):** navigation, selection, sheets/dialogs, states
  (empty/error/permission), settings persistence, TalkBack semantics.
- **Manual device:** real storage, SD/USB, permissions, providers with real
  accounts, screenshots light/dark/AMOLED, font scale 1.3×, landscape/
  tablet/foldable, TalkBack walkthrough. Evidence in `_qa-evidence/step-NN/`.

## 2. Fixtures

Deterministic fixture tree generator (Step 2): nested folders, 0-byte,
1-byte, 4 GB sparse (where FS allows), Unicode/RTL/emoji/long names,
dotfiles, duplicate sets (same size diff content; same content diff name),
corrupt images/PDFs, password ZIP, zip-slip archive, decompression bomb
(capped), APK sample, JSON/XML/CSV valid+malformed, deep tree (100 levels),
wide folder (10,000 files), symlink loop (where creatable). Fixtures live
in test code/assets, never in user storage; manual tests use a dedicated
`FileSpaceTest/` folder the user can delete.

## 3. Critical scenarios (must-pass per step)

- Permission denial/partial/revocation for media, SAF, all-files, usage
  access, notifications — app stays useful, states honest (STORAGE.md).
- Process death mid-transfer, mid-move, mid-scan, mid-extract: invariants
  hold (TRANSFERS.md §4), queue resumes.
- USB/SD removal mid-browse and mid-copy.
- Offline cloud: cached listing labelled, jobs wait, reauth flow.
- Rate limit / quota full / token revoked per provider (mock + live).
- Low storage: pre-check + ENOSPC mid-job.
- Conflict races: destination created between enqueue and execution.
- Archive attacks: traversal, bomb, huge entry count (SECURITY.md §5).
- Vault: wrong credential, auto-lock, import verify, uninstall warning.
- Sync: both-changed, delete-vs-modify, dry-run accuracy.
- Accessibility: TalkBack file row, treemap list alternative, 48dp audit,
  contrast measurement of DESIGN.md token pairs (script + record values).
- Themes/layouts: light/dark/AMOLED screenshots, edge-to-edge insets,
  predictive back, rotation/fold posture, dual-pane.
- Launch audit on any icon/design build: adaptive icon layers/densities/
  round/monochrome, manifest refs, splash theme, APK resource inspection,
  cold launch + update-over-previous-version launch. Compile ≠ launch proof.

## 4. Performance targets (measure, don't claim)

Targets to verify on a mid-range device (record device + Android version):
cold start to Home interactive; 10k-file folder first page render + scroll
frame time (no jank >16ms sustained); thumbnail scroll memory bounded;
storage scan throughput files/s; transfer overhead vs raw stream; index
query latency at 100k rows. Until measured, docs/UI claim none of these.
Baseline profile + macrobenchmark in Step 5.

## 5. Provider verification matrix

Per provider (CLOUD.md): mock adapter tests (contract suite shared by all
adapters) + live test with a real test account covering list/page, upload
small/large/resume-interrupted, download range, rename/move/copy/delete/
trash/restore, share create/revoke, quota, search, token expiry. Live
results dated in TASK.md; missing credentials = [!] blocked, never faked.

## 6. Release gates (Step 5)

Full regression, migration tests from first shipped schema, backup/restore
exclusion test, permission/declaration audit vs Play policy, Data Safety
accuracy, licence bundle completeness, signed APK/AAB install + update
path from previous version, 16 KB page-size check for native libs.
