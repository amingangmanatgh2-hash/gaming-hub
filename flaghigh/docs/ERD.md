# FlagHigh — Entity Relationship Diagram

Schema source of truth: [`migrations/0001_core.sql`](../migrations/0001_core.sql) (29 tables) and
the generated [`migrations/0002_geo_data.sql`](../migrations/0002_geo_data.sql) (countries, cities,
aliases, badges). This document explains the model and the **invariants** each table protects.

---

## 1. High-level ERD (Mermaid)

```mermaid
erDiagram
    USERS ||--o{ SESSIONS : "has"
    USERS ||--o{ ADMIN_SESSIONS : "has (admins)"
    USERS ||--o{ USER_BADGES : "earns"
    BADGES ||--o{ USER_BADGES : "awarded as"
    USERS ||--o| USER_STATS : "has 1:1 score cache"
    USERS ||--o{ PARTICIPATION_EVENTS : "creates (actor_kind='user')"
    USERS ||--o{ TEAM_MEMBERSHIPS : "belongs via"
    USERS ||--o| TEAMS : "owns (owner_id)"
    TEAMS ||--o{ TEAM_MEMBERSHIPS : "has members"
    TEAMS ||--o{ TEAM_INVITATIONS : "sends"
    TEAMS ||--o| TEAM_STATS : "has 1:1 score cache"
    TEAMS ||--o{ PARTICIPATION_EVENTS : "attributed (event-time)"
    COUNTRIES ||--o{ CITIES : "contains"
    COUNTRIES ||--o| COUNTRY_STATS : "has 1:1 score cache"
    COUNTRIES ||--o{ PARTICIPATION_EVENTS : "attributed"
    CITIES ||--o| CITY_STATS : "has 1:1 score cache"
    CITIES ||--o{ PARTICIPATION_EVENTS : "attributed"
    CITIES ||--o{ CITY_ALIASES : "has alternate names"
    CITIES ||--o{ CITY_REDIRECTS : "old slugs resolve to"
    CITIES ||--o| CITIES : "merged_into_id"
    CHALLENGES ||--o{ CHALLENGE_PARTICIPANTS : "enrolls"
    CHALLENGES ||--o{ CHALLENGE_RESULTS : "snapshot"
    UPLOADS ||--o| UPLOAD_BLOBS : "D1 fallback bytes"
    UPLOADS ||--o{ USERS : "avatar_upload_id"
    UPLOADS ||--o{ TEAMS : "logo_upload_id"
    UPLOADS ||--o{ USERS : "owner"
    USERS ||--o{ ABUSE_REPORTS : "reports (reporter_id)"
    ADMIN_AUDIT_LOGS }o--|| USERS : "actor_id"

    USERS {
      int id PK
      text username UK
      text email UK
      int email_verified
      text display_name
      text bio
      int avatar_upload_id FK
      int home_city_id FK
      text locale
      int is_public
      int show_activity
      int notify_email
      int is_admin
      text role "user|admin|superadmin"
      text status "active|suspended|deleted"
      text suspended_reason
      int suspended_until
      int created_at
      int updated_at
    }
    SESSIONS {
      text id PK "sha256('session:'+token+':'+secret)"
      int user_id FK
      int created_at
      int expires_at
      int last_seen_at
      text ip_hmac "keyed HMAC, never raw IP"
      text user_agent
      int revoked_at
    }
    ADMIN_SESSIONS {
      text id PK "sha256('admin:'+token+':'+secret)"
      int user_id FK
      int created_at
      int expires_at
      int revoked_at
      int must_change
    }
    AUTH_OTPS {
      int id PK
      text email
      text purpose "login|admin_login"
      text code_hash "sha256"
      int created_at
      int expires_at
      int attempts
      int consumed_at
      text request_hmac
    }
    RATE_LIMITS {
      text bucket_key PK
      int window_start PK
      int count
      int expires_at
    }
    COUNTRIES {
      int id PK
      text cca2 UK
      text cca3 UK
      text ccn3
      text slug UK
      text name_en
      text name_fa "... name_ar..name_ru"
      text region
      text subregion
      text capital
      text flag_emoji
      real latitude
      real longitude
      real area_km2
      int is_independent
      int enabled
      int created_at
      int updated_at
    }
    CITIES {
      int id PK
      int country_id FK
      text slug UK
      text name
      text name_fa "... 12 locales"
      text ascii_name
      real latitude
      real longitude
      int population
      text timezone
      int geonames_id
      text source
      int is_capital
      int enabled
      int merged_into_id FK "self-ref when merged"
      int created_at
      int updated_at
    }
    CITY_ALIASES {
      int id PK
      int city_id FK
      text alias
      text norm
    }
    CITY_REDIRECTS {
      text old_slug PK
      int city_id FK
      int created_at
    }
    PARTICIPATION_EVENTS {
      int id PK
      text actor_kind "user|anonymous"
      int user_id FK
      text anon_session_hmac
      int city_id FK
      int country_id FK
      int team_id FK "event-time attribution"
      int accepted_at "epoch ms UTC"
      text utc_day
      int utc_hour
      text idempotency_key UK
      text source
      text request_id
      text attempt_id
    }
    CITY_STATS {
      int city_id PK,FK
      int score
      int last_event_at
      int updated_at
    }
    COUNTRY_STATS {
      int country_id PK,FK
      int score
      int last_event_at
      int updated_at
    }
    USER_STATS {
      int user_id PK,FK
      int score
      int last_event_at
      int updated_at
    }
    TEAMS {
      int id PK
      text slug UK
      text name
      text description
      int logo_upload_id FK
      int home_city_id FK
      int owner_id FK
      text status "active|suspended|archived"
      int created_at
      int updated_at
    }
    TEAM_MEMBERSHIPS {
      int id PK
      int team_id FK
      int user_id FK
      text role "owner|admin|member"
      int joined_at
      int left_at "NULL = active"
      int invited_by FK
    }
    TEAM_INVITATIONS {
      int id PK
      int team_id FK
      int invited_user_id FK
      int invited_by FK
      text token_hash UK
      text role
      int created_at
      int expires_at
      int accepted_at
      int rejected_at
      int revoked_at
    }
    TEAM_STATS {
      int team_id PK,FK
      int score
      int last_event_at
      int updated_at
    }
    CHALLENGES {
      int id PK
      text slug UK
      text kind "city|country|team|user"
      text title
      text description
      int starts_at
      int ends_at
      text status "upcoming|active|completed|cancelled"
      int created_by FK
      int finalized_at
      int created_at
      int updated_at
    }
    CHALLENGE_PARTICIPANTS {
      int id PK
      int challenge_id FK
      text entity_kind
      int entity_id
      int joined_at
    }
    CHALLENGE_RESULTS {
      int challenge_id PK,FK
      int rank PK
      text entity_kind
      int entity_id
      text entity_label
      int score
      int first_accept_at
      text snapshot_json
    }
    BADGES {
      int id PK
      text code UK
      text name_en
      text name_fa
      text description_en
      text description_fa
      text icon
    }
    USER_BADGES {
      int user_id PK,FK
      int badge_id PK,FK
      int awarded_at
      int event_id
    }
    UPLOADS {
      int id PK
      int owner_id FK
      text kind "avatar|team_logo"
      text object_key
      text mime
      int bytes
      int width
      int height
      text status "pending|approved|rejected|removed"
      int created_at
      int removed_at
      int removed_by FK
    }
    UPLOAD_BLOBS {
      int upload_id PK,FK
      blob data
    }
    ABUSE_REPORTS {
      int id PK
      int reporter_id FK
      text target_kind
      int target_id
      text reason
      text details
      text status "open|resolved|rejected"
      int created_at
      int resolved_at
      int resolved_by FK
      text resolution
    }
    ADMIN_AUDIT_LOGS {
      int id PK
      int actor_id FK
      text action
      text target_kind
      int target_id
      text reason
      text meta_json
      text request_id
      int created_at
    }
    FEATURE_FLAGS {
      text key PK
      text value
      int updated_at
      int updated_by FK
    }
    ANALYTICS_COUNTERS {
      int id PK
      text metric
      text reason
      text metric_day
      int count
    }
    SCHEMA_META {
      text key PK
      text value
    }
```

