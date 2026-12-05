@echo off
setlocal
cd /d "%~dp0"

rem Makes the Windows app:
rem   dist\NebulaPDF\NebulaPDF.exe          the app (Java is included, nothing else to install)
rem   dist\NebulaPDF-Windows.zip            the same app zipped, to share
rem   dist\NebulaPDF-<version>-Setup.exe    an installer (only if the WiX Toolset is installed)
rem Needs a JDK 22 or newer (for jpackage and the modern File Explorer windows).

rem Raise the version for each new release, so the installer replaces the older version.
set "VERSION=1.1"
rem Never change this: it lets new installers recognize and upgrade an installed NebulaPDF.
set "UPGRADE_ID=4649d562-722d-41b4-aee8-932571f22e5d"

set "JDKBIN="
for /f "delims=" %%i in ('where javac 2^>nul') do if not defined JDKBIN set "JDKBIN=%%~dpi"
if not defined JDKBIN (
  echo Could not find a Java JDK. Please install JDK 22 or newer.
  goto failed
)
if not exist "%JDKBIN%jpackage.exe" (
  echo "jpackage" is missing from your JDK. Please install JDK 22 or newer.
  goto failed
)

tasklist /fi "imagename eq NebulaPDF.exe" 2>nul | find /i "NebulaPDF.exe" >nul
if not errorlevel 1 (
  echo NebulaPDF.exe is running. Please close it first, then run this again.
  goto failed
)

call "%~dp0build.bat" nopause
if errorlevel 1 goto failed

echo Making the app icon...
mkdir build\package\input
"%JDKBIN%java.exe" -Djava.awt.headless=true -cp build\classes tools\MakeIcon.java build\package\NebulaPDF.ico
if errorlevel 1 goto failed
copy /y NebulaPDF.jar build\package\input\ >nul

if exist dist\NebulaPDF rmdir /s /q dist\NebulaPDF
if exist dist\NebulaPDF (
  echo Could not replace dist\NebulaPDF. Close any open files or windows from that folder and try again.
  goto failed
)

echo Packaging NebulaPDF.exe (this takes a minute)...
"%JDKBIN%jpackage.exe" --type app-image --dest dist --name NebulaPDF --app-version %VERSION% ^
  --vendor NebulaPDF --description "NebulaPDF - a simple PDF editor" ^
  --icon build\package\NebulaPDF.ico --input build\package\input ^
  --main-jar NebulaPDF.jar --main-class nebulapdf.Main ^
  --add-modules java.base,java.desktop,java.logging,java.prefs,jdk.charsets,jdk.accessibility ^
  --jlink-options "--strip-debug --no-header-files --no-man-pages --strip-native-commands" ^
  --java-options "--enable-native-access=ALL-UNNAMED"
if errorlevel 1 goto failed

echo Zipping it for sharing...
if exist dist\NebulaPDF-Windows.zip del /q dist\NebulaPDF-Windows.zip
tar -a -c -f dist\NebulaPDF-Windows.zip -C dist NebulaPDF
if errorlevel 1 echo Note: the zip could not be made, but the app folder is ready.

rem ---------------------------------------------------------------- installer
rem jpackage needs the WiX Toolset (v3, v4 or v5) to make an installer.
set "HAVEWIX="
where candle.exe >nul 2>nul && where light.exe >nul 2>nul && set "HAVEWIX=1"
where wix.exe >nul 2>nul && set "HAVEWIX=1"
for /d %%d in ("%ProgramFiles(x86)%\WiX Toolset v*" "%ProgramFiles%\WiX Toolset v*") do if exist "%%~d\bin\candle.exe" set "HAVEWIX=1"
for /d %%d in ("%ProgramFiles(x86)%\WiX Toolset v*" "%ProgramFiles%\WiX Toolset v*") do if exist "%%~d\bin\wix.exe" set "HAVEWIX=1"
if not defined HAVEWIX goto nowix

echo Making the installer...
rem /f: jpackage marks the installer read-only.
if exist "dist\NebulaPDF-%VERSION%.exe" del /f /q "dist\NebulaPDF-%VERSION%.exe"
if exist "dist\NebulaPDF-%VERSION%-Setup.exe" del /f /q "dist\NebulaPDF-%VERSION%-Setup.exe"
if exist "dist\NebulaPDF-%VERSION%-Setup.exe" (
  echo Could not replace dist\NebulaPDF-%VERSION%-Setup.exe. Close anything that is using it and try again.
  goto failed
)
"%JDKBIN%jpackage.exe" --type exe --app-image dist\NebulaPDF --dest dist --name NebulaPDF --app-version %VERSION% ^
  --vendor NebulaPDF --description "NebulaPDF - a simple PDF editor" --icon build\package\NebulaPDF.ico ^
  --win-per-user-install --win-dir-chooser --win-menu --win-menu-group NebulaPDF ^
  --win-shortcut --win-shortcut-prompt --win-upgrade-uuid %UPGRADE_ID% ^
  --file-associations tools\pdf-files.properties
if errorlevel 1 goto failed
ren "dist\NebulaPDF-%VERSION%.exe" "NebulaPDF-%VERSION%-Setup.exe"
if not exist "dist\NebulaPDF-%VERSION%-Setup.exe" goto failed
set "INSTALLER=%~dp0dist\NebulaPDF-%VERSION%-Setup.exe"
goto done

:nowix
echo.
echo Installer skipped: the WiX Toolset is not installed.
echo To also make an installer, install WiX v3.14 (for example: winget install --id WiXToolset.WiXToolset -e)
echo and run this again.

:done
echo.
echo Done!
echo   App:        %~dp0dist\NebulaPDF\NebulaPDF.exe
echo   To share:   %~dp0dist\NebulaPDF-Windows.zip
if defined INSTALLER echo   Installer:  %INSTALLER%
echo Keep NebulaPDF.exe inside its folder: it needs the "app" and "runtime" folders next to it.
if /i not "%~1"=="nopause" pause
exit /b 0

:failed
echo.
echo Packaging did not finish. See the messages above.
if /i not "%~1"=="nopause" pause
exit /b 1
