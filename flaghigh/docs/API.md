# FlagHigh API v1

Base path: **`/api/v1`** (all routes are also reachable via the Vite dev proxy at
`http://localhost:5173/api/v1`).

- Content type: `application/json` for request bodies (a wrong `Content-Type` on a state-changing
  route is rejected with `415 unsupported_media_type`).
- All timestamps are **epoch milliseconds UTC** in request/response bodies unless written as an
  ISO-8601 string (e.g. `nextEligibleAt`, `time`).
- Every response has an `x-request-id` header; API responses are `cache-control: no-store`.
- No response ever contains passwords, raw IPs, session tokens, or other users' emails.

---

## 1. Conventions

### 1.1 Authentication

Cookie-based sessions:

| Cookie | Purpose | Attributes |
|---|---|---|
| `fh_session` | Registered-user session. Random 256-bit hex token; the DB stores only `SHA-256("session:<token>:<SESSION_SECRET>")`. | `HttpOnly`, `SameSite=Lax`, `Path=/`, `Secure` when `APP_ENV=production`, 30-day TTL |
| `fh_csrf` | Double-submit CSRF token (non-HttpOnly so the SPA can read it). | `SameSite=Lax`, `Path=/` |
| `fh_admin` | Separate admin session (distinct cookie and table; logging in as admin never grants a user session and vice-versa). | `HttpOnly`, 12-hour TTL |
| `fh_anon` | Anonymous participation session (only when anonymous participation is enabled). | `HttpOnly` |

**State-changing requests** (`POST`, `PATCH`, `PUT`, `DELETE`) must:

1. come from the same origin (`Origin` header, when sent, must equal the request origin or
   `APP_BASE_URL`), and
2. send `Content-Type: application/json`, and
3. echo the `fh_csrf` cookie in the `x-csrf-token` header.

Failure → `403 csrf_failed` or `403 forbidden`, `415 unsupported_media_type`.

> The first page load from the SPA obtains the `fh_csrf` cookie via any API call; the SPA client
> (`apps/web/src/lib/api.ts`) reads it and attaches the header automatically.

### 1.2 Error shape

Every error is:

```json
{
  "error": {
    "code": "cooldown_active",
    "message": "You already participated in the last four hours",
    "details": { "nextEligibleAt": 1765714000000, "remainingSeconds": 14391 }
  },
  "requestId": "94be91e8-5ee8-4b24-a123-95ccd0edc508"
}
```

- `code` is a stable machine-readable string (snake_case). `message` is human-readable English.
- `details` is optional and shape depends on `code` (e.g. cooldown timings, rate-limit
  `retryAfterMs`, Zod `fields`).
- Zod validation failures return `400` with `code: "validation_error"`,
  `details.fields: [{ path, message, code }]`.

Common codes: `validation_error`, `unauthorized`, `forbidden`, `not_found`, `conflict`,
`rate_limited`, `csrf_failed`, `unsupported_media_type`, `server_error`, plus domain codes below.

### 1.3 Rate limits

Rate limits are fixed-window counters in `rate_limits (bucket_key, window_start, count)` keyed by a
server-side bucket (IP HMAC or user id, never raw IP). When exceeded → `429 rate_limited` with
`details.retryAfterMs`.

| Area | Limit (typical) |
|---|---|
| `POST /auth/start` | per IP + per email, 60 s resend cooldown (`details.retryAfterMs`) |
| `POST /auth/verify` | 5 wrong attempts per OTP → `429 code_locked`; then a new code is needed |
| `POST /participations` | per-user cooldown (4 h) + request rate limit |
| `POST /teams/:slug/invitations` | pending invitations capped at 50 per team |
| `GET /search` | per-IP rate limit |
| `POST /uploads` | per-user rate limit |
| Admin login/resend | 60 s resend cooldown |

### 1.4 Pagination

List endpoints accept `page` (1-based, default 1) and `pageSize` (default varies, max 100) and
return `{ …, page, pageSize, total }`.

---

## 2. Public / meta

