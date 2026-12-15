/**
 * Upload routes:
 *   POST   /api/v1/uploads   (multipart form: file + kind=avatar|team_logo)
 *   DELETE /api/v1/uploads/:id
 *   GET    /media/:key       (serves approved uploads)
 *
 * Security: validates extension, declared MIME, magic-byte signature, size and
 * image dimensions; rejects SVG/HTML/executables; random object keys; stores
 * bytes in R2 when the binding exists, otherwise in the `uploads.data` BLOB
 * column (works on D1-only deployments, capped at 512 KB).
 */
import { Hono } from 'hono';
import type { Context } from 'hono';
import type { AppBindings } from '../utils.ts';
import { resolveAuth, assertSameOriginAndCsrf, requireVerified, dbOf } from '../middleware/context.ts';
import { AppError } from '../../../../packages/shared/errors.ts';
import { randomHex } from '../../../../packages/shared/ids.ts';
import { rateLimit } from '../services/auth.ts';

export const uploadRoutes = new Hono<AppBindings>();

const MAX_BYTES = 512 * 1024;
const MAX_DIM = 1024;
const ALLOWED: Record<string, { mime: string; ext: string }> = {
  'image/png': { mime: 'image/png', ext: 'png' },
  'image/jpeg': { mime: 'image/jpeg', ext: 'jpg' },
  'image/webp': { mime: 'image/webp', ext: 'webp' },
};

interface ImageInfo { mime: string; ext: string; width: number; height: number }

/** Detect image format and dimensions from magic bytes (no external deps). */
export function inspectImage(buf: Uint8Array): ImageInfo | null {
  if (buf.length < 12) return null;
  // PNG: 89 50 4E 47 0D 0A 1A 0A, IHDR width/height at offset 16..24
  if (buf[0] === 0x89 && buf[1] === 0x50 && buf[2] === 0x4e && buf[3] === 0x47 && buf[4] === 0x0d && buf[5] === 0x0a && buf[6] === 0x1a && buf[7] === 0x0a) {
    if (buf.length < 24) return null;
    const dv = new DataView(buf.buffer, buf.byteOffset, buf.byteLength);
    const width = dv.getUint32(16, false);
    const height = dv.getUint32(20, false);
    return { mime: 'image/png', ext: 'png', width, height };
  }
  // JPEG: FF D8 FF ... find SOF marker (C0/C1/C2) for dimensions
  if (buf[0] === 0xff && buf[1] === 0xd8 && buf[2] === 0xff) {
    let i = 2;
    while (i + 9 < buf.length) {
      if (buf[i] !== 0xff) { i++; continue; }
      const marker = buf[i + 1];
      if (marker >= 0xc0 && marker <= 0xcf && marker !== 0xc4 && marker !== 0xc8 && marker !== 0xcc) {
        const height = (buf[i + 5] << 8) | buf[i + 6];
        const width = (buf[i + 7] << 8) | buf[i + 8];
        return { mime: 'image/jpeg', ext: 'jpg', width, height };
      }
      const len = (buf[i + 2] << 8) | buf[i + 3];
      if (len < 2) return null;
      i += 2 + len;
    }
    return null;
  }
  // WebP: RIFF....WEBP
  if (buf[0] === 0x52 && buf[1] === 0x49 && buf[2] === 0x46 && buf[3] === 0x46 &&
      buf[8] === 0x57 && buf[9] === 0x45 && buf[10] === 0x42 && buf[11] === 0x50) {
    // VP8X: extended, dimensions at 24..30 (24-bit LE minus 1)
    const chunk = String.fromCharCode(buf[12], buf[13], buf[14], buf[15]);
    if (chunk === 'VP8X' && buf.length >= 30) {
      const width = 1 + (buf[24] | (buf[25] << 8) | (buf[26] << 16));
      const height = 1 + (buf[27] | (buf[28] << 8) | (buf[29] << 16));
      return { mime: 'image/webp', ext: 'webp', width, height };
    }
    if (chunk === 'VP8 ' && buf.length >= 30) {
      const width = (buf[26] | (buf[27] << 8)) & 0x3fff;
      const height = (buf[28] | (buf[29] << 8)) & 0x3fff;
      return { mime: 'image/webp', ext: 'webp', width, height };
    }
    if (chunk === 'VP8L' && buf.length >= 25) {
      const b = buf[21] | (buf[22] << 8) | (buf[23] << 16) | (buf[24] << 24);
      const width = (b & 0x3fff) + 1;
      const height = ((b >> 14) & 0x3fff) + 1;
      return { mime: 'image/webp', ext: 'webp', width, height };
    }
    return null;
  }
  return null;
}

function rejectDangerous(buf: Uint8Array): void {
  const head = new TextDecoder('latin1').decode(buf.subarray(0, 512)).trim().toLowerCase();
  if (head.startsWith('<!doctype html') || head.startsWith('<html') || head.startsWith('<?xml') || head.startsWith('<svg') ||
      head.startsWith('<script') || head.startsWith('mz') || head.startsWith('<?php')) {
    throw new AppError(400, 'unsupported_file', 'Only PNG, JPEG and WebP images are accepted');
  }
}

