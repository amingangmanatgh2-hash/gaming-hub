-- v2: player accounts, cloud saves, bans, admin inbox / broadcasts, encrypted vault, settings.
-- Additive only: every existing table and row stays valid.

-- Accounts live on the existing players row (a device identity becomes an account when the
-- player registers a username). Passwords: PBKDF2-SHA256 hash + per-user salt, never stored.
ALTER TABLE players ADD COLUMN username TEXT;                -- lower-case, unique when set
ALTER TABLE players ADD COLUMN display_name TEXT NOT NULL DEFAULT '';
ALTER TABLE players ADD COLUMN email_hash TEXT;              -- SHA-256 of the normalised e-mail (lookup only)
ALTER TABLE players ADD COLUMN pii TEXT;                     -- e-mail / phone, encrypted to the admin vault key (JSON envelope)
ALTER TABLE players ADD COLUMN email_verified INTEGER NOT NULL DEFAULT 0;
ALTER TABLE players ADD COLUMN pass_hash TEXT;
ALTER TABLE players ADD COLUMN pass_salt TEXT;
ALTER TABLE players ADD COLUMN pass_iter INTEGER;
ALTER TABLE players ADD COLUMN registered_at INTEGER;
ALTER TABLE players ADD COLUMN ban_reason TEXT NOT NULL DEFAULT '';
ALTER TABLE players ADD COLUMN ban_until INTEGER;            -- NULL with banned=1 = permanent
ALTER TABLE players ADD COLUMN admin_note TEXT NOT NULL DEFAULT '';
ALTER TABLE players ADD COLUMN coins INTEGER NOT NULL DEFAULT 0;      -- summary of the last cloud save (for the list)
ALTER TABLE players ADD COLUMN cars_owned INTEGER NOT NULL DEFAULT 0;
ALTER TABLE players ADD COLUMN story_done INTEGER NOT NULL DEFAULT 0;
ALTER TABLE players ADD COLUMN token_gen INTEGER NOT NULL DEFAULT 0;
CREATE UNIQUE INDEX IF NOT EXISTS idx_players_username ON players(username) WHERE username IS NOT NULL;
CREATE INDEX IF NOT EXISTS idx_players_email ON players(email_hash);
CREATE INDEX IF NOT EXISTS idx_players_seen ON players(last_seen);

-- Extra login tokens (a player can be signed in on several phones). Only hashes are stored.
CREATE TABLE IF NOT EXISTS player_tokens (
  token_hash  TEXT PRIMARY KEY,
  player_id   TEXT NOT NULL,
  created_at  INTEGER NOT NULL,
  last_used   INTEGER NOT NULL,
  device      TEXT NOT NULL DEFAULT ''
);
CREATE INDEX IF NOT EXISTS idx_tokens_player ON player_tokens(player_id);

-- Cloud save (the game's SaveManager export) + the last versions for restoring.
CREATE TABLE IF NOT EXISTS saves (
  player_id   TEXT PRIMARY KEY,
  data        TEXT NOT NULL,
  version     INTEGER NOT NULL,
  updated_at  INTEGER NOT NULL,
  app_version INTEGER NOT NULL DEFAULT 0
);
CREATE TABLE IF NOT EXISTS save_history (
  id          INTEGER PRIMARY KEY AUTOINCREMENT,
  player_id   TEXT NOT NULL,
  data        TEXT NOT NULL,
  version     INTEGER NOT NULL,
  at          INTEGER NOT NULL,
  reason      TEXT NOT NULL DEFAULT ''
);
CREATE INDEX IF NOT EXISTS idx_savehist_player ON save_history(player_id, id);

-- Admin -> player inbox: gifts, messages and edits (coins, cars, unlocks...) applied by the
-- game on its next sync. player_id '*' = broadcast to everyone (claims tracked per player).
CREATE TABLE IF NOT EXISTS inbox (
  id          INTEGER PRIMARY KEY AUTOINCREMENT,
  player_id   TEXT NOT NULL,
  kind        TEXT NOT NULL,                 -- gift | message | op
  title       TEXT NOT NULL DEFAULT '',
  body        TEXT NOT NULL DEFAULT '',
  payload     TEXT NOT NULL DEFAULT '[]',    -- resolved grants / ops (JSON)
  created_at  INTEGER NOT NULL,
  expires_at  INTEGER,
  delivered_at INTEGER,
  revoked     INTEGER NOT NULL DEFAULT 0
);
CREATE INDEX IF NOT EXISTS idx_inbox_player ON inbox(player_id, delivered_at);
CREATE TABLE IF NOT EXISTS inbox_claims (
  inbox_id    INTEGER NOT NULL,
  player_id   TEXT NOT NULL,
  at          INTEGER NOT NULL,
  PRIMARY KEY (inbox_id, player_id)
);

-- E-mail verification / password-reset codes (hash only, short-lived, limited tries).
CREATE TABLE IF NOT EXISTS email_codes (
  player_id   TEXT NOT NULL,
  purpose     TEXT NOT NULL,                 -- verify | reset
  code_hash   TEXT NOT NULL,
  expires_at  INTEGER NOT NULL,
  tries       INTEGER NOT NULL DEFAULT 0,
  PRIMARY KEY (player_id, purpose)
);

-- Key/value settings: vault (public key + private key wrapped by the second password),
-- announcement, maintenance, minimum version...
CREATE TABLE IF NOT EXISTS settings (
  key         TEXT PRIMARY KEY,
  value       TEXT NOT NULL,
  updated_at  INTEGER NOT NULL
);

-- Gift codes: optional extra conditions.
ALTER TABLE codes ADD COLUMN accounts_only INTEGER NOT NULL DEFAULT 0;
ALTER TABLE codes ADD COLUMN min_version INTEGER NOT NULL DEFAULT 0;
ALTER TABLE codes ADD COLUMN title TEXT NOT NULL DEFAULT '';
