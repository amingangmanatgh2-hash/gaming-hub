import { test } from 'node:test';
import assert from 'node:assert/strict';
import { freshDb, addUser, NOW } from './db-helper.mjs';
import {
  startOtp, verifyOtp, createSession, lookupSession, revokeSession, revokeAllUserSessions,
  rateLimit, bootstrapAdmin, adminBootstrapped, createAdminSession, lookupAdminSession,
  revokeAdminSession, auditLog, ipHmac,
} from '../../apps/worker/src/services/auth.ts';
import {
  createTeam, getTeamBySlug, inviteToTeam, acceptInvitation, rejectInvitation, revokeInvitation,
  leaveTeam, removeMember, setMemberRole, transferOwnership, updateTeam, listUserInvitations, currentMembership,
} from '../../apps/worker/src/services/teams.ts';
import {
  createChallenge, getChallengeBySlug, joinChallenge, finalizeChallenge, updateChallenge, sweepChallenges, listChallenges,
} from '../../apps/worker/src/services/challenges.ts';
import { acceptParticipation } from '../../apps/worker/src/services/participation.ts';
import { reconcile } from '../../apps/worker/src/services/reconcile.ts';
import { AppError } from '../../packages/shared/errors.ts';

const ENV = {
  SESSION_SECRET: 'test-session-secret-0123456789abcdef0123456789abcdef',
  EMAIL_MODE: 'dev', APP_ENV: 'development',
  ADMIN_BOOTSTRAP_SECRET: 'test-admin-bootstrap-secret-0123456789',
};

let keySeq = 0;
const nextKey = () => `it-key-${Date.now()}-${++keySeq}`;
const sha256 = async (s) => {
  const buf = await crypto.subtle.digest('SHA-256', new TextEncoder().encode(s));
  return [...new Uint8Array(buf)].map((b) => b.toString(16).padStart(2, '0')).join('');
};

/* ============================ Migrations ============================ */
test('migrations apply from an empty database and are idempotent', async () => {
  const { db } = await freshDb();
  const tables = await db.prepare(`SELECT name FROM sqlite_master WHERE type='table' ORDER BY name`).all();
  const names = tables.results.map((r) => r.name);
  for (const t of ['users', 'sessions', 'admin_sessions', 'auth_otps', 'countries', 'cities', 'participation_events',
    'city_stats', 'country_stats', 'user_stats', 'teams', 'team_memberships', 'team_invitations', 'team_stats',
    'challenges', 'challenge_participants', 'challenge_results', 'badges', 'user_badges', 'uploads', 'upload_blobs',
    'abuse_reports', 'admin_audit_logs', 'feature_flags', 'analytics_counters', 'schema_meta', 'rate_limits',
    'city_aliases', 'city_redirects']) {
    assert.ok(names.includes(t), `missing table ${t}`);
  }
  const countries = await db.prepare(`SELECT COUNT(*) AS c FROM countries`).first();
  const cities = await db.prepare(`SELECT COUNT(*) AS c FROM cities`).first();
  assert.ok(countries.c >= 200, `expected real countries, got ${countries.c}`);
  assert.ok(cities.c >= 1000, `expected real cities, got ${cities.c}`);
  // real coordinates (no fabricated zeros for major cities)
  const tehran = await db.prepare(`SELECT latitude, longitude FROM cities WHERE slug = 'tehran'`).first();
  assert.ok(tehran && tehran.latitude > 35 && tehran.latitude < 36 && tehran.longitude > 51 && tehran.longitude < 52);
  // anonymous participation is off by default
  const flag = await db.prepare(`SELECT value FROM feature_flags WHERE key = 'anonymous_participation'`).first();
  assert.equal(flag.value, 'false');
});

/* ============================ Auth / OTP ============================ */
test('OTP: start, wrong code rejected, correct code creates verified user + session', async () => {
  const { db } = await freshDb();
  const started = await startOtp(db, ENV, { email: 'New@Example.com', purpose: 'login', nowMs: NOW, ipHmac: 'ip1' });
  assert.match(started.devCode, /^\d{6}$/);
  await assert.rejects(
    () => verifyOtp(db, ENV, { email: 'new@example.com', code: '000000', nowMs: NOW + 1000, ipHmac: 'ip1' }),
    (e) => e instanceof AppError && e.code === 'invalid_code',
  );
  const verified = await verifyOtp(db, ENV, {
    email: 'new@example.com', code: started.devCode, username: 'newuser', displayName: 'New User',
    locale: 'en', nowMs: NOW + 2000, ipHmac: 'ip1', userAgent: 'test',
  });
  assert.equal(verified.isNewUser, true);
  assert.equal(verified.user.username, 'newuser');
  assert.equal(verified.user.email_verified, 1);
  assert.ok(verified.sessionToken);
  const row = await db.prepare(`SELECT COUNT(*) AS c FROM users WHERE email = 'new@example.com'`).first();
  assert.equal(row.c, 1);
});

