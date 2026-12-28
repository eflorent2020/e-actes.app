import { HttpErrorResponse } from '@angular/common/http';

/** One field error of a `VALIDATION_FAILED` problem (RFC 9457 `errors[]`). */
export interface FieldError {
  field: string;
  code: string;
  message?: string;
}

/**
 * The body of an error answer: RFC 9457 problem details with a stable `code`. Typed by hand rather than from
 * the generated `Problem`, whose `code` enum lists only the historical codes: the API answers many more
 * (`MFA_REQUIRED`, `STEP_UP_REQUIRED`, `BILLING_*`…), each documented next to its operation.
 */
export interface ProblemBody {
  type?: string;
  title?: string;
  status?: number;
  code: string;
  detail?: string;
  errors?: FieldError[];
}

/** Code of a request that never got an answer (network down, CORS, aborted). */
export const NETWORK_ERROR = 'NETWORK_ERROR';
/** Code of a request that got no answer within the client's timeout (see http.ts). */
export const TIMEOUT = 'TIMEOUT';
/** Code of an error answer without a problem body (proxy page, empty 502…). */
export const UNKNOWN_ERROR = 'UNKNOWN_ERROR';

/**
 * Every failed API call, whatever its cause: status 0 when the server was not reached, otherwise the HTTP
 * status with the problem's `code`. Screens switch on `code`, never on messages.
 */
export class ApiError extends Error {
  constructor(
    readonly status: number,
    readonly code: string,
    readonly problem: ProblemBody | null,
    /** Seconds from the `Retry-After` header (429, `OTP_LOCKED`), when present and valid. */
    readonly retryAfter: number | null = null,
  ) {
    super(`${status} ${code}`);
    this.name = 'ApiError';
  }

  get fieldErrors(): FieldError[] {
    return this.problem?.errors ?? [];
  }

  /** Not reached, or no answer in time: worth a « Réessayer ». */
  get unreachable(): boolean {
    return this.status === 0;
  }

  /** A 5xx: the server failed, the request itself may be fine. */
  get serverFault(): boolean {
    return this.status >= 500;
  }
}

function problemBody(body: unknown): ProblemBody | null {
  if (!body || typeof body !== 'object') return null;
  const code = (body as Record<string, unknown>)['code'];
  return typeof code === 'string' ? (body as ProblemBody) : null;
}

function retryAfterOf(err: HttpErrorResponse): number | null {
  const header = err.headers?.get('Retry-After');
  if (!header) return null;
  const seconds = Number(header);
  return Number.isFinite(seconds) && seconds > 0 ? seconds : null;
}

/** Any error thrown by an HTTP call → ApiError (an ApiError is returned as is). */
export function toApiError(err: unknown): ApiError {
  if (err instanceof ApiError) return err;
  if (err instanceof HttpErrorResponse) {
    if (err.status === 0) return new ApiError(0, NETWORK_ERROR, null);
    const problem = problemBody(err.error);
    return new ApiError(err.status, problem?.code ?? UNKNOWN_ERROR, problem, retryAfterOf(err));
  }
  if (err instanceof Error && err.name === 'TimeoutError') return new ApiError(0, TIMEOUT, null);
  return new ApiError(0, NETWORK_ERROR, null);
}
