@echo off
rem Builds release\<version>\AetherAudio.jar and its starters (needs a JDK 11+ on PATH).
rem Everything stays inside this folder. The version is App.VERSION.
setlocal
cd /d "%~dp0"
if exist build rmdir /s /q build
mkdir build\classes
set CP=lib\flatlaf-3.5.4.jar
set "VER="
for /f tokens^=2^ delims^=^" %%v in ('findstr /c:"String VERSION = " src\main\java\aether\App.java') do set "VER=%%v"
if not defined VER goto :fail
set "OUT=release\%VER%"
if not exist "%OUT%" mkdir "%OUT%"
javac --release 11 -encoding UTF-8 -Xlint:deprecation -cp %CP% -d build\classes src\main\java\aether\*.java || goto :fail
rem the File Explorer file window needs Java 22+; with an older JDK the app uses Java's own windows
javac --release 22 -encoding UTF-8 -d build\classes src\main\java22\aether\*.java || echo Note: built without the File Explorer file window ^(needs JDK 22 or newer^).
xcopy /e /i /q src\main\resources build\classes >nul
rem bundle FlatLaf into the jar so it is one self-contained file
pushd build\classes
jar xf ..\..\lib\flatlaf-3.5.4.jar
if exist META-INF\MANIFEST.MF del META-INF\MANIFEST.MF
if exist META-INF\LICENSE move /y META-INF\LICENSE META-INF\FlatLaf-LICENSE >nul
copy /y ..\..\LICENSE META-INF\LICENSE >nul
copy /y ..\..\THIRD-PARTY-NOTICES.md META-INF\THIRD-PARTY-NOTICES.md >nul
del /q META-INF\*.SF META-INF\*.RSA META-INF\*.DSA 2>nul
popd
> build\manifest.txt echo Main-Class: aether.Main
>> build\manifest.txt echo Multi-Release: true
>> build\manifest.txt echo Enable-Native-Access: ALL-UNNAMED
>> build\manifest.txt echo Add-Opens: java.desktop/sun.awt
jar cfm "%OUT%\AetherAudio.jar" build\manifest.txt -C build\classes . || goto :fail
copy /y "src\launcher\Run Aether Audio.bat" "%OUT%\" >nul
copy /y src\launcher\run.sh "%OUT%\" >nul
echo.
echo Built %OUT%\AetherAudio.jar
echo Start the app with "%OUT%\Run Aether Audio.bat".
if "%1"=="" pause
goto :eof
:fail
echo.
echo BUILD FAILED - a JDK 11 or newer ^(with javac and jar^) must be installed and on PATH.
if "%1"=="" pause
exit /b 1
