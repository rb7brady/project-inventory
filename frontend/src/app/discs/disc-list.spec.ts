import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { DiscSummary } from './disc';
import { DiscList } from './disc-list';

describe('DiscList', () => {
  let http: HttpTestingController;
  let fixture: ComponentFixture<DiscList>;

  beforeEach(() => {
    vi.useFakeTimers();
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    http = TestBed.inject(HttpTestingController);
    fixture = TestBed.createComponent(DiscList);
    // Elements outside the page cannot take the focus.
    document.body.append(fixture.nativeElement);
    fixture.detectChanges();
  });

  afterEach(() => {
    http.verify();
    fixture.nativeElement.remove();
    vi.useRealTimers();
  });

  function part(name: string): HTMLElement | null {
    return fixture.nativeElement.querySelector(`[data-testid="${name}"]`);
  }

  function rows(): HTMLElement[] {
    return [...fixture.nativeElement.querySelectorAll('[data-testid="disc-list-row"]')];
  }

  function press(name: string): void {
    part(name)?.click();
    fixture.detectChanges();
  }

  /** Discs with the given ids, and a key made from each id. */
  function discs(from: number, to: number): DiscSummary[] {
    return Array.from({ length: to - from + 1 }, (_, i) => ({
      id: from + i,
      discKey: `K-${from + i}`,
    }));
  }

  function answer(page: number, items: DiscSummary[], total: number): void {
    http.expectOne(`/api/discs?page=${page}&size=50`).flush({ items, page, size: 50, total });
    fixture.detectChanges();
  }

  /** Fails the first try and the automatic second one. */
  function failTwice(page: number): void {
    for (let i = 0; i < 2; i++) {
      http
        .expectOne(`/api/discs?page=${page}&size=50`)
        .flush(null, { status: 503, statusText: 'Unavailable' });
    }
    fixture.detectChanges();
  }

  it('shows placeholders at first, and explains the wait after 3 seconds', () => {
    expect(part('loading-view-placeholders')).not.toBeNull();
    vi.advanceTimersByTime(2_999);
    fixture.detectChanges();
    expect(part('loading-view-slow-message')).toBeNull();

    vi.advanceTimersByTime(1);
    fixture.detectChanges();

    expect(part('loading-view-slow-message')?.textContent).toBe(
      'Waking the database. This can take a minute.',
    );
    answer(0, discs(1, 2), 2);
    expect(part('loading-view-placeholders')).toBeNull();
    expect(rows().length).toBe(2);
  });

  it('never explains a wait that is already over', () => {
    answer(0, discs(1, 2), 2);

    vi.advanceTimersByTime(10_000);
    fixture.detectChanges();

    expect(rows().length).toBe(2);
  });

  it.each([
    [1, '1 disc'],
    [2, '2 discs'],
  ])('counts %i as "%s"', (total, text) => {
    answer(0, discs(1, total), total);

    expect(part('disc-list-count')?.textContent).toBe(text);
    expect(part('disc-list-count')?.closest('[aria-live="polite"]')).not.toBeNull();
    expect(part('disc-list-show-more-button')).toBeNull();
  });

  it('says when there are no discs', () => {
    answer(0, [], 0);

    expect(part('disc-list-empty')?.textContent).toBe('No discs yet.');
    expect(part('disc-list-rows')).toBeNull();
  });

  it('says when loading failed, and loads again on request', () => {
    failTwice(0);
    expect(part('failed-view-message')?.textContent).toBe("Couldn't load your discs.");

    press('failed-view-try-again-button');
    expect(part('loading-view-placeholders')).not.toBeNull();
    expect(document.activeElement?.tagName).toBe('SECTION');
    answer(0, discs(1, 1), 1);

    expect(rows().length).toBe(1);
  });

  it('adds the next page without repeats, and moves to its first new row', () => {
    answer(0, discs(1, 50), 52);

    press('disc-list-show-more-button');
    // Disc 50 was pushed onto this page by one added meanwhile.
    answer(1, discs(50, 52), 52);

    expect(rows().length).toBe(52);
    expect(document.activeElement).toBe(rows()[50]);
    expect(document.activeElement?.textContent).toContain('K-51');
    expect(part('disc-list-show-more-button')).toBeNull();
  });

  it('ignores more presses while the next page is loading', () => {
    answer(0, discs(1, 50), 120);

    press('disc-list-show-more-button');
    expect(part('disc-list-show-more-button')?.textContent?.trim()).toBe('Loading...');
    expect(part('disc-list-show-more-button')?.getAttribute('aria-disabled')).toBe('true');
    press('disc-list-show-more-button');

    answer(1, discs(51, 100), 120);
    expect(part('disc-list-show-more-button')?.textContent?.trim()).toBe('Show more');
    expect(part('disc-list-show-more-button')?.hasAttribute('aria-disabled')).toBe(false);
  });

  it('keeps the rows when the next page fails, and tries that page again', () => {
    answer(0, discs(1, 50), 51);

    press('disc-list-show-more-button');
    failTwice(1);
    expect(rows().length).toBe(50);
    expect(part('disc-list-more-failed')?.textContent).toBe("Couldn't load more.");
    expect(part('disc-list-show-more-button')?.textContent?.trim()).toBe('Try again');

    press('disc-list-show-more-button');
    expect(part('disc-list-more-failed')).toBeNull();
    answer(1, discs(51, 51), 51);
    expect(rows().length).toBe(51);
  });

  it('cancels the request when the screen is left', () => {
    const request = http.expectOne('/api/discs?page=0&size=50');

    fixture.destroy();

    expect(request.cancelled).toBe(true);
    // Lets Angular's own short timers finish. The 3-second one must already be gone.
    vi.advanceTimersByTime(100);
    expect(vi.getTimerCount()).toBe(0);
  });
});