---

## 2. Table-by-table explanation & invariants

### 2.1 Identity and access

| Table | Role | Key invariants |
|---|---|---|
| **users** | Accounts (and admins — same table, distinguished by `is_admin`/`role`). | `username` and `email` are unique (email normalized to lowercase). `password` does not exist: login is OTP only. `status` gates participation; `suspended_until` allows timed suspensions. `avatar_upload_id` → `uploads.id`. |
| **sessions** | Active browser sessions. | `id` is **not** the token: it is `SHA-256("session:<raw-token>:<SESSION_SECRET>")`. A leaked DB cannot be replayed. Revocation is `revoked_at`. `ip_hmac` is a keyed HMAC (never the raw IP). |
| **admin_sessions** | Separate credential for `/api/v1/admin/*`. | Own table + own cookie (`fh_admin`), 12 h TTL. A user session can never authenticate admin routes and vice-versa. |
| **auth_otps** | One-time login codes. | Stored as `code_hash` (SHA-256). `attempts` is capped at 5 → `code_locked`. `consumed_at` makes a code single-use. `expires_at = created_at + 10 min`. A new `start` marks previous unused codes for the same email/purpose as consumed/invalid. `request_hmac` supports resend rate-limiting without storing emails in the rate-limit table. |
| **rate_limits** | Fixed-window counters. | Composite PK `(bucket_key, window_start)`. `bucket_key` is built from a keyed IP HMAC, a user id, or an email HMAC — never from a raw IP/email. Rows expire (`expires_at`) and are pruned by cron/cleanup. |

