#!/usr/bin/env bash
# Runs every check that a pull request gets, and says how each one went.
#
#   ./scripts/check.sh            everything
#   ./scripts/check.sh backend    one of them: backend, frontend or e2e
#
# Docker must be running. Nothing here contacts AWS.
set -euo pipefail

root="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"

check_backend() {
  # shellcheck source=scripts/java21.sh
  . "$root/scripts/java21.sh"
  "$root/backend/mvnw" -B -ntp -f "$root/backend/pom.xml" clean verify
}

check_frontend() {
  "$root/scripts/frontend.sh" npm ci --no-audit --no-fund
  "$root/scripts/frontend.sh" npm run format:check
  "$root/scripts/frontend.sh" npm run lint
  "$root/scripts/frontend.sh" npm test
  "$root/scripts/frontend.sh" npm run build
}

check_e2e() {
  "$root/scripts/e2e.sh"
}

case "${1:-all}" in
  backend) check_backend; exit ;;
  frontend) check_frontend; exit ;;
  e2e) check_e2e; exit ;;
  all) ;;
  *)
    echo "Choose backend, frontend or e2e, or nothing for all of them." >&2
    exit 2
    ;;
esac

# Runs one check as its own process, with its name in front of each line.
named() {
  "$root/scripts/check.sh" "$2" 2>&1 | while IFS= read -r line; do
    printf '%-10s | %s\n' "$1" "$line"
  done
}

named "Back end" backend &
backend_job=$!
named "Front end" frontend &
frontend_job=$!

backend="passed"
frontend="passed"
e2e="passed"
wait "$backend_job" || backend="FAILED"
wait "$frontend_job" || frontend="FAILED"

if [ "$backend" = "passed" ] && [ "$frontend" = "passed" ]; then
  # Tests exactly what the two checks above have just built.
  E2E_USE_EXISTING_BUILD=1 named "End-to-end" e2e || e2e="FAILED"
else
  e2e="NOT RUN, because an earlier check failed"
fi

echo
echo "Back end:   $backend"
echo "Front end:  $frontend"
echo "End-to-end: $e2e"
[ "$backend" = "passed" ] && [ "$frontend" = "passed" ] && [ "$e2e" = "passed" ]
