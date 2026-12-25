import { createHash, generateKeyPairSync, randomUUID, sign } from 'node:crypto';
import { createServer, IncomingMessage, ServerResponse } from 'node:http';

/** scripts/e2e.sh tells the app to find Google here. */
const PORT = 9000;
const ADDRESS = `http://localhost:${PORT}`;

export const OWNER = 'owner@example.com';
export const ANOTHER = 'another@example.com';

const keys = generateKeyPairSync('rsa', { modulusLength: 2048 });
const approved = new Map<string, { asked: URLSearchParams; email: string }>();

/**
 * Stands in for Google while the tests run: a page to pick an account on, and the answers the app
 * needs, signed with a key of its own. It exists only here, never in the app.
 */
export default async function startStandIn(): Promise<() => void> {
  const server = createServer((request, response) => {
    answer(request, response).catch((error: unknown) => {
      response.writeHead(500).end(String(error));
    });
  });
  await new Promise<void>((ready) => server.listen(PORT, '127.0.0.1', ready));
  return () => {
    server.closeAllConnections();
    server.close();
  };
}

async function answer(request: IncomingMessage, response: ServerResponse): Promise<void> {
  const { pathname, searchParams } = new URL(request.url ?? '/', ADDRESS);
  if (pathname === '/authorize') {
    response.writeHead(200, { 'content-type': 'text/html' }).end(accountPage(searchParams));
  } else if (pathname === '/keys') {
    const key = { ...keys.publicKey.export({ format: 'jwk' }), kid: 'one', use: 'sig' };
    json(response, 200, { keys: [key] });
  } else if (pathname === '/token') {
    let body = '';
    for await (const part of request) {
      body += part;
    }
    giveProof(new URLSearchParams(body), response);
  } else {
    response.writeHead(404).end();
  }
}

function accountPage(asked: URLSearchParams): string {
  const back = (more: Record<string, string>) => {
    const address = new URL(asked.get('redirect_uri') ?? '');
    address.search = new URLSearchParams({ state: asked.get('state') ?? '', ...more }).toString();
    return address.toString().replaceAll('&', '&amp;');
  };
  const choose = (email: string) => {
    const code = randomUUID();
    approved.set(code, { asked, email });
    return `<p><a href="${back({ code })}">${email}</a></p>`;
  };
  return `<!doctype html><html lang="en"><title>Stand-in for Google</title>
    <h1>Choose an account</h1>
    <p id="prompt">${asked.get('prompt') === 'select_account' ? 'Asked to choose' : ''}</p>
    ${choose(OWNER)} ${choose(ANOTHER)}
    <p><a href="${back({ error: 'access_denied' })}">Cancel</a></p></html>`;
}

function giveProof(sent: URLSearchParams, response: ServerResponse): void {
  const code = sent.get('code') ?? '';
  const approval = approved.get(code);
  approved.delete(code);
  const challenge = createHash('sha256')
    .update(sent.get('code_verifier') ?? '')
    .digest('base64url');
  if (!approval || challenge !== approval.asked.get('code_challenge')) {
    json(response, 400, { error: 'invalid_grant' });
    return;
  }
  const now = Math.floor(Date.now() / 1000);
  const proof = signed({
    iss: ADDRESS,
    aud: approval.asked.get('client_id'),
    sub: approval.email,
    iat: now,
    exp: now + 3600,
    nonce: approval.asked.get('nonce'),
    email: approval.email,
    email_verified: true,
    name: 'Sam Example',
  });
  json(response, 200, {
    id_token: proof,
    access_token: 'unused',
    token_type: 'Bearer',
    expires_in: 3600,
  });
}

function signed(claims: object): string {
  const encode = (value: object) => Buffer.from(JSON.stringify(value)).toString('base64url');
  const text = `${encode({ alg: 'RS256', kid: 'one' })}.${encode(claims)}`;
  return `${text}.${sign('sha256', Buffer.from(text), keys.privateKey).toString('base64url')}`;
}

function json(response: ServerResponse, status: number, body: object): void {
  response.writeHead(status, { 'content-type': 'application/json' }).end(JSON.stringify(body));
}
