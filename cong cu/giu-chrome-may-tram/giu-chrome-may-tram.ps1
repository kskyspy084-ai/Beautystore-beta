# Giữ Chrome máy trạm luôn chạy: tiện ích "BeautyStore - Hỗ trợ chuyển KiotViet" chỉ tự chuyển hóa đơn khi Chrome đang chạy.
# Chương trình chạy ẩn, có biểu tượng ở khay hệ thống (góc phải thanh tác vụ). Cứ 20 giây kiểm tra:
#   - Chrome tắt              -> mở Chrome với "cửa sổ máy trạm" (trang của tiện ích, tự thu nhỏ).
#   - Cửa sổ máy trạm bị đóng -> tiện ích tự mở lại trong ~1 phút; quá 2 phút chưa có thì chương trình mở.
#   - Cửa sổ máy trạm treo / nhịp tim (giờ trên tiêu đề) đứng quá 5 phút -> đóng cửa sổ đó để mở lại;
#     vẫn treo thêm 3 phút -> tắt hẳn Chrome rồi mở lại.
# Chạy:  powershell -ExecutionPolicy Bypass -File giu-chrome-may-tram.ps1            (cài tự chạy cùng Windows bằng cai-dat.cmd)
#        powershell -ExecutionPolicy Bypass -File giu-chrome-may-tram.ps1 -KiemTra   (chỉ xem tình trạng, không mở / đóng gì)
# Chế độ ẨN HẲN (cài bằng cai-dat-an-han.cmd, hoặc tham số -AnHan): Chrome máy trạm chạy bằng thư mục dữ liệu RIÊNG
#   %LOCALAPPDATA%\BeautyStore\ChromeMayTram, mọi cửa sổ của nó bị giấu (không hiện trên màn hình, không có trên thanh tác vụ).
#   Chrome thường của nhân viên không bị đụng tới. Cần cài tiện ích + đăng nhập 1 lần: khay "HĐ" › "Hiện Chrome máy trạm".
param(
  [switch]$KiemTra,
  [string]$UserDataDir = '',     # bỏ trống = thư mục Chrome mặc định. Chỉ dùng khi thử nghiệm.
  [string]$ProfileDir = '',      # bỏ trống = tự tìm hồ sơ Chrome có cài tiện ích
  [string]$ThamSoThem = '',      # tham số Chrome thêm (thử nghiệm)
  [int]$ChuKy = 20,              # giây giữa 2 lần kiểm tra
  [int]$NhipTimToiDa = 300,      # nhịp tim đứng quá số giây này -> đóng cửa sổ máy trạm để mở lại
  [int]$ChoTienIch = 120,        # cửa sổ máy trạm mất: chờ tiện ích tự mở lại trong bấy nhiêu giây
  [switch]$AnHan                 # Chrome máy trạm riêng, giấu mọi cửa sổ (có file che-do-an.txt cạnh công cụ cũng bật chế độ này)
)

$TIEN_TO = 'BeautyStore máy trạm'
$CHO_KHOI_DONG = 45   # mới bật máy: chờ Windows và mạng sẵn sàng

