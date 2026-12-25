# Android Unified File & Cloud Manager: Coding Agent Prompts

Copy Prompt 1 into your coding agent in the project directory. The remaining prompts authorize one milestone at a time. Working name: FileSpace, unless the repository already has a name.

## Prompt 1: Master blueprint and documentation (Step 1 only)

Act as lead Android architect, product designer, Kotlin engineer and QA lead. Inspect the repository, Git status, existing code, SDK/JDK and available devices. Preserve existing work. If new, plan a native Android app. Build a complete local-first file manager with cloud drives, network storage, visual storage analysis and reliable transfers. No application code, dependency installation or implementation in this step. Create detailed actionable documentation, using existing equivalent files where possible. Do not invent APIs, versions, permissions or test results. Verify current official Android, provider and Play policy documentation; record links and dates. Stop for approval after documentation.

### Required documents

- README.md: overview, setup plan, documentation index and current status.
- AGENTS.md: reading order, session continuity, approval gates and handoff.
- RULES.md: preserve working code and user files; no fake features, secrets, destructive operations, root, permission bypasses, unverified dependencies or unapproved scope. No blocking main-thread I/O. No public release without approval.
- SKILL.md: project-specific agent workflows for UI, provider adapters, transfers, Room migrations, testing, screenshots, debugging, releases and documentation. Include prerequisites, steps and verification for each.
- PRODUCT.md: user stories, feature IDs, scope, priorities, acceptance criteria and limitations.
- DESIGN.md: original modern visual identity, app icon direction, light/dark/system and optional AMOLED palettes with exact semantic tokens, typography, spacing (4/8/12/16/20/24/32/40/48 dp), radii, elevation, icons, motion, system bars, accessibility and loading/empty/error states. Use Material 3 as a foundation, not a generic template. Prioritize compact readable file lists and smooth scrolling.
- LAYOUT.md: text wireframes, routes, navigation, controls and all states for Home, Files, Cloud, Storage, Settings, Search, Transfers, previews, archive, vault and network screens. Include phone, landscape, tablet, foldable and dual-pane behavior, back navigation and edge-to-edge insets.
- BUTTONS.md: primary, secondary, outlined, text, icon, destructive, floating, selection, bottom sheet, navigation, chips, toggles, checkbox and progress controls. Specify dimensions, typography, icons, padding, semantic colors, pressed/disabled/loading/selected/focus states, accessible labels and at least 48dp touch targets where appropriate.
- COMPONENTS.md: reusable top bar, bottom navigation, file list/grid items, thumbnails, breadcrumbs, selection toolbar, action sheet, search, dialogs, empty/error/permission states, storage card and treemap, cloud account card, transfer row, folder/account picker and conflict dialog. Define inputs, events, states and reuse.
- ARCHITECTURE.md: Kotlin, Jetpack Compose, Clean Architecture, MVVM/UDF, Hilt, coroutines/Flow, Room, DataStore, Gradle Kotlin DSL and version catalog. Use SAF, MediaStore, supported file APIs, Coil, Media3, suitable HTTP client, WorkManager and platform-appropriate transfer APIs. Select compatible versions and SDK levels after verification. Define dependency direction, interfaces, error types, pagination, cancellation, caching, navigation and module boundaries; add modules only when justified.
- DATABASE.md: schema, keys, indexes, relationships, migrations and lifecycle for storage locations, accounts, file index, bookmarks, recents, tags, transfer jobs/items/history, sync profiles/state, snapshots, folder preferences, offline files and vault metadata. Keep tokens out of plaintext Room; define backup exclusions and account removal.
- STORAGE.md: local storage, removable SD/USB, SAF, MediaStore, URI grants, Android version differences, limited access, scoped storage and all-files permission eligibility. Never promise access to other apps' private files. Handle permission revocation and disconnected drives.
- CLOUD.md: official API feasibility matrix for Google Drive, Dropbox, OneDrive, WebDAV/Nextcloud, Box, MEGA, pCloud, ownCloud, S3-compatible storage and TeraBox. Verify official support before committing to integration. Record OAuth scopes, registration, redirect/PKCE, licensing, quotas, pagination, rate limits, upload limits, resumability, search, folder operations, copy/move, trash, sharing, quota, multiple accounts and offline support. No private endpoints, credential scraping or embedded confidential secrets. Document external backend requirements if applicable.
- TRANSFERS.md: persistent queue, folder and batch transfers, streaming, conflict handling, retry/backoff, cancellation, process death recovery, network changes, Wi-Fi-only, low storage, progress and history. Use temporary destination names or safe commit where supported. Verify destination before deleting source on move. Document provider limits, background restrictions and device bandwidth for cross-cloud transfers. Design one-way and two-way sync separately with version tracking, preview, conflict handling and deletion propagation off by default.
- SECURITY.md: least privilege, OAuth and secure token storage, safe sharing, TLS and server identity verification, private vault encryption with Keystore-backed keys, biometric/device credential access, recovery and uninstall warnings, archive traversal and decompression limits, cache cleanup, backup exclusions, privacy and no default telemetry. No upload without user action or configured sync.
- TASK.md: task IDs, feature IDs, phase, dependencies, acceptance criteria, tests and status. Use [ ] pending, [~] in progress, [x] verified, [!] blocked. Include current phase, last verified build/commit, blockers and next task.
- ROADMAP.md: five gated steps below, with smaller milestones and dependencies.
- TESTING.md: unit, integration, UI and manual tests, fixtures, measurable performance targets, permission denial, large files/folders, Unicode, zero-byte files, low storage, USB removal, offline/revoked cloud access, rate limits, process death, transfer integrity, accessibility and theme/layout checks. Distinguish mock tests from live provider verification.
- CHANGELOG.md: dated verified changes, not planned work.

