/**
 * Read-side queries: geography, leaderboards, profiles, map summary.
 * All values come from the database ledger/aggregates — never hard-coded.
 */
import type { D1Database } from '../db/adapter.ts';
import { AppError } from '../../../../packages/shared/errors.ts';
import type { Locale } from '../../../../packages/shared/constants.ts';
import { rankRows, scoreBucket, prominence } from '../domain/ranking.ts';

export type LeaderboardType = 'cities' | 'countries' | 'teams' | 'users';

interface CountryRow {
  id: number; cca2: string; cca3: string; ccn3: string; slug: string; name_en: string;
  name_fa: string; name_ar: string; name_es: string; name_fr: string; name_de: string; name_pt: string;
  name_tr: string; name_hi: string; name_zh: string; name_ja: string; name_ru: string;
  region: string; subregion: string; capital: string; flag_emoji: string;
  latitude: number | null; longitude: number | null; area_km2: number | null; is_independent: number;
}

interface CityRow {
  id: number; country_id: number; slug: string; name: string; name_fa: string; name_ar: string;
  latitude: number; longitude: number; population: number; is_capital: number;
}

const LOCALE_NAME_FALLBACKS: Record<string, string> = {
  fa: 'name_fa', ar: 'name_ar', es: 'name_es', fr: 'name_fr', de: 'name_de', pt: 'name_pt',
  tr: 'name_tr', hi: 'name_hi', zh: 'name_zh', ja: 'name_ja', ru: 'name_ru',
};

export function localizedName(locale: string, row: Record<string, unknown>, fallbackKey = 'name'): string {
  const col = LOCALE_NAME_FALLBACKS[locale];
  if (col && typeof row[col] === 'string' && (row[col] as string).trim() !== '') return row[col] as string;
  return String(row[fallbackKey] ?? row.name_en ?? row.name ?? '');
}

/* ------------------------------------------------------------------------- */
/* Geography                                                                  */
/* ------------------------------------------------------------------------- */
export async function listCountries(db: D1Database): Promise<{ id: number; cca2: string; slug: string; name: string; name_fa: string }[]> {
  const rows = await db.prepare(
    `SELECT id, cca2, slug, name_en, name_fa FROM countries WHERE enabled = 1 ORDER BY name_en`
  ).all<Record<string, unknown>>();
  return rows.results.map((r) => ({ id: Number(r.id), cca2: String(r.cca2), slug: String(r.slug), name: String(r.name_en), name_fa: String(r.name_fa) }));
}

export async function getCountryBySlug(db: D1Database, slug: string) {
  const row = await db.prepare(
    `SELECT co.*, COALESCE(cs.score, 0) AS score, cs.last_event_at
       FROM countries co LEFT JOIN country_stats cs ON cs.country_id = co.id
      WHERE co.slug = ? AND co.enabled = 1`
  ).bind(slug).first<CountryRow & { score: number; last_event_at: number | null }>();
  if (!row) return null;
  const rank = await db.prepare(
    `SELECT COUNT(*) + 1 AS rank FROM (
       SELECT co.id, COALESCE(cs.score, 0) AS score, cs.last_event_at FROM countries co
       LEFT JOIN country_stats cs ON cs.country_id = co.id WHERE co.enabled = 1
     ) x
     WHERE x.score > ? OR (x.score = ? AND (x.last_event_at IS NOT NULL AND (? IS NULL OR x.last_event_at < ?) OR (x.last_event_at = ? AND x.id < ?)))`
  ).bind(row.score, row.score, row.last_event_at, row.last_event_at, row.last_event_at, row.id).first<{ rank: number }>();
  const cities = await db.prepare(
    `SELECT c.id, c.slug, c.name, c.name_fa, c.name_ar, c.name_es, c.name_fr, c.name_de, c.name_pt, c.name_tr, c.name_hi, c.name_zh, c.name_ja, c.name_ru,
            c.latitude, c.longitude, c.population, c.is_capital, COALESCE(cs.score, 0) AS score
       FROM cities c LEFT JOIN city_stats cs ON cs.city_id = c.id
      WHERE c.country_id = ? AND c.enabled = 1 AND c.merged_into_id IS NULL
      ORDER BY cs.score DESC NULLS LAST, c.population DESC LIMIT 60`
  ).bind(row.id).all<Record<string, unknown>>();
  const totalCities = await db.prepare(
    `SELECT COUNT(*) AS c FROM cities WHERE country_id = ? AND enabled = 1 AND merged_into_id IS NULL`
  ).bind(row.id).first<{ c: number }>();
  return { ...row, rank: rank?.rank ?? null, cities: cities.results, cityCount: totalCities?.c ?? 0 };
}

