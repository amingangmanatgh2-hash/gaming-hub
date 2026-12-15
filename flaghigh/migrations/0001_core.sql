-- ============================================================================
-- FlagHigh — 0001 core schema
-- All timestamps are UTC epoch milliseconds (INTEGER).
-- D1 enforces foreign keys by default.
-- ============================================================================

PRAGMA foreign_keys = ON;

-- ---------- Users & authentication -----------------------------------------
CREATE TABLE users (
  id               INTEGER PRIMARY KEY AUTOINCREMENT,
  username         TEXT NOT NULL UNIQUE COLLATE NOCASE,
  email            TEXT NOT NULL UNIQUE COLLATE NOCASE,
  email_verified   INTEGER NOT NULL DEFAULT 0,
  display_name     TEXT NOT NULL DEFAULT '',
  bio              TEXT NOT NULL DEFAULT '',
  avatar_upload_id INTEGER,
  home_city_id     INTEGER REFERENCES cities(id) ON DELETE SET NULL,
  locale           TEXT NOT NULL DEFAULT 'fa',
  is_public        INTEGER NOT NULL DEFAULT 1,
  show_activity    INTEGER NOT NULL DEFAULT 1,
  notify_email     INTEGER NOT NULL DEFAULT 1,
  is_admin         INTEGER NOT NULL DEFAULT 0,
  role             TEXT NOT NULL DEFAULT 'user' CHECK (role IN ('user','moderator','admin')),
  status           TEXT NOT NULL DEFAULT 'active' CHECK (status IN ('active','suspended')),
  suspended_reason TEXT NOT NULL DEFAULT '',
  suspended_until  INTEGER,
  created_at       INTEGER NOT NULL,
  updated_at       INTEGER NOT NULL
);
CREATE INDEX idx_users_status ON users(status);
CREATE INDEX idx_users_created ON users(created_at);

CREATE TABLE sessions (
  id             TEXT PRIMARY KEY,               -- random 256-bit hex; cookie holds raw token, DB stores SHA-256
  user_id        INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  created_at     INTEGER NOT NULL,
  expires_at     INTEGER NOT NULL,
  last_seen_at   INTEGER NOT NULL,
  ip_hmac        TEXT NOT NULL DEFAULT '',       -- keyed HMAC, never raw IP
  user_agent     TEXT NOT NULL DEFAULT '',
  revoked_at     INTEGER
);
CREATE INDEX idx_sessions_user ON sessions(user_id, expires_at);

CREATE TABLE admin_sessions (
  id           TEXT PRIMARY KEY,
  user_id      INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  created_at   INTEGER NOT NULL,
  expires_at   INTEGER NOT NULL,
  revoked_at   INTEGER,
  must_change  INTEGER NOT NULL DEFAULT 0
);
CREATE INDEX idx_admin_sessions_user ON admin_sessions(user_id);

CREATE TABLE auth_otps (
  id           INTEGER PRIMARY KEY AUTOINCREMENT,
  email        TEXT NOT NULL COLLATE NOCASE,
  purpose      TEXT NOT NULL CHECK (purpose IN ('login','verify_email')),
  code_hash    TEXT NOT NULL,                    -- SHA-256 of code + pepper
  created_at   INTEGER NOT NULL,
  expires_at   INTEGER NOT NULL,
  attempts     INTEGER NOT NULL DEFAULT 0,
  consumed_at  INTEGER,
  request_hmac TEXT NOT NULL DEFAULT ''
);
CREATE INDEX idx_otps_email ON auth_otps(email, purpose, created_at);

CREATE TABLE rate_limits (
  bucket_key   TEXT PRIMARY KEY,                 -- scope:subject:window
  window_start INTEGER NOT NULL,
  count        INTEGER NOT NULL DEFAULT 0,
  expires_at   INTEGER NOT NULL
);
CREATE INDEX idx_rate_limits_expiry ON rate_limits(expires_at);

