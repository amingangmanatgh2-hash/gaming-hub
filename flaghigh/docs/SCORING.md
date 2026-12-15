# Scoring, cooldown, team attribution and challenge rules

All authoritative scoring lives **server-side** in two domain modules and is unit-tested:

- `packages/shared/scoring.ts` — pure functions: cooldown evaluation, tie-breaking, window bounds, ranking.
- `apps/worker/src/services/participation.ts` — accepts a participation atomically and updates aggregates.
- `apps/worker/src/services/challenges.ts` — challenge standings, windowed scoring, finalization.

The browser **never** computes or submits a score. It sends a city slug + an idempotency key;
the Worker validates everything else.

> Constants (`packages/shared/constants.ts`):
> `COOLDOWN_MS = 4h`, `ANON_COOLDOWN_MS = 12h`, `SESSION_TTL_MS = 30d`,
> `ADMIN_SESSION_TTL_MS = 12h`, `OTP_TTL_MS = 10min`, `OTP_MAX_ATTEMPTS = 5`,
> `INVITATION_TTL_MS = 7d`, `OTP_RESEND_COOLDOWN_MS = 60s`.

---

## 1. What is a "valid participation event"?

A participation event is valid when **all** of these hold at acceptance time:

1. **Actor.** A registered user whose account `status = 'active'` and whose email is verified
   (OTP login), **or** an anonymous session if the `anonymous_participation` feature flag is on
   and a Turnstile token verified.
2. **City.** The submitted `citySlug` resolves to a city in `cities` with `enabled = 1`,
   `merged_into_id IS NULL`, in an enabled country. A city id/slug sent by the client is only a
   *request*; the server re-resolves it and may redirect (`merged_into_id` → canonical slug).
3. **Cooldown.** The actor has no accepted event within the cooldown window (see §2).
4. **Idempotency.** The request carries an `idempotencyKey` (8–128 chars). If a previous request
   with that key already succeeded, the **existing** event is returned and **no new point** is
   credited.
5. **Abuse checks.** Not rate-limited, not suspended, and — for anonymous actors — verified
   anti-bot token.

On success the server, inside one atomic operation:

```
INSERT INTO participation_events (
  actor_kind, user_id, anon_session_hmac, city_id, country_id, team_id,
  accepted_at, utc_day, utc_hour, idempotency_key, source, request_id, attempt_id
) VALUES ( ... );
-- then, in the same batch:
UPDATE city_stats    SET score = score + 1, last_event_at = ? WHERE city_id    = ?;
UPDATE country_stats SET score = score + 1, last_event_at = ? WHERE country_id = ?;
UPDATE user_stats    SET score = score + 1, last_event_at = ? WHERE user_id    = ?;   -- registered only
UPDATE team_stats    SET score = score + 1, last_event_at = ? WHERE team_id    = ?;   -- if the actor has an active team
INSERT OR IGNORE INTO analytics_counters (metric, reason, metric_day, count) VALUES ('participation_accepted', '', ?, 1);
```

A rejected attempt **never mutates** any aggregate; it only increments the aggregate counter
`participation_rejected` with a `reason` bucket (`cooldown_active`, `rate_limited`,
`invalid_city`, `validation_error`, …).

### Response shape

```jsonc
// POST /api/v1/participations  → 201 (also when an idempotent replay returns the same event)
{
  "accepted": true,
  "eventId": 1234,
  "city": { "slug": "tehran", "name": "Tehran", "flag": "🇮🇷" },
  "country": { "slug": "iran", "name": "Iran" },
  "team": { "slug": "demo-persian-stars", "name": "Persian Stars" },   // or null
  "score": { "city": 57, "country": 57, "user": 12, "team": 40 },
  "nextEligibleAt": "2026-12-14T17:25:19.000Z"
}
```

Errors:

| Status | `error.code` | Meaning |
|---|---|---|
| 400 | `validation_error` | Missing/invalid body (Zod), bad `idempotencyKey`, unknown city shape |
| 401 | `unauthorized` | Not signed in and anonymous participation is off |
| 403 | `forbidden` | Account suspended, or city disabled |
| 404 | `not_found` | City slug does not exist |
| 409 | `idempotency_conflict` | Key already used by a different user |
| 429 | `cooldown_active` | Inside cooldown — `details.nextEligibleAt`, `details.remainingSeconds` |
| 429 | `rate_limited` | Too many participation requests (`details.retryAfterMs`) |

---

## 2. Cooldown

