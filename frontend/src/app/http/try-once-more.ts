import { HttpErrorResponse } from '@angular/common/http';
import { MonoTypeOperatorFunction, of, pipe, retry, throwError, timeout, TimeoutError } from 'rxjs';

/** A little longer than the back end takes to give up, so there is always a real answer. */
export const LONGEST_WAIT_MS = 30_000;

/** 0 means there was no connection at all. */
const WORTH_ANOTHER_TRY = [0, 500, 502, 503, 504];

/** For reading only: gives each try 30 seconds, and tries once more by itself before failing. */
export function tryOnceMore<T>(): MonoTypeOperatorFunction<T> {
  return pipe(
    timeout<T>(LONGEST_WAIT_MS),
    retry({
      count: 1,
      delay: (error: unknown) => (isWorthAnotherTry(error) ? of(true) : throwError(() => error)),
    }),
  );
}

function isWorthAnotherTry(error: unknown): boolean {
  return (
    error instanceof TimeoutError ||
    (error instanceof HttpErrorResponse && WORTH_ANOTHER_TRY.includes(error.status))
  );
}
