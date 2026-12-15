/**
 * Challenges: city-vs-city, country-vs-country, team-vs-team, user-vs-user.
 *
 * Rules (docs/SCORING.md):
 *  - Only valid events accepted inside [starts_at, ends_at) count toward a challenge.
 *  - Lifetime scores are never used as challenge progress.
 *  - Finalization is idempotent and stores a result snapshot.
 *  - For 'team' and 'user' challenges participants (and entities) explicitly join.
 *  - For 'city' and 'country' challenges every matching entity is ranked automatically
 *    over the challenge window.
 */
import type { D1Database } from '../db/adapter.ts';
import { AppError } from '../../../../packages/shared/errors.ts';
import { slugify } from '../../../../packages/shared/ids.ts';
import { challengePhase } from '../domain/participation-rules.ts';
import { rankRows } from '../domain/ranking.ts';

export interface ChallengeRow {
  id: number; slug: string; kind: 'city' | 'country' | 'team' | 'user'; title: string; description: string;
  starts_at: number; ends_at: number; status: string; created_by: number | null;
  finalized_at: number | null; created_at: number; updated_at: number;
}

/** Compute live standings for a challenge (window-scoped) or return the stored snapshot if completed. */
export async function getChallengeStandings(db: D1Database, challenge: ChallengeRow) {
  if (challenge.status === 'completed' || challenge.finalized_at != null) {
    const saved = await db.prepare(
      `SELECT rank, entity_kind, entity_id, entity_label, score, first_accept_at, snapshot_json FROM challenge_results WHERE challenge_id = ? ORDER BY rank ASC, score DESC LIMIT 100`
    ).bind(challenge.id).all<Record<string, unknown>>();
    if (saved.results.length) {
      return { final: true as const, rows: saved.results.map((r) => ({ rank: Number(r.rank), entityId: Number(r.entity_id), entityKind: String(r.entity_kind), label: String(r.entity_label), score: Number(r.score), firstAcceptAt: r.first_accept_at == null ? null : Number(r.first_accept_at), extra: parseExtra(r.snapshot_json) })) };
    }
  }
  const kind = challenge.kind;
  type Row = { entity_id: number; score: number; first_at: number | null; label: string; extra: string | null };
  let rows: Row[] = [];
  if (kind === 'city') {
    const res = await db.prepare(
      `SELECT x.entity_id, x.score, x.first_at, c.name AS label,
              json_object('slug', c.slug, 'flag', co.flag_emoji, 'countrySlug', co.slug, 'countryName', co.name_en) AS extra
         FROM (
           SELECT e.city_id AS entity_id, COUNT(*) AS score, MIN(e.accepted_at) AS first_at
             FROM participation_events e
            WHERE e.accepted_at >= ? AND e.accepted_at < ?
            GROUP BY e.city_id
         ) x JOIN cities c ON c.id = x.entity_id JOIN countries co ON co.id = c.country_id
        ORDER BY x.score DESC, x.first_at ASC, x.entity_id ASC LIMIT 100`
    ).bind(challenge.starts_at, challenge.ends_at).all<Row>();
    rows = res.results;
  } else if (kind === 'country') {
    const res = await db.prepare(
      `SELECT x.entity_id, x.score, x.first_at, co.name_en AS label,
              json_object('slug', co.slug, 'flag', co.flag_emoji, 'cca2', co.cca2) AS extra
         FROM (
           SELECT e.country_id AS entity_id, COUNT(*) AS score, MIN(e.accepted_at) AS first_at
             FROM participation_events e
            WHERE e.accepted_at >= ? AND e.accepted_at < ?
            GROUP BY e.country_id
         ) x JOIN countries co ON co.id = x.entity_id
        ORDER BY x.score DESC, x.first_at ASC, x.entity_id ASC LIMIT 100`
    ).bind(challenge.starts_at, challenge.ends_at).all<Row>();
    rows = res.results;
  } else if (kind === 'team') {
    const res = await db.prepare(
      `SELECT cp.entity_id, COALESCE(x.score, 0) AS score, x.first_at, t.name AS label,
              json_object('slug', t.slug) AS extra
         FROM challenge_participants cp JOIN teams t ON t.id = cp.entity_id
         LEFT JOIN (
           SELECT e.team_id AS entity_id, COUNT(*) AS score, MIN(e.accepted_at) AS first_at
             FROM participation_events e
            WHERE e.team_id IS NOT NULL AND e.accepted_at >= ? AND e.accepted_at < ?
            GROUP BY e.team_id
         ) x ON x.entity_id = cp.entity_id
        WHERE cp.challenge_id = ? AND cp.entity_kind = 'team'
        ORDER BY score DESC, x.first_at ASC, cp.entity_id ASC LIMIT 100`
    ).bind(challenge.starts_at, challenge.ends_at, challenge.id).all<Row>();
    rows = res.results;
  } else {
    const res = await db.prepare(
      `SELECT cp.entity_id, COALESCE(x.score, 0) AS score, x.first_at,
              COALESCE(NULLIF(u.display_name,''), u.username) AS label,
              json_object('username', u.username) AS extra
         FROM challenge_participants cp JOIN users u ON u.id = cp.entity_id
         LEFT JOIN (
           SELECT e.user_id AS entity_id, COUNT(*) AS score, MIN(e.accepted_at) AS first_at
             FROM participation_events e
            WHERE e.actor_kind = 'user' AND e.accepted_at >= ? AND e.accepted_at < ?
            GROUP BY e.user_id
         ) x ON x.entity_id = cp.entity_id
        WHERE cp.challenge_id = ? AND cp.entity_kind = 'user'
        ORDER BY score DESC, x.first_at ASC, cp.entity_id ASC LIMIT 100`
    ).bind(challenge.starts_at, challenge.ends_at, challenge.id).all<Row>();
    rows = res.results;
  }

  const ranked = rankRows(rows.map((r) => ({ id: r.entity_id, score: r.score, reachedAt: r.first_at, label: r.label, extra: r.extra })));
  return {
    final: false as const,
    rows: ranked.map((r) => ({
      rank: r.rank, entityId: r.id, entityKind: kind, label: r.label, score: r.score,
      firstAcceptAt: r.reachedAt, extra: parseExtra(r.extra),
    })),
  };
}

