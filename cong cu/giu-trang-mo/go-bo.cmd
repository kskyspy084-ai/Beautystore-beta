@echo off
rem Go cong cu "Giu trang mo" khoi may nay
reg delete "HKCU\Software\Microsoft\Windows\CurrentVersion\Run" /v BeautyStoreGiuTrangMo /f >nul 2>&1
schtasks /delete /f /tn "BeautyStore Giu trang mo" >nul 2>&1
powershell -NoProfile -Command "Get-CimInstance Win32_Process -Filter \"Name='powershell.exe'\" | Where-Object { $_.CommandLine -like '*giu-trang-mo.ps1*' } | ForEach-Object { Stop-Process -Id $_.ProcessId -Force }"
del /q "%LOCALAPPDATA%\BeautyStore\giu-trang-mo.ps1" "%LOCALAPPDATA%\BeautyStore\giu-trang-mo.vbs" >nul 2>&1
echo Da go cong cu "Giu trang mo".
pause