@echo off
setlocal
cd /d "%~dp0"
set "APP=%CD%\backend\target\PRoff.jar"
if not exist "%APP%" (
  echo Run Build-PRoff.cmd first.
  pause
  exit /b 1
)
where java >nul 2>&1 || (
  echo Java 21 is required.
  pause
  exit /b 1
)
cd backend
if not exist .env if not defined GEMINI_API_KEY (
  echo Configure backend\.env as described in README.md before starting.
  pause
  exit /b 1
)
where docker >nul 2>&1 && docker start proff-db >nul 2>&1
echo Open http://127.0.0.1:8080 after startup. Press Ctrl+C here to stop.
java -jar "%APP%" --server.port=8080
if errorlevel 1 pause
