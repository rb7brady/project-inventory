import { Component, computed, input } from '@angular/core';

/** The way in. The browser leaves the app for Google, and comes back signed in. */
@Component({
  selector: 'app-sign-in-page',
  template: `
    <div role="alert">
      @if (failed()) {
        <p class="failed" data-testid="sign-in-page-failed">Sign-in didn't work. Try again.</p>
      }
    </div>
    <a class="button" [href]="address()" data-testid="sign-in-page-google-link">
      Sign in with Google
    </a>
  `,
  styles: `
    :host {
      display: block;
      text-align: center;
    }

    .failed {
      margin: 0 0 16px;
      color: var(--error);
    }
  `,
})
export class SignInPage {
  /** Whether the last try did not work. */
  readonly failed = input.required<boolean>();
  /** The page to come back to. */
  readonly returnTo = input.required<string>();

  protected readonly address = computed(
    () => `/api/sign-in?returnTo=${encodeURIComponent(this.returnTo())}`,
  );
}