### 2.2 Geography

| Table | Role | Key invariants |
|---|---|---|
| **countries** | Canonical countries (250). | `cca2`/`cca3`/`slug` unique. Localized names for all 12 locales (`name_en`, `name_fa`, …). `enabled` allows disabling a country without deleting history. |
| **cities** | Canonical cities (3 021). | `slug` unique; `country_id` FK. `merged_into_id` self-reference marks a disabled duplicate that now points at its canonical city. Same-country invariant enforced by the admin merge route (`409 cross_country_merge`). |
| **city_aliases** | Alternate spellings (normalized `norm`). | Used for search/lookup without changing the canonical city. |
| **city_redirects** | `old_slug → city_id`. | Lets old links resolve to the merged target. Written atomically with the merge. |

### 2.3 The ledger and its aggregates

| Table | Role | Key invariants |
|---|---|---|
| **participation_events** | **Immutable, append-only ledger** of accepted events. | Each accepted event stores `actor_kind` (`user`/`anonymous`), the actor (`user_id` or `anon_session_hmac`), the resolved `city_id` + `country_id`, the **event-time** `team_id` (if the user had an active membership), `accepted_at` (ms UTC), `utc_day`/`utc_hour` buckets, `idempotency_key` (**unique**), `source`, `request_id`, `attempt_id`. A `BEFORE INSERT` trigger rejects an insert inside the actor's cooldown window; CHECK constraints ensure exactly one actor identity is populated. Rows are never updated or deleted (reconciliation relies on this). |
| **city_stats / country_stats / user_stats / team_stats** | 1:1 materialized aggregates for O(1) reads. | `score` equals `COUNT(*)` of the corresponding ledger slice; `last_event_at = MAX(accepted_at)`. Updated in the same transaction as the event, and fully rebuildable by `reconcile()`. `city_stats`/`country_stats`/`team_stats` are keyed by PK = the entity id. |

### 2.4 Teams

| Table | Role | Key invariants |
|---|---|---|
| **teams** | A team with a slug and an owner. | `slug` unique. `owner_id` → users. `status` ∈ active/suspended/archived. |
| **team_memberships** | Membership **intervals** (`joined_at`, nullable `left_at`). | A **partial unique index** `idx_membership_one_active (user_id) WHERE left_at IS NULL` guarantees at most one active team per user at the DB level. Membership history is never deleted — leaving sets `left_at`. |
| **team_invitations** | Single-use, expiring invitations. | Only `token_hash` is stored (not the token). `expires_at = created_at + 7 days`. Lifecycle flags `accepted_at`/`rejected_at`/`revoked_at`; accepting checks the invitee identity, expiry, single-use, and that the user has no other active membership. |

### 2.5 Challenges

| Table | Role | Key invariants |
|---|---|---|
| **challenges** | Timed competitions (`kind` ∈ city/country/team/user). | CHECK `ends_at > starts_at`. `status` ∈ upcoming/active/completed/cancelled. `finalized_at` marks the retained snapshot. |
| **challenge_participants** | Explicit opt-ins (team/user challenges; city/country participants are implicit). | `(challenge_id, entity_kind, entity_id)` is unique — no duplicate participation. |
| **challenge_results** | Immutable finalized snapshot per challenge/rank. | PK `(challenge_id, rank)`. `snapshot_json` retains the full row for audit. Re-finalization is a no-op (`finalized_at` already set). |

### 2.6 Achievements

