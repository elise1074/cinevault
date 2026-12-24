@echo off
setlocal
set "ROOT_DIR=%~dp0"
pushd "%ROOT_DIR%"
node scripts\perf-benchmark.mjs %*
set ERR=%ERRORLEVEL%
popd
exit /b %ERR%
