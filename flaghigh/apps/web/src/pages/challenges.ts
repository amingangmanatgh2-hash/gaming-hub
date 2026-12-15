/** Challenges list (/challenges) and detail (/challenges/:slug): standings, join, countdown. */
import { el, append, link, clear, errorState, emptyState, flagFor } from '../lib/dom.ts';
import { apiGet, apiPost, ApiError } from '../lib/api.ts';
import { t, numberFormat, dateTimeFormat, formatCountdown } from '../i18n/index.ts';
import type { AppStore } from '../lib/store.ts';
import type { RouteMatch } from '../lib/router.ts';
import { navigate } from '../lib/router.ts';

let countdownTimer: number | undefined;
export function destroyChallengesPage(): void {
  if (countdownTimer) { window.clearInterval(countdownTimer); countdownTimer = undefined; }
}

function statusChip(status: string, label: string): HTMLElement {
  const cls = status === 'active' ? 'chip-live' : status === 'upcoming' ? 'chip-upcoming' : status === 'cancelled' ? 'chip-cancel' : 'chip-done';
  return el('span', { class: cls + (status === 'active' ? ' fh-pulse' : '') }, (status === 'active' ? '● ' : '') + label);
}

export async function renderChallenges(view: HTMLElement, store: AppStore, route: RouteMatch): Promise<void> {
  if (route.name === 'challenge' && route.params.slug) {
    return renderChallengeDetail(view, store, route.params.slug);
  }
  destroyChallengesPage();
  clear(view);
  let filter: 'all' | 'active' | 'upcoming' | 'completed' = (route.query.get('status') as any) || 'all';
  if (!['all', 'active', 'upcoming', 'completed'].includes(filter)) filter = 'all';

  const tabs = el('div', { class: 'flex flex-wrap gap-1.5' });
  const listHost = el('div', { class: 'mt-4 space-y-3' });

  const renderTabs = (): void => {
    clear(tabs);
    for (const f of ['all', 'active', 'upcoming', 'completed'] as const) {
      tabs.appendChild(el('button', {
        class: 'tab' + (filter === f ? ' tab-active' : ''),
        onclick: () => { filter = f; history.replaceState({}, '', f === 'all' ? '/challenges' : `/challenges?status=${f}`); renderTabs(); void load(); },
      }, t(`challenges.tabs.${f}`)));
    }
  };

  const load = async (): Promise<void> => {
    clear(listHost);
    append(listHost, [el('div', { class: 'skeleton h-24' }), el('div', { class: 'skeleton h-24' })]);
    try {
      const data = await apiGet<any>(`/api/v1/challenges${filter === 'all' ? '' : '?status=' + filter}`);
      if (!document.body.contains(view)) return;
      clear(listHost);
      const list = data.challenges || [];
      if (!list.length) { listHost.appendChild(emptyState(t('challenges.empty'), '🏆')); return; }
      for (const ch of list) {
        const rows = ch.standingsTop || [];
        listHost.appendChild(el('article', { class: 'card card-pad' },
          el('div', { class: 'flex flex-wrap items-start justify-between gap-3' },
            el('div', { class: 'min-w-0' },
              el('div', { class: 'flex items-center gap-2 flex-wrap' }, statusChip(ch.phase, t(`challenges.status.${ch.phase}`)), el('span', { class: 'chip bg-white/5 text-slate-300 border border-white/10' }, t(`challenges.kind.${ch.kind}`))),
              el('h2', { class: 'mt-2 text-lg font-bold' }, link(`/challenges/${ch.slug}`, 'hover:text-cyan-300', ch.title)),
              ch.description ? el('p', { class: 'mt-1 text-sm text-slate-400 line-clamp-2' }, ch.description) : null,
              el('div', { class: 'mt-2 flex flex-wrap gap-x-4 gap-y-1 text-xs text-slate-500' },
                el('span', {}, `${t('challenges.startsAt')}: ${dateTimeFormat(ch.starts_at)}`),
                el('span', {}, `${t('challenges.endsAt')}: ${dateTimeFormat(ch.ends_at)}`),
                el('span', {}, `${t('challenges.joins')}: ${numberFormat(ch.participant_count || 0)}`),
              ),
            ),
            link(`/challenges/${ch.slug}`, 'btn-secondary h-9 text-xs', t('challenges.details')),
          ),
          rows.length ? el('div', { class: 'mt-3 grid gap-1.5 sm:grid-cols-3' }, ...rows.map((r: any, i: number) =>
            el('div', { class: 'flex items-center justify-between rounded-lg bg-white/[0.03] px-2.5 py-1.5 text-sm' },
              el('span', { class: 'flex items-center gap-1.5 min-w-0' }, el('span', { class: 'text-xs text-slate-500' }, `${i + 1}.`), leaderLabel(r)),
              el('span', { class: 'tabular-nums text-cyan-300 font-semibold' }, numberFormat(r.score)),
            ))) : null,
        ));
      }
    } catch {
      clear(listHost);
      listHost.appendChild(errorState(t('errors.network'), () => void load(), t('common.retry')));
    }
  };

  renderTabs();
  append(view, el('div', { class: 'mx-auto max-w-5xl px-4 py-6' },
    el('h1', { class: 'text-2xl sm:text-3xl font-extrabold tracking-tight' }, t('challenges.title')),
    el('p', { class: 'mt-1 text-sm text-slate-400' }, t('challenges.subtitle')),
    el('div', { class: 'mt-4' }, tabs),
    listHost,
    el('p', { class: 'mt-4 text-xs text-slate-500' }, t('challenges.notes')),
  ));
  await load();
}