- **Registered users:** 4 hours (`COOLDOWN_MS = 14 400 000 ms`).
- **Anonymous actors:** 12 hours (`ANON_COOLDOWN_MS = 43 200 000 ms`).
- The window is computed from `MAX(accepted_at)` of the actor's accepted events and compared with
  the server's UTC `nowMs = Date.now()`. It applies **across devices and browsers** because it is
  keyed on the account (`user_id`), not on a cookie or storage.
- A valid event is accepted when `nowMs >= lastAcceptedAt + cooldownMs`. Exactly at the boundary
  is eligible (`eligible = nowMs - lastAcceptedAt >= cooldownMs`).
- **Concurrency:** enforced twice —
  1. a fast-path check in `acceptParticipation`, and
  2. a `BEFORE INSERT` trigger on `participation_events` that raises if a prior accepted event
     for the same user exists within the cooldown window.
  Even two parallel requests therefore yield exactly one accepted event; the loser gets 429.
- The response always carries `nextEligibleAt` (ISO-8601 UTC) and the UI renders a live countdown
  (`[data-cooldown]`) using the **user's local clock**.

Pure helper:

```ts
evaluateCooldown(nowMs, lastAcceptedAt /* number|null */, cooldownMs)
  → { eligible: boolean, nextEligibleAt: number|null, remainingSeconds: number }
```

---

## 3. Score definitions