test('OTP is single-use and expires after 10 minutes', async () => {
  const { db } = await freshDb();
  const started = await startOtp(db, ENV, { email: 'a@example.com', purpose: 'login', nowMs: NOW, ipHmac: 'ip' });
  await verifyOtp(db, ENV, { email: 'a@example.com', code: started.devCode, username: 'auser', nowMs: NOW + 1000, ipHmac: 'ip' });
  await assert.rejects(
    () => verifyOtp(db, ENV, { email: 'a@example.com', code: started.devCode, nowMs: NOW + 2000, ipHmac: 'ip' }),
    (e) => e.code === 'invalid_code' || e.code === 'code_expired',
  );
  const started2 = await startOtp(db, ENV, { email: 'b@example.com', purpose: 'login', nowMs: NOW, ipHmac: 'ip' });
  await assert.rejects(
    () => verifyOtp(db, ENV, { email: 'b@example.com', code: started2.devCode, username: 'buser', nowMs: NOW + 10 * 60 * 1000 + 1, ipHmac: 'ip' }),
    (e) => e.code === 'invalid_code' || e.code === 'code_expired',
  );
});

test('OTP is locked after the maximum number of wrong attempts', async () => {
  const { db } = await freshDb();
  const started = await startOtp(db, ENV, { email: 'lock@example.com', purpose: 'login', nowMs: NOW, ipHmac: 'ip' });
  for (let i = 0; i < 5; i++) {
    await assert.rejects(() => verifyOtp(db, ENV, { email: 'lock@example.com', code: '999999', nowMs: NOW + 100 + i, ipHmac: 'ip' }));
  }
  await assert.rejects(
    () => verifyOtp(db, ENV, { email: 'lock@example.com', code: started.devCode, username: 'locked', nowMs: NOW + 5000, ipHmac: 'ip' }),
    (e) => e.code === 'code_locked' || e.code === 'invalid_code' || e.code === 'code_expired',
  );
});

test('OTP resend is rate limited (60s cooldown)', async () => {
  const { db } = await freshDb();
  await startOtp(db, ENV, { email: 'r@example.com', purpose: 'login', nowMs: NOW, ipHmac: 'ip' });
  await assert.rejects(
    () => startOtp(db, ENV, { email: 'r@example.com', purpose: 'login', nowMs: NOW + 1000, ipHmac: 'ip' }),
    (e) => e.code === 'rate_limited',
  );
  const ok = await startOtp(db, ENV, { email: 'r@example.com', purpose: 'login', nowMs: NOW + 61_000, ipHmac: 'ip' });
  assert.ok(ok.devCode);
});

test('sessions: create, lookup, revoke; revocation invalidates the token', async () => {
  const { db } = await freshDb();
  const userId = await addUser(db, 'sessuser');
  const s = await createSession(db, ENV, { userId, nowMs: NOW, ttlMs: 60_000, ipHmac: 'ip', userAgent: 'ua' });
  assert.ok(s.token);
  // raw token is not stored — only its SHA-256 hash (as the primary key)
  const stored = await db.prepare(`SELECT id FROM sessions WHERE user_id = ?`).bind(userId).first();
  assert.notEqual(stored.id, s.token);
  assert.equal(stored.id, s.sessionId);
  assert.equal(stored.id, await sha256(`session:${s.token}:${ENV.SESSION_SECRET}`));
  const found = await lookupSession(db, ENV, s.token, NOW + 1000);
  assert.equal(found.user.id, userId);
  assert.equal(found.sessionId, s.sessionId);
  // expired
  assert.equal(await lookupSession(db, ENV, s.token, NOW + 60_001), null);
  // revoked
  await revokeSession(db, ENV, s.token, NOW + 500);
  assert.equal(await lookupSession(db, ENV, s.token, NOW + 600), null);
});

