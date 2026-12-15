/**
 * Settings: profile fields, home city, language, privacy toggles, avatar upload
 * (R2/D1 through /api/v1/uploads), team creation, pending invitations, participation history.
 */
import { el, append, link, clear, flagImg, flagFor, errorState } from '../lib/dom.ts';
import { api, apiGet, apiPatch, apiPost, apiUpload, ApiError } from '../lib/api.ts';
import { t, dateTimeFormat, numberFormat } from '../i18n/index.ts';
import type { AppStore } from '../lib/store.ts';
import type { RouteMatch } from '../lib/router.ts';

export async function renderSettings(view: HTMLElement, store: AppStore, _route: RouteMatch): Promise<void> {
  clear(view);
  await store.refreshMe();
  const host = el('div', { class: 'mx-auto max-w-3xl px-4 py-6 space-y-4' });
  view.appendChild(host);
  append(host, el('h1', { class: 'text-2xl sm:text-3xl font-extrabold tracking-tight' }, t('settings.title')));

  if (!store.authenticated || !store.user) {
    append(host, el('section', { class: 'card card-pad text-center py-10' },
      el('p', { class: 'text-slate-300' }, t('settings.signInRequired')),
      link(`/auth?next=${encodeURIComponent('/settings')}`, 'btn-primary mt-4', t('nav.signIn')),
    ));
    return;
  }
  const user = store.user;

  /* ---------- Profile ---------- */
  const displayNameInput = el('input', { class: 'input', value: user.display_name || '', placeholder: user.username, maxlength: 60 });
  const bioInput = el('textarea', { class: 'input h-24 py-2', rows: 3, placeholder: t('settings.bio'), maxlength: 300 });
  bioInput.value = user.bio || '';

  // Home city picker with debounced search
  let homeCitySlug: string | null = user.home_city_slug;
  const homeCityLabel = el('span', { class: 'text-sm' }, user.home_city_name ? '' : t('settings.noCity'));
  const homeCityValue = el('div', { class: 'text-sm text-slate-200' }, user.home_city_name || t('settings.noCity'));
  const cityResults = el('div', { class: 'mt-1 card bg-[#0d1528] p-1 max-h-56 overflow-auto hidden' });
  const citySearch = el('input', { class: 'input', placeholder: t('settings.searchCity'), autocomplete: 'off' });
  let cityTimer: number | undefined;
  citySearch.addEventListener('input', () => {
    window.clearTimeout(cityTimer);
    const q = citySearch.value.trim();
    cityTimer = window.setTimeout(async () => {
      if (!q) { cityResults.classList.add('hidden'); return; }
      try {
        const data = await apiGet<any>(`/api/v1/cities?q=${encodeURIComponent(q)}&locale=${store.locale}`);
        clear(cityResults);
        cityResults.classList.remove('hidden');
        for (const c of data.cities || []) {
          cityResults.appendChild(el('button', { type: 'button', class: 'w-full text-start px-2 py-2 rounded-lg hover:bg-white/5 text-sm flex items-center gap-2', onclick: () => {
            homeCitySlug = c.slug;
            homeCityValue.textContent = c.display_name || c.name;
            cityResults.classList.add('hidden');
            citySearch.value = '';
          } }, el('span', {}, c.flag || '📍'), el('span', { class: 'flex-1 truncate' }, c.display_name || c.name), el('span', { class: 'text-xs text-slate-500' }, c.countryNameFa || c.countryName)));
        }
        if (!cityResults.childElementCount) cityResults.appendChild(el('div', { class: 'p-2 text-xs text-slate-500' }, t('leaderboard.noMatch')));
      } catch { /* ignore */ }
    }, 220);
  });

  const avatarPreview = el('div', {});
  const renderAvatar = (): void => {
    clear(avatarPreview);
    const cur = store.user?.avatar_url;
    if (cur) avatarPreview.appendChild(el('img', { src: cur + '?t=' + Date.now(), alt: '', class: 'w-16 h-16 rounded-full object-cover ring-1 ring-white/15' }));
    else avatarPreview.appendChild(el('div', { class: 'w-16 h-16 rounded-full bg-cyan-400/15 text-cyan-300 grid place-items-center text-2xl font-black' }, (user.display_name || user.username).slice(0, 1).toUpperCase()));
  };
  renderAvatar();
  const avatarFile = el('input', { type: 'file', accept: 'image/png,image/jpeg,image/webp', class: 'hidden' });
  const avatarBtn = el('button', { type: 'button', class: 'btn-secondary h-9 text-sm', onclick: () => avatarFile.click() }, t('settings.avatarUpload'));
  avatarFile.addEventListener('change', async () => {
    const f = avatarFile.files?.[0];
    if (!f) return;
    if (f.size > 512 * 1024) { store.toast('error', t('settings.avatarHint')); return; }
    try {
      const form = new FormData();
      form.append('file', f);
      form.append('kind', 'avatar');
      const res = await apiUpload<any>('/api/v1/uploads', form);
      await apiPatch('/api/v1/me', { avatarUploadId: res.upload.id });
      store.toast('success', t('settings.avatarUploaded'));
      await store.refreshMe();
      if (store.user) { user.avatar_url = store.user.avatar_url; renderAvatar(); }
    } catch (err) {
      store.toast('error', err instanceof ApiError ? (err.message || t('settings.uploadError')) : t('settings.uploadError'));
    } finally { avatarFile.value = ''; }
  });

  const profileCard = el('section', { class: 'card card-pad space-y-4' },
    el('h2', { class: 'section-title' }, t('settings.profile')),
    el('div', { class: 'flex items-center gap-4' }, avatarPreview, el('div', { class: 'space-y-2' }, avatarBtn, avatarFile, el('p', { class: 'text-xs text-slate-500' }, t('settings.avatarHint')))),
    el('div', {}, el('label', { class: 'label' }, t('settings.displayName')), displayNameInput),
    el('div', {}, el('label', { class: 'label' }, t('settings.bio')), bioInput),
    el('div', { class: 'relative' },
      el('label', { class: 'label' }, t('settings.homeCity')),
      el('div', { class: 'flex items-center justify-between gap-2 rounded-xl border border-white/10 bg-white/5 px-3 h-10' },
        homeCityValue,
        el('button', { type: 'button', class: 'text-xs text-slate-400 hover:text-rose-300', onclick: () => { homeCitySlug = null; homeCityValue.textContent = t('settings.noCity'); } }, t('common.delete')),
      ),
      el('div', { class: 'mt-2' }, citySearch, cityResults),
    ),
  );
  const saveProfile = el('button', { class: 'btn-primary', onclick: async () => {
    try {
      await apiPatch('/api/v1/me', {
        displayName: displayNameInput.value.trim(), bio: bioInput.value.trim(), homeCitySlug,
      });
      store.toast('success', t('settings.saved'));
      await store.refreshMe();
    } catch (err) { store.toast('error', err instanceof ApiError ? err.message : t('errors.network')); }
  } }, t('common.save'));

  /* ---------- Privacy & notifications ---------- */
  const toggle = (label: string, checked: boolean, onChange: (v: boolean) => Promise<void>): HTMLElement => {
    const id = 'tg-' + Math.random().toString(36).slice(2, 8);
    const cb = el('input', { type: 'checkbox', id, class: 'w-4 h-4 accent-cyan-500' });
    cb.checked = checked;
    cb.addEventListener('change', async () => {
      try { await onChange(cb.checked); store.toast('success', t('settings.saved')); }
      catch (err) { cb.checked = !cb.checked; store.toast('error', err instanceof ApiError ? err.message : t('errors.network')); }
    });
    return el('label', { class: 'flex items-center justify-between gap-3 py-2 cursor-pointer', for: id }, el('span', { class: 'text-sm text-slate-300' }, label), cb);
  };
  const privacyCard = el('section', { class: 'card card-pad' },
    el('h2', { class: 'section-title' }, t('settings.privacy')),
    toggle(t('settings.isPublic'), user.is_public, async (v) => { await apiPatch('/api/v1/me', { isPublic: v }); if (store.user) store.user.is_public = v; }),
    toggle(t('settings.showActivity'), user.show_activity, async (v) => { await apiPatch('/api/v1/me', { showActivity: v }); store.user!.show_activity = v; }),
    el('h2', { class: 'section-title mt-4' }, t('settings.notifications')),
    toggle(t('settings.notifyEmail'), user.notify_email, async (v) => { await apiPatch('/api/v1/me', { notifyEmail: v }); store.user!.notify_email = v; }),
  );

  /* ---------- Team & invitations ---------- */
  const teamCard = el('section', { class: 'card card-pad space-y-3' });
  const invitations = user.invitations || [];
  if (invitations.length) {
    teamCard.appendChild(el('h2', { class: 'section-title' }, t('team.invitationsTitle')));
    for (const inv of invitations) {
      teamCard.appendChild(el('div', { class: 'flex flex-wrap items-center justify-between gap-2 rounded-xl border border-white/10 px-3 py-2.5' },
        el('div', {}, el('div', { class: 'font-medium' }, inv.team_name), el('div', { class: 'text-xs text-slate-500' }, t(`team.${inv.role}`) + ' · ' + t('team.invitations') + ' #' + inv.id)),
        el('div', { class: 'flex gap-2' },
          el('button', { class: 'btn-primary h-8 px-3 text-xs', onclick: async () => {
            try { await apiPost(`/api/v1/invitations/${inv.id}/accept`, {}); store.toast('success', t('panel.updated')); await store.refreshMe(); window.dispatchEvent(new PopStateEvent('popstate')); }
            catch (err) { store.toast('error', err instanceof ApiError ? err.message : t('errors.network')); }
          } }, t('team.accept')),
          el('button', { class: 'btn-secondary h-8 px-3 text-xs', onclick: async () => {
            try { await apiPost(`/api/v1/invitations/${inv.id}/reject`, {}); store.toast('info', t('panel.updated')); await store.refreshMe(); window.dispatchEvent(new PopStateEvent('popstate')); }
            catch (err) { store.toast('error', err instanceof ApiError ? err.message : t('errors.network')); }
          } }, t('team.reject')),
        ),
      ));
    }
  }
  if (user.team) {
    append(teamCard, [
      el('h2', { class: 'section-title' }, t('team.myTeam')),
      el('div', { class: 'flex flex-wrap items-center justify-between gap-3' },
        el('div', {}, el('div', { class: 'font-semibold' }, link(`/team/${user.team.slug}`, 'hover:text-cyan-300', user.team.name)), el('div', { class: 'text-xs text-slate-500' }, t(`team.${user.team.role}`))),
        link(`/team/${user.team.slug}`, 'btn-secondary h-9 text-xs', t('team.title')),
      ),
    ]);
  } else {
    const teamName = el('input', { class: 'input', placeholder: t('team.namePlaceholder'), maxlength: 60 });
    const teamDesc = el('input', { class: 'input', placeholder: t('team.descriptionPlaceholder'), maxlength: 300 });
    append(teamCard, [
      el('h2', { class: 'section-title' }, t('team.createTitle')),
      el('p', { class: 'text-sm text-slate-400' }, t('team.noTeam')),
      el('div', { class: 'grid gap-2 sm:grid-cols-2' }, teamName, teamDesc),
      el('button', { class: 'btn-primary', onclick: async () => {
        const name = teamName.value.trim();
        if (name.length < 2) { store.toast('error', t('errors.validation')); return; }
        try {
          const res = await apiPost<any>('/api/v1/teams', { name, description: teamDesc.value.trim() });
          store.toast('success', t('panel.updated'));
          window.location.assign(`/team/${res.team.slug}`);
        } catch (err) {
          store.toast('error', err instanceof ApiError ? (err.code === 'already_in_team' ? t('team.alreadyInTeam') : err.code === 'team_limit' ? t('team.maxTeams') : err.message) : t('errors.network'));
        }
      } }, t('team.create')),
    ]);
  }

  /* ---------- Participation history ---------- */
  const historyCard = el('section', { class: 'card card-pad' },
    el('h2', { class: 'section-title' }, t('profile.history')),
    el('p', { class: 'mt-1 text-xs text-slate-500' }, t('city.cooldownHint')),
  );
  try {
    const hist = await apiGet<any>('/api/v1/participations/me?limit=25');
    const events = hist.events || [];
    if (!events.length) historyCard.appendChild(el('p', { class: 'mt-3 text-sm text-slate-500' }, t('profile.noHistory')));
    else historyCard.appendChild(el('ul', { class: 'mt-3 divide-y divide-white/5' }, ...events.map((ev: any) =>
      el('li', { class: 'py-2.5 flex items-center justify-between text-sm' },
        el('span', { class: 'flex items-center gap-2 min-w-0' }, flagFor(ev.country_flag || '', 'w-6 h-4 rounded-[2px] inline-block align-middle'), link(`/city/${ev.city_slug}`, 'truncate hover:text-cyan-300', store.locale === 'fa' ? (ev.city_name_fa || ev.city_name) : ev.city_name), ev.team_name ? el('span', { class: 'text-xs text-slate-500' }, '· ' + ev.team_name) : null),
        el('span', { class: 'text-xs text-slate-500 tabular-nums' }, dateTimeFormat(ev.accepted_at)),
      ))));
    if (hist.total > events.length) historyCard.appendChild(el('p', { class: 'mt-2 text-xs text-slate-500' }, `${t('leaderboard.showing')} ${events.length} ${t('common.of')} ${numberFormat(hist.total)}`));
  } catch { /* ignore */ }

  /* ---------- Session ---------- */
  const sessionCard = el('section', { class: 'card card-pad flex flex-wrap items-center justify-between gap-3' },
    el('div', {}, el('div', { class: 'font-medium' }, user.email), el('div', { class: 'text-xs text-slate-500' }, t('settings.sessionNote'))),
    el('button', { class: 'btn-danger h-9', onclick: async () => { await store.signOut(); window.location.assign('/'); } }, t('settings.signOut')),
  );

  append(host, [profileCard, el('div', { class: 'flex justify-end' }, saveProfile), privacyCard, teamCard, historyCard, sessionCard]);
}
