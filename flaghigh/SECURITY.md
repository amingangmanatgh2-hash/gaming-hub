# FlagHigh — Security model & operational precautions

> **Honesty first.** This document describes the controls that are **implemented and tested** and
> the ones that still need a professional security review. Passing the test suite does **not** make
> the application "secure". See [§10](#10-what-is-tested-vs-what-needs-review) for the gaps.

---

## 1. Threat assumptions

| # | Assumption | Consequence in the design |
|---|---|---|
| T1 | Clients are untrusted; anything they send (city id, score, role, email) can be forged. | Every score, role, cooldown and attribution is computed/validated server-side from canonical rows. The browser never submits a score. |
| T2 | Accounts and sessions can be phished or stolen. | Short-lived admin sessions, HttpOnly cookies, server-side revocation, `revokeAllUserSessions`, optional `show_activity` privacy toggle. |
| T3 | Bots/scripts will try to farm participation points. | Server-side 4 h cooldown + DB trigger (concurrency-safe), idempotency keys, per-IP/per-email rate limits, Turnstile hook, anonymous participation off by default. |
| T4 | The database may leak (backup/log exposure). | Session tokens, invitation tokens and OTP codes are stored **only as SHA-256 hashes**; raw IPs are never stored (keyed HMAC only). |
| T5 | A logged-in user may try to act as another (IDOR / CSRF). | Object-level auth checks on every mutating route (`requireTeamRole`, ownership checks), same-origin check + CSRF double-submit cookie. |
| T6 | A compromised admin account. | Separate admin session cookie/table, 12 h TTL, full audit log of every admin mutation, bootstrap is one-time. |
| T7 | Secrets may be accidentally committed. | `.env*` is git-ignored; secrets are set via `wrangler secret put`; `wrangler.toml` uses only variables + bindings. |

---

## 2. Authentication & sessions

- **No passwords.** Login is a 6-digit one-time code (OTP) sent to email (or returned as `devCode`
  in `EMAIL_MODE=dev`).
  - OTP TTL: **10 minutes** (`OTP_TTL_MS`). Single-use (`consumed_at`). Max **5** attempts
    → `429 code_locked`. Starting a new code invalidates older unused codes for the same
    email/purpose.
  - Only `SHA-256(code)` is persisted; the code is not logged.
  - Resend is rate-limited to once per **60 s** per email/IP (`429` with `details.retryAfterMs`).
- **User sessions** (`fh_session`):
  - Token = 256-bit random hex; DB `sessions.id = SHA-256("session:<token>:<SESSION_SECRET>")`.
    A DB dump cannot be replayed as a cookie.
  - Cookie flags: `HttpOnly`, `SameSite=Lax`, `Path=/`, `Secure` when `APP_ENV=production` or the
    request is HTTPS. TTL 30 days (`SESSION_TTL_MS`).
  - Revocation: `POST /auth/logout` sets `revoked_at`, clearing cookies; `revokeAllUserSessions`
    invalidates every session for a user. `lookupSession` rejects revoked, expired, or
    non-active-user sessions.
  - Session id is bound to a server secret, so rotating `SESSION_SECRET` invalidates all sessions.
- **Admin sessions** (`fh_admin`):
  - **Separate table and cookie** (`admin_sessions`), TTL 12 h, `id = SHA-256("admin:<token>:<secret>")`.
  - A user cookie can never access `/api/v1/admin/*`; an admin cookie never grants a user session.
  - `/admin/bootstrap` creates the first admin only from `ADMIN_BOOTSTRAP_SECRET`; afterwards it
    always returns `409 already_bootstrapped`.

---

## 3. CSRF & same-origin enforcement

All state-changing API requests (`POST`, `PATCH`, `PUT`, `DELETE`) must satisfy:

1. **Same-origin**: if an `Origin` header is present it must equal the request's own origin or
   `APP_BASE_URL`; otherwise `403 forbidden`. (Absent `Origin` from non-browser clients is allowed
   only with a valid CSRF token.)
2. **JSON content type**: `Content-Type: application/json` required → `415 unsupported_media_type`
   (this also blocks simple cross-site form posts).
3. **Double-submit CSRF**: the `fh_csrf` cookie value must equal the `x-csrf-token` header →
   otherwise `403 csrf_failed`. The `fh_csrf` cookie is intentionally **not** HttpOnly so the SPA
   can read it; the HttpOnly `fh_session` cookie is what an attacker cannot read, and they cannot
   set the header without reading the cookie (SOP).

The SPA (`apps/web/src/lib/api.ts`) handles this automatically: it bootstraps `fh_csrf` via
`GET /api/v1/me` and sends `x-csrf-token` on every mutation.

---

## 4. Authorization (object-level)

| Resource | Rule |
|---|---|
| `/me`, `/participations`, `/uploads` | must be the authenticated owner |
| Team edits / invitations / member removal | `requireTeamRole(teamId, userId, 'admin')` or `'owner'` for role changes; non-members → `403 forbidden` |
| Invitation accept/reject | must be `invited_user_id`; single-use; not expired/revoked/rejected; no other active membership |
| Ownership transfer | only the current owner; explicit; audited |
| Challenge join (`team`) | team `owner`/`admin` only |
| `/admin/*` | valid `fh_admin` session (separate cookie); every mutation audited |
| Uploaded media | served read-only via `/media/:key`; deletion only by the owner |

Team roles are ordered `owner > admin > member`; the owner cannot be removed, and the last owner
cannot leave without transferring first (`409 owner_must_transfer`).

Every authorization failure is a logged, structured 403; no route trusts a `role`/`teamId` sent by
the client without a DB lookup.

---

## 5. Input validation, injection & XSS

- **SQL**: every query uses parameter binding (`?`) through the D1 adapter; no string
  interpolation of user input into SQL. (Sort/column names are fixed allow-lists.)
- **Validation**: request bodies are parsed with Zod schemas in `packages/shared/schemas.ts`;
  unknown/oversized input → `400 validation_error` with field-level `details`.
- **XSS**: the SPA builds DOM with `document.createElement`/`textContent` (see
  `apps/web/src/lib/dom.ts`), not `innerHTML` with user data. User-supplied strings (display name,
  bio, team name, descriptions) are always inserted as text nodes.
- **Headers** (set on every response in `apps/worker/src/app.ts`):
  `x-content-type-options: nosniff`, `referrer-policy: strict-origin-when-cross-origin`,
  `x-frame-options: DENY`, `permissions-policy: camera=(), microphone=(), geolocation=(), payment=()`,
  `cross-origin-opener-policy: same-origin`, `cross-origin-resource-policy: same-origin`.
  API responses carry `cache-control: no-store`.
- **Input bounds**: pagination `pageSize` capped (≤100), string lengths capped in schemas,
  upload size capped and MIME sniffed by magic bytes (not by the client-declared type).

> **CSP note:** the Worker does not yet emit a Content-Security-Policy for the HTML/SPA responses
> (the SPA loads MapLibre/worker scripts and inline Alpine attributes, so a nonce/hash policy is
> needed). Uploaded media responses **do** carry `content-security-policy: default-src 'none';
> sandbox`. Adding the document CSP is a recommended hardening step — tracked in `BUILD_STATUS.md`.
> `strict-transport-security` is also expected to be added at the edge/zone level rather than in
> the Worker.

---

## 6. Abuse prevention & rate limiting

| Vector | Control |
|---|---|
| Participation farming | 4 h cooldown per account (12 h anonymous), enforced in code **and** by a DB trigger; idempotency key unique constraint; rejected attempts change no score |
| Concurrent double-spend | DB trigger + unique indexes; the loser of a race gets `429 cooldown_active` / `409` |
| OTP brute force | 5 attempts per code → `code_locked`; 60 s resend cooldown; codes expire in 10 min |
| Email/start flooding | per-IP and per-email rate limit buckets (fixed window in `rate_limits`) |
| Invitation spam | ≤ 50 pending invitations per team; invites require owner/admin; inviter must not be self; target must not be in a team |
| Upload abuse | per-user rate limit, MIME/size validation, moderation queue (`pending` → `approved`/`rejected`), soft delete |
| Search scraping | per-IP rate limit on `/search` |
| Anonymous bypass | anonymous participation is **off by default** and, when enabled, requires Turnstile + a server-issued `fh_anon` session with a 12 h cooldown and IP-HMAC rate limit; clearing browser storage does not reset server-side counters |
| Abuse reports | any user can report users/teams/cities/challenges → `abuse_reports` → admin queue; admins can suspend accounts (`users.status`, `suspended_until`) |

**IP handling:** raw IPs are **never stored**. `ipHmac = HMAC-SHA256(SESSION_SECRET, ip)` (keyed,
rotatable) is the only derivative kept (rate-limit buckets, `sessions.ip_hmac`,
`participation_events.anon_session_hmac`). Rotating `SESSION_SECRET` rotates all of these.

**Rate-limit storage:** `rate_limits(bucket_key, window_start, count, expires_at)` — fixed-window
counters, cleaned by `cleanupRateLimits`. On Cloudflare, the platform's own edge protections add a
layer on top.

---

## 7. Secrets & configuration

| Secret | Purpose | Where it goes |
|---|---|---|
| `SESSION_SECRET` | Signs session/admin token hashes and IP HMACs (≥ 32 bytes random) | `wrangler secret put SESSION_SECRET`; local `.env` |
| `ADMIN_BOOTSTRAP_SECRET` | One-time first-admin creation | `wrangler secret put ADMIN_BOOTSTRAP_SECRET`; local `.env` |
| `RESEND_API_KEY` | Real email OTP delivery (`EMAIL_MODE=resend`) | `wrangler secret put RESEND_API_KEY` |
| `TURNSTILE_SECRET_KEY` | Server-side Turnstile verification | `wrangler secret put TURNSTILE_SECRET_KEY` |
| `TURNSTILE_SITE_KEY` | Public site key (not secret) | `wrangler.toml` `[vars]` or `.env` |
| `APP_BASE_URL` | Allowed same-origin for links/Origin check | `wrangler.toml` `[vars]` |

Rules:

- **Never commit** `.env`, `.dev.vars`, or any secret. `wrangler.toml` contains **no secrets** —
  only bindings and non-secret vars; placeholder ids (`00000000-…`) must be replaced per account.
- `.env.example` is the template (with clearly fake placeholder values).
- Generate a strong secret:
  `node -e "console.log(require('crypto').randomBytes(32).toString('hex'))"`.
- Rotate `SESSION_SECRET` to invalidate all sessions (and IP HMAC buckets).
- In production set `APP_ENV=production` so cookies get `Secure` and `EMAIL_MODE=resend`.

---

## 8. Logging & privacy

- Every request logs one structured JSON line: `{ t, rid, method, path, status, ms, cfCountry? }`
  — **no cookies, no tokens, no emails, no request bodies**. Error logs record a message + path +
  request id, never secrets.
- `x-request-id` is returned to the client and stored on events/audit logs for correlation.
- `analytics_counters` stores only aggregate `(metric, reason, day, count)` — no per-user rows.
- Public profiles never expose `email`; `is_public = false` hides badges to strangers.
- Deleting an account is a status change (`deleted`) + session revocation; ledger events remain
  for integrity (they are not linked to the email in public views).

---

## 9. Data minimization & retention

| Data | Retention |
|---|---|
| OTPs | 10 min TTL; consumed on use; prune expired |
| Sessions | 30 d (user) / 12 h (admin); revoked rows retained for audit then prunable |
| Rate-limit rows | expire (`expires_at`); cleaned by cron |
| Invitations | 7 d expiry; rows retained for audit |
| Participation events | immutable, permanent (scores depend on them) |
| Audit logs | permanent, append-only |
| Uploads | soft-deleted; bytes removed from R2/table |

---

## 10. What is tested vs. what needs review

**Tested automatically** (`tests/unit`, `tests/integration`):

- OTP: wrong code rejected, single-use, 10-minute expiry, lockout after 5 attempts, 60 s resend
  rate limit.
- Sessions: create/lookup/expire/revoke; `revokeAllUserSessions`; admin sessions isolated from user
  sessions (separate cookie/table).
- Admin bootstrap one-time + secret checked; `rateLimit` window behaviour; `ipHmac` never returns
  the raw IP and is stable per secret.
- Team authorization boundaries: members/outsiders cannot edit/invite/transfer (`403`); role
  changes; ownership transfer; owner cannot be removed / cannot leave with members; one active team
  per user (partial unique index); invitation reject/revoke/expiry/wrong-user/already-in-team.
- Participation: cooldown boundary, idempotency, no score change on rejection, window-scoped
  challenge scoring excludes lifetime points and post-end events, finalization idempotent.
- City merge preserves event history and totals; cross-country merge refused.
- Audit log captures actor/action/target/reason/meta.
- E2E (`tests/e2e/run.mjs`): full browser flow, zero console errors, security headers present.

**Needs a professional security review / additional work** (do not assume covered):

1. **Content-Security-Policy** — not yet emitted (see §5).
2. **Turnstile end-to-end** — the verification path exists and is unit-reasoned, but it has only
   been exercised against a real Cloudflare siteverify call when a real key is configured; no live
   captcha test is in CI.
3. **Email delivery** — `EMAIL_MODE=resend` is implemented but untested against a live Resend
   account; bounces/spam are not handled.
4. **File upload scanning** — MIME/size/magic-byte checks and moderation exist, but there is no
   antivirus/image-bomb sanitisation; images are served with `nosniff` and a hardened
   `cross-origin-resource-policy`.
5. **Distributed rate limiting** — local counters are per-D1; under Cloudflare, rely on D1
   consistency + platform WAF. No separate Durable Object limiter is implemented.
6. **Dependency audit** — `npm audit` is not part of CI; run it before deploys and enable Dependabot.
7. **Penetration test / threat modeling workshop** — not done. Treat this app as pre-audit.
8. **Real email enumeration** — `/auth/start` returns the same response shape for existing and new
   emails (good), but timing differences have not been measured.
9. **Secret rotation runbook** — documented above conceptually; an automated rotation procedure is
   not implemented.

---

## 11. Responsible disclosure

If you find a vulnerability, please **do not open a public issue**. Contact the maintainers
privately:

> **Security contact placeholder:** `security@flaghigh.example` *(replace with a real monitored
> address before production)* — include steps to reproduce, affected endpoint, and impact. We aim
> to acknowledge within 72 hours.

---

## 12. Pre-production checklist

- [ ] Generate fresh `SESSION_SECRET` and `ADMIN_BOOTSTRAP_SECRET` (≥ 32 bytes), set via
      `wrangler secret put`.
- [ ] `APP_ENV=production`, `APP_BASE_URL=https://<your-domain>`, `EMAIL_MODE=resend` +
      `RESEND_API_KEY`, real `TURNSTILE_SECRET_KEY`/`TURNSTILE_SITE_KEY`.
- [ ] Replace placeholder D1/KV/R2 ids in `wrangler.toml`; apply migrations to the real D1.
- [ ] Bootstrap the first admin, then confirm `/admin/bootstrap` returns `409`.
- [ ] Decide on `anonymous_participation` (leave off unless Turnstile is configured).
- [ ] Add a CSP; run `npm audit`; confirm HTTPS-only and HSTS at the edge.
- [ ] Review privacy/retention text and the immutability of the ledger.
- [ ] Schedule an external security review before handling real user data at scale.