function parseExtra(v: unknown): Record<string, unknown> | null {
  if (typeof v === 'string') { try { return JSON.parse(v); } catch { return null; } }
  if (v && typeof v === 'object') return v as Record<string, unknown>;
  return null;
}

/** Personal/entity progress for the current user (if they joined or belong to an entity). */
export async function getUserChallengeProgress(db: D1Database, challenge: ChallengeRow, userId: number, teamId: number | null) {
  if (challenge.kind === 'user') {
    const joined = await db.prepare(`SELECT 1 AS x FROM challenge_participants WHERE challenge_id = ? AND entity_kind = 'user' AND entity_id = ?`).bind(challenge.id, userId).first();
    const row = await db.prepare(
      `SELECT COUNT(*) AS score FROM participation_events WHERE actor_kind='user' AND user_id = ? AND accepted_at >= ? AND accepted_at < ?`
    ).bind(userId, challenge.starts_at, challenge.ends_at).first<{ score: number }>();
    return { joined: !!joined, score: row?.score ?? 0, entityKind: 'user' as const };
  }
  if (challenge.kind === 'team' && teamId != null) {
    const joined = await db.prepare(`SELECT 1 AS x FROM challenge_participants WHERE challenge_id = ? AND entity_kind = 'team' AND entity_id = ?`).bind(challenge.id, teamId).first();
    const row = await db.prepare(
      `SELECT COUNT(*) AS score FROM participation_events WHERE team_id = ? AND accepted_at >= ? AND accepted_at < ?`
    ).bind(teamId, challenge.starts_at, challenge.ends_at).first<{ score: number }>();
    return { joined: !!joined, score: row?.score ?? 0, entityKind: 'team' as const };
  }
  return null;
}

