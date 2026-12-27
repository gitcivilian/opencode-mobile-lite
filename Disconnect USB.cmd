@echo off
powershell.exe -NoProfile -ExecutionPolicy RemoteSigned -File "%~dp0UsbConnection.ps1" -Disconnect
pause