| Method | Path | Description |
|---|---|---|
| `GET` | `/health` | Liveness. → `{ status: "ok", time, version: 1 }` (503 `degraded` if DB unreachable) |
| `GET` | `/ready` | Readiness: `{ status: "ready"|"not_ready", countries, anonymousEnabled, turnstileConfigured, emailMode }` (503 if no countries) |
| `GET` | `/config` | Public runtime config for the SPA: `{ appEnv, demoSeed, turnstileSiteKey, turnstileConfigured, anonymousEnabled, emailMode, locales[12] }` |

---

## 3. Authentication and account

| Method | Path | Auth | Body | Returns |
|---|---|---|---|---|
| `POST` | `/auth/start` | public | `{ email, turnstileToken? }` | `{ ok: true, sent: true, devCode?, resendAfterMs, expiresAt, emailMode, purpose }` — in `EMAIL_MODE=dev`, `devCode` is the 6-digit code. `429 rate_limited` with `details.retryAfterMs` if within the 60 s resend window; `403 captcha_failed` when Turnstile is configured and fails. |
| `POST` | `/auth/verify` | public | `{ email, code, username?, displayName?, locale? }` | `{ ok: true, isNewUser, csrf, user: { id, username, email, email_verified, display_name, locale, is_admin } }` + sets `fh_session` (HttpOnly) and `fh_csrf` (readable) cookies. Creates the account on first verify. |
| `POST` | `/auth/logout` | session or public | — | `{ ok: true }`; revokes the session server-side and clears cookies. If a session exists, the CSRF header must match the `fh_csrf` cookie. |
| `GET` | `/me` | session or public | — | When signed in: `{ authenticated: true, csrf, user: { id, username, email, email_verified, display_name, bio, locale, is_public, show_activity, notify_email, is_admin, role, created_at, home_city_slug, home_city_name, score, last_event_at, next_eligible_at, remaining_seconds, avatar_url }, team, invitations, badges }`. When **not** signed in it returns **200** `{ authenticated: false, csrf, anonymousEnabled }` and sets a fresh `fh_csrf` cookie (this is how the SPA bootstraps its CSRF token). |
| `PATCH` | `/me` | session | `{ display_name?, bio?, locale?, homeCitySlug?, is_public?, show_activity?, notify_email?, username? }` | Updated user. |
| `GET` | `/users/:username` | public (session-aware) | — | Profile: `{ private, id, username, display_name, bio, created_at, home_city_slug, home_city_name, score, last_event_at, rank, team_slug, team_name, team_score, avatar_url, badges[], history[], is_public, show_activity }`. `email` is never included; a profile with `is_public = false` returns `badges: []` to strangers. |
| `GET` | `/users/:username/badges` | public | — | `{ badges: [{ code, name, description, icon, awarded_at }] }` |

OTP rules: TTL 10 minutes (`OTP_TTL_MS`), single-use (`consumed_at`), 5 attempts max
(`429 code_locked`), a new code invalidates older unused ones for the same email/purpose. Emails
are normalized to lowercase/trimmed. Only `SHA-256` of the code is stored.

---

## 4. Geography

| Method | Path | Query | Returns |
|---|---|---|---|
| `GET` | `/countries` | `locale`, pagination | `{ countries: [{ id, slug, cca2, cca3, name, flag, region, subregion, capital, score?, cityCount? }], total, … }` |
| `GET` | `/countries/:slug` | `locale` | The country object itself (all `name_<locale>` fields, `cca2`, `cca3`, `ccn3`, `region`, `subregion`, `capital`, `flag_emoji`, `latitude`, `longitude`, `area_km2`, `score`, `rank`, `cityCount`, `cities`…), 404 if unknown/disabled. |
| `GET` | `/cities` | `country`, `q`, `locale`, `page`, `pageSize` | `{ cities: [{ id, slug, name, countrySlug, countryName, flag, cca2, latitude, longitude, population, score }], total, … }` |
| `GET` | `/cities/:slug` | `locale` | City object: `{ id, country_id, slug, name, name_fa, …, latitude, longitude, population, is_capital, enabled, merged_into_id, country_slug, country_name, country_name_fa, country_flag, country_cca2, score, last_event_at, rank, recent[], canonicalSlug, redirectedFrom, display_name }`. If `:slug` is a merged/old slug it resolves through `city_redirects` to the canonical city (`canonicalSlug`, `redirectedFrom`). |
| `GET` | `/cities/:slug/score` | — | `{ slug, name, score, rank, country: { slug, name }, last_event_at }` — lightweight score for polling/refresh. |
| `GET` | `/search` | `q` (≥2 chars), `locale` | `{ countries: [{ slug, name, cca2, flag }], cities: [{ slug, name, name_fa, countrySlug, countryName, countryNameFa, flag, cca2, latitude, longitude, population, score, isCapital, display_name }] }` |
| `GET` | `/map/summary` | `locale` | `{ generatedAt, maxScore, totalScore, countries: [{ cca2, ccn3, slug, score, bucket, prominence, activeCities }], … }` — data for the globe. |
| `GET` | `/map/countries` | `locale` | Countries with polygon metadata + score (for the MapLibre layer). |
| `GET` | `/map/cities` | `bbox?`, `minScore?`, `locale` | City points for the map (bounded). |
| `GET` | `/geo/countries` | — | Static-ish country list for forms (id, slug, cca2, name, flag, region). |