export async function getChallengeBySlug(db: D1Database, slug: string, nowMs: number) {
  const ch = await db.prepare(`SELECT * FROM challenges WHERE slug = ?`).bind(slug).first<ChallengeRow>();
  if (!ch) return null;
  const phase = challengePhase(nowMs, ch.starts_at, ch.ends_at, ch.status);
  // Auto-upgrade status if time progressed but nobody finalized/cancelled.
  const standings = await getChallengeStandings(db, { ...ch, status: phase === 'active' && ch.status === 'upcoming' ? 'active' : ch.status });
  const participants = await db.prepare(
    `SELECT cp.entity_kind, cp.entity_id, cp.joined_at,
            CASE cp.entity_kind
              WHEN 'team' THEN (SELECT name FROM teams WHERE id = cp.entity_id)
              WHEN 'user' THEN (SELECT username FROM users WHERE id = cp.entity_id)
              WHEN 'city' THEN (SELECT name FROM cities WHERE id = cp.entity_id)
              ELSE NULL END AS label
       FROM challenge_participants cp WHERE cp.challenge_id = ? ORDER BY cp.joined_at ASC LIMIT 100`
  ).bind(ch.id).all<Record<string, unknown>>();
  return { ...ch, phase, standings, participants: participants.results };
}

export async function listChallenges(db: D1Database, nowMs: number, status?: string) {
  const rows = await db.prepare(
    `SELECT ch.*, (SELECT COUNT(*) FROM challenge_participants cp WHERE cp.challenge_id = ch.id) AS participant_count
       FROM challenges ch ORDER BY CASE ch.status WHEN 'active' THEN 0 WHEN 'upcoming' THEN 1 WHEN 'completed' THEN 2 ELSE 3 END, ch.starts_at DESC`
  ).all<ChallengeRow & { participant_count: number }>();
  return rows.results.map((ch) => ({ ...ch, phase: challengePhase(nowMs, ch.starts_at, ch.ends_at, ch.status) }))
    .filter((ch) => !status || ch.phase === status);
}

export async function createChallenge(db: D1Database, input: {
  slug?: string; kind: 'city' | 'country' | 'team' | 'user'; title: string; description?: string;
  startsAt: number; endsAt: number; status?: string; createdBy: number | null; nowMs: number;
}): Promise<ChallengeRow> {
  if (input.endsAt <= input.startsAt) throw new AppError(400, 'validation_error', 'End time must be after start time');
  let slug = input.slug ? slugify(input.slug) : slugify(input.title);
  if (!slug) slug = `challenge-${input.nowMs}`;
  const exists = await db.prepare(`SELECT 1 AS x FROM challenges WHERE slug = ?`).bind(slug).first();
  if (exists) {
    if (input.slug) throw new AppError(409, 'slug_taken', 'Challenge slug already exists');
    let i = 2;
    while (await db.prepare(`SELECT 1 AS x FROM challenges WHERE slug = ?`).bind(`${slug}-${i}`).first()) i++;
    slug = `${slug}-${i}`;
  }
  const phase = challengePhase(input.nowMs, input.startsAt, input.endsAt, 'active');
  const status = input.status ?? (phase === 'upcoming' ? 'upcoming' : phase === 'active' ? 'active' : 'completed');
  const res = await db.prepare(
    `INSERT INTO challenges (slug, kind, title, description, starts_at, ends_at, status, created_by, created_at, updated_at)
     VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?) RETURNING id`
  ).bind(slug, input.kind, input.title, (input.description || '').slice(0, 600), input.startsAt, input.endsAt, status, input.createdBy, input.nowMs, input.nowMs).first<{ id: number }>();
  if (!res) throw new AppError(500, 'server_error', 'Could not create challenge');
  const row = await db.prepare(`SELECT * FROM challenges WHERE id = ?`).bind(res.id).first<ChallengeRow>();
  return row!;
}

