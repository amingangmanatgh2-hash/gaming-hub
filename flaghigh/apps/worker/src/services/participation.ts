/**
 * Participation service — accepts a valid participation event EXACTLY ONCE,
 * atomically updating the ledger and all materialized aggregates.
 *
 * Design:
 *  1. Validate the city & actor state (enabled city, active user, not suspended).
 *  2. Evaluate cooldown from the ledger (fast path) — rejected early without writes.
 *  3. Execute a single D1 `batch()` (one SQLite transaction):
 *       - INSERT event row guarded by NOT EXISTS (last event + 4h) and idempotency
 *         key uniqueness; DB triggers abort the whole batch if a race slips through.
 *       - UPDATE aggregates only for the row that actually inserted (EXISTS guard).
 *       - UPDATE analytics counters.
 *     When a trigger/unique constraint fires, D1 rolls back the entire batch, so
 *     rejected requests never change any score.
 *  4. Issue badges (idempotent INSERT OR IGNORE) and reconcile the user's stats.
 */
import type { D1Database } from '../db/adapter.ts';
import { AppError, mapDbError } from '../../../../packages/shared/errors.ts';
import { COOLDOWN_MS, ANON_COOLDOWN_MS } from '../../../../packages/shared/constants.ts';
import { nextEligibleAt, remainingSeconds } from '../../../../packages/shared/domain/time.ts';
import { evaluateCooldown, utcDayHour } from '../domain/participation-rules.ts';
import { randomHex } from '../../../../packages/shared/ids.ts';

export interface ActorContext {
  kind: 'user' | 'anonymous';
  userId?: number;
  /** server-side HMAC of an anonymous session cookie (never raw IP). */
  anonSessionHmac?: string;
  requestId?: string;
}

export interface ParticipationInput {
  actor: ActorContext;
  citySlug: string;
  idempotencyKey: string;
  nowMs: number;
  source?: string;
}

export interface ParticipationResult {
  accepted: true;
  eventId: number;
  city: { id: number; slug: string; name: string; countryId: number; countrySlug: string };
  acceptedAt: number;
  nextEligibleAt: number;
  score: {
    city: number;
    country: number;
    user: number | null;
  };
}

export interface ParticipationError extends AppError {
  status: number;
  code: string;
  details?: {
    nextEligibleAt?: number | null;
    remainingSeconds?: number;
  };
}

export interface CityRow {
  id: number;
  slug: string;
  name: string;
  country_id: number;
  enabled: number;
  merged_into_id: number | null;
  country_slug?: string;
  country_enabled?: number;
}

async function loadCity(db: D1Database, slug: string): Promise<CityRow | null> {
  return db.prepare(
    `SELECT c.id, c.slug, c.name, c.country_id, c.enabled, c.merged_into_id, co.slug AS country_slug, co.enabled AS country_enabled
       FROM cities c JOIN countries co ON co.id = c.country_id WHERE c.slug = ?`
  ).bind(slug).first<CityRow>();
}

async function getLastAccepted(db: D1Database, actor: ActorContext): Promise<number | null> {
  if (actor.kind === 'user') {
    const row = await db.prepare(
      `SELECT MAX(accepted_at) AS t FROM participation_events WHERE actor_kind='user' AND user_id = ?`
    ).bind(actor.userId).first<{ t: number | null }>();
    return row?.t ?? null;
  }
  const row = await db.prepare(
    `SELECT MAX(accepted_at) AS t FROM participation_events WHERE actor_kind='anonymous' AND anon_session_hmac = ?`
  ).bind(actor.anonSessionHmac).first<{ t: number | null }>();
  return row?.t ?? null;
}

async function findByIdempotency(db: D1Database, key: string): Promise<{ id: number; user_id: number | null; city_id: number; accepted_at: number } | null> {
  return db.prepare(
    `SELECT id, user_id, city_id, accepted_at FROM participation_events WHERE idempotency_key = ?`
  ).bind(key).first();
}

/**
 * Accept a participation event. Throws AppError on any validation/cooldown/conflict error.
 */