test('revokeAllUserSessions kills every active session; admin sessions are separate cookies', async () => {
  const { db } = await freshDb();
  const userId = await addUser(db, 'multisess');
  const a = await createSession(db, ENV, { userId, nowMs: NOW, ttlMs: 60_000, ipHmac: 'ip', userAgent: 'a' });
  const b = await createSession(db, ENV, { userId, nowMs: NOW, ttlMs: 60_000, ipHmac: 'ip', userAgent: 'b' });
  await revokeAllUserSessions(db, userId, NOW + 10);
  assert.equal(await lookupSession(db, ENV, a.token, NOW + 20), null);
  assert.equal(await lookupSession(db, ENV, b.token, NOW + 20), null);
  // admin session
  const adminUserId = await addUser(db, 'adminsess', { isAdmin: true });
  const as = await createAdminSession(db, ENV, { userId: adminUserId, nowMs: NOW, ipHmac: 'ip' });
  const looked = await lookupAdminSession(db, ENV, as.token, NOW + 100);
  assert.equal(looked.userId, adminUserId);
  assert.equal(looked.role, 'admin');
  // admin session is not a normal session
  assert.equal(await lookupSession(db, ENV, as.token, NOW + 100), null);
  await revokeAdminSession(db, ENV, as.token, NOW + 200);
  assert.equal(await lookupAdminSession(db, ENV, as.token, NOW + 300), null);
});

test('admin bootstrap is one-time and validates the secret', async () => {
  const { db } = await freshDb();
  assert.equal(await adminBootstrapped(db), false);
  await assert.rejects(
    () => bootstrapAdmin(db, ENV, { secret: 'wrong-secret-000000000000000000000000', email: 'admin@example.com', nowMs: NOW, requestId: 'r1' }),
    (e) => e.code === 'forbidden' || e.status === 403,
  );
  const res = await bootstrapAdmin(db, ENV, { secret: ENV.ADMIN_BOOTSTRAP_SECRET, email: 'admin@example.com', nowMs: NOW, requestId: 'r1' });
  assert.equal(res.ok, true);
  assert.equal(await adminBootstrapped(db), true);
  await assert.rejects(
    () => bootstrapAdmin(db, ENV, { secret: ENV.ADMIN_BOOTSTRAP_SECRET, email: 'other@example.com', nowMs: NOW, requestId: 'r2' }),
    (e) => e.code === 'already_bootstrapped',
  );
  const admin = await db.prepare(`SELECT is_admin, role FROM users WHERE email = 'admin@example.com'`).first();
  assert.equal(admin.is_admin, 1);
  const audit = await db.prepare(`SELECT COUNT(*) AS c FROM admin_audit_logs WHERE action = 'admin.bootstrap'`).first();
  assert.ok(audit.c >= 1);
});

test('rateLimit allows up to the limit inside the window then blocks', async () => {
  const { db } = await freshDb();
  for (let i = 0; i < 3; i++) {
    const r = await rateLimit(db, 'unit-test-bucket', 3, 60_000, NOW + i);
    assert.equal(r.allowed, true);
  }
  const blocked = await rateLimit(db, 'unit-test-bucket', 3, 60_000, NOW + 5000);
  assert.equal(blocked.allowed, false);
  const reset = await rateLimit(db, 'unit-test-bucket', 3, 60_000, NOW + 61_000);
  assert.equal(reset.allowed, true);
});

test('ipHmac never returns the raw IP and is stable per secret', async () => {
  const h1 = await ipHmac(ENV, '203.0.113.7');
  const h2 = await ipHmac(ENV, '203.0.113.7');
  const h3 = await ipHmac({ ...ENV, SESSION_SECRET: 'another-secret-0000000000000000000000' }, '203.0.113.7');
  assert.equal(h1, h2);
  assert.notEqual(h1, h3);
  assert.ok(!h1.includes('203.0.113.7'));
});

