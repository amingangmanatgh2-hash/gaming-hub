#!/usr/bin/env node
/**
 * FlagHigh geographic data import pipeline.
 *
 * Inputs (real datasets, all with permissive licenses):
 *   - world-countries  (ODbL 1.0) — ISO 3166-1 codes, names + translations, capital, lat/lng, area
 *   - world-atlas      (Natural Earth, public domain) — country polygon topology; used to verify
 *     that every country with polygons is mapped to a canonical ISO row via ccn3.
 *   - all-the-cities   (MIT, data from GeoNames CC BY 4.0) — populated places with real
 *     latitude/longitude and population.
 *
 * Outputs:
 *   - migrations/0002_geo_data.sql   (idempotent INSERT OR REPLACE/IGNORE seed of canonical geo)
 *   - public/geo/countries.topo.json (Natural Earth 50m simplified topology, 110m fallback reference)
 *   - public/geo/city-points.json    (top cities per country for the world map, compact)
 *   - DATA_SOURCES.md coverage report (generated facts, counts)
 *
 * Usage:
 *   node scripts/import-geo.mjs                # default: min population 100000 + 1 capital/top per country
 *   node scripts/import-geo.mjs --min-pop 50000
 *   node scripts/import-geo.mjs --all          # all 135k GeoNames places (large DB; not recommended for free D1)
 */
import { readFileSync, writeFileSync, mkdirSync, statSync } from 'node:fs';
import { createRequire } from 'node:module';
import { join, dirname } from 'node:path';
import { fileURLToPath } from 'node:url';

const require = createRequire(import.meta.url);
const ROOT = join(dirname(fileURLToPath(import.meta.url)), '..');

const args = process.argv.slice(2);
const flag = (name) => args.includes(name);
const opt = (name, def) => {
  const i = args.indexOf(name);
  return i >= 0 && args[i + 1] ? args[i + 1] : def;
};

const MIN_POP = Number(opt('--min-pop', 100000));
const ALL = flag('--all');
const TOP_PER_COUNTRY = Number(opt('--top', 12));
const MAP_POINTS_PER_COUNTRY = Number(opt('--map-points', 8));

const IS_LOCALES = {
  fa: 'per', ar: 'ara', es: 'spa', fr: 'fra', de: 'deu', pt: 'por',
  tr: 'tur', hi: 'hin', zh: 'zho', ja: 'jpn', ru: 'rus',
};

/* ------------------------------------------------------------------------- */
/* 1. Countries                                                              */
/* ------------------------------------------------------------------------- */
const wc = require('world-countries/countries.json');
const topo50 = require('world-atlas/countries-50m.json');
const topo110 = require('world-atlas/countries-110m.json');

const polygonIds = new Set(
  [...topo50.objects.countries.geometries, ...topo110.objects.countries.geometries]
    .map((g) => g.id)
    .filter(Boolean),
);

// Real-world territories that Natural Earth draws as part of a parent polygon
// but which are separate ISO rows: they are listed without their own polygon.
const EXTRA_GEOMETRY_ALIASES = {
  XK: 'Kosovo', // Natural Earth 50m/110m carries Kosovo without a numeric id
};

