@echo off
rem Cai cong cu "Giu Chrome may tram": Chrome + tien ich BeautyStore luon chay de tu chuyen hoa don sang KiotViet.
rem Khong can quyen quan tri. Chay lai nhieu lan khong sao (dung de cap nhat).
set "BS=%LOCALAPPDATA%\BeautyStore"
if not exist "%BS%" mkdir "%BS%"
rem Dung ban cu dang chay (neu co) truoc khi chep ban moi
powershell -NoProfile -Command "Get-CimInstance Win32_Process -Filter \"Name='powershell.exe'\" | Where-Object { $_.CommandLine -like '*giu-chrome-may-tram.ps1*' } | ForEach-Object { Stop-Process -Id $_.ProcessId -Force }"
copy /y "%~dp0giu-chrome-may-tram.ps1" "%BS%\giu-chrome-may-tram.ps1" >nul
if errorlevel 1 (echo Khong chep duoc file giu-chrome-may-tram.ps1 & pause & exit /b 1)
copy /y "%~dp0giu-chrome-may-tram.vbs" "%BS%\giu-chrome-may-tram.vbs" >nul
rem Che do: "cai-dat.cmd an" (= cai-dat-an-han.cmd) -> Chrome may tram rieng, chay an hoan toan; khong co "an" -> che do thuong
if /i "%~1"=="an" (echo an> "%BS%\che-do-an.txt") else (del /q "%BS%\che-do-an.txt" >nul 2>&1)
rem Tu chay khi dang nhap Windows
reg add "HKCU\Software\Microsoft\Windows\CurrentVersion\Run" /v BeautyStoreGiuChromeMayTram /d "wscript.exe \"%BS%\giu-chrome-may-tram.vbs\"" /f >nul
rem Lich 5 phut/lan: cong cu bi tat vi ly do gi thi tu bat lai (dang chay roi thi ban moi tu thoat)
schtasks /create /f /tn "BeautyStore Giu Chrome may tram" /sc minute /mo 5 /tr "wscript.exe \"%BS%\giu-chrome-may-tram.vbs\"" >nul
if errorlevel 1 echo (Khong tao duoc lich 5 phut/lan - cong cu van tu chay khi dang nhap Windows)
rem Cong cu cu "Giu trang mo" mo tab web quan ly / KiotViet ngay tren cua so dang dung: go de khoi trung
reg query "HKCU\Software\Microsoft\Windows\CurrentVersion\Run" /v BeautyStoreGiuTrangMo >nul 2>&1
if not errorlevel 1 (
  reg delete "HKCU\Software\Microsoft\Windows\CurrentVersion\Run" /v BeautyStoreGiuTrangMo /f >nul 2>&1
  schtasks /delete /f /tn "BeautyStore Giu trang mo" >nul 2>&1
  powershell -NoProfile -Command "Get-CimInstance Win32_Process -Filter \"Name='powershell.exe'\" | Where-Object { $_.CommandLine -like '*giu-trang-mo.ps1*' } | ForEach-Object { Stop-Process -Id $_.ProcessId -Force }"
  echo Da go cong cu cu "Giu trang mo" ^(thay bang cong cu nay^).
)
start "" wscript.exe "%BS%\giu-chrome-may-tram.vbs"
echo.
echo Da cai xong. Kiem tra tinh trang:
echo.
powershell -NoProfile -ExecutionPolicy Bypass -File "%BS%\giu-chrome-may-tram.ps1" -KiemTra
echo.
echo - Bieu tuong "HD" mau xanh o khay he thong (goc phai thanh tac vu): bam chuot phai de xem tinh trang.
if /i "%~1"=="an" (
  echo - CHE DO AN HAN: Chrome may tram la Chrome RIENG, chay an. Lan dau phai cai tien ich + dang nhap 1 lan:
  echo   bam chuot phai bieu tuong "HD" ^> "Hien Chrome may tram", lam theo HUONG_DAN.md muc "Che do an han".
  echo - Nho TAT "May nay tu xuat HD" trong Chrome thuong cua nhan vien, de khong co 2 may tram cung chuyen.
) else (
  echo - Neu dong tren bao "Tien ich: CHUA THAY": cai tien ich vao Chrome truoc ^(xem HUONG_DAN.md^) roi chay lai file nay.
)
echo - Nhat ky: %BS%\giu-chrome-may-tram.log
echo.
pause
