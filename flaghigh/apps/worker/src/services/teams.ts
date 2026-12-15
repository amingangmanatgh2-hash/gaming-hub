/**
 * Team service: creation, invitations, membership lifecycle, ownership transfer.
 * A user may have only ONE active membership at a time (DB partial unique index).
 * Team score attribution lives on immutable events — membership changes never move points.
 */
import type { D1Database } from '../db/adapter.ts';
import { AppError } from '../../../../packages/shared/errors.ts';
import { INVITATION_TTL_MS } from '../../../../packages/shared/constants.ts';
import { randomHex, sha256Hex, slugify } from '../../../../packages/shared/ids.ts';
import { auditLog } from './auth.ts';

export interface TeamRow {
  id: number; slug: string; name: string; description: string; owner_id: number;
  home_city_id: number | null; status: string; created_at: number; updated_at: number;
  logo_upload_id: number | null;
}

export async function getTeamBySlug(db: D1Database, slug: string) {
  const team = await db.prepare(
    `SELECT t.*, COALESCE(ts.score, 0) AS score, ts.last_event_at,
            (SELECT COUNT(*) FROM team_memberships m WHERE m.team_id = t.id AND m.left_at IS NULL) AS member_count,
            (SELECT c.name FROM cities c WHERE c.id = t.home_city_id) AS home_city_name,
            (SELECT c.slug FROM cities c WHERE c.id = t.home_city_id) AS home_city_slug,
            (SELECT object_key FROM uploads WHERE id = t.logo_upload_id AND status = 'approved') AS logo_key
       FROM teams t LEFT JOIN team_stats ts ON ts.team_id = t.id WHERE t.slug = ?`
  ).bind(slug).first<Record<string, unknown>>();
  if (!team) return null;
  const members = await db.prepare(
    `SELECT m.user_id, m.role, m.joined_at, u.username, COALESCE(NULLIF(u.display_name, ''), u.username) AS display_name,
            COALESCE(us.score, 0) AS score,
            (SELECT object_key FROM uploads WHERE id = u.avatar_upload_id AND status = 'approved') AS avatar_key
       FROM team_memberships m JOIN users u ON u.id = m.user_id LEFT JOIN user_stats us ON us.user_id = u.id
      WHERE m.team_id = ? AND m.left_at IS NULL ORDER BY CASE m.role WHEN 'owner' THEN 0 WHEN 'admin' THEN 1 ELSE 2 END, m.joined_at ASC`
  ).bind(team.id).all<Record<string, unknown>>();
  const history = await db.prepare(
    `SELECT m.user_id, m.role, m.joined_at, m.left_at, u.username
       FROM team_memberships m JOIN users u ON u.id = m.user_id WHERE m.team_id = ? ORDER BY m.joined_at DESC LIMIT 40`
  ).bind(team.id).all<Record<string, unknown>>();
  const rank = await db.prepare(
    `SELECT COUNT(*) + 1 AS rank FROM (
       SELECT t.id, COALESCE(ts.score, 0) AS score, ts.last_event_at AS reached FROM teams t LEFT JOIN team_stats ts ON ts.team_id = t.id WHERE t.status <> 'suspended'
     ) x WHERE x.score > ? OR (x.score = ? AND (x.reached IS NOT NULL AND (? IS NULL OR x.reached < ?) OR (x.reached = ? AND x.id < ?)))`
  ).bind(team.score, team.score, team.last_event_at, team.last_event_at, team.last_event_at, team.id).first<{ rank: number }>();
  const challenges = await db.prepare(
    `SELECT ch.slug, ch.title, ch.kind, ch.status, ch.starts_at, ch.ends_at FROM challenges ch
      JOIN challenge_participants cp ON cp.challenge_id = ch.id AND cp.entity_kind = 'team' AND cp.entity_id = ?
      WHERE ch.status IN ('active','upcoming') ORDER BY ch.starts_at ASC LIMIT 10`
  ).bind(team.id).all<Record<string, unknown>>();
  const recent = await db.prepare(
    `SELECT e.accepted_at, u.username, c.slug AS city_slug, c.name AS city_name
       FROM participation_events e JOIN users u ON u.id = e.user_id JOIN cities c ON c.id = e.city_id
      WHERE e.team_id = ? ORDER BY e.accepted_at DESC LIMIT 12`
  ).bind(team.id).all<Record<string, unknown>>();
  return { ...team, rank: rank?.rank ?? null, members: members.results, history: history.results, challenges: challenges.results, recent: recent.results };
}