-- ---------- Geography (canonical) ------------------------------------------
CREATE TABLE countries (
  id            INTEGER PRIMARY KEY AUTOINCREMENT,
  cca2          TEXT NOT NULL UNIQUE,            -- ISO 3166-1 alpha-2 (e.g. IR)
  cca3          TEXT NOT NULL UNIQUE,
  ccn3          TEXT NOT NULL DEFAULT '',        -- numeric code matching Natural Earth ids
  slug          TEXT NOT NULL UNIQUE,
  name_en       TEXT NOT NULL,
  name_fa       TEXT NOT NULL DEFAULT '',
  name_ar       TEXT NOT NULL DEFAULT '',
  name_es       TEXT NOT NULL DEFAULT '',
  name_fr       TEXT NOT NULL DEFAULT '',
  name_de       TEXT NOT NULL DEFAULT '',
  name_pt       TEXT NOT NULL DEFAULT '',
  name_tr       TEXT NOT NULL DEFAULT '',
  name_hi       TEXT NOT NULL DEFAULT '',
  name_zh       TEXT NOT NULL DEFAULT '',
  name_ja       TEXT NOT NULL DEFAULT '',
  name_ru       TEXT NOT NULL DEFAULT '',
  region        TEXT NOT NULL DEFAULT '',
  subregion     TEXT NOT NULL DEFAULT '',
  capital       TEXT NOT NULL DEFAULT '',
  flag_emoji    TEXT NOT NULL DEFAULT '',
  latitude      REAL,
  longitude     REAL,
  area_km2      REAL,
  is_independent INTEGER NOT NULL DEFAULT 1,
  enabled       INTEGER NOT NULL DEFAULT 1,
  created_at    INTEGER NOT NULL,
  updated_at    INTEGER NOT NULL
);
CREATE INDEX idx_countries_slug ON countries(slug);

CREATE TABLE cities (
  id             INTEGER PRIMARY KEY AUTOINCREMENT,
  country_id     INTEGER NOT NULL REFERENCES countries(id) ON DELETE RESTRICT,
  slug           TEXT NOT NULL UNIQUE,
  name           TEXT NOT NULL,
  name_fa        TEXT NOT NULL DEFAULT '',
  name_ar        TEXT NOT NULL DEFAULT '',
  name_es        TEXT NOT NULL DEFAULT '',
  name_fr        TEXT NOT NULL DEFAULT '',
  name_de        TEXT NOT NULL DEFAULT '',
  name_pt        TEXT NOT NULL DEFAULT '',
  name_tr        TEXT NOT NULL DEFAULT '',
  name_hi        TEXT NOT NULL DEFAULT '',
  name_zh        TEXT NOT NULL DEFAULT '',
  name_ja        TEXT NOT NULL DEFAULT '',
  name_ru        TEXT NOT NULL DEFAULT '',
  ascii_name     TEXT NOT NULL DEFAULT '',
  latitude       REAL NOT NULL,
  longitude      REAL NOT NULL,
  population     INTEGER NOT NULL DEFAULT 0,
  timezone       TEXT NOT NULL DEFAULT '',
  geonames_id    TEXT NOT NULL DEFAULT '',       -- provenance key of the source row (not a fabricated value)
  source         TEXT NOT NULL DEFAULT '',
  is_capital     INTEGER NOT NULL DEFAULT 0,
  enabled        INTEGER NOT NULL DEFAULT 1,
  merged_into_id INTEGER REFERENCES cities(id) ON DELETE SET NULL,
  created_at     INTEGER NOT NULL,
  updated_at     INTEGER NOT NULL
);
CREATE INDEX idx_cities_country ON cities(country_id);
CREATE INDEX idx_cities_population ON cities(population DESC);
CREATE INDEX idx_cities_country_pop ON cities(country_id, population DESC);
CREATE INDEX idx_cities_geonames ON cities(geonames_id);

