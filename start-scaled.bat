@echo off
setlocal enabledelayedexpansion
set "ROOT_DIR=%~dp0"
pushd "%ROOT_DIR%"
docker compose -f infra\docker\docker-compose.yml -f infra\docker\docker-compose.scale.yml up --build -d
if errorlevel 1 (popd & exit /b 1)
set READY=0
for /L %%i in (1,1,60) do (
  curl -sf http://localhost:3000/ >nul 2>&1 && (
    set READY=1
    goto :done
  )
  timeout /t 2 /nobreak >nul
)
:done
if not "!READY!"=="1" (
  echo ERROR: CineVault scaled stack did not become ready within 120s.
  docker compose -f infra\docker\docker-compose.yml -f infra\docker\docker-compose.scale.yml ps
  popd
  exit /b 1
)
echo CineVault scaled stack is READY at http://localhost:3000
popd