### Product requirements

1. Local-first, no mandatory account or internet. Browse shared storage, SD/USB and document providers where permitted. Create, rename, copy, move, paste, delete, batch select/rename with preview, share, open with, properties, sorting, filtering, breadcrumbs, bookmarks, recents, tabs and dual-pane. Trash only where supported; confirm permanent deletion. Resolve conflicts with skip, replace or keep both.
2. Home, Files, Cloud, Storage, Settings navigation; global search and transfers accessible from top bar. Home has storage summary, quick categories, cloud accounts and recent files. Files supports list/grid/details, multi-select and action sheets. Cloud supports multiple accounts, native browsing, quota where available, upload/download, remote operations, sharing, offline pinning and reauthorization. Unsupported actions must be explained or hidden.
3. Unified provider contracts: stable provider/account/item IDs, nullable size/date, capabilities, paginated listings, metadata, streams, folder creation, rename/delete, move/copy, trash, search, sharing, quota, resumable transfers and change tracking. Do not assume every item has a filesystem path. Use server-side copy where supported; otherwise stream or cache with explicit data usage.
4. Storage analyzer: real usage, category breakdown, interactive size-proportional treemap with drill-down and breadcrumbs, largest files/folders, old downloads, empty folders, duplicate finder, scan progress/cancel and last scan time. Show inaccessible/unknown data honestly. Confirm duplicates with size, partial hash then full hash; never auto-delete. Provide accessible list alternative.
5. Previews: image zoom/swipe, media playback, PDF, text editing with safe save, JSON/XML/CSV, APK metadata and external open-with for office/unknown formats. ZIP create/extract/browse first; evaluate TAR/GZIP/7z/RAR and password support with licensing. Protect against unsafe paths and excessive decompression.
6. Network: SMB, SFTP, WebDAV and Nextcloud; optional FTP/FTPS and S3. Manual connections, saved accounts, browse and supported file operations. No silent trust of invalid identities. Private vault with authenticated encryption, auto-lock, verified import/export and clear recovery limits. Sync: one-way backup/download, two-way conflict detection, preview and scheduled execution subject to OS limits.
7. Search: name, extension, type, size, date, location, provider, tags and saved searches; distinguish live/cached/indexed results. Incremental index, no full scan on startup. Settings: theme, layout, sorting, hidden files, thumbnails, accounts, permissions, transfers, cache, privacy, vault, sync and about.
8. Performance: lazy lists, pagination, bounded concurrency, streaming, cancellable scans, thumbnail cache and no main-thread I/O. Measure on actual available devices; do not claim unmeasured targets.

### Five-step roadmap

- Step 1: documentation and design only. Cross-check feature IDs, screens, providers, safety and acceptance criteria. Stop for approval.
- Step 2: native foundation, design system, navigation, local browsing/operations, permissions, favorites/recents, search, basic previews and settings. Verify offline functionality.
- Step 3: cloud adapters for Drive, Dropbox, OneDrive and WebDAV, multiple accounts, persistent transfer queue, conflict handling, offline pinning and cross-provider transfer. Real credentials required for live verification; mark blocked if unavailable.
- Step 4: treemap and cleanup, duplicates, archives, network shares, dual-pane, batch rename, vault and sync. Split into tested milestones.
- Step 5: regression, performance, accessibility, privacy, release signing configuration, APK/AAB and Play policy review. No public publication without approval.

