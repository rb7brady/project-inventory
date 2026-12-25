#!/usr/bin/env bash
# Runs the end-to-end tests: the whole app and a throwaway database, on a private Docker network
# with no way in or out. Everything is removed afterwards.
#
#   ./scripts/e2e.sh                          all tests
#   ./scripts/e2e.sh tests/disc-list.spec.ts  only these
#
# Set E2E_USE_EXISTING_BUILD=1 to test what was built last instead of building again.
set -euo pipefail

POSTGRES_IMAGE="postgres:17.12"
FLYWAY_IMAGE="flyway/flyway:13.15.0" # The same as in .github/workflows/migrate.yml
JAVA_IMAGE="eclipse-temurin:21.0.13.1_2-jre-noble"
PLAYWRIGHT_IMAGE="mcr.microsoft.com/playwright:v1.66.1-noble" # The same version as in e2e/package.json

root="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
run="disc-e2e-$$"
label="disc-inventory-e2e=$run"

if ! docker info >/dev/null 2>&1; then
  echo "Docker is not running. Start it, then try again." >&2
  exit 1
fi

if [ "${E2E_USE_EXISTING_BUILD:-}" != "1" ]; then
  # shellcheck source=scripts/java21.sh
  . "$root/scripts/java21.sh"
  "$root/backend/mvnw" -B -ntp -q -f "$root/backend/pom.xml" package -DskipTests
  if [ ! -d "$root/frontend/node_modules" ]; then
    "$root/scripts/frontend.sh" npm ci
  fi
  "$root/scripts/frontend.sh" npm run build
fi

remove_everything() {
  local result=$?
  if [ "$result" -ne 0 ] && docker inspect "$run-app" >/dev/null 2>&1; then
    echo "--- The end of the app's log ---" >&2
    docker logs --tail 60 "$run-app" >&2 || true
  fi
  local containers
  containers="$(docker ps --all --quiet --filter "label=$label")"
  if [ -n "$containers" ]; then
    # shellcheck disable=SC2086 # One word per container.
    docker rm --force --volumes $containers >/dev/null
  fi
  docker network rm "$run" >/dev/null 2>&1 || true
  exit "$result"
}
trap remove_everything EXIT
trap 'exit 130' INT TERM

in_playwright() {
  docker run --rm --init --ipc host --label "$label" --user "$(id -u):$(id -g)" \
    --env HOME=/tmp --env npm_config_cache=/work/.npm --env npm_config_update_notifier=false \
    --volume "$root/e2e:/work" --workdir /work "$@"
}

# Downloading needs the internet, so it happens outside the private network.
in_playwright "$PLAYWRIGHT_IMAGE" sh -c 'npm ci --no-audit --no-fund && npm run check'

DATABASE_PASSWORD="$(od -An -N16 -tx1 /dev/urandom | tr -d ' \n')"
export DATABASE_PASSWORD
docker network create --internal --label "$label" "$run" >/dev/null

POSTGRES_PASSWORD="$DATABASE_PASSWORD" docker run --detach --name "$run-db" --label "$label" \
  --network "$run" --network-alias db --env POSTGRES_DB=inventory --env POSTGRES_PASSWORD \
  "$POSTGRES_IMAGE" >/dev/null
tries=0
# Asks over the network, because the database answers locally before it is really ready.
until docker exec "$run-db" pg_isready --quiet --host 127.0.0.1 --username postgres; do
  tries=$((tries + 1))
  if [ "$tries" -ge 60 ]; then
    echo "The throwaway database did not start." >&2
    exit 1
  fi
  sleep 0.5
done

FLYWAY_DB_TOKEN="$DATABASE_PASSWORD" docker run --rm --label "$label" --network "$run" \
  --env FLYWAY_DB_URL=jdbc:postgresql://db:5432/inventory --env FLYWAY_DB_USER=postgres \
  --env FLYWAY_DB_TOKEN --volume "$root/db:/flyway/project:ro" "$FLYWAY_IMAGE" \
  -workingDirectory=/flyway/project -configFiles=/flyway/project/flyway.toml migrate

# Listens beyond its own container, which is safe only because nothing else is on this network.
docker run --detach --name "$run-app" --label "$label" --network "$run" \
  --network-alias disc-app --env DATABASE_PASSWORD \
  --volume "$root/backend/target/disc-inventory.jar:/app/disc-inventory.jar:ro" \
  --volume "$root/frontend/dist/frontend/browser:/app/frontend:ro" \
  "$JAVA_IMAGE" java -jar /app/disc-inventory.jar \
  --spring.profiles.active=local --server.address=0.0.0.0 \
  --web.extra-allowed-hosts=disc-app:8080 --web.frontend-folder=/app/frontend \
  --database.host=db --database.name=inventory --database.user=postgres >/dev/null

in_playwright --network "$run" --env APP_ADDRESS=http://disc-app:8080 \
  --env DATABASE_HOST=db --env DATABASE_USER=postgres --env DATABASE_PASSWORD \
  "$PLAYWRIGHT_IMAGE" npx playwright test "$@"
