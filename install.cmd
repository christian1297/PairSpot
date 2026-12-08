@echo off
rem Builds, reinstalls PairSpot (optionally the Starter) and starts the daemon.
powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0scripts\install.ps1" %*
set rc=%errorlevel%
echo.
pause
exit /b %rc%