-- Alternate names for search (transliterations, local names)
CREATE TABLE city_aliases (
  id         INTEGER PRIMARY KEY AUTOINCREMENT,
  city_id    INTEGER NOT NULL REFERENCES cities(id) ON DELETE CASCADE,
  alias      TEXT NOT NULL,
  norm       TEXT NOT NULL
);
CREATE INDEX idx_city_aliases_city ON city_aliases(city_id);
CREATE INDEX idx_city_aliases_norm ON city_aliases(norm);

-- City merges / redirects (old slug resolves to canonical record)
CREATE TABLE city_redirects (
  old_slug   TEXT PRIMARY KEY,
  city_id    INTEGER NOT NULL REFERENCES cities(id) ON DELETE CASCADE,
  created_at INTEGER NOT NULL
);

-- ---------- Participation ledger (immutable source of truth) ----------------
CREATE TABLE participation_events (
  id                  INTEGER PRIMARY KEY AUTOINCREMENT,
  actor_kind          TEXT NOT NULL CHECK (actor_kind IN ('user','anonymous')),
  user_id             INTEGER REFERENCES users(id) ON DELETE RESTRICT,
  anon_session_hmac   TEXT NOT NULL DEFAULT '',
  city_id             INTEGER NOT NULL REFERENCES cities(id) ON DELETE RESTRICT,
  country_id          INTEGER NOT NULL REFERENCES countries(id) ON DELETE RESTRICT,
  team_id             INTEGER,                    -- team membership AT EVENT TIME (immutable fact, no FK cascade)
  accepted_at         INTEGER NOT NULL,
  utc_day             TEXT NOT NULL,              -- YYYY-MM-DD (UTC)
  utc_hour            INTEGER NOT NULL,           -- 0-23 (UTC)
  idempotency_key     TEXT NOT NULL,
  source              TEXT NOT NULL DEFAULT 'web',
  request_id          TEXT NOT NULL DEFAULT '',
  attempt_id          TEXT NOT NULL DEFAULT '',
  CHECK (
    (actor_kind = 'user' AND user_id IS NOT NULL) OR
    (actor_kind = 'anonymous' AND user_id IS NULL AND anon_session_hmac <> '')
  )
);
-- Idempotency: retries can never create a second event.
CREATE UNIQUE INDEX idx_events_idem ON participation_events(idempotency_key);
-- Concurrency-safe cooldown is enforced by BEFORE INSERT triggers below
-- (any existing event inside the window aborts the INSERT, aborting the whole
-- D1 batch transaction). Unique idempotency index above prevents duplicate retries.
CREATE INDEX idx_events_user_time ON participation_events(user_id, accepted_at DESC);
CREATE INDEX idx_events_city_time ON participation_events(city_id, accepted_at DESC);
CREATE INDEX idx_events_country_time ON participation_events(country_id, accepted_at DESC);
CREATE INDEX idx_events_team_time ON participation_events(team_id, accepted_at DESC) WHERE team_id IS NOT NULL;
CREATE INDEX idx_events_time ON participation_events(accepted_at DESC);
CREATE INDEX idx_events_day ON participation_events(utc_day);
CREATE INDEX idx_events_actor_anon ON participation_events(anon_session_hmac, accepted_at DESC);

-- Ledger immutability: accepted events are never updated or deleted.
CREATE TRIGGER trg_events_no_update BEFORE UPDATE ON participation_events
BEGIN SELECT RAISE(ABORT, 'immutable_event'); END;
CREATE TRIGGER trg_events_no_delete BEFORE DELETE ON participation_events
BEGIN SELECT RAISE(ABORT, 'immutable_event'); END;

-- Registered-user cooldown: one accepted event every 4 hours (14,400,000 ms),
-- evaluated against server-supplied accepted_at inside the same transaction.
CREATE TRIGGER trg_events_user_cooldown BEFORE INSERT ON participation_events
WHEN NEW.actor_kind = 'user'
BEGIN
  SELECT RAISE(ABORT, 'cooldown_active') WHERE EXISTS (
    SELECT 1 FROM participation_events
    WHERE actor_kind = 'user' AND user_id = NEW.user_id
      AND accepted_at > NEW.accepted_at - 14400000
  );