Add-Type -AssemblyName System.Windows.Forms, System.Drawing
Add-Type -TypeDefinition @'
using System; using System.Text; using System.Collections.Generic; using System.Runtime.InteropServices;
public static class BsWin {
  delegate bool EnumProc(IntPtr h, IntPtr p);
  [DllImport("user32.dll")] static extern bool EnumWindows(EnumProc f, IntPtr p);
  [DllImport("user32.dll", CharSet = CharSet.Unicode)] static extern int GetWindowText(IntPtr h, StringBuilder s, int n);
  [DllImport("user32.dll", CharSet = CharSet.Unicode)] static extern int GetClassName(IntPtr h, StringBuilder s, int n);
  [DllImport("user32.dll")] static extern uint GetWindowThreadProcessId(IntPtr h, out uint pid);
  [DllImport("user32.dll")] public static extern bool IsHungAppWindow(IntPtr h);
  [DllImport("user32.dll")] public static extern bool PostMessage(IntPtr h, uint m, IntPtr w, IntPtr l);
  [DllImport("user32.dll")] public static extern bool ShowWindow(IntPtr h, int c);
  [DllImport("user32.dll")] public static extern bool IsIconic(IntPtr h);
  [DllImport("user32.dll")] public static extern bool IsWindowVisible(IntPtr h);
  [DllImport("user32.dll")] public static extern bool SetForegroundWindow(IntPtr h);
  public class W { public IntPtr Handle; public string Title; public uint Pid; }
  public static List<W> ChromeWindows() {
    var list = new List<W>();
    EnumWindows((h, p) => {
      var c = new StringBuilder(64); GetClassName(h, c, 64);
      if (c.ToString() == "Chrome_WidgetWin_1") {
        var t = new StringBuilder(512); GetWindowText(h, t, 512);
        if (t.Length > 0) { uint pid; GetWindowThreadProcessId(h, out pid); list.Add(new W { Handle = h, Title = t.ToString(), Pid = pid }); }
      }
      return true;
    }, IntPtr.Zero);
    return list;
  }
}
'@

$dir = Join-Path $env:LOCALAPPDATA 'BeautyStore'
if (-not (Test-Path $dir)) { New-Item -ItemType Directory -Path $dir | Out-Null }
$log = Join-Path $dir 'giu-chrome-may-tram.log'
$ThuNghiem = [bool]$UserDataDir          # -UserDataDir chỉ dùng khi thử nghiệm
if (Test-Path (Join-Path $dir 'che-do-an.txt')) { $AnHan = $true }
if ($AnHan -and -not $UserDataDir) { $UserDataDir = Join-Path $dir 'ChromeMayTram' }
function Ghi($s) {
  $line = (Get-Date -Format 'yyyy-MM-dd HH:mm:ss') + '  ' + $s
  if ($KiemTra) { Write-Output $line; return }
  try {
    if ((Test-Path $log) -and (Get-Item $log).Length -gt 512KB) { Move-Item $log "$log.cu" -Force }
    Add-Content -Path $log -Value $line -Encoding UTF8
  } catch { }
}

function TimChrome {
  foreach ($p in @("$env:ProgramFiles\Google\Chrome\Application\chrome.exe", "${env:ProgramFiles(x86)}\Google\Chrome\Application\chrome.exe",
                   "$env:LOCALAPPDATA\Google\Chrome\Application\chrome.exe")) { if ($p -and (Test-Path $p)) { return $p } }
  return $null
}
$UD = if ($UserDataDir) { $UserDataDir } else { Join-Path $env:LOCALAPPDATA 'Google\Chrome\User Data' }

# Mã tiện ích cài dạng "giải nén" = 32 chữ a-p lấy từ SHA-256 của đường dẫn thư mục tiện ích (giống cách Chrome tính)
function MaTuDuongDan($path) {
  $sha = [Security.Cryptography.SHA256]::Create()
  $hex = -join ($sha.ComputeHash([Text.Encoding]::Unicode.GetBytes($path)) | ForEach-Object { $_.ToString('x2') })
  -join ($hex.Substring(0, 32).ToCharArray() | ForEach-Object { [char](97 + [Convert]::ToInt32([string]$_, 16)) })
}
# Tìm hồ sơ Chrome có cài tiện ích (thư mục có chữ "kiotviet-transfer") -> @{ Profile; Id }
function TimTienIch {
  $dirs = if ($ProfileDir) { @(Join-Path $UD $ProfileDir) } else { @(Get-ChildItem $UD -Directory -ErrorAction SilentlyContinue | Where-Object { $_.Name -eq 'Default' -or $_.Name -like 'Profile *' } | ForEach-Object { $_.FullName }) }
  foreach ($d in $dirs) {
    foreach ($f in @('Secure Preferences', 'Preferences')) {
      $file = Join-Path $d $f
      if (-not (Test-Path $file)) { continue }
      try {
        $settings = (ConvertFrom-Json ([IO.File]::ReadAllText($file))).extensions.settings
        foreach ($p in $settings.PSObject.Properties) {
          $path = [string]$p.Value.path
          if (-not $path -or -not [IO.Path]::IsPathRooted($path)) { continue }   # chỉ xét tiện ích cài dạng giải nén
          $mf = Join-Path $path 'manifest.json'
          $la = $path -like '*kiotviet-transfer*' -or ((Test-Path $mf) -and ([IO.File]::ReadAllText($mf) -match 'BeautyStore - H'))
          if ($la -and $p.Value.state -ne 0) { return @{ Profile = (Split-Path $d -Leaf); Id = $p.Name; Path = $path } }
        }
      } catch { }
    }
  }
  return $null
}

