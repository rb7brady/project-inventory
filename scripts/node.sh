#!/usr/bin/env bash
# Runs a command for the tests of the setup files and release scripts, inside a Node container. It
# sees only the parts of the project those tests read, and nothing private.
# Example: ./scripts/node.sh npm test
set -euo pipefail

NODE_IMAGE="node:24.24.0-bookworm-slim" # The same as in scripts/frontend.sh
root="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"

exec docker run --rm --init --label disc-inventory=setup-checks \
  --user "$(id -u):$(id -g)" \
  --env HOME=/tmp \
  --env npm_config_cache=/work/infra/tests/.npm \
  --env npm_config_update_notifier=false \
  --volume "$root/infra:/work/infra" \
  --volume "$root/scripts:/work/scripts" \
  --volume "$root/.github:/work/.github:ro" \
  --volume "$root/backend/src/main:/work/backend/src/main:ro" \
  --workdir /work/infra/tests \
  "$NODE_IMAGE" "$@"
