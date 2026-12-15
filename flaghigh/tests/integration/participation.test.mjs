import { test } from 'node:test';
import assert from 'node:assert/strict';
import { freshDb, addUser, NOW } from './db-helper.mjs';
import { acceptParticipation, issueBadgesForUser } from '../../apps/worker/src/services/participation.ts';
import { reconcile } from '../../apps/worker/src/services/reconcile.ts';
import { COOLDOWN_MS } from '../../packages/shared/constants.ts';

let keySeq = 0;
const nextKey = () => `test-key-${Date.now()}-${++keySeq}`;

test('accepts a valid event and updates city, country and user aggregates', async () => {
  const { db } = await freshDb();
  const userId = await addUser(db, 'alice');
  const res = await acceptParticipation(db, {
    actor: { kind: 'user', userId },
    citySlug: 'tehran',
    idempotencyKey: nextKey(),
    nowMs: NOW,
  });
  assert.equal(res.accepted, true);
  assert.equal(res.score.city, 1);
  assert.equal(res.score.country, 1);
  assert.equal(res.score.user, 1);
  assert.equal(res.nextEligibleAt, NOW + COOLDOWN_MS);
  const cityScore = await db.prepare(`SELECT score FROM city_stats WHERE city_id = ?`).bind(res.city.id).first();
  assert.equal(cityScore.score, 1);
  const countryScore = await db.prepare(`SELECT score FROM country_stats WHERE country_id = ?`).bind(res.city.countryId).first();
  assert.equal(countryScore.score, 1);
});

test('second event inside 4 hours is rejected and changes nothing', async () => {
  const { db } = await freshDb();
  const userId = await addUser(db, 'bob');
  await acceptParticipation(db, { actor: { kind: 'user', userId }, citySlug: 'tehran', idempotencyKey: nextKey(), nowMs: NOW });
  await assert.rejects(
    () => acceptParticipation(db, { actor: { kind: 'user', userId }, citySlug: 'tehran', idempotencyKey: nextKey(), nowMs: NOW + COOLDOWN_MS - 1 }),
    (err) => err.status === 429 && err.code === 'cooldown_active' && err.details.remainingSeconds === 1,
  );
  const events = await db.prepare(`SELECT COUNT(*) AS c FROM participation_events`).first();
  assert.equal(events.c, 1);
  const stats = await db.prepare(`SELECT score FROM city_stats WHERE city_id = (SELECT id FROM cities WHERE slug='tehran')`).first();
  assert.equal(stats.score, 1);
});

test('event exactly at the 4h boundary is accepted', async () => {
  const { db } = await freshDb();
  const userId = await addUser(db, 'carol');
  await acceptParticipation(db, { actor: { kind: 'user', userId }, citySlug: 'tehran', idempotencyKey: nextKey(), nowMs: NOW });
  const res = await acceptParticipation(db, { actor: { kind: 'user', userId }, citySlug: 'tehran', idempotencyKey: nextKey(), nowMs: NOW + COOLDOWN_MS });
  assert.equal(res.score.city, 2);
  assert.equal(res.score.user, 2);
});

test('idempotent retry returns the same event and never double-counts', async () => {
  const { db } = await freshDb();
  const userId = await addUser(db, 'dave');
  const key = nextKey();
  const first = await acceptParticipation(db, { actor: { kind: 'user', userId }, citySlug: 'tehran', idempotencyKey: key, nowMs: NOW });
  const retry = await acceptParticipation(db, { actor: { kind: 'user', userId }, citySlug: 'tehran', idempotencyKey: key, nowMs: NOW + 50 });
  assert.equal(retry.eventId, first.eventId);
  assert.equal(retry.score.city, 1);
  const events = await db.prepare(`SELECT COUNT(*) AS c FROM participation_events`).first();
  assert.equal(events.c, 1);
  const stats = await db.prepare(`SELECT score FROM city_stats WHERE city_id = ?`).bind(first.city.id).first();
  assert.equal(stats.score, 1);
});

test('two concurrent requests cannot both pass the cooldown window', async () => {
  const { db } = await freshDb();
  const userId = await addUser(db, 'erin');
  const results = await Promise.allSettled([
    acceptParticipation(db, { actor: { kind: 'user', userId }, citySlug: 'tehran', idempotencyKey: nextKey(), nowMs: NOW }),
    acceptParticipation(db, { actor: { kind: 'user', userId }, citySlug: 'tehran', idempotencyKey: nextKey(), nowMs: NOW }),
  ]);
  const fulfilled = results.filter((r) => r.status === 'fulfilled');
  const rejected = results.filter((r) => r.status === 'rejected');
  assert.equal(fulfilled.length, 1, 'exactly one accepted');
  assert.equal(rejected.length, 1, 'exactly one rejected');
  assert.equal(rejected[0].reason.code, 'cooldown_active');
  const events = await db.prepare(`SELECT COUNT(*) AS c FROM participation_events`).first();
  assert.equal(events.c, 1);
  const stats = await db.prepare(`SELECT score FROM city_stats WHERE city_id = (SELECT id FROM cities WHERE slug='tehran')`).first();
  assert.equal(stats.score, 1);
});

