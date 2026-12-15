/**
 * Feature flags stored in the database (admin-configurable).
 * FlagHigh ships with anonymous participation disabled by default.
 */
import type { D1Database } from '../db/adapter.ts';

export async function getFlag(db: D1Database, key: string): Promise<string | null> {
  const row = await db.prepare(`SELECT value FROM feature_flags WHERE key = ?`).bind(key).first<{ value: string }>();
  return row?.value ?? null;
}

export async function isFlagOn(db: D1Database, key: string, fallback = false): Promise<boolean> {
  const v = await getFlag(db, key);
  if (v == null) return fallback;
  return v === 'true' || v === '1';
}

export async function setFlag(db: D1Database, key: string, value: string, actorId: number | null, nowMs: number): Promise<void> {
  await db.prepare(
    `INSERT INTO feature_flags (key, value, updated_at, updated_by) VALUES (?, ?, ?, ?)
     ON CONFLICT(key) DO UPDATE SET value = excluded.value, updated_at = excluded.updated_at, updated_by = excluded.updated_by`
  ).bind(key, value, nowMs, actorId).run();
}

export async function listFlags(db: D1Database): Promise<Record<string, string>> {
  const rows = await db.prepare(`SELECT key, value FROM feature_flags ORDER BY key`).all<{ key: string; value: string }>();
  const out: Record<string, string> = {};
  for (const r of rows.results) out[r.key] = r.value;
  return out;
}
