@echo off
rem Cai cong cu "Giu trang mo": luon mo web quan ly va KiotViet tren may nay (tu chay moi khi bat may).
set "BS=%LOCALAPPDATA%\BeautyStore"
if not exist "%BS%" mkdir "%BS%"
copy /y "%~dp0giu-trang-mo.ps1" "%BS%\giu-trang-mo.ps1" >nul
if errorlevel 1 (echo Khong chep duoc file giu-trang-mo.ps1 & pause & exit /b 1)
copy /y "%~dp0giu-trang-mo.vbs" "%BS%\giu-trang-mo.vbs" >nul
reg add "HKCU\Software\Microsoft\Windows\CurrentVersion\Run" /v BeautyStoreGiuTrangMo /d "wscript.exe \"%BS%\giu-trang-mo.vbs\"" /f >nul
rem Lich kiem tra 5 phut/lan: cong cu bi tat vi ly do gi thi tu bat lai
schtasks /create /f /tn "BeautyStore Giu trang mo" /sc minute /mo 5 /tr "wscript.exe \"%BS%\giu-trang-mo.vbs\"" >nul
start "" wscript.exe "%BS%\giu-trang-mo.vbs"
echo.
echo Da cai xong. Cu 10 giay may se kiem tra, thieu web quan ly hoac KiotViet thi tu mo lai.
echo Bieu tuong "LP" o khay he thong (goc phai thanh tac vu).
echo Nhat ky: %BS%\giu-trang-mo.log
echo.
pause