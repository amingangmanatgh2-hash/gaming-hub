/** Country page: flag, total score, rank, metadata and its cities. */
import { el, append, flagImg, link, clear, errorState } from '../lib/dom.ts';
import { apiGet, ApiError } from '../lib/api.ts';
import { t, numberFormat, dateTimeFormat } from '../i18n/index.ts';
import type { AppStore } from '../lib/store.ts';
import type { RouteMatch } from '../lib/router.ts';

export async function renderCountry(view: HTMLElement, store: AppStore, route: RouteMatch): Promise<void> {
  clear(view);
  const host = el('div', { class: 'mx-auto max-w-5xl px-4 py-6' });
  view.appendChild(host);
  append(host, el('div', { class: 'space-y-3' }, ...Array.from({ length: 3 }, () => el('div', { class: 'skeleton h-24' }))));
  let country: any;
  try {
    country = await apiGet<any>(`/api/v1/countries/${encodeURIComponent(route.params.slug)}?locale=${store.locale}`);
  } catch (err) {
    clear(host);
    host.appendChild(err instanceof ApiError && err.status === 404 ? errorState(t('country.notFound')) : errorState(t('errors.network'), () => renderCountry(view, store, route), t('common.retry')));
    return;
  }
  if (!document.body.contains(view)) return;
  clear(host);
  const displayName = country.display_name || country.name || country.name_en;
  const flagCode = String(country.cca2 || '').toLowerCase();

  const header = el('section', { class: 'card card-pad' },
    el('div', { class: 'flex flex-wrap items-start gap-4' },
      flagImg(flagCode, 'w-20 h-14 rounded-lg object-cover ring-1 ring-white/15'),
      el('div', { class: 'min-w-0 flex-1' },
        el('div', { class: 'text-xs uppercase tracking-wide text-slate-500' }, t('country.title')),
        el('h1', { class: 'text-2xl sm:text-3xl font-extrabold tracking-tight' }, displayName),
        el('div', { class: 'mt-1 flex flex-wrap gap-x-4 gap-y-1 text-xs text-slate-400' },
          el('span', {}, `${t('country.capital')}: ${country.capital || '—'}`),
          el('span', {}, `${t('country.region')}: ${country.region || '—'}`),
          country.subregion ? el('span', {}, `${t('country.subregion')}: ${country.subregion}`) : null,
          country.area_km2 ? el('span', {}, `${t('country.area')}: ${numberFormat(Math.round(country.area_km2))} km²`) : null,
          el('span', {}, country.is_independent ? t('country.independent') : t('country.territory')),
        ),
      ),
      el('div', { class: 'flex gap-6' },
        el('div', { class: 'text-end' },
          el('div', { class: 'text-xs text-slate-500' }, t('country.score')),
          el('div', { class: 'text-3xl font-extrabold text-cyan-300 tabular-nums' }, numberFormat(country.score)),
        ),
        el('div', { class: 'text-end' },
          el('div', { class: 'text-xs text-slate-500' }, t('country.rank')),
          el('div', { class: 'text-3xl font-extrabold tabular-nums' }, country.rank != null ? `#${numberFormat(country.rank)}` : '—'),
        ),
      ),
    ),
    el('div', { class: 'mt-4 flex items-center gap-4 text-xs text-slate-400' },
      el('span', {}, `${t('country.totalCities')}: ${numberFormat(country.cityCount || 0)}`),
      country.last_event_at ? el('span', {}, `${t('common.lastEvent')}: ${dateTimeFormat(country.last_event_at)}`) : null,
      el('button', { class: 'btn-ghost h-8 px-2 text-xs ms-auto', onclick: async () => {
        try { await navigator.clipboard.writeText(window.location.href); store.toast('success', t('common.copied')); }
        catch { store.toast('info', window.location.href); }
      } }, '🔗 ' + t('common.copyLink')),
    ),
  );

  const cities = (country.cities || []) as any[];
  const citiesSection = el('section', { class: 'card card-pad mt-4' },
    el('div', { class: 'flex items-center justify-between' }, el('h2', { class: 'section-title' }, t('country.cities')), el('span', { class: 'text-xs text-slate-500' }, `${numberFormat(country.cityCount || 0)}`)),
    cities.length === 0
      ? el('p', { class: 'mt-3 text-sm text-slate-500' }, t('country.noCities'))
      : el('div', { class: 'mt-3 overflow-auto' },
          el('table', { class: 'data-table' },
            el('thead', {}, el('tr', {}, el('th', {}, t('common.city')), el('th', {}, t('common.population')), el('th', { class: 'text-end' }, t('common.score')))),
            el('tbody', {}, ...cities.map((c) => el('tr', { class: 'cursor-pointer', onclick: () => { location.hash = ''; history.pushState({}, '', `/city/${c.slug}`); window.dispatchEvent(new PopStateEvent('popstate')); } },
              el('td', {}, el('span', { class: 'me-2' }, c.is_capital ? '★' : '•'), link(`/city/${c.slug}`, 'hover:text-cyan-300 font-medium', c.display_name || c.name)),
              el('td', { class: 'text-xs text-slate-400 tabular-nums' }, numberFormat(c.population || 0)),
              el('td', { class: 'text-end tabular-nums text-cyan-300 font-semibold' }, numberFormat(c.score ?? 0)),
            ))),
          ),
        ),
  );

  append(host, [header, citiesSection]);
}