export async function createTeam(
  db: D1Database,
  input: { ownerId: number; name: string; slug?: string; description?: string; homeCitySlug?: string | null; nowMs: number },
): Promise<TeamRow> {
  const owner = await db.prepare(`SELECT id, status FROM users WHERE id = ?`).bind(input.ownerId).first<{ id: number; status: string }>();
  if (!owner || owner.status !== 'active') throw new AppError(403, 'forbidden', 'Account is not active');
  const active = await db.prepare(`SELECT 1 AS x FROM team_memberships WHERE user_id = ? AND left_at IS NULL`).bind(input.ownerId).first();
  if (active) throw new AppError(409, 'already_in_team', 'Leave your current team before creating a new one');
  const count = await db.prepare(`SELECT COUNT(*) AS c FROM team_memberships WHERE user_id = ?`).bind(input.ownerId).first<{ c: number }>();
  if ((count?.c ?? 0) >= 5) throw new AppError(403, 'team_limit', 'You have reached the maximum number of teams you can create');

  let slug = input.slug ? slugify(input.slug) : slugify(input.name);
  if (!slug || slug.length < 2) slug = `team-${randomHex(3)}`;
  const existing = await db.prepare(`SELECT 1 AS x FROM teams WHERE slug = ?`).bind(slug).first();
  if (existing) {
    if (input.slug) throw new AppError(409, 'slug_taken', 'This team slug is already taken');
    slug = `${slug}-${randomHex(2)}`;
  }
  let homeCityId: number | null = null;
  if (input.homeCitySlug) {
    const city = await db.prepare(`SELECT id FROM cities WHERE slug = ? AND enabled = 1`).bind(input.homeCitySlug).first<{ id: number }>();
    if (!city) throw new AppError(400, 'validation_error', 'Unknown home city');
    homeCityId = city.id;
  }
  const nowMs = input.nowMs;
  const results = await db.batch([
    db.prepare(
      `INSERT INTO teams (slug, name, description, home_city_id, owner_id, status, created_at, updated_at)
       VALUES (?, ?, ?, ?, ?, 'active', ?, ?)`
    ).bind(slug, input.name, (input.description || '').slice(0, 300), homeCityId, input.ownerId, nowMs, nowMs),
    db.prepare(
      `INSERT INTO team_memberships (team_id, user_id, role, joined_at)
       SELECT id, ?, 'owner', ? FROM teams WHERE slug = ?`
    ).bind(input.ownerId, nowMs, slug),
  ]);
  const team = await db.prepare(`SELECT * FROM teams WHERE slug = ?`).bind(slug).first<TeamRow>();
  if (!team) throw new AppError(500, 'server_error', 'Could not create team');
  await auditLog(db, { actorId: input.ownerId, action: 'team.create', targetKind: 'team', targetId: String(team.id), nowMs, meta: { slug } });
  return team;
}

export async function requireTeamRole(db: D1Database, userId: number, teamId: number, minRole: 'member' | 'admin' | 'owner'): Promise<string> {
  const m = await db.prepare(
    `SELECT role FROM team_memberships WHERE team_id = ? AND user_id = ? AND left_at IS NULL`
  ).bind(teamId, userId).first<{ role: string }>();
  if (!m) throw new AppError(403, 'forbidden', 'You are not a member of this team');
  const order = { member: 1, admin: 2, owner: 3 };
  if ((order[m.role as keyof typeof order] ?? 0) < order[minRole]) throw new AppError(403, 'forbidden', 'Insufficient team role');
  return m.role;
}

