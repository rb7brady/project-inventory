import { setTimeout as pause } from 'node:timers/promises';

const LONGEST_WAIT_MS = 60_000;

/** The back end takes a few seconds to start. */
export default async function waitForApp(): Promise<void> {
  const address = process.env['APP_ADDRESS'];
  if (!address) {
    throw new Error('APP_ADDRESS is missing. Run these tests with scripts/e2e.sh.');
  }
  const giveUpAt = Date.now() + LONGEST_WAIT_MS;
  let last: unknown;
  while (Date.now() < giveUpAt) {
    try {
      const answer = await fetch(address);
      if (answer.ok) {
        return;
      }
      last = `status ${answer.status}`;
    } catch (error) {
      last = error;
    }
    await pause(500);
  }
  throw new Error(`The app did not start in ${LONGEST_WAIT_MS / 1000} seconds.`, { cause: last });
}
