# FlagHigh 🚩

**FlagHigh** is a global flag-raising competition. People, cities, countries and teams race to
raise flags on a 3D world map: every valid contribution is one flag on your city, your country,
your team and your account. A new contribution is accepted **once every 4 hours**, so the game
is a slow, steady race rather than a click fest.

- **City score** = number of valid accepted participation events attributed to that city.
- **Country score** = sum of its cities' scores.
- **Team score** = valid events by members *while* they were members (old points never move).
- **User score** = number of valid events attributed to that registered user.
- **Challenges** (city-vs-city, country-vs-country, team-vs-team, user-vs-user) count only
  valid events accepted inside their exact UTC window.
- Fully localized into **12 languages** (`fa`, `en`, `ar`, `es`, `fr`, `de`, `pt`, `tr`, `hi`,
  `zh`, `ja`, `ru`), with Persian (`fa`, RTL) as the default.

The app lives in the `flaghigh/` folder of this repository.

| | |
|---|---|
| Runtime | Cloudflare Workers (Hono) + D1 SQLite + optional KV cache + optional R2 uploads + Workers Static Assets |
| Frontend | TypeScript + Vite + MapLibre GL JS (globe projection) + Tailwind CSS v4 + Alpine.js store |
| Local dev | Node 22 (`node:sqlite`) — no Cloudflare account needed |
| Tests | `node --test` (unit + integration), headless-Chromium E2E via Playwright |

---

## Table of contents

