# FileSpace — Transfers & Sync

Step 1 spec, 2026-12-25. Covers TRANSFER-001…011, SYNC-001…004.
Provider-specific limits live in CLOUD.md; this file is the engine design.

## 1. Model

A **job** = user intent (copy/move/upload/download of N items, folders
expanded to items with relative paths). Jobs and items persist in Room
(DATABASE.md) before any byte moves. Queue executes with bounded concurrency
(default 3 jobs, 1 stream per job; Settings 1–6), FIFO with user reorder/
prioritise. Every state transition is persisted, so process death, reboot
or app update resumes from DB truth, not memory.

## 2. Execution paths (chosen per item, shown in job detail)

1. **Server-side copy/move** — same provider, capability present: one API
   call, no device bandwidth. Preferred always.
2. **Local direct copy** — same volume: stream copy or `Os.rename` for
   same-filesystem move (atomic); cross-volume = copy+verify+delete.
3. **Streamed transfer** — download stream → upload stream through device
   (cross-cloud, cloud↔network, local↔cloud). Buffer-bounded; if upload
   needs size upfront and source size unknown, spool to cache file first
   and say so (data + storage cost). Metered-network warning (TRANSFER-006/007).
4. **Resumable session** — provider chunked upload / HTTP range download
   where supported (CLOUD.md matrix); resume token persisted per item.

## 3. Safe commit

Destination written to temporary name (`.filespace-part-<id>`) or provider
draft/session, then renamed/committed on completion where the provider
supports it. Where it doesn't (some WebDAV/S3), final-name write is used
and partials are marked in history + cleaned on cancel. Replace-conflict:
write temp → verify → swap, so a failed replace never destroys the original.

## 4. Move safety (TRANSFER-010)

Source deleted only after destination verified: size match always; checksum
match where provider exposes one (else optional local hash for local→local).
Kill-mid-move invariant: source intact OR destination complete — tested by
process-kill fixtures (TESTING.md). Cross-provider "move" = copy + verify +
delete, labelled as such.

## 5. Conflicts (TRANSFER-003)

Detected at enqueue (pre-check listing) and again at execution (race-safe).
Policies: Ask (default for interactive), Skip, Replace, Keep both
(`name (1).ext`, incrementing). Ask shows ConflictDialog (COMPONENTS.md)
with apply-to-all. Folder conflict merges contents item-wise. Sync
conflicts are separate (§9) and never use replace silently.

## 6. Retry, pause, cancel (TRANSFER-004/005)

Transient errors (network, 5xx, rate-limit with Retry-After): exponential
backoff 5s→15s→45s→2m→5m cap, max attempts per session then job waits for
user/network. Auth-expired pauses job + prompts reauth (CLOUD-008), never
fails-and-discards. Pause: streams stop at chunk boundary, resume token
kept. Cancel: partial destination deleted or marked; source untouched.
Network change: metered policy re-evaluated; Wi-Fi-only jobs pause with
"waiting for Wi-Fi" state, auto-resume (TRANSFER-007).

## 7. Background execution limits (verified 2026-12-25)

- WorkManager: normal worker max ~10 min per execution
  (https://developer.android.com/reference/androidx/work/CoroutineWorker);
  long-running work promotes to foreground service via `setForeground()`
  (https://developer.android.com/develop/background-work/background-tasks/persistent/how-to/long-running).
- FGS type `dataSync` (upload/download/local processing) requires
  `FOREGROUND_SERVICE` + `FOREGROUND_SERVICE_DATA_SYNC`; type mandatory
  target 34+ (https://developer.android.com/develop/background-work/services/fgs/service-types).
- **Android 15 (target 35+): dataSync FGS capped at 6 hours per 24h in
  background**; system calls `onTimeout()`, service must stop; foregrounding
  the app resets (https://developer.android.com/develop/background-work/services/fgs/timeout).
  Design: chunk/resume so timeout = pause, not failure; UI explains.
- FGS cannot generally start from background (API 31+): transfers start
  from user interaction; scheduled sync uses WorkManager constraints and is
  labelled best-effort (SYNC-004).
- Expedited work quota is system-managed, numeric value unpublished
  [!] unverified — do not design around a number; use for short jobs only.
- Notification: ongoing progress with Pause/Cancel actions; completion/
  failure notifications grouped; `POST_NOTIFICATIONS` asked in context.

## 8. Progress, history, integrity (TRANSFER-008/009/011)

Progress = bytes done/total (total may grow as folders expand — show item
counts too), speed = rolling average, ETA only when stable. History keeps
job summary, per-item failures with plain reason + technical detail,
verification level (size-only / provider checksum / full hash), data used
for streamed jobs. Low storage: pre-check destination free space vs job
size (warn, allow override for streamed), ENOSPC mid-job fails item cleanly,
partials marked, queue continues with other jobs.

## 9. Sync design (SYNC-001…004) — separate from transfers

- **One-way backup/download:** mirror source→dest with preview; deletions
  propagate only if user enables per profile (default OFF); versioned
  keep-deleted option where provider trash exists.
- **Two-way:** three-way merge against `sync_state` baseline
  (DATABASE.md): local change only → upload; remote change only →
  download; both changed → conflict (keep both default, user resolves);
  delete vs modify → conflict, never silent delete. Change detection:
  size+mtime fast path, hash/version-token confirmation where available;
  provider change feeds/delta APIs where official (CLOUD.md), else listing
  diff — cost stated for large trees.
- **Preview/dry-run mandatory** before first run and available always
  (SYNC-003): exact op list grouped add/update/delete/conflict.
- **Scheduling:** WorkManager periodic + constraints (Wi-Fi/charging),
  best-effort labelling, last-run report. No exact-time promises.
- Sync never runs on a place needing reauth; it pauses and notifies.

## 10. Failure honesty

Every failure surfaces: what item, which stage, plain reason, retry action,
whether source/destination are safe. "Transfer complete" only when all
items verified; partial success is reported as partial with counts.
