/**
 * Geography & leaderboard routes:
 *   GET /api/v1/countries
 *   GET /api/v1/countries/:slug
 *   GET /api/v1/cities
 *   GET /api/v1/cities/:slug
 *   GET /api/v1/cities/:slug/score
 *   GET /api/v1/search?q=
 *   GET /api/v1/map/summary
 *   GET /api/v1/map/countries
 *   GET /api/v1/map/cities
 *   GET /api/v1/leaderboards/:type
 */
import { Hono } from 'hono';
import type { AppBindings } from '../utils.ts';
import { dbOf } from '../middleware/context.ts';
import { AppError } from '../../../../packages/shared/errors.ts';
import {
  listCountries, getCountryBySlug, getCityBySlug, searchCities, searchCountries,
  getLeaderboard, getMapSummary, localizedName,
} from '../services/queries.ts';
import { normalizeLocale } from '../../../../packages/shared/i18n-util.ts';

export const geoRoutes = new Hono<AppBindings>();

geoRoutes.get('/countries', async (c) => {
  return c.json({ countries: await listCountries(dbOf(c)) });
});

geoRoutes.get('/countries/:slug', async (c) => {
  const db = dbOf(c);
  const locale = normalizeLocale(c.req.query('locale'));
  const country = await getCountryBySlug(db, c.req.param('slug'));
  if (!country) throw new AppError(404, 'not_found', 'Country not found');
  return c.json({
    ...country,
    name: localizedName(locale, country as unknown as Record<string, unknown>, 'name_en'),
    cities: (country.cities as Record<string, unknown>[]).map((city) => ({
      ...city, display_name: localizedName(locale, city, 'name'),
    })),
  });
});

geoRoutes.get('/cities', async (c) => {
  const db = dbOf(c);
  const q = (c.req.query('q') || '').trim();
  const locale = normalizeLocale(c.req.query('locale'));
  if (q.length >= 1) {
    const cities = await searchCities(db, q, 20);
    return c.json({ cities: cities.map((city) => ({ ...city, display_name: localizedName(locale, city as unknown as Record<string, unknown>, 'name') })) });
  }
  const countrySlug = c.req.query('country');
  if (!countrySlug) return c.json({ cities: [] });
  const country = await db.prepare(`SELECT id FROM countries WHERE slug = ? AND enabled = 1`).bind(countrySlug).first<{ id: number }>();
  if (!country) return c.json({ cities: [] });
  const rows = await db.prepare(
    `SELECT c.slug, c.name, c.name_fa, c.latitude, c.longitude, c.population, c.is_capital, COALESCE(cs.score, 0) AS score
       FROM cities c LEFT JOIN city_stats cs ON cs.city_id = c.id
      WHERE c.country_id = ? AND c.enabled = 1 AND c.merged_into_id IS NULL
      ORDER BY c.population DESC LIMIT 200`
  ).bind(country.id).all<Record<string, unknown>>();
  return c.json({ cities: rows.results.map((r) => ({ ...r, display_name: localizedName(locale, r, 'name') })) });
});

geoRoutes.get('/cities/:slug', async (c) => {
  const db = dbOf(c);
  const locale = normalizeLocale(c.req.query('locale'));
  const city = await getCityBySlug(db, c.req.param('slug'));
  if (!city) throw new AppError(404, 'not_found', 'City not found');
  return c.json({ ...city, display_name: localizedName(locale, city as unknown as Record<string, unknown>, 'name') });
});

geoRoutes.get('/cities/:slug/score', async (c) => {
  const db = dbOf(c);
  const city = await getCityBySlug(db, c.req.param('slug'));
  if (!city) throw new AppError(404, 'not_found', 'City not found');
  return c.json({
    slug: city.slug, name: city.name, score: city.score, rank: city.rank,
    country: { slug: city.country_slug, name: city.country_name },
    last_event_at: city.last_event_at,
  });
});

geoRoutes.get('/search', async (c) => {
  const db = dbOf(c);
  const q = (c.req.query('q') || '').trim();
  const locale = normalizeLocale(c.req.query('locale'));
  if (!q) return c.json({ countries: [], cities: [] });
  if (q.length > 80) throw new AppError(400, 'validation_error', 'Query too long');
  const [countries, cities] = await Promise.all([searchCountries(db, q, 6), searchCities(db, q, 10)]);
  return c.json({
    countries: countries.map((x) => ({ ...x, display_name: localizedName(locale, x as unknown as Record<string, unknown>, 'name') })),
    cities: cities.map((x) => ({ ...x, display_name: localizedName(locale, x as unknown as Record<string, unknown>, 'name') })),
  });
});

async function cachedJson(c: { env: { CACHE?: KVNamespace }; req: { url: string } }, key: string, ttl: number, produce: () => Promise<unknown>, waitUntil?: (p: Promise<unknown>) => void) {
  const url = new URL(c.req.url);
  const fullKey = `${key}?${url.searchParams.toString()}`;
  if (c.env.CACHE) {
    try {
      const hit = await c.env.CACHE.get(fullKey, 'text');
      if (hit) return JSON.parse(hit);
    } catch { /* cache is best-effort */ }
  }
  const value = await produce();
  if (c.env.CACHE) {
    const p = c.env.CACHE.put(fullKey, JSON.stringify(value), { expirationTtl: ttl }).catch(() => {});
    if (waitUntil) waitUntil(p);
  }
  return value;
}

