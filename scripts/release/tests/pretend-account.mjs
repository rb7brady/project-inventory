import { spawn } from 'node:child_process';
import { mkdirSync, mkdtempSync, readFileSync, writeFileSync } from 'node:fs';
import { createServer } from 'node:http';
import { tmpdir } from 'node:os';
import { join } from 'node:path';

const SCRIPTS = new URL('..', import.meta.url).pathname;
const PRETEND = new URL('./pretend', import.meta.url).pathname;

/** A pretend AWS account with a live app, for one test. */
export class PretendAccount {
  constructor() {
    this.folder = mkdtempSync(join(tmpdir(), 'release-'));
    this.file = join(this.folder, 'account.json');
    this.write({
      asked: [],
      backEnd: { live: '1', allowedCopies: null, versions: { 1: { state: 'Active' } } },
      buckets: { pages: {}, packages: { 'setup/first-package.zip': { body: 'first' } } },
      alarms: ['disc-inventory-too-many-runs', 'disc-inventory-too-much-run-time'].map(
        (AlarmName) => ({ AlarmName, StateValue: 'OK' }),
      ),
    });
  }

  read() {
    return JSON.parse(readFileSync(this.file, 'utf8'));
  }

  write(account) {
    writeFileSync(this.file, JSON.stringify(account));
  }

  change(change) {
    const account = this.read();
    change(account);
    this.write(account);
  }

  /** Opens the live app, which shows whatever the account has live. */
  async open() {
    this.server = createServer((request, response) => {
      const { backEnd, buckets } = this.read();
      const live = backEnd.versions[backEnd.live];
      const answer = (status, body = '', headers = {}) => {
        response.writeHead(status, headers);
        response.end(body);
      };
      if (request.url === '/api/health') {
        answer(live.broken ? 502 : 200, '{"status":"ok"}');
      } else if (request.url === '/api/discs') {
        const reachesTheApp = request.headers.cookie?.includes('__Host-session=');
        if (live.open) {
          answer(200, '{"items":[]}', { 'x-request-id': 'abc' });
        } else {
          answer(401, '', reachesTheApp && !live.silent ? { 'x-request-id': 'abc' } : {});
        }
      } else {
        const page = buckets.pages['index.html'];
        answer(page ? 200 : 403, page?.body);
      }
    });
    await new Promise((ready) => this.server.listen(0, '127.0.0.1', ready));
    this.address = `http://127.0.0.1:${this.server.address().port}`;
  }

  close() {
    this.server?.close();
  }

  /** What package.sh makes, with other page files for each release. */
  build(id) {
    const folder = join(this.folder, `build-${id}`);
    mkdirSync(join(folder, 'pages'), { recursive: true });
    const number = id.split('-')[0].padStart(8, '0');
    const page = `<meta name="release" content="${id}"/><script src="main-${number}.js"></script>`;
    writeFileSync(join(folder, 'pages', 'index.html'), page);
    writeFileSync(join(folder, 'pages', `main-${number}.js`), `code of ${id}`);
    writeFileSync(join(folder, 'pages', 'favicon.svg'), `icon of ${id}`);
    writeFileSync(join(folder, 'package.zip'), `back end of ${id}`);
    writeFileSync(join(folder, 'release.json'), JSON.stringify({ id }));
    return folder;
  }

  /** Starts one script. Each release has its own work folder, as each run on GitHub does. */
  start(work, script, ...given) {
    const child = spawn(process.execPath, [join(SCRIPTS, script), ...given], {
      env: {
        PATH: `${PRETEND}:${process.env.PATH}`,
        PRETEND_AWS: this.file,
        PAUSE_MS: '1',
        RELEASE_WORK: join(this.folder, `work-${work}`),
        PAGES_BUCKET: 'pages',
        PACKAGES_BUCKET: 'packages',
        LIVE_ADDRESS: this.address ?? 'http://127.0.0.1:1',
        ...this.extra,
      },
    });
    let output = '';
    child.stdout.on('data', (text) => (output += text));
    child.stderr.on('data', (text) => (output += text));
    const ended = new Promise((done) =>
      child.on('close', (code) => done({ ok: code === 0, output })),
    );
    return { child, ended };
  }

  run(work, script, ...given) {
    return this.start(work, script, ...given).ended;
  }

  /** The steps of release.yml, in its order and with its conditions. */
  async release(id) {
    const ready = await this.run(id, 'release.mjs', 'prepare', this.build(id));
    return this.finish(id, ready);
  }

  /** The same for release-earlier.yml. */
  async goBack(id) {
    const work = `back-to-${id}`;
    return this.finish(work, await this.run(work, 'release.mjs', 'prepare-earlier', id), false);
  }

  async finish(work, ready, cleansUp = true) {
    const live = ready.ok ? await this.run(work, 'release.mjs', 'go-live') : { ok: false };
    if (!live.ok) {
      const undone = await this.run(work, 'release.mjs', 'undo');
      return { ok: false, output: ready.output + (live.output ?? ''), undone };
    }
    const cleaned = cleansUp ? await this.run(work, 'release.mjs', 'clean-up') : { output: '' };
    return { ok: true, output: ready.output + live.output + cleaned.output };
  }

  /** The same as live, or nothing while the pretend command is writing. */
  liveOrNothing() {
    try {
      return this.live();
    } catch {
      return this.lastSeen;
    }
  }

  /** What anyone sees: the back end's version and the pages. */
  live() {
    const { backEnd, buckets } = this.read();
    return {
      version: backEnd.live,
      page: /content="([^"]+)"/.exec(buckets.pages['index.html']?.body ?? '')?.[1],
      icon: buckets.pages['favicon.svg']?.body,
    };
  }
}
