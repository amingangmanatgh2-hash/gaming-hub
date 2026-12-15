/**
 * Time utilities. All authoritative timestamps are UTC epoch milliseconds.
 * Client clocks are never trusted for scoring.
 */

export const HOUR_MS = 3600 * 1000;
export const DAY_MS = 24 * HOUR_MS;

/** Next eligible participation time after an accepted event at `acceptedAt`. */
export function nextEligibleAt(acceptedAtMs: number, cooldownMs: number): number {
  return acceptedAtMs + cooldownMs;
}

/** Whole seconds remaining until eligible (never negative). */
export function remainingSeconds(nowMs: number, nextAtMs: number): number {
  return Math.max(0, Math.ceil((nextAtMs - nowMs) / 1000));
}

/** Whether the cooldown window has fully passed at `nowMs`. */
export function isEligible(nowMs: number, lastAcceptedAtMs: number | null | undefined, cooldownMs: number): boolean {
  if (lastAcceptedAtMs == null) return true;
  return nowMs - lastAcceptedAtMs >= cooldownMs;
}

/** Challenge window check: inclusive start, exclusive end. */
export function inWindow(tsMs: number, startsAtMs: number, endsAtMs: number): boolean {
  return tsMs >= startsAtMs && tsMs < endsAtMs;
}

/**
 * Cooldown bucket key for the registered-user cooldown:
 * two accepted events by the same user can never share a 4-hour UTC bucket
 * AND a unique partial index additionally guarantees the minimum gap.
 */
export function cooldownBucket(acceptedAtMs: number, cooldownMs: number): number {
  return Math.floor(acceptedAtMs / cooldownMs);
}

/** Format a UTC epoch ms as ISO 8601 UTC string. */
export function isoUtc(ms: number): string {
  return new Date(ms).toISOString();
}

/** Parse ISO string or epoch ms to epoch ms (returns null if invalid). */
export function parseTime(v: unknown): number | null {
  if (typeof v === 'number' && Number.isFinite(v)) return v;
  if (typeof v === 'string') {
    const n = Date.parse(v);
    if (Number.isFinite(n)) return n;
  }
  return null;
}

/** ISO week start (Monday 00:00 UTC) for weekly badges/summaries. */
export function weekStartUtc(ms: number): number {
  const d = new Date(ms);
  const day = d.getUTCDay(); // 0=Sun
  const diff = (day + 6) % 7; // days since Monday
  return Date.UTC(d.getUTCFullYear(), d.getUTCMonth(), d.getUTCDate() - diff);
}
