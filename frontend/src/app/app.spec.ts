import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { App } from './app';
import { provideRequests } from './app.config';

const OWNER = { name: 'Sam Example', email: 'owner@example.com' };
const FIRST_DISCS = '/api/discs?page=0&size=50';

describe('App', () => {
  let http: HttpTestingController;
  let fixture: ComponentFixture<App>;

  beforeEach(() => {
    vi.useFakeTimers();
    TestBed.configureTestingModule({
      providers: [provideRequests(), provideHttpClientTesting()],
    });
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    http.verify();
    fixture.nativeElement.remove();
    history.replaceState(null, '', '/');
    vi.useRealTimers();
  });

  function open(address: string): void {
    history.replaceState(null, '', address);
    fixture = TestBed.createComponent(App);
    // Elements outside the page cannot take the focus.
    document.body.append(fixture.nativeElement);
    fixture.detectChanges();
  }

  function part(name: string): HTMLElement | null {
    return fixture.nativeElement.querySelector(`[data-testid="${name}"]`);
  }

  function text(name: string): string | undefined {
    return part(name)?.textContent?.trim();
  }

  function answerSession(status: number, body: object | null = null): void {
    http.expectOne('/api/session').flush(body, { status, statusText: 'Answer' });
    fixture.detectChanges();
  }

  function openSignedIn(): void {
    open('/');
    answerSession(200, OWNER);
    http.expectOne(FIRST_DISCS).flush({ items: [{ id: 1 }], page: 0, size: 50, total: 1 });
    fixture.detectChanges();
  }

  it('starts with a way past the heading, then the one main heading', () => {
    openSignedIn();
    const page: HTMLElement = fixture.nativeElement;

    expect(page.firstElementChild?.getAttribute('href')).toBe('#content');
    expect(page.querySelector('#content app-disc-list')).not.toBeNull();
    expect([...page.querySelectorAll('h1')].map((heading) => heading.textContent)).toEqual([
      'Discs',
    ]);
    expect(document.title).toBe('Discs');
    // Nothing moves the focus while the app opens.
    expect(document.activeElement).toBe(document.body);
  });

  it('asks who is signed in before anything else, and explains a long wait', () => {
    open('/');
    http.expectNone(FIRST_DISCS);
    expect(part('loading-view-placeholders')).not.toBeNull();
    vi.advanceTimersByTime(2_999);
    fixture.detectChanges();
    expect(part('loading-view-slow-message')).toBeNull();

    vi.advanceTimersByTime(1);
    fixture.detectChanges();

    expect(text('loading-view-slow-message')).toBe('Waking the database. This can take a minute.');
    answerSession(401);
    expect(part('loading-view-placeholders')).toBeNull();
  });

  it('shows the sign-in page to someone who is not signed in', () => {
    open('/some/page?x=1&y=2');
    answerSession(401);

    expect(text('app-heading')).toBe('Disc Inventory');
    expect(part('sign-in-page-google-link')?.getAttribute('href')).toBe(
      '/api/sign-in?returnTo=%2Fsome%2Fpage%3Fx%3D1%26y%3D2',
    );
    expect(part('sign-in-page-failed')).toBeNull();
    expect(part('sign-out-button')).toBeNull();
    expect(document.title).toBe('Sign in - Disc Inventory');
  });

  it('says that signing in failed, and does not lead back to that message', () => {
    open('/sign-in?problem=failed');
    answerSession(401);

    expect(text('sign-in-page-failed')).toBe("Sign-in didn't work. Try again.");
    expect(part('sign-in-page-failed')?.closest('[role="alert"]')).not.toBeNull();
    expect(part('sign-in-page-google-link')?.getAttribute('href')).toBe(
      '/api/sign-in?returnTo=%2F',
    );
  });

  it('names an account without access, and lets another one be chosen', () => {
    open('/no-access');
    answerSession(403, { status: 403, code: 'not_owner', email: 'other@example.com' });

    expect(text('no-access-page-message')).toBe("This Google account doesn't have access.");
    expect(text('no-access-page-account')).toBe('other@example.com');
    expect(part('no-access-page-another-account-link')?.getAttribute('href')).toBe(
      '/api/sign-in?chooseAccount=true',
    );
    http.expectNone(FIRST_DISCS);
  });

  it('goes to the discs when the owner opens an address about signing in', () => {
    open('/sign-in?problem=failed');
    answerSession(200, OWNER);
    http.expectOne(FIRST_DISCS);

    expect(location.pathname + location.search).toBe('/');
  });

  it('tries once more by itself, then says so and tries again on request', () => {
    open('/');
    answerSession(502);
    expect(part('failed-view-message')).toBeNull();
    answerSession(503);
    expect(text('failed-view-message')).toBe(
      "The app isn't available right now. Try again in a moment.",
    );

    part('failed-view-try-again-button')?.click();
    fixture.detectChanges();
    expect(document.activeElement).toBe(part('app-heading'));
    answerSession(401);

    expect(part('sign-in-page-google-link')).not.toBeNull();
  });

  it('shows the sign-in page when any request finds that the sign-in has ended', () => {
    open('/');
    answerSession(200, OWNER);
    http.expectOne(FIRST_DISCS).flush(null, { status: 401, statusText: 'Refused' });
    fixture.detectChanges();

    expect(part('sign-in-page-google-link')).not.toBeNull();
    expect(part('disc-list-rows')).toBeNull();
    expect(document.activeElement).toBe(part('app-heading'));
  });

  it('checks again when the browser shows a page it had put aside', () => {
    openSignedIn();
    window.dispatchEvent(Object.assign(new Event('pageshow'), { persisted: true }));
    fixture.detectChanges();

    expect(part('disc-list-rows')).toBeNull();
    answerSession(401);

    expect(part('sign-in-page-google-link')).not.toBeNull();
  });
});