### Immediate deliverable

Create the documentation with concrete specs, wireframes and traceable tasks. Assign stable feature IDs (LOCAL-001, CLOUD-001, UI-001, TRANSFER-001, STORAGE-001, etc.). Document assumptions and blockers. Summarize repository inspection, files created, design/architecture decisions, provider feasibility, permissions, roadmap and outstanding decisions. Confirm no implementation started. STOP and wait for approval.

---

## Prompt 2: Approve Step 2 (local manager)

Step 1 is approved. Read AGENTS.md, RULES.md, SKILL.md, TASK.md, ROADMAP.md and relevant specs. Inspect Git status. Implement Step 2 only: native Kotlin/Compose foundation, design system, navigation, local storage access and file operations, selection, search, favorites/recents, basic previews and settings. Use real data and supported permissions. Test on available devices using temporary fixtures. Build debug APK, capture and inspect screenshots in _qa-evidence/step-02, fix defects and run tests. Update TASK.md and CHANGELOG.md with verified results and blockers. Commit only if authorized. Stop before Step 3.

## Prompt 3: Approve Step 3 (cloud and transfers)

Step 2 is approved. Read project instructions and current status. Implement Step 3 in small milestones: provider contracts, official Drive/Dropbox/OneDrive/WebDAV integration, multiple accounts, cloud browser, upload/download, persistent queue, conflicts, recovery, offline pinning and cross-provider transfers. Use secure OAuth and capability-based actions. Test mock adapters separately from real accounts. If credentials are missing, document setup and mark live verification blocked, never fake success. Verify interrupted transfers and source preservation. Build, test, review screenshots in _qa-evidence/step-03, update tasks and changelog, then stop for approval.

## Prompt 4: Approve Step 4 (advanced features)

Step 3 is approved. Read instructions and implement Step 4 in independently tested milestones: storage treemap and cleanup, duplicate detection, archives, SMB/SFTP, dual-pane, batch rename, vault and sync. Follow the approved specs, permissions and safety rules. Verify each milestone with tests and screenshots in _qa-evidence/step-04. Do not delete files automatically. Update tasks, changelog and relevant docs. Report blockers honestly and stop before Step 5.

## Prompt 5: Approve Step 5 (release readiness)

Step 4 is approved. Read instructions and complete production hardening: full regression, large files/folders, cloud errors, process death, permissions, accessibility, themes, device layouts, performance and privacy review. Fix defects without unrelated refactoring. Capture evidence in _qa-evidence/step-05. Prepare signed APK/AAB configuration using user-provided secure signing credentials; do not invent or commit secrets. Verify current Play requirements and document limitations. Update tasks, changelog and README. Report exact build paths, tests, device results and blockers. Do not publish or push a release without explicit approval.

## Reusable prompt: Resume a session

Read AGENTS.md, RULES.md, SKILL.md, TASK.md, ROADMAP.md and relevant feature specs. Inspect Git status and the last verified milestone. Continue only the currently approved scope, preserve existing work, run relevant tests, update task status and changelog, and stop at the next approval gate. Report blockers and evidence paths.

## Reusable prompt: UI review and repair

Review the implemented screens against DESIGN.md, LAYOUT.md, BUTTONS.md and COMPONENTS.md. Run the app, capture actual screenshots, inspect light/dark themes, spacing, clipping, touch targets, navigation, empty/error/loading states and responsive layouts. Fix issues within approved scope without breaking working features. Re-test, save evidence and update TASK.md. Do not claim visual verification if no device is available.

## Reusable prompt: Bug fix

Investigate the reported issue using the repository and relevant specs. Reproduce with safe test fixtures, identify root cause, make the smallest appropriate fix, add regression tests and verify the affected flow. Preserve user changes and data. Update TASK.md and CHANGELOG.md with actual results. Report unresolved blockers.

## Reusable prompt: Release preparation

Inspect Git status and verified tasks. Run the documented release checks, tests and builds. Verify signing configuration without exposing secrets. Prepare release notes, artifact paths and known issues. Do not push, tag, publish or upload without explicit approval.
