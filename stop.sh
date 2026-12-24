#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
docker compose -f "$ROOT_DIR/infra/docker/docker-compose.yml" -f "$ROOT_DIR/infra/docker/docker-compose.scale.yml" down --remove-orphans
echo "CineVault stack stopped."
