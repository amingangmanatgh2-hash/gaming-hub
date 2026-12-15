/**
 * Participation domain rules (pure, unit-tested).
 *
 * - A valid registered user's participation is limited to ONE accepted event every 4 hours.
 * - Cooldown is evaluated against the server's UTC clock only.
 * - A city must exist, be enabled, and not be merged into another city.
 * - Team attribution is fixed at acceptance time.
 * - Rejected events never change any score.
 */
import { COOLDOWN_MS, ANON_COOLDOWN_MS, SESSION_TTL_MS } from '../../../../packages/shared/constants.ts';
import { nextEligibleAt, remainingSeconds, isEligible } from '../../../../packages/shared/domain/time.ts';

export interface CooldownState {
  eligible: boolean;
  /** epoch ms when the next event becomes eligible; null when no previous event. */
  nextEligibleAt: number | null;
  remainingSeconds: number;
}

export function evaluateCooldown(
  nowMs: number,
  lastAcceptedAtMs: number | null | undefined,
  cooldownMs: number = COOLDOWN_MS,
): CooldownState {
  if (lastAcceptedAtMs == null) return { eligible: true, nextEligibleAt: null, remainingSeconds: 0 };
  const next = nextEligibleAt(lastAcceptedAtMs, cooldownMs);
  const eligible = isEligible(nowMs, lastAcceptedAtMs, cooldownMs);
  return { eligible, nextEligibleAt: next, remainingSeconds: remainingSeconds(nowMs, next) };
}

export function cooldownFor(kind: 'user' | 'anonymous'): number {
  return kind === 'anonymous' ? ANON_COOLDOWN_MS : COOLDOWN_MS;
}

/** UTC day string YYYY-MM-DD and hour 0-23 for an epoch ms. */
export function utcDayHour(ms: number): { day: string; hour: number } {
  const d = new Date(ms);
  const day = `${d.getUTCFullYear()}-${String(d.getUTCMonth() + 1).padStart(2, '0')}-${String(d.getUTCDate()).padStart(2, '0')}`;
  return { day, hour: d.getUTCHours() };
}

/*
 * Badge eligibility — objective rules evaluated by the server only:
 *   first_flag            at least 1 valid accepted event
 *   city_supporter        at least 10 valid accepted events
 *   early_pioneer         one of the first 1,000 registered accounts with a valid event
 *   team_player           at least one valid event attributed to a team
 *   global_explorer       valid events in at least 5 distinct cities
 *   competition_champion  finished #1 in a finalized challenge (set by finalization, not here)
 */
export type EvaluableBadge =
  | 'first_flag'
  | 'city_supporter'
  | 'early_pioneer'
  | 'team_player'
  | 'global_explorer';

export interface BadgeContext {
  userScore: number;
  hasEvent: boolean;
  eventTeamId: number | null;
  distinctCities: number;
  /** 1-based ordinal rank of the account by creation order (first registered = 1). */
  userCreatedRank: number;
}

export function computeEligibleBadges(ctx: BadgeContext): EvaluableBadge[] {
  const out: EvaluableBadge[] = [];
  if (ctx.hasEvent && ctx.userScore >= 1) out.push('first_flag');
  if (ctx.hasEvent && ctx.userScore >= 10) out.push('city_supporter');
  if (ctx.hasEvent && ctx.userCreatedRank <= 1000) out.push('early_pioneer');
  if (ctx.hasEvent && ctx.eventTeamId != null) out.push('team_player');
  if (ctx.hasEvent && ctx.distinctCities >= 5) out.push('global_explorer');
  return out;
}

/** Challenge lifecycle: derive the phase from canonical UTC timestamps. */
export function challengePhase(nowMs: number, startsAt: number, endsAt: number, status: string): 'upcoming' | 'active' | 'completed' | 'cancelled' {
  if (status === 'cancelled') return 'cancelled';
  if (status === 'completed') return 'completed';
  if (nowMs < startsAt) return 'upcoming';
  if (nowMs >= endsAt) return 'completed';
  return 'active';
}

/** ISO timestamp string for a session expiry. */
export function sessionExpiry(nowMs: number, ttlMs: number = SESSION_TTL_MS): number {
  return nowMs + ttlMs;
}
