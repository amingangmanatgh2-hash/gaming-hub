/**
 * Challenge + moderation routes:
 *   GET  /api/v1/challenges
 *   GET  /api/v1/challenges/:slug
 *   POST /api/v1/challenges/:slug/join
 *   POST /api/v1/reports
 */
import { Hono } from 'hono';
import type { AppBindings } from '../utils.ts';
import { resolveAuth, assertSameOriginAndCsrf, requireUser, dbOf } from '../middleware/context.ts';
import { AppError } from '../../../../packages/shared/errors.ts';
import { challengeJoinSchema, abuseReportSchema } from '../../../../packages/shared/schemas.ts';
import { listChallenges, getChallengeBySlug, joinChallenge, getUserChallengeProgress } from '../services/challenges.ts';
import { currentMembership } from '../services/teams.ts';

export const challengeRoutes = new Hono<AppBindings>();

challengeRoutes.get('/challenges', async (c) => {
  const db = dbOf(c);
  const nowMs = c.get('nowMs');
  const status = c.req.query('status');
  const list = await listChallenges(db, nowMs, status || undefined);
  // attach current leader (entity label + score) for each challenge using window-scoped standings
  const withLeaders = [];
  for (const ch of list.slice(0, 50)) {
    const detail = await getChallengeBySlug(db, ch.slug, nowMs);
    withLeaders.push({
      ...ch,
      leader: detail?.standings.rows[0] ?? null,
      standingsTop: detail?.standings.rows.slice(0, 3) ?? [],
    });
  }
  return c.json({ challenges: withLeaders, generatedAt: nowMs });
});

challengeRoutes.get('/challenges/:slug', async (c) => {
  const db = dbOf(c);
  const nowMs = c.get('nowMs');
  const ch = await getChallengeBySlug(db, c.req.param('slug'), nowMs);
  if (!ch) throw new AppError(404, 'not_found', 'Challenge not found');
  const auth = await resolveAuth(c);
  let progress = null;
  let myTeam = null;
  if (auth.user) {
    const team = await currentMembership(db, auth.user.id);
    myTeam = team ? { slug: team.slug, name: team.name, role: team.role } : null;
    progress = await getUserChallengeProgress(db, ch, auth.user.id, team?.id ?? null);
  }
  return c.json({ ...ch, progress, myTeam, nowMs });
});

challengeRoutes.post('/challenges/:slug/join', async (c) => {
  const auth = await resolveAuth(c);
  const user = requireUser(auth);
  assertSameOriginAndCsrf(c, auth);
  const db = dbOf(c);
  const body = challengeJoinSchema.parse(await c.req.json().catch(() => ({})));
  const ch = await db.prepare(`SELECT * FROM challenges WHERE slug = ?`).bind(c.req.param('slug')).first<Record<string, unknown>>();
  if (!ch) throw new AppError(404, 'not_found', 'Challenge not found');
  const team = await currentMembership(db, user.id);
  const res = await joinChallenge(db, {
    challenge: {
      id: ch.id as number, slug: ch.slug as string, kind: ch.kind as 'city' | 'country' | 'team' | 'user',
      title: ch.title as string, description: ch.description as string,
      starts_at: ch.starts_at as number, ends_at: ch.ends_at as number,
      status: ch.status as string, created_by: ch.created_by as number | null,
      finalized_at: ch.finalized_at as number | null, created_at: ch.created_at as number, updated_at: ch.updated_at as number,
    },
    userId: user.id, teamId: team?.id ?? null, entityKind: body.entityKind, nowMs: c.get('nowMs'),
  });
  return c.json({ ok: true, ...res });
});

challengeRoutes.post('/reports', async (c) => {
  const auth = await resolveAuth(c);
  const user = requireUser(auth);
  assertSameOriginAndCsrf(c, auth);
  const db = dbOf(c);
  const body = abuseReportSchema.parse(await c.req.json().catch(() => ({})));
  const open = await db.prepare(`SELECT COUNT(*) AS c FROM abuse_reports WHERE reporter_id = ? AND status IN ('open','reviewing')`).bind(user.id).first<{ c: number }>();
  if ((open?.c ?? 0) >= 5) throw new AppError(429, 'rate_limited', 'You have too many open reports');
  await db.prepare(
    `INSERT INTO abuse_reports (reporter_id, target_kind, target_id, reason, details, status, created_at) VALUES (?, ?, ?, ?, ?, 'open', ?)`
  ).bind(user.id, body.targetKind, String(body.targetId), body.reason, body.details, c.get('nowMs')).run();
  return c.json({ ok: true }, 201);
});
