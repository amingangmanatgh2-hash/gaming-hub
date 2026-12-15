/**
 * Cloudflare Turnstile server-side verification.
 * When TURNSTILE_SECRET_KEY is configured the token is REQUIRED and verified
 * against siteverify. When it is not configured the function reports
 * `{ configured: false }` and callers decide policy (anonymous participation
 * stays disabled by default; registered OTP start may proceed with rate limits).
 */
export interface TurnstileResult {
  configured: boolean;
  success: boolean;
  errorCodes?: string[];
}

const VERIFY_URL = 'https://challenges.cloudflare.com/turnstile/v0/siteverify';

export async function verifyTurnstile(secret: string | undefined, token: string | undefined, remoteIp?: string): Promise<TurnstileResult> {
  if (!secret) return { configured: false, success: true };
  if (!token) return { configured: true, success: false, errorCodes: ['missing-input-response'] };
  try {
    const form = new FormData();
    form.append('secret', secret);
    form.append('response', token);
    if (remoteIp) form.append('remoteip', remoteIp);
    const res = await fetch(VERIFY_URL, { method: 'POST', body: form });
    if (!res.ok) return { configured: true, success: false, errorCodes: ['verification_unavailable'] };
    const data = await res.json() as { success?: boolean; 'error-codes'?: string[] };
    return { configured: true, success: data.success === true, errorCodes: data['error-codes'] };
  } catch {
    return { configured: true, success: false, errorCodes: ['verification_network_error'] };
  }
}