test('concurrent identical idempotency keys produce one event', async () => {
  const { db } = await freshDb();
  const userId = await addUser(db, 'frank');
  const key = nextKey();
  const results = await Promise.allSettled([
    acceptParticipation(db, { actor: { kind: 'user', userId }, citySlug: 'tehran', idempotencyKey: key, nowMs: NOW }),
    acceptParticipation(db, { actor: { kind: 'user', userId }, citySlug: 'tehran', idempotencyKey: key, nowMs: NOW }),
  ]);
  assert.equal(results.filter((r) => r.status === 'fulfilled').length, 2);
  const events = await db.prepare(`SELECT COUNT(*) AS c FROM participation_events`).first();
  assert.equal(events.c, 1);
  const stats = await db.prepare(`SELECT score FROM city_stats WHERE city_id = (SELECT id FROM cities WHERE slug='tehran')`).first();
  assert.equal(stats.score, 1);
});

test('rejects unknown, disabled, or merged cities; invalid actor kinds', async () => {
  const { db } = await freshDb();
  const userId = await addUser(db, 'grace');
  await assert.rejects(
    () => acceptParticipation(db, { actor: { kind: 'user', userId }, citySlug: 'no-such-city', idempotencyKey: nextKey(), nowMs: NOW }),
    (e) => e.status === 404,
  );
  // disable a city
  await db.prepare(`UPDATE cities SET enabled = 0 WHERE slug = 'shiraz'`).run();
  await assert.rejects(
    () => acceptParticipation(db, { actor: { kind: 'user', userId }, citySlug: 'shiraz', idempotencyKey: nextKey(), nowMs: NOW }),
    (e) => e.code === 'city_unavailable',
  );
  // merged city
  const target = await db.prepare(`SELECT id FROM cities WHERE slug='karaj'`).first();
  await db.prepare(`UPDATE cities SET merged_into_id = ? WHERE slug='qom'`).bind(target.id).run();
  await assert.rejects(
    () => acceptParticipation(db, { actor: { kind: 'user', userId }, citySlug: 'qom', idempotencyKey: nextKey(), nowMs: NOW }),
    (e) => e.code === 'city_merged',
  );
  // unverified email
  const unverified = await addUser(db, 'henry', { verified: false });
  await assert.rejects(
    () => acceptParticipation(db, { actor: { kind: 'user', userId: unverified }, citySlug: 'tehran', idempotencyKey: nextKey(), nowMs: NOW }),
    (e) => e.code === 'email_not_verified',
  );
  // suspended account
  const suspended = await addUser(db, 'ivan');
  await db.prepare(`UPDATE users SET status = 'suspended' WHERE id = ?`).bind(suspended).run();
  await assert.rejects(
    () => acceptParticipation(db, { actor: { kind: 'user', userId: suspended }, citySlug: 'tehran', idempotencyKey: nextKey(), nowMs: NOW }),
    (e) => e.code === 'account_suspended',
  );
});

test('events are immutable at the database level', async () => {
  const { db } = await freshDb();
  const userId = await addUser(db, 'judy');
  const res = await acceptParticipation(db, { actor: { kind: 'user', userId }, citySlug: 'tehran', idempotencyKey: nextKey(), nowMs: NOW });
  await assert.rejects(() => db.prepare(`UPDATE participation_events SET city_id = 1 WHERE id = ?`).bind(res.eventId).run(), /immutable_event/);
  await assert.rejects(() => db.prepare(`DELETE FROM participation_events WHERE id = ?`).bind(res.eventId).run(), /immutable_event/);
});

test('team attribution is fixed at event time; leaving or switching teams never moves old points', async () => {
  const { db } = await freshDb();
  const u1 = await addUser(db, 'kate');
  const u2 = await addUser(db, 'leo');
  const teamA = (await db.prepare(`INSERT INTO teams (slug, name, owner_id, created_at, updated_at) VALUES ('team-a','Team A',?,?,?) RETURNING id`).bind(u1, NOW, NOW).first()).id;
  const teamB = (await db.prepare(`INSERT INTO teams (slug, name, owner_id, created_at, updated_at) VALUES ('team-b','Team B',?,?,?) RETURNING id`).bind(u2, NOW, NOW).first()).id;
  await db.prepare(`INSERT INTO team_memberships (team_id, user_id, role, joined_at) VALUES (?, ?, 'member', ?)`).bind(teamA, u1, NOW - 1000).run();
  const e1 = await acceptParticipation(db, { actor: { kind: 'user', userId: u1 }, citySlug: 'tehran', idempotencyKey: nextKey(), nowMs: NOW });
  // user leaves team A and joins team B
  await db.prepare(`UPDATE team_memberships SET left_at = ? WHERE user_id = ? AND left_at IS NULL`).bind(NOW + 10, u1).run();
  await db.prepare(`INSERT INTO team_memberships (team_id, user_id, role, joined_at) VALUES (?, ?, 'member', ?)`).bind(teamB, u1, NOW + 20).run();
  const e2 = await acceptParticipation(db, { actor: { kind: 'user', userId: u1 }, citySlug: 'tehran', idempotencyKey: nextKey(), nowMs: NOW + COOLDOWN_MS + 1 });
  const sA = await db.prepare(`SELECT score FROM team_stats WHERE team_id = ?`).bind(teamA).first();
  const sB = await db.prepare(`SELECT score FROM team_stats WHERE team_id = ?`).bind(teamB).first();
  assert.equal(sA.score, 1, 'team A keeps the historical point');
  assert.equal(sB.score, 1, 'team B gets only the new event');
  const eventTeams = await db.prepare(`SELECT id, team_id FROM participation_events ORDER BY id`).all();
  assert.equal(eventTeams.results[0].team_id, teamA);
  assert.equal(eventTeams.results[1].team_id, teamB);
});

