/**
 * FlagHigh world map — MapLibre GL JS with a real Natural Earth world topology
 * (world-atlas 50m, fallback 110m) rendered directly as a GeoJSON source (no
 * external tile provider, no API keys, works offline and in local dev).
 *
 * Features:
 *  - Globe projection on capable devices, Mercator fallback (respects reduced motion).
 *  - Every country visible, including zero-score ones (score → fill colour bucket).
 *  - Click a country → zoom + side panel with its cities; click a city marker → city page.
 *  - City markers from verified GeoNames coordinates, sized by score prominence (capped).
 *  - Graceful fallback when WebGL is unavailable.
 */
import maplibregl, { type Map as MlMap, type GeoJSONSource, type MapMouseEvent } from 'maplibre-gl';
import { createRTL, type RTL } from '@mapbox/mapbox-gl-rtl-text/rtl.js';
import 'maplibre-gl/dist/maplibre-gl.css';
import { feature } from 'topojson-client';

export interface MapCountryMeta {
  cca2: string; ccn3: string; slug: string; name_en: string; name_fa: string;
  flag: string; capital: string; lat: number | null; lng: number | null; area: number | null;
}
export interface MapCityPoint {
  slug: string; name: string; name_fa: string; name_ar?: string; countryCca2: string; latitude: number; longitude: number;
  population: number; isCapital: boolean;
}
export interface CountryScore { cca2: string; ccn3: string; slug: string; score: number; bucket: number; prominence: number; activeCities: number }
export interface CityScore { slug: string; name: string; nameFa: string; countryCca2: string; latitude: number; longitude: number; score: number; prominence: number }

export interface WorldMapOptions {
  container: HTMLElement;
  meta: MapCountryMeta[];
  points: MapCityPoint[];
  summary: { maxScore: number; totalScore: number; countries: CountryScore[]; cities: CityScore[] } | null;
  locale: string;
  reducedMotion: boolean;
  onSelectCountry: (slug: string, cca2: string) => void;
  onSelectCity: (slug: string) => void;
  onReady: () => void;
  onError: (message: string) => void;
}

const OCEAN = '#0a1224';
const LAND_ZERO = '#18233b';
const BORDER = '#2b3a5c';
const BUCKET_COLORS = ['#18233b', '#173a55', '#14556b', '#0f7385', '#0b93a1', '#16b8c4'];
const FLAG_RED = '#e5484d';

interface Topology { objects: { countries: { geometries: { id?: string; properties?: { name?: string } }[] } } }
interface GeoFeature { type: 'Feature'; id?: string | number; properties: Record<string, unknown>; geometry: unknown }

function buildGeoJson(topo: Topology, metaByCcn3: Map<string, MapCountryMeta>): { type: 'FeatureCollection'; features: GeoFeature[] } {
  const fc = feature(topo as never, topo.objects.countries as never) as unknown as { type: 'FeatureCollection'; features: GeoFeature[] };
  for (const f of fc.features) {
    const id = f.id != null ? String(f.id) : '';
    const name = String(f.properties?.name || '');
    let meta = metaByCcn3.get(id);
    if (!meta && name === 'Kosovo') meta = metaByCcn3.get('XK');
    // Polygon-less ISO rows (tiny islands, territories) are still listed in search.
    f.properties = {
      ...f.properties,
      iso2: meta?.cca2 || '',
      slug: meta?.slug || '',
      name_en: meta?.name_en || name,
      name_fa: meta?.name_fa || meta?.name_en || name,
      flag: meta?.flag || '',
    };
  }
  return fc;
}

export class WorldMap {
  private opts: WorldMapOptions;
  private map: MlMap | null = null;
  private metaByCca2 = new Map<string, MapCountryMeta>();
  private metaByCcn3 = new Map<string, MapCountryMeta>();
  private pointsByCountry = new Map<string, MapCityPoint[]>();
  private summary: WorldMapOptions['summary'];
  private destroyed = false;
  private rtl: RTL | null = null;
  private scoreByCca2 = new Map<string, CountryScore>();
  private cityScoreBySlug = new Map<string, CityScore>();
  private activeCountry: string | null = null;

  constructor(opts: WorldMapOptions) {
    this.opts = opts;
    this.summary = opts.summary;
    for (const m of opts.meta) {
      this.metaByCca2.set(m.cca2, m);
      if (m.ccn3) this.metaByCcn3.set(m.ccn3, m);
    }
    for (const p of opts.points) {
      if (!this.pointsByCountry.has(p.countryCca2)) this.pointsByCountry.set(p.countryCca2, []);
      this.pointsByCountry.get(p.countryCca2)!.push(p);
    }
    this.indexSummary();
  }

