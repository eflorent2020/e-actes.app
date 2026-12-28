import { HttpClient, HttpContext, HttpParams } from '@angular/common/http';
import { Injectable, PLATFORM_ID, inject } from '@angular/core';
import { isPlatformBrowser } from '@angular/common';
import {
  Observable,
  catchError,
  defer,
  of,
  shareReplay,
  switchMap,
  throwError,
  timeout,
} from 'rxjs';

import { toApiError } from './api-error';
import { STEP_UP_LABEL } from './step-up.interceptor';

/** Options d'une écriture : `stepUpLabel` résume l'action ⚿ dans le dialogue de code (SPEC-00-socle.md §4.3). */
export interface WriteOptions {
  stepUpLabel?: string;
}

function context(opts?: WriteOptions): HttpContext | undefined {
  return opts?.stepUpLabel ? new HttpContext().set(STEP_UP_LABEL, opts.stepUpLabel) : undefined;
}

/** Query parameters of a call; undefined values are left out. */
export type Query = Record<string, string | number | boolean | undefined>;

/** No answer after this long: the call fails with `TIMEOUT` (never retried). */
export const API_TIMEOUT_MS = 30_000;

function params(query?: Query): HttpParams | undefined {
  if (!query) return undefined;
  let result = new HttpParams();
  for (const [key, value] of Object.entries(query)) {
    if (value !== undefined) result = result.set(key, String(value));
  }
  return result;
}

/**
 * The only door to the API (`/api/...`, same-origin, session cookie HttpOnly). Every call:
 * - fails with an `ApiError` (problem `code`, status, `Retry-After`), never a raw HttpErrorResponse;
 * - times out after 30 s and is never retried (a write must not be played twice);
 * - for a write, first makes sure the `XSRF-TOKEN` cookie exists (GET /api/auth/csrf once), which Angular's
 *   HttpClient copies into `X-XSRF-TOKEN` (what Spring Security expects).
 *
 * Paths are given without the `/api` prefix: `api.get('/account')`.
 */
@Injectable({ providedIn: 'root' })
export class ApiClient {
  private readonly http = inject(HttpClient);
  private readonly browser = isPlatformBrowser(inject(PLATFORM_ID));
  private csrf$: Observable<unknown> | null = null;

  get<T>(path: string, query?: Query): Observable<T> {
    return this.call(this.http.get<T>(this.url(path), { params: params(query) }));
  }

  getText(path: string, query?: Query): Observable<string> {
    return this.call(
      this.http.get(this.url(path), { params: params(query), responseType: 'text' }),
    );
  }

  post<T>(path: string, body: unknown = {}, query?: Query, opts?: WriteOptions): Observable<T> {
    return this.write(() =>
      this.http.post<T>(this.url(path), body, { params: params(query), context: context(opts) }),
    );
  }

  put<T>(path: string, body: unknown, query?: Query, opts?: WriteOptions): Observable<T> {
    return this.write(() =>
      this.http.put<T>(this.url(path), body, { params: params(query), context: context(opts) }),
    );
  }

  patch<T>(path: string, body: unknown, query?: Query, opts?: WriteOptions): Observable<T> {
    return this.write(() =>
      this.http.patch<T>(this.url(path), body, { params: params(query), context: context(opts) }),
    );
  }

  delete<T>(path: string, query?: Query, opts?: WriteOptions): Observable<T> {
    return this.write(() =>
      this.http.delete<T>(this.url(path), { params: params(query), context: context(opts) }),
    );
  }

  private url(path: string): string {
    return '/api' + path;
  }

  private write<T>(request: () => Observable<T>): Observable<T> {
    return this.ensureCsrf().pipe(switchMap(() => this.call(defer(request))));
  }

  private call<T>(request: Observable<T>): Observable<T> {
    return request.pipe(
      timeout(API_TIMEOUT_MS),
      catchError((err) => throwError(() => toApiError(err))),
    );
  }

  /** The XSRF-TOKEN cookie, asked for once if missing (every write needs it). */
  private ensureCsrf(): Observable<unknown> {
    if (!this.browser || this.hasXsrfCookie()) return of(null);
    this.csrf$ ??= this.call(this.http.get(this.url('/auth/csrf'), { responseType: 'text' })).pipe(
      catchError((err) => {
        this.csrf$ = null;
        return throwError(() => err);
      }),
      shareReplay(1),
    );
    return this.csrf$;
  }

  private hasXsrfCookie(): boolean {
    return document.cookie.split(';').some((cookie) => cookie.trim().startsWith('XSRF-TOKEN='));
  }
}