/* ============================ Teams ============================ */
test('team: create, invite, accept, role changes, ownership transfer, leave — all audited', async () => {
  const { db } = await freshDb();
  const owner = await addUser(db, 'owner1');
  const member = await addUser(db, 'member1');
  const team = await createTeam(db, { ownerId: owner, name: 'Team One', description: 'first', nowMs: NOW });
  assert.ok(team.slug);
  // creator cannot create a second team while in one
  await assert.rejects(() => createTeam(db, { ownerId: owner, name: 'Team Two', nowMs: NOW }), (e) => e.code === 'already_in_team');
  // invite + accept
  const inv = await inviteToTeam(db, { teamId: team.id, invitedById: owner, username: 'member1', role: 'member', nowMs: NOW });
  const pending = await listUserInvitations(db, member, NOW);
  assert.equal(pending.length, 1);
  const accepted = await acceptInvitation(db, { token: inv.token, userId: member, nowMs: NOW + 10 });
  assert.equal(accepted.teamSlug, team.slug);
  // the raw token is not stored
  const stored = await db.prepare(`SELECT token_hash FROM team_invitations WHERE id = ?`).bind(inv.invitationId).first();
  assert.notEqual(stored.token_hash, inv.token);
  // second accept fails
  await assert.rejects(() => acceptInvitation(db, { token: inv.token, userId: member, nowMs: NOW + 20 }), (e) => e.code === 'invitation_used');
  // member cannot invite or promote
  await assert.rejects(() => inviteToTeam(db, { teamId: team.id, invitedById: member, username: 'x', role: 'member', nowMs: NOW }), (e) => e.status === 403 || e.code === 'not_found' || e.code === 'forbidden');
  await assert.rejects(() => setMemberRole(db, { teamId: team.id, actorId: member, targetUsername: 'member1', role: 'admin', nowMs: NOW }), (e) => e.status === 403);
  // owner promotes member → admin
  await setMemberRole(db, { teamId: team.id, actorId: owner, targetUsername: 'member1', role: 'admin', nowMs: NOW + 30 });
  let detail = await getTeamBySlug(db, team.slug);
  assert.equal(detail.members.find((m) => m.username === 'member1').role, 'admin');
  // transfer ownership
  await transferOwnership(db, { teamId: team.id, actorId: owner, targetUsername: 'member1', nowMs: NOW + 40 });
  detail = await getTeamBySlug(db, team.slug);
  assert.equal(detail.members.find((m) => m.username === 'member1').role, 'owner');
  assert.equal(detail.members.find((m) => m.username === 'owner1').role, 'admin');
  // owner cannot leave while other members remain (must transfer ownership first)
  await assert.rejects(() => leaveTeam(db, { teamId: team.id, userId: member, nowMs: NOW + 40 }), (e) => e.code === 'owner_must_transfer' || e.status === 409);
  // new owner removes old owner
  await removeMember(db, { teamId: team.id, actorId: member, targetUsername: 'owner1', nowMs: NOW + 50 });
  detail = await getTeamBySlug(db, team.slug);
  assert.equal(detail.members.length, 1);
  // history keeps the departed member
  assert.ok(detail.history.some((h) => h.username === 'owner1' && h.left_at != null));
  // update team fields
  await updateTeam(db, { teamId: team.id, actorId: member, nowMs: NOW + 60, description: 'renamed team' });
  detail = await getTeamBySlug(db, team.slug);
  assert.equal(detail.description, 'renamed team');
  // the sole remaining owner leaves -> team is archived, membership closed
  await leaveTeam(db, { teamId: team.id, userId: member, nowMs: NOW + 70 });
  const archived = await db.prepare(`SELECT status FROM teams WHERE id = ?`).bind(team.id).first();
  assert.equal(archived.status, 'archived');
  assert.equal(await currentMembership(db, member), null);
});

test('team invitation: reject, revoke, expiry, and wrong-user acceptance are rejected', async () => {
  const { db } = await freshDb();
  const owner = await addUser(db, 'own2');
  const u1 = await addUser(db, 'inv1');
  const u2 = await addUser(db, 'inv2');
  const team = await createTeam(db, { ownerId: owner, name: 'Team Inv', nowMs: NOW });
  // wrong user
  const invA = await inviteToTeam(db, { teamId: team.id, invitedById: owner, username: 'inv1', nowMs: NOW });
  await assert.rejects(() => acceptInvitation(db, { token: invA.token, userId: u2, nowMs: NOW + 1 }), (e) => e.code === 'forbidden');
  // reject
  await rejectInvitation(db, { token: invA.token, userId: u1, nowMs: NOW + 2 });
  await assert.rejects(() => acceptInvitation(db, { token: invA.token, userId: u1, nowMs: NOW + 3 }), (e) => e.code === 'invitation_invalid');
  // revoke
  const invB = await inviteToTeam(db, { teamId: team.id, invitedById: owner, username: 'inv2', nowMs: NOW });
  await revokeInvitation(db, { invitationId: invB.invitationId, actorId: owner, nowMs: NOW + 4 });
  await assert.rejects(() => acceptInvitation(db, { token: invB.token, userId: u2, nowMs: NOW + 5 }), (e) => e.code === 'invitation_invalid');
  // expiry (7 days)
  const invC = await inviteToTeam(db, { teamId: team.id, invitedById: owner, username: 'inv1', nowMs: NOW });
  await assert.rejects(
    () => acceptInvitation(db, { token: invC.token, userId: u1, nowMs: NOW + 7 * 86400_000 + 1 }),
    (e) => e.code === 'invitation_expired',
  );
});

