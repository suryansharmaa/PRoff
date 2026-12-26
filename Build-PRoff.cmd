@echo off
setlocal
cd /d "%~dp0frontend"
call npm ci || exit /b 1
call npm test || exit /b 1
cd ..\backend
call mvnw.cmd clean verify || exit /b 1
echo Build and verification complete. Run Start-PRoff.cmd.