export interface CityDetail {
  id: number; country_id: number; slug: string; name: string; name_fa: string; name_ar: string;
  latitude: number; longitude: number; population: number; is_capital: number;
  country_slug: string; country_name: string; country_name_fa: string; country_flag: string; country_cca2: string;
  score: number; last_event_at: number | null; rank: number | null;
  recent: Record<string, unknown>[]; canonicalSlug: string; redirectedFrom: string | null;
  [k: string]: unknown;
}

export async function getCityBySlug(db: D1Database, slug: string): Promise<CityDetail | null> {
  // Resolve aliases / redirects from merges first.
  let city = await db.prepare(
    `SELECT c.*, co.slug AS country_slug, co.name_en AS country_name, co.name_fa AS country_name_fa, co.flag_emoji AS country_flag, co.cca2 AS country_cca2
       FROM cities c JOIN countries co ON co.id = c.country_id
      WHERE c.slug = ? AND c.enabled = 1`
  ).bind(slug).first<Record<string, unknown>>();
  let canonicalSlug = slug;
  if (!city) {
    const redirect = await db.prepare(`SELECT city_id FROM city_redirects WHERE old_slug = ?`).bind(slug).first<{ city_id: number }>();
    if (redirect) {
      city = await db.prepare(
        `SELECT c.*, co.slug AS country_slug, co.name_en AS country_name, co.name_fa AS country_name_fa, co.flag_emoji AS country_flag, co.cca2 AS country_cca2
           FROM cities c JOIN countries co ON co.id = c.country_id WHERE c.id = ?`
      ).bind(redirect.city_id).first<Record<string, unknown>>();
      if (city) canonicalSlug = String(city.slug);
    }
  }
  if (!city) return null;
  if (city.merged_into_id != null) {
    const target = await db.prepare(`SELECT slug FROM cities WHERE id = ?`).bind(city.merged_into_id).first<{ slug: string }>();
    if (target) {
      const resolved = await getCityBySlug(db, target.slug);
      if (resolved) return { ...resolved, redirectedFrom: canonicalSlug };
    }
  }
  const stats = await db.prepare(`SELECT score, last_event_at FROM city_stats WHERE city_id = ?`).bind(city.id).first<{ score: number; last_event_at: number | null }>();
  const score = stats?.score ?? 0;
  const lastAt = stats?.last_event_at ?? null;
  const rankRow = await db.prepare(
    `SELECT COUNT(*) + 1 AS rank FROM (
       SELECT c.id, COALESCE(cs.score, 0) AS score, cs.last_event_at FROM cities c
       LEFT JOIN city_stats cs ON cs.city_id = c.id WHERE c.enabled = 1 AND c.merged_into_id IS NULL
     ) x
     WHERE x.score > ? OR (x.score = ? AND (x.last_event_at IS NOT NULL AND (? IS NULL OR x.last_event_at < ?) OR (x.last_event_at = ? AND x.id < ?)))`
  ).bind(score, score, lastAt, lastAt, lastAt, city.id).first<{ rank: number }>();

  const recent = await db.prepare(
    `SELECT e.id, e.accepted_at, e.actor_kind, COALESCE(u.username, '') AS username
       FROM participation_events e LEFT JOIN users u ON u.id = e.user_id
      WHERE e.city_id = ? ORDER BY e.accepted_at DESC LIMIT 12`
  ).bind(city.id).all<Record<string, unknown>>();

  return {
    ...(city as unknown as CityDetail),
    score, last_event_at: lastAt, rank: rankRow?.rank ?? null,
    recent: recent.results, canonicalSlug, redirectedFrom: canonicalSlug !== slug ? slug : null,
  };
}

