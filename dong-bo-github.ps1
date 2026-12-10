# Đồng bộ dự án BeautyStore lên GitHub (chạy sau mỗi lần sửa):
#   - toàn bộ dự án      -> github.com/kskyspy084-ai/Beautystore-beta
#   - thư mục web quan ly -> github.com/kskyspy084-ai/mploanphuong-ql
#   - thư mục web khach   -> github.com/kskyspy084-ai/mploanphuong-kh
# Cách chạy: bấm chuột phải file này > Run with PowerShell, hoặc chạy dong-bo-github.cmd
param([string]$GhiChu = "")

$ErrorActionPreference = 'Stop'
Set-Location -LiteralPath $PSScriptRoot

if (-not $GhiChu) { $GhiChu = "Cập nhật " + (Get-Date -Format 'yyyy-MM-dd HH:mm') }

git add -A
git diff --cached --quiet
if ($LASTEXITCODE -ne 0) {
  git commit -q -m $GhiChu
  Write-Host "Đã lưu thay đổi: $GhiChu" -ForegroundColor Green
} else {
  Write-Host "Không có thay đổi mới, chỉ đồng bộ lại." -ForegroundColor Yellow
}

Write-Host "Đẩy toàn bộ dự án..." -ForegroundColor Cyan
git push origin main
if ($LASTEXITCODE -ne 0) { throw "Không đẩy được dự án chính" }

$webs = @(
  @{ Folder = 'web quan ly'; Remote = 'mploanphuong-ql'; Branch = 'tach-web-quan-ly' },
  @{ Folder = 'web khach';   Remote = 'mploanphuong-kh';   Branch = 'tach-web-khach' }
)
foreach ($w in $webs) {
  Write-Host "Đẩy '$($w.Folder)' -> $($w.Remote)..." -ForegroundColor Cyan
  git subtree split -q --prefix="$($w.Folder)" -b $w.Branch
  if ($LASTEXITCODE -ne 0) { throw "Không tách được thư mục $($w.Folder)" }
  git push $w.Remote "$($w.Branch):main"
  if ($LASTEXITCODE -ne 0) { throw "Không đẩy được $($w.Remote)" }
}

Write-Host "XONG: đã đồng bộ cả 3 repo GitHub." -ForegroundColor Green