Names are localized via the `name_<locale>` columns (12 languages) with fallback to `name_en`.

---

## 5. Participation and scores

| Method | Path | Auth | Body | Returns |
|---|---|---|---|---|
| `POST` | `/participations` | session (or anonymous if enabled) | `{ citySlug, idempotencyKey, turnstileToken? }` | **201** `{ accepted: true, eventId, city: { id, slug, name, countryId, countrySlug }, acceptedAt, nextEligibleAt, score: { city, country, user, team? } }`. Idempotent replay with the same key returns **201** with the *existing* event and unchanged scores. `429 cooldown_active` also includes top-level `nextEligibleAt`/`remainingSeconds`. |
| `GET` | `/participations/me` | session | `?page&limit` | `{ events: [{ id, citySlug, cityName, countrySlug, countryName, teamSlug, acceptedAt }], page, limit, total, nextEligibleAt, remainingSeconds, cooldownSeconds: 14400, anonymousCooldownSeconds: 43200 }` |
| `POST` | `/anonymous/session` | public + Turnstile | `{ turnstileToken }` | Creates the `fh_anon` cookie when `anonymous_participation` is enabled **and** Turnstile is configured. Otherwise `403 anonymous_disabled` (the flag and Turnstile are both off by default). |
| `GET` | `/leaderboards/:type` | public | `type ∈ {cities, countries, teams, users}`, `page`, `pageSize`, `locale` | `{ type, rows: [{ rank, id, slug, name, name_fa, score, reachedAt, extra, display_name }], page, pageSize, total }`. For `countries`, `extra = { cca2, flag, capital, region }`; for `cities`, `extra` carries the country name + cca2. |
| `GET` | `/stats/overview` | public | `locale` | `{ generatedAt, counts: { cities, countries, teams, users, acceptedEvents, acceptedLast24h }, activeChallenge: { slug, title, kind, starts_at, ends_at } | null, topCountry: { slug, name_en, name_fa, flag_emoji, score } | null }` |

Participation errors: `400 validation_error`, `401 unauthorized`, `403 forbidden`, `404 not_found`,
`409 idempotency_conflict`, `429 cooldown_active` (`details.nextEligibleAt`,
`details.remainingSeconds`), `429 rate_limited`.

Ranking: score DESC → earlier `reachedAt` → `id` ASC (see `docs/SCORING.md` §7).

---

## 6. Teams

