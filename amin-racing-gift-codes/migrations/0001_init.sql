-- AMIN RACING 3D gift codes (Cloudflare D1 / SQLite)

CREATE TABLE IF NOT EXISTS codes (
  id            INTEGER PRIMARY KEY AUTOINCREMENT,
  canonical     TEXT NOT NULL UNIQUE,          -- upper-case letters/digits only, used for lookups
  display       TEXT NOT NULL,                 -- as shown to players (e.g. AR7K-X92P-MQ5L)
  rewards       TEXT NOT NULL,                 -- JSON array, validated by src/rewards.js
  status        TEXT NOT NULL DEFAULT 'active' CHECK (status IN ('active','disabled')),
  created_at    INTEGER NOT NULL,              -- unix ms
  updated_at    INTEGER NOT NULL,
  starts_at     INTEGER,                       -- optional: not valid before
  expires_at    INTEGER,                       -- optional: not valid after
  max_uses      INTEGER,                       -- NULL = unlimited
  uses          INTEGER NOT NULL DEFAULT 0,    -- = COUNT(redemptions), maintained atomically
  one_per_player INTEGER NOT NULL DEFAULT 1,
  player_restriction TEXT,                     -- optional: only this player id may redeem
  description   TEXT NOT NULL DEFAULT '',
  campaign      TEXT NOT NULL DEFAULT '',
  batch_id      TEXT,                          -- set for generated batches
  created_by    TEXT NOT NULL DEFAULT 'admin'
);
CREATE INDEX IF NOT EXISTS idx_codes_campaign ON codes(campaign);
CREATE INDEX IF NOT EXISTS idx_codes_batch ON codes(batch_id);
CREATE INDEX IF NOT EXISTS idx_codes_status ON codes(status);

CREATE TABLE IF NOT EXISTS players (
  id          TEXT PRIMARY KEY,                -- random public id (p_…)
  token_hash  TEXT NOT NULL,                   -- SHA-256 of the secret token (token never stored)
  created_at  INTEGER NOT NULL,
  last_seen   INTEGER NOT NULL,
  app_version INTEGER NOT NULL DEFAULT 0,
  banned      INTEGER NOT NULL DEFAULT 0
);

CREATE TABLE IF NOT EXISTS redemptions (
  id          INTEGER PRIMARY KEY AUTOINCREMENT,
  code_id     INTEGER NOT NULL,
  code_display TEXT NOT NULL,
  player_id   TEXT NOT NULL,
  player_key  TEXT NOT NULL,                   -- player id (one per player) or player id + idempotency key
  idem_key    TEXT NOT NULL,
  grants      TEXT NOT NULL,                   -- resolved rewards actually given (JSON)
  created_at  INTEGER NOT NULL,
  ip_hash     TEXT NOT NULL DEFAULT '',
  UNIQUE (code_id, player_key),
  UNIQUE (player_id, idem_key)
);
CREATE INDEX IF NOT EXISTS idx_red_player ON redemptions(player_id, created_at);
CREATE INDEX IF NOT EXISTS idx_red_code ON redemptions(code_id);

CREATE TABLE IF NOT EXISTS admin_sessions (
  token_hash  TEXT PRIMARY KEY,
  created_at  INTEGER NOT NULL,
  expires_at  INTEGER NOT NULL,
  ip_hash     TEXT NOT NULL DEFAULT ''
);

CREATE TABLE IF NOT EXISTS audit_log (
  id          INTEGER PRIMARY KEY AUTOINCREMENT,
  at          INTEGER NOT NULL,
  actor       TEXT NOT NULL,
  action      TEXT NOT NULL,
  target      TEXT NOT NULL DEFAULT '',
  details     TEXT NOT NULL DEFAULT '',
  ip_hash     TEXT NOT NULL DEFAULT ''
);
CREATE INDEX IF NOT EXISTS idx_audit_at ON audit_log(at);

-- fixed-window rate limiting (login, register, redeem failures)
CREATE TABLE IF NOT EXISTS rate_limits (
  bucket      TEXT PRIMARY KEY,
  count       INTEGER NOT NULL,
  window_end  INTEGER NOT NULL
);
