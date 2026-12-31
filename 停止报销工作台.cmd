@echo off
cd /d "%~dp0."
node.exe scripts\workspace.mjs stop %*
if errorlevel 1 pause
