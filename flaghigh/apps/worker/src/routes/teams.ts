/**
 * Team routes:
 *   POST   /api/v1/teams
 *   GET    /api/v1/teams/:slug
 *   PATCH  /api/v1/teams/:slug
 *   GET    /api/v1/teams/:slug/members
 *   POST   /api/v1/teams/:slug/invitations
 *   DELETE /api/v1/invitations/:id
 *   POST   /api/v1/invitations/:token/accept
 *   POST   /api/v1/invitations/:token/reject
 *   POST   /api/v1/teams/:slug/leave
 *   PATCH  /api/v1/teams/:slug/members
 */
import { Hono } from 'hono';
import type { AppBindings } from '../utils.ts';
import { resolveAuth, assertSameOriginAndCsrf, requireUser, dbOf } from '../middleware/context.ts';
import {
  teamCreateSchema, teamPatchSchema, teamInviteSchema, teamMemberPatchSchema,
} from '../../../../packages/shared/schemas.ts';
import { AppError } from '../../../../packages/shared/errors.ts';
import {
  getTeamBySlug, createTeam, inviteToTeam, acceptInvitation, rejectInvitation, revokeInvitation,
  leaveTeam, removeMember, setMemberRole, transferOwnership, updateTeam, currentMembership,
} from '../services/teams.ts';

export const teamRoutes = new Hono<AppBindings>();

teamRoutes.post('/teams', async (c) => {
  const auth = await resolveAuth(c);
  const user = requireUser(auth);
  assertSameOriginAndCsrf(c, auth);
  const body = teamCreateSchema.parse(await c.req.json().catch(() => ({})));
  const team = await createTeam(dbOf(c), {
    ownerId: user.id, name: body.name, slug: body.slug, description: body.description,
    homeCitySlug: body.homeCitySlug, nowMs: c.get('nowMs'),
  });
  return c.json({ ok: true, team: { id: team.id, slug: team.slug, name: team.name } }, 201);
});

teamRoutes.get('/teams/:slug', async (c) => {
  const team = await getTeamBySlug(dbOf(c), c.req.param('slug'));
  if (!team) throw new AppError(404, 'not_found', 'Team not found');
  return c.json(team);
});

teamRoutes.patch('/teams/:slug', async (c) => {
  const auth = await resolveAuth(c);
  const user = requireUser(auth);
  assertSameOriginAndCsrf(c, auth);
  const db = dbOf(c);
  const team = await db.prepare(`SELECT id FROM teams WHERE slug = ?`).bind(c.req.param('slug')).first<{ id: number }>();
  if (!team) throw new AppError(404, 'not_found', 'Team not found');
  const body = teamPatchSchema.parse(await c.req.json().catch(() => ({})));
  await updateTeam(db, {
    teamId: team.id, actorId: user.id, nowMs: c.get('nowMs'),
    description: body.description, homeCitySlug: body.homeCitySlug, logoUploadId: body.logoUploadId,
  });
  return c.json({ ok: true });
});

teamRoutes.get('/teams/:slug/members', async (c) => {
  const team = await getTeamBySlug(dbOf(c), c.req.param('slug'));
  if (!team) throw new AppError(404, 'not_found', 'Team not found');
  return c.json({ members: team.members, history: team.history });
});

teamRoutes.post('/teams/:slug/invitations', async (c) => {
  const auth = await resolveAuth(c);
  const user = requireUser(auth);
  assertSameOriginAndCsrf(c, auth);
  const db = dbOf(c);
  const team = await db.prepare(`SELECT id FROM teams WHERE slug = ?`).bind(c.req.param('slug')).first<{ id: number }>();
  if (!team) throw new AppError(404, 'not_found', 'Team not found');
  const body = teamInviteSchema.parse(await c.req.json().catch(() => ({})));
  const inv = await inviteToTeam(db, { teamId: team.id, invitedById: user.id, username: body.username, role: body.role, nowMs: c.get('nowMs') });
  return c.json({ ok: true, invitation: { id: inv.invitationId, token: inv.token, expiresAt: inv.expiresAt, username: inv.username } }, 201);
});

