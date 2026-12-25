#!/usr/bin/env bash
# Builds the app and runs it on this computer against the real Aurora database, which it only reads.
# Sign in to AWS first, with: aws login
# In the app, sign in with the owner's Google account.
# Stop the app with Control-C, so that Aurora can pause.
set -euo pipefail

root="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
settings="backend/config/aurora.properties"

if [ ! -f "$root/$settings" ]; then
  echo "The private settings are missing. Copy backend/config/aurora.example.properties to" >&2
  echo "$settings and put in your own values. Git ignores that file." >&2
  exit 1
fi
# Looks only for the names, and never shows a value.
missing=()
for name in owner-email google-client-id google-client-secret encryption-secret public-address; do
  if ! grep -qE "^[[:space:]]*sign-in\.$name[[:space:]]*[=:][[:space:]]*[^[:space:]]" \
    "$root/$settings"; then
    missing+=("sign-in.$name")
  fi
done
if ! grep -qE "^[[:space:]]*database\.user[[:space:]]*[=:][[:space:]]*inventory_app[[:space:]]*$" \
  "$root/$settings"; then
  missing+=("database.user=inventory_app")
fi
if [ "${#missing[@]}" -gt 0 ]; then
  echo "The app now needs a Google sign-in, and its own database account. Add these to" >&2
  echo "$settings, as backend/config/aurora.example.properties explains:" >&2
  printf '  %s\n' "${missing[@]}" >&2
  exit 1
fi
# shellcheck source=scripts/java21.sh
. "$root/scripts/java21.sh"

if [ ! -d "$root/frontend/node_modules" ]; then
  "$root/scripts/frontend.sh" npm ci
fi
"$root/scripts/frontend.sh" npm run build
"$root/backend/mvnw" -B -ntp -q -f "$root/backend/pom.xml" package -DskipTests

echo "Open http://localhost:8080 once the app has started, and sign in with Google."
# The settings file and the built front end are found from this folder.
cd "$root/backend"
exec "$java_command" -jar target/disc-inventory.jar --spring.profiles.active=aurora