export async function inviteToTeam(
  db: D1Database,
  input: { teamId: number; invitedById: number; username: string; role?: 'admin' | 'member'; nowMs: number },
): Promise<{ invitationId: number; token: string; expiresAt: number; username: string }> {
  const role = input.role ?? 'member';
  await requireTeamRole(db, input.invitedById, input.teamId, 'admin');
  const target = await db.prepare(`SELECT id, username, status FROM users WHERE username = ?`).bind(input.username.toLowerCase()).first<{ id: number; username: string; status: string }>();
  if (!target || target.status !== 'active') throw new AppError(404, 'not_found', 'User not found');
  if (target.id === input.invitedById) throw new AppError(400, 'validation_error', 'You cannot invite yourself');
  const inTeam = await db.prepare(`SELECT team_id FROM team_memberships WHERE user_id = ? AND left_at IS NULL`).bind(target.id).first<{ team_id: number }>();
  if (inTeam) throw new AppError(409, 'already_in_team', 'This user is already in a team');
  const pending = await db.prepare(
    `SELECT 1 AS x FROM team_invitations WHERE team_id = ? AND invited_user_id = ? AND accepted_at IS NULL AND rejected_at IS NULL AND revoked_at IS NULL AND expires_at > ?`
  ).bind(input.teamId, target.id, input.nowMs).first();
  if (pending) throw new AppError(409, 'invitation_pending', 'An invitation is already pending');
  const pendingCount = await db.prepare(
    `SELECT COUNT(*) AS c FROM team_invitations WHERE team_id = ? AND accepted_at IS NULL AND rejected_at IS NULL AND revoked_at IS NULL AND expires_at > ?`
  ).bind(input.teamId, input.nowMs).first<{ c: number }>();
  if ((pendingCount?.c ?? 0) >= 50) throw new AppError(429, 'rate_limited', 'Too many pending invitations');

  const token = randomHex(24);
  const tokenHash = await sha256Hex(`invite:${token}`);
  const expiresAt = input.nowMs + INVITATION_TTL_MS;
  const res = await db.prepare(
    `INSERT INTO team_invitations (team_id, invited_user_id, invited_by, token_hash, role, created_at, expires_at)
     VALUES (?, ?, ?, ?, ?, ?, ?) RETURNING id`
  ).bind(input.teamId, target.id, input.invitedById, tokenHash, role, input.nowMs, expiresAt).first<{ id: number }>();
  if (!res) throw new AppError(500, 'server_error', 'Could not create invitation');
  await auditLog(db, { actorId: input.invitedById, action: 'team.invite', targetKind: 'user', targetId: String(target.id), nowMs: input.nowMs, meta: { teamId: input.teamId, role } });
  return { invitationId: res.id, token, expiresAt, username: target.username };
}

