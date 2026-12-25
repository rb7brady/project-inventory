// Warns, before the owner approves going back, about migrations added since the chosen release. The
// database keeps them, and an earlier version may not work with them.
//
//   node scripts/release/migrations-since.mjs 12-abc1234
import { spawnSync } from 'node:child_process';
import { appendFileSync } from 'node:fs';
import { checkId } from './lib/releases.mjs';

try {
  const id = checkId(process.argv[2]);
  const commit = id.split('-')[1];
  const found = spawnSync(
    'git',
    ['diff', '--name-only', '--diff-filter=A', commit, 'HEAD', '--', 'db/migrations'],
    { encoding: 'utf8' },
  );
  if (found.error || found.status !== 0) {
    throw new Error(`Release ${id} was not found in this repo. ${found.stderr ?? ''}`.trim());
  }
  const added = found.stdout.split('\n').filter((name) => name !== '');
  const message =
    added.length === 0
      ? `No migration was added since release ${id}.`
      : `${added.length} added to the database since release ${id}, which may not work with it: ` +
        `${added.join(', ')}. Approve only if you accept that.`;
  console.log(added.length === 0 ? message : `::warning::${message}`);
  if (process.env.GITHUB_STEP_SUMMARY) {
    appendFileSync(process.env.GITHUB_STEP_SUMMARY, `${message}\n`);
  }
} catch (error) {
  console.error(`::error::${error.message.replaceAll('\n', ' ')}`);
  process.exit(1);
}
