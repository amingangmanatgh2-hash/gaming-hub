/**
 * Ranking & scoring rules — pure functions, unit-tested.
 *
 * Tie-breaking is deterministic: score DESC, then earlier timestamp of reaching
 * the score ASC, then stable numeric id ASC. (Documented in docs/SCORING.md.)
 */

export interface RankedRow {
  id: number;
  score: number;
  /** earliest accepted_at of a valid event for this entity (ms). Null for zero-score entities. */
  reachedAt: number | null;
  [k: string]: unknown;
}

/**
 * Assign competition ranks (1,2,2,4 style) after sorting deterministically.
 * Input is sorted by: score desc, reachedAt (null last) asc, id asc.
 */
export function rankRows<T extends RankedRow>(rows: T[]): (T & { rank: number })[] {
  const sorted = [...rows].sort((a, b) => {
    if (b.score !== a.score) return b.score - a.score;
    const at = a.reachedAt ?? Number.MAX_SAFE_INTEGER;
    const bt = b.reachedAt ?? Number.MAX_SAFE_INTEGER;
    if (at !== bt) return at - bt;
    return a.id - b.id;
  });
  let lastScore: number | null = null;
  let lastRank = 0;
  return sorted.map((row, i) => {
    let rank: number;
    if (lastScore !== null && row.score === lastScore) {
      rank = lastRank;
    } else {
      rank = i + 1;
      lastRank = rank;
      lastScore = row.score;
    }
    return { ...row, rank };
  });
}

/**
 * Score prominence for map markers. Returns a multiplier in [1, 2.5] that grows
 * logarithmically with score and is capped so high-scoring locations never
 * obscure the map. Zero-score locations get 1.
 */
export function prominence(score: number): number {
  if (!Number.isFinite(score) || score <= 0) return 1;
  const v = 1 + Math.log10(1 + score) * 0.75;
  return Math.min(2.5, Math.round(v * 100) / 100);
}

/**
 * Build a score color bucket (0..5) for the map scale:
 * 0 = zero score (still visible), 5 = highest active score.
 * Uses quantile-free log buckets so a single whale doesn't black out the map.
 */
export function scoreBucket(score: number, maxScore: number): number {
  if (!score || score <= 0) return 0;
  if (!maxScore || maxScore <= 0) return 1;
  const ratio = Math.log1p(score) / Math.log1p(maxScore);
  return Math.max(1, Math.min(5, Math.ceil(ratio * 5)));
}

/** Team attribution rule: the team recorded on the event at acceptance time is immutable. */
export function attributeTeam(activeMembershipTeamId: number | null | undefined): number | null {
  return typeof activeMembershipTeamId === 'number' && activeMembershipTeamId > 0 ? activeMembershipTeamId : null;
}

/**
 * Challenge scoring: count only events accepted inside [startsAt, endsAt).
 * This function filters an in-memory event list (used in unit tests & docs).
 */
export function challengeScore(
  events: { acceptedAt: number }[],
  startsAt: number,
  endsAt: number,
): number {
  return events.filter((e) => e.acceptedAt >= startsAt && e.acceptedAt < endsAt).length;
}