export interface CitySearchResult {
  slug: string; name: string; name_fa: string; countrySlug: string; countryName: string; countryNameFa: string;
  flag: string; cca2: string; latitude: number; longitude: number; population: number; score: number; isCapital: boolean;
}

export async function searchCities(db: D1Database, q: string, limit = 12): Promise<CitySearchResult[]> {
  const query = q.trim();
  if (query.length < 1) return [];
  const like = `%${query.toLowerCase().replace(/[%_]/g, '')}%`;
  const rows = await db.prepare(
    `SELECT c.slug, c.name, c.name_fa, c.latitude, c.longitude, c.population, c.is_capital,
            co.slug AS country_slug, co.name_en AS country_name, co.name_fa AS country_name_fa, co.flag_emoji, co.cca2,
            COALESCE(cs.score, 0) AS score
       FROM cities c
       JOIN countries co ON co.id = c.country_id
       LEFT JOIN city_stats cs ON cs.city_id = c.id
      WHERE c.enabled = 1 AND c.merged_into_id IS NULL AND co.enabled = 1
        AND (lower(c.name) LIKE ? OR lower(c.name_fa) LIKE ? OR lower(c.slug) LIKE ? OR lower(c.ascii_name) LIKE ?
             OR EXISTS (SELECT 1 FROM city_aliases ca WHERE ca.city_id = c.id AND ca.norm LIKE ?))
      ORDER BY (lower(c.name) = ?) DESC, (lower(c.name) LIKE ?) DESC, c.population DESC LIMIT ?`
  ).bind(like, like, like, like, like, query.toLowerCase(), `${query.toLowerCase()}%`, limit).all<Record<string, unknown>>();
  return rows.results.map((r) => ({
    slug: String(r.slug), name: String(r.name), name_fa: String(r.name_fa || ''),
    countrySlug: String(r.country_slug), countryName: String(r.country_name), countryNameFa: String(r.country_name_fa || ''),
    flag: String(r.flag_emoji || ''), cca2: String(r.cca2 || ''), latitude: Number(r.latitude), longitude: Number(r.longitude),
    population: Number(r.population), score: Number(r.score), isCapital: !!r.is_capital,
  }));
}

export async function searchCountries(db: D1Database, q: string, limit = 8) {
  const query = q.trim();
  if (!query) return [];
  const like = `%${query.toLowerCase().replace(/[%_]/g, '')}%`;
  const rows = await db.prepare(
    `SELECT co.slug, co.cca2, co.name_en, co.name_fa, co.flag_emoji, co.capital, co.latitude, co.longitude, COALESCE(cs.score, 0) AS score
       FROM countries co LEFT JOIN country_stats cs ON cs.country_id = co.id
      WHERE co.enabled = 1 AND (lower(co.name_en) LIKE ? OR lower(co.name_fa) LIKE ? OR lower(co.slug) LIKE ? OR lower(co.cca2) = ?)
      ORDER BY (lower(co.name_en) = ?) DESC, (lower(co.name_en) LIKE ?) DESC, cs.score DESC NULLS LAST LIMIT ?`
  ).bind(like, like, like, query.toLowerCase(), query.toLowerCase(), `${query.toLowerCase()}%`, limit).all<Record<string, unknown>>();
  return rows.results.map((r) => ({
    slug: String(r.slug), cca2: String(r.cca2), name: String(r.name_en), name_fa: String(r.name_fa || ''),
    flag: String(r.flag_emoji || ''), capital: String(r.capital || ''), latitude: Number(r.latitude), longitude: Number(r.longitude), score: Number(r.score),
  }));
}

