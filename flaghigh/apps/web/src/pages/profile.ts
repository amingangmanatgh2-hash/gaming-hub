/** Public user profile (/u/:username): score, rank, badges, team, history, report. */
import { el, append, link, clear, errorState, flagFor, type Child } from '../lib/dom.ts';
import { apiGet, apiPost, ApiError } from '../lib/api.ts';
import { t, numberFormat, dateFormat, dateTimeFormat } from '../i18n/index.ts';
import type { AppStore } from '../lib/store.ts';
import type { RouteMatch } from '../lib/router.ts';

export async function renderProfile(view: HTMLElement, store: AppStore, route: RouteMatch): Promise<void> {
  clear(view);
  const username = route.params.username;
  const host = el('div', { class: 'mx-auto max-w-4xl px-4 py-6' });
  view.appendChild(host);
  append(host, el('div', { class: 'space-y-3' }, ...Array.from({ length: 3 }, () => el('div', { class: 'skeleton h-24' }))));
  let profile: any;
  try {
    profile = await apiGet<any>(`/api/v1/users/${encodeURIComponent(username)}`);
  } catch (err) {
    clear(host);
    host.appendChild(err instanceof ApiError && err.status === 404 ? errorState(t('profile.notFound')) : errorState(t('errors.network'), () => renderProfile(view, store, route), t('common.retry')));
    return;
  }
  if (!document.body.contains(view)) return;
  clear(host);

  if (profile.private) {
    append(host, el('section', { class: 'card card-pad text-center py-12' },
      el('div', { class: 'text-4xl mb-3' }, '🔒'),
      el('h1', { class: 'text-xl font-bold' }, profile.display_name || profile.username),
      el('p', { class: 'mt-2 text-sm text-slate-400' }, t('profile.private')),
    ));
    return;
  }

  const displayName = profile.display_name || profile.username;
  const header = el('section', { class: 'card card-pad' },
    el('div', { class: 'flex flex-wrap items-start gap-4' },
      profile.avatar_url
        ? el('img', { src: profile.avatar_url, alt: '', class: 'w-16 h-16 rounded-full object-cover ring-1 ring-white/15' })
        : el('div', { class: 'w-16 h-16 rounded-full bg-cyan-400/15 text-cyan-300 grid place-items-center text-2xl font-black' }, displayName.slice(0, 1).toUpperCase()),
      el('div', { class: 'min-w-0 flex-1' },
        el('div', { class: 'text-xs uppercase tracking-wide text-slate-500' }, t('profile.title')),
        el('h1', { class: 'text-2xl font-extrabold tracking-tight' }, displayName),
        el('div', { class: 'text-sm text-slate-400' }, '@' + profile.username),
        profile.bio ? el('p', { class: 'mt-2 text-sm text-slate-300' }, profile.bio) : null,
        el('div', { class: 'mt-2 flex flex-wrap gap-x-4 gap-y-1 text-xs text-slate-400' },
          el('span', {}, `${t('profile.joined')}: ${dateFormat(profile.created_at)}`),
          profile.home_city_slug ? el('span', {}, `${t('profile.homeCity')}: `, link(`/city/${profile.home_city_slug}`, 'text-cyan-300 hover:underline', profile.home_city_name)) : null,
          profile.team_slug ? el('span', {}, `${t('profile.team')}: `, link(`/team/${profile.team_slug}`, 'text-cyan-300 hover:underline', profile.team_name)) : el('span', {}, `${t('profile.team')}: ${t('profile.noTeam')}`),
        ),
      ),
      el('div', { class: 'flex gap-6' },
        el('div', { class: 'text-end' }, el('div', { class: 'text-xs text-slate-500' }, t('profile.score')), el('div', { class: 'text-3xl font-extrabold text-cyan-300 tabular-nums' }, numberFormat(profile.score))),
        el('div', { class: 'text-end' }, el('div', { class: 'text-xs text-slate-500' }, t('profile.rank')), el('div', { class: 'text-3xl font-extrabold tabular-nums' }, profile.rank != null ? `#${numberFormat(profile.rank)}` : '—')),
      ),
    ),
  );

  const badges = (profile.badges || []) as any[];
  const badgesSection = el('section', { class: 'card card-pad mt-4' },
    el('h2', { class: 'section-title' }, t('profile.badges')),
    badges.length === 0
      ? el('p', { class: 'mt-3 text-sm text-slate-500' }, t('profile.noBadges'))
      : el('div', { class: 'mt-3 flex flex-wrap gap-3' }, ...badges.map((b) =>
          el('div', { class: 'rounded-xl border border-white/10 bg-white/[0.03] px-3 py-2.5 flex items-center gap-2.5', title: dateTimeFormat(b.awarded_at) },
            el('span', { class: 'text-2xl leading-none' }, b.icon || '🏅'),
            el('div', {},
              el('div', { class: 'text-sm font-semibold' }, store.locale === 'fa' && b.name_fa ? b.name_fa : (b.name_en || b.code)),
              el('div', { class: 'text-[11px] text-slate-500' }, dateFormat(b.awarded_at)),
            ),
          ))),
  );

  const history = (profile.history || []) as any[];
  const historySection = el('section', { class: 'card card-pad mt-4' },
    el('div', { class: 'flex items-center justify-between' },
      el('h2', { class: 'section-title' }, t('profile.history')),
      (!profile.show_activity) ? el('span', { class: 'text-xs text-slate-500' }, t('profile.activityHidden')) : null,
    ),
    history.length === 0
      ? el('p', { class: 'mt-3 text-sm text-slate-500' }, t('profile.noHistory'))
      : el('ul', { class: 'mt-3 divide-y divide-white/5' }, ...history.map((h) =>
          el('li', { class: 'py-2.5 flex items-center justify-between text-sm' },
            el('span', { class: 'flex items-center gap-2' }, flagFor(h.country_flag || '', 'w-6 h-4 rounded-[2px] inline-block align-middle'), link(`/city/${h.city_slug}`, 'hover:text-cyan-300', store.locale === 'fa' ? (h.city_name_fa || h.city_name) : h.city_name)),
            el('span', { class: 'text-xs text-slate-500 tabular-nums' }, dateTimeFormat(h.accepted_at)),
          ))),
  );

  // Report button (only for signed-in users viewing someone else)
  const reportRow = el('div', { class: 'mt-4 flex justify-end' });
  if (store.authenticated && store.user && store.user.username !== profile.username) {
    reportRow.appendChild(el('button', { class: 'btn-ghost text-xs h-8 px-3', onclick: async () => {
      const reason = prompt(t('profile.reportUser') + ' (spam / abuse / impersonation / cheating / other)', 'spam');
      if (!reason) return;
      const allowed = ['spam', 'abuse', 'impersonation', 'cheating', 'other'];
      try {
        await apiPost('/api/v1/reports', { targetKind: 'user', targetId: profile.id, reason: allowed.includes(reason) ? reason : 'other', details: '' });
        store.toast('success', t('panel.updated'));
      } catch (err) { store.toast('error', err instanceof ApiError ? err.message : t('errors.network')); }
    } }, '⚑ ' + t('profile.reportUser')));
  }

  append(host, [header, reportRow, badgesSection, historySection]);
}

function badgeEmoji(icon: string | undefined): string {
  const map: Record<string, string> = {
    flag: '🚩', star: '⭐', globe: '🌍', trophy: '🏆', fire: '🔥', shield: '🛡️',
    users: '👥', zap: '⚡', medal: '🏅', crown: '👑',
  };
  return map[String(icon || '').toLowerCase()] || '🏅';
}