export async function joinChallenge(db: D1Database, input: {
  challenge: ChallengeRow; userId: number; teamId: number | null; entityKind: 'user' | 'team'; nowMs: number;
}) {
  const { challenge } = input;
  if (challenge.kind !== input.entityKind) throw new AppError(400, 'validation_error', `This challenge is for ${challenge.kind} entities`);
  if (challengePhase(input.nowMs, challenge.starts_at, challenge.ends_at, challenge.status) !== 'active') {
    throw new AppError(409, 'challenge_closed', 'This challenge is not active');
  }
  if (input.entityKind === 'user') {
    const res = await db.prepare(
      `INSERT OR IGNORE INTO challenge_participants (challenge_id, entity_kind, entity_id, joined_at) VALUES (?, 'user', ?, ?)`
    ).bind(challenge.id, input.userId, input.nowMs).run();
    return { joined: true, entityKind: 'user', entityId: input.userId, alreadyJoined: (res.meta.changes ?? 0) === 0 };
  }
  if (input.teamId == null) throw new AppError(400, 'validation_error', 'Join a team before entering a team challenge');
  // Only the team owner or an admin may enter the team into a challenge.
  const role = await db.prepare(`SELECT role FROM team_memberships WHERE team_id = ? AND user_id = ? AND left_at IS NULL`).bind(input.teamId, input.userId).first<{ role: string }>();
  if (!role || !['owner', 'admin'].includes(role.role)) throw new AppError(403, 'forbidden', 'Only team owners or admins can enter the team');
  const res = await db.prepare(
    `INSERT OR IGNORE INTO challenge_participants (challenge_id, entity_kind, entity_id, joined_at) VALUES (?, 'team', ?, ?)`
  ).bind(challenge.id, input.teamId, input.nowMs).run();
  return { joined: true, entityKind: 'team', entityId: input.teamId, alreadyJoined: (res.meta.changes ?? 0) === 0 };
}

/**
 * Finalize a challenge idempotently: computes standings over the exact window,
 * stores a snapshot in challenge_results, and marks it completed. Re-running on
 * an already-finalized challenge returns the stored snapshot without changing it.
 */
export async function finalizeChallenge(db: D1Database, challengeId: number, actorId: number | null, nowMs: number) {
  const ch = await db.prepare(`SELECT * FROM challenges WHERE id = ?`).bind(challengeId).first<ChallengeRow>();
  if (!ch) throw new AppError(404, 'not_found', 'Challenge not found');
  if (ch.finalized_at != null) {
    return { alreadyFinalized: true, finalizedAt: ch.finalized_at };
  }
  if (ch.status === 'cancelled') throw new AppError(409, 'challenge_cancelled', 'Cancelled challenges cannot be finalized');
  // Standings use the immutable window [starts_at, ends_at) regardless of when we finalize.
  const standings = await getChallengeStandings(db, { ...ch, status: 'active', finalized_at: null });
  const top = standings.rows[0];
  const stmts: ReturnType<D1Database['prepare']>[] = [];
  for (const r of standings.rows) {
    stmts.push(db.prepare(
      `INSERT OR REPLACE INTO challenge_results (challenge_id, rank, entity_kind, entity_id, entity_label, score, first_accept_at, snapshot_json)
       VALUES (?, ?, ?, ?, ?, ?, ?, ?)`
    ).bind(ch.id, r.rank, r.entityKind, r.entityId, r.label, r.score, r.firstAcceptAt, JSON.stringify(r.extra || {})));
  }
  stmts.push(db.prepare(
    `UPDATE challenges SET status = 'completed', finalized_at = ?, updated_at = ? WHERE id = ? AND finalized_at IS NULL`
  ).bind(nowMs, nowMs, ch.id));
  await db.batch(stmts);
  // Award "competition_champion" to the #1 user (user challenges) — only for genuine scores > 0.
  if (top && top.score > 0 && ch.kind === 'user') {
    await db.prepare(
      `INSERT OR IGNORE INTO user_badges (user_id, badge_id, awarded_at)
       SELECT ?, id, ? FROM badges WHERE code = 'competition_champion'`
    ).bind(top.entityId, nowMs).run();
  }
  await db.prepare(
    `INSERT INTO admin_audit_logs (actor_id, action, target_kind, target_id, reason, meta_json, request_id, created_at)
     VALUES (?, 'challenge.finalize', 'challenge', ?, '', ?, '', ?)`
  ).bind(actorId, String(ch.id), JSON.stringify({ snapshotRows: standings.rows.length, topScore: top?.score ?? 0 }), nowMs).run();
  return { alreadyFinalized: false, finalizedAt: nowMs, rows: standings.rows.length };
}

