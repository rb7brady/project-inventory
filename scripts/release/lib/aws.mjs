import { spawnSync } from 'node:child_process';
import { setTimeout as sleep } from 'node:timers/promises';

export const REGION = 'us-east-2';
export const FUNCTION = 'disc-inventory';

/** Runs one AWS command and returns its answer, or nothing if it gives none. */
export function aws(args) {
  const run = spawnSync('aws', [...args, '--region', REGION, '--output', 'json'], {
    encoding: 'utf8',
    maxBuffer: 50 * 1024 * 1024,
  });
  if (run.error) {
    throw new Error(`The aws command could not be run: ${run.error.message}`);
  }
  if (run.status !== 0) {
    throw new Error(`aws ${args[0]} ${args[1]} failed: ${run.stderr.trim()}`);
  }
  const answer = run.stdout.trim();
  return answer === '' ? undefined : JSON.parse(answer);
}

/** Waits between two looks at something. Tests make this short. */
export function pause(millis) {
  return sleep(process.env.PAUSE_MS === undefined ? millis : Number(process.env.PAUSE_MS));
}

export function required(name) {
  const value = process.env[name];
  if (!value) {
    throw new Error(`The setting ${name} is missing.`);
  }
  return value;
}