export async function acceptInvitation(db: D1Database, input: { token: string; userId: number; nowMs: number }) {
  const tokenHash = await sha256Hex(`invite:${input.token}`);
  const inv = await db.prepare(
    `SELECT * FROM team_invitations WHERE token_hash = ?`
  ).bind(tokenHash).first<{ id: number; team_id: number; invited_user_id: number; role: string; expires_at: number; accepted_at: number | null; rejected_at: number | null; revoked_at: number | null }>();
  if (!inv) throw new AppError(404, 'not_found', 'Invitation not found');
  if (inv.invited_user_id !== input.userId) throw new AppError(403, 'forbidden', 'This invitation belongs to another account');
  if (inv.accepted_at != null) throw new AppError(409, 'invitation_used', 'This invitation was already accepted');
  if (inv.rejected_at != null || inv.revoked_at != null) throw new AppError(409, 'invitation_invalid', 'This invitation is no longer valid');
  if (inv.expires_at <= input.nowMs) throw new AppError(410, 'invitation_expired', 'This invitation has expired');
  const active = await db.prepare(`SELECT 1 AS x FROM team_memberships WHERE user_id = ? AND left_at IS NULL`).bind(input.userId).first();
  if (active) throw new AppError(409, 'already_in_team', 'Leave your current team first');
  try {
    await db.batch([
      db.prepare(`UPDATE team_invitations SET accepted_at = ? WHERE id = ? AND accepted_at IS NULL AND rejected_at IS NULL AND revoked_at IS NULL`)
        .bind(input.nowMs, inv.id),
      db.prepare(`INSERT INTO team_memberships (team_id, user_id, role, joined_at, invited_by)
                  SELECT team_id, invited_user_id, role, ?, invited_by FROM team_invitations WHERE token_hash = ? AND accepted_at IS NOT NULL`)
        .bind(input.nowMs, tokenHash),
    ]);
  } catch (err) {
    if (String(err).includes('UNIQUE')) throw new AppError(409, 'already_in_team', 'You are already in a team');
    throw err;
  }
  const team = await db.prepare(`SELECT slug, name FROM teams WHERE id = ?`).bind(inv.team_id).first<{ slug: string; name: string }>();
  return { teamSlug: team?.slug ?? '', teamName: team?.name ?? '' };
}

export async function rejectInvitation(db: D1Database, input: { token: string; userId: number; nowMs: number }) {
  const tokenHash = await sha256Hex(`invite:${input.token}`);
  const inv = await db.prepare(`SELECT id, invited_user_id, accepted_at, rejected_at, revoked_at FROM team_invitations WHERE token_hash = ?`)
    .bind(tokenHash).first<{ id: number; invited_user_id: number; accepted_at: number | null; rejected_at: number | null; revoked_at: number | null }>();
  if (!inv) throw new AppError(404, 'not_found', 'Invitation not found');
  if (inv.invited_user_id !== input.userId) throw new AppError(403, 'forbidden', 'This invitation belongs to another account');
  if (inv.accepted_at != null) throw new AppError(409, 'invitation_used', 'Already accepted');
  await db.prepare(`UPDATE team_invitations SET rejected_at = ? WHERE id = ? AND rejected_at IS NULL`).bind(input.nowMs, inv.id).run();
}

export async function revokeInvitation(db: D1Database, input: { invitationId: number; actorId: number; nowMs: number }) {
  const inv = await db.prepare(`SELECT team_id FROM team_invitations WHERE id = ?`).bind(input.invitationId).first<{ team_id: number }>();
  if (!inv) throw new AppError(404, 'not_found', 'Invitation not found');
  await requireTeamRole(db, input.actorId, inv.team_id, 'admin');
  await db.prepare(`UPDATE team_invitations SET revoked_at = ? WHERE id = ? AND revoked_at IS NULL AND accepted_at IS NULL`).bind(input.nowMs, input.invitationId).run();
}

export async function leaveTeam(db: D1Database, input: { teamId: number; userId: number; nowMs: number }) {
  const membership = await db.prepare(
    `SELECT id, role FROM team_memberships WHERE team_id = ? AND user_id = ? AND left_at IS NULL`
  ).bind(input.teamId, input.userId).first<{ id: number; role: string }>();
  if (!membership) throw new AppError(404, 'not_found', 'You are not a member of this team');
  if (membership.role === 'owner') {
    const others = await db.prepare(
      `SELECT COUNT(*) AS c FROM team_memberships WHERE team_id = ? AND left_at IS NULL AND user_id <> ?`
    ).bind(input.teamId, input.userId).first<{ c: number }>();
    if ((others?.c ?? 0) > 0) throw new AppError(409, 'owner_must_transfer', 'Transfer ownership before leaving the team');
    // sole member leaves: archive team
    await db.batch([
      db.prepare(`UPDATE team_memberships SET left_at = ? WHERE id = ?`).bind(input.nowMs, membership.id),
      db.prepare(`UPDATE teams SET status = 'archived', updated_at = ? WHERE id = ?`).bind(input.nowMs, input.teamId),
    ]);
    return;
  }
  await db.prepare(`UPDATE team_memberships SET left_at = ? WHERE id = ?`).bind(input.nowMs, membership.id).run();
}

