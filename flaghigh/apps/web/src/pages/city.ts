/**
 * City page: flag, score, rank, country, recent valid activity, and the
 * participation action with server-enforced 4-hour cooldown countdown.
 * The score is only shown as changed after the server confirms the event.
 */
import { el, append, flagImg, link, clear, errorState, type Child } from '../lib/dom.ts';
import { apiGet, apiPost, ApiError } from '../lib/api.ts';
import { t, numberFormat, dateTimeFormat, formatCountdown } from '../i18n/index.ts';
import type { AppStore } from '../lib/store.ts';
import type { RouteMatch } from '../lib/router.ts';
import { navigate } from '../lib/router.ts';

let timer: number | undefined;

export function destroyCityPage(): void {
  if (timer) { window.clearInterval(timer); timer = undefined; }
}

function newIdempotencyKey(): string {
  const buf = new Uint8Array(16);
  crypto.getRandomValues(buf);
  return 'web-' + [...buf].map((b) => b.toString(16).padStart(2, '0')).join('');
}

export async function renderCity(view: HTMLElement, store: AppStore, route: RouteMatch): Promise<void> {
  destroyCityPage();
  clear(view);
  const slug = route.params.slug;
  const host = el('div', { class: 'mx-auto max-w-5xl px-4 py-6' });
  view.appendChild(host);
  append(host, el('div', { class: 'space-y-3' }, ...Array.from({ length: 4 }, () => el('div', { class: 'skeleton h-24' }))));

  let city: any;
  try {
    city = await apiGet<any>(`/api/v1/cities/${encodeURIComponent(slug)}?locale=${store.locale}`);
  } catch (err) {
    clear(host);
    host.appendChild(err instanceof ApiError && err.status === 404 ? errorState(t('city.notFound'), undefined) : errorState(t('errors.network'), () => renderCity(view, store, route), t('common.retry')));
    return;
  }
  if (!document.body.contains(view)) return;
  if (city.redirectedFrom && city.canonicalSlug && city.canonicalSlug !== slug) {
    history.replaceState({}, '', `/city/${city.canonicalSlug}`);
  }
  clear(host);

  const displayName = city.display_name || city.name;
  const flagCode = String(city.country_cca2 || '').toLowerCase();

  // Header card
  const scoreValue = el('span', { class: 'tabular-nums' }, numberFormat(city.score));
  const rankValue = city.rank != null ? `#${numberFormat(city.rank)}` : '—';
  const header = el('section', { class: 'card card-pad' },
    el('div', { class: 'flex flex-wrap items-start gap-4' },
      flagImg(flagCode, 'w-16 h-12 rounded-lg object-cover ring-1 ring-white/15'),
      el('div', { class: 'min-w-0 flex-1' },
        el('div', { class: 'text-xs uppercase tracking-wide text-slate-500' }, t('city.title')),
        el('h1', { class: 'text-2xl sm:text-3xl font-extrabold tracking-tight' }, displayName),
        el('div', { class: 'mt-1 text-sm text-slate-400' }, link(`/country/${city.country_slug}`, 'hover:text-cyan-300', store.locale === 'fa' && city.country_name_fa ? city.country_name_fa : city.country_name)),
      ),
      el('div', { class: 'flex gap-6' },
        el('div', { class: 'text-end' },
          el('div', { class: 'text-xs text-slate-500' }, t('city.score')),
          el('div', { class: 'text-3xl font-extrabold text-cyan-300' }, scoreValue),
        ),
        el('div', { class: 'text-end' },
          el('div', { class: 'text-xs text-slate-500' }, t('city.rank')),
          el('div', { class: 'text-3xl font-extrabold' }, rankValue),
        ),
      ),
    ),
    el('div', { class: 'mt-4 flex flex-wrap items-center gap-x-5 gap-y-1.5 text-xs text-slate-400' },
      el('span', {}, `${t('city.population')}: ${numberFormat(city.population || 0)}`),
      el('span', {}, `${t('common.lastEvent')}: ${city.last_event_at ? dateTimeFormat(city.last_event_at) : '—'}`),
      el('span', { class: 'text-slate-500' }, `lat ${Number(city.latitude).toFixed(4)}, lng ${Number(city.longitude).toFixed(4)}`),
      el('button', { class: 'btn-ghost h-8 px-2 text-xs ms-auto', onclick: async () => {
        const url = window.location.href;
        try { await navigator.clipboard.writeText(url); store.toast('success', t('common.copied')); }
        catch { store.toast('info', url); }
      } }, '🔗 ' + t('common.copyLink')),
    ),
  );

  // Participation card
  const actionArea = el('div', { class: 'mt-4' });
  const cooldownArea = el('div', { class: 'mt-3' });
  const participationCard = el('section', { class: 'card card-pad mt-4' },
    el('div', { class: 'flex items-center justify-between gap-3 flex-wrap' },
      el('div', {},
        el('h2', { class: 'section-title' }, t('city.participation')),
        el('p', { class: 'mt-1 text-sm text-slate-400' }, t('city.cooldownHint')),
      ),
    ),
    actionArea,
    cooldownArea,
  );

  // Recent activity
  const activityEl = el('section', { class: 'card card-pad mt-4' },
    el('h2', { class: 'section-title' }, t('city.recentActivity')),
    (city.recent || []).length === 0
      ? el('p', { class: 'mt-3 text-sm text-slate-500' }, t('city.noActivity'))
      : el('ul', { class: 'mt-3 divide-y divide-white/5' }, ...(city.recent || []).map((ev: any) =>
          el('li', { class: 'py-2.5 flex items-center justify-between text-sm' },
            el('span', { class: 'text-slate-300' }, ev.username ? link(`/u/${ev.username}`, 'hover:text-cyan-300', '@' + ev.username) : el('span', { class: 'text-slate-500' }, '· anonymous ·')),
            el('span', { class: 'text-xs text-slate-500 tabular-nums' }, dateTimeFormat(ev.accepted_at)),
          ))),
  );

  append(host, [header, participationCard, activityEl]);

  // ---- Participation logic ----
  let remaining = 0;
  let nextEligibleAt: number | null = null;
  let submitting = false;

  const renderCooldown = (): void => {
    clear(cooldownArea);
    if (remaining > 0) {
      append(cooldownArea, el('div', { class: 'rounded-xl border border-amber-500/25 bg-amber-500/10 px-4 py-3 flex items-center justify-between gap-3' },
        el('div', {},
          el('div', { class: 'text-xs text-amber-300' }, t('city.cooldownTitle')),
          el('div', { class: 'text-lg font-bold tabular-nums text-amber-100', 'data-cooldown': '1' }, formatCountdown(remaining)),
        ),
        nextEligibleAt ? el('div', { class: 'text-xs text-amber-200/80 text-end' }, t('city.nextEligible') + ' ' + dateTimeFormat(nextEligibleAt)) : null,
      ));
    }
  };

  const renderAction = (): void => {
    clear(actionArea);
    if (submitting) {
      append(actionArea, el('button', { class: 'btn-primary mt-4', disabled: true }, t('city.participating')));
      return;
    }
    if (!store.ready) {
      append(actionArea, el('div', { class: 'skeleton h-10 mt-4' }));
      return;
    }
    if (!store.authenticated) {
      append(actionArea, el('div', { class: 'mt-4 flex flex-wrap items-center gap-3' },
        link(`/auth?next=${encodeURIComponent('/city/' + city.slug)}`, 'btn-primary', t('city.signInToParticipate')),
        !store.anonymousEnabled ? el('span', { class: 'text-xs text-slate-500' }, t('errors.anonymousDisabled')) : null,
      ));
      return;
    }
    const user = store.user;
    if (user && user.email_verified === false) {
      append(actionArea, el('div', { class: 'mt-4 text-sm text-amber-300' }, t('errors.unauthorized')));
      return;
    }
    const blocked = remaining > 0;
    append(actionArea, el('div', { class: 'mt-4 flex flex-wrap items-center gap-3' },
      el('button', {
        class: 'btn-primary', disabled: blocked, 'data-participate': '1',
        onclick: () => void participate(),
      }, blocked ? t('city.cooldownRejected') : t('city.participate')),
      el('span', { class: 'text-xs text-slate-500' }, t('city.cooldownHint')),
    ));
  };

  const refreshCooldownFromStore = (): void => {
    const u = store.user;
    if (u && u.next_eligible_at) {
      nextEligibleAt = u.next_eligible_at;
      remaining = Math.max(0, Math.ceil((nextEligibleAt - Date.now()) / 1000));
    } else {
      nextEligibleAt = null; remaining = 0;
    }
  };

  const tick = (): void => {
    if (remaining > 0) {
      remaining = Math.max(0, Math.ceil(((nextEligibleAt || Date.now()) - Date.now()) / 1000));
      const clock = cooldownArea.querySelector<HTMLElement>('[data-cooldown]');
      if (clock) clock.textContent = formatCountdown(remaining);
      if (remaining <= 0) { renderCooldown(); renderAction(); }
    }
  };
  timer = window.setInterval(tick, 1000);

  const participate = async (): Promise<void> => {
    if (submitting) return;
    submitting = true;
    renderAction();
    const key = newIdempotencyKey();
    try {
      const res = await apiPost<any>('/api/v1/participations', { citySlug: city.slug, idempotencyKey: key });
      // Confirmed by server: update UI from response.
      city.score = res.score.city;
      scoreValue.textContent = numberFormat(res.score.city);
      nextEligibleAt = res.nextEligibleAt ?? null;
      remaining = nextEligibleAt ? Math.max(0, Math.ceil((nextEligibleAt - Date.now()) / 1000)) : 0;
      if (store.user) {
        store.user.score = res.score.user ?? store.user.score;
        store.user.next_eligible_at = res.nextEligibleAt;
      }
      store.toast('success', t('city.successBody'));
      clear(activityEl);
      append(activityEl, el('h2', { class: 'section-title' }, t('city.recentActivity')));
      const fresh = await apiGet<any>(`/api/v1/cities/${encodeURIComponent(city.slug)}?locale=${store.locale}`).catch(() => null);
      if (fresh && document.body.contains(view)) {
        if (fresh.recent?.length) {
          activityEl.appendChild(el('ul', { class: 'mt-3 divide-y divide-white/5' }, ...fresh.recent.map((ev: any) =>
            el('li', { class: 'py-2.5 flex items-center justify-between text-sm' },
              el('span', { class: 'text-slate-300' }, ev.username ? link(`/u/${ev.username}`, 'hover:text-cyan-300', '@' + ev.username) : el('span', { class: 'text-slate-500' }, '· anonymous ·')),
              el('span', { class: 'text-xs text-slate-500 tabular-nums' }, dateTimeFormat(ev.accepted_at)),
            ))));
        }
      }
      renderCooldown();
    } catch (err) {
      if (err instanceof ApiError) {
        if (err.code === 'cooldown_active') {
          const nextAt = Number(err.details?.nextEligibleAt || 0) || null;
          if (nextAt) { nextEligibleAt = nextAt; remaining = Math.max(0, Math.ceil((nextAt - Date.now()) / 1000)); }
          store.toast('error', t('city.cooldownRejected'));
          renderCooldown();
        } else if (err.code === 'anonymous_disabled') {
          store.toast('error', t('errors.anonymousDisabled'));
        } else if (err.code === 'captcha_failed') {
          store.toast('error', t('errors.captcha'));
        } else if (err.code === 'email_not_verified') {
          store.toast('error', t('errors.unauthorized'));
        } else if (err.code === 'rate_limited') {
          store.toast('error', t('errors.rateLimited'));
        } else {
          store.toast('error', err.message || t('city.errorParticipate'));
        }
      } else {
        store.toast('error', t('errors.network'));
      }
    } finally {
      submitting = false;
      renderAction();
    }
  };

  refreshCooldownFromStore();
  renderCooldown();
  renderAction();
  store.startClock();
}
