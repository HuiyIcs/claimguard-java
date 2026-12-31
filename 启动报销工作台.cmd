@echo off
cd /d "%~dp0."
node.exe scripts\workspace.mjs --from-desktop %*
if errorlevel 1 pause