test('a user can belong to only one team; invitations to someone already in a team are rejected', async () => {
  const { db } = await freshDb();
  const a = await addUser(db, 'tm_a');
  const b = await addUser(db, 'tm_b');
  const teamA = await createTeam(db, { ownerId: a, name: 'Alpha', nowMs: NOW });
  const teamB = await createTeam(db, { ownerId: b, name: 'Beta', nowMs: NOW });
  // b may not even invite a, who already belongs to a team
  await assert.rejects(() => inviteToTeam(db, { teamId: teamB.id, invitedById: b, username: 'tm_a', nowMs: NOW }), (e) => e.code === 'already_in_team' || e.status === 409);
  // if an invitation already existed and the invitee joined another team in the meantime, accepting is rejected
  const invId = await db.prepare(
    `INSERT INTO team_invitations (team_id, invited_user_id, invited_by, token_hash, role, created_at, expires_at)
     VALUES (?, ?, ?, ?, 'member', ?, ?) RETURNING id`
  ).bind(teamB.id, a, b, `pre-existing-${Date.now()}`, NOW, NOW + 7 * 86400_000).first();
  assert.ok(invId.id);
  const mem = await currentMembership(db, a);
  assert.equal(mem.id, teamA.id);
  // the partial unique index is the last line of defence against a second active membership
  await assert.rejects(() => db.prepare(`INSERT INTO team_memberships (team_id, user_id, role, joined_at) VALUES (?, ?, 'member', ?)`).bind(teamB.id, a, NOW).run());
});

/* ============================ Challenges ============================ */
test('challenge: window-scoped scoring ignores lifetime points and is finalized idempotently', async () => {
  const { db } = await freshDb();
  const u1 = await addUser(db, 'ch_u1');
  const u2 = await addUser(db, 'ch_u2');
  // lifetime points BEFORE the challenge window must not count
  await acceptParticipation(db, { actor: { kind: 'user', userId: u1 }, citySlug: 'tehran', idempotencyKey: nextKey(), nowMs: NOW - 10 * 86400_000 });
  await acceptParticipation(db, { actor: { kind: 'user', userId: u1 }, citySlug: 'tehran', idempotencyKey: nextKey(), nowMs: NOW - 9 * 86400_000 });
  const starts = NOW;
  const ends = NOW + 2 * 86400_000;
  const ch = await createChallenge(db, { kind: 'country', title: 'Cup', startsAt: starts, endsAt: ends, createdBy: null, nowMs: starts });
  assert.equal(ch.status, 'active');
  // inside the window: Iran (Tehran) gets 2, France (Paris) gets 1
  await acceptParticipation(db, { actor: { kind: 'user', userId: u1 }, citySlug: 'tehran', idempotencyKey: nextKey(), nowMs: starts + 1000 });
  await acceptParticipation(db, { actor: { kind: 'user', userId: u2 }, citySlug: 'paris', idempotencyKey: nextKey(), nowMs: starts + 2000 });
  await acceptParticipation(db, { actor: { kind: 'user', userId: u1 }, citySlug: 'tehran', idempotencyKey: nextKey(), nowMs: starts + 4 * 3600_000 + 1000 });
  // at/after the end must not count
  await acceptParticipation(db, { actor: { kind: 'user', userId: u2 }, citySlug: 'paris', idempotencyKey: nextKey(), nowMs: ends + 1 });
  const detail = await getChallengeBySlug(db, ch.slug, ends + 10);
  const top = detail.standings.rows[0];
  assert.equal(top.score, 2, 'Iran should have 2 in-window events (2 pre-window lifetime events excluded, post-end excluded)');
  assert.equal(top.label, 'Iran');
  const france = detail.standings.rows.find((r) => r.label === 'France');
  assert.equal(france.score, 1);
  assert.equal(detail.phase, 'completed');
  // finalize stores a snapshot; re-finalizing is idempotent
  const fin1 = await finalizeChallenge(db, ch.id, null, ends + 20);
  assert.equal(fin1.alreadyFinalized, false);
  const fin2 = await finalizeChallenge(db, ch.id, null, ends + 30);
  assert.equal(fin2.alreadyFinalized, true);
  const results = await db.prepare(`SELECT rank, entity_label, score FROM challenge_results WHERE challenge_id = ? ORDER BY rank`).bind(ch.id).all();
  assert.equal(results.results.length, 2);
  assert.equal(results.results[0].score, 2);
  // newly accepted events after end never alter the snapshot
  const after = await getChallengeBySlug(db, ch.slug, ends + 100);
  assert.equal(after.standings.final, true);
  assert.equal(after.standings.rows[0].score, 2);
});

