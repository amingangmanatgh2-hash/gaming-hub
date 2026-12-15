# FlagHigh — Cloudflare deployment guide

This guide takes FlagHigh from a local checkout to a running Cloudflare deployment
(Workers + D1 + optional KV cache + optional R2 uploads + Workers Static Assets), with
verification and rollback steps. Exact commands are given for **macOS/Linux (bash/zsh)** and
**Windows PowerShell**.

> **Not yet deployed from this workspace.** No Cloudflare credentials are present in the build
> environment, so the steps below are the documented path, not a record of a completed deploy.
> See `BUILD_STATUS.md` → *Blockers*.

---

## 0. Prerequisites

| Tool | Notes |
|---|---|
| Node.js 22.22+ | same as local dev |
| A Cloudflare account | Free tier is sufficient for Workers + D1 + KV + R2 (R2 needs a card on file) |
| `wrangler` | `npm install -g wrangler` (or use `npx wrangler`) |
| `wrangler login` | or `CLOUDFLARE_API_TOKEN` + `CLOUDFLARE_ACCOUNT_ID` for CI |

```bash
wrangler --version
wrangler whoami
```

```powershell
wrangler --version
wrangler whoami
```

---

## 1. Build the artifacts

The Worker entrypoint is `dist/worker/index.js` and the SPA is `apps/web/dist` (served through the
`ASSETS` binding). Build both:

```bash
cd flaghigh
npm install
npm run check        # typecheck + lint + tests + build
# or just:
npm run build
```

This produces:

```
apps/web/dist/            # SPA static assets (binding ASSETS)
dist/worker/index.js      # Worker bundle (main in wrangler.toml)
```

---

## 2. Create Cloudflare resources

Replace the placeholder ids in `wrangler.toml` with the real ones printed below.

### 2.1 D1 database (required)

```bash
wrangler d1 create flaghigh-db
# → copy "database_id" into [[d1_databases]] database_id
```

For staging: `wrangler d1 create flaghigh-staging-db` and put its id in `[[env.staging.d1_databases]]`.

```powershell
wrangler d1 create flaghigh-db
```

### 2.2 KV namespace (optional read cache)

```bash
wrangler kv namespace create CACHE
# → copy "id" into [[kv_namespaces]] id
```

If you skip KV, the code still works (cache calls are wrapped and fail open to the DB). Keep the
binding id placeholder only if you will add it later — a wrong id makes `wrangler deploy` fail, so
**either fill a real id or remove the block**.

### 2.3 R2 bucket (optional uploads storage)

```bash
wrangler r2 bucket create flaghigh-uploads
```

If R2 is not created, uploads fall back to `upload_blobs` in D1 (works, but D1 rows get large).
Remove the `[[r2_buckets]]` block if you don't want R2.

### 2.4 Fill in `wrangler.toml`

```toml
name = "flaghigh"
main = "dist/worker/index.js"
compatibility_date = "2026-01-01"
compatibility_flags = ["nodejs_compat"]

[assets]
directory = "apps/web/dist"
binding = "ASSETS"
not_found_handling = "none"
run_worker_first = ["/api/*", "/media/*"]

[vars]
APP_ENV = "production"
APP_BASE_URL = "https://<your-domain>"
EMAIL_MODE = "resend"          # or "dev" for a staging smoke test
EMAIL_FROM = "FlagHigh <no-reply@<your-domain>>"
# TURNSTILE_SITE_KEY = "0x4AAA..."   # public key (safe in vars)

[[d1_databases]]
binding = "DB"
database_name = "flaghigh-db"
database_id = "<real-d1-id>"
migrations_dir = "migrations"

[[kv_namespaces]]
binding = "CACHE"
id = "<real-kv-id>"

[[r2_buckets]]
binding = "UPLOADS"
bucket_name = "flaghigh-uploads"

[triggers]
crons = ["0 * * * *"]          # hourly sweep / finalize / reconcile
```

> `APP_BASE_URL` must be the exact public origin (no trailing slash) — it is used for links and
> the same-origin check.

---

## 3. Secrets