geoRoutes.get('/map/summary', async (c) => {
  const db = dbOf(c);
  const nowMs = c.get('nowMs');
  const data = await cachedJson(c, 'map:summary', 30, () => getMapSummary(db, nowMs), (p) => c.executionCtx?.waitUntil?.(p));
  return c.json(data);
});

geoRoutes.get('/map/countries', async (c) => {
  const db = dbOf(c);
  const nowMs = c.get('nowMs');
  const data = await cachedJson(c, 'map:countries', 30, async () => {
    const summary = await getMapSummary(db, nowMs);
    return { generatedAt: summary.generatedAt, maxScore: summary.maxScore, countries: summary.countries };
  }, (p) => c.executionCtx?.waitUntil?.(p));
  return c.json(data);
});

geoRoutes.get('/map/cities', async (c) => {
  const db = dbOf(c);
  const nowMs = c.get('nowMs');
  const data = await cachedJson(c, 'map:cities', 30, async () => {
    const summary = await getMapSummary(db, nowMs);
    return { generatedAt: summary.generatedAt, cities: summary.cities };
  }, (p) => c.executionCtx?.waitUntil?.(p));
  return c.json(data);
});

geoRoutes.get('/leaderboards/:type', async (c) => {
  const db = dbOf(c);
  const type = c.req.param('type');
  if (!['cities', 'countries', 'teams', 'users'].includes(type)) throw new AppError(400, 'validation_error', 'Unknown leaderboard type');
  const page = Number(c.req.query('page') || '1');
  const pageSize = Number(c.req.query('pageSize') || '25');
  const locale = normalizeLocale(c.req.query('locale'));
  const data = await cachedJson(c, `leaderboard:${type}`, 20, () => getLeaderboard(db, type as 'cities' | 'countries' | 'teams' | 'users', {
    page: Number.isFinite(page) ? page : 1, pageSize: Number.isFinite(pageSize) ? pageSize : 25,
    countrySlug: c.req.query('country') || undefined,
  }), (p) => c.executionCtx?.waitUntil?.(p));
  const lb = data as Awaited<ReturnType<typeof getLeaderboard>>;
  return c.json({
    ...lb,
    rows: lb.rows.map((r: { name: string; name_fa?: string; names?: Record<string, string>; extra?: Record<string, unknown> }) => {
      const names = r.names || { en: r.name };
      const display = names[locale] || names.en || r.name;
      const extra = { ...(r.extra || {}) };
      // Localize the country name carried on city rows for the requested locale.
      if (typeof extra.countryName === 'string') {
        const key = `countryName${locale === 'en' ? '' : locale.charAt(0).toUpperCase() + locale.slice(1)}`;
        const candidate = extra[key];
        if (typeof candidate === 'string' && candidate.trim() !== '') extra.countryName = candidate;
        // strip per-locale duplicates from the payload
        for (const k of Object.keys(extra)) if (/^countryName[A-Z]/.test(k) && !/^countryNameFa$/.test(k)) delete extra[k];
      }
      return { ...r, extra, names, display_name: display };
    }),
  });
});

geoRoutes.get('/stats/overview', async (c) => {
  const db = dbOf(c);
  const nowMs = c.get('nowMs');
  const [cities, countries, teams, users, events, acceptedToday] = await Promise.all([
    db.prepare(`SELECT COUNT(*) AS c FROM cities WHERE enabled = 1 AND merged_into_id IS NULL`).first<{ c: number }>(),
    db.prepare(`SELECT COUNT(*) AS c FROM countries WHERE enabled = 1`).first<{ c: number }>(),
    db.prepare(`SELECT COUNT(*) AS c FROM teams WHERE status <> 'suspended'`).first<{ c: number }>(),
    db.prepare(`SELECT COUNT(*) AS c FROM users WHERE status = 'active'`).first<{ c: number }>(),
    db.prepare(`SELECT COUNT(*) AS c FROM participation_events`).first<{ c: number }>(),
    db.prepare(`SELECT COUNT(*) AS c FROM participation_events WHERE accepted_at >= ?`).bind(nowMs - 86400000).first<{ c: number }>(),
  ]);
  const activeChallenge = await db.prepare(`SELECT slug, title, kind, starts_at, ends_at FROM challenges WHERE status = 'active' ORDER BY ends_at ASC LIMIT 1`).first<Record<string, unknown>>();
  const topCountry = await db.prepare(
    `SELECT co.slug, co.name_en, co.name_fa, co.flag_emoji, COALESCE(cs.score, 0) AS score
       FROM countries co LEFT JOIN country_stats cs ON cs.country_id = co.id WHERE co.enabled = 1
      ORDER BY score DESC, co.id ASC LIMIT 1`
  ).first<Record<string, unknown>>();
  return c.json({
    generatedAt: nowMs,
    counts: {
      cities: cities?.c ?? 0, countries: countries?.c ?? 0, teams: teams?.c ?? 0, users: users?.c ?? 0,
      acceptedEvents: events?.c ?? 0, acceptedLast24h: acceptedToday?.c ?? 0,
    },
    activeChallenge: activeChallenge ?? null,
    topCountry: topCountry ?? null,
  });
});
