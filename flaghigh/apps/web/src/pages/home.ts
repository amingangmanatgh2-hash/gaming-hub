/**
 * Home (landing) page: hero, interactive world map, live stats, top countries/cities,
 * active challenge, and "how it works".
 */
import { el, append, flagImg, flagFor, link, clear, errorState, type Child } from '../lib/dom.ts';
import { apiGet } from '../lib/api.ts';
import { t, numberFormat, getLocale } from '../i18n/index.ts';
import { navigate } from '../lib/router.ts';
import { WorldMap, loadCountryMeta, loadCityPoints, parseCityPoints } from '../map/worldmap.ts';
import type { AppStore } from '../lib/store.ts';

let mapInstance: WorldMap | null = null;

export function destroyHomeMap(): void {
  if (mapInstance) { mapInstance.destroy(); mapInstance = null; }
}

export async function renderHome(view: HTMLElement, store: AppStore): Promise<void> {
  clear(view);
  const reducedMotion = window.matchMedia('(prefers-reduced-motion: reduce)').matches;

  const searchInput = el('input', {
    type: 'search', class: 'input h-11 ps-10', placeholder: t('home.searchPlaceholder'), 'aria-label': t('home.searchPlaceholder'),
    autocomplete: 'off',
  });
  const searchBox = el('div', { class: 'relative max-w-xl mx-auto' },
    el('span', { class: 'absolute inset-y-0 start-3 grid place-items-center text-slate-400', 'aria-hidden': true }, '🔍'),
    searchInput,
    el('div', { class: 'absolute z-30 mt-2 start-0 end-0 card bg-[#0d1528] p-2 max-h-72 overflow-auto hidden', id: 'home-search-results' }),
  );

  // Hero
  const hero = el('section', { class: 'relative overflow-hidden border-b border-white/5' },
    el('div', { class: 'absolute inset-0 pointer-events-none opacity-60', style: 'background: radial-gradient(60% 50% at 50% 0%, rgba(34,211,238,0.16), transparent 70%)' }),
    el('div', { class: 'relative mx-auto max-w-7xl px-4 pt-10 pb-8 sm:pt-14 sm:pb-10 text-center' },
      el('h1', { class: 'text-3xl sm:text-5xl font-extrabold tracking-tight' }, t('home.heroTitle')),
      el('p', { class: 'mt-3 sm:mt-4 mx-auto max-w-2xl text-slate-300 text-sm sm:text-base' }, t('home.heroSubtitle')),
      el('div', { class: 'mt-6 flex flex-wrap items-center justify-center gap-3' },
        el('button', { class: 'btn-primary', onclick: () => { document.getElementById('world-map-section')?.scrollIntoView({ behavior: reducedMotion ? 'auto' : 'smooth' }); } }, t('home.ctaExplore')),
        link('/leaderboard', 'btn-secondary', t('home.ctaLeaderboard')),
        store.authenticated ? link('/settings', 'btn-ghost', t('home.ctaParticipate')) : link('/auth', 'btn-ghost', t('home.ctaParticipate')),
      ),
      el('div', { class: 'mt-6' }, searchBox),
    ),
  );

  // Map section
  const mapContainer = el('div', { class: 'fh-map', id: 'fh-map', role: 'application', 'aria-label': t('home.mapTitle') });
  const mapSkeleton = el('div', { class: 'absolute inset-0 grid place-items-center text-sm text-slate-400 bg-[#0a1224]' }, t('map.loadingMap'));
  const mapWrap = el('div', { class: 'relative h-[52vh] sm:h-[62vh] min-h-[340px] rounded-2xl overflow-hidden border border-white/10 bg-[#0a1224]' }, mapContainer, mapSkeleton);

  const selectedPanel = el('aside', { class: 'card card-pad lg:sticky lg:top-20 self-start' });
  let selectedSlug = '';
  let selectedCca2 = '';
  let selectedName = '';
  let selectedFlag = '';
  let selectedCities: any[] = [];

  const renderSelected = (): void => {
    clear(selectedPanel);
    if (!selectedSlug) {
      append(selectedPanel, [
        el('h3', { class: 'section-title' }, t('home.mapTitle')),
        el('p', { class: 'mt-2 text-sm text-slate-400' }, t('home.mapHint')),
        el('div', { class: 'mt-4 space-y-1.5 text-sm text-slate-400' },
          el('div', { class: 'flex items-center gap-2' }, el('span', { class: 'w-3.5 h-3.5 rounded-sm', style: 'background:#18233b;border:1px solid rgba(255,255,255,.15)' }), t('home.legendZero')),
          el('div', { class: 'flex items-center gap-2' }, el('span', { class: 'w-3.5 h-3.5 rounded-sm', style: 'background:#14556b' }), '1–2 ' + t('common.points')),
          el('div', { class: 'flex items-center gap-2' }, el('span', { class: 'w-3.5 h-3.5 rounded-sm', style: 'background:#16b8c4' }), t('home.legendHigh')),
          el('div', { class: 'flex items-center gap-2' }, el('span', { class: 'w-2.5 h-2.5 rounded-full', style: 'background:#e5484d;border:1px solid #fff' }), t('common.cities')),
        ),
        el('p', { class: 'mt-4 text-[11px] leading-5 text-slate-500' }, t('home.attributions')),
      ]);
      return;
    }
    append(selectedPanel, [
      el('div', { class: 'flex items-center gap-3' },
        flagImg(selectedCca2, 'w-10 h-7 rounded-[4px] object-cover ring-1 ring-white/15'),
        el('div', { class: 'min-w-0' },
          el('h3', { class: 'font-bold text-lg truncate' }, selectedName),
          el('div', { class: 'text-xs text-slate-400' }, t('map.selectCountry')),
        ),
        el('div', { class: 'ms-auto' }, link(`/country/${selectedSlug}`, 'btn-secondary h-8 px-3 text-xs', t('map.openCountry'))),
      ),
      el('div', { class: 'mt-4 flex items-center justify-between text-sm' },
        el('span', { class: 'text-slate-400' }, t('map.citiesIn') + ' ' + selectedName),
        el('span', { class: 'text-xs text-slate-500' }, String(selectedCities.length)),
      ),
      el('div', { class: 'mt-2 max-h-64 overflow-auto divide-y divide-white/5' },
        selectedCities.length === 0
          ? el('p', { class: 'py-4 text-sm text-slate-500' }, t('map.noCities'))
          : selectedCities.slice(0, 24).map((c) => link(`/city/${c.slug}`, 'flex items-center justify-between gap-2 py-2.5 hover:text-cyan-300',
              el('span', { class: 'flex items-center gap-2 min-w-0' }, el('span', { class: 'truncate' }, c.display_name || c.name), c.is_capital ? el('span', { class: 'text-[10px] px-1.5 py-0.5 rounded bg-amber-400/15 text-amber-300' }, t('common.capital')) : null),
              el('span', { class: 'text-xs tabular-nums text-cyan-300 shrink-0' }, numberFormat(c.score ?? 0)),
            )),
      ),
      el('div', { class: 'mt-3 flex gap-2' },
        link(`/country/${selectedSlug}`, 'btn-primary flex-1 h-9 text-xs', t('map.openCountry')),
        el('button', { class: 'btn-secondary h-9 text-xs', onclick: () => { mapInstance?.resetView(); selectedSlug = ''; renderSelected(); } }, t('home.resetView')),
      ),
    ]);
  };

  // Stats / leaders section
  const statsGrid = el('div', { class: 'grid grid-cols-2 sm:grid-cols-3 lg:grid-cols-6 gap-3' });
  const topCountriesEl = el('div', { class: 'space-y-2' });
  const topCitiesEl = el('div', { class: 'space-y-2' });
  const challengeEl = el('div', {});
  const loadingStats = el('div', { class: 'grid grid-cols-2 sm:grid-cols-3 lg:grid-cols-6 gap-3' },
    ...Array.from({ length: 6 }, () => el('div', { class: 'skeleton h-20' })));

  const statsSection = el('section', { class: 'mx-auto max-w-7xl px-4 mt-10' },
    el('h2', { class: 'section-title' }, t('home.statsTitle')),
    el('div', { class: 'mt-4' }, loadingStats),
  );

  const leadersSection = el('section', { class: 'mx-auto max-w-7xl px-4 mt-10 grid gap-4 lg:grid-cols-3' },
    el('div', { class: 'card card-pad' }, el('div', { class: 'flex items-center justify-between' }, el('h3', { class: 'section-title' }, t('home.topCountriesTitle')), link('/leaderboard?tab=countries', 'text-xs text-cyan-300', t('common.viewAll'))), el('div', { class: 'mt-3' }, topCountriesEl)),
    el('div', { class: 'card card-pad' }, el('div', { class: 'flex items-center justify-between' }, el('h3', { class: 'section-title' }, t('home.topCitiesTitle')), link('/leaderboard?tab=cities', 'text-xs text-cyan-300', t('common.viewAll'))), el('div', { class: 'mt-3' }, topCitiesEl)),
    el('div', { class: 'card card-pad' }, el('h3', { class: 'section-title' }, t('home.activeChallengeTitle')), el('div', { class: 'mt-3' }, challengeEl)),
  );

  const howSection = el('section', { class: 'mx-auto max-w-7xl px-4 mt-10 pb-4' },
    el('h2', { class: 'section-title' }, t('home.howTitle')),
    el('div', { class: 'mt-4 grid gap-4 sm:grid-cols-3' },
      ...[1, 2, 3].map((n) => el('div', { class: 'card card-pad' },
        el('div', { class: 'w-8 h-8 rounded-lg bg-cyan-400/15 text-cyan-300 grid place-items-center font-bold' }, String(n)),
        el('h3', { class: 'mt-3 font-semibold' }, t(`home.how${n}Title`)),
        el('p', { class: 'mt-1 text-sm text-slate-400' }, t(`home.how${n}Body`)),
      )),
    ),
  );

  const mapSection = el('section', { class: 'mx-auto max-w-7xl px-4 mt-2', id: 'world-map-section' },
    el('div', { class: 'grid gap-4 lg:grid-cols-[1fr_320px]' },
      el('div', {},
        mapWrap,
        el('div', { class: 'mt-2 flex flex-wrap items-center justify-between gap-2 text-xs text-slate-500' },
          el('span', {}, t('home.mapHint')),
          el('div', { class: 'flex gap-2' },
            el('button', { class: 'btn-secondary h-8 px-3 text-xs', onclick: () => mapInstance?.resetView() }, t('home.resetView')),
          ),
        ),
      ),
      selectedPanel,
    ),
  );

  append(view, [hero, mapSection, statsSection, leadersSection, howSection]);
  renderSelected();

  // Search dropdown logic for home
  const resultsBox = searchBox.querySelector<HTMLElement>('#home-search-results')!;
  let searchTimer: number | undefined;
  searchInput.addEventListener('input', () => {
    window.clearTimeout(searchTimer);
    const q = searchInput.value.trim();
    if (!q) { resultsBox.classList.add('hidden'); clear(resultsBox); return; }
    searchTimer = window.setTimeout(async () => {
      try {
        const data = await apiGet<any>(`/api/v1/search?q=${encodeURIComponent(q)}&locale=${getLocale()}`);
        clear(resultsBox);
        resultsBox.classList.remove('hidden');
        for (const c of data.countries || []) {
          resultsBox.appendChild(link(`/country/${c.slug}`, 'flex items-center gap-2 px-2 py-2 rounded-lg hover:bg-white/5 text-sm',
            flagImg(c.cca2, 'w-6 h-4 rounded-[2px] object-cover'), el('span', { class: 'flex-1 truncate' }, c.display_name || c.name)));
        }
        for (const c of data.cities || []) {
          resultsBox.appendChild(link(`/city/${c.slug}`, 'flex items-center gap-2 px-2 py-2 rounded-lg hover:bg-white/5 text-sm',
            flagFor(c.flag || '', 'w-6 h-4 rounded-[2px] inline-block'), el('span', { class: 'flex-1 truncate' }, c.display_name || c.name), el('span', { class: 'text-xs text-slate-500' }, store.locale === 'fa' ? c.countryNameFa : c.countryName)));
        }
        if (!resultsBox.childElementCount) resultsBox.appendChild(el('div', { class: 'p-3 text-sm text-slate-500' }, t('leaderboard.noMatch')));
      } catch { /* ignore */ }
    }, 220);
  });
  document.addEventListener('click', (ev) => {
    if (!searchBox.contains(ev.target as Node)) resultsBox.classList.add('hidden');
  });

  // Load map + data in parallel
  try {
    const [meta, rawPoints, summary] = await Promise.all([
      loadCountryMeta(),
      loadCityPoints(),
      apiGet<any>('/api/v1/map/summary').catch(() => null),
    ]);
    const points = parseCityPoints(rawPoints);
    if (!document.body.contains(mapContainer)) return; // navigated away
    mapInstance = new WorldMap({
      container: mapContainer,
      meta,
      points,
      summary,
      locale: getLocale(),
      reducedMotion,
      onSelectCountry: async (slug, cca2) => {
        selectedSlug = slug; selectedCca2 = cca2;
        selectedFlag = (summary?.countries || []).find((c: any) => c.slug === slug)?.flag || '';
        const m = meta.find((x) => x.slug === slug);
        selectedName = getLocale() === 'fa' && m?.name_fa ? m.name_fa : (m?.name_en || slug);
        renderSelected();
        try {
          const data = await apiGet<any>(`/api/v1/cities?country=${encodeURIComponent(slug)}&locale=${getLocale()}`);
          selectedCities = data.cities || [];
        } catch { selectedCities = []; }
        renderSelected();
      },
      onSelectCity: (slug) => navigate(`/city/${slug}`),
      onReady: () => { mapSkeleton.remove(); mapInstance?.selectCountry('', undefined, false); },
      onError: (msg) => {
        mapSkeleton.remove();
        clear(mapWrap);
        mapWrap.appendChild(errorState(t('map.mapUnavailable'), () => renderHome(view, store), t('common.retry')));
      },
    });
    mapInstance.load();
  } catch {
    mapSkeleton.remove();
    clear(mapWrap);
    mapWrap.appendChild(errorState(t('home.errorMap'), () => renderHome(view, store), t('common.retry')));
  }

  // Overview data
  try {
    const [overview, lbCountries, lbCities, challenges] = await Promise.all([
      apiGet<any>('/api/v1/stats/overview'),
      apiGet<any>('/api/v1/leaderboards/countries?pageSize=5&locale=' + getLocale()),
      apiGet<any>('/api/v1/leaderboards/cities?pageSize=5&locale=' + getLocale()),
      apiGet<any>('/api/v1/challenges?status=active'),
    ]);
    if (!document.body.contains(view)) return;

    loadingStats.remove();
    const statItems: [string, string | number][] = [
      [t('home.statsCountries'), overview.counts.countries],
      [t('home.statsCities'), overview.counts.cities],
      [t('home.statsTeams'), overview.counts.teams],
      [t('home.statsUsers'), overview.counts.users],
      [t('home.statsEvents'), overview.counts.acceptedEvents],
      [t('home.stats24h'), overview.counts.acceptedLast24h],
    ];
    append(statsGrid, statItems.map(([label, value]) => el('div', { class: 'card p-4' },
      el('div', { class: 'text-2xl font-extrabold tabular-nums' }, numberFormat(Number(value))),
      el('div', { class: 'mt-1 text-xs text-slate-400' }, label),
    )));
    statsSection.replaceChild(statsGrid, statsSection.lastElementChild!);

    // Top countries
    clear(topCountriesEl);
    if (!lbCountries.rows?.length) append(topCountriesEl, el('p', { class: 'text-sm text-slate-500' }, t('leaderboard.empty')));
    for (const r of (lbCountries.rows || [])) {
      topCountriesEl.appendChild(link(`/country/${r.slug}`, 'flex items-center gap-2.5 py-1.5 hover:text-cyan-300',
        el('span', { class: 'w-5 text-xs text-slate-500 tabular-nums' }, String(r.rank)),
        flagImg(r.extra?.cca2 || '', 'w-6 h-4 rounded-[2px] object-cover'),
        el('span', { class: 'flex-1 truncate text-sm' }, r.display_name || r.name),
        el('span', { class: 'text-sm tabular-nums text-cyan-300' }, numberFormat(r.score)),
      ));
    }
    // Top cities
    clear(topCitiesEl);
    if (!lbCities.rows?.length) append(topCitiesEl, el('p', { class: 'text-sm text-slate-500' }, t('leaderboard.empty')));
    for (const r of (lbCities.rows || [])) {
      topCitiesEl.appendChild(link(`/city/${r.slug}`, 'flex items-center gap-2.5 py-1.5 hover:text-cyan-300',
        el('span', { class: 'w-5 text-xs text-slate-500 tabular-nums' }, String(r.rank)),
        flagFor(r.extra?.flag || '', 'w-6 h-4 rounded-[2px] inline-block align-middle shrink-0'),
        el('span', { class: 'flex-1 truncate text-sm' }, r.display_name || r.name),
        el('span', { class: 'text-sm tabular-nums text-cyan-300' }, numberFormat(r.score)),
      ));
    }
    // Active challenge
    clear(challengeEl);
    const ch = (challenges.challenges || [])[0];
    if (!ch) {
      append(challengeEl, el('p', { class: 'text-sm text-slate-500' }, t('home.noChallenge')));
    } else {
      const remaining = ch.ends_at - Date.now();
      const days = Math.max(0, Math.floor(remaining / 86400000));
      const hours = Math.max(0, Math.floor((remaining % 86400000) / 3600000));
      append(challengeEl, [
        el('div', { class: 'flex items-center gap-2' }, el('span', { class: 'chip-live fh-pulse' }, '● ' + t('challenges.status.active'))),
        el('h4', { class: 'mt-2 font-semibold' }, ch.title),
        el('p', { class: 'mt-1 text-xs text-slate-400' }, t('challenges.kind.' + ch.kind)),
        ch.leader ? el('div', { class: 'mt-3 flex items-center justify-between text-sm' },
          el('span', { class: 'text-slate-400' }, t('challenges.leaderboard')),
          el('span', { class: 'font-semibold text-cyan-300' }, `${ch.leader.label} · ${numberFormat(ch.leader.score)}`),
        ) : null,
        el('div', { class: 'mt-3 text-xs text-slate-400' }, `${t('challenges.endsIn')} ${days}${t('common.unknown') === 'نامشخص' ? ' روز ' : 'd '}${hours}h`),
        link(`/challenges/${ch.slug}`, 'btn-secondary mt-3 h-9 text-xs w-full', t('challenges.details')),
      ]);
    }
  } catch {
    statsSection.replaceChild(errorState(t('errors.network'), () => renderHome(view, store), t('common.retry')), statsSection.lastElementChild!);
  }
}
