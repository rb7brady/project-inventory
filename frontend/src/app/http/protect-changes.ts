import {
  HttpBackend,
  HttpClient,
  HttpErrorResponse,
  HttpInterceptorFn,
  HttpRequest,
  HttpXsrfTokenExtractor,
} from '@angular/common/http';
import { inject } from '@angular/core';
import { catchError, defer, from, Observable, switchMap, throwError } from 'rxjs';

const READS = ['GET', 'HEAD'];

/**
 * Adds to every change what the back end and AWS need: the page token, which proves that this app's
 * own page sent it, and a fingerprint of the contents, which AWS wants even when there are none.
 */
export const protectChanges: HttpInterceptorFn = (request, next) => {
  if (READS.includes(request.method)) {
    return next(request);
  }
  const tokens = inject(HttpXsrfTokenExtractor);
  // Goes around the interceptors, this one included.
  const plain = new HttpClient(inject(HttpBackend));
  const send = () =>
    defer(() => from(protectedCopy(request, tokens.getToken()))).pipe(switchMap(next));

  return send().pipe(
    catchError((error: unknown) =>
      // Nothing was changed yet, so sending it once more is safe.
      isOldPageToken(error)
        ? getNewPageToken(plain).pipe(switchMap(send))
        : throwError(() => error),
    ),
  );
};

/** Every answer about the session sets a new one. */
function getNewPageToken(http: HttpClient): Observable<unknown> {
  return http.get('/api/session');
}

function isOldPageToken(error: unknown): boolean {
  return (
    error instanceof HttpErrorResponse &&
    error.status === 403 &&
    error.error?.code === 'page_token_invalid'
  );
}

async function protectedCopy(
  request: HttpRequest<unknown>,
  token: string | null,
): Promise<HttpRequest<unknown>> {
  const headers = request.headers
    .set('X-XSRF-TOKEN', token ?? '')
    .set('x-amz-content-sha256', await fingerprint(request.serializeBody()));
  return request.clone({ headers });
}

async function fingerprint(body: ReturnType<HttpRequest<unknown>['serializeBody']>) {
  if (body instanceof FormData) {
    throw new Error('Forms with files cannot be sent this way, because their contents vary.');
  }
  const bytes =
    typeof body === 'string' || body === null
      ? new TextEncoder().encode(body ?? '')
      : await new Response(body).arrayBuffer();
  const hash = new Uint8Array(await crypto.subtle.digest('SHA-256', bytes));
  return [...hash].map((byte) => byte.toString(16).padStart(2, '0')).join('');
}
