# Giữ 2 trang luôn mở trên máy tính: web quản lý và KiotViet. Chạy ẩn, có biểu tượng ở khay hệ thống (góc phải thanh tác vụ).
# Cứ 10 giây đọc tên các tab Chrome / Edge (UI Automation của Windows), thiếu trang nào thì mở lại trang đó.
# Chạy:  powershell -ExecutionPolicy Bypass -File giu-trang-mo.ps1          (cài tự chạy cùng Windows bằng cai-dat.cmd)
#        powershell -ExecutionPolicy Bypass -File giu-trang-mo.ps1 -KiemTra (chỉ xem đang mở gì, không mở trang nào)
param([switch]$KiemTra)

# ====== CẤU HÌNH ======
# Tieude: trang được coi là đang mở khi có tab (hoặc cửa sổ) mà tên khớp mẫu này (phân biệt hoa thường)
$SITES = @(
  @{ Ten = 'Web quản lý'; Url = 'https://mploanphuong-ql.netlify.app/'; Tieude = 'MỸ PHẨM LOAN PHƯƠNG' },
  @{ Ten = 'KiotViet';    Url = 'https://0335521466.kiotviet.vn/man/'; Tieude = 'KiotViet|- Bán hàng$' }
)
$CHU_KY = 10          # giây giữa 2 lần kiểm tra
$NGHI_SAU_MO = 60     # mở một trang xong, 1 phút sau mới mở lại trang đó (tránh mở hàng loạt tab khi mạng chậm)
$CHO_KHOI_DONG = 60   # mới bật máy: chờ Windows và mạng sẵn sàng
# ======================

Add-Type -AssemblyName UIAutomationClient, UIAutomationTypes, System.Windows.Forms, System.Drawing
$dir = Join-Path $env:LOCALAPPDATA 'BeautyStore'
if (-not (Test-Path $dir)) { New-Item -ItemType Directory -Path $dir | Out-Null }
$log = Join-Path $dir 'giu-trang-mo.log'
function Ghi($s) {
  $line = (Get-Date -Format 'yyyy-MM-dd HH:mm:ss') + '  ' + $s
  if ($KiemTra) { Write-Output $line; return }
  try {
    if ((Test-Path $log) -and (Get-Item $log).Length -gt 512KB) { Move-Item $log "$log.cu" -Force }
    Add-Content -Path $log -Value $line -Encoding UTF8
  } catch { }
}

function TimTrinhDuyet {
  $list = @("$env:ProgramFiles\Google\Chrome\Application\chrome.exe", "${env:ProgramFiles(x86)}\Google\Chrome\Application\chrome.exe",
            "$env:LOCALAPPDATA\Google\Chrome\Application\chrome.exe", "${env:ProgramFiles(x86)}\Microsoft\Edge\Application\msedge.exe",
            "$env:ProgramFiles\Microsoft\Edge\Application\msedge.exe")
  foreach ($p in $list) { if ($p -and (Test-Path $p)) { return $p } }
  return $null
}

# Tên mọi tab + cửa sổ của Chrome / Edge đang mở
function TenCacTab {
  $names = New-Object System.Collections.Generic.List[string]
  $pids = @(Get-Process chrome, msedge -ErrorAction SilentlyContinue | ForEach-Object { $_.Id })
  if (-not $pids.Count) { return ,$names }
  $root = [Windows.Automation.AutomationElement]::RootElement
  $wc = New-Object Windows.Automation.PropertyCondition([Windows.Automation.AutomationElement]::ClassNameProperty, 'Chrome_WidgetWin_1')
  $tc = New-Object Windows.Automation.PropertyCondition([Windows.Automation.AutomationElement]::ControlTypeProperty, [Windows.Automation.ControlType]::TabItem)
  foreach ($w in $root.FindAll([Windows.Automation.TreeScope]::Children, $wc)) {
    try {
      if ($pids -notcontains $w.Current.ProcessId) { continue }
      $names.Add($w.Current.Name)
      foreach ($t in $w.FindAll([Windows.Automation.TreeScope]::Descendants, $tc)) { $names.Add($t.Current.Name) }
    } catch { }
  }
  return ,$names
}
function DangMo($site, $names) { foreach ($n in $names) { if ($n -cmatch $site.Tieude) { return $true } }; return $false }

if ($KiemTra) {
  $names = TenCacTab
  Write-Output ('Trinh duyet: ' + (TimTrinhDuyet))
  Write-Output 'Cac tab / cua so dang mo:'; $names | ForEach-Object { Write-Output ('  - ' + $_) }
  foreach ($s in $SITES) { Write-Output ('{0}: {1}' -f $s.Ten, $(if (DangMo $s $names) { 'DANG MO' } else { 'CHUA MO -> se mo ' + $s.Url })) }
  exit
}

$mutex = New-Object System.Threading.Mutex($false, 'Local\BeautyStoreGiuTrangMo')
if (-not $mutex.WaitOne(0)) { exit }      # đã có một bản đang chạy

$script:lastOpen = @{}
$script:pauseUntil = [datetime]::MinValue
$script:lastCheck = $null

