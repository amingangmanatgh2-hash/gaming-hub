/**
 * Shared migration core: applies migrations/*.sql in order against a local
 * node:sqlite database, tracking applied files in schema_migrations.
 * Works identically for local dev, CLI migrate script, and tests.
 */
import { DatabaseSync } from 'node:sqlite';
import { readdirSync, readFileSync, existsSync } from 'node:fs';
import { dirname, join, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';

export const ROOT = resolve(dirname(fileURLToPath(import.meta.url)), '..', '..');

export function listMigrations(dir = join(ROOT, 'migrations')) {
  return readdirSync(dir).filter((f) => /^\d+_.*\.sql$/.test(f)).sort();
}

/**
 * Apply all pending migrations to the SQLite file at `dbPath`.
 * Returns { applied: string[], total: number }.
 */
export function migrateDatabase(dbPath, { verbose = false, dir = join(ROOT, 'migrations') } = {}) {
  const db = new DatabaseSync(dbPath);
  db.exec('PRAGMA journal_mode = WAL; PRAGMA foreign_keys = ON;');
  db.exec(`CREATE TABLE IF NOT EXISTS schema_migrations (name TEXT PRIMARY KEY, applied_at INTEGER NOT NULL)`);
  const appliedRows = db.prepare('SELECT name FROM schema_migrations').all();
  const appliedSet = new Set(appliedRows.map((r) => r.name));
  const files = listMigrations(dir);
  const applied = [];
  for (const file of files) {
    if (appliedSet.has(file)) continue;
    const sql = readFileSync(join(dir, file), 'utf8');
    const start = Date.now();
    // Migrations may contain their own transaction statements; wrap when absent.
    const hasTx = /^\s*(BEGIN|BEGIN TRANSACTION)/im.test(sql);
    try {
      if (!hasTx) db.exec('BEGIN');
      db.exec(sql);
      if (!hasTx) db.exec('COMMIT');
    } catch (err) {
      try { if (!hasTx) db.exec('ROLLBACK'); } catch { /* ignore */ }
      throw new Error(`Migration ${file} failed: ${err.message}`);
    }
    db.prepare('INSERT INTO schema_migrations (name, applied_at) VALUES (?, ?)').run(file, Date.now());
    applied.push(file);
    if (verbose) console.log(`applied ${file} in ${Date.now() - start}ms`);
  }
  db.close();
  return { applied, total: files.length };
}

export function dbExists(dbPath) {
  return existsSync(dbPath);
}
