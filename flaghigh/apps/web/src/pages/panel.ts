/**
 * Protected admin panel (/panel). Requires an admin session issued via
 * /api/v1/admin/login + /admin/verify (separate HttpOnly `fh_admin` cookie).
 * Tabs: overview, users, cities, challenges, teams, reports, uploads, audit,
 * flags, analytics. Every data-changing action is audited server-side.
 */
import { el, append, link, clear, errorState, emptyState } from '../lib/dom.ts';
import { api, apiGet, apiPost, apiPatch, ApiError } from '../lib/api.ts';
import { t, numberFormat, dateTimeFormat } from '../i18n/index.ts';
import type { AppStore } from '../lib/store.ts';
import type { RouteMatch } from '../lib/router.ts';

type Tab = 'overview' | 'users' | 'cities' | 'challenges' | 'teams' | 'reports' | 'uploads' | 'audit' | 'flags' | 'analytics';
const TABS: Tab[] = ['overview', 'users', 'cities', 'challenges', 'teams', 'reports', 'uploads', 'audit', 'flags', 'analytics'];

export async function renderPanel(view: HTMLElement, store: AppStore, _route: RouteMatch): Promise<void> {
  clear(view);
  const host = el('div', { class: 'mx-auto max-w-7xl px-4 py-6' });
  view.appendChild(host);
  append(host, el('div', { class: 'skeleton h-40' }));

  let status: any;
  try {
    status = await apiGet<any>('/api/v1/admin/status');
  } catch {
    clear(host);
    host.appendChild(errorState(t('errors.network'), () => renderPanel(view, store, _route), t('common.retry')));
    return;
  }
  if (!document.body.contains(view)) return;
  clear(host);

  if (!status.authenticated) {
    host.appendChild(await renderAdminLogin(status));
    return;
  }

  let activeTab: Tab = 'overview';
  const tabsEl = el('div', { class: 'flex flex-wrap gap-1.5' });
  const content = el('div', { class: 'mt-4' });
  const actorBadge = el('span', { class: 'text-xs text-slate-400' }, `${status.actor?.username || ''} · ${status.actor?.role || ''} · ${status.appEnv || ''}`);

  const renderTabs = (): void => {
    clear(tabsEl);
    for (const tb of TABS) {
      tabsEl.appendChild(el('button', { class: 'tab' + (activeTab === tb ? ' tab-active' : ''), onclick: () => { activeTab = tb; renderTabs(); void loadTab(tb); } }, t(`panel.${tb}`)));
    }
  };

  async function renderAdminLogin(st: any): Promise<HTMLElement> {
    const card = el('section', { class: 'card card-pad max-w-md mx-auto' });
    if (!st.bootstrapped) {
      const secret = el('input', { class: 'input', type: 'password', placeholder: t('panel.bootstrapSecret'), autocomplete: 'off' });
      const email = el('input', { class: 'input', type: 'email', placeholder: t('panel.bootstrapEmail'), autocomplete: 'email' });
      const msg = el('div', { class: 'mt-3 text-sm hidden' });
      append(card, [
        el('div', { class: 'text-center mb-4' }, el('div', { class: 'text-3xl' }, '🛡️'), el('h1', { class: 'mt-2 text-xl font-bold' }, t('panel.bootstrapTitle')), el('p', { class: 'mt-1 text-xs text-slate-400' }, t('panel.notBootstrapped'))),
        el('div', { class: 'space-y-3' }, el('div', {}, el('label', { class: 'label' }, t('panel.bootstrapSecret')), secret), el('div', {}, el('label', { class: 'label' }, t('panel.bootstrapEmail')), email)),
        el('button', { class: 'btn-primary w-full mt-4', onclick: async () => {
          try {
            await apiPost('/api/v1/admin/bootstrap', { secret: secret.value, email: email.value.trim().toLowerCase() });
            window.dispatchEvent(new PopStateEvent('popstate'));
          } catch (err) { msg.className = 'mt-3 text-sm text-rose-300'; msg.textContent = err instanceof ApiError ? err.message : t('errors.network'); }
        } }, t('panel.bootstrapAction')),
        msg,
      ]);
      return card;
    }
    let stage: 'email' | 'code' = 'email';
    const email = el('input', { class: 'input', type: 'email', placeholder: t('panel.email'), autocomplete: 'email' });
    const code = el('input', { class: 'input text-center tracking-[0.4em] text-lg', placeholder: t('panel.code'), inputmode: 'numeric', maxlength: 6 });
    const msg = el('div', { class: 'mt-3 text-sm hidden' });
    const devBox = el('div', { class: 'mt-3 rounded-xl border border-amber-500/30 bg-amber-500/10 p-3 text-sm hidden' }, el('div', { class: 'text-xs text-amber-200' }, t('auth.devCodeTitle')), el('div', { class: 'text-2xl font-black tracking-[0.35em]', 'data-admin-dev': '1' }, ''));
    const emailRow = el('div', {}, el('label', { class: 'label' }, t('panel.email')), email);
    const codeRow = el('div', { class: 'hidden' }, el('label', { class: 'label' }, t('panel.code')), code);
    const actionBtn = el('button', { class: 'btn-primary w-full mt-4' }, t('panel.sendCode'));
    let pendingEmail = '';
    append(card, [
      el('div', { class: 'text-center mb-4' }, el('div', { class: 'text-3xl' }, '🛡️'), el('h1', { class: 'mt-2 text-xl font-bold' }, t('panel.signIn')), el('p', { class: 'mt-1 text-xs text-slate-400' }, t('panel.loginHint'))),
      el('div', { class: 'space-y-3' }, emailRow, codeRow, devBox),
      actionBtn, msg,
      el('a', { href: '/', class: 'block text-center mt-4 text-xs text-slate-400 hover:text-cyan-300' }, '← ' + t('nav.home')),
    ]);
    actionBtn.addEventListener('click', async () => {
      msg.className = 'mt-3 text-sm hidden';
      try {
        if (stage === 'email') {
          const res = await apiPost<any>('/api/v1/admin/login', { email: email.value.trim().toLowerCase() });
          pendingEmail = email.value.trim().toLowerCase();
          stage = 'code';
          emailRow.classList.add('hidden');
          codeRow.classList.remove('hidden');
          actionBtn.textContent = t('panel.verify');
          if (res.devCode) { devBox.classList.remove('hidden'); (devBox.querySelector('[data-admin-dev]') as HTMLElement).textContent = res.devCode; }
          code.focus();
        } else {
          const res = await apiPost<any>('/api/v1/admin/verify', { email: pendingEmail, code: code.value.trim() });
          store.toast('success', t('panel.verify'));
          if (res.csrf) store.csrf = res.csrf;
          window.dispatchEvent(new PopStateEvent('popstate'));
        }
      } catch (err) {
        msg.className = 'mt-3 text-sm text-rose-300';
        msg.textContent = err instanceof ApiError ? (err.code === 'invalid_code' || err.code === 'validation_error' ? t('auth.errorCode') : err.message) : t('errors.network');
      }
    });
    return card;
  }

  /* ---------------- Tab loaders ---------------- */
  const wrap = async (fn: () => Promise<HTMLElement | void>): Promise<void> => {
    clear(content);
    append(content, el('div', { class: 'skeleton h-40' }));
    try {
      const node = await fn();
      if (!document.body.contains(view)) return;
      clear(content);
      if (node) content.appendChild(node);
    } catch (err) {
      if (!document.body.contains(view)) return;
      clear(content);
      if (err instanceof ApiError && err.status === 401) {
        clear(host);
        host.appendChild(await renderAdminLogin({ bootstrapped: true }));
        return;
      }
      content.appendChild(errorState(err instanceof ApiError ? err.message : t('errors.network'), () => void loadTab(activeTab), t('common.retry')));
    }
  };

  const doAction = async (fn: () => Promise<unknown>, okMsg = t('panel.updated')): Promise<void> => {
    try { await fn(); store.toast('success', okMsg); void loadTab(activeTab); }
    catch (err) { store.toast('error', err instanceof ApiError ? err.message : t('errors.network')); }
  };

  const loadTab = async (tb: Tab): Promise<void> => {
    if (tb === 'overview') return wrap(async () => {
      const d = await apiGet<any>('/api/v1/admin/overview');
      const counts = d.counts || {};
      const items: [string, string | number][] = [
        [t('common.users'), counts.users], [t('panel.users') + ' (active)', counts.activeUsers], [t('panel.users') + ' (suspended)', counts.suspendedUsers],
        [t('panel.users') + ' (verified)', counts.verifiedUsers], [t('common.cities'), counts.cities], [t('common.cities') + ' (disabled)', counts.disabledCities],
        [t('common.countries'), counts.countries], [t('common.teams'), counts.teams], [t('panel.challenges'), counts.challenges],
        [t('panel.challenges') + ' (active)', counts.activeChallenges], [t('panel.reports'), counts.openReports], [t('panel.uploads'), counts.uploads],
        [t('panel.analytics') + ' (' + t('common.points') + ')', counts.acceptedEvents], [t('panel.analytics') + ' 24h', counts.accepted24h], [t('panel.analytics') + ' 7d', counts.accepted7d],
        [t('panel.analytics') + ' (anon)', counts.anonymousEvents],
      ];
      const flagPairs = Object.entries(d.flags || {}) as [string, string][];
      return el('div', { class: 'space-y-4' },
        el('section', { class: 'card card-pad' },
          el('h2', { class: 'section-title' }, t('panel.countsTitle')),
          el('div', { class: 'mt-3 grid grid-cols-2 sm:grid-cols-4 gap-3' }, ...items.map(([label, value]) =>
            el('div', { class: 'rounded-xl border border-white/8 bg-white/[0.03] p-3' },
              el('div', { class: 'text-xl font-extrabold tabular-nums' }, numberFormat(Number(value ?? 0))),
              el('div', { class: 'mt-0.5 text-[11px] text-slate-400' }, label),
            ))),
          el('div', { class: 'mt-4 flex flex-wrap gap-x-5 gap-y-1 text-xs text-slate-400' },
            el('span', {}, 'env: ' + (d.appEnv || '—')),
            el('span', {}, 'email: ' + (d.emailMode || '—')),
            el('span', {}, 'turnstile: ' + (d.turnstileConfigured ? t('common.yes') : t('common.no'))),
            el('span', {}, 'anonymous: ' + (d.anonymousEnabled ? t('common.yes') : t('common.no'))),
            el('span', {}, 'last reconcile: ' + (d.lastReconcile ? freshTs(d.lastReconcile) : '—')),
          ),
        ),
        el('section', { class: 'card card-pad' },
          el('h2', { class: 'section-title' }, t('panel.reconcile')),
          el('p', { class: 'mt-1 text-xs text-slate-400' }, t('panel.reconcileDone')),
          el('button', { class: 'btn-secondary mt-3 h-9', onclick: () => void doAction(() => apiPost('/api/v1/admin/reconcile', {}), t('panel.reconcileDone')) }, '🔄 ' + t('panel.runReconcile')),
        ),
        el('section', { class: 'card card-pad' },
          el('h2', { class: 'section-title' }, t('panel.flags')),
          el('div', { class: 'mt-3 space-y-2' }, ...flagPairs.map(([k, v]) => el('div', { class: 'flex items-center justify-between text-sm' },
            el('code', { class: 'text-xs' }, k), el('span', { class: v === 'true' ? 'chip-live' : 'chip-done' }, v))))),
        el('section', { class: 'card card-pad' },
          el('h2', { class: 'section-title' }, t('panel.analytics')),
          el('div', { class: 'mt-3 grid gap-4 lg:grid-cols-2' },
            el('div', {}, el('h3', { class: 'text-sm font-semibold mb-2' }, t('common.points')),
              (d.dailyAccepted || []).length ? el('table', { class: 'data-table' }, el('tbody', {}, ...(d.dailyAccepted || []).slice(0, 10).map((r: any) => el('tr', {}, el('td', {}, String(r.day)), el('td', { class: 'text-end tabular-nums' }, numberFormat(Number(r.count))))))) : el('p', { class: 'text-xs text-slate-500' }, t('panel.noData'))),
            el('div', {}, el('h3', { class: 'text-sm font-semibold mb-2' }, t('errors.unknown')),
              (d.rejections || []).length ? el('table', { class: 'data-table' }, el('tbody', {}, ...(d.rejections || []).map((r: any) => el('tr', {}, el('td', {}, String(r.reason)), el('td', { class: 'text-end tabular-nums' }, numberFormat(Number(r.total))))))) : el('p', { class: 'text-xs text-slate-500' }, t('panel.noData'))),
          ),
        ),
      );
    });

    if (tb === 'users') return wrap(async () => {
      const q = el('input', { class: 'input h-9 max-w-xs', placeholder: t('panel.searchUsers') });
      const box = el('div', { class: 'mt-3' });
      const load = async (): Promise<void> => {
        clear(box); append(box, el('div', { class: 'skeleton h-32' }));
        try {
          const d = await apiGet<any>(`/api/v1/admin/users?q=${encodeURIComponent(q.value.trim())}`);
          clear(box);
          const users = d.users || [];
          if (!users.length) { box.appendChild(emptyState(t('panel.noData'))); return; }
          box.appendChild(el('div', { class: 'overflow-auto card' }, el('table', { class: 'data-table' },
            el('thead', {}, el('tr', {}, el('th', {}, '#'), el('th', {}, t('auth.username')), el('th', {}, t('auth.email')), el('th', {}, t('team.role')), el('th', {}, t('common.score')), el('th', {}, 'status'), el('th', {}))),
            el('tbody', {}, ...users.map((u: any) => el('tr', {},
              el('td', { class: 'text-xs text-slate-500 tabular-nums' }, String(u.id)),
              el('td', {}, link(`/u/${u.username}`, 'hover:text-cyan-300 font-medium', u.username)),
              el('td', { class: 'text-xs text-slate-400' }, String(u.email || '')),
              el('td', { class: 'text-xs' }, String(u.role || 'user') + (u.is_admin ? ' ★' : '')),
              el('td', { class: 'text-end tabular-nums text-cyan-300' }, numberFormat(Number(u.score || 0))),
              el('td', {}, el('span', { class: u.status === 'active' ? 'chip-live' : 'chip-cancel' }, String(u.status))),
              el('td', { class: 'text-end whitespace-nowrap' }, ...userActions(u)),
            ))),
          )));
        } catch (err) { clear(box); box.appendChild(errorState(err instanceof ApiError ? err.message : t('errors.network'), () => void load(), t('common.retry'))); }
      };
      const userActions = (u: any): HTMLElement[] => {
        const acts: HTMLElement[] = [];
        if (u.id === status.actor?.userId) return [el('span', { class: 'text-xs text-slate-500' }, t('common.you') || 'you')];
        if (u.status === 'active') {
          acts.push(el('button', { class: 'btn-danger h-7 px-2 text-xs', onclick: () => {
            const reason = prompt(t('panel.reason'));
            if (!reason || reason.trim().length < 3) return;
            void doAction(() => apiPatch(`/api/v1/admin/users/${u.id}`, { action: 'suspend', reason: reason.trim() }));
          } }, t('panel.suspend')));
        } else {
          acts.push(el('button', { class: 'btn-secondary h-7 px-2 text-xs', onclick: () => {
            const reason = prompt(t('panel.reason'), 'restored');
            if (!reason || reason.trim().length < 3) return;
            void doAction(() => apiPatch(`/api/v1/admin/users/${u.id}`, { action: 'restore', reason: reason.trim() }));
          } }, t('panel.restore')));
        }
        const newRole = u.role === 'admin' ? 'user' : 'admin';
        acts.push(el('button', { class: 'btn-ghost h-7 px-2 text-xs', onclick: () => {
          const reason = prompt(t('panel.reason'), 'role change');
          if (!reason || reason.trim().length < 3) return;
          void doAction(() => apiPatch(`/api/v1/admin/users/${u.id}`, { action: 'set_role', role: newRole, reason: reason.trim() }));
        } }, newRole === 'admin' ? '→ admin' : '→ user'));
        return acts;
      };
      q.addEventListener('input', debounce(() => void load(), 250));
      void load();
      return el('section', { class: 'card card-pad' }, el('div', { class: 'flex items-center justify-between gap-2 flex-wrap' }, el('h2', { class: 'section-title' }, t('panel.usersTitle')), q), box);
    });

    if (tb === 'cities') return wrap(async () => {
      const q = el('input', { class: 'input h-9 max-w-xs', placeholder: t('panel.searchCities') });
      const box = el('div', { class: 'mt-3' });
      const load = async (): Promise<void> => {
        clear(box); append(box, el('div', { class: 'skeleton h-32' }));
        try {
          const d = await apiGet<any>(`/api/v1/admin/cities?q=${encodeURIComponent(q.value.trim())}`);
          clear(box);
          const cities = d.cities || [];
          if (!cities.length) { box.appendChild(emptyState(t('panel.noData'))); return; }
          box.appendChild(el('div', { class: 'overflow-auto card' }, el('table', { class: 'data-table' },
            el('thead', {}, el('tr', {}, el('th', {}, t('common.city')), el('th', {}, t('common.country')), el('th', {}, t('common.population')), el('th', {}, t('common.score')), el('th', {}, 'status'), el('th', {}))),
            el('tbody', {}, ...cities.map((c: any) => el('tr', {},
              el('td', {}, link(`/city/${c.slug}`, 'font-medium hover:text-cyan-300', c.name), c.name_fa ? el('span', { class: 'ms-2 text-xs text-slate-500' }, c.name_fa) : null, c.merged_into_id ? el('span', { class: 'ms-2 chip-cancel' }, 'merged') : null),
              el('td', { class: 'text-xs text-slate-400' }, c.country_name || c.country_slug),
              el('td', { class: 'text-xs tabular-nums text-slate-400' }, numberFormat(Number(c.population || 0))),
              el('td', { class: 'text-end tabular-nums text-cyan-300' }, numberFormat(Number(c.score || 0))),
              el('td', {}, el('span', { class: c.enabled ? 'chip-live' : 'chip-cancel' }, c.enabled ? 'on' : 'off')),
              el('td', { class: 'text-end whitespace-nowrap' },
                c.enabled
                  ? el('button', { class: 'btn-danger h-7 px-2 text-xs', onclick: () => cityAct(c.slug, { action: 'disable', reason: askReason() }, load) }, t('panel.disableCity'))
                  : el('button', { class: 'btn-secondary h-7 px-2 text-xs', onclick: () => cityAct(c.slug, { action: 'enable', reason: askReason() }, load) }, t('panel.enableCity')),
                el('button', { class: 'btn-ghost h-7 px-2 text-xs', onclick: () => {
                  const nameFa = prompt(t('panel.renameFa'), c.name_fa || '');
                  if (!nameFa) return;
                  void cityAct(c.slug, { action: 'rename_fa', nameFa, reason: askReason() }, load);
                } }, 'fa'),
                el('button', { class: 'btn-ghost h-7 px-2 text-xs', onclick: () => {
                  const target = prompt(t('panel.targetCity'), '');
                  if (!target) return;
                  void cityAct(c.slug, { action: 'reassign_country', countrySlug: target, reason: askReason() }, load);
                } }, '↔'),
              ),
            ))),
          )));
        } catch (err) { clear(box); box.appendChild(errorState(err instanceof ApiError ? err.message : t('errors.network'), () => void load(), t('common.retry'))); }
      };
      const askReason = (): string => prompt(t('panel.reason'), 'admin action') || 'admin action';
      const cityAct = async (slug: string, body: Record<string, unknown>, reload: () => Promise<void>): Promise<void> => {
        if (!body.reason || String(body.reason).trim().length < 3) { store.toast('error', t('errors.validation')); return; }
        try { await apiPatch(`/api/v1/admin/cities/${encodeURIComponent(slug)}`, body); store.toast('success', t('panel.updated')); await reload(); }
        catch (err) { store.toast('error', err instanceof ApiError ? err.message : t('errors.network')); }
      };
      const source = el('input', { class: 'input h-9', placeholder: t('panel.sourceCity') });
      const target = el('input', { class: 'input h-9', placeholder: t('panel.targetCity') });
      q.addEventListener('input', debounce(() => void load(), 250));
      void load();
      return el('div', { class: 'space-y-4' },
        el('section', { class: 'card card-pad' }, el('div', { class: 'flex items-center justify-between gap-2 flex-wrap' }, el('h2', { class: 'section-title' }, t('panel.citiesTitle')), q), box),
        el('section', { class: 'card card-pad' },
          el('h2', { class: 'section-title' }, t('panel.mergeTitle')),
          el('div', { class: 'mt-3 grid gap-2 sm:grid-cols-3' }, source, target,
            el('button', { class: 'btn-danger', onclick: () => {
              const reason = askReason();
              if (!confirm(t('panel.mergeConfirm'))) return;
              void (async () => {
                try { await apiPost('/api/v1/admin/cities/merge', { sourceSlug: source.value.trim(), targetSlug: target.value.trim(), reason }); store.toast('success', t('panel.updated')); source.value = ''; target.value = ''; await load(); }
                catch (err) { store.toast('error', err instanceof ApiError ? err.message : t('errors.network')); }
              })();
            } }, t('panel.merge'))),
        ),
      );
    });

    if (tb === 'challenges') return wrap(async () => {
      const d = await apiGet<any>('/api/v1/admin/challenges');
      const challenges = d.challenges || [];
      const toLocal = (ms: number): string => { const dt = new Date(ms - new Date(ms).getTimezoneOffset() * 60000); return dt.toISOString().slice(0, 16); };
      const title = el('input', { class: 'input', placeholder: t('panel.challengeTitle'), maxlength: 120 });
      const kind = el('select', { class: 'input' }, ...['city', 'country', 'team', 'user'].map((k) => el('option', { value: k }, t(`challenges.kind.${k}`))));
      const desc = el('input', { class: 'input', placeholder: t('team.description'), maxlength: 600 });
      const starts = el('input', { class: 'input', type: 'datetime-local', value: toLocal(Date.now()) });
      const ends = el('input', { class: 'input', type: 'datetime-local', value: toLocal(Date.now() + 7 * 86400000) });
      const create = el('button', { class: 'btn-primary', onclick: async () => {
        const s = new Date(starts.value).getTime();
        const e = new Date(ends.value).getTime();
        if (!title.value.trim() || !Number.isFinite(s) || !Number.isFinite(e) || e <= s) { store.toast('error', t('errors.validation')); return; }
        try {
          await apiPost('/api/v1/admin/challenges', { title: title.value.trim(), kind: kind.value, description: desc.value.trim(), startsAt: s, endsAt: e });
          store.toast('success', t('panel.updated'));
          void loadTab('challenges');
        } catch (err) { store.toast('error', err instanceof ApiError ? err.message : t('errors.network')); }
      } }, t('panel.createChallenge'));
      return el('div', { class: 'space-y-4' },
        el('section', { class: 'card card-pad' },
          el('h2', { class: 'section-title' }, t('panel.createChallenge')),
          el('div', { class: 'mt-3 grid gap-2 sm:grid-cols-2' },
            el('div', {}, el('label', { class: 'label' }, t('panel.challengeTitle')), title),
            el('div', {}, el('label', { class: 'label' }, t('panel.kind')), kind),
            el('div', { class: 'sm:col-span-2' }, el('label', { class: 'label' }, t('team.description')), desc),
            el('div', {}, el('label', { class: 'label' }, t('panel.startsAt')), starts),
            el('div', {}, el('label', { class: 'label' }, t('panel.endsAt')), ends),
          ),
          el('div', { class: 'mt-3 flex flex-wrap gap-2' }, create,
            el('button', { class: 'btn-secondary', onclick: () => void doAction(() => apiPost('/api/v1/admin/challenges/sweep', {})) }, '⟳ sweep'),
          ),
        ),
        el('section', { class: 'card card-pad' },
          el('h2', { class: 'section-title' }, t('panel.challengesTitle')),
          challenges.length === 0 ? el('p', { class: 'mt-3 text-sm text-slate-500' }, t('panel.noData'))
            : el('div', { class: 'mt-3 overflow-auto' }, el('table', { class: 'data-table' },
                el('thead', {}, el('tr', {}, el('th', {}, t('panel.challengeTitle')), el('th', {}, t('panel.kind')), el('th', {}, t('panel.startsAt')), el('th', {}, t('panel.endsAt')), el('th', {}, 'status'), el('th', {}))),
                el('tbody', {}, ...challenges.map((c: any) => el('tr', {},
                  el('td', {}, link(`/challenges/${c.slug}`, 'font-medium hover:text-cyan-300', c.title)),
                  el('td', { class: 'text-xs text-slate-400' }, t(`challenges.kind.${c.kind}`)),
                  el('td', { class: 'text-xs text-slate-400 tabular-nums' }, dateTimeFormat(c.starts_at)),
                  el('td', { class: 'text-xs text-slate-400 tabular-nums' }, dateTimeFormat(c.ends_at)),
                  el('td', {}, el('span', { class: c.status === 'active' ? 'chip-live' : c.status === 'upcoming' ? 'chip-upcoming' : c.status === 'cancelled' ? 'chip-cancel' : 'chip-done' }, c.status)),
                  el('td', { class: 'text-end whitespace-nowrap' },
                    c.status === 'active' || c.status === 'upcoming' ? el('button', { class: 'btn-secondary h-7 px-2 text-xs', onclick: () => { if (confirm(t('panel.finalizeConfirm'))) void doAction(() => apiPatch(`/api/v1/admin/challenges/${c.id}`, { action: 'finalize' }), t('panel.updated')); } }, t('panel.finalize')) : null,
                    c.status === 'active' || c.status === 'upcoming' ? el('button', { class: 'btn-danger h-7 px-2 text-xs ms-1', onclick: () => { const reason = prompt(t('panel.reason'), 'cancelled'); if (!reason) return; void doAction(() => apiPatch(`/api/v1/admin/challenges/${c.id}`, { action: 'cancel', reason })); } }, t('panel.cancelChallenge')) : null,
                  ),
                ))),
              )),
        ),
      );
    });

    if (tb === 'teams') return wrap(async () => {
      const d = await apiGet<any>('/api/v1/admin/teams');
      const teams = d.teams || [];
      return el('section', { class: 'card card-pad' },
        el('h2', { class: 'section-title' }, t('panel.teamsTitle')),
        teams.length === 0 ? el('p', { class: 'mt-3 text-sm text-slate-500' }, t('panel.noData'))
          : el('div', { class: 'mt-3 overflow-auto' }, el('table', { class: 'data-table' },
              el('thead', {}, el('tr', {}, el('th', {}, t('team.name')), el('th', {}, t('team.members')), el('th', {}, t('common.score')), el('th', {}, 'status'), el('th', {}, t('profile.joined')))),
              el('tbody', {}, ...teams.map((tm: any) => el('tr', {},
                el('td', {}, link(`/team/${tm.slug}`, 'font-medium hover:text-cyan-300', tm.name)),
                el('td', { class: 'text-xs tabular-nums text-slate-400' }, numberFormat(Number(tm.members || 0))),
                el('td', { class: 'text-end tabular-nums text-cyan-300' }, numberFormat(Number(tm.score || 0))),
                el('td', {}, el('span', { class: tm.status === 'active' ? 'chip-live' : 'chip-cancel' }, String(tm.status))),
                el('td', { class: 'text-xs text-slate-400 tabular-nums' }, dateTimeFormat(tm.created_at)),
              ))),
            )),
      );
    });

    if (tb === 'reports') return wrap(async () => {
      const d = await apiGet<any>('/api/v1/admin/reports');
      const reports = d.reports || [];
      if (!reports.length) return el('section', { class: 'card card-pad' }, el('h2', { class: 'section-title' }, t('panel.reportsTitle')), el('p', { class: 'mt-3 text-sm text-slate-500' }, t('panel.reportsEmpty')));
      return el('section', { class: 'card card-pad' },
        el('h2', { class: 'section-title' }, t('panel.reportsTitle')),
        el('div', { class: 'mt-3 overflow-auto' }, el('table', { class: 'data-table' },
          el('thead', {}, el('tr', {}, el('th', {}, '#'), el('th', {}, t('common.user')), el('th', {}, 'target'), el('th', {}, 'reason'), el('th', {}, 'status'), el('th', {}))),
          el('tbody', {}, ...reports.map((r: any) => el('tr', {},
            el('td', { class: 'text-xs text-slate-500' }, String(r.id)),
            el('td', { class: 'text-xs' }, r.reporter_username ? link(`/u/${r.reporter_username}`, 'hover:text-cyan-300', '@' + r.reporter_username) : '—'),
            el('td', { class: 'text-xs text-slate-400' }, `${r.target_kind} #${r.target_id}`),
            el('td', { class: 'text-xs' }, String(r.reason)),
            el('td', {}, el('span', { class: r.status === 'open' ? 'chip-upcoming' : r.status === 'resolved' ? 'chip-live' : 'chip-done' }, String(r.status))),
            el('td', { class: 'text-end whitespace-nowrap' },
              r.status === 'open' || r.status === 'reviewing' ? [
                el('button', { class: 'btn-secondary h-7 px-2 text-xs', onclick: () => void doAction(() => apiPatch(`/api/v1/admin/reports/${r.id}`, { status: 'resolved', resolution: 'resolved' })) }, t('panel.resolve')),
                el('button', { class: 'btn-ghost h-7 px-2 text-xs ms-1', onclick: () => void doAction(() => apiPatch(`/api/v1/admin/reports/${r.id}`, { status: 'dismissed', resolution: 'dismissed' })) }, t('panel.dismiss')),
              ] : null,
            ),
          ))),
        )),
      );
    });

    if (tb === 'uploads') return wrap(async () => {
      const d = await apiGet<any>('/api/v1/admin/uploads');
      const uploads = d.uploads || [];
      if (!uploads.length) return el('section', { class: 'card card-pad' }, el('h2', { class: 'section-title' }, t('panel.uploadsTitle')), el('p', { class: 'mt-3 text-sm text-slate-500' }, t('panel.noData')));
      return el('section', { class: 'card card-pad' },
        el('h2', { class: 'section-title' }, t('panel.uploadsTitle')),
        el('div', { class: 'mt-3 grid gap-3 sm:grid-cols-2 lg:grid-cols-3' }, ...uploads.map((u: any) => el('div', { class: 'rounded-xl border border-white/8 p-3' },
          el('div', { class: 'flex items-center gap-3' },
            u.status === 'approved' ? el('img', { src: `/media/${u.object_key}`, alt: '', class: 'w-14 h-14 rounded-lg object-cover bg-white/5' }) : el('div', { class: 'w-14 h-14 rounded-lg bg-white/5 grid place-items-center text-slate-500' }, '✕'),
            el('div', { class: 'min-w-0 text-xs' },
              el('div', { class: 'font-medium' }, link(`/u/${u.owner_username}`, 'hover:text-cyan-300', '@' + u.owner_username)),
              el('div', { class: 'text-slate-500' }, `${u.kind} · ${u.width}×${u.height} · ${numberFormat(Number(u.bytes || 0))} B`),
              el('div', {}, el('span', { class: u.status === 'approved' ? 'chip-live' : 'chip-cancel' }, String(u.status))),
            ),
          ),
          u.status === 'approved' ? el('button', { class: 'btn-danger h-7 px-2 text-xs mt-2', onclick: () => { const reason = prompt(t('panel.reason'), 'moderation'); if (!reason || reason.trim().length < 3) return; void doAction(() => apiPatch(`/api/v1/admin/uploads/${u.id}`, { action: 'remove', reason: reason.trim() })); } }, t('panel.removeUpload')) : null,
        ))),
      );
    });

    if (tb === 'audit') return wrap(async () => {
      const d = await apiGet<any>('/api/v1/admin/audit');
      const entries = d.entries || [];
      if (!entries.length) return el('section', { class: 'card card-pad' }, el('h2', { class: 'section-title' }, t('panel.auditTitle')), el('p', { class: 'mt-3 text-sm text-slate-500' }, t('panel.auditEmpty')));
      return el('section', { class: 'card card-pad' },
        el('h2', { class: 'section-title' }, t('panel.auditTitle')),
        el('div', { class: 'mt-3 overflow-auto' }, el('table', { class: 'data-table' },
          el('thead', {}, el('tr', {}, el('th', {}, '#'), el('th', {}, t('common.user')), el('th', {}, 'action'), el('th', {}, 'target'), el('th', {}, t('panel.reason')), el('th', {}, t('common.updatedAt')))),
          el('tbody', {}, ...entries.map((e: any) => el('tr', {},
            el('td', { class: 'text-xs text-slate-500 tabular-nums' }, String(e.id)),
            el('td', { class: 'text-xs' }, e.actor_username ? link(`/u/${e.actor_username}`, 'hover:text-cyan-300', '@' + e.actor_username) : (e.actor_id != null ? '#' + e.actor_id : 'system')),
            el('td', { class: 'text-xs font-mono text-cyan-200' }, String(e.action)),
            el('td', { class: 'text-xs text-slate-400' }, `${e.target_kind || ''} ${e.target_id || ''}`),
            el('td', { class: 'text-xs text-slate-400 max-w-56 truncate' }, String(e.reason || '')),
            el('td', { class: 'text-xs text-slate-500 tabular-nums whitespace-nowrap' }, dateTimeFormat(e.created_at)),
          ))),
        )),
      );
    });

    if (tb === 'flags') return wrap(async () => {
      const d = await apiGet<any>('/api/v1/admin/flags');
      const flags = Object.entries(d.flags || {}) as [string, string][];
      const box = el('div', { class: 'mt-3 space-y-2' });
      for (const [k, v] of flags) {
        const on = v === 'true';
        const isAnon = k === 'anonymous_participation';
        box.appendChild(el('div', { class: 'flex flex-wrap items-center justify-between gap-2 rounded-xl border border-white/8 px-3 py-2.5' },
          el('div', {}, el('code', { class: 'text-sm' }, k), isAnon ? el('p', { class: 'text-xs text-slate-500 mt-0.5' }, t('panel.enableAnon') + ' · ' + t('panel.turnstileNotConfigured')) : null),
          el('button', { class: on ? 'btn-danger h-8 px-3 text-xs' : 'btn-primary h-8 px-3 text-xs', onclick: async () => {
            try {
              await apiPatch(`/api/v1/admin/flags/${k}`, { value: !on });
              store.toast('success', t('panel.updated'));
              void loadTab('flags');
            } catch (err) {
              store.toast('error', err instanceof ApiError && err.code === 'turnstile_required' ? t('panel.turnstileNotConfigured') : (err instanceof ApiError ? err.message : t('errors.network')));
            }
          } }, on ? (isAnon ? t('panel.disableAnon') : 'off') : (isAnon ? t('panel.enableAnon') : 'on')),
        ));
      }
      return el('section', { class: 'card card-pad' }, el('h2', { class: 'section-title' }, t('panel.flagsTitle')), box);
    });

    if (tb === 'analytics') return wrap(async () => {
      const d = await apiGet<any>('/api/v1/admin/analytics');
      const table = (rows: any[], cols: [string, string][]): HTMLElement => rows.length === 0
        ? el('p', { class: 'text-xs text-slate-500' }, t('panel.noData'))
        : el('table', { class: 'data-table' }, el('tbody', {}, ...rows.map((r) => el('tr', {}, ...cols.map(([key, cls]) => el('td', { class: cls }, key === 'score' || key === 'count' ? numberFormat(Number(r[key] || 0)) : String(r[key] ?? '')))))));
      return el('div', { class: 'grid gap-4 lg:grid-cols-2' },
        el('section', { class: 'card card-pad' }, el('h2', { class: 'section-title' }, t('home.topCountriesTitle')), el('div', { class: 'mt-3 overflow-auto' }, table(d.topCountries || [], [['name_en', ''], ['score', 'text-end tabular-nums text-cyan-300']]))),
        el('section', { class: 'card card-pad' }, el('h2', { class: 'section-title' }, t('home.topCitiesTitle')), el('div', { class: 'mt-3 overflow-auto' }, table(d.topCities || [], [['name', ''], ['score', 'text-end tabular-nums text-cyan-300']]))),
        el('section', { class: 'card card-pad' }, el('h2', { class: 'section-title' }, t('common.points')), el('div', { class: 'mt-3 overflow-auto' }, table(d.accepted || [], [['day', 'text-xs'], ['kind', 'text-xs'], ['count', 'text-end tabular-nums']]))),
        el('section', { class: 'card card-pad' }, el('h2', { class: 'section-title' }, t('errors.unknown')), el('div', { class: 'mt-3 overflow-auto' }, table(d.rejected || [], [['day', 'text-xs'], ['reason', 'text-xs'], ['count', 'text-end tabular-nums']]))),
      );
    });
  };

  append(host, [
    el('div', { class: 'flex flex-wrap items-center justify-between gap-3' },
      el('div', {}, el('h1', { class: 'text-2xl sm:text-3xl font-extrabold tracking-tight' }, '🛡️ ' + t('panel.title')), actorBadge),
      el('button', { class: 'btn-secondary h-9 text-xs', onclick: async () => {
        try { await apiPost('/api/v1/admin/logout', {}); store.toast('info', t('panel.signOut')); window.dispatchEvent(new PopStateEvent('popstate')); }
        catch (err) { store.toast('error', err instanceof ApiError ? err.message : t('errors.network')); }
      } }, t('panel.signOut')),
    ),
    el('div', { class: 'mt-4' }, tabsEl),
    content,
  ]);
  renderTabs();
  await loadTab(activeTab);
  void api;
}

function debounce(fn: () => void, ms: number): () => void {
  let timer: number | undefined;
  return () => { window.clearTimeout(timer); timer = window.setTimeout(fn, ms); };
}

function freshTs(value: string): string {
  const n = Number(value);
  if (!Number.isFinite(n) || n <= 0) return value;
  return dateTimeFormat(n);
}
