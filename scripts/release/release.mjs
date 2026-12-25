// The steps of a release, each run on its own by .github/workflows/release.yml or
// release-earlier.yml. What one step finds out is kept in a small file for the next ones.
//
//   node scripts/release/release.mjs prepare <folder>      a new release, made by package.sh
//   node scripts/release/release.mjs prepare-earlier <id>  one of the last 5 releases
//   node scripts/release/release.mjs go-live               changes the live app, and checks it
//   node scripts/release/release.mjs undo                  puts the previous version back, if needed
//   node scripts/release/release.mjs clean-up              removes what the last 5 do not use
import {
  appendFileSync,
  existsSync,
  mkdirSync,
  readdirSync,
  readFileSync,
  writeFileSync,
} from 'node:fs';
import { join, relative } from 'node:path';
import { required } from './lib/aws.mjs';
import * as backEnd from './lib/back-end.mjs';
import * as files from './lib/files.mjs';
import { checkLive } from './lib/live-check.mjs';
import * as releases from './lib/releases.mjs';

const WORK = process.env.RELEASE_WORK ?? 'release-work';
const NOTES = join(WORK, 'notes.json');
const FIRST_PAGE = 'index.html';
/** infra/app.yaml names version 1, so it always stays. */
const MADE_BY_SETUP = '1';

const steps = {
  prepare,
  'prepare-earlier': prepareEarlier,
  'go-live': goLive,
  undo,
  'clean-up': cleanUp,
};

/** Puts everything in place beside the live version. Nobody sees any of it yet. */
async function prepare(folder) {
  const pages = required('PAGES_BUCKET');
  const packages = required('PACKAGES_BUCKET');
  const { id } = JSON.parse(readFileSync(join(folder, 'release.json'), 'utf8'));
  const kept = releases.folderOf(id);
  backEnd.refuseIfSwitchedOff();

  const names = filesIn(join(folder, 'pages'));
  const pageFiles = names.filter(files.isNamedByContents);
  const fixedFiles = names.filter((name) => !files.isNamedByContents(name));
  if (!fixedFiles.includes(FIRST_PAGE)) {
    throw new Error(`The release has no ${FIRST_PAGE}.`);
  }
  for (const name of pageFiles) {
    files.putPage(pages, name, join(folder, 'pages', name));
  }
  for (const name of fixedFiles) {
    files.putObject(packages, `${kept}/pages/${name}`, join(folder, 'pages', name));
  }
  files.putObject(packages, `${kept}/package.zip`, join(folder, 'package.zip'));

  const version = await backEnd.publish(packages, `${kept}/package.zip`, id);
  await backEnd.waitUntilReady(version, WORK);
  await backEnd.selfCheck(version, WORK);
  keepNotes({ release: { id, version, pageFiles, fixedFiles } });
  console.log(`Release ${id} is ready as version ${version}.`);
}

/** Gets one of the last releases ready again. The database stays as it is. */
async function prepareEarlier(id) {
  releases.checkId(id);
  backEnd.refuseIfSwitchedOff();
  const last = releases.readAll(required('PACKAGES_BUCKET'), WORK).slice(0, releases.KEPT);
  const chosen = last.find((release) => release.id === id);
  if (!chosen) {
    const choices = last.map((release) => release.id).join(', ') || 'none yet';
    throw new Error(`Release ${id} is not one of the last ${releases.KEPT}: ${choices}.`);
  }
  if (backEnd.liveVersion() === chosen.version) {
    throw new Error(`Release ${id} is already live.`);
  }
  await backEnd.waitUntilReady(chosen.version, WORK);
  await backEnd.selfCheck(chosen.version, WORK);
  const { version, pageFiles, fixedFiles } = chosen;
  keepNotes({ release: { id, version, pageFiles, fixedFiles } });
}

/** From here on the live app changes, so everything needed to undo it is written down first. */
async function goLive() {
  const { release } = readNotes();
  const pages = required('PAGES_BUCKET');
  const packages = required('PACKAGES_BUCKET');

  const there = files.list(pages);
  const previousFiles = release.fixedFiles.map((name) => {
    const path = there.includes(name) ? join(WORK, 'previous', name) : null;
    if (path) {
      files.getObject(pages, name, path);
    }
    return { name, path };
  });
  const next = release.fixedFiles.map((name) => {
    const path = join(WORK, 'next', name);
    files.getObject(packages, `${releases.folderOf(release.id)}/pages/${name}`, path);
    return { name, path };
  });
  const previous = { version: backEnd.liveVersion(), files: previousFiles };
  keepNotes({ release, previous, state: 'going-live' });

  backEnd.makeLive(release.version);
  replacePages(pages, next);
  await checkLive(release.id);
  keepNotes({ release, previous, state: 'live' });
  console.log(`Release ${release.id} is live.`);

  // It works, so from here on nothing is undone.
  try {
    releases.record(packages, release, WORK);
    tellTheOwner(releases.readAll(packages, WORK).slice(0, releases.KEPT));
  } catch (error) {
    warn(`Release ${release.id} works, but could not be added to the list: ${error.message}`);
  }
}