1. [Prerequisites](#1-prerequisites)
2. [Quick start](#2-quick-start)
3. [Commands](#3-commands)
4. [Local demo data](#4-local-demo-data)
5. [Project layout](#5-project-layout)
6. [How it works](#6-how-it-works)
7. [Documentation](#7-documentation)
8. [Troubleshooting](#8-troubleshooting)

---

## 1. Prerequisites

| Tool | Version | Notes |
|---|---|---|
| **Node.js** | **22.22+** (or 22.x ≥ 22.5) | Needed for `node:sqlite` and TypeScript type stripping. `node -v` |
| npm | ships with Node | Used to install dependencies |
| Git | any recent | To clone the repository |
| (optional) Chromium | bundled via `@sparticuz/chromium` | Only for `npm run test:e2e`; first run downloads binaries (~150 MB) |
| (optional) ffmpeg | any recent | Only for the promo-video pipeline (`docs/VIDEO_CAMPAIGN.md`) |

Check your Node version:

```bash
node -v            # macOS / Linux / PowerShell
```

> **Windows PowerShell users:** the npm scripts work as-is; for one-off environment variables use
> `$env:PORT = "5173"` instead of `PORT=5173 command`.

---

## 2. Quick start

```bash
# macOS / Linux
cd flaghigh
npm install
npm run dev
```

```powershell
# Windows PowerShell
cd flaghigh
npm install
npm run dev
```

Then open:

- **App (Vite dev server):** http://localhost:5173
- **API (local Worker):** http://localhost:8787/api/v1/health
- **Readiness:** http://localhost:8787/api/v1/ready

The dev script (`scripts/dev.mjs`) does three things automatically:

1. Creates `.data/dev.sqlite` (if missing) and applies `migrations/*.sql` **idempotently**.
2. Starts a Node-based implementation of the Worker (`apps/worker/src/app.ts`) on
   `127.0.0.1:8787`, backed by `node:sqlite` through the D1 adapter.
3. Starts Vite on `0.0.0.0:5173`, proxying `/api/*` and `/media/*` to the API.

### Optional: a seeded demo world

```bash
npm run seed -- --reset      # or: node scripts/seed-demo.mjs --reset
```

This loads 6 demo users, 186 participation events, 2 teams, 2 demo challenges and an admin
account into `.data/dev.sqlite`. See [§4](#4-local-demo-data).

---

## 3. Commands

Run all commands from the `flaghigh/` folder.

| Command | What it does |
|---|---|
| `npm run dev` | Start the API (8787) + Vite (5173). Add `-- --reset` to wipe the local DB first, `-- --api-only` / `-- --web-only` to start only one half. |
| `npm run build` | Bundle the SPA into `apps/web/dist` and the Worker into `dist/worker/index.js`. |
| `npm run typecheck` | `tsc --noEmit` over worker, packages and web. |
| `npm run lint` | Repository lint rules (`scripts/lint.mjs`). |
| `npm test` | Unit tests + integration tests (sqlite-backed). `node --test`. |
| `npm run test:unit` | `tests/unit/*.test.mjs` — scoring domain. |
| `npm run test:integration` | `tests/integration/*.test.mjs` — migrations, auth, teams, challenges, merge, reconcile. |
| `npm run test:e2e` | Headless-Chromium end-to-end run against the dev server (`tests/e2e/run.mjs`). Writes `tests/e2e/screenshots/*.png`. |
| `npm run check` | `typecheck && lint && test && build` — the gate used before shipping. |
| `npm run migrate` | Apply `migrations/*.sql` to the SQLite file in `FLAGHIGH_DB` (default `.data/dev.sqlite`). |
| `npm run reconcile` | Compare derived aggregate tables against the immutable event ledger. `-- --apply` repairs them. |
| `npm run import:geo` | Regenerate `migrations/0002_geo_data.sql`, `apps/web/public/geo/*` and `geo-report.json` from the npm geography packages. |
| `npm run seed` | Load the demo dataset (`scripts/seed-demo.mjs`). |
| `npm run test:e2e -- --base http://localhost:5173` | Point E2E at a different base URL. `-- --no-screenshots` skips PNG output. |

> `npm run reconcile` takes flags: `node scripts/reconcile.mjs --db .data/dev.sqlite [--apply]`.

### Running the E2E suite

Start the dev server first (in another terminal), then:

```bash
npm run test:e2e
```

The runner launches the bundled Chromium (from `.tools/` via `@sparticuz/chromium`), executes
36 checks across home, map, leaderboards, city/country pages, challenges, profile, team, auth,
admin panel and mobile viewports, and fails on any console error.

---

## 4. Local demo data

`scripts/seed-demo.mjs --reset` creates a deterministic demo world in `.data/dev.sqlite`:

| Entity | Count / detail |
|---|---|
| Demo users | 6 (`demo_tehran`, `demo_paris`, `demo_cairo`, `demo_london`, `demo_tokyo`, `demo_saopaulo`) |
| Demo teams | 2 (`demo-persian-stars`, `demo-world-runners`) |
| Demo challenges | 2 (`demo-city-sprint` active, plus a second sample) |
| Participation events | 186 spread across the 6 demo users/cities and a 30-day window |
| Badges | 6 (`first_flag`, `city_supporter`, `early_pioneer`, `team_player`, `global_explorer`, `competition_champion`) |
| Demo admin | `admin_<ts>@example.com` / username `admin_<id>` — see the seed output for the exact values |

When the DB contains a demo seed marker, the API `/config` returns `demoSeed: true` and the web
app shows an amber **"Demo data"** banner so nobody mistakes seeded numbers for real activity.

### Signing in locally

Email login uses a 6-digit one-time code. With `EMAIL_MODE=dev` (the default) **no email is
sent** — the code is returned as `devCode` in the `POST /api/v1/auth/start` response and shown
in the UI at the `[data-dev-code]` element.

```bash
curl -s -X POST http://localhost:8787/api/v1/auth/start \
  -H 'content-type: application/json' \
  -d '{"email":"me@example.com"}'
```

### Local admin

```bash
# 1. bootstrap once (only works while no admin exists)
curl -s -X POST http://localhost:8787/api/v1/admin/bootstrap \
  -H 'content-type: application/json' \
  -d '{"secret":"<ADMIN_BOOTSTRAP_SECRET from .env / default dev secret>","email":"admin@example.com"}'

# 2. then log in via /api/v1/admin/login → /api/v1/admin/verify (devCode again)
```

After bootstrap, `/api/v1/admin/bootstrap` returns `409 already_bootstrapped`.

---

## 5. Project layout

```
flaghigh/
├─ apps/
│  ├─ worker/                 Cloudflare Worker (API)
│  │  └─ src/
│  │     ├─ app.ts            Hono app: security headers, logging, error shape, /config
│  │     ├─ db/adapter.ts     D1Database-compatible adapter (Workers D1 ⇄ node:sqlite)
│  │     ├─ middleware/       auth, CSRF, rate limit, admin guard
│  │     ├─ routes/           auth, geography, participation, teams, challenges, uploads, admin
│  │     └─ services/         domain logic: auth, participation, teams, challenges, queries, reconcile, flags
│  └─ web/                    SPA (Vite + TypeScript)
│     ├─ index.html           shell, header, Alpine store, demo banner
│     ├─ public/{flags,fonts,geo}
│     └─ src/
│        ├─ main.ts           boot, router wiring, locale init
│        ├─ i18n/             12 locale files (fa default) + t()/number/date helpers
│        ├─ lib/              api.ts, router.ts, store.ts, dom.ts
│        ├─ map/worldmap.ts   MapLibre globe, city points, labels
│        ├─ pages/            home, leaderboard, city, country, challenges, challenge-detail,
│        │                    profile, team, settings, auth, admin
│        └─ styles.css        Tailwind v4 + component classes
├─ packages/shared/           constants, errors, ids, schemas (zod), scoring helpers
├─ migrations/
│  ├─ 0001_core.sql           schema (29 tables) + indexes + triggers
│  └─ 0002_geo_data.sql       generated: countries, cities, aliases, badges
├─ scripts/                   dev, build, migrate, reconcile, import-geo, seed-demo, lint
├─ tests/
│  ├─ unit/                   scoring.test.mjs
│  ├─ integration/            db-helper, participation.test.mjs, services.test.mjs
│  └─ e2e/                    run.mjs + screenshots/
├─ docs/                      ERD, SCORING, API, DEPLOYMENT, VIDEO_CAMPAIGN
├─ .env.example               environment template
├─ wrangler.toml              Cloudflare deployment config
└─ geo-report.json            provenance + counts of the imported geography
```

---

## 6. How it works

### The ledger is the source of truth

`participation_events` is an **append-only** ledger. Every score is derived from it:

- `city_stats`, `country_stats`, `user_stats`, `team_stats` are materialized aggregates that are
  updated in the same transaction as the event.
- The event row stores *attribution at acceptance time* (`team_id`, `city_id`, `country_id`,
  `accepted_at`). Changing teams or merging cities never moves or rewrites old events.
- `npm run reconcile` compares the aggregates with the ledger; the hourly cron and
  `POST /api/v1/admin/reconcile` repair drift.

### Cooldown and idempotency

- One accepted event per **4 hours** per registered account (12 hours for anonymous), enforced
  server-side by a fast-path check *and* a database trigger, so concurrent requests cannot both
  pass. The API returns `nextEligibleAt`.
- `POST /api/v1/participations` requires an `idempotencyKey`; retries return the existing event
  without creating a second point (unique constraint on `idempotency_key`).

### Localization

- 12 locales in `apps/web/src/i18n/`, `fa` (RTL) by default.
- Locale selection: `?lang=<code>` query → `localStorage['flaghigh.locale']` → browser language →
  `fa`.
- Direction is set on `<html dir="rtl|ltr">`; fonts are self-hosted (Vazirmatn).
- Numbers, dates and countdowns go through locale-aware formatters.

### The world map

- MapLibre GL JS with a **globe** projection, a Natural Earth country layer (TopoJSON), and
  city points with score-scaled circles. Labels appear above zoom 2.1 for scored/capital cities.
- Flags are served as SVG (`/flags/<cca2>.svg`) instead of emoji for consistent rendering.

### Security posture (short version)

Cookie sessions (`HttpOnly`, `SameSite=Lax`, `Secure` in production) holding a random 256-bit
token — only its SHA-256 is stored; CSRF double-submit cookie (`fh_csrf` → `x-csrf-token`);
security headers; parameterized SQL everywhere; keyed-HMAC IPs (never raw IPs); rate limits on
auth, OTP resend, invitations, uploads, search and participation. See `SECURITY.md`.

---

## 7. Documentation

| Document | Contents |
|---|---|
| [`BUILD_STATUS.md`](BUILD_STATUS.md) | What is done, how it was verified, current blockers and known issues |
| [`SECURITY.md`](SECURITY.md) | Threat model, secrets, abuse controls, responsible disclosure |
| [`DATA_SOURCES.md`](DATA_SOURCES.md) | Geography datasets, licenses, attribution, coverage limits |
| [`docs/ERD.md`](docs/ERD.md) | Entity-relationship diagram of all 29 tables |
| [`docs/SCORING.md`](docs/SCORING.md) | Exact scoring, cooldown, team attribution and challenge rules |
| [`docs/API.md`](docs/API.md) | Endpoint reference, response and error shapes |
| [`docs/DEPLOYMENT.md`](docs/DEPLOYMENT.md) | Cloudflare setup, env vars, migrations, verification, rollback |
| [`docs/VIDEO_CAMPAIGN.md`](docs/VIDEO_CAMPAIGN.md) | Promo-video provider choices, secrets, commands, outputs |

---

## 8. Troubleshooting

| Symptom | Fix |
|---|---|
| `node:sqlite` / `SQLite is an experimental feature` | Expected warning on Node 22. If it fails outright, upgrade to Node ≥ 22.5 (22.22 recommended). |
| `npm run dev` says port in use | Set `PORT` / `API_PORT` (macOS/Linux `PORT=5174 npm run dev`; PowerShell `$env:PORT="5174"; npm run dev`). |
| API changes don't take effect | The dev server caches imported worker TS modules — restart `npm run dev` after editing `apps/worker/src` or `packages/`. |
| E2E can't launch Chromium | Run `npm install` (installs `@sparticuz/chromium`) and ensure the extracted libs exist under `.tools/chromium-libs`; see `tests/e2e/run.mjs` for `LD_LIBRARY_PATH`. |
| Login code never arrives (real email) | `EMAIL_MODE=dev` is the default and returns `devCode` in the response; to send real mail set `EMAIL_MODE=resend` + `RESEND_API_KEY`. |
| Reset everything | `npm run dev -- --reset` or delete `.data/dev.sqlite` and re-run `npm run migrate`. |
| Leaderboard numbers look wrong | `node scripts/reconcile.mjs --db .data/dev.sqlite` (add `--apply` to repair). |
| Persian text shows boxes | Self-hosted Vazirmatn is under `apps/web/public/fonts/`; check it was copied (see `DATA_SOURCES.md`). |

---

## License / provenance

Code © FlagHigh contributors. Geography data comes from ODbL / CC BY / MIT / public-domain
sources — attribution and license text are in [`DATA_SOURCES.md`](DATA_SOURCES.md).
