#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
COMPOSE_FILE="$ROOT_DIR/infra/docker/docker-compose.yml"

echo "Starting CineVault stack (8 containers)..."
docker compose -f "$COMPOSE_FILE" up --build -d

READY=0
for i in $(seq 1 45); do
  if curl -sf http://localhost:3000/ >/dev/null 2>&1; then
    READY=1
    break
  fi
  sleep 2
done

if [ "$READY" -ne 1 ]; then
  echo "ERROR: CineVault did not become ready at http://localhost:3000 within 90s." >&2
  docker compose -f "$COMPOSE_FILE" ps
  exit 1
fi

echo "CineVault is READY at http://localhost:3000 (GraphiQL at http://localhost:3000/graphiql)"
