/**
 * Global client store (exposed to Alpine as `$store.app`).
 * Holds auth/session state, locale, toast messages, and search state.
 *
 * Alpine wraps the registered object in a reactive Proxy; mutations on the raw
 * object are not tracked. Every action below therefore mutates `active`, which
 * is rebound to the reactive proxy as soon as Alpine starts (`bindStoreProxy`).
 */
import { api } from './api.ts';
import { getLocale, setLocale, t } from '../i18n/index.ts';
import { LOCALES, type Locale } from '../../../../packages/shared/constants.ts';

export interface MeUser {
  id: number; username: string; email: string; email_verified: boolean; display_name: string; bio: string;
  locale: string; is_public: boolean; show_activity: boolean; notify_email: boolean; is_admin: boolean; role: string;
  created_at: number; home_city_slug: string | null; home_city_name: string | null; score: number;
  last_event_at: number | null; next_eligible_at: number | null; remaining_seconds: number;
  avatar_url: string | null; team: { slug: string; name: string; role: string; joined_at: number } | null;
  invitations: { id: number; team_slug: string; team_name: string; role: string; expires_at: number }[];
  badges: { code: string; name_en: string; name_fa: string; icon: string; awarded_at: number }[];
}

export interface AppStore {
  ready: boolean;
  authenticated: boolean;
  csrf: string | null;
  anonymousEnabled: boolean;
  demoSeed: boolean;
  user: MeUser | null;
  locale: Locale;
  locales: string[];
  mobileMenuOpen: boolean;
  searchOpen: boolean;
  searchQuery: string;
  searchResults: { countries: any[]; cities: any[] };
  searchLoading: boolean;
  toasts: { id: number; kind: 'info' | 'success' | 'error'; text: string }[];
  nowTick: number;
  refreshMe(): Promise<void>;
  signOut(): Promise<void>;
  setLocale(l: string): void;
  toast(kind: 'info' | 'success' | 'error', text: string): void;
  removeToast(id: number): void;
  doSearch(q: string): Promise<void>;
  clearSearch(): void;
  startClock(): void;
  setAnonymousEnabled(v: boolean): void;
  setDemoSeed(v: boolean): void;
  setLocaleValue(l: Locale): void;
}

let toastSeq = 0;
let clockStarted = false;

function buildStore(get: () => AppStore): AppStore {
  return {
    ready: false,
    authenticated: false,
    csrf: null,
    anonymousEnabled: false,
    demoSeed: false,
    user: null,
    locale: getLocale(),
    locales: [...LOCALES],
    mobileMenuOpen: false,
    searchOpen: false,
    searchQuery: '',
    searchResults: { countries: [], cities: [] },
    searchLoading: false,
    toasts: [],
    nowTick: Date.now(),
    async refreshMe() {
      const s = get();
      try {
        const data = await api<any>('/api/v1/me');
        s.authenticated = !!data.authenticated;
        s.csrf = data.csrf || null;
        s.anonymousEnabled = !!data.anonymousEnabled;
        s.user = data.authenticated ? data.user : null;
        s.ready = true;
      } catch {
        s.authenticated = false;
        s.user = null;
        s.ready = true;
      }
    },
    async signOut() {
      const s = get();
      try { await api('/api/v1/auth/logout', { method: 'POST', body: {} }); } catch { /* ignore */ }
      s.authenticated = false;
      s.user = null;
      s.toast('info', t('nav.signOut'));
    },
    setLocale(l: string) {
      const s = get();
      if (!(LOCALES as readonly string[]).includes(l)) return;
      setLocale(l as Locale);
      s.locale = l as Locale;
      if (s.authenticated) {
        api('/api/v1/me', { method: 'PATCH', body: { locale: l } }).catch(() => {});
      }
    },
    toast(kind, text) {
      const s = get();
      const id = ++toastSeq;
      s.toasts.push({ id, kind, text });
      setTimeout(() => s.removeToast(id), 4200);
    },
    removeToast(id: number) {
      const s = get();
      s.toasts = s.toasts.filter((x) => x.id !== id);
    },
    async doSearch(q: string) {
      const s = get();
      s.searchQuery = q;
      if (!q.trim()) { s.searchResults = { countries: [], cities: [] }; s.searchLoading = false; return; }
      s.searchLoading = true;
      try {
        const data = await api<any>(`/api/v1/search?q=${encodeURIComponent(q.trim())}&locale=${getLocale()}`);
        s.searchResults = { countries: data.countries || [], cities: data.cities || [] };
      } catch {
        s.searchResults = { countries: [], cities: [] };
      } finally {
        s.searchLoading = false;
      }
    },
    clearSearch() {
      const s = get();
      s.searchQuery = '';
      s.searchResults = { countries: [], cities: [] };
      s.searchOpen = false;
    },
    startClock() {
      if (clockStarted) return;
      clockStarted = true;
      setInterval(() => { get().nowTick = Date.now(); }, 1000);
    },
    setAnonymousEnabled(v: boolean) {
      get().anonymousEnabled = v;
    },
    setDemoSeed(v: boolean) {
      get().demoSeed = v;
    },
    setLocaleValue(l: Locale) {
      get().locale = l;
    },
  };
}

let active: AppStore | null = null;
export const appStore: AppStore = buildStore(() => active ?? appStore);

/** Rebind mutations to Alpine's reactive store proxy (called from main.ts after Alpine.start). */
export function bindStoreProxy(proxy: AppStore): void {
  active = proxy;
}