/* ------------------------------------------------------------------------- */
/* Leaderboards                                                               */
/* ------------------------------------------------------------------------- */
export interface LeaderboardRow {
  rank: number; id: number; slug: string; name: string; name_fa?: string;
  score: number; reachedAt: number | null; extra: Record<string, unknown>;
  /** Localized display names keyed by locale code (en is always present, others when available). */
  names?: Record<string, string>;
}

export async function getLeaderboard(
  db: D1Database,
  type: LeaderboardType,
  opts: { page?: number; pageSize?: number; countrySlug?: string; teamSlug?: string; includeZero?: boolean } = {},
): Promise<{ type: LeaderboardType; rows: LeaderboardRow[]; page: number; pageSize: number; total: number }> {
  const page = Math.max(1, opts.page ?? 1);
  const pageSize = Math.min(100, Math.max(1, opts.pageSize ?? 25));
  const offset = (page - 1) * pageSize;

  type RawRow = { id: number; slug: string; name: string; name_fa: string | null; score: number; reached: number | null; extra: Record<string, unknown> | null; names: Record<string, string> };
  let raw: RawRow[] = [];
  let total = 0;

  if (type === 'cities') {
    const filter = opts.countrySlug ? `AND co.slug = ?` : '';
    const params: unknown[] = opts.countrySlug ? [opts.countrySlug] : [];
    const countRow = await db.prepare(
      `SELECT COUNT(*) AS c FROM cities c JOIN countries co ON co.id = c.country_id WHERE c.enabled = 1 AND c.merged_into_id IS NULL AND co.enabled = 1 ${filter}`
    ).bind(...params).first<{ c: number }>();
    total = countRow?.c ?? 0;
    // Deterministic ordering: score DESC, first reaching time ASC, id ASC.
    const rows = await db.prepare(
      `SELECT c.id, c.slug, c.name, c.name_fa, c.name_ar, c.name_es, c.name_fr, c.name_de, c.name_pt, c.name_tr,
              c.name_hi, c.name_zh, c.name_ja, c.name_ru,
              COALESCE(cs.score, 0) AS score, cs.last_event_at AS reached,
              json_object('countrySlug', co.slug, 'countryName', co.name_en, 'countryNameFa', co.name_fa,
                          'countryNameAr', co.name_ar, 'countryNameEs', co.name_es, 'countryNameFr', co.name_fr,
                          'countryNameDe', co.name_de, 'countryNamePt', co.name_pt, 'countryNameTr', co.name_tr,
                          'countryNameHi', co.name_hi, 'countryNameZh', co.name_zh, 'countryNameJa', co.name_ja,
                          'countryNameRu', co.name_ru, 'countryCca2', co.cca2,
                          'flag', co.flag_emoji, 'population', c.population, 'isCapital', c.is_capital) AS extra
         FROM cities c JOIN countries co ON co.id = c.country_id LEFT JOIN city_stats cs ON cs.city_id = c.id
        WHERE c.enabled = 1 AND c.merged_into_id IS NULL AND co.enabled = 1 ${filter}
        ORDER BY score DESC, CASE WHEN cs.last_event_at IS NULL THEN 1 ELSE 0 END, cs.last_event_at ASC, c.id ASC
        LIMIT ? OFFSET ?`
    ).bind(...params, pageSize, offset).all<Record<string, unknown>>();
    raw = rows.results.map(mapRaw);
  } else if (type === 'countries') {
    const countRow = await db.prepare(`SELECT COUNT(*) AS c FROM countries WHERE enabled = 1`).first<{ c: number }>();
    total = countRow?.c ?? 0;
    const rows = await db.prepare(
      `SELECT co.id, co.slug, co.name_en AS name, co.name_fa, co.name_ar, co.name_es, co.name_fr, co.name_de, co.name_pt,
              co.name_tr, co.name_hi, co.name_zh, co.name_ja, co.name_ru,
              COALESCE(cs.score, 0) AS score, cs.last_event_at AS reached,
              json_object('cca2', co.cca2, 'flag', co.flag_emoji, 'capital', co.capital, 'region', co.region) AS extra
         FROM countries co LEFT JOIN country_stats cs ON cs.country_id = co.id
        WHERE co.enabled = 1
        ORDER BY score DESC, CASE WHEN cs.last_event_at IS NULL THEN 1 ELSE 0 END, cs.last_event_at ASC, co.id ASC
        LIMIT ? OFFSET ?`
    ).bind(pageSize, offset).all<Record<string, unknown>>();
    raw = rows.results.map(mapRaw);
  } else if (type === 'teams') {
    const countRow = await db.prepare(`SELECT COUNT(*) AS c FROM teams WHERE status <> 'suspended'`).first<{ c: number }>();
    total = countRow?.c ?? 0;
    const rows = await db.prepare(
      `SELECT t.id, t.slug, t.name, NULL AS name_fa, COALESCE(ts.score, 0) AS score, ts.last_event_at AS reached,
              json_object('members', (SELECT COUNT(*) FROM team_memberships m WHERE m.team_id = t.id AND m.left_at IS NULL), 'description', t.description) AS extra
         FROM teams t LEFT JOIN team_stats ts ON ts.team_id = t.id
        WHERE t.status <> 'suspended'
        ORDER BY score DESC, CASE WHEN ts.last_event_at IS NULL THEN 1 ELSE 0 END, ts.last_event_at ASC, t.id ASC
        LIMIT ? OFFSET ?`
    ).bind(pageSize, offset).all<Record<string, unknown>>();
    raw = rows.results.map(mapRaw);
  } else {
    const countRow = await db.prepare(`SELECT COUNT(*) AS c FROM users WHERE status = 'active' AND is_public = 1`).first<{ c: number }>();
    total = countRow?.c ?? 0;
    const rows = await db.prepare(
      `SELECT u.id, u.username AS slug, COALESCE(NULLIF(u.display_name, ''), u.username) AS name, NULL AS name_fa,
              COALESCE(us.score, 0) AS score, us.last_event_at AS reached,
              json_object('username', u.username, 'homeCity', (SELECT c.name FROM cities c WHERE c.id = u.home_city_id)) AS extra
         FROM users u LEFT JOIN user_stats us ON us.user_id = u.id
        WHERE u.status = 'active' AND u.is_public = 1
        ORDER BY score DESC, CASE WHEN us.last_event_at IS NULL THEN 1 ELSE 0 END, us.last_event_at ASC, u.id ASC
        LIMIT ? OFFSET ?`
    ).bind(pageSize, offset).all<Record<string, unknown>>();
    raw = rows.results.map(mapRaw);
  }

  const sorted = rankRows(raw.map((r) => ({ id: r.id, score: r.score, reachedAt: r.reached, slug: r.slug, name: r.name, name_fa: r.name_fa || '', extra: r.extra || {} })));
  const namesById = new Map(raw.map((r) => [r.id, r.names]));
  // recompute absolute ranks for pagination
  const rows: LeaderboardRow[] = sorted.map((r, i) => ({
    rank: offset + i + 1,
    id: r.id, slug: r.slug, name: r.name, name_fa: r.name_fa, score: r.score, reachedAt: r.reachedAt, extra: r.extra,
    names: namesById.get(r.id) ?? { en: r.name },
  }));
  return { type, rows, page, pageSize, total };
}

