import assert from 'node:assert/strict';
import { after, before, describe, it } from 'node:test';
import { PretendAccount } from './pretend-account.mjs';

const ids = [1, 2, 3, 4, 5, 6, 7].map((number) => `${number}-${String(number).repeat(7)}`);

/** After seven releases. Version 1 is the setup's, so release 1 is version 2, and so on. */
describe('after seven releases', () => {
  let account;

  before(async () => {
    account = new PretendAccount();
    await account.open();
    for (const id of ids) {
      const result = await account.release(id);
      assert.ok(result.ok, result.output);
    }
  });

  after(() => account.close());

  it('only what the last 5 use is kept, and what the setup made', () => {
    const { backEnd, buckets } = account.read();

    assert.deepEqual(Object.keys(backEnd.versions), ['1', '4', '5', '6', '7', '8']);
    assert.deepEqual(
      Object.keys(buckets.pages).filter((name) => name.startsWith('main-')),
      ['3', '4', '5', '6', '7'].map((number) => `main-0000000${number}.js`),
    );
    const releases = Object.keys(buckets.packages).filter((key) => key.endsWith('/release.json'));
    assert.deepEqual(
      releases,
      ids.slice(2).map((id) => `releases/${id}/release.json`),
    );
    assert.ok(buckets.packages['setup/first-package.zip']);
    assert.ok(!backEnd.removed);
  });

  it('a release that is gone cannot be chosen', async () => {
    const result = await account.goBack(ids[0]);

    assert.ok(!result.ok);
    assert.match(result.output, /not one of the last 5: 7-7777777, 6-6666666/);
    assert.equal(account.live().page, ids[6]);
  });

  for (const made of ['', '../1-aaaaaaa', '1-aaaaaaa; ls', '$(ls)', '12']) {
    it(`"${made}" is not taken as a release`, async () => {
      const result = await account.goBack(made);

      assert.ok(!result.ok);
      assert.match(result.output, /is not the number of a release/);
    });
  }

  it('the one that is live already is not released again', async () => {
    assert.match((await account.goBack(ids[6])).output, /already live/);
  });

  it('going back brings the version and its pages, even after its saved copy was deleted', async () => {
    account.change(({ backEnd }) => (backEnd.versions[5].state = 'Inactive'));

    const result = await account.goBack(ids[3]);

    assert.ok(result.ok, result.output);
    assert.deepEqual(account.live(), { version: '5', page: ids[3], icon: `icon of ${ids[3]}` });
  });

  it('going back is undone when it does not work', async () => {
    const before = account.live();
    account.change(({ backEnd }) => (backEnd.versions[6].broken = true));

    const result = await account.goBack(ids[4]);

    assert.ok(!result.ok);
    assert.ok(result.undone.ok, result.undone.output);
    assert.deepEqual(account.live(), before);
  });

  it('the next cleanup keeps the version gone back to', async () => {
    const result = await account.release('8-8888888');

    assert.ok(result.ok, result.output);
    const { versions, live } = account.read().backEnd;
    assert.equal(live, '9');
    assert.ok(versions[5], 'release 4 was the last one used before this');
  });

  it('a cleanup that fails only warns', async () => {
    account.change((all) => (all.failAt = { asked: 'lambda delete-function', times: 9 }));

    const result = await account.release('9-9999999');

    assert.ok(result.ok);
    assert.match(result.output, /::warning::Could not remove version/);
    assert.equal(account.live().page, '9-9999999');
  });
});
