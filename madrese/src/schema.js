/**
 * طرح پایگاه‌دادهٔ D1 — همهٔ دستورها idempotent هستند تا اجرای دوباره بی‌خطر باشد.
 * SSoT: این رشته هم برای `wrangler d1 execute` (توسط scripts/deploy.mjs) و هم
 * برای ساخت خودکار جدول‌ها در اولین درخواست استفاده می‌شود.
 */
export const SCHEMA_VERSION = "3";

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

-- تنها یک مدیر کل در کل سامانه؛ لایهٔ دوم محافظت (علاوه بر DO) در سطح خود پایگاه‌داده
CREATE UNIQUE INDEX IF NOT EXISTS idx_one_super_admin ON users(role) WHERE role = 'super_admin';

-- توکن بازیابی یک‌بارمصرف برای وقتی که حساب مدیر کل به دست غریبه افتاده است.
-- فقط هش توکن ذخیره می‌شود؛ توکن خام تنها در خروجی گردش‌کار GitHub دیده می‌شود.
CREATE TABLE IF NOT EXISTS setup_recovery (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  token_hash TEXT NOT NULL UNIQUE,
  created_at INTEGER NOT NULL,
  expires_at INTEGER NOT NULL,
  used_at INTEGER
);

-- ───────────────────────── فاز ۲: کلاس، درس، زنگ، برنامه، کلاس زنده ─────────────────────────

CREATE TABLE IF NOT EXISTS subjects (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  school_id INTEGER NOT NULL,
  name TEXT NOT NULL,
  created_at INTEGER NOT NULL
);
CREATE INDEX IF NOT EXISTS idx_subjects_school ON subjects(school_id);

CREATE TABLE IF NOT EXISTS classes (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  school_id INTEGER NOT NULL,
  grade INTEGER NOT NULL,
  name TEXT NOT NULL,
  code TEXT NOT NULL UNIQUE,
  status TEXT NOT NULL DEFAULT 'active',
  created_at INTEGER NOT NULL
);
CREATE INDEX IF NOT EXISTS idx_classes_school ON classes(school_id, grade);

CREATE TABLE IF NOT EXISTS class_members (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  school_id INTEGER NOT NULL,
  class_id INTEGER NOT NULL,
  user_id INTEGER NOT NULL,
  status TEXT NOT NULL DEFAULT 'pending',
  requested_at INTEGER NOT NULL,
  decided_at INTEGER,
  decided_by INTEGER,
  UNIQUE(class_id, user_id)
);
CREATE INDEX IF NOT EXISTS idx_members_class ON class_members(class_id, status);
CREATE INDEX IF NOT EXISTS idx_members_user ON class_members(user_id);

CREATE TABLE IF NOT EXISTS periods (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  school_id INTEGER NOT NULL,
  idx INTEGER NOT NULL,
  start_min INTEGER NOT NULL,
  end_min INTEGER NOT NULL,
  UNIQUE(school_id, idx)
);

CREATE TABLE IF NOT EXISTS timetable (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  school_id INTEGER NOT NULL,
  class_id INTEGER NOT NULL,
  day INTEGER NOT NULL,
  period_idx INTEGER NOT NULL,
  subject_id INTEGER NOT NULL,
  teacher_id INTEGER NOT NULL,
  created_at INTEGER NOT NULL,
  UNIQUE(class_id, day, period_idx)
);
CREATE INDEX IF NOT EXISTS idx_timetable_teacher ON timetable(teacher_id, day, period_idx);
CREATE INDEX IF NOT EXISTS idx_timetable_school ON timetable(school_id, day);

CREATE TABLE IF NOT EXISTS teacher_grants (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  school_id INTEGER NOT NULL,
  teacher_id INTEGER NOT NULL,
  class_id INTEGER NOT NULL,
  expires_at INTEGER NOT NULL,
  reason TEXT,
  created_by INTEGER,
  created_at INTEGER NOT NULL
);
CREATE INDEX IF NOT EXISTS idx_grants_teacher ON teacher_grants(teacher_id, expires_at);

CREATE TABLE IF NOT EXISTS substitutions (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  school_id INTEGER NOT NULL,
  timetable_id INTEGER NOT NULL,
  date TEXT NOT NULL,
  teacher_id INTEGER NOT NULL,
  created_by INTEGER,
  created_at INTEGER NOT NULL,
  UNIQUE(timetable_id, date)
);

CREATE TABLE IF NOT EXISTS live_sessions (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  school_id INTEGER NOT NULL,
  class_id INTEGER NOT NULL,
  timetable_id INTEGER,
  teacher_id INTEGER NOT NULL,
  started_at INTEGER NOT NULL,
  ended_at INTEGER,
  ends_at INTEGER NOT NULL,
  status TEXT NOT NULL DEFAULT 'live'
);
CREATE INDEX IF NOT EXISTS idx_live_class ON live_sessions(class_id, status);
`;
