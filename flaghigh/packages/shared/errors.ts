/**
 * Typed application error used across worker routes. `status` is the HTTP code,
 * `code` is a stable machine-readable identifier, `message` is safe for clients.
 */
export class AppError extends Error {
  status: number;
  code: string;
  details?: Record<string, unknown>;
  constructor(status: number, code: string, message?: string, details?: Record<string, unknown>) {
    super(message || code);
    this.name = 'AppError';
    this.status = status;
    this.code = code;
    this.details = details;
  }
  toJSON() {
    return {
      error: {
        code: this.code,
        message: this.message,
        ...(this.details ? { details: this.details } : {}),
      },
    };
  }
}

export const unauthorized = (msg = 'Authentication required') => new AppError(401, 'unauthorized', msg);
export const forbidden = (msg = 'You do not have permission to perform this action') => new AppError(403, 'forbidden', msg);
export const notFound = (what = 'Resource') => new AppError(404, 'not_found', `${what} not found`);
export const conflict = (code = 'conflict', msg?: string) => new AppError(409, code, msg);
export const badRequest = (code = 'validation_error', msg?: string, details?: Record<string, unknown>) => new AppError(400, code, msg, details);

/** Map SQLite/D1 errors to AppError codes. */
export function mapDbError(err: unknown): AppError | null {
  const msg = err instanceof Error ? err.message : String(err);
  if (/cooldown_active/.test(msg)) return new AppError(429, 'cooldown_active', 'You already participated in the last four hours');
  if (/immutable_event/.test(msg)) return new AppError(409, 'immutable_event', 'Accepted events cannot be modified');
  if (/UNIQUE constraint failed: participation_events\.idempotency_key/.test(msg)) return new AppError(409, 'idempotency_conflict', 'This request was already processed');
  if (/UNIQUE constraint failed/.test(msg)) return new AppError(409, 'conflict', 'Resource already exists');
  if (/FOREIGN KEY constraint failed/.test(msg)) return new AppError(409, 'conflict', 'Related resource is missing or in use');
  return null;
}
