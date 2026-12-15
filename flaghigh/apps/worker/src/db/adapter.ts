/**
 * Database abstraction.
 *
 * Production runs on Cloudflare D1. Tests and local CLI scripts run against
 * Node's built-in SQLite using this thin adapter, which mirrors the D1 API
 * (`prepare().bind().first()/all()/run()` and `batch()` transactional
 * semantics) so the exact same domain code executes in both environments.
 */

export interface D1Result<T = Record<string, unknown>> {
  results: T[];
  success: boolean;
  meta: { changes?: number; last_row_id?: number; duration?: number; [k: string]: unknown };
}

export interface D1PreparedStatement {
  bind(...values: unknown[]): D1PreparedStatement;
  first<T = Record<string, unknown>>(col?: string): Promise<T | null>;
  all<T = Record<string, unknown>>(): Promise<D1Result<T>>;
  run<T = Record<string, unknown>>(): Promise<D1Result<T>>;
  raw<T = unknown[]>(): Promise<T[]>;
}

export interface D1Database {
  prepare(query: string): D1PreparedStatement;
  batch<T = Record<string, unknown>>(statements: D1PreparedStatement[]): Promise<D1Result<T>[]>;
}

/* ------------------------------------------------------------------------- */
/* Node:sqlite adapter (tests / scripts only)                                */
/* ------------------------------------------------------------------------- */
interface NodeStmt {
  all(...params: unknown[]): unknown[];
  get(...params: unknown[]): unknown;
  run(...params: unknown[]): { changes: number | bigint; lastInsertRowid: number | bigint };
}
interface NodeDb {
  prepare(sql: string): NodeStmt;
  exec(sql: string): void;
  close(): void;
}

class NodeStatement implements D1PreparedStatement {
  private db: NodeDb;
  private sql: string;
  private params: unknown[];
  constructor(db: NodeDb, sql: string, params: unknown[] = []) {
    this.db = db;
    this.sql = sql;
    this.params = params;
  }
  bind(...values: unknown[]): D1PreparedStatement {
    return new NodeStatement(this.db, this.sql, values);
  }
  private normalize(v: unknown): unknown {
    if (v === undefined) return null;
    if (v === true) return 1;
    if (v === false) return 0;
    return v;
  }
  async first<T = Record<string, unknown>>(col?: string): Promise<T | null> {
    const stmt = this.db.prepare(this.sql);
    const row = stmt.get(...this.params.map((p) => this.normalize(p))) as Record<string, unknown> | undefined;
    if (!row) return null;
    if (col) return (row[col] ?? null) as T | null;
    return { ...row } as T;
  }
  async all<T = Record<string, unknown>>(): Promise<D1Result<T>> {
    const stmt = this.db.prepare(this.sql);
    const rows = stmt.all(...this.params.map((p) => this.normalize(p))).map((r) => ({ ...(r as object) })) as T[];
    return { results: rows, success: true, meta: { changes: 0 } };
  }
  async run<T = Record<string, unknown>>(): Promise<D1Result<T>> {
    const stmt = this.db.prepare(this.sql);
    const info = stmt.run(...this.params.map((p) => this.normalize(p)));
    return { results: [], success: true, meta: { changes: Number(info.changes), last_row_id: Number(info.lastInsertRowid) } };
  }
  async raw<T = unknown[]>(): Promise<T[]> {
    const stmt = this.db.prepare(this.sql);
    return stmt.all(...this.params.map((p) => this.normalize(p))).map((r) => Object.values(r as object)) as T[];
  }
  /** synchronous helper used by batch */
  _runSync(): D1Result {
    const stmt = this.db.prepare(this.sql);
    const trimmed = this.sql.trim().toUpperCase();
    if (trimmed.startsWith('SELECT') || trimmed.startsWith('WITH') || trimmed.includes('RETURNING')) {
      const rows = stmt.all(...this.params.map((p) => this.normalize(p))).map((r) => ({ ...(r as object) }));
      return { results: rows, success: true, meta: { changes: rows.length } };
    }
    const info = stmt.run(...this.params.map((p) => this.normalize(p)));
    return { results: [], success: true, meta: { changes: Number(info.changes), last_row_id: Number(info.lastInsertRowid) } };
  }
}

export class NodeSqliteD1 implements D1Database {
  private db: NodeDb;
  private inTx = false;
  constructor(db: NodeDb) { this.db = db; }
  prepare(query: string): D1PreparedStatement {
    return new NodeStatement(this.db, query);
  }
  async batch<T = Record<string, unknown>>(statements: D1PreparedStatement[]): Promise<D1Result<T>[]> {
    const results: D1Result[] = [];
    // D1 `batch` runs the statements inside a single implicit transaction;
    // any failure rolls back all of them and rejects the promise.
    if (this.inTx) throw new Error('nested batch not supported');
    this.inTx = true;
    this.db.exec('BEGIN IMMEDIATE');
    try {
      for (const s of statements) {
        if (!(s instanceof NodeStatement)) throw new Error('statement from another database');
        results.push(s._runSync());
      }
      this.db.exec('COMMIT');
      return results as D1Result<T>[];
    } catch (err) {
      try { this.db.exec('ROLLBACK'); } catch { /* already rolled back */ }
      throw err;
    } finally {
      this.inTx = false;
    }
  }
}

/** Open an in-memory (or file) Node SQLite database wrapped with the D1 interface. */
export async function createNodeDb(path = ':memory:'): Promise<{ db: D1Database; raw: NodeDb }> {
  const { DatabaseSync } = await import('node:sqlite');
  const raw = new DatabaseSync(path) as unknown as NodeDb;
  raw.exec('PRAGMA foreign_keys = ON;');
  return { db: new NodeSqliteD1(raw), raw };
}

/** Apply a migration/seed SQL file to a Node SQLite DB. */
export function execSqlFile(raw: NodeDb, sql: string): void {
  raw.exec(sql);
}