| Method | Path | Auth | Body | Returns |
|---|---|---|---|---|
| `POST` | `/teams` | session | `{ name, description?, homeCitySlug?, logoUploadId? }` | `201 { ok: true, team: { id, slug, name, description } }`. `409 already_in_team` if the user already has an active team. |
| `GET` | `/teams` | public | `?q&page&pageSize` | Team directory `{ teams: [...], total }`. |
| `GET` | `/teams/:slug` | public | — | `{ id, slug, name, description, logo_upload_id, home_city_id, owner_id, status, created_at, updated_at, score, last_event_at, member_count, home_city_name, home_city_slug, logo_key, rank, members: [{ user_id, role, joined_at, username, display_name, score, avatar_key }], history: [{ username, role, joined_at, left_at }], challenges, recent }` |
| `PATCH` | `/teams/:slug` | owner/admin | `{ description?, homeCitySlug?, logoUploadId? }` | Updated team. `403 forbidden` for non-admins. |
| `GET` | `/teams/:slug/members` | public | — | `{ members: [{ username, display_name, role, joinedAt }] }` |
| `POST` | `/teams/:slug/invitations` | owner/admin | `{ username, role: "member"|"admin" }` | `201 { invitationId, token, expiresAt, username }`. `409 already_in_team`, `409 invitation_pending`, `429 rate_limited` (≥50 pending). |
| `DELETE` | `/invitations/:id` | owner/admin | — | Revokes invitation `{ ok: true }`. (`POST /invitations/:id/revoke` is an alias.) |
| `POST` | `/invitations/:token/accept` | session | — | `{ ok: true, teamSlug, teamName }`. `403` if not the invitee, `409 already_in_team`, `409 invitation_used`/`invitation_invalid`, `410 invitation_expired`. |
| `POST` | `/invitations/:token/reject` | session | — | `{ ok: true }`. |
| `POST` | `/teams/:slug/leave` | member | — | `{ ok: true }`. Owner with other members → `409 owner_must_transfer`. Sole owner → team `archived`. |
| `PATCH` | `/teams/:slug/members` | owner | `{ username, action: "set_role", role }` or `{ username, action: "remove" }` or `{ username, action: "transfer_ownership" }` | Performs role change / removal / ownership transfer. `403 forbidden` when the caller lacks the required role; the owner can never be removed. |

Team roles: `owner` > `admin` > `member`. All membership mutations write an audit row
(`team.invite`, `team.set_role`, `team.remove_member`, `team.transfer_ownership`, …) with a
`team.slug`/`username` target.

---

## 7. Challenges and achievements

| Method | Path | Auth | Body | Returns |
|---|---|---|---|---|
| `GET` | `/challenges` | public | `?phase=active|upcoming|completed|cancelled&page&pageSize&locale` | `{ challenges: [{ id, slug, kind, title, description, starts_at, ends_at, status, created_by, finalized_at, created_at, updated_at, participant_count, phase, leader, standingsTop }], generatedAt }` — `active` sorted before `upcoming`. |
| `GET` | `/challenges/:slug` | public | `locale` | The challenge object flattened: `{ id, slug, kind, title, description, starts_at, ends_at, status, created_by, finalized_at, created_at, updated_at, phase, standings, participants, progress, myTeam, nowMs }` where `standings = { rows: [{ rank, entity_kind, entity_id, label, score, first_accept_at, meta? }], final }`. |
| `POST` | `/challenges/:slug/join` | session | `{ teamSlug? }` for `team` kind | `{ joined: true }`. `409 challenge_not_active` if not active; `403 forbidden` if the caller is not owner/admin of the team (for team challenges); idempotent on repeat. |
| `GET` | `/users/:username/badges` | public | — | `{ badges: [...] }` |
| `POST` | `/challenges` | admin (also via `/admin/challenges`) | see §9 | Creates a challenge (authorized roles only). |

`standings.final === true` means results come from the immutable `challenge_results` snapshot
(after finalization) and will not change.

---

## 8. Uploads and media

| Method | Path | Auth | Body | Returns |
|---|---|---|---|---|
| `POST` | `/uploads` | session | `multipart/form-data` with `file` (or `file` + `kind ∈ {avatar, team_logo}`) | `201 { upload: { id, url, mime, bytes, width, height } }`. Allowed MIME: `image/png`, `image/jpeg`, `image/webp`, `image/gif` (validated by magic bytes), size-capped. Stored in R2 (`UPLOADS`) when bound, otherwise in `upload_blobs` (D1 fallback). |
| `GET` | `/media/:key` | public | — | Serves the uploaded image bytes with the stored `content-type` (immutable cache headers). |
| `DELETE` | `/uploads/:id` | owner | — | `{ ok: true }` soft-delete (`removed_at`, `removed_by`) and best-effort R2 delete. |

---

## 9. Admin (`/api/v1/admin/*`)

Admin endpoints require the separate **`fh_admin`** session cookie (issued by `admin/login` +
`admin/verify`) plus the same CSRF header/origin rules. Every mutation writes to
`admin_audit_logs` (`actor_id, action, target_kind, target_id, reason, meta_json, request_id,
created_at`).

