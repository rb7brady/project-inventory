import { Component, input, output } from '@angular/core';

/** Says that something could not be loaded, and offers another try. */
@Component({
  selector: 'app-failed-view',
  template: `
    <p class="message" data-testid="failed-view-message">{{ message() }}</p>
    <button
      type="button"
      class="button"
      data-testid="failed-view-try-again-button"
      (click)="tryAgain.emit()"
    >
      Try again
    </button>
  `,
  styles: `
    .message {
      color: var(--error);
    }
  `,
})
export class FailedView {
  readonly message = input("Couldn't load your discs.");
  readonly tryAgain = output();
}