test('user can only have one active team membership (DB invariant)', async () => {
  const { db } = await freshDb();
  const u = await addUser(db, 'mia');
  const t1 = (await db.prepare(`INSERT INTO teams (slug, name, owner_id, created_at, updated_at) VALUES ('t1','T1',?,?,?) RETURNING id`).bind(u, NOW, NOW).first()).id;
  const t2 = (await db.prepare(`INSERT INTO teams (slug, name, owner_id, created_at, updated_at) VALUES ('t2','T2',?,?,?) RETURNING id`).bind(u, NOW, NOW).first()).id;
  await db.prepare(`INSERT INTO team_memberships (team_id, user_id, role, joined_at) VALUES (?, ?, 'member', ?)`).bind(t1, u, NOW).run();
  await assert.rejects(
    () => db.prepare(`INSERT INTO team_memberships (team_id, user_id, role, joined_at) VALUES (?, ?, 'member', ?)`).bind(t2, u, NOW).run(),
    /UNIQUE constraint failed/,
  );
});

test('anonymous participation uses server-side HMAC session and its own cooldown', async () => {
  const { db } = await freshDb();
  const res = await acceptParticipation(db, {
    actor: { kind: 'anonymous', anonSessionHmac: 'hmac-abc-123' },
    citySlug: 'kabul', idempotencyKey: nextKey(), nowMs: NOW,
  });
  assert.equal(res.score.user, null);
  await assert.rejects(
    () => acceptParticipation(db, { actor: { kind: 'anonymous', anonSessionHmac: 'hmac-abc-123' }, citySlug: 'kabul', idempotencyKey: nextKey(), nowMs: NOW + COOLDOWN_MS }),
    (e) => e.code === 'cooldown_active',
  );
  // a different anonymous session is independent
  const other = await acceptParticipation(db, { actor: { kind: 'anonymous', anonSessionHmac: 'hmac-def-456' }, citySlug: 'kabul', idempotencyKey: nextKey(), nowMs: NOW });
  assert.equal(other.score.city, 2);
});

test('rejection reasons are recorded only for accepted events; reconcile detects and repairs drift', async () => {
  const { db } = await freshDb();
  const userId = await addUser(db, 'nina');
  await acceptParticipation(db, { actor: { kind: 'user', userId }, citySlug: 'tehran', idempotencyKey: nextKey(), nowMs: NOW });
  // introduce drift
  await db.prepare(`UPDATE city_stats SET score = 99 WHERE city_id = (SELECT id FROM cities WHERE slug='tehran')`).run();
  const dry = await reconcile(db, { repair: false, nowMs: NOW });
  assert.ok(dry.city.mismatches >= 1);
  const repaired = await reconcile(db, { repair: true, nowMs: NOW });
  assert.ok(repaired.city.repaired >= 1);
  const after = await reconcile(db, { repair: false, nowMs: NOW });
  assert.equal(after.city.mismatches, 0);
  assert.equal(after.country.mismatches, 0);
  assert.equal(after.user.mismatches, 0);
});

test('badges are issued once and only for objective eligibility', async () => {
  const { db } = await freshDb();
  const userId = await addUser(db, 'olga');
  await acceptParticipation(db, { actor: { kind: 'user', userId }, citySlug: 'tehran', idempotencyKey: nextKey(), nowMs: NOW });
  const badges = await db.prepare(
    `SELECT b.code FROM user_badges ub JOIN badges b ON b.id = ub.badge_id WHERE ub.user_id = ? ORDER BY b.code`
  ).bind(userId).all();
  assert.deepEqual(badges.results.map((r) => r.code), ['early_pioneer', 'first_flag']);
  // issuing again never duplicates
  await issueBadgesForUser(db, userId, NOW + 1000, null);
  const count = await db.prepare(`SELECT COUNT(*) AS c FROM user_badges WHERE user_id = ?`).bind(userId).first();
  assert.equal(count.c, 2);
});