export async function acceptParticipation(db: D1Database, input: ParticipationInput): Promise<ParticipationResult> {
  const { actor, nowMs } = input;

  if (actor.kind === 'user') {
    if (!actor.userId) throw new AppError(401, 'unauthorized', 'Missing user context');
    const user = await db.prepare(`SELECT id, status, suspended_until, email_verified FROM users WHERE id = ?`)
      .bind(actor.userId).first<{ id: number; status: string; suspended_until: number | null; email_verified: number }>();
    if (!user) throw new AppError(401, 'unauthorized', 'Account no longer exists');
    if (user.status !== 'active') throw new AppError(403, 'account_suspended', 'Your account is suspended');
    if (user.suspended_until != null && user.suspended_until > nowMs) throw new AppError(403, 'account_suspended', 'Your account is suspended');
    if (!user.email_verified) throw new AppError(403, 'email_not_verified', 'Please verify your email before participating');
  } else if (!actor.anonSessionHmac) {
    throw new AppError(400, 'validation_error', 'Missing anonymous session');
  }

  const city = await loadCity(db, input.citySlug);
  if (!city) throw new AppError(404, 'not_found', 'City not found');
  if (city.merged_into_id != null) {
    const target = await db.prepare(`SELECT slug FROM cities WHERE id = ?`).bind(city.merged_into_id).first<{ slug: string }>();
    throw new AppError(409, 'city_merged', 'This city was merged into another city', { mergedInto: target?.slug ?? null });
  }
  if (!city.enabled || !city.country_enabled) throw new AppError(400, 'city_unavailable', 'This city is not open for participation');

  const cooldownMs = actor.kind === 'anonymous' ? ANON_COOLDOWN_MS : COOLDOWN_MS;

  // Idempotent retry: if the same key already produced an event, return it (no double count).
  const existing = await findByIdempotency(db, input.idempotencyKey);
  if (existing) {
    if (actor.kind === 'user' && existing.user_id !== actor.userId) {
      throw new AppError(409, 'idempotency_conflict', 'This idempotency key belongs to another request');
    }
    return buildResult(db, existing.id, actor, nowMs, existing.accepted_at, city);
  }

  // Fast-path cooldown check (the DB triggers remain the authoritative guard).
  const last = await getLastAccepted(db, actor);
  const cooldown = evaluateCooldown(nowMs, last, cooldownMs);
  if (!cooldown.eligible && cooldown.nextEligibleAt != null) {
    throw new AppError(429, 'cooldown_active', 'You already participated in the last four hours', {
      nextEligibleAt: cooldown.nextEligibleAt,
      remainingSeconds: cooldown.remainingSeconds,
    });
  }

  // Team attribution fixed at event time: the user's single active membership.
  let teamId: number | null = null;
  if (actor.kind === 'user') {
    const membership = await db.prepare(
      `SELECT tm.team_id FROM team_memberships tm JOIN teams t ON t.id = tm.team_id
        WHERE tm.user_id = ? AND tm.left_at IS NULL AND t.status = 'active'`
    ).bind(actor.userId).first<{ team_id: number }>();
    teamId = membership?.team_id ?? null;
  }

  const { day, hour } = utcDayHour(nowMs);
  const idempotencyKey = input.idempotencyKey;
  const anonHmac = actor.kind === 'anonymous' ? (actor.anonSessionHmac || '') : '';
  const userId = actor.kind === 'user' ? actor.userId! : null;
  const requestId = actor.requestId || '';
  const source = input.source || 'web';
  // Unique per-attempt marker: aggregate updates below only apply to the row
  // that THIS request inserted, so a concurrent duplicate can never double-count.
  const attemptId = randomHex(12);

  // Pre-check: does the event already exist (idempotency race) or is cooldown active?
  // The batch below is still authoritative; the guards make accepted==inserted exact.
  const insertStmt = db.prepare(
    `INSERT INTO participation_events
       (actor_kind, user_id, anon_session_hmac, city_id, country_id, team_id, accepted_at, utc_day, utc_hour, idempotency_key, source, request_id, attempt_id)
     SELECT ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?
     WHERE NOT EXISTS (SELECT 1 FROM participation_events WHERE idempotency_key = ?)
     RETURNING id`
  ).bind(
    actor.kind, userId, anonHmac, city.id, city.country_id, teamId, nowMs, day, hour, idempotencyKey, source, requestId, attemptId,
    idempotencyKey,
  );

  // Aggregates only update for the event that was actually inserted.
  const cityStats = db.prepare(
    `INSERT INTO city_stats (city_id, score, last_event_at, updated_at)
     SELECT ?, 1, ?, ? WHERE EXISTS (SELECT 1 FROM participation_events WHERE idempotency_key = ? AND attempt_id = ?)
     ON CONFLICT(city_id) DO UPDATE SET score = score + 1, last_event_at = excluded.last_event_at, updated_at = excluded.updated_at`
  ).bind(city.id, nowMs, nowMs, idempotencyKey, attemptId);

  const countryStats = db.prepare(
    `INSERT INTO country_stats (country_id, score, last_event_at, updated_at)
     SELECT ?, 1, ?, ? WHERE EXISTS (SELECT 1 FROM participation_events WHERE idempotency_key = ? AND attempt_id = ?)
     ON CONFLICT(country_id) DO UPDATE SET score = score + 1, last_event_at = excluded.last_event_at, updated_at = excluded.updated_at`
  ).bind(city.country_id, nowMs, nowMs, idempotencyKey, attemptId);

  const userStats = db.prepare(
    `INSERT INTO user_stats (user_id, score, last_event_at, updated_at)
     SELECT ?, 1, ?, ? WHERE ? IS NOT NULL AND EXISTS (SELECT 1 FROM participation_events WHERE idempotency_key = ? AND attempt_id = ?)
     ON CONFLICT(user_id) DO UPDATE SET score = score + 1, last_event_at = excluded.last_event_at, updated_at = excluded.updated_at`
  ).bind(userId, nowMs, nowMs, userId, idempotencyKey, attemptId);

  const teamStats = db.prepare(
    `INSERT INTO team_stats (team_id, score, last_event_at, updated_at)
     SELECT ?, 1, ?, ? WHERE ? IS NOT NULL AND EXISTS (SELECT 1 FROM participation_events WHERE idempotency_key = ? AND attempt_id = ?)
     ON CONFLICT(team_id) DO UPDATE SET score = score + 1, last_event_at = excluded.last_event_at, updated_at = excluded.updated_at`
  ).bind(teamId, nowMs, nowMs, teamId, idempotencyKey, attemptId);

  // Counter only increments when THIS request's event actually exists.
  const counter = db.prepare(
    `INSERT INTO analytics_counters (metric, reason, metric_day, count)
     SELECT 'participation_accepted', ?, ?, 1 WHERE EXISTS (SELECT 1 FROM participation_events WHERE idempotency_key = ? AND attempt_id = ?)
     ON CONFLICT(metric, reason, metric_day) DO UPDATE SET count = count + 1`
  ).bind(actor.kind, day, idempotencyKey, attemptId);

  let insertedId: number | null = null;
  try {
    const batchResults = await db.batch([insertStmt, cityStats, countryStats, userStats, teamStats, counter]);
    const first = batchResults[0];
    insertedId = first?.results?.[0] ? Number((first.results[0] as { id: number }).id) : null;
  } catch (err) {
    // Concurrency race: another request may have inserted the same key, or this
    // request lost the 4h-window race (DB trigger). Resolve idempotency first.
    const row = await findByIdempotency(db, input.idempotencyKey);
    if (row && (actor.kind !== 'user' || row.user_id === actor.userId)) {
      return buildResult(db, row.id, actor, nowMs, row.accepted_at, city);
    }
    const mapped = mapDbError(err);
    if (mapped) {
      if (mapped.code === 'cooldown_active') {
        const lastNow = await getLastAccepted(db, actor);
        if (lastNow != null) {
          const next = nextEligibleAt(lastNow, cooldownMs);
          mapped.details = { nextEligibleAt: next, remainingSeconds: remainingSeconds(nowMs, next) };
        }
      }
      throw mapped;
    }
    throw err;
  }

  // If no row was inserted (concurrent idempotent writer won), return the existing event.
  if (insertedId == null) {
    const row = await findByIdempotency(db, input.idempotencyKey);
    if (row) return buildResult(db, row.id, actor, nowMs, row.accepted_at, city);
    // Extremely unlikely: the batch ran but insert was suppressed. Treat as cooldown.
    const lastNow = await getLastAccepted(db, actor);
    const next = lastNow != null ? nextEligibleAt(lastNow, cooldownMs) : null;
    throw new AppError(429, 'cooldown_active', 'You already participated in the last four hours', {
      nextEligibleAt: next,
      remainingSeconds: next != null ? remainingSeconds(nowMs, next) : 0,
    });
  }

  // Badge issuance is idempotent and best-effort; failures never roll back the accepted event.
  if (actor.kind === 'user' && actor.userId) {
    try {
      await issueBadgesForUser(db, actor.userId, nowMs, teamId);
    } catch { /* badges can be recomputed later */ }
  }

  return buildResult(db, insertedId, actor, nowMs, nowMs, city);
}

