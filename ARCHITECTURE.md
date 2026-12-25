# FileSpace — Architecture

Step 1 spec, 2026-12-25. **Step 2 correction (2026-12-25):** the build
environment could not fetch the §2 future versions (Java TLS to Maven is
broken here; only a local mirror cache works), so v0.1.0 ships the proven
stack from the user's other apps: AGP 8.7.3, Kotlin 2.0.21, Compose BOM
2024.12.01, compileSdk/targetSdk **35** (no android-36 platform installed),
single `:app` module (module split deferred until it pays for itself),
SharedPreferences-backed settings store (DataStore artifact unavailable;
same interface), DocumentsContract directly for SAF (no DocumentFile),
platform VideoView/MediaPlayer for previews (no Media3), no Hilt/Room/Coil
yet. §2 versions remain the upgrade target when the toolchain allows;
targetSdk 36 must be adopted before any Play submission.

## 1. Stack

Kotlin, Jetpack Compose + Material 3, Clean Architecture (domain/data/
presentation), MVVM + unidirectional data flow, Hilt DI, coroutines/Flow,
Room, DataStore, Gradle Kotlin DSL + version catalog (`libs.versions.toml`),
SAF + MediaStore + direct-path where permitted, Coil 3 (thumbnails/images),
Media3 ExoPlayer (preview), OkHttp (HTTP; Retrofit only if it earns its
keep per provider — prefer typed OkHttp + kotlinx.serialization to keep
streaming/resume control), WorkManager (persistent queue/sync),
AppAuth-style Custom Tab OAuth with PKCE (library choice verified Step 3).

## 2. SDK levels and versions (verified 2026-12-25)

- **minSdk 26** (Android 8.0): lowest level with `StorageStatsManager`;
  scoped-storage/media branches handled at runtime anyway. Alternative 29
  drops legacy-permission branches — user decision D-8. No market-share
  claim is made (unverified from official docs).
