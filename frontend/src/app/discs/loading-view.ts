import { Component, input } from '@angular/core';

/** Gray rows in the shape of the list, and an explanation when the wait is long. */
@Component({
  selector: 'app-loading-view',
  template: `
    <p class="visually-hidden">Loading your discs.</p>
    @if (slow()) {
      <p data-testid="loading-view-slow-message">Starting up, this can take a few seconds.</p>
    }
    <div aria-hidden="true" data-testid="loading-view-placeholders">
      @for (row of placeholders; track row) {
        <div class="row">
          <div class="photo"></div>
          <div class="lines">
            <div class="line"></div>
            <div class="line"></div>
            <div class="line short"></div>
          </div>
        </div>
      }
    </div>
  `,
  styles: `
    .row {
      display: flex;
      align-items: center;
      gap: 16px;
      min-height: 88px;
      padding: 8px 0;
    }

    .photo,
    .line {
      background: var(--placeholder);
    }

    .photo {
      width: 64px;
      height: 64px;
      border-radius: 50%;
    }

    .lines {
      display: grid;
      flex: 1;
      gap: 8px;
      max-width: 320px;
    }

    .line {
      height: 14px;
      border-radius: 4px;
    }

    .short {
      width: 50%;
    }
  `,
})
export class LoadingView {
  /** Whether the owner has waited long enough to be told why. */
  readonly slow = input.required<boolean>();

  protected readonly placeholders = [1, 2, 3, 4, 5];
}
