import assert from 'node:assert/strict';
import { existsSync } from 'node:fs';
import { beforeEach, describe, it } from 'node:test';
import { PretendAccount } from './pretend-account.mjs';

describe("the owner's actions", () => {
  let account;

  beforeEach(() => {
    account = new PretendAccount();
  });

  it('ending all sign-ins stores a new secret, encrypted, and never shows it', async () => {
    const first = await account.run('a', 'owner-actions.mjs', 'end-all-sign-ins');
    const { parameter, parameterOnCommandLine, inputFile } = account.read();
    await account.run('b', 'owner-actions.mjs', 'end-all-sign-ins');

    assert.ok(first.ok, first.output);
    assert.equal(parameter.Name, '/disc-inventory/encryption-secret');
    assert.equal(parameter.Type, 'SecureString');
    assert.equal(parameter.Overwrite, true);
    assert.equal(Buffer.from(parameter.Value, 'base64').length, 32);
    assert.notEqual(account.read().parameter.Value, parameter.Value);
    assert.ok(!first.output.includes(parameter.Value));
    assert.equal(parameterOnCommandLine, false);
    assert.equal(inputFile.mode, 0o600);
    assert.ok(!existsSync(inputFile.path));
  });

  it('the secret does not show when storing it fails either', async () => {
    account.change((all) => (all.failAt = { asked: 'ssm put-parameter', times: 1 }));

    const result = await account.run('a', 'owner-actions.mjs', 'end-all-sign-ins');

    assert.ok(!result.ok);
    // The pretend command repeats what it was given, to see whether that is hidden.
    assert.match(result.output, /"Value":"\[secret\]"/);
    assert.ok(!existsSync(account.read().inputFile.path));
  });

  it('turning on allows the app to run again', async () => {
    account.change(({ backEnd }) => (backEnd.allowedCopies = 0));

    const result = await account.run('a', 'owner-actions.mjs', 'turn-on');

    assert.ok(result.ok, result.output);
    assert.equal(account.read().backEnd.allowedCopies, null);
  });

  for (const [index, state] of [
    [0, 'ALARM'],
    [1, 'ALARM'],
    [1, 'INSUFFICIENT_DATA'],
    [0, undefined],
  ]) {
    it(`turning on is refused while alarm ${index + 1} is ${state ?? 'missing'}`, async () => {
      account.change((all) => {
        all.backEnd.allowedCopies = 0;
        if (state) {
          all.alarms[index].StateValue = state;
        } else {
          all.alarms.splice(index, 1);
        }
      });

      const result = await account.run('a', 'owner-actions.mjs', 'turn-on');

      assert.ok(!result.ok);
      assert.match(result.output, /stays off/);
      assert.equal(account.read().backEnd.allowedCopies, 0);
    });
  }

  it('anything else is refused', async () => {
    assert.ok(!(await account.run('a', 'owner-actions.mjs', 'toString')).ok);
  });
});

describe('the warning before going back', () => {
  async function warningFor(added, id = '3-3333333') {
    const account = new PretendAccount();
    account.extra = added === undefined ? {} : { PRETEND_GIT: added };
    return account.run('a', 'migrations-since.mjs', id);
  }

  it('names the migrations added since', async () => {
    const result = await warningFor('db/migrations/V7__a.sql\ndb/migrations/V8__b.sql\n');

    assert.ok(result.ok);
    assert.match(result.output, /^::warning::2 added .*V7__a\.sql, .*V8__b\.sql/);
  });

  it('says when there are none', async () => {
    const result = await warningFor('');

    assert.ok(result.ok);
    assert.match(result.output, /^No migration was added/);
  });

  it('stops for a release that this repo does not know', async () => {
    assert.ok(!(await warningFor(undefined)).ok);
    assert.ok(!(await warningFor('', '--output=x')).ok);
  });
});
