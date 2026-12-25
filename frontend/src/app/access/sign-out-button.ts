import { Component, computed, DestroyRef, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { Session } from './session';

@Component({
  selector: 'app-sign-out-button',
  template: `
    <div class="message" aria-live="polite">
      @if (status() === 'failed') {
        <p data-testid="sign-out-button-failed">Couldn't sign out. Try again.</p>
      }
    </div>
    <!-- Not really disabled while working, because that would lose the keyboard's place. -->
    <button
      type="button"
      class="button secondary"
      data-testid="sign-out-button"
      [attr.aria-disabled]="status() === 'working' ? 'true' : null"
      (click)="signOut()"
    >
      {{ label() }}
    </button>
  `,
  styles: `
    :host {
      display: flex;
      flex-wrap: wrap;
      align-items: center;
      justify-content: flex-end;
      gap: 8px;
    }

    p {
      margin: 0;
      color: var(--error);
    }
  `,
})
export class SignOutButton {
  private readonly session = inject(Session);
  private readonly destroyed = inject(DestroyRef);

  protected readonly status = signal<'idle' | 'working' | 'failed'>('idle');
  protected readonly label = computed(() =>
    this.status() === 'working' ? 'Signing out...' : 'Sign out',
  );

  protected signOut(): void {
    if (this.status() === 'working') {
      return;
    }
    this.status.set('working');
    this.session
      .signOut()
      .pipe(takeUntilDestroyed(this.destroyed))
      .subscribe({ error: () => this.status.set('failed') });
  }
}
