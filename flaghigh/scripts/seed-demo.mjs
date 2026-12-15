#!/usr/bin/env node
/**
 * DEVELOPMENT-ONLY demo seed for FlagHigh.
 *
 * Creates a small set of clearly-marked demo accounts, one demo team, and a few
 * participation events so the interface can be previewed locally with non-zero
 * scores. It is separated from the production geographic import
 * (scripts/import-geo.mjs) and MUST NOT be run against production:
 *   - refuses to run when APP_ENV=production
 *   - every demo user has the `demo_` username prefix and is created with
 *     `demo_seed = 1` on the audit log entry `demo.seed`
 *   - the human-readable marker "DEMO SEED" is written to schema_meta
 *
 * Usage: node scripts/seed-demo.mjs [--db .data/dev.sqlite] [--reset]
 */
import { existsSync, mkdirSync, rmSync } from 'node:fs';
import { dirname, resolve } from 'node:path';

if ((process.env.APP_ENV || 'development') === 'production') {
  console.error('[flaghigh:seed-demo] Refusing to run in production (APP_ENV=production).');
  process.exit(1);
}

const args = process.argv.slice(2);
const dbIdx = args.indexOf('--db');
const dbPath = resolve(process.cwd(), dbIdx >= 0 && args[dbIdx + 1] ? args[dbIdx + 1] : (process.env.FLAGHIGH_DB || '.data/dev.sqlite'));
const reset = args.includes('--reset');

if (reset && existsSync(dbPath)) { rmSync(dbPath, { force: true }); console.log(`[flaghigh:seed-demo] reset ${dbPath}`); }
mkdirSync(dirname(dbPath), { recursive: true });

const { migrateDatabase } = await import('./lib/migrate-core.mjs');
migrateDatabase(dbPath);

const { createNodeDb } = await import('../apps/worker/src/db/adapter.ts');
const { acceptParticipation } = await import('../apps/worker/src/services/participation.ts');
const { createTeam } = await import('../apps/worker/src/services/teams.ts');
const { createChallenge } = await import('../apps/worker/src/services/challenges.ts');
const { db } = await createNodeDb(dbPath);

const NOW = Date.now();
const existing = await db.prepare(`SELECT COUNT(*) AS c FROM users WHERE username LIKE 'demo_%'`).first();
if (existing && existing.c > 0 && !reset) {
  console.log(`[flaghigh:seed-demo] demo users already exist (${existing.c}); nothing to do`);
  process.exit(0);
}

const demoUsers = [
  { username: 'demo_tehran', display: 'Demo · Tehran', city: 'tehran', team: 'demo-persian-stars' },
  { username: 'demo_tokyo', display: 'Demo · Tokyo', city: 'tokyo', team: 'demo-persian-stars' },
  { username: 'demo_paris', display: 'Demo · Paris', city: 'paris', team: null },
  { username: 'demo_cairo', display: 'Demo · Cairo', city: 'cairo', team: null },
  { username: 'demo_berlin', display: 'Demo · Berlin', city: 'berlin', team: 'demo-alpine-union' },
  { username: 'demo_saopaulo', display: 'Demo · São Paulo', city: 'sao-paulo', team: 'demo-alpine-union' },
];

// 1. Users (no passwords: demo accounts cannot sign in; emails use .invalid TLD)
const userIds = {};
for (const u of demoUsers) {
  const r = await db.prepare(
    `INSERT INTO users (username, email, email_verified, display_name, bio, locale, is_admin, role, created_at, updated_at)
     VALUES (?, ?, 1, ?, 'Development demo account (not a real user)', 'en', 0, 'user', ?, ?) ON CONFLICT(username) DO NOTHING RETURNING id`
  ).bind(u.username, `${u.username}@demo.invalid`, u.display, NOW, NOW).first();
  if (r) userIds[u.username] = r.id;
  else {
    const row = await db.prepare(`SELECT id FROM users WHERE username = ?`).bind(u.username).first();
    userIds[u.username] = row.id;
  }
}

