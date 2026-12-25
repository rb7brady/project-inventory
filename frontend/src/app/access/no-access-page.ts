import { Component, input } from '@angular/core';

/** For someone who signed in with an account that is not the owner's. */
@Component({
  selector: 'app-no-access-page',
  template: `
    <p data-testid="no-access-page-message">This Google account doesn't have access.</p>
    @if (email()) {
      <p class="account" data-testid="no-access-page-account">{{ email() }}</p>
    }
    <a
      class="button"
      href="/api/sign-in?chooseAccount=true"
      data-testid="no-access-page-another-account-link"
    >
      Use another account
    </a>
  `,
  styles: `
    :host {
      display: block;
      text-align: center;
    }

    p {
      margin: 0 0 16px;
    }

    .account {
      color: var(--secondary-text);
      overflow-wrap: anywhere;
    }
  `,
})
export class NoAccessPage {
  /** The account that was used, so that a mix-up is easy to spot. */
  readonly email = input<string>();
}
