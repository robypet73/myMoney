@echo off
rem Costruisce sul tuo PC, senza GitHub, l'installer di Windows (dist-installer\myMoney-Setup.exe) e l'APK Android (dist-android\myMoney-Portafogli.apk).
rem Tutto il lavoro lo fa costruisci.py (nella cartella principale): leggi li cosa serve.
rem   costruisci-installer.cmd            installer + APK
rem   costruisci-installer.cmd windows    solo l'installer
rem   costruisci-installer.cmd android    solo l'APK
rem Serve Python 3.9+ (https://www.python.org/downloads/, spunta "Add python.exe to PATH"); per l'APK anche Android Studio (SDK e JDK) e Node.js.
cd /d "%~dp0.."
where py >nul 2>nul
if %errorlevel%==0 (set PY=py -3) else (set PY=python)
%PY% --version >nul 2>nul || goto nopy

%PY% costruisci.py %*
set ESITO=%errorlevel%
echo.
if %ESITO%==0 (echo Fatto.) else (echo Qualcosa non e' andato: guarda il riepilogo qui sopra.)
pause
exit /b %ESITO%

:nopy
echo Python non trovato: installa Python 3.9 o piu' recente da https://www.python.org/downloads/ (spunta Add python.exe to PATH).
pause
exit /b 1
