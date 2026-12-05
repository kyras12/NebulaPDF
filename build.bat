@echo off
setlocal
cd /d "%~dp0"

rem Builds NebulaPDF.jar: one file that contains the app and the PDFBox libraries.

where javac >nul 2>nul
if errorlevel 1 (
  echo Could not find "javac". Please install a Java JDK, version 17 or newer.
  goto failed
)
if not exist "lib\pdfbox-3*.jar" (
  echo The PDFBox files are missing from the "lib" folder.
  goto failed
)

echo Building NebulaPDF...
if exist build rmdir /s /q build
mkdir build\classes

javac --release 17 -encoding UTF-8 -Xlint:-options -cp "lib\*" -d build\classes src\nebulapdf\*.java
if errorlevel 1 goto failed

rem The modern Windows file windows use Java 22+ features. They're optional: without them
rem NebulaPDF still works and uses the classic file windows.
javac --release 22 -encoding UTF-8 -nowarn -cp build\classes -d build\classes src-java22\nebulapdf\*.java >nul 2>nul
if errorlevel 1 (
  echo Note: your JDK is older than Java 22, so the classic file windows will be used.
) else (
  echo Modern File Explorer windows: included.
)

rem Unpack the libraries next to the app's classes so everything fits in one jar.
pushd build\classes
for %%j in ("%~dp0lib\*.jar") do (
  jar xf "%%~fj"
  if errorlevel 1 (
    popd
    goto failed
  )
)
if exist META-INF\MANIFEST.MF del /q META-INF\MANIFEST.MF
if exist META-INF\versions rmdir /s /q META-INF\versions
del /q META-INF\*.SF META-INF\*.RSA META-INF\*.DSA module-info.class 2>nul
popd

> build\manifest.txt echo Main-Class: nebulapdf.Main
>> build\manifest.txt echo Enable-Native-Access: ALL-UNNAMED

if exist NebulaPDF.jar del /q NebulaPDF.jar
jar --create --file NebulaPDF.jar --manifest build\manifest.txt -C build\classes .
if errorlevel 1 goto failed

echo.
echo Done! Double-click run.bat to start NebulaPDF.
if /i not "%~1"=="nopause" pause
exit /b 0

:failed
echo.
echo The build did not finish. See the messages above.
if /i not "%~1"=="nopause" pause
exit /b 1
