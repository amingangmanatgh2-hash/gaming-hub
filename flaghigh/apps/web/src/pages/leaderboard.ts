/**
 * Leaderboard page: tabs for cities / countries / teams / users with pagination
 * and client-side name filtering. Data comes from /api/v1/leaderboards/:type.
 */
import { el, append, flagImg, flagFor, link, clear, errorState, emptyState } from '../lib/dom.ts';
import { apiGet } from '../lib/api.ts';
import { t, numberFormat } from '../i18n/index.ts';
import type { AppStore } from '../lib/store.ts';
import { navigate, type RouteMatch } from '../lib/router.ts';

type Tab = 'cities' | 'countries' | 'teams' | 'users';

export async function renderLeaderboard(view: HTMLElement, store: AppStore, route: RouteMatch): Promise<void> {
  clear(view);
  let activeTab = (route.query.get('tab') as Tab) || 'cities';
  if (!['cities', 'countries', 'teams', 'users'].includes(activeTab)) activeTab = 'cities';
  let page = Math.max(1, Number(route.query.get('page') || '1') || 1);
  const pageSize = 25;
  let filter = '';
  let loadSeq = 0;

  const tabs = el('div', { class: 'flex flex-wrap gap-1.5', role: 'tablist' });
  const filterInput = el('input', { type: 'search', class: 'input h-9 max-w-xs', placeholder: t('leaderboard.searchPlaceholder'), 'aria-label': t('leaderboard.searchPlaceholder') });
  const tableHost = el('div', { class: 'mt-4' });
  const pager = el('div', { class: 'mt-4 flex items-center justify-between gap-3 text-sm' });
  const note = el('p', { class: 'mt-3 text-xs text-slate-500' }, t('leaderboard.cachedNote'));

  const tabButtons: HTMLButtonElement[] = [];
  const renderTabs = (): void => {
    clear(tabs);
    tabButtons.length = 0;
    for (const tb of ['cities', 'countries', 'teams', 'users'] as Tab[]) {
      const btn = el('button', {
        class: 'tab' + (activeTab === tb ? ' tab-active' : ''), role: 'tab', 'aria-selected': activeTab === tb ? 'true' : 'false',
        onclick: () => {
          activeTab = tb; page = 1; filter = ''; filterInput.value = '';
          renderTabs();
          history.replaceState({}, '', `/leaderboard?tab=${tb}&page=1`);
          void load();
        },
      }, t(`leaderboard.tabs.${tb}`));
      tabButtons.push(btn);
      tabs.appendChild(btn);
    }
  };

  filterInput.addEventListener('input', () => {
    filter = filterInput.value.trim().toLowerCase();
    applyFilter();
  });

  let lastRows: any[] = [];
  const applyFilter = (): void => {
    const body = tableHost.querySelector('tbody');
    if (!body) return;
    let visible = 0;
    for (const tr of Array.from(body.querySelectorAll<HTMLTableRowElement>('tr'))) {
      const name = (tr.dataset.name || '').toLowerCase();
      const show = !filter || name.includes(filter);
      tr.style.display = show ? '' : 'none';
      if (show) visible++;
    }
    const none = tableHost.querySelector<HTMLElement>('[data-empty-filter]');
    if (none) none.style.display = visible === 0 ? '' : 'none';
  };

  const load = async (): Promise<void> => {
    const seq = ++loadSeq;
    clear(tableHost);
    append(tableHost, el('div', { class: 'space-y-2' }, ...Array.from({ length: 8 }, () => el('div', { class: 'skeleton h-11' }))));
    clear(pager);
    try {
      const data = await apiGet<any>(`/api/v1/leaderboards/${activeTab}?page=${page}&pageSize=${pageSize}&locale=${store.locale}`);
      if (seq !== loadSeq) return;
      lastRows = data.rows || [];
      clear(tableHost);
      if (!lastRows.length) {
        tableHost.appendChild(emptyState(t('leaderboard.empty'), '🏁', { href: '/', label: t('home.ctaExplore') }));
        return;
      }
      const cols = columnsFor(activeTab);
      const thead = el('thead', {}, el('tr', {}, el('th', { class: 'w-16' }, t('leaderboard.columns.rank')), ...cols.map((c) => el('th', {}, c.label)), el('th', { class: 'text-end' }, t('leaderboard.columns.score'))));
      const tbody = el('tbody');
      for (const r of lastRows) {
        const row = el('tr', { 'data-name': `${r.display_name || r.name} ${r.slug}`, class: 'cursor-pointer', onclick: () => { navigate(rowHref(activeTab, r)); } });
        row.appendChild(el('td', { class: 'tabular-nums text-slate-400' }, String(r.rank)));
        for (const c of cols) row.appendChild(el('td', {}, ...c.render(r)));
        row.appendChild(el('td', { class: 'text-end font-bold tabular-nums text-cyan-300' }, numberFormat(r.score)));
        tbody.appendChild(row);
      }
      const table = el('table', { class: 'data-table' }, thead, tbody);
      tableHost.appendChild(el('div', { class: 'card overflow-hidden overflow-x-auto' }, table));
      const noMatch = el('div', { class: 'p-4 text-center text-sm text-slate-500', 'data-empty-filter': '1', style: 'display:none' }, t('leaderboard.noMatch'));
      tableHost.appendChild(noMatch);

      // pager
      const totalPages = Math.max(1, Math.ceil((data.total || 0) / pageSize));
      append(pager, [
        el('span', { class: 'text-slate-400 text-sm' }, `${t('leaderboard.showing')} ${(page - 1) * pageSize + 1}–${Math.min(page * pageSize, data.total || 0)} ${t('common.of')} ${numberFormat(data.total || 0)} ${t('leaderboard.ofResults')}`),
        el('div', { class: 'flex items-center gap-2' },
          el('button', { class: 'btn-secondary h-8 px-3 text-xs', disabled: page <= 1, onclick: () => { page--; updatePageUrl(); void load(); } }, t('common.prev')),
          el('span', { class: 'text-xs text-slate-400 tabular-nums' }, `${page} / ${totalPages}`),
          el('button', { class: 'btn-secondary h-8 px-3 text-xs', disabled: page >= totalPages, onclick: () => { page++; updatePageUrl(); void load(); } }, t('common.next')),
        ),
      ]);
      applyFilter();
    } catch {
      if (seq !== loadSeq) return;
      clear(tableHost);
      tableHost.appendChild(errorState(t('errors.network'), () => void load(), t('common.retry')));
    }
  };

  const updatePageUrl = (): void => {
    history.replaceState({}, '', `/leaderboard?tab=${activeTab}&page=${page}`);
  };

  renderTabs();
  append(view, [
    el('div', { class: 'mx-auto max-w-6xl px-4 py-6' },
      el('div', { class: 'flex flex-wrap items-end justify-between gap-3' },
        el('div', {},
          el('h1', { class: 'text-2xl sm:text-3xl font-extrabold tracking-tight' }, t('leaderboard.title')),
          el('p', { class: 'mt-1 text-sm text-slate-400' }, t('leaderboard.subtitle')),
        ),
        filterInput,
      ),
      el('div', { class: 'mt-4' }, tabs),
      tableHost,
      pager,
      note,
    ),
  ]);
  await load();
}