  private indexSummary(): void {
    this.scoreByCca2.clear();
    this.cityScoreBySlug.clear();
    if (!this.summary) return;
    for (const c of this.summary.countries) this.scoreByCca2.set(c.cca2, c);
    for (const c of this.summary.cities) this.cityScoreBySlug.set(c.slug, c);
  }

  private scoreExpr(): unknown {
    // Mapbox/MapLibre expression: match iso2 → bucket colour
    const expr: unknown[] = ['match', ['get', 'iso2']];
    let used = false;
    for (const [cca2, sc] of this.scoreByCca2) {
      if (sc.bucket > 0) { expr.push(cca2, BUCKET_COLORS[Math.min(5, sc.bucket)]); used = true; }
    }
    if (!used) return LAND_ZERO;
    expr.push(LAND_ZERO);
    return expr;
  }

  private buildCityGeoJson(): { type: 'FeatureCollection'; features: unknown[] } {
    const features: unknown[] = [];
    const intl = this.opts.locale;
    for (const [cca2, list] of this.pointsByCountry) {
      // Show all listed points, prioritising scored cities and capitals.
      for (const p of list) {
        const sc = this.cityScoreBySlug.get(p.slug);
        const score = sc?.score ?? 0;
        const prominence = sc?.prominence ?? 1;
        if (score === 0 && !p.isCapital && p.population < 1500000) continue;
        const localizedName = intl === 'fa' ? p.name_fa : intl === 'ar' ? p.name_ar : '';
        const logicalName = localizedName?.trim() || p.name;
        // MapLibre's default shaping support is disabled unless an RTL text plugin is
        // registered. Pre-shape only our point labels so they render correctly offline.
        const displayName = this.rtl && /[\u0600-\u06FF]/u.test(logicalName)
          ? this.rtl.processBidirectionalText(this.rtl.applyArabicShaping(logicalName), []).join('')
          : logicalName;
        features.push({
          type: 'Feature',
          properties: {
            slug: p.slug, name: displayName, name_en: p.name, country: cca2,
            score, prominence, hasScore: score > 0 ? 1 : 0, isCapital: p.isCapital ? 1 : 0,
            radius: Math.round((score > 0 ? 7 : 4) * (score > 0 ? prominence : 1) * 10) / 10,
            flag: this.metaByCca2.get(cca2)?.flag || '🏳️',
            countrySlug: this.metaByCca2.get(cca2)?.slug || '',
          },
          geometry: { type: 'Point', coordinates: [p.longitude, p.latitude] },
        });
      }
    }
    return { type: 'FeatureCollection', features };
  }

