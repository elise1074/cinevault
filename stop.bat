@echo off
setlocal
set "ROOT_DIR=%~dp0"
pushd "%ROOT_DIR%"
docker compose -f infra\docker\docker-compose.yml -f infra\docker\docker-compose.scale.yml down --remove-orphans
popd