export async function removeMember(db: D1Database, input: { teamId: number; actorId: number; targetUsername: string; nowMs: number }) {
  const actorRole = await requireTeamRole(db, input.actorId, input.teamId, 'admin');
  const target = await db.prepare(
    `SELECT m.id, m.user_id, m.role FROM team_memberships m JOIN users u ON u.id = m.user_id
      WHERE m.team_id = ? AND u.username = ? AND m.left_at IS NULL`
  ).bind(input.teamId, input.targetUsername.toLowerCase()).first<{ id: number; user_id: number; role: string }>();
  if (!target) throw new AppError(404, 'not_found', 'Member not found');
  if (target.role === 'owner') throw new AppError(403, 'forbidden', 'The owner cannot be removed');
  if (target.user_id === input.actorId) throw new AppError(400, 'validation_error', 'Use leave instead of removing yourself');
  if (actorRole === 'admin' && target.role === 'admin' && input.actorId !== target.user_id) {
    // admins may remove other admins only if they are owner
    const me = await db.prepare(`SELECT role FROM team_memberships WHERE team_id = ? AND user_id = ? AND left_at IS NULL`).bind(input.teamId, input.actorId).first<{ role: string }>();
    if (me?.role !== 'owner') throw new AppError(403, 'forbidden', 'Only the owner can remove admins');
  }
  await db.prepare(`UPDATE team_memberships SET left_at = ? WHERE id = ?`).bind(input.nowMs, target.id).run();
  await auditLog(db, { actorId: input.actorId, action: 'team.remove_member', targetKind: 'user', targetId: String(target.user_id), nowMs: input.nowMs, meta: { teamId: input.teamId } });
}

export async function setMemberRole(db: D1Database, input: { teamId: number; actorId: number; targetUsername: string; role: 'admin' | 'member'; nowMs: number }) {
  await requireTeamRole(db, input.actorId, input.teamId, 'owner');
  const target = await db.prepare(
    `SELECT m.id, m.user_id, m.role FROM team_memberships m JOIN users u ON u.id = m.user_id
      WHERE m.team_id = ? AND u.username = ? AND m.left_at IS NULL`
  ).bind(input.teamId, input.targetUsername.toLowerCase()).first<{ id: number; user_id: number; role: string }>();
  if (!target) throw new AppError(404, 'not_found', 'Member not found');
  if (target.role === 'owner') throw new AppError(403, 'forbidden', 'Cannot change the owner role');
  await db.prepare(`UPDATE team_memberships SET role = ? WHERE id = ?`).bind(input.role, target.id).run();
  await auditLog(db, { actorId: input.actorId, action: 'team.set_role', targetKind: 'user', targetId: String(target.user_id), nowMs: input.nowMs, meta: { teamId: input.teamId, role: input.role } });
}

export async function transferOwnership(db: D1Database, input: { teamId: number; actorId: number; targetUsername: string; nowMs: number }) {
  const owner = await db.prepare(`SELECT owner_id FROM teams WHERE id = ?`).bind(input.teamId).first<{ owner_id: number }>();
  if (!owner) throw new AppError(404, 'not_found', 'Team not found');
  if (owner.owner_id !== input.actorId) throw new AppError(403, 'forbidden', 'Only the owner can transfer ownership');
  const target = await db.prepare(
    `SELECT m.id, m.user_id FROM team_memberships m JOIN users u ON u.id = m.user_id
      WHERE m.team_id = ? AND u.username = ? AND m.left_at IS NULL`
  ).bind(input.teamId, input.targetUsername.toLowerCase()).first<{ id: number; user_id: number }>();
  if (!target) throw new AppError(404, 'not_found', 'Target member not found');
  if (target.user_id === input.actorId) throw new AppError(400, 'validation_error', 'You already own this team');
  await db.batch([
    db.prepare(`UPDATE team_memberships SET role = 'admin' WHERE team_id = ? AND user_id = ? AND left_at IS NULL`).bind(input.teamId, input.actorId),
    db.prepare(`UPDATE team_memberships SET role = 'owner' WHERE id = ?`).bind(target.id),
    db.prepare(`UPDATE teams SET owner_id = ?, updated_at = ? WHERE id = ?`).bind(target.user_id, input.nowMs, input.teamId),
  ]);
  await auditLog(db, { actorId: input.actorId, action: 'team.transfer_ownership', targetKind: 'user', targetId: String(target.user_id), nowMs: input.nowMs, meta: { teamId: input.teamId } });
}