  async load(): Promise<void> {
    let topo: Topology;
    try {
      const res = await fetch('/geo/countries-50m.topo.json');
      if (!res.ok) throw new Error('topology fetch failed');
      topo = await res.json() as Topology;
    } catch {
      try {
        const res = await fetch('/geo/countries-110m.topo.json');
        if (!res.ok) throw new Error('fallback topology fetch failed');
        topo = await res.json() as Topology;
      } catch (err) {
        this.opts.onError('map_data_unavailable');
        return;
      }
    }
    if (this.destroyed) return;

    // WebGL capability check — fall back gracefully if unavailable.
    try {
      const canvas = document.createElement('canvas');
      const gl = canvas.getContext('webgl2') || canvas.getContext('webgl');
      if (!gl) { this.opts.onError('webgl_unavailable'); return; }
    } catch { this.opts.onError('webgl_unavailable'); return; }

    if (this.opts.locale === 'fa' || this.opts.locale === 'ar') {
      try {
        const response = await fetch('/vendor/mapbox-gl-rtl-text.wasm');
        if (!response.ok) throw new Error(`RTL wasm request failed (${response.status})`);
        this.rtl = await createRTL(response);
      } catch (err) {
        console.warn('RTL map labels unavailable; rendering unshaped labels.', err);
      }
      if (this.destroyed) return;
    }

    const geo = buildGeoJson(topo, this.metaByCcn3);
    const useGlobe = !this.opts.reducedMotion;

    try {
      this.map = new maplibregl.Map({
        container: this.opts.container,
        style: {
          version: 8,
          name: 'FlagHigh World',
          ...(useGlobe ? { projection: { type: 'globe' } } : {}),
          sources: {
            countries: { type: 'geojson', data: geo as never },
            cities: { type: 'geojson', data: this.buildCityGeoJson() as never },
          },
          layers: [
            { id: 'background', type: 'background', paint: { 'background-color': OCEAN } },
            {
              id: 'countries-fill', type: 'fill', source: 'countries',
              paint: {
                'fill-color': this.scoreExpr() as never,
                'fill-opacity': 0.95,
              },
            },
            {
              id: 'countries-line', type: 'line', source: 'countries',
              paint: { 'line-color': BORDER, 'line-width': ['interpolate', ['linear'], ['zoom'], 0, 0.4, 4, 0.9], 'line-opacity': 0.85 },
            },
            {
              id: 'countries-highlight', type: 'line', source: 'countries',
              paint: { 'line-color': '#59e0ea', 'line-width': 2, 'line-opacity': ['case', ['boolean', ['feature-state', 'hover'], false], 0.9, 0] },
            },
            {
              id: 'city-halo', type: 'circle', source: 'cities',
              filter: ['==', ['get', 'hasScore'], 1],
              paint: {
                'circle-radius': ['get', 'radius'],
                'circle-color': FLAG_RED,
                'circle-opacity': 0.18,
                'circle-blur': 0.6,
              },
            },
            {
              id: 'city-points', type: 'circle', source: 'cities',
              paint: {
                'circle-radius': ['get', 'radius'],
                'circle-color': ['case', ['==', ['get', 'hasScore'], 1], FLAG_RED, '#5b7bb0'],
                'circle-stroke-color': '#ffffff',
                'circle-stroke-width': ['case', ['==', ['get', 'hasScore'], 1], 1.6, 0.8],
                'circle-stroke-opacity': 0.9,
              },
            },
            {
              id: 'city-labels', type: 'symbol', source: 'cities',
              minzoom: 2.1,
              filter: ['any', ['==', ['get', 'hasScore'], 1], ['==', ['get', 'isCapital'], 1]],
              layout: {
                'text-field': ['get', 'name'],
                'text-size': ['case', ['==', ['get', 'hasScore'], 1], 12, 10],
                'text-offset': [0, 1.2],
                'text-anchor': 'top',
                'text-font': ['Open Sans Regular'],
                'text-allow-overlap': false,
                'text-optional': true,
                'symbol-sort-key': ['case', ['==', ['get', 'hasScore'], 1], 0, 1],
              },
              paint: {
                'text-color': '#dbe6ff',
                'text-halo-color': OCEAN,
                'text-halo-width': 1.4,
              },
            },
          ],
        },
        center: [15, 22],
        zoom: useGlobe ? 2.2 : 1.3,
        minZoom: 0.6,
        maxZoom: 9,
        attributionControl: false,
        dragRotate: false,
        pitchWithRotate: false,
        touchPitch: false,
        fadeDuration: 0,
        ...(useGlobe ? {} : {}),
      });


      this.map.addControl(new maplibregl.NavigationControl({ showCompass: false }), 'bottom-right');
      this.map.addControl(new maplibregl.ScaleControl({ maxWidth: 120, unit: 'metric' }), 'bottom-left');

      this.map.on('load', () => {
        this.map!.resize();
        this.opts.onReady();
      });

      let hoverId: string | null = null;
      this.map.on('mousemove', 'countries-fill', (e: MapMouseEvent & { features?: { id?: string | number; properties?: Record<string, unknown> }[] }) => {
        const f = e.features?.[0];
        if (!f) return;
        this.map!.getCanvas().style.cursor = f.properties?.slug ? 'pointer' : '';
        const id = f.id != null ? String(f.id) : null;
        if (hoverId && hoverId !== id) hoverId = id;
      });
      this.map.on('mouseleave', 'countries-fill', () => {
        if (this.map) this.map.getCanvas().style.cursor = '';
      });
      this.map.on('mousemove', 'city-points', () => { if (this.map) this.map.getCanvas().style.cursor = 'pointer'; });
      this.map.on('mouseleave', 'city-points', () => { if (this.map) this.map.getCanvas().style.cursor = ''; });

      this.map.on('click', 'city-points', (e: MapMouseEvent & { features?: { properties?: Record<string, unknown> }[] }) => {
        e.preventDefault();
        const f = e.features?.[0];
        const slug = f?.properties?.slug ? String(f.properties.slug) : '';
        if (slug) this.opts.onSelectCity(slug);
      });
      this.map.on('click', 'countries-fill', (e: MapMouseEvent & { features?: { id?: string | number; properties?: Record<string, unknown> }[] }) => {
        const f = e.features?.[0];
        const slug = f?.properties?.slug ? String(f.properties.slug) : '';
        if (!slug) return;
        const cca2 = String(f?.properties?.iso2 || '');
        this.selectCountry(slug, cca2, true);
        this.opts.onSelectCountry(slug, cca2);
      });
    } catch (err) {
      this.opts.onError('map_init_failed');
    }
  }