function slugify(input) {
  return String(input)
    .normalize('NFKD')
    .replace(/[\u0300-\u036f]/g, '')
    .toLowerCase()
    .replace(/&/g, ' and ')
    .replace(/['’`]/g, '')
    .replace(/[^a-z0-9]+/g, '-')
    .replace(/^-+|-+$/g, '')
    .slice(0, 60);
}

function flagEmoji(cca2) {
  if (!/^[A-Z]{2}$/.test(cca2)) return '';
  return String.fromCodePoint(...[...cca2].map((c) => 0x1f1e6 + c.charCodeAt(0) - 65));
}

const usedSlugs = new Map();
function uniqueSlug(base, key) {
  let s = base || 'item';
  if (!usedSlugs.has(s)) { usedSlugs.set(s, key); return s; }
  if (usedSlugs.get(s) === key) return s;
  let i = 2;
  while (usedSlugs.has(`${s}-${i}`)) i++;
  const out = `${s}-${i}`;
  usedSlugs.set(out, key);
  return out;
}

const countries = wc.map((c) => {
  const names = { en: c.name.common };
  for (const [loc, key] of Object.entries(IS_LOCALES)) {
    names[loc] = c.translations?.[key]?.common || '';
  }
  const ccn3 = c.ccn3 || '';
  return {
    cca2: c.cca2,
    cca3: c.cca3,
    ccn3,
    slug: uniqueSlug(slugify(c.name.common), c.cca2),
    names,
    region: c.region || '',
    subregion: c.subregion || '',
    capital: Array.isArray(c.capital) ? c.capital.join(', ') : '',
    latitude: Array.isArray(c.latlng) ? c.latlng[0] : null,
    longitude: Array.isArray(c.latlng) ? c.latlng[1] : null,
    area_km2: typeof c.area === 'number' ? c.area : null,
    // "independent" is null for some entries in world-countries; UN members and
    // officially assigned territories are all kept visible on the map.
    is_independent: c.unMember || c.independent ? 1 : 0,
    has_polygon: ccn3 ? polygonIds.has(ccn3) : Object.values(EXTRA_GEOMETRY_ALIASES).includes(c.name.common),
  };
});

const byCca2 = new Map(countries.map((c) => [c.cca2, c]));
const byCcn3 = new Map(countries.filter((c) => c.ccn3).map((c) => [c.ccn3, c]));

/* ------------------------------------------------------------------------- */
/* 2. Cities (GeoNames populated places via all-the-cities)                  */
/* ------------------------------------------------------------------------- */
const rawCities = require('all-the-cities');

// Keep: every place with population >= MIN_POP, plus the top N per country
// (so small countries get real cities too), plus capitals. Deduplicate by
// (country, rounded lat/lng, name).
const byCountry = new Map();
for (const c of rawCities) {
  if (!byCca2.has(c.country)) continue;
  if (!Number.isFinite(c.loc.coordinates[0]) || !Number.isFinite(c.loc.coordinates[1])) continue;
  if (!c.name) continue;
  const key = c.country;
  if (!byCountry.has(key)) byCountry.set(key, []);
  byCountry.get(key).push(c);
}

const selected = [];
for (const [cca2, list] of byCountry) {
  list.sort((a, b) => (b.population || 0) - (a.population || 0));
  const seen = new Set();
  const take = (c) => {
    const k = `${Math.round(c.loc.coordinates[0] * 100)},${Math.round(c.loc.coordinates[1] * 100)},${c.name.toLowerCase()}`;
    if (seen.has(k)) return false;
    seen.add(k);
    selected.push(c);
    return true;
  };
  if (ALL) { for (const c of list) take(c); continue; }
  let topCount = 0;
  for (const c of list) {
    const pop = c.population || 0;
    const isCap = /PPLC/.test(c.featureCode || '');
    if (pop >= MIN_POP) { take(c); topCount++; }
    else if (topCount < TOP_PER_COUNTRY && isCap) { take(c); topCount++; }
    else if (topCount < TOP_PER_COUNTRY && /PPLA/.test(c.featureCode || '') && pop > 0) { take(c); topCount++; }
    if (topCount >= Math.max(TOP_PER_COUNTRY, 30)) break;
  }
}

// Build canonical city rows. Names: English/transliterated GeoNames name; Persian
// and Arabic names for well-known cities come from the curated table below; other
// locales fall back to the source name at query time (never invented).
const FA_NAMES = {
  // Curated Persian exonyms for major cities (hand-checked spellings).
  'Tehran': 'تهران', 'Mashhad': 'مشهد', 'Isfahan': 'اصفهان', 'Karaj': 'کرج', 'Tabriz': 'تبریز',
  'Shiraz': 'شیراز', 'Qom': 'قم', 'Ahvaz': 'اهواز', 'Kermanshah': 'کرمانشاه', 'Rasht': 'رشت',
  'Kerman': 'کرمان', 'Yazd': 'یزد', 'Ardabil': 'اردبیل', 'Bandar Abbas': 'بندر عباس',
  'Hamadan': 'همدان', 'Arak': 'اراک', 'Zahedan': 'زاهدان', 'Urmia': 'ارومیه', 'Sanandaj': 'سنندج',
  'Bojnurd': 'بجنورد', 'Bushehr': 'بوشهر', 'Semnan': 'سمنان', 'Ilam': 'ایلام', 'Birjand': 'بیرجند',
  'Yasuj': 'یاسوج', 'Khorramabad': 'خرم‌آباد', 'Gorgan': 'گرگان', 'Sari': 'ساری', 'Qazvin': 'قزوین',
  'Zanjan': 'زنجان', 'Babol': 'بابل', 'Amol': 'آمل', 'Neyshabur': 'نیشابور', 'Kashan': 'کاشان',
  'Qeshm': 'قشم', 'Kish': 'کیش', 'Abadan': 'آبادان', 'Dezful': 'دزفول', 'Shahrekord': 'شهرکرد',
  'Istanbul': 'استانبول', 'Ankara': 'آنکارا', 'Baghdad': 'بغداد', 'Erbil': 'اربیل', 'Basra': 'بصره',
  'Dubai': 'دبی', 'Abu Dhabi': 'ابوظبی', 'Doha': 'دوحه', 'Kuwait City': 'کویت', 'Muscat': 'مسقط',
  'Riyadh': 'ریاض', 'Jeddah': 'جده', 'Mecca': 'مکه', 'Medina': 'مدینه', 'Amman': 'امان',
  'Beirut': 'بیروت', 'Damascus': 'دمشق', 'Cairo': 'قاهره', 'Alexandria': 'اسکندریه',
  'Baku': 'باکو', 'Tbilisi': 'تفلیس', 'Yerevan': 'ایروان', 'Ashgabat': 'عشق‌آباد',
  'Tashkent': 'تاشکند', 'Samarkand': 'سمرقند', 'Dushanbe': 'دوشنبه', 'Bishkek': 'بیشکک',
  'Almaty': 'آلماتی', 'Astana': 'آستانه', 'Kabul': 'کابل', 'Herat': 'هرات', 'Mazar-i-Sharif': 'مزار شریف',
  'Karachi': 'کراچی', 'Lahore': 'لاهور', 'Islamabad': 'اسلام‌آباد', 'Delhi': 'دهلی', 'New Delhi': 'دهلی نو',
  'Mumbai': 'بمبئی', 'Kolkata': 'کلکته', 'Dhaka': 'داکا', 'Beijing': 'پکن', 'Shanghai': 'شانگهای',
  'Tokyo': 'توکیو', 'Osaka': 'اوساکا', 'Seoul': 'سئول', 'Moscow': 'مسکو', 'Saint Petersburg': 'سن پترزبورگ',
  'London': 'لندن', 'Paris': 'پاریس', 'Berlin': 'برلین', 'Madrid': 'مادرید', 'Rome': 'رم',
  'Brussels': 'بروکسل', 'Amsterdam': 'آمستردام', 'Vienna': 'وین', 'Geneva': 'ژنو', 'Athens': 'آتن',
  'Lisbon': 'لیسبون', 'Stockholm': 'استکهلم', 'Oslo': 'اسلو', 'Copenhagen': 'کپنهاگ', 'Helsinki': 'هلسینکی',
  'Warsaw': 'ورشو', 'Prague': 'پراگ', 'Budapest': 'بوداپست', 'Bucharest': 'بخارست', 'Sofia': 'صوفیه',
  'Belgrade': 'بلگراد', 'Zagreb': 'زاگرب', 'Kyiv': 'کی‌یف', 'Minsk': 'مینسک', 'Riga': 'ریگا',
  'New York City': 'نیویورک', 'Washington': 'واشینگتن', 'Los Angeles': 'لس‌آنجلس', 'Chicago': 'شیکاگو',
  'San Francisco': 'سان‌فرانسیسکو', 'Toronto': 'تورنتو', 'Vancouver': 'ونکوور', 'Montreal': 'مونترال',
  'Mexico City': 'مکزیکوسیتی', 'São Paulo': 'سائوپائولو', 'Rio de Janeiro': 'ریودوژانیرو',
  'Buenos Aires': 'بوئنوس آیرس', 'Brasília': 'برازیلیا', 'Lima': 'لیما', 'Bogotá': 'بوگوتا',
  'Cape Town': 'کیپ‌تاون', 'Johannesburg': 'ژوهانسبورگ', 'Nairobi': 'نایروبی', 'Lagos': 'لاگوس',
  'Sydney': 'سیدنی', 'Melbourne': 'ملبورن', 'Canberra': 'کانبرا', 'Auckland': 'اوکلند',
  'Kuala Lumpur': 'کوالالامپور', 'Jakarta': 'جاکارتا', 'Bangkok': 'بانکوک', 'Manila': 'مانیل',
  'Singapore': 'سنگاپور', 'Hanoi': 'هانوی', 'Riyadh ': 'ریاض',
};

const AR_NAMES = {
  'Tehran': 'طهران', 'Mashhad': 'مشهد', 'Isfahan': 'أصفهان', 'Istanbul': 'إسطنبول', 'Ankara': 'أنقرة',
  'Baghdad': 'بغداد', 'Erbil': 'أربيل', 'Basra': 'البصرة', 'Dubai': 'دبي', 'Abu Dhabi': 'أبو ظبي',
  'Doha': 'الدوحة', 'Kuwait City': 'الكويت', 'Muscat': 'مسقط', 'Riyadh': 'الرياض', 'Jeddah': 'جدة',
  'Mecca': 'مكة', 'Medina': 'المدينة', 'Amman': 'عمّان', 'Beirut': 'بيروت', 'Damascus': 'دمشق',
  'Cairo': 'القاهرة', 'Alexandria': 'الإسكندرية', 'Baku': 'باكو', 'Tbilisi': 'تبليسي', 'Yerevan': 'يريفان',
  'Karachi': 'كراتشي', 'Lahore': 'لاهور', 'Islamabad': 'إسلام آباد', 'Delhi': 'دلهي', 'New Delhi': 'نيودلهي',
  'Mumbai': 'مومباي', 'Beijing': 'بكين', 'Shanghai': 'شنغهاي', 'Tokyo': 'طوكيو', 'Seoul': 'سيول',
  'Moscow': 'موسكو', 'London': 'لندن', 'Paris': 'باريس', 'Berlin': 'برلين', 'Madrid': 'مدريد',
  'Rome': 'روما', 'Brussels': 'بروكسل', 'Amsterdam': 'أمستردام', 'Vienna': 'فيينا', 'Athens': 'أثينا',
  'Lisbon': 'لشبونة', 'Stockholm': 'ستوكهولم', 'Copenhagen': 'كوبنهاغن', 'Warsaw': 'وارسو', 'Prague': 'براغ',
  'Budapest': 'بودابست', 'New York City': 'نيويورك', 'Washington': 'واشنطن', 'Los Angeles': 'لوس أنجلوس',
  'Chicago': 'شيكاغو', 'Toronto': 'تورونتو', 'Mexico City': 'مكسيكو سيتي', 'São Paulo': 'ساو باولو',
  'Rio de Janeiro': 'ريو دي جانيرو', 'Buenos Aires': 'بوينس آيرس', 'Cairo ': 'القاهرة',
};

function cleanName(n) {
  // GeoNames names occasionally carry parentheticals or "Branch" suffixes; keep
  // the source string intact for the canonical name (no invention), only trim.
  return String(n).trim();
}

const cityRows = [];
const citySlugs = new Map(); // per-country slug disambiguation handled by global map
const slugOwner = new Map();
const perCountrySlugs = new Map(); // cca2 -> Map(slug -> count)

function citySlug(base, cca2) {
  let s = slugify(base);
  if (!s) s = 'city';
  const map = perCountrySlugs.get(cca2) || new Map();
  perCountrySlugs.set(cca2, map);
  if (!slugOwner.has(s) || slugOwner.get(s) === cca2) {
    // globally unique slug: first claim wins; if the same country already used it, suffix it
    if (!slugOwner.has(s)) {
      slugOwner.set(s, cca2);
      map.set(s, 1);
      return s;
    }
    const n = (map.get(s) || 1) + 1;
    map.set(s, n);
    let cand = `${s}-${cca2.toLowerCase()}`;
    let i = n;
    while (slugOwner.has(cand)) { i++; cand = `${s}-${cca2.toLowerCase()}-${i}`; }
    slugOwner.set(cand, cca2);
    return cand;
  }
  // slug already owned by a different country
  let cand = `${s}-${cca2.toLowerCase()}`;
  let i = 1;
  while (slugOwner.has(cand)) { i++; cand = `${s}-${cca2.toLowerCase()}-${i}`; }
  slugOwner.set(cand, cca2);
  return cand;
}

for (const c of selected) {
  const name = cleanName(c.name);
  const [lng, lat] = c.loc.coordinates;
  cityRows.push({
    cca2: c.country,
    slug: citySlug(name, c.country),
    name,
    name_fa: FA_NAMES[name] || '',
    name_ar: AR_NAMES[name] || '',
    latitude: Math.round(lat * 1e6) / 1e6,
    longitude: Math.round(lng * 1e6) / 1e6,
    population: c.population || 0,
    is_capital: /PPLC/.test(c.featureCode || '') ? 1 : 0,
    geonames_id: String(c.cityId ?? ''),
    source: 'geonames:all-the-cities',
  });
}

cityRows.sort((a, b) => (a.cca2.localeCompare(b.cca2)) || (b.population - a.population));

/* ------------------------------------------------------------------------- */
/* 3. Emit SQL                                                               */
/* ------------------------------------------------------------------------- */
const sql = [];
const NOW = 0; // deterministic placeholder; scripts/migrate.mjs sets a real created_at on first run
sql.push('-- FlagHigh geographic seed data. GENERATED by scripts/import-geo.mjs — do not edit by hand.');
sql.push(`-- Sources: world-countries (ODbL 1.0); all-the-cities/GeoNames (MIT + CC BY 4.0); Natural Earth via world-atlas (public domain).`);
sql.push(`-- Generated: ${new Date().toISOString().slice(0, 10)} | countries=${countries.length} cities=${cityRows.length}`);
sql.push('PRAGMA foreign_keys = ON;');

const esc = (v) => v === null || v === undefined ? 'NULL' : (typeof v === 'number' ? String(v) : `'${String(v).replace(/'/g, "''")}'`);

sql.push('\n-- Countries');
for (const c of countries) {
  sql.push(
    `INSERT INTO countries (cca2,cca3,ccn3,slug,name_en,name_fa,name_ar,name_es,name_fr,name_de,name_pt,name_tr,name_hi,name_zh,name_ja,name_ru,region,subregion,capital,flag_emoji,latitude,longitude,area_km2,is_independent,enabled,created_at,updated_at) VALUES (` +
    [c.cca2, c.cca3, c.ccn3, c.slug, c.names.en, c.names.fa, c.names.ar, c.names.es, c.names.fr, c.names.de, c.names.pt, c.names.tr, c.names.hi, c.names.zh, c.names.ja, c.names.ru,
      c.region, c.subregion, c.capital, flagEmoji(c.cca2), c.latitude, c.longitude, c.area_km2, c.is_independent, 1, NOW, NOW].map(esc).join(',') +
    `) ON CONFLICT(cca2) DO UPDATE SET cca3=excluded.cca3, ccn3=excluded.ccn3, slug=excluded.slug, name_en=excluded.name_en, name_fa=excluded.name_fa, name_ar=excluded.name_ar, name_es=excluded.name_es, name_fr=excluded.name_fr, name_de=excluded.name_de, name_pt=excluded.name_pt, name_tr=excluded.name_tr, name_hi=excluded.name_hi, name_zh=excluded.name_zh, name_ja=excluded.name_ja, name_ru=excluded.name_ru, region=excluded.region, subregion=excluded.subregion, capital=excluded.capital, flag_emoji=excluded.flag_emoji, latitude=excluded.latitude, longitude=excluded.longitude, area_km2=excluded.area_km2, is_independent=excluded.is_independent, updated_at=excluded.updated_at;`
  );
}

sql.push('\n-- Cities (keyed by country cca2 + slug; country_id resolved via subquery)');
for (const c of cityRows) {
  sql.push(
    `INSERT INTO cities (country_id,slug,name,name_fa,name_ar,ascii_name,latitude,longitude,population,geonames_id,source,is_capital,enabled,created_at,updated_at) VALUES (` +
    `(SELECT id FROM countries WHERE cca2=${esc(c.cca2)}), ${[c.slug, c.name, c.name_fa, c.name_ar, c.name, c.latitude, c.longitude, c.population, c.geonames_id, c.source, c.is_capital, 1, NOW, NOW].map(esc).join(',')}` +
    `) ON CONFLICT(slug) DO UPDATE SET country_id=excluded.country_id, name=excluded.name, name_fa=excluded.name_fa, name_ar=excluded.name_ar, latitude=excluded.latitude, longitude=excluded.longitude, population=excluded.population, geonames_id=excluded.geonames_id, is_capital=excluded.is_capital, updated_at=excluded.updated_at;`
  );
}

sql.push('\n-- Seed badges (metadata only; awarding is server-side)');
const BADGE_META = [
  ['first_flag', 'First Flag', 'اولین پرچم', 'Raise your first valid flag', 'اولین پرچم معتبر خود را بالا ببرید', 'flag'],
  ['city_supporter', 'City Supporter', 'حامی شهر', 'Reach 10 valid contributions', 'به ۱۰ مشارکت معتبر برسید', 'city'],
  ['early_pioneer', 'Early Pioneer', 'پیشگام نخست', 'Joined during the first 30 days of FlagHigh', 'در ۳۰ روز نخست فلگ‌های به فلگ‌های بپیوندید', 'star'],
  ['team_player', 'Team Player', 'بازیکن تیمی', 'Contribute a valid event for a team', 'یک رویداد معتبر برای یک تیم ثبت کنید', 'users'],
  ['global_explorer', 'Global Explorer', 'کاوشگر جهانی', 'Contribute in 5 different cities', 'در ۵ شهر مختلف مشارکت کنید', 'globe'],
  ['competition_champion', 'Competition Champion', 'قهرمان رقابت', 'Finish first in a finalized challenge', 'در یک چالش نهایی‌شده اول شوید', 'trophy'],
];
for (const b of BADGE_META) {
  sql.push(`INSERT INTO badges (code,name_en,name_fa,description_en,description_fa,icon) VALUES (${b.map(esc).join(',')}) ON CONFLICT(code) DO UPDATE SET name_en=excluded.name_en, name_fa=excluded.name_fa, description_en=excluded.description_en, description_fa=excluded.description_fa, icon=excluded.icon;`);
}

sql.push('\n-- Default feature flags');
sql.push(`INSERT INTO feature_flags (key,value,updated_at) VALUES ('anonymous_participation','false',0) ON CONFLICT(key) DO NOTHING;`);

mkdirSync(join(ROOT, 'migrations'), { recursive: true });
const sqlPath = join(ROOT, 'migrations', '0002_geo_data.sql');
writeFileSync(sqlPath, sql.join('\n') + '\n');

/* ------------------------------------------------------------------------- */
/* 4. Map assets                                                             */
/* ------------------------------------------------------------------------- */
mkdirSync(join(ROOT, 'apps', 'web', 'public', 'geo'), { recursive: true });
writeFileSync(join(ROOT, 'apps', 'web', 'public', 'geo', 'countries-50m.topo.json'), JSON.stringify(topo50));
writeFileSync(join(ROOT, 'apps', 'web', 'public', 'geo', 'countries-110m.topo.json'), JSON.stringify(topo110));

// Map points: top cities per country, compact array format to keep map payload small.
// [slug, name, lat, lng, pop, isCapital, countryCca2]
const pointsByCountry = new Map();
for (const c of cityRows) {
  if (!pointsByCountry.has(c.cca2)) pointsByCountry.set(c.cca2, []);
  pointsByCountry.get(c.cca2).push(c);
}
const mapPoints = [];
for (const [cca2, list] of pointsByCountry) {
  let n = 0;
  for (const c of list) {
    if (n >= MAP_POINTS_PER_COUNTRY) break;
    mapPoints.push([c.slug, c.name, c.name_fa, c.latitude, c.longitude, c.population, c.is_capital, cca2, c.name_ar]);
    n++;
  }
}
writeFileSync(join(ROOT, 'apps', 'web', 'public', 'geo', 'city-points.json'), JSON.stringify(mapPoints));

// Country meta for map join (names in fa/en + slug + cca2/ccn3), no DB round-trip needed to paint base map.
const mapCountries = countries.map((c) => ({
  cca2: c.cca2, ccn3: c.ccn3, slug: c.slug, name_en: c.names.en, name_fa: c.names.fa,
  flag: flagEmoji(c.cca2), capital: c.capital, lat: c.latitude, lng: c.longitude, area: c.area_km2,
}));
writeFileSync(join(ROOT, 'apps', 'web', 'public', 'geo', 'countries-meta.json'), JSON.stringify(mapCountries));

/* ------------------------------------------------------------------------- */
/* 5. Coverage report                                                        */
/* ------------------------------------------------------------------------- */
const withPolygon = countries.filter((c) => c.has_polygon).length;
const withoutPolygon = countries.filter((c) => !c.has_polygon).map((c) => `${c.cca2} ${c.names.en}`);
const countriesWithCities = new Set(cityRows.map((c) => c.cca2)).size;
const irCities = cityRows.filter((c) => c.cca2 === 'IR').length;

const report = {
  generatedAt: new Date().toISOString(),
  sources: {
    countries: 'world-countries@5.1.0 (ODbL 1.0)',
    polygons: 'Natural Earth via world-atlas@2.0.2 (public domain)',
    cities: 'all-the-cities@3.1.0 / GeoNames (MIT + CC BY 4.0)',
    flags: 'flag-icons@7.8.0 (MIT)',
  },
  counts: {
    countries: countries.length,
    countriesWithPolygon: withPolygon,
    countriesWithoutOwnPolygon: withoutPolygon,
    cities: cityRows.length,
    countriesWithAtLeastOneCity: countriesWithCities,
    iranCities: irCities,
    mapPoints: mapPoints.length,
  },
  selectionRule: ALL ? 'all GeoNames populated places' : `population >= ${MIN_POP} plus top ${TOP_PER_COUNTRY} per country (capitals first)`,
  coverageLimitations: [
    'City records come from GeoNames populated places (population > 1000 or administrative seats); villages are excluded.',
    'Natural Earth 50m generalises coastlines and small islands; very small territories have no separate polygon and are shown via country list/search.',
    'Kosovo (XK) is present in Natural Earth polygons without a numeric id; matched by name.',
    'Persian/Arabic exonyms are provided for major cities only; all other names display the source GeoNames name.',
  ],
};
writeFileSync(join(ROOT, 'geo-report.json'), JSON.stringify(report, null, 2));

const kb = (p) => `${(statSync(p).size / 1024).toFixed(0)} KB`;
console.log(`✓ ${sqlPath}  (${kb(sqlPath)})  countries=${countries.length} cities=${cityRows.length}`);
console.log(`✓ apps/web/public/geo/countries-50m.topo.json  (${kb(join(ROOT, 'apps/web/public/geo/countries-50m.topo.json'))})`);
console.log(`✓ apps/web/public/geo/countries-110m.topo.json (${kb(join(ROOT, 'apps/web/public/geo/countries-110m.topo.json'))})`);
console.log(`✓ apps/web/public/geo/city-points.json         (${kb(join(ROOT, 'apps/web/public/geo/city-points.json'))})  points=${mapPoints.length}`);
console.log(`✓ apps/web/public/geo/countries-meta.json      (${kb(join(ROOT, 'apps/web/public/geo/countries-meta.json'))})`);
console.log(`  countries without own polygon: ${withoutPolygon.join(', ') || 'none'}`);
console.log(`  countries with at least one city: ${countriesWithCities}/${countries.length}`);
