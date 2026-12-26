@echo off
cd /d "%~dp0"
docker compose down
echo Your project database volume has been retained.
pause