uploadRoutes.post('/uploads', async (c) => {
  const auth = await resolveAuth(c);
  const user = requireVerified(auth);
  assertSameOriginAndCsrf(c, auth);
  const db = dbOf(c);
  const nowMs = c.get('nowMs');
  const lim = await rateLimit(db, `upload:user:${user.id}`, 10, 3600_000, nowMs);
  if (!lim.allowed) throw new AppError(429, 'rate_limited', 'Too many uploads. Try again later.');

  const contentType = c.req.header('content-type') || '';
  if (!contentType.includes('multipart/form-data')) throw new AppError(415, 'unsupported_media_type', 'Expected multipart/form-data');
  let form: FormData;
  try { form = await c.req.formData(); } catch { throw new AppError(400, 'validation_error', 'Invalid multipart payload'); }
  const file = form.get('file');
  const kind = String(form.get('kind') || 'avatar');
  if (!(file instanceof File)) throw new AppError(400, 'validation_error', 'file field is required');
  if (!['avatar', 'team_logo'].includes(kind)) throw new AppError(400, 'validation_error', 'kind must be avatar or team_logo');
  if (file.size <= 0) throw new AppError(400, 'validation_error', 'Empty file');
  if (file.size > MAX_BYTES) throw new AppError(413, 'file_too_large', 'Image must be 512 KB or smaller');
  const declared = ALLOWED[file.type];
  if (!declared) throw new AppError(400, 'unsupported_file', 'Only PNG, JPEG and WebP images are accepted');
  const bytes = new Uint8Array(await file.arrayBuffer());
  rejectDangerous(bytes);
  const info = inspectImage(bytes);
  if (!info) throw new AppError(400, 'unsupported_file', 'File content is not a valid image');
  if (info.mime !== declared.mime) throw new AppError(400, 'unsupported_file', 'Declared type does not match file content');
  if (info.width < 16 || info.height < 16 || info.width > MAX_DIM || info.height > MAX_DIM) {
    throw new AppError(400, 'invalid_dimensions', `Image must be between 16x16 and ${MAX_DIM}x${MAX_DIM}`);
  }
  const objectKey = `u/${kind}/${randomHex(16)}.${info.ext}`;
  // Store bytes: R2 if bound, else D1 BLOB column (both private; served through /media).
  const r2 = (c.env as unknown as { UPLOADS?: R2Bucket }).UPLOADS;
  let storedInR2 = false;
  if (r2) {
    await r2.put(objectKey, bytes, { httpMetadata: { contentType: info.mime } });
    storedInR2 = true;
  }
  const res = await db.prepare(
    `INSERT INTO uploads (owner_id, kind, object_key, mime, bytes, width, height, status, created_at) VALUES (?, ?, ?, ?, ?, ?, ?, 'approved', ?) RETURNING id`
  ).bind(user.id, kind, objectKey, info.mime, bytes.length, info.width, info.height, nowMs).first<{ id: number }>();
  if (!res) throw new AppError(500, 'server_error', 'Could not save upload');
  if (!storedInR2) {
    let b64 = '';
    const chunk = 0x8000;
    for (let i = 0; i < bytes.length; i += chunk) b64 += String.fromCharCode(...bytes.subarray(i, i + chunk));
    await db.prepare(`INSERT OR REPLACE INTO upload_blobs (upload_id, data) VALUES (?, ?)`).bind(res.id, btoa(b64)).run();
  }
  return c.json({ ok: true, upload: { id: res.id, url: `/media/${objectKey}`, width: info.width, height: info.height, bytes: bytes.length, mime: info.mime } }, 201);
});

uploadRoutes.delete('/uploads/:id', async (c) => {
  const auth = await resolveAuth(c);
  const user = requireVerified(auth);
  assertSameOriginAndCsrf(c, auth);
  const id = Number(c.req.param('id'));
  if (!Number.isInteger(id)) throw new AppError(400, 'validation_error', 'Invalid upload id');
  const db = dbOf(c);
  const up = await db.prepare(`SELECT id, owner_id, object_key FROM uploads WHERE id = ?`).bind(id).first<{ id: number; owner_id: number; object_key: string }>();
  if (!up) throw new AppError(404, 'not_found', 'Upload not found');
  if (up.owner_id !== user.id && !user.is_admin) throw new AppError(403, 'forbidden', 'Not your upload');
  const nowMs = c.get('nowMs');
  await db.batch([
    db.prepare(`UPDATE uploads SET status = 'removed', removed_at = ?, removed_by = ? WHERE id = ?`).bind(nowMs, user.id, id),
    db.prepare(`DELETE FROM upload_blobs WHERE upload_id = ?`).bind(id),
    db.prepare(`UPDATE users SET avatar_upload_id = NULL WHERE avatar_upload_id = ?`).bind(id),
    db.prepare(`UPDATE teams SET logo_upload_id = NULL WHERE logo_upload_id = ?`).bind(id),
  ]);
  const r2 = (c.env as unknown as { UPLOADS?: R2Bucket }).UPLOADS;
  if (r2) { try { await r2.delete(up.object_key); } catch { /* best-effort */ } }
  return c.json({ ok: true });
});
