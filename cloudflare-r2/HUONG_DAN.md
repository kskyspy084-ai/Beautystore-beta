# Kho ảnh sản phẩm trên Cloudflare R2

```
Web / App quản lý ──tải ảnh──▶ Worker "beautystore-anh" ──xác minh nhân viên──▶ Supabase
                                     │ lưu
                                     ▼
App khách / Web ◀──xem ảnh──  Kho R2 "beautystore-anh"
```

Miễn phí: 10 GB ảnh (≈ 50.000 ảnh), không tính phí băng thông khi khách xem ảnh. Toàn bộ làm trên trang quản trị Cloudflare, **không cần cài gì**.

## 1. Tạo kho ảnh R2

1. Đăng ký / đăng nhập **dash.cloudflare.com**.
2. Menu trái **R2 Object Storage** → lần đầu bấm bật R2 (Cloudflare có thể yêu cầu thêm thẻ thanh toán; dùng trong hạn mức miễn phí thì không bị trừ tiền).
3. **Create bucket** → tên `beautystore-anh` → Location: **Automatic** (hoặc gợi ý *Asia-Pacific*) → Create.

## 2. Tạo Worker (cổng tải ảnh)

1. Menu trái **Workers & Pages** → **Create** → **Create Worker** → đặt tên `beautystore-anh` → **Deploy**.
2. Bấm **Edit code** → xóa hết mã mẫu → dán toàn bộ nội dung file **`worker.js`** → **Deploy**.
3. Quay lại trang Worker → **Settings**:
   - **Bindings** → **Add** → **R2 bucket** → Variable name: `BUCKET` → bucket `beautystore-anh` → Save.
   - **Variables and Secrets** → **Add** (loại Text):
     | Tên | Giá trị |
     |---|---|
     | `SUPABASE_URL` | `https://ystqiqkcyiwonkajkgfm.supabase.co` |
     | `SUPABASE_ANON_KEY` | khóa anon của Supabase (giống trong `web/config.js`) |
4. Kiểm tra: mở `https://beautystore-anh.<tên-tài-khoản>.workers.dev/health` → thấy `{"ok":true,..."kind":"cloudflare-r2"}`.
   (Địa chỉ chính xác hiện ở trang Worker, mục **Domains & Routes**.)

## 3. Bật trong BeautyStore

Web → **Cài đặt** → **Máy chủ ảnh riêng (Cloudflare R2)** → nhập **địa chỉ Worker** (`https://beautystore-anh.<tên>.workers.dev`) → **Kiểm tra kết nối** → **Lưu**.
- Ảnh tải lên từ web và **app quản lý** (mọi máy tự nhận cài đặt) đều vào kho R2.
- **Bắt đầu chuyển ảnh**: chép ảnh cũ (kho Supabase, link KiotViet) sang R2 và đổi đường dẫn. Giữ trang mở tới khi xong; chạy lại được nhiều lần (ảnh đã chuyển tự bỏ qua).

## 4. (Khuyên dùng) Gắn tên miền riêng cho kho ảnh

Chưa có tên miền: ảnh được phát qua Worker, gói miễn phí giới hạn **100.000 lượt/ngày** (≈ 100.000 lượt xem ảnh). Gắn tên miền thì ảnh đi thẳng từ R2 qua mạng Cloudflare, **không giới hạn**, nhanh hơn.

1. Có tên miền (VD `tenshop.vn`) → Cloudflare **Add a domain** → gói Free → đổi nameserver ở nơi mua tên miền theo hướng dẫn.
2. **R2** → bucket `beautystore-anh` → **Settings** → **Custom Domains** → **Connect Domain** → `anh.tenshop.vn` → Connect.
3. Worker → **Settings** → **Variables and Secrets** → thêm `PUBLIC_BASE` = `https://anh.tenshop.vn` → **Deploy**.
4. Từ đó ảnh mới có link `https://anh.tenshop.vn/...`. Ô "Máy chủ ảnh riêng" trong Cài đặt **vẫn để địa chỉ Worker** (Worker lo việc tải lên). Ảnh đã tải trước đó (link workers.dev) vẫn xem được bình thường.

## 5. Theo dõi, giới hạn

| Mục | Xem ở đâu | Miễn phí |
|---|---|---|
| Dung lượng ảnh | R2 → bucket → Metrics | 10 GB |
| Lượt ghi / đọc kho | R2 → Metrics | 1 triệu ghi, 10 triệu đọc mỗi tháng |
| Lượt gọi Worker | Workers & Pages → beautystore-anh → Metrics | 100.000 / ngày |

Vượt hạn mức R2 thì tính phí theo dung lượng và lượt đọc/ghi (rất thấp), băng thông vẫn miễn phí.

## Ghi chú

- Ảnh tải từ web được thu nhỏ trên trình duyệt (cạnh dài 900px); ảnh từ app quản lý đã được nén khi chụp. Ảnh chuyển từ link KiotViet giữ nguyên kích thước gốc.
- Chỉ **nhân viên đã đăng nhập** tải được ảnh lên (Worker hỏi Supabase để xác minh); tài khoản khách hàng bị từ chối. Worker chỉ nhận file ảnh thật (JPEG, PNG, WEBP, GIF), tối đa 10 MB.
- Muốn quay về kho ảnh Supabase: Cài đặt → Máy chủ ảnh riêng → **Tắt**. Ảnh đã ở R2 vẫn xem được.
- Phương án máy chủ đặt tại cửa hàng (thư mục `image-server`) tạm ngừng, giữ lại để dùng sau nếu cần.
