# Gói toàn bộ dự án BeautyStore (30/11/2026)

## Trong file zip có gì

| Thư mục | Nội dung |
|---|---|
| `beautystore-gpt/` | Bản đang dùng chính: web quản lý, web khách, máy chủ (SQL Supabase), tiện ích Chrome chuyển KiotViet, game |
| `BeautyStore/` | Dự án gốc: app Android quản lý (`app`), app Android khách (`customer`), app iPhone (`ios`), web, máy chủ, công cụ KiotViet, mã QR |
| `NHAT_KY_TRO_CHUYEN.md` | Nhật ký trò chuyện với Claude |

Đã bỏ khỏi gói: các thư mục build của Android (`app/build`, `customer/build`), `.gradle`, `.idea` và `local.properties`.
Android Studio sẽ tự tạo lại các thư mục này khi mở dự án. Không có mật khẩu hay khóa bí mật nào trong gói. Chỉ có khóa "anon" công khai của Supabase, vốn đã nằm sẵn trong web.

## Những việc còn phải làm sau đợt sửa ngày 30/11/2026

1. Trên Supabase (SQL Editor), chạy `beautystore-gpt/server/schema.sql`. File này đã gộp sẵn các file sau, nên không cần chạy riêng:
   - `sua_xoa_phieu_nhap.sql`
   - `cong_no.sql`
   - `kiotviet_transfer_selection_migration.sql`
2. Đăng lại thư mục `beautystore-gpt/web-quan-ly/web quan ly` lên Netlify (phiên bản web quản lý 1.0.9).
3. Đăng lại thư mục `beautystore-gpt/web khach` lên Netlify nếu chưa đăng.
4. Mở `chrome://extensions` và bấm **Tải lại** tiện ích "BeautyStore - Hỗ trợ chuyển KiotViet" (bản 1.1.0).
5. Kiểm tra tài khoản KiotViet có quyền sửa giảm giá hóa đơn.
6. Bật quyền **Công nợ** cho nhân viên cần thu hoặc trả nợ (mục Nhân viên).