  private geoCitySource(): GeoJSONSource | null {
    try { return (this.map?.getSource('cities') as GeoJSONSource) || null; } catch { return null; }
  }
  private geoCountrySource(): GeoJSONSource | null {
    try { return (this.map?.getSource('countries') as GeoJSONSource) || null; } catch { return null; }
  }

  /** Update score styling when summary data loads or refreshes. */
  updateSummary(summary: WorldMapOptions['summary'], locale?: string): void {
    this.summary = summary;
    if (locale) this.opts.locale = locale;
    this.indexSummary();
    if (!this.map) return;
    try {
      if (this.map.getLayer('countries-fill')) this.map.setPaintProperty('countries-fill', 'fill-color', this.scoreExpr() as never);
      this.geoCitySource()?.setData(this.buildCityGeoJson() as never);
    } catch { /* layer not ready */ }
  }

  updateLocale(locale: string): void {
    this.opts.locale = locale;
    this.updateSummary(this.summary, locale);
  }

  /** Zoom to a country and dim the rest slightly. */
  selectCountry(slug: string, cca2?: string, fly = true): void {
    const meta = cca2 ? this.metaByCca2.get(cca2) : [...this.metaByCca2.values()].find((m) => m.slug === slug);
    this.activeCountry = meta?.cca2 || null;
    if (!this.map || !meta) return;
    if (fly && meta.lat != null && meta.lng != null) {
      const area = meta.area || 0;
      const zoom = area > 5_000_000 ? 2.6 : area > 500_000 ? 3.8 : area > 50_000 ? 5 : 6.4;
      this.map.flyTo({ center: [meta.lng, meta.lat], zoom: Math.min(7, zoom), speed: 0.9, essential: !this.opts.reducedMotion });
    }
    this.applyCountryFilter();
  }

  private applyCountryFilter(): void {
    if (!this.map) return;
    const src = this.geoCitySource();
    if (!src) return;
    const all = this.buildCityGeoJson();
    if (this.activeCountry) {
      const subset = all.features.filter((f) => (f as { properties: { country: string } }).properties.country === this.activeCountry);
      src.setData({ type: 'FeatureCollection', features: subset } as never);
    } else {
      src.setData(all as never);
    }
  }

  clearCountrySelection(): void {
    this.activeCountry = null;
    this.applyCountryFilter();
  }

  resetView(): void {
    this.activeCountry = null;
    this.applyCountryFilter();
    if (this.map) this.map.flyTo({ center: [15, 22], zoom: this.opts.reducedMotion ? 1.3 : 2.2, speed: 0.9, essential: !this.opts.reducedMotion });
  }

  findCountry(query: string): MapCountryMeta | undefined {
    const q = query.trim().toLowerCase();
    return [...this.metaByCca2.values()].find((m) =>
      m.slug === q || m.cca2.toLowerCase() === q || m.name_en.toLowerCase() === q || m.name_fa === query.trim());
  }

  destroy(): void {
    this.destroyed = true;
    try { this.map?.remove(); } catch { /* noop */ }
    this.map = null;
  }
}

export function loadCountryMeta(): Promise<MapCountryMeta[]> {
  return fetch('/geo/countries-meta.json').then((r) => r.json());
}

export function loadCityPoints(): Promise<(string | number)[][]> {
  return fetch('/geo/city-points.json').then((r) => r.json());
}

export function parseCityPoints(raw: (string | number)[][]): MapCityPoint[] {
  return raw.map((row) => ({
    slug: String(row[0]), name: String(row[1]), name_fa: String(row[2]), name_ar: String(row[8] || ''),
    latitude: Number(row[3]), longitude: Number(row[4]), population: Number(row[5]),
    isCapital: !!row[6], countryCca2: String(row[7]),
  }));
}
