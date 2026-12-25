#!/usr/bin/env bash
# Puts what was just built into one folder, ready to be released:
#
#   package.zip    the back end, for Lambda
#   pages/         the page files, with the release's number in index.html
#   release.json   the release's number
#
#   ./scripts/release/package.sh 12-abc1234 [folder]
#
# The folder is backend/target/release unless another is given, and must not be there yet.
set -euo pipefail

root="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
id="${1:-}"
folder="${2:-$root/backend/target/release}"

if ! [[ "$id" =~ ^[0-9]{1,8}-[0-9a-f]{7}$ ]]; then
  echo "Give the release a number and the start of its commit, such as 12-abc1234." >&2
  exit 2
fi
if [ -e "$folder" ]; then
  echo "$folder is already there. Remove it first." >&2
  exit 1
fi

app="$root/backend/target/disc-inventory.jar"
# The stand-in for Google, test helpers, and the owner's private settings file.
unwanted="$(unzip -Z1 "$app" | grep -iE 'StandIn|discinventory/testing/|/config/' || true)"
if [ -n "$unwanted" ]; then
  echo "The app holds something that is private or only for tests, so it cannot be released:" >&2
  echo "$unwanted" >&2
  exit 1
fi

mkdir -p "$folder/back-end"
cp "$app" "$folder/back-end/disc-inventory.jar"
cp "$root/backend/lambda/run.sh" "$folder/back-end/run.sh"
chmod 755 "$folder/back-end/run.sh"
(cd "$folder/back-end" && zip --quiet -X ../package.zip run.sh disc-inventory.jar)
rm -r "$folder/back-end"

cp -R "$root/frontend/dist/frontend/browser" "$folder/pages"
page="$root/frontend/dist/frontend/browser/index.html"
sed "s/<meta name=\"release\" content=\"development\"/<meta name=\"release\" content=\"$id\"/" \
  "$page" >"$folder/pages/index.html"
if ! grep -q "<meta name=\"release\" content=\"$id\"" "$folder/pages/index.html"; then
  echo "The release's number could not be put into index.html." >&2
  exit 1
fi

printf '{ "id": "%s" }\n' "$id" >"$folder/release.json"
echo "Release $id is ready in $folder"
