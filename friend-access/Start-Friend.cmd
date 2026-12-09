@echo off
setlocal
cd /d "%~dp0"
powershell.exe -NoProfile -ExecutionPolicy Bypass -File "..\scripts\Start.ps1" -ServerOnly
if errorlevel 1 exit /b 1
node.exe access.cjs status >nul 2>nul
if not errorlevel 1 (
  type Friend-Invite.txt
  pause
  exit /b 0
)
echo Starting friend access. Keep this window open. The address is in Friend-Invite.txt.
node.exe access.cjs
if errorlevel 1 pause
