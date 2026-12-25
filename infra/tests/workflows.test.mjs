import assert from 'node:assert/strict';
import { describe, it } from 'node:test';
import { read, workflow } from './templates.mjs';

const NAMES = ['release', 'release-earlier', 'owner-actions'];
const release = workflow('release').jobs;
const earlier = workflow('release-earlier').jobs;
const actions = workflow('owner-actions').jobs;

describe('the release workflows', () => {
  for (const name of NAMES) {
    const { on, permissions, jobs } = workflow(name);

    it(`${name} never runs for a pull request`, () => {
      assert.deepEqual(Object.keys(on), [
        name === 'release' ? 'workflow_run' : 'workflow_dispatch',
      ]);
    });

    it(`${name} does nothing until the live app exists, and only on main`, () => {
      const [first] = Object.values(jobs);

      assert.match(first.if, /vars\.LIVE_APP_READY == 'true'/);
      assert.match(
        first.if,
        name === 'release' ? /head_branch == 'main'/ : /github\.ref == 'refs\/heads\/main'/,
      );
      for (const job of Object.values(jobs).slice(1)) {
        assert.ok(job.needs, 'a later job waits for the first');
      }
    });

    it(`${name} gives AWS access and secrets only to jobs that the owner approved`, () => {
      assert.deepEqual(permissions, { contents: 'read' });
      for (const [title, job] of Object.entries(jobs)) {
        const usesAws = JSON.stringify(job).includes('configure-aws-credentials');
        const usesSecrets = JSON.stringify(job).includes('secrets.');
        assert.equal(Boolean(job.environment), usesAws, title);
        assert.equal(job.permissions?.['id-token'] === 'write', usesAws, title);
        assert.ok(usesAws || !usesSecrets, title);
      }
    });

    it(`${name} uses actions at exact versions, and puts nothing typed in straight into a command`, () => {
      for (const job of Object.values(jobs)) {
        for (const step of job.steps) {
          assert.match(step.uses ?? 'a/b@' + '0'.repeat(40), /^[\w-]+\/[\w-]+@[0-9a-f]{40}$/);
          assert.doesNotMatch(step.run ?? '', /\$\{\{/);
        }
      }
    });
  }

  it('release only what was merged here and passed every check', () => {
    assert.deepEqual(workflow('release').on.workflow_run.workflows, [workflow('app').name]);
    for (const needed of [
      "workflow_run.conclusion == 'success'",
      "workflow_run.event == 'push'",
      'workflow_run.head_repository.full_name == github.repository',
    ]) {
      assert.ok(release.build.if.includes(needed), needed);
    }
    for (const job of [release.build, release.release]) {
      const checkout = job.steps.find(({ uses }) => uses?.startsWith('actions/checkout@'));
      assert.equal(checkout.with.ref, '${{ github.event.workflow_run.head_sha }}');
    }
  });

  it('take turns, and never stop one that is changing the live app', () => {
    for (const job of [release.release, earlier.release]) {
      assert.equal(job.environment, 'production');
      assert.deepEqual(job.concurrency, { group: 'production', 'cancel-in-progress': false });
    }
    assert.equal(actions.act.environment, 'owner-actions');
    assert.deepEqual(actions.act.concurrency, {
      group: 'owner-actions',
      'cancel-in-progress': false,
    });
  });

  for (const [name, job] of [
    ['release', release.release],
    ['release-earlier', earlier.release],
  ]) {
    it(`${name} undoes going live after any failure, time-out or cancelled run`, () => {
      const commands = job.steps.map(({ run }) => run);
      const live = commands.findIndex((run) => run?.endsWith('release.mjs go-live'));
      const undo = job.steps[live + 1];

      assert.ok(live > 0);
      assert.ok(undo.run.endsWith('release.mjs undo'));
      assert.equal(undo.if, '${{ failure() || cancelled() }}');
      assert.ok(job.steps[live]['timeout-minutes'] < job['timeout-minutes']);
    });
  }

  it('warns about migrations before the approval, not after', () => {
    assert.equal(earlier.look.environment, undefined);
    assert.ok(earlier.look.steps.some(({ run }) => run?.includes('migrations-since.mjs')));
    assert.equal(earlier.release.needs, 'look');
  });

  it('cleans up last, and a problem there does not fail the release', () => {
    const last = release.release.steps.at(-1);

    assert.ok(last.run.endsWith('release.mjs clean-up'));
    assert.equal(last['continue-on-error'], true);
    assert.equal(last.if, '${{ success() }}');
  });

  it('use the same region and Node version as everything else', () => {
    const version = /node:([\d.]+)-/.exec(read('scripts/frontend.sh'))[1];

    for (const name of NAMES) {
      assert.ok(read(`.github/workflows/${name}.yml`).includes(`node-version: ${version}`));
      assert.ok(read(`.github/workflows/${name}.yml`).includes('aws-region: us-east-2'));
    }
    assert.ok(read('scripts/release/lib/aws.mjs').includes("'us-east-2'"));
  });
});