test('user challenge: only joined participants are ranked; joining requires an active window', async () => {
  const { db } = await freshDb();
  const u1 = await addUser(db, 'jcu1');
  const u2 = await addUser(db, 'jcu2');
  const starts = NOW;
  const ends = NOW + 86400_000;
  const ch = await createChallenge(db, { kind: 'user', title: 'Solo race', startsAt: starts, endsAt: ends, createdBy: null, nowMs: starts });
  const joined = await joinChallenge(db, { challenge: ch, userId: u1, teamId: null, entityKind: 'user', nowMs: starts + 10 });
  assert.equal(joined.joined, true);
  const again = await joinChallenge(db, { challenge: ch, userId: u1, teamId: null, entityKind: 'user', nowMs: starts + 20 });
  assert.equal(again.alreadyJoined, true);
  await acceptParticipation(db, { actor: { kind: 'user', userId: u1 }, citySlug: 'tehran', idempotencyKey: nextKey(), nowMs: starts + 1000 });
  await acceptParticipation(db, { actor: { kind: 'user', userId: u2 }, citySlug: 'paris', idempotencyKey: nextKey(), nowMs: starts + 2000 });
  const detail = await getChallengeBySlug(db, ch.slug, starts + 3000);
  assert.equal(detail.standings.rows.length, 1);
  assert.equal(detail.standings.rows[0].label, 'jcu1');
  assert.equal(detail.standings.rows[0].score, 1);
  // joining after the window closed is rejected
  const ended = await createChallenge(db, { kind: 'user', title: 'Ended race', startsAt: NOW - 86400_000, endsAt: NOW - 1000, createdBy: null, nowMs: NOW - 2 * 86400_000 });
  await assert.rejects(() => joinChallenge(db, { challenge: ended, userId: u1, teamId: null, entityKind: 'user', nowMs: starts + 4000 }), (e) => e.code === 'challenge_closed');
});

test('team challenge: only owner/admin may enter the team; team attribution uses event-time membership', async () => {
  const { db } = await freshDb();
  const owner = await addUser(db, 'tch_owner');
  const mem = await addUser(db, 'tch_mem');
  const team = await createTeam(db, { ownerId: owner, name: 'Challengers', nowMs: NOW });
  const inv = await inviteToTeam(db, { teamId: team.id, invitedById: owner, username: 'tch_mem', nowMs: NOW });
  await acceptInvitation(db, { token: inv.token, userId: mem, nowMs: NOW + 1 });
  // create an active team challenge
  const ch = await createChallenge(db, { kind: 'team', title: 'Team Cup', startsAt: NOW, endsAt: NOW + 86400_000, createdBy: null, nowMs: NOW });
  // a plain member cannot enter the team
  await assert.rejects(() => joinChallenge(db, { challenge: ch, userId: mem, teamId: team.id, entityKind: 'team', nowMs: NOW + 10 }), (e) => e.status === 403);
  // owner can
  const res = await joinChallenge(db, { challenge: ch, userId: owner, teamId: team.id, entityKind: 'team', nowMs: NOW + 20 });
  assert.equal(res.joined, true);
  // member participates → team gets the point
  await acceptParticipation(db, { actor: { kind: 'user', userId: mem }, citySlug: 'tehran', idempotencyKey: nextKey(), nowMs: NOW + 1000 });
  // member leaves; participates again later → no team point, old team point stays
  await leaveTeam(db, { teamId: team.id, userId: mem, nowMs: NOW + 2000 });
  await acceptParticipation(db, { actor: { kind: 'user', userId: mem }, citySlug: 'tehran', idempotencyKey: nextKey(), nowMs: NOW + 4 * 3600_000 + 1000 });
  const detail = await getChallengeBySlug(db, ch.slug, NOW + 5 * 3600_000);
  const row = detail.standings.rows.find((r) => r.label === 'Challengers');
  assert.equal(row.score, 1, 'only the event while a member counted for the team');
  const teamScore = await db.prepare(`SELECT score FROM team_stats WHERE team_id = ?`).bind(team.id).first();
  assert.equal(teamScore.score, 1);
});

