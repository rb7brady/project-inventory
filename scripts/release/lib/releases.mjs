import { getJson, list, putJson } from './files.mjs';

/** How many releases can be gone back to. */
export const KEPT = 5;

const ID = /^[0-9]{1,8}-[0-9a-f]{7}$/;
const RECORD = /^releases\/([^/]+)\/release\.json$/;

export function checkId(id) {
  if (!ID.test(id ?? '')) {
    throw new Error(`"${id}" is not the number of a release. One looks like 12-abc1234.`);
  }
  return id;
}

export function folderOf(id) {
  return `releases/${checkId(id)}`;
}

/** Written only once a release works, so every release on the list can be gone back to. */
export function record(bucket, release, folder) {
  const entry = { ...release, releasedAt: new Date().toISOString() };
  putJson(bucket, `${folderOf(release.id)}/release.json`, entry, folder);
}

/** Every release on the list, the latest first. */
export function readAll(bucket, folder) {
  return list(bucket, 'releases/')
    .filter((key) => RECORD.test(key))
    .map((key) => getJson(bucket, key, folder))
    .sort((one, other) => other.releasedAt.localeCompare(one.releasedAt));
}
