# Design: accounts and service authorization

The API (`backend/`) is the identity provider of the alex-app.fr services. The website uses an HttpOnly session
cookie. The desktop app (Electron) gets **DPoP-bound ES256 access tokens** that the services (ocr, mcp) verify
offline. Contract: `backend/src/main/resources/static/openapi.yaml` (Swagger: https://api.alex-app.fr/swagger-ui.html).
Reference client in Java: `backend/src/test/java/fr/alex_app/api/oauth/DesktopApp.java` and `DesktopAuthorizationTests.java`.

## Constants

| What | Production | Local (`docker compose up`) |
|---|---|---|
| Issuer (`iss`) | `https://api.alex-app.fr` | `http://localhost:8085/api` |
| Token endpoint (= DPoP `htu`) | `https://api.alex-app.fr/oauth/token` | `http://localhost:8085/api/oauth/token` |
| Revocation | `https://api.alex-app.fr/oauth/revoke` | `…/api/oauth/revoke` |
| JWKS | `https://api.alex-app.fr/.well-known/jwks.json` | `…/api/.well-known/jwks.json` |
| Consent page (site) | `https://www.alex-app.fr/autoriser` | `http://localhost:8085/autoriser` |
| `client_id` | `eactes-desktop` (public client: no secret) | same |
| Resources → scope | `https://ocr.alex-app.fr` → `ocr:convert`; `https://mcp.alex-app.fr` → `mcp:tools`; `https://api.alex-app.fr/backup` → `backup:rw` (served by this API under `/backup/v1`, role `BACKUP_BETA` during the beta); `https://api.alex-app.fr/account` → `account:billing` (served under `/desktop/v1`: the plugin writes the account's billing identity) | same URIs |
| Roles allowed on both | `CUSTOMER` or `FREEBIE` | same |
| Lifetimes | access token 5 min, code 60 s, refresh token 14 days idle, device 90 days | same |
| MCP endpoint (= DPoP `htu`) | `https://mcp.alex-app.fr/mcp` | `http://localhost:8090/mcp` (mcp.alex-app.fr stack, `LEGI_AUTH_*` from its `.env.example`) |

## 1. Electron: getting credentials for a service

Once per installation (or when a refresh fails with `invalid_grant`):

1. **DPoP key**: `crypto.subtle.generateKey({name:"ECDSA", namedCurve:"P-256"}, false, ["sign"])` in the renderer;
   persist the `CryptoKey` in IndexedDB (non-extractable: it can sign, never be read). `jkt` = RFC 7638 thumbprint of
   the public JWK: `base64url(sha256('{"crv":"P-256","kty":"EC","x":"…","y":"…"}'))` (members in that order, no spaces).
2. **PKCE**: `verifier` = 32 random bytes base64url (43 chars); `challenge` = base64url(sha256(verifier)).
   **state** = 32 random bytes base64url.
3. **Loopback**: listen on `127.0.0.1`, random free port, path `/callback`. Never `localhost`, never a custom scheme.
4. **Open the system browser** (`shell.openExternal`, never a BrowserWindow) on
   `https://www.alex-app.fr/autoriser?response_type=code&client_id=eactes-desktop&redirect_uri=http%3A%2F%2F127.0.0.1%3A<port>%2Fcallback&code_challenge=<challenge>&code_challenge_method=S256&state=<state>&dpop_jkt=<jkt>&resource=https%3A%2F%2Focr.alex-app.fr&resource=https%3A%2F%2Fmcp.alex-app.fr`
   Optional, outside OAuth: `&device_hint=<name>` (the Obsidian plugin sends « <vault> — <host> »): the page
   proposes it as the device name (editable, ≤ 64); without it, « Obsidian — <system> ». The API never reads it.
5. **Callback** `GET /callback?code=…&state=…&iss=…`: check `state` and `iss` equal yours, else drop it.
   `error=access_denied` means the user refused.
   **Consenting again with the same DPoP key** (a new resource such as the backup, or the approval due every 90
   days) **renews the device's grant**: same identifier (`sid` of the tokens, the device's identity in the backup's
   keyring), resources added to those it had, a full lifetime again; its older refresh tokens are dropped. A new key,
   or a revoked device, gets a new grant. Keep the key across re-approvals.
6. **Exchange** (form-encoded `POST` to the token endpoint, header `DPoP: <proof>`):
   `grant_type=authorization_code&code=…&redirect_uri=<same>&code_verifier=…&client_id=eactes-desktop&resource=https://ocr.alex-app.fr`
   → `{access_token, token_type:"DPoP", expires_in:300, refresh_token, scope}`.
7. **Store** `refresh_token` with `safeStorage.encryptString` (main process). Keep access tokens in memory only.

**DPoP proof** (a JWT signed with the key, one per request, never reused):
header `{"typ":"dpop+jwt","alg":"ES256","jwk":{public JWK: kty, crv, x, y}}`,
claims `{"jti":<uuid>,"htm":"POST","htu":<token endpoint, exact>,"iat":<now s>,"nonce":<last DPoP-Nonce>}`.
WebCrypto ECDSA signatures are already the raw `r||s` that JWS expects.

**Nonce**: the token endpoint answers every response with a `DPoP-Nonce` header. With no or an old nonce it answers
`400 {"error":"use_dpop_nonce"}`: retry once with the new nonce. Keep the latest one.

**Refresh** (one access token per service, `aud` is a single resource): `grant_type=refresh_token&refresh_token=…&client_id=eactes-desktop&resource=<service>`
→ a new access token **and a new refresh token**: store it at once, the old one is dead. Refresh when
`expires_in` is nearly over or on a `401` from a service. Serialize refreshes: two parallel refreshes with the same
token are a replay, and the server revokes the device (`invalid_grant`, back to step 1).

**Calling a service**: `Authorization: DPoP <access_token>` and `DPoP: <proof>` with `htm`=method, `htu`=the
service URL without query/fragment, `ath`=base64url(sha256(access_token)), plus `nonce` if the service asked for one.

**Calling mcp** (`POST` JSON-RPC to the MCP endpoint; `GET` is a public card, no token):
- **Its own access token.** The code exchange returns a token for one resource only: get the mcp one with a
  refresh `resource=https://mcp.alex-app.fr`. Keep one access token per service in memory; each refresh also
  rotates the refresh token, so ocr and mcp refreshes go through the same serialized queue.
- **A fresh proof on every POST**, notifications included: `htm`=`POST`, `htu`=the endpoint exactly
  (`https://mcp.alex-app.fr/mcp`: no trailing slash, no query; `https://api.mcp.alex-app.fr/mcp` also answers,
  then `htu` names that host), `ath`=base64url(sha256(the mcp access token)), `jti` a new UUID (≤ 256 chars),
  `iat`=now. mcp sends no `DPoP-Nonce` and needs no `nonce` claim.
- **Clock**: `iat` must be within ±60 s of the server, `exp`/`nbf` get 60 s of skew. A desktop clock off by
  more fails every call with `401`: say so to the user rather than looping.
- **`401`** (`WWW-Authenticate: DPoP error="invalid_token", algs="ES256"`, no detail): refresh the mcp token
  once and retry with a new proof. A refresh failing with `invalid_grant` → back to step 1; a second `401` after
  a good refresh → surface the error (often the clock), do not loop.
- **`403`** (`error="insufficient_scope"`): the token is valid but the account has no `CUSTOMER`/`FREEBIE` role,
  or the device was authorized without the mcp resource (`scope` empty in the token response). Do not retry:
  tell the user (subscription, or authorize again with both `resource=` parameters).
- **Other AI clients** (Claude Desktop, `.mcp.json`): static headers cannot carry a per-request proof. MCP
  assistants (Claude Code, hence Claudian in Obsidian, whatever model it runs) use the `eactes-assistant` client,
  below; a client unable to use it would need a signing bridge.

**MCP assistants (`eactes-assistant`, mcp only, bearer).** The client is the MCP software (Claude Code, which
Claudian runs), not the model behind it. Claude Code speaks the MCP authorization (OAuth + PKCE) but cannot sign a
DPoP proof per request (its `headersHelper` runs once per connection, a proof once per request). Any MCP client with
a preset client id, PKCE S256 and a loopback callback can use the same client. So a second public client, `application.yml` `eactes.oauth.clients`, with its own rules:
- resource `https://mcp.alex-app.fr` only (also named `https://mcp.alex-app.fr/mcp`), the default when the request
  names none; never ocr, so a stolen token only reaches public legal data, for 5 minutes;
- callback `http://localhost:<port>/callback` accepted (what Claude Code and most MCP clients send), besides 127.0.0.1;
- no `dpop_jkt`, no `DPoP` header at the token endpoint: tokens without `cnf`, `token_type: "Bearer"`, `client_id:
  "eactes-assistant"`; same PKCE, lifetimes, rotation with reuse detection, revocation, device list;
- Flyway `V4__oauth_assistant.sql`: a key stays mandatory for `eactes-desktop` grants and codes.
The plugin declares it in the vault's `.mcp.json`:
`{"type":"http","url":"https://mcp.alex-app.fr/mcp","oauth":{"clientId":"eactes-assistant","scopes":"mcp:tools",
"authServerMetadataUrl":"https://api.alex-app.fr/.well-known/oauth-authorization-server"}}`; `/mcp` in Claudian
opens `/autoriser` in the browser. mcp accepts `Authorization: Bearer` only for such tokens (§2).

**Sign out**: form `POST /oauth/revoke` `token=<refresh_token>&client_id=eactes-desktop`; delete the stored token and key.

## 2. A service (ocr, mcp): checking authorization

For every request, in this order; any failure → `401` with
`WWW-Authenticate: DPoP error="invalid_token", algs="ES256"` (no detail on which check failed):

1. `Authorization: DPoP <jwt>` present (not `Bearer`: a DPoP-bound token must never be accepted as bearer).
   mcp only: `Authorization: Bearer <jwt>` is accepted for a token with `client_id` = `eactes-assistant` and no `cnf`
   (then no step 5); any other token presented as bearer → `401`.
2. JWT header: `alg` exactly `ES256`, `typ` exactly `at+jwt`, `kid` present. Reject anything else before any
   key lookup (`none`, `HS256`, embedded `jwk`/`jku`/`x5u` are ignored, never followed).
3. Key = JWKS entry with that `kid`. Cache the JWKS ≤ 10 min; on an unknown `kid`, refetch at most once per minute
   (keys rotate daily and change on every API restart). Verify the signature.
4. Claims: `iss` = issuer; `aud` contains this service's resource URI; `exp` > now and `nbf` ≤ now (60 s skew max);
   `client_id` = `eactes-desktop` (mcp: or `eactes-assistant`, bearer).
5. DPoP proof (header `DPoP`, exactly one): `typ`=`dpop+jwt`, `alg`=`ES256`, `jwk` a **public** P-256 key, signature
   valid with that `jwk`; `htm` = request method; `htu` = this request's external URL (scheme+host+path, as the
   client sees it behind Caddy); `iat` within ±60 s; `ath` = base64url(sha256(the access token)); `jti` never seen
   in the last 5 min (in-memory set); RFC 7638 thumbprint of `jwk` = the token's `cnf.jkt`.
