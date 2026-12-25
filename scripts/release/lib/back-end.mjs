import { mkdirSync, readFileSync } from 'node:fs';
import { join } from 'node:path';
import { aws, FUNCTION, pause } from './aws.mjs';

const LOOKS = 120;
const BETWEEN_LOOKS_MS = 5_000;
const SELF_CHECK_TRIES = 3;

/** With 0 copies allowed, nothing runs, so a release could not be checked. */
export function refuseIfSwitchedOff() {
  const answer = aws(['lambda', 'get-function-concurrency', '--function-name', FUNCTION]);
  if (answer?.ReservedConcurrentExecutions === 0) {
    throw new Error(
      'The app is switched off, so nothing can be released. Run "Owner\'s actions" and choose ' +
        '"Turn the app back on" first.',
    );
  }
}

/** The version that everyone uses now. */
export function liveVersion() {
  return aws(['lambda', 'get-alias', '--function-name', FUNCTION, '--name', 'live'])
    .FunctionVersion;
}

/** Moves everyone to another version, in one step. */
export function makeLive(version) {
  aws([
    ...['lambda', 'update-alias', '--function-name', FUNCTION, '--name', 'live'],
    ...['--function-version', version],
  ]);
}

/** Adds a numbered version beside the others. Nobody uses it yet. */
export async function publish(bucket, key, id) {
  const uploaded = aws([
    ...['lambda', 'update-function-code', '--function-name', FUNCTION],
    // Named, because AWS otherwise assumes the other kind. It must match infra/app.yaml.
    ...['--architectures', 'arm64', '--s3-bucket', bucket, '--s3-key', key],
  ]);
  await until('The new code did not arrive in time.', () => {
    const now = configuration();
    if (now.LastUpdateStatus === 'Failed') {
      throw new Error(`AWS refused the new code: ${now.LastUpdateStatusReason}`);
    }
    return now.LastUpdateStatus === 'Successful';
  });
  // The fingerprint makes sure that exactly this code is published.
  return aws([
    ...['lambda', 'publish-version', '--function-name', FUNCTION],
    ...['--code-sha256', uploaded.CodeSha256, '--description', `Release ${id}`],
  ]).Version;
}

/** AWS removes the saved copy of a version unused for 14 days. Running it once makes a new one. */
export async function waitUntilReady(version, folder) {
  let woken = false;
  await until(`Version ${version} was not ready in time.`, () => {
    const { State, StateReason } = configuration(version);
    if (State === 'Failed') {
      throw new Error(`Version ${version} could not start: ${StateReason}`);
    }
    if (State === 'Inactive' && !woken) {
      woken = true;
      try {
        run(version, folder);
      } catch (error) {
        console.log(`Version ${version} is being made ready again: ${error.message}`);
      }
    }
    return State === 'Active';
  });
}

/** Has the version look at its own settings and reach the database. Aurora may first have to wake. */
export async function selfCheck(version, folder) {
  let problem;
  for (let tries = 1; tries <= SELF_CHECK_TRIES; tries++) {
    const answer = run(version, folder);
    if (answer.status === 'ok') {
      console.log(`Version ${version} passed its self-check.`);
      return;
    }
    problem = answer.problem;
    console.log(`Self-check ${tries} of ${SELF_CHECK_TRIES} failed: ${problem}`);
    await pause(BETWEEN_LOOKS_MS);
  }
  throw new Error(`Version ${version} failed its self-check: ${problem}`);
}

/** Every numbered version there is. */
export function allVersions() {
  return aws(['lambda', 'list-versions-by-function', '--function-name', FUNCTION])
    .Versions.map((version) => version.Version)
    .filter((version) => /^\d+$/.test(version));
}

export function removeVersion(version) {
  // Without a version this command would remove the whole function.
  if (!/^\d+$/.test(version)) {
    throw new Error(`Only a numbered version may be removed, not "${version}".`);
  }
  aws(['lambda', 'delete-function', '--function-name', FUNCTION, '--qualifier', version]);
}

function configuration(version) {
  const qualifier = version === undefined ? [] : ['--qualifier', version];
  return aws(['lambda', 'get-function-configuration', '--function-name', FUNCTION, ...qualifier]);
}

/** A direct run, which never goes through the web. The app answers it with its self-check. */
function run(version, folder) {
  mkdirSync(folder, { recursive: true });
  const file = join(folder, 'self-check.json');
  const result = aws([
    ...['lambda', 'invoke', '--function-name', FUNCTION, '--qualifier', version],
    ...['--cli-binary-format', 'raw-in-base64-out', '--payload', '{"run":"self-check"}', file],
  ]);
  const text = readFileSync(file, 'utf8');
  if (result.FunctionError) {
    return { status: 'failed', problem: `it crashed: ${text}` };
  }
  return JSON.parse(text) ?? { status: 'failed', problem: 'it gave no answer' };
}

async function until(tooLate, isDone) {
  for (let look = 0; look < LOOKS; look++) {
    if (isDone()) {
      return;
    }
    await pause(BETWEEN_LOOKS_MS);
  }
  throw new Error(tooLate);
}
