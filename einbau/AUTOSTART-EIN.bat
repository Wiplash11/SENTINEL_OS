@echo off
chcp 65001 >nul
set "ZIEL=%APPDATA%\Microsoft\Windows\Start Menu\Programs\Startup\GEO-3D-Dienst.bat"
> "%ZIEL%" echo @echo off
>> "%ZIEL%" echo chcp 65001 ^>nul
>> "%ZIEL%" echo set GEO3D_STILL=1
>> "%ZIEL%" echo start "GEO-3D Dienst" /min "%~dp0START.bat" %*
echo GEO-3D startet ab jetzt bei jeder Windows-Anmeldung.
pause