END;

-- Anonymous cooldown: one accepted event every 12 hours per server-side HMAC session.
CREATE TRIGGER trg_events_anon_cooldown BEFORE INSERT ON participation_events
WHEN NEW.actor_kind = 'anonymous'
BEGIN
  SELECT RAISE(ABORT, 'cooldown_active') WHERE EXISTS (
    SELECT 1 FROM participation_events
    WHERE actor_kind = 'anonymous' AND anon_session_hmac = NEW.anon_session_hmac
      AND accepted_at > NEW.accepted_at - 43200000
  );
END;

-- ---------- Materialized aggregates (rebuildable from the ledger) ------------
CREATE TABLE city_stats (
  city_id        INTEGER PRIMARY KEY REFERENCES cities(id) ON DELETE CASCADE,
  score          INTEGER NOT NULL DEFAULT 0,
  last_event_at  INTEGER,
  updated_at     INTEGER NOT NULL
);

CREATE TABLE country_stats (
  country_id     INTEGER PRIMARY KEY REFERENCES countries(id) ON DELETE CASCADE,
  score          INTEGER NOT NULL DEFAULT 0,
  last_event_at  INTEGER,
  updated_at     INTEGER NOT NULL
);

CREATE TABLE user_stats (
  user_id        INTEGER PRIMARY KEY REFERENCES users(id) ON DELETE CASCADE,
  score          INTEGER NOT NULL DEFAULT 0,
  last_event_at  INTEGER,
  updated_at     INTEGER NOT NULL
);

-- ---------- Teams -----------------------------------------------------------
CREATE TABLE teams (
  id            INTEGER PRIMARY KEY AUTOINCREMENT,
  slug          TEXT NOT NULL UNIQUE,
  name          TEXT NOT NULL,
  description   TEXT NOT NULL DEFAULT '',
  logo_upload_id INTEGER,
  home_city_id  INTEGER REFERENCES cities(id) ON DELETE SET NULL,
  owner_id      INTEGER NOT NULL REFERENCES users(id) ON DELETE RESTRICT,
  status        TEXT NOT NULL DEFAULT 'active' CHECK (status IN ('active','suspended','archived')),
  created_at    INTEGER NOT NULL,
  updated_at    INTEGER NOT NULL
);
CREATE INDEX idx_teams_status ON teams(status);

-- Membership history with intervals. A user may have only ONE active membership (left_at IS NULL).
CREATE TABLE team_memberships (
  id        INTEGER PRIMARY KEY AUTOINCREMENT,
  team_id   INTEGER NOT NULL REFERENCES teams(id) ON DELETE CASCADE,
  user_id   INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  role      TEXT NOT NULL DEFAULT 'member' CHECK (role IN ('owner','admin','member')),
  joined_at INTEGER NOT NULL,
  left_at   INTEGER,
  invited_by INTEGER REFERENCES users(id) ON DELETE SET NULL
);
-- Enforce "one active team per user" at the DB level (partial unique index).
CREATE UNIQUE INDEX idx_membership_one_active ON team_memberships(user_id) WHERE left_at IS NULL;
CREATE INDEX idx_membership_team_active ON team_memberships(team_id) WHERE left_at IS NULL;
CREATE INDEX idx_membership_user ON team_memberships(user_id, joined_at DESC);

CREATE TABLE team_invitations (
  id          INTEGER PRIMARY KEY AUTOINCREMENT,
  team_id     INTEGER NOT NULL REFERENCES teams(id) ON DELETE CASCADE,
  invited_user_id INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  invited_by  INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  token_hash  TEXT NOT NULL UNIQUE,
  role        TEXT NOT NULL DEFAULT 'member' CHECK (role IN ('admin','member')),
  created_at  INTEGER NOT NULL,
  expires_at  INTEGER NOT NULL,
  accepted_at INTEGER,
  rejected_at INTEGER,
  revoked_at  INTEGER
);
CREATE INDEX idx_invitations_user ON team_invitations(invited_user_id, expires_at);
CREATE INDEX idx_invitations_team ON team_invitations(team_id);

