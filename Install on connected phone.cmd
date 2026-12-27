@echo off
setlocal
set "ADB=adb.exe"
where adb.exe >nul 2>nul
if errorlevel 1 set "ADB=%LOCALAPPDATA%\Android\Sdk\platform-tools\adb.exe"
"%ADB%" install -r "%~dp0dist\OpenCode-Mobile-Lite.apk"
if errorlevel 1 (
  echo.
  echo Install failed. Unlock the phone, confirm it is connected, and check the list below.
  "%ADB%" devices -l
  pause
  exit /b 1
)
echo Open OpenCode Mobile Lite on your phone.
pause