const NAME_LOCALES = ['fa', 'ar', 'es', 'fr', 'de', 'pt', 'tr', 'hi', 'zh', 'ja', 'ru'] as const;

function mapRaw(r: Record<string, unknown>): { id: number; slug: string; name: string; name_fa: string | null; score: number; reached: number | null; extra: Record<string, unknown> | null; names: Record<string, string> } {
  let extra: Record<string, unknown> | null = null;
  if (typeof r.extra === 'string') { try { extra = JSON.parse(r.extra); } catch { extra = null; } }
  else if (r.extra && typeof r.extra === 'object') extra = r.extra as Record<string, unknown>;
  const names: Record<string, string> = { en: String(r.name ?? '') };
  for (const loc of NAME_LOCALES) {
    const v = r[`name_${loc}`];
    if (typeof v === 'string' && v.trim() !== '') names[loc] = v;
  }
  return {
    id: Number(r.id), slug: String(r.slug), name: String(r.name),
    name_fa: r.name_fa == null ? null : String(r.name_fa),
    score: Number(r.score), reached: r.reached == null ? null : Number(r.reached), extra, names,
  };
}

/* ------------------------------------------------------------------------- */
/* Map summary                                                                */
/* ------------------------------------------------------------------------- */
export interface MapSummary {
  generatedAt: number;
  maxScore: number;
  totalScore: number;
  countries: { cca2: string; ccn3: string; slug: string; score: number; bucket: number; prominence: number; activeCities: number }[];
  cities: { slug: string; name: string; nameFa: string; countryCca2: string; latitude: number; longitude: number; score: number; prominence: number }[];
}