CREATE TABLE team_stats (
  team_id       INTEGER PRIMARY KEY REFERENCES teams(id) ON DELETE CASCADE,
  score         INTEGER NOT NULL DEFAULT 0,
  last_event_at INTEGER,
  updated_at    INTEGER NOT NULL
);

-- ---------- Challenges -------------------------------------------------------
CREATE TABLE challenges (
  id             INTEGER PRIMARY KEY AUTOINCREMENT,
  slug           TEXT NOT NULL UNIQUE,
  kind           TEXT NOT NULL CHECK (kind IN ('city','country','team','user')),
  title          TEXT NOT NULL,
  description    TEXT NOT NULL DEFAULT '',
  starts_at      INTEGER NOT NULL,
  ends_at        INTEGER NOT NULL,
  status         TEXT NOT NULL DEFAULT 'upcoming' CHECK (status IN ('upcoming','active','completed','cancelled')),
  created_by     INTEGER REFERENCES users(id) ON DELETE SET NULL,
  finalized_at   INTEGER,
  created_at     INTEGER NOT NULL,
  updated_at     INTEGER NOT NULL,
  CHECK (ends_at > starts_at)
);
CREATE INDEX idx_challenges_status ON challenges(status, starts_at, ends_at);

-- Participants: exactly one entity per kind. For city/country the entity rows are
-- implicit (anyone in that entity competes); for team/user there is explicit opt-in.
CREATE TABLE challenge_participants (
  id            INTEGER PRIMARY KEY AUTOINCREMENT,
  challenge_id  INTEGER NOT NULL REFERENCES challenges(id) ON DELETE CASCADE,
  entity_kind   TEXT NOT NULL CHECK (entity_kind IN ('city','country','team','user')),
  entity_id     INTEGER NOT NULL,
  joined_at     INTEGER NOT NULL,
  UNIQUE (challenge_id, entity_kind, entity_id)
);
CREATE INDEX idx_challenge_participants_ch ON challenge_participants(challenge_id);

CREATE TABLE challenge_results (
  challenge_id  INTEGER NOT NULL REFERENCES challenges(id) ON DELETE CASCADE,
  rank          INTEGER NOT NULL,
  entity_kind   TEXT NOT NULL CHECK (entity_kind IN ('city','country','team','user')),
  entity_id     INTEGER NOT NULL,
  entity_label  TEXT NOT NULL,
  score         INTEGER NOT NULL,
  first_accept_at INTEGER,
  snapshot_json TEXT NOT NULL DEFAULT '{}',
  PRIMARY KEY (challenge_id, entity_kind, entity_id)
);
CREATE INDEX idx_challenge_results_rank ON challenge_results(challenge_id, rank);

-- ---------- Achievements ----------------------------------------------------
CREATE TABLE badges (
  id          INTEGER PRIMARY KEY AUTOINCREMENT,
  code        TEXT NOT NULL UNIQUE,
  name_en     TEXT NOT NULL,
  name_fa     TEXT NOT NULL DEFAULT '',
  description_en TEXT NOT NULL DEFAULT '',
  description_fa TEXT NOT NULL DEFAULT '',
  icon        TEXT NOT NULL DEFAULT 'flag'
);

CREATE TABLE user_badges (
  user_id    INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  badge_id   INTEGER NOT NULL REFERENCES badges(id) ON DELETE CASCADE,
  awarded_at INTEGER NOT NULL,
  event_id   INTEGER,
  PRIMARY KEY (user_id, badge_id)
);
CREATE INDEX idx_user_badges_user ON user_badges(user_id, awarded_at DESC);