function leaderLabel(r: any): Node | string {
  const extra = r.extra || {};
  if (r.entityKind === 'city' && extra.slug) return el('span', { class: 'flex items-center gap-1.5 min-w-0' }, flagFor(extra.flag || '', 'w-5 h-3.5 rounded-[2px] inline-block shrink-0'), link(`/city/${extra.slug}`, 'truncate hover:text-cyan-300', r.label));
  if (r.entityKind === 'country' && extra.slug) return el('span', { class: 'flex items-center gap-1.5 min-w-0' }, flagFor(extra.flag || '', 'w-5 h-3.5 rounded-[2px] inline-block shrink-0'), link(`/country/${extra.slug}`, 'truncate hover:text-cyan-300', r.label));
  if (r.entityKind === 'team' && extra.slug) return link(`/team/${extra.slug}`, 'truncate hover:text-cyan-300', r.label);
  if (r.entityKind === 'user' && extra.username) return link(`/u/${extra.username}`, 'truncate hover:text-cyan-300', r.label);
  return el('span', { class: 'truncate' }, r.label);
}

async function renderChallengeDetail(view: HTMLElement, store: AppStore, slug: string): Promise<void> {
  destroyChallengesPage();
  clear(view);
  const host = el('div', { class: 'mx-auto max-w-5xl px-4 py-6' });
  view.appendChild(host);
  append(host, el('div', { class: 'space-y-3' }, el('div', { class: 'skeleton h-32' }), el('div', { class: 'skeleton h-64' })));
  let ch: any;
  try {
    ch = await apiGet<any>(`/api/v1/challenges/${encodeURIComponent(slug)}`);
  } catch (err) {
    clear(host);
    host.appendChild(err instanceof ApiError && err.status === 404 ? errorState(t('challenges.notFound')) : errorState(t('errors.network'), () => renderChallengeDetail(view, store, slug), t('common.retry')));
    return;
  }
  if (!document.body.contains(view)) return;
  clear(host);
  const phase: string = ch.phase || ch.status;
  const nowMs: number = typeof ch.nowMs === 'number' ? ch.nowMs : Date.now();
  const clockTarget = phase === 'upcoming' ? ch.starts_at : ch.ends_at;
  const clockLabel = phase === 'upcoming' ? t('challenges.startsIn') : phase === 'active' ? t('challenges.countdown') : t('challenges.ended');
  const clockEl = el('div', { class: 'text-2xl font-extrabold tabular-nums text-cyan-300', 'data-countdown': '1' }, phase === 'active' || phase === 'upcoming' ? formatCountdown((clockTarget - nowMs) / 1000) : '00:00:00');
  if (phase === 'active' || phase === 'upcoming') {
    countdownTimer = window.setInterval(() => {
      const secs = (clockTarget - Date.now()) / 1000;
      clockEl.textContent = formatCountdown(Math.max(0, secs));
      if (secs <= 0) { destroyChallengesPage(); window.dispatchEvent(new PopStateEvent('popstate')); }
    }, 1000);
  }

  const header = el('section', { class: 'card card-pad' },
    el('div', { class: 'flex flex-wrap items-start justify-between gap-4' },
      el('div', { class: 'min-w-0' },
        el('div', { class: 'flex items-center gap-2 flex-wrap' }, statusChip(phase, t(`challenges.status.${phase}`)), el('span', { class: 'chip bg-white/5 text-slate-300 border border-white/10' }, t(`challenges.kind.${ch.kind}`)), ch.finalized_at ? el('span', { class: 'chip-done' }, '🔒 ' + t('challenges.ended')) : null),
        el('h1', { class: 'mt-2 text-2xl sm:text-3xl font-extrabold tracking-tight' }, ch.title),
        ch.description ? el('p', { class: 'mt-2 text-sm text-slate-300' }, ch.description) : null,
        el('div', { class: 'mt-3 flex flex-wrap gap-x-5 gap-y-1 text-xs text-slate-400' },
          el('span', {}, `${t('challenges.startsAt')}: ${dateTimeFormat(ch.starts_at)}`),
          el('span', {}, `${t('challenges.endsAt')}: ${dateTimeFormat(ch.ends_at)}`),
          el('span', {}, `${t('challenges.joins')}: ${numberFormat(ch.participants?.length || 0)}`),
        ),
      ),
      el('div', { class: 'text-end' }, el('div', { class: 'text-xs text-slate-500' }, clockLabel), clockEl),
    ),
  );

  // Join / progress area
  const joinArea = el('section', { class: 'card card-pad mt-4' });
  const renderJoin = (): void => {
    clear(joinArea);
    const progress = ch.progress;
    if (phase !== 'active') {
      append(joinArea, el('p', { class: 'text-sm text-slate-400' }, phase === 'upcoming' ? t('challenges.startsIn') + ' ' + dateTimeFormat(ch.starts_at) : t('challenges.notes')));
      return;
    }
    if (ch.kind === 'city' || ch.kind === 'country') {
      append(joinArea, [
        el('h2', { class: 'section-title' }, t('challenges.standings')),
        el('p', { class: 'mt-1 text-sm text-slate-400' }, t('challenges.notes')),
      ]);
      return;
    }
    if (!store.authenticated) {
      append(joinArea, link(`/auth?next=${encodeURIComponent('/challenges/' + slug)}`, 'btn-primary', t('city.signInToParticipate')));
      return;
    }
    if (ch.kind === 'team') {
      if (!ch.myTeam) { append(joinArea, el('p', { class: 'text-sm text-slate-400' }, t('team.noTeam') + ' · ', link('/settings', 'text-cyan-300', t('team.create')))); return; }
      if (progress?.joined) {
        append(joinArea, el('div', { class: 'flex flex-wrap items-center gap-4' },
          el('span', { class: 'chip-live' }, '✓ ' + t('challenges.joined')),
          el('span', { class: 'text-sm text-slate-300' }, `${t('challenges.progress')}: `, el('strong', { class: 'text-cyan-300 tabular-nums' }, numberFormat(progress.score))),
          el('span', { class: 'text-xs text-slate-500' }, ch.myTeam.name),
        ));
      } else {
        append(joinArea, el('div', { class: 'flex flex-wrap items-center gap-3' },
          el('button', { class: 'btn-primary', onclick: async () => {
            try {
              await apiPost(`/api/v1/challenges/${encodeURIComponent(slug)}/join`, { entityKind: 'team' });
              store.toast('success', t('challenges.joined'));
              window.dispatchEvent(new PopStateEvent('popstate'));
            } catch (err) { store.toast('error', err instanceof ApiError ? (err.code === 'forbidden' ? t('challenges.joinTeamOnly') : err.message) : t('errors.network')); }
          } }, t('challenges.join')),
          el('span', { class: 'text-xs text-slate-500' }, t('challenges.joinTeamOnly')),
        ));
      }
      return;
    }
    // user challenge
    if (progress?.joined) {
      append(joinArea, el('div', { class: 'flex flex-wrap items-center gap-4' },
        el('span', { class: 'chip-live' }, '✓ ' + t('challenges.joined')),
        el('span', { class: 'text-sm text-slate-300' }, `${t('challenges.progress')}: `, el('strong', { class: 'text-cyan-300 tabular-nums' }, numberFormat(progress.score))),
      ));
    } else {
      append(joinArea, el('button', { class: 'btn-primary', onclick: async () => {
        try {
          await apiPost(`/api/v1/challenges/${encodeURIComponent(slug)}/join`, { entityKind: 'user' });
          store.toast('success', t('challenges.joined'));
          window.dispatchEvent(new PopStateEvent('popstate'));
        } catch (err) { store.toast('error', err instanceof ApiError ? err.message : t('errors.network')); }
      } }, t('challenges.join')));
    }
  };

  // Standings table
  const standings = ch.standings?.rows || [];
  const standingsSection = el('section', { class: 'card card-pad mt-4' },
    el('div', { class: 'flex items-center justify-between' },
      el('h2', { class: 'section-title' }, t('challenges.standings')),
      ch.standings?.final ? el('span', { class: 'chip-done' }, '🔒 ' + t('challenges.ended')) : el('span', { class: 'chip-live fh-pulse' }, '● ' + t('challenges.live')),
    ),
    standings.length === 0
      ? el('p', { class: 'mt-3 text-sm text-slate-500' }, t('challenges.noStandings'))
      : el('div', { class: 'mt-3 overflow-auto' },
          el('table', { class: 'data-table' },
            el('thead', {}, el('tr', {}, el('th', { class: 'w-14' }, '#'), el('th', {}, t('common.user')), el('th', { class: 'text-end' }, t('common.score')), el('th', { class: 'text-end' }, t('common.updatedAt')))),
            el('tbody', {}, ...standings.map((r: any) => el('tr', {},
              el('td', { class: 'tabular-nums text-slate-400' }, String(r.rank)),
              el('td', {}, leaderLabel(r)),
              el('td', { class: 'text-end font-bold tabular-nums text-cyan-300' }, numberFormat(r.score)),
              el('td', { class: 'text-end text-xs text-slate-500 tabular-nums' }, r.firstAcceptAt ? dateTimeFormat(r.firstAcceptAt) : '—'),
            ))),
          )),
  );

  const participants = ch.participants || [];
  const participantsSection = (ch.kind === 'team' || ch.kind === 'user') && participants.length ? el('section', { class: 'card card-pad mt-4' },
    el('h2', { class: 'section-title' }, t('challenges.participants')),
    el('div', { class: 'mt-3 flex flex-wrap gap-2' }, ...participants.map((p: any) =>
      el('span', { class: 'chip bg-white/5 border border-white/10 text-slate-200' }, p.entity_kind === 'user' && p.entity_id ? p.label : (p.label || `${p.entity_kind} #${p.entity_id}`)))),
  ) : null;

  append(host, [
    el('div', { class: 'mb-3 text-sm' }, link('/challenges', 'text-slate-400 hover:text-cyan-300', '← ' + t('challenges.title'))),
    header, joinArea, standingsSection,
    participantsSection,
    el('p', { class: 'mt-4 text-xs text-slate-500' }, t('challenges.notes')),
  ].filter(Boolean) as HTMLElement[]);
  renderJoin();
}
