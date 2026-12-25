import assert from 'node:assert/strict';
import { spawnSync } from 'node:child_process';
import { mkdtempSync, readFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { describe, it } from 'node:test';

const SCRIPT = new URL('../../scripts/setup/preview.sh', import.meta.url).pathname;
const PRETEND = new URL('./pretend', import.meta.url).pathname;

function preview(...changes) {
  const log = join(mkdtempSync(join(tmpdir(), 'preview-')), 'log');
  const env = { PATH: `${PRETEND}:${process.env.PATH}`, PRETEND_LOG: log };
  if (changes.length > 0) {
    env.PRETEND_CHANGES = changes.map((change) => change.join('\t')).join('\n');
  }
  const { status, stdout, stderr } = spawnSync('bash', [SCRIPT], { encoding: 'utf8', env });
  return { ok: status === 0, output: stdout + stderr, asked: readFileSync(log, 'utf8') };
}

describe('previewing a change to the setup', () => {
  it('shows an ordinary change, keeps the private values, and changes nothing itself', () => {
    const { ok, output, asked } = preview(
      ['Modify', 'CrashesAlarm', 'False', 'Threshold'],
      ['Modify', 'BackEnd', 'False', 'Environment,MemorySize'],
    );

    assert.ok(ok, output);
    assert.match(output, /CrashesAlarm/);
    assert.match(output, /execute-change-set/);
    assert.match(asked, /ParameterKey=OwnerEmail,UsePreviousValue=true/);
    assert.doesNotMatch(asked, /execute-change-set|update-stack|deploy/);
  });

  for (const change of [
    ['Modify', 'BackEnd', 'False', 'Code'],
    ['Modify', 'BackEnd', 'False', 'Environment,Code'],
    ['Modify', 'BackEnd', 'False', '-'],
    ['Modify', 'BackEnd', 'Conditional', 'Environment'],
    ['Remove', 'BackEnd', '-', '-'],
    ['Modify', 'Live', 'False', 'FunctionVersion'],
    ['Modify', 'FirstVersion', 'True', 'Description'],
  ]) {
    it(`stops at: ${change.join(' ')}`, () => {
      const { ok, output, asked } = preview(['Add', 'Something', '-', '-'], change);

      assert.ok(!ok);
      assert.match(output, /Stopped\. This would touch what only releases may change/);
      assert.match(asked, /delete-change-set/);
    });
  }

  it('says why when there is nothing to change', () => {
    const { ok, output, asked } = preview();

    assert.ok(!ok);
    assert.match(output, /didn't contain changes/);
    assert.match(asked, /delete-change-set/);
  });
});
