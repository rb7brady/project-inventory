#!/usr/bin/env bash
# Runs a command in the front end folder, inside a Node container.
# Example: ./scripts/frontend.sh npm test
set -euo pipefail

NODE_IMAGE="node:24.24.0-bookworm-slim"
root="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"

if [ "$#" -eq 0 ]; then
  echo "Say what to run, for example: ./scripts/frontend.sh npm test" >&2
  exit 2
fi
if ! docker info >/dev/null 2>&1; then
  echo "Docker is not running. Start it, then try again." >&2
  exit 1
fi

options=(--rm --init --label disc-inventory=frontend)
if [ -t 0 ] && [ -t 1 ]; then
  options+=(--interactive --tty)
fi
if [ "$*" = "npm start" ]; then
  # Only this computer can open the live server.
  options+=(--publish 127.0.0.1:4200:4200)
fi

exec docker run "${options[@]}" \
  --user "$(id -u):$(id -g)" \
  --env HOME=/tmp \
  --env CI="${CI:-}" \
  --env NG_CLI_ANALYTICS=false \
  --env npm_config_cache=/work/.npm \
  --env npm_config_update_notifier=false \
  --volume "$root/frontend:/work" \
  --workdir /work \
  "$NODE_IMAGE" "$@"
