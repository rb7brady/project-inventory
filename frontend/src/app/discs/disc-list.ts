import {
  afterNextRender,
  Component,
  computed,
  DestroyRef,
  ElementRef,
  inject,
  Injector,
  OnInit,
  signal,
  viewChild,
  viewChildren,
} from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { finalize } from 'rxjs';
import { DiscPage, DiscSummary } from './disc';
import { DiscApi, PAGE_SIZE } from './disc-api';
import { DiscRow } from './disc-row';
import { FailedView } from './failed-view';
import { LoadingView } from './loading-view';

const SLOW_AFTER_MS = 3_000;

type View = 'loading' | 'slow' | 'empty' | 'showing' | 'failed';
type More = 'idle' | 'loading' | 'failed';

@Component({
  selector: 'app-disc-list',
  imports: [DiscRow, FailedView, LoadingView],
  templateUrl: './disc-list.html',
  styleUrl: './disc-list.css',
})
export class DiscList implements OnInit {
  private readonly api = inject(DiscApi);
  private readonly destroyed = inject(DestroyRef);
  private readonly injector = inject(Injector);

  private readonly screen = viewChild.required<ElementRef<HTMLElement>>('screen');
  private readonly rows = viewChildren<ElementRef<HTMLElement>>('row');

  protected readonly view = signal<View>('loading');
  protected readonly discs = signal<DiscSummary[]>([]);
  protected readonly more = signal<More>('idle');
  private readonly total = signal(0);
  private readonly nextPage = signal(0);

  protected readonly count = computed(() =>
    this.total() === 1 ? '1 disc' : `${this.total()} discs`,
  );
  protected readonly hasMore = computed(() => this.nextPage() * PAGE_SIZE < this.total());
  protected readonly moreLabel = computed(
    () => ({ idle: 'Show more', loading: 'Loading...', failed: 'Try again' })[this.more()],
  );

  ngOnInit(): void {
    this.load();
  }

  protected tryAgain(): void {
    this.load();
    // The button that was pressed is about to disappear, and would take the focus with it.
    this.screen().nativeElement.focus();
  }

  protected showMore(): void {
    if (this.more() === 'loading') {
      return;
    }
    this.more.set('loading');
    this.api
      .page(this.nextPage())
      .pipe(takeUntilDestroyed(this.destroyed))
      .subscribe({
        next: (page) => {
          const alreadyShown = this.discs().length;
          this.add(page);
          this.more.set('idle');
          this.focusRow(alreadyShown);
        },
        error: () => this.more.set('failed'),
      });
  }

  private load(): void {
    this.view.set('loading');
    const slow = setTimeout(() => this.view.set('slow'), SLOW_AFTER_MS);
    this.api
      .page(0)
      .pipe(
        takeUntilDestroyed(this.destroyed),
        finalize(() => clearTimeout(slow)),
      )
      .subscribe({
        next: (page) => {
          clearTimeout(slow);
          this.add(page);
          this.view.set(page.total === 0 ? 'empty' : 'showing');
        },
        error: () => this.view.set('failed'),
      });
  }

  /** Leaves out discs already shown, which come again if one was added in between. */
  private add(page: DiscPage): void {
    const shown = new Set(this.discs().map((disc) => disc.id));
    this.discs.update((discs) => [...discs, ...page.items.filter((disc) => !shown.has(disc.id))]);
    this.total.set(page.total);
    this.nextPage.set(page.page + 1);
  }

  private focusRow(index: number): void {
    afterNextRender(() => (this.rows()[index] ?? this.screen()).nativeElement.focus(), {
      injector: this.injector,
    });
  }
}
