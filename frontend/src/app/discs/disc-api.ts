import { HttpClient, HttpErrorResponse } from '@angular/common/http';
import { inject, Injectable } from '@angular/core';
import { Observable, of, retry, throwError, timeout, TimeoutError } from 'rxjs';
import { DiscPage } from './disc';

export const PAGE_SIZE = 50;

/** A little longer than the back end takes to give up, so there is always a real answer. */
const LONGEST_WAIT_MS = 30_000;

/** 0 means there was no connection at all. */
const WORTH_ANOTHER_TRY = [0, 500, 503];

@Injectable({ providedIn: 'root' })
export class DiscApi {
  private readonly http = inject(HttpClient);

  /** Tries once more by itself before failing. */
  page(page: number): Observable<DiscPage> {
    return this.http.get<DiscPage>('/api/discs', { params: { page, size: PAGE_SIZE } }).pipe(
      timeout(LONGEST_WAIT_MS),
      retry({
        count: 1,
        delay: (error: unknown) => (isWorthAnotherTry(error) ? of(true) : throwError(() => error)),
      }),
    );
  }
}

function isWorthAnotherTry(error: unknown): boolean {
  return (
    error instanceof TimeoutError ||
    (error instanceof HttpErrorResponse && WORTH_ANOTHER_TRY.includes(error.status))
  );
}
