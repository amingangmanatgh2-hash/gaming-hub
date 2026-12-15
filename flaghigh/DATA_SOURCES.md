# Data sources, licenses, attribution & coverage

FlagHigh's geography is built from **real, openly licensed datasets** — nothing is hand-typed or
fabricated. The import is reproducible: `npm run import:geo` regenerates both the SQL migration
and the front-end assets from the npm packages pinned in `package.json`.

## 1. Source datasets

| Layer | Upstream dataset | npm package (pinned) | License | Attribution |
|---|---|---|---|---|
| Countries (names, ISO codes, capital, region, centroid, area, 12-language names) | [mledoze/countries](https://github.com/mledoze/countries) / world-countries | `world-countries@5.1.0` | **ODbL 1.0** | © Open Knowledge Foundation / mledoze — database contents under ODbL |
| Country polygons (globe & map) | [Natural Earth](https://www.naturalearthdata.com/) 1:110m & 1:50m via [world-atlas](https://github.com/topojson/world-atlas) | `world-atlas@2.0.2` | **Public Domain** (Natural Earth) | Natural Earth — no attribution required, credited anyway |
| Cities (name, lat/lon, population, timezone, capital flag) | [GeoNames](https://www.geonames.org/) via `all-the-cities` | `all-the-cities@3.1.0` | **MIT** (package) + **CC BY 4.0** (GeoNames data) | "This product uses data from GeoNames (geonames.org), licensed CC BY 4.0." |
| Flags (SVG) | [flag-icons](https://github.com/lipis/flag-icons) | `flag-icons@7.8.0` (+ extracted subset in `apps/web/public/flags/`) | **MIT** | © Panayiotis Lipiridis / flag-icons contributors |
| Persian UI font | [Vazirmatn](https://github.com/rastikerdar/vazirmatn) | self-hosted `.woff2` in `apps/web/public/fonts/` | **SIL Open Font License 1.1** | © Saber Rastikerdar — OFL 1.1 requires the license text to travel with the font files |
| Base map tiles | rendered **client-side** from the bundled TopoJSON (no third-party tile server, no API key) | — | — | — |

> **ODbL note:** the `world-countries` database is under the Open Database License. If you
> redistribute a *modified* derivative database, ODbL's share-alike applies. This project ships the
> data unmodified inside `migrations/0002_geo_data.sql` and `apps/web/public/geo/`, which keeps
> attribution simple: keep this file and the upstream credit with any redistribution.

---

## 2. What is actually imported (counts)

`geo-report.json` records the exact numbers produced by the last import:

| Metric | Value |
|---|---|
| **Countries** | **250** |
| Countries with an own polygon (110m) | **236** |
| Countries without an own polygon | 14 (see below) |
| **Cities** | **3 021** |
| Countries with ≥ 1 imported city | **245** |
| Cities in Iran | 30 |
| **Map points** (cities rendered on the globe) | 1 622 |
| **Badges** (seeded catalogue) | 6 |

`geo-report.json` → `coverageLimitations` also records: city records come from GeoNames
populated places; Natural Earth 50m generalises coastlines and small islands; Kosovo (XK) is
present in the polygons without a numeric id and is matched by name; Persian/Arabic exonyms are
provided for major cities only.

The 14 countries without an own polygon are small territories/islands that Natural Earth folds
into another feature: `BQ` Caribbean Netherlands, `BV` Bouvet Island, `CC` Cocos (Keeling) Islands,
`CX` Christmas Island, `GI` Gibraltar, `GP` Guadeloupe, `GF` French Guiana, `MQ` Martinique,
`YT` Mayotte, `RE` Réunion, `SJ` Svalbard and Jan Mayen, `TK` Tokelau, `TV` Tuvalu, `UM` United
States Minor Outlying Islands. They still exist as **country rows** (so they can be scored and
searched) and appear in the city list; they simply have no shaded polygon of their own on the
vector map.

---

## 3. Files produced by `npm run import:geo`

| File | Contents |
|---|---|
| `migrations/0002_geo_data.sql` | Idempotent `INSERT … ON CONFLICT DO UPDATE` for `countries`, `cities`, `city_aliases`, `badges` (the data migration). |
| `apps/web/public/geo/countries-110m.topo.json` | Country outlines for the globe (coarse). |
| `apps/web/public/geo/countries-50m.topo.json` | Higher-detail outlines (zoomed views). |
| `apps/web/public/geo/countries-meta.json` | Per-country metadata keyed by `cca2`/`ccn3` (slug, names, centroid) for map interaction & labels. |
| `apps/web/public/geo/city-points.json` | Lightweight city points for the globe layer (slug, name, lat/lon, country, population, capital flag). |
| `apps/web/public/flags/<cca2>.svg` | 278 SVG flags (subset served from `flag-icons`). |
| `geo-report.json` | Provenance, counts and the coverage limitations listed above. |

### Import / update instructions

```bash
# macOS / Linux
cd flaghigh
npm install
npm run import:geo        # regenerates 0002_geo_data.sql + apps/web/public/geo/* + geo-report.json
npm run migrate           # apply migrations to the local SQLite DB (FLAGHIGH_DB, default .data/dev.sqlite)
npm run reconcile         # sanity-check aggregates
```

```powershell
# Windows PowerShell
cd flaghigh
npm install
npm run import:geo
npm run migrate
npm run reconcile
```

To update a dataset, bump the corresponding package version in `package.json`
(`world-countries`, `world-atlas`, `all-the-cities`, `flag-icons`), re-run `npm run import:geo`,
review the diff in `geo-report.json` and `migrations/0002_geo_data.sql`, then commit. Because the
migration uses `ON CONFLICT … DO UPDATE`, re-importing over an existing DB updates names/coords
without duplicating rows. Cities removed upstream are **not** auto-deleted (historic events
reference them); disable them through admin instead.

---

## 4. Localization coverage of the data

- **Country names:** all 12 UI locales (`name_en`, `name_fa`, `name_ar`, `name_es`, `name_fr`,
  `name_de`, `name_pt`, `name_tr`, `name_hi`, `name_zh`, `name_ja`, `name_ru`) come from
  `world-countries` `translations`. Some languages lack a translation for a few countries; the
  column is empty and the API falls back to `name_en`.
- **City names:** only `name` (Latin), `name_fa` and `name_ar` are populated by the import for
  cities; the other city locale columns (`name_es` … `name_ru`) are empty and the API falls back to
  the Latin `name`. Country names, by contrast, are fully localized in all 12 locales. So city
  names in non-Persian/non-Arabic locales are shown in their source (usually Latin) form — a
  **known coverage limitation**, not a bug.
- **Flags:** SVG per ISO `cca2`; some territories share their parent country's flag where
  `flag-icons` has no dedicated file (e.g. Bouvet Island uses Norway's).

---

## 5. Known coverage limitations (be honest about these)

1. **3 021 cities ≠ every city on Earth.** The import keeps every populated place with
   **population ≥ 100 000** (`--min-pop`, default 100 000) plus the top `--top-per-country`
   cities per country (capitals first), so small towns/villages are absent. The selection rule is
   in `scripts/import-geo.mjs` (`selectionRule` is also recorded in `geo-report.json`). Run
   `node scripts/import-geo.mjs --min-pop 10000 --all` (or a lower threshold) and re-import if you
   need more.
2. **City coordinates are point centroids** from GeoNames, not exact polygons. Very dense metro
   areas overlap visually on the globe; the map uses prominence/score scaling and labels only above
   zoom 2.1 to mitigate this.
3. **Border/territory representation** follows Natural Earth's de-facto mapping. It is a
   cartographic dataset, not a political statement; disputed territories are shown as Natural Earth
   ships them (e.g. Kosovo, Western Sahara have their own features; some dependencies fold into
   their parent).
4. **14 countries have no own polygon** (listed in §2) — they have rows and can be scored, but
   don't render as a shaded country on the vector layer.
5. **Timezone** is populated only where GeoNames provides it; the UI does not depend on it.
6. **City names in 9 of the 12 locales** (`es, fr, de, pt, tr, hi, zh, ja, ru`) are empty in the
   data (see §4) — country names are fully covered; city names fall back to the Latin `name`.
7. **Historical/renamed cities** (e.g. Bombay↔Mumbai) are handled by `city_aliases` for search,
   not by renaming canonical rows. A city that changes its official name upstream can be updated
   via `PATCH /api/v1/admin/cities/:slug` or a merge.

None of these gaps are papered over with made-up data: a city or country that isn't in the dataset
simply isn't selectable, and the map shows zero-score countries with no fill.

---

## 6. Asset licenses to keep

- **Vazirmatn font** — OFL 1.1. Ship the license text alongside the `.woff2` files when
  redistributing; do not rename the font. *(The font files are currently copied into
  `apps/web/public/fonts/`; the upstream OFL license text is not yet bundled — copy it from the
  Vazirmatn repository before a public release. Tracked in `BUILD_STATUS.md`.)*
- **flag-icons SVGs** — MIT; retain the copyright/permission notice.
- **world-atlas (Natural Earth)** — public domain; credit is optional but included.
- **GeoNames data** — CC BY 4.0; the attribution line in §1 must accompany any public deployment.
  The app already shows an attribution line in the footer and about page
  (`home.attributions`: "Geodata: Natural Earth · GeoNames · Borders: Natural Earth", and
  `about.dataCredit`: "Data: Natural Earth · GeoNames · world-countries · flag-icons").

---

## 7. Reproducibility record

Last import: see `generatedAt` in `geo-report.json` (`2026-12-14T12:40:21.263Z` at time of writing).

```jsonc
"sources": {
  "countries": "world-countries@5.1.0 (ODbL 1.0)",
  "polygons":  "Natural Earth via world-atlas@2.0.2 (public domain)",
  "cities":    "all-the-cities@3.1.0 / GeoNames (MIT + CC BY 4.0)",
  "flags":     "flag-icons@7.8.0 (MIT)"
}
```
