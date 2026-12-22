@echo off
rem ServerCraft bootstrap (Windows): checks that Java 25+ is installed, builds the app
rem when needed, then opens the launcher window or runs a --headless command.
rem The container-runtime check is NOT here: the app itself does it, because the runtime
rem differs per OS (Docker Desktop on Windows, Podman or Docker on Linux).
setlocal

set "SCRIPT_DIRECTORY=%~dp0"
set "APPLICATION_SCRIPT=%SCRIPT_DIRECTORY%build\install\servercraft\bin\servercraft.bat"

where java >nul 2>nul
if errorlevel 1 (
    echo servercraft: Java 25 or newer is required, but 'java' was not found.
    echo   winget install EclipseAdoptium.Temurin.25.JDK
    echo   or download it from https://adoptium.net
    exit /b 1
)

java -version 2>&1 | findstr /C:"version \"25" >nul
if errorlevel 1 (
    java -version 2>&1 | findstr /R /C:"version \"[3-9][0-9]" >nul
    if errorlevel 1 (
        echo servercraft: Java 25 or newer is required. Found:
        java -version 2>&1 | findstr /C:"version"
        exit /b 1
    )
)

if not exist "%APPLICATION_SCRIPT%" (
    echo servercraft: building with gradlew installDist ^(the first run downloads Gradle and JavaFX^) ...
    cd /d "%SCRIPT_DIRECTORY%"
    call gradlew.bat --quiet installDist
    if errorlevel 1 exit /b 1
)

rem The app runs this same script when it starts the server at login ("Start when I
rem log in" in the server screen), so tell it where the script is.
set "SERVERCRAFT_LAUNCHER=%~f0"

call "%APPLICATION_SCRIPT%" %*
exit /b %ERRORLEVEL%