teamRoutes.delete('/invitations/:id', async (c) => {
  const auth = await resolveAuth(c);
  const user = requireUser(auth);
  assertSameOriginAndCsrf(c, auth);
  const id = Number(c.req.param('id'));
  if (!Number.isInteger(id) || id <= 0) throw new AppError(400, 'validation_error', 'Invalid invitation id');
  await revokeInvitation(dbOf(c), { invitationId: id, actorId: user.id, nowMs: c.get('nowMs') });
  return c.json({ ok: true });
});
// POST alias for revoke (DELETE with JSON body is awkward in browsers)
teamRoutes.post('/invitations/:id/revoke', async (c) => {
  const auth = await resolveAuth(c);
  const user = requireUser(auth);
  assertSameOriginAndCsrf(c, auth);
  const id = Number(c.req.param('id'));
  if (!Number.isInteger(id) || id <= 0) throw new AppError(400, 'validation_error', 'Invalid invitation id');
  await revokeInvitation(dbOf(c), { invitationId: id, actorId: user.id, nowMs: c.get('nowMs') });
  return c.json({ ok: true });
});

teamRoutes.post('/invitations/:token/accept', async (c) => {
  const auth = await resolveAuth(c);
  const user = requireUser(auth);
  assertSameOriginAndCsrf(c, auth);
  const result = await acceptInvitation(dbOf(c), { token: c.req.param('token'), userId: user.id, nowMs: c.get('nowMs') });
  return c.json({ ok: true, ...result });
});

teamRoutes.post('/invitations/:token/reject', async (c) => {
  const auth = await resolveAuth(c);
  const user = requireUser(auth);
  assertSameOriginAndCsrf(c, auth);
  await rejectInvitation(dbOf(c), { token: c.req.param('token'), userId: user.id, nowMs: c.get('nowMs') });
  return c.json({ ok: true });
});

teamRoutes.post('/teams/:slug/leave', async (c) => {
  const auth = await resolveAuth(c);
  const user = requireUser(auth);
  assertSameOriginAndCsrf(c, auth);
  const db = dbOf(c);
  const team = await db.prepare(`SELECT id FROM teams WHERE slug = ?`).bind(c.req.param('slug')).first<{ id: number }>();
  if (!team) throw new AppError(404, 'not_found', 'Team not found');
  await leaveTeam(db, { teamId: team.id, userId: user.id, nowMs: c.get('nowMs') });
  return c.json({ ok: true });
});

teamRoutes.patch('/teams/:slug/members', async (c) => {
  const auth = await resolveAuth(c);
  const user = requireUser(auth);
  assertSameOriginAndCsrf(c, auth);
  const db = dbOf(c);
  const team = await db.prepare(`SELECT id FROM teams WHERE slug = ?`).bind(c.req.param('slug')).first<{ id: number }>();
  if (!team) throw new AppError(404, 'not_found', 'Team not found');
  const body = teamMemberPatchSchema.parse(await c.req.json().catch(() => ({})));
  const nowMs = c.get('nowMs');
  if (body.action === 'remove') {
    await removeMember(db, { teamId: team.id, actorId: user.id, targetUsername: body.username, nowMs });
  } else if (body.action === 'set_role') {
    if (!body.role) throw new AppError(400, 'validation_error', 'role is required');
    await setMemberRole(db, { teamId: team.id, actorId: user.id, targetUsername: body.username, role: body.role, nowMs });
  } else if (body.action === 'transfer_ownership') {
    await transferOwnership(db, { teamId: team.id, actorId: user.id, targetUsername: body.username, nowMs });
  } else {
    throw new AppError(400, 'validation_error', 'Unknown action');
  }
  return c.json({ ok: true });
});

teamRoutes.get('/teams', async (c) => {
  const db = dbOf(c);
  const auth = await resolveAuth(c);
  if (!auth.user) return c.json({ teams: [] });
  const membership = await currentMembership(db, auth.user.id);
  return c.json({ current: membership ?? null });
});
