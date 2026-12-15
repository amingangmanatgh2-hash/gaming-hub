/**
 * Rebuild materialized aggregates (city_stats, country_stats, user_stats, team_stats)
 * from the immutable participation_events ledger. Used by scripts/reconcile.mjs
 * and by admin tooling to verify/repair discrepancies.
 */
import type { D1Database } from '../db/adapter.ts';
import { COOLDOWN_MS } from '../../../../packages/shared/constants.ts';

export interface ReconcileReport {
  checkedAt: number;
  city: { mismatches: number; repaired: number };
  country: { mismatches: number; repaired: number };
  user: { mismatches: number; repaired: number };
  team: { mismatches: number; repaired: number };
  ledgerEvents: number;
}

function same(a: number | null | undefined, b: number | null | undefined): boolean {
  return (a ?? 0) === (b ?? 0);
}

export async function reconcile(db: D1Database, opts: { repair?: boolean; nowMs?: number } = {}): Promise<ReconcileReport> {
  const repair = opts.repair === true;
  const nowMs = opts.nowMs ?? Date.now();
  const report: ReconcileReport = {
    checkedAt: nowMs,
    city: { mismatches: 0, repaired: 0 },
    country: { mismatches: 0, repaired: 0 },
    user: { mismatches: 0, repaired: 0 },
    team: { mismatches: 0, repaired: 0 },
    ledgerEvents: 0,
  };
  const ledger = await db.prepare(`SELECT COUNT(*) AS c FROM participation_events`).first<{ c: number }>();
  report.ledgerEvents = ledger?.c ?? 0;

  // ---- city ----
  const cityRows = await db.prepare(
    `SELECT c.id AS id, COALESCE((SELECT COUNT(*) FROM participation_events e WHERE e.city_id = c.id), 0) AS expected,
            COALESCE((SELECT MAX(accepted_at) FROM participation_events e WHERE e.city_id = c.id), NULL) AS last_at,
            cs.score AS actual, cs.last_event_at AS actual_last
       FROM cities c LEFT JOIN city_stats cs ON cs.city_id = c.id`
  ).all<{ id: number; expected: number; last_at: number | null; actual: number | null; actual_last: number | null }>();
  const cityFixes: unknown[] = [];
  for (const r of cityRows.results) {
    if (!same(r.expected, r.actual) || !same(r.last_at, r.actual_last)) {
      report.city.mismatches++;
      if (repair) {
        cityFixes.push(db.prepare(
          `INSERT INTO city_stats (city_id, score, last_event_at, updated_at) VALUES (?, ?, ?, ?)
           ON CONFLICT(city_id) DO UPDATE SET score = excluded.score, last_event_at = excluded.last_event_at, updated_at = excluded.updated_at`
        ).bind(r.id, r.expected, r.last_at, nowMs));
      }
    }
  }
  if (repair && cityFixes.length) { await db.batch(cityFixes as never[]); report.city.repaired = cityFixes.length; }

  // ---- country ----
  const countryRows = await db.prepare(
    `SELECT c.id AS id, COALESCE((SELECT COUNT(*) FROM participation_events e WHERE e.country_id = c.id), 0) AS expected,
            COALESCE((SELECT MAX(accepted_at) FROM participation_events e WHERE e.country_id = c.id), NULL) AS last_at,
            cs.score AS actual, cs.last_event_at AS actual_last
       FROM countries c LEFT JOIN country_stats cs ON cs.country_id = c.id`
  ).all<{ id: number; expected: number; last_at: number | null; actual: number | null; actual_last: number | null }>();
  const countryFixes: unknown[] = [];
  for (const r of countryRows.results) {
    if (!same(r.expected, r.actual) || !same(r.last_at, r.actual_last)) {
      report.country.mismatches++;
      if (repair) {
        countryFixes.push(db.prepare(
          `INSERT INTO country_stats (country_id, score, last_event_at, updated_at) VALUES (?, ?, ?, ?)
           ON CONFLICT(country_id) DO UPDATE SET score = excluded.score, last_event_at = excluded.last_event_at, updated_at = excluded.updated_at`
        ).bind(r.id, r.expected, r.last_at, nowMs));
      }
    }
  }
  if (repair && countryFixes.length) { await db.batch(countryFixes as never[]); report.country.repaired = countryFixes.length; }

  // ---- user ----
  const userRows = await db.prepare(
    `SELECT u.id AS id, COALESCE((SELECT COUNT(*) FROM participation_events e WHERE e.user_id = u.id AND e.actor_kind='user'), 0) AS expected,
            COALESCE((SELECT MAX(accepted_at) FROM participation_events e WHERE e.user_id = u.id AND e.actor_kind='user'), NULL) AS last_at,
            us.score AS actual, us.last_event_at AS actual_last
       FROM users u LEFT JOIN user_stats us ON us.user_id = u.id`
  ).all<{ id: number; expected: number; last_at: number | null; actual: number | null; actual_last: number | null }>();
  const userFixes: unknown[] = [];
  for (const r of userRows.results) {
    if (!same(r.expected, r.actual) || !same(r.last_at, r.actual_last)) {
      report.user.mismatches++;
      if (repair) {
        userFixes.push(db.prepare(
          `INSERT INTO user_stats (user_id, score, last_event_at, updated_at) VALUES (?, ?, ?, ?)
           ON CONFLICT(user_id) DO UPDATE SET score = excluded.score, last_event_at = excluded.last_event_at, updated_at = excluded.updated_at`
        ).bind(r.id, r.expected, r.last_at, nowMs));
      }
    }
  }
  if (repair && userFixes.length) { await db.batch(userFixes as never[]); report.user.repaired = userFixes.length; }

  // ---- team ----
  const teamRows = await db.prepare(
    `SELECT t.id AS id, COALESCE((SELECT COUNT(*) FROM participation_events e WHERE e.team_id = t.id), 0) AS expected,
            COALESCE((SELECT MAX(accepted_at) FROM participation_events e WHERE e.team_id = t.id), NULL) AS last_at,
            ts.score AS actual, ts.last_event_at AS actual_last
       FROM teams t LEFT JOIN team_stats ts ON ts.team_id = t.id`
  ).all<{ id: number; expected: number; last_at: number | null; actual: number | null; actual_last: number | null }>();
  const teamFixes: unknown[] = [];
  for (const r of teamRows.results) {
    if (!same(r.expected, r.actual) || !same(r.last_at, r.actual_last)) {
      report.team.mismatches++;
      if (repair) {
        teamFixes.push(db.prepare(
          `INSERT INTO team_stats (team_id, score, last_event_at, updated_at) VALUES (?, ?, ?, ?)
           ON CONFLICT(team_id) DO UPDATE SET score = excluded.score, last_event_at = excluded.last_event_at, updated_at = excluded.updated_at`
        ).bind(r.id, r.expected, r.last_at, nowMs));
      }
    }
  }
  if (repair && teamFixes.length) { await db.batch(teamFixes as never[]); report.team.repaired = teamFixes.length; }

  return report;
}

export const COOLDOWN_CONSTANT_MS = COOLDOWN_MS;
