import { mkdirSync, readFileSync, writeFileSync } from 'node:fs';
import { dirname, extname, join } from 'node:path';
import { aws } from './aws.mjs';

/** The front end's builder puts a fingerprint of the contents in most names, as in main-AB12CD34.js. */
const NAMED_BY_CONTENTS = /-[A-Z0-9]{8}\.[a-z0-9]+$/;

const KINDS = {
  '.css': 'text/css; charset=utf-8',
  '.html': 'text/html; charset=utf-8',
  '.ico': 'image/x-icon',
  '.js': 'text/javascript; charset=utf-8',
  '.json': 'application/json',
  '.png': 'image/png',
  '.svg': 'image/svg+xml',
  '.txt': 'text/plain; charset=utf-8',
  '.webmanifest': 'application/manifest+json',
  '.woff2': 'font/woff2',
};

/** Such a file never changes, so versions never get in each other's way. */
export function isNamedByContents(name) {
  return NAMED_BY_CONTENTS.test(name);
}

/** Puts one page file where CloudFront finds it. */
export function putPage(bucket, name, path) {
  const kind = KINDS[extname(name)];
  if (!kind) {
    throw new Error(`The kind of ${name} is not known. Add it in scripts/release/lib/files.mjs.`);
  }
  // Browsers keep the first kind for a year, and always check the others for a newer one.
  const keep = isNamedByContents(name) ? 'public, max-age=31536000, immutable' : 'no-cache';
  putObject(bucket, name, path, ['--content-type', kind, '--cache-control', keep]);
}

export function putObject(bucket, key, path, more = []) {
  aws(['s3api', 'put-object', '--bucket', bucket, '--key', key, '--body', path, ...more]);
}

export function putJson(bucket, key, value, folder) {
  const path = join(folder, 'to-upload.json');
  mkdirSync(folder, { recursive: true });
  writeFileSync(path, JSON.stringify(value, null, 2));
  putObject(bucket, key, path, ['--content-type', 'application/json']);
}

export function getObject(bucket, key, path) {
  mkdirSync(dirname(path), { recursive: true });
  aws(['s3api', 'get-object', '--bucket', bucket, '--key', key, path]);
}

export function getJson(bucket, key, folder) {
  const path = join(folder, 'downloaded.json');
  getObject(bucket, key, path);
  return JSON.parse(readFileSync(path, 'utf8'));
}

export function removeObject(bucket, key) {
  aws(['s3api', 'delete-object', '--bucket', bucket, '--key', key]);
}

/** The names of everything in a bucket whose name starts like this. */
export function list(bucket, prefix = '') {
  const answer = aws(['s3api', 'list-objects-v2', '--bucket', bucket, '--prefix', prefix]);
  return (answer?.Contents ?? []).map((object) => object.Key);
}
