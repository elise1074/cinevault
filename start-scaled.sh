#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
BASE_FILE="$ROOT_DIR/infra/docker/docker-compose.yml"
SCALE_FILE="$ROOT_DIR/infra/docker/docker-compose.scale.yml"

echo "Starting CineVault horizontally scaled stack (10 containers: 2x catalog, 2x worker)..."
docker compose -f "$BASE_FILE" -f "$SCALE_FILE" up --build -d

READY=0
for i in $(seq 1 60); do
  if curl -sf http://localhost:3000/ >/dev/null 2>&1; then
    READY=1
    break
  fi
  sleep 2
done

if [ "$READY" -ne 1 ]; then
  echo "ERROR: CineVault scaled stack did not become ready at http://localhost:3000 within 120s." >&2
  docker compose -f "$BASE_FILE" -f "$SCALE_FILE" ps
  exit 1
fi

echo "CineVault scaled stack is READY at http://localhost:3000"