- **targetSdk 36, compileSdk 36** (or 37 if pinned libraries require):
  Play requires new apps/updates to target API 36+ since 31 Aug 2026
  (https://support.google.com/googleplay/android-developer/answer/11926878).
  Consequences designed-in: edge-to-edge enforced, predictive back default,
  `dataSync` FGS 6h/24h timeout (target 35+), granular + partial media.
- Kotlin **2.5.0** (latest stable, 2 Dec 2026,
  https://kotlinlang.org/releases.html). AGP **9.5.0** stable line
  (https://developer.android.com/studio/preview/features — re-verify exact
  patch at Step 2; AGP 9 has built-in Kotlin, new DSL — follow its migration
  notes, do not copy AGP 8 templates). Gradle: version required by pinned
  AGP (local machines have 8.9 and 9.3.1 in `~/workspace/toolchains/`;
  wrapper pins the real one in Step 2). JDK 17 (local Temurin 17.0.21.1 at
  `~/workspace/toolchains/jdk17`; `java` is not on PATH — set JAVA_HOME).
- Compose BOM **2026.12.00** (official setup page,
  https://developer.android.com/develop/ui/compose/setup-compose-dependencies-and-compiler),
  Material3 1.5.0 line incl. M3 Expressive (https://m3.material.io/blog/2026-wrapped).
- Room: **3.0.3** stable (`androidx.room3`, KSP-only, coroutines-first,
  https://developer.android.com/jetpack/androidx/releases/room3) vs Room
  2.8.5 maintenance line. New project → evaluate Room 3 first in Step 2
  spike; fall back to 2.8.5 only with a recorded reason. DATABASE.md schema
  is engine-agnostic.
- Coil **3.7.0** (8 Dec 2026, minSdk 24,
  https://coil-kt.github.io/coil/changelog/). Media3 **1.11.x** stable
  (1.11.2, 21 Dec 2026; 1.12 RC — pin stable only).
- WorkManager/DataStore/Hilt/Navigation: pin latest stable at Step 2 from
  official release pages; do not copy versions from this doc blindly.
  Navigation: evaluate Navigation 3 (stable Dec 2025+) vs Navigation 2 in
  the Step 2 spike; type-safe routes either way.
- 16 KB page-size support: required by Play for target 35+ apps on 64-bit
  (verify current deadline Step 5); any native library (archive/SSH) must
  ship 16 KB-aligned builds or be dropped.

## 3. Modules (add only when justified)

Start Step 2 as: `:app`, `:core:model`, `:core:domain`, `:core:data`,
`:core:designsystem`, `:feature:files`, `:feature:home`, `:feature:settings`,
`:feature:preview`, `:provider:local`. Step 3 adds `:provider:api` (contracts)
+ one module per cloud adapter + `:feature:cloud`, `:feature:transfers`,
`:core:transfer`. Step 4 adds `:feature:storage`, `:feature:vault`,
`:feature:sync`, network providers. Rule: a module exists when it has a
distinct dependency set or build-time/test payoff — not per screen.
Dependency direction: feature → domain ← data/provider; designsystem ←
features; domain depends on nothing Android. No feature→feature deps;
cross-feature via navigation + domain contracts.

## 4. Provider contract (core of the product)

```kotlin
interface PlaceProvider {           // local volume, SAF tree, cloud, network, vault
  val placeId: PlaceId              // stable, opaque
  val capabilities: Capabilities    // trash, search, share, quota, serverCopy,
                                    // resumableUpload/Download, versioning, ...
  suspend fun list(folder: ItemId, page: PageToken?): Page<Item>
  suspend fun metadata(id: ItemId): Item
  suspend fun createFolder(parent: ItemId, name: String): Item
  suspend fun rename(id: ItemId, newName: String): Item
  suspend fun delete(id: ItemId, permanent: Boolean)
  suspend fun move(ids: List<ItemId>, dest: ItemId): MoveResult // may be unsupported
  suspend fun copy(ids: List<ItemId>, dest: ItemId): CopyResult
  suspend fun openRead(id: ItemId, range: LongRange?): SourceStream
  suspend fun openWrite(parent: ItemId, name: String, size: Long?): UploadSession
  suspend fun quota(): Quota?       // null = unknown, never estimated
  suspend fun search(query: SearchQuery): Flow<Item>  // only if capability
  suspend fun share(id: ItemId, options: ShareOptions): ShareResult // if capability
}
```
`Item`: id (provider-stable), placeId, parentId?, name, isFolder, size?
(nullable), modifiedAt? (nullable), mimeType?, thumbnailRef?, hash?
(algorithm+value), versionToken? (etag/revision for sync), flags
(shared/pinned/inaccessible). **Never assume a filesystem path**; local
provider exposes path only internally. Capabilities drive UI (CLOUD-010):
unsupported operation = action hidden/explained, and contract throws
`UnsupportedCapability` if called anyway (defence in depth).

Errors: sealed `PlaceError` — PermissionDenied, NotFound, Conflict,
QuotaExceeded, RateLimited(retryAfter?), NetworkUnavailable, AuthExpired,
ServerError(code), UnsupportedCapability, Cancelled, Unknown(cause).
Providers map SDK/HTTP errors into these; UI copy is plain-language per type.

## 5. Presentation

ViewModel per screen, `StateFlow<UiState>` + one-shot events channel;
UDF intents. Lists: LazyColumn/LazyGrid with stable keys (item id),
paging via domain `Pager` (page token or offset) — never load a 50k folder
into memory. Selection state in ViewModel, survives rotation/process death
(savedStateHandle with ids, not objects). No I/O on main thread — enforced
by StrictMode in debug + lint + dispatcher injection (`@IoDispatcher`).

## 6. Concurrency & performance

Bounded parallelism: transfers default 3 concurrent jobs (Settings 1–6),
per-provider cap respected; scans single-threaded walk + parallel hashing
bounded by cores; thumbnail decode bounded by Coil. All long work
cancellable (structured concurrency), progress via Flow throttled to
~10 updates/s UI. Streaming everywhere: copy/upload/download/hash/extract
use fixed buffers, never whole-file byte arrays. Large-folder listing
streams pages into UI.

## 7. Caching

- Listing cache (Room): last listing per folder with timestamp; shown
  instantly, refreshed in background, labelled stale offline. Cache is
  disposable; account removal purges it.
- Thumbnail cache: Coil disk cache, size-capped (default 256 MB, Settings),
  keyed by item id + modified + size.
- Offline pins: real files in app-specific storage + DB record (DATABASE.md),
  not "cache" — never auto-evicted without telling the user.
- HTTP: no response caching for provider APIs except thumbnails.

## 8. Navigation & deep links

Type-safe routes (LAYOUT.md §1). Deep links: transfer notification →
transfers/{jobId}; share-target intent (receive files → picker);
`ACTION_VIEW` for our preview types (optional, Step 5 decision);
app shortcuts: Downloads, Search, Transfers. Back behaviour per LAYOUT.md.

## 9. Build & flavours (decision D-3/D-7 dependent)

Single app module; product flavours only if distribution splits behaviour
(e.g. `play` without all-files permission vs `github` with it) — decide
before Step 2 code, because permission strategy shapes LOCAL design.
Release: R8 minify + resource shrink, baseline profile (Step 5), APK named
`FileSpace-vX.Y.Z.apk` (user naming rule: `.apk` attached, no space-APK).
Signing: one lasting key, private, backed up before first release (D-4);
keystore never in repo.

## 10. Environment on this machine (inspected 2026-12-25)

- No existing FileSpace project; `~/workspace` is not a git repo; this docs
  folder `~/workspace/filespace/` is new and the only thing touched.
- JDK: Temurin 17.0.21.1 at `~/workspace/toolchains/jdk17` (not on PATH).
- Android SDK: `~/workspace/toolchains/android-sdk` — platforms android-35,
  android-37, android-37.0; build-tools 35.0.0/36.0.0/37.0.0; adb 37.0.3.
  (Second older SDK at `~/workspace/tools/android-sdk`, platform 35 only.)
  Note: no android-36 platform installed — Step 2 installs it or compiles
  against 37 with target 36; verify AGP max-API support when pinning.
- Gradle 8.9 and 9.3.1 distributions present; wrapper will pin per AGP.
- Devices: `adb devices` empty — **no device/emulator attached**; all UI
  verification is owed until a device is available (TESTING.md).
- RAM ~7.8 GiB, 4 cores, disk 133 GB free — builds feasible, emulator heavy.
