@echo off
setlocal
cd /d "%~dp0"

rem Starts NebulaPDF. Builds it first if it hasn't been built yet.

if not exist NebulaPDF.jar (
  call "%~dp0build.bat" nopause
  if errorlevel 1 (
    pause
    exit /b 1
  )
)

rem Prefer the Java that comes with the JDK (it is usually the newest one, and Java 22 or
rem newer shows the modern File Explorer windows). Then JAVA_HOME, then any Java on the PATH.
set "JAVAW="
for /f "delims=" %%i in ('where javac 2^>nul') do if not defined JAVAW if exist "%%~dpijavaw.exe" set "JAVAW=%%~dpijavaw.exe"
if not defined JAVAW if defined JAVA_HOME if exist "%JAVA_HOME%\bin\javaw.exe" set "JAVAW=%JAVA_HOME%\bin\javaw.exe"
if not defined JAVAW for /f "delims=" %%i in ('where javaw 2^>nul') do if not defined JAVAW set "JAVAW=%%i"

if not defined JAVAW (
  echo Could not find Java. Please install Java 17 or newer.
  pause
  exit /b 1
)

start "" "%JAVAW%" -jar "%~dp0NebulaPDF.jar" %*