| Method | Path | Body / Query | Description |
|---|---|---|---|
| `GET` | `/admin/status` | — | `{ bootstrapped: boolean, admin: { username }|null }` |
| `POST` | `/admin/bootstrap` | `{ secret, email, username? }` | One-time creation of the first admin from `ADMIN_BOOTSTRAP_SECRET`. `409 already_bootstrapped` once an admin exists; `403 forbidden` on wrong secret. |
| `POST` | `/admin/login` | `{ email }` | Sends the admin OTP (dev mode returns `devCode`). 60 s resend cooldown → `429` with `details.retryAfterMs`. |
| `POST` | `/admin/verify` | `{ email, code }` | Issues the `fh_admin` cookie (12 h TTL). |
| `POST` | `/admin/logout` | — | Revokes the admin session. |
| `GET` | `/admin/overview` | — | Counts: users, teams, cities (enabled), events today, open reports, pending uploads, active challenges, recent audit entries. |
| `GET` | `/admin/analytics` | `?days` | Aggregate `analytics_counters`: accepted/rejected participation by day and rejection reason. No per-user data. |
| `GET` | `/admin/users` | `?q&status&page&pageSize` | User list with `{ id, username, email, role, status, score, created_at }` and moderation fields. |
| `PATCH` | `/admin/users/:id` | `{ action: "suspend"|"unsuspend"|"promote"|"demote"|"set_role", reason?, until? }` | Moderation action; audited. |
| `GET` | `/admin/cities` | `?country&q&includeDisabled&page&pageSize` | City admin list (id, slug, names, enabled, `merged_into_id`, population, coordinates). |
| `PATCH` | `/admin/cities/:slug` | `{ name?, name_fa?, enabled?, is_capital? }` | Edit / disable a city. Audited (`city.update`). |
| `POST` | `/admin/cities/merge` | `{ sourceSlug, targetSlug, reason }` | Transactional merge (same country only): source disabled + `merged_into_id=target`, redirect added, target `city_stats.score` = sum of both, country stats refreshed, `city.merge` audit. `409 already_merged` / `409 cross_country_merge`. |
| `GET` | `/admin/challenges` | `?status&page&pageSize` | List challenges. |
| `POST` | `/admin/challenges` | `{ kind, slug?, title, description?, startsAt, endsAt }` (epoch ms) | Create a challenge. |
| `PATCH` | `/admin/challenges/:id` | `{ action: "update"|"publish"|"cancel", title?, description?, startsAt?, endsAt?, reason? }` | Update / cancel. `409 challenge_finalized` when editing a finalized challenge. Audited (`challenge.<action>`). |
| `POST` | `/admin/challenges/sweep` | `{ nowMs? }` | Run the phase sweep / finalization immediately. → `{ activated, finalized }` |
| `GET` | `/admin/teams` | `?q&page&pageSize` | Teams for moderation. |
| `GET` | `/admin/reports` | `?status&page&pageSize` | Abuse reports queue. |
| `PATCH` | `/admin/reports/:id` | `{ status: "resolved"|"rejected"|"open", resolution?, action? }` | Resolve a report; optional moderation action. Audited. |
| `GET` | `/admin/uploads` | `?status&page&pageSize` | Upload moderation queue. |
| `PATCH` | `/admin/uploads/:id` | `{ status: "approved"|"rejected"|"removed", reason? }` | Approve/reject an upload; sets `removed_at`/`removed_by` when removed. Audited. |
| `GET` | `/admin/audit` | `?action&actor&page&pageSize` | Audit log (newest first). |
| `GET` | `/admin/flags` | — | All feature flags `{ key, value, updated_at }`. |
| `PATCH` | `/admin/flags/:key` | `{ value: "true"|"false" }` | Toggle a feature flag (`anonymous_participation`, …). Audited. |
| `POST` | `/admin/reconcile` | `{ repair: boolean }` | Compare (and optionally repair) aggregate tables vs. the ledger → `{ city, country, user, team, ledgerEvents }` mismatch/repaired counts. |

---

## 10. Reports (abuse)

| Method | Path | Auth | Body | Returns |
|---|---|---|---|---|
| `POST` | `/reports` | session | `{ targetKind: "user"|"team"|"city"|"challenge", targetId, reason, details? }` | `201 { ok: true, id }`. Rate-limited; appears in `GET /admin/reports`. |

