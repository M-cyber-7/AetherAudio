@echo off
rem Starts Aether Audio. Double-click this file. The window stays open only if something is wrong.
cd /d "%~dp0"

if not exist "AetherAudio.jar" (
    echo AetherAudio.jar was not found next to this file.
    echo Run build.bat first, or copy AetherAudio.jar into this folder.
    echo.
    pause
    exit /b 1
)

where java >nul 2>&1
if errorlevel 1 (
    echo Java was not found on this computer.
    echo Install Java 11 or newer ^(for example Temurin from adoptium.net^) and try again.
    echo.
    pause
    exit /b 1
)

rem Java major version check (needs 11 or newer)
set "JVER="
for /f "tokens=3" %%v in ('java -version 2^>^&1 ^| findstr /i "version"') do if not defined JVER set "JVER=%%~v"
set "JMAJ=%JVER:~0,2%"
if "%JVER:~0,2%"=="1." set "JMAJ=8"
for /f "delims=." %%m in ("%JVER%") do set "JMAJ=%%m"
if "%JVER:~0,2%"=="1." set "JMAJ=8"
if %JMAJ% LSS 11 (
    echo Your Java is version %JVER%, but Aether Audio needs Java 11 or newer.
    echo Install a newer Java ^(for example Temurin from adoptium.net^) and try again.
    echo.
    pause
    exit /b 1
)

where javaw >nul 2>&1
if errorlevel 1 (
    java -jar "AetherAudio.jar"
    if errorlevel 1 pause
    exit /b
)
start "" javaw -jar "AetherAudio.jar"
