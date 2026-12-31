@echo off
chcp 65001 >nul
cd /d "%~dp0"
where py >nul 2>nul && (set PY=py -3) || (set PY=python)
%PY% --version >nul 2>nul || (echo Python fehlt. Bitte von python.org installieren und erneut starten. & pause & exit /b 1)
if not exist umgebung\Scripts\python.exe (
  echo Erste Einrichtung, bitte kurz warten ...
  %PY% -m venv umgebung
  umgebung\Scripts\python -m pip install --quiet bleak pyserial
)
if /i not "%GEO3D_STILL%"=="1" start "" http://localhost:8787
:laufen
umgebung\Scripts\python geo3d_dienst.py %*
echo Dienst beendet, Neustart in 5 Sekunden. Zum Beenden Fenster schliessen.
timeout /t 5 /nobreak >nul
goto laufen
