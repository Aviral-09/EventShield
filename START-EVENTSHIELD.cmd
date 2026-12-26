@echo off
setlocal
cd /d "%~dp0"
where docker >nul 2>nul
if errorlevel 1 (
 echo Docker Desktop is not installed or not on PATH.
 echo Install and start Docker Desktop, then run this file again.
 pause
 exit /b 1
)
docker info >nul 2>nul
if errorlevel 1 (
 echo Start Docker Desktop and wait until it is ready, then run this file again.
 pause
 exit /b 1
)
docker compose up --build -d
if errorlevel 1 (
 echo Startup failed. Check the output above.
 pause
 exit /b 1
)
echo Waiting for EventShield...
powershell -NoProfile -Command "for ($i=0; $i -lt 80; $i++) { try { $r = curl.exe --noproxy '*' --max-time 2 -fsS 'http://127.0.0.1:18080/actuator/health' | ConvertFrom-Json; if ($r.status -eq 'UP') { exit 0 } } catch {}; Start-Sleep -Seconds 2 }; exit 1"
if errorlevel 1 (
 docker compose logs --tail=50
 echo EventShield did not become healthy; see logs above.
 pause
 exit /b 1
)
start "" http://127.0.0.1:18080
echo EventShield is ready. Use operator / local-admin-password on the dashboard.
pause