Never put secrets in `wrangler.toml`. Use `wrangler secret put` (reads the value from stdin) and
set one per environment with `--env`.

```bash
node -e "console.log(require('crypto').randomBytes(32).toString('hex'))"   # generate SESSION_SECRET

wrangler secret put SESSION_SECRET              # paste the generated value
wrangler secret put ADMIN_BOOTSTRAP_SECRET      # a separate long random value
wrangler secret put RESEND_API_KEY              # real email delivery (EMAIL_MODE=resend)
wrangler secret put TURNSTILE_SECRET_KEY        # optional bot protection

# staging:
wrangler secret put SESSION_SECRET --env staging
wrangler secret put ADMIN_BOOTSTRAP_SECRET --env staging
```

```powershell
# PowerShell: same commands; generate a secret with:
node -e "console.log(require('crypto').randomBytes(32).toString('hex'))"
wrangler secret put SESSION_SECRET
```

| Secret | Required | Notes |
|---|---|---|
| `SESSION_SECRET` | **yes** | ≥ 32 bytes. Rotating it invalidates all sessions + IP HMAC buckets. |
| `ADMIN_BOOTSTRAP_SECRET` | **yes** | one-time first-admin creation; can be rotated after bootstrap. |
| `RESEND_API_KEY` | production | needed when `EMAIL_MODE=resend`; without it logins won't send mail. |
| `TURNSTILE_SECRET_KEY` | optional | enables server-side captcha; pair with public `TURNSTILE_SITE_KEY` var. |

---

## 4. Apply migrations to D1

`migrations/0001_core.sql` (schema) then `migrations/0002_geo_data.sql` (250 countries, 3 021
cities, aliases, badges). Wrangler applies them in filename order and records them in
`d1_migrations`.

```bash
# Remote D1
wrangler d1 migrations apply flaghigh-db --remote

# Local D1 (for `wrangler dev` / preview)
wrangler d1 migrations apply flaghigh-db --local

# Staging
wrangler d1 migrations apply flaghigh-staging-db --remote --env staging
```

```powershell
wrangler d1 migrations apply flaghigh-db --remote
```

Verify data landed:

```bash
wrangler d1 execute flaghigh-db --remote --command "SELECT (SELECT COUNT(*) FROM countries) AS countries, (SELECT COUNT(*) FROM cities) AS cities, (SELECT COUNT(*) FROM badges) AS badges;"
```

Expected: `countries = 250`, `cities = 3021`, `badges = 6`.

> **Do NOT load the demo seed into production.** `scripts/seed-demo.mjs` is for local
> development only; it inserts demo users/teams/challenges and sets a `demo_seed` marker that
> shows a "Demo data" banner. Production starts empty (real users register via OTP).

---

## 5. Deploy

```bash
npm run build
wrangler deploy
```

Staging:

```bash
wrangler deploy --env staging
```

First deploy output shows the URL (`https://flaghigh.<subdomain>.workers.dev` or your custom
domain). If you set a custom domain, set `APP_BASE_URL` to it in `[vars]` and redeploy.

### Custom domain (optional)

In the Cloudflare dashboard → Workers → `flaghigh` → Settings → Domains & Routes → Add custom
domain, or add a `routes` entry in `wrangler.toml`:

```toml
routes = [{ pattern = "flaghigh.example.com", custom_domain = true }]
```

---

## 6. First-run: bootstrap the admin

```bash
# 1. confirm no admin exists yet
curl -s https://<your-domain>/api/v1/admin/status
# → {"bootstrapped":false,"admin":null}

# 2. create the first admin using the ADMIN_BOOTSTRAP_SECRET
curl -s -X POST https://<your-domain>/api/v1/admin/bootstrap \
  -H 'content-type: application/json' \
  -d '{"secret":"<ADMIN_BOOTSTRAP_SECRET>","email":"you@example.com"}'

# 3. admin login (triggers OTP email; then verify)
curl -s -X POST https://<your-domain>/api/v1/admin/login -H 'content-type: application/json' -d '{"email":"you@example.com"}'
curl -s -c admin.jar -X POST https://<your-domain>/api/v1/admin/verify -H 'content-type: application/json' -d '{"email":"you@example.com","code":"<emailed code>"}'
```

