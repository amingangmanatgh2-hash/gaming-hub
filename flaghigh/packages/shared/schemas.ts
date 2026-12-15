/**
 * Server-side validation schemas (zod). Every API request body is parsed with
 * one of these before it touches any domain logic.
 */
import { z } from 'zod';
import { LOCALES, LIMITS } from './constants.ts';

export const emailSchema = z.string().trim().toLowerCase().email().max(254);
export const usernameSchema = z.string().trim().toLowerCase().regex(/^[a-z0-9_]{3,24}$/, 'invalid_username');
export const slugSchema = z.string().trim().regex(/^[a-z0-9]+(?:-[a-z0-9]+)*$/, 'invalid_slug').max(80);
export const localeSchema = z.enum(LOCALES as unknown as [string, ...string[]]);

export const authStartSchema = z.object({
  email: emailSchema,
  turnstileToken: z.string().max(4096).optional(),
});

export const authVerifySchema = z.object({
  email: emailSchema,
  code: z.string().trim().regex(/^\d{6}$/, 'invalid_code'),
  username: usernameSchema.optional(),
  displayName: z.string().trim().max(LIMITS.DISPLAY_NAME_MAX).optional(),
  locale: localeSchema.optional(),
});

export const profilePatchSchema = z.object({
  displayName: z.string().trim().max(LIMITS.DISPLAY_NAME_MAX).optional(),
  bio: z.string().trim().max(LIMITS.BIO_MAX).optional(),
  homeCitySlug: slugSchema.nullable().optional(),
  locale: localeSchema.optional(),
  isPublic: z.boolean().optional(),
  showActivity: z.boolean().optional(),
  notifyEmail: z.boolean().optional(),
  avatarUploadId: z.number().int().positive().nullable().optional(),
}).strict();

export const participationSchema = z.object({
  citySlug: slugSchema,
  idempotencyKey: z.string().trim().min(8).max(128).regex(/^[A-Za-z0-9_\-:.]+$/, 'invalid_idempotency_key'),
  turnstileToken: z.string().max(4096).optional(),
}).strict();

export const teamCreateSchema = z.object({
  name: z.string().trim().min(2).max(LIMITS.TEAM_NAME_MAX),
  slug: slugSchema.optional(),
  description: z.string().trim().max(LIMITS.TEAM_DESC_MAX).optional().default(''),
  homeCitySlug: slugSchema.nullable().optional(),
}).strict();

export const teamPatchSchema = z.object({
  description: z.string().trim().max(LIMITS.TEAM_DESC_MAX).optional(),
  homeCitySlug: slugSchema.nullable().optional(),
  logoUploadId: z.number().int().positive().nullable().optional(),
}).strict();

export const teamInviteSchema = z.object({
  username: usernameSchema,
  role: z.enum(['admin', 'member']).optional().default('member'),
}).strict();

export const teamMemberPatchSchema = z.object({
  username: usernameSchema,
  role: z.enum(['admin', 'member']).optional(),
  action: z.enum(['remove', 'set_role', 'transfer_ownership']).optional(),
}).strict();

export const abuseReportSchema = z.object({
  targetKind: z.enum(['user', 'team', 'city', 'event']),
  targetId: z.union([z.number().int().positive(), z.string().trim().min(1).max(80)]),
  reason: z.enum(['spam', 'abuse', 'impersonation', 'cheating', 'other']),
  details: z.string().trim().max(LIMITS.REPORT_TEXT_MAX).optional().default(''),
}).strict();

// ---------- admin ----------
export const adminBootstrapSchema = z.object({
  secret: z.string().min(16).max(256),
  email: emailSchema,
}).strict();

export const adminLoginSchema = z.object({
  email: emailSchema,
}).strict();

export const adminVerifySchema = z.object({
  email: emailSchema,
  code: z.string().trim().regex(/^\d{6}$/, 'invalid_code'),
  newPassword: z.string().min(12).max(200).optional(),
}).strict();

export const adminUserPatchSchema = z.object({
  action: z.enum(['suspend', 'restore', 'set_role']),
  reason: z.string().trim().min(3).max(LIMITS.REPORT_TEXT_MAX),
  role: z.enum(['user', 'moderator', 'admin']).optional(),
  until: z.number().int().positive().nullable().optional(),
}).strict();

export const adminCityPatchSchema = z.object({
  action: z.enum(['disable', 'enable', 'rename_fa', 'reassign_country']),
  reason: z.string().trim().min(3).max(LIMITS.REPORT_TEXT_MAX),
  nameFa: z.string().trim().max(120).optional(),
  countrySlug: slugSchema.optional(),
}).strict();

export const adminCityMergeSchema = z.object({
  sourceSlug: slugSchema,
  targetSlug: slugSchema,
  reason: z.string().trim().min(3).max(LIMITS.REPORT_TEXT_MAX),
}).strict();

export const adminChallengeSchema = z.object({
  slug: slugSchema.optional(),
  kind: z.enum(['city', 'country', 'team', 'user']),
  title: z.string().trim().min(3).max(LIMITS.CHALLENGE_TITLE_MAX),
  description: z.string().trim().max(LIMITS.CHALLENGE_DESC_MAX).optional().default(''),
  startsAt: z.number().int().positive(),
  endsAt: z.number().int().positive(),
  status: z.enum(['upcoming', 'active', 'completed', 'cancelled']).optional(),
}).strict().refine((v) => v.endsAt > v.startsAt, { message: 'ends_before_start' });

export const adminChallengePatchSchema = z.object({
  action: z.enum(['update', 'cancel', 'finalize', 'publish']),
  title: z.string().trim().min(3).max(LIMITS.CHALLENGE_TITLE_MAX).optional(),
  description: z.string().trim().max(LIMITS.CHALLENGE_DESC_MAX).optional(),
  startsAt: z.number().int().positive().optional(),
  endsAt: z.number().int().positive().optional(),
  status: z.enum(['upcoming', 'active', 'completed', 'cancelled']).optional(),
  reason: z.string().trim().min(3).max(LIMITS.REPORT_TEXT_MAX).optional(),
}).strict();

export const adminReportPatchSchema = z.object({
  status: z.enum(['open', 'reviewing', 'resolved', 'dismissed']),
  resolution: z.string().trim().max(LIMITS.REPORT_TEXT_MAX).optional().default(''),
}).strict();

export const adminUploadPatchSchema = z.object({
  action: z.enum(['remove']),
  reason: z.string().trim().min(3).max(LIMITS.REPORT_TEXT_MAX),
}).strict();

export const challengeJoinSchema = z.object({
  entityKind: z.enum(['team', 'user']),
  entitySlug: z.string().trim().min(1).max(80).optional(),
}).strict();

export const challengeCreateSchema = z.object({
  kind: z.enum(['city', 'country', 'team', 'user']),
  title: z.string().trim().min(3).max(LIMITS.CHALLENGE_TITLE_MAX),
  description: z.string().trim().max(LIMITS.CHALLENGE_DESC_MAX).optional().default(''),
  startsAt: z.number().int().positive(),
  endsAt: z.number().int().positive(),
}).strict().refine((v) => v.endsAt > v.startsAt, { message: 'ends_before_start' });