# Các tiến trình Chrome chính (không phải tiến trình con) dùng đúng thư mục dữ liệu này
function TienTrinhChrome {
  $all = @(Get-CimInstance Win32_Process -Filter "Name='chrome.exe'" -ErrorAction SilentlyContinue)
  $main = @($all | Where-Object { $_.CommandLine -and $_.CommandLine -notmatch '--type=' })
  if ($UserDataDir) { $main = @($main | Where-Object { $_.CommandLine -like "*$UserDataDir*" }) }
  else { $main = @($main | Where-Object { $_.CommandLine -notmatch '--user-data-dir' }) }
  $ids = @($main | ForEach-Object { [uint32]$_.ProcessId })
  # cửa sổ có thể thuộc tiến trình chính, gồm cả các tiến trình con của nó
  $kids = @($all | Where-Object { $ids -contains [uint32]$_.ParentProcessId } | ForEach-Object { [uint32]$_.ProcessId })
  return @{ Main = $ids; All = @($ids + $kids) }
}

function CuaSoMayTram($pids) {
  foreach ($w in [BsWin]::ChromeWindows()) { if ($w.Title -like "*$TIEN_TO*" -and $pids -contains $w.Pid) { return $w } }
  return $null
}
# Giờ trên tiêu đề "BeautyStore máy trạm • 14:05:31 • ..." -> số giây đã qua (null nếu chưa có)
function TuoiNhipTim($title) {
  if ($title -notmatch '(\d\d):(\d\d):(\d\d)') { return $null }
  $t = (Get-Date).Date.AddHours([int]$Matches[1]).AddMinutes([int]$Matches[2]).AddSeconds([int]$Matches[3])
  if ($t -gt (Get-Date).AddMinutes(1)) { $t = $t.AddDays(-1) }   # qua nửa đêm
  return [int]((Get-Date) - $t).TotalSeconds
}

