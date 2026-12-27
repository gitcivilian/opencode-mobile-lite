@echo off
powershell.exe -NoProfile -ExecutionPolicy RemoteSigned -File "%~dp0UsbConnection.ps1"
if errorlevel 1 echo USB setup did not finish.
pause