export async function getMapSummary(db: D1Database, nowMs: number): Promise<MapSummary> {
  const countries = await db.prepare(
    `SELECT co.cca2, co.ccn3, co.slug, COALESCE(cs.score, 0) AS score,
            (SELECT COUNT(*) FROM cities c WHERE c.country_id = co.id AND c.enabled = 1 AND c.merged_into_id IS NULL) AS city_count
       FROM countries co LEFT JOIN country_stats cs ON cs.country_id = co.id WHERE co.enabled = 1`
  ).all<{ cca2: string; ccn3: string; slug: string; score: number; city_count: number }>();
  const maxRow = await db.prepare(`SELECT COALESCE(MAX(score), 0) AS m, COALESCE(SUM(score), 0) AS t FROM country_stats`).first<{ m: number; t: number }>();
  const maxScore = maxRow?.m ?? 0;
  const cities = await db.prepare(
    `SELECT c.slug, c.name, c.name_fa, co.cca2, c.latitude, c.longitude, COALESCE(cs.score, 0) AS score
       FROM cities c JOIN countries co ON co.id = c.country_id LEFT JOIN city_stats cs ON cs.city_id = c.id
      WHERE c.enabled = 1 AND c.merged_into_id IS NULL AND co.enabled = 1 AND cs.score > 0
      ORDER BY cs.score DESC LIMIT 250`
  ).all<{ slug: string; name: string; name_fa: string; cca2: string; latitude: number; longitude: number; score: number }>();

  return {
    generatedAt: nowMs,
    maxScore,
    totalScore: maxRow?.t ?? 0,
    countries: countries.results.map((c) => ({
      cca2: c.cca2, ccn3: c.ccn3, slug: c.slug, score: c.score,
      bucket: scoreBucket(c.score, maxScore), prominence: prominence(c.score), activeCities: c.city_count,
    })),
    cities: cities.results.map((c) => ({
      slug: c.slug, name: c.name, nameFa: c.name_fa, countryCca2: c.cca2,
      latitude: c.latitude, longitude: c.longitude, score: c.score, prominence: prominence(c.score),
    })),
  };
}

/* ------------------------------------------------------------------------- */
/* Public profiles                                                            */
/* ------------------------------------------------------------------------- */
function numberOrZero(v: unknown): number { const n = Number(v); return Number.isFinite(n) ? n : 0; }