-- ---------- Moderation, uploads, audit, config -------------------------------
CREATE TABLE uploads (
  id           INTEGER PRIMARY KEY AUTOINCREMENT,
  owner_id     INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  kind         TEXT NOT NULL CHECK (kind IN ('avatar','team_logo')),
  object_key   TEXT NOT NULL UNIQUE,
  mime         TEXT NOT NULL,
  bytes        INTEGER NOT NULL,
  width        INTEGER NOT NULL DEFAULT 0,
  height       INTEGER NOT NULL DEFAULT 0,
  status       TEXT NOT NULL DEFAULT 'approved' CHECK (status IN ('approved','removed')),
  created_at   INTEGER NOT NULL,
  removed_at   INTEGER,
  removed_by   INTEGER REFERENCES users(id) ON DELETE SET NULL
);
CREATE INDEX idx_uploads_owner ON uploads(owner_id);

-- Private image bytes when no R2 bucket is bound (served through /media/:key only).
CREATE TABLE upload_blobs (
  upload_id INTEGER PRIMARY KEY REFERENCES uploads(id) ON DELETE CASCADE,
  data      TEXT NOT NULL                 -- base64 of the validated image bytes
);

CREATE TABLE abuse_reports (
  id           INTEGER PRIMARY KEY AUTOINCREMENT,
  reporter_id  INTEGER REFERENCES users(id) ON DELETE SET NULL,
  target_kind  TEXT NOT NULL CHECK (target_kind IN ('user','team','city','event')),
  target_id    INTEGER NOT NULL,
  reason       TEXT NOT NULL,
  details      TEXT NOT NULL DEFAULT '',
  status       TEXT NOT NULL DEFAULT 'open' CHECK (status IN ('open','reviewing','resolved','dismissed')),
  created_at   INTEGER NOT NULL,
  resolved_at  INTEGER,
  resolved_by  INTEGER REFERENCES users(id) ON DELETE SET NULL,
  resolution   TEXT NOT NULL DEFAULT ''
);
CREATE INDEX idx_abuse_status ON abuse_reports(status, created_at DESC);

CREATE TABLE admin_audit_logs (
  id          INTEGER PRIMARY KEY AUTOINCREMENT,
  actor_id    INTEGER REFERENCES users(id) ON DELETE SET NULL,
  action      TEXT NOT NULL,
  target_kind TEXT NOT NULL DEFAULT '',
  target_id   TEXT NOT NULL DEFAULT '',
  reason      TEXT NOT NULL DEFAULT '',
  meta_json   TEXT NOT NULL DEFAULT '{}',
  request_id  TEXT NOT NULL DEFAULT '',
  created_at  INTEGER NOT NULL
);
CREATE INDEX idx_audit_time ON admin_audit_logs(created_at DESC);
CREATE INDEX idx_audit_actor ON admin_audit_logs(actor_id, created_at DESC);

CREATE TABLE feature_flags (
  key        TEXT PRIMARY KEY,
  value      TEXT NOT NULL,
  updated_at INTEGER NOT NULL,
  updated_by INTEGER REFERENCES users(id) ON DELETE SET NULL
);

-- Privacy-conscious aggregate analytics (no per-user rows, no raw IPs).
CREATE TABLE analytics_counters (
  id         INTEGER PRIMARY KEY AUTOINCREMENT,
  metric     TEXT NOT NULL,                      -- participation_accepted, participation_rejected, ...
  reason     TEXT NOT NULL DEFAULT '',            -- rejection reason bucket
  metric_day TEXT NOT NULL,                       -- YYYY-MM-DD UTC
  count      INTEGER NOT NULL DEFAULT 0,
  UNIQUE (metric, reason, metric_day)
);

-- ---------- Schema metadata ------------------------------------------------
CREATE TABLE schema_meta (
  key   TEXT PRIMARY KEY,
  value TEXT NOT NULL
);
INSERT INTO schema_meta(key, value) VALUES ('schema_version', '1');
