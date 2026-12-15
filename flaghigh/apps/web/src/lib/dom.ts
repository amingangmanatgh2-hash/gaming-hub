/**
 * Tiny XSS-safe DOM builder helpers. All text is inserted with textContent;
 * attributes are set via setAttribute; no innerHTML with dynamic data.
 */
export type Child = Node | string | number | null | undefined | false | Child[];

export interface Attrs {
  class?: string;
  href?: string;
  src?: string;
  alt?: string;
  type?: string;
  value?: string | number;
  placeholder?: string;
  title?: string;
  id?: string;
  role?: string;
  disabled?: boolean;
  checked?: boolean;
  selected?: boolean;
  hidden?: boolean;
  rel?: string;
  target?: string;
  autocomplete?: string;
  inputmode?: string;
  min?: string | number;
  max?: string | number;
  step?: string | number;
  rows?: number;
  maxlength?: number;
  style?: string;
  ariaLabel?: string;
  ariaHidden?: boolean;
  required?: boolean;
  novalidate?: boolean;
  accept?: string;
  loading?: 'lazy' | 'eager';
  for?: string;
  width?: number | string;
  height?: number | string;
  name?: string;
  [key: `data-${string}`]: string | number | boolean | undefined;
  [key: `aria-${string}`]: string | number | boolean | undefined;
  [key: `on${string}`]: ((ev: Event) => void) | undefined;
  [key: string]: unknown;
}

export function el<K extends keyof HTMLElementTagNameMap>(tag: K, attrs: Attrs = {}, ...children: Child[]): HTMLElementTagNameMap[K] {
  const node = document.createElement(tag);
  for (const [k, v] of Object.entries(attrs)) {
    if (v === undefined || v === null || v === false) continue;
    if (k === 'class') node.className = String(v);
    else if (k === 'ariaLabel') node.setAttribute('aria-label', String(v));
    else if (k.startsWith('on') && typeof v === 'function') {
      node.addEventListener(k.slice(2).toLowerCase(), v as EventListener);
    } else if (k === 'disabled' || k === 'checked' || k === 'selected' || k === 'hidden' || k === 'required' || k === 'novalidate') {
      (node as unknown as Record<string, unknown>)[k] = true;
    } else if (v === true) {
      node.setAttribute(k, '');
    } else {
      node.setAttribute(k, String(v));
    }
  }
  append(node, children);
  return node;
}

export function append(parent: Node, children: Child | Child[]): void {
  const list = Array.isArray(children) ? children : [children];
  for (const c of list) {
    if (c === null || c === undefined || c === false) continue;
    if (Array.isArray(c)) append(parent, c);
    else if (c instanceof Node) parent.appendChild(c);
    else parent.appendChild(document.createTextNode(String(c)));
  }
}

export function clear(node: Element): void {
  while (node.firstChild) node.removeChild(node.firstChild);
}

export function frag(...children: Child[]): DocumentFragment {
  const f = document.createDocumentFragment();
  append(f, children);
  return f;
}

/** SVG flag image from local flag-icons assets (never remote). */
export function flagImg(cca2: string, cls = 'flag-img'): HTMLElement {
  const code = /^[a-zA-Z]{2}$/.test(cca2) ? cca2.toLowerCase() : '';
  if (!code) return el('span', { class: 'inline-block w-7 h-5 rounded-[3px] bg-white/10' });
  const img = el('img', { src: `/flags/${code}.svg`, alt: '', class: cls, loading: 'lazy', width: 28, height: 20 });
  img.addEventListener('error', () => { img.style.display = 'none'; }, { once: true });
  return img;
}

/** Link that uses the SPA router (intercepted by router.ts). */
export function link(href: string, cls: string, ...children: Child[]): HTMLAnchorElement {
  return el('a', { href, class: cls }, ...children);
}

export function skeletonBlock(count = 3, height = 'h-16'): HTMLElement {
  return el('div', { class: 'space-y-3' }, ...Array.from({ length: count }, () => el('div', { class: `skeleton ${height} w-full` })));
}

export function errorState(message: string, retry?: () => void, retryLabel = '↻'): HTMLElement {
  return el('div', { class: 'card card-pad text-center py-10', role: 'alert' },
    el('div', { class: 'text-3xl mb-2' }, '⚠️'),
    el('p', { class: 'text-slate-300' }, message),
    retry ? el('button', { class: 'btn-secondary mt-4', onclick: retry }, retryLabel) : null,
  );
}

export function emptyState(message: string, icon = '📭', action?: { href: string; label: string }): HTMLElement {
  return el('div', { class: 'card card-pad text-center py-10' },
    el('div', { class: 'text-3xl mb-2' }, icon),
    el('p', { class: 'text-slate-400' }, message),
    action ? link(action.href, 'btn-primary mt-4', action.label) : null,
  );
}

/** Derive the ISO 3166-1 alpha-2 code from a flag emoji (regional indicator pair). */
export function cca2FromEmoji(emoji: string | undefined | null): string {
  const e = String(emoji || '');
  const cps = [...e].map((c) => c.codePointAt(0) || 0);
  if (cps.length >= 2 && cps[0] >= 0x1f1e6 && cps[0] <= 0x1f1ff && cps[1] >= 0x1f1e6 && cps[1] <= 0x1f1ff) {
    return String.fromCharCode(cps[0] - 0x1f1e6 + 65, cps[1] - 0x1f1e6 + 65);
  }
  return '';
}

/** SVG flag for a country given either an emoji flag or a cca2 code. */
export function flagFor(source: string | undefined | null, cls = 'flag-img'): HTMLElement {
  const raw = String(source || '');
  const code = /^[a-zA-Z]{2}$/.test(raw) ? raw : cca2FromEmoji(raw);
  return flagImg(code, cls);
}
