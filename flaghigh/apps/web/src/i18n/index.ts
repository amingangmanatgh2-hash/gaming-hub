/**
 * Lightweight i18n engine (no framework): locale selection, direction, number
 * and date formatting via Intl, and nested key lookup with English fallback.
 */
import { LOCALES, DEFAULT_LOCALE, type Locale, localeDir } from '../../../../packages/shared/constants.ts';
import { fa } from './fa.ts';
import { en } from './en.ts';
import { ar } from './ar.ts';
import { es } from './es.ts';
import { fr } from './fr.ts';
import { de } from './de.ts';
import { pt } from './pt.ts';
import { tr } from './tr.ts';
import { hi } from './hi.ts';
import { zh } from './zh.ts';
import { ja } from './ja.ts';
import { ru } from './ru.ts';

type Dict = Record<string, unknown>;

const DICTS: Record<Locale, Dict> = {
  fa: fa as unknown as Dict, en: en as unknown as Dict, ar: ar as unknown as Dict, es: es as unknown as Dict,
  fr: fr as unknown as Dict, de: de as unknown as Dict, pt: pt as unknown as Dict, tr: tr as unknown as Dict,
  hi: hi as unknown as Dict, zh: zh as unknown as Dict, ja: ja as unknown as Dict, ru: ru as unknown as Dict,
};

const STORAGE_KEY = 'flaghigh.locale';
let current: Locale = DEFAULT_LOCALE;

function detectInitial(): Locale {
  try {
    const url = new URL(window.location.href);
    const q = url.searchParams.get('lang');
    if (q && (LOCALES as readonly string[]).includes(q)) return q as Locale;
    const saved = window.localStorage.getItem(STORAGE_KEY);
    if (saved && (LOCALES as readonly string[]).includes(saved)) return saved as Locale;
    for (const cand of navigator.languages || [navigator.language]) {
      const base = String(cand).toLowerCase().split('-')[0];
      if ((LOCALES as readonly string[]).includes(base)) return base as Locale;
    }
  } catch { /* ignore */ }
  return DEFAULT_LOCALE;
}

function lookup(dict: Dict, path: string): unknown {
  let node: unknown = dict;
  for (const part of path.split('.')) {
    if (node && typeof node === 'object' && part in (node as Dict)) node = (node as Dict)[part];
    else return undefined;
  }
  return node;
}

/** Translate a dotted key with optional {param} interpolation. Falls back to English, then to the key. */
export function t(key: string, params?: Record<string, string | number>): string {
  let val = lookup(DICTS[current], key);
  if (val === undefined) val = lookup(DICTS.en as unknown as Dict, key);
  if (val === undefined) val = lookup(DICTS.fa as unknown as Dict, key);
  if (typeof val !== 'string') return key;
  if (!params) return val;
  return val.replace(/\{(\w+)\}/g, (_, k) => (params[k] !== undefined ? String(params[k]) : `{${k}}`));
}

/** Translate a key that holds an array of {h, p} sections (rules/privacy/terms). */
export function tSections(key: string): { h: string; p: string }[] {
  const cur = lookup(DICTS[current], key);
  const fallback = lookup(DICTS.en as unknown as Dict, key);
  const arr = Array.isArray(cur) ? cur : Array.isArray(fallback) ? fallback : [];
  return arr as { h: string; p: string }[];
}

export function getLocale(): Locale { return current; }
export function getDir(): 'rtl' | 'ltr' { return localeDir(current); }

export function setLocale(locale: Locale, opts: { persist?: boolean } = {}): void {
  if (!(LOCALES as readonly string[]).includes(locale)) return;
  current = locale;
  if (opts.persist !== false) {
    try { window.localStorage.setItem(STORAGE_KEY, locale); } catch { /* ignore */ }
  }
  applyDocumentLocale();
}

export function applyDocumentLocale(): void {
  if (typeof document === 'undefined') return;
  document.documentElement.lang = current;
  document.documentElement.dir = localeDir(current);
  document.title = t('meta.title');
  const desc = document.querySelector('meta[name="description"]');
  if (desc) desc.setAttribute('content', t('meta.description'));
}

export function initLocale(): Locale {
  current = detectInitial();
  applyDocumentLocale();
  return current;
}

export function numberFormat(n: number): string {
  try {
    return new Intl.NumberFormat(current === 'fa' ? 'fa-IR' : current === 'ar' ? 'ar-EG' : current, { maximumFractionDigits: 0 }).format(n);
  } catch { return String(n); }
}

export function dateTimeFormat(ms: number): string {
  try {
    return new Intl.DateTimeFormat(current === 'fa' ? 'fa-IR' : current === 'ar' ? 'ar-EG' : current, {
      year: 'numeric', month: 'short', day: 'numeric', hour: '2-digit', minute: '2-digit',
    }).format(new Date(ms));
  } catch { return new Date(ms).toISOString(); }
}

export function dateFormat(ms: number): string {
  try {
    return new Intl.DateTimeFormat(current === 'fa' ? 'fa-IR' : current === 'ar' ? 'ar-EG' : current, {
      year: 'numeric', month: 'long', day: 'numeric',
    }).format(new Date(ms));
  } catch { return new Date(ms).toISOString().slice(0, 10); }
}

/** Relative time (e.g., "in 2h 5m"). Uses Intl.RelativeTimeFormat when available. */
export function relativeTime(targetMs: number, nowMs: number = Date.now()): string {
  const diffSec = Math.round((targetMs - nowMs) / 1000);
  const abs = Math.abs(diffSec);
  const rtf = (() => {
    try {
      return new Intl.RelativeTimeFormat(current === 'fa' ? 'fa-IR' : current === 'ar' ? 'ar-EG' : current, { numeric: 'auto' });
    } catch { return null; }
  })();
  const unit = abs < 60 ? ['second', diffSec] as const : abs < 3600 ? ['minute', Math.round(diffSec / 60)] as const
    : abs < 86400 ? ['hour', Math.round(diffSec / 3600)] as const : ['day', Math.round(diffSec / 86400)] as const;
  if (rtf) { try { return rtf.format(unit[1], unit[0]); } catch { /* fallthrough */ } }
  return `${abs}s`;
}

/** Countdown clock HH:MM:SS from seconds remaining. */
export function formatCountdown(totalSeconds: number): string {
  const s = Math.max(0, Math.floor(totalSeconds));
  const h = Math.floor(s / 3600);
  const m = Math.floor((s % 3600) / 60);
  const sec = s % 60;
  const pad = (x: number) => String(x).padStart(2, '0');
  return `${pad(h)}:${pad(m)}:${pad(sec)}`;
}

export { LOCALES };
