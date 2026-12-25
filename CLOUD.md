# FileSpace — Cloud & Network Provider Feasibility

Step 1 spec, 2026-12-25. Verified against official provider documentation
accessed 2026-12-25 (sources per provider). `[!]` = unverified from official
docs; what would verify it is stated. **No private endpoints, no credential
scraping, no embedded confidential secrets** (RULES.md). Capability flags
here drive UI (CLOUD-010, ARCHITECTURE.md §4): if this file says a provider
lacks trash/search/share, PRODUCT/UI must not promise it.


## Implementation status (v0.1.2, 2026-12-25)

Step 3 first milestone pulled into v0.1.2 at user request:
WebDAV/Nextcloud/ownCloud add-account is implemented (PROPFIND test,
AES-GCM/KeyStore password storage, browse/download/upload/mkdir/
rename/delete, remove account). Nextcloud uses app password +
`remote.php/dav/files/<user>/` discovery; Login Flow v2 not yet.
OneDrive/Dropbox/Google Drive remain pending OAuth app
registration/review — shown honestly in-app, no fake login.
Live server verification UNVERIFIED until a real account is tested.

## 1. Verdict summary

| Provider | Verdict | Gate / reason |
|---|---|---|
| WebDAV / Nextcloud / ownCloud | **VIABLE** | Open protocol, user server, app passwords; build first |
| Dropbox | **VIABLE WITH REVIEW GATE** | Production approval after 50 linked users |
| OneDrive (Graph) | **VIABLE** | App registration; delegated Files.ReadWrite; publisher verification for consent UX |
| Google Drive | **VIABLE WITH HEAVY REVIEW GATE** | Full-access scope is *restricted*: verification + possible annual CASA assessment; `drive.file` alternative cannot browse whole Drive |
| Box | **VIABLE WITH CAVEATS** | OAuth needs client secret → backend or user-supplied app problem (§4.5) |
| pCloud | **VIABLE WITH CAVEATS** | Official API; token flow for mobile; tokens don't expire (security note) |
| S3-compatible | **VIABLE (user's own bucket)** | SigV4 + user keys; no native trash/search/folders |
| MEGA | **RISKY / LICENCE-GATED** | SDK BSD-2 but MEGA app-code licence bars commercial/competing-service use; written clarity required |
| TeraBox | **BLOCKED** | No verified official public API/OAuth for third-party apps; only undocumented cookie endpoints — forbidden by RULES.md |

## 2. Capability matrix (design truth; re-verify per adapter in Step 3/4)

Legend: ● supported · ◐ partial/conditional · ○ not supported · ? unverified

| Capability | Drive | Dropbox | OneDrive | WebDAV/NC | Box | pCloud | S3 | MEGA |
|---|---|---|---|---|---|---|---|---|
| List/page | ● | ● | ● | ● PROPFIND | ● | ● | ● ListObjectsV2 | ● |
| Upload resumable | ● session | ● session | ● session | ◐ NC chunked; generic ○ | ● chunked | ? | ● multipart | ● |
| Download range | ● | ● | ● | ◐ server-dependent | ● | ● | ● | ● |
| Rename/move/copy server-side | ● | ● | ● | ● MOVE/COPY | ● | ● | ◐ copy yes, move=copy+delete | ● |
| Trash/restore | ● | ● deleted-files | ● recycle bin* | ◐ NC/OC trashbin; generic ○ | ● | ● | ○ (versioning ≠ trash) | ● rubbish bin |
| Search | ● query | ● | ● | ◐ NC search; generic ○ | ● | ? | ○ | ◐ client-side index |
| Sharing links/invites | ● | ● | ● | ◐ NC/OC OCS; generic ○ | ● | ● | ◐ presigned URL only | ● |
| Quota | ● about/storageQuota | ● space usage | ● drive quota | ◐ RFC 4331 / NC OCS | ● | ● userinfo | ○ | ● |
| Change tracking | ● changes feed | ● list_folder cursor | ● delta | ○ poll listing | ● events | ? diff | ○ | ● |
| Multiple accounts | ● | ● | ● | ● | ● | ● | ● (buckets/keys) | ● |
| Offline pin | ● (app-side) | ● | ● | ● | ● | ● | ● | ● |

\* OneDrive recycle-bin API surface for personal vs work accounts: verify
in Step 3; UI wording follows verified behaviour. pCloud search/diff/
resumable-upload details: `[!]` verify in official method docs during
Step 4 spike before promising.

## 3. Cross-cutting rules

- OAuth via Custom Tabs + PKCE where supported; tokens encrypted at rest
  (SECURITY.md §2); refresh-token rotation honoured; reauth flow CLOUD-008.
- Rate limits: respect `Retry-After`/provider error codes, exponential
  backoff (TRANSFERS.md §6), per-provider concurrency cap. Exact numeric
  quotas are provider/account dependent — `[!]` do not hardcode numbers
  from blogs; read official docs + response headers at build time.
- Pagination everywhere; never assume full listing in one call.
- Branding: provider names/logos only per their brand guidelines; app name
  must not imply endorsement (Dropbox name rules especially).
- No backend of ours (A-4): any provider flow requiring a confidential
  secret on a server is either redesigned (PKCE/public client), made
  user-supplied-credentials, or dropped — never embed the secret in APK.

## 4. Per-provider detail

### 4.1 Google Drive (CLOUD-011) — heavy gate
- API: Drive API v3, official. Resumable upload sessions, changes feed,
  trash, sharing/permissions, search query, storage quota, server-side
  copy. Android sign-in via Credential Manager / Google Identity + OAuth
  for API scopes; multiple accounts supported.
- Scopes: `drive.file` = non-sensitive, **only files created by app or
  opened/picked by user** — insufficient for a whole-Drive file manager.
  `drive` / `drive.readonly` / `drive.metadata*` = **restricted scopes**:
  public apps need restricted-scope verification; if restricted data is
  stored/transmitted via servers, annual CASA security assessment by an
  approved assessor. Restricted Drive scopes limited to eligible app types
  (backup/sync, productivity/education, reporting/security categories —
  confirm file-manager eligibility in current additional-requirements doc
  before committing). Unverified apps: test-user cap + warning screen.
  Sources (official pages to re-open at Step 3 start):
  https://developers.google.com/drive/api/guides/api-specific-auth ,
  https://developers.google.com/identity/protocols/oauth2/production-readiness/restricted-scope-verification .
  `[!]` Whether a purely on-device client (no server handling) avoids CASA:
  verify with Google verification team/docs — do not assume.
- Plan: start verification paperwork in Step 2/3 (longest lead time);
  ship Drive behind capability flag until approved; personal/test use works
  earlier. Quotas: per-project/user request quotas in Cloud Console —
  read live values, don't hardcode.

### 4.2 Dropbox (CLOUD-012) — review gate
- API: HTTP API v2, official; scoped apps (App folder vs Full Dropbox —
  file manager needs Full Dropbox + justify). OAuth code flow + PKCE for
  public clients, `token_access_type=offline` refresh tokens; no secret
  shipped. Scopes: `files.metadata.read/write`, `files.content.read/write`,
  `account_info.read`, `sharing.read/write` (avoid `files.permanent_delete`
  unless justified).
- Upload sessions (start/append/finish) for large files; `list_folder`
  cursor + longpoll for changes; search; deleted-files restore; shared
  links; space-usage quota. Pagination via cursors.
- Gate: development status links limited users; **at 50 linked users a
  2-week clock starts** to obtain production approval or linking freezes;
  early review possible. Branding rules strict (name cannot contain
  Dropbox/DBX etc.). Sources: https://developers.dropbox.com/oauth-guide ,
  https://www.dropbox.com/developers/documentation/http/documentation .
  `[!]` Exact current dev-user cap (500) re-verify in developer guide.

### 4.3 OneDrive / Microsoft Graph (CLOUD-013) — viable
- API: Microsoft Graph v1.0 `driveItem`. Delegated permissions:
  `Files.ReadWrite` (own OneDrive) least-privileged for upload session;
  `Files.ReadWrite.All` only if shared/other drives needed — justify.
  Personal + work/school accounts; app registration in Entra ID, public
  client redirect, PKCE (MSAL or AppAuth — verify MSAL Android maintenance
  at Step 3). Publisher verification improves consent screen trust.
- Upload session resumable (fragments multiple of 320 KiB, sequential,
  resume after drop, cancel via DELETE, expiry extends per fragment):
  https://learn.microsoft.com/en-us/graph/api/driveitem-createuploadsession?view=graph-rest-1.0 .
  Delta query for changes, search, sharing links/invites, quota on drive
  resource, thumbnails. Throttling: 429 + Retry-After honoured.
  `[!]` Recycle-bin restore API parity personal vs business — verify Step 3.

### 4.4 WebDAV / Nextcloud / ownCloud (CLOUD-014, NETWORK-003) — viable, first
- Protocol: WebDAV RFC 4918 (PROPFIND/MKCOL/PUT/GET/MOVE/COPY/DELETE),
  quota RFC 4331 where server supports. Generic WebDAV: no trash, no
  search, no sharing, upload resume not standard — capability flags say so.
- Nextcloud: WebDAV at `/remote.php/dav/files/<user>/`, Login Flow v2 /
  app passwords (client never stores real password, per-device revocable),
  chunked upload, trashbin + versions via DAV, sharing + quota via OCS API,
  capabilities endpoint. Sources:
  https://docs.nextcloud.com/server/latest/developer_manual/client_apis/LoginFlow/ ,
  https://docs.nextcloud.com/server/latest/user_manual/files/access_webdav.html
  (re-open latest versions at build time).
- ownCloud: WebDAV + OAuth2 app (client registered per server by admin/
  user; code flow) or app passwords; oCIS uses OIDC + WebDAV spaces.
  Source: https://doc.owncloud.com/server/latest/admin_manual/configuration/server/security/oauth2.html ,
  https://owncloud.dev/apis/http/webdav/ .
- TLS identity per SECURITY.md §3 (self-signed pinning for home servers).
  No registration/review — user's own server. This adapter proves the
  transfer engine without external gates.

### 4.5 Box (CLOUD-015) — caveats
- API: Box Platform API, official; folder 0 = root; direct upload ≤50 MB,
  chunked upload sessions above; search, trash, shared links/collaborations,
  quota, events. Source: https://developer.box.com/ .
- Problem: user OAuth token exchange expects **client secret**. Shipping it
  in APK violates RULES.md. Options: (a) tiny token-exchange backend
  (breaks A-4, new cost/privacy surface), (b) user supplies own Box app
  credentials (power-user only), (c) skip Box. `[!]` Verify whether Box
  supports PKCE/public-client flow for mobile at Step 4 spike; decide then.
  Enterprise admin approval may also gate work accounts.

### 4.6 pCloud (CLOUD-016) — caveats
- API: official HTTP JSON API, docs.pcloud.com; OAuth 2.0 code flow
  (server) and token/implicit flow (mobile client-side); US/EU data-centre
  hosts (`api.pcloud.com` / `eapi.pcloud.com`) returned at auth — store per
  account. **Access tokens do not expire** (official docs) — treat as
  long-lived credential: encrypted storage, revoke guidance in UI.
  Source: https://docs.pcloud.com/methods/oauth_2.0/ .
- File/folder ops, public links, trash, checksum, quota via userinfo.
  `[!]` Resumable upload, search, diff/change feed: verify in official
  method docs Step 4. App registration in pCloud App Console required;
  `[!]` review/approval requirements unverified — check console terms.

### 4.7 S3-compatible (CLOUD-017) — user's own bucket
- API: S3 REST + SigV4; user supplies endpoint/region/bucket/access key/
  secret (encrypted). Multipart upload: parts 5 MiB–5 GiB, ≤10,000 parts,
  single PUT ≤5 GB; presigned URLs ≤7 days; ListObjectsV2 pagination;
  server-side CopyObject (multipart copy for large); range GET; checksums.
  Sources: AWS S3 User Guide (docs.aws.amazon.com) — re-open at build time.
- Semantics gaps stated in UI: folders are prefixes (empty folder = marker
  object), rename/move = copy+delete, no trash (bucket versioning is not
  trash), no search (prefix listing only), no quota, sharing = presigned
  URL with expiry warning. S3-compatible vendors vary — capability probe
  per endpoint, failures mapped honestly.

### 4.8 MEGA (CLOUD-018) — licence-gated
- SDK: official C++ SDK with Android (SWIG/Java) example; end-to-end
  encrypted storage, rubbish bin, sharing, quota, transfer resume.
  Repo licence BSD-2-Clause: https://github.com/meganz/sdk .
- Blocker: MEGA's code licence for its apps (updated 14 May 2025) grants
  non-commercial use only and expressly bars commercial purposes including
  "integration with competing cloud storage services" and monetised
  distribution: https://raw.githubusercontent.com/meganz/MEGAsync/master/LICENCE.md .
  Whether BSD-2 SDK use in a multi-cloud (competing-services) file manager
  is permitted commercially is `[!]` unresolved — requires written
  clarification/licence from MEGA (support@mega.io per licence) before any
  implementation. Native SDK also needs 16 KB alignment + app-key/ToS
  compliance. Do not start Step 4 MEGA work without that answer.

### 4.9 TeraBox (CLOUD-019) — blocked
- No verified official public developer API/OAuth programme for third-party
  file-manager apps found 2026-12-25. Existing integrations use undocumented
  web endpoints + browser session cookies — credential scraping/private
  endpoints, forbidden by RULES.md and brittle. A partner-gated "Open
  Platform" is mentioned in third-party sources `[!]` unverified from
  TeraBox itself. Verdict: **not promised, not listed in provider picker.**
  Revisit only if TeraBox publishes official developer docs.

## 5. Network protocols (NETWORK-001…006)

| Protocol | Library candidates (licence) | Notes |
|---|---|---|
| SMB2/3 | SMBJ (Apache-2.0); avoid jcifs-ng (LGPL) unless accepted | Guest/credential, signing; SMB1 refused |
| SFTP | SSHJ (Apache-2.0) or JSch fork mwiede (BSD) | Host-key TOFU + fingerprint block; key auth |
| FTP/FTPS | Apache Commons Net (Apache-2.0) | Plain FTP cleartext warning; FTPS cert verify |
| WebDAV | Own OkHttp implementation preferred | Sardine-Android maintenance `[!]` verify; own impl = control of streaming/resume |
Licences re-verified at pin time; native deps need 16 KB alignment.
Discovery: mDNS (NSD) optional; manual entry always works.

## 6. Archive/PDF library notes (PREVIEW-003/007/008)

ZIP: zip4j (Apache-2.0, password AES) and/or Commons Compress (Apache-2.0;
TAR/GZIP/7z read-write subsets). RAR: extraction only via UnRAR-licence
code (junrar) — licence permits handling RAR, forbids recreating RAR
compression; not OSI-free — user decision before bundling; **RAR creation
never**. 7-Zip JBinding: LGPL + unRAR restriction + native size/16 KB risk
— prefer Commons Compress pure-Java. PDF: platform `PdfRenderer` first
(no licence/size cost); evaluate PDFium-based lib only if search/outline
needs exceed it. All licences bundled in About (SETTINGS-004).

## 7. What needs the user (Step 3/4 prerequisites)

Google Cloud project + OAuth consent/verification ownership; Dropbox app
+ production application; Microsoft Entra app registration; Box/pCloud app
registrations; test accounts per provider; MEGA licence answer; decision
on Box backend vs skip. Until then live verification = `[!]` blocked,
mock contract tests proceed.

## 8. Research addendum (official-docs deep check, 2026-12-25)

Refinements from a second official-source pass; where this section and
§4 differ, this section wins and §4 is to be reconciled at adapter build.

- **Drive:** native Android auth is Credential Manager + `AuthorizationClient`
  with Android OAuth client (package + SHA-1), no client secret/redirect —
  not AppAuth/PKCE. Resumable chunks multiples of 256 KB, session URI valid
  1 week. Quota units: 1,000,000/min/project, 325,000/min/user/project;
  max upload 5 TB, Workspace 750 GB/day upload+copy. Scaled-tier/billing
  changes announced from 2026-11-24 / 2027-04-01 — re-check before launch.
  Sources: https://developers.google.com/workspace/drive/api/guides/manage-uploads ,
  https://developers.google.com/workspace/drive/api/guides/quotas ,
  https://developers.google.com/workspace/docs/api/auth .
- **Dropbox:** single upload <150 MB; upload-session chunks multiples of
  4 MB recommended, session max 7 days, max file ~2.2 TB. Rate limits
  per-authorization, numbers unpublished, 429+Retry-After. Official Java
  SDK MIT. Sources: https://docs.dropboxapi.com/dropbox-api/docs/performance ,
  https://docs.dropboxapi.com/dropbox-api/docs/oauth .
- **OneDrive:** MSAL Android official, multi-account mode supported;
  delegated `Files.ReadWrite(.All)` admin-consent-not-required; publisher
  verification optional but reduces consent friction; Graph global limit
  130,000 req/10s/app plus service throttling; max file 250 GB.
  Sources: https://learn.microsoft.com/en-us/graph/throttling-limits ,
  https://learn.microsoft.com/en-us/onedrive/developer/rest-api/concepts/permissions_reference?view=odsp-graph-online .
- **Box verdict tightened to RISKY:** documented flow is auth-code +
  client secret only, no PKCE found in official docs, HTTPS-only redirects
  (localhost exception), Android SDK unsupported since 2023-05-31 (Java SDK
  recommended), rate limits 1,000 req/min/user + 240 uploads/min/user,
  enterprise API-call allocation counts custom-app calls. Viable only with
  a backend token proxy or user-supplied credentials.
  Sources: https://developer.box.com/guides/authentication/oauth2/without-sdk.md ,
  https://developer.box.com/guides/api-calls/permissions-and-errors/rate-limits/ ,
  https://developer.box.com/guides/mobile/android .
- **Nextcloud specifics verified:** Login Flow v2 (`/index.php/login/v2`,
  poll, per-device app password); chunked upload v2 (chunks 5 MB–5 GB,
  ≤10,000, 24h expiry, final MOVE assembles); trashbin DAV
  list/restore/empty; OCS Share API; RFC 5323 SEARCH; quota DAV props with
  sentinel values. Generic WebDAV search is RFC 5323 SEARCH, not REPORT.
  Sources: https://docs.nextcloud.com/server/stable/developer_manual/client_apis/LoginFlow/index.html ,
  https://docs.nextcloud.com/server/latest/developer_manual/client_apis/WebDAV/trashbin.html .
- **ownCloud:** oC10 OAuth2 clients registered per-instance (friction for a
  public app — expect app-password fallback); oCIS OIDC bearer + spaces
  model; trash/share/search parity with Nextcloud `[!]` unverified.
- **MEGA gate clarified:** beyond SDK BSD-2, MEGA Terms cl.23: API use
  requires developer registration and **MEGA approval of the application
  before publishing** (api@mega.io), revocable at any time. Blocked until
  approved; never reuse MEGA Android app source (restrictive licence).
  Source: https://mega.io/terms .
- **TeraBox clarified:** official "Open Platform" exists (announced
  Dec 2024) but is partner/contact-gated — no public docs, console, OAuth
  endpoints or self-serve keys. Still BLOCKED for self-serve; only path is
  a partner agreement. Sources: https://www.terabox.com/integrations ,
  https://blog.terabox.com/terabox-december-2024-product-updates/ .
- **S3:** ListObjectsV2 ≤1,000/request; CopyObject single-op ≤5 GB,
  multipart copy above. **SMB:** SMBJ Apache-2.0 (Android suitability
  `[!]` device-test), jcifs-ng LGPL — prefer SMBJ. **SFTP:** SSHJ
  Apache-2.0 preferred. **FTPS:** Commons Net Apache-2.0; must set hostname
  verifier (not default).
- **PDF:** platform PdfRenderer; API 35+ adds password PDFs, text/link
  extraction; `PdfRendererPreV` backports to API 30–34 — PREVIEW-003 plan
  stands, search feasibility improves on API 35+.
  Source: https://developer.android.com/develop/ui/views/layout/pdf/pdf-viewer .
