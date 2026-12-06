@echo off
setlocal
rem Stable launcher entry. It is unpacked once and never updated: it reads current.txt
rem and starts the launcher from versions\<version>\lib.
set "ROOT=%~dp0"
if "%ROOT:~-1%"=="\" set "ROOT=%ROOT:~0,-1%"
if not exist "%ROOT%\current.txt" (
    echo current.txt is missing next to launcher.bat. Unpack the whole game archive.
    pause
    exit /b 1
)
set /p VERSION=<"%ROOT%\current.txt"

rem The launcher and the game need Java 21 or newer.
set "JAVA_EXE="
if defined JAVA_HOME if exist "%JAVA_HOME%\bin\java.exe" call :java21 "%JAVA_HOME%\bin\java.exe"
if not defined JAVA_EXE for /d %%d in ("%ProgramFiles%\Eclipse Adoptium\jdk-2*" "%ProgramFiles%\Java\jdk-2*" "%ProgramFiles%\Microsoft\jdk-2*" "%ProgramFiles%\Zulu\zulu-2*" "%ProgramFiles%\BellSoft\LibericaJDK-2*" "%ProgramFiles%\Amazon Corretto\jdk2*" "%ProgramFiles%\OpenJDK\jdk-2*") do if not defined JAVA_EXE call :java21 "%%~d\bin\java.exe"
if not defined JAVA_EXE for /f "delims=" %%j in ('where java.exe 2^>^nul') do if not defined JAVA_EXE call :java21 "%%j"
if not defined JAVA_EXE (
    echo Java 21 or newer is required. Install JDK 21 or point JAVA_HOME to it.
    pause
    exit /b 1
)

rem Without a console window: the launcher writes its log to launcher.log
set "LAUNCH_EXE=%JAVA_EXE%"
for %%j in ("%JAVA_EXE%") do if exist "%%~dpjjavaw.exe" set "LAUNCH_EXE=%%~dpjjavaw.exe"
start "" "%LAUNCH_EXE%" -cp "%ROOT%\versions\%VERSION%\lib\*" game.launcher.LauncherKt "%ROOT%" %*
endlocal
exit /b 0

:java21
rem Sets JAVA_EXE when %1 exists and reports Java 21 or newer
set "JV="
set "MAJOR="
if not exist "%~1" exit /b 0
rem The version goes through a file: a broken candidate may print nothing or even crash
set "PROBE=%TEMP%\launcher-java-%RANDOM%.txt"
"%~1" -version > "%PROBE%" 2>&1
for /f "tokens=3" %%v in ('findstr /i "version" "%PROBE%"') do set "JV=%%~v"
del "%PROBE%" >nul 2>&1
if not defined JV exit /b 0
rem Major version: the first number ("1.8.0_401" has it in the second token)
for /f "tokens=1,2 delims=." %%a in ("%JV%") do (
    if "%%a"=="1" (set "MAJOR=%%b") else (set "MAJOR=%%a")
)
if not defined MAJOR exit /b 0
echo %MAJOR%| findstr /r "^[0-9][0-9]*$" >nul || exit /b 0
if %MAJOR% GEQ 21 set "JAVA_EXE=%~1"
exit /b 0