6. Authorization: `scope` contains this service's scope; `roles` contain `CUSTOMER` or `FREEBIE` (or a finer
   service rule). Failure here → `403` `error="insufficient_scope"`.
7. Identity for logs and quotas: `sub` (user UUID), `sid` (device). Never log the token or the proof.

Libraries: **mcp (Spring Boot)**: `spring-boot-starter-oauth2-resource-server` with
`NimbusJwtDecoder.withJwkSetUri(jwks).jwsAlgorithm(ES256)` plus issuer/audience validators, and the DPoP support of
Spring Security's resource server (6.5+) or a filter doing step 5 with Nimbus. **ocr (Python)**: PyJWT
`PyJWKClient(jwks)` + `jwt.decode(token, key, algorithms=["ES256"], audience=…, issuer=…)`, then step 5 with
`jwt.decode(proof, PyJWK(header["jwk"]).key, algorithms=["ES256"])`. Test with real proofs (see `DesktopApp.java`).

## 3. Useful to know

- **Website pages to build** (Angular, same origin, `HttpClient` with `withXsrfConfiguration()` defaults:
  cookie `XSRF-TOKEN`, header `X-XSRF-TOKEN`; call `GET /api/auth/csrf` before the first POST):
  `/compte/confirmer?token=` → `POST /api/auth/verify-email`; `/compte/nouveau-mot-de-passe?token=` →
  `POST /api/auth/password/reset`; `/compte/supprimer?token=` → `POST /api/account/deletion/confirm`;
  `/compte/mot-de-passe-oublie` → `POST /api/auth/password/forgot`; `/autoriser?…` → `POST /api/oauth/authorize/check`
  to show the screen, then `POST /api/oauth/authorize` with the same fields + `approve` (+ `deviceName`), then
  `location.href = redirectTo`. A token page must POST only after a user click (mail scanners open links).
  Serve `/autoriser` with `Content-Security-Policy: frame-ancestors 'none'`. Built: `frontend/src/app/pages/autoriser.page.ts`
  (no session → `/compte/connexion?retour=` and back), header in `frontend/Caddyfile`.
