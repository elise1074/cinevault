@echo off
setlocal
set "ROOT_DIR=%~dp0"
pushd "%ROOT_DIR%"
call gradlew.bat check --no-daemon
if errorlevel 1 (popd & exit /b 1)
pushd apps\web
call pnpm install --frozen-lockfile && call pnpm audit --prod --audit-level=high && call pnpm audit --audit-level=critical && call pnpm codegen && call pnpm check && call pnpm lint && call pnpm test && call pnpm build
set ERR=%ERRORLEVEL%
popd
popd
exit /b %ERR%
