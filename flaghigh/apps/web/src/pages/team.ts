/** Team page: public team profile + management actions for owner/admins + create/join flow. */
import { el, append, link, clear, errorState } from '../lib/dom.ts';
import { api, apiGet, apiPost, apiPatch, ApiError } from '../lib/api.ts';
import { t, numberFormat, dateFormat } from '../i18n/index.ts';
import type { AppStore } from '../lib/store.ts';
import type { RouteMatch } from '../lib/router.ts';

export async function renderTeam(view: HTMLElement, store: AppStore, route: RouteMatch): Promise<void> {
  clear(view);
  const slug = route.params.slug;
  const host = el('div', { class: 'mx-auto max-w-5xl px-4 py-6' });
  view.appendChild(host);
  append(host, el('div', { class: 'space-y-3' }, ...Array.from({ length: 3 }, () => el('div', { class: 'skeleton h-24' }))));
  let team: any;
  try {
    team = await apiGet<any>(`/api/v1/teams/${encodeURIComponent(slug)}`);
  } catch (err) {
    clear(host);
    host.appendChild(err instanceof ApiError && err.status === 404 ? errorState(t('team.notFound'), undefined) : errorState(t('errors.network'), () => renderTeam(view, store, route), t('common.retry')));
    return;
  }
  if (!document.body.contains(view)) return;
  clear(host);

  const myRole = store.user && team.members?.find((m: any) => m.user_id === store.user!.id)?.role;
  const isAdmin = myRole === 'owner' || myRole === 'admin';

  const header = el('section', { class: 'card card-pad' },
    el('div', { class: 'flex flex-wrap items-start gap-4' },
      team.logo_key
        ? el('img', { src: `/media/${team.logo_key}`, class: 'w-16 h-16 rounded-2xl object-cover ring-1 ring-white/15', alt: '' })
        : el('div', { class: 'w-16 h-16 rounded-2xl bg-cyan-400/15 text-cyan-300 grid place-items-center text-2xl font-black' }, team.name.slice(0, 1).toUpperCase()),
      el('div', { class: 'min-w-0 flex-1' },
        el('div', { class: 'text-xs uppercase tracking-wide text-slate-500' }, t('team.title')),
        el('h1', { class: 'text-2xl sm:text-3xl font-extrabold tracking-tight' }, team.name),
        team.description ? el('p', { class: 'mt-1 text-sm text-slate-400' }, team.description) : null,
        el('div', { class: 'mt-2 flex flex-wrap gap-x-4 gap-y-1 text-xs text-slate-400' },
          team.home_city_slug ? el('span', {}, `${t('team.homeCity')}: `, link(`/city/${team.home_city_slug}`, 'text-cyan-300 hover:underline', team.home_city_name)) : null,
          el('span', {}, `${t('team.members')}: ${numberFormat(team.member_count)}`),
          el('span', {}, `${t('team.memberSince')}: ${dateFormat(team.created_at)}`),
        ),
      ),
      el('div', { class: 'flex gap-6' },
        el('div', { class: 'text-end' }, el('div', { class: 'text-xs text-slate-500' }, t('team.score')), el('div', { class: 'text-3xl font-extrabold text-cyan-300 tabular-nums' }, numberFormat(team.score))),
        el('div', { class: 'text-end' }, el('div', { class: 'text-xs text-slate-500' }, t('team.rank')), el('div', { class: 'text-3xl font-extrabold tabular-nums' }, team.rank != null ? `#${numberFormat(team.rank)}` : '—')),
      ),
    ),
  );

  const membersSection = el('section', { class: 'card card-pad mt-4' },
    el('div', { class: 'flex items-center justify-between gap-2 flex-wrap' },
      el('h2', { class: 'section-title' }, t('team.members')),
      el('span', { class: 'text-xs text-slate-500' }, t('team.roleHint')),
    ),
    el('div', { class: 'mt-3 overflow-auto' },
      el('table', { class: 'data-table' },
        el('thead', {}, el('tr', {}, el('th', {}, t('common.user')), el('th', {}, t('team.role')), el('th', {}, t('team.joinedAt')), el('th', { class: 'text-end' }, t('common.score')), el('th', {}))),
        el('tbody', {}, ...(team.members || []).map((m: any) => {
          const roleChip = m.role === 'owner' ? 'chip bg-amber-400/15 text-amber-300 border border-amber-400/25' : m.role === 'admin' ? 'chip bg-sky-400/15 text-sky-300 border border-sky-400/25' : 'chip bg-slate-500/15 text-slate-300 border border-slate-500/25';
          const roleLabel = m.role === 'owner' ? t('team.owner') : m.role === 'admin' ? t('team.admin') : t('team.member');
          const actions = el('td', { class: 'text-end whitespace-nowrap' });
          if (store.user && isAdmin && m.role !== 'owner' && m.user_id !== store.user.id) {
            if (myRole === 'owner') {
              actions.appendChild(el('button', { class: 'btn-ghost h-7 px-2 text-xs', onclick: () => memberAction(slug, m.username, { action: m.role === 'admin' ? 'set_role' : 'set_role', role: m.role === 'admin' ? 'member' : 'admin' }, store) }, m.role === 'admin' ? t('team.setRoleMember') : t('team.setRoleOwner')));
              if (m.role !== 'admin') actions.appendChild(el('button', { class: 'btn-ghost h-7 px-2 text-xs', onclick: () => { if (confirm(t('team.transferConfirm'))) void memberAction(slug, m.username, { action: 'transfer_ownership' }, store); } }, t('team.transfer')));
            }
            actions.appendChild(el('button', { class: 'btn-danger h-7 px-2 text-xs', onclick: () => { if (confirm(t('team.removeMember') + '?')) void memberAction(slug, m.username, { action: 'remove' }, store); } }, t('team.removeMember')));
          }
          return el('tr', {},
            el('td', {}, link(`/u/${m.username}`, 'font-medium hover:text-cyan-300', m.display_name || m.username), el('span', { class: 'ms-1.5 text-xs text-slate-500' }, '@' + m.username)),
            el('td', {}, el('span', { class: roleChip }, roleLabel)),
            el('td', { class: 'text-xs text-slate-400' }, dateFormat(m.joined_at)),
            el('td', { class: 'text-end tabular-nums text-cyan-300' }, numberFormat(m.score ?? 0)),
            actions,
          );
        })),
      ),
    ),
  );

  // Invitation / settings / leave for admins & members
  const manageSection = el('section', { class: 'card card-pad mt-4' });
  if (store.authenticated && store.user) {
    if (myRole && isAdmin) {
      const inviteInput = el('input', { class: 'input h-9 max-w-xs', placeholder: t('team.inviteUsername'), 'aria-label': t('team.inviteUsername'), autocomplete: 'off' });
      const roleSelect = el('select', { class: 'input h-9 w-36' }, el('option', { value: 'member' }, t('team.member')), el('option', { value: 'admin' }, t('team.admin')));
      const inviteResult = el('div', { class: 'mt-3' });
      append(manageSection, [
        el('h2', { class: 'section-title' }, t('team.invite')),
        el('div', { class: 'mt-3 flex flex-wrap gap-2' },
          inviteInput, roleSelect,
          el('button', { class: 'btn-primary h-9', onclick: async () => {
            const username = inviteInput.value.trim().toLowerCase();
            if (!username) { store.toast('error', t('auth.invalidUsername')); return; }
            try {
              const res = await apiPost<any>(`/api/v1/teams/${encodeURIComponent(slug)}/invitations`, { username, role: roleSelect.value });
              inviteInput.value = '';
              clear(inviteResult);
              append(inviteResult, [
                el('div', { class: 'text-sm text-emerald-300' }, t('team.inviteSent')),
                el('div', { class: 'mt-1 text-xs text-slate-400' }, t('team.inviteTokenNotice')),
                el('code', { class: 'mt-2 block rounded-lg bg-black/40 px-3 py-2 text-xs break-all' }, res.invitation.token),
              ]);
              store.toast('success', t('team.inviteSent'));
            } catch (err) {
              store.toast('error', err instanceof ApiError ? (err.code === 'already_in_team' ? t('team.alreadyInTeam') : err.message) : t('errors.network'));
            }
          } }, t('team.invite')),
        ),
        inviteResult,
        el('hr', { class: 'my-5 border-white/8' }),
        el('h2', { class: 'section-title' }, t('team.description')),
        el('div', { class: 'mt-3 flex flex-wrap gap-2 items-start' },
          (() => { const ta = el('textarea', { class: 'input h-20 py-2 max-w-lg flex-1', rows: 2, placeholder: t('team.descriptionPlaceholder') }); ta.value = team.description || ''; return ta; })(),
          el('button', { class: 'btn-secondary h-9', onclick: async (ev: Event) => {
            const ta = (ev.currentTarget as HTMLElement).previousElementSibling as HTMLTextAreaElement;
            try { await apiPatch(`/api/v1/teams/${encodeURIComponent(slug)}`, { description: ta.value }); store.toast('success', t('panel.updated')); }
            catch (err) { store.toast('error', err instanceof ApiError ? err.message : t('errors.network')); }
          } }, t('common.save')),
        ),
      ]);
    } else if (myRole && !isAdmin) {
      append(manageSection, [
        el('h2', { class: 'section-title' }, t('team.myTeam')),
        el('p', { class: 'mt-2 text-sm text-slate-400' }, t('team.roleHint')),
      ]);
    }
    if (myRole && myRole !== 'owner') {
      manageSection.appendChild(el('div', { class: 'mt-5' },
        el('button', { class: 'btn-danger h-9', onclick: async () => {
          if (!confirm(t('team.leaveConfirm'))) return;
          try { await apiPost(`/api/v1/teams/${encodeURIComponent(slug)}/leave`, {}); store.toast('success', t('nav.signOut')); await store.refreshMe(); window.history.pushState({}, '', '/leaderboard?tab=teams'); window.dispatchEvent(new PopStateEvent('popstate')); }
          catch (err) { store.toast('error', err instanceof ApiError ? err.message : t('errors.network')); }
        } }, t('team.leave')),
      ));
    }
  } else {
    append(manageSection, el('p', { class: 'text-sm text-slate-400' }, t('city.signInToParticipate')));
  }
  if (manageSection.childElementCount) host.appendChild(manageSection);

  const activitySection = el('section', { class: 'card card-pad mt-4' },
    el('h2', { class: 'section-title' }, t('team.recentActivity')),
    (team.recent || []).length === 0
      ? el('p', { class: 'mt-3 text-sm text-slate-500' }, t('city.noActivity'))
      : el('ul', { class: 'mt-3 divide-y divide-white/5' }, ...(team.recent || []).map((ev: any) =>
          el('li', { class: 'py-2.5 flex items-center justify-between text-sm' },
            el('span', {}, link(`/u/${ev.username}`, 'hover:text-cyan-300', '@' + ev.username), el('span', { class: 'text-slate-500' }, ' · '), link(`/city/${ev.city_slug}`, 'text-slate-400 hover:text-cyan-300', ev.city_name)),
            el('span', { class: 'text-xs text-slate-500 tabular-nums' }, dateFormat(ev.accepted_at)),
          ))),
  );

  const historySection = (team.history || []).length > 0 ? el('section', { class: 'card card-pad mt-4' },
    el('h2', { class: 'section-title' }, t('team.history')),
    el('ul', { class: 'mt-3 divide-y divide-white/5' }, ...(team.history || []).slice(0, 20).map((h: any) =>
      el('li', { class: 'py-2 flex items-center justify-between text-sm' },
        el('span', {}, '@' + h.username, el('span', { class: 'ms-2 text-xs text-slate-500' }, h.role)),
        el('span', { class: 'text-xs text-slate-500' }, `${dateFormat(h.joined_at)}${h.left_at ? ' → ' + dateFormat(h.left_at) : ' → …'}`),
      ))),
  ) : null;

  const challengesSection = (team.challenges || []).length > 0 ? el('section', { class: 'card card-pad mt-4' },
    el('h2', { class: 'section-title' }, t('team.challenges')),
    el('div', { class: 'mt-3 space-y-2' }, ...(team.challenges || []).map((ch: any) => link(`/challenges/${ch.slug}`, 'flex items-center justify-between rounded-xl border border-white/8 px-3 py-2.5 hover:border-cyan-400/40',
      el('span', { class: 'font-medium' }, ch.title),
      el('span', { class: ch.status === 'active' ? 'chip-live' : 'chip-upcoming' }, t(`challenges.status.${ch.status}`)),
    ))),
  ) : null;

  append(host, [header, membersSection, activitySection, historySection, challengesSection].filter(Boolean) as HTMLElement[]);
}

async function memberAction(slug: string, username: string, body: Record<string, unknown>, store: AppStore): Promise<void> {
  try {
    await apiPatch(`/api/v1/teams/${encodeURIComponent(slug)}/members`, { username, ...body });
    store.toast('success', t('panel.updated'));
    window.dispatchEvent(new PopStateEvent('popstate'));
  } catch (err) {
    store.toast('error', err instanceof ApiError ? err.message : t('errors.network'));
  }
}