- **Errors**: problem details with a stable `code` everywhere (`openapi.yaml` Problem); RFC 6749 `{error}` on
  `/oauth/token` and `/oauth/revoke` only.
- **Billing identity**: `/compte` (rubrique « Informations de facturation ») → `PUT /api/account/billing` →
  `eactes.billing_profile`, one row per account (`user_id` is the key, `ON DELETE CASCADE`). Raison sociale,
  address, SIREN always; SIRET and French VAT number optional. Numbers are stored normalized (digits only, VAT
  upper-cased, separators typed by the lawyer removed) and checked before the write: 9 and 14 digits, their Luhn
  key, and the SIRET beginning with the SIREN (`BillingRules`, repeated by CHECK constraints in V3). The whole
  profile is replaced at every save, so an empty optional field clears it. `GET /api/account` carries it as
  `billing`, `null` until it is filled; admin listings do not return it.
- **Local**: emails are printed to the API log, links included (`docker compose logs api | grep -A8 "mail (log"`).
  Give a test user access: `UPDATE eactes.app_user SET roles='{USER,CUSTOMER}' WHERE email='…'` (local db:
  `docker compose exec db psql -U eactes eactes`).
- **Secrets never stored in clear**: session cookies, email links, codes, refresh tokens are SHA-256 hashed in the
  database; passwords Argon2id; signing keys exist only in the API's memory.
