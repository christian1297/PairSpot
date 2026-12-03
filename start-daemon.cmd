@echo off
rem Starts the daemon after a phone reboot.
powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0scripts\start-daemon.ps1" %*
set rc=%errorlevel%
echo.
pause
exit /b %rc%
