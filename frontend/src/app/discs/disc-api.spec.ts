import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { DiscPage } from './disc';
import { DiscApi } from './disc-api';

const ADDRESS = '/api/discs?page=2&size=50';
const PAGE: DiscPage = { items: [{ id: 7 }], page: 2, size: 50, total: 101 };

describe('DiscApi', () => {
  let http: HttpTestingController;
  let received: DiscPage | undefined;
  let failed: boolean;

  beforeEach(() => {
    vi.useFakeTimers();
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    http = TestBed.inject(HttpTestingController);
    received = undefined;
    failed = false;
    TestBed.inject(DiscApi)
      .page(2)
      .subscribe({
        next: (page) => (received = page),
        error: () => (failed = true),
      });
  });

  afterEach(() => {
    http.verify();
    vi.useRealTimers();
  });

  it('asks for the page in the agreed way', () => {
    const request = http.expectOne(ADDRESS);
    expect(request.request.method).toBe('GET');

    request.flush(PAGE);

    expect(received).toEqual(PAGE);
  });

  it.each([500, 503])('tries once more after status %i', (status) => {
    http.expectOne(ADDRESS).flush(null, { status, statusText: 'Failed' });
    expect(failed).toBe(false);

    http.expectOne(ADDRESS).flush(PAGE);

    expect(received).toEqual(PAGE);
  });

  it('tries once more without a connection, and then no more', () => {
    http.expectOne(ADDRESS).error(new ProgressEvent('error'));
    http.expectOne(ADDRESS).error(new ProgressEvent('error'));

    http.expectNone(ADDRESS);
    expect(failed).toBe(true);
  });

  it('gives each try 30 seconds', () => {
    const first = http.expectOne(ADDRESS);
    vi.advanceTimersByTime(29_999);
    expect(first.cancelled).toBe(false);
    vi.advanceTimersByTime(1);
    expect(first.cancelled).toBe(true);

    const second = http.expectOne(ADDRESS);
    vi.advanceTimersByTime(30_000);

    expect(second.cancelled).toBe(true);
    expect(failed).toBe(true);
  });

  it('does not repeat a request that was refused', () => {
    http.expectOne(ADDRESS).flush(null, { status: 400, statusText: 'Refused' });

    http.expectNone(ADDRESS);
    expect(failed).toBe(true);
  });
});
