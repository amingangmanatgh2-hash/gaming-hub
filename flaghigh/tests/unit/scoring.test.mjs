import { test } from 'node:test';
import assert from 'node:assert/strict';
import {
  evaluateCooldown, cooldownFor, utcDayHour, computeEligibleBadges, challengePhase,
} from '../../apps/worker/src/domain/participation-rules.ts';
import { rankRows, prominence, scoreBucket, attributeTeam, challengeScore } from '../../apps/worker/src/domain/ranking.ts';
import { COOLDOWN_MS, ANON_COOLDOWN_MS } from '../../packages/shared/constants.ts';
import { nextEligibleAt, remainingSeconds, isEligible, inWindow, cooldownBucket } from '../../packages/shared/domain/time.ts';

test('cooldown: exactly 4 hours in ms', () => {
  assert.equal(COOLDOWN_MS, 14_400_000);
  assert.equal(ANON_COOLDOWN_MS, 43_200_000);
});

test('cooldown: first event is always eligible', () => {
  const c = evaluateCooldown(1_000_000, null);
  assert.equal(c.eligible, true);
  assert.equal(c.nextEligibleAt, null);
  assert.equal(c.remainingSeconds, 0);
});

test('cooldown: 1ms before the 4h boundary is rejected; at the boundary is eligible', () => {
  const t0 = 1_700_000_000_000;
  const before = evaluateCooldown(t0 + COOLDOWN_MS - 1, t0);
  assert.equal(before.eligible, false);
  assert.equal(before.nextEligibleAt, t0 + COOLDOWN_MS);
  assert.equal(before.remainingSeconds, 1);
  const at = evaluateCooldown(t0 + COOLDOWN_MS, t0);
  assert.equal(at.eligible, true);
  assert.equal(at.remainingSeconds, 0);
});

test('cooldown: UTC boundary — crossing midnight does not reset the window', () => {
  // 23:30 UTC on 2024-01-01 -> next eligible 03:30 UTC on 2024-01-02
  const t0 = Date.UTC(2024, 0, 1, 23, 30, 0);
  const at2330NextDay = Date.UTC(2024, 0, 2, 2, 0, 0); // 2.5h later, new UTC day
  const c = evaluateCooldown(at2330NextDay, t0);
  assert.equal(c.eligible, false);
  assert.equal(c.nextEligibleAt, Date.UTC(2024, 0, 2, 3, 30, 0));
  assert.equal(c.remainingSeconds, 5400);
});

test('cooldown: DST does not affect UTC arithmetic', () => {
  // Europe DST transition 2024-03-31 01:00 UTC; 4h is always 14,400,000 ms.
  const t0 = Date.UTC(2024, 2, 31, 0, 0, 0);
  assert.equal(nextEligibleAt(t0, COOLDOWN_MS), Date.UTC(2024, 2, 31, 4, 0, 0));
  assert.equal(isEligible(t0 + COOLDOWN_MS - 1, t0, COOLDOWN_MS), false);
  assert.equal(isEligible(t0 + COOLDOWN_MS, t0, COOLDOWN_MS), true);
});

test('cooldown: remainingSeconds never negative and rounds up', () => {
  assert.equal(remainingSeconds(1000, 500), 0);
  assert.equal(remainingSeconds(1000, 1501), 1);
  assert.equal(remainingSeconds(1000, 2000), 1);
});

test('anonymous cooldown differs from registered cooldown', () => {
  assert.equal(cooldownFor('user'), COOLDOWN_MS);
  assert.equal(cooldownFor('anonymous'), ANON_COOLDOWN_MS);
  const t0 = 1_700_000_000_000;
  const c = evaluateCooldown(t0 + COOLDOWN_MS, t0, cooldownFor('anonymous'));
  assert.equal(c.eligible, false);
});

test('utcDayHour returns UTC YYYY-MM-DD and hour', () => {
  const ms = Date.UTC(2025, 0, 9, 5, 59, 59);
  assert.deepEqual(utcDayHour(ms), { day: '2025-01-09', hour: 5 });
});

test('cooldownBucket: two eligible events are always in different 4h UTC buckets', () => {
  const t0 = Date.UTC(2025, 4, 1, 1, 0, 0);
  assert.notEqual(cooldownBucket(t0 + COOLDOWN_MS, COOLDOWN_MS), cooldownBucket(t0, COOLDOWN_MS));
  assert.equal(cooldownBucket(t0 + COOLDOWN_MS, COOLDOWN_MS) - cooldownBucket(t0, COOLDOWN_MS), 1);
});