- **Revocation**: password change/reset, role removal, account deletion and the device list revoke devices at
  once; already-issued access tokens live ≤ 5 min (services need no revocation check).
- **Changing the contract**: edit `openapi.yaml` and the controller together; `SpecContractTests` fails otherwise.
  New tables: a new Flyway `V<n>__…sql` in the `eactes` schema only (the database is shared with mcp).
- **Tests**: only for code with cccc cognitive complexity > 5 or a regex (AGENT.md).

## 4. The backup service (`/backup/v1`)

The encrypted backup of the desktop app (spec: the plugin's `BACKUP-SPEC.md`, `BACKUP-CRYPTO.md`). The server is
**zero-knowledge**: it stores ciphertexts, hashes and counts, never a file name, a path or a content, and cannot
check what devices certify (keyring tags, commit tokens): it checks shape, binding and order, devices verify the rest.

- **Access**: `backup/auth/` — DPoP token for `https://api.alex-app.fr/backup` (role `BACKUP_BETA`), and **the grant
  checked on every request** (a revoked device is refused at once, `403 DEVICE_REVOKED`, with `"wipe": true` when a
  remote wipe was asked); `X-Eactes-Client` version header (`426 CLIENT_TOO_OLD`).
- **Isolation**: every backup table is under **forced Row Level Security** bound per transaction to the caller's
  account (`BackupRls.bind`, `set_config('eactes.user_id', …, true)`); integration tests run as the restricted
  `eactes` role. Jobs across accounts bind one account per transaction; queues that must outlive an account
  (`backup_purge`) or run across accounts (`backup_gc`) hold identifiers only, without RLS.
- **Services**: `VaultService` (mirror, keyring, devices, rotation `PUT /keyring/{e+1}`, labels, device events),
  `ObjectService` (presigned uploads bound to size and SHA-256, batch confirmation, adoption of `known` objects,
  downloads, quota), `CommitService` (`/files:commit` on the chain's head with optimistic locks, `/changes` by whole
  commits, quarantine of mass destructions), `PairingService`, `ConfirmationService` (what a device cannot do
  alone: replace or delete the mirror, quarantine decisions — confirmed on the site), `BackupRevocation` (in the
  revoking transaction: rotation required, pairings cancelled, email), `BackupAlerts` (emails: quota, late device,
  quarantine, rollback, replacement, mass deletion), `BackupOverview` (the account page), `BackupMaintenance`
  (erasing after 30 days, daily purge, reconciliation with the bucket, usage points, late devices), `OpsWatch`
  (database backup heartbeat).
- **Storage**: `backup/storage/S3ObjectStorage` (AWS SDK v2, any S3-compatible host, Garage locally); the API's key
  cannot delete, the erasing key can (`ALEX_BACKUP_S3_GC_*`).
- **Database backup**: by the host, not the API (`deploy/db-backup.sh`, DEPLOY.md « Database backup »).
- **Tests**: `backend/src/test/java/fr/alex_app/api/backup/` against Postgres and Garage (Testcontainers); vectors
  shared byte for byte with the plugin (`crypto/`); the plugin's `npm run e2e:backup` runs the real scenario against
  the published `develop` image.
