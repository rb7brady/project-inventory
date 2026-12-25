import { pause, required } from './aws.mjs';

/**
 * The firewall allows 100 requests to the back end in 5 minutes. A failed release goes through this
 * twice, the second time after it was undone, with up to 2 such requests for each look.
 */
const LOOKS = 15;
const BETWEEN_LOOKS_MS = 4_000;
const LONGEST_WAIT_MS = 35_000;
/** GitHub ends a cancelled run after 5 minutes, and undoing must be done by then. */
const LONGEST_IN_ALL_MS = 150_000;

/**
 * Looks at the live address, as anyone could, until everything is right or it has taken too long.
 *
 * @param id the release whose pages should show, or nothing before the first release
 */
export async function checkLive(id) {
  const giveUpAt = Date.now() + LONGEST_IN_ALL_MS;
  let problem;
  for (let look = 0; look < LOOKS && Date.now() < giveUpAt; look++) {
    problem = await findProblem(id).catch((error) => error.message);
    if (problem === undefined) {
      return;
    }
    await pause(BETWEEN_LOOKS_MS);
  }
  throw new Error(`The live app does not work: ${problem}`);
}

async function findProblem(id) {
  const health = await ask('/api/health');
  if (health.status !== 200) {
    return `the health check answered ${health.status}`;
  }
  if (id !== undefined) {
    const page = await ask('/sign-in');
    if (page.status !== 200) {
      return `the sign-in page answered ${page.status}`;
    }
    if (!(await page.text()).includes(`<meta name="release" content="${id}"`)) {
      return `the sign-in page is not from release ${id}`;
    }
  }
  // CloudFront turns away requests without a cookie. With a made-up one, the app itself must.
  const refusal = await ask('/api/discs', { cookie: '__Host-session=made-up' });
  if (refusal.status !== 401) {
    return `the disc list answered ${refusal.status} to someone who is not signed in`;
  }
  if (!refusal.headers.has('x-request-id')) {
    return 'the refusal of the disc list did not come from the app';
  }
  return undefined;
}

function ask(path, headers = {}) {
  return fetch(required('LIVE_ADDRESS') + path, {
    headers,
    redirect: 'manual',
    signal: AbortSignal.timeout(LONGEST_WAIT_MS),
  });
}
