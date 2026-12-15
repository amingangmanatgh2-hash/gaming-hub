/**
 * FlagHigh shared constants — safe to import from both Worker and browser.
 * No secrets, no environment-specific values.
 */

/** One accepted participation event every 4 hours (registered users). */
export const COOLDOWN_MS = 4 * 60 * 60 * 1000;

/** Anonymous participation: minimum gap between accepted events per anonymous session. */
export const ANON_COOLDOWN_MS = 12 * 60 * 60 * 1000;

/** Anonymous participation is OFF by default until Turnstile + rate limits are configured. */
export const ANON_ENABLED_DEFAULT = false;

/** Session lifetime. */
export const SESSION_TTL_MS = 30 * 24 * 60 * 60 * 1000;
/** Admin session lifetime (shorter). */
export const ADMIN_SESSION_TTL_MS = 12 * 60 * 60 * 1000;

/** Email OTP lifetime and limits. */
export const OTP_TTL_MS = 10 * 60 * 1000;
export const OTP_MAX_ATTEMPTS = 5;
export const OTP_RESEND_COOLDOWN_MS = 60 * 1000;

/** Invitation lifetime. */
export const INVITATION_TTL_MS = 7 * 24 * 60 * 60 * 1000;

/** Supported locales (BCP-47-ish codes used in URLs and DB). */
export const LOCALES = ['fa', 'en', 'ar', 'es', 'fr', 'de', 'pt', 'tr', 'hi', 'zh', 'ja', 'ru'] as const;
export type Locale = (typeof LOCALES)[number];
export const RTL_LOCALES: Locale[] = ['fa', 'ar'];
export const DEFAULT_LOCALE: Locale = 'fa';

export function isLocale(v: unknown): v is Locale {
  return typeof v === 'string' && (LOCALES as readonly string[]).includes(v);
}
export function localeDir(locale: Locale): 'rtl' | 'ltr' {
  return RTL_LOCALES.includes(locale) ? 'rtl' : 'ltr';
}

/** Username & slug rules. */
export const USERNAME_RE = /^[a-z0-9_]{3,24}$/;
export const SLUG_RE = /^[a-z0-9]+(?:-[a-z0-9]+)*$/;
export const TEAM_ROLES = ['owner', 'admin', 'member'] as const;
export type TeamRole = (typeof TEAM_ROLES)[number];

/** Limits. */
export const LIMITS = {
  USERNAME_MIN: 3,
  USERNAME_MAX: 24,
  DISPLAY_NAME_MAX: 60,
  BIO_MAX: 280,
  TEAM_NAME_MAX: 48,
  TEAM_DESC_MAX: 300,
  CHALLENGE_TITLE_MAX: 80,
  CHALLENGE_DESC_MAX: 600,
  REPORT_TEXT_MAX: 500,
  UPLOAD_MAX_BYTES: 512 * 1024,
  PAGE_SIZE_DEFAULT: 25,
  PAGE_SIZE_MAX: 100,
} as const;

/** Badge definitions. Rules are evaluated server-side only. */
export const BADGE_DEFS = [
  { code: 'first_flag', icon: 'flag', rule: 'score >= 1' },
  { code: 'city_supporter', icon: 'city', rule: 'score >= 10' },
  { code: 'early_pioneer', icon: 'star', rule: 'joined during first 30 days' },
  { code: 'team_player', icon: 'users', rule: 'at least 1 event attributed to a team' },
  { code: 'global_explorer', icon: 'globe', rule: 'events in 5 different cities' },
  { code: 'competition_champion', icon: 'trophy', rule: 'finished #1 in a finalized challenge' },
] as const;

export type BadgeCode = (typeof BADGE_DEFS)[number]['code'];

/** Leaderboard types. */
export const LEADERBOARD_TYPES = ['cities', 'countries', 'teams', 'users'] as const;
export type LeaderboardType = (typeof LEADERBOARD_TYPES)[number];

/** Challenge kinds. */
export const CHALLENGE_KINDS = ['city', 'country', 'team', 'user'] as const;
export type ChallengeKind = (typeof CHALLENGE_KINDS)[number];

export const ERROR_CODES = {
  VALIDATION: 'validation_error',
  UNAUTHORIZED: 'unauthorized',
  FORBIDDEN: 'forbidden',
  NOT_FOUND: 'not_found',
  COOLDOWN: 'cooldown_active',
  RATE_LIMITED: 'rate_limited',
  IDEMPOTENCY_CONFLICT: 'idempotency_conflict',
  ANON_DISABLED: 'anonymous_disabled',
  CAPTCHA_FAILED: 'captcha_failed',
  EMAIL_NOT_VERIFIED: 'email_not_verified',
  ACCOUNT_SUSPENDED: 'account_suspended',
  CONFLICT: 'conflict',
  SERVER: 'server_error',
} as const;
