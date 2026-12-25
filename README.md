# FileSpace

Local-first Android file & cloud manager: internal storage, SD/USB,
document providers, cloud drives and network shares in one honest,
capability-aware browser — with storage analysis (treemap, duplicates),
a persistent resumable transfer queue, previews, private vault and sync.
No mandatory account, no telemetry by default, no fake features.

**Status: Step 2 — local manager v0.1.0 (2026-12-25), awaiting phone test.**
Native Kotlin/Jetpack Compose. Home/Files/Cloud/Storage/Settings,
SAF + MediaStore + optional all-files browsing, copy/move/delete with
conflicts, multi-select, bookmarks/recents, categories, local search,
image/video/audio/PDF/text previews, themes incl. AMOLED, in-app update
from GitHub Releases. Cloud accounts arrive in Step 3, storage analysis
in Step 4 — those tabs say so honestly, no fake data.

## Install / update
Download `FileSpace-v0.1.0.apk` from Releases and install (allow
"install unknown apps" when Android asks). Later versions update
in-app: Settings → Check for updates, or the automatic prompt.
Same signing key every release, so updates install over the old app.

## Documentation index
| Doc | Contents |
|---|---|
| PRODUCT.md | Feature IDs, priorities, acceptance summaries, limitations, decisions |
| DESIGN.md | Identity, exact colour tokens (light/dark/AMOLED), type, spacing, motion |
| LAYOUT.md | Wireframes, routes, navigation, every screen/state, adaptive behaviour |
| BUTTONS.md | Controls: dimensions, states, 48dp targets, labels |
| COMPONENTS.md | Reusable components: inputs, events, states |
| ARCHITECTURE.md | Stack, verified versions/SDK, modules, provider contract, environment |
| DATABASE.md | Room schema, indexes, migrations, backup exclusions |
| STORAGE.md | Scoped storage, SAF, MediaStore, all-files access + Play policy |
| CLOUD.md | Provider feasibility matrix (official APIs, gates, verdicts) |
| TRANSFERS.md | Queue, conflicts, resume, background limits, sync design |
| SECURITY.md | Tokens, TLS, vault encryption, archive safety, privacy |
| TASK.md | Traceable tasks per feature ID, status, acceptance, tests |
| ROADMAP.md | 5 gated steps, milestones, lead times |
| TESTING.md | Layers, fixtures, critical scenarios, mock vs live |
| RULES.md / AGENTS.md / SKILL.md | Binding rules, session guide, workflows |
| CHANGELOG.md | Dated verified changes only |
| PROMPTS.md | Original user prompt pack (Steps 1–5 + reusable prompts) |

## Build
JDK 17 (`~/workspace/toolchains/jdk17`, set JAVA_HOME), Android SDK
(`~/workspace/toolchains/android-sdk`), Gradle 8.9, AGP 8.7.3,
Kotlin 2.0.21, Compose BOM 2024.12.01, minSdk 26 / targetSdk 35
(see ARCHITECTURE.md Step 2 correction). Signing key lives in
`keystore/` (gitignored, never in repo), backed up privately.

## Honest limits
Other apps' private files are unreachable by design; `Android/data` is
restricted even with all-files access. All-files access is Play-policy
gated (file managers eligible, declaration + review required). Cloud
features depend on each provider's official API and review gates —
see CLOUD.md verdicts (incl. TeraBox blocked, MEGA licence-gated).
