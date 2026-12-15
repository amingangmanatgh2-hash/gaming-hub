/**
 * API client: same-origin fetch with credentials, CSRF header, typed errors.
 * Never stores tokens in localStorage (session lives in HttpOnly cookies).
 */

export interface ApiErrorBody {
  error?: { code?: string; message?: string; details?: Record<string, unknown> };
  requestId?: string;
}

export class ApiError extends Error {
  status: number;
  code: string;
  details?: Record<string, unknown>;
  requestId?: string;
  constructor(status: number, code: string, message: string, details?: Record<string, unknown>, requestId?: string) {
    super(message);
    this.name = 'ApiError';
    this.status = status;
    this.code = code;
    this.details = details;
    this.requestId = requestId;
  }
}

function getCookie(name: string): string {
  const m = document.cookie.match(new RegExp(`(?:^|; )${name}=([^;]*)`));
  return m ? decodeURIComponent(m[1]) : '';
}

export interface RequestOptions {
  method?: string;
  body?: unknown;
  formData?: FormData;
  signal?: AbortSignal;
}

export async function api<T = unknown>(path: string, opts: RequestOptions = {}): Promise<T> {
  const method = (opts.method || 'GET').toUpperCase();
  const headers: Record<string, string> = { accept: 'application/json' };
  const csrf = getCookie('fh_csrf');
  if (method !== 'GET' && method !== 'HEAD') {
    if (csrf) headers['x-csrf-token'] = csrf;
    const adminCsrf = getCookie('fh_csrf');
    if (path.startsWith('/api/v1/admin/') && adminCsrf) headers['x-csrf-token'] = adminCsrf;
  }
  let body: BodyInit | undefined;
  if (opts.formData) {
    body = opts.formData; // browser sets multipart boundary; CSRF still checked server-side via header
  } else if (opts.body !== undefined) {
    headers['content-type'] = 'application/json';
    body = JSON.stringify(opts.body);
  }
  let res: Response;
  try {
    res = await fetch(path, { method, headers, body, credentials: 'same-origin', signal: opts.signal });
  } catch (err) {
    if ((err as Error).name === 'AbortError') throw err;
    throw new ApiError(0, 'network_error', 'network');
  }
  if (res.status === 204) return undefined as T;
  let data: unknown = null;
  const text = await res.text();
  try { data = text ? JSON.parse(text) : null; } catch { data = null; }
  if (!res.ok) {
    const errBody = (data || {}) as ApiErrorBody;
    const e = errBody.error || {};
    throw new ApiError(res.status, e.code || 'unknown', e.message || `HTTP ${res.status}`, e.details, errBody.requestId);
  }
  return data as T;
}

export const apiGet = <T = unknown>(path: string, signal?: AbortSignal) => api<T>(path, { signal });
export const apiPost = <T = unknown>(path: string, body?: unknown) => api<T>(path, { method: 'POST', body: body ?? {} });
export const apiPatch = <T = unknown>(path: string, body?: unknown) => api<T>(path, { method: 'PATCH', body: body ?? {} });
export const apiDelete = <T = unknown>(path: string, body?: unknown) => api<T>(path, { method: 'DELETE', body: body ?? {} });
export const apiUpload = <T = unknown>(path: string, formData: FormData) => api<T>(path, { method: 'POST', formData });