export async function updateTeam(db: D1Database, input: {
  teamId: number; actorId: number; nowMs: number;
  description?: string; homeCitySlug?: string | null; logoUploadId?: number | null;
}) {
  await requireTeamRole(db, input.actorId, input.teamId, 'admin');
  const sets: string[] = []; const params: unknown[] = [];
  if (input.description !== undefined) { sets.push('description = ?'); params.push(input.description.slice(0, 300)); }
  if (input.homeCitySlug !== undefined) {
    let cityId: number | null = null;
    if (input.homeCitySlug) {
      const city = await db.prepare(`SELECT id FROM cities WHERE slug = ? AND enabled = 1`).bind(input.homeCitySlug).first<{ id: number }>();
      if (!city) throw new AppError(400, 'validation_error', 'Unknown home city');
      cityId = city.id;
    }
    sets.push('home_city_id = ?'); params.push(cityId);
  }
  if (input.logoUploadId !== undefined) {
    if (input.logoUploadId != null) {
      const up = await db.prepare(`SELECT id, owner_id, status, kind FROM uploads WHERE id = ?`).bind(input.logoUploadId).first<{ id: number; owner_id: number; status: string; kind: string }>();
      if (!up || up.status !== 'approved' || up.kind !== 'team_logo') throw new AppError(400, 'validation_error', 'Invalid logo upload');
      if (up.owner_id !== input.actorId) throw new AppError(403, 'forbidden', 'You can only use your own uploads');
    }
    sets.push('logo_upload_id = ?'); params.push(input.logoUploadId);
  }
  if (!sets.length) return;
  sets.push('updated_at = ?'); params.push(input.nowMs, input.teamId);
  await db.prepare(`UPDATE teams SET ${sets.join(', ')} WHERE id = ?`).bind(...params).run();
}

export async function listUserInvitations(db: D1Database, userId: number, nowMs: number) {
  const rows = await db.prepare(
    `SELECT i.id, i.role, i.created_at, i.expires_at, t.slug AS team_slug, t.name AS team_name
       FROM team_invitations i JOIN teams t ON t.id = i.team_id
      WHERE i.invited_user_id = ? AND i.accepted_at IS NULL AND i.rejected_at IS NULL AND i.revoked_at IS NULL AND i.expires_at > ?
      ORDER BY i.created_at DESC`
  ).bind(userId, nowMs).all<Record<string, unknown>>();
  return rows.results;
}

export async function currentMembership(db: D1Database, userId: number) {
  return db.prepare(
    `SELECT t.id, t.slug, t.name, m.role, m.joined_at FROM team_memberships m JOIN teams t ON t.id = m.team_id
      WHERE m.user_id = ? AND m.left_at IS NULL`
  ).bind(userId).first<{ id: number; slug: string; name: string; role: string; joined_at: number }>();
}

/** Active membership team id for event attribution (single row by DB invariant). */
export async function activeMembershipTeamId(db: D1Database, userId: number): Promise<number | null> {
  const row = await db.prepare(
    `SELECT tm.team_id FROM team_memberships tm JOIN teams t ON t.id = tm.team_id WHERE tm.user_id = ? AND tm.left_at IS NULL AND t.status = 'active'`
  ).bind(userId).first<{ team_id: number }>();
  return row?.team_id ?? null;
}