---

## 11. Complete route index

```
GET    /api/v1/health
GET    /api/v1/ready
GET    /api/v1/config

POST   /api/v1/auth/start
POST   /api/v1/auth/verify
POST   /api/v1/auth/logout
GET    /api/v1/me
PATCH  /api/v1/me
GET    /api/v1/users/:username
GET    /api/v1/users/:username/badges

GET    /api/v1/countries
GET    /api/v1/countries/:slug
GET    /api/v1/cities
GET    /api/v1/cities/:slug
GET    /api/v1/cities/:slug/score
GET    /api/v1/search
GET    /api/v1/map/summary
GET    /api/v1/map/countries
GET    /api/v1/map/cities
GET    /api/v1/geo/countries

POST   /api/v1/participations
GET    /api/v1/participations/me
POST   /api/v1/anonymous/session
GET    /api/v1/leaderboards/:type
GET    /api/v1/stats/overview

POST   /api/v1/teams
GET    /api/v1/teams
GET    /api/v1/teams/:slug
PATCH  /api/v1/teams/:slug
GET    /api/v1/teams/:slug/members
POST   /api/v1/teams/:slug/invitations
DELETE /api/v1/invitations/:id
POST   /api/v1/invitations/:id/revoke
POST   /api/v1/invitations/:token/accept
POST   /api/v1/invitations/:token/reject
POST   /api/v1/teams/:slug/leave
PATCH  /api/v1/teams/:slug/members

GET    /api/v1/challenges
GET    /api/v1/challenges/:slug
POST   /api/v1/challenges/:slug/join

POST   /api/v1/uploads
GET    /api/v1/media/:key   (served as /media/:key, outside /api)
DELETE /api/v1/uploads/:id

POST   /api/v1/reports

GET    /api/v1/admin/status
POST   /api/v1/admin/bootstrap
POST   /api/v1/admin/login
POST   /api/v1/admin/verify
POST   /api/v1/admin/logout
GET    /api/v1/admin/overview
GET    /api/v1/admin/analytics
GET    /api/v1/admin/users
PATCH  /api/v1/admin/users/:id
GET    /api/v1/admin/cities
PATCH  /api/v1/admin/cities/:slug
POST   /api/v1/admin/cities/merge
GET    /api/v1/admin/challenges
POST   /api/v1/admin/challenges
PATCH  /api/v1/admin/challenges/:id
POST   /api/v1/admin/challenges/sweep
GET    /api/v1/admin/teams
GET    /api/v1/admin/reports
PATCH  /api/v1/admin/reports/:id
GET    /api/v1/admin/uploads
PATCH  /api/v1/admin/uploads/:id
GET    /api/v1/admin/audit
GET    /api/v1/admin/flags
PATCH  /api/v1/admin/flags/:key
POST   /api/v1/admin/reconcile
```

> `GET /media/:key` is mounted outside `/api/v1` (see `apps/worker/src/app.ts`).

---

## 12. Quick examples (curl)

```bash
# 1. Request a login code (dev mode returns the code)
curl -s -X POST http://localhost:8787/api/v1/auth/start \
  -H 'content-type: application/json' -d '{"email":"me@example.com"}'
# → {"ok":true,"sent":true,"devCode":"123456"}

# 2. Verify and keep the session + CSRF cookies
curl -s -c /tmp/fh.jar -X POST http://localhost:8787/api/v1/auth/verify \
  -H 'content-type: application/json' \
  -d '{"email":"me@example.com","code":"123456","username":"me"}'

# 3. Read the CSRF cookie value and participate
CSRF=$(awk '/fh_csrf/ {print $7}' /tmp/fh.jar)
curl -s -b /tmp/fh.jar -X POST http://localhost:8787/api/v1/participations \
  -H 'content-type: application/json' -H "x-csrf-token: $CSRF" \
  -d '{"citySlug":"tehran","idempotencyKey":"demo-key-0001"}'

# 4. Public reads
curl -s 'http://localhost:8787/api/v1/leaderboards/countries?locale=en&pageSize=10'
curl -s 'http://localhost:8787/api/v1/search?q=teh&locale=en'
curl -s 'http://localhost:8787/api/v1/challenges?phase=active&locale=en'
```