| Table | Role | Key invariants |
|---|---|---|
| **badges** | Badge catalogue (6 seeded). | `code` unique; EN + FA names/descriptions; `icon` name. |
| **user_badges** | Awarded badges. | PK `(user_id, badge_id)` — awarding is `INSERT OR IGNORE` (idempotent, no duplicates). `event_id` records the triggering event when relevant. |

### 2.7 Moderation, uploads, audit, config

| Table | Role | Key invariants |
|---|---|---|
| **uploads** | Metadata of uploaded avatar/logo images. | Owner-scoped; `mime` validated by magic bytes; `status` moderation state; `removed_at/by` soft delete. |
| **upload_blobs** | Fallback bytes when R2 is not bound. | PK `upload_id`; deleted together with the upload. |
| **abuse_reports** | Reports against users/teams/cities/challenges. | `status` ∈ open/resolved/rejected; `resolved_by` + `resolution` record the outcome. |
| **admin_audit_logs** | Append-only audit trail for every admin/team-critical action. | `actor_id`, `action` (e.g. `city.merge`, `challenge.cancel`, `team.transfer_ownership`, `user.suspend`), `target_kind`/`target_id`, `reason`, `meta_json`, `request_id`, `created_at`. Never updated or deleted. |
| **feature_flags** | Runtime toggles (`anonymous_participation`, …). | `key` PK, `value` is `'true'`/`'false'`. Changed only by admins; audited. |
| **analytics_counters** | Privacy-preserving aggregate counters. | Unique `(metric, reason, metric_day)`; no per-user rows, no raw IPs. `reason` buckets rejections. |
| **schema_meta** | Migration/marker metadata. | `schema_version`; `demo_seed` marks a seeded demo DB (read by `/config`). |

---

## 3. Relationship summary (cardinality cheatsheet)

```
countries 1 ──── ∞ cities
cities    1 ──── ∞ participation_events        (city_id)
countries 1 ──── ∞ participation_events        (country_id)
users     1 ──── ∞ participation_events        (user_id, actor_kind='user')
teams     1 ──── ∞ participation_events        (team_id, event-time)
users     1 ──── ∞ sessions   |  1 ──── ∞ admin_sessions
users     1 ──── ∞ team_memberships  ∞ ──── 1 teams     (≤1 active per user via partial unique index)
teams     1 ──── ∞ team_invitations
challenges 1 ──── ∞ challenge_participants
challenges 1 ──── ∞ challenge_results   (PK = challenge_id + rank)
users     ∞ ──── ∞ badges   via user_badges
uploads   1 ──── 0..1 upload_blobs
upload    ∞ ──── 1 users/teams (avatar/logo, nullable)
```

---

## 4. Indexes and constraints of note

- `idx_membership_one_active (user_id) WHERE left_at IS NULL` — **one active team per user**.
- `UNIQUE(participation_events.idempotency_key)` — retries never double-count.
- Trigger on `participation_events` — **concurrency-safe cooldown** (a second insert inside the
  window is rejected at the DB level, not only in application code).
- `UNIQUE(challenge_participants.challenge_id, entity_kind, entity_id)` — no duplicate challenge entry.
- `UNIQUE(city_redirects.old_slug)` — deterministic redirect resolution.
- `UNIQUE(rate_limits.bucket_key, window_start)` — atomic counter upserts.
- `UNIQUE(analytics_counters.metric, reason, metric_day)` — atomic daily counters.
- `idx_sessions_user (user_id, expires_at)`, `idx_audit_time (created_at DESC)` — hot read paths.

---

## 5. Data lifecycle / retention

| Data | Lifecycle |
|---|---|
| OTP codes | Expire after 10 min; consumed on use; prune old rows periodically. |
| Sessions | `revoked_at` on logout; expire after 30 days (user) / 12 hours (admin). |
| Rate-limit rows | Expire via `expires_at`; cleaned up by cron/`cleanupRateLimits`. |
| Invitations | Expire after 7 days; retained (with `expires_at`) for audit. |
| Participation events | **Permanent, immutable.** Never rewritten or deleted; a city merge preserves every event. |
| Aggregates | Derived; can be rebuilt from the ledger at any time (`reconcile --apply`). |
| Audit logs | Permanent, append-only. |
| Uploads | Soft-delete (`removed_at`), bytes removed from R2/best-effort. |
| User deletion | `users.status = 'deleted'` + session revocation; ledger events remain for integrity. |