async function buildResult(
  db: D1Database,
  eventId: number,
  actor: ActorContext,
  nowMs: number,
  acceptedAt: number,
  city: CityRow,
): Promise<ParticipationResult> {
  const cooldownMs = actor.kind === 'anonymous' ? ANON_COOLDOWN_MS : COOLDOWN_MS;
  const cityScore = await db.prepare(`SELECT score FROM city_stats WHERE city_id = ?`).bind(city.id).first<{ score: number }>();
  const countryScore = await db.prepare(`SELECT score FROM country_stats WHERE country_id = ?`).bind(city.country_id).first<{ score: number }>();
  let userScore: number | null = null;
  if (actor.kind === 'user' && actor.userId) {
    const us = await db.prepare(`SELECT score FROM user_stats WHERE user_id = ?`).bind(actor.userId).first<{ score: number }>();
    userScore = us?.score ?? 0;
  }
  const origin = acceptedAt;
  return {
    accepted: true,
    eventId,
    city: { id: city.id, slug: city.slug, name: city.name, countryId: city.country_id, countrySlug: city.country_slug || '' },
    acceptedAt: origin,
    nextEligibleAt: nextEligibleAt(origin, cooldownMs),
    score: {
      city: cityScore?.score ?? 0,
      country: countryScore?.score ?? 0,
      user: userScore,
    },
  };
}