/** Admin update of a challenge (dates/title/description/status). */
export async function updateChallenge(db: D1Database, input: {
  challengeId: number; actorId: number; nowMs: number;
  action: 'update' | 'cancel' | 'publish';
  title?: string; description?: string; startsAt?: number; endsAt?: number; status?: string; reason?: string;
}) {
  const ch = await db.prepare(`SELECT * FROM challenges WHERE id = ?`).bind(input.challengeId).first<ChallengeRow>();
  if (!ch) throw new AppError(404, 'not_found', 'Challenge not found');
  if (ch.finalized_at != null && input.action === 'update') throw new AppError(409, 'challenge_finalized', 'A finalized challenge cannot be edited');
  if (input.action === 'cancel') {
    await db.prepare(`UPDATE challenges SET status = 'cancelled', updated_at = ? WHERE id = ?`).bind(input.nowMs, ch.id).run();
  } else if (input.action === 'publish' || input.action === 'update') {
    const startsAt = input.startsAt ?? ch.starts_at;
    const endsAt = input.endsAt ?? ch.ends_at;
    if (endsAt <= startsAt) throw new AppError(400, 'validation_error', 'End time must be after start time');
    const phase = challengePhase(input.nowMs, startsAt, endsAt, 'active');
    const status = input.status ?? (phase === 'upcoming' ? 'upcoming' : phase === 'active' ? 'active' : 'completed');
    await db.prepare(
      `UPDATE challenges SET title = ?, description = ?, starts_at = ?, ends_at = ?, status = ?, updated_at = ? WHERE id = ?`
    ).bind(input.title ?? ch.title, input.description ?? ch.description, startsAt, endsAt, status, input.nowMs, ch.id).run();
  }
  await db.prepare(
    `INSERT INTO admin_audit_logs (actor_id, action, target_kind, target_id, reason, meta_json, request_id, created_at)
     VALUES (?, ?, 'challenge', ?, ?, '{}', '', ?)`
  ).bind(input.actorId, `challenge.${input.action}`, String(ch.id), input.reason || '', input.nowMs).run();
}

/** Cron-style sweep: activate challenges whose start passed, finalize those whose end passed. */
export async function sweepChallenges(db: D1Database, nowMs: number): Promise<{ activated: number; finalized: number }> {
  const toActivate = await db.prepare(
    `SELECT id FROM challenges WHERE status = 'upcoming' AND starts_at <= ? AND ends_at > ?`
  ).bind(nowMs, nowMs).all<{ id: number }>();
  let activated = 0;
  for (const r of toActivate.results) {
    const res = await db.prepare(`UPDATE challenges SET status = 'active', updated_at = ? WHERE id = ? AND status = 'upcoming'`).bind(nowMs, r.id).run();
    activated += res.meta.changes ?? 0;
  }
  const toFinalize = await db.prepare(
    `SELECT id FROM challenges WHERE status IN ('active','upcoming') AND ends_at <= ? AND finalized_at IS NULL`
  ).bind(nowMs).all<{ id: number }>();
  let finalized = 0;
  for (const r of toFinalize.results) {
    try { await finalizeChallenge(db, r.id, null, nowMs); finalized++; } catch { /* idempotent; skip on transient errors */ }
  }
  return { activated, finalized };
}
