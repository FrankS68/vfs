@echo off
rem VFS mit dem installierten Java starten (ab Java 21) statt mit der
rem mitgelieferten Laufzeit von VFS.exe. Reihenfolge: JAVA_HOME, dann java im PATH.
rem Daten, Log und Secrets liegen wie bei VFS.exe unter %USERPROFILE%\.vfs.
rem Bewusst ohne Klammerbloecke: Pfade wie "C:\Program Files (x86)" brechen sie.
setlocal
set "VFS_JAR=%~dp0app\@JAR@"
set "VFS_JAVA=java"
if not defined JAVA_HOME goto check
set "VFS_JAVA_HOME=%JAVA_HOME%"
rem JAVA_HOME darf mit \ enden, sonst stuende im Pfad ...\\bin\java.exe
if "%VFS_JAVA_HOME:~-1%"=="\" set "VFS_JAVA_HOME=%VFS_JAVA_HOME:~0,-1%"
set "VFS_JAVA=%VFS_JAVA_HOME%\bin\java.exe"

:check
rem Version anzeigen: VFS braucht Java 21 oder neuer
echo Starte VFS mit "%VFS_JAVA%"
"%VFS_JAVA%" -version
if not errorlevel 1 goto start
echo.
echo Kein Java gefunden: JAVA_HOME setzen, Java 21 installieren oder VFS.exe benutzen.
pause
exit /b 1

:start
rem vfs.launcher: damit VFS diesen Starter im Explorer eintragen kann
"%VFS_JAVA%" "-Dvfs.launcher=%~f0" -jar "%VFS_JAR%" --spring.profiles.active=desktop %*
if not errorlevel 1 exit /b 0
echo.
echo VFS wurde mit Fehler beendet, die Ursache steht oben.
pause
exit /b 1