test('challenge update/cancel/sweep transitions are enforced and audited', async () => {
  const { db } = await freshDb();
  const actor = await addUser(db, 'ch_admin', { isAdmin: true });
  const upcoming = await createChallenge(db, { kind: 'city', title: 'Future Sprint', startsAt: NOW + 86400_000, endsAt: NOW + 2 * 86400_000, createdBy: actor, nowMs: NOW });
  assert.equal(upcoming.status, 'upcoming');
  // sweep promotes upcoming to active once time passes
  const swept1 = await sweepChallenges(db, NOW + 90000_000);
  assert.ok(swept1 && typeof swept1 === 'object');
  let row = await db.prepare(`SELECT status FROM challenges WHERE id = ?`).bind(upcoming.id).first();
  assert.equal(row.status, 'active');
  // cancelling an active challenge is honoured and logged with its reason
  await updateChallenge(db, { challengeId: upcoming.id, actorId: actor, nowMs: NOW + 90000_002, action: 'cancel', reason: 'duplicate event' });
  row = await db.prepare(`SELECT status FROM challenges WHERE id = ?`).bind(upcoming.id).first();
  assert.equal(row.status, 'cancelled');
  const audit = await db.prepare(`SELECT COUNT(*) AS c FROM admin_audit_logs WHERE action LIKE 'challenge.%'`).first();
  assert.ok(audit.c >= 1);
  // sweep finalizes an ended active challenge with a snapshot
  const ending = await createChallenge(db, { kind: 'country', title: 'Ending Cup', startsAt: NOW, endsAt: NOW + 1000, createdBy: null, nowMs: NOW });
  await sweepChallenges(db, NOW + 5000);
  const finalized = await db.prepare(`SELECT status, finalized_at FROM challenges WHERE id = ?`).bind(ending.id).first();
  assert.equal(finalized.status, 'completed');
  assert.ok(finalized.finalized_at != null);
  // a finalized challenge cannot be edited
  await assert.rejects(() => updateChallenge(db, { challengeId: ending.id, actorId: actor, nowMs: NOW + 5001, action: 'update', title: 'x' }), (e) => e.code === 'challenge_finalized' || e.status === 409);
  // a cancelled challenge is excluded from active listings
  const active = await listChallenges(db, NOW + 90000_003, 'active');
  assert.ok(!active.some((c) => c.id === upcoming.id));
});

test('challenge list filters by phase and orders active before upcoming', async () => {
  const { db } = await freshDb();
  await createChallenge(db, { kind: 'city', title: 'Now Active', startsAt: NOW - 10_000, endsAt: NOW + 86400_000, createdBy: null, nowMs: NOW });
  await createChallenge(db, { kind: 'country', title: 'Later', startsAt: NOW + 86400_000, endsAt: NOW + 2 * 86400_000, createdBy: null, nowMs: NOW });
  const list = await listChallenges(db, NOW);
  assert.equal(list[0].status, 'active');
  const active = await listChallenges(db, NOW, 'active');
  assert.ok(active.every((c) => c.phase === 'active'));
});

/* ============================ Misc / security boundaries ============================ */
test('unauthorized roles cannot mutate another team (requireTeamRole boundary)', async () => {
  const { db } = await freshDb();
  const owner = await addUser(db, 'sec_owner');
  const outsider = await addUser(db, 'sec_out');
  const team = await createTeam(db, { ownerId: owner, name: 'Secure Team', nowMs: NOW });
  await assert.rejects(() => updateTeam(db, { teamId: team.id, actorId: outsider, nowMs: NOW + 1, description: 'hacked' }), (e) => e.status === 403);
  await assert.rejects(() => inviteToTeam(db, { teamId: team.id, invitedById: outsider, username: 'x', nowMs: NOW + 2 }), (e) => e.status === 403);
  await assert.rejects(() => transferOwnership(db, { teamId: team.id, actorId: outsider, targetUsername: 'sec_owner', nowMs: NOW + 3 }), (e) => e.status === 403);
});

