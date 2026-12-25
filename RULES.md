# FileSpace — Rules

Binding on every agent/session. User instructions override this file;
this file overrides habit.

1. **Phase discipline.** Work only the approved step (ROADMAP.md). Step 1 =
   documentation only, no code/dependencies/repo. Stop at each gate.
2. **Preserve existing work.** Never delete/overwrite user files, prior
   docs, or working code to "start clean". Touch only `~/workspace/filespace/`
   unless the user names another scope.
3. **No fake features or data.** No placeholder numbers, fake accounts,
   simulated transfers, invented quotas/prices/versions/test results.
   Unsupported = hidden or explained. Unverified = `[!]` + what verifies it.
4. **Verify before claiming.** Platform/provider/policy claims from official
   docs with link + date. Compile success ≠ launch proof: icon/design
   builds get a launch-path audit (adaptive icon layers/densities/round/
   monochrome, manifest refs, splash, APK resources) and a cold-launch test
   or an explicit "launch unverified, device owed".
5. **User files are sacred.** Confirm destructive actions (count + size),
   prefer trash where supported, verify destination before deleting a move
   source, never auto-delete duplicates/junk, test destructive flows only
   on fixtures.
6. **Permissions honesty.** Never promise access Android forbids (other
   apps' private files, protected `Android/data`). Least privilege, ask in
   context, app useful when refused. No permission bypasses, no root.
7. **Secrets.** No tokens/keys/passwords in repo, docs, logs, chat, Room
   plaintext or backups. Logins via secure flows only. Keystore private,
   backed up, same key for every update; never in repo/zips.
8. **No main-thread I/O.** Streaming + bounded concurrency; cancellable
   long work; lazy lists; pagination. Smoothness is a feature.
9. **Design locks.** No yellowish/cream anywhere. No plain white stat-card
   grids. Rich full feature surface, not minimal shells. Compact readable
   lists. Approved prototype/design = exact lock, compared screen-by-screen
   against real screenshots before "done".
10. **Dependencies.** Only verified, maintained, licence-checked libraries;
    record licence + 16 KB alignment for native libs. No private provider
    endpoints, credential scraping, or embedded confidential secrets.
11. **APK naming.** `FileSpace-vX.Y.Z.apk` — `.apk` attached, never
    "FileSpace vX.Y.Z APK". Same package + signing key every update,
    versionCode always increases.
12. **Reporting.** State done / not-done / blocked plainly with evidence
    paths. Mock-verified ≠ live-verified. Silence is not approval; batched
    user lists are collected until they say done/update.
13. **No public release without explicit approval** — no Play submission,
    GitHub push/release, or store listing change on agent initiative.
14. **Docs stay true.** Behaviour change ⇒ same-change doc update
    (PRODUCT/TASK/CHANGELOG minimum). Feature IDs never renumbered.