| Score | Definition | Source |
|---|---|---|
| **City score** | `COUNT(*)` of valid accepted events with that `city_id` | `city_stats.score` / ledger |
| **Country score** | `COUNT(*)` of valid accepted events with that `country_id` (== sum of its cities' scores, because each event stores exactly one canonical country) | `country_stats.score` |
| **User score** | `COUNT(*)` of valid accepted events with `actor_kind='user'` and that `user_id` | `user_stats.score` |
| **Team score** | `COUNT(*)` of valid accepted events whose `team_id` = that team at acceptance time | `team_stats.score` |
| **Challenge score** | `COUNT(*)` of valid accepted events attributable to the participant **with `accepted_at ∈ [startsAt, endsAt)`** | computed from the ledger / `challenge_results` snapshot |

Key distinctions:

- **Accepted-event totals vs cached aggregates.** The immutable `participation_events` ledger is
  authoritative. `*_stats` tables are caches kept in sync transactionally and repairable with
  `reconcile`. `reconcile()` rebuilds each aggregate from the ledger and reports per-table
  mismatch counts.
- **Anonymous events** count toward **city** and **country** totals (they are real visits) but not
  toward any user or team score (there is no user/team to attribute them to).

---

## 4. Team attribution and historical fairness

- **One active team per user.** Enforced by a partial unique index:
  `CREATE UNIQUE INDEX idx_membership_one_active ON team_memberships(user_id) WHERE left_at IS NULL`.
  A user may leave/rejoin over time; history rows keep `joined_at`/`left_at`.
- **Attribution at acceptance time.** When an event is accepted, the server looks up the actor's
  current membership (`left_at IS NULL`) and writes that `team_id` into the event row. Later team
  changes never touch existing events, so **old points never move to the new team**.
- **Leaving does not erase points.** A member who leaves keeps contributing to the city/country
  and their own score; the team keeps every point earned while they were a member.
- **Rejoining** creates a new membership interval and does not retro-award the gap.
- **Invitations** are single-use and expire after 7 days (`INVITATION_TTL_MS`); only the SHA-256
  of the token is stored. Accepting requires the invited account, an unused/unrevoked/unexpired
  invitation, and that the user has no active membership (otherwise `409 already_in_team`).
- **Ownership transfer** (`transferOwnership`) is explicit (initiated by the current owner),
  transactional (promotes target to `owner`, demotes the previous owner to `admin`), and writes
  `team.transfer_ownership` to `admin_audit_logs`.
- **Roles:** `owner` > `admin` > `member`.
  - `member` may view the team and contribute points; may not invite, edit or remove.
  - `admin` may edit team fields, invite members (`member` or `admin`), remove plain members.
  - `owner` may additionally change roles and remove other admins; the owner cannot leave while
    other members remain (`409 owner_must_transfer`) — transfer first. A sole owner who leaves
    archives the team. The owner cannot be removed by anyone (`403`).

Team standings for leaderboards and challenges are **event-time** attributed: an event counts for
the team stored on the event, never for whichever team the user happens to be in later.

---

## 5. Challenges

### 5.1 Kinds

| `kind` | Participant entity | How one enters |
|---|---|---|
| `city` | a city | implicit — everyone who contributes in that city during the window |
| `country` | a country | implicit — everyone contributing in that country |
| `team` | a team | explicit opt-in by the team's owner/admin (`POST /challenges/:slug/join`) |
| `user` | a user | explicit opt-in by that user (`POST /challenges/:slug/join`) |

A challenge row has `kind`, `title`, `description`, `starts_at`, `ends_at` (epoch ms UTC, with
`ends_at > starts_at`), `status ∈ {upcoming, active, completed, cancelled}`, `slug`,
`created_by`, `finalized_at`.

### 5.2 Window semantics — precise boundaries

- The window is the **half-open** UTC interval **`[starts_at, ends_at)`**:
  - an event at `accepted_at == starts_at` **counts**;
  - an event at `accepted_at == ends_at` **does not count**;
  - events before `starts_at` or at/after `ends_at` are ignored, even for joined participants.
- **Lifetime points never count.** Only events with `accepted_at` inside the window are summed;
  a participant who had 500 lifetime points before the challenge starts at 0.
- The phase at any instant `nowMs` is derived purely from timestamps:

```ts
challengePhase(nowMs, startsAt, endsAt, status):
  status === 'cancelled'            → 'cancelled'
  status === 'completed' || finalized → 'completed'
  nowMs <  startsAt                 → 'upcoming'
  nowMs <  endsAt                   → 'active'
  otherwise                         → 'completed'
```

### 5.3 Standings computation

For a challenge and an instant `nowMs`:

1. If the challenge is already finalized (`challenge_results` has rows), the **snapshot** is
   returned (`final = true`) and never recomputed.
2. Otherwise the participant set is determined:
   - `city` / `country`: every entity with ≥ 1 event in the window, plus any entity whose row
     exists (so 0-score entries can be omitted);
   - `team` / `user`: only entities present in `challenge_participants` (explicit opt-in).
3. For each participant, `score = COUNT(*)` of valid events in the window attributed to that
   entity:
   - city → `events.city_id = entity_id`
   - country → `events.country_id = entity_id`
   - team → `events.team_id = entity_id` (event-time attribution)
   - user → `events.user_id = entity_id AND actor_kind = 'user'`
4. `first_accept_at = MIN(accepted_at)` of those events.
5. Rows are sorted by **score DESC, then `first_accept_at` ASC (earlier to reach the score ranks
   higher), then stable `entity_id` ASC** — deterministic tie-breaking.

`GET /api/v1/challenges/:slug` returns
`{ challenge, phase, standings: { rows: [{rank, entityKind, entityId, label, score, firstAcceptAt}], final } }`.

### 5.4 Joining

- `POST /api/v1/challenges/:slug/join` is valid only while the challenge is `active` (and not
  finalized) — otherwise `409 challenge_not_active`.
- For `team` challenges the caller must be the team's `owner` or `admin` (`requireTeamRole(…, 'admin')`);
  a plain member gets `403`.
- Joining is **idempotent**: a duplicate join returns the existing participation
  (`{ joined: true }`) and does not create a second reward.
- `user` challenges: a user joins for themselves.

### 5.5 Finalization and rewards

- **Finalization is idempotent.** `finalizeChallenge(db, challengeId, actorId, nowMs)`:
  - if `challenges.finalized_at IS NOT NULL`, it returns `{ alreadyFinalized: true }` and changes
    nothing;
  - otherwise it computes the standings once, writes `challenge_results` rows
    (`challenge_id, rank, entity_kind, entity_id, entity_label, score, first_accept_at, snapshot_json`),
    sets `status = 'completed'`, `finalized_at = nowMs`, and awards badges (see §6) inside one
    transaction/batch.
- After finalization, `getChallengeBySlug` returns the retained snapshot (`standings.final = true`);
  newly accepted events outside the window (or even inside it, later) never alter the result.
- `sweepChallenges(db, nowMs)` (hourly cron and `POST /api/v1/admin/challenges/sweep`):
  - `upcoming` with `starts_at <= nowMs < ends_at` → `active`;
  - `active`/`upcoming` with `ends_at <= nowMs` → finalized.
- `updateChallenge` actions: `update` / `publish` (edit fields, recompute phase-based status),
  `cancel` (sets `status = 'cancelled'`). Editing a finalized challenge → `409 challenge_finalized`.
  Every action writes an audit row `challenge.<action>` with the optional `reason`.

---

## 6. Badges and achievements

Badges are awarded objectively from server-side facts (`INSERT OR IGNORE`, so never duplicated):

| Code | Name (EN) | Icon | Criterion |
|---|---|---|---|
| `first_flag` | First Flag | 🚩 | first valid contribution |
| `city_supporter` | City Supporter | 🏙️ | reach 10 valid contributions |
| `early_pioneer` | Early Pioneer | ⭐ | joined during the first 30 days of FlagHigh |
| `team_player` | Team Player | 👥 | contribute a valid event for a team |
| `global_explorer` | Global Explorer | 🌍 | contribute in 5 different cities |
| `competition_champion` | Competition Champion | 🏆 | finish first in a finalized challenge |

Names/descriptions are localized (`name_en` / `name_fa` stored in DB; the UI maps `icon` names to
emoji with `🏅` fallback).

---

## 7. Ranking behaviour (leaderboards)

`GET /api/v1/leaderboards/:type` with `:type ∈ {cities, countries, teams, users}`:

- `type | page | pageSize (max 100) | locale`
- Order: **score DESC, then the earlier moment the score was reached (`last_event_at`/`reachedAt`
  ASC), then stable `id` ASC**.
- Rows: `{ rank, id, slug, name, name_fa, score, reachedAt, extra, display_name }`.
- Total counts are returned for pagination; emails are never exposed.
- Leaderboards are read from the aggregate tables, which are updated **in the same transaction**
  as the event, so they reflect the event immediately. When a KV cache is bound (`CACHE`) the
  route caches for a short TTL and the UI exposes the "updated at" time; the API always sends
  `cache-control: no-store` and the truth is the database. There is no WebSocket claim of
  liveness — the UI labels data as last-updated.

---

## 8. City merge (scoring implications)

Merging city **S** into city **T** (same country only, via `POST /api/v1/admin/cities/merge`):

- **Events are never rewritten.** Events keep their original `city_id` (S or T); history is intact.
- S is disabled (`enabled = 0`, `merged_into_id = T`) and a `city_redirects` row maps `S.slug → T.id`
  so old links resolve to the canonical city (`GET /cities/S` redirects / the API resolves it).
- T's `city_stats.score` becomes `COUNT(events in S) + COUNT(events in T)`; the merged total equals
  the merged event count — **no double counting and nothing lost**.
- Country totals are unchanged (same country); the admin route refreshes `country_stats` from the
  ledger for that country in the same batch.
- The whole merge is one `db.batch` and writes a `city.merge` audit row with
  `{ sourceId, targetId, targetSlug, sourceEvents, resultScore, historyPreserved: true }`.
- Cross-country merges are rejected (`409 cross_country_merge`) — a city is never silently moved
  to another country.

Because a merged city's events now live on two city ids, `reconcile` treats any mismatch between
`city_stats` and the per-id ledger as expected only until a repair run; the admin merge keeps
`city_stats[T]` = sum over both ids, and `reconcile --apply` is the canonical rebuild. (See
`BUILD_STATUS.md` known issues for the exact nuance.)

---

## 9. Worked examples

### Example A — cooldown boundary

```
lastAcceptedAt = 10:00:00Z
cooldownMs     = 4h
at 13:59:59Z → eligible=false, remainingSeconds=1
at 14:00:00Z → eligible=true
```

### Example B — team attribution over a team change

```
09:00 user U joins Team A
09:30 U participates → event.team_id = A          (+1 A)
09:45 U leaves A, joins Team B
13:30 U participates → event.team_id = B          (+1 B, A keeps its 1)
```

### Example C — challenge window

```
Challenge [starts=Day 0 00:00Z, ends=Day 1 00:00Z), country kind
Day -3  U1 contributes in Tehran  → NOT counted (before window)
Day 0 00:00:00Z  U1 in Tehran     → counted   (== starts_at counts)
Day 0 04:00:01Z  U1 in Tehran     → counted   (4h+ after previous)
Day 0 05:00:00Z  U2 in Paris      → counted
Day 1 00:00:00Z  U3 in Tehran     → NOT counted (== ends_at is excluded)
Result snapshot: Iran 2, France 1 (finalized once; re-finalize is a no-op)
```

### Example D — idempotent retry

```
POST /participations {citySlug:"tehran", idempotencyKey:"k1"}  → 201, new event (score +1)
POST /participations {citySlug:"tehran", idempotencyKey:"k1"}  → 201, SAME event, score unchanged
```
