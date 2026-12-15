/**
 * Locale helpers shared between worker and web.
 */
import { LOCALES, DEFAULT_LOCALE, type Locale, localeDir } from './constants.ts';

export function normalizeLocale(input: unknown): Locale {
  if (typeof input === 'string') {
    const base = input.toLowerCase().split('-')[0];
    if ((LOCALES as readonly string[]).includes(base)) return base as Locale;
  }
  return DEFAULT_LOCALE;
}

export function dirFor(locale: Locale): 'rtl' | 'ltr' {
  return localeDir(locale);
}

export const LOCALE_LABELS: Record<Locale, string> = {
  fa: 'فارسی', en: 'English', ar: 'العربية', es: 'Español', fr: 'Français', de: 'Deutsch',
  pt: 'Português', tr: 'Türkçe', hi: 'हिन्दी', zh: '中文', ja: '日本語', ru: 'Русский',
};
