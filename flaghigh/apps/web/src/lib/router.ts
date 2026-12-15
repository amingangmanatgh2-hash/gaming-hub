/**
 * Tiny History-API router with reactive state consumed by Alpine.
 * Routes: '/' '/leaderboard' '/city/:slug' '/country/:slug' '/team/:slug'
 *         '/u/:username' '/challenges' '/challenges/:slug' '/settings'
 *         '/auth' '/panel' '/about' '/rules' '/privacy' '/terms'
 */
export interface RouteMatch {
  name: string;
  params: Record<string, string>;
  path: string;
  query: URLSearchParams;
}

const ROUTES: { name: string; pattern: RegExp; keys: string[] }[] = [
  { name: 'home', pattern: /^\/?$/, keys: [] },
  { name: 'leaderboard', pattern: /^\/leaderboard\/?$/, keys: [] },
  { name: 'city', pattern: /^\/city\/([^/]+)\/?$/, keys: ['slug'] },
  { name: 'country', pattern: /^\/country\/([^/]+)\/?$/, keys: ['slug'] },
  { name: 'team', pattern: /^\/team\/([^/]+)\/?$/, keys: ['slug'] },
  { name: 'profile', pattern: /^\/u\/([^/]+)\/?$/, keys: ['username'] },
  { name: 'challenges', pattern: /^\/challenges\/?$/, keys: [] },
  { name: 'challenge', pattern: /^\/challenges\/([^/]+)\/?$/, keys: ['slug'] },
  { name: 'settings', pattern: /^\/settings\/?$/, keys: [] },
  { name: 'auth', pattern: /^\/auth(\/.*)?$/, keys: [] },
  { name: 'panel', pattern: /^\/panel\/?$/, keys: [] },
  { name: 'about', pattern: /^\/about\/?$/, keys: [] },
  { name: 'rules', pattern: /^\/rules\/?$/, keys: [] },
  { name: 'privacy', pattern: /^\/privacy\/?$/, keys: [] },
  { name: 'terms', pattern: /^\/terms\/?$/, keys: [] },
];

export function matchRoute(pathname: string, search = ''): RouteMatch {
  let path = pathname;
  // Handle hash-based fallback routes (e.g. /#/city/tehran) for static file servers
  if ((path === '/' || path === '/index.html') && search.startsWith('?/')) {
    path = search.slice(1);
  }
  for (const r of ROUTES) {
    const m = r.pattern.exec(path);
    if (m) {
      const params: Record<string, string> = {};
      r.keys.forEach((k, i) => { params[k] = decodeURIComponent(m[i + 1]); });
      return { name: r.name, params, path, query: new URLSearchParams(search) };
    }
  }
  return { name: 'not_found', params: {}, path, query: new URLSearchParams(search) };
}

type Listener = (route: RouteMatch) => void;
const listeners = new Set<Listener>();
let current: RouteMatch = matchRoute(typeof window === 'undefined' ? '/' : window.location.pathname, typeof window === 'undefined' ? '' : window.location.search);

export function currentRoute(): RouteMatch { return current; }
export function onRouteChange(fn: Listener): () => void {
  listeners.add(fn);
  return () => listeners.delete(fn);
}

export function navigate(to: string, opts: { replace?: boolean } = {}): void {
  const url = new URL(to, window.location.origin);
  const target = url.pathname + url.search + url.hash;
  if (opts.replace) window.history.replaceState({}, '', target);
  else window.history.pushState({}, '', target);
  syncRoute(url.pathname, url.search);
}

export function syncRoute(pathname: string, search: string): void {
  current = matchRoute(pathname, search);
  for (const fn of listeners) fn(current);
  window.scrollTo({ top: 0, behavior: 'instant' as ScrollBehavior });
}

export function initRouter(): void {
  syncRoute(window.location.pathname, window.location.search);
  window.addEventListener('popstate', () => syncRoute(window.location.pathname, window.location.search));
  // Intercept internal link clicks (only same-origin, no modifiers, no target)
  document.addEventListener('click', (ev) => {
    if (ev.defaultPrevented || ev.button !== 0 || ev.metaKey || ev.ctrlKey || ev.shiftKey || ev.altKey) return;
    const anchor = (ev.target as HTMLElement | null)?.closest?.('a');
    if (!anchor) return;
    const href = anchor.getAttribute('href');
    if (!href || !href.startsWith('/') || href.startsWith('//') || href.startsWith('/api') || href.startsWith('/media')) return;
    if (anchor.getAttribute('target') === '_blank' || anchor.hasAttribute('download')) return;
    if (href.endsWith('.json') || href.endsWith('.svg') || href.endsWith('.png')) return;
    ev.preventDefault();
    navigate(href);
  });
}
