/**
 * FlagHigh web entry: boots Alpine.js + the History router, fetches the session,
 * and renders each route into #view using XSS-safe DOM builders.
 */
import './styles.css';
import Alpine from 'alpinejs';
import { initLocale, t, applyDocumentLocale, getLocale } from './i18n/index.ts';
import { LOCALES } from '../../../packages/shared/constants.ts';
import { initRouter, onRouteChange, currentRoute, type RouteMatch } from './lib/router.ts';
import { appStore, bindStoreProxy, type AppStore } from './lib/store.ts';
import { renderHome, destroyHomeMap } from './pages/home.ts';
import { renderLeaderboard } from './pages/leaderboard.ts';
import { renderCity, destroyCityPage } from './pages/city.ts';
import { renderCountry } from './pages/country.ts';
import { renderTeam } from './pages/team.ts';
import { renderProfile } from './pages/profile.ts';
import { renderChallenges, destroyChallengesPage } from './pages/challenges.ts';
import { renderSettings } from './pages/settings.ts';
import { renderAuth } from './pages/auth.ts';
import { renderPanel } from './pages/panel.ts';
import { renderStatic } from './pages/static.ts';
import { clear } from './lib/dom.ts';

/* ---------------- Alpine global store + root component ---------------- */
declare global {
  interface Window { Alpine?: typeof Alpine; }
}

Alpine.store('app', appStore);
Alpine.data('appRoot', function (this: any): Record<string, any> { return {
  store: appStore,
  route: currentRoute(),
  routeReady: false,
  t,
  fmtNum: (n: number) => {
    try {
      return new Intl.NumberFormat(appStore.locale === 'fa' ? 'fa-IR' : appStore.locale === 'ar' ? 'ar-EG' : appStore.locale).format(Number(n) || 0);
    } catch { return String(n ?? 0); }
  },
  init(this: any) {
    // Alpine wraps stores in a reactive proxy; bind our helpers to that proxy.
    bindStoreProxy(Alpine.store('app') as AppStore);
    this.store = Alpine.store('app') as typeof appStore;
    // Keep Alpine's reactive `route` in sync with the router.
    const off = onRouteChange((r: RouteMatch) => { this.route = r; this.routeReady = true; });
    this.route = currentRoute();
    this.routeReady = true;
    this._offRoute = off;
  },
  isActive(prefix: string): boolean {
    const p = this.route.path;
    if (prefix === '/') return p === '/' || p === '';
    return p === prefix || p.startsWith(prefix + '/');
  },
  closeSearch() { appStore.searchOpen = false; },
  onSearchInput() { appStore.searchOpen = true; void appStore.doSearch(appStore.searchQuery); },
  switchLocale(l: string) { appStore.setLocale(l); applyDocumentLocale(); },
  localeLabel(): string { return LOCALE_LABELS[appStore.locale] || appStore.locale.toUpperCase(); },
  localeName(l: string): string { return LOCALE_NAMES[l] || l; },
  async signOut() { await appStore.signOut(); window.location.assign('/'); },
}; });

const LOCALE_LABELS: Record<string, string> = {
  fa: 'فا', en: 'EN', ar: 'ع', es: 'ES', fr: 'FR', de: 'DE', pt: 'PT', tr: 'TR', hi: 'हि', zh: '中文', ja: '日', ru: 'RU',
};
const LOCALE_NAMES: Record<string, string> = {
  fa: 'فارسی', en: 'English', ar: 'العربية', es: 'Español', fr: 'Français', de: 'Deutsch',
  pt: 'Português', tr: 'Türkçe', hi: 'हिन्दी', zh: '中文', ja: '日本語', ru: 'Русский',
};

/* ---------------- Router → page renderer ---------------- */
let renderSeq = 0;

function cleanupRoute(): void {
  destroyHomeMap();
  destroyCityPage();
  destroyChallengesPage();
}

async function renderRoute(route: RouteMatch, view: HTMLElement): Promise<void> {
  const seq = ++renderSeq;
  cleanupRoute();
  try {
    switch (route.name) {
      case 'home': await renderHome(view, appStore); break;
      case 'leaderboard': await renderLeaderboard(view, appStore, route); break;
      case 'city': await renderCity(view, appStore, route); break;
      case 'country': await renderCountry(view, appStore, route); break;
      case 'team': await renderTeam(view, appStore, route); break;
      case 'profile': await renderProfile(view, appStore, route); break;
      case 'challenges':
      case 'challenge': await renderChallenges(view, appStore, route); break;
      case 'settings': await renderSettings(view, appStore, route); break;
      case 'auth': await renderAuth(view, appStore, route); break;
      case 'panel': await renderPanel(view, appStore, route); break;
      case 'about':
      case 'rules':
      case 'privacy':
      case 'terms': renderStatic(view, appStore, route); break;
      default: renderNotFound(view);
    }
  } catch (err) {
    if (seq !== renderSeq) return;
    console.error('Route render failed', err);
    clear(view);
    view.appendChild(notFoundCard());
  }
}

function notFoundCard(): HTMLElement {
  const div = document.createElement('div');
  div.className = 'mx-auto max-w-xl px-4 py-24 text-center';
  const code = document.createElement('div');
  code.className = 'text-6xl font-black text-cyan-400';
  code.textContent = '404';
  const msg = document.createElement('p');
  msg.className = 'mt-3 text-slate-300';
  msg.textContent = t('errors.notFound');
  const a = document.createElement('a');
  a.href = '/';
  a.className = 'mt-6 inline-block px-4 py-2 rounded-lg bg-cyan-500 text-[#04101c] font-semibold';
  a.textContent = t('nav.home');
  div.append(code, msg, a);
  return div;
}
function renderNotFound(view: HTMLElement): void {
  clear(view);
  view.appendChild(notFoundCard());
}

/* ---------------- Boot ---------------- */
function boot(): void {
  initLocale();
  appStore.startClock();

  const view = document.getElementById('view');
  if (!view) { console.error('Missing #view container'); return; }

  window.Alpine = Alpine;
  Alpine.start();
  bindStoreProxy(Alpine.store('app') as AppStore);
  appStore.setLocaleValue(getLocale());

  // Initial session fetch (non-blocking for public pages; participation UI waits on `store.ready`).
  void appStore.refreshMe();
  // Public config for anonymous flag (best-effort).
  fetch('/api/v1/config').then((r) => (r.ok ? r.json() : null)).then((cfg) => {
    if (cfg && typeof cfg.anonymousEnabled === 'boolean') appStore.setAnonymousEnabled(cfg.anonymousEnabled);
    if (cfg && typeof cfg.demoSeed === 'boolean') appStore.setDemoSeed(cfg.demoSeed);
  }).catch(() => {});

  initRouter();
  let first = true;
  onRouteChange((route) => { void renderRoute(route, view); });
  // initRouter() already synced once; trigger the first render explicitly.
  if (first) { first = false; void renderRoute(currentRoute(), view); }

  // Keep document lang/dir and title in sync if locale changes externally.
  window.addEventListener('flaghigh:locale', () => { applyDocumentLocale(); });
}

if (document.readyState === 'loading') document.addEventListener('DOMContentLoaded', boot);
else boot();
