@echo off
rem Builds PairSpot and signs it with a throwaway key.
powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0scripts\build.ps1" %*
set rc=%errorlevel%
echo.
pause
exit /b %rc%
