# FileSpace — Roadmap (5 gated steps)

Step 1 spec, 2026-12-25. Each step stops for user approval. Scope inside a
step is fixed by PRODUCT.md priorities; moving scope between steps needs
user approval. Task-level detail: TASK.md.

## Step 1 — Blueprint & documentation (THIS STEP)
Deliverables: README, AGENTS, RULES, SKILL, PRODUCT, DESIGN, LAYOUT,
BUTTONS, COMPONENTS, ARCHITECTURE, DATABASE, STORAGE, CLOUD, TRANSFERS,
SECURITY, TASK, ROADMAP, TESTING, CHANGELOG, PROMPTS (original pack).
Cross-checks: feature IDs ↔ tasks, screens ↔ components, provider
capabilities ↔ product claims, permission honesty. **No code.**
Gate: user approves + answers decisions D-1…D-8 (PRODUCT.md §9).

## Step 2 — Local manager foundation (P0)
Milestones: 2.1 project scaffold (versions pinned/re-verified, design
system tokens/components, navigation shell, themes); 2.2 local places
(internal/SAF/SD-USB/providers) + browsing/sort/view/selection;
2.3 file operations + conflicts + trash/confirm + share/open-with;
2.4 categories, bookmarks/recents, local search, properties;
2.5 previews (image/video/audio/PDF/text) + settings + onboarding;
2.6 offline verification, screenshots, launch audit, debug APK
(`FileSpace-v0.1.0.apk` naming), TASK/CHANGELOG update.
Gate: user tests on phone; verdict before Step 3.

## Step 3 — Cloud & transfers (P1)
Milestones: 3.1 provider contract + fake adapter + contract tests;
3.2 transfer queue engine (persist/resume/conflicts/policies/notifications);
3.3 WebDAV/Nextcloud (no review gate, proves engine); 3.4 Dropbox;
3.5 OneDrive; 3.6 Google Drive (OAuth verification started early — longest
lead time; [!] live verification blocked without credentials/approval);
3.7 offline pinning, cross-provider transfer, quota/share/search per
capability. Mock vs live results recorded separately.
Gate: user approval; real-account evidence or explicit blocked list.

## Step 4 — Advanced (P2, independently tested milestones)
4.1 storage analysis + treemap + duplicates + cleanup; 4.2 archives
(ZIP first, then licensed formats) + batch rename + dual-pane;
4.3 network SMB/SFTP (+FTP if approved); 4.4 vault; 4.5 sync one-way then
two-way; 4.6 Box/pCloud/S3 adapters if licence/review pass; MEGA only with
licence clarity; TeraBox only if official API appears.
Each milestone: tests + screenshots in `_qa-evidence/step-04/`, stop points
between milestones if user wants.
Gate: user approval per milestone or whole step (user chooses).

## Step 5 — Release readiness
Regression, large-file/folder, cloud error, process-death, permission,
accessibility, theme/layout, performance (baseline profile), privacy/Data
Safety, Play declarations (all-files form if D-7a), signing config with
user-provided credentials, APK/AAB, store listing honesty check.
**No public publication/push without explicit approval.**

## Dependencies & lead times
- D-3 distribution + D-7 all-files strategy gate Step 2 design.
- Google OAuth verification/CASA (if restricted scopes) and Play
  declaration review are external lead times — start paperwork in Step 2/3,
  not Step 5. Dropbox production approval likewise.
- Signing key (D-4) before first APK given to user, so updates install
  over it. Package ID (D-2) immutable after first install.
