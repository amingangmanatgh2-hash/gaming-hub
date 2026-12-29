/**
 * طرح پایگاه‌دادهٔ D1 — همهٔ دستورها idempotent هستند تا اجرای دوباره بی‌خطر باشد.
 * SSoT: این رشته هم برای `wrangler d1 execute` (توسط scripts/deploy.mjs) و هم
 * برای ساخت خودکار جدول‌ها در اولین درخواست استفاده می‌شود.
 */
export const SCHEMA_VERSION = "1";

export const SCHEMA_SQL = `
CREATE TABLE IF NOT EXISTS meta (k TEXT PRIMARY KEY, v TEXT NOT NULL);

CREATE TABLE IF NOT EXISTS schools (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  code TEXT NOT NULL UNIQUE,
  name TEXT NOT NULL,
  status TEXT NOT NULL DEFAULT 'active',
  settings TEXT NOT NULL DEFAULT '{}',
  created_at INTEGER NOT NULL
);

CREATE TABLE IF NOT EXISTS users (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  school_id INTEGER,
  role TEXT NOT NULL,
  name TEXT NOT NULL,
  mobile TEXT NOT NULL,
  username TEXT UNIQUE,
  email TEXT,
  pass_hash TEXT,
  pass_salt TEXT,
  pass_iter INTEGER,
  status TEXT NOT NULL DEFAULT 'pending',
  must_set_pass INTEGER NOT NULL DEFAULT 0,
  perms TEXT NOT NULL DEFAULT '{}',
  created_at INTEGER NOT NULL,
  updated_at INTEGER NOT NULL
);
CREATE INDEX IF NOT EXISTS idx_users_school ON users(school_id, role, status);
CREATE INDEX IF NOT EXISTS idx_users_mobile ON users(mobile);

CREATE TABLE IF NOT EXISTS sessions (
  id TEXT PRIMARY KEY,
  user_id INTEGER NOT NULL,
  school_id INTEGER,
  csrf TEXT NOT NULL,
  created_at INTEGER NOT NULL,
  last_seen INTEGER NOT NULL,
  expires_at INTEGER NOT NULL,
  revoked_at INTEGER,
  ip TEXT,
  ua TEXT
);
CREATE INDEX IF NOT EXISTS idx_sessions_user ON sessions(user_id);

CREATE TABLE IF NOT EXISTS activation_codes (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  code_hash TEXT NOT NULL UNIQUE,
  user_id INTEGER NOT NULL,
  school_id INTEGER,
  created_by INTEGER,
  created_at INTEGER NOT NULL,
  expires_at INTEGER NOT NULL,
  used_at INTEGER,
  attempts INTEGER NOT NULL DEFAULT 0
);
CREATE INDEX IF NOT EXISTS idx_activation_user ON activation_codes(user_id);

CREATE TABLE IF NOT EXISTS audit_log (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  school_id INTEGER,
  actor_id INTEGER,
  actor_role TEXT,
  action TEXT NOT NULL,
  target TEXT,
  meta TEXT,
  ip TEXT,
  at INTEGER NOT NULL
);
CREATE INDEX IF NOT EXISTS idx_audit_school ON audit_log(school_id, at DESC);

-- شمارنده‌های روزانهٔ مصرف (نسبت به سهمیهٔ رایگان) برای نمایش در پنل مدیر کل
CREATE TABLE IF NOT EXISTS usage_counters (
  day TEXT NOT NULL,
  name TEXT NOT NULL,
  v INTEGER NOT NULL DEFAULT 0,
  PRIMARY KEY (day, name)
);
`;