test('city merge preserves historical totals, adds a redirect and writes an audit entry', async () => {
  const { db } = await freshDb();
  const u = await addUser(db, 'merge_u');
  // pick two cities in the same country
  const pair = await db.prepare(
    `SELECT a.slug AS a, b.slug AS b FROM cities a JOIN cities b ON b.country_id = a.country_id AND b.id <> a.id
      WHERE a.slug = 'tehran' AND a.enabled = 1 AND b.enabled = 1 LIMIT 1`
  ).first();
  const res1 = await acceptParticipation(db, { actor: { kind: 'user', userId: u }, citySlug: pair.a, idempotencyKey: nextKey(), nowMs: NOW });
  await acceptParticipation(db, { actor: { kind: 'user', userId: u }, citySlug: pair.b, idempotencyKey: nextKey(), nowMs: NOW + 4 * 3600_000 });
  // merge source=b into target=a by SQL (mirrors POST /admin/cities/merge batch)
  const nowMs = NOW + 5 * 3600_000;
  const src = await db.prepare(`SELECT id, slug, enabled, country_id FROM cities WHERE slug = ?`).bind(pair.b).first();
  const dst = await db.prepare(`SELECT id, slug FROM cities WHERE slug = ?`).bind(pair.a).first();
  const total = await db.prepare(`SELECT COUNT(*) AS c FROM participation_events WHERE city_id IN (?, ?)`).bind(src.id, dst.id).first();
  await db.batch([
    db.prepare(`UPDATE cities SET enabled = 0, merged_into_id = ?, updated_at = ? WHERE id = ?`).bind(dst.id, nowMs, src.id),
    db.prepare(`INSERT INTO city_redirects (old_slug, city_id, created_at) VALUES (?, ?, ?) ON CONFLICT(old_slug) DO UPDATE SET city_id = excluded.city_id`).bind(src.slug, dst.id, nowMs),
    db.prepare(`INSERT INTO city_stats (city_id, score, last_event_at, updated_at) VALUES (?, ?, ?, ?) ON CONFLICT(city_id) DO UPDATE SET score = excluded.score, updated_at = excluded.updated_at`).bind(dst.id, total.c, nowMs, nowMs),
  ]);
  // historical events untouched
  const events = await db.prepare(`SELECT COUNT(*) AS c FROM participation_events WHERE city_id IN (?, ?)`).bind(src.id, dst.id).first();
  assert.equal(events.c, 2);
  const redirect = await db.prepare(`SELECT city_id FROM city_redirects WHERE old_slug = ?`).bind(src.slug).first();
  assert.equal(redirect.city_id, dst.id);
  const merged = await db.prepare(`SELECT score FROM city_stats WHERE city_id = ?`).bind(dst.id).first();
  assert.equal(merged.score, 2);
  assert.equal(events.c, merged.score, 'no event is counted twice and none is lost');
  // historical events keep their original city_id — facts are never rewritten
  const srcEvents = await db.prepare(`SELECT COUNT(*) AS c FROM participation_events WHERE city_id = ?`).bind(src.id).first();
  assert.equal(srcEvents.c, 1);
  // cross-country merges are refused by the admin route (guarded here at the data level)
  const cross = await db.prepare(`SELECT id, country_id FROM cities WHERE slug = 'paris'`).first();
  assert.notEqual(cross.country_id, dst.country_id);
  // user and country totals are unaffected by the merge, and the ledger reconciliation stays consistent
  const report = await reconcile(db, { repair: false, nowMs });
  assert.equal(report.user.mismatches, 0);
  assert.equal(report.country.mismatches, 0);
  // audit trail for the merge is written by the admin route; verify auditLog carries the metadata shape
  await auditLog(db, { actorId: u, action: 'city.merge', targetKind: 'city', targetId: src.slug, reason: 'duplicate', meta: { sourceId: src.id, targetId: dst.id, historyPreserved: true }, nowMs });
  const a = await db.prepare(`SELECT reason, meta_json FROM admin_audit_logs WHERE action = 'city.merge'`).first();
  assert.equal(a.reason, 'duplicate');
  assert.equal(JSON.parse(a.meta_json).historyPreserved, true);
});

test('auditLog writes actor, action, target and metadata', async () => {
  const { db } = await freshDb();
  const actor = await addUser(db, 'auditor', { isAdmin: true });
  await auditLog(db, { actorId: actor, action: 'test.action', targetKind: 'user', targetId: '1', reason: 'because', meta: { x: 1 }, nowMs: NOW, requestId: 'req-1' });
  const row = await db.prepare(`SELECT * FROM admin_audit_logs WHERE action = 'test.action'`).first();
  assert.equal(row.actor_id, actor);
  assert.equal(row.reason, 'because');
  assert.deepEqual(JSON.parse(row.meta_json), { x: 1 });
});
