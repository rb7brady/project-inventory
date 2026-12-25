import { HttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRequests } from '../app.config';

// Worked out separately, with: printf '' | shasum -a 256
const OF_NOTHING = 'e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855';
// printf '{"name":"Caf\303\251"}' | shasum -a 256
const OF_CAFE = '659906f125d844f7081786e4a1cba739414e49a9b9061d80ce09c691b5f56602';

const OLD_TOKEN = { status: 403, code: 'page_token_invalid', title: 'made up' };

describe('protectChanges', () => {
  let http: HttpClient;
  let backEnd: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideRequests(), provideHttpClientTesting()],
    });
    http = TestBed.inject(HttpClient);
    backEnd = TestBed.inject(HttpTestingController);
    document.cookie = 'XSRF-TOKEN=first';
  });

  afterEach(() => {
    backEnd.verify();
    document.cookie = 'XSRF-TOKEN=; max-age=0';
  });

  async function sent(address: string) {
    return vi.waitFor(() => backEnd.expectOne(address));
  }

  it('adds the page token and the fingerprint of nothing to a change without contents', async () => {
    http.post('/api/sign-out', null).subscribe();

    const { request } = await sent('/api/sign-out');

    expect(request.headers.get('X-XSRF-TOKEN')).toBe('first');
    expect(request.headers.get('x-amz-content-sha256')).toBe(OF_NOTHING);
  });

  it('adds the fingerprint of exactly what is sent', async () => {
    http.put('/api/example', { name: 'Café' }).subscribe();

    const { request } = await sent('/api/example');

    expect(request.serializeBody()).toBe('{"name":"Café"}');
    expect(request.headers.get('x-amz-content-sha256')).toBe(OF_CAFE);
  });

  it('leaves reads as they are', () => {
    http.get('/api/example').subscribe();

    const { request } = backEnd.expectOne('/api/example');

    expect(request.headers.keys()).toEqual([]);
  });

  it('gets a new token and sends once more when the old one is refused', async () => {
    let done = false;
    http.post('/api/example', null).subscribe(() => (done = true));
    (await sent('/api/example')).flush(OLD_TOKEN, { status: 403, statusText: 'Refused' });
    document.cookie = 'XSRF-TOKEN=second';
    backEnd.expectOne('/api/session').flush({ name: 'Sam Example', email: 'owner@example.com' });

    const again = await sent('/api/example');
    expect(again.request.headers.get('X-XSRF-TOKEN')).toBe('second');
    again.flush(null);

    expect(done).toBe(true);
  });

  it('gives up when the new token is refused too', async () => {
    let failed = false;
    http.post('/api/example', null).subscribe({ error: () => (failed = true) });
    (await sent('/api/example')).flush(OLD_TOKEN, { status: 403, statusText: 'Refused' });
    backEnd.expectOne('/api/session').flush({});
    (await sent('/api/example')).flush(OLD_TOKEN, { status: 403, statusText: 'Refused' });

    expect(failed).toBe(true);
  });

  it('does not repeat a change that failed for another reason', async () => {
    let failed = false;
    http.post('/api/example', null).subscribe({ error: () => (failed = true) });

    (await sent('/api/example')).flush(null, { status: 503, statusText: 'Unavailable' });

    expect(failed).toBe(true);
    backEnd.expectNone('/api/session');
  });
});
