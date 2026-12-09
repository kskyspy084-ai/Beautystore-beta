#!/usr/bin/env bash
# Sao lưu ảnh sản phẩm. Chạy tay: bash sao_luu.sh   |  Tự động mỗi đêm 2h: crontab -e rồi thêm dòng
#   0 2 * * * /bin/bash /home/<ten-dang-nhap>/beautystore-anh/sao_luu.sh >> /home/<ten-dang-nhap>/sao_luu.log 2>&1
set -e
cd "$(dirname "$0")"
SRC="./data/images/"
# 1) Sang ổ USB / ổ cứng thứ hai (đổi đường dẫn cho đúng ổ đã cắm)
USB="/mnt/usb-saoluu/beautystore-anh"
if [ -d "$(dirname "$USB")" ]; then
  mkdir -p "$USB" && rsync -a "$SRC" "$USB/" && echo "$(date '+%F %T') Đã sao lưu sang $USB"
else
  echo "$(date '+%F %T') Không thấy ổ sao lưu $(dirname "$USB") - bỏ qua"
fi
# 2) Lên Google Drive (cần cài và cấu hình rclone trước: rclone config, đặt tên remote là gdrive)
if command -v rclone >/dev/null && rclone listremotes | grep -q '^gdrive:'; then
  rclone copy "$SRC" gdrive:BeautyStore-anh --transfers 4 && echo "$(date '+%F %T') Đã sao lưu lên Google Drive"
fi
