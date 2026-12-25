# FileSpace — Security & Privacy

Step 1 spec, 2026-12-25. Threat model: lost/stolen unlocked phone, malicious
archive/file, hostile server (WebDAV/SMB/SFTP), network MITM, other apps on
device, backup extraction. Out of scope: rooted device, compromised OS —
stated honestly, no theatre.

## 1. Principles

Least privilege; no upload without user action or configured sync; no
telemetry by default (default: none at all, D-6); secrets never in plaintext
DB/logs/backups/repo; verify server identity always; destructive actions
confirm; user can export/delete everything we store.

## 2. Credentials & tokens (SEC-001)

- OAuth: Authorization Code + PKCE via Custom Tabs (AppAuth pattern),
  system browser — never embedded WebView, never password collection for
  OAuth providers. No confidential client secret in the APK (public client);
  providers requiring a secret need a backend or are dropped (CLOUD.md).
- Storage: refresh/access tokens, WebDAV/SMB/SFTP/FTP passwords, S3 keys,
  SSH private keys → encrypted store: AES-256-GCM with Keystore-backed key
  (StrongBox where available, fallback TEE), per-account entries. Library:
  evaluate AndroidX Security Crypto successor / Tink in Step 3 — verify
  maintenance status then; do not pin a deprecated library from memory.
- Tokens never logged, never in crash reports, redacted in error details.
  Account removal wipes secret + cache + pins (DATABASE.md §3).
- Biometric gate (optional setting): require biometric/device credential to
  open cloud accounts / vault. Key invalidation on biometric enrolment
  change handled with re-auth path, not data loss of user files.

## 3. Network (SEC-002)

TLS 1.2+ with platform trust store + hostname verification for all HTTPS
(provider APIs, WebDAV, FTPS). Self-signed (home Nextcloud/WebDAV): block
with certificate details + fingerprint; user may pin that fingerprint
explicitly — pin stored, change = hard block + warning. No "trust all"
toggle anywhere. SFTP host key: TOFU with fingerprint dialog, changed key
blocks (NETWORK-002). SMB: SMB2/3 only, signing required where server
supports; SMB1 refused with explanation. Plain FTP: allowed only with
cleartext-credential warning. Cleartext HTTP WebDAV: refused outright since v0.1.6
(Batch C; no localhost exception, no opt-in) — Basic credentials
never travel unencrypted, and server-supplied hrefs are pinned to
the account https origin before auth is attached. Network security config forbids
cleartext globally except per-connection user opt-in handled in code with
the warning above — verify manifest approach in Step 4.

## 4. Vault (VAULT-001…003)

- Authenticated encryption per file: AES-256-GCM (or XChaCha20-Poly1305 if
  library licence/16KB alignment clean — decide Step 4 with evidence),
  random nonce per file, chunked streaming for large files with per-chunk
  tags (no whole-file memory), file names + metadata encrypted inside
  container. Vault key wrapped by Keystore key gated by biometric/device
  credential (`setUserAuthenticationRequired`); optional password factor
  via Argon2id/PBKDF2 with stored params (DATABASE.md vault_meta) — KDF
  library licence verified before use.
- Auto-lock: on background (default), timeout setting, lock button.
  Decrypted previews only in memory / private cache wiped on lock.
- Import: encrypt → verify (decrypt-check hash) → optionally delete
  original (user choice, default keep). Export: decrypt to chosen place
  with plaintext warning.
- Recovery: **none.** No backdoor, no reset. Setup screen states: forget
  credential / uninstall / clear data = vault gone. Screenshot/recents
  protection (`FLAG_SECURE`) while vault unlocked — setting, default on.

## 5. Archives & untrusted files (SEC-004)

Zip-slip: canonical-path check every entry, reject absolute/`..` escapes.
Limits: max entries, max total uncompressed, max compression ratio,
max single-file size — defaults in TESTING.md fixtures, error names the
limit hit. Symlink/hardlink entries not created as links. Password
archives: password in memory only. APK preview parses metadata only, never
executes. Text editor: no macro/script execution ever. Image/PDF parsers
are platform/Coil/Media3 — keep updated, fuzz-ish fixtures in TESTING.md.

## 6. Sharing & IPC (SEC-005)

Share via FileProvider content URIs with per-URI read grants; no file://,
no world-readable. Exported components minimal: launcher, share-target,
notification actions (explicit intents, immutable PendingIntents).
Deep links validate ids, never auto-execute transfers/deletes.

## 7. Backup & data extraction (SEC-003)

Auto Backup + device-transfer rules exclude: secret store, vault files +
meta, offline pins content, thumbnail/listing caches, transfer resume
tokens. Implemented v0.1.6: `shared_prefs/filespace_cloud.xml`
(credentials + account metadata), operation journal, update
downloads and the Recycle Bin are excluded in both rules files.
Settings/bookmarks policy (decided v0.1.6, superseding the earlier
"include" plan): they share one prefs file with recents, searches
and SAF places, so `filespace_settings.xml` is excluded whole —
settings are re-chosen and cloud accounts re-added on a new phone
rather than leaking file names/paths via backup. Backup/restore
device test still owed (Step 5).

## 8. Privacy

No analytics/ads SDK by default (D-6). If ever added: opt-in, Data Safety
form updated same release, no file names/paths/account emails in events.
Provider calls go directly phone→provider; no FileSpace server sees files,
names or tokens (A-4). Privacy policy (Step 5) states exactly this.
Permissions list kept minimal; each mapped to feature in STORAGE.md §2.
Play Data Safety + permissions declarations maintained with every release.

## 9. Release security

Signing key private + backed up, never in repo (D-4); dependency licence +
vulnerability check each step; R8; no debug logging of paths/tokens in
release; `android:debuggable=false`; network security config reviewed;
exported-component + permission audit before any public release (Step 5).