function rowHref(tab: Tab, r: any): string {
  if (tab === 'cities') return `/city/${r.slug}`;
  if (tab === 'countries') return `/country/${r.slug}`;
  if (tab === 'teams') return `/team/${r.slug}`;
  return `/u/${r.slug}`;
}

function columnsFor(tab: Tab): { label: string; render: (r: any) => (Node | string | null)[] }[] {
  if (tab === 'cities') {
    return [
      { label: t('leaderboard.columns.name'), render: (r) => [flagFor(r.extra?.flag || '', 'w-6 h-4 rounded-[2px] inline-block me-2 align-middle'), link(`/city/${r.slug}`, 'font-medium hover:text-cyan-300', r.display_name || r.name)] },
      { label: t('leaderboard.columns.country'), render: (r) => [link(`/country/${r.extra?.countrySlug || ''}`, 'text-xs text-slate-400 hover:text-cyan-300', r.extra?.countryNameFa || r.extra?.countryName || '—')] },
    ];
  }
  if (tab === 'countries') {
    return [
      { label: t('leaderboard.columns.name'), render: (r) => [flagImg(r.extra?.cca2 || '', 'w-6 h-4 rounded-[2px] inline-block me-2 align-middle'), link(`/country/${r.slug}`, 'font-medium hover:text-cyan-300', r.display_name || r.name)] },
      { label: t('country.capital'), render: (r) => [el('span', { class: 'text-xs text-slate-400' }, r.extra?.capital || '—')] },
    ];
  }
  if (tab === 'teams') {
    return [
      { label: t('leaderboard.columns.name'), render: (r) => [link(`/team/${r.slug}`, 'font-medium hover:text-cyan-300', r.name)] },
      { label: t('leaderboard.columns.members'), render: (r) => [el('span', { class: 'text-xs text-slate-400 tabular-nums' }, String(r.extra?.members ?? 0))] },
    ];
  }
  return [
    { label: t('leaderboard.columns.name'), render: (r) => [link(`/u/${r.slug}`, 'font-medium hover:text-cyan-300', r.display_name || r.name), el('span', { class: 'ms-2 text-xs text-slate-500' }, '@' + r.slug)] },
    { label: t('leaderboard.columns.city'), render: (r) => [el('span', { class: 'text-xs text-slate-400' }, r.extra?.homeCity || '—')] },
  ];
}
