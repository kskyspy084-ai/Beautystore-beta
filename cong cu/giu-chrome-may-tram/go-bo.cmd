@echo off
rem Go cong cu "Giu Chrome may tram" khoi may nay
reg delete "HKCU\Software\Microsoft\Windows\CurrentVersion\Run" /v BeautyStoreGiuChromeMayTram /f >nul 2>&1
schtasks /delete /f /tn "BeautyStore Giu Chrome may tram" >nul 2>&1
powershell -NoProfile -Command "Get-CimInstance Win32_Process -Filter \"Name='powershell.exe'\" | Where-Object { $_.CommandLine -like '*giu-chrome-may-tram.ps1*' } | ForEach-Object { Stop-Process -Id $_.ProcessId -Force }"
del /q "%LOCALAPPDATA%\BeautyStore\giu-chrome-may-tram.ps1" "%LOCALAPPDATA%\BeautyStore\giu-chrome-may-tram.vbs" "%LOCALAPPDATA%\BeautyStore\che-do-an.txt" >nul 2>&1
echo Da go cong cu "Giu Chrome may tram".
echo Che do an han: Chrome may tram rieng van con du lieu o %LOCALAPPDATA%\BeautyStore\ChromeMayTram ^(xoa thu muc do neu khong dung nua^).
echo Che do thuong - cuoi cung: mo cua so "BeautyStore may tram" trong Chrome, bam "Thoi giu cua so nay" de tien ich khong tu mo lai cua so do nua.
pause
