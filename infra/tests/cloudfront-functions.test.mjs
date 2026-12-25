import assert from 'node:assert/strict';
import { describe, it } from 'node:test';
import { cloudFrontFunction, read, template } from './templates.mjs';

const { OnRequest, OnPageAnswer } = template('app').Resources;

describe('the function on requests', () => {
  const handler = cloudFrontFunction(OnRequest);

  function ask(uri, { method = 'GET', cookies = {} } = {}) {
    const request = { method, uri, cookies, headers: {}, querystring: {} };
    return handler({ request });
  }

  for (const uri of ['/api/session', '/api/sign-in', '/api/sign-in/return', '/api/health']) {
    it(`lets anyone read ${uri}, but not change it`, () => {
      assert.equal(ask(uri).uri, uri);
      assert.equal(ask(uri, { method: 'POST' }).statusCode, 401);
    });
  }

  for (const uri of [
    '/api/discs',
    '/api/',
    '/api/health/',
    '/api/health/../discs',
    '/api/Session',
    '/api/constructor',
    '/api/sign-out',
  ]) {
    it(`turns away ${uri} without a sign-in cookie, and passes it on with one`, () => {
      const refusal = ask(uri);
      const cookies = { '__Host-session': { value: 'anything' } };

      assert.equal(refusal.statusCode, 401);
      assert.equal(JSON.parse(refusal.body.data).code, 'not_signed_in');
      assert.equal(refusal.headers['cache-control'].value, 'no-store');
      assert.equal(ask(uri, { cookies: { session: { value: 'x' } } }).statusCode, 401);
      assert.equal(ask(uri, { cookies }).uri, uri);
    });
  }

  it('answers like the back end does', () => {
    const { data } = ask('/api/discs').body;
    const { status, code, title } = JSON.parse(data);
    const answers = read('backend/src/main/java/discinventory/web/ErrorAnswers.java');

    assert.equal(status, 401);
    assert.ok(answers.includes(`"${code}", "${title}"`));
  });

  for (const uri of ['/', '/sign-in', '/no-access', '/discs/12', '/api']) {
    it(`opens the app at the page address ${uri}`, () => {
      assert.equal(ask(uri).uri, '/index.html');
    });
  }

  for (const uri of ['/main-AB12CD34.js', '/favicon.svg', '/v1.2/missing.css']) {
    it(`leaves the file ${uri} as it is`, () => {
      assert.equal(ask(uri).uri, uri);
    });
  }
});

describe('the function on page answers', () => {
  it('adds exactly the shared list of headers, and keeps the others', () => {
    const handler = cloudFrontFunction(OnPageAnswer);
    const given = { statusCode: 200, headers: { etag: { value: 'x' } } };

    const { headers } = handler({ response: given });

    const shared = JSON.parse(read('infra/browser-headers.json'));
    const expected = Object.entries(shared).map(([name, value]) => [name.toLowerCase(), { value }]);
    assert.deepEqual(headers, { etag: { value: 'x' }, ...Object.fromEntries(expected) });
  });

  it('allows no script or frame from anywhere else, and no script written into a page', () => {
    const policy = JSON.parse(read('infra/browser-headers.json'))['Content-Security-Policy'];

    assert.match(policy, /default-src 'self'/);
    assert.match(policy, /script-src 'self';/);
    assert.match(policy, /frame-ancestors 'none'/);
    assert.doesNotMatch(policy, /https?:|\*|unsafe-eval|script-src[^;]*unsafe/);
  });
});
