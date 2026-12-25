import { Component, computed, input } from '@angular/core';
import { DiscSummary } from './disc';

/** One disc. Says in words when a detail is missing. */
@Component({
  selector: 'app-disc-row',
  templateUrl: './disc-row.html',
  styleUrl: './disc-row.css',
})
export class DiscRow {
  readonly disc = input.required<DiscSummary>();

  protected readonly mold = computed(() => textOr(this.disc().mold, 'No mold'));
  protected readonly manufacturer = computed(() => textOr(this.disc().manufacturer, ''));
  protected readonly discKey = computed(() => textOr(this.disc().discKey, 'No key'));
  protected readonly details = computed(() => {
    const { plastic, weight } = this.disc();
    return `${textOr(plastic, 'No plastic')}, ${weight == null ? 'No weight' : `${weight} g`}`;
  });
}

function textOr(value: string | undefined, missing: string): string {
  return value?.trim() ? value : missing;
}
