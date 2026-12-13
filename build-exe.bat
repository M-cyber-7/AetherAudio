@echo off
rem Builds the whole Windows release: the jar, its starters and "Aether Audio.exe", all in release\<version>\.
rem The .exe is one file: a small starter (src\launcher\launcher.c) with the jar appended. It runs with the Java
rem installed on the computer (11 or newer).
rem Needs a JDK 11+ and a MinGW / LLVM-MinGW C compiler (gcc and windres) on PATH.
setlocal
cd /d "%~dp0"
call "%~dp0build.bat" nopause || goto :fail
set "VER="
for /f tokens^=2^ delims^=^" %%v in ('findstr /c:"String VERSION = " src\main\java\aether\App.java') do set "VER=%%v"
set "OUT=release\%VER%"

rem the app's logo as an .ico for the .exe
if exist build\tools rmdir /s /q build\tools
mkdir build\tools
javac -encoding UTF-8 -cp build\classes -d build\tools src\tools\aether\MakeIcon.java || goto :fail
java -cp "build\classes;build\tools" aether.MakeIcon build\AetherAudio.ico || goto :fail

rem the starter program, with the icon
copy /y src\launcher\launcher.rc build\ >nul
windres build\launcher.rc -O coff -o build\launcher.res || goto :fail
gcc -Os -s -municode -mwindows -o build\launcher.exe src\launcher\launcher.c build\launcher.res || goto :fail

rem starter + jar = one .exe (Java finds the jar at the end of the file)
copy /b /y build\launcher.exe + "%OUT%\AetherAudio.jar" "%OUT%\Aether Audio.exe" >nul || goto :fail
echo.
echo Built "%OUT%\Aether Audio.exe"
if "%1"=="" pause
goto :eof
:fail
echo.
echo BUILD FAILED - needs a JDK 11+ and gcc / windres (MinGW) on PATH.
if "%1"=="" pause
exit /b 1
