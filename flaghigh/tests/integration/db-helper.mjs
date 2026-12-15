import { readFileSync } from 'node:fs';
import { join, dirname } from 'node:path';
import { fileURLToPath } from 'node:url';
import { createNodeDb } from '../../apps/worker/src/db/adapter.ts';

export const ROOT = join(dirname(fileURLToPath(import.meta.url)), '..', '..');

/** Create an in-memory database with all migrations applied, plus a tiny test fixture. */
export async function freshDb({ seedGeo = true } = {}) {
  const { db, raw } = await createNodeDb(':memory:');
  raw.exec(readFileSync(join(ROOT, 'migrations/0001_core.sql'), 'utf8'));
  if (seedGeo) raw.exec(readFileSync(join(ROOT, 'migrations/0002_geo_data.sql'), 'utf8'));
  return { db, raw };
}

/** Insert a test user with a unique username/email and verified email. */
export async function addUser(db, name, opts = {}) {
  const now = opts.createdAt ?? Date.now();
  const res = await db.prepare(
    `INSERT INTO users (username, email, email_verified, display_name, locale, is_admin, role, created_at, updated_at)
     VALUES (?, ?, ?, ?, 'fa', ?, ?, ?, ?) RETURNING id`
  ).bind(
    name, `${name}@test.local`, opts.verified === false ? 0 : 1, opts.displayName ?? name,
    opts.isAdmin ? 1 : 0, opts.isAdmin ? 'admin' : 'user', now, now,
  ).first();
  return res.id;
}

export const NOW = Date.UTC(2025, 5, 1, 12, 0, 0);
