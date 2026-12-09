@echo off
setlocal
cd /d "%~dp0"
node.exe access.cjs stop
if errorlevel 1 pause