// 2. Teams
const teamIds = {};
for (const [slug, name] of [['demo-persian-stars', 'Demo · Persian Stars'], ['demo-alpine-union', 'Demo · Alpine Union']]) {
  const row = await db.prepare(`SELECT id FROM teams WHERE slug = ?`).bind(slug).first();
  if (row) { teamIds[slug] = row.id; continue; }
  const owner = Object.entries(demoUsers).find(([, u]) => u.team === slug);
  const ownerId = userIds[owner[1].username];
  const team = await createTeam(db, { ownerId, name, slug, description: 'Development demo team (not real)', nowMs: NOW });
  teamIds[slug] = team.id;
}
// add second member to each team directly through membership state (demo only)
for (const u of demoUsers) {
  if (!u.team) continue;
  const uid = userIds[u.username];
  const existingMembership = await db.prepare(`SELECT 1 AS x FROM team_memberships WHERE user_id = ? AND left_at IS NULL`).bind(uid).first();
  if (!existingMembership) {
    await db.prepare(`INSERT INTO team_memberships (team_id, user_id, role, joined_at) VALUES (?, ?, 'member', ?)`).bind(teamIds[u.team], uid, NOW).run();
  }
}

// 3. Participation events spread across the last 30 days (chronological, honouring cooldown)
const cities = ['tehran', 'tokyo', 'paris', 'cairo', 'berlin', 'sao-paulo', 'london', 'new-york-city', 'istanbul', 'mumbai', 'seoul', 'madrid'];
const plan = [];
for (let day = 30; day >= 0; day -= 1) {
  for (let ui = 0; ui < demoUsers.length; ui += 1) {
    const u = demoUsers[ui];
    const seed = (day * 31 + u.username.length * 17 + ui) % cities.length;
    const citySlug = day % 3 === 0 ? u.city : cities[seed];
    // Different hour-of-day per user so events are never within the 4h cooldown of each other.
    const at = NOW - day * 86400000 - (ui % 5) * 3600000 - 30 * 60000;
    plan.push({ username: u.username, day, citySlug, at });
  }
}
plan.sort((a, b) => a.at - b.at); // strict chronological order keeps last_event_at monotonic
let created = 0;
for (const ev of plan) {
  try {
    const res = await acceptParticipation(db, {
      actor: { kind: 'user', userId: userIds[ev.username], requestId: 'demo-seed' },
      citySlug: ev.citySlug,
      idempotencyKey: `demo-seed-${ev.username}-${ev.day}`,
      nowMs: ev.at,
    });
    if (res.accepted) created++;
  } catch { /* cooldown overlap — skip */ }
}

// 4. One active challenge and one upcoming challenge (demo-marked titles)
const hasCh = await db.prepare(`SELECT COUNT(*) AS c FROM challenges`).first();
if ((hasCh?.c ?? 0) === 0) {
  await createChallenge(db, {
    slug: 'demo-city-sprint', kind: 'city', title: 'Demo · 7-day City Sprint',
    description: 'Development demo challenge: every valid participation in the current week counts. Demo data — not a real competition.',
    startsAt: NOW - 2 * 86400000, endsAt: NOW + 5 * 86400000, createdBy: null, nowMs: NOW,
  });
  await createChallenge(db, {
    slug: 'demo-country-cup', kind: 'country', title: 'Demo · Country Cup',
    description: 'Development demo challenge for countries. Demo data — not a real competition.',
    startsAt: NOW + 86400000, endsAt: NOW + 8 * 86400000, createdBy: null, nowMs: NOW,
  });
}

// 5. Mark the database as demo-seeded (visible in admin overview / docs)
await db.prepare(
  `INSERT INTO schema_meta (key, value) VALUES ('demo_seed', ?) ON CONFLICT(key) DO UPDATE SET value = excluded.value`
).bind(`DEMO SEED · generated ${new Date(NOW).toISOString()} · development only`).run();
await db.prepare(
  `INSERT INTO admin_audit_logs (actor_id, action, target_kind, target_id, reason, meta_json, created_at)
   VALUES (NULL, 'demo.seed', 'system', 'dev', 'DEVELOPMENT DEMO SEED', ?, ?)`
).bind(JSON.stringify({ users: demoUsers.length, events: created, marker: 'DEMO SEED' }), NOW).run();

console.log(`[flaghigh:seed-demo] created ${demoUsers.length} demo users, ${created} events, 2 teams, 2 demo challenges in ${dbPath}`);
console.log('[flaghigh:seed-demo] NOTE: demo accounts use @demo.invalid emails and cannot sign in — they exist only to preview non-zero scores.');
process.exit(0);
