import { HttpClient, HttpErrorResponse } from '@angular/common/http';
import { inject, Injectable, signal } from '@angular/core';
import { Observable, tap, timeout } from 'rxjs';
import { LONGEST_WAIT_MS, tryOnceMore } from '../http/try-once-more';

export interface CurrentUser {
  name: string;
  email: string;
}

/** Who is signed in, as far as the screens know. */
export type Access =
  | { state: 'checking' }
  | { state: 'failed' }
  | { state: 'signed-out' }
  | { state: 'no-access'; email?: string }
  | { state: 'signed-in'; user: CurrentUser };

/** Remembers who is signed in, only for as long as the page is open. */
@Injectable({ providedIn: 'root' })
export class Session {
  private readonly http = inject(HttpClient);
  private readonly current = signal<Access>({ state: 'checking' });

  readonly access = this.current.asReadonly();

  /** Asks the back end. Tries once more by itself, because it may only just be starting. */
  check(): void {
    this.current.set({ state: 'checking' });
    this.http
      .get<CurrentUser>('/api/session')
      .pipe(tryOnceMore())
      .subscribe({
        next: (user) => this.current.set({ state: 'signed-in', user }),
        error: (error: unknown) => {
          if (!this.noticeRefusal(error)) {
            this.current.set({ state: 'failed' });
          }
        },
      });
  }

  /** Signs out on this device. If that fails, the owner is still signed in. */
  signOut(): Observable<unknown> {
    return this.http.post('/api/sign-out', null).pipe(
      timeout(LONGEST_WAIT_MS),
      tap(() => this.current.set({ state: 'signed-out' })),
    );
  }

  /** Shows the right page if this is an answer about who is signed in, and says whether it was. */
  noticeRefusal(error: unknown): boolean {
    if (error instanceof HttpErrorResponse) {
      if (error.status === 401) {
        this.current.set({ state: 'signed-out' });
        return true;
      }
      if (error.status === 403 && error.error?.code === 'not_owner') {
        this.current.set({ state: 'no-access', email: error.error.email });
        return true;
      }
    }
    return false;
  }
}