After bootstrap, `/admin/bootstrap` returns `409 already_bootstrapped` — keep the secret safe
anyway. Admin UI is at `/admin` (sign in with the admin email → OTP).

```powershell
# PowerShell equivalents
Invoke-RestMethod -Method Post -Uri "https://<your-domain>/api/v1/admin/bootstrap" `
  -ContentType "application/json" -Body '{"secret":"<ADMIN_BOOTSTRAP_SECRET>","email":"you@example.com"}'
```

---

## 7. Verification checklist (post-deploy)

```bash
curl -s https://<your-domain>/api/v1/health          # {"status":"ok",...}
curl -s https://<your-domain>/api/v1/ready           # {"status":"ready","countries":250,...}
curl -s https://<your-domain>/api/v1/config          # appEnv=production, demoSeed=false, locales[12]
curl -s 'https://<your-domain>/api/v1/countries?locale=en&pageSize=3'
curl -s 'https://<your-domain>/api/v1/leaderboards/countries?locale=en'
curl -s 'https://<your-domain>/api/v1/challenges?phase=active'
```

Browser checks:

- [ ] Open `https://<your-domain>/` — globe renders, Persian (RTL) default, no console errors.
- [ ] `?lang=en` switches to English, `dir` flips to `ltr`; all 12 locales selectable.
- [ ] Sign in with a real email → OTP arrives (requires `EMAIL_MODE=resend` + `RESEND_API_KEY`).
- [ ] Participate in a city → score +1, countdown starts at ~04:00:00; second attempt blocked.
- [ ] Reload → session persists; `/api/v1/me` returns the user.
- [ ] Create a team, invite, accept → `/team/<slug>` shows members.
- [ ] Open `/admin`, sign in as the bootstrapped admin, view overview + audit.
- [ ] Check `/api/v1/health` headers include `x-content-type-options: nosniff` etc.
- [ ] Run `wrangler tail` and confirm structured logs appear with request ids.

Automated smoke against the live URL:

```bash
node tests/e2e/run.mjs --base https://<your-domain> --no-screenshots
```

> The E2E suite needs a seeded environment for some assertions (challenges, demo users). Against a
> fresh production DB, run it only on staging seeded with `scripts/seed-demo.mjs`, or treat
> failures about "demo challenge" as expected on an empty production DB.

---

## 8. Cron / scheduled job

`wrangler.toml` declares `crons = ["0 * * * *"]`. The Worker's `scheduled()` handler runs:

1. `sweepChallenges(now)` — activates upcoming challenges and **finalizes** ended ones
   (idempotent snapshots + badge awards).
2. `cleanupRateLimits(now)` — prunes expired rate-limit rows.
3. `reconcile(db, { repair: true })` — rebuilds aggregates from the ledger if any drift exists.

You can also trigger these manually as admin: `POST /api/v1/admin/challenges/sweep` and
`POST /api/v1/admin/reconcile {"repair": true}`.

> **Important:** `sweepChallenges` finalizes challenges whose `ends_at <= now`, and finalization
> awards badges. Make sure the cron is enabled before launching timed challenges.

---

## 9. Environment variables reference

| Variable | Where | Required | Example / notes |
|---|---|---|---|
| `APP_ENV` | var | yes | `production` / `staging` / `development` |
| `APP_BASE_URL` | var | recommended | `https://flaghigh.example.com` |
| `EMAIL_MODE` | var | yes | `resend` (production) or `dev` (returns `devCode`, never use in prod) |
| `EMAIL_FROM` | var | with resend | `FlagHigh <no-reply@example.com>` |
| `TURNSTILE_SITE_KEY` | var | optional | public site key |
| `TRUST_PROXY_IP` | var | optional | `""` on Cloudflare (uses `cf-connecting-ip`) |
| `SESSION_SECRET` | **secret** | yes | 32-byte random hex |
| `ADMIN_BOOTSTRAP_SECRET` | **secret** | yes | random |
| `RESEND_API_KEY` | **secret** | prod | Resend API key |
| `TURNSTILE_SECRET_KEY` | **secret** | optional | Turnstile secret |
| `DB` | binding | yes | D1 database |
| `CACHE` | binding | optional | KV namespace |
| `UPLOADS` | binding | optional | R2 bucket |
| `ASSETS` | binding | yes | built SPA in `apps/web/dist` |

