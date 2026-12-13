@echo off
rem Doppio clic: compila myMoney e crea in dist\v<versione>\ l'installer per Windows e l'APK per Android.
rem Tutto il lavoro lo fa costruisci.py (leggi li' cosa serve). Esempi:
rem   costruisci.cmd                     installer + APK con la versione del file VERSIONE
rem   costruisci.cmd --versione 1.3.0    cambia versione e costruisce
rem   costruisci.cmd windows             solo l'installer      costruisci.cmd android    solo l'APK
cd /d "%~dp0"
where py >nul 2>nul
if %errorlevel%==0 (set PY=py -3) else (set PY=python)
%PY% --version >nul 2>nul || goto nopy

%PY% costruisci.py %*
set ESITO=%errorlevel%
echo.
if %ESITO%==0 (echo Fatto: i file sono in dist.) else (echo Qualcosa non e' andato: guarda il riepilogo qui sopra e costruisci.log.)
pause
exit /b %ESITO%

:nopy
echo Python non trovato: installa Python 3.9 o piu' recente da https://www.python.org/downloads/ (spunta Add python.exe to PATH).
pause
exit /b 1