test('ranking: deterministic tie-break by reachedAt then id', () => {
  const rows = [
    { id: 3, score: 5, reachedAt: 200 },
    { id: 1, score: 5, reachedAt: 100 },
    { id: 2, score: 9, reachedAt: 300 },
    { id: 4, score: 0, reachedAt: null },
    { id: 5, score: 0, reachedAt: null },
  ];
  const ranked = rankRows(rows);
  assert.deepEqual(ranked.map((r) => r.id), [2, 1, 3, 4, 5]);
  // scores are 9, 5, 5, 0, 0 — competition ranking gives ties the same rank
  assert.deepEqual(ranked.map((r) => r.rank), [1, 2, 2, 4, 4]);
});

test('ranking: competition ranking ties (1,1,3)', () => {
  const rows = [
    { id: 1, score: 10, reachedAt: 100 },
    { id: 2, score: 10, reachedAt: 100 },
    { id: 3, score: 4, reachedAt: 50 },
  ];
  const ranked = rankRows(rows);
  assert.deepEqual(ranked.map((r) => r.rank), [1, 1, 3]);
});

test('ranking: zero-score rows are still ranked', () => {
  const ranked = rankRows([{ id: 1, score: 0, reachedAt: null }, { id: 2, score: 0, reachedAt: null }]);
  assert.equal(ranked.length, 2);
  assert.equal(ranked[0].rank, 1);
  assert.equal(ranked[1].rank, 1);
});

test('map prominence grows logarithmically and is capped at 2.5', () => {
  assert.equal(prominence(0), 1);
  assert.equal(prominence(-5), 1);
  assert.ok(prominence(1) > 1);
  assert.ok(prominence(1000) > prominence(10));
  assert.equal(prominence(1e12), 2.5);
});

test('map score buckets: zero score is bucket 0, max is bucket 5', () => {
  assert.equal(scoreBucket(0, 100), 0);
  assert.equal(scoreBucket(100, 100), 5);
  assert.ok(scoreBucket(5, 100) >= 1 && scoreBucket(5, 100) <= 5);
});

test('team attribution cannot be forged from an invalid id', () => {
  assert.equal(attributeTeam(null), null);
  assert.equal(attributeTeam(undefined), null);
  assert.equal(attributeTeam(0), null);
  assert.equal(attributeTeam(-1), null);
  assert.equal(attributeTeam(7), 7);
});

test('challenge window is inclusive start, exclusive end', () => {
  const start = 1000, end = 2000;
  assert.equal(inWindow(999, start, end), false);
  assert.equal(inWindow(1000, start, end), true);
  assert.equal(inWindow(1999, start, end), true);
  assert.equal(inWindow(2000, start, end), false);
  const events = [{ acceptedAt: 999 }, { acceptedAt: 1000 }, { acceptedAt: 1500 }, { acceptedAt: 2000 }, { acceptedAt: 2500 }];
  assert.equal(challengeScore(events, start, end), 2);
});

test('badges: objective eligibility rules; no event means no badge', () => {
  const base = { userScore: 0, hasEvent: false, eventTeamId: null, distinctCities: 0, userCreatedRank: 5000 };
  assert.deepEqual(computeEligibleBadges(base), []);
  assert.deepEqual(computeEligibleBadges({ ...base, hasEvent: true, userScore: 1 }), ['first_flag']);
  const many = computeEligibleBadges({ ...base, hasEvent: true, userScore: 12, eventTeamId: 3, distinctCities: 5, userCreatedRank: 42 });
  assert.deepEqual(many.sort(), ['city_supporter', 'early_pioneer', 'first_flag', 'global_explorer', 'team_player'].sort());
});

test('challenge phase from UTC timestamps', () => {
  assert.equal(challengePhase(50, 100, 200, 'active'), 'upcoming');
  assert.equal(challengePhase(100, 100, 200, 'active'), 'active');
  assert.equal(challengePhase(199, 100, 200, 'active'), 'active');
  assert.equal(challengePhase(200, 100, 200, 'active'), 'completed');
  assert.equal(challengePhase(150, 100, 200, 'completed'), 'completed');
  assert.equal(challengePhase(150, 100, 200, 'cancelled'), 'cancelled');
});