Bindings (`DB`, `CACHE`, `UPLOADS`, `ASSETS`) are configured in `wrangler.toml`, not as env vars.

---

## 10. Rollback

### 10.1 Worker code rollback

```bash
wrangler deployments list
wrangler rollback              # rolls back to the previous deployment
# or pick a specific version:
wrangler rollback <deployment-id>
```

The static SPA is deployed together with the Worker version, so rolling back the Worker also
rolls back `apps/web/dist`.

### 10.2 Database rollback

The schema has **no destructive migrations**, and `participation_events` is append-only (triggers
block UPDATE/DELETE). If a bad migration ever needs reverting:

1. Take a D1 export **before** applying new migrations:
   `wrangler d1 export flaghigh-db --remote --output=backup-$(date +%F).sql` (macOS/Linux) or
   `... --output=backup.sql` (PowerShell).
2. To restore: create/replace a D1 database and import:
   `wrangler d1 execute flaghigh-db --remote --file=backup.sql` (on an empty DB), or
   `wrangler d1 import` where available.
3. Aggregates are always rebuildable: `POST /api/v1/admin/reconcile {"repair": true}` or
   `wrangler d1 execute flaghigh-db --remote --command "..."` is not needed — use the reconcile
   script/endpoint.

### 10.3 Bad data rollback

- Wrong city data: `PATCH /api/v1/admin/cities/:slug` to disable/rename, or
  `POST /api/v1/admin/cities/merge` to fold a duplicate — both audited and history-preserving.
- Wrong challenge: `PATCH /api/v1/admin/challenges/:id {"action":"cancel","reason":"..."}` before
  it finalizes; a finalized challenge's snapshot is immutable by design (do not edit events).
- Any suspicion of compromise: rotate `SESSION_SECRET` (invalidates all sessions), rotate
  `ADMIN_BOOTSTRAP_SECRET`, `wrangler rollback`, review `GET /api/v1/admin/audit`.

---

## 11. Troubleshooting

| Symptom | Cause / fix |
|---|---|
| `wrangler deploy` errors on `database_id`/`id` | Placeholder ids in `wrangler.toml` — replace with the real ids from §2, or remove optional blocks. |
| `/api/v1/ready` returns 503 `not_ready` | Migrations not applied to D1 (no countries) — run §4 against `--remote`. |
| Login says "sent" but no email arrives | `EMAIL_MODE` is still `dev` or `RESEND_API_KEY` missing; check `wrangler tail`. |
| Cookies not set over HTTPS | Ensure `APP_ENV=production`; the cookie helper sets `Secure` automatically on HTTPS. |
| CORS / "Cross-origin request rejected" | `APP_BASE_URL` doesn't match the public origin (no trailing slash). |
| 500 after deploy | `wrangler tail` — likely a missing secret binding or a migration not applied. |
| Uploads fail | R2 bucket not created/bound — either create it (§2.3) or remove the `[[r2_buckets]]` block to use D1 fallback. |
| `dist/worker/index.js` missing | Run `npm run build` before `wrangler deploy`. |

---

## 12. Security reminders for production

See `SECURITY.md` §12 for the full pre-production checklist. The essentials:

- [ ] Fresh `SESSION_SECRET` / `ADMIN_BOOTSTRAP_SECRET` set as secrets (never in `wrangler.toml`).
- [ ] `APP_ENV=production`, `EMAIL_MODE=resend`, real `APP_BASE_URL`.
- [ ] Placeholder ids replaced; real D1/KV/R2 resources created.
- [ ] Bootstrap admin once; confirm `/admin/bootstrap` → 409.
- [ ] Leave `anonymous_participation` off unless Turnstile is configured.
- [ ] Enable HTTPS/HSTS at the edge; run `npm audit`; schedule a security review.
