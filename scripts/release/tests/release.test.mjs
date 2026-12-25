import assert from 'node:assert/strict';
import { afterEach, beforeEach, describe, it } from 'node:test';
import { PretendAccount } from './pretend-account.mjs';

const FIRST = '1-aaaaaaa';
const SECOND = '2-bbbbbbb';
const FIRST_LIVE = { version: '2', page: FIRST, icon: `icon of ${FIRST}` };

describe('a release', () => {
  let account;

  beforeEach(async () => {
    account = new PretendAccount();
    await account.open();
  });

  afterEach(() => account.close());

  it('goes live, is put on the list, and says how to go back', async () => {
    const result = await account.release(FIRST);

    assert.ok(result.ok, result.output);
    assert.deepEqual(account.live(), FIRST_LIVE);
    const { buckets, backEnd } = account.read();
    const entry = JSON.parse(buckets.packages[`releases/${FIRST}/release.json`].body);
    assert.equal(entry.version, '2');
    assert.deepEqual(entry.pageFiles, ['main-00000001.js']);
    assert.match(result.output, new RegExp(`\`${FIRST}\` from .* \\(live\\)`));
    assert.equal(backEnd.kind, 'arm64');
  });

  it('is kept by browsers only where the name changes with the contents', async () => {
    await account.release(FIRST);

    const { pages } = account.read().buckets;
    assert.equal(pages['index.html'].keep, 'no-cache');
    assert.equal(pages['index.html'].kind, 'text/html; charset=utf-8');
    assert.equal(pages['favicon.svg'].keep, 'no-cache');
    assert.match(pages['main-00000001.js'].keep, /max-age=31536000/);
  });

  it('changes nothing that anyone sees until everything is ready', async () => {
    await account.release(FIRST);

    const ready = await account.run(SECOND, 'release.mjs', 'prepare', account.build(SECOND));

    assert.ok(ready.ok, ready.output);
    assert.deepEqual(account.live(), FIRST_LIVE);
  });

  it('is refused while the app is switched off', async () => {
    account.change(({ backEnd }) => (backEnd.allowedCopies = 0));

    const result = await account.release(FIRST);

    assert.ok(!result.ok);
    assert.match(result.output, /switched off.*Turn the app back on/);
    assert.equal(account.live().version, '1');
    assert.deepEqual(account.read().buckets.pages, {});
  });

  for (const [what, nextVersion, expected] of [
    [
      'its self-check fails',
      { selfChecks: Array(3).fill({ status: 'failed', problem: 'made up' }) },
      /self-check: made up/,
    ],
    ['it crashes', { selfChecks: Array(3).fill({ crash: 'boom' }) }, /it crashed/],
    ['it cannot start', { state: 'Failed' }, /could not start/],
  ]) {
    it(`never goes live when ${what}`, async () => {
      await account.release(FIRST);
      account.change((all) => (all.nextVersion = nextVersion));

      const result = await account.release(SECOND);

      assert.ok(!result.ok);
      assert.match(result.output, expected);
      assert.match(result.undone.output, /nothing to undo/);
      assert.deepEqual(account.live(), FIRST_LIVE);
    });
  }

  it('is given another chance when Aurora has to wake first', async () => {
    account.change(
      (all) => (all.nextVersion = { selfChecks: [{ status: 'failed', problem: 'asleep' }] }),
    );

    assert.ok((await account.release(FIRST)).ok);
  });

  for (const [what, nextVersion, expected] of [
    ['it answers nothing', { broken: true }, /health check answered 502/],
    ['it shows discs to anyone', { open: true }, /disc list answered 200/],
    ['the app itself does not refuse strangers', { silent: true }, /did not come from the app/],
  ]) {
    it(`is undone when ${what}`, async () => {
      await account.release(FIRST);
      account.change((all) => (all.nextVersion = nextVersion));

      const result = await account.release(SECOND);

      assert.ok(!result.ok);
      assert.match(result.output, expected);
      assert.ok(result.undone.ok, result.undone.output);
      assert.deepEqual(account.live(), FIRST_LIVE);
      const { packages } = account.read().buckets;
      assert.equal(packages[`releases/${SECOND}/release.json`], undefined);
    });
  }

  for (const failAt of [
    { asked: 'lambda update-alias', times: 1 },
    { asked: 's3api put-object', target: 'index.html', times: 1 },
    { asked: 's3api put-object', target: 'favicon.svg', times: 1 },
  ]) {
    it(`is undone when going live fails at ${failAt.asked} ${failAt.target ?? ''}`, async () => {
      await account.release(FIRST);
      const ready = await account.run(SECOND, 'release.mjs', 'prepare', account.build(SECOND));
      account.change((all) => (all.failAt = failAt));

      const result = await account.finish(SECOND, ready);

      assert.ok(!result.ok);
      assert.ok(result.undone.ok, result.undone.output);
      assert.deepEqual(account.live(), FIRST_LIVE);
    });
  }

  for (const stopAt of [
    { asked: 'lambda update-alias' },
    { asked: 's3api put-object', target: 'favicon.svg' },
    { asked: 's3api put-object', target: 'index.html' },
  ]) {
    it(`is undone when it is cancelled just after ${stopAt.asked} ${stopAt.target ?? ''}`, async () => {
      await account.release(FIRST);
      await account.run(SECOND, 'release.mjs', 'prepare', account.build(SECOND));
      account.change((all) => (all.stopAt = stopAt));
      const running = account.start(SECOND, 'release.mjs', 'go-live');
      const before = JSON.stringify(FIRST_LIVE);
      while (JSON.stringify(account.liveOrNothing()) === before) {
        await new Promise((later) => setTimeout(later, 20));
      }
      running.child.kill('SIGKILL');
      account.change((all) => (all.stopAt = null));

      const undone = await account.run(SECOND, 'release.mjs', 'undo');

      assert.ok(undone.ok, undone.output);
      assert.deepEqual(account.live(), FIRST_LIVE);
    });
  }

  it('leaves the app as the setup made it when the very first release fails', async () => {
    account.change((all) => (all.nextVersion = { broken: true }));

    const result = await account.release(FIRST);

    assert.ok(result.undone.ok, result.undone.output);
    assert.deepEqual(account.live(), { version: '1', page: undefined, icon: undefined });
  });

  it('says so loudly when undoing fails, but still puts back the other part', async () => {
    await account.release(FIRST);
    account.change((all) => (all.nextVersion = { broken: true }));
    await account.run(SECOND, 'release.mjs', 'prepare', account.build(SECOND));
    await account.run(SECOND, 'release.mjs', 'go-live');
    account.change((all) => (all.failAt = { asked: 'lambda update-alias', times: 1 }));

    const undone = await account.run(SECOND, 'release.mjs', 'undo');

    assert.ok(!undone.ok);
    assert.match(undone.output, /THE PREVIOUS VERSION IS NOT FULLY BACK/);
    assert.equal(account.live().page, FIRST);
  });

  it('is never undone once it works, even if a later step fails', async () => {
    await account.release(FIRST);

    const undone = await account.run(FIRST, 'release.mjs', 'undo');

    assert.match(undone.output, /nothing to undo/);
    assert.deepEqual(account.live(), FIRST_LIVE);
  });

  it('stays live when it cannot be put on the list, and then nothing is removed', async () => {
    await account.release(FIRST);
    account.change(
      (all) =>
        (all.failAt = {
          asked: 's3api put-object',
          target: `releases/${SECOND}/release.json`,
          times: 1,
        }),
    );

    const result = await account.release(SECOND);

    assert.ok(result.ok);
    assert.match(result.output, /::warning::.*could not be added to the list/);
    assert.match(result.output, /not on the list of releases, so nothing was removed/);
    assert.equal(account.live().page, SECOND);
    assert.ok(account.read().buckets.pages['main-00000002.js']);
  });
});
