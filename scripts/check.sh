#!/usr/bin/env bash
# Runs every check that a pull request gets, and says how each one went.
#
#   ./scripts/check.sh            everything
#   ./scripts/check.sh backend    one of them: backend, frontend, setup or e2e
#
# Docker must be running. Nothing here contacts AWS or Google.
set -euo pipefail

CFN_LINT_IMAGE="disc-inventory-cfn-lint:1.64.0" # Made from infra/tests/cfn-lint.Dockerfile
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

# AWS's template checker, for the region each part goes to.
lint_templates() {
  local region="$1"
  shift
  docker run --rm --network none --label disc-inventory=setup-checks \
    --volume "$root/infra:/infra:ro" "$CFN_LINT_IMAGE" --regions "$region" -- "$@"
}

check_setup() {
  docker build --quiet --tag "$CFN_LINT_IMAGE" \
    --file "$root/infra/tests/cfn-lint.Dockerfile" "$root/infra/tests" >/dev/null
  lint_templates us-east-2 /infra/storage.yaml /infra/app.yaml
  lint_templates us-east-1 /infra/firewall.yaml /infra/plan.yaml
  echo "The setup files pass AWS's template checker."
  "$root/scripts/node.sh" npm ci --no-audit --no-fund
  "$root/scripts/node.sh" npm run check
  "$root/scripts/node.sh" npm test
}

check_e2e() {
  "$root/scripts/e2e.sh"
  # What was just tested can also be put together for a release.
  local folder="$root/backend/target/package-check"
  rm -rf "$folder"
  "$root/scripts/release/package.sh" 0-0000000 "$folder"
  rm -r "$folder"
}

case "${1:-all}" in
  backend) check_backend; exit ;;
  frontend) check_frontend; exit ;;
  setup) check_setup; exit ;;
  e2e) check_e2e; exit ;;
  all) ;;
  *)
    echo "Choose backend, frontend, setup or e2e, or nothing for all of them." >&2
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
named "Setup" setup &
setup_job=$!

backend="passed"
frontend="passed"
setup="passed"
e2e="passed"
wait "$backend_job" || backend="FAILED"
wait "$frontend_job" || frontend="FAILED"

if [ "$backend" = "passed" ] && [ "$frontend" = "passed" ]; then
  # Tests exactly what the two checks above have just built.
  E2E_USE_EXISTING_BUILD=1 named "End-to-end" e2e || e2e="FAILED"
else
  e2e="NOT RUN, because an earlier check failed"
fi
wait "$setup_job" || setup="FAILED"

echo
echo "Back end:           $backend"
echo "Front end:          $frontend"
echo "Setup and releases: $setup"
echo "End-to-end:         $e2e"
[ "$backend" = "passed" ] && [ "$frontend" = "passed" ] && [ "$setup" = "passed" ] &&
  [ "$e2e" = "passed" ]