function KiemTraVaMo {
  if ((Get-Date) -lt $script:pauseUntil) { return }
  try {
    $browser = TimTrinhDuyet
    if (-not $browser) { Ghi 'Khong tim thay Chrome / Edge'; return }
    $exe = [IO.Path]::GetFileNameWithoutExtension($browser)
    if (-not @(Get-Process $exe -ErrorAction SilentlyContinue).Count) {
      # Trình duyệt đang tắt: mở lên trước, chờ nó tự khôi phục các tab cũ (nếu có) rồi mới mở trang còn thiếu
      Ghi "Trinh duyet ($exe) dang tat, mo len"
      Start-Process $browser
      Start-Sleep -Seconds 12
    }
    $names = TenCacTab
    $script:lastCheck = Get-Date
    $opened = @()
    foreach ($s in $SITES) {
      if (DangMo $s $names) { continue }
      $last = $script:lastOpen[$s.Ten]
      if ($last -and ((Get-Date) - $last).TotalSeconds -lt $NGHI_SAU_MO) { continue }
      Ghi ("Mo lai $($s.Url) (thay $($names.Count) tab/cua so)")
      Start-Process $browser -ArgumentList $s.Url
      $script:lastOpen[$s.Ten] = Get-Date
      $opened += $s.Ten
      Start-Sleep -Seconds 2
    }
    if ($opened.Count) { $tray.ShowBalloonTip(4000, 'Giữ trang mở', ('Đã mở lại: ' + ($opened -join ', ')), [Windows.Forms.ToolTipIcon]::Info) }
  } catch { Ghi ('Loi: ' + $_.Exception.Message) }
  CapNhatChu
}

# ---------- Biểu tượng ở khay hệ thống ----------
function VeBieuTuong {
  $bmp = New-Object Drawing.Bitmap 32, 32
  $g = [Drawing.Graphics]::FromImage($bmp)
  $g.SmoothingMode = 'AntiAlias'; $g.TextRenderingHint = 'AntiAliasGridFit'
  $g.FillEllipse((New-Object Drawing.SolidBrush ([Drawing.Color]::FromArgb(194, 24, 91))), 1, 1, 30, 30)
  $f = New-Object Drawing.Font('Segoe UI', 13, [Drawing.FontStyle]::Bold, [Drawing.GraphicsUnit]::Pixel)
  $sf = New-Object Drawing.StringFormat; $sf.Alignment = 'Center'; $sf.LineAlignment = 'Center'
  $g.DrawString('LP', $f, [Drawing.Brushes]::White, (New-Object Drawing.RectangleF(0, 1, 32, 32)), $sf)
  $g.Dispose()
  return [Drawing.Icon]::FromHandle($bmp.GetHicon())
}
[Windows.Forms.Application]::EnableVisualStyles()
# Lỗi bất ngờ: ghi nhật ký rồi chạy tiếp, không để chương trình tắt
[Windows.Forms.Application]::SetUnhandledExceptionMode([Windows.Forms.UnhandledExceptionMode]::CatchException)
[Windows.Forms.Application]::add_ThreadException({ param($s, $e) Ghi ('Loi: ' + $e.Exception.Message) })
$tray = New-Object Windows.Forms.NotifyIcon
$tray.Icon = VeBieuTuong
$tray.Visible = $true
$menu = New-Object Windows.Forms.ContextMenuStrip
$mTrangThai = $menu.Items.Add('Đang giữ: Web quản lý, KiotViet'); $mTrangThai.Enabled = $false
[void]$menu.Items.Add('-')
$mNgay = $menu.Items.Add('Kiểm tra ngay')
$mDung = $menu.Items.Add('Tạm dừng 30 phút')
$mNhatKy = $menu.Items.Add('Xem nhật ký')
[void]$menu.Items.Add('-')
$mThoat = $menu.Items.Add('Thoát (5 phút sau tự chạy lại)')
$tray.ContextMenuStrip = $menu

function CapNhatChu {
  try {
  $paused = (Get-Date) -lt $script:pauseUntil
  $tip = if ($paused) { 'Giữ trang mở: tạm dừng đến ' + $script:pauseUntil.ToString('HH:mm') } else { 'Giữ trang mở: web quản lý + KiotViet' }
  $tray.Text = $tip.Substring(0, [Math]::Min(63, $tip.Length))
  $mTrangThai.Text = if ($paused) { 'Tạm dừng đến ' + $script:pauseUntil.ToString('HH:mm') } elseif ($script:lastCheck) { 'Kiểm tra lần cuối ' + $script:lastCheck.ToString('HH:mm:ss') } else { 'Đang chờ kiểm tra lần đầu' }
  $mDung.Text = if ($paused) { 'Tiếp tục giữ trang mở' } else { 'Tạm dừng 30 phút' }
  } catch { }
}
$mNgay.add_Click({ $script:pauseUntil = [datetime]::MinValue; $script:lastOpen = @{}; KiemTraVaMo })
$mDung.add_Click({
  if ((Get-Date) -lt $script:pauseUntil) { $script:pauseUntil = [datetime]::MinValue; Ghi 'Tiep tuc'; KiemTraVaMo }
  else { $script:pauseUntil = (Get-Date).AddMinutes(30); Ghi 'Tam dung 30 phut' }
  CapNhatChu
})
$mNhatKy.add_Click({ if (Test-Path $log) { Start-Process notepad.exe -ArgumentList "`"$log`"" } })
$mThoat.add_Click({ Ghi 'Thoat'; $timer.Stop(); $tray.Visible = $false; $tray.Dispose(); [Windows.Forms.Application]::Exit() })
$tray.add_DoubleClick({ KiemTraVaMo })

$timer = New-Object Windows.Forms.Timer
$timer.add_Tick({ try { $timer.Interval = $CHU_KY * 1000; KiemTraVaMo } catch { Ghi ('Loi: ' + $_.Exception.Message) } })
$uptime = (Get-Date) - (Get-CimInstance Win32_OperatingSystem).LastBootUpTime
$timer.Interval = if ($uptime.TotalSeconds -lt 180) { $CHO_KHOI_DONG * 1000 } else { 3000 }
$timer.Start()
Ghi 'Bat dau giu trang mo'
CapNhatChu
try { [Windows.Forms.Application]::Run() } catch { Ghi ('Dung vi loi: ' + $_.Exception.Message) }
Ghi 'Ket thuc'
