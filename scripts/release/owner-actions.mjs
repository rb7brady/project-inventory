// What the owner can do to the live app from GitHub, through .github/workflows/owner-actions.yml.
//
//   node scripts/release/owner-actions.mjs end-all-sign-ins
//   node scripts/release/owner-actions.mjs turn-on
import { randomBytes } from 'node:crypto';
import { mkdtempSync, rmSync, writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { aws, FUNCTION } from './lib/aws.mjs';

// Both are in infra/app.yaml.
const SECRET = '/disc-inventory/encryption-secret';
const FLOOD_ALARMS = ['disc-inventory-too-many-runs', 'disc-inventory-too-much-run-time'];

const actions = { 'end-all-sign-ins': endAllSignIns, 'turn-on': turnOn };

/** Replaces the secret that locks the sign-in cookies. Also makes the first one, during setup. */
function endAllSignIns() {
  const secret = randomBytes(32).toString('base64');
  const request = {
    Name: SECRET,
    Value: secret,
    Type: 'SecureString',
    Overwrite: true,
  };
  // Sent in a file that only this account can read, and that is gone right after. On the command line
  // it would show in the list of running programs.
  const folder = mkdtempSync(join(tmpdir(), 'end-sign-ins-'));
  try {
    const file = join(folder, 'request.json');
    writeFileSync(file, JSON.stringify(request), { mode: 0o600 });
    aws(['ssm', 'put-parameter', '--cli-input-json', `file://${file}`]);
  } catch (error) {
    throw new Error(error.message.replaceAll(secret, '[secret]'));
  } finally {
    rmSync(folder, { recursive: true, force: true });
  }
  console.log('Every sign-in ends within 5 minutes. Sign in again after that.');
}

/** Refuses while a flood alarm is raised: the app would run without its stop. */
function turnOn() {
  const { MetricAlarms: alarms = [] } =
    aws(['cloudwatch', 'describe-alarms', '--alarm-names', ...FLOOD_ALARMS]) ?? {};
  for (const name of FLOOD_ALARMS) {
    const state = alarms.find((alarm) => alarm.AlarmName === name)?.StateValue ?? 'missing';
    if (state !== 'OK') {
      throw new Error(
        `The app stays off, because the alarm ${name} is not back to normal (${state}). ` +
          'Try again later. The one for run time can take an hour.',
      );
    }
  }
  aws(['lambda', 'delete-function-concurrency', '--function-name', FUNCTION]);
  const now = aws(['lambda', 'get-function-concurrency', '--function-name', FUNCTION]);
  if (now?.ReservedConcurrentExecutions === 0) {
    throw new Error('AWS still has the app switched off. Try again.');
  }
  console.log('The app is on.');
}

const action = process.argv[2] ?? '';
if (!Object.hasOwn(actions, action)) {
  console.error(`Choose one of: ${Object.keys(actions).join(', ')}.`);
  process.exit(2);
}
try {
  actions[action]();
} catch (error) {
  console.error(`::error::${error.message.replaceAll('\n', ' ')}`);
  process.exit(1);
}