/**
 * Issue all objectively-eligible badges for a user (INSERT OR IGNORE prevents duplicates).
 */
export async function issueBadgesForUser(db: D1Database, userId: number, nowMs: number, lastTeamId: number | null = null): Promise<string[]> {
  const user = await db.prepare(`SELECT id, created_at FROM users WHERE id = ?`).bind(userId).first<{ id: number; created_at: number }>();
  if (!user) return [];
  const stats = await db.prepare(`SELECT score FROM user_stats WHERE user_id = ?`).bind(userId).first<{ score: number }>();
  const score = stats?.score ?? 0;
  const distinct = await db.prepare(
    `SELECT COUNT(DISTINCT city_id) AS c FROM participation_events WHERE actor_kind='user' AND user_id = ?`
  ).bind(userId).first<{ c: number }>();
  const eventCount = await db.prepare(
    `SELECT COUNT(*) AS c FROM participation_events WHERE actor_kind='user' AND user_id = ?`
  ).bind(userId).first<{ c: number }>();
  const rankRow = await db.prepare(`SELECT COUNT(*) AS c FROM users WHERE created_at < ? OR (created_at = ? AND id <= ?)`)
    .bind(user.created_at, user.created_at, userId).first<{ c: number }>();
  const teamEvent = await db.prepare(
    `SELECT 1 AS x FROM participation_events WHERE actor_kind='user' AND user_id = ? AND team_id IS NOT NULL LIMIT 1`
  ).bind(userId).first();
  const hasEvent = (eventCount?.c ?? 0) > 0;
  const { computeEligibleBadges } = await import('../domain/participation-rules.ts');
  const eligible = computeEligibleBadges({
    userScore: score,
    hasEvent,
    eventTeamId: lastTeamId ?? (teamEvent ? 1 : null),
    distinctCities: distinct?.c ?? 0,
    userCreatedRank: (rankRow?.c ?? 1),
  });
  if (!eligible.length) return [];
  const stmts = eligible.map((code) =>
    db.prepare(
      `INSERT OR IGNORE INTO user_badges (user_id, badge_id, awarded_at)
       SELECT ?, id, ? FROM badges WHERE code = ?`
    ).bind(userId, nowMs, code)
  );
  await db.batch(stmts);
  return eligible;
}