export async function getPublicProfile(db: D1Database, username: string) {
  const user = await db.prepare(
    `SELECT u.id, u.username, u.display_name, u.bio, u.locale, u.is_public, u.show_activity, u.created_at,
            u.home_city_id, (SELECT slug FROM cities WHERE id = u.home_city_id) AS home_city_slug,
            (SELECT name FROM cities WHERE id = u.home_city_id) AS home_city_name,
            COALESCE(us.score, 0) AS score, us.last_event_at,
            (SELECT COALESCE(ts.score, 0) FROM team_memberships tm LEFT JOIN team_stats ts ON ts.team_id = tm.team_id
              WHERE tm.user_id = u.id AND tm.left_at IS NULL) AS team_score,
            (SELECT t.slug FROM team_memberships tm JOIN teams t ON t.id = tm.team_id WHERE tm.user_id = u.id AND tm.left_at IS NULL) AS team_slug,
            (SELECT t.name FROM team_memberships tm JOIN teams t ON t.id = tm.team_id WHERE tm.user_id = u.id AND tm.left_at IS NULL) AS team_name,
            u.avatar_upload_id, (SELECT object_key FROM uploads WHERE id = u.avatar_upload_id AND status = 'approved') AS avatar_key
       FROM users u LEFT JOIN user_stats us ON us.user_id = u.id
      WHERE u.username = ? AND u.status = 'active'`
  ).bind(username).first<Record<string, unknown>>();
  if (!user) return null;

  // Rank among public users (same deterministic ordering as the leaderboard)
  const rankRow = await db.prepare(
    `SELECT COUNT(*) + 1 AS rank FROM (
       SELECT u.id, COALESCE(us.score, 0) AS score, us.last_event_at AS reached FROM users u
       LEFT JOIN user_stats us ON us.user_id = u.id WHERE u.status = 'active' AND u.is_public = 1
     ) x
     WHERE x.score > ? OR (x.score = ? AND (x.reached IS NOT NULL AND (? IS NULL OR x.reached < ?) OR (x.reached = ? AND x.id < ?)))`
  ).bind(numberOrZero(user.score), numberOrZero(user.score), user.last_event_at, user.last_event_at, user.last_event_at, user.id).first<{ rank: number }>();

  const badges = await db.prepare(
    `SELECT b.code, b.name_en, b.name_fa, b.description_en, b.description_fa, b.icon, ub.awarded_at
       FROM user_badges ub JOIN badges b ON b.id = ub.badge_id WHERE ub.user_id = ? ORDER BY ub.awarded_at DESC`
  ).bind(user.id).all<Record<string, unknown>>();

  let history: Record<string, unknown>[] = [];
  if (user.show_activity) {
    const rows = await db.prepare(
      `SELECT e.id, e.accepted_at, c.slug AS city_slug, c.name AS city_name, c.name_fa AS city_name_fa,
              co.flag_emoji AS country_flag, co.slug AS country_slug
         FROM participation_events e JOIN cities c ON c.id = e.city_id JOIN countries co ON co.id = e.country_id
        WHERE e.actor_kind = 'user' AND e.user_id = ? ORDER BY e.accepted_at DESC LIMIT 20`
    ).bind(user.id).all<Record<string, unknown>>();
    history = rows.results;
  }
  // Never expose email / private settings.
  return {
    id: user.id, username: user.username, display_name: user.display_name, bio: user.bio,
    created_at: user.created_at, home_city_slug: user.home_city_slug, home_city_name: user.home_city_name,
    score: numberOrZero(user.score), last_event_at: user.last_event_at, rank: rankRow?.rank ?? null,
    team_slug: user.team_slug, team_name: user.team_name, team_score: user.team_score,
    avatar_url: user.avatar_key ? `/media/${String(user.avatar_key)}` : null,
    badges: badges.results, history, is_public: !!user.is_public, show_activity: !!user.show_activity,
  };
}

export async function requirePublicProfile(db: D1Database, username: string) {
  const profile = await getPublicProfile(db, username);
  if (!profile) throw new AppError(404, 'not_found', 'User not found');
  if (!profile.is_public) {
    // Private profile: expose only username/display name/avatar.
    return { private: true as const, username: profile.username, display_name: profile.display_name, avatar_url: profile.avatar_url };
  }
  return { private: false as const, ...profile };
}
