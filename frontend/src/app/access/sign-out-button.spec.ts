import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRequests } from '../app.config';
import { Session } from './session';
import { SignOutButton } from './sign-out-button';

describe('SignOutButton', () => {
  let http: HttpTestingController;
  let fixture: ComponentFixture<SignOutButton>;
  let session: Session;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideRequests(), provideHttpClientTesting()],
    });
    http = TestBed.inject(HttpTestingController);
    session = TestBed.inject(Session);
    session.check();
    http.expectOne('/api/session').flush({ name: 'Sam Example', email: 'owner@example.com' });
    fixture = TestBed.createComponent(SignOutButton);
    fixture.detectChanges();
  });

  afterEach(() => http.verify());

  function part(name: string): HTMLElement | null {
    return fixture.nativeElement.querySelector(`[data-testid="${name}"]`);
  }

  function press(): void {
    part('sign-out-button')?.click();
    fixture.detectChanges();
  }

  /** The request is sent a moment later, once its fingerprint is ready. */
  async function sentRequest() {
    return vi.waitFor(() => http.expectOne('/api/sign-out'));
  }

  it('signs out once, however often it is pressed', async () => {
    press();
    press();
    const request = await sentRequest();
    expect(part('sign-out-button')?.textContent?.trim()).toBe('Signing out...');
    expect(part('sign-out-button')?.getAttribute('aria-disabled')).toBe('true');

    request.flush(null, { status: 204, statusText: 'Done' });

    expect(session.access()).toEqual({ state: 'signed-out' });
  });

  it.each([0, 500, 503])(
    'says when it failed with status %i, and stays signed in',
    async (status) => {
      press();
      const request = await sentRequest();
      if (status === 0) {
        request.error(new ProgressEvent('error'));
      } else {
        request.flush(null, { status, statusText: 'Failed' });
      }
      fixture.detectChanges();

      expect(part('sign-out-button-failed')?.textContent).toBe("Couldn't sign out. Try again.");
      expect(part('sign-out-button-failed')?.closest('[aria-live]')).not.toBeNull();
      expect(part('sign-out-button')?.textContent?.trim()).toBe('Sign out');
      expect(session.access().state).toBe('signed-in');
    },
  );

  it('counts as signed out when the sign-in had already ended', async () => {
    press();
    (await sentRequest()).flush(null, { status: 401, statusText: 'Refused' });

    expect(session.access()).toEqual({ state: 'signed-out' });
  });
});
