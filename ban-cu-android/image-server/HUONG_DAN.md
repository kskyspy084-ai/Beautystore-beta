# Máy chủ ảnh sản phẩm đặt tại cửa hàng

```
App khách / Web / App quản lý  ──https://anh.tenshop.vn──▶  Cloudflare (HTTPS + giữ bản sao ảnh)
                                                                   │ Cloudflare Tunnel (không mở cổng modem)
                                                                   ▼
                                                     Máy tại cửa hàng: Docker
                                                     ├─ beautystore-anh   (lưu, thu nhỏ ảnh)
                                                     └─ beautystore-tunnel (kết nối Cloudflare)
```

Ảnh đã có người xem được Cloudflare giữ bản sao: máy ở shop mất điện / mất mạng thì phần lớn ảnh **vẫn hiện** trên app khách.

## 1. Chuẩn bị

| Thứ cần | Gợi ý |
|---|---|
| Máy chạy 24/7 | Mini PC (Intel N100, RAM 8 GB, SSD 256 GB) hoặc laptop cũ (pin laptop = bộ lưu điện sẵn có). Raspberry Pi 4/5 bản 64-bit cũng chạy được |
| Bộ lưu điện (UPS) | Nên có cho máy + modem, tránh mất điện chập chờn làm hỏng dữ liệu |
| Mạng | Cắm dây LAN vào modem (ổn định hơn Wi-Fi) |
| Tên miền | Bắt buộc (VD `tenshop.vn` / `tenshop.com`), mua ở nhà đăng ký bất kỳ; dùng tên miền phụ `anh.tenshop.vn` cho máy chủ ảnh |
| Tài khoản Cloudflare | Miễn phí, tại cloudflare.com |
| Ổ sao lưu | USB / ổ cứng rời, hoặc Google Drive |

Dung lượng: mỗi ảnh khoảng 100–250 KB, 10.000 ảnh ≈ 2 GB.

## 2. Cài hệ điều hành và Docker

1. Cài **Ubuntu Server 24.04 LTS** lên máy (tạo USB cài đặt bằng Rufus / balenaEtcher), chọn cài **OpenSSH server** để quản lý từ xa.
2. Đăng nhập máy, chạy:
   ```bash
   sudo apt update && sudo apt -y upgrade
   curl -fsSL https://get.docker.com | sudo sh
   sudo usermod -aG docker $USER      # đăng xuất rồi đăng nhập lại sau lệnh này
   ```
3. Đặt máy **tự bật khi có điện trở lại**: vào BIOS, mục *Restore on AC Power Loss* / *After Power Failure* chọn **Power On**.

(Dùng máy Windows: cài Docker Desktop, bật "Start Docker Desktop when you sign in", các bước sau giống hệt, chạy lệnh trong PowerShell.)

## 3. Đưa tên miền lên Cloudflare và tạo Tunnel

1. Cloudflare → **Add a domain** → nhập tên miền → gói **Free** → đổi **nameserver** ở nơi mua tên miền sang 2 nameserver Cloudflare đưa (chờ vài phút đến vài giờ).
2. Cloudflare → **Zero Trust** → **Networks** → **Tunnels** → **Create a tunnel** → loại **Cloudflared** → đặt tên `beautystore-anh`.
3. Ở bước cài đặt, chọn **Docker** → chép **chuỗi token** dài sau `--token` (chỉ chép token, không chạy lệnh đó).
4. Bước **Public Hostname**: Subdomain `anh`, Domain `tenshop.vn`, Service **HTTP**, URL **`image-server:8080`** → Save.

## 4. Chạy máy chủ ảnh

1. Chép thư mục `image-server` vào máy, VD `~/beautystore-anh` (dùng USB, hoặc `scp -r image-server user@ip-may:~/beautystore-anh`).
2. Tạo file cấu hình:
   ```bash
   cd ~/beautystore-anh
   cp .env.example .env
   nano .env        # điền PUBLIC_URL=https://anh.tenshop.vn và TUNNEL_TOKEN=<token bước 3>; Ctrl+O, Enter, Ctrl+X để lưu
   mkdir -p data && sudo chown -R 1000:1000 data
   docker compose up -d --build
   ```
3. Kiểm tra: mở `https://anh.tenshop.vn/health` trên điện thoại (tắt Wi-Fi shop, dùng 4G) → thấy `{"ok":true,...}` là xong.

Máy chủ tự chạy lại khi máy khởi động lại (`restart: unless-stopped`).

## 5. Bật trong BeautyStore

Web → **Cài đặt** → **Máy chủ ảnh riêng** → nhập `https://anh.tenshop.vn` → **Kiểm tra kết nối** → **Lưu**.
- Từ đó ảnh tải lên từ web **và app quản lý** (mọi máy tự nhận cài đặt) đều lưu ở máy chủ của shop.
- **Bắt đầu chuyển ảnh**: chép toàn bộ ảnh cũ (kho Supabase, link KiotViet) về máy chủ của shop. Giữ trang mở tới khi xong; chạy lại được nhiều lần.

## 6. Sao lưu (bắt buộc)

Ảnh nằm ở `~/beautystore-anh/data/images`. Hỏng ổ cứng mà không sao lưu là **mất ảnh**.
- Ổ USB: cắm ổ, gắn vào `/mnt/usb-saoluu` (hoặc sửa đường dẫn trong `sao_luu.sh`), chạy thử `bash sao_luu.sh`.
- Google Drive: `sudo apt install rclone` → `rclone config` (tạo remote tên `gdrive`) → `sao_luu.sh` tự đẩy lên.
- Tự động mỗi đêm: `crontab -e`, thêm dòng ghi trong đầu file `sao_luu.sh`.

## 7. Vận hành

| Việc | Lệnh (trong thư mục `~/beautystore-anh`) |
|---|---|
| Xem trạng thái | `docker compose ps` |
| Xem nhật ký | `docker compose logs -f --tail 100` |
| Khởi động lại | `docker compose restart` |
| Cập nhật bản mới | chép đè `server.js`, `package*.json`, rồi `docker compose up -d --build` |
| Cập nhật Cloudflare Tunnel | `docker compose pull cloudflared && docker compose up -d` |
| Dung lượng còn trống | `df -h` |

Máy chủ ảnh tắt: ảnh **đã từng được xem** vẫn hiện nhờ bản sao trên Cloudflare; **tải ảnh mới lên** sẽ báo "Không kết nối được máy chủ ảnh". Muốn tạm dùng kho Supabase: web → Cài đặt → Máy chủ ảnh riêng → **Tắt**.

## Bảo mật

- Không cần mở cổng modem, không lộ IP cửa hàng (mọi truy cập đi qua Cloudflare).
- Chỉ **nhân viên đã đăng nhập** mới tải ảnh lên được (máy chủ hỏi Supabase để xác minh). Tài khoản khách hàng bị từ chối.
- Chức năng chép ảnh từ link **chặn mọi địa chỉ mạng nội bộ** (modem, camera, máy tính trong shop).
- File `.env` chứa token Tunnel: không gửi cho ai.
