@echo off
rem VFS mit dem installierten Java starten (ab Java 21) statt mit der
rem mitgelieferten Laufzeit von VFS.exe. Reihenfolge: JAVA_HOME, dann java im PATH.
rem Daten, Log und Secrets liegen wie bei VFS.exe unter %USERPROFILE%\.vfs.
rem Bewusst ohne Klammerbloecke: Pfade wie "C:\Program Files (x86)" brechen sie.
setlocal
set "VFS_JAR=%~dp0app\@JAR@"
set "VFS_JAVA=java"
if defined JAVA_HOME set "VFS_JAVA=%JAVA_HOME%\bin\java.exe"

"%VFS_JAVA%" -version >nul 2>&1
if not errorlevel 1 goto start
echo Kein Java gefunden: JAVA_HOME setzen, Java 21 installieren oder VFS.exe benutzen.
pause
exit /b 1

:start
echo Starte VFS mit "%VFS_JAVA%"
rem vfs.launcher: damit VFS diesen Starter im Explorer eintragen kann
"%VFS_JAVA%" "-Dvfs.launcher=%~f0" -jar "%VFS_JAR%" --spring.profiles.active=desktop %*
if not errorlevel 1 exit /b 0
echo.
echo VFS wurde mit Fehler beendet. Bei UnsupportedClassVersionError ist das Java zu alt,
echo VFS braucht Java 21 oder neuer.
pause
exit /b 1
