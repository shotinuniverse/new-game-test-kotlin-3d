@echo off
setlocal EnableDelayedExpansion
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
echo %VERSION%| findstr /r /c:"^[A-Za-z0-9._-][A-Za-z0-9._-]*$" >nul || (
    echo current.txt has an unsafe version name.
    pause
    exit /b 1
)
echo %VERSION%| findstr /c:".." >nul && (
    echo current.txt has an unsafe version name.
    pause
    exit /b 1
)
if "%VERSION:~-1%"=="." (
    echo current.txt has an unsafe version name.
    pause
    exit /b 1
)
if not exist "%ROOT%\versions\%VERSION%\lib\" call :recover
if /i "%LAUNCHER_RECOVER_ONLY%"=="1" exit /b 0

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

:recover
rem Restore the interrupted same-version install before any launcher class is loaded.
set "PREV="
set "MARKED=0"
set "UNMARKED=0"
set "UNMARKED_PREV="
pushd "%ROOT%\versions" >nul 2>&1
for /d %%d in (.update-*) do (
    if exist "%%d\previous\lib\" (
        set "MARK="
        if exist "%%d\previous\recover.version" set /p MARK=<"%%d\previous\recover.version"
        if "!MARK!"=="!VERSION!" (
            set /a MARKED+=1
            set "PREV=%ROOT%\versions\%%d\previous"
        )
        if not defined MARK (
            set /a UNMARKED+=1
            set "UNMARKED_PREV=%ROOT%\versions\%%d\previous"
        )
    )
)
popd >nul 2>&1
if %MARKED% GTR 1 exit /b 0
if %MARKED% EQU 0 (
    if %UNMARKED% NEQ 1 exit /b 0
    set "PREV=%UNMARKED_PREV%"
)
if not defined PREV exit /b 0
if exist "%ROOT%\versions\%VERSION%\lib\" exit /b 0
if exist "%ROOT%\versions\%VERSION%\" rmdir /s /q "%ROOT%\versions\%VERSION%"
if exist "%ROOT%\versions\%VERSION%\" exit /b 0
move "%PREV%" "%ROOT%\versions\%VERSION%" >nul
exit /b 0
