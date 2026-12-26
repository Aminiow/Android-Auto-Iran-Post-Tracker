@echo off
setlocal
cd /d "%~dp0"
echo [1/3] Building Iran Post Tracker...
call gradlew.bat assembleDebug
if errorlevel 1 (
  echo Build failed. Review the Gradle output above.
  exit /b 1
)
if not exist "app\build\outputs\apk\debug\app-debug.apk" (
  echo APK was not created.
  exit /b 1
)
echo [2/3] Checking ADB device...
adb get-state >nul 2>&1
if errorlevel 1 (
  echo No authorized ADB device found. Connect and authorize your phone, then retry.
  exit /b 1
)
echo [3/3] Installing and launching...
adb install -r "app\build\outputs\apk\debug\app-debug.apk"
if errorlevel 1 exit /b 1
adb shell monkey -p com.aminio.iranposttracker 1
endlocal