/** Runs after any failure or cancelled run. Does nothing unless the live app was being changed. */
async function undo() {
  const { state, previous } = existsSync(NOTES) ? readNotes() : {};
  if (state !== 'going-live') {
    console.log('The live app was not being changed, so there is nothing to undo.');
    return;
  }
  const problems = [];
  // Each part is tried even if the other fails.
  try {
    backEnd.makeLive(previous.version);
  } catch (error) {
    problems.push(error.message);
  }
  try {
    replacePages(required('PAGES_BUCKET'), previous.files);
  } catch (error) {
    problems.push(error.message);
  }
  if (problems.length > 0) {
    throw new Error(`THE PREVIOUS VERSION IS NOT FULLY BACK. ${problems.join(' ')}`);
  }
  await checkLive(releaseIn(previous.files));
  keepNotes({ ...readNotes(), state: 'undone' });
  console.log(`Version ${previous.version} is live again, and it works.`);
}

/** Removes old versions and files. Never what is live, and never the function itself. */
async function cleanUp() {
  const pages = required('PAGES_BUCKET');
  const packages = required('PACKAGES_BUCKET');
  const kept = releases.readAll(packages, WORK).slice(0, releases.KEPT);
  const live = backEnd.liveVersion();
  if (!kept.some((release) => release.version === live)) {
    warn('The live version is not on the list of releases, so nothing was removed.');
    return;
  }

  const versions = [MADE_BY_SETUP, live, ...kept.map((release) => release.version)];
  for (const version of backEnd.allVersions()) {
    if (!versions.includes(version)) {
      tryTo(`remove version ${version}`, () => backEnd.removeVersion(version));
    }
  }
  const names = kept.flatMap((release) => [...release.pageFiles, ...release.fixedFiles]);
  for (const name of files.list(pages)) {
    if (!names.includes(name)) {
      tryTo(`remove the page file ${name}`, () => files.removeObject(pages, name));
    }
  }
  const folders = kept.map((release) => `${releases.folderOf(release.id)}/`);
  const old = files
    .list(packages, 'releases/')
    .filter((key) => !folders.some((folder) => key.startsWith(folder)))
    // The entry on the list goes first, so that no half-removed release can be chosen.
    .sort((one, other) => other.endsWith('/release.json') - one.endsWith('/release.json'));
  for (const key of old) {
    tryTo(`remove ${key}`, () => files.removeObject(packages, key));
  }
}

/** The first page goes last, because it leads to all the others. */
function replacePages(bucket, pages) {
  const lastIsFirstPage = (one, other) => (one.name === FIRST_PAGE) - (other.name === FIRST_PAGE);
  for (const { name, path } of [...pages].sort(lastIsFirstPage)) {
    if (path) {
      files.putPage(bucket, name, path);
    } else {
      files.removeObject(bucket, name);
    }
  }
}

/** The number of the release these pages are from, or nothing if there were none yet. */
function releaseIn(pages) {
  const path = pages.find((page) => page.name === FIRST_PAGE)?.path;
  return path
    ? /<meta name="release" content="([^"]+)"/.exec(readFileSync(path, 'utf8'))?.[1]
    : undefined;
}

function filesIn(folder) {
  return readdirSync(folder, { recursive: true, withFileTypes: true })
    .filter((entry) => entry.isFile())
    .map((entry) => relative(folder, join(entry.parentPath, entry.name)))
    .sort();
}

function keepNotes(notes) {
  mkdirSync(WORK, { recursive: true });
  writeFileSync(NOTES, JSON.stringify(notes, null, 2));
}

function readNotes() {
  return JSON.parse(readFileSync(NOTES, 'utf8'));
}

function tryTo(what, action) {
  try {
    action();
    console.log(`Done: ${what}.`);
  } catch (error) {
    warn(`Could not ${what}: ${error.message}`);
  }
}

/** Shown on the run's page on GitHub, without failing it. */
function warn(message) {
  console.log(`::warning::${message.replaceAll('\n', ' ')}`);
}

function tellTheOwner(last) {
  const lines = [
    '### The last releases',
    '',
    'To go back, run "Release an earlier version" with one of these numbers.',
    '',
    ...last.map(
      ({ id, releasedAt }, index) => `- \`${id}\` from ${releasedAt}${index ? '' : ' (live)'}`,
    ),
  ];
  console.log(lines.join('\n'));
  if (process.env.GITHUB_STEP_SUMMARY) {
    appendFileSync(process.env.GITHUB_STEP_SUMMARY, lines.join('\n') + '\n');
  }
}

const [name, ...given] = process.argv.slice(2);
if (!Object.hasOwn(steps, name ?? '')) {
  console.error(`Choose one of: ${Object.keys(steps).join(', ')}.`);
  process.exit(2);
}
try {
  await steps[name](...given);
} catch (error) {
  console.error(`::error::${error.message.replaceAll('\n', ' ')}`);
  process.exit(1);
}