function MoCuaSoMayTram($ti, $ly) {
  $chrome = TimChrome
  if (-not $chrome) { Ghi 'Khong tim thay Chrome'; return }
  $ts = @()
  if ($UserDataDir) { $ts += "--user-data-dir=`"$UserDataDir`"" }
  $ts += "--profile-directory=`"$($ti.Profile)`""
  if ($ThamSoThem) { $ts += $ThamSoThem }
  # Chrome riêng chạy ẩn: không hỏi lần đầu, không để Chrome làm chậm trang vì cửa sổ đang bị giấu
  if ($AnHan) { $ts += @('--no-first-run', '--no-default-browser-check', '--disable-background-timer-throttling', '--disable-renderer-backgrounding', '--disable-backgrounding-occluded-windows') }
  $ts += '--new-window'
  $ts += "chrome-extension://$($ti.Id)/popup.html#tram"
  Ghi "Mo cua so may tram ($ly)"
  Start-Process $chrome -ArgumentList $ts
  $script:lanMo = Get-Date; $script:canThuNho = $true
}
function TatChrome($ly) {
  $tt = TienTrinhChrome
  Ghi "Tat han Chrome ($ly), $($tt.Main.Count) tien trinh chinh"
  foreach ($id in $tt.Main) { & taskkill.exe /PID $id /T /F 2>&1 | Out-Null }
  $script:lanTat = Get-Date
}

# ---------- Trạng thái giữa các lần kiểm tra ----------
$script:ti = $null; $script:tiLuc = [datetime]::MinValue
$script:lanMo = [datetime]::MinValue; $script:lanTat = [datetime]::MinValue
$script:matTu = $null; $script:treoTu = $null; $script:dongLuc = $null; $script:khongGio = $null
$script:lanKiem = $null; $script:trangThai = 'Đang chờ kiểm tra lần đầu'
$script:pauseUntil = [datetime]::MinValue; $script:moHut = 0
$script:pidAn = @(); $script:hienDen = [datetime]::MinValue; $script:daMoCaiDat = $false

# Chế độ ẩn: giấu mọi cửa sổ có tiêu đề của Chrome máy trạm (trừ lúc đang "Hiện Chrome máy trạm" để cài / đăng nhập)
function DangHien { return (Get-Date) -lt $script:hienDen }
function AnCuaSo {
  if (-not $AnHan -or -not $script:pidAn.Count -or (DangHien)) { return }
  foreach ($w in [BsWin]::ChromeWindows()) {
    if ($script:pidAn -contains $w.Pid -and [BsWin]::IsWindowVisible($w.Handle)) { [void][BsWin]::ShowWindow($w.Handle, 0) }   # SW_HIDE
  }
}
function HienCuaSo {
  foreach ($w in [BsWin]::ChromeWindows()) {
    if ($script:pidAn -contains $w.Pid -and -not [BsWin]::IsWindowVisible($w.Handle)) { [void][BsWin]::ShowWindow($w.Handle, 9); [void][BsWin]::SetForegroundWindow($w.Handle) }   # SW_RESTORE
  }
}
# Mở Chrome máy trạm cho người dùng thấy (cài tiện ích / đăng nhập). Chưa có tiện ích thì mở trang chrome://extensions
function MoCaiDat($url) {
  $chrome = TimChrome
  if (-not $chrome) { return }
  $script:hienDen = (Get-Date).AddMinutes(30)
  Ghi 'Hien Chrome may tram de cai dat / dang nhap (30 phut)'
  Start-Process $chrome -ArgumentList @("--user-data-dir=`"$UserDataDir`"", '--no-first-run', '--no-default-browser-check', '--new-window', $url)
  $script:lanMo = Get-Date
}

# Chương trình nhận lệnh tắt máy từ xa (web quản lý › Cài đặt › Tắt máy quầy từ xa) đã cài trên máy mà bị tắt -> chạy lại
$TAT_MAY = Join-Path $dir 'tat-may-tu-xa.ps1'
$script:lanXemTatMay = [datetime]::MinValue
function GiuTatMayTuXa {
  if ($ThuNghiem -or -not (Test-Path $TAT_MAY) -or ((Get-Date) - $script:lanXemTatMay).TotalSeconds -lt 60) { return }
  $script:lanXemTatMay = Get-Date
  $dang = @(Get-CimInstance Win32_Process -Filter "Name='powershell.exe'" -ErrorAction SilentlyContinue | Where-Object { $_.CommandLine -like '*tat-may-tu-xa.ps1*' })
  if ($dang.Count) { return }
  Ghi 'Chuong trinh tat may tu xa dang tat, chay lai'
  Start-Process powershell.exe -WindowStyle Hidden -ArgumentList @('-NoProfile', '-WindowStyle', 'Hidden', '-ExecutionPolicy', 'Bypass', '-File', "`"$TAT_MAY`"")
}

function KiemTra {
  if ((Get-Date) -lt $script:pauseUntil) { return }
  $now = Get-Date
  try { GiuTatMayTuXa } catch { Ghi ('Loi tat may tu xa: ' + $_.Exception.Message) }
  # Máy vừa ngủ dậy (2 lần kiểm tra cách nhau quá xa): bỏ các mốc đếm cũ, tránh đóng nhầm cửa sổ
  if ($script:lanKiem -and ($now - $script:lanKiem).TotalSeconds -gt 3 * $ChuKy + 30) { $script:matTu = $null; $script:treoTu = $null; $script:dongLuc = $null; $script:khongGio = $null; $script:thucDay = $now; Ghi 'May vua thuc day' }
  $script:lanKiem = $now

  # Chưa có tiện ích: hỏi lại mỗi lần (vừa cài xong là nhận ra ngay); có rồi thì 10 phút xem lại 1 lần
  if (-not $script:ti -or ($now - $script:tiLuc).TotalMinutes -gt 10) { $script:ti = TimTienIch; $script:tiLuc = $now }
  $ti = $script:ti
  $tt = TienTrinhChrome
  $script:pidAn = $tt.Main
  if (-not $ti) {
    if ($AnHan) {
      $script:trangThai = 'Chrome máy trạm chưa cài tiện ích — bấm "Hiện Chrome máy trạm" để cài'
      if (-not $script:daMoCaiDat -and -not $tt.Main.Count) {     # lần đầu: tự mở trang cài tiện ích, 1 lần mỗi lần chạy công cụ
        $script:daMoCaiDat = $true; MoCaiDat 'chrome://extensions'
        $tray.ShowBalloonTip(15000, 'Giữ Chrome máy trạm', 'Chrome máy trạm (chạy ẩn) cần cài tiện ích BeautyStore và đăng nhập 1 lần. Xem HUONG_DAN.md.', 'Info')
      }
    } else { $script:trangThai = 'Chưa thấy tiện ích BeautyStore trong Chrome' }
    return
  }
  if (-not $tt.Main.Count) {
    $script:matTu = $null; $script:treoTu = $null; $script:dongLuc = $null; $script:khongGio = $null
    if (($now - $script:lanMo).TotalSeconds -lt 60) { $script:trangThai = 'Đang mở Chrome...'; return }
    MoCuaSoMayTram $ti 'Chrome dang tat'
    $script:trangThai = 'Chrome đang tắt — đã mở lại'
    return
  }

  $w = CuaSoMayTram $tt.All
  if (-not $w) {
    $script:treoTu = $null; $script:dongLuc = $null; $script:khongGio = $null
    if (-not $script:matTu) { $script:matTu = $now }
    $mat = [int]($now - $script:matTu).TotalSeconds
    # Mở rồi mà vẫn không thấy (tiện ích chưa phải bản 1.16+, chưa bấm Tải lại...): giãn dần 2, 4, 8... tối đa 30 phút, tránh bật cửa sổ liên tục
    $cho = [Math]::Min(1800, $ChoTienIch * [Math]::Pow(2, $script:moHut))
    if ($mat -ge $ChoTienIch -and ($now - $script:lanMo).TotalSeconds -ge $cho) {
      if ($script:moHut -ge 1) { Ghi 'Da mo cua so may tram nhung khong thay: tien ich trong Chrome chua phai ban 1.16.0 tro len? (chrome://extensions > Tai lai)' }
      MoCuaSoMayTram $ti "mat cua so may tram $mat giay"
      $script:moHut++
      $script:matTu = $now
      $script:trangThai = 'Đã mở lại cửa sổ máy trạm'
    } else { $script:trangThai = $(if ($script:moHut -ge 2) { 'Không thấy cửa sổ máy trạm — tải lại tiện ích (bản 1.16.0+)' } else { "Không thấy cửa sổ máy trạm ($mat giây), chờ tiện ích tự mở" }) }
    return
  }
  $script:matTu = $null; $script:moHut = 0
  # Cửa sổ do công cụ vừa mở (dưới 90 giây) mà chưa thu nhỏ: thu nhỏ hộ (trang tự thu nhỏ đôi khi bị Chrome bỏ qua lúc cửa sổ đang hiện)
  if (-not $AnHan -and $script:canThuNho -and ($now - $script:lanMo).TotalSeconds -lt 90 -and -not [BsWin]::IsIconic($w.Handle)) {
    [void][BsWin]::ShowWindow($w.Handle, 7)   # SW_SHOWMINNOACTIVE
    $script:canThuNho = $false
    Ghi 'Thu nho cua so may tram vua mo'
  }

  $tuoi = TuoiNhipTim $w.Title
  # Tiêu đề chưa có giờ (trang chưa hỏi được tiện ích): tính từ lúc thấy cửa sổ như vậy
  if ($null -eq $tuoi) { if (-not $script:khongGio) { $script:khongGio = $now }; $tuoi = [int]($now - $script:khongGio).TotalSeconds } else { $script:khongGio = $null }
  $treo = [BsWin]::IsHungAppWindow($w.Handle)
  $moiThuc = $script:thucDay -and ($now - $script:thucDay).TotalSeconds -lt 180   # vừa thức dậy: chờ trang chạy lại
  $hong = $treo -or (-not $moiThuc -and $tuoi -gt $NhipTimToiDa)
  if (-not $hong) {
    if ($script:treoTu) { Ghi 'Cua so may tram chay lai binh thuong' }
    $script:treoTu = $null; $script:dongLuc = $null
    $script:trangThai = $(if ($AnHan) { $(if (DangHien) { 'Đang HIỆN (cài đặt) — ' } else { 'Ẩn — ' }) } else { 'Đang chạy: ' }) + ($w.Title -replace ' - Google Chrome$', '' -replace "^$TIEN_TO • ", '')
    return
  }
  if (-not $script:treoTu) { $script:treoTu = $now; Ghi ("Cua so may tram " + $(if ($treo) { 'khong phan hoi' } else { "dung nhip tim $tuoi giay" })) }
  $lau = [int]($now - $script:treoTu).TotalSeconds
  if (-not $script:dongLuc -and ($treo -and $lau -ge 60 -or -not $treo)) {
    Ghi 'Dong cua so may tram de mo lai'
    [void][BsWin]::PostMessage($w.Handle, 0x0010, [IntPtr]::Zero, [IntPtr]::Zero)   # WM_CLOSE
    $script:dongLuc = $now
    $script:trangThai = 'Cửa sổ máy trạm đứng — đã đóng để mở lại'
  } elseif ($script:dongLuc -and ($now - $script:dongLuc).TotalSeconds -ge 180 -and ($now - $script:lanTat).TotalSeconds -ge 600) {
    TatChrome 'cua so may tram van treo sau khi dong'
    $script:treoTu = $null; $script:dongLuc = $null
    $script:trangThai = 'Chrome treo — đã tắt, sẽ mở lại'
  } else { $script:trangThai = "Cửa sổ máy trạm đang đứng ($lau giây)" }
}

if ($KiemTra) {
  $ti = TimTienIch
  Write-Output ('Chrome: ' + (TimChrome))
  Write-Output ('Che do: ' + $(if ($AnHan) { 'AN HAN (Chrome may tram rieng, giau cua so)' } else { 'thuong (Chrome cua nhan vien, cua so thu nho)' }))
  Write-Output ('Thu muc du lieu: ' + $UD)
  if ($ti) { Write-Output "Tien ich: ho so '$($ti.Profile)', ma $($ti.Id), thu muc $($ti.Path)" } else { Write-Output 'Tien ich: CHUA THAY (chua cai trong Chrome?)' }
  $tt = TienTrinhChrome
  Write-Output ('Chrome dang chay: ' + $(if ($tt.Main.Count) { 'CO (' + ($tt.Main -join ', ') + ')' } else { 'KHONG' }))
  $w = CuaSoMayTram $tt.All
  if ($w) { Write-Output ("Cua so may tram: '" + $w.Title + "', nhip tim " + (TuoiNhipTim $w.Title) + ' giay truoc, treo: ' + [BsWin]::IsHungAppWindow($w.Handle)) }
  else { Write-Output 'Cua so may tram: KHONG THAY' }
  if (Test-Path $TAT_MAY) {
    $dang = @(Get-CimInstance Win32_Process -Filter "Name='powershell.exe'" | Where-Object { $_.CommandLine -like '*tat-may-tu-xa.ps1*' })
    Write-Output ('Nhan lenh tat may tu xa: ' + $(if ($dang.Count) { 'DANG CHAY' } else { 'DANG TAT (cong cu se tu chay lai)' }))
  } else { Write-Output 'Nhan lenh tat may tu xa: chua cai (web quan ly > Cai dat > Tat may quay tu xa > Them may)' }
  exit
}

# Chỉ chạy 1 bản: lịch Windows 5 phút/lần chạy lại công cụ, bản mới thấy đã có bản đang chạy thì thoát
$tenKhoa = 'Local\BeautyStoreGiuChromeMayTram'
if ($ThuNghiem) { $tenKhoa += '-' + (MaTuDuongDan $UserDataDir) }
$mutex = [System.Threading.Mutex]::new($false, $tenKhoa)
$coKhoa = $false
try { $coKhoa = $mutex.WaitOne(0) } catch [System.Threading.AbandonedMutexException] { $coKhoa = $true }   # bản trước bị tắt ngang
if (-not $coKhoa) { exit }

# ---------- Biểu tượng ở khay hệ thống ----------
function VeBieuTuong {
  $bmp = New-Object Drawing.Bitmap 32, 32
  $g = [Drawing.Graphics]::FromImage($bmp)
  $g.SmoothingMode = 'AntiAlias'; $g.TextRenderingHint = 'AntiAliasGridFit'
  $g.FillEllipse((New-Object Drawing.SolidBrush ([Drawing.Color]::FromArgb(31, 138, 85))), 1, 1, 30, 30)
  $f = New-Object Drawing.Font('Segoe UI', 12, [Drawing.FontStyle]::Bold, [Drawing.GraphicsUnit]::Pixel)
  $sf = New-Object Drawing.StringFormat; $sf.Alignment = 'Center'; $sf.LineAlignment = 'Center'
  $g.DrawString('HĐ', $f, [Drawing.Brushes]::White, (New-Object Drawing.RectangleF(0, 1, 32, 32)), $sf)
  $g.Dispose()
  return [Drawing.Icon]::FromHandle($bmp.GetHicon())
}
[Windows.Forms.Application]::EnableVisualStyles()
[Windows.Forms.Application]::SetUnhandledExceptionMode([Windows.Forms.UnhandledExceptionMode]::CatchException)
[Windows.Forms.Application]::add_ThreadException({ param($s, $e) Ghi ('Loi: ' + $e.Exception.Message) })
$tray = New-Object Windows.Forms.NotifyIcon
$tray.Icon = VeBieuTuong
$tray.Visible = $true
$menu = New-Object Windows.Forms.ContextMenuStrip
$mTrangThai = $menu.Items.Add('Đang chờ kiểm tra lần đầu'); $mTrangThai.Enabled = $false
[void]$menu.Items.Add('-')
$mXem = $menu.Items.Add($(if ($AnHan) { 'Hiện Chrome máy trạm (30 phút, để cài / đăng nhập)' } else { 'Xem cửa sổ máy trạm' }))
$mAn = $menu.Items.Add('Ẩn Chrome máy trạm ngay'); $mAn.Visible = [bool]$AnHan
$mNgay = $menu.Items.Add('Kiểm tra ngay')
$mDung = $menu.Items.Add('Tạm dừng 30 phút')
$mNhatKy = $menu.Items.Add('Xem nhật ký')
[void]$menu.Items.Add('-')
$mThoat = $menu.Items.Add('Thoát (5 phút sau tự chạy lại)')
$tray.ContextMenuStrip = $menu

function CapNhatChu {
  try {
    $paused = (Get-Date) -lt $script:pauseUntil
    $s = if ($paused) { 'Tạm dừng đến ' + $script:pauseUntil.ToString('HH:mm') } else { $script:trangThai }
    if ($AnHan -and (DangHien)) { $mAn.Text = 'Ẩn Chrome máy trạm ngay (đang hiện đến ' + $script:hienDen.ToString('HH:mm') + ')' } else { $mAn.Text = 'Ẩn Chrome máy trạm ngay' }
    $tip = 'Giữ Chrome máy trạm: ' + $s
    $tray.Text = $tip.Substring(0, [Math]::Min(63, $tip.Length))
    $mTrangThai.Text = $s + $(if ($script:lanKiem -and -not $paused) { ' (' + $script:lanKiem.ToString('HH:mm:ss') + ')' } else { '' })
    $mDung.Text = if ($paused) { 'Tiếp tục' } else { 'Tạm dừng 30 phút' }
  } catch { }
}
function ChayKiemTra { try { KiemTra } catch { Ghi ('Loi: ' + $_.Exception.Message) }; CapNhatChu }
$mXem.add_Click({
  $tt = TienTrinhChrome; $w = CuaSoMayTram $tt.All
  if ($AnHan) {
    $script:pidAn = $tt.Main
    if (-not $tt.Main.Count) { MoCaiDat $(if ($script:ti) { "chrome-extension://$($script:ti.Id)/popup.html#tram" } else { 'chrome://extensions' }) }
    else { $script:hienDen = (Get-Date).AddMinutes(30); Ghi 'Hien Chrome may tram (30 phut)'; HienCuaSo }
    CapNhatChu; return
  }
  if ($w) { [void][BsWin]::ShowWindow($w.Handle, 9); [void][BsWin]::SetForegroundWindow($w.Handle) }   # SW_RESTORE
  else { [Windows.Forms.MessageBox]::Show('Chưa thấy cửa sổ máy trạm. ' + $script:trangThai, 'Giữ Chrome máy trạm') | Out-Null }
})
$mAn.add_Click({ $script:hienDen = [datetime]::MinValue; Ghi 'An Chrome may tram'; AnCuaSo; ChayKiemTra })
$mNgay.add_Click({ $script:pauseUntil = [datetime]::MinValue; $script:lanMo = [datetime]::MinValue; ChayKiemTra })
$mDung.add_Click({
  if ((Get-Date) -lt $script:pauseUntil) { $script:pauseUntil = [datetime]::MinValue; Ghi 'Tiep tuc'; ChayKiemTra }
  else { $script:pauseUntil = (Get-Date).AddMinutes(30); Ghi 'Tam dung 30 phut' }
  CapNhatChu
})
$mNhatKy.add_Click({ if (Test-Path $log) { Start-Process notepad.exe -ArgumentList "`"$log`"" } })
$mThoat.add_Click({ Ghi 'Thoat'; $timer.Stop(); $tray.Visible = $false; $tray.Dispose(); [Windows.Forms.Application]::Exit() })
$tray.add_DoubleClick({ $mXem.PerformClick() })

$timer = New-Object Windows.Forms.Timer
$timer.add_Tick({ $timer.Interval = $ChuKy * 1000; ChayKiemTra })
$uptime = (Get-Date) - (Get-CimInstance Win32_OperatingSystem).LastBootUpTime
$timer.Interval = if ($uptime.TotalSeconds -lt 180) { $CHO_KHOI_DONG * 1000 } else { 2000 }
$timer.Start()
# Giấu cửa sổ nhanh (nửa giây/lần): cửa sổ KiotViet tiện ích vừa mở không kịp hiện lên thanh tác vụ
$timerAn = New-Object Windows.Forms.Timer
$timerAn.Interval = 500
$timerAn.add_Tick({ try { AnCuaSo } catch { } })
if ($AnHan) { $timerAn.Start() }
Ghi ('Bat dau giu Chrome may tram' + $(if ($AnHan) { " (an han: $UserDataDir)" } elseif ($ThuNghiem) { " (thu nghiem: $UserDataDir)" } else { '' }))
CapNhatChu
try { [Windows.Forms.Application]::Run() } catch { Ghi ('Dung vi loi: ' + $_.Exception.Message) }
Ghi 'Ket thuc'
